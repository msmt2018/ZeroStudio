/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/*
 * #26 — Native --ephemeral, --diff, & --export-diff (OCI Layer Tarballs)
 *
 * Clean-room freestanding implementation (zero libc, zero NEON/FP):
 *   1. uproot_rm_tree_fd()  : dirfd-based recursive cleanup (depth <= 64,
 *                             O_NOFOLLOW, fchmod 0700 retry on 0555/0000 dirs).
 *   2. ovl_diff_print()     : multi-layer aware sorted A/C/D/O diff reporter.
 *   3. ovl_export_diff_tar(): single-pass streaming POSIX ustar + PAX ('x')
 *                             OCI layer tarball exporter (supports "-" stdout,
 *                             .uphl_store -> POSIX hardlink '1' translation,
 *                             native (dev, ino) hardlinks, VOW2 virtual
 *                             uid/gid/SUID/SGID, whiteouts, 0555/0000 dirs &
 *                             0000 files, FIFOs, and clean socket skipping).
 */

#include "ulexec.h"

#ifndef U_S_IFMT
#define U_S_IFMT   0170000U
#endif
#ifndef U_S_IFIFO
#define U_S_IFIFO  0010000U
#endif
#ifndef U_S_IFCHR
#define U_S_IFCHR  0020000U
#endif
#ifndef U_S_IFDIR
#define U_S_IFDIR  0040000U
#endif
#ifndef U_S_IFBLK
#define U_S_IFBLK  0060000U
#endif
#ifndef U_S_IFREG
#define U_S_IFREG  0100000U
#endif
#ifndef U_S_IFLNK
#define U_S_IFLNK  0120000U
#endif
#ifndef U_S_IFSOCK
#define U_S_IFSOCK 0140000U
#endif

#define OVL_DIFF_MAX_DEPTH  64
#define OVL_PATH_CAP        4096U
#define OVL_TAR_BUF_SIZE    16384U
#define OVL_COPY_BUF_SIZE   32768U

/* Mirror of VOW2 table layout in src/sigsys.c */
#define OVL_VOWN_MAGIC      0x564F5732U /* "VOW2" */
#define OVL_VOWN_SLOTS      1024U
#define OVL_VOWN_F_SUID     (1U << 1)
#define OVL_VOWN_F_SGID     (1U << 2)

typedef struct {
    uint64_t dev;
    uint64_t ino;
    uint32_t uid;
    uint32_t gid;
    uint32_t mode;
    uint32_t flags;
} ovl_vown_slot_t;

typedef struct {
    uint32_t        magic;
    uint32_t        _pad0;
    uint64_t        lock_owner;
    uint32_t        count;
    uint32_t        _pad1[11];
    ovl_vown_slot_t slots[OVL_VOWN_SLOTS];
} ovl_vown_table_t;

static inline uint32_t ovl_vown_hash(uint64_t dev, uint64_t ino) {
    uint64_t h = (dev * 11400714819323198485ULL) ^ (ino * 14029467366897019727ULL);
    h ^= h >> 33;
    return (uint32_t)(h & (uint64_t)(OVL_VOWN_SLOTS - 1U));
}

static inline void *ovl_mmap_anon(size_t sz) {
    if (sz == 0U) {
        return NULL;
    }
    long r = u_sys_mmap(0, sz, U_PROT_READ | U_PROT_WRITE,
                        U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
    if ((uintptr_t)r >= (uintptr_t)(-4095L)) {
        return NULL;
    }
    return (void *)(uintptr_t)r;
}

static inline void ovl_munmap_safe(void *p, size_t sz) {
    if (p != NULL && sz > 0U) {
        raw_syscall(U_NR_munmap, (long)(uintptr_t)p, (long)sz, 0, 0, 0, 0);
    }
}

static int ovl_write_all_fd(int fd, const void *buf, size_t len) {
    const uint8_t *p = (const uint8_t *)buf;
    size_t off = 0U;
    while (off < len) {
        long w = raw_syscall(U_NR_write, (long)fd, (long)(uintptr_t)(p + off),
                             (long)(len - off), 0, 0, 0);
        if (w > 0) {
            off += (size_t)w;
        } else if (w == -U_EINTR) {
            continue;
        } else {
            return -1;
        }
    }
    return 0;
}

static int ovl_join_path(const char *a, const char *b, char *out, size_t cap) {
    size_t al = u_strlen(a);
    size_t bl = u_strlen(b);
    while (al > 1U && a[al - 1U] == '/') {
        al--;
    }
    while (bl > 0U && b[0] == '/') {
        b++;
        bl--;
    }
    if (bl == 0U) {
        if (al + 1U > cap) {
            return -1;
        }
        u_memcpy(out, a, al);
        out[al] = '\0';
        return 0;
    }
    int need_slash = (al > 0U && a[al - 1U] != '/') ? 1 : 0;
    if (al + (size_t)need_slash + bl + 1U > cap) {
        return -1;
    }
    u_memcpy(out, a, al);
    if (need_slash) {
        out[al] = '/';
    }
    u_memcpy(out + al + (size_t)need_slash, b, bl);
    out[al + (size_t)need_slash + bl] = '\0';
    return 0;
}

static int ovl_is_excluded_name(const char *rel_dir, const char *name) {
    if (rel_dir[0] == '\0') {
        if (u_strcmp(name, ".uphl_store") == 0 ||
            u_strcmp(name, ".uproot_vown.bin") == 0 ||
            u_strcmp(name, ".vown.bin") == 0) {
            return 1;
        }
    }
    if (u_strncmp(name, ".tdovl_tmp_", 11U) == 0) {
        return 1;
    }
    return 0;
}

/* =========================================================================
 * 1. Upgraded dirfd-based recursive tree deletion (depth <= 64, 0555/0000)
 * ========================================================================= */
void uproot_rm_tree_fd(int parent_dfd, const char *name, int depth) {
    if (!name || name[0] == '\0' || depth > OVL_DIFF_MAX_DEPTH) {
        return;
    }

    long dfd = raw_syscall(U_NR_openat, (long)parent_dfd, (long)(uintptr_t)name,
                           U_O_RDONLY | U_O_DIRECTORY | U_O_NOFOLLOW | U_O_CLOEXEC,
                           0, 0, 0);
    if (dfd == -U_EACCES || dfd == -U_EPERM) {
        raw_syscall(U_NR_fchmodat, (long)parent_dfd, (long)(uintptr_t)name, 0700, 0, 0, 0);
        dfd = raw_syscall(U_NR_openat, (long)parent_dfd, (long)(uintptr_t)name,
                          U_O_RDONLY | U_O_DIRECTORY | U_O_NOFOLLOW | U_O_CLOEXEC,
                          0, 0, 0);
    }

    if (dfd < 0) {
        if (dfd == -U_ENOTDIR || dfd == -U_ELOOP) {
            long ur = raw_syscall(U_NR_unlinkat, (long)parent_dfd, (long)(uintptr_t)name,
                                  0, 0, 0, 0);
            if ((ur == -U_EACCES || ur == -U_EPERM) && parent_dfd >= 0) {
                raw_syscall(U_NR_fchmod, (long)parent_dfd, 0700, 0, 0, 0, 0);
                raw_syscall(U_NR_unlinkat, (long)parent_dfd, (long)(uintptr_t)name,
                            0, 0, 0, 0);
            }
        }
        return;
    }

    int chmod_done = 0;
    for (int pass = 0; pass < 4; pass++) {
        if (pass > 0) {
#if defined(__arm__)
            int64_t lres = 0;
            raw_syscall(U_NR__llseek, dfd, 0, 0, (long)(uintptr_t)&lres, U_SEEK_SET, 0);
#else
            raw_syscall(U_NR_lseek, dfd, 0, U_SEEK_SET, 0, 0, 0);
#endif
        }
        int saw_any = 0;
        char dbuf[1024];
        for (;;) {
            long nread = raw_syscall(U_NR_getdents64, dfd, (long)(uintptr_t)dbuf,
                                     (long)sizeof(dbuf), 0, 0, 0);
            if (nread <= 0) {
                break;
            }
            long pos = 0;
            while (pos + 19 < nread) {
                uint16_t reclen = 0;
                u_memcpy(&reclen, dbuf + pos + 16, sizeof(reclen));
                if (reclen < 20 || pos + reclen > nread) {
                    break;
                }
                uint8_t dtype = (uint8_t)dbuf[pos + 18];
                const char *dname = dbuf + pos + 19;
                pos += reclen;
                if (dname[0] == '.' &&
                    (dname[1] == '\0' || (dname[1] == '.' && dname[2] == '\0'))) {
                    continue;
                }
                saw_any = 1;
                if (dtype == 4U /* DT_DIR */) {
                    uproot_rm_tree_fd((int)dfd, dname, depth + 1);
                    continue;
                }
                long ur = raw_syscall(U_NR_unlinkat, dfd, (long)(uintptr_t)dname, 0, 0, 0, 0);
                if (ur == 0 || ur == -U_ENOENT) {
                    continue;
                }
                if (ur == -U_EISDIR) {
                    uproot_rm_tree_fd((int)dfd, dname, depth + 1);
                    continue;
                }
                if (ur == -U_EACCES || ur == -U_EPERM) {
                    struct u_stat st;
                    if (raw_syscall(U_NR_newfstatat, dfd, (long)(uintptr_t)dname,
                                    (long)(uintptr_t)&st, U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0 &&
                        (st.st_mode & U_S_IFMT) == U_S_IFDIR) {
                        uproot_rm_tree_fd((int)dfd, dname, depth + 1);
                    } else {
                        if (!chmod_done) {
                            raw_syscall(U_NR_fchmod, dfd, 0700, 0, 0, 0, 0);
                            chmod_done = 1;
                        }
                        long ur2 = raw_syscall(U_NR_unlinkat, dfd, (long)(uintptr_t)dname,
                                               0, 0, 0, 0);
                        if (ur2 == -U_EISDIR) {
                            uproot_rm_tree_fd((int)dfd, dname, depth + 1);
                        }
                    }
                }
            }
        }
        if (!saw_any) {
            break;
        }
        long rr = raw_syscall(U_NR_unlinkat, (long)parent_dfd, (long)(uintptr_t)name,
                              (long)U_AT_REMOVEDIR, 0, 0, 0);
        if (rr == 0 || rr == -U_ENOENT) {
            raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
            return;
        }
        if (rr == -U_EACCES || rr == -U_EPERM) {
            if (parent_dfd >= 0) {
                raw_syscall(U_NR_fchmod, (long)parent_dfd, 0700, 0, 0, 0, 0);
            }
            rr = raw_syscall(U_NR_unlinkat, (long)parent_dfd, (long)(uintptr_t)name,
                             (long)U_AT_REMOVEDIR, 0, 0, 0);
            if (rr == 0 || rr == -U_ENOENT) {
                raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
                return;
            }
        }
        if (rr != -U_ENOTEMPTY && rr != -U_EEXIST) {
            break;
        }
    }

    raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
    long fr = raw_syscall(U_NR_unlinkat, (long)parent_dfd, (long)(uintptr_t)name,
                          (long)U_AT_REMOVEDIR, 0, 0, 0);
    if ((fr == -U_EACCES || fr == -U_EPERM) && parent_dfd >= 0) {
        raw_syscall(U_NR_fchmod, (long)parent_dfd, 0700, 0, 0, 0, 0);
        raw_syscall(U_NR_unlinkat, (long)parent_dfd, (long)(uintptr_t)name,
                    (long)U_AT_REMOVEDIR, 0, 0, 0);
    }
}

void uproot_rm_tree_path(const char *path) {
    if (!path || path[0] != '/') {
        return;
    }
    uproot_rm_tree_fd(U_AT_FDCWD, path, 0);
}

/* =========================================================================
 * 2. Sorted Directory Reader (freestanding, unlimited entries, 0555/0000)
 * ========================================================================= */
typedef struct {
    char     *str_buf;
    size_t    str_cap;
    size_t    str_used;
    uint32_t *offs;
    size_t    off_cap;
    size_t    count;
    uint32_t  orig_mode;
    int       restored;
} ovl_dir_list_t;

static void ovl_dir_list_free(ovl_dir_list_t *dl, const char *dir_path) {
    if (dl->str_buf) {
        ovl_munmap_safe(dl->str_buf, dl->str_cap);
    }
    if (dl->offs) {
        ovl_munmap_safe(dl->offs, dl->off_cap * sizeof(uint32_t));
    }
    if (dl->restored && dir_path) {
        raw_syscall(U_NR_fchmodat, U_AT_FDCWD, (long)(uintptr_t)dir_path,
                    (long)(dl->orig_mode & 07777U), 0, 0, 0);
    }
    u_memset(dl, 0, sizeof(*dl));
}

static void ovl_heapsort_offs(const char *str_buf, uint32_t *offs, size_t n) {
    if (n < 2U) {
        return;
    }
    /* Build max-heap */
    size_t i = n / 2U;
    while (i > 0U) {
        i--;
        size_t root = i;
        for (;;) {
            size_t child = root * 2U + 1U;
            if (child >= n) {
                break;
            }
            if (child + 1U < n &&
                u_strcmp(str_buf + offs[child], str_buf + offs[child + 1U]) < 0) {
                child++;
            }
            if (u_strcmp(str_buf + offs[root], str_buf + offs[child]) < 0) {
                uint32_t tmp = offs[root];
                offs[root]  = offs[child];
                offs[child] = tmp;
                root = child;
            } else {
                break;
            }
        }
    }
    /* Extract elements */
    size_t end = n;
    while (end > 1U) {
        end--;
        uint32_t tmp = offs[0];
        offs[0]   = offs[end];
        offs[end] = tmp;
        size_t root = 0U;
        for (;;) {
            size_t child = root * 2U + 1U;
            if (child >= end) {
                break;
            }
            if (child + 1U < end &&
                u_strcmp(str_buf + offs[child], str_buf + offs[child + 1U]) < 0) {
                child++;
            }
            if (u_strcmp(str_buf + offs[root], str_buf + offs[child]) < 0) {
                uint32_t t2 = offs[root];
                offs[root]  = offs[child];
                offs[child] = t2;
                root = child;
            } else {
                break;
            }
        }
    }
}

/* Opens dir_path (chmodding 0000/0555 -> orig|0700 if needed), reads & sorts
 * all entries, closes dir fd immediately so recursion uses 0 open dir fds.
 * Caller MUST call ovl_dir_list_free(dl, dir_path) after recursing children
 * so orig_mode is restored only once child traversal finishes. */
static int ovl_dir_list_read(const char *dir_path, ovl_dir_list_t *dl) {
    u_memset(dl, 0, sizeof(*dl));
    struct u_stat st;
    if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)dir_path,
                    (long)(uintptr_t)&st, U_AT_SYMLINK_NOFOLLOW, 0, 0) < 0) {
        return -1;
    }
    dl->orig_mode = st.st_mode & 07777U;
    long dfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)dir_path,
                           U_O_RDONLY | U_O_DIRECTORY | U_O_NOFOLLOW | U_O_CLOEXEC,
                           0, 0, 0);
    if (dfd == -U_EACCES || dfd == -U_EPERM) {
        if (raw_syscall(U_NR_fchmodat, U_AT_FDCWD, (long)(uintptr_t)dir_path,
                        (long)(dl->orig_mode | 0700U), 0, 0, 0) == 0) {
            dl->restored = 1;
            dfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)dir_path,
                              U_O_RDONLY | U_O_DIRECTORY | U_O_NOFOLLOW | U_O_CLOEXEC,
                              0, 0, 0);
        }
    } else if (dfd >= 0 && (dl->orig_mode & 0100U) == 0U) {
        /* Readable but non-searchable directory (e.g. 0400): needs +x for child lstat. */
        if (raw_syscall(U_NR_fchmodat, U_AT_FDCWD, (long)(uintptr_t)dir_path,
                        (long)(dl->orig_mode | 0700U), 0, 0, 0) == 0) {
            dl->restored = 1;
        }
    }
    if (dfd < 0) {
        ovl_dir_list_free(dl, dir_path);
        return -1;
    }

    dl->str_cap = 16384U;
    dl->str_buf = (char *)ovl_mmap_anon(dl->str_cap);
    dl->off_cap = 1024U;
    dl->offs    = (uint32_t *)ovl_mmap_anon(dl->off_cap * sizeof(uint32_t));
    if (!dl->str_buf || !dl->offs) {
        raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
        ovl_dir_list_free(dl, dir_path);
        return -1;
    }

    char dbuf[4096];
    for (;;) {
        long nread = raw_syscall(U_NR_getdents64, dfd, (long)(uintptr_t)dbuf,
                                 (long)sizeof(dbuf), 0, 0, 0);
        if (nread <= 0) {
            break;
        }
        long pos = 0;
        while (pos + 19 < nread) {
            uint16_t reclen = 0;
            u_memcpy(&reclen, dbuf + pos + 16, sizeof(reclen));
            if (reclen < 20 || pos + reclen > nread) {
                break;
            }
            const char *dname = dbuf + pos + 19;
            pos += reclen;
            if (dname[0] == '.' &&
                (dname[1] == '\0' || (dname[1] == '.' && dname[2] == '\0'))) {
                continue;
            }
            size_t nlen = u_strlen(dname);
            if (dl->str_used + nlen + 1U > dl->str_cap) {
                size_t ncap = dl->str_cap * 2U;
                while (dl->str_used + nlen + 1U > ncap) {
                    ncap *= 2U;
                }
                char *nb = (char *)ovl_mmap_anon(ncap);
                if (!nb) {
                    raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
                    ovl_dir_list_free(dl, dir_path);
                    return -1;
                }
                u_memcpy(nb, dl->str_buf, dl->str_used);
                ovl_munmap_safe(dl->str_buf, dl->str_cap);
                dl->str_buf = nb;
                dl->str_cap = ncap;
            }
            if (dl->count >= dl->off_cap) {
                size_t ncap = dl->off_cap * 2U;
                uint32_t *no = (uint32_t *)ovl_mmap_anon(ncap * sizeof(uint32_t));
                if (!no) {
                    raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
                    ovl_dir_list_free(dl, dir_path);
                    return -1;
                }
                u_memcpy(no, dl->offs, dl->count * sizeof(uint32_t));
                ovl_munmap_safe(dl->offs, dl->off_cap * sizeof(uint32_t));
                dl->offs    = no;
                dl->off_cap = ncap;
            }
            dl->offs[dl->count++] = (uint32_t)dl->str_used;
            u_memcpy(dl->str_buf + dl->str_used, dname, nlen + 1U);
            dl->str_used += nlen + 1U;
        }
    }
    raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);

    ovl_heapsort_offs(dl->str_buf, dl->offs, dl->count);
    return 0;
}

/* =========================================================================
 * 3. --diff Multi-Layer Classifier (A / C / D / O)
 * ========================================================================= */
typedef struct {
    const char *upper_dir;
    const char (*lowers)[ULEXEC_MAX_PATH];
    uint32_t    n_lowers;
    int         out_fd;
    char        obuf[4096];
    size_t      opos;
    int         err;
} ovl_diff_ctx_t;

static void ovl_diff_flush(ovl_diff_ctx_t *ctx) {
    if (ctx->opos > 0U && !ctx->err) {
        if (ovl_write_all_fd(ctx->out_fd, ctx->obuf, ctx->opos) < 0) {
            ctx->err = 1;
        }
        ctx->opos = 0U;
    }
}

static void ovl_diff_emit_line(ovl_diff_ctx_t *ctx, char code, const char *rel) {
    if (ctx->err) {
        return;
    }
    size_t rlen = u_strlen(rel);
    /* Format: "<code:1> /<rel>\n" = 4 + rlen bytes */
    if (ctx->opos + rlen + 4U > sizeof(ctx->obuf)) {
        ovl_diff_flush(ctx);
    }
    if (rlen + 4U > sizeof(ctx->obuf)) {
        char hdr[3] = { code, ' ', '/' };
        if (ovl_write_all_fd(ctx->out_fd, hdr, 3U) < 0 ||
            ovl_write_all_fd(ctx->out_fd, rel, rlen) < 0 ||
            ovl_write_all_fd(ctx->out_fd, "\n", 1U) < 0) {
            ctx->err = 1;
        }
        return;
    }
    ctx->obuf[ctx->opos++] = code;
    ctx->obuf[ctx->opos++] = ' ';
    ctx->obuf[ctx->opos++] = '/';
    u_memcpy(ctx->obuf + ctx->opos, rel, rlen);
    ctx->opos += rlen;
    ctx->obuf[ctx->opos++] = '\n';
}

/* Multi-layer existence check respecting mid-layer whiteout & opaque markers. */
static int ovl_exists_in_lowers(ovl_diff_ctx_t *ctx, const char *rel) {
    char pbuf[OVL_PATH_CAP];
    /* Split rel into parent dir and basename for whiteout/opaque checks. */
    const char *slash = NULL;
    for (const char *p = rel; *p != '\0'; p++) {
        if (*p == '/') {
            slash = p;
        }
    }
    const char *base = slash ? (slash + 1) : rel;
    size_t plen = slash ? (size_t)(slash - rel) : 0U;

    for (uint32_t li = 0U; li < ctx->n_lowers; li++) {
        if (ovl_join_path(ctx->lowers[li], rel, pbuf, sizeof(pbuf)) == 0) {
            struct u_stat st;
            if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)pbuf,
                            (long)(uintptr_t)&st, U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
                return 1;
            }
        }
        /* Check whiteout .wh.<base> in layer li: blocks all deeper layers. */
        size_t ldir_len = u_strlen(ctx->lowers[li]);
        size_t blen = u_strlen(base);
        if (ldir_len + 1U + plen + 1U + 4U + blen + 1U <= sizeof(pbuf)) {
            size_t pos = 0U;
            u_memcpy(pbuf + pos, ctx->lowers[li], ldir_len);
            pos += ldir_len;
            while (pos > 1U && pbuf[pos - 1U] == '/') {
                pos--;
            }
            pbuf[pos++] = '/';
            if (plen > 0U) {
                u_memcpy(pbuf + pos, rel, plen);
                pos += plen;
                pbuf[pos++] = '/';
            }
            u_memcpy(pbuf + pos, ".wh.", 4U);
            u_memcpy(pbuf + pos + 4U, base, blen + 1U);
            struct u_stat wst;
            if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)pbuf,
                            (long)(uintptr_t)&wst, U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
                return 0;
            }
            /* Check opaque dir marker in parent of rel in layer li. */
            if (plen > 0U && pos + 13U <= sizeof(pbuf)) {
                u_memcpy(pbuf + pos, ".wh..wh..opq", 13U);
                if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)pbuf,
                                (long)(uintptr_t)&wst, U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
                    return 0;
                }
            }
        }
    }
    return 0;
}

static void ovl_diff_walk(ovl_diff_ctx_t *ctx, const char *rel_dir, int depth) {
    if (depth > OVL_DIFF_MAX_DEPTH || ctx->err) {
        return;
    }
    char dir_hp[OVL_PATH_CAP];
    if (rel_dir[0] == '\0') {
        if (u_strlen(ctx->upper_dir) + 1U > sizeof(dir_hp)) {
            return;
        }
        u_strcpy_safe(dir_hp, sizeof(dir_hp), ctx->upper_dir);
    } else {
        if (ovl_join_path(ctx->upper_dir, rel_dir, dir_hp, sizeof(dir_hp)) < 0) {
            return;
        }
    }

    ovl_dir_list_t dl;
    if (ovl_dir_list_read(dir_hp, &dl) < 0) {
        return;
    }

    /* Check if this directory carries .wh..wh..opq -> emit 'O' before children. */
    if (rel_dir[0] != '\0') {
        for (size_t i = 0U; i < dl.count; i++) {
            const char *nm = dl.str_buf + dl.offs[i];
            if (u_strcmp(nm, ".wh..wh..opq") == 0) {
                ovl_diff_emit_line(ctx, 'O', rel_dir);
                break;
            }
        }
    }

    char child_rel[OVL_PATH_CAP];
    char child_hp[OVL_PATH_CAP];
    for (size_t i = 0U; i < dl.count && !ctx->err; i++) {
        const char *name = dl.str_buf + dl.offs[i];
        if (ovl_is_excluded_name(rel_dir, name)) {
            continue;
        }
        if (u_strcmp(name, ".wh..wh..opq") == 0) {
            continue;
        }
        if (u_strncmp(name, ".wh.", 4U) == 0 && name[4] != '\0') {
            const char *target = name + 4;
            if (rel_dir[0] == '\0') {
                ovl_diff_emit_line(ctx, 'D', target);
            } else if (ovl_join_path(rel_dir, target, child_rel, sizeof(child_rel)) == 0) {
                ovl_diff_emit_line(ctx, 'D', child_rel);
            }
            continue;
        }
        if (rel_dir[0] == '\0') {
            if (u_strlen(name) + 1U > sizeof(child_rel)) {
                continue;
            }
            u_strcpy_safe(child_rel, sizeof(child_rel), name);
        } else {
            if (ovl_join_path(rel_dir, name, child_rel, sizeof(child_rel)) < 0) {
                continue;
            }
        }
        if (ovl_join_path(dir_hp, name, child_hp, sizeof(child_hp)) < 0) {
            continue;
        }
        struct u_stat st;
        if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)child_hp,
                        (long)(uintptr_t)&st, U_AT_SYMLINK_NOFOLLOW, 0, 0) < 0) {
            continue;
        }
        int in_low = ovl_exists_in_lowers(ctx, child_rel);
        ovl_diff_emit_line(ctx, in_low ? 'C' : 'A', child_rel);
        if ((st.st_mode & U_S_IFMT) == U_S_IFDIR) {
            ovl_diff_walk(ctx, child_rel, depth + 1);
        }
    }

    ovl_dir_list_free(&dl, dir_hp);
}

int ovl_diff_print(
    const char *upper_dir,
    const char  lowers[][ULEXEC_MAX_PATH],
    uint32_t    n_lowers,
    int         out_fd
) {
    if (!upper_dir || upper_dir[0] != '/') {
        return -1;
    }
    ovl_diff_ctx_t ctx;
    u_memset(&ctx, 0, sizeof(ctx));
    ctx.upper_dir = upper_dir;
    ctx.lowers    = lowers;
    ctx.n_lowers  = n_lowers;
    ctx.out_fd    = out_fd;
    ovl_diff_walk(&ctx, "", 0);
    ovl_diff_flush(&ctx);
    return ctx.err ? -1 : 0;
}

/* =========================================================================
 * 4. --export-diff=<tar|-> Freestanding POSIX ustar + PAX ('x') OCI Exporter
 * ========================================================================= */
typedef struct {
    uint8_t  used;
    uint8_t  kind;       /* 1 = uphl backing name, 2 = (dev, ino) */
    uint64_t hash;
    uint64_t dev;
    uint64_t ino;
    uint32_t key_off;    /* offset in arena for kind==1 */
    uint32_t val_off;    /* offset in arena for first emitted tar path */
} ovl_hl_slot_t;

typedef struct {
    ovl_hl_slot_t *slots;
    size_t         cap;
    size_t         count;
    char          *arena;
    size_t         arena_cap;
    size_t         arena_used;
} ovl_hl_map_t;

static uint64_t ovl_fnv1a(const char *s, size_t len) {
    uint64_t h = 14695981039346656037ULL;
    for (size_t i = 0U; i < len; i++) {
        h ^= (uint64_t)(uint8_t)s[i];
        h *= 1099511628211ULL;
    }
    return h ? h : 1ULL;
}

static uint64_t ovl_ino_hash(uint64_t dev, uint64_t ino) {
    uint64_t h = (dev * 11400714819323198485ULL) ^ (ino * 14029467366897019727ULL);
    h ^= h >> 33;
    return h ? h : 1ULL;
}

static int ovl_hl_map_init(ovl_hl_map_t *m) {
    u_memset(m, 0, sizeof(*m));
    m->cap       = 256U;
    m->slots     = (ovl_hl_slot_t *)ovl_mmap_anon(m->cap * sizeof(ovl_hl_slot_t));
    m->arena_cap = 32768U;
    m->arena     = (char *)ovl_mmap_anon(m->arena_cap);
    if (!m->slots || !m->arena) {
        ovl_munmap_safe(m->slots, m->cap * sizeof(ovl_hl_slot_t));
        ovl_munmap_safe(m->arena, m->arena_cap);
        u_memset(m, 0, sizeof(*m));
        return -1;
    }
    return 0;
}

static void ovl_hl_map_free(ovl_hl_map_t *m) {
    if (m->slots) {
        ovl_munmap_safe(m->slots, m->cap * sizeof(ovl_hl_slot_t));
    }
    if (m->arena) {
        ovl_munmap_safe(m->arena, m->arena_cap);
    }
    u_memset(m, 0, sizeof(*m));
}

static uint32_t ovl_hl_arena_dup(ovl_hl_map_t *m, const char *s, size_t len) {
    if (m->arena_used + len + 1U > m->arena_cap) {
        size_t ncap = m->arena_cap * 2U;
        while (m->arena_used + len + 1U > ncap) {
            ncap *= 2U;
        }
        char *na = (char *)ovl_mmap_anon(ncap);
        if (!na) {
            return ~0U;
        }
        u_memcpy(na, m->arena, m->arena_used);
        ovl_munmap_safe(m->arena, m->arena_cap);
        m->arena     = na;
        m->arena_cap = ncap;
    }
    uint32_t off = (uint32_t)m->arena_used;
    u_memcpy(m->arena + off, s, len);
    m->arena[off + len] = '\0';
    m->arena_used += len + 1U;
    return off;
}

static int ovl_hl_map_grow(ovl_hl_map_t *m) {
    size_t ncap = m->cap * 2U;
    ovl_hl_slot_t *ns = (ovl_hl_slot_t *)ovl_mmap_anon(ncap * sizeof(ovl_hl_slot_t));
    if (!ns) {
        return -1;
    }
    size_t mask = ncap - 1U;
    for (size_t i = 0U; i < m->cap; i++) {
        if (!m->slots[i].used) {
            continue;
        }
        size_t idx = (size_t)(m->slots[i].hash & (uint64_t)mask);
        while (ns[idx].used) {
            idx = (idx + 1U) & mask;
        }
        ns[idx] = m->slots[i];
    }
    ovl_munmap_safe(m->slots, m->cap * sizeof(ovl_hl_slot_t));
    m->slots = ns;
    m->cap   = ncap;
    return 0;
}

static const char *ovl_hl_find_uphl(const ovl_hl_map_t *m, const char *bname, size_t blen) {
    if (!m->slots || m->cap == 0U) {
        return NULL;
    }
    uint64_t h = ovl_fnv1a(bname, blen);
    size_t mask = m->cap - 1U;
    size_t idx = (size_t)(h & (uint64_t)mask);
    for (size_t step = 0U; step < m->cap; step++) {
        const ovl_hl_slot_t *s = &m->slots[(idx + step) & mask];
        if (!s->used) {
            return NULL;
        }
        if (s->kind == 1U && s->hash == h &&
            u_strcmp(m->arena + s->key_off, bname) == 0) {
            return m->arena + s->val_off;
        }
    }
    return NULL;
}

static void ovl_hl_put_uphl(ovl_hl_map_t *m, const char *bname, size_t blen,
                            const char *tar_path, size_t tlen) {
    if ((m->count + 1U) * 10U >= m->cap * 7U) {
        if (ovl_hl_map_grow(m) < 0) {
            return;
        }
    }
    uint32_t koff = ovl_hl_arena_dup(m, bname, blen);
    uint32_t voff = ovl_hl_arena_dup(m, tar_path, tlen);
    if (koff == ~0U || voff == ~0U) {
        return;
    }
    uint64_t h = ovl_fnv1a(bname, blen);
    size_t mask = m->cap - 1U;
    size_t idx = (size_t)(h & (uint64_t)mask);
    while (m->slots[idx].used) {
        idx = (idx + 1U) & mask;
    }
    m->slots[idx].used    = 1U;
    m->slots[idx].kind    = 1U;
    m->slots[idx].hash    = h;
    m->slots[idx].dev     = 0ULL;
    m->slots[idx].ino     = 0ULL;
    m->slots[idx].key_off = koff;
    m->slots[idx].val_off = voff;
    m->count++;
}

static const char *ovl_hl_find_ino(const ovl_hl_map_t *m, uint64_t dev, uint64_t ino) {
    if (!m->slots || m->cap == 0U) {
        return NULL;
    }
    uint64_t h = ovl_ino_hash(dev, ino);
    size_t mask = m->cap - 1U;
    size_t idx = (size_t)(h & (uint64_t)mask);
    for (size_t step = 0U; step < m->cap; step++) {
        const ovl_hl_slot_t *s = &m->slots[(idx + step) & mask];
        if (!s->used) {
            return NULL;
        }
        if (s->kind == 2U && s->dev == dev && s->ino == ino) {
            return m->arena + s->val_off;
        }
    }
    return NULL;
}

static void ovl_hl_put_ino(ovl_hl_map_t *m, uint64_t dev, uint64_t ino,
                           const char *tar_path, size_t tlen) {
    if ((m->count + 1U) * 10U >= m->cap * 7U) {
        if (ovl_hl_map_grow(m) < 0) {
            return;
        }
    }
    uint32_t voff = ovl_hl_arena_dup(m, tar_path, tlen);
    if (voff == ~0U) {
        return;
    }
    uint64_t h = ovl_ino_hash(dev, ino);
    size_t mask = m->cap - 1U;
    size_t idx = (size_t)(h & (uint64_t)mask);
    while (m->slots[idx].used) {
        idx = (idx + 1U) & mask;
    }
    m->slots[idx].used    = 1U;
    m->slots[idx].kind    = 2U;
    m->slots[idx].hash    = h;
    m->slots[idx].dev     = dev;
    m->slots[idx].ino     = ino;
    m->slots[idx].key_off = 0U;
    m->slots[idx].val_off = voff;
    m->count++;
}

typedef struct {
    const char            *upper_dir;
    const char           (*lowers)[ULEXEC_MAX_PATH];
    uint32_t               n_lowers;
    const ovl_vown_table_t *vown;
    int                    fake_root;
    uint32_t               host_uid;
    uint32_t               host_gid;
    int                    out_fd;
    int                    err;
    uint8_t               *wbuf;
    size_t                 wpos;
    uint8_t               *copy_buf;
    ovl_hl_map_t           hl_map;
} ovl_tar_ctx_t;

static void tar_flush(ovl_tar_ctx_t *ctx) {
    if (ctx->wpos > 0U && !ctx->err) {
        if (ovl_write_all_fd(ctx->out_fd, ctx->wbuf, ctx->wpos) < 0) {
            ctx->err = 1;
        }
        ctx->wpos = 0U;
    }
}

static void tar_write_bytes(ovl_tar_ctx_t *ctx, const void *src, size_t len) {
    if (ctx->err || len == 0U) {
        return;
    }
    const uint8_t *p = (const uint8_t *)src;
    while (len > 0U) {
        size_t avail = OVL_TAR_BUF_SIZE - ctx->wpos;
        if (avail == 0U) {
            tar_flush(ctx);
            if (ctx->err) {
                return;
            }
            avail = OVL_TAR_BUF_SIZE;
        }
        if (ctx->wpos == 0U && len >= OVL_TAR_BUF_SIZE) {
            if (ovl_write_all_fd(ctx->out_fd, p, len) < 0) {
                ctx->err = 1;
            }
            return;
        }
        size_t chunk = (len < avail) ? len : avail;
        u_memcpy(ctx->wbuf + ctx->wpos, p, chunk);
        ctx->wpos += chunk;
        p         += chunk;
        len       -= chunk;
    }
}

static void tar_write_zeros(ovl_tar_ctx_t *ctx, size_t n) {
    static const uint8_t zblk[512];
    while (n > 0U && !ctx->err) {
        size_t chunk = (n < sizeof(zblk)) ? n : sizeof(zblk);
        tar_write_bytes(ctx, zblk, chunk);
        n -= chunk;
    }
}

static void tar_fmt_octal(char *dst, size_t width, uint64_t val) {
    /* Writes width-1 octal digits zero-padded, followed by NUL terminator. */
    dst[width - 1U] = '\0';
    for (size_t i = width - 1U; i > 0U; i--) {
        dst[i - 1U] = (char)('0' + (val & 7ULL));
        val >>= 3;
    }
}

static size_t tar_build_pax_record(char *out, size_t cap, const char *key, const char *val) {
    size_t klen = u_strlen(key);
    size_t vlen = u_strlen(val);
    /* body = " <key>=<val>\n" */
    size_t body_len = 1U + klen + 1U + vlen + 1U;
    size_t total = body_len + 1U;
    char lstr[24];
    for (int iter = 0; iter < 4; iter++) {
        u_fmt_u64((uint64_t)total, lstr, sizeof(lstr));
        size_t dlen = u_strlen(lstr);
        if (dlen + body_len == total) {
            break;
        }
        total = dlen + body_len;
    }
    if (total > cap) {
        return 0U;
    }
    u_fmt_u64((uint64_t)total, lstr, sizeof(lstr));
    size_t dlen = u_strlen(lstr);
    size_t pos = 0U;
    u_memcpy(out + pos, lstr, dlen);
    pos += dlen;
    out[pos++] = ' ';
    u_memcpy(out + pos, key, klen);
    pos += klen;
    out[pos++] = '=';
    u_memcpy(out + pos, val, vlen);
    pos += vlen;
    out[pos++] = '\n';
    return pos;
}

static void tar_build_ustar_hdr(
    uint8_t    hdr[512],
    const char *name,
    uint32_t    mode,
    uint32_t    uid,
    uint32_t    gid,
    uint64_t    size,
    uint64_t    mtime,
    char        typeflag,
    const char *linkname,
    uint32_t    devmajor,
    uint32_t    devminor
) {
    u_memset(hdr, 0, 512U);
    size_t nlen = u_strlen(name);
    if (nlen > 100U) {
        nlen = 100U;
    }
    u_memcpy(hdr + 0, name, nlen);
    tar_fmt_octal((char *)(hdr + 100), 8U, (uint64_t)(mode & 07777U));
    tar_fmt_octal((char *)(hdr + 108), 8U, (uint64_t)(uid & 07777777U));
    tar_fmt_octal((char *)(hdr + 116), 8U, (uint64_t)(gid & 07777777U));
    tar_fmt_octal((char *)(hdr + 124), 12U, size & 077777777777ULL);
    tar_fmt_octal((char *)(hdr + 136), 12U, mtime & 077777777777ULL);
    u_memset(hdr + 148, ' ', 8U);
    hdr[156] = (uint8_t)typeflag;
    if (linkname && linkname[0] != '\0') {
        size_t llen = u_strlen(linkname);
        if (llen > 100U) {
            llen = 100U;
        }
        u_memcpy(hdr + 157, linkname, llen);
    }
    u_memcpy(hdr + 257, "ustar", 6U); /* includes NUL */
    hdr[263] = '0';
    hdr[264] = '0';
    if (typeflag == '3' || typeflag == '4') {
        tar_fmt_octal((char *)(hdr + 329), 8U, (uint64_t)(devmajor & 07777777U));
        tar_fmt_octal((char *)(hdr + 337), 8U, (uint64_t)(devminor & 07777777U));
    }
    uint32_t chksum = 0U;
    for (size_t i = 0U; i < 512U; i++) {
        chksum += (uint32_t)hdr[i];
    }
    tar_fmt_octal((char *)(hdr + 148), 7U, (uint64_t)(chksum & 0777777U));
    hdr[155] = ' ';
}

static void tar_emit_header(
    ovl_tar_ctx_t *ctx,
    const char    *tar_name,
    uint32_t       mode,
    uint32_t       uid,
    uint32_t       gid,
    uint64_t       size,
    uint64_t       mtime,
    char           typeflag,
    const char    *linkname,
    uint32_t       devmajor,
    uint32_t       devminor
) {
    size_t nlen = u_strlen(tar_name);
    size_t llen = (linkname && linkname[0] != '\0') ? u_strlen(linkname) : 0U;
    int need_pax = (nlen > 100U || llen > 100U ||
                    uid > 07777777U || gid > 07777777U ||
                    size > 077777777777ULL) ? 1 : 0;
    if (need_pax) {
        /* Allocate temporary PAX payload buffer on stack (9 KiB max covers 2x 4 KiB paths + ids). */
        char pax_buf[8704];
        size_t ppos = 0U;
        if (nlen > 100U) {
            ppos += tar_build_pax_record(pax_buf + ppos, sizeof(pax_buf) - ppos, "path", tar_name);
        }
        if (llen > 100U) {
            ppos += tar_build_pax_record(pax_buf + ppos, sizeof(pax_buf) - ppos, "linkpath", linkname);
        }
        if (uid > 07777777U) {
            char nb[24];
            u_fmt_u64((uint64_t)uid, nb, sizeof(nb));
            ppos += tar_build_pax_record(pax_buf + ppos, sizeof(pax_buf) - ppos, "uid", nb);
        }
        if (gid > 07777777U) {
            char nb[24];
            u_fmt_u64((uint64_t)gid, nb, sizeof(nb));
            ppos += tar_build_pax_record(pax_buf + ppos, sizeof(pax_buf) - ppos, "gid", nb);
        }
        if (size > 077777777777ULL) {
            char nb[24];
            u_fmt_u64(size, nb, sizeof(nb));
            ppos += tar_build_pax_record(pax_buf + ppos, sizeof(pax_buf) - ppos, "size", nb);
        }
        if (ppos > 0U) {
            char pax_name[100];
            u_memcpy(pax_name, "PaxHeaders/", 11U);
            const char *tail = (nlen > 80U) ? (tar_name + nlen - 80U) : tar_name;
            size_t tlen = u_strlen(tail);
            if (tlen > 80U) {
                tlen = 80U;
            }
            u_memcpy(pax_name + 11U, tail, tlen);
            pax_name[11U + tlen] = '\0';

            uint8_t phdr[512];
            tar_build_ustar_hdr(phdr, pax_name, 0644U, 0U, 0U, (uint64_t)ppos,
                                mtime, 'x', NULL, 0U, 0U);
            tar_write_bytes(ctx, phdr, 512U);
            tar_write_bytes(ctx, pax_buf, ppos);
            size_t rem = ppos & 511U;
            if (rem != 0U) {
                tar_write_zeros(ctx, 512U - rem);
            }
        }
    }

    uint8_t hdr[512];
    tar_build_ustar_hdr(hdr, tar_name, mode, uid, gid,
                        (size > 077777777777ULL) ? 0ULL : size,
                        mtime, typeflag, linkname, devmajor, devminor);
    tar_write_bytes(ctx, hdr, 512U);
}

static void tar_resolve_vown(
    const ovl_tar_ctx_t *ctx,
    const struct u_stat *st,
    uint32_t            *out_uid,
    uint32_t            *out_gid,
    uint32_t            *out_mode
) {
    uint32_t uid  = (ctx->fake_root && st->st_uid == ctx->host_uid) ? 0U : st->st_uid;
    uint32_t gid  = (ctx->fake_root && st->st_gid == ctx->host_gid) ? 0U : st->st_gid;
    uint32_t mode = st->st_mode & 07777U;
    if (ctx->vown && ctx->vown->magic == OVL_VOWN_MAGIC &&
        ctx->vown->count != 0U && st->st_ino != 0ULL) {
        uint32_t idx = ovl_vown_hash(st->st_dev, st->st_ino);
        for (uint32_t step = 0U; step < OVL_VOWN_SLOTS; step++) {
            const ovl_vown_slot_t *s =
                &ctx->vown->slots[(idx + step) & (OVL_VOWN_SLOTS - 1U)];
            if (s->ino == 0ULL && s->dev == 0ULL) {
                break;
            }
            if (s->dev == st->st_dev && s->ino == st->st_ino) {
                uid = s->uid;
                gid = s->gid;
                if (s->flags & OVL_VOWN_F_SUID) {
                    mode |= 04000U;
                }
                if (s->flags & OVL_VOWN_F_SGID) {
                    mode |= 02000U;
                }
                break;
            }
        }
    }
    *out_uid  = uid;
    *out_gid  = gid;
    *out_mode = mode;
}

static void tar_emit_reg_file(
    ovl_tar_ctx_t       *ctx,
    const char          *tar_name,
    const char          *host_path,
    const struct u_stat *st
) {
    uint32_t uid = 0U, gid = 0U, mode = 0U;
    tar_resolve_vown(ctx, st, &uid, &gid, &mode);
    uint64_t fsize = (st->st_size > 0) ? (uint64_t)st->st_size : 0ULL;
    uint64_t mtime = (st->st_mtime > 0) ? (uint64_t)st->st_mtime : 0ULL;

    int restored = 0;
    uint32_t orig_mode = st->st_mode & 07777U;
    long fd = -1;
    if (fsize > 0ULL) {
        fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                         U_O_RDONLY | U_O_NOFOLLOW | U_O_CLOEXEC, 0, 0, 0);
        if (fd == -U_EACCES || fd == -U_EPERM) {
            if (raw_syscall(U_NR_fchmodat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                            (long)(orig_mode | 0400U), 0, 0, 0) == 0) {
                restored = 1;
                fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                                 U_O_RDONLY | U_O_NOFOLLOW | U_O_CLOEXEC, 0, 0, 0);
            }
        }
        if (fd < 0) {
            if (restored) {
                raw_syscall(U_NR_fchmodat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                            (long)orig_mode, 0, 0, 0);
            }
            ctx->err = 1;
            return;
        }
    }

    tar_emit_header(ctx, tar_name, mode, uid, gid, fsize, mtime, '0', NULL, 0U, 0U);
    uint64_t rem = fsize;
    while (rem > 0ULL && !ctx->err) {
        size_t want = (rem < (uint64_t)OVL_COPY_BUF_SIZE)
                          ? (size_t)rem : OVL_COPY_BUF_SIZE;
        long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)ctx->copy_buf,
                              (long)want, 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            /* File shrank concurrently: zero-fill remainder to keep tar framing valid. */
            tar_write_zeros(ctx, (size_t)(rem < 0xffffffffULL ? rem : 0xffffffffULL));
            rem = 0ULL;
            break;
        }
        tar_write_bytes(ctx, ctx->copy_buf, (size_t)nr);
        rem -= (uint64_t)nr;
    }
    if (fsize > 0ULL) {
        size_t pad = (size_t)(fsize & 511ULL);
        if (pad != 0U) {
            tar_write_zeros(ctx, 512U - pad);
        }
    }
    if (fd >= 0) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    }
    if (restored) {
        raw_syscall(U_NR_fchmodat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                    (long)orig_mode, 0, 0, 0);
    }
}

static int tar_find_uphl_backing(
    const ovl_tar_ctx_t *ctx,
    const char          *backing_name,
    char                *out_hp,
    size_t               cap,
    struct u_stat       *out_st
) {
    char store_sub[300];
    if (ovl_join_path(".uphl_store", backing_name, store_sub, sizeof(store_sub)) < 0) {
        return -1;
    }
    if (ovl_join_path(ctx->upper_dir, store_sub, out_hp, cap) == 0 &&
        raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)out_hp,
                    (long)(uintptr_t)out_st, U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
        return 0;
    }
    for (uint32_t li = 0U; li < ctx->n_lowers; li++) {
        if (ovl_join_path(ctx->lowers[li], store_sub, out_hp, cap) == 0 &&
            raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)out_hp,
                        (long)(uintptr_t)out_st, U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
            return 0;
        }
    }
    return -1;
}

static void ovl_tar_walk(ovl_tar_ctx_t *ctx, const char *rel_dir, int depth) {
    if (depth > OVL_DIFF_MAX_DEPTH || ctx->err) {
        return;
    }
    char dir_hp[OVL_PATH_CAP];
    if (rel_dir[0] == '\0') {
        if (u_strlen(ctx->upper_dir) + 1U > sizeof(dir_hp)) {
            return;
        }
        u_strcpy_safe(dir_hp, sizeof(dir_hp), ctx->upper_dir);
    } else {
        if (ovl_join_path(ctx->upper_dir, rel_dir, dir_hp, sizeof(dir_hp)) < 0) {
            return;
        }
    }

    ovl_dir_list_t dl;
    if (ovl_dir_list_read(dir_hp, &dl) < 0) {
        return;
    }

    char child_rel[OVL_PATH_CAP];
    char child_hp[OVL_PATH_CAP];
    for (size_t i = 0U; i < dl.count && !ctx->err; i++) {
        const char *name = dl.str_buf + dl.offs[i];
        if (ovl_is_excluded_name(rel_dir, name)) {
            continue;
        }
        if (rel_dir[0] == '\0') {
            if (u_strlen(name) + 1U > sizeof(child_rel)) {
                continue;
            }
            u_strcpy_safe(child_rel, sizeof(child_rel), name);
        } else {
            if (ovl_join_path(rel_dir, name, child_rel, sizeof(child_rel)) < 0) {
                continue;
            }
        }
        if (ovl_join_path(dir_hp, name, child_hp, sizeof(child_hp)) < 0) {
            continue;
        }

        struct u_stat st;
        if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)child_hp,
                        (long)(uintptr_t)&st, U_AT_SYMLINK_NOFOLLOW, 0, 0) < 0) {
            continue;
        }
        uint64_t mtime = (st.st_mtime > 0) ? (uint64_t)st.st_mtime : 0ULL;

        /* Whiteouts & opaque directory markers are preserved verbatim as 0-byte OCI files. */
        if (u_strcmp(name, ".wh..wh..opq") == 0 ||
            (u_strncmp(name, ".wh.", 4U) == 0 && name[4] != '\0')) {
            tar_emit_header(ctx, child_rel, 0644U, 0U, 0U, 0ULL, mtime, '0', NULL, 0U, 0U);
            continue;
        }

        uint32_t ftype = st.st_mode & U_S_IFMT;
        if (ftype == U_S_IFDIR) {
            uint32_t uid = 0U, gid = 0U, mode = 0U;
            tar_resolve_vown(ctx, &st, &uid, &gid, &mode);
            size_t rlen = u_strlen(child_rel);
            if (rlen + 2U <= sizeof(child_rel)) {
                child_rel[rlen]     = '/';
                child_rel[rlen + 1U] = '\0';
                tar_emit_header(ctx, child_rel, mode, uid, gid, 0ULL, mtime, '5', NULL, 0U, 0U);
                child_rel[rlen] = '\0';
            }
            ovl_tar_walk(ctx, child_rel, depth + 1);
            continue;
        }

        if (ftype == U_S_IFLNK) {
            char target[OVL_PATH_CAP];
            long tlen = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)child_hp,
                                    (long)(uintptr_t)target, (long)(sizeof(target) - 1U), 0, 0);
            if (tlen < 0) {
                continue;
            }
            target[tlen] = '\0';

            /* Translate /.uphl_store/.uphl_<16hex> link2symlink hardlinks back to
             * real regular file (1st occurrence) + POSIX tar hardlink '1' (2nd+). */
            if (tlen > 13 && u_memcmp(target, "/.uphl_store/", 13U) == 0 &&
                u_strncmp(target + 13, ".uphl_", 6U) == 0) {
                const char *bname = target + 13;
                size_t blen = (size_t)tlen - 13U;
                const char *first = ovl_hl_find_uphl(&ctx->hl_map, bname, blen);
                if (first != NULL) {
                    tar_emit_header(ctx, child_rel, 0644U, 0U, 0U, 0ULL, mtime,
                                    '1', first, 0U, 0U);
                } else {
                    char back_hp[OVL_PATH_CAP];
                    struct u_stat bst;
                    if (tar_find_uphl_backing(ctx, bname, back_hp, sizeof(back_hp), &bst) == 0) {
                        tar_emit_reg_file(ctx, child_rel, back_hp, &bst);
                        ovl_hl_put_uphl(&ctx->hl_map, bname, blen,
                                        child_rel, u_strlen(child_rel));
                    }
                }
                continue;
            }

            /* Skip uProot AF_UNIX shadow socket symlinks (<sock_dir>/<16hex>.sock)
             * just like native S_ISSOCK entries per GNU tar / OCI layer spec. */
            if (vnet_is_shadow_target(target)) {
                continue;
            }

            uint32_t uid = 0U, gid = 0U, mode = 0U;
            tar_resolve_vown(ctx, &st, &uid, &gid, &mode);
            tar_emit_header(ctx, child_rel, 0777U, uid, gid, 0ULL, mtime,
                            '2', target, 0U, 0U);
            continue;
        }

        if (ftype == U_S_IFREG) {
            if (st.st_nlink > 1U) {
                const char *first = ovl_hl_find_ino(&ctx->hl_map, st.st_dev, st.st_ino);
                if (first != NULL) {
                    tar_emit_header(ctx, child_rel, 0644U, 0U, 0U, 0ULL, mtime,
                                    '1', first, 0U, 0U);
                    continue;
                }
            }
            tar_emit_reg_file(ctx, child_rel, child_hp, &st);
            if (st.st_nlink > 1U) {
                ovl_hl_put_ino(&ctx->hl_map, st.st_dev, st.st_ino,
                               child_rel, u_strlen(child_rel));
            }
            continue;
        }

        if (ftype == U_S_IFIFO) {
            uint32_t uid = 0U, gid = 0U, mode = 0U;
            tar_resolve_vown(ctx, &st, &uid, &gid, &mode);
            tar_emit_header(ctx, child_rel, mode, uid, gid, 0ULL, mtime, '6', NULL, 0U, 0U);
            continue;
        }

        if (ftype == U_S_IFCHR || ftype == U_S_IFBLK) {
            uint32_t uid = 0U, gid = 0U, mode = 0U;
            tar_resolve_vown(ctx, &st, &uid, &gid, &mode);
            tar_emit_header(ctx, child_rel, mode, uid, gid, 0ULL, mtime,
                            (ftype == U_S_IFCHR) ? '3' : '4', NULL,
                            u_dev_major(st.st_rdev), u_dev_minor(st.st_rdev));
            continue;
        }

        /* U_S_IFSOCK: silently skipped per POSIX / GNU tar / OCI layer convention. */
    }

    ovl_dir_list_free(&dl, dir_hp);
}

static const ovl_vown_table_t *ovl_map_vown_file(const char *path) {
    if (!path || path[0] != '/') {
        return NULL;
    }
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDONLY | U_O_NOFOLLOW | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return NULL;
    }
    struct u_stat st;
    const ovl_vown_table_t *tbl = NULL;
    if (raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)&st, 0, 0, 0, 0) == 0 &&
        (uint64_t)st.st_size >= (uint64_t)sizeof(ovl_vown_table_t)) {
        long mr = u_sys_mmap(0, sizeof(ovl_vown_table_t), U_PROT_READ,
                             U_MAP_PRIVATE, fd, 0);
        if ((uintptr_t)mr < (uintptr_t)(-4095L)) {
            const ovl_vown_table_t *cand = (const ovl_vown_table_t *)(uintptr_t)mr;
            if (cand->magic == OVL_VOWN_MAGIC) {
                tbl = cand;
            } else {
                ovl_munmap_safe((void *)(uintptr_t)mr, sizeof(ovl_vown_table_t));
            }
        }
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    return tbl;
}

int ovl_export_diff_tar(
    const char *upper_dir,
    const char  lowers[][ULEXEC_MAX_PATH],
    uint32_t    n_lowers,
    const char *out_tar_path,
    const char *vown_fallback_path,
    int         fake_root
) {
    if (!upper_dir || upper_dir[0] != '/' || !out_tar_path || out_tar_path[0] == '\0') {
        return -1;
    }

    int is_stdout = (out_tar_path[0] == '-' && out_tar_path[1] == '\0') ? 1 : 0;
    long fd = is_stdout
                  ? 1L
                  : raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)out_tar_path,
                                U_O_WRONLY | U_O_CREAT | U_O_TRUNC | U_O_CLOEXEC,
                                0644, 0, 0);
    if (fd < 0) {
        return -1;
    }

    ovl_tar_ctx_t ctx;
    u_memset(&ctx, 0, sizeof(ctx));
    ctx.upper_dir = upper_dir;
    ctx.lowers    = lowers;
    ctx.n_lowers  = n_lowers;
    ctx.fake_root = fake_root;
    ctx.host_uid  = (uint32_t)raw_syscall(U_NR_getuid, 0, 0, 0, 0, 0, 0);
    ctx.host_gid  = (uint32_t)raw_syscall(U_NR_getgid, 0, 0, 0, 0, 0, 0);
    ctx.out_fd    = (int)fd;
    ctx.wbuf      = (uint8_t *)ovl_mmap_anon(OVL_TAR_BUF_SIZE);
    ctx.copy_buf  = (uint8_t *)ovl_mmap_anon(OVL_COPY_BUF_SIZE);
    if (!ctx.wbuf || !ctx.copy_buf || ovl_hl_map_init(&ctx.hl_map) < 0) {
        ovl_munmap_safe(ctx.wbuf, OVL_TAR_BUF_SIZE);
        ovl_munmap_safe(ctx.copy_buf, OVL_COPY_BUF_SIZE);
        ovl_hl_map_free(&ctx.hl_map);
        if (!is_stdout) {
            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        }
        return -1;
    }

    /* Prefer persistent <upper>/.uproot_vown.bin, fallback to <shm_dir>/.vown.bin. */
    char vown_up[OVL_PATH_CAP];
    if (ovl_join_path(upper_dir, ".uproot_vown.bin", vown_up, sizeof(vown_up)) == 0) {
        ctx.vown = ovl_map_vown_file(vown_up);
    }
    if (!ctx.vown && vown_fallback_path && vown_fallback_path[0] == '/') {
        ctx.vown = ovl_map_vown_file(vown_fallback_path);
    }

    ovl_tar_walk(&ctx, "", 0);
    tar_write_zeros(&ctx, 1024U); /* End-of-archive 2x512 zero blocks */
    tar_flush(&ctx);

    int rc = ctx.err ? -1 : 0;
    if (ctx.vown) {
        ovl_munmap_safe((void *)(uintptr_t)ctx.vown, sizeof(ovl_vown_table_t));
    }
    ovl_hl_map_free(&ctx.hl_map);
    ovl_munmap_safe(ctx.wbuf, OVL_TAR_BUF_SIZE);
    ovl_munmap_safe(ctx.copy_buf, OVL_COPY_BUF_SIZE);
    if (!is_stdout) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    }
    return rc;
}
