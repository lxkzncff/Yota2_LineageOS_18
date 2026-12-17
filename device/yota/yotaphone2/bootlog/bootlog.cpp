/*
 * bootlog - debug overlay that shows recent logcat lines in a band at the
 * top of the primary display while the boot animation is running.
 *
 * It is intentionally a debug-only helper: it draws with a separate
 * SurfaceComposerClient surface above the boot animation and exits when
 * sys.boot_completed is set.  Build and install it only for debug images.
 */

#include <android-base/logging.h>
#include <android-base/properties.h>

#include <EGL/egl.h>
#include <GLES/gl.h>

#include <errno.h>
#include <fcntl.h>
#include <linux/fb.h>
#include <sys/ioctl.h>
#include <sys/mman.h>

#include <SkBitmap.h>
#include <SkCanvas.h>
#include <SkFont.h>
#include <SkImageInfo.h>
#include <SkPath.h>
#include <SkPaint.h>
#include <SkRect.h>
#include <SkTextBlob.h>
#include <SkTypeface.h>

#include <gui/Surface.h>
#include <gui/SurfaceComposerClient.h>
#include <utils/String8.h>

#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <algorithm>
#include <cmath>
#include <deque>
#include <mutex>
#include <string>
#include <thread>
#include <time.h>
#include <vector>
#include <unistd.h>

using namespace android;

namespace {

constexpr int kBandWidth = 1080;
constexpr int kBandHeight = 260;
constexpr int kMaxLines = 40;

std::mutex gLinesMutex;
std::deque<std::string> gLines;

std::mutex gProgressMutex;
int gProgress = 0;
int gAttempt = 1;
bool gHalted = false;
std::string gStage = "init";
int64_t gStartMs = 0;

int64_t NowMs() {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<int64_t>(ts.tv_sec) * 1000 + ts.tv_nsec / 1000000;
}

void UpdateProgress(const std::string& line) {
    const std::string prefix = "boot_progress_";
    size_t pos = line.find(prefix);
    if (pos == std::string::npos) {
        return;
    }
    size_t nameStart = pos + prefix.size();
    size_t nameEnd = line.find(':', nameStart);
    if (nameEnd == std::string::npos) {
        nameEnd = line.find(' ', nameStart);
    }
    if (nameEnd == std::string::npos) {
        return;
    }
    std::string name = line.substr(nameStart, nameEnd - nameStart);

    if (name == "start") {
        std::lock_guard<std::mutex> lock(gProgressMutex);
        if (gProgress >= 2) {
            gAttempt++;
            if (!gHalted) {
                gHalted = true;
                gStage = "halted";
                // Debug mode: do not let system_server crash-loop forever.
                // Keep the rest of the system (adbd, logd, our overlays) alive
                // so the failure can be inspected and commands can be sent.
                android::base::SetProperty("ctl.stop", "zygote");
                // Freeze the EPD log overlay as well so the last lines stay
                // readable instead of scrolling away forever.
                android::base::SetProperty("sys.bootlog.halted", "1");
            }
            return;
        }
        gProgress = 2;
        gStage = "zygote";
        return;
    }

    int percent = -1;
    std::string stage;
    if (name == "preload_start") {
        percent = 6;
        stage = "preload";
    } else if (name == "preload_end") {
        percent = 15;
        stage = "preload done";
    } else if (name == "system_run") {
        percent = 20;
        stage = "system_server";
    } else if (name == "pms_start") {
        percent = 30;
        stage = "package manager";
    } else if (name == "pms_system_scan_start") {
        percent = 40;
        stage = "scan system";
    } else if (name == "pms_data_scan_start") {
        percent = 50;
        stage = "scan data";
    } else if (name == "pms_scan_end") {
        percent = 58;
        stage = "scan done";
    } else if (name == "pms_ready") {
        percent = 65;
        stage = "packages ready";
    } else if (name == "ams_ready") {
        percent = 80;
        stage = "activity manager";
    } else if (name == "enable_screen") {
        percent = 90;
        stage = "starting UI";
    }
    if (percent < 0) {
        return;
    }
    std::lock_guard<std::mutex> lock(gProgressMutex);
    if (percent > gProgress) {
        gProgress = percent;
        gStage = stage;
    }
}

void LogcatThread() {
    FILE* fp = popen("/system/bin/logcat -v threadtime -b all", "r");
    if (fp == nullptr) {
        LOG(ERROR) << "bootlog: popen(logcat) failed";
        return;
    }
    char buf[4096];
    while (fgets(buf, sizeof(buf), fp) != nullptr) {
        std::string line(buf);
        while (!line.empty() && (line.back() == '\n' || line.back() == '\r')) {
            line.pop_back();
        }
        if (line.empty()) {
            continue;
        }
        UpdateProgress(line);
        std::lock_guard<std::mutex> lock(gLinesMutex);
        gLines.push_back(line);
        while (gLines.size() > kMaxLines) {
            gLines.pop_front();
        }
    }
    pclose(fp);
}

bool BootCompleted() {
    return android::base::GetProperty("sys.boot_completed", "") == "1";
}

struct EpdFb {
    int fd = -1;
    int index = -1;
    int xres = 0;
    int yres = 0;
    int bpp = 0;
    uint32_t lineLength = 0;
    uint8_t* map = nullptr;
    struct fb_var_screeninfo var = {};
};

int FindEpdIndex() {
    for (int i = 0; i < 16; i++) {
        char path[64];
        snprintf(path, sizeof(path), "/sys/class/graphics/fb%d/name", i);
        FILE* file = fopen(path, "r");
        if (file == nullptr) {
            continue;
        }
        char name[64] = {};
        bool match = false;
        if (fgets(name, sizeof(name), file) != nullptr) {
            char* newline = strchr(name, '\n');
            if (newline != nullptr) {
                *newline = '\0';
            }
            match = strcmp(name, "s1d13522fb") == 0;
        }
        fclose(file);
        if (match) {
            return i;
        }
    }
    return -1;
}

bool OpenEpd(EpdFb* epd) {
    int index = FindEpdIndex();
    if (index < 0) {
        LOG(ERROR) << "epd log: EPD framebuffer not found";
        return false;
    }
    char dev[64];
    snprintf(dev, sizeof(dev), "/dev/graphics/fb%d", index);
    int fd = open(dev, O_RDWR);
    if (fd < 0) {
        snprintf(dev, sizeof(dev), "/dev/fb%d", index);
        fd = open(dev, O_RDWR);
    }
    if (fd < 0) {
        LOG(ERROR) << "epd log: cannot open EPD fb: " << strerror(errno);
        return false;
    }

    struct fb_var_screeninfo var = {};
    struct fb_fix_screeninfo fix = {};
    if (ioctl(fd, FBIOGET_VSCREENINFO, &var) != 0 ||
        ioctl(fd, FBIOGET_FSCREENINFO, &fix) != 0) {
        LOG(ERROR) << "epd log: fb ioctl failed: " << strerror(errno);
        close(fd);
        return false;
    }
    if (var.bits_per_pixel != 16 && var.bits_per_pixel != 32) {
        LOG(ERROR) << "epd log: unsupported bpp " << var.bits_per_pixel;
        close(fd);
        return false;
    }
    size_t mapSize = fix.smem_len;
    if (mapSize == 0) {
        mapSize = static_cast<size_t>(fix.line_length) * var.yres_virtual;
    }
    void* map = mmap(nullptr, mapSize, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    if (map == MAP_FAILED) {
        LOG(ERROR) << "epd log: mmap failed: " << strerror(errno);
        close(fd);
        return false;
    }
    epd->fd = fd;
    epd->index = index;
    epd->xres = static_cast<int>(var.xres);
    epd->yres = static_cast<int>(var.yres);
    epd->bpp = static_cast<int>(var.bits_per_pixel);
    epd->lineLength = fix.line_length;
    epd->map = static_cast<uint8_t*>(map);
    epd->var = var;
    LOG(INFO) << "epd log: using fb" << index << " " << epd->xres << "x" << epd->yres
              << " " << epd->bpp << "bpp";
    return true;
}

void SelectDithering(const EpdFb& epd) {
    char path[80];
    snprintf(path, sizeof(path), "/sys/class/graphics/fb%d/dithering_select", epd.index);
    int fd = open(path, O_WRONLY);
    if (fd < 0) {
        return;
    }
    const char* mode = "atkinson_16";
    write(fd, mode, strlen(mode));
    close(fd);
}

uint32_t EpdChannel(uint8_t value, uint32_t length) {
    if (length == 0) {
        return 0;
    }
    if (length >= 8) {
        return value;
    }
    return static_cast<uint32_t>(value) >> (8 - length);
}

void WriteGrayToEpd(const EpdFb& epd, const std::vector<uint8_t>& gray) {
    const struct fb_var_screeninfo& v = epd.var;
    for (int y = 0; y < epd.yres; y++) {
        uint8_t* row = epd.map + static_cast<size_t>(y) * epd.lineLength;
        for (int x = 0; x < epd.xres; x++) {
            uint8_t g = gray[static_cast<size_t>(y) * epd.xres + x];
            uint32_t value = (EpdChannel(g, v.red.length) << v.red.offset) |
                             (EpdChannel(g, v.green.length) << v.green.offset) |
                             (EpdChannel(g, v.blue.length) << v.blue.offset);
            if (v.transp.length != 0) {
                value |= EpdChannel(0xff, v.transp.length) << v.transp.offset;
            }
            if (epd.bpp == 16) {
                reinterpret_cast<uint16_t*>(row)[x] = static_cast<uint16_t>(value);
            } else {
                reinterpret_cast<uint32_t*>(row)[x] = value;
            }
        }
    }
}

int EpdLogMain() {
    std::thread(LogcatThread).detach();

    EpdFb epd;
    bool opened = false;
    for (int attempt = 0; attempt < 30; attempt++) {
        if (OpenEpd(&epd)) {
            opened = true;
            break;
        }
        usleep(2000000);
    }
    if (!opened) {
        return 1;
    }
    SelectDithering(epd);

    SkBitmap bitmap;
    bitmap.allocPixels(SkImageInfo::Make(epd.xres, epd.yres,
                                         kRGBA_8888_SkColorType,
                                         kOpaque_SkAlphaType));
    if (bitmap.getPixels() == nullptr) {
        LOG(ERROR) << "epd log: bitmap allocation failed";
        return 1;
    }
    sk_sp<SkTypeface> typeface =
            SkTypeface::MakeFromFile("/system/fonts/Roboto-Regular.ttf", 0);
    if (typeface == nullptr) {
        typeface = SkTypeface::MakeDefault();
    }

    std::vector<uint8_t> gray(static_cast<size_t>(epd.xres) * epd.yres);
    std::deque<std::string> prevLines;
    const int textSize = 18;
    const int lineHeight = 22;
    const int topMargin = 6;
    const int maxLines = (epd.yres - topMargin) / lineHeight;

    while (!BootCompleted() &&
           !android::base::GetBoolProperty("sys.bootlog.halted", false)) {
        std::deque<std::string> lines;
        {
            std::lock_guard<std::mutex> lock(gLinesMutex);
            lines = gLines;
        }
        if (lines == prevLines) {
            usleep(800000);
            continue;
        }
        prevLines = lines;

        // Wrap long log lines to the EPD width instead of truncating them at
        // the right edge.  The logcat lines are usually much wider than the
        // 540px panel, which made most messages unreadable.
        std::deque<std::string> displayLines;
        {
            SkFont measureFont(typeface, textSize);
            const float maxWidth = static_cast<float>(epd.xres - 16);
            for (const std::string& raw : lines) {
                if (raw.empty()) {
                    displayLines.push_back(raw);
                    continue;
                }
                std::string remaining = raw;
                while (!remaining.empty()) {
                    if (measureFont.measureText(remaining.c_str(), remaining.size(),
                                                SkTextEncoding::kUTF8) <= maxWidth) {
                        displayLines.push_back(remaining);
                        break;
                    }
                    size_t cut = remaining.size();
                    while (cut > 1 &&
                           measureFont.measureText(remaining.c_str(), cut,
                                                   SkTextEncoding::kUTF8) > maxWidth) {
                        --cut;
                    }
                    const size_t space = remaining.rfind(' ', cut);
                    if (space != std::string::npos && space > 0) {
                        cut = space;
                    }
                    displayLines.push_back(remaining.substr(0, cut));
                    remaining = remaining.substr(cut);
                    while (!remaining.empty() && remaining[0] == ' ') {
                        remaining.erase(0, 1);
                    }
                }
            }
        }

        SkCanvas canvas(bitmap);
        canvas.clear(SK_ColorWHITE);
        SkPaint paint;
        paint.setColor(SK_ColorBLACK);
        paint.setAntiAlias(true);
        SkFont font(typeface, textSize);
        font.setSubpixel(true);
        font.setEdging(SkFont::Edging::kAntiAlias);

        size_t start = 0;
        if (displayLines.size() > static_cast<size_t>(maxLines)) {
            start = displayLines.size() - static_cast<size_t>(maxLines);
        }
        int y = topMargin + textSize;
        for (size_t i = start; i < displayLines.size(); i++) {
            sk_sp<SkTextBlob> blob = SkTextBlob::MakeFromString(displayLines[i].c_str(), font);
            if (blob != nullptr) {
                canvas.drawTextBlob(blob, 8, y, paint);
            }
            y += lineHeight;
        }

        const uint8_t* pixels = static_cast<const uint8_t*>(bitmap.getPixels());
        for (int i = 0; i < epd.xres * epd.yres; i++) {
            const uint8_t* p = pixels + static_cast<size_t>(i) * 4;
            gray[static_cast<size_t>(i)] =
                    static_cast<uint8_t>((77u * p[0] + 150u * p[1] + 29u * p[2]) >> 8);
        }
        WriteGrayToEpd(epd, gray);
        usleep(800000);
    }
    LOG(INFO) << "epd log: boot completed, exiting";
    return 0;
}

void DrawEpdCenteredText(SkCanvas& canvas, sk_sp<SkTypeface> typeface,
                         const char* text, float centerY, float size,
                         SkColor color, float width) {
    SkFont font(typeface, size);
    font.setSubpixel(true);
    font.setEdging(SkFont::Edging::kAntiAlias);
    SkPaint paint;
    paint.setAntiAlias(true);
    paint.setColor(color);
    const float textWidth = font.measureText(text, strlen(text), SkTextEncoding::kUTF8);
    sk_sp<SkTextBlob> blob = SkTextBlob::MakeFromString(text, font);
    if (blob != nullptr) {
        canvas.drawTextBlob(blob, (width - textWidth) / 2.0f, centerY, paint);
    }
}

void DrawLineageMark(SkCanvas& canvas, float cx, float cy, float radius,
                     SkColor color) {
    SkPaint paint;
    paint.setAntiAlias(true);
    paint.setColor(color);
    paint.setStyle(SkPaint::kStroke_Style);
    paint.setStrokeCap(SkPaint::kRound_Cap);
    paint.setStrokeWidth(radius * 0.16f);
    const SkRect oval = SkRect::MakeLTRB(cx - radius, cy - radius,
                                         cx + radius, cy + radius);
    // A broken ring: a clean, modern mark that echoes the LineageOS
    // circular identity without copying any bitmap artwork.
    canvas.drawArc(oval, 35.0f, 285.0f, false, paint);
    paint.setStrokeWidth(radius * 0.07f);
    canvas.drawArc(oval, 155.0f, 80.0f, false, paint);
}

int EpdBootAnimMain() {
    EpdFb epd;
    bool opened = false;
    for (int attempt = 0; attempt < 30; attempt++) {
        if (OpenEpd(&epd)) {
            opened = true;
            break;
        }
        usleep(2000000);
    }
    if (!opened) {
        return 1;
    }
    SelectDithering(epd);

    const int W = epd.xres;
    const int H = epd.yres;
    SkBitmap bitmap;
    bitmap.allocPixels(SkImageInfo::Make(W, H, kRGBA_8888_SkColorType,
                                         kOpaque_SkAlphaType));
    if (bitmap.getPixels() == nullptr) {
        LOG(ERROR) << "epd anim: bitmap allocation failed";
        return 1;
    }

    sk_sp<SkTypeface> typeface =
            SkTypeface::MakeFromFile("/system/fonts/Roboto-Bold.ttf", 0);
    if (typeface == nullptr) {
        typeface = SkTypeface::MakeDefault();
    }

    std::vector<uint8_t> gray(static_cast<size_t>(W) * H);
    constexpr int kFrames = 64;
    constexpr int kFrameMs = 120;  // ~7.7 s; e-ink friendly, low frame rate.
    const float kPi = 3.14159265358979f;

    int frame = 0;
    while (true) {
        if (BootCompleted() ||
            android::base::GetBoolProperty("sys.bootlog.halted", false)) {
            break;
        }
        if (frame >= kFrames) {
            // Keep the completed frame on the EPD without forcing additional
            // full-panel refreshes while the rest of Android finishes booting.
            usleep(200000);
            continue;
        }
        const int f = std::min(frame, kFrames - 1);
        const float rawT = static_cast<float>(f) / static_cast<float>(kFrames - 1);
        // Smooth acceleration so the ink gathers at the bottom before rising.
        const float t = rawT * rawT * (3.0f - 2.0f * rawT);
        const float baseY = static_cast<float>(H) + 40.0f -
                            (static_cast<float>(H) + 100.0f) * t;
        const float phase = rawT * kPi * 2.0f;

        SkCanvas canvas(bitmap);
        canvas.clear(SK_ColorWHITE);

        SkPaint ink;
        ink.setAntiAlias(true);
        ink.setColor(SK_ColorBLACK);
        SkPath inkPath;
        inkPath.moveTo(-8.0f, static_cast<float>(H) + 8.0f);
        for (float x = -8.0f; x <= static_cast<float>(W) + 8.0f; x += 4.0f) {
            const float wave =
                    38.0f * std::sin(x * 0.018f + phase) +
                    24.0f * std::sin(x * 0.041f - phase * 0.7f) +
                    10.0f * std::sin(x * 0.083f + phase * 1.3f);
            const float y = std::max(-60.0f, std::min(static_cast<float>(H) + 80.0f,
                                                      baseY + wave));
            inkPath.lineTo(x, y);
        }
        inkPath.lineTo(static_cast<float>(W) + 8.0f,
                       static_cast<float>(H) + 8.0f);
        inkPath.close();
        canvas.drawPath(inkPath, ink);

        // A few ink droplets break up the wave edge.  They are deterministic
        // so every boot looks the same.
        if (rawT < 0.96f) {
            for (int i = 0; i < 12; i++) {
                const float fx = std::fmod(37.0f + i * 113.0f + f * 3.0f,
                                           static_cast<float>(W));
                const float fy = baseY - 18.0f - 55.0f *
                                 (0.5f + 0.5f * std::sin(i * 2.17f + phase * 0.6f));
                if (fy > -20.0f && fy < static_cast<float>(H)) {
                    canvas.drawCircle(fx, fy, 2.0f + (i % 3), ink);
                }
            }
        }

        // White branding only becomes visible where the ink has reached it.
        // On the white background the same pixels are invisible, which gives
        // the stock-like "text emerges from the ink" effect for free.
        DrawLineageMark(canvas, W / 2.0f, H * 0.34f, W * 0.145f, SK_ColorWHITE);
        DrawEpdCenteredText(canvas, typeface, "YotaPhone 2",
                            H * 0.535f, W * 0.125f, SK_ColorWHITE, W);
        DrawEpdCenteredText(canvas, typeface, "LINEAGEOS",
                            H * 0.605f, W * 0.050f, SK_ColorWHITE, W);

        const uint8_t* pixels = static_cast<const uint8_t*>(bitmap.getPixels());
        for (int i = 0; i < W * H; i++) {
            const uint8_t* p = pixels + static_cast<size_t>(i) * 4;
            gray[static_cast<size_t>(i)] =
                    static_cast<uint8_t>((77u * p[0] + 150u * p[1] + 29u * p[2]) >> 8);
        }
        WriteGrayToEpd(epd, gray);

        frame++;
        if (frame < kFrames) {
            usleep(kFrameMs * 1000);
        }
    }
    LOG(INFO) << "epd anim: boot completed, exiting";
    return 0;
}

}  // namespace

int main(int argc, char** argv) {
    if (argc > 1 && strcmp(argv[1], "--epd-anim") == 0) {
        return EpdBootAnimMain();
    }
    if (argc > 1 && strcmp(argv[1], "--epd") == 0) {
        return EpdLogMain();
    }
    gStartMs = NowMs();
    // Start collecting as early as possible; rendering waits for SurfaceFlinger.
    std::thread(LogcatThread).detach();

    sp<SurfaceComposerClient> client;
    while (true) {
        client = new SurfaceComposerClient();
        if (client->initCheck() == NO_ERROR) {
            break;
        }
        usleep(200000);
    }

    sp<SurfaceControl> control =
            client->createSurface(String8("BootLog"), kBandWidth, kBandHeight,
                                  PIXEL_FORMAT_RGBA_8888);
    if (control == nullptr) {
        LOG(ERROR) << "bootlog: createSurface failed";
        return 1;
    }

    SurfaceComposerClient::Transaction t;
    t.setPosition(control, 0, 0)
            .setLayer(control, 0x50000000)
            .show(control)
            .apply();

    sp<Surface> window = control->getSurface();
    if (window == nullptr) {
        LOG(ERROR) << "bootlog: getSurface failed";
        return 1;
    }

    EGLDisplay display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (eglInitialize(display, nullptr, nullptr) == EGL_FALSE) {
        LOG(ERROR) << "bootlog: eglInitialize failed";
        return 1;
    }
    const EGLint attribs[] = {
            EGL_RED_SIZE, 8,
            EGL_GREEN_SIZE, 8,
            EGL_BLUE_SIZE, 8,
            EGL_ALPHA_SIZE, 8,
            EGL_DEPTH_SIZE, 0,
            EGL_NONE,
    };
    EGLConfig config;
    EGLint numConfigs = 0;
    eglChooseConfig(display, attribs, &config, 1, &numConfigs);
    if (numConfigs == 0) {
        LOG(ERROR) << "bootlog: no EGL config";
        return 1;
    }
    EGLSurface surface =
            eglCreateWindowSurface(display, config, window.get(), nullptr);
    EGLContext context = eglCreateContext(display, config, EGL_NO_CONTEXT, nullptr);
    if (surface == EGL_NO_SURFACE || context == EGL_NO_CONTEXT ||
        eglMakeCurrent(display, surface, surface, context) == EGL_FALSE) {
        LOG(ERROR) << "bootlog: EGL setup failed";
        return 1;
    }

    EGLint eglW = 0, eglH = 0;
    eglQuerySurface(display, surface, EGL_WIDTH, &eglW);
    eglQuerySurface(display, surface, EGL_HEIGHT, &eglH);
    LOG(INFO) << "bootlog: overlay ready " << eglW << "x" << eglH;

    SkBitmap bitmap;
    bitmap.allocPixels(SkImageInfo::Make(kBandWidth, kBandHeight,
                                         kRGBA_8888_SkColorType,
                                         kOpaque_SkAlphaType));
    if (bitmap.getPixels() == nullptr) {
        LOG(ERROR) << "bootlog: bitmap allocation failed";
        return 1;
    }
    sk_sp<SkTypeface> typeface = SkTypeface::MakeFromFile("/system/fonts/Roboto-Regular.ttf", 0);
    if (typeface == nullptr) {
        typeface = SkTypeface::MakeDefault();
    }

    GLuint texture = 0;
    glGenTextures(1, &texture);
    glBindTexture(GL_TEXTURE_2D, texture);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

    static const GLfloat vertices[] = {
            0, 0, 0, kBandHeight, kBandWidth, kBandHeight, kBandWidth, 0,
    };
    static const GLfloat texcoords[] = {
            0, 0, 0, 1, 1, 1, 1, 0,
    };

    while (!BootCompleted()) {
        int progress = 0;
        int attempt = 1;
        std::string stage;
        {
            std::lock_guard<std::mutex> lock(gProgressMutex);
            progress = gProgress;
            attempt = gAttempt;
            stage = gStage;
        }
        int elapsed = static_cast<int>((NowMs() - gStartMs) / 1000);
        if (elapsed < 0) {
            elapsed = 0;
        }
        char footer[128];
        snprintf(footer, sizeof(footer), "try %d   %s   %02d:%02d", attempt,
                 stage.c_str(), elapsed / 60, elapsed % 60);
        char percent[32];
        snprintf(percent, sizeof(percent), "%d%%", progress);

        SkCanvas canvas(bitmap);
        canvas.clear(SK_ColorBLACK);
        SkPaint paint;
        paint.setColor(SK_ColorWHITE);
        paint.setAntiAlias(true);
        SkFont bigFont(typeface, 92);
        bigFont.setSubpixel(true);
        bigFont.setEdging(SkFont::Edging::kAntiAlias);
        sk_sp<SkTextBlob> percentBlob = SkTextBlob::MakeFromString(percent, bigFont);
        if (percentBlob != nullptr) {
            canvas.drawTextBlob(percentBlob, 40, 110, paint);
        }

        SkFont smallFont(typeface, 24);
        smallFont.setSubpixel(true);
        smallFont.setEdging(SkFont::Edging::kAntiAlias);
        sk_sp<SkTextBlob> footerBlob = SkTextBlob::MakeFromString(footer, smallFont);
        if (footerBlob != nullptr) {
            canvas.drawTextBlob(footerBlob, 40, 160, paint);
        }

        SkPaint barPaint;
        barPaint.setColor(0xff444444);
        canvas.drawRect(SkRect::MakeXYWH(40, 190, 1000, 22), barPaint);
        barPaint.setColor(SK_ColorWHITE);
        int barWidth = (1000 * progress) / 100;
        if (barWidth > 0) {
            canvas.drawRect(SkRect::MakeXYWH(40, 190, barWidth, 22), barPaint);
        }

        glViewport(0, 0, eglW, eglH);
        glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
        glClear(GL_COLOR_BUFFER_BIT);
        glMatrixMode(GL_PROJECTION);
        glLoadIdentity();
        glOrthof(0.0f, static_cast<GLfloat>(eglW), static_cast<GLfloat>(eglH), 0.0f, -1.0f, 1.0f);
        glMatrixMode(GL_MODELVIEW);
        glLoadIdentity();
        glEnable(GL_TEXTURE_2D);
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, kBandWidth, kBandHeight, 0, GL_RGBA,
                     GL_UNSIGNED_BYTE, bitmap.getPixels());
        glEnableClientState(GL_VERTEX_ARRAY);
        glEnableClientState(GL_TEXTURE_COORD_ARRAY);
        glVertexPointer(2, GL_FLOAT, 0, vertices);
        glTexCoordPointer(2, GL_FLOAT, 0, texcoords);
        glDrawArrays(GL_TRIANGLE_FAN, 0, 4);
        glDisableClientState(GL_TEXTURE_COORD_ARRAY);
        glDisableClientState(GL_VERTEX_ARRAY);

        eglSwapBuffers(display, surface);
        usleep(150000);
    }

    LOG(INFO) << "bootlog: boot completed, exiting";
    return 0;
}
