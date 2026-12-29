/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/*
 * vfs_cache.c - Zero-Exec-Tax Mount Metadata, CWD, Prefix & Opq Caches + openat2
 *
 * Freestanding Linux (NO libc calls, NO startup/execve syscalls).
 * All state lives in .bss; invalidation uses lockless atomic generation
 * counters and 0-spin slot CAS so nested SIGSYS and fork() never deadlock.
 */

#include "ulexec.h"

#define VC_CWD_CAP      4096U
#define VC_PFX_BUCKETS  16U
#define VC_PFX_WAYS     2U
#define VC_PFX_RAW_CAP  256U
#define VC_OPQ_BUCKETS  16U
#define VC_OPQ_WAYS     2U
#define VC_OPQ_CAP      512U
#define VC_VPATH_CAP    1024U

#define VC_RESOLVE_NO_MAGICLINKS 0x02ULL
#define VC_RESOLVE_NO_SYMLINKS   0x04ULL
#define VC_RESOLVE_IN_ROOT       0x10ULL

#define VC_U_F_GETFD             1L
#define VC_U_EOPNOTSUPP          95

typedef struct {
    uint64_t flags;
    uint64_t mode;
    uint64_t resolve;
} u_open_how_t;

_Static_assert(sizeof(u_open_how_t) == 24, "u_open_how_t must be 24 bytes");

typedef struct {
    volatile uint32_t lock;
    volatile uint32_t disabled;
    volatile uint32_t state; /* 0 = invalid, 1 = in_vroot, 2 = outside_vroot */
    uint32_t          gen;
    uint16_t          len;
    char              vpath[VC_CWD_CAP];
} vc_cwd_cache_t;

typedef struct {
    uint32_t         gen;
    uint32_t         hash;
    uint16_t         raw_len;
    uint8_t          valid;
    char             raw_dir[VC_PFX_RAW_CAP];
    vfs_prefix_hit_t val;
} vc_pfx_entry_t;

typedef struct {
    volatile uint32_t lock;
    uint8_t           next_evict;
    vc_pfx_entry_t    ways[VC_PFX_WAYS];
} vc_pfx_bucket_t;

typedef struct {
    volatile uint32_t lock;
    uint32_t          gen;
    uint8_t           valid;
    uint8_t           val;
    uint16_t          lmask;
    uint8_t           lmask_valid;
    uint8_t           _pad[3];
} vc_root_opq_t;

typedef struct {
    uint32_t gen;
    uint32_t hash;
    uint16_t len;
    uint8_t  has_opq;
    uint8_t  valid;
    char     path[VC_OPQ_CAP];
} vc_opq_entry_t;

typedef struct {
    volatile uint32_t lock;
    uint8_t           next_evict;
    vc_opq_entry_t    ways[VC_OPQ_WAYS];
} vc_opq_bucket_t;

/* Pure .bss state (zero startup syscalls, zero ELF file bloat). */
static vfs_cache_meta_t  g_meta;
static volatile uint32_t g_prefix_gen;
static volatile uint32_t g_opq_gen;
static volatile uint32_t g_cwd_gen;
static volatile uint32_t g_openat2_probe_lock;
static volatile uint32_t g_root_fd_lock;
static volatile uint32_t g_upper_fd_lock;
static volatile uint32_t g_lower_fd_locks[ULEXEC_MAX_OVL_LOWERS];
static vc_cwd_cache_t    g_cwd;
static vc_pfx_bucket_t   g_pfx_cache[VC_PFX_BUCKETS];
static vc_root_opq_t     g_root_opq;
static vc_opq_bucket_t   g_opq_cache[VC_OPQ_BUCKETS];

static inline void vc_mem_barrier(void) {
#if defined(__aarch64__) || defined(__arm__)
    __asm__ volatile("dmb ish" ::: "memory");
#else
    __asm__ volatile("" ::: "memory");
#endif
}

static size_t vc_trim_len(const char *s) {
    size_t len = u_strlen(s);
    while (len > 1U && s[len - 1U] == '/') {
        len--;
    }
    return len;
}

static int vc_prefix_match(const char *path, size_t plen, const char *pfx, size_t pfx_len) {
    if (pfx_len == 0U || plen == 0U) {
        return 0;
    }
    if (pfx_len == 1U && pfx[0] == '/') {
        return (path[0] == '/') ? 1 : 0;
    }
    if (plen < pfx_len) {
        return 0;
    }
    if (u_memcmp(path, pfx, pfx_len) != 0) {
        return 0;
    }
    return (plen == pfx_len || path[pfx_len] == '/') ? 1 : 0;
}

static inline int vc_is_proc_or_dev(const char *p, size_t len) {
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

static uint32_t vc_fnv1a(const char *s, size_t len) {
    uint32_t h = 2166136261U;
    for (size_t i = 0U; i < len; i++) {
        h ^= (uint8_t)s[i];
        h *= 16777619U;
    }
    return h;
}

void vfs_cache_on_mounts_ready(
    const char *rootfs_real,
    const char *upper_real,
    const char *sock_real,
    const char *shm_real,
    char        mount_real_src[ULEXEC_MAX_MOUNTS][ULEXEC_MAX_PATH]
) {
    u_memset(&g_meta, 0, sizeof(g_meta));

    g_meta.rootfs_trim_len = (g_state.cfg.rootfs[0] == '/')
                             ? (uint16_t)vc_trim_len(g_state.cfg.rootfs) : 0U;
    g_meta.rootfs_real_len = (rootfs_real && rootfs_real[0] == '/')
                             ? (uint16_t)vc_trim_len(rootfs_real) : 0U;
    g_meta.upper_trim_len  = ((g_state.cfg.flags & ULEXEC_FLAG_OVERLAYFS) &&
                              g_state.cfg.upper_dir[0] == '/')
                             ? (uint16_t)vc_trim_len(g_state.cfg.upper_dir) : 0U;
    g_meta.upper_real_len  = (upper_real && upper_real[0] == '/')
                             ? (uint16_t)vc_trim_len(upper_real) : 0U;
    g_meta.sock_dir_len    = (g_state.cfg.sock_dir[0] == '/')
                             ? (uint16_t)vc_trim_len(g_state.cfg.sock_dir) : 0U;
    g_meta.sock_dir_real_len = (sock_real && sock_real[0] == '/')
                               ? (uint16_t)vc_trim_len(sock_real) : 0U;
    g_meta.shm_dir_len     = (g_state.cfg.shm_dir[0] == '/')
                             ? (uint16_t)vc_trim_len(g_state.cfg.shm_dir) : 0U;
    g_meta.shm_dir_real_len = (shm_real && shm_real[0] == '/')
                              ? (uint16_t)vc_trim_len(shm_real) : 0U;
    g_meta.has_internal_dirs = (g_meta.sock_dir_len > 1U || g_meta.shm_dir_len > 1U) ? 1U : 0U;

    uint32_t mc = g_state.cfg.mount_count;
    if (mc > ULEXEC_MAX_MOUNTS) {
        mc = ULEXEC_MAX_MOUNTS;
    }
    for (uint32_t i = 0U; i < mc; i++) {
        const ulexec_mount_t *m = &g_state.cfg.mounts[i];
        if (m->flags & ULEXEC_MOUNT_RO) {
            g_meta.mount_ro[i]  = 1U;
            g_meta.has_ro_mounts = 1U;
        }
        if (m->dst[0] != '/' || m->src[0] == '\0') {
            continue;
        }
        uint16_t dlen = (uint16_t)vc_trim_len(m->dst);
        g_meta.mount_dst_len[i] = dlen;
        g_meta.mount_src_len[i] = (m->src[0] == '/')
                                  ? (uint16_t)vc_trim_len(m->src) : 0U;
        g_meta.mount_real_src_len[i] = (mount_real_src && mount_real_src[i][0] == '/')
                                       ? (uint16_t)vc_trim_len(mount_real_src[i]) : 0U;
        if ((dlen == 5U && u_memcmp(m->dst, "/proc", 5U) == 0) ||
            (dlen == 4U && u_memcmp(m->dst, "/dev", 4U) == 0) ||
            (dlen == 4U && u_memcmp(m->dst, "/sys", 4U) == 0)) {
            g_meta.mount_passthrough[i] = 1U;
        }
    }

    const char *roots[2] = { g_state.cfg.rootfs, rootfs_real };
    size_t      rlens[2] = { (size_t)g_meta.rootfs_trim_len, (size_t)g_meta.rootfs_real_len };
    const char *idirs[4] = { g_state.cfg.sock_dir, sock_real, g_state.cfg.shm_dir, shm_real };
    size_t      ilens[4] = {
        (size_t)g_meta.sock_dir_len, (size_t)g_meta.sock_dir_real_len,
        (size_t)g_meta.shm_dir_len,  (size_t)g_meta.shm_dir_real_len
    };
    for (int r = 0; r < 2 && !g_meta.rootfs_in_internal_dir; r++) {
        if (!roots[r] || rlens[r] == 0U) {
            continue;
        }
        for (int d = 0; d < 4; d++) {
            if (!idirs[d] || ilens[d] <= 1U) {
                continue;
            }
            if (vc_prefix_match(roots[r], rlens[r], idirs[d], ilens[d]) ||
                vc_prefix_match(idirs[d], ilens[d], roots[r], rlens[r])) {
                g_meta.rootfs_in_internal_dir = 1U;
                break;
            }
        }
        if (g_meta.rootfs_in_internal_dir || !g_meta.has_ro_mounts) {
            continue;
        }
        for (uint32_t i = 0U; i < mc; i++) {
            if (!g_meta.mount_ro[i]) {
                continue;
            }
            const char *ms = g_state.cfg.mounts[i].src;
            size_t      ml = (size_t)g_meta.mount_src_len[i];
            const char *mr = (mount_real_src && mount_real_src[i][0] == '/')
                             ? mount_real_src[i] : NULL;
            size_t      mrl = (size_t)g_meta.mount_real_src_len[i];
            if ((ml > 1U && vc_prefix_match(ms, ml, roots[r], rlens[r])) ||
                (mrl > 1U && mr && vc_prefix_match(mr, mrl, roots[r], rlens[r]))) {
                g_meta.rootfs_in_internal_dir = 1U;
                break;
            }
        }
    }

    vc_mem_barrier();
    g_meta.ready = 1U;
}

const vfs_cache_meta_t *vfs_cache_meta(void) {
    return &g_meta;
}

int vfs_cache_find_mount(const char *vpath, size_t vlen, size_t *out_dst_len) {
    if (!vpath || vlen == 0U) {
        if (out_dst_len) {
            *out_dst_len = 0U;
        }
        return -1;
    }
    uint32_t mc = g_state.cfg.mount_count;
    if (mc > ULEXEC_MAX_MOUNTS) {
        mc = ULEXEC_MAX_MOUNTS;
    }

    int    best_idx     = -1;
    size_t best_dst_len = 0U;
    int    ready        = g_meta.ready ? 1 : 0;

    for (uint32_t i = 0U; i < mc; i++) {
        const ulexec_mount_t *m = &g_state.cfg.mounts[i];
        size_t dlen;
        if (ready) {
            dlen = (size_t)g_meta.mount_dst_len[i];
            if (dlen == 0U) {
                continue;
            }
        } else {
            if (m->dst[0] != '/' || m->src[0] == '\0') {
                continue;
            }
            dlen = vc_trim_len(m->dst);
        }
        if (vc_prefix_match(vpath, vlen, m->dst, dlen)) {
            if (best_idx < 0 || dlen >= best_dst_len) {
                best_idx     = (int)i;
                best_dst_len = dlen;
            }
        }
    }

    if (out_dst_len) {
        *out_dst_len = best_dst_len;
    }
    return best_idx;
}

uint32_t vfs_cache_prefix_gen(void) {
    return u_atomic_load32_acq(&g_prefix_gen) + 1U;
}

uint32_t vfs_cache_opq_gen(void) {
    return u_atomic_load32_acq(&g_opq_gen) + 1U;
}

void vfs_cache_invalidate_paths(int inv_opq, int inv_cwd) {
    u_atomic_add32_acqrel(&g_prefix_gen, 1U);
    if (inv_opq) {
        u_atomic_add32_acqrel(&g_opq_gen, 1U);
    }
    if (inv_cwd) {
        u_atomic_add32_acqrel(&g_cwd_gen, 1U);
    }
}

void vfs_cache_invalidate_cwd(void) {
    u_atomic_add32_acqrel(&g_cwd_gen, 1U);
}

void vfs_cache_disable_cwd(void) {
    u_atomic_store32_rel(&g_cwd.disabled, 1U);
    u_atomic_add32_acqrel(&g_cwd_gen, 1U);
}

int vfs_cache_get_cwd(char *out_vpath, size_t out_sz, int clamp_outside) {
    if (u_atomic_load32_acq(&g_cwd.disabled) != 0U ||
        u_atomic_load32_acq(&g_state.vfork_active) != 0U) {
        return -1;
    }
    uint32_t cur_gen = u_atomic_load32_acq(&g_cwd_gen);
    if (u_atomic_cas32(&g_cwd.lock, 0U, 1U) != 0U) {
        return -1;
    }
    int ret = -1;
    if (u_atomic_load32_acq(&g_cwd.disabled) == 0U &&
        g_cwd.state != 0U &&
        g_cwd.gen == cur_gen &&
        u_atomic_load32_acq(&g_cwd_gen) == cur_gen) {
        if (g_cwd.state == 2U) {
            if (clamp_outside) {
                if (out_vpath && out_sz >= 2U) {
                    out_vpath[0] = '/';
                    out_vpath[1] = '\0';
                    ret = 1;
                }
            } else {
                ret = 0;
            }
        } else if (g_cwd.state == 1U) {
            if (out_vpath && g_cwd.len > 0U && (size_t)g_cwd.len + 1U <= out_sz) {
                u_memcpy(out_vpath, g_cwd.vpath, (size_t)g_cwd.len + 1U);
                ret = 1;
            }
        }
    }
    u_atomic_store32_rel(&g_cwd.lock, 0U);
    return ret;
}

void vfs_cache_set_cwd_vpath(const char *vpath) {
    if (u_atomic_load32_acq(&g_cwd.disabled) != 0U) {
        return;
    }
    if (!vpath || vpath[0] != '/') {
        vfs_cache_invalidate_cwd();
        return;
    }
    size_t len = vc_trim_len(vpath);
    if (len == 0U || len >= VC_CWD_CAP || vc_is_proc_or_dev(vpath, len)) {
        vfs_cache_invalidate_cwd();
        return;
    }
    if (u_atomic_cas32(&g_cwd.lock, 0U, 1U) != 0U) {
        vfs_cache_invalidate_cwd();
        return;
    }
    uint32_t cur_gen = u_atomic_load32_acq(&g_cwd_gen);
    g_cwd.state = 0U;
    u_memcpy(g_cwd.vpath, vpath, len);
    g_cwd.vpath[len] = '\0';
    g_cwd.len   = (uint16_t)len;
    g_cwd.gen   = cur_gen;
    g_cwd.state = 1U;
    u_atomic_store32_rel(&g_cwd.lock, 0U);
}

void vfs_cache_set_cwd_outside(void) {
    if (u_atomic_load32_acq(&g_cwd.disabled) != 0U) {
        return;
    }
    if (u_atomic_cas32(&g_cwd.lock, 0U, 1U) != 0U) {
        vfs_cache_invalidate_cwd();
        return;
    }
    uint32_t cur_gen = u_atomic_load32_acq(&g_cwd_gen);
    g_cwd.state    = 0U;
    g_cwd.len      = 0U;
    g_cwd.vpath[0] = '\0';
    g_cwd.gen      = cur_gen;
    g_cwd.state    = 2U;
    u_atomic_store32_rel(&g_cwd.lock, 0U);
}

int vfs_cache_lookup_prefix(
    const char       *raw_dir,
    size_t            raw_len,
    vfs_prefix_hit_t *out,
    uint32_t         *out_gen
) {
    uint32_t cur_gen = vfs_cache_prefix_gen();
    if (out_gen) {
        *out_gen = cur_gen;
    }
    if (g_state.virt_chroot_active || vmnt_has_mounts() ||
        !raw_dir || raw_len <= 1U || raw_len >= VC_PFX_RAW_CAP ||
        raw_dir[0] != '/' || vc_is_proc_or_dev(raw_dir, raw_len)) {
        return 0;
    }
    uint32_t hash = vc_fnv1a(raw_dir, raw_len);
    vc_pfx_bucket_t *b = &g_pfx_cache[hash & (VC_PFX_BUCKETS - 1U)];
    if (u_atomic_cas32(&b->lock, 0U, 1U) != 0U) {
        return 0;
    }
    cur_gen = vfs_cache_prefix_gen();
    if (out_gen) {
        *out_gen = cur_gen;
    }
    int hit = 0;
    for (size_t w = 0U; w < VC_PFX_WAYS; w++) {
        const vc_pfx_entry_t *e = &b->ways[w];
        if (e->valid && e->gen == cur_gen && e->hash == hash &&
            e->raw_len == (uint16_t)raw_len &&
            u_memcmp(e->raw_dir, raw_dir, raw_len) == 0) {
            if (out) {
                u_memcpy(out, &e->val, sizeof(*out));
            }
            hit = 1;
            break;
        }
    }
    u_atomic_store32_rel(&b->lock, 0U);
    return hit;
}

void vfs_cache_store_prefix(
    const char             *raw_dir,
    size_t                  raw_len,
    uint32_t                snap_gen,
    const vfs_prefix_hit_t *val
) {
    if (g_state.virt_chroot_active || vmnt_has_mounts()) {
        return;
    }
    if (!raw_dir || !val || raw_len <= 1U || raw_len >= VC_PFX_RAW_CAP ||
        raw_dir[0] != '/' || val->canon_len <= 1U ||
        val->canon_len >= sizeof(val->canon_vpath) ||
        vc_is_proc_or_dev(raw_dir, raw_len) ||
        vc_is_proc_or_dev(val->canon_vpath, (size_t)val->canon_len)) {
        return;
    }
    if (vfs_cache_prefix_gen() != snap_gen) {
        return;
    }
    uint32_t hash = vc_fnv1a(raw_dir, raw_len);
    vc_pfx_bucket_t *b = &g_pfx_cache[hash & (VC_PFX_BUCKETS - 1U)];
    if (u_atomic_cas32(&b->lock, 0U, 1U) != 0U) {
        return;
    }
    if (vfs_cache_prefix_gen() == snap_gen) {
        size_t slot  = 0U;
        int    found = 0;
        for (size_t w = 0U; w < VC_PFX_WAYS; w++) {
            vc_pfx_entry_t *e = &b->ways[w];
            if (!e->valid || e->gen != snap_gen) {
                slot  = w;
                found = 1;
                break;
            }
            if (e->hash == hash && e->raw_len == (uint16_t)raw_len &&
                u_memcmp(e->raw_dir, raw_dir, raw_len) == 0) {
                slot  = w;
                found = 1;
                break;
            }
        }
        if (!found) {
            slot = (size_t)(b->next_evict & (VC_PFX_WAYS - 1U));
            b->next_evict++;
        }
        vc_pfx_entry_t *dst = &b->ways[slot];
        dst->valid   = 0U;
        dst->gen     = snap_gen;
        dst->hash    = hash;
        dst->raw_len = (uint16_t)raw_len;
        u_memcpy(dst->raw_dir, raw_dir, raw_len);
        dst->raw_dir[raw_len] = '\0';
        u_memcpy(dst->val.canon_vpath, val->canon_vpath, (size_t)val->canon_len);
        dst->val.canon_vpath[val->canon_len] = '\0';
        dst->val.canon_len        = val->canon_len;
        dst->val.lower_alive_mask = val->lower_alive_mask;
        dst->val.in_ovl           = val->in_ovl;
        dst->val.upper_alive      = val->upper_alive;
        dst->val.self_opq         = val->self_opq;
        dst->val.root_opq         = val->root_opq;
        dst->val.hops             = val->hops;
        dst->valid = 1U;
    }
    u_atomic_store32_rel(&b->lock, 0U);
}

int vfs_cache_get_root_opq(uint32_t snap_gen) {
    if (vfs_cache_opq_gen() != snap_gen) {
        return -1;
    }
    if (u_atomic_cas32(&g_root_opq.lock, 0U, 1U) != 0U) {
        return -1;
    }
    int res = -1;
    if (g_root_opq.valid && g_root_opq.gen == snap_gen &&
        vfs_cache_opq_gen() == snap_gen) {
        res = (int)g_root_opq.val;
    }
    u_atomic_store32_rel(&g_root_opq.lock, 0U);
    return res;
}

void vfs_cache_set_root_opq(uint32_t snap_gen, int val) {
    if (vfs_cache_opq_gen() != snap_gen) {
        return;
    }
    if (u_atomic_cas32(&g_root_opq.lock, 0U, 1U) != 0U) {
        return;
    }
    if (vfs_cache_opq_gen() == snap_gen) {
        g_root_opq.valid = 0U;
        if (g_root_opq.gen != snap_gen) {
            g_root_opq.lmask_valid = 0U;
        }
        g_root_opq.gen   = snap_gen;
        g_root_opq.val   = val ? 1U : 0U;
        g_root_opq.valid = 1U;
    }
    u_atomic_store32_rel(&g_root_opq.lock, 0U);
}

int vfs_cache_get_root_lower_mask(uint32_t snap_gen, uint16_t *out_mask) {
    if (!out_mask || vfs_cache_opq_gen() != snap_gen) {
        return 0;
    }
    if (u_atomic_cas32(&g_root_opq.lock, 0U, 1U) != 0U) {
        return 0;
    }
    int hit = 0;
    if (g_root_opq.lmask_valid && g_root_opq.gen == snap_gen &&
        vfs_cache_opq_gen() == snap_gen) {
        *out_mask = g_root_opq.lmask;
        hit = 1;
    }
    u_atomic_store32_rel(&g_root_opq.lock, 0U);
    return hit;
}

void vfs_cache_set_root_lower_mask(uint32_t snap_gen, uint16_t mask) {
    if (vfs_cache_opq_gen() != snap_gen) {
        return;
    }
    if (u_atomic_cas32(&g_root_opq.lock, 0U, 1U) != 0U) {
        return;
    }
    if (vfs_cache_opq_gen() == snap_gen) {
        if (g_root_opq.gen != snap_gen) {
            g_root_opq.valid = 0U;
        }
        g_root_opq.lmask_valid = 0U;
        g_root_opq.gen         = snap_gen;
        g_root_opq.lmask       = mask;
        g_root_opq.lmask_valid = 1U;
    }
    u_atomic_store32_rel(&g_root_opq.lock, 0U);
}

int vfs_cache_lookup_opq(const char *upper_dir_host, size_t len, uint32_t snap_gen) {
    if (!upper_dir_host || len <= 1U || len >= VC_OPQ_CAP ||
        vfs_cache_opq_gen() != snap_gen) {
        return -1;
    }
    uint32_t hash = vc_fnv1a(upper_dir_host, len);
    vc_opq_bucket_t *b = &g_opq_cache[hash & (VC_OPQ_BUCKETS - 1U)];
    if (u_atomic_cas32(&b->lock, 0U, 1U) != 0U) {
        return -1;
    }
    int found = -1;
    if (vfs_cache_opq_gen() == snap_gen) {
        for (size_t w = 0U; w < VC_OPQ_WAYS; w++) {
            const vc_opq_entry_t *e = &b->ways[w];
            if (e->valid && e->gen == snap_gen && e->hash == hash &&
                e->len == (uint16_t)len &&
                u_memcmp(e->path, upper_dir_host, len) == 0) {
                found = (int)e->has_opq;
                break;
            }
        }
    }
    u_atomic_store32_rel(&b->lock, 0U);
    return found;
}

void vfs_cache_store_opq(const char *upper_dir_host, size_t len, uint32_t snap_gen, int has_opq) {
    if (!upper_dir_host || len <= 1U || len >= VC_OPQ_CAP ||
        vfs_cache_opq_gen() != snap_gen) {
        return;
    }
    uint32_t hash = vc_fnv1a(upper_dir_host, len);
    vc_opq_bucket_t *b = &g_opq_cache[hash & (VC_OPQ_BUCKETS - 1U)];
    if (u_atomic_cas32(&b->lock, 0U, 1U) != 0U) {
        return;
    }
    if (vfs_cache_opq_gen() == snap_gen) {
        size_t slot  = 0U;
        int    found = 0;
        for (size_t w = 0U; w < VC_OPQ_WAYS; w++) {
            vc_opq_entry_t *e = &b->ways[w];
            if (!e->valid || e->gen != snap_gen) {
                slot  = w;
                found = 1;
                break;
            }
            if (e->hash == hash && e->len == (uint16_t)len &&
                u_memcmp(e->path, upper_dir_host, len) == 0) {
                slot  = w;
                found = 1;
                break;
            }
        }
        if (!found) {
            slot = (size_t)(b->next_evict & (VC_OPQ_WAYS - 1U));
            b->next_evict++;
        }
        vc_opq_entry_t *dst = &b->ways[slot];
        dst->valid   = 0U;
        dst->gen     = snap_gen;
        dst->hash    = hash;
        dst->len     = (uint16_t)len;
        dst->has_opq = has_opq ? 1U : 0U;
        u_memcpy(dst->path, upper_dir_host, len);
        dst->path[len] = '\0';
        dst->valid = 1U;
    }
    u_atomic_store32_rel(&b->lock, 0U);
}

static int vc_open_protected_dirfd(
    const char        *dir_path,
    int                target_fd,
    volatile int      *state_ptr,
    int               *fd_ptr,
    volatile uint32_t *lock_ptr
) {
    int st = *state_ptr;
    if (st == 1) {
        vc_mem_barrier();
        return *fd_ptr;
    }
    if (st < 0 || !g_state.sigsys_ready) {
        return -1;
    }
    if (!dir_path || dir_path[0] != '/' || u_strlen(dir_path) <= 1U) {
        return -1;
    }
    if (u_atomic_cas32(lock_ptr, 0U, 1U) != 0U) {
        return -1;
    }
    if (*state_ptr == 0) {
        long tfd = raw_syscall(U_NR_openat, U_AT_FDCWD,
                               (long)(uintptr_t)dir_path,
                               (long)(U_O_PATH | U_O_DIRECTORY | U_O_CLOEXEC),
                               0, 0, 0);
        if (tfd >= 0) {
            int rfd = (int)tfd;
            if (rfd != target_fd) {
                if (raw_syscall(U_NR_fcntl, (long)target_fd,
                                VC_U_F_GETFD, 0, 0, 0, 0) < 0) {
                    long dr = raw_syscall(U_NR_dup3, tfd,
                                          (long)target_fd,
                                          (long)U_O_CLOEXEC, 0, 0, 0);
                    if (dr == (long)target_fd) {
                        raw_syscall(U_NR_close, tfd, 0, 0, 0, 0, 0);
                        rfd = target_fd;
                    }
                }
            }
            if (rfd == target_fd) {
                *fd_ptr = rfd;
                u_atomic_store_rel(state_ptr, 1);
            } else {
                raw_syscall(U_NR_close, tfd, 0, 0, 0, 0, 0);
                u_atomic_store_rel(state_ptr, -1);
            }
        } else {
            u_atomic_store_rel(state_ptr, -1);
        }
    }
    int res = (*state_ptr == 1) ? *fd_ptr : -1;
    u_atomic_store32_rel(lock_ptr, 0U);
    return res;
}

int vfs_cache_get_root_fd(void) {
    return vc_open_protected_dirfd(
        g_state.cfg.rootfs,
        ULEXEC_ROOT_FD_TARGET,
        &g_state.root_dir_state,
        &g_state.root_dir_fd,
        &g_root_fd_lock
    );
}

int vfs_cache_get_upper_fd(void) {
    if (!vfs_overlay_active()) {
        return -1;
    }
    return vc_open_protected_dirfd(
        g_state.cfg.upper_dir,
        ULEXEC_UPPER_FD_TARGET,
        &g_state.upper_dir_state,
        &g_state.upper_dir_fd,
        &g_upper_fd_lock
    );
}

int vfs_cache_get_lower_fd(uint32_t idx) {
    if (idx == 0U) {
        return vfs_cache_get_root_fd();
    }
    uint32_t cnt = g_state.ovl_lower_count;
    if (cnt > ULEXEC_MAX_OVL_LOWERS) {
        cnt = ULEXEC_MAX_OVL_LOWERS;
    }
    if (!vfs_overlay_active() || idx >= cnt || g_state.ovl_lowers[idx][0] != '/') {
        return -1;
    }
    return vc_open_protected_dirfd(
        g_state.ovl_lowers[idx],
        ULEXEC_OVL_LOWER_FD_BASE + (int)idx,
        &g_state.ovl_lower_fd_state[idx],
        &g_state.ovl_lower_fds[idx],
        &g_lower_fd_locks[idx]
    );
}

static inline const char *vc_match_prefix_rel(
    const char *host_path,
    const char *dir_path,
    size_t      dir_len
) {
    if (dir_len <= 1U || dir_path[0] != '/') {
        return NULL;
    }
    if (u_strncmp(host_path, dir_path, dir_len) != 0 || host_path[dir_len] != '/') {
        return NULL;
    }
    const char *rel = host_path + dir_len + 1U;
    while (*rel == '/') {
        rel++;
    }
    return (*rel != '\0') ? rel : NULL;
}

void vfs_cache_host_rel(const char *host_path, int *out_dirfd, const char **out_rel) {
    if (!out_dirfd || !out_rel) {
        return;
    }
    *out_dirfd = U_AT_FDCWD;
    *out_rel   = host_path;
    if (!host_path || host_path[0] != '/' || !g_state.sigsys_ready) {
        return;
    }

    int    ovl  = vfs_overlay_active();
    size_t rlen = g_state.rootfs_len;
    size_t ulen = ovl ? g_state.upper_dir_len : 0U;

    /* Multi-layer OverlayFS: pick longest matching prefix across upper + L0..L{N-1}. */
    if (ovl && g_state.ovl_lower_count > 1U) {
        uint32_t nlow = g_state.ovl_lower_count;
        if (nlow > ULEXEC_MAX_OVL_LOWERS) {
            nlow = ULEXEC_MAX_OVL_LOWERS;
        }
        int         best_kind = -1; /* -2 = upper, >=0 = lower idx */
        size_t      best_len  = 0U;
        const char *best_rel  = NULL;

        const char *rel = vc_match_prefix_rel(host_path, g_state.cfg.upper_dir, ulen);
        if (rel && ulen >= best_len) {
            best_kind = -2;
            best_len  = ulen;
            best_rel  = rel;
        }
        rel = vc_match_prefix_rel(host_path, g_state.cfg.rootfs, rlen);
        if (rel && rlen > best_len) {
            best_kind = 0;
            best_len  = rlen;
            best_rel  = rel;
        }
        for (uint32_t i = 1U; i < nlow; i++) {
            size_t llen = g_state.ovl_lower_lens[i];
            if (llen > best_len) {
                rel = vc_match_prefix_rel(host_path, g_state.ovl_lowers[i], llen);
                if (rel) {
                    best_kind = (int)i;
                    best_len  = llen;
                    best_rel  = rel;
                }
            }
        }
        if (best_rel) {
            int dfd = (best_kind == -2) ? vfs_cache_get_upper_fd()
                                        : vfs_cache_get_lower_fd((uint32_t)best_kind);
            if (dfd >= 0) {
                *out_dirfd = dfd;
                *out_rel   = best_rel;
                return;
            }
        }
        return;
    }

    /* Check longer prefix first (upper_dir wins ties) so nested upper_dir/rootfs never misroutes. */
    if (ovl && ulen >= rlen) {
        const char *rel = vc_match_prefix_rel(host_path, g_state.cfg.upper_dir, ulen);
        if (rel) {
            int ufd = vfs_cache_get_upper_fd();
            if (ufd >= 0) {
                *out_dirfd = ufd;
                *out_rel   = rel;
                return;
            }
        }
        rel = vc_match_prefix_rel(host_path, g_state.cfg.rootfs, rlen);
        if (rel) {
            int rfd = vfs_cache_get_root_fd();
            if (rfd >= 0) {
                *out_dirfd = rfd;
                *out_rel   = rel;
                return;
            }
        }
        return;
    }

    const char *rel = vc_match_prefix_rel(host_path, g_state.cfg.rootfs, rlen);
    if (rel) {
        int rfd = vfs_cache_get_root_fd();
        if (rfd >= 0) {
            *out_dirfd = rfd;
            *out_rel   = rel;
            return;
        }
    }
    if (ovl) {
        rel = vc_match_prefix_rel(host_path, g_state.cfg.upper_dir, ulen);
        if (rel) {
            int ufd = vfs_cache_get_upper_fd();
            if (ufd >= 0) {
                *out_dirfd = ufd;
                *out_rel   = rel;
                return;
            }
        }
    }
}

int vfs_cache_is_internal_fd(int fd) {
    if (fd < 0) {
        return 0;
    }
    int rst = g_state.root_dir_state;
    int ust = g_state.upper_dir_state;
    int ost = g_state.openat2_state;
    vc_mem_barrier();
    if (rst == 1 && fd == g_state.root_dir_fd) {
        return 1;
    }
    if (ust == 1 && fd == g_state.upper_dir_fd) {
        return 1;
    }
    if (ost == 1 && fd == g_state.openat2_root_fd) {
        return 1;
    }
    uint32_t nlow = g_state.ovl_lower_count;
    if (nlow > ULEXEC_MAX_OVL_LOWERS) {
        nlow = ULEXEC_MAX_OVL_LOWERS;
    }
    for (uint32_t i = 1U; i < nlow; i++) {
        if (g_state.ovl_lower_fd_state[i] == 1 && fd == g_state.ovl_lower_fds[i]) {
            return 1;
        }
    }
    return 0;
}

int vfs_cache_collect_internal_fds(
    unsigned int  first,
    unsigned int  last,
    unsigned int *out_fds,
    int           cap
) {
    if (!out_fds || cap <= 0 || first > last) {
        return 0;
    }
    int cands[3 + ULEXEC_MAX_OVL_LOWERS];
    int nc = 0;

    int rst = g_state.root_dir_state;
    int ust = g_state.upper_dir_state;
    int ost = g_state.openat2_state;
    vc_mem_barrier();

    if (rst == 1 && g_state.root_dir_fd >= 0) {
        cands[nc++] = g_state.root_dir_fd;
    }
    if (ust == 1 && g_state.upper_dir_fd >= 0) {
        cands[nc++] = g_state.upper_dir_fd;
    }
    if (ost == 1 && g_state.openat2_root_fd >= 0) {
        cands[nc++] = g_state.openat2_root_fd;
    }
    uint32_t nlow = g_state.ovl_lower_count;
    if (nlow > ULEXEC_MAX_OVL_LOWERS) {
        nlow = ULEXEC_MAX_OVL_LOWERS;
    }
    for (uint32_t i = 1U; i < nlow; i++) {
        if (g_state.ovl_lower_fd_state[i] == 1 && g_state.ovl_lower_fds[i] >= 0) {
            cands[nc++] = g_state.ovl_lower_fds[i];
        }
    }

    int n = 0;
    for (int i = 0; i < nc && n < cap; i++) {
        unsigned int ufd = (unsigned int)cands[i];
        if (ufd < first || ufd > last) {
            continue;
        }
        int dup = 0;
        for (int j = 0; j < n; j++) {
            if (out_fds[j] == ufd) {
                dup = 1;
                break;
            }
        }
        if (!dup) {
            out_fds[n++] = ufd;
        }
    }
    return n;
}

long vfs_cache_try_openat2(int dirfd, const char *path, int oflags, long mode, int *out_handled) {
    if (out_handled) {
        *out_handled = 0;
    }
    /* Mandatory safety gate: only probe/run after sigsys_handler is installed
     * (so Zygote seccomp SIGSYS traps on syscall 437 convert to -ENOSYS). */
    vmnt_sync_pivot_root();
    if (!g_state.sigsys_ready || g_state.openat2_state < 0 || vfs_overlay_active() ||
        g_state.virt_chroot_active || vmnt_has_mounts()) {
        return 0L;
    }
    if (!g_meta.ready || !path || path[0] == '\0') {
        return 0L;
    }
    if ((oflags & U_O_TMPFILE) == U_O_TMPFILE) {
        return 0L;
    }
    if (path[0] != '/' && dirfd != U_AT_FDCWD) {
        return 0L;
    }

    char   vpath[VC_VPATH_CAP];
    size_t vlen = 0U;
    if (path[0] == '/') {
        vpath[0] = '/';
        vpath[1] = '\0';
        vlen     = 1U;
    } else {
        if (vfs_cache_get_cwd(vpath, sizeof(vpath) - 2U, 0) != 1) {
            return 0L;
        }
        vlen = vc_trim_len(vpath);
        if (vlen == 0U || vpath[0] != '/') {
            return 0L;
        }
        vpath[vlen] = '\0';
    }

    const char *p = path;
    while (*p != '\0') {
        while (*p == '/') {
            p++;
        }
        if (*p == '\0') {
            break;
        }
        const char *cs = p;
        while (*p != '\0' && *p != '/') {
            p++;
        }
        size_t clen = (size_t)(p - cs);
        if (clen == 1U && cs[0] == '.') {
            continue;
        }
        if (clen == 2U && cs[0] == '.' && cs[1] == '.') {
            return 0L;
        }
        if (clen >= 9U && cs[0] == '.' && cs[1] == 'u' &&
            u_memcmp(cs, ".uphl_", 6U) == 0) {
            return 0L;
        }
        size_t need = (vlen == 1U) ? (1U + clen) : (vlen + 1U + clen);
        if (need + 2U > sizeof(vpath)) {
            return 0L;
        }
        if (vlen > 1U) {
            vpath[vlen++] = '/';
        }
        u_memcpy(vpath + vlen, cs, clen);
        vlen += clen;
        vpath[vlen] = '\0';
    }
    int trailing_slash = (p > path && p[-1] == '/') ? 1 : 0;

    if (vc_is_proc_or_dev(vpath, vlen)) {
        return 0L;
    }
    if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) &&
        vlen >= 14U && u_memcmp(vpath, "/sys/fs/cgroup", 14U) == 0 &&
        (vlen == 14U || vpath[14] == '/')) {
        return 0L;
    }
    if (g_state.gpu_enabled != 0U) {
        if ((vlen >= 10U && u_memcmp(vpath, "/etc/glvnd", 10U) == 0) ||
            (vlen >= 11U && u_memcmp(vpath, "/etc/vulkan", 11U) == 0) ||
            (vlen >= 16U && u_memcmp(vpath, "/usr/lib/.uproot", 16U) == 0) ||
            (vlen == 21U && u_memcmp(vpath, "/tmp/.uproot-gpu.sock", 21U) == 0) ||
            (vlen == 24U && u_memcmp(vpath, "/tmp/.uproot-gpu.sock.mc", 24U) == 0) ||
            (vlen >= 32U && vlen <= 52U && vpath[1] == 'u' &&
             (u_memcmp(vpath + vlen - 23U, "libuproot_mediacodec.so", 23U) == 0 ||
              u_memcmp(vpath + vlen - 19U, "uproot_drv_video.so", 19U) == 0)) ||
            ((g_state.gpu_enabled & 2U) != 0U && vlen >= 11U &&
             ((vlen >= 15U && u_memcmp(vpath, "/usr/lib/libEGL", 15U) == 0) ||
              (vlen >= 18U && u_memcmp(vpath, "/usr/lib/libGLESv2", 18U) == 0) ||
              (u_memcmp(vpath, "/lib/libEGL", 11U) == 0) ||
              (vlen >= 14U && u_memcmp(vpath, "/lib/libGLESv2", 14U) == 0)))) {
            return 0L;
        }
    }
    if (vfs_cache_find_mount(vpath, vlen, NULL) >= 0) {
        return 0L;
    }

    int is_write = (((oflags & 3) != U_O_RDONLY) ||
                    (oflags & (U_O_CREAT | U_O_TRUNC | U_O_APPEND))) ? 1 : 0;
    if (is_write && g_meta.rootfs_in_internal_dir) {
        return 0L;
    }

    if (g_state.openat2_state == 0) {
        if (u_atomic_cas32(&g_openat2_probe_lock, 0U, 1U) != 0U) {
            return 0L;
        }
        if (g_state.openat2_state == 0) {
            u_open_how_t probe;
            u_memset(&probe, 0, sizeof(probe));
            probe.flags   = (uint64_t)(U_O_RDONLY | U_O_CLOEXEC);
            probe.resolve = VC_RESOLVE_IN_ROOT | VC_RESOLVE_NO_SYMLINKS | VC_RESOLVE_NO_MAGICLINKS;
            long pr = raw_syscall(U_NR_openat2, -1L, (long)(uintptr_t)".",
                                  (long)(uintptr_t)&probe, (long)sizeof(probe), 0, 0);
            if (pr == -U_EBADF) {
                int rfd = vfs_cache_get_root_fd();
                if (rfd >= 0) {
                    g_state.openat2_root_fd = rfd;
                    u_atomic_store_rel(&g_state.openat2_state, 1);
                } else if (g_state.root_dir_state < 0 ||
                           g_state.cfg.rootfs[0] != '/' ||
                           u_strlen(g_state.cfg.rootfs) <= 1U) {
                    u_atomic_store_rel(&g_state.openat2_state, -1);
                }
            } else {
                u_atomic_store_rel(&g_state.openat2_state, -1);
            }
        }
        u_atomic_store32_rel(&g_openat2_probe_lock, 0U);
    }

    if (g_state.openat2_state != 1) {
        return 0L;
    }
    vc_mem_barrier();

    const char *rel_path;
    if (vlen == 1U) {
        rel_path = ".";
    } else {
        if (trailing_slash) {
            vpath[vlen++] = '/';
            vpath[vlen]   = '\0';
        }
        rel_path = vpath + 1;
    }

    u_open_how_t how;
    u_memset(&how, 0, sizeof(how));
    how.flags   = (uint64_t)(uint32_t)oflags;
    how.mode    = (oflags & U_O_CREAT) ? (uint64_t)(mode & 07777L) : 0ULL;
    how.resolve = VC_RESOLVE_IN_ROOT | VC_RESOLVE_NO_SYMLINKS | VC_RESOLVE_NO_MAGICLINKS;

    long ret = raw_syscall(U_NR_openat2, (long)g_state.openat2_root_fd,
                           (long)(uintptr_t)rel_path,
                           (long)(uintptr_t)&how, (long)sizeof(how), 0, 0);
    if (ret == -U_ENOSYS || ret == -U_EPERM) {
        u_atomic_store_rel(&g_state.openat2_state, -1);
        return 0L;
    }
    if (ret == -U_ELOOP || ret == -VC_U_EOPNOTSUPP ||
        ret == -U_EINVAL || ret == -U_EXDEV) {
        return 0L;
    }

    if (out_handled) {
        *out_handled = 1;
    }
    return ret;
}
