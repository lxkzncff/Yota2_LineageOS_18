/*
 * IRSC helper using raw ARM EABI syscalls (no libc/sysroot needed).
 * Configures IPC Router security rules (ALL_SERVICE -> AID_NET_RAW) and
 * closes the IRSC port, which signals irsc_completion in DKernel and
 * unblocks QMI sendmsg (sensors.qcom, qmuxd).
 */
typedef unsigned int u32;
typedef unsigned long long u64;

#define SYS_exit   1
#define SYS_write  4
#define SYS_close  6
#define SYS_ioctl  54
#define SYS_socket 281

#define AF_MSM_IPC 27
#define SOCK_DGRAM 2

/* _IOR(0xC3, 5, struct config_sec_rules_args) with sizeof=16 */
#define IPC_ROUTER_IOCTL_CONFIG_SEC_RULES 0x8010C305u

struct config_sec_rules_args {
    int num_group_info;      /* 4 */
    u32 service_id;          /* 4 */
    u32 instance_id;         /* 4 */
    unsigned reserved;       /* 4 */
};

static long sys3(long nr, long a, long b, long c)
{
    register long r7 __asm__("r7") = nr;
    register long r0 __asm__("r0") = a;
    register long r1 __asm__("r1") = b;
    register long r2 __asm__("r2") = c;
    __asm__ volatile("svc #0" : "+r"(r0) : "r"(r1), "r"(r2), "r"(r7) : "memory");
    return r0;
}

static long sys1(long nr, long a)
{
    register long r7 __asm__("r7") = nr;
    register long r0 __asm__("r0") = a;
    __asm__ volatile("svc #0" : "+r"(r0) : "r"(r7) : "memory");
    return r0;
}

static unsigned int slen(const char *s)
{
    unsigned int n = 0;
    while (s[n]) n++;
    return n;
}

static void puts_raw(const char *s)
{
    sys3(SYS_write, 1, (long)s, (long)slen(s));
}

void _start(void)
{
    long fd = sys3(SYS_socket, AF_MSM_IPC, SOCK_DGRAM, 0);
    if (fd < 0) {
        puts_raw("irsc: socket failed\n");
        sys1(SYS_exit, 2);
    }

    struct {
        struct config_sec_rules_args args; /* 16 bytes */
        u32 group_id;                      /* gid_t */
    } buf;
    buf.args.num_group_info = 1;
    buf.args.service_id = 0xFFFFFFFFu;     /* ALL_SERVICE */
    buf.args.instance_id = 0xFFFFFFFFu;    /* ALL_INSTANCE */
    buf.args.reserved = 0;
    buf.group_id = 3004;                   /* AID_NET_RAW */

    long rc = sys3(SYS_ioctl, fd, (long)IPC_ROUTER_IOCTL_CONFIG_SEC_RULES, (long)&buf);
    sys1(SYS_close, fd); /* closes IRSC port -> signal_irsc_completion() */
    if (rc < 0) {
        puts_raw("irsc: ioctl failed\n");
        sys1(SYS_exit, 1);
    }
    puts_raw("irsc: configured ALL_SERVICE->AID_NET_RAW, IRSC signaled\n");
    sys1(SYS_exit, 0);
}
