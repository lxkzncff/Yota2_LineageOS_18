/*
 * Minimal legacy sensors HAL used only for bring-up while the real Yota
 * sensor stack (sensor1/sensors.qcom) is being sorted out.  It reports an
 * empty sensor list, which lets SensorService start without aborting on the
 * partial list returned by the msm8974 HAL when sensor1 is unavailable.
 *
 * This file deliberately does not include Android headers so it can be built
 * as a tiny standalone .so with the prebuilt cross-compiler.  The structures
 * below mirror hardware.h/sensors.h ABI.
 */

typedef unsigned char uint8_t;
typedef unsigned short uint16_t;
typedef unsigned int uint32_t;
typedef unsigned long size_t;
typedef int int32_t;
typedef long long int64_t;

#define NULL ((void*)0)
#define HARDWARE_MODULE_TAG 0x48574d54u  /* 'HWMT' */
#define HARDWARE_DEVICE_TAG 0x48574454u  /* 'HWDT' */
#define HARDWARE_MAKE_API_VERSION(maj, min) ((((maj) & 0xff) << 8) | ((min) & 0xff))
#define HARDWARE_MAKE_API_VERSION_2(maj, min, hdr) \
    ((((maj) & 0xff) << 24) | (((min) & 0xff) << 16) | ((hdr) & 0xffff))
#define HARDWARE_HAL_API_VERSION HARDWARE_MAKE_API_VERSION(1, 0)
#define SENSORS_MODULE_API_VERSION_0_1 HARDWARE_MAKE_API_VERSION(0, 1)
#define SENSORS_DEVICE_API_VERSION_1_3 HARDWARE_MAKE_API_VERSION_2(1, 3, 1)
#define SENSORS_HARDWARE_POLL "poll"
#define SENSORS_HARDWARE_MODULE_ID "sensors"
/* libhardware looks up this symbol with dlsym(). */
#define HAL_MODULE_INFO_SYM HMI

struct hw_module_t;
struct hw_device_t;
struct sensors_poll_device_t;
struct sensors_poll_device_1;
struct sensors_event_t;
struct sensor_t;

struct hw_module_methods_t {
    int (*open)(const struct hw_module_t* module, const char* id,
                struct hw_device_t** device);
};

struct hw_module_t {
    uint32_t tag;
    uint16_t module_api_version;
    uint16_t hal_api_version;
    const char* id;
    const char* name;
    const char* author;
    struct hw_module_methods_t* methods;
    void* dso;
    uint32_t reserved[32 - 7];
};

struct hw_device_t {
    uint32_t tag;
    uint32_t version;
    struct hw_module_t* module;
    uint32_t reserved[12];
    int (*close)(struct hw_device_t* device);
};

struct sensors_module_t {
    struct hw_module_t common;
    int (*get_sensors_list)(struct sensors_module_t* module,
                            struct sensor_t const** list);
    int (*set_operation_mode)(unsigned int mode);
};

struct sensor_t {
    const char* name;
    const char* vendor;
    int version;
    int handle;
    int type;
    float maxRange;
    float resolution;
    float power;
    int32_t minDelay;
    uint32_t fifoReservedEventCount;
    uint32_t fifoMaxEventCount;
    const char* stringType;
    const char* requiredPermission;
    int32_t maxDelay;
    uint32_t flags;
    void* reserved[2];
};

struct sensors_poll_device_t {
    struct hw_device_t common;
    int (*activate)(struct sensors_poll_device_t* dev, int sensor_handle,
                    int enabled);
    int (*setDelay)(struct sensors_poll_device_t* dev, int sensor_handle,
                    int64_t sampling_period_ns);
    int (*poll)(struct sensors_poll_device_t* dev, struct sensors_event_t* data,
                int count);
};

typedef struct sensors_poll_device_1 {
    union {
        struct sensors_poll_device_t v0;
        struct {
            struct hw_device_t common;
            int (*activate)(struct sensors_poll_device_t* dev,
                            int sensor_handle, int enabled);
            int (*setDelay)(struct sensors_poll_device_t* dev, int sensor_handle,
                            int64_t sampling_period_ns);
            int (*poll)(struct sensors_poll_device_t* dev,
                        struct sensors_event_t* data, int count);
        };
    };
    int (*batch)(struct sensors_poll_device_1* dev, int sensor_handle, int flags,
                 int64_t sampling_period_ns, int64_t max_report_latency_ns);
    int (*flush)(struct sensors_poll_device_1* dev, int sensor_handle);
    int (*inject_sensor_data)(struct sensors_poll_device_1* dev,
                              const struct sensors_event_t* data);
    int (*register_direct_channel)(struct sensors_poll_device_1* dev,
                                   void* mem, int channel_handle);
    int (*config_direct_report)(struct sensors_poll_device_1* dev,
                                int sensor_handle, int channel_handle,
                                const void* config);
    void (*reserved_procs[5])(void);
} sensors_poll_device_1_t;

extern void* calloc(size_t nmemb, size_t size);
extern void free(void* ptr);
extern int usleep(unsigned int usec);
extern int strcmp(const char* a, const char* b);
extern int open(const char* path, int flags, ...);
extern long write(int fd, const void* buf, unsigned long count);
extern int close(int fd);
extern unsigned long strlen(const char* s);

static void mock_log(const char* s) {
    int fd = open("/data/misc/sensors/mock.log", 0x441 /* O_WRONLY|O_CREAT|O_APPEND */, 0664);
    if (fd >= 0) {
        write(fd, s, strlen(s));
        close(fd);
    }
}

struct mock_device {
    struct sensors_poll_device_1 device;
};

static int mock_close(struct hw_device_t* dev) {
    free(dev);
    return 0;
}

static int mock_activate(struct sensors_poll_device_t* dev, int handle, int enabled) {
    mock_log("activate\n");
    return 0;
}

static int mock_set_delay(struct sensors_poll_device_t* dev, int handle, int64_t ns) {
    return 0;
}

static int mock_poll(struct sensors_poll_device_t* dev, struct sensors_event_t* data,
                     int count) {
    mock_log("poll\n");
    usleep(1000000);
    return 0;
}

static int mock_batch(struct sensors_poll_device_1* dev, int handle, int flags,
                      int64_t sampling_period_ns, int64_t max_report_latency_ns) {
    return 0;
}

static int mock_flush(struct sensors_poll_device_1* dev, int handle) {
    return 0;
}

static int mock_inject_sensor_data(struct sensors_poll_device_1* dev,
                                   const struct sensors_event_t* data) {
    return 0;
}

static int mock_register_direct_channel(struct sensors_poll_device_1* dev,
                                        void* mem, int channel_handle) {
    mock_log("register_direct_channel\n");
    return 0;
}

static int mock_config_direct_report(struct sensors_poll_device_1* dev,
                                     int sensor_handle, int channel_handle,
                                     const void* config) {
    mock_log("config_direct_report\n");
    return 0;
}

static int mock_open(const struct hw_module_t* module, const char* id,
                     struct hw_device_t** device) {
    mock_log("open\n");
    if (strcmp(id, SENSORS_HARDWARE_POLL) != 0) {
        return -22; /* -EINVAL */
    }
    struct mock_device* d = (struct mock_device*)calloc(1, sizeof(*d));
    if (d == NULL) {
        return -12; /* -ENOMEM */
    }
    d->device.common.tag = HARDWARE_DEVICE_TAG;
    d->device.common.version = SENSORS_DEVICE_API_VERSION_1_3;
    d->device.common.module = (struct hw_module_t*)module;
    d->device.common.close = mock_close;
    d->device.activate = mock_activate;
    d->device.setDelay = mock_set_delay;
    d->device.poll = mock_poll;
    d->device.batch = mock_batch;
    d->device.flush = mock_flush;
    d->device.inject_sensor_data = mock_inject_sensor_data;
    d->device.register_direct_channel = mock_register_direct_channel;
    d->device.config_direct_report = mock_config_direct_report;
    *device = &d->device.common;
    return 0;
}

static int mock_get_sensors_list(struct sensors_module_t* module,
                                 struct sensor_t const** list) {
    mock_log("get_sensors_list\n");
    static const struct sensor_t dummy = {
        .name = "Yota mock accelerometer",
        .vendor = "Yota debug",
        .version = 1,
        .handle = 1,
        .type = 1, /* SENSOR_TYPE_ACCELEROMETER */
        .maxRange = 1.0f,
        .resolution = 0.01f,
        .power = 1.0f,
        .minDelay = 10000,
        .fifoReservedEventCount = 0,
        .fifoMaxEventCount = 0,
        .stringType = "",
        .requiredPermission = "",
        .maxDelay = 0,
        .flags = 0,
        .reserved = { 0, 0 },
    };
    if (list != NULL) {
        *list = NULL;
    }
    return 0;
}

static struct hw_module_methods_t mock_methods = {
    .open = mock_open,
};

struct sensors_module_t HAL_MODULE_INFO_SYM = {
    .common = {
        .tag = HARDWARE_MODULE_TAG,
        .module_api_version = SENSORS_MODULE_API_VERSION_0_1,
        .hal_api_version = HARDWARE_HAL_API_VERSION,
        .id = SENSORS_HARDWARE_MODULE_ID,
        .name = "Yota mock sensors",
        .author = "Yota debug",
        .methods = &mock_methods,
    },
    .get_sensors_list = mock_get_sensors_list,
};
