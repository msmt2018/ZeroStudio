/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/*
 * vfs.c - Virtual Rootfs Path Resolver, Mount Table & link2symlink/copy
 *
 * Freestanding AArch64 Linux (NO libc calls).
 * Safe for tiny-stack, async-signal-safe SIGSYS contexts: all large path
 * buffers are acquired from the lock-free ulexec_scratch_t pool and always
 * released before returning.
 */

#include "ulexec.h"

#define VFS_MAX_SYMLINKS      40
#define VFS_AT_SYMLINK_FOLLOW 0x400
#define VFS_EINTR             4

/* Arch-correct Linux open(2) flags. */
#define VFS_O_EXCL            0200
#define VFS_O_NOFOLLOW        U_O_NOFOLLOW

/* File type masks from linux/stat.h */
#define VFS_S_IFMT            00170000U
#define VFS_S_IFDIR           00040000U
#define VFS_S_IFREG           00100000U
#define VFS_S_IFLNK           00120000U
#define VFS_S_IFSOCK          00140000U

/* Phase 4: Route rootfs/upper_dir host-path syscalls relative to protected O_PATH dirfds. */
static inline long vfs_rel_newfstatat(const char *host_path, void *st, int flags) {
    int         dfd = U_AT_FDCWD;
    const char *rel = host_path;
    vfs_cache_host_rel(host_path, &dfd, &rel);
    return raw_syscall(U_NR_newfstatat, (long)dfd, (long)(uintptr_t)rel,
                       (long)(uintptr_t)st, (long)flags, 0, 0);
}

static inline long vfs_rel_readlinkat(const char *host_path, char *buf, size_t sz) {
    int         dfd = U_AT_FDCWD;
    const char *rel = host_path;
    vfs_cache_host_rel(host_path, &dfd, &rel);
    return raw_syscall(U_NR_readlinkat, (long)dfd, (long)(uintptr_t)rel,
                       (long)(uintptr_t)buf, (long)sz, 0, 0);
}

static inline long vfs_rel_openat(const char *host_path, int flags, long mode) {
    int         dfd = U_AT_FDCWD;
    const char *rel = host_path;
    vfs_cache_host_rel(host_path, &dfd, &rel);
    return raw_syscall(U_NR_openat, (long)dfd, (long)(uintptr_t)rel,
                       (long)flags, mode, 0, 0);
}

static inline long vfs_rel_unlinkat(const char *host_path, int flags) {
    int         dfd = U_AT_FDCWD;
    const char *rel = host_path;
    vfs_cache_host_rel(host_path, &dfd, &rel);
    return raw_syscall(U_NR_unlinkat, (long)dfd, (long)(uintptr_t)rel,
                       (long)flags, 0, 0, 0);
}

static inline long vfs_rel_mkdirat(const char *host_path, long mode) {
    int         dfd = U_AT_FDCWD;
    const char *rel = host_path;
    vfs_cache_host_rel(host_path, &dfd, &rel);
    return raw_syscall(U_NR_mkdirat, (long)dfd, (long)(uintptr_t)rel,
                       mode, 0, 0, 0);
}

static inline long vfs_rel_faccessat(const char *host_path, long mode) {
    int         dfd = U_AT_FDCWD;
    const char *rel = host_path;
    vfs_cache_host_rel(host_path, &dfd, &rel);
    return raw_syscall(U_NR_faccessat, (long)dfd, (long)(uintptr_t)rel,
                       mode, 0, 0, 0);
}

static inline long vfs_rel_fchmodat(const char *host_path, long mode) {
    int         dfd = U_AT_FDCWD;
    const char *rel = host_path;
    vfs_cache_host_rel(host_path, &dfd, &rel);
    return raw_syscall(U_NR_fchmodat, (long)dfd, (long)(uintptr_t)rel,
                       mode, 0, 0, 0);
}

/* Return length of path without trailing slashes (keeping "/" as length 1). */
static size_t vfs_trim_len(const char *s) {
    size_t len = u_strlen(s);
    while (len > 1 && s[len - 1] == '/') {
        len--;
    }
    return len;
}

static inline int vfs_is_lower_hex(char c) {
    return ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')) ? 1 : 0;
}

static int vfs_is_uphl_data_comp(const char *comp, size_t clen) {
    if (!comp || clen != 22U || u_memcmp(comp, ".uphl_", 6U) != 0) {
        return 0;
    }
    for (size_t i = 0U; i < 16U; i++) {
        if (!vfs_is_lower_hex(comp[6U + i])) {
            return 0;
        }
    }
    return 1;
}

static int vfs_is_uphl_data_name(const char *name) {
    if (!name || u_strncmp(name, ".uphl_", 6U) != 0) {
        return 0;
    }
    for (size_t i = 0U; i < 16U; i++) {
        if (!vfs_is_lower_hex(name[6U + i])) {
            return 0;
        }
    }
    return (name[22] == '\0') ? 1 : 0;
}

static int vfs_is_uphl_reserved_comp(const char *comp, size_t clen) {
    if (!comp || clen < 9U || comp[0] != '.' || comp[1] != 'u') {
        return 0;
    }
    if (u_memcmp(comp, ".uphl_", 6U) != 0) {
        return 0;
    }
    if (clen == 11U && u_memcmp(comp, ".uphl_store", 11U) == 0) {
        return 1;
    }
    if (u_memcmp(comp, ".uphl_mv_", 9U) == 0) {
        return 1;
    }
    if (clen == 22U && vfs_is_uphl_data_comp(comp, 22U)) {
        return 1;
    }
    if (clen == 24U && comp[22] == '.' && comp[23] == 'n' &&
        vfs_is_uphl_data_comp(comp, 22U)) {
        return 1;
    }
    return 0;
}

int vfs_is_uphl_basename(const char *name) {
    if (!name) {
        return 0;
    }
    return vfs_is_uphl_reserved_comp(name, u_strlen(name));
}

static int vfs_has_uphl_reserved_comp(const char *path, size_t len) {
    if (!path || len < 9U) {
        return 0;
    }
    size_t i = 0U;
    while (i < len) {
        while (i < len && path[i] == '/') {
            i++;
        }
        if (i >= len) {
            break;
        }
        size_t cs = i;
        while (i < len && path[i] != '/') {
            i++;
        }
        if (vfs_is_uphl_reserved_comp(path + cs, i - cs)) {
            return 1;
        }
    }
    return 0;
}

static const char *vfs_path_basename(const char *path) {
    if (!path) {
        return "";
    }
    const char *last = path;
    for (const char *p = path; *p != '\0'; p++) {
        if (*p == '/') {
            last = p + 1;
        }
    }
    return last;
}

int vfs_is_uphl_data_basename(const char *path) {
    if (!path || path[0] == '\0') {
        return 0;
    }
    const char *base = vfs_path_basename(path);
    size_t len = u_strlen(base);
    if (len > 10U && u_memcmp(base + len - 10U, " (deleted)", 10U) == 0) {
        len -= 10U;
    }
    return vfs_is_uphl_data_comp(base, len);
}

static int vfs_host_dirname(const char *host_path, char *out_dir, size_t out_sz) {
    if (!host_path || host_path[0] != '/' || !out_dir || out_sz < 2U) {
        return -U_EINVAL;
    }
    size_t len = vfs_trim_len(host_path);
    if (len <= 1U) {
        out_dir[0] = '/';
        out_dir[1] = '\0';
        return 0;
    }
    size_t slash = len - 1U;
    while (slash > 0U && host_path[slash] != '/') {
        slash--;
    }
    if (slash == 0U) {
        out_dir[0] = '/';
        out_dir[1] = '\0';
        return 0;
    }
    if (slash + 1U > out_sz) {
        return -U_ENAMETOOLONG;
    }
    u_memcpy(out_dir, host_path, slash);
    out_dir[slash] = '\0';
    return 0;
}

/* Check whether path[0..plen) equals prefix[0..pfx_len) or starts with prefix + '/'. */
static int vfs_prefix_match(const char *path, size_t plen, const char *pfx, size_t pfx_len) {
    if (pfx_len == 0) {
        return 0;
    }
    if (pfx_len == 1 && pfx[0] == '/') {
        return (plen >= 1 && path[0] == '/') ? 1 : 0;
    }
    if (plen < pfx_len) {
        return 0;
    }
    if (u_memcmp(path, pfx, pfx_len) != 0) {
        return 0;
    }
    return (plen == pfx_len || path[pfx_len] == '/') ? 1 : 0;
}

/* Pop the final component from a normalized virtual path, clamping at "/". */
static size_t vfs_vpath_pop(char *vpath, size_t len) {
    if (len <= 1) {
        vpath[0] = '/';
        vpath[1] = '\0';
        return 1;
    }
    size_t i = len - 1;
    while (i > 0 && vpath[i] != '/') {
        i--;
    }
    if (i == 0) {
        vpath[0] = '/';
        vpath[1] = '\0';
        return 1;
    }
    vpath[i] = '\0';
    return i;
}

/* Check if a normalized virtual path refers to our own /proc/<self|pid|1>/exe. */
static int vfs_is_self_proc_exe(const char *p, size_t len) {
    if (len == 14 && u_memcmp(p, "/proc/self/exe", 14) == 0) {
        return 1;
    }
    if (len == 21 && u_memcmp(p, "/proc/thread-self/exe", 21) == 0) {
        return 1;
    }
    if (len < 11 || u_memcmp(p, "/proc/", 6) != 0 ||
        u_memcmp(p + len - 4, "/exe", 4) != 0) {
        return 0;
    }
    long pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    if (pid <= 0) {
        return 0;
    }
    /* Virtual PID 1: /proc/1/exe resolves to guest_exe_vpath when we ARE init_pid. */
    if (len == 11 && u_memcmp(p, "/proc/1/exe", 11) == 0 &&
        g_state.init_pid > 0 && pid == (long)g_state.init_pid) {
        return 1;
    }
    char expected[40];
    u_memcpy(expected, "/proc/", 6);
    u_fmt_int((int)pid, expected + 6, 20);
    size_t elen = u_strlen(expected);
    u_memcpy(expected + elen, "/exe", 5);
    elen += 4;
    return (len == elen && u_memcmp(p, expected, elen) == 0) ? 1 : 0;
}

/* Parse normalized /proc/{self,thread-self,<my_pid>,1}/fd/<N> or /dev/fd/<N>. */
static int vfs_parse_self_proc_fd_vpath(const char *p, size_t len, int *out_fd) {
    if (!p || !out_fd || len < 9U) {
        return 0;
    }
    const char *num  = NULL;
    size_t      nlen = 0U;

    if (len > 8U && u_memcmp(p, "/dev/fd/", 8U) == 0) {
        num  = p + 8U;
        nlen = len - 8U;
    } else if (len > 14U && u_memcmp(p, "/proc/self/fd/", 14U) == 0) {
        num  = p + 14U;
        nlen = len - 14U;
    } else if (len > 21U && u_memcmp(p, "/proc/thread-self/fd/", 21U) == 0) {
        num  = p + 21U;
        nlen = len - 21U;
    } else if (len > 11U && u_memcmp(p, "/proc/", 6U) == 0 &&
               p[6] >= '1' && p[6] <= '9') {
        long pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
        if (pid <= 0) {
            return 0;
        }
        if (u_memcmp(p, "/proc/1/fd/", 11U) == 0 &&
            g_state.init_pid > 0 && pid == (long)g_state.init_pid) {
            num  = p + 11U;
            nlen = len - 11U;
        } else {
            char pfx[40];
            u_memcpy(pfx, "/proc/", 6U);
            u_fmt_int((int)pid, pfx + 6, 20U);
            size_t plen = u_strlen(pfx);
            u_memcpy(pfx + plen, "/fd/", 5U);
            plen += 4U;
            if (len <= plen || u_memcmp(p, pfx, plen) != 0) {
                return 0;
            }
            num  = p + plen;
            nlen = len - plen;
        }
    } else {
        return 0;
    }

    if (nlen == 0U || nlen > 5U || (nlen > 1U && num[0] == '0')) {
        return 0;
    }
    int val = 0;
    for (size_t i = 0U; i < nlen; i++) {
        if (num[i] < '0' || num[i] > '9') {
            return 0;
        }
        val = val * 10 + (int)(num[i] - '0');
    }
    if (val < 0 || val > 65535) {
        return 0;
    }
    *out_fd = val;
    return 1;
}

/* Check if a normalized mount destination is a host passthrough filesystem (/proc, /dev, /sys). */
static int vfs_is_passthrough_dst(const char *dst, size_t dst_len) {
    if (dst_len == 5 && u_memcmp(dst, "/proc", 5) == 0) {
        return 1;
    }
    if (dst_len == 4 && u_memcmp(dst, "/dev", 4) == 0) {
        return 1;
    }
    if (dst_len == 4 && u_memcmp(dst, "/sys", 4) == 0) {
        return 1;
    }
    return 0;
}

/* Join base[0..base_len) and tail[0..tail_len) (where tail is "" or starts with '/'). */
static int vfs_join_prefix_tail(
    const char *base,
    size_t      base_len,
    const char *tail,
    size_t      tail_len,
    char       *out,
    size_t      out_sz,
    size_t     *out_len_ptr
) {
    size_t total;

    if (base_len == 1 && base[0] == '/') {
        if (tail_len == 0) {
            if (out_sz < 2) {
                return -U_ENAMETOOLONG;
            }
            out[0] = '/';
            out[1] = '\0';
            if (out_len_ptr) {
                *out_len_ptr = 1;
            }
            return 0;
        }
        /* tail already starts with '/' */
        if (tail_len + 1 > out_sz) {
            return -U_ENAMETOOLONG;
        }
        u_memmove(out, tail, tail_len);
        out[tail_len] = '\0';
        if (out_len_ptr) {
            *out_len_ptr = tail_len;
        }
        return 0;
    }

    total = base_len + tail_len;
    if (total + 1 > out_sz) {
        return -U_ENAMETOOLONG;
    }
    u_memmove(out, base, base_len);
    if (tail_len > 0) {
        u_memmove(out + base_len, tail, tail_len);
    }
    out[total] = '\0';
    if (out_len_ptr) {
        *out_len_ptr = total;
    }
    return 0;
}

/* Canonical host realpaths of g_state.cfg.mounts[i].src for symlink-safe
 * forward & reverse mount lookup. */
static char g_mount_real_src[ULEXEC_MAX_MOUNTS][ULEXEC_MAX_PATH];

/* Canonical host realpaths of internal runtime dirs sock_dir, shm_dir,
 * rootfs (lowerdir), and upper_dir. */
static char g_sock_dir_real[ULEXEC_MAX_PATH];
static char g_shm_dir_real[ULEXEC_MAX_PATH];
static char g_rootfs_real[ULEXEC_MAX_PATH];
static char g_upper_dir_real[ULEXEC_MAX_PATH];
static char g_ovl_lower_real[ULEXEC_MAX_OVL_LOWERS][ULEXEC_MAX_PATH];
static size_t g_ovl_lower_real_len[ULEXEC_MAX_OVL_LOWERS];

static inline uint32_t ovl_lower_count(void) {
    uint32_t c = g_state.ovl_lower_count;
    if (c <= 1U) {
        return 1U;
    }
    return (c > ULEXEC_MAX_OVL_LOWERS) ? ULEXEC_MAX_OVL_LOWERS : c;
}

static inline int ovl_is_multilayer(void) {
    return (g_state.ovl_lower_count > 1U) ? 1 : 0;
}

static inline const char *ovl_lower_path(uint32_t idx) {
    if (idx == 0U) {
        return g_state.cfg.rootfs;
    }
    return g_state.ovl_lowers[idx];
}

static inline size_t ovl_lower_len(uint32_t idx) {
    if (idx == 0U) {
        const vfs_cache_meta_t *meta = vfs_cache_meta();
        return (meta->ready && meta->rootfs_trim_len > 0U)
               ? (size_t)meta->rootfs_trim_len
               : vfs_trim_len(g_state.cfg.rootfs);
    }
    size_t l = g_state.ovl_lower_lens[idx];
    return (l > 0U) ? l : vfs_trim_len(g_state.ovl_lowers[idx]);
}

typedef enum {
    OVL_NONE     = 0,
    OVL_UPPER    = 1,
    OVL_LOWER    = 2,
    OVL_WHITEOUT = 3
} ovl_loc_t;

/* Forward declarations for OverlayFS helpers used above Section 5. */
static __attribute__((noinline)) int ovl_lookup_vpath_ex(
    const char *vpath,
    size_t      vlen,
    ovl_loc_t  *out_loc,
    uint32_t   *out_mode,
    int        *out_ancestor_opaque,
    int        *out_self_opaque,
    uint32_t   *out_lower_idx,
    uint16_t   *out_anc_lower_mask,
    uint16_t   *out_self_lower_mask,
    int        *out_upper_alive
);
static __attribute__((noinline)) int ovl_lookup_vpath(
    const char *vpath,
    size_t      vlen,
    ovl_loc_t  *out_loc,
    uint32_t   *out_mode,
    int        *out_ancestor_opaque,
    int        *out_self_opaque
);
static __attribute__((noinline)) int vfs_overlay_map_vpath(
    const char *vpath,
    size_t      vlen,
    char       *out_host,
    size_t      out_host_sz,
    size_t     *out_host_len,
    uint32_t   *out_mode
);
static int ovl_is_reserved_comp(const char *comp, size_t clen);
static int ovl_join_upper(const char *vpath, size_t vlen, char *out, size_t out_sz, size_t *out_len);
static int ovl_join_lower_idx(uint32_t idx, const char *vpath, size_t vlen, char *out, size_t out_sz, size_t *out_len);
static int ovl_join_lower(const char *vpath, size_t vlen, char *out, size_t out_sz, size_t *out_len);
static long ovl_stat_in_lower(uint32_t li, const char *vpath, size_t vlen, char *tmp, size_t tmp_sz, struct u_stat *st);
static long ovl_stat_opq_in_lower(uint32_t li, const char *vpath, size_t vlen, char *tmp, size_t tmp_sz, struct u_stat *st);
static long ovl_stat_wh_in_lower(uint32_t li, const char *parent_vpath, size_t parent_len, const char *comp, size_t comp_len, char *tmp, size_t tmp_sz, struct u_stat *st);
static int ovl_build_wh_in_dir(const char *dir_host, size_t dir_len, const char *comp,
                               size_t comp_len, char *out, size_t out_sz);
static int ovl_build_opq_for_dir(const char *dir_host, size_t dir_len, char *out, size_t out_sz);
static __attribute__((noinline)) int vfs_overlay_prepare_create(
    const char *vpath,
    int         has_trailing_slash,
    char       *out_upper,
    size_t      out_upper_sz
);
static __attribute__((noinline)) void vfs_overlay_clear_whiteout_for_upper(
    const char *upper_host
);
static int vfs_resolve_uphl_store_target_host(
    const char *target,
    char       *out_host,
    size_t      out_sz
);
static int vfs_is_uphl_target_str(const char *target);

static int vfs_find_mount(const char *vpath, size_t vlen, size_t *out_dst_len) {
    return vfs_cache_find_mount(vpath, vlen, out_dst_len);
}

/*
 * Map a normalized virtual container path (vpath[0..vlen), starting with '/')
 * to a host path using longest dst prefix match in g_state.cfg.mounts[],
 * falling back to g_state.cfg.rootfs.
 */
/* Phase 6.5: Zero-Config GPU virtual host passthrough mapping (0 cost when --gpu off). */
static int vfs_is_direct_egl_vpath(const char *vpath, size_t vlen) {
    switch (vlen) {
    case 16U: return (u_memcmp(vpath, "/lib/libEGL.so.1", 16U) == 0);
    case 18U: return (u_memcmp(vpath, "/usr/lib/libEGL.so", 18U) == 0);
    case 19U: return (u_memcmp(vpath, "/lib/libGLESv2.so.2", 19U) == 0);
    case 20U: return (u_memcmp(vpath, "/usr/lib/libEGL.so.1", 20U) == 0);
    case 21U: return (u_memcmp(vpath, "/usr/lib/libGLESv2.so", 21U) == 0);
    case 23U: return (u_memcmp(vpath, "/usr/lib/libGLESv2.so.2", 23U) == 0);
    case 24U: return (u_memcmp(vpath, "/usr/lib/libEGL.so.1.0.0", 24U) == 0);
    case 27U: return (u_memcmp(vpath, "/usr/lib/libGLESv2.so.2.0.0", 27U) == 0);
    default:  return 0;
    }
}

static int vfs_is_vaapi_driver_vpath(const char *vpath, size_t vlen) {
    switch (vlen) {
    case sizeof("/usr/lib/dri/uproot_drv_video.so") - 1U:
        return (u_memcmp(vpath, "/usr/lib/dri/uproot_drv_video.so",
                         sizeof("/usr/lib/dri/uproot_drv_video.so") - 1U) == 0);
    case sizeof("/usr/lib/.uproot/uproot_drv_video.so") - 1U:
        return ((g_state.gpu_enabled & 1U) != 0U &&
                u_memcmp(vpath, "/usr/lib/.uproot/uproot_drv_video.so",
                         sizeof("/usr/lib/.uproot/uproot_drv_video.so") - 1U) == 0);
    case sizeof("/usr/lib/x86_64-linux-gnu/dri/uproot_drv_video.so") - 1U:
        return (u_memcmp(vpath, "/usr/lib/x86_64-linux-gnu/dri/uproot_drv_video.so",
                         sizeof("/usr/lib/x86_64-linux-gnu/dri/uproot_drv_video.so") - 1U) == 0);
    case sizeof("/usr/lib/aarch64-linux-gnu/dri/uproot_drv_video.so") - 1U:
        return (u_memcmp(vpath, "/usr/lib/aarch64-linux-gnu/dri/uproot_drv_video.so",
                         sizeof("/usr/lib/aarch64-linux-gnu/dri/uproot_drv_video.so") - 1U) == 0);
    case sizeof("/usr/lib/arm-linux-gnueabihf/dri/uproot_drv_video.so") - 1U:
        return (u_memcmp(vpath, "/usr/lib/arm-linux-gnueabihf/dri/uproot_drv_video.so",
                         sizeof("/usr/lib/arm-linux-gnueabihf/dri/uproot_drv_video.so") - 1U) == 0);
    default:
        return 0;
    }
}

static int vfs_is_mc_lib_vpath(const char *vpath, size_t vlen) {
    switch (vlen) {
    case sizeof("/usr/lib/libuproot_mediacodec.so") - 1U:
        return (u_memcmp(vpath, "/usr/lib/libuproot_mediacodec.so",
                         sizeof("/usr/lib/libuproot_mediacodec.so") - 1U) == 0);
    case sizeof("/usr/lib/.uproot/libuproot_mediacodec.so") - 1U:
        return ((g_state.gpu_enabled & 1U) != 0U &&
                u_memcmp(vpath, "/usr/lib/.uproot/libuproot_mediacodec.so",
                         sizeof("/usr/lib/.uproot/libuproot_mediacodec.so") - 1U) == 0);
    case sizeof("/usr/lib/x86_64-linux-gnu/libuproot_mediacodec.so") - 1U:
        return (u_memcmp(vpath, "/usr/lib/x86_64-linux-gnu/libuproot_mediacodec.so",
                         sizeof("/usr/lib/x86_64-linux-gnu/libuproot_mediacodec.so") - 1U) == 0);
    case sizeof("/usr/lib/aarch64-linux-gnu/libuproot_mediacodec.so") - 1U:
        return (u_memcmp(vpath, "/usr/lib/aarch64-linux-gnu/libuproot_mediacodec.so",
                         sizeof("/usr/lib/aarch64-linux-gnu/libuproot_mediacodec.so") - 1U) == 0);
    case sizeof("/usr/lib/arm-linux-gnueabihf/libuproot_mediacodec.so") - 1U:
        return (u_memcmp(vpath, "/usr/lib/arm-linux-gnueabihf/libuproot_mediacodec.so",
                         sizeof("/usr/lib/arm-linux-gnueabihf/libuproot_mediacodec.so") - 1U) == 0);
    default:
        return 0;
    }
}

static int vfs_try_gpu_host_candidate(
    const char *dir,
    size_t      dir_len,
    const char *mid,
    const char *fname,
    char       *out_host,
    size_t      out_host_sz,
    size_t     *out_host_len
) {
    size_t mlen = mid ? u_strlen(mid) : 0U;
    size_t flen = u_strlen(fname);
    size_t total = dir_len + mlen + flen;
    if (total + 1U > out_host_sz) {
        return 0;
    }
    size_t pos = 0U;
    if (dir_len > 0U) {
        u_memcpy(out_host + pos, dir, dir_len);
        pos += dir_len;
    }
    if (mlen > 0U) {
        u_memcpy(out_host + pos, mid, mlen);
        pos += mlen;
    }
    u_memcpy(out_host + pos, fname, flen + 1U);
    if (raw_syscall(U_NR_faccessat, U_AT_FDCWD, (long)(uintptr_t)out_host,
                    0L /* F_OK */, 0, 0, 0) == 0) {
        if (out_host_len) {
            *out_host_len = total;
        }
        return 1;
    }
    return 0;
}

static __attribute__((noinline)) int vfs_resolve_gpu_companion_lib(
    const char *name_glibc,
    const char *name_musl,
    char       *out_host,
    size_t      out_host_sz,
    size_t     *out_host_len
) {
    int is_musl = 0;
    if (g_state.gpu_egl_lib[0] == '/') {
        const char *p = g_state.gpu_egl_lib;
        while (*p != '\0') {
            if (p[0] == '_' && p[1] == 'm' && p[2] == 'u' &&
                p[3] == 's' && p[4] == 'l' && p[5] == '.') {
                is_musl = 1;
                break;
            }
            p++;
        }
    } else {
        static int s_vfs_gpu_musl = -1;
        if (s_vfs_gpu_musl < 0) {
            s_vfs_gpu_musl = 0;
            size_t rlen = u_strlen(g_state.cfg.rootfs);
            while (rlen > 1U && g_state.cfg.rootfs[rlen - 1U] == '/') {
                rlen--;
            }
            static const char *const k_musl_lds[] = {
                "/lib/ld-musl-aarch64.so.1",
                "/lib/ld-musl-x86_64.so.1",
                "/lib/ld-musl-armhf.so.1",
                "/lib/ld-musl-arm.so.1"
            };
            for (size_t i = 0U; i < sizeof(k_musl_lds) / sizeof(k_musl_lds[0]); i++) {
                if (vfs_try_gpu_host_candidate(g_state.cfg.rootfs, rlen, NULL,
                                               k_musl_lds[i], out_host, out_host_sz, NULL)) {
                    s_vfs_gpu_musl = 1;
                    break;
                }
            }
        }
        is_musl = s_vfs_gpu_musl;
    }

    const char *fname = is_musl ? name_musl : name_glibc;
    if (g_state.gpu_egl_lib[0] == '/') {
        size_t dlen = u_strlen(g_state.gpu_egl_lib);
        while (dlen > 0U && g_state.gpu_egl_lib[dlen - 1U] != '/') {
            dlen--;
        }
        if (dlen > 0U && vfs_try_gpu_host_candidate(g_state.gpu_egl_lib, dlen, NULL,
                                                    fname, out_host, out_host_sz, out_host_len)) {
            return 1;
        }
    }
    if (g_state.cfg.ulexec_bin[0] == '/') {
        size_t blen = u_strlen(g_state.cfg.ulexec_bin);
        while (blen > 0U && g_state.cfg.ulexec_bin[blen - 1U] != '/') {
            blen--;
        }
        if (blen > 0U) {
            if (vfs_try_gpu_host_candidate(g_state.cfg.ulexec_bin, blen, "gpu/",
                                           fname, out_host, out_host_sz, out_host_len)) {
                return 1;
            }
            if (vfs_try_gpu_host_candidate(g_state.cfg.ulexec_bin, blen, NULL,
                                           fname, out_host, out_host_sz, out_host_len)) {
                return 1;
            }
            if (vfs_try_gpu_host_candidate(g_state.cfg.ulexec_bin, blen, "../lib/uproot/",
                                           fname, out_host, out_host_sz, out_host_len)) {
                return 1;
            }
        }
    }
    if (vfs_try_gpu_host_candidate("/data/data/com.termux/files/usr/lib/uproot/", 43U, NULL,
                                   fname, out_host, out_host_sz, out_host_len)) {
        return 1;
    }
    if (vfs_try_gpu_host_candidate("/usr/lib/uproot/", 16U, NULL,
                                   fname, out_host, out_host_sz, out_host_len)) {
        return 1;
    }
    return 0;
}

static int vfs_is_gpu_ro_vpath(const char *vpath) {
    if (g_state.gpu_enabled == 0U || !vpath || vpath[0] != '/') {
        return 0;
    }
    size_t vlen = u_strlen(vpath);
    if (vpath[1] == 't' && g_state.gpu_sock[0] == '/' &&
        ((vlen == 21U && u_memcmp(vpath, "/tmp/.uproot-gpu.sock", 21U) == 0) ||
         (vlen == 24U && u_memcmp(vpath, "/tmp/.uproot-gpu.sock.mc", 24U) == 0))) {
        return 1;
    }
    if (vlen < 16U || vlen > 52U || vpath[1] != 'u') {
        return 0;
    }
    if ((vlen == (sizeof("/usr/lib/.uproot/libEGL_uproot.so.0") - 1U) &&
         u_memcmp(vpath, "/usr/lib/.uproot/libEGL_uproot.so.0",
                  sizeof("/usr/lib/.uproot/libEGL_uproot.so.0") - 1U) == 0) ||
        (vlen == (sizeof("/usr/lib/.uproot/libvulkan_uproot.so") - 1U) &&
         u_memcmp(vpath, "/usr/lib/.uproot/libvulkan_uproot.so",
                  sizeof("/usr/lib/.uproot/libvulkan_uproot.so") - 1U) == 0)) {
        return 1;
    }
    if (vfs_is_vaapi_driver_vpath(vpath, vlen) || vfs_is_mc_lib_vpath(vpath, vlen)) {
        return 1;
    }
    if ((g_state.gpu_enabled & 2U) != 0U && vfs_is_direct_egl_vpath(vpath, vlen)) {
        return 1;
    }
    return 0;
}

/* Virtual GPU vproc files/dirs served synthetically by vproc.c (must not fail
 * with -EACCES if a lower OverlayFS directory like /usr/lib/.uproot has mode 0000). */
static int vfs_is_gpu_vproc_vpath(const char *vpath, size_t vlen) {
    if (g_state.gpu_enabled == 0U || !vpath || vlen < 16U || vpath[0] != '/') {
        return 0;
    }
    if (vpath[1] == 'u' &&
        (g_state.gpu_egl_lib[0] == '/' || g_state.gpu_vk_icd[0] == '/') &&
        vlen == 16U && u_memcmp(vpath, "/usr/lib/.uproot", 16U) == 0) {
        return 1;
    }
    if (vpath[1] == 'e') {
        if (g_state.gpu_egl_lib[0] == '/' &&
            vlen == 38U && u_memcmp(vpath, "/etc/glvnd/egl_vendor.d/00_uproot.json", 38U) == 0) {
            return 1;
        }
        if (g_state.gpu_vk_icd[0] == '/' &&
            vlen == 36U && u_memcmp(vpath, "/etc/vulkan/icd.d/00_uproot_icd.json", 36U) == 0) {
            return 1;
        }
    }
    return 0;
}

/* Virtual GPU paths (ICDs, sockets, virtual ICD dirs/JSONs) that must short-circuit
 * before OverlayFS lowerdir traversal when GPU mode is enabled. */
static int vfs_is_gpu_virtual_vpath(const char *vpath, size_t vlen, int include_icd_dirs) {
    if (g_state.gpu_enabled == 0U || !vpath || vlen < 10U || vpath[0] != '/') {
        return 0;
    }
    if (vpath[1] == 'u') {
        if ((vlen == 16U && u_memcmp(vpath, "/usr/lib/.uproot", 16U) == 0) ||
            (vlen > 17U && u_memcmp(vpath, "/usr/lib/.uproot/", 17U) == 0)) {
            return 1;
        }
        if (vfs_is_vaapi_driver_vpath(vpath, vlen) ||
            vfs_is_mc_lib_vpath(vpath, vlen)) {
            return 1;
        }
        if ((g_state.gpu_enabled & 2U) != 0U &&
            g_state.gpu_egl_lib[0] == '/' &&
            vfs_is_direct_egl_vpath(vpath, vlen)) {
            return 1;
        }
    } else if (vpath[1] == 'e') {
        if (g_state.gpu_egl_lib[0] == '/') {
            if (vlen == 38U &&
                u_memcmp(vpath, "/etc/glvnd/egl_vendor.d/00_uproot.json", 38U) == 0) {
                return 1;
            }
            if (include_icd_dirs &&
                ((vlen == 10U && u_memcmp(vpath, "/etc/glvnd", 10U) == 0) ||
                 (vlen == 23U && u_memcmp(vpath, "/etc/glvnd/egl_vendor.d", 23U) == 0))) {
                return 1;
            }
        }
        if (g_state.gpu_vk_icd[0] == '/') {
            if (vlen == 36U &&
                u_memcmp(vpath, "/etc/vulkan/icd.d/00_uproot_icd.json", 36U) == 0) {
                return 1;
            }
            if (include_icd_dirs &&
                ((vlen == 11U && u_memcmp(vpath, "/etc/vulkan", 11U) == 0) ||
                 (vlen == 17U && u_memcmp(vpath, "/etc/vulkan/icd.d", 17U) == 0))) {
                return 1;
            }
        }
    } else if (vpath[1] == 't' && g_state.gpu_sock[0] == '/') {
        if ((vlen == 21U && u_memcmp(vpath, "/tmp/.uproot-gpu.sock", 21U) == 0) ||
            (vlen == 24U && u_memcmp(vpath, "/tmp/.uproot-gpu.sock.mc", 24U) == 0)) {
            return 1;
        }
    }
    return 0;
}

static int vfs_map_gpu_vpath(
    const char *vpath,
    size_t      vlen,
    char       *out_host,
    size_t      out_host_sz,
    size_t     *out_host_len,
    int        *out_passthrough
) {
    if (g_state.gpu_enabled == 0U || vlen < 16U || vlen > 52U ||
        (vpath[1] != 'u' && vpath[1] != 't')) {
        return 0;
    }
    const char *target = NULL;
    if (vlen == (sizeof("/usr/lib/.uproot/libEGL_uproot.so.0") - 1U) &&
        u_memcmp(vpath, "/usr/lib/.uproot/libEGL_uproot.so.0",
                 sizeof("/usr/lib/.uproot/libEGL_uproot.so.0") - 1U) == 0 &&
        g_state.gpu_egl_lib[0] == '/') {
        target = g_state.gpu_egl_lib;
    } else if (vlen == (sizeof("/tmp/.uproot-gpu.sock") - 1U) &&
               u_memcmp(vpath, "/tmp/.uproot-gpu.sock",
                        sizeof("/tmp/.uproot-gpu.sock") - 1U) == 0 &&
               g_state.gpu_sock[0] == '/') {
        target = g_state.gpu_sock;
    } else if (vlen == (sizeof("/tmp/.uproot-gpu.sock.mc") - 1U) &&
               u_memcmp(vpath, "/tmp/.uproot-gpu.sock.mc",
                        sizeof("/tmp/.uproot-gpu.sock.mc") - 1U) == 0 &&
               g_state.gpu_sock[0] == '/') {
        size_t slen = u_strlen(g_state.gpu_sock);
        if (slen + 4U > out_host_sz) {
            return -U_ENAMETOOLONG;
        }
        u_memcpy(out_host, g_state.gpu_sock, slen);
        out_host[slen]     = '.';
        out_host[slen + 1] = 'm';
        out_host[slen + 2] = 'c';
        out_host[slen + 3] = '\0';
        if (out_host_len) {
            *out_host_len = slen + 3U;
        }
        if (out_passthrough) {
            *out_passthrough = 1;
        }
        return 1;
    } else if (vlen == (sizeof("/usr/lib/.uproot/libvulkan_uproot.so") - 1U) &&
               u_memcmp(vpath, "/usr/lib/.uproot/libvulkan_uproot.so",
                        sizeof("/usr/lib/.uproot/libvulkan_uproot.so") - 1U) == 0 &&
               g_state.gpu_vk_icd[0] == '/') {
        target = g_state.gpu_vk_icd;
    } else if (vfs_is_vaapi_driver_vpath(vpath, vlen)) {
        if (vfs_resolve_gpu_companion_lib("uproot_drv_video.so", "uproot_drv_video_musl.so",
                                          out_host, out_host_sz, out_host_len)) {
            if (out_passthrough) {
                *out_passthrough = 1;
            }
            return 1;
        }
        return 0;
    } else if (vfs_is_mc_lib_vpath(vpath, vlen)) {
        if (vfs_resolve_gpu_companion_lib("libuproot_mediacodec.so", "libuproot_mediacodec_musl.so",
                                          out_host, out_host_sz, out_host_len)) {
            if (out_passthrough) {
                *out_passthrough = 1;
            }
            return 1;
        }
        return 0;
    } else if ((g_state.gpu_enabled & 2U) != 0U &&
               g_state.gpu_egl_lib[0] == '/' &&
               vfs_is_direct_egl_vpath(vpath, vlen)) {
        target = g_state.gpu_egl_lib;
    }
    if (!target) {
        return 0;
    }
    size_t tlen = u_strlen(target);
    if (tlen + 1U > out_host_sz) {
        return -U_ENAMETOOLONG;
    }
    u_memcpy(out_host, target, tlen + 1U);
    if (out_host_len) {
        *out_host_len = tlen;
    }
    if (out_passthrough) {
        *out_passthrough = 1;
    }
    return 1;
}

static int map_vpath_to_host(
    const char *vpath,
    size_t      vlen,
    char       *out_host,
    size_t      out_host_sz,
    size_t     *out_host_len,
    int        *out_passthrough,
    uint32_t   *out_mode
) {
    if (out_mode) {
        *out_mode = 0U;
    }
    if (g_state.gpu_enabled != 0U) {
        int gr = vfs_map_gpu_vpath(vpath, vlen, out_host, out_host_sz,
                                   out_host_len, out_passthrough);
        if (gr < 0) {
            return gr;
        }
        if (gr > 0) {
            return 0;
        }
    }
    const vfs_cache_meta_t *meta = vfs_cache_meta();
    int meta_ok = meta->ready ? 1 : 0;

    size_t best_dst_len = 0;
    int best_idx = vfs_find_mount(vpath, vlen, &best_dst_len);

    if (vmnt_has_mounts()) {
        int vr = vmnt_map_vpath_to_host(vpath, vlen, (best_idx >= 0) ? best_dst_len : 0U,
                                        out_host, out_host_sz, out_host_len,
                                        out_passthrough, out_mode);
        if (vr < 0) {
            return vr;
        }
        if (vr > 0) {
            return 0;
        }
    }

    if (best_idx >= 0) {
        const ulexec_mount_t *m = &g_state.cfg.mounts[best_idx];
        int has_real = (g_mount_real_src[best_idx][0] == '/') ? 1 : 0;
        const char *eff_src = has_real ? g_mount_real_src[best_idx] : m->src;
        size_t src_len = meta_ok
                         ? (has_real ? (size_t)meta->mount_real_src_len[best_idx]
                                     : (size_t)meta->mount_src_len[best_idx])
                         : vfs_trim_len(eff_src);
        if (src_len == 0U) {
            src_len = vfs_trim_len(eff_src);
        }
        const char *tail;
        size_t      tail_len;

        if (best_dst_len == 1) {
            tail     = (vlen > 1) ? vpath : "";
            tail_len = (vlen > 1) ? vlen : 0;
        } else {
            tail     = vpath + best_dst_len;
            tail_len = vlen - best_dst_len;
        }

        if (out_passthrough) {
            *out_passthrough = meta_ok
                               ? (int)meta->mount_passthrough[best_idx]
                               : vfs_is_passthrough_dst(m->dst, best_dst_len);
        }
        /* Virtual PID 1: map /proc/1 and /proc/1/... to /proc/<init_pid>/... on host /proc. */
        if (g_state.init_pid > 0 &&
            best_dst_len == 5 && u_memcmp(m->dst, "/proc", 5) == 0 &&
            src_len == 5 && u_memcmp(eff_src, "/proc", 5) == 0 &&
            ((vlen == 7 && u_memcmp(vpath, "/proc/1", 7) == 0) ||
             (vlen > 7 && u_memcmp(vpath, "/proc/1/", 8) == 0))) {
            char p1_base[32];
            u_memcpy(p1_base, "/proc/", 6);
            u_fmt_int((int)g_state.init_pid, p1_base + 6, sizeof(p1_base) - 6);
            size_t p1_len = u_strlen(p1_base);
            const char *p1_tail = (vlen > 7) ? (vpath + 7) : "";
            size_t p1_tail_len  = (vlen > 7) ? (vlen - 7) : 0;
            return vfs_join_prefix_tail(p1_base, p1_len, p1_tail, p1_tail_len,
                                        out_host, out_host_sz, out_host_len);
        }
        return vfs_join_prefix_tail(eff_src, src_len, tail, tail_len,
                                    out_host, out_host_sz, out_host_len);
    }

    if (out_passthrough) {
        *out_passthrough = 0;
    }

    if (vfs_overlay_active()) {
        if (g_state.gpu_enabled != 0U && vfs_is_gpu_vproc_vpath(vpath, vlen)) {
            if (out_passthrough) {
                *out_passthrough = 1;
            }
            return ovl_join_upper(vpath, vlen, out_host, out_host_sz, out_host_len);
        }
        return vfs_overlay_map_vpath(vpath, vlen, out_host, out_host_sz, out_host_len, out_mode);
    }

    size_t rlen = meta_ok ? (size_t)meta->rootfs_trim_len : vfs_trim_len(g_state.cfg.rootfs);
    if (rlen == 0) {
        return -U_ENOENT;
    }

    const char *tail     = (vlen > 1) ? vpath : "";
    size_t      tail_len = (vlen > 1) ? vlen : 0;
    return vfs_join_prefix_tail(g_state.cfg.rootfs, rlen, tail, tail_len,
                                out_host, out_host_sz, out_host_len);
}

/*
 * Return 1 if at least one configured mount is marked ULEXEC_MOUNT_RO, else 0.
 */
int vfs_has_ro_mounts(void) {
    const vfs_cache_meta_t *meta = vfs_cache_meta();
    if (meta->ready) {
        return (int)meta->has_ro_mounts;
    }
    uint32_t mc = g_state.cfg.mount_count;
    if (mc == 0U) {
        return 0;
    }
    if (mc > ULEXEC_MAX_MOUNTS) {
        mc = ULEXEC_MAX_MOUNTS;
    }
    for (uint32_t i = 0; i < mc; i++) {
        if (g_state.cfg.mounts[i].flags & ULEXEC_MOUNT_RO) {
            return 1;
        }
    }
    return 0;
}

static int vfs_has_internal_runtime_dirs(void) {
    const vfs_cache_meta_t *meta = vfs_cache_meta();
    if (meta->ready) {
        return (int)meta->has_internal_dirs;
    }
    if (g_state.cfg.sock_dir[0] == '/' && vfs_trim_len(g_state.cfg.sock_dir) > 1U) {
        return 1;
    }
    if (g_state.cfg.shm_dir[0] == '/' && vfs_trim_len(g_state.cfg.shm_dir) > 1U) {
        return 1;
    }
    return 0;
}

/*
 * Return 1 if either a user :ro mount OR an internal runtime dir (sock_dir /
 * shm_dir) requires write/mutation protection.
 */
int vfs_has_protected_paths(void) {
    return (vfs_has_ro_mounts() || vfs_has_internal_runtime_dirs()) ? 1 : 0;
}

/*
 * Return 1 if host_path equals or is under internal
 * runtime directories g_state.cfg.sock_dir or g_state.cfg.shm_dir (or their
 * canonical host realpaths), else 0.
 */
int vfs_is_internal_runtime_host_path(const char *host_path) {
    if (!host_path || host_path[0] != '/') {
        return 0;
    }
    const vfs_cache_meta_t *meta = vfs_cache_meta();
    if (meta->ready && !meta->has_internal_dirs) {
        return 0;
    }
    size_t hlen = vfs_trim_len(host_path);
    if (hlen > 10U && u_memcmp(host_path + hlen - 10U, " (deleted)", 10U) == 0) {
        hlen -= 10U;
        while (hlen > 1U && host_path[hlen - 1U] == '/') {
            hlen--;
        }
    }

    const char *dirs[4] = {
        g_state.cfg.sock_dir,
        g_sock_dir_real,
        g_state.cfg.shm_dir,
        g_shm_dir_real
    };
    const size_t dlens[4] = {
        (size_t)meta->sock_dir_len,
        (size_t)meta->sock_dir_real_len,
        (size_t)meta->shm_dir_len,
        (size_t)meta->shm_dir_real_len
    };
    for (int i = 0; i < 4; i++) {
        const char *d = dirs[i];
        if (!d || d[0] != '/') {
            continue;
        }
        size_t dlen = meta->ready ? dlens[i] : vfs_trim_len(d);
        if (dlen <= 1U) {
            continue;
        }
        if (vfs_prefix_match(host_path, hlen, d, dlen)) {
            if (vmnt_is_tmpfs_host_path(host_path, hlen)) {
                return 0;
            }
            return 1;
        }
    }
    return 0;
}

/*
 * W7-2: Unforgeable check for an unlinked emulated guest memfd backing file
 * (<shm_dir>/.tdmemfd_<digit>... (deleted)). Matches strictly when parent dir
 * equals g_state.cfg.shm_dir or g_shm_dir_real (exact, never a subdir) and
 * basename starts with ".tdmemfd_" followed immediately by an ASCII digit
 * (strictly excluding ".tdmemfd_vp_*", ".cred_*", "vshm_*", etc.).
 */
int vfs_is_unlinked_guest_memfd_path(const char *host_path) {
    if (!host_path || host_path[0] != '/') {
        return 0;
    }
    size_t len = u_strlen(host_path);
    if (len <= 10U || u_memcmp(host_path + len - 10U, " (deleted)", 10U) != 0) {
        return 0;
    }
    size_t end = len - 10U;
    size_t slash = end;
    while (slash > 0U && host_path[slash - 1U] != '/') {
        slash--;
    }
    if (slash == 0U) {
        return 0;
    }
    size_t slash_idx = slash - 1U;
    const char *base = host_path + slash;
    size_t base_len = end - slash;
    if (base_len < 10U ||
        u_memcmp(base, ".tdmemfd_", 9U) != 0 ||
        base[9] < '0' || base[9] > '9') {
        return 0;
    }
    size_t dir_len = slash_idx;
    while (dir_len > 1U && host_path[dir_len - 1U] == '/') {
        dir_len--;
    }
    if (dir_len <= 1U) {
        return 0;
    }
    const vfs_cache_meta_t *meta = vfs_cache_meta();
    const char *dirs[2] = {
        g_state.cfg.shm_dir,
        g_shm_dir_real
    };
    const size_t dlens[2] = {
        (size_t)meta->shm_dir_len,
        (size_t)meta->shm_dir_real_len
    };
    for (int i = 0; i < 2; i++) {
        const char *d = dirs[i];
        if (!d || d[0] != '/') {
            continue;
        }
        size_t dlen = meta->ready ? dlens[i] : vfs_trim_len(d);
        if (dlen > 1U && dir_len == dlen && u_memcmp(host_path, d, dlen) == 0) {
            return 1;
        }
    }
    return 0;
}

/*
 * Return 1 if normalized virtual container path vpath directly falls under a
 * mount marked ULEXEC_MOUNT_RO (longest-dst-prefix precedence).
 */
static int vfs_is_ro_vpath_direct(const char *vpath) {
    if (!vpath || vpath[0] != '/') {
        return 0;
    }
    const vfs_cache_meta_t *meta = vfs_cache_meta();
    if (meta->ready && !meta->has_ro_mounts) {
        return 0;
    }
    size_t vlen = vfs_trim_len(vpath);
    int best_idx = vfs_cache_find_mount(vpath, vlen, NULL);
    if (best_idx >= 0) {
        return meta->ready
               ? (int)meta->mount_ro[best_idx]
               : ((g_state.cfg.mounts[best_idx].flags & ULEXEC_MOUNT_RO) ? 1 : 0);
    }
    return 0;
}

/*
 * Return 1 if host_path falls under an internal runtime dir (sock_dir / shm_dir)
 * OR a host bind-mount source (m->src or canonical g_mount_real_src[i]) marked
 * ULEXEC_MOUNT_RO, else 0.
 */
int vfs_is_ro_host_path(const char *host_path) {
    if (!host_path || host_path[0] != '/') {
        return 0;
    }
    /* Always block guest mutations into sock_dir / shm_dir
     * (even when 0 user :ro mounts are configured). */
    if (vfs_is_internal_runtime_host_path(host_path)) {
        return 1;
    }
    const vfs_cache_meta_t *meta = vfs_cache_meta();
    int meta_ok = meta->ready ? 1 : 0;
    if (meta_ok && !meta->has_ro_mounts) {
        return 0;
    }
    uint32_t mc = g_state.cfg.mount_count;
    if (mc == 0U) {
        return 0;
    }
    if (mc > ULEXEC_MAX_MOUNTS) {
        mc = ULEXEC_MAX_MOUNTS;
    }

    size_t hlen = vfs_trim_len(host_path);
    if (hlen > 10U && u_memcmp(host_path + hlen - 10U, " (deleted)", 10U) == 0) {
        hlen -= 10U;
        while (hlen > 1U && host_path[hlen - 1U] == '/') {
            hlen--;
        }
    }

    int    best_idx     = -1;
    size_t best_src_len = 0;
    int    best_is_ro   = 0;

    for (uint32_t i = 0; i < mc; i++) {
        const ulexec_mount_t *m = &g_state.cfg.mounts[i];
        if (m->src[0] != '/' || m->dst[0] != '/') {
            continue;
        }
        int is_ro = meta_ok ? (int)meta->mount_ro[i]
                            : ((m->flags & ULEXEC_MOUNT_RO) ? 1 : 0);
        size_t slen = meta_ok ? (size_t)meta->mount_src_len[i] : vfs_trim_len(m->src);
        if (slen > 0U && vfs_prefix_match(host_path, hlen, m->src, slen)) {
            if (best_idx < 0 || slen > best_src_len ||
                (slen == best_src_len && (is_ro || !best_is_ro))) {
                best_idx     = (int)i;
                best_src_len = slen;
                best_is_ro   = is_ro;
            }
        }
        if (g_mount_real_src[i][0] == '/') {
            size_t rslen = meta_ok ? (size_t)meta->mount_real_src_len[i]
                                   : vfs_trim_len(g_mount_real_src[i]);
            if (rslen > 0U && vfs_prefix_match(host_path, hlen, g_mount_real_src[i], rslen)) {
                if (best_idx < 0 || rslen > best_src_len ||
                    (rslen == best_src_len && (is_ro || !best_is_ro))) {
                    best_idx     = (int)i;
                    best_src_len = rslen;
                    best_is_ro   = is_ro;
                }
            }
        }
    }

    if (best_idx < 0 || !best_is_ro) {
        return 0;
    }

    /* If rootfs or upper_dir is a strictly more specific host prefix than the
     * matched mount, host_path lives inside container rootfs/upperdir (RW),
     * not the RO mount. */
    size_t rlen = meta_ok ? (size_t)meta->rootfs_trim_len : vfs_trim_len(g_state.cfg.rootfs);
    if (rlen > best_src_len &&
        vfs_prefix_match(host_path, hlen, g_state.cfg.rootfs, rlen)) {
        return 0;
    }
    if (vfs_overlay_active()) {
        size_t ulen = meta_ok ? (size_t)meta->upper_trim_len : vfs_trim_len(g_state.cfg.upper_dir);
        if (ulen > best_src_len &&
            vfs_prefix_match(host_path, hlen, g_state.cfg.upper_dir, ulen)) {
            return 0;
        }
        if (g_upper_dir_real[0] == '/') {
            size_t rulen = meta_ok ? (size_t)meta->upper_real_len : vfs_trim_len(g_upper_dir_real);
            if (rulen > best_src_len &&
                vfs_prefix_match(host_path, hlen, g_upper_dir_real, rulen)) {
                return 0;
            }
        }
    }
    return 1;
}

/*
 * Return 1 if OverlayFS is active and host_path lies inside the shared
 * immutable OCI lowerdir (g_state.cfg.rootfs or g_rootfs_real), excluding
 * upper_dir and any more-specific RW bind mounts.
 */
int vfs_is_overlay_lower_host_path(const char *host_path) {
    if (!vfs_overlay_active() || !host_path || host_path[0] != '/') {
        return 0;
    }
    const vfs_cache_meta_t *meta = vfs_cache_meta();
    int meta_ok = meta->ready ? 1 : 0;

    size_t hlen = vfs_trim_len(host_path);
    if (hlen > 10U && u_memcmp(host_path + hlen - 10U, " (deleted)", 10U) == 0) {
        hlen -= 10U;
        while (hlen > 1U && host_path[hlen - 1U] == '/') {
            hlen--;
        }
    }

    size_t matched_len = 0U;
    size_t rlen = meta_ok ? (size_t)meta->rootfs_trim_len : vfs_trim_len(g_state.cfg.rootfs);
    if (rlen > 0U && vfs_prefix_match(host_path, hlen, g_state.cfg.rootfs, rlen)) {
        matched_len = rlen;
    }
    if (g_rootfs_real[0] == '/') {
        size_t rrlen = meta_ok ? (size_t)meta->rootfs_real_len : vfs_trim_len(g_rootfs_real);
        if (rrlen > matched_len && vfs_prefix_match(host_path, hlen, g_rootfs_real, rrlen)) {
            matched_len = rrlen;
        }
    }
    uint32_t nlow = ovl_lower_count();
    for (uint32_t li = 1U; li < nlow; li++) {
        size_t llen = ovl_lower_len(li);
        if (llen > matched_len && vfs_prefix_match(host_path, hlen, g_state.ovl_lowers[li], llen)) {
            matched_len = llen;
        }
        if (g_ovl_lower_real[li][0] == '/') {
            size_t rllen = g_ovl_lower_real_len[li];
            if (rllen > matched_len &&
                vfs_prefix_match(host_path, hlen, g_ovl_lower_real[li], rllen)) {
                matched_len = rllen;
            }
        }
    }
    if (matched_len == 0U) {
        return 0;
    }

    /* Exclude upper_dir if nested under rootfs. */
    size_t ulen = meta_ok ? (size_t)meta->upper_trim_len : vfs_trim_len(g_state.cfg.upper_dir);
    if (ulen > matched_len && vfs_prefix_match(host_path, hlen, g_state.cfg.upper_dir, ulen)) {
        return 0;
    }
    if (g_upper_dir_real[0] == '/') {
        size_t rulen = meta_ok ? (size_t)meta->upper_real_len : vfs_trim_len(g_upper_dir_real);
        if (rulen > matched_len && vfs_prefix_match(host_path, hlen, g_upper_dir_real, rulen)) {
            return 0;
        }
    }

    /* Exclude strictly more-specific RW bind mounts. */
    uint32_t mc = g_state.cfg.mount_count;
    if (mc > ULEXEC_MAX_MOUNTS) {
        mc = ULEXEC_MAX_MOUNTS;
    }
    for (uint32_t i = 0; i < mc; i++) {
        const ulexec_mount_t *m = &g_state.cfg.mounts[i];
        int is_ro = meta_ok ? (int)meta->mount_ro[i]
                            : ((m->flags & ULEXEC_MOUNT_RO) ? 1 : 0);
        if (is_ro || m->src[0] != '/') {
            continue;
        }
        size_t slen = meta_ok ? (size_t)meta->mount_src_len[i] : vfs_trim_len(m->src);
        if (slen > matched_len && vfs_prefix_match(host_path, hlen, m->src, slen)) {
            return 0;
        }
        if (g_mount_real_src[i][0] == '/') {
            size_t rslen = meta_ok ? (size_t)meta->mount_real_src_len[i]
                                   : vfs_trim_len(g_mount_real_src[i]);
            if (rslen > matched_len && vfs_prefix_match(host_path, hlen, g_mount_real_src[i], rslen)) {
                return 0;
            }
        }
    }
    return 1;
}

int vfs_overlay_fd_is_lower(int fd) {
    if (!vfs_overlay_active() || fd < 0) {
        return 0;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return 1; /* Fail closed when scratch is exhausted. */
    }
    char fd_path[48];
    u_memcpy(fd_path, "/proc/self/fd/", 14U);
    u_fmt_int(fd, fd_path + 14, sizeof(fd_path) - 14U);
    long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)fd_path,
                         (long)(uintptr_t)sc->path_a, (long)(sizeof(sc->path_a) - 1U), 0, 0);
    int res = 0;
    if (n == -U_ENAMETOOLONG || n >= (long)(sizeof(sc->path_a) - 1U)) {
        res = 1; /* Fail closed on truncation. */
    } else if (n > 0 && sc->path_a[0] == '/') {
        sc->path_a[n] = '\0';
        if (vfs_is_unlinked_guest_memfd_path(sc->path_a)) {
            res = 0;
        } else {
            res = vfs_is_overlay_lower_host_path(sc->path_a);
        }
    }
    ulexec_release_scratch(sc);
    return res;
}

static inline size_t vfs_match_proot_l2s_prefix(
    const char *buf,
    size_t      len,
    const char *pfx,
    size_t      plen
) {
    if (!pfx || plen <= 1U) {
        return 0U;
    }
    if (len > plen + 6U &&
        u_memcmp(buf, pfx, plen) == 0 &&
        u_memcmp(buf + plen, "/.l2s/", 6U) == 0) {
        return plen;
    }
    /* Android /data/data/<pkg> <-> /data/user/0/<pkg> alias (strictly /.l2s/ only). */
    if (plen > 11U &&
        u_memcmp(pfx, "/data/data/", 11U) == 0) {
        size_t mlen = plen + 2U;
        if (len > mlen + 6U &&
            u_memcmp(buf, "/data/user/0/", 13U) == 0 &&
            u_memcmp(buf + 13U, pfx + 11U, plen - 11U) == 0 &&
            u_memcmp(buf + mlen, "/.l2s/", 6U) == 0) {
            return mlen;
        }
    } else if (plen > 13U &&
               u_memcmp(pfx, "/data/user/0/", 13U) == 0) {
        size_t mlen = plen - 2U;
        if (len > mlen + 6U &&
            u_memcmp(buf, "/data/data/", 11U) == 0 &&
            u_memcmp(buf + 11U, pfx + 13U, plen - 13U) == 0 &&
            u_memcmp(buf + mlen, "/.l2s/", 6U) == 0) {
            return mlen;
        }
    }
    return 0U;
}

/*
 * Strip a host rootfs / OverlayFS layer prefix from a PRoot link2symlink
 * absolute symlink target ("<host_rootfs>/.l2s/<rest>" -> "/.l2s/<rest>").
 *
 * Security boundary: ONLY rewrites when buf strictly starts with a configured
 * rootfs/lower/upper prefix (or Android /data/data <-> /data/user/0 alias of it,
 * length > 1) followed immediately by "/.l2s/" and a non-empty suffix.
 * Never strips any other host path.
 */
__attribute__((noinline)) size_t vfs_strip_proot_l2s_host_prefix(char *buf, size_t len) {
    if (!buf || len <= 6U || buf[0] != '/') {
        return len;
    }

    const vfs_cache_meta_t *meta = vfs_cache_meta();
    int meta_ok = meta->ready ? 1 : 0;

    size_t best_plen = 0U;

    if (g_state.cfg.rootfs[0] == '/') {
        size_t plen = meta_ok ? (size_t)meta->rootfs_trim_len
                              : vfs_trim_len(g_state.cfg.rootfs);
        size_t mlen = vfs_match_proot_l2s_prefix(buf, len, g_state.cfg.rootfs, plen);
        if (mlen > best_plen) {
            best_plen = mlen;
        }
    }
    if (g_rootfs_real[0] == '/') {
        size_t plen = meta_ok ? (size_t)meta->rootfs_real_len
                              : vfs_trim_len(g_rootfs_real);
        size_t mlen = vfs_match_proot_l2s_prefix(buf, len, g_rootfs_real, plen);
        if (mlen > best_plen) {
            best_plen = mlen;
        }
    }

    if (vfs_overlay_active()) {
        if (g_state.cfg.upper_dir[0] == '/') {
            size_t plen = meta_ok ? (size_t)meta->upper_trim_len
                                  : vfs_trim_len(g_state.cfg.upper_dir);
            size_t mlen = vfs_match_proot_l2s_prefix(buf, len, g_state.cfg.upper_dir, plen);
            if (mlen > best_plen) {
                best_plen = mlen;
            }
        }
        if (g_upper_dir_real[0] == '/') {
            size_t plen = meta_ok ? (size_t)meta->upper_real_len
                                  : vfs_trim_len(g_upper_dir_real);
            size_t mlen = vfs_match_proot_l2s_prefix(buf, len, g_upper_dir_real, plen);
            if (mlen > best_plen) {
                best_plen = mlen;
            }
        }
        uint32_t nlow = ovl_lower_count();
        for (uint32_t li = 0U; li < nlow; li++) {
            if (g_state.ovl_lowers[li][0] == '/') {
                size_t plen = g_state.ovl_lower_lens[li];
                if (plen == 0U) {
                    plen = vfs_trim_len(g_state.ovl_lowers[li]);
                }
                while (plen > 1U && g_state.ovl_lowers[li][plen - 1U] == '/') {
                    plen--;
                }
                size_t mlen = vfs_match_proot_l2s_prefix(buf, len, g_state.ovl_lowers[li], plen);
                if (mlen > best_plen) {
                    best_plen = mlen;
                }
            }
            if (g_ovl_lower_real[li][0] == '/') {
                size_t plen = (g_ovl_lower_real_len[li] > 0U)
                              ? g_ovl_lower_real_len[li]
                              : vfs_trim_len(g_ovl_lower_real[li]);
                size_t mlen = vfs_match_proot_l2s_prefix(buf, len, g_ovl_lower_real[li], plen);
                if (mlen > best_plen) {
                    best_plen = mlen;
                }
            }
        }
    }

    if (best_plen > 1U && best_plen + 6U < len) {
        /* Reject empty tail or any ".." path component after "/.l2s/" so
         * targets like "<rootfs>/.l2s/../t/plain.txt" are not normalized. */
        const char *rest = buf + best_plen + 6U;
        size_t rlen = len - best_plen - 6U;
        size_t ri = 0U;
        int has_comp = 0;
        while (ri < rlen) {
            while (ri < rlen && rest[ri] == '/') {
                ri++;
            }
            if (ri >= rlen) {
                break;
            }
            size_t cs = ri;
            while (ri < rlen && rest[ri] != '/') {
                ri++;
            }
            size_t cl = ri - cs;
            if (cl == 2U && rest[cs] == '.' && rest[cs + 1U] == '.') {
                return len;
            }
            has_comp = 1;
        }
        if (!has_comp) {
            return len;
        }
        size_t new_len = len - best_plen;
        u_memmove(buf, buf + best_plen, new_len);
        buf[new_len] = '\0';
        return new_len;
    }
    return len;
}

/* Parse a non-negative decimal integer segment up to '/' or '\0'. */
static int vfs_parse_uint_seg(const char *s, size_t len, int *out_val) {
    if (len == 0U || len > 10U) {
        return -1;
    }
    uint64_t val = 0;
    for (size_t i = 0; i < len; i++) {
        if (s[i] < '0' || s[i] > '9') {
            return -1;
        }
        val = val * 10ULL + (uint64_t)(s[i] - '0');
        if (val > 2147483647ULL) {
            return -1;
        }
    }
    *out_val = (int)val;
    return 0;
}

/* Join absolute host base path with optional subpath, resolving "." and ".." safely. */
static int vfs_normalize_host_join(
    const char *base,
    const char *subpath,
    char       *out,
    size_t      out_sz
) {
    if (!base || base[0] != '/' || out_sz < 2U) {
        return -U_EINVAL;
    }
    out[0] = '/';
    out[1] = '\0';
    size_t cur_len = 1U;

    const char *parts[2] = { base, (subpath && subpath[0] != '\0') ? subpath : NULL };
    for (int pi = 0; pi < 2; pi++) {
        const char *p = parts[pi];
        if (!p) {
            continue;
        }
        while (*p != '\0') {
            while (*p == '/') p++;
            if (*p == '\0') break;
            const char *start = p;
            while (*p != '\0' && *p != '/') p++;
            size_t clen = (size_t)(p - start);
            if (clen == 1U && start[0] == '.') {
                continue;
            }
            if (clen == 2U && start[0] == '.' && start[1] == '.') {
                cur_len = vfs_vpath_pop(out, cur_len);
                continue;
            }
            size_t need = (cur_len == 1U) ? (1U + clen) : (cur_len + 1U + clen);
            if (need >= out_sz) {
                return -U_ENAMETOOLONG;
            }
            if (cur_len > 1U) {
                out[cur_len++] = '/';
            }
            u_memcpy(out + cur_len, start, clen);
            cur_len += clen;
            out[cur_len] = '\0';
        }
    }
    return 0;
}

/*
 * In-place compaction of redundant "." components and repeated "/" separators
 * without altering ".." components. Never writes past buf[0..len).
 * Sets *out_is_abs = 1 if buf originally started with '/', and *out_dir_hint = 1
 * if buf ended with '/' or "/." (or was ".").
 */
static size_t vfs_compact_dot_slashes(
    char  *buf,
    size_t len,
    int   *out_is_abs,
    int   *out_dir_hint
) {
    int is_abs   = (len > 0U && buf[0] == '/') ? 1 : 0;
    int dir_hint = 0;
    if (out_is_abs) {
        *out_is_abs = is_abs;
    }

    size_t r = 0U;
    size_t w = 0U;
    while (r < len) {
        while (r < len && buf[r] == '/') {
            r++;
        }
        if (r >= len) {
            dir_hint = 1;
            break;
        }
        size_t cs = r;
        while (r < len && buf[r] != '/') {
            r++;
        }
        size_t cl = r - cs;
        if (cl == 1U && buf[cs] == '.') {
            if (r >= len) {
                dir_hint = 1;
            }
            continue;
        }
        if (w > 0U) {
            buf[w++] = '/';
        }
        if (w != cs) {
            u_memmove(buf + w, buf + cs, cl);
        }
        w += cl;
        dir_hint = 0;
    }

    if (out_dir_hint) {
        *out_dir_hint = dir_hint;
    }
    return w;
}

/*
 * Walk an absolute host base path plus optional subpath component-by-component
 * on the host filesystem, normalizing "." / ".." and following host symlinks
 * (up to VFS_MAX_SYMLINKS hops).
 *
 * Uses caller-provided scratch buffers (cur_host, rem_buf, link_buf) so stack
 * usage stays minimal in SIGSYS contexts.
 * If out_hit_ro != NULL, sets *out_hit_ro = 1 if any pre-follow final entry,
 * the final resolved host path, or its parent directory (unless exempted as a
 * more-specific RW mount/rootfs) falls under a ULEXEC_MOUNT_RO host mount.
 */
static int vfs_walk_host_path(
    const char *base_host,
    const char *subpath,
    int         follow_final,
    char       *cur_host,
    size_t      cur_cap,
    char       *rem_buf,
    size_t      rem_cap,
    char       *link_buf,
    size_t      link_cap,
    int        *out_hit_ro
) {
    if (out_hit_ro) {
        *out_hit_ro = 0;
    }
    if (!base_host || base_host[0] != '/' ||
        cur_cap < 2U || rem_cap < 2U || link_cap < 2U) {
        return -U_EINVAL;
    }

    int nr = vfs_normalize_host_join(base_host, NULL, cur_host, cur_cap);
    if (nr != 0) {
        return nr;
    }
    size_t cur_len = u_strlen(cur_host);

    if (!subpath || subpath[0] == '\0') {
        if (out_hit_ro &&
            (vfs_is_ro_host_path(cur_host) || vfs_is_overlay_lower_host_path(cur_host))) {
            *out_hit_ro = 1;
        }
        return 0;
    }

    size_t sub_len = u_strlen(subpath);
    if (sub_len >= rem_cap) {
        return -U_ENAMETOOLONG;
    }
    u_memcpy(rem_buf, subpath, sub_len);
    int sub_dir_hint = 0;
    size_t compact_sub = vfs_compact_dot_slashes(rem_buf, sub_len, NULL, &sub_dir_hint);
    int sub_trailing = (sub_dir_hint && compact_sub > 0U) ? 1 : 0;
    if (compact_sub + (size_t)sub_trailing >= rem_cap) {
        return -U_ENAMETOOLONG;
    }
    size_t total_sub = compact_sub + (size_t)sub_trailing;
    size_t rem_pos = (rem_cap - 1U) - total_sub;
    if (compact_sub > 0U) {
        u_memmove(rem_buf + rem_pos, rem_buf, compact_sub);
    }
    if (sub_trailing) {
        rem_buf[rem_pos + compact_sub] = '/';
    }
    rem_buf[rem_cap - 1U] = '\0';

    int    hops                = 0;
    int    had_trailing_slash  = (compact_sub == 0U && sub_dir_hint) ? 1 : 0;
    int    uphl_final_followed = 0;
    size_t uphl_allow_start    = 0U;
    size_t uphl_allow_end      = 0U;

    for (;;) {
        while (rem_buf[rem_pos] == '/') {
            rem_pos++;
        }
        if (rem_buf[rem_pos] == '\0') {
            break;
        }

        size_t comp_start = rem_pos;
        while (rem_buf[rem_pos] != '\0' && rem_buf[rem_pos] != '/') {
            rem_pos++;
        }
        size_t comp_len = rem_pos - comp_start;
        const char *comp = rem_buf + comp_start;

        int followed_by_slash = (rem_buf[rem_pos] == '/') ? 1 : 0;
        size_t peek = rem_pos;
        while (rem_buf[peek] == '/') {
            peek++;
        }
        int has_more = (rem_buf[peek] != '\0') ? 1 : 0;

        if (!has_more && followed_by_slash) {
            had_trailing_slash = 1;
        }

        if (comp_len == 1U && comp[0] == '.') {
            continue;
        }
        if (comp_len == 2U && comp[0] == '.' && comp[1] == '.') {
            cur_len = vfs_vpath_pop(cur_host, cur_len);
            continue;
        }

        int uphl_allowed = (comp_start >= uphl_allow_start && comp_start < uphl_allow_end) ? 1 : 0;
        if (!uphl_allowed && vfs_is_uphl_reserved_comp(comp, comp_len)) {
            return -U_ENOENT;
        }

        size_t need = (cur_len == 1U) ? (1U + comp_len) : (cur_len + 1U + comp_len);
        if (need >= cur_cap) {
            return -U_ENAMETOOLONG;
        }
        if (cur_len > 1U) {
            cur_host[cur_len++] = '/';
        }
        u_memcpy(cur_host + cur_len, comp, comp_len);
        cur_len += comp_len;
        cur_host[cur_len] = '\0';

        if (uphl_allowed && has_more && vfs_is_uphl_data_comp(comp, comp_len)) {
            struct u_stat bst;
            return (vfs_rel_newfstatat(cur_host, &bst, U_AT_SYMLINK_NOFOLLOW) == 0)
                   ? -U_ENOTDIR : -U_ENOENT;
        }

        int should_follow = has_more ||
                            (followed_by_slash && follow_final != VFS_NOFOLLOW_PARENT) ||
                            (follow_final == VFS_FOLLOW_FINAL);
        int try_uphl_nofollow = (!should_follow &&
                                 !uphl_final_followed &&
                                 follow_final == VFS_NOFOLLOW_FINAL &&
                                 (g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM)) ? 1 : 0;

        /* Record RO hit on pre-follow final component (e.g. symlink inside RO mount or lowerdir). */
        if (!has_more && out_hit_ro &&
            (vfs_is_ro_host_path(cur_host) || vfs_is_overlay_lower_host_path(cur_host))) {
            *out_hit_ro = 1;
        }

        if (should_follow || try_uphl_nofollow) {
            long n = vfs_rel_readlinkat(cur_host, link_buf, link_cap - 1U);
            if (n == -U_ENAMETOOLONG || n >= (long)(link_cap - 1U)) {
                if (should_follow) {
                    return -U_ENAMETOOLONG;
                }
                n = -1;
            }
            if (n == 0 && should_follow) {
                return -U_ENOENT;
            }
            if (n > 0) {
                link_buf[n] = '\0';
                int is_uphl_target = ((g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM) &&
                                      vfs_is_uphl_target_str(link_buf)) ? 1 : 0;
                int follow_this = should_follow;
                if (!follow_this && is_uphl_target) {
                    follow_this         = 1;
                    uphl_final_followed = 1;
                }
                if (follow_this) {
                    hops++;
                    if (hops > VFS_MAX_SYMLINKS) {
                        return -U_ELOOP;
                    }
                    if (is_uphl_target && link_buf[0] == '/') {
                        if (!vfs_resolve_uphl_store_target_host(link_buf, cur_host, cur_cap)) {
                            return -U_ENOENT;
                        }
                        if (has_more) {
                            struct u_stat bst;
                            return (vfs_rel_newfstatat(cur_host, &bst, U_AT_SYMLINK_NOFOLLOW) == 0)
                                   ? -U_ENOTDIR : -U_ENOENT;
                        }
                        cur_len = u_strlen(cur_host);
                        continue;
                    }
                    int is_abs = 0;
                    int dir_hint = 0;
                    size_t clen = vfs_compact_dot_slashes(link_buf, (size_t)n, &is_abs, &dir_hint);
                    int need_sep_slash = (dir_hint && clen > 0U && rem_buf[rem_pos] == '\0') ? 1 : 0;
                    if (clen + (size_t)need_sep_slash > rem_pos) {
                        return -U_ENAMETOOLONG;
                    }
                    if (is_abs) {
                        cur_host[0] = '/';
                        cur_host[1] = '\0';
                        cur_len = 1U;
                    } else {
                        cur_len = vfs_vpath_pop(cur_host, cur_len);
                    }
                    if (is_uphl_target) {
                        if (rem_pos > uphl_allow_end) {
                            uphl_allow_end = rem_pos;
                        }
                    } else if (uphl_allow_start < rem_pos) {
                        uphl_allow_start = rem_pos;
                    }
                    if (need_sep_slash) {
                        rem_pos--;
                        rem_buf[rem_pos] = '/';
                    }
                    if (clen > 0U) {
                        rem_pos -= clen;
                        u_memcpy(rem_buf + rem_pos, link_buf, clen);
                    }
                    if (is_uphl_target) {
                        uphl_allow_start = rem_pos;
                    }
                    if (!has_more && !followed_by_slash && !is_abs && clen == 0U && dir_hint) {
                        had_trailing_slash = 1;
                    }
                    continue;
                }
            }
        }
    }

    if (out_hit_ro && !*out_hit_ro) {
        if (vfs_is_ro_host_path(cur_host) || vfs_is_overlay_lower_host_path(cur_host)) {
            *out_hit_ro = 1;
        } else if (cur_len > 1U && cur_len < link_cap) {
            /* Also check parent directory (for O_CREAT / unlink on mount boundary)
             * unless cur_host itself is a more-specific RW mount or container rootfs. */
            u_memcpy(link_buf, cur_host, cur_len + 1U);
            (void)vfs_vpath_pop(link_buf, cur_len);
            if (vfs_is_ro_host_path(link_buf) || vfs_is_overlay_lower_host_path(link_buf)) {
                int is_rw_override = 0;
                const vfs_cache_meta_t *meta = vfs_cache_meta();
                int meta_ok = meta->ready ? 1 : 0;
                if (!vfs_overlay_active()) {
                    size_t rlen = meta_ok ? (size_t)meta->rootfs_trim_len
                                          : vfs_trim_len(g_state.cfg.rootfs);
                    if (rlen > 0U && vfs_prefix_match(cur_host, cur_len, g_state.cfg.rootfs, rlen)) {
                        is_rw_override = 1;
                    }
                } else {
                    size_t ulen = meta_ok ? (size_t)meta->upper_trim_len
                                          : vfs_trim_len(g_state.cfg.upper_dir);
                    if (ulen > 0U && vfs_prefix_match(cur_host, cur_len, g_state.cfg.upper_dir, ulen)) {
                        is_rw_override = 1;
                    }
                }
                uint32_t mc = g_state.cfg.mount_count;
                if (mc > ULEXEC_MAX_MOUNTS) {
                    mc = ULEXEC_MAX_MOUNTS;
                }
                for (uint32_t i = 0; i < mc && !is_rw_override; i++) {
                    const ulexec_mount_t *m = &g_state.cfg.mounts[i];
                    int is_ro = meta_ok ? (int)meta->mount_ro[i]
                                        : ((m->flags & ULEXEC_MOUNT_RO) ? 1 : 0);
                    if (is_ro || m->src[0] != '/') {
                        continue;
                    }
                    size_t slen = meta_ok ? (size_t)meta->mount_src_len[i] : vfs_trim_len(m->src);
                    if (slen > 0U && vfs_prefix_match(cur_host, cur_len, m->src, slen)) {
                        is_rw_override = 1;
                    } else if (g_mount_real_src[i][0] == '/') {
                        size_t rslen = meta_ok ? (size_t)meta->mount_real_src_len[i]
                                               : vfs_trim_len(g_mount_real_src[i]);
                        if (rslen > 0U &&
                            vfs_prefix_match(cur_host, cur_len, g_mount_real_src[i], rslen)) {
                            is_rw_override = 1;
                        }
                    }
                }
                if (!is_rw_override) {
                    *out_hit_ro = 1;
                }
            }
        }
    }

    if (had_trailing_slash && cur_len > 1U && cur_host[cur_len - 1U] != '/') {
        if (cur_len + 2U > cur_cap) {
            return -U_ENAMETOOLONG;
        }
        cur_host[cur_len++] = '/';
        cur_host[cur_len]   = '\0';
    }

    return 0;
}

/*
 * Parse & resolve /proc/<self|thread-self|pid|1>[/task/<tid>]/fd/<N>[/<subpath>],
 * /proc/<self|thread-self|pid|1>[/task/<tid>]/cwd[/<subpath>],
 * /proc/<self|thread-self|pid|1>[/task/<tid>]/root[/<subpath>],
 * /dev/fd/<N>[/<subpath>], and /dev/std{in,out,err}.
 *
 * Walks any subpath component-by-component on the host filesystem (following up
 * to VFS_MAX_SYMLINKS symlink hops) so RW symlinks pointing to RO host paths
 * cannot bypass :ro enforcement.
 */
static __attribute__((noinline)) int vfs_resolve_proc_fd_internal(
    const char *vpath,
    char       *out_host,
    size_t      out_host_sz,
    char       *out_vpath,
    size_t      out_vpath_sz,
    int        *out_fd,
    int        *out_is_ro
) {
    if (out_host && out_host_sz > 0U) out_host[0] = '\0';
    if (out_vpath && out_vpath_sz > 0U) out_vpath[0] = '\0';
    if (out_fd) *out_fd = -1;
    if (out_is_ro) *out_is_ro = 0;

    if (!vpath || vpath[0] != '/') {
        return 0;
    }

    char proc_link[96];
    const char *subpath = NULL;
    int fd_num = -1;

    if (u_strncmp(vpath, "/dev/", 5U) == 0) {
        const char *p = vpath + 5U;
        while (*p == '/') p++;
        if (u_strncmp(p, "fd/", 3U) == 0) {
            p += 3U;
            while (*p == '/') p++;
            const char *fstart = p;
            while (*p != '\0' && *p != '/') p++;
            if (vfs_parse_uint_seg(fstart, (size_t)(p - fstart), &fd_num) != 0) {
                return 0;
            }
            subpath = p;
            u_memcpy(proc_link, "/proc/self/fd/", 14U);
            u_fmt_int(fd_num, proc_link + 14, sizeof(proc_link) - 14U);
        } else if ((u_strncmp(p, "stdin", 5U) == 0 && (p[5] == '\0' || p[5] == '/'))) {
            fd_num = 0;
            subpath = p + 5U;
            u_strcpy_safe(proc_link, sizeof(proc_link), "/proc/self/fd/0");
        } else if ((u_strncmp(p, "stdout", 6U) == 0 && (p[6] == '\0' || p[6] == '/'))) {
            fd_num = 1;
            subpath = p + 6U;
            u_strcpy_safe(proc_link, sizeof(proc_link), "/proc/self/fd/1");
        } else if ((u_strncmp(p, "stderr", 6U) == 0 && (p[6] == '\0' || p[6] == '/'))) {
            fd_num = 2;
            subpath = p + 6U;
            u_strcpy_safe(proc_link, sizeof(proc_link), "/proc/self/fd/2");
        } else {
            return 0;
        }
    } else if (u_strncmp(vpath, "/proc/", 6U) == 0) {
        const char *p = vpath + 6U;
        while (*p == '/') p++;
        const char *wstart = p;
        while (*p != '\0' && *p != '/') p++;
        size_t wlen = (size_t)(p - wstart);
        if (wlen == 0U || *p != '/') {
            return 0;
        }
        while (*p == '/') p++;

        /* Build "/proc/<real_who>". */
        u_memcpy(proc_link, "/proc/", 6U);
        size_t plen = 6U;
        if (wlen == 4U && u_memcmp(wstart, "self", 4U) == 0) {
            u_memcpy(proc_link + plen, "self", 4U);
            plen += 4U;
        } else if (wlen == 11U && u_memcmp(wstart, "thread-self", 11U) == 0) {
            u_memcpy(proc_link + plen, "thread-self", 11U);
            plen += 11U;
        } else {
            int pid_val = 0;
            if (vfs_parse_uint_seg(wstart, wlen, &pid_val) != 0 || pid_val <= 0) {
                return 0;
            }
            if (pid_val == 1 && g_state.init_pid > 0) {
                pid_val = g_state.init_pid;
            }
            u_fmt_int(pid_val, proc_link + plen, sizeof(proc_link) - plen);
            plen = u_strlen(proc_link);
        }
        proc_link[plen] = '\0';

        /* Optional "/task/<tid>/" prefix inside /proc/<who>/ (preserve tid!). */
        if (u_strncmp(p, "task/", 5U) == 0) {
            p += 5U;
            while (*p == '/') p++;
            const char *tstart = p;
            while (*p != '\0' && *p != '/') p++;
            int tid_val = 0;
            if (vfs_parse_uint_seg(tstart, (size_t)(p - tstart), &tid_val) != 0 ||
                tid_val <= 0 || *p != '/') {
                return 0;
            }
            if (tid_val == 1 && g_state.init_pid > 0) {
                tid_val = g_state.init_pid;
            }
            if (plen + 20U >= sizeof(proc_link)) {
                return 0;
            }
            u_memcpy(proc_link + plen, "/task/", 6U);
            plen += 6U;
            u_fmt_int(tid_val, proc_link + plen, sizeof(proc_link) - plen);
            plen = u_strlen(proc_link);
            while (*p == '/') p++;
        }

        if (u_strncmp(p, "fd/", 3U) == 0) {
            p += 3U;
            while (*p == '/') p++;
            const char *fstart = p;
            while (*p != '\0' && *p != '/') p++;
            if (vfs_parse_uint_seg(fstart, (size_t)(p - fstart), &fd_num) != 0) {
                return 0;
            }
            subpath = p;
            if (plen + 16U >= sizeof(proc_link)) {
                return 0;
            }
            u_memcpy(proc_link + plen, "/fd/", 4U);
            plen += 4U;
            u_fmt_int(fd_num, proc_link + plen, sizeof(proc_link) - plen);
        } else if (u_strncmp(p, "cwd", 3U) == 0 && (p[3] == '\0' || p[3] == '/')) {
            subpath = p + 3U;
            if (plen + 5U >= sizeof(proc_link)) {
                return 0;
            }
            u_memcpy(proc_link + plen, "/cwd", 5U);
        } else if (u_strncmp(p, "root", 4U) == 0 && (p[4] == '\0' || p[4] == '/')) {
            subpath = p + 4U;
            if (plen + 6U >= sizeof(proc_link)) {
                return 0;
            }
            u_memcpy(proc_link + plen, "/root", 6U);
        } else {
            return 0;
        }
    } else {
        return 0;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        if (out_is_ro) {
            *out_is_ro = 1;
            return 1;
        }
        return 0;
    }

    int has_ro      = vfs_has_ro_mounts();
    int has_vmnt_ro = (vmnt_has_mounts() && vmnt_has_ro_mounts()) ? 1 : 0;
    int ovl_on      = vfs_overlay_active();
    long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)proc_link,
                         (long)(uintptr_t)sc->path_c, (long)(sizeof(sc->path_c) - 1U), 0, 0);
    if (n == -U_ENAMETOOLONG || n >= (long)(sizeof(sc->path_c) - 1U)) {
        /* Deep path (> 4095 B) truncated or -ENAMETOOLONG -> fail closed when any
         * :ro mount, dynamic RO vmount, or OverlayFS is active; otherwise check sock_dir/shm_dir. */
        if (out_is_ro) {
            if (has_ro || has_vmnt_ro || ovl_on) {
                *out_is_ro = 1;
                ulexec_release_scratch(sc);
                return 1;
            }
            if (n > 0) {
                sc->path_c[n] = '\0';
                if (vfs_is_internal_runtime_host_path(sc->path_c)) {
                    *out_is_ro = 1;
                    ulexec_release_scratch(sc);
                    return 1;
                }
            }
        }
        ulexec_release_scratch(sc);
        return 0;
    }
    if (n <= 0 || sc->path_c[0] != '/') {
        ulexec_release_scratch(sc);
        return 0;
    }
    sc->path_c[n] = '\0';

    /* W7-2: Allow reopening an unlinked guest memfd via /proc/self/fd/<N> (no subpath). */
    if (fd_num >= 0 && (!subpath || subpath[0] == '\0') &&
        vfs_is_unlinked_guest_memfd_path(sc->path_c)) {
        if (out_fd) {
            *out_fd = fd_num;
        }
        if (out_host && out_host_sz > 0U) {
            u_strcpy_safe(out_host, out_host_sz, sc->path_c);
        }
        ulexec_release_scratch(sc);
        return 1;
    }

    int hit_ro = 0;
    int walk_err = vfs_walk_host_path(
        sc->path_c, subpath, VFS_FOLLOW_FINAL,
        sc->path_a, sizeof(sc->path_a),
        sc->path_b, sizeof(sc->path_b),
        sc->misc, sizeof(sc->misc),
        out_is_ro ? &hit_ro : NULL
    );
    if (walk_err != 0) {
        /* Unresolvable host walk (-ENAMETOOLONG, -ELOOP, etc.) -> fail closed
         * when any :ro mount, dynamic RO vmount, or OverlayFS is active, or when sock_dir/shm_dir was hit. */
        if (out_is_ro) {
            if (has_ro || has_vmnt_ro || ovl_on || hit_ro ||
                vfs_is_internal_runtime_host_path(sc->path_c) ||
                vfs_is_internal_runtime_host_path(sc->path_a)) {
                *out_is_ro = 1;
                ulexec_release_scratch(sc);
                return 1;
            }
        }
        ulexec_release_scratch(sc);
        return 0;
    }

    if (out_fd) {
        *out_fd = fd_num;
    }
    if (out_host && out_host_sz > 0U) {
        u_strcpy_safe(out_host, out_host_sz, sc->path_a);
    }
    int mapped_v = (vfs_host_to_virtual(sc->path_a, sc->path_c, sizeof(sc->path_c)) == 0);
    if (out_vpath && out_vpath_sz > 0U && mapped_v) {
        u_strcpy_safe(out_vpath, out_vpath_sz, sc->path_c);
    }
    if (out_is_ro) {
        if (hit_ro || vfs_is_ro_host_path(sc->path_a) ||
            (ovl_on && vfs_is_overlay_lower_host_path(sc->path_a)) ||
            (mapped_v && (vfs_is_ro_vpath_direct(sc->path_c) ||
                          (vmnt_has_mounts() && vmnt_is_ro_vpath(sc->path_c))))) {
            *out_is_ro = 1;
        }
    }

    ulexec_release_scratch(sc);
    return 1;
}

static __attribute__((noinline)) int vfs_check_proc_fd_ro(const char *vpath) {
    char alias_buf[256];
    const char *vp = vpath;
    if (vmnt_has_vproc_mounts()) {
        vp = vmnt_vproc_alias(vpath, alias_buf, sizeof(alias_buf));
    }
    if (u_strncmp(vp, "/proc/", 6U) == 0 || u_strncmp(vp, "/dev/", 5U) == 0) {
        int ro = 0;
        if (vfs_resolve_proc_fd_internal(vp, NULL, 0U, NULL, 0U, NULL, &ro) && ro) {
            return 1;
        }
    }
    return 0;
}

int vfs_resolve_proc_fd_vpath(
    const char *vpath,
    char       *out_vpath,
    size_t      out_sz,
    int        *out_fd
) {
    return vfs_resolve_proc_fd_internal(vpath, NULL, 0U, out_vpath, out_sz, out_fd, NULL);
}

/*
 * Return 1 if normalized virtual container path vpath falls under a mount
 * marked ULEXEC_MOUNT_RO / dynamic MS_RDONLY OR resolves via /proc/.../{fd,cwd,root}
 * or /dev/fd/<N> to a protected :ro mount, dynamic RO mount, OverlayFS lowerdir,
 * or internal runtime dir (sock_dir / shm_dir).
 */
int vfs_is_ro_vpath(const char *vpath) {
    if (!vpath || vpath[0] != '/') {
        return 0;
    }
    if (vfs_is_gpu_ro_vpath(vpath)) {
        return 1;
    }
    if (vmnt_is_ro_vpath(vpath)) {
        return 1;
    }
    int has_ro   = vfs_has_ro_mounts();
    int has_vmnt = vmnt_has_mounts();
    int ovl_on   = vfs_overlay_active();
    /* Fast exit when no :ro mounts, no dynamic mounts, no OverlayFS, and no internal runtime dirs exist. */
    if (!has_ro && !has_vmnt && !ovl_on && !vfs_has_internal_runtime_dirs()) {
        return 0;
    }

    if (has_ro && vfs_is_ro_vpath_direct(vpath)) {
        return 1;
    }

    /* Close /proc/<self|thread-self|pid|1>/fd/<N>[/<subpath>], /proc/.../{cwd,root},
     * mounted proc aliases, and /dev/fd/<N> :ro / dynamic MS_RDONLY / lowerdir bypasses. */
    if (u_strncmp(vpath, "/proc/", 6U) == 0 || u_strncmp(vpath, "/dev/", 5U) == 0 ||
        vmnt_has_vproc_mounts()) {
        if (vfs_check_proc_fd_ro(vpath)) {
            return 1;
        }
    }

    return 0;
}

static void vfs_resolve_dir_realpath(const char *dir, char *out, size_t out_sz) {
    out[0] = '\0';
    if (!dir || dir[0] != '/') {
        return;
    }
    size_t dlen = vfs_trim_len(dir);
    if (dlen <= 1U || dlen >= ULEXEC_MAX_PATH) {
        return;
    }

    char probe[ULEXEC_MAX_PATH];
    u_memcpy(probe, dir, dlen);
    probe[dlen] = '\0';

    /* Walk up to nearest existing ancestor when sock_dir/shm_dir is created lazily. */
    size_t cur_len = dlen;
    long fd = -U_ENOENT;
    for (;;) {
        fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)probe,
                         U_O_PATH | U_O_CLOEXEC, 0, 0, 0);
        if (fd >= 0 || cur_len <= 1U) {
            break;
        }
        size_t i = cur_len - 1U;
        while (i > 0U && probe[i] != '/') {
            i--;
        }
        if (i == 0U) {
            break;
        }
        probe[i] = '\0';
        cur_len = i;
    }
    if (fd < 0) {
        return;
    }

    char fd_path[48];
    u_memcpy(fd_path, "/proc/self/fd/", 14);
    u_fmt_int((int)fd, fd_path + 14, sizeof(fd_path) - 14);
    char rbuf[ULEXEC_MAX_PATH];
    long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)fd_path,
                         (long)(uintptr_t)rbuf, (long)(sizeof(rbuf) - 1U), 0, 0);
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (n <= 0 || rbuf[0] != '/') {
        return;
    }
    rbuf[n] = '\0';

    const char *tail = (cur_len < dlen) ? (dir + cur_len) : "";
    size_t tail_len  = (cur_len < dlen) ? (dlen - cur_len) : 0U;
    size_t rlen      = vfs_trim_len(rbuf);
    char joined[ULEXEC_MAX_PATH];
    if (vfs_join_prefix_tail(rbuf, rlen, tail, tail_len,
                             joined, sizeof(joined), NULL) != 0) {
        return;
    }
    if (u_strcmp(joined, dir) != 0) {
        u_strcpy_safe(out, out_sz, joined);
    }
}

void vfs_init_mounts(void) {
    for (uint32_t i = 0; i < ULEXEC_MAX_MOUNTS; i++) {
        g_mount_real_src[i][0] = '\0';
    }
    g_sock_dir_real[0]  = '\0';
    g_shm_dir_real[0]   = '\0';
    g_rootfs_real[0]    = '\0';
    g_upper_dir_real[0] = '\0';
    for (uint32_t li = 0U; li < ULEXEC_MAX_OVL_LOWERS; li++) {
        g_ovl_lower_real[li][0]  = '\0';
        g_ovl_lower_real_len[li] = 0U;
    }

    if (!(g_state.cfg.flags & ULEXEC_FLAG_CANONICAL_PATHS)) {
        uint32_t mc = g_state.cfg.mount_count;
        if (mc > ULEXEC_MAX_MOUNTS) {
            mc = ULEXEC_MAX_MOUNTS;
        }
        vfs_resolve_dir_realpath(g_state.cfg.sock_dir, g_sock_dir_real, sizeof(g_sock_dir_real));
        vfs_resolve_dir_realpath(g_state.cfg.shm_dir, g_shm_dir_real, sizeof(g_shm_dir_real));
        vfs_resolve_dir_realpath(g_state.cfg.rootfs, g_rootfs_real, sizeof(g_rootfs_real));
        if (vfs_overlay_active()) {
            vfs_resolve_dir_realpath(g_state.cfg.upper_dir, g_upper_dir_real,
                                     sizeof(g_upper_dir_real));
            uint32_t nlow = ovl_lower_count();
            for (uint32_t li = 1U; li < nlow; li++) {
                if (g_state.ovl_lowers[li][0] == '/') {
                    vfs_resolve_dir_realpath(g_state.ovl_lowers[li],
                                             g_ovl_lower_real[li],
                                             sizeof(g_ovl_lower_real[li]));
                    if (g_ovl_lower_real[li][0] == '/') {
                        g_ovl_lower_real_len[li] = vfs_trim_len(g_ovl_lower_real[li]);
                    }
                }
            }
        }
        for (uint32_t i = 0; i < mc; i++) {
            const ulexec_mount_t *m = &g_state.cfg.mounts[i];
            if (m->src[0] != '/' || m->dst[0] != '/') {
                continue;
            }
            if (vfs_is_passthrough_dst(m->dst, vfs_trim_len(m->dst))) {
                continue;
            }
            long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)m->src,
                                  U_O_PATH | U_O_CLOEXEC, 0, 0, 0);
            if (fd < 0) {
                continue;
            }
            char fd_path[48];
            u_memcpy(fd_path, "/proc/self/fd/", 14);
            u_fmt_int((int)fd, fd_path + 14, sizeof(fd_path) - 14);
            char rbuf[ULEXEC_MAX_PATH];
            long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)fd_path,
                                 (long)(uintptr_t)rbuf, (long)(sizeof(rbuf) - 1U), 0, 0);
            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            if (n > 0 && rbuf[0] == '/') {
                rbuf[n] = '\0';
                if (u_strcmp(rbuf, m->src) != 0) {
                    u_strcpy_safe(g_mount_real_src[i], sizeof(g_mount_real_src[i]), rbuf);
                }
            }
        }
    }

    vfs_cache_on_mounts_ready(g_rootfs_real, g_upper_dir_real,
                              g_sock_dir_real, g_shm_dir_real,
                              g_mount_real_src);
}

/* =========================================================================
 * 1. vfs_host_to_virtual
 * ========================================================================= */
int vfs_host_to_virtual(
    const char *host_path,
    char       *out_vpath,
    size_t      out_vpath_sz
) {
    if (!host_path || !out_vpath) {
        return -U_EFAULT;
    }
    if (out_vpath_sz < 2) {
        return -U_ENAMETOOLONG;
    }

    size_t hlen = vfs_trim_len(host_path);
    if (hlen == 0 || host_path[0] != '/') {
        return -U_ENOENT;
    }

    const vfs_cache_meta_t *meta = vfs_cache_meta();
    int meta_ok = meta->ready ? 1 : 0;

    uint32_t mc = g_state.cfg.mount_count;
    if (mc > ULEXEC_MAX_MOUNTS) {
        mc = ULEXEC_MAX_MOUNTS;
    }

    int    best_idx     = -1;
    size_t best_src_len = 0;

    for (uint32_t i = 0; i < mc; i++) {
        const ulexec_mount_t *m = &g_state.cfg.mounts[i];
        if (m->src[0] != '/' || m->dst[0] != '/') {
            continue;
        }
        size_t slen = meta_ok ? (size_t)meta->mount_src_len[i] : vfs_trim_len(m->src);
        if (slen > 0U && vfs_prefix_match(host_path, hlen, m->src, slen)) {
            if (best_idx < 0 || slen >= best_src_len) {
                best_idx     = (int)i;
                best_src_len = slen;
            }
        }
        if (g_mount_real_src[i][0] == '/') {
            size_t rslen = meta_ok ? (size_t)meta->mount_real_src_len[i]
                                   : vfs_trim_len(g_mount_real_src[i]);
            if (rslen > 0U && vfs_prefix_match(host_path, hlen, g_mount_real_src[i], rslen)) {
                if (best_idx < 0 || rslen >= best_src_len) {
                    best_idx     = (int)i;
                    best_src_len = rslen;
                }
            }
        }
    }

    /* Also check rootfs (lowerdirs L0..L15) and OverlayFS upper_dir prefixes (including
     * canonical realpaths); prefer the longest match (mount wins ties). */
    const char *root_cands[4 + (2 * ULEXEC_MAX_OVL_LOWERS)];
    size_t      root_lens[4 + (2 * ULEXEC_MAX_OVL_LOWERS)];
    size_t      n_cands = 0;
    root_cands[n_cands] = g_state.cfg.rootfs;
    root_lens[n_cands++] = meta_ok ? (size_t)meta->rootfs_trim_len
                                   : vfs_trim_len(g_state.cfg.rootfs);
    if (g_rootfs_real[0] == '/') {
        root_cands[n_cands] = g_rootfs_real;
        root_lens[n_cands++] = meta_ok ? (size_t)meta->rootfs_real_len
                                       : vfs_trim_len(g_rootfs_real);
    }
    if (vfs_overlay_active()) {
        root_cands[n_cands] = g_state.cfg.upper_dir;
        root_lens[n_cands++] = meta_ok ? (size_t)meta->upper_trim_len
                                       : vfs_trim_len(g_state.cfg.upper_dir);
        if (g_upper_dir_real[0] == '/') {
            root_cands[n_cands] = g_upper_dir_real;
            root_lens[n_cands++] = meta_ok ? (size_t)meta->upper_real_len
                                           : vfs_trim_len(g_upper_dir_real);
        }
        uint32_t nlow = ovl_lower_count();
        for (uint32_t li = 1U; li < nlow; li++) {
            if (g_state.ovl_lowers[li][0] == '/') {
                root_cands[n_cands] = g_state.ovl_lowers[li];
                root_lens[n_cands++] = ovl_lower_len(li);
            }
            if (g_ovl_lower_real[li][0] == '/') {
                root_cands[n_cands] = g_ovl_lower_real[li];
                root_lens[n_cands++] = g_ovl_lower_real_len[li];
            }
        }
    }

    const char *best_root     = NULL;
    size_t      best_root_len = 0;
    for (size_t ci = 0; ci < n_cands; ci++) {
        const char *cand = root_cands[ci];
        if (!cand || cand[0] != '/') {
            continue;
        }
        size_t clen = root_lens[ci];
        if (clen > 0 && vfs_prefix_match(host_path, hlen, cand, clen)) {
            if (!best_root || clen > best_root_len) {
                best_root     = cand;
                best_root_len = clen;
            }
        }
    }

    if (vmnt_has_mounts()) {
        size_t vmnt_hlen = 0U;
        char vmnt_vp[ULEXEC_MAX_PATH];
        int vr = vmnt_host_to_virtual(host_path, hlen, vmnt_vp, sizeof(vmnt_vp), &vmnt_hlen);
        if (vr > 0 && vmnt_hlen >= best_root_len && vmnt_hlen >= best_src_len) {
            size_t vl = u_strlen(vmnt_vp);
            if (vl + 1U > out_vpath_sz) {
                return -U_ENAMETOOLONG;
            }
            u_memcpy(out_vpath, vmnt_vp, vl + 1U);
            return 0;
        }
    }

    if (best_root && (best_idx < 0 || best_root_len > best_src_len)) {
        if (best_root_len == 1 && best_root[0] == '/') {
            if (hlen + 1 > out_vpath_sz) {
                return -U_ENAMETOOLONG;
            }
            u_memmove(out_vpath, host_path, hlen);
            out_vpath[hlen] = '\0';
            return 0;
        }
        if (hlen == best_root_len) {
            out_vpath[0] = '/';
            out_vpath[1] = '\0';
            return 0;
        }
        size_t tail_len = hlen - best_root_len;
        if (tail_len + 1 > out_vpath_sz) {
            return -U_ENAMETOOLONG;
        }
        u_memmove(out_vpath, host_path + best_root_len, tail_len);
        out_vpath[tail_len] = '\0';
        return 0;
    }

    if (best_idx >= 0) {
        const ulexec_mount_t *m = &g_state.cfg.mounts[best_idx];
        size_t dlen = meta_ok ? (size_t)meta->mount_dst_len[best_idx] : vfs_trim_len(m->dst);
        const char *tail;
        size_t      tail_len;

        if (best_src_len == 1 && m->src[0] == '/') {
            tail     = (hlen > 1) ? host_path : "";
            tail_len = (hlen > 1) ? hlen : 0;
        } else {
            tail     = host_path + best_src_len;
            tail_len = hlen - best_src_len;
        }

        return vfs_join_prefix_tail(m->dst, dlen, tail, tail_len,
                                    out_vpath, out_vpath_sz, NULL);
    }

    return -U_ENOENT;
}

int vfs_is_fdinfo_vpath(const char *vp, size_t vlen, size_t *out_pfx_len) {
    if (!vp || vlen < 14U || u_memcmp(vp, "/proc/", 6U) != 0) {
        return 0;
    }
    size_t i = 6U;
    if (vlen >= i + 5U && u_memcmp(vp + i, "self/", 5U) == 0) {
        i += 5U;
    } else if (vlen >= i + 12U && u_memcmp(vp + i, "thread-self/", 12U) == 0) {
        i += 12U;
    } else {
        size_t ds = i;
        while (i < vlen && vp[i] >= '0' && vp[i] <= '9') {
            i++;
        }
        if (i == ds || i >= vlen || vp[i] != '/') {
            return 0;
        }
        i++;
    }
    if (i + 6U <= vlen && u_memcmp(vp + i, "fdinfo", 6U) == 0 &&
        (i + 6U == vlen || vp[i + 6U] == '/')) {
        if (out_pfx_len) {
            *out_pfx_len = i + 6U;
        }
        return 1;
    }
    return 0;
}

void vfs_vpath_strip_chroot(char *vpath, size_t cap, int mark_unreachable) {
    if (!g_state.virt_chroot_active || g_state.virt_chroot_len <= 1U ||
        !vpath || vpath[0] != '/' || cap < 2U) {
        return;
    }
    size_t vlen = u_strlen(vpath);
    while (vlen > 1U && vpath[vlen - 1U] == '/') {
        vlen--;
    }
    vpath[vlen] = '\0';

    size_t rlen = g_state.virt_chroot_len;
    if (vlen >= rlen && u_memcmp(vpath, g_state.virt_chroot_vpath, rlen) == 0 &&
        (vlen == rlen || vpath[rlen] == '/')) {
        if (vlen == rlen) {
            vpath[0] = '/';
            vpath[1] = '\0';
        } else {
            size_t tail = vlen - rlen;
            u_memmove(vpath, vpath + rlen, tail + 1U);
        }
        return;
    }
    if (g_state.virt_chroot_is_fdinfo) {
        size_t flen = 0U;
        if (vfs_is_fdinfo_vpath(vpath, vlen, &flen)) {
            if (vlen == flen) {
                vpath[0] = '/';
                vpath[1] = '\0';
            } else {
                size_t tail = vlen - flen;
                u_memmove(vpath, vpath + flen, tail + 1U);
            }
            return;
        }
    }
    if (mark_unreachable && 13U + vlen + 1U <= cap) {
        u_memmove(vpath + 13U, vpath, vlen + 1U);
        u_memcpy(vpath, "(unreachable)", 13U);
    }
}

static inline void vfs_reset_to_vroot(char *cur_vpath, size_t cur_cap, size_t *cur_len) {
    if (g_state.virt_chroot_active && g_state.virt_chroot_len > 1U &&
        g_state.virt_chroot_len < cur_cap) {
        u_memcpy(cur_vpath, g_state.virt_chroot_vpath, g_state.virt_chroot_len + 1U);
        *cur_len = g_state.virt_chroot_len;
    } else {
        cur_vpath[0] = '/';
        cur_vpath[1] = '\0';
        *cur_len     = 1U;
    }
}

static inline size_t vfs_vpath_pop_confined(char *vp, size_t len) {
    if (g_state.virt_chroot_active && g_state.virt_chroot_len > 1U) {
        size_t rlen = g_state.virt_chroot_len;
        if (len == rlen && u_memcmp(vp, g_state.virt_chroot_vpath, rlen) == 0) {
            return len;
        }
        if (g_state.virt_chroot_is_fdinfo) {
            size_t flen = 0U;
            if (vfs_is_fdinfo_vpath(vp, len, &flen) && len == flen) {
                return len;
            }
        }
    }
    return vfs_vpath_pop(vp, len);
}

/* =========================================================================
 * 2. vfs_resolve_at
 * ========================================================================= */

/* Verify shadow target is an actual host Unix socket
 * (S_IFSOCK) via lstat, never a symlink or regular file. Marked noinline so
 * vfs_resolve_at stack usage stays minimal in SIGSYS contexts. */
__attribute__((noinline)) int vfs_is_real_unix_socket(const char *host_path) {
    struct u_stat st;
    long sr = vfs_rel_newfstatat(host_path, &st, U_AT_SYMLINK_NOFOLLOW);
    return (sr == 0 && (st.st_mode & VFS_S_IFMT) == VFS_S_IFSOCK) ? 1 : 0;
}

typedef struct {
    int      synced;
    int      root_opq_known;
    int      root_opq;
    int      upper_alive;
    int      self_opq;
    int      whited_out;
    uint16_t lower_alive_mask;
} ovl_walk_ctx_t;

static inline int vfs_is_proc_or_dev_vpath(const char *p, size_t len) {
    if (len >= 5U && u_memcmp(p, "/proc", 5U) == 0 && (len == 5U || p[5] == '/')) {
        return 1;
    }
    if (len >= 4U && u_memcmp(p, "/dev", 4U) == 0 && (len == 4U || p[4] == '/')) {
        return 1;
    }
    if (len >= 4U && u_memcmp(p, "/sys", 4U) == 0 && (len == 4U || p[4] == '/')) {
        return 1;
    }
    return 0;
}

static int vfs_is_pseudo_fs_vpath(const char *vp) {
    if (!vp) {
        return 0;
    }
    return vfs_is_proc_or_dev_vpath(vp, u_strlen(vp));
}

static int vfs_split_clean_parent(
    const char *path,
    size_t      len,
    size_t     *out_parent_len,
    size_t     *out_tail_len
) {
    if (!path || len < 3U || path[0] != '/') {
        return 0;
    }
    size_t trim_end = len;
    while (trim_end > 1U && path[trim_end - 1U] == '/') {
        trim_end--;
    }
    if (trim_end <= 1U) {
        return 0;
    }
    size_t i          = 1U;
    size_t last_slash = 0U;
    while (i < trim_end) {
        if (path[i] == '/') {
            return 0;
        }
        size_t cs = i;
        while (i < trim_end && path[i] != '/') {
            i++;
        }
        size_t cl = i - cs;
        if ((cl == 1U && path[cs] == '.') ||
            (cl == 2U && path[cs] == '.' && path[cs + 1U] == '.') ||
            vfs_is_uphl_reserved_comp(path + cs, cl)) {
            return 0;
        }
        if (i < trim_end) {
            last_slash = i;
            i++;
        }
    }
    if (last_slash <= 1U || last_slash >= 256U) {
        return 0;
    }
    if (path[last_slash] != '/' || path[last_slash + 1U] == '/' || path[last_slash + 1U] == '\0') {
        return 0;
    }
    if (vfs_is_proc_or_dev_vpath(path, last_slash)) {
        return 0;
    }
    *out_parent_len = last_slash;
    *out_tail_len   = len - last_slash;
    return 1;
}

static __attribute__((noinline)) int ovl_check_root_opq(
    char  *tmp_buf,
    size_t tmp_buf_sz,
    int   *out_err
) {
    *out_err = 0;
    uint32_t snap_gen = vfs_cache_opq_gen();
    int cached = vfs_cache_get_root_opq(snap_gen);
    if (cached >= 0) {
        return cached;
    }

    const vfs_cache_meta_t *meta = vfs_cache_meta();
    size_t ulen = (meta->ready && meta->upper_trim_len > 0U)
                  ? (size_t)meta->upper_trim_len
                  : vfs_trim_len(g_state.cfg.upper_dir);
    if (ulen == 0U || ulen >= tmp_buf_sz) {
        *out_err = -U_ENOENT;
        return 0;
    }
    if (ovl_build_opq_for_dir(g_state.cfg.upper_dir, ulen, tmp_buf, tmp_buf_sz) < 0) {
        *out_err = -U_ENAMETOOLONG;
        return 0;
    }
    struct u_stat st;
    long r = vfs_rel_newfstatat(tmp_buf, &st, U_AT_SYMLINK_NOFOLLOW);
    if (r < 0 && r != -U_ENOENT && r != -U_ENOTDIR) {
        *out_err = (int)r;
        return 0;
    }
    int res = (r == 0) ? 1 : 0;
    vfs_cache_set_root_opq(snap_gen, res);
    return res;
}

static __attribute__((noinline)) int ovl_dir_has_opq(
    const char *upper_host,
    size_t      upper_host_len,
    char       *tmp_buf,
    size_t      tmp_buf_sz,
    int        *out_err
) {
    *out_err = 0;
    uint32_t snap_gen = vfs_cache_opq_gen();
    int cached = vfs_cache_lookup_opq(upper_host, upper_host_len, snap_gen);
    if (cached >= 0) {
        return cached;
    }

    if (ovl_build_opq_for_dir(upper_host, upper_host_len, tmp_buf, tmp_buf_sz) < 0) {
        *out_err = -U_ENAMETOOLONG;
        return 0;
    }
    struct u_stat st;
    long orr = vfs_rel_newfstatat(tmp_buf, &st, U_AT_SYMLINK_NOFOLLOW);
    if (orr < 0 && orr != -U_ENOENT && orr != -U_ENOTDIR) {
        *out_err = (int)orr;
        return 0;
    }
    int res = (orr == 0) ? 1 : 0;
    vfs_cache_store_opq(upper_host, upper_host_len, snap_gen, res);
    return res;
}

static __attribute__((noinline)) uint16_t ovl_check_root_lower_mask(
    char  *tmp_buf,
    size_t tmp_buf_sz,
    int   *out_err
) {
    *out_err = 0;
    uint32_t snap_gen = vfs_cache_opq_gen();
    uint16_t cached = 0U;
    if (vfs_cache_get_root_lower_mask(snap_gen, &cached)) {
        return cached;
    }
    int ropq = ovl_check_root_opq(tmp_buf, tmp_buf_sz, out_err);
    if (*out_err < 0) {
        return 0U;
    }
    if (ropq) {
        vfs_cache_set_root_lower_mask(snap_gen, 0U);
        return 0U;
    }
    uint32_t nlow = ovl_lower_count();
    uint16_t mask = 0U;
    for (uint32_t li = 0U; li < nlow; li++) {
        mask |= (uint16_t)(1U << li);
        if (nlow > 1U && li + 1U < nlow) {
            const char *lp = ovl_lower_path(li);
            size_t ll = ovl_lower_len(li);
            if (ll > 0U && ovl_build_opq_for_dir(lp, ll, tmp_buf, tmp_buf_sz) == 0) {
                struct u_stat st;
                long r = vfs_rel_newfstatat(tmp_buf, &st, U_AT_SYMLINK_NOFOLLOW);
                if (r == 0) {
                    break;
                }
            }
        }
    }
    vfs_cache_set_root_lower_mask(snap_gen, mask);
    return mask;
}

static __attribute__((noinline)) int vfs_try_prefix_abs_symlink(
    const char     *target,
    size_t          tlen,
    int             ovl_on,
    char           *cur_vpath,
    size_t          cur_vpath_sz,
    size_t         *cur_len_ptr,
    int            *hops_ptr,
    ovl_walk_ctx_t *ovl_ctx,
    char           *rem_buf,
    size_t         *rem_pos_ptr
) {
    size_t sp_len  = 0U;
    size_t sp_tail = 0U;
    if (!vfs_split_clean_parent(target, tlen, &sp_len, &sp_tail)) {
        return 0;
    }
    vfs_prefix_hit_t hit;
    if (!vfs_cache_lookup_prefix(target, sp_len, &hit, NULL) ||
        hit.canon_len <= 1U || (size_t)hit.canon_len >= cur_vpath_sz) {
        return 0;
    }
    if (*hops_ptr + (int)hit.hops > VFS_MAX_SYMLINKS) {
        return 0;
    }
    u_memcpy(cur_vpath, hit.canon_vpath, (size_t)hit.canon_len + 1U);
    *cur_len_ptr = (size_t)hit.canon_len;
    *hops_ptr   += (int)hit.hops;
    if (ovl_on) {
        ovl_ctx->root_opq       = (int)hit.root_opq;
        ovl_ctx->root_opq_known = 1;
        if (hit.in_ovl) {
            ovl_ctx->synced           = 1;
            ovl_ctx->upper_alive      = (int)hit.upper_alive;
            ovl_ctx->self_opq         = (int)hit.self_opq;
            ovl_ctx->lower_alive_mask = hit.lower_alive_mask;
            ovl_ctx->whited_out       = 0;
        } else {
            ovl_ctx->synced = 0;
        }
    } else {
        ovl_ctx->synced = 0;
    }
    *rem_pos_ptr -= sp_tail;
    u_memcpy(rem_buf + *rem_pos_ptr, target + sp_len, sp_tail);
    return 1;
}

/*
 * PR #1: O(1) per-component incremental OverlayFS lookup step for vfs_resolve_at().
 * Advances *ctx from cur_vpath[0..prev_len) by comp[0..comp_len) to cur_vpath[0..cur_len),
 * writing the resolved host path into out_host (when needed) and returning file type
 * in *out_mode so vfs_resolve_at() skips readlinkat() on non-symlinks.
 */
static __attribute__((noinline)) int ovl_resolve_step(
    ovl_walk_ctx_t *ctx,
    char           *cur_vpath,
    size_t          prev_len,
    size_t          cur_len,
    const char     *comp,
    size_t          comp_len,
    int             has_more,
    char           *out_host,
    size_t          out_host_sz,
    char           *tmp_buf,
    size_t          tmp_buf_sz,
    size_t         *out_host_len,
    int            *out_have_host,
    ovl_loc_t      *out_loc,
    uint32_t       *out_mode
) {
    *out_have_host = 0;
    *out_host_len  = 0U;
    *out_loc       = OVL_NONE;
    *out_mode      = 0U;

    if (ovl_is_reserved_comp(comp, comp_len)) {
        return -U_ENOENT;
    }

    struct u_stat st;

    if (!ctx->synced) {
        if (prev_len == 1U) {
            if (!ctx->root_opq_known) {
                int ropq_err = 0;
                int ropq = ovl_check_root_opq(tmp_buf, tmp_buf_sz, &ropq_err);
                if (ropq_err < 0) {
                    return ropq_err;
                }
                ctx->root_opq       = ropq;
                ctx->root_opq_known = 1;
            }
            ctx->upper_alive = 1;
            ctx->self_opq    = ctx->root_opq;
            if (ovl_is_multilayer()) {
                int rm_err = 0;
                ctx->lower_alive_mask = ovl_check_root_lower_mask(tmp_buf, tmp_buf_sz, &rm_err);
                if (rm_err < 0) {
                    return rm_err;
                }
                ctx->self_opq = (ctx->lower_alive_mask == 0U) ? 1 : 0;
            } else {
                ctx->lower_alive_mask = ctx->root_opq ? 0U : 1U;
            }
            ctx->whited_out  = 0;
            ctx->synced      = 1;
        } else {
            vfs_prefix_hit_t pfx_hit;
            uint32_t snap_pgen = 0U;
            if (prev_len < sizeof(pfx_hit.canon_vpath) &&
                vfs_cache_lookup_prefix(cur_vpath, prev_len, &pfx_hit, &snap_pgen) &&
                pfx_hit.in_ovl &&
                pfx_hit.canon_len == (uint16_t)prev_len &&
                u_memcmp(pfx_hit.canon_vpath, cur_vpath, prev_len) == 0) {
                ctx->whited_out       = 0;
                ctx->upper_alive      = (int)pfx_hit.upper_alive;
                ctx->self_opq         = (int)pfx_hit.self_opq;
                ctx->lower_alive_mask = pfx_hit.lower_alive_mask;
                ctx->root_opq         = (int)pfx_hit.root_opq;
                ctx->root_opq_known   = 1;
                ctx->synced           = 1;
            } else {
                char saved = cur_vpath[prev_len];
                cur_vpath[prev_len] = '\0';
                ovl_loc_t ploc   = OVL_NONE;
                uint32_t  pmode  = 0U;
                int       pself  = 0;
                uint16_t  plmask = 0U;
                int       pualive = 0;
                int perr = ovl_lookup_vpath_ex(cur_vpath, prev_len, &ploc, &pmode,
                                               NULL, &pself, NULL, NULL, &plmask, &pualive);
                if (perr == 0 && ploc != OVL_WHITEOUT &&
                    (pmode & VFS_S_IFMT) == VFS_S_IFDIR &&
                    prev_len < sizeof(pfx_hit.canon_vpath) &&
                    !vfs_is_proc_or_dev_vpath(cur_vpath, prev_len) &&
                    !vfs_has_uphl_reserved_comp(cur_vpath, prev_len)) {
                    if (!ctx->root_opq_known) {
                        int ropq_err = 0;
                        int ropq = ovl_check_root_opq(tmp_buf, tmp_buf_sz, &ropq_err);
                        if (ropq_err == 0) {
                            ctx->root_opq       = ropq;
                            ctx->root_opq_known = 1;
                        }
                    }
                    vfs_prefix_hit_t st_hit;
                    u_memset(&st_hit, 0, sizeof(st_hit));
                    u_memcpy(st_hit.canon_vpath, cur_vpath, prev_len);
                    st_hit.canon_vpath[prev_len] = '\0';
                    st_hit.canon_len        = (uint16_t)prev_len;
                    st_hit.lower_alive_mask = plmask;
                    st_hit.in_ovl           = 1U;
                    st_hit.upper_alive      = (uint8_t)pualive;
                    st_hit.self_opq         = (uint8_t)pself;
                    st_hit.root_opq         = ctx->root_opq_known ? (uint8_t)ctx->root_opq : 0U;
                    st_hit.hops             = 0U;
                    vfs_cache_store_prefix(cur_vpath, prev_len, snap_pgen, &st_hit);
                }
                cur_vpath[prev_len] = saved;
                if (perr < 0) {
                    return perr;
                }
                ctx->whited_out       = (ploc == OVL_WHITEOUT) ? 1 : 0;
                ctx->self_opq         = pself;
                ctx->lower_alive_mask = ctx->whited_out ? 0U : plmask;
                ctx->upper_alive      = (!ctx->whited_out && pualive &&
                                         (pmode & VFS_S_IFMT) == VFS_S_IFDIR) ? 1 : 0;
                ctx->synced           = 1;
            }
        }
    }

    if (ovl_is_multilayer()) {
        int step_upper_alive = 0;
        uint16_t next_lmask  = 0U;
        int step_whited_out  = ctx->whited_out;
        ovl_loc_t loc        = OVL_NONE;
        uint32_t  mode       = 0U;
        int       have_host  = 0;
        size_t    hlen       = 0U;
        int       found_dir  = 0;
        int       stop_lower = 0;

        if (step_whited_out) {
            loc        = OVL_WHITEOUT;
            stop_lower = 1;
        } else if (ctx->upper_alive) {
            size_t pu_len = 0U;
            int je = ovl_join_upper(cur_vpath, prev_len, out_host, out_host_sz, &pu_len);
            if (je < 0) {
                return je;
            }
            long wr = -U_ENOENT;
            if (!(comp_len <= 255U && comp_len + 4U > 255U)) {
                if (ovl_build_wh_in_dir(out_host, pu_len, comp, comp_len, tmp_buf, tmp_buf_sz) < 0) {
                    return -U_ENAMETOOLONG;
                }
                wr = vfs_rel_newfstatat(tmp_buf, &st, U_AT_SYMLINK_NOFOLLOW);
            }
            if (wr == 0) {
                step_whited_out = 1;
                loc             = OVL_WHITEOUT;
                stop_lower      = 1;
            } else if (wr != -U_ENOENT && wr != -U_ENOTDIR) {
                return (int)wr;
            } else {
                size_t sep = (pu_len == 1U && out_host[0] == '/') ? 0U : 1U;
                if (pu_len + sep + comp_len + 1U > out_host_sz) {
                    return -U_ENAMETOOLONG;
                }
                hlen = pu_len;
                if (sep) {
                    out_host[hlen++] = '/';
                }
                u_memcpy(out_host + hlen, comp, comp_len);
                hlen += comp_len;
                out_host[hlen] = '\0';

                long usr = vfs_rel_newfstatat(out_host, &st, U_AT_SYMLINK_NOFOLLOW);
                if (usr == 0) {
                    loc       = OVL_UPPER;
                    mode      = st.st_mode;
                    have_host = 1;
                    if ((st.st_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
                        found_dir        = 1;
                        step_upper_alive = 1;
                        if (has_more && ctx->lower_alive_mask != 0U) {
                            int opq_err = 0;
                            int has_opq = ovl_dir_has_opq(out_host, hlen,
                                                          tmp_buf, tmp_buf_sz, &opq_err);
                            if (opq_err < 0) {
                                return opq_err;
                            }
                            if (has_opq) {
                                stop_lower = 1;
                            }
                        } else if (!has_more) {
                            stop_lower = 1;
                        }
                    } else {
                        stop_lower = 1;
                    }
                } else if (usr != -U_ENOENT && usr != -U_ENOTDIR) {
                    return (int)usr;
                }
            }
        }

        if (!stop_lower && ctx->lower_alive_mask != 0U) {
            uint16_t m = ctx->lower_alive_mask;
            while (m != 0U) {
                uint32_t li = 0U;
                while (((m >> li) & 1U) == 0U) {
                    li++;
                }
                m &= (uint16_t)~(1U << li);

                long lsr = ovl_stat_in_lower(li, cur_vpath, cur_len, tmp_buf, tmp_buf_sz, &st);
                if (lsr == 0) {
                    if ((st.st_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
                        if (!found_dir) {
                            found_dir = 1;
                            loc       = OVL_LOWER;
                            mode      = st.st_mode;
                            int lje = ovl_join_lower_idx(li, cur_vpath, cur_len,
                                                         out_host, out_host_sz, &hlen);
                            if (lje < 0) {
                                return lje;
                            }
                            have_host = 1;
                        }
                        next_lmask |= (uint16_t)(1U << li);
                        if (!has_more) {
                            break;
                        }
                        if (m != 0U) {
                            struct u_stat ost;
                            if (ovl_stat_opq_in_lower(li, cur_vpath, cur_len,
                                                      tmp_buf, tmp_buf_sz, &ost) == 0) {
                                break;
                            }
                        }
                    } else {
                        if (!found_dir) {
                            loc  = OVL_LOWER;
                            mode = st.st_mode;
                            int lje = ovl_join_lower_idx(li, cur_vpath, cur_len,
                                                         out_host, out_host_sz, &hlen);
                            if (lje < 0) {
                                return lje;
                            }
                            have_host = 1;
                        }
                        break;
                    }
                } else if (lsr == -U_ENOENT || lsr == -U_ENOTDIR ||
                           (ctx->upper_alive && lsr == -U_EACCES)) {
                    if (!(comp_len <= 255U && comp_len + 4U > 255U) && m != 0U) {
                        struct u_stat wst;
                        if (ovl_stat_wh_in_lower(li, cur_vpath, prev_len, comp, comp_len,
                                                 tmp_buf, tmp_buf_sz, &wst) == 0) {
                            if (!found_dir) {
                                step_whited_out = 1;
                                loc             = OVL_WHITEOUT;
                            }
                            break;
                        }
                    }
                } else {
                    return (int)lsr;
                }
            }
        }

        ctx->upper_alive      = step_upper_alive;
        ctx->lower_alive_mask = next_lmask;
        ctx->self_opq         = (next_lmask == 0U) ? 1 : 0;
        ctx->whited_out       = step_whited_out;

        if (!have_host && !has_more) {
            int uje = ovl_join_upper(cur_vpath, cur_len, out_host, out_host_sz, &hlen);
            if (uje < 0) {
                return uje;
            }
            have_host = 1;
        }
        *out_loc       = loc;
        *out_mode      = mode;
        *out_have_host = have_host;
        *out_host_len  = hlen;
        return 0;
    }

    int anc_opq          = ctx->self_opq;
    int step_upper_alive = 0;
    int step_self_opq    = anc_opq;
    int step_whited_out  = ctx->whited_out;
    ovl_loc_t loc        = OVL_NONE;
    uint32_t  mode       = 0U;
    int       have_host  = 0;
    size_t    hlen       = 0U;

    if (step_whited_out) {
        loc           = OVL_WHITEOUT;
        step_self_opq = 1;
    } else if (ctx->upper_alive) {
        size_t pu_len = 0U;
        int je = ovl_join_upper(cur_vpath, prev_len, out_host, out_host_sz, &pu_len);
        if (je < 0) {
            return je;
        }
        long wr = -U_ENOENT;
        if (!(comp_len <= 255U && comp_len + 4U > 255U)) {
            if (ovl_build_wh_in_dir(out_host, pu_len, comp, comp_len, tmp_buf, tmp_buf_sz) < 0) {
                return -U_ENAMETOOLONG;
            }
            wr = vfs_rel_newfstatat(tmp_buf, &st, U_AT_SYMLINK_NOFOLLOW);
        }
        if (wr == 0) {
            step_whited_out = 1;
            loc             = OVL_WHITEOUT;
            step_self_opq   = 1;
        } else if (wr != -U_ENOENT && wr != -U_ENOTDIR) {
            return (int)wr;
        } else {
            size_t sep = (pu_len == 1U && out_host[0] == '/') ? 0U : 1U;
            if (pu_len + sep + comp_len + 1U > out_host_sz) {
                return -U_ENAMETOOLONG;
            }
            hlen = pu_len;
            if (sep) {
                out_host[hlen++] = '/';
            }
            u_memcpy(out_host + hlen, comp, comp_len);
            hlen += comp_len;
            out_host[hlen] = '\0';

            long usr = vfs_rel_newfstatat(out_host, &st, U_AT_SYMLINK_NOFOLLOW);
            if (usr == 0) {
                loc       = OVL_UPPER;
                mode      = st.st_mode;
                have_host = 1;
                if ((st.st_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
                    step_upper_alive = 1;
                    if (has_more && !anc_opq) {
                        int opq_err = 0;
                        int has_opq = ovl_dir_has_opq(out_host, hlen,
                                                      tmp_buf, tmp_buf_sz, &opq_err);
                        if (opq_err < 0) {
                            return opq_err;
                        }
                        if (has_opq) {
                            step_self_opq = 1;
                        }
                    }
                } else {
                    step_upper_alive = 0;
                    step_self_opq    = 1;
                }
            } else if (usr != -U_ENOENT && usr != -U_ENOTDIR) {
                return (int)usr;
            } else {
                step_upper_alive = 0;
                if (!anc_opq) {
                    int lje = ovl_join_lower(cur_vpath, cur_len, out_host, out_host_sz, &hlen);
                    if (lje < 0) {
                        return lje;
                    }
                    long lsr = vfs_rel_newfstatat(out_host, &st, U_AT_SYMLINK_NOFOLLOW);
                    if (lsr == 0) {
                        loc       = OVL_LOWER;
                        mode      = st.st_mode;
                        have_host = 1;
                    } else if (lsr != -U_ENOENT && lsr != -U_ENOTDIR && lsr != -U_EACCES) {
                        /* Upper parent dir exists: only fail closed on non-EACCES lower errors
                         * (e.g. -ENAMETOOLONG/-ELOOP) so chmod 0755 on upper over 0000 lower works. */
                        return (int)lsr;
                    }
                }
            }
        }
    } else {
        step_upper_alive = 0;
        if (!anc_opq) {
            int lje = ovl_join_lower(cur_vpath, cur_len, out_host, out_host_sz, &hlen);
            if (lje < 0) {
                return lje;
            }
            long lsr = vfs_rel_newfstatat(out_host, &st, U_AT_SYMLINK_NOFOLLOW);
            if (lsr == 0) {
                loc       = OVL_LOWER;
                mode      = st.st_mode;
                have_host = 1;
            } else if (lsr != -U_ENOENT && lsr != -U_ENOTDIR) {
                return (int)lsr;
            }
        }
    }

    ctx->upper_alive      = step_upper_alive;
    ctx->self_opq         = step_self_opq;
    ctx->lower_alive_mask = step_self_opq ? 0U : 1U;
    ctx->whited_out       = step_whited_out;

    if (!have_host && !has_more) {
        int uje = ovl_join_upper(cur_vpath, cur_len, out_host, out_host_sz, &hlen);
        if (uje < 0) {
            return uje;
        }
        have_host = 1;
    }

    *out_loc       = loc;
    *out_mode      = mode;
    *out_have_host = have_host;
    *out_host_len  = hlen;
    return 0;
}

static __attribute__((noinline)) int vfs_dirfd_is_dir(int dirfd) {
    struct u_stat dst;
    long sr = raw_syscall(U_NR_fstat, (long)dirfd, (long)(uintptr_t)&dst, 0, 0, 0, 0);
    if (sr < 0) {
        return 0;
    }
    return ((dst.st_mode & VFS_S_IFMT) == VFS_S_IFDIR) ? 1 : 0;
}

/*
 * Check whether cur_vpath refers to a passthrough /proc/{self,thread-self,<pid>}
 * [/task/<tid>]/root magic link (including dynamic VMNT_TYPE_PROC aliases).
 *
 * Returns:
 *   1 : valid proc root link — caller must reset cur_vpath to guest virtual root
 *       (honoring virt_chroot_vpath) and advance symlink hop counter.
 *   0 : not a passthrough proc root link.
 *  <0 : negative errno (-U_ENOENT / -U_EACCES) if proc target does not exist.
 */
static __attribute__((noinline)) int vfs_check_proc_root_link(
    const char *cur_vpath,
    size_t      cur_len,
    char       *tmp_buf,
    size_t      tmp_cap
) {
    if (!cur_vpath || cur_len < 11U || cur_vpath[0] != '/') {
        return 0;
    }
    const char *vp = cur_vpath;
    if (vmnt_has_vproc_mounts()) {
        vp = vmnt_vproc_alias(cur_vpath, tmp_buf, tmp_cap);
    }
    if (u_strncmp(vp, "/proc/", 6U) != 0) {
        return 0;
    }
    const char *p = vp + 6U;
    int is_self = 0;
    int32_t pid_val = 0;
    if (u_strncmp(p, "self/", 5U) == 0) {
        is_self = 1;
        p += 5U;
    } else if (u_strncmp(p, "thread-self/", 12U) == 0) {
        is_self = 1;
        p += 12U;
    } else if (*p >= '1' && *p <= '9') {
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
        pid_val = (int32_t)num;
        p++;
    } else {
        return 0;
    }

    int has_task = 0;
    int32_t tid_val = 0;
    if (u_strncmp(p, "task/", 5U) == 0) {
        const char *tp = p + 5U;
        if (*tp < '1' || *tp > '9') {
            return 0;
        }
        uint64_t tnum = 0ULL;
        while (*tp >= '0' && *tp <= '9') {
            if (tnum <= 0x7fffffffULL) {
                tnum = tnum * 10ULL + (uint64_t)(*tp - '0');
            }
            tp++;
        }
        if (*tp != '/' || tnum == 0ULL || tnum > 0x7fffffffULL) {
            return 0;
        }
        has_task = 1;
        tid_val  = (int32_t)tnum;
        p = tp + 1U;
    }

    if (u_strcmp(p, "root") != 0) {
        return 0;
    }

    int is_pt = 0;
    int mr = map_vpath_to_host(cur_vpath, cur_len, tmp_buf, tmp_cap, NULL, &is_pt, NULL);
    if (mr < 0) {
        return mr;
    }
    if (!is_pt) {
        return 0;
    }

    if (!is_self || has_task) {
        char hproc[64];
        u_memcpy(hproc, "/proc/", 6U);
        size_t hp = 6U;
        if (is_self) {
            u_memcpy(hproc + hp, "self", 4U);
            hp += 4U;
        } else {
            int32_t rpid = (pid_val == 1 && g_state.init_pid > 1) ? g_state.init_pid : pid_val;
            u_fmt_int((int)rpid, hproc + hp, sizeof(hproc) - hp);
            hp = u_strlen(hproc);
        }
        if (has_task) {
            int32_t rtid = (tid_val == 1 && g_state.init_pid > 1) ? g_state.init_pid : tid_val;
            if (hp + 24U >= sizeof(hproc)) {
                return -U_ENAMETOOLONG;
            }
            u_memcpy(hproc + hp, "/task/", 6U);
            hp += 6U;
            u_fmt_int((int)rtid, hproc + hp, sizeof(hproc) - hp);
            hp = u_strlen(hproc);
        }
        if (hp + 6U > sizeof(hproc)) {
            return -U_ENAMETOOLONG;
        }
        u_memcpy(hproc + hp, "/root", 6U);
        struct u_stat pst;
        long sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)hproc,
                              (long)(uintptr_t)&pst, U_AT_SYMLINK_NOFOLLOW, 0, 0);
        if (sr < 0) {
            return (sr == -U_ESRCH) ? -U_ENOENT : (int)sr;
        }
    }
    return 1;
}

int vfs_resolve_at_mode(
    int         dirfd,
    const char *path,
    int         follow_final,
    char       *out_host,
    size_t      out_host_sz,
    char       *out_vpath,
    size_t      out_vpath_sz,
    uint32_t   *out_mode
) {
    if (out_mode) {
        *out_mode = 0U;
    }
    if (!path || !out_host) {
        return -U_EFAULT;
    }
    if (out_host_sz == 0 || (out_vpath && out_vpath_sz == 0)) {
        return -U_ENAMETOOLONG;
    }
    if (path[0] == '\0') {
        return -U_ENOENT;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    int keep_uphl_vpath = (follow_final & VFS_KEEP_UPHL_VPATH) != 0;
    int use_ruid_dac    = (follow_final & VFS_RESOLVE_USE_RUID) != 0;
    int no_dac          = (follow_final & VFS_RESOLVE_NO_DAC) != 0;
    int fmode           = follow_final & 0xff;
    uint32_t chk_uid    = use_ruid_dac ? g_state.virt_uid : g_state.virt_euid;
    uint32_t chk_gid    = use_ruid_dac ? g_state.virt_gid : g_state.virt_egid;
    int check_dac       = (!no_dac && (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) && chk_uid != 0U);
    int saved_uphl_vpath     = 0;
    int from_self_proc_exe   = 0;
    int skip_prefix_for_misc = 0;

    int ret = 0;

    /*
     * Scratch buffer assignment (all 4096 bytes each):
     *   sc->path_a : cur_vpath  (normalized virtual path built left-to-right)
     *   sc->path_b : rem_buf    (right-aligned remaining path queue)
     *   sc->path_c : host_cand  (temp host path for getcwd/readlinkat/mapping)
     *   sc->misc   : linkbuf    (symlink target returned by readlinkat)
     */
    char  *cur_vpath = sc->path_a;
    size_t cur_len   = 1;
    char  *rem_buf   = sc->path_b;
    size_t rem_cap   = sizeof(sc->path_b);

    /* Sync namespace-wide pivot_root() updates (single atomic load when unchanged). */
    vmnt_sync_pivot_root();

    /* Fast-check: /proc/<self|thread-self|my_pid|1>/exe & /proc/<other_pid>/exe with fmode */
    const char *init_path = path;
    if (!g_state.virt_chroot_active && fmode == VFS_FOLLOW_FINAL &&
        path[0] == '/' && path[1] == 'p') {
        size_t plen = u_strlen(path);
        if (vfs_is_self_proc_exe(path, plen)) {
            if (g_state.guest_exe_vpath[0] == '/') {
                init_path          = g_state.guest_exe_vpath;
                from_self_proc_exe = 1;
            }
        } else if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) &&
                   vproc_resolve_other_exe_vpath(path, sc->misc, sizeof(sc->misc)) &&
                   sc->misc[0] == '/') {
            init_path            = sc->misc;
            skip_prefix_for_misc = 1;
        }
    }

    /* Determine starting virtual base directory. */
    if (init_path[0] == '/') {
        vfs_reset_to_vroot(cur_vpath, sizeof(sc->path_a), &cur_len);
    } else if (dirfd == U_AT_FDCWD) {
        if (vfs_cache_get_cwd(cur_vpath, sizeof(sc->path_a), 1) > 0) {
            cur_len = u_strlen(cur_vpath);
        } else {
            long r = raw_syscall(U_NR_getcwd, (long)sc->path_c, (long)sizeof(sc->path_c), 0, 0, 0, 0);
            if (r > 0 && vfs_host_to_virtual(sc->path_c, cur_vpath, sizeof(sc->path_a)) == 0) {
                cur_len = u_strlen(cur_vpath);
                vfs_cache_set_cwd_vpath(cur_vpath);
            } else {
                /* Host CWD outside rootfs/mounts: clamp safely to virtual root. */
                if (r > 0) {
                    vfs_cache_set_cwd_outside();
                }
                vfs_reset_to_vroot(cur_vpath, sizeof(sc->path_a), &cur_len);
            }
        }
    } else {
        if (dirfd < 0) {
            ret = -U_EBADF;
            goto out;
        }
        if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) &&
            vproc_lookup_cg_dir_vpath(dirfd, cur_vpath, sizeof(sc->path_a)) == 0) {
            cur_len = u_strlen(cur_vpath);
        } else {
            char fd_path[48];
            u_memcpy(fd_path, "/proc/self/fd/", 14);
            u_fmt_int(dirfd, fd_path + 14, sizeof(fd_path) - 14);

            long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)fd_path,
                                 (long)sc->path_c, (long)(sizeof(sc->path_c) - 1), 0, 0);
            if (n == -U_ENAMETOOLONG || n >= (long)(sizeof(sc->path_c) - 1)) {
                ret = -U_ENAMETOOLONG;
                goto out;
            }
            if (n < 0) {
                ret = -U_EBADF;
                goto out;
            }
            sc->path_c[n] = '\0';
            if (sc->path_c[0] != '/') {
                ret = -U_ENOTDIR;
                goto out;
            }

            if (vfs_host_to_virtual(sc->path_c, cur_vpath, sizeof(sc->path_a)) == 0) {
                cur_len = u_strlen(cur_vpath);
                if (cur_len >= 11U && u_memcmp(cur_vpath + cur_len - 5U, "/root", 5U) == 0 &&
                    !vfs_dirfd_is_dir(dirfd)) {
                    ret = -U_ENOTDIR;
                    goto out;
                }
            } else {
                if (!vfs_dirfd_is_dir(dirfd)) {
                    ret = -U_ENOTDIR;
                    goto out;
                }
                /* dirfd points to an unmounted host path outside rootfs:
                 * walk host path component-by-component with symlink expansion so ".." and
                 * RW symlinks pointing to RO host mounts are fully resolved. */
                int walk_err = vfs_walk_host_path(
                    sc->path_c, init_path, fmode,
                    sc->path_a, sizeof(sc->path_a),
                    sc->path_b, sizeof(sc->path_b),
                    sc->misc, sizeof(sc->misc),
                    NULL
                );
                if (walk_err < 0) {
                    ret = walk_err;
                    goto out;
                }
                size_t rlen = u_strlen(sc->path_a);
                if (rlen + 1U > out_host_sz) {
                    ret = -U_ENAMETOOLONG;
                    goto out;
                }
                u_memcpy(out_host, sc->path_a, rlen + 1U);
                if (out_vpath) {
                    if (vfs_host_to_virtual(sc->path_a, out_vpath, out_vpath_sz) != 0) {
                        if (rlen + 1U > out_vpath_sz) {
                            ret = -U_ENAMETOOLONG;
                            goto out;
                        }
                        u_memcpy(out_vpath, sc->path_a, rlen + 1U);
                    }
                }
                ret = 0;
                goto out;
            }
        }
    }

    /* Seed right-aligned remaining path queue with init_path (checking prefix cache). */
    size_t init_len = u_strlen(init_path);
    if (init_len >= rem_cap) {
        ret = -U_ENAMETOOLONG;
        goto out;
    }

    int hops                = 0;
    int had_trailing_slash  = 0;
    int uphl_final_followed = 0;
    size_t uphl_allow_start = 0U;
    size_t uphl_allow_end   = 0U;
    int ovl_on              = vfs_overlay_active();
    int have_cached_host   = 0;
    size_t cached_host_len = 0U;
    ovl_walk_ctx_t ovl_ctx;
    u_memset(&ovl_ctx, 0, sizeof(ovl_ctx));

    size_t   rem_pos           = (rem_cap - 1U) - init_len;
    size_t   parent_len        = 0U;
    size_t   tail_len          = 0U;
    uint32_t snap_pfx_gen      = 0U;
    int      track_parent      = 0;
    size_t   leaf_start_pos    = 0U;
    int      parent_cache_done = 0;

    if (!check_dac && !skip_prefix_for_misc &&
        init_path[0] == '/' &&
        vfs_split_clean_parent(init_path, init_len, &parent_len, &tail_len)) {
        vfs_prefix_hit_t pfx_hit;
        if (vfs_cache_lookup_prefix(init_path, parent_len, &pfx_hit, &snap_pfx_gen) &&
            pfx_hit.canon_len > 1U && (size_t)pfx_hit.canon_len < sizeof(sc->path_a)) {
            u_memcpy(cur_vpath, pfx_hit.canon_vpath, (size_t)pfx_hit.canon_len + 1U);
            cur_len = (size_t)pfx_hit.canon_len;
            hops    = (int)pfx_hit.hops;
            if (ovl_on) {
                ovl_ctx.root_opq       = (int)pfx_hit.root_opq;
                ovl_ctx.root_opq_known = 1;
                if (pfx_hit.in_ovl) {
                    ovl_ctx.synced           = 1;
                    ovl_ctx.upper_alive      = (int)pfx_hit.upper_alive;
                    ovl_ctx.self_opq         = (int)pfx_hit.self_opq;
                    ovl_ctx.lower_alive_mask = pfx_hit.lower_alive_mask;
                    ovl_ctx.whited_out       = 0;
                }
            }
            rem_pos = (rem_cap - 1U) - tail_len;
            u_memcpy(rem_buf + rem_pos, init_path + parent_len, tail_len + 1U);
            parent_cache_done = 1;
        } else {
            u_memcpy(rem_buf + rem_pos, init_path, init_len + 1U);
            track_parent   = 1;
            leaf_start_pos = (rem_cap - 1U) - (tail_len - 1U);
        }
    } else {
        u_memcpy(rem_buf + rem_pos, init_path, init_len + 1U);
    }

    if ((from_self_proc_exe || skip_prefix_for_misc) &&
        vfs_has_uphl_reserved_comp(init_path, init_len)) {
        uphl_allow_start = rem_pos;
        uphl_allow_end   = rem_pos + init_len;
    }

    uint32_t last_step_mode    = 0U;
    int      last_step_ovl     = 0;
    int      last_step_not_lnk = 0;
    int      checked_start_dir = 0;

    /* Walk path components left-to-right with POSIX symlink expansion. */
    for (;;) {
        while (rem_buf[rem_pos] == '/') {
            rem_pos++;
        }
        if (!parent_cache_done && track_parent && rem_pos == leaf_start_pos) {
            parent_cache_done = 1;
            vfs_prefix_hit_t st_val;
            if (!vfs_is_proc_or_dev_vpath(cur_vpath, cur_len) &&
                !vfs_has_uphl_reserved_comp(cur_vpath, cur_len) &&
                cur_len > 1U && cur_len < sizeof(st_val.canon_vpath)) {
                int store_ok = 0;
                u_memset(&st_val, 0, sizeof(st_val));
                if (last_step_ovl && ovl_ctx.synced && !ovl_ctx.whited_out &&
                    (last_step_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
                    u_memcpy(st_val.canon_vpath, cur_vpath, cur_len + 1U);
                    st_val.canon_len        = (uint16_t)cur_len;
                    st_val.lower_alive_mask = ovl_ctx.lower_alive_mask;
                    st_val.in_ovl           = 1U;
                    st_val.upper_alive      = (uint8_t)ovl_ctx.upper_alive;
                    st_val.self_opq         = (uint8_t)ovl_ctx.self_opq;
                    st_val.root_opq         = ovl_ctx.root_opq_known ? (uint8_t)ovl_ctx.root_opq : 0U;
                    st_val.hops             = (uint8_t)hops;
                    store_ok                = 1;
                } else if (!last_step_ovl && last_step_not_lnk) {
                    u_memcpy(st_val.canon_vpath, cur_vpath, cur_len + 1U);
                    st_val.canon_len   = (uint16_t)cur_len;
                    st_val.in_ovl      = 0U;
                    st_val.upper_alive = 0U;
                    st_val.self_opq    = 0U;
                    st_val.root_opq    = (ovl_on && ovl_ctx.root_opq_known)
                                         ? (uint8_t)ovl_ctx.root_opq : 0U;
                    st_val.hops        = (uint8_t)hops;
                    store_ok           = 1;
                }
                if (store_ok) {
                    vfs_cache_store_prefix(init_path, parent_len, snap_pfx_gen, &st_val);
                }
            }
        }
        if (rem_buf[rem_pos] == '\0') {
            break;
        }

        size_t comp_start = rem_pos;
        while (rem_buf[rem_pos] != '\0' && rem_buf[rem_pos] != '/') {
            rem_pos++;
        }
        size_t comp_len = rem_pos - comp_start;
        const char *comp = rem_buf + comp_start;

        int followed_by_slash = (rem_buf[rem_pos] == '/') ? 1 : 0;
        size_t peek = rem_pos;
        while (rem_buf[peek] == '/') {
            peek++;
        }
        int has_more = (rem_buf[peek] != '\0') ? 1 : 0;

        if (!has_more && followed_by_slash) {
            had_trailing_slash = 1;
        }

        /* Handle "." and ".." */
        if (comp_len == 1 && comp[0] == '.') {
            continue;
        }
        if (check_dac && !checked_start_dir) {
            checked_start_dir = 1;
            if (cur_len > 1U && !vfs_is_pseudo_fs_vpath(cur_vpath)) {
                if (map_vpath_to_host(cur_vpath, cur_len, sc->misc, sizeof(sc->misc),
                                      NULL, NULL, NULL) == 0 &&
                    sigsys_nonroot_check_dir_dac(cur_vpath, sc->misc,
                                                 chk_uid, chk_gid, 1) < 0) {
                    ret = -U_EACCES;
                    goto out;
                }
            }
        }
        if (comp_len == 2 && comp[0] == '.' && comp[1] == '.') {
            cur_len = vfs_vpath_pop_confined(cur_vpath, cur_len);
            have_cached_host  = 0;
            ovl_ctx.synced    = 0;
            last_step_mode    = 0U;
            last_step_ovl     = 0;
            last_step_not_lnk = 0;
            continue;
        }

        /* W6-5b: Hide internal .uphl_store / .uphl_<16hex>[.n] / .uphl_mv_* from direct guest access. */
        int uphl_allowed = (comp_start >= uphl_allow_start && comp_start < uphl_allow_end) ? 1 : 0;
        if (!uphl_allowed && vfs_is_uphl_reserved_comp(comp, comp_len)) {
            ret = -U_ENOENT;
            goto out;
        }

        /* Append component to cur_vpath. */
        size_t prev_len = cur_len;
        size_t need = (cur_len == 1) ? (1 + comp_len) : (cur_len + 1 + comp_len);
        if (need >= sizeof(sc->path_a)) {
            ret = -U_ENAMETOOLONG;
            goto out;
        }
        if (cur_len > 1) {
            cur_vpath[cur_len++] = '/';
        }
        u_memcpy(cur_vpath + cur_len, comp, comp_len);
        cur_len += comp_len;
        cur_vpath[cur_len] = '\0';
        have_cached_host = 0;

        /* Block host-escape and sensitive metadata paths under /proc/<non-guest-pid>/. */
        if ((cur_len >= 8U && cur_vpath[1] == 'p' && u_memcmp(cur_vpath, "/proc/", 6U) == 0) ||
            vmnt_has_vproc_mounts()) {
            int pblk = vproc_check_host_proc_access(cur_vpath);
            if (pblk < 0) {
                ret = pblk;
                goto out;
            }
        }

        int should_follow = has_more ||
                            (followed_by_slash && fmode != VFS_NOFOLLOW_PARENT) ||
                            (fmode == VFS_FOLLOW_FINAL);
        int try_uphl_nofollow = (!should_follow &&
                                 !uphl_final_followed &&
                                 fmode == VFS_NOFOLLOW_FINAL &&
                                 (g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM)) ? 1 : 0;

        /* Confine /proc/{self,thread-self,<guest_pid>,1}[/task/<tid>]/root (including
         * mounted proc aliases) to guest virtual root / active virtual chroot. */
        if (should_follow && comp_len == 4U &&
            comp[0] == 'r' && comp[1] == 'o' && comp[2] == 'o' && comp[3] == 't' &&
            ((cur_len >= 11U && cur_vpath[1] == 'p' && u_memcmp(cur_vpath, "/proc/", 6U) == 0) ||
             vmnt_has_vproc_mounts())) {
            int prr = vfs_check_proc_root_link(cur_vpath, cur_len, sc->misc, sizeof(sc->misc));
            if (prr < 0) {
                ret = prr;
                goto out;
            }
            if (prr > 0) {
                hops++;
                if (hops > VFS_MAX_SYMLINKS) {
                    ret = -U_ELOOP;
                    goto out;
                }
                vfs_reset_to_vroot(cur_vpath, sizeof(sc->path_a), &cur_len);
                have_cached_host  = 0;
                ovl_ctx.synced    = 0;
                last_step_mode    = 0U;
                last_step_ovl     = 0;
                last_step_not_lnk = 0;
                checked_start_dir = 0;
                track_parent      = 0;
                parent_cache_done = 1;
                if (uphl_allow_start < rem_pos) {
                    uphl_allow_start = rem_pos;
                }
                continue;
            }
        }

        /* Special virtual interception for /proc/<self|thread-self|my_pid|1>/exe. */
        if (!g_state.virt_chroot_active && should_follow &&
            cur_len >= 11U && u_memcmp(cur_vpath, "/proc/", 6U) == 0 &&
            g_state.guest_exe_vpath[0] == '/' &&
            vfs_is_self_proc_exe(cur_vpath, cur_len)) {
            hops++;
            if (hops > VFS_MAX_SYMLINKS) {
                ret = -U_ELOOP;
                goto out;
            }
            size_t elen = u_strlen(g_state.guest_exe_vpath);
            if (elen > rem_pos) {
                ret = -U_ENAMETOOLONG;
                goto out;
            }
            if (!has_more) {
                from_self_proc_exe = 1;
            }
            cur_vpath[0] = '/';
            cur_vpath[1] = '\0';
            cur_len      = 1;
            ovl_ctx.synced    = 0;
            last_step_mode    = 0U;
            last_step_ovl     = 0;
            last_step_not_lnk = 0;
            int exe_has_uphl  = vfs_has_uphl_reserved_comp(g_state.guest_exe_vpath, elen);
            if (exe_has_uphl) {
                if (rem_pos > uphl_allow_end) {
                    uphl_allow_end = rem_pos;
                }
            } else if (uphl_allow_start < rem_pos) {
                uphl_allow_start = rem_pos;
            }
            rem_pos     -= elen;
            u_memcpy(rem_buf + rem_pos, g_state.guest_exe_vpath, elen);
            if (exe_has_uphl) {
                uphl_allow_start = rem_pos;
            }
            continue;
        }

        /* W6-6/W7-4: Virtual /proc/<other_pid>/exe redirect. */
        if (should_follow && cur_len >= 11U && u_memcmp(cur_vpath, "/proc/", 6U) == 0 &&
            (g_state.cfg.flags & ULEXEC_FLAG_VPROC) &&
            !vfs_is_self_proc_exe(cur_vpath, cur_len) &&
            vproc_resolve_other_exe_vpath(cur_vpath, sc->misc, sizeof(sc->misc)) &&
            sc->misc[0] == '/') {
            hops++;
            if (hops > VFS_MAX_SYMLINKS) {
                ret = -U_ELOOP;
                goto out;
            }
            size_t elen = u_strlen(sc->misc);
            if (elen > rem_pos) {
                ret = -U_ENAMETOOLONG;
                goto out;
            }
            cur_vpath[0]      = '/';
            cur_vpath[1]      = '\0';
            cur_len           = 1;
            ovl_ctx.synced    = 0;
            last_step_mode    = 0U;
            last_step_ovl     = 0;
            last_step_not_lnk = 0;
            int exe_has_uphl  = vfs_has_uphl_reserved_comp(sc->misc, elen);
            if (exe_has_uphl) {
                if (rem_pos > uphl_allow_end) {
                    uphl_allow_end = rem_pos;
                }
            } else if (uphl_allow_start < rem_pos) {
                uphl_allow_start = rem_pos;
            }
            rem_pos -= elen;
            u_memcpy(rem_buf + rem_pos, sc->misc, elen);
            if (exe_has_uphl) {
                uphl_allow_start = rem_pos;
            }
            continue;
        }

        /* #9c.3: Virtual /proc/self/fd/<cg_fd>[/<subpath>] & /dev/fd/<cg_fd> expansion. */
        if (should_follow && (g_state.cfg.flags & ULEXEC_FLAG_VPROC) &&
            vproc_has_active_cg_dirs()) {
            int pfd = -1;
            if (vfs_parse_self_proc_fd_vpath(cur_vpath, cur_len, &pfd) &&
                vproc_lookup_cg_dir_vpath(pfd, sc->misc, sizeof(sc->misc)) == 0 &&
                sc->misc[0] == '/') {
                hops++;
                if (hops > VFS_MAX_SYMLINKS) {
                    ret = -U_ELOOP;
                    goto out;
                }
                size_t elen = u_strlen(sc->misc);
                if (elen > rem_pos) {
                    ret = -U_ENAMETOOLONG;
                    goto out;
                }
                cur_vpath[0]      = '/';
                cur_vpath[1]      = '\0';
                cur_len           = 1;
                ovl_ctx.synced    = 0;
                last_step_mode    = 0U;
                last_step_ovl     = 0;
                last_step_not_lnk = 0;
                if (uphl_allow_start < rem_pos) {
                    uphl_allow_start = rem_pos;
                }
                rem_pos -= elen;
                u_memcpy(rem_buf + rem_pos, sc->misc, elen);
                continue;
            }
        }

        int use_ovl_step = (ovl_on &&
                            vfs_find_mount(cur_vpath, cur_len, NULL) < 0 &&
                            !(vmnt_has_mounts() && vmnt_covers_vpath(cur_vpath, cur_len)) &&
                            !(g_state.gpu_enabled != 0U &&
                              vfs_is_gpu_virtual_vpath(cur_vpath, cur_len, 1))) ? 1 : 0;
        if (use_ovl_step) {
            ovl_loc_t step_loc  = OVL_NONE;
            uint32_t  step_mode = 0U;
            int mr = ovl_resolve_step(
                &ovl_ctx, cur_vpath, prev_len, cur_len, comp, comp_len, has_more,
                sc->path_c, sizeof(sc->path_c), sc->misc, sizeof(sc->misc),
                &cached_host_len, &have_cached_host, &step_loc, &step_mode
            );
            if (mr < 0) {
                ret = mr;
                goto out;
            }
            if (uphl_allowed && has_more && vfs_is_uphl_data_comp(comp, comp_len)) {
                if (step_loc == OVL_NONE || step_loc == OVL_WHITEOUT) {
                    ret = -U_ENOENT;
                } else {
                    ret = ((step_mode & VFS_S_IFMT) == VFS_S_IFDIR) ? -U_ENOENT : -U_ENOTDIR;
                }
                goto out;
            }
            /* PR #1: Skip readlinkat() completely when ovl_resolve_step() already
             * proved the component is absent, whited-out, or not S_IFLNK! */
            if ((should_follow || try_uphl_nofollow) &&
                (step_loc == OVL_UPPER || step_loc == OVL_LOWER) &&
                (step_mode & VFS_S_IFMT) == VFS_S_IFLNK) {
                long n = vfs_rel_readlinkat(sc->path_c, sc->misc, sizeof(sc->misc) - 1U);
                if (n == -U_ENAMETOOLONG || n >= (long)(sizeof(sc->misc) - 1)) {
                    if (should_follow) {
                        ret = -U_ENAMETOOLONG;
                        goto out;
                    }
                    n = -1;
                }
                if (n > 0) {
                    sc->misc[n] = '\0';
                    long orig_n = n;
                    n = (long)vfs_strip_proot_l2s_host_prefix(sc->misc, (size_t)n);
                    int is_proot_l2s = (n < orig_n) ? 1 : 0;
                    int is_uphl_target = ((g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM) &&
                                          vfs_is_uphl_target_str(sc->misc)) ? 1 : 0;
                    int follow_this = should_follow;
                    if (!follow_this && is_uphl_target) {
                        follow_this         = 1;
                        uphl_final_followed = 1;
                    }
                    if (follow_this) {
                        if (!is_uphl_target &&
                            should_follow && !has_more && !followed_by_slash &&
                            (g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) &&
                            g_state.cfg.sock_dir[0] == '/') {
                            if (vnet_is_shadow_target(sc->misc) &&
                                vfs_is_real_unix_socket(sc->misc)) {
                                if ((size_t)n + 1 > out_host_sz) {
                                    ret = -U_ENAMETOOLONG;
                                    goto out;
                                }
                                u_memcpy(out_host, sc->misc, (size_t)n + 1);
                                if (out_vpath) {
                                    if (cur_len + 1 > out_vpath_sz) {
                                        ret = -U_ENAMETOOLONG;
                                        goto out;
                                    }
                                    u_memcpy(out_vpath, cur_vpath, cur_len + 1);
                                }
                                if (out_mode) {
                                    *out_mode = VFS_S_IFSOCK;
                                }
                                ret = 0;
                                goto out;
                            }
                        }

                        hops++;
                        if (hops > VFS_MAX_SYMLINKS) {
                            ret = -U_ELOOP;
                            goto out;
                        }
                        if ((size_t)n > rem_pos) {
                            ret = -U_ENAMETOOLONG;
                            goto out;
                        }
                        if ((is_uphl_target || is_proot_l2s) && !has_more && keep_uphl_vpath &&
                            !saved_uphl_vpath && out_vpath && out_vpath_sz > 0U) {
                            if (cur_len + 1U > out_vpath_sz) {
                                ret = -U_ENAMETOOLONG;
                                goto out;
                            }
                            u_memcpy(out_vpath, cur_vpath, cur_len + 1U);
                            saved_uphl_vpath = 1;
                        }
                        have_cached_host  = 0;
                        last_step_mode    = 0U;
                        last_step_ovl     = 0;
                        last_step_not_lnk = 0;
                        if (sc->misc[0] == '/') {
                            if (!is_uphl_target) {
                                if (uphl_allow_start < rem_pos) {
                                    uphl_allow_start = rem_pos;
                                }
                                if (!check_dac && !g_state.virt_chroot_active &&
                                    vfs_try_prefix_abs_symlink(sc->misc, (size_t)n, ovl_on,
                                                               cur_vpath, sizeof(sc->path_a),
                                                               &cur_len, &hops, &ovl_ctx,
                                                               rem_buf, &rem_pos)) {
                                    continue;
                                }
                            }
                            vfs_reset_to_vroot(cur_vpath, sizeof(sc->path_a), &cur_len);
                        } else {
                            cur_len = vfs_vpath_pop(cur_vpath, cur_len);
                        }
                        ovl_ctx.synced = 0;
                        if (is_uphl_target) {
                            if (rem_pos > uphl_allow_end) {
                                uphl_allow_end = rem_pos;
                            }
                        } else if (uphl_allow_start < rem_pos) {
                            uphl_allow_start = rem_pos;
                        }
                        rem_pos -= (size_t)n;
                        u_memcpy(rem_buf + rem_pos, sc->misc, (size_t)n);
                        if (is_uphl_target) {
                            uphl_allow_start = rem_pos;
                        }
                        continue;
                    }
                } else if (n == 0 && should_follow) {
                    ret = -U_ENOENT;
                    goto out;
                }
            }
            if (has_more &&
                (step_loc == OVL_UPPER || step_loc == OVL_LOWER) &&
                (step_mode & VFS_S_IFMT) != VFS_S_IFDIR &&
                (step_mode & VFS_S_IFMT) != VFS_S_IFLNK) {
                ret = -U_ENOTDIR;
                goto out;
            }
            last_step_ovl     = 1;
            last_step_mode    = step_mode;
            last_step_not_lnk = 0;
        } else {
            ovl_ctx.synced    = 0;
            last_step_ovl     = 0;
            last_step_mode    = 0U;
            last_step_not_lnk = 0;
            if (should_follow || try_uphl_nofollow) {
                int passthrough = 0;
                uint32_t mapped_mode = 0U;
                int mr = map_vpath_to_host(cur_vpath, cur_len, sc->path_c,
                                           sizeof(sc->path_c), &cached_host_len,
                                           &passthrough, &mapped_mode);
                if (mr < 0) {
                    ret = mr;
                    goto out;
                }
                have_cached_host = 1;
                last_step_mode   = mapped_mode;

                if (uphl_allowed && has_more && vfs_is_uphl_data_comp(comp, comp_len)) {
                    struct u_stat bst;
                    ret = (vfs_rel_newfstatat(sc->path_c, &bst, U_AT_SYMLINK_NOFOLLOW) == 0)
                          ? -U_ENOTDIR : -U_ENOENT;
                    goto out;
                }

                if (!passthrough &&
                    (mapped_mode == 0U || (mapped_mode & VFS_S_IFMT) == VFS_S_IFLNK)) {
                    long n = vfs_rel_readlinkat(sc->path_c, sc->misc, sizeof(sc->misc) - 1U);
                    if (n == -U_ENAMETOOLONG || n >= (long)(sizeof(sc->misc) - 1)) {
                        if (should_follow) {
                            ret = -U_ENAMETOOLONG;
                            goto out;
                        }
                        n = -1;
                    }
                    if (n > 0) {
                        sc->misc[n] = '\0';
                        long orig_n = n;
                        n = (long)vfs_strip_proot_l2s_host_prefix(sc->misc, (size_t)n);
                        int is_proot_l2s = (n < orig_n) ? 1 : 0;
                        int is_uphl_target = ((g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM) &&
                                              vfs_is_uphl_target_str(sc->misc)) ? 1 : 0;
                        int follow_this = should_follow;
                        if (!follow_this && is_uphl_target) {
                            follow_this         = 1;
                            uphl_final_followed = 1;
                        }
                        if (follow_this) {
                            /* Preserve AF_UNIX 108B shadow symlink target (<sock_dir>/<flat>.sock)
                             * so stat()/chmod()/faccessat() resolve to the real host shadow socket
                             * instead of re-rooting <sock_dir> inside container rootfs.
                             * Strictly validate flat basename + ".sock" suffix via
                             * vnet_is_shadow_target() AND verify via lstat that the target is a real
                             * S_IFSOCK (never a symlink/regular file planted inside <sock_dir>). */
                            if (!is_uphl_target &&
                                should_follow && !has_more && !followed_by_slash &&
                                (g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) &&
                                g_state.cfg.sock_dir[0] == '/') {
                                if (vnet_is_shadow_target(sc->misc) &&
                                    vfs_is_real_unix_socket(sc->misc)) {
                                    if ((size_t)n + 1 > out_host_sz) {
                                        ret = -U_ENAMETOOLONG;
                                        goto out;
                                    }
                                    u_memcpy(out_host, sc->misc, (size_t)n + 1);
                                    if (out_vpath) {
                                        if (cur_len + 1 > out_vpath_sz) {
                                            ret = -U_ENAMETOOLONG;
                                            goto out;
                                        }
                                        u_memcpy(out_vpath, cur_vpath, cur_len + 1);
                                    }
                                    if (out_mode) {
                                        *out_mode = VFS_S_IFSOCK;
                                    }
                                    ret = 0;
                                    goto out;
                                }
                            }

                            hops++;
                            if (hops > VFS_MAX_SYMLINKS) {
                                ret = -U_ELOOP;
                                goto out;
                            }
                            if ((size_t)n > rem_pos) {
                                ret = -U_ENAMETOOLONG;
                                goto out;
                            }
                            if ((is_uphl_target || is_proot_l2s) && !has_more && keep_uphl_vpath &&
                                !saved_uphl_vpath && out_vpath && out_vpath_sz > 0U) {
                                if (cur_len + 1U > out_vpath_sz) {
                                    ret = -U_ENAMETOOLONG;
                                    goto out;
                                }
                                u_memcpy(out_vpath, cur_vpath, cur_len + 1U);
                                saved_uphl_vpath = 1;
                            }
                            have_cached_host  = 0;
                            last_step_mode    = 0U;
                            last_step_ovl     = 0;
                            last_step_not_lnk = 0;
                            if (sc->misc[0] == '/') {
                                if (!is_uphl_target) {
                                    if (uphl_allow_start < rem_pos) {
                                        uphl_allow_start = rem_pos;
                                    }
                                    if (!check_dac && !g_state.virt_chroot_active &&
                                        vfs_try_prefix_abs_symlink(sc->misc, (size_t)n, ovl_on,
                                                                   cur_vpath, sizeof(sc->path_a),
                                                                   &cur_len, &hops, &ovl_ctx,
                                                                   rem_buf, &rem_pos)) {
                                        continue;
                                    }
                                }
                                /* Absolute symlink stays confined inside container/chroot root! */
                                vfs_reset_to_vroot(cur_vpath, sizeof(sc->path_a), &cur_len);
                            } else {
                                /* Relative symlink resolves against parent directory. */
                                cur_len = vfs_vpath_pop(cur_vpath, cur_len);
                            }
                            ovl_ctx.synced = 0;
                            if (is_uphl_target) {
                                if (rem_pos > uphl_allow_end) {
                                    uphl_allow_end = rem_pos;
                                }
                            } else if (uphl_allow_start < rem_pos) {
                                uphl_allow_start = rem_pos;
                            }
                            rem_pos -= (size_t)n;
                            u_memcpy(rem_buf + rem_pos, sc->misc, (size_t)n);
                            if (is_uphl_target) {
                                uphl_allow_start = rem_pos;
                            }
                            continue;
                        }
                    } else if (n == 0 && should_follow) {
                        ret = -U_ENOENT;
                        goto out;
                    } else if (n == -U_EINVAL) {
                        last_step_not_lnk = 1;
                    }
                    /* n < 0: not a symlink or target does not exist yet — continue walking. */
                } else if (!passthrough && mapped_mode != 0U &&
                           (mapped_mode & VFS_S_IFMT) != VFS_S_IFLNK) {
                    last_step_not_lnk = 1;
                }
            }
        }

        /* #5: Non-root ancestor traverse DAC (X_OK) on resolved intermediate directories. */
        if (has_more && check_dac && !uphl_allowed && have_cached_host &&
            (!last_step_ovl || (last_step_mode & VFS_S_IFMT) == VFS_S_IFDIR) &&
            !vfs_is_pseudo_fs_vpath(cur_vpath) &&
            !(g_state.gpu_enabled != 0U && vfs_is_gpu_vproc_vpath(cur_vpath, cur_len))) {
            if (sigsys_nonroot_check_dir_dac(cur_vpath, sc->path_c,
                                             chk_uid, chk_gid, 1) < 0) {
                ret = -U_EACCES;
                goto out;
            }
        }
    }

    /* Final mapping from normalized cur_vpath to out_host (PR #1: reuse cached mapping!). */
    size_t final_host_len = 0;
    if (g_state.gpu_enabled != 0U) {
        int gr = vfs_map_gpu_vpath(cur_vpath, cur_len, out_host, out_host_sz,
                                   &final_host_len, NULL);
        if (gr < 0) {
            ret = gr;
            goto out;
        }
        if (gr > 0) {
            last_step_mode = 0U;
            goto gpu_vpath_done;
        }
    }
    if (have_cached_host) {
        if (cached_host_len + 1U > out_host_sz) {
            ret = -U_ENAMETOOLONG;
            goto out;
        }
        u_memcpy(out_host, sc->path_c, cached_host_len + 1U);
        final_host_len = cached_host_len;
    } else {
        uint32_t final_mode = 0U;
        ret = map_vpath_to_host(cur_vpath, cur_len, out_host, out_host_sz,
                                &final_host_len, NULL, &final_mode);
        if (ret < 0) {
            goto out;
        }
        last_step_mode = final_mode;
    }
gpu_vpath_done:

    /* W9-R1: Post-unlink /proc/self/exe fallback to backing .uphl_store file. */
    if (from_self_proc_exe && !had_trailing_slash &&
        g_state.guest_exe_uphl_vpath[0] == '/' &&
        !vfs_is_uphl_data_name(vfs_path_basename(out_host))) {
        struct u_stat est;
        if (vfs_rel_newfstatat(out_host, &est, 0) < 0) {
            size_t   uphl_vlen = u_strlen(g_state.guest_exe_uphl_vpath);
            size_t   fb_hlen   = 0U;
            uint32_t fb_mode   = 0U;
            if (map_vpath_to_host(g_state.guest_exe_uphl_vpath, uphl_vlen,
                                  sc->path_c, sizeof(sc->path_c),
                                  &fb_hlen, NULL, &fb_mode) == 0 &&
                vfs_rel_newfstatat(sc->path_c, &est, 0) == 0) {
                if (fb_hlen + 1U > out_host_sz) {
                    ret = -U_ENAMETOOLONG;
                    goto out;
                }
                u_memcpy(out_host, sc->path_c, fb_hlen + 1U);
                final_host_len = fb_hlen;
                last_step_mode = fb_mode ? fb_mode : est.st_mode;
            }
        }
    }

    /* Preserve explicit trailing slash for POSIX ENOTDIR/EISDIR semantics on non-root paths. */
    if (had_trailing_slash && cur_len > 1 &&
        final_host_len > 0 && out_host[final_host_len - 1] != '/') {
        if (final_host_len + 2 > out_host_sz) {
            ret = -U_ENAMETOOLONG;
            goto out;
        }
        out_host[final_host_len++] = '/';
        out_host[final_host_len]   = '\0';
    }

    if (out_vpath && !saved_uphl_vpath) {
        if (cur_len + 1 > out_vpath_sz) {
            ret = -U_ENAMETOOLONG;
            goto out;
        }
        u_memcpy(out_vpath, cur_vpath, cur_len + 1);
    }

    if (out_mode) {
        *out_mode = last_step_mode;
    }

    ret = 0;

out:
    ulexec_release_scratch(sc);
    return ret;
}

int vfs_resolve_at(
    int         dirfd,
    const char *path,
    int         follow_final,
    char       *out_host,
    size_t      out_host_sz,
    char       *out_vpath,
    size_t      out_vpath_sz
) {
    return vfs_resolve_at_mode(dirfd, path, follow_final,
                               out_host, out_host_sz,
                               out_vpath, out_vpath_sz, NULL);
}

/* =========================================================================
 * 3. vfs_resolve_path
 * ========================================================================= */
int vfs_resolve_path(
    const char *vpath,
    int         follow_final,
    char       *out_host,
    size_t      out_host_sz
) {
    return vfs_resolve_at(U_AT_FDCWD, vpath, follow_final, out_host, out_host_sz, NULL, 0);
}

/* =========================================================================
 * 4. Fake-Root 0555 Parent Unlock, Shared-Inode .uphl_<16hex> Hardlinks,
 *    O_TMPFILE|O_EXCL Tracking, Filtered getdents & vfs_linkat_emulated
 * ========================================================================= */

#define VFS_L2S_MAX          64
#define VFS_TMPFILE_EXCL_MAX 16
#define VFS_UPHL_CACHE_MAX   32
#define VFS_UPHL_PATH_CAP    1024U

typedef struct {
    uint8_t  in_use;
    uint64_t dev1;
    uint64_t ino1;
    uint64_t dev2;
    uint64_t ino2;
    uint32_t seq;
} vfs_l2s_pair_t;

typedef struct {
    uint64_t dev;
    uint64_t ino;
} vfs_tmpfile_excl_t;

typedef struct {
    uint8_t  in_use;
    uint64_t dev;
    uint64_t ino;
    uint32_t seq;
    char     sidecar[VFS_UPHL_PATH_CAP];
    char     uphl_vpath[ULEXEC_MAX_PATH];
    char     guest_vpath[ULEXEC_MAX_PATH];
} vfs_uphl_cache_entry_t;

static volatile uint32_t      g_l2s_lock            = 0U;
static volatile int           g_l2s_active          = 0;
static uint32_t               g_l2s_seq             = 0U;
static vfs_l2s_pair_t         g_l2s_pairs[VFS_L2S_MAX];

static volatile int           g_tmpfile_excl_active = 0;
static uint32_t               g_tmpfile_excl_next   = 0U;
static vfs_tmpfile_excl_t     g_tmpfile_excl[VFS_TMPFILE_EXCL_MAX];

static volatile int           g_uphl_active         = 0;
static uint32_t               g_uphl_seq            = 0U;
static volatile uint32_t      g_uphl_id_seq         = 0U;
static volatile uint32_t      g_uphl_mv_seq         = 0U;
static vfs_uphl_cache_entry_t g_uphl_ino_cache[VFS_UPHL_CACHE_MAX];

static inline uint64_t vfs_makedev(uint32_t maj, uint32_t min) {
    return ((uint64_t)(min & 0xffU)) |
           (((uint64_t)(maj & 0xfffU)) << 8) |
           (((uint64_t)(min & ~0xffU)) << 12) |
           (((uint64_t)(maj & ~0xfffU)) << 32);
}

static inline int vfs_is_fakeroot_zero(void) {
    return ((g_state.cfg.flags & (ULEXEC_FLAG_FAKE_ROOT | ULEXEC_FLAG_DAC_OVERRIDE)) ==
            (ULEXEC_FLAG_FAKE_ROOT | ULEXEC_FLAG_DAC_OVERRIDE) &&
            g_state.virt_euid == 0U) ? 1 : 0;
}

static uint32_t vfs_l2s_count_locked(uint64_t dev, uint64_t ino) {
    uint32_t extra = 0U;
    for (int i = 0; i < VFS_L2S_MAX; i++) {
        if (g_l2s_pairs[i].in_use &&
            ((g_l2s_pairs[i].dev1 == dev && g_l2s_pairs[i].ino1 == ino) ||
             (g_l2s_pairs[i].dev2 == dev && g_l2s_pairs[i].ino2 == ino))) {
            extra++;
        }
    }
    return extra;
}

/* Record an emulated hardlink pair so stat/statx report st_nlink >= 2 (needed by shadow/groupadd). */
static void vfs_l2s_record(const struct u_stat *old_st, const char *new_host) {
    if (!old_st || !new_host || old_st->st_ino == 0ULL) {
        return;
    }
    struct u_stat new_st;
    u_memset(&new_st, 0, sizeof(new_st));
    if (vfs_rel_newfstatat(new_host, &new_st, U_AT_SYMLINK_NOFOLLOW) < 0 ||
        new_st.st_ino == 0ULL) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_l2s_lock, &saved_mask);
    int slot = -1;
    int oldest = 0;
    for (int i = 0; i < VFS_L2S_MAX; i++) {
        if (!g_l2s_pairs[i].in_use) {
            slot = i;
            break;
        }
        if (g_l2s_pairs[i].seq < g_l2s_pairs[oldest].seq) {
            oldest = i;
        }
    }
    if (slot < 0) {
        slot = oldest;
    }
    g_l2s_pairs[slot].in_use = 1U;
    g_l2s_pairs[slot].dev1   = old_st->st_dev;
    g_l2s_pairs[slot].ino1   = old_st->st_ino;
    g_l2s_pairs[slot].dev2   = new_st.st_dev;
    g_l2s_pairs[slot].ino2   = new_st.st_ino;
    g_l2s_pairs[slot].seq    = ++g_l2s_seq;
    g_l2s_active = 1;
    u_pid_spin_unlock_sig(&g_l2s_lock, saved_mask);
}

void vfs_l2s_adjust_stat(void *stat_buf) {
    if (!g_l2s_active || !stat_buf) {
        return;
    }
    struct u_stat st;
    u_memcpy(&st, stat_buf, sizeof(st));
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_l2s_lock, &saved_mask);
    uint32_t extra = vfs_l2s_count_locked(st.st_dev, st.st_ino);
    u_pid_spin_unlock_sig(&g_l2s_lock, saved_mask);
    if (extra > 0U) {
        st.st_nlink += extra;
        u_memcpy(stat_buf, &st, sizeof(st));
    }
}

void vfs_l2s_adjust_statx(void *stx_buf) {
    if (!g_l2s_active || !stx_buf) {
        return;
    }
    uint8_t *sxb = (uint8_t *)stx_buf;
    uint32_t maj = 0U, min = 0U, nlink = 0U;
    uint64_t ino = 0ULL;
    u_memcpy(&nlink, sxb + 16U, sizeof(nlink));
    u_memcpy(&ino,   sxb + 32U, sizeof(ino));
    u_memcpy(&maj,   sxb + 136U, sizeof(maj));
    u_memcpy(&min,   sxb + 140U, sizeof(min));
    uint64_t dev = vfs_makedev(maj, min);
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_l2s_lock, &saved_mask);
    uint32_t extra = vfs_l2s_count_locked(dev, ino);
    u_pid_spin_unlock_sig(&g_l2s_lock, saved_mask);
    if (extra > 0U) {
        nlink += extra;
        u_memcpy(sxb + 16U, &nlink, sizeof(nlink));
    }
}

void vfs_l2s_pre_unlink(const char *host_path, uint64_t *out_dev, uint64_t *out_ino) {
    if (out_dev) *out_dev = 0ULL;
    if (out_ino) *out_ino = 0ULL;
    if (!g_l2s_active || !host_path || !out_dev || !out_ino) {
        return;
    }
    struct u_stat st;
    u_memset(&st, 0, sizeof(st));
    if (vfs_rel_newfstatat(host_path, &st, U_AT_SYMLINK_NOFOLLOW) == 0) {
        *out_dev = st.st_dev;
        *out_ino = st.st_ino;
    }
}

void vfs_l2s_commit_unlink(uint64_t dev, uint64_t ino) {
    if (!g_l2s_active || ino == 0ULL) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_l2s_lock, &saved_mask);
    int any = 0;
    for (int i = 0; i < VFS_L2S_MAX; i++) {
        if (!g_l2s_pairs[i].in_use) {
            continue;
        }
        if ((g_l2s_pairs[i].dev1 == dev && g_l2s_pairs[i].ino1 == ino) ||
            (g_l2s_pairs[i].dev2 == dev && g_l2s_pairs[i].ino2 == ino)) {
            g_l2s_pairs[i].in_use = 0U;
            continue;
        }
        any = 1;
    }
    if (!any) {
        g_l2s_active = 0;
    }
    u_pid_spin_unlock_sig(&g_l2s_lock, saved_mask);
}

/* Record an O_TMPFILE|O_EXCL file descriptor so emulated linkat() refuses linking it (-ENOENT). */
void vfs_record_tmpfile_excl(int fd) {
    if (fd < 0) {
        return;
    }
    struct u_stat st;
    u_memset(&st, 0, sizeof(st));
    if (raw_syscall(U_NR_fstat, (long)fd, (long)(uintptr_t)&st, 0, 0, 0, 0) < 0 ||
        st.st_ino == 0ULL) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_l2s_lock, &saved_mask);
    uint32_t idx = g_tmpfile_excl_next & (VFS_TMPFILE_EXCL_MAX - 1U);
    g_tmpfile_excl[idx].dev = st.st_dev;
    g_tmpfile_excl[idx].ino = st.st_ino;
    g_tmpfile_excl_next++;
    g_tmpfile_excl_active = 1;
    u_pid_spin_unlock_sig(&g_l2s_lock, saved_mask);
}

static int vfs_is_tmpfile_excl(uint64_t dev, uint64_t ino) {
    if (!g_tmpfile_excl_active || ino == 0ULL) {
        return 0;
    }
    int found = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_l2s_lock, &saved_mask);
    for (int i = 0; i < VFS_TMPFILE_EXCL_MAX; i++) {
        if (g_tmpfile_excl[i].ino == ino && g_tmpfile_excl[i].dev == dev) {
            found = 1;
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_l2s_lock, saved_mask);
    return found;
}

/* Fake-root (uid=0) DAC unlock/restore for host-owned 0555/0444/0000 directories. */
static __attribute__((noinline)) int vfs_fakeroot_dir_unlock(
    const char *dir_host,
    uint32_t   *out_mode
) {
    if (!vfs_is_fakeroot_zero() || !dir_host || dir_host[0] != '/' || !out_mode) {
        return 0;
    }
    if (vfs_is_ro_host_path(dir_host) || vfs_is_overlay_lower_host_path(dir_host)) {
        return 0;
    }
    struct u_stat st;
    if (vfs_rel_newfstatat(dir_host, &st, U_AT_SYMLINK_NOFOLLOW) < 0) {
        return 0;
    }
    if ((st.st_mode & VFS_S_IFMT) != VFS_S_IFDIR) {
        return 0;
    }
    long host_euid = raw_syscall(U_NR_geteuid, 0, 0, 0, 0, 0, 0);
    if (host_euid < 0 || st.st_uid != (uint32_t)host_euid) {
        return 0;
    }
    uint32_t orig = st.st_mode & 07777U;
    if ((orig & 0300U) == 0300U) {
        return 0;
    }
    if (vfs_rel_fchmodat(dir_host, (long)(orig | 0700U)) < 0) {
        return 0;
    }
    *out_mode = orig;
    return 1;
}

static __attribute__((noinline)) int vfs_fakeroot_parent_unlock(
    const char *host_path,
    char       *out_dir,
    size_t      out_dir_sz,
    uint32_t   *out_mode
) {
    if (!vfs_is_fakeroot_zero() || !host_path || host_path[0] != '/' ||
        !out_dir || out_dir_sz < 2U || !out_mode) {
        return 0;
    }
    if (vfs_host_dirname(host_path, out_dir, out_dir_sz) < 0) {
        return 0;
    }
    return vfs_fakeroot_dir_unlock(out_dir, out_mode);
}

static __attribute__((noinline)) void vfs_fakeroot_parent_restore(
    const char *dir_host,
    uint32_t    orig_mode
) {
    if (!dir_host || dir_host[0] != '/') {
        return;
    }
    (void)vfs_rel_fchmodat(dir_host, (long)(orig_mode & 07777U));
}

/* Fake-root (uid=0) DAC fallback for openat on own 0555 parent dirs and/or 0000/0444 files/dirs. */
static __attribute__((noinline)) long vfs_fakeroot_openat_retry(
    const char *host_path,
    int         oflags,
    long        mode
) {
    if (!vfs_is_fakeroot_zero() || !host_path || host_path[0] != '/') {
        return -U_EACCES;
    }
    if (vfs_is_ro_host_path(host_path) || vfs_is_overlay_lower_host_path(host_path)) {
        return -U_EACCES;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_EACCES;
    }

    long     fd            = -U_EACCES;
    uint32_t p_orig_mode   = 0U;
    int      p_unlocked    = vfs_fakeroot_parent_unlock(host_path, sc->path_a,
                                                        sizeof(sc->path_a), &p_orig_mode);
    if (p_unlocked) {
        fd = vfs_rel_openat(host_path, oflags, mode);
        if (fd != -U_EACCES) {
            vfs_fakeroot_parent_restore(sc->path_a, p_orig_mode);
            ulexec_release_scratch(sc);
            return fd;
        }
    }

    int         h_dfd = U_AT_FDCWD;
    const char *h_rel = host_path;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);

    struct u_stat st;
    if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                    (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
        long host_euid = raw_syscall(U_NR_geteuid, 0, 0, 0, 0, 0, 0);
        if (host_euid >= 0 && st.st_uid == (uint32_t)host_euid) {
            uint32_t ftype     = st.st_mode & VFS_S_IFMT;
            uint32_t orig_perm = st.st_mode & 07777U;
            uint32_t tmp_perm  = orig_perm;

            if (ftype == VFS_S_IFREG && !(oflags & U_O_PATH)) {
                int accmode = oflags & 3;
                int need_r  = (accmode == U_O_RDONLY || accmode == U_O_RDWR) ? 1 : 0;
                int need_w  = (accmode == U_O_WRONLY || accmode == U_O_RDWR ||
                               (oflags & (U_O_TRUNC | U_O_APPEND)) != 0) ? 1 : 0;
                tmp_perm = orig_perm | (need_r ? 0400U : 0U) | (need_w ? 0200U : 0U);
            } else if (ftype == VFS_S_IFDIR) {
                int is_tmp = ((oflags & U_O_TMPFILE) == U_O_TMPFILE) ? 1 : 0;
                tmp_perm = orig_perm | (is_tmp ? 0700U : 0500U);
            }

            if (tmp_perm != orig_perm &&
                raw_syscall(U_NR_fchmodat, (long)h_dfd, (long)(uintptr_t)h_rel,
                            (long)tmp_perm, 0, 0, 0) == 0) {
                fd = raw_syscall(U_NR_openat, (long)h_dfd, (long)(uintptr_t)h_rel,
                                 (long)oflags, mode, 0, 0);
                if (ftype == VFS_S_IFREG && fd >= 0 && !(oflags & U_O_PATH)) {
                    if (raw_syscall(U_NR_fchmod, fd, (long)orig_perm, 0, 0, 0, 0) < 0) {
                        (void)raw_syscall(U_NR_fchmodat, (long)h_dfd, (long)(uintptr_t)h_rel,
                                          (long)orig_perm, 0, 0, 0);
                    }
                } else {
                    (void)raw_syscall(U_NR_fchmodat, (long)h_dfd, (long)(uintptr_t)h_rel,
                                      (long)orig_perm, 0, 0, 0);
                }
            }
        }
    }

    if (p_unlocked) {
        vfs_fakeroot_parent_restore(sc->path_a, p_orig_mode);
    }
    ulexec_release_scratch(sc);
    return fd;
}

static __attribute__((noinline)) long vfs_fakeroot_retry_symlinkat(
    const char *target,
    const char *new_host
) {
    if (!vfs_is_fakeroot_zero()) {
        return -U_EACCES;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_EACCES;
    }
    uint32_t orig_mode = 0U;
    long ret = -U_EACCES;
    if (vfs_fakeroot_parent_unlock(new_host, sc->path_a, sizeof(sc->path_a), &orig_mode)) {
        ret = raw_syscall(U_NR_symlinkat, (long)(uintptr_t)target, U_AT_FDCWD,
                          (long)(uintptr_t)new_host, 0, 0, 0);
        vfs_fakeroot_parent_restore(sc->path_a, orig_mode);
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long vfs_fakeroot_retry_mkdirat(
    const char *host_path,
    long        mode
) {
    if (!vfs_is_fakeroot_zero()) {
        return -U_EACCES;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_EACCES;
    }
    uint32_t orig_mode = 0U;
    long ret = -U_EACCES;
    if (vfs_fakeroot_parent_unlock(host_path, sc->path_a, sizeof(sc->path_a), &orig_mode)) {
        ret = vfs_rel_mkdirat(host_path, mode);
        vfs_fakeroot_parent_restore(sc->path_a, orig_mode);
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long vfs_fakeroot_retry_mknodat(
    const char *host_path,
    long        mode,
    long        dev
) {
    if (!vfs_is_fakeroot_zero()) {
        return -U_EACCES;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_EACCES;
    }
    uint32_t orig_mode = 0U;
    long ret = -U_EACCES;
    if (vfs_fakeroot_parent_unlock(host_path, sc->path_a, sizeof(sc->path_a), &orig_mode)) {
        ret = raw_syscall(U_NR_mknodat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                          mode, dev, 0, 0);
        vfs_fakeroot_parent_restore(sc->path_a, orig_mode);
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long vfs_fakeroot_retry_unlinkat(
    const char *host_path,
    int         flags
) {
    if (!vfs_is_fakeroot_zero()) {
        return -U_EACCES;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_EACCES;
    }
    uint32_t orig_mode = 0U;
    long ret = -U_EACCES;
    if (vfs_fakeroot_parent_unlock(host_path, sc->path_a, sizeof(sc->path_a), &orig_mode)) {
        ret = vfs_rel_unlinkat(host_path, flags);
        vfs_fakeroot_parent_restore(sc->path_a, orig_mode);
    }
    ulexec_release_scratch(sc);
    return ret;
}

static inline long vfs_raw_rename_flags(
    const char  *old_host,
    const char  *new_host,
    unsigned int flags
) {
    if (flags == 0U) {
        return raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)old_host,
                           U_AT_FDCWD, (long)(uintptr_t)new_host, 0, 0);
    }
    return raw_syscall(U_NR_renameat2, U_AT_FDCWD, (long)(uintptr_t)old_host,
                       U_AT_FDCWD, (long)(uintptr_t)new_host, (long)flags, 0);
}

static __attribute__((noinline)) long vfs_fakeroot_retry_renameat(
    const char  *old_host,
    const char  *new_host,
    unsigned int flags
) {
    if (!vfs_is_fakeroot_zero()) {
        return -U_EACCES;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_EACCES;
    }
    uint32_t m1 = 0U, m2 = 0U, m3 = 0U;
    int u1 = vfs_fakeroot_parent_unlock(old_host, sc->path_a, sizeof(sc->path_a), &m1);
    int u2 = vfs_fakeroot_parent_unlock(new_host, sc->path_b, sizeof(sc->path_b), &m2);
    long ret = -U_EACCES;
    if (u1 || u2) {
        ret = vfs_raw_rename_flags(old_host, new_host, flags);
    }
    if (ret == -U_EACCES) {
        /* Moving a 0555 directory itself across parents requires updating its ".." entry. */
        int u3 = vfs_fakeroot_dir_unlock(old_host, &m3);
        if (u3) {
            ret = vfs_raw_rename_flags(old_host, new_host, flags);
            vfs_fakeroot_parent_restore((ret == 0) ? new_host : old_host, m3);
        }
    }
    if (u2) {
        vfs_fakeroot_parent_restore(sc->path_b, m2);
    }
    if (u1) {
        vfs_fakeroot_parent_restore(sc->path_a, m1);
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long vfs_fakeroot_retry_linkat(
    int         olddirfd,
    const char *old_path,
    const char *new_host,
    int         flags
) {
    if (!vfs_is_fakeroot_zero()) {
        return -U_EACCES;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_EACCES;
    }
    uint32_t orig_mode = 0U;
    long ret = -U_EACCES;
    if (vfs_fakeroot_parent_unlock(new_host, sc->path_a, sizeof(sc->path_a), &orig_mode)) {
        ret = raw_syscall(U_NR_linkat, (long)olddirfd, (long)(uintptr_t)old_path,
                          U_AT_FDCWD, (long)(uintptr_t)new_host, (long)flags, 0);
        vfs_fakeroot_parent_restore(sc->path_a, orig_mode);
    }
    ulexec_release_scratch(sc);
    return ret;
}

/* Write full buffer to fd, retrying on EINTR and short writes. */
static long vfs_write_all(int fd, const char *buf, size_t len) {
    size_t off = 0;
    while (off < len) {
        long w = raw_syscall(U_NR_write, fd, (long)(buf + off), (long)(len - off), 0, 0, 0);
        if (w < 0) {
            if (w == -VFS_EINTR) {
                continue;
            }
            return w;
        }
        if (w == 0) {
            return -U_EACCES;
        }
        off += (size_t)w;
    }
    return 0;
}

/* =========================================================================
 * 4b. Shared-Inode .uphl_<16hex> Hardlink Engine & Filtered getdents
 * ========================================================================= */

static void vfs_uphl_cache_put(
    uint64_t    dev,
    uint64_t    ino,
    const char *sidecar_path,
    const char *uphl_vpath,
    const char *guest_vpath
) {
    if (ino == 0ULL || !sidecar_path || sidecar_path[0] != '/') {
        return;
    }
    size_t slen = u_strlen(sidecar_path);
    if (slen == 0U || slen + 1U > VFS_UPHL_PATH_CAP) {
        return;
    }
    size_t uvlen = 0U;
    if (uphl_vpath && uphl_vpath[0] == '/') {
        uvlen = u_strlen(uphl_vpath);
        if (uvlen + 1U > ULEXEC_MAX_PATH) {
            uphl_vpath = NULL;
            uvlen      = 0U;
        }
    } else {
        uphl_vpath = NULL;
    }
    size_t gvlen = 0U;
    if (guest_vpath && guest_vpath[0] == '/' &&
        !vfs_is_uphl_data_basename(guest_vpath)) {
        gvlen = u_strlen(guest_vpath);
        if (gvlen + 1U > ULEXEC_MAX_PATH) {
            guest_vpath = NULL;
            gvlen       = 0U;
        }
    } else {
        guest_vpath = NULL;
    }

    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_l2s_lock, &saved_mask);
    int slot    = -1;
    int matched = 0;
    int oldest  = 0;
    for (int i = 0; i < VFS_UPHL_CACHE_MAX; i++) {
        if (g_uphl_ino_cache[i].in_use &&
            g_uphl_ino_cache[i].dev == dev &&
            g_uphl_ino_cache[i].ino == ino) {
            slot    = i;
            matched = 1;
            break;
        }
        if (slot < 0 && !g_uphl_ino_cache[i].in_use) {
            slot = i;
        }
        if (g_uphl_ino_cache[i].in_use &&
            g_uphl_ino_cache[i].seq < g_uphl_ino_cache[oldest].seq) {
            oldest = i;
        }
    }
    if (slot < 0) {
        slot = oldest;
    }
    if (!matched) {
        g_uphl_ino_cache[slot].uphl_vpath[0]  = '\0';
        g_uphl_ino_cache[slot].guest_vpath[0] = '\0';
    }
    g_uphl_ino_cache[slot].in_use = 1U;
    g_uphl_ino_cache[slot].dev    = dev;
    g_uphl_ino_cache[slot].ino    = ino;
    g_uphl_ino_cache[slot].seq    = ++g_uphl_seq;
    u_memcpy(g_uphl_ino_cache[slot].sidecar, sidecar_path, slen + 1U);
    if (uphl_vpath) {
        u_memcpy(g_uphl_ino_cache[slot].uphl_vpath, uphl_vpath, uvlen + 1U);
    }
    if (guest_vpath) {
        u_memcpy(g_uphl_ino_cache[slot].guest_vpath, guest_vpath, gvlen + 1U);
    }
    g_uphl_active = 1;
    u_pid_spin_unlock_sig(&g_l2s_lock, saved_mask);
}

static int vfs_uphl_cache_lookup(uint64_t dev, uint64_t ino, char *out_sidecar, size_t out_sz) {
    if (!g_uphl_active || ino == 0ULL || !out_sidecar || out_sz == 0U) {
        return 0;
    }
    int found = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_l2s_lock, &saved_mask);
    for (int i = 0; i < VFS_UPHL_CACHE_MAX; i++) {
        if (g_uphl_ino_cache[i].in_use &&
            g_uphl_ino_cache[i].dev == dev &&
            g_uphl_ino_cache[i].ino == ino) {
            size_t slen = u_strlen(g_uphl_ino_cache[i].sidecar);
            if (slen + 1U <= out_sz) {
                u_memcpy(out_sidecar, g_uphl_ino_cache[i].sidecar, slen + 1U);
                found = 1;
            }
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_l2s_lock, saved_mask);
    return found;
}

static void vfs_uphl_cache_remove_by_sidecar(const char *sidecar_path) {
    if (!g_uphl_active || !sidecar_path) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_l2s_lock, &saved_mask);
    int any = 0;
    for (int i = 0; i < VFS_UPHL_CACHE_MAX; i++) {
        if (!g_uphl_ino_cache[i].in_use) {
            continue;
        }
        if (u_strcmp(g_uphl_ino_cache[i].sidecar, sidecar_path) == 0) {
            g_uphl_ino_cache[i].in_use         = 0U;
            g_uphl_ino_cache[i].uphl_vpath[0]  = '\0';
            g_uphl_ino_cache[i].guest_vpath[0] = '\0';
            continue;
        }
        any = 1;
    }
    if (!any) {
        g_uphl_active = 0;
    }
    u_pid_spin_unlock_sig(&g_l2s_lock, saved_mask);
}

#define VFS_UPHL_VPATH_MAGIC 0x5650484CU /* "VPHL" */

static int vfs_is_clean_vprefix(const char *s, size_t len);
static __attribute__((noinline)) int vfs_resolve_uphl_store_target_host(
    const char *target,
    char       *out_host,
    size_t      out_sz
);

/* Cross-PID disk fallback for .uphl_<16hex>.n sidecar guest virtual path (Bug B5).
 * Reads bytes 4.. of the sidecar: [uint32_t magic = "VPHL"][guest_vpath\0]. */
static __attribute__((noinline)) int vfs_uphl_lookup_disk_vpath(
    const char *uphl_vpath,
    size_t      ulen,
    char       *out_vpath,
    size_t      out_sz
) {
    if (!uphl_vpath || ulen < 23U || ulen >= 4096U || !out_vpath || out_sz == 0U) {
        return -U_ENOENT;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOENT;
    }

    int ret = -U_ENOENT;
    /* Trim any trailing " (deleted)" by copying exactly ulen bytes first. */
    u_memcpy(sc->path_a, uphl_vpath, ulen);
    sc->path_a[ulen] = '\0';

    int resolved = vfs_resolve_uphl_store_target_host(sc->path_a, sc->path_b,
                                                      sizeof(sc->path_b) - 2U);
    if (!resolved &&
        vfs_is_clean_vprefix(sc->path_a, ulen) &&
        vfs_is_uphl_data_basename(sc->path_a)) {
        int is_pt = 0;
        if (map_vpath_to_host(sc->path_a, ulen, sc->path_b, sizeof(sc->path_b) - 2U,
                              NULL, &is_pt, NULL) == 0 &&
            !is_pt && sc->path_b[0] == '/') {
            resolved = 1;
        }
    }
    if (!resolved) {
        goto out;
    }

    size_t blen = u_strlen(sc->path_b);
    if (blen == 0U || blen + 3U > sizeof(sc->path_b)) {
        goto out;
    }
    sc->path_b[blen]      = '.';
    sc->path_b[blen + 1U] = 'n';
    sc->path_b[blen + 2U] = '\0';

    long fd = vfs_rel_openat(sc->path_b, U_O_RDONLY | VFS_O_NOFOLLOW | U_O_CLOEXEC, 0);
    if (fd == -U_EACCES && vfs_is_fakeroot_zero()) {
        fd = vfs_fakeroot_openat_retry(sc->path_b, U_O_RDONLY | VFS_O_NOFOLLOW | U_O_CLOEXEC, 0);
    }
    if (fd < 0) {
        goto out;
    }

    long n;
    do {
        n = u_sys_pread64((int)fd, sc->misc, sizeof(sc->misc), 4ULL);
    } while (n == -VFS_EINTR);
    (void)raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);

    if (n < 7L) {
        goto out;
    }
    uint32_t magic = 0U;
    u_memcpy(&magic, sc->misc, sizeof(magic));
    if (magic != VFS_UPHL_VPATH_MAGIC) {
        goto out;
    }
    size_t end = sizeof(magic);
    while (end < (size_t)n && sc->misc[end] != '\0') {
        end++;
    }
    if (end >= (size_t)n) {
        goto out;
    }
    const char *vpath = sc->misc + sizeof(magic);
    size_t vlen = end - sizeof(magic);
    if (vlen < 2U || vpath[0] != '/' || vfs_has_uphl_reserved_comp(vpath, vlen)) {
        goto out;
    }
    if (vlen + 1U > out_sz) {
        ret = -U_ENAMETOOLONG;
        goto out;
    }
    u_memcpy(out_vpath, vpath, vlen + 1U);
    ret = 0;

out:
    ulexec_release_scratch(sc);
    return ret;
}

int vfs_uphl_lookup_guest_vpath(const char *uphl_vpath, char *out_vpath, size_t out_sz) {
    if (out_vpath && out_sz > 0U) {
        out_vpath[0] = '\0';
    }
    if (!uphl_vpath || uphl_vpath[0] != '/' || !out_vpath || out_sz == 0U) {
        return -U_EINVAL;
    }
    size_t ulen = u_strlen(uphl_vpath);
    if (ulen > 10U && u_memcmp(uphl_vpath + ulen - 10U, " (deleted)", 10U) == 0) {
        ulen -= 10U;
    }
    if (g_uphl_active) {
        int      found    = 0;
        int      too_long = 0;
        int      best_idx = -1;
        uint32_t best_seq = 0U;
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_l2s_lock, &saved_mask);
        for (int i = 0; i < VFS_UPHL_CACHE_MAX; i++) {
            if (g_uphl_ino_cache[i].in_use &&
                g_uphl_ino_cache[i].uphl_vpath[0] == '/' &&
                g_uphl_ino_cache[i].guest_vpath[0] == '/') {
                size_t clen = u_strlen(g_uphl_ino_cache[i].uphl_vpath);
                if (clen == ulen &&
                    u_memcmp(g_uphl_ino_cache[i].uphl_vpath, uphl_vpath, ulen) == 0) {
                    if (best_idx < 0 || g_uphl_ino_cache[i].seq >= best_seq) {
                        best_idx = i;
                        best_seq = g_uphl_ino_cache[i].seq;
                    }
                }
            }
        }
        if (best_idx >= 0) {
            size_t glen = u_strlen(g_uphl_ino_cache[best_idx].guest_vpath);
            if (glen + 1U <= out_sz) {
                u_memcpy(out_vpath, g_uphl_ino_cache[best_idx].guest_vpath, glen + 1U);
                found = 1;
            } else {
                too_long = 1;
            }
        }
        u_pid_spin_unlock_sig(&g_l2s_lock, saved_mask);
        if (found) {
            return 0;
        }
        if (too_long) {
            return -U_ENAMETOOLONG;
        }
    }
    if (g_state.guest_exe_uphl_vpath[0] == '/' &&
        g_state.guest_exe_vpath[0] == '/' &&
        !vfs_is_uphl_data_basename(g_state.guest_exe_vpath)) {
        size_t elen = u_strlen(g_state.guest_exe_uphl_vpath);
        if (elen == ulen && u_memcmp(g_state.guest_exe_uphl_vpath, uphl_vpath, ulen) == 0) {
            size_t glen = u_strlen(g_state.guest_exe_vpath);
            if (glen + 1U <= out_sz) {
                u_memcpy(out_vpath, g_state.guest_exe_vpath, glen + 1U);
                return 0;
            }
            return -U_ENAMETOOLONG;
        }
    }
    return vfs_uphl_lookup_disk_vpath(uphl_vpath, ulen, out_vpath, out_sz);
}

int vfs_uphl_lookup_guest_vpath_ino(uint64_t dev, uint64_t ino, char *out_vpath, size_t out_sz) {
    if (out_vpath && out_sz > 0U) {
        out_vpath[0] = '\0';
    }
    if (!g_uphl_active || ino == 0ULL || !out_vpath || out_sz == 0U) {
        return -U_ENOENT;
    }
    int found    = 0;
    int too_long = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_l2s_lock, &saved_mask);
    for (int i = 0; i < VFS_UPHL_CACHE_MAX; i++) {
        if (g_uphl_ino_cache[i].in_use &&
            g_uphl_ino_cache[i].dev == dev &&
            g_uphl_ino_cache[i].ino == ino &&
            g_uphl_ino_cache[i].guest_vpath[0] == '/') {
            size_t glen = u_strlen(g_uphl_ino_cache[i].guest_vpath);
            if (glen + 1U <= out_sz) {
                u_memcpy(out_vpath, g_uphl_ino_cache[i].guest_vpath, glen + 1U);
                found = 1;
            } else {
                too_long = 1;
            }
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_l2s_lock, saved_mask);
    if (found) {
        return 0;
    }
    return too_long ? -U_ENAMETOOLONG : -U_ENOENT;
}

static long vfs_flock_retry(int fd, long op) {
    for (;;) {
        long r = raw_syscall(U_NR_flock, (long)fd, op, 0, 0, 0, 0);
        if (r == -VFS_EINTR) {
            continue;
        }
        return r;
    }
}

static int vfs_uphl_read_cnt_fd(int fd, uint32_t *out_cnt) {
    uint32_t cnt = 0U;
    long n = u_sys_pread64(fd, &cnt, sizeof(cnt), 0ULL);
    if (n != (long)sizeof(cnt)) {
        return -1;
    }
    *out_cnt = cnt;
    return 0;
}

static int vfs_uphl_write_cnt_fd(int fd, uint32_t cnt) {
    long sr = raw_syscall(U_NR_lseek, (long)fd, 0, U_SEEK_SET, 0, 0, 0);
    if (sr < 0) {
        return -1;
    }
    return (vfs_write_all(fd, (const char *)&cnt, sizeof(cnt)) == 0) ? 0 : -1;
}

/* Persist canonical guest virtual path at offset 4 of .uphl_<16hex>.n sidecar
 * in one contiguous write (lseek+write works identically on aarch64/x86_64/armv7l). */
static __attribute__((noinline)) void vfs_uphl_write_vpath_fd(
    int         sfd,
    const char *guest_vpath
) {
    if (sfd < 0 || !guest_vpath || guest_vpath[0] != '/') {
        return;
    }
    size_t vlen = u_strlen(guest_vpath);
    if (vlen < 2U || vfs_has_uphl_reserved_comp(guest_vpath, vlen)) {
        return;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return;
    }
    if (sizeof(uint32_t) + vlen + 1U <= sizeof(sc->misc)) {
        uint32_t magic = VFS_UPHL_VPATH_MAGIC;
        u_memcpy(sc->misc, &magic, sizeof(magic));
        u_memcpy(sc->misc + sizeof(magic), guest_vpath, vlen + 1U);
        long sr = raw_syscall(U_NR_lseek, (long)sfd, 4L, U_SEEK_SET, 0, 0, 0);
        if (sr == 4L) {
            (void)vfs_write_all(sfd, sc->misc, sizeof(magic) + vlen + 1U);
        }
    }
    ulexec_release_scratch(sc);
}

static uint32_t vfs_uphl_read_cnt_path(const char *sidecar_path) {
    long fd = vfs_rel_openat(sidecar_path, U_O_RDONLY | VFS_O_NOFOLLOW | U_O_CLOEXEC, 0);
    if (fd == -U_EACCES && vfs_is_fakeroot_zero()) {
        fd = vfs_fakeroot_openat_retry(sidecar_path, U_O_RDONLY | VFS_O_NOFOLLOW | U_O_CLOEXEC, 0);
    }
    if (fd < 0) {
        return 0U;
    }
    uint32_t cnt = 0U;
    long n = raw_syscall(U_NR_read, fd, (long)(uintptr_t)&cnt, (long)sizeof(cnt), 0, 0, 0);
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (n != (long)sizeof(cnt)) {
        return 0U;
    }
    return cnt;
}

static uint64_t vfs_uphl_gen_id(uint64_t seed_ino) {
    uint32_t seq = u_atomic_inc_u32(&g_uphl_id_seq);
    long pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    u_timespec_t ts;
    ts.tv_sec  = 0;
    ts.tv_nsec = 0;
    (void)raw_syscall(U_NR_clock_gettime, 1L /* CLOCK_MONOTONIC */,
                      (long)(uintptr_t)&ts, 0, 0, 0, 0);
    uint64_t x = seed_ino ^
                 ((uint64_t)(uint32_t)pid << 32) ^
                 ((uint64_t)seq * 0x9e3779b97f4a7c15ULL) ^
                 ((uint64_t)(uint64_t)ts.tv_sec << 20) ^
                 (uint64_t)ts.tv_nsec;
    x += 0x9e3779b97f4a7c15ULL;
    x = (x ^ (x >> 30)) * 0xbf58476d1ce4e5b9ULL;
    x = (x ^ (x >> 27)) * 0x94d049bb133111ebULL;
    x = x ^ (x >> 31);
    return x;
}

static void vfs_fmt_hex64(uint64_t v, char out[17]) {
    static const char hex[] = "0123456789abcdef";
    for (int i = 15; i >= 0; i--) {
        out[i] = hex[v & 0xfU];
        v >>= 4;
    }
    out[16] = '\0';
}

/* Compute clean relative symlink target from absolute dir from_dir to absolute file to_file. */
static int vfs_compute_rel_path(
    const char *from_dir,
    const char *to_file,
    char       *out_rel,
    size_t      out_sz
) {
    if (!from_dir || from_dir[0] != '/' || !to_file || to_file[0] != '/' ||
        !out_rel || out_sz < 2U) {
        return -U_EINVAL;
    }
    size_t flen   = vfs_trim_len(from_dir);
    size_t tlen   = vfs_trim_len(to_file);
    size_t common = 0U;
    size_t i      = 0U;
    while (i < flen && i < tlen && from_dir[i] == to_file[i]) {
        if (from_dir[i] == '/') {
            common = i;
        }
        i++;
    }
    if ((i == flen && (i == tlen || to_file[i] == '/')) ||
        (i == tlen && from_dir[i] == '/')) {
        common = i;
    }

    size_t fpos = common;
    while (fpos < flen && from_dir[fpos] == '/') {
        fpos++;
    }
    size_t tpos = common;
    while (tpos < tlen && to_file[tpos] == '/') {
        tpos++;
    }

    size_t up_count = 0U;
    while (fpos < flen) {
        while (fpos < flen && from_dir[fpos] == '/') fpos++;
        if (fpos >= flen) break;
        up_count++;
        while (fpos < flen && from_dir[fpos] != '/') fpos++;
    }

    size_t tail_len = tlen - tpos;
    size_t need = up_count * 3U + tail_len;
    if (need == 0U || need + 1U > out_sz) {
        return (need == 0U) ? -U_EINVAL : -U_ENAMETOOLONG;
    }
    size_t pos = 0U;
    for (size_t u = 0U; u < up_count; u++) {
        out_rel[pos++] = '.';
        out_rel[pos++] = '.';
        out_rel[pos++] = '/';
    }
    if (tail_len > 0U) {
        u_memcpy(out_rel + pos, to_file + tpos, tail_len);
        pos += tail_len;
    }
    out_rel[pos] = '\0';
    return 0;
}

/* Classify which container mount domain (mount index, rootfs=-1, upper=-2, host=-3) owns host_path. */
static int vfs_host_domain_root(const char *host_path, size_t *out_root_len) {
    if (out_root_len) {
        *out_root_len = 1U;
    }
    if (!host_path || host_path[0] != '/') {
        return -3;
    }
    size_t hlen = vfs_trim_len(host_path);
    const vfs_cache_meta_t *meta = vfs_cache_meta();
    int meta_ok = meta->ready ? 1 : 0;

    int    best_dom = -3;
    size_t best_len = 0U;

    uint32_t mc = g_state.cfg.mount_count;
    if (mc > ULEXEC_MAX_MOUNTS) {
        mc = ULEXEC_MAX_MOUNTS;
    }
    for (uint32_t i = 0U; i < mc; i++) {
        const ulexec_mount_t *m = &g_state.cfg.mounts[i];
        if (m->src[0] != '/' || m->dst[0] != '/') {
            continue;
        }
        size_t slen = meta_ok ? (size_t)meta->mount_src_len[i] : vfs_trim_len(m->src);
        if (slen > 0U && slen >= best_len && vfs_prefix_match(host_path, hlen, m->src, slen)) {
            best_dom = (int)i;
            best_len = slen;
        }
        if (g_mount_real_src[i][0] == '/') {
            size_t rslen = meta_ok ? (size_t)meta->mount_real_src_len[i]
                                   : vfs_trim_len(g_mount_real_src[i]);
            if (rslen > 0U && rslen >= best_len &&
                vfs_prefix_match(host_path, hlen, g_mount_real_src[i], rslen)) {
                best_dom = (int)i;
                best_len = rslen;
            }
        }
    }

    size_t rlen = meta_ok ? (size_t)meta->rootfs_trim_len : vfs_trim_len(g_state.cfg.rootfs);
    if (rlen > best_len && vfs_prefix_match(host_path, hlen, g_state.cfg.rootfs, rlen)) {
        best_dom = -1;
        best_len = rlen;
    }
    if (g_rootfs_real[0] == '/') {
        size_t rrlen = meta_ok ? (size_t)meta->rootfs_real_len : vfs_trim_len(g_rootfs_real);
        if (rrlen > best_len && vfs_prefix_match(host_path, hlen, g_rootfs_real, rrlen)) {
            best_dom = -1;
            best_len = rrlen;
        }
    }
    if (vfs_overlay_active()) {
        size_t ulen = meta_ok ? (size_t)meta->upper_trim_len : vfs_trim_len(g_state.cfg.upper_dir);
        if (ulen > best_len && vfs_prefix_match(host_path, hlen, g_state.cfg.upper_dir, ulen)) {
            best_dom = -2;
            best_len = ulen;
        }
        if (g_upper_dir_real[0] == '/') {
            size_t rulen = meta_ok ? (size_t)meta->upper_real_len : vfs_trim_len(g_upper_dir_real);
            if (rulen > best_len && vfs_prefix_match(host_path, hlen, g_upper_dir_real, rulen)) {
                best_dom = -2;
                best_len = rulen;
            }
        }
    }

    if (out_root_len) {
        *out_root_len = (best_len > 0U) ? best_len : 1U;
    }
    return best_dom;
}

static int vfs_same_mount_domain(const char *host_a, const char *host_b, size_t *out_min_root_len) {
    size_t ra = 1U, rb = 1U;
    int da = vfs_host_domain_root(host_a, &ra);
    int db = vfs_host_domain_root(host_b, &rb);
    if (da != db || ra != rb) {
        return 0;
    }
    if (ra > 1U && u_memcmp(host_a, host_b, ra) != 0) {
        return 0;
    }
    if (out_min_root_len) {
        *out_min_root_len = ra;
    }
    return 1;
}

static int vfs_is_clean_vprefix(const char *s, size_t len) {
    if (!s || len < 2U || s[0] != '/' || s[len - 1U] == '/') {
        return 0;
    }
    size_t i = 0U;
    while (i < len) {
        if (s[i] != '/') {
            return 0;
        }
        i++;
        if (i >= len || s[i] == '/') {
            return 0;
        }
        size_t cs = i;
        while (i < len && s[i] != '/') {
            i++;
        }
        size_t cl = i - cs;
        if ((cl == 1U && s[cs] == '.') ||
            (cl == 2U && s[cs] == '.' && s[cs + 1U] == '.')) {
            return 0;
        }
    }
    return 1;
}

/* Validate & resolve a guest-absolute .uphl_store symlink target:
 *   "/.uphl_store/.uphl_<16hex>" or "<mount_dst>/.uphl_store/.uphl_<16hex>"
 * into its backing host path when out_host != NULL. */
static __attribute__((noinline)) int vfs_resolve_uphl_store_target_host(
    const char *target,
    char       *out_host,
    size_t      out_sz
) {
    if (!target || target[0] != '/' || (out_host && out_sz == 0U)) {
        return 0;
    }
    size_t tlen = u_strlen(target);
    /* Minimum valid string: "/.uphl_store/.uphl_<16hex>" = 13 + 22 = 35 bytes. */
    if (tlen < 35U || target[tlen - 1U] == '/') {
        return 0;
    }
    size_t      prefix_len = tlen - 35U;
    const char *store_part = target + prefix_len;
    if (u_memcmp(store_part, "/.uphl_store/", 13U) != 0 ||
        !vfs_is_uphl_data_comp(store_part + 13U, 22U)) {
        return 0;
    }

    const vfs_cache_meta_t *meta = vfs_cache_meta();
    int meta_ok = meta->ready ? 1 : 0;

    if (prefix_len == 0U) {
        if (vfs_overlay_active()) {
            size_t ulen = meta_ok ? (size_t)meta->upper_trim_len
                                  : vfs_trim_len(g_state.cfg.upper_dir);
            if (ulen == 0U || g_state.cfg.upper_dir[0] != '/') {
                return 0;
            }
            if (out_host) {
                if (vfs_join_prefix_tail(g_state.cfg.upper_dir, ulen, store_part, 35U,
                                         out_host, out_sz, NULL) < 0) {
                    return 0;
                }
                struct u_stat st;
                if (vfs_rel_newfstatat(out_host, &st, U_AT_SYMLINK_NOFOLLOW) != 0) {
                    size_t rlen = meta_ok ? (size_t)meta->rootfs_trim_len
                                          : vfs_trim_len(g_state.cfg.rootfs);
                    if (rlen > 0U && g_state.cfg.rootfs[0] == '/') {
                        ulexec_scratch_t *lsc = ulexec_acquire_scratch();
                        if (lsc) {
                            if (vfs_join_prefix_tail(g_state.cfg.rootfs, rlen, store_part, 35U,
                                                     lsc->path_a, sizeof(lsc->path_a), NULL) == 0 &&
                                vfs_rel_newfstatat(lsc->path_a, &st, U_AT_SYMLINK_NOFOLLOW) == 0) {
                                size_t lhlen = u_strlen(lsc->path_a);
                                if (lhlen + 1U <= out_sz) {
                                    u_memcpy(out_host, lsc->path_a, lhlen + 1U);
                                } else {
                                    ulexec_release_scratch(lsc);
                                    return 0;
                                }
                            }
                            ulexec_release_scratch(lsc);
                        }
                    }
                }
            }
            return 1;
        }
        size_t rlen = meta_ok ? (size_t)meta->rootfs_trim_len
                              : vfs_trim_len(g_state.cfg.rootfs);
        if (rlen == 0U || g_state.cfg.rootfs[0] != '/') {
            return 0;
        }
        if (out_host &&
            vfs_join_prefix_tail(g_state.cfg.rootfs, rlen, store_part, 35U,
                                 out_host, out_sz, NULL) < 0) {
            return 0;
        }
        return 1;
    }

    if (!vfs_is_clean_vprefix(target, prefix_len)) {
        return 0;
    }
    size_t best_dst_len = 0U;
    int idx = vfs_find_mount(target, prefix_len, &best_dst_len);
    if (idx < 0 || best_dst_len != prefix_len) {
        return 0;
    }
    const ulexec_mount_t *m = &g_state.cfg.mounts[idx];
    int is_ro = meta_ok ? (int)meta->mount_ro[idx]
                        : ((m->flags & ULEXEC_MOUNT_RO) ? 1 : 0);
    int is_pt = meta_ok ? (int)meta->mount_passthrough[idx]
                        : vfs_is_passthrough_dst(m->dst, best_dst_len);
    if (is_ro || is_pt || m->src[0] != '/') {
        return 0;
    }

    int has_real = (g_mount_real_src[idx][0] == '/') ? 1 : 0;
    const char *eff_src = has_real ? g_mount_real_src[idx] : m->src;
    size_t slen = meta_ok
                  ? (has_real ? (size_t)meta->mount_real_src_len[idx]
                              : (size_t)meta->mount_src_len[idx])
                  : vfs_trim_len(eff_src);
    if (slen == 0U) {
        slen = vfs_trim_len(eff_src);
    }
    if (slen == 0U) {
        return 0;
    }
    if (out_host &&
        vfs_join_prefix_tail(eff_src, slen, store_part, 35U, out_host, out_sz, NULL) < 0) {
        return 0;
    }
    return 1;
}

static int vfs_is_uphl_target_str(const char *target) {
    if (!target || target[0] == '\0') {
        return 0;
    }
    if (target[0] == '/') {
        return vfs_resolve_uphl_store_target_host(target, NULL, 0U);
    }
    return vfs_is_uphl_data_name(vfs_path_basename(target));
}

/* Select & lazily create per-mount stable backing store <domain_host_root>/.uphl_store.
 * Returns 1 on success (writing host dir to out_store_host and guest prefix "" or "<dst>"
 * to out_vprefix), or 0 to fall back cleanly to legacy vfs_uphl_choose_bdir. */
static __attribute__((noinline)) int vfs_uphl_choose_store(
    const char *old_host,
    uint64_t    old_dev,
    char       *out_store_host,
    size_t      out_store_sz,
    char       *out_vprefix,
    size_t      out_vprefix_sz
) {
    if (!old_host || old_host[0] != '/' ||
        !out_store_host || out_store_sz < 16U ||
        !out_vprefix || out_vprefix_sz < 2U) {
        return 0;
    }

    size_t root_len = 1U;
    int dom = vfs_host_domain_root(old_host, &root_len);
    if (dom == -3) {
        return 0;
    }

    const vfs_cache_meta_t *meta = vfs_cache_meta();
    int meta_ok = meta->ready ? 1 : 0;

    if (dom == -2) {
        if (!vfs_overlay_active()) {
            return 0;
        }
        out_vprefix[0] = '\0';
    } else if (dom == -1) {
        if (vfs_overlay_active()) {
            return 0;
        }
        out_vprefix[0] = '\0';
    } else {
        uint32_t mc = g_state.cfg.mount_count;
        if (mc > ULEXEC_MAX_MOUNTS) {
            mc = ULEXEC_MAX_MOUNTS;
        }
        if (dom < 0 || (uint32_t)dom >= mc) {
            return 0;
        }
        const ulexec_mount_t *m = &g_state.cfg.mounts[dom];
        int is_ro = meta_ok ? (int)meta->mount_ro[dom]
                            : ((m->flags & ULEXEC_MOUNT_RO) ? 1 : 0);
        size_t dlen = meta_ok ? (size_t)meta->mount_dst_len[dom] : vfs_trim_len(m->dst);
        int is_pt = meta_ok ? (int)meta->mount_passthrough[dom]
                            : vfs_is_passthrough_dst(m->dst, dlen);
        if (is_ro || is_pt || dlen <= 1U || dlen + 1U > out_vprefix_sz ||
            !vfs_is_clean_vprefix(m->dst, dlen)) {
            return 0;
        }
        if (vfs_find_mount(m->dst, dlen, NULL) != dom) {
            return 0;
        }
        /* Reject non-directory (single-file) bind mounts. */
        if (root_len + 1U > out_store_sz) {
            return 0;
        }
        u_memcpy(out_store_host, old_host, root_len);
        out_store_host[root_len] = '\0';
        struct u_stat dst_st;
        if (vfs_rel_newfstatat(out_store_host, &dst_st, 0) != 0 ||
            (dst_st.st_mode & VFS_S_IFMT) != VFS_S_IFDIR) {
            return 0;
        }
        u_memcpy(out_vprefix, m->dst, dlen);
        out_vprefix[dlen] = '\0';
    }

    size_t sep = (root_len == 1U && old_host[0] == '/') ? 0U : 1U;
    if (root_len + sep + 11U + 1U > out_store_sz) {
        return 0;
    }
    u_memcpy(out_store_host, old_host, root_len);
    size_t pos = root_len;
    if (sep) {
        out_store_host[pos++] = '/';
    }
    u_memcpy(out_store_host + pos, ".uphl_store", 12U);

    if (vfs_is_ro_host_path(out_store_host) || vfs_is_overlay_lower_host_path(out_store_host)) {
        return 0;
    }

    int fake_root_0 = vfs_is_fakeroot_zero();
    long mr = vfs_rel_mkdirat(out_store_host, 0700L);
    if (mr == -U_EACCES && fake_root_0) {
        mr = vfs_fakeroot_retry_mkdirat(out_store_host, 0700L);
    }
    if (mr == 0) {
        /* Force 0700 so a restrictive guest umask can never lock the store directory. */
        long cr = vfs_rel_fchmodat(out_store_host, 0700L);
        if (cr == -U_EACCES && fake_root_0) {
            ulexec_scratch_t *psc = ulexec_acquire_scratch();
            if (psc) {
                uint32_t pm = 0U;
                if (vfs_fakeroot_parent_unlock(out_store_host, psc->path_a,
                                               sizeof(psc->path_a), &pm)) {
                    (void)vfs_rel_fchmodat(out_store_host, 0700L);
                    vfs_fakeroot_parent_restore(psc->path_a, pm);
                }
                ulexec_release_scratch(psc);
            }
        }
    } else if (mr != -U_EEXIST) {
        return 0;
    }

    struct u_stat st;
    if (vfs_rel_newfstatat(out_store_host, &st, U_AT_SYMLINK_NOFOLLOW) != 0) {
        return 0;
    }
    if ((st.st_mode & VFS_S_IFMT) != VFS_S_IFDIR || st.st_dev != old_dev) {
        return 0;
    }
    int writable = (vfs_rel_faccessat(out_store_host, 3L /* W_OK|X_OK */) == 0) ? 1 : 0;
    if (!writable && fake_root_0) {
        long host_euid = raw_syscall(U_NR_geteuid, 0, 0, 0, 0, 0, 0);
        if (host_euid >= 0 && st.st_uid == (uint32_t)host_euid) {
            writable = 1;
        }
    }
    return writable;
}

/* Format guest-absolute store symlink target "<vprefix>/.uphl_store/.uphl_<16hex>"
 * when backing_host lives directly inside a mount domain's .uphl_store. */
static int vfs_uphl_backing_to_store_target(
    const char *backing_host,
    char       *out_target,
    size_t      out_sz
) {
    if (!backing_host || backing_host[0] != '/' || !out_target || out_sz < 36U) {
        return 0;
    }
    size_t blen = vfs_trim_len(backing_host);
    if (blen < 35U) {
        return 0;
    }
    const char *store_part = backing_host + (blen - 35U);
    if (u_memcmp(store_part, "/.uphl_store/", 13U) != 0 ||
        !vfs_is_uphl_data_comp(store_part + 13U, 22U)) {
        return 0;
    }

    size_t dir_root_len = blen - 35U;
    size_t root_len     = 1U;
    int dom = vfs_host_domain_root(backing_host, &root_len);
    if (dom == -3) {
        return 0;
    }
    if (dir_root_len != root_len && !(root_len == 1U && dir_root_len == 0U)) {
        return 0;
    }

    if (dom == -2 || dom == -1) {
        if (35U + 1U > out_sz) {
            return 0;
        }
        u_memcpy(out_target, store_part, 35U);
        out_target[35U] = '\0';
        return 1;
    }

    uint32_t mc = g_state.cfg.mount_count;
    if (mc > ULEXEC_MAX_MOUNTS) {
        mc = ULEXEC_MAX_MOUNTS;
    }
    if (dom < 0 || (uint32_t)dom >= mc) {
        return 0;
    }
    const vfs_cache_meta_t *meta = vfs_cache_meta();
    int meta_ok = meta->ready ? 1 : 0;
    const ulexec_mount_t *m = &g_state.cfg.mounts[dom];
    int is_ro = meta_ok ? (int)meta->mount_ro[dom]
                        : ((m->flags & ULEXEC_MOUNT_RO) ? 1 : 0);
    size_t dlen = meta_ok ? (size_t)meta->mount_dst_len[dom] : vfs_trim_len(m->dst);
    int is_pt = meta_ok ? (int)meta->mount_passthrough[dom]
                        : vfs_is_passthrough_dst(m->dst, dlen);
    if (is_ro || is_pt || dlen <= 1U || !vfs_is_clean_vprefix(m->dst, dlen)) {
        return 0;
    }
    if (vfs_find_mount(m->dst, dlen, NULL) != dom) {
        return 0;
    }
    if (dlen + 35U + 1U > out_sz) {
        return 0;
    }
    u_memcpy(out_target, m->dst, dlen);
    u_memcpy(out_target + dlen, store_part, 35U);
    out_target[dlen + 35U] = '\0';
    return 1;
}

__attribute__((noinline)) int vfs_is_uphl_symlink_host(
    const char *host_path,
    char       *out_backing,
    size_t      out_sz
) {
    if (out_backing && out_sz > 0U) {
        out_backing[0] = '\0';
    }
    if (!host_path || host_path[0] != '/') {
        return 0;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return 0;
    }
    int is_uphl = 0;
    long n = vfs_rel_readlinkat(host_path, sc->path_a, sizeof(sc->path_a) - 1U);
    if (n > 0 && n < (long)(sizeof(sc->path_a) - 1U)) {
        sc->path_a[n] = '\0';
        if (sc->path_a[0] == '/') {
            if (vfs_resolve_uphl_store_target_host(
                    sc->path_a,
                    (out_backing && out_sz > 0U) ? sc->path_c : NULL,
                    (out_backing && out_sz > 0U) ? sizeof(sc->path_c) : 0U)) {
                is_uphl = 1;
                if (out_backing && out_sz > 0U) {
                    size_t blen = u_strlen(sc->path_c);
                    if (blen + 1U <= out_sz) {
                        u_memcpy(out_backing, sc->path_c, blen + 1U);
                    } else {
                        is_uphl = 0;
                    }
                }
            }
        } else if (vfs_is_uphl_data_name(vfs_path_basename(sc->path_a))) {
            if (vfs_host_dirname(host_path, sc->path_b, sizeof(sc->path_b)) == 0 &&
                vfs_normalize_host_join(sc->path_b, sc->path_a,
                                        sc->path_c, sizeof(sc->path_c)) == 0) {
                is_uphl = 1;
                if (out_backing && out_sz > 0U) {
                    size_t blen = u_strlen(sc->path_c);
                    if (blen + 1U <= out_sz) {
                        u_memcpy(out_backing, sc->path_c, blen + 1U);
                    } else {
                        is_uphl = 0;
                    }
                }
            }
        }
    }
    ulexec_release_scratch(sc);
    return is_uphl;
}

void vfs_uphl_note_open_vpath(const char *host_path, int fd, const char *guest_vpath) {
    if (!host_path || fd < 0) {
        return;
    }
    if (!vfs_is_uphl_data_name(vfs_path_basename(host_path))) {
        return;
    }
    struct u_stat st;
    u_memset(&st, 0, sizeof(st));
    if (raw_syscall(U_NR_fstat, (long)fd, (long)(uintptr_t)&st, 0, 0, 0, 0) < 0 ||
        st.st_ino == 0ULL) {
        return;
    }
    size_t hlen = u_strlen(host_path);
    if (hlen + 3U > VFS_UPHL_PATH_CAP) {
        return;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return;
    }
    u_memcpy(sc->path_a, host_path, hlen);
    sc->path_a[hlen]      = '.';
    sc->path_a[hlen + 1U] = 'n';
    sc->path_a[hlen + 2U] = '\0';
    const char *uphl_vp = NULL;
    if (vfs_host_to_virtual(host_path, sc->path_b, sizeof(sc->path_b)) == 0 &&
        sc->path_b[0] == '/') {
        uphl_vp = sc->path_b;
    }
    vfs_uphl_cache_put(st.st_dev, st.st_ino, sc->path_a, uphl_vp, guest_vpath);
    ulexec_release_scratch(sc);
}

void vfs_uphl_note_open(const char *host_path, int fd) {
    vfs_uphl_note_open_vpath(host_path, fd, NULL);
}

void vfs_uphl_adjust_stat(const char *host_path_or_null, void *stat_buf) {
    if (!stat_buf) {
        return;
    }
    if (host_path_or_null != NULL) {
        if (!vfs_is_uphl_data_name(vfs_path_basename(host_path_or_null))) {
            vfs_l2s_adjust_stat(stat_buf);
            return;
        }
        size_t hlen = u_strlen(host_path_or_null);
        ulexec_scratch_t *sc = ulexec_acquire_scratch();
        if (!sc) {
            return;
        }
        if (hlen + 3U <= sizeof(sc->path_a)) {
            u_memcpy(sc->path_a, host_path_or_null, hlen);
            sc->path_a[hlen]      = '.';
            sc->path_a[hlen + 1U] = 'n';
            sc->path_a[hlen + 2U] = '\0';
            uint32_t cnt = vfs_uphl_read_cnt_path(sc->path_a);
            if (cnt >= 1U) {
                struct u_stat st;
                u_memcpy(&st, stat_buf, sizeof(st));
                st.st_nlink = cnt;
                u_memcpy(stat_buf, &st, sizeof(st));
            }
        }
        ulexec_release_scratch(sc);
        return;
    }

    if (g_uphl_active) {
        struct u_stat st;
        u_memcpy(&st, stat_buf, sizeof(st));
        ulexec_scratch_t *sc = ulexec_acquire_scratch();
        if (sc) {
            int hit = vfs_uphl_cache_lookup(st.st_dev, st.st_ino,
                                            sc->path_a, sizeof(sc->path_a));
            if (hit) {
                uint32_t cnt = vfs_uphl_read_cnt_path(sc->path_a);
                ulexec_release_scratch(sc);
                if (cnt >= 1U) {
                    st.st_nlink = cnt;
                    u_memcpy(stat_buf, &st, sizeof(st));
                }
                return;
            }
            ulexec_release_scratch(sc);
        }
    }
    vfs_l2s_adjust_stat(stat_buf);
}

void vfs_uphl_adjust_statx(const char *host_path_or_null, void *stx_buf) {
    if (!stx_buf) {
        return;
    }
    uint8_t *sxb = (uint8_t *)stx_buf;
    if (host_path_or_null != NULL) {
        if (!vfs_is_uphl_data_name(vfs_path_basename(host_path_or_null))) {
            vfs_l2s_adjust_statx(stx_buf);
            return;
        }
        size_t hlen = u_strlen(host_path_or_null);
        ulexec_scratch_t *sc = ulexec_acquire_scratch();
        if (!sc) {
            return;
        }
        if (hlen + 3U <= sizeof(sc->path_a)) {
            u_memcpy(sc->path_a, host_path_or_null, hlen);
            sc->path_a[hlen]      = '.';
            sc->path_a[hlen + 1U] = 'n';
            sc->path_a[hlen + 2U] = '\0';
            uint32_t cnt = vfs_uphl_read_cnt_path(sc->path_a);
            if (cnt >= 1U) {
                u_memcpy(sxb + 16U, &cnt, sizeof(cnt));
            }
        }
        ulexec_release_scratch(sc);
        return;
    }

    if (g_uphl_active) {
        uint32_t maj = 0U, min = 0U;
        uint64_t ino = 0ULL;
        u_memcpy(&ino, sxb + 32U,  sizeof(ino));
        u_memcpy(&maj, sxb + 136U, sizeof(maj));
        u_memcpy(&min, sxb + 140U, sizeof(min));
        uint64_t dev = vfs_makedev(maj, min);
        ulexec_scratch_t *sc = ulexec_acquire_scratch();
        if (sc) {
            int hit = vfs_uphl_cache_lookup(dev, ino, sc->path_a, sizeof(sc->path_a));
            if (hit) {
                uint32_t cnt = vfs_uphl_read_cnt_path(sc->path_a);
                ulexec_release_scratch(sc);
                if (cnt >= 1U) {
                    u_memcpy(sxb + 16U, &cnt, sizeof(cnt));
                }
                return;
            }
            ulexec_release_scratch(sc);
        }
    }
    vfs_l2s_adjust_statx(stx_buf);
}

int vfs_uphl_pre_unlink(const char *host_path, char *out_backing, size_t out_sz) {
    return vfs_is_uphl_symlink_host(host_path, out_backing, out_sz);
}

void vfs_uphl_commit_unlink(const char *backing_path) {
    if (!backing_path || backing_path[0] != '/') {
        return;
    }
    if (vfs_is_ro_host_path(backing_path) || vfs_is_overlay_lower_host_path(backing_path)) {
        return;
    }
    size_t blen = u_strlen(backing_path);
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return;
    }
    if (blen + 3U > sizeof(sc->path_a)) {
        ulexec_release_scratch(sc);
        return;
    }
    u_memcpy(sc->path_a, backing_path, blen);
    sc->path_a[blen]      = '.';
    sc->path_a[blen + 1U] = 'n';
    sc->path_a[blen + 2U] = '\0';

    long sfd = vfs_rel_openat(sc->path_a, U_O_RDWR | VFS_O_NOFOLLOW | U_O_CLOEXEC, 0);
    if (sfd == -U_EACCES && vfs_is_fakeroot_zero()) {
        sfd = vfs_fakeroot_openat_retry(sc->path_a, U_O_RDWR | VFS_O_NOFOLLOW | U_O_CLOEXEC, 0);
    }
    if (sfd < 0) {
        ulexec_release_scratch(sc);
        return;
    }

    (void)vfs_flock_retry((int)sfd, U_LOCK_EX);
    uint32_t cnt = 0U;
    if (vfs_uphl_read_cnt_fd((int)sfd, &cnt) == 0) {
        cnt = (cnt > 0U) ? (cnt - 1U) : 0U;
        (void)vfs_uphl_write_cnt_fd((int)sfd, cnt);
        if (cnt == 0U) {
            long ur = vfs_rel_unlinkat(backing_path, 0);
            if (ur == -U_EACCES && vfs_is_fakeroot_zero()) {
                (void)vfs_fakeroot_retry_unlinkat(backing_path, 0);
            }
            ur = vfs_rel_unlinkat(sc->path_a, 0);
            if (ur == -U_EACCES && vfs_is_fakeroot_zero()) {
                (void)vfs_fakeroot_retry_unlinkat(sc->path_a, 0);
            }
            vfs_uphl_cache_remove_by_sidecar(sc->path_a);
        }
    }
    (void)vfs_flock_retry((int)sfd, U_LOCK_UN);
    (void)raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
    ulexec_release_scratch(sc);
}

int vfs_uphl_same_backing(const char *host_a, const char *host_b) {
    if (!host_a || !host_b) {
        return 0;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return 0;
    }
    int same = 0;
    if (vfs_is_uphl_symlink_host(host_a, sc->path_a, sizeof(sc->path_a)) &&
        vfs_is_uphl_symlink_host(host_b, sc->path_b, sizeof(sc->path_b))) {
        if (u_strcmp(sc->path_a, sc->path_b) == 0) {
            same = 1;
        } else {
            struct u_stat st;
            if (vfs_rel_newfstatat(sc->path_a, &st, U_AT_SYMLINK_NOFOLLOW) == 0) {
                uint64_t dev_a = st.st_dev;
                uint64_t ino_a = st.st_ino;
                if (vfs_rel_newfstatat(sc->path_b, &st, U_AT_SYMLINK_NOFOLLOW) == 0 &&
                    st.st_dev == dev_a && st.st_ino == ino_a) {
                    same = 1;
                }
            }
        }
    }
    ulexec_release_scratch(sc);
    return same;
}

__attribute__((noinline)) int vfs_uphl_try_crossdir_rename(
    const char  *old_host,
    const char  *new_host,
    unsigned int flags,
    long        *out_ret
) {
    if (!old_host || !new_host || !out_ret || (flags & U_RENAME_EXCHANGE) != 0U) {
        return 0;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return 0;
    }

    int handled = 0;
    long ret    = 0;

    /* sc->path_a = backing_path, sc->path_b = old_dir (later temp symlink), sc->path_c = new_dir */
    long rl = vfs_rel_readlinkat(old_host, sc->misc, sizeof(sc->misc) - 1U);
    if (rl <= 0 || rl >= (long)(sizeof(sc->misc) - 1U)) {
        goto done;
    }
    sc->misc[rl] = '\0';
    /* W6-3: Store-based guest-absolute .uphl_ targets ("<vprefix>/.uphl_store/.uphl_<16hex>")
     * stay valid across any directory move — let atomic kernel renameat/renameat2 handle it! */
    if (sc->misc[0] == '/' || !vfs_is_uphl_data_name(vfs_path_basename(sc->misc))) {
        goto done;
    }
    if (vfs_host_dirname(old_host, sc->path_b, sizeof(sc->path_b)) < 0 ||
        vfs_host_dirname(new_host, sc->path_c, sizeof(sc->path_c)) < 0) {
        goto done;
    }
    if (u_strcmp(sc->path_b, sc->path_c) == 0) {
        goto done; /* Same directory: normal renameat keeps relative symlink target valid. */
    }
    if (vfs_normalize_host_join(sc->path_b, sc->misc, sc->path_a, sizeof(sc->path_a)) < 0) {
        goto done;
    }

    handled = 1;
    int fake_root_0 = vfs_is_fakeroot_zero();

    /* Validate destination existence / NOREPLACE / EISDIR. */
    struct u_stat st;
    if (vfs_rel_newfstatat(new_host, &st, U_AT_SYMLINK_NOFOLLOW) == 0) {
        if ((flags & U_RENAME_NOREPLACE) != 0U) {
            ret = -U_EEXIST;
            goto done;
        }
        if ((st.st_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
            ret = -U_EISDIR;
            goto done;
        }
    }

    /* Verify old_dir and new_dir share the same filesystem & mount domain. */
    long sr = vfs_rel_newfstatat(sc->path_b, &st, U_AT_SYMLINK_NOFOLLOW);
    if (sr < 0) {
        ret = sr;
        goto done;
    }
    uint64_t old_dir_dev = st.st_dev;
    sr = vfs_rel_newfstatat(sc->path_c, &st, U_AT_SYMLINK_NOFOLLOW);
    if (sr < 0) {
        ret = sr;
        goto done;
    }
    if ((st.st_mode & VFS_S_IFMT) != VFS_S_IFDIR) {
        ret = -U_ENOTDIR;
        goto done;
    }
    if (st.st_dev != old_dir_dev || !vfs_same_mount_domain(sc->path_a, sc->path_c, NULL)) {
        ret = -U_EXDEV;
        goto done;
    }
    if (!fake_root_0 && vfs_rel_faccessat(sc->path_b, 2L /* W_OK */) < 0) {
        ret = -U_EACCES;
        goto done;
    }

    /* Compute relative symlink target from new_dir (sc->path_c) to backing_path (sc->path_a). */
    ret = vfs_compute_rel_path(sc->path_c, sc->path_a, sc->misc, sizeof(sc->misc));
    if (ret < 0) {
        goto done;
    }

    /* Create temp symlink <new_dir>/.uphl_mv_<pid>_<seq> -> rel_target in sc->path_b. */
    size_t ndlen = vfs_trim_len(sc->path_c);
    size_t sep   = (ndlen == 1U && sc->path_c[0] == '/') ? 0U : 1U;
    long   pid   = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    uint32_t seq = u_atomic_inc_u32(&g_uphl_mv_seq);

    long slr = -U_EEXIST;
    for (uint32_t attempt = 0U; attempt < 8U; attempt++) {
        char pbuf[16];
        char sbuf[16];
        u_fmt_int((int)pid, pbuf, sizeof(pbuf));
        u_fmt_uint(seq + attempt, sbuf, sizeof(sbuf));
        size_t pl = u_strlen(pbuf);
        size_t sl = u_strlen(sbuf);
        if (ndlen + sep + 9U + pl + 1U + sl + 1U > sizeof(sc->path_b)) {
            slr = -U_ENAMETOOLONG;
            break;
        }
        size_t pos = 0U;
        u_memcpy(sc->path_b, sc->path_c, ndlen);
        pos = ndlen;
        if (sep) sc->path_b[pos++] = '/';
        u_memcpy(sc->path_b + pos, ".uphl_mv_", 9U);
        pos += 9U;
        u_memcpy(sc->path_b + pos, pbuf, pl);
        pos += pl;
        sc->path_b[pos++] = '_';
        u_memcpy(sc->path_b + pos, sbuf, sl + 1U);

        slr = raw_syscall(U_NR_symlinkat, (long)(uintptr_t)sc->misc, U_AT_FDCWD,
                          (long)(uintptr_t)sc->path_b, 0, 0, 0);
        if (slr == -U_EACCES && fake_root_0) {
            slr = vfs_fakeroot_retry_symlinkat(sc->misc, sc->path_b);
        }
        if (slr != -U_EEXIST) {
            break;
        }
    }
    if (slr < 0) {
        ret = slr;
        goto done;
    }

    unsigned int rflags = flags & U_RENAME_NOREPLACE;
    long rr = vfs_raw_rename_flags(sc->path_b, new_host, rflags);
    if (rr == -U_EACCES && fake_root_0) {
        rr = vfs_fakeroot_retry_renameat(sc->path_b, new_host, rflags);
    }
    if (rflags != 0U && (rr == -U_ENOSYS || rr == -U_EINVAL)) {
        if (vfs_rel_newfstatat(new_host, &st, U_AT_SYMLINK_NOFOLLOW) == 0) {
            rr = -U_EEXIST;
        } else {
            rr = vfs_raw_rename_flags(sc->path_b, new_host, 0U);
            if (rr == -U_EACCES && fake_root_0) {
                rr = vfs_fakeroot_retry_renameat(sc->path_b, new_host, 0U);
            }
        }
    }
    if (rr < 0) {
        long cu = vfs_rel_unlinkat(sc->path_b, 0);
        if (cu == -U_EACCES && fake_root_0) {
            (void)vfs_fakeroot_retry_unlinkat(sc->path_b, 0);
        }
        ret = rr;
        goto done;
    }

    long ur = vfs_rel_unlinkat(old_host, 0);
    if (ur == -U_EACCES && fake_root_0) {
        ur = vfs_fakeroot_retry_unlinkat(old_host, 0);
    }
    (void)ur;
    vfs_cache_invalidate_paths(0, 0);
    ret = 0;

done:
    if (handled) {
        *out_ret = ret;
    }
    ulexec_release_scratch(sc);
    return handled;
}

static __attribute__((noinline)) void vfs_uphl_choose_bdir(
    const char *old_dir,
    const char *new_dir,
    size_t      min_root_len,
    char       *out_bdir,
    size_t      out_sz
) {
    if (u_strcmp(old_dir, new_dir) == 0) {
        u_strcpy_safe(out_bdir, out_sz, old_dir);
        return;
    }
    size_t olen   = vfs_trim_len(old_dir);
    size_t nlen   = vfs_trim_len(new_dir);
    size_t common = 0U;
    size_t i      = 0U;
    while (i < olen && i < nlen && old_dir[i] == new_dir[i]) {
        if (old_dir[i] == '/') {
            common = i;
        }
        i++;
    }
    if ((i == olen && (i == nlen || new_dir[i] == '/')) ||
        (i == nlen && old_dir[i] == '/')) {
        common = i;
    }
    size_t lca_len = (common == 0U) ? 1U : common;

    if (lca_len >= min_root_len && lca_len + 1U <= out_sz) {
        u_memcpy(out_bdir, old_dir, lca_len);
        out_bdir[lca_len] = '\0';

        if (!vfs_is_ro_host_path(out_bdir) && !vfs_is_overlay_lower_host_path(out_bdir)) {
            struct u_stat st;
            if (vfs_rel_newfstatat(old_dir, &st, U_AT_SYMLINK_NOFOLLOW) == 0) {
                uint64_t old_dev = st.st_dev;
                if (vfs_rel_newfstatat(out_bdir, &st, U_AT_SYMLINK_NOFOLLOW) == 0 &&
                    (st.st_mode & VFS_S_IFMT) == VFS_S_IFDIR &&
                    st.st_dev == old_dev) {
                    int writable = (vfs_rel_faccessat(out_bdir, 2L /* W_OK */) == 0) ? 1 : 0;
                    if (!writable && vfs_is_fakeroot_zero()) {
                        long host_euid = raw_syscall(U_NR_geteuid, 0, 0, 0, 0, 0, 0);
                        if (host_euid >= 0 && st.st_uid == (uint32_t)host_euid) {
                            writable = 1;
                        }
                    }
                    if (writable) {
                        return;
                    }
                }
            }
        }
    }

    u_strcpy_safe(out_bdir, out_sz, old_dir);
}

/* Add a new hardlink symlink new_host to an existing .uphl_<16hex> backing file. */
static __attribute__((noinline)) long vfs_uphl_link_existing(
    const char    *backing_host,
    const char    *new_host,
    struct u_stat *out_st
) {
    struct u_stat st;
    if (vfs_rel_newfstatat(new_host, &st, U_AT_SYMLINK_NOFOLLOW) == 0) {
        return -U_EEXIST;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    long ret = 0;
    int  fake_root_0 = vfs_is_fakeroot_zero();

    /* sc->path_a = sidecar, sc->path_b = new_dir, sc->path_c = link_target */
    ret = vfs_host_dirname(new_host, sc->path_b, sizeof(sc->path_b));
    if (ret < 0) {
        goto out;
    }
    if (!vfs_same_mount_domain(backing_host, sc->path_b, NULL)) {
        ret = -U_EXDEV;
        goto out;
    }
    if (!vfs_uphl_backing_to_store_target(backing_host, sc->path_c, sizeof(sc->path_c))) {
        ret = vfs_compute_rel_path(sc->path_b, backing_host, sc->path_c, sizeof(sc->path_c));
        if (ret < 0) {
            goto out;
        }
    }

    size_t blen = u_strlen(backing_host);
    if (blen + 3U > sizeof(sc->path_a)) {
        ret = -U_ENAMETOOLONG;
        goto out;
    }
    u_memcpy(sc->path_a, backing_host, blen);
    sc->path_a[blen]      = '.';
    sc->path_a[blen + 1U] = 'n';
    sc->path_a[blen + 2U] = '\0';

    long sfd = vfs_rel_openat(sc->path_a, U_O_RDWR | VFS_O_NOFOLLOW | U_O_CLOEXEC, 0);
    if (sfd == -U_EACCES && fake_root_0) {
        sfd = vfs_fakeroot_openat_retry(sc->path_a, U_O_RDWR | VFS_O_NOFOLLOW | U_O_CLOEXEC, 0);
    }
    if (sfd < 0) {
        ret = sfd;
        goto out;
    }

    (void)vfs_flock_retry((int)sfd, U_LOCK_EX);
    uint32_t cnt = 0U;
    if (vfs_uphl_read_cnt_fd((int)sfd, &cnt) != 0 || cnt == 0U) {
        ret = -U_ENOENT;
        goto unlock_out;
    }
    long bsr = vfs_rel_newfstatat(backing_host, &st, U_AT_SYMLINK_NOFOLLOW);
    if (bsr < 0) {
        ret = bsr;
        goto unlock_out;
    }
    if (out_st) {
        u_memcpy(out_st, &st, sizeof(st));
    }

    long slr = raw_syscall(U_NR_symlinkat, (long)(uintptr_t)sc->path_c, U_AT_FDCWD,
                           (long)(uintptr_t)new_host, 0, 0, 0);
    if (slr == -U_EACCES && fake_root_0) {
        slr = vfs_fakeroot_retry_symlinkat(sc->path_c, new_host);
    }
    if (slr < 0) {
        ret = slr;
        goto unlock_out;
    }

    if (cnt < 0xffffffffU) {
        cnt++;
    }
    (void)vfs_uphl_write_cnt_fd((int)sfd, cnt);
    {
        uint32_t cur_magic = 0U;
        long mn = u_sys_pread64((int)sfd, &cur_magic, sizeof(cur_magic), 4ULL);
        if (mn != (long)sizeof(cur_magic) || cur_magic != VFS_UPHL_VPATH_MAGIC) {
            if (vfs_host_to_virtual(new_host, sc->path_b, sizeof(sc->path_b)) == 0 &&
                sc->path_b[0] == '/') {
                vfs_uphl_write_vpath_fd((int)sfd, sc->path_b);
            }
        }
    }
    const char *uphl_vp = NULL;
    if (vfs_host_to_virtual(backing_host, sc->path_b, sizeof(sc->path_b)) == 0 &&
        sc->path_b[0] == '/') {
        uphl_vp = sc->path_b;
    }
    vfs_uphl_cache_put(st.st_dev, st.st_ino, sc->path_a, uphl_vp, NULL);
    ret = 0;

unlock_out:
    (void)vfs_flock_retry((int)sfd, U_LOCK_UN);
    (void)raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
out:
    ulexec_release_scratch(sc);
    return ret;
}

static volatile uint32_t g_ino_fd_count;
static __attribute__((noinline)) uint32_t vfs_ino_uphl_conv_begin(
    const char *old_dir, const char *old_base);
static __attribute__((noinline)) void vfs_ino_uphl_conv_abort(uint32_t batch_id);
static __attribute__((noinline)) void vfs_ino_uphl_conv_cancel_create(uint32_t batch_id);

/* Convert a regular file old_host into a shared-inode .uphl_<16hex> backing file with 2 symlinks. */
static __attribute__((noinline)) long vfs_uphl_link_regular(
    const char          *old_host,
    const char          *new_host,
    const struct u_stat *old_st
) {
    size_t min_root_len = 1U;
    if (!vfs_same_mount_domain(old_host, new_host, &min_root_len)) {
        return -U_EXDEV;
    }

    ulexec_scratch_t *sc1 = ulexec_acquire_scratch();
    if (!sc1) {
        return -U_ENOMEM;
    }
    ulexec_scratch_t *sc2 = ulexec_acquire_scratch();
    if (!sc2) {
        ulexec_release_scratch(sc1);
        return -U_ENOMEM;
    }

    char *old_dir = sc1->path_a;
    char *new_dir = sc1->path_b;
    char *bdir    = sc1->path_c;
    char *backing = sc1->misc;
    char *sidecar = sc2->path_a;
    char *rel_old = sc2->path_b;
    char *rel_new = sc2->path_c;
    char *vprefix = sc2->misc;

    long ret = 0;
    long sfd = -1;
    int  fake_root_0 = vfs_is_fakeroot_zero();

    ret = vfs_host_dirname(old_host, old_dir, sizeof(sc1->path_a));
    if (ret < 0) {
        goto out;
    }
    ret = vfs_host_dirname(new_host, new_dir, sizeof(sc1->path_b));
    if (ret < 0) {
        goto out;
    }

    vprefix[0] = '\0';
    int use_store = vfs_uphl_choose_store(old_host, old_st->st_dev,
                                          bdir, sizeof(sc1->path_c),
                                          vprefix, sizeof(sc2->misc));
    if (!use_store) {
        vfs_uphl_choose_bdir(old_dir, new_dir, min_root_len, bdir, sizeof(sc1->path_c));
    }
    size_t bdlen = vfs_trim_len(bdir);
    size_t sep   = (bdlen == 1U && bdir[0] == '/') ? 0U : 1U;
    if (bdlen + sep + 24U + 1U > sizeof(sc2->path_a)) {
        ret = -U_ENAMETOOLONG;
        goto out;
    }

    /* Create unique sidecar <bdir>/.uphl_<16hex>.n exclusively. */
    for (uint32_t attempt = 0U; attempt < 8U; attempt++) {
        char hex16[17];
        vfs_fmt_hex64(vfs_uphl_gen_id(old_st->st_ino ^ (uint64_t)attempt), hex16);
        size_t pos = 0U;
        u_memcpy(backing, bdir, bdlen);
        pos = bdlen;
        if (sep) backing[pos++] = '/';
        u_memcpy(backing + pos, ".uphl_", 6U);
        pos += 6U;
        u_memcpy(backing + pos, hex16, 16U);
        pos += 16U;
        backing[pos] = '\0';

        u_memcpy(sidecar, backing, pos);
        sidecar[pos]      = '.';
        sidecar[pos + 1U] = 'n';
        sidecar[pos + 2U] = '\0';

        sfd = vfs_rel_openat(sidecar,
                             U_O_RDWR | U_O_CREAT | VFS_O_EXCL | VFS_O_NOFOLLOW | U_O_CLOEXEC,
                             0600);
        if (sfd == -U_EACCES && fake_root_0) {
            sfd = vfs_fakeroot_openat_retry(
                sidecar,
                U_O_RDWR | U_O_CREAT | VFS_O_EXCL | VFS_O_NOFOLLOW | U_O_CLOEXEC,
                0600);
        }
        if (sfd >= 0 || sfd != -U_EEXIST) {
            break;
        }
    }
    if (sfd < 0) {
        ret = sfd;
        goto out;
    }

    /* Ensure restrictive guest umask never locks sidecar .n metadata. */
    (void)raw_syscall(U_NR_fchmod, sfd, 0600L, 0, 0, 0, 0);

    (void)vfs_flock_retry((int)sfd, U_LOCK_EX);
    if (vfs_uphl_write_cnt_fd((int)sfd, 2U) < 0) {
        ret = -U_EACCES;
        goto fail_unlink_sidecar;
    }
    /* Persist canonical guest virtual path under U_LOCK_EX BEFORE rename(old_host, backing)
     * so concurrent cross-PID readers never observe the backing file without vpath metadata. */
    if (vfs_host_to_virtual(old_host, sc2->path_b, sizeof(sc2->path_b)) == 0 &&
        sc2->path_b[0] == '/') {
        vfs_uphl_write_vpath_fd((int)sfd, sc2->path_b);
    }

    if (use_store) {
        const char *data_name = vfs_path_basename(backing);
        size_t vplen = u_strlen(vprefix);
        size_t dlen  = u_strlen(data_name);
        if (vplen + 13U + dlen + 1U > sizeof(sc2->path_b) ||
            vplen + 13U + dlen + 1U > sizeof(sc2->path_c)) {
            ret = -U_ENAMETOOLONG;
            goto fail_unlink_sidecar;
        }
        size_t tpos = 0U;
        if (vplen > 0U) {
            u_memcpy(rel_old, vprefix, vplen);
            tpos = vplen;
        }
        u_memcpy(rel_old + tpos, "/.uphl_store/", 13U);
        tpos += 13U;
        u_memcpy(rel_old + tpos, data_name, dlen + 1U);
        tpos += dlen;
        u_memcpy(rel_new, rel_old, tpos + 1U);
    } else {
        ret = vfs_compute_rel_path(old_dir, backing, rel_old, sizeof(sc2->path_b));
        if (ret < 0) {
            goto fail_unlink_sidecar;
        }
        ret = vfs_compute_rel_path(new_dir, backing, rel_new, sizeof(sc2->path_c));
        if (ret < 0) {
            goto fail_unlink_sidecar;
        }
    }

    uint32_t ino_conv_batch = 0U;
    if (u_atomic_load32_acq(&g_ino_fd_count) > 0U) {
        ino_conv_batch = vfs_ino_uphl_conv_begin(old_dir, vfs_path_basename(old_host));
    }

    /* Atomically rename old_host -> backing (preserving exact inode for open FDs & MAP_SHARED!). */
    long rr = vfs_raw_rename_flags(old_host, backing, 0U);
    if (rr == -U_EACCES && fake_root_0) {
        rr = vfs_fakeroot_retry_renameat(old_host, backing, 0U);
    }
    if (rr < 0) {
        if (ino_conv_batch != 0U) {
            vfs_ino_uphl_conv_abort(ino_conv_batch);
        }
        ret = rr;
        goto fail_unlink_sidecar;
    }

    long sl1 = raw_syscall(U_NR_symlinkat, (long)(uintptr_t)rel_old, U_AT_FDCWD,
                           (long)(uintptr_t)old_host, 0, 0, 0);
    if (sl1 == -U_EACCES && fake_root_0) {
        sl1 = vfs_fakeroot_retry_symlinkat(rel_old, old_host);
    }
    if (sl1 < 0) {
        if (ino_conv_batch != 0U) {
            vfs_ino_uphl_conv_cancel_create(ino_conv_batch);
        }
        long rb = vfs_raw_rename_flags(backing, old_host, 0U);
        if (rb == -U_EACCES && fake_root_0) {
            (void)vfs_fakeroot_retry_renameat(backing, old_host, 0U);
        }
        ret = sl1;
        goto fail_unlink_sidecar;
    }

    long sl2 = raw_syscall(U_NR_symlinkat, (long)(uintptr_t)rel_new, U_AT_FDCWD,
                           (long)(uintptr_t)new_host, 0, 0, 0);
    if (sl2 == -U_EACCES && fake_root_0) {
        sl2 = vfs_fakeroot_retry_symlinkat(rel_new, new_host);
    }
    if (sl2 < 0) {
        long ru = vfs_rel_unlinkat(old_host, 0);
        if (ru == -U_EACCES && fake_root_0) {
            (void)vfs_fakeroot_retry_unlinkat(old_host, 0);
        }
        long rb = vfs_raw_rename_flags(backing, old_host, 0U);
        if (rb == -U_EACCES && fake_root_0) {
            (void)vfs_fakeroot_retry_renameat(backing, old_host, 0U);
        }
        ret = sl2;
        goto fail_unlink_sidecar;
    }

    (void)vfs_flock_retry((int)sfd, U_LOCK_UN);
    (void)raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
    {
        const char *uphl_vp = NULL;
        const char *old_vp  = NULL;
        if (vfs_host_to_virtual(backing, sc2->path_b, sizeof(sc2->path_b)) == 0 &&
            sc2->path_b[0] == '/') {
            uphl_vp = sc2->path_b;
        }
        if (vfs_host_to_virtual(old_host, sc2->path_c, sizeof(sc2->path_c)) == 0 &&
            sc2->path_c[0] == '/') {
            old_vp = sc2->path_c;
        }
        vfs_uphl_cache_put(old_st->st_dev, old_st->st_ino, sidecar, uphl_vp, old_vp);
    }
    ret = 0;
    goto out;

fail_unlink_sidecar:
    {
        long su = vfs_rel_unlinkat(sidecar, 0);
        if (su == -U_EACCES && fake_root_0) {
            (void)vfs_fakeroot_retry_unlinkat(sidecar, 0);
        }
    }
    (void)vfs_flock_retry((int)sfd, U_LOCK_UN);
    (void)raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
out:
    ulexec_release_scratch(sc2);
    ulexec_release_scratch(sc1);
    return ret;
}

/* Bug #2: If dirfd/dname is an internal .uphl_ hardlink symlink, resolve its
 * backing inode so getdents64/getdents/overlay report DT_REG + backing d_ino. */
static __attribute__((noinline)) int vfs_uphl_fixup_dirent(
    int         dirfd,
    const char *dname,
    char       *tbuf,
    size_t      tbuf_sz,
    uint64_t   *io_ino
) {
    if (!dname || !tbuf || tbuf_sz < 36U || !io_ino) {
        return 0;
    }
    long n = raw_syscall(U_NR_readlinkat, (long)dirfd, (long)(uintptr_t)dname,
                         (long)(uintptr_t)tbuf, (long)(tbuf_sz - 1U), 0, 0);
    if (n <= 0 || n >= (long)(tbuf_sz - 1U)) {
        return 0;
    }
    tbuf[n] = '\0';
    if (!vfs_is_uphl_target_str(tbuf)) {
        return 0;
    }

    struct u_stat st;
    if (tbuf[0] == '/') {
        int got_st = 0;
        if (n == 35 && u_memcmp(tbuf, "/.uphl_store/", 13U) == 0) {
            const char *rel = tbuf + 1;
            if (vfs_overlay_active()) {
                int ufd = vfs_cache_get_upper_fd();
                if (ufd >= 0 &&
                    raw_syscall(U_NR_newfstatat, (long)ufd, (long)(uintptr_t)rel,
                                (long)(uintptr_t)&st, U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
                    got_st = 1;
                }
                if (!got_st) {
                    int rfd = vfs_cache_get_root_fd();
                    if (rfd >= 0 &&
                        raw_syscall(U_NR_newfstatat, (long)rfd, (long)(uintptr_t)rel,
                                    (long)(uintptr_t)&st, U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
                        got_st = 1;
                    }
                }
            } else {
                int rfd = vfs_cache_get_root_fd();
                if (rfd >= 0 &&
                    raw_syscall(U_NR_newfstatat, (long)rfd, (long)(uintptr_t)rel,
                                (long)(uintptr_t)&st, U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
                    got_st = 1;
                }
            }
        }
        if (!got_st) {
            ulexec_scratch_t *hsc = ulexec_acquire_scratch();
            if (hsc) {
                if (vfs_resolve_uphl_store_target_host(tbuf, hsc->path_a, sizeof(hsc->path_a)) &&
                    vfs_rel_newfstatat(hsc->path_a, &st, U_AT_SYMLINK_NOFOLLOW) == 0) {
                    got_st = 1;
                }
                ulexec_release_scratch(hsc);
            }
        }
        if (got_st) {
            *io_ino = st.st_ino;
        }
    } else {
        if (raw_syscall(U_NR_newfstatat, (long)dirfd, (long)(uintptr_t)tbuf,
                        (long)(uintptr_t)&st, U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
            *io_ino = st.st_ino;
        }
    }
    return 1;
}

static inline int vfs_is_hidden_dentry(const char *name) {
    if (vfs_is_uphl_basename(name)) {
        return 1;
    }
    if ((g_state.cfg.flags & ULEXEC_FLAG_HIDE_PROOT) &&
        name && u_strncmp(name, ".proot.", 7U) == 0) {
        return 1;
    }
    return 0;
}

static long vfs_raw_getdents64_filtered(int fd, void *dirp, size_t count) {
    if (!dirp) {
        return -U_EFAULT;
    }
    uint8_t *buf = (uint8_t *)dirp;
    int check_uphl_dt = (g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM) ? 1 : 0;
    ulexec_scratch_t *sc = NULL;
    long ret = 0;
    for (;;) {
        long nread = raw_syscall(U_NR_getdents64, (long)fd, (long)(uintptr_t)dirp,
                                 (long)count, 0, 0, 0);
        if (nread <= 0) {
            ret = nread;
            break;
        }
        long rpos = 0;
        long wpos = 0;
        while (rpos + 19L < nread) {
            uint16_t reclen = 0U;
            u_memcpy(&reclen, buf + rpos + 16, sizeof(reclen));
            if (reclen < 20U || rpos + (long)reclen > nread) {
                long rem = nread - rpos;
                if (wpos != rpos && rem > 0) {
                    u_memmove(buf + wpos, buf + rpos, (size_t)rem);
                }
                wpos += rem;
                break;
            }
            const char *dname = (const char *)(buf + rpos + 19);
            if (!vfs_is_hidden_dentry(dname)) {
                if (check_uphl_dt && buf[rpos + 18] == 10U /* DT_LNK */) {
                    if (!sc) {
                        sc = ulexec_acquire_scratch();
                    }
                    if (sc) {
                        uint64_t d_ino = 0ULL;
                        u_memcpy(&d_ino, buf + rpos + 0, sizeof(d_ino));
                        if (vfs_uphl_fixup_dirent(fd, dname, sc->path_a, sizeof(sc->path_a), &d_ino)) {
                            buf[rpos + 18] = 8U; /* DT_REG */
                            u_memcpy(buf + rpos + 0, &d_ino, sizeof(d_ino));
                        }
                    }
                }
                if (wpos != rpos) {
                    u_memmove(buf + wpos, buf + rpos, (size_t)reclen);
                }
                wpos += (long)reclen;
            }
            rpos += (long)reclen;
        }
        if (wpos > 0) {
            ret = wpos;
            break;
        }
    }
    if (sc) {
        ulexec_release_scratch(sc);
    }
    return ret;
}

#if defined(__x86_64__) || defined(__arm__)
static long vfs_raw_getdents_filtered(int fd, void *dirp, size_t count) {
    if (!dirp) {
        return -U_EFAULT;
    }
    uint8_t *buf = (uint8_t *)dirp;
    const size_t reclen_off = 2U * sizeof(unsigned long);
    const size_t hdr_sz     = reclen_off + sizeof(uint16_t);
    int check_uphl_dt = (g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM) ? 1 : 0;
    ulexec_scratch_t *sc = NULL;
    long ret = 0;
    for (;;) {
        long nread = raw_syscall(U_NR_getdents, (long)fd, (long)(uintptr_t)dirp,
                                 (long)count, 0, 0, 0);
        if (nread <= 0) {
            ret = nread;
            break;
        }
        long rpos = 0;
        long wpos = 0;
        while (rpos + (long)hdr_sz < nread) {
            uint16_t reclen = 0U;
            u_memcpy(&reclen, buf + rpos + reclen_off, sizeof(reclen));
            if (reclen < (uint16_t)(hdr_sz + 2U) || rpos + (long)reclen > nread) {
                long rem = nread - rpos;
                if (wpos != rpos && rem > 0) {
                    u_memmove(buf + wpos, buf + rpos, (size_t)rem);
                }
                wpos += rem;
                break;
            }
            const char *dname = (const char *)(buf + rpos + hdr_sz);
            if (!vfs_is_hidden_dentry(dname)) {
                if (check_uphl_dt && buf[rpos + (long)reclen - 1L] == 10U /* DT_LNK */) {
                    if (!sc) {
                        sc = ulexec_acquire_scratch();
                    }
                    if (sc) {
                        unsigned long raw_ino = 0UL;
                        u_memcpy(&raw_ino, buf + rpos + 0, sizeof(raw_ino));
                        uint64_t d_ino = (uint64_t)raw_ino;
                        if (vfs_uphl_fixup_dirent(fd, dname, sc->path_a, sizeof(sc->path_a), &d_ino)) {
                            buf[rpos + (long)reclen - 1L] = 8U; /* DT_REG */
                            raw_ino = (unsigned long)d_ino;
                            u_memcpy(buf + rpos + 0, &raw_ino, sizeof(raw_ino));
                        }
                    }
                }
                if (wpos != rpos) {
                    u_memmove(buf + wpos, buf + rpos, (size_t)reclen);
                }
                wpos += (long)reclen;
            }
            rpos += (long)reclen;
        }
        if (wpos > 0) {
            ret = wpos;
            break;
        }
    }
    if (sc) {
        ulexec_release_scratch(sc);
    }
    return ret;
}
#endif

static int vfs_is_proc_or_dev_fd_path(const char *p) {
    if (!p || p[0] != '/') {
        return 0;
    }
    if (u_strncmp(p, "/proc/", 6U) == 0) {
        return 1;
    }
    if (u_strncmp(p, "/dev/fd/", 8U) == 0 ||
        u_strcmp(p, "/dev/stdin") == 0 ||
        u_strcmp(p, "/dev/stdout") == 0 ||
        u_strcmp(p, "/dev/stderr") == 0) {
        return 1;
    }
    return 0;
}

/* Copy regular file contents from src_fd to new_host (creating exclusively). */
static long vfs_copy_reg_fd(
    int          src_fd,
    int          use_pread,
    const char  *new_host,
    uint32_t     orig_mode,
    char        *buf,
    size_t       buf_sz
) {
    uint32_t open_mode = (orig_mode & 0777U) | 0600U;
    int      oflags    = U_O_WRONLY | U_O_CREAT | VFS_O_EXCL | U_O_CLOEXEC;
    long     dst_fd    = vfs_rel_openat(new_host, oflags, (long)open_mode);
    if (dst_fd == -U_EACCES && vfs_is_fakeroot_zero()) {
        dst_fd = vfs_fakeroot_openat_retry(new_host, oflags, (long)open_mode);
    }
    if (dst_fd < 0) {
        return dst_fd;
    }

    int64_t off = 0;
    long err = 0;

    for (;;) {
        long n;
        if (use_pread) {
            n = u_sys_pread64(src_fd, buf, buf_sz, (uint64_t)off);
        } else {
            n = raw_syscall(U_NR_read, src_fd, (long)buf, (long)buf_sz, 0, 0, 0);
        }
        if (n < 0) {
            if (n == -VFS_EINTR) {
                continue;
            }
            err = n;
            break;
        }
        if (n == 0) {
            break;
        }
        err = vfs_write_all((int)dst_fd, buf, (size_t)n);
        if (err < 0) {
            break;
        }
        off += n;
    }

    if (err < 0) {
        (void)raw_syscall(U_NR_close, dst_fd, 0, 0, 0, 0, 0);
        long ru = vfs_rel_unlinkat(new_host, 0);
        if (ru == -U_EACCES && vfs_is_fakeroot_zero()) {
            (void)vfs_fakeroot_retry_unlinkat(new_host, 0);
        }
        return err;
    }

    /* Best-effort restore exact permission bits (e.g., 0444 for git objects or 0755 scripts). */
    (void)raw_syscall(U_NR_fchmod, dst_fd, (long)(orig_mode & 0777U), 0, 0, 0, 0);
    (void)raw_syscall(U_NR_close, dst_fd, 0, 0, 0, 0, 0);
    return 0;
}

long vfs_linkat_emulated(
    int         olddirfd,
    const char *oldpath,
    int         newdirfd,
    const char *newpath,
    int         flags
) {
    if (!oldpath || !newpath) {
        return -U_EFAULT;
    }
    if ((flags & ~(VFS_AT_SYMLINK_FOLLOW | U_AT_EMPTY_PATH)) != 0) {
        return -U_EINVAL;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    char *old_host    = sc->path_a;
    char *new_host    = sc->path_b;
    char *old_vpath   = sc->path_c;
    long  ret         = 0;
    int   new_is_ovl  = 0;
    int   emulated    = 0;
    int   fake_root_0 = vfs_is_fakeroot_zero();
    struct u_stat l2s_st;
    u_memset(&l2s_st, 0, sizeof(l2s_st));

    /* Resolve destination path first (linkat never follows final symlink in newpath). */
    ret = vfs_resolve_at(newdirfd, newpath, VFS_NOFOLLOW_PARENT,
                         new_host, sizeof(sc->path_b),
                         sc->misc, sizeof(sc->misc));
    if (ret < 0) {
        goto out;
    }
    if (vfs_is_ro_vpath(sc->misc) || vfs_is_ro_host_path(new_host)) {
        ret = -U_EROFS;
        goto out;
    }
    if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) && g_state.virt_euid != 0U) {
        int pdac = sigsys_nonroot_check_parent_dac_path(sc->misc, new_host, 3);
        if (pdac < 0) {
            ret = pdac;
            goto out;
        }
    }

    size_t new_hlen = u_strlen(new_host);
    int new_has_slash = (new_hlen > 1U && new_host[new_hlen - 1U] == '/') ? 1 : 0;

    new_is_ovl = vfs_is_overlay_vpath(sc->misc);
    if (new_is_ovl) {
        int ovl_err = vfs_overlay_prepare_create(sc->misc, new_has_slash,
                                                 new_host, sizeof(sc->path_b));
        if (ovl_err < 0) {
            ret = ovl_err;
            goto out;
        }
    } else if (vfs_overlay_active() && vfs_is_overlay_lower_host_path(new_host)) {
        ret = -U_EROFS;
        goto out;
    }

    /* Handle AT_EMPTY_PATH with empty oldpath (links open file descriptor olddirfd or AT_FDCWD). */
    if ((flags & U_AT_EMPTY_PATH) && oldpath[0] == '\0') {
        /* Reject hardlinks sourced from a read-only mount,
         * OverlayFS lowerdir, or internal runtime dir (sock_dir / shm_dir). */
        int has_ro = vfs_has_ro_mounts();
        int ovl_on = vfs_overlay_active();
        if ((olddirfd >= 0 || olddirfd == U_AT_FDCWD) &&
            (has_ro || ovl_on || vfs_has_internal_runtime_dirs())) {
            const char *link_path;
            char fd_path[48];
            if (olddirfd == U_AT_FDCWD) {
                link_path = "/proc/self/cwd";
            } else {
                u_memcpy(fd_path, "/proc/self/fd/", 14);
                u_fmt_int(olddirfd, fd_path + 14, sizeof(fd_path) - 14);
                link_path = fd_path;
            }
            long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)link_path,
                                 (long)(uintptr_t)old_host, (long)(sizeof(sc->path_a) - 1U), 0, 0);
            if (n == -U_ENAMETOOLONG || n >= (long)(sizeof(sc->path_a) - 1U)) {
                if (has_ro || ovl_on) {
                    ret = -U_EROFS;
                    goto out;
                }
                if (n > 0) {
                    old_host[n] = '\0';
                    if (vfs_is_internal_runtime_host_path(old_host)) {
                        ret = -U_EROFS;
                        goto out;
                    }
                }
            } else if (n > 0) {
                old_host[n] = '\0';
                if (vfs_is_ro_host_path(old_host) ||
                    (ovl_on && vfs_is_overlay_lower_host_path(old_host)) ||
                    (has_ro && vfs_host_to_virtual(old_host, old_vpath, sizeof(sc->path_c)) == 0 &&
                     vfs_is_ro_vpath(old_vpath))) {
                    ret = -U_EROFS;
                    goto out;
                }
            }
        }
        ret = raw_syscall(U_NR_linkat, olddirfd, (long)"", U_AT_FDCWD,
                          (long)new_host, flags, 0);
        if (ret == -U_EACCES && fake_root_0) {
            ret = vfs_fakeroot_retry_linkat(olddirfd, "", new_host, flags);
        }
        if (ret >= 0) {
            goto out;
        }
        if ((ret != -U_EACCES && ret != -U_EPERM && ret != -U_EXDEV) ||
            !(g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM)) {
            goto out;
        }

        long sr = raw_syscall(U_NR_fstat, olddirfd, (long)&l2s_st, 0, 0, 0, 0);
        if (sr < 0) {
            goto out;
        }
        if (vfs_is_tmpfile_excl(l2s_st.st_dev, l2s_st.st_ino)) {
            ret = -U_ENOENT;
            goto out;
        }
        if ((l2s_st.st_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
            ret = -U_EPERM;
            goto out;
        }
        if ((l2s_st.st_mode & VFS_S_IFMT) == VFS_S_IFREG) {
            emulated = 1;
            ret = vfs_copy_reg_fd(olddirfd, 1, new_host, l2s_st.st_mode,
                                  sc->misc, sizeof(sc->misc));
        }
        goto out;
    }

    /* Resolve source path (follow final symlink iff AT_SYMLINK_FOLLOW; otherwise raw nofollow). */
    int follow_old = (flags & VFS_AT_SYMLINK_FOLLOW) ? VFS_FOLLOW_FINAL : VFS_NOFOLLOW_RAW;
    ret = vfs_resolve_at(olddirfd, oldpath, follow_old,
                         old_host, sizeof(sc->path_a),
                         old_vpath, sizeof(sc->path_c));
    if (ret < 0) {
        goto out;
    }
    /* Reject hardlinks from :ro mount to :rw destination (prevents writing RO inode). */
    if (vfs_is_ro_vpath(old_vpath) || vfs_is_ro_host_path(old_host)) {
        ret = -U_EROFS;
        goto out;
    }

    if (vfs_is_overlay_vpath(old_vpath)) {
        int cu = vfs_overlay_copy_up_if_lower(old_vpath, 0, old_host, sizeof(sc->path_a));
        if (cu < 0) {
            ret = cu;
            goto out;
        }
    } else if (vfs_overlay_active() && vfs_is_overlay_lower_host_path(old_host)) {
        /* Never allow hardlinking a lowerdir inode via non-overlay paths. */
        ret = -U_EROFS;
        goto out;
    }

    int old_is_proc_fd = (vfs_is_proc_or_dev_fd_path(old_host) ||
                          vfs_is_proc_or_dev_fd_path(old_vpath)) ? 1 : 0;

    /* If old_host is ALREADY an internal .uphl_ hardlink (symlink or backing file),
     * always extend its sidecar refcount rather than letting native linkat desync .n. */
    if (!old_is_proc_fd && (g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM)) {
        int is_uphl_data = vfs_is_uphl_data_name(vfs_path_basename(old_host));
        int is_uphl_existing = 0;
        if (is_uphl_data) {
            u_strcpy_safe(sc->misc, sizeof(sc->misc), old_host);
            is_uphl_existing = 1;
        } else if (vfs_is_uphl_symlink_host(old_host, sc->misc, sizeof(sc->misc))) {
            is_uphl_existing = 1;
        }
        if (is_uphl_existing) {
            long er = vfs_uphl_link_existing(sc->misc, new_host, &l2s_st);
            if (er == 0) {
                ret = 0;
                goto out;
            }
            if (er == -U_EXDEV) {
                long src_fd = vfs_rel_openat(sc->misc, U_O_RDONLY | U_O_CLOEXEC, 0);
                if (src_fd >= 0) {
                    if (raw_syscall(U_NR_fstat, src_fd, (long)(uintptr_t)&l2s_st,
                                    0, 0, 0, 0) == 0) {
                        emulated = 1;
                        ret = vfs_copy_reg_fd((int)src_fd, 0, new_host, l2s_st.st_mode,
                                              sc->misc, sizeof(sc->misc));
                    } else {
                        ret = -U_EXDEV;
                    }
                    (void)raw_syscall(U_NR_close, src_fd, 0, 0, 0, 0, 0);
                    goto out;
                }
            }
            if (er != -U_ENOENT || is_uphl_data) {
                ret = er;
                goto out;
            }
        }
    }

    /* Attempt native hardlink first; preserve AT_SYMLINK_FOLLOW for passthrough /proc/.../fd/N. */
    int native_flags = old_is_proc_fd ? flags : (flags & ~VFS_AT_SYMLINK_FOLLOW);
    ret = raw_syscall(U_NR_linkat, U_AT_FDCWD, (long)old_host,
                      U_AT_FDCWD, (long)new_host, (long)native_flags, 0);
    if (ret == -U_EACCES && fake_root_0) {
        ret = vfs_fakeroot_retry_linkat(U_AT_FDCWD, old_host, new_host, native_flags);
    }
    if (ret >= 0) {
        goto out;
    }
    if ((ret != -U_EACCES && ret != -U_EPERM && ret != -U_EXDEV) ||
        !(g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM)) {
        goto out;
    }
    /* Bug fix 1: Never synthesize a dangling symlink for /proc/.../fd/N without AT_SYMLINK_FOLLOW. */
    if (old_is_proc_fd && !(flags & VFS_AT_SYMLINK_FOLLOW)) {
        goto out;
    }

    /* Check destination existence first so linkat(a, existing) always returns -EEXIST. */
    if (vfs_rel_newfstatat(new_host, &l2s_st, U_AT_SYMLINK_NOFOLLOW) == 0) {
        ret = -U_EEXIST;
        goto out;
    }

    int stat_flags = (flags & VFS_AT_SYMLINK_FOLLOW) ? 0 : U_AT_SYMLINK_NOFOLLOW;
    long sr = vfs_rel_newfstatat(old_host, &l2s_st, stat_flags);
    if (sr < 0) {
        ret = sr;
        goto out;
    }

    if (old_is_proc_fd) {
        /* Bug fix 2: Refuse linking O_TMPFILE|O_EXCL descriptors via /proc/self/fd/N. */
        if (vfs_is_tmpfile_excl(l2s_st.st_dev, l2s_st.st_ino)) {
            ret = -U_ENOENT;
            goto out;
        }
        uint32_t ptype = l2s_st.st_mode & VFS_S_IFMT;
        if (ptype == VFS_S_IFDIR) {
            ret = -U_EPERM;
            goto out;
        }
        if (ptype == VFS_S_IFREG) {
            long src_fd = vfs_rel_openat(old_host, U_O_RDONLY | U_O_CLOEXEC, 0);
            if (src_fd >= 0) {
                emulated = 1;
                ret = vfs_copy_reg_fd((int)src_fd, 0, new_host, l2s_st.st_mode,
                                      sc->misc, sizeof(sc->misc));
                (void)raw_syscall(U_NR_close, src_fd, 0, 0, 0, 0, 0);
                goto out;
            }
            ret = src_fd;
        }
        goto out;
    }

    uint32_t ftype = l2s_st.st_mode & VFS_S_IFMT;
    if (ftype == VFS_S_IFDIR) {
        ret = -U_EPERM;
        goto out;
    }

    if (ftype == VFS_S_IFLNK) {
        long n = vfs_rel_readlinkat(old_host, sc->misc, sizeof(sc->misc) - 1U);
        if (n < 0) {
            ret = n;
            goto out;
        }
        sc->misc[n] = '\0';
        emulated = 1;
        ret = raw_syscall(U_NR_symlinkat, (long)sc->misc, U_AT_FDCWD, (long)new_host, 0, 0, 0);
        if (ret == -U_EACCES && fake_root_0) {
            ret = vfs_fakeroot_retry_symlinkat(sc->misc, new_host);
        }
        goto out;
    }

    if (ftype == VFS_S_IFREG) {
        /* Core fix: Shared-inode .uphl_<16hex> hardlink preserves exact inode, FDs & MAP_SHARED! */
        long ur = vfs_uphl_link_regular(old_host, new_host, &l2s_st);
        if (ur == 0) {
            ret = 0;
            goto out;
        }
        if (ur != -U_EXDEV) {
            ret = ur;
            goto out;
        }
        /* Cross-mount/cross-device fallback: copy contents exclusively. */
        int open_flags = U_O_RDONLY | U_O_CLOEXEC |
                         ((flags & VFS_AT_SYMLINK_FOLLOW) ? 0 : VFS_O_NOFOLLOW);
        long src_fd = vfs_rel_openat(old_host, open_flags, 0);
        if (src_fd == -U_EACCES && fake_root_0) {
            src_fd = vfs_fakeroot_openat_retry(old_host, open_flags, 0);
        }
        if (src_fd >= 0) {
            emulated = 1;
            ret = vfs_copy_reg_fd((int)src_fd, 0, new_host, l2s_st.st_mode,
                                  sc->misc, sizeof(sc->misc));
            (void)raw_syscall(U_NR_close, src_fd, 0, 0, 0, 0, 0);
            goto out;
        }
        /* If source is unreadable (e.g., mode 0000), fall through to symlink fallback. */
    }

    emulated = 1;
    ret = raw_syscall(U_NR_symlinkat, (long)old_vpath, U_AT_FDCWD, (long)new_host, 0, 0, 0);
    if (ret == -U_EACCES && fake_root_0) {
        ret = vfs_fakeroot_retry_symlinkat(old_vpath, new_host);
    }

out:
    if (ret == 0) {
        if (new_is_ovl) {
            vfs_overlay_clear_whiteout_for_upper(new_host);
        }
        if (emulated) {
            vfs_l2s_record(&l2s_st, new_host);
        }
        vfs_cache_invalidate_paths(0, 0);
    }
    ulexec_release_scratch(sc);
    return ret;
}


/* =========================================================================
 * 5. Native Userspace OverlayFS / Copy-on-Write & Merged getdents64
 * ========================================================================= */

#define OVL_SLAB_DIRS      256
#define OVL_MAX_SLABS      16 /* up to 4096 simultaneously open overlay dirs */
#define OVL_DIR_FD_BASE    ULEXEC_OVL_DIR_FD_BASE
#define OVL_MERGED_FD_BASE ULEXEC_OVL_MERGED_FD_BASE
#define OVL_FD_BAND_END    ULEXEC_OVL_FD_BAND_END
#define OVL_DIR_VPATH_CAP  4096U

typedef struct {
    int      in_use;
    int      dir_fd;
    int      merged_fd;
    uint8_t  eof_returned;
    uint8_t  _pad[3];
    uint64_t st_dev;
    uint64_t st_ino;
    int64_t  pos;
    int64_t  size;
} ovl_dir_slot_t;

typedef struct {
    ovl_dir_slot_t slots[OVL_SLAB_DIRS];
    char           vpaths[OVL_SLAB_DIRS][OVL_DIR_VPATH_CAP];
} ovl_dir_extra_slab_t;

static ovl_dir_slot_t g_ovl_dirs[OVL_SLAB_DIRS];
static char *volatile g_ovl_dir_vpaths = NULL; /* lazily mmap'd [OVL_SLAB_DIRS][4096] */
static ovl_dir_extra_slab_t *volatile g_ovl_extra_slabs[OVL_MAX_SLABS]; /* index 1..OVL_MAX_SLABS-1 */
static volatile int      g_ovl_dir_cap            = OVL_SLAB_DIRS;
static volatile uint32_t g_ovl_dir_lock           = 0U;
static volatile uint32_t g_ovl_dir_count          = 0U;
static volatile uint32_t g_ovl_untrapped_dir_count = 0U;

/* Per-mfd active-reader pin table protected by g_ovl_dir_lock. */
#define OVL_MFD_PIN_MAX 256
typedef struct {
    int      mfd;
    uint32_t readers;       /* 0 == unused */
    uint8_t  close_pending; /* 1 == detached, last unpin closes mfd */
    uint8_t  _pad[3];
} ovl_mfd_pin_t;
static ovl_mfd_pin_t     g_ovl_mfd_pins[OVL_MFD_PIN_MAX];
static volatile uint32_t g_ovl_mfd_pin_count = 0U;
static volatile uint32_t g_ovl_mfd_pin_pid   = 0U;

static volatile uint32_t g_ovl_tmp_seq   = 0U;

static inline ovl_dir_slot_t *ovl_slot_ptr(int slot) {
    if (slot < 0) {
        return NULL;
    }
    if (slot < OVL_SLAB_DIRS) {
        return &g_ovl_dirs[slot];
    }
    int slab_idx = slot / OVL_SLAB_DIRS;
    if (slab_idx >= OVL_MAX_SLABS) {
        return NULL;
    }
    ovl_dir_extra_slab_t *slab = g_ovl_extra_slabs[slab_idx];
    if (!slab) {
        return NULL;
    }
    return &slab->slots[slot % OVL_SLAB_DIRS];
}

static inline void ovl_recount_dirs_locked(void) {
    uint32_t cnt = 0U;
    uint32_t untrapped = 0U;
    int cap = g_ovl_dir_cap;
    int band_lo = OVL_DIR_FD_BASE;
    int band_hi = OVL_FD_BAND_END;
    for (int i = 0; i < cap; i++) {
        ovl_dir_slot_t *s = ovl_slot_ptr(i);
        if (s && s->in_use) {
            cnt++;
            if (s->dir_fd < band_lo || s->dir_fd > band_hi) {
                untrapped++;
            }
        }
    }
    u_atomic_store32_rel(&g_ovl_untrapped_dir_count, untrapped);
    u_atomic_store32_rel(&g_ovl_dir_count, cnt);
}

static int ovl_mfd_pin_locked(int mfd) {
    if (mfd < 0) {
        return 0;
    }
    int free_idx = -1;
    for (int i = 0; i < OVL_MFD_PIN_MAX; i++) {
        if (g_ovl_mfd_pins[i].readers > 0U) {
            if (g_ovl_mfd_pins[i].mfd == mfd) {
                if (g_ovl_mfd_pins[i].close_pending ||
                    g_ovl_mfd_pins[i].readers == 0xffffffffU) {
                    return 0;
                }
                g_ovl_mfd_pins[i].readers++;
                return 1;
            }
        } else if (free_idx < 0) {
            free_idx = i;
        }
    }
    if (free_idx < 0) {
        return 0;
    }
    g_ovl_mfd_pins[free_idx].mfd           = mfd;
    g_ovl_mfd_pins[free_idx].readers       = 1U;
    g_ovl_mfd_pins[free_idx].close_pending = 0U;
    uint32_t owner_pid = g_ovl_dir_lock;
    uint32_t cur_cnt   = g_ovl_mfd_pin_count;
    u_atomic_store32_rel(&g_ovl_mfd_pin_pid, owner_pid);
    u_atomic_store32_rel(&g_ovl_mfd_pin_count, cur_cnt + 1U);
    return 1;
}

static int ovl_mfd_retire_locked(int mfd) {
    if (mfd < 0) {
        return -1;
    }
    if (g_ovl_mfd_pin_count == 0U) {
        return mfd;
    }
    for (int i = 0; i < OVL_MFD_PIN_MAX; i++) {
        if (g_ovl_mfd_pins[i].readers > 0U && g_ovl_mfd_pins[i].mfd == mfd) {
            g_ovl_mfd_pins[i].close_pending = 1U;
            return -1;
        }
    }
    return mfd;
}

static int ovl_mfd_unpin_locked(int mfd) {
    if (mfd < 0) {
        return -1;
    }
    for (int i = 0; i < OVL_MFD_PIN_MAX; i++) {
        if (g_ovl_mfd_pins[i].readers > 0U && g_ovl_mfd_pins[i].mfd == mfd) {
            g_ovl_mfd_pins[i].readers--;
            if (g_ovl_mfd_pins[i].readers == 0U) {
                int close_fd = g_ovl_mfd_pins[i].close_pending ? mfd : -1;
                g_ovl_mfd_pins[i].mfd           = -1;
                g_ovl_mfd_pins[i].close_pending = 0U;
                uint32_t cur_cnt = g_ovl_mfd_pin_count;
                u_atomic_store32_rel(&g_ovl_mfd_pin_count, (cur_cnt > 0U) ? (cur_cnt - 1U) : 0U);
                return close_fd;
            }
            return -1;
        }
    }
    return -1;
}

static int ovl_mfd_is_pinned_locked(int mfd) {
    if (mfd < 0 || g_ovl_mfd_pin_count == 0U) {
        return 0;
    }
    for (int i = 0; i < OVL_MFD_PIN_MAX; i++) {
        if (g_ovl_mfd_pins[i].readers > 0U && g_ovl_mfd_pins[i].mfd == mfd) {
            return 1;
        }
    }
    return 0;
}

static __attribute__((noinline)) void ovl_mfd_reap_fork_unlocked(void) {
    if (u_atomic_load32_acq(&g_ovl_mfd_pin_count) == 0U) {
        return;
    }
    if (u_atomic_load32_acq(&g_state.clone_vm_shared) != 0U ||
        u_atomic_load32_acq(&g_state.vfork_active) != 0U) {
        return;
    }
    uint32_t cur_pid = u_host_pid();
    if (u_atomic_load32_acq(&g_ovl_mfd_pin_pid) == cur_pid) {
        return;
    }
    int more;
    do {
        int to_close[64];
        int n_close = 0;
        more = 0;
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        if (g_ovl_mfd_pin_count > 0U && g_ovl_mfd_pin_pid != cur_pid) {
            uint32_t remaining = 0U;
            for (int i = 0; i < OVL_MFD_PIN_MAX; i++) {
                if (g_ovl_mfd_pins[i].readers > 0U) {
                    if (g_ovl_mfd_pins[i].close_pending && g_ovl_mfd_pins[i].mfd >= 0) {
                        if (n_close >= 64) {
                            more = 1;
                            remaining++;
                            continue;
                        }
                        to_close[n_close++] = g_ovl_mfd_pins[i].mfd;
                    }
                    g_ovl_mfd_pins[i].mfd           = -1;
                    g_ovl_mfd_pins[i].readers       = 0U;
                    g_ovl_mfd_pins[i].close_pending = 0U;
                }
            }
            u_atomic_store32_rel(&g_ovl_mfd_pin_count, remaining);
            if (remaining == 0U) {
                u_atomic_store32_rel(&g_ovl_mfd_pin_pid, cur_pid);
            }
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

        for (int i = 0; i < n_close; i++) {
            raw_syscall(U_NR_close, to_close[i], 0, 0, 0, 0, 0);
        }
    } while (more);
}

static char *ovl_ensure_vpath_table(void) {
    char *tbl = g_ovl_dir_vpaths;
    if (tbl != NULL) {
        return tbl;
    }
    long mr = u_sys_mmap(0, (size_t)OVL_SLAB_DIRS * OVL_DIR_VPATH_CAP,
                         U_PROT_READ | U_PROT_WRITE,
                         U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
    if ((uintptr_t)mr >= (uintptr_t)(-4095L)) {
        return NULL;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    if (g_ovl_dir_vpaths == NULL) {
        g_ovl_dir_vpaths = (char *)(uintptr_t)mr;
        tbl = g_ovl_dir_vpaths;
        mr = 0;
    } else {
        tbl = g_ovl_dir_vpaths;
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
    if (mr != 0) {
        raw_syscall(U_NR_munmap, mr, (long)((size_t)OVL_SLAB_DIRS * OVL_DIR_VPATH_CAP),
                    0, 0, 0, 0);
    }
    return tbl;
}

static inline char *ovl_slot_vpath(int slot) {
    if (slot < 0) {
        return NULL;
    }
    if (slot < OVL_SLAB_DIRS) {
        char *tbl = g_ovl_dir_vpaths;
        if (!tbl) {
            return NULL;
        }
        return tbl + (size_t)slot * OVL_DIR_VPATH_CAP;
    }
    int slab_idx = slot / OVL_SLAB_DIRS;
    if (slab_idx >= OVL_MAX_SLABS) {
        return NULL;
    }
    ovl_dir_extra_slab_t *slab = g_ovl_extra_slabs[slab_idx];
    if (!slab) {
        return NULL;
    }
    return slab->vpaths[slot % OVL_SLAB_DIRS];
}

int vfs_overlay_active(void) {
    return ((g_state.cfg.flags & ULEXEC_FLAG_OVERLAYFS) &&
            g_state.cfg.upper_dir[0] == '/') ? 1 : 0;
}

int vfs_is_overlay_vpath(const char *vpath) {
    if (!vfs_overlay_active() || !vpath || vpath[0] != '/') {
        return 0;
    }
    size_t vlen = vfs_trim_len(vpath);
    if (vfs_cache_find_mount(vpath, vlen, NULL) >= 0) {
        return 0;
    }
    if (vmnt_has_mounts() && vmnt_covers_vpath(vpath, vlen)) {
        return 0;
    }
    if (g_state.gpu_enabled != 0U && vfs_is_gpu_virtual_vpath(vpath, vlen, 0)) {
        return 0;
    }
    return 1;
}

static int ovl_is_hidden_name(const char *name) {
    if (u_strncmp(name, ".wh.", 4U) == 0) {
        return 1;
    }
    if (u_strncmp(name, ".tdovl_tmp_", 11U) == 0) {
        return 1;
    }
    if (u_strcmp(name, ".uproot_vown.bin") == 0) {
        return 1;
    }
    return 0;
}

static int ovl_is_reserved_comp(const char *comp, size_t clen) {
    if (clen >= 4U && u_memcmp(comp, ".wh.", 4U) == 0) {
        return 1;
    }
    if (clen >= 11U && u_memcmp(comp, ".tdovl_tmp_", 11U) == 0) {
        return 1;
    }
    if (clen == 16U && u_memcmp(comp, ".uproot_vown.bin", 16U) == 0) {
        return 1;
    }
    return 0;
}

static int ovl_has_wh_component(const char *vpath, size_t vlen) {
    size_t i = 0;
    while (i < vlen) {
        while (i < vlen && vpath[i] == '/') {
            i++;
        }
        if (i >= vlen) {
            break;
        }
        size_t cs = i;
        while (i < vlen && vpath[i] != '/') {
            i++;
        }
        size_t cl = i - cs;
        if (ovl_is_reserved_comp(vpath + cs, cl)) {
            return 1;
        }
    }
    return 0;
}

/*
 * Open directory (base_dir + vpath[0..vlen)) strictly step-by-step
 * with O_RDONLY | O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC on EVERY component
 * inside base_dir. Prevents symlink traversal & TOCTOU directory escapes!
 */
static __attribute__((noinline)) long ovl_open_dir_nofollow(
    const char *base_dir,
    const char *vpath,
    size_t      vlen
) {
    if (!base_dir || base_dir[0] != '/' || !vpath || vlen == 0U || vpath[0] != '/') {
        return -U_EINVAL;
    }
    long cur_fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)base_dir,
                              U_O_RDONLY | U_O_DIRECTORY | U_O_CLOEXEC, 0, 0, 0);
    if (cur_fd < 0) {
        return cur_fd;
    }
    size_t pos = 0U;
    while (pos < vlen) {
        while (pos < vlen && vpath[pos] == '/') {
            pos++;
        }
        if (pos >= vlen) {
            break;
        }
        size_t cs = pos;
        while (pos < vlen && vpath[pos] != '/') {
            pos++;
        }
        size_t cl = pos - cs;
        if (cl == 0U || (cl == 1U && vpath[cs] == '.') ||
            (cl == 2U && vpath[cs] == '.' && vpath[cs + 1U] == '.')) {
            raw_syscall(U_NR_close, cur_fd, 0, 0, 0, 0, 0);
            return -U_EINVAL;
        }
        if (cl >= 256U) {
            raw_syscall(U_NR_close, cur_fd, 0, 0, 0, 0, 0);
            return -U_ENAMETOOLONG;
        }
        char seg[256];
        u_memcpy(seg, vpath + cs, cl);
        seg[cl] = '\0';

        long next_fd = raw_syscall(U_NR_openat, cur_fd, (long)(uintptr_t)seg,
                                   U_O_RDONLY | U_O_DIRECTORY | VFS_O_NOFOLLOW | U_O_CLOEXEC,
                                   0, 0, 0);
        raw_syscall(U_NR_close, cur_fd, 0, 0, 0, 0, 0);
        if (next_fd < 0) {
            return next_fd;
        }
        cur_fd = next_fd;
    }
    return cur_fd;
}

static int ovl_join_upper(
    const char *vpath,
    size_t      vlen,
    char       *out,
    size_t      out_sz,
    size_t     *out_len
) {
    const vfs_cache_meta_t *meta = vfs_cache_meta();
    size_t ulen = (meta->ready && meta->upper_trim_len > 0U)
                  ? (size_t)meta->upper_trim_len
                  : vfs_trim_len(g_state.cfg.upper_dir);
    if (ulen == 0U) {
        return -U_ENOENT;
    }
    const char *tail = (vlen > 1U) ? vpath : "";
    size_t tail_len  = (vlen > 1U) ? vlen : 0U;
    return vfs_join_prefix_tail(g_state.cfg.upper_dir, ulen, tail, tail_len,
                                out, out_sz, out_len);
}

static int ovl_join_lower_idx(
    uint32_t    idx,
    const char *vpath,
    size_t      vlen,
    char       *out,
    size_t      out_sz,
    size_t     *out_len
) {
    if (idx >= ovl_lower_count()) {
        return -U_ENOENT;
    }
    const char *base = ovl_lower_path(idx);
    size_t rlen = ovl_lower_len(idx);
    if (!base || base[0] != '/' || rlen == 0U) {
        return -U_ENOENT;
    }
    const char *tail = (vlen > 1U) ? vpath : "";
    size_t tail_len  = (vlen > 1U) ? vlen : 0U;
    return vfs_join_prefix_tail(base, rlen, tail, tail_len,
                                out, out_sz, out_len);
}

static int ovl_join_lower(
    const char *vpath,
    size_t      vlen,
    char       *out,
    size_t      out_sz,
    size_t     *out_len
) {
    return ovl_join_lower_idx(0U, vpath, vlen, out, out_sz, out_len);
}

static long ovl_stat_in_lower(
    uint32_t       li,
    const char    *vpath,
    size_t         vlen,
    char          *tmp,
    size_t         tmp_sz,
    struct u_stat *st
) {
    int lfd = vfs_cache_get_lower_fd(li);
    if (lfd >= 0) {
        if (vlen <= 1U) {
            return raw_syscall(U_NR_newfstatat, (long)lfd, (long)(uintptr_t)".",
                               (long)(uintptr_t)st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
        }
        const char *rel = vpath + 1U;
        size_t rel_len  = vlen - 1U;
        while (rel_len > 0U && *rel == '/') {
            rel++;
            rel_len--;
        }
        if (rel_len == 0U) {
            return raw_syscall(U_NR_newfstatat, (long)lfd, (long)(uintptr_t)".",
                               (long)(uintptr_t)st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
        }
        if (vpath[vlen] == '\0') {
            return raw_syscall(U_NR_newfstatat, (long)lfd, (long)(uintptr_t)rel,
                               (long)(uintptr_t)st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
        }
        if (rel_len + 1U <= tmp_sz) {
            u_memcpy(tmp, rel, rel_len);
            tmp[rel_len] = '\0';
            return raw_syscall(U_NR_newfstatat, (long)lfd, (long)(uintptr_t)tmp,
                               (long)(uintptr_t)st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
        }
    }
    int je = ovl_join_lower_idx(li, vpath, vlen, tmp, tmp_sz, NULL);
    if (je < 0) {
        return (long)je;
    }
    return vfs_rel_newfstatat(tmp, st, U_AT_SYMLINK_NOFOLLOW);
}

static long ovl_stat_opq_in_lower(
    uint32_t       li,
    const char    *vpath,
    size_t         vlen,
    char          *tmp,
    size_t         tmp_sz,
    struct u_stat *st
) {
    static const char k_opq[] = ".wh..wh..opq";
    int lfd = vfs_cache_get_lower_fd(li);
    if (lfd >= 0) {
        if (vlen <= 1U) {
            return raw_syscall(U_NR_newfstatat, (long)lfd, (long)(uintptr_t)k_opq,
                               (long)(uintptr_t)st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
        }
        const char *rel = vpath + 1U;
        size_t rel_len  = vlen - 1U;
        while (rel_len > 0U && *rel == '/') {
            rel++;
            rel_len--;
        }
        if (rel_len == 0U) {
            return raw_syscall(U_NR_newfstatat, (long)lfd, (long)(uintptr_t)k_opq,
                               (long)(uintptr_t)st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
        }
        if (rel_len + 1U + sizeof(k_opq) <= tmp_sz) {
            u_memcpy(tmp, rel, rel_len);
            tmp[rel_len] = '/';
            u_memcpy(tmp + rel_len + 1U, k_opq, sizeof(k_opq));
            return raw_syscall(U_NR_newfstatat, (long)lfd, (long)(uintptr_t)tmp,
                               (long)(uintptr_t)st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
        }
        return -U_ENAMETOOLONG;
    }
    size_t llen = 0U;
    int je = ovl_join_lower_idx(li, vpath, vlen, tmp, tmp_sz, &llen);
    if (je < 0) {
        return (long)je;
    }
    if (llen + 1U + sizeof(k_opq) > tmp_sz) {
        return -U_ENAMETOOLONG;
    }
    if (!(llen == 1U && tmp[0] == '/')) {
        tmp[llen++] = '/';
    }
    u_memcpy(tmp + llen, k_opq, sizeof(k_opq));
    return vfs_rel_newfstatat(tmp, st, U_AT_SYMLINK_NOFOLLOW);
}

static long ovl_stat_wh_in_lower(
    uint32_t       li,
    const char    *parent_vpath,
    size_t         parent_len,
    const char    *comp,
    size_t         comp_len,
    char          *tmp,
    size_t         tmp_sz,
    struct u_stat *st
) {
    int lfd = vfs_cache_get_lower_fd(li);
    if (lfd >= 0) {
        const char *rel = (parent_len > 1U) ? (parent_vpath + 1U) : "";
        size_t rel_len  = (parent_len > 1U) ? (parent_len - 1U) : 0U;
        while (rel_len > 0U && *rel == '/') {
            rel++;
            rel_len--;
        }
        size_t sep = (rel_len > 0U) ? 1U : 0U;
        if (rel_len + sep + 4U + comp_len + 1U > tmp_sz) {
            return -U_ENAMETOOLONG;
        }
        size_t pos = 0U;
        if (rel_len > 0U) {
            u_memcpy(tmp, rel, rel_len);
            pos = rel_len;
            tmp[pos++] = '/';
        }
        u_memcpy(tmp + pos, ".wh.", 4U);
        pos += 4U;
        u_memcpy(tmp + pos, comp, comp_len);
        pos += comp_len;
        tmp[pos] = '\0';
        return raw_syscall(U_NR_newfstatat, (long)lfd, (long)(uintptr_t)tmp,
                           (long)(uintptr_t)st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
    }
    size_t pl = 0U;
    int je = ovl_join_lower_idx(li, parent_vpath, parent_len, tmp, tmp_sz, &pl);
    if (je < 0) {
        return (long)je;
    }
    size_t sep = (pl == 1U && tmp[0] == '/') ? 0U : 1U;
    if (pl + sep + 4U + comp_len + 1U > tmp_sz) {
        return -U_ENAMETOOLONG;
    }
    if (sep) {
        tmp[pl++] = '/';
    }
    u_memcpy(tmp + pl, ".wh.", 4U);
    pl += 4U;
    u_memcpy(tmp + pl, comp, comp_len);
    pl += comp_len;
    tmp[pl] = '\0';
    return vfs_rel_newfstatat(tmp, st, U_AT_SYMLINK_NOFOLLOW);
}

static int ovl_build_wh_in_dir(
    const char *dir_host,
    size_t      dir_len,
    const char *comp,
    size_t      comp_len,
    char       *out,
    size_t      out_sz
) {
    size_t sep = (dir_len == 1U && dir_host[0] == '/') ? 0U : 1U;
    size_t total = dir_len + sep + 4U + comp_len;
    if (total + 1U > out_sz) {
        return -U_ENAMETOOLONG;
    }
    u_memcpy(out, dir_host, dir_len);
    size_t pos = dir_len;
    if (sep) {
        out[pos++] = '/';
    }
    u_memcpy(out + pos, ".wh.", 4U);
    pos += 4U;
    u_memcpy(out + pos, comp, comp_len);
    pos += comp_len;
    out[pos] = '\0';
    return 0;
}

static int ovl_build_wh_for_vpath(
    const char *vpath,
    size_t      vlen,
    char       *out,
    size_t      out_sz
) {
    if (vlen <= 1U || vpath[0] != '/') {
        return -U_EINVAL;
    }
    size_t slash = vlen - 1U;
    while (slash > 0U && vpath[slash] != '/') {
        slash--;
    }
    const char *base = vpath + slash + 1U;
    size_t base_len  = vlen - slash - 1U;
    if (base_len == 0U) {
        return -U_EINVAL;
    }
    /* Whiteout filename ".wh.<base>" must not exceed POSIX NAME_MAX (255). */
    if (base_len > 251U) {
        return -U_ENAMETOOLONG;
    }
    const vfs_cache_meta_t *meta = vfs_cache_meta();
    size_t ulen = (meta->ready && meta->upper_trim_len > 0U)
                  ? (size_t)meta->upper_trim_len
                  : vfs_trim_len(g_state.cfg.upper_dir);
    size_t parent_tail_len = (slash == 0U) ? 0U : slash;
    size_t sep = (ulen == 1U && g_state.cfg.upper_dir[0] == '/' && parent_tail_len == 0U) ? 0U : 1U;
    size_t total = ulen + parent_tail_len + sep + 4U + base_len;
    if (total + 1U > out_sz) {
        return -U_ENAMETOOLONG;
    }
    size_t pos = 0U;
    if (ulen == 1U && g_state.cfg.upper_dir[0] == '/' && parent_tail_len > 0U) {
        u_memcpy(out, vpath, parent_tail_len);
        pos = parent_tail_len;
    } else {
        u_memcpy(out, g_state.cfg.upper_dir, ulen);
        pos = ulen;
        if (parent_tail_len > 0U) {
            u_memcpy(out + pos, vpath, parent_tail_len);
            pos += parent_tail_len;
        }
    }
    if (sep) {
        out[pos++] = '/';
    }
    u_memcpy(out + pos, ".wh.", 4U);
    pos += 4U;
    u_memcpy(out + pos, base, base_len);
    pos += base_len;
    out[pos] = '\0';
    return 0;
}

static int ovl_build_opq_for_dir(
    const char *dir_host,
    size_t      dir_len,
    char       *out,
    size_t      out_sz
) {
    static const char opq[] = ".wh..wh..opq";
    const size_t olen = sizeof(opq) - 1U;
    size_t sep = (dir_len == 1U && dir_host[0] == '/') ? 0U : 1U;
    if (dir_len + sep + olen + 1U > out_sz) {
        return -U_ENAMETOOLONG;
    }
    u_memcpy(out, dir_host, dir_len);
    size_t pos = dir_len;
    if (sep) {
        out[pos++] = '/';
    }
    u_memcpy(out + pos, opq, olen + 1U);
    return 0;
}

static int ovl_touch_marker(const char *host_path) {
    int  oflags = U_O_WRONLY | U_O_CREAT | U_O_NOFOLLOW | U_O_CLOEXEC;
    long fd     = vfs_rel_openat(host_path, oflags, 0600);
    if (fd == -U_EACCES && vfs_is_fakeroot_zero()) {
        fd = vfs_fakeroot_openat_retry(host_path, oflags, 0600);
    }
    if (fd >= 0) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return 0;
    }
    if (fd == -U_EEXIST) {
        return 0;
    }
    return (int)fd;
}

static __attribute__((noinline)) void vfs_overlay_clear_whiteout_for_upper(
    const char *upper_host
) {
    if (!upper_host || upper_host[0] != '/') {
        return;
    }
    size_t len = vfs_trim_len(upper_host);
    if (len <= 1U) {
        return;
    }
    size_t slash = len - 1U;
    while (slash > 0U && upper_host[slash] != '/') {
        slash--;
    }
    const char *base = upper_host + slash + 1U;
    size_t base_len  = len - slash - 1U;
    if (base_len == 0U || base_len > 251U || ovl_is_hidden_name(base)) {
        return;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return;
    }
    size_t parent_len = (slash == 0U) ? 1U : slash;
    if (ovl_build_wh_in_dir(upper_host, parent_len, base, base_len,
                            sc->path_a, sizeof(sc->path_a)) == 0) {
        long ur = vfs_rel_unlinkat(sc->path_a, 0);
        if (ur == -U_EACCES && vfs_is_fakeroot_zero()) {
            ur = vfs_fakeroot_retry_unlinkat(sc->path_a, 0);
        }
        if (ur == 0) {
            vfs_cache_invalidate_paths(0, 0);
        }
    }
    ulexec_release_scratch(sc);
}

static __attribute__((noinline)) void ovl_clear_whiteout_vpath(const char *vpath) {
    size_t vlen = vfs_trim_len(vpath);
    if (vlen <= 1U) {
        return;
    }
    size_t slash = vlen - 1U;
    while (slash > 0U && vpath[slash] != '/') {
        slash--;
    }
    size_t base_len = vlen - slash - 1U;
    if (base_len == 0U || base_len > 251U) {
        return;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return;
    }
    if (ovl_build_wh_for_vpath(vpath, vlen, sc->path_a, sizeof(sc->path_a)) == 0) {
        long ur = vfs_rel_unlinkat(sc->path_a, 0);
        if (ur == -U_EACCES && vfs_is_fakeroot_zero()) {
            ur = vfs_fakeroot_retry_unlinkat(sc->path_a, 0);
        }
        if (ur == 0) {
            vfs_cache_invalidate_paths(0, 0);
        }
    }
    ulexec_release_scratch(sc);
}

/*
 * Core OverlayFS lookup for normalized virtual path vpath[0..vlen).
 * Walks upper_dir ancestors checking `.wh.<comp>` whiteouts and `.wh..wh..opq`
 * opaque directory markers, then resolves upper hit vs visible lower hit.
 */
static __attribute__((noinline)) int ovl_lookup_vpath_ex(
    const char *vpath,
    size_t      vlen,
    ovl_loc_t  *out_loc,
    uint32_t   *out_mode,
    int        *out_ancestor_opaque,
    int        *out_self_opaque,
    uint32_t   *out_lower_idx,
    uint16_t   *out_anc_lower_mask,
    uint16_t   *out_self_lower_mask,
    int        *out_upper_alive
) {
    if (out_loc)             *out_loc             = OVL_NONE;
    if (out_mode)            *out_mode            = 0U;
    if (out_ancestor_opaque) *out_ancestor_opaque = 0;
    if (out_self_opaque)     *out_self_opaque     = 0;
    if (out_lower_idx)       *out_lower_idx       = 0U;
    if (out_anc_lower_mask)  *out_anc_lower_mask  = 0U;
    if (out_self_lower_mask) *out_self_lower_mask = 0U;
    if (out_upper_alive)     *out_upper_alive     = 0;

    if (!vpath || vlen == 0U || vpath[0] != '/') {
        return -U_ENOENT;
    }
    if (ovl_has_wh_component(vpath, vlen)) {
        if (out_loc) *out_loc = OVL_WHITEOUT;
        return -U_ENOENT;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    struct u_stat st;
    int ret = 0;

    /* Multi-layer OverlayFS (#7): component-by-component top-down descent
     * across upper > L0 > L1 > ... > L{N-1} enforcing mid-layer .wh.*,
     * mid-layer .wh..wh..opq, file-over-dir (-ENOTDIR), and dir-over-file. */
    if (ovl_is_multilayer()) {
        const vfs_cache_meta_t *meta = vfs_cache_meta();
        size_t ulen = (meta->ready && meta->upper_trim_len > 0U)
                      ? (size_t)meta->upper_trim_len
                      : vfs_trim_len(g_state.cfg.upper_dir);
        if (ulen == 0U || ulen >= sizeof(sc->path_a)) {
            ret = -U_ENOENT;
            goto out;
        }
        u_memcpy(sc->path_a, g_state.cfg.upper_dir, ulen);
        sc->path_a[ulen] = '\0';
        size_t cur_ulen = ulen;

        int rm_err = 0;
        uint16_t lmask = ovl_check_root_lower_mask(sc->path_b, sizeof(sc->path_b), &rm_err);
        if (rm_err < 0) {
            ret = rm_err;
            goto out;
        }

        if (vlen == 1U) {
            long rsr = vfs_rel_newfstatat(sc->path_a, &st, U_AT_SYMLINK_NOFOLLOW);
            if (rsr < 0 && rsr != -U_ENOENT && rsr != -U_ENOTDIR) {
                ret = (int)rsr;
                goto out;
            }
            if (out_anc_lower_mask)  *out_anc_lower_mask  = lmask;
            if (out_self_lower_mask) *out_self_lower_mask = lmask;
            if (out_ancestor_opaque) *out_ancestor_opaque = (lmask == 0U) ? 1 : 0;
            if (out_self_opaque)     *out_self_opaque     = (lmask == 0U) ? 1 : 0;
            if (rsr == 0) {
                if (out_loc)         *out_loc         = OVL_UPPER;
                if (out_mode)        *out_mode        = st.st_mode;
                if (out_upper_alive) *out_upper_alive = 1;
            } else if (lmask != 0U) {
                uint32_t li = 0U;
                while (((lmask >> li) & 1U) == 0U) li++;
                if (ovl_stat_in_lower(li, "/", 1U, sc->path_b, sizeof(sc->path_b), &st) == 0) {
                    if (out_loc)       *out_loc       = OVL_LOWER;
                    if (out_mode)      *out_mode      = st.st_mode;
                    if (out_lower_idx) *out_lower_idx = li;
                }
            }
            goto out;
        }

        int upper_alive = 1;
        size_t pos = 0U;
        while (pos < vlen) {
            while (pos < vlen && vpath[pos] == '/') {
                pos++;
            }
            if (pos >= vlen) {
                break;
            }
            size_t cs = pos;
            while (pos < vlen && vpath[pos] != '/') {
                pos++;
            }
            size_t clen = pos - cs;
            size_t prev_vlen = (cs <= 1U) ? 1U : (cs - 1U);
            size_t cur_vlen  = pos;
            size_t peek = pos;
            while (peek < vlen && vpath[peek] == '/') {
                peek++;
            }
            int has_more = (peek < vlen) ? 1 : 0;

            uint16_t prev_lmask     = lmask;
            uint16_t next_lmask     = 0U;
            int      next_ualive    = 0;
            int      found_dir      = 0;
            int      found_non_dir  = 0;
            int      whited_out     = 0;
            int      stop_lower     = 0;
            ovl_loc_t top_loc       = OVL_NONE;
            uint32_t  top_mode      = 0U;
            uint32_t  top_lidx      = 0U;

            if (upper_alive) {
                if (!(clen <= 255U && clen + 4U > 255U)) {
                    if (ovl_build_wh_in_dir(sc->path_a, cur_ulen, vpath + cs, clen,
                                            sc->path_b, sizeof(sc->path_b)) < 0) {
                        ret = -U_ENAMETOOLONG;
                        goto out;
                    }
                    long wh_sr = vfs_rel_newfstatat(sc->path_b, &st, U_AT_SYMLINK_NOFOLLOW);
                    if (wh_sr < 0 && wh_sr != -U_ENOENT && wh_sr != -U_ENOTDIR) {
                        ret = (int)wh_sr;
                        goto out;
                    }
                    if (wh_sr == 0) {
                        whited_out = 1;
                        stop_lower = 1;
                    }
                }
                if (!whited_out) {
                    size_t need = (cur_ulen == 1U && sc->path_a[0] == '/')
                                  ? (1U + clen) : (cur_ulen + 1U + clen);
                    if (need >= sizeof(sc->path_a)) {
                        ret = -U_ENAMETOOLONG;
                        goto out;
                    }
                    if (!(cur_ulen == 1U && sc->path_a[0] == '/')) {
                        sc->path_a[cur_ulen++] = '/';
                    }
                    u_memcpy(sc->path_a + cur_ulen, vpath + cs, clen);
                    cur_ulen += clen;
                    sc->path_a[cur_ulen] = '\0';

                    long sr = vfs_rel_newfstatat(sc->path_a, &st, U_AT_SYMLINK_NOFOLLOW);
                    if (sr < 0 && sr != -U_ENOENT && sr != -U_ENOTDIR) {
                        ret = (int)sr;
                        goto out;
                    }
                    if (sr == 0) {
                        top_loc  = OVL_UPPER;
                        top_mode = st.st_mode;
                        if ((st.st_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
                            found_dir   = 1;
                            next_ualive = 1;
                            if (lmask != 0U) {
                                int opq_err = 0;
                                int has_opq = ovl_dir_has_opq(sc->path_a, cur_ulen,
                                                              sc->path_b, sizeof(sc->path_b),
                                                              &opq_err);
                                if (opq_err < 0) {
                                    ret = opq_err;
                                    goto out;
                                }
                                if (has_opq) {
                                    stop_lower = 1;
                                }
                            }
                        } else {
                            found_non_dir = 1;
                            stop_lower    = 1;
                        }
                    }
                }
            }

            if (!stop_lower && lmask != 0U) {
                uint16_t m = lmask;
                while (m != 0U) {
                    uint32_t li = 0U;
                    while (((m >> li) & 1U) == 0U) {
                        li++;
                    }
                    m &= (uint16_t)~(1U << li);

                    long lsr = ovl_stat_in_lower(li, vpath, cur_vlen,
                                                 sc->path_b, sizeof(sc->path_b), &st);
                    if (lsr == 0) {
                        if ((st.st_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
                            if (!found_dir) {
                                found_dir = 1;
                                top_loc   = OVL_LOWER;
                                top_mode  = st.st_mode;
                                top_lidx  = li;
                            }
                            next_lmask |= (uint16_t)(1U << li);
                            if (m != 0U) {
                                struct u_stat ost;
                                if (ovl_stat_opq_in_lower(li, vpath, cur_vlen,
                                                          sc->path_b, sizeof(sc->path_b),
                                                          &ost) == 0) {
                                    break;
                                }
                            }
                        } else {
                            if (!found_dir) {
                                found_non_dir = 1;
                                top_loc       = OVL_LOWER;
                                top_mode      = st.st_mode;
                                top_lidx      = li;
                            }
                            break;
                        }
                    } else if (lsr == -U_ENOENT || lsr == -U_ENOTDIR ||
                               (upper_alive && lsr == -U_EACCES)) {
                        if (!(clen <= 255U && clen + 4U > 255U)) {
                            struct u_stat wst;
                            if (ovl_stat_wh_in_lower(li, vpath, prev_vlen, vpath + cs, clen,
                                                     sc->path_b, sizeof(sc->path_b), &wst) == 0) {
                                if (!found_dir) {
                                    whited_out = 1;
                                }
                                break;
                            }
                        }
                    } else {
                        ret = (int)lsr;
                        goto out;
                    }
                }
            }

            if (has_more) {
                if (found_non_dir) {
                    ret = -U_ENOTDIR;
                    goto out;
                }
                if (!found_dir) {
                    if (out_loc)             *out_loc             = whited_out ? OVL_WHITEOUT : OVL_NONE;
                    if (out_ancestor_opaque) *out_ancestor_opaque = 1;
                    if (out_self_opaque)     *out_self_opaque     = 1;
                    goto out;
                }
                upper_alive = next_ualive;
                lmask       = next_lmask;
                continue;
            }

            /* Final component */
            if (out_anc_lower_mask)  *out_anc_lower_mask  = prev_lmask;
            if (out_self_lower_mask) *out_self_lower_mask = next_lmask;
            if (out_ancestor_opaque) *out_ancestor_opaque = (prev_lmask == 0U) ? 1 : 0;
            if (out_self_opaque)     *out_self_opaque     = (next_lmask == 0U) ? 1 : 0;
            if (out_upper_alive)     *out_upper_alive     = next_ualive;
            if (whited_out && !found_dir && !found_non_dir) {
                if (out_loc) *out_loc = OVL_WHITEOUT;
            } else if (found_dir || found_non_dir) {
                if (out_loc)       *out_loc       = top_loc;
                if (out_mode)      *out_mode      = top_mode;
                if (out_lower_idx) *out_lower_idx = top_lidx;
            } else {
                if (out_loc) *out_loc = OVL_NONE;
            }
            goto out;
        }
        goto out;
    }

    int opaque = 0;
    int self_opaque = 0;
    int whited_out = 0;
    int found_upper = 0;
    uint32_t upper_mode = 0U;

    const vfs_cache_meta_t *meta = vfs_cache_meta();
    size_t ulen = (meta->ready && meta->upper_trim_len > 0U)
                  ? (size_t)meta->upper_trim_len
                  : vfs_trim_len(g_state.cfg.upper_dir);
    if (ulen == 0U || ulen >= sizeof(sc->path_a)) {
        ret = -U_ENOENT;
        goto out;
    }
    u_memcpy(sc->path_a, g_state.cfg.upper_dir, ulen);
    sc->path_a[ulen] = '\0';
    size_t cur_len = ulen;

    int ropq_err = 0;
    if (ovl_check_root_opq(sc->path_b, sizeof(sc->path_b), &ropq_err)) {
        opaque = 1;
    }
    if (ropq_err < 0) {
        ret = ropq_err;
        goto out;
    }

    int upper_parent_alive = 1;
    if (vlen == 1U) {
        long rsr = vfs_rel_newfstatat(sc->path_a, &st, U_AT_SYMLINK_NOFOLLOW);
        if (rsr < 0 && rsr != -U_ENOENT && rsr != -U_ENOTDIR) {
            ret = (int)rsr;
            goto out;
        }
        if (rsr == 0) {
            found_upper = 1;
            upper_mode  = st.st_mode;
            self_opaque = opaque;
        }
    } else {
        size_t pos = 0U;
        while (pos < vlen) {
            while (pos < vlen && vpath[pos] == '/') {
                pos++;
            }
            if (pos >= vlen) {
                break;
            }
            size_t cs = pos;
            while (pos < vlen && vpath[pos] != '/') {
                pos++;
            }
            size_t clen = pos - cs;
            size_t peek = pos;
            while (peek < vlen && vpath[peek] == '/') {
                peek++;
            }
            int has_more = (peek < vlen) ? 1 : 0;

            if (!(clen <= 255U && clen + 4U > 255U)) {
                if (ovl_build_wh_in_dir(sc->path_a, cur_len, vpath + cs, clen,
                                        sc->path_b, sizeof(sc->path_b)) < 0) {
                    ret = -U_ENAMETOOLONG;
                    goto out;
                }
                long wh_sr = vfs_rel_newfstatat(sc->path_b, &st, U_AT_SYMLINK_NOFOLLOW);
                if (wh_sr < 0 && wh_sr != -U_ENOENT && wh_sr != -U_ENOTDIR) {
                    ret = (int)wh_sr;
                    goto out;
                }
                if (wh_sr == 0) {
                    whited_out = 1;
                    break;
                }
            }

            size_t need = (cur_len == 1U && sc->path_a[0] == '/')
                          ? (1U + clen) : (cur_len + 1U + clen);
            if (need >= sizeof(sc->path_a)) {
                ret = -U_ENAMETOOLONG;
                goto out;
            }
            if (!(cur_len == 1U && sc->path_a[0] == '/')) {
                sc->path_a[cur_len++] = '/';
            }
            u_memcpy(sc->path_a + cur_len, vpath + cs, clen);
            cur_len += clen;
            sc->path_a[cur_len] = '\0';

            long sr = vfs_rel_newfstatat(sc->path_a, &st, U_AT_SYMLINK_NOFOLLOW);
            if (sr < 0 && sr != -U_ENOENT && sr != -U_ENOTDIR) {
                ret = (int)sr;
                goto out;
            }
            if (!has_more) {
                if (sr == 0) {
                    found_upper = 1;
                    upper_mode  = st.st_mode;
                    if (out_self_opaque && !opaque &&
                        (st.st_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
                        int opq_err = 0;
                        int has_opq = ovl_dir_has_opq(sc->path_a, cur_len,
                                                      sc->path_b, sizeof(sc->path_b), &opq_err);
                        if (opq_err < 0) {
                            ret = opq_err;
                            goto out;
                        }
                        if (has_opq) {
                            self_opaque = 1;
                        }
                    } else if ((st.st_mode & VFS_S_IFMT) != VFS_S_IFDIR) {
                        self_opaque = 1;
                    }
                }
                break;
            }

            /* Intermediate ancestor component */
            if (sr < 0) {
                /* Upper ancestor absent: no deeper upper entry/whiteout/opaque can exist. */
                upper_parent_alive = 0;
                break;
            }
            if ((st.st_mode & VFS_S_IFMT) != VFS_S_IFDIR) {
                opaque = 1;
                break;
            }
            int opq_err = 0;
            int has_opq = ovl_dir_has_opq(sc->path_a, cur_len,
                                          sc->path_b, sizeof(sc->path_b), &opq_err);
            if (opq_err < 0) {
                ret = opq_err;
                goto out;
            }
            if (has_opq) {
                opaque = 1;
            }
        }
    }

    if (out_ancestor_opaque) *out_ancestor_opaque = opaque;
    if (out_self_opaque)     *out_self_opaque     = (opaque || self_opaque) ? 1 : 0;
    if (out_anc_lower_mask)  *out_anc_lower_mask  = opaque ? 0U : 1U;
    if (out_self_lower_mask) *out_self_lower_mask = (opaque || self_opaque) ? 0U : 1U;

    if (whited_out) {
        if (out_loc) *out_loc = OVL_WHITEOUT;
        goto out;
    }
    if (found_upper) {
        if (out_loc)         *out_loc         = OVL_UPPER;
        if (out_mode)        *out_mode        = upper_mode;
        if (out_upper_alive) *out_upper_alive = ((upper_mode & VFS_S_IFMT) == VFS_S_IFDIR) ? 1 : 0;
        goto out;
    }
    if (!opaque) {
        int lje = ovl_join_lower(vpath, vlen, sc->path_b, sizeof(sc->path_b), NULL);
        if (lje < 0) {
            ret = lje;
            goto out;
        }
        long lsr = vfs_rel_newfstatat(sc->path_b, &st, U_AT_SYMLINK_NOFOLLOW);
        if (lsr < 0 && lsr != -U_ENOENT && lsr != -U_ENOTDIR &&
            !(upper_parent_alive && lsr == -U_EACCES)) {
            ret = (int)lsr;
            goto out;
        }
        if (lsr == 0) {
            if (out_loc)       *out_loc       = OVL_LOWER;
            if (out_mode)      *out_mode      = st.st_mode;
            if (out_lower_idx) *out_lower_idx = 0U;
            goto out;
        }
    }
    if (out_loc) *out_loc = OVL_NONE;

out:
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) int ovl_lookup_vpath(
    const char *vpath,
    size_t      vlen,
    ovl_loc_t  *out_loc,
    uint32_t   *out_mode,
    int        *out_ancestor_opaque,
    int        *out_self_opaque
) {
    return ovl_lookup_vpath_ex(vpath, vlen, out_loc, out_mode,
                               out_ancestor_opaque, out_self_opaque,
                               NULL, NULL, NULL, NULL);
}

/* Return 1 if vpath exists in ANY eligible lower layer in anc_lmask (stopping on mid-layer whiteout). */
static __attribute__((noinline)) int ovl_any_lower_exists_mask(
    const char *vpath,
    size_t      vlen,
    uint16_t    anc_lmask,
    int        *out_is_dir
) {
    if (out_is_dir) {
        *out_is_dir = 0;
    }
    if (anc_lmask == 0U || !vpath || vlen <= 1U) {
        return 0;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return 0;
    }
    size_t slash = vlen - 1U;
    while (slash > 0U && vpath[slash] != '/') {
        slash--;
    }
    size_t parent_len = (slash == 0U) ? 1U : slash;
    const char *base  = vpath + slash + 1U;
    size_t base_len   = vlen - slash - 1U;

    int found = 0;
    uint16_t m = anc_lmask;
    while (m != 0U) {
        uint32_t li = 0U;
        while (((m >> li) & 1U) == 0U) {
            li++;
        }
        m &= (uint16_t)~(1U << li);

        struct u_stat lst;
        if (ovl_stat_in_lower(li, vpath, vlen, sc->path_a, sizeof(sc->path_a), &lst) == 0) {
            found = 1;
            if (out_is_dir) {
                *out_is_dir = ((lst.st_mode & VFS_S_IFMT) == VFS_S_IFDIR) ? 1 : 0;
            }
            break;
        }
        if (m != 0U && base_len > 0U && !(base_len <= 255U && base_len + 4U > 255U)) {
            struct u_stat wst;
            if (ovl_stat_wh_in_lower(li, vpath, parent_len, base, base_len,
                                     sc->path_a, sizeof(sc->path_a), &wst) == 0) {
                break;
            }
        }
    }
    ulexec_release_scratch(sc);
    return found;
}

static __attribute__((noinline)) int vfs_overlay_map_vpath(
    const char *vpath,
    size_t      vlen,
    char       *out_host,
    size_t      out_host_sz,
    size_t     *out_host_len,
    uint32_t   *out_mode
) {
    ovl_loc_t loc = OVL_NONE;
    uint32_t  mode = 0U;
    uint32_t  lidx = 0U;
    int err = ovl_lookup_vpath_ex(vpath, vlen, &loc, &mode, NULL, NULL,
                                  &lidx, NULL, NULL, NULL);
    if (err < 0) {
        return err;
    }
    if (out_mode) {
        *out_mode = mode;
    }
    if (loc == OVL_LOWER) {
        return ovl_join_lower_idx(lidx, vpath, vlen, out_host, out_host_sz, out_host_len);
    }
    return ovl_join_upper(vpath, vlen, out_host, out_host_sz, out_host_len);
}

/*
 * Ensure all parent directories of vpath exist in upper_dir, copying modes
 * from lowerdir when present. Fails with -ENOENT if a parent does not exist
 * in the merged overlay view, or -ENOTDIR if a parent is not a directory.
 */
static __attribute__((noinline)) int ovl_ensure_parent_dirs(const char *vpath) {
    size_t vlen = vfs_trim_len(vpath);
    if (vlen <= 1U) {
        return 0;
    }
    size_t last_slash = vlen - 1U;
    while (last_slash > 0U && vpath[last_slash] != '/') {
        last_slash--;
    }
    if (last_slash == 0U) {
        return 0;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    int ret = 0;
    size_t pos = 0U;
    while (pos < last_slash) {
        while (pos < last_slash && vpath[pos] == '/') {
            pos++;
        }
        if (pos >= last_slash) {
            break;
        }
        while (pos < last_slash && vpath[pos] != '/') {
            pos++;
        }
        if (pos >= sizeof(sc->path_a)) {
            ret = -U_ENAMETOOLONG;
            break;
        }
        u_memcpy(sc->path_a, vpath, pos);
        sc->path_a[pos] = '\0';

        ovl_loc_t loc = OVL_NONE;
        uint32_t  pmode = 0U;
        ret = ovl_lookup_vpath(sc->path_a, pos, &loc, &pmode, NULL, NULL);
        if (ret < 0) {
            break;
        }
        if (loc == OVL_NONE || loc == OVL_WHITEOUT) {
            ret = -U_ENOENT;
            break;
        }
        if ((pmode & VFS_S_IFMT) != VFS_S_IFDIR) {
            ret = -U_ENOTDIR;
            break;
        }
        if (loc == OVL_LOWER) {
            ret = ovl_join_upper(sc->path_a, pos, sc->path_b, sizeof(sc->path_b), NULL);
            if (ret < 0) {
                break;
            }
            uint32_t mk_mode = (pmode & 0777U) | 0700U;
            long mr = vfs_rel_mkdirat(sc->path_b, (long)mk_mode);
            if (mr == -U_EACCES && vfs_is_fakeroot_zero()) {
                mr = vfs_fakeroot_retry_mkdirat(sc->path_b, (long)mk_mode);
            }
            if (mr == 0) {
                vfs_cache_invalidate_paths(0, 0);
            }
            if (mr < 0 && mr != -U_EEXIST) {
                ret = (int)mr;
                break;
            }
        }
    }

    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) int vfs_overlay_prepare_create(
    const char *vpath,
    int         has_trailing_slash,
    char       *out_upper,
    size_t      out_upper_sz
) {
    size_t vlen = vfs_trim_len(vpath);
    ovl_loc_t loc = OVL_NONE;
    int err = ovl_lookup_vpath(vpath, vlen, &loc, NULL, NULL, NULL);
    if (err < 0) {
        return err;
    }
    if (loc == OVL_UPPER || loc == OVL_LOWER) {
        return -U_EEXIST;
    }
    if (has_trailing_slash) {
        return -U_ENOENT;
    }
    err = ovl_ensure_parent_dirs(vpath);
    if (err < 0) {
        return err;
    }
    return ovl_join_upper(vpath, vlen, out_upper, out_upper_sz, NULL);
}

/* Prepare AF_UNIX bind() path in OverlayFS mode. */
int vfs_overlay_prepare_unix_bind(
    const char *vpath,
    char       *out_upper,
    size_t      out_upper_sz
) {
    if (!vpath || vpath[0] != '/') {
        return -U_EINVAL;
    }
    size_t raw_len = u_strlen(vpath);
    size_t vlen = vfs_trim_len(vpath);
    int has_trailing_slash = (vlen > 1U && raw_len > 1U && vpath[raw_len - 1U] == '/') ? 1 : 0;
    ovl_loc_t loc = OVL_NONE;
    int err = ovl_lookup_vpath(vpath, vlen, &loc, NULL, NULL, NULL);
    if (err < 0) {
        return err;
    }
    if (loc == OVL_UPPER || loc == OVL_LOWER) {
        return -98 /* -EADDRINUSE */;
    }
    if (has_trailing_slash) {
        return -U_ENOENT;
    }
    err = ovl_ensure_parent_dirs(vpath);
    if (err < 0) {
        return err;
    }
    return ovl_join_upper(vpath, vlen, out_upper, out_upper_sz, NULL);
}

void vfs_overlay_clear_whiteout(const char *vpath) {
    if (vfs_overlay_active() && vpath && vpath[0] == '/') {
        ovl_clear_whiteout_vpath(vpath);
    }
}

/*
 * Copy a single file, symlink, or directory from lowerdir to upper_dir.
 * Never modifies lowerdir. For regular files, writes atomically via a temp
 * file in upper_dir's parent directory + renameat and preserves file mode.
 */
static __attribute__((noinline)) int ovl_copy_up_single(
    const char *vpath,
    int         truncate_only,
    char       *out_upper,
    size_t      out_upper_sz
) {
    size_t vlen = vfs_trim_len(vpath);
    ovl_loc_t loc = OVL_NONE;
    uint32_t  mode = 0U;
    uint32_t  lidx = 0U;
    int err = ovl_lookup_vpath_ex(vpath, vlen, &loc, &mode, NULL, NULL,
                                  &lidx, NULL, NULL, NULL);
    if (err < 0) {
        return err;
    }
    if (loc == OVL_UPPER) {
        if (out_upper && out_upper_sz > 0U) {
            return ovl_join_upper(vpath, vlen, out_upper, out_upper_sz, NULL);
        }
        return 0;
    }
    if (loc != OVL_LOWER) {
        return -U_ENOENT;
    }

    err = ovl_ensure_parent_dirs(vpath);
    if (err < 0) {
        return err;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    int ret = 0;
    char *lower_path = sc->path_a;
    char *upper_path = sc->path_b;
    char *tmp_path   = sc->path_c;

    ret = ovl_join_lower_idx(lidx, vpath, vlen, lower_path, sizeof(sc->path_a), NULL);
    if (ret < 0) {
        goto out;
    }
    size_t uhost_len = 0;
    ret = ovl_join_upper(vpath, vlen, upper_path, sizeof(sc->path_b), &uhost_len);
    if (ret < 0) {
        goto out;
    }

    struct u_stat st;
    long sr = vfs_rel_newfstatat(lower_path, &st, U_AT_SYMLINK_NOFOLLOW);
    if (sr < 0) {
        ret = (int)sr;
        goto out;
    }

    int fake_root_0 = vfs_is_fakeroot_zero();
    uint32_t ftype = st.st_mode & VFS_S_IFMT;
    if (ftype == VFS_S_IFDIR) {
        uint32_t dmode = (st.st_mode & 0777U) | 0700U;
        long mr = vfs_rel_mkdirat(upper_path, (long)dmode);
        if (mr == -U_EACCES && fake_root_0) {
            mr = vfs_fakeroot_retry_mkdirat(upper_path, (long)dmode);
        }
        if (mr < 0 && mr != -U_EEXIST) {
            ret = (int)mr;
            goto out;
        }
    } else if (ftype == VFS_S_IFLNK) {
        long n = vfs_rel_readlinkat(lower_path, sc->misc, sizeof(sc->misc) - 1U);
        if (n < 0) {
            ret = (int)n;
            goto out;
        }
        sc->misc[n] = '\0';
        long lr = raw_syscall(U_NR_symlinkat, (long)(uintptr_t)sc->misc, U_AT_FDCWD,
                              (long)(uintptr_t)upper_path, 0, 0, 0);
        if (lr == -U_EACCES && fake_root_0) {
            lr = vfs_fakeroot_retry_symlinkat(sc->misc, upper_path);
        }
        if (lr < 0 && lr != -U_EEXIST) {
            ret = (int)lr;
            goto out;
        }
    } else if (ftype == VFS_S_IFREG) {
        size_t slash = uhost_len;
        while (slash > 0U && upper_path[slash - 1U] != '/') {
            slash--;
        }
        size_t pdir_len = (slash > 1U) ? (slash - 1U) : 1U;
        long pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
        uint32_t seq = u_atomic_inc_u32(&g_ovl_tmp_seq);

        long dst_fd = -U_EEXIST;
        for (uint32_t attempt = 0U; attempt < 8U; attempt++) {
            char pbuf[16];
            char sbuf[16];
            u_fmt_int((int)pid, pbuf, sizeof(pbuf));
            u_fmt_uint(seq + attempt, sbuf, sizeof(sbuf));
            size_t pl = u_strlen(pbuf);
            size_t sl = u_strlen(sbuf);
            size_t sep = (pdir_len == 1U && upper_path[0] == '/') ? 0U : 1U;
            if (pdir_len + sep + 11U + pl + 1U + sl + 1U > sizeof(sc->path_c)) {
                ret = -U_ENAMETOOLONG;
                goto out;
            }
            size_t pos = 0U;
            u_memcpy(tmp_path, upper_path, pdir_len);
            pos = pdir_len;
            if (sep) tmp_path[pos++] = '/';
            u_memcpy(tmp_path + pos, ".tdovl_tmp_", 11U);
            pos += 11U;
            u_memcpy(tmp_path + pos, pbuf, pl);
            pos += pl;
            tmp_path[pos++] = '_';
            u_memcpy(tmp_path + pos, sbuf, sl + 1U);

            int toflags = U_O_WRONLY | U_O_CREAT | VFS_O_EXCL | VFS_O_NOFOLLOW | U_O_CLOEXEC;
            dst_fd = vfs_rel_openat(tmp_path, toflags, 0600);
            if (dst_fd == -U_EACCES && fake_root_0) {
                dst_fd = vfs_fakeroot_openat_retry(tmp_path, toflags, 0600);
            }
            if (dst_fd >= 0 || dst_fd != -U_EEXIST) {
                break;
            }
        }
        if (dst_fd < 0) {
            ret = (int)dst_fd;
            goto out;
        }

        long cp_err = 0;
        if (!truncate_only) {
            long src_fd = vfs_rel_openat(lower_path,
                                         U_O_RDONLY | VFS_O_NOFOLLOW | U_O_CLOEXEC, 0);
            if (src_fd < 0) {
                cp_err = src_fd;
            } else {
                for (;;) {
                    long nr = raw_syscall(U_NR_read, src_fd, (long)(uintptr_t)sc->misc,
                                          (long)sizeof(sc->misc), 0, 0, 0);
                    if (nr == -VFS_EINTR) {
                        continue;
                    }
                    if (nr < 0) {
                        cp_err = nr;
                        break;
                    }
                    if (nr == 0) {
                        break;
                    }
                    cp_err = vfs_write_all((int)dst_fd, sc->misc, (size_t)nr);
                    if (cp_err < 0) {
                        break;
                    }
                }
                raw_syscall(U_NR_close, src_fd, 0, 0, 0, 0, 0);
            }
        }

        if (cp_err < 0) {
            raw_syscall(U_NR_close, dst_fd, 0, 0, 0, 0, 0);
            long ur = vfs_rel_unlinkat(tmp_path, 0);
            if (ur == -U_EACCES && fake_root_0) {
                (void)vfs_fakeroot_retry_unlinkat(tmp_path, 0);
            }
            ret = (int)cp_err;
            goto out;
        }

        raw_syscall(U_NR_fchmod, dst_fd, (long)(st.st_mode & 0777U), 0, 0, 0, 0);
        raw_syscall(U_NR_close, dst_fd, 0, 0, 0, 0, 0);

        /* Publish temp copy-up atomically with RENAME_NOREPLACE so concurrent
         * writers never overwrite an already-modified upper file with stale lower data. */
        long rr = raw_syscall(U_NR_renameat2, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                              U_AT_FDCWD, (long)(uintptr_t)upper_path,
                              (long)U_RENAME_NOREPLACE, 0);
        if (rr == -U_EACCES && fake_root_0) {
            rr = vfs_fakeroot_retry_renameat(tmp_path, upper_path, U_RENAME_NOREPLACE);
        }
        if (rr == -U_ENOSYS || rr == -U_EINVAL) {
            struct u_stat ust;
            if (vfs_rel_newfstatat(upper_path, &ust, U_AT_SYMLINK_NOFOLLOW) == 0) {
                rr = -U_EEXIST;
            } else {
                rr = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                                 U_AT_FDCWD, (long)(uintptr_t)upper_path, 0, 0);
                if (rr == -U_EACCES && fake_root_0) {
                    rr = vfs_fakeroot_retry_renameat(tmp_path, upper_path, 0U);
                }
            }
        }
        if (rr == -U_EEXIST) {
            long ur = vfs_rel_unlinkat(tmp_path, 0);
            if (ur == -U_EACCES && fake_root_0) {
                (void)vfs_fakeroot_retry_unlinkat(tmp_path, 0);
            }
        } else if (rr < 0) {
            long ur = vfs_rel_unlinkat(tmp_path, 0);
            if (ur == -U_EACCES && fake_root_0) {
                (void)vfs_fakeroot_retry_unlinkat(tmp_path, 0);
            }
            ret = (int)rr;
            goto out;
        }
    } else {
        long mr = raw_syscall(U_NR_mknodat, U_AT_FDCWD, (long)(uintptr_t)upper_path,
                              (long)st.st_mode, (long)st.st_rdev, 0, 0);
        if (mr == -U_EACCES && fake_root_0) {
            mr = vfs_fakeroot_retry_mknodat(upper_path, (long)st.st_mode, (long)st.st_rdev);
        }
        if (mr < 0 && mr != -U_EEXIST) {
            ret = (int)mr;
            goto out;
        }
    }

    if (out_upper && out_upper_sz > 0U) {
        if (uhost_len + 1U > out_upper_sz) {
            ret = -U_ENAMETOOLONG;
            goto out;
        }
        u_memcpy(out_upper, upper_path, uhost_len + 1U);
    }
    vfs_cache_invalidate_paths((ftype == VFS_S_IFDIR) ? 1 : 0, 0);
    ret = 0;

out:
    ulexec_release_scratch(sc);
    return ret;
}

int vfs_overlay_copy_up_if_lower(
    const char *vpath,
    int         truncate_only,
    char       *out_host,
    size_t      out_host_sz
) {
    if (!vfs_is_overlay_vpath(vpath)) {
        return 0;
    }
    size_t vlen = vfs_trim_len(vpath);
    ovl_loc_t loc = OVL_NONE;
    uint32_t  mode = 0U;
    uint32_t  lidx = 0U;
    int err = ovl_lookup_vpath_ex(vpath, vlen, &loc, &mode, NULL, NULL,
                                  &lidx, NULL, NULL, NULL);
    if (err < 0) {
        return err;
    }
    if (loc == OVL_LOWER) {
        if (truncate_only) {
            /* Validate type & write permission BEFORE creating an empty upper copy! */
            uint32_t ft = mode & VFS_S_IFMT;
            if (ft == VFS_S_IFDIR) {
                return -U_EISDIR;
            }
            if (ft != VFS_S_IFREG) {
                truncate_only = 0;
            } else if (!vfs_is_fakeroot_zero()) {
                ulexec_scratch_t *sc = ulexec_acquire_scratch();
                if (!sc) {
                    return -U_ENOMEM;
                }
                int je = ovl_join_lower_idx(lidx, vpath, vlen, sc->path_a, sizeof(sc->path_a), NULL);
                long acc = (je < 0) ? (long)je
                           : vfs_rel_faccessat(sc->path_a, 2L /* W_OK */);
                ulexec_release_scratch(sc);
                if (acc < 0) {
                    return (int)acc;
                }
            }
        }
        return ovl_copy_up_single(vpath, truncate_only, out_host, out_host_sz);
    }
    if (loc == OVL_UPPER && out_host && out_host_sz > 0U) {
        return ovl_join_upper(vpath, vlen, out_host, out_host_sz, NULL);
    }
    return 0;
}

int vfs_overlay_copy_up_fd(
    int         fd,
    int         allow_fdcwd,
    int         truncate_only,
    char       *out_upper,
    size_t      out_upper_sz
) {
    if (!vfs_overlay_active()) {
        return 0;
    }
    if (fd < 0 && !(allow_fdcwd && fd == U_AT_FDCWD)) {
        return 0;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    const char *link_path;
    char fd_path[48];
    if (fd == U_AT_FDCWD) {
        link_path = "/proc/self/cwd";
    } else {
        u_memcpy(fd_path, "/proc/self/fd/", 14U);
        u_fmt_int(fd, fd_path + 14, sizeof(fd_path) - 14U);
        link_path = fd_path;
    }

    int ret = 0;
    long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)link_path,
                         (long)(uintptr_t)sc->path_a, (long)(sizeof(sc->path_a) - 1U), 0, 0);
    if (n == -U_ENAMETOOLONG || n >= (long)(sizeof(sc->path_a) - 1U)) {
        /* Fail closed on truncated /proc/self/fd link instead of mutating lowerdir! */
        ret = -U_ENAMETOOLONG;
        goto out;
    }
    if (n <= 0 || sc->path_a[0] != '/') {
        goto out;
    }
    sc->path_a[n] = '\0';

    /* Only copy up if the fd currently points into lowerdir (rootfs), NOT upper_dir. */
    if (!vfs_is_overlay_lower_host_path(sc->path_a)) {
        goto out;
    }

    if (vfs_host_to_virtual(sc->path_a, sc->path_b, sizeof(sc->path_b)) != 0 ||
        !vfs_is_overlay_vpath(sc->path_b)) {
        /* Lowerdir path could not map cleanly to an overlay vpath -> fail closed! */
        ret = -U_EROFS;
        goto out;
    }

    int cu = ovl_copy_up_single(sc->path_b, truncate_only, out_upper, out_upper_sz);
    ret = (cu < 0) ? cu : 1;

out:
    ulexec_release_scratch(sc);
    return ret;
}

static void ovl_fill_dir_slot(
    int                  slot,
    int                  dir_fd,
    const struct u_stat *st,
    const char          *vpath
) {
    ovl_dir_slot_t *s = ovl_slot_ptr(slot);
    if (!s) {
        return;
    }
    s->in_use       = 0;
    s->dir_fd       = dir_fd;
    s->merged_fd    = -1;
    s->eof_returned = 0U;
    s->st_dev       = st->st_dev;
    s->st_ino       = st->st_ino;
    s->pos          = 0;
    s->size         = 0;
    char *vp = ovl_slot_vpath(slot);
    if (vp) {
        u_strcpy_safe(vp, OVL_DIR_VPATH_CAP, vpath);
    }
    s->in_use       = 1;
}

/* Lockless batched reaping of closed/reused dir_fds or EOF-completed merged_fds
 * within [band_lo, band_hi] without ever holding g_ovl_dir_lock across fstat(). */
static int ovl_reap_band_mfds_unlocked(int band_lo, int band_hi, int skip_slot) {
    ovl_mfd_reap_fork_unlocked();
    struct {
        int      in_use;
        int      dir_fd;
        uint64_t dev;
        uint64_t ino;
    } snap[16];
    uint8_t stale[16];
    int freed_in_band = 0;
    uint64_t saved_mask;

    for (int base = 0; ; base += 16) {
        int cnt = 0;
        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        int cap = g_ovl_dir_cap;
        if (base >= cap) {
            u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
            break;
        }
        cnt = cap - base;
        if (cnt > 16) cnt = 16;
        for (int k = 0; k < cnt; k++) {
            int idx = base + k;
            ovl_dir_slot_t *s = (idx != skip_slot) ? ovl_slot_ptr(idx) : NULL;
            snap[k].in_use = s ? s->in_use : 0;
            snap[k].dir_fd = s ? s->dir_fd : -1;
            snap[k].dev    = s ? s->st_dev : 0ULL;
            snap[k].ino    = s ? s->st_ino : 0ULL;
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

        int any_stale = 0;
        for (int k = 0; k < cnt; k++) {
            stale[k] = 0U;
            if (!snap[k].in_use) {
                continue;
            }
            struct u_stat cst;
            if (raw_syscall(U_NR_fstat, snap[k].dir_fd,
                            (long)(uintptr_t)&cst, 0, 0, 0, 0) < 0 ||
                cst.st_dev != snap[k].dev ||
                cst.st_ino != snap[k].ino) {
                stale[k] = 1U;
                any_stale = 1;
            }
        }
        if (!any_stale) {
            continue;
        }

        int to_close[16];
        int n_close = 0;
        int changed = 0;
        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        for (int k = 0; k < cnt; k++) {
            if (!stale[k]) continue;
            int idx = base + k;
            if (idx == skip_slot) continue;
            ovl_dir_slot_t *s = ovl_slot_ptr(idx);
            if (s && s->in_use && s->dir_fd == snap[k].dir_fd &&
                s->st_dev == snap[k].dev && s->st_ino == snap[k].ino) {
                if (s->merged_fd >= 0) {
                    int retire_fd = ovl_mfd_retire_locked(s->merged_fd);
                    if (retire_fd >= 0 && n_close < 16) {
                        to_close[n_close++] = retire_fd;
                    }
                }
                s->in_use    = 0;
                s->merged_fd = -1;
                changed = 1;
            }
        }
        if (changed) {
            ovl_recount_dirs_locked();
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

        for (int k = 0; k < n_close; k++) {
            if (to_close[k] >= band_lo && to_close[k] <= band_hi) {
                freed_in_band = 1;
            }
            raw_syscall(U_NR_close, to_close[k], 0, 0, 0, 0, 0);
        }
        if (freed_in_band) {
            return 1;
        }
    }

    int to_close[64];
    int n_close = 0;
    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    int cap = g_ovl_dir_cap;
    for (int i = 0; i < cap && n_close < 64; i++) {
        if (i == skip_slot) continue;
        ovl_dir_slot_t *s = ovl_slot_ptr(i);
        if (!s || !s->in_use) continue;
        int mfd = s->merged_fd;
        if (mfd >= band_lo && mfd <= band_hi && s->pos >= s->size &&
            !ovl_mfd_is_pinned_locked(mfd)) {
            to_close[n_close++] = mfd;
            s->merged_fd = -1;
        }
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

    for (int k = 0; k < n_close; k++) {
        freed_in_band = 1;
        raw_syscall(U_NR_close, to_close[k], 0, 0, 0, 0, 0);
    }
    return freed_in_band;
}

static int ovl_try_dup_to_band(int fd, long dup_cmd, int band_base, int skip_slot) {
    long hfd = raw_syscall(U_NR_fcntl, (long)fd, dup_cmd, (long)band_base, 0, 0, 0);
    if (hfd > (long)OVL_FD_BAND_END) {
        raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
        int freed_band = ovl_reap_band_mfds_unlocked(band_base, OVL_FD_BAND_END, skip_slot);
        hfd = freed_band
              ? raw_syscall(U_NR_fcntl, (long)fd, dup_cmd, (long)band_base, 0, 0, 0)
              : -1L;
    }
    if (hfd >= (long)band_base && hfd <= (long)OVL_FD_BAND_END) {
        return (int)hfd;
    }
    if (hfd >= 0) {
        raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
    }
    return -1;
}

/* Reap closed or reused untrapped OverlayFS dir slots (e.g. from low-FD dup2/dup3
 * where close() bypasses the seccomp FD trap band) so backing merged_fds cannot leak. */
static __attribute__((noinline)) void ovl_reap_stale_untrapped_dirs(void) {
    if (u_atomic_load32_acq(&g_ovl_untrapped_dir_count) == 0U) {
        return;
    }
    struct {
        int      slot;
        int      dir_fd;
        uint64_t dev;
        uint64_t ino;
    } snap[16];
    uint8_t stale[16];
    int band_lo = OVL_DIR_FD_BASE;
    int band_hi = OVL_FD_BAND_END;
    uint64_t saved_mask;

    int scan = 0;
    for (;;) {
        int cnt = 0;
        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        int cap = g_ovl_dir_cap;
        while (scan < cap && cnt < 16) {
            ovl_dir_slot_t *s = ovl_slot_ptr(scan);
            if (s && s->in_use && (s->dir_fd < band_lo || s->dir_fd > band_hi)) {
                snap[cnt].slot   = scan;
                snap[cnt].dir_fd = s->dir_fd;
                snap[cnt].dev    = s->st_dev;
                snap[cnt].ino    = s->st_ino;
                cnt++;
            }
            scan++;
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

        if (cnt == 0) {
            break;
        }

        int any_stale = 0;
        for (int k = 0; k < cnt; k++) {
            stale[k] = 0U;
            if (raw_syscall(U_NR_fcntl, (long)snap[k].dir_fd, U_F_GETFD, 0, 0, 0, 0) < 0) {
                stale[k] = 1U;
                any_stale = 1;
                continue;
            }
            struct u_stat cst;
            if (raw_syscall(U_NR_fstat, (long)snap[k].dir_fd,
                            (long)(uintptr_t)&cst, 0, 0, 0, 0) < 0 ||
                cst.st_dev != snap[k].dev ||
                cst.st_ino != snap[k].ino) {
                stale[k] = 1U;
                any_stale = 1;
            }
        }
        if (!any_stale) {
            continue;
        }

        int to_close[16];
        int n_close = 0;
        int changed = 0;
        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        for (int k = 0; k < cnt; k++) {
            if (!stale[k]) continue;
            ovl_dir_slot_t *s = ovl_slot_ptr(snap[k].slot);
            if (s && s->in_use && s->dir_fd == snap[k].dir_fd &&
                s->st_dev == snap[k].dev && s->st_ino == snap[k].ino) {
                if (s->merged_fd >= 0) {
                    int rfd = ovl_mfd_retire_locked(s->merged_fd);
                    if (rfd >= 0 && n_close < 16) {
                        to_close[n_close++] = rfd;
                    }
                }
                s->in_use    = 0;
                s->merged_fd = -1;
                changed = 1;
            }
        }
        if (changed) {
            ovl_recount_dirs_locked();
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

        for (int k = 0; k < n_close; k++) {
            raw_syscall(U_NR_close, to_close[k], 0, 0, 0, 0, 0);
        }
    }
}

static __attribute__((noinline)) int ovl_dir_track_fd(
    int         dir_fd,
    const char *vpath,
    int         oflags,
    int         relocate
) {
    if (dir_fd < 0 || !vpath || vpath[0] != '/') {
        return dir_fd;
    }
    if (g_state.virt_nofile_active &&
        !(dir_fd >= OVL_DIR_FD_BASE && dir_fd <= OVL_FD_BAND_END) &&
        (uint64_t)dir_fd >= g_state.virt_nofile_cur) {
        raw_syscall(U_NR_close, (long)dir_fd, 0, 0, 0, 0, 0);
        return -U_EMFILE;
    }
    ovl_mfd_reap_fork_unlocked();
    ovl_reap_stale_untrapped_dirs();
    struct u_stat st;
    if (raw_syscall(U_NR_fstat, dir_fd, (long)(uintptr_t)&st, 0, 0, 0, 0) < 0) {
        return dir_fd;
    }
    if ((st.st_mode & VFS_S_IFMT) != VFS_S_IFDIR) {
        return dir_fd;
    }
    if (relocate && (dir_fd < OVL_DIR_FD_BASE || dir_fd > OVL_FD_BAND_END)) {
        long dup_cmd = (oflags & U_O_CLOEXEC) ? U_F_DUPFD_CLOEXEC : U_F_DUPFD;
        int hfd = ovl_try_dup_to_band(dir_fd, dup_cmd, OVL_DIR_FD_BASE, -1);
        if (hfd >= 0) {
            raw_syscall(U_NR_close, (long)dir_fd, 0, 0, 0, 0, 0);
            dir_fd = hfd;
        }
    }
    if (!ovl_ensure_vpath_table()) {
        return dir_fd;
    }

    int old_mfd = -1;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    int cap = g_ovl_dir_cap;
    int slot = -1;
    for (int i = 0; i < cap; i++) {
        ovl_dir_slot_t *s = ovl_slot_ptr(i);
        if (!s) continue;
        if (s->in_use && s->dir_fd == dir_fd) {
            slot = i;
            old_mfd = ovl_mfd_retire_locked(s->merged_fd);
            break;
        }
        if (slot < 0 && !s->in_use) {
            slot = i;
        }
    }
    if (slot >= 0) {
        ovl_fill_dir_slot(slot, dir_fd, &st, vpath);
        ovl_recount_dirs_locked();
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
        if (old_mfd >= 0) {
            raw_syscall(U_NR_close, old_mfd, 0, 0, 0, 0, 0);
        }
        return dir_fd;
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

    /* Probe for closed/reused dir_fd slots in small batches
     * WITHOUT holding g_ovl_dir_lock across fstat() syscalls. */
    struct {
        int      in_use;
        int      dir_fd;
        uint64_t dev;
        uint64_t ino;
    } snap[16];
    uint8_t stale[16];

    for (int base = 0; ; base += 16) {
        int cnt = 0;
        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        cap = g_ovl_dir_cap;
        slot = -1;
        for (int i = 0; i < cap; i++) {
            ovl_dir_slot_t *s = ovl_slot_ptr(i);
            if (!s) continue;
            if (s->in_use && s->dir_fd == dir_fd) {
                slot = i;
                old_mfd = ovl_mfd_retire_locked(s->merged_fd);
                break;
            }
            if (slot < 0 && !s->in_use) {
                slot = i;
            }
        }
        if (slot >= 0) {
            ovl_fill_dir_slot(slot, dir_fd, &st, vpath);
            ovl_recount_dirs_locked();
            u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
            if (old_mfd >= 0) {
                raw_syscall(U_NR_close, old_mfd, 0, 0, 0, 0, 0);
            }
            return dir_fd;
        }
        if (base >= cap) {
            u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
            break;
        }
        cnt = cap - base;
        if (cnt > 16) cnt = 16;
        for (int k = 0; k < cnt; k++) {
            ovl_dir_slot_t *s = ovl_slot_ptr(base + k);
            snap[k].in_use = s ? s->in_use : 0;
            snap[k].dir_fd = s ? s->dir_fd : -1;
            snap[k].dev    = s ? s->st_dev : 0ULL;
            snap[k].ino    = s ? s->st_ino : 0ULL;
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

        int any_stale = 0;
        for (int k = 0; k < cnt; k++) {
            stale[k] = 0U;
            if (!snap[k].in_use) {
                stale[k] = 1U;
                any_stale = 1;
                continue;
            }
            struct u_stat cst;
            if (raw_syscall(U_NR_fstat, snap[k].dir_fd,
                            (long)(uintptr_t)&cst, 0, 0, 0, 0) < 0 ||
                cst.st_dev != snap[k].dev ||
                cst.st_ino != snap[k].ino) {
                stale[k] = 1U;
                any_stale = 1;
            }
        }
        if (!any_stale) {
            continue;
        }

        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        for (int k = 0; k < cnt; k++) {
            if (!stale[k]) continue;
            int idx = base + k;
            ovl_dir_slot_t *s = ovl_slot_ptr(idx);
            if (!s) continue;
            if (!s->in_use ||
                (s->dir_fd == snap[k].dir_fd &&
                 s->st_dev == snap[k].dev &&
                 s->st_ino == snap[k].ino)) {
                slot = idx;
                old_mfd = s->in_use ? ovl_mfd_retire_locked(s->merged_fd) : -1;
                break;
            }
        }
        if (slot >= 0) {
            ovl_fill_dir_slot(slot, dir_fd, &st, vpath);
            ovl_recount_dirs_locked();
            u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
            if (old_mfd >= 0) {
                raw_syscall(U_NR_close, old_mfd, 0, 0, 0, 0, 0);
            }
            return dir_fd;
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
    }

    /* All current slabs have live open FDs: grow another 256-slot slab (up to 4096)
     * before falling back to unread-only slot eviction, so open dirFDs (mid-read OR
     * already-EOF-returned) NEVER lose their stream position or EOF state! */
    long new_slab_raw = 0;
    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    int cur_cap = g_ovl_dir_cap;
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
    if (cur_cap < OVL_MAX_SLABS * OVL_SLAB_DIRS) {
        new_slab_raw = u_sys_mmap(0, sizeof(ovl_dir_extra_slab_t),
                                  U_PROT_READ | U_PROT_WRITE,
                                  U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
        if ((uintptr_t)new_slab_raw >= (uintptr_t)(-4095L)) {
            new_slab_raw = 0;
        }
    }

    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    cap = g_ovl_dir_cap;
    slot = -1;
    int unread_slot = -1;
    for (int i = 0; i < cap; i++) {
        ovl_dir_slot_t *s = ovl_slot_ptr(i);
        if (!s) continue;
        if (s->in_use && s->dir_fd == dir_fd) {
            slot = i;
            old_mfd = ovl_mfd_retire_locked(s->merged_fd);
            break;
        }
        if (slot < 0 && !s->in_use) {
            slot = i;
        } else if (s->in_use && unread_slot < 0 &&
                   s->merged_fd < 0 && s->pos == 0 && !s->eof_returned) {
            unread_slot = i;
        }
    }
    if (slot < 0 && new_slab_raw != 0 && cap < OVL_MAX_SLABS * OVL_SLAB_DIRS) {
        int slab_idx = cap / OVL_SLAB_DIRS;
        g_ovl_extra_slabs[slab_idx] = (ovl_dir_extra_slab_t *)(uintptr_t)new_slab_raw;
        g_ovl_dir_cap = cap + OVL_SLAB_DIRS;
        slot = cap;
        new_slab_raw = 0;
    } else if (slot < 0 && unread_slot >= 0) {
        slot = unread_slot;
        ovl_dir_slot_t *us = ovl_slot_ptr(slot);
        old_mfd = us ? ovl_mfd_retire_locked(us->merged_fd) : -1;
    }
    if (slot >= 0) {
        ovl_fill_dir_slot(slot, dir_fd, &st, vpath);
        ovl_recount_dirs_locked();
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

    if (new_slab_raw != 0) {
        raw_syscall(U_NR_munmap, new_slab_raw, (long)sizeof(ovl_dir_extra_slab_t),
                    0, 0, 0, 0);
    }
    if (old_mfd >= 0) {
        raw_syscall(U_NR_close, old_mfd, 0, 0, 0, 0, 0);
    }
    return dir_fd;
}

long vfs_overlay_open_mode(
    const char *vpath,
    const char *resolved_host,
    int         oflags,
    long        mode,
    uint32_t    known_mode
) {
    int is_opath = ((oflags & U_O_PATH) != 0) ? 1 : 0;
    int is_tmpfile = (!is_opath && (oflags & U_O_TMPFILE) == U_O_TMPFILE) ? 1 : 0;
    int is_write = (!is_opath &&
                    (is_tmpfile ||
                     ((oflags & 3) != U_O_RDONLY) ||
                     (oflags & (U_O_CREAT | U_O_TRUNC | U_O_APPEND)))) ? 1 : 0;
    int fake_root_0 = vfs_is_fakeroot_zero();

    if (!is_write) {
        long fd = vfs_rel_openat(resolved_host, oflags, mode);
        if (fd == -U_EACCES && fake_root_0 &&
            !vfs_is_overlay_lower_host_path(resolved_host)) {
            fd = vfs_fakeroot_openat_retry(resolved_host, oflags, mode);
        }
        if (fd >= 0 && !is_opath) {
            int known_non_dir = (known_mode != 0U &&
                                 (known_mode & VFS_S_IFMT) != VFS_S_IFDIR &&
                                 (known_mode & VFS_S_IFMT) != VFS_S_IFLNK) ? 1 : 0;
            if (!known_non_dir) {
                fd = (long)ovl_dir_track_fd((int)fd, vpath, oflags, 1);
            }
        }
        return fd;
    }

    size_t vlen = vfs_trim_len(vpath);
    size_t rlen = resolved_host ? u_strlen(resolved_host) : 0U;
    int has_trailing_slash = (vlen > 1U && rlen > 1U && resolved_host[rlen - 1U] == '/') ? 1 : 0;

    ovl_loc_t loc = OVL_NONE;
    uint32_t  exist_mode = 0U;
    uint32_t  exist_lidx = 0U;
    int err = ovl_lookup_vpath_ex(vpath, vlen, &loc, &exist_mode, NULL, NULL,
                                  &exist_lidx, NULL, NULL, NULL);
    if (err < 0) {
        return err;
    }

    if (has_trailing_slash && !is_tmpfile) {
        if (oflags & U_O_CREAT) {
            return -U_EISDIR;
        }
        if (loc == OVL_UPPER || loc == OVL_LOWER) {
            if ((exist_mode & VFS_S_IFMT) != VFS_S_IFDIR) {
                return -U_ENOTDIR;
            }
            return -U_EISDIR;
        }
        return -U_ENOENT;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    long ret = 0;
    int clear_wh = 0;

    if (is_tmpfile) {
        /* O_TMPFILE creates an unnamed regular file inside directory vpath.
         * Ensure directory vpath exists in upper_dir even when lower-only! */
        if (loc == OVL_NONE || loc == OVL_WHITEOUT) {
            ret = -U_ENOENT;
            goto out;
        }
        if ((exist_mode & VFS_S_IFMT) != VFS_S_IFDIR) {
            ret = -U_ENOTDIR;
            goto out;
        }
        if (loc == OVL_LOWER) {
            err = ovl_copy_up_single(vpath, 0, sc->path_a, sizeof(sc->path_a));
            if (err < 0) {
                ret = err;
                goto out;
            }
        } else {
            err = ovl_join_upper(vpath, vlen, sc->path_a, sizeof(sc->path_a), NULL);
            if (err < 0) {
                ret = err;
                goto out;
            }
        }
        ret = vfs_rel_openat(sc->path_a, oflags, mode);
        if (ret == -U_EACCES && fake_root_0) {
            ret = vfs_fakeroot_openat_retry(sc->path_a, oflags, mode);
        }
        goto out;
    }

    if ((oflags & U_O_CREAT) && (oflags & VFS_O_EXCL)) {
        if (loc == OVL_UPPER || loc == OVL_LOWER) {
            ret = -U_EEXIST;
            goto out;
        }
        if (oflags & U_O_DIRECTORY) {
            ret = -U_ENOTDIR;
            goto out;
        }
        err = ovl_ensure_parent_dirs(vpath);
        if (err < 0) {
            ret = err;
            goto out;
        }
        err = ovl_join_upper(vpath, vlen, sc->path_a, sizeof(sc->path_a), NULL);
        if (err < 0) {
            ret = err;
            goto out;
        }
        clear_wh = (loc == OVL_WHITEOUT) ? 1 : 0;
    } else if (loc == OVL_LOWER) {
        if ((oflags & VFS_O_NOFOLLOW) && (exist_mode & VFS_S_IFMT) == VFS_S_IFLNK) {
            ret = -U_ELOOP;
            goto out;
        }
        /* Validate O_DIRECTORY and S_IFDIR BEFORE any copy-up/truncation! */
        if ((oflags & U_O_DIRECTORY) && (exist_mode & VFS_S_IFMT) != VFS_S_IFDIR) {
            ret = -U_ENOTDIR;
            goto out;
        }
        if ((exist_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
            ret = -U_EISDIR;
            goto out;
        }
        int trunc_only = ((oflags & U_O_TRUNC) && (exist_mode & VFS_S_IFMT) == VFS_S_IFREG) ? 1 : 0;
        if ((exist_mode & VFS_S_IFMT) == VFS_S_IFREG && !fake_root_0) {
            /* Check BOTH R_OK (when O_RDONLY/O_RDWR) and W_OK (when O_WRONLY/O_RDWR/O_TRUNC)
             * on lower file BEFORE creating an empty upper copy. */
            int accmode = oflags & 3;
            int need_acc = 0;
            if (accmode == U_O_RDONLY || accmode == U_O_RDWR) {
                need_acc |= 4 /* R_OK */;
            }
            if (accmode == U_O_WRONLY || accmode == U_O_RDWR || (oflags & U_O_TRUNC)) {
                need_acc |= 2 /* W_OK */;
            }
            if (need_acc != 0) {
                err = ovl_join_lower_idx(exist_lidx, vpath, vlen, sc->path_b, sizeof(sc->path_b), NULL);
                if (err < 0) {
                    ret = err;
                    goto out;
                }
                long acc = vfs_rel_faccessat(sc->path_b, (long)need_acc);
                if (acc < 0) {
                    ret = acc;
                    goto out;
                }
            }
        }
        err = ovl_copy_up_single(vpath, trunc_only, sc->path_a, sizeof(sc->path_a));
        if (err < 0) {
            ret = err;
            goto out;
        }
    } else if (loc == OVL_UPPER) {
        err = ovl_join_upper(vpath, vlen, sc->path_a, sizeof(sc->path_a), NULL);
        if (err < 0) {
            ret = err;
            goto out;
        }
    } else {
        if (!(oflags & U_O_CREAT)) {
            ret = -U_ENOENT;
            goto out;
        }
        if (oflags & U_O_DIRECTORY) {
            ret = -U_ENOTDIR;
            goto out;
        }
        err = ovl_ensure_parent_dirs(vpath);
        if (err < 0) {
            ret = err;
            goto out;
        }
        err = ovl_join_upper(vpath, vlen, sc->path_a, sizeof(sc->path_a), NULL);
        if (err < 0) {
            ret = err;
            goto out;
        }
        clear_wh = (loc == OVL_WHITEOUT) ? 1 : 0;
    }

    ret = vfs_rel_openat(sc->path_a, oflags, mode);
    if (ret == -U_EACCES && fake_root_0) {
        ret = vfs_fakeroot_openat_retry(sc->path_a, oflags, mode);
    }
    if (ret >= 0) {
        if (clear_wh) {
            ovl_clear_whiteout_vpath(vpath);
        }
        if (loc != OVL_UPPER || (oflags & U_O_CREAT)) {
            vfs_cache_invalidate_paths(0, 0);
        }
    }

out:
    ulexec_release_scratch(sc);
    return ret;
}

long vfs_overlay_open(
    const char *vpath,
    const char *resolved_host,
    int         oflags,
    long        mode
) {
    return vfs_overlay_open_mode(vpath, resolved_host, oflags, mode, 0U);
}

long vfs_overlay_mkdir(const char *vpath, long mode) {
    size_t vlen = vfs_trim_len(vpath);
    ovl_loc_t loc = OVL_NONE;
    uint16_t anc_lmask = 0U;
    int err = ovl_lookup_vpath_ex(vpath, vlen, &loc, NULL, NULL, NULL,
                                  NULL, &anc_lmask, NULL, NULL);
    if (err < 0) {
        return err;
    }
    if (loc == OVL_UPPER || loc == OVL_LOWER) {
        return -U_EEXIST;
    }
    err = ovl_ensure_parent_dirs(vpath);
    if (err < 0) {
        return err;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    long ret = 0;
    size_t ulen = 0;
    err = ovl_join_upper(vpath, vlen, sc->path_a, sizeof(sc->path_a), &ulen);
    if (err < 0) {
        ret = err;
        goto out;
    }

    ret = vfs_rel_mkdirat(sc->path_a, mode);
    if (ret == -U_EACCES && vfs_is_fakeroot_zero()) {
        ret = vfs_fakeroot_retry_mkdirat(sc->path_a, mode);
    }
    if (ret < 0) {
        goto out;
    }
    vfs_cache_invalidate_paths(1, 0);

    /* If any eligible lowerdir has a directory at vpath (or vpath was whited out), mark the
     * new upper directory opaque BEFORE clearing .wh.<base> so old lowerdir
     * children remain completely hidden! */
    int need_opq = (loc == OVL_WHITEOUT) ? 1 : 0;
    if (!need_opq && anc_lmask != 0U) {
        int l_is_dir = 0;
        if (ovl_any_lower_exists_mask(vpath, vlen, anc_lmask, &l_is_dir) && l_is_dir) {
            need_opq = 1;
        }
    }
    if (need_opq &&
        ovl_build_opq_for_dir(sc->path_a, ulen, sc->path_c, sizeof(sc->path_c)) == 0) {
        ovl_touch_marker(sc->path_c);
    }
    if (loc == OVL_WHITEOUT) {
        ovl_clear_whiteout_vpath(vpath);
    }
    vfs_cache_invalidate_paths(1, 0);

out:
    ulexec_release_scratch(sc);
    return ret;
}

long vfs_overlay_mknod(const char *vpath, long mode, long dev) {
    size_t raw_len = vpath ? u_strlen(vpath) : 0U;
    size_t vlen = vfs_trim_len(vpath);
    int has_trailing_slash = (vlen > 1U && raw_len > 1U && vpath[raw_len - 1U] == '/') ? 1 : 0;
    ovl_loc_t loc = OVL_NONE;
    uint32_t exist_mode = 0U;
    int err = ovl_lookup_vpath(vpath, vlen, &loc, &exist_mode, NULL, NULL);
    if (err < 0) {
        return err;
    }
    if (has_trailing_slash) {
        if (loc == OVL_UPPER || loc == OVL_LOWER) {
            return ((exist_mode & VFS_S_IFMT) != VFS_S_IFDIR) ? -U_ENOTDIR : -U_EEXIST;
        }
        return -U_ENOENT;
    }
    if (loc == OVL_UPPER || loc == OVL_LOWER) {
        return -U_EEXIST;
    }
    err = ovl_ensure_parent_dirs(vpath);
    if (err < 0) {
        return err;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    long ret = ovl_join_upper(vpath, vlen, sc->path_a, sizeof(sc->path_a), NULL);
    if (ret == 0) {
        int fake_root_0 = vfs_is_fakeroot_zero();
        ret = raw_syscall(U_NR_mknodat, U_AT_FDCWD,
                          (long)(uintptr_t)sc->path_a, mode, dev, 0, 0);
        if (ret == -U_EACCES && fake_root_0) {
            ret = vfs_fakeroot_retry_mknodat(sc->path_a, mode, dev);
        }
        if (ret == -U_EPERM || ret == -U_EACCES) {
            uint32_t ftype = (uint32_t)mode & VFS_S_IFMT;
            if (ftype == 0020000U /* S_IFCHR */ || ftype == 0060000U /* S_IFBLK */) {
                ret = -U_EPERM;
            }
        }
        if (ret == 0) {
            if (loc == OVL_WHITEOUT) {
                ovl_clear_whiteout_vpath(vpath);
            }
            vfs_cache_invalidate_paths(0, 0);
        }
    }

    ulexec_release_scratch(sc);
    return ret;
}

long vfs_overlay_symlink(const char *target, const char *vpath) {
    size_t raw_len = vpath ? u_strlen(vpath) : 0U;
    size_t vlen = vfs_trim_len(vpath);
    int has_trailing_slash = (vlen > 1U && raw_len > 1U && vpath[raw_len - 1U] == '/') ? 1 : 0;
    ovl_loc_t loc = OVL_NONE;
    uint32_t exist_mode = 0U;
    int err = ovl_lookup_vpath(vpath, vlen, &loc, &exist_mode, NULL, NULL);
    if (err < 0) {
        return err;
    }
    if (has_trailing_slash) {
        if (loc == OVL_UPPER || loc == OVL_LOWER) {
            return ((exist_mode & VFS_S_IFMT) != VFS_S_IFDIR) ? -U_ENOTDIR : -U_EEXIST;
        }
        return -U_ENOENT;
    }
    if (loc == OVL_UPPER || loc == OVL_LOWER) {
        return -U_EEXIST;
    }
    err = ovl_ensure_parent_dirs(vpath);
    if (err < 0) {
        return err;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    long ret = ovl_join_upper(vpath, vlen, sc->path_a, sizeof(sc->path_a), NULL);
    if (ret == 0) {
        ret = raw_syscall(U_NR_symlinkat, (long)(uintptr_t)target, U_AT_FDCWD,
                          (long)(uintptr_t)sc->path_a, 0, 0, 0);
        if (ret == -U_EACCES && vfs_is_fakeroot_zero()) {
            ret = vfs_fakeroot_retry_symlinkat(target, sc->path_a);
        }
        if (ret == 0) {
            if (loc == OVL_WHITEOUT) {
                ovl_clear_whiteout_vpath(vpath);
            }
            vfs_cache_invalidate_paths(0, 0);
        }
    }

    ulexec_release_scratch(sc);
    return ret;
}

/* Remove internal .wh.* / .tdovl_tmp_* files inside an already-opened upper dirfd. */
static __attribute__((noinline)) void ovl_dir_remove_wh_children_dfd(int dfd, int keep_opq) {
    if (dfd < 0) {
        return;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return;
    }
    int      unlocked_dir = 0;
    uint32_t orig_mode    = 0U;
    raw_syscall(U_NR_lseek, dfd, 0, U_SEEK_SET, 0, 0, 0);
    for (;;) {
        long nread = raw_syscall(U_NR_getdents64, dfd, (long)(uintptr_t)sc->misc,
                                 (long)sizeof(sc->misc), 0, 0, 0);
        if (nread <= 0) {
            break;
        }
        long pos = 0;
        while (pos + 19L < nread) {
            uint16_t reclen = 0;
            u_memcpy(&reclen, sc->misc + pos + 16, sizeof(reclen));
            if (reclen < 20U || pos + (long)reclen > nread) {
                break;
            }
            const char *dname = sc->misc + pos + 19;
            if (ovl_is_hidden_name(dname) &&
                !(keep_opq && u_strcmp(dname, ".wh..wh..opq") == 0)) {
                long ur = raw_syscall(U_NR_unlinkat, dfd, (long)(uintptr_t)dname, 0, 0, 0, 0);
                if (ur == -U_EACCES && !unlocked_dir && vfs_is_fakeroot_zero()) {
                    struct u_stat dst;
                    long host_euid = raw_syscall(U_NR_geteuid, 0, 0, 0, 0, 0, 0);
                    if (host_euid >= 0 &&
                        raw_syscall(U_NR_fstat, dfd, (long)(uintptr_t)&dst, 0, 0, 0, 0) == 0 &&
                        (dst.st_mode & VFS_S_IFMT) == VFS_S_IFDIR &&
                        dst.st_uid == (uint32_t)host_euid) {
                        orig_mode = dst.st_mode & 07777U;
                        if ((orig_mode & 0300U) != 0300U &&
                            raw_syscall(U_NR_fchmod, dfd, (long)(orig_mode | 0700U),
                                        0, 0, 0, 0) == 0) {
                            unlocked_dir = 1;
                            (void)raw_syscall(U_NR_unlinkat, dfd, (long)(uintptr_t)dname,
                                              0, 0, 0, 0);
                        }
                    }
                }
            }
            pos += (long)reclen;
        }
    }
    if (unlocked_dir) {
        (void)raw_syscall(U_NR_fchmod, dfd, (long)orig_mode, 0, 0, 0, 0);
    }
    ulexec_release_scratch(sc);
}

/* Remove internal .wh.* / .tdovl_tmp_* files inside upper_dir/<vpath> using O_NOFOLLOW. */
static __attribute__((noinline)) void ovl_dir_remove_wh_children_vpath(
    const char *vpath,
    size_t      vlen,
    int         keep_opq
) {
    long dfd = ovl_open_dir_nofollow(g_state.cfg.upper_dir, vpath, vlen);
    if (dfd < 0) {
        return;
    }
    ovl_dir_remove_wh_children_dfd((int)dfd, keep_opq);
    raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
}

/* Build unique temporary sibling path "<parent>/.tdovl_tmp_<pid>_<seq>" in out. */
static int ovl_build_tmp_sibling(
    const char *upper_path,
    size_t      uhost_len,
    char       *out,
    size_t      out_sz
) {
    size_t slash = uhost_len;
    while (slash > 0U && upper_path[slash - 1U] != '/') {
        slash--;
    }
    size_t pdir_len = (slash > 1U) ? (slash - 1U) : 1U;
    long pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    uint32_t seq = u_atomic_inc_u32(&g_ovl_tmp_seq);
    char pbuf[16];
    char sbuf[16];
    u_fmt_int((int)pid, pbuf, sizeof(pbuf));
    u_fmt_uint(seq, sbuf, sizeof(sbuf));
    size_t pl = u_strlen(pbuf);
    size_t sl = u_strlen(sbuf);
    size_t sep = (pdir_len == 1U && upper_path[0] == '/') ? 0U : 1U;
    if (pdir_len + sep + 11U + pl + 1U + sl + 1U > out_sz) {
        return -U_ENAMETOOLONG;
    }
    size_t pos = 0U;
    u_memcpy(out, upper_path, pdir_len);
    pos = pdir_len;
    if (sep) out[pos++] = '/';
    u_memcpy(out + pos, ".tdovl_tmp_", 11U);
    pos += 11U;
    u_memcpy(out + pos, pbuf, pl);
    pos += pl;
    out[pos++] = '_';
    u_memcpy(out + pos, sbuf, sl + 1U);
    return 0;
}

/* Check if an already-opened directory contains zero non-hidden entries (1=empty, 0=non-empty, <0=err). */
static __attribute__((noinline)) int ovl_dfd_is_user_empty(int dfd) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    int is_empty = 1;
    raw_syscall(U_NR_lseek, dfd, 0, U_SEEK_SET, 0, 0, 0);
    for (;;) {
        long nread = raw_syscall(U_NR_getdents64, dfd, (long)(uintptr_t)sc->misc,
                                 (long)sizeof(sc->misc), 0, 0, 0);
        if (nread < 0) {
            is_empty = (int)nread;
            break;
        }
        if (nread == 0) {
            break;
        }
        long pos = 0;
        while (pos + 19L < nread) {
            uint16_t reclen = 0;
            u_memcpy(&reclen, sc->misc + pos + 16, sizeof(reclen));
            if (reclen < 20U || pos + (long)reclen > nread) {
                break;
            }
            const char *dname = sc->misc + pos + 19;
            pos += (long)reclen;
            if ((dname[0] == '.' && dname[1] == '\0') ||
                (dname[0] == '.' && dname[1] == '.' && dname[2] == '\0') ||
                ovl_is_hidden_name(dname)) {
                continue;
            }
            is_empty = 0;
            break;
        }
        if (is_empty != 1) {
            break;
        }
    }
    ulexec_release_scratch(sc);
    return is_empty;
}

/* =========================================================================
 * Open-Addressing Hash Set for O(N) Multi-Layer OverlayFS Directory Merge (#7)
 * ========================================================================= */
typedef struct {
    uint32_t hash;     /* 0 = empty; FNV-1a hash 0 remapped to 1 */
    uint32_t name_off; /* offset into arena */
    uint16_t name_len;
    uint8_t  kind;     /* 1 = emitted/seen, 2 = whiteout (hides layers > layer_id) */
    uint8_t  layer_id; /* 0 = upper, 1..16 = lower L0..L15 */
} ovl_hslot_t;

typedef struct {
    ovl_hslot_t *slots;
    size_t       cap;
    size_t       used;
    size_t       slots_bytes;
    char        *arena;
    size_t       arena_cap;
    size_t       arena_used;
} ovl_hset_t;

static uint32_t ovl_fnv1a(const char *s, size_t len) {
    uint32_t h = 2166136261U;
    for (size_t i = 0U; i < len; i++) {
        h ^= (uint8_t)s[i];
        h *= 16777619U;
    }
    return (h == 0U) ? 1U : h;
}

static size_t ovl_page_round(size_t sz) {
    size_t pg = g_state.page_size ? g_state.page_size : 4096U;
    return (sz + pg - 1U) & ~(pg - 1U);
}

static int ovl_hset_init(ovl_hset_t *hs, size_t init_cap, size_t init_arena) {
    u_memset(hs, 0, sizeof(*hs));
    size_t sb = ovl_page_round(init_cap * sizeof(ovl_hslot_t));
    size_t ab = ovl_page_round(init_arena);
    long smr = u_sys_mmap(0, sb, U_PROT_READ | U_PROT_WRITE,
                          U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
    if ((uintptr_t)smr >= (uintptr_t)(-4095L)) {
        return -U_ENOMEM;
    }
    long amr = u_sys_mmap(0, ab, U_PROT_READ | U_PROT_WRITE,
                          U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
    if ((uintptr_t)amr >= (uintptr_t)(-4095L)) {
        raw_syscall(U_NR_munmap, smr, (long)sb, 0, 0, 0, 0);
        return -U_ENOMEM;
    }
    hs->slots       = (ovl_hslot_t *)(uintptr_t)smr;
    hs->cap         = init_cap;
    hs->slots_bytes = sb;
    hs->arena       = (char *)(uintptr_t)amr;
    hs->arena_cap   = ab;
    return 0;
}

static void ovl_hset_free(ovl_hset_t *hs) {
    if (hs->slots && hs->slots_bytes > 0U) {
        raw_syscall(U_NR_munmap, (long)(uintptr_t)hs->slots, (long)hs->slots_bytes, 0, 0, 0, 0);
    }
    if (hs->arena && hs->arena_cap > 0U) {
        raw_syscall(U_NR_munmap, (long)(uintptr_t)hs->arena, (long)hs->arena_cap, 0, 0, 0, 0);
    }
    u_memset(hs, 0, sizeof(*hs));
}

static __attribute__((noinline)) int ovl_hset_grow_slots(ovl_hset_t *hs) {
    size_t new_cap = hs->cap * 2U;
    if (new_cap <= hs->cap || new_cap > (1U << 22)) {
        return -U_ENOMEM;
    }
    size_t new_bytes = ovl_page_round(new_cap * sizeof(ovl_hslot_t));
    long mr = u_sys_mmap(0, new_bytes, U_PROT_READ | U_PROT_WRITE,
                         U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
    if ((uintptr_t)mr >= (uintptr_t)(-4095L)) {
        return -U_ENOMEM;
    }
    ovl_hslot_t *ns = (ovl_hslot_t *)(uintptr_t)mr;
    size_t mask = new_cap - 1U;
    for (size_t i = 0U; i < hs->cap; i++) {
        if (hs->slots[i].hash != 0U) {
            size_t idx = (size_t)hs->slots[i].hash & mask;
            while (ns[idx].hash != 0U) {
                idx = (idx + 1U) & mask;
            }
            ns[idx] = hs->slots[i];
        }
    }
    raw_syscall(U_NR_munmap, (long)(uintptr_t)hs->slots, (long)hs->slots_bytes, 0, 0, 0, 0);
    hs->slots       = ns;
    hs->cap         = new_cap;
    hs->slots_bytes = new_bytes;
    return 0;
}

static __attribute__((noinline)) int ovl_hset_grow_arena(ovl_hset_t *hs, size_t need) {
    size_t new_cap = hs->arena_cap;
    while (new_cap < hs->arena_used + need) {
        if (new_cap > (64U * 1024U * 1024U)) {
            return -U_ENOMEM;
        }
        new_cap *= 2U;
    }
    new_cap = ovl_page_round(new_cap);
    long mr = u_sys_mmap(0, new_cap, U_PROT_READ | U_PROT_WRITE,
                         U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
    if ((uintptr_t)mr >= (uintptr_t)(-4095L)) {
        return -U_ENOMEM;
    }
    char *na = (char *)(uintptr_t)mr;
    if (hs->arena_used > 0U) {
        u_memcpy(na, hs->arena, hs->arena_used);
    }
    raw_syscall(U_NR_munmap, (long)(uintptr_t)hs->arena, (long)hs->arena_cap, 0, 0, 0, 0);
    hs->arena     = na;
    hs->arena_cap = new_cap;
    return 0;
}

/*
 * Check & insert name[0..nlen) in single-pass top-down layer order:
 * - is_wh == 1 (.wh.<name>): records whiteout for strictly lower layers (> layer_id), returns 0.
 * - is_wh == 0 (regular entry): returns 1 if visible (should emit), 0 if shadowed/whited out.
 * - Returns < 0 on -ENOMEM.
 */
static int ovl_hset_mark(
    ovl_hset_t *hs,
    const char *name,
    size_t      nlen,
    uint8_t     layer_id,
    int         is_wh
) {
    if (nlen == 0U || nlen > 65535U) {
        return 0;
    }
    if ((hs->used + 1U) * 10U >= hs->cap * 7U) {
        int ge = ovl_hset_grow_slots(hs);
        if (ge < 0) {
            return ge;
        }
    }
    uint32_t h    = ovl_fnv1a(name, nlen);
    size_t   mask = hs->cap - 1U;
    size_t   idx  = (size_t)h & mask;
    for (;;) {
        ovl_hslot_t *s = &hs->slots[idx];
        if (s->hash == 0U) {
            if (hs->arena_used + nlen > hs->arena_cap) {
                int ae = ovl_hset_grow_arena(hs, nlen);
                if (ae < 0) {
                    return ae;
                }
            }
            uint32_t off = (uint32_t)hs->arena_used;
            u_memcpy(hs->arena + off, name, nlen);
            hs->arena_used += nlen;
            s->hash     = h;
            s->name_off = off;
            s->name_len = (uint16_t)nlen;
            s->kind     = is_wh ? 2U : 1U;
            s->layer_id = layer_id;
            hs->used++;
            return is_wh ? 0 : 1;
        }
        if (s->hash == h && s->name_len == (uint16_t)nlen &&
            u_memcmp(hs->arena + s->name_off, name, nlen) == 0) {
            if (is_wh) {
                return 0;
            }
            if (s->kind == 1U) {
                return 0;
            }
            if (s->layer_id < layer_id) {
                return 0;
            }
            /* Sibling .wh.<name> in SAME layer does not hide same-layer <name>. */
            s->kind = 1U;
            return 1;
        }
        idx = (idx + 1U) & mask;
    }
}

/* Return 1 if merged overlay directory vpath is empty, 0 if non-empty, <0 on error.
 * Multi-layer aware (#7): walks upper + eligible lowers in self_lmask top-down with
 * hash-set whiteout tracking so mid-layer .wh.* hiding deeper lower entries allows rmdir().
 * Uses O_NOFOLLOW step-by-step on upper and every lower.
 * Fails closed on -EACCES / -ELOOP / -ENAMETOOLONG / getdents64 error! */
static __attribute__((noinline)) int ovl_dir_is_empty(
    const char *vpath,
    uint16_t    self_lmask
) {
    size_t vlen = vfs_trim_len(vpath);
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    int result = 1;
    int layer_dfds[1 + ULEXEC_MAX_OVL_LOWERS];
    int n_layers = 0;

    long upper_dfd = ovl_open_dir_nofollow(g_state.cfg.upper_dir, vpath, vlen);
    if (upper_dfd < 0 && upper_dfd != -U_ENOENT && upper_dfd != -U_ENOTDIR) {
        result = (int)upper_dfd;
        goto out;
    }
    if (upper_dfd >= 0) {
        layer_dfds[n_layers++] = (int)upper_dfd;
    }

    uint16_t m = self_lmask;
    while (m != 0U && n_layers < (int)(1 + ULEXEC_MAX_OVL_LOWERS)) {
        uint32_t li = 0U;
        while (((m >> li) & 1U) == 0U) {
            li++;
        }
        m &= (uint16_t)~(1U << li);
        long ldfd = ovl_open_dir_nofollow(ovl_lower_path(li), vpath, vlen);
        if (ldfd < 0 && ldfd != -U_ENOENT && ldfd != -U_ENOTDIR) {
            result = (int)ldfd;
            goto out;
        }
        if (ldfd >= 0) {
            layer_dfds[n_layers++] = (int)ldfd;
        }
    }

    ovl_hset_t hs;
    int use_hs = (n_layers > 1) ? 1 : 0;
    if (use_hs) {
        int he = ovl_hset_init(&hs, 256U, 4096U);
        if (he < 0) {
            result = he;
            goto out;
        }
    }

    for (int li = 0; li < n_layers && result == 1; li++) {
        int dfd = layer_dfds[li];
        int layer_opq = 0;
        for (;;) {
            long nread = raw_syscall(U_NR_getdents64, (long)dfd, (long)(uintptr_t)sc->misc,
                                     (long)sizeof(sc->misc), 0, 0, 0);
            if (nread < 0) {
                result = (int)nread;
                break;
            }
            if (nread == 0) {
                break;
            }
            long pos = 0;
            while (pos + 19L < nread) {
                uint16_t reclen = 0;
                u_memcpy(&reclen, sc->misc + pos + 16, sizeof(reclen));
                if (reclen < 20U || pos + (long)reclen > nread) {
                    break;
                }
                const char *dname = sc->misc + pos + 19;
                pos += (long)reclen;
                if ((dname[0] == '.' && dname[1] == '\0') ||
                    (dname[0] == '.' && dname[1] == '.' && dname[2] == '\0')) {
                    continue;
                }
                if (u_strcmp(dname, ".wh..wh..opq") == 0) {
                    layer_opq = 1;
                    continue;
                }
                if (u_strncmp(dname, ".wh.", 4U) == 0) {
                    if (use_hs && dname[4] != '\0') {
                        int mr = ovl_hset_mark(&hs, dname + 4, u_strlen(dname + 4),
                                               (uint8_t)li, 1);
                        if (mr < 0) {
                            result = mr;
                            break;
                        }
                    }
                    continue;
                }
                if (ovl_is_hidden_name(dname) || vfs_is_uphl_basename(dname)) {
                    continue;
                }
                if (use_hs) {
                    int mr = ovl_hset_mark(&hs, dname, u_strlen(dname), (uint8_t)li, 0);
                    if (mr < 0) {
                        result = mr;
                        break;
                    }
                    if (mr == 0) {
                        continue;
                    }
                }
                result = 0;
                break;
            }
            if (result != 1) {
                break;
            }
        }
        if (layer_opq) {
            break;
        }
    }

    if (use_hs) {
        ovl_hset_free(&hs);
    }

out:
    for (int i = 0; i < n_layers; i++) {
        raw_syscall(U_NR_close, (long)layer_dfds[i], 0, 0, 0, 0, 0);
    }
    ulexec_release_scratch(sc);
    return result;
}

long vfs_overlay_unlinkat(const char *vpath, int flags) {
    if ((flags & ~U_AT_REMOVEDIR) != 0) {
        return -U_EINVAL;
    }
    size_t raw_len = vpath ? u_strlen(vpath) : 0U;
    size_t vlen = vfs_trim_len(vpath);
    int has_trailing_slash = (vlen > 1U && raw_len > 1U && vpath[raw_len - 1U] == '/') ? 1 : 0;
    if (vlen <= 1U) {
        return (flags & U_AT_REMOVEDIR) ? -U_EBUSY : -U_EISDIR;
    }

    ovl_loc_t loc = OVL_NONE;
    uint32_t  st_mode = 0U;
    uint16_t  anc_lmask = 0U;
    uint16_t  self_lmask = 0U;
    int err = ovl_lookup_vpath_ex(vpath, vlen, &loc, &st_mode, NULL, NULL,
                                  NULL, &anc_lmask, &self_lmask, NULL);
    if (err < 0) {
        return err;
    }
    if (loc == OVL_NONE || loc == OVL_WHITEOUT) {
        return -U_ENOENT;
    }
    if (has_trailing_slash && !(flags & U_AT_REMOVEDIR)) {
        return ((st_mode & VFS_S_IFMT) == VFS_S_IFDIR) ? -U_EISDIR : -U_ENOTDIR;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    long ret = 0;
    int is_rmdir = (flags & U_AT_REMOVEDIR) ? 1 : 0;
    int need_wh = (anc_lmask != 0U && ovl_any_lower_exists_mask(vpath, vlen, anc_lmask, NULL)) ? 1 : 0;
    int upper_mutated = 0;

    if (is_rmdir) {
        if ((st_mode & VFS_S_IFMT) != VFS_S_IFDIR) {
            ret = -U_ENOTDIR;
            goto out;
        }
        int empty = ovl_dir_is_empty(vpath, self_lmask);
        if (empty < 0) {
            ret = empty;
            goto out;
        }
        if (!empty) {
            ret = -U_ENOTEMPTY;
            goto out;
        }
        if (need_wh) {
            int we = ovl_build_wh_for_vpath(vpath, vlen, sc->path_c, sizeof(sc->path_c));
            if (we < 0) {
                ret = we;
                goto out;
            }
        }
        if (loc == OVL_UPPER) {
            size_t uhost_len = 0U;
            ret = ovl_join_upper(vpath, vlen, sc->path_a, sizeof(sc->path_a), &uhost_len);
            if (ret < 0) {
                goto out;
            }
            /* Move upper dir to a hidden sibling .tdovl_tmp_* BEFORE removing
             * internal .wh.* markers so failure (-EACCES / concurrent -ENOTEMPTY) never
             * resurrects whiteout-hidden lowerdir entries! */
            ret = ovl_build_tmp_sibling(sc->path_a, uhost_len, sc->path_b, sizeof(sc->path_b));
            if (ret < 0) {
                goto out;
            }
            int fake_root_0 = vfs_is_fakeroot_zero();
            long mr = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)sc->path_a,
                                  U_AT_FDCWD, (long)(uintptr_t)sc->path_b, 0, 0);
            if (mr == -U_EACCES && fake_root_0) {
                mr = vfs_fakeroot_retry_renameat(sc->path_a, sc->path_b, 0U);
            }
            if (mr < 0) {
                ret = mr;
                goto out;
            }
            int doflags = U_O_RDONLY | U_O_DIRECTORY | VFS_O_NOFOLLOW | U_O_CLOEXEC;
            long tdfd = vfs_rel_openat(sc->path_b, doflags, 0);
            if (tdfd == -U_EACCES && fake_root_0) {
                tdfd = vfs_fakeroot_openat_retry(sc->path_b, doflags, 0);
            }
            if (tdfd < 0) {
                long rb = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)sc->path_b,
                                      U_AT_FDCWD, (long)(uintptr_t)sc->path_a, 0, 0);
                if (rb == -U_EACCES && fake_root_0) {
                    (void)vfs_fakeroot_retry_renameat(sc->path_b, sc->path_a, 0U);
                }
                ret = tdfd;
                goto out;
            }
            int still_empty = ovl_dfd_is_user_empty((int)tdfd);
            if (still_empty != 1) {
                raw_syscall(U_NR_close, tdfd, 0, 0, 0, 0, 0);
                long rb = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)sc->path_b,
                                      U_AT_FDCWD, (long)(uintptr_t)sc->path_a, 0, 0);
                if (rb == -U_EACCES && fake_root_0) {
                    (void)vfs_fakeroot_retry_renameat(sc->path_b, sc->path_a, 0U);
                }
                ret = (still_empty < 0) ? still_empty : -U_ENOTEMPTY;
                goto out;
            }
            ovl_dir_remove_wh_children_dfd((int)tdfd, 0);
            raw_syscall(U_NR_close, tdfd, 0, 0, 0, 0, 0);
            ret = vfs_rel_unlinkat(sc->path_b, U_AT_REMOVEDIR);
            if (ret == -U_EACCES && fake_root_0) {
                ret = vfs_fakeroot_retry_unlinkat(sc->path_b, U_AT_REMOVEDIR);
            }
            if (ret < 0) {
                long rb = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)sc->path_b,
                                      U_AT_FDCWD, (long)(uintptr_t)sc->path_a, 0, 0);
                if (rb == -U_EACCES && fake_root_0) {
                    (void)vfs_fakeroot_retry_renameat(sc->path_b, sc->path_a, 0U);
                }
                goto out;
            }
            upper_mutated = 1;
        }
    } else {
        if ((st_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
            ret = -U_EISDIR;
            goto out;
        }
        /* Pre-validate whiteout filename length (".wh." + base <= 255) before
         * unlinking an upper copy so -ENAMETOOLONG never destroys upper edits. */
        if (need_wh) {
            int we = ovl_build_wh_for_vpath(vpath, vlen, sc->path_c, sizeof(sc->path_c));
            if (we < 0) {
                ret = we;
                goto out;
            }
        }
        if (loc == OVL_UPPER) {
            ret = ovl_join_upper(vpath, vlen, sc->path_a, sizeof(sc->path_a), NULL);
            if (ret < 0) {
                goto out;
            }
            int had_shadow = vnet_pre_unlink_shadow(sc->path_a, sc->path_c, sizeof(sc->path_c));
            ret = vfs_rel_unlinkat(sc->path_a, 0);
            if (ret == -U_EACCES && vfs_is_fakeroot_zero()) {
                ret = vfs_fakeroot_retry_unlinkat(sc->path_a, 0);
            }
            if (ret < 0) {
                goto out;
            }
            upper_mutated = 1;
            if (had_shadow) {
                vnet_cleanup_shadow_file(sc->path_c);
            } else {
                vnet_unlink_unix_shadow(sc->path_a);
            }
        }
    }

    /* If ANY eligible lowerdir has an entry at vpath,
     * create `.wh.<base>` in parent upper dir so lowerdir entry is hidden. */
    if (need_wh) {
        int pe = ovl_ensure_parent_dirs(vpath);
        if (pe < 0) {
            ret = pe;
            goto out;
        }
        int we = ovl_build_wh_for_vpath(vpath, vlen, sc->path_c, sizeof(sc->path_c));
        if (we < 0) {
            ret = we;
            goto out;
        }
        ret = ovl_touch_marker(sc->path_c);
        goto out;
    }
    ret = 0;

out:
    if (ret == 0 || upper_mutated) {
        vfs_cache_invalidate_paths(is_rmdir ? 1 : 0, is_rmdir ? 1 : 0);
    }
    ulexec_release_scratch(sc);
    return ret;
}

/*
 * Iteratively copy up all visible lowerdir descendants of directory root_vpath
 * into upper_dir and mark each copied directory opaque bottom-up (for dir rename).
 * Uses O_NOFOLLOW step-by-step directory opens on both upper and lower.
 * Replaces deep recursion (18.2 KB stack / depth-16 limit) with a flat
 * mmap-backed BFS worklist supporting arbitrary directory nesting depth!
 */
#define OVL_TREE_ARENA_SZ    (512U * 1024U)
#define OVL_TREE_MAX_DIRS    8192U
#define OVL_TREE_STR_CAP     (OVL_TREE_ARENA_SZ - (OVL_TREE_MAX_DIRS * sizeof(uint32_t)))

static __attribute__((noinline)) int ovl_copy_up_dir_tree(
    const char *root_vpath,
    size_t      root_vlen
) {
    if (!root_vpath || root_vlen == 0U || root_vlen >= 4096U) {
        return -U_ENAMETOOLONG;
    }

    long mr = u_sys_mmap(0, OVL_TREE_ARENA_SZ, U_PROT_READ | U_PROT_WRITE,
                         U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
    if ((uintptr_t)mr >= (uintptr_t)(-4095L)) {
        return -U_ENOMEM;
    }
    uint32_t *q_offs  = (uint32_t *)(uintptr_t)mr;
    char     *str_buf = (char *)(uintptr_t)(mr + (long)(OVL_TREE_MAX_DIRS * sizeof(uint32_t)));
    uint32_t  q_head  = 0U;
    uint32_t  q_tail  = 0U;
    size_t    str_pos = 0U;

    /* Push root_vpath onto worklist. */
    q_offs[q_tail++] = 0U;
    u_memcpy(str_buf, root_vpath, root_vlen);
    str_buf[root_vlen] = '\0';
    str_pos = root_vlen + 1U;

    int ret = 0;

    while (q_head < q_tail) {
        const char *cur_vpath = str_buf + q_offs[q_head++];
        size_t cur_vlen = u_strlen(cur_vpath);

        ovl_loc_t loc = OVL_NONE;
        uint32_t  mode = 0U;
        int       self_opq = 0;
        uint16_t  self_lmask = 0U;
        ret = ovl_lookup_vpath_ex(cur_vpath, cur_vlen, &loc, &mode, NULL, &self_opq,
                                  NULL, NULL, &self_lmask, NULL);
        if (ret < 0) {
            break;
        }
        if (loc == OVL_NONE || loc == OVL_WHITEOUT) {
            continue;
        }
        if (loc == OVL_UPPER && (self_opq || self_lmask == 0U)) {
            continue;
        }
        if (loc == OVL_LOWER) {
            ret = ovl_copy_up_single(cur_vpath, 0, NULL, 0);
            if (ret < 0) {
                break;
            }
        }

        long upper_dfd = ovl_open_dir_nofollow(g_state.cfg.upper_dir, cur_vpath, cur_vlen);
        if (upper_dfd < 0) {
            ret = (int)upper_dfd;
            break;
        }

        ovl_hset_t hs;
        int hs_ok = (ovl_hset_init(&hs, 256U, 4096U) == 0) ? 1 : 0;
        if (!hs_ok) {
            raw_syscall(U_NR_close, upper_dfd, 0, 0, 0, 0, 0);
            ret = -U_ENOMEM;
            break;
        }

        /* Seed hash set with upper entries & upper whiteouts first (layer 0). */
        {
            uint8_t dbuf[512];
            int u_opq = 0;
            for (;;) {
                long nread = raw_syscall(U_NR_getdents64, upper_dfd, (long)(uintptr_t)dbuf,
                                         (long)sizeof(dbuf), 0, 0, 0);
                if (nread < 0) { ret = (int)nread; break; }
                if (nread == 0) break;
                long pos = 0;
                while (pos + 19L < nread) {
                    uint16_t reclen = 0;
                    u_memcpy(&reclen, dbuf + pos + 16, sizeof(reclen));
                    if (reclen < 20U || pos + (long)reclen > nread) break;
                    const char *dname = (const char *)(dbuf + pos + 19);
                    pos += (long)reclen;
                    if ((dname[0] == '.' && dname[1] == '\0') ||
                        (dname[0] == '.' && dname[1] == '.' && dname[2] == '\0')) continue;
                    if (u_strcmp(dname, ".wh..wh..opq") == 0) { u_opq = 1; continue; }
                    if (u_strncmp(dname, ".wh.", 4U) == 0) {
                        if (dname[4] != '\0') {
                            int mr = ovl_hset_mark(&hs, dname + 4, u_strlen(dname + 4), 0U, 1);
                            if (mr < 0) { ret = mr; break; }
                        }
                        continue;
                    }
                    if (ovl_is_hidden_name(dname) || vfs_is_uphl_basename(dname)) continue;
                    size_t nlen = u_strlen(dname);
                    int mr = ovl_hset_mark(&hs, dname, nlen, 0U, 0);
                    if (mr < 0) { ret = mr; break; }
                    /* Upper subdirs may still merge with lower subdirs, so enqueue them! */
                    struct u_stat ust;
                    if (raw_syscall(U_NR_newfstatat, upper_dfd, (long)(uintptr_t)dname,
                                    (long)(uintptr_t)&ust, U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0 &&
                        (ust.st_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
                        size_t child_len = (cur_vlen == 1U) ? (1U + nlen) : (cur_vlen + 1U + nlen);
                        if (child_len < 4096U && q_tail < OVL_TREE_MAX_DIRS &&
                            str_pos + child_len + 1U <= OVL_TREE_STR_CAP) {
                            q_offs[q_tail++] = (uint32_t)str_pos;
                            u_memcpy(str_buf + str_pos, cur_vpath, cur_vlen);
                            size_t cpos = str_pos + cur_vlen;
                            if (cur_vlen > 1U) str_buf[cpos++] = '/';
                            u_memcpy(str_buf + cpos, dname, nlen);
                            cpos += nlen;
                            str_buf[cpos] = '\0';
                            str_pos = cpos + 1U;
                        }
                    }
                }
                if (ret < 0) break;
            }
            if (u_opq) {
                self_lmask = 0U;
            }
        }

        uint16_t lm = self_lmask;
        uint8_t  layer_ord = 1U;
        while (ret == 0 && lm != 0U) {
            uint32_t li = 0U;
            while (((lm >> li) & 1U) == 0U) li++;
            lm &= (uint16_t)~(1U << li);

            long lower_dfd = ovl_open_dir_nofollow(ovl_lower_path(li), cur_vpath, cur_vlen);
            if (lower_dfd < 0 && lower_dfd != -U_ENOENT && lower_dfd != -U_ENOTDIR) {
                ret = (int)lower_dfd;
                break;
            }
            int l_opq = 0;
            if (lower_dfd >= 0) {
                uint8_t dbuf[512];
                struct u_stat st;
                for (;;) {
                    long nread = raw_syscall(U_NR_getdents64, lower_dfd, (long)(uintptr_t)dbuf,
                                             (long)sizeof(dbuf), 0, 0, 0);
                    if (nread < 0) { ret = (int)nread; break; }
                    if (nread == 0) break;
                    long pos = 0;
                    while (pos + 19L < nread) {
                        uint16_t reclen = 0;
                        u_memcpy(&reclen, dbuf + pos + 16, sizeof(reclen));
                        if (reclen < 20U || pos + (long)reclen > nread) break;
                        const char *dname = (const char *)(dbuf + pos + 19);
                        pos += (long)reclen;
                        if ((dname[0] == '.' && dname[1] == '\0') ||
                            (dname[0] == '.' && dname[1] == '.' && dname[2] == '\0')) continue;
                        if (u_strcmp(dname, ".wh..wh..opq") == 0) { l_opq = 1; continue; }
                        if (u_strncmp(dname, ".wh.", 4U) == 0) {
                            if (dname[4] != '\0') {
                                int mr = ovl_hset_mark(&hs, dname + 4, u_strlen(dname + 4),
                                                       layer_ord, 1);
                                if (mr < 0) { ret = mr; break; }
                            }
                            continue;
                        }
                        if (ovl_is_hidden_name(dname) || vfs_is_uphl_basename(dname)) continue;
                        size_t nlen = u_strlen(dname);
                        int mr = ovl_hset_mark(&hs, dname, nlen, layer_ord, 0);
                        if (mr < 0) { ret = mr; break; }
                        if (mr == 0) continue;

                        size_t child_len = (cur_vlen == 1U) ? (1U + nlen) : (cur_vlen + 1U + nlen);
                        if (child_len >= 4096U) {
                            ret = -U_ENAMETOOLONG;
                            break;
                        }
                        ulexec_scratch_t *csc = ulexec_acquire_scratch();
                        if (!csc) {
                            ret = -U_ENOMEM;
                            break;
                        }
                        u_memcpy(csc->path_a, cur_vpath, cur_vlen);
                        size_t cpos = cur_vlen;
                        if (cpos > 1U) {
                            csc->path_a[cpos++] = '/';
                        }
                        u_memcpy(csc->path_a + cpos, dname, nlen);
                        cpos += nlen;
                        csc->path_a[cpos] = '\0';

                        ret = ovl_copy_up_single(csc->path_a, 0, NULL, 0);
                        if (ret < 0) {
                            ulexec_release_scratch(csc);
                            break;
                        }
                        long ust = raw_syscall(U_NR_newfstatat, upper_dfd, (long)(uintptr_t)dname,
                                               (long)(uintptr_t)&st, U_AT_SYMLINK_NOFOLLOW, 0, 0);
                        if (ust == 0 && (st.st_mode & VFS_S_IFMT) == VFS_S_IFDIR) {
                            if (q_tail >= OVL_TREE_MAX_DIRS ||
                                str_pos + child_len + 1U > OVL_TREE_STR_CAP) {
                                ulexec_release_scratch(csc);
                                ret = -U_ENOMEM;
                                break;
                            }
                            q_offs[q_tail++] = (uint32_t)str_pos;
                            u_memcpy(str_buf + str_pos, csc->path_a, child_len + 1U);
                            str_pos += child_len + 1U;
                        }
                        ulexec_release_scratch(csc);
                    }
                    if (ret < 0) break;
                }
                raw_syscall(U_NR_close, lower_dfd, 0, 0, 0, 0, 0);
            }
            if (l_opq) break;
            layer_ord++;
        }

        ovl_hset_free(&hs);
        raw_syscall(U_NR_close, upper_dfd, 0, 0, 0, 0, 0);
        if (ret < 0) {
            break;
        }
    }

    /* Post-pass bottom-up: mark each copied upper dir opaque FIRST (zero TOCTOU
     * lowerdir resurrection window), then clean stale .wh.* keeping .wh..wh..opq. */
    if (ret == 0) {
        ulexec_scratch_t *sc = ulexec_acquire_scratch();
        if (!sc) {
            ret = -U_ENOMEM;
        } else {
            for (uint32_t idx = q_tail; idx > 0U; idx--) {
                const char *dv = str_buf + q_offs[idx - 1U];
                size_t dvlen = u_strlen(dv);
                size_t uhost_len = 0U;
                if (ovl_join_upper(dv, dvlen, sc->path_a, sizeof(sc->path_a), &uhost_len) == 0 &&
                    ovl_build_opq_for_dir(sc->path_a, uhost_len, sc->path_b, sizeof(sc->path_b)) == 0) {
                    int te = ovl_touch_marker(sc->path_b);
                    if (te < 0 && ret == 0) {
                        ret = te;
                    }
                }
                ovl_dir_remove_wh_children_vpath(dv, dvlen, 1);
            }
            ulexec_release_scratch(sc);
        }
    }

    if (q_tail > 0U) {
        vfs_cache_invalidate_paths(1, 0);
    }
    raw_syscall(U_NR_munmap, mr, (long)OVL_TREE_ARENA_SZ, 0, 0, 0, 0);
    return ret;
}

long vfs_overlay_rename(
    const char  *old_vpath,
    const char  *old_host,
    const char  *new_vpath,
    const char  *new_host,
    unsigned int flags
) {
    if ((flags & ~(U_RENAME_NOREPLACE | U_RENAME_EXCHANGE)) != 0U) {
        return -U_EINVAL;
    }
    if ((flags & U_RENAME_NOREPLACE) && (flags & U_RENAME_EXCHANGE)) {
        return -U_EINVAL;
    }

    int old_in_ovl = vfs_is_overlay_vpath(old_vpath);
    int new_in_ovl = vfs_is_overlay_vpath(new_vpath);
    if (!old_in_ovl && !new_in_ovl) {
        return -U_EINVAL;
    }

    size_t old_vlen = vfs_trim_len(old_vpath);
    size_t new_vlen = vfs_trim_len(new_vpath);
    if ((old_in_ovl && old_vlen <= 1U) || (new_in_ovl && new_vlen <= 1U)) {
        return -U_EBUSY;
    }

    ovl_loc_t old_loc = OVL_NONE;
    uint32_t  old_mode = 0U;
    uint16_t  old_anc_lmask = 0U;
    if (old_in_ovl) {
        int e = ovl_lookup_vpath_ex(old_vpath, old_vlen, &old_loc, &old_mode, NULL, NULL,
                                    NULL, &old_anc_lmask, NULL, NULL);
        if (e < 0) return e;
        if (old_loc == OVL_NONE || old_loc == OVL_WHITEOUT) return -U_ENOENT;
    } else {
        struct u_stat st;
        long sr = vfs_rel_newfstatat(old_host, &st, U_AT_SYMLINK_NOFOLLOW);
        if (sr < 0) return sr;
        old_mode = st.st_mode;
    }

    ovl_loc_t new_loc = OVL_NONE;
    uint32_t  new_mode = 0U;
    uint16_t  new_self_lmask = 0U;
    int       new_exists = 0;
    if (new_in_ovl) {
        int e = ovl_lookup_vpath_ex(new_vpath, new_vlen, &new_loc, &new_mode, NULL, NULL,
                                    NULL, NULL, &new_self_lmask, NULL);
        if (e < 0) return e;
        new_exists = (new_loc == OVL_UPPER || new_loc == OVL_LOWER) ? 1 : 0;
    } else {
        struct u_stat st;
        if (vfs_rel_newfstatat(new_host, &st, U_AT_SYMLINK_NOFOLLOW) == 0) {
            new_exists = 1;
            new_mode = st.st_mode;
        }
    }

    int old_is_dir = ((old_mode & VFS_S_IFMT) == VFS_S_IFDIR) ? 1 : 0;
    int new_is_dir = (new_exists && (new_mode & VFS_S_IFMT) == VFS_S_IFDIR) ? 1 : 0;

    size_t old_hlen = old_host ? u_strlen(old_host) : 0U;
    size_t new_hlen = new_host ? u_strlen(new_host) : 0U;
    size_t old_rlen = old_vpath ? u_strlen(old_vpath) : 0U;
    size_t new_rlen = new_vpath ? u_strlen(new_vpath) : 0U;
    int old_has_slash = ((old_vlen > 1U && old_rlen > 1U && old_vpath[old_rlen - 1U] == '/') ||
                         (old_hlen > 1U && old_host[old_hlen - 1U] == '/')) ? 1 : 0;
    int new_has_slash = ((new_vlen > 1U && new_rlen > 1U && new_vpath[new_rlen - 1U] == '/') ||
                         (new_hlen > 1U && new_host[new_hlen - 1U] == '/')) ? 1 : 0;

    if ((old_has_slash || (!(flags & U_RENAME_EXCHANGE) && new_has_slash)) && !old_is_dir) {
        return -U_ENOTDIR;
    }
    if (flags & U_RENAME_EXCHANGE) {
        if (!new_exists) {
            return -U_ENOENT;
        }
        if (new_has_slash && !new_is_dir) {
            return -U_ENOTDIR;
        }
    }
    if ((flags & U_RENAME_NOREPLACE) && new_exists) {
        return -U_EEXIST;
    }
    if (new_has_slash && new_exists && !new_is_dir) {
        return -U_ENOTDIR;
    }
    if (old_vlen == new_vlen && u_memcmp(old_vpath, new_vpath, old_vlen) == 0) {
        return 0;
    }

    if (!(flags & U_RENAME_EXCHANGE) && new_exists) {
        if (old_is_dir && !new_is_dir) {
            return -U_ENOTDIR;
        }
        if (!old_is_dir && new_is_dir) {
            return -U_EISDIR;
        }
    }
    if (old_is_dir && vfs_prefix_match(new_vpath, new_vlen, old_vpath, old_vlen)) {
        return -U_EINVAL;
    }

    /* Validate destination directory emptiness BEFORE copying up source tree! */
    if (new_in_ovl && !(flags & U_RENAME_EXCHANGE) && new_exists && new_is_dir) {
        int empty = ovl_dir_is_empty(new_vpath, new_self_lmask);
        if (empty < 0) return empty;
        if (!empty) return -U_ENOTEMPTY;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    long ret = 0;
    char *eff_old = sc->path_a;
    char *eff_new = sc->path_b;
    size_t eff_new_len = 0U;
    int moved_dst_backup = 0;

    if (old_in_ovl) {
        if (old_is_dir) {
            ret = ovl_copy_up_dir_tree(old_vpath, old_vlen);
            if (ret < 0) goto out;
            ret = ovl_join_upper(old_vpath, old_vlen, eff_old, sizeof(sc->path_a), NULL);
            if (ret < 0) goto out;
        } else if (old_loc == OVL_LOWER) {
            ret = ovl_copy_up_single(old_vpath, 0, eff_old, sizeof(sc->path_a));
            if (ret < 0) goto out;
        } else {
            ret = ovl_join_upper(old_vpath, old_vlen, eff_old, sizeof(sc->path_a), NULL);
            if (ret < 0) goto out;
        }
    } else {
        u_strcpy_safe(eff_old, sizeof(sc->path_a), old_host);
    }

    if (new_in_ovl) {
        if (flags & U_RENAME_EXCHANGE) {
            if (new_is_dir) {
                ret = ovl_copy_up_dir_tree(new_vpath, new_vlen);
                if (ret < 0) goto out;
                ret = ovl_join_upper(new_vpath, new_vlen, eff_new, sizeof(sc->path_b), &eff_new_len);
                if (ret < 0) goto out;
            } else if (new_loc == OVL_LOWER) {
                ret = ovl_copy_up_single(new_vpath, 0, eff_new, sizeof(sc->path_b));
                if (ret < 0) goto out;
                eff_new_len = u_strlen(eff_new);
            } else {
                ret = ovl_join_upper(new_vpath, new_vlen, eff_new, sizeof(sc->path_b), &eff_new_len);
                if (ret < 0) goto out;
            }
        } else {
            ret = ovl_ensure_parent_dirs(new_vpath);
            if (ret < 0) goto out;
            ret = ovl_join_upper(new_vpath, new_vlen, eff_new, sizeof(sc->path_b), &eff_new_len);
            if (ret < 0) goto out;
            if (new_exists && new_is_dir && new_loc == OVL_UPPER) {
                /* Move existing empty upper dir to a temporary backup sibling
                 * instead of deleting it before renameat(), so -EXDEV/-EACCES restores it! */
                ret = ovl_build_tmp_sibling(eff_new, eff_new_len, sc->path_c, sizeof(sc->path_c));
                if (ret < 0) goto out;
                long br = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)eff_new,
                                      U_AT_FDCWD, (long)(uintptr_t)sc->path_c, 0, 0);
                if (br == -U_EACCES && vfs_is_fakeroot_zero()) {
                    br = vfs_fakeroot_retry_renameat(eff_new, sc->path_c, 0U);
                }
                if (br < 0) {
                    ret = br;
                    goto out;
                }
                moved_dst_backup = 1;
            }
        }
    } else {
        u_strcpy_safe(eff_new, sizeof(sc->path_b), new_host);
        eff_new_len = u_strlen(eff_new);
    }

    int dst_had_shadow = 0;
    int is_exchange    = (flags & U_RENAME_EXCHANGE) ? 1 : 0;
    int fake_root_0    = vfs_is_fakeroot_zero();
    if (!is_exchange && !moved_dst_backup && u_strcmp(eff_old, eff_new) != 0) {
        dst_had_shadow = vnet_pre_unlink_shadow(eff_new, sc->misc, 160U);
    }

    if (is_exchange || !vfs_uphl_try_crossdir_rename(eff_old, eff_new, flags, &ret)) {
        ret = vfs_raw_rename_flags(eff_old, eff_new, flags);
        if (ret == -U_EACCES && fake_root_0) {
            ret = vfs_fakeroot_retry_renameat(eff_old, eff_new, flags);
        }
    }

    if (ret < 0 && moved_dst_backup) {
        /* Roll back temporary backup directory intact on rename failure! */
        long rb = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)sc->path_c,
                              U_AT_FDCWD, (long)(uintptr_t)eff_new, 0, 0);
        if (rb == -U_EACCES && fake_root_0) {
            (void)vfs_fakeroot_retry_renameat(sc->path_c, eff_new, 0U);
        }
    }

    if (ret == 0) {
        vfs_cache_invalidate_paths(1, 1);
        if (moved_dst_backup) {
            int doflags = U_O_RDONLY | U_O_DIRECTORY | VFS_O_NOFOLLOW | U_O_CLOEXEC;
            long bdfd = vfs_rel_openat(sc->path_c, doflags, 0);
            if (bdfd == -U_EACCES && fake_root_0) {
                bdfd = vfs_fakeroot_openat_retry(sc->path_c, doflags, 0);
            }
            if (bdfd >= 0) {
                ovl_dir_remove_wh_children_dfd((int)bdfd, 0);
                raw_syscall(U_NR_close, bdfd, 0, 0, 0, 0, 0);
            }
            long ur = vfs_rel_unlinkat(sc->path_c, U_AT_REMOVEDIR);
            if (ur == -U_EACCES && fake_root_0) {
                (void)vfs_fakeroot_retry_unlinkat(sc->path_c, U_AT_REMOVEDIR);
            }
        }

        if (is_exchange) {
            vnet_on_exchange_shadow(eff_old, old_vpath, eff_new, new_vpath);
            /* On mount <-> overlay RENAME_EXCHANGE, whichever directory landed on
             * the overlay side may now cover lowerdir entries without whiteouts -> mark opaque! */
            if (new_in_ovl && !old_in_ovl && old_is_dir) {
                if (ovl_build_opq_for_dir(eff_new, eff_new_len,
                                          sc->path_c, sizeof(sc->path_c)) == 0) {
                    ovl_touch_marker(sc->path_c);
                }
            }
            if (old_in_ovl && !new_in_ovl && new_is_dir) {
                size_t eff_old_len = u_strlen(eff_old);
                if (ovl_build_opq_for_dir(eff_old, eff_old_len,
                                          sc->path_c, sizeof(sc->path_c)) == 0) {
                    ovl_touch_marker(sc->path_c);
                }
            }
        } else {
            if (dst_had_shadow) {
                vnet_cleanup_shadow_file(sc->misc);
            }
            vnet_on_rename_shadow(eff_old, NULL, eff_new, new_vpath);

            if (new_in_ovl) {
                /* When renaming a directory from a bind-mount into OverlayFS,
                 * mark eff_new opaque BEFORE clearing .wh.<new_base> so lowerdir children
                 * at new_vpath never bleed through! */
                if (!old_in_ovl && old_is_dir) {
                    if (ovl_build_opq_for_dir(eff_new, eff_new_len,
                                              sc->path_c, sizeof(sc->path_c)) == 0) {
                        ovl_touch_marker(sc->path_c);
                    }
                }
                ovl_clear_whiteout_vpath(new_vpath);
            }
            if (old_in_ovl && old_anc_lmask != 0U &&
                ovl_any_lower_exists_mask(old_vpath, old_vlen, old_anc_lmask, NULL)) {
                if (ovl_ensure_parent_dirs(old_vpath) == 0 &&
                    ovl_build_wh_for_vpath(old_vpath, old_vlen,
                                           sc->path_c, sizeof(sc->path_c)) == 0) {
                    ovl_touch_marker(sc->path_c);
                }
            }
        }
        vfs_cache_invalidate_paths(1, 1);
    }

out:
    ulexec_release_scratch(sc);
    return ret;
}

/* =========================================================================
 * Merged getdents64 Directory Stream Builder & FD Lifecycle
 * ========================================================================= */

static long ovl_create_merged_backing_fd(void) {
    long mfd = raw_syscall(U_NR_memfd_create, (long)(uintptr_t)"tdovl_dir",
                           1L /* MFD_CLOEXEC */, 0, 0, 0, 0);
    if (mfd >= 0) {
        return mfd;
    }

    /* Fallback for Android SELinux kernels blocking memfd_create:
     * create an unlinked temp file in shm_dir or upper_dir. */
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    const char *base_dir = (g_state.cfg.shm_dir[0] == '/')
                           ? g_state.cfg.shm_dir : g_state.cfg.upper_dir;
    size_t blen = vfs_trim_len(base_dir);
    long pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    uint32_t seq = u_atomic_inc_u32(&g_ovl_tmp_seq);

    long fd = -U_EINVAL;
    for (uint32_t attempt = 0U; attempt < 8U; attempt++) {
        char pbuf[16];
        char sbuf[16];
        u_fmt_int((int)pid, pbuf, sizeof(pbuf));
        u_fmt_uint(seq + attempt, sbuf, sizeof(sbuf));
        size_t pl = u_strlen(pbuf);
        size_t sl = u_strlen(sbuf);
        size_t sep = (blen == 1U && base_dir[0] == '/') ? 0U : 1U;
        if (blen + sep + 11U + pl + 1U + sl + 1U > sizeof(sc->path_a)) {
            fd = -U_ENAMETOOLONG;
            break;
        }
        size_t pos = 0U;
        u_memcpy(sc->path_a, base_dir, blen);
        pos = blen;
        if (sep) sc->path_a[pos++] = '/';
        u_memcpy(sc->path_a + pos, ".tdovl_tmp_", 11U);
        pos += 11U;
        u_memcpy(sc->path_a + pos, pbuf, pl);
        pos += pl;
        sc->path_a[pos++] = '_';
        u_memcpy(sc->path_a + pos, sbuf, sl + 1U);

        fd = vfs_rel_openat(sc->path_a,
                            U_O_RDWR | U_O_CREAT | VFS_O_EXCL | VFS_O_NOFOLLOW | U_O_CLOEXEC,
                            0600);
        if (fd >= 0) {
            vfs_rel_unlinkat(sc->path_a, 0);
            break;
        }
        if (fd != -U_EEXIST) {
            break;
        }
    }
    ulexec_release_scratch(sc);
    return fd;
}

typedef struct {
    int     fd;
    char   *buf;
    size_t  cap;
    size_t  used;
    int64_t total;
    int     err;
} ovl_dir_writer_t;

static void ovl_dw_flush(ovl_dir_writer_t *w) {
    if (w->err < 0 || w->used == 0U) {
        return;
    }
    long r = vfs_write_all(w->fd, w->buf, w->used);
    if (r < 0) {
        w->err = (int)r;
    }
    w->used = 0U;
}

static void ovl_dw_emit(
    ovl_dir_writer_t *w,
    uint64_t          d_ino,
    uint8_t           d_type,
    const char       *name,
    size_t            nlen
) {
    if (w->err < 0) {
        return;
    }
    uint16_t reclen = (uint16_t)((19U + nlen + 1U + 7U) & ~7U);
    if (reclen > w->cap) {
        return;
    }
    if (w->used + reclen > w->cap) {
        ovl_dw_flush(w);
        if (w->err < 0) {
            return;
        }
    }
    uint8_t *dst = (uint8_t *)(w->buf + w->used);
    u_memset(dst, 0, reclen);
    int64_t next_off = w->total + (int64_t)reclen;
    u_memcpy(dst + 0,  &d_ino,    8U);
    u_memcpy(dst + 8,  &next_off, 8U);
    u_memcpy(dst + 16, &reclen,   2U);
    dst[18] = d_type;
    u_memcpy(dst + 19, name, nlen);
    dst[19U + nlen] = '\0';

    w->used  += reclen;
    w->total = next_off;
}

static __attribute__((noinline)) long ovl_build_merged_dir(
    int         dir_fd,
    uint64_t    expected_dev,
    uint64_t    expected_ino,
    const char *vpath,
    int64_t    *out_size
) {
    *out_size = 0;
    size_t vlen = vfs_trim_len(vpath);

    int self_opq = 0;
    uint16_t self_lmask = 0U;
    ovl_loc_t loc = OVL_NONE;
    int err = ovl_lookup_vpath_ex(vpath, vlen, &loc, NULL, NULL, &self_opq,
                                  NULL, NULL, &self_lmask, NULL);
    if (err < 0) {
        return err;
    }

    /* Create a unique fresh backing FD; relocation to OVL_MERGED_FD band
     * happens atomically inside g_ovl_dir_lock ONLY for the winning thread! */
    long mfd = ovl_create_merged_backing_fd();
    if (mfd < 0) {
        return mfd;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
        return -U_ENOMEM;
    }

    ovl_dir_writer_t writer;
    writer.fd    = (int)mfd;
    writer.buf   = sc->path_c;
    writer.cap   = sizeof(sc->path_c);
    writer.used  = 0U;
    writer.total = 0;
    writer.err   = 0;

    int seen_dot      = 0;
    int seen_dotdot   = 0;
    int check_uphl_dt = (g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM) ? 1 : 0;

    /* Open upper + all eligible lower layers in self_lmask strictly with
     * O_NOFOLLOW | O_DIRECTORY on EVERY component, and verify (st_dev, st_ino) matches
     * the caller's open dir_fd across ANY opened layer so stale-vpath / symlink-swap TOCTOU
     * can NEVER list host directories outside rootfs/lowers/upper! */
    int layer_dfds[1 + ULEXEC_MAX_OVL_LOWERS];
    int n_open = 0;

    long upper_dfd = ovl_open_dir_nofollow(g_state.cfg.upper_dir, vpath, vlen);
    int bad_upper  = (upper_dfd == -U_ELOOP || upper_dfd == -U_ENOTDIR) ? 1 : 0;
    if (upper_dfd >= 0) {
        layer_dfds[n_open++] = (int)upper_dfd;
    }
    if (!self_opq && !bad_upper) {
        uint16_t m = self_lmask;
        while (m != 0U && n_open < (int)(1 + ULEXEC_MAX_OVL_LOWERS)) {
            uint32_t li = 0U;
            while (((m >> li) & 1U) == 0U) {
                li++;
            }
            m &= (uint16_t)~(1U << li);
            long ldfd = ovl_open_dir_nofollow(ovl_lower_path(li), vpath, vlen);
            if (ldfd >= 0) {
                layer_dfds[n_open++] = (int)ldfd;
            }
        }
    }

    int identity_match = 0;
    struct u_stat ust;
    for (int i = 0; i < n_open; i++) {
        if (raw_syscall(U_NR_fstat, (long)layer_dfds[i], (long)(uintptr_t)&ust, 0, 0, 0, 0) == 0 &&
            ust.st_dev == expected_dev && ust.st_ino == expected_ino) {
            identity_match = 1;
            break;
        }
    }

    if (!identity_match || bad_upper) {
        /* Directory was renamed/unlinked/replaced after open(): read ONLY the
         * actual open dir_fd inode directly while stripping .wh.* / .tdovl_tmp_*. */
        for (int i = 0; i < n_open; i++) {
            raw_syscall(U_NR_close, (long)layer_dfds[i], 0, 0, 0, 0, 0);
        }
        raw_syscall(U_NR_lseek, dir_fd, 0, U_SEEK_SET, 0, 0, 0);
        for (;;) {
            long nread = raw_syscall(U_NR_getdents64, dir_fd, (long)(uintptr_t)sc->misc,
                                     (long)sizeof(sc->misc), 0, 0, 0);
            if (nread <= 0) {
                break;
            }
            long pos = 0;
            while (pos + 19L < nread) {
                uint16_t reclen = 0;
                uint64_t d_ino  = 0;
                u_memcpy(&d_ino,  sc->misc + pos + 0,  8U);
                u_memcpy(&reclen, sc->misc + pos + 16, 2U);
                if (reclen < 20U || pos + (long)reclen > nread) {
                    break;
                }
                uint8_t d_type = (uint8_t)sc->misc[pos + 18];
                const char *dname = sc->misc + pos + 19;
                pos += (long)reclen;
                if (ovl_is_hidden_name(dname) || vfs_is_hidden_dentry(dname)) {
                    continue;
                }
                if (check_uphl_dt && d_type == 10U /* DT_LNK */ &&
                    vfs_uphl_fixup_dirent(dir_fd, dname, sc->path_b, sizeof(sc->path_b), &d_ino)) {
                    d_type = 8U; /* DT_REG */
                }
                ovl_dw_emit(&writer, d_ino, d_type, dname, u_strlen(dname));
            }
        }
        ovl_dw_flush(&writer);
        ulexec_release_scratch(sc);
        if (writer.err < 0) {
            raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
            return (long)writer.err;
        }
        *out_size = writer.total;
        return mfd;
    }

    /* #7 O(N) Hash-Table Single-Pass Top-Down Merge (0 per-entry newfstatat!).
     * Fast-path: when only 1 layer directory exists, stream directly with 0 mmap! */
    ovl_hset_t hs;
    int use_hs = (n_open > 1) ? 1 : 0;
    if (use_hs) {
        int he = ovl_hset_init(&hs, 2048U, 32768U);
        if (he < 0) {
            for (int i = 0; i < n_open; i++) {
                raw_syscall(U_NR_close, (long)layer_dfds[i], 0, 0, 0, 0, 0);
            }
            ulexec_release_scratch(sc);
            raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
            return (long)he;
        }
    }

    for (int li = 0; li < n_open && writer.err == 0; li++) {
        int dfd = layer_dfds[li];
        int layer_opq = 0;
        for (;;) {
            long nread = raw_syscall(U_NR_getdents64, (long)dfd, (long)(uintptr_t)sc->misc,
                                     (long)sizeof(sc->misc), 0, 0, 0);
            if (nread <= 0) {
                break;
            }
            long pos = 0;
            while (pos + 19L < nread) {
                uint16_t reclen = 0;
                uint64_t d_ino  = 0;
                u_memcpy(&d_ino,  sc->misc + pos + 0,  8U);
                u_memcpy(&reclen, sc->misc + pos + 16, 2U);
                if (reclen < 20U || pos + (long)reclen > nread) {
                    break;
                }
                uint8_t d_type = (uint8_t)sc->misc[pos + 18];
                const char *dname = sc->misc + pos + 19;
                pos += (long)reclen;

                if (u_strcmp(dname, ".wh..wh..opq") == 0) {
                    layer_opq = 1;
                    continue;
                }
                if (u_strncmp(dname, ".wh.", 4U) == 0) {
                    if (use_hs && dname[4] != '\0') {
                        int mr = ovl_hset_mark(&hs, dname + 4, u_strlen(dname + 4),
                                               (uint8_t)li, 1);
                        if (mr < 0) {
                            writer.err = mr;
                            break;
                        }
                    }
                    continue;
                }
                if (ovl_is_hidden_name(dname) || vfs_is_hidden_dentry(dname)) {
                    continue;
                }
                size_t nlen = u_strlen(dname);
                if (nlen == 1U && dname[0] == '.') {
                    if (seen_dot) continue;
                    seen_dot = 1;
                } else if (nlen == 2U && dname[0] == '.' && dname[1] == '.') {
                    if (seen_dotdot) continue;
                    seen_dotdot = 1;
                } else if (use_hs) {
                    int mr = ovl_hset_mark(&hs, dname, nlen, (uint8_t)li, 0);
                    if (mr < 0) {
                        writer.err = mr;
                        break;
                    }
                    if (mr == 0) {
                        continue;
                    }
                }
                if (check_uphl_dt && d_type == 10U /* DT_LNK */ &&
                    !(nlen == 1U && dname[0] == '.') &&
                    !(nlen == 2U && dname[0] == '.' && dname[1] == '.') &&
                    vfs_uphl_fixup_dirent(dfd, dname, sc->path_b, sizeof(sc->path_b), &d_ino)) {
                    d_type = 8U; /* DT_REG */
                }
                ovl_dw_emit(&writer, d_ino, d_type, dname, nlen);
                if (writer.err < 0) {
                    break;
                }
            }
            if (writer.err < 0) {
                break;
            }
        }
        if (layer_opq) {
            break;
        }
    }

    if (use_hs) {
        ovl_hset_free(&hs);
    }
    for (int i = 0; i < n_open; i++) {
        raw_syscall(U_NR_close, (long)layer_dfds[i], 0, 0, 0, 0, 0);
    }

    ovl_dw_flush(&writer);
    ulexec_release_scratch(sc);

    if (writer.err < 0) {
        raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
        return (long)writer.err;
    }
    *out_size = writer.total;
    return mfd;
}

/*
 * Shared overlay directory preparation for both getdents64() and legacy getdents().
 * Returns:
 *   1 : overlay directory ready (*out_slot, *out_mfd, *out_pos, *out_size, *out_st set)
 *   0 : fd is NOT an overlay directory (caller should forward to native kernel)
 *  <0 : negative errno (-EBADF for O_PATH, -ENOTDIR, -ENOMEM, etc.)
 */
static __attribute__((noinline)) int ovl_prepare_dir_stream(
    int            fd,
    int           *out_slot,
    int           *out_mfd,
    int64_t       *out_pos,
    int64_t       *out_size,
    struct u_stat *out_st
) {
    ovl_mfd_reap_fork_unlocked();
    ovl_reap_stale_untrapped_dirs();

    /* Reject O_PATH directory FDs with -EBADF (matching Linux kernel). */
    long fl = raw_syscall(U_NR_fcntl, (long)fd, 3L /* F_GETFL */, 0, 0, 0, 0);
    if (fl < 0) {
        return (int)fl;
    }
    if ((fl & U_O_PATH) != 0L) {
        return -U_EBADF;
    }

    long sr = raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)out_st, 0, 0, 0, 0);
    if (sr < 0) {
        return (int)sr;
    }
    if ((out_st->st_mode & VFS_S_IFMT) != VFS_S_IFDIR) {
        return -U_ENOTDIR;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    char *vpath_buf = sc->path_a;
    vpath_buf[0] = '\0';

    int slot = -1;
    int merged_fd = -1;
    int64_t pos = 0;
    int64_t total_size = 0;
    int stale_mfd = -1;
    int pin_err = 0;
    uint64_t saved_mask;

    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    int cap = g_ovl_dir_cap;
    int eof_hit = 0;
    for (int i = 0; i < cap; i++) {
        ovl_dir_slot_t *s = ovl_slot_ptr(i);
        if (s && s->in_use && s->dir_fd == fd) {
            if (s->st_dev == out_st->st_dev &&
                s->st_ino == out_st->st_ino) {
                slot       = i;
                merged_fd  = s->merged_fd;
                pos        = s->pos;
                total_size = s->size;
                eof_hit    = (s->eof_returned ||
                              (s->size > 0 && s->pos >= s->size) ||
                              (merged_fd >= 0 && (s->pos < 0 || s->pos >= s->size))) ? 1 : 0;
                if (eof_hit) {
                    merged_fd = -1;
                } else if (merged_fd >= 0) {
                    if (!ovl_mfd_pin_locked(merged_fd)) {
                        pin_err   = -U_ENOMEM;
                        merged_fd = -1;
                    }
                } else {
                    char *vp = ovl_slot_vpath(i);
                    if (vp) {
                        u_strcpy_safe(vpath_buf, OVL_DIR_VPATH_CAP, vp);
                    }
                }
            } else {
                stale_mfd    = ovl_mfd_retire_locked(s->merged_fd);
                s->in_use    = 0;
                s->merged_fd = -1;
                ovl_recount_dirs_locked();
            }
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

    if (stale_mfd >= 0) {
        raw_syscall(U_NR_close, stale_mfd, 0, 0, 0, 0, 0);
    }
    if (pin_err < 0) {
        ulexec_release_scratch(sc);
        return pin_err;
    }

    /* If fd was not tracked yet (e.g. inherited, dup()'d, or evicted while unread), probe /proc/self/fd. */
    if (slot < 0) {
        char fd_path[48];
        u_memcpy(fd_path, "/proc/self/fd/", 14U);
        u_fmt_int(fd, fd_path + 14, sizeof(fd_path) - 14U);
        long rl = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)fd_path,
                              (long)(uintptr_t)sc->path_b, (long)(sizeof(sc->path_b) - 1U), 0, 0);
        int is_ovl = 0;
        if (rl > 0 && rl < (long)(sizeof(sc->path_b) - 1U) && sc->path_b[0] == '/') {
            sc->path_b[rl] = '\0';
            if (vfs_host_to_virtual(sc->path_b, sc->path_c, sizeof(sc->path_c)) == 0 &&
                vfs_is_overlay_vpath(sc->path_c)) {
                is_ovl = 1;
                u_strcpy_safe(vpath_buf, OVL_DIR_VPATH_CAP, sc->path_c);
            }
        }
        if (!is_ovl) {
            ulexec_release_scratch(sc);
            return 0;
        }
        ovl_dir_track_fd(fd, vpath_buf, 0, 0);
        if (!ulexec_is_ovl_dir_band_fd(fd)) {
            seccomp_install_ovl_dir_oob_lseek_trap();
        }
        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        cap = g_ovl_dir_cap;
        for (int i = 0; i < cap; i++) {
            ovl_dir_slot_t *s = ovl_slot_ptr(i);
            if (s && s->in_use && s->dir_fd == fd &&
                s->st_dev == out_st->st_dev &&
                s->st_ino == out_st->st_ino) {
                slot       = i;
                merged_fd  = s->merged_fd;
                pos        = s->pos;
                total_size = s->size;
                eof_hit    = (s->eof_returned ||
                              (s->size > 0 && s->pos >= s->size) ||
                              (merged_fd >= 0 && (s->pos < 0 || s->pos >= s->size))) ? 1 : 0;
                if (eof_hit) {
                    merged_fd = -1;
                } else if (merged_fd >= 0) {
                    if (!ovl_mfd_pin_locked(merged_fd)) {
                        pin_err   = -U_ENOMEM;
                        merged_fd = -1;
                    }
                }
                break;
            }
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
        if (pin_err < 0) {
            ulexec_release_scratch(sc);
            return pin_err;
        }
        if (slot < 0) {
            /* All 4096 slots actively mid-stream: never fall back to raw getdents64 (which
             * would leak .wh.*); return -ENOMEM fail-closed. */
            ulexec_release_scratch(sc);
            return -U_ENOMEM;
        }
    }

    if (merged_fd < 0 && !eof_hit) {
        int64_t built_size = 0;
        long new_mfd = ovl_build_merged_dir(fd, out_st->st_dev, out_st->st_ino,
                                            vpath_buf, &built_size);
        if (new_mfd < 0) {
            ulexec_release_scratch(sc);
            return (int)new_mfd;
        }
        if (new_mfd < (long)OVL_DIR_FD_BASE || new_mfd > (long)OVL_FD_BAND_END) {
            int hfd = ovl_try_dup_to_band((int)new_mfd, U_F_DUPFD_CLOEXEC,
                                          OVL_MERGED_FD_BASE, slot);
            if (hfd < 0) {
                hfd = ovl_try_dup_to_band((int)new_mfd, U_F_DUPFD_CLOEXEC,
                                          OVL_DIR_FD_BASE, slot);
            }
            if (hfd >= 0) {
                raw_syscall(U_NR_close, new_mfd, 0, 0, 0, 0, 0);
                new_mfd = (long)hfd;
            }
        }
        int close_after_unlock = -1;
        int slot_gone = 0;
        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        ovl_dir_slot_t *s = ovl_slot_ptr(slot);
        if (s && s->in_use && s->dir_fd == fd &&
            s->st_dev == out_st->st_dev &&
            s->st_ino == out_st->st_ino) {
            int slot_eof = (s->eof_returned || (s->size > 0 && s->pos >= s->size)) ? 1 : 0;
            if (slot_eof) {
                close_after_unlock = (int)new_mfd;
                merged_fd          = -1;
                pos                = s->pos;
                total_size         = s->size;
            } else if (s->merged_fd < 0) {
                if (s->pos < 0 || s->pos >= built_size) {
                    s->merged_fd = (int)new_mfd;
                    s->size      = built_size;
                    merged_fd    = -1;
                    total_size   = built_size;
                    pos          = s->pos;
                } else if (ovl_mfd_pin_locked((int)new_mfd)) {
                    s->merged_fd = (int)new_mfd;
                    s->size      = built_size;
                    merged_fd    = (int)new_mfd;
                    total_size   = built_size;
                    pos          = s->pos;
                } else {
                    close_after_unlock = (int)new_mfd;
                    merged_fd          = -1;
                    pin_err            = -U_ENOMEM;
                }
            } else {
                close_after_unlock = (int)new_mfd;
                total_size         = s->size;
                pos                = s->pos;
                if (pos < 0 || pos >= total_size) {
                    merged_fd = -1;
                } else if (ovl_mfd_pin_locked(s->merged_fd)) {
                    merged_fd = s->merged_fd;
                } else {
                    merged_fd = -1;
                    pin_err   = -U_ENOMEM;
                }
            }
        } else {
            close_after_unlock = (int)new_mfd;
            merged_fd          = -1;
            slot_gone          = 1;
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

        if (close_after_unlock >= 0) {
            raw_syscall(U_NR_close, close_after_unlock, 0, 0, 0, 0, 0);
        }
        if (pin_err < 0) {
            ulexec_release_scratch(sc);
            return pin_err;
        }
        if (slot_gone) {
            ulexec_release_scratch(sc);
            return -U_EBADF;
        }
    }

    ulexec_release_scratch(sc);
    *out_slot = slot;
    *out_mfd  = merged_fd;
    *out_pos  = pos;
    *out_size = total_size;
    return 1;
}

long vfs_overlay_getdents64(int fd, void *dirp, size_t count) {
    if (!vfs_overlay_active()) {
        return vfs_raw_getdents64_filtered(fd, dirp, count);
    }
    if (!dirp) {
        return -U_EFAULT;
    }

    int slot = -1;
    int merged_fd = -1;
    int64_t pos = 0;
    int64_t total_size = 0;
    struct u_stat st;
    int pr = ovl_prepare_dir_stream(fd, &slot, &merged_fd, &pos, &total_size, &st);
    if (pr < 0) {
        return (long)pr;
    }
    if (pr == 0) {
        return vfs_raw_getdents64_filtered(fd, dirp, count);
    }

    if (pos < 0 || pos >= total_size || merged_fd < 0) {
        int close_mfd = -1;
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        ovl_dir_slot_t *s = ovl_slot_ptr(slot);
        if (s && s->in_use && s->dir_fd == fd &&
            s->st_dev == st.st_dev && s->st_ino == st.st_ino &&
            ((merged_fd >= 0 && s->merged_fd == merged_fd) ||
             (merged_fd < 0 && s->pos == pos && s->size == total_size))) {
            s->eof_returned = 1U;
        }
        if (merged_fd >= 0) {
            close_mfd = ovl_mfd_unpin_locked(merged_fd);
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
        if (close_mfd >= 0) {
            raw_syscall(U_NR_close, close_mfd, 0, 0, 0, 0, 0);
        }
        return 0;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        int close_mfd = -1;
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        close_mfd = ovl_mfd_unpin_locked(merged_fd);
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
        if (close_mfd >= 0) {
            raw_syscall(U_NR_close, close_mfd, 0, 0, 0, 0, 0);
        }
        return -U_ENOMEM;
    }

    size_t written = 0U;
    int64_t cur_pos = pos;
    int need_more_space = 0;

    while (cur_pos < total_size && written < count) {
        size_t rem_file = (size_t)(total_size - cur_pos);
        size_t rem_user = count - written;
        size_t chunk = sizeof(sc->misc);
        if (chunk > rem_file) chunk = rem_file;
        if (chunk > rem_user) chunk = rem_user;
        if (chunk < 20U && rem_file >= 20U) {
            if (written == 0U) {
                need_more_space = 1;
            }
            break;
        }

        long nr = u_sys_pread64(merged_fd, sc->misc, chunk, (uint64_t)cur_pos);
        if (nr <= 0) {
            break;
        }

        size_t off = 0U;
        int fit_any = 0;
        while (off + 19U < (size_t)nr) {
            uint16_t reclen = 0;
            u_memcpy(&reclen, sc->misc + off + 16U, 2U);
            if (reclen < 20U || off + (size_t)reclen > (size_t)nr) {
                if (written == 0U && off == 0U) {
                    need_more_space = 1;
                }
                break;
            }
            if (written + (size_t)reclen > count) {
                if (written == 0U) {
                    need_more_space = 1;
                }
                break;
            }
            u_memcpy((uint8_t *)dirp + written, sc->misc + off, reclen);
            written += reclen;
            off     += reclen;
            cur_pos += (int64_t)reclen;
            fit_any  = 1;
        }
        if (!fit_any) {
            break;
        }
    }

    ulexec_release_scratch(sc);

    int close_mfd = -1;
    int extra_close_mfd = -1;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    if (!(written == 0U && need_more_space)) {
        ovl_dir_slot_t *s = ovl_slot_ptr(slot);
        if (s && s->in_use && s->dir_fd == fd &&
            s->st_dev == st.st_dev && s->st_ino == st.st_ino &&
            s->merged_fd == merged_fd) {
            s->pos = cur_pos;
            if (written == 0U && cur_pos >= total_size) {
                s->eof_returned = 1U;
            }
            if (cur_pos >= total_size &&
                (fd < OVL_DIR_FD_BASE || fd > OVL_FD_BAND_END)) {
                extra_close_mfd = ovl_mfd_retire_locked(s->merged_fd);
                s->merged_fd = -1;
            }
        }
    }
    close_mfd = ovl_mfd_unpin_locked(merged_fd);
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
    if (extra_close_mfd >= 0 && extra_close_mfd != close_mfd) {
        raw_syscall(U_NR_close, extra_close_mfd, 0, 0, 0, 0, 0);
    }
    if (close_mfd >= 0) {
        raw_syscall(U_NR_close, close_mfd, 0, 0, 0, 0, 0);
    }

    if (written == 0U && need_more_space) {
        return -U_EINVAL;
    }

    return (long)written;
}

#if defined(__x86_64__) || defined(__arm__)
/* Legacy non-64 SYS_getdents() translation from merged overlay stream. */
long vfs_overlay_getdents(int fd, void *dirp, size_t count) {
    if (!vfs_overlay_active()) {
        return vfs_raw_getdents_filtered(fd, dirp, count);
    }
    if (!dirp) {
        return -U_EFAULT;
    }

    int slot = -1;
    int merged_fd = -1;
    int64_t pos = 0;
    int64_t total_size = 0;
    struct u_stat st;
    int pr = ovl_prepare_dir_stream(fd, &slot, &merged_fd, &pos, &total_size, &st);
    if (pr < 0) {
        return (long)pr;
    }
    if (pr == 0) {
        return vfs_raw_getdents_filtered(fd, dirp, count);
    }

    if (pos < 0 || pos >= total_size || merged_fd < 0) {
        int close_mfd = -1;
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        ovl_dir_slot_t *s = ovl_slot_ptr(slot);
        if (s && s->in_use && s->dir_fd == fd &&
            s->st_dev == st.st_dev && s->st_ino == st.st_ino &&
            ((merged_fd >= 0 && s->merged_fd == merged_fd) ||
             (merged_fd < 0 && s->pos == pos && s->size == total_size))) {
            s->eof_returned = 1U;
        }
        if (merged_fd >= 0) {
            close_mfd = ovl_mfd_unpin_locked(merged_fd);
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
        if (close_mfd >= 0) {
            raw_syscall(U_NR_close, close_mfd, 0, 0, 0, 0, 0);
        }
        return 0;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        int close_mfd = -1;
        uint64_t saved_mask;
        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        close_mfd = ovl_mfd_unpin_locked(merged_fd);
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
        if (close_mfd >= 0) {
            raw_syscall(U_NR_close, close_mfd, 0, 0, 0, 0, 0);
        }
        return -U_ENOMEM;
    }

    size_t written = 0U;
    int64_t cur_pos = pos;
    int need_more_space = 0;
    const size_t align = sizeof(unsigned long);
    const size_t hdr_sz = 2U * sizeof(unsigned long) + sizeof(uint16_t);

    while (cur_pos < total_size && written < count) {
        size_t rem_file = (size_t)(total_size - cur_pos);
        size_t chunk = sizeof(sc->misc);
        if (chunk > rem_file) chunk = rem_file;

        long nr = u_sys_pread64(merged_fd, sc->misc, chunk, (uint64_t)cur_pos);
        if (nr <= 0) {
            break;
        }

        size_t off = 0U;
        int fit_any = 0;
        while (off + 19U < (size_t)nr) {
            uint64_t d_ino  = 0ULL;
            int64_t  d_off  = 0LL;
            uint16_t reclen64 = 0U;
            u_memcpy(&d_ino,    sc->misc + off + 0U,  8U);
            u_memcpy(&d_off,    sc->misc + off + 8U,  8U);
            u_memcpy(&reclen64, sc->misc + off + 16U, 2U);
            if (reclen64 < 20U || off + (size_t)reclen64 > (size_t)nr) {
                break;
            }
            uint8_t d_type = (uint8_t)sc->misc[off + 18U];
            const char *dname = sc->misc + off + 19U;
            size_t nlen = u_strlen(dname);
            /* struct linux_dirent: unsigned long d_ino, d_off; uint16_t d_reclen;
             * char d_name[]; '\0'; pad; uint8_t d_type at d_reclen - 1. */
            size_t rec_old = (hdr_sz + nlen + 2U + (align - 1U)) & ~(align - 1U);
            if (written + rec_old > count) {
                if (written == 0U) {
                    need_more_space = 1;
                }
                break;
            }
            uint8_t *dst = (uint8_t *)dirp + written;
            u_memset(dst, 0, rec_old);
            unsigned long o_ino = (unsigned long)d_ino;
            unsigned long o_off = (unsigned long)d_off;
            uint16_t      o_rec = (uint16_t)rec_old;
            u_memcpy(dst, &o_ino, sizeof(o_ino));
            u_memcpy(dst + sizeof(o_ino), &o_off, sizeof(o_off));
            u_memcpy(dst + 2U * sizeof(o_ino), &o_rec, sizeof(o_rec));
            u_memcpy(dst + hdr_sz, dname, nlen);
            dst[rec_old - 1U] = d_type;

            written += rec_old;
            off     += (size_t)reclen64;
            cur_pos += (int64_t)reclen64;
            fit_any  = 1;
        }
        if (!fit_any) {
            break;
        }
    }

    ulexec_release_scratch(sc);

    int close_mfd = -1;
    int extra_close_mfd = -1;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    if (!(written == 0U && need_more_space)) {
        ovl_dir_slot_t *s = ovl_slot_ptr(slot);
        if (s && s->in_use && s->dir_fd == fd &&
            s->st_dev == st.st_dev && s->st_ino == st.st_ino &&
            s->merged_fd == merged_fd) {
            s->pos = cur_pos;
            if (written == 0U && cur_pos >= total_size) {
                s->eof_returned = 1U;
            }
            if (cur_pos >= total_size &&
                (fd < OVL_DIR_FD_BASE || fd > OVL_FD_BAND_END)) {
                extra_close_mfd = ovl_mfd_retire_locked(s->merged_fd);
                s->merged_fd = -1;
            }
        }
    }
    close_mfd = ovl_mfd_unpin_locked(merged_fd);
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
    if (extra_close_mfd >= 0 && extra_close_mfd != close_mfd) {
        raw_syscall(U_NR_close, extra_close_mfd, 0, 0, 0, 0, 0);
    }
    if (close_mfd >= 0) {
        raw_syscall(U_NR_close, close_mfd, 0, 0, 0, 0, 0);
    }

    if (written == 0U && need_more_space) {
        return -U_EINVAL;
    }

    return (long)written;
}
#endif

long vfs_getdents64_filtered(int fd, void *dirp, size_t count) {
    if (vfs_overlay_is_tracked_dir(fd) || vfs_overlay_active()) {
        return vfs_overlay_getdents64(fd, dirp, count);
    }
    return vfs_raw_getdents64_filtered(fd, dirp, count);
}

#if defined(__x86_64__) || defined(__arm__)
long vfs_getdents_filtered(int fd, void *dirp, size_t count) {
    if (vfs_overlay_is_tracked_dir(fd) || vfs_overlay_active()) {
        return vfs_overlay_getdents(fd, dirp, count);
    }
    return vfs_raw_getdents_filtered(fd, dirp, count);
}
#endif

int vfs_overlay_is_tracked_dir(int fd) {
    if (!vfs_overlay_active() || fd < 0 ||
        u_atomic_load32_acq(&g_ovl_dir_count) == 0U) {
        return 0;
    }
    int found = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    int cap = g_ovl_dir_cap;
    for (int i = 0; i < cap; i++) {
        ovl_dir_slot_t *s = ovl_slot_ptr(i);
        if (s && s->in_use && s->dir_fd == fd) {
            found = 1;
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
    return found;
}

int64_t vfs_overlay_lseek(int fd, int64_t offset, int whence) {
    if (!vfs_overlay_active()) {
        goto native_lseek;
    }
    ovl_mfd_reap_fork_unlocked();
    ovl_reap_stale_untrapped_dirs();
    if (u_atomic_load32_acq(&g_ovl_dir_count) == 0U) {
        goto native_lseek;
    }
    struct u_stat st;
    long sr = raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)&st, 0, 0, 0, 0);
    if (sr < 0) {
        return (int64_t)sr;
    }

    int close_mfd = -1;
    int64_t ret = -U_EINVAL;
    int found = 0;
    uint64_t saved_mask;

    for (int pass = 0; pass < 2; pass++) {
        close_mfd = -1;
        ret = -U_EINVAL;
        found = 0;
        int need_materialize = 0;

        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        int cap = g_ovl_dir_cap;
        for (int i = 0; i < cap; i++) {
            ovl_dir_slot_t *s = ovl_slot_ptr(i);
            if (s && s->in_use && s->dir_fd == fd) {
                if (s->st_dev == st.st_dev && s->st_ino == st.st_ino) {
                    found = 1;
                    if (whence == U_SEEK_SET && offset == 0) {
                        /* rewinddir(): drop cached merged_fd so next getdents64 refreshes! */
                        close_mfd       = ovl_mfd_retire_locked(s->merged_fd);
                        s->merged_fd    = -1;
                        s->pos          = 0;
                        s->size         = 0;
                        s->eof_returned = 0U;
                        ret = 0;
                    } else if (whence == U_SEEK_SET && offset > 0) {
                        s->pos = offset;
                        if (s->size == 0 || offset < s->size) {
                            s->eof_returned = 0U;
                        }
                        ret = offset;
                    } else if (whence == U_SEEK_CUR) {
                        int64_t np = s->pos + offset;
                        if (np < 0) {
                            ret = -U_EINVAL;
                        } else {
                            s->pos = np;
                            if (s->size == 0 || np < s->size) {
                                s->eof_returned = 0U;
                            }
                            ret = np;
                        }
                    } else if (whence == U_SEEK_END) {
                        if (pass == 0 && s->merged_fd < 0 && s->size == 0) {
                            need_materialize = 1;
                        } else if (offset > 0 && s->size > 0x7fffffffffffffffLL - offset) {
                            ret = -U_EOVERFLOW;
                        } else {
                            int64_t np = s->size + offset;
                            if (np < 0) {
                                ret = -U_EINVAL;
                            } else {
                                s->pos = np;
                                s->eof_returned = (np >= s->size) ? 1U : 0U;
                                ret = np;
                            }
                        }
                    }
                } else {
                    close_mfd    = ovl_mfd_retire_locked(s->merged_fd);
                    s->in_use    = 0;
                    s->merged_fd = -1;
                    ovl_recount_dirs_locked();
                }
                break;
            }
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

        if (close_mfd >= 0) {
            raw_syscall(U_NR_close, close_mfd, 0, 0, 0, 0, 0);
        }
        if (!need_materialize) {
            break;
        }
        int m_slot = -1;
        int m_mfd  = -1;
        int64_t m_pos  = 0;
        int64_t m_size = 0;
        struct u_stat m_st;
        int pr = ovl_prepare_dir_stream(fd, &m_slot, &m_mfd, &m_pos, &m_size, &m_st);
        if (pr < 0) {
            return (int64_t)pr;
        }
        if (m_mfd >= 0) {
            int unpin_close = -1;
            u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
            unpin_close = ovl_mfd_unpin_locked(m_mfd);
            u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
            if (unpin_close >= 0) {
                raw_syscall(U_NR_close, unpin_close, 0, 0, 0, 0, 0);
            }
        }
        if (pr == 0) {
            goto native_lseek;
        }
    }
    if (!found) {
native_lseek:
#if defined(__arm__)
        {
            int64_t res64 = 0;
            long lr = raw_syscall(U_NR__llseek, fd,
                                  (long)(uint32_t)((uint64_t)offset >> 32),
                                  (long)(uint32_t)offset,
                                  (long)(uintptr_t)&res64, (long)whence, 0);
            return (lr < 0) ? (int64_t)lr : res64;
        }
#else
        return (int64_t)raw_syscall(U_NR_lseek, fd, (long)offset, (long)whence, 0, 0, 0);
#endif
    }
    if (whence == U_SEEK_SET && offset == 0) {
        raw_syscall(U_NR_lseek, fd, 0, U_SEEK_SET, 0, 0, 0);
    }
    return ret;
}

int vfs_overlay_is_internal_fd(int fd) {
    if (!vfs_overlay_active() || fd < 0) {
        return 0;
    }
    ovl_mfd_reap_fork_unlocked();
    if (u_atomic_load32_acq(&g_ovl_dir_count) == 0U &&
        u_atomic_load32_acq(&g_ovl_mfd_pin_count) == 0U) {
        return 0;
    }
    int is_int = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    int cap = g_ovl_dir_cap;
    for (int i = 0; i < cap; i++) {
        ovl_dir_slot_t *s = ovl_slot_ptr(i);
        if (s && s->in_use && s->merged_fd == fd) {
            is_int = 1;
            break;
        }
    }
    if (!is_int && ovl_mfd_is_pinned_locked(fd)) {
        is_int = 1;
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
    return is_int;
}

int vfs_overlay_collect_internal_fds(
    unsigned int  first,
    unsigned int  last,
    unsigned int *out_fds,
    int           cap
) {
    if (!vfs_overlay_active() || !out_fds || cap <= 0) {
        return 0;
    }
    ovl_mfd_reap_fork_unlocked();
    if (u_atomic_load32_acq(&g_ovl_dir_count) == 0U &&
        u_atomic_load32_acq(&g_ovl_mfd_pin_count) == 0U) {
        return 0;
    }
    int n = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    int slot_cap = g_ovl_dir_cap;
    for (int i = 0; i < slot_cap && n < cap; i++) {
        ovl_dir_slot_t *s = ovl_slot_ptr(i);
        int mfd = s ? s->merged_fd : -1;
        if (s && s->in_use && mfd >= 0 &&
            (unsigned int)mfd >= first && (unsigned int)mfd <= last) {
            out_fds[n++] = (unsigned int)mfd;
        }
    }
    if (g_ovl_mfd_pin_count > 0U) {
        for (int i = 0; i < OVL_MFD_PIN_MAX && n < cap; i++) {
            if (g_ovl_mfd_pins[i].readers == 0U) {
                continue;
            }
            int pmfd = g_ovl_mfd_pins[i].mfd;
            if (pmfd >= 0 &&
                (unsigned int)pmfd >= first && (unsigned int)pmfd <= last) {
                int dup = 0;
                for (int k = 0; k < n; k++) {
                    if (out_fds[k] == (unsigned int)pmfd) {
                        dup = 1;
                        break;
                    }
                }
                if (!dup) {
                    out_fds[n++] = (unsigned int)pmfd;
                }
            }
        }
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
    return n;
}

/* Hold g_ovl_dir_lock across raw_syscall(U_NR_close, fd) for tracked
 * OverlayFS dirFDs so a concurrent thread reusing fd can NEVER have its fresh
 * slot evicted by a delayed post-close cleanup! */
int vfs_overlay_try_close_fd(int fd, long *out_ret) {
    if (!vfs_overlay_active() || fd < 0) {
        return 0;
    }
    ovl_mfd_reap_fork_unlocked();
    ovl_reap_stale_untrapped_dirs();
    if (u_atomic_load32_acq(&g_ovl_dir_count) == 0U) {
        return 0;
    }
    int close_mfd = -1;
    int handled = 0;
    long r = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    int cap = g_ovl_dir_cap;
    for (int i = 0; i < cap; i++) {
        ovl_dir_slot_t *s = ovl_slot_ptr(i);
        if (s && s->in_use && s->dir_fd == fd) {
            close_mfd    = ovl_mfd_retire_locked(s->merged_fd);
            s->in_use    = 0;
            s->merged_fd = -1;
            ovl_recount_dirs_locked();
            r = raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            handled = 1;
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
    if (close_mfd >= 0) {
        raw_syscall(U_NR_close, close_mfd, 0, 0, 0, 0, 0);
    }
    if (handled && out_ret) {
        *out_ret = r;
    }
    return handled;
}

void vfs_overlay_on_fd_close(int fd) {
    if (!vfs_overlay_active() || fd < 0) {
        return;
    }
    ovl_mfd_reap_fork_unlocked();
    ovl_reap_stale_untrapped_dirs();
    if (u_atomic_load32_acq(&g_ovl_dir_count) == 0U) {
        return;
    }
    int close_mfd = -1;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    int cap = g_ovl_dir_cap;
    for (int i = 0; i < cap; i++) {
        ovl_dir_slot_t *s = ovl_slot_ptr(i);
        if (s && s->in_use && s->dir_fd == fd) {
            close_mfd    = ovl_mfd_retire_locked(s->merged_fd);
            s->in_use    = 0;
            s->merged_fd = -1;
            ovl_recount_dirs_locked();
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);
    if (close_mfd >= 0) {
        raw_syscall(U_NR_close, close_mfd, 0, 0, 0, 0, 0);
    }
}

void vfs_overlay_on_fd_dup(int oldfd, int newfd) {
    if (!vfs_overlay_active() || oldfd < 0 || newfd < 0 || oldfd == newfd) {
        return;
    }
    ovl_mfd_reap_fork_unlocked();
    ovl_reap_stale_untrapped_dirs();
    if (u_atomic_load32_acq(&g_ovl_dir_count) == 0U) {
        return;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return;
    }
    sc->path_a[0] = '\0';
    int found_old = 0;
    int cleared_new = 0;
    int close_mfd = -1;
    uint64_t saved_mask;

    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    int cap = g_ovl_dir_cap;
    for (int i = 0; i < cap; i++) {
        ovl_dir_slot_t *s = ovl_slot_ptr(i);
        if (!s || !s->in_use) continue;
        if (s->dir_fd == oldfd) {
            char *vp = ovl_slot_vpath(i);
            if (vp) {
                u_strcpy_safe(sc->path_a, sizeof(sc->path_a), vp);
                found_old = 1;
            }
        } else if (s->dir_fd == newfd) {
            close_mfd    = ovl_mfd_retire_locked(s->merged_fd);
            s->in_use    = 0;
            s->merged_fd = -1;
            cleared_new  = 1;
        }
    }
    if (cleared_new) {
        ovl_recount_dirs_locked();
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

    if (close_mfd >= 0) {
        raw_syscall(U_NR_close, close_mfd, 0, 0, 0, 0, 0);
    }
    if (found_old && sc->path_a[0] == '/') {
        (void)ovl_dir_track_fd(newfd, sc->path_a, 0, 0);
    }
    ulexec_release_scratch(sc);
}

/* Duplicate a tracked OverlayFS directory FD into the seccomp-trapped band
 * [ULEXEC_OVL_DIR_FD_BASE..ULEXEC_OVL_FD_BAND_END] so lseek()/close() stay intercepted. */
__attribute__((noinline)) long vfs_overlay_dup_dir_fd(int oldfd, long min_fd, int cloexec) {
    if (min_fd < 0L || (int64_t)min_fd > 0x7fffffffLL) {
        return -U_EINVAL;
    }
    long fcmd = cloexec ? U_F_DUPFD_CLOEXEC : U_F_DUPFD;
    if (!vfs_overlay_active() || oldfd < 0 || u_atomic_load32_acq(&g_ovl_dir_count) == 0U) {
        long nfd = (min_fd == 0L && !cloexec)
                   ? raw_syscall(U_NR_dup, (long)oldfd, 0, 0, 0, 0, 0)
                   : raw_syscall(U_NR_fcntl, (long)oldfd, fcmd, min_fd, 0, 0, 0);
        if (nfd >= 0 && g_state.virt_nofile_active && (uint64_t)nfd >= g_state.virt_nofile_cur) {
            raw_syscall(U_NR_close, nfd, 0, 0, 0, 0, 0);
            return -U_EMFILE;
        }
        return nfd;
    }
    ovl_mfd_reap_fork_unlocked();
    ovl_reap_stale_untrapped_dirs();

    struct u_stat st;
    long sr = raw_syscall(U_NR_fstat, (long)oldfd, (long)(uintptr_t)&st, 0, 0, 0, 0);
    if (sr < 0) {
        return sr;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    sc->path_a[0] = '\0';
    int found = 0;
    int stale_mfd = -1;
    uint64_t saved_mask;

    u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
    int cap = g_ovl_dir_cap;
    for (int i = 0; i < cap; i++) {
        ovl_dir_slot_t *s = ovl_slot_ptr(i);
        if (s && s->in_use && s->dir_fd == oldfd) {
            if (s->st_dev == st.st_dev && s->st_ino == st.st_ino) {
                char *vp = ovl_slot_vpath(i);
                if (vp) {
                    u_strcpy_safe(sc->path_a, sizeof(sc->path_a), vp);
                    found = 1;
                }
            } else {
                stale_mfd    = ovl_mfd_retire_locked(s->merged_fd);
                s->in_use    = 0;
                s->merged_fd = -1;
                ovl_recount_dirs_locked();
            }
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

    if (stale_mfd >= 0) {
        raw_syscall(U_NR_close, stale_mfd, 0, 0, 0, 0, 0);
    }

    if (!found || sc->path_a[0] != '/') {
        ulexec_release_scratch(sc);
        long nfd = (min_fd == 0L && !cloexec)
                   ? raw_syscall(U_NR_dup, (long)oldfd, 0, 0, 0, 0, 0)
                   : raw_syscall(U_NR_fcntl, (long)oldfd, fcmd, min_fd, 0, 0, 0);
        if (nfd >= 0 && g_state.virt_nofile_active && (uint64_t)nfd >= g_state.virt_nofile_cur) {
            raw_syscall(U_NR_close, nfd, 0, 0, 0, 0, 0);
            return -U_EMFILE;
        }
        return nfd;
    }

    long nfd = -U_EMFILE;
    if (g_state.virt_nofile_active) {
        long probe = raw_syscall(U_NR_fcntl, (long)oldfd, fcmd, min_fd, 0, 0, 0);
        if (probe < 0) {
            ulexec_release_scratch(sc);
            return probe;
        }
        if ((uint64_t)probe >= g_state.virt_nofile_cur) {
            raw_syscall(U_NR_close, probe, 0, 0, 0, 0, 0);
            ulexec_release_scratch(sc);
            return -U_EMFILE;
        }
        if (probe >= (long)OVL_DIR_FD_BASE && probe <= (long)OVL_FD_BAND_END) {
            nfd = probe;
        } else {
            raw_syscall(U_NR_close, probe, 0, 0, 0, 0, 0);
        }
    }

    if (nfd < 0 && min_fd <= (long)OVL_FD_BAND_END) {
        long start = (min_fd > (long)OVL_DIR_FD_BASE) ? min_fd : (long)OVL_DIR_FD_BASE;
        int hfd = ovl_try_dup_to_band(oldfd, fcmd, (int)start, -1);
        if (hfd >= 0) {
            nfd = (long)hfd;
        }
    }

    if (nfd < 0) {
        nfd = (min_fd == 0L && !cloexec)
              ? raw_syscall(U_NR_dup, (long)oldfd, 0, 0, 0, 0, 0)
              : raw_syscall(U_NR_fcntl, (long)oldfd, fcmd, min_fd, 0, 0, 0);
        if (nfd < 0) {
            ulexec_release_scratch(sc);
            return nfd;
        }
        if (g_state.virt_nofile_active && (uint64_t)nfd >= g_state.virt_nofile_cur) {
            raw_syscall(U_NR_close, nfd, 0, 0, 0, 0, 0);
            ulexec_release_scratch(sc);
            return -U_EMFILE;
        }
    }

    (void)ovl_dir_track_fd((int)nfd, sc->path_a, cloexec ? U_O_CLOEXEC : 0, 0);
    ulexec_release_scratch(sc);
    return nfd;
}

void vfs_overlay_on_fd_close_range(unsigned int first, unsigned int last) {
    if (!vfs_overlay_active()) {
        return;
    }
    ovl_mfd_reap_fork_unlocked();
    if (u_atomic_load32_acq(&g_ovl_dir_count) == 0U) {
        return;
    }
    int more;
    do {
        int to_close[64];
        int n_close = 0;
        int changed = 0;
        more = 0;
        uint64_t saved_mask;

        u_pid_spin_lock_sig(&g_ovl_dir_lock, &saved_mask);
        int cap = g_ovl_dir_cap;
        for (int i = 0; i < cap; i++) {
            ovl_dir_slot_t *s = ovl_slot_ptr(i);
            if (s && s->in_use &&
                s->dir_fd >= 0 &&
                (unsigned int)s->dir_fd >= first &&
                (unsigned int)s->dir_fd <= last) {
                if (s->merged_fd >= 0) {
                    if (n_close >= 64) {
                        more = 1;
                        continue;
                    }
                    int retire_fd = ovl_mfd_retire_locked(s->merged_fd);
                    if (retire_fd >= 0) {
                        to_close[n_close++] = retire_fd;
                    }
                }
                s->in_use    = 0;
                s->merged_fd = -1;
                changed = 1;
            }
        }
        if (changed) {
            ovl_recount_dirs_locked();
        }
        u_pid_spin_unlock_sig(&g_ovl_dir_lock, saved_mask);

        for (int i = 0; i < n_close; i++) {
            raw_syscall(U_NR_close, to_close[i], 0, 0, 0, 0, 0);
        }
    } while (more);
}

/* =========================================================================
 * 6. Inotify FD-Band [632..647] Filtering & vproc Watch Integration
 *    (W6-5 / W6-7)
 * ========================================================================= */

#define VFS_INO_FD_MAX        (ULEXEC_INO_FD_COUNT * 2)
#define VFS_INO_WATCH_MAX     64
#define VFS_INO_UPHL_CONV_MAX 16
#define VFS_INO_CONV_NAME_CAP 256U
#define VFS_INO_PATH_CAP      VFS_UPHL_PATH_CAP

#define VFS_IN_MOVED_FROM     0x00000040U
#define VFS_IN_CREATE         0x00000100U
#define VFS_IN_MOVE_SELF      0x00000800U
#define VFS_IN_Q_OVERFLOW     0x00004000U
#define VFS_IN_IGNORED        0x00008000U
#define VFS_IN_MASK_ADD       0x20000000U

typedef struct {
    int32_t  wd;
    uint32_t mask;
    uint32_t cookie;
    uint32_t len;
} vfs_inotify_event_hdr_t;

_Static_assert(sizeof(vfs_inotify_event_hdr_t) == 16,
               "struct inotify_event header must be 16 bytes");

typedef struct {
    uint8_t  in_use;
    uint8_t  _pad[3];
    int      fd;
    uint32_t inst_id;
} vfs_ino_fd_slot_t;

typedef struct {
    uint8_t  in_use;
    uint8_t  converted;
    uint8_t  is_dir;
    uint8_t  _pad;
    int      fd;
    int      wd;
    uint32_t seq;
    uint32_t mask;
    uint32_t inst_id;
    uint64_t dev;
    uint64_t ino;
    char     host_path[VFS_INO_PATH_CAP];
} vfs_ino_watch_t;

typedef struct {
    uint64_t dir_dev;
    uint64_t dir_ino;
    uint32_t inst_id;
    uint32_t seq;
    uint32_t batch_id;
    char     base[VFS_INO_CONV_NAME_CAP];
    uint8_t  drop_moved_from;
    uint8_t  drop_create;
    uint8_t  active;
    uint8_t  _pad;
} vfs_ino_uphl_conv_t;

/* Pure .bss state (zero ELF bloat, zero startup syscalls). */
static volatile uint32_t   g_ino_lock     = 0U;
static volatile uint32_t   g_ino_fd_count = 0U;
static uint32_t            g_ino_wseq     = 0U;
static uint32_t            g_ino_inst_seq = 0U;
static uint32_t            g_ino_cseq     = 0U;
static uint32_t            g_ino_cbatch   = 0U;
static vfs_ino_fd_slot_t   g_ino_fds[VFS_INO_FD_MAX];
static vfs_ino_watch_t     g_ino_watches[VFS_INO_WATCH_MAX];
static vfs_ino_uphl_conv_t g_ino_uphl_convs[VFS_INO_UPHL_CONV_MAX];

static inline void vfs_ino_recount_fds_locked(void) {
    uint32_t cnt = 0U;
    for (int i = 0; i < VFS_INO_FD_MAX; i++) {
        if (g_ino_fds[i].in_use) {
            cnt++;
        }
    }
    u_atomic_store32_rel(&g_ino_fd_count, cnt);
}

static uint32_t vfs_ino_fd_inst_locked(int fd) {
    for (int i = 0; i < VFS_INO_FD_MAX; i++) {
        if (g_ino_fds[i].in_use && g_ino_fds[i].fd == fd) {
            return g_ino_fds[i].inst_id;
        }
    }
    return 0U;
}

static void vfs_ino_gc_convs_locked(void) {
    for (int j = 0; j < VFS_INO_UPHL_CONV_MAX; j++) {
        if (!g_ino_uphl_convs[j].active) {
            continue;
        }
        uint32_t inst = g_ino_uphl_convs[j].inst_id;
        int alive = 0;
        for (int i = 0; i < VFS_INO_FD_MAX; i++) {
            if (g_ino_fds[i].in_use && g_ino_fds[i].inst_id == inst) {
                alive = 1;
                break;
            }
        }
        if (!alive) {
            g_ino_uphl_convs[j].active = 0U;
        }
    }
}

static void vfs_ino_clear_convs_for_dir_locked(
    uint32_t inst_id,
    uint64_t dev,
    uint64_t ino
) {
    for (int j = 0; j < VFS_INO_UPHL_CONV_MAX; j++) {
        if (g_ino_uphl_convs[j].active &&
            g_ino_uphl_convs[j].inst_id == inst_id &&
            g_ino_uphl_convs[j].dir_dev == dev &&
            g_ino_uphl_convs[j].dir_ino == ino) {
            g_ino_uphl_convs[j].active = 0U;
        }
    }
}

static void vfs_ino_clear_convs_for_inst_locked(uint32_t inst_id) {
    for (int j = 0; j < VFS_INO_UPHL_CONV_MAX; j++) {
        if (g_ino_uphl_convs[j].active && g_ino_uphl_convs[j].inst_id == inst_id) {
            g_ino_uphl_convs[j].active = 0U;
        }
    }
}

static void vfs_ino_clear_watches_for_fd_locked(int fd) {
    for (int i = 0; i < VFS_INO_WATCH_MAX; i++) {
        if (g_ino_watches[i].in_use && g_ino_watches[i].fd == fd) {
            g_ino_watches[i].in_use = 0U;
        }
    }
}

static void vfs_ino_track_fd_locked(int fd, uint32_t inst_id) {
    if (fd < 0) {
        return;
    }
    vfs_ino_clear_watches_for_fd_locked(fd);

    int free_idx = -1;
    int gc_convs = 0;
    for (int i = 0; i < VFS_INO_FD_MAX; i++) {
        if (g_ino_fds[i].in_use) {
            if (g_ino_fds[i].fd == fd) {
                if (g_ino_fds[i].inst_id != inst_id) {
                    g_ino_fds[i].inst_id = inst_id;
                    vfs_ino_gc_convs_locked();
                }
                return;
            }
        } else if (free_idx < 0) {
            free_idx = i;
        }
    }
    /* Sweep any stale non-band FDs closed outside our close() trap if table filled. */
    if (free_idx < 0) {
        for (int i = 0; i < VFS_INO_FD_MAX; i++) {
            if (g_ino_fds[i].in_use &&
                raw_syscall(U_NR_fcntl, (long)g_ino_fds[i].fd, U_F_GETFD, 0, 0, 0, 0) == -U_EBADF) {
                vfs_ino_clear_watches_for_fd_locked(g_ino_fds[i].fd);
                g_ino_fds[i].in_use  = 0U;
                g_ino_fds[i].fd      = -1;
                g_ino_fds[i].inst_id = 0U;
                gc_convs = 1;
                if (free_idx < 0) {
                    free_idx = i;
                }
            }
        }
    }
    if (free_idx >= 0) {
        g_ino_fds[free_idx].in_use  = 1U;
        g_ino_fds[free_idx].fd      = fd;
        g_ino_fds[free_idx].inst_id = inst_id;
    }
    if (gc_convs) {
        vfs_ino_gc_convs_locked();
    }
    vfs_ino_recount_fds_locked();
}

static int vfs_ino_is_tracked_fd(int fd) {
    if (fd < 0 || u_atomic_load32_acq(&g_ino_fd_count) == 0U) {
        return 0;
    }
    int found = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);
    for (int i = 0; i < VFS_INO_FD_MAX; i++) {
        if (g_ino_fds[i].in_use && g_ino_fds[i].fd == fd) {
            found = 1;
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);
    return found;
}

static void vfs_ino_watch_upsert(
    int         fd,
    int         wd,
    uint64_t    dev,
    uint64_t    ino,
    const char *host_path,
    uint8_t     is_dir,
    uint32_t    mask
) {
    if (fd < 0 || wd < 0 || !host_path || host_path[0] != '/') {
        return;
    }
    size_t hlen = u_strlen(host_path);
    if (!is_dir && (hlen == 0U || hlen + 1U > VFS_INO_PATH_CAP)) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);
    uint32_t inst = vfs_ino_fd_inst_locked(fd);
    int slot     = -1;
    int existing = 0;
    int oldest   = 0;
    for (int i = 0; i < VFS_INO_WATCH_MAX; i++) {
        if (g_ino_watches[i].in_use &&
            g_ino_watches[i].fd == fd &&
            g_ino_watches[i].wd == wd) {
            slot     = i;
            existing = 1;
            break;
        }
        if (slot < 0 && !g_ino_watches[i].in_use) {
            slot = i;
        }
        if (g_ino_watches[i].in_use &&
            g_ino_watches[i].seq < g_ino_watches[oldest].seq) {
            oldest = i;
        }
    }
    if (slot < 0) {
        slot = oldest;
    }
    uint32_t new_mask = (existing && (mask & VFS_IN_MASK_ADD) != 0U)
                        ? (g_ino_watches[slot].mask | mask) : mask;
    g_ino_watches[slot].in_use    = 1U;
    g_ino_watches[slot].converted = 0U;
    g_ino_watches[slot].is_dir    = is_dir;
    g_ino_watches[slot].fd        = fd;
    g_ino_watches[slot].wd        = wd;
    g_ino_watches[slot].seq       = ++g_ino_wseq;
    g_ino_watches[slot].mask      = new_mask;
    g_ino_watches[slot].inst_id   = inst;
    g_ino_watches[slot].dev       = dev;
    g_ino_watches[slot].ino       = ino;
    if (hlen > 0U && hlen + 1U <= VFS_INO_PATH_CAP) {
        u_memcpy(g_ino_watches[slot].host_path, host_path, hlen + 1U);
    } else {
        g_ino_watches[slot].host_path[0] = '\0';
    }
    if (inst != 0U) {
        for (int i = 0; i < VFS_INO_WATCH_MAX; i++) {
            if (i != slot && g_ino_watches[i].in_use &&
                g_ino_watches[i].inst_id == inst &&
                g_ino_watches[i].wd == wd) {
                g_ino_watches[i].is_dir = is_dir;
                g_ino_watches[i].mask   = new_mask;
                g_ino_watches[i].dev    = dev;
                g_ino_watches[i].ino    = ino;
            }
        }
    }
    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);
}

static void vfs_ino_watch_remove(int fd, int wd) {
    if (fd < 0 || wd < 0 || u_atomic_load32_acq(&g_ino_fd_count) == 0U) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);
    uint32_t inst = vfs_ino_fd_inst_locked(fd);
    for (int i = 0; i < VFS_INO_WATCH_MAX; i++) {
        if (g_ino_watches[i].in_use &&
            g_ino_watches[i].wd == wd &&
            (g_ino_watches[i].fd == fd ||
             (inst != 0U && g_ino_watches[i].inst_id == inst))) {
            if (g_ino_watches[i].is_dir) {
                vfs_ino_clear_convs_for_dir_locked(
                    g_ino_watches[i].inst_id,
                    g_ino_watches[i].dev,
                    g_ino_watches[i].ino);
            }
            g_ino_watches[i].in_use = 0U;
        }
    }
    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);
}

static __attribute__((noinline)) uint32_t vfs_ino_uphl_conv_begin(
    const char *old_dir,
    const char *old_base
) {
    if (!old_dir || !old_base || u_atomic_load32_acq(&g_ino_fd_count) == 0U) {
        return 0U;
    }
    size_t blen = u_strlen(old_base);
    if (blen == 0U || blen >= VFS_INO_CONV_NAME_CAP) {
        return 0U;
    }

    struct u_stat dir_st;
    if (vfs_rel_newfstatat(old_dir, &dir_st, 0) != 0) {
        return 0U;
    }

    uint32_t seen_inst[VFS_INO_FD_MAX];
    int      n_seen = 0;
    uint32_t batch  = 0U;

    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);
    for (int i = 0; i < VFS_INO_WATCH_MAX; i++) {
        if (!g_ino_watches[i].in_use || !g_ino_watches[i].is_dir) {
            continue;
        }
        if (g_ino_watches[i].dev != dir_st.st_dev ||
            g_ino_watches[i].ino != dir_st.st_ino) {
            continue;
        }
        uint32_t wmask = g_ino_watches[i].mask;
        uint8_t  dmf   = (wmask & VFS_IN_MOVED_FROM) ? 1U : 0U;
        uint8_t  dcr   = (wmask & VFS_IN_CREATE) ? 1U : 0U;
        if (!dmf && !dcr) {
            continue;
        }
        uint32_t inst = g_ino_watches[i].inst_id;
        int dup_inst = 0;
        for (int k = 0; k < n_seen; k++) {
            if (seen_inst[k] == inst) {
                dup_inst = 1;
                break;
            }
        }
        if (dup_inst) {
            continue;
        }
        if (n_seen < VFS_INO_FD_MAX) {
            seen_inst[n_seen++] = inst;
        }

        if (batch == 0U) {
            batch = ++g_ino_cbatch;
            if (batch == 0U) {
                batch = ++g_ino_cbatch;
            }
        }

        int slot   = -1;
        int oldest = 0;
        for (int j = 0; j < VFS_INO_UPHL_CONV_MAX; j++) {
            if (!g_ino_uphl_convs[j].active) {
                slot = j;
                break;
            }
            if (g_ino_uphl_convs[j].seq < g_ino_uphl_convs[oldest].seq) {
                oldest = j;
            }
        }
        if (slot < 0) {
            slot = oldest;
        }
        g_ino_uphl_convs[slot].dir_dev         = dir_st.st_dev;
        g_ino_uphl_convs[slot].dir_ino         = dir_st.st_ino;
        g_ino_uphl_convs[slot].inst_id         = inst;
        g_ino_uphl_convs[slot].seq             = ++g_ino_cseq;
        g_ino_uphl_convs[slot].batch_id        = batch;
        g_ino_uphl_convs[slot].drop_moved_from = dmf;
        g_ino_uphl_convs[slot].drop_create     = dcr;
        g_ino_uphl_convs[slot].active          = 1U;
        u_memcpy(g_ino_uphl_convs[slot].base, old_base, blen + 1U);
    }
    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);

    return batch;
}

static __attribute__((noinline)) void vfs_ino_uphl_conv_abort(uint32_t batch_id) {
    if (batch_id == 0U) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);
    for (int j = 0; j < VFS_INO_UPHL_CONV_MAX; j++) {
        if (g_ino_uphl_convs[j].active && g_ino_uphl_convs[j].batch_id == batch_id) {
            g_ino_uphl_convs[j].active = 0U;
        }
    }
    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);
}

static __attribute__((noinline)) void vfs_ino_uphl_conv_cancel_create(uint32_t batch_id) {
    if (batch_id == 0U) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);
    for (int j = 0; j < VFS_INO_UPHL_CONV_MAX; j++) {
        if (g_ino_uphl_convs[j].active && g_ino_uphl_convs[j].batch_id == batch_id) {
            g_ino_uphl_convs[j].drop_create = 0U;
            if (g_ino_uphl_convs[j].drop_moved_from == 0U) {
                g_ino_uphl_convs[j].active = 0U;
            }
        }
    }
    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);
}

static __attribute__((noinline)) int vfs_ino_filter_uphl_conv(
    int         fd,
    int         wd,
    const char *ename,
    size_t      elen,
    uint32_t   *io_mask
) {
    if (!ename || elen == 0U || elen >= VFS_INO_CONV_NAME_CAP || !io_mask) {
        return 0;
    }
    uint32_t mask = *io_mask;
    if ((mask & (VFS_IN_MOVED_FROM | VFS_IN_CREATE)) == 0U) {
        return 0;
    }

    int changed = 0;
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);

    uint32_t inst = vfs_ino_fd_inst_locked(fd);
    int widx = -1;
    for (int i = 0; i < VFS_INO_WATCH_MAX; i++) {
        if (!g_ino_watches[i].in_use || !g_ino_watches[i].is_dir ||
            g_ino_watches[i].wd != wd) {
            continue;
        }
        if (g_ino_watches[i].fd == fd ||
            (inst != 0U && g_ino_watches[i].inst_id == inst)) {
            widx = i;
            break;
        }
    }

    if (widx >= 0) {
        uint64_t wdev  = g_ino_watches[widx].dev;
        uint64_t wino  = g_ino_watches[widx].ino;
        uint32_t winst = g_ino_watches[widx].inst_id;

        if ((mask & VFS_IN_MOVED_FROM) != 0U) {
            int best = -1;
            for (int j = 0; j < VFS_INO_UPHL_CONV_MAX; j++) {
                vfs_ino_uphl_conv_t *c = &g_ino_uphl_convs[j];
                if (!c->active || c->drop_moved_from == 0U) {
                    continue;
                }
                if (c->inst_id != winst || c->dir_dev != wdev || c->dir_ino != wino) {
                    continue;
                }
                if (c->base[elen] != '\0' || u_memcmp(c->base, ename, elen) != 0) {
                    continue;
                }
                if (best < 0 || c->seq < g_ino_uphl_convs[best].seq) {
                    best = j;
                }
            }
            if (best >= 0) {
                g_ino_uphl_convs[best].drop_moved_from--;
                mask &= ~VFS_IN_MOVED_FROM;
                changed = 1;
                if (g_ino_uphl_convs[best].drop_moved_from == 0U &&
                    g_ino_uphl_convs[best].drop_create == 0U) {
                    g_ino_uphl_convs[best].active = 0U;
                }
            }
        }

        if ((mask & VFS_IN_CREATE) != 0U) {
            int best = -1;
            for (int j = 0; j < VFS_INO_UPHL_CONV_MAX; j++) {
                vfs_ino_uphl_conv_t *c = &g_ino_uphl_convs[j];
                if (!c->active || c->drop_create == 0U || c->drop_moved_from != 0U) {
                    continue;
                }
                if (c->inst_id != winst || c->dir_dev != wdev || c->dir_ino != wino) {
                    continue;
                }
                if (c->base[elen] != '\0' || u_memcmp(c->base, ename, elen) != 0) {
                    continue;
                }
                if (best < 0 || c->seq < g_ino_uphl_convs[best].seq) {
                    best = j;
                }
            }
            if (best >= 0) {
                g_ino_uphl_convs[best].drop_create--;
                mask &= ~VFS_IN_CREATE;
                changed = 1;
                if (g_ino_uphl_convs[best].drop_moved_from == 0U &&
                    g_ino_uphl_convs[best].drop_create == 0U) {
                    g_ino_uphl_convs[best].active = 0U;
                }
            }
        }
    }

    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);

    if (changed) {
        *io_mask = mask;
    }
    return changed;
}

static void vfs_ino_on_q_overflow(int fd) {
    if (fd < 0 || u_atomic_load32_acq(&g_ino_fd_count) == 0U) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);
    uint32_t inst = vfs_ino_fd_inst_locked(fd);
    if (inst != 0U) {
        vfs_ino_clear_convs_for_inst_locked(inst);
    }
    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);
}

static __attribute__((noinline)) int vfs_ino_check_uphl_move_self(int fd, int wd) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return 0;
    }
    int      found = 0;
    uint32_t wseq  = 0U;
    uint64_t wdev  = 0ULL;
    uint64_t wino  = 0ULL;

    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);
    for (int i = 0; i < VFS_INO_WATCH_MAX; i++) {
        if (g_ino_watches[i].in_use &&
            !g_ino_watches[i].is_dir &&
            !g_ino_watches[i].converted &&
            g_ino_watches[i].fd == fd &&
            g_ino_watches[i].wd == wd) {
            size_t plen = u_strlen(g_ino_watches[i].host_path);
            if (plen + 1U <= sizeof(sc->path_a)) {
                u_memcpy(sc->path_a, g_ino_watches[i].host_path, plen + 1U);
                wseq  = g_ino_watches[i].seq;
                wdev  = g_ino_watches[i].dev;
                wino  = g_ino_watches[i].ino;
                found = 1;
            }
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);

    int suppress = 0;
    if (found && vfs_is_uphl_symlink_host(sc->path_a, sc->path_b, sizeof(sc->path_b))) {
        struct u_stat st;
        if (vfs_rel_newfstatat(sc->path_b, &st, U_AT_SYMLINK_NOFOLLOW) == 0 &&
            st.st_dev == wdev && st.st_ino == wino) {
            suppress = 1;
            u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);
            for (int i = 0; i < VFS_INO_WATCH_MAX; i++) {
                if (g_ino_watches[i].in_use &&
                    g_ino_watches[i].fd == fd &&
                    g_ino_watches[i].wd == wd &&
                    g_ino_watches[i].seq == wseq) {
                    g_ino_watches[i].converted = 1U;
                    break;
                }
            }
            u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);
        }
    }

    ulexec_release_scratch(sc);
    return suppress;
}

__attribute__((noinline)) long vfs_inotify_init1(int flags) {
    long raw_fd = raw_syscall(U_NR_inotify_init1, (long)flags, 0, 0, 0, 0, 0);
#if defined(U_NR_inotify_init)
    if (raw_fd == -U_ENOSYS && flags == 0) {
        raw_fd = raw_syscall(U_NR_inotify_init, 0, 0, 0, 0, 0, 0);
    }
#endif
    if (raw_fd < 0) {
        return raw_fd;
    }
    if (g_state.virt_nofile_active &&
        (uint64_t)raw_fd >= g_state.virt_nofile_cur) {
        raw_syscall(U_NR_close, raw_fd, 0, 0, 0, 0, 0);
        return -U_EMFILE;
    }

    int final_fd = (int)raw_fd;
    int cloexec  = (flags & U_O_CLOEXEC) ? U_O_CLOEXEC : 0;

    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);
    if (!ulexec_is_ino_fd(final_fd)) {
        int ranges[2][2];
        int nranges = 0;
        if (g_state.fd_band_high) {
            ranges[nranges][0] = ULEXEC_INO_LO_BASE;
            ranges[nranges][1] = ULEXEC_INO_LO_END;
            nranges++;
        }
        ranges[nranges][0] = ULEXEC_INO_FD_BASE;
        ranges[nranges][1] = ULEXEC_INO_FD_END;
        nranges++;
        int placed = 0;
        for (int ri = 0; ri < nranges && !placed; ri++) {
            for (int slot = ranges[ri][0]; slot <= ranges[ri][1]; slot++) {
                if (raw_syscall(U_NR_fcntl, (long)slot, U_F_GETFD, 0, 0, 0, 0) != -U_EBADF) {
                    continue;
                }
                long dr = raw_syscall(U_NR_dup3, raw_fd, (long)slot, (long)cloexec, 0, 0, 0);
#ifdef U_NR_dup2
                if (dr == -U_ENOSYS) {
                    dr = raw_syscall(U_NR_dup2, raw_fd, (long)slot, 0, 0, 0, 0);
                    if (dr >= 0 && cloexec != 0) {
                        (void)raw_syscall(U_NR_fcntl, dr, U_F_SETFD, 1L /* FD_CLOEXEC */, 0, 0, 0);
                    }
                }
#endif
                if (dr == (long)slot) {
                    (void)raw_syscall(U_NR_close, raw_fd, 0, 0, 0, 0, 0);
                    final_fd = slot;
                    placed = 1;
                    break;
                }
                if (dr == -U_EBADF || dr == -U_EMFILE) {
                    break;
                }
            }
        }
    }
    uint32_t inst_id = ++g_ino_inst_seq;
    if (inst_id == 0U) {
        inst_id = ++g_ino_inst_seq;
    }
    vfs_ino_track_fd_locked(final_fd, inst_id);
    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);

    return (long)final_fd;
}

__attribute__((noinline)) long vfs_inotify_add_watch(int fd, const char *pathname, uint32_t mask) {
    if (!pathname) {
        return -U_EFAULT;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    int follow     = (mask & U_IN_DONT_FOLLOW) ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
    int want_vproc = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
    int r = vfs_resolve_at(U_AT_FDCWD, pathname, follow,
                           sc->path_a, sizeof(sc->path_a),
                           want_vproc ? sc->path_b : NULL,
                           want_vproc ? sizeof(sc->path_b) : 0U);
    if (r < 0) {
        ulexec_release_scratch(sc);
        return (long)r;
    }

    size_t hlen = u_strlen(sc->path_a);
    int trailing_slash = (hlen > 1U && sc->path_a[hlen - 1U] == '/') ? 1 : 0;
    if (want_vproc) {
        long vret = 0;
        if (vproc_try_inotify_watch(fd, sc->path_b, trailing_slash, mask, &vret)) {
            ulexec_release_scratch(sc);
            return vret;
        }
    }

    long wd = raw_syscall(U_NR_inotify_add_watch, (long)fd, (long)(uintptr_t)sc->path_a,
                          (long)mask, 0, 0, 0);
    if (wd >= 0 && vfs_ino_is_tracked_fd(fd) &&
        !vfs_is_uphl_data_name(vfs_path_basename(sc->path_a))) {
        struct u_stat st;
        int sflags = (mask & U_IN_DONT_FOLLOW) ? U_AT_SYMLINK_NOFOLLOW : 0;
        if (vfs_rel_newfstatat(sc->path_a, &st, sflags) == 0) {
            uint32_t ftype = st.st_mode & VFS_S_IFMT;
            if (ftype == VFS_S_IFREG || ftype == VFS_S_IFDIR) {
                vfs_ino_watch_upsert(fd, (int)wd, st.st_dev, st.st_ino,
                                     sc->path_a, (ftype == VFS_S_IFDIR) ? 1U : 0U, mask);
            }
        }
    }

    ulexec_release_scratch(sc);
    return wd;
}

__attribute__((noinline)) long vfs_inotify_rm_watch(int fd, int wd) {
    long ret = raw_syscall(U_NR_inotify_rm_watch, (long)fd, (long)wd, 0, 0, 0, 0);
    if (ret >= 0) {
        vfs_ino_watch_remove(fd, wd);
    }
    return ret;
}

__attribute__((noinline)) long vfs_inotify_read(int fd, void *buf, size_t count) {
    if (fd < 0 || !vfs_ino_is_tracked_fd(fd)) {
        return raw_syscall(U_NR_read, (long)fd, (long)(uintptr_t)buf, (long)count, 0, 0, 0);
    }
    if (!buf) {
        return -U_EFAULT;
    }

    uint8_t *ubuf = (uint8_t *)buf;
    for (;;) {
        long nread = raw_syscall(U_NR_read, (long)fd, (long)(uintptr_t)buf, (long)count, 0, 0, 0);
        if (nread <= 0) {
            return nread;
        }

        size_t rpos = 0U;
        size_t wpos = 0U;
        while (rpos + sizeof(vfs_inotify_event_hdr_t) <= (size_t)nread) {
            vfs_inotify_event_hdr_t ev;
            u_memcpy(&ev, ubuf + rpos, sizeof(ev));
            if ((size_t)ev.len > ((size_t)nread - rpos - sizeof(ev))) {
                size_t rem = (size_t)nread - rpos;
                if (wpos != rpos && rem > 0U) {
                    u_memmove(ubuf + wpos, ubuf + rpos, rem);
                }
                wpos += rem;
                break;
            }
            size_t ev_sz = sizeof(ev) + (size_t)ev.len;
            int    drop  = 0;

            if (ev.len > 0U) {
                const char *ename = (const char *)(ubuf + rpos + sizeof(ev));
                size_t elen = 0U;
                while (elen < (size_t)ev.len && ename[elen] != '\0') {
                    elen++;
                }
                if (vfs_is_uphl_reserved_comp(ename, elen)) {
                    drop = 1;
                } else if ((ev.mask & (VFS_IN_MOVED_FROM | VFS_IN_CREATE)) != 0U) {
                    if (vfs_ino_filter_uphl_conv(fd, ev.wd, ename, elen, &ev.mask)) {
                        if (ev.mask == 0U) {
                            drop = 1;
                        } else {
                            u_memcpy(ubuf + rpos, &ev, sizeof(ev));
                        }
                    }
                }
            } else if ((ev.mask & VFS_IN_MOVE_SELF) != 0U) {
                if (vfs_ino_check_uphl_move_self(fd, ev.wd)) {
                    ev.mask &= ~VFS_IN_MOVE_SELF;
                    if (ev.mask == 0U) {
                        drop = 1;
                    } else {
                        u_memcpy(ubuf + rpos, &ev, sizeof(ev));
                    }
                }
            }

            if ((ev.mask & VFS_IN_Q_OVERFLOW) != 0U) {
                vfs_ino_on_q_overflow(fd);
            }
            if ((ev.mask & VFS_IN_IGNORED) != 0U) {
                vfs_ino_watch_remove(fd, ev.wd);
            }

            if (!drop) {
                if (wpos != rpos) {
                    u_memmove(ubuf + wpos, ubuf + rpos, ev_sz);
                }
                wpos += ev_sz;
            }
            rpos += ev_sz;
        }

        if (wpos > 0U) {
            return (long)wpos;
        }

        long fl = raw_syscall(U_NR_fcntl, (long)fd, U_F_GETFL, 0, 0, 0, 0);
        if (fl < 0) {
            return fl;
        }
        if ((fl & U_O_NONBLOCK) != 0L) {
            return -U_EAGAIN;
        }
    }
}

__attribute__((noinline)) void vfs_inotify_on_fd_close(int fd) {
    if (fd < 0 || u_atomic_load32_acq(&g_ino_fd_count) == 0U) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);
    int changed = 0;
    for (int i = 0; i < VFS_INO_FD_MAX; i++) {
        if (g_ino_fds[i].in_use && g_ino_fds[i].fd == fd) {
            g_ino_fds[i].in_use  = 0U;
            g_ino_fds[i].fd      = -1;
            g_ino_fds[i].inst_id = 0U;
            changed = 1;
            break;
        }
    }
    if (changed) {
        vfs_ino_clear_watches_for_fd_locked(fd);
        vfs_ino_gc_convs_locked();
        vfs_ino_recount_fds_locked();
    }
    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);
}

__attribute__((noinline)) void vfs_inotify_on_fd_dup(int oldfd, int newfd) {
    if (oldfd < 0 || newfd < 0 || oldfd == newfd ||
        u_atomic_load32_acq(&g_ino_fd_count) == 0U) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);

    int      old_tracked = 0;
    uint32_t old_inst    = 0U;
    int      overwrote   = 0;
    for (int i = 0; i < VFS_INO_FD_MAX; i++) {
        if (!g_ino_fds[i].in_use) {
            continue;
        }
        if (g_ino_fds[i].fd == oldfd) {
            old_tracked = 1;
            old_inst    = g_ino_fds[i].inst_id;
        } else if (g_ino_fds[i].fd == newfd) {
            g_ino_fds[i].in_use  = 0U;
            g_ino_fds[i].fd      = -1;
            g_ino_fds[i].inst_id = 0U;
            vfs_ino_clear_watches_for_fd_locked(newfd);
            overwrote = 1;
        }
    }

    if (old_tracked) {
        vfs_ino_track_fd_locked(newfd, old_inst);
        for (int i = 0; i < VFS_INO_WATCH_MAX; i++) {
            if (!g_ino_watches[i].in_use || g_ino_watches[i].fd != oldfd) {
                continue;
            }
            for (int j = 0; j < VFS_INO_WATCH_MAX; j++) {
                if (!g_ino_watches[j].in_use) {
                    u_memcpy(&g_ino_watches[j], &g_ino_watches[i], sizeof(g_ino_watches[j]));
                    g_ino_watches[j].fd  = newfd;
                    g_ino_watches[j].seq = ++g_ino_wseq;
                    break;
                }
            }
        }
    } else {
        vfs_ino_recount_fds_locked();
    }
    if (overwrote) {
        vfs_ino_gc_convs_locked();
    }

    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);
}

__attribute__((noinline)) void vfs_inotify_on_fd_close_range(unsigned int first, unsigned int last) {
    if (first > last || u_atomic_load32_acq(&g_ino_fd_count) == 0U) {
        return;
    }
    uint64_t saved_mask;
    u_pid_spin_lock_sig(&g_ino_lock, &saved_mask);
    int changed = 0;
    for (int i = 0; i < VFS_INO_FD_MAX; i++) {
        if (g_ino_fds[i].in_use &&
            g_ino_fds[i].fd >= 0 &&
            (unsigned int)g_ino_fds[i].fd >= first &&
            (unsigned int)g_ino_fds[i].fd <= last) {
            g_ino_fds[i].in_use  = 0U;
            g_ino_fds[i].fd      = -1;
            g_ino_fds[i].inst_id = 0U;
            changed = 1;
        }
    }
    if (changed) {
        for (int i = 0; i < VFS_INO_WATCH_MAX; i++) {
            if (g_ino_watches[i].in_use &&
                g_ino_watches[i].fd >= 0 &&
                (unsigned int)g_ino_watches[i].fd >= first &&
                (unsigned int)g_ino_watches[i].fd <= last) {
                g_ino_watches[i].in_use = 0U;
            }
        }
        vfs_ino_gc_convs_locked();
        vfs_ino_recount_fds_locked();
    }
    u_pid_spin_unlock_sig(&g_ino_lock, saved_mask);
}
