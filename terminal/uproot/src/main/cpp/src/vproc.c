/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/* =========================================================================
 * vproc.c - Virtual /proc & /sys Synthesizer (Phase 1, P1-06 + Audit v2)
 *
 * Freestanding AArch64/x86_64/ARMv7 (-nostdlib -ffreestanding -fno-builtin).
 * Zero libc calls. Async-signal-safe and tiny-stack-safe (< 512B stack frame)
 * for SIGSYS usage.
 * ========================================================================= */

#include "ulexec.h"

#define U_MFD_CLOEXEC      1U
#define U_CLOCK_REALTIME   0L
#define U_CLOCK_MONOTONIC  1L
#define U_CLOCK_BOOTTIME   7L

#ifndef U_O_DIRECTORY
#if defined(__x86_64__)
#define U_O_DIRECTORY      0200000
#else
#define U_O_DIRECTORY      040000
#endif
#endif

#define U_O_ACCMODE        3
#define U_F_OK             0
#define U_X_OK             1
#define U_W_OK             2
#define U_R_OK             4

#ifndef U_S_IFMT
#define U_S_IFMT           0170000U
#endif
#define U_S_IFREG          0100000U
#define U_S_IFDIR          0040000U
#ifndef U_S_IFCHR
#define U_S_IFCHR          0020000U
#endif
#ifndef U_S_IFLNK
#define U_S_IFLNK          0120000U
#endif

typedef struct u_stat vproc_stat_t;

typedef enum {
    VPROC_NONE = 0,
    VPROC_SELF_CMDLINE,
    VPROC_SELF_AUXV,
    VPROC_SELF_MAPS,
    VPROC_SELF_STATUS,
    VPROC_SELF_CGROUP,
    VPROC_SELF_MOUNTINFO,
    VPROC_SELF_MOUNTS,
    VPROC_SELF_MOUNTSTATS,
    VPROC_SELF_ENVIRON,
    VPROC_SELF_LIMITS,
    VPROC_SELF_FD_DIR,
    VPROC_SELF_UID_MAP,
    VPROC_SELF_GID_MAP,
    VPROC_SELF_SETGROUPS,
    VPROC_SELF_NS_DIR,
    VPROC_SELF_NS_FD,
    VPROC_PROC_STAT,
    VPROC_PROC_UPTIME,
    VPROC_PROC_LOADAVG,
    VPROC_PROC_NET_TCP,
    VPROC_PROC_NET_DEV,
    VPROC_PROC_FILESYSTEMS,
    VPROC_PROC_DISKSTATS,
    VPROC_PROC_PID_MAX,
    VPROC_SYS_OVERFLOW_UID,
    VPROC_SYS_OVERFLOW_GID,
    VPROC_SYS_UNPRIV_USERNS,
    VPROC_SYS_MAX_USER_NS,
    VPROC_SYS_PTRACE_SCOPE,
    VPROC_SYS_INOTIFY_WATCHES,
    VPROC_SYS_CPU_ONLINE,
    VPROC_SYS_CPU_PRESENT,
    VPROC_SYS_CPU_POSSIBLE,
    VPROC_CGROUP_DIR,
    VPROC_CGROUP_CONTROLLERS,
    VPROC_CGROUP_MEM_MAX,
    VPROC_CGROUP_MEM_CUR,
    VPROC_CGROUP_CPU_MAX,
    VPROC_CGROUP_PIDS_MAX,
    VPROC_CGROUP_MEM_DIR,
    VPROC_CGROUP_MEM_V1_LIMIT,
    VPROC_CGROUP_CPU_DIR,
    VPROC_CGROUP_CPU_V1_QUOTA,
    VPROC_CGROUP_CPU_V1_PERIOD,
    VPROC_CGROUP_PIDS_DIR,
    VPROC_CGROUP_PIDS_V1_MAX,
    VPROC_DEV_DIR,
    VPROC_DEV_PTS_DIR,
    VPROC_DEV_FULL,
    VPROC_SYS_DIR,
    VPROC_SYS_BUS_DIR,
    VPROC_SYS_BUS_PCI_DIR,
    VPROC_SYS_BUS_PCI_DEVICES_DIR,
    VPROC_SYS_CLASS_DIR,
    VPROC_SYS_CLASS_THERMAL_DIR,
    VPROC_SYS_CLASS_HWMON_DIR,
    VPROC_SYS_CLASS_POWER_SUPPLY_DIR,
    VPROC_SYS_DEVICES_DIR,
    VPROC_SYS_DEVICES_SYSTEM_DIR,
    VPROC_SYS_DEVICES_VIRTUAL_DIR,
    VPROC_SYS_DEVICES_VIRTUAL_THERMAL_DIR,
    VPROC_SYS_CLASS_NET_DIR,
    VPROC_SYS_BLOCK_DIR,
    VPROC_SYS_NET_STAT_ZERO,
    VPROC_SYS_NET_ADDR,
    VPROC_SYS_BLOCK_STAT,
    VPROC_PROC_BUS_PCI_DEVICES,
    VPROC_PROC_MEMINFO,
    VPROC_PROC_CPUINFO,
    VPROC_OOM_SCORE_ADJ,
    VPROC_OOM_ADJ,
    /* Phase 6.5: Zero-Config GPU In-Memory VFS Overlay (active only when --gpu set) */
    VPROC_GPU_GLVND_DIR,
    VPROC_GPU_EGL_VENDOR_DIR,
    VPROC_GPU_EGL_JSON,
    VPROC_GPU_VK_DIR,
    VPROC_GPU_VK_ICD_DIR,
    VPROC_GPU_VK_JSON,
    VPROC_GPU_LIB_DIR,
    /* Phase 7 Endgame: Virtual /dev/dri & /sys PCI/DRM directories (active only when gpu_enabled & 4) */
    VPROC_VDRM_DEV_DRI_DIR,
    VPROC_VDRM_SYS_DEV_DIR,
    VPROC_VDRM_SYS_DEV_CHAR_DIR,
    VPROC_VDRM_SYS_CLASS_DRM_DIR,
    VPROC_VDRM_SYS_PCI_BUS_DIR,
    VPROC_VDRM_SYS_PCI_ROOT_DIR,
    VPROC_VDRM_SYS_PCI_DEV_DIR,
    VPROC_VDRM_SYS_PCI_DRM_DIR,
    VPROC_VDRM_SYS_PCI_REND_DIR
} vproc_kind_t;

static const char k_gpu_egl_json[] =
    "{\"file_format_version\":\"1.0.0\",\"ICD\":{\"library_path\":\"/usr/lib/.uproot/libEGL_uproot.so.0\"}}\n";
static const char k_gpu_vk_json[] =
    "{\"file_format_version\":\"1.0.0\",\"ICD\":{\"library_path\":\"/usr/lib/.uproot/libvulkan_uproot.so\",\"api_version\":\"1.3.0\"}}\n";

/* NUL-separated guest argv stored for /proc/self/cmdline virtualization. */
static char   g_guest_cmdline[4096];
static size_t g_guest_cmdline_len = 0;

/* NUL-separated guest envp stored for /proc/self/environ virtualization
 * across in-place uexecve() (where original kernel [stack] VMA is unmapped).
 * Uses a fast 64 KiB static buffer for normal environments and dynamically
 * mmaps an exact page-rounded buffer when sanitized env exceeds 64 KiB. */
#define VPROC_ENVIRON_STATIC_CAP 65536U
#define VPROC_ENVIRON_MAX_CAP    (4U * 1024U * 1024U)
static char    g_guest_environ[VPROC_ENVIRON_STATIC_CAP];
static char   *g_guest_environ_ptr    = g_guest_environ;
static char   *g_guest_environ_dyn    = NULL;
static size_t  g_guest_environ_dyn_sz = 0U;
static size_t  g_guest_environ_len    = 0U;
static uint8_t g_guest_environ_valid  = 0U;

/* Guest auxv table stored for /proc/self/auxv virtualization. */
static uint8_t g_guest_auxv[512];
static size_t  g_guest_auxv_len = 0;

/* Cached CPU count parsed from /sys/devices/system/cpu/online (0 = uncached). */
static int g_cached_ncpus = 0;

/* Cached host MemTotal in bytes parsed from /proc/meminfo (0 = uncached). */
static uint64_t g_cached_host_mem_bytes = 0ULL;

/* Virtual dirfd & /dev/full tracking table (persisted via ULEXEC_ENV_CG_FDS). */
#define VPROC_CG_DIR_SLOTS 32

typedef struct {
    int          in_use;
    int          fd;
    int          is_opath;
    int          is_writable;
    int          seekable;
    vproc_kind_t kind;
    uint64_t     st_dev;
    uint64_t     st_ino;
    int64_t      pos;
    uint64_t     ns_ino;
    uint8_t      ns_idx;
    uint32_t     oom_pid;
    uint32_t     oom_tid;
} vproc_cg_dir_t;

static vproc_cg_dir_t    g_vproc_cg_dirs[VPROC_CG_DIR_SLOTS];
static volatile uint32_t g_vproc_cg_lock  = 0U;
static volatile int      g_vproc_cg_count = 0;

static __attribute__((noinline)) void vproc_reap_stale_cg_dirs(void);

static int64_t vproc_fd_lseek_raw(int fd, int64_t offset, int whence) {
#if defined(__arm__)
    int64_t res = 0;
    long r = raw_syscall(U_NR__llseek, (long)fd,
                         (long)(uint32_t)((uint64_t)offset >> 32),
                         (long)(uint32_t)offset,
                         (long)(uintptr_t)&res, (long)whence, 0);
    return (r < 0) ? (int64_t)r : res;
#else
    return (int64_t)raw_syscall(U_NR_lseek, (long)fd, (long)offset, (long)whence, 0, 0, 0);
#endif
}

static long vproc_relocate_cg_fd(long fd, int cloexec) {
    if (ulexec_is_cg_fd((int)fd)) {
        return fd;
    }
    long fcmd = cloexec ? U_F_DUPFD_CLOEXEC : U_F_DUPFD;
    if (g_state.fd_band_high) {
        long rfd = raw_syscall(U_NR_fcntl, fd, fcmd, (long)ULEXEC_CG_LO_BASE, 0, 0, 0);
        if (rfd >= (long)ULEXEC_CG_LO_BASE && rfd <= (long)ULEXEC_CG_LO_END) {
            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            return rfd;
        }
        if (rfd >= 0) {
            raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
        }
    }
    long rfd = raw_syscall(U_NR_fcntl, fd, fcmd, (long)ULEXEC_CG_FD_BASE, 0, 0, 0);
    if (rfd >= (long)ULEXEC_CG_FD_BASE && rfd <= (long)ULEXEC_CG_FD_END) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return rfd;
    }
    if (rfd >= 0) {
        raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
    }
    return fd;
}

void vproc_set_guest_auxv(const void *buf, size_t len) {
    g_guest_auxv_len = 0;
    if (buf == NULL || len == 0U) {
        return;
    }
    if (len > sizeof(g_guest_auxv)) {
        len = sizeof(g_guest_auxv);
    }
    u_memcpy(g_guest_auxv, buf, len);
    g_guest_auxv_len = len;
}

void vproc_set_guest_cmdline(int argc, char *const *argv) {
    g_guest_cmdline_len = 0;
    if (argc <= 0 || argv == NULL) {
        return;
    }

    size_t pos = 0;
    const size_t cap = sizeof(g_guest_cmdline);

    for (int i = 0; i < argc; i++) {
        const char *arg = argv[i];
        if (arg == NULL) {
            break;
        }
        size_t len = u_strlen(arg);
        if (pos + len + 1U <= cap) {
            if (len > 0) {
                u_memcpy(g_guest_cmdline + pos, arg, len);
                pos += len;
            }
            g_guest_cmdline[pos++] = '\0';
        } else {
            if (pos < cap) {
                size_t avail = cap - pos - 1U;
                if (avail > 0) {
                    u_memcpy(g_guest_cmdline + pos, arg, avail);
                    pos += avail;
                }
                g_guest_cmdline[pos++] = '\0';
            }
            break;
        }
    }

    g_guest_cmdline_len = pos;
}

int vproc_collect_internal_vmas(ulexec_vma_range_t *out, int cap) {
    if (!out || cap <= 0 || g_guest_environ_dyn == NULL || g_guest_environ_dyn_sz == 0U) {
        return 0;
    }
    out[0].start = (uintptr_t)g_guest_environ_dyn;
    out[0].end   = (uintptr_t)g_guest_environ_dyn + g_guest_environ_dyn_sz;
    return 1;
}

__attribute__((noinline)) void vproc_set_guest_environ(char *const *envp) {
    if (g_guest_environ_dyn != NULL && g_guest_environ_dyn_sz > 0U) {
        raw_syscall(U_NR_munmap, (long)(uintptr_t)g_guest_environ_dyn,
                    (long)g_guest_environ_dyn_sz, 0, 0, 0, 0);
        g_guest_environ_dyn    = NULL;
        g_guest_environ_dyn_sz = 0U;
    }
    g_guest_environ_ptr   = g_guest_environ;
    g_guest_environ_len   = 0U;
    g_guest_environ_valid = 1U;
    if (envp == NULL) {
        return;
    }

    size_t total_need = 0U;
    for (size_t i = 0U; envp[i] != NULL; i++) {
        const char *e = envp[i];
        if (u_strncmp(e, "_TDOCKER_", 9U) == 0) {
            continue;
        }
        size_t len = u_strlen(e);
        if (len < VPROC_ENVIRON_MAX_CAP &&
            total_need <= VPROC_ENVIRON_MAX_CAP - len - 1U) {
            total_need += len + 1U;
        }
    }

    char  *dst = g_guest_environ;
    size_t cap = sizeof(g_guest_environ);
    if (total_need > sizeof(g_guest_environ)) {
        size_t pg = g_state.page_size ? g_state.page_size : 4096U;
        size_t alloc_sz = (total_need + pg - 1U) & ~(pg - 1U);
        if (alloc_sz >= total_need) {
            long mr = u_sys_mmap(0, alloc_sz, U_PROT_READ | U_PROT_WRITE,
                                 U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
            if ((uintptr_t)mr < (uintptr_t)(-4095L)) {
                g_guest_environ_dyn    = (char *)(uintptr_t)mr;
                g_guest_environ_dyn_sz = alloc_sz;
                g_guest_environ_ptr    = g_guest_environ_dyn;
                dst = g_guest_environ_dyn;
                cap = alloc_sz;
            }
        }
    }

    size_t pos = 0U;
    for (size_t i = 0U; envp[i] != NULL; i++) {
        const char *e = envp[i];
        if (u_strncmp(e, "_TDOCKER_", 9U) == 0) {
            continue;
        }
        size_t len = u_strlen(e);
        if (len < cap && pos <= cap - len - 1U) {
            if (len > 0U) {
                u_memcpy(dst + pos, e, len);
                pos += len;
            }
            dst[pos++] = '\0';
        } else {
            continue;
        }
    }
    g_guest_environ_len = pos;
}

/* =========================================================================
 * Tiny-Stack Formatting & Memfd Helpers
 * ========================================================================= */

static void buf_append_bytes(char *buf, size_t cap, size_t *pos,
                             const char *data, size_t len) {
    if (*pos >= cap || len == 0) {
        return;
    }
    size_t avail = cap - *pos;
    size_t n = (len < avail) ? len : avail;
    u_memcpy(buf + *pos, data, n);
    *pos += n;
}

static void buf_append_str(char *buf, size_t cap, size_t *pos, const char *s) {
    buf_append_bytes(buf, cap, pos, s, u_strlen(s));
}

static void buf_append_u64(char *buf, size_t cap, size_t *pos, uint64_t val) {
    char tmp[24];
    size_t n = 0;
    if (val == 0) {
        tmp[n++] = '0';
    } else {
        while (val > 0 && n < sizeof(tmp)) {
            tmp[n++] = (char)('0' + (val % 10ULL));
            val /= 10ULL;
        }
    }
    while (n > 0 && *pos < cap) {
        buf[(*pos)++] = tmp[--n];
    }
}

static void buf_append_2digits(char *buf, size_t cap, size_t *pos, uint64_t val) {
    char d[2];
    val %= 100ULL;
    d[0] = (char)('0' + (val / 10ULL));
    d[1] = (char)('0' + (val % 10ULL));
    buf_append_bytes(buf, cap, pos, d, 2);
}

static void buf_append_hex16(char *buf, size_t cap, size_t *pos, uint64_t val) {
    static const char k_hex[] = "0123456789abcdef";
    char hex[16];
    for (int i = 15; i >= 0; i--) {
        hex[i] = k_hex[val & 0xfULL];
        val >>= 4;
    }
    buf_append_bytes(buf, cap, pos, hex, 16U);
}

static volatile uint32_t s_vproc_memfd_blocked        = 0U;
static volatile uint32_t s_vproc_memfd_reopen_blocked = 0U;
static volatile uint32_t s_vproc_tmp_seq              = 0U;

static long write_all_fd(long fd, const char *data, size_t len) {
    size_t off = 0;
    while (off < len) {
        long w = raw_syscall(U_NR_write, fd, (long)(uintptr_t)(data + off),
                             (long)(len - off), 0, 0, 0);
        if (w > 0) {
            off += (size_t)w;
        } else if (w == -U_EINTR) {
            continue;
        } else {
            return (w < 0) ? w : -U_EAGAIN;
        }
    }
    return 0;
}

static long write_and_rewind_fd(long fd, const char *data, size_t len) {
    long wr = write_all_fd(fd, data, len);
    if (wr < 0) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return wr;
    }

    long lr = raw_syscall(U_NR_lseek, fd, 0, U_SEEK_SET, 0, 0, 0);
    if (lr < 0) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return lr;
    }

    return fd;
}

/* Fallback for Linux 3.5 - 3.16 (no memfd_create) or strict SELinux blocking memfd:
 * creates an empty unlinked private temp file named /.tdmemfd_vp_<pid>_<seq>
 * (masked by sigsys.c maybe_mask_memfd_readlink) without consuming a scratch slot. */
static __attribute__((noinline))
long create_unlinked_tmp_empty(int flags) {
    char tmp_path[256];
    char rtmp_dir[256];
    const char *bases[5];
    size_t nbases = 0;

    if (g_state.cfg.shm_dir[0] == '/') {
        bases[nbases++] = g_state.cfg.shm_dir;
    }
    if (g_state.cfg.sock_dir[0] == '/') {
        bases[nbases++] = g_state.cfg.sock_dir;
    }
    bases[nbases++] = "/data/data/com.termux/files/usr/tmp";
    bases[nbases++] = "/tmp";
    if (g_state.cfg.rootfs[0] == '/' && g_state.rootfs_len > 0 &&
        g_state.rootfs_len + 5U < sizeof(rtmp_dir)) {
        u_memcpy(rtmp_dir, g_state.cfg.rootfs, g_state.rootfs_len);
        u_memcpy(rtmp_dir + g_state.rootfs_len, "/tmp", 5U);
        bases[nbases++] = rtmp_dir;
    }

    uint32_t pid = u_host_pid();
    long last_err = -U_ENOSYS;

    for (size_t bi = 0; bi < nbases; bi++) {
        const char *dir = bases[bi];
        size_t dlen = u_strlen(dir);
        while (dlen > 1U && dir[dlen - 1U] == '/') {
            dlen--;
        }
        if (dlen == 0U || dlen + 40U >= sizeof(tmp_path)) {
            continue;
        }
        int tried_mkdir = 0;
        for (int attempt = 0; attempt < 8; attempt++) {
            uint32_t seq = u_atomic_inc_u32(&s_vproc_tmp_seq);
            size_t pos = 0;
            buf_append_bytes(tmp_path, sizeof(tmp_path) - 1U, &pos, dir, dlen);
            buf_append_str(tmp_path, sizeof(tmp_path) - 1U, &pos, "/.tdmemfd_vp_");
            buf_append_u64(tmp_path, sizeof(tmp_path) - 1U, &pos, (uint64_t)pid);
            buf_append_bytes(tmp_path, sizeof(tmp_path) - 1U, &pos, "_", 1U);
            buf_append_u64(tmp_path, sizeof(tmp_path) - 1U, &pos, (uint64_t)seq);
            tmp_path[pos] = '\0';

            long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                                  U_O_RDWR | U_O_CREAT | U_O_EXCL | U_O_NOFOLLOW | U_O_CLOEXEC,
                                  0600, 0, 0);
            if (fd >= 0) {
                raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_path, 0, 0, 0, 0);
                if (!(flags & U_O_CLOEXEC)) {
                    raw_syscall(U_NR_fcntl, fd, U_F_SETFD, 0, 0, 0, 0);
                }
                return fd;
            }
            last_err = fd;
            if (fd == -U_EEXIST) {
                continue;
            }
            if (fd == -U_ENOENT && !tried_mkdir && dir == g_state.cfg.shm_dir) {
                tried_mkdir = 1;
                raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)dir, 0700, 0, 0, 0);
                attempt--;
                continue;
            }
            break;
        }
    }

    return last_err;
}

static __attribute__((noinline))
long vproc_copy_fd_to_fd(long src_fd, long dst_fd) {
    char buf[1024];
    uint64_t off = 0ULL;
    for (;;) {
        long n = u_sys_pread64((int)src_fd, buf, sizeof(buf), off);
        if (n == -U_EINTR) {
            continue;
        }
        if (n < 0) {
            return n;
        }
        if (n == 0) {
            return 0;
        }
        long wr = write_all_fd(dst_fd, buf, (size_t)n);
        if (wr < 0) {
            return wr;
        }
        off += (uint64_t)n;
    }
}

/* Fallback for kernels/SELinux policies (e.g., Android 4.14) where
 * openat("/proc/self/fd/<mfd>") returns -EACCES/-EPERM: creates a private
 * temp file /.tdmemfd_vp_<pid>_<seq>, populates it from data/len or copy_mfd,
 * reopens by path with exact requested flags, unlinks immediately, and verifies
 * inode identity without consuming a scratch slot. */
static __attribute__((noinline))
long vproc_create_reopened_tmp(const char *data, size_t len, long copy_mfd, int flags) {
    int cloexec = (flags & U_O_CLOEXEC) ? 1 : 0;
    long reopen_flags;
    if (flags & U_O_PATH) {
        reopen_flags = (long)U_O_PATH | (cloexec ? (long)U_O_CLOEXEC : 0L);
    } else {
        reopen_flags = (long)U_O_RDONLY | (cloexec ? (long)U_O_CLOEXEC : 0L) |
                       (long)(flags & U_O_NONBLOCK);
    }

    char tmp_path[256];
    char rtmp_dir[256];
    const char *bases[5];
    size_t nbases = 0;

    if (g_state.cfg.shm_dir[0] == '/') {
        bases[nbases++] = g_state.cfg.shm_dir;
    }
    if (g_state.cfg.sock_dir[0] == '/') {
        bases[nbases++] = g_state.cfg.sock_dir;
    }
    bases[nbases++] = "/data/data/com.termux/files/usr/tmp";
    bases[nbases++] = "/tmp";
    if (g_state.cfg.rootfs[0] == '/' && g_state.rootfs_len > 0 &&
        g_state.rootfs_len + 5U < sizeof(rtmp_dir)) {
        u_memcpy(rtmp_dir, g_state.cfg.rootfs, g_state.rootfs_len);
        u_memcpy(rtmp_dir + g_state.rootfs_len, "/tmp", 5U);
        bases[nbases++] = rtmp_dir;
    }

    uint32_t pid = u_host_pid();
    long last_err = -U_ENOSYS;

    for (size_t bi = 0; bi < nbases; bi++) {
        const char *dir = bases[bi];
        size_t dlen = u_strlen(dir);
        while (dlen > 1U && dir[dlen - 1U] == '/') {
            dlen--;
        }
        if (dlen == 0U || dlen + 40U >= sizeof(tmp_path)) {
            continue;
        }
        int tried_mkdir = 0;
        for (int attempt = 0; attempt < 8; attempt++) {
            uint32_t seq = u_atomic_inc_u32(&s_vproc_tmp_seq);
            size_t pos = 0;
            buf_append_bytes(tmp_path, sizeof(tmp_path) - 1U, &pos, dir, dlen);
            buf_append_str(tmp_path, sizeof(tmp_path) - 1U, &pos, "/.tdmemfd_vp_");
            buf_append_u64(tmp_path, sizeof(tmp_path) - 1U, &pos, (uint64_t)pid);
            buf_append_bytes(tmp_path, sizeof(tmp_path) - 1U, &pos, "_", 1U);
            buf_append_u64(tmp_path, sizeof(tmp_path) - 1U, &pos, (uint64_t)seq);
            tmp_path[pos] = '\0';

            long wfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                                   (long)(U_O_RDWR | U_O_CREAT | U_O_EXCL |
                                          U_O_NOFOLLOW | U_O_CLOEXEC),
                                   0600, 0, 0);
            if (wfd < 0) {
                last_err = wfd;
                if (wfd == -U_EEXIST) {
                    continue;
                }
                if (wfd == -U_ENOENT && !tried_mkdir && dir == g_state.cfg.shm_dir) {
                    tried_mkdir = 1;
                    raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)dir, 0700, 0, 0, 0);
                    attempt--;
                    continue;
                }
                break;
            }

            long wr = 0;
            if (len > 0U && data != NULL) {
                wr = write_all_fd(wfd, data, len);
            } else if (copy_mfd >= 0) {
                wr = vproc_copy_fd_to_fd(copy_mfd, wfd);
            }
            if (wr < 0) {
                raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_path, 0, 0, 0, 0);
                raw_syscall(U_NR_close, wfd, 0, 0, 0, 0, 0);
                last_err = wr;
                break;
            }

            long rfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                                   reopen_flags | (long)U_O_NOFOLLOW, 0, 0, 0);
            raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_path, 0, 0, 0, 0);
            if (rfd < 0) {
                raw_syscall(U_NR_close, wfd, 0, 0, 0, 0, 0);
                last_err = rfd;
                if (rfd == -U_ELOOP || rfd == -U_ENOENT) {
                    continue;
                }
                break;
            }

            vproc_stat_t wst;
            vproc_stat_t rst;
            long wsr = raw_syscall(U_NR_fstat, wfd, (long)(uintptr_t)&wst, 0, 0, 0, 0);
            long rsr = raw_syscall(U_NR_fstat, rfd, (long)(uintptr_t)&rst, 0, 0, 0, 0);
            if (rsr < 0 && (flags & U_O_PATH)) {
                rsr = raw_syscall(U_NR_newfstatat, rfd, (long)(uintptr_t)"",
                                  (long)(uintptr_t)&rst, (long)U_AT_EMPTY_PATH, 0, 0);
            }
            raw_syscall(U_NR_close, wfd, 0, 0, 0, 0, 0);
            if (wsr == 0 && rsr == 0 &&
                wst.st_dev == rst.st_dev && wst.st_ino == rst.st_ino) {
                return rfd;
            }
            raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
            last_err = -U_EACCES;
        }
    }

    return last_err;
}

static long create_empty_memfd(const char *name, int flags) {
    if (s_vproc_memfd_blocked) {
        return create_unlinked_tmp_empty(flags);
    }

    long mfd_flags = (flags & U_O_CLOEXEC) ? (long)U_MFD_CLOEXEC : 0L;
    long fd = raw_syscall(U_NR_memfd_create, (long)(uintptr_t)name, mfd_flags,
                          0, 0, 0, 0);
    if (fd < 0) {
        if (fd == -U_ENOSYS || fd == -U_EPERM || fd == -U_EACCES) {
            s_vproc_memfd_blocked = 1U;
            long fb = create_unlinked_tmp_empty(flags);
            return (fb >= 0) ? fb : fd;
        }
        return fd;
    }

    return fd;
}

static __attribute__((noinline))
long vproc_reopen_memfd_with_flags(long mfd, int flags) {
    int cloexec = (flags & U_O_CLOEXEC) ? 1 : 0;
    long reopen_flags;
    if (flags & U_O_PATH) {
        reopen_flags = (long)U_O_PATH | (cloexec ? (long)U_O_CLOEXEC : 0L);
    } else {
        reopen_flags = (long)U_O_RDONLY | (cloexec ? (long)U_O_CLOEXEC : 0L) |
                       (long)(flags & U_O_NONBLOCK);
    }

    if (u_atomic_load32_acq(&s_vproc_memfd_reopen_blocked) != 0U) {
        long fb = vproc_create_reopened_tmp(NULL, 0U, mfd, flags);
        if (fb >= 0) {
            raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
            return fb;
        }
    } else {
        char pfd[48];
        u_memcpy(pfd, "/proc/self/fd/", 14U);
        u_fmt_int((int)mfd, pfd + 14, sizeof(pfd) - 14U);

        long rfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)pfd,
                               reopen_flags, 0, 0, 0);
        if (rfd >= 0) {
            raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
            return rfd;
        }
        if (rfd == -U_EACCES || rfd == -U_EPERM) {
            u_atomic_store32_rel(&s_vproc_memfd_reopen_blocked, 1U);
            long fb = vproc_create_reopened_tmp(NULL, 0U, mfd, flags);
            if (fb >= 0) {
                raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
                return fb;
            }
        }
    }

    if (flags & U_O_PATH) {
        raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
        return raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)"/dev/null",
                           (long)U_O_RDONLY | (long)U_O_PATH |
                           (cloexec ? (long)U_O_CLOEXEC : 0L),
                           0, 0, 0);
    }

    if (!cloexec) {
        raw_syscall(U_NR_fcntl, mfd, U_F_SETFD, 0, 0, 0, 0);
    }
    if (flags & U_O_NONBLOCK) {
        raw_syscall(U_NR_fcntl, mfd, U_F_SETFL, (long)U_O_NONBLOCK, 0, 0, 0);
    }
    return mfd;
}

static long create_memfd_with_content(const char *name, const char *data,
                                      size_t len, int flags) {
    if (u_atomic_load32_acq(&s_vproc_memfd_reopen_blocked) != 0U) {
        long fb = vproc_create_reopened_tmp(data, len, -1L, flags);
        if (fb >= 0) {
            return fb;
        }
    }
    long fd = create_empty_memfd(name, flags | U_O_CLOEXEC);
    if (fd < 0) {
        return fd;
    }
    fd = write_and_rewind_fd(fd, data, len);
    if (fd < 0) {
        return fd;
    }
    return vproc_reopen_memfd_with_flags(fd, flags);
}

typedef struct {
    long   fd;
    char  *buf;
    size_t cap;
    size_t len;
    long   err;
} vproc_outbuf_t;

static void outbuf_flush(vproc_outbuf_t *ob) {
    if (ob->err < 0 || ob->len == 0U) {
        return;
    }
    long wr = write_all_fd(ob->fd, ob->buf, ob->len);
    if (wr < 0) {
        ob->err = wr;
    }
    ob->len = 0U;
}

static void outbuf_write(vproc_outbuf_t *ob, const char *data, size_t n) {
    if (ob->err < 0 || n == 0U) {
        return;
    }
    if (n > ob->cap - ob->len) {
        outbuf_flush(ob);
        if (ob->err < 0) {
            return;
        }
        if (n >= ob->cap) {
            long wr = write_all_fd(ob->fd, data, n);
            if (wr < 0) {
                ob->err = wr;
            }
            return;
        }
    }
    u_memcpy(ob->buf + ob->len, data, n);
    ob->len += n;
}

static void outbuf_write_str(vproc_outbuf_t *ob, const char *s) {
    outbuf_write(ob, s, u_strlen(s));
}

static void outbuf_write_u64(vproc_outbuf_t *ob, uint64_t val) {
    char tmp[24];
    size_t pos = 0;
    buf_append_u64(tmp, sizeof(tmp), &pos, val);
    outbuf_write(ob, tmp, pos);
}

static long try_host_open(const char *host_path, int flags) {
    return raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                       (long)flags, 0, 0, 0);
}

static int64_t vproc_now_sec(void) {
    u_timespec_t ts;
    ts.tv_sec = 0;
    ts.tv_nsec = 0;
    if (raw_syscall(U_NR_clock_gettime, U_CLOCK_REALTIME,
                    (long)(uintptr_t)&ts, 0, 0, 0, 0) == 0) {
        return (int64_t)ts.tv_sec;
    }
    return 1700000000LL;
}

static void vproc_get_uid_gid(uint32_t *out_uid, uint32_t *out_gid) {
    if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
        *out_uid = g_state.virt_euid;
        *out_gid = g_state.virt_egid;
    } else {
        long u = raw_syscall(U_NR_getuid, 0, 0, 0, 0, 0, 0);
        long g = raw_syscall(U_NR_getgid, 0, 0, 0, 0, 0, 0);
        *out_uid = (u >= 0) ? (uint32_t)u : 0U;
        *out_gid = (g >= 0) ? (uint32_t)g : 0U;
    }
}

/* =========================================================================
 * Bind-Mount Check & Virtual PID 1 Redirection
 * ========================================================================= */

/* Return 1 if a user bind mount explicitly covers /sys/fs/cgroup (or a specific
 * sub-file under it) so vproc never shadows explicit user cgroup mounts. */
static int vproc_is_cgroup_bind_mounted(const char *vpath) {
    size_t vlen = u_strlen(vpath);
    uint32_t n = g_state.cfg.mount_count;
    if (n > ULEXEC_MAX_MOUNTS) {
        n = ULEXEC_MAX_MOUNTS;
    }
    for (uint32_t i = 0; i < n; i++) {
        const char *dst = g_state.cfg.mounts[i].dst;
        size_t dlen = u_strlen(dst);
        while (dlen > 1U && dst[dlen - 1U] == '/') {
            dlen--;
        }
        if (dlen < 14U || u_strncmp(dst, "/sys/fs/cgroup", 14) != 0) {
            continue;
        }
        if (dlen > 14U && dst[14] != '/') {
            continue;
        }
        if (vlen == dlen && u_memcmp(vpath, dst, dlen) == 0) {
            return 1;
        }
        if (vlen > dlen && vpath[dlen] == '/' && u_memcmp(vpath, dst, dlen) == 0) {
            return 1;
        }
    }
    return 0;
}

/* Return 1 ONLY if the longest matching prefix mount covering vpath is an
 * explicit host passthrough mount (m->src == m->dst, e.g. /dev:/dev or /sys:/sys),
 * so vproc never shadows rootfs/dev, rootfs/sys, or custom -b /my/dev:/dev. */
static int vproc_is_host_passthrough_mount(const char *vpath) {
    if (!vpath || vpath[0] != '/') {
        return 0;
    }
    size_t vlen = u_strlen(vpath);
    while (vlen > 1U && vpath[vlen - 1U] == '/') {
        vlen--;
    }

    uint32_t mc = g_state.cfg.mount_count;
    if (mc > ULEXEC_MAX_MOUNTS) {
        mc = ULEXEC_MAX_MOUNTS;
    }

    int    best_idx = -1;
    size_t best_len = 0U;

    for (uint32_t i = 0U; i < mc; i++) {
        const ulexec_mount_t *m = &g_state.cfg.mounts[i];
        if (m->dst[0] != '/' || m->src[0] == '\0') {
            continue;
        }
        size_t dlen = u_strlen(m->dst);
        while (dlen > 1U && m->dst[dlen - 1U] == '/') {
            dlen--;
        }
        int match = 0;
        if (dlen == 1U) {
            match = 1;
        } else if (vlen >= dlen &&
                   u_memcmp(vpath, m->dst, dlen) == 0 &&
                   (vlen == dlen || vpath[dlen] == '/')) {
            match = 1;
        }
        if (match && (best_idx < 0 || dlen >= best_len)) {
            best_idx = (int)i;
            best_len = dlen;
        }
    }

    if (best_idx < 0) {
        return 0;
    }

    const ulexec_mount_t *best = &g_state.cfg.mounts[best_idx];
    size_t slen = u_strlen(best->src);
    while (slen > 1U && best->src[slen - 1U] == '/') {
        slen--;
    }
    if (slen != best_len) {
        return 0;
    }
    return (u_memcmp(best->src, best->dst, best_len) == 0) ? 1 : 0;
}

/*
 * Check if vpath refers to virtual PID 1 (/proc/1 or /proc/1/<rest>) when
 * g_state.init_pid > 1. If so, rewrite into host_buf as /proc/<init_pid>[/<rest>].
 * Returns:
 *   0 : not a /proc/1 path (or init_pid <= 1)
 *   1 : rewritten into host_buf
 */
static int vproc_map_proc1(const char *vpath, char *host_buf, size_t host_cap) {
    int32_t init_pid = g_state.init_pid;
    if (init_pid <= 1) {
        return 0;
    }
    if (u_strncmp(vpath, "/proc/1", 7) != 0) {
        return 0;
    }
    if (vpath[7] != '\0' && vpath[7] != '/') {
        return 0;
    }

    const char *rest = vpath + 7;
    size_t rest_len = u_strlen(rest);
    char pid_str[16];
    size_t pid_len = 0U;
    buf_append_u64(pid_str, sizeof(pid_str), &pid_len, (uint64_t)(uint32_t)init_pid);
    if (6U + pid_len + rest_len >= host_cap) {
        return -U_ENAMETOOLONG;
    }

    size_t pos = 0;
    buf_append_str(host_buf, host_cap - 1U, &pos, "/proc/");
    buf_append_bytes(host_buf, host_cap - 1U, &pos, pid_str, pid_len);
    buf_append_bytes(host_buf, host_cap - 1U, &pos, rest, rest_len);
    host_buf[pos] = '\0';
    return 1;
}

/* =========================================================================
 * Path Matching & Synthesizers
 * ========================================================================= */

static int vproc_has_cgroup_limits(void) {
    return (g_state.mem_limit > 0ULL ||
            g_state.nano_cpus > 0ULL ||
            g_state.pids_limit > 0ULL) ? 1 : 0;
}

static int vproc_should_synth_cgroup(void) {
    if (vproc_is_cgroup_bind_mounted("/sys/fs/cgroup")) {
        return 0;
    }
    return ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
            vproc_has_cgroup_limits()) ? 1 : 0;
}

static int vproc_should_synth_status(void) {
    return ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
            (g_state.virt_ns_mask & U_CLONE_NEWUSER) ||
            g_state.init_pid > 1) ? 1 : 0;
}

static int vproc_parse_ns_name(
    const char  *name,
    int         *out_idx,
    const char **out_prefix,
    uint32_t    *out_flag
) {
    static const struct {
        const char *name;
        const char *prefix;
        uint32_t    flag;
    } k_ns[] = {
        { "user",             "user",   (uint32_t)U_CLONE_NEWUSER   },
        { "pid",              "pid",    (uint32_t)U_CLONE_NEWPID    },
        { "pid_for_children", "pid",    (uint32_t)U_CLONE_NEWPID    },
        { "net",              "net",    (uint32_t)U_CLONE_NEWNET    },
        { "mnt",              "mnt",    (uint32_t)U_CLONE_NEWNS     },
        { "ipc",              "ipc",    (uint32_t)U_CLONE_NEWIPC    },
        { "uts",              "uts",    (uint32_t)U_CLONE_NEWUTS    },
        { "cgroup",           "cgroup", (uint32_t)U_CLONE_NEWCGROUP },
        { "time",             "time",   (uint32_t)U_CLONE_NEWTIME   },
    };
    if (!name || name[0] == '\0') {
        return 0;
    }
    for (int i = 0; i < (int)(sizeof(k_ns) / sizeof(k_ns[0])); i++) {
        if (u_strcmp(name, k_ns[i].name) == 0) {
            if (out_idx)    *out_idx    = i;
            if (out_prefix) *out_prefix = k_ns[i].prefix;
            if (out_flag)   *out_flag   = k_ns[i].flag;
            return 1;
        }
    }
    return 0;
}

static uint32_t vproc_ns_gen_for_idx(int idx) {
    if (idx >= 0 && idx < 8) {
        return g_state.virt_ns_gen[idx];
    }
    return (g_state.virt_ns_mask & U_CLONE_NEWTIME) ? g_state.virt_ns_seq : 0U;
}

static uint64_t vproc_ns_virt_ino(int idx) {
    uint32_t gen  = vproc_ns_gen_for_idx(idx);
    uint64_t slot = (idx == 2) ? 1ULL : (uint64_t)(unsigned int)idx;
    return 4026540000ULL + (uint64_t)gen * 16ULL + slot;
}

static int vproc_is_proc_sys_fallback_kind(vproc_kind_t kind) {
    return (kind == VPROC_SYS_OVERFLOW_UID ||
            kind == VPROC_SYS_OVERFLOW_GID ||
            kind == VPROC_SYS_UNPRIV_USERNS ||
            kind == VPROC_SYS_MAX_USER_NS ||
            kind == VPROC_SYS_PTRACE_SCOPE ||
            kind == VPROC_SYS_INOTIFY_WATCHES) ? 1 : 0;
}

static const char *vproc_proc_sys_fallback_val(vproc_kind_t kind) {
    switch (kind) {
    case VPROC_SYS_OVERFLOW_UID:    return "65534\n";
    case VPROC_SYS_OVERFLOW_GID:    return "65534\n";
    case VPROC_SYS_UNPRIV_USERNS:   return "1\n";
    case VPROC_SYS_MAX_USER_NS:     return "15000\n";
    case VPROC_SYS_PTRACE_SCOPE:    return "0\n";
    case VPROC_SYS_INOTIFY_WATCHES: return "524288\n";
    default:                        return NULL;
    }
}

/* Match /proc/{self,thread-self,<my_pid>}/<rest> (and /proc/1/<rest> when
 * current process IS virtual PID 1). Calls getpid() at most once. */
static int is_proc_self_target(const char *vpath, const char **out_rest) {
    if (u_strncmp(vpath, "/proc/self/", 11U) == 0) {
        *out_rest = vpath + 11U;
        return 1;
    }
    if (u_strncmp(vpath, "/proc/thread-self/", 18U) == 0) {
        *out_rest = vpath + 18U;
        return 1;
    }

    /* Fast prefix check before calling getpid(). */
    if (u_strncmp(vpath, "/proc/", 6U) == 0 &&
        vpath[6] >= '1' && vpath[6] <= '9') {
        const char *p = vpath + 6;
        uint64_t num = 0ULL;
        while (*p >= '0' && *p <= '9') {
            if (num < 0xffffffffULL) {
                num = num * 10ULL + (uint64_t)(*p - '0');
            }
            p++;
        }
        if (*p != '/') {
            return 0;
        }
        long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
        if (my_pid > 0 &&
            (num == (uint64_t)my_pid ||
             (num == 1ULL && g_state.init_pid > 1 && my_pid == (long)g_state.init_pid))) {
            *out_rest = p + 1;
            return 1;
        }
    }

    return 0;
}

/* Wave 3A #27: Match ALL 4 (+legacy oom_adj) procfs OOM paths:
 *   /proc/self/oom_score_adj, /proc/thread-self/oom_score_adj,
 *   /proc/<pid>/oom_score_adj, /proc/{self,thread-self,<pid>}/task/<tid>/oom_score_adj
 *   (and legacy oom_adj equivalents). */
static int vproc_match_oom_path(
    const char *vpath, uint32_t *out_pid, uint32_t *out_tid, int *out_legacy
) {
    if (g_state.lmkd_min_oom_adj < 0 || !vpath || u_strncmp(vpath, "/proc/", 6U) != 0) {
        return 0;
    }
    const char *p = vpath + 6U;
    uint32_t pid = 0U;
    uint32_t tid = 0U;
    if (u_strncmp(p, "self/", 5U) == 0) {
        p += 5U;
    } else if (u_strncmp(p, "thread-self/", 12U) == 0) {
        p += 12U;
    } else if (*p >= '1' && *p <= '9') {
        uint64_t n = 0ULL;
        while (*p >= '0' && *p <= '9') {
            if (n < 0x7fffffffULL) {
                n = n * 10ULL + (uint64_t)(*p - '0');
            }
            p++;
        }
        if (*p != '/' || n == 0ULL || n >= 0x7fffffffULL) {
            return 0;
        }
        p++;
        if (n == 1ULL && g_state.init_pid > 1) {
            pid = (uint32_t)g_state.init_pid;
        } else {
            pid = (uint32_t)n;
        }
    } else {
        return 0;
    }

    if (u_strncmp(p, "task/", 5U) == 0) {
        p += 5U;
        if (*p < '1' || *p > '9') {
            return 0;
        }
        uint64_t tn = 0ULL;
        while (*p >= '0' && *p <= '9') {
            if (tn < 0x7fffffffULL) {
                tn = tn * 10ULL + (uint64_t)(*p - '0');
            }
            p++;
        }
        if (*p != '/' || tn == 0ULL || tn >= 0x7fffffffULL) {
            return 0;
        }
        p++;
        if (tn == 1ULL && g_state.init_pid > 1) {
            tid = (uint32_t)g_state.init_pid;
        } else {
            tid = (uint32_t)tn;
        }
    }

    int legacy = -1;
    if (u_strcmp(p, "oom_score_adj") == 0) {
        legacy = 0;
    } else if (u_strcmp(p, "oom_adj") == 0) {
        legacy = 1;
    } else {
        return 0;
    }

    if (out_pid)    *out_pid    = pid;
    if (out_tid)    *out_tid    = tid;
    if (out_legacy) *out_legacy = legacy;
    return 1;
}

static void vproc_build_oom_host_path(
    uint32_t pid, uint32_t tid, int is_legacy, char *out, size_t cap
) {
    size_t pos = 0U;
    buf_append_str(out, cap, &pos, "/proc/");
    if (pid > 0U) {
        buf_append_u64(out, cap, &pos, (uint64_t)pid);
    } else {
        buf_append_str(out, cap, &pos, "self");
    }
    if (tid > 0U) {
        buf_append_str(out, cap, &pos, "/task/");
        buf_append_u64(out, cap, &pos, (uint64_t)tid);
    }
    buf_append_str(out, cap, &pos, is_legacy ? "/oom_adj" : "/oom_score_adj");
    if (pos < cap) {
        out[pos] = '\0';
    } else if (cap > 0U) {
        out[cap - 1U] = '\0';
    }
}

static vproc_kind_t vproc_classify_vdrm_pci_rest(const char *r) {
    if (!r || r[0] == '\0') return VPROC_VDRM_SYS_PCI_DEV_DIR;
    if (u_strcmp(r, "drm") == 0) return VPROC_VDRM_SYS_PCI_DRM_DIR;
    if (u_strcmp(r, "drm/renderD128") == 0) return VPROC_VDRM_SYS_PCI_REND_DIR;
    if (u_strcmp(r, "drm/renderD128/device") == 0) return VPROC_VDRM_SYS_PCI_DEV_DIR;
    if (u_strcmp(r, "drm/renderD128/subsystem") == 0) return VPROC_VDRM_SYS_CLASS_DRM_DIR;
    if (u_strcmp(r, "subsystem") == 0) return VPROC_SYS_BUS_PCI_DIR;
    return VPROC_NONE;
}

static vproc_kind_t vproc_classify_vdrm_rend_rest(const char *r) {
    if (!r || r[0] == '\0') return VPROC_VDRM_SYS_PCI_REND_DIR;
    if (u_strcmp(r, "device") == 0) return VPROC_VDRM_SYS_PCI_DEV_DIR;
    if (u_strcmp(r, "subsystem") == 0) return VPROC_VDRM_SYS_CLASS_DRM_DIR;
    if (u_strncmp(r, "device/", 7U) == 0) return vproc_classify_vdrm_pci_rest(r + 7U);
    return VPROC_NONE;
}

static vproc_kind_t vproc_classify_vdrm_dir(const char *vpath) {
    char nb[256];
    size_t n = u_strlen(vpath);
    while (n > 1U && vpath[n - 1U] == '/') n--;
    if (n + 1U > sizeof(nb)) return VPROC_NONE;
    u_memcpy(nb, vpath, n);
    nb[n] = '\0';
    if (nb[1] == 'd') {
        return (u_strcmp(nb, "/dev/dri") == 0) ? VPROC_VDRM_DEV_DRI_DIR : VPROC_NONE;
    }
    if (nb[1] != 's' || u_strncmp(nb, "/sys/", 5U) != 0) return VPROC_NONE;
    const char *s = nb + 5U;
    if (u_strcmp(s, "dev") == 0) return VPROC_VDRM_SYS_DEV_DIR;
    if (u_strcmp(s, "dev/char") == 0) return VPROC_VDRM_SYS_DEV_CHAR_DIR;
    if (u_strcmp(s, "dev/char/226:128") == 0) return VPROC_VDRM_SYS_PCI_REND_DIR;
    if (u_strncmp(s, "dev/char/226:128/", 17U) == 0) return vproc_classify_vdrm_rend_rest(s + 17U);
    if (u_strcmp(s, "class/drm") == 0) return VPROC_VDRM_SYS_CLASS_DRM_DIR;
    if (u_strcmp(s, "class/drm/renderD128") == 0) return VPROC_VDRM_SYS_PCI_REND_DIR;
    if (u_strncmp(s, "class/drm/renderD128/", 21U) == 0) return vproc_classify_vdrm_rend_rest(s + 21U);
    if (u_strcmp(s, "bus/pci/devices") == 0) return VPROC_VDRM_SYS_PCI_BUS_DIR;
    if (u_strcmp(s, "bus/pci/devices/0000:00:02.0") == 0) return VPROC_VDRM_SYS_PCI_DEV_DIR;
    if (u_strncmp(s, "bus/pci/devices/0000:00:02.0/", 29U) == 0) return vproc_classify_vdrm_pci_rest(s + 29U);
    if (u_strcmp(s, "devices/pci0000:00") == 0) return VPROC_VDRM_SYS_PCI_ROOT_DIR;
    if (u_strcmp(s, "devices/pci0000:00/0000:00:02.0") == 0) return VPROC_VDRM_SYS_PCI_DEV_DIR;
    if (u_strncmp(s, "devices/pci0000:00/0000:00:02.0/", 32U) == 0) return vproc_classify_vdrm_pci_rest(s + 32U);
    return VPROC_NONE;
}

static vproc_kind_t vproc_classify(const char *vpath) {
    if (vpath == NULL || vpath[0] != '/') {
        return VPROC_NONE;
    }

    if (vpath[1] == 'p') {
        if (u_strncmp(vpath, "/proc/", 6) != 0) {
            return VPROC_NONE;
        }
        if (g_state.virt_pid_ns_pending) {
            sigsys_check_pid_ns_adopt();
        }
        const char *rest = NULL;
        if (is_proc_self_target(vpath, &rest)) {
            if (u_strcmp(rest, "cmdline") == 0) {
                return VPROC_SELF_CMDLINE;
            }
            if (u_strcmp(rest, "auxv") == 0) {
                return VPROC_SELF_AUXV;
            }
            if (u_strcmp(rest, "maps") == 0) {
                return VPROC_SELF_MAPS;
            }
            if (u_strcmp(rest, "status") == 0) {
                return vproc_should_synth_status() ? VPROC_SELF_STATUS : VPROC_NONE;
            }
            if (u_strcmp(rest, "cgroup") == 0) {
                return VPROC_SELF_CGROUP;
            }
            if (u_strcmp(rest, "mountinfo") == 0) {
                return VPROC_SELF_MOUNTINFO;
            }
            if (u_strcmp(rest, "mounts") == 0) {
                return VPROC_SELF_MOUNTS;
            }
            if (u_strcmp(rest, "mountstats") == 0) {
                return VPROC_SELF_MOUNTSTATS;
            }
            if (u_strcmp(rest, "environ") == 0) {
                return VPROC_SELF_ENVIRON;
            }
            if (u_strcmp(rest, "limits") == 0) {
                return g_state.virt_nofile_active ? VPROC_SELF_LIMITS : VPROC_NONE;
            }
            if (u_strcmp(rest, "fd") == 0 || u_strcmp(rest, "fd/") == 0) {
                return VPROC_SELF_FD_DIR;
            }
            if (u_strcmp(rest, "uid_map") == 0) {
                return VPROC_SELF_UID_MAP;
            }
            if (u_strcmp(rest, "gid_map") == 0) {
                return VPROC_SELF_GID_MAP;
            }
            if (u_strcmp(rest, "setgroups") == 0) {
                return VPROC_SELF_SETGROUPS;
            }
            if (u_strcmp(rest, "ns") == 0 || u_strcmp(rest, "ns/") == 0) {
                return VPROC_SELF_NS_DIR;
            }
        }
        if (g_state.lmkd_min_oom_adj >= 0) {
            int oom_leg = 0;
            if (vproc_match_oom_path(vpath, NULL, NULL, &oom_leg)) {
                return oom_leg ? VPROC_OOM_ADJ : VPROC_OOM_SCORE_ADJ;
            }
        }
        if (g_state.lmkd_fake_ram > 0ULL && u_strcmp(vpath, "/proc/meminfo") == 0) {
            return VPROC_PROC_MEMINFO;
        }
        if (g_state.lmkd_fake_cpus > 0U && u_strcmp(vpath, "/proc/cpuinfo") == 0) {
            return VPROC_PROC_CPUINFO;
        }
        if (u_strcmp(vpath, "/proc/mounts") == 0) {
            return VPROC_SELF_MOUNTS;
        }
        if (u_strcmp(vpath, "/proc/stat") == 0) {
            return VPROC_PROC_STAT;
        }
        if (u_strcmp(vpath, "/proc/uptime") == 0) {
            return VPROC_PROC_UPTIME;
        }
        if (u_strcmp(vpath, "/proc/loadavg") == 0) {
            return VPROC_PROC_LOADAVG;
        }
        if (u_strcmp(vpath, "/proc/net/tcp") == 0 ||
            u_strcmp(vpath, "/proc/net/tcp6") == 0) {
            return VPROC_PROC_NET_TCP;
        }
        if (u_strcmp(vpath, "/proc/net/dev") == 0) {
            return VPROC_PROC_NET_DEV;
        }
        if (u_strcmp(vpath, "/proc/filesystems") == 0) {
            return VPROC_PROC_FILESYSTEMS;
        }
        if (u_strcmp(vpath, "/proc/diskstats") == 0) {
            return VPROC_PROC_DISKSTATS;
        }
        if (u_strcmp(vpath, "/proc/sys/kernel/pid_max") == 0) {
            return VPROC_PROC_PID_MAX;
        }
        if (u_strcmp(vpath, "/proc/sys/kernel/overflowuid") == 0) {
            return VPROC_SYS_OVERFLOW_UID;
        }
        if (u_strcmp(vpath, "/proc/sys/kernel/overflowgid") == 0) {
            return VPROC_SYS_OVERFLOW_GID;
        }
        if (u_strcmp(vpath, "/proc/sys/kernel/unprivileged_userns_clone") == 0) {
            return VPROC_SYS_UNPRIV_USERNS;
        }
        if (u_strcmp(vpath, "/proc/sys/user/max_user_namespaces") == 0) {
            return VPROC_SYS_MAX_USER_NS;
        }
        if (u_strcmp(vpath, "/proc/sys/kernel/yama/ptrace_scope") == 0) {
            return VPROC_SYS_PTRACE_SCOPE;
        }
        if (u_strcmp(vpath, "/proc/sys/fs/inotify/max_user_watches") == 0) {
            return VPROC_SYS_INOTIFY_WATCHES;
        }
        if (u_strcmp(vpath, "/proc/bus/pci/devices") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_PROC_BUS_PCI_DEVICES : VPROC_NONE;
        }
        return VPROC_NONE;
    }

    if (g_state.gpu_enabled != 0U) {
        if (vpath[1] == 'e') {
            if (g_state.gpu_egl_lib[0] == '/') {
                if (u_strcmp(vpath, "/etc/glvnd") == 0 ||
                    u_strcmp(vpath, "/etc/glvnd/") == 0) {
                    return VPROC_GPU_GLVND_DIR;
                }
                if (u_strcmp(vpath, "/etc/glvnd/egl_vendor.d") == 0 ||
                    u_strcmp(vpath, "/etc/glvnd/egl_vendor.d/") == 0) {
                    return VPROC_GPU_EGL_VENDOR_DIR;
                }
                if (u_strcmp(vpath, "/etc/glvnd/egl_vendor.d/00_uproot.json") == 0) {
                    return VPROC_GPU_EGL_JSON;
                }
            }
            if (g_state.gpu_vk_icd[0] == '/') {
                if (u_strcmp(vpath, "/etc/vulkan") == 0 ||
                    u_strcmp(vpath, "/etc/vulkan/") == 0) {
                    return VPROC_GPU_VK_DIR;
                }
                if (u_strcmp(vpath, "/etc/vulkan/icd.d") == 0 ||
                    u_strcmp(vpath, "/etc/vulkan/icd.d/") == 0) {
                    return VPROC_GPU_VK_ICD_DIR;
                }
                if (u_strcmp(vpath, "/etc/vulkan/icd.d/00_uproot_icd.json") == 0) {
                    return VPROC_GPU_VK_JSON;
                }
            }
            return VPROC_NONE;
        }
        if (vpath[1] == 'u' &&
            (g_state.gpu_egl_lib[0] == '/' || g_state.gpu_vk_icd[0] == '/') &&
            (u_strcmp(vpath, "/usr/lib/.uproot") == 0 ||
             u_strcmp(vpath, "/usr/lib/.uproot/") == 0)) {
            return VPROC_GPU_LIB_DIR;
        }
        if ((g_state.gpu_enabled & 12U) != 0U && (vpath[1] == 'd' || vpath[1] == 's')) {
            vproc_kind_t vk = vproc_classify_vdrm_dir(vpath);
            if (vk != VPROC_NONE) {
                return vk;
            }
        }
    }

    if (vpath[1] == 'd') {
        if (u_strcmp(vpath, "/dev") == 0 || u_strcmp(vpath, "/dev/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_DEV_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/dev/pts") == 0 || u_strcmp(vpath, "/dev/pts/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_DEV_PTS_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/dev/full") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_DEV_FULL : VPROC_NONE;
        }
        return VPROC_NONE;
    }

    if (vpath[1] == 's') {
        if (u_strcmp(vpath, "/sys") == 0 || u_strcmp(vpath, "/sys/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/sys/bus") == 0 || u_strcmp(vpath, "/sys/bus/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_BUS_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/sys/bus/pci") == 0 || u_strcmp(vpath, "/sys/bus/pci/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_BUS_PCI_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/sys/bus/pci/devices") == 0 ||
            u_strcmp(vpath, "/sys/bus/pci/devices/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_BUS_PCI_DEVICES_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/sys/class") == 0 || u_strcmp(vpath, "/sys/class/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_CLASS_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/sys/class/thermal") == 0 ||
            u_strcmp(vpath, "/sys/class/thermal/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_CLASS_THERMAL_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/sys/class/hwmon") == 0 ||
            u_strcmp(vpath, "/sys/class/hwmon/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_CLASS_HWMON_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/sys/class/power_supply") == 0 ||
            u_strcmp(vpath, "/sys/class/power_supply/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_CLASS_POWER_SUPPLY_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/sys/class/net") == 0 ||
            u_strcmp(vpath, "/sys/class/net/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_CLASS_NET_DIR : VPROC_NONE;
        }
        if (u_strncmp(vpath, "/sys/class/net/", 15) == 0 &&
            vproc_is_host_passthrough_mount(vpath)) {
            const char *p = vpath + 15;
            const char *sl = p;
            while (*sl && *sl != '/') {
                sl++;
            }
            if (sl > p && (u_strcmp(sl, "/statistics/rx_bytes") == 0 ||
                           u_strcmp(sl, "/statistics/tx_bytes") == 0)) {
                return VPROC_SYS_NET_STAT_ZERO;
            }
            if (sl > p && u_strcmp(sl, "/address") == 0) {
                return VPROC_SYS_NET_ADDR;
            }
        }
        if (u_strcmp(vpath, "/sys/block") == 0 || u_strcmp(vpath, "/sys/block/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_BLOCK_DIR : VPROC_NONE;
        }
        if (u_strncmp(vpath, "/sys/block/", 11) == 0 &&
            vproc_is_host_passthrough_mount(vpath)) {
            const char *p = vpath + 11;
            const char *sl = p;
            while (*sl && *sl != '/') {
                sl++;
            }
            if (sl > p && u_strcmp(sl, "/stat") == 0) {
                return VPROC_SYS_BLOCK_STAT;
            }
        }
        if (u_strcmp(vpath, "/sys/devices") == 0 || u_strcmp(vpath, "/sys/devices/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_DEVICES_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/sys/devices/system") == 0 ||
            u_strcmp(vpath, "/sys/devices/system/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_DEVICES_SYSTEM_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/sys/devices/virtual") == 0 ||
            u_strcmp(vpath, "/sys/devices/virtual/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_DEVICES_VIRTUAL_DIR : VPROC_NONE;
        }
        if (u_strcmp(vpath, "/sys/devices/virtual/thermal") == 0 ||
            u_strcmp(vpath, "/sys/devices/virtual/thermal/") == 0) {
            return vproc_is_host_passthrough_mount(vpath) ? VPROC_SYS_DEVICES_VIRTUAL_THERMAL_DIR : VPROC_NONE;
        }
        if (u_strncmp(vpath, "/sys/devices/system/cpu/", 24) == 0) {
            const char *leaf = vpath + 24;
            if (u_strcmp(leaf, "online") == 0) {
                return VPROC_SYS_CPU_ONLINE;
            }
            if (u_strcmp(leaf, "present") == 0) {
                return VPROC_SYS_CPU_PRESENT;
            }
            if (u_strcmp(leaf, "possible") == 0) {
                return VPROC_SYS_CPU_POSSIBLE;
            }
            return VPROC_NONE;
        }
        if (u_strncmp(vpath, "/sys/fs/cgroup", 14) != 0) {
            return VPROC_NONE;
        }
        if (vpath[14] != '\0' && vpath[14] != '/') {
            return VPROC_NONE;
        }
        if (vproc_is_cgroup_bind_mounted(vpath)) {
            return VPROC_NONE;
        }
        if (vpath[14] == '\0' || (vpath[14] == '/' && vpath[15] == '\0')) {
            return VPROC_CGROUP_DIR;
        }
        if (u_strcmp(vpath, "/sys/fs/cgroup/cgroup.controllers") == 0) {
            return VPROC_CGROUP_CONTROLLERS;
        }
        if (u_strcmp(vpath, "/sys/fs/cgroup/memory.max") == 0) {
            return VPROC_CGROUP_MEM_MAX;
        }
        if (u_strcmp(vpath, "/sys/fs/cgroup/memory.current") == 0) {
            return VPROC_CGROUP_MEM_CUR;
        }
        if (u_strcmp(vpath, "/sys/fs/cgroup/cpu.max") == 0) {
            return VPROC_CGROUP_CPU_MAX;
        }
        if (u_strcmp(vpath, "/sys/fs/cgroup/pids.max") == 0) {
            return VPROC_CGROUP_PIDS_MAX;
        }
        if (u_strcmp(vpath, "/sys/fs/cgroup/memory") == 0 ||
            u_strcmp(vpath, "/sys/fs/cgroup/memory/") == 0) {
            return VPROC_CGROUP_MEM_DIR;
        }
        if (u_strcmp(vpath, "/sys/fs/cgroup/memory/memory.limit_in_bytes") == 0) {
            return VPROC_CGROUP_MEM_V1_LIMIT;
        }
        if (u_strcmp(vpath, "/sys/fs/cgroup/cpu") == 0 ||
            u_strcmp(vpath, "/sys/fs/cgroup/cpu/") == 0) {
            return VPROC_CGROUP_CPU_DIR;
        }
        if (u_strcmp(vpath, "/sys/fs/cgroup/cpu/cpu.cfs_quota_us") == 0) {
            return VPROC_CGROUP_CPU_V1_QUOTA;
        }
        if (u_strcmp(vpath, "/sys/fs/cgroup/cpu/cpu.cfs_period_us") == 0) {
            return VPROC_CGROUP_CPU_V1_PERIOD;
        }
        if (u_strcmp(vpath, "/sys/fs/cgroup/pids") == 0 ||
            u_strcmp(vpath, "/sys/fs/cgroup/pids/") == 0) {
            return VPROC_CGROUP_PIDS_DIR;
        }
        if (u_strcmp(vpath, "/sys/fs/cgroup/pids/pids.max") == 0) {
            return VPROC_CGROUP_PIDS_V1_MAX;
        }
        return VPROC_NONE;
    }

    return VPROC_NONE;
}

/* Parse CPU list like "0-7\n" or "0-3,6-7\n" from /sys/devices/system/cpu/online. */
static __attribute__((noinline)) int detect_cpu_count(void) {
    int cached = g_cached_ncpus;
    if (cached > 0) {
        return cached;
    }

    int count = 0;
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD,
                          (long)(uintptr_t)"/sys/devices/system/cpu/online",
                          U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (fd >= 0) {
        char buf[64];
        long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)buf,
                              (long)(sizeof(buf) - 1U), 0, 0, 0);
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);

        if (nr > 0) {
            buf[nr] = '\0';
            const char *p = buf;
            while (*p != '\0' && *p != '\n' && *p != '\r') {
                while (*p == ' ' || *p == '\t' || *p == ',') {
                    p++;
                }
                if (*p < '0' || *p > '9') {
                    break;
                }
                int start = 0;
                while (*p >= '0' && *p <= '9') {
                    if (start < 1024) {
                        start = start * 10 + (*p - '0');
                    }
                    p++;
                }
                int end = start;
                if (*p == '-') {
                    p++;
                    if (*p >= '0' && *p <= '9') {
                        end = 0;
                        while (*p >= '0' && *p <= '9') {
                            if (end < 1024) {
                                end = end * 10 + (*p - '0');
                            }
                            p++;
                        }
                    }
                }
                if (end >= start) {
                    count += (end - start + 1);
                }
                if (*p == ',') {
                    p++;
                }
            }
        }
    }

    if (count <= 0) {
        count = 4;
    } else if (count > 64) {
        count = 64;
    }

    g_cached_ncpus = count;
    return count;
}

static int vproc_effective_ncpus(void) {
    if (g_state.lmkd_fake_cpus > 0U) {
        int n = (int)g_state.lmkd_fake_cpus;
        if (n < 1) n = 1;
        if (n > 64) n = 64;
        return n;
    }
    return detect_cpu_count();
}

static size_t format_proc_uptime(char *buf, size_t cap) {
    u_timespec_t ts;
    ts.tv_sec = 0;
    ts.tv_nsec = 0;

    long r = raw_syscall(U_NR_clock_gettime, U_CLOCK_MONOTONIC,
                         (long)(uintptr_t)&ts, 0, 0, 0, 0);
    uint64_t sec = 100ULL;
    uint64_t centi = 0ULL;
    if (r == 0 && ts.tv_sec >= 0) {
        sec = (uint64_t)ts.tv_sec;
        if (ts.tv_nsec >= 0) {
            centi = (uint64_t)(ts.tv_nsec / 10000000L);
            if (centi > 99ULL) {
                centi = 99ULL;
            }
        }
    }

    size_t pos = 0;
    buf_append_u64(buf, cap, &pos, sec);
    buf_append_bytes(buf, cap, &pos, ".", 1);
    buf_append_2digits(buf, cap, &pos, centi);
    buf_append_bytes(buf, cap, &pos, " ", 1);
    buf_append_u64(buf, cap, &pos, sec);
    buf_append_bytes(buf, cap, &pos, ".", 1);
    buf_append_2digits(buf, cap, &pos, centi);
    buf_append_bytes(buf, cap, &pos, "\n", 1);
    return pos;
}

/* Dynamic /proc/loadavg EWMA state (hundredths of an active core, e.g. 150 = 1.50),
 * fed by synth_proc_stat() deltas at 0 extra syscall cost (integer-only math for
 * -mgeneral-regs-only). Falls back to 0.10 0.08 0.05 before two /proc/stat samples. */
static uint64_t s_load_prev_busy  = 0ULL;
static uint64_t s_load_prev_idle  = 0ULL;
static uint64_t s_load_prev_ms    = 0ULL;
static uint64_t s_load_avg1_x100  = 10ULL;
static uint64_t s_load_avg5_x100  = 8ULL;
static uint64_t s_load_avg15_x100 = 5ULL;
static uint32_t s_load_running    = 1U;
static int      s_load_state      = 0; /* 0=none, 1=have_prev, 2=have_ewma */

static uint64_t vproc_loadavg_ewma_step(uint64_t cur, uint64_t target,
                                        uint64_t dt_ms, uint64_t tau_ms) {
    uint64_t denom = tau_ms + dt_ms;
    if (denom == 0ULL) {
        return cur;
    }
    if (target >= cur) {
        uint64_t diff = target - cur;
        uint64_t step = (diff * dt_ms + (denom / 2ULL)) / denom;
        return cur + step;
    }
    uint64_t diff = cur - target;
    uint64_t step = (diff * dt_ms + (denom / 2ULL)) / denom;
    return (step >= cur) ? 0ULL : (cur - step);
}

static void vproc_loadavg_update(uint64_t sum_busy, uint64_t sum_idle,
                                 uint64_t now_ms, int ncpus) {
    if (ncpus < 1) {
        ncpus = 1;
    }
    if (s_load_state == 0) {
        s_load_prev_busy = sum_busy;
        s_load_prev_idle = sum_idle;
        s_load_prev_ms   = now_ms;
        s_load_state     = 1;
        return;
    }
    uint64_t db    = (sum_busy > s_load_prev_busy) ? (sum_busy - s_load_prev_busy) : 0ULL;
    uint64_t di    = (sum_idle > s_load_prev_idle) ? (sum_idle - s_load_prev_idle) : 0ULL;
    uint64_t dtot  = db + di;
    uint64_t dt_ms = (now_ms > s_load_prev_ms) ? (now_ms - s_load_prev_ms) : 0ULL;
    if (dtot == 0ULL || dt_ms < 50ULL) {
        return;
    }
    if (dt_ms > 600000ULL) {
        dt_ms = 600000ULL;
    }
    uint64_t cap_x100 = (uint64_t)ncpus * 100ULL;
    uint64_t inst = (db * cap_x100 + (dtot / 2ULL)) / dtot;
    if (inst > cap_x100) {
        inst = cap_x100;
    }
    uint32_t run = (uint32_t)((inst + 50ULL) / 100ULL);
    if (run < 1U) {
        run = 1U;
    } else if (run > (uint32_t)ncpus) {
        run = (uint32_t)ncpus;
    }
    s_load_running = run;
    if (s_load_state == 1) {
        s_load_avg1_x100  = inst;
        s_load_avg5_x100  = inst;
        s_load_avg15_x100 = inst;
        s_load_state      = 2;
    } else {
        s_load_avg1_x100  = vproc_loadavg_ewma_step(s_load_avg1_x100,  inst, dt_ms,  60000ULL);
        s_load_avg5_x100  = vproc_loadavg_ewma_step(s_load_avg5_x100,  inst, dt_ms, 300000ULL);
        s_load_avg15_x100 = vproc_loadavg_ewma_step(s_load_avg15_x100, inst, dt_ms, 900000ULL);
    }
    s_load_prev_busy = sum_busy;
    s_load_prev_idle = sum_idle;
    s_load_prev_ms   = now_ms;
}

static void buf_append_x100(char *buf, size_t cap, size_t *pos, uint64_t val_x100) {
    buf_append_u64(buf, cap, pos, val_x100 / 100ULL);
    buf_append_bytes(buf, cap, pos, ".", 1);
    buf_append_2digits(buf, cap, pos, val_x100 % 100ULL);
}

static size_t format_proc_loadavg(char *buf, size_t cap) {
    long pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    if (pid <= 0) {
        pid = 1;
    }

    uint32_t run   = s_load_running ? s_load_running : 1U;
    uint32_t total = (run > 64U) ? run : 64U;

    size_t pos = 0;
    buf_append_x100(buf, cap, &pos, s_load_avg1_x100);
    buf_append_bytes(buf, cap, &pos, " ", 1);
    buf_append_x100(buf, cap, &pos, s_load_avg5_x100);
    buf_append_bytes(buf, cap, &pos, " ", 1);
    buf_append_x100(buf, cap, &pos, s_load_avg15_x100);
    buf_append_bytes(buf, cap, &pos, " ", 1);
    buf_append_u64(buf, cap, &pos, (uint64_t)run);
    buf_append_bytes(buf, cap, &pos, "/", 1);
    buf_append_u64(buf, cap, &pos, (uint64_t)total);
    buf_append_bytes(buf, cap, &pos, " ", 1);
    buf_append_u64(buf, cap, &pos, (uint64_t)pid);
    buf_append_bytes(buf, cap, &pos, "\n", 1);
    return pos;
}

static const char k_tcp_hdr[] =
    "  sl  local_address rem_address   st tx_queue rx_queue "
    "tr tm->when retrnsmt   uid  timeout inode\n";
static const char k_net_dev[] =
    "Inter-|   Receive                                                |  Transmit\n"
    " face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed\n"
    "    lo:       0       0    0    0    0     0          0         0        0       0    0    0    0     0       0          0\n";
static const char k_filesystems[] =
    "nodev\tproc\n"
    "nodev\tsysfs\n"
    "nodev\ttmpfs\n"
    "nodev\tdevtmpfs\n"
    "nodev\toverlay\n"
    "\text4\n"
    "\tf2fs\n";
static const char k_cg_ctrl[]   = "cpu memory pids\n";
static const char k_cg_memmax[] = "max\n";
static const char k_cg_memcur[] = "67108864\n";
static const char k_cg_cpumax[] = "max 100000\n";
static const char k_cg_period[] = "100000\n";
static const char k_cg_v1_unlim_cpu[] = "-1\n";
static const char k_cg_v1_unlim_mem[] = "9223372036854771712\n";
static const char k_proc_cg[]   = "0::/\n";
static const char k_pid_max[]   = "32768\n";

static int vproc_is_cgroup_dir(vproc_kind_t kind) {
    return (kind == VPROC_CGROUP_DIR ||
            kind == VPROC_CGROUP_MEM_DIR ||
            kind == VPROC_CGROUP_CPU_DIR ||
            kind == VPROC_CGROUP_PIDS_DIR) ? 1 : 0;
}

static int vproc_is_sys_pci_dir(vproc_kind_t kind) {
    return (kind == VPROC_SYS_BUS_DIR ||
            kind == VPROC_SYS_BUS_PCI_DIR ||
            kind == VPROC_SYS_BUS_PCI_DEVICES_DIR) ? 1 : 0;
}

static int vproc_is_sys_tree_dir(vproc_kind_t kind) {
    return (kind == VPROC_SYS_CLASS_DIR ||
            kind == VPROC_SYS_CLASS_THERMAL_DIR ||
            kind == VPROC_SYS_CLASS_HWMON_DIR ||
            kind == VPROC_SYS_CLASS_POWER_SUPPLY_DIR ||
            kind == VPROC_SYS_CLASS_NET_DIR ||
            kind == VPROC_SYS_BLOCK_DIR ||
            kind == VPROC_SYS_DEVICES_DIR ||
            kind == VPROC_SYS_DEVICES_SYSTEM_DIR ||
            kind == VPROC_SYS_DEVICES_VIRTUAL_DIR ||
            kind == VPROC_SYS_DEVICES_VIRTUAL_THERMAL_DIR) ? 1 : 0;
}

static int vproc_is_host_virtual_dir(vproc_kind_t kind) {
    return (kind == VPROC_DEV_DIR ||
            kind == VPROC_DEV_PTS_DIR ||
            kind == VPROC_SYS_DIR ||
            vproc_is_sys_pci_dir(kind) ||
            vproc_is_sys_tree_dir(kind)) ? 1 : 0;
}

static int vproc_host_vdir_should_fallback(vproc_kind_t kind, long err) {
    if (err == -U_EACCES || err == -U_EPERM) {
        return 1;
    }
    if (vproc_is_sys_pci_dir(kind) && err == -U_ENOENT) {
        return 1;
    }
    return 0;
}

static int vproc_is_gpu_dir(vproc_kind_t kind) {
    return (kind == VPROC_GPU_GLVND_DIR ||
            kind == VPROC_GPU_EGL_VENDOR_DIR ||
            kind == VPROC_GPU_VK_DIR ||
            kind == VPROC_GPU_VK_ICD_DIR ||
            kind == VPROC_GPU_LIB_DIR ||
            kind == VPROC_VDRM_DEV_DRI_DIR ||
            kind == VPROC_VDRM_SYS_DEV_DIR ||
            kind == VPROC_VDRM_SYS_DEV_CHAR_DIR ||
            kind == VPROC_VDRM_SYS_CLASS_DRM_DIR ||
            kind == VPROC_VDRM_SYS_PCI_BUS_DIR ||
            kind == VPROC_VDRM_SYS_PCI_ROOT_DIR ||
            kind == VPROC_VDRM_SYS_PCI_DEV_DIR ||
            kind == VPROC_VDRM_SYS_PCI_DRM_DIR ||
            kind == VPROC_VDRM_SYS_PCI_REND_DIR) ? 1 : 0;
}

static int vproc_is_virtual_dir(vproc_kind_t kind) {
    return (vproc_is_cgroup_dir(kind) ||
            vproc_is_host_virtual_dir(kind) ||
            vproc_is_gpu_dir(kind) ||
            kind == VPROC_SELF_NS_DIR) ? 1 : 0;
}

static int vproc_is_tracked_fd_kind(vproc_kind_t kind) {
    return (vproc_is_virtual_dir(kind) ||
            kind == VPROC_DEV_FULL ||
            kind == VPROC_PROC_STAT ||
            kind == VPROC_SELF_FD_DIR ||
            kind == VPROC_SELF_UID_MAP ||
            kind == VPROC_SELF_GID_MAP ||
            kind == VPROC_SELF_SETGROUPS ||
            kind == VPROC_SELF_NS_FD ||
            kind == VPROC_OOM_SCORE_ADJ ||
            kind == VPROC_OOM_ADJ) ? 1 : 0;
}

static int vproc_is_cgroup_file(vproc_kind_t kind) {
    return (kind == VPROC_CGROUP_CONTROLLERS ||
            kind == VPROC_CGROUP_MEM_MAX ||
            kind == VPROC_CGROUP_MEM_CUR ||
            kind == VPROC_CGROUP_CPU_MAX ||
            kind == VPROC_CGROUP_PIDS_MAX ||
            kind == VPROC_CGROUP_MEM_V1_LIMIT ||
            kind == VPROC_CGROUP_CPU_V1_QUOTA ||
            kind == VPROC_CGROUP_CPU_V1_PERIOD ||
            kind == VPROC_CGROUP_PIDS_V1_MAX) ? 1 : 0;
}

/* Read host MemTotal (in bytes) from /proc/meminfo once and cache in .bss. */
static __attribute__((noinline)) uint64_t detect_host_mem_bytes(void) {
    uint64_t cached = g_cached_host_mem_bytes;
    if (cached > 0ULL) {
        return cached;
    }
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)"/proc/meminfo",
                          U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    uint64_t bytes = 0ULL;
    if (fd >= 0) {
        char buf[128];
        long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)buf,
                              (long)(sizeof(buf) - 1U), 0, 0, 0);
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        if (nr > 0) {
            buf[nr] = '\0';
            if (u_strncmp(buf, "MemTotal:", 9) == 0) {
                const char *p = buf + 9;
                while (*p == ' ' || *p == '\t') {
                    p++;
                }
                uint64_t kb = 0ULL;
                while (*p >= '0' && *p <= '9') {
                    kb = kb * 10ULL + (uint64_t)(*p - '0');
                    p++;
                }
                if (kb > 0ULL) {
                    bytes = kb * 1024ULL;
                }
            }
        }
    }
    if (bytes > 0ULL) {
        g_cached_host_mem_bytes = bytes;
    }
    return bytes;
}

/* Read current process RSS in bytes from /proc/self/statm (field 2 * page_size). */
static __attribute__((noinline)) uint64_t detect_self_rss_bytes(void) {
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)"/proc/self/statm",
                          U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return 0ULL;
    }
    char buf[64];
    long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)buf,
                          (long)(sizeof(buf) - 1U), 0, 0, 0);
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (nr <= 0) {
        return 0ULL;
    }
    buf[nr] = '\0';
    const char *p = buf;
    /* Skip field 1 (VmSize pages). */
    while (*p >= '0' && *p <= '9') {
        p++;
    }
    while (*p == ' ' || *p == '\t') {
        p++;
    }
    uint64_t rss_pages = 0ULL;
    while (*p >= '0' && *p <= '9') {
        rss_pages = rss_pages * 10ULL + (uint64_t)(*p - '0');
        p++;
    }
    uint64_t pg = g_state.page_size ? (uint64_t)g_state.page_size : 4096ULL;
    return rss_pages * pg;
}

static uint64_t vproc_cpu_quota_us(void) {
    if (g_state.nano_cpus == 0ULL) {
        return 0ULL;
    }
    /* (nano_cpus * 100000) / 1000000000 == nano_cpus / 10000 (overflow-free). */
    uint64_t q = g_state.nano_cpus / 10000ULL;
    return (q < 1000ULL) ? 1000ULL : q;
}

static size_t format_cg_mem_max(char *buf, size_t cap) {
    size_t pos = 0;
    if (g_state.mem_limit > 0ULL) {
        buf_append_u64(buf, cap, &pos, g_state.mem_limit);
        buf_append_bytes(buf, cap, &pos, "\n", 1);
    } else {
        buf_append_bytes(buf, cap, &pos, k_cg_memmax, sizeof(k_cg_memmax) - 1U);
    }
    return pos;
}

static size_t format_cg_mem_v1_limit(char *buf, size_t cap) {
    size_t pos = 0;
    uint64_t lim = g_state.mem_limit;
    if (lim == 0ULL) {
        lim = detect_host_mem_bytes();
    }
    if (lim > 0ULL) {
        buf_append_u64(buf, cap, &pos, lim);
        buf_append_bytes(buf, cap, &pos, "\n", 1);
    } else {
        buf_append_bytes(buf, cap, &pos, k_cg_v1_unlim_mem, sizeof(k_cg_v1_unlim_mem) - 1U);
    }
    return pos;
}

static size_t format_cg_mem_cur(char *buf, size_t cap) {
    size_t pos = 0;
    uint64_t rss = detect_self_rss_bytes();
    if (rss > 0ULL) {
        buf_append_u64(buf, cap, &pos, rss);
        buf_append_bytes(buf, cap, &pos, "\n", 1);
    } else {
        buf_append_bytes(buf, cap, &pos, k_cg_memcur, sizeof(k_cg_memcur) - 1U);
    }
    return pos;
}

static size_t format_cg_cpu_max(char *buf, size_t cap) {
    size_t pos = 0;
    uint64_t q = vproc_cpu_quota_us();
    if (q > 0ULL) {
        buf_append_u64(buf, cap, &pos, q);
        buf_append_str(buf, cap, &pos, " 100000\n");
    } else {
        buf_append_bytes(buf, cap, &pos, k_cg_cpumax, sizeof(k_cg_cpumax) - 1U);
    }
    return pos;
}

static size_t format_cg_cpu_v1_quota(char *buf, size_t cap) {
    size_t pos = 0;
    uint64_t q = vproc_cpu_quota_us();
    if (q > 0ULL) {
        buf_append_u64(buf, cap, &pos, q);
        buf_append_bytes(buf, cap, &pos, "\n", 1);
    } else {
        buf_append_bytes(buf, cap, &pos, k_cg_v1_unlim_cpu, sizeof(k_cg_v1_unlim_cpu) - 1U);
    }
    return pos;
}

static size_t format_cg_pids_max(char *buf, size_t cap) {
    size_t pos = 0;
    if (g_state.pids_limit > 0ULL) {
        buf_append_u64(buf, cap, &pos, g_state.pids_limit);
        buf_append_bytes(buf, cap, &pos, "\n", 1);
    } else {
        buf_append_bytes(buf, cap, &pos, k_cg_memmax, sizeof(k_cg_memmax) - 1U);
    }
    return pos;
}

/* =========================================================================
 * /proc/stat Synthesis (Tier 2: cpuidle + CLOCK_MONOTONIC)
 * =========================================================================
 *
 * Android SELinux denies /proc/stat to untrusted apps (EACCES). The dispatcher
 * already tries the real host file first (desktop Linux / rooted Android) and
 * only lands here on failure, so the content below is rebuilt live from sysfs:
 *
 *   /sys/devices/system/cpu/cpu{N}/cpuidle/state{S}/time   idle residency in
 *       MICROSECONDS; the state count is SoC specific (2 on Exynos/Snapdragon,
 *       8 on MediaTek), so states are summed until the first unreadable one.
 *   /sys/devices/system/cpu/cpu{N}/cpufreq/{scaling_cur,scaling_min,scaling_max}_freq
 *       in kHz, used only by the NO_HZ_IDLE heuristic in synth_proc_stat().
 *
 * Math is integer-only (USER_HZ = 100 -> 1 jiffy = 10_000 us) because the
 * aarch64 build is -mgeneral-regs-only (NEON/FP insn count must stay 0).
 *
 * Tiers per core:
 *   Tier 2: idle_j = sum(state time) / 10_000 ; busy_j = total_j - idle_j
 *           preceded by a hybrid wake-poke (vproc_stat_poke_core) unless the
 *           core certainly stayed idle (frozen counter + parked + trusted gov).
 *   Tier 3: state0 unreadable (emulators, vendor EACCES, hot-unplugged cpu):
 *           busy_j = previous busy_j (0 if none), idle_j = total_j -> a live
 *           idle-ticking timeline, never a failed open.
 */

#define VPROC_STAT_MAX_CORES      64
#define VPROC_STAT_JIFFY_US       10000ULL         /* USER_HZ = 100 */
#define VPROC_STAT_NUM_MAX        999999999999ULL  /* 12-digit saturation: 317 years of jiffies */
#define VPROC_STAT_NUM_DIGITS     12U
#define VPROC_STAT_SUM_DIGITS     14U              /* 64 * VPROC_STAT_NUM_MAX < 10^14 */
#define VPROC_STAT_BTIME_MAX      99999999999LL    /* 11 digits (year 5138) */
#define VPROC_STAT_BTIME_FALLBACK 1700000000ULL
#define VPROC_CPUIDLE_MAX_STATES  32

/* Tail of synthesized /proc/stat; btime is spliced in dynamically. */
static const char k_stat_tail_pre[]  = "intr 0\nctxt 1000\nbtime ";
static const char k_stat_tail_post[] = "\nprocesses 100\nprocs_running 1\nprocs_blocked 0\n";

/* Previous-sample baselines for the monotonic guards and NO_HZ_IDLE detection.
 * Per-process state: each `top`/`htop` owns its own timeline, so separate
 * processes never cross-talk. Threads of one process racing on these are benign
 * (worst case one sample adopts the other's baseline) - no locks. */
static uint64_t s_stat_last_busy[VPROC_STAT_MAX_CORES];
static uint64_t s_stat_last_idle[VPROC_STAT_MAX_CORES];
static uint64_t s_stat_last_idle_us[VPROC_STAT_MAX_CORES];
static int       s_stat_have_last = 0;
/* Hybrid wake-poke state (per process): governor verdict per core (-1 unknown,
 * 0 untrusted, 1 utilization-driven) and CLOCK_MONOTONIC ms of the last poke. */
static int8_t    s_stat_gov_trusted[VPROC_STAT_MAX_CORES];
static uint64_t  s_stat_last_poke_ms[VPROC_STAT_MAX_CORES];
/* Test seams: cpuidle_disabled forces the Tier 3 path; poke_disabled forces
 * "could not poke" for every core. */
static volatile uint32_t s_vproc_cpuidle_disabled = 0U;
static volatile uint32_t s_vproc_stat_poke_disabled = 0U;

/* Read one decimal u64 from a sysfs file. Returns 0 on success, negative errno
 * otherwise. The transient FD is O_CLOEXEC and closed at once (same pattern as
 * detect_cpu_count). */
static int vproc_read_u64_file(const char *path, uint64_t *out) {
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return (int)fd;
    }
    char buf[32];
    long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)buf,
                          (long)(sizeof(buf) - 1U), 0, 0, 0);
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (nr <= 0) {
        return (nr < 0) ? (int)nr : -U_EIO;
    }
    buf[nr] = '\0';

    uint64_t val = 0;
    const char *p = buf;
    while (*p == ' ' || *p == '\t') {
        p++;
    }
    int digits = 0;
    while (*p >= '0' && *p <= '9') {
        val = val * 10ULL + (uint64_t)(*p - '0');
        p++;
        digits++;
    }
    if (digits == 0) {
        return -U_EINVAL;
    }
    *out = val;
    return 0;
}

/* Read /sys/devices/system/cpu/cpu<cpu><rel>; rel is a short literal suffix. */
/* Build /sys/devices/system/cpu/cpu<cpu><rel>; rel is a short literal suffix. */
static void vproc_cpu_path(char *path, size_t cap, int cpu, const char *rel) {
    size_t pos = 0;
    buf_append_str(path, cap, &pos, "/sys/devices/system/cpu/cpu");
    buf_append_u64(path, cap, &pos, (uint64_t)cpu);
    buf_append_str(path, cap, &pos, rel);
    path[pos] = '\0';
}

static int vproc_read_cpu_file(int cpu, const char *rel, uint64_t *out) {
    char path[96];
    vproc_cpu_path(path, sizeof(path) - 1U, cpu, rel);
    return vproc_read_u64_file(path, out);
}

/* Read one short whitespace/newline-terminated token from a sysfs file (e.g.
 * scaling_governor) into out[out_sz]. Returns 0 on success, negative errno
 * otherwise; the transient FD is O_CLOEXEC and closed at once. */
static int vproc_read_cpu_str(int cpu, const char *rel, char *out, size_t out_sz) {
    char path[96];
    vproc_cpu_path(path, sizeof(path) - 1U, cpu, rel);
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return (int)fd;
    }
    char buf[32];
    long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)buf,
                          (long)(sizeof(buf) - 1U), 0, 0, 0);
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (nr <= 0) {
        return (nr < 0) ? (int)nr : -U_EIO;
    }
    buf[nr] = '\0';
    size_t n = 0;
    while (n + 1U < out_sz && buf[n] != '\0' && buf[n] != '\n' && buf[n] != '\r' &&
           buf[n] != ' ' && buf[n] != '\t') {
        out[n] = buf[n];
        n++;
    }
    out[n] = '\0';
    return 0;
}

/* Sum cpuidle/state{0..N}/time (us) for one core; N is SoC specific, so the
 * loop stops at the first unreadable state. Returns 0 on success and negative
 * errno when state0 itself is unreadable (Tier 3); a later state missing is the
 * normal end of the table. */
static __attribute__((noinline)) int vproc_read_core_idle_us(int cpu, uint64_t *out_us) {
    uint64_t sum = 0;
    for (int state = 0; state < VPROC_CPUIDLE_MAX_STATES; state++) {
        char rel[32];
        size_t pos = 0;
        buf_append_str(rel, sizeof(rel) - 1U, &pos, "/cpuidle/state");
        buf_append_u64(rel, sizeof(rel) - 1U, &pos, (uint64_t)state);
        buf_append_str(rel, sizeof(rel) - 1U, &pos, "/time");
        rel[pos] = '\0';

        uint64_t v = 0;
        int rc = vproc_read_cpu_file(cpu, rel, &v);
        if (rc != 0) {
            if (state == 0) {
                return rc;
            }
            break;
        }
        sum += v;
    }
    *out_us = sum;
    return 0;
}

/* 1 when cpu sits at its cpufreq floor: cur/min/max all readable, min < max
 * (not a frequency-pinned policy) and cur <= min. Under utilization-driven
 * governors (schedutil) only idle cores park at scaling_min_freq. */
static __attribute__((noinline)) int vproc_core_freq_parked_at_min(int cpu) {
    uint64_t cur = 0;
    uint64_t min = 0;
    uint64_t max = 0;
    if (vproc_read_cpu_file(cpu, "/cpufreq/scaling_cur_freq", &cur) != 0 ||
        vproc_read_cpu_file(cpu, "/cpufreq/scaling_min_freq", &min) != 0 ||
        vproc_read_cpu_file(cpu, "/cpufreq/scaling_max_freq", &max) != 0) {
        return 0;
    }
    return (min < max && cur <= min) ? 1 : 0;
}

/* 1 when cpu's cpufreq governor is utilization-driven (schedutil, interactive,
 * ondemand, conservative): only then does "parked at scaling_min_freq" imply
 * "idle". Under `performance` the policy never sits at min; under `powersave` a
 * busy core sits at min and would be misclassified. Unreadable/other -> 0.
 * The verdict is cached per core (-1 unknown, 0 untrusted, 1 trusted) because
 * the governor rarely changes. */
static int vproc_core_governor_trusted(int cpu) {
    static int gov_init = 0;
    if (!gov_init) {
        u_memset(s_stat_gov_trusted, 0xff, sizeof(s_stat_gov_trusted));
        gov_init = 1;
    }
    int t = (int)s_stat_gov_trusted[cpu];
    if (t < 0) {
        char gov[32];
        t = 0;
        if (vproc_read_cpu_str(cpu, "/cpufreq/scaling_governor", gov, sizeof(gov)) == 0 &&
            (u_strcmp(gov, "schedutil") == 0 || u_strcmp(gov, "interactive") == 0 ||
             u_strcmp(gov, "ondemand") == 0 || u_strcmp(gov, "conservative") == 0)) {
            t = 1;
        }
        s_stat_gov_trusted[cpu] = (int8_t)t;
    }
    return t;
}

/* CLOCK_MONOTONIC in microseconds (0 if the clock is unusable). */
static uint64_t vproc_stat_mono_us(void) {
    u_timespec_t ts;
    ts.tv_sec = 0;
    ts.tv_nsec = 0;
    if (raw_syscall(U_NR_clock_gettime, U_CLOCK_MONOTONIC,
                    (long)(uintptr_t)&ts, 0, 0, 0, 0) == 0 &&
        ts.tv_sec >= 0 && ts.tv_nsec >= 0) {
        return (uint64_t)ts.tv_sec * 1000000ULL + (uint64_t)(ts.tv_nsec / 1000L);
    }
    return 0;
}

/* total_j = CLOCK_MONOTONIC(us) / 10_000. MONOTONIC (not BOOTTIME) matches
 * cpuidle, whose counters stop during suspend. */
static uint64_t vproc_stat_total_jiffies(void) {
    return vproc_stat_mono_us() / VPROC_STAT_JIFFY_US;
}

/* CPU affinity masks are little-endian byte arrays for sched_[sg]etaffinity on
 * all three targets (bit c lives in byte c >> 3, bit c & 7). 128 bytes covers
 * CONFIG_NR_CPUS up to 1024; the kernel accepts len >= its cpumask_size(). */
#define VPROC_STAT_AFFINITY_BYTES 128U
#define VPROC_STAT_POKE_MIN_MS    200ULL

static void vproc_mask_set_bit(uint8_t *mask, int cpu) {
    mask[cpu >> 3] |= (uint8_t)(1U << (cpu & 7));
}

static int vproc_mask_has_bit(const uint8_t *mask, int cpu) {
    return (mask[cpu >> 3] >> (cpu & 7)) & 1;
}

/* Hybrid wake-poke: migrate the calling thread to `cpu` so an idle core exits
 * idle (the kernel then flushes its cpuidle accounting), re-read CLOCK_MONOTONIC
 * and the cpuidle state times for that core, and ALWAYS restore `orig`.
 *
 * Physics: cpuidle/state<S>/time is updated only when the core EXITS idle, so
 * between two idle exits the counter is stale by the whole in-progress idle
 * period. The real /proc/stat never shows this because under NO_HZ it freezes
 * BOTH the idle and the busy counter of a sleeping core; we derive busy = wall
 * - idle, hence any idle-counter staleness turns into phantom busy (measured:
 * 4/16 samples at 1.5 s on Exynos 9825). Waking the core forces the flush.
 * Side effect: idle cores are woken for microseconds, rate-limited per core.
 *
 * Returns 1 with fresh *total_j / *idle_us when the core was poked and re-read,
 * 0 when it could not be poked (caller falls back to the stale-counter logic). */
static __attribute__((noinline)) int vproc_stat_poke_core(int cpu, const uint8_t *orig,
                                                          uint64_t *total_j,
                                                          uint64_t *idle_us) {
    uint8_t poke[VPROC_STAT_AFFINITY_BYTES];
    u_memset(poke, 0, sizeof(poke));
    vproc_mask_set_bit(poke, cpu);

    int ok = 0;
    if (raw_syscall(U_NR_sched_setaffinity, 0, (long)sizeof(poke),
                    (long)(uintptr_t)poke, 0, 0, 0) == 0) {
        uint64_t tj = vproc_stat_total_jiffies();
        uint64_t ius = 0;
        if (vproc_read_core_idle_us(cpu, &ius) == 0) {
            *total_j = tj;
            *idle_us = ius;
            ok = 1;
        }
    }
    /* Never leave the thread's affinity modified, even if the poke failed. */
    raw_syscall(U_NR_sched_setaffinity, 0, (long)VPROC_STAT_AFFINITY_BYTES,
                (long)(uintptr_t)orig, 0, 0, 0);
    return ok;
}

/* btime = CLOCK_REALTIME - CLOCK_BOOTTIME (seconds); static fallback on failure. */
static uint64_t vproc_stat_btime(void) {
    u_timespec_t rt;
    u_timespec_t bt;
    rt.tv_sec = 0;
    rt.tv_nsec = 0;
    bt.tv_sec = 0;
    bt.tv_nsec = 0;
    if (raw_syscall(U_NR_clock_gettime, U_CLOCK_REALTIME,
                    (long)(uintptr_t)&rt, 0, 0, 0, 0) == 0 &&
        raw_syscall(U_NR_clock_gettime, U_CLOCK_BOOTTIME,
                    (long)(uintptr_t)&bt, 0, 0, 0, 0) == 0) {
        int64_t btime = (int64_t)rt.tv_sec - (int64_t)bt.tv_sec;
        if (btime > 0 && btime <= VPROC_STAT_BTIME_MAX) {
            return (uint64_t)btime;
        }
    }
    return VPROC_STAT_BTIME_FALLBACK;
}

/* Append "<busy> 0 0 <idle> 0 0 0 0 0 0\n": exactly 10 numeric fields, all
 * non-idle time reported as user (honest busy-vs-idle only). */
static void vproc_stat_append_record(char *out, size_t cap, size_t *pos,
                                     uint64_t busy, uint64_t idle) {
    buf_append_u64(out, cap, pos, busy);
    buf_append_str(out, cap, pos, " 0 0 ");
    buf_append_u64(out, cap, pos, idle);
    buf_append_str(out, cap, pos, " 0 0 0 0 0 0\n");
}

/* Byte bounds of one synthesized line given the saturated numbers above:
 *   aggregate: "cpu  " + <sum_busy:14> + " 0 0 " + <sum_idle:14> + " 0 0 0 0 0 0\n"
 *   per core : "cpu" + <2 digits> + " " + <busy:12> + " 0 0 " + <idle:12> + " 0 0 0 0 0 0\n"
 *   tail     : k_stat_tail_pre + <btime:11> + k_stat_tail_post */
#define VPROC_STAT_AGG_LINE_MAX \
    (5U + VPROC_STAT_SUM_DIGITS + 5U + VPROC_STAT_SUM_DIGITS + 14U)
#define VPROC_STAT_CORE_LINE_MAX \
    (3U + 2U + 1U + VPROC_STAT_NUM_DIGITS + 5U + VPROC_STAT_NUM_DIGITS + 14U)
#define VPROC_STAT_TAIL_MAX \
    ((sizeof(k_stat_tail_pre) - 1U) + 11U + (sizeof(k_stat_tail_post) - 1U))
#define VPROC_STAT_SIZE_MAX \
    (VPROC_STAT_AGG_LINE_MAX + 64U * VPROC_STAT_CORE_LINE_MAX + VPROC_STAT_TAIL_MAX)

/* Proves the 64-core worst case fits the 4096-byte scratch misc buffer. */
_Static_assert(VPROC_STAT_SIZE_MAX <= sizeof(((ulexec_scratch_t *)0)->misc),
               "synth_proc_stat worst case must fit ulexec_scratch_t.misc");

/* I/O-free arithmetic UPPER BOUND of synthesized /proc/stat for any ncpus <= 64
 * (feeds st_size via vproc_synth_size). Numbers are saturated in
 * synth_proc_stat(), so 12 digits per core and 14 digits per aggregate sum
 * (64 * 999,999,999,999) are hard bounds. A 20-digit bound would not fit:
 * 64 * 65 + 64 + 84 = 4368 B > 4096 B. */
static size_t measure_proc_stat_size(void) {
    int ncpus = vproc_effective_ncpus();
    size_t total = VPROC_STAT_AGG_LINE_MAX + VPROC_STAT_TAIL_MAX;
    for (int i = 0; i < ncpus; i++) {
        total += VPROC_STAT_CORE_LINE_MAX;
    }
    return total;
}

static __attribute__((noinline)) long synth_proc_stat(int flags) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    char  *out = sc->misc;
    size_t cap = sizeof(sc->misc);
    int    ncpus = vproc_effective_ncpus();
    if (ncpus > VPROC_STAT_MAX_CORES) {
        ncpus = VPROC_STAT_MAX_CORES;
    }

    /* Per-core (busy, idle) pairs are staged in path_a (1024 B) so the aggregate
     * line can lead the output without a second pass over sysfs. */
    uint64_t *cores = (uint64_t *)(void *)sc->path_a;
    uint64_t total_j = vproc_stat_total_jiffies();
    uint64_t now_ms = vproc_stat_mono_us() / 1000ULL;
    int      have_prev = s_stat_have_last;
    uint64_t sum_busy = 0;
    uint64_t sum_idle = 0;

    /* Affinity of the calling thread, captured once: a core is poked only when
     * the app already allows it (pinning / background cpusets are respected).
     * sched_getaffinity returns the number of mask bytes written (> 0). */
    uint8_t orig_mask[VPROC_STAT_AFFINITY_BYTES];
    u_memset(orig_mask, 0, sizeof(orig_mask));
    int orig_ok = 0;
    if (!s_vproc_stat_poke_disabled &&
        raw_syscall(U_NR_sched_getaffinity, 0, (long)sizeof(orig_mask),
                    (long)(uintptr_t)orig_mask, 0, 0, 0) > 0) {
        orig_ok = 1;
    }

    for (int i = 0; i < ncpus; i++) {
        uint64_t idle_us = 0;
        uint64_t busy_j = 0;
        uint64_t idle_j = 0;
        uint64_t core_total_j = total_j;

        int rc = (s_vproc_cpuidle_disabled != 0U)
                     ? -U_ENOENT : vproc_read_core_idle_us(i, &idle_us);
        if (rc != 0) {
            /* Tier 3: keep the last busy value and preserve busy_j + idle_j == total_j
             * so returning to Tier 2 never overshoots s_stat_last_idle[i] by +busy_j. */
            busy_j = s_stat_last_busy[i];
            idle_j = (total_j > busy_j) ? (total_j - busy_j) : s_stat_last_idle[i];
        } else {
            /* NO_HZ_IDLE phantom-busy mitigation. The kernel updates
             * cpuidle/state<S>/time only when the core EXITS idle (see
             * vproc_stat_poke_core). A core whose counter is frozen since the
             * previous read AND parked at scaling_min_freq under a
             * utilization-driven governor (only idle cores sit there) certainly
             * stayed idle for the whole window: report it IDLE (busy keeps its
             * previous value, idle advances with total_j - busy_j) without
             * touching it. Every other core carries a possibly stale counter,
             * so poke it for a fresh flush when allowed; otherwise (rate limit,
             * cpu not in the app's affinity set, getaffinity failed, poke
             * rejected, no previous sample) fall back to: frozen+parked+trusted
             * -> IDLE, plain formula otherwise (a pinned burn loop still shows
             * 100%). */
            int frozen = (have_prev && idle_us == s_stat_last_idle_us[i]) ? 1 : 0;
            int stayed_idle = (frozen && vproc_core_freq_parked_at_min(i) &&
                               vproc_core_governor_trusted(i)) ? 1 : 0;
            int poked = 0;
            if (!stayed_idle && orig_ok && vproc_mask_has_bit(orig_mask, i) &&
                now_ms - s_stat_last_poke_ms[i] >= VPROC_STAT_POKE_MIN_MS) {
                s_stat_last_poke_ms[i] = now_ms;
                poked = vproc_stat_poke_core(i, orig_mask, &core_total_j, &idle_us);
            }
            if (!poked && stayed_idle) {
                busy_j = s_stat_last_busy[i];
                idle_j = (total_j > busy_j) ? (total_j - busy_j) : s_stat_last_idle[i];
            } else {
                idle_j = idle_us / VPROC_STAT_JIFFY_US;
                busy_j = (core_total_j > idle_j) ? core_total_j - idle_j : 0;
            }
        }

        /* Monotonic guards: readers (htop/top) must never see a decrease. */
        if (busy_j < s_stat_last_busy[i]) {
            busy_j = s_stat_last_busy[i];
        }
        if (idle_j < s_stat_last_idle[i]) {
            idle_j = s_stat_last_idle[i];
        }
        /* Saturation that keeps measure_proc_stat_size() a hard upper bound. */
        if (busy_j > VPROC_STAT_NUM_MAX) {
            busy_j = VPROC_STAT_NUM_MAX;
        }
        if (idle_j > VPROC_STAT_NUM_MAX) {
            idle_j = VPROC_STAT_NUM_MAX;
        }
        s_stat_last_busy[i]    = busy_j;
        s_stat_last_idle[i]    = idle_j;
        s_stat_last_idle_us[i] = idle_us;
        cores[2U * (size_t)i]       = busy_j;
        cores[2U * (size_t)i + 1U]  = idle_j;
        sum_busy += busy_j;
        sum_idle += idle_j;
    }
    s_stat_have_last = 1;
    vproc_loadavg_update(sum_busy, sum_idle, now_ms, ncpus);

    size_t pos = 0;
    buf_append_str(out, cap, &pos, "cpu  ");
    vproc_stat_append_record(out, cap, &pos, sum_busy, sum_idle);
    for (int i = 0; i < ncpus; i++) {
        buf_append_str(out, cap, &pos, "cpu");
        buf_append_u64(out, cap, &pos, (uint64_t)i);
        buf_append_bytes(out, cap, &pos, " ", 1);
        vproc_stat_append_record(out, cap, &pos, cores[2U * (size_t)i],
                                 cores[2U * (size_t)i + 1U]);
    }
    buf_append_bytes(out, cap, &pos, k_stat_tail_pre, sizeof(k_stat_tail_pre) - 1U);
    buf_append_u64(out, cap, &pos, vproc_stat_btime());
    buf_append_bytes(out, cap, &pos, k_stat_tail_post, sizeof(k_stat_tail_post) - 1U);

    long fd = create_memfd_with_content("stat", out, pos, flags);
    ulexec_release_scratch(sc);
    return fd;
}

static size_t format_sys_cpu_range(char *buf, size_t cap) {
    int ncpus = vproc_effective_ncpus();
    size_t pos = 0;
    if (ncpus <= 1) {
        buf_append_bytes(buf, cap, &pos, "0\n", 2U);
    } else {
        buf_append_str(buf, cap, &pos, "0-");
        buf_append_u64(buf, cap, &pos, (uint64_t)(ncpus - 1));
        buf_append_bytes(buf, cap, &pos, "\n", 1U);
    }
    return pos;
}

/* Wave 3A #27: Filter host /proc/stat to lmkd_fake_cpus cores when readable
 * (desktop Linux / permissive Android); falls back to synth_proc_stat() when
 * SELinux returns EACCES (Android). */
static __attribute__((noinline)) long synth_proc_stat_or_filtered(int flags) {
    if (g_state.lmkd_fake_cpus == 0U) {
        return synth_proc_stat(flags);
    }
    long hfd = raw_syscall(U_NR_openat, U_AT_FDCWD,
                           (long)(uintptr_t)"/proc/stat",
                           U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (hfd < 0) {
        return synth_proc_stat(flags);
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
        return -U_ENOMEM;
    }
    /* Read host /proc/stat line-by-line into sc->misc (capped to sizeof(sc->misc)). */
    char   *in_buf = sc->path_a;
    char   *out    = sc->misc;
    size_t  out_cap = sizeof(sc->misc);
    size_t  out_pos = 0U;
    size_t  in_len  = 0U;
    uint32_t max_c  = g_state.lmkd_fake_cpus;
    int eof = 0;
    while (!eof) {
        if (in_len < sizeof(sc->path_a)) {
            long nr = raw_syscall(U_NR_read, hfd,
                                  (long)(uintptr_t)(in_buf + in_len),
                                  (long)(sizeof(sc->path_a) - in_len), 0, 0, 0);
            if (nr == -U_EINTR) continue;
            if (nr <= 0) {
                eof = 1;
            } else {
                in_len += (size_t)nr;
            }
        }
        size_t consumed = 0U;
        while (consumed < in_len) {
            size_t nl = consumed;
            while (nl < in_len && in_buf[nl] != '\n') nl++;
            if (nl == in_len && !eof && in_len < sizeof(sc->path_a)) {
                break;
            }
            size_t llen = (nl < in_len) ? (nl - consumed + 1U) : (in_len - consumed);
            const char *line = in_buf + consumed;
            int keep = 1;
            if (llen >= 4U && line[0] == 'c' && line[1] == 'p' && line[2] == 'u' &&
                line[3] >= '0' && line[3] <= '9') {
                uint32_t cid = 0U;
                size_t k = 3U;
                while (k < llen && line[k] >= '0' && line[k] <= '9') {
                    if (cid < 10000U) cid = cid * 10U + (uint32_t)(line[k] - '0');
                    k++;
                }
                if (cid >= max_c) {
                    keep = 0;
                }
            }
            if (keep && out_pos < out_cap) {
                size_t cp = (llen <= out_cap - out_pos) ? llen : (out_cap - out_pos);
                u_memcpy(out + out_pos, line, cp);
                out_pos += cp;
            }
            consumed += llen;
        }
        if (consumed > 0U && consumed < in_len) {
            u_memmove(in_buf, in_buf + consumed, in_len - consumed);
            in_len -= consumed;
        } else if (consumed >= in_len) {
            in_len = 0U;
        }
    }
    raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
    long rfd = create_memfd_with_content("stat", out, out_pos, flags);
    ulexec_release_scratch(sc);
    return rfd;
}

static int vproc_meminfo_should_scale_key(const char *line, size_t klen) {
    static const char *const keys[] = {
        "MemFree:", "MemAvailable:", "Buffers:", "Cached:", "SwapCached:",
        "Active:", "Inactive:", "Active(anon):", "Inactive(anon):",
        "Active(file):", "Inactive(file):", "Shmem:", "Slab:",
        "SReclaimable:", "SUnreclaim:", "Committed_AS:", "CommitLimit:"
    };
    for (size_t i = 0U; i < sizeof(keys) / sizeof(keys[0]); i++) {
        size_t kl = u_strlen(keys[i]);
        if (klen == kl && u_memcmp(line, keys[i], kl) == 0) {
            return 1;
        }
    }
    return 0;
}

static void vproc_append_meminfo_line(
    char *out, size_t cap, size_t *pos, const char *key, size_t klen, uint64_t kb
) {
    char num[32];
    size_t nlen = 0U;
    buf_append_u64(num, sizeof(num), &nlen, kb);
    buf_append_bytes(out, cap, pos, key, klen);
    size_t pad = (klen + nlen < 24U) ? (24U - klen - nlen) : 1U;
    for (size_t i = 0U; i < pad; i++) {
        buf_append_bytes(out, cap, pos, " ", 1U);
    }
    buf_append_bytes(out, cap, pos, num, nlen);
    buf_append_str(out, cap, pos, " kB\n");
}

/* Wave 3A #27: Virtual /proc/meminfo scaled cleanly to g_state.lmkd_fake_ram. */
static __attribute__((noinline)) long synth_proc_meminfo(int flags) {
    uint64_t fake_kb = g_state.lmkd_fake_ram / 1024ULL;
    if (fake_kb < 4096ULL) {
        fake_kb = 4096ULL;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    char  *in_buf  = sc->path_a;
    char  *out     = sc->misc;
    size_t out_cap = sizeof(sc->misc);
    size_t out_pos = 0U;

    long hfd = raw_syscall(U_NR_openat, U_AT_FDCWD,
                           (long)(uintptr_t)"/proc/meminfo",
                           U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (hfd < 0) {
        vproc_append_meminfo_line(out, out_cap, &out_pos, "MemTotal:", 9U, fake_kb);
        vproc_append_meminfo_line(out, out_cap, &out_pos, "MemFree:", 8U, fake_kb / 2ULL);
        vproc_append_meminfo_line(out, out_cap, &out_pos, "MemAvailable:", 13U, (fake_kb * 3ULL) / 4ULL);
        vproc_append_meminfo_line(out, out_cap, &out_pos, "Buffers:", 8U, fake_kb / 16ULL);
        vproc_append_meminfo_line(out, out_cap, &out_pos, "Cached:", 7U, fake_kb / 8ULL);
        vproc_append_meminfo_line(out, out_cap, &out_pos, "SwapTotal:", 10U, 0ULL);
        vproc_append_meminfo_line(out, out_cap, &out_pos, "SwapFree:", 9U, 0ULL);
        long rfd = create_memfd_with_content("meminfo", out, out_pos, flags);
        ulexec_release_scratch(sc);
        return rfd;
    }

    size_t in_len = 0U;
    int eof = 0;
    uint64_t host_total_kb = 0ULL;
    uint64_t scaled_free_kb = 0ULL;
    while (!eof) {
        if (in_len < sizeof(sc->path_a)) {
            long nr = raw_syscall(U_NR_read, hfd,
                                  (long)(uintptr_t)(in_buf + in_len),
                                  (long)(sizeof(sc->path_a) - in_len), 0, 0, 0);
            if (nr == -U_EINTR) continue;
            if (nr <= 0) {
                eof = 1;
            } else {
                in_len += (size_t)nr;
            }
        }
        size_t consumed = 0U;
        while (consumed < in_len) {
            size_t nl = consumed;
            while (nl < in_len && in_buf[nl] != '\n') nl++;
            if (nl == in_len && !eof && in_len < sizeof(sc->path_a)) {
                break;
            }
            size_t llen = (nl < in_len) ? (nl - consumed + 1U) : (in_len - consumed);
            const char *line = in_buf + consumed;
            size_t colon = 0U;
            while (colon < llen && line[colon] != ':') colon++;
            if (colon < llen && line[colon] == ':') {
                size_t klen = colon + 1U;
                const char *vp = line + klen;
                const char *vend = line + llen;
                while (vp < vend && (*vp == ' ' || *vp == '\t')) vp++;
                uint64_t val = 0ULL;
                int has_num = 0;
                while (vp < vend && *vp >= '0' && *vp <= '9') {
                    has_num = 1;
                    if (val < (UINT64_MAX / 10ULL)) {
                        val = val * 10ULL + (uint64_t)(*vp - '0');
                    }
                    vp++;
                }
                if (has_num && klen == 9U && u_memcmp(line, "MemTotal:", 9U) == 0) {
                    host_total_kb = val;
                    vproc_append_meminfo_line(out, out_cap, &out_pos, "MemTotal:", 9U, fake_kb);
                    consumed += llen;
                    continue;
                }
                if (has_num && vproc_meminfo_should_scale_key(line, klen)) {
                    uint64_t nv = val;
                    if (host_total_kb > 0ULL && val > 0ULL) {
                        /* Overflow-safe proportional scale (val <= 10^9 kB). */
                        if (val <= 0xFFFFFFFFULL && fake_kb <= 0xFFFFFFFFULL) {
                            nv = (val * fake_kb) / host_total_kb;
                        } else {
                            nv = (val / 1024ULL) * fake_kb / (host_total_kb / 1024ULL + 1ULL);
                        }
                        if (nv == 0ULL) nv = 1ULL;
                    }
                    if (nv > fake_kb) nv = fake_kb;
                    if (klen == 8U && u_memcmp(line, "MemFree:", 8U) == 0) {
                        scaled_free_kb = nv;
                    } else if (klen == 13U && u_memcmp(line, "MemAvailable:", 13U) == 0) {
                        if (nv < scaled_free_kb) nv = scaled_free_kb;
                    }
                    vproc_append_meminfo_line(out, out_cap, &out_pos, line, klen, nv);
                    consumed += llen;
                    continue;
                }
            }
            buf_append_bytes(out, out_cap, &out_pos, line, llen);
            consumed += llen;
        }
        if (consumed > 0U && consumed < in_len) {
            u_memmove(in_buf, in_buf + consumed, in_len - consumed);
            in_len -= consumed;
        } else if (consumed >= in_len) {
            in_len = 0U;
        }
    }
    raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
    long rfd = create_memfd_with_content("meminfo", out, out_pos, flags);
    ulexec_release_scratch(sc);
    return rfd;
}

/* Wave 3A #27: Virtual /proc/cpuinfo capped to g_state.lmkd_fake_cpus processor blocks. */
static __attribute__((noinline)) long synth_proc_cpuinfo(int flags) {
    uint32_t max_c = g_state.lmkd_fake_cpus;
    if (max_c == 0U) {
        max_c = 1U;
    }
    long hfd = raw_syscall(U_NR_openat, U_AT_FDCWD,
                           (long)(uintptr_t)"/proc/cpuinfo",
                           U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (hfd < 0) {
        return hfd;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
        return -U_ENOMEM;
    }
    char  *in_buf  = sc->path_a;
    char  *out     = sc->misc;
    size_t out_cap = sizeof(sc->misc);
    size_t out_pos = 0U;
    size_t in_len  = 0U;
    uint32_t seen  = 0U;
    int skipping   = 0;
    int eof        = 0;

    while (!eof) {
        if (in_len < sizeof(sc->path_a)) {
            long nr = raw_syscall(U_NR_read, hfd,
                                  (long)(uintptr_t)(in_buf + in_len),
                                  (long)(sizeof(sc->path_a) - in_len), 0, 0, 0);
            if (nr == -U_EINTR) continue;
            if (nr <= 0) {
                eof = 1;
            } else {
                in_len += (size_t)nr;
            }
        }
        size_t consumed = 0U;
        while (consumed < in_len) {
            size_t nl = consumed;
            while (nl < in_len && in_buf[nl] != '\n') nl++;
            if (nl == in_len && !eof && in_len < sizeof(sc->path_a)) {
                break;
            }
            size_t llen = (nl < in_len) ? (nl - consumed + 1U) : (in_len - consumed);
            const char *line = in_buf + consumed;
            if (llen >= 9U && u_memcmp(line, "processor", 9U) == 0 &&
                (line[9] == '\t' || line[9] == ' ' || line[9] == ':')) {
                if (seen < max_c) {
                    skipping = 0;
                    seen++;
                } else {
                    skipping = 1;
                }
            } else if (skipping &&
                       ((llen >= 8U && u_memcmp(line, "Hardware", 8U) == 0) ||
                        (llen >= 8U && u_memcmp(line, "Revision", 8U) == 0) ||
                        (llen >= 6U && u_memcmp(line, "Serial", 6U) == 0))) {
                skipping = 0;
            }
            if (!skipping) {
                buf_append_bytes(out, out_cap, &out_pos, line, llen);
            }
            consumed += llen;
        }
        if (consumed > 0U && consumed < in_len) {
            u_memmove(in_buf, in_buf + consumed, in_len - consumed);
            in_len -= consumed;
        } else if (consumed >= in_len) {
            in_len = 0U;
        }
    }
    raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
    long rfd = create_memfd_with_content("cpuinfo", out, out_pos, flags);
    ulexec_release_scratch(sc);
    return rfd;
}

static int vproc_str_contains(const char *haystack, const char *needle) {
    if (!haystack || !needle || needle[0] == '\0') {
        return 0;
    }
    size_t nlen = u_strlen(needle);
    size_t hlen = u_strlen(haystack);
    if (hlen < nlen) {
        return 0;
    }
    for (size_t i = 0U; i + nlen <= hlen; i++) {
        if (u_memcmp(haystack + i, needle, nlen) == 0) {
            return 1;
        }
    }
    return 0;
}

static char              g_self_host_exe[ULEXEC_MAX_PATH];
static size_t            g_self_host_exe_len   = 0U;
static volatile uint32_t g_self_host_exe_state = 0U; /* 0=uninit, 1=initing, 2=ready */

static __attribute__((noinline)) void vproc_init_self_host_exe(void) {
    if (u_atomic_load32_acq(&g_self_host_exe_state) == 2U) {
        return;
    }
    if (u_atomic_cas32(&g_self_host_exe_state, 0U, 1U) == 0U) {
        long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD,
                             (long)(uintptr_t)"/proc/self/exe",
                             (long)(uintptr_t)g_self_host_exe,
                             (long)(sizeof(g_self_host_exe) - 1U), 0, 0);
        if (n > 0) {
            size_t len = (size_t)n;
            if (len > 10U && u_memcmp(g_self_host_exe + len - 10U, " (deleted)", 10U) == 0) {
                len -= 10U;
            }
            g_self_host_exe[len] = '\0';
            g_self_host_exe_len = len;
        }
        u_atomic_store32_rel(&g_self_host_exe_state, 2U);
    } else {
        for (int spin = 0; spin < 10000; spin++) {
            if (u_atomic_load32_acq(&g_self_host_exe_state) == 2U) {
                break;
            }
            u_cpu_yield();
        }
    }
}

/* Return 1 if host_exe matches g_state.cfg.ulexec_bin or cached raw /proc/self/exe
 * (ignoring optional trailing " (deleted)"). */
static int vproc_is_uproot_exe_path(const char *host_exe) {
    if (!host_exe || host_exe[0] != '/') {
        return 0;
    }
    size_t hlen = u_strlen(host_exe);
    if (hlen > 10U && u_memcmp(host_exe + hlen - 10U, " (deleted)", 10U) == 0) {
        hlen -= 10U;
    }
    if (g_state.cfg.ulexec_bin[0] == '/') {
        size_t ulen = u_strlen(g_state.cfg.ulexec_bin);
        if (ulen > 10U &&
            u_memcmp(g_state.cfg.ulexec_bin + ulen - 10U, " (deleted)", 10U) == 0) {
            ulen -= 10U;
        }
        if (ulen == hlen && u_memcmp(host_exe, g_state.cfg.ulexec_bin, hlen) == 0) {
            return 1;
        }
    }
    if (u_atomic_load32_acq(&g_self_host_exe_state) != 2U) {
        vproc_init_self_host_exe();
    }
    if (u_atomic_load32_acq(&g_self_host_exe_state) == 2U &&
        g_self_host_exe_len > 0U &&
        g_self_host_exe_len == hlen &&
        u_memcmp(host_exe, g_self_host_exe, hlen) == 0) {
        return 1;
    }
    return 0;
}

static __attribute__((noinline))
int vproc_read_pid_stat(int32_t host_pid, uint64_t *out_starttime, int32_t *out_ppid);
static __attribute__((noinline))
int vproc_shm_proc_marker_valid(int32_t pid, uint64_t expected_starttime);

static __attribute__((noinline))
int vproc_shm_cred_marker_valid(int32_t pid, uint64_t expected_starttime) {
    if (pid <= 0 || expected_starttime == 0ULL || g_state.cfg.shm_dir[0] != '/') {
        return 0;
    }
    size_t dlen = u_strlen(g_state.cfg.shm_dir);
    while (dlen > 1U && g_state.cfg.shm_dir[dlen - 1U] == '/') {
        dlen--;
    }
    if (dlen <= 1U || dlen + 32U >= 208U) {
        return 0;
    }
    char path[208];
    size_t pos = 0U;
    buf_append_bytes(path, sizeof(path) - 1U, &pos, g_state.cfg.shm_dir, dlen);
    buf_append_str(path, sizeof(path) - 1U, &pos, "/.cred_");
    buf_append_u64(path, sizeof(path) - 1U, &pos, (uint64_t)(uint32_t)pid);
    path[pos] = '\0';

    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDONLY | U_O_NOFOLLOW | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return 0;
    }
    char cbuf[96];
    size_t total = 0U;
    while (total < sizeof(cbuf) - 1U) {
        long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)(cbuf + total),
                              (long)(sizeof(cbuf) - 1U - total), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            break;
        }
        total += (size_t)nr;
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (total == 0U) {
        return 0;
    }
    cbuf[total] = '\0';

    /* Format: <euid>,<egid>,<starttime>[,<drop_tick>]\n (also tolerates ':'). */
    const char *s = cbuf;
    if (*s < '0' || *s > '9') {
        return 0;
    }
    while (*s >= '0' && *s <= '9') s++;
    if (*s != ',' && *s != ':') {
        return 0;
    }
    s++;
    if (*s < '0' || *s > '9') {
        return 0;
    }
    while (*s >= '0' && *s <= '9') s++;
    if (*s != ',' && *s != ':') {
        return 0;
    }
    s++;
    if (*s < '0' || *s > '9') {
        return 0;
    }
    uint64_t fstart = 0ULL;
    while (*s >= '0' && *s <= '9') {
        fstart = fstart * 10ULL + (uint64_t)(*s - '0');
        s++;
    }
    return (fstart > 0ULL && fstart == expected_starttime) ? 1 : 0;
}

__attribute__((noinline)) int vproc_is_guest_pid(int32_t pid) {
    if (pid <= 0) {
        return 0;
    }
    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    if (my_pid > 0 && (long)pid == my_pid) {
        return 1;
    }
    if (g_state.supervisor_pid > 0 && pid == g_state.supervisor_pid) {
        return 0;
    }
    if (g_state.init_pid > 1 && pid == g_state.init_pid) {
        return 1;
    }
    if (my_pid > 0 && raw_syscall(U_NR_tgkill, my_pid, (long)pid, 0, 0, 0, 0) == 0) {
        return 1;
    }

    char exe_link[48];
    size_t lp = 0U;
    buf_append_str(exe_link, sizeof(exe_link) - 1U, &lp, "/proc/");
    buf_append_u64(exe_link, sizeof(exe_link) - 1U, &lp, (uint64_t)(uint32_t)pid);
    buf_append_str(exe_link, sizeof(exe_link) - 1U, &lp, "/exe");
    exe_link[lp] = '\0';

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    char small_exe[256];
    char *exe_buf  = sc ? sc->path_a : small_exe;
    size_t exe_cap = sc ? sizeof(sc->path_a) : sizeof(small_exe);
    long eln = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)exe_link,
                           (long)(uintptr_t)exe_buf, (long)(exe_cap - 1U), 0, 0);
    int matched = 0;
    if (eln > 0) {
        exe_buf[eln] = '\0';
        matched = vproc_is_uproot_exe_path(exe_buf) ? 1 : 0;
    }
    if (sc) {
        ulexec_release_scratch(sc);
    }
    if (eln > 0) {
        return matched;
    }
    if (eln == -U_EACCES || eln == -U_EPERM) {
        uint64_t st_ticks = 0ULL;
        if (vproc_read_pid_stat(pid, &st_ticks, NULL) == 0 && st_ticks > 0ULL) {
            if (vproc_shm_cred_marker_valid(pid, st_ticks) ||
                vproc_shm_proc_marker_valid(pid, st_ticks)) {
                return 1;
            }
        }
    }
    return 0;
}

static __attribute__((noinline))
int vproc_enoent_or_eacces_for_pid(int32_t pid, const char *tid_str, size_t tid_len) {
    char proc_dir[64];
    size_t pos = 0U;
    buf_append_str(proc_dir, sizeof(proc_dir) - 1U, &pos, "/proc/");
    buf_append_u64(proc_dir, sizeof(proc_dir) - 1U, &pos, (uint64_t)(uint32_t)pid);
    if (tid_str && tid_len > 0U && pos + 6U + tid_len < sizeof(proc_dir)) {
        buf_append_str(proc_dir, sizeof(proc_dir) - 1U, &pos, "/task/");
        buf_append_bytes(proc_dir, sizeof(proc_dir) - 1U, &pos, tid_str, tid_len);
    }
    proc_dir[pos] = '\0';
    vproc_stat_t pst;
    long sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)proc_dir,
                          (long)(uintptr_t)&pst, 0, 0, 0);
    if (sr == -U_ENOENT || sr == -U_ESRCH) {
        return -U_ENOENT;
    }
    return -U_EACCES;
}

static int vproc_is_sensitive_proc_leaf(const char *p) {
    if (!p || p[0] == '\0') {
        return 0;
    }
    if ((u_strncmp(p, "root", 4U) == 0 && (p[4] == '\0' || p[4] == '/')) ||
        (u_strncmp(p, "cwd", 3U) == 0 && (p[3] == '\0' || p[3] == '/')) ||
        (u_strncmp(p, "fd", 2U) == 0 && (p[2] == '\0' || p[2] == '/')) ||
        (u_strncmp(p, "fdinfo", 6U) == 0 && (p[6] == '\0' || p[6] == '/')) ||
        (u_strncmp(p, "map_files", 9U) == 0 && (p[9] == '\0' || p[9] == '/')) ||
        (u_strncmp(p, "attr", 4U) == 0 && (p[4] == '\0' || p[4] == '/'))) {
        return 1;
    }
    if (u_strcmp(p, "exe") == 0 ||
        u_strcmp(p, "cmdline") == 0 ||
        u_strcmp(p, "auxv") == 0 ||
        u_strcmp(p, "cgroup") == 0 ||
        u_strcmp(p, "environ") == 0 ||
        u_strcmp(p, "mounts") == 0 ||
        u_strcmp(p, "mountinfo") == 0 ||
        u_strcmp(p, "mountstats") == 0 ||
        u_strcmp(p, "maps") == 0 ||
        u_strcmp(p, "smaps") == 0 ||
        u_strcmp(p, "smaps_rollup") == 0 ||
        u_strcmp(p, "mem") == 0 ||
        u_strcmp(p, "pagemap") == 0) {
        return 1;
    }
    return 0;
}

__attribute__((noinline)) int vproc_check_host_proc_access(const char *vpath) {
    if (!vpath || vpath[0] != '/') {
        return 0;
    }
    if (g_state.virt_pid_ns_pending) {
        sigsys_check_pid_ns_adopt();
    }
    char alias_buf[256];
    if (vmnt_has_vproc_mounts()) {
        vpath = vmnt_vproc_alias(vpath, alias_buf, sizeof(alias_buf));
    }
    if (u_strncmp(vpath, "/proc/", 6U) != 0) {
        return 0;
    }
    const char *p = vpath + 6U;
    if (*p < '1' || *p > '9') {
        return 0;
    }
    uint64_t num = 0ULL;
    while (*p >= '0' && *p <= '9') {
        if (num <= 0x7fffffffULL) {
            num = num * 10ULL + (uint64_t)(*p - '0');
        }
        p++;
    }
    if (*p != '/' || num == 0ULL || num > 0x7fffffffULL) {
        return 0;
    }
    p++;

    const char *tid_str = NULL;
    size_t tid_len = 0U;
    if (u_strncmp(p, "task/", 5U) == 0) {
        const char *tp = p + 5U;
        if (*tp >= '1' && *tp <= '9') {
            const char *ts = tp;
            while (*tp >= '0' && *tp <= '9') {
                tp++;
            }
            if (*tp == '/') {
                tid_str = ts;
                tid_len = (size_t)(tp - ts);
                p = tp + 1;
            }
        }
    }

    if (!vproc_is_sensitive_proc_leaf(p)) {
        return 0;
    }

    int32_t pid = (int32_t)num;
    if (pid == 1 && g_state.init_pid > 1) {
        return 0;
    }
    if (vproc_is_guest_pid(pid)) {
        return 0;
    }
    return vproc_enoent_or_eacces_for_pid(pid, tid_str, tid_len);
}

/* Format unlinked emulated guest memfd backing path into "/memfd:<name>". */
static size_t vproc_format_tdmemfd_maps(const char *raw, size_t raw_len,
                                        char *out, size_t out_cap) {
    static const char needle[] = "/.tdmemfd_";
    const size_t nlen = sizeof(needle) - 1U;
    if (!out || out_cap < 16U) {
        return 0U;
    }
    const char *match = NULL;
    if (raw && raw_len >= nlen) {
        for (size_t i = raw_len - nlen + 1U; i > 0U; i--) {
            if (u_memcmp(raw + (i - 1U), needle, nlen) == 0) {
                match = raw + (i - 1U);
                break;
            }
        }
    }
    const char *enc = NULL;
    const char *end = NULL;
    if (match) {
        const char *p = match + nlen;
        const char *e = raw + raw_len;
        if ((size_t)(e - p) >= 10U && u_memcmp(e - 10U, " (deleted)", 10U) == 0) {
            e -= 10U;
        }
        const char *d1 = p;
        while (p < e && *p >= '0' && *p <= '9') {
            p++;
        }
        if (p > d1 && p < e && *p == '_') {
            p++;
            const char *d2 = p;
            while (p < e && *p >= '0' && *p <= '9') {
                p++;
            }
            if (p > d2 && p < e && *p == '_') {
                p++;
                enc = p;
                end = e;
            }
        }
    }
    size_t pos = 0U;
    size_t max_out = out_cap - 1U;
    buf_append_bytes(out, max_out, &pos, "/memfd:", 7U);
    if (enc && enc < end) {
        const char *p = enc;
        while (p < end && pos < max_out) {
            if (*p == '%' && p + 2 < end) {
                if (p[1] == '2' && (p[2] == 'F' || p[2] == 'f')) {
                    out[pos++] = '/';
                    p += 3;
                    continue;
                }
                if (p[1] == '2' && p[2] == '5') {
                    out[pos++] = '%';
                    p += 3;
                    continue;
                }
            }
            out[pos++] = *p++;
        }
    } else {
        buf_append_bytes(out, max_out, &pos, "anon", 4U);
    }
    out[pos] = '\0';
    return pos;
}

static __attribute__((noinline)) int vproc_lookup_uphl_vpath(
    const char *uphl_vpath,
    char       *dst,
    size_t      dst_cap
) {
    char vbuf2[ULEXEC_MAX_PATH];
    if (vfs_uphl_lookup_guest_vpath(uphl_vpath, vbuf2, sizeof(vbuf2)) == 0 &&
        vbuf2[0] == '/') {
        u_strcpy_safe(dst, dst_cap, vbuf2);
        return 0;
    }
    return -U_ENOENT;
}

/* Rewrite a single /proc/<pid>/maps line: sanitize uproot binary, internal
 * runtime paths, unlinked guest memfds, and .uphl_store backings via
 * vfs_host_to_virtual(), preserving all other columns and optional " (deleted)". */
static void maps_emit_line(vproc_outbuf_t *ob, char *line, size_t llen,
                           char *vbuf, size_t vbuf_cap,
                           const char *exe_vpath, const char *exe_uphl_vpath,
                           int is_self) {
    (void)is_self;
    size_t content_len = llen;
    int has_nl = 0;
    if (content_len > 0U && line[content_len - 1U] == '\n') {
        content_len--;
        has_nl = 1;
    }

    size_t i = 0U;
    for (int field = 0; field < 5; field++) {
        while (i < content_len && (line[i] == ' ' || line[i] == '\t')) {
            i++;
        }
        if (i >= content_len) {
            break;
        }
        while (i < content_len && line[i] != ' ' && line[i] != '\t') {
            i++;
        }
    }
    while (i < content_len && (line[i] == ' ' || line[i] == '\t')) {
        i++;
    }

    if (i < content_len && line[i] == '/') {
        char end_saved = line[content_len];
        line[content_len] = '\0';
        const char *full_path = line + i;
        size_t full_len = content_len - i;
        size_t plen = full_len;
        int is_deleted = 0;
        if (plen > 10U && u_memcmp(full_path + plen - 10U, " (deleted)", 10U) == 0) {
            plen -= 10U;
            is_deleted = 1;
        }

        const char *mapped = NULL;
        int emit_deleted = is_deleted;

        if (vproc_is_uproot_exe_path(full_path)) {
            mapped = "[uproot]";
            emit_deleted = 0;
        } else if (vfs_is_unlinked_guest_memfd_path(full_path)) {
            if (vproc_format_tdmemfd_maps(full_path, full_len, vbuf, vbuf_cap) > 0U) {
                mapped = vbuf;
                emit_deleted = 1;
            } else {
                mapped = "[anon:memfd]";
                emit_deleted = 0;
            }
        } else {
            char saved = line[i + plen];
            line[i + plen] = '\0';
            const char *mpath = line + i;
            if (vfs_is_internal_runtime_host_path(mpath) ||
                vproc_str_contains(mpath, "/.tdmemfd_vp_")) {
                mapped = "[anon:uproot]";
                emit_deleted = 0;
            } else if (vfs_host_to_virtual(mpath, vbuf, vbuf_cap) == 0) {
                if (exe_uphl_vpath && exe_uphl_vpath[0] == '/' &&
                    exe_vpath && exe_vpath[0] == '/' &&
                    u_strcmp(vbuf, exe_uphl_vpath) == 0) {
                    mapped = exe_vpath;
                } else if (vfs_is_uphl_data_basename(vbuf)) {
                    if (vproc_lookup_uphl_vpath(vbuf, vbuf, vbuf_cap) == 0) {
                        mapped = vbuf;
                    } else {
                        mapped = "[anon:file]";
                        emit_deleted = 0;
                    }
                } else {
                    mapped = vbuf;
                }
            } else if (vproc_str_contains(mpath, "/data/data/") ||
                       vproc_str_contains(mpath, "com.termux") ||
                       vproc_str_contains(mpath, "/.tdmemfd_vp_")) {
                /* Untranslated host runtime/binary path on an uproot process: never leak
                 * Android/Termux host internals (mounted guest paths already matched above). */
                mapped = "[anon:uproot]";
                emit_deleted = 0;
            }
            line[i + plen] = saved;
        }
        line[content_len] = end_saved;

        if (mapped != NULL) {
            outbuf_write(ob, line, i);
            outbuf_write_str(ob, mapped);
            if (emit_deleted) {
                outbuf_write(ob, " (deleted)", 10U);
            }
            if (has_nl) {
                outbuf_write(ob, "\n", 1U);
            }
            return;
        }
    }

    outbuf_write(ob, line, llen);
}

static int parse_status_pid_value(const char *p, size_t rem, uint64_t *out_val) {
    size_t i = 0U;
    while (i < rem && (p[i] == ' ' || p[i] == '\t')) {
        i++;
    }
    if (i >= rem || p[i] < '0' || p[i] > '9') {
        return 0;
    }
    uint64_t val = 0ULL;
    while (i < rem && p[i] >= '0' && p[i] <= '9') {
        if (val < 0xffffffffULL) {
            val = val * 10ULL + (uint64_t)(p[i] - '0');
        }
        i++;
    }
    while (i < rem && (p[i] == ' ' || p[i] == '\t' || p[i] == '\r')) {
        i++;
    }
    if (i < rem && p[i] != '\n' && p[i] != '\0') {
        return 0;
    }
    *out_val = val;
    return 1;
}

static void status_emit_cap_line(vproc_outbuf_t *ob, const char *prefix,
                                 uint64_t val, char *tmp, size_t tmp_cap) {
    size_t pos = 0U;
    buf_append_str(tmp, tmp_cap, &pos, prefix);
    buf_append_hex16(tmp, tmp_cap, &pos, val);
    buf_append_bytes(tmp, tmp_cap, &pos, "\n", 1U);
    outbuf_write(ob, tmp, pos);
}

/* Rewrite virtualized Uid/Gid/Groups/Cap* and Pid/Tgid/PPid/NSpid lines in /proc/self/status. */
static void status_emit_line(vproc_outbuf_t *ob, const char *line, size_t llen,
                             char *tmp, size_t tmp_cap,
                             int *io_seen_nspid, int *io_emitted_pid1) {
    int fake_root = ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
                     (g_state.virt_ns_mask & U_CLONE_NEWUSER)) ? 1 : 0;
    int32_t init_pid = g_state.init_pid;

    if (io_seen_nspid && llen >= 6U && u_memcmp(line, "NSpid:", 6U) == 0) {
        *io_seen_nspid = 1;
    }

    if (fake_root) {
        if (llen >= 4U && u_memcmp(line, "Uid:", 4U) == 0) {
            size_t pos = 0U;
            buf_append_str(tmp, tmp_cap, &pos, "Uid:\t");
            buf_append_u64(tmp, tmp_cap, &pos, (uint64_t)g_state.virt_uid);
            buf_append_bytes(tmp, tmp_cap, &pos, "\t", 1U);
            buf_append_u64(tmp, tmp_cap, &pos, (uint64_t)g_state.virt_euid);
            buf_append_bytes(tmp, tmp_cap, &pos, "\t", 1U);
            buf_append_u64(tmp, tmp_cap, &pos, (uint64_t)g_state.virt_suid);
            buf_append_bytes(tmp, tmp_cap, &pos, "\t", 1U);
            buf_append_u64(tmp, tmp_cap, &pos, (uint64_t)g_state.virt_fsuid);
            buf_append_bytes(tmp, tmp_cap, &pos, "\n", 1U);
            outbuf_write(ob, tmp, pos);
            return;
        }
        if (llen >= 4U && u_memcmp(line, "Gid:", 4U) == 0) {
            size_t pos = 0U;
            buf_append_str(tmp, tmp_cap, &pos, "Gid:\t");
            buf_append_u64(tmp, tmp_cap, &pos, (uint64_t)g_state.virt_gid);
            buf_append_bytes(tmp, tmp_cap, &pos, "\t", 1U);
            buf_append_u64(tmp, tmp_cap, &pos, (uint64_t)g_state.virt_egid);
            buf_append_bytes(tmp, tmp_cap, &pos, "\t", 1U);
            buf_append_u64(tmp, tmp_cap, &pos, (uint64_t)g_state.virt_sgid);
            buf_append_bytes(tmp, tmp_cap, &pos, "\t", 1U);
            buf_append_u64(tmp, tmp_cap, &pos, (uint64_t)g_state.virt_fsgid);
            buf_append_bytes(tmp, tmp_cap, &pos, "\n", 1U);
            outbuf_write(ob, tmp, pos);
            return;
        }
        if (llen >= 7U && u_memcmp(line, "Groups:", 7U) == 0) {
            size_t pos = 0U;
            buf_append_str(tmp, tmp_cap, &pos, "Groups:\t");
            if (g_state.virt_groups_set) {
                uint32_t ng = g_state.virt_ngroups;
                if (ng > ULEXEC_MAX_VIRT_GROUPS) {
                    ng = ULEXEC_MAX_VIRT_GROUPS;
                }
                for (uint32_t i = 0U; i < ng; i++) {
                    if (i > 0U) {
                        buf_append_bytes(tmp, tmp_cap, &pos, " ", 1U);
                    }
                    buf_append_u64(tmp, tmp_cap, &pos, (uint64_t)g_state.virt_groups[i]);
                }
            } else {
                buf_append_u64(tmp, tmp_cap, &pos, (uint64_t)g_state.virt_gid);
            }
            buf_append_bytes(tmp, tmp_cap, &pos, "\n", 1U);
            outbuf_write(ob, tmp, pos);
            return;
        }
        if (llen >= 7U && u_memcmp(line, "CapInh:", 7U) == 0) {
            uint64_t cap_inh = g_state.virt_caps_custom ? g_state.virt_cap_inh : 0ULL;
            status_emit_cap_line(ob, "CapInh:\t", cap_inh, tmp, tmp_cap);
            return;
        }
        if (llen >= 7U && u_memcmp(line, "CapPrm:", 7U) == 0) {
            uint64_t cap_prm = g_state.virt_caps_custom
                               ? g_state.virt_cap_prm
                               : ((g_state.virt_euid == 0U) ? sigsys_default_cap_mask() : 0ULL);
            status_emit_cap_line(ob, "CapPrm:\t", cap_prm, tmp, tmp_cap);
            return;
        }
        if (llen >= 7U && u_memcmp(line, "CapEff:", 7U) == 0) {
            uint64_t cap_eff = g_state.virt_caps_custom
                               ? g_state.virt_cap_eff
                               : ((g_state.virt_euid == 0U) ? sigsys_default_cap_mask() : 0ULL);
            status_emit_cap_line(ob, "CapEff:\t", cap_eff, tmp, tmp_cap);
            return;
        }
        if (llen >= 7U && u_memcmp(line, "CapBnd:", 7U) == 0) {
            uint64_t cap_bnd = g_state.virt_cap_bnd_custom
                               ? g_state.virt_cap_bnd : sigsys_default_cap_mask();
            status_emit_cap_line(ob, "CapBnd:\t", cap_bnd, tmp, tmp_cap);
            return;
        }
        if (llen >= 7U && u_memcmp(line, "CapAmb:", 7U) == 0) {
            status_emit_cap_line(ob, "CapAmb:\t", g_state.virt_cap_amb, tmp, tmp_cap);
            return;
        }
    }

    if (init_pid > 1) {
        uint64_t pv = 0ULL;
        if (llen >= 4U && u_memcmp(line, "Pid:", 4U) == 0 &&
            parse_status_pid_value(line + 4U, llen - 4U, &pv) &&
            pv == (uint64_t)(uint32_t)init_pid) {
            if (io_emitted_pid1) {
                *io_emitted_pid1 = 1;
            }
            outbuf_write_str(ob, "Pid:\t1\n");
            return;
        }
        if (llen >= 5U && u_memcmp(line, "Tgid:", 5U) == 0 &&
            parse_status_pid_value(line + 5U, llen - 5U, &pv) &&
            pv == (uint64_t)(uint32_t)init_pid) {
            outbuf_write_str(ob, "Tgid:\t1\n");
            return;
        }
        if (llen >= 5U && u_memcmp(line, "PPid:", 5U) == 0 &&
            parse_status_pid_value(line + 5U, llen - 5U, &pv) &&
            pv == (uint64_t)(uint32_t)init_pid) {
            outbuf_write_str(ob, "PPid:\t1\n");
            return;
        }
        if (llen >= 6U && u_memcmp(line, "NSpid:", 6U) == 0 &&
            parse_status_pid_value(line + 6U, llen - 6U, &pv) &&
            pv == (uint64_t)(uint32_t)init_pid) {
            outbuf_write_str(ob, "NSpid:\t1\n");
            return;
        }
    }

    outbuf_write(ob, line, llen);
}

/* Stream host /proc/<pid>/{maps,status} line-by-line into a rewound memfd using
 * a single reentrant scratch slot (zero large stack buffers; tiny SIGSYS frame). */
static __attribute__((noinline))
long synth_proc_stream_core(const char *host_primary, const char *host_fallback,
                            const char *mname, int is_maps, int flags,
                            const char *exe_vpath, const char *exe_uphl_vpath,
                            int is_self) {
    long in_fd = try_host_open(host_primary, U_O_RDONLY | U_O_CLOEXEC);
    if (in_fd < 0 && host_fallback != NULL) {
        in_fd = try_host_open(host_fallback, U_O_RDONLY | U_O_CLOEXEC);
    }
    if (in_fd < 0) {
        return in_fd;
    }

    long out_fd = create_empty_memfd(mname, flags | U_O_CLOEXEC);
    if (out_fd < 0) {
        raw_syscall(U_NR_close, in_fd, 0, 0, 0, 0, 0);
        return out_fd;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, in_fd, 0, 0, 0, 0, 0);
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return -U_ENOMEM;
    }

    vproc_outbuf_t ob;
    ob.fd  = out_fd;
    ob.buf = sc->misc;
    ob.cap = sizeof(sc->misc);
    ob.len = 0U;
    ob.err = 0;

    char  *inbuf = sc->path_a;
    char  *line  = sc->path_b;
    size_t llen  = 0U;
    int    line_overflow = 0;
    int    seen_nspid    = 0;
    int    emitted_pid1  = 0;
    long   read_err = 0;
    const size_t line_max = sizeof(sc->path_b) - 1U;

    for (;;) {
        long nr = raw_syscall(U_NR_read, in_fd, (long)(uintptr_t)inbuf,
                              (long)sizeof(sc->path_a), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr < 0) {
            read_err = nr;
            break;
        }
        if (nr == 0) {
            break;
        }

        size_t off = 0U;
        size_t n = (size_t)nr;
        while (off < n && ob.err == 0) {
            size_t nl = off;
            while (nl < n && inbuf[nl] != '\n') {
                nl++;
            }
            int found_nl = (nl < n) ? 1 : 0;
            size_t seg_end = found_nl ? (nl + 1U) : n;
            size_t seg_len = seg_end - off;

            if (line_overflow) {
                outbuf_write(&ob, inbuf + off, seg_len);
                if (found_nl) {
                    line_overflow = 0;
                }
            } else if (llen + seg_len > line_max) {
                if (llen > 0U) {
                    outbuf_write(&ob, line, llen);
                    llen = 0U;
                }
                outbuf_write(&ob, inbuf + off, seg_len);
                if (!found_nl) {
                    line_overflow = 1;
                }
            } else {
                u_memcpy(line + llen, inbuf + off, seg_len);
                llen += seg_len;
                if (found_nl) {
                    if (is_maps) {
                        maps_emit_line(&ob, line, llen, sc->path_c, sizeof(sc->path_c),
                                       exe_vpath, exe_uphl_vpath, is_self);
                    } else {
                        status_emit_line(&ob, line, llen, sc->path_c, sizeof(sc->path_c),
                                         &seen_nspid, &emitted_pid1);
                    }
                    llen = 0U;
                }
            }
            off = seg_end;
        }
        if (ob.err < 0) {
            break;
        }
    }

    if (read_err == 0 && ob.err == 0 && llen > 0U && !line_overflow) {
        if (is_maps) {
            maps_emit_line(&ob, line, llen, sc->path_c, sizeof(sc->path_c),
                           exe_vpath, exe_uphl_vpath, is_self);
        } else {
            status_emit_line(&ob, line, llen, sc->path_c, sizeof(sc->path_c),
                             &seen_nspid, &emitted_pid1);
        }
    }
    /* Android kernels built without CONFIG_PID_NS omit NSpid:/NStgid: from
     * host /proc/<pid>/status; synthesize them when running as virtual PID 1. */
    if (!is_maps && read_err == 0 && ob.err == 0 &&
        g_state.init_pid > 1 && emitted_pid1 && !seen_nspid) {
        outbuf_write_str(&ob, "NStgid:\t1\nNSpid:\t1\n");
    }

    outbuf_flush(&ob);
    raw_syscall(U_NR_close, in_fd, 0, 0, 0, 0, 0);
    ulexec_release_scratch(sc);

    if (read_err < 0 || ob.err < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return (read_err < 0) ? read_err : ob.err;
    }

    long lr = raw_syscall(U_NR_lseek, out_fd, 0, U_SEEK_SET, 0, 0, 0);
    if (lr < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return lr;
    }
    return vproc_reopen_memfd_with_flags(out_fd, flags);
}

static long synth_proc_stream_ex(const char *host_proc_path, int flags,
                                 const char *exe_vpath, const char *exe_uphl_vpath,
                                 int is_self) {
    return synth_proc_stream_core(host_proc_path, NULL, "maps", 1, flags,
                                  exe_vpath, exe_uphl_vpath, is_self);
}

/* Stream an already-open host /proc/<target>/environ FD into a rewound memfd
 * while filtering out every NUL-terminated internal "_TDOCKER_*" entry.
 * Takes ownership of in_fd (always closes it). */
static __attribute__((noinline))
long synth_proc_environ_from_fd(long in_fd, int flags, size_t *out_written) {
    if (out_written) {
        *out_written = 0U;
    }
    long out_fd = create_empty_memfd("environ", flags | U_O_CLOEXEC);
    if (out_fd < 0) {
        raw_syscall(U_NR_close, in_fd, 0, 0, 0, 0, 0);
        return out_fd;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, in_fd, 0, 0, 0, 0, 0);
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return -U_ENOMEM;
    }

    vproc_outbuf_t ob;
    ob.fd  = out_fd;
    ob.buf = sc->misc;
    ob.cap = sizeof(sc->misc);
    ob.len = 0U;
    ob.err = 0;

    static const char k_td_pfx[] = "_TDOCKER_";
    char   pfx[9];
    size_t pfx_len   = 0U;
    int    state     = 0; /* 0 = prefix match, 1 = keep entry, 2 = drop entry */
    char  *inbuf     = sc->path_a;
    long   read_err  = 0;
    size_t total_out = 0U;

    for (;;) {
        long nr = raw_syscall(U_NR_read, in_fd, (long)(uintptr_t)inbuf,
                              (long)sizeof(sc->path_a), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr < 0) {
            read_err = nr;
            break;
        }
        if (nr == 0) {
            break;
        }

        size_t i = 0U;
        size_t n = (size_t)nr;
        while (i < n && ob.err == 0) {
            if (state == 0) {
                char c = inbuf[i++];
                if (c == '\0') {
                    if (pfx_len > 0U) {
                        outbuf_write(&ob, pfx, pfx_len);
                        total_out += pfx_len;
                        pfx_len = 0U;
                    }
                    outbuf_write(&ob, "\0", 1U);
                    total_out += 1U;
                } else {
                    pfx[pfx_len++] = c;
                    if (c != k_td_pfx[pfx_len - 1U]) {
                        outbuf_write(&ob, pfx, pfx_len);
                        total_out += pfx_len;
                        pfx_len = 0U;
                        state = 1;
                    } else if (pfx_len == 9U) {
                        pfx_len = 0U;
                        state = 2;
                    }
                }
            } else if (state == 1) {
                size_t j = i;
                while (j < n && inbuf[j] != '\0') {
                    j++;
                }
                if (j < n) {
                    size_t chunk = (j - i) + 1U;
                    outbuf_write(&ob, inbuf + i, chunk);
                    total_out += chunk;
                    i = j + 1U;
                    state = 0;
                    pfx_len = 0U;
                } else {
                    size_t chunk = n - i;
                    outbuf_write(&ob, inbuf + i, chunk);
                    total_out += chunk;
                    i = n;
                }
            } else {
                size_t j = i;
                while (j < n && inbuf[j] != '\0') {
                    j++;
                }
                if (j < n) {
                    i = j + 1U;
                    state = 0;
                    pfx_len = 0U;
                } else {
                    i = n;
                }
            }
        }
        if (ob.err < 0) {
            break;
        }
    }

    if (read_err == 0 && ob.err == 0 && state == 0 && pfx_len > 0U) {
        outbuf_write(&ob, pfx, pfx_len);
        total_out += pfx_len;
    }

    outbuf_flush(&ob);
    raw_syscall(U_NR_close, in_fd, 0, 0, 0, 0, 0);
    ulexec_release_scratch(sc);

    if (read_err < 0 || ob.err < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return (read_err < 0) ? read_err : ob.err;
    }

    long lr = raw_syscall(U_NR_lseek, out_fd, 0, U_SEEK_SET, 0, 0, 0);
    if (lr < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return lr;
    }
    if (out_written) {
        *out_written = total_out;
    }
    return vproc_reopen_memfd_with_flags(out_fd, flags);
}

static __attribute__((noinline))
long synth_proc_environ(const char *host_primary, const char *host_fallback, int flags) {
    long in_fd = try_host_open(host_primary, U_O_RDONLY | U_O_CLOEXEC);
    if (in_fd < 0 && host_fallback != NULL) {
        in_fd = try_host_open(host_fallback, U_O_RDONLY | U_O_CLOEXEC);
    }
    if (in_fd < 0) {
        return in_fd;
    }
    return synth_proc_environ_from_fd(in_fd, flags, NULL);
}

/* =========================================================================
 * Per-PID <shm_dir>/.proc_<pid> Persistence & /proc/<other_pid> Resolution
 * ========================================================================= */

#define VPROC_PID_META_MAGIC   0x55505243U /* "UPRC" */
#define VPROC_PID_META_VERSION 1U
#define VPROC_PID_META_MAX_SZ  4086U

typedef struct {
    uint32_t magic;
    uint32_t version;
    uint64_t starttime;
    uint16_t exe_len;
    uint16_t uphl_len;
    uint16_t cmd_len;
    uint16_t flags;
} vproc_pid_meta_hdr_t;

_Static_assert(sizeof(vproc_pid_meta_hdr_t) == 24,
               "vproc_pid_meta_hdr_t must be 24 bytes");

static __attribute__((noinline))
int vproc_shm_proc_marker_valid(int32_t pid, uint64_t expected_starttime) {
    if (pid <= 0 || expected_starttime == 0ULL || g_state.cfg.shm_dir[0] != '/') {
        return 0;
    }
    size_t dlen = u_strlen(g_state.cfg.shm_dir);
    while (dlen > 1U && g_state.cfg.shm_dir[dlen - 1U] == '/') {
        dlen--;
    }
    if (dlen <= 1U || dlen + 32U >= 208U) {
        return 0;
    }
    char path[208];
    size_t pos = 0U;
    buf_append_bytes(path, sizeof(path) - 1U, &pos, g_state.cfg.shm_dir, dlen);
    buf_append_str(path, sizeof(path) - 1U, &pos, "/.proc_");
    buf_append_u64(path, sizeof(path) - 1U, &pos, (uint64_t)(uint32_t)pid);
    path[pos] = '\0';

    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDONLY | U_O_NOFOLLOW | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return 0;
    }
    vproc_pid_meta_hdr_t hdr;
    size_t hread = 0U;
    while (hread < sizeof(hdr)) {
        long nr = raw_syscall(U_NR_read, fd,
                              (long)(uintptr_t)((char *)&hdr + hread),
                              (long)(sizeof(hdr) - hread), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            break;
        }
        hread += (size_t)nr;
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    return (hread == sizeof(hdr) &&
            hdr.magic == VPROC_PID_META_MAGIC &&
            hdr.version == VPROC_PID_META_VERSION &&
            hdr.starttime == expected_starttime &&
            hdr.exe_len > 0U) ? 1 : 0;
}

static int vproc_cmdline_next_arg(const char *buf, size_t len, size_t *pos,
                                  const char **out_arg, size_t *out_len) {
    if (*pos >= len) {
        return 0;
    }
    size_t start = *pos;
    size_t p = start;
    while (p < len && buf[p] != '\0') {
        p++;
    }
    *out_arg = buf + start;
    *out_len = p - start;
    *pos = (p < len) ? (p + 1U) : len;
    return 1;
}

static __attribute__((noinline))
int vproc_read_proc_cmdline(int32_t host_pid, char *buf, size_t cap, size_t *out_len) {
    if (out_len) {
        *out_len = 0U;
    }
    if (host_pid <= 0 || !buf || cap < 2U) {
        return -U_EINVAL;
    }
    char path[48];
    size_t pos = 0U;
    buf_append_str(path, sizeof(path) - 1U, &pos, "/proc/");
    buf_append_u64(path, sizeof(path) - 1U, &pos, (uint64_t)(uint32_t)host_pid);
    buf_append_str(path, sizeof(path) - 1U, &pos, "/cmdline");
    path[pos] = '\0';

    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return (int)fd;
    }

    size_t total = 0U;
    size_t max_r = cap - 1U;
    while (total < max_r) {
        long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)(buf + total),
                              (long)(max_r - total), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            break;
        }
        total += (size_t)nr;
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    buf[total] = '\0';
    if (out_len) {
        *out_len = total;
    }
    return 0;
}

/* Read host /proc/<host_pid>/stat, locate last ')', extract ppid (idx 1) and
 * starttime (idx 19) after ')'. Returns 0 on success, negative errno on error. */
static __attribute__((noinline))
int vproc_read_pid_stat(int32_t host_pid, uint64_t *out_starttime, int32_t *out_ppid) {
    if (host_pid <= 0) {
        return -U_EINVAL;
    }
    char path[48];
    size_t pos = 0U;
    buf_append_str(path, sizeof(path) - 1U, &pos, "/proc/");
    buf_append_u64(path, sizeof(path) - 1U, &pos, (uint64_t)(uint32_t)host_pid);
    buf_append_str(path, sizeof(path) - 1U, &pos, "/stat");
    path[pos] = '\0';

    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return (int)fd;
    }

    char buf[512];
    size_t total = 0U;
    while (total < sizeof(buf) - 1U) {
        long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)(buf + total),
                              (long)(sizeof(buf) - 1U - total), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            break;
        }
        total += (size_t)nr;
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (total == 0U) {
        return -U_ENOENT;
    }
    buf[total] = '\0';

    size_t rparen = total;
    while (rparen > 0U && buf[rparen - 1U] != ')') {
        rparen--;
    }
    if (rparen == 0U) {
        return -U_EINVAL;
    }

    const char *p = buf + rparen;
    const char *end = buf + total;
    int got_ppid = 0;
    int got_start = 0;
    int32_t ppid_val = 0;
    uint64_t start_val = 0ULL;

    for (int idx = 0; idx <= 19; idx++) {
        while (p < end && (*p == ' ' || *p == '\t')) {
            p++;
        }
        if (p >= end || *p == '\n' || *p == '\r') {
            break;
        }
        const char *tok = p;
        while (p < end && *p != ' ' && *p != '\t' && *p != '\n' && *p != '\r') {
            p++;
        }
        size_t tlen = (size_t)(p - tok);
        if (idx == 1) {
            size_t ti = 0U;
            int neg = 0;
            if (ti < tlen && tok[ti] == '-') {
                neg = 1;
                ti++;
            }
            if (ti < tlen && tok[ti] >= '0' && tok[ti] <= '9') {
                uint64_t v = 0ULL;
                while (ti < tlen && tok[ti] >= '0' && tok[ti] <= '9') {
                    if (v < 0x7fffffffULL) {
                        v = v * 10ULL + (uint64_t)(tok[ti] - '0');
                    }
                    ti++;
                }
                if (ti == tlen) {
                    ppid_val = neg ? -(int32_t)v : (int32_t)v;
                    got_ppid = 1;
                }
            }
        } else if (idx == 19) {
            if (tlen > 0U && tok[0] >= '0' && tok[0] <= '9') {
                uint64_t v = 0ULL;
                size_t ti = 0U;
                while (ti < tlen && tok[ti] >= '0' && tok[ti] <= '9') {
                    v = v * 10ULL + (uint64_t)(tok[ti] - '0');
                    ti++;
                }
                if (ti == tlen) {
                    start_val = v;
                    got_start = 1;
                }
            }
        }
    }

    if (!got_ppid || !got_start) {
        return -U_EINVAL;
    }
    if (out_starttime) {
        *out_starttime = start_val;
    }
    if (out_ppid) {
        *out_ppid = ppid_val;
    }
    return 0;
}

static __attribute__((noinline))
void vproc_sweep_dead_proc_files(int32_t preserve_pid) {
    if (g_state.cfg.shm_dir[0] != '/') {
        return;
    }
    long dfd = raw_syscall(U_NR_openat, U_AT_FDCWD,
                           (long)(uintptr_t)g_state.cfg.shm_dir,
                           U_O_RDONLY | U_O_DIRECTORY | U_O_CLOEXEC, 0, 0, 0);
    if (dfd < 0) {
        return;
    }

    uint8_t dbuf[512];
    for (;;) {
        long nread = raw_syscall(U_NR_getdents64, dfd, (long)(uintptr_t)dbuf,
                                 (long)sizeof(dbuf), 0, 0, 0);
        if (nread == -U_EINTR) {
            continue;
        }
        if (nread <= 0) {
            break;
        }
        size_t off = 0U;
        while (off + 19U <= (size_t)nread) {
            uint16_t reclen = 0U;
            u_memcpy(&reclen, dbuf + off + 16U, sizeof(reclen));
            if (reclen < 20U || off + (size_t)reclen > (size_t)nread) {
                break;
            }
            const char *dname = (const char *)(dbuf + off + 19U);
            size_t max_name = (size_t)reclen - 19U;
            size_t nlen = 0U;
            while (nlen < max_name && dname[nlen] != '\0') {
                nlen++;
            }
            size_t pfx_len = 0U;
            if (nlen > 6U && nlen < max_name &&
                u_memcmp(dname, ".proc_", 6U) == 0 &&
                dname[6] >= '1' && dname[6] <= '9') {
                pfx_len = 6U;
            } else if (nlen > 5U && nlen < max_name &&
                       u_memcmp(dname, ".env_", 5U) == 0 &&
                       dname[5] >= '1' && dname[5] <= '9') {
                pfx_len = 5U;
            }
            if (pfx_len > 0U) {
                size_t k = pfx_len;
                uint64_t pv = 0ULL;
                while (k < nlen && dname[k] >= '0' && dname[k] <= '9') {
                    if (pv < 0x7fffffffULL) {
                        pv = pv * 10ULL + (uint64_t)(dname[k] - '0');
                    }
                    k++;
                }
                int match = (pv > 0ULL && pv <= 0x7fffffffULL &&
                             (k == nlen ||
                              (k + 2U <= nlen && dname[k] == '.' && dname[k + 1U] == 't')))
                            ? 1 : 0;
                if (match && (int32_t)pv != preserve_pid) {
                    long kr = raw_syscall(U_NR_kill, (long)pv, 0, 0, 0, 0, 0);
                    if (kr == -U_ESRCH) {
                        raw_syscall(U_NR_unlinkat, dfd, (long)(uintptr_t)dname,
                                    0, 0, 0, 0);
                    }
                }
            }
            off += (size_t)reclen;
        }
    }
    raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
}

static __attribute__((noinline))
void vproc_write_pid_meta(int32_t target_pid, uint64_t starttime,
                          const char *exe, const char *uphl,
                          const char *cmd, size_t cmd_len) {
    if (target_pid <= 0 || g_state.cfg.shm_dir[0] != '/' ||
        !exe || exe[0] != '/') {
        return;
    }

    size_t dlen = u_strlen(g_state.cfg.shm_dir);
    while (dlen > 1U && g_state.cfg.shm_dir[dlen - 1U] == '/') {
        dlen--;
    }
    if (dlen <= 1U || dlen + 48U >= 256U) {
        return;
    }

    size_t exe_len = u_strlen(exe);
    if (exe_len >= ULEXEC_MAX_PATH) {
        exe_len = ULEXEC_MAX_PATH - 1U;
    }
    size_t uphl_len = (uphl && uphl[0] == '/') ? u_strlen(uphl) : 0U;
    if (uphl_len >= ULEXEC_MAX_PATH) {
        uphl_len = ULEXEC_MAX_PATH - 1U;
    }
    size_t hdr_and_paths = sizeof(vproc_pid_meta_hdr_t) + exe_len + uphl_len;
    if (hdr_and_paths > VPROC_PID_META_MAX_SZ) {
        return;
    }
    size_t max_cmd = VPROC_PID_META_MAX_SZ - hdr_and_paths;
    size_t clen = (cmd && cmd_len > 0U) ? cmd_len : 0U;
    int cmd_trunc = 0;
    if (clen > max_cmd) {
        clen = max_cmd;
        cmd_trunc = 1;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return;
    }

    vproc_pid_meta_hdr_t hdr;
    hdr.magic     = VPROC_PID_META_MAGIC;
    hdr.version   = VPROC_PID_META_VERSION;
    hdr.starttime = starttime;
    hdr.exe_len   = (uint16_t)exe_len;
    hdr.uphl_len  = (uint16_t)uphl_len;
    hdr.cmd_len   = (uint16_t)clen;
    hdr.flags     = 0U;

    size_t total = 0U;
    u_memcpy(sc->misc + total, &hdr, sizeof(hdr));
    total += sizeof(hdr);
    u_memcpy(sc->misc + total, exe, exe_len);
    total += exe_len;
    if (uphl_len > 0U) {
        u_memcpy(sc->misc + total, uphl, uphl_len);
        total += uphl_len;
    }
    if (clen > 0U) {
        u_memcpy(sc->misc + total, cmd, clen);
        if (cmd_trunc) {
            sc->misc[total + clen - 1U] = '\0';
        }
        total += clen;
    }

    char final_path[256];
    char tmp_path[256];
    size_t fp = 0U;
    buf_append_bytes(final_path, sizeof(final_path) - 1U, &fp, g_state.cfg.shm_dir, dlen);
    buf_append_str(final_path, sizeof(final_path) - 1U, &fp, "/.proc_");
    buf_append_u64(final_path, sizeof(final_path) - 1U, &fp, (uint64_t)(uint32_t)target_pid);
    final_path[fp] = '\0';

    size_t tp = 0U;
    buf_append_bytes(tmp_path, sizeof(tmp_path) - 1U, &tp, final_path, fp);
    buf_append_str(tmp_path, sizeof(tmp_path) - 1U, &tp, ".t");
    buf_append_u64(tmp_path, sizeof(tmp_path) - 1U, &tp, (uint64_t)u_host_tid());
    tmp_path[tp] = '\0';

    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                          U_O_WRONLY | U_O_CREAT | U_O_TRUNC | U_O_NOFOLLOW | U_O_CLOEXEC,
                          0600, 0, 0);
    if (fd == -U_ENOENT) {
        raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)g_state.cfg.shm_dir,
                    0700, 0, 0, 0);
        fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                         U_O_WRONLY | U_O_CREAT | U_O_TRUNC | U_O_NOFOLLOW | U_O_CLOEXEC,
                         0600, 0, 0);
    }
    if (fd >= 0) {
        long wr = write_all_fd(fd, sc->misc, total);
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        if (wr == 0) {
            long rr = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                                  U_AT_FDCWD, (long)(uintptr_t)final_path, 0, 0);
            if (rr < 0) {
                raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_path, 0, 0, 0, 0);
            }
        } else {
            raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_path, 0, 0, 0, 0);
        }
    }

    ulexec_release_scratch(sc);
}

static __attribute__((noinline))
int vproc_read_pid_meta_file(int32_t pid, uint64_t expected_starttime,
                             char *buf, size_t buf_cap,
                             char *out_exe, size_t exe_sz,
                             char *out_uphl, size_t uphl_sz,
                             char *out_cmd, size_t cmd_cap, size_t *out_cmd_len) {
    if (pid <= 0 || g_state.cfg.shm_dir[0] != '/' ||
        !buf || buf_cap < sizeof(vproc_pid_meta_hdr_t)) {
        return 0;
    }
    size_t dlen = u_strlen(g_state.cfg.shm_dir);
    while (dlen > 1U && g_state.cfg.shm_dir[dlen - 1U] == '/') {
        dlen--;
    }
    if (dlen <= 1U || dlen + 32U >= 256U) {
        return 0;
    }

    char path[256];
    size_t pos = 0U;
    buf_append_bytes(path, sizeof(path) - 1U, &pos, g_state.cfg.shm_dir, dlen);
    buf_append_str(path, sizeof(path) - 1U, &pos, "/.proc_");
    buf_append_u64(path, sizeof(path) - 1U, &pos, (uint64_t)(uint32_t)pid);
    path[pos] = '\0';

    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDONLY | U_O_NOFOLLOW | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return 0;
    }

    size_t max_r = (buf_cap < VPROC_PID_META_MAX_SZ) ? buf_cap : VPROC_PID_META_MAX_SZ;
    size_t total = 0U;
    while (total < max_r) {
        long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)(buf + total),
                              (long)(max_r - total), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            break;
        }
        total += (size_t)nr;
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);

    if (total < sizeof(vproc_pid_meta_hdr_t)) {
        return 0;
    }
    vproc_pid_meta_hdr_t hdr;
    u_memcpy(&hdr, buf, sizeof(hdr));
    if (hdr.magic != VPROC_PID_META_MAGIC ||
        hdr.version != VPROC_PID_META_VERSION ||
        hdr.starttime != expected_starttime ||
        hdr.exe_len == 0U) {
        return 0;
    }
    size_t need = sizeof(hdr) + (size_t)hdr.exe_len +
                  (size_t)hdr.uphl_len + (size_t)hdr.cmd_len;
    if (need > total) {
        return 0;
    }

    const char *p_exe  = buf + sizeof(hdr);
    const char *p_uphl = p_exe + hdr.exe_len;
    const char *p_cmd  = p_uphl + hdr.uphl_len;
    if (p_exe[0] != '/') {
        return 0;
    }

    if (out_exe && exe_sz > 0U) {
        size_t cp = ((size_t)hdr.exe_len < exe_sz - 1U) ? (size_t)hdr.exe_len : (exe_sz - 1U);
        u_memcpy(out_exe, p_exe, cp);
        out_exe[cp] = '\0';
    }
    if (out_uphl && uphl_sz > 0U) {
        if (hdr.uphl_len > 0U && p_uphl[0] == '/') {
            size_t cp = ((size_t)hdr.uphl_len < uphl_sz - 1U)
                        ? (size_t)hdr.uphl_len : (uphl_sz - 1U);
            u_memcpy(out_uphl, p_uphl, cp);
            out_uphl[cp] = '\0';
        } else {
            out_uphl[0] = '\0';
        }
    }
    if (out_cmd && cmd_cap > 0U) {
        size_t cp = ((size_t)hdr.cmd_len < cmd_cap) ? (size_t)hdr.cmd_len : cmd_cap;
        if (cp > 0U) {
            u_memcpy(out_cmd, p_cmd, cp);
        }
        if (out_cmd_len) {
            *out_cmd_len = cp;
        }
    } else if (out_cmd_len) {
        *out_cmd_len = (size_t)hdr.cmd_len;
    }
    return 1;
}

#define VPROC_PID_ENV_MAGIC   0x5550454EU /* "UPEN" */
#define VPROC_PID_ENV_VERSION 1U

typedef struct {
    uint32_t magic;
    uint32_t version;
    uint64_t starttime;
    uint32_t env_len;
    uint32_t flags;
} vproc_pid_env_hdr_t;

_Static_assert(sizeof(vproc_pid_env_hdr_t) == 24,
               "vproc_pid_env_hdr_t must be 24 bytes");

static __attribute__((noinline))
void vproc_unlink_pid_env(int32_t target_pid) {
    if (target_pid <= 0 || g_state.cfg.shm_dir[0] != '/') {
        return;
    }
    size_t dlen = u_strlen(g_state.cfg.shm_dir);
    while (dlen > 1U && g_state.cfg.shm_dir[dlen - 1U] == '/') {
        dlen--;
    }
    if (dlen <= 1U || dlen + 32U >= 256U) {
        return;
    }
    char path[256];
    size_t fp = 0U;
    buf_append_bytes(path, sizeof(path) - 1U, &fp, g_state.cfg.shm_dir, dlen);
    buf_append_str(path, sizeof(path) - 1U, &fp, "/.env_");
    buf_append_u64(path, sizeof(path) - 1U, &fp, (uint64_t)(uint32_t)target_pid);
    path[fp] = '\0';
    raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)path, 0, 0, 0, 0);
}

static __attribute__((noinline))
void vproc_write_pid_env(int32_t target_pid, uint64_t starttime,
                         const char *env_data, size_t env_len) {
    if (target_pid <= 0 || g_state.cfg.shm_dir[0] != '/' ||
        env_len > VPROC_ENVIRON_MAX_CAP) {
        return;
    }
    size_t dlen = u_strlen(g_state.cfg.shm_dir);
    while (dlen > 1U && g_state.cfg.shm_dir[dlen - 1U] == '/') {
        dlen--;
    }
    if (dlen <= 1U || dlen + 48U >= 256U) {
        return;
    }
    char final_path[256];
    char tmp_path[256];
    size_t fp = 0U;
    buf_append_bytes(final_path, sizeof(final_path) - 1U, &fp, g_state.cfg.shm_dir, dlen);
    buf_append_str(final_path, sizeof(final_path) - 1U, &fp, "/.env_");
    buf_append_u64(final_path, sizeof(final_path) - 1U, &fp, (uint64_t)(uint32_t)target_pid);
    final_path[fp] = '\0';

    size_t tp = 0U;
    buf_append_bytes(tmp_path, sizeof(tmp_path) - 1U, &tp, final_path, fp);
    buf_append_str(tmp_path, sizeof(tmp_path) - 1U, &tp, ".t");
    buf_append_u64(tmp_path, sizeof(tmp_path) - 1U, &tp, (uint64_t)u_host_tid());
    tmp_path[tp] = '\0';

    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                          U_O_WRONLY | U_O_CREAT | U_O_TRUNC | U_O_NOFOLLOW | U_O_CLOEXEC,
                          0600, 0, 0);
    if (fd == -U_ENOENT) {
        raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)g_state.cfg.shm_dir,
                    0700, 0, 0, 0);
        fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                         U_O_WRONLY | U_O_CREAT | U_O_TRUNC | U_O_NOFOLLOW | U_O_CLOEXEC,
                         0600, 0, 0);
    }
    if (fd < 0) {
        return;
    }
    vproc_pid_env_hdr_t hdr;
    hdr.magic     = VPROC_PID_ENV_MAGIC;
    hdr.version   = VPROC_PID_ENV_VERSION;
    hdr.starttime = starttime;
    hdr.env_len   = (uint32_t)env_len;
    hdr.flags     = 0U;

    long wr = write_all_fd(fd, (const char *)&hdr, sizeof(hdr));
    if (wr == 0 && env_len > 0U && env_data != NULL) {
        wr = write_all_fd(fd, env_data, env_len);
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (wr == 0) {
        if (raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                        U_AT_FDCWD, (long)(uintptr_t)final_path, 0, 0) < 0) {
            raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_path, 0, 0, 0, 0);
        }
    } else {
        raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_path, 0, 0, 0, 0);
    }
}

static __attribute__((noinline))
long vproc_open_pid_env_file(int32_t pid, uint64_t expected_starttime, int flags) {
    if (pid <= 0 || g_state.cfg.shm_dir[0] != '/') {
        return -U_ENOENT;
    }
    size_t dlen = u_strlen(g_state.cfg.shm_dir);
    while (dlen > 1U && g_state.cfg.shm_dir[dlen - 1U] == '/') {
        dlen--;
    }
    if (dlen <= 1U || dlen + 32U >= 256U) {
        return -U_ENOENT;
    }
    char path[256];
    size_t pos = 0U;
    buf_append_bytes(path, sizeof(path) - 1U, &pos, g_state.cfg.shm_dir, dlen);
    buf_append_str(path, sizeof(path) - 1U, &pos, "/.env_");
    buf_append_u64(path, sizeof(path) - 1U, &pos, (uint64_t)(uint32_t)pid);
    path[pos] = '\0';

    long efd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                           U_O_RDONLY | U_O_NOFOLLOW | U_O_CLOEXEC, 0, 0, 0);
    if (efd < 0) {
        return -U_ENOENT;
    }
    vproc_pid_env_hdr_t hdr;
    size_t hread = 0U;
    while (hread < sizeof(hdr)) {
        long nr = raw_syscall(U_NR_read, efd, (long)(uintptr_t)((char *)&hdr + hread),
                              (long)(sizeof(hdr) - hread), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            break;
        }
        hread += (size_t)nr;
    }
    if (hread != sizeof(hdr) ||
        hdr.magic != VPROC_PID_ENV_MAGIC ||
        hdr.version != VPROC_PID_ENV_VERSION ||
        hdr.starttime != expected_starttime ||
        hdr.env_len > VPROC_ENVIRON_MAX_CAP) {
        raw_syscall(U_NR_close, efd, 0, 0, 0, 0, 0);
        return -U_ENOENT;
    }

    long out_fd = create_empty_memfd("environ", flags | U_O_CLOEXEC);
    if (out_fd < 0) {
        raw_syscall(U_NR_close, efd, 0, 0, 0, 0, 0);
        return out_fd;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, efd, 0, 0, 0, 0, 0);
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return -U_ENOMEM;
    }

    size_t rem = (size_t)hdr.env_len;
    long err = 0;
    while (rem > 0U) {
        size_t want = (rem < sizeof(sc->misc)) ? rem : sizeof(sc->misc);
        long nr = raw_syscall(U_NR_read, efd, (long)(uintptr_t)sc->misc,
                              (long)want, 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            err = -U_ENOENT;
            break;
        }
        long wr = write_all_fd(out_fd, sc->misc, (size_t)nr);
        if (wr < 0) {
            err = wr;
            break;
        }
        rem -= (size_t)nr;
    }
    ulexec_release_scratch(sc);
    raw_syscall(U_NR_close, efd, 0, 0, 0, 0, 0);

    if (err < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return err;
    }
    long lr = raw_syscall(U_NR_lseek, out_fd, 0, U_SEEK_SET, 0, 0, 0);
    if (lr < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return lr;
    }
    return vproc_reopen_memfd_with_flags(out_fd, flags);
}

void vproc_persist_self_meta(void) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VPROC) ||
        g_state.cfg.shm_dir[0] != '/' ||
        g_state.guest_exe_vpath[0] != '/') {
        return;
    }
    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    if (my_pid <= 0) {
        return;
    }
    uint64_t starttime = 0ULL;
    if (vproc_read_pid_stat((int32_t)my_pid, &starttime, NULL) != 0) {
        return;
    }
    vproc_write_pid_meta((int32_t)my_pid, starttime,
                         g_state.guest_exe_vpath,
                         g_state.guest_exe_uphl_vpath,
                         g_guest_cmdline, g_guest_cmdline_len);
    if (g_guest_environ_valid) {
        vproc_write_pid_env((int32_t)my_pid, starttime,
                            g_guest_environ_ptr, g_guest_environ_len);
    } else {
        vproc_unlink_pid_env((int32_t)my_pid);
    }
    if (((uint32_t)my_pid & 63U) == 0U) {
        vproc_sweep_dead_proc_files((int32_t)my_pid);
    }
}

void vproc_persist_meta_for_pid(int32_t pid) {
    if (pid <= 0 ||
        !(g_state.cfg.flags & ULEXEC_FLAG_VPROC) ||
        g_state.cfg.shm_dir[0] != '/' ||
        g_state.guest_exe_vpath[0] != '/') {
        return;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return;
    }

    size_t raw_len = 0U;
    int cr = vproc_read_proc_cmdline(pid, sc->path_a, sizeof(sc->path_a), &raw_len);
    if (cr < 0) {
        ulexec_release_scratch(sc);
        return;
    }

    size_t pos = 0U;
    const char *a0 = NULL, *a1 = NULL, *a2 = NULL;
    size_t l0 = 0U, l1 = 0U, l2 = 0U;
    if (vproc_cmdline_next_arg(sc->path_a, raw_len, &pos, &a0, &l0) &&
        vproc_cmdline_next_arg(sc->path_a, raw_len, &pos, &a1, &l1) &&
        vproc_cmdline_next_arg(sc->path_a, raw_len, &pos, &a2, &l2)) {
        if (l1 == 12U && u_memcmp(a1, "--guest-exec", 12U) == 0 &&
            l2 > 0U && a2[0] == '/') {
            size_t glen = u_strlen(g_state.guest_exe_vpath);
            if (l2 != glen || u_memcmp(a2, g_state.guest_exe_vpath, glen) != 0) {
                /* Child already exec'd a different guest target; do not clobber. */
                ulexec_release_scratch(sc);
                return;
            }
        }
    }

    uint64_t starttime = 0ULL;
    if (vproc_read_pid_stat(pid, &starttime, NULL) != 0) {
        ulexec_release_scratch(sc);
        return;
    }

    /* If child already persisted its own metadata for this starttime, leave it intact. */
    int already_persisted = vproc_read_pid_meta_file(
        pid, starttime, sc->misc, sizeof(sc->misc),
        NULL, 0U, NULL, 0U, NULL, 0U, NULL
    );
    ulexec_release_scratch(sc);

    if (already_persisted) {
        return;
    }
    vproc_write_pid_meta(pid, starttime,
                         g_state.guest_exe_vpath,
                         g_state.guest_exe_uphl_vpath,
                         g_guest_cmdline, g_guest_cmdline_len);
    if (g_guest_environ_valid) {
        vproc_write_pid_env(pid, starttime, g_guest_environ_ptr, g_guest_environ_len);
    }
}

typedef enum {
    VPROC_OTHER_NONE = 0,
    VPROC_OTHER_MAPS,
    VPROC_OTHER_CMDLINE,
    VPROC_OTHER_EXE,
    VPROC_OTHER_ENVIRON,
    VPROC_OTHER_MOUNTSTATS
} vproc_other_kind_t;

/* Parse /proc/{<pid>|self|thread-self}[/task/<tid>]/{maps,cmdline,exe}, mapping
 * virtual PID/TID 1 -> g_state.init_pid when g_state.init_pid > 1. */
static vproc_other_kind_t vproc_parse_proc_pid_leaf(
    const char *vpath,
    int32_t    *out_host_pid,
    int32_t    *out_tid,
    int        *out_is_self_pid,
    char       *out_host_path,
    size_t      host_cap
) {
    if (!vpath || u_strncmp(vpath, "/proc/", 6U) != 0) {
        return VPROC_OTHER_NONE;
    }
    const char *p = vpath + 6;
    int32_t host_pid = 0;
    int is_self_str = 0;

    if (u_strncmp(p, "self/", 5U) == 0) {
        is_self_str = 1;
        p += 5;
    } else if (u_strncmp(p, "thread-self/", 12U) == 0) {
        is_self_str = 1;
        p += 12;
    } else if (*p >= '1' && *p <= '9') {
        uint64_t num = 0ULL;
        while (*p >= '0' && *p <= '9') {
            if (num <= 0x7fffffffULL) {
                num = num * 10ULL + (uint64_t)(*p - '0');
            }
            p++;
        }
        if (*p != '/' || num == 0ULL || num > 0x7fffffffULL) {
            return VPROC_OTHER_NONE;
        }
        p++;
        host_pid = (int32_t)num;
        if (host_pid == 1 && g_state.init_pid > 1) {
            host_pid = g_state.init_pid;
        }
    } else {
        return VPROC_OTHER_NONE;
    }

    int32_t tid = 0;
    if (u_strncmp(p, "task/", 5U) == 0) {
        p += 5;
        if (*p < '1' || *p > '9') {
            return VPROC_OTHER_NONE;
        }
        uint64_t tnum = 0ULL;
        while (*p >= '0' && *p <= '9') {
            if (tnum <= 0x7fffffffULL) {
                tnum = tnum * 10ULL + (uint64_t)(*p - '0');
            }
            p++;
        }
        if (*p != '/' || tnum == 0ULL || tnum > 0x7fffffffULL) {
            return VPROC_OTHER_NONE;
        }
        p++;
        tid = (int32_t)tnum;
        if (tid == 1 && g_state.init_pid > 1) {
            tid = g_state.init_pid;
        }
    }

    vproc_other_kind_t okind = VPROC_OTHER_NONE;
    const char *leaf = NULL;
    if (u_strcmp(p, "maps") == 0) {
        okind = VPROC_OTHER_MAPS;
        leaf = "maps";
    } else if (u_strcmp(p, "cmdline") == 0) {
        okind = VPROC_OTHER_CMDLINE;
        leaf = "cmdline";
    } else if (u_strcmp(p, "exe") == 0) {
        okind = VPROC_OTHER_EXE;
        leaf = "exe";
    } else if (u_strcmp(p, "environ") == 0) {
        okind = VPROC_OTHER_ENVIRON;
        leaf = "environ";
    } else if (u_strcmp(p, "mountstats") == 0) {
        okind = VPROC_OTHER_MOUNTSTATS;
        leaf = "mountstats";
    } else {
        return VPROC_OTHER_NONE;
    }

    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    if (is_self_str) {
        host_pid = (my_pid > 0) ? (int32_t)my_pid : 1;
    }
    int is_self_pid = (my_pid > 0 && host_pid == (int32_t)my_pid) ? 1 : 0;

    if (out_host_path && host_cap > 0U) {
        size_t pos = 0U;
        buf_append_str(out_host_path, host_cap - 1U, &pos, "/proc/");
        buf_append_u64(out_host_path, host_cap - 1U, &pos, (uint64_t)(uint32_t)host_pid);
        if (tid > 0) {
            buf_append_str(out_host_path, host_cap - 1U, &pos, "/task/");
            buf_append_u64(out_host_path, host_cap - 1U, &pos, (uint64_t)(uint32_t)tid);
        }
        buf_append_bytes(out_host_path, host_cap - 1U, &pos, "/", 1U);
        buf_append_str(out_host_path, host_cap - 1U, &pos, leaf);
        out_host_path[pos] = '\0';
    }
    if (out_host_pid)    *out_host_pid    = host_pid;
    if (out_tid)         *out_tid         = tid;
    if (out_is_self_pid) *out_is_self_pid = is_self_pid;
    return okind;
}

static int vproc_is_standalone_2arg_opt(const char *arg, size_t len) {
    return (len == 2U && (u_memcmp(arg, "-r", 2U) == 0 ||
                          u_memcmp(arg, "-w", 2U) == 0 ||
                          u_memcmp(arg, "-b", 2U) == 0 ||
                          u_memcmp(arg, "-k", 2U) == 0 ||
                          u_memcmp(arg, "-e", 2U) == 0)) ||
           (len == 8U && u_memcmp(arg, "--rootfs", 8U) == 0) ||
           (len == 9U && u_memcmp(arg, "--workdir", 9U) == 0) ||
           (len == 6U && u_memcmp(arg, "--bind", 6U) == 0) ||
           (len == 16U && u_memcmp(arg, "--kernel-release", 16U) == 0) ||
           (len == 5U && u_memcmp(arg, "--env", 5U) == 0) ||
           (len == 10U && u_memcmp(arg, "--hostname", 10U) == 0) ||
           (len == 7U && u_memcmp(arg, "--upper", 7U) == 0) ||
           (len == 7U && u_memcmp(arg, "--lower", 7U) == 0) ||
           (len == 13U && u_memcmp(arg, "--export-diff", 13U) == 0) ||
           (len == 10U && u_memcmp(arg, "--gpu-sock", 10U) == 0) ||
           (len == 9U && u_memcmp(arg, "--gpu-lib", 9U) == 0) ||
           (len == 12U && u_memcmp(arg, "--gpu-vk-icd", 12U) == 0);
}

static int vproc_is_standalone_1arg_opt(const char *arg, size_t len) {
    return (len == 2U && (u_memcmp(arg, "-0", 2U) == 0 ||
                          u_memcmp(arg, "-l", 2U) == 0 ||
                          u_memcmp(arg, "-v", 2U) == 0 ||
                          u_memcmp(arg, "-h", 2U) == 0)) ||
           (len == 14U && u_memcmp(arg, "--link2symlink", 14U) == 0) ||
           (len == 6U && u_memcmp(arg, "--pid1", 6U) == 0) ||
           (len == 17U && u_memcmp(arg, "--no-recvmsg-trap", 17U) == 0) ||
           (len == 13U && u_memcmp(arg, "--no-fast-svc", 13U) == 0) ||
           (len == 10U && u_memcmp(arg, "--keep-env", 10U) == 0) ||
           (len == 9U && u_memcmp(arg, "--verbose", 9U) == 0) ||
           (len == 6U && u_memcmp(arg, "--help", 6U) == 0) ||
           (len == 11U && u_memcmp(arg, "--ephemeral", 11U) == 0) ||
           (len == 6U && u_memcmp(arg, "--diff", 6U) == 0) ||
           (len == 5U && u_memcmp(arg, "--gpu", 5U) == 0) ||
           (len > 6U && u_memcmp(arg, "--gpu=", 6U) == 0) ||
           (len > 11U && u_memcmp(arg, "--gpu-sock=", 11U) == 0) ||
           (len > 10U && u_memcmp(arg, "--gpu-lib=", 10U) == 0) ||
           (len > 13U && u_memcmp(arg, "--gpu-vk-icd=", 13U) == 0) ||
           (len > 9U && u_memcmp(arg, "--rootfs=", 9U) == 0) ||
           (len > 10U && u_memcmp(arg, "--workdir=", 10U) == 0) ||
           (len > 7U && u_memcmp(arg, "--bind=", 7U) == 0) ||
           (len > 17U && u_memcmp(arg, "--kernel-release=", 17U) == 0) ||
           (len > 11U && u_memcmp(arg, "--hostname=", 11U) == 0) ||
           (len > 6U && u_memcmp(arg, "--env=", 6U) == 0) ||
           (len > 8U && u_memcmp(arg, "--upper=", 8U) == 0) ||
           (len > 8U && u_memcmp(arg, "--lower=", 8U) == 0) ||
           (len > 14U && u_memcmp(arg, "--export-diff=", 14U) == 0);
}

/* Resolve another host PID's guest metadata using a 3-tier strategy:
 *   Priority 1 (race-free): host /proc/<pid>/cmdline "--guest-exec <exe> <argv...>"
 *   Priority 2: <shm_dir>/.proc_<pid> (starttime-validated, +4 ppid inheritance hops)
 *   Priority 3: standalone ./uproot CLI option stripping (default "/bin/sh").
 * Returns 0 on success (check *out_is_uproot), or negative errno if target missing/denied. */
static __attribute__((noinline))
int vproc_resolve_other_pid_info_ex(
    int32_t host_pid,
    char   *out_exe,
    size_t  exe_sz,
    char   *out_uphl,
    size_t  uphl_sz,
    char   *out_cmd,
    size_t  cmd_cap,
    size_t *out_cmd_len,
    int    *out_is_uproot,
    size_t *out_guest_exec_off
) {
    if (out_exe && exe_sz > 0U)   out_exe[0] = '\0';
    if (out_uphl && uphl_sz > 0U) out_uphl[0] = '\0';
    if (out_cmd_len)              *out_cmd_len = 0U;
    if (out_is_uproot)            *out_is_uproot = 0;
    if (out_guest_exec_off)       *out_guest_exec_off = 0U;

    if (host_pid <= 0) {
        return -U_ENOENT;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    char exe_link_path[48];
    size_t ep = 0U;
    buf_append_str(exe_link_path, sizeof(exe_link_path) - 1U, &ep, "/proc/");
    buf_append_u64(exe_link_path, sizeof(exe_link_path) - 1U, &ep, (uint64_t)(uint32_t)host_pid);
    buf_append_str(exe_link_path, sizeof(exe_link_path) - 1U, &ep, "/exe");
    exe_link_path[ep] = '\0';

    int exe_is_uproot = 0;
    long eln = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)exe_link_path,
                           (long)(uintptr_t)sc->path_b, (long)(ULEXEC_MAX_PATH - 1U), 0, 0);
    if (eln > 0) {
        sc->path_b[eln] = '\0';
        exe_is_uproot = vproc_is_uproot_exe_path(sc->path_b);
        if (!exe_is_uproot) {
            ulexec_release_scratch(sc);
            return 0;
        }
    } else if (eln != -U_EACCES && eln != -U_EPERM && eln != -U_ENOENT && eln != -U_ESRCH) {
        ulexec_release_scratch(sc);
        return (int)eln;
    }

    size_t raw_len = 0U;
    size_t after_arg0 = 0U;
    int cr = vproc_read_proc_cmdline(host_pid, sc->path_a, sizeof(sc->path_a), &raw_len);
    if (cr < 0) {
        ulexec_release_scratch(sc);
        return cr;
    }
    if (raw_len == 0U) {
        if (!exe_is_uproot) {
            ulexec_release_scratch(sc);
            return 0;
        }
        if (out_is_uproot) {
            *out_is_uproot = 1;
        }
        goto try_meta_file;
    }

    size_t pos = 0U;
    const char *arg0 = NULL, *arg1 = NULL, *arg2 = NULL;
    size_t l0 = 0U, l1 = 0U, l2 = 0U;
    int has0 = vproc_cmdline_next_arg(sc->path_a, raw_len, &pos, &arg0, &l0);
    after_arg0 = pos;
    int has1 = vproc_cmdline_next_arg(sc->path_a, raw_len, &pos, &arg1, &l1);
    int has2 = vproc_cmdline_next_arg(sc->path_a, raw_len, &pos, &arg2, &l2);
    size_t arg3_off = pos;

    if (!exe_is_uproot) {
        if (!has0 || !vproc_is_uproot_exe_path(arg0)) {
            ulexec_release_scratch(sc);
            return 0;
        }
        exe_is_uproot = 1;
    }

    if (out_is_uproot) {
        *out_is_uproot = 1;
    }

    /* Priority 1 (race-free): [uproot, "--guest-exec", "<guest_exe>", <guest_argv...>] */
    if (has1 && has2 && l1 == 12U && u_memcmp(arg1, "--guest-exec", 12U) == 0 &&
        l2 > 0U && arg2[0] == '/') {
        if (out_exe && exe_sz > 0U) {
            size_t cp = (l2 < exe_sz - 1U) ? l2 : (exe_sz - 1U);
            u_memcpy(out_exe, arg2, cp);
            out_exe[cp] = '\0';
        }
        if (arg3_off < raw_len) {
            if (out_guest_exec_off) {
                *out_guest_exec_off = arg3_off;
            }
            size_t rem = raw_len - arg3_off;
            if (out_cmd && cmd_cap > 0U) {
                size_t cp = (rem < cmd_cap) ? rem : cmd_cap;
                u_memcpy(out_cmd, sc->path_a + arg3_off, cp);
                if (out_cmd_len) {
                    *out_cmd_len = cp;
                }
            } else if (out_cmd_len) {
                *out_cmd_len = rem;
            }
        } else {
            size_t need = l2 + 1U;
            if (out_cmd && cmd_cap > 0U) {
                size_t cp = (need < cmd_cap) ? need : cmd_cap;
                if (cp > 0U) {
                    u_memcpy(out_cmd, arg2, (cp - 1U < l2) ? (cp - 1U) : l2);
                    out_cmd[cp - 1U] = '\0';
                }
                if (out_cmd_len) {
                    *out_cmd_len = cp;
                }
            } else if (out_cmd_len) {
                *out_cmd_len = need;
            }
        }

        if (out_uphl && uphl_sz > 0U) {
            uint64_t hstart = 0ULL;
            if (vproc_read_pid_stat(host_pid, &hstart, NULL) == 0) {
                if (vproc_read_pid_meta_file(host_pid, hstart, sc->misc, sizeof(sc->misc),
                                             sc->path_c, ULEXEC_MAX_PATH,
                                             out_uphl, uphl_sz,
                                             NULL, 0U, NULL) &&
                    (u_strlen(sc->path_c) != l2 || u_memcmp(sc->path_c, arg2, l2) != 0)) {
                    out_uphl[0] = '\0';
                }
            }
        }
        ulexec_release_scratch(sc);
        return 0;
    }

    /* Priority 2: <shm_dir>/.proc_<pid> validated by starttime (+ up to 4 ppid hops
     * while host exe and cmdline match, covering untrapped clone(SIGCHLD) forks and
     * In-Place uexecve() processes whose original kernel [stack] was unmapped). */
try_meta_file:;
    uint64_t cur_start = 0ULL;
    int32_t  cur_ppid  = 0;
    if (vproc_read_pid_stat(host_pid, &cur_start, &cur_ppid) == 0) {
        if (vproc_read_pid_meta_file(host_pid, cur_start, sc->misc, sizeof(sc->misc),
                                     out_exe, exe_sz, out_uphl, uphl_sz,
                                     out_cmd, cmd_cap, out_cmd_len)) {
            ulexec_release_scratch(sc);
            return 0;
        }
        long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
        int32_t walk_pid = cur_ppid;
        for (int hop = 0; hop < 4 && walk_pid > 1; hop++) {
            size_t pep = 0U;
            buf_append_str(exe_link_path, sizeof(exe_link_path) - 1U, &pep, "/proc/");
            buf_append_u64(exe_link_path, sizeof(exe_link_path) - 1U, &pep,
                           (uint64_t)(uint32_t)walk_pid);
            buf_append_str(exe_link_path, sizeof(exe_link_path) - 1U, &pep, "/exe");
            exe_link_path[pep] = '\0';
            long peln = raw_syscall(U_NR_readlinkat, U_AT_FDCWD,
                                    (long)(uintptr_t)exe_link_path,
                                    (long)(uintptr_t)sc->path_b,
                                    (long)(ULEXEC_MAX_PATH - 1U), 0, 0);
            if (peln <= 0) {
                break;
            }
            sc->path_b[peln] = '\0';
            if (!vproc_is_uproot_exe_path(sc->path_b)) {
                break;
            }
            size_t p_raw_len = 0U;
            if (vproc_read_proc_cmdline(walk_pid, sc->path_c, sizeof(sc->path_c),
                                        &p_raw_len) < 0 ||
                p_raw_len != raw_len ||
                u_memcmp(sc->path_c, sc->path_a, raw_len) != 0) {
                break;
            }
            uint64_t p_start = 0ULL;
            int32_t  p_ppid  = 0;
            if (vproc_read_pid_stat(walk_pid, &p_start, &p_ppid) != 0) {
                break;
            }
            if (vproc_read_pid_meta_file(walk_pid, p_start, sc->misc, sizeof(sc->misc),
                                         out_exe, exe_sz, out_uphl, uphl_sz,
                                         out_cmd, cmd_cap, out_cmd_len)) {
                ulexec_release_scratch(sc);
                return 0;
            }
            if (my_pid > 0 && walk_pid == (int32_t)my_pid &&
                g_state.guest_exe_vpath[0] == '/') {
                if (out_exe && exe_sz > 0U) {
                    u_strcpy_safe(out_exe, exe_sz, g_state.guest_exe_vpath);
                }
                if (out_uphl && uphl_sz > 0U) {
                    u_strcpy_safe(out_uphl, uphl_sz, g_state.guest_exe_uphl_vpath);
                }
                if (out_cmd && cmd_cap > 0U) {
                    size_t cp = (g_guest_cmdline_len < cmd_cap) ? g_guest_cmdline_len : cmd_cap;
                    if (cp > 0U) {
                        u_memcpy(out_cmd, g_guest_cmdline, cp);
                    }
                    if (out_cmd_len) {
                        *out_cmd_len = cp;
                    }
                } else if (out_cmd_len) {
                    *out_cmd_len = g_guest_cmdline_len;
                }
                ulexec_release_scratch(sc);
                return 0;
            }
            if (p_ppid == walk_pid) {
                break;
            }
            walk_pid = p_ppid;
        }
    }

    /* Priority 3 (standalone CLI fallback): strip ./uproot flags (-r/-w/-b/-k/-e/...). */
    if (raw_len == 0U) {
        ulexec_release_scratch(sc);
        return 0;
    }
    size_t scan = after_arg0;
    size_t cmd_off = raw_len;
    const char *first_arg = NULL;
    size_t first_len = 0U;

    while (scan < raw_len) {
        size_t item_start = scan;
        const char *tok = NULL;
        size_t tlen = 0U;
        if (!vproc_cmdline_next_arg(sc->path_a, raw_len, &scan, &tok, &tlen)) {
            break;
        }
        if (tlen == 2U && tok[0] == '-' && tok[1] == '-') {
            cmd_off = scan;
            size_t tmp_scan = scan;
            if (!vproc_cmdline_next_arg(sc->path_a, raw_len, &tmp_scan, &first_arg, &first_len)) {
                first_arg = NULL;
                first_len = 0U;
            }
            break;
        }
        if (tlen == 0U || tok[0] != '-' || tlen == 1U) {
            cmd_off = item_start;
            first_arg = tok;
            first_len = tlen;
            break;
        }
        if (vproc_is_standalone_1arg_opt(tok, tlen)) {
            continue;
        }
        if (vproc_is_standalone_2arg_opt(tok, tlen)) {
            const char *val = NULL;
            size_t vlen = 0U;
            (void)vproc_cmdline_next_arg(sc->path_a, raw_len, &scan, &val, &vlen);
            continue;
        }
        cmd_off = item_start;
        first_arg = tok;
        first_len = tlen;
        break;
    }

    if (cmd_off < raw_len && first_arg != NULL && first_len > 0U) {
        if (out_exe && exe_sz > 0U) {
            if (first_arg[0] == '/') {
                size_t cp = (first_len < exe_sz - 1U) ? first_len : (exe_sz - 1U);
                u_memcpy(out_exe, first_arg, cp);
                out_exe[cp] = '\0';
            } else {
                out_exe[0] = '/';
                size_t cp = (first_len < exe_sz - 2U) ? first_len : (exe_sz - 2U);
                u_memcpy(out_exe + 1U, first_arg, cp);
                out_exe[1U + cp] = '\0';
            }
        }
        if (out_guest_exec_off) {
            *out_guest_exec_off = cmd_off;
        }
        size_t rem = raw_len - cmd_off;
        if (out_cmd && cmd_cap > 0U) {
            size_t cp = (rem < cmd_cap) ? rem : cmd_cap;
            u_memcpy(out_cmd, sc->path_a + cmd_off, cp);
            if (out_cmd_len) {
                *out_cmd_len = cp;
            }
        } else if (out_cmd_len) {
            *out_cmd_len = rem;
        }
    } else {
        static const char k_default_sh[] = "/bin/sh";
        if (out_exe && exe_sz > 0U) {
            u_strcpy_safe(out_exe, exe_sz, k_default_sh);
        }
        if (out_cmd && cmd_cap > 0U) {
            size_t cp = (sizeof(k_default_sh) < cmd_cap) ? sizeof(k_default_sh) : cmd_cap;
            u_memcpy(out_cmd, k_default_sh, cp);
            if (out_cmd_len) {
                *out_cmd_len = cp;
            }
        } else if (out_cmd_len) {
            *out_cmd_len = sizeof(k_default_sh);
        }
    }

    ulexec_release_scratch(sc);
    return 0;
}

static int vproc_resolve_other_pid_info(
    int32_t host_pid,
    char   *out_exe,
    size_t  exe_sz,
    char   *out_uphl,
    size_t  uphl_sz,
    char   *out_cmd,
    size_t  cmd_cap,
    size_t *out_cmd_len,
    int    *out_is_uproot
) {
    return vproc_resolve_other_pid_info_ex(
        host_pid, out_exe, exe_sz, out_uphl, uphl_sz,
        out_cmd, cmd_cap, out_cmd_len, out_is_uproot, NULL
    );
}

static __attribute__((noinline))
long vproc_stream_cmdline_from_offset(long hfd, size_t skip_off,
                                      const char *fb_cmd, size_t fb_len,
                                      int flags) {
    long out_fd = create_empty_memfd("cmdline", flags | U_O_CLOEXEC);
    if (out_fd < 0) {
        return out_fd;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return -U_ENOMEM;
    }

    size_t skipped = 0U;
    size_t total_written = 0U;
    long err = 0;
    for (;;) {
        long nr = raw_syscall(U_NR_read, hfd, (long)(uintptr_t)sc->misc,
                              (long)sizeof(sc->misc), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr < 0) {
            err = nr;
            break;
        }
        if (nr == 0) {
            break;
        }
        size_t n = (size_t)nr;
        size_t start = 0U;
        if (skipped < skip_off) {
            size_t need_skip = skip_off - skipped;
            if (n <= need_skip) {
                skipped += n;
                continue;
            }
            skipped = skip_off;
            start = need_skip;
        }
        long wr = write_all_fd(out_fd, sc->misc + start, n - start);
        if (wr < 0) {
            err = wr;
            break;
        }
        total_written += (n - start);
    }

    if (err == 0 && total_written == 0U && fb_cmd && fb_len > 0U) {
        err = write_all_fd(out_fd, fb_cmd, fb_len);
    }
    ulexec_release_scratch(sc);

    if (err < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return err;
    }
    long lr = raw_syscall(U_NR_lseek, out_fd, 0, U_SEEK_SET, 0, 0, 0);
    if (lr < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return lr;
    }
    return vproc_reopen_memfd_with_flags(out_fd, flags);
}

static __attribute__((noinline)) long synth_proc_self_mountstats(int flags);

static __attribute__((noinline))
long vproc_open_ancestor_pid_env(int32_t host_pid, int32_t tppid, int flags) {
    if (host_pid <= 0 || tppid <= 1) {
        return -U_ENOENT;
    }
    int32_t  anc_pids[4];
    uint64_t anc_starts[4];
    int n_anc = 0;

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOENT;
    }
    size_t raw_len = 0U;
    if (vproc_read_proc_cmdline(host_pid, sc->path_a, sizeof(sc->path_a), &raw_len) == 0) {
        int32_t cur = tppid;
        for (int hop = 0; hop < 4 && cur > 1; hop++) {
            size_t p_raw_len = 0U;
            if (vproc_read_proc_cmdline(cur, sc->path_b, sizeof(sc->path_b),
                                        &p_raw_len) < 0 ||
                p_raw_len != raw_len ||
                (raw_len > 0U && u_memcmp(sc->path_b, sc->path_a, raw_len) != 0)) {
                break;
            }
            uint64_t pstart = 0ULL;
            int32_t  pppid  = 0;
            if (vproc_read_pid_stat(cur, &pstart, &pppid) != 0) {
                break;
            }
            anc_pids[n_anc]   = cur;
            anc_starts[n_anc] = pstart;
            n_anc++;
            if (pppid <= 1 || pppid == cur) {
                break;
            }
            cur = pppid;
        }
    }
    ulexec_release_scratch(sc);

    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    for (int i = 0; i < n_anc; i++) {
        int32_t cur = anc_pids[i];
        if (!vproc_is_guest_pid(cur)) {
            break;
        }
        long afd = vproc_open_pid_env_file(cur, anc_starts[i], flags);
        if (afd >= 0) {
            return afd;
        }
        if (my_pid > 0 && cur == (int32_t)my_pid && g_guest_environ_valid) {
            return create_memfd_with_content("environ", g_guest_environ_ptr,
                                             g_guest_environ_len, flags);
        }
    }
    return -U_ENOENT;
}

static __attribute__((noinline))
long vproc_try_open_other_proc(vproc_other_kind_t okind, int32_t host_pid,
                               int is_self_pid, const char *host_path, int flags) {
    if (okind == VPROC_OTHER_ENVIRON) {
        if (!is_self_pid && !vproc_is_guest_pid(host_pid)) {
            return vproc_enoent_or_eacces_for_pid(host_pid, NULL, 0U);
        }
        if (flags & U_O_DIRECTORY) {
            return -U_ENOTDIR;
        }
        if (!(flags & U_O_PATH)) {
            if ((flags & U_O_ACCMODE) != U_O_RDONLY || (flags & U_O_TRUNC)) {
                return -U_EACCES;
            }
            if ((flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
                return -U_EEXIST;
            }
        }
        if (is_self_pid && g_guest_environ_valid) {
            return create_memfd_with_content("environ", g_guest_environ_ptr,
                                             g_guest_environ_len, flags);
        }
        long hfd = try_host_open(host_path, U_O_RDONLY | U_O_CLOEXEC);
        if (hfd < 0) {
            return hfd;
        }
        uint64_t tstart = 0ULL;
        int32_t  tppid  = 0;
        int have_stat = (vproc_read_pid_stat(host_pid, &tstart, &tppid) == 0) ? 1 : 0;
        if (have_stat) {
            long efd = vproc_open_pid_env_file(host_pid, tstart, flags);
            if (efd >= 0) {
                raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
                return efd;
            }
            long afd = vproc_open_ancestor_pid_env(host_pid, tppid, flags);
            if (afd >= 0) {
                raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
                return afd;
            }
        }
        size_t wrote = 0U;
        return synth_proc_environ_from_fd(hfd, flags, &wrote);
    }

    if (okind == VPROC_OTHER_MOUNTSTATS) {
        if (!is_self_pid && !vproc_is_guest_pid(host_pid)) {
            return vproc_enoent_or_eacces_for_pid(host_pid, NULL, 0U);
        }
        if (!is_self_pid) {
            char pdir[48];
            size_t pdp = 0U;
            buf_append_str(pdir, sizeof(pdir) - 1U, &pdp, "/proc/");
            buf_append_u64(pdir, sizeof(pdir) - 1U, &pdp, (uint64_t)(uint32_t)host_pid);
            pdir[pdp] = '\0';
            vproc_stat_t pst;
            long sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)pdir,
                                  (long)(uintptr_t)&pst, 0, 0, 0);
            if (sr < 0) {
                return sr;
            }
        }
        if (flags & U_O_DIRECTORY) {
            return -U_ENOTDIR;
        }
        if (!(flags & U_O_PATH)) {
            if ((flags & U_O_ACCMODE) != U_O_RDONLY || (flags & U_O_TRUNC)) {
                return -U_EACCES;
            }
            if ((flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
                return -U_EEXIST;
            }
        }
        return synth_proc_self_mountstats(flags);
    }

    int non_ro = ((flags & U_O_PATH) ||
                  (flags & U_O_DIRECTORY) ||
                  (flags & U_O_ACCMODE) != U_O_RDONLY ||
                  (flags & (U_O_CREAT | U_O_TRUNC | U_O_APPEND))) ? 1 : 0;
    if (non_ro) {
        return try_host_open(host_path, flags);
    }

    if (okind == VPROC_OTHER_CMDLINE) {
        long hfd = try_host_open(host_path, U_O_RDONLY | U_O_CLOEXEC);
        if (hfd < 0) {
            return hfd;
        }
        if (is_self_pid) {
            raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
            return create_memfd_with_content("cmdline", g_guest_cmdline,
                                             g_guest_cmdline_len, flags);
        }

        ulexec_scratch_t *sc = ulexec_acquire_scratch();
        if (!sc) {
            raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
            return -U_ENOMEM;
        }
        int is_uproot = 0;
        size_t cmd_len = 0U;
        size_t guest_exec_off = 0U;
        int rr = vproc_resolve_other_pid_info_ex(
            host_pid, NULL, 0U, NULL, 0U,
            sc->misc, sizeof(sc->misc), &cmd_len,
            &is_uproot, &guest_exec_off
        );
        if (rr < 0) {
            ulexec_release_scratch(sc);
            raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
            return (long)rr;
        }
        if (!is_uproot) {
            ulexec_release_scratch(sc);
            if ((flags & ~(U_O_RDONLY | U_O_CLOEXEC | U_O_NONBLOCK)) == 0) {
                if (!(flags & U_O_CLOEXEC)) {
                    raw_syscall(U_NR_fcntl, hfd, U_F_SETFD, 0, 0, 0, 0);
                }
                if (flags & U_O_NONBLOCK) {
                    raw_syscall(U_NR_fcntl, hfd, U_F_SETFL, (long)U_O_NONBLOCK, 0, 0, 0);
                }
                return hfd;
            }
            raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
            return try_host_open(host_path, flags);
        }

        long res;
        if (guest_exec_off > 0U) {
            res = vproc_stream_cmdline_from_offset(hfd, guest_exec_off,
                                                   sc->misc, cmd_len, flags);
        } else {
            res = create_memfd_with_content("cmdline", sc->misc, cmd_len, flags);
        }
        raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
        ulexec_release_scratch(sc);
        return res;
    }

    if (okind == VPROC_OTHER_MAPS) {
        if (is_self_pid) {
            return synth_proc_stream_ex(host_path, flags,
                                        g_state.guest_exe_vpath,
                                        g_state.guest_exe_uphl_vpath, 1);
        }
        ulexec_scratch_t *sc = ulexec_acquire_scratch();
        if (!sc) {
            return -U_ENOMEM;
        }
        int is_uproot = 0;
        int rr = vproc_resolve_other_pid_info(
            host_pid,
            sc->path_a, ULEXEC_MAX_PATH,
            sc->path_b, ULEXEC_MAX_PATH,
            NULL, 0U, NULL, &is_uproot
        );
        if (rr < 0) {
            ulexec_release_scratch(sc);
            return (long)rr;
        }
        if (!is_uproot) {
            ulexec_release_scratch(sc);
            return try_host_open(host_path, flags);
        }
        long res = synth_proc_stream_ex(host_path, flags, sc->path_a, sc->path_b, 0);
        ulexec_release_scratch(sc);
        return res;
    }

    return -U_ENOENT;
}

/* Return 1 with guest virtual exe path when vpath is /proc/<other_pid>/exe
 * (or /proc/<pid>/task/<tid>/exe, mapping 1 -> init_pid) of a live uProot
 * process; returns 0 otherwise. NEVER calls vfs_resolve_at() (zero recursion). */
int vproc_resolve_other_exe_vpath(const char *vpath, char *out_vpath, size_t out_sz) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VPROC) ||
        !vpath || !out_vpath || out_sz < 2U ||
        u_strncmp(vpath, "/proc/", 6U) != 0) {
        return 0;
    }

    int32_t host_pid = 0;
    int32_t tid = 0;
    int is_self_pid = 0;
    char host_path[64];
    vproc_other_kind_t okind = vproc_parse_proc_pid_leaf(
        vpath, &host_pid, &tid, &is_self_pid, host_path, sizeof(host_path)
    );
    if (okind != VPROC_OTHER_EXE || (is_self_pid && tid == 0)) {
        return 0;
    }
    if (!is_self_pid && !vproc_is_guest_pid(host_pid)) {
        return 0;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return 0;
    }

    long hn = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                          (long)(uintptr_t)sc->path_a, (long)(ULEXEC_MAX_PATH - 1U), 0, 0);
    if (hn <= 0) {
        ulexec_release_scratch(sc);
        return 0;
    }
    sc->path_a[hn] = '\0';

    if (is_self_pid) {
        ulexec_release_scratch(sc);
        if (g_state.guest_exe_vpath[0] == '/' &&
            u_strlen(g_state.guest_exe_vpath) + 1U <= out_sz) {
            u_strcpy_safe(out_vpath, out_sz, g_state.guest_exe_vpath);
            return 1;
        }
        return 0;
    }

    if (!vproc_is_uproot_exe_path(sc->path_a)) {
        ulexec_release_scratch(sc);
        return 0;
    }

    int is_uproot = 0;
    int rr = vproc_resolve_other_pid_info(
        host_pid, sc->path_b, ULEXEC_MAX_PATH,
        NULL, 0U, NULL, 0U, NULL, &is_uproot
    );
    int ok = 0;
    if (rr == 0 && is_uproot && sc->path_b[0] == '/' &&
        u_strlen(sc->path_b) + 1U <= out_sz) {
        u_strcpy_safe(out_vpath, out_sz, sc->path_b);
        ok = 1;
    }
    ulexec_release_scratch(sc);
    return ok;
}

/* Handle readlink/readlinkat on /proc/<other_pid>/exe (and task/<tid>/exe).
 * Verifies host readlinkat first (preserving -ENOENT/-EACCES), returns virtual
 * exe for uProot processes, and translates non-uProot targets only if inside
 * rootfs/mounts. Returns 1 if handled (*out_ret set), 0 otherwise. */
int vproc_try_readlink_other_exe(const char *vpath, long buf_ptr, long bufsz, long *out_ret) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VPROC) ||
        !vpath || !out_ret ||
        u_strncmp(vpath, "/proc/", 6U) != 0) {
        return 0;
    }

    int32_t host_pid = 0;
    int32_t tid = 0;
    int is_self_pid = 0;
    char host_path[64];
    vproc_other_kind_t okind = vproc_parse_proc_pid_leaf(
        vpath, &host_pid, &tid, &is_self_pid, host_path, sizeof(host_path)
    );
    if (okind != VPROC_OTHER_EXE || (is_self_pid && tid == 0)) {
        return 0;
    }
    if (!is_self_pid && !vproc_is_guest_pid(host_pid)) {
        *out_ret = vproc_enoent_or_eacces_for_pid(host_pid, NULL, 0U);
        return 1;
    }
    if (bufsz <= 0) {
        *out_ret = -U_EINVAL;
        return 1;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        *out_ret = -U_ENOMEM;
        return 1;
    }

    long hn = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                          (long)(uintptr_t)sc->path_a, (long)(sizeof(sc->path_a) - 1U), 0, 0);
    if (hn < 0) {
        ulexec_release_scratch(sc);
        *out_ret = hn;
        return 1;
    }
    if (buf_ptr == 0) {
        ulexec_release_scratch(sc);
        *out_ret = -U_EFAULT;
        return 1;
    }
    sc->path_a[hn] = '\0';

    if (is_self_pid && g_state.guest_exe_vpath[0] == '/') {
        size_t vlen = u_strlen(g_state.guest_exe_vpath);
        size_t cp = (vlen < (size_t)bufsz) ? vlen : (size_t)bufsz;
        u_memcpy((void *)(uintptr_t)buf_ptr, g_state.guest_exe_vpath, cp);
        ulexec_release_scratch(sc);
        *out_ret = (long)cp;
        return 1;
    }

    if (vproc_is_uproot_exe_path(sc->path_a)) {
        int is_uproot = 0;
        int rr = vproc_resolve_other_pid_info(
            host_pid, sc->path_b, ULEXEC_MAX_PATH,
            NULL, 0U, NULL, 0U, NULL, &is_uproot
        );
        if (rr == 0 && is_uproot && sc->path_b[0] == '/') {
            size_t vlen = u_strlen(sc->path_b);
            size_t cp = (vlen < (size_t)bufsz) ? vlen : (size_t)bufsz;
            u_memcpy((void *)(uintptr_t)buf_ptr, sc->path_b, cp);
            ulexec_release_scratch(sc);
            *out_ret = (long)cp;
            return 1;
        }
    }

    /* Non-uProot target: apply vfs_host_to_virtual only if inside rootfs/mounts,
     * preserving optional " (deleted)" suffix; else return raw host target. */
    size_t tlen = (size_t)hn;
    int is_del = 0;
    if (tlen > 10U && u_memcmp(sc->path_a + tlen - 10U, " (deleted)", 10U) == 0) {
        is_del = 1;
        sc->path_a[tlen - 10U] = '\0';
    }
    if (sc->path_a[0] == '/' &&
        vfs_host_to_virtual(sc->path_a, sc->path_b, sizeof(sc->path_b) - 12U) == 0) {
        size_t vlen = u_strlen(sc->path_b);
        if (is_del) {
            u_memcpy(sc->path_b + vlen, " (deleted)", 11U);
            vlen += 10U;
        }
        size_t cp = (vlen < (size_t)bufsz) ? vlen : (size_t)bufsz;
        u_memcpy((void *)(uintptr_t)buf_ptr, sc->path_b, cp);
        ulexec_release_scratch(sc);
        *out_ret = (long)cp;
        return 1;
    }
    if (is_del) {
        sc->path_a[tlen - 10U] = ' ';
    }
    size_t cp = (tlen < (size_t)bufsz) ? tlen : (size_t)bufsz;
    u_memcpy((void *)(uintptr_t)buf_ptr, sc->path_a, cp);
    ulexec_release_scratch(sc);
    *out_ret = (long)cp;
    return 1;
}

static size_t mountinfo_escape_path(const char *src, size_t slen, char *dst, size_t cap) {
    size_t pos = 0U;
    for (size_t i = 0U; i < slen; i++) {
        char c = src[i];
        if (c == ' ') {
            buf_append_bytes(dst, cap, &pos, "\\040", 4U);
        } else if (c == '\t') {
            buf_append_bytes(dst, cap, &pos, "\\011", 4U);
        } else if (c == '\n') {
            buf_append_bytes(dst, cap, &pos, "\\012", 4U);
        } else if (c == '\\') {
            buf_append_bytes(dst, cap, &pos, "\\134", 4U);
        } else {
            buf_append_bytes(dst, cap, &pos, &c, 1U);
        }
    }
    return pos;
}

static __attribute__((noinline)) long synth_proc_self_mountinfo(int flags) {
    long out_fd = create_empty_memfd("mountinfo", flags | U_O_CLOEXEC);
    if (out_fd < 0) {
        return out_fd;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return -U_ENOMEM;
    }

    vproc_outbuf_t ob;
    ob.fd  = out_fd;
    ob.buf = sc->misc;
    ob.cap = sizeof(sc->misc);
    ob.len = 0U;
    ob.err = 0;

    if (vfs_overlay_active()) {
        outbuf_write_str(&ob, "1 1 0:1 / / rw,relatime - overlay rootfs rw\n");
    } else {
        outbuf_write_str(&ob, "1 1 0:1 / / rw,relatime - ext4 rootfs rw\n");
    }
    uint64_t mnt_id = 6ULL;
    uint64_t minor  = 8ULL;
    if (!g_state.virt_chroot_active) {
        outbuf_write_str(&ob, "2 1 0:4 / /proc rw,nosuid,nodev,noexec,relatime - proc proc rw\n");
        outbuf_write_str(&ob, "3 1 0:5 / /dev rw,nosuid,relatime - devtmpfs devtmpfs rw\n");
        outbuf_write_str(&ob, "4 3 0:6 / /dev/shm rw,nosuid,nodev,relatime - tmpfs tmpfs rw\n");
        outbuf_write_str(&ob, "5 1 0:7 / /sys ro,nosuid,nodev,noexec,relatime - sysfs sysfs ro\n");

        uint32_t mc = g_state.cfg.mount_count;
        if (mc > ULEXEC_MAX_MOUNTS) {
            mc = ULEXEC_MAX_MOUNTS;
        }

        for (uint32_t i = 0U; i < mc && ob.err == 0; i++) {
            const ulexec_mount_t *m = &g_state.cfg.mounts[i];
            const char *dst = m->dst;
            if (dst[0] != '/') {
                continue;
            }
            size_t dlen = u_strlen(dst);
            while (dlen > 1U && dst[dlen - 1U] == '/') {
                dlen--;
            }
            if (dlen == 1U ||
                (dlen == 5U && u_memcmp(dst, "/proc", 5U) == 0) ||
                (dlen == 4U && u_memcmp(dst, "/dev", 4U) == 0) ||
                (dlen == 8U && u_memcmp(dst, "/dev/shm", 8U) == 0) ||
                (dlen == 4U && u_memcmp(dst, "/sys", 4U) == 0)) {
                continue;
            }
            int dup = 0;
            for (uint32_t j = 0U; j < i; j++) {
                const char *pd = g_state.cfg.mounts[j].dst;
                size_t plen = u_strlen(pd);
                while (plen > 1U && pd[plen - 1U] == '/') {
                    plen--;
                }
                if (plen == dlen && u_memcmp(pd, dst, dlen) == 0) {
                    dup = 1;
                    break;
                }
            }
            if (dup) {
                continue;
            }

            size_t elen = mountinfo_escape_path(dst, dlen, sc->path_c, sizeof(sc->path_c));
            int is_ro = (m->flags & ULEXEC_MOUNT_RO) ? 1 : 0;

            outbuf_write_u64(&ob, mnt_id++);
            outbuf_write_str(&ob, " 1 0:");
            outbuf_write_u64(&ob, minor++);
            outbuf_write_str(&ob, " / ");
            outbuf_write(&ob, sc->path_c, elen);
            if (is_ro) {
                outbuf_write_str(&ob, " ro,relatime - ext4 bind ro\n");
            } else {
                outbuf_write_str(&ob, " rw,relatime - ext4 bind rw\n");
            }
        }
    }

    outbuf_flush(&ob);
    if (ob.err == 0 && vmnt_has_mounts()) {
        vmnt_emit_proc_mounts(1, (int)out_fd, sc->path_c, sizeof(sc->path_c), &mnt_id, &minor);
    }
    ulexec_release_scratch(sc);

    if (ob.err < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return ob.err;
    }

    long lr = raw_syscall(U_NR_lseek, out_fd, 0, U_SEEK_SET, 0, 0, 0);
    if (lr < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return lr;
    }
    return vproc_reopen_memfd_with_flags(out_fd, flags);
}

static __attribute__((noinline)) long synth_proc_self_mounts(int flags) {
    long out_fd = create_empty_memfd("mounts", flags | U_O_CLOEXEC);
    if (out_fd < 0) {
        return out_fd;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return -U_ENOMEM;
    }

    vproc_outbuf_t ob;
    ob.fd  = out_fd;
    ob.buf = sc->misc;
    ob.cap = sizeof(sc->misc);
    ob.len = 0U;
    ob.err = 0;

    if (vfs_overlay_active()) {
        outbuf_write_str(&ob, "rootfs / overlay rw,relatime 0 0\n");
    } else {
        outbuf_write_str(&ob, "rootfs / ext4 rw,relatime 0 0\n");
    }
    if (!g_state.virt_chroot_active) {
        outbuf_write_str(&ob, "proc /proc proc rw,nosuid,nodev,noexec,relatime 0 0\n");
        outbuf_write_str(&ob, "devtmpfs /dev devtmpfs rw,nosuid,relatime 0 0\n");
        outbuf_write_str(&ob, "tmpfs /dev/shm tmpfs rw,nosuid,nodev,relatime 0 0\n");
        outbuf_write_str(&ob, "sysfs /sys sysfs ro,nosuid,nodev,noexec,relatime 0 0\n");

        uint32_t mc = g_state.cfg.mount_count;
        if (mc > ULEXEC_MAX_MOUNTS) {
            mc = ULEXEC_MAX_MOUNTS;
        }
        for (uint32_t i = 0U; i < mc && ob.err == 0; i++) {
            const ulexec_mount_t *m = &g_state.cfg.mounts[i];
            const char *dst = m->dst;
            if (dst[0] != '/') {
                continue;
            }
            size_t dlen = u_strlen(dst);
            while (dlen > 1U && dst[dlen - 1U] == '/') {
                dlen--;
            }
            if (dlen == 1U ||
                (dlen == 5U && u_memcmp(dst, "/proc", 5U) == 0) ||
                (dlen == 4U && u_memcmp(dst, "/dev", 4U) == 0) ||
                (dlen == 8U && u_memcmp(dst, "/dev/shm", 8U) == 0) ||
                (dlen == 4U && u_memcmp(dst, "/sys", 4U) == 0)) {
                continue;
            }
            int dup = 0;
            for (uint32_t j = 0U; j < i; j++) {
                const char *pd = g_state.cfg.mounts[j].dst;
                size_t plen = u_strlen(pd);
                while (plen > 1U && pd[plen - 1U] == '/') {
                    plen--;
                }
                if (plen == dlen && u_memcmp(pd, dst, dlen) == 0) {
                    dup = 1;
                    break;
                }
            }
            if (dup) {
                continue;
            }

            size_t elen = mountinfo_escape_path(dst, dlen, sc->path_c, sizeof(sc->path_c));
            int is_ro = (m->flags & ULEXEC_MOUNT_RO) ? 1 : 0;
            outbuf_write_str(&ob, "bind ");
            outbuf_write(&ob, sc->path_c, elen);
            if (is_ro) {
                outbuf_write_str(&ob, " ext4 ro,relatime 0 0\n");
            } else {
                outbuf_write_str(&ob, " ext4 rw,relatime 0 0\n");
            }
        }
    }

    outbuf_flush(&ob);
    if (ob.err == 0 && vmnt_has_mounts()) {
        uint64_t dummy_id = 6ULL, dummy_min = 8ULL;
        vmnt_emit_proc_mounts(0, (int)out_fd, sc->path_c, sizeof(sc->path_c), &dummy_id, &dummy_min);
    }
    ulexec_release_scratch(sc);

    if (ob.err < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return ob.err;
    }

    long lr = raw_syscall(U_NR_lseek, out_fd, 0, U_SEEK_SET, 0, 0, 0);
    if (lr < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return lr;
    }
    return vproc_reopen_memfd_with_flags(out_fd, flags);
}

static void mountstats_emit_vmnt_line(vproc_outbuf_t *ob, const char *line, size_t llen) {
    size_t i = 0U;
    while (i < llen && (line[i] == ' ' || line[i] == '\t')) i++;
    size_t s0 = i;
    while (i < llen && line[i] != ' ' && line[i] != '\t' && line[i] != '\n') i++;
    size_t l0 = i - s0;
    while (i < llen && (line[i] == ' ' || line[i] == '\t')) i++;
    size_t s1 = i;
    while (i < llen && line[i] != ' ' && line[i] != '\t' && line[i] != '\n') i++;
    size_t l1 = i - s1;
    while (i < llen && (line[i] == ' ' || line[i] == '\t')) i++;
    size_t s2 = i;
    while (i < llen && line[i] != ' ' && line[i] != '\t' && line[i] != '\n') i++;
    size_t l2 = i - s2;
    if (l0 == 0U || l1 == 0U || l2 == 0U) {
        return;
    }
    outbuf_write_str(ob, "device ");
    outbuf_write(ob, line + s0, l0);
    outbuf_write_str(ob, " mounted on ");
    outbuf_write(ob, line + s1, l1);
    outbuf_write_str(ob, " with fstype ");
    outbuf_write(ob, line + s2, l2);
    outbuf_write(ob, "\n", 1U);
}

static __attribute__((noinline)) long synth_proc_self_mountstats(int flags) {
    long out_fd = create_empty_memfd("mountstats", flags | U_O_CLOEXEC);
    if (out_fd < 0) {
        return out_fd;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return -U_ENOMEM;
    }

    vproc_outbuf_t ob;
    ob.fd  = out_fd;
    ob.buf = sc->misc;
    ob.cap = sizeof(sc->misc);
    ob.len = 0U;
    ob.err = 0;

    if (vfs_overlay_active()) {
        outbuf_write_str(&ob, "device rootfs mounted on / with fstype overlay\n");
    } else {
        outbuf_write_str(&ob, "device rootfs mounted on / with fstype ext4\n");
    }
    if (!g_state.virt_chroot_active) {
        outbuf_write_str(&ob, "device proc mounted on /proc with fstype proc\n");
        outbuf_write_str(&ob, "device devtmpfs mounted on /dev with fstype devtmpfs\n");
        outbuf_write_str(&ob, "device tmpfs mounted on /dev/shm with fstype tmpfs\n");
        outbuf_write_str(&ob, "device sysfs mounted on /sys with fstype sysfs\n");

        uint32_t mc = g_state.cfg.mount_count;
        if (mc > ULEXEC_MAX_MOUNTS) {
            mc = ULEXEC_MAX_MOUNTS;
        }
        for (uint32_t i = 0U; i < mc && ob.err == 0; i++) {
            const ulexec_mount_t *m = &g_state.cfg.mounts[i];
            const char *dst = m->dst;
            if (dst[0] != '/') {
                continue;
            }
            size_t dlen = u_strlen(dst);
            while (dlen > 1U && dst[dlen - 1U] == '/') {
                dlen--;
            }
            if (dlen == 1U ||
                (dlen == 5U && u_memcmp(dst, "/proc", 5U) == 0) ||
                (dlen == 4U && u_memcmp(dst, "/dev", 4U) == 0) ||
                (dlen == 8U && u_memcmp(dst, "/dev/shm", 8U) == 0) ||
                (dlen == 4U && u_memcmp(dst, "/sys", 4U) == 0)) {
                continue;
            }
            int dup = 0;
            for (uint32_t j = 0U; j < i; j++) {
                const char *pd = g_state.cfg.mounts[j].dst;
                size_t plen = u_strlen(pd);
                while (plen > 1U && pd[plen - 1U] == '/') {
                    plen--;
                }
                if (plen == dlen && u_memcmp(pd, dst, dlen) == 0) {
                    dup = 1;
                    break;
                }
            }
            if (dup) {
                continue;
            }

            size_t elen = mountinfo_escape_path(dst, dlen, sc->path_c, sizeof(sc->path_c));
            outbuf_write_str(&ob, "device bind mounted on ");
            outbuf_write(&ob, sc->path_c, elen);
            outbuf_write_str(&ob, " with fstype ext4\n");
        }
    }

    if (ob.err == 0 && vmnt_has_mounts()) {
        long tmp_fd = create_empty_memfd("vmnt_ms", U_O_CLOEXEC);
        if (tmp_fd >= 0) {
            uint64_t dummy_id = 6ULL, dummy_min = 8ULL;
            int emitted = vmnt_emit_proc_mounts(0, (int)tmp_fd, sc->path_c,
                                                sizeof(sc->path_c), &dummy_id, &dummy_min);
            if (emitted > 0 && raw_syscall(U_NR_lseek, tmp_fd, 0, U_SEEK_SET, 0, 0, 0) == 0) {
                char  *inbuf = sc->path_a;
                char  *lbuf  = sc->path_b;
                size_t llen  = 0U;
                const size_t lmax = sizeof(sc->path_b) - 1U;
                for (;;) {
                    long nr = raw_syscall(U_NR_read, tmp_fd, (long)(uintptr_t)inbuf,
                                          (long)sizeof(sc->path_a), 0, 0, 0);
                    if (nr == -U_EINTR) {
                        continue;
                    }
                    if (nr <= 0) {
                        break;
                    }
                    for (size_t k = 0U; k < (size_t)nr && ob.err == 0; k++) {
                        char c = inbuf[k];
                        if (c == '\n') {
                            mountstats_emit_vmnt_line(&ob, lbuf, llen);
                            llen = 0U;
                        } else if (llen < lmax) {
                            lbuf[llen++] = c;
                        }
                    }
                }
                if (llen > 0U && ob.err == 0) {
                    mountstats_emit_vmnt_line(&ob, lbuf, llen);
                }
            }
            raw_syscall(U_NR_close, tmp_fd, 0, 0, 0, 0, 0);
        }
    }

    outbuf_flush(&ob);
    ulexec_release_scratch(sc);

    if (ob.err < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return ob.err;
    }

    long lr = raw_syscall(U_NR_lseek, out_fd, 0, U_SEEK_SET, 0, 0, 0);
    if (lr < 0) {
        raw_syscall(U_NR_close, out_fd, 0, 0, 0, 0, 0);
        return lr;
    }
    return vproc_reopen_memfd_with_flags(out_fd, flags);
}

static size_t vproc_synth_size(vproc_kind_t kind) {
    char tmp[64];
    switch (kind) {
    case VPROC_SELF_CMDLINE:         return g_guest_cmdline_len;
    case VPROC_SELF_AUXV:            return g_guest_auxv_len;
    case VPROC_SELF_MAPS:
    case VPROC_SELF_STATUS:
    case VPROC_SELF_MOUNTINFO:
    case VPROC_SELF_MOUNTS:
    case VPROC_SELF_MOUNTSTATS:
    case VPROC_SELF_ENVIRON:         return 0U;
    case VPROC_SELF_CGROUP:          return sizeof(k_proc_cg) - 1U;
    case VPROC_PROC_STAT:            return measure_proc_stat_size();
    case VPROC_PROC_UPTIME:          return format_proc_uptime(tmp, sizeof(tmp));
    case VPROC_PROC_LOADAVG:         return format_proc_loadavg(tmp, sizeof(tmp));
    case VPROC_PROC_NET_TCP:         return sizeof(k_tcp_hdr) - 1U;
    case VPROC_PROC_NET_DEV:         return sizeof(k_net_dev) - 1U;
    case VPROC_PROC_FILESYSTEMS:     return sizeof(k_filesystems) - 1U;
    case VPROC_PROC_DISKSTATS:       return 0U;
    case VPROC_PROC_PID_MAX:         return sizeof(k_pid_max) - 1U;
    case VPROC_SYS_CPU_ONLINE:
    case VPROC_SYS_CPU_PRESENT:
    case VPROC_SYS_CPU_POSSIBLE:     return format_sys_cpu_range(tmp, sizeof(tmp));
    case VPROC_CGROUP_DIR:
    case VPROC_CGROUP_MEM_DIR:
    case VPROC_CGROUP_CPU_DIR:
    case VPROC_CGROUP_PIDS_DIR:
    case VPROC_DEV_DIR:
    case VPROC_DEV_PTS_DIR:
    case VPROC_DEV_FULL:
    case VPROC_SYS_DIR:
    case VPROC_SYS_BUS_DIR:
    case VPROC_SYS_BUS_PCI_DIR:
    case VPROC_SYS_BUS_PCI_DEVICES_DIR:
    case VPROC_SYS_CLASS_DIR:
    case VPROC_SYS_CLASS_THERMAL_DIR:
    case VPROC_SYS_CLASS_HWMON_DIR:
    case VPROC_SYS_CLASS_POWER_SUPPLY_DIR:
    case VPROC_SYS_DEVICES_DIR:
    case VPROC_SYS_DEVICES_SYSTEM_DIR:
    case VPROC_SYS_DEVICES_VIRTUAL_DIR:
    case VPROC_SYS_DEVICES_VIRTUAL_THERMAL_DIR:
    case VPROC_SYS_CLASS_NET_DIR:
    case VPROC_SYS_BLOCK_DIR:
    case VPROC_PROC_BUS_PCI_DEVICES: return 0U;
    case VPROC_SYS_NET_STAT_ZERO:    return 2U;
    case VPROC_SYS_NET_ADDR:         return 18U;
    case VPROC_SYS_BLOCK_STAT:       return 22U;
    case VPROC_CGROUP_CONTROLLERS:   return sizeof(k_cg_ctrl) - 1U;
    case VPROC_CGROUP_MEM_MAX:       return format_cg_mem_max(tmp, sizeof(tmp));
    case VPROC_CGROUP_MEM_V1_LIMIT:  return format_cg_mem_v1_limit(tmp, sizeof(tmp));
    case VPROC_CGROUP_MEM_CUR:       return format_cg_mem_cur(tmp, sizeof(tmp));
    case VPROC_CGROUP_CPU_MAX:       return format_cg_cpu_max(tmp, sizeof(tmp));
    case VPROC_CGROUP_CPU_V1_QUOTA:  return format_cg_cpu_v1_quota(tmp, sizeof(tmp));
    case VPROC_CGROUP_CPU_V1_PERIOD: return sizeof(k_cg_period) - 1U;
    case VPROC_CGROUP_PIDS_MAX:
    case VPROC_CGROUP_PIDS_V1_MAX:   return format_cg_pids_max(tmp, sizeof(tmp));
    case VPROC_GPU_EGL_JSON:         return sizeof(k_gpu_egl_json) - 1U;
    case VPROC_GPU_VK_JSON:          return sizeof(k_gpu_vk_json) - 1U;
    default:                         return 0U;
    }
}

static int vproc_always_synth_stat(vproc_kind_t kind) {
    if (kind == VPROC_SELF_CMDLINE ||
        kind == VPROC_SELF_AUXV ||
        kind == VPROC_SELF_MAPS ||
        kind == VPROC_SELF_STATUS ||
        kind == VPROC_SELF_MOUNTINFO ||
        kind == VPROC_SELF_MOUNTS ||
        kind == VPROC_SELF_MOUNTSTATS ||
        kind == VPROC_SELF_ENVIRON ||
        kind == VPROC_SELF_UID_MAP ||
        kind == VPROC_SELF_GID_MAP ||
        kind == VPROC_SELF_SETGROUPS ||
        kind == VPROC_SELF_NS_DIR ||
        kind == VPROC_GPU_EGL_JSON ||
        kind == VPROC_GPU_VK_JSON ||
        vproc_is_gpu_dir(kind) ||
        vproc_is_cgroup_dir(kind) ||
        vproc_is_cgroup_file(kind)) {
        return 1;
    }
    if (kind == VPROC_SELF_CGROUP && vproc_should_synth_cgroup()) {
        return 1;
    }
    if (kind == VPROC_PROC_MEMINFO || kind == VPROC_PROC_CPUINFO) {
        return 1;
    }
    if (g_state.lmkd_fake_cpus > 0U &&
        (kind == VPROC_SYS_CPU_ONLINE || kind == VPROC_SYS_CPU_PRESENT ||
         kind == VPROC_SYS_CPU_POSSIBLE || kind == VPROC_PROC_STAT)) {
        return 1;
    }
    return 0;
}

static void vproc_fill_stat(void *statbuf, uint64_t ino, int is_dir, size_t size) {
    vproc_stat_t *st = (vproc_stat_t *)statbuf;
    u_memset(st, 0, sizeof(*st));

    uint32_t uid = 0, gid = 0;
    vproc_get_uid_gid(&uid, &gid);
    int64_t now = vproc_now_sec();

    st->st_dev     = 0x0010U;
    st->st_ino     = ino;
    st->st_mode    = is_dir ? (U_S_IFDIR | 0555U) : (U_S_IFREG | 0444U);
    st->st_nlink   = is_dir ? 2U : 1U;
    st->st_uid     = uid;
    st->st_gid     = gid;
    st->st_size    = (int64_t)size;
    st->st_blksize = 4096;
    st->st_blocks  = (int64_t)((size + 511U) / 512U);
#if defined(__arm__)
    st->__st_ino   = (uint32_t)ino;
    st->st_atime   = (uint32_t)now;
    st->st_mtime   = (uint32_t)now;
    st->st_ctime   = (uint32_t)now;
#else
    st->st_atime   = now;
    st->st_mtime   = now;
    st->st_ctime   = now;
#endif
}

static void vproc_fill_statx(void *statxbuf, unsigned int mask, uint64_t ino,
                             int is_dir, size_t size) {
    u_statx_t *sx = (u_statx_t *)statxbuf;
    u_memset(sx, 0, sizeof(*sx));

    uint32_t uid = 0, gid = 0;
    vproc_get_uid_gid(&uid, &gid);
    int64_t now = vproc_now_sec();

    sx->stx_mask            = (mask & U_STATX_BASIC_STATS) ? (mask & U_STATX_BASIC_STATS)
                                                           : U_STATX_BASIC_STATS;
    sx->stx_blksize         = 4096U;
    sx->stx_nlink           = is_dir ? 2U : 1U;
    sx->stx_uid             = uid;
    sx->stx_gid             = gid;
    sx->stx_mode            = (uint16_t)(is_dir ? (U_S_IFDIR | 0555U) : (U_S_IFREG | 0444U));
    sx->stx_ino             = ino;
    sx->stx_size            = (uint64_t)size;
    sx->stx_blocks          = (uint64_t)((size + 511U) / 512U);
    sx->stx_atime.tv_sec    = now;
    sx->stx_mtime.tv_sec    = now;
    sx->stx_ctime.tv_sec    = now;
    sx->stx_dev_minor       = 0x10U;
}

static void vproc_fill_dev_full_stat(void *statbuf) {
    vproc_stat_t *st = (vproc_stat_t *)statbuf;
    u_memset(st, 0, sizeof(*st));

    int64_t now = vproc_now_sec();
    uint64_t ino = 0x70000000ULL + (uint64_t)VPROC_DEV_FULL;

    st->st_dev     = 0x0005U;
    st->st_ino     = ino;
    st->st_mode    = U_S_IFCHR | 0666U;
    st->st_nlink   = 1U;
    st->st_uid     = 0U;
    st->st_gid     = 0U;
    st->st_rdev    = (1ULL << 8) | 7ULL;
    st->st_size    = 0;
    st->st_blksize = 4096;
    st->st_blocks  = 0;
#if defined(__arm__)
    st->__st_ino   = (uint32_t)ino;
    st->st_atime   = (uint32_t)now;
    st->st_mtime   = (uint32_t)now;
    st->st_ctime   = (uint32_t)now;
#else
    st->st_atime   = now;
    st->st_mtime   = now;
    st->st_ctime   = now;
#endif
}

static void vproc_fill_dev_full_statx(void *statxbuf, unsigned int mask) {
    u_statx_t *sx = (u_statx_t *)statxbuf;
    u_memset(sx, 0, sizeof(*sx));

    int64_t now = vproc_now_sec();
    uint64_t ino = 0x70000000ULL + (uint64_t)VPROC_DEV_FULL;

    sx->stx_mask            = (mask & U_STATX_BASIC_STATS) ? (mask & U_STATX_BASIC_STATS)
                                                           : U_STATX_BASIC_STATS;
    sx->stx_blksize         = 4096U;
    sx->stx_nlink           = 1U;
    sx->stx_uid             = 0U;
    sx->stx_gid             = 0U;
    sx->stx_mode            = (uint16_t)(U_S_IFCHR | 0666U);
    sx->stx_ino             = ino;
    sx->stx_size            = 0ULL;
    sx->stx_blocks          = 0ULL;
    sx->stx_atime.tv_sec    = now;
    sx->stx_mtime.tv_sec    = now;
    sx->stx_ctime.tv_sec    = now;
    sx->stx_rdev_major      = 1U;
    sx->stx_rdev_minor      = 7U;
    sx->stx_dev_minor       = 0x05U;
}

static __attribute__((noinline))
long vproc_register_tracked_fd(long fd, vproc_kind_t kind, int is_opath,
                               int is_writable, int seekable) {
    vproc_stat_t st;
    if (raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)&st, 0, 0, 0, 0) < 0) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return -U_EIO;
    }
    if (seekable < 0) {
        seekable = (!is_opath && (st.st_mode & U_S_IFMT) == U_S_IFREG) ? 1 : 0;
    }
    int slot = -1;
    for (int attempt = 0; attempt < 2; attempt++) {
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
        slot = -1;
        for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
            if (g_vproc_cg_dirs[i].in_use && g_vproc_cg_dirs[i].fd == (int)fd) {
                slot = i;
                break;
            }
            if (slot < 0 && !g_vproc_cg_dirs[i].in_use) {
                slot = i;
            }
        }
        if (slot >= 0) {
            if (!g_vproc_cg_dirs[slot].in_use) {
                g_vproc_cg_count++;
            }
            g_vproc_cg_dirs[slot].in_use      = 1;
            g_vproc_cg_dirs[slot].fd          = (int)fd;
            g_vproc_cg_dirs[slot].is_opath    = is_opath;
            g_vproc_cg_dirs[slot].is_writable = is_writable;
            g_vproc_cg_dirs[slot].seekable    = seekable;
            g_vproc_cg_dirs[slot].kind        = kind;
            g_vproc_cg_dirs[slot].st_dev      = st.st_dev;
            g_vproc_cg_dirs[slot].st_ino      = st.st_ino;
            g_vproc_cg_dirs[slot].pos         = 0;
        }
        u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
        if (slot >= 0 || attempt > 0) {
            break;
        }
        vproc_reap_stale_cg_dirs();
    }
    if (slot < 0) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return -U_EMFILE;
    }
    return fd;
}

static __attribute__((noinline))
long vproc_track_stat_fd(long fd, int flags) {
    /* Place synthesized /proc/stat memfd into the already-trapped lseek band
     * [ULEXEC_CG_FD_BASE..ULEXEC_CG_FD_END] so readers that keep one FD open
     * and call lseek(fd, 0, SEEK_SET) + read() (e.g. GNU procps-ng top) get a
     * fresh snapshot on every rewind with zero extra BPF instructions.
     * Fail-safe: if the band or slot table is full, keep the valid memfd. */
    if (fd < 0 || (flags & U_O_PATH)) {
        return fd;
    }
    if (g_state.virt_nofile_active && (uint64_t)fd >= g_state.virt_nofile_cur) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return -U_EMFILE;
    }
    int cloexec = (flags & U_O_CLOEXEC) ? 1 : 0;
    long rfd = vproc_relocate_cg_fd(fd, cloexec);
    if (!ulexec_is_cg_fd((int)rfd)) {
        vproc_reap_stale_cg_dirs();
        rfd = vproc_relocate_cg_fd(rfd, cloexec);
    }
    if (!ulexec_is_cg_fd((int)rfd)) {
        return rfd;
    }
    vproc_stat_t st;
    if (raw_syscall(U_NR_fstat, rfd, (long)(uintptr_t)&st, 0, 0, 0, 0) < 0) {
        return rfd;
    }
    for (int attempt = 0; attempt < 2; attempt++) {
        int slot = -1;
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
        for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
            if (g_vproc_cg_dirs[i].in_use && g_vproc_cg_dirs[i].fd == (int)rfd) {
                slot = i;
                break;
            }
            if (slot < 0 && !g_vproc_cg_dirs[i].in_use) {
                slot = i;
            }
        }
        if (slot >= 0) {
            if (!g_vproc_cg_dirs[slot].in_use) {
                g_vproc_cg_count++;
            }
            g_vproc_cg_dirs[slot].in_use      = 1;
            g_vproc_cg_dirs[slot].fd          = (int)rfd;
            g_vproc_cg_dirs[slot].is_opath    = 0;
            g_vproc_cg_dirs[slot].is_writable = 0;
            g_vproc_cg_dirs[slot].seekable    = 1;
            g_vproc_cg_dirs[slot].kind        = VPROC_PROC_STAT;
            g_vproc_cg_dirs[slot].st_dev      = st.st_dev;
            g_vproc_cg_dirs[slot].st_ino      = st.st_ino;
            g_vproc_cg_dirs[slot].pos         = 0;
        }
        u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
        if (slot >= 0 || attempt > 0) {
            break;
        }
        vproc_reap_stale_cg_dirs();
    }
    return rfd;
}

static __attribute__((noinline))
long vproc_alloc_virtual_dirfd(vproc_kind_t kind, int flags) {
    /* Create a benign isolated virtual dirfd (never host /sys/fs/cgroup or rootfs!)
     * and track fd -> kind so openat(dfd, ...), fstat(dfd), getdents64(dfd), lseek(dfd)
     * all operate strictly on virtual container state. */
    int is_opath = (flags & U_O_PATH) ? 1 : 0;
    int cloexec = (flags & U_O_CLOEXEC) ? 1 : 0;
    long fd = -U_ENOSYS;
    if (u_atomic_load32_acq(&s_vproc_memfd_reopen_blocked) != 0U) {
        fd = vproc_create_reopened_tmp(NULL, 0U, -1L, flags);
    } else {
        long reopen_flags = is_opath
            ? ((long)U_O_PATH | (cloexec ? (long)U_O_CLOEXEC : 0L))
            : ((long)U_O_RDONLY | (cloexec ? (long)U_O_CLOEXEC : 0L) |
               (long)(flags & U_O_NONBLOCK));
        long mfd = create_empty_memfd(is_opath ? "tdcg_opath" : "tdcg_dir", U_O_CLOEXEC);
        if (mfd >= 0) {
            char pfd[48];
            u_memcpy(pfd, "/proc/self/fd/", 14U);
            u_fmt_int((int)mfd, pfd + 14, sizeof(pfd) - 14U);
            long rfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)pfd,
                                   reopen_flags, 0, 0, 0);
            raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
            if (rfd >= 0) {
                fd = rfd;
            } else if (rfd == -U_EACCES || rfd == -U_EPERM) {
                u_atomic_store32_rel(&s_vproc_memfd_reopen_blocked, 1U);
                fd = vproc_create_reopened_tmp(NULL, 0U, -1L, flags);
            }
        }
    }
    if (fd < 0) {
        long fb_flags = (long)U_O_RDONLY | (is_opath ? (long)U_O_PATH : 0L) |
                        (cloexec ? (long)U_O_CLOEXEC : 0L) |
                        (is_opath ? 0L : (long)(flags & U_O_NONBLOCK));
        fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)"/dev/null",
                         fb_flags, 0, 0, 0);
    }
    if (fd < 0) {
        return fd;
    }
    if (g_state.virt_nofile_active && (uint64_t)fd >= g_state.virt_nofile_cur) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return -U_EMFILE;
    }
    fd = vproc_relocate_cg_fd(fd, cloexec);
    if (!ulexec_is_cg_fd((int)fd)) {
        vproc_reap_stale_cg_dirs();
        fd = vproc_relocate_cg_fd(fd, cloexec);
    }
    return vproc_register_tracked_fd(fd, kind, is_opath, 0, -1);
}

/* Outlined /proc/self/limits virtualizer using a scratch slot so vproc_try_open()
 * stays tiny-stack safe for small-stack threads (e.g. LSan StopTheWorld tracer). */
static __attribute__((noinline)) long vproc_open_self_limits(int flags) {
    if (flags & U_O_DIRECTORY) {
        return -U_ENOTDIR;
    }
    if (!(flags & U_O_PATH)) {
        if ((flags & U_O_ACCMODE) != U_O_RDONLY || (flags & U_O_TRUNC)) {
            return -U_EACCES;
        }
        if ((flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
            return -U_EEXIST;
        }
    }
    long hfd = try_host_open("/proc/self/limits", U_O_RDONLY | U_O_CLOEXEC);
    if (hfd < 0) {
        return hfd;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
        return -U_ENOMEM;
    }
    char *inbuf  = sc->path_a;
    char *outbuf = sc->path_b;
    size_t in_len = 0U;
    while (in_len + 1U < sizeof(sc->path_a)) {
        long nr = raw_syscall(U_NR_read, hfd,
                              (long)(uintptr_t)(inbuf + in_len),
                              (long)(sizeof(sc->path_a) - 1U - in_len), 0, 0, 0);
        if (nr <= 0) {
            break;
        }
        in_len += (size_t)nr;
    }
    raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
    inbuf[in_len] = '\0';

    size_t opos = 0U;
    size_t i = 0U;
    while (i < in_len) {
        size_t ls = i;
        while (i < in_len && inbuf[i] != '\n') {
            i++;
        }
        size_t le = (i < in_len) ? (i + 1U) : i;
        i = le;
        size_t llen = le - ls;
        if (llen >= 14U && u_memcmp(inbuf + ls, "Max open files", 14U) == 0) {
            char s_cur[24];
            char s_max[24];
            if (g_state.virt_nofile_cur == U_RLIM64_INFINITY) {
                u_strcpy_safe(s_cur, sizeof(s_cur), "unlimited");
            } else {
                u_fmt_u64(g_state.virt_nofile_cur, s_cur, sizeof(s_cur));
            }
            if (g_state.virt_nofile_max == U_RLIM64_INFINITY) {
                u_strcpy_safe(s_max, sizeof(s_max), "unlimited");
            } else {
                u_fmt_u64(g_state.virt_nofile_max, s_max, sizeof(s_max));
            }
            buf_append_str(outbuf, sizeof(sc->path_b), &opos, "Max open files            ");
            buf_append_str(outbuf, sizeof(sc->path_b), &opos, s_cur);
            size_t cl = u_strlen(s_cur);
            for (size_t sp = cl; sp < 21U; sp++) {
                buf_append_bytes(outbuf, sizeof(sc->path_b), &opos, " ", 1U);
            }
            buf_append_str(outbuf, sizeof(sc->path_b), &opos, s_max);
            size_t ml = u_strlen(s_max);
            for (size_t sp = ml; sp < 21U; sp++) {
                buf_append_bytes(outbuf, sizeof(sc->path_b), &opos, " ", 1U);
            }
            buf_append_str(outbuf, sizeof(sc->path_b), &opos, "files     \n");
        } else {
            buf_append_bytes(outbuf, sizeof(sc->path_b), &opos, inbuf + ls, llen);
        }
    }
    long out_fd = create_memfd_with_content("limits", outbuf, opos, flags);
    ulexec_release_scratch(sc);
    return out_fd;
}

/* =========================================================================
 * Wave 2 #8: Virtual /proc/self/{uid_map,gid_map,setgroups,ns} & /proc/sys
 * ========================================================================= */

static int vproc_match_self_ns_link(
    const char  *vpath,
    int         *out_idx,
    const char **out_prefix,
    uint32_t    *out_flag
) {
    if (!vpath || vpath[0] != '/' || vpath[1] != 'p') {
        return 0;
    }
    if (g_state.virt_pid_ns_pending) {
        sigsys_check_pid_ns_adopt();
    }
    const char *rest = NULL;
    if (!is_proc_self_target(vpath, &rest)) {
        return 0;
    }
    if (u_strncmp(rest, "ns/", 3U) != 0) {
        return 0;
    }
    return vproc_parse_ns_name(rest + 3U, out_idx, out_prefix, out_flag);
}

static size_t vproc_format_ns_link_str(int idx, const char *prefix, char *buf, size_t cap) {
    size_t pos = 0U;
    buf_append_str(buf, cap, &pos, prefix);
    buf_append_str(buf, cap, &pos, ":[");
    buf_append_u64(buf, cap, &pos, vproc_ns_virt_ino(idx));
    buf_append_bytes(buf, cap, &pos, "]", 1U);
    return pos;
}

static size_t vproc_format_id_map(int is_gid, char *buf, size_t cap) {
    size_t pos = 0U;
    uint32_t id_in  = 0U;
    uint32_t id_out = 0U;
    uint32_t id_len = 0xffffffffU;
    if (g_state.virt_ns_mask & U_CLONE_NEWUSER) {
        int is_set = is_gid ? g_state.virt_gid_map_set : g_state.virt_uid_map_set;
        if (!is_set) {
            return 0U; /* Unmapped new user namespace reads as empty */
        }
        id_in  = is_gid ? g_state.virt_gid_map_in  : g_state.virt_uid_map_in;
        id_out = is_gid ? g_state.virt_gid_map_out : g_state.virt_uid_map_out;
        id_len = is_gid ? g_state.virt_gid_map_len : g_state.virt_uid_map_len;
    }
    uint32_t vals[3] = { id_in, id_out, id_len };
    for (int i = 0; i < 3; i++) {
        char num[16];
        u_fmt_uint(vals[i], num, sizeof(num));
        size_t nl = u_strlen(num);
        if (i > 0) {
            buf_append_bytes(buf, cap, &pos, " ", 1U);
        }
        for (size_t sp = nl; sp < 10U; sp++) {
            buf_append_bytes(buf, cap, &pos, " ", 1U);
        }
        buf_append_bytes(buf, cap, &pos, num, nl);
    }
    buf_append_bytes(buf, cap, &pos, "\n", 1U);
    return pos;
}

static void vproc_fill_ns_stat(void *statbuf, int idx, int nofollow, size_t link_len) {
    vproc_stat_t *st = (vproc_stat_t *)statbuf;
    u_memset(st, 0, sizeof(*st));
    uint32_t uid = 0, gid = 0;
    vproc_get_uid_gid(&uid, &gid);
    int64_t now = vproc_now_sec();
    uint64_t ino = nofollow ? (0x70001000ULL + (uint64_t)(unsigned int)idx)
                            : vproc_ns_virt_ino(idx);
    st->st_dev     = nofollow ? 0x0005U : 0x0004U;
    st->st_ino     = ino;
    st->st_mode    = nofollow ? (U_S_IFLNK | 0777U) : (U_S_IFREG | 0444U);
    st->st_nlink   = 1U;
    st->st_uid     = uid;
    st->st_gid     = gid;
    st->st_size    = nofollow ? (int64_t)link_len : 0;
    st->st_blksize = 4096;
#if defined(__arm__)
    st->__st_ino   = (uint32_t)ino;
    st->st_atime   = (uint32_t)now;
    st->st_mtime   = (uint32_t)now;
    st->st_ctime   = (uint32_t)now;
#else
    st->st_atime   = now;
    st->st_mtime   = now;
    st->st_ctime   = now;
#endif
}

static void vproc_fill_ns_statx(void *statxbuf, unsigned int mask, int idx,
                                int nofollow, size_t link_len) {
    u_statx_t *sx = (u_statx_t *)statxbuf;
    u_memset(sx, 0, sizeof(*sx));
    uint32_t uid = 0, gid = 0;
    vproc_get_uid_gid(&uid, &gid);
    int64_t now = vproc_now_sec();
    uint64_t ino = nofollow ? (0x70001000ULL + (uint64_t)(unsigned int)idx)
                            : vproc_ns_virt_ino(idx);
    sx->stx_mask         = (mask & U_STATX_BASIC_STATS) ? (mask & U_STATX_BASIC_STATS)
                                                        : U_STATX_BASIC_STATS;
    sx->stx_blksize      = 4096U;
    sx->stx_nlink        = 1U;
    sx->stx_uid          = uid;
    sx->stx_gid          = gid;
    sx->stx_mode         = (uint16_t)(nofollow ? (U_S_IFLNK | 0777U) : (U_S_IFREG | 0444U));
    sx->stx_ino          = ino;
    sx->stx_size         = nofollow ? (uint64_t)link_len : 0ULL;
    sx->stx_atime.tv_sec = now;
    sx->stx_mtime.tv_sec = now;
    sx->stx_ctime.tv_sec = now;
    sx->stx_dev_minor    = nofollow ? 0x05U : 0x04U;
}

static int vproc_build_host_ns_path(const char *vpath, char *out, size_t cap) {
    const char *rest = NULL;
    if (!is_proc_self_target(vpath, &rest) || u_strncmp(rest, "ns/", 3U) != 0) {
        return 0;
    }
    if (cap < 2U) {
        return 0;
    }
    size_t pos = 0U;
    buf_append_str(out, cap - 1U, &pos, "/proc/self/ns/");
    buf_append_str(out, cap - 1U, &pos, rest + 3U);
    out[pos] = '\0';
    return 1;
}

int vproc_try_readlink_ns(const char *vpath, long buf_ptr, long bufsz, long *out_ret) {
    if ((g_state.gpu_enabled & 12U) != 0U && vpath && vdrm_try_readlink(vpath, buf_ptr, bufsz, out_ret)) {
        return 1;
    }
    char alias_buf[256];
    if (vmnt_has_vproc_mounts() && vpath) {
        vpath = vmnt_vproc_alias(vpath, alias_buf, sizeof(alias_buf));
    }
    int idx = 0;
    const char *prefix = NULL;
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VPROC) ||
        !vproc_match_self_ns_link(vpath, &idx, &prefix, NULL)) {
        return 0;
    }
    if (buf_ptr == 0) {
        *out_ret = -U_EFAULT;
        return 1;
    }
    if (bufsz <= 0) {
        *out_ret = -U_EINVAL;
        return 1;
    }
    if (vproc_ns_gen_for_idx(idx) == 0U) {
        char host_p[48];
        if (vproc_build_host_ns_path(vpath, host_p, sizeof(host_p))) {
            long hr = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)host_p,
                                  buf_ptr, bufsz, 0, 0);
            if (hr >= 0) {
                *out_ret = hr;
                return 1;
            }
        }
    }
    char link_str[64];
    size_t llen = vproc_format_ns_link_str(idx, prefix, link_str, sizeof(link_str));
    size_t cp = (llen < (size_t)bufsz) ? llen : (size_t)bufsz;
    u_memcpy((void *)(uintptr_t)buf_ptr, link_str, cp);
    *out_ret = (long)cp;
    return 1;
}

long vproc_try_stat_ns(const char *vpath, int nofollow, void *statbuf) {
    if ((g_state.gpu_enabled & 12U) != 0U && vpath) {
        long vr = vdrm_try_stat(vpath, nofollow, statbuf);
        if (vr != -U_ENOENT) {
            return vr;
        }
    }
    char alias_buf[256];
    if (vmnt_has_vproc_mounts() && vpath) {
        vpath = vmnt_vproc_alias(vpath, alias_buf, sizeof(alias_buf));
    }
    int idx = 0;
    const char *prefix = NULL;
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VPROC) ||
        !vproc_match_self_ns_link(vpath, &idx, &prefix, NULL)) {
        return -U_ENOENT;
    }
    if (!statbuf) {
        return -U_EFAULT;
    }
    if (vproc_ns_gen_for_idx(idx) == 0U) {
        char host_p[48];
        if (vproc_build_host_ns_path(vpath, host_p, sizeof(host_p))) {
            long hr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)host_p,
                                  (long)(uintptr_t)statbuf,
                                  nofollow ? (long)U_AT_SYMLINK_NOFOLLOW : 0L, 0, 0);
            if (hr == 0) {
                return 0;
            }
        }
    }
    char link_str[64];
    size_t llen = vproc_format_ns_link_str(idx, prefix, link_str, sizeof(link_str));
    vproc_fill_ns_stat(statbuf, idx, nofollow, llen);
    return 0;
}

long vproc_try_statx_ns(const char *vpath, int nofollow, unsigned int mask, void *statxbuf) {
    if ((g_state.gpu_enabled & 12U) != 0U && vpath) {
        long vr = vdrm_try_statx(vpath, nofollow, mask, statxbuf);
        if (vr != -U_ENOENT) {
            return vr;
        }
    }
    char alias_buf[256];
    if (vmnt_has_vproc_mounts() && vpath) {
        vpath = vmnt_vproc_alias(vpath, alias_buf, sizeof(alias_buf));
    }
    int idx = 0;
    const char *prefix = NULL;
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VPROC) ||
        !vproc_match_self_ns_link(vpath, &idx, &prefix, NULL)) {
        return -U_ENOENT;
    }
    if (!statxbuf) {
        return -U_EFAULT;
    }
    if (vproc_ns_gen_for_idx(idx) == 0U) {
        char host_p[48];
        if (vproc_build_host_ns_path(vpath, host_p, sizeof(host_p))) {
            vproc_stat_t hst;
            long hr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)host_p,
                                  (long)(uintptr_t)&hst,
                                  nofollow ? (long)U_AT_SYMLINK_NOFOLLOW : 0L, 0, 0);
            if (hr == 0) {
                u_stat_to_statx(&hst, (u_statx_t *)statxbuf);
                return 0;
            }
        }
    }
    char link_str[64];
    size_t llen = vproc_format_ns_link_str(idx, prefix, link_str, sizeof(link_str));
    vproc_fill_ns_statx(statxbuf, mask, idx, nofollow, llen);
    return 0;
}

/* =========================================================================
 * Public API: open / stat / statx / access
 * ========================================================================= */

long vproc_try_open(const char *vpath, int flags) {
    if (vpath == NULL || !(g_state.cfg.flags & ULEXEC_FLAG_VPROC)) {
        return -U_ENOENT;
    }
    char alias_buf[256];
    if (vmnt_has_vproc_mounts()) {
        vpath = vmnt_vproc_alias(vpath, alias_buf, sizeof(alias_buf));
    }

    if (vpath[0] != '/') {
        return -U_ENOENT;
    }

    if ((g_state.gpu_enabled & 12U) != 0U) {
        long vr = vdrm_try_open(vpath, flags);
        if (vr != -U_ENOENT) {
            return vr;
        }
    }

    vproc_kind_t kind = vproc_classify(vpath);
    if (kind == VPROC_NONE) {
        if (vpath[1] == 'p') {
            int ns_idx = 0;
            const char *ns_pfx = NULL;
            if (vproc_match_self_ns_link(vpath, &ns_idx, &ns_pfx, NULL)) {
                if (flags & U_O_DIRECTORY) {
                    return -U_ENOTDIR;
                }
                if (vproc_ns_gen_for_idx(ns_idx) == 0U) {
                    char host_p[48];
                    if (vproc_build_host_ns_path(vpath, host_p, sizeof(host_p))) {
                        long hfd = try_host_open(host_p, flags);
                        if (hfd >= 0) {
                            return hfd;
                        }
                    }
                }
                int cloexec  = (flags & U_O_CLOEXEC) ? 1 : 0;
                int is_opath = (flags & U_O_PATH) ? 1 : 0;
                long fd = create_empty_memfd(ns_pfx, flags);
                if (fd < 0) {
                    return fd;
                }
                if (g_state.virt_nofile_active && (uint64_t)fd >= g_state.virt_nofile_cur) {
                    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
                    return -U_EMFILE;
                }
                fd = vproc_relocate_cg_fd(fd, cloexec);
                if (!ulexec_is_cg_fd((int)fd)) {
                    vproc_reap_stale_cg_dirs();
                    fd = vproc_relocate_cg_fd(fd, cloexec);
                }
                long rfd = vproc_register_tracked_fd(fd, VPROC_SELF_NS_FD, is_opath, 0, 0);
                if (rfd >= 0) {
                    uint64_t saved_mask;
                    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
                    for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
                        if (g_vproc_cg_dirs[i].in_use && g_vproc_cg_dirs[i].fd == (int)rfd) {
                            g_vproc_cg_dirs[i].ns_idx = (uint8_t)ns_idx;
                            g_vproc_cg_dirs[i].ns_ino = vproc_ns_virt_ino(ns_idx);
                            break;
                        }
                    }
                    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
                }
                return rfd;
            }
            /* Virtualize /proc/<other_pid>/{maps,cmdline} (and task/<tid>/{maps,cmdline},
             * including /proc/1/{maps,cmdline} -> init_pid) BEFORE raw vproc_map_proc1(). */
            int32_t host_pid = 0;
            int32_t tid = 0;
            int is_self_pid = 0;
            char host_proc[64];
            vproc_other_kind_t okind = vproc_parse_proc_pid_leaf(
                vpath, &host_pid, &tid, &is_self_pid, host_proc, sizeof(host_proc)
            );
            if ((okind == VPROC_OTHER_MAPS || okind == VPROC_OTHER_CMDLINE ||
                 okind == VPROC_OTHER_ENVIRON || okind == VPROC_OTHER_MOUNTSTATS) &&
                !(is_self_pid && tid == 0)) {
                return vproc_try_open_other_proc(okind, host_pid, is_self_pid, host_proc, flags);
            }

            /* Redirect non-self /proc/1 and /proc/1/... to virtual container init PID. */
            char host_p1[256];
            int p1 = vproc_map_proc1(vpath, host_p1, sizeof(host_p1));
            if (p1 < 0) {
                return (long)p1;
            }
            if (p1 == 1) {
                int is_write = (!(flags & U_O_PATH) &&
                                (((flags & U_O_ACCMODE) != U_O_RDONLY) ||
                                 (flags & (U_O_CREAT | U_O_TRUNC | U_O_APPEND)))) ? 1 : 0;
                if (is_write && vfs_overlay_active() && vfs_is_ro_vpath(vpath)) {
                    return -U_EROFS;
                }
                if (u_strcmp(vpath, "/proc/1/cgroup") == 0 && vproc_should_synth_cgroup()) {
                    if (flags & U_O_DIRECTORY) {
                        return -U_ENOTDIR;
                    }
                    if (!(flags & U_O_PATH)) {
                        if ((flags & U_O_ACCMODE) != U_O_RDONLY || (flags & U_O_TRUNC)) {
                            return -U_EACCES;
                        }
                        if ((flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
                            return -U_EEXIST;
                        }
                    }
                    return create_memfd_with_content("cgroup", k_proc_cg,
                                                     sizeof(k_proc_cg) - 1U, flags);
                }
                long hfd = try_host_open(host_p1, flags);
                if (hfd >= 0) {
                    return hfd;
                }
                if (u_strcmp(vpath, "/proc/1/cgroup") == 0) {
                    if (flags & U_O_DIRECTORY) {
                        return -U_ENOTDIR;
                    }
                    if (!(flags & U_O_PATH)) {
                        if ((flags & U_O_ACCMODE) != U_O_RDONLY || (flags & U_O_TRUNC)) {
                            return -U_EACCES;
                        }
                        if ((flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
                            return -U_EEXIST;
                        }
                    }
                    return create_memfd_with_content("cgroup", k_proc_cg,
                                                     sizeof(k_proc_cg) - 1U, flags);
                }
                return hfd;
            }
        }
        return -U_ENOENT;
    }

    if (vproc_is_cgroup_dir(kind) || vproc_is_gpu_dir(kind)) {
        if (!(flags & U_O_PATH)) {
            if ((flags & U_O_ACCMODE) != U_O_RDONLY || (flags & U_O_TRUNC)) {
                return -U_EACCES;
            }
            if ((flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
                return -U_EEXIST;
            }
            if (flags & U_O_CREAT) {
                return -U_EISDIR;
            }
        }
        return vproc_alloc_virtual_dirfd(kind, flags);
    }

    if (vproc_is_host_virtual_dir(kind)) {
        /* VERIFY-ON-DEVICE(android-12/4.14): opendir("/dev") succeeds natively with
         * 359 entries on Android 12 (4.14.113) but returns -EACCES on Android 14
         * (5.10.209). Try-host-first preserves 100% native behavior on 4.14 & desktop
         * Linux while falling back cleanly to synthesized virtual dirFDs on -EACCES. */
        /* VERIFY-ON-DEVICE(android-12/4.14 & desktop-linux): Try-Host-First PCI dir
         * fallback preserves native /sys/bus/pci/devices when host allows it, while
         * Android 14 SELinux (-EACCES) or non-CONFIG_PCI kernels (-ENOENT) serve an
         * empty virtual directory so libpci.so.3 (Chromium GPU) succeeds cleanly
         * without touching /proc/bus/pci/devices. */
        long hfd = try_host_open(vpath, flags);
        if (hfd >= 0 || !vproc_host_vdir_should_fallback(kind, hfd)) {
            return hfd;
        }
        if (!(flags & U_O_PATH)) {
            if ((flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
                return -U_EEXIST;
            }
            if ((flags & U_O_ACCMODE) != U_O_RDONLY ||
                (flags & (U_O_TRUNC | U_O_CREAT))) {
                return -U_EISDIR;
            }
        }
        return vproc_alloc_virtual_dirfd(kind, flags);
    }

    if (kind == VPROC_SELF_FD_DIR) {
        long fd = try_host_open("/proc/self/fd", flags);
        if (fd < 0) {
            return fd;
        }
        if (g_state.virt_nofile_active && (uint64_t)fd >= g_state.virt_nofile_cur) {
            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            return -U_EMFILE;
        }
        int is_opath = (flags & U_O_PATH) ? 1 : 0;
        if (is_opath) {
            return fd;
        }
        int cloexec = (flags & U_O_CLOEXEC) ? 1 : 0;
        fd = vproc_relocate_cg_fd(fd, cloexec);
        if (!ulexec_is_cg_fd((int)fd)) {
            vproc_reap_stale_cg_dirs();
            fd = vproc_relocate_cg_fd(fd, cloexec);
        }
        return vproc_register_tracked_fd(fd, VPROC_SELF_FD_DIR, 0, 0, 0);
    }

    if (kind == VPROC_SELF_NS_DIR) {
        if (!(flags & U_O_PATH)) {
            if ((flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
                return -U_EEXIST;
            }
            if ((flags & U_O_ACCMODE) != U_O_RDONLY ||
                (flags & (U_O_TRUNC | U_O_CREAT))) {
                return -U_EISDIR;
            }
        }
        return vproc_alloc_virtual_dirfd(VPROC_SELF_NS_DIR, flags);
    }

    if (kind == VPROC_OOM_SCORE_ADJ || kind == VPROC_OOM_ADJ) {
        if (flags & U_O_DIRECTORY) {
            return -U_ENOTDIR;
        }
        uint32_t oom_pid = 0U, oom_tid = 0U;
        int oom_leg = (kind == VPROC_OOM_ADJ) ? 1 : 0;
        (void)vproc_match_oom_path(vpath, &oom_pid, &oom_tid, &oom_leg);
        char hpath[96];
        vproc_build_oom_host_path(oom_pid, oom_tid, oom_leg, hpath, sizeof(hpath));
        int is_opath = (flags & U_O_PATH) ? 1 : 0;
        int accmode  = flags & U_O_ACCMODE;
        int is_writable = (!is_opath && (accmode == U_O_WRONLY || accmode == U_O_RDWR)) ? 1 : 0;
        if (!is_writable) {
            return raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)hpath,
                               (long)flags, 0, 0, 0);
        }
        char cur_buf[32];
        size_t cur_len = 0U;
        long rfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)hpath,
                               U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
        if (rfd < 0) {
            if (rfd == -U_ENOENT || rfd == -U_ESRCH) {
                return rfd;
            }
        } else {
            if (accmode == U_O_RDWR && !(flags & U_O_TRUNC)) {
                long nr = raw_syscall(U_NR_read, rfd, (long)(uintptr_t)cur_buf,
                                      (long)(sizeof(cur_buf) - 1U), 0, 0, 0);
                if (nr > 0) {
                    cur_len = (size_t)nr;
                }
            }
            raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
        }
        int cloexec = (flags & U_O_CLOEXEC) ? 1 : 0;
        long fd = create_empty_memfd(oom_leg ? "oom_adj" : "oom_score_adj",
                                     cloexec ? U_O_CLOEXEC : 0);
        if (fd < 0) {
            return fd;
        }
        if (cur_len > 0U) {
            (void)write_all_fd(fd, cur_buf, cur_len);
            (void)vproc_fd_lseek_raw((int)fd, 0, U_SEEK_SET);
        }
        if (g_state.virt_nofile_active && (uint64_t)fd >= g_state.virt_nofile_cur) {
            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            return -U_EMFILE;
        }
        fd = vproc_relocate_cg_fd(fd, cloexec);
        if (!ulexec_is_cg_fd((int)fd)) {
            vproc_reap_stale_cg_dirs();
            fd = vproc_relocate_cg_fd(fd, cloexec);
        }
        long reg = vproc_register_tracked_fd(fd, kind, 0, 1, 0);
        if (reg >= 0) {
            uint64_t saved_mask;
            u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
            for (int si = 0; si < VPROC_CG_DIR_SLOTS; si++) {
                if (g_vproc_cg_dirs[si].in_use && g_vproc_cg_dirs[si].fd == (int)reg) {
                    g_vproc_cg_dirs[si].oom_pid = oom_pid;
                    g_vproc_cg_dirs[si].oom_tid = oom_tid;
                    break;
                }
            }
            u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
        }
        return reg;
    }

    if (kind == VPROC_SELF_UID_MAP ||
        kind == VPROC_SELF_GID_MAP ||
        kind == VPROC_SELF_SETGROUPS) {
        if (flags & U_O_DIRECTORY) {
            return -U_ENOTDIR;
        }
        int is_opath = (flags & U_O_PATH) ? 1 : 0;
        int accmode  = flags & U_O_ACCMODE;
        int is_writable = (!is_opath && (accmode == U_O_WRONLY || accmode == U_O_RDWR)) ? 1 : 0;
        char cbuf[64];
        size_t clen = 0U;
        const char *mname = "uid_map";
        if (kind == VPROC_SELF_UID_MAP) {
            clen = vproc_format_id_map(0, cbuf, sizeof(cbuf));
            mname = "uid_map";
        } else if (kind == VPROC_SELF_GID_MAP) {
            clen = vproc_format_id_map(1, cbuf, sizeof(cbuf));
            mname = "gid_map";
        } else {
            const char *sg = g_state.virt_setgroups_deny ? "deny\n" : "allow\n";
            clen = u_strlen(sg);
            u_memcpy(cbuf, sg, clen);
            mname = "setgroups";
        }
        if (!is_writable) {
            return create_memfd_with_content(mname, cbuf, clen, flags);
        }
        int cloexec = (flags & U_O_CLOEXEC) ? 1 : 0;
        long fd = create_memfd_with_content(mname, cbuf, clen,
                                            (flags & ~(U_O_ACCMODE | U_O_TRUNC | U_O_CREAT | U_O_EXCL)) | U_O_RDWR);
        if (fd < 0) {
            return fd;
        }
        if (g_state.virt_nofile_active && (uint64_t)fd >= g_state.virt_nofile_cur) {
            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            return -U_EMFILE;
        }
        fd = vproc_relocate_cg_fd(fd, cloexec);
        if (!ulexec_is_cg_fd((int)fd)) {
            vproc_reap_stale_cg_dirs();
            fd = vproc_relocate_cg_fd(fd, cloexec);
        }
        return vproc_register_tracked_fd(fd, kind, 0, 1, 0);
    }

    if (vproc_is_proc_sys_fallback_kind(kind)) {
        long hfd = try_host_open(vpath, flags);
        if (hfd >= 0 || (hfd != -U_EACCES && hfd != -U_EPERM && hfd != -U_ENOENT)) {
            return hfd;
        }
        if (flags & U_O_DIRECTORY) {
            return -U_ENOTDIR;
        }
        if (!(flags & U_O_PATH)) {
            if ((flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
                return -U_EEXIST;
            }
            if ((flags & U_O_ACCMODE) != U_O_RDONLY ||
                (flags & (U_O_TRUNC | U_O_CREAT))) {
                return -U_EACCES;
            }
        }
        const char *val = vproc_proc_sys_fallback_val(kind);
        return create_memfd_with_content("sysctl", val, u_strlen(val), flags);
    }

    if (kind == VPROC_SELF_LIMITS) {
        return vproc_open_self_limits(flags);
    }

    if (kind == VPROC_DEV_FULL) {
        long hfd = try_host_open("/dev/full", flags);
        if (hfd >= 0) {
            vproc_stat_t hst;
            long sr = (flags & U_O_PATH)
                      ? raw_syscall(U_NR_newfstatat, hfd, (long)(uintptr_t)"",
                                    (long)(uintptr_t)&hst, (long)U_AT_EMPTY_PATH, 0, 0)
                      : raw_syscall(U_NR_fstat, hfd, (long)(uintptr_t)&hst, 0, 0, 0, 0);
            if (sr == 0 && (hst.st_mode & U_S_IFMT) == U_S_IFCHR &&
                u_dev_major(hst.st_rdev) == 1U && u_dev_minor(hst.st_rdev) == 7U) {
                return hfd;
            }
            raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
        } else if (hfd != -U_EACCES && hfd != -U_EPERM && hfd != -U_ENOENT &&
                   hfd != -U_ENODEV) {
            return hfd;
        }
        if (flags & U_O_DIRECTORY) {
            return -U_ENOTDIR;
        }
        int is_opath = (flags & U_O_PATH) ? 1 : 0;
        if (!is_opath && (flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
            return -U_EEXIST;
        }
        int cloexec = (flags & U_O_CLOEXEC) ? 1 : 0;
        int accmode = flags & U_O_ACCMODE;
        int is_writable = (!is_opath && (accmode == U_O_WRONLY || accmode == U_O_RDWR)) ? 1 : 0;
        int back_flags = flags & ~(U_O_CREAT | U_O_EXCL | U_O_TRUNC);
        long fd = try_host_open("/dev/zero", back_flags);
        if (fd < 0) {
            return fd;
        }
        if (g_state.virt_nofile_active && (uint64_t)fd >= g_state.virt_nofile_cur) {
            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            return -U_EMFILE;
        }
        fd = vproc_relocate_cg_fd(fd, cloexec);
        if (!ulexec_is_cg_fd((int)fd)) {
            vproc_reap_stale_cg_dirs();
            fd = vproc_relocate_cg_fd(fd, cloexec);
        }
        return vproc_register_tracked_fd(fd, VPROC_DEV_FULL, is_opath, is_writable, 0);
    }

    if (kind == VPROC_PROC_BUS_PCI_DEVICES) {
        /* VERIFY-ON-DEVICE(android-12/4.14 & desktop-linux): Try-Host-First
         * /proc/bus/pci/devices preserves native passthrough when the host
         * kernel allows reading /proc/bus/pci/devices, while falling back to
         * an empty 0-byte 0444 regular virtual file when SELinux denies it
         * with -EACCES/-EPERM on Android 14. */
        long hfd = try_host_open("/proc/bus/pci/devices", flags);
        if (hfd >= 0 || (hfd != -U_EACCES && hfd != -U_EPERM)) {
            return hfd;
        }
        if (flags & U_O_DIRECTORY) {
            return -U_ENOTDIR;
        }
        if (!(flags & U_O_PATH)) {
            if ((flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
                return -U_EEXIST;
            }
            if ((flags & U_O_ACCMODE) != U_O_RDONLY ||
                (flags & (U_O_TRUNC | U_O_CREAT))) {
                return -U_EACCES;
            }
        }
        return create_memfd_with_content("devices", "", 0U, flags);
    }

    if (kind == VPROC_SYS_NET_STAT_ZERO ||
        kind == VPROC_SYS_NET_ADDR ||
        kind == VPROC_SYS_BLOCK_STAT) {
        long hfd = try_host_open(vpath, flags);
        if (hfd >= 0 || (hfd != -U_EACCES && hfd != -U_EPERM)) {
            return hfd;
        }
        if (flags & U_O_DIRECTORY) {
            return -U_ENOTDIR;
        }
        if (!(flags & U_O_PATH)) {
            if ((flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
                return -U_EEXIST;
            }
            if ((flags & U_O_ACCMODE) != U_O_RDONLY ||
                (flags & (U_O_TRUNC | U_O_CREAT))) {
                return -U_EACCES;
            }
        }
        if (kind == VPROC_SYS_NET_ADDR) {
            return create_memfd_with_content("address", "00:00:00:00:00:00\n", 18U, flags);
        }
        if (kind == VPROC_SYS_BLOCK_STAT) {
            return create_memfd_with_content("stat", "0 0 0 0 0 0 0 0 0 0 0\n", 22U, flags);
        }
        return create_memfd_with_content("bytes", "0\n", 2U, flags);
    }

    /* All other vproc entries are read-only regular virtual files. */
    if (flags & U_O_DIRECTORY) {
        return -U_ENOTDIR;
    }
    if (!(flags & U_O_PATH)) {
        if ((flags & U_O_ACCMODE) != U_O_RDONLY || (flags & U_O_TRUNC)) {
            return -U_EACCES;
        }
        if ((flags & (U_O_CREAT | U_O_EXCL)) == (U_O_CREAT | U_O_EXCL)) {
            return -U_EEXIST;
        }
    }

    if (kind == VPROC_SELF_CMDLINE) {
        return create_memfd_with_content("cmdline", g_guest_cmdline,
                                         g_guest_cmdline_len, flags);
    }

    if (kind == VPROC_SELF_AUXV) {
        return create_memfd_with_content("auxv", (const char *)g_guest_auxv,
                                         g_guest_auxv_len, flags);
    }

    if (kind == VPROC_SELF_MAPS) {
        return synth_proc_stream_ex("/proc/self/maps", flags,
                                    g_state.guest_exe_vpath,
                                    g_state.guest_exe_uphl_vpath, 1);
    }

    if (kind == VPROC_SELF_STATUS) {
        if (u_strncmp(vpath, "/proc/thread-self/", 18U) == 0) {
            return synth_proc_stream_core("/proc/thread-self/status", "/proc/self/status",
                                          "status", 0, flags, NULL, NULL, 1);
        }
        return synth_proc_stream_core("/proc/self/status", NULL, "status", 0, flags,
                                      NULL, NULL, 1);
    }

    if (kind == VPROC_SELF_MOUNTINFO) {
        return synth_proc_self_mountinfo(flags);
    }

    if (kind == VPROC_SELF_MOUNTS) {
        if ((flags & U_O_NOFOLLOW) && u_strcmp(vpath, "/proc/mounts") == 0) {
            return -U_ENOENT;
        }
        return synth_proc_self_mounts(flags);
    }

    if (kind == VPROC_SELF_MOUNTSTATS) {
        return synth_proc_self_mountstats(flags);
    }

    if (kind == VPROC_SELF_ENVIRON) {
        if (g_guest_environ_valid) {
            return create_memfd_with_content("environ", g_guest_environ_ptr,
                                             g_guest_environ_len, flags);
        }
        if (u_strncmp(vpath, "/proc/thread-self/", 18U) == 0) {
            return synth_proc_environ("/proc/thread-self/environ", "/proc/self/environ", flags);
        }
        return synth_proc_environ("/proc/self/environ", NULL, flags);
    }

    if (kind == VPROC_SELF_CGROUP) {
        if (vproc_should_synth_cgroup()) {
            return create_memfd_with_content("cgroup", k_proc_cg,
                                             sizeof(k_proc_cg) - 1U, flags);
        }
        long hfd = try_host_open("/proc/self/cgroup", flags);
        if (hfd >= 0) {
            return hfd;
        }
        return create_memfd_with_content("cgroup", k_proc_cg,
                                         sizeof(k_proc_cg) - 1U, flags);
    }

    if (kind == VPROC_PROC_MEMINFO) {
        return synth_proc_meminfo(flags);
    }

    if (kind == VPROC_PROC_CPUINFO) {
        return synth_proc_cpuinfo(flags);
    }

    if (kind == VPROC_GPU_EGL_JSON) {
        return create_memfd_with_content("00_uproot.json", k_gpu_egl_json,
                                         sizeof(k_gpu_egl_json) - 1U, flags);
    }

    if (kind == VPROC_GPU_VK_JSON) {
        return create_memfd_with_content("00_uproot_icd.json", k_gpu_vk_json,
                                         sizeof(k_gpu_vk_json) - 1U, flags);
    }

    /* Synthesize virtual cgroup files directly so container resource limits
     * are never shadowed by host /sys/fs/cgroup entries. For /proc and /sys/cpu
     * entries, prefer live host procfs/sysfs when readable and synthesize on fallback
     * (unless --fake-cpus is active, which forces virtualized CPU views). */
    int skip_host_try = vproc_is_cgroup_file(kind) ||
        (g_state.lmkd_fake_cpus > 0U &&
         (kind == VPROC_PROC_STAT || kind == VPROC_SYS_CPU_ONLINE ||
          kind == VPROC_SYS_CPU_PRESENT || kind == VPROC_SYS_CPU_POSSIBLE));
    if (!skip_host_try) {
        long hfd = try_host_open(vpath, flags);
        if (hfd >= 0) {
            return hfd;
        }
    }

    char buf[64];
    switch (kind) {
    case VPROC_PROC_STAT:
        return vproc_track_stat_fd(synth_proc_stat_or_filtered(flags), flags);
    case VPROC_PROC_UPTIME: {
        size_t n = format_proc_uptime(buf, sizeof(buf));
        return create_memfd_with_content("uptime", buf, n, flags);
    }
    case VPROC_PROC_LOADAVG: {
        size_t n = format_proc_loadavg(buf, sizeof(buf));
        return create_memfd_with_content("loadavg", buf, n, flags);
    }
    case VPROC_PROC_NET_TCP:
        return create_memfd_with_content("tcp", k_tcp_hdr,
                                         sizeof(k_tcp_hdr) - 1U, flags);
    case VPROC_PROC_NET_DEV:
        return create_memfd_with_content("dev", k_net_dev,
                                         sizeof(k_net_dev) - 1U, flags);
    case VPROC_PROC_FILESYSTEMS:
        return create_memfd_with_content("filesystems", k_filesystems,
                                         sizeof(k_filesystems) - 1U, flags);
    case VPROC_PROC_DISKSTATS:
        return create_memfd_with_content("diskstats", "", 0U, flags);
    case VPROC_PROC_PID_MAX:
        return create_memfd_with_content("pid_max", k_pid_max,
                                         sizeof(k_pid_max) - 1U, flags);
    case VPROC_SYS_CPU_ONLINE:
    case VPROC_SYS_CPU_PRESENT:
    case VPROC_SYS_CPU_POSSIBLE: {
        size_t n = format_sys_cpu_range(buf, sizeof(buf));
        const char *mname = (kind == VPROC_SYS_CPU_ONLINE) ? "online"
                          : (kind == VPROC_SYS_CPU_PRESENT) ? "present" : "possible";
        return create_memfd_with_content(mname, buf, n, flags);
    }
    case VPROC_CGROUP_CONTROLLERS:
        return create_memfd_with_content("cgroup.controllers", k_cg_ctrl,
                                         sizeof(k_cg_ctrl) - 1U, flags);
    case VPROC_CGROUP_MEM_MAX: {
        size_t n = format_cg_mem_max(buf, sizeof(buf));
        return create_memfd_with_content("memory.max", buf, n, flags);
    }
    case VPROC_CGROUP_MEM_V1_LIMIT: {
        size_t n = format_cg_mem_v1_limit(buf, sizeof(buf));
        return create_memfd_with_content("memory.limit_in_bytes", buf, n, flags);
    }
    case VPROC_CGROUP_MEM_CUR: {
        size_t n = format_cg_mem_cur(buf, sizeof(buf));
        return create_memfd_with_content("memory.current", buf, n, flags);
    }
    case VPROC_CGROUP_CPU_MAX: {
        size_t n = format_cg_cpu_max(buf, sizeof(buf));
        return create_memfd_with_content("cpu.max", buf, n, flags);
    }
    case VPROC_CGROUP_CPU_V1_QUOTA: {
        size_t n = format_cg_cpu_v1_quota(buf, sizeof(buf));
        return create_memfd_with_content("cpu.cfs_quota_us", buf, n, flags);
    }
    case VPROC_CGROUP_CPU_V1_PERIOD:
        return create_memfd_with_content("cpu.cfs_period_us", k_cg_period,
                                         sizeof(k_cg_period) - 1U, flags);
    case VPROC_CGROUP_PIDS_MAX:
    case VPROC_CGROUP_PIDS_V1_MAX: {
        size_t n = format_cg_pids_max(buf, sizeof(buf));
        return create_memfd_with_content("pids.max", buf, n, flags);
    }
    default:
        return -U_ENOENT;
    }
}

long vproc_try_stat(const char *vpath, void *statbuf) {
    if (vpath == NULL || !(g_state.cfg.flags & ULEXEC_FLAG_VPROC)) {
        return -U_ENOENT;
    }
    char alias_buf[256];
    if (vmnt_has_vproc_mounts()) {
        vpath = vmnt_vproc_alias(vpath, alias_buf, sizeof(alias_buf));
    }
    if (vpath[0] != '/') {
        return -U_ENOENT;
    }

    vproc_kind_t kind = vproc_classify(vpath);
    if (kind == VPROC_SELF_FD_DIR || kind == VPROC_SELF_LIMITS) {
        return -U_ENOENT;
    }
    if (kind == VPROC_NONE) {
        if (vpath[1] == 'p') {
            char host_p1[256];
            int p1 = vproc_map_proc1(vpath, host_p1, sizeof(host_p1));
            if (p1 < 0) {
                return (long)p1;
            }
            if (p1 == 1) {
                if (statbuf == NULL) {
                    return -U_EFAULT;
                }
                if (u_strcmp(vpath, "/proc/1/cgroup") == 0 && vproc_should_synth_cgroup()) {
                    vproc_fill_stat(statbuf, 0x70000101ULL, 0, sizeof(k_proc_cg) - 1U);
                    return 0;
                }
                long sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD,
                                      (long)(uintptr_t)host_p1,
                                      (long)(uintptr_t)statbuf, 0, 0, 0);
                if (sr == 0) {
                    return 0;
                }
                if (u_strcmp(vpath, "/proc/1/cgroup") == 0) {
                    vproc_fill_stat(statbuf, 0x70000101ULL, 0, sizeof(k_proc_cg) - 1U);
                    return 0;
                }
                if (u_strcmp(vpath, "/proc/1/mountstats") == 0) {
                    vproc_fill_stat(statbuf, 0x70000102ULL, 0, 0U);
                    return 0;
                }
                return sr;
            }
        }
        return -U_ENOENT;
    }
    if (statbuf == NULL) {
        return -U_EFAULT;
    }

    if (!vproc_always_synth_stat(kind)) {
        const char *host_p = (kind == VPROC_SELF_CGROUP) ? "/proc/self/cgroup" : vpath;
        long sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD,
                              (long)(uintptr_t)host_p,
                              (long)(uintptr_t)statbuf, 0, 0, 0);
        if (sr == 0) {
            if (kind == VPROC_DEV_FULL) {
                const vproc_stat_t *hst = (const vproc_stat_t *)statbuf;
                if ((hst->st_mode & U_S_IFMT) == U_S_IFCHR &&
                    u_dev_major(hst->st_rdev) == 1U && u_dev_minor(hst->st_rdev) == 7U) {
                    return 0;
                }
            } else {
                return 0;
            }
        }
        if (kind == VPROC_DEV_FULL && sr < 0 &&
            sr != -U_EACCES && sr != -U_EPERM && sr != -U_ENOENT && sr != -U_ENODEV) {
            return sr;
        }
        if ((kind == VPROC_PROC_BUS_PCI_DEVICES ||
             kind == VPROC_SYS_NET_STAT_ZERO ||
             kind == VPROC_SYS_NET_ADDR ||
             kind == VPROC_SYS_BLOCK_STAT) &&
            sr != -U_EACCES && sr != -U_EPERM) {
            return sr;
        }
        if (vproc_is_proc_sys_fallback_kind(kind) &&
            sr != -U_EACCES && sr != -U_EPERM && sr != -U_ENOENT) {
            return sr;
        }
        if (vproc_is_host_virtual_dir(kind) &&
            !vproc_host_vdir_should_fallback(kind, sr)) {
            return sr;
        }
    }

    if (kind == VPROC_DEV_FULL) {
        vproc_fill_dev_full_stat(statbuf);
        return 0;
    }

    if (kind == VPROC_PROC_BUS_PCI_DEVICES) {
        vproc_fill_stat(statbuf, 0x70000000ULL + (uint64_t)kind, 0, 0U);
        ((vproc_stat_t *)statbuf)->st_uid = 0U;
        ((vproc_stat_t *)statbuf)->st_gid = 0U;
        return 0;
    }

    if (kind == VPROC_SELF_ENVIRON) {
        vproc_fill_stat(statbuf, 0x70000000ULL + (uint64_t)kind, 0, 0U);
        ((vproc_stat_t *)statbuf)->st_mode = U_S_IFREG | 0400U;
        return 0;
    }

    if (kind == VPROC_SELF_UID_MAP ||
        kind == VPROC_SELF_GID_MAP ||
        kind == VPROC_SELF_SETGROUPS ||
        kind == VPROC_OOM_SCORE_ADJ ||
        kind == VPROC_OOM_ADJ) {
        vproc_fill_stat(statbuf, 0x70000000ULL + (uint64_t)kind, 0, 0U);
        ((vproc_stat_t *)statbuf)->st_mode = U_S_IFREG | 0644U;
        return 0;
    }

    int is_dir = vproc_is_virtual_dir(kind);
    size_t sz  = vproc_synth_size(kind);
    vproc_fill_stat(statbuf, 0x70000000ULL + (uint64_t)kind, is_dir, sz);
    return 0;
}

static volatile uint32_t s_vproc_statx_enosys = 0U;

static __attribute__((noinline))
long vproc_fallback_statx(const char *path, void *statxbuf) {
    vproc_stat_t st;
    long sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD,
                          (long)(uintptr_t)path,
                          (long)(uintptr_t)&st, 0, 0, 0);
    if (sr < 0) {
        return sr;
    }
    u_stat_to_statx(&st, (u_statx_t *)statxbuf);
    return 0;
}

static long vproc_host_statx(const char *path, unsigned int mask, void *statxbuf) {
    if (!s_vproc_statx_enosys) {
        long sr = raw_syscall(U_NR_statx, U_AT_FDCWD,
                              (long)(uintptr_t)path,
                              0, (long)mask, (long)(uintptr_t)statxbuf, 0);
        if (sr != -U_ENOSYS) {
            return sr;
        }
        s_vproc_statx_enosys = 1U;
    }
    return vproc_fallback_statx(path, statxbuf);
}

long vproc_try_statx(const char *vpath, unsigned int mask, void *statxbuf) {
    if (vpath == NULL || !(g_state.cfg.flags & ULEXEC_FLAG_VPROC)) {
        return -U_ENOENT;
    }
    char alias_buf[256];
    if (vmnt_has_vproc_mounts()) {
        vpath = vmnt_vproc_alias(vpath, alias_buf, sizeof(alias_buf));
    }
    if (vpath[0] != '/') {
        return -U_ENOENT;
    }

    vproc_kind_t kind = vproc_classify(vpath);
    if (kind == VPROC_SELF_FD_DIR || kind == VPROC_SELF_LIMITS) {
        return -U_ENOENT;
    }
    if (kind == VPROC_NONE) {
        if (vpath[1] == 'p') {
            char host_p1[256];
            int p1 = vproc_map_proc1(vpath, host_p1, sizeof(host_p1));
            if (p1 < 0) {
                return (long)p1;
            }
            if (p1 == 1) {
                if (statxbuf == NULL) {
                    return -U_EFAULT;
                }
                if (u_strcmp(vpath, "/proc/1/cgroup") == 0 && vproc_should_synth_cgroup()) {
                    vproc_fill_statx(statxbuf, mask, 0x70000101ULL, 0,
                                     sizeof(k_proc_cg) - 1U);
                    return 0;
                }
                long sr = vproc_host_statx(host_p1, mask, statxbuf);
                if (sr == 0) {
                    return 0;
                }
                if (u_strcmp(vpath, "/proc/1/cgroup") == 0) {
                    vproc_fill_statx(statxbuf, mask, 0x70000101ULL, 0,
                                     sizeof(k_proc_cg) - 1U);
                    return 0;
                }
                if (u_strcmp(vpath, "/proc/1/mountstats") == 0) {
                    vproc_fill_statx(statxbuf, mask, 0x70000102ULL, 0, 0U);
                    return 0;
                }
                return sr;
            }
        }
        return -U_ENOENT;
    }
    if (statxbuf == NULL) {
        return -U_EFAULT;
    }

    if (!vproc_always_synth_stat(kind)) {
        const char *host_p = (kind == VPROC_SELF_CGROUP) ? "/proc/self/cgroup" : vpath;
        long sr = vproc_host_statx(host_p, mask, statxbuf);
        if (sr == 0) {
            if (kind == VPROC_DEV_FULL) {
                const u_statx_t *hsx = (const u_statx_t *)statxbuf;
                if ((hsx->stx_mode & U_S_IFMT) == U_S_IFCHR &&
                    hsx->stx_rdev_major == 1U && hsx->stx_rdev_minor == 7U) {
                    return 0;
                }
            } else {
                return 0;
            }
        }
        if (kind == VPROC_DEV_FULL && sr < 0 &&
            sr != -U_EACCES && sr != -U_EPERM && sr != -U_ENOENT && sr != -U_ENODEV) {
            return sr;
        }
        if ((kind == VPROC_PROC_BUS_PCI_DEVICES ||
             kind == VPROC_SYS_NET_STAT_ZERO ||
             kind == VPROC_SYS_NET_ADDR ||
             kind == VPROC_SYS_BLOCK_STAT) &&
            sr != -U_EACCES && sr != -U_EPERM) {
            return sr;
        }
        if (vproc_is_proc_sys_fallback_kind(kind) &&
            sr != -U_EACCES && sr != -U_EPERM && sr != -U_ENOENT) {
            return sr;
        }
        if (vproc_is_host_virtual_dir(kind) &&
            !vproc_host_vdir_should_fallback(kind, sr)) {
            return sr;
        }
    }

    if (kind == VPROC_DEV_FULL) {
        vproc_fill_dev_full_statx(statxbuf, mask);
        return 0;
    }

    if (kind == VPROC_PROC_BUS_PCI_DEVICES) {
        vproc_fill_statx(statxbuf, mask, 0x70000000ULL + (uint64_t)kind, 0, 0U);
        ((u_statx_t *)statxbuf)->stx_uid = 0U;
        ((u_statx_t *)statxbuf)->stx_gid = 0U;
        return 0;
    }

    if (kind == VPROC_SELF_ENVIRON) {
        vproc_fill_statx(statxbuf, mask, 0x70000000ULL + (uint64_t)kind, 0, 0U);
        ((u_statx_t *)statxbuf)->stx_mode = (uint16_t)(U_S_IFREG | 0400U);
        return 0;
    }

    if (kind == VPROC_SELF_UID_MAP ||
        kind == VPROC_SELF_GID_MAP ||
        kind == VPROC_SELF_SETGROUPS ||
        kind == VPROC_OOM_SCORE_ADJ ||
        kind == VPROC_OOM_ADJ) {
        vproc_fill_statx(statxbuf, mask, 0x70000000ULL + (uint64_t)kind, 0, 0U);
        ((u_statx_t *)statxbuf)->stx_mode = (uint16_t)(U_S_IFREG | 0644U);
        return 0;
    }

    int is_dir = vproc_is_virtual_dir(kind);
    size_t sz  = vproc_synth_size(kind);
    vproc_fill_statx(statxbuf, mask, 0x70000000ULL + (uint64_t)kind, is_dir, sz);
    return 0;
}

long vproc_try_access(const char *vpath, int mode) {
    if (vpath == NULL || !(g_state.cfg.flags & ULEXEC_FLAG_VPROC)) {
        return -U_ENOENT;
    }
    char alias_buf[256];
    if (vmnt_has_vproc_mounts()) {
        vpath = vmnt_vproc_alias(vpath, alias_buf, sizeof(alias_buf));
    }
    if (vpath[0] != '/') {
        return -U_ENOENT;
    }

    if ((g_state.gpu_enabled & 12U) != 0U) {
        long vr = vdrm_try_access(vpath, mode);
        if (vr != -U_ENOENT) {
            return vr;
        }
    }

    vproc_kind_t kind = vproc_classify(vpath);
    if (kind == VPROC_SELF_FD_DIR || kind == VPROC_SELF_LIMITS) {
        return -U_ENOENT;
    }
    if (kind == VPROC_NONE) {
        if (vpath[1] == 'p') {
            int ns_idx = 0;
            if (vproc_match_self_ns_link(vpath, &ns_idx, NULL, NULL)) {
                if ((mode & ~(U_R_OK | U_W_OK | U_X_OK)) != 0) {
                    return -U_EINVAL;
                }
                return ((mode & U_W_OK) != 0) ? -U_EACCES : 0;
            }
            char host_p1[256];
            int p1 = vproc_map_proc1(vpath, host_p1, sizeof(host_p1));
            if (p1 < 0) {
                return (long)p1;
            }
            if (p1 == 1) {
                if (u_strcmp(vpath, "/proc/1/cgroup") == 0 && vproc_should_synth_cgroup()) {
                    if ((mode & ~(U_R_OK | U_W_OK | U_X_OK)) != 0) {
                        return -U_EINVAL;
                    }
                    return ((mode & (U_W_OK | U_X_OK)) != 0) ? -U_EACCES : 0;
                }
                long ar = raw_syscall(U_NR_faccessat, U_AT_FDCWD,
                                      (long)(uintptr_t)host_p1, (long)mode, 0, 0, 0);
                if (ar == 0) {
                    return 0;
                }
                if (u_strcmp(vpath, "/proc/1/cgroup") == 0) {
                    if ((mode & ~(U_R_OK | U_W_OK | U_X_OK)) != 0) {
                        return -U_EINVAL;
                    }
                    return ((mode & (U_W_OK | U_X_OK)) != 0) ? -U_EACCES : 0;
                }
                return ar;
            }
        }
        return -U_ENOENT;
    }

    if ((mode & ~(U_R_OK | U_W_OK | U_X_OK)) != 0) {
        return -U_EINVAL;
    }

    if (kind == VPROC_DEV_FULL) {
        long ar = raw_syscall(U_NR_faccessat, U_AT_FDCWD,
                              (long)(uintptr_t)"/dev/full", (long)mode, 0, 0, 0);
        if (ar == 0 || (ar != -U_EACCES && ar != -U_EPERM &&
                        ar != -U_ENOENT && ar != -U_ENODEV)) {
            return ar;
        }
        return ((mode & U_X_OK) != 0) ? -U_EACCES : 0;
    }

    if (kind == VPROC_PROC_BUS_PCI_DEVICES ||
        kind == VPROC_SYS_NET_STAT_ZERO ||
        kind == VPROC_SYS_NET_ADDR ||
        kind == VPROC_SYS_BLOCK_STAT) {
        long ar = raw_syscall(U_NR_faccessat, U_AT_FDCWD,
                              (long)(uintptr_t)vpath,
                              (long)mode, 0, 0, 0);
        if (ar == 0 || (ar != -U_EACCES && ar != -U_EPERM)) {
            return ar;
        }
        return ((mode & (U_W_OK | U_X_OK)) != 0) ? -U_EACCES : 0;
    }

    if (vproc_is_host_virtual_dir(kind)) {
        long ar = raw_syscall(U_NR_faccessat, U_AT_FDCWD,
                              (long)(uintptr_t)vpath, (long)mode, 0, 0, 0);
        if (ar == 0 || !vproc_host_vdir_should_fallback(kind, ar)) {
            return ar;
        }
        return ((mode & U_W_OK) != 0) ? -U_EACCES : 0;
    }

    if (kind == VPROC_SELF_UID_MAP ||
        kind == VPROC_SELF_GID_MAP ||
        kind == VPROC_SELF_SETGROUPS ||
        kind == VPROC_OOM_SCORE_ADJ ||
        kind == VPROC_OOM_ADJ) {
        return ((mode & U_X_OK) != 0) ? -U_EACCES : 0;
    }

    if (vproc_is_proc_sys_fallback_kind(kind)) {
        long ar = raw_syscall(U_NR_faccessat, U_AT_FDCWD,
                              (long)(uintptr_t)vpath, (long)mode, 0, 0, 0);
        if (ar == 0 || (ar != -U_EACCES && ar != -U_EPERM && ar != -U_ENOENT)) {
            return ar;
        }
        return ((mode & (U_W_OK | U_X_OK)) != 0) ? -U_EACCES : 0;
    }

    if (kind == VPROC_SELF_NS_DIR) {
        return ((mode & U_W_OK) != 0) ? -U_EACCES : 0;
    }

    if (vproc_is_cgroup_dir(kind) || vproc_is_gpu_dir(kind)) {
        if ((mode & U_W_OK) != 0) {
            return -U_EACCES;
        }
        return 0;
    }

    if ((mode & (U_W_OK | U_X_OK)) != 0) {
        return -U_EACCES;
    }
    return 0;
}

static const char *vproc_cgroup_watch_leaf(vproc_kind_t kind) {
    switch (kind) {
    case VPROC_CGROUP_DIR:           return "d_root";
    case VPROC_CGROUP_MEM_DIR:       return "d_memory";
    case VPROC_CGROUP_CPU_DIR:       return "d_cpu";
    case VPROC_CGROUP_PIDS_DIR:      return "d_pids";
    case VPROC_CGROUP_CONTROLLERS:   return "f_controllers";
    case VPROC_CGROUP_MEM_MAX:       return "f_mem_max";
    case VPROC_CGROUP_MEM_CUR:       return "f_mem_cur";
    case VPROC_CGROUP_CPU_MAX:       return "f_cpu_max";
    case VPROC_CGROUP_PIDS_MAX:      return "f_pids_max";
    case VPROC_CGROUP_MEM_V1_LIMIT:  return "f_mem_v1_limit";
    case VPROC_CGROUP_CPU_V1_QUOTA:  return "f_cpu_v1_quota";
    case VPROC_CGROUP_CPU_V1_PERIOD: return "f_cpu_v1_period";
    case VPROC_CGROUP_PIDS_V1_MAX:   return "f_pids_v1_max";
    default:                         return NULL;
    }
}

static __attribute__((noinline))
long vproc_inotify_watch_cg(int ino_fd, vproc_kind_t kind, int is_dir, uint32_t mask) {
    const char *leaf = vproc_cgroup_watch_leaf(kind);
    if (!leaf) {
        return -U_ENOENT;
    }
    size_t leaf_len = u_strlen(leaf);

    const char *bases[4];
    size_t nbases = 0U;
    if (g_state.cfg.shm_dir[0] == '/') {
        bases[nbases++] = g_state.cfg.shm_dir;
    }
    if (g_state.cfg.sock_dir[0] == '/') {
        bases[nbases++] = g_state.cfg.sock_dir;
    }
    bases[nbases++] = "/data/data/com.termux/files/usr/tmp";
    bases[nbases++] = "/tmp";

    char path[256];
    long last_err = -U_ENOENT;
    uint32_t want_type = is_dir ? U_S_IFDIR : U_S_IFREG;

    for (size_t bi = 0U; bi < nbases; bi++) {
        const char *dir = bases[bi];
        size_t dlen = u_strlen(dir);
        while (dlen > 1U && dir[dlen - 1U] == '/') {
            dlen--;
        }
        if (dlen <= 1U || dlen + 13U + leaf_len + 1U > sizeof(path)) {
            continue;
        }
        size_t pos = 0U;
        buf_append_bytes(path, sizeof(path) - 1U, &pos, dir, dlen);
        buf_append_str(path, sizeof(path) - 1U, &pos, "/.tdcg_watch");
        size_t wdir_len = pos;
        buf_append_bytes(path, sizeof(path) - 1U, &pos, "/", 1U);
        buf_append_bytes(path, sizeof(path) - 1U, &pos, leaf, leaf_len);
        path[pos] = '\0';

        /* Fast path: stat target first so repeat watches never open/create and
         * never emit spurious IN_OPEN / IN_CLOSE_NOWRITE to existing watchers. */
        vproc_stat_t st;
        long sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)path,
                              (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
        if (sr == 0) {
            if ((st.st_mode & U_S_IFMT) == want_type) {
                return raw_syscall(U_NR_inotify_add_watch, (long)ino_fd,
                                   (long)(uintptr_t)path, (long)mask, 0, 0, 0);
            }
            continue;
        }

        /* First use: ensure <base>/.tdcg_watch exists, then create <leaf>. */
        path[wdir_len] = '\0';
        long dsr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)path,
                               (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
        if (dsr < 0) {
            long mr = raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)path,
                                  0700, 0, 0, 0);
            if (mr == -U_ENOENT && dir == g_state.cfg.shm_dir) {
                raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)dir,
                            0700, 0, 0, 0);
                mr = raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)path,
                                 0700, 0, 0, 0);
            }
            if (mr < 0 && mr != -U_EEXIST) {
                last_err = mr;
                continue;
            }
            dsr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)path,
                              (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
        }
        if (dsr < 0 || (st.st_mode & U_S_IFMT) != U_S_IFDIR) {
            last_err = (dsr < 0) ? dsr : -U_ENOTDIR;
            continue;
        }
        path[wdir_len] = '/';

        if (is_dir) {
            long cr = raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)path,
                                  0700, 0, 0, 0);
            if (cr < 0 && cr != -U_EEXIST) {
                last_err = cr;
                continue;
            }
            if (cr == -U_EEXIST &&
                (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)path,
                             (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) < 0 ||
                 (st.st_mode & U_S_IFMT) != U_S_IFDIR)) {
                last_err = -U_ENOTDIR;
                continue;
            }
        } else {
            long tfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                                   U_O_RDONLY | U_O_CREAT | U_O_EXCL | U_O_NOFOLLOW | U_O_CLOEXEC,
                                   0600, 0, 0);
            if (tfd >= 0) {
                raw_syscall(U_NR_close, tfd, 0, 0, 0, 0, 0);
            } else if (tfd == -U_EEXIST) {
                if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)path,
                                (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) < 0 ||
                    (st.st_mode & U_S_IFMT) != U_S_IFREG) {
                    last_err = -U_EEXIST;
                    continue;
                }
            } else {
                last_err = tfd;
                continue;
            }
        }

        return raw_syscall(U_NR_inotify_add_watch, (long)ino_fd,
                           (long)(uintptr_t)path, (long)mask, 0, 0, 0);
    }

    return last_err;
}

int vproc_try_inotify_watch(int ino_fd, const char *vpath, int trailing_slash,
                            uint32_t mask, long *out_ret) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VPROC) || !vpath || vpath[0] != '/' || !out_ret) {
        return 0;
    }

    vproc_kind_t kind = vproc_classify(vpath);
    int is_cg_dir  = vproc_is_cgroup_dir(kind);
    int is_cg_file = vproc_is_cgroup_file(kind);

    if (!is_cg_dir && !is_cg_file) {
        if (u_strncmp(vpath, "/sys/fs/cgroup", 14U) == 0 &&
            (vpath[14] == '\0' || vpath[14] == '/') &&
            !vproc_is_cgroup_bind_mounted(vpath)) {
            /* Handle raw trailing-slash cgroup file path (e.g. /sys/fs/cgroup/memory.max/). */
            size_t vlen = u_strlen(vpath);
            if (vlen > 15U && vlen < 64U && vpath[vlen - 1U] == '/') {
                char trimmed[64];
                while (vlen > 1U && vpath[vlen - 1U] == '/') {
                    vlen--;
                }
                u_memcpy(trimmed, vpath, vlen);
                trimmed[vlen] = '\0';
                if (vproc_is_cgroup_file(vproc_classify(trimmed))) {
                    *out_ret = -U_ENOTDIR;
                    return 1;
                }
            }
            *out_ret = -U_ENOENT;
            return 1;
        }
        return 0;
    }

    if (is_cg_file && trailing_slash) {
        *out_ret = -U_ENOTDIR;
        return 1;
    }

    *out_ret = vproc_inotify_watch_cg(ino_fd, kind, is_cg_dir, mask);
    return 1;
}

/* =========================================================================
 * Virtual Dirfd & /dev/full FD Operations (ULEXEC_ENV_CG_FDS)
 * ========================================================================= */

static const char *vproc_cg_dir_vpath_str(vproc_kind_t kind) {
    switch (kind) {
    case VPROC_CGROUP_DIR:              return "/sys/fs/cgroup";
    case VPROC_CGROUP_MEM_DIR:          return "/sys/fs/cgroup/memory";
    case VPROC_CGROUP_CPU_DIR:          return "/sys/fs/cgroup/cpu";
    case VPROC_CGROUP_PIDS_DIR:         return "/sys/fs/cgroup/pids";
    case VPROC_DEV_DIR:                 return "/dev";
    case VPROC_DEV_PTS_DIR:             return "/dev/pts";
    case VPROC_SYS_DIR:                 return "/sys";
    case VPROC_SYS_BUS_DIR:             return "/sys/bus";
    case VPROC_SYS_BUS_PCI_DIR:                 return "/sys/bus/pci";
    case VPROC_SYS_BUS_PCI_DEVICES_DIR:         return "/sys/bus/pci/devices";
    case VPROC_SYS_CLASS_DIR:                   return "/sys/class";
    case VPROC_SYS_CLASS_THERMAL_DIR:           return "/sys/class/thermal";
    case VPROC_SYS_CLASS_HWMON_DIR:             return "/sys/class/hwmon";
    case VPROC_SYS_CLASS_POWER_SUPPLY_DIR:      return "/sys/class/power_supply";
    case VPROC_SYS_DEVICES_DIR:                 return "/sys/devices";
    case VPROC_SYS_DEVICES_SYSTEM_DIR:          return "/sys/devices/system";
    case VPROC_SYS_DEVICES_VIRTUAL_DIR:         return "/sys/devices/virtual";
    case VPROC_SYS_DEVICES_VIRTUAL_THERMAL_DIR: return "/sys/devices/virtual/thermal";
    case VPROC_SYS_CLASS_NET_DIR:               return "/sys/class/net";
    case VPROC_SYS_BLOCK_DIR:                   return "/sys/block";
    case VPROC_SELF_FD_DIR:                     return "/proc/self/fd";
    case VPROC_SELF_NS_DIR:                     return "/proc/self/ns";
    case VPROC_GPU_GLVND_DIR:                   return "/etc/glvnd";
    case VPROC_GPU_EGL_VENDOR_DIR:              return "/etc/glvnd/egl_vendor.d";
    case VPROC_GPU_VK_DIR:                      return "/etc/vulkan";
    case VPROC_GPU_VK_ICD_DIR:                  return "/etc/vulkan/icd.d";
    case VPROC_GPU_LIB_DIR:                     return "/usr/lib/.uproot";
    case VPROC_VDRM_DEV_DRI_DIR:                return "/dev/dri";
    case VPROC_VDRM_SYS_DEV_DIR:                return "/sys/dev";
    case VPROC_VDRM_SYS_DEV_CHAR_DIR:           return "/sys/dev/char";
    case VPROC_VDRM_SYS_CLASS_DRM_DIR:          return "/sys/class/drm";
    case VPROC_VDRM_SYS_PCI_BUS_DIR:            return "/sys/bus/pci/devices";
    case VPROC_VDRM_SYS_PCI_ROOT_DIR:           return "/sys/devices/pci0000:00";
    case VPROC_VDRM_SYS_PCI_DEV_DIR:            return "/sys/devices/pci0000:00/0000:00:02.0";
    case VPROC_VDRM_SYS_PCI_DRM_DIR:            return "/sys/devices/pci0000:00/0000:00:02.0/drm";
    case VPROC_VDRM_SYS_PCI_REND_DIR:           return "/sys/devices/pci0000:00/0000:00:02.0/drm/renderD128";
    case VPROC_DEV_FULL:                        return NULL;
    default:                            return NULL;
    }
}

static int vproc_cg_dir_entries(
    vproc_kind_t    kind,
    const char   ***out_names,
    const uint8_t **out_types
) {
    static const char *const k_root_names[] = {
        ".", "..", "cgroup.controllers", "memory.max", "memory.current",
        "cpu.max", "pids.max", "memory", "cpu", "pids"
    };
    static const uint8_t k_root_types[] = {
        4, 4, 8, 8, 8, 8, 8, 4, 4, 4
    };
    static const char *const k_mem_names[] = {
        ".", "..", "memory.limit_in_bytes"
    };
    static const uint8_t k_mem_types[] = { 4, 4, 8 };
    static const char *const k_cpu_names[] = {
        ".", "..", "cpu.cfs_quota_us", "cpu.cfs_period_us"
    };
    static const uint8_t k_cpu_types[] = { 4, 4, 8, 8 };
    static const char *const k_pids_names[] = {
        ".", "..", "pids.max"
    };
    static const uint8_t k_pids_types[] = { 4, 4, 8 };
    static const char *const k_dev_names[] = {
        ".", "..", "null", "zero", "full", "random", "urandom", "tty", "ptmx",
        "pts", "shm", "fd", "stdin", "stdout", "stderr"
    };
    static const uint8_t k_dev_types[] = {
        4, 4, 2, 2, 2, 2, 2, 2, 2, 4, 4, 10, 10, 10, 10
    };
    static const char *const k_pts_names[] = {
        ".", "..", "ptmx"
    };
    static const uint8_t k_pts_types[] = { 4, 4, 2 };
    static const char *const k_sys_names[] = {
        ".", "..", "block", "bus", "class", "devices", "fs", "kernel"
    };
    static const uint8_t k_sys_types[] = { 4, 4, 4, 4, 4, 4, 4, 4 };
    static const char *const k_sys_bus_names[] = {
        ".", "..", "pci"
    };
    static const uint8_t k_sys_bus_types[] = { 4, 4, 4 };
    static const char *const k_sys_bus_pci_names[] = {
        ".", "..", "devices"
    };
    static const uint8_t k_sys_bus_pci_types[] = { 4, 4, 4 };
    static const char *const k_sys_bus_pci_dev_names[] = {
        ".", ".."
    };
    static const uint8_t k_sys_bus_pci_dev_types[] = { 4, 4 };
    static const char *const k_sys_class_names[] = {
        ".", "..", "power_supply", "thermal"
    };
    static const uint8_t k_sys_class_types[] = { 4, 4, 4, 4 };
    static const char *const k_sys_devices_names[] = {
        ".", "..", "system", "virtual"
    };
    static const uint8_t k_sys_devices_types[] = { 4, 4, 4, 4 };
    static const char *const k_sys_devices_system_names[] = {
        ".", "..", "cpu"
    };
    static const uint8_t k_sys_devices_system_types[] = { 4, 4, 4 };
    static const char *const k_sys_devices_virtual_names[] = {
        ".", "..", "thermal"
    };
    static const uint8_t k_sys_devices_virtual_types[] = { 4, 4, 4 };
    static const char *const k_self_ns_names[] = {
        ".", "..", "cgroup", "ipc", "mnt", "net", "pid", "pid_for_children", "time", "user", "uts"
    };
    static const uint8_t k_self_ns_types[] = {
        4, 4, 10, 10, 10, 10, 10, 10, 10, 10, 10
    };
    static const char *const k_gpu_glvnd_names[] = { ".", "..", "egl_vendor.d" };
    static const uint8_t k_gpu_glvnd_types[] = { 4, 4, 4 };
    static const char *const k_gpu_egl_names[] = { ".", "..", "00_uproot.json" };
    static const uint8_t k_gpu_egl_types[] = { 4, 4, 8 };
    static const char *const k_gpu_vk_names[] = { ".", "..", "icd.d" };
    static const uint8_t k_gpu_vk_types[] = { 4, 4, 4 };
    static const char *const k_gpu_vk_icd_names[] = { ".", "..", "00_uproot_icd.json" };
    static const uint8_t k_gpu_vk_icd_types[] = { 4, 4, 8 };
    static const char *const k_gpu_lib_names[] = {
        ".", "..", "libEGL_uproot.so.0", "uproot_drv_video.so", "libuproot_mediacodec.so"
    };
    static const uint8_t k_gpu_lib_types[] = { 4, 4, 8, 8, 8 };
    static const char *const k_gpu_lib_vk_names[] = {
        ".", "..", "libEGL_uproot.so.0", "libvulkan_uproot.so",
        "uproot_drv_video.so", "libuproot_mediacodec.so"
    };
    static const uint8_t k_gpu_lib_vk_types[] = { 4, 4, 8, 8, 8, 8 };
    static const char *const k_dev_vdrm_names[] = {
        ".", "..", "null", "zero", "full", "random", "urandom", "tty", "ptmx",
        "pts", "shm", "dri", "fd", "stdin", "stdout", "stderr"
    };
    static const uint8_t k_dev_vdrm_types[] = {
        4, 4, 2, 2, 2, 2, 2, 2, 2, 4, 4, 4, 10, 10, 10, 10
    };
    static const char *const k_sys_vdrm_names[] = {
        ".", "..", "block", "bus", "class", "dev", "devices", "fs", "kernel"
    };
    static const uint8_t k_sys_vdrm_types[] = { 4, 4, 4, 4, 4, 4, 4, 4, 4 };
    static const char *const k_sys_class_vdrm_names[] = {
        ".", "..", "drm", "power_supply", "thermal"
    };
    static const uint8_t k_sys_class_vdrm_types[] = { 4, 4, 4, 4, 4 };
    static const char *const k_sys_devices_vdrm_names[] = {
        ".", "..", "pci0000:00", "system", "virtual"
    };
    static const uint8_t k_sys_devices_vdrm_types[] = { 4, 4, 4, 4, 4 };
    static const char *const k_vdrm_dev_dri_names[] = { ".", "..", "renderD128" };
    static const uint8_t k_vdrm_dev_dri_types[] = { 4, 4, 2 };
    static const char *const k_vdrm_sys_dev_names[] = { ".", "..", "char" };
    static const uint8_t k_vdrm_sys_dev_types[] = { 4, 4, 4 };
    static const char *const k_vdrm_sys_char_names[] = { ".", "..", "226:128" };
    static const uint8_t k_vdrm_sys_char_types[] = { 4, 4, 10 };
    static const char *const k_vdrm_sys_cdrm_names[] = { ".", "..", "renderD128" };
    static const uint8_t k_vdrm_sys_cdrm_types[] = { 4, 4, 10 };
    static const char *const k_vdrm_sys_pcibus_names[] = { ".", "..", "0000:00:02.0" };
    static const uint8_t k_vdrm_sys_pcibus_types[] = { 4, 4, 10 };
    static const char *const k_vdrm_sys_pciroot_names[] = { ".", "..", "0000:00:02.0" };
    static const uint8_t k_vdrm_sys_pciroot_types[] = { 4, 4, 4 };
    static const char *const k_vdrm_sys_pcidev_names[] = {
        ".", "..", "class", "config", "device", "drm", "revision",
        "subsystem", "subsystem_device", "subsystem_vendor", "uevent", "vendor"
    };
    static const uint8_t k_vdrm_sys_pcidev_types[] = {
        4, 4, 8, 8, 8, 4, 8, 10, 8, 8, 8, 8
    };
    static const char *const k_vdrm_sys_pcidrm_names[] = { ".", "..", "renderD128" };
    static const uint8_t k_vdrm_sys_pcidrm_types[] = { 4, 4, 4 };
    static const char *const k_vdrm_sys_pcirend_names[] = {
        ".", "..", "dev", "device", "subsystem", "uevent"
    };
    static const uint8_t k_vdrm_sys_pcirend_types[] = { 4, 4, 8, 10, 10, 8 };

    switch (kind) {
    case VPROC_CGROUP_DIR:
        *out_names = (const char **)k_root_names;
        *out_types = k_root_types;
        return (int)(sizeof(k_root_names) / sizeof(k_root_names[0]));
    case VPROC_CGROUP_MEM_DIR:
        *out_names = (const char **)k_mem_names;
        *out_types = k_mem_types;
        return (int)(sizeof(k_mem_names) / sizeof(k_mem_names[0]));
    case VPROC_CGROUP_CPU_DIR:
        *out_names = (const char **)k_cpu_names;
        *out_types = k_cpu_types;
        return (int)(sizeof(k_cpu_names) / sizeof(k_cpu_names[0]));
    case VPROC_CGROUP_PIDS_DIR:
        *out_names = (const char **)k_pids_names;
        *out_types = k_pids_types;
        return (int)(sizeof(k_pids_names) / sizeof(k_pids_names[0]));
    case VPROC_DEV_DIR:
        if ((g_state.gpu_enabled & 12U) != 0U) {
            *out_names = (const char **)k_dev_vdrm_names;
            *out_types = k_dev_vdrm_types;
            return (int)(sizeof(k_dev_vdrm_names) / sizeof(k_dev_vdrm_names[0]));
        }
        *out_names = (const char **)k_dev_names;
        *out_types = k_dev_types;
        return (int)(sizeof(k_dev_names) / sizeof(k_dev_names[0]));
    case VPROC_DEV_PTS_DIR:
        *out_names = (const char **)k_pts_names;
        *out_types = k_pts_types;
        return (int)(sizeof(k_pts_names) / sizeof(k_pts_names[0]));
    case VPROC_SYS_DIR:
        if ((g_state.gpu_enabled & 12U) != 0U) {
            *out_names = (const char **)k_sys_vdrm_names;
            *out_types = k_sys_vdrm_types;
            return (int)(sizeof(k_sys_vdrm_names) / sizeof(k_sys_vdrm_names[0]));
        }
        *out_names = (const char **)k_sys_names;
        *out_types = k_sys_types;
        return (int)(sizeof(k_sys_names) / sizeof(k_sys_names[0]));
    case VPROC_SYS_BUS_DIR:
        *out_names = (const char **)k_sys_bus_names;
        *out_types = k_sys_bus_types;
        return (int)(sizeof(k_sys_bus_names) / sizeof(k_sys_bus_names[0]));
    case VPROC_SYS_BUS_PCI_DIR:
        *out_names = (const char **)k_sys_bus_pci_names;
        *out_types = k_sys_bus_pci_types;
        return (int)(sizeof(k_sys_bus_pci_names) / sizeof(k_sys_bus_pci_names[0]));
    case VPROC_SYS_BUS_PCI_DEVICES_DIR:
    case VPROC_SYS_CLASS_THERMAL_DIR:
    case VPROC_SYS_CLASS_HWMON_DIR:
    case VPROC_SYS_CLASS_POWER_SUPPLY_DIR:
    case VPROC_SYS_CLASS_NET_DIR:
    case VPROC_SYS_BLOCK_DIR:
    case VPROC_SYS_DEVICES_VIRTUAL_THERMAL_DIR:
        *out_names = (const char **)k_sys_bus_pci_dev_names;
        *out_types = k_sys_bus_pci_dev_types;
        return (int)(sizeof(k_sys_bus_pci_dev_names) / sizeof(k_sys_bus_pci_dev_names[0]));
    case VPROC_SYS_CLASS_DIR:
        if ((g_state.gpu_enabled & 12U) != 0U) {
            *out_names = (const char **)k_sys_class_vdrm_names;
            *out_types = k_sys_class_vdrm_types;
            return (int)(sizeof(k_sys_class_vdrm_names) / sizeof(k_sys_class_vdrm_names[0]));
        }
        *out_names = (const char **)k_sys_class_names;
        *out_types = k_sys_class_types;
        return (int)(sizeof(k_sys_class_names) / sizeof(k_sys_class_names[0]));
    case VPROC_SYS_DEVICES_DIR:
        if ((g_state.gpu_enabled & 12U) != 0U) {
            *out_names = (const char **)k_sys_devices_vdrm_names;
            *out_types = k_sys_devices_vdrm_types;
            return (int)(sizeof(k_sys_devices_vdrm_names) / sizeof(k_sys_devices_vdrm_names[0]));
        }
        *out_names = (const char **)k_sys_devices_names;
        *out_types = k_sys_devices_types;
        return (int)(sizeof(k_sys_devices_names) / sizeof(k_sys_devices_names[0]));
    case VPROC_SYS_DEVICES_SYSTEM_DIR:
        *out_names = (const char **)k_sys_devices_system_names;
        *out_types = k_sys_devices_system_types;
        return (int)(sizeof(k_sys_devices_system_names) / sizeof(k_sys_devices_system_names[0]));
    case VPROC_SYS_DEVICES_VIRTUAL_DIR:
        *out_names = (const char **)k_sys_devices_virtual_names;
        *out_types = k_sys_devices_virtual_types;
        return (int)(sizeof(k_sys_devices_virtual_names) / sizeof(k_sys_devices_virtual_names[0]));
    case VPROC_SELF_NS_DIR:
        *out_names = (const char **)k_self_ns_names;
        *out_types = k_self_ns_types;
        return (int)(sizeof(k_self_ns_names) / sizeof(k_self_ns_names[0]));
    case VPROC_GPU_GLVND_DIR:
        *out_names = (const char **)k_gpu_glvnd_names;
        *out_types = k_gpu_glvnd_types;
        return (int)(sizeof(k_gpu_glvnd_names) / sizeof(k_gpu_glvnd_names[0]));
    case VPROC_GPU_EGL_VENDOR_DIR:
        *out_names = (const char **)k_gpu_egl_names;
        *out_types = k_gpu_egl_types;
        return (int)(sizeof(k_gpu_egl_names) / sizeof(k_gpu_egl_names[0]));
    case VPROC_GPU_VK_DIR:
        *out_names = (const char **)k_gpu_vk_names;
        *out_types = k_gpu_vk_types;
        return (int)(sizeof(k_gpu_vk_names) / sizeof(k_gpu_vk_names[0]));
    case VPROC_GPU_VK_ICD_DIR:
        *out_names = (const char **)k_gpu_vk_icd_names;
        *out_types = k_gpu_vk_icd_types;
        return (int)(sizeof(k_gpu_vk_icd_names) / sizeof(k_gpu_vk_icd_names[0]));
    case VPROC_GPU_LIB_DIR:
        if (g_state.gpu_vk_icd[0] == '/') {
            *out_names = (const char **)k_gpu_lib_vk_names;
            *out_types = k_gpu_lib_vk_types;
            return (int)(sizeof(k_gpu_lib_vk_names) / sizeof(k_gpu_lib_vk_names[0]));
        }
        *out_names = (const char **)k_gpu_lib_names;
        *out_types = k_gpu_lib_types;
        return (int)(sizeof(k_gpu_lib_names) / sizeof(k_gpu_lib_names[0]));
    case VPROC_VDRM_DEV_DRI_DIR:
        *out_names = (const char **)k_vdrm_dev_dri_names;
        *out_types = k_vdrm_dev_dri_types;
        return (int)(sizeof(k_vdrm_dev_dri_names) / sizeof(k_vdrm_dev_dri_names[0]));
    case VPROC_VDRM_SYS_DEV_DIR:
        *out_names = (const char **)k_vdrm_sys_dev_names;
        *out_types = k_vdrm_sys_dev_types;
        return (int)(sizeof(k_vdrm_sys_dev_names) / sizeof(k_vdrm_sys_dev_names[0]));
    case VPROC_VDRM_SYS_DEV_CHAR_DIR:
        *out_names = (const char **)k_vdrm_sys_char_names;
        *out_types = k_vdrm_sys_char_types;
        return (int)(sizeof(k_vdrm_sys_char_names) / sizeof(k_vdrm_sys_char_names[0]));
    case VPROC_VDRM_SYS_CLASS_DRM_DIR:
        *out_names = (const char **)k_vdrm_sys_cdrm_names;
        *out_types = k_vdrm_sys_cdrm_types;
        return (int)(sizeof(k_vdrm_sys_cdrm_names) / sizeof(k_vdrm_sys_cdrm_names[0]));
    case VPROC_VDRM_SYS_PCI_BUS_DIR:
        *out_names = (const char **)k_vdrm_sys_pcibus_names;
        *out_types = k_vdrm_sys_pcibus_types;
        return (int)(sizeof(k_vdrm_sys_pcibus_names) / sizeof(k_vdrm_sys_pcibus_names[0]));
    case VPROC_VDRM_SYS_PCI_ROOT_DIR:
        *out_names = (const char **)k_vdrm_sys_pciroot_names;
        *out_types = k_vdrm_sys_pciroot_types;
        return (int)(sizeof(k_vdrm_sys_pciroot_names) / sizeof(k_vdrm_sys_pciroot_names[0]));
    case VPROC_VDRM_SYS_PCI_DEV_DIR:
        *out_names = (const char **)k_vdrm_sys_pcidev_names;
        *out_types = k_vdrm_sys_pcidev_types;
        return (int)(sizeof(k_vdrm_sys_pcidev_names) / sizeof(k_vdrm_sys_pcidev_names[0]));
    case VPROC_VDRM_SYS_PCI_DRM_DIR:
        *out_names = (const char **)k_vdrm_sys_pcidrm_names;
        *out_types = k_vdrm_sys_pcidrm_types;
        return (int)(sizeof(k_vdrm_sys_pcidrm_names) / sizeof(k_vdrm_sys_pcidrm_names[0]));
    case VPROC_VDRM_SYS_PCI_REND_DIR:
        *out_names = (const char **)k_vdrm_sys_pcirend_names;
        *out_types = k_vdrm_sys_pcirend_types;
        return (int)(sizeof(k_vdrm_sys_pcirend_names) / sizeof(k_vdrm_sys_pcirend_names[0]));
    default:
        *out_names = NULL;
        *out_types = NULL;
        return 0;
    }
}

/* Return d_ino matching st_ino (0x70000000ULL + child_kind) for virtual dir entries. */
static uint64_t vproc_cg_dir_entry_ino(vproc_kind_t dir_kind, int64_t idx) {
    vproc_kind_t child_kind = VPROC_NONE;
    switch (dir_kind) {
    case VPROC_CGROUP_DIR:
        switch (idx) {
        case 0: child_kind = VPROC_CGROUP_DIR;         break;
        case 2: child_kind = VPROC_CGROUP_CONTROLLERS; break;
        case 3: child_kind = VPROC_CGROUP_MEM_MAX;     break;
        case 4: child_kind = VPROC_CGROUP_MEM_CUR;     break;
        case 5: child_kind = VPROC_CGROUP_CPU_MAX;     break;
        case 6: child_kind = VPROC_CGROUP_PIDS_MAX;    break;
        case 7: child_kind = VPROC_CGROUP_MEM_DIR;     break;
        case 8: child_kind = VPROC_CGROUP_CPU_DIR;     break;
        case 9: child_kind = VPROC_CGROUP_PIDS_DIR;    break;
        default: break;
        }
        break;
    case VPROC_CGROUP_MEM_DIR:
        if (idx == 0)      child_kind = VPROC_CGROUP_MEM_DIR;
        else if (idx == 1) child_kind = VPROC_CGROUP_DIR;
        else if (idx == 2) child_kind = VPROC_CGROUP_MEM_V1_LIMIT;
        break;
    case VPROC_CGROUP_CPU_DIR:
        if (idx == 0)      child_kind = VPROC_CGROUP_CPU_DIR;
        else if (idx == 1) child_kind = VPROC_CGROUP_DIR;
        else if (idx == 2) child_kind = VPROC_CGROUP_CPU_V1_QUOTA;
        else if (idx == 3) child_kind = VPROC_CGROUP_CPU_V1_PERIOD;
        break;
    case VPROC_CGROUP_PIDS_DIR:
        if (idx == 0)      child_kind = VPROC_CGROUP_PIDS_DIR;
        else if (idx == 1) child_kind = VPROC_CGROUP_DIR;
        else if (idx == 2) child_kind = VPROC_CGROUP_PIDS_V1_MAX;
        break;
    case VPROC_SYS_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_DIR;
        else if (idx == 2) child_kind = VPROC_SYS_BLOCK_DIR;
        else if (idx == 3) child_kind = VPROC_SYS_BUS_DIR;
        else if (idx == 4) child_kind = VPROC_SYS_CLASS_DIR;
        else if (idx == 5) child_kind = VPROC_SYS_DEVICES_DIR;
        break;
    case VPROC_SYS_BLOCK_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_BLOCK_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_DIR;
        break;
    case VPROC_SYS_CLASS_NET_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_CLASS_NET_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_CLASS_DIR;
        break;
    case VPROC_SYS_CLASS_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_CLASS_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_DIR;
        else if (idx == 2) child_kind = VPROC_SYS_CLASS_POWER_SUPPLY_DIR;
        else if (idx == 3) child_kind = VPROC_SYS_CLASS_THERMAL_DIR;
        break;
    case VPROC_SYS_CLASS_THERMAL_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_CLASS_THERMAL_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_CLASS_DIR;
        break;
    case VPROC_SYS_CLASS_HWMON_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_CLASS_HWMON_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_CLASS_DIR;
        break;
    case VPROC_SYS_CLASS_POWER_SUPPLY_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_CLASS_POWER_SUPPLY_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_CLASS_DIR;
        break;
    case VPROC_SYS_DEVICES_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_DEVICES_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_DIR;
        else if (idx == 2) child_kind = VPROC_SYS_DEVICES_SYSTEM_DIR;
        else if (idx == 3) child_kind = VPROC_SYS_DEVICES_VIRTUAL_DIR;
        break;
    case VPROC_SYS_DEVICES_SYSTEM_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_DEVICES_SYSTEM_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_DEVICES_DIR;
        break;
    case VPROC_SYS_DEVICES_VIRTUAL_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_DEVICES_VIRTUAL_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_DEVICES_DIR;
        else if (idx == 2) child_kind = VPROC_SYS_DEVICES_VIRTUAL_THERMAL_DIR;
        break;
    case VPROC_SYS_DEVICES_VIRTUAL_THERMAL_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_DEVICES_VIRTUAL_THERMAL_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_DEVICES_VIRTUAL_DIR;
        break;
    case VPROC_SYS_BUS_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_BUS_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_DIR;
        else if (idx == 2) child_kind = VPROC_SYS_BUS_PCI_DIR;
        break;
    case VPROC_SYS_BUS_PCI_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_BUS_PCI_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_BUS_DIR;
        else if (idx == 2) child_kind = VPROC_SYS_BUS_PCI_DEVICES_DIR;
        break;
    case VPROC_SYS_BUS_PCI_DEVICES_DIR:
        if (idx == 0)      child_kind = VPROC_SYS_BUS_PCI_DEVICES_DIR;
        else if (idx == 1) child_kind = VPROC_SYS_BUS_PCI_DIR;
        break;
    case VPROC_DEV_DIR:
        if (idx == 0)      child_kind = VPROC_DEV_DIR;
        else if (idx == 4) child_kind = VPROC_DEV_FULL;
        else if (idx == 9) child_kind = VPROC_DEV_PTS_DIR;
        break;
    case VPROC_DEV_PTS_DIR:
        if (idx == 0)      child_kind = VPROC_DEV_PTS_DIR;
        else if (idx == 1) child_kind = VPROC_DEV_DIR;
        break;
    default:
        break;
    }
    if (child_kind != VPROC_NONE) {
        return 0x70000000ULL + (uint64_t)child_kind;
    }
    return 0x70001000ULL + (uint64_t)dir_kind * 32ULL + (uint64_t)idx;
}

#define VPROC_PTS_MAX_LIVE 96

/* Probe live PTY slave numbers under /dev/pts:
 * 1) Check /dev/pts/0..63 via newfstatat(..., AT_SYMLINK_NOFOLLOW).
 * 2) Scan /proc/self/fd/<fd> via readlinkat for any /dev/pts/<N> (including N >= 64),
 *    deduplicated and sorted ascending. */
static __attribute__((noinline))
int vproc_probe_live_ptys(uint32_t *out_ptys, int cap) {
    int n_ptys = 0;
    vproc_stat_t st;

    for (uint32_t i = 0U; i < 64U && n_ptys < cap; i++) {
        char pbuf[32];
        size_t pos = 0U;
        buf_append_str(pbuf, sizeof(pbuf) - 1U, &pos, "/dev/pts/");
        buf_append_u64(pbuf, sizeof(pbuf) - 1U, &pos, (uint64_t)i);
        pbuf[pos] = '\0';
        if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)pbuf,
                        (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0 &&
            (st.st_mode & U_S_IFMT) == U_S_IFCHR) {
            out_ptys[n_ptys++] = i;
        }
    }

    long pfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)"/proc/self/fd",
                           U_O_RDONLY | U_O_DIRECTORY | U_O_CLOEXEC, 0, 0, 0);
    if (pfd >= 0) {
        uint8_t dbuf[256];
        for (;;) {
            long nread = raw_syscall(U_NR_getdents64, pfd, (long)(uintptr_t)dbuf,
                                     (long)sizeof(dbuf), 0, 0, 0);
            if (nread == -U_EINTR) {
                continue;
            }
            if (nread <= 0) {
                break;
            }
            size_t off = 0U;
            while (off + 19U <= (size_t)nread) {
                uint16_t reclen = 0U;
                u_memcpy(&reclen, dbuf + off + 16U, sizeof(reclen));
                if (reclen < 20U || off + (size_t)reclen > (size_t)nread) {
                    break;
                }
                const char *dname = (const char *)(dbuf + off + 19U);
                size_t max_name = (size_t)reclen - 19U;
                size_t nlen = 0U;
                int all_digits = 1;
                while (nlen < max_name && dname[nlen] != '\0') {
                    if (dname[nlen] < '0' || dname[nlen] > '9') {
                        all_digits = 0;
                    }
                    nlen++;
                }
                if (all_digits && nlen > 0U && nlen < max_name && nlen < 16U) {
                    char lbuf[64];
                    long lr = raw_syscall(U_NR_readlinkat, pfd, (long)(uintptr_t)dname,
                                          (long)(uintptr_t)lbuf, (long)(sizeof(lbuf) - 1U),
                                          0, 0);
                    if (lr > 9 && lr < (long)(sizeof(lbuf) - 1U) &&
                        u_memcmp(lbuf, "/dev/pts/", 9U) == 0) {
                        lbuf[lr] = '\0';
                        const char *q = lbuf + 9;
                        if (*q >= '0' && *q <= '9') {
                            uint64_t pty_num = 0ULL;
                            int ok = (q[0] == '0' && q[1] != '\0') ? 0 : 1;
                            while (ok && *q != '\0') {
                                if (*q < '0' || *q > '9' || pty_num > 0x7ffffffULL) {
                                    ok = 0;
                                    break;
                                }
                                pty_num = pty_num * 10ULL + (uint64_t)(*q - '0');
                                q++;
                            }
                            if (ok) {
                                uint32_t pn = (uint32_t)pty_num;
                                int dup = 0;
                                for (int j = 0; j < n_ptys; j++) {
                                    if (out_ptys[j] == pn) {
                                        dup = 1;
                                        break;
                                    }
                                }
                                if (!dup && n_ptys < cap) {
                                    int k = n_ptys;
                                    while (k > 0 && out_ptys[k - 1] > pn) {
                                        out_ptys[k] = out_ptys[k - 1];
                                        k--;
                                    }
                                    out_ptys[k] = pn;
                                    n_ptys++;
                                }
                            }
                        }
                    }
                }
                off += (size_t)reclen;
            }
        }
        raw_syscall(U_NR_close, pfd, 0, 0, 0, 0, 0);
    }

    return n_ptys;
}

static __attribute__((noinline))
int vproc_dev_pts_entry_count(void) {
    uint32_t ptys[VPROC_PTS_MAX_LIVE];
    return 3 + vproc_probe_live_ptys(ptys, VPROC_PTS_MAX_LIVE);
}

static __attribute__((noinline))
long vproc_dev_pts_fill_dents64(void *dirp, size_t count, int64_t pos, int64_t *out_idx) {
    const char **names = NULL;
    const uint8_t *types = NULL;
    int n_static = vproc_cg_dir_entries(VPROC_DEV_PTS_DIR, &names, &types);
    uint32_t ptys[VPROC_PTS_MAX_LIVE];
    int n_ptys = vproc_probe_live_ptys(ptys, VPROC_PTS_MAX_LIVE);
    int64_t n_total = (int64_t)(n_static + n_ptys);

    if (pos < 0 || pos >= n_total) {
        return 0;
    }

    size_t written = 0U;
    int64_t idx = pos;
    int need_space = 0;
    while (idx < n_total) {
        char num[16];
        const char *name;
        uint8_t dtype;
        uint64_t d_ino;
        if (idx < (int64_t)n_static) {
            name  = names[idx];
            dtype = types[idx];
            d_ino = vproc_cg_dir_entry_ino(VPROC_DEV_PTS_DIR, idx);
        } else {
            uint32_t pn = ptys[idx - (int64_t)n_static];
            size_t npos = 0U;
            buf_append_u64(num, sizeof(num) - 1U, &npos, (uint64_t)pn);
            num[npos] = '\0';
            name  = num;
            dtype = 2U; /* DT_CHR */
            d_ino = 0x70010000ULL + (uint64_t)pn;
        }
        size_t nlen = u_strlen(name);
        uint16_t reclen = (uint16_t)((19U + nlen + 1U + 7U) & ~7U);
        if (reclen > 128U || written + (size_t)reclen > count) {
            if (written == 0U) {
                need_space = 1;
            }
            break;
        }
        uint8_t rec[128];
        u_memset(rec, 0, reclen);
        int64_t d_off = idx + 1;
        u_memcpy(rec + 0U,  &d_ino,  8U);
        u_memcpy(rec + 8U,  &d_off,  8U);
        u_memcpy(rec + 16U, &reclen, 2U);
        rec[18] = dtype;
        u_memcpy(rec + 19U, name, nlen + 1U);
        u_memcpy((uint8_t *)dirp + written, rec, reclen);
        written += reclen;
        idx++;
    }

    if (written == 0U && need_space) {
        return -U_EINVAL;
    }
    *out_idx = idx;
    return (long)written;
}

#if defined(__x86_64__) || defined(__arm__)
static __attribute__((noinline))
long vproc_dev_pts_fill_dents(void *dirp, size_t count, int64_t pos, int64_t *out_idx) {
    const char **names = NULL;
    const uint8_t *types = NULL;
    int n_static = vproc_cg_dir_entries(VPROC_DEV_PTS_DIR, &names, &types);
    uint32_t ptys[VPROC_PTS_MAX_LIVE];
    int n_ptys = vproc_probe_live_ptys(ptys, VPROC_PTS_MAX_LIVE);
    int64_t n_total = (int64_t)(n_static + n_ptys);

    if (pos < 0 || pos >= n_total) {
        return 0;
    }

    const size_t align = sizeof(unsigned long);
    const size_t hdr_sz = 2U * sizeof(unsigned long) + sizeof(uint16_t);
    size_t written = 0U;
    int64_t idx = pos;
    int need_space = 0;

    while (idx < n_total) {
        char num[16];
        const char *name;
        uint8_t dtype;
        unsigned long o_ino;
        if (idx < (int64_t)n_static) {
            name  = names[idx];
            dtype = types[idx];
            o_ino = (unsigned long)vproc_cg_dir_entry_ino(VPROC_DEV_PTS_DIR, idx);
        } else {
            uint32_t pn = ptys[idx - (int64_t)n_static];
            size_t npos = 0U;
            buf_append_u64(num, sizeof(num) - 1U, &npos, (uint64_t)pn);
            num[npos] = '\0';
            name  = num;
            dtype = 2U; /* DT_CHR */
            o_ino = (unsigned long)(0x70010000UL + (unsigned long)pn);
        }
        size_t nlen = u_strlen(name);
        size_t rec_old = (hdr_sz + nlen + 2U + (align - 1U)) & ~(align - 1U);
        if (rec_old > 128U || written + rec_old > count) {
            if (written == 0U) {
                need_space = 1;
            }
            break;
        }
        uint8_t rec[128];
        u_memset(rec, 0, rec_old);
        unsigned long o_off = (unsigned long)(idx + 1);
        uint16_t      o_rec = (uint16_t)rec_old;
        u_memcpy(rec, &o_ino, sizeof(o_ino));
        u_memcpy(rec + sizeof(o_ino), &o_off, sizeof(o_off));
        u_memcpy(rec + 2U * sizeof(o_ino), &o_rec, sizeof(o_rec));
        u_memcpy(rec + hdr_sz, name, nlen);
        rec[rec_old - 1U] = dtype;
        u_memcpy((uint8_t *)dirp + written, rec, rec_old);
        written += rec_old;
        idx++;
    }

    if (written == 0U && need_space) {
        return -U_EINVAL;
    }
    *out_idx = idx;
    return (long)written;
}
#endif

static __attribute__((noinline)) void vproc_reap_stale_cg_dirs(void) {
    struct {
        int      fd;
        uint8_t  stale;
        uint64_t st_dev;
        uint64_t st_ino;
    } snap[VPROC_CG_DIR_SLOTS];
    int n_snap = 0;

    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
    for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
        if (g_vproc_cg_dirs[i].in_use) {
            snap[n_snap].fd     = g_vproc_cg_dirs[i].fd;
            snap[n_snap].stale  = 0U;
            snap[n_snap].st_dev = g_vproc_cg_dirs[i].st_dev;
            snap[n_snap].st_ino = g_vproc_cg_dirs[i].st_ino;
            n_snap++;
        }
    }
    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);

    int any_stale = 0;
    for (int i = 0; i < n_snap; i++) {
        vproc_stat_t st;
        if (snap[i].fd < 0 ||
            raw_syscall(U_NR_fstat, (long)snap[i].fd,
                        (long)(uintptr_t)&st, 0, 0, 0, 0) < 0 ||
            st.st_dev != snap[i].st_dev ||
            st.st_ino != snap[i].st_ino) {
            snap[i].stale = 1U;
            any_stale = 1;
        }
    }

    if (!any_stale) {
        return;
    }

    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
    for (int i = 0; i < n_snap; i++) {
        if (!snap[i].stale) {
            continue;
        }
        for (int j = 0; j < VPROC_CG_DIR_SLOTS; j++) {
            if (g_vproc_cg_dirs[j].in_use &&
                g_vproc_cg_dirs[j].fd == snap[i].fd &&
                g_vproc_cg_dirs[j].st_dev == snap[i].st_dev &&
                g_vproc_cg_dirs[j].st_ino == snap[i].st_ino) {
                g_vproc_cg_dirs[j].in_use = 0;
                if (g_vproc_cg_count > 0) {
                    g_vproc_cg_count--;
                }
                break;
            }
        }
    }
    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
}

static int vproc_find_cg_dir_slot(
    int           fd,
    vproc_kind_t *out_kind,
    int          *out_opath,
    int          *out_writable,
    int          *out_seekable,
    int64_t      *out_pos,
    uint64_t     *out_dev,
    uint64_t     *out_ino
) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VPROC) || g_vproc_cg_count <= 0 || fd < 0) {
        return -1;
    }
    vproc_stat_t st;
    if (raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)&st, 0, 0, 0, 0) < 0) {
        return -1;
    }
    int found = -1;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
    for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
        if (g_vproc_cg_dirs[i].in_use && g_vproc_cg_dirs[i].fd == fd) {
            if (g_vproc_cg_dirs[i].st_dev == st.st_dev &&
                g_vproc_cg_dirs[i].st_ino == st.st_ino) {
                found = i;
                if (out_kind)     *out_kind     = g_vproc_cg_dirs[i].kind;
                if (out_opath)    *out_opath    = g_vproc_cg_dirs[i].is_opath;
                if (out_writable) *out_writable = g_vproc_cg_dirs[i].is_writable;
                if (out_seekable) *out_seekable = g_vproc_cg_dirs[i].seekable;
                if (out_pos)      *out_pos      = g_vproc_cg_dirs[i].pos;
                if (out_dev)      *out_dev      = st.st_dev;
                if (out_ino)      *out_ino      = st.st_ino;
            } else {
                g_vproc_cg_dirs[i].in_use = 0;
                if (g_vproc_cg_count > 0) g_vproc_cg_count--;
            }
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
    return found;
}

int vproc_has_active_cg_dirs(void) {
    return (g_vproc_cg_count > 0 || (g_state.gpu_enabled & 12U) != 0U) ? 1 : 0;
}

int vproc_lookup_cg_dir_vpath(int dirfd, char *out_vpath, size_t out_sz) {
    if (!out_vpath || out_sz == 0U) {
        return -U_EINVAL;
    }
    if (vdrm_is_fd(dirfd)) {
        static const char k_rend[] = "/dev/dri/renderD128";
        if (sizeof(k_rend) > out_sz) return -U_ENAMETOOLONG;
        u_memcpy(out_vpath, k_rend, sizeof(k_rend));
        return 0;
    }
    vproc_kind_t kind = VPROC_NONE;
    if (vproc_find_cg_dir_slot(dirfd, &kind, NULL, NULL, NULL, NULL, NULL, NULL) < 0) {
        return -U_ENOENT;
    }
    const char *vp = vproc_cg_dir_vpath_str(kind);
    if (!vp) {
        return -U_ENOENT;
    }
    size_t len = u_strlen(vp);
    if (len + 1U > out_sz) {
        return -U_ENAMETOOLONG;
    }
    u_memcpy(out_vpath, vp, len + 1U);
    return 0;
}

long vproc_try_fstat(int fd, void *statbuf) {
    if (vdrm_is_fd(fd)) {
        return vdrm_try_fstat(fd, statbuf);
    }
    vproc_kind_t kind = VPROC_NONE;
    int slot = vproc_find_cg_dir_slot(fd, &kind, NULL, NULL, NULL, NULL, NULL, NULL);
    if (slot < 0) {
        return -U_ENOENT;
    }
    if (statbuf == NULL) {
        return -U_EFAULT;
    }
    if (kind == VPROC_DEV_FULL) {
        vproc_fill_dev_full_stat(statbuf);
        return 0;
    }
    if (kind == VPROC_PROC_STAT || kind == VPROC_SELF_FD_DIR) {
        return -U_ENOENT;
    }
    if (kind == VPROC_SELF_UID_MAP || kind == VPROC_SELF_GID_MAP ||
        kind == VPROC_SELF_SETGROUPS || kind == VPROC_OOM_SCORE_ADJ ||
        kind == VPROC_OOM_ADJ) {
        vproc_fill_stat(statbuf, 0x70000000ULL + (uint64_t)kind, 0, 0U);
        ((vproc_stat_t *)statbuf)->st_mode = U_S_IFREG | 0644U;
        return 0;
    }
    if (kind == VPROC_SELF_NS_FD) {
        uint8_t nidx = 0U;
        uint64_t nino = 0ULL;
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
        if (g_vproc_cg_dirs[slot].in_use && g_vproc_cg_dirs[slot].fd == fd) {
            nidx = g_vproc_cg_dirs[slot].ns_idx;
            nino = g_vproc_cg_dirs[slot].ns_ino;
        }
        u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
        vproc_fill_ns_stat(statbuf, (int)nidx, 0, 0U);
        if (nino != 0ULL) {
            ((vproc_stat_t *)statbuf)->st_ino = nino;
#if defined(__arm__)
            ((vproc_stat_t *)statbuf)->__st_ino = (uint32_t)nino;
#endif
        }
        return 0;
    }
    if (vproc_is_host_virtual_dir(kind)) {
        const char *vp = vproc_cg_dir_vpath_str(kind);
        if (vp && raw_syscall(U_NR_newfstatat, U_AT_FDCWD,
                              (long)(uintptr_t)vp,
                              (long)(uintptr_t)statbuf, 0, 0, 0) == 0) {
            return 0;
        }
    }
    vproc_fill_stat(statbuf, 0x70000000ULL + (uint64_t)kind, 1, 0U);
    return 0;
}

long vproc_try_fstatx(int fd, unsigned int mask, void *statxbuf) {
    if (vdrm_is_fd(fd)) {
        return vdrm_try_fstatx(fd, mask, statxbuf);
    }
    vproc_kind_t kind = VPROC_NONE;
    int slot = vproc_find_cg_dir_slot(fd, &kind, NULL, NULL, NULL, NULL, NULL, NULL);
    if (slot < 0) {
        return -U_ENOENT;
    }
    if (statxbuf == NULL) {
        return -U_EFAULT;
    }
    if (kind == VPROC_DEV_FULL) {
        vproc_fill_dev_full_statx(statxbuf, mask);
        return 0;
    }
    if (kind == VPROC_PROC_STAT || kind == VPROC_SELF_FD_DIR) {
        return -U_ENOENT;
    }
    if (kind == VPROC_SELF_UID_MAP || kind == VPROC_SELF_GID_MAP ||
        kind == VPROC_SELF_SETGROUPS || kind == VPROC_OOM_SCORE_ADJ ||
        kind == VPROC_OOM_ADJ) {
        vproc_fill_statx(statxbuf, mask, 0x70000000ULL + (uint64_t)kind, 0, 0U);
        ((u_statx_t *)statxbuf)->stx_mode = (uint16_t)(U_S_IFREG | 0644U);
        return 0;
    }
    if (kind == VPROC_SELF_NS_FD) {
        uint8_t nidx = 0U;
        uint64_t nino = 0ULL;
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
        if (g_vproc_cg_dirs[slot].in_use && g_vproc_cg_dirs[slot].fd == fd) {
            nidx = g_vproc_cg_dirs[slot].ns_idx;
            nino = g_vproc_cg_dirs[slot].ns_ino;
        }
        u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
        vproc_fill_ns_statx(statxbuf, mask, (int)nidx, 0, 0U);
        if (nino != 0ULL) {
            ((u_statx_t *)statxbuf)->stx_ino = nino;
        }
        return 0;
    }
    if (vproc_is_host_virtual_dir(kind)) {
        const char *vp = vproc_cg_dir_vpath_str(kind);
        if (vp && vproc_host_statx(vp, mask, statxbuf) == 0) {
            return 0;
        }
    }
    vproc_fill_statx(statxbuf, mask, 0x70000000ULL + (uint64_t)kind, 1, 0U);
    return 0;
}

/* =========================================================================
 * Virtual xattr (#9a) & statfs / fstatfs (#9b)
 * ========================================================================= */

#define VPROC_CGROUP2_SUPER_MAGIC 0x63677270U
#define VPROC_SYSFS_MAGIC         0x62656572U
#define VPROC_TMPFS_MAGIC         0x01021994U
#define VPROC_DEVPTS_SUPER_MAGIC  0x1cd1U
#define VPROC_STATFS_FLAGS        0x102eU

static vproc_kind_t vproc_classify_cgroup_slash(
    const char *vpath,
    int         trailing_slash,
    int        *out_has_slash
) {
    int has_slash = trailing_slash ? 1 : 0;
    vproc_kind_t kind = vproc_classify(vpath);
    if (kind == VPROC_NONE &&
        u_strncmp(vpath, "/sys/fs/cgroup/", 15U) == 0 &&
        !vproc_is_cgroup_bind_mounted(vpath)) {
        size_t vlen = u_strlen(vpath);
        if (vlen > 15U && vlen < 64U && vpath[vlen - 1U] == '/') {
            char trimmed[64];
            while (vlen > 1U && vpath[vlen - 1U] == '/') {
                vlen--;
            }
            u_memcpy(trimmed, vpath, vlen);
            trimmed[vlen] = '\0';
            kind = vproc_classify(trimmed);
            has_slash = 1;
        }
    }
    if (out_has_slash) {
        *out_has_slash = has_slash;
    }
    return kind;
}

int vproc_try_listxattr(const char *vpath, int trailing_slash,
                        long list_ptr, size_t size, long *out_ret) {
    (void)list_ptr;
    (void)size;
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VPROC) || !vpath || vpath[0] != '/' || !out_ret) {
        return 0;
    }
    char vmnt_alias[256];
    if (vmnt_has_vproc_mounts()) {
        vpath = vmnt_vproc_alias(vpath, vmnt_alias, sizeof(vmnt_alias));
    }
    int has_slash = 0;
    vproc_kind_t kind = vproc_classify_cgroup_slash(vpath, trailing_slash, &has_slash);
    if (!vproc_is_cgroup_dir(kind) && !vproc_is_cgroup_file(kind) &&
        !vproc_is_gpu_dir(kind) && kind != VPROC_GPU_EGL_JSON && kind != VPROC_GPU_VK_JSON) {
        return 0;
    }
    if (has_slash && (vproc_is_cgroup_file(kind) || kind == VPROC_GPU_EGL_JSON || kind == VPROC_GPU_VK_JSON)) {
        *out_ret = -U_ENOTDIR;
        return 1;
    }
    *out_ret = 0;
    return 1;
}

int vproc_try_getxattr(const char *vpath, int trailing_slash,
                       const char *name, long *out_ret) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VPROC) || !vpath || vpath[0] != '/' || !out_ret) {
        return 0;
    }
    char vmnt_alias[256];
    if (vmnt_has_vproc_mounts()) {
        vpath = vmnt_vproc_alias(vpath, vmnt_alias, sizeof(vmnt_alias));
    }
    int has_slash = 0;
    vproc_kind_t kind = vproc_classify_cgroup_slash(vpath, trailing_slash, &has_slash);
    if (!vproc_is_cgroup_dir(kind) && !vproc_is_cgroup_file(kind) &&
        !vproc_is_gpu_dir(kind) && kind != VPROC_GPU_EGL_JSON && kind != VPROC_GPU_VK_JSON) {
        return 0;
    }
    if (has_slash && (vproc_is_cgroup_file(kind) || kind == VPROC_GPU_EGL_JSON || kind == VPROC_GPU_VK_JSON)) {
        *out_ret = -U_ENOTDIR;
        return 1;
    }
    if (!name) {
        *out_ret = -U_EFAULT;
        return 1;
    }
    *out_ret = -U_ENODATA;
    return 1;
}

int vproc_try_flistxattr(int fd, long list_ptr, size_t size, long *out_ret) {
    (void)list_ptr;
    (void)size;
    if (!out_ret) {
        return 0;
    }
    vproc_kind_t kind = VPROC_NONE;
    int is_opath = 0;
    if (vproc_find_cg_dir_slot(fd, &kind, &is_opath, NULL, NULL, NULL, NULL, NULL) < 0) {
        return 0;
    }
    if (!vproc_is_virtual_dir(kind)) {
        return 0;
    }
    *out_ret = is_opath ? -U_EBADF : 0L;
    return 1;
}

int vproc_try_fgetxattr(int fd, const char *name, long *out_ret) {
    if (!out_ret) {
        return 0;
    }
    vproc_kind_t kind = VPROC_NONE;
    int is_opath = 0;
    if (vproc_find_cg_dir_slot(fd, &kind, &is_opath, NULL, NULL, NULL, NULL, NULL) < 0) {
        return 0;
    }
    if (!vproc_is_virtual_dir(kind)) {
        return 0;
    }
    if (is_opath) {
        *out_ret = -U_EBADF;
    } else if (!name) {
        *out_ret = -U_EFAULT;
    } else {
        *out_ret = -U_ENODATA;
    }
    return 1;
}

static __attribute__((noinline))
long vproc_fill_statfs(void *buf, size_t buf_sz, int is_arm32,
                       uint32_t magic, uint32_t flags) {
    if (buf == NULL) {
        return -U_EFAULT;
    }
#if defined(__arm__)
    if (is_arm32) {
        u_statfs32_t sf32;
        u_memset(&sf32, 0, sizeof(sf32));
        sf32.f_type    = magic;
        sf32.f_bsize   = 4096U;
        sf32.f_namelen = 255U;
        sf32.f_frsize  = 4096U;
        sf32.f_flags   = flags;
        u_memcpy(buf, &sf32, sizeof(sf32));
        return 0;
    }
    if (buf_sz != sizeof(u_statfs_t)) {
        return -U_EINVAL;
    }
    u_statfs_t sf;
    u_memset(&sf, 0, sizeof(sf));
    sf.f_type    = magic;
    sf.f_bsize   = 4096U;
    sf.f_namelen = 255U;
    sf.f_frsize  = 4096U;
    sf.f_flags   = flags;
    u_memcpy(buf, &sf, sizeof(sf));
    return 0;
#else
    (void)buf_sz;
    (void)is_arm32;
    u_statfs_t sf;
    u_memset(&sf, 0, sizeof(sf));
    sf.f_type    = (long)magic;
    sf.f_bsize   = 4096L;
    sf.f_namelen = 255L;
    sf.f_frsize  = 4096L;
    sf.f_flags   = (long)flags;
    u_memcpy(buf, &sf, sizeof(sf));
    return 0;
#endif
}

static long vproc_host_statfs(const char *path, void *buf, size_t buf_sz, int is_arm32) {
#if defined(__arm__)
    if (is_arm32) {
        return raw_syscall(U_NR_statfs, (long)(uintptr_t)path,
                           (long)(uintptr_t)buf, 0, 0, 0, 0);
    }
    return raw_syscall(U_NR_statfs64, (long)(uintptr_t)path,
                       (long)buf_sz, (long)(uintptr_t)buf, 0, 0, 0);
#else
    (void)buf_sz;
    (void)is_arm32;
    return raw_syscall(U_NR_statfs, (long)(uintptr_t)path,
                       (long)(uintptr_t)buf, 0, 0, 0, 0);
#endif
}

static uint32_t vproc_host_vdir_magic(vproc_kind_t kind) {
    if (kind == VPROC_DEV_DIR) {
        return VPROC_TMPFS_MAGIC;
    }
    if (kind == VPROC_DEV_PTS_DIR) {
        return VPROC_DEVPTS_SUPER_MAGIC;
    }
    return VPROC_SYSFS_MAGIC;
}

int vproc_try_statfs(const char *vpath, int trailing_slash, void *buf,
                     size_t buf_sz, int is_arm32, long *out_ret) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VPROC) || !vpath || vpath[0] != '/' || !out_ret) {
        return 0;
    }
    char vmnt_alias[256];
    if (vmnt_has_vproc_mounts()) {
        vpath = vmnt_vproc_alias(vpath, vmnt_alias, sizeof(vmnt_alias));
    }
    int has_slash = 0;
    vproc_kind_t kind = vproc_classify_cgroup_slash(vpath, trailing_slash, &has_slash);
    if (vproc_is_cgroup_dir(kind) || vproc_is_cgroup_file(kind)) {
        if (has_slash && vproc_is_cgroup_file(kind)) {
            *out_ret = -U_ENOTDIR;
            return 1;
        }
        *out_ret = vproc_fill_statfs(buf, buf_sz, is_arm32,
                                     VPROC_CGROUP2_SUPER_MAGIC, VPROC_STATFS_FLAGS);
        return 1;
    }
    if (vproc_is_host_virtual_dir(kind)) {
        long hr = vproc_host_statfs(vpath, buf, buf_sz, is_arm32);
        if (hr == 0 || !vproc_host_vdir_should_fallback(kind, hr)) {
            *out_ret = hr;
            return 1;
        }
        *out_ret = vproc_fill_statfs(buf, buf_sz, is_arm32,
                                     vproc_host_vdir_magic(kind), VPROC_STATFS_FLAGS);
        return 1;
    }
    return 0;
}

int vproc_try_fstatfs(int fd, void *buf, size_t buf_sz, int is_arm32, long *out_ret) {
    if (!out_ret) {
        return 0;
    }
    vproc_kind_t kind = VPROC_NONE;
    if (vproc_find_cg_dir_slot(fd, &kind, NULL, NULL, NULL, NULL, NULL, NULL) < 0) {
        return 0;
    }
    if (vproc_is_cgroup_dir(kind)) {
        *out_ret = vproc_fill_statfs(buf, buf_sz, is_arm32,
                                     VPROC_CGROUP2_SUPER_MAGIC, VPROC_STATFS_FLAGS);
        return 1;
    }
    if (vproc_is_gpu_dir(kind)) {
        *out_ret = vproc_fill_statfs(buf, buf_sz, is_arm32,
                                     VPROC_TMPFS_MAGIC, VPROC_STATFS_FLAGS);
        return 1;
    }
    if (vproc_is_host_virtual_dir(kind)) {
        const char *vp = vproc_cg_dir_vpath_str(kind);
        if (vp) {
            long hr = vproc_host_statfs(vp, buf, buf_sz, is_arm32);
            if (hr == 0 || hr == -U_EFAULT || hr == -U_EINVAL) {
                *out_ret = hr;
                return 1;
            }
        }
        *out_ret = vproc_fill_statfs(buf, buf_sz, is_arm32,
                                     vproc_host_vdir_magic(kind), VPROC_STATFS_FLAGS);
        return 1;
    }
    return 0;
}

static int vproc_is_dev_shm_vpath(const char *vpath) {
    if (!vpath || u_strncmp(vpath, "/dev/shm", 8U) != 0) {
        return 0;
    }
    return (vpath[8] == '\0' || vpath[8] == '/') ? 1 : 0;
}

static void vproc_patch_statfs_magic(void *buf, size_t buf_sz, int is_arm32, uint32_t magic) {
    if (!buf) {
        return;
    }
#if defined(__arm__)
    if (is_arm32) {
        if (buf_sz < sizeof(u_statfs32_t)) {
            return;
        }
        u_statfs32_t sf32;
        u_memcpy(&sf32, buf, sizeof(sf32));
        sf32.f_type = magic;
        u_memcpy(buf, &sf32, sizeof(sf32));
        return;
    }
    if (buf_sz < sizeof(u_statfs_t)) {
        return;
    }
    u_statfs_t sf;
    u_memcpy(&sf, buf, sizeof(sf));
    sf.f_type = magic;
    u_memcpy(buf, &sf, sizeof(sf));
#else
    (void)is_arm32;
    if (buf_sz < sizeof(u_statfs_t)) {
        return;
    }
    u_statfs_t sf;
    u_memcpy(&sf, buf, sizeof(sf));
    sf.f_type = (long)magic;
    u_memcpy(buf, &sf, sizeof(sf));
#endif
}

__attribute__((noinline))
void vproc_patch_dev_shm_statfs(const char *vpath, void *buf, size_t buf_sz, int is_arm32) {
    if (vproc_is_dev_shm_vpath(vpath)) {
        vproc_patch_statfs_magic(buf, buf_sz, is_arm32, VPROC_TMPFS_MAGIC);
    }
}

static volatile uint32_t s_vproc_devshm_ino_state = 0U; /* 0=unloaded, 1=initing, 2=loaded, 3=none */
static uint64_t          s_vproc_devshm_dev       = 0ULL;
static uint64_t          s_vproc_devshm_ino       = 0ULL;

static int vproc_is_dev_shm_host_path(const char *hpath) {
    if (!hpath || hpath[0] != '/') {
        return 0;
    }
    size_t hlen = u_strlen(hpath);
    while (hlen > 1U && hpath[hlen - 1U] == '/') {
        hlen--;
    }
    uint32_t mc = g_state.cfg.mount_count;
    if (mc > ULEXEC_MAX_MOUNTS) {
        mc = ULEXEC_MAX_MOUNTS;
    }
    for (uint32_t i = 0U; i < mc; i++) {
        const ulexec_mount_t *m = &g_state.cfg.mounts[i];
        if (m->src[0] != '/' || !vproc_is_dev_shm_vpath(m->dst) ||
            (m->dst[8] != '\0' && !(m->dst[8] == '/' && m->dst[9] == '\0'))) {
            continue;
        }
        size_t slen = u_strlen(m->src);
        while (slen > 1U && m->src[slen - 1U] == '/') {
            slen--;
        }
        if (slen > 1U && hlen >= slen &&
            u_memcmp(hpath, m->src, slen) == 0 &&
            (hlen == slen || hpath[slen] == '/')) {
            return 1;
        }
    }
    return 0;
}

static int vproc_is_dev_shm_host_ino(uint64_t dev, uint64_t ino) {
    uint32_t st = u_atomic_load32_acq(&s_vproc_devshm_ino_state);
    if (st == 0U) {
        if (u_atomic_cas32(&s_vproc_devshm_ino_state, 0U, 1U) == 0U) {
            uint32_t found = 3U;
            uint32_t mc = g_state.cfg.mount_count;
            if (mc > ULEXEC_MAX_MOUNTS) {
                mc = ULEXEC_MAX_MOUNTS;
            }
            for (uint32_t i = 0U; i < mc; i++) {
                const ulexec_mount_t *m = &g_state.cfg.mounts[i];
                if (u_strcmp(m->dst, "/dev/shm") == 0 && m->src[0] == '/') {
                    vproc_stat_t dst;
                    if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD,
                                    (long)(uintptr_t)m->src,
                                    (long)(uintptr_t)&dst, 0, 0, 0) == 0 &&
                        (dst.st_mode & U_S_IFMT) == U_S_IFDIR) {
                        s_vproc_devshm_dev = dst.st_dev;
                        s_vproc_devshm_ino = dst.st_ino;
                        found = 2U;
                    }
                    break;
                }
            }
            u_atomic_store32_rel(&s_vproc_devshm_ino_state, found);
            st = found;
        } else {
            for (int spin = 0; spin < 10000; spin++) {
                st = u_atomic_load32_acq(&s_vproc_devshm_ino_state);
                if (st >= 2U) {
                    break;
                }
                u_cpu_yield();
            }
        }
    } else if (st == 1U) {
        for (int spin = 0; spin < 10000; spin++) {
            st = u_atomic_load32_acq(&s_vproc_devshm_ino_state);
            if (st >= 2U) {
                break;
            }
            u_cpu_yield();
        }
    }
    return (st == 2U &&
            dev == s_vproc_devshm_dev && ino == s_vproc_devshm_ino) ? 1 : 0;
}

__attribute__((noinline))
void vproc_patch_dev_shm_fstatfs(int fd, void *buf, size_t buf_sz, int is_arm32) {
    if (fd < 0 || !buf) {
        return;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return;
    }
    char pfd[48];
    u_memcpy(pfd, "/proc/self/fd/", 14U);
    u_fmt_int(fd, pfd + 14, sizeof(pfd) - 14U);

    long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)pfd,
                         (long)(uintptr_t)sc->path_a,
                         (long)(sizeof(sc->path_a) - 1U), 0, 0);
    if (n > 0 && sc->path_a[0] == '/') {
        size_t len = (size_t)n;
        if (len > 10U && u_memcmp(sc->path_a + len - 10U, " (deleted)", 10U) == 0) {
            len -= 10U;
        }
        sc->path_a[len] = '\0';
        if (vfs_host_to_virtual(sc->path_a, sc->path_b, sizeof(sc->path_b)) == 0) {
            int vp = vmnt_has_mounts()
                     ? vmnt_patch_statfs(sc->path_b, buf, buf_sz, is_arm32)
                     : 0;
            if (!vp && vproc_is_dev_shm_vpath(sc->path_b)) {
                vproc_patch_statfs_magic(buf, buf_sz, is_arm32, VPROC_TMPFS_MAGIC);
            }
            ulexec_release_scratch(sc);
            return;
        }
        if (vproc_is_dev_shm_host_path(sc->path_a)) {
            vproc_patch_statfs_magic(buf, buf_sz, is_arm32, VPROC_TMPFS_MAGIC);
            ulexec_release_scratch(sc);
            return;
        }
    }
    vproc_stat_t fst;
    if (raw_syscall(U_NR_fstat, (long)fd, (long)(uintptr_t)&fst, 0, 0, 0, 0) == 0 &&
        vproc_is_dev_shm_host_ino(fst.st_dev, fst.st_ino)) {
        vproc_patch_statfs_magic(buf, buf_sz, is_arm32, VPROC_TMPFS_MAGIC);
    }
    ulexec_release_scratch(sc);
}

static int parse_u32_tok(const char **pp, const char *end, uint32_t *out) {
    const char *p = *pp;
    while (p < end && (*p == ' ' || *p == '\t')) {
        p++;
    }
    if (p >= end || *p < '0' || *p > '9') {
        return -1;
    }
    uint64_t v = 0ULL;
    while (p < end && *p >= '0' && *p <= '9') {
        v = v * 10ULL + (uint64_t)(*p - '0');
        if (v > 0xffffffffULL) {
            return -1;
        }
        p++;
    }
    *out = (uint32_t)v;
    *pp = p;
    return 0;
}

/* Fault-safe guest memory copy via non-blocking pipe2 (standalone for unit tests). */
static __attribute__((noinline)) int vproc_safe_copy_from_user(
    void     *dst,
    uintptr_t src_addr,
    size_t    len
) {
    if (len == 0U) {
        return 0;
    }
    if (src_addr == 0U || src_addr + len < src_addr) {
        return -U_EFAULT;
    }
    int pfd[2] = { -1, -1 };
    long pr = raw_syscall(U_NR_pipe2, (long)(uintptr_t)pfd,
                          U_O_CLOEXEC | U_O_NONBLOCK, 0, 0, 0, 0);
    if (pr < 0) {
        return (int)pr;
    }
    uint8_t *out = (uint8_t *)dst;
    size_t off = 0U;
    int err = 0;
    while (off < len) {
        size_t chunk = len - off;
        if (chunk > 4096U) {
            chunk = 4096U;
        }
        long w;
        do {
            w = raw_syscall(U_NR_write, (long)pfd[1],
                            (long)(src_addr + off), (long)chunk, 0, 0, 0);
        } while (w == -U_EINTR);
        if (w <= 0) {
            err = (w < 0) ? (int)w : -U_EFAULT;
            break;
        }
        size_t got = 0U;
        while (got < (size_t)w) {
            long r = raw_syscall(U_NR_read, (long)pfd[0],
                                 (long)(uintptr_t)(out + off + got),
                                 (long)((size_t)w - got), 0, 0, 0);
            if (r == -U_EINTR) {
                continue;
            }
            if (r <= 0) {
                err = (r < 0) ? (int)r : -U_EFAULT;
                break;
            }
            got += (size_t)r;
        }
        if (err < 0) {
            break;
        }
        off += (size_t)w;
    }
    raw_syscall(U_NR_close, (long)pfd[0], 0, 0, 0, 0, 0);
    raw_syscall(U_NR_close, (long)pfd[1], 0, 0, 0, 0, 0);
    return err;
}

static __attribute__((noinline)) long vproc_write_id_map(int is_gid, const char *src, size_t len) {
    if (!(g_state.virt_ns_mask & U_CLONE_NEWUSER)) {
        return -U_EPERM;
    }
    if (is_gid ? g_state.virt_gid_map_set : g_state.virt_uid_map_set) {
        return -U_EPERM; /* Linux uid_map/gid_map is write-once per user namespace */
    }
    if (len == 0U || len > 4096U) {
        return -U_EINVAL;
    }

    char copy[512];
    size_t clen = (len < sizeof(copy)) ? len : (sizeof(copy) - 1U);
    if (clen > 0U && vproc_safe_copy_from_user(copy, (uintptr_t)src, clen) < 0) {
        return -U_EFAULT;
    }
    copy[clen] = '\0';

    uint32_t saved_in = 0U, saved_out = 0U, saved_len = 0U;
    int have_entry = 0;
    int matched_cur = 0;
    uint32_t cur_e = is_gid ? g_state.virt_egid : g_state.virt_euid;

    /* Snapshot current IDs to remap consistently across all lines. */
    uint32_t orig_ids[4];
    uint32_t new_ids[4];
    if (is_gid) {
        orig_ids[0] = g_state.virt_gid;   orig_ids[1] = g_state.virt_egid;
        orig_ids[2] = g_state.virt_sgid;  orig_ids[3] = g_state.virt_fsgid;
    } else {
        orig_ids[0] = g_state.virt_uid;   orig_ids[1] = g_state.virt_euid;
        orig_ids[2] = g_state.virt_suid;  orig_ids[3] = g_state.virt_fsuid;
    }
    for (int i = 0; i < 4; i++) {
        new_ids[i] = orig_ids[i];
    }

    const char *p = copy;
    const char *end = copy + clen;
    while (p < end) {
        const char *eol = p;
        while (eol < end && *eol != '\n') {
            eol++;
        }
        const char *lp = p;
        while (lp < eol && (*lp == ' ' || *lp == '\t' || *lp == '\r')) {
            lp++;
        }
        if (lp < eol) {
            uint32_t id_in = 0U, id_out = 0U, id_len = 0U;
            if (parse_u32_tok(&lp, eol, &id_in) < 0 ||
                parse_u32_tok(&lp, eol, &id_out) < 0 ||
                parse_u32_tok(&lp, eol, &id_len) < 0 ||
                id_len == 0U ||
                (uint64_t)id_in + (uint64_t)id_len - 1ULL > 0xffffffffULL ||
                (uint64_t)id_out + (uint64_t)id_len - 1ULL > 0xffffffffULL) {
                return -U_EINVAL;
            }
            while (lp < eol && (*lp == ' ' || *lp == '\t' || *lp == '\r')) {
                lp++;
            }
            if (lp != eol) {
                return -U_EINVAL;
            }
            if (!have_entry || (!matched_cur && cur_e >= id_out && (cur_e - id_out) < id_len)) {
                saved_in  = id_in;
                saved_out = id_out;
                saved_len = id_len;
                have_entry = 1;
                if (cur_e >= id_out && (cur_e - id_out) < id_len) {
                    matched_cur = 1;
                }
            }
            for (int i = 0; i < 4; i++) {
                if (orig_ids[i] >= id_out && (orig_ids[i] - id_out) < id_len) {
                    new_ids[i] = id_in + (orig_ids[i] - id_out);
                }
            }
        }
        p = (eol < end) ? (eol + 1) : end;
    }

    if (!have_entry) {
        return -U_EINVAL;
    }

    if (is_gid) {
        g_state.virt_gid_map_in  = saved_in;
        g_state.virt_gid_map_out = saved_out;
        g_state.virt_gid_map_len = saved_len;
        g_state.virt_gid_map_set = 1U;
        g_state.virt_gid   = new_ids[0];
        g_state.virt_egid  = new_ids[1];
        g_state.virt_sgid  = new_ids[2];
        g_state.virt_fsgid = new_ids[3];
    } else {
        g_state.virt_uid_map_in  = saved_in;
        g_state.virt_uid_map_out = saved_out;
        g_state.virt_uid_map_len = saved_len;
        g_state.virt_uid_map_set = 1U;
        g_state.virt_uid   = new_ids[0];
        g_state.virt_euid  = new_ids[1];
        g_state.virt_suid  = new_ids[2];
        g_state.virt_fsuid = new_ids[3];
    }
    return (long)len;
}

int vproc_is_dev_full_fd(int fd) {
    vproc_kind_t kind = VPROC_NONE;
    if (vproc_find_cg_dir_slot(fd, &kind, NULL, NULL, NULL, NULL, NULL, NULL) < 0) {
        return 0;
    }
    return (kind == VPROC_DEV_FULL) ? 1 : 0;
}

int vproc_is_write_intercept_fd(int fd) {
    vproc_kind_t kind = VPROC_NONE;
    if (vproc_find_cg_dir_slot(fd, &kind, NULL, NULL, NULL, NULL, NULL, NULL) < 0) {
        return 0;
    }
    return (kind == VPROC_DEV_FULL ||
            kind == VPROC_SELF_UID_MAP ||
            kind == VPROC_SELF_GID_MAP ||
            kind == VPROC_SELF_SETGROUPS ||
            kind == VPROC_OOM_SCORE_ADJ ||
            kind == VPROC_OOM_ADJ) ? 1 : 0;
}

__attribute__((noinline)) long vproc_dup_dev_full_fd(int oldfd, long min_fd, int cloexec) {
    if (min_fd < 0L || (int64_t)min_fd > 0x7fffffffLL) {
        return -U_EINVAL;
    }
    vproc_kind_t kind = VPROC_NONE;
    int is_opath = 0;
    int is_writable = 0;
    int slot = vproc_find_cg_dir_slot(oldfd, &kind, &is_opath, &is_writable,
                                      NULL, NULL, NULL, NULL);
    long fcmd = cloexec ? U_F_DUPFD_CLOEXEC : U_F_DUPFD;
    if (slot < 0 || kind != VPROC_DEV_FULL) {
        if (min_fd == 0L && !cloexec) {
            return raw_syscall(U_NR_dup, (long)oldfd, 0, 0, 0, 0, 0);
        }
        return raw_syscall(U_NR_fcntl, (long)oldfd, fcmd, min_fd, 0, 0, 0);
    }

    if (g_state.virt_nofile_active) {
        long probe = raw_syscall(U_NR_fcntl, (long)oldfd, fcmd, min_fd, 0, 0, 0);
        if (probe < 0) {
            return probe;
        }
        if ((uint64_t)probe >= g_state.virt_nofile_cur) {
            raw_syscall(U_NR_close, probe, 0, 0, 0, 0, 0);
            return -U_EMFILE;
        }
        if (ulexec_is_cg_fd((int)probe)) {
            return vproc_register_tracked_fd(probe, VPROC_DEV_FULL, is_opath, is_writable, 0);
        }
        raw_syscall(U_NR_close, probe, 0, 0, 0, 0, 0);
    }

    long nfd = -U_EMFILE;
    for (int attempt = 0; attempt < 2 && nfd < 0; attempt++) {
        if (attempt > 0) {
            vproc_reap_stale_cg_dirs();
        }
        if (g_state.fd_band_high && min_fd <= (long)ULEXEC_CG_LO_END) {
            long start = (min_fd > (long)ULEXEC_CG_LO_BASE) ? min_fd : (long)ULEXEC_CG_LO_BASE;
            long rfd = raw_syscall(U_NR_fcntl, (long)oldfd, fcmd, start, 0, 0, 0);
            if (rfd >= start && rfd <= (long)ULEXEC_CG_LO_END) {
                nfd = rfd;
            } else if (rfd >= 0) {
                raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
            } else if (rfd == -U_EBADF || rfd == -U_EINVAL) {
                return rfd;
            }
        }
        if (nfd < 0 && min_fd <= (long)ULEXEC_CG_FD_END) {
            long start = (min_fd > (long)ULEXEC_CG_FD_BASE) ? min_fd : (long)ULEXEC_CG_FD_BASE;
            long rfd = raw_syscall(U_NR_fcntl, (long)oldfd, fcmd, start, 0, 0, 0);
            if (rfd >= start && rfd <= (long)ULEXEC_CG_FD_END) {
                nfd = rfd;
            } else if (rfd >= 0) {
                raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
            } else if (rfd == -U_EBADF || rfd == -U_EINVAL) {
                return rfd;
            }
        }
    }
    if (nfd < 0) {
        if (min_fd == 0L && !cloexec) {
            nfd = raw_syscall(U_NR_dup, (long)oldfd, 0, 0, 0, 0, 0);
        } else {
            nfd = raw_syscall(U_NR_fcntl, (long)oldfd, fcmd, min_fd, 0, 0, 0);
        }
        if (nfd < 0) {
            return nfd;
        }
        if (g_state.virt_nofile_active && (uint64_t)nfd >= g_state.virt_nofile_cur) {
            raw_syscall(U_NR_close, nfd, 0, 0, 0, 0, 0);
            return -U_EMFILE;
        }
    }
    return vproc_register_tracked_fd(nfd, VPROC_DEV_FULL, is_opath, is_writable, 0);
}

long vproc_try_setns(int fd, int nstype) {
    static const uint32_t k_ns_flags[9] = {
        (uint32_t)U_CLONE_NEWUSER,
        (uint32_t)U_CLONE_NEWPID,
        (uint32_t)U_CLONE_NEWPID,
        (uint32_t)U_CLONE_NEWNET,
        (uint32_t)U_CLONE_NEWNS,
        (uint32_t)U_CLONE_NEWIPC,
        (uint32_t)U_CLONE_NEWUTS,
        (uint32_t)U_CLONE_NEWCGROUP,
        (uint32_t)U_CLONE_NEWTIME,
    };
    vproc_kind_t kind = VPROC_NONE;
    int slot = vproc_find_cg_dir_slot(fd, &kind, NULL, NULL, NULL, NULL, NULL, NULL);
    if (slot < 0 || kind != VPROC_SELF_NS_FD) {
        return -U_ENOENT;
    }
    uint8_t nidx = 0U;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
    if (g_vproc_cg_dirs[slot].in_use && g_vproc_cg_dirs[slot].fd == fd) {
        nidx = g_vproc_cg_dirs[slot].ns_idx;
    }
    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
    if (nidx >= 9U) {
        return -U_EINVAL;
    }
    uint32_t fd_flag = k_ns_flags[nidx];
    if (nstype != 0 && (uint32_t)nstype != fd_flag) {
        return -U_EINVAL;
    }
    sigsys_apply_virt_ns((unsigned long)fd_flag, 0);
    return 0;
}

static __attribute__((noinline)) long vproc_apply_oom_clamp_write(
    uint32_t oom_pid, uint32_t oom_tid, int is_legacy, const char *raw_in, size_t sl
) {
    char raw[48];
    if (sl >= sizeof(raw)) {
        sl = sizeof(raw) - 1U;
    }
    if (sl > 0U) {
        if (vproc_safe_copy_from_user(raw, (uintptr_t)raw_in, sl) < 0) {
            return -U_EFAULT;
        }
    }
    raw[sl] = '\0';
    const char *p = raw;
    while (*p == ' ' || *p == '\t') p++;
    int neg = 0;
    if (*p == '-') {
        neg = 1;
        p++;
    } else if (*p == '+') {
        p++;
    }
    if (*p < '0' || *p > '9') {
        return -U_EINVAL;
    }
    int64_t val = 0;
    while (*p >= '0' && *p <= '9') {
        if (val < 1000000LL) {
            val = val * 10LL + (int64_t)(*p - '0');
        }
        p++;
    }
    while (*p == ' ' || *p == '\t' || *p == '\n' || *p == '\r') p++;
    if (*p != '\0') {
        return -U_EINVAL;
    }
    if (neg) val = -val;
    if (is_legacy) {
        if (val < -17LL || val > 15LL) return -U_EINVAL;
        int64_t min_leg = ((int64_t)g_state.lmkd_min_oom_adj * 15LL + 999LL) / 1000LL;
        if (min_leg > 15LL) min_leg = 15LL;
        if (g_state.lmkd_min_oom_adj >= 0 && val < min_leg) {
            val = min_leg;
        }
    } else {
        if (val < -1000LL || val > 1000LL) return -U_EINVAL;
        if (g_state.lmkd_min_oom_adj >= 0 && val < (int64_t)g_state.lmkd_min_oom_adj) {
            val = (int64_t)g_state.lmkd_min_oom_adj;
        }
    }
    char hpath[96];
    vproc_build_oom_host_path(oom_pid, oom_tid, is_legacy, hpath, sizeof(hpath));
    long hfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)hpath,
                           U_O_WRONLY | U_O_CLOEXEC, 0, 0, 0);
    if (hfd < 0) {
        return hfd;
    }
    char out[32];
    u_fmt_int((int)val, out, sizeof(out));
    size_t olen = u_strlen(out);
    long wr = raw_syscall(U_NR_write, hfd, (long)(uintptr_t)out, (long)olen, 0, 0, 0);
    raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
    return (wr < 0) ? wr : 0;
}

long vproc_try_write(int fd, long buf, long len) {
    vproc_kind_t kind = VPROC_NONE;
    int is_opath = 0;
    int is_writable = 0;
    int slot = vproc_find_cg_dir_slot(fd, &kind, &is_opath, &is_writable,
                                      NULL, NULL, NULL, NULL);
    if (slot < 0) {
        return -U_ENOENT;
    }
    if (kind != VPROC_DEV_FULL &&
        kind != VPROC_SELF_UID_MAP &&
        kind != VPROC_SELF_GID_MAP &&
        kind != VPROC_SELF_SETGROUPS &&
        kind != VPROC_OOM_SCORE_ADJ &&
        kind != VPROC_OOM_ADJ) {
        return -U_ENOENT;
    }
    if (is_opath || !is_writable) {
        return -U_EBADF;
    }
    if (buf == 0 && len > 0) {
        return -U_EFAULT;
    }
    if (kind == VPROC_DEV_FULL) {
        return -U_ENOSPC;
    }
    if (len < 0) {
        return -U_EINVAL;
    }
    if (kind == VPROC_OOM_SCORE_ADJ || kind == VPROC_OOM_ADJ) {
        uint32_t oom_pid = 0U, oom_tid = 0U;
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
        if (g_vproc_cg_dirs[slot].in_use && g_vproc_cg_dirs[slot].fd == fd) {
            oom_pid = g_vproc_cg_dirs[slot].oom_pid;
            oom_tid = g_vproc_cg_dirs[slot].oom_tid;
        }
        u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
        long r = vproc_apply_oom_clamp_write(oom_pid, oom_tid,
                                             (kind == VPROC_OOM_ADJ) ? 1 : 0,
                                             (const char *)(uintptr_t)buf, (size_t)len);
        return (r < 0) ? r : len;
    }
    if (kind == VPROC_SELF_SETGROUPS) {
        char sg[32];
        size_t sl = ((size_t)len < sizeof(sg) - 1U) ? (size_t)len : (sizeof(sg) - 1U);
        if (sl > 0U) {
            if (vproc_safe_copy_from_user(sg, (uintptr_t)buf, sl) < 0) {
                return -U_EFAULT;
            }
        }
        while (sl > 0U && (sg[sl - 1U] == '\n' || sg[sl - 1U] == '\r' ||
                           sg[sl - 1U] == ' '  || sg[sl - 1U] == '\t')) {
            sl--;
        }
        sg[sl] = '\0';
        if (u_strcmp(sg, "deny") == 0) {
            if (g_state.virt_gid_map_set) {
                return -U_EPERM;
            }
            g_state.virt_setgroups_deny = 1U;
            return len;
        }
        if (u_strcmp(sg, "allow") == 0) {
            if (g_state.virt_setgroups_deny) {
                return -U_EPERM;
            }
            return len;
        }
        return -U_EINVAL;
    }
    return vproc_write_id_map((kind == VPROC_SELF_GID_MAP) ? 1 : 0,
                              (const char *)(uintptr_t)buf, (size_t)len);
}

long vproc_try_getdents64(int fd, void *dirp, size_t count) {
    vproc_kind_t kind = VPROC_NONE;
    int is_opath = 0;
    int seekable = 0;
    int64_t pos = 0;
    uint64_t dev = 0ULL;
    uint64_t ino = 0ULL;
    int slot = vproc_find_cg_dir_slot(fd, &kind, &is_opath, NULL, &seekable, &pos, &dev, &ino);
    if (slot < 0) {
        return -U_ENOENT;
    }
    if (is_opath) {
        return -U_EBADF;
    }
    if (kind == VPROC_DEV_FULL || kind == VPROC_PROC_STAT ||
        kind == VPROC_SELF_UID_MAP || kind == VPROC_SELF_GID_MAP ||
        kind == VPROC_SELF_SETGROUPS || kind == VPROC_SELF_NS_FD ||
        kind == VPROC_OOM_SCORE_ADJ || kind == VPROC_OOM_ADJ) {
        return -U_ENOTDIR;
    }
    if (!dirp) {
        return -U_EFAULT;
    }
    if (kind == VPROC_SELF_FD_DIR) {
        for (;;) {
            long n = raw_syscall(U_NR_getdents64, (long)fd,
                                 (long)(uintptr_t)dirp, (long)count, 0, 0, 0);
            if (n <= 0) {
                return n;
            }
            uint8_t *buf = (uint8_t *)dirp;
            size_t off = 0U;
            size_t out_off = 0U;
            while (off + 19U <= (size_t)n) {
                uint16_t reclen = 0U;
                u_memcpy(&reclen, buf + off + 16U, 2U);
                if (reclen < 19U || off + (size_t)reclen > (size_t)n) {
                    break;
                }
                const char *nm = (const char *)(buf + off + 19U);
                size_t max_nl = (size_t)reclen - 19U;
                int hide = 0;
                if (max_nl > 0U && nm[0] >= '0' && nm[0] <= '9') {
                    uint64_t val = 0ULL;
                    size_t k = 0U;
                    int all_digits = 1;
                    while (k < max_nl && nm[k] != '\0') {
                        if (nm[k] < '0' || nm[k] > '9') {
                            all_digits = 0;
                            break;
                        }
                        if (val <= 0x7fffffffULL) {
                            val = val * 10ULL + (uint64_t)(nm[k] - '0');
                        }
                        k++;
                    }
                    if (all_digits && k > 0U && k < max_nl && val <= 0x7fffffffULL &&
                        ulexec_is_internal_fd((int)val)) {
                        hide = 1;
                    }
                }
                if (!hide) {
                    if (out_off != off) {
                        u_memmove(buf + out_off, buf + off, reclen);
                    }
                    out_off += reclen;
                }
                off += reclen;
            }
            if (out_off > 0U) {
                return (long)out_off;
            }
        }
    }
    if (seekable) {
        int64_t kpos = vproc_fd_lseek_raw(fd, 0, U_SEEK_CUR);
        if (kpos >= 0) {
            pos = kpos;
        }
    }

    int64_t idx = pos;
    long res = 0;
    if (kind == VPROC_DEV_PTS_DIR) {
        res = vproc_dev_pts_fill_dents64(dirp, count, pos, &idx);
        if (res <= 0) {
            return res;
        }
    } else {
        const char **names = NULL;
        const uint8_t *types = NULL;
        int n_entries = vproc_cg_dir_entries(kind, &names, &types);
        if (pos < 0 || pos >= (int64_t)n_entries) {
            return 0;
        }

        size_t written = 0U;
        int need_space = 0;
        while (idx < (int64_t)n_entries) {
            const char *name = names[idx];
            size_t nlen = u_strlen(name);
            uint16_t reclen = (uint16_t)((19U + nlen + 1U + 7U) & ~7U);
            if (reclen > 128U || written + (size_t)reclen > count) {
                if (written == 0U) {
                    need_space = 1;
                }
                break;
            }
            uint8_t rec[128];
            u_memset(rec, 0, reclen);
            uint64_t d_ino = vproc_cg_dir_entry_ino(kind, idx);
            int64_t  d_off = idx + 1;
            u_memcpy(rec + 0U,  &d_ino,  8U);
            u_memcpy(rec + 8U,  &d_off,  8U);
            u_memcpy(rec + 16U, &reclen, 2U);
            rec[18] = types[idx];
            u_memcpy(rec + 19U, name, nlen + 1U);
            u_memcpy((uint8_t *)dirp + written, rec, reclen);
            written += reclen;
            idx++;
        }

        if (written == 0U && need_space) {
            return -U_EINVAL;
        }
        res = (long)written;
    }

    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
    if (g_vproc_cg_dirs[slot].in_use && g_vproc_cg_dirs[slot].fd == fd &&
        g_vproc_cg_dirs[slot].st_dev == dev && g_vproc_cg_dirs[slot].st_ino == ino) {
        if (seekable) {
            (void)vproc_fd_lseek_raw(fd, idx, U_SEEK_SET);
        }
        g_vproc_cg_dirs[slot].pos = idx;
    }
    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);

    return res;
}

#if defined(__x86_64__) || defined(__arm__)
long vproc_try_getdents(int fd, void *dirp, size_t count) {
    vproc_kind_t kind = VPROC_NONE;
    int is_opath = 0;
    int seekable = 0;
    int64_t pos = 0;
    uint64_t dev = 0ULL;
    uint64_t ino = 0ULL;
    int slot = vproc_find_cg_dir_slot(fd, &kind, &is_opath, NULL, &seekable, &pos, &dev, &ino);
    if (slot < 0) {
        return -U_ENOENT;
    }
    if (is_opath) {
        return -U_EBADF;
    }
    if (kind == VPROC_DEV_FULL || kind == VPROC_PROC_STAT ||
        kind == VPROC_SELF_UID_MAP || kind == VPROC_SELF_GID_MAP ||
        kind == VPROC_SELF_SETGROUPS || kind == VPROC_SELF_NS_FD ||
        kind == VPROC_OOM_SCORE_ADJ || kind == VPROC_OOM_ADJ) {
        return -U_ENOTDIR;
    }
    if (!dirp) {
        return -U_EFAULT;
    }
    if (kind == VPROC_SELF_FD_DIR) {
        const size_t reclen_off = 2U * sizeof(unsigned long);
        const size_t name_off   = reclen_off + sizeof(uint16_t);
        for (;;) {
            long n = raw_syscall(U_NR_getdents, (long)fd,
                                 (long)(uintptr_t)dirp, (long)count, 0, 0, 0);
            if (n <= 0) {
                return n;
            }
            uint8_t *buf = (uint8_t *)dirp;
            size_t off = 0U;
            size_t out_off = 0U;
            while (off + name_off < (size_t)n) {
                uint16_t reclen = 0U;
                u_memcpy(&reclen, buf + off + reclen_off, 2U);
                if (reclen <= name_off || off + (size_t)reclen > (size_t)n) {
                    break;
                }
                const char *nm = (const char *)(buf + off + name_off);
                size_t max_nl = (size_t)reclen - name_off;
                int hide = 0;
                if (max_nl > 0U && nm[0] >= '0' && nm[0] <= '9') {
                    uint64_t val = 0ULL;
                    size_t k = 0U;
                    int all_digits = 1;
                    while (k < max_nl && nm[k] != '\0') {
                        if (nm[k] < '0' || nm[k] > '9') {
                            all_digits = 0;
                            break;
                        }
                        if (val <= 0x7fffffffULL) {
                            val = val * 10ULL + (uint64_t)(nm[k] - '0');
                        }
                        k++;
                    }
                    if (all_digits && k > 0U && k < max_nl && val <= 0x7fffffffULL &&
                        ulexec_is_internal_fd((int)val)) {
                        hide = 1;
                    }
                }
                if (!hide) {
                    if (out_off != off) {
                        u_memmove(buf + out_off, buf + off, reclen);
                    }
                    out_off += reclen;
                }
                off += reclen;
            }
            if (out_off > 0U) {
                return (long)out_off;
            }
        }
    }
    if (seekable) {
        int64_t kpos = vproc_fd_lseek_raw(fd, 0, U_SEEK_CUR);
        if (kpos >= 0) {
            pos = kpos;
        }
    }

    int64_t idx = pos;
    long res = 0;
    if (kind == VPROC_DEV_PTS_DIR) {
        res = vproc_dev_pts_fill_dents(dirp, count, pos, &idx);
        if (res <= 0) {
            return res;
        }
    } else {
        const char **names = NULL;
        const uint8_t *types = NULL;
        int n_entries = vproc_cg_dir_entries(kind, &names, &types);
        if (pos < 0 || pos >= (int64_t)n_entries) {
            return 0;
        }

        const size_t align = sizeof(unsigned long);
        const size_t hdr_sz = 2U * sizeof(unsigned long) + sizeof(uint16_t);
        size_t written = 0U;
        int need_space = 0;

        while (idx < (int64_t)n_entries) {
            const char *name = names[idx];
            size_t nlen = u_strlen(name);
            size_t rec_old = (hdr_sz + nlen + 2U + (align - 1U)) & ~(align - 1U);
            if (rec_old > 128U || written + rec_old > count) {
                if (written == 0U) {
                    need_space = 1;
                }
                break;
            }
            uint8_t rec[128];
            u_memset(rec, 0, rec_old);
            unsigned long o_ino = (unsigned long)vproc_cg_dir_entry_ino(kind, idx);
            unsigned long o_off = (unsigned long)(idx + 1);
            uint16_t      o_rec = (uint16_t)rec_old;
            u_memcpy(rec, &o_ino, sizeof(o_ino));
            u_memcpy(rec + sizeof(o_ino), &o_off, sizeof(o_off));
            u_memcpy(rec + 2U * sizeof(o_ino), &o_rec, sizeof(o_rec));
            u_memcpy(rec + hdr_sz, name, nlen);
            rec[rec_old - 1U] = types[idx];
            u_memcpy((uint8_t *)dirp + written, rec, rec_old);
            written += rec_old;
            idx++;
        }

        if (written == 0U && need_space) {
            return -U_EINVAL;
        }
        res = (long)written;
    }

    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
    if (g_vproc_cg_dirs[slot].in_use && g_vproc_cg_dirs[slot].fd == fd &&
        g_vproc_cg_dirs[slot].st_dev == dev && g_vproc_cg_dirs[slot].st_ino == ino) {
        if (seekable) {
            (void)vproc_fd_lseek_raw(fd, idx, U_SEEK_SET);
        }
        g_vproc_cg_dirs[slot].pos = idx;
    }
    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);

    return res;
}
#endif

int vproc_is_tracked_cg_dir(int fd) {
    if (vproc_find_cg_dir_slot(fd, NULL, NULL, NULL, NULL, NULL, NULL, NULL) >= 0) {
        return 1;
    }
    return 0;
}

int64_t vproc_try_lseek(int fd, int64_t offset, int whence) {
    vproc_kind_t kind = VPROC_NONE;
    int is_opath = 0;
    int seekable = 0;
    uint64_t dev = 0ULL;
    uint64_t ino = 0ULL;
    int slot = vproc_find_cg_dir_slot(fd, &kind, &is_opath, NULL, &seekable, NULL, &dev, &ino);
    if (slot < 0) {
        return -U_ENOENT;
    }
    if (is_opath) {
        return -U_EBADF;
    }
    if (kind == VPROC_DEV_FULL || kind == VPROC_SELF_FD_DIR ||
        kind == VPROC_SELF_UID_MAP || kind == VPROC_SELF_GID_MAP ||
        kind == VPROC_SELF_SETGROUPS || kind == VPROC_SELF_NS_FD ||
        kind == VPROC_OOM_SCORE_ADJ || kind == VPROC_OOM_ADJ) {
        return vproc_fd_lseek_raw(fd, offset, whence);
    }
    if (kind == VPROC_PROC_STAT) {
        if (whence == U_SEEK_SET && offset == 0) {
            long fd_flags = raw_syscall(U_NR_fcntl, (long)fd, U_F_GETFD, 0, 0, 0, 0);
            long fl_flags = raw_syscall(U_NR_fcntl, (long)fd, U_F_GETFL, 0, 0, 0, 0);
            int cloexec = (fd_flags >= 0 && (fd_flags & 1L /* FD_CLOEXEC */)) ? 1 : 0;
            int sflags = (cloexec ? U_O_CLOEXEC : 0) |
                         ((fl_flags >= 0 && (fl_flags & U_O_NONBLOCK)) ? U_O_NONBLOCK : 0);
            long nfd = synth_proc_stat_or_filtered(sflags);
            if (nfd >= 0) {
                long dr = (nfd == (long)fd)
                          ? nfd
                          : raw_syscall(U_NR_dup3, nfd, (long)fd,
                                        cloexec ? (long)U_O_CLOEXEC : 0L, 0, 0, 0);
                if (nfd != (long)fd) {
                    raw_syscall(U_NR_close, nfd, 0, 0, 0, 0, 0);
                }
                if (dr >= 0) {
                    vproc_stat_t nst;
                    if (raw_syscall(U_NR_fstat, (long)fd, (long)(uintptr_t)&nst, 0, 0, 0, 0) == 0) {
                        uint64_t saved_mask;
                        u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
                        if (g_vproc_cg_dirs[slot].in_use && g_vproc_cg_dirs[slot].fd == fd) {
                            g_vproc_cg_dirs[slot].st_dev = nst.st_dev;
                            g_vproc_cg_dirs[slot].st_ino = nst.st_ino;
                            g_vproc_cg_dirs[slot].pos    = 0;
                        }
                        u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
                    }
                    return 0;
                }
            }
        }
        return vproc_fd_lseek_raw(fd, offset, whence);
    }

    int64_t n_entries = 0;
    if (whence == U_SEEK_END) {
        if (kind == VPROC_DEV_PTS_DIR) {
            n_entries = (int64_t)vproc_dev_pts_entry_count();
        } else {
            const char **names = NULL;
            const uint8_t *types = NULL;
            n_entries = (int64_t)vproc_cg_dir_entries(kind, &names, &types);
        }
    }

    int64_t ret = -U_EINVAL;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
    if (g_vproc_cg_dirs[slot].in_use && g_vproc_cg_dirs[slot].fd == fd &&
        g_vproc_cg_dirs[slot].st_dev == dev && g_vproc_cg_dirs[slot].st_ino == ino) {
        int64_t cur = g_vproc_cg_dirs[slot].pos;
        if (seekable && whence == U_SEEK_CUR) {
            int64_t kcur = vproc_fd_lseek_raw(fd, 0, U_SEEK_CUR);
            if (kcur >= 0) {
                cur = kcur;
            }
        }
        int64_t np = -1;
        if (whence == U_SEEK_SET) {
            np = offset;
        } else if (whence == U_SEEK_CUR) {
            if (offset > 0 && cur > (int64_t)(0x7fffffffffffffffLL - offset)) {
                np = -1;
            } else {
                np = cur + offset;
            }
        } else if (whence == U_SEEK_END) {
            if (offset > 0 && n_entries > (int64_t)(0x7fffffffffffffffLL - offset)) {
                np = -1;
            } else {
                np = n_entries + offset;
            }
        }
        if (np >= 0) {
            if (seekable) {
                (void)vproc_fd_lseek_raw(fd, np, U_SEEK_SET);
            }
            g_vproc_cg_dirs[slot].pos = np;
            ret = np;
        }
    }
    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
    return ret;
}

int vproc_try_close_fd(int fd, long *out_ret) {
    if (g_vproc_cg_count <= 0 || fd < 0) {
        return 0;
    }
    int handled = 0;
    long r = 0;
    int flush_oom = 0;
    int flush_leg = 0;
    uint32_t flush_pid = 0U, flush_tid = 0U;
    char flush_buf[48];
    long flush_n = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
    for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
        if (g_vproc_cg_dirs[i].in_use && g_vproc_cg_dirs[i].fd == fd) {
            if ((g_vproc_cg_dirs[i].kind == VPROC_OOM_SCORE_ADJ ||
                 g_vproc_cg_dirs[i].kind == VPROC_OOM_ADJ) &&
                g_vproc_cg_dirs[i].is_writable && !ulexec_is_cg_fd(fd)) {
                flush_n = u_sys_pread64(fd, flush_buf, sizeof(flush_buf) - 1U, 0ULL);
                if (flush_n > 0) {
                    flush_oom = 1;
                    flush_leg = (g_vproc_cg_dirs[i].kind == VPROC_OOM_ADJ) ? 1 : 0;
                    flush_pid = g_vproc_cg_dirs[i].oom_pid;
                    flush_tid = g_vproc_cg_dirs[i].oom_tid;
                }
            }
            g_vproc_cg_dirs[i].in_use = 0;
            if (g_vproc_cg_count > 0) g_vproc_cg_count--;
            r = raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            handled = 1;
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
    if (flush_oom) {
        (void)vproc_apply_oom_clamp_write(flush_pid, flush_tid, flush_leg,
                                          flush_buf, (size_t)flush_n);
    }
    if (handled && out_ret) {
        *out_ret = r;
    }
    return handled;
}

void vproc_before_fd_overwrite(int fd) {
    if (g_vproc_cg_count <= 0 || fd < 0 || ulexec_is_cg_fd(fd)) {
        return;
    }
    int flush_oom = 0, flush_leg = 0;
    uint32_t flush_pid = 0U, flush_tid = 0U;
    char flush_buf[48];
    long flush_n = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
    for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
        if (g_vproc_cg_dirs[i].in_use && g_vproc_cg_dirs[i].fd == fd) {
            if ((g_vproc_cg_dirs[i].kind == VPROC_OOM_SCORE_ADJ ||
                 g_vproc_cg_dirs[i].kind == VPROC_OOM_ADJ) &&
                g_vproc_cg_dirs[i].is_writable) {
                flush_n = u_sys_pread64(fd, flush_buf, sizeof(flush_buf) - 1U, 0ULL);
                if (flush_n > 0) {
                    flush_oom = 1;
                    flush_leg = (g_vproc_cg_dirs[i].kind == VPROC_OOM_ADJ) ? 1 : 0;
                    flush_pid = g_vproc_cg_dirs[i].oom_pid;
                    flush_tid = g_vproc_cg_dirs[i].oom_tid;
                }
            }
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
    if (flush_oom) {
        (void)vproc_apply_oom_clamp_write(flush_pid, flush_tid, flush_leg,
                                          flush_buf, (size_t)flush_n);
    }
}

void vproc_on_fd_close(int fd) {
    if (g_vproc_cg_count <= 0 || fd < 0) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
    for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
        if (g_vproc_cg_dirs[i].in_use && g_vproc_cg_dirs[i].fd == fd) {
            g_vproc_cg_dirs[i].in_use = 0;
            if (g_vproc_cg_count > 0) g_vproc_cg_count--;
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
}

void vproc_on_fd_dup(int oldfd, int newfd) {
    if (g_vproc_cg_count <= 0 || newfd < 0 || oldfd == newfd) {
        return;
    }
    vproc_stat_t st;
    int have_st = (oldfd >= 0 &&
                   raw_syscall(U_NR_fstat, newfd, (long)(uintptr_t)&st, 0, 0, 0, 0) == 0) ? 1 : 0;

    for (int attempt = 0; attempt < 2; attempt++) {
        int need_reap = 0;
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
        for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
            if (g_vproc_cg_dirs[i].in_use && g_vproc_cg_dirs[i].fd == newfd) {
                g_vproc_cg_dirs[i].in_use = 0;
                if (g_vproc_cg_count > 0) g_vproc_cg_count--;
                break;
            }
        }
        if (have_st) {
            int src = -1;
            int dst = -1;
            for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
                if (g_vproc_cg_dirs[i].in_use && g_vproc_cg_dirs[i].fd == oldfd) {
                    src = i;
                } else if (dst < 0 && !g_vproc_cg_dirs[i].in_use) {
                    dst = i;
                }
            }
            if (src >= 0) {
                if (g_vproc_cg_dirs[src].st_dev != st.st_dev ||
                    g_vproc_cg_dirs[src].st_ino != st.st_ino) {
                    g_vproc_cg_dirs[src].in_use = 0;
                    if (g_vproc_cg_count > 0) g_vproc_cg_count--;
                } else if (dst >= 0) {
                    g_vproc_cg_dirs[dst].in_use      = 1;
                    g_vproc_cg_dirs[dst].fd          = newfd;
                    g_vproc_cg_dirs[dst].is_opath    = g_vproc_cg_dirs[src].is_opath;
                    g_vproc_cg_dirs[dst].is_writable = g_vproc_cg_dirs[src].is_writable;
                    g_vproc_cg_dirs[dst].seekable    = g_vproc_cg_dirs[src].seekable;
                    g_vproc_cg_dirs[dst].kind        = g_vproc_cg_dirs[src].kind;
                    g_vproc_cg_dirs[dst].st_dev      = g_vproc_cg_dirs[src].st_dev;
                    g_vproc_cg_dirs[dst].st_ino      = g_vproc_cg_dirs[src].st_ino;
                    g_vproc_cg_dirs[dst].pos         = g_vproc_cg_dirs[src].pos;
                    g_vproc_cg_dirs[dst].ns_ino      = g_vproc_cg_dirs[src].ns_ino;
                    g_vproc_cg_dirs[dst].ns_idx      = g_vproc_cg_dirs[src].ns_idx;
                    g_vproc_cg_dirs[dst].oom_pid     = g_vproc_cg_dirs[src].oom_pid;
                    g_vproc_cg_dirs[dst].oom_tid     = g_vproc_cg_dirs[src].oom_tid;
                    g_vproc_cg_count++;
                } else if (attempt == 0) {
                    need_reap = 1;
                }
            }
        }
        u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
        if (!need_reap) {
            break;
        }
        vproc_reap_stale_cg_dirs();
    }
}

void vproc_on_fd_close_range(unsigned int first, unsigned int last) {
    if (g_vproc_cg_count <= 0) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
    for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
        if (g_vproc_cg_dirs[i].in_use &&
            g_vproc_cg_dirs[i].fd >= 0 &&
            (unsigned int)g_vproc_cg_dirs[i].fd >= first &&
            (unsigned int)g_vproc_cg_dirs[i].fd <= last) {
            g_vproc_cg_dirs[i].in_use = 0;
            if (g_vproc_cg_count > 0) g_vproc_cg_count--;
        }
    }
    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
}

int vproc_serialize_cg_fds(char *buf, size_t buf_sz) {
    if (!buf || buf_sz < 4U || g_vproc_cg_count <= 0) {
        return 0;
    }
    vproc_cg_dir_t snap[VPROC_CG_DIR_SLOTS];
    int n_snap = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
    for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
        if (g_vproc_cg_dirs[i].in_use && g_vproc_cg_dirs[i].fd >= 0) {
            u_memcpy(&snap[n_snap++], &g_vproc_cg_dirs[i], sizeof(vproc_cg_dir_t));
        }
    }
    u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);

    size_t pos = 0U;
    int wrote = 0;
    for (int i = 0; i < n_snap; i++) {
        long fd_flags = raw_syscall(U_NR_fcntl, (long)snap[i].fd, U_F_GETFD, 0, 0, 0, 0);
        if (fd_flags < 0 || (fd_flags & 1L /* FD_CLOEXEC */)) {
            continue;
        }
        vproc_stat_t st;
        if (raw_syscall(U_NR_fstat, (long)snap[i].fd, (long)(uintptr_t)&st, 0, 0, 0, 0) < 0 ||
            st.st_dev != snap[i].st_dev || st.st_ino != snap[i].st_ino) {
            continue;
        }
        int64_t cur_pos = snap[i].pos;
        if (!snap[i].is_opath && snap[i].seekable) {
            int64_t kpos = vproc_fd_lseek_raw(snap[i].fd, 0, U_SEEK_CUR);
            if (kpos >= 0) {
                cur_pos = kpos;
            }
        }
        char mode_ch = '0';
        if (snap[i].is_opath) {
            mode_ch = '1';
        } else if (snap[i].kind == VPROC_DEV_FULL && snap[i].is_writable) {
            mode_ch = '2';
        }
        char item[64];
        size_t ipos = 0U;
        char num[24];
        u_fmt_int(snap[i].fd, num, sizeof(num));
        size_t nl = u_strlen(num);
        u_memcpy(item + ipos, num, nl); ipos += nl;
        item[ipos++] = ':';
        u_fmt_int((int)snap[i].kind, num, sizeof(num));
        nl = u_strlen(num);
        u_memcpy(item + ipos, num, nl); ipos += nl;
        item[ipos++] = ':';
        item[ipos++] = mode_ch;
        item[ipos++] = ':';
        u_fmt_u64((cur_pos > 0) ? (uint64_t)cur_pos : 0ULL, num, sizeof(num));
        nl = u_strlen(num);
        u_memcpy(item + ipos, num, nl); ipos += nl;
        item[ipos] = '\0';

        size_t need = (wrote ? 1U : 0U) + ipos + 1U;
        if (pos + need > buf_sz) {
            break;
        }
        if (wrote) {
            buf[pos++] = ',';
        }
        u_memcpy(buf + pos, item, ipos);
        pos += ipos;
        wrote++;
    }
    buf[pos] = '\0';
    return wrote;
}

void vproc_init_cg_dirs_from_env(const char *val) {
    if (!val || val[0] == '\0') {
        return;
    }
    const char *p = val;
    while (*p != '\0') {
        while (*p == ',' || *p == ' ') p++;
        if (*p == '\0') break;
        int fd = 0, kind_i = 0, mode_code = 0;
        uint64_t fpos = 0ULL;
        int valid = 1;
        if (*p < '0' || *p > '9') valid = 0;
        while (*p >= '0' && *p <= '9') { fd = fd * 10 + (*p - '0'); p++; }
        if (*p != ':') valid = 0; else p++;
        if (*p < '0' || *p > '9') valid = 0;
        while (*p >= '0' && *p <= '9') { kind_i = kind_i * 10 + (*p - '0'); p++; }
        if (*p != ':') valid = 0; else p++;
        if (*p == '0' || *p == '1' || *p == '2') { mode_code = (*p - '0'); p++; } else valid = 0;
        if (*p == ':') {
            p++;
            while (*p >= '0' && *p <= '9') { fpos = fpos * 10ULL + (uint64_t)(*p - '0'); p++; }
        }
        while (*p != '\0' && *p != ',') p++;
        vproc_kind_t k = (vproc_kind_t)kind_i;
        if (!valid || fd < 0 || !vproc_is_tracked_fd_kind(k)) {
            continue;
        }
        int is_op = (mode_code == 1) ? 1 : 0;
        int is_wr = (k == VPROC_DEV_FULL && mode_code == 2) ? 1 : 0;
        vproc_stat_t st;
        if (raw_syscall(U_NR_fstat, (long)fd, (long)(uintptr_t)&st, 0, 0, 0, 0) < 0) {
            continue;
        }
        int seekable = (k != VPROC_DEV_FULL && !is_op &&
                        (st.st_mode & U_S_IFMT) == U_S_IFREG) ? 1 : 0;
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_vproc_cg_lock, &saved_mask);
        int slot = -1;
        for (int i = 0; i < VPROC_CG_DIR_SLOTS; i++) {
            if (g_vproc_cg_dirs[i].in_use && g_vproc_cg_dirs[i].fd == fd) {
                slot = i;
                break;
            }
            if (slot < 0 && !g_vproc_cg_dirs[i].in_use) {
                slot = i;
            }
        }
        if (slot >= 0) {
            if (!g_vproc_cg_dirs[slot].in_use) {
                g_vproc_cg_count++;
            }
            g_vproc_cg_dirs[slot].in_use      = 1;
            g_vproc_cg_dirs[slot].fd          = fd;
            g_vproc_cg_dirs[slot].is_opath    = is_op;
            g_vproc_cg_dirs[slot].is_writable = is_wr;
            g_vproc_cg_dirs[slot].seekable    = seekable;
            g_vproc_cg_dirs[slot].kind        = k;
            g_vproc_cg_dirs[slot].st_dev      = st.st_dev;
            g_vproc_cg_dirs[slot].st_ino      = st.st_ino;
            g_vproc_cg_dirs[slot].pos         = (int64_t)fpos;
        }
        u_pid_spin_unlock_sig(&g_vproc_cg_lock, saved_mask);
    }
}
