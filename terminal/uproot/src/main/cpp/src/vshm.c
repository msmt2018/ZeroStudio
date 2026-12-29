/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/* =========================================================================
 * vshm.c - SysV Shared Memory & Semaphore Emulation (Phase 1, P1-07 + Audit v2)
 *
 * Freestanding AArch64/x86_64/ARMv7 (-nostdlib -ffreestanding -fno-builtin).
 * Zero libc calls, zero outline atomics, tiny-stack-safe (< 512B stack frame).
 *
 * - SysV SHM: MAP_SHARED backing files (<shm_dir>/tdshm_<id>.bin) coordinated
 *   by a shared file-backed metadata table (<shm_dir>/.shm_table.bin) with
 *   separate keyed vs IPC_PRIVATE ID spaces, deferred IPC_RMID unlink,
 *   cross-process shm_nattch with dead-PID sweep, and MAP_FIXED_NOREPLACE.
 * - SysV SEM: shared file-backed metadata table (<shm_dir>/.sem_table.bin)
 *   supporting fork()/execve() visibility, real futex-based blocking wait in
 *   semtimedop/semtimedop_time64, and per-PID SEM_UNDO with dead-PID recovery.
 * - Locking: signal-masked (rt_sigprocmask), fork-safe, cross-process atomic
 *   CAS + shared futex locks with dead-holder recovery via tgkill(..., 0).
 * ========================================================================= */

#include "ulexec.h"

/* =========================================================================
 * Multi-Arch Linux SysV IPC ABI Constants & Verified Struct Layouts
 * ========================================================================= */

#define U_IPC_PRIVATE         0L
#define U_IPC_CREAT           01000L
#define U_IPC_EXCL            02000L
#define U_IPC_NOWAIT          04000L
#define U_IPC_RMID            0L
#define U_IPC_SET             1L
#define U_IPC_STAT            2L
#define U_IPC_64              0x100L

#define U_SHM_DEST            01000U
#define U_SHM_RDONLY          010000L
#define U_SHM_RND             020000L
#define U_SHM_REMAP           040000L
#define U_SHM_EXEC            0100000L
#define U_SHM_STAT            13L
#define U_SHM_STAT_ANY        15L

#define U_SEM_UNDO            010000
#define U_GETPID              11L
#define U_GETVAL              12L
#define U_GETALL              13L
#define U_GETNCNT             14L
#define U_GETZCNT             15L
#define U_SETVAL              16L
#define U_SETALL              17L
#define U_SEM_STAT            18L
#define U_SEM_STAT_ANY        20L

#define U_CLOCK_REALTIME      0L
#define U_CLOCK_MONOTONIC     1L

#define U_LOCK_SH             1L
#define U_LOCK_EX             2L
#define U_LOCK_NB             4L
#define U_LOCK_UN             8L

#define VSHM_MAX_SEGS         64
#define VSHM_MAX_ATTACH       64
#define VSHM_MAX_GLOBAL_ATT   256
#define VSHM_MAX_SEMSETS      32
#define VSHM_MAX_NSEMS        64
#define VSHM_MAX_SEMOPS       32
#define VSHM_MAX_UNDOS        256
#define VSHM_MAX_WAITERS      128
#define VSHM_SEMVMX           32767

#define VSHM_SHM_MAGIC        0x53484D34U /* "SHM4" */
#define VSHM_SEM_MAGIC        0x53454D34U /* "SEM4" */

#define VSHM_PRIV_ID_BASE     0x40000001U

typedef struct {
    int64_t tv_sec;
    int64_t tv_nsec;
} u_timespec64_t;

#if defined(__arm__)
/* Linux 32-bit ARM EABI <asm-generic/ipcbuf.h>, <asm-generic/shmbuf.h>, <asm-generic/sembuf.h>. */
typedef struct {
    int32_t  key;            /* offset 0  */
    uint32_t uid;            /* offset 4  */
    uint32_t gid;            /* offset 8  */
    uint32_t cuid;           /* offset 12 */
    uint32_t cgid;           /* offset 16 */
    uint16_t mode;           /* offset 20 */
    uint16_t _pad1;          /* offset 22 */
    uint16_t seq;            /* offset 24 */
    uint16_t _pad2;          /* offset 26 */
    uint32_t _unused1;       /* offset 28 */
    uint32_t _unused2;       /* offset 32 */
} u_ipc64_perm_t;

typedef struct {
    u_ipc64_perm_t shm_perm;       /* offset 0  */
    uint32_t       shm_segsz;      /* offset 36 */
    uint32_t       shm_atime;      /* offset 40 */
    uint32_t       shm_atime_high; /* offset 44 */
    uint32_t       shm_dtime;      /* offset 48 */
    uint32_t       shm_dtime_high; /* offset 52 */
    uint32_t       shm_ctime;      /* offset 56 */
    uint32_t       shm_ctime_high; /* offset 60 */
    int32_t        shm_cpid;       /* offset 64 */
    int32_t        shm_lpid;       /* offset 68 */
    uint32_t       shm_nattch;     /* offset 72 */
    uint32_t       _unused4;       /* offset 76 */
    uint32_t       _unused5;       /* offset 80 */
} u_shmid64_ds_t;

typedef struct {
    u_ipc64_perm_t sem_perm;       /* offset 0  */
    uint32_t       sem_otime;      /* offset 36 */
    uint32_t       sem_otime_high; /* offset 40 */
    uint32_t       sem_ctime;      /* offset 44 */
    uint32_t       sem_ctime_high; /* offset 48 */
    uint32_t       sem_nsems;      /* offset 52 */
    uint32_t       _unused3;       /* offset 56 */
    uint32_t       _unused4;       /* offset 60 */
} u_semid64_ds_t;

_Static_assert(sizeof(u_ipc64_perm_t) == 36, "arm u_ipc64_perm_t size mismatch");
_Static_assert(sizeof(u_shmid64_ds_t) == 84, "arm u_shmid64_ds_t size mismatch");
_Static_assert(offsetof(u_shmid64_ds_t, shm_segsz) == 36, "arm shm_segsz offset");
_Static_assert(offsetof(u_shmid64_ds_t, shm_atime) == 40, "arm shm_atime offset");
_Static_assert(offsetof(u_shmid64_ds_t, shm_atime_high) == 44, "arm shm_atime_high offset");
_Static_assert(offsetof(u_shmid64_ds_t, shm_cpid) == 64, "arm shm_cpid offset");
_Static_assert(offsetof(u_shmid64_ds_t, shm_lpid) == 68, "arm shm_lpid offset");
_Static_assert(offsetof(u_shmid64_ds_t, shm_nattch) == 72, "arm shm_nattch offset");
_Static_assert(sizeof(u_semid64_ds_t) == 64, "arm u_semid64_ds_t size mismatch");
_Static_assert(offsetof(u_semid64_ds_t, sem_otime) == 36, "arm sem_otime offset");
_Static_assert(offsetof(u_semid64_ds_t, sem_ctime) == 44, "arm sem_ctime offset");
_Static_assert(offsetof(u_semid64_ds_t, sem_nsems) == 52, "arm sem_nsems offset");
#else
/* Verified against host AArch64/x86_64 <linux/ipc.h>: sizeof = 48. */
typedef struct {
    int32_t  key;       /* offset 0  */
    uint32_t uid;       /* offset 4  */
    uint32_t gid;       /* offset 8  */
    uint32_t cuid;      /* offset 12 */
    uint32_t cgid;      /* offset 16 */
    uint32_t mode;      /* offset 20 */
    uint16_t seq;       /* offset 24 */
    uint16_t _pad1;     /* offset 26 */
    uint32_t _pad2;     /* offset 28 */
    uint64_t _unused1;  /* offset 32 */
    uint64_t _unused2;  /* offset 40 */
} u_ipc64_perm_t;

/* Verified against host AArch64/x86_64 <linux/shm.h>: sizeof = 112. */
typedef struct {
    u_ipc64_perm_t shm_perm;    /* offset 0   */
    uint64_t       shm_segsz;   /* offset 48  */
    int64_t        shm_atime;   /* offset 56  */
    int64_t        shm_dtime;   /* offset 64  */
    int64_t        shm_ctime;   /* offset 72  */
    int32_t        shm_cpid;    /* offset 80  */
    int32_t        shm_lpid;    /* offset 84  */
    uint64_t       shm_nattch;  /* offset 88  */
    uint64_t       _unused4;    /* offset 96  */
    uint64_t       _unused5;    /* offset 104 */
} u_shmid64_ds_t;

_Static_assert(sizeof(u_ipc64_perm_t) == 48, "u_ipc64_perm_t size mismatch");
_Static_assert(sizeof(u_shmid64_ds_t) == 112, "u_shmid64_ds_t size mismatch");
_Static_assert(offsetof(u_shmid64_ds_t, shm_segsz) == 48, "shm_segsz offset");
_Static_assert(offsetof(u_shmid64_ds_t, shm_cpid) == 80, "shm_cpid offset");
_Static_assert(offsetof(u_shmid64_ds_t, shm_lpid) == 84, "shm_lpid offset");
_Static_assert(offsetof(u_shmid64_ds_t, shm_nattch) == 88, "shm_nattch offset");

#if defined(__x86_64__)
/* Linux x86_64 <asm/sembuf.h>: sizeof = 104, sem_ctime @ 64, sem_nsems @ 80. */
typedef struct {
    u_ipc64_perm_t sem_perm;    /* offset 0  */
    int64_t        sem_otime;   /* offset 48 */
    uint64_t       __unused1;   /* offset 56 */
    int64_t        sem_ctime;   /* offset 64 */
    uint64_t       __unused2;   /* offset 72 */
    uint64_t       sem_nsems;   /* offset 80 */
    uint64_t       __unused3;   /* offset 88 */
    uint64_t       __unused4;   /* offset 96 */
} u_semid64_ds_t;

_Static_assert(sizeof(u_semid64_ds_t) == 104, "x86_64 u_semid64_ds_t size mismatch");
_Static_assert(offsetof(u_semid64_ds_t, sem_otime) == 48, "x86_64 sem_otime offset");
_Static_assert(offsetof(u_semid64_ds_t, sem_ctime) == 64, "x86_64 sem_ctime offset");
_Static_assert(offsetof(u_semid64_ds_t, sem_nsems) == 80, "x86_64 sem_nsems offset");
#else
/* Verified against host AArch64 <asm-generic/sembuf.h>: sizeof = 88. */
typedef struct {
    u_ipc64_perm_t sem_perm;    /* offset 0  */
    int64_t        sem_otime;   /* offset 48 */
    int64_t        sem_ctime;   /* offset 56 */
    uint64_t       sem_nsems;   /* offset 64 */
    uint64_t       _unused3;    /* offset 72 */
    uint64_t       _unused4;    /* offset 80 */
} u_semid64_ds_t;

_Static_assert(sizeof(u_semid64_ds_t) == 88, "aarch64 u_semid64_ds_t size mismatch");
_Static_assert(offsetof(u_semid64_ds_t, sem_ctime) == 56, "aarch64 sem_ctime offset");
_Static_assert(offsetof(u_semid64_ds_t, sem_nsems) == 64, "aarch64 sem_nsems offset");
#endif
#endif

/* Verified against Linux <linux/sem.h>: sizeof = 6 on all arches. */
typedef struct {
    uint16_t sem_num;   /* offset 0 */
    int16_t  sem_op;    /* offset 2 */
    int16_t  sem_flg;   /* offset 4 */
} u_sembuf_t;

_Static_assert(sizeof(u_sembuf_t) == 6, "u_sembuf_t size mismatch");

/* =========================================================================
 * Shared File-Backed Metadata Tables (SHM & SEM) + Local Attach Table
 * ========================================================================= */

typedef struct {
    uint32_t in_use;
    uint32_t removed;   /* 1 = IPC_RMID pending deferred unlink */
    int32_t  shmid;
    int32_t  key;       /* exact 32-bit key (0 for IPC_PRIVATE or after IPC_RMID) */
    uint64_t size;
    int32_t  cpid;
    int32_t  lpid;
    uint32_t mode;
    uint32_t seq;
    uint32_t uid;
    uint32_t gid;
    uint32_t cuid;
    uint32_t cgid;
    int64_t  ctime;
    int64_t  atime;
    int64_t  dtime;
} vshm_seg_t;

typedef struct {
    uint32_t in_use;
    int32_t  shmid;
    int32_t  pid;       /* host PID */
    uint32_t count;     /* active shmat count for (shmid, pid) */
} vshm_pid_att_t;

typedef struct {
    volatile uint32_t magic;
    uint32_t          _pad0;
    volatile uint64_t lock_owner __attribute__((aligned(8))); /* ((uint64_t)pid << 32) | tid */
    uint32_t          next_key_id;   /* 1 .. 0x3fffffff */
    uint32_t          next_priv_id;  /* 0x40000001 .. 0x7fffffff */
    vshm_seg_t        segs[VSHM_MAX_SEGS];
    vshm_pid_att_t    pid_att[VSHM_MAX_GLOBAL_ATT];
} vshm_shm_table_t;

typedef struct {
    uint32_t          in_use;
    int32_t           semid;
    int32_t           key;
    int32_t           nsems;
    uint32_t          mode;
    int32_t           last_pid;
    volatile uint32_t seq;           /* shared futex wait/wake generation counter */
    uint32_t          _pad;
    uint32_t          uid;
    uint32_t          gid;
    uint32_t          cuid;
    uint32_t          cgid;
    int64_t           otime;
    int64_t           ctime;
    int32_t           vals[VSHM_MAX_NSEMS];
} vshm_semset_t;

typedef struct {
    uint32_t in_use;
    int32_t  semid;
    int32_t  pid;       /* host PID */
    uint16_t sem_num;
    int16_t  adj;       /* signed adjustment applied if pid exits */
} vshm_semundo_t;

typedef struct {
    uint32_t in_use;
    int32_t  semid;
    int32_t  pid;       /* host PID */
    int32_t  tid;       /* host TID */
    uint16_t sem_num;
    uint8_t  is_zero;   /* 1 = zcnt waiter, 0 = ncnt waiter */
    uint8_t  _pad;
} vshm_semwaiter_t;

typedef struct {
    volatile uint32_t magic;
    uint32_t          _pad0;
    volatile uint64_t lock_owner __attribute__((aligned(8))); /* ((uint64_t)pid << 32) | tid */
    uint32_t          next_id;
    uint32_t          _pad1;
    vshm_semset_t     sets[VSHM_MAX_SEMSETS];
    vshm_semundo_t    undos[VSHM_MAX_UNDOS];
    vshm_semwaiter_t  waiters[VSHM_MAX_WAITERS];
} vshm_sem_table_t;

/* Per-process address->(shmid, size, lock_fd) tracking for shmdt(). */
typedef struct {
    int      in_use;
    int      shmid;
    int32_t  owner_pid; /* host PID that performed shmat() */
    int      lock_fd;   /* O_CLOEXEC fd holding flock(LOCK_SH), auto-inherited across fork() */
    uint64_t addr;
    size_t   size;
} vshm_local_attach_t;

static volatile uint64_t   g_local_lock_owner __attribute__((aligned(8))) = 0ULL;
static vshm_local_attach_t g_shm_attach[VSHM_MAX_ATTACH];
static volatile uint32_t   g_active_lock_fds = 0U;

static vshm_shm_table_t *volatile g_shm_tbl = NULL;
static vshm_sem_table_t *volatile g_sem_tbl = NULL;

/* =========================================================================
 * Signal-Safe, Fork-Safe, Cross-Process Locking
 * ========================================================================= */

static inline int32_t vshm_to_vpid(int32_t host_pid) {
    if (g_state.init_pid > 0 && host_pid == g_state.init_pid) {
        return 1;
    }
    return host_pid;
}

static int vshm_pid_is_dead(int32_t pid) {
    if (pid <= 0) {
        return 1;
    }
    long r = raw_syscall(U_NR_kill, (long)pid, 0, 0, 0, 0, 0);
    return (r == -U_ESRCH || r == -U_EPERM) ? 1 : 0;
}

static int vshm_tid_is_dead(int32_t pid, int32_t tid) {
    if (pid <= 0 || tid <= 0) {
        return 1;
    }
    long r = raw_syscall(U_NR_tgkill, (long)pid, (long)tid, 0, 0, 0, 0);
    return (r == -U_ESRCH || r == -U_EPERM) ? 1 : 0;
}

/* Single atomic 64-bit ((pid << 32) | tid) lock: fork() can NEVER see tid!=0 && pid==0,
 * and FUTEX_WAIT is NEVER invoked with expected value 0. */
static void vshm_local_lock(uint64_t *saved_mask) {
    u_mask_async_signals(saved_mask);
    uint32_t my_tid = u_host_tid();
    uint32_t my_pid = u_host_pid();
    uint64_t mine   = ((uint64_t)my_pid << 32) | (uint64_t)my_tid;

    for (uint32_t spin = 0; ; spin++) {
        uint64_t cur = u_atomic_cas64(&g_local_lock_owner, 0ULL, mine);
        if (cur == 0ULL) {
            return;
        }
        uint32_t h_tid = (uint32_t)(cur & 0xffffffffULL);
        uint32_t h_pid = (uint32_t)(cur >> 32);
        /* Fork safety: if holder belonged to parent PID before fork(), steal atomically. */
        if (h_pid != my_pid) {
            if (u_atomic_cas64(&g_local_lock_owner, cur, mine) == cur) {
                return;
            }
            continue;
        }
        if (h_tid == 0U) {
            continue;
        }
        if (spin < 256U) {
            u_cpu_yield();
        } else {
            u_timespec_t wts = {0, 1000000L}; /* 1 ms */
            raw_syscall(U_NR_futex, (long)(uintptr_t)(volatile uint32_t *)&g_local_lock_owner,
                        U_FUTEX_WAIT, (long)h_tid, (long)(uintptr_t)&wts, 0, 0);
        }
    }
}

static void vshm_local_unlock(uint64_t saved_mask) {
    u_atomic_store64_rel(&g_local_lock_owner, 0ULL);
    raw_syscall(U_NR_futex, (long)(uintptr_t)(volatile uint32_t *)&g_local_lock_owner,
                U_FUTEX_WAKE, 1, 0, 0, 0);
    u_restore_signals(saved_mask);
}

/* =========================================================================
 * Time, Credentials & Path Helpers
 * ========================================================================= */

static const char *vshm_get_dir(void) {
    if (g_state.cfg.shm_dir[0] != '\0') {
        return g_state.cfg.shm_dir;
    }
    return "/data/data/com.termux/files/usr/tmp";
}

static int64_t vshm_now_sec(void) {
    u_timespec_t ts;
    ts.tv_sec = 0;
    ts.tv_nsec = 0;
    if (raw_syscall(U_NR_clock_gettime, U_CLOCK_REALTIME,
                    (long)(uintptr_t)&ts, 0, 0, 0, 0) == 0) {
        return (int64_t)ts.tv_sec;
    }
    return 0;
}

static void vshm_now_mono(int64_t *out_sec, int64_t *out_nsec) {
    u_timespec_t ts;
    ts.tv_sec = 0;
    ts.tv_nsec = 0;
    if (raw_syscall(U_NR_clock_gettime, U_CLOCK_MONOTONIC,
                    (long)(uintptr_t)&ts, 0, 0, 0, 0) == 0) {
        *out_sec  = (int64_t)ts.tv_sec;
        *out_nsec = (int64_t)ts.tv_nsec;
    } else {
        *out_sec  = 0;
        *out_nsec = 0;
    }
}

static void vshm_get_euid_egid(uint32_t *out_euid, uint32_t *out_egid) {
    if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
        *out_euid = g_state.virt_euid;
        *out_egid = g_state.virt_egid;
    } else {
        long u = raw_syscall(U_NR_geteuid, 0, 0, 0, 0, 0, 0);
        long g = raw_syscall(U_NR_getegid, 0, 0, 0, 0, 0, 0);
        *out_euid = (u >= 0) ? (uint32_t)u : 0U;
        *out_egid = (g >= 0) ? (uint32_t)g : 0U;
    }
}

static __attribute__((noinline)) int vshm_in_host_supp_group(uint32_t target_gid) {
    uint32_t groups[32];
    long n = raw_syscall(U_NR_getgroups, 32L, (long)(uintptr_t)groups, 0, 0, 0, 0);
    if (n <= 0) {
        return 0;
    }
    if (n > 32L) {
        n = 32L;
    }
    for (long i = 0; i < n; i++) {
        if (groups[i] == target_gid) {
            return 1;
        }
    }
    return 0;
}

static int vshm_in_group(uint32_t target_gid, uint32_t caller_egid) {
    if (target_gid == caller_egid) {
        return 1;
    }
    if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
        if (g_state.virt_groups_set != 0U) {
            uint32_t n = g_state.virt_ngroups;
            if (n > ULEXEC_MAX_VIRT_GROUPS) {
                n = ULEXEC_MAX_VIRT_GROUPS;
            }
            for (uint32_t i = 0U; i < n; i++) {
                if (g_state.virt_groups[i] == target_gid) {
                    return 1;
                }
            }
        }
        return 0;
    }
    return vshm_in_host_supp_group(target_gid);
}

static __attribute__((noinline)) int vshm_ipc_check_perm(
    uint32_t uid, uint32_t gid,
    uint32_t cuid, uint32_t cgid,
    uint32_t mode,
    uint32_t caller_euid, uint32_t caller_egid,
    uint32_t req_rwx
) {
    req_rwx &= 7U;
    if (req_rwx == 0U || caller_euid == 0U) {
        return 0;
    }
    uint32_t granted;
    if (caller_euid == uid || caller_euid == cuid) {
        granted = (mode >> 6) & 7U;
    } else if (vshm_in_group(gid, caller_egid) || vshm_in_group(cgid, caller_egid)) {
        granted = (mode >> 3) & 7U;
    } else {
        granted = mode & 7U;
    }
    return ((req_rwx & ~granted) != 0U) ? -U_EACCES : 0;
}

static int vshm_ipc_is_owner_or_root(uint32_t uid, uint32_t cuid, uint32_t caller_euid) {
    return (caller_euid == 0U || caller_euid == uid || caller_euid == cuid) ? 1 : 0;
}

static int vshm_build_dir_file(const char *filename, char *dst, size_t dst_sz) {
    const char *dir = vshm_get_dir();
    size_t dlen = u_strlen(dir);
    while (dlen > 1U && dir[dlen - 1U] == '/') {
        dlen--;
    }
    size_t flen = u_strlen(filename);
    if (dlen + 1U + flen + 1U > dst_sz) {
        return -U_ENAMETOOLONG;
    }
    u_memcpy(dst, dir, dlen);
    dst[dlen] = '/';
    u_memcpy(dst + dlen + 1U, filename, flen + 1U);
    return 0;
}

/* Build "<shm_dir>/tdshm_<shmid>.bin" into dst. Returns 0 on success. */
static int vshm_build_path(int shmid, char *dst, size_t dst_sz) {
    const char *dir = vshm_get_dir();
    size_t dlen = u_strlen(dir);
    while (dlen > 1U && dir[dlen - 1U] == '/') {
        dlen--;
    }

    char idbuf[16];
    u_fmt_int(shmid, idbuf, sizeof(idbuf));
    size_t ilen = u_strlen(idbuf);

    static const char prefix[] = "/tdshm_";
    static const char suffix[] = ".bin";
    size_t plen = sizeof(prefix) - 1U;
    size_t slen = sizeof(suffix) - 1U;

    size_t total = dlen + plen + ilen + slen + 1U;
    if (total > dst_sz) {
        return -U_ENAMETOOLONG;
    }

    size_t pos = 0;
    u_memcpy(dst + pos, dir, dlen);
    pos += dlen;
    u_memcpy(dst + pos, prefix, plen);
    pos += plen;
    u_memcpy(dst + pos, idbuf, ilen);
    pos += ilen;
    u_memcpy(dst + pos, suffix, slen);
    pos += slen;
    dst[pos] = '\0';
    return 0;
}

/* =========================================================================
 * Lazy Initialization of Shared File-Backed Tables (flock(LOCK_EX) safe)
 * ========================================================================= */

static long vshm_flock_retry(int fd, long op) {
    long r;
    do {
        r = raw_syscall(U_NR_flock, fd, op, 0, 0, 0, 0);
    } while (r == -U_EINTR);
    return r;
}

static __attribute__((noinline)) void *vshm_map_shared_table_locked(
    const char *fname,
    size_t      tbl_sz,
    int        *out_fd
) {
    *out_fd = -1;
    const char *dir = vshm_get_dir();
    raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)dir, 0700, 0, 0, 0);

    char path[200];
    if (vshm_build_dir_file(fname, path, sizeof(path)) < 0) {
        return NULL;
    }

    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDWR | U_O_CREAT | U_O_NOFOLLOW | U_O_CLOEXEC, 0600, 0, 0);
    if (fd < 0) {
        return NULL;
    }

    /* Serialize concurrent cross-process table creation & magic init via kernel flock. */
    vshm_flock_retry((int)fd, U_LOCK_EX);

    uint8_t stbuf[160];
    int64_t cur_sz = 0;
    if (raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)stbuf, 0, 0, 0, 0) == 0) {
        u_memcpy(&cur_sz, stbuf + U_STAT_SIZE_OFFSET, sizeof(cur_sz));
    }

    size_t pg = g_state.page_size ? g_state.page_size : 4096U;
    size_t map_sz = (tbl_sz + pg - 1U) & ~(pg - 1U);
    if (cur_sz < (int64_t)map_sz) {
        long tr = raw_syscall(U_NR_ftruncate, fd, (long)map_sz, 0, 0, 0, 0);
        if (tr < 0) {
            vshm_flock_retry((int)fd, U_LOCK_UN);
            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            return NULL;
        }
    }

    long addr = u_sys_mmap(0, map_sz, U_PROT_READ | U_PROT_WRITE,
                           U_MAP_SHARED, (int)fd, 0);
    if ((uintptr_t)addr >= (uintptr_t)(-4095L)) {
        vshm_flock_retry((int)fd, U_LOCK_UN);
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return NULL;
    }
    *out_fd = (int)fd;
    return (void *)(uintptr_t)addr;
}

static __attribute__((noinline)) vshm_shm_table_t *vshm_ensure_shm_table(void) {
    vshm_shm_table_t *tbl = g_shm_tbl;
    if (tbl != NULL) {
        return tbl;
    }

    uint64_t saved_mask;
    vshm_local_lock(&saved_mask);
    tbl = g_shm_tbl;
    if (tbl == NULL) {
        int lfd = -1;
        tbl = (vshm_shm_table_t *)vshm_map_shared_table_locked(".shm_table.bin",
                                                               sizeof(vshm_shm_table_t),
                                                               &lfd);
        if (tbl != NULL) {
            if (u_atomic_load32_acq(&tbl->magic) != VSHM_SHM_MAGIC) {
                u_memset(tbl, 0, sizeof(*tbl));
                tbl->next_key_id  = 1U;
                tbl->next_priv_id = VSHM_PRIV_ID_BASE;
                u_atomic_store32_rel(&tbl->magic, VSHM_SHM_MAGIC);
            }
            if (lfd >= 0) {
                vshm_flock_retry(lfd, U_LOCK_UN);
                raw_syscall(U_NR_close, lfd, 0, 0, 0, 0, 0);
            }
            g_shm_tbl = tbl;
        }
    }
    vshm_local_unlock(saved_mask);
    return tbl;
}

static __attribute__((noinline)) vshm_sem_table_t *vshm_ensure_sem_table(void) {
    vshm_sem_table_t *tbl = g_sem_tbl;
    if (tbl != NULL) {
        return tbl;
    }

    uint64_t saved_mask;
    vshm_local_lock(&saved_mask);
    tbl = g_sem_tbl;
    if (tbl == NULL) {
        int lfd = -1;
        tbl = (vshm_sem_table_t *)vshm_map_shared_table_locked(".sem_table.bin",
                                                               sizeof(vshm_sem_table_t),
                                                               &lfd);
        if (tbl != NULL) {
            if (u_atomic_load32_acq(&tbl->magic) != VSHM_SEM_MAGIC) {
                u_memset(tbl, 0, sizeof(*tbl));
                tbl->next_id = 1U;
                u_atomic_store32_rel(&tbl->magic, VSHM_SEM_MAGIC);
            }
            if (lfd >= 0) {
                vshm_flock_retry(lfd, U_LOCK_UN);
                raw_syscall(U_NR_close, lfd, 0, 0, 0, 0, 0);
            }
            g_sem_tbl = tbl;
        }
    }
    vshm_local_unlock(saved_mask);
    return tbl;
}

/* =========================================================================
 * SysV Shared Memory Emulation
 * ========================================================================= */

static vshm_seg_t *vshm_find_seg_locked(vshm_shm_table_t *tbl, int shmid) {
    for (int i = 0; i < VSHM_MAX_SEGS; i++) {
        if (tbl->segs[i].in_use && tbl->segs[i].shmid == shmid) {
            return &tbl->segs[i];
        }
    }
    return NULL;
}

static vshm_seg_t *vshm_find_key_locked(vshm_shm_table_t *tbl, int32_t key) {
    for (int i = 0; i < VSHM_MAX_SEGS; i++) {
        if (tbl->segs[i].in_use && !tbl->segs[i].removed && tbl->segs[i].key == key) {
            return &tbl->segs[i];
        }
    }
    return NULL;
}

/* Kernel-atomic fork/exec/exit attach probe:
 * Each shmat() holds a shared flock(LOCK_SH) on tdshm_<shmid>.bin (auto-duplicated
 * into forked children and auto-closed on execve/exit via O_CLOEXEC).
 * Testing flock(LOCK_EX | LOCK_NB) on a fresh open() returns -EAGAIN if ANY
 * process (including a forked child!) still has the segment attached. */
static int vshm_seg_has_live_lock(int shmid) {
    char path[200];
    if (vshm_build_path(shmid, path, sizeof(path)) != 0) {
        return 0;
    }
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDONLY | U_O_NOFOLLOW | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return 0;
    }
    long r = raw_syscall(U_NR_flock, fd, U_LOCK_EX | U_LOCK_NB, 0, 0, 0, 0);
    if (r == 0) {
        raw_syscall(U_NR_flock, fd, U_LOCK_UN, 0, 0, 0, 0);
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    return (r == -U_EAGAIN) ? 1 : 0;
}

static uint64_t vshm_count_nattch_locked(vshm_shm_table_t *tbl, int shmid) {
    uint64_t total = 0;
    for (int i = 0; i < VSHM_MAX_GLOBAL_ATT; i++) {
        if (tbl->pid_att[i].in_use && tbl->pid_att[i].shmid == shmid) {
            total += (uint64_t)tbl->pid_att[i].count;
        }
    }
    if (total == 0ULL && vshm_seg_has_live_lock(shmid)) {
        /* A forked child still holds lock_fd (LOCK_SH) even though parent detached/exited! */
        return 1ULL;
    }
    return total;
}

/* Sweep dead PIDs from shared pid_att and reap any IPC_RMID segments with nattch==0. */
static void vshm_sweep_shm_locked(vshm_shm_table_t *tbl) {
    int32_t checked_dead[16];
    int     n_dead = 0;
    int32_t checked_alive[16];
    int     n_alive = 0;

    for (int i = 0; i < VSHM_MAX_GLOBAL_ATT; i++) {
        if (!tbl->pid_att[i].in_use) {
            continue;
        }
        int32_t pid = tbl->pid_att[i].pid;
        int is_dead = -1;
        for (int k = 0; k < n_dead; k++) {
            if (checked_dead[k] == pid) { is_dead = 1; break; }
        }
        if (is_dead < 0) {
            for (int k = 0; k < n_alive; k++) {
                if (checked_alive[k] == pid) { is_dead = 0; break; }
            }
        }
        if (is_dead < 0) {
            is_dead = vshm_pid_is_dead(pid);
            if (is_dead && n_dead < 16) checked_dead[n_dead++] = pid;
            else if (!is_dead && n_alive < 16) checked_alive[n_alive++] = pid;
        }
        if (is_dead) {
            tbl->pid_att[i].in_use = 0U;
            tbl->pid_att[i].count  = 0U;
        }
    }

    for (int i = 0; i < VSHM_MAX_SEGS; i++) {
        if (tbl->segs[i].in_use && tbl->segs[i].removed) {
            if (vshm_count_nattch_locked(tbl, tbl->segs[i].shmid) == 0ULL) {
                char path[200];
                if (vshm_build_path(tbl->segs[i].shmid, path, sizeof(path)) == 0) {
                    raw_syscall(U_NR_unlinkat, U_AT_FDCWD,
                                (long)(uintptr_t)path, 0, 0, 0, 0);
                }
                tbl->segs[i].in_use = 0U;
            }
        }
    }
}

static int vshm_alloc_shmid_locked(vshm_shm_table_t *tbl, int is_private) {
    if (is_private) {
        for (uint32_t tries = 0; tries < 1024U; tries++) {
            uint32_t id = tbl->next_priv_id++;
            if (id < VSHM_PRIV_ID_BASE || id > 0x7fffffffU) {
                id = VSHM_PRIV_ID_BASE;
                tbl->next_priv_id = VSHM_PRIV_ID_BASE + 1U;
            }
            if (vshm_find_seg_locked(tbl, (int)id) == NULL) {
                return (int)id;
            }
        }
        return -U_ENOMEM;
    }

    for (uint32_t tries = 0; tries < 1024U; tries++) {
        uint32_t id = tbl->next_key_id++;
        if (id == 0U || id >= VSHM_PRIV_ID_BASE) {
            id = 1U;
            tbl->next_key_id = 2U;
        }
        if (vshm_find_seg_locked(tbl, (int)id) == NULL) {
            return (int)id;
        }
    }
    return -U_ENOMEM;
}

static void vshm_inc_pid_att_locked(vshm_shm_table_t *tbl, int shmid, int32_t pid) {
    int free_idx = -1;
    for (int i = 0; i < VSHM_MAX_GLOBAL_ATT; i++) {
        if (tbl->pid_att[i].in_use &&
            tbl->pid_att[i].shmid == shmid &&
            tbl->pid_att[i].pid == pid) {
            tbl->pid_att[i].count++;
            return;
        }
        if (free_idx < 0 && !tbl->pid_att[i].in_use) {
            free_idx = i;
        }
    }
    if (free_idx >= 0) {
        tbl->pid_att[free_idx].in_use = 1U;
        tbl->pid_att[free_idx].shmid  = shmid;
        tbl->pid_att[free_idx].pid    = pid;
        tbl->pid_att[free_idx].count  = 1U;
    }
}

static void vshm_dec_pid_att_locked(vshm_shm_table_t *tbl, int shmid, int32_t pid) {
    for (int i = 0; i < VSHM_MAX_GLOBAL_ATT; i++) {
        if (tbl->pid_att[i].in_use &&
            tbl->pid_att[i].shmid == shmid &&
            tbl->pid_att[i].pid == pid) {
            if (tbl->pid_att[i].count > 1U) {
                tbl->pid_att[i].count--;
            } else {
                tbl->pid_att[i].count  = 0U;
                tbl->pid_att[i].in_use = 0U;
            }
            return;
        }
    }
}

long vshm_shmget(long key, long size, long shmflg) {
    if (size < 0) {
        return -U_EINVAL;
    }

    vshm_shm_table_t *tbl = vshm_ensure_shm_table();
    if (!tbl) {
        return -U_ENOMEM;
    }

    int32_t  pid = (int32_t)u_host_pid();
    int64_t  now = vshm_now_sec();
    uint32_t caller_euid = 0U, caller_egid = 0U;
    vshm_get_euid_egid(&caller_euid, &caller_egid);
    uint32_t raw_mode = (uint32_t)(shmflg & 0777L);

    uint64_t saved_mask;
    u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
    vshm_sweep_shm_locked(tbl);

    if (key != U_IPC_PRIVATE) {
        vshm_seg_t *existing = vshm_find_key_locked(tbl, (int32_t)key);
        if (existing != NULL) {
            if ((shmflg & U_IPC_CREAT) && (shmflg & U_IPC_EXCL)) {
                u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
                return -U_EEXIST;
            }
            /* Reject lookup requesting larger size than existing segment (no silent resize!). */
            if (size > 0 && (uint64_t)size > existing->size) {
                u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
                return -U_EINVAL;
            }
            uint32_t req = ((raw_mode >> 6) | (raw_mode >> 3) | raw_mode) & 7U;
            if (vshm_ipc_check_perm(existing->uid, existing->gid,
                                    existing->cuid, existing->cgid,
                                    existing->mode,
                                    caller_euid, caller_egid, req) < 0) {
                u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
                return -U_EACCES;
            }
            long id = (long)existing->shmid;
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            return id;
        }
        if (!(shmflg & U_IPC_CREAT)) {
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            return -U_ENOENT;
        }
    }

    /* Creating a new segment: size == 0 MUST fail with -EINVAL (prevents SIGBUS). */
    if (size <= 0) {
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        return -U_EINVAL;
    }

    vshm_seg_t *slot = NULL;
    for (int i = 0; i < VSHM_MAX_SEGS; i++) {
        if (!tbl->segs[i].in_use) {
            slot = &tbl->segs[i];
            break;
        }
    }
    if (slot == NULL) {
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        return -U_ENOMEM;
    }

    int shmid = vshm_alloc_shmid_locked(tbl, (key == U_IPC_PRIVATE) ? 1 : 0);
    if (shmid < 0) {
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        return (long)shmid;
    }

    char path[200];
    int perr = vshm_build_path(shmid, path, sizeof(path));
    if (perr < 0) {
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        return (long)perr;
    }

    raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)path, 0, 0, 0, 0);
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDWR | U_O_CREAT | U_O_EXCL | U_O_NOFOLLOW | U_O_CLOEXEC,
                          0600, 0, 0);
    if (fd < 0) {
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        return fd;
    }

    long tr = raw_syscall(U_NR_ftruncate, fd, size, 0, 0, 0, 0);
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (tr < 0) {
        raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)path, 0, 0, 0, 0);
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        return tr;
    }

    u_memset(slot, 0, sizeof(*slot));
    slot->in_use  = 1U;
    slot->removed = 0U;
    slot->shmid   = shmid;
    slot->key     = (int32_t)key;
    slot->size    = (uint64_t)size;
    slot->cpid    = pid;
    slot->lpid    = pid;
    slot->mode    = raw_mode;
    slot->uid     = caller_euid;
    slot->gid     = caller_egid;
    slot->cuid    = caller_euid;
    slot->cgid    = caller_egid;
    slot->ctime   = now;

    u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
    return (long)shmid;
}

/* Helper to clean up a pre-reserved pid_att pin on shmat() failure (eliminates TOCTOU). */
static void vshm_unpin_att_on_err(vshm_shm_table_t *tbl, int shmid, int32_t pid) {
    uint64_t sm;
    u_shared_futex_lock(&tbl->lock_owner, &sm);
    vshm_dec_pid_att_locked(tbl, shmid, pid);
    vshm_seg_t *seg = vshm_find_seg_locked(tbl, shmid);
    if (seg != NULL && seg->removed && vshm_count_nattch_locked(tbl, shmid) == 0ULL) {
        char path[200];
        if (vshm_build_path(shmid, path, sizeof(path)) == 0) {
            raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)path, 0, 0, 0, 0);
        }
        seg->in_use = 0U;
    }
    u_shared_futex_unlock(&tbl->lock_owner, sm);
}

long vshm_shmat(long shmid, long shmaddr, long shmflg) {
    if (shmid <= 0) {
        return -U_EINVAL;
    }

    vshm_shm_table_t *tbl = vshm_ensure_shm_table();
    if (!tbl) {
        return -U_ENOMEM;
    }

    size_t pg = g_state.page_size ? g_state.page_size : 4096U;
    long req_addr = shmaddr;
    if (req_addr != 0) {
        if (shmflg & U_SHM_RND) {
            req_addr = (long)((uint64_t)req_addr & ~((uint64_t)pg - 1ULL));
        } else if (((uint64_t)req_addr & ((uint64_t)pg - 1ULL)) != 0ULL) {
            return -U_EINVAL;
        }
    }

    uint32_t caller_euid = 0U, caller_egid = 0U;
    vshm_get_euid_egid(&caller_euid, &caller_egid);

    int      rdonly  = (shmflg & U_SHM_RDONLY) ? 1 : 0;
    uint32_t req_rwx = rdonly ? 4U : 6U;
    if (shmflg & U_SHM_EXEC) {
        req_rwx |= 1U;
    }

    int32_t pid = (int32_t)u_host_pid();
    uint64_t seg_size = 0;
    uint64_t saved_mask;
    u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
    vshm_sweep_shm_locked(tbl);
    vshm_seg_t *seg = vshm_find_seg_locked(tbl, (int)shmid);
    if (seg == NULL) {
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        return -U_EINVAL;
    }
    if (vshm_ipc_check_perm(seg->uid, seg->gid, seg->cuid, seg->cgid,
                            seg->mode, caller_euid, caller_egid, req_rwx) < 0) {
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        return -U_EACCES;
    }
    seg_size = seg->size;
    /* TOCTOU fix: pin pid_att BEFORE releasing lock so concurrent IPC_RMID
     * cannot unlink backing file or clear seg->in_use during openat/mmap! */
    vshm_inc_pid_att_locked(tbl, (int)shmid, pid);
    u_shared_futex_unlock(&tbl->lock_owner, saved_mask);

    char path[200];
    int perr = vshm_build_path((int)shmid, path, sizeof(path));
    if (perr < 0) {
        vshm_unpin_att_on_err(tbl, (int)shmid, pid);
        return (long)perr;
    }

    long oflags = (rdonly ? U_O_RDONLY : U_O_RDWR) | U_O_NOFOLLOW | U_O_CLOEXEC;
    long fd     = raw_syscall(U_NR_openat, U_AT_FDCWD,
                              (long)(uintptr_t)path, oflags, 0, 0, 0);
    if (fd < 0) {
        vshm_unpin_att_on_err(tbl, (int)shmid, pid);
        return (fd == -U_ENOENT) ? -U_EINVAL : fd;
    }

    /* Acquire shared flock(LOCK_SH) on backing fd so forked children keep segment pinned
     * automatically in the kernel even if parent detaches or exits! */
    vshm_flock_retry((int)fd, U_LOCK_SH | U_LOCK_NB);

    size_t map_sz = (seg_size > 0ULL) ? (size_t)seg_size : pg;
    long prot = rdonly ? U_PROT_READ : (U_PROT_READ | U_PROT_WRITE);
    if (shmflg & U_SHM_EXEC) {
        prot |= U_PROT_EXEC;
    }
    long mflags = U_MAP_SHARED;
    if (req_addr != 0) {
        if (shmflg & U_SHM_REMAP) {
            mflags |= U_MAP_FIXED;
        } else {
            mflags |= U_MAP_FIXED_NOREPLACE;
        }
    }

    long addr = u_sys_mmap(req_addr, map_sz, prot, mflags, (int)fd, 0);
    if ((uintptr_t)addr >= (uintptr_t)(-4095L)) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        vshm_unpin_att_on_err(tbl, (int)shmid, pid);
        return (addr == -U_EEXIST) ? -U_EINVAL : addr;
    }

    /* On Linux < 4.17 (e.g. Android 4.14), MAP_FIXED_NOREPLACE is ignored as hint-only:
     * if kernel placed mapping elsewhere because req_addr was occupied, refuse to overwrite! */
    if (req_addr != 0 && !(shmflg & U_SHM_REMAP) && addr != req_addr) {
        raw_syscall(U_NR_munmap, addr, (long)map_sz, 0, 0, 0, 0);
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        vshm_unpin_att_on_err(tbl, (int)shmid, pid);
        return -U_EINVAL;
    }

    /* Move lock_fd to the VSHM FD band [ULEXEC_VSHM_FD_BASE..ULEXEC_VSHM_FD_END]
     * (O_CLOEXEC, avoiding cfg_fd and other reserved slots) so it stays out of the
     * way of normal low guest fds while still holding LOCK_SH across fork(). */
    int lock_fd = (int)fd;
    long hfd = raw_syscall(U_NR_fcntl, fd, U_F_DUPFD_CLOEXEC,
                           (long)ULEXEC_VSHM_FD_BASE, 0, 0, 0);
    if (hfd >= 0) {
        if (hfd > (long)ULEXEC_VSHM_FD_END || (int)hfd == g_state.cfg_fd) {
            raw_syscall(U_NR_close, hfd, 0, 0, 0, 0, 0);
            hfd = -1L;
        }
        if (hfd >= 0 && (int)hfd != g_state.cfg_fd) {
            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            lock_fd = (int)hfd;
        }
    }

    int64_t now = vshm_now_sec();
    int recorded = 0;
    vshm_local_lock(&saved_mask);
    for (int i = 0; i < VSHM_MAX_ATTACH; i++) {
        if (!g_shm_attach[i].in_use) {
            g_shm_attach[i].in_use    = 1;
            g_shm_attach[i].shmid     = (int)shmid;
            g_shm_attach[i].owner_pid = pid;
            g_shm_attach[i].lock_fd   = lock_fd;
            g_shm_attach[i].addr      = (uint64_t)addr;
            g_shm_attach[i].size      = map_sz;
            if (lock_fd >= 0) {
                g_active_lock_fds++;
            }
            recorded = 1;
            break;
        }
    }
    vshm_local_unlock(saved_mask);

    if (!recorded) {
        raw_syscall(U_NR_munmap, addr, (long)map_sz, 0, 0, 0, 0);
        raw_syscall(U_NR_close, lock_fd, 0, 0, 0, 0, 0);
        vshm_unpin_att_on_err(tbl, (int)shmid, pid);
        return -U_ENOMEM;
    }

    u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
    seg = vshm_find_seg_locked(tbl, (int)shmid);
    if (seg != NULL) {
        seg->atime = now;
        seg->lpid  = pid;
    }
    u_shared_futex_unlock(&tbl->lock_owner, saved_mask);

    return addr;
}

long vshm_shmdt(long shmaddr) {
    if (shmaddr == 0) {
        return -U_EINVAL;
    }

    size_t  map_sz    = 0;
    int     shmid     = 0;
    int32_t owner_pid = 0;
    int     lock_fd   = -1;
    int     found     = 0;
    uint64_t saved_mask;

    vshm_local_lock(&saved_mask);
    for (int i = 0; i < VSHM_MAX_ATTACH; i++) {
        if (g_shm_attach[i].in_use && g_shm_attach[i].addr == (uint64_t)shmaddr) {
            map_sz    = g_shm_attach[i].size;
            shmid     = g_shm_attach[i].shmid;
            owner_pid = g_shm_attach[i].owner_pid;
            lock_fd   = g_shm_attach[i].lock_fd;
            g_shm_attach[i].lock_fd = -1;
            g_shm_attach[i].in_use  = 0;
            if (lock_fd >= 0 && g_active_lock_fds > 0U) {
                g_active_lock_fds--;
            }
            found = 1;
            break;
        }
    }
    vshm_local_unlock(saved_mask);

    if (!found) {
        return -U_EINVAL;
    }

    long ur = raw_syscall(U_NR_munmap, shmaddr, (long)map_sz, 0, 0, 0, 0);
    if (lock_fd >= 0) {
        raw_syscall(U_NR_close, lock_fd, 0, 0, 0, 0, 0);
    }

    vshm_shm_table_t *tbl = vshm_ensure_shm_table();
    if (tbl != NULL) {
        int32_t pid = (int32_t)u_host_pid();
        int64_t now = vshm_now_sec();
        u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
        if (owner_pid == pid) {
            vshm_dec_pid_att_locked(tbl, shmid, pid);
        }
        vshm_seg_t *seg = vshm_find_seg_locked(tbl, shmid);
        if (seg != NULL) {
            seg->dtime = now;
            seg->lpid  = pid;
            if (seg->removed && vshm_count_nattch_locked(tbl, shmid) == 0ULL) {
                char path[200];
                if (vshm_build_path(shmid, path, sizeof(path)) == 0) {
                    raw_syscall(U_NR_unlinkat, U_AT_FDCWD,
                                (long)(uintptr_t)path, 0, 0, 0, 0);
                }
                seg->in_use = 0U;
            }
        }
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
    }

    return (ur < 0) ? ur : 0;
}

/* Protect active vshm lock_fds from guest close()/close_range()/dup2()/dup3(). */
int vshm_is_lock_fd(int fd) {
    if (fd < 0 || !(g_state.cfg.flags & ULEXEC_FLAG_VSHM) || g_active_lock_fds == 0U) {
        return 0;
    }
    uint64_t saved_mask;
    int found = 0;
    vshm_local_lock(&saved_mask);
    for (int i = 0; i < VSHM_MAX_ATTACH; i++) {
        if (g_shm_attach[i].in_use && g_shm_attach[i].lock_fd == fd) {
            found = 1;
            break;
        }
    }
    vshm_local_unlock(saved_mask);
    return found;
}

int vshm_has_attachments(void) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VSHM)) {
        return 0;
    }
    return (u_atomic_load32_acq(&g_active_lock_fds) != 0U) ? 1 : 0;
}

int vshm_collect_lock_fds(unsigned int first, unsigned int last,
                          unsigned int *out_fds, int cap) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VSHM) || g_active_lock_fds == 0U ||
        !out_fds || cap <= 0) {
        return 0;
    }
    uint64_t saved_mask;
    int count = 0;
    vshm_local_lock(&saved_mask);
    for (int i = 0; i < VSHM_MAX_ATTACH && count < cap; i++) {
        if (g_shm_attach[i].in_use && g_shm_attach[i].lock_fd >= 0) {
            unsigned int ufd = (unsigned int)g_shm_attach[i].lock_fd;
            if (ufd >= first && ufd <= last) {
                out_fds[count++] = ufd;
            }
        }
    }
    vshm_local_unlock(saved_mask);
    return count;
}

/* Called on chained execve (_TDOCKER_CHAIN=1) to clear stale
 * tbl->pid_att[my_pid] entries when the previous process image called execve()
 * without shmdt() (kernel already unmapped SHM and closed O_CLOEXEC lock_fds). */
void vshm_on_execve_cleanup(void) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_VSHM)) {
        return;
    }
    char path[200];
    if (vshm_build_dir_file(".shm_table.bin", path, sizeof(path)) < 0) {
        return;
    }
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDWR | U_O_NOFOLLOW | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return;
    }
    uint8_t stbuf[160];
    int64_t cur_sz = 0;
    if (raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)stbuf, 0, 0, 0, 0) != 0) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return;
    }
    u_memcpy(&cur_sz, stbuf + U_STAT_SIZE_OFFSET, sizeof(cur_sz));
    size_t pg = g_state.page_size ? g_state.page_size : 4096U;
    size_t map_sz = (sizeof(vshm_shm_table_t) + pg - 1U) & ~(pg - 1U);
    if (cur_sz < (int64_t)sizeof(vshm_shm_table_t)) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return;
    }
    long addr = u_sys_mmap(0, map_sz, U_PROT_READ | U_PROT_WRITE,
                           U_MAP_SHARED, (int)fd, 0);
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if ((uintptr_t)addr >= (uintptr_t)(-4095L)) {
        return;
    }

    vshm_shm_table_t *tbl = (vshm_shm_table_t *)(uintptr_t)addr;
    if (u_atomic_load32_acq(&tbl->magic) == VSHM_SHM_MAGIC) {
        int32_t my_pid = (int32_t)u_host_pid();
        uint64_t saved_mask;
        u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
        int cleared = 0;
        for (int i = 0; i < VSHM_MAX_GLOBAL_ATT; i++) {
            if (tbl->pid_att[i].in_use && tbl->pid_att[i].pid == my_pid) {
                tbl->pid_att[i].in_use = 0U;
                tbl->pid_att[i].count  = 0U;
                cleared = 1;
            }
        }
        if (cleared) {
            vshm_sweep_shm_locked(tbl);
        }
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
    }

    raw_syscall(U_NR_munmap, addr, (long)map_sz, 0, 0, 0, 0);
}

long vshm_shmctl(long shmid, long cmd, long buf) {
    long real_cmd = cmd & ~U_IPC_64;
    if (real_cmd == U_SHM_STAT || real_cmd == U_SHM_STAT_ANY) {
        if (shmid < 0 || shmid >= (long)VSHM_MAX_SEGS) {
            return -U_EINVAL;
        }
    } else if (shmid <= 0) {
        return -U_EINVAL;
    }

    vshm_shm_table_t *tbl = vshm_ensure_shm_table();
    if (!tbl) {
        return -U_ENOMEM;
    }

    uint32_t caller_euid = 0U, caller_egid = 0U;
    vshm_get_euid_egid(&caller_euid, &caller_egid);
    uint64_t saved_mask;

    if (real_cmd == U_IPC_RMID) {
        u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
        vshm_sweep_shm_locked(tbl);
        vshm_seg_t *seg = vshm_find_seg_locked(tbl, (int)shmid);
        if (seg == NULL) {
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            return -U_EINVAL;
        }
        if (!vshm_ipc_is_owner_or_root(seg->uid, seg->cuid, caller_euid)) {
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            return -U_EPERM;
        }
        /* Mark SHM_DEST / deferred unlink: keep backing file & metadata alive
         * while nattch > 0 (including forked children via LOCK_SH), unlink once 0. */
        seg->removed = 1U;
        seg->key     = 0;
        if (vshm_count_nattch_locked(tbl, (int)shmid) == 0ULL) {
            char path[200];
            if (vshm_build_path((int)shmid, path, sizeof(path)) == 0) {
                raw_syscall(U_NR_unlinkat, U_AT_FDCWD,
                            (long)(uintptr_t)path, 0, 0, 0, 0);
            }
            seg->in_use = 0U;
        }
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        return 0;
    }

    if (real_cmd == U_IPC_SET) {
        if (buf == 0) {
            return -U_EFAULT;
        }
        u_shmid64_ds_t in;
        u_memcpy(&in, (const void *)(uintptr_t)buf, sizeof(in));
        if (in.shm_perm.uid == 0xffffffffU || in.shm_perm.gid == 0xffffffffU) {
            return -U_EINVAL;
        }

        u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
        vshm_sweep_shm_locked(tbl);
        vshm_seg_t *seg = vshm_find_seg_locked(tbl, (int)shmid);
        if (seg == NULL) {
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            return -U_EINVAL;
        }
        if (!vshm_ipc_is_owner_or_root(seg->uid, seg->cuid, caller_euid)) {
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            return -U_EPERM;
        }
        seg->uid   = in.shm_perm.uid;
        seg->gid   = in.shm_perm.gid;
        seg->mode  = (uint32_t)in.shm_perm.mode & 0777U;
        seg->ctime = vshm_now_sec();
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        return 0;
    }

    if (real_cmd == U_IPC_STAT || real_cmd == U_SHM_STAT || real_cmd == U_SHM_STAT_ANY) {
        vshm_seg_t snap;
        uint64_t   nattch = 0;

        u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
        vshm_sweep_shm_locked(tbl);
        vshm_seg_t *seg = (real_cmd == U_IPC_STAT)
                              ? vshm_find_seg_locked(tbl, (int)shmid)
                              : (tbl->segs[shmid].in_use ? &tbl->segs[shmid] : NULL);
        if (seg == NULL) {
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            return -U_EINVAL;
        }
        if (real_cmd != U_SHM_STAT_ANY &&
            vshm_ipc_check_perm(seg->uid, seg->gid, seg->cuid, seg->cgid,
                                seg->mode, caller_euid, caller_egid, 4U) < 0) {
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            return -U_EACCES;
        }
        snap   = *seg;
        nattch = vshm_count_nattch_locked(tbl, snap.shmid);
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);

        if (buf == 0) {
            return -U_EFAULT;
        }

        u_shmid64_ds_t ds;
        u_memset(&ds, 0, sizeof(ds));

        ds.shm_perm.key  = snap.key;
        ds.shm_perm.uid  = snap.uid;
        ds.shm_perm.gid  = snap.gid;
        ds.shm_perm.cuid = snap.cuid;
        ds.shm_perm.cgid = snap.cgid;
        uint32_t perm_mode = (snap.mode & 0777U) | (snap.removed ? U_SHM_DEST : 0U);
#if defined(__arm__)
        ds.shm_perm.mode  = (uint16_t)perm_mode;
        ds.shm_segsz      = (uint32_t)snap.size;
        ds.shm_atime      = (uint32_t)((uint64_t)snap.atime & 0xffffffffULL);
        ds.shm_atime_high = (uint32_t)((uint64_t)snap.atime >> 32);
        ds.shm_dtime      = (uint32_t)((uint64_t)snap.dtime & 0xffffffffULL);
        ds.shm_dtime_high = (uint32_t)((uint64_t)snap.dtime >> 32);
        ds.shm_ctime      = (uint32_t)((uint64_t)snap.ctime & 0xffffffffULL);
        ds.shm_ctime_high = (uint32_t)((uint64_t)snap.ctime >> 32);
        ds.shm_nattch     = (uint32_t)nattch;
#else
        ds.shm_perm.mode  = perm_mode;
        ds.shm_segsz      = snap.size;
        ds.shm_atime      = snap.atime;
        ds.shm_dtime      = snap.dtime;
        ds.shm_ctime      = snap.ctime;
        ds.shm_nattch     = nattch;
#endif
        ds.shm_perm.seq   = (uint16_t)snap.seq;
        ds.shm_cpid       = vshm_to_vpid(snap.cpid);
        ds.shm_lpid       = vshm_to_vpid(snap.lpid);

        u_memcpy((void *)(uintptr_t)buf, &ds, sizeof(ds));
        return (real_cmd == U_IPC_STAT) ? 0L : (long)snap.shmid;
    }

    return -U_EINVAL;
}

/* =========================================================================
 * SysV Semaphore Emulation — Shared File-Backed, Futex Blocking & SEM_UNDO
 * ========================================================================= */

static vshm_semset_t *vshm_find_sem_by_id_locked(vshm_sem_table_t *tbl, int semid) {
    for (int i = 0; i < VSHM_MAX_SEMSETS; i++) {
        if (tbl->sets[i].in_use && tbl->sets[i].semid == semid) {
            return &tbl->sets[i];
        }
    }
    return NULL;
}

/* Sweep dead-PID SEM_UNDO entries, applying adjustments and waking affected sets. */
static void vshm_sweep_dead_undos_locked(vshm_sem_table_t *tbl, uint32_t *woke_mask) {
    int32_t checked_dead[16];
    int     n_dead = 0;
    int32_t checked_alive[16];
    int     n_alive = 0;

    for (int i = 0; i < VSHM_MAX_UNDOS; i++) {
        if (!tbl->undos[i].in_use) {
            continue;
        }
        int32_t pid = tbl->undos[i].pid;
        int is_dead = -1;
        for (int k = 0; k < n_dead; k++) {
            if (checked_dead[k] == pid) { is_dead = 1; break; }
        }
        if (is_dead < 0) {
            for (int k = 0; k < n_alive; k++) {
                if (checked_alive[k] == pid) { is_dead = 0; break; }
            }
        }
        if (is_dead < 0) {
            is_dead = vshm_pid_is_dead(pid);
            if (is_dead && n_dead < 16) checked_dead[n_dead++] = pid;
            else if (!is_dead && n_alive < 16) checked_alive[n_alive++] = pid;
        }
        if (!is_dead) {
            continue;
        }

        /* Apply undo adjustment if target semaphore set still exists. */
        int32_t  sid = tbl->undos[i].semid;
        uint16_t num = tbl->undos[i].sem_num;
        int16_t  adj = tbl->undos[i].adj;
        tbl->undos[i].in_use = 0U;
        tbl->undos[i].adj    = 0;

        for (int s = 0; s < VSHM_MAX_SEMSETS; s++) {
            if (tbl->sets[s].in_use && tbl->sets[s].semid == sid &&
                (int32_t)num < tbl->sets[s].nsems) {
                int32_t nv = tbl->sets[s].vals[num] + (int32_t)adj;
                if (nv < 0) nv = 0;
                if (nv > VSHM_SEMVMX) nv = VSHM_SEMVMX;
                tbl->sets[s].vals[num] = nv;
                u_atomic_add32_acqrel(&tbl->sets[s].seq, 1U);
                if (woke_mask != NULL && s < 32) {
                    *woke_mask |= (1U << (uint32_t)s);
                }
                break;
            }
        }
    }
}

static void vshm_wake_sem_mask(vshm_sem_table_t *tbl, uint32_t woke_mask) {
    for (int s = 0; s < VSHM_MAX_SEMSETS && woke_mask != 0U; s++) {
        if (woke_mask & (1U << (uint32_t)s)) {
            raw_syscall(U_NR_futex, (long)(uintptr_t)&tbl->sets[s].seq,
                        U_FUTEX_WAKE, 0x7fffffffL, 0, 0, 0);
            woke_mask &= ~(1U << (uint32_t)s);
        }
    }
}

static void vshm_clear_undos_for_sem_locked(vshm_sem_table_t *tbl, int semid, int semnum_or_all) {
    for (int i = 0; i < VSHM_MAX_UNDOS; i++) {
        if (tbl->undos[i].in_use && tbl->undos[i].semid == semid) {
            if (semnum_or_all < 0 || (int)tbl->undos[i].sem_num == semnum_or_all) {
                tbl->undos[i].in_use = 0U;
                tbl->undos[i].adj    = 0;
            }
        }
    }
}

/* Sweep dead waiter threads (SIGKILLed during semop wait) so ncnt/zcnt never leak. */
static void vshm_sweep_dead_waiters_locked(vshm_sem_table_t *tbl) {
    for (int i = 0; i < VSHM_MAX_WAITERS; i++) {
        if (!tbl->waiters[i].in_use) {
            continue;
        }
        if (vshm_tid_is_dead(tbl->waiters[i].pid, tbl->waiters[i].tid)) {
            tbl->waiters[i].in_use = 0U;
        }
    }
}

static void vshm_clear_waiters_for_sem_locked(vshm_sem_table_t *tbl, int semid) {
    for (int i = 0; i < VSHM_MAX_WAITERS; i++) {
        if (tbl->waiters[i].in_use && tbl->waiters[i].semid == semid) {
            tbl->waiters[i].in_use = 0U;
        }
    }
}

static int vshm_register_waiter_locked(vshm_sem_table_t *tbl, int semid,
                                       int32_t pid, int32_t tid,
                                       uint16_t sem_num, int is_zero) {
    int slot = -1;
    for (int i = 0; i < VSHM_MAX_WAITERS; i++) {
        if (!tbl->waiters[i].in_use) {
            slot = i;
            break;
        }
    }
    if (slot < 0) {
        vshm_sweep_dead_waiters_locked(tbl);
        for (int i = 0; i < VSHM_MAX_WAITERS; i++) {
            if (!tbl->waiters[i].in_use) {
                slot = i;
                break;
            }
        }
    }
    if (slot >= 0) {
        tbl->waiters[slot].in_use  = 1U;
        tbl->waiters[slot].semid   = semid;
        tbl->waiters[slot].pid     = pid;
        tbl->waiters[slot].tid     = tid;
        tbl->waiters[slot].sem_num = sem_num;
        tbl->waiters[slot].is_zero = is_zero ? 1U : 0U;
    }
    return slot;
}

static uint32_t vshm_count_waiters_locked(vshm_sem_table_t *tbl, int semid,
                                          uint16_t sem_num, int is_zero) {
    vshm_sweep_dead_waiters_locked(tbl);
    uint32_t cnt = 0U;
    for (int i = 0; i < VSHM_MAX_WAITERS; i++) {
        if (tbl->waiters[i].in_use &&
            tbl->waiters[i].semid == semid &&
            tbl->waiters[i].sem_num == sem_num &&
            (int)tbl->waiters[i].is_zero == (is_zero ? 1 : 0)) {
            cnt++;
        }
    }
    return cnt;
}

/* Check or apply SEM_UNDO adjustment for (semid, pid, sem_num, delta).
 * If commit == 0: only checks range & capacity. Returns 0 on ok, negative errno on error. */
static int vshm_undo_adjust_locked(vshm_sem_table_t *tbl, int semid, int32_t pid,
                                   uint16_t sem_num, int32_t delta, int commit) {
    if (delta == 0) {
        return 0;
    }
    int free_idx = -1;
    for (int i = 0; i < VSHM_MAX_UNDOS; i++) {
        if (tbl->undos[i].in_use &&
            tbl->undos[i].semid == semid &&
            tbl->undos[i].pid == pid &&
            tbl->undos[i].sem_num == sem_num) {
            int32_t nv = (int32_t)tbl->undos[i].adj + delta;
            if (nv < -VSHM_SEMVMX || nv > VSHM_SEMVMX) {
                return -U_ERANGE;
            }
            if (commit) {
                if (nv == 0) {
                    tbl->undos[i].in_use = 0U;
                    tbl->undos[i].adj    = 0;
                } else {
                    tbl->undos[i].adj = (int16_t)nv;
                }
            }
            return 0;
        }
        if (free_idx < 0 && !tbl->undos[i].in_use) {
            free_idx = i;
        }
    }
    if (delta < -VSHM_SEMVMX || delta > VSHM_SEMVMX) {
        return -U_ERANGE;
    }
    if (free_idx < 0) {
        return -U_ENOMEM;
    }
    if (commit) {
        tbl->undos[free_idx].in_use  = 1U;
        tbl->undos[free_idx].semid   = semid;
        tbl->undos[free_idx].pid     = pid;
        tbl->undos[free_idx].sem_num = sem_num;
        tbl->undos[free_idx].adj     = (int16_t)delta;
    }
    return 0;
}

long vshm_semget(long key, long nsems, long semflg) {
    if (nsems < 0 || nsems > VSHM_MAX_NSEMS) {
        return -U_EINVAL;
    }

    vshm_sem_table_t *tbl = vshm_ensure_sem_table();
    if (!tbl) {
        return -U_ENOMEM;
    }

    int64_t  now = vshm_now_sec();
    uint32_t caller_euid = 0U, caller_egid = 0U;
    vshm_get_euid_egid(&caller_euid, &caller_egid);
    uint32_t raw_mode = (uint32_t)(semflg & 0777L);
    uint64_t saved_mask;
    uint32_t woke_mask = 0U;

    u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
    vshm_sweep_dead_undos_locked(tbl, &woke_mask);

    if (key != U_IPC_PRIVATE) {
        for (int i = 0; i < VSHM_MAX_SEMSETS; i++) {
            if (tbl->sets[i].in_use && tbl->sets[i].key == (int32_t)key) {
                if ((semflg & U_IPC_CREAT) && (semflg & U_IPC_EXCL)) {
                    u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
                    vshm_wake_sem_mask(tbl, woke_mask);
                    return -U_EEXIST;
                }
                if (nsems > 0 && nsems > tbl->sets[i].nsems) {
                    u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
                    vshm_wake_sem_mask(tbl, woke_mask);
                    return -U_EINVAL;
                }
                uint32_t req = ((raw_mode >> 6) | (raw_mode >> 3) | raw_mode) & 7U;
                if (vshm_ipc_check_perm(tbl->sets[i].uid, tbl->sets[i].gid,
                                        tbl->sets[i].cuid, tbl->sets[i].cgid,
                                        tbl->sets[i].mode,
                                        caller_euid, caller_egid, req) < 0) {
                    u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
                    vshm_wake_sem_mask(tbl, woke_mask);
                    return -U_EACCES;
                }
                long id = (long)tbl->sets[i].semid;
                u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
                vshm_wake_sem_mask(tbl, woke_mask);
                return id;
            }
        }
        if (!(semflg & U_IPC_CREAT)) {
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            vshm_wake_sem_mask(tbl, woke_mask);
            return -U_ENOENT;
        }
    }

    if (nsems <= 0) {
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        vshm_wake_sem_mask(tbl, woke_mask);
        return -U_EINVAL;
    }

    vshm_semset_t *slot = NULL;
    for (int i = 0; i < VSHM_MAX_SEMSETS; i++) {
        if (!tbl->sets[i].in_use) {
            slot = &tbl->sets[i];
            break;
        }
    }
    if (slot == NULL) {
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        vshm_wake_sem_mask(tbl, woke_mask);
        return -U_ENOMEM;
    }

    uint32_t next_id = tbl->next_id++;
    if (next_id == 0U || next_id > 0x7fffffffU) {
        next_id = 1U;
        tbl->next_id = 2U;
    }
    /* Avoid colliding with an active semid if sequence wrapped. */
    while (vshm_find_sem_by_id_locked(tbl, (int)next_id) != NULL) {
        next_id++;
        if (next_id == 0U || next_id > 0x7fffffffU) {
            next_id = 1U;
        }
    }
    tbl->next_id = next_id + 1U;

    uint32_t old_seq = slot->seq;
    u_memset(slot, 0, sizeof(*slot));
    slot->in_use = 1U;
    slot->semid  = (int32_t)next_id;
    slot->key    = (int32_t)key;
    slot->nsems  = (int32_t)nsems;
    slot->mode   = raw_mode;
    slot->uid    = caller_euid;
    slot->gid    = caller_egid;
    slot->cuid   = caller_euid;
    slot->cgid   = caller_egid;
    slot->ctime  = now;
    slot->seq    = old_seq + 1U;

    long id = (long)slot->semid;
    u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
    vshm_wake_sem_mask(tbl, woke_mask);
    return id;
}

long vshm_semctl(long semid, long semnum, long cmd, long arg) {
    long real_cmd = cmd & ~U_IPC_64;
    if (real_cmd == U_SEM_STAT || real_cmd == U_SEM_STAT_ANY) {
        if (semid < 0 || semid >= (long)VSHM_MAX_SEMSETS) {
            return -U_EINVAL;
        }
    } else if (semid <= 0) {
        return -U_EINVAL;
    }

    vshm_sem_table_t *tbl = vshm_ensure_sem_table();
    if (!tbl) {
        return -U_ENOMEM;
    }

    uint32_t caller_euid = 0U, caller_egid = 0U;
    vshm_get_euid_egid(&caller_euid, &caller_egid);

    long     ret = -U_EINVAL;
    uint64_t saved_mask;
    uint32_t woke_mask = 0U;
    volatile uint32_t *wake_seq = NULL;

    u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
    vshm_sweep_dead_undos_locked(tbl, &woke_mask);

    vshm_semset_t *set = (real_cmd == U_SEM_STAT || real_cmd == U_SEM_STAT_ANY)
                             ? (tbl->sets[semid].in_use ? &tbl->sets[semid] : NULL)
                             : vshm_find_sem_by_id_locked(tbl, (int)semid);
    if (set == NULL) {
        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        vshm_wake_sem_mask(tbl, woke_mask);
        return -U_EINVAL;
    }

    switch (real_cmd) {
    case U_IPC_RMID:
        if (!vshm_ipc_is_owner_or_root(set->uid, set->cuid, caller_euid)) {
            ret = -U_EPERM;
        } else {
            vshm_clear_undos_for_sem_locked(tbl, (int)set->semid, -1);
            vshm_clear_waiters_for_sem_locked(tbl, (int)set->semid);
            set->in_use = 0U;
            u_atomic_add32_acqrel(&set->seq, 1U);
            wake_seq = &set->seq;
            ret = 0;
        }
        break;

    case U_IPC_SET:
        if (arg == 0) {
            ret = -U_EFAULT;
        } else {
            u_semid64_ds_t in;
            u_memcpy(&in, (const void *)(uintptr_t)arg, sizeof(in));
            if (in.sem_perm.uid == 0xffffffffU || in.sem_perm.gid == 0xffffffffU) {
                ret = -U_EINVAL;
            } else if (!vshm_ipc_is_owner_or_root(set->uid, set->cuid, caller_euid)) {
                ret = -U_EPERM;
            } else {
                set->uid   = in.sem_perm.uid;
                set->gid   = in.sem_perm.gid;
                set->mode  = (uint32_t)in.sem_perm.mode & 0777U;
                set->ctime = vshm_now_sec();
                ret = 0;
            }
        }
        break;

    case U_IPC_STAT:
    case U_SEM_STAT:
    case U_SEM_STAT_ANY:
        if (real_cmd != U_SEM_STAT_ANY &&
            vshm_ipc_check_perm(set->uid, set->gid, set->cuid, set->cgid,
                                set->mode, caller_euid, caller_egid, 4U) < 0) {
            ret = -U_EACCES;
        } else if (arg == 0) {
            ret = -U_EFAULT;
        } else {
            u_semid64_ds_t ds;
            u_memset(&ds, 0, sizeof(ds));
            ds.sem_perm.key  = set->key;
            ds.sem_perm.uid  = set->uid;
            ds.sem_perm.gid  = set->gid;
            ds.sem_perm.cuid = set->cuid;
            ds.sem_perm.cgid = set->cgid;
#if defined(__arm__)
            ds.sem_perm.mode  = (uint16_t)(set->mode & 0777U);
            ds.sem_otime      = (uint32_t)((uint64_t)set->otime & 0xffffffffULL);
            ds.sem_otime_high = (uint32_t)((uint64_t)set->otime >> 32);
            ds.sem_ctime      = (uint32_t)((uint64_t)set->ctime & 0xffffffffULL);
            ds.sem_ctime_high = (uint32_t)((uint64_t)set->ctime >> 32);
            ds.sem_nsems      = (uint32_t)set->nsems;
#else
            ds.sem_perm.mode  = set->mode & 0777U;
            ds.sem_otime      = set->otime;
            ds.sem_ctime      = set->ctime;
            ds.sem_nsems      = (uint64_t)set->nsems;
#endif
            u_memcpy((void *)(uintptr_t)arg, &ds, sizeof(ds));
            ret = (real_cmd == U_IPC_STAT) ? 0L : (long)set->semid;
        }
        break;

    case U_GETPID:
        if (vshm_ipc_check_perm(set->uid, set->gid, set->cuid, set->cgid,
                                set->mode, caller_euid, caller_egid, 4U) < 0) {
            ret = -U_EACCES;
        } else if (semnum < 0 || semnum >= set->nsems) {
            ret = -U_EINVAL;
        } else {
            ret = (long)vshm_to_vpid(set->last_pid);
        }
        break;

    case U_GETVAL:
        if (vshm_ipc_check_perm(set->uid, set->gid, set->cuid, set->cgid,
                                set->mode, caller_euid, caller_egid, 4U) < 0) {
            ret = -U_EACCES;
        } else if (semnum < 0 || semnum >= set->nsems) {
            ret = -U_EINVAL;
        } else {
            ret = (long)set->vals[semnum];
        }
        break;

    case U_SETVAL:
        if (vshm_ipc_check_perm(set->uid, set->gid, set->cuid, set->cgid,
                                set->mode, caller_euid, caller_egid, 2U) < 0) {
            ret = -U_EACCES;
        } else if (semnum < 0 || semnum >= set->nsems) {
            ret = -U_EINVAL;
        } else {
            int val = (int)arg;
            if (val < 0 || val > VSHM_SEMVMX) {
                ret = -U_ERANGE;
            } else {
                set->vals[semnum] = val;
                set->ctime = vshm_now_sec();
                vshm_clear_undos_for_sem_locked(tbl, (int)set->semid, (int)semnum);
                u_atomic_add32_acqrel(&set->seq, 1U);
                wake_seq = &set->seq;
                ret = 0;
            }
        }
        break;

    case U_GETALL:
        if (vshm_ipc_check_perm(set->uid, set->gid, set->cuid, set->cgid,
                                set->mode, caller_euid, caller_egid, 4U) < 0) {
            ret = -U_EACCES;
        } else if (arg == 0) {
            ret = -U_EFAULT;
        } else {
            uint16_t *arr = (uint16_t *)(uintptr_t)arg;
            for (int i = 0; i < set->nsems; i++) {
                arr[i] = (uint16_t)set->vals[i];
            }
            ret = 0;
        }
        break;

    case U_SETALL:
        if (vshm_ipc_check_perm(set->uid, set->gid, set->cuid, set->cgid,
                                set->mode, caller_euid, caller_egid, 2U) < 0) {
            ret = -U_EACCES;
        } else if (arg == 0) {
            ret = -U_EFAULT;
        } else {
            const uint16_t *arr = (const uint16_t *)(uintptr_t)arg;
            int bad = 0;
            for (int i = 0; i < set->nsems; i++) {
                if ((int)arr[i] > VSHM_SEMVMX) {
                    bad = 1;
                    break;
                }
            }
            if (bad) {
                ret = -U_ERANGE;
            } else {
                for (int i = 0; i < set->nsems; i++) {
                    set->vals[i] = (int32_t)arr[i];
                }
                set->ctime = vshm_now_sec();
                vshm_clear_undos_for_sem_locked(tbl, (int)set->semid, -1);
                u_atomic_add32_acqrel(&set->seq, 1U);
                wake_seq = &set->seq;
                ret = 0;
            }
        }
        break;

    case U_GETNCNT:
        if (vshm_ipc_check_perm(set->uid, set->gid, set->cuid, set->cgid,
                                set->mode, caller_euid, caller_egid, 4U) < 0) {
            ret = -U_EACCES;
        } else if (semnum < 0 || semnum >= set->nsems) {
            ret = -U_EINVAL;
        } else {
            ret = (long)vshm_count_waiters_locked(tbl, (int)set->semid, (uint16_t)semnum, 0);
        }
        break;

    case U_GETZCNT:
        if (vshm_ipc_check_perm(set->uid, set->gid, set->cuid, set->cgid,
                                set->mode, caller_euid, caller_egid, 4U) < 0) {
            ret = -U_EACCES;
        } else if (semnum < 0 || semnum >= set->nsems) {
            ret = -U_EINVAL;
        } else {
            ret = (long)vshm_count_waiters_locked(tbl, (int)set->semid, (uint16_t)semnum, 1);
        }
        break;

    default:
        ret = -U_EINVAL;
        break;
    }

    u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
    if (wake_seq != NULL) {
        raw_syscall(U_NR_futex, (long)(uintptr_t)wake_seq,
                    U_FUTEX_WAKE, 0x7fffffffL, 0, 0, 0);
    }
    vshm_wake_sem_mask(tbl, woke_mask);
    return ret;
}

static __attribute__((noinline)) int vshm_semop_check_perm_locked(
    const vshm_semset_t *set,
    const u_sembuf_t    *ops,
    long                 nsops
) {
    uint32_t caller_euid = 0U, caller_egid = 0U;
    vshm_get_euid_egid(&caller_euid, &caller_egid);
    uint32_t req_rwx = 0U;
    for (long i = 0; i < nsops; i++) {
        req_rwx |= (ops[i].sem_op != 0) ? 2U : 4U;
    }
    return vshm_ipc_check_perm(set->uid, set->gid, set->cuid, set->cgid,
                               set->mode, caller_euid, caller_egid, req_rwx);
}

/* Internal semtimedop core with 64-bit monotonic deadline support. */
static long vshm_semtimedop_core(long semid, long sops_ptr, long nsops,
                                 int has_timeout, int64_t rel_sec, int64_t rel_nsec) {
    if (semid <= 0 || nsops <= 0) {
        return -U_EINVAL;
    }
    if (nsops > VSHM_MAX_SEMOPS) {
        return -U_ERANGE;
    }
    if (sops_ptr == 0) {
        return -U_EFAULT;
    }
    if (has_timeout) {
        if (rel_sec < 0 || rel_nsec < 0 || rel_nsec >= 1000000000LL) {
            return -U_EINVAL;
        }
    }

    vshm_sem_table_t *tbl = vshm_ensure_sem_table();
    if (!tbl) {
        return -U_ENOMEM;
    }

    int64_t dl_sec = 0, dl_nsec = 0;
    if (has_timeout) {
        int64_t now_s = 0, now_ns = 0;
        vshm_now_mono(&now_s, &now_ns);
        dl_sec  = now_s + rel_sec;
        dl_nsec = now_ns + rel_nsec;
        if (dl_nsec >= 1000000000LL) {
            dl_sec++;
            dl_nsec -= 1000000000LL;
        }
    }

    const u_sembuf_t *ops = (const u_sembuf_t *)(uintptr_t)sops_ptr;
    int32_t pid = (int32_t)u_host_pid();
    int32_t tid = (int32_t)u_host_tid();

    for (uint32_t attempt = 0; ; attempt++) {
        uint64_t saved_mask;
        uint32_t woke_mask = 0U;
        u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
        vshm_sweep_dead_undos_locked(tbl, &woke_mask);

        vshm_semset_t *set = vshm_find_sem_by_id_locked(tbl, (int)semid);
        if (set == NULL) {
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            vshm_wake_sem_mask(tbl, woke_mask);
            return (attempt == 0U) ? -U_EINVAL : -U_EIDRM;
        }

        if (attempt == 0U && vshm_semop_check_perm_locked(set, ops, nsops) < 0) {
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            vshm_wake_sem_mask(tbl, woke_mask);
            return -U_EACCES;
        }

        /* Validate all semaphore indices first. */
        for (long i = 0; i < nsops; i++) {
            if ((int32_t)ops[i].sem_num >= set->nsems) {
                u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
                vshm_wake_sem_mask(tbl, woke_mask);
                return -U_EINVAL;
            }
        }

        /* Try applying atomically; roll back on block, overflow, or undo error. */
        long failed_idx = -1;
        long fail_err   = 0;
        int  nowait     = 0;
        int  any_change = 0;

        for (long i = 0; i < nsops; i++) {
            uint16_t num = ops[i].sem_num;
            int16_t  op  = ops[i].sem_op;
            int16_t  flg = ops[i].sem_flg;

            if (op > 0) {
                int32_t nv = set->vals[num] + (int32_t)op;
                if (nv > VSHM_SEMVMX) {
                    failed_idx = i;
                    fail_err   = -U_ERANGE;
                    break;
                }
                set->vals[num] = nv;
                any_change = 1;
            } else if (op < 0) {
                int32_t nv = set->vals[num] + (int32_t)op;
                if (nv < 0) {
                    failed_idx = i;
                    fail_err   = -U_EAGAIN;
                    nowait     = (flg & U_IPC_NOWAIT) ? 1 : 0;
                    break;
                }
                set->vals[num] = nv;
                any_change = 1;
            } else {
                if (set->vals[num] != 0) {
                    failed_idx = i;
                    fail_err   = -U_EAGAIN;
                    nowait     = (flg & U_IPC_NOWAIT) ? 1 : 0;
                    break;
                }
            }
        }

        /* Cumulative multi-op SEM_UNDO dry-run validation!
         * Aggregate cumulative deltas per unique sem_num across the entire batch,
         * verify EVERY cumulative adj stays within [-SEMVMX, +SEMVMX], AND verify
         * total net new undo slots fit in tbl->undos[] BEFORE committing. */
        uint16_t undo_nums[VSHM_MAX_SEMOPS];
        int32_t  undo_deltas[VSHM_MAX_SEMOPS];
        uint8_t  undo_frees[VSHM_MAX_SEMOPS];
        int      n_undo_uniq = 0;

        if (failed_idx < 0) {
            for (long i = 0; i < nsops; i++) {
                if ((ops[i].sem_flg & U_SEM_UNDO) && ops[i].sem_op != 0) {
                    uint16_t num = ops[i].sem_num;
                    int32_t  del = -(int32_t)ops[i].sem_op;
                    int found_k = -1;
                    for (int k = 0; k < n_undo_uniq; k++) {
                        if (undo_nums[k] == num) {
                            found_k = k;
                            break;
                        }
                    }
                    if (found_k >= 0) {
                        undo_deltas[found_k] += del;
                    } else {
                        undo_nums[n_undo_uniq]   = num;
                        undo_deltas[n_undo_uniq] = del;
                        undo_frees[n_undo_uniq]  = 0U;
                        n_undo_uniq++;
                    }
                }
            }

            if (n_undo_uniq > 0) {
                int free_slots = 0;
                for (int u = 0; u < VSHM_MAX_UNDOS; u++) {
                    if (!tbl->undos[u].in_use) {
                        free_slots++;
                    }
                }
                int need_slots = 0;
                for (int k = 0; k < n_undo_uniq; k++) {
                    if (undo_deltas[k] == 0) {
                        continue;
                    }
                    int existing = -1;
                    for (int u = 0; u < VSHM_MAX_UNDOS; u++) {
                        if (tbl->undos[u].in_use &&
                            tbl->undos[u].semid == (int32_t)semid &&
                            tbl->undos[u].pid == pid &&
                            tbl->undos[u].sem_num == undo_nums[k]) {
                            existing = u;
                            break;
                        }
                    }
                    if (existing >= 0) {
                        int32_t nv = (int32_t)tbl->undos[existing].adj + undo_deltas[k];
                        if (nv < -VSHM_SEMVMX || nv > VSHM_SEMVMX) {
                            failed_idx = nsops;
                            fail_err   = -U_ERANGE;
                            break;
                        }
                        if (nv == 0) {
                            undo_frees[k] = 1U;
                            free_slots++;
                        }
                    } else {
                        if (undo_deltas[k] < -VSHM_SEMVMX || undo_deltas[k] > VSHM_SEMVMX) {
                            failed_idx = nsops;
                            fail_err   = -U_ERANGE;
                            break;
                        }
                        need_slots++;
                    }
                }
                if (failed_idx < 0 && need_slots > free_slots) {
                    failed_idx = nsops;
                    fail_err   = -U_ENOMEM;
                }
            }
        }

        if (failed_idx < 0) {
            /* Commit frees first (nv == 0) so slots are recycled before allocations,
             * and propagate any unexpected error defensively. */
            int commit_err = 0;
            int committed = 0;
            for (int pass = 0; pass < 2 && commit_err == 0; pass++) {
                for (int k = 0; k < n_undo_uniq; k++) {
                    if (undo_deltas[k] == 0) continue;
                    if ((pass == 0 && !undo_frees[k]) || (pass == 1 && undo_frees[k])) continue;
                    int uerr = vshm_undo_adjust_locked(tbl, (int)semid, pid,
                                                       undo_nums[k], undo_deltas[k], 1);
                    if (uerr < 0) {
                        commit_err = uerr;
                        break;
                    }
                    committed++;
                }
            }
            if (commit_err < 0) {
                /* Roll back any already-committed undo entries and semaphore values. */
                int undone = 0;
                for (int pass = 0; pass < 2 && undone < committed; pass++) {
                    for (int k = 0; k < n_undo_uniq && undone < committed; k++) {
                        if (undo_deltas[k] == 0) continue;
                        if ((pass == 0 && !undo_frees[k]) || (pass == 1 && undo_frees[k])) continue;
                        vshm_undo_adjust_locked(tbl, (int)semid, pid,
                                                undo_nums[k], -undo_deltas[k], 1);
                        undone++;
                    }
                }
                failed_idx = nsops;
                fail_err   = (long)commit_err;
            }
        }

        if (failed_idx < 0) {
            set->last_pid = pid;
            set->otime    = vshm_now_sec();
            volatile uint32_t *wake_seq = NULL;
            if (any_change) {
                u_atomic_add32_acqrel(&set->seq, 1U);
                wake_seq = &set->seq;
            }
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            if (wake_seq != NULL) {
                raw_syscall(U_NR_futex, (long)(uintptr_t)wake_seq,
                            U_FUTEX_WAKE, 0x7fffffffL, 0, 0, 0);
            }
            vshm_wake_sem_mask(tbl, woke_mask);
            return 0;
        }

        /* Roll back partial updates from 0..failed_idx-1. */
        for (long j = failed_idx - 1; j >= 0; j--) {
            if (ops[j].sem_op != 0) {
                set->vals[ops[j].sem_num] -= (int32_t)ops[j].sem_op;
            }
        }

        if (fail_err != -U_EAGAIN || nowait) {
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
            vshm_wake_sem_mask(tbl, woke_mask);
            return fail_err;
        }

        /* Compute remaining time before sleeping. */
        u_timespec_t wts;
        wts.tv_sec  = 0;
        wts.tv_nsec = 50000000L; /* 50 ms periodic wakeup for dead-PID SEM_UNDO sweep */

        if (has_timeout) {
            int64_t now_s = 0, now_ns = 0;
            vshm_now_mono(&now_s, &now_ns);
            int64_t rem_s  = dl_sec - now_s;
            int64_t rem_ns = dl_nsec - now_ns;
            if (rem_ns < 0) {
                rem_s--;
                rem_ns += 1000000000LL;
            }
            if (rem_s < 0 || (rem_s == 0 && rem_ns <= 0)) {
                u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
                vshm_wake_sem_mask(tbl, woke_mask);
                return -U_EAGAIN;
            }
            if (rem_s == 0 && rem_ns < 50000000LL) {
                wts.tv_nsec = (long)rem_ns;
            }
        }

        uint32_t wait_seq  = u_atomic_load32_acq(&set->seq);
        uint16_t block_num = ops[failed_idx].sem_num;
        int      wait_zero = (ops[failed_idx].sem_op == 0) ? 1 : 0;
        volatile uint32_t *seq_ptr = &set->seq;

        int wslot = vshm_register_waiter_locked(tbl, (int)semid, pid, tid,
                                                block_num, wait_zero);

        u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        vshm_wake_sem_mask(tbl, woke_mask);

        /* Real kernel futex wait (shared across processes via MAP_SHARED). */
        long fr = raw_syscall(U_NR_futex, (long)(uintptr_t)seq_ptr,
                              U_FUTEX_WAIT, (long)wait_seq,
                              (long)(uintptr_t)&wts, 0, 0);
        if (fr == -U_ENOSYS) {
            u_timespec_t nts = {0, (wts.tv_nsec < 2000000L) ? wts.tv_nsec : 2000000L};
            fr = raw_syscall(U_NR_nanosleep, (long)(uintptr_t)&nts, 0, 0, 0, 0, 0);
        }

        /* Clear waiter registration. */
        if (wslot >= 0) {
            u_shared_futex_lock(&tbl->lock_owner, &saved_mask);
            if (tbl->waiters[wslot].in_use &&
                tbl->waiters[wslot].pid == pid &&
                tbl->waiters[wslot].tid == tid) {
                tbl->waiters[wslot].in_use = 0U;
            }
            u_shared_futex_unlock(&tbl->lock_owner, saved_mask);
        }

        if (fr == -U_EINTR) {
            return -U_EINTR;
        }
    }
}

long vshm_semtimedop(long semid, long sops, long nsops, long timeout_ptr) {
    if (timeout_ptr != 0) {
        u_timespec_t ts;
        u_memcpy(&ts, (const void *)(uintptr_t)timeout_ptr, sizeof(ts));
        return vshm_semtimedop_core(semid, sops, nsops, 1,
                                    (int64_t)ts.tv_sec, (int64_t)ts.tv_nsec);
    }
    return vshm_semtimedop_core(semid, sops, nsops, 0, 0, 0);
}

long vshm_semtimedop_time64(long semid, long sops, long nsops, long timeout64_ptr) {
    if (timeout64_ptr != 0) {
        u_timespec64_t ts64;
        u_memcpy(&ts64, (const void *)(uintptr_t)timeout64_ptr, sizeof(ts64));
        return vshm_semtimedop_core(semid, sops, nsops, 1, ts64.tv_sec, ts64.tv_nsec);
    }
    return vshm_semtimedop_core(semid, sops, nsops, 0, 0, 0);
}

long vshm_semop(long semid, long sops, long nsops) {
    return vshm_semtimedop(semid, sops, nsops, 0);
}

int vshm_collect_internal_vmas(ulexec_vma_range_t *out, int cap) {
    if (!out || cap <= 0) {
        return 0;
    }
    int n = 0;
    size_t pg = g_state.page_size ? g_state.page_size : 4096U;
    vshm_shm_table_t *stbl = g_shm_tbl;
    if (stbl != NULL && n < cap) {
        size_t sz = (sizeof(vshm_shm_table_t) + pg - 1U) & ~(pg - 1U);
        out[n].start = (uintptr_t)stbl;
        out[n].end   = (uintptr_t)stbl + sz;
        n++;
    }
    vshm_sem_table_t *mtbl = g_sem_tbl;
    if (mtbl != NULL && n < cap) {
        size_t sz = (sizeof(vshm_sem_table_t) + pg - 1U) & ~(pg - 1U);
        out[n].start = (uintptr_t)mtbl;
        out[n].end   = (uintptr_t)mtbl + sz;
        n++;
    }
    return n;
}
