/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/*
 * vnet.c - Virtual Network, Port Remap, DNS Redirect & 108-Byte AF_UNIX Remap
 *
 * Freestanding AArch64/x86_64/ARMv7 Linux (NO libc calls).
 * Safe for tiny-stack, async-signal-safe SIGSYS contexts (< 512 B stack frame;
 * AF_UNIX path resolution and sockaddr_un construction use ulexec_scratch_t).
 */

#include "ulexec.h"

#define U_AF_UNIX            1U
#ifndef U_AF_INET
#define U_AF_INET            2U
#endif
#ifndef U_AF_INET6
#define U_AF_INET6           10U
#endif

/* 127.0.0.1 and 127.0.0.11 in network byte order represented as little-endian uint32_t. */
#define U_LOOPBACK_IP_BE     0x0100007fU
#define U_DOCKER_DNS_IP_BE   0x0b00007fU
#define U_DNS_PORT           53U

#define U_EADDRINUSE         98L
#define U_ECONNREFUSED       111L
#define U_EINPROGRESS        115L

#define U_LOCK_EX            2L
#define U_LOCK_UN            8L

#define U_SOL_SOCKET         1L
#define U_SO_TYPE            3L
#define U_SO_ERROR           4L
#define U_SO_ACCEPTCONN      30L
#define U_SCM_RIGHTS         1
#define U_SCM_CREDENTIALS    2
#define U_SOCK_STREAM        1L
#define U_SOCK_DGRAM         2L
#define U_SOCK_NONBLOCK      04000L
#define U_SOCK_CLOEXEC       02000000L

#define U_IPPROTO_IPV6       41L
#define U_IPV6_V6ONLY        26L

#define U_POLLOUT            0x0004
#define U_POLLERR            0x0008
#define U_POLLHUP            0x0010

#define U_S_IFMT             0170000U
#define U_S_IFDIR            0040000U
#define U_S_IFSOCK           0140000U
#define U_W_OK               2
#define U_X_OK               1
#define U_RENAME_EXCHANGE    2U

#define U_FD_CLOEXEC         1L
#define U_MSG_PEEK           0x0002L
#define U_MSG_CTRUNC         0x0008
#define U_MSG_TRUNC          0x0020L
#define U_MSG_DONTWAIT       0x0040L

#define U_SIOCGIFNAME        0x8910UL
#define U_SIOCGIFCONF        0x8912UL
#define U_SIOCGIFFLAGS       0x8913UL
#define U_SIOCGIFADDR        0x8915UL
#define U_SIOCGIFDSTADDR     0x8917UL
#define U_SIOCGIFBRDADDR     0x8919UL
#define U_SIOCGIFNETMASK     0x891bUL
#define U_SIOCGIFMTU         0x8921UL
#define U_SIOCGIFHWADDR      0x8927UL
#define U_SIOCGIFINDEX       0x8933UL
#define U_SIOCGIFTXQLEN      0x8942UL

/* Linux asm-generic termios / termios2 ioctls (identical on aarch64/x86_64/armv7l). */
#define U_TCGETS             0x5401U
#define U_TCSETS             0x5402U
#define U_TCSETSW            0x5403U
#define U_TCSETSF            0x5404U
#define U_TCGETS2            0x802c542aU
#define U_TCSETS2            0x402c542bU
#define U_TCSETSW2           0x402c542cU
#define U_TCSETSF2           0x402c542dU
#define U_CBAUD              0x0000100fU
#define U_CBAUDEX            0x00001000U
#define U_BOTHER             0x00001000U
#define U_CIBAUD             0x100f0000U
#define U_IBSHIFT            16U

#define U_IFF_UP             0x0001U
#define U_IFF_LOOPBACK       0x0008U
#define U_ARPHRD_ETHER       1U
#define U_ARPHRD_LOOPBACK    772U

#define U_NLMSG_ERROR        2U
#define U_NLMSG_DONE         3U
#define U_NLM_F_REQUEST      0x0001U
#define U_NLM_F_MULTI        0x0002U
#define U_NLM_F_DUMP         0x0300U
#define U_RTM_NEWLINK        16U
#define U_RTM_GETLINK        18U
#define U_RTM_GETADDR        22U
#define U_IFLA_ADDRESS       1U
#define U_IFLA_BROADCAST     2U
#define U_IFLA_IFNAME        3U
#define U_IFLA_MTU           4U
#define U_IFLA_OPERSTATE     16U
#define U_IF_OPER_DOWN       2U
#define U_IF_OPER_UP         6U

/* Fallback syscall numbers if ulexec.h does not define them yet. */
#ifndef U_NR_setsockopt
#if defined(__aarch64__)
#define U_NR_setsockopt      208
#elif defined(__x86_64__)
#define U_NR_setsockopt      54
#elif defined(__arm__)
#define U_NR_setsockopt      294
#endif
#endif

#ifndef U_NR_sendmsg
#if defined(__aarch64__)
#define U_NR_sendmsg         211
#elif defined(__x86_64__)
#define U_NR_sendmsg         46
#elif defined(__arm__)
#define U_NR_sendmsg         296
#endif
#endif

#ifndef U_NR_recvmmsg
#if defined(__aarch64__)
#define U_NR_recvmmsg        243
#elif defined(__x86_64__)
#define U_NR_recvmmsg        299
#elif defined(__arm__)
#define U_NR_recvmmsg        365
#endif
#endif

#ifndef U_NR_sendmmsg
#if defined(__aarch64__)
#define U_NR_sendmmsg        269
#elif defined(__x86_64__)
#define U_NR_sendmmsg        307
#elif defined(__arm__)
#define U_NR_sendmmsg        374
#endif
#endif

typedef struct {
    uint16_t sin_family;
    uint16_t sin_port;
    uint32_t sin_addr;
    uint8_t  sin_zero[8];
} u_sockaddr_in_t;

typedef struct {
    uint16_t sun_family;
    char     sun_path[108];
} u_sockaddr_un_t;

typedef struct {
    int   fd;
    short events;
    short revents;
} u_pollfd_t;

#if defined(__arm__)
typedef struct {
    void    *msg_name;
    uint32_t msg_namelen;
    void    *msg_iov;
    uint32_t msg_iovlen;
    void    *msg_control;
    uint32_t msg_controllen;
    int      msg_flags;
} u_msghdr_t;

typedef struct {
    u_msghdr_t msg_hdr;
    uint32_t   msg_len;
} u_mmsghdr_t;

_Static_assert(sizeof(u_msghdr_t) == 28, "32-bit msghdr must be 28 bytes");
_Static_assert(sizeof(u_mmsghdr_t) == 32, "32-bit mmsghdr must be 32 bytes");
#else
typedef struct {
    void    *msg_name;
    uint32_t msg_namelen;
    uint32_t _pad0;
    void    *msg_iov;
    size_t   msg_iovlen;
    void    *msg_control;
    size_t   msg_controllen;
    int      msg_flags;
    int      _pad1;
} u_msghdr_t;

typedef struct {
    u_msghdr_t msg_hdr;
    uint32_t   msg_len;
    uint32_t   _pad;
} u_mmsghdr_t;

_Static_assert(sizeof(u_msghdr_t) == 56, "64-bit msghdr must be 56 bytes");
_Static_assert(sizeof(u_mmsghdr_t) == 64, "64-bit mmsghdr must be 64 bytes");
#endif

_Static_assert(sizeof(u_sockaddr_in_t) == 16, "sockaddr_in must be 16 bytes");
_Static_assert(sizeof(u_sockaddr_un_t) == 110, "sockaddr_un must be 110 bytes");

typedef struct {
    int32_t  pid;
    uint32_t uid;
    uint32_t gid;
} u_ucred_t;
_Static_assert(sizeof(u_ucred_t) == 12U, "ucred must be 12 bytes");

typedef struct {
    size_t  cmsg_len;   /* 8B on LP64, 4B on ILP32 (armv7l) */
    int32_t cmsg_level;
    int32_t cmsg_type;
} u_cmsghdr_t;
#if defined(__arm__)
_Static_assert(sizeof(u_cmsghdr_t) == 12U, "32-bit cmsghdr must be 12 bytes");
#else
_Static_assert(sizeof(u_cmsghdr_t) == 16U, "64-bit cmsghdr must be 16 bytes");
#endif

typedef struct {
    void  *iov_base;
    size_t iov_len;
} u_iovec_t;

typedef struct {
    uint16_t nl_family;
    uint16_t nl_pad;
    uint32_t nl_pid;
    uint32_t nl_groups;
} u_sockaddr_nl_t;

typedef struct {
    uint32_t nlmsg_len;
    uint16_t nlmsg_type;
    uint16_t nlmsg_flags;
    uint32_t nlmsg_seq;
    uint32_t nlmsg_pid;
} u_nlmsghdr_t;

typedef struct {
    uint8_t  ifi_family;
    uint8_t  __ifi_pad;
    uint16_t ifi_type;
    int32_t  ifi_index;
    uint32_t ifi_flags;
    uint32_t ifi_change;
} u_ifinfomsg_t;

typedef struct {
    uint16_t rta_len;
    uint16_t rta_type;
} u_rtattr_t;

#if defined(__arm__)
_Static_assert(sizeof(u_iovec_t) == 8, "32-bit iovec must be 8 bytes");
#else
_Static_assert(sizeof(u_iovec_t) == 16, "64-bit iovec must be 16 bytes");
#endif
_Static_assert(sizeof(u_sockaddr_nl_t) == 12, "sockaddr_nl must be 12 bytes");
_Static_assert(sizeof(u_nlmsghdr_t) == 16, "nlmsghdr must be 16 bytes");
_Static_assert(sizeof(u_ifinfomsg_t) == 16, "ifinfomsg must be 16 bytes");
_Static_assert(sizeof(u_rtattr_t) == 4, "rtattr must be 4 bytes");

/* =========================================================================
 * Signal-Safe, Fork-Safe Spinlock & Socket Tracking Tables
 * ========================================================================= */

static volatile uint32_t g_vnet_lock = 0U;

static uint64_t vnet_fd_inode(int fd) {
    if (fd < 0) {
        return 0ULL;
    }
    uint8_t stbuf[160];
    if (raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)stbuf, 0, 0, 0, 0) != 0) {
        return 0ULL;
    }
    uint32_t mode = 0U;
    u_memcpy(&mode, stbuf + U_STAT_MODE_OFFSET, sizeof(mode));
    if ((mode & U_S_IFMT) != U_S_IFSOCK) {
        return 0ULL;
    }
    uint64_t ino = 0ULL;
    u_memcpy(&ino, stbuf + U_STAT_INO_OFFSET, sizeof(ino));
    return ino;
}

#define VNET_BIND_SLOTS      64
#define VNET_LISTENER_SLOTS  64
#define VNET_UNIX_CACHE      16

#define VNET_V6_ORIG_NONE     0U
#define VNET_V6_ORIG_ANY      1U
#define VNET_V6_ORIG_LOOPBACK 2U
#define VNET_V6F_V6ONLY_OVR   1U
#define VNET_V6F_PEER_LO6     2U

typedef struct {
    int      fd;
    uint16_t mapped_port;
    uint16_t orig_port;
    uint8_t  remapped;
    uint8_t  in_use;
    uint8_t  v6_orig_kind;
    uint8_t  v6_flags;
    uint64_t ino;
} vnet_bind_rec_t;

typedef struct {
    int      fd;
    uint16_t mapped_port;
    uint16_t orig_port;
    uint8_t  family;
    uint8_t  in_use;
    uint16_t _pad;
    uint32_t ip4_be;
    uint8_t  ip6[16];
    uint64_t ino;
} vnet_listener_rec_t;

typedef struct {
    int      fd;
    int      in_use;
    uint64_t ino;
    char     shadow_path[112];
    char     vpath[112];
} vnet_unix_rec_t;

static vnet_bind_rec_t     g_bind_recs[VNET_BIND_SLOTS];
static uint32_t            g_bind_cursor = 0;
static vnet_listener_rec_t g_listeners[VNET_LISTENER_SLOTS];
static uint32_t            g_listener_cursor = 0;
static vnet_unix_rec_t     g_unix_recs[VNET_UNIX_CACHE];
static uint32_t            g_unix_cursor = 0;

#define VNET_MAX_NL_SOCKS    4
#define VNET_NL_BUF_SIZE     8192U

typedef struct {
    int      in_use;
    int      fd;
    uint64_t ino;
    uint32_t nl_pid;
    uint32_t pending_off;
    uint32_t pending_len;
    uint8_t  wake_queued;
    uint8_t  _pad[3];
    uint8_t  buf[VNET_NL_BUF_SIZE];
} vnet_nl_sock_t;

static vnet_nl_sock_t      g_nl_socks[VNET_MAX_NL_SOCKS];
static uint32_t            g_nl_cursor = 0U;
static volatile int        g_nl_active = 0;

static void vnet_recompute_nl_active_locked(void) {
    int active = 0;
    for (int i = 0; i < VNET_MAX_NL_SOCKS; i++) {
        if (g_nl_socks[i].in_use) {
            active = 1;
            break;
        }
    }
    u_atomic_store_rel(&g_nl_active, active);
}

/* #5 Non-root ping: SOCK_RAW IPPROTO_ICMP / IPPROTO_ICMPV6 -> SOCK_DGRAM fallback. */
#define VNET_MAX_ICMP_SOCKS  8
#define U_SOL_RAW            255
#define U_ICMP_FILTER        1
#define U_IPV6_CHECKSUM      7
#define U_ICMPV6_FILTER      1
#define U_IPPROTO_IP         0
#define U_IP_TTL             2
#define U_IP_RECVTTL         12

typedef struct {
    int      in_use;
    int      fd;
    uint64_t ino;
    uint16_t family;
    uint8_t  echo_id_hi;
    uint8_t  echo_id_lo;
    uint8_t  has_echo_id;
    uint8_t  _pad[3];
} vnet_icmp_sock_t;

static vnet_icmp_sock_t    g_icmp_socks[VNET_MAX_ICMP_SOCKS];
static uint32_t            g_icmp_cursor = 0U;
static volatile int        g_icmp_active = 0;

static void vnet_recompute_icmp_active_locked(void) {
    int active = 0;
    for (int i = 0; i < VNET_MAX_ICMP_SOCKS; i++) {
        if (g_icmp_socks[i].in_use) {
            active = 1;
            break;
        }
    }
    u_atomic_store_rel(&g_icmp_active, active);
}

static int vnet_is_v4mapped_v6(const uint8_t ip6[16], uint32_t *out_v4_be);
static int vnet_is_in6_any(const uint8_t ip6[16]);
static int vnet_is_in6_loopback(const uint8_t ip6[16]);
static uint32_t vnet_v6_shadow_ip_be(void);

/* =========================================================================
 * Passive Zero-Race Shared Listener Table (<shm_dir>/.vnet_listeners.bin)
 * Eliminates bind(pfd) probe race in connect()/sendto()/sendmsg()
 * and supports IPV6_V6ONLY=1 container listener discovery.
 * ========================================================================= */

#define VNET_SHM_MAGIC        0x564E4554U /* "VNET" */
#define VNET_SHM_MAX_SLOTS    128
#define VNET_BOUND_V4         1
#define VNET_BOUND_V6ONLY     2
#define VNET_BOUND_V6_SHADOW  4
#define VNET_BOUND_V6_PRIMARY 8

typedef struct {
    uint32_t in_use;
    int32_t  pid;         /* host PID that bound socket */
    int32_t  fd;          /* bound fd in pid */
    uint16_t family;      /* AF_INET or AF_INET6 */
    uint16_t sock_type;   /* SOCK_STREAM or SOCK_DGRAM */
    uint16_t mapped_port; /* actual host-order bound port */
    uint16_t orig_port;   /* guest-requested host-order port */
    uint32_t ip4_be;      /* bound IPv4 (network order; or extracted from ::ffff:v4) */
    uint8_t  is_v6only;   /* 1 if native IPv6 or shadow-IPv6 listener */
    uint8_t  remapped;    /* 1 if privileged port was offset */
    uint8_t  v6_orig_kind;/* VNET_V6_ORIG_* */
    uint8_t  v6_flags;    /* VNET_V6F_* (persisted across execve) */
    uint64_t ino;         /* fstat(fd).st_ino for same-PID close/reuse eviction */
    uint8_t  ip6[16];     /* bound IPv6 address (valid when family == AF_INET6) */
} vnet_shm_listener_t;

typedef struct {
    volatile uint32_t   magic;
    uint32_t            _pad0;
    volatile uint64_t   lock_owner __attribute__((aligned(8))); /* ((uint64_t)pid << 32) | tid */
    uint32_t            cursor;
    uint32_t            _pad1;
    vnet_shm_listener_t slots[VNET_SHM_MAX_SLOTS];
} vnet_shm_table_t;

static vnet_shm_table_t *volatile g_vnet_shm_tbl = NULL;
static vnet_shm_listener_t        g_local_pub_listeners[VNET_SHM_MAX_SLOTS];
static uint32_t                   g_local_pub_cursor = 0U;
static volatile uint32_t          g_vnet_local_tracked = 0U;
static volatile uint32_t          g_vnet_shm_tracked   = 0U;

static uint32_t vnet_has_shm_tracked_locked(const vnet_shm_table_t *tbl, int32_t my_pid) {
    for (int i = 0; i < VNET_SHM_MAX_SLOTS; i++) {
        if (tbl->slots[i].in_use && tbl->slots[i].pid == my_pid) {
            return 1U;
        }
    }
    return 0U;
}

static long vnet_flock_retry(int fd, long op) {
    long r;
    do {
        r = raw_syscall(U_NR_flock, fd, op, 0, 0, 0, 0);
    } while (r == -U_EINTR);
    return r;
}

static __attribute__((noinline)) vnet_shm_table_t *vnet_ensure_shm_table(int create) {
    if (g_state.cfg.shm_dir[0] == '\0') {
        return NULL;
    }
    vnet_shm_table_t *tbl = g_vnet_shm_tbl;
    if (tbl != NULL) {
        return tbl;
    }

    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    tbl = g_vnet_shm_tbl;
    if (tbl == NULL) {
        const char *dir = g_state.cfg.shm_dir;
        size_t dlen = u_strlen(dir);
        while (dlen > 1U && dir[dlen - 1U] == '/') {
            dlen--;
        }
        static const char fname[] = "/.vnet_listeners.bin";
        size_t flen = sizeof(fname) - 1U;
        char path[192];
        if (dlen > 0U && dlen + flen + 1U <= sizeof(path)) {
            u_memcpy(path, dir, dlen);
            u_memcpy(path + dlen, fname, flen + 1U);

            if (create) {
                raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)dir, 0700, 0, 0, 0);
            }
            long oflags = U_O_RDWR | U_O_NOFOLLOW | U_O_CLOEXEC | (create ? U_O_CREAT : 0);
            long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                                  oflags, 0600, 0, 0);
            if (fd >= 0) {
                vnet_flock_retry((int)fd, U_LOCK_EX);
                uint8_t stbuf[160];
                int64_t cur_sz = 0;
                if (raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)stbuf, 0, 0, 0, 0) == 0) {
                    u_memcpy(&cur_sz, stbuf + U_STAT_SIZE_OFFSET, sizeof(cur_sz));
                }
                size_t pg = g_state.page_size ? g_state.page_size : 4096U;
                size_t map_sz = (sizeof(vnet_shm_table_t) + pg - 1U) & ~(pg - 1U);
                int ok = 1;
                if (cur_sz < (int64_t)map_sz) {
                    if (!create ||
                        raw_syscall(U_NR_ftruncate, fd, (long)map_sz, 0, 0, 0, 0) < 0) {
                        ok = 0;
                    }
                }
                if (ok) {
                    long addr = u_sys_mmap(0, map_sz, U_PROT_READ | U_PROT_WRITE,
                                           U_MAP_SHARED, (int)fd, 0);
                    if ((uintptr_t)addr < (uintptr_t)(-4095L)) {
                        tbl = (vnet_shm_table_t *)(uintptr_t)addr;
                        if (u_atomic_load32_acq(&tbl->magic) != VNET_SHM_MAGIC) {
                            if (create) {
                                u_memset(tbl, 0, sizeof(*tbl));
                                u_atomic_store32_rel(&tbl->magic, VNET_SHM_MAGIC);
                            } else {
                                raw_syscall(U_NR_munmap, addr, (long)map_sz, 0, 0, 0, 0);
                                tbl = NULL;
                            }
                        }
                        if (tbl != NULL) {
                            /* Release flock/fd before taking tbl->lock_owner under g_vnet_lock. */
                            vnet_flock_retry((int)fd, U_LOCK_UN);
                            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
                            fd = -1;

                            int32_t  my_pid = (int32_t)u_host_pid();
                            uint64_t smask;
                            u_shared_futex_lock(&tbl->lock_owner, &smask);
                            g_vnet_shm_tbl = tbl;
                            if (vnet_has_shm_tracked_locked(tbl, my_pid)) {
                                u_atomic_store32_rel(&g_vnet_shm_tracked, 1U);
                            }
                            u_shared_futex_unlock(&tbl->lock_owner, smask);
                        }
                    }
                }
                if (fd >= 0) {
                    vnet_flock_retry((int)fd, U_LOCK_UN);
                    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
                }
            }
        }
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
    return tbl;
}

/* Stat /proc/<pid>/fd/<fd> (following the magic fd symlink) to verify a socket's live inode. */
static uint64_t vnet_proc_fd_inode(int32_t pid, int fd, long *out_err) {
    if (out_err) {
        *out_err = -U_EBADF;
    }
    if (pid <= 0 || fd < 0) {
        return 0ULL;
    }
    char pbuf[48];
    u_memcpy(pbuf, "/proc/", 6U);
    u_fmt_int(pid, pbuf + 6, 16U);
    size_t len = u_strlen(pbuf);
    u_memcpy(pbuf + len, "/fd/", 4U);
    len += 4U;
    u_fmt_int(fd, pbuf + len, sizeof(pbuf) - len);

    uint8_t stbuf[160];
    long sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)pbuf,
                          (long)(uintptr_t)stbuf, 0, 0, 0);
    if (out_err) {
        *out_err = sr;
    }
    if (sr != 0) {
        return 0ULL;
    }
    uint32_t mode = 0U;
    u_memcpy(&mode, stbuf + U_STAT_MODE_OFFSET, sizeof(mode));
    if ((mode & U_S_IFMT) != U_S_IFSOCK) {
        return 0ULL;
    }
    uint64_t ino = 0ULL;
    u_memcpy(&ino, stbuf + U_STAT_INO_OFFSET, sizeof(ino));
    return ino;
}

/*
 * Before evicting a listener slot whose original (pid, fd) exited
 * or closed (e.g. daemonizing bind()->fork()->parent exit, or dup()+close()),
 * scan same-UID /proc/<p>/fd/<f> entries via getdents64 + newfstatat to check if
 * ANY live process still holds an open socket with st_ino == rec->ino.
 * If found, adopt ownership (rec->pid = p; rec->fd = f) and return 1.
 */
static __attribute__((noinline)) int vnet_adopt_socket_inode(vnet_shm_listener_t *rec) {
    if (!rec || rec->ino == 0ULL) {
        return 0;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return 0;
    }

    int found = 0;
    long proc_dfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)"/proc",
                                U_O_RDONLY | U_O_DIRECTORY | U_O_CLOEXEC, 0, 0, 0);
    if (proc_dfd >= 0) {
        for (;;) {
            long nread = raw_syscall(U_NR_getdents64, proc_dfd,
                                     (long)(uintptr_t)sc->path_a,
                                     (long)sizeof(sc->path_a), 0, 0, 0);
            if (nread <= 0) {
                break;
            }
            long pos = 0;
            while (pos + 19 < nread && !found) {
                uint16_t reclen = 0;
                u_memcpy(&reclen, sc->path_a + pos + 16, sizeof(reclen));
                if (reclen < 20 || pos + reclen > nread) {
                    break;
                }
                const char *dname = sc->path_a + pos + 19;
                pos += reclen;

                if (dname[0] < '1' || dname[0] > '9') {
                    continue;
                }
                int pid = 0;
                if (u_parse_int(dname, &pid) != 0 || pid <= 0) {
                    continue;
                }

                char fddir[36];
                u_memcpy(fddir, "/proc/", 6U);
                u_fmt_int(pid, fddir + 6, 16U);
                size_t flen = u_strlen(fddir);
                u_memcpy(fddir + flen, "/fd", 4U);

                long fd_dfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)fddir,
                                          U_O_RDONLY | U_O_DIRECTORY | U_O_CLOEXEC, 0, 0, 0);
                if (fd_dfd < 0) {
                    continue;
                }

                for (;;) {
                    long fnread = raw_syscall(U_NR_getdents64, fd_dfd,
                                              (long)(uintptr_t)sc->path_b,
                                              (long)sizeof(sc->path_b), 0, 0, 0);
                    if (fnread <= 0) {
                        break;
                    }
                    long fpos = 0;
                    while (fpos + 19 < fnread && !found) {
                        uint16_t freclen = 0;
                        u_memcpy(&freclen, sc->path_b + fpos + 16, sizeof(freclen));
                        if (freclen < 20 || fpos + freclen > fnread) {
                            break;
                        }
                        const char *fdname = sc->path_b + fpos + 19;
                        fpos += freclen;

                        if (fdname[0] < '0' || fdname[0] > '9') {
                            continue;
                        }
                        int fnum = -1;
                        if (u_parse_int(fdname, &fnum) != 0 || fnum < 0) {
                            continue;
                        }

                        uint8_t stbuf[160];
                        if (raw_syscall(U_NR_newfstatat, fd_dfd, (long)(uintptr_t)fdname,
                                        (long)(uintptr_t)stbuf, 0, 0, 0) != 0) {
                            continue;
                        }
                        uint32_t mode = 0U;
                        uint64_t ino  = 0ULL;
                        u_memcpy(&mode, stbuf + U_STAT_MODE_OFFSET, sizeof(mode));
                        u_memcpy(&ino, stbuf + U_STAT_INO_OFFSET, sizeof(ino));
                        if ((mode & U_S_IFMT) == U_S_IFSOCK && ino == rec->ino) {
                            rec->pid = (int32_t)pid;
                            rec->fd  = (int32_t)fnum;
                            found = 1;
                            break;
                        }
                    }
                    if (found) {
                        break;
                    }
                }
                raw_syscall(U_NR_close, fd_dfd, 0, 0, 0, 0, 0);
            }
            if (found) {
                break;
            }
        }
        raw_syscall(U_NR_close, proc_dfd, 0, 0, 0, 0, 0);
    }

    ulexec_release_scratch(sc);
    return found;
}

static int vnet_shm_slot_is_alive(vnet_shm_listener_t *rec, int32_t my_pid) {
    if (!rec->in_use) {
        return 0;
    }
    if (rec->pid == my_pid) {
        uint64_t live_ino = vnet_fd_inode(rec->fd);
        if (live_ino != 0ULL && (rec->ino == 0ULL || live_ino == rec->ino)) {
            return 1;
        }
        /* Original fd closed/reused in my_pid: check if dup'd or inherited by a child. */
        if (rec->ino != 0ULL && vnet_adopt_socket_inode(rec)) {
            return 1;
        }
        return 0;
    }
    if (rec->pid <= 0) {
        return 0;
    }

    /* Fast 1-syscall path: stat /proc/<rec->pid>/fd/<rec->fd>
     * and verify st_ino == rec->ino (works across all same-UID container procs). */
    long sr = 0;
    uint64_t live_ino = vnet_proc_fd_inode(rec->pid, rec->fd, &sr);
    if (sr == 0 && live_ino != 0ULL && (rec->ino == 0ULL || live_ino == rec->ino)) {
        return 1;
    }
    if (sr == -U_EACCES || sr == -U_EPERM) {
        /* Non-dumpable same-UID process: fall back to kill(pid, 0) liveness check.
         * Require kr == 0 (never treat -EPERM from a different-UID PID reuse as alive!). */
        long kr = raw_syscall(U_NR_kill, (long)rec->pid, 0, 0, 0, 0, 0);
        if (kr == 0) {
            return 1;
        }
    }

    /* Process exited or closed/reused rec->fd: before evicting, check if a forked
     * daemon child or dup'd fd still holds rec->ino. */
    if (rec->ino != 0ULL && vnet_adopt_socket_inode(rec)) {
        return 1;
    }
    return 0;
}

static void vnet_pub_insert_slots(
    vnet_shm_listener_t *slots,
    uint32_t            *cursor_ptr,
    int32_t              my_pid,
    int                  fd,
    uint16_t             family,
    uint16_t             sock_type,
    uint32_t             ip4_be,
    const uint8_t       *ip6,
    int                  is_v6only,
    uint16_t             orig_port,
    uint16_t             mapped_port,
    int                  remapped,
    uint64_t             ino,
    uint8_t              v6_orig_kind,
    uint8_t              v6_flags
) {
    int slot = -1;
    for (int i = 0; i < VNET_SHM_MAX_SLOTS; i++) {
        if (!slots[i].in_use) {
            if (slot < 0) slot = i;
            continue;
        }
        if (slots[i].pid == my_pid && slots[i].fd == fd &&
            (slots[i].ino == ino || ino == 0ULL || slots[i].ino == 0ULL)) {
            slot = i;
            break;
        }
        if (!vnet_shm_slot_is_alive(&slots[i], my_pid)) {
            slots[i].in_use = 0U;
            if (slot < 0) slot = i;
        }
    }
    if (slot < 0) {
        slot = (int)(((*cursor_ptr)++) % VNET_SHM_MAX_SLOTS);
    }
    slots[slot].pid          = my_pid;
    slots[slot].fd           = fd;
    slots[slot].family       = family;
    slots[slot].sock_type    = sock_type;
    slots[slot].mapped_port  = mapped_port;
    slots[slot].orig_port    = orig_port;
    slots[slot].ip4_be       = ip4_be;
    slots[slot].is_v6only    = is_v6only ? 1U : 0U;
    slots[slot].remapped     = remapped ? 1U : 0U;
    slots[slot].v6_orig_kind = v6_orig_kind;
    slots[slot].v6_flags     = v6_flags;
    slots[slot].ino          = ino;
    if (ip6 != NULL) {
        u_memcpy(slots[slot].ip6, ip6, 16U);
    } else {
        u_memset(slots[slot].ip6, 0, 16U);
    }
    slots[slot].in_use = 1U;
}

static void vnet_record_pub_listener(
    int            fd,
    uint16_t       family,
    uint16_t       sock_type,
    uint32_t       ip4_be,
    const uint8_t *ip6,
    int            is_v6only,
    uint16_t       orig_port,
    uint16_t       mapped_port,
    int            remapped,
    uint64_t       ino,
    uint8_t        v6_orig_kind,
    uint8_t        v6_flags
) {
    if (mapped_port == 0U ||
        (sock_type != (uint16_t)U_SOCK_STREAM && sock_type != (uint16_t)U_SOCK_DGRAM)) {
        return;
    }

    int relevant = 0;
    if (family == U_AF_INET) {
        if (ip4_be == g_state.cfg.virt_ip_be || ip4_be == 0U || ip4_be == U_LOOPBACK_IP_BE) {
            relevant = 1;
        }
    } else if (family == U_AF_INET6 && ip6 != NULL) {
        uint32_t lv4 = 0;
        uint32_t shadow_ip = vnet_v6_shadow_ip_be();
        if (vnet_is_in6_any(ip6) || vnet_is_in6_loopback(ip6) ||
            (vnet_is_v4mapped_v6(ip6, &lv4) &&
             (lv4 == g_state.cfg.virt_ip_be || lv4 == 0U || lv4 == U_LOOPBACK_IP_BE ||
              (shadow_ip != 0U && lv4 == shadow_ip)))) {
            relevant = 1;
        }
    }
    if (!relevant) {
        return;
    }

    int32_t my_pid = (int32_t)u_host_pid();
    vnet_shm_table_t *tbl = vnet_ensure_shm_table(1);
    if (tbl != NULL) {
        uint64_t saved_mask;
        u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
        vnet_pub_insert_slots(tbl->slots, &tbl->cursor, my_pid, fd, family, sock_type,
                              ip4_be, ip6, is_v6only, orig_port, mapped_port, remapped, ino,
                              v6_orig_kind, v6_flags);
        u_atomic_store32_rel(&g_vnet_shm_tracked, 1U);
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
    } else {
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
        vnet_pub_insert_slots(g_local_pub_listeners, &g_local_pub_cursor, my_pid, fd,
                              family, sock_type, ip4_be, ip6, is_v6only,
                              orig_port, mapped_port, remapped, ino,
                              v6_orig_kind, v6_flags);
        u_atomic_store32_rel(&g_vnet_local_tracked, 1U);
        u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
    }
}

static void vnet_pub_evict_fd_in_slots(vnet_shm_listener_t *slots, int32_t my_pid,
                                       unsigned int first, unsigned int last) {
    for (int i = 0; i < VNET_SHM_MAX_SLOTS; i++) {
        if (slots[i].in_use && slots[i].pid == my_pid && slots[i].fd >= 0 &&
            (unsigned int)slots[i].fd >= first && (unsigned int)slots[i].fd <= last) {
            if (slots[i].ino == 0ULL || !vnet_adopt_socket_inode(&slots[i])) {
                slots[i].in_use = 0U;
            }
        }
    }
}

static void vnet_pub_dup_fd_in_slots(vnet_shm_listener_t *slots, uint32_t *cursor_ptr,
                                     int32_t my_pid, int oldfd, int newfd) {
    for (int i = 0; i < VNET_SHM_MAX_SLOTS; i++) {
        if (slots[i].in_use && slots[i].pid == my_pid && slots[i].fd == newfd) {
            slots[i].in_use = 0U;
        }
    }
    for (int i = 0; i < VNET_SHM_MAX_SLOTS; i++) {
        if (slots[i].in_use && slots[i].pid == my_pid && slots[i].fd == oldfd) {
            int dst = -1;
            for (int j = 0; j < VNET_SHM_MAX_SLOTS; j++) {
                if (!slots[j].in_use) { dst = j; break; }
            }
            if (dst < 0) dst = (int)(((*cursor_ptr)++) % VNET_SHM_MAX_SLOTS);
            slots[dst] = slots[i];
            slots[dst].fd = newfd;
            break;
        }
    }
}

static void vnet_record_bind_ex(int fd, uint16_t family, uint32_t ip4_be, const uint8_t *ip6,
                                uint16_t orig_port, uint16_t mapped_port, int remapped,
                                uint8_t v6_orig_kind, uint8_t v6_flags) {
    uint64_t ino = vnet_fd_inode(fd);
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);

    int slot = -1;
    for (int i = 0; i < VNET_BIND_SLOTS; i++) {
        if (g_bind_recs[i].in_use && g_bind_recs[i].fd == fd) {
            slot = i;
            break;
        }
        if (slot < 0 && !g_bind_recs[i].in_use) {
            slot = i;
        }
    }
    if (slot < 0) {
        slot = (int)(g_bind_cursor++ % VNET_BIND_SLOTS);
    }
    g_bind_recs[slot].fd           = fd;
    g_bind_recs[slot].orig_port    = orig_port;
    g_bind_recs[slot].mapped_port  = mapped_port;
    g_bind_recs[slot].remapped     = remapped ? 1U : 0U;
    g_bind_recs[slot].v6_orig_kind = v6_orig_kind;
    g_bind_recs[slot].v6_flags     = v6_flags;
    g_bind_recs[slot].in_use       = 1U;
    g_bind_recs[slot].ino          = ino;

    /* Evict stale/closed/reused FDs from g_listeners[] immediately
     * (under Tier-2 BPF close(fd) is not trapped, so verify live inode via fstat). */
    for (int i = 0; i < VNET_LISTENER_SLOTS; i++) {
        if (!g_listeners[i].in_use) {
            continue;
        }
        if (g_listeners[i].fd == fd) {
            if (!remapped) {
                g_listeners[i].in_use = 0U;
            }
            continue;
        }
        uint64_t live_ino = vnet_fd_inode(g_listeners[i].fd);
        if (live_ino == 0ULL || (g_listeners[i].ino != 0ULL && live_ino != g_listeners[i].ino)) {
            g_listeners[i].in_use = 0U;
        }
    }

    /* Maintain active remapped-listener table so accept4()-ed child sockets and
     * inherited sockets un-remap getsockname() back to orig_port. */
    if (remapped) {
        int lslot = -1;
        for (int i = 0; i < VNET_LISTENER_SLOTS; i++) {
            if (g_listeners[i].in_use && g_listeners[i].fd == fd) {
                lslot = i;
                break;
            }
            if (lslot < 0 && !g_listeners[i].in_use) {
                lslot = i;
            }
        }
        if (lslot < 0) {
            lslot = (int)(g_listener_cursor++ % VNET_LISTENER_SLOTS);
        }
        g_listeners[lslot].fd          = fd;
        g_listeners[lslot].family      = (uint8_t)family;
        g_listeners[lslot].mapped_port = mapped_port;
        g_listeners[lslot].orig_port   = orig_port;
        g_listeners[lslot].ip4_be      = ip4_be;
        if (ip6 != NULL) {
            u_memcpy(g_listeners[lslot].ip6, ip6, 16U);
        } else {
            u_memset(g_listeners[lslot].ip6, 0, 16U);
        }
        g_listeners[lslot].ino         = ino;
        g_listeners[lslot].in_use      = 1U;
    }

    u_atomic_store32_rel(&g_vnet_local_tracked, 1U);
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
}

static void vnet_record_bind(int fd, uint16_t family, uint32_t ip4_be, const uint8_t *ip6,
                             uint16_t orig_port, uint16_t mapped_port, int remapped) {
    vnet_record_bind_ex(fd, family, ip4_be, ip6, orig_port, mapped_port, remapped,
                        VNET_V6_ORIG_NONE, 0U);
}

static void vnet_set_fd_v6_flag(int fd, uint8_t flag_bit) {
    if (fd < 0) {
        return;
    }
    uint64_t ino = vnet_fd_inode(fd);
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    int slot = -1;
    for (int i = 0; i < VNET_BIND_SLOTS; i++) {
        if (g_bind_recs[i].in_use && g_bind_recs[i].fd == fd) {
            if (ino != 0ULL && g_bind_recs[i].ino != 0ULL && g_bind_recs[i].ino != ino) {
                g_bind_recs[i].in_use = 0U;
                if (slot < 0) slot = i;
                continue;
            }
            g_bind_recs[i].v6_flags |= flag_bit;
            u_atomic_store32_rel(&g_vnet_local_tracked, 1U);
            u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
            return;
        }
        if (slot < 0 && !g_bind_recs[i].in_use) {
            slot = i;
        }
    }
    if (slot < 0) {
        slot = (int)(g_bind_cursor++ % VNET_BIND_SLOTS);
    }
    g_bind_recs[slot].fd           = fd;
    g_bind_recs[slot].orig_port    = 0U;
    g_bind_recs[slot].mapped_port  = 0U;
    g_bind_recs[slot].remapped     = 0U;
    g_bind_recs[slot].v6_orig_kind = VNET_V6_ORIG_NONE;
    g_bind_recs[slot].v6_flags     = flag_bit;
    g_bind_recs[slot].ino          = ino;
    g_bind_recs[slot].in_use       = 1U;
    u_atomic_store32_rel(&g_vnet_local_tracked, 1U);
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
}

static int vnet_get_fd_v6_info(int fd, uint64_t cur_ino, uint8_t *out_orig_kind, uint8_t *out_flags) {
    if (fd < 0) {
        return 0;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    int found = 0;
    for (int i = 0; i < VNET_BIND_SLOTS; i++) {
        if (g_bind_recs[i].in_use && g_bind_recs[i].fd == fd) {
            if (cur_ino != 0ULL && g_bind_recs[i].ino != 0ULL &&
                g_bind_recs[i].ino != cur_ino) {
                g_bind_recs[i].in_use = 0U;
                break;
            }
            if (out_orig_kind != NULL) {
                *out_orig_kind = g_bind_recs[i].v6_orig_kind;
            }
            if (out_flags != NULL) {
                *out_flags = g_bind_recs[i].v6_flags;
            }
            found = 1;
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);

    /* Fall back to SHM listener table across execve() using socket inode. */
    if (!found && cur_ino != 0ULL && g_state.cfg.shm_dir[0] != '\0') {
        vnet_shm_table_t *tbl = vnet_ensure_shm_table(0);
        if (tbl != NULL) {
            uint64_t smask;
            u_shared_futex_lock(&tbl->lock_owner, &smask);
            for (int i = 0; i < VNET_SHM_MAX_SLOTS; i++) {
                if (tbl->slots[i].in_use && tbl->slots[i].ino == cur_ino &&
                    tbl->slots[i].family == U_AF_INET6) {
                    if (out_orig_kind != NULL) {
                        *out_orig_kind = tbl->slots[i].v6_orig_kind;
                    }
                    if (out_flags != NULL) {
                        *out_flags = tbl->slots[i].v6_flags;
                    }
                    found = 1;
                    break;
                }
            }
            u_shared_futex_unlock(&tbl->lock_owner, smask);
        }
    }
    return found;
}

void vnet_on_getsockopt_v6only(int fd, long optval, long optlen_ptr) {
    if (fd < 0 || optval == 0 || optlen_ptr == 0) {
        return;
    }
    uint32_t optlen = 0U;
    u_memcpy(&optlen, (const void *)(uintptr_t)optlen_ptr, sizeof(optlen));
    if (optlen < sizeof(int)) {
        return;
    }
    uint8_t flags = 0U;
    if (vnet_get_fd_v6_info(fd, vnet_fd_inode(fd), NULL, &flags) &&
        (flags & VNET_V6F_V6ONLY_OVR) != 0U) {
        int one = 1;
        u_memcpy((void *)(uintptr_t)optval, &one, sizeof(one));
    }
}

void vnet_on_setsockopt_v6only(int fd, long optval, long optlen) {
    if (fd < 0 || optval == 0 || optlen < (long)sizeof(int)) {
        return;
    }
    /* Guest explicitly updated kernel IPV6_V6ONLY (0 or 1): clear any stale
     * VNET_V6F_V6ONLY_OVR override so getsockopt(IPV6_V6ONLY) reflects reality. */
    uint64_t ino = vnet_fd_inode(fd);
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    for (int i = 0; i < VNET_BIND_SLOTS; i++) {
        if (g_bind_recs[i].in_use && g_bind_recs[i].fd == fd) {
            if (ino != 0ULL && g_bind_recs[i].ino != 0ULL && g_bind_recs[i].ino != ino) {
                g_bind_recs[i].in_use = 0U;
            } else {
                g_bind_recs[i].v6_flags &= (uint8_t)(~VNET_V6F_V6ONLY_OVR);
            }
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
}

/* Returns: 1 if tracked & remapped (*out_orig set), 0 if tracked & NOT remapped, -1 if unknown. */
static int vnet_lookup_bind(int fd, uint64_t cur_ino, uint16_t cur_port, uint16_t *out_orig) {
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    int res = -1;
    for (int i = 0; i < VNET_BIND_SLOTS; i++) {
        if (g_bind_recs[i].in_use && g_bind_recs[i].fd == fd) {
            if (cur_ino != 0ULL && g_bind_recs[i].ino != 0ULL &&
                g_bind_recs[i].ino != cur_ino) {
                /* Stale entry from a previously closed fd: evict! */
                g_bind_recs[i].in_use = 0U;
                break;
            }
            if (g_bind_recs[i].remapped && g_bind_recs[i].mapped_port == cur_port) {
                *out_orig = g_bind_recs[i].orig_port;
                res = 1;
            } else if (!g_bind_recs[i].remapped) {
                res = 0;
            }
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
    return res;
}

/* Match (family, local_ip, cur_port) against active remapped listeners (for accept4() fds). */
static int vnet_lookup_listener(uint16_t fam, uint32_t ip4_be, const uint8_t *ip6,
                                uint16_t cur_port, uint16_t *out_orig) {
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    int found = 0;
    for (int i = 0; i < VNET_LISTENER_SLOTS; i++) {
        if (!g_listeners[i].in_use || g_listeners[i].mapped_port != cur_port) {
            continue;
        }
        /* Verify listener FD is still open & same inode; evict stale entries! */
        uint64_t live_ino = vnet_fd_inode(g_listeners[i].fd);
        if (live_ino == 0ULL || (g_listeners[i].ino != 0ULL && live_ino != g_listeners[i].ino)) {
            g_listeners[i].in_use = 0U;
            continue;
        }
        int ip_match = 0;
        if (fam == U_AF_INET) {
            if (g_listeners[i].family == U_AF_INET) {
                if (g_listeners[i].ip4_be == 0U || g_listeners[i].ip4_be == ip4_be) {
                    ip_match = 1;
                }
            } else if (g_listeners[i].family == U_AF_INET6) {
                uint32_t lv4 = 0;
                if (vnet_is_in6_any(g_listeners[i].ip6) ||
                    (vnet_is_v4mapped_v6(g_listeners[i].ip6, &lv4) &&
                     (lv4 == 0U || lv4 == ip4_be))) {
                    ip_match = 1;
                }
            }
        } else if (fam == U_AF_INET6 && ip6 != NULL) {
            if (g_listeners[i].family == U_AF_INET6) {
                if (vnet_is_in6_any(g_listeners[i].ip6) ||
                    u_memcmp(g_listeners[i].ip6, ip6, 16U) == 0) {
                    ip_match = 1;
                }
            } else if (g_listeners[i].family == U_AF_INET) {
                uint32_t v4 = 0;
                if (vnet_is_v4mapped_v6(ip6, &v4) &&
                    (g_listeners[i].ip4_be == 0U || g_listeners[i].ip4_be == v4)) {
                    ip_match = 1;
                }
            }
        }
        if (ip_match) {
            *out_orig = g_listeners[i].orig_port;
            found = 1;
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
    return found;
}

static void vnet_cache_unix_vpath(int fd, const char *shadow_path, const char *vpath) {
    if (!shadow_path || !vpath || vpath[0] == '\0') {
        return;
    }
    uint64_t ino = (fd >= 0) ? vnet_fd_inode(fd) : 0ULL;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    int slot = -1;
    for (int i = 0; i < VNET_UNIX_CACHE; i++) {
        if (g_unix_recs[i].in_use &&
            ((fd >= 0 && g_unix_recs[i].fd == fd) ||
             u_strcmp(g_unix_recs[i].shadow_path, shadow_path) == 0)) {
            slot = i;
            break;
        }
        if (slot < 0 && !g_unix_recs[i].in_use) {
            slot = i;
        }
    }
    if (slot < 0) {
        slot = (int)(g_unix_cursor++ % VNET_UNIX_CACHE);
    }
    g_unix_recs[slot].fd     = fd;
    g_unix_recs[slot].ino    = ino;
    g_unix_recs[slot].in_use = 1;
    u_strcpy_safe(g_unix_recs[slot].shadow_path, sizeof(g_unix_recs[slot].shadow_path), shadow_path);
    u_strcpy_safe(g_unix_recs[slot].vpath, sizeof(g_unix_recs[slot].vpath), vpath);
    u_atomic_store32_rel(&g_vnet_local_tracked, 1U);
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
}

static int vnet_lookup_unix_cache(int fd, const char *shadow_path, char *out_vpath, size_t out_sz) {
    uint64_t cur_ino = (fd >= 0) ? vnet_fd_inode(fd) : 0ULL;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    int found = 0;
    for (int i = 0; i < VNET_UNIX_CACHE; i++) {
        if (!g_unix_recs[i].in_use || g_unix_recs[i].vpath[0] == '\0') {
            continue;
        }
        if (shadow_path && u_strcmp(g_unix_recs[i].shadow_path, shadow_path) == 0) {
            u_strcpy_safe(out_vpath, out_sz, g_unix_recs[i].vpath);
            found = 1;
            break;
        }
        if (fd >= 0 && g_unix_recs[i].fd == fd) {
            if (cur_ino != 0ULL && g_unix_recs[i].ino != 0ULL &&
                g_unix_recs[i].ino != cur_ino) {
                g_unix_recs[i].in_use = 0;
                continue;
            }
            u_strcpy_safe(out_vpath, out_sz, g_unix_recs[i].vpath);
            found = 1;
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
    return found;
}

static void vnet_update_unix_cache_rename(const char *old_shadow, const char *new_shadow,
                                          const char *new_vpath) {
    if (!old_shadow || !new_vpath || new_vpath[0] == '\0') {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    for (int i = 0; i < VNET_UNIX_CACHE; i++) {
        if (g_unix_recs[i].in_use &&
            u_strcmp(g_unix_recs[i].shadow_path, old_shadow) == 0) {
            if (new_shadow && new_shadow[0] != '\0') {
                u_strcpy_safe(g_unix_recs[i].shadow_path,
                              sizeof(g_unix_recs[i].shadow_path), new_shadow);
            }
            u_strcpy_safe(g_unix_recs[i].vpath, sizeof(g_unix_recs[i].vpath), new_vpath);
        }
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
}

static void vnet_evict_unix_cache_shadow(const char *shadow_path) {
    if (!shadow_path || shadow_path[0] == '\0') {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    for (int i = 0; i < VNET_UNIX_CACHE; i++) {
        if (g_unix_recs[i].in_use &&
            u_strcmp(g_unix_recs[i].shadow_path, shadow_path) == 0) {
            g_unix_recs[i].in_use = 0;
        }
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
}

static uint32_t vnet_has_local_tracked_locked(int32_t my_pid) {
    for (int i = 0; i < VNET_BIND_SLOTS; i++) {
        if (g_bind_recs[i].in_use) {
            return 1U;
        }
    }
    for (int i = 0; i < VNET_LISTENER_SLOTS; i++) {
        if (g_listeners[i].in_use) {
            return 1U;
        }
    }
    for (int i = 0; i < VNET_UNIX_CACHE; i++) {
        if (g_unix_recs[i].in_use) {
            return 1U;
        }
    }
    for (int i = 0; i < VNET_SHM_MAX_SLOTS; i++) {
        if (g_local_pub_listeners[i].in_use && g_local_pub_listeners[i].pid == my_pid) {
            return 1U;
        }
    }
    return 0U;
}

static void vnet_on_fd_close_span(unsigned int first, unsigned int last) {
    uint32_t has_local = u_atomic_load32_acq(&g_vnet_local_tracked);
    uint32_t has_shm   = u_atomic_load32_acq(&g_vnet_shm_tracked);
    int      has_nl    = g_nl_active;
    int      has_icmp  = g_icmp_active;
    if (!has_local && !has_shm && !has_nl && !has_icmp) {
        return;
    }

    int32_t  my_pid = (has_local || has_shm) ? (int32_t)u_host_pid() : 0;
    uint64_t saved_mask;

    if (has_local || has_nl || has_icmp) {
        u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
        if (has_local) {
            for (int i = 0; i < VNET_BIND_SLOTS; i++) {
                if (g_bind_recs[i].in_use && g_bind_recs[i].fd >= 0 &&
                    (unsigned int)g_bind_recs[i].fd >= first &&
                    (unsigned int)g_bind_recs[i].fd <= last) {
                    g_bind_recs[i].in_use = 0U;
                }
            }
            for (int i = 0; i < VNET_LISTENER_SLOTS; i++) {
                if (g_listeners[i].in_use && g_listeners[i].fd >= 0 &&
                    (unsigned int)g_listeners[i].fd >= first &&
                    (unsigned int)g_listeners[i].fd <= last) {
                    g_listeners[i].in_use = 0U;
                }
            }
            for (int i = 0; i < VNET_UNIX_CACHE; i++) {
                if (g_unix_recs[i].in_use && g_unix_recs[i].fd >= 0 &&
                    (unsigned int)g_unix_recs[i].fd >= first &&
                    (unsigned int)g_unix_recs[i].fd <= last) {
                    g_unix_recs[i].in_use = 0;
                }
            }
            vnet_pub_evict_fd_in_slots(g_local_pub_listeners, my_pid, first, last);
            u_atomic_store32_rel(&g_vnet_local_tracked, vnet_has_local_tracked_locked(my_pid));
        }
        if (has_nl) {
            for (int i = 0; i < VNET_MAX_NL_SOCKS; i++) {
                if (g_nl_socks[i].in_use && g_nl_socks[i].fd >= 0 &&
                    (unsigned int)g_nl_socks[i].fd >= first &&
                    (unsigned int)g_nl_socks[i].fd <= last) {
                    g_nl_socks[i].in_use      = 0;
                    g_nl_socks[i].pending_off = 0U;
                    g_nl_socks[i].pending_len = 0U;
                    g_nl_socks[i].wake_queued = 0U;
                }
            }
            vnet_recompute_nl_active_locked();
        }
        if (has_icmp) {
            for (int i = 0; i < VNET_MAX_ICMP_SOCKS; i++) {
                if (g_icmp_socks[i].in_use && g_icmp_socks[i].fd >= 0 &&
                    (unsigned int)g_icmp_socks[i].fd >= first &&
                    (unsigned int)g_icmp_socks[i].fd <= last) {
                    g_icmp_socks[i].in_use = 0;
                }
            }
            vnet_recompute_icmp_active_locked();
        }
        u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
    }

    vnet_shm_table_t *tbl = g_vnet_shm_tbl;
    if (has_shm && tbl != NULL) {
        u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
        vnet_pub_evict_fd_in_slots(tbl->slots, my_pid, first, last);
        u_atomic_store32_rel(&g_vnet_shm_tracked, vnet_has_shm_tracked_locked(tbl, my_pid));
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
    }
}

int vnet_try_close_fd(int fd, long *out_ret) {
    if (fd < 0) {
        return 0;
    }
    uint32_t has_local = u_atomic_load32_acq(&g_vnet_local_tracked);
    uint32_t has_shm   = u_atomic_load32_acq(&g_vnet_shm_tracked);
    int      has_nl    = g_nl_active;
    int      has_icmp  = g_icmp_active;
    if (!has_local && !has_shm && !has_nl && !has_icmp) {
        return 0;
    }
    int32_t my_pid = (has_local || has_shm) ? (int32_t)u_host_pid() : 0;
    uint64_t saved_mask;
    int matched = 0;
    long r = 0;

    if (has_local || has_nl || has_icmp) {
        u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
        if (has_local) {
            for (int i = 0; i < VNET_BIND_SLOTS; i++) {
                if (g_bind_recs[i].in_use && g_bind_recs[i].fd == fd) {
                    g_bind_recs[i].in_use = 0U;
                    matched = 1;
                }
            }
            for (int i = 0; i < VNET_LISTENER_SLOTS; i++) {
                if (g_listeners[i].in_use && g_listeners[i].fd == fd) {
                    g_listeners[i].in_use = 0U;
                    matched = 1;
                }
            }
            for (int i = 0; i < VNET_UNIX_CACHE; i++) {
                if (g_unix_recs[i].in_use && g_unix_recs[i].fd == fd) {
                    g_unix_recs[i].in_use = 0;
                    matched = 1;
                }
            }
            for (int i = 0; i < VNET_SHM_MAX_SLOTS; i++) {
                if (g_local_pub_listeners[i].in_use &&
                    g_local_pub_listeners[i].pid == my_pid &&
                    g_local_pub_listeners[i].fd == fd) {
                    g_local_pub_listeners[i].in_use = 0U;
                    matched = 1;
                }
            }
            if (matched) {
                u_atomic_store32_rel(&g_vnet_local_tracked,
                                     vnet_has_local_tracked_locked(my_pid));
            }
        }
        if (has_nl) {
            int nl_hit = 0;
            for (int i = 0; i < VNET_MAX_NL_SOCKS; i++) {
                if (g_nl_socks[i].in_use && g_nl_socks[i].fd == fd) {
                    g_nl_socks[i].in_use      = 0;
                    g_nl_socks[i].pending_off = 0U;
                    g_nl_socks[i].pending_len = 0U;
                    g_nl_socks[i].wake_queued = 0U;
                    nl_hit = 1;
                    matched = 1;
                }
            }
            if (nl_hit) {
                vnet_recompute_nl_active_locked();
            }
        }
        if (has_icmp) {
            int icmp_hit = 0;
            for (int i = 0; i < VNET_MAX_ICMP_SOCKS; i++) {
                if (g_icmp_socks[i].in_use && g_icmp_socks[i].fd == fd) {
                    g_icmp_socks[i].in_use = 0;
                    icmp_hit = 1;
                    matched = 1;
                }
            }
            if (icmp_hit) {
                vnet_recompute_icmp_active_locked();
            }
        }
        if (matched) {
            r = raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        }
        u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
    }

    if (matched) {
        vnet_shm_table_t *tbl = g_vnet_shm_tbl;
        if (has_shm && tbl != NULL) {
            u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
            vnet_pub_evict_fd_in_slots(tbl->slots, my_pid, (unsigned int)fd, (unsigned int)fd);
            u_atomic_store32_rel(&g_vnet_shm_tracked, vnet_has_shm_tracked_locked(tbl, my_pid));
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        }
        if (out_ret) {
            *out_ret = r;
        }
        return 1;
    }

    vnet_shm_table_t *tbl = g_vnet_shm_tbl;
    if (has_shm && tbl != NULL) {
        u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
        int shm_hit = 0;
        for (int i = 0; i < VNET_SHM_MAX_SLOTS; i++) {
            if (tbl->slots[i].in_use &&
                tbl->slots[i].pid == my_pid &&
                tbl->slots[i].fd == fd) {
                tbl->slots[i].in_use = 0U;
                shm_hit = 1;
            }
        }
        if (shm_hit) {
            u_atomic_store32_rel(&g_vnet_shm_tracked, vnet_has_shm_tracked_locked(tbl, my_pid));
            r = raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        }
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        if (shm_hit) {
            if (out_ret) {
                *out_ret = r;
            }
            return 1;
        }
    }
    return 0;
}

void vnet_on_fd_close(int fd) {
    if (fd < 0) {
        return;
    }
    vnet_on_fd_close_span((unsigned int)fd, (unsigned int)fd);
}

void vnet_on_fd_dup(int oldfd, int newfd) {
    if (newfd < 0 || oldfd == newfd) {
        return;
    }
    uint32_t has_local = u_atomic_load32_acq(&g_vnet_local_tracked);
    uint32_t has_shm   = u_atomic_load32_acq(&g_vnet_shm_tracked);
    int      has_nl    = g_nl_active;
    int      has_icmp  = g_icmp_active;
    if (!has_local && !has_shm && !has_nl && !has_icmp) {
        return;
    }

    int32_t  my_pid = (has_local || has_shm) ? (int32_t)u_host_pid() : 0;
    uint64_t saved_mask;

    if (has_local || has_nl || has_icmp) {
        u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);

        if (has_local) {
            /* Clear any prior records for newfd (dup2/dup3 closes newfd first). */
            for (int i = 0; i < VNET_BIND_SLOTS; i++) {
                if (g_bind_recs[i].in_use && g_bind_recs[i].fd == newfd) {
                    g_bind_recs[i].in_use = 0U;
                }
            }
            for (int i = 0; i < VNET_LISTENER_SLOTS; i++) {
                if (g_listeners[i].in_use && g_listeners[i].fd == newfd) {
                    g_listeners[i].in_use = 0U;
                }
            }
            for (int i = 0; i < VNET_UNIX_CACHE; i++) {
                if (g_unix_recs[i].in_use && g_unix_recs[i].fd == newfd) {
                    g_unix_recs[i].in_use = 0;
                }
            }

            /* Clone oldfd's bind/listener/unix records onto newfd. */
            for (int i = 0; i < VNET_BIND_SLOTS; i++) {
                if (g_bind_recs[i].in_use && g_bind_recs[i].fd == oldfd) {
                    int dst = -1;
                    for (int j = 0; j < VNET_BIND_SLOTS; j++) {
                        if (!g_bind_recs[j].in_use) { dst = j; break; }
                    }
                    if (dst < 0) dst = (int)(g_bind_cursor++ % VNET_BIND_SLOTS);
                    g_bind_recs[dst] = g_bind_recs[i];
                    g_bind_recs[dst].fd = newfd;
                    break;
                }
            }
            for (int i = 0; i < VNET_LISTENER_SLOTS; i++) {
                if (g_listeners[i].in_use && g_listeners[i].fd == oldfd) {
                    int dst = -1;
                    for (int j = 0; j < VNET_LISTENER_SLOTS; j++) {
                        if (!g_listeners[j].in_use) { dst = j; break; }
                    }
                    if (dst < 0) dst = (int)(g_listener_cursor++ % VNET_LISTENER_SLOTS);
                    g_listeners[dst] = g_listeners[i];
                    g_listeners[dst].fd = newfd;
                    break;
                }
            }
            for (int i = 0; i < VNET_UNIX_CACHE; i++) {
                if (g_unix_recs[i].in_use && g_unix_recs[i].fd == oldfd) {
                    int dst = -1;
                    for (int j = 0; j < VNET_UNIX_CACHE; j++) {
                        if (!g_unix_recs[j].in_use) { dst = j; break; }
                    }
                    if (dst < 0) dst = (int)(g_unix_cursor++ % VNET_UNIX_CACHE);
                    g_unix_recs[dst] = g_unix_recs[i];
                    g_unix_recs[dst].fd = newfd;
                    break;
                }
            }
            vnet_pub_dup_fd_in_slots(g_local_pub_listeners, &g_local_pub_cursor, my_pid, oldfd, newfd);
            u_atomic_store32_rel(&g_vnet_local_tracked, vnet_has_local_tracked_locked(my_pid));
        }

        if (has_nl) {
            for (int i = 0; i < VNET_MAX_NL_SOCKS; i++) {
                if (g_nl_socks[i].in_use && g_nl_socks[i].fd == newfd) {
                    g_nl_socks[i].in_use      = 0;
                    g_nl_socks[i].pending_off = 0U;
                    g_nl_socks[i].pending_len = 0U;
                    g_nl_socks[i].wake_queued = 0U;
                }
            }
            for (int i = 0; i < VNET_MAX_NL_SOCKS; i++) {
                if (g_nl_socks[i].in_use && g_nl_socks[i].fd == oldfd) {
                    int dst = -1;
                    for (int j = 0; j < VNET_MAX_NL_SOCKS; j++) {
                        if (!g_nl_socks[j].in_use) {
                            dst = j;
                            break;
                        }
                    }
                    if (dst < 0) {
                        dst = (int)(g_nl_cursor++ % VNET_MAX_NL_SOCKS);
                        if (dst == i) {
                            dst = (dst + 1) % VNET_MAX_NL_SOCKS;
                        }
                    }
                    g_nl_socks[dst].in_use      = 1;
                    g_nl_socks[dst].fd          = newfd;
                    g_nl_socks[dst].ino         = g_nl_socks[i].ino;
                    g_nl_socks[dst].nl_pid      = g_nl_socks[i].nl_pid;
                    g_nl_socks[dst].pending_off = g_nl_socks[i].pending_off;
                    g_nl_socks[dst].pending_len = g_nl_socks[i].pending_len;
                    g_nl_socks[dst].wake_queued = g_nl_socks[i].wake_queued;
                    if (g_nl_socks[i].pending_len > 0U &&
                        g_nl_socks[i].pending_len <= VNET_NL_BUF_SIZE) {
                        u_memcpy(g_nl_socks[dst].buf, g_nl_socks[i].buf,
                                 g_nl_socks[i].pending_len);
                    }
                    break;
                }
            }
            vnet_recompute_nl_active_locked();
        }

        if (has_icmp) {
            for (int i = 0; i < VNET_MAX_ICMP_SOCKS; i++) {
                if (g_icmp_socks[i].in_use && g_icmp_socks[i].fd == newfd) {
                    g_icmp_socks[i].in_use = 0;
                }
            }
            for (int i = 0; i < VNET_MAX_ICMP_SOCKS; i++) {
                if (g_icmp_socks[i].in_use && g_icmp_socks[i].fd == oldfd) {
                    int dst = -1;
                    for (int j = 0; j < VNET_MAX_ICMP_SOCKS; j++) {
                        if (!g_icmp_socks[j].in_use) {
                            dst = j;
                            break;
                        }
                    }
                    if (dst < 0) {
                        dst = (int)(g_icmp_cursor++ % VNET_MAX_ICMP_SOCKS);
                        if (dst == i) {
                            dst = (dst + 1) % VNET_MAX_ICMP_SOCKS;
                        }
                    }
                    g_icmp_socks[dst]    = g_icmp_socks[i];
                    g_icmp_socks[dst].fd = newfd;
                    break;
                }
            }
            vnet_recompute_icmp_active_locked();
        }

        u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
    }

    vnet_shm_table_t *tbl = g_vnet_shm_tbl;
    if (has_shm && tbl != NULL) {
        u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
        vnet_pub_dup_fd_in_slots(tbl->slots, &tbl->cursor, my_pid, oldfd, newfd);
        u_atomic_store32_rel(&g_vnet_shm_tracked, vnet_has_shm_tracked_locked(tbl, my_pid));
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
    }
}

void vnet_on_fd_close_range(unsigned int first, unsigned int last) {
    if (first > last) {
        return;
    }
    vnet_on_fd_close_span(first, last);
}

/* =========================================================================
 * Byte-Order, IP & Hashing Helpers
 * ========================================================================= */

static inline uint16_t vnet_bswap16(uint16_t v) {
    return (uint16_t)((v >> 8) | (v << 8));
}

static inline uint32_t vnet_bswap32(uint32_t v) {
    return ((v & 0x000000ffU) << 24) |
           ((v & 0x0000ff00U) << 8)  |
           ((v & 0x00ff0000U) >> 8)  |
           ((v & 0xff000000U) >> 24);
}

/* Validate port_offset <= 64511 so (port < 1024) + port_offset never overflows uint16_t. */
static inline uint16_t vnet_safe_port_offset(void) {
    uint16_t off = g_state.cfg.port_offset;
    return (off > 0U && off <= 64511U) ? off : 0U;
}

/* Map a guest TCP/UDP port via explicit -p rules first, then privileged-port offset. */
static uint16_t vnet_map_port(uint16_t orig_port, uint16_t off, int *out_remapped) {
    if (orig_port == 0U) {
        *out_remapped = 0;
        return 0U;
    }
    uint32_t np = g_state.port_map_count;
    if (np > ULEXEC_MAX_PORT_MAPS) {
        np = ULEXEC_MAX_PORT_MAPS;
    }
    for (uint32_t i = 0U; i < np; i++) {
        if (g_state.port_maps[i].guest_port == orig_port) {
            *out_remapped = 1;
            return g_state.port_maps[i].host_port;
        }
    }
    if (orig_port < 1024U && off > 0U) {
        *out_remapped = 1;
        return (uint16_t)(orig_port + off);
    }
    *out_remapped = 0;
    return orig_port;
}

static int vnet_unmap_port_rule(uint16_t host_port, uint16_t *out_guest) {
    uint32_t np = g_state.port_map_count;
    if (np > ULEXEC_MAX_PORT_MAPS) {
        np = ULEXEC_MAX_PORT_MAPS;
    }
    for (uint32_t i = 0U; i < np; i++) {
        if (g_state.port_maps[i].host_port == host_port) {
            *out_guest = g_state.port_maps[i].guest_port;
            return 1;
        }
    }
    return 0;
}

static inline int vnet_is_loopback_v4(uint32_t ip_be) {
    uint32_t ip_host = vnet_bswap32(ip_be);
    return ((ip_host & 0xff000000U) == 0x7f000000U) ? 1 : 0;
}

static int vnet_is_v4mapped_v6(const uint8_t ip6[16], uint32_t *out_v4_be) {
    static const uint8_t pfx[12] = {0,0,0,0,0,0,0,0,0,0,0xff,0xff};
    if (u_memcmp(ip6, pfx, 12U) == 0) {
        if (out_v4_be != NULL) {
            u_memcpy(out_v4_be, ip6 + 12, 4U);
        }
        return 1;
    }
    return 0;
}

static int vnet_is_in6_any(const uint8_t ip6[16]) {
    for (int i = 0; i < 16; i++) {
        if (ip6[i] != 0U) {
            return 0;
        }
    }
    return 1;
}

static int vnet_is_in6_loopback(const uint8_t ip6[16]) {
    static const uint8_t lo6[16] = {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,1};
    return (u_memcmp(ip6, lo6, 16U) == 0) ? 1 : 0;
}

static int vnet_is_loopback_v6(const uint8_t ip6[16]) {
    if (vnet_is_in6_loopback(ip6)) {
        return 1;
    }
    uint32_t v4_be = 0;
    if (vnet_is_v4mapped_v6(ip6, &v4_be)) {
        return vnet_is_loopback_v4(v4_be);
    }
    return 0;
}

static void vnet_make_v4mapped_v6(uint8_t out_ip6[16], uint32_t v4_be) {
    u_memset(out_ip6, 0, 10U);
    out_ip6[10] = 0xffU;
    out_ip6[11] = 0xffU;
    u_memcpy(out_ip6 + 12, &v4_be, 4U);
}

/* Compute per-container dedicated IPv6-shadow loopback IP in 127.0.0.0/8.
 * Maps 127.10.a.b -> 127.11.a.b (bijective flip of second octet bit 0),
 * completely disjoint from 127.10.0.0/16 and unique per container! */
static uint32_t vnet_v6_shadow_ip_be(void) {
    uint32_t vip = g_state.cfg.virt_ip_be;
    if (vip == 0U) {
        return 0U;
    }
    uint32_t h  = vnet_bswap32(vip);
    uint32_t o0 = (h >> 24) & 0xffU;
    uint32_t o1 = (h >> 16) & 0xffU;
    uint32_t o2 = (h >> 8) & 0xffU;
    uint32_t o3 = h & 0xffU;
    uint32_t s1 = (o0 == 127U) ? (o1 ^ 1U) : 11U;
    uint32_t sh = (127U << 24) | (s1 << 16) | (o2 << 8) | o3;
    return vnet_bswap32(sh);
}

/* Deterministic 64-bit FNV-1a hash for mapping long AF_UNIX host paths. */
static uint64_t vnet_fnv1a_64(const char *s) {
    uint64_t h = 0xcbf29ce484222325ULL;
    for (const uint8_t *p = (const uint8_t *)s; *p != 0U; p++) {
        h ^= (uint64_t)(*p);
        h *= 0x100000001b3ULL;
    }
    return h;
}

/* Build deterministic 11-byte abstract socket namespace prefix "td<8hex>:" for this container. */
static void vnet_abstract_prefix(char out[12]) {
    static const char hex[] = "0123456789abcdef";
    uint32_t h = 0x811c9dc5U;
    const uint8_t *p;
    for (p = (const uint8_t *)g_state.cfg.rootfs; *p != 0U; p++) {
        h ^= (uint32_t)(*p);
        h *= 0x01000193U;
    }
    for (p = (const uint8_t *)g_state.cfg.sock_dir; *p != 0U; p++) {
        h ^= (uint32_t)(*p);
        h *= 0x01000193U;
    }
    uint32_t vip = g_state.cfg.virt_ip_be;
    for (int i = 0; i < 4; i++) {
        h ^= (vip >> (i * 8)) & 0xffU;
        h *= 0x01000193U;
    }
    out[0] = 't';
    out[1] = 'd';
    for (int i = 7; i >= 0; i--) {
        out[2 + i] = hex[h & 0xfU];
        h >>= 4;
    }
    out[10] = ':';
    out[11] = '\0';
}

/* Build "<sock_dir>/<16hex>.sock" into out. Returns length >= 0 or negative errno. */
static int vnet_build_shadow_path(const char *host_path, char *out, size_t out_sz) {
    static const char hex[] = "0123456789abcdef";
    const char *sdir = g_state.cfg.sock_dir;
    size_t dlen = u_strlen(sdir);
    while (dlen > 1U && sdir[dlen - 1U] == '/') {
        dlen--;
    }
    if (dlen == 0U) {
        return -U_EINVAL;
    }

    size_t need_slash = (dlen == 1U && sdir[0] == '/') ? 0U : 1U;
    size_t total = dlen + need_slash + 16U + 5U; /* ".sock" = 5 */
    if (total + 1U > out_sz || total >= 108U) {
        return -U_ENAMETOOLONG;
    }

    size_t pos = 0;
    u_memcpy(out, sdir, dlen);
    pos += dlen;
    if (need_slash) {
        out[pos++] = '/';
    }

    uint64_t h = vnet_fnv1a_64(host_path);
    for (int i = 15; i >= 0; i--) {
        out[pos + (size_t)i] = hex[h & 0xfU];
        h >>= 4;
    }
    pos += 16U;
    u_memcpy(out + pos, ".sock", 6U);
    return (int)total;
}

/*
 * Strictly validate whether `path` is a flat shadow socket file
 * directly inside `<sock_dir>/` (e.g. `<sock_dir>/<16hex>.sock` or
 * `<sock_dir>/.x<tid>_<seq>.sock`). Rejects any `'/'` / `"."` / `".."`
 * traversal in the remainder, enforces `< 108B` AF_UNIX sun_path length, and
 * requires a non-empty stem followed strictly by `".sock"`.
 */
int vnet_is_shadow_target(const char *path) {
    const char *sdir = g_state.cfg.sock_dir;
    if (!path || !(g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) || sdir[0] != '/') {
        return 0;
    }
    size_t dlen = u_strlen(sdir);
    while (dlen > 1U && sdir[dlen - 1U] == '/') {
        dlen--;
    }
    if (dlen <= 1U) {
        return 0;
    }
    size_t plen = u_strlen(path);
    /* Require "<sock_dir>/<non-empty-stem>.sock" and strict sun_path < 108B. */
    if (plen <= dlen + 6U || plen >= 108U) {
        return 0;
    }
    if (u_memcmp(path, sdir, dlen) != 0 || path[dlen] != '/') {
        return 0;
    }
    const char *base = path + dlen + 1U;
    size_t blen = plen - (dlen + 1U);
    if (blen <= 5U) {
        return 0;
    }
    if (base[0] == '.' && (base[1] == '\0' || (base[1] == '.' && base[2] == '\0'))) {
        return 0;
    }
    for (size_t i = 0; i < blen; i++) {
        if (base[i] == '/') {
            return 0;
        }
    }
    if (u_memcmp(base + blen - 5U, ".sock", 5U) != 0) {
        return 0;
    }
    return 1;
}

static inline int vnet_path_is_shadow_file(const char *path) {
    return vnet_is_shadow_target(path);
}

/* Convert "<sock_dir>/<16hex>.sock" -> "<sock_dir>/<16hex>.vp". */
static int vnet_build_vp_path(const char *shadow_path, char *out_vp, size_t out_sz) {
    size_t len = u_strlen(shadow_path);
    if (len < 6U || u_memcmp(shadow_path + len - 5U, ".sock", 5U) != 0) {
        return -U_EINVAL;
    }
    size_t stem = len - 5U;
    if (stem + 4U > out_sz) {
        return -U_ENAMETOOLONG;
    }
    u_memcpy(out_vp, shadow_path, stem);
    u_memcpy(out_vp + stem, ".vp", 4U);
    return 0;
}

static void vnet_write_vp_sidecar(const char *shadow_path, const char *vpath) {
    if (!shadow_path || !vpath || vpath[0] == '\0') {
        return;
    }
    char vp_path[160];
    if (vnet_build_vp_path(shadow_path, vp_path, sizeof(vp_path)) != 0) {
        return;
    }
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)vp_path,
                          U_O_WRONLY | U_O_CREAT | U_O_TRUNC | U_O_NOFOLLOW | U_O_CLOEXEC,
                          0600, 0, 0);
    if (fd < 0) {
        return;
    }
    size_t vlen = u_strlen(vpath);
    size_t off = 0;
    while (off < vlen) {
        long w = raw_syscall(U_NR_write, fd, (long)(uintptr_t)(vpath + off),
                             (long)(vlen - off), 0, 0, 0);
        if (w > 0) {
            off += (size_t)w;
        } else if (w == -U_EINTR) {
            continue;
        } else {
            break;
        }
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
}

static int vnet_read_vp_sidecar(const char *shadow_path, char *out_vpath, size_t out_sz) {
    if (!shadow_path || !out_vpath || out_sz == 0U) {
        return 0;
    }
    char vp_path[160];
    if (vnet_build_vp_path(shadow_path, vp_path, sizeof(vp_path)) != 0) {
        return 0;
    }
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)vp_path,
                          U_O_RDONLY | U_O_NOFOLLOW | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return 0;
    }
    long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)out_vpath,
                          (long)(out_sz - 1U), 0, 0, 0);
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (nr <= 0) {
        return 0;
    }
    out_vpath[nr] = '\0';
    return 1;
}

/* =========================================================================
 * Destination IP Rewriting (IPv4 & IPv6 including ::ffff:127.x.y.z)
 * ========================================================================= */

static int vnet_rewrite_dest_ip(
    const void *src,
    uint32_t    src_len,
    int         allow_v6_to_v4map,
    uint8_t    *dst_buf,
    uint32_t   *out_len
) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_NET_REMAP) || src_len < 4U) {
        return 0;
    }

    uint16_t fam;
    u_memcpy(&fam, src, 2U);
    uint16_t off = vnet_safe_port_offset();

    if (fam == U_AF_INET && src_len >= sizeof(u_sockaddr_in_t)) {
        u_sockaddr_in_t sin;
        u_memcpy(&sin, src, sizeof(sin));
        uint16_t port = vnet_bswap16(sin.sin_port);

        /* 1. Redirect Docker embedded DNS 127.0.0.11:53 -> tdocker-dns. */
        if (g_state.cfg.dns_ip_be != 0U && g_state.cfg.dns_port != 0U &&
            sin.sin_addr == U_DOCKER_DNS_IP_BE && port == U_DNS_PORT) {
            sin.sin_addr = g_state.cfg.dns_ip_be;
            sin.sin_port = vnet_bswap16(g_state.cfg.dns_port);
            u_memcpy(dst_buf, &sin, sizeof(sin));
            *out_len = (uint32_t)sizeof(sin);
            return 1;
        }

        /* 2. Remap container loopback 127.0.0.1 -> virt_ip_be and loopback
         *    ports via explicit -p rules or privileged port_offset (< 1024).
         *    When virt_ip_be == 0 (standalone uproot), restrict loopback port
         *    rewriting strictly to 127.0.0.1 so desktop systemd-resolved
         *    (127.0.0.53:53) is never diverted. */
        int changed = 0;
        if (sin.sin_addr == U_LOOPBACK_IP_BE && g_state.cfg.virt_ip_be != 0U &&
            g_state.cfg.virt_ip_be != U_LOOPBACK_IP_BE) {
            sin.sin_addr = g_state.cfg.virt_ip_be;
            changed = 1;
        }
        int is_lo_target = (g_state.cfg.virt_ip_be != 0U)
                           ? vnet_is_loopback_v4(sin.sin_addr)
                           : (sin.sin_addr == U_LOOPBACK_IP_BE);
        if (is_lo_target) {
            int premapped = 0;
            uint16_t mp = vnet_map_port(port, off, &premapped);
            if (premapped) {
                sin.sin_port = vnet_bswap16(mp);
                changed = 1;
            }
        }
        if (changed) {
            u_memcpy(dst_buf, &sin, sizeof(sin));
            *out_len = (uint32_t)sizeof(sin);
            return 1;
        }
        return 0;
    }

    if (fam == U_AF_INET6 && src_len >= 28U) {
        uint8_t sin6[28];
        u_memcpy(sin6, src, 28U);
        uint16_t port_be;
        u_memcpy(&port_be, sin6 + 2, 2U);
        uint16_t port = vnet_bswap16(port_be);

        uint32_t v4_be = 0;
        if (vnet_is_v4mapped_v6(sin6 + 8, &v4_be)) {
            /* IPv4-mapped IPv6 (::ffff:a.b.c.d) */
            if (g_state.cfg.dns_ip_be != 0U && g_state.cfg.dns_port != 0U &&
                v4_be == U_DOCKER_DNS_IP_BE && port == U_DNS_PORT) {
                vnet_make_v4mapped_v6(sin6 + 8, g_state.cfg.dns_ip_be);
                port_be = vnet_bswap16(g_state.cfg.dns_port);
                u_memcpy(sin6 + 2, &port_be, 2U);
                u_memcpy(dst_buf, sin6, 28U);
                *out_len = 28U;
                return 1;
            }
            int changed = 0;
            if (v4_be == U_LOOPBACK_IP_BE && g_state.cfg.virt_ip_be != 0U &&
                g_state.cfg.virt_ip_be != U_LOOPBACK_IP_BE) {
                v4_be = g_state.cfg.virt_ip_be;
                vnet_make_v4mapped_v6(sin6 + 8, v4_be);
                changed = 1;
            }
            int is_lo_target = (g_state.cfg.virt_ip_be != 0U)
                               ? vnet_is_loopback_v4(v4_be)
                               : (v4_be == U_LOOPBACK_IP_BE);
            if (is_lo_target) {
                int premapped = 0;
                uint16_t mp = vnet_map_port(port, off, &premapped);
                if (premapped) {
                    port_be = vnet_bswap16(mp);
                    u_memcpy(sin6 + 2, &port_be, 2U);
                    changed = 1;
                }
            }
            if (changed) {
                u_memcpy(dst_buf, sin6, 28U);
                *out_len = 28U;
                return 1;
            }
            return 0;
        }

        if (vnet_is_in6_loopback(sin6 + 8)) {
            int changed = 0;
            int has_virt = (g_state.cfg.virt_ip_be != 0U &&
                            g_state.cfg.virt_ip_be != U_LOOPBACK_IP_BE) ? 1 : 0;
            /* Rewrite [::1] -> ::ffff:<virt_ip_be> on dual-stack sockets,
             * and ALWAYS return 1 when virt_ip_be != 0 so vnet_resolve_loopback_target() can
             * route even IPV6_V6ONLY=1 clients to container shadow/primary IPv6 listeners! */
            if (allow_v6_to_v4map && has_virt) {
                vnet_make_v4mapped_v6(sin6 + 8, g_state.cfg.virt_ip_be);
                changed = 1;
            }
            {
                int premapped = 0;
                uint16_t mp = vnet_map_port(port, off, &premapped);
                if (premapped) {
                    port_be = vnet_bswap16(mp);
                    u_memcpy(sin6 + 2, &port_be, 2U);
                    changed = 1;
                }
            }
            if (changed || has_virt) {
                u_memcpy(dst_buf, sin6, 28U);
                *out_len = 28U;
                return 1;
            }
        }
        return 0;
    }

    return 0;
}

/* =========================================================================
 * AF_UNIX Path & Abstract Namespace Preparation
 * ========================================================================= */

/* Validate parent directory of host_path exists, is a directory, and is writable. */
static int vnet_validate_bind_parent(char *host_path, uint8_t *statbuf) {
    /* 1. Fail with -EADDRINUSE if the target path already exists (lstat). */
    long st = raw_syscall(U_NR_newfstatat, U_AT_FDCWD,
                          (long)(uintptr_t)host_path,
                          (long)(uintptr_t)statbuf,
                          U_AT_SYMLINK_NOFOLLOW, 0, 0);
    if (st == 0) {
        return -U_EADDRINUSE;
    }
    if (st != -U_ENOENT) {
        return (int)st;
    }

    /* 2. Locate last '/' to isolate parent directory. */
    size_t len = u_strlen(host_path);
    while (len > 1U && host_path[len - 1U] == '/') {
        len--;
    }
    size_t slash = len;
    while (slash > 0U && host_path[slash - 1U] != '/') {
        slash--;
    }
    if (slash == 0U) {
        return -U_ENOENT;
    }

    char saved;
    size_t cut = (slash == 1U) ? 1U : (slash - 1U);
    saved = host_path[cut];
    host_path[cut] = '\0';

    long pst = raw_syscall(U_NR_newfstatat, U_AT_FDCWD,
                           (long)(uintptr_t)host_path,
                           (long)(uintptr_t)statbuf, 0, 0, 0);
    int res = 0;
    if (pst < 0) {
        res = (int)pst;
    } else {
        uint32_t mode = 0;
        u_memcpy(&mode, statbuf + U_STAT_MODE_OFFSET, sizeof(mode));
        if ((mode & U_S_IFMT) != U_S_IFDIR) {
            res = -U_ENOTDIR;
        } else {
            long acc = raw_syscall(U_NR_faccessat, U_AT_FDCWD,
                                   (long)(uintptr_t)host_path,
                                   (long)(U_W_OK | U_X_OK), 0, 0, 0);
            if (acc < 0) {
                res = (int)acc;
            }
        }
    }

    host_path[cut] = saved;
    return res;
}

/*
 * Prepare a rewritten AF_UNIX sockaddr_un inside sc->misc.
 *   sc->path_a receives resolved host_path.
 *   sc->path_b receives shadow short_path when *out_use_shadow == 1.
 *   sc->path_c receives resolved virtual path (vpath) for sidecar metadata.
 * Returns:
 *   0  : rewritten sockaddr_un placed in sc->misc (*out_new_len set)
 *   1  : pass through original sockaddr untouched (unnamed/autobind socket)
 *  <0  : negative errno
 */
static int vnet_prepare_unix_addr(
    long              addr,
    long              addrlen,
    ulexec_scratch_t *sc,
    int               is_bind,
    long             *out_new_len,
    int              *out_use_shadow
) {
    sc->path_c[0] = '\0';
    *out_use_shadow = 0;

    if (addrlen <= 2L) {
        return 1;
    }
    const uint8_t *raw = (const uint8_t *)(uintptr_t)addr;

    /* Abstract namespace sockets (sun_path[0] == '\0' && addrlen > 2):
     * namespace per container using "\0td<8hex>:" prefix (11 bytes). */
    if (raw[2] == 0U) {
        size_t orig_len = (size_t)addrlen - 3U;
        if (orig_len == 0U) {
            return 1; /* unnamed / autobind */
        }
        if (orig_len > 107U) {
            orig_len = 107U;
        }
        char pfx[12];
        vnet_abstract_prefix(pfx);
        size_t pfx_len = 11U; /* "tdXXXXXXXX:" */
        size_t copy_len = orig_len;
        if (copy_len > 108U - 1U - pfx_len) {
            copy_len = 108U - 1U - pfx_len;
        }

        u_sockaddr_un_t *sun = (u_sockaddr_un_t *)(void *)sc->misc;
        u_memset(sun, 0, sizeof(*sun));
        sun->sun_family = (uint16_t)U_AF_UNIX;
        sun->sun_path[0] = '\0';
        u_memcpy(sun->sun_path + 1, pfx, pfx_len);
        u_memcpy(sun->sun_path + 1 + pfx_len, raw + 3, copy_len);
        *out_new_len = (long)(2U + 1U + pfx_len + copy_len);
        return 0;
    }

    size_t max_plen = (size_t)addrlen - 2U;
    if (max_plen > 108U) {
        max_plen = 108U;
    }

    char *upath = sc->path_c;
    size_t ulen = 0;
    while (ulen < max_plen && raw[2U + ulen] != 0U) {
        upath[ulen] = (char)raw[2U + ulen];
        ulen++;
    }
    upath[ulen] = '\0';
    if (ulen == 0U) {
        return 1;
    }

    /* bind() uses filename_parentat semantics (never follow final symlink, even
     * with a trailing '/'); connect()/sendto()/sendmsg() follow symlinks
     * inside the container rootfs. */
    int follow = is_bind ? VFS_NOFOLLOW_PARENT : VFS_FOLLOW_FINAL;
    int err = vfs_resolve_at(U_AT_FDCWD, upath, follow,
                             sc->path_a, sizeof(sc->path_a),
                             sc->path_b, sizeof(sc->path_b));
    if (err < 0) {
        return err;
    }
    /* Move normalized vpath into sc->path_c so sc->path_b is free for shadow_path. */
    u_strcpy_safe(sc->path_c, sizeof(sc->path_c), sc->path_b);
    sc->path_b[0] = '\0';

    if (is_bind && (vfs_is_ro_vpath(sc->path_c) || vfs_is_ro_host_path(sc->path_a))) {
        return -U_EROFS;
    }

    /* In OverlayFS mode, preserve any trailing '/' onto sc->path_c
     * so vfs_overlay_prepare_unix_bind() rejects bind("/tmp/nonexistent/") with -ENOENT,
     * ensures lower-only parent directories exist in upper_dir, and rejects existing
     * entries with -EADDRINUSE before bind(). */
    if (is_bind && vfs_overlay_active() && vfs_is_overlay_vpath(sc->path_c)) {
        size_t pre_hlen = u_strlen(sc->path_a);
        size_t pre_vlen = u_strlen(sc->path_c);
        int added_slash = 0;
        if (pre_hlen > 0U && sc->path_a[pre_hlen - 1U] == '/' &&
            pre_vlen > 0U && sc->path_c[pre_vlen - 1U] != '/' &&
            pre_vlen + 1U < sizeof(sc->path_c)) {
            sc->path_c[pre_vlen] = '/';
            sc->path_c[pre_vlen + 1U] = '\0';
            added_slash = 1;
        }
        int perr = vfs_overlay_prepare_unix_bind(sc->path_c, sc->path_a, sizeof(sc->path_a));
        if (added_slash) {
            sc->path_c[pre_vlen] = '\0';
        }
        if (perr < 0) {
            return perr;
        }
    }

    size_t hlen = u_strlen(sc->path_a);
    const char *target = sc->path_a;
    size_t target_len = hlen;

    /* If VFS_FOLLOW_FINAL already resolved a shadow symlink into <sock_dir>/<hash>.sock,
     * connect directly to that shadow socket without double-hashing! */
    if (!is_bind && vnet_path_is_shadow_file(sc->path_a)) {
        if (hlen >= 108U) {
            return -U_ENAMETOOLONG;
        }
        target = sc->path_a;
        target_len = hlen;
    } else if (hlen >= 100U && g_state.cfg.sock_dir[0] != '\0') {
        if (is_bind) {
            /* Validate parent directory exists & is writable BEFORE binding shadow socket! */
            int verr = vnet_validate_bind_parent(sc->path_a, (uint8_t *)(sc->misc + 256));
            if (verr < 0) {
                return verr;
            }
        }

        int slen = vnet_build_shadow_path(sc->path_a, sc->path_b, sizeof(sc->path_b));
        if (slen < 0) {
            return slen;
        }
        target = sc->path_b;
        target_len = (size_t)slen;
        *out_use_shadow = 1;

        if (is_bind) {
            /* Ensure sock_dir exists and remove any stale shadow socket for this hash. */
            raw_syscall(U_NR_mkdirat, U_AT_FDCWD,
                        (long)(uintptr_t)g_state.cfg.sock_dir, 0700, 0, 0, 0);
            raw_syscall(U_NR_unlinkat, U_AT_FDCWD,
                        (long)(uintptr_t)sc->path_b, 0, 0, 0, 0);
        }
    } else if (hlen >= 108U) {
        return -U_ENAMETOOLONG;
    }

    u_sockaddr_un_t *sun = (u_sockaddr_un_t *)(void *)sc->misc;
    u_memset(sun, 0, sizeof(*sun));
    sun->sun_family = (uint16_t)U_AF_UNIX;
    u_memcpy(sun->sun_path, target, target_len + 1U);
    *out_new_len = (long)(2U + target_len + 1U);
    return 0;
}

/* =========================================================================
 * Socket Syscall Handlers (ioctl proxy, AF_NETLINK emulation & IP/UNIX)
 * ========================================================================= */

static long vnet_open_tmp_dgram(void) {
    long fd = raw_syscall(U_NR_socket, (long)U_AF_INET,
                          U_SOCK_DGRAM | U_SOCK_CLOEXEC, 0, 0, 0, 0);
    if (fd == -U_EINVAL) {
        fd = raw_syscall(U_NR_socket, (long)U_AF_INET, U_SOCK_DGRAM, 0, 0, 0, 0);
        if (fd >= 0) {
            raw_syscall(U_NR_fcntl, fd, U_F_SETFD, U_FD_CLOEXEC, 0, 0, 0);
        }
    }
    return fd;
}

typedef struct {
    uint32_t c_iflag;
    uint32_t c_oflag;
    uint32_t c_cflag;
    uint32_t c_lflag;
    uint8_t  c_line;
    uint8_t  c_cc[19];
} u_termios_t;

typedef struct {
    uint32_t c_iflag;
    uint32_t c_oflag;
    uint32_t c_cflag;
    uint32_t c_lflag;
    uint8_t  c_line;
    uint8_t  c_cc[19];
    uint32_t c_ispeed;
    uint32_t c_ospeed;
} u_termios2_t;

_Static_assert(sizeof(u_termios_t) == 36U && sizeof(u_termios2_t) == 44U,
               "termios ABI mismatch");

static const uint32_t k_termios_baud_lo[16] = {
    0U, 50U, 75U, 110U, 134U, 150U, 200U, 300U,
    600U, 1200U, 1800U, 2400U, 4800U, 9600U, 19200U, 38400U
};

static const uint32_t k_termios_baud_hi[16] = {
    38400U /* BOTHER fallback */,
    57600U, 115200U, 230400U, 460800U, 500000U, 576000U, 921600U,
    1000000U, 1152000U, 1500000U, 2000000U, 2500000U, 3000000U, 3500000U, 4000000U
};

static uint32_t vnet_termios_cbaud_to_speed(uint32_t cbaud) {
    uint32_t idx = cbaud & 0x0fU;
    if ((cbaud & U_CBAUDEX) != 0U) {
        return k_termios_baud_hi[idx];
    }
    return k_termios_baud_lo[idx];
}

static uint32_t vnet_termios_speed_to_cbaud(uint32_t speed) {
    for (uint32_t i = 0U; i < 16U; i++) {
        if (k_termios_baud_lo[i] == speed) {
            return i;
        }
    }
    for (uint32_t i = 1U; i < 16U; i++) {
        if (k_termios_baud_hi[i] == speed) {
            return U_CBAUDEX | i;
        }
    }
    return 0x000fU; /* B38400 fallback for non-standard speed */
}

static __attribute__((noinline))
long vnet_ioctl_termios2_fallback(int fd, uint32_t cmd, unsigned long arg) {
    if (arg == 0UL) {
        return -U_EFAULT;
    }

    if (cmd == U_TCGETS2) {
        u_termios_t t1;
        long ret = raw_syscall(U_NR_ioctl, (long)fd, (long)U_TCGETS,
                               (long)(uintptr_t)&t1, 0, 0, 0);
        if (ret < 0) {
            return ret;
        }
        u_termios2_t t2;
        u_memcpy(&t2, &t1, sizeof(t1));
        uint32_t ospeed = vnet_termios_cbaud_to_speed(t1.c_cflag & U_CBAUD);
        uint32_t ibaud_bits = (t1.c_cflag & U_CIBAUD) >> U_IBSHIFT;
        t2.c_ospeed = ospeed;
        t2.c_ispeed = (ibaud_bits != 0U) ? vnet_termios_cbaud_to_speed(ibaud_bits) : ospeed;
        u_memcpy((void *)(uintptr_t)arg, &t2, sizeof(t2));
        return 0;
    }

    uint32_t legacy_cmd;
    if (cmd == U_TCSETS2) {
        legacy_cmd = U_TCSETS;
    } else if (cmd == U_TCSETSW2) {
        legacy_cmd = U_TCSETSW;
    } else {
        legacy_cmd = U_TCSETSF;
    }

    u_termios2_t t2;
    u_memcpy(&t2, (const void *)(uintptr_t)arg, sizeof(t2));
    u_termios_t t1;
    u_memcpy(&t1, &t2, sizeof(t1));
    if ((t1.c_cflag & U_CBAUD) == U_BOTHER) {
        t1.c_cflag = (t1.c_cflag & ~U_CBAUD) | vnet_termios_speed_to_cbaud(t2.c_ospeed);
    }
    if (((t1.c_cflag >> U_IBSHIFT) & U_CBAUD) == U_BOTHER) {
        uint32_t ibaud = vnet_termios_speed_to_cbaud(t2.c_ispeed);
        t1.c_cflag = (t1.c_cflag & ~U_CIBAUD) | ((ibaud << U_IBSHIFT) & U_CIBAUD);
    }
    return raw_syscall(U_NR_ioctl, (long)fd, (long)legacy_cmd,
                       (long)(uintptr_t)&t1, 0, 0, 0);
}

long vnet_ioctl(int fd, unsigned long req, unsigned long arg) {
    long ret = raw_syscall(U_NR_ioctl, (long)fd, (long)req, (long)arg, 0, 0, 0);
    if (ret != -U_EACCES && ret != -U_EPERM) {
        return ret;
    }

    uint32_t cmd = (uint32_t)req;
    if (cmd == U_TCGETS2 || (cmd >= U_TCSETS2 && cmd <= U_TCSETSF2)) {
        return vnet_ioctl_termios2_fallback(fd, cmd, arg);
    }

    int is_hwaddr = 0;
    switch (req) {
    case U_SIOCGIFNAME:
    case U_SIOCGIFCONF:
    case U_SIOCGIFFLAGS:
    case U_SIOCGIFADDR:
    case U_SIOCGIFDSTADDR:
    case U_SIOCGIFBRDADDR:
    case U_SIOCGIFNETMASK:
    case U_SIOCGIFMTU:
    case U_SIOCGIFINDEX:
    case U_SIOCGIFTXQLEN:
        break;
    case U_SIOCGIFHWADDR:
        is_hwaddr = 1;
        break;
    default:
        return ret;
    }

    if (vnet_fd_inode(fd) == 0ULL) {
        return ret;
    }

    long tmp_fd = vnet_open_tmp_dgram();
    if (tmp_fd < 0) {
        return ret;
    }

    long nret = raw_syscall(U_NR_ioctl, tmp_fd, (long)req, (long)arg, 0, 0, 0);
    if (is_hwaddr && (nret == -U_EACCES || nret == -U_EPERM) && arg != 0UL) {
        uint8_t ifr[40];
        u_memset(ifr, 0, sizeof(ifr));
        u_memcpy(ifr, (const void *)(uintptr_t)arg, 16U);
        long iret = raw_syscall(U_NR_ioctl, tmp_fd, (long)U_SIOCGIFINDEX,
                                (long)(uintptr_t)ifr, 0, 0, 0);
        if (iret == 0) {
            int32_t ifindex = 0;
            u_memcpy(&ifindex, ifr + 16, sizeof(ifindex));

            uint16_t flags = 0U;
            u_memset(ifr + 16, 0, sizeof(ifr) - 16U);
            if (raw_syscall(U_NR_ioctl, tmp_fd, (long)U_SIOCGIFFLAGS,
                            (long)(uintptr_t)ifr, 0, 0, 0) == 0) {
                u_memcpy(&flags, ifr + 16, sizeof(flags));
            } else if (ifr[0] == 'l' && ifr[1] == 'o' && ifr[2] == '\0') {
                flags = (uint16_t)U_IFF_LOOPBACK;
            }

            uint8_t hw[16];
            u_memset(hw, 0, sizeof(hw));
            uint16_t fam;
            if ((flags & U_IFF_LOOPBACK) != 0U) {
                fam = (uint16_t)U_ARPHRD_LOOPBACK;
            } else {
                fam = (uint16_t)U_ARPHRD_ETHER;
                hw[2] = 0x02U;
                hw[3] = 0x00U;
                hw[4] = 0x00U;
                hw[5] = 0x00U;
                hw[6] = (uint8_t)((uint32_t)ifindex >> 8);
                hw[7] = (uint8_t)((uint32_t)ifindex & 0xffU);
            }
            u_memcpy(hw, &fam, sizeof(fam));
            u_memcpy((uint8_t *)(uintptr_t)arg + 16, hw, sizeof(hw));
            nret = 0;
        } else {
            nret = iret;
        }
    }

    raw_syscall(U_NR_close, tmp_fd, 0, 0, 0, 0, 0);
    return nret;
}

static int vnet_nl_find_slot_locked(int fd, uint64_t ino, int alloc, int reset_pending) {
    int free_slot = -1;
    for (int i = 0; i < VNET_MAX_NL_SOCKS; i++) {
        if (!g_nl_socks[i].in_use) {
            if (free_slot < 0) {
                free_slot = i;
            }
            continue;
        }
        if (g_nl_socks[i].fd == fd) {
            if (ino != 0ULL && g_nl_socks[i].ino != 0ULL && g_nl_socks[i].ino != ino) {
                /* Stale entry from a closed/reused FD. */
                g_nl_socks[i].in_use      = 0;
                g_nl_socks[i].pending_off = 0U;
                g_nl_socks[i].pending_len = 0U;
                g_nl_socks[i].wake_queued = 0U;
                if (free_slot < 0) {
                    free_slot = i;
                }
                continue;
            }
            if (ino != 0ULL) {
                g_nl_socks[i].ino = ino;
            }
            if (reset_pending) {
                g_nl_socks[i].pending_off = 0U;
                g_nl_socks[i].pending_len = 0U;
            }
            return i;
        }
    }

    if (!alloc) {
        vnet_recompute_nl_active_locked();
        return -1;
    }

    int slot = free_slot;
    if (slot < 0) {
        /* Evict any stale slot whose fd was closed without trapping close(). */
        for (int i = 0; i < VNET_MAX_NL_SOCKS; i++) {
            uint64_t live = vnet_fd_inode(g_nl_socks[i].fd);
            if (live == 0ULL || (g_nl_socks[i].ino != 0ULL && live != g_nl_socks[i].ino)) {
                slot = i;
                break;
            }
        }
    }
    if (slot < 0) {
        slot = (int)(g_nl_cursor++ % VNET_MAX_NL_SOCKS);
    }

    g_nl_socks[slot].in_use      = 1;
    g_nl_socks[slot].fd          = fd;
    g_nl_socks[slot].ino         = ino;
    g_nl_socks[slot].nl_pid      = 0U;
    g_nl_socks[slot].pending_off = 0U;
    g_nl_socks[slot].pending_len = 0U;
    g_nl_socks[slot].wake_queued = 0U;
    return slot;
}

/* Enqueue a single harmless 24-byte non-DUMP RTM_GETADDR to the kernel on fd so
 * the kernel places a 44-byte NLMSG_ERROR packet into fd's real RX queue. This
 * makes kernel poll()/epoll()/select()/settimeout() report POLLIN immediately for
 * our userspace-synthesized RTM_NEWLINK buffer without trapping poll/epoll! */
static __attribute__((noinline)) int vnet_nl_enqueue_kernel_wake(int fd, uint32_t nl_pid) {
    uint8_t req[24];
    u_memset(req, 0, sizeof(req));
    u_nlmsghdr_t h;
    h.nlmsg_len   = (uint32_t)sizeof(req);
    h.nlmsg_type  = (uint16_t)U_RTM_GETADDR;
    h.nlmsg_flags = (uint16_t)U_NLM_F_REQUEST;
    h.nlmsg_seq   = 0x7e57U;
    h.nlmsg_pid   = nl_pid;
    u_memcpy(req, &h, sizeof(h));

    u_sockaddr_nl_t dst;
    dst.nl_family = (uint16_t)U_AF_NETLINK;
    dst.nl_pad    = 0U;
    dst.nl_pid    = 0U;
    dst.nl_groups = 0U;
    long w = raw_syscall(U_NR_sendto, fd, (long)(uintptr_t)req, (long)sizeof(req),
                         U_MSG_DONTWAIT, (long)(uintptr_t)&dst, (long)sizeof(dst));
    return (w == (long)sizeof(req)) ? 1 : 0;
}

static __attribute__((noinline)) void vnet_nl_drain_kernel_wake(int fd) {
    uint8_t sink[64];
    raw_syscall(U_NR_recvfrom, fd, (long)(uintptr_t)sink, (long)sizeof(sink),
                U_MSG_DONTWAIT, 0, 0);
}

static void vnet_nl_clear_wake_by_ino_locked(uint64_t ino) {
    for (int i = 0; i < VNET_MAX_NL_SOCKS; i++) {
        if (g_nl_socks[i].in_use &&
            (ino == 0ULL || g_nl_socks[i].ino == ino)) {
            g_nl_socks[i].wake_queued = 0U;
        }
    }
}

/* Drain any queued wake-up packet before forwarding a new send on the same netlink
 * socket so the dummy wake-up packet can never precede a native kernel reply. */
static __attribute__((noinline)) void vnet_nl_consume_wake_before_send(int fd) {
    if (!g_nl_active || fd < 0) {
        return;
    }
    int need_drain = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    for (int i = 0; i < VNET_MAX_NL_SOCKS; i++) {
        if (g_nl_socks[i].in_use && g_nl_socks[i].fd == fd &&
            g_nl_socks[i].wake_queued != 0U) {
            uint64_t live_ino = vnet_fd_inode(fd);
            if (live_ino != 0ULL &&
                (g_nl_socks[i].ino == 0ULL || g_nl_socks[i].ino == live_ino)) {
                need_drain = 1;
                vnet_nl_clear_wake_by_ino_locked(live_ino);
            } else {
                g_nl_socks[i].in_use      = 0;
                g_nl_socks[i].pending_off = 0U;
                g_nl_socks[i].pending_len = 0U;
                g_nl_socks[i].wake_queued = 0U;
                vnet_recompute_nl_active_locked();
            }
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
    if (need_drain) {
        vnet_nl_drain_kernel_wake(fd);
    }
}

static void vnet_nl_upsert(int fd, uint64_t ino, uint32_t nl_pid, int reset_pending) {
    if (fd < 0) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    int slot = vnet_nl_find_slot_locked(fd, ino, 1, reset_pending);
    if (slot >= 0) {
        if (nl_pid != 0U || reset_pending) {
            g_nl_socks[slot].nl_pid = nl_pid;
        }
        u_atomic_store_rel(&g_nl_active, 1);
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
}

static int vnet_nl_lookup_info(int fd, uint64_t ino, uint32_t *out_pid) {
    if (!g_nl_active || fd < 0) {
        return 0;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    int slot = vnet_nl_find_slot_locked(fd, ino, 0, 0);
    int found = 0;
    if (slot >= 0) {
        if (out_pid != NULL) {
            *out_pid = g_nl_socks[slot].nl_pid;
        }
        found = 1;
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
    return found;
}

static long vnet_relocate_to_nl_band(long fd, int type) {
    if (ulexec_is_nl_fd((int)fd)) {
        return fd;
    }
    long cloexec = ((type & (int)U_SOCK_CLOEXEC) != 0) ? (long)U_O_CLOEXEC : 0L;
    int ranges[2][2];
    int nranges = 0;
    if (g_state.fd_band_high) {
        ranges[nranges][0] = ULEXEC_NL_LO_BASE;
        ranges[nranges][1] = ULEXEC_NL_LO_END;
        nranges++;
    }
    ranges[nranges][0] = ULEXEC_NL_FD_BASE;
    ranges[nranges][1] = ULEXEC_NL_FD_END;
    nranges++;
    for (int ri = 0; ri < nranges; ri++) {
        for (int slot = ranges[ri][0]; slot <= ranges[ri][1]; slot++) {
            if (raw_syscall(U_NR_fcntl, (long)slot, U_F_GETFD, 0, 0, 0, 0) != -U_EBADF) {
                continue;
            }
            long dr = raw_syscall(U_NR_dup3, fd, (long)slot, cloexec, 0, 0, 0);
#ifdef U_NR_dup2
            if (dr == -U_ENOSYS) {
                dr = raw_syscall(U_NR_dup2, fd, (long)slot, 0, 0, 0, 0);
                if (dr >= 0 && cloexec != 0L) {
                    raw_syscall(U_NR_fcntl, dr, U_F_SETFD, U_FD_CLOEXEC, 0, 0, 0);
                }
            }
#endif
            if (dr == (long)slot) {
                raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
                return dr;
            }
            if (dr == -U_EBADF) {
                /* RLIMIT_NOFILE < slot: higher slots cannot succeed. */
                break;
            }
        }
    }
    return fd;
}

static void vnet_icmp_upsert(int fd, uint64_t ino, uint16_t family) {
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    int slot = -1;
    for (int i = 0; i < VNET_MAX_ICMP_SOCKS; i++) {
        if (g_icmp_socks[i].in_use && g_icmp_socks[i].fd == fd) {
            slot = i;
            break;
        }
    }
    if (slot < 0) {
        for (int i = 0; i < VNET_MAX_ICMP_SOCKS; i++) {
            if (!g_icmp_socks[i].in_use) {
                slot = i;
                break;
            }
        }
    }
    if (slot < 0) {
        slot = (int)(g_icmp_cursor++ % VNET_MAX_ICMP_SOCKS);
    }
    g_icmp_socks[slot].in_use      = 1;
    g_icmp_socks[slot].fd          = fd;
    g_icmp_socks[slot].ino         = ino;
    g_icmp_socks[slot].family      = family;
    g_icmp_socks[slot].echo_id_hi  = 0U;
    g_icmp_socks[slot].echo_id_lo  = 0U;
    g_icmp_socks[slot].has_echo_id = 0U;
    u_atomic_store_rel(&g_icmp_active, 1);
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
}

static int vnet_icmp_lookup(int fd, uint16_t *out_family,
                            uint8_t *out_has_id, uint8_t *out_hi, uint8_t *out_lo) {
    if (!g_icmp_active || fd < 0) {
        return 0;
    }
    uint64_t live_ino = vnet_fd_inode(fd);
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    int found = 0;
    for (int i = 0; i < VNET_MAX_ICMP_SOCKS; i++) {
        if (!g_icmp_socks[i].in_use || g_icmp_socks[i].fd != fd) {
            continue;
        }
        if (live_ino == 0ULL || (g_icmp_socks[i].ino != 0ULL && g_icmp_socks[i].ino != live_ino)) {
            g_icmp_socks[i].in_use = 0;
            vnet_recompute_icmp_active_locked();
            break;
        }
        if (out_family) *out_family = g_icmp_socks[i].family;
        if (out_has_id) *out_has_id = g_icmp_socks[i].has_echo_id;
        if (out_hi)     *out_hi     = g_icmp_socks[i].echo_id_hi;
        if (out_lo)     *out_lo     = g_icmp_socks[i].echo_id_lo;
        found = 1;
        break;
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
    return found;
}

static __attribute__((noinline)) void vnet_icmp_note_send_bytes(
    int fd, const uint8_t *hdr, size_t len
) {
    if (!g_icmp_active || fd < 0 || !hdr || len < 8U) {
        return;
    }
    uint64_t live_ino = vnet_fd_inode(fd);
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    for (int i = 0; i < VNET_MAX_ICMP_SOCKS; i++) {
        if (!g_icmp_socks[i].in_use || g_icmp_socks[i].fd != fd) {
            continue;
        }
        if (live_ino == 0ULL || (g_icmp_socks[i].ino != 0ULL && g_icmp_socks[i].ino != live_ino)) {
            g_icmp_socks[i].in_use = 0;
            vnet_recompute_icmp_active_locked();
            break;
        }
        uint16_t fam = g_icmp_socks[i].family;
        if ((fam == U_AF_INET && hdr[0] == 8U /* ICMP_ECHO */ && hdr[1] == 0U) ||
            (fam == U_AF_INET6 && hdr[0] == 128U /* ICMPV6_ECHO_REQUEST */ && hdr[1] == 0U)) {
            g_icmp_socks[i].echo_id_hi  = hdr[4];
            g_icmp_socks[i].echo_id_lo  = hdr[5];
            g_icmp_socks[i].has_echo_id = 1U;
        }
        break;
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
}

static __attribute__((noinline)) void vnet_icmp_note_send_iov(int fd, const u_msghdr_t *mh) {
    if (!g_icmp_active || !mh || !mh->msg_iov || mh->msg_iovlen == 0U) {
        return;
    }
    uint8_t hdr[8];
    size_t got = 0U;
    const u_iovec_t *iovs = (const u_iovec_t *)mh->msg_iov;
    size_t n_iov = (size_t)mh->msg_iovlen;
    if (n_iov > 64U) {
        n_iov = 64U;
    }
    for (size_t i = 0U; i < n_iov && got < 8U; i++) {
        u_iovec_t iv;
        u_memcpy(&iv, &iovs[i], sizeof(iv));
        if (!iv.iov_base || iv.iov_len == 0U) {
            continue;
        }
        size_t take = 8U - got;
        if (take > iv.iov_len) {
            take = iv.iov_len;
        }
        u_memcpy(hdr + got, iv.iov_base, take);
        got += take;
    }
    if (got >= 8U) {
        vnet_icmp_note_send_bytes(fd, hdr, got);
    }
}

/* RFC 1624 incremental checksum update when restoring the guest's ICMP Echo ID
 * overwritten by Linux SOCK_DGRAM ping_sock (identical math for ICMPv4 & ICMPv6). */
static void vnet_icmp_patch_reply_id(uint8_t *icmp, size_t len, uint16_t family,
                                     uint8_t want_hi, uint8_t want_lo) {
    if (!icmp || len < 8U) {
        return;
    }
    int is_reply = ((family == U_AF_INET  && icmp[0] == 0U   && icmp[1] == 0U) ||
                    (family == U_AF_INET6 && icmp[0] == 129U && icmp[1] == 0U)) ? 1 : 0;
    if (!is_reply) {
        return;
    }
    uint16_t old_csum = (uint16_t)(((uint16_t)icmp[2] << 8) | (uint16_t)icmp[3]);
    uint16_t old_id   = (uint16_t)(((uint16_t)icmp[4] << 8) | (uint16_t)icmp[5]);
    uint16_t new_id   = (uint16_t)(((uint16_t)want_hi << 8) | (uint16_t)want_lo);
    if (old_id == new_id) {
        return;
    }
    uint32_t sum = ((uint32_t)(~old_csum) & 0xffffU) +
                   ((uint32_t)(~old_id) & 0xffffU) +
                   (uint32_t)new_id;
    while (sum >> 16) {
        sum = (sum & 0xffffU) + (sum >> 16);
    }
    uint16_t new_csum = (uint16_t)((~sum) & 0xffffU);
    icmp[2] = (uint8_t)(new_csum >> 8);
    icmp[3] = (uint8_t)(new_csum & 0xffU);
    icmp[4] = want_hi;
    icmp[5] = want_lo;
}

static void vnet_icmp_build_ip4_hdr(uint8_t hdr[20], uint16_t icmp_len, uint8_t ttl,
                                    uint32_t src_ip_be, uint32_t dst_ip_be) {
    u_memset(hdr, 0, 20U);
    hdr[0] = 0x45U;
    uint16_t tot = (uint16_t)(20U + icmp_len);
    hdr[2] = (uint8_t)(tot >> 8);
    hdr[3] = (uint8_t)(tot & 0xffU);
    hdr[8] = (ttl != 0U) ? ttl : 64U;
    hdr[9] = (uint8_t)U_IPPROTO_ICMP;
    u_memcpy(hdr + 12, &src_ip_be, 4U);
    u_memcpy(hdr + 16, &dst_ip_be, 4U);

    uint32_t sum = 0U;
    for (int i = 0; i < 20; i += 2) {
        sum += ((uint32_t)hdr[i] << 8) | (uint32_t)hdr[i + 1];
    }
    while (sum >> 16) {
        sum = (sum & 0xffffU) + (sum >> 16);
    }
    uint16_t csum = (uint16_t)((~sum) & 0xffffU);
    hdr[10] = (uint8_t)(csum >> 8);
    hdr[11] = (uint8_t)(csum & 0xffU);
}

static uint32_t vnet_icmp_guess_dst_ip(int fd, uint32_t src_ip_be) {
    u_sockaddr_in_t local;
    u_memset(&local, 0, sizeof(local));
    uint32_t llen = (uint32_t)sizeof(local);
    if (raw_syscall(U_NR_getsockname, fd, (long)(uintptr_t)&local,
                    (long)(uintptr_t)&llen, 0, 0, 0) == 0 &&
        llen >= (uint32_t)sizeof(local) &&
        local.sin_family == (uint16_t)U_AF_INET &&
        local.sin_addr != 0U) {
        return local.sin_addr;
    }
    return vnet_is_loopback_v4(src_ip_be) ? U_LOOPBACK_IP_BE : 0U;
}

static uint8_t vnet_icmp_extract_cmsg_ttl(const void *ctrl, size_t ctrl_len) {
    if (!ctrl || ctrl_len < sizeof(u_cmsghdr_t)) {
        return 64U;
    }
    const size_t align = sizeof(size_t);
    const size_t data_off = (sizeof(u_cmsghdr_t) + align - 1U) & ~(align - 1U);
    size_t off = 0U;
    while (off + sizeof(u_cmsghdr_t) <= ctrl_len) {
        u_cmsghdr_t ch;
        u_memcpy(&ch, (const uint8_t *)ctrl + off, sizeof(ch));
        size_t rem = ctrl_len - off;
        if (ch.cmsg_len < sizeof(u_cmsghdr_t) || ch.cmsg_len > rem) {
            break;
        }
        if (ch.cmsg_level == U_IPPROTO_IP && ch.cmsg_type == U_IP_TTL &&
            ch.cmsg_len >= data_off + 4U) {
            int ttl_val = 0;
            u_memcpy(&ttl_val, (const uint8_t *)ctrl + off + data_off, 4U);
            if (ttl_val >= 1 && ttl_val <= 255) {
                return (uint8_t)ttl_val;
            }
        }
        if (ch.cmsg_len > ctrl_len - (align - 1U)) {
            break;
        }
        size_t step = (ch.cmsg_len + (align - 1U)) & ~(align - 1U);
        if (step == 0U || step > rem) {
            break;
        }
        off += step;
    }
    return 64U;
}

/* Receive an IPv4 SOCK_DGRAM ICMP packet while always requesting kernel IP_TTL cmsg
 * so even recvfrom() callers and recvmsg() callers without msg_control see real wire TTL. */
static long vnet_icmp_recvmsg_ip4(
    int fd, u_msghdr_t *lmh, long flags, uint8_t *out_ttl
) {
    uint64_t local_ctrl[8];
    int borrow = (lmh->msg_control == NULL || lmh->msg_controllen == 0U) ? 1 : 0;
    if (borrow) {
        lmh->msg_control    = local_ctrl;
        lmh->msg_controllen = sizeof(local_ctrl);
    }
    long r = raw_syscall(U_NR_recvmsg, fd, (long)(uintptr_t)lmh, flags, 0, 0, 0);
    if (r >= 0) {
        *out_ttl = vnet_icmp_extract_cmsg_ttl(lmh->msg_control,
                                              (size_t)lmh->msg_controllen);
    }
    if (borrow) {
        lmh->msg_control    = NULL;
        lmh->msg_controllen = 0U;
        lmh->msg_flags     &= ~(int)U_MSG_CTRUNC;
    }
    return r;
}

static __attribute__((noinline)) long vnet_icmp_try_recvfrom(
    int fd, long buf, long len, long flags, long addr, long addrlen_ptr, int *handled
) {
    uint16_t fam = 0U;
    uint8_t  has_id = 0U, id_hi = 0U, id_lo = 0U;
    if (!vnet_icmp_lookup(fd, &fam, &has_id, &id_hi, &id_lo)) {
        *handled = 0;
        return 0;
    }
    *handled = 1;

    if (fam == U_AF_INET6) {
        long r = raw_syscall(U_NR_recvfrom, fd, buf, len, flags, addr, addrlen_ptr);
        if (r >= 8L && buf != 0 && len >= 8L && has_id) {
            size_t avail = ((size_t)r < (size_t)len) ? (size_t)r : (size_t)len;
            vnet_icmp_patch_reply_id((uint8_t *)(uintptr_t)buf, avail,
                                     U_AF_INET6, id_hi, id_lo);
        }
        return r;
    }

    /* IPv4 SOCK_RAW IPPROTO_ICMP delivers [20-byte IPv4 header + ICMP payload]. */
    u_sockaddr_in_t local_src;
    uint32_t local_slen = (uint32_t)sizeof(local_src);
    int use_local_src = (addr == 0 || addrlen_ptr == 0) ? 1 : 0;
    if (!use_local_src) {
        uint32_t cap = 0U;
        u_memcpy(&cap, (const void *)(uintptr_t)addrlen_ptr, sizeof(cap));
        if (cap < (uint32_t)sizeof(u_sockaddr_in_t)) {
            use_local_src = 1;
        }
    }
    u_memset(&local_src, 0, sizeof(local_src));
    long use_addr = use_local_src ? (long)(uintptr_t)&local_src : addr;
    long use_alen = use_local_src ? (long)(uintptr_t)&local_slen : addrlen_ptr;

    if (buf == 0 || len <= 0L) {
        long r = raw_syscall(U_NR_recvfrom, fd, buf, len, flags, use_addr, use_alen);
        if (r >= 0 && (flags & U_MSG_TRUNC) != 0L) {
            return r + 20L;
        }
        return r;
    }

    if (len >= 20L) {
        u_iovec_t liov;
        liov.iov_base = (void *)(uintptr_t)(buf + 20L);
        liov.iov_len  = (size_t)(len - 20L);

        uint32_t namelen = local_slen;
        if (!use_local_src) {
            u_memcpy(&namelen, (const void *)(uintptr_t)use_alen, sizeof(namelen));
        }
        u_msghdr_t mh;
        u_memset(&mh, 0, sizeof(mh));
        mh.msg_name    = (void *)(uintptr_t)use_addr;
        mh.msg_namelen = namelen;
        mh.msg_iov     = &liov;
        mh.msg_iovlen  = 1U;

        uint8_t ttl = 64U;
        long r = vnet_icmp_recvmsg_ip4(fd, &mh, flags, &ttl);
        if (r < 0) {
            return r;
        }
        u_memcpy((void *)(uintptr_t)use_alen, &mh.msg_namelen, sizeof(mh.msg_namelen));
        uint32_t src_ip = U_LOOPBACK_IP_BE;
        u_sockaddr_in_t sin;
        uint32_t alen = 0U;
        u_memcpy(&alen, (const void *)(uintptr_t)use_alen, sizeof(alen));
        if (alen >= (uint32_t)sizeof(sin)) {
            u_memcpy(&sin, (const void *)(uintptr_t)use_addr, sizeof(sin));
            if (sin.sin_family == (uint16_t)U_AF_INET) {
                src_ip = sin.sin_addr;
            }
        }
        if (use_local_src && addr != 0 && addrlen_ptr != 0) {
            uint32_t cap = 0U;
            u_memcpy(&cap, (const void *)(uintptr_t)addrlen_ptr, sizeof(cap));
            uint32_t copy_n = (local_slen < cap) ? local_slen : cap;
            if (copy_n > 0U) {
                u_memcpy((void *)(uintptr_t)addr, &local_src, copy_n);
            }
            u_memcpy((void *)(uintptr_t)addrlen_ptr, &local_slen, sizeof(local_slen));
        }
        size_t copied = ((size_t)r <= (size_t)(len - 20L)) ? (size_t)r : (size_t)(len - 20L);
        if (has_id && copied >= 8U) {
            vnet_icmp_patch_reply_id((uint8_t *)(uintptr_t)(buf + 20L), copied,
                                     U_AF_INET, id_hi, id_lo);
        }
        uint16_t hdr_icmp_len = (r > 65515L) ? 65515U : (uint16_t)r;
        uint32_t dst_ip = vnet_icmp_guess_dst_ip(fd, src_ip);
        vnet_icmp_build_ip4_hdr((uint8_t *)(uintptr_t)buf, hdr_icmp_len, ttl, src_ip, dst_ip);
        return ((flags & U_MSG_TRUNC) != 0L) ? (r + 20L) : (long)(copied + 20U);
    }

    /* Tiny caller buffer (< 20 bytes): synthesize header in stack buf and truncate. */
    uint8_t tmp[64];
    long r = raw_syscall(U_NR_recvfrom, fd, (long)(uintptr_t)(tmp + 20), 44L, flags,
                         use_addr, use_alen);
    if (r < 0) {
        return r;
    }
    uint32_t src_ip = U_LOOPBACK_IP_BE;
    u_sockaddr_in_t sin;
    uint32_t alen = 0U;
    u_memcpy(&alen, (const void *)(uintptr_t)use_alen, sizeof(alen));
    if (alen >= (uint32_t)sizeof(sin)) {
        u_memcpy(&sin, (const void *)(uintptr_t)use_addr, sizeof(sin));
        if (sin.sin_family == (uint16_t)U_AF_INET) {
            src_ip = sin.sin_addr;
        }
    }
    uint16_t hdr_icmp_len = (r > 65515L) ? 65515U : (uint16_t)r;
    uint32_t dst_ip = vnet_icmp_guess_dst_ip(fd, src_ip);
    vnet_icmp_build_ip4_hdr(tmp, hdr_icmp_len, 64U, src_ip, dst_ip);
    u_memcpy((void *)(uintptr_t)buf, tmp, (size_t)len);
    return ((flags & U_MSG_TRUNC) != 0L) ? (r + 20L) : len;
}

static __attribute__((noinline)) long vnet_icmp_try_recvmsg(
    int fd, long msg_ptr, long flags, int *handled
) {
    uint16_t fam = 0U;
    uint8_t  has_id = 0U, id_hi = 0U, id_lo = 0U;
    if (!vnet_icmp_lookup(fd, &fam, &has_id, &id_hi, &id_lo)) {
        *handled = 0;
        return 0;
    }
    *handled = 1;

    if (msg_ptr == 0) {
        return raw_syscall(U_NR_recvmsg, fd, msg_ptr, flags, 0, 0, 0);
    }

    if (fam == U_AF_INET6) {
        long r = raw_syscall(U_NR_recvmsg, fd, msg_ptr, flags, 0, 0, 0);
        if (r >= 8L && has_id) {
            u_msghdr_t mh;
            u_memcpy(&mh, (const void *)(uintptr_t)msg_ptr, sizeof(mh));
            if (mh.msg_iov != NULL && mh.msg_iovlen > 0U) {
                const u_iovec_t *iovs = (const u_iovec_t *)mh.msg_iov;
                u_iovec_t iv0;
                u_memcpy(&iv0, &iovs[0], sizeof(iv0));
                if (iv0.iov_base != NULL && iv0.iov_len >= 8U) {
                    size_t avail = ((size_t)r < iv0.iov_len) ? (size_t)r : iv0.iov_len;
                    vnet_icmp_patch_reply_id((uint8_t *)iv0.iov_base, avail,
                                             U_AF_INET6, id_hi, id_lo);
                } else {
                    uint8_t hdr[8];
                    size_t got = 0U;
                    size_t n_iov = (size_t)mh.msg_iovlen;
                    if (n_iov > 64U) n_iov = 64U;
                    for (size_t i = 0U; i < n_iov && got < 8U; i++) {
                        u_iovec_t iv;
                        u_memcpy(&iv, &iovs[i], sizeof(iv));
                        if (!iv.iov_base || iv.iov_len == 0U) continue;
                        size_t take = 8U - got;
                        if (take > iv.iov_len) take = iv.iov_len;
                        u_memcpy(hdr + got, iv.iov_base, take);
                        got += take;
                    }
                    if (got == 8U) {
                        vnet_icmp_patch_reply_id(hdr, 8U, U_AF_INET6, id_hi, id_lo);
                        size_t put = 0U;
                        for (size_t i = 0U; i < n_iov && put < 8U; i++) {
                            u_iovec_t iv;
                            u_memcpy(&iv, &iovs[i], sizeof(iv));
                            if (!iv.iov_base || iv.iov_len == 0U) continue;
                            size_t take = 8U - put;
                            if (take > iv.iov_len) take = iv.iov_len;
                            u_memcpy(iv.iov_base, hdr + put, take);
                            put += take;
                        }
                    }
                }
            }
        }
        return r;
    }

    /* IPv4 recvmsg: prepend synthetic 20-byte IPv4 header + restore Echo ID. */
    u_msghdr_t orig_mh;
    u_memcpy(&orig_mh, (const void *)(uintptr_t)msg_ptr, sizeof(orig_mh));
    if (orig_mh.msg_iov == NULL || orig_mh.msg_iovlen == 0U) {
        long r = raw_syscall(U_NR_recvmsg, fd, msg_ptr, flags, 0, 0, 0);
        if (r >= 0 && (flags & U_MSG_TRUNC) != 0L) {
            return r + 20L;
        }
        return r;
    }

    u_sockaddr_in_t local_src;
    u_memset(&local_src, 0, sizeof(local_src));
    int need_local_name = (orig_mh.msg_name == NULL ||
                           orig_mh.msg_namelen < (uint32_t)sizeof(u_sockaddr_in_t)) ? 1 : 0;

    /* Fast zero-copy path for single-iov >= 20 bytes (iputils-ping / standard callers). */
    if (orig_mh.msg_iovlen == 1U) {
        u_iovec_t iv0;
        u_memcpy(&iv0, orig_mh.msg_iov, sizeof(iv0));
        if (iv0.iov_base != NULL && iv0.iov_len >= 20U) {
            u_iovec_t liov;
            liov.iov_base = (uint8_t *)iv0.iov_base + 20U;
            liov.iov_len  = iv0.iov_len - 20U;

            u_msghdr_t lmh = orig_mh;
            lmh.msg_iov    = &liov;
            lmh.msg_iovlen = 1U;
            if (need_local_name) {
                lmh.msg_name    = &local_src;
                lmh.msg_namelen = (uint32_t)sizeof(local_src);
            }

            uint8_t ttl = 64U;
            long r = vnet_icmp_recvmsg_ip4(fd, &lmh, flags, &ttl);
            if (r < 0) {
                return r;
            }
            uint32_t src_ip = U_LOOPBACK_IP_BE;
            if (lmh.msg_name != NULL && lmh.msg_namelen >= (uint32_t)sizeof(u_sockaddr_in_t)) {
                u_sockaddr_in_t sin;
                u_memcpy(&sin, lmh.msg_name, sizeof(sin));
                if (sin.sin_family == (uint16_t)U_AF_INET) {
                    src_ip = sin.sin_addr;
                }
            }
            if (need_local_name && orig_mh.msg_name != NULL && orig_mh.msg_namelen > 0U) {
                uint32_t copy_n = (lmh.msg_namelen < orig_mh.msg_namelen)
                                  ? lmh.msg_namelen : orig_mh.msg_namelen;
                u_memcpy(orig_mh.msg_name, &local_src, copy_n);
                orig_mh.msg_namelen = lmh.msg_namelen;
            } else if (!need_local_name) {
                orig_mh.msg_namelen = lmh.msg_namelen;
            }
            orig_mh.msg_controllen = lmh.msg_controllen;
            orig_mh.msg_flags      = lmh.msg_flags;
            u_memcpy((void *)(uintptr_t)msg_ptr, &orig_mh, sizeof(orig_mh));

            size_t copied = ((size_t)r <= liov.iov_len) ? (size_t)r : liov.iov_len;
            if (has_id && copied >= 8U) {
                vnet_icmp_patch_reply_id((uint8_t *)iv0.iov_base + 20U, copied,
                                         U_AF_INET, id_hi, id_lo);
            }
            uint16_t hdr_icmp_len = (r > 65515L) ? 65515U : (uint16_t)r;
            uint32_t dst_ip = vnet_icmp_guess_dst_ip(fd, src_ip);
            vnet_icmp_build_ip4_hdr((uint8_t *)iv0.iov_base, hdr_icmp_len, ttl, src_ip, dst_ip);
            return ((flags & U_MSG_TRUNC) != 0L) ? (r + 20L) : (long)(copied + 20U);
        }
    }

    /* Multi-iov or tiny-iov fallback via scratch buffer. */
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    const u_iovec_t *iovs = (const u_iovec_t *)orig_mh.msg_iov;
    size_t n_iov = (size_t)orig_mh.msg_iovlen;
    if (n_iov > 64U) n_iov = 64U;
    size_t total_cap = 0U;
    for (size_t i = 0U; i < n_iov; i++) {
        u_iovec_t iv;
        u_memcpy(&iv, &iovs[i], sizeof(iv));
        if (iv.iov_len > 4096U - total_cap) {
            total_cap = 4096U;
            break;
        }
        total_cap += iv.iov_len;
    }
    size_t icmp_cap = (total_cap > 20U) ? (total_cap - 20U) : 0U;
    if (icmp_cap > 4076U) icmp_cap = 4076U;

    u_iovec_t liov;
    liov.iov_base = sc->path_a + 20;
    liov.iov_len  = (icmp_cap > 0U) ? icmp_cap : 64U;

    u_msghdr_t lmh = orig_mh;
    lmh.msg_iov    = &liov;
    lmh.msg_iovlen = 1U;
    if (need_local_name) {
        lmh.msg_name    = &local_src;
        lmh.msg_namelen = (uint32_t)sizeof(local_src);
    }

    uint8_t ttl = 64U;
    long r = vnet_icmp_recvmsg_ip4(fd, &lmh, flags, &ttl);
    if (r < 0) {
        ulexec_release_scratch(sc);
        return r;
    }
    uint32_t src_ip = U_LOOPBACK_IP_BE;
    if (lmh.msg_name != NULL && lmh.msg_namelen >= (uint32_t)sizeof(u_sockaddr_in_t)) {
        u_sockaddr_in_t sin;
        u_memcpy(&sin, lmh.msg_name, sizeof(sin));
        if (sin.sin_family == (uint16_t)U_AF_INET) {
            src_ip = sin.sin_addr;
        }
    }
    if (need_local_name && orig_mh.msg_name != NULL && orig_mh.msg_namelen > 0U) {
        uint32_t copy_n = (lmh.msg_namelen < orig_mh.msg_namelen)
                          ? lmh.msg_namelen : orig_mh.msg_namelen;
        u_memcpy(orig_mh.msg_name, &local_src, copy_n);
        orig_mh.msg_namelen = lmh.msg_namelen;
    } else if (!need_local_name) {
        orig_mh.msg_namelen = lmh.msg_namelen;
    }
    orig_mh.msg_controllen = lmh.msg_controllen;
    orig_mh.msg_flags      = lmh.msg_flags;

    size_t got_icmp = ((size_t)r <= liov.iov_len) ? (size_t)r : liov.iov_len;
    if (has_id && got_icmp >= 8U) {
        vnet_icmp_patch_reply_id((uint8_t *)sc->path_a + 20, got_icmp,
                                 U_AF_INET, id_hi, id_lo);
    }
    uint16_t hdr_icmp_len = (r > 65515L) ? 65515U : (uint16_t)r;
    uint32_t dst_ip = vnet_icmp_guess_dst_ip(fd, src_ip);
    vnet_icmp_build_ip4_hdr((uint8_t *)sc->path_a, hdr_icmp_len, ttl, src_ip, dst_ip);

    size_t total_avail = 20U + got_icmp;
    size_t to_copy = (total_avail < total_cap) ? total_avail : total_cap;
    if (to_copy < total_avail) {
        orig_mh.msg_flags |= (int)U_MSG_TRUNC;
    }
    size_t off = 0U;
    for (size_t i = 0U; i < n_iov && off < to_copy; i++) {
        u_iovec_t iv;
        u_memcpy(&iv, &iovs[i], sizeof(iv));
        if (!iv.iov_base || iv.iov_len == 0U) continue;
        size_t chunk = to_copy - off;
        if (chunk > iv.iov_len) chunk = iv.iov_len;
        u_memcpy(iv.iov_base, sc->path_a + off, chunk);
        off += chunk;
    }
    u_memcpy((void *)(uintptr_t)msg_ptr, &orig_mh, sizeof(orig_mh));
    ulexec_release_scratch(sc);
    return ((flags & U_MSG_TRUNC) != 0L) ? (r + 20L) : (long)off;
}

long vnet_setsockopt(int fd, int level, int optname, long optval, int optlen) {
    long ret = raw_syscall(U_NR_setsockopt, (long)fd, (long)level, (long)optname,
                           optval, (long)optlen, 0);
    if (ret == 0 && level == (int)U_IPPROTO_IPV6 && optname == (int)U_IPV6_V6ONLY &&
        (g_state.cfg.flags & ULEXEC_FLAG_NET_REMAP)) {
        vnet_on_setsockopt_v6only(fd, optval, (long)optlen);
    } else if (ret == -U_ENOPROTOOPT && g_icmp_active) {
        uint16_t fam = 0U;
        if (vnet_icmp_lookup(fd, &fam, NULL, NULL, NULL)) {
            if (fam == U_AF_INET && level == U_SOL_RAW && optname == U_ICMP_FILTER) {
                return 0;
            }
            if (fam == U_AF_INET6 &&
                ((level == U_SOL_RAW && optname == U_IPV6_CHECKSUM) ||
                 (level == (int)U_IPPROTO_ICMPV6 && optname == U_ICMPV6_FILTER))) {
                return 0;
            }
        }
    }
    return ret;
}

long vnet_socket(int domain, int type, int protocol) {
    long fd = raw_syscall(U_NR_socket, (long)domain, (long)type, (long)protocol, 0, 0, 0);
    if (fd < 0) {
        if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
            domain == (int)U_AF_NETLINK &&
            protocol == (int)U_NETLINK_AUDIT &&
            (fd == -U_EPERM || fd == -U_EACCES)) {
            return -U_EPROTONOSUPPORT;
        }
        /* #5 Non-root ping: Try-Native-First fallback from SOCK_RAW ICMP/ICMPV6
         * to unprivileged SOCK_DGRAM ping sockets when CAP_NET_RAW is absent. */
        if ((fd == -U_EPERM || fd == -U_EACCES) &&
            ((type & 0xf) == (int)U_SOCK_RAW) &&
            ((domain == (int)U_AF_INET && protocol == (int)U_IPPROTO_ICMP) ||
             (domain == (int)U_AF_INET6 && protocol == (int)U_IPPROTO_ICMPV6))) {
            int dgram_type = (type & ~0xf) | (int)U_SOCK_DGRAM;
            long dfd = raw_syscall(U_NR_socket, (long)domain, (long)dgram_type,
                                   (long)protocol, 0, 0, 0);
            if (dfd >= 0) {
                if (g_state.virt_nofile_active &&
                    (uint64_t)dfd >= g_state.virt_nofile_cur) {
                    raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
                    return -U_EMFILE;
                }
                if (domain == (int)U_AF_INET) {
                    int one = 1;
                    (void)raw_syscall(U_NR_setsockopt, dfd, (long)U_IPPROTO_IP,
                                      (long)U_IP_RECVTTL, (long)(uintptr_t)&one,
                                      (long)sizeof(one), 0);
                }
                dfd = vnet_relocate_to_nl_band(dfd, type);
                vnet_icmp_upsert((int)dfd, vnet_fd_inode((int)dfd), (uint16_t)domain);
                return dfd;
            }
        }
        return fd;
    }

    if (g_state.virt_nofile_active &&
        (uint64_t)fd >= g_state.virt_nofile_cur) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return -U_EMFILE;
    }

    if (domain == (int)U_AF_NETLINK && protocol == (int)U_NETLINK_ROUTE) {
        fd = vnet_relocate_to_nl_band(fd, type);
        vnet_nl_upsert((int)fd, vnet_fd_inode((int)fd), 0U, 1);
    }

    return fd;
}

static int vnet_nl_stage_append(ulexec_scratch_t *sc, uint32_t *pos,
                                const void *data, uint32_t len) {
    if (*pos > VNET_NL_BUF_SIZE || len > VNET_NL_BUF_SIZE - *pos) {
        return -1;
    }
    const uint8_t *src = (const uint8_t *)data;
    uint32_t p = *pos;
    if (p < 4096U) {
        uint32_t n1 = 4096U - p;
        if (n1 > len) {
            n1 = len;
        }
        u_memcpy(sc->path_a + p, src, n1);
        p += n1;
        src += n1;
        len -= n1;
    }
    if (len > 0U) {
        u_memcpy(sc->path_b + (p - 4096U), src, len);
        p += len;
    }
    *pos = p;
    return 0;
}

static uint32_t vnet_nl_put_rta(uint8_t *msg, uint32_t off,
                                uint16_t rta_type, const void *val, uint32_t val_len) {
    u_rtattr_t rta;
    rta.rta_len  = (uint16_t)(4U + val_len);
    rta.rta_type = rta_type;
    u_memcpy(msg + off, &rta, sizeof(rta));
    if (val_len > 0U) {
        u_memcpy(msg + off + 4U, val, val_len);
    }
    return off + ((4U + val_len + 3U) & ~3U);
}

static __attribute__((noinline)) int vnet_nl_append_link(
    int               tmp_fd,
    int32_t           idx,
    uint32_t          seq,
    uint32_t          nl_pid,
    int               is_dump,
    ulexec_scratch_t *sc,
    uint32_t         *stage_len
) {
    uint8_t ifr[40];
    u_memset(ifr, 0, sizeof(ifr));
    u_memcpy(ifr + 16, &idx, sizeof(idx));
    if (raw_syscall(U_NR_ioctl, tmp_fd, (long)U_SIOCGIFNAME,
                    (long)(uintptr_t)ifr, 0, 0, 0) != 0) {
        return 0;
    }

    char ifname[16];
    u_memcpy(ifname, ifr, 16U);
    ifname[15] = '\0';
    uint32_t nlen = (uint32_t)u_strlen(ifname);
    if (nlen == 0U) {
        return 0;
    }

    uint16_t if_flags = 0U;
    u_memset(ifr, 0, sizeof(ifr));
    u_memcpy(ifr, ifname, nlen + 1U);
    if (raw_syscall(U_NR_ioctl, tmp_fd, (long)U_SIOCGIFFLAGS,
                    (long)(uintptr_t)ifr, 0, 0, 0) == 0) {
        u_memcpy(&if_flags, ifr + 16, sizeof(if_flags));
    } else if (u_strcmp(ifname, "lo") == 0) {
        if_flags = (uint16_t)(U_IFF_UP | U_IFF_LOOPBACK);
    }

    int is_lo = ((if_flags & U_IFF_LOOPBACK) != 0U) ? 1 : 0;
    uint32_t mtu = is_lo ? 65536U : 1500U;
    u_memset(ifr, 0, sizeof(ifr));
    u_memcpy(ifr, ifname, nlen + 1U);
    if (raw_syscall(U_NR_ioctl, tmp_fd, (long)U_SIOCGIFMTU,
                    (long)(uintptr_t)ifr, 0, 0, 0) == 0) {
        int32_t m = 0;
        u_memcpy(&m, ifr + 16, sizeof(m));
        if (m > 0) {
            mtu = (uint32_t)m;
        }
    }

    uint8_t msg[128];
    u_memset(msg, 0, sizeof(msg));

    u_ifinfomsg_t ifi;
    ifi.ifi_family = 0U;
    ifi.__ifi_pad  = 0U;
    ifi.ifi_type   = is_lo ? (uint16_t)U_ARPHRD_LOOPBACK : (uint16_t)U_ARPHRD_ETHER;
    ifi.ifi_index  = idx;
    ifi.ifi_flags  = (uint32_t)if_flags;
    ifi.ifi_change = 0U;
    u_memcpy(msg + 16, &ifi, sizeof(ifi));

    uint32_t off = 32U;
    off = vnet_nl_put_rta(msg, off, (uint16_t)U_IFLA_IFNAME, ifname, nlen + 1U);
    off = vnet_nl_put_rta(msg, off, (uint16_t)U_IFLA_MTU, &mtu, sizeof(mtu));

    uint8_t oper = ((if_flags & U_IFF_UP) != 0U)
                   ? (uint8_t)U_IF_OPER_UP : (uint8_t)U_IF_OPER_DOWN;
    off = vnet_nl_put_rta(msg, off, (uint16_t)U_IFLA_OPERSTATE, &oper, sizeof(oper));

    uint8_t mac[6];
    uint8_t bcast[6];
    if (is_lo) {
        u_memset(mac, 0, sizeof(mac));
        u_memset(bcast, 0, sizeof(bcast));
    } else {
        mac[0] = 0x02U;
        mac[1] = 0x00U;
        mac[2] = 0x00U;
        mac[3] = 0x00U;
        mac[4] = (uint8_t)((uint32_t)idx >> 8);
        mac[5] = (uint8_t)((uint32_t)idx & 0xffU);
        u_memset(bcast, 0xff, sizeof(bcast));
    }
    off = vnet_nl_put_rta(msg, off, (uint16_t)U_IFLA_ADDRESS, mac, sizeof(mac));
    off = vnet_nl_put_rta(msg, off, (uint16_t)U_IFLA_BROADCAST, bcast, sizeof(bcast));

    u_nlmsghdr_t nlh;
    nlh.nlmsg_len   = off;
    nlh.nlmsg_type  = (uint16_t)U_RTM_NEWLINK;
    nlh.nlmsg_flags = is_dump ? (uint16_t)U_NLM_F_MULTI : 0U;
    nlh.nlmsg_seq   = seq;
    nlh.nlmsg_pid   = nl_pid;
    u_memcpy(msg, &nlh, sizeof(nlh));

    uint32_t reserve = is_dump ? 20U : 0U;
    if (*stage_len + off + reserve <= VNET_NL_BUF_SIZE) {
        vnet_nl_stage_append(sc, stage_len, msg, off);
    }
    return 1;
}

static __attribute__((noinline)) long vnet_nl_emulate_getlink(
    int            fd,
    const uint8_t *req_hdr,
    size_t         hdr_len,
    size_t         total_len,
    int            dest_is_nl
) {
    if (hdr_len < sizeof(u_nlmsghdr_t)) {
        return -1;
    }

    u_nlmsghdr_t nlh;
    u_memcpy(&nlh, req_hdr, sizeof(nlh));
    if (nlh.nlmsg_type != (uint16_t)U_RTM_GETLINK || nlh.nlmsg_len < sizeof(u_nlmsghdr_t)) {
        return -1;
    }

    uint64_t ino = vnet_fd_inode(fd);
    if (ino == 0ULL) {
        return -1;
    }

    u_sockaddr_nl_t sn;
    u_memset(&sn, 0, sizeof(sn));
    uint32_t snlen = (uint32_t)sizeof(sn);
    long gsr = raw_syscall(U_NR_getsockname, fd, (long)(uintptr_t)&sn,
                           (long)(uintptr_t)&snlen, 0, 0, 0);
    int sock_is_nl = (gsr == 0 && snlen >= 2U && sn.nl_family == (uint16_t)U_AF_NETLINK) ? 1 : 0;
    uint32_t cached_pid = 0U;
    int tracked_nl = vnet_nl_lookup_info(fd, ino, &cached_pid);
    if (!dest_is_nl && !tracked_nl && !sock_is_nl) {
        return -1;
    }

    uint32_t my_nl_pid = (sock_is_nl && snlen >= (uint32_t)sizeof(sn)) ? sn.nl_pid : 0U;
    if (my_nl_pid == 0U) {
        u_sockaddr_nl_t dst_nl;
        dst_nl.nl_family = (uint16_t)U_AF_NETLINK;
        dst_nl.nl_pad    = 0U;
        dst_nl.nl_pid    = 0U;
        dst_nl.nl_groups = 0U;
        if (raw_syscall(U_NR_connect, fd, (long)(uintptr_t)&dst_nl,
                        (long)sizeof(dst_nl), 0, 0, 0) == 0) {
            u_memset(&sn, 0, sizeof(sn));
            snlen = (uint32_t)sizeof(sn);
            if (raw_syscall(U_NR_getsockname, fd, (long)(uintptr_t)&sn,
                            (long)(uintptr_t)&snlen, 0, 0, 0) == 0 &&
                snlen >= (uint32_t)sizeof(sn) && sn.nl_family == (uint16_t)U_AF_NETLINK) {
                my_nl_pid = sn.nl_pid;
            }
        }
    }
    if (my_nl_pid == 0U) {
        my_nl_pid = (cached_pid != 0U) ? cached_pid : nlh.nlmsg_pid;
    }

    long tmp_fd = vnet_open_tmp_dgram();
    if (tmp_fd < 0) {
        return -1;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, tmp_fd, 0, 0, 0, 0, 0);
        return -1;
    }

    int32_t req_ifi_index = 0;
    if (hdr_len >= 24U && nlh.nlmsg_len >= 24U) {
        u_memcpy(&req_ifi_index, req_hdr + 20, sizeof(req_ifi_index));
    }
    int is_dump = ((nlh.nlmsg_flags & U_NLM_F_DUMP) != 0U ||
                   hdr_len < 24U || nlh.nlmsg_len < 24U ||
                   req_ifi_index == 0) ? 1 : 0;

    uint32_t stage_len = 0U;
    int newnet = ((g_state.virt_ns_mask & U_CLONE_NEWNET) != 0U) ? 1 : 0;
    if (is_dump) {
        int32_t max_idx = newnet ? 1 : 64;
        for (int32_t idx = 1; idx <= max_idx; idx++) {
            vnet_nl_append_link((int)tmp_fd, idx, nlh.nlmsg_seq, my_nl_pid, 1, sc, &stage_len);
        }
        uint8_t done_msg[20];
        u_memset(done_msg, 0, sizeof(done_msg));
        u_nlmsghdr_t dh;
        dh.nlmsg_len   = 20U;
        dh.nlmsg_type  = (uint16_t)U_NLMSG_DONE;
        dh.nlmsg_flags = (uint16_t)U_NLM_F_MULTI;
        dh.nlmsg_seq   = nlh.nlmsg_seq;
        dh.nlmsg_pid   = my_nl_pid;
        u_memcpy(done_msg, &dh, sizeof(dh));
        vnet_nl_stage_append(sc, &stage_len, done_msg, sizeof(done_msg));
    } else {
        int found = 0;
        if (req_ifi_index > 0 && (!newnet || req_ifi_index == 1)) {
            found = vnet_nl_append_link((int)tmp_fd, req_ifi_index, nlh.nlmsg_seq,
                                        my_nl_pid, 0, sc, &stage_len);
        }
        if (!found) {
            uint8_t err_msg[36];
            u_memset(err_msg, 0, sizeof(err_msg));
            u_nlmsghdr_t eh;
            eh.nlmsg_len   = 36U;
            eh.nlmsg_type  = (uint16_t)U_NLMSG_ERROR;
            eh.nlmsg_flags = 0U;
            eh.nlmsg_seq   = nlh.nlmsg_seq;
            eh.nlmsg_pid   = my_nl_pid;
            int32_t err_code = -U_ENODEV;
            u_memcpy(err_msg, &eh, sizeof(eh));
            u_memcpy(err_msg + 16, &err_code, sizeof(err_code));
            u_memcpy(err_msg + 20, &nlh, sizeof(nlh));
            vnet_nl_stage_append(sc, &stage_len, err_msg, sizeof(err_msg));
        }
    }

    raw_syscall(U_NR_close, tmp_fd, 0, 0, 0, 0, 0);

    uint64_t saved_mask;
    int need_wake = 0;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    int slot = vnet_nl_find_slot_locked(fd, ino, 1, 1);
    if (slot >= 0) {
        g_nl_socks[slot].nl_pid      = my_nl_pid;
        g_nl_socks[slot].pending_off = 0U;
        g_nl_socks[slot].pending_len = stage_len;
        uint32_t n1 = (stage_len <= 4096U) ? stage_len : 4096U;
        if (n1 > 0U) {
            u_memcpy(g_nl_socks[slot].buf, sc->path_a, n1);
        }
        if (stage_len > 4096U) {
            u_memcpy(g_nl_socks[slot].buf + 4096U, sc->path_b, stage_len - 4096U);
        }
        if (stage_len > 0U && g_nl_socks[slot].wake_queued == 0U) {
            need_wake = 1;
        }
        u_atomic_store_rel(&g_nl_active, 1);
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);

    ulexec_release_scratch(sc);

    if (need_wake && vnet_nl_enqueue_kernel_wake(fd, my_nl_pid)) {
        int drain_now = 1;
        u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
        if (slot >= 0 && g_nl_socks[slot].in_use && g_nl_socks[slot].fd == fd &&
            g_nl_socks[slot].ino == ino &&
            g_nl_socks[slot].pending_off < g_nl_socks[slot].pending_len) {
            g_nl_socks[slot].wake_queued = 1U;
            drain_now = 0;
        }
        u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
        if (drain_now) {
            vnet_nl_drain_kernel_wake(fd);
        }
    }
    return (long)total_len;
}

static long vnet_nl_try_emulate_send_buf(int fd, const uint8_t *buf, size_t len, int dest_is_nl) {
    if (!buf || len < sizeof(u_nlmsghdr_t)) {
        return -1;
    }
    size_t hdr_len = (len < 32U) ? len : 32U;
    return vnet_nl_emulate_getlink(fd, buf, hdr_len, len, dest_is_nl);
}

static __attribute__((noinline)) long vnet_nl_try_emulate_sendmsg(
    int               fd,
    const u_msghdr_t *mh,
    int               dest_is_nl
) {
    if (!mh || mh->msg_iov == NULL || mh->msg_iovlen == 0U) {
        return -1;
    }
    size_t iovlen = (size_t)mh->msg_iovlen;
    if (iovlen > 1024U) {
        return -1;
    }

    uint8_t req_hdr[32];
    size_t copied = 0U;
    size_t total_len = 0U;
    const u_iovec_t *iovs = (const u_iovec_t *)mh->msg_iov;
    for (size_t i = 0; i < iovlen; i++) {
        u_iovec_t iov;
        u_memcpy(&iov, iovs + i, sizeof(iov));
        if (iov.iov_len == 0U) {
            continue;
        }
        if (iov.iov_base == NULL) {
            return -1;
        }
        if (copied < sizeof(req_hdr)) {
            size_t take = sizeof(req_hdr) - copied;
            if (iov.iov_len < take) {
                take = iov.iov_len;
            }
            u_memcpy(req_hdr + copied, iov.iov_base, take);
            copied += take;
        }
        if (iov.iov_len > (size_t)0x7fffffffUL - total_len) {
            return -1;
        }
        total_len += iov.iov_len;
    }

    if (copied < sizeof(u_nlmsghdr_t)) {
        return -1;
    }
    return vnet_nl_emulate_getlink(fd, req_hdr, copied, total_len, dest_is_nl);
}

static uint32_t vnet_nl_next_chunk_len(const uint8_t *buf, uint32_t off,
                                       uint32_t end, size_t dst_cap) {
    uint32_t rem = (off < end) ? (end - off) : 0U;
    if (rem < (uint32_t)sizeof(u_nlmsghdr_t)) {
        return rem;
    }

    u_nlmsghdr_t h0;
    u_memcpy(&h0, buf + off, sizeof(h0));
    uint32_t m0_len = (h0.nlmsg_len + 3U) & ~3U;
    if (m0_len < (uint32_t)sizeof(u_nlmsghdr_t) || m0_len > rem) {
        m0_len = rem;
    }

    if (h0.nlmsg_type == (uint16_t)U_NLMSG_DONE ||
        h0.nlmsg_type == (uint16_t)U_NLMSG_ERROR ||
        (h0.nlmsg_flags & (uint16_t)U_NLM_F_MULTI) == 0U) {
        return m0_len;
    }
    if (dst_cap > 0U && dst_cap < (size_t)m0_len) {
        return m0_len;
    }

    uint32_t chunk_len = 0U;
    uint32_t cur = off;
    while (cur + (uint32_t)sizeof(u_nlmsghdr_t) <= end) {
        u_nlmsghdr_t mh_i;
        u_memcpy(&mh_i, buf + cur, sizeof(mh_i));
        if (mh_i.nlmsg_type == (uint16_t)U_NLMSG_DONE && chunk_len > 0U) {
            /* Match Linux netlink_dump(): deliver NLMSG_DONE in the next datagram. */
            break;
        }
        uint32_t mlen = (mh_i.nlmsg_len + 3U) & ~3U;
        if (mlen < (uint32_t)sizeof(u_nlmsghdr_t) || cur + mlen > end) {
            mlen = end - cur;
        }
        if (dst_cap > 0U && chunk_len > 0U && (size_t)chunk_len + (size_t)mlen > dst_cap) {
            break;
        }
        chunk_len += mlen;
        cur += mlen;
        if (mh_i.nlmsg_type == (uint16_t)U_NLMSG_DONE) {
            break;
        }
    }
    return (chunk_len > 0U) ? chunk_len : m0_len;
}

static __attribute__((noinline)) long vnet_nl_try_recvfrom(
    int  fd,
    long buf,
    long len,
    long flags,
    long addr,
    long addrlen_ptr,
    int *out_handled
) {
    *out_handled = 0;
    if (!g_nl_active || fd < 0) {
        return 0;
    }

    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);

    int slot = -1;
    for (int i = 0; i < VNET_MAX_NL_SOCKS; i++) {
        if (g_nl_socks[i].in_use && g_nl_socks[i].fd == fd &&
            g_nl_socks[i].pending_off < g_nl_socks[i].pending_len) {
            slot = i;
            break;
        }
    }
    if (slot < 0) {
        u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
        return 0;
    }

    uint64_t live_ino = vnet_fd_inode(fd);
    if (live_ino == 0ULL || (g_nl_socks[slot].ino != 0ULL && live_ino != g_nl_socks[slot].ino)) {
        g_nl_socks[slot].in_use      = 0;
        g_nl_socks[slot].pending_off = 0U;
        g_nl_socks[slot].pending_len = 0U;
        vnet_recompute_nl_active_locked();
        u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
        return 0;
    }

    uint32_t off = g_nl_socks[slot].pending_off;
    uint32_t end = g_nl_socks[slot].pending_len;
    if (end > VNET_NL_BUF_SIZE) {
        end = VNET_NL_BUF_SIZE;
    }
    size_t dst_cap = (size_t)len;
    uint32_t chunk_len = vnet_nl_next_chunk_len(g_nl_socks[slot].buf, off, end, dst_cap);
    size_t copy_len = ((size_t)chunk_len < dst_cap) ? (size_t)chunk_len : dst_cap;

    if (copy_len > 0U && buf == 0) {
        u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
        *out_handled = 1;
        return -U_EFAULT;
    }
    if (copy_len > 0U) {
        u_memcpy((void *)(uintptr_t)buf, g_nl_socks[slot].buf + off, copy_len);
    }

    int need_drain = 0;
    if ((flags & U_MSG_PEEK) == 0L) {
        g_nl_socks[slot].pending_off = off + chunk_len;
        if (g_nl_socks[slot].pending_off >= end) {
            g_nl_socks[slot].pending_off = 0U;
            g_nl_socks[slot].pending_len = 0U;
            if (g_nl_socks[slot].wake_queued != 0U) {
                need_drain = 1;
                vnet_nl_clear_wake_by_ino_locked(live_ino);
            }
        }
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);

    if (need_drain) {
        vnet_nl_drain_kernel_wake(fd);
    }

    if (addr != 0 && addrlen_ptr != 0) {
        uint32_t cap = 0U;
        u_memcpy(&cap, (const void *)(uintptr_t)addrlen_ptr, sizeof(cap));
        u_sockaddr_nl_t src;
        src.nl_family = (uint16_t)U_AF_NETLINK;
        src.nl_pad    = 0U;
        src.nl_pid    = 0U;
        src.nl_groups = 0U;
        uint32_t cn = (cap < (uint32_t)sizeof(src)) ? cap : (uint32_t)sizeof(src);
        if (cn > 0U) {
            u_memcpy((void *)(uintptr_t)addr, &src, cn);
        }
        uint32_t nl_alen = (uint32_t)sizeof(src);
        u_memcpy((void *)(uintptr_t)addrlen_ptr, &nl_alen, sizeof(nl_alen));
    }

    *out_handled = 1;
    return ((flags & U_MSG_TRUNC) != 0L) ? (long)chunk_len : (long)copy_len;
}

static __attribute__((noinline)) long vnet_nl_try_recvmsg(
    int  fd,
    long msg_ptr,
    long flags,
    int *out_handled
) {
    *out_handled = 0;
    if (!g_nl_active || fd < 0 || msg_ptr == 0) {
        return 0;
    }

    u_msghdr_t mh;
    u_memcpy(&mh, (const void *)(uintptr_t)msg_ptr, sizeof(mh));

    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);

    int slot = -1;
    for (int i = 0; i < VNET_MAX_NL_SOCKS; i++) {
        if (g_nl_socks[i].in_use && g_nl_socks[i].fd == fd &&
            g_nl_socks[i].pending_off < g_nl_socks[i].pending_len) {
            slot = i;
            break;
        }
    }
    if (slot < 0) {
        u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
        return 0;
    }

    uint64_t live_ino = vnet_fd_inode(fd);
    if (live_ino == 0ULL || (g_nl_socks[slot].ino != 0ULL && live_ino != g_nl_socks[slot].ino)) {
        g_nl_socks[slot].in_use      = 0;
        g_nl_socks[slot].pending_off = 0U;
        g_nl_socks[slot].pending_len = 0U;
        vnet_recompute_nl_active_locked();
        u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
        return 0;
    }

    size_t iovlen = (size_t)mh.msg_iovlen;
    if (iovlen > 1024U) {
        u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
        *out_handled = 1;
        return -U_EINVAL;
    }

    size_t dst_cap = 0U;
    if (iovlen > 0U) {
        if (mh.msg_iov == NULL) {
            u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
            *out_handled = 1;
            return -U_EFAULT;
        }
        const u_iovec_t *iovs = (const u_iovec_t *)mh.msg_iov;
        for (size_t i = 0; i < iovlen; i++) {
            u_iovec_t iov;
            u_memcpy(&iov, iovs + i, sizeof(iov));
            if (iov.iov_len > 0U && iov.iov_base == NULL) {
                u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
                *out_handled = 1;
                return -U_EFAULT;
            }
            if (iov.iov_len > ((size_t)-1) - dst_cap) {
                dst_cap = (size_t)-1;
            } else {
                dst_cap += iov.iov_len;
            }
        }
    }

    uint32_t off = g_nl_socks[slot].pending_off;
    uint32_t end = g_nl_socks[slot].pending_len;
    if (end > VNET_NL_BUF_SIZE) {
        end = VNET_NL_BUF_SIZE;
    }
    uint32_t chunk_len = vnet_nl_next_chunk_len(g_nl_socks[slot].buf, off, end, dst_cap);
    size_t copy_len = ((size_t)chunk_len < dst_cap) ? (size_t)chunk_len : dst_cap;
    int truncated = (copy_len < (size_t)chunk_len) ? 1 : 0;

    if (copy_len > 0U && iovlen > 0U) {
        size_t rem_copy = copy_len;
        size_t src_pos = 0U;
        const u_iovec_t *iovs = (const u_iovec_t *)mh.msg_iov;
        for (size_t i = 0; i < iovlen && rem_copy > 0U; i++) {
            u_iovec_t iov;
            u_memcpy(&iov, iovs + i, sizeof(iov));
            if (iov.iov_len == 0U) {
                continue;
            }
            size_t n = (iov.iov_len < rem_copy) ? iov.iov_len : rem_copy;
            u_memcpy(iov.iov_base, g_nl_socks[slot].buf + off + src_pos, n);
            src_pos += n;
            rem_copy -= n;
        }
    }

    int need_drain = 0;
    if ((flags & U_MSG_PEEK) == 0L) {
        g_nl_socks[slot].pending_off = off + chunk_len;
        if (g_nl_socks[slot].pending_off >= end) {
            g_nl_socks[slot].pending_off = 0U;
            g_nl_socks[slot].pending_len = 0U;
            if (g_nl_socks[slot].wake_queued != 0U) {
                need_drain = 1;
                vnet_nl_clear_wake_by_ino_locked(live_ino);
            }
        }
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);

    if (need_drain) {
        vnet_nl_drain_kernel_wake(fd);
    }

    if (mh.msg_name != NULL) {
        u_sockaddr_nl_t src;
        src.nl_family = (uint16_t)U_AF_NETLINK;
        src.nl_pad    = 0U;
        src.nl_pid    = 0U;
        src.nl_groups = 0U;
        uint32_t cn = (mh.msg_namelen < (uint32_t)sizeof(src))
                      ? mh.msg_namelen : (uint32_t)sizeof(src);
        if (cn > 0U) {
            u_memcpy(mh.msg_name, &src, cn);
        }
        mh.msg_namelen = (uint32_t)sizeof(src);
    }
    mh.msg_controllen = 0U;
    mh.msg_flags = truncated ? (int)U_MSG_TRUNC : 0;
    u_memcpy((void *)(uintptr_t)msg_ptr, &mh, sizeof(mh));

    *out_handled = 1;
    return ((flags & U_MSG_TRUNC) != 0L) ? (long)chunk_len : (long)copy_len;
}

/* Return 1 if fd is an AF_INET6 socket with IPV6_V6ONLY == 0 (dual-stack), else 0. */
static int vnet_is_v6_dualstack(int fd) {
    int v6only = 0;
    uint32_t optlen = sizeof(v6only);
    long gr = raw_syscall(U_NR_getsockopt, fd, U_IPPROTO_IPV6, U_IPV6_V6ONLY,
                          (long)(uintptr_t)&v6only, (long)(uintptr_t)&optlen, 0);
    return (gr == 0 && v6only == 0) ? 1 : 0;
}

static int vnet_virt_target_is_bound(int caller_fd, uint16_t mapped_port);

static int vnet_get_sock_type(int fd) {
    int stype = 0;
    uint32_t slen = sizeof(stype);
    if (raw_syscall(U_NR_getsockopt, fd, U_SOL_SOCKET, U_SO_TYPE,
                    (long)(uintptr_t)&stype, (long)(uintptr_t)&slen, 0) != 0) {
        return 0;
    }
    return stype;
}

long vnet_bind(int fd, long addr, long addrlen) {
    if (addr == 0 || addrlen < 2L) {
        return raw_syscall(U_NR_bind, fd, addr, addrlen, 0, 0, 0);
    }

    uint16_t fam;
    u_memcpy(&fam, (const void *)(uintptr_t)addr, 2U);

    /* Wave 2 #8 CLONE_NEWNET virtual isolation: reject binding non-loopback/non-zero IPs. */
    if ((g_state.virt_ns_mask & U_CLONE_NEWNET) != 0U &&
        (fam == U_AF_INET || fam == U_AF_INET6)) {
        if (fam == U_AF_INET && addrlen >= 8L) {
            uint32_t ip_be = 0U;
            u_memcpy(&ip_be, (const uint8_t *)(uintptr_t)addr + 4U, 4U);
            if (ip_be != 0U && (ip_be & 0xffU) != 127U) {
                return -U_EADDRNOTAVAIL;
            }
        } else if (fam == U_AF_INET6 && addrlen >= 24L) {
            const uint8_t *a6 = (const uint8_t *)(uintptr_t)addr + 8U;
            int all_zero = 1;
            for (int i = 0; i < 16; i++) {
                if (a6[i] != 0U) { all_zero = 0; break; }
            }
            if (!all_zero && !vnet_is_in6_loopback(a6)) {
                return -U_EADDRNOTAVAIL;
            }
        }
    }

    if (fam == U_AF_NETLINK && addrlen >= (long)sizeof(u_sockaddr_nl_t)) {
        long ret = raw_syscall(U_NR_bind, fd, addr, addrlen, 0, 0, 0);
        if (ret == -U_EACCES || ret == -U_EPERM) {
            u_sockaddr_nl_t req_nl;
            u_memcpy(&req_nl, (const void *)(uintptr_t)addr, sizeof(req_nl));
            if (req_nl.nl_groups == 0U) {
                u_sockaddr_nl_t dst_nl;
                dst_nl.nl_family = (uint16_t)U_AF_NETLINK;
                dst_nl.nl_pad    = 0U;
                dst_nl.nl_pid    = 0U;
                dst_nl.nl_groups = 0U;
                if (raw_syscall(U_NR_connect, fd, (long)(uintptr_t)&dst_nl,
                                (long)sizeof(dst_nl), 0, 0, 0) == 0) {
                    u_sockaddr_nl_t sn;
                    u_memset(&sn, 0, sizeof(sn));
                    uint32_t snlen = (uint32_t)sizeof(sn);
                    uint32_t nl_pid = req_nl.nl_pid;
                    if (raw_syscall(U_NR_getsockname, fd, (long)(uintptr_t)&sn,
                                    (long)(uintptr_t)&snlen, 0, 0, 0) == 0 &&
                        snlen >= (uint32_t)sizeof(sn) &&
                        sn.nl_family == (uint16_t)U_AF_NETLINK) {
                        nl_pid = sn.nl_pid;
                    }
                    vnet_nl_upsert(fd, vnet_fd_inode(fd), nl_pid, 0);
                    return 0;
                }
            }
        }
        return ret;
    }

    if (fam == U_AF_UNIX && (g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) && addrlen > 2L) {
        const uint8_t *raw_un = (const uint8_t *)(uintptr_t)addr;
        int is_abstract = (raw_un[2] == 0U) ? 1 : 0;
        ulexec_scratch_t *sc = ulexec_acquire_scratch();
        if (!sc) {
            return -U_ENOMEM;
        }
        long new_len = 0;
        int use_shadow = 0;
        int pr = vnet_prepare_unix_addr(addr, addrlen, sc, 1, &new_len, &use_shadow);
        long ret;
        if (pr < 0) {
            ret = pr;
        } else if (pr > 0) {
            ret = raw_syscall(U_NR_bind, fd, addr, addrlen, 0, 0, 0);
        } else {
            ret = raw_syscall(U_NR_bind, fd, (long)(uintptr_t)sc->misc,
                              new_len, 0, 0, 0);
            if (ret == 0 && use_shadow) {
                long sr = raw_syscall(U_NR_symlinkat, (long)(uintptr_t)sc->path_b,
                                      U_AT_FDCWD, (long)(uintptr_t)sc->path_a, 0, 0, 0);
                if (sr < 0) {
                    /* Clean up shadow socket so zero orphans are left on symlink failure. */
                    raw_syscall(U_NR_unlinkat, U_AT_FDCWD,
                                (long)(uintptr_t)sc->path_b, 0, 0, 0, 0);
                    ret = sr;
                } else {
                    vnet_write_vp_sidecar(sc->path_b, sc->path_c);
                    vnet_cache_unix_vpath(fd, sc->path_b, sc->path_c);
                    vfs_cache_invalidate_paths(0, 0);
                }
            }
            if (ret == 0 && !is_abstract) {
                /* bind() created the socket inode: record its virtual owner. */
                sigsys_vown_note_created_path(use_shadow ? sc->path_b : sc->path_a, 0);
            }
            if (ret == 0 && !is_abstract && sc->path_c[0] != '\0' &&
                vfs_overlay_active() && vfs_is_overlay_vpath(sc->path_c)) {
                vfs_overlay_clear_whiteout(sc->path_c);
            }
        }
        ulexec_release_scratch(sc);
        return ret;
    }

    if ((g_state.cfg.flags & ULEXEC_FLAG_NET_REMAP) && addrlen >= 4L) {
        uint16_t off = vnet_safe_port_offset();

        if (fam == U_AF_INET && (uint32_t)addrlen >= sizeof(u_sockaddr_in_t)) {
            u_sockaddr_in_t sin;
            u_memcpy(&sin, (const void *)(uintptr_t)addr, sizeof(sin));
            uint16_t orig_port = vnet_bswap16(sin.sin_port);
            uint16_t mapped_port = orig_port;
            int was_ephemeral = (orig_port == 0U) ? 1 : 0;
            int port_remapped = 0;
            int is_explicit_loopback =
                (sin.sin_addr == U_LOOPBACK_IP_BE ||
                 (g_state.cfg.virt_ip_be != 0U && sin.sin_addr == g_state.cfg.virt_ip_be))
                ? 1 : 0;

            /* Always isolate explicit 127.0.0.1 binds (including port == 0!) to virt_ip_be.
             * Isolate INADDR_ANY (0.0.0.0) when port > 0; leave 0.0.0.0:0 untouched for
             * outbound client sockets. */
            if (g_state.cfg.virt_ip_be != 0U &&
                (sin.sin_addr == U_LOOPBACK_IP_BE || (sin.sin_addr == 0U && orig_port > 0U))) {
                sin.sin_addr = g_state.cfg.virt_ip_be;
            }
            mapped_port = vnet_map_port(orig_port, off, &port_remapped);
            if (port_remapped) {
                sin.sin_port = vnet_bswap16(mapped_port);
            }
            long ret = raw_syscall(U_NR_bind, fd, (long)(uintptr_t)&sin,
                                   (long)sizeof(sin), 0, 0, 0);
            if (ret == 0) {
                if (mapped_port == 0U) {
                    u_sockaddr_in_t actual;
                    uint32_t alen = sizeof(actual);
                    if (raw_syscall(U_NR_getsockname, fd, (long)(uintptr_t)&actual,
                                    (long)(uintptr_t)&alen, 0, 0, 0) == 0 &&
                        alen >= sizeof(actual)) {
                        mapped_port = vnet_bswap16(actual.sin_port);
                        orig_port   = mapped_port;
                    }
                }
                vnet_record_bind(fd, U_AF_INET, sin.sin_addr, NULL,
                                 orig_port, mapped_port, port_remapped);
                /* Skip ephemeral wildcard 0.0.0.0:0 binds so outbound client
                 * sockets never evict server slots; ephemeral TCP servers are recorded in
                 * vnet_on_listen(). DO record ephemeral SOCK_DGRAM explicit loopback binds
                 * (127.0.0.1:0 / virt_ip_be:0) since UDP sockets never call listen()! */
                if (!was_ephemeral || is_explicit_loopback) {
                    int stype = vnet_get_sock_type(fd);
                    if (!was_ephemeral || stype == U_SOCK_DGRAM) {
                        vnet_record_pub_listener(fd, U_AF_INET, (uint16_t)stype, sin.sin_addr,
                                                 NULL, 0, orig_port, mapped_port,
                                                 port_remapped, vnet_fd_inode(fd),
                                                 VNET_V6_ORIG_NONE, 0U);
                    }
                }
            }
            return ret;
        }

        if (fam == U_AF_INET6 && (uint32_t)addrlen >= 28U) {
            uint8_t sin6[28];
            u_memcpy(sin6, (const void *)(uintptr_t)addr, 28U);
            uint16_t port_be;
            u_memcpy(&port_be, sin6 + 2, 2U);
            uint16_t orig_port = vnet_bswap16(port_be);
            uint16_t mapped_port = orig_port;
            int was_ephemeral = (orig_port == 0U) ? 1 : 0;
            int port_remapped = 0;

            mapped_port = vnet_map_port(orig_port, off, &port_remapped);
            if (port_remapped) {
                port_be = vnet_bswap16(mapped_port);
                u_memcpy(sin6 + 2, &port_be, 2U);
            }

            uint32_t v4_be = 0;
            int is_explicit_loopback = 0;
            int orig_is_any6 = vnet_is_in6_any(sin6 + 8);
            int orig_is_lo6  = vnet_is_in6_loopback(sin6 + 8);
            if (vnet_is_v4mapped_v6(sin6 + 8, &v4_be)) {
                if (v4_be == U_LOOPBACK_IP_BE ||
                    (g_state.cfg.virt_ip_be != 0U && v4_be == g_state.cfg.virt_ip_be)) {
                    is_explicit_loopback = 1;
                }
            } else if (orig_is_lo6) {
                is_explicit_loopback = 1;
            }

            uint8_t  v6_orig_kind = VNET_V6_ORIG_NONE;
            uint8_t  v6_flags     = 0U;
            uint32_t shadow_ip_be = vnet_v6_shadow_ip_be();
            long     ret          = 0;
            int      bound_done   = 0;

            if (g_state.cfg.virt_ip_be != 0U) {
                if (vnet_is_v4mapped_v6(sin6 + 8, &v4_be)) {
                    if (v4_be == U_LOOPBACK_IP_BE || (v4_be == 0U && orig_port > 0U)) {
                        vnet_make_v4mapped_v6(sin6 + 8, g_state.cfg.virt_ip_be);
                    }
                } else if (orig_is_lo6) {
                    /* Always map explicit [::1] binds (regardless of IPV6_V6ONLY)
                     * to shadow_ip_be (::ffff:127.11.a.b) so RFC 6724 dual-bind
                     * ([::1]:p + 127.0.0.1:p) succeeds cleanly without EADDRINUSE and
                     * IPv4 127.0.0.1 never mis-routes to a [::1] listener! */
                    v6_orig_kind = VNET_V6_ORIG_LOOPBACK;
                    int dualstack = vnet_is_v6_dualstack(fd);
                    uint32_t target_v4 = (shadow_ip_be != 0U) ? shadow_ip_be : g_state.cfg.virt_ip_be;
                    if (!dualstack) {
                        int zero = 0;
                        raw_syscall(U_NR_setsockopt, fd, U_IPPROTO_IPV6, U_IPV6_V6ONLY,
                                    (long)(uintptr_t)&zero, (long)sizeof(zero), 0);
                    }
                    vnet_make_v4mapped_v6(sin6 + 8, target_v4);
                    ret = raw_syscall(U_NR_bind, fd, (long)(uintptr_t)sin6, 28, 0, 0, 0);
                    if (ret < 0) {
                        if (!dualstack) {
                            int one = 1;
                            raw_syscall(U_NR_setsockopt, fd, U_IPPROTO_IPV6, U_IPV6_V6ONLY,
                                        (long)(uintptr_t)&one, (long)sizeof(one), 0);
                        }
                        return ret;
                    }
                    if (!dualstack) {
                        v6_flags |= VNET_V6F_V6ONLY_OVR;
                    }
                    bound_done = 1;
                } else if (orig_is_any6 && orig_port > 0U) {
                    v6_orig_kind = VNET_V6_ORIG_ANY;
                    int dualstack = vnet_is_v6_dualstack(fd);
                    if (!dualstack && shadow_ip_be != 0U) {
                        /* Case B: Guest set IPV6_V6ONLY=1 (e.g. Nginx
                         * listen 80; listen [::]:80 ipv6only=on;). Clear kernel
                         * IPV6_V6ONLY=0 so Linux binds ::ffff:<shadow_ip_be>
                         * (127.11.a.b), isolated from BOTH other containers AND
                         * this container's IPv4 127.10.a.b socket! */
                        int zero = 0;
                        raw_syscall(U_NR_setsockopt, fd, U_IPPROTO_IPV6, U_IPV6_V6ONLY,
                                    (long)(uintptr_t)&zero, (long)sizeof(zero), 0);
                        vnet_make_v4mapped_v6(sin6 + 8, shadow_ip_be);
                        ret = raw_syscall(U_NR_bind, fd, (long)(uintptr_t)sin6, 28, 0, 0, 0);
                        if (ret < 0) {
                            int one = 1;
                            raw_syscall(U_NR_setsockopt, fd, U_IPPROTO_IPV6, U_IPV6_V6ONLY,
                                        (long)(uintptr_t)&one, (long)sizeof(one), 0);
                            return ret;
                        }
                        v6_flags |= VNET_V6F_V6ONLY_OVR;
                        bound_done = 1;
                    } else {
                        /* Dual-stack wildcard [::]:port (V6ONLY=0) binds
                         * ::ffff:<virt_ip_be> (127.10.a.b) and honestly returns
                         * -EADDRINUSE if 0.0.0.0:port is already bound! */
                        vnet_make_v4mapped_v6(sin6 + 8, g_state.cfg.virt_ip_be);
                        ret = raw_syscall(U_NR_bind, fd, (long)(uintptr_t)sin6, 28, 0, 0, 0);
                        bound_done = 1;
                    }
                } else if (orig_is_any6 && orig_port == 0U && !vnet_is_v6_dualstack(fd)) {
                    /* Isolate ephemeral bind([::]:0, IPV6_V6ONLY=1) onto
                     * ::ffff:<shadow_ip_be>:0 (127.11.a.b) so both ephemeral servers and
                     * clients stay isolated per-container and IPv6-only (rejecting 127.0.0.1),
                     * while preserving virtual IPV6_V6ONLY=1 via VNET_V6F_V6ONLY_OVR! */
                    v6_orig_kind = VNET_V6_ORIG_ANY;
                    int zero = 0;
                    raw_syscall(U_NR_setsockopt, fd, U_IPPROTO_IPV6, U_IPV6_V6ONLY,
                                (long)(uintptr_t)&zero, (long)sizeof(zero), 0);
                    if (shadow_ip_be != 0U) {
                        vnet_make_v4mapped_v6(sin6 + 8, shadow_ip_be);
                    }
                    ret = raw_syscall(U_NR_bind, fd, (long)(uintptr_t)sin6, 28, 0, 0, 0);
                    if (ret < 0) {
                        int one = 1;
                        raw_syscall(U_NR_setsockopt, fd, U_IPPROTO_IPV6, U_IPV6_V6ONLY,
                                    (long)(uintptr_t)&one, (long)sizeof(one), 0);
                        return ret;
                    }
                    v6_flags |= VNET_V6F_V6ONLY_OVR;
                    bound_done = 1;
                }
            }

            if (!bound_done) {
                ret = raw_syscall(U_NR_bind, fd, (long)(uintptr_t)sin6, 28, 0, 0, 0);
            }
            if (ret == 0) {
                if (mapped_port == 0U) {
                    uint8_t actual6[28];
                    uint32_t alen = 28U;
                    if (raw_syscall(U_NR_getsockname, fd, (long)(uintptr_t)actual6,
                                    (long)(uintptr_t)&alen, 0, 0, 0) == 0 &&
                        alen >= 28U) {
                        uint16_t ap_be = 0;
                        u_memcpy(&ap_be, actual6 + 2, 2U);
                        mapped_port = vnet_bswap16(ap_be);
                        orig_port   = mapped_port;
                    }
                }
                uint32_t bound_v4 = 0U;
                int bound_v6only = 0;
                if (vnet_is_v4mapped_v6(sin6 + 8, &bound_v4)) {
                    bound_v6only = (shadow_ip_be != 0U && bound_v4 == shadow_ip_be) ? 1 : 0;
                } else if (vnet_is_in6_loopback(sin6 + 8)) {
                    bound_v6only = 1;
                } else if (vnet_is_in6_any(sin6 + 8)) {
                    bound_v6only = ((v6_flags & VNET_V6F_V6ONLY_OVR) || !vnet_is_v6_dualstack(fd))
                                   ? 1 : 0;
                }
                vnet_record_bind_ex(fd, U_AF_INET6, bound_v4, sin6 + 8,
                                    orig_port, mapped_port, port_remapped,
                                    v6_orig_kind, v6_flags);
                if (!was_ephemeral || is_explicit_loopback) {
                    int stype = vnet_get_sock_type(fd);
                    if (!was_ephemeral || stype == U_SOCK_DGRAM) {
                        vnet_record_pub_listener(fd, U_AF_INET6, (uint16_t)stype, bound_v4,
                                                 sin6 + 8, bound_v6only, orig_port, mapped_port,
                                                 port_remapped, vnet_fd_inode(fd),
                                                 v6_orig_kind, v6_flags);
                    }
                }
            }
            return ret;
        }
    }

    return raw_syscall(U_NR_bind, fd, addr, addrlen, 0, 0, 0);
}

/*
 * Hook called from sigsys.c after listen(fd, backlog) == 0 when
 * NET_REMAP is active. Records ephemeral-bound (port 0) and auto-bound listening
 * sockets into .vnet_listeners.bin with their actual bound port & socket inode.
 */
void vnet_on_listen(int fd) {
    if (fd < 0 || !(g_state.cfg.flags & ULEXEC_FLAG_NET_REMAP)) {
        return;
    }
    uint8_t abuf[32];
    uint32_t alen = sizeof(abuf);
    if (raw_syscall(U_NR_getsockname, fd, (long)(uintptr_t)abuf,
                    (long)(uintptr_t)&alen, 0, 0, 0) != 0 || alen < 2U) {
        return;
    }
    uint16_t fam = 0U;
    u_memcpy(&fam, abuf, 2U);
    if (fam != U_AF_INET && fam != U_AF_INET6) {
        return;
    }

    uint64_t ino = vnet_fd_inode(fd);
    int stype = vnet_get_sock_type(fd);
    if (stype == 0) {
        stype = (int)U_SOCK_STREAM;
    }

    if (fam == U_AF_INET && alen >= sizeof(u_sockaddr_in_t)) {
        u_sockaddr_in_t sin;
        u_memcpy(&sin, abuf, sizeof(sin));
        uint16_t mapped_port = vnet_bswap16(sin.sin_port);
        if (mapped_port == 0U) {
            return;
        }
        uint16_t orig_port = mapped_port;
        int remapped = 0;
        if (vnet_lookup_bind(fd, ino, mapped_port, &orig_port) == 1) {
            remapped = 1;
        }
        vnet_record_pub_listener(fd, U_AF_INET, (uint16_t)stype, sin.sin_addr,
                                 NULL, 0, orig_port, mapped_port, remapped, ino,
                                 VNET_V6_ORIG_NONE, 0U);
        return;
    }

    if (fam == U_AF_INET6 && alen >= 28U) {
        uint16_t port_be = 0U;
        u_memcpy(&port_be, abuf + 2, 2U);
        uint16_t mapped_port = vnet_bswap16(port_be);
        if (mapped_port == 0U) {
            return;
        }
        uint16_t orig_port = mapped_port;
        int remapped = 0;
        if (vnet_lookup_bind(fd, ino, mapped_port, &orig_port) == 1) {
            remapped = 1;
        }
        uint8_t v6_orig_kind = VNET_V6_ORIG_NONE;
        uint8_t v6_flags     = 0U;
        vnet_get_fd_v6_info(fd, ino, &v6_orig_kind, &v6_flags);
        uint32_t bound_v4 = 0U;
        uint32_t shadow_ip = vnet_v6_shadow_ip_be();
        int bound_v6only = 0;
        if (vnet_is_v4mapped_v6(abuf + 8, &bound_v4)) {
            bound_v6only = (shadow_ip != 0U && bound_v4 == shadow_ip) ? 1 : 0;
        } else if (vnet_is_in6_loopback(abuf + 8)) {
            bound_v6only = 1;
        } else if (vnet_is_in6_any(abuf + 8)) {
            bound_v6only = ((v6_flags & VNET_V6F_V6ONLY_OVR) || !vnet_is_v6_dualstack(fd)) ? 1 : 0;
        }
        vnet_record_pub_listener(fd, U_AF_INET6, (uint16_t)stype, bound_v4,
                                 abuf + 8, bound_v6only, orig_port, mapped_port,
                                 remapped, ino, v6_orig_kind, v6_flags);
    }
}

/*
 * 100% passive, zero-race container listener lookup.
 *
 * Scans <shm_dir>/.vnet_listeners.bin (falling back to g_local_pub_listeners[]
 * when shm_dir is empty) — NEVER calls bind(pfd) from connect()/sendto()/sendmsg()!
 * Eliminates EADDRINUSE concurrency races, TIME_WAIT false positives, and
 * interference with concurrent server bind() calls.
 *
 * Returns bitmask:
 *   VNET_BOUND_V4     : live container listener reachable on virt_ip_be:mapped_port
 *   VNET_BOUND_V6ONLY : live container listener reachable natively on [::1]:mapped_port
 */
static int vnet_scan_pub_slots(vnet_shm_listener_t *slots, int32_t my_pid,
                               uint16_t sock_type, uint16_t mapped_port) {
    int mask = 0;
    for (int i = 0; i < VNET_SHM_MAX_SLOTS; i++) {
        if (!slots[i].in_use || slots[i].mapped_port != mapped_port) {
            continue;
        }
        if (slots[i].sock_type != 0U && slots[i].sock_type != sock_type) {
            continue;
        }
        if (!vnet_shm_slot_is_alive(&slots[i], my_pid)) {
            slots[i].in_use = 0U;
            continue;
        }
        if (slots[i].family == U_AF_INET) {
            if (slots[i].ip4_be == g_state.cfg.virt_ip_be || slots[i].ip4_be == 0U) {
                mask |= VNET_BOUND_V4;
            }
        } else if (slots[i].family == U_AF_INET6) {
            uint32_t lv4 = 0U;
            uint32_t shadow_ip = vnet_v6_shadow_ip_be();
            if (vnet_is_v4mapped_v6(slots[i].ip6, &lv4)) {
                if (shadow_ip != 0U && lv4 == shadow_ip) {
                    mask |= VNET_BOUND_V6_SHADOW;
                } else if (lv4 == g_state.cfg.virt_ip_be || lv4 == 0U) {
                    mask |= VNET_BOUND_V4 | VNET_BOUND_V6_PRIMARY;
                }
            } else if (vnet_is_in6_any(slots[i].ip6)) {
                mask |= VNET_BOUND_V6ONLY;
                if (!slots[i].is_v6only) {
                    mask |= VNET_BOUND_V4;
                }
            } else if (vnet_is_in6_loopback(slots[i].ip6)) {
                mask |= VNET_BOUND_V6ONLY;
            }
        }
    }
    return mask;
}

static int vnet_virt_target_is_bound(int caller_fd, uint16_t mapped_port) {
    if (mapped_port == 0U) {
        return 0;
    }
    int stype = vnet_get_sock_type(caller_fd);
    if (stype != (int)U_SOCK_STREAM && stype != (int)U_SOCK_DGRAM) {
        return VNET_BOUND_V4 | VNET_BOUND_V6ONLY;
    }

    int32_t my_pid = (int32_t)u_host_pid();
    int mask = 0;

    if (g_state.cfg.shm_dir[0] != '\0') {
        vnet_shm_table_t *tbl = vnet_ensure_shm_table(0);
        if (tbl != NULL) {
            uint64_t saved_mask;
            u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
            mask |= vnet_scan_pub_slots(tbl->slots, my_pid, (uint16_t)stype, mapped_port);
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        }
    }

    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    mask |= vnet_scan_pub_slots(g_local_pub_listeners, my_pid, (uint16_t)stype, mapped_port);
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);

    return mask;
}

/*
 * Check if an original guest destination is a container loopback target that
 * was rewritten to virt_ip_be:mapped_port; if virt_ip_be:mapped_port has NO
 * live container listener, route either to container IPV6_V6ONLY [::1]:mapped_port
 * or back to host loopback with the ORIGINAL un-offset port.
 */
static void vnet_resolve_loopback_target(
    int         fd,
    const void *orig_addr,
    uint32_t    orig_len,
    uint8_t    *dst_buf,
    uint32_t   *dst_len
) {
    if (g_state.cfg.virt_ip_be == 0U || g_state.cfg.virt_ip_be == U_LOOPBACK_IP_BE) {
        return;
    }
    if (orig_len < 4U) {
        return;
    }

    uint16_t fam;
    u_memcpy(&fam, orig_addr, 2U);

    if (fam == U_AF_INET && orig_len >= sizeof(u_sockaddr_in_t)) {
        u_sockaddr_in_t orig, mapped;
        u_memcpy(&orig, orig_addr, sizeof(orig));
        u_memcpy(&mapped, dst_buf, sizeof(mapped));
        if (orig.sin_addr == U_LOOPBACK_IP_BE &&
            mapped.sin_addr == g_state.cfg.virt_ip_be) {
            uint16_t mapped_port = vnet_bswap16(mapped.sin_port);
            if (!(vnet_virt_target_is_bound(fd, mapped_port) & VNET_BOUND_V4)) {
                /* No container listener -> route directly to host 127.0.0.1:orig_port! */
                u_memcpy(dst_buf, &orig, sizeof(orig));
                *dst_len = (uint32_t)sizeof(orig);
            }
        }
        return;
    }

    if (fam == U_AF_INET6 && orig_len >= 28U && *dst_len >= 28U) {
        uint8_t orig6[28];
        u_memcpy(orig6, orig_addr, 28U);
        uint32_t orig_v4 = 0;
        int orig_is_lo6 = vnet_is_in6_loopback(orig6 + 8);
        int orig_is_v4lo = (vnet_is_v4mapped_v6(orig6 + 8, &orig_v4) &&
                            orig_v4 == U_LOOPBACK_IP_BE);
        if (!orig_is_lo6 && !orig_is_v4lo) {
            return;
        }
        uint32_t mapped_v4 = 0;
        uint16_t mapped_port_be = 0;
        u_memcpy(&mapped_port_be, dst_buf + 2, 2U);
        uint16_t mapped_port = vnet_bswap16(mapped_port_be);
        uint32_t shadow_ip = vnet_v6_shadow_ip_be();

        if (orig_is_lo6) {
            int bound = vnet_virt_target_is_bound(fd, mapped_port);
            if (shadow_ip != 0U && (bound & VNET_BOUND_V6_SHADOW)) {
                /* Prefer dedicated container IPv6-shadow listener (::ffff:127.11.a.b). */
                if (!vnet_is_v6_dualstack(fd)) {
                    int zero = 0;
                    if (raw_syscall(U_NR_setsockopt, fd, U_IPPROTO_IPV6, U_IPV6_V6ONLY,
                                    (long)(uintptr_t)&zero, (long)sizeof(zero), 0) == 0) {
                        vnet_set_fd_v6_flag(fd, VNET_V6F_V6ONLY_OVR);
                    }
                }
                u_memcpy(dst_buf, orig6, 28U);
                u_memcpy(dst_buf + 2, &mapped_port_be, 2U);
                vnet_make_v4mapped_v6(dst_buf + 8, shadow_ip);
                *dst_len = 28U;
                return;
            }
            if (bound & VNET_BOUND_V6_PRIMARY) {
                /* Container dual-stack / primary IPv4-mapped listener (::ffff:127.10.a.b). */
                if (!vnet_is_v6_dualstack(fd)) {
                    int zero = 0;
                    if (raw_syscall(U_NR_setsockopt, fd, U_IPPROTO_IPV6, U_IPV6_V6ONLY,
                                    (long)(uintptr_t)&zero, (long)sizeof(zero), 0) == 0) {
                        vnet_set_fd_v6_flag(fd, VNET_V6F_V6ONLY_OVR);
                    }
                }
                u_memcpy(dst_buf, orig6, 28U);
                u_memcpy(dst_buf + 2, &mapped_port_be, 2U);
                vnet_make_v4mapped_v6(dst_buf + 8, g_state.cfg.virt_ip_be);
                *dst_len = 28U;
                return;
            }
            if (bound & VNET_BOUND_V6ONLY) {
                /* Native container IPV6_V6ONLY listener on [::1]:mapped_port. */
                u_memcpy(dst_buf, orig6, 28U);
                u_memcpy(dst_buf + 2, &mapped_port_be, 2U);
                *dst_len = 28U;
                return;
            }
            if ((bound & VNET_BOUND_V4) && shadow_ip != 0U) {
                /* Only an IPv4-only listener exists on this port (no V6_PRIMARY /
                 * V6_SHADOW): route [::1] to shadow_ip_be so it fails -ECONNREFUSED! */
                if (!vnet_is_v6_dualstack(fd)) {
                    int zero = 0;
                    if (raw_syscall(U_NR_setsockopt, fd, U_IPPROTO_IPV6, U_IPV6_V6ONLY,
                                    (long)(uintptr_t)&zero, (long)sizeof(zero), 0) == 0) {
                        vnet_set_fd_v6_flag(fd, VNET_V6F_V6ONLY_OVR);
                    }
                }
                u_memcpy(dst_buf, orig6, 28U);
                u_memcpy(dst_buf + 2, &mapped_port_be, 2U);
                vnet_make_v4mapped_v6(dst_buf + 8, shadow_ip);
                *dst_len = 28U;
                return;
            }
            /* No container listener -> host [::1]:orig_port! */
            u_memcpy(dst_buf, orig6, 28U);
            *dst_len = 28U;
            return;
        }

        if (vnet_is_v4mapped_v6(dst_buf + 8, &mapped_v4) &&
            mapped_v4 == g_state.cfg.virt_ip_be) {
            int bound = vnet_virt_target_is_bound(fd, mapped_port);
            if (bound & VNET_BOUND_V4) {
                return; /* Container dual-stack / v4-mapped listener exists. */
            }
            /* Fallback to original host ::ffff:127.0.0.1:orig_port. */
            u_memcpy(dst_buf, orig6, 28U);
            *dst_len = 28U;
        }
    }
}

long vnet_connect(int fd, long addr, long addrlen) {
    if (addr == 0 || addrlen < 2L) {
        return raw_syscall(U_NR_connect, fd, addr, addrlen, 0, 0, 0);
    }

    uint16_t fam;
    u_memcpy(&fam, (const void *)(uintptr_t)addr, 2U);

    /* Wave 2 #8 CLONE_NEWNET virtual isolation: block external IPv4/IPv6 connects
     * while preserving AF_UNIX IPC (Chromium/Firefox broker sockets). */
    if ((g_state.virt_ns_mask & U_CLONE_NEWNET) != 0U &&
        (fam == U_AF_INET || fam == U_AF_INET6)) {
        return -U_ENETUNREACH;
    }

    if (fam == U_AF_UNIX && (g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) && addrlen > 2L) {
        const uint8_t *raw_un = (const uint8_t *)(uintptr_t)addr;
        int is_abstract = (addrlen > 3L && raw_un[2] == 0U) ? 1 : 0;
        ulexec_scratch_t *sc = ulexec_acquire_scratch();
        if (!sc) {
            return -U_ENOMEM;
        }
        long new_len = 0;
        int use_shadow = 0;
        int pr = vnet_prepare_unix_addr(addr, addrlen, sc, 0, &new_len, &use_shadow);
        long ret;
        if (pr < 0) {
            ret = pr;
        } else if (pr > 0) {
            ret = raw_syscall(U_NR_connect, fd, addr, addrlen, 0, 0, 0);
        } else {
            int dac_rc = 0;
            if (!is_abstract) {
                dac_rc = sigsys_nonroot_check_unix_connect_dac(
                    sc->path_c, use_shadow ? sc->path_b : sc->path_a);
            }
            if (dac_rc < 0) {
                ret = dac_rc;
            } else {
                ret = raw_syscall(U_NR_connect, fd, (long)(uintptr_t)sc->misc,
                                  new_len, 0, 0, 0);
                if (ret == -U_ECONNREFUSED && is_abstract &&
                    (g_state.cfg.flags & ULEXEC_FLAG_HOST_ABSTRACT)) {
                    /* Standalone Try-Guest-First fallback to host abstract socket
                     * (e.g. Termux:X11 @/tmp/.X11-unix/X0, PulseAudio, sidecars). */
                    ret = raw_syscall(U_NR_connect, fd, addr, addrlen, 0, 0, 0);
                }
            }
        }
        ulexec_release_scratch(sc);
        return ret;
    }

    int allow_v6map = (fam == U_AF_INET6) ? vnet_is_v6_dualstack(fd) : 0;
    uint8_t dst_buf[28];
    uint32_t dst_len = 0;
    if (vnet_rewrite_dest_ip((const void *)(uintptr_t)addr, (uint32_t)addrlen,
                             allow_v6map, dst_buf, &dst_len)) {
        vnet_resolve_loopback_target(fd, (const void *)(uintptr_t)addr,
                                     (uint32_t)addrlen, dst_buf, &dst_len);
        long ret = raw_syscall(U_NR_connect, fd, (long)(uintptr_t)dst_buf,
                               (long)dst_len, 0, 0, 0);
        if (fam == U_AF_INET6 && (uint32_t)addrlen >= 28U && dst_len >= 28U) {
            const uint8_t *orig6 = (const uint8_t *)(uintptr_t)addr;
            if (vnet_is_in6_loopback(orig6 + 8)) {
                uint32_t dv4 = 0U;
                uint32_t shadow_ip = vnet_v6_shadow_ip_be();
                if (ret == -U_ECONNREFUSED && shadow_ip != 0U &&
                    vnet_is_v4mapped_v6(dst_buf + 8, &dv4) &&
                    dv4 == g_state.cfg.virt_ip_be) {
                    /* Belt-and-suspenders fallback when shm_dir is absent across procs. */
                    vnet_make_v4mapped_v6(dst_buf + 8, shadow_ip);
                    ret = raw_syscall(U_NR_connect, fd, (long)(uintptr_t)dst_buf,
                                      (long)dst_len, 0, 0, 0);
                }
                if ((ret == 0 || ret == -U_EINPROGRESS) &&
                    vnet_is_v4mapped_v6(dst_buf + 8, &dv4) &&
                    (dv4 == g_state.cfg.virt_ip_be ||
                     (shadow_ip != 0U && dv4 == shadow_ip))) {
                    vnet_set_fd_v6_flag(fd, VNET_V6F_PEER_LO6);
                }
            }
        }
        return ret;
    }

    return raw_syscall(U_NR_connect, fd, addr, addrlen, 0, 0, 0);
}

long vnet_read(int fd, long buf, long len) {
    if (g_nl_active) {
        int handled = 0;
        long nret = vnet_nl_try_recvfrom(fd, buf, len, 0, 0, 0, &handled);
        if (handled) {
            return nret;
        }
    }
    if (g_icmp_active) {
        int handled = 0;
        long iret = vnet_icmp_try_recvfrom(fd, buf, len, 0, 0, 0, &handled);
        if (handled) {
            return iret;
        }
    }
    return raw_syscall(U_NR_read, fd, buf, len, 0, 0, 0);
}

long vnet_write(int fd, long buf, long len) {
    if (g_nl_active) {
        vnet_nl_consume_wake_before_send(fd);
    }
    if (g_icmp_active && buf != 0 && len >= 8L) {
        vnet_icmp_note_send_bytes(fd, (const uint8_t *)(uintptr_t)buf, (size_t)len);
    }
    long ret = raw_syscall(U_NR_write, fd, buf, len, 0, 0, 0);
    if ((ret == -U_EACCES || ret == -U_EPERM) &&
        buf != 0 && len >= (long)sizeof(u_nlmsghdr_t)) {
        long sret = vnet_nl_try_emulate_send_buf(fd, (const uint8_t *)(uintptr_t)buf,
                                                 (size_t)len, 0);
        if (sret >= 0) {
            return sret;
        }
    }
    return ret;
}

long vnet_sendto(int fd, long buf, long len, long flags, long addr, long addrlen) {
    if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
        (g_state.virt_euid | g_state.virt_egid) != 0U) {
        sigsys_maybe_persist_self_vcred();
    }
    if (g_icmp_active && buf != 0 && len >= 8L) {
        vnet_icmp_note_send_bytes(fd, (const uint8_t *)(uintptr_t)buf, (size_t)len);
    }
    if (addr == 0 || addrlen < 2L) {
        if (g_nl_active) {
            vnet_nl_consume_wake_before_send(fd);
        }
        long ret = raw_syscall(U_NR_sendto, fd, buf, len, flags, addr, addrlen);
        if ((ret == -U_EACCES || ret == -U_EPERM) &&
            buf != 0 && len >= (long)sizeof(u_nlmsghdr_t)) {
            long sret = vnet_nl_try_emulate_send_buf(fd, (const uint8_t *)(uintptr_t)buf,
                                                     (size_t)len, 0);
            if (sret >= 0) {
                return sret;
            }
        }
        return ret;
    }

    uint16_t fam;
    u_memcpy(&fam, (const void *)(uintptr_t)addr, 2U);

    if ((g_state.virt_ns_mask & U_CLONE_NEWNET) != 0U &&
        (fam == U_AF_INET || fam == U_AF_INET6)) {
        return -U_ENETUNREACH;
    }

    if (fam == U_AF_UNIX && (g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) && addrlen > 2L) {
        const uint8_t *raw_un = (const uint8_t *)(uintptr_t)addr;
        int is_abstract = (addrlen > 3L && raw_un[2] == 0U) ? 1 : 0;
        ulexec_scratch_t *sc = ulexec_acquire_scratch();
        if (!sc) {
            return -U_ENOMEM;
        }
        long new_len = 0;
        int use_shadow = 0;
        int pr = vnet_prepare_unix_addr(addr, addrlen, sc, 0, &new_len, &use_shadow);
        long ret;
        if (pr < 0) {
            ret = pr;
        } else if (pr > 0) {
            ret = raw_syscall(U_NR_sendto, fd, buf, len, flags, addr, addrlen);
        } else {
            int dac_rc = 0;
            if (!is_abstract) {
                dac_rc = sigsys_nonroot_check_unix_connect_dac(
                    sc->path_c, use_shadow ? sc->path_b : sc->path_a);
            }
            if (dac_rc < 0) {
                ret = dac_rc;
            } else {
                ret = raw_syscall(U_NR_sendto, fd, buf, len, flags,
                                  (long)(uintptr_t)sc->misc, new_len);
                if (ret == -U_ECONNREFUSED && is_abstract &&
                    (g_state.cfg.flags & ULEXEC_FLAG_HOST_ABSTRACT)) {
                    ret = raw_syscall(U_NR_sendto, fd, buf, len, flags, addr, addrlen);
                }
            }
        }
        ulexec_release_scratch(sc);
        return ret;
    }

    int allow_v6map = (fam == U_AF_INET6) ? vnet_is_v6_dualstack(fd) : 0;
    uint8_t dst_buf[28];
    uint32_t dst_len = 0;
    if (vnet_rewrite_dest_ip((const void *)(uintptr_t)addr, (uint32_t)addrlen,
                             allow_v6map, dst_buf, &dst_len)) {
        vnet_resolve_loopback_target(fd, (const void *)(uintptr_t)addr,
                                     (uint32_t)addrlen, dst_buf, &dst_len);
        long ret = raw_syscall(U_NR_sendto, fd, buf, len, flags,
                               (long)(uintptr_t)dst_buf, (long)dst_len);
        if (ret >= 0 && fam == U_AF_INET6 && (uint32_t)addrlen >= 28U && dst_len >= 28U) {
            const uint8_t *orig6 = (const uint8_t *)(uintptr_t)addr;
            uint32_t dv4 = 0U;
            uint32_t shadow_ip = vnet_v6_shadow_ip_be();
            if (vnet_is_in6_loopback(orig6 + 8) &&
                vnet_is_v4mapped_v6(dst_buf + 8, &dv4) &&
                (dv4 == g_state.cfg.virt_ip_be || (shadow_ip != 0U && dv4 == shadow_ip))) {
                vnet_set_fd_v6_flag(fd, VNET_V6F_PEER_LO6);
            }
        }
        return ret;
    }

    if (fam == U_AF_NETLINK && g_nl_active) {
        vnet_nl_consume_wake_before_send(fd);
    }
    long ret = raw_syscall(U_NR_sendto, fd, buf, len, flags, addr, addrlen);
    if ((ret == -U_EACCES || ret == -U_EPERM) && fam == U_AF_NETLINK &&
        buf != 0 && len >= (long)sizeof(u_nlmsghdr_t)) {
        int dst_kernel = 1;
        if (addrlen >= (long)sizeof(u_sockaddr_nl_t)) {
            u_sockaddr_nl_t dnl;
            u_memcpy(&dnl, (const void *)(uintptr_t)addr, sizeof(dnl));
            if (dnl.nl_pid != 0U) {
                dst_kernel = 0;
            }
        }
        if (dst_kernel) {
            long sret = vnet_nl_try_emulate_send_buf(fd, (const uint8_t *)(uintptr_t)buf,
                                                     (size_t)len, 1);
            if (sret >= 0) {
                return sret;
            }
        }
    }
    return ret;
}

/* =========================================================================
 * SCM_CREDENTIALS Virtualization (W7-1: sendmsg/sendmmsg & recvmsg/recvmmsg)
 * ========================================================================= */

static __attribute__((noinline)) int vnet_want_scm_cred(void) {
    return ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) || g_state.init_pid > 0) ? 1 : 0;
}

static __attribute__((noinline)) int vnet_ctrl_has_scm_creds(
    const void *ctrl_ptr,
    size_t      ctrl_len
) {
    if (!ctrl_ptr || ctrl_len < sizeof(u_cmsghdr_t) + sizeof(u_ucred_t)) {
        return 0;
    }

    const uint8_t *base = (const uint8_t *)ctrl_ptr;
    const size_t align = sizeof(size_t);
    const size_t max_sz = ~(size_t)0U;
    size_t off = 0U;

    while (off <= ctrl_len && ctrl_len - off >= sizeof(u_cmsghdr_t)) {
        size_t rem = ctrl_len - off;
        u_cmsghdr_t ch;
        u_memcpy(&ch, base + off, sizeof(ch));
        if (ch.cmsg_len < sizeof(u_cmsghdr_t) || ch.cmsg_len > rem) {
            break;
        }
        if (ch.cmsg_level == (int32_t)U_SOL_SOCKET &&
            ch.cmsg_type == (int32_t)U_SCM_CREDENTIALS &&
            ch.cmsg_len >= sizeof(u_cmsghdr_t) + sizeof(u_ucred_t)) {
            return 1;
        }
        if (ch.cmsg_len > max_sz - (align - 1U)) {
            break;
        }
        size_t step = (ch.cmsg_len + (align - 1U)) & ~(align - 1U);
        if (step == 0U || step > rem) {
            break;
        }
        off += step;
    }
    return 0;
}

static __attribute__((noinline)) void vnet_release_send_scm_creds(
    ulexec_scratch_t *ctrl_sc,
    void             *ctrl_mmap,
    size_t            ctrl_mmap_len
) {
    if (ctrl_sc) {
        ulexec_release_scratch(ctrl_sc);
    } else if (ctrl_mmap) {
        raw_syscall(U_NR_munmap, (long)(uintptr_t)ctrl_mmap,
                    (long)ctrl_mmap_len, 0, 0, 0, 0);
    }
}

static __attribute__((noinline)) int vnet_prepare_send_scm_creds(
    const void        *src_ctrl,
    size_t             ctrl_len,
    ulexec_scratch_t **out_sc,
    void             **out_mmap,
    size_t            *out_mmap_len,
    void             **out_ctrl
) {
    *out_sc = NULL;
    *out_mmap = NULL;
    *out_mmap_len = 0U;
    *out_ctrl = NULL;

    if (!src_ctrl || ctrl_len == 0U) {
        return -U_EINVAL;
    }

    ulexec_scratch_t *ctrl_sc = NULL;
    void             *mmap_buf = NULL;
    uint8_t          *copy_buf = NULL;

    if (ctrl_len <= sizeof(ctrl_sc->path_a)) {
        ctrl_sc = ulexec_acquire_scratch();
        if (!ctrl_sc) {
            return -U_ENOMEM;
        }
        copy_buf = (uint8_t *)ctrl_sc->path_a;
    } else if (ctrl_len <= 262144U) {
        long addr = u_sys_mmap(0, ctrl_len, U_PROT_READ | U_PROT_WRITE,
                               U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
        if (addr == 0 || (uintptr_t)addr >= (uintptr_t)(-4095L)) {
            return (addr == 0) ? -U_ENOMEM : (int)addr;
        }
        mmap_buf = (void *)(uintptr_t)addr;
        copy_buf = (uint8_t *)mmap_buf;
    } else {
        return -U_EINVAL;
    }

    u_memcpy(copy_buf, src_ctrl, ctrl_len);

    const size_t align = sizeof(size_t);
    const size_t max_sz = ~(size_t)0U;
    const int fake_root = (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ? 1 : 0;
    int32_t my_host_pid = (int32_t)raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    int32_t my_vpid = (g_state.init_pid > 0 && my_host_pid == g_state.init_pid)
                      ? 1 : my_host_pid;
    uint32_t host_euid = 0U;
    uint32_t host_egid = 0U;
    if (fake_root) {
        host_euid = (uint32_t)raw_syscall(U_NR_geteuid, 0, 0, 0, 0, 0, 0);
        host_egid = (uint32_t)raw_syscall(U_NR_getegid, 0, 0, 0, 0, 0, 0);
    }

    size_t off = 0U;
    while (off <= ctrl_len && ctrl_len - off >= sizeof(u_cmsghdr_t)) {
        size_t rem = ctrl_len - off;
        u_cmsghdr_t ch;
        u_memcpy(&ch, copy_buf + off, sizeof(ch));
        if (ch.cmsg_len < sizeof(u_cmsghdr_t) || ch.cmsg_len > rem) {
            break;
        }
        if (ch.cmsg_level == (int32_t)U_SOL_SOCKET &&
            ch.cmsg_type == (int32_t)U_SCM_CREDENTIALS &&
            ch.cmsg_len >= sizeof(u_cmsghdr_t) + sizeof(u_ucred_t)) {
            uint8_t *data = copy_buf + off + sizeof(u_cmsghdr_t);
            u_ucred_t uc;
            u_memcpy(&uc, data, sizeof(uc));

            if (fake_root) {
                int pid_ok = (g_state.virt_euid == 0U ||
                              uc.pid == my_vpid ||
                              uc.pid == my_host_pid);
                int uid_ok = (g_state.virt_euid == 0U ||
                              uc.uid == g_state.virt_uid ||
                              uc.uid == g_state.virt_euid ||
                              uc.uid == g_state.virt_suid);
                int gid_ok = (g_state.virt_euid == 0U ||
                              uc.gid == g_state.virt_gid ||
                              uc.gid == g_state.virt_egid ||
                              uc.gid == g_state.virt_sgid);
                if (!(pid_ok && uid_ok && gid_ok)) {
                    vnet_release_send_scm_creds(ctrl_sc, mmap_buf, ctrl_len);
                    return -U_EPERM;
                }
                uc.pid = my_host_pid;
                uc.uid = host_euid;
                uc.gid = host_egid;
            } else if (g_state.init_pid > 0) {
                if (uc.pid == 1 && my_host_pid == g_state.init_pid) {
                    uc.pid = g_state.init_pid;
                }
            }
            u_memcpy(data, &uc, sizeof(uc));
        }
        if (ch.cmsg_len > max_sz - (align - 1U)) {
            break;
        }
        size_t step = (ch.cmsg_len + (align - 1U)) & ~(align - 1U);
        if (step == 0U || step > rem) {
            break;
        }
        off += step;
    }

    *out_sc = ctrl_sc;
    *out_mmap = mmap_buf;
    *out_mmap_len = mmap_buf ? ctrl_len : 0U;
    *out_ctrl = copy_buf;
    return 0;
}

static __attribute__((noinline)) void vnet_unremap_scm_creds(void *ctrl_ptr, size_t ctrl_len) {
    if (!ctrl_ptr || ctrl_len < sizeof(u_cmsghdr_t)) {
        return;
    }

    uint8_t *base = (uint8_t *)ctrl_ptr;
    const size_t align = sizeof(size_t);
    const size_t max_sz = ~(size_t)0U;
    const int fake_root = (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ? 1 : 0;

    int have_ids = 0;
    int32_t my_host_pid = 0;
    long host_uid = -1;

    size_t off = 0U;
    while (off <= ctrl_len && ctrl_len - off >= sizeof(u_cmsghdr_t)) {
        size_t rem = ctrl_len - off;
        u_cmsghdr_t ch;
        u_memcpy(&ch, base + off, sizeof(ch));
        if (ch.cmsg_len < sizeof(u_cmsghdr_t)) {
            break;
        }
        size_t eff_len = (ch.cmsg_len <= rem) ? ch.cmsg_len : rem;

        if (ch.cmsg_level == (int32_t)U_SOL_SOCKET &&
            ch.cmsg_type == (int32_t)U_SCM_CREDENTIALS) {
            uint8_t *data = base + off + sizeof(u_cmsghdr_t);
            if (eff_len >= sizeof(u_cmsghdr_t) + sizeof(u_ucred_t)) {
                u_ucred_t uc;
                u_memcpy(&uc, data, sizeof(uc));
                int32_t real_peer_pid = uc.pid;
                if (g_state.init_pid > 0 && real_peer_pid == g_state.init_pid) {
                    uc.pid = 1;
                }
                if (fake_root) {
                    if (!have_ids) {
                        my_host_pid = (int32_t)raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
                        host_uid = raw_syscall(U_NR_getuid, 0, 0, 0, 0, 0, 0);
                        have_ids = 1;
                    }
                    if (real_peer_pid > 0 && real_peer_pid == my_host_pid) {
                        uc.uid = g_state.virt_euid;
                        uc.gid = g_state.virt_egid;
                    } else if (host_uid >= 0 && uc.uid == (uint32_t)host_uid) {
                        uint32_t vuid = 0U, vgid = 0U;
                        if (sigsys_lookup_peer_vcred(real_peer_pid, &vuid, &vgid)) {
                            uc.uid = vuid;
                            uc.gid = vgid;
                        } else {
                            uc.uid = 0U;
                            uc.gid = 0U;
                        }
                    }
                }
                u_memcpy(data, &uc, sizeof(uc));
            } else if (eff_len >= sizeof(u_cmsghdr_t) + 4U) {
                /* Truncated under MSG_CTRUNC: translate pid (and uid if present). */
                int32_t real_peer_pid = 0;
                u_memcpy(&real_peer_pid, data, 4U);
                if (g_state.init_pid > 0 && real_peer_pid == g_state.init_pid) {
                    int32_t vpid = 1;
                    u_memcpy(data, &vpid, 4U);
                }
                if (fake_root && eff_len >= sizeof(u_cmsghdr_t) + 8U) {
                    uint32_t peer_uid = 0U;
                    u_memcpy(&peer_uid, data + 4U, 4U);
                    if (!have_ids) {
                        my_host_pid = (int32_t)raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
                        host_uid = raw_syscall(U_NR_getuid, 0, 0, 0, 0, 0, 0);
                        have_ids = 1;
                    }
                    if (real_peer_pid > 0 && real_peer_pid == my_host_pid) {
                        peer_uid = g_state.virt_euid;
                    } else if (host_uid >= 0 && peer_uid == (uint32_t)host_uid) {
                        uint32_t vuid = 0U, vgid = 0U;
                        if (sigsys_lookup_peer_vcred(real_peer_pid, &vuid, &vgid)) {
                            peer_uid = vuid;
                        } else {
                            peer_uid = 0U;
                        }
                    }
                    u_memcpy(data + 4U, &peer_uid, 4U);
                }
            }
        }

        if (ch.cmsg_len > max_sz - (align - 1U)) {
            break;
        }
        size_t step = (ch.cmsg_len + (align - 1U)) & ~(align - 1U);
        if (step == 0U || step > rem) {
            break;
        }
        off += step;
    }
}

long vnet_sendmsg(int fd, long msg_ptr, long flags) {
    if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
        sigsys_maybe_persist_self_vcred();
    }
    if (msg_ptr == 0) {
        return raw_syscall(U_NR_sendmsg, fd, msg_ptr, flags, 0, 0, 0);
    }

    u_msghdr_t mh;
    u_memcpy(&mh, (const void *)(uintptr_t)msg_ptr, sizeof(mh));

    if (g_icmp_active) {
        vnet_icmp_note_send_iov(fd, &mh);
    }

    ulexec_scratch_t *ctrl_sc = NULL;
    void             *ctrl_mmap = NULL;
    size_t            ctrl_mmap_len = 0U;
    void             *ctrl_copy = NULL;
    if (vnet_want_scm_cred() &&
        mh.msg_control != NULL &&
        (size_t)mh.msg_controllen >= sizeof(u_cmsghdr_t) + sizeof(u_ucred_t) &&
        vnet_ctrl_has_scm_creds(mh.msg_control, (size_t)mh.msg_controllen)) {
        int cerr = vnet_prepare_send_scm_creds(mh.msg_control, (size_t)mh.msg_controllen,
                                               &ctrl_sc, &ctrl_mmap, &ctrl_mmap_len,
                                               &ctrl_copy);
        if (cerr < 0) {
            return (long)cerr;
        }
        mh.msg_control = ctrl_copy;
    }
    long send_msg_arg = (ctrl_copy != NULL) ? (long)(uintptr_t)&mh : msg_ptr;

    if (mh.msg_name == NULL || mh.msg_namelen < 2U) {
        if (g_nl_active) {
            vnet_nl_consume_wake_before_send(fd);
        }
        long ret = raw_syscall(U_NR_sendmsg, fd, send_msg_arg, flags, 0, 0, 0);
        if (ret == -U_EACCES || ret == -U_EPERM) {
            long sret = vnet_nl_try_emulate_sendmsg(fd, &mh, 0);
            if (sret >= 0) {
                ret = sret;
            }
        }
        vnet_release_send_scm_creds(ctrl_sc, ctrl_mmap, ctrl_mmap_len);
        return ret;
    }

    uint16_t fam;
    u_memcpy(&fam, mh.msg_name, 2U);

    if ((g_state.virt_ns_mask & U_CLONE_NEWNET) != 0U &&
        (fam == U_AF_INET || fam == U_AF_INET6)) {
        vnet_release_send_scm_creds(ctrl_sc, ctrl_mmap, ctrl_mmap_len);
        return -U_ENETUNREACH;
    }

    if (fam == U_AF_UNIX && (g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) && mh.msg_namelen > 2U) {
        void *orig_name = mh.msg_name;
        uint32_t orig_namelen = mh.msg_namelen;
        int is_abstract = (orig_namelen > 3U && ((const uint8_t *)orig_name)[2] == 0U) ? 1 : 0;
        ulexec_scratch_t *sc = ulexec_acquire_scratch();
        if (!sc) {
            vnet_release_send_scm_creds(ctrl_sc, ctrl_mmap, ctrl_mmap_len);
            return -U_ENOMEM;
        }
        long new_len = 0;
        int use_shadow = 0;
        int pr = vnet_prepare_unix_addr((long)(uintptr_t)orig_name,
                                        (long)orig_namelen, sc, 0,
                                        &new_len, &use_shadow);
        long ret;
        if (pr < 0) {
            ret = pr;
        } else if (pr > 0) {
            ret = raw_syscall(U_NR_sendmsg, fd, send_msg_arg, flags, 0, 0, 0);
        } else {
            int dac_rc = 0;
            if (!is_abstract) {
                dac_rc = sigsys_nonroot_check_unix_connect_dac(
                    sc->path_c, use_shadow ? sc->path_b : sc->path_a);
            }
            if (dac_rc < 0) {
                ret = dac_rc;
            } else {
                mh.msg_name    = sc->misc;
                mh.msg_namelen = (uint32_t)new_len;
                ret = raw_syscall(U_NR_sendmsg, fd, (long)(uintptr_t)&mh, flags, 0, 0, 0);
                if (ret == -U_ECONNREFUSED && is_abstract &&
                    (g_state.cfg.flags & ULEXEC_FLAG_HOST_ABSTRACT)) {
                    mh.msg_name    = orig_name;
                    mh.msg_namelen = orig_namelen;
                    ret = raw_syscall(U_NR_sendmsg, fd, (long)(uintptr_t)&mh, flags, 0, 0, 0);
                }
            }
        }
        ulexec_release_scratch(sc);
        vnet_release_send_scm_creds(ctrl_sc, ctrl_mmap, ctrl_mmap_len);
        return ret;
    }

    int allow_v6map = (fam == U_AF_INET6) ? vnet_is_v6_dualstack(fd) : 0;
    uint8_t dst_buf[28];
    uint32_t dst_len = 0;
    if (vnet_rewrite_dest_ip(mh.msg_name, mh.msg_namelen, allow_v6map, dst_buf, &dst_len)) {
        const void *orig_name = mh.msg_name;
        uint32_t orig_namelen = mh.msg_namelen;
        vnet_resolve_loopback_target(fd, orig_name, orig_namelen, dst_buf, &dst_len);
        mh.msg_name    = dst_buf;
        mh.msg_namelen = dst_len;
        long ret = raw_syscall(U_NR_sendmsg, fd, (long)(uintptr_t)&mh, flags, 0, 0, 0);
        if (ret >= 0 && fam == U_AF_INET6 && orig_namelen >= 28U && dst_len >= 28U) {
            const uint8_t *orig6 = (const uint8_t *)orig_name;
            uint32_t dv4 = 0U;
            uint32_t shadow_ip = vnet_v6_shadow_ip_be();
            if (vnet_is_in6_loopback(orig6 + 8) &&
                vnet_is_v4mapped_v6(dst_buf + 8, &dv4) &&
                (dv4 == g_state.cfg.virt_ip_be || (shadow_ip != 0U && dv4 == shadow_ip))) {
                vnet_set_fd_v6_flag(fd, VNET_V6F_PEER_LO6);
            }
        }
        vnet_release_send_scm_creds(ctrl_sc, ctrl_mmap, ctrl_mmap_len);
        return ret;
    }

    if (fam == U_AF_NETLINK && g_nl_active) {
        vnet_nl_consume_wake_before_send(fd);
    }
    long ret = raw_syscall(U_NR_sendmsg, fd, send_msg_arg, flags, 0, 0, 0);
    if ((ret == -U_EACCES || ret == -U_EPERM) && fam == U_AF_NETLINK) {
        int dst_kernel = 1;
        if (mh.msg_namelen >= (uint32_t)sizeof(u_sockaddr_nl_t)) {
            u_sockaddr_nl_t dnl;
            u_memcpy(&dnl, mh.msg_name, sizeof(dnl));
            if (dnl.nl_pid != 0U) {
                dst_kernel = 0;
            }
        }
        if (dst_kernel) {
            long sret = vnet_nl_try_emulate_sendmsg(fd, &mh, 1);
            if (sret >= 0) {
                ret = sret;
            }
        }
    }
    vnet_release_send_scm_creds(ctrl_sc, ctrl_mmap, ctrl_mmap_len);
    return ret;
}

long vnet_sendmmsg(int fd, long msgvec_ptr, long vlen, long flags) {
    if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
        sigsys_maybe_persist_self_vcred();
    }
    if (msgvec_ptr == 0 || vlen <= 0) {
        return raw_syscall(U_NR_sendmmsg, fd, msgvec_ptr, vlen, flags, 0, 0);
    }

    u_mmsghdr_t *vec = (u_mmsghdr_t *)(uintptr_t)msgvec_ptr;
    long limit = (vlen > 1024L) ? 1024L : vlen;
    int want_cred = vnet_want_scm_cred();
    int need_wrap = 0;
    for (long i = 0; i < limit; i++) {
        if ((vec[i].msg_hdr.msg_name != NULL && vec[i].msg_hdr.msg_namelen >= 2U) ||
            (want_cred && vec[i].msg_hdr.msg_control != NULL &&
             (size_t)vec[i].msg_hdr.msg_controllen >= sizeof(u_cmsghdr_t) + sizeof(u_ucred_t))) {
            need_wrap = 1;
            break;
        }
    }
    if (!need_wrap) {
        return raw_syscall(U_NR_sendmmsg, fd, msgvec_ptr, vlen, flags, 0, 0);
    }

    long sent = 0;
    for (long i = 0; i < limit; i++) {
        long r = vnet_sendmsg(fd, (long)(uintptr_t)&vec[i].msg_hdr, flags);
        if (r < 0) {
            return (sent > 0) ? sent : r;
        }
        vec[i].msg_len = (uint32_t)r;
        sent++;
    }
    return sent;
}

/* =========================================================================
 * Reverse Address Un-Remapping (getsockname, getpeername, recv*)
 * ========================================================================= */

static void vnet_unremap_unix_addr(int fd, long addr, uint32_t *io_alen, uint32_t buf_cap) {
    /* CRITICAL: Kernel sets *io_alen to untruncated length which may
     * EXCEED caller's buf_cap! Clamp EVERY read/write strictly to avail = min(*io_alen, buf_cap). */
    if (!(g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) || addr == 0 ||
        *io_alen <= 2U || buf_cap <= 2U) {
        return;
    }

    uint8_t *raw = (uint8_t *)(uintptr_t)addr;
    uint32_t orig_alen = *io_alen;
    uint32_t avail = (orig_alen < buf_cap) ? orig_alen : buf_cap;
    if (avail > (uint32_t)sizeof(u_sockaddr_un_t)) {
        avail = (uint32_t)sizeof(u_sockaddr_un_t);
    }

    /* 1. Abstract Unix socket: strip "\0td<8hex>:" container namespace prefix. */
    if (raw[2] == 0U) {
        if (avail >= 2U + 1U + 11U) {
            char pfx[12];
            vnet_abstract_prefix(pfx);
            if (u_memcmp(raw + 3, pfx, 11U) == 0) {
                size_t rem_in_buf = (size_t)avail - (2U + 1U + 11U);
                if (rem_in_buf > 0U) {
                    u_memmove(raw + 3, raw + 3 + 11U, rem_in_buf);
                }
                /* Zero-fill ONLY inside [3 + rem_in_buf, avail) -- never past buf_cap! */
                size_t clear_len = (size_t)avail - (3U + rem_in_buf);
                if (clear_len > 0U) {
                    u_memset(raw + 3 + rem_in_buf, 0, clear_len);
                }
                if (orig_alen >= 2U + 1U + 11U) {
                    *io_alen = orig_alen - 11U;
                }
            }
        }
        return;
    }

    /* 2. Filesystem Unix socket: map shadow socket or host rootfs path back to vpath. */
    char spath[112];
    size_t plen = (size_t)avail - 2U;
    if (plen > 108U) {
        plen = 108U;
    }
    size_t slen = 0;
    while (slen < plen && raw[2U + slen] != 0U) {
        spath[slen] = (char)raw[2U + slen];
        slen++;
    }
    spath[slen] = '\0';

    char vpath[112];
    int found = 0;
    if (slen > 0U && vnet_path_is_shadow_file(spath)) {
        found = vnet_read_vp_sidecar(spath, vpath, sizeof(vpath));
        if (!found) {
            found = vnet_lookup_unix_cache(fd, spath, vpath, sizeof(vpath));
        }
    } else if (slen > 0U && vfs_host_to_virtual(spath, vpath, sizeof(vpath)) == 0 &&
               u_strcmp(spath, vpath) != 0) {
        found = 1;
    } else if (fd >= 0 && orig_alen > buf_cap) {
        /* Truncated shadow path due to short caller buffer: resolve by fd cache. */
        found = vnet_lookup_unix_cache(fd, NULL, vpath, sizeof(vpath));
    }

    if (found) {
        size_t vlen = u_strlen(vpath);
        if (vlen > 0U && vlen < 108U) {
            size_t copy_max = (size_t)buf_cap - 2U;
            if (copy_max > 108U) {
                copy_max = 108U;
            }
            if (copy_max > 0U) {
                size_t n = (vlen + 1U <= copy_max) ? (vlen + 1U) : copy_max;
                u_memcpy(raw + 2, vpath, n);
                *io_alen = (uint32_t)(2U + vlen + 1U);
            }
        }
    }
}

/* Un-remap privileged port strictly for loopback addresses. */
static void vnet_unremap_ip_port(long addr, uint32_t alen, uint32_t buf_cap,
                                 int fd, int is_local_sock) {
    uint16_t off = vnet_safe_port_offset();
    uint32_t eff_len = (alen < buf_cap) ? alen : buf_cap;
    if ((off == 0U && g_state.port_map_count == 0U) || eff_len < sizeof(u_sockaddr_in_t)) {
        return;
    }

    uint16_t fam;
    u_memcpy(&fam, (const void *)(uintptr_t)addr, 2U);
    if (fam != U_AF_INET && !(fam == U_AF_INET6 && eff_len >= 28U)) {
        return;
    }

    int is_loopback = 0;
    uint32_t ip4_be = 0;
    const uint8_t *ip6 = NULL;
    if (fam == U_AF_INET) {
        u_memcpy(&ip4_be, (const uint8_t *)(uintptr_t)addr + 4, 4U);
        is_loopback = vnet_is_loopback_v4(ip4_be) || (is_local_sock && ip4_be == 0U);
    } else {
        ip6 = (const uint8_t *)(uintptr_t)addr + 8;
        is_loopback = vnet_is_loopback_v6(ip6) || (is_local_sock && vnet_is_in6_any(ip6));
    }

    if (!is_loopback) {
        return;
    }

    uint16_t port_be;
    u_memcpy(&port_be, (const uint8_t *)(uintptr_t)addr + 2, 2U);
    uint16_t port = vnet_bswap16(port_be);

    if (is_local_sock && fd >= 0) {
        uint64_t cur_ino = vnet_fd_inode(fd);
        uint16_t orig = 0;
        int tr = vnet_lookup_bind(fd, cur_ino, port, &orig);
        if (tr == 1) {
            port_be = vnet_bswap16(orig);
            u_memcpy((uint8_t *)(uintptr_t)addr + 2, &port_be, 2U);
            return;
        }
        if (tr == 0) {
            return; /* Explicitly bound un-remapped (e.g., ephemeral or port >= 1024). */
        }

        /* Untracked fd: check active remapped-listener table FIRST so accept4()-ed
         * TCP child sockets un-remap cleanly back to 80/443! */
        if (vnet_lookup_listener(fam, ip4_be, ip6, port, &orig)) {
            port_be = vnet_bswap16(orig);
            u_memcpy((uint8_t *)(uintptr_t)addr + 2, &port_be, 2U);
            return;
        }

        /* Inherited socket across execve: un-remap if listening TCP OR inherited UDP. */
        int listening = 0;
        uint32_t llen = sizeof(listening);
        int is_listening = (raw_syscall(U_NR_getsockopt, fd, U_SOL_SOCKET, U_SO_ACCEPTCONN,
                                        (long)(uintptr_t)&listening, (long)(uintptr_t)&llen, 0) == 0 &&
                            listening != 0);
        if (!is_listening) {
            int stype = 0;
            uint32_t slen = sizeof(stype);
            int is_dgram = (raw_syscall(U_NR_getsockopt, fd, U_SOL_SOCKET, U_SO_TYPE,
                                        (long)(uintptr_t)&stype, (long)(uintptr_t)&slen, 0) == 0 &&
                            stype == (int)U_SOCK_DGRAM);
            if (!is_dgram) {
                return;
            }
        }
    }

    uint16_t orig_mapped = 0U;
    if (vnet_unmap_port_rule(port, &orig_mapped)) {
        port_be = vnet_bswap16(orig_mapped);
        u_memcpy((uint8_t *)(uintptr_t)addr + 2, &port_be, 2U);
    } else if (off > 0U && port > off && port < (uint32_t)off + 1024U) {
        port_be = vnet_bswap16((uint16_t)(port - off));
        u_memcpy((uint8_t *)(uintptr_t)addr + 2, &port_be, 2U);
    }
}

static int vnet_fd_local_is_shadow(int fd) {
    uint32_t shadow_ip = vnet_v6_shadow_ip_be();
    if (fd < 0 || shadow_ip == 0U) {
        return 0;
    }
    uint8_t lbuf[28];
    uint32_t llen = (uint32_t)sizeof(lbuf);
    if (raw_syscall(U_NR_getsockname, fd, (long)(uintptr_t)lbuf,
                    (long)(uintptr_t)&llen, 0, 0, 0) != 0 || llen < 28U) {
        return 0;
    }
    uint16_t fam = 0U;
    u_memcpy(&fam, lbuf, 2U);
    if (fam != U_AF_INET6) {
        return 0;
    }
    uint32_t lv4 = 0U;
    return (vnet_is_v4mapped_v6(lbuf + 8, &lv4) && lv4 == shadow_ip) ? 1 : 0;
}

/* Un-remap isolated IPv4-mapped IPv6 addresses (::ffff:127.10.a.b / ::ffff:127.11.a.b)
 * back to [::] or [::1] for getsockname / getpeername / recv*. */
static void vnet_unremap_v6_addr(long addr, uint32_t alen, uint32_t buf_cap,
                                 int fd, int is_local_sock) {
    if (g_state.cfg.virt_ip_be == 0U || addr == 0) {
        return;
    }
    uint32_t eff_len = (alen < buf_cap) ? alen : buf_cap;
    if (eff_len < 28U) {
        return;
    }
    uint16_t fam = 0U;
    u_memcpy(&fam, (const void *)(uintptr_t)addr, 2U);
    if (fam != U_AF_INET6) {
        return;
    }
    uint8_t *sin6 = (uint8_t *)(uintptr_t)addr;
    uint32_t v4_be = 0U;
    if (!vnet_is_v4mapped_v6(sin6 + 8, &v4_be)) {
        return;
    }
    uint32_t shadow_ip = vnet_v6_shadow_ip_be();
    int is_virt   = (v4_be == g_state.cfg.virt_ip_be) ? 1 : 0;
    int is_shadow = (shadow_ip != 0U && v4_be == shadow_ip) ? 1 : 0;
    int is_lo4    = vnet_is_loopback_v4(v4_be);
    if (!is_virt && !is_shadow && (is_local_sock || !is_lo4)) {
        return;
    }

    if (is_local_sock) {
        uint8_t orig_kind = VNET_V6_ORIG_NONE;
        if (fd >= 0) {
            vnet_get_fd_v6_info(fd, vnet_fd_inode(fd), &orig_kind, NULL);
        }
        if (orig_kind == VNET_V6_ORIG_ANY) {
            u_memset(sin6 + 8, 0, 16U); /* [::] */
        } else if (orig_kind == VNET_V6_ORIG_LOOPBACK || is_shadow) {
            u_memset(sin6 + 8, 0, 15U);
            sin6[23] = 1U; /* [::1] */
        }
    } else {
        if (is_shadow) {
            u_memset(sin6 + 8, 0, 15U);
            sin6[23] = 1U; /* [::1] */
        } else if (fd >= 0 && is_lo4) {
            uint8_t v6_flags = 0U;
            if ((vnet_get_fd_v6_info(fd, vnet_fd_inode(fd), NULL, &v6_flags) &&
                 (v6_flags & VNET_V6F_PEER_LO6) != 0U) ||
                vnet_fd_local_is_shadow(fd)) {
                u_memset(sin6 + 8, 0, 15U);
                sin6[23] = 1U; /* [::1] */
            }
        }
    }
}

static void vnet_unremap_peer_addr(int fd, long addr, uint32_t *io_alen, uint32_t buf_cap) {
    if (addr == 0 || *io_alen < 2U || buf_cap < 2U) {
        return;
    }

    uint16_t fam;
    u_memcpy(&fam, (const void *)(uintptr_t)addr, 2U);

    if (fam == U_AF_UNIX) {
        vnet_unremap_unix_addr(fd, addr, io_alen, buf_cap);
        return;
    }

    uint32_t eff_len = (*io_alen < buf_cap) ? *io_alen : buf_cap;
    if (!(g_state.cfg.flags & ULEXEC_FLAG_NET_REMAP) || eff_len < sizeof(u_sockaddr_in_t)) {
        return;
    }

    if (fam == U_AF_INET &&
        g_state.cfg.dns_ip_be != 0U && g_state.cfg.dns_port != 0U) {
        uint16_t port_be;
        uint32_t ip_be;
        u_memcpy(&port_be, (const uint8_t *)(uintptr_t)addr + 2, 2U);
        u_memcpy(&ip_be, (const uint8_t *)(uintptr_t)addr + 4, 4U);
        if (ip_be == g_state.cfg.dns_ip_be &&
            vnet_bswap16(port_be) == g_state.cfg.dns_port) {
            uint16_t dns_port_be = vnet_bswap16(U_DNS_PORT);
            uint32_t dns_ip_be   = U_DOCKER_DNS_IP_BE;
            u_memcpy((uint8_t *)(uintptr_t)addr + 2, &dns_port_be, 2U);
            u_memcpy((uint8_t *)(uintptr_t)addr + 4, &dns_ip_be, 4U);
            return;
        }
    } else if (fam == U_AF_INET6 && eff_len >= 28U &&
               g_state.cfg.dns_ip_be != 0U && g_state.cfg.dns_port != 0U) {
        uint8_t *sin6 = (uint8_t *)(uintptr_t)addr;
        uint32_t v4_be = 0;
        uint16_t port_be = 0;
        u_memcpy(&port_be, sin6 + 2, 2U);
        if (vnet_is_v4mapped_v6(sin6 + 8, &v4_be) &&
            v4_be == g_state.cfg.dns_ip_be &&
            vnet_bswap16(port_be) == g_state.cfg.dns_port) {
            uint16_t dns_port_be = vnet_bswap16(U_DNS_PORT);
            u_memcpy(sin6 + 2, &dns_port_be, 2U);
            vnet_make_v4mapped_v6(sin6 + 8, U_DOCKER_DNS_IP_BE);
            return;
        }
    }

    vnet_unremap_ip_port(addr, *io_alen, buf_cap, fd, 0);
    vnet_unremap_v6_addr(addr, *io_alen, buf_cap, fd, 0);
}

long vnet_accept4(int fd, long addr, long addrlen_ptr, long flags) {
    uint32_t buf_cap = 0U;
    if (addr != 0 && addrlen_ptr != 0) {
        u_memcpy(&buf_cap, (const void *)(uintptr_t)addrlen_ptr, sizeof(buf_cap));
    }
    long cfd = raw_syscall(U_NR_accept4, fd, addr, addrlen_ptr, flags, 0, 0);
    if (cfd >= 0 && addr != 0 && addrlen_ptr != 0 && buf_cap >= 2U) {
        uint32_t alen = 0U;
        u_memcpy(&alen, (const void *)(uintptr_t)addrlen_ptr, sizeof(alen));
        if (alen >= 2U) {
            /* If accepted on a dedicated IPv6 shadow listener (::ffff:127.11.a.b)
             * or peer arrived from shadow_ip, tag cfd so accept4 + getpeername
             * un-remap loopback peers (including ::ffff:127.0.0.1) to [::1]. */
            if ((g_state.cfg.flags & ULEXEC_FLAG_NET_REMAP) &&
                g_state.cfg.virt_ip_be != 0U && alen >= 28U && buf_cap >= 28U) {
                uint16_t fam = 0U;
                u_memcpy(&fam, (const void *)(uintptr_t)addr, 2U);
                if (fam == U_AF_INET6) {
                    uint32_t pv4 = 0U;
                    uint32_t shadow_ip = vnet_v6_shadow_ip_be();
                    if (vnet_is_v4mapped_v6((const uint8_t *)(uintptr_t)addr + 8, &pv4) &&
                        ((shadow_ip != 0U && pv4 == shadow_ip) ||
                         (vnet_is_loopback_v4(pv4) && vnet_fd_local_is_shadow((int)cfd)))) {
                        vnet_set_fd_v6_flag((int)cfd, VNET_V6F_PEER_LO6);
                    }
                }
            }
            uint32_t new_len = alen;
            vnet_unremap_peer_addr((int)cfd, addr, &new_len, buf_cap);
            if (new_len != alen) {
                u_memcpy((void *)(uintptr_t)addrlen_ptr, &new_len, sizeof(new_len));
            }
        }
    }
    return cfd;
}

long vnet_getsockname(int fd, long addr, long addrlen_ptr) {
    uint32_t buf_cap = 0;
    if (addrlen_ptr != 0) {
        u_memcpy(&buf_cap, (const void *)(uintptr_t)addrlen_ptr, sizeof(buf_cap));
    }
    long ret = raw_syscall(U_NR_getsockname, fd, addr, addrlen_ptr, 0, 0, 0);
    if (ret == 0 && addr != 0 && addrlen_ptr != 0 && buf_cap >= 2U) {
        uint32_t alen = 0;
        u_memcpy(&alen, (const void *)(uintptr_t)addrlen_ptr, sizeof(alen));
        if (alen >= 2U) {
            uint16_t fam;
            u_memcpy(&fam, (const void *)(uintptr_t)addr, 2U);
            if (fam == U_AF_UNIX) {
                uint32_t new_len = alen;
                vnet_unremap_unix_addr(fd, addr, &new_len, buf_cap);
                if (new_len != alen) {
                    u_memcpy((void *)(uintptr_t)addrlen_ptr, &new_len, sizeof(new_len));
                }
            } else if (g_state.cfg.flags & ULEXEC_FLAG_NET_REMAP) {
                vnet_unremap_ip_port(addr, alen, buf_cap, fd, 1);
                vnet_unremap_v6_addr(addr, alen, buf_cap, fd, 1);
            }
        }
    }
    return ret;
}

long vnet_getpeername(int fd, long addr, long addrlen_ptr) {
    uint32_t buf_cap = 0;
    if (addrlen_ptr != 0) {
        u_memcpy(&buf_cap, (const void *)(uintptr_t)addrlen_ptr, sizeof(buf_cap));
    }
    long ret = raw_syscall(U_NR_getpeername, fd, addr, addrlen_ptr, 0, 0, 0);
    if (ret == 0 && addr != 0 && addrlen_ptr != 0 && buf_cap >= 2U) {
        uint32_t alen = 0;
        u_memcpy(&alen, (const void *)(uintptr_t)addrlen_ptr, sizeof(alen));
        uint32_t new_len = alen;
        vnet_unremap_peer_addr(fd, addr, &new_len, buf_cap);
        if (new_len != alen) {
            u_memcpy((void *)(uintptr_t)addrlen_ptr, &new_len, sizeof(new_len));
        }
    }
    return ret;
}

long vnet_recvfrom(int fd, long buf, long len, long flags, long addr, long addrlen_ptr) {
    if (g_nl_active) {
        int handled = 0;
        long nret = vnet_nl_try_recvfrom(fd, buf, len, flags, addr, addrlen_ptr, &handled);
        if (handled) {
            return nret;
        }
    }
    if (g_icmp_active) {
        int handled = 0;
        long iret = vnet_icmp_try_recvfrom(fd, buf, len, flags, addr, addrlen_ptr, &handled);
        if (handled) {
            return iret;
        }
    }
    uint32_t buf_cap = 0;
    if (addrlen_ptr != 0) {
        u_memcpy(&buf_cap, (const void *)(uintptr_t)addrlen_ptr, sizeof(buf_cap));
    }
    long ret = raw_syscall(U_NR_recvfrom, fd, buf, len, flags, addr, addrlen_ptr);
    if (ret >= 0 && addr != 0 && addrlen_ptr != 0 && buf_cap >= 2U) {
        uint32_t alen = 0;
        u_memcpy(&alen, (const void *)(uintptr_t)addrlen_ptr, sizeof(alen));
        uint32_t new_len = alen;
        vnet_unremap_peer_addr(fd, addr, &new_len, buf_cap);
        if (new_len != alen) {
            u_memcpy((void *)(uintptr_t)addrlen_ptr, &new_len, sizeof(new_len));
        }
    }
    return ret;
}

long vnet_recvmsg(int fd, long msg_ptr, long flags) {
    if (g_nl_active) {
        int handled = 0;
        long nret = vnet_nl_try_recvmsg(fd, msg_ptr, flags, &handled);
        if (handled) {
            return nret;
        }
    }
    if (g_icmp_active) {
        int handled = 0;
        long iret = vnet_icmp_try_recvmsg(fd, msg_ptr, flags, &handled);
        if (handled) {
            return iret;
        }
    }
    uint32_t buf_cap = 0;
    size_t   ctrl_cap = 0U;
    if (msg_ptr != 0) {
        u_msghdr_t pre;
        u_memcpy(&pre, (const void *)(uintptr_t)msg_ptr, sizeof(pre));
        if (pre.msg_name != NULL && pre.msg_namelen >= 2U) {
            buf_cap = pre.msg_namelen;
        }
        if (vnet_want_scm_cred() && pre.msg_control != NULL &&
            (size_t)pre.msg_controllen >= sizeof(u_cmsghdr_t)) {
            ctrl_cap = (size_t)pre.msg_controllen;
        }
        if (buf_cap == 0U && ctrl_cap == 0U) {
            return raw_syscall(U_NR_recvmsg, fd, msg_ptr, flags, 0, 0, 0);
        }
    }
    long ret = raw_syscall(U_NR_recvmsg, fd, msg_ptr, flags, 0, 0, 0);
    if (ret >= 0 && msg_ptr != 0 && (buf_cap >= 2U || ctrl_cap >= sizeof(u_cmsghdr_t))) {
        u_msghdr_t mh;
        u_memcpy(&mh, (const void *)(uintptr_t)msg_ptr, sizeof(mh));
        if (buf_cap >= 2U && mh.msg_name != NULL && mh.msg_namelen >= 2U) {
            uint32_t new_len = mh.msg_namelen;
            vnet_unremap_peer_addr(fd, (long)(uintptr_t)mh.msg_name, &new_len, buf_cap);
            if (new_len != mh.msg_namelen) {
                mh.msg_namelen = new_len;
                u_memcpy((void *)(uintptr_t)msg_ptr, &mh, sizeof(mh));
            }
        }
        if (ctrl_cap >= sizeof(u_cmsghdr_t) && mh.msg_control != NULL &&
            (size_t)mh.msg_controllen >= sizeof(u_cmsghdr_t)) {
            size_t avail = ((size_t)mh.msg_controllen < ctrl_cap)
                           ? (size_t)mh.msg_controllen : ctrl_cap;
            vnet_unremap_scm_creds(mh.msg_control, avail);
        }
    }
    return ret;
}

long vnet_recvmmsg(int fd, long msgvec_ptr, long vlen, long flags, long timeout_ptr) {
    if (msgvec_ptr == 0 || vlen <= 0) {
        return raw_syscall(U_NR_recvmmsg, fd, msgvec_ptr, vlen, flags, timeout_ptr, 0);
    }

    /* Save caller's original msg_namelen capacities BEFORE kernel overwrites them! */
    u_mmsghdr_t *vec = (u_mmsghdr_t *)(uintptr_t)msgvec_ptr;
    if (g_nl_active) {
        long limit = (vlen > 1024L) ? 1024L : vlen;
        long got = 0;
        for (long i = 0; i < limit; i++) {
            int handled = 0;
            long nret = vnet_nl_try_recvmsg(fd, (long)(uintptr_t)&vec[i].msg_hdr, flags, &handled);
            if (!handled) {
                break;
            }
            if (nret < 0) {
                return (got > 0) ? got : nret;
            }
            vec[i].msg_len = (uint32_t)nret;
            got++;
            if ((flags & U_MSG_PEEK) != 0L) {
                break;
            }
        }
        if (got > 0) {
            return got;
        }
    }
    if (g_icmp_active) {
        long limit = (vlen > 1024L) ? 1024L : vlen;
        long got = 0;
        for (long i = 0; i < limit; i++) {
            int handled = 0;
            long iret = vnet_icmp_try_recvmsg(fd, (long)(uintptr_t)&vec[i].msg_hdr, flags, &handled);
            if (!handled) {
                break;
            }
            if (iret < 0) {
                return (got > 0) ? got : iret;
            }
            vec[i].msg_len = (uint32_t)iret;
            got++;
            if ((flags & U_MSG_PEEK) != 0L) {
                break;
            }
        }
        if (got > 0) {
            return got;
        }
    }
    uint32_t stack_caps[32];
    ulexec_scratch_t *sc = NULL;
    uint32_t *orig_caps = stack_caps;
    long cap_limit = (vlen < 32L) ? vlen : 32L;

    if (vlen > 32L) {
        sc = ulexec_acquire_scratch();
        if (sc) {
            orig_caps = (uint32_t *)(void *)sc->misc;
            long max_sc = (long)(sizeof(sc->misc) / sizeof(uint32_t));
            cap_limit = (vlen < max_sc) ? vlen : max_sc;
        }
    }

    int want_cred = vnet_want_scm_cred();
    int any_named = 0;
    int any_ctrl = 0;
    for (long i = 0; i < cap_limit; i++) {
        if (vec[i].msg_hdr.msg_name != NULL && vec[i].msg_hdr.msg_namelen >= 2U) {
            orig_caps[i] = vec[i].msg_hdr.msg_namelen;
            any_named = 1;
        } else {
            orig_caps[i] = 0U;
        }
        if (want_cred && vec[i].msg_hdr.msg_control != NULL &&
            (size_t)vec[i].msg_hdr.msg_controllen >= sizeof(u_cmsghdr_t)) {
            any_ctrl = 1;
        }
    }
    if (want_cred && vlen > cap_limit) {
        any_ctrl = 1;
    }

    if (!any_named && sc) {
        ulexec_release_scratch(sc);
        sc = NULL;
    }
    if (!any_named && !any_ctrl) {
        return raw_syscall(U_NR_recvmmsg, fd, msgvec_ptr, vlen, flags, timeout_ptr, 0);
    }

    long ret = raw_syscall(U_NR_recvmmsg, fd, msgvec_ptr, vlen, flags, timeout_ptr, 0);
    if (ret > 0) {
        for (long i = 0; i < ret; i++) {
            if (any_named && i < cap_limit) {
                uint32_t cap = orig_caps[i];
                if (cap >= 2U && vec[i].msg_hdr.msg_name != NULL &&
                    vec[i].msg_hdr.msg_namelen >= 2U) {
                    uint32_t alen = vec[i].msg_hdr.msg_namelen;
                    uint32_t new_len = alen;
                    vnet_unremap_peer_addr(fd, (long)(uintptr_t)vec[i].msg_hdr.msg_name,
                                           &new_len, cap);
                    if (new_len != alen) {
                        vec[i].msg_hdr.msg_namelen = new_len;
                    }
                }
            }
            if (want_cred && vec[i].msg_hdr.msg_control != NULL &&
                (size_t)vec[i].msg_hdr.msg_controllen >= sizeof(u_cmsghdr_t)) {
                vnet_unremap_scm_creds(vec[i].msg_hdr.msg_control,
                                       (size_t)vec[i].msg_hdr.msg_controllen);
            }
        }
    }

    if (sc) {
        ulexec_release_scratch(sc);
    }
    return ret;
}

/* =========================================================================
 * Shadow Socket Helpers for VFS / sigsys (lstat, readlink, rename, unlink)
 * ========================================================================= */

int vnet_is_shadow_socket(const char *host_path, char *out_vpath, size_t out_vpath_sz) {
    if (!host_path ||
        !(g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) ||
        g_state.cfg.sock_dir[0] == '\0') {
        return 0;
    }

    char linkbuf[160];
    long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                         (long)(uintptr_t)linkbuf, (long)(sizeof(linkbuf) - 1U), 0, 0);
    if (n <= 0 || n >= (long)(sizeof(linkbuf) - 1U)) {
        return 0;
    }
    linkbuf[n] = '\0';

    if (!vnet_path_is_shadow_file(linkbuf)) {
        return 0;
    }

    if (out_vpath != NULL && out_vpath_sz > 0U) {
        if (!vnet_read_vp_sidecar(linkbuf, out_vpath, out_vpath_sz)) {
            if (!vnet_lookup_unix_cache(-1, linkbuf, out_vpath, out_vpath_sz)) {
                if (vfs_host_to_virtual(host_path, out_vpath, out_vpath_sz) != 0) {
                    u_strcpy_safe(out_vpath, out_vpath_sz, host_path);
                }
            }
        }
    }
    return 1;
}

void vnet_on_rename_shadow(
    const char *old_host,
    const char *old_vpath,
    const char *new_host,
    const char *new_vpath
) {
    (void)old_host;
    (void)old_vpath;
    if (!new_host ||
        !(g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) ||
        g_state.cfg.sock_dir[0] == '\0') {
        return;
    }

    char old_shadow[128];
    long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)new_host,
                         (long)(uintptr_t)old_shadow, (long)(sizeof(old_shadow) - 1U), 0, 0);
    if (n <= 0 || n >= (long)(sizeof(old_shadow) - 1U)) {
        return;
    }
    old_shadow[n] = '\0';
    if (!vnet_path_is_shadow_file(old_shadow)) {
        return;
    }

    const char *eff_vpath = (new_vpath && new_vpath[0] != '\0') ? new_vpath : "";
    size_t new_hlen = u_strlen(new_host);

    if (new_hlen < 100U) {
        /* Long (>100B) shadow socket renamed to a short (<100B) path:
         * move the real socket inode directly onto new_host and unlink old .vp
         * so ZERO shadow .sock/.vp files are leaked in sock_dir! */
        long rr = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)old_shadow,
                              U_AT_FDCWD, (long)(uintptr_t)new_host, 0, 0);
        if (rr == 0) {
            char old_vp[160];
            if (vnet_build_vp_path(old_shadow, old_vp, sizeof(old_vp)) == 0) {
                raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)old_vp, 0, 0, 0, 0);
            }
            if (eff_vpath[0] != '\0') {
                vnet_update_unix_cache_rename(old_shadow, old_shadow, eff_vpath);
            }
            return;
        }
        /* Cross-FS (-EXDEV) fallback: keep symlink & update .vp; vnet_pre_unlink_shadow()
         * will clean up BOTH old_shadow and old_vp on unlink() regardless of strlen! */
    } else {
        char new_shadow[128];
        if (vnet_build_shadow_path(new_host, new_shadow, sizeof(new_shadow)) > 0 &&
            u_strcmp(old_shadow, new_shadow) != 0) {
            /* Rename backing shadow socket so subsequent hash lookups & unlinks match new_host. */
            long rr = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)old_shadow,
                                  U_AT_FDCWD, (long)(uintptr_t)new_shadow, 0, 0);
            if (rr == 0) {
                char old_vp[160];
                if (vnet_build_vp_path(old_shadow, old_vp, sizeof(old_vp)) == 0) {
                    raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)old_vp, 0, 0, 0, 0);
                }
                if (eff_vpath[0] != '\0') {
                    vnet_write_vp_sidecar(new_shadow, eff_vpath);
                }
                /* Re-point symlink at new_host to new_shadow. */
                raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)new_host, 0, 0, 0, 0);
                raw_syscall(U_NR_symlinkat, (long)(uintptr_t)new_shadow,
                            U_AT_FDCWD, (long)(uintptr_t)new_host, 0, 0, 0);
                vnet_update_unix_cache_rename(old_shadow, new_shadow, eff_vpath);
                return;
            }
        }
    }

    if (eff_vpath[0] != '\0') {
        vnet_write_vp_sidecar(old_shadow, eff_vpath);
        vnet_update_unix_cache_rename(old_shadow, old_shadow, eff_vpath);
    }
}

/* Atomically swap/update g_unix_recs entries for two exchanged shadow sockets. */
static void vnet_exchange_unix_cache(
    const char *old_s_a, const char *new_s_a, const char *vpath_a,
    const char *old_s_b, const char *new_s_b, const char *vpath_b
) {
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vnet_lock, &saved_mask);
    for (int i = 0; i < VNET_UNIX_CACHE; i++) {
        if (!g_unix_recs[i].in_use) {
            continue;
        }
        if (old_s_a && u_strcmp(g_unix_recs[i].shadow_path, old_s_a) == 0) {
            if (new_s_a && new_s_a[0] != '\0') {
                u_strcpy_safe(g_unix_recs[i].shadow_path,
                              sizeof(g_unix_recs[i].shadow_path), new_s_a);
            }
            if (vpath_a && vpath_a[0] != '\0') {
                u_strcpy_safe(g_unix_recs[i].vpath, sizeof(g_unix_recs[i].vpath), vpath_a);
            }
        } else if (old_s_b && u_strcmp(g_unix_recs[i].shadow_path, old_s_b) == 0) {
            if (new_s_b && new_s_b[0] != '\0') {
                u_strcpy_safe(g_unix_recs[i].shadow_path,
                              sizeof(g_unix_recs[i].shadow_path), new_s_b);
            }
            if (vpath_b && vpath_b[0] != '\0') {
                u_strcpy_safe(g_unix_recs[i].vpath, sizeof(g_unix_recs[i].vpath), vpath_b);
            }
        }
    }
    u_pid_spin_unlock_sig(&g_vnet_lock, saved_mask);
}

static volatile uint32_t g_vnet_ex_seq = 0U;

/* Build a unique temporary shadow socket path inside sock_dir: "<sock_dir>/.x<tid>_<seq>.sock". */
static __attribute__((noinline)) int vnet_build_tmp_shadow(char *out, size_t out_sz) {
    size_t dlen = u_strlen(g_state.cfg.sock_dir);
    while (dlen > 1U && g_state.cfg.sock_dir[dlen - 1U] == '/') {
        dlen--;
    }
    if (dlen == 0U) {
        return -1;
    }
    char tid_s[16];
    char seq_s[16];
    u_fmt_uint(u_host_tid(), tid_s, sizeof(tid_s));
    u_fmt_uint(u_atomic_inc_u32(&g_vnet_ex_seq), seq_s, sizeof(seq_s));
    size_t tid_len = u_strlen(tid_s);
    size_t seq_len = u_strlen(seq_s);
    /* Enforce strict < 108U (sizeof(sun_path)) + out_sz bound. */
    size_t total = dlen + 3U + tid_len + 1U + seq_len + 5U;
    if (total >= 108U || total >= out_sz) {
        return -1;
    }
    u_memcpy(out, g_state.cfg.sock_dir, dlen);
    size_t pos = dlen;
    u_memcpy(out + pos, "/.x", 3U);
    pos += 3U;
    u_memcpy(out + pos, tid_s, tid_len);
    pos += tid_len;
    out[pos++] = '_';
    u_memcpy(out + pos, seq_s, seq_len);
    pos += seq_len;
    u_memcpy(out + pos, ".sock", 6U);
    return 0;
}

/*
 * Update BOTH directions after renameat2(host_a, host_b, RENAME_EXCHANGE) == 0.
 * Uses ulexec_acquire_scratch() so stack frame stays <= 256B under SIGSYS altstack budget.
 * Safely swaps shadow backing files (never clobbering either live socket, including cross-FS
 * -EXDEV short<->long exchanges via unique temp name inside sock_dir), updates BOTH symlinks,
 * BOTH .vp sidecars, and the in-process g_unix_recs cache.
 */
__attribute__((noinline)) void vnet_on_exchange_shadow(
    const char *host_a,
    const char *vpath_a,
    const char *host_b,
    const char *vpath_b
) {
    if (!host_a || !host_b ||
        !(g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) ||
        g_state.cfg.sock_dir[0] == '\0' ||
        u_strcmp(host_a, host_b) == 0) {
        return;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return;
    }

    char *s_at_a = sc->path_a;
    char *s_at_b = sc->path_a + 256;
    char *want_a = sc->path_a + 512;
    char *want_b = sc->path_a + 768;
    char *tmp_s  = sc->path_a + 1024;
    char *tmp_vp = sc->path_a + 1280;

    int a_is_shadow = 0;
    int b_is_shadow = 0;

    long na = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)host_a,
                          (long)(uintptr_t)s_at_a, 255L, 0, 0);
    if (na > 0 && na < 255L) {
        s_at_a[na] = '\0';
        a_is_shadow = vnet_path_is_shadow_file(s_at_a);
    }

    long nb = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)host_b,
                          (long)(uintptr_t)s_at_b, 255L, 0, 0);
    if (nb > 0 && nb < 255L) {
        s_at_b[nb] = '\0';
        b_is_shadow = vnet_path_is_shadow_file(s_at_b);
    }

    if (!a_is_shadow && !b_is_shadow) {
        ulexec_release_scratch(sc);
        return;
    }
    if (!a_is_shadow) {
        ulexec_release_scratch(sc);
        vnet_on_rename_shadow(host_a, vpath_a, host_b, vpath_b);
        return;
    }
    if (!b_is_shadow) {
        ulexec_release_scratch(sc);
        vnet_on_rename_shadow(host_b, vpath_b, host_a, vpath_a);
        return;
    }

    const char *eff_va = (vpath_a && vpath_a[0] != '\0') ? vpath_a : "";
    const char *eff_vb = (vpath_b && vpath_b[0] != '\0') ? vpath_b : "";
    int a_short = (u_strlen(host_a) < 100U) ? 1 : 0;
    int b_short = (u_strlen(host_b) < 100U) ? 1 : 0;

    /* Both < 100B: neither renames inside sock_dir, so no collision is possible. */
    if (a_short && b_short) {
        ulexec_release_scratch(sc);
        vnet_on_rename_shadow(host_b, vpath_b, host_a, vpath_a);
        vnet_on_rename_shadow(host_a, vpath_a, host_b, vpath_b);
        return;
    }

    /* Mixed short (< 100B) <-> long (>= 100B): try materializing the short side first;
     * on cross-FS -EXDEV, move the surviving short shadow to a unique temp name inside
     * sock_dir before renaming the long side so neither socket is ever clobbered! */
    if (a_short || b_short) {
        const char *short_h = a_short ? host_a : host_b;
        const char *short_v = a_short ? eff_va : eff_vb;
        char       *s_short = a_short ? s_at_a : s_at_b;
        const char *long_h  = a_short ? host_b : host_a;
        const char *long_v  = a_short ? eff_vb : eff_va;
        char       *s_long  = a_short ? s_at_b : s_at_a;

        long rr = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)s_short,
                              U_AT_FDCWD, (long)(uintptr_t)short_h, 0, 0);
        if (rr == 0) {
            if (vnet_build_vp_path(s_short, tmp_vp, 256U) == 0) {
                raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_vp, 0, 0, 0, 0);
            }
            if (short_v[0] != '\0') {
                vnet_update_unix_cache_rename(s_short, s_short, short_v);
            }
            ulexec_release_scratch(sc);
            vnet_on_rename_shadow(short_h, short_v, long_h, long_v);
            return;
        }

        /* Cross-FS (-EXDEV) fallback: s_short MUST remain inside sock_dir. */
        int have_wl = (vnet_build_shadow_path(long_h, want_a, 256U) > 0);
        if (have_wl && u_strcmp(s_short, want_a) == 0 && u_strcmp(s_short, s_long) != 0) {
            /* s_short occupies want_a: vacate it to a unique tmp_s in sock_dir first! */
            if (vnet_build_tmp_shadow(tmp_s, 256U) == 0 &&
                raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)s_short,
                            U_AT_FDCWD, (long)(uintptr_t)tmp_s, 0, 0) == 0) {
                if (vnet_build_vp_path(s_short, tmp_vp, 256U) == 0) {
                    raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_vp, 0, 0, 0, 0);
                }
                raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)short_h, 0, 0, 0, 0);
                raw_syscall(U_NR_symlinkat, (long)(uintptr_t)tmp_s,
                            U_AT_FDCWD, (long)(uintptr_t)short_h, 0, 0, 0);
                if (short_v[0] != '\0') {
                    vnet_write_vp_sidecar(tmp_s, short_v);
                }
                if (raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)s_long,
                                U_AT_FDCWD, (long)(uintptr_t)want_a, 0, 0) == 0) {
                    if (vnet_build_vp_path(s_long, tmp_vp, 256U) == 0) {
                        raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_vp, 0, 0, 0, 0);
                    }
                    raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)long_h, 0, 0, 0, 0);
                    raw_syscall(U_NR_symlinkat, (long)(uintptr_t)want_a,
                                U_AT_FDCWD, (long)(uintptr_t)long_h, 0, 0, 0);
                    if (long_v[0] != '\0') {
                        vnet_write_vp_sidecar(want_a, long_v);
                    }
                    vnet_exchange_unix_cache(s_short, tmp_s, short_v, s_long, want_a, long_v);
                } else {
                    if (long_v[0] != '\0') {
                        vnet_write_vp_sidecar(s_long, long_v);
                    }
                    vnet_exchange_unix_cache(s_short, tmp_s, short_v, s_long, s_long, long_v);
                }
                ulexec_release_scratch(sc);
                return;
            }
            /* Could not vacate s_short: keep both in place rather than clobbering s_short. */
            if (short_v[0] != '\0') vnet_write_vp_sidecar(s_short, short_v);
            if (long_v[0] != '\0') vnet_write_vp_sidecar(s_long, long_v);
            vnet_exchange_unix_cache(s_short, s_short, short_v, s_long, s_long, long_v);
            ulexec_release_scratch(sc);
            return;
        }

        /* No collision between s_short and want_a: keep s_short, safely move s_long -> want_a. */
        if (short_v[0] != '\0') {
            vnet_write_vp_sidecar(s_short, short_v);
        }
        if (have_wl && u_strcmp(s_long, want_a) != 0 &&
            raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)s_long,
                        U_AT_FDCWD, (long)(uintptr_t)want_a, 0, 0) == 0) {
            if (vnet_build_vp_path(s_long, tmp_vp, 256U) == 0) {
                raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_vp, 0, 0, 0, 0);
            }
            raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)long_h, 0, 0, 0, 0);
            raw_syscall(U_NR_symlinkat, (long)(uintptr_t)want_a,
                        U_AT_FDCWD, (long)(uintptr_t)long_h, 0, 0, 0);
            if (long_v[0] != '\0') {
                vnet_write_vp_sidecar(want_a, long_v);
            }
            vnet_exchange_unix_cache(s_short, s_short, short_v, s_long, want_a, long_v);
        } else {
            if (long_v[0] != '\0') {
                vnet_write_vp_sidecar(s_long, long_v);
            }
            vnet_exchange_unix_cache(s_short, s_short, short_v, s_long, s_long, long_v);
        }
        ulexec_release_scratch(sc);
        return;
    }

    /* Both host_a and host_b are >= 100B shadow sockets. */
    int have_wa = (vnet_build_shadow_path(host_a, want_a, 256U) > 0);
    int have_wb = (vnet_build_shadow_path(host_b, want_b, 256U) > 0);

    if (have_wa && have_wb && u_strcmp(s_at_a, s_at_b) != 0 &&
        u_strcmp(s_at_a, want_b) == 0 && u_strcmp(s_at_b, want_a) == 0) {
        /* Standard case: swap shadow files in place via RENAME_EXCHANGE (or 3-way temp). */
        long xr = raw_syscall(U_NR_renameat2, U_AT_FDCWD, (long)(uintptr_t)s_at_a,
                              U_AT_FDCWD, (long)(uintptr_t)s_at_b,
                              (long)U_RENAME_EXCHANGE, 0);
        if (xr != 0 && vnet_build_tmp_shadow(tmp_s, 256U) == 0) {
            if (raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)s_at_a,
                            U_AT_FDCWD, (long)(uintptr_t)tmp_s, 0, 0) == 0) {
                if (raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)s_at_b,
                                U_AT_FDCWD, (long)(uintptr_t)want_b, 0, 0) == 0 &&
                    raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)tmp_s,
                                U_AT_FDCWD, (long)(uintptr_t)want_a, 0, 0) == 0) {
                    xr = 0;
                } else {
                    /* Best-effort rollback on partial failure. */
                    raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)tmp_s,
                                U_AT_FDCWD, (long)(uintptr_t)s_at_a, 0, 0);
                }
            }
        }

        if (xr == 0) {
            /* Re-point symlinks host_a -> want_a and host_b -> want_b. */
            raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)host_a, 0, 0, 0, 0);
            raw_syscall(U_NR_symlinkat, (long)(uintptr_t)want_a,
                        U_AT_FDCWD, (long)(uintptr_t)host_a, 0, 0, 0);
            raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)host_b, 0, 0, 0, 0);
            raw_syscall(U_NR_symlinkat, (long)(uintptr_t)want_b,
                        U_AT_FDCWD, (long)(uintptr_t)host_b, 0, 0, 0);

            if (eff_va[0] != '\0') vnet_write_vp_sidecar(want_a, eff_va);
            if (eff_vb[0] != '\0') vnet_write_vp_sidecar(want_b, eff_vb);
            vnet_exchange_unix_cache(s_at_a, want_a, eff_va, s_at_b, want_b, eff_vb);
            ulexec_release_scratch(sc);
            return;
        }
    }

    /* General / fallback case: keep existing shadow files in place (symlinks at host_a
     * and host_b already point to s_at_a and s_at_b respectively) and update BOTH .vp
     * sidecars and cache so both reflect their exchanged virtual paths. */
    if (eff_va[0] != '\0') vnet_write_vp_sidecar(s_at_a, eff_va);
    if (eff_vb[0] != '\0') vnet_write_vp_sidecar(s_at_b, eff_vb);
    vnet_exchange_unix_cache(s_at_a, s_at_a, eff_va, s_at_b, s_at_b, eff_vb);
    ulexec_release_scratch(sc);
}

/* Call BEFORE unlinkat(host_path) to capture any shadow socket target regardless
 * of whether host_path is >= 100B or < 100B (e.g. after long->short rename). */
int vnet_pre_unlink_shadow(const char *host_path, char *out_shadow, size_t out_sz) {
    if (!host_path || !out_shadow || out_sz == 0U ||
        !(g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) ||
        g_state.cfg.sock_dir[0] == '\0') {
        if (out_shadow && out_sz > 0U) out_shadow[0] = '\0';
        return 0;
    }

    char linkbuf[160];
    long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                         (long)(uintptr_t)linkbuf, (long)(sizeof(linkbuf) - 1U), 0, 0);
    if (n > 0 && n < (long)(sizeof(linkbuf) - 1U)) {
        linkbuf[n] = '\0';
        if (vnet_path_is_shadow_file(linkbuf)) {
            u_strcpy_safe(out_shadow, out_sz, linkbuf);
            return 1;
        }
    }
    out_shadow[0] = '\0';
    return 0;
}

void vnet_cleanup_shadow_file(const char *shadow_path) {
    if (!shadow_path || shadow_path[0] == '\0' || !vnet_path_is_shadow_file(shadow_path)) {
        return;
    }
    raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)shadow_path, 0, 0, 0, 0);
    char vp_path[160];
    if (vnet_build_vp_path(shadow_path, vp_path, sizeof(vp_path)) == 0) {
        raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)vp_path, 0, 0, 0, 0);
    }
    vnet_evict_unix_cache_shadow(shadow_path);
}

void vnet_unlink_unix_shadow(const char *host_path) {
    if (!host_path ||
        !(g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) ||
        g_state.cfg.sock_dir[0] == '\0') {
        return;
    }
    if (u_strlen(host_path) < 100U) {
        return;
    }

    char short_path[160];
    if (vnet_build_shadow_path(host_path, short_path, sizeof(short_path)) > 0) {
        vnet_cleanup_shadow_file(short_path);
    }
}

int vnet_collect_internal_vmas(ulexec_vma_range_t *out, int cap) {
    if (!out || cap <= 0) {
        return 0;
    }
    vnet_shm_table_t *tbl = g_vnet_shm_tbl;
    if (!tbl) {
        return 0;
    }
    size_t pg = g_state.page_size ? g_state.page_size : 4096U;
    size_t map_sz = (sizeof(vnet_shm_table_t) + pg - 1U) & ~(pg - 1U);
    out[0].start = (uintptr_t)tbl;
    out[0].end   = (uintptr_t)tbl + map_sz;
    return 1;
}
