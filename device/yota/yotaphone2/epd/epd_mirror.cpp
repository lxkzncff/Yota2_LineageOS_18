// EPD mirror daemon for YotaPhone 2 (Epson S1D13522, fb "s1d13522fb").
//
// Captures the front display with /system/bin/screencap, converts it to
// greyscale, downscales it to the EPD resolution and writes the pixels into
// the EPD framebuffer.  The in-kernel s1d13522 driver performs the dithering
// (dithering_select) and the panel update through FB deferred IO.
//
// Controlled through the abstract UNIX socket "epd_mirror":
//   "on" / "off" / "status"  ->  replies "on\n" or "off\n".

#define LOG_TAG "epd-mirror"

#include <android/log.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/fb.h>
#include <signal.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/select.h>
#include <sys/socket.h>
#include <sys/types.h>
#include <sys/un.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#include <string>
#include <vector>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr const char* kFbName = "s1d13522fb";
constexpr const char* kSocketName = "epd_mirror";
constexpr int kPeriodMs = 800;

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

struct Frame {
    int width = 0;
    int height = 0;
    std::vector<uint8_t> rgba;
};

int64_t nowMs() {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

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

bool writeFull(int fd, const char* data, size_t size) {
    size_t done = 0;
    while (done < size) {
        ssize_t n = write(fd, data + done, size - done);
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

bool captureFrame(Frame* frame) {
    int pipefd[2];
    if (pipe(pipefd) != 0) return false;

    pid_t pid = fork();
    if (pid < 0) {
        close(pipefd[0]);
        close(pipefd[1]);
        return false;
    }
    if (pid == 0) {
        close(pipefd[0]);
        if (dup2(pipefd[1], STDOUT_FILENO) < 0) _exit(126);
        int devnull = open("/dev/null", O_WRONLY);
        if (devnull >= 0) {
            dup2(devnull, STDERR_FILENO);
            close(devnull);
        }
        close(pipefd[1]);
        execl("/system/bin/screencap", "screencap", static_cast<char*>(nullptr));
        _exit(127);
    }
    close(pipefd[1]);

    uint32_t header[4] = {};
    bool ok = readFull(pipefd[0], header, sizeof(header));
    if (ok) {
        uint32_t width = header[0];
        uint32_t height = header[1];
        uint32_t format = header[2];
        if (width == 0 || height == 0 || width > 4096 || height > 4096 ||
            format != 1 /* RGBA_8888 */) {
            LOGE("unexpected screencap header %ux%u fmt=%u", width, height, format);
            ok = false;
        } else {
            frame->width = static_cast<int>(width);
            frame->height = static_cast<int>(height);
            frame->rgba.resize(static_cast<size_t>(width) * height * 4);
            ok = readFull(pipefd[0], frame->rgba.data(), frame->rgba.size());
        }
    }
    close(pipefd[0]);

    int status = 0;
    if (waitpid(pid, &status, 0) < 0) {
        ok = false;
    } else if (!WIFEXITED(status) || WEXITSTATUS(status) != 0) {
        LOGE("screencap exited with status %d", WEXITSTATUS(status));
        ok = false;
    }
    return ok;
}

void convertToGray(const Frame& frame, int outWidth, int outHeight,
                   std::vector<uint8_t>* gray) {
    gray->resize(static_cast<size_t>(outWidth) * outHeight);
    const int sw = frame.width;
    const int sh = frame.height;
    const bool exactTwo = (sw == outWidth * 2 && sh == outHeight * 2);

    for (int y = 0; y < outHeight; y++) {
        for (int x = 0; x < outWidth; x++) {
            uint32_t sum = 0;
            uint32_t count = 0;
            if (exactTwo) {
                for (int dy = 0; dy < 2; dy++) {
                    for (int dx = 0; dx < 2; dx++) {
                        const uint8_t* p = &frame.rgba[
                            (static_cast<size_t>(2 * y + dy) * sw + (2 * x + dx)) * 4];
                        sum += 77u * p[0] + 150u * p[1] + 29u * p[2];
                        count += 256u;
                    }
                }
            } else {
                int sx = static_cast<int>(static_cast<int64_t>(x) * sw / outWidth);
                int sy = static_cast<int>(static_cast<int64_t>(y) * sh / outHeight);
                const uint8_t* p =
                    &frame.rgba[(static_cast<size_t>(sy) * sw + sx) * 4];
                sum = 77u * p[0] + 150u * p[1] + 29u * p[2];
                count = 256u;
            }
            (*gray)[static_cast<size_t>(y) * outWidth + x] =
                static_cast<uint8_t>(sum / count);
        }
    }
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

int createControlSocket() {
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) {
        LOGE("socket failed: %s", strerror(errno));
        return -1;
    }
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    addr.sun_path[0] = '\0';
    snprintf(addr.sun_path + 1, sizeof(addr.sun_path) - 1, "%s", kSocketName);
    socklen_t len = static_cast<socklen_t>(
        offsetof(struct sockaddr_un, sun_path) + 1 + strlen(kSocketName));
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

    int listenFd = createControlSocket();
    if (listenFd < 0) return 1;

    Frame frame;
    std::vector<uint8_t> gray;
    std::vector<uint8_t> prevGray;
    bool mirroring = false;
    int64_t nextCapture = 0;

    LOGI("ready (socket %s)", kSocketName);

    while (true) {
        fd_set rfds;
        FD_ZERO(&rfds);
        FD_SET(listenFd, &rfds);
        struct timeval tv;
        tv.tv_sec = 0;
        tv.tv_usec = 100000;
        int r = select(listenFd + 1, &rfds, nullptr, nullptr, &tv);
        if (r > 0 && FD_ISSET(listenFd, &rfds)) {
            int client = accept(listenFd, nullptr, nullptr);
            if (client >= 0) {
                char buf[64] = {};
                ssize_t n = read(client, buf, sizeof(buf) - 1);
                if (n > 0) {
                    std::string cmd(buf, static_cast<size_t>(n));
                    while (!cmd.empty() &&
                           (cmd.back() == '\n' || cmd.back() == '\r' ||
                            cmd.back() == ' ')) {
                        cmd.pop_back();
                    }
                    if (cmd == "on") {
                        mirroring = true;
                        nextCapture = 0;
                    } else if (cmd == "off") {
                        mirroring = false;
                    } else if (cmd != "status") {
                        LOGE("unknown command '%s'", cmd.c_str());
                    }
                    const char* reply = mirroring ? "on\n" : "off\n";
                    writeFull(client, reply, strlen(reply));
                }
                close(client);
            }
        }
        if (mirroring) {
            int64_t now = nowMs();
            if (now >= nextCapture) {
                if (captureFrame(&frame)) {
                    convertToGray(frame, fb.xres, fb.yres, &gray);
                    if (gray != prevGray) {
                        writeGrayToFb(fb, gray);
                        prevGray = gray;
                    }
                }
                nextCapture = now + kPeriodMs;
            }
        }
    }
    return 0;
}
