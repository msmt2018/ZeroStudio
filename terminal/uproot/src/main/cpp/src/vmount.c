/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * vmount.c - Wave 3 #1 Virtual mount()/umount2()/pivot_root() & Matryoshka Mount Namespaces
 *
 * Clean-room freestanding C11 implementation (zero libc, zero NEON/FP):
 *   - Shared MAP_SHARED mount table (<shm_dir>/.vmnt_<ns_id>.bin) with
 *     cross-process futex lock so mounts created by child /usr/bin/mount are
 *     instantly visible to parent/sibling processes in the same mount namespace.
 *   - Copy-on-Unshare isolation on CLONE_NEWNS (arbitrary Matryoshka nesting depth).
 *   - Supports tmpfs/ramfs, --bind/--rbind, MS_REMOUNT (ro/rw/nosuid/noexec/nodev),
 *     MS_MOVE, propagation flags (MS_PRIVATE/SLAVE/SHARED/UNBINDABLE), proc, sysfs,
 *     devpts, devtmpfs, dynamic overlay (multi-lowerdir + upperdir CoW + whiteout +
 *     merged getdents64), umount2 (LIFO), and pivot_root().
 *   - 0% hotpath overhead when count == 0 (single atomic load).
 */

#include "ulexec.h"

#define VMNT_MAGIC         0x544E4D56U /* "VMNT" */
#define VMNT_MAX_ENTRIES   64U
#define VMNT_MAX_LOWERS    6U
#define VMNT_PATH_MAX      320U

#define U_S_IFMT           0170000U
#define U_S_IFDIR          0040000U
#define U_S_IFLNK          0120000U
#ifndef U_EBUSY
#define U_EBUSY            16
#endif

#define U_MS_RDONLY        (1UL << 0)
#define U_MS_NOSUID        (1UL << 1)
#define U_MS_NODEV         (1UL << 2)
#define U_MS_NOEXEC        (1UL << 3)
#define U_MS_REMOUNT       (1UL << 5)
#define U_MS_NOATIME       (1UL << 10)
#define U_MS_BIND          (1UL << 12)
#define U_MS_MOVE          (1UL << 13)
#define U_MS_REC           (1UL << 14)
#define U_MS_UNBINDABLE    (1UL << 17)
#define U_MS_PRIVATE       (1UL << 18)
#define U_MS_SLAVE         (1UL << 19)
#define U_MS_SHARED        (1UL << 20)
#define U_MS_PROP_MASK     (U_MS_UNBINDABLE | U_MS_PRIVATE | U_MS_SLAVE | U_MS_SHARED)
#define U_MS_PERSIST_MASK  (U_MS_RDONLY | U_MS_NOSUID | U_MS_NODEV | U_MS_NOEXEC | U_MS_NOATIME)

#define U_UMOUNT_NOFOLLOW  8

#define U_TMPFS_MAGIC      0x01021994ULL
#define U_PROC_MAGIC       0x00009fa0ULL
#define U_SYSFS_MAGIC      0x62656572ULL
#define U_DEVPTS_MAGIC     0x00001cd1ULL
#define U_OVERLAYFS_MAGIC  0x794c7630ULL

#define U_ST_RDONLY        0x0001ULL
#define U_ST_NOSUID        0x0002ULL
#define U_ST_NODEV         0x0004ULL
#define U_ST_NOEXEC        0x0008ULL

typedef struct {
    uint8_t  active;
    uint8_t  type;
    uint8_t  is_file;
    uint8_t  n_lowers;
    uint32_t mnt_id;
    uint32_t flags;
    uint16_t dst_len;
    uint16_t host_src_len;
    uint64_t size_bytes;
    char     dst[VMNT_PATH_MAX];
    char     host_src[VMNT_PATH_MAX];
    char     source_label[96];
    char     ovl_lowers[VMNT_MAX_LOWERS][VMNT_PATH_MAX];
} vmnt_entry_t;

typedef struct __attribute__((aligned(64))) {
    uint32_t          magic;
    uint32_t          _pad0;
    volatile uint64_t lock;
    volatile uint32_t seq;
    volatile uint32_t count;
    volatile uint32_t ovl_count;
    volatile uint32_t vproc_count;
    volatile uint32_t next_id;
    volatile uint32_t pivot_gen;
    uint8_t           pivot_active;
    uint8_t           pivot_is_fdinfo;
    uint16_t          pivot_len;
    char              pivot_vpath[VMNT_PATH_MAX];
    vmnt_entry_t      entries[VMNT_MAX_ENTRIES];
} vmnt_table_t;

static vmnt_table_t *g_vmnt_tbl       = NULL;
static size_t        g_vmnt_msz       = 0U;
static uint32_t      g_vmnt_ns_id     = 0U;
static uint32_t      g_vmnt_pivot_gen = 0U;

/* Merged directory tracking for dynamic VMNT_TYPE_OVERLAY mounts (tiny 16-slot pool). */
#define VMNT_DIR_SLOTS 16
typedef struct {
    uint8_t  in_use;
    int      fd;
    uint32_t size;
    uint32_t off;
} vmnt_dir_slot_t;

static vmnt_dir_slot_t   g_vmnt_dirs[VMNT_DIR_SLOTS];
static volatile uint32_t g_vmnt_dir_lock   = 0U;
static volatile uint32_t g_vmnt_dir_active = 0U;

/* =========================================================================
 * Tiny freestanding helpers
 * ========================================================================= */

static size_t vm_trim_len(const char *p) {
    if (!p) return 0U;
    size_t n = u_strlen(p);
    while (n > 1U && p[n - 1U] == '/') {
        n--;
    }
    return n;
}

static int vm_prefix_match(const char *path, size_t plen, const char *pfx, size_t pfx_len) {
    if (pfx_len == 0U || plen < pfx_len) {
        return 0;
    }
    if (pfx_len == 1U && pfx[0] == '/') {
        return (path[0] == '/') ? 1 : 0;
    }
    if (u_memcmp(path, pfx, pfx_len) != 0) {
        return 0;
    }
    return (plen == pfx_len || path[pfx_len] == '/') ? 1 : 0;
}

static int vm_join_path(const char *base, size_t blen, const char *tail, size_t tlen,
                        char *out, size_t cap, size_t *out_len) {
    while (blen > 1U && base[blen - 1U] == '/') {
        blen--;
    }
    if (tlen == 0U) {
        if (blen + 1U > cap) return -U_ENAMETOOLONG;
        u_memcpy(out, base, blen);
        out[blen] = '\0';
        if (out_len) *out_len = blen;
        return 0;
    }
    if (blen == 1U && base[0] == '/') {
        if (tail[0] == '/') {
            if (tlen + 1U > cap) return -U_ENAMETOOLONG;
            u_memcpy(out, tail, tlen);
            out[tlen] = '\0';
            if (out_len) *out_len = tlen;
            return 0;
        }
        if (1U + tlen + 1U > cap) return -U_ENAMETOOLONG;
        out[0] = '/';
        u_memcpy(out + 1U, tail, tlen);
        out[1U + tlen] = '\0';
        if (out_len) *out_len = 1U + tlen;
        return 0;
    }
    int need_slash = (tail[0] != '/') ? 1 : 0;
    size_t total = blen + (size_t)need_slash + tlen;
    if (total + 1U > cap) return -U_ENAMETOOLONG;
    u_memcpy(out, base, blen);
    size_t pos = blen;
    if (need_slash) out[pos++] = '/';
    u_memcpy(out + pos, tail, tlen);
    out[total] = '\0';
    if (out_len) *out_len = total;
    return 0;
}

static void vm_buf_append(char *dst, size_t cap, size_t *pos, const char *s, size_t n) {
    if (*pos >= cap || n == 0U) return;
    size_t avail = cap - *pos;
    if (n > avail) n = avail;
    u_memcpy(dst + *pos, s, n);
    *pos += n;
}

static void vm_buf_str(char *dst, size_t cap, size_t *pos, const char *s) {
    vm_buf_append(dst, cap, pos, s, u_strlen(s));
}

static void vm_buf_u64(char *dst, size_t cap, size_t *pos, uint64_t v) {
    char tmp[24];
    u_fmt_u64(v, tmp, sizeof(tmp));
    vm_buf_str(dst, cap, pos, tmp);
}

static size_t vm_mmap_size(void) {
    size_t pg = g_state.page_size ? g_state.page_size : 4096U;
    return (sizeof(vmnt_table_t) + pg - 1U) & ~(pg - 1U);
}

static int vm_build_table_path(uint32_t ns_id, char *out, size_t cap) {
    if (g_state.cfg.shm_dir[0] != '/') {
        return -1;
    }
    size_t slen = vm_trim_len(g_state.cfg.shm_dir);
    if (slen == 0U || slen + 32U >= cap) {
        return -1;
    }
    size_t pos = 0U;
    vm_buf_append(out, cap - 1U, &pos, g_state.cfg.shm_dir, slen);
    vm_buf_str(out, cap - 1U, &pos, "/.vmnt_");
    vm_buf_u64(out, cap - 1U, &pos, (uint64_t)ns_id);
    vm_buf_str(out, cap - 1U, &pos, ".bin");
    out[pos] = '\0';
    return 0;
}

static void vm_ensure_shm_dir(void) {
    if (g_state.cfg.shm_dir[0] != '/') return;
    raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)g_state.cfg.shm_dir, 0700, 0, 0, 0);
}

/* =========================================================================
 * Lifecycle: init, CLONE_NEWNS snapshot, internal VMA tracking
 * ========================================================================= */

void vmnt_init(uint32_t ns_id) {
    if (g_state.cfg.shm_dir[0] != '/') {
        return;
    }
    vm_ensure_shm_dir();
    char path[ULEXEC_MAX_PATH];
    if (vm_build_table_path(ns_id, path, sizeof(path)) != 0) {
        return;
    }
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDWR | U_O_CREAT | U_O_CLOEXEC, 0600, 0, 0);
    if (fd < 0) {
        return;
    }
    raw_syscall(U_NR_flock, fd, U_LOCK_EX, 0, 0, 0, 0);
    struct u_stat st;
    size_t msz = vm_mmap_size();
    int need_init = 0;
    if (raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)&st, 0, 0, 0, 0) == 0 &&
        (uint64_t)st.st_size < (uint64_t)msz) {
        if (raw_syscall(U_NR_ftruncate, fd, (long)msz, 0, 0, 0, 0) < 0) {
            raw_syscall(U_NR_flock, fd, U_LOCK_UN, 0, 0, 0, 0);
            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            return;
        }
        need_init = 1;
    }
    long map = u_sys_mmap(0, msz, U_PROT_READ | U_PROT_WRITE, U_MAP_SHARED, fd, 0ULL);
    if (map < 0 && map > -4096) {
        raw_syscall(U_NR_flock, fd, U_LOCK_UN, 0, 0, 0, 0);
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return;
    }
    vmnt_table_t *tbl = (vmnt_table_t *)(uintptr_t)map;
    if (need_init || tbl->magic != VMNT_MAGIC) {
        u_memset(tbl, 0, sizeof(*tbl));
        tbl->magic   = VMNT_MAGIC;
        tbl->next_id = 100U;
    }
    raw_syscall(U_NR_flock, fd, U_LOCK_UN, 0, 0, 0, 0);
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);

    if (g_vmnt_tbl && g_vmnt_msz > 0U) {
        raw_syscall(U_NR_munmap, (long)(uintptr_t)g_vmnt_tbl, (long)g_vmnt_msz, 0, 0, 0, 0);
    }
    g_vmnt_tbl       = tbl;
    g_vmnt_msz       = msz;
    g_vmnt_ns_id     = ns_id;
    g_vmnt_pivot_gen = 0U;
    vmnt_sync_pivot_root();
}

void vmnt_on_newns(void) {
    if (g_state.cfg.shm_dir[0] != '/') {
        return;
    }
    vm_ensure_shm_dir();
    size_t msz = vm_mmap_size();
    uint32_t seed = ((uint32_t)u_host_pid() << 12) ^ (g_state.virt_ns_seq * 2654435761U) ^
                    (g_vmnt_ns_id + 1U);
    if (seed == 0U) seed = 1U;

    long fd = -U_EEXIST;
    uint32_t new_id = seed;
    char path[ULEXEC_MAX_PATH];
    for (int tries = 0; tries < 64; tries++) {
        if (new_id == 0U) new_id = 1U;
        if (vm_build_table_path(new_id, path, sizeof(path)) != 0) {
            return;
        }
        fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                         U_O_RDWR | U_O_CREAT | U_O_EXCL | U_O_CLOEXEC, 0600, 0, 0);
        if (fd >= 0) {
            break;
        }
        new_id++;
    }
    if (fd < 0) {
        return;
    }
    if (raw_syscall(U_NR_ftruncate, fd, (long)msz, 0, 0, 0, 0) < 0) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return;
    }
    long map = u_sys_mmap(0, msz, U_PROT_READ | U_PROT_WRITE, U_MAP_SHARED, fd, 0ULL);
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (map < 0 && map > -4096) {
        return;
    }
    vmnt_table_t *ntbl = (vmnt_table_t *)(uintptr_t)map;
    if (g_vmnt_tbl) {
        uint64_t smask = 0ULL;
        u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
        u_memcpy(ntbl, g_vmnt_tbl, sizeof(*ntbl));
        u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
        ntbl->lock = 0ULL;
        raw_syscall(U_NR_munmap, (long)(uintptr_t)g_vmnt_tbl, (long)g_vmnt_msz, 0, 0, 0, 0);
    } else {
        u_memset(ntbl, 0, sizeof(*ntbl));
        ntbl->magic   = VMNT_MAGIC;
        ntbl->next_id = 100U;
    }
    g_vmnt_tbl       = ntbl;
    g_vmnt_msz       = msz;
    g_vmnt_ns_id     = new_id;
    g_vmnt_pivot_gen = u_atomic_load32_acq(&ntbl->pivot_gen);
    vfs_cache_invalidate_paths(1, 1);
}

uint32_t vmnt_get_ns_id(void) {
    return g_vmnt_ns_id;
}

int vmnt_has_mounts(void) {
    return (g_vmnt_tbl != NULL &&
            __atomic_load_n(&g_vmnt_tbl->count, __ATOMIC_ACQUIRE) > 0U) ? 1 : 0;
}

int vmnt_has_overlays(void) {
    return (g_vmnt_tbl != NULL &&
            __atomic_load_n(&g_vmnt_tbl->ovl_count, __ATOMIC_ACQUIRE) > 0U) ? 1 : 0;
}

int vmnt_has_vproc_mounts(void) {
    return (g_vmnt_tbl != NULL &&
            __atomic_load_n(&g_vmnt_tbl->vproc_count, __ATOMIC_ACQUIRE) > 0U) ? 1 : 0;
}

void vmnt_sync_pivot_root(void) {
    if (!g_vmnt_tbl) return;
    uint32_t pgen = u_atomic_load32_acq(&g_vmnt_tbl->pivot_gen);
    if (pgen == g_vmnt_pivot_gen) return;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    pgen = u_atomic_load32_acq(&g_vmnt_tbl->pivot_gen);
    if (g_vmnt_tbl->pivot_active && g_vmnt_tbl->pivot_len > 1U &&
        g_vmnt_tbl->pivot_len < sizeof(g_state.virt_chroot_vpath)) {
        u_memcpy(g_state.virt_chroot_vpath, g_vmnt_tbl->pivot_vpath,
                 (size_t)g_vmnt_tbl->pivot_len + 1U);
        g_state.virt_chroot_len       = (size_t)g_vmnt_tbl->pivot_len;
        g_state.virt_chroot_active    = 1U;
        g_state.virt_chroot_is_fdinfo = g_vmnt_tbl->pivot_is_fdinfo;
    } else if (!g_vmnt_tbl->pivot_active) {
        g_state.virt_chroot_active    = 0U;
        g_state.virt_chroot_is_fdinfo = 0U;
        g_state.virt_chroot_vpath[0]  = '\0';
        g_state.virt_chroot_len       = 0U;
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    g_vmnt_pivot_gen = pgen;
    vfs_cache_invalidate_paths(1, 1);
    vfs_cache_invalidate_cwd();
}

int vmnt_collect_internal_vmas(ulexec_vma_range_t *out, int cap) {
    if (!out || cap <= 0) {
        return 0;
    }
    int n = 0;
    if (g_vmnt_tbl && g_vmnt_msz != 0U) {
        out[n].start = (uintptr_t)g_vmnt_tbl;
        out[n].end   = (uintptr_t)g_vmnt_tbl + g_vmnt_msz;
        n++;
    }
    if (n < cap) {
        n += vproc_collect_internal_vmas(out + n, cap - n);
    }
    return n;
}

/* Exempt ONLY <shm_dir>/vtmpfs (and its children) from internal-runtime block so
 * mounted virtual tmpfs files are writable while .vmnt_*.bin/.vown.bin stay sealed. */
int vmnt_is_tmpfs_host_path(const char *host_path, size_t hlen) {
    if (!host_path || host_path[0] != '/' || g_state.cfg.shm_dir[0] != '/') {
        return 0;
    }
    size_t slen = vm_trim_len(g_state.cfg.shm_dir);
    if (slen <= 1U || hlen < slen + 7U) {
        return 0;
    }
    if (u_memcmp(host_path, g_state.cfg.shm_dir, slen) != 0) {
        return 0;
    }
    if (u_memcmp(host_path + slen, "/vtmpfs", 7U) != 0) {
        return 0;
    }
    return (hlen == slen + 7U || host_path[slen + 7U] == '/') ? 1 : 0;
}

/* =========================================================================
 * Internal lookup & lock helpers
 * ========================================================================= */

static void vm_recount_locked(vmnt_table_t *tbl) {
    uint32_t c = 0U, oc = 0U, vc = 0U;
    for (uint32_t i = 0U; i < VMNT_MAX_ENTRIES; i++) {
        if (!tbl->entries[i].active) continue;
        c++;
        uint8_t t = tbl->entries[i].type;
        if (t == VMNT_TYPE_OVERLAY) oc++;
        if (t == VMNT_TYPE_PROC || t == VMNT_TYPE_SYSFS ||
            t == VMNT_TYPE_DEVPTS || t == VMNT_TYPE_DEVTMPFS) {
            vc++;
        }
    }
    u_atomic_store32_rel(&tbl->ovl_count, oc);
    u_atomic_store32_rel(&tbl->vproc_count, vc);
    u_atomic_store32_rel(&tbl->count, c);
    u_atomic_store32_rel(&tbl->seq, tbl->seq + 1U);
}

/* Find best matching mount for vpath under lock (longest dst wins; on tie, highest index = LIFO). */
static int vm_find_best_locked(const vmnt_table_t *tbl, const char *vpath, size_t vlen,
                               size_t min_dst_len, size_t *out_dlen) {
    int best = -1;
    size_t best_len = 0U;
    for (uint32_t i = 0U; i < VMNT_MAX_ENTRIES; i++) {
        const vmnt_entry_t *e = &tbl->entries[i];
        if (!e->active || e->dst_len == 0U) continue;
        if (e->is_file) {
            if (vlen != (size_t)e->dst_len || u_memcmp(vpath, e->dst, vlen) != 0) {
                continue;
            }
        } else {
            if (!vm_prefix_match(vpath, vlen, e->dst, (size_t)e->dst_len)) {
                continue;
            }
        }
        if ((size_t)e->dst_len < min_dst_len) {
            continue;
        }
        if (best < 0 || (size_t)e->dst_len >= best_len) {
            best = (int)i;
            best_len = (size_t)e->dst_len;
        }
    }
    if (best >= 0 && out_dlen) {
        *out_dlen = best_len;
    }
    return best;
}

static int vm_push_entry_locked(vmnt_table_t *tbl, const vmnt_entry_t *src) {
    /* Compact or find first free slot at the tail so LIFO index order is preserved. */
    int free_idx = -1;
    for (int i = (int)VMNT_MAX_ENTRIES - 1; i >= 0; i--) {
        if (!tbl->entries[i].active) {
            free_idx = i;
        } else {
            break;
        }
    }
    if (free_idx < 0) {
        /* Compact active entries down to 0..k-1 preserving order. */
        uint32_t w = 0U;
        for (uint32_t r = 0U; r < VMNT_MAX_ENTRIES; r++) {
            if (tbl->entries[r].active) {
                if (w != r) {
                    tbl->entries[w] = tbl->entries[r];
                    tbl->entries[r].active = 0U;
                }
                w++;
            }
        }
        if (w >= VMNT_MAX_ENTRIES) {
            return -U_ENOSPC;
        }
        free_idx = (int)w;
    }
    tbl->entries[free_idx] = *src;
    tbl->entries[free_idx].active = 1U;
    tbl->entries[free_idx].mnt_id = ++tbl->next_id;
    vm_recount_locked(tbl);
    return free_idx;
}

/* =========================================================================
 * Dynamic OverlayFS (VMNT_TYPE_OVERLAY) helpers
 * ========================================================================= */

static int vm_stat_lstat(const char *host_path, struct u_stat *st) {
    return (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                        (long)(uintptr_t)st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) ? 1 : 0;
}

static int vm_ovl_check_wh_file(const char *dir_host, const char *comp, size_t comp_len) {
    if (!dir_host || dir_host[0] != '/' || comp_len == 0U || comp_len > 250U) {
        return 0;
    }
    char wh[ULEXEC_MAX_PATH];
    size_t dlen = vm_trim_len(dir_host);
    if (dlen + 5U + comp_len + 1U > sizeof(wh)) return 0;
    size_t pos = 0U;
    vm_buf_append(wh, sizeof(wh) - 1U, &pos, dir_host, dlen);
    if (dlen > 1U) wh[pos++] = '/';
    vm_buf_append(wh, sizeof(wh) - 1U, &pos, ".wh.", 4U);
    vm_buf_append(wh, sizeof(wh) - 1U, &pos, comp, comp_len);
    wh[pos] = '\0';
    struct u_stat st;
    return vm_stat_lstat(wh, &st);
}

static int vm_ovl_check_opq(const char *dir_host) {
    return vm_ovl_check_wh_file(dir_host, ".wh..opq", 8U);
}

/* Resolve rel (relative path inside overlay, "" or "/a/b") across upper + lowers.
 * Returns 1 if found in upper, 2 if found in lower, 0 if not found / whited out.
 * Always writes either the found path or (if not found and upper exists) the upper target path. */
static int vm_ovl_lookup(const vmnt_entry_t *e, const char *rel, size_t rel_len,
                         char *out_host, size_t out_sz, size_t *out_len,
                         uint32_t *out_mode, int *out_lower_idx) {
    if (out_mode) *out_mode = 0U;
    if (out_lower_idx) *out_lower_idx = -1;
    while (rel_len > 0U && rel[0] == '/') {
        rel++;
        rel_len--;
    }
    while (rel_len > 0U && rel[rel_len - 1U] == '/') {
        rel_len--;
    }

    int has_upper = (e->host_src[0] == '/') ? 1 : 0;
    if (rel_len == 0U) {
        const char *root_h = has_upper ? e->host_src : e->ovl_lowers[0];
        size_t rlen = u_strlen(root_h);
        if (rlen + 1U > out_sz) return -U_ENAMETOOLONG;
        u_memcpy(out_host, root_h, rlen + 1U);
        if (out_len) *out_len = rlen;
        if (out_mode) *out_mode = U_S_IFDIR | 0755U;
        return has_upper ? 1 : 2;
    }

    /* Check ancestor/leaf whiteouts & opq in upper, and whether upper has the target. */
    int upper_blocks_lower = 0;
    int upper_whited_out   = 0;
    char tmp[1024];
    char curdir[1024];
    struct u_stat st;

    if (has_upper) {
        if (vm_ovl_check_opq(e->host_src)) {
            upper_blocks_lower = 1;
        }
        size_t cur = 0U;
        u_strcpy_safe(curdir, sizeof(curdir), e->host_src);
        while (cur < rel_len) {
            size_t cs = cur;
            while (cur < rel_len && rel[cur] != '/') cur++;
            size_t clen = cur - cs;
            if (vm_ovl_check_wh_file(curdir, rel + cs, clen)) {
                upper_whited_out = 1;
                upper_blocks_lower = 1;
                break;
            }
            if (vm_join_path(curdir, u_strlen(curdir), rel + cs, clen, tmp, sizeof(tmp), NULL) != 0) {
                break;
            }
            u_strcpy_safe(curdir, sizeof(curdir), tmp);
            if (cur < rel_len) {
                if (vm_ovl_check_opq(curdir)) {
                    upper_blocks_lower = 1;
                }
                while (cur < rel_len && rel[cur] == '/') cur++;
            }
        }
        if (!upper_whited_out &&
            vm_join_path(e->host_src, (size_t)e->host_src_len, rel, rel_len,
                         tmp, sizeof(tmp), NULL) == 0 &&
            vm_stat_lstat(tmp, &st)) {
            size_t tlen = u_strlen(tmp);
            if (tlen + 1U > out_sz) return -U_ENAMETOOLONG;
            u_memcpy(out_host, tmp, tlen + 1U);
            if (out_len) *out_len = tlen;
            if (out_mode) *out_mode = st.st_mode;
            return 1;
        }
    }

    /* Scan lower layers (0 = topmost lower) unless blocked by upper whiteout/opaque dir. */
    if (!upper_blocks_lower) {
        for (uint8_t li = 0U; li < e->n_lowers && li < VMNT_MAX_LOWERS; li++) {
            const char *lbase = e->ovl_lowers[li];
            if (lbase[0] != '/') continue;
            int wh = 0, opq = 0;
            if (vm_ovl_check_opq(lbase)) opq = 1;
            u_strcpy_safe(curdir, sizeof(curdir), lbase);
            size_t cur = 0U;
            while (cur < rel_len) {
                size_t cs = cur;
                while (cur < rel_len && rel[cur] != '/') cur++;
                size_t clen = cur - cs;
                if (vm_ovl_check_wh_file(curdir, rel + cs, clen)) {
                    wh = 1;
                    break;
                }
                if (vm_join_path(curdir, u_strlen(curdir), rel + cs, clen, tmp, sizeof(tmp), NULL) != 0) {
                    break;
                }
                u_strcpy_safe(curdir, sizeof(curdir), tmp);
                if (cur < rel_len) {
                    if (vm_ovl_check_opq(curdir)) opq = 1;
                    while (cur < rel_len && rel[cur] == '/') cur++;
                }
            }
            if (wh) {
                break; /* whiteout in this lower hides deeper lowers */
            }
            if (vm_join_path(lbase, u_strlen(lbase), rel, rel_len, tmp, sizeof(tmp), NULL) == 0 &&
                vm_stat_lstat(tmp, &st)) {
                size_t tlen = u_strlen(tmp);
                if (tlen + 1U > out_sz) return -U_ENAMETOOLONG;
                u_memcpy(out_host, tmp, tlen + 1U);
                if (out_len) *out_len = tlen;
                if (out_mode) *out_mode = st.st_mode;
                if (out_lower_idx) *out_lower_idx = (int)li;
                return 2;
            }
            if (opq) {
                break; /* opaque dir in this lower hides deeper lowers */
            }
        }
    }

    /* Not found (or whited out): map to upper (or lower[0] if RO) so callers get ENOENT or create target. */
    const char *fb_base = has_upper ? e->host_src : e->ovl_lowers[0];
    int jr = vm_join_path(fb_base, u_strlen(fb_base), rel, rel_len, out_host, out_sz, out_len);
    if (jr < 0) return jr;
    return 0;
}

static void vm_mkdir_p_host(const char *host_dir) {
    char buf[ULEXEC_MAX_PATH];
    size_t len = vm_trim_len(host_dir);
    if (len <= 1U || len >= sizeof(buf)) return;
    u_memcpy(buf, host_dir, len + 1U);
    for (size_t i = 1U; i < len; i++) {
        if (buf[i] == '/') {
            buf[i] = '\0';
            raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)buf, 0755, 0, 0, 0);
            buf[i] = '/';
        }
    }
    raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)buf, 0755, 0, 0, 0);
}

static void vm_ovl_remove_wh(const char *upper_path) {
    size_t ulen = vm_trim_len(upper_path);
    size_t slash = ulen;
    while (slash > 0U && upper_path[slash - 1U] != '/') slash--;
    if (slash == 0U || slash >= ulen) return;
    size_t base_len = ulen - slash;
    if (base_len > 250U) return;
    char wh[ULEXEC_MAX_PATH];
    if (slash + 4U + base_len + 1U > sizeof(wh)) return;
    u_memcpy(wh, upper_path, slash);
    u_memcpy(wh + slash, ".wh.", 4U);
    u_memcpy(wh + slash + 4U, upper_path + slash, base_len);
    wh[slash + 4U + base_len] = '\0';
    raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)wh, 0, 0, 0, 0);
}

static int vm_ovl_create_wh(const char *upper_path) {
    size_t ulen = vm_trim_len(upper_path);
    size_t slash = ulen;
    while (slash > 0U && upper_path[slash - 1U] != '/') slash--;
    if (slash == 0U || slash >= ulen) return -U_EINVAL;
    size_t base_len = ulen - slash;
    if (base_len > 250U) return -U_ENAMETOOLONG;
    char parent[ULEXEC_MAX_PATH];
    size_t plen = (slash > 1U) ? (slash - 1U) : 1U;
    if (plen >= sizeof(parent)) return -U_ENAMETOOLONG;
    u_memcpy(parent, upper_path, plen);
    parent[plen] = '\0';
    vm_mkdir_p_host(parent);

    char wh[ULEXEC_MAX_PATH];
    if (slash + 4U + base_len + 1U > sizeof(wh)) return -U_ENAMETOOLONG;
    u_memcpy(wh, upper_path, slash);
    u_memcpy(wh + slash, ".wh.", 4U);
    u_memcpy(wh + slash + 4U, upper_path + slash, base_len);
    wh[slash + 4U + base_len] = '\0';
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)wh,
                          U_O_WRONLY | U_O_CREAT | U_O_TRUNC | U_O_CLOEXEC, 0600, 0, 0);
    if (fd < 0) return (int)fd;
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    return 0;
}

static int vm_ovl_copy_up_file(const char *src_host, const char *dst_host,
                               uint32_t mode, int trunc_only) {
    /* Ensure parent dirs exist. */
    size_t dlen = vm_trim_len(dst_host);
    size_t slash = dlen;
    while (slash > 0U && dst_host[slash - 1U] != '/') slash--;
    if (slash > 1U) {
        char pdir[ULEXEC_MAX_PATH];
        if (slash - 1U < sizeof(pdir)) {
            u_memcpy(pdir, dst_host, slash - 1U);
            pdir[slash - 1U] = '\0';
            vm_mkdir_p_host(pdir);
        }
    }
    vm_ovl_remove_wh(dst_host);

    if ((mode & U_S_IFMT) == U_S_IFDIR) {
        long mr = raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)dst_host,
                              (long)(mode & 0777U), 0, 0, 0);
        return (mr == 0 || mr == -U_EEXIST) ? 0 : (int)mr;
    }
    if ((mode & U_S_IFMT) == U_S_IFLNK) {
        char lbuf[ULEXEC_MAX_PATH];
        long rn = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)src_host,
                              (long)(uintptr_t)lbuf, (long)(sizeof(lbuf) - 1U), 0, 0);
        if (rn < 0) return (int)rn;
        lbuf[rn] = '\0';
        long sr = raw_syscall(U_NR_symlinkat, (long)(uintptr_t)lbuf, U_AT_FDCWD,
                              (long)(uintptr_t)dst_host, 0, 0, 0);
        return (sr == 0 || sr == -U_EEXIST) ? 0 : (int)sr;
    }

    long wfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)dst_host,
                           U_O_WRONLY | U_O_CREAT | U_O_TRUNC | U_O_CLOEXEC,
                           (long)((mode & 0777U) | 0200U), 0, 0);
    if (wfd < 0) return (int)wfd;
    if (!trunc_only) {
        long rfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)src_host,
                               U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
        if (rfd < 0) {
            raw_syscall(U_NR_close, wfd, 0, 0, 0, 0, 0);
            return (int)rfd;
        }
        char cbuf[2048];
        for (;;) {
            long nr = raw_syscall(U_NR_read, rfd, (long)(uintptr_t)cbuf, (long)sizeof(cbuf), 0, 0, 0);
            if (nr == -U_EINTR) continue;
            if (nr <= 0) break;
            long off = 0;
            while (off < nr) {
                long nw = raw_syscall(U_NR_write, wfd, (long)(uintptr_t)(cbuf + off), nr - off, 0, 0, 0);
                if (nw == -U_EINTR) continue;
                if (nw <= 0) break;
                off += nw;
            }
        }
        raw_syscall(U_NR_close, rfd, 0, 0, 0, 0, 0);
    }
    raw_syscall(U_NR_close, wfd, 0, 0, 0, 0, 0);
    if ((mode & 0777U) != ((mode & 0777U) | 0200U)) {
        raw_syscall(U_NR_fchmodat, U_AT_FDCWD, (long)(uintptr_t)dst_host,
                    (long)(mode & 0777U), 0, 0, 0);
    }
    return 0;
}

/* =========================================================================
 * VFS Mapping, Reverse Mapping, RO/NOSUID, vproc Alias, & statfs Patching
 * ========================================================================= */

int vmnt_map_vpath_to_host(
    const char *vpath,
    size_t      vlen,
    size_t      min_dst_len,
    char       *out_host,
    size_t      out_host_sz,
    size_t     *out_host_len,
    int        *out_passthrough,
    uint32_t   *out_mode
) {
    if (!vmnt_has_mounts() || !vpath || vlen == 0U || vpath[0] != '/') {
        return 0;
    }
    vmnt_entry_t snap;
    int found = 0;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    int idx = vm_find_best_locked(g_vmnt_tbl, vpath, vlen, min_dst_len, NULL);
    if (idx >= 0) {
        snap = g_vmnt_tbl->entries[idx];
        found = 1;
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    if (!found) {
        return 0;
    }

    const char *tail = "";
    size_t tail_len = 0U;
    if (snap.dst_len == 1U) {
        tail = (vlen > 1U) ? vpath : "";
        tail_len = (vlen > 1U) ? vlen : 0U;
    } else if (vlen > (size_t)snap.dst_len) {
        tail = vpath + snap.dst_len;
        tail_len = vlen - (size_t)snap.dst_len;
    }

    if (out_passthrough) {
        *out_passthrough = (snap.type == VMNT_TYPE_PROC || snap.type == VMNT_TYPE_SYSFS ||
                            snap.type == VMNT_TYPE_DEVPTS || snap.type == VMNT_TYPE_DEVTMPFS)
                           ? 1 : 0;
    }

    if (snap.type == VMNT_TYPE_OVERLAY) {
        int lr = vm_ovl_lookup(&snap, tail, tail_len, out_host, out_host_sz,
                               out_host_len, out_mode, NULL);
        if (lr < 0) return lr;
        return 1;
    }

    if (snap.type == VMNT_TYPE_PROC && g_state.init_pid > 0 &&
        ((tail_len == 2U && u_memcmp(tail, "/1", 2U) == 0) ||
         (tail_len > 2U && u_memcmp(tail, "/1/", 3U) == 0))) {
        char p1_base[32];
        u_memcpy(p1_base, "/proc/", 6U);
        u_fmt_int((int)g_state.init_pid, p1_base + 6U, sizeof(p1_base) - 6U);
        int jr = vm_join_path(p1_base, u_strlen(p1_base),
                              (tail_len > 2U) ? (tail + 2U) : "",
                              (tail_len > 2U) ? (tail_len - 2U) : 0U,
                              out_host, out_host_sz, out_host_len);
        return (jr < 0) ? jr : 1;
    }

    int jr = vm_join_path(snap.host_src, (size_t)snap.host_src_len,
                          tail, tail_len, out_host, out_host_sz, out_host_len);
    return (jr < 0) ? jr : 1;
}

int vmnt_host_to_virtual(
    const char *host_path,
    size_t      hlen,
    char       *out_vpath,
    size_t      out_vpath_sz,
    size_t     *out_matched_host_len
) {
    if (!vmnt_has_mounts() || !host_path || hlen == 0U || host_path[0] != '/') {
        return 0;
    }
    int found = 0;
    size_t best_slen = 0U;
    char best_dst[VMNT_PATH_MAX];
    size_t best_dlen = 0U;

    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    for (uint32_t i = 0U; i < VMNT_MAX_ENTRIES; i++) {
        const vmnt_entry_t *e = &g_vmnt_tbl->entries[i];
        if (!e->active) continue;
        /* Skip proc/sys/dev host paths so standard /proc /sys /dev mapping stays clean unless
         * inside an active chroot targeting this mount. */
        if ((e->type == VMNT_TYPE_PROC || e->type == VMNT_TYPE_SYSFS ||
             e->type == VMNT_TYPE_DEVPTS || e->type == VMNT_TYPE_DEVTMPFS) &&
            !g_state.virt_chroot_active) {
            continue;
        }
        if (e->host_src_len > 0U &&
            vm_prefix_match(host_path, hlen, e->host_src, (size_t)e->host_src_len)) {
            if (!found || (size_t)e->host_src_len >= best_slen) {
                found = 1;
                best_slen = (size_t)e->host_src_len;
                best_dlen = (size_t)e->dst_len;
                u_memcpy(best_dst, e->dst, best_dlen + 1U);
            }
        }
        if (e->type == VMNT_TYPE_OVERLAY) {
            for (uint8_t li = 0U; li < e->n_lowers && li < VMNT_MAX_LOWERS; li++) {
                size_t ll = u_strlen(e->ovl_lowers[li]);
                if (ll > 0U && vm_prefix_match(host_path, hlen, e->ovl_lowers[li], ll)) {
                    if (!found || ll >= best_slen) {
                        found = 1;
                        best_slen = ll;
                        best_dlen = (size_t)e->dst_len;
                        u_memcpy(best_dst, e->dst, best_dlen + 1U);
                    }
                }
            }
        }
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);

    if (!found) {
        return 0;
    }
    const char *tail = (best_slen == 1U) ? ((hlen > 1U) ? host_path : "") : (host_path + best_slen);
    size_t tail_len  = (best_slen == 1U) ? ((hlen > 1U) ? hlen : 0U)      : (hlen - best_slen);
    int jr = vm_join_path(best_dst, best_dlen, tail, tail_len, out_vpath, out_vpath_sz, NULL);
    if (jr < 0) return jr;
    if (out_matched_host_len) *out_matched_host_len = best_slen;
    return 1;
}

int vmnt_has_ro_mounts(void) {
    if (!vmnt_has_mounts()) {
        return 0;
    }
    int has_ro = 0;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    for (uint32_t i = 0U; i < VMNT_MAX_ENTRIES; i++) {
        const vmnt_entry_t *e = &g_vmnt_tbl->entries[i];
        if (!e->active) {
            continue;
        }
        if ((e->flags & U_MS_RDONLY) != 0U ||
            (e->type == VMNT_TYPE_OVERLAY && e->host_src[0] == '\0')) {
            has_ro = 1;
            break;
        }
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    return has_ro;
}

int vmnt_covers_vpath(const char *vpath, size_t vlen) {
    if (!vmnt_has_mounts() || !vpath || vlen == 0U || vpath[0] != '/') {
        return 0;
    }
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    int idx = vm_find_best_locked(g_vmnt_tbl, vpath, vlen, 0U, NULL);
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    return (idx >= 0) ? 1 : 0;
}

int vmnt_is_ro_vpath(const char *vpath) {
    if (!vmnt_has_mounts() || !vpath || vpath[0] != '/') {
        return 0;
    }
    size_t vlen = vm_trim_len(vpath);
    int ro = 0;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    int idx = vm_find_best_locked(g_vmnt_tbl, vpath, vlen, 0U, NULL);
    if (idx >= 0) {
        const vmnt_entry_t *e = &g_vmnt_tbl->entries[idx];
        if ((e->flags & U_MS_RDONLY) != 0U ||
            (e->type == VMNT_TYPE_OVERLAY && e->host_src[0] == '\0')) {
            ro = 1;
        }
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    return ro;
}

int vmnt_is_nosuid_vpath(const char *vpath) {
    if (!vmnt_has_mounts() || !vpath || vpath[0] != '/') {
        return 0;
    }
    size_t vlen = vm_trim_len(vpath);
    int nosuid = 0;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    int idx = vm_find_best_locked(g_vmnt_tbl, vpath, vlen, 0U, NULL);
    if (idx >= 0 && (g_vmnt_tbl->entries[idx].flags & U_MS_NOSUID) != 0U) {
        nosuid = 1;
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    return nosuid;
}

/* Translate nested chroot /proc, /sys, /dev, /dev/pts virtual mounts to canonical
 * vproc paths so vproc_classify() works seamlessly inside Matryoshka layers! */
const char *vmnt_vproc_alias(const char *vpath, char *buf, size_t cap) {
    if (!vmnt_has_vproc_mounts() || !vpath || vpath[0] != '/' || !buf || cap < 16U) {
        return vpath;
    }
    size_t vlen = vm_trim_len(vpath);
    uint8_t mtype = 0U;
    size_t dlen = 0U;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    int idx = vm_find_best_locked(g_vmnt_tbl, vpath, vlen, 0U, &dlen);
    if (idx >= 0) {
        mtype = g_vmnt_tbl->entries[idx].type;
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);

    const char *canon = NULL;
    size_t clen = 0U;
    if (mtype == VMNT_TYPE_PROC) {
        canon = "/proc"; clen = 5U;
    } else if (mtype == VMNT_TYPE_SYSFS) {
        canon = "/sys"; clen = 4U;
    } else if (mtype == VMNT_TYPE_DEVPTS) {
        canon = "/dev/pts"; clen = 8U;
    } else if (mtype == VMNT_TYPE_DEVTMPFS) {
        canon = "/dev"; clen = 4U;
    } else {
        return vpath;
    }
    const char *tail = (vlen > dlen) ? (vpath + dlen) : "";
    size_t tlen = (vlen > dlen) ? (vlen - dlen) : 0U;
    if (clen + tlen + 1U > cap) {
        return vpath;
    }
    u_memcpy(buf, canon, clen);
    if (tlen > 0U) {
        u_memcpy(buf + clen, tail, tlen);
    }
    buf[clen + tlen] = '\0';
    return buf;
}

int vmnt_patch_statfs(const char *vpath, void *buf, size_t buf_sz, int is_32) {
    if (!vmnt_has_mounts() || !vpath || vpath[0] != '/' || !buf) {
        return 0;
    }
    size_t vlen = vm_trim_len(vpath);
    uint8_t mtype = 0U;
    uint32_t mflags = 0U;
    uint64_t sz_bytes = 0ULL;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    int idx = vm_find_best_locked(g_vmnt_tbl, vpath, vlen, 0U, NULL);
    if (idx >= 0) {
        mtype    = g_vmnt_tbl->entries[idx].type;
        mflags   = g_vmnt_tbl->entries[idx].flags;
        sz_bytes = g_vmnt_tbl->entries[idx].size_bytes;
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    if (mtype == 0U) {
        return 0;
    }

    uint64_t magic = 0ULL;
    if (mtype == VMNT_TYPE_TMPFS)         magic = U_TMPFS_MAGIC;
    else if (mtype == VMNT_TYPE_PROC)     magic = U_PROC_MAGIC;
    else if (mtype == VMNT_TYPE_SYSFS)    magic = U_SYSFS_MAGIC;
    else if (mtype == VMNT_TYPE_DEVPTS)   magic = U_DEVPTS_MAGIC;
    else if (mtype == VMNT_TYPE_DEVTMPFS) magic = U_TMPFS_MAGIC;
    else if (mtype == VMNT_TYPE_OVERLAY)  magic = U_OVERLAYFS_MAGIC;

    uint64_t fflags = 0ULL;
    if (mflags & U_MS_RDONLY) fflags |= U_ST_RDONLY;
    if (mflags & U_MS_NOSUID) fflags |= U_ST_NOSUID;
    if (mflags & U_MS_NODEV)  fflags |= U_ST_NODEV;
    if (mflags & U_MS_NOEXEC) fflags |= U_ST_NOEXEC;

#if defined(__arm__)
    if (is_32) {
        if (buf_sz < sizeof(u_statfs32_t)) return 0;
        u_statfs32_t *s32 = (u_statfs32_t *)buf;
        if (magic != 0ULL) s32->f_type = (uint32_t)magic;
        s32->f_flags |= (uint32_t)fflags;
        if (mtype == VMNT_TYPE_TMPFS && sz_bytes >= 4096ULL) {
            uint32_t blks = (uint32_t)(sz_bytes / 4096ULL);
            s32->f_bsize = 4096U;
            s32->f_blocks = blks;
            if (s32->f_bfree > blks) s32->f_bfree = blks;
            if (s32->f_bavail > blks) s32->f_bavail = blks;
        }
        return 1;
    }
#else
    (void)is_32;
#endif
    if (buf_sz < sizeof(u_statfs_t)) return 0;
    u_statfs_t *sf = (u_statfs_t *)buf;
    if (magic != 0ULL) sf->f_type = magic;
    sf->f_flags |= fflags;
    if (mtype == VMNT_TYPE_TMPFS && sz_bytes >= 4096ULL) {
        uint64_t blks = sz_bytes / 4096ULL;
        sf->f_bsize = 4096;
        sf->f_blocks = blks;
        if (sf->f_bfree > blks) sf->f_bfree = blks;
        if (sf->f_bavail > blks) sf->f_bavail = blks;
    }
    return 1;
}

/* =========================================================================
 * Dynamic OverlayFS Mutators & Merged Directory Listing
 * ========================================================================= */

int vmnt_ovl_prepare_write(const char *vpath, int is_trunc, char *out_host, size_t out_host_sz) {
    if (!vmnt_has_overlays() || !vpath || vpath[0] != '/') {
        return 0;
    }
    size_t vlen = vm_trim_len(vpath);
    vmnt_entry_t snap;
    int is_ovl = 0;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    int idx = vm_find_best_locked(g_vmnt_tbl, vpath, vlen, 0U, NULL);
    if (idx >= 0 && g_vmnt_tbl->entries[idx].type == VMNT_TYPE_OVERLAY) {
        snap = g_vmnt_tbl->entries[idx];
        is_ovl = 1;
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    if (!is_ovl) {
        return 0;
    }
    if ((snap.flags & U_MS_RDONLY) != 0U || snap.host_src[0] != '/') {
        return -U_EROFS;
    }

    const char *rel = (vlen > (size_t)snap.dst_len) ? (vpath + snap.dst_len) : "";
    size_t rel_len  = (vlen > (size_t)snap.dst_len) ? (vlen - (size_t)snap.dst_len) : 0U;

    char found_host[ULEXEC_MAX_PATH];
    uint32_t fmode = 0U;
    int lres = vm_ovl_lookup(&snap, rel, rel_len, found_host, sizeof(found_host),
                             NULL, &fmode, NULL);
    if (lres < 0) return lres;

    char upper_host[ULEXEC_MAX_PATH];
    int jr = vm_join_path(snap.host_src, (size_t)snap.host_src_len, rel, rel_len,
                          upper_host, sizeof(upper_host), NULL);
    if (jr < 0) return jr;

    if (lres == 2) {
        int cr = vm_ovl_copy_up_file(found_host, upper_host, fmode, is_trunc);
        if (cr < 0) return cr;
    } else if (lres == 0) {
        /* Ensure parent dirs in upper & clear any stale whiteout on creation. */
        size_t ulen = vm_trim_len(upper_host);
        size_t slash = ulen;
        while (slash > 0U && upper_host[slash - 1U] != '/') slash--;
        if (slash > 1U) {
            char pdir[ULEXEC_MAX_PATH];
            if (slash - 1U < sizeof(pdir)) {
                u_memcpy(pdir, upper_host, slash - 1U);
                pdir[slash - 1U] = '\0';
                vm_mkdir_p_host(pdir);
            }
        }
        vm_ovl_remove_wh(upper_host);
    }

    size_t ulen = u_strlen(upper_host);
    if (ulen + 1U > out_host_sz) return -U_ENAMETOOLONG;
    u_memcpy(out_host, upper_host, ulen + 1U);
    return 1;
}

int vmnt_ovl_mkdir(const char *vpath, uint32_t mode, long *out_ret) {
    if (!vmnt_has_overlays() || !vpath || vpath[0] != '/') {
        return 0;
    }
    size_t vlen = vm_trim_len(vpath);
    vmnt_entry_t snap;
    int is_ovl = 0;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    int idx = vm_find_best_locked(g_vmnt_tbl, vpath, vlen, 0U, NULL);
    if (idx >= 0 && g_vmnt_tbl->entries[idx].type == VMNT_TYPE_OVERLAY) {
        snap = g_vmnt_tbl->entries[idx];
        is_ovl = 1;
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    if (!is_ovl) return 0;

    if ((snap.flags & U_MS_RDONLY) != 0U || snap.host_src[0] != '/') {
        *out_ret = -U_EROFS;
        return 1;
    }
    const char *rel = (vlen > (size_t)snap.dst_len) ? (vpath + snap.dst_len) : "";
    size_t rel_len  = (vlen > (size_t)snap.dst_len) ? (vlen - (size_t)snap.dst_len) : 0U;

    char cur_h[ULEXEC_MAX_PATH];
    int lres = vm_ovl_lookup(&snap, rel, rel_len, cur_h, sizeof(cur_h), NULL, NULL, NULL);
    if (lres == 1 || lres == 2) {
        *out_ret = -U_EEXIST;
        return 1;
    }

    char upper_host[ULEXEC_MAX_PATH];
    if (vm_join_path(snap.host_src, (size_t)snap.host_src_len, rel, rel_len,
                     upper_host, sizeof(upper_host), NULL) != 0) {
        *out_ret = -U_ENAMETOOLONG;
        return 1;
    }
    size_t ulen = vm_trim_len(upper_host);
    size_t slash = ulen;
    while (slash > 0U && upper_host[slash - 1U] != '/') slash--;
    int had_wh = 0;
    if (slash > 1U) {
        char pdir[ULEXEC_MAX_PATH];
        if (slash - 1U < sizeof(pdir)) {
            u_memcpy(pdir, upper_host, slash - 1U);
            pdir[slash - 1U] = '\0';
            vm_mkdir_p_host(pdir);
            had_wh = vm_ovl_check_wh_file(pdir, upper_host + slash, ulen - slash);
        }
    }
    vm_ovl_remove_wh(upper_host);
    long mr = raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)upper_host,
                          (long)(mode & 07777U), 0, 0, 0);
    if (mr == 0 && had_wh) {
        /* Directory recreated over a whiteout must be opaque to lower layers! */
        char opq[ULEXEC_MAX_PATH];
        if (vm_join_path(upper_host, ulen, ".wh..wh..opq", 12U, opq, sizeof(opq), NULL) == 0) {
            long ofd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)opq,
                                   U_O_WRONLY | U_O_CREAT | U_O_TRUNC | U_O_CLOEXEC, 0600, 0, 0);
            if (ofd >= 0) raw_syscall(U_NR_close, ofd, 0, 0, 0, 0, 0);
        }
    }
    *out_ret = mr;
    return 1;
}

int vmnt_ovl_unlink(const char *vpath, int is_rmdir, long *out_ret) {
    if (!vmnt_has_overlays() || !vpath || vpath[0] != '/') {
        return 0;
    }
    size_t vlen = vm_trim_len(vpath);
    vmnt_entry_t snap;
    int is_ovl = 0;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    int idx = vm_find_best_locked(g_vmnt_tbl, vpath, vlen, 0U, NULL);
    if (idx >= 0 && g_vmnt_tbl->entries[idx].type == VMNT_TYPE_OVERLAY) {
        snap = g_vmnt_tbl->entries[idx];
        is_ovl = 1;
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    if (!is_ovl) return 0;

    if ((snap.flags & U_MS_RDONLY) != 0U || snap.host_src[0] != '/') {
        *out_ret = -U_EROFS;
        return 1;
    }
    const char *rel = (vlen > (size_t)snap.dst_len) ? (vpath + snap.dst_len) : "";
    size_t rel_len  = (vlen > (size_t)snap.dst_len) ? (vlen - (size_t)snap.dst_len) : 0U;
    if (rel_len == 0U) {
        *out_ret = -U_EBUSY;
        return 1;
    }

    char found_h[ULEXEC_MAX_PATH];
    uint32_t fmode = 0U;
    int lres = vm_ovl_lookup(&snap, rel, rel_len, found_h, sizeof(found_h), NULL, &fmode, NULL);
    if (lres <= 0) {
        *out_ret = (lres < 0) ? lres : -U_ENOENT;
        return 1;
    }
    int is_dir = ((fmode & U_S_IFMT) == U_S_IFDIR) ? 1 : 0;
    if (is_rmdir && !is_dir) { *out_ret = -U_ENOTDIR; return 1; }
    if (!is_rmdir && is_dir) { *out_ret = -U_EISDIR; return 1; }

    char upper_host[ULEXEC_MAX_PATH];
    if (vm_join_path(snap.host_src, (size_t)snap.host_src_len, rel, rel_len,
                     upper_host, sizeof(upper_host), NULL) != 0) {
        *out_ret = -U_ENAMETOOLONG;
        return 1;
    }
    /* Remove from upper if present. */
    struct u_stat ust;
    if (vm_stat_lstat(upper_host, &ust)) {
        long ur = raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)upper_host,
                              is_rmdir ? (long)U_AT_REMOVEDIR : 0L, 0, 0, 0);
        if (ur < 0) {
            *out_ret = ur;
            return 1;
        }
    }
    /* Check if target exists in any lower layer; if so, plant whiteout in upper! */
    int in_lower = 0;
    for (uint8_t li = 0U; li < snap.n_lowers && li < VMNT_MAX_LOWERS; li++) {
        char lh[ULEXEC_MAX_PATH];
        if (vm_join_path(snap.ovl_lowers[li], u_strlen(snap.ovl_lowers[li]),
                         rel, rel_len, lh, sizeof(lh), NULL) == 0 &&
            vm_stat_lstat(lh, &ust)) {
            in_lower = 1;
            break;
        }
    }
    if (in_lower) {
        int wr = vm_ovl_create_wh(upper_host);
        if (wr < 0) {
            *out_ret = wr;
            return 1;
        }
    }
    *out_ret = 0;
    return 1;
}

int vmnt_ovl_rename(const char *old_vpath, const char *new_vpath,
                    unsigned int flags, long *out_ret) {
    if (!vmnt_has_overlays() || !old_vpath || !new_vpath) {
        return 0;
    }
    size_t olen = vm_trim_len(old_vpath);
    size_t nlen = vm_trim_len(new_vpath);
    vmnt_entry_t snap;
    int old_idx = -1, new_idx = -1;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    old_idx = vm_find_best_locked(g_vmnt_tbl, old_vpath, olen, 0U, NULL);
    new_idx = vm_find_best_locked(g_vmnt_tbl, new_vpath, nlen, 0U, NULL);
    int old_ovl = (old_idx >= 0 && g_vmnt_tbl->entries[old_idx].type == VMNT_TYPE_OVERLAY);
    int new_ovl = (new_idx >= 0 && g_vmnt_tbl->entries[new_idx].type == VMNT_TYPE_OVERLAY);
    if (old_ovl) snap = g_vmnt_tbl->entries[old_idx];
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    if (!old_ovl && !new_ovl) return 0;
    if (old_idx != new_idx) {
        *out_ret = -U_EXDEV;
        return 1;
    }
    if ((snap.flags & U_MS_RDONLY) != 0U || snap.host_src[0] != '/') {
        *out_ret = -U_EROFS;
        return 1;
    }
    char old_u[ULEXEC_MAX_PATH], new_u[ULEXEC_MAX_PATH];
    int pr = vmnt_ovl_prepare_write(old_vpath, 0, old_u, sizeof(old_u));
    if (pr < 0) { *out_ret = pr; return 1; }
    const char *nrel = (nlen > (size_t)snap.dst_len) ? (new_vpath + snap.dst_len) : "";
    size_t nrel_len  = (nlen > (size_t)snap.dst_len) ? (nlen - (size_t)snap.dst_len) : 0U;
    if (vm_join_path(snap.host_src, (size_t)snap.host_src_len, nrel, nrel_len,
                     new_u, sizeof(new_u), NULL) != 0) {
        *out_ret = -U_ENAMETOOLONG;
        return 1;
    }
    size_t slash = u_strlen(new_u);
    while (slash > 0U && new_u[slash - 1U] != '/') slash--;
    if (slash > 1U) {
        char pdir[ULEXEC_MAX_PATH];
        if (slash - 1U < sizeof(pdir)) {
            u_memcpy(pdir, new_u, slash - 1U);
            pdir[slash - 1U] = '\0';
            vm_mkdir_p_host(pdir);
        }
    }
    vm_ovl_remove_wh(new_u);
    long rr = raw_syscall(U_NR_renameat2, U_AT_FDCWD, (long)(uintptr_t)old_u,
                          U_AT_FDCWD, (long)(uintptr_t)new_u, (long)flags, 0);
    if (rr == -U_ENOSYS && flags == 0U) {
        rr = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)old_u,
                         U_AT_FDCWD, (long)(uintptr_t)new_u, 0, 0);
    }
    if (rr == 0) {
        /* If old path existed in any lower layer, plant whiteout at old_u. */
        const char *orel = (olen > (size_t)snap.dst_len) ? (old_vpath + snap.dst_len) : "";
        size_t orel_len  = (olen > (size_t)snap.dst_len) ? (olen - (size_t)snap.dst_len) : 0U;
        struct u_stat ust;
        for (uint8_t li = 0U; li < snap.n_lowers && li < VMNT_MAX_LOWERS; li++) {
            char lh[ULEXEC_MAX_PATH];
            if (vm_join_path(snap.ovl_lowers[li], u_strlen(snap.ovl_lowers[li]),
                             orel, orel_len, lh, sizeof(lh), NULL) == 0 &&
                vm_stat_lstat(lh, &ust)) {
                vm_ovl_create_wh(old_u);
                break;
            }
        }
    }
    *out_ret = rr;
    return 1;
}

typedef struct {
    uint64_t d_ino;
    int64_t  d_off;
    uint16_t d_reclen;
    uint8_t  d_type;
    char     d_name[];
} vm_dirent64_t;

static long vm_create_memfd(const char *name, int cloexec) {
    unsigned int mflags = cloexec ? 1U : 0U;
    long fd = raw_syscall(U_NR_memfd_create, (long)(uintptr_t)name, (long)mflags, 0, 0, 0, 0);
    if (fd >= 0) return fd;
    /* Fallback for ancient kernels without memfd_create: unlinked temp file in shm_dir. */
    if (g_state.cfg.shm_dir[0] != '/') return fd;
    char p[ULEXEC_MAX_PATH];
    size_t pos = 0U;
    vm_buf_str(p, sizeof(p) - 1U, &pos, g_state.cfg.shm_dir);
    vm_buf_str(p, sizeof(p) - 1U, &pos, "/.vmnt_dir_");
    vm_buf_u64(p, sizeof(p) - 1U, &pos, (uint64_t)u_host_pid());
    p[pos] = '\0';
    fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)p,
                     U_O_RDWR | U_O_CREAT | U_O_TRUNC | (cloexec ? U_O_CLOEXEC : 0), 0600, 0, 0);
    if (fd >= 0) {
        raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)p, 0, 0, 0, 0);
    }
    return fd;
}

/* Simple linear-probe seen-name set for merged overlay dir listing (max 512 entries). */
static int vm_name_seen(char *pool, size_t *pool_used, size_t pool_cap,
                        uint32_t *offs, uint32_t *lens, uint32_t *cnt,
                        const char *name, size_t nlen) {
    for (uint32_t i = 0U; i < *cnt; i++) {
        if (lens[i] == (uint32_t)nlen && u_memcmp(pool + offs[i], name, nlen) == 0) {
            return 1;
        }
    }
    if (*cnt >= 512U || *pool_used + nlen > pool_cap) {
        return 0;
    }
    offs[*cnt] = (uint32_t)*pool_used;
    lens[*cnt] = (uint32_t)nlen;
    u_memcpy(pool + *pool_used, name, nlen);
    *pool_used += nlen;
    (*cnt)++;
    return 0;
}

int vmnt_ovl_open_dir(const char *vpath, int oflags, long *out_fd) {
    if (!vmnt_has_overlays() || !vpath || vpath[0] != '/' || (oflags & U_O_PATH)) {
        return 0;
    }
    size_t vlen = vm_trim_len(vpath);
    vmnt_entry_t snap;
    int is_ovl = 0;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    int idx = vm_find_best_locked(g_vmnt_tbl, vpath, vlen, 0U, NULL);
    if (idx >= 0 && g_vmnt_tbl->entries[idx].type == VMNT_TYPE_OVERLAY) {
        snap = g_vmnt_tbl->entries[idx];
        is_ovl = 1;
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    if (!is_ovl) return 0;

    const char *rel = (vlen > (size_t)snap.dst_len) ? (vpath + snap.dst_len) : "";
    size_t rel_len  = (vlen > (size_t)snap.dst_len) ? (vlen - (size_t)snap.dst_len) : 0U;

    char found_h[ULEXEC_MAX_PATH];
    uint32_t fmode = 0U;
    int lres = vm_ovl_lookup(&snap, rel, rel_len, found_h, sizeof(found_h), NULL, &fmode, NULL);
    if (lres <= 0 || (fmode & U_S_IFMT) != U_S_IFDIR) {
        return 0;
    }

    long mfd = vm_create_memfd("vmnt_ovl_dir", (oflags & U_O_CLOEXEC) ? 1 : 0);
    if (mfd < 0) return 0;

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
        return 0;
    }

    /* Use sc->path_a as name pool (4096 B), sc->path_b as getdents64 raw buf (4096 B),
     * sc->path_c as offs[512] + lens[512] (4096 B). */
    char     *name_pool = sc->path_a;
    size_t    pool_used = 0U;
    uint32_t *seen_offs = (uint32_t *)(void *)sc->path_c;
    uint32_t *seen_lens = seen_offs + 512U;
    uint32_t  seen_cnt  = 0U;

    /* Collect layer directory paths in priority order (upper, then lower[0..n-1]). */
    const char *layers[1 + VMNT_MAX_LOWERS];
    uint32_t nlayers = 0U;
    if (snap.host_src[0] == '/') layers[nlayers++] = snap.host_src;
    for (uint8_t li = 0U; li < snap.n_lowers && li < VMNT_MAX_LOWERS; li++) {
        if (snap.ovl_lowers[li][0] == '/') layers[nlayers++] = snap.ovl_lowers[li];
    }

    uint32_t total_out = 0U;
    for (uint32_t li = 0U; li < nlayers; li++) {
        char dpath[ULEXEC_MAX_PATH];
        if (vm_join_path(layers[li], u_strlen(layers[li]), rel, rel_len,
                         dpath, sizeof(dpath), NULL) != 0) {
            continue;
        }
        long dfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)dpath,
                               U_O_RDONLY | U_O_DIRECTORY | U_O_CLOEXEC, 0, 0, 0);
        if (dfd < 0) continue;

        int is_opq = 0;
        for (;;) {
            long n = raw_syscall(U_NR_getdents64, dfd, (long)(uintptr_t)sc->path_b,
                                 (long)sizeof(sc->path_b), 0, 0, 0);
            if (n <= 0) break;
            long pos = 0;
            while (pos < n) {
                vm_dirent64_t *de = (vm_dirent64_t *)(void *)(sc->path_b + pos);
                if (de->d_reclen == 0U) break;
                pos += (long)de->d_reclen;
                size_t nlen = u_strlen(de->d_name);
                if (nlen == 12U && u_memcmp(de->d_name, ".wh..wh..opq", 12U) == 0) {
                    is_opq = 1;
                    continue;
                }
                if (nlen > 4U && u_memcmp(de->d_name, ".wh.", 4U) == 0) {
                    /* Record whited-out name as seen so lower layers skip it! */
                    (void)vm_name_seen(name_pool, &pool_used, sizeof(sc->path_a),
                                       seen_offs, seen_lens, &seen_cnt,
                                       de->d_name + 4U, nlen - 4U);
                    continue;
                }
                if (vm_name_seen(name_pool, &pool_used, sizeof(sc->path_a),
                                 seen_offs, seen_lens, &seen_cnt, de->d_name, nlen)) {
                    continue;
                }
                /* Emit clean dirent64 record into mfd. */
                size_t rlen = (19U + nlen + 1U + 7U) & ~7U;
                uint8_t rec[304];
                if (rlen > sizeof(rec)) continue;
                u_memset(rec, 0, rlen);
                vm_dirent64_t *oe = (vm_dirent64_t *)(void *)rec;
                oe->d_ino    = de->d_ino;
                oe->d_off    = (int64_t)(total_out + rlen);
                oe->d_reclen = (uint16_t)rlen;
                oe->d_type   = de->d_type;
                u_memcpy(oe->d_name, de->d_name, nlen + 1U);
                raw_syscall(U_NR_write, mfd, (long)(uintptr_t)rec, (long)rlen, 0, 0, 0);
                total_out += (uint32_t)rlen;
            }
        }
        raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
        if (is_opq) break;
    }

    ulexec_release_scratch(sc);
    raw_syscall(U_NR_lseek, mfd, 0, U_SEEK_SET, 0, 0, 0);

    /* Relocate into the trapped CG FD band so lseek()/rewinddir() & close() are
     * intercepted automatically with 0 extra BPF instructions. */
    int cloexec = (oflags & U_O_CLOEXEC) ? 1 : 0;
    long reloc = raw_syscall(U_NR_fcntl, mfd, cloexec ? 1030L /* F_DUPFD_CLOEXEC */ : 0L /* F_DUPFD */,
                             (long)ULEXEC_CG_FD_BASE, 0, 0, 0);
    if (reloc >= (long)ULEXEC_CG_FD_BASE && reloc <= (long)ULEXEC_CG_FD_END) {
        raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
        mfd = reloc;
    } else if (reloc >= 0) {
        raw_syscall(U_NR_close, reloc, 0, 0, 0, 0, 0);
    }

    uint64_t dmask = 0ULL;
    u_pid_spin_lock_sig(&g_vmnt_dir_lock, &dmask);
    int slot = -1;
    for (int i = 0; i < VMNT_DIR_SLOTS; i++) {
        if (!g_vmnt_dirs[i].in_use) {
            slot = i;
            break;
        }
    }
    if (slot >= 0) {
        g_vmnt_dirs[slot].in_use = 1U;
        g_vmnt_dirs[slot].fd     = (int)mfd;
        g_vmnt_dirs[slot].size   = total_out;
        g_vmnt_dirs[slot].off    = 0U;
        u_atomic_store32_rel(&g_vmnt_dir_active, 1U);
    }
    u_pid_spin_unlock_sig(&g_vmnt_dir_lock, dmask);
    if (slot < 0) {
        raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
        return 0;
    }
    *out_fd = mfd;
    return 1;
}

int vmnt_is_tracked_dir_fd(int fd) {
    if (u_atomic_load32_acq(&g_vmnt_dir_active) == 0U || fd < 0) return 0;
    int hit = 0;
    uint64_t dmask = 0ULL;
    u_pid_spin_lock_sig(&g_vmnt_dir_lock, &dmask);
    for (int i = 0; i < VMNT_DIR_SLOTS; i++) {
        if (g_vmnt_dirs[i].in_use && g_vmnt_dirs[i].fd == fd) { hit = 1; break; }
    }
    u_pid_spin_unlock_sig(&g_vmnt_dir_lock, dmask);
    return hit;
}

void vmnt_patch_fstat(int fd, void *statbuf) {
    if (!statbuf || !vmnt_is_tracked_dir_fd(fd)) return;
    struct u_stat *st = (struct u_stat *)statbuf;
    st->st_mode = U_S_IFDIR | 0755U;
}

void vmnt_patch_fstatx(int fd, void *statxbuf) {
    if (!statxbuf || !vmnt_is_tracked_dir_fd(fd)) return;
    u_statx_t *sx = (u_statx_t *)statxbuf;
    sx->stx_mode = (uint16_t)(U_S_IFDIR | 0755U);
}

void vmnt_on_close(int fd) {
    if (u_atomic_load32_acq(&g_vmnt_dir_active) == 0U || fd < 0) return;
    uint64_t dmask = 0ULL;
    u_pid_spin_lock_sig(&g_vmnt_dir_lock, &dmask);
    uint32_t left = 0U;
    for (int i = 0; i < VMNT_DIR_SLOTS; i++) {
        if (g_vmnt_dirs[i].in_use && g_vmnt_dirs[i].fd == fd) {
            g_vmnt_dirs[i].in_use = 0U;
        } else if (g_vmnt_dirs[i].in_use) {
            left++;
        }
    }
    if (left == 0U) u_atomic_store32_rel(&g_vmnt_dir_active, 0U);
    u_pid_spin_unlock_sig(&g_vmnt_dir_lock, dmask);
}

int vmnt_try_lseek(int fd, int64_t off, int whence, long *out_ret) {
    if (u_atomic_load32_acq(&g_vmnt_dir_active) == 0U || fd < 0) return 0;
    int found = 0;
    long res = -U_EINVAL;
    uint64_t dmask = 0ULL;
    u_pid_spin_lock_sig(&g_vmnt_dir_lock, &dmask);
    for (int i = 0; i < VMNT_DIR_SLOTS; i++) {
        if (g_vmnt_dirs[i].in_use && g_vmnt_dirs[i].fd == fd) {
            found = 1;
            int64_t target = 0;
            if (whence == U_SEEK_SET) target = off;
            else if (whence == U_SEEK_CUR) target = (int64_t)g_vmnt_dirs[i].off + off;
            else if (whence == U_SEEK_END) target = (int64_t)g_vmnt_dirs[i].size + off;
            else { res = -U_EINVAL; break; }
            if (target < 0) { res = -U_EINVAL; break; }
            if ((uint64_t)target > (uint64_t)g_vmnt_dirs[i].size) target = (int64_t)g_vmnt_dirs[i].size;
            g_vmnt_dirs[i].off = (uint32_t)target;
            res = (long)target;
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_vmnt_dir_lock, dmask);
    if (!found) return 0;
    *out_ret = res;
    return 1;
}

int vmnt_try_getdents64(int fd, long dirp, long count, long *out_ret) {
    if (u_atomic_load32_acq(&g_vmnt_dir_active) == 0U || fd < 0) return 0;
    uint32_t cur_off = 0U, total_sz = 0U;
    int slot = -1;
    uint64_t dmask = 0ULL;
    u_pid_spin_lock_sig(&g_vmnt_dir_lock, &dmask);
    for (int i = 0; i < VMNT_DIR_SLOTS; i++) {
        if (g_vmnt_dirs[i].in_use && g_vmnt_dirs[i].fd == fd) {
            slot = i;
            cur_off  = g_vmnt_dirs[i].off;
            total_sz = g_vmnt_dirs[i].size;
            break;
        }
    }
    u_pid_spin_unlock_sig(&g_vmnt_dir_lock, dmask);
    if (slot < 0) return 0;
    if (count < 24L) { *out_ret = -U_EINVAL; return 1; }
    if (dirp == 0L)  { *out_ret = -U_EFAULT; return 1; }
    if (cur_off >= total_sz) { *out_ret = 0L; return 1; }

    size_t cap = (size_t)count;
    size_t filled = 0U;
    uint8_t *dst = (uint8_t *)(uintptr_t)dirp;
    while (cur_off < total_sz) {
        uint8_t hdr[24];
        long r = u_sys_pread64(fd, hdr, 20U, (uint64_t)cur_off);
        if (r < 20L) break;
        vm_dirent64_t *de = (vm_dirent64_t *)(void *)hdr;
        uint16_t rl = de->d_reclen;
        if (rl < 20U || cur_off + rl > total_sz) break;
        if (filled + rl > cap) {
            if (filled == 0U) { *out_ret = -U_EINVAL; return 1; }
            break;
        }
        long r2 = u_sys_pread64(fd, dst + filled, rl, (uint64_t)cur_off);
        if (r2 != (long)rl) break;
        filled += rl;
        cur_off += rl;
    }
    u_pid_spin_lock_sig(&g_vmnt_dir_lock, &dmask);
    if (g_vmnt_dirs[slot].in_use && g_vmnt_dirs[slot].fd == fd) {
        g_vmnt_dirs[slot].off = cur_off;
    }
    u_pid_spin_unlock_sig(&g_vmnt_dir_lock, dmask);
    *out_ret = (long)filled;
    return 1;
}

int vmnt_try_getdents(int fd, long dirp, long count, long *out_ret) {
    /* Legacy getdents (x86_64/arm) fallback: serve dirent64 if needed (or 0 on non-tracked). */
    return vmnt_try_getdents64(fd, dirp, count, out_ret);
}

/* =========================================================================
 * Option parsers & mount / umount2 / pivot_root handlers
 * ========================================================================= */

static uint64_t vm_parse_size_opt(const char *s, size_t len) {
    uint64_t v = 0ULL;
    size_t i = 0U;
    while (i < len && s[i] >= '0' && s[i] <= '9') {
        v = v * 10ULL + (uint64_t)(s[i] - '0');
        i++;
    }
    if (i < len) {
        char c = s[i];
        if (c == 'k' || c == 'K') v <<= 10;
        else if (c == 'm' || c == 'M') v <<= 20;
        else if (c == 'g' || c == 'G') v <<= 30;
    }
    return v;
}

static uint32_t vm_parse_octal_opt(const char *s, size_t len) {
    uint32_t v = 0U;
    for (size_t i = 0U; i < len && s[i] >= '0' && s[i] <= '7'; i++) {
        v = (v << 3) | (uint32_t)(s[i] - '0');
    }
    return v;
}

static int vm_parse_overlay_opts(const char *data, vmnt_entry_t *e, ulexec_scratch_t *sc) {
    if (!data || data[0] == '\0') {
        return -U_EINVAL;
    }
    const char *p = data;
    char lower_spec[1024];
    char upper_vpath[VMNT_PATH_MAX];
    lower_spec[0] = '\0';
    upper_vpath[0] = '\0';

    while (*p != '\0') {
        const char *start = p;
        while (*p != '\0' && *p != ',') p++;
        size_t len = (size_t)(p - start);
        if (len > 9U && u_memcmp(start, "lowerdir=", 9U) == 0) {
            size_t cp = len - 9U;
            if (cp >= sizeof(lower_spec)) cp = sizeof(lower_spec) - 1U;
            u_memcpy(lower_spec, start + 9U, cp);
            lower_spec[cp] = '\0';
        } else if (len > 9U && u_memcmp(start, "upperdir=", 9U) == 0) {
            size_t cp = len - 9U;
            if (cp >= sizeof(upper_vpath)) cp = sizeof(upper_vpath) - 1U;
            u_memcpy(upper_vpath, start + 9U, cp);
            upper_vpath[cp] = '\0';
        }
        if (*p == ',') p++;
    }

    if (lower_spec[0] == '\0') {
        return -U_EINVAL;
    }

    /* Resolve upperdir if provided (optional for read-only overlay). */
    e->host_src[0] = '\0';
    e->host_src_len = 0U;
    if (upper_vpath[0] != '\0') {
        long rr = vfs_resolve_at(U_AT_FDCWD, upper_vpath, VFS_FOLLOW_FINAL,
                                 sc->path_c, sizeof(sc->path_c), NULL, 0);
        if (rr < 0) return (int)rr;
        struct u_stat st;
        if (!vm_stat_lstat(sc->path_c, &st)) return -U_ENOENT;
        if ((st.st_mode & U_S_IFMT) != U_S_IFDIR) return -U_ENOTDIR;
        size_t ulen = vm_trim_len(sc->path_c);
        if (ulen >= VMNT_PATH_MAX) return -U_ENAMETOOLONG;
        u_memcpy(e->host_src, sc->path_c, ulen);
        e->host_src[ulen] = '\0';
        e->host_src_len = (uint16_t)ulen;
    }

    /* Resolve colon-separated lowerdir list. */
    e->n_lowers = 0U;
    const char *lp = lower_spec;
    while (*lp != '\0' && e->n_lowers < VMNT_MAX_LOWERS) {
        const char *ls = lp;
        while (*lp != '\0' && *lp != ':') lp++;
        size_t llen = (size_t)(lp - ls);
        if (llen > 0U && llen < sizeof(sc->misc)) {
            u_memcpy(sc->misc, ls, llen);
            sc->misc[llen] = '\0';
            long rr = vfs_resolve_at(U_AT_FDCWD, sc->misc, VFS_FOLLOW_FINAL,
                                     sc->path_c, sizeof(sc->path_c), NULL, 0);
            if (rr < 0) return (int)rr;
            struct u_stat st;
            if (!vm_stat_lstat(sc->path_c, &st)) return -U_ENOENT;
            if ((st.st_mode & U_S_IFMT) != U_S_IFDIR) return -U_ENOTDIR;
            size_t hlen = vm_trim_len(sc->path_c);
            if (hlen >= VMNT_PATH_MAX) return -U_ENAMETOOLONG;
            u_memcpy(e->ovl_lowers[e->n_lowers], sc->path_c, hlen);
            e->ovl_lowers[e->n_lowers][hlen] = '\0';
            e->n_lowers++;
        }
        if (*lp == ':') lp++;
    }
    if (e->n_lowers == 0U) {
        return -U_EINVAL;
    }
    return 0;
}

long __attribute__((noinline)) vmnt_handle_mount(
    const char    *source,
    const char    *target,
    const char    *fstype,
    unsigned long  flags,
    const void    *data,
    int            has_cap_sys_admin
) {
    if (!has_cap_sys_admin) {
        return -U_EPERM;
    }
    if (!target) {
        return -U_EFAULT;
    }
    if (!g_vmnt_tbl) {
        vmnt_init(g_vmnt_ns_id);
        if (!g_vmnt_tbl) {
            return -U_ENOMEM;
        }
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    long ret = 0;
    /* 1. Propagation-only mount(NULL, target, NULL, MS_PRIVATE|MS_SLAVE|MS_SHARED|MS_UNBINDABLE, NULL) */
    if ((flags & U_MS_PROP_MASK) != 0UL &&
        (flags & (U_MS_BIND | U_MS_MOVE | U_MS_REMOUNT)) == 0UL) {
        ret = vfs_resolve_at(U_AT_FDCWD, target, VFS_FOLLOW_FINAL,
                             sc->path_a, sizeof(sc->path_a), NULL, 0);
        if (ret == 0) {
            struct u_stat st;
            if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)sc->path_a,
                            (long)(uintptr_t)&st, 0, 0, 0) < 0) {
                ret = -U_ENOENT;
            }
        }
        ulexec_release_scratch(sc);
        return ret;
    }

    /* 2. Resolve target path into sc->path_a (host) and sc->path_b (container vpath). */
    ret = vfs_resolve_at(U_AT_FDCWD, target, VFS_FOLLOW_FINAL,
                         sc->path_a, sizeof(sc->path_a),
                         sc->path_b, sizeof(sc->path_b));
    if (ret < 0) {
        ulexec_release_scratch(sc);
        return ret;
    }
    struct u_stat tst;
    long tsr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)sc->path_a,
                           (long)(uintptr_t)&tst, 0, 0, 0);
    if (tsr < 0) {
        ulexec_release_scratch(sc);
        return tsr;
    }
    int target_is_dir = ((tst.st_mode & U_S_IFMT) == U_S_IFDIR) ? 1 : 0;
    size_t dst_len = vm_trim_len(sc->path_b);
    if (dst_len >= VMNT_PATH_MAX) {
        ulexec_release_scratch(sc);
        return -U_ENAMETOOLONG;
    }
    sc->path_b[dst_len] = '\0';

    /* 3. MS_REMOUNT: update mount flags on existing mount (or self-bind static mount). */
    if (flags & U_MS_REMOUNT) {
        uint64_t smask = 0ULL;
        int matched = 0;
        u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
        for (int i = (int)VMNT_MAX_ENTRIES - 1; i >= 0; i--) {
            if (g_vmnt_tbl->entries[i].active &&
                (size_t)g_vmnt_tbl->entries[i].dst_len == dst_len &&
                u_memcmp(g_vmnt_tbl->entries[i].dst, sc->path_b, dst_len) == 0) {
                g_vmnt_tbl->entries[i].flags = (uint32_t)(flags & U_MS_PERSIST_MASK);
                u_atomic_store32_rel(&g_vmnt_tbl->seq, g_vmnt_tbl->seq + 1U);
                matched = 1;
                break;
            }
        }
        if (!matched) {
            size_t hlen = vm_trim_len(sc->path_a);
            if (hlen < VMNT_PATH_MAX) {
                vmnt_entry_t ne;
                u_memset(&ne, 0, sizeof(ne));
                ne.type         = VMNT_TYPE_BIND;
                ne.is_file      = target_is_dir ? 0U : 1U;
                ne.flags        = (uint32_t)(flags & U_MS_PERSIST_MASK);
                ne.dst_len      = (uint16_t)dst_len;
                ne.host_src_len = (uint16_t)hlen;
                u_memcpy(ne.dst, sc->path_b, dst_len + 1U);
                u_memcpy(ne.host_src, sc->path_a, hlen);
                ne.host_src[hlen] = '\0';
                u_strcpy_safe(ne.source_label, sizeof(ne.source_label), "remount");
                int pr = vm_push_entry_locked(g_vmnt_tbl, &ne);
                if (pr < 0) ret = pr;
            } else {
                ret = -U_ENAMETOOLONG;
            }
        }
        u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
        if (ret == 0) vfs_cache_invalidate_paths(1, 1);
        ulexec_release_scratch(sc);
        return ret;
    }

    /* 4. MS_MOVE: relocate existing virtual mount (and sub-mounts) from source to target. */
    if (flags & U_MS_MOVE) {
        if (!source) { ulexec_release_scratch(sc); return -U_EINVAL; }
        ret = vfs_resolve_at(U_AT_FDCWD, source, VFS_FOLLOW_FINAL,
                             sc->path_c, sizeof(sc->path_c),
                             sc->misc, sizeof(sc->misc));
        if (ret < 0) { ulexec_release_scratch(sc); return ret; }
        size_t slen = vm_trim_len(sc->misc);
        sc->misc[slen] = '\0';
        int moved = 0;
        uint64_t smask = 0ULL;
        u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
        for (uint32_t i = 0U; i < VMNT_MAX_ENTRIES; i++) {
            vmnt_entry_t *e = &g_vmnt_tbl->entries[i];
            if (!e->active) continue;
            if (vm_prefix_match(e->dst, (size_t)e->dst_len, sc->misc, slen)) {
                char ndst[VMNT_PATH_MAX];
                const char *sub = (e->dst_len > slen) ? (e->dst + slen) : "";
                size_t sub_len  = (e->dst_len > slen) ? ((size_t)e->dst_len - slen) : 0U;
                size_t nlen = 0U;
                if (vm_join_path(sc->path_b, dst_len, sub, sub_len, ndst, sizeof(ndst), &nlen) == 0) {
                    u_memcpy(e->dst, ndst, nlen + 1U);
                    e->dst_len = (uint16_t)nlen;
                    moved++;
                }
            }
        }
        if (moved > 0) {
            u_atomic_store32_rel(&g_vmnt_tbl->seq, g_vmnt_tbl->seq + 1U);
        }
        u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
        if (moved > 0) vfs_cache_invalidate_paths(1, 1);
        ulexec_release_scratch(sc);
        return (moved > 0) ? 0L : -U_EINVAL;
    }

    /* 5. MS_BIND (and MS_REC --rbind): bind-mount directory or regular file. */
    if (flags & U_MS_BIND) {
        if (!source) { ulexec_release_scratch(sc); return -U_EINVAL; }
        ret = vfs_resolve_at(U_AT_FDCWD, source, VFS_FOLLOW_FINAL,
                             sc->path_c, sizeof(sc->path_c),
                             sc->misc, sizeof(sc->misc));
        if (ret < 0) { ulexec_release_scratch(sc); return ret; }
        struct u_stat sst;
        long ssr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)sc->path_c,
                               (long)(uintptr_t)&sst, 0, 0, 0);
        if (ssr < 0) { ulexec_release_scratch(sc); return ssr; }
        int src_is_dir = ((sst.st_mode & U_S_IFMT) == U_S_IFDIR) ? 1 : 0;
        if (src_is_dir != target_is_dir) {
            ulexec_release_scratch(sc);
            return -U_ENOTDIR;
        }
        size_t hlen = vm_trim_len(sc->path_c);
        if (hlen >= VMNT_PATH_MAX) { ulexec_release_scratch(sc); return -U_ENAMETOOLONG; }
        sc->path_c[hlen] = '\0';

        vmnt_entry_t ne;
        u_memset(&ne, 0, sizeof(ne));
        ne.type         = VMNT_TYPE_BIND;
        ne.is_file      = src_is_dir ? 0U : 1U;
        ne.flags        = (uint32_t)(flags & U_MS_PERSIST_MASK);
        ne.dst_len      = (uint16_t)dst_len;
        ne.host_src_len = (uint16_t)hlen;
        u_memcpy(ne.dst, sc->path_b, dst_len + 1U);
        u_memcpy(ne.host_src, sc->path_c, hlen + 1U);
        u_strcpy_safe(ne.source_label, sizeof(ne.source_label), source);

        uint64_t smask = 0ULL;
        u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
        int pr = vm_push_entry_locked(g_vmnt_tbl, &ne);
        if (pr < 0) {
            ret = pr;
        } else if (flags & U_MS_REC) {
            /* --rbind: clone any existing sub-mounts underneath source vpath onto target! */
            size_t svlen = vm_trim_len(sc->misc);
            uint32_t snap_limit = (uint32_t)pr;
            for (uint32_t i = 0U; i < snap_limit; i++) {
                vmnt_entry_t sub_e = g_vmnt_tbl->entries[i];
                if (!sub_e.active) continue;
                if ((size_t)sub_e.dst_len > svlen &&
                    vm_prefix_match(sub_e.dst, (size_t)sub_e.dst_len, sc->misc, svlen)) {
                    const char *rel = sub_e.dst + svlen;
                    size_t rlen = (size_t)sub_e.dst_len - svlen;
                    char ndst[VMNT_PATH_MAX];
                    size_t nlen = 0U;
                    if (vm_join_path(sc->path_b, dst_len, rel, rlen, ndst, sizeof(ndst), &nlen) == 0) {
                        u_memcpy(sub_e.dst, ndst, nlen + 1U);
                        sub_e.dst_len = (uint16_t)nlen;
                        if (vm_push_entry_locked(g_vmnt_tbl, &sub_e) < 0) break;
                    }
                }
            }
        }
        u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
        if (ret == 0) vfs_cache_invalidate_paths(1, 1);
        ulexec_release_scratch(sc);
        return ret;
    }

    /* 6. Filesystem mounts require a directory mountpoint and valid fstype. */
    if (!target_is_dir) {
        ulexec_release_scratch(sc);
        return -U_ENOTDIR;
    }
    if (!fstype || fstype[0] == '\0') {
        ulexec_release_scratch(sc);
        return -U_EINVAL;
    }

    vmnt_entry_t ne;
    u_memset(&ne, 0, sizeof(ne));
    ne.flags   = (uint32_t)(flags & U_MS_PERSIST_MASK);
    ne.dst_len = (uint16_t)dst_len;
    u_memcpy(ne.dst, sc->path_b, dst_len + 1U);
    u_strcpy_safe(ne.source_label, sizeof(ne.source_label),
                  (source && source[0] != '\0') ? source : fstype);

    if (u_strcmp(fstype, "tmpfs") == 0 || u_strcmp(fstype, "ramfs") == 0) {
        if (g_state.cfg.shm_dir[0] != '/') {
            ulexec_release_scratch(sc);
            return -U_ENOMEM;
        }
        uint32_t tmode = 01777U;
        uint64_t tsize = 64ULL * 1024ULL * 1024ULL;
        const char *opt = (const char *)data;
        while (opt && *opt != '\0') {
            const char *s = opt;
            while (*opt != '\0' && *opt != ',') opt++;
            size_t olen = (size_t)(opt - s);
            if (olen > 5U && u_memcmp(s, "mode=", 5U) == 0) {
                tmode = vm_parse_octal_opt(s + 5U, olen - 5U) & 01777U;
            } else if (olen > 5U && u_memcmp(s, "size=", 5U) == 0) {
                uint64_t ps = vm_parse_size_opt(s + 5U, olen - 5U);
                if (ps > 0ULL) tsize = ps;
            } else if (olen == 2U && u_memcmp(s, "ro", 2U) == 0) {
                ne.flags |= (uint32_t)U_MS_RDONLY;
            }
            if (*opt == ',') opt++;
        }

        /* Create <shm_dir>/vtmpfs/<ns>_<id> */
        size_t slen = vm_trim_len(g_state.cfg.shm_dir);
        char vbase[VMNT_PATH_MAX];
        size_t pos = 0U;
        vm_buf_append(vbase, sizeof(vbase) - 1U, &pos, g_state.cfg.shm_dir, slen);
        vm_buf_str(vbase, sizeof(vbase) - 1U, &pos, "/vtmpfs");
        vbase[pos] = '\0';
        raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)vbase, 0755, 0, 0, 0);

        uint32_t tid = 0U;
        for (;;) {
            uint32_t cur = u_atomic_load32_acq(&g_vmnt_tbl->next_id);
            if (u_atomic_cas32(&g_vmnt_tbl->next_id, cur, cur + 1U) == cur) {
                tid = cur + 1U;
                break;
            }
        }
        vm_buf_str(vbase, sizeof(vbase) - 1U, &pos, "/");
        vm_buf_u64(vbase, sizeof(vbase) - 1U, &pos, (uint64_t)g_vmnt_ns_id);
        vm_buf_str(vbase, sizeof(vbase) - 1U, &pos, "_");
        vm_buf_u64(vbase, sizeof(vbase) - 1U, &pos, (uint64_t)tid);
        vbase[pos] = '\0';

        long mr = raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)vbase, (long)tmode, 0, 0, 0);
        if (mr < 0 && mr != -U_EEXIST) {
            ulexec_release_scratch(sc);
            return mr;
        }
        raw_syscall(U_NR_fchmodat, U_AT_FDCWD, (long)(uintptr_t)vbase, (long)tmode, 0, 0, 0);
        ne.type         = VMNT_TYPE_TMPFS;
        ne.size_bytes   = tsize;
        ne.host_src_len = (uint16_t)pos;
        u_memcpy(ne.host_src, vbase, pos + 1U);
    } else if (u_strcmp(fstype, "proc") == 0) {
        ne.type = VMNT_TYPE_PROC;
        u_strcpy_safe(ne.host_src, sizeof(ne.host_src), "/proc");
        ne.host_src_len = 5U;
    } else if (u_strcmp(fstype, "sysfs") == 0) {
        ne.type = VMNT_TYPE_SYSFS;
        u_strcpy_safe(ne.host_src, sizeof(ne.host_src), "/sys");
        ne.host_src_len = 4U;
    } else if (u_strcmp(fstype, "devpts") == 0) {
        ne.type = VMNT_TYPE_DEVPTS;
        u_strcpy_safe(ne.host_src, sizeof(ne.host_src), "/dev/pts");
        ne.host_src_len = 8U;
    } else if (u_strcmp(fstype, "devtmpfs") == 0) {
        ne.type = VMNT_TYPE_DEVTMPFS;
        u_strcpy_safe(ne.host_src, sizeof(ne.host_src), "/dev");
        ne.host_src_len = 4U;
    } else if (u_strcmp(fstype, "overlay") == 0 || u_strcmp(fstype, "overlayfs") == 0) {
        ne.type = VMNT_TYPE_OVERLAY;
        int por = vm_parse_overlay_opts((const char *)data, &ne, sc);
        if (por < 0) {
            ulexec_release_scratch(sc);
            return por;
        }
    } else {
        ulexec_release_scratch(sc);
        return -U_ENODEV;
    }

    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    int pr = vm_push_entry_locked(g_vmnt_tbl, &ne);
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    if (pr < 0) {
        ret = pr;
    } else {
        vfs_cache_invalidate_paths(1, 1);
    }
    ulexec_release_scratch(sc);
    return ret;
}

long __attribute__((noinline)) vmnt_handle_umount2(
    const char *target,
    int         flags,
    int         has_cap_sys_admin
) {
    if (!has_cap_sys_admin) {
        return -U_EPERM;
    }
    if (!target) {
        return -U_EFAULT;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    int fmode = (flags & U_UMOUNT_NOFOLLOW) ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
    long ret = vfs_resolve_at(U_AT_FDCWD, target, fmode,
                              sc->path_a, sizeof(sc->path_a),
                              sc->path_b, sizeof(sc->path_b));
    if (ret < 0) {
        ulexec_release_scratch(sc);
        return ret;
    }
    size_t dlen = vm_trim_len(sc->path_b);
    sc->path_b[dlen] = '\0';

    if (!g_vmnt_tbl) {
        ulexec_release_scratch(sc);
        return -U_EINVAL;
    }
    int found = 0;
    uint64_t smask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
    for (int i = (int)VMNT_MAX_ENTRIES - 1; i >= 0; i--) {
        if (g_vmnt_tbl->entries[i].active &&
            (size_t)g_vmnt_tbl->entries[i].dst_len == dlen &&
            u_memcmp(g_vmnt_tbl->entries[i].dst, sc->path_b, dlen) == 0) {
            g_vmnt_tbl->entries[i].active = 0U;
            vm_recount_locked(g_vmnt_tbl);
            found = 1;
            break;
        }
    }
    u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
    ulexec_release_scratch(sc);
    if (!found) {
        return -U_EINVAL;
    }
    vfs_cache_invalidate_paths(1, 1);
    return 0;
}

long __attribute__((noinline)) vmnt_handle_pivot_root(
    const char *new_root,
    const char *put_old,
    int         has_cap_sys_admin
) {
    if (!has_cap_sys_admin) {
        return -U_EPERM;
    }
    if (!new_root || !put_old) {
        return -U_EFAULT;
    }
    if (!g_vmnt_tbl) {
        vmnt_init(g_vmnt_ns_id);
        if (!g_vmnt_tbl) return -U_ENOMEM;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) return -U_ENOMEM;

    /* Resolve new_root -> path_a (host), path_b (vpath). */
    long ret = vfs_resolve_at(U_AT_FDCWD, new_root, VFS_FOLLOW_FINAL,
                              sc->path_a, sizeof(sc->path_a),
                              sc->path_b, sizeof(sc->path_b));
    if (ret < 0) { ulexec_release_scratch(sc); return ret; }
    struct u_stat st;
    if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)sc->path_a,
                    (long)(uintptr_t)&st, 0, 0, 0) < 0) {
        ulexec_release_scratch(sc);
        return -U_ENOENT;
    }
    if ((st.st_mode & U_S_IFMT) != U_S_IFDIR) {
        ulexec_release_scratch(sc);
        return -U_ENOTDIR;
    }
    size_t nr_vlen = vm_trim_len(sc->path_b);
    sc->path_b[nr_vlen] = '\0';

    /* Resolve put_old -> path_c (host), misc (vpath). */
    ret = vfs_resolve_at(U_AT_FDCWD, put_old, VFS_FOLLOW_FINAL,
                         sc->path_c, sizeof(sc->path_c),
                         sc->misc, sizeof(sc->misc));
    if (ret < 0) { ulexec_release_scratch(sc); return ret; }
    if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)sc->path_c,
                    (long)(uintptr_t)&st, 0, 0, 0) < 0) {
        ulexec_release_scratch(sc);
        return -U_ENOENT;
    }
    if ((st.st_mode & U_S_IFMT) != U_S_IFDIR) {
        ulexec_release_scratch(sc);
        return -U_ENOTDIR;
    }
    size_t po_vlen = vm_trim_len(sc->misc);
    sc->misc[po_vlen] = '\0';

    /* Linux pivot_root(2): put_old MUST be underneath (or equal to) new_root! */
    if (!vm_prefix_match(sc->misc, po_vlen, sc->path_b, nr_vlen)) {
        ulexec_release_scratch(sc);
        return -U_EINVAL;
    }

    /* If put_old != new_root, bind current root onto put_old so guest can umount2(put_old). */
    int same = (po_vlen == nr_vlen && u_memcmp(sc->misc, sc->path_b, nr_vlen) == 0);
    if (!same) {
        if (vfs_resolve_at(U_AT_FDCWD, "/", VFS_FOLLOW_FINAL,
                           sc->path_c, sizeof(sc->path_c), NULL, 0) == 0) {
            size_t ohlen = vm_trim_len(sc->path_c);
            if (ohlen < VMNT_PATH_MAX && po_vlen < VMNT_PATH_MAX) {
                vmnt_entry_t oe;
                u_memset(&oe, 0, sizeof(oe));
                oe.type         = VMNT_TYPE_BIND;
                oe.dst_len      = (uint16_t)po_vlen;
                oe.host_src_len = (uint16_t)ohlen;
                u_memcpy(oe.dst, sc->misc, po_vlen + 1U);
                u_memcpy(oe.host_src, sc->path_c, ohlen);
                oe.host_src[ohlen] = '\0';
                u_strcpy_safe(oe.source_label, sizeof(oe.source_label), "oldroot");
                uint64_t smask = 0ULL;
                u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
                (void)vm_push_entry_locked(g_vmnt_tbl, &oe);
                u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);
            }
        }
    }

    /* Switch virtual root to new_root across the entire mount namespace (MAP_SHARED)
     * so standalone /usr/sbin/pivot_root updates parent shell & siblings immediately! */
    if (nr_vlen >= VMNT_PATH_MAX || nr_vlen >= sizeof(g_state.virt_chroot_vpath)) {
        ulexec_release_scratch(sc);
        return -U_ENAMETOOLONG;
    }
    uint8_t is_fdinfo = (uint8_t)(vfs_is_fdinfo_vpath(sc->path_b, nr_vlen, NULL) ? 1U : 0U);
    uint64_t pmask = 0ULL;
    u_shared_futex_lock(&g_vmnt_tbl->lock, &pmask);
    if (nr_vlen <= 1U && sc->path_b[0] == '/') {
        g_vmnt_tbl->pivot_active    = 0U;
        g_vmnt_tbl->pivot_is_fdinfo = 0U;
        g_vmnt_tbl->pivot_len       = 0U;
        g_vmnt_tbl->pivot_vpath[0]  = '\0';
    } else {
        u_memcpy(g_vmnt_tbl->pivot_vpath, sc->path_b, nr_vlen + 1U);
        g_vmnt_tbl->pivot_len       = (uint16_t)nr_vlen;
        g_vmnt_tbl->pivot_active    = 1U;
        g_vmnt_tbl->pivot_is_fdinfo = is_fdinfo;
    }
    u_atomic_store32_rel(&g_vmnt_tbl->pivot_gen, g_vmnt_tbl->pivot_gen + 1U);
    u_shared_futex_unlock(&g_vmnt_tbl->lock, pmask);

    vmnt_sync_pivot_root();
    raw_syscall(U_NR_chdir, (long)(uintptr_t)sc->path_a, 0, 0, 0, 0, 0);
    ulexec_release_scratch(sc);
    return 0;
}

/* =========================================================================
 * /proc/mounts & /proc/self/mountinfo emitter
 * ========================================================================= */

static const char *vm_fstype_name(uint8_t type) {
    switch (type) {
    case VMNT_TYPE_TMPFS:    return "tmpfs";
    case VMNT_TYPE_PROC:     return "proc";
    case VMNT_TYPE_SYSFS:    return "sysfs";
    case VMNT_TYPE_DEVPTS:   return "devpts";
    case VMNT_TYPE_DEVTMPFS: return "devtmpfs";
    case VMNT_TYPE_OVERLAY:  return "overlay";
    default:                 return "ext4";
    }
}

static void vm_write_all(int fd, const char *buf, size_t len) {
    size_t off = 0U;
    while (off < len) {
        long w = raw_syscall(U_NR_write, (long)fd, (long)(uintptr_t)(buf + off),
                             (long)(len - off), 0, 0, 0);
        if (w == -U_EINTR) continue;
        if (w <= 0) break;
        off += (size_t)w;
    }
}

int vmnt_emit_proc_mounts(
    int       is_mountinfo,
    int       out_fd,
    char     *scratch_buf,
    size_t    scratch_cap,
    uint64_t *io_mnt_id,
    uint64_t *io_minor
) {
    if (!vmnt_has_mounts() || !scratch_buf || scratch_cap < 256U) {
        return 0;
    }
    int emitted = 0;
    for (uint32_t i = 0U; i < VMNT_MAX_ENTRIES; i++) {
        uint8_t  mtype = 0U;
        uint32_t mflags = 0U;
        char     dst_one[VMNT_PATH_MAX];
        char     src_one[96];
        int      ok = 0;

        uint64_t smask = 0ULL;
        u_shared_futex_lock(&g_vmnt_tbl->lock, &smask);
        const vmnt_entry_t *e = &g_vmnt_tbl->entries[i];
        if (e->active) {
            const char *dp = e->dst;
            size_t dlen = (size_t)e->dst_len;
            int keep = 1;
            if (g_state.virt_chroot_active && g_state.virt_chroot_len > 1U) {
                if (!vm_prefix_match(dp, dlen, g_state.virt_chroot_vpath, g_state.virt_chroot_len)) {
                    keep = 0;
                } else if (dlen == g_state.virt_chroot_len) {
                    dp = "/";
                    dlen = 1U;
                } else {
                    dp += g_state.virt_chroot_len;
                    dlen -= g_state.virt_chroot_len;
                }
            }
            if (keep) {
                mtype  = e->type;
                mflags = e->flags;
                size_t dc = (dlen < sizeof(dst_one) - 1U) ? dlen : (sizeof(dst_one) - 1U);
                u_memcpy(dst_one, dp, dc);
                dst_one[dc] = '\0';
                u_strcpy_safe(src_one, sizeof(src_one),
                              e->source_label[0] ? e->source_label : vm_fstype_name(e->type));
                ok = 1;
            }
        }
        u_shared_futex_unlock(&g_vmnt_tbl->lock, smask);

        if (!ok) continue;
        size_t pos = 0U;
        const char *fsn = vm_fstype_name(mtype);
        const char *rw  = (mflags & U_MS_RDONLY) ? "ro" : "rw";
        if (is_mountinfo) {
            vm_buf_u64(scratch_buf, scratch_cap, &pos, (*io_mnt_id)++);
            vm_buf_str(scratch_buf, scratch_cap, &pos, " 1 0:");
            vm_buf_u64(scratch_buf, scratch_cap, &pos, (*io_minor)++);
            vm_buf_str(scratch_buf, scratch_cap, &pos, " / ");
            vm_buf_str(scratch_buf, scratch_cap, &pos, dst_one);
            vm_buf_str(scratch_buf, scratch_cap, &pos, " ");
            vm_buf_str(scratch_buf, scratch_cap, &pos, rw);
            if (mflags & U_MS_NOSUID) vm_buf_str(scratch_buf, scratch_cap, &pos, ",nosuid");
            if (mflags & U_MS_NODEV)  vm_buf_str(scratch_buf, scratch_cap, &pos, ",nodev");
            if (mflags & U_MS_NOEXEC) vm_buf_str(scratch_buf, scratch_cap, &pos, ",noexec");
            vm_buf_str(scratch_buf, scratch_cap, &pos, ",relatime - ");
            vm_buf_str(scratch_buf, scratch_cap, &pos, fsn);
            vm_buf_str(scratch_buf, scratch_cap, &pos, " ");
            vm_buf_str(scratch_buf, scratch_cap, &pos, src_one);
            vm_buf_str(scratch_buf, scratch_cap, &pos, " ");
            vm_buf_str(scratch_buf, scratch_cap, &pos, rw);
            vm_buf_str(scratch_buf, scratch_cap, &pos, "\n");
        } else {
            vm_buf_str(scratch_buf, scratch_cap, &pos, src_one);
            vm_buf_str(scratch_buf, scratch_cap, &pos, " ");
            vm_buf_str(scratch_buf, scratch_cap, &pos, dst_one);
            vm_buf_str(scratch_buf, scratch_cap, &pos, " ");
            vm_buf_str(scratch_buf, scratch_cap, &pos, fsn);
            vm_buf_str(scratch_buf, scratch_cap, &pos, " ");
            vm_buf_str(scratch_buf, scratch_cap, &pos, rw);
            if (mflags & U_MS_NOSUID) vm_buf_str(scratch_buf, scratch_cap, &pos, ",nosuid");
            if (mflags & U_MS_NODEV)  vm_buf_str(scratch_buf, scratch_cap, &pos, ",nodev");
            if (mflags & U_MS_NOEXEC) vm_buf_str(scratch_buf, scratch_cap, &pos, ",noexec");
            vm_buf_str(scratch_buf, scratch_cap, &pos, ",relatime 0 0\n");
        }
        vm_write_all(out_fd, scratch_buf, pos);
        emitted++;
    }
    return emitted;
}
