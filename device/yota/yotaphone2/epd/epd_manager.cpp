// Persistent EPD manager for YotaPhone 2 (Epson S1D13522, fb3).
//
// Owns /dev/graphics/fb3 and accepts 540x960 8-bit grayscale frames over the
// abstract UNIX socket "epd_manager".  The in-kernel s1d13522 driver performs
// dithering and panel update through deferred IO.
//
// A renderer (e.g. the persistent YotaEpdShell service) is responsible for
// drawing widgets/chrome; this daemon only provides a stable output path that
// is independent of any foreground Android activity.

#define LOG_TAG "epd-manager"

#include <android/log.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/fb.h>
#include <linux/input.h>
#include <math.h>
#include <signal.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/select.h>
#include <sys/socket.h>
#include <sys/wait.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#include <vector>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr const char* kFbName = "s1d13522fb";
constexpr const char* kSocketName = "epd_manager";
constexpr const char* kEventSocketName = "epd_events";
constexpr const char* kTouchDev = "/dev/input/event1";
constexpr const char* kPowerDev = "/dev/input/event5";
constexpr const char* kFrontTouchDev = "/dev/input/event0";
constexpr const char* kBacklightPath = "/sys/class/leds/lcd-backlight/brightness";
// Written by YotaEpdShell from the accelerometer: "1" = OLED side up,
// "0" = OLED side down (EPD side up).  Read on every power-key press so the
// power key selects the screen that is actually facing the user.
constexpr const char* kOrientationPath =
        "/data/user_de/0/com.yota.epdshell/files/epd_orientation";
constexpr uint32_t kMagic = 0x45504431;  // "EPD1"
constexpr uint32_t kFormatGray8 = 1;
constexpr int kWidth = 540;
constexpr int kHeight = 960;

struct FbState {
    int fd = -1;
    int index = -1;
    int xres = 0;
    int yres = 0;
    int bpp = 0;
    uint32_t lineLength = 0;
    uint8_t* map = nullptr;
    size_t mapSize = 0;
    struct fb_var_screeninfo var = {};
};

struct FrameHeader {
    uint32_t magic;
    uint32_t width;
    uint32_t height;
    uint32_t format;
};

struct EventMessage {
    int32_t type;    // 1 = touch, 2 = active display state
    int32_t action;  // touch: 0 down, 1 move, 2 up; state: 0 main, 1 epd
    int32_t x;
    int32_t y;
};

bool readFull(int fd, void* buf, size_t size) {
    uint8_t* out = static_cast<uint8_t*>(buf);
    size_t done = 0;
    while (done < size) {
        ssize_t n = read(fd, out + done, size - done);
        if (n < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (n == 0) return false;
        done += static_cast<size_t>(n);
    }
    return true;
}

bool writeFull(int fd, const void* buf, size_t size) {
    const uint8_t* in = static_cast<const uint8_t*>(buf);
    size_t done = 0;
    while (done < size) {
        ssize_t n = write(fd, in + done, size - done);
        if (n < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (n == 0) return false;
        done += static_cast<size_t>(n);
    }
    return true;
}

int findEpdIndex() {
    for (int i = 0; i < 16; i++) {
        char path[64];
        snprintf(path, sizeof(path), "/sys/class/graphics/fb%d/name", i);
        FILE* file = fopen(path, "r");
        if (file == nullptr) continue;
        char name[64] = {};
        bool match = false;
        if (fgets(name, sizeof(name), file) != nullptr) {
            char* newline = strchr(name, '\n');
            if (newline != nullptr) *newline = '\0';
            match = strcmp(name, kFbName) == 0;
        }
        fclose(file);
        if (match) return i;
    }
    return -1;
}

bool openEpd(FbState* state) {
    int index = findEpdIndex();
    if (index < 0) {
        LOGE("EPD framebuffer (%s) not found", kFbName);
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
        LOGE("cannot open EPD framebuffer: %s", strerror(errno));
        return false;
    }

    struct fb_var_screeninfo var = {};
    if (ioctl(fd, FBIOGET_VSCREENINFO, &var) != 0) {
        LOGE("FBIOGET_VSCREENINFO failed: %s", strerror(errno));
        close(fd);
        return false;
    }
    if (var.bits_per_pixel != 16 && var.bits_per_pixel != 32) {
        LOGE("unsupported EPD bpp %u", static_cast<unsigned>(var.bits_per_pixel));
        close(fd);
        return false;
    }

    struct fb_fix_screeninfo fix = {};
    if (ioctl(fd, FBIOGET_FSCREENINFO, &fix) != 0) {
        LOGE("FBIOGET_FSCREENINFO failed: %s", strerror(errno));
        close(fd);
        return false;
    }
    size_t mapSize = fix.smem_len;
    if (mapSize == 0) {
        mapSize = static_cast<size_t>(fix.line_length) * var.yres_virtual;
    }
    void* map = mmap(nullptr, mapSize, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    if (map == MAP_FAILED) {
        LOGE("EPD mmap failed: %s", strerror(errno));
        close(fd);
        return false;
    }
    state->fd = fd;
    state->index = index;
    state->xres = static_cast<int>(var.xres);
    state->yres = static_cast<int>(var.yres);
    state->bpp = static_cast<int>(var.bits_per_pixel);
    state->lineLength = fix.line_length;
    state->map = static_cast<uint8_t*>(map);
    state->mapSize = mapSize;
    state->var = var;
    LOGI("using %s: fb%d %dx%d %ubpp line=%u", dev, index, state->xres,
         state->yres, static_cast<unsigned>(state->bpp),
         static_cast<unsigned>(state->lineLength));
    return true;
}

void selectDithering(const FbState& state) {
    char path[80];
    snprintf(path, sizeof(path), "/sys/class/graphics/fb%d/dithering_select",
             state.index);
    int fd = open(path, O_WRONLY);
    if (fd < 0) {
        LOGE("open %s failed: %s", path, strerror(errno));
        return;
    }
    const char* mode = "atkinson_16";
    write(fd, mode, strlen(mode));
    close(fd);
    LOGI("dithering: %s", mode);
}

uint32_t channelValue(uint8_t value, uint32_t length) {
    if (length == 0) return 0;
    if (length >= 8) return value;
    return static_cast<uint32_t>(value) >> (8 - length);
}

void writeGrayToFb(const FbState& state, const std::vector<uint8_t>& gray) {
    const struct fb_var_screeninfo& v = state.var;
    for (int y = 0; y < state.yres; y++) {
        uint8_t* row = state.map + static_cast<size_t>(y) * state.lineLength;
        for (int x = 0; x < state.xres; x++) {
            uint8_t g = gray[static_cast<size_t>(y) * state.xres + x];
            uint32_t value =
                (channelValue(g, v.red.length) << v.red.offset) |
                (channelValue(g, v.green.length) << v.green.offset) |
                (channelValue(g, v.blue.length) << v.blue.offset);
            if (v.transp.length != 0) {
                value |= channelValue(0xff, v.transp.length) << v.transp.offset;
            }
            if (state.bpp == 16) {
                reinterpret_cast<uint16_t*>(row)[x] =
                    static_cast<uint16_t>(value);
            } else {
                reinterpret_cast<uint32_t*>(row)[x] = value;
            }
        }
    }
}

int createControlSocket(const char* name) {
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) {
        LOGE("socket failed: %s", strerror(errno));
        return -1;
    }
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    addr.sun_path[0] = '\0';
    snprintf(addr.sun_path + 1, sizeof(addr.sun_path) - 1, "%s", name);
    socklen_t len = static_cast<socklen_t>(
        offsetof(struct sockaddr_un, sun_path) + 1 + strlen(name));
    if (bind(fd, reinterpret_cast<struct sockaddr*>(&addr), len) != 0) {
        LOGE("bind failed: %s", strerror(errno));
        close(fd);
        return -1;
    }
    if (listen(fd, 4) != 0) {
        LOGE("listen failed: %s", strerror(errno));
        close(fd);
        return -1;
    }
    return fd;
}

bool grabInput(int fd, bool grab) {
    return ioctl(fd, EVIOCGRAB, grab ? 1 : 0) == 0;
}

// True when the OLED side is up (default until the shell writes orientation).
bool readOledUp() {
    // /data/local/tmp override is for manual testing only (e.g. while the
    // phone lies flat on a desk and cannot be flipped physically).
    const char* paths[] = {
        "/data/local/tmp/epd_orientation",
        kOrientationPath,
    };
    for (const char* path : paths) {
        FILE* f = fopen(path, "r");
        if (f == nullptr) continue;
        char buf[8] = {};
        size_t n = fread(buf, 1, sizeof(buf) - 1, f);
        fclose(f);
        if (n == 0) continue;
        return buf[0] != '0';
    }
    return true;
}

int64_t nowMs() {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<int64_t>(ts.tv_sec) * 1000 + ts.tv_nsec / 1000000;
}

// Native boot spinner: drawn by epd-manager from `on boot` until the shell
// sends its first frame.  This guarantees a spinner ("бублик") on the EPD
// before the launcher, even when the Android app process starts late.
void drawBootSpinner(const FbState& fb, int64_t startedAt) {
    std::vector<uint8_t> gray(static_cast<size_t>(kWidth) * kHeight, 0);
    const float cx = kWidth / 2.0f;
    const float cy = kHeight / 2.0f;
    const float radius = 28.0f;
    const float thickness = 2.5f;
    const float phase = static_cast<float>((nowMs() - startedAt) % 1000) / 1000.0f * 360.0f;
    for (int y = 0; y < kHeight; y++) {
        for (int x = 0; x < kWidth; x++) {
            const float dx = x - cx;
            const float dy = y - cy;
            const float d = sqrtf(dx * dx + dy * dy);
            if (d < radius - thickness || d > radius + thickness) continue;
            const float angle = atan2f(dy, dx) * 180.0f / 3.14159265f;
            const float rel = fmodf(angle + 360.0f - phase + 720.0f, 360.0f);
            if (rel < 270.0f) {
                gray[static_cast<size_t>(y) * kWidth + x] = 255;
            }
        }
    }
    writeGrayToFb(fb, gray);
}

void sendEvent(int fd, int32_t type, int32_t action, int32_t x, int32_t y) {
    if (fd < 0) return;
    EventMessage msg = {type, action, x, y};
    if (type == 1) {
        LOGI("touch action=%d x=%d y=%d", action, x, y);
    }
    writeFull(fd, &msg, sizeof(msg));
}

void setBacklight(int value) {
    int fd = open(kBacklightPath, O_WRONLY);
    if (fd < 0) {
        LOGE("open %s failed: %s", kBacklightPath, strerror(errno));
        return;
    }
    char buf[16];
    int len = snprintf(buf, sizeof(buf), "%d", value);
    write(fd, buf, len);
    close(fd);
}

void injectAndroidPowerKey() {
    pid_t pid = fork();
    if (pid == 0) {
        execl("/system/bin/input", "input", "keyevent", "26",
              static_cast<char*>(nullptr));
        _exit(127);
    }
    if (pid > 0) {
        waitpid(pid, nullptr, 0);
    }
}

struct TouchState {
    int x = 0;
    int y = 0;
    bool down = false;
    bool lastDown = false;
    int lastX = 0;
    int lastY = 0;
};

void processTouch(int fd, TouchState* state, int eventClient, bool epdActive) {
    struct input_event ev;
    while (read(fd, &ev, sizeof(ev)) == sizeof(ev)) {
        if (ev.type == EV_ABS) {
            switch (ev.code) {
                case ABS_MT_POSITION_X:
                case ABS_X:
                    state->x = ev.value;
                    break;
                case ABS_MT_POSITION_Y:
                case ABS_Y:
                    state->y = ev.value;
                    break;
                case ABS_MT_TRACKING_ID:
                    state->down = ev.value >= 0;
                    break;
                default:
                    break;
            }
        } else if (ev.type == EV_KEY && ev.code == BTN_TOUCH) {
            state->down = ev.value != 0;
        } else if (ev.type == EV_SYN && ev.code == SYN_REPORT) {
            if (!epdActive) {
                state->lastDown = state->down;
                state->lastX = state->x;
                state->lastY = state->y;
                continue;
            }
            if (state->down) {
                int action = state->lastDown ? 1 : 0;
                if (!state->lastDown || state->x != state->lastX ||
                    state->y != state->lastY) {
                    sendEvent(eventClient, 1, action, state->x, state->y);
                }
            } else if (state->lastDown) {
                sendEvent(eventClient, 1, 2, state->lastX, state->lastY);
            }
            state->lastDown = state->down;
            state->lastX = state->x;
            state->lastY = state->y;
        }
    }
}

void processPower(int fd, bool* epdActive, int eventClient, int frontTouchFd) {
    static bool keyDown = false;
    static int64_t downAt = 0;
    struct input_event ev;
    while (read(fd, &ev, sizeof(ev)) == sizeof(ev)) {
        if (ev.type != EV_KEY || ev.code != KEY_POWER) continue;
        if (ev.value == 1) {
            keyDown = true;
            downAt = nowMs();
        } else if (ev.value == 0 && keyDown) {
            keyDown = false;
            if (nowMs() - downAt < 800) {
                // Orientation-aware power:
                //  - OLED side up (or unknown): stay on / return to MAIN, so
                //    EPD touch stays locked while OLED is in use;
                //  - OLED side down (EPD side up): toggle to EPD (unlock EPD
                //    touch, grab/lock OLED touch, backlight off), or back to
                //    MAIN if EPD was already active.
                const bool oledUp = readOledUp();
                *epdActive = oledUp ? false : !*epdActive;
                LOGI("power: oled_up=%d active display: %s", oledUp ? 1 : 0,
                     *epdActive ? "EPD" : "MAIN");
                sendEvent(eventClient, 2, *epdActive ? 1 : 0, 0, 0);
                if (frontTouchFd >= 0) {
                    if (!grabInput(frontTouchFd, *epdActive)) {
                        LOGE("front touch %s failed: %s",
                             *epdActive ? "grab" : "ungrab", strerror(errno));
                    }
                }
                if (*epdActive) {
                    setBacklight(0);
                } else {
                    setBacklight(255);
                }
                // The framework owns display power and keyguard.  Mirror the
                // active-screen decision into Android so the OLED is really
                // asleep/awake, not just dimmed via backlight.
                injectAndroidPowerKey();
            }
        }
    }
}

bool handleClient(int client, const FbState& fb, std::vector<uint8_t>* prev) {
    FrameHeader header = {};
    if (!readFull(client, &header, sizeof(header))) {
        LOGE("short frame header");
        return false;
    }
    if (header.magic != kMagic || header.width != kWidth ||
        header.height != kHeight || header.format != kFormatGray8) {
        LOGE("bad frame header magic=%08x %ux%u fmt=%u",
             header.magic, header.width, header.height, header.format);
        return false;
    }
    std::vector<uint8_t> gray(static_cast<size_t>(kWidth) * kHeight);
    if (!readFull(client, gray.data(), gray.size())) {
        LOGE("short frame body");
        return false;
    }
    if (gray != *prev) {
        writeGrayToFb(fb, gray);
        prev->swap(gray);
    }
    return true;
}

}  // namespace

int main() {
    signal(SIGPIPE, SIG_IGN);

    FbState fb;
    bool opened = false;
    for (int attempt = 0; attempt < 30; attempt++) {
        if (openEpd(&fb)) {
            opened = true;
            break;
        }
        sleep(2);
    }
    if (!opened) return 1;
    selectDithering(fb);

    int listenFd = createControlSocket(kSocketName);
    if (listenFd < 0) return 1;
    int eventListenFd = createControlSocket(kEventSocketName);
    if (eventListenFd < 0) return 1;

    int touchFd = open(kTouchDev, O_RDONLY | O_NONBLOCK);
    if (touchFd < 0) {
        LOGE("cannot open touch %s: %s", kTouchDev, strerror(errno));
    } else if (!grabInput(touchFd, true)) {
        LOGE("cannot grab touch %s: %s", kTouchDev, strerror(errno));
    }
    int powerFd = open(kPowerDev, O_RDONLY | O_NONBLOCK);
    if (powerFd < 0) {
        LOGE("cannot open power %s: %s", kPowerDev, strerror(errno));
    } else if (!grabInput(powerFd, true)) {
        LOGE("cannot grab power %s: %s", kPowerDev, strerror(errno));
    }
    int frontTouchFd = open(kFrontTouchDev, O_RDONLY | O_NONBLOCK);
    if (frontTouchFd < 0) {
        LOGE("cannot open front touch %s: %s", kFrontTouchDev, strerror(errno));
    }

    bool epdActive = false;
    TouchState touch;
    int eventClient = -1;

    std::vector<uint8_t> previous;
    bool spinnerActive = true;
    const int64_t spinnerStart = nowMs();
    int64_t lastSpinner = 0;
    LOGI("boot spinner on");
    LOGI("ready (socket %s)", kSocketName);

    while (true) {
        if (spinnerActive && nowMs() - lastSpinner >= 120) {
            drawBootSpinner(fb, spinnerStart);
            lastSpinner = nowMs();
        }
        fd_set rfds;
        FD_ZERO(&rfds);
        FD_SET(listenFd, &rfds);
        FD_SET(eventListenFd, &rfds);
        if (touchFd >= 0) FD_SET(touchFd, &rfds);
        if (powerFd >= 0) FD_SET(powerFd, &rfds);
        int maxFd = listenFd;
        if (eventListenFd > maxFd) maxFd = eventListenFd;
        if (touchFd > maxFd) maxFd = touchFd;
        if (powerFd > maxFd) maxFd = powerFd;
        struct timeval tv;
        tv.tv_sec = 0;
        tv.tv_usec = 100000;
        int r = select(maxFd + 1, &rfds, nullptr, nullptr, &tv);
        if (r > 0 && FD_ISSET(listenFd, &rfds)) {
            int client = accept(listenFd, nullptr, nullptr);
            if (client >= 0) {
                handleClient(client, fb, &previous);
                close(client);
                if (spinnerActive && previous.size() ==
                        static_cast<size_t>(kWidth) * kHeight) {
                    spinnerActive = false;
                    LOGI("boot spinner off (first shell frame)");
                }
            }
        }
        if (r > 0 && FD_ISSET(eventListenFd, &rfds)) {
            int client = accept(eventListenFd, nullptr, nullptr);
            if (client >= 0) {
                if (eventClient >= 0) close(eventClient);
                eventClient = client;
                sendEvent(eventClient, 2, epdActive ? 1 : 0, 0, 0);
            }
        }
        if (r > 0 && touchFd >= 0 && FD_ISSET(touchFd, &rfds)) {
            processTouch(touchFd, &touch, eventClient, epdActive);
        }
        if (r > 0 && powerFd >= 0 && FD_ISSET(powerFd, &rfds)) {
            processPower(powerFd, &epdActive, eventClient, frontTouchFd);
        }
    }
    return 0;
}
