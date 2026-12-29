/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/* =========================================================================
 * util.c - Freestanding Runtime State, Lock-Free Scratch Pool & Helpers
 *
 * Compiled with -nostdlib -ffreestanding -fno-builtin. Zero libc calls.
 * All helpers are async-signal-safe and tiny-stack-safe for SIGSYS usage.
 * ========================================================================= */

#include "ulexec.h"

/* Global runtime state (zero-initialized in .bss). */
ulexec_state_t g_state;
int            g_init_pid = 0;

/* Lock-free scratch pool for async-signal-safe SIGSYS path handling. */
static ulexec_scratch_t g_scratch_pool[ULEXEC_SCRATCH_SLOTS] __attribute__((aligned(8)));

uint32_t u_atomic_inc_u32(volatile uint32_t *ptr) {
    return u_atomic_add32_acqrel(ptr, 1U) + 1U;
}

void u_mask_async_signals(uint64_t *saved_mask) {
    /* Block all async signals while preserving synchronous fault/trap signals
     * (SIGILL=4, SIGTRAP=5, SIGBUS=7, SIGFPE=8, SIGSEGV=11, SIGSYS=31). */
    uint64_t block = ~(
        (1ULL << (4 - 1))  |
        (1ULL << (5 - 1))  |
        (1ULL << (7 - 1))  |
        (1ULL << (8 - 1))  |
        (1ULL << (11 - 1)) |
        (1ULL << (U_SIGSYS_NUM - 1))
    );
    uint64_t prev  = 0ULL;
    raw_syscall(U_NR_rt_sigprocmask, U_SIG_SETMASK,
                (long)(uintptr_t)&block,
                (long)(uintptr_t)(saved_mask ? saved_mask : &prev), 8, 0, 0);
}

void u_restore_signals(uint64_t saved_mask) {
    raw_syscall(U_NR_rt_sigprocmask, U_SIG_SETMASK,
                (long)(uintptr_t)&saved_mask, 0, 8, 0, 0);
}

void u_pid_spin_lock_sig(volatile uint32_t *lock, uint64_t *saved_mask) {
    u_mask_async_signals(saved_mask);
    uint32_t my_pid = u_host_pid();
    for (uint32_t spin = 0; ; spin++) {
        uint32_t cur = u_atomic_cas32(lock, 0U, my_pid);
        if (cur == 0U) {
            return;
        }
        /* Fork safety: steal stale lock held by parent PID before fork().
         * When clone(CLONE_VM|!CLONE_THREAD) (e.g. libasan StopTheWorld) shares
         * .bss across distinct PIDs, wait briefly for an active holder and only
         * steal if the owner PID is dead (-ESRCH) or after a bounded timeout
         * (preserving COW fork safety if fork() later inherits clone_vm_shared). */
        if (cur != my_pid) {
            if (u_atomic_load32_acq(&g_state.clone_vm_shared) == 0U &&
                u_atomic_load32_acq(&g_state.vfork_active) == 0U) {
                if (u_atomic_cas32(lock, cur, my_pid) == cur) {
                    return;
                }
                continue;
            }
            if (spin < 64U) {
                if ((spin & 7U) == 7U) {
                    raw_syscall(U_NR_sched_yield, 0, 0, 0, 0, 0, 0);
                } else {
                    u_cpu_yield();
                }
                continue;
            }
            long kr = raw_syscall(U_NR_kill, (long)cur, 0, 0, 0, 0, 0);
            if (kr == -U_ESRCH || spin >= 512U) {
                if (u_atomic_cas32(lock, cur, my_pid) == cur) {
                    return;
                }
                continue;
            }
            u_timespec_t ts;
            ts.tv_sec  = 0;
            ts.tv_nsec = 100000L; /* 100 us */
            raw_syscall(U_NR_nanosleep, (long)(uintptr_t)&ts, 0, 0, 0, 0, 0);
            continue;
        }
        if ((spin & 63U) == 63U) {
            raw_syscall(U_NR_sched_yield, 0, 0, 0, 0, 0, 0);
        } else {
            u_cpu_yield();
        }
    }
}

void u_pid_spin_unlock_sig(volatile uint32_t *lock, uint64_t saved_mask) {
    u_atomic_store32_rel(lock, 0U);
    u_restore_signals(saved_mask);
}

void u_shared_futex_lock(volatile uint64_t *lock_owner, uint64_t *saved_mask) {
    u_mask_async_signals(saved_mask);
    uint32_t my_tid = u_host_tid();
    uint32_t my_pid = u_host_pid();
    uint64_t mine   = ((uint64_t)my_pid << 32) | (uint64_t)my_tid;

    for (uint32_t spin = 0; ; spin++) {
        uint64_t cur = u_atomic_cas64(lock_owner, 0ULL, mine);
        if (cur == 0ULL) {
            return;
        }
        uint32_t h_tid = (uint32_t)(cur & 0xffffffffULL);
        uint32_t h_pid = (uint32_t)(cur >> 32);
        if (h_tid == 0U) {
            continue;
        }
        if (spin < 256U) {
            u_cpu_yield();
            continue;
        }
        if (h_pid != 0U) {
            long tr = raw_syscall(U_NR_tgkill, (long)h_pid, (long)h_tid, 0, 0, 0, 0);
            if (tr == -U_ESRCH || tr == -U_EPERM) {
                if (u_atomic_cas64(lock_owner, cur, mine) == cur) {
                    return;
                }
                continue;
            }
        }
        u_timespec_t wts = {0, 2000000L}; /* 2 ms */
        long fr = raw_syscall(U_NR_futex, (long)(uintptr_t)(volatile uint32_t *)lock_owner,
                              U_FUTEX_WAIT, (long)h_tid, (long)(uintptr_t)&wts, 0, 0);
        if (fr == -U_ENOSYS) {
            raw_syscall(U_NR_nanosleep, (long)(uintptr_t)&wts, 0, 0, 0, 0, 0);
        }
    }
}

void u_shared_futex_unlock(volatile uint64_t *lock_owner, uint64_t saved_mask) {
    u_atomic_store64_rel(lock_owner, 0ULL);
    raw_syscall(U_NR_futex, (long)(uintptr_t)(volatile uint32_t *)lock_owner,
                U_FUTEX_WAKE, 1, 0, 0, 0);
    u_restore_signals(saved_mask);
}

ulexec_scratch_t *ulexec_acquire_scratch(void) {
    unsigned int spins = 0;
    for (;;) {
        for (size_t i = 0; i < ULEXEC_SCRATCH_SLOTS; i++) {
            if (u_atomic_xchg_acq(&g_scratch_pool[i].in_use, 1) == 0) {
                if (u_atomic_load32_acq(&g_state.vfork_active) != 0U) {
                    u_atomic_store32_rel(&g_scratch_pool[i].owner_pid, u_host_pid());
                } else {
                    g_scratch_pool[i].owner_pid = 0U;
                }
                return &g_scratch_pool[i];
            }
        }
        spins++;
        if ((spins & 15U) == 0U) {
            raw_syscall(U_NR_sched_yield, 0, 0, 0, 0, 0, 0);
        } else {
            u_cpu_yield();
        }
    }
}

void ulexec_release_scratch(ulexec_scratch_t *s) {
    if (s != NULL) {
        s->owner_pid = 0U;
        u_atomic_store_rel(&s->in_use, 0);
    }
}

void ulexec_reap_scratch_for_pid(uint32_t pid) {
    if (pid == 0U) {
        return;
    }
    for (size_t i = 0; i < ULEXEC_SCRATCH_SLOTS; i++) {
        if (g_scratch_pool[i].in_use != 0 &&
            u_atomic_load32_acq(&g_scratch_pool[i].owner_pid) == pid) {
            u_atomic_store32_rel(&g_scratch_pool[i].owner_pid, 0U);
            u_atomic_store_rel(&g_scratch_pool[i].in_use, 0);
        }
    }
}

/* =========================================================================
 * String & Memory Primitives
 * ========================================================================= */

size_t u_strlen(const char *s) {
    if (s == NULL) {
        return 0;
    }
    const char *p = s;
    while (*p != '\0') {
        p++;
    }
    return (size_t)(p - s);
}

int u_strcmp(const char *a, const char *b) {
    const unsigned char *pa = (const unsigned char *)a;
    const unsigned char *pb = (const unsigned char *)b;
    while (*pa != '\0' && *pa == *pb) {
        pa++;
        pb++;
    }
    return (int)*pa - (int)*pb;
}

int u_strncmp(const char *a, const char *b, size_t n) {
    const unsigned char *pa = (const unsigned char *)a;
    const unsigned char *pb = (const unsigned char *)b;
    for (size_t i = 0; i < n; i++) {
        if (pa[i] != pb[i]) {
            return (int)pa[i] - (int)pb[i];
        }
        if (pa[i] == '\0') {
            return 0;
        }
    }
    return 0;
}

void *u_memcpy(void *dst, const void *src, size_t n) {
    unsigned char       *d = (unsigned char *)dst;
    const unsigned char *s = (const unsigned char *)src;
    for (size_t i = 0; i < n; i++) {
        d[i] = s[i];
    }
    return dst;
}

void *u_memmove(void *dst, const void *src, size_t n) {
    unsigned char       *d = (unsigned char *)dst;
    const unsigned char *s = (const unsigned char *)src;
    uintptr_t            du = (uintptr_t)d;
    uintptr_t            su = (uintptr_t)s;

    if (du == su || n == 0) {
        return dst;
    }
    if (du < su) {
        for (size_t i = 0; i < n; i++) {
            d[i] = s[i];
        }
    } else {
        for (size_t i = n; i > 0; i--) {
            d[i - 1] = s[i - 1];
        }
    }
    return dst;
}

void *u_memset(void *dst, int c, size_t n) {
    unsigned char *d = (unsigned char *)dst;
    unsigned char  v = (unsigned char)c;
    for (size_t i = 0; i < n; i++) {
        d[i] = v;
    }
    return dst;
}

int u_memcmp(const void *a, const void *b, size_t n) {
    const unsigned char *pa = (const unsigned char *)a;
    const unsigned char *pb = (const unsigned char *)b;
    for (size_t i = 0; i < n; i++) {
        if (pa[i] != pb[i]) {
            return (int)pa[i] - (int)pb[i];
        }
    }
    return 0;
}

char *u_strcpy_safe(char *dst, size_t dst_sz, const char *src) {
    if (dst == NULL || dst_sz == 0) {
        return dst;
    }
    if (src == NULL) {
        dst[0] = '\0';
        return dst;
    }
    size_t i = 0;
    while (i + 1 < dst_sz && src[i] != '\0') {
        dst[i] = src[i];
        i++;
    }
    dst[i] = '\0';
    return dst;
}

/* =========================================================================
 * Integer Parsing & Formatting
 * ========================================================================= */

int u_parse_int(const char *s, int *out) {
    if (s == NULL || out == NULL || *s == '\0') {
        return -U_EINVAL;
    }

    int neg = 0;
    if (*s == '-') {
        neg = 1;
        s++;
    } else if (*s == '+') {
        s++;
    }

    if (*s < '0' || *s > '9') {
        return -U_EINVAL;
    }

    uint64_t limit = neg ? 2147483648ULL : 2147483647ULL;
    uint64_t acc = 0;

    while (*s != '\0') {
        if (*s < '0' || *s > '9') {
            return -U_EINVAL;
        }
        uint64_t digit = (uint64_t)(*s - '0');
        acc = acc * 10ULL + digit;
        if (acc > limit) {
            return -U_ERANGE;
        }
        s++;
    }

    if (neg) {
        if (acc == 2147483648ULL) {
            *out = (-2147483647 - 1);
        } else {
            *out = -(int)acc;
        }
    } else {
        *out = (int)acc;
    }
    return 0;
}

int u_parse_u64(const char *s, uint64_t *out) {
    if (s == NULL || out == NULL || *s == '\0') {
        return -U_EINVAL;
    }
    if (*s == '+') {
        s++;
    }
    if (*s < '0' || *s > '9') {
        return -U_EINVAL;
    }
    uint64_t acc = 0ULL;
    while (*s != '\0') {
        if (*s < '0' || *s > '9') {
            return -U_EINVAL;
        }
        uint64_t digit = (uint64_t)(*s - '0');
        if (acc > (0xffffffffffffffffULL - digit) / 10ULL) {
            return -U_ERANGE;
        }
        acc = acc * 10ULL + digit;
        s++;
    }
    *out = acc;
    return 0;
}

void u_fmt_int(int val, char *buf, size_t buf_sz) {
    if (buf == NULL || buf_sz == 0) {
        return;
    }
    if (buf_sz == 1) {
        buf[0] = '\0';
        return;
    }

    char     tmp[16];
    size_t   tlen = 0;
    int      neg = (val < 0);
    uint32_t mag = neg ? (uint32_t)(-(int64_t)val) : (uint32_t)val;

    if (mag == 0) {
        tmp[tlen++] = '0';
    } else {
        while (mag > 0 && tlen < sizeof(tmp)) {
            tmp[tlen++] = (char)('0' + (mag % 10U));
            mag /= 10U;
        }
    }

    size_t pos = 0;
    if (neg && pos + 1 < buf_sz) {
        buf[pos++] = '-';
    }
    while (tlen > 0 && pos + 1 < buf_sz) {
        buf[pos++] = tmp[--tlen];
    }
    buf[pos] = '\0';
}

void u_fmt_uint(uint32_t val, char *buf, size_t buf_sz) {
    if (buf == NULL || buf_sz == 0) {
        return;
    }
    if (buf_sz == 1) {
        buf[0] = '\0';
        return;
    }

    char   tmp[16];
    size_t tlen = 0;
    if (val == 0U) {
        tmp[tlen++] = '0';
    } else {
        while (val > 0U && tlen < sizeof(tmp)) {
            tmp[tlen++] = (char)('0' + (val % 10U));
            val /= 10U;
        }
    }

    size_t pos = 0;
    while (tlen > 0 && pos + 1 < buf_sz) {
        buf[pos++] = tmp[--tlen];
    }
    buf[pos] = '\0';
}

void u_fmt_u64(uint64_t val, char *buf, size_t buf_sz) {
    if (buf == NULL || buf_sz == 0) {
        return;
    }
    if (buf_sz == 1) {
        buf[0] = '\0';
        return;
    }

    char   tmp[24];
    size_t tlen = 0;
    if (val == 0ULL) {
        tmp[tlen++] = '0';
    } else {
        while (val > 0ULL && tlen < sizeof(tmp)) {
            tmp[tlen++] = (char)('0' + (val % 10ULL));
            val /= 10ULL;
        }
    }

    size_t pos = 0;
    while (tlen > 0 && pos + 1 < buf_sz) {
        buf[pos++] = tmp[--tlen];
    }
    buf[pos] = '\0';
}

/* =========================================================================
 * Low-Level Stderr Logging & Fatal Exit
 * ========================================================================= */

static void write_stderr_all(const char *buf, size_t len) {
    size_t off = 0;
    while (off < len) {
        long r = raw_syscall(U_NR_write, 2, (long)(buf + off), (long)(len - off), 0, 0, 0);
        if (r > 0) {
            off += (size_t)r;
        } else if (r == -U_EINTR) {
            continue;
        } else {
            break;
        }
    }
}

void u_log(const char *msg) {
    if (msg == NULL) {
        return;
    }
    size_t len = u_strlen(msg);
    if (len > 0) {
        write_stderr_all(msg, len);
    }
}

void u_log_hex(const char *prefix, uint64_t val) {
    static const char hex[] = "0123456789abcdef";
    char              line[256];
    char              hbuf[19];

    hbuf[0] = '0';
    hbuf[1] = 'x';
    for (int i = 0; i < 16; i++) {
        hbuf[2 + i] = hex[(val >> ((15 - i) * 4)) & 0xFU];
    }
    hbuf[18] = '\n';

    size_t plen = prefix ? u_strlen(prefix) : 0;
    if (plen + sizeof(hbuf) <= sizeof(line)) {
        if (plen > 0) {
            u_memcpy(line, prefix, plen);
        }
        u_memcpy(line + plen, hbuf, sizeof(hbuf));
        write_stderr_all(line, plen + sizeof(hbuf));
    } else {
        if (plen > 0) {
            write_stderr_all(prefix, plen);
        }
        write_stderr_all(hbuf, sizeof(hbuf));
    }
}

void u_die(const char *msg, int code) {
    if (msg != NULL && msg[0] != '\0') {
        size_t len = u_strlen(msg);
        write_stderr_all(msg, len);
        if (msg[len - 1] != '\n') {
            write_stderr_all("\n", 1);
        }
    }
    raw_syscall(U_NR_exit_group, (long)code, 0, 0, 0, 0, 0);
    for (;;) {
        raw_syscall(U_NR_exit, (long)code, 0, 0, 0, 0, 0);
        u_cpu_trap();
    }
}

/* =========================================================================
 * Compiler-Implicit Standard Memory Symbols (freestanding -O2 requirement)
 * ========================================================================= */

void *memcpy(void *dst, const void *src, size_t n) {
    return u_memcpy(dst, src, n);
}

void *memmove(void *dst, const void *src, size_t n) {
    return u_memmove(dst, src, n);
}

void *memset(void *dst, int c, size_t n) {
    return u_memset(dst, c, n);
}

int memcmp(const void *a, const void *b, size_t n) {
    return u_memcmp(a, b, n);
}

void u_sync_icache(uintptr_t start, uintptr_t end) {
    if (end <= start) {
        return;
    }
#if defined(__aarch64__)
    uint64_t ctr = 0;
    __asm__ volatile("mrs %0, ctr_el0" : "=r"(ctr));
    uint64_t dline = 4ULL << ((ctr >> 16) & 0xFU);
    uint64_t iline = 4ULL << (ctr & 0xFU);
    if (dline == 0ULL) {
        dline = 64ULL;
    }
    if (iline == 0ULL) {
        iline = 64ULL;
    }
    for (uint64_t addr = (uint64_t)start & ~(dline - 1ULL);
         addr < (uint64_t)end; addr += dline) {
        __asm__ volatile("dc cvau, %0" :: "r"(addr) : "memory");
    }
    __asm__ volatile("dsb ish" ::: "memory");
    for (uint64_t addr = (uint64_t)start & ~(iline - 1ULL);
         addr < (uint64_t)end; addr += iline) {
        __asm__ volatile("ic ivau, %0" :: "r"(addr) : "memory");
    }
    __asm__ volatile("dsb ish\n\tisb" ::: "memory");
#elif defined(__arm__)
    raw_syscall(U_ARM_NR_cacheflush, (long)start, (long)end, 0, 0, 0, 0);
#else
    /* x86_64 has coherent I/D caches. */
    (void)start;
    (void)end;
#endif
}

void u_stat_to_statx(const struct u_stat *st, u_statx_t *stx) {
    u_memset(stx, 0, sizeof(*stx));
    stx->stx_mask            = U_STATX_BASIC_STATS;
    stx->stx_blksize         = (uint32_t)st->st_blksize;
    stx->stx_attributes      = 0ULL;
    stx->stx_nlink           = (uint32_t)st->st_nlink;
    stx->stx_uid             = st->st_uid;
    stx->stx_gid             = st->st_gid;
    stx->stx_mode            = (uint16_t)st->st_mode;
    stx->stx_ino             = st->st_ino;
    stx->stx_size            = (uint64_t)st->st_size;
    stx->stx_blocks          = (uint64_t)st->st_blocks;
    stx->stx_attributes_mask = 0ULL;
#if defined(__arm__)
    stx->stx_atime.tv_sec    = (int64_t)(int32_t)st->st_atime;
    stx->stx_mtime.tv_sec    = (int64_t)(int32_t)st->st_mtime;
    stx->stx_ctime.tv_sec    = (int64_t)(int32_t)st->st_ctime;
#else
    stx->stx_atime.tv_sec    = (int64_t)st->st_atime;
    stx->stx_mtime.tv_sec    = (int64_t)st->st_mtime;
    stx->stx_ctime.tv_sec    = (int64_t)st->st_ctime;
#endif
    stx->stx_atime.tv_nsec   = (uint32_t)st->st_atime_nsec;
    stx->stx_mtime.tv_nsec   = (uint32_t)st->st_mtime_nsec;
    stx->stx_ctime.tv_nsec   = (uint32_t)st->st_ctime_nsec;
    stx->stx_rdev_major      = u_dev_major(st->st_rdev);
    stx->stx_rdev_minor      = u_dev_minor(st->st_rdev);
    stx->stx_dev_major       = u_dev_major(st->st_dev);
    stx->stx_dev_minor       = u_dev_minor(st->st_dev);
}

#if defined(__arm__)
void __aeabi_memcpy(void *dst, const void *src, size_t n) { u_memcpy(dst, src, n); }
void __aeabi_memcpy4(void *dst, const void *src, size_t n) { u_memcpy(dst, src, n); }
void __aeabi_memcpy8(void *dst, const void *src, size_t n) { u_memcpy(dst, src, n); }
void __aeabi_memmove(void *dst, const void *src, size_t n) { u_memmove(dst, src, n); }
void __aeabi_memmove4(void *dst, const void *src, size_t n) { u_memmove(dst, src, n); }
void __aeabi_memmove8(void *dst, const void *src, size_t n) { u_memmove(dst, src, n); }
void __aeabi_memset(void *dst, size_t n, int c) { u_memset(dst, c, n); }
void __aeabi_memset4(void *dst, size_t n, int c) { u_memset(dst, c, n); }
void __aeabi_memset8(void *dst, size_t n, int c) { u_memset(dst, c, n); }
void __aeabi_memclr(void *dst, size_t n) { u_memset(dst, 0, n); }
void __aeabi_memclr4(void *dst, size_t n) { u_memset(dst, 0, n); }
void __aeabi_memclr8(void *dst, size_t n) { u_memset(dst, 0, n); }

/* Freestanding ARM EABI 32/64-bit div/mod helpers (no hardware udiv required). */
__attribute__((used))
static void u_divmod64_helper(uint32_t nlo, uint32_t nhi,
                              uint32_t dlo, uint32_t dhi,
                              uint32_t out[4]) {
    uint64_t num = ((uint64_t)nhi << 32) | (uint64_t)nlo;
    uint64_t den = ((uint64_t)dhi << 32) | (uint64_t)dlo;
    uint64_t q = 0;
    uint64_t r = 0;
    if (den != 0) {
        for (int i = 63; i >= 0; i--) {
            r = (r << 1) | ((num >> i) & 1ULL);
            if (r >= den) {
                r -= den;
                q |= (1ULL << i);
            }
        }
    }
    out[0] = (uint32_t)q;
    out[1] = (uint32_t)(q >> 32);
    out[2] = (uint32_t)r;
    out[3] = (uint32_t)(r >> 32);
}

__attribute__((naked)) void __aeabi_uldivmod(void) {
    __asm__ volatile(
        "push {lr}\n\t"
        "sub  sp, sp, #20\n\t"
        "add  r12, sp, #4\n\t"
        "str  r12, [sp]\n\t"
        "bl   u_divmod64_helper\n\t"
        "ldmib sp, {r0, r1, r2, r3}\n\t"
        "add  sp, sp, #20\n\t"
        "pop  {pc}\n\t"
    );
}

__attribute__((used))
static void u_udivmod32_helper(uint32_t num, uint32_t den, uint32_t out[2]) {
    uint32_t q = 0;
    uint32_t r = 0;
    if (den != 0) {
        for (int i = 31; i >= 0; i--) {
            r = (r << 1) | ((num >> i) & 1U);
            if (r >= den) {
                r -= den;
                q |= (1U << i);
            }
        }
    }
    out[0] = q;
    out[1] = r;
}

uint32_t __aeabi_uidiv(uint32_t num, uint32_t den) {
    uint32_t out[2];
    u_udivmod32_helper(num, den, out);
    return out[0];
}

__attribute__((naked)) void __aeabi_uidivmod(void) {
    __asm__ volatile(
        "push {lr}\n\t"
        "sub  sp, sp, #12\n\t"
        "mov  r2, sp\n\t"
        "bl   u_udivmod32_helper\n\t"
        "ldmia sp, {r0, r1}\n\t"
        "add  sp, sp, #12\n\t"
        "pop  {pc}\n\t"
    );
}

int32_t __aeabi_idiv(int32_t num, int32_t den) {
    uint32_t un = (num < 0) ? (uint32_t)(-(int64_t)num) : (uint32_t)num;
    uint32_t ud = (den < 0) ? (uint32_t)(-(int64_t)den) : (uint32_t)den;
    uint32_t out[2];
    u_udivmod32_helper(un, ud, out);
    int neg = ((num < 0) ^ (den < 0));
    return neg ? -(int32_t)out[0] : (int32_t)out[0];
}
#endif
