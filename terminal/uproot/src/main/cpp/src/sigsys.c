/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

#include "ulexec.h"

/* =========================================================================
 * AArch64 Linux Signal & Kernel Struct ABI (Verified on Host)
 *   ucontext_t:
 *     uc_mcontext.regs[0..30] @ offset 184 (uint64_t[31])
 *     uc_mcontext.sp          @ offset 432
 *     uc_mcontext.pc          @ offset 440
 *   stack_t (24 bytes):
 *     ss_sp @ 0, ss_flags @ 8, ss_size @ 16
 *   struct kernel_sigaction (32 bytes, sigsetsize = 8):
 *     sa_handler @ 0, sa_flags @ 8, sa_restorer @ 16, sa_mask @ 24
 *   struct stat (128 bytes):
 *     st_mode @ 16 (u32), st_uid @ 24 (u32), st_gid @ 28 (u32)
 *   struct statx (256 bytes):
 *     stx_uid @ 20 (u32), stx_gid @ 24 (u32)
 *   struct utsname (390 bytes):
 *     release @ 130 (65 bytes)
 *   struct sockaddr_in (16 bytes):
 *     sin_family @ 0 (u16), sin_port @ 2 (u16 BE), sin_addr @ 4 (u32 BE)
 * ========================================================================= */

#define U_SIGSYS            31
#define U_SA_SIGINFO        0x00000004UL
#define U_SA_RESTORER       0x04000000UL
#define U_SA_ONSTACK        0x08000000UL
#define U_SA_NODEFER        0x40000000UL

#define U_O_EXCL            0200
#define U_S_IFMT            0170000U
#define U_S_IFCHR           0020000U
#define U_S_IFDIR           0040000U
#define U_S_IFBLK           0060000U
#define U_S_IFREG           0100000U
#define U_S_IFLNK           0120000U
#define U_S_IFSOCK          0140000U
#define U_X_OK              1

#define U_CLOSE_RANGE_UNSHARE 2U
#define U_CLOSE_RANGE_CLOEXEC 4U
#define U_F_SETLK           6
#define U_F_SETLKW          7
#define U_LOCK_SH           1L
#define U_LOCK_NB           4L
#define U_FD_CLOEXEC        1
#define U_W_OK              2
#define U_SI_TIMER          (-2)
#ifndef U_CLONE_VFORK
#define U_CLONE_VFORK       0x00004000UL
#endif

#if defined(__aarch64__)
#define U_UCTX_REGS_OFFSET    184U
#define U_UCTX_SIGMASK_OFFSET 40U
#define U_SIGINFO_PID_OFFSET  16U
#define U_SIGINFO_UID_OFFSET  20U
#elif defined(__x86_64__)
#define U_UCTX_GREGS_OFFSET   40U
#define U_UCTX_SIGMASK_OFFSET 296U
#define U_SIGINFO_PID_OFFSET  16U
#define U_SIGINFO_UID_OFFSET  20U
#define U_X64_REG_R8          0
#define U_X64_REG_R9          1
#define U_X64_REG_R10         2
#define U_X64_REG_R12         4
#define U_X64_REG_R13         5
#define U_X64_REG_R14         6
#define U_X64_REG_R15         7
#define U_X64_REG_RDI         8
#define U_X64_REG_RSI         9
#define U_X64_REG_RBP         10
#define U_X64_REG_RBX         11
#define U_X64_REG_RDX         12
#define U_X64_REG_RAX         13
#define U_X64_REG_RSP         15
#define U_X64_REG_RIP         16
#elif defined(__arm__)
#define U_UCTX_SC_OFFSET      20U
#define U_UCTX_SIGMASK_OFFSET 104U
#define U_SIGINFO_PID_OFFSET  12U
#define U_SIGINFO_UID_OFFSET  16U
#define U_ARM_SC_R0           3
#define U_ARM_SC_R1           4
#define U_ARM_SC_R2           5
#define U_ARM_SC_R3           6
#define U_ARM_SC_R4           7
#define U_ARM_SC_R5           8
#define U_ARM_SC_R7           10
#define U_ARM_SC_SP           16
#define U_ARM_SC_LR           17
#define U_ARM_SC_PC           18
#define U_ARM_SC_CPSR         19
#endif

#define U_STATX_UID_OFFSET  20U
#define U_STATX_GID_OFFSET  24U
#define U_STATX_MODE_OFFSET 28U
#define U_UTS_REL_OFFSET    130U
#define U_UTS_REL_SIZE      65U

#if defined(__aarch64__)
/* AArch64 clone() trampoline in .trampoline for Tier-1 SUD safe thread handoff. */
__asm__(
    ".pushsection .trampoline, \"ax\", %progbits\n"
    ".balign 4\n"
    ".globl raw_clone_trampoline\n"
    ".type raw_clone_trampoline, %function\n"
    "raw_clone_trampoline:\n"
    "    mov     x8, #220\n"
    "    svc     #0\n"
    "    cbnz    x0, 1f\n"
    "    ldr     x0, [sp, #272]\n"
    "    cbz     x0, 2f\n"
    "    mov     x1, xzr\n"
    "    mov     x8, #132\n"
    "    svc     #0\n"
    "2:\n"
    "    mov     x0, #2\n"
    "    add     x1, sp, #264\n"
    "    mov     x2, xzr\n"
    "    mov     x3, #8\n"
    "    mov     x8, #135\n"
    "    svc     #0\n"
    "    mov     x16, sp\n"
    "    ldp     x0,  x1,  [x16, #0]\n"
    "    ldp     x2,  x3,  [x16, #16]\n"
    "    ldp     x4,  x5,  [x16, #32]\n"
    "    ldp     x6,  x7,  [x16, #48]\n"
    "    ldp     x8,  x9,  [x16, #64]\n"
    "    ldp     x10, x11, [x16, #80]\n"
    "    ldp     x12, x13, [x16, #96]\n"
    "    ldp     x14, x15, [x16, #112]\n"
    "    ldp     x18, x19, [x16, #144]\n"
    "    ldp     x20, x21, [x16, #160]\n"
    "    ldp     x22, x23, [x16, #176]\n"
    "    ldp     x24, x25, [x16, #192]\n"
    "    ldp     x26, x27, [x16, #208]\n"
    "    ldp     x28, x29, [x16, #224]\n"
    "    ldr     x30,      [x16, #240]\n"
    "    ldr     x17,      [x16, #248]\n"
    "    ldr     x16,      [x16, #256]\n"
    "    mov     sp,  x16\n"
    /* VERIFY-ON-DEVICE(armv9-bti/android-15+): ret x17 sets PSTATE.BTYPE=0b00 so resuming PROT_BTI libc __clone() post-svc PC never faults SIGILL. */
    "    ret     x17\n"
    "1:\n"
    "    ret\n"
    ".size raw_clone_trampoline, .-raw_clone_trampoline\n"
    ".popsection\n"
);
#endif

#if defined(__arm__)
typedef struct {
    void  *ss_sp;
    int    ss_flags;
    size_t ss_size;
} u_stack_t;

typedef struct {
    void    (*sa_handler_fn)(int, void *, void *);
    uint32_t  sa_flags;
    void    (*sa_restorer)(void);
    uint32_t  sa_mask_lo;
    uint32_t  sa_mask_hi;
} u_kernel_sigaction_t;
#else
typedef struct {
    void  *ss_sp;
    int    ss_flags;
    int    _pad;
    size_t ss_size;
} u_stack_t;

typedef struct {
    void    (*sa_handler_fn)(int, void *, void *);
    uint64_t  sa_flags;
    void    (*sa_restorer)(void);
    uint64_t  sa_mask;
} u_kernel_sigaction_t;
#endif

/* 64 KB aligned alternate signal stack for the main thread. */
static uint8_t g_main_altstack[65536] __attribute__((aligned(16)));

/* Dedicated per-vfork alternate signal stacks (4 concurrent slots in .bss, 0 B on disk).
 * Allows CLONE_VFORK|CLONE_VM (e.g. glibc/Python/Node/Cargo posix_spawn) to run safely
 * without clobbering parent's live sigsys_handler frame on g_main_altstack! */
#define ULEXEC_VFORK_SLOTS 4
static uint8_t           g_vfork_altstacks[ULEXEC_VFORK_SLOTS][32768] __attribute__((aligned(16)));
static u_stack_t         g_vfork_ss[ULEXEC_VFORK_SLOTS];
static volatile uint32_t g_vfork_slot_busy[ULEXEC_VFORK_SLOTS];
static volatile uint32_t g_vfork_parent_pids[ULEXEC_VFORK_SLOTS];
static void *volatile    g_vfork_mmap_bufs[ULEXEC_VFORK_SLOTS];
static volatile size_t   g_vfork_mmap_szs[ULEXEC_VFORK_SLOTS];

/* Tracks host PID that created a CLONE_THREAD sibling (0-syscall single-thread check). */
static volatile uint32_t g_thread_clone_pid = 0U;

/* Bitmask of guest signals (1..64, excluding SIGSYS) that installed custom handlers. */
static volatile uint64_t g_guest_caught_sigmask = 0ULL;

/* Wave 2 #8: Saved guest SIGSYS disposition (e.g. Firefox/Chromium Trap::SigSys)
 * for accurate rt_sigaction(SIGSYS) readback and zero-syscall re-entrant chaining. */
static u_kernel_sigaction_t g_guest_sigsys_act;
static volatile uint32_t    g_guest_sigsys_installed = 0U;

/* Live thread-count probe via /proc/self/status (Threads: > 1).
 * Marked noinline to add 0 B to sigsys_handler's stack frame; called only on
 * execve() and seccomp()/prctl(PR_SET_SECCOMP) (never on hot paths). */
static __attribute__((noinline)) int sigsys_is_multithreaded(void) {
    uint32_t pid = u_host_pid();
    uint32_t tid = u_host_tid();
    if (tid != pid) {
        return 1;
    }
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD,
                          (long)(uintptr_t)"/proc/self/status",
                          U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return 1; /* Fail safe: avoid unsafe in-place unmap or sibling seccomp leak. */
    }
    char buf[1024];
    size_t carry = 0U;
    size_t total = 0U;
    int result = -1;
    while (total < 8192U && result < 0) {
        long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)(buf + carry),
                              (long)(sizeof(buf) - 1U - carry), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            break;
        }
        total += (size_t)nr;
        size_t valid = carry + (size_t)nr;
        buf[valid] = '\0';
        size_t start = 0U;
        for (size_t i = 0U; i < valid; i++) {
            if (buf[i] == '\n') {
                size_t llen = i - start;
                if (llen >= 8U && u_memcmp(buf + start, "Threads:", 8U) == 0) {
                    const char *p = buf + start + 8U;
                    const char *end = buf + i;
                    while (p < end && (*p == ' ' || *p == '\t')) p++;
                    uint32_t tc = 0U;
                    int any = 0;
                    while (p < end && *p >= '0' && *p <= '9') {
                        tc = tc * 10U + (uint32_t)(*p - '0');
                        any = 1;
                        p++;
                    }
                    result = (!any || tc > 1U) ? 1 : 0;
                    break;
                }
                start = i + 1U;
            }
        }
        if (result >= 0) {
            break;
        }
        if (start < valid) {
            size_t rem = valid - start;
            if (rem >= sizeof(buf) - 64U) {
                carry = 0U;
            } else {
                u_memmove(buf, buf + start, rem);
                carry = rem;
            }
        } else {
            carry = 0U;
        }
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (result >= 0) {
        return result;
    }
    uint32_t mp = u_atomic_load32_acq(&g_thread_clone_pid);
    return (mp != 0U && mp == pid) ? 1 : 0;
}

static inline void sigsys_set_uctx_ret(void *uctx, long val) {
#if defined(__aarch64__)
    uint64_t *regs = (uint64_t *)(void *)((uint8_t *)uctx + U_UCTX_REGS_OFFSET);
    regs[0] = (uint64_t)val;
#elif defined(__x86_64__)
    uint64_t *gregs = (uint64_t *)(void *)((uint8_t *)uctx + U_UCTX_GREGS_OFFSET);
    gregs[U_X64_REG_RAX] = (uint64_t)val;
#elif defined(__arm__)
    uint32_t *sc_regs = (uint32_t *)(void *)((uint8_t *)uctx + U_UCTX_SC_OFFSET);
    sc_regs[U_ARM_SC_R0] = (uint32_t)val;
#endif
}

static inline uint64_t sigsys_get_uctx_pc(const void *uctx) {
#if defined(__aarch64__)
    const uint64_t *regs = (const uint64_t *)(const void *)((const uint8_t *)uctx + U_UCTX_REGS_OFFSET);
    return regs[32];
#elif defined(__x86_64__)
    const uint64_t *gregs = (const uint64_t *)(const void *)((const uint8_t *)uctx + U_UCTX_GREGS_OFFSET);
    return gregs[U_X64_REG_RIP];
#elif defined(__arm__)
    const uint32_t *sc_regs = (const uint32_t *)(const void *)((const uint8_t *)uctx + U_UCTX_SC_OFFSET);
    return (uint64_t)sc_regs[U_ARM_SC_PC];
#endif
}

static inline void sigsys_extract_args(
    const void *uctx,
    long *a0, long *a1, long *a2, long *a3, long *a4, long *a5
);

static __attribute__((noinline)) void sigsys_kill_self_sigsys(int kill_process) {
    u_kernel_sigaction_t dfl;
    u_memset(&dfl, 0, sizeof(dfl));
    raw_syscall(U_NR_rt_sigaction, U_SIGSYS, (long)(uintptr_t)&dfl, 0, 8, 0, 0);
    long pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    if (kill_process) {
        raw_syscall(U_NR_kill, pid, U_SIGSYS, 0, 0, 0, 0);
    } else {
        long tid = raw_syscall(U_NR_gettid, 0, 0, 0, 0, 0, 0);
        raw_syscall(U_NR_tgkill, pid, tid, U_SIGSYS, 0, 0, 0);
    }
    raw_syscall(kill_process ? U_NR_exit_group : U_NR_exit, 128 + U_SIGSYS, 0, 0, 0, 0, 0);
}

/* Wave 2 #8: Outlined zero-syscall inner seccomp / guest SIGSYS dispatcher.
 * Called ONLY after Guard 1 (pc == raw_syscall_svc_end) and ONLY when a guest
 * SIGSYS handler or >=1 inner seccomp-BPF filter is active (0 B stack impact on
 * sigsys_handler's frame). Returns 1 if handled, 0 to continue to uProot dispatch. */
static __attribute__((noinline)) int sigsys_handle_inner_seccomp(
    int sig, void *info, void *uctx
) {
    int32_t si_errno = 0;
    int32_t si_code  = 0;
    if (info != NULL) {
        const uint8_t *sib = (const uint8_t *)info;
        u_memcpy(&si_errno, sib + 4U, sizeof(si_errno));
        u_memcpy(&si_code,  sib + 8U, sizeof(si_code));
    }

    /* Non-seccomp / non-SUD SIGSYS (e.g. explicit kill/tgkill(SIGSYS)):
     * never dispatch into syscall emulation. */
    if (info != NULL && si_code != 1 /* SYS_SECCOMP */ && si_code != 2 /* SYS_USER_DISPATCH */) {
        void (*fn)(int, void *, void *) = g_guest_sigsys_act.sa_handler_fn;
        if ((uintptr_t)fn > 1U) {
            if (g_guest_sigsys_act.sa_flags & 0x80000000UL /* SA_RESETHAND */) {
                u_memset(&g_guest_sigsys_act, 0, sizeof(g_guest_sigsys_act));
                u_atomic_store32_rel(&g_guest_sigsys_installed, 0U);
            }
            fn(sig, info, uctx);
        }
        return 1;
    }

    if (si_code != 1 /* SYS_SECCOMP */) {
        return 0;
    }

    uint16_t tag = (uint16_t)((uint32_t)si_errno & 0xffffU);
    uint32_t has_inner = u_atomic_load32_acq(&g_inner_bpf_count);

    /* Fast-path: inner guest SECCOMP_RET_TRAP | non-zero tag (Chromium/Firefox
     * Trap::Registry uses trap IDs 1..N, never 0 and never 0x554C).
     * ZERO syscalls, ZERO locks: chain straight to guest SIGSYS handler! */
    if (tag != UPROOT_TRAP_TAG && tag != 0U) {
        void (*fn)(int, void *, void *) = g_guest_sigsys_act.sa_handler_fn;
        if ((uintptr_t)fn > 1U) {
            if (g_guest_sigsys_act.sa_flags & 0x80000000UL /* SA_RESETHAND */) {
                u_memset(&g_guest_sigsys_act, 0, sizeof(g_guest_sigsys_act));
                u_atomic_store32_rel(&g_guest_sigsys_installed, 0U);
            }
            fn(sig, info, uctx);
            return 1;
        }
        if ((uintptr_t)fn == 1U /* SIG_IGN */) {
            return 1;
        }
        sigsys_kill_self_sigsys(1);
        return 1;
    }

    if (has_inner == 0U) {
        /* No inner guest BPF installed: tag==0 is Android parent seccomp trap
         * (e.g. mq_open, mseal, faccessat2, openat2, mount) -> uProot handles it. */
        return 0;
    }

    /* Evaluate stacked inner guest BPF filters to:
     *   - Enforce inner RET_ERRNO / RET_KILL on outer-trapped syscalls (fixes
     *     kernel RET_TRAP(0x30000) < RET_ERRNO(0x50000) precedence!).
     *   - Disambiguate inner RET_TRAP|0 from Android parent RET_TRAP|0. */
    long nr = 0, a0 = 0, a1 = 0, a2 = 0, a3 = 0, a4 = 0, a5 = 0;
#if defined(__aarch64__)
    const uint64_t *regs = (const uint64_t *)(const void *)((const uint8_t *)uctx + U_UCTX_REGS_OFFSET);
    nr = (long)regs[8];
#elif defined(__x86_64__)
    const uint64_t *gregs = (const uint64_t *)(const void *)((const uint8_t *)uctx + U_UCTX_GREGS_OFFSET);
    nr = (long)gregs[U_X64_REG_RAX];
#elif defined(__arm__)
    const uint32_t *sc_regs = (const uint32_t *)(const void *)((const uint8_t *)uctx + U_UCTX_SC_OFFSET);
    nr = (long)sc_regs[U_ARM_SC_R7];
#endif
    sigsys_extract_args(uctx, &a0, &a1, &a2, &a3, &a4, &a5);

    uint32_t act = 0x7fff0000U;
    uint64_t pc  = sigsys_get_uctx_pc(uctx);
    if (!seccomp_chain_eval(nr, pc, (uint64_t)a0, (uint64_t)a1, (uint64_t)a2,
                            (uint64_t)a3, (uint64_t)a4, (uint64_t)a5, &act)) {
        return 0;
    }

    uint32_t cls = act & 0xffff0000U;
    if (cls == 0x00030000U /* SECCOMP_RET_TRAP */) {
        void (*fn)(int, void *, void *) = g_guest_sigsys_act.sa_handler_fn;
        if ((uintptr_t)fn > 1U) {
            if (g_guest_sigsys_act.sa_flags & 0x80000000UL /* SA_RESETHAND */) {
                u_memset(&g_guest_sigsys_act, 0, sizeof(g_guest_sigsys_act));
                u_atomic_store32_rel(&g_guest_sigsys_installed, 0U);
            }
            fn(sig, info, uctx);
            return 1;
        }
        if ((uintptr_t)fn == 1U /* SIG_IGN */) {
            return 1;
        }
        sigsys_kill_self_sigsys(1);
        return 1;
    }
    if (cls == 0x00050000U /* SECCOMP_RET_ERRNO */) {
        uint32_t ev = act & 0xffffU;
        if (ev > 4095U) {
            ev = 4095U;
        }
        sigsys_set_uctx_ret(uctx, -(long)ev);
        return 1;
    }
    if (cls == 0x80000000U /* SECCOMP_RET_KILL_PROCESS */) {
        sigsys_kill_self_sigsys(1);
        return 1;
    }
    if (cls == 0x00000000U /* SECCOMP_RET_KILL_THREAD */) {
        sigsys_kill_self_sigsys(0);
        return 1;
    }
    return 0;
}

static inline int sigsys_is_vfork_child(void) {
    if (u_atomic_load32_acq(&g_state.vfork_active) == 0U) {
        return 0;
    }
    uint32_t cur_pid = u_host_pid();
    for (int i = 0; i < ULEXEC_VFORK_SLOTS; i++) {
        uint32_t ppid = u_atomic_load32_acq(&g_vfork_parent_pids[i]);
        if (ppid != 0U && ppid == cur_pid) {
            return 0;
        }
    }
    return 1;
}

static __attribute__((noinline)) void sigsys_vfork_note_mmap(void *buf, size_t sz) {
    if (u_atomic_load32_acq(&g_state.vfork_active) == 0U) {
        return;
    }
    for (int i = 0; i < ULEXEC_VFORK_SLOTS; i++) {
        if (u_atomic_load32_acq(&g_vfork_slot_busy[i]) != 0U) {
            if (buf != NULL && g_vfork_mmap_bufs[i] == NULL) {
                g_vfork_mmap_szs[i]  = sz;
                g_vfork_mmap_bufs[i] = buf;
                return;
            } else if (buf == NULL && g_vfork_mmap_bufs[i] != NULL) {
                g_vfork_mmap_bufs[i] = NULL;
                g_vfork_mmap_szs[i]  = 0U;
                return;
            }
        }
    }
}

/* W6-1: Helpers to read/temporarily restore the guest's pre-SIGSYS signal mask
 * (stored in ucontext->uc_sigmask) while keeping SIGSYS/SIGKILL/SIGSTOP unmasked. */
static inline uint64_t sigsys_guest_sigmask_from_uctx(const void *uctx) {
    uint64_t m = 0ULL;
    u_memcpy(&m, (const uint8_t *)uctx + U_UCTX_SIGMASK_OFFSET, sizeof(m));
    m &= ~((1ULL << (U_SIGSYS - 1)) |
           (1ULL << (9 - 1)) |
           (1ULL << (19 - 1)));
    return m;
}

static inline int sigsys_enter_guest_sigmask(const void *uctx, uint64_t *saved_hmask) {
    if (!uctx) {
        return 0;
    }
    uint64_t guest_mask = sigsys_guest_sigmask_from_uctx(uctx);
    return (raw_syscall(U_NR_rt_sigprocmask, U_SIG_SETMASK,
                        (long)(uintptr_t)&guest_mask,
                        (long)(uintptr_t)saved_hmask, 8, 0, 0) == 0) ? 1 : 0;
}

static inline void sigsys_leave_guest_sigmask(int restored, uint64_t saved_hmask) {
    if (restored) {
        raw_syscall(U_NR_rt_sigprocmask, U_SIG_SETMASK,
                    (long)(uintptr_t)&saved_hmask, 0, 8, 0, 0);
    }
}

static inline void sigsys_extract_args(
    const void *uctx,
    long *a0, long *a1, long *a2, long *a3, long *a4, long *a5
) {
#if defined(__aarch64__)
    const uint64_t *regs = (const uint64_t *)(const void *)((const uint8_t *)uctx + U_UCTX_REGS_OFFSET);
    *a0 = (long)regs[0];
    *a1 = (long)regs[1];
    *a2 = (long)regs[2];
    *a3 = (long)regs[3];
    *a4 = (long)regs[4];
    *a5 = (long)regs[5];
#elif defined(__x86_64__)
    const uint64_t *gregs = (const uint64_t *)(const void *)((const uint8_t *)uctx + U_UCTX_GREGS_OFFSET);
    *a0 = (long)gregs[U_X64_REG_RDI];
    *a1 = (long)gregs[U_X64_REG_RSI];
    *a2 = (long)gregs[U_X64_REG_RDX];
    *a3 = (long)gregs[U_X64_REG_R10];
    *a4 = (long)gregs[U_X64_REG_R8];
    *a5 = (long)gregs[U_X64_REG_R9];
#elif defined(__arm__)
    const uint32_t *sc_regs = (const uint32_t *)(const void *)((const uint8_t *)uctx + U_UCTX_SC_OFFSET);
    *a0 = (long)sc_regs[U_ARM_SC_R0];
    *a1 = (long)sc_regs[U_ARM_SC_R1];
    *a2 = (long)sc_regs[U_ARM_SC_R2];
    *a3 = (long)sc_regs[U_ARM_SC_R3];
    *a4 = (long)sc_regs[U_ARM_SC_R4];
    *a5 = (long)sc_regs[U_ARM_SC_R5];
#endif
}

static inline int is_space_tab(char c) {
    return c == ' ' || c == '\t';
}

/* Append a NUL-terminated string into a linear arena buffer. */
static char *arena_strdup(char *arena, size_t arena_cap, size_t *arena_used, const char *s) {
    size_t len = u_strlen(s);
    if (*arena_used + len + 1 > arena_cap) {
        return NULL;
    }
    char *dst = arena + *arena_used;
    u_memcpy(dst, s, len + 1);
    *arena_used += len + 1;
    return dst;
}

/* Build "/proc/self/fd/<fd>" into buf (buf_sz >= 32). */
static void fmt_proc_fd(int fd, char *buf, size_t buf_sz) {
    static const char prefix[] = "/proc/self/fd/";
    size_t plen = sizeof(prefix) - 1;
    if (buf_sz <= plen + 12) {
        if (buf_sz > 0) buf[0] = '\0';
        return;
    }
    u_memcpy(buf, prefix, plen);
    u_fmt_int(fd, buf + plen, buf_sz - plen);
}

/* Check if normalized virtual path refers to our own /proc/<self|pid|1>/exe. */
static int is_proc_self_exe(const char *vpath) {
    if (u_strcmp(vpath, "/proc/self/exe") == 0 ||
        u_strcmp(vpath, "/proc/thread-self/exe") == 0) {
        return 1;
    }
    if (u_strncmp(vpath, "/proc/", 6) == 0) {
        long pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
        if (pid > 0) {
            if (g_state.init_pid > 0 && pid == (long)g_state.init_pid &&
                u_strcmp(vpath, "/proc/1/exe") == 0) {
                return 1;
            }
            char expected[40];
            u_memcpy(expected, "/proc/", 6);
            u_fmt_int((int)pid, expected + 6, 20);
            size_t len = u_strlen(expected);
            u_memcpy(expected + len, "/exe", 5);
            if (u_strcmp(vpath, expected) == 0) {
                return 1;
            }
        }
    }
    return 0;
}

/* Helper for mknodat/mknod: never forge regular files for S_IFCHR/S_IFBLK when unprivileged. */
static long handle_mknodat_host(const char *host_path, long mode, long dev) {
    long r = raw_syscall(U_NR_mknodat, U_AT_FDCWD,
                         (long)(uintptr_t)host_path, mode, dev, 0, 0);
    if (r == -U_EPERM || r == -U_EACCES) {
        uint32_t ftype = (uint32_t)mode & U_S_IFMT;
        if (ftype == U_S_IFCHR || ftype == U_S_IFBLK) {
            return -U_EPERM;
        }
    }
    return r;
}

/* Decide whether vproc_try_stat/statx may handle vpath when AT_SYMLINK_NOFOLLOW is set.
 * Avoids overriding lstat() on /proc/1/{exe,cwd,root,fd/...} symlinks while still
 * allowing lstat() on /sys/fs/cgroup files, /proc/stat, /proc/self/cmdline, /proc/1/{cmdline,cgroup}. */
static int vproc_allow_stat_flags(const char *vpath, int sflags) {
    if (!(sflags & U_AT_SYMLINK_NOFOLLOW)) {
        return 1;
    }
    if (u_strcmp(vpath, "/proc/mounts") == 0) {
        return 0;
    }
    if (u_strncmp(vpath, "/proc/1/", 8) == 0) {
        return (u_strcmp(vpath, "/proc/1/cmdline") == 0 ||
                u_strcmp(vpath, "/proc/1/cgroup") == 0) ? 1 : 0;
    }
    return 1;
}

static int str_contains_tdmemfd(const char *s, size_t len) {
    static const char needle[] = "/.tdmemfd_";
    const size_t nlen = sizeof(needle) - 1U;
    if (!s || len < nlen) {
        return 0;
    }
    for (size_t i = 0; i + nlen <= len; i++) {
        if (u_memcmp(s + i, needle, nlen) == 0) {
            return 1;
        }
    }
    return 0;
}

static int is_memfd_or_deleted_link(const char *target, size_t len, int *out_is_tdmemfd) {
    int is_td = str_contains_tdmemfd(target, len);
    if (out_is_tdmemfd) {
        *out_is_tdmemfd = is_td;
    }
    if (is_td) {
        return 1;
    }
    if (len >= 7U && u_memcmp(target, "/memfd:", 7U) == 0) {
        return 1;
    }
    if (len >= 10U && u_memcmp(target + len - 10U, " (deleted)", 10U) == 0) {
        return 1;
    }
    return 0;
}

/* Match /proc/<who>/cwd or /proc/<who>/fd/<digits> where <who> is self,
 * thread-self, or 1+ ASCII digits (plus /dev/fd/<digits>). */
static int is_proc_cwd_or_fd(const char *vpath) {
    if (!vpath) {
        return 0;
    }
    if (u_strncmp(vpath, "/dev/fd/", 8U) == 0) {
        const char *p = vpath + 8;
        const char *d = p;
        while (*p >= '0' && *p <= '9') {
            p++;
        }
        return (p > d && *p == '\0') ? 1 : 0;
    }
    if (u_strncmp(vpath, "/proc/", 6U) != 0) {
        return 0;
    }
    const char *p = vpath + 6;
    if (u_strncmp(p, "self/", 5U) == 0) {
        p += 5;
    } else if (u_strncmp(p, "thread-self/", 12U) == 0) {
        p += 12;
    } else {
        const char *d = p;
        while (*p >= '0' && *p <= '9') {
            p++;
        }
        if (p == d || *p != '/') {
            return 0;
        }
        p++;
    }
    if (u_strcmp(p, "cwd") == 0) {
        return 1;
    }
    if (u_strncmp(p, "fd/", 3U) == 0) {
        p += 3;
        const char *d = p;
        while (*p >= '0' && *p <= '9') {
            p++;
        }
        return (p > d && *p == '\0') ? 1 : 0;
    }
    return 0;
}

/* Parse /proc/{self,thread-self,<self_pid>}/fd/<N> or /dev/fd/<N> -> *out_fd = N. */
static int parse_self_proc_fd(const char *vpath, int *out_fd) {
    if (!vpath || !out_fd) {
        return 0;
    }
    const char *num = NULL;
    if (u_strncmp(vpath, "/proc/self/fd/", 14U) == 0) {
        num = vpath + 14;
    } else if (u_strncmp(vpath, "/proc/thread-self/fd/", 21U) == 0) {
        num = vpath + 21;
    } else if (u_strncmp(vpath, "/dev/fd/", 8U) == 0) {
        num = vpath + 8;
    } else if (u_strncmp(vpath, "/proc/", 6U) == 0) {
        const char *p = vpath + 6;
        const char *d = p;
        while (*p >= '0' && *p <= '9') {
            p++;
        }
        if (p > d && u_strncmp(p, "/fd/", 4U) == 0) {
            char pid_str[16];
            size_t plen = (size_t)(p - d);
            if (plen < sizeof(pid_str)) {
                u_memcpy(pid_str, d, plen);
                pid_str[plen] = '\0';
                int vpid = 0;
                if (u_parse_int(pid_str, &vpid) == 0 && vpid > 0) {
                    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
                    if (my_pid > 0 &&
                        ((long)vpid == my_pid ||
                         (vpid == 1 && g_state.init_pid > 0 &&
                          my_pid == (long)g_state.init_pid))) {
                        num = p + 4;
                    }
                }
            }
        }
    }
    if (!num || num[0] < '0' || num[0] > '9') {
        return 0;
    }
    int fd_num = -1;
    if (u_parse_int(num, &fd_num) != 0 || fd_num < 0) {
        return 0;
    }
    *out_fd = fd_num;
    return 1;
}

/* W7-2: Decode /.tdmemfd_<pid>_<seq>_<enc> back to "/memfd:<decoded>" (+ " (deleted)").
 * vproc fallback (/.tdmemfd_vp_*) and malformed names fall back to "/memfd:uproot". */
static __attribute__((noinline)) size_t format_tdmemfd_link(
    const char *raw,
    size_t      raw_len,
    int         include_deleted,
    char       *out,
    size_t      out_cap
) {
    if (!out || out_cap == 0U) {
        return 0U;
    }
    const size_t max_out = out_cap - 1U;
    static const char prefix[] = "/memfd:";
    static const char del_sfx[] = " (deleted)";
    static const char fallback_name[] = "uproot";
    static const char needle[] = "/.tdmemfd_";
    const size_t nlen = sizeof(needle) - 1U;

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
        if ((size_t)(e - p) >= 10U && u_memcmp(e - 10U, del_sfx, 10U) == 0) {
            e -= 10U;
        }
        if (!((size_t)(e - p) >= 3U && u_memcmp(p, "vp_", 3U) == 0)) {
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
    }

    size_t pos = 0U;
    for (size_t i = 0U; i < sizeof(prefix) - 1U && pos < max_out; i++) {
        out[pos++] = prefix[i];
    }

    if (enc) {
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
        for (size_t i = 0U; i < sizeof(fallback_name) - 1U && pos < max_out; i++) {
            out[pos++] = fallback_name[i];
        }
    }

    if (include_deleted) {
        for (size_t i = 0U; i < sizeof(del_sfx) - 1U && pos < max_out; i++) {
            out[pos++] = del_sfx[i];
        }
    }
    out[pos] = '\0';
    return pos;
}

/* Mask host path if readlink("/proc/.../fd/N") points to an unlinked .tdmemfd_ fallback file. */
static __attribute__((noinline)) long maybe_mask_memfd_readlink(
    const char *vpath, long buf_ptr, long bufsz, long ret
) {
    if (ret <= 0 || buf_ptr == 0 || bufsz <= 0 || u_strncmp(vpath, "/proc/", 6) != 0) {
        return ret;
    }
    const char *buf = (const char *)(uintptr_t)buf_ptr;
    if (str_contains_tdmemfd(buf, (size_t)ret)) {
        char masked[256];
        size_t mlen = format_tdmemfd_link(buf, (size_t)ret, 1, masked, sizeof(masked));
        size_t n = mlen < (size_t)bufsz ? mlen : (size_t)bufsz;
        u_memcpy((void *)(uintptr_t)buf_ptr, masked, n);
        if ((size_t)ret > n) {
            u_memset((uint8_t *)(uintptr_t)buf_ptr + n, 0, (size_t)ret - n);
        }
        return (long)n;
    }
    return ret;
}

static __attribute__((noinline)) int sigsys_check_kill_permission(long target_pid, long sig);

/* Safe kill(-1, sig) scoping:
 * - NEVER broadcasts across the Android/Termux host UID and NEVER calls kill(0, sig)
 *   (which would kill the subreaper supervisor & PID 1 on SIGALRM/SIGPIPE/SIGUSR1/etc.).
 * - Always enumerates /proc and signals ONLY container descendants (including orphaned
 *   grandchildren reparented to g_state.supervisor_pid), excluding self, PID 1, and supervisor.
 * - For non-fatal signals with an explicit user handler installed on self (e.g. SIGUSR1),
 *   delivers to self without touching supervisor or PID 1. */
static __attribute__((noinline)) long handle_kill_minus1(long sig) {
    if (sig < 0 || sig > 64) {
        return -U_EINVAL;
    }

    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return 0;
    }

    typedef struct {
        int32_t pid;
        int32_t ppid;
    } proc_pair_t;

    proc_pair_t *procs = (proc_pair_t *)(void *)sc->misc;
    const size_t max_procs = sizeof(sc->misc) / sizeof(proc_pair_t);
    size_t n_procs = 0;

    long dfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)"/proc",
                           U_O_RDONLY | U_O_DIRECTORY | U_O_CLOEXEC, 0, 0, 0);
    if (dfd >= 0) {
        for (;;) {
            long nread = raw_syscall(U_NR_getdents64, dfd, (long)(uintptr_t)sc->path_a,
                                     (long)sizeof(sc->path_a), 0, 0, 0);
            if (nread <= 0) {
                break;
            }
            long pos = 0;
            while (pos + 19 < nread && n_procs < max_procs) {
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
                if (u_parse_int(dname, &pid) != 0 || pid <= 1) {
                    continue;
                }

                char spath[48];
                u_memcpy(spath, "/proc/", 6);
                u_fmt_int(pid, spath + 6, 16);
                size_t slen = u_strlen(spath);
                u_memcpy(spath + slen, "/stat", 6);

                long sfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)spath,
                                       U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
                if (sfd < 0) {
                    continue;
                }
                long nr = raw_syscall(U_NR_read, sfd, (long)(uintptr_t)sc->path_b, 511, 0, 0, 0);
                raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
                if (nr <= 0) {
                    continue;
                }
                sc->path_b[nr] = '\0';

                /* Find last ')' closing comm, then skip " <state> " to read ppid. */
                long rp = nr - 1;
                while (rp >= 0 && sc->path_b[rp] != ')') {
                    rp--;
                }
                if (rp < 0) {
                    continue;
                }
                const char *q = sc->path_b + rp + 1;
                while (*q == ' ') q++;
                if (*q == '\0') continue;
                q++; /* state char */
                while (*q == ' ') q++;
                int ppid = 0;
                int neg = 0;
                if (*q == '-') { neg = 1; q++; }
                while (*q >= '0' && *q <= '9') {
                    ppid = ppid * 10 + (*q - '0');
                    q++;
                }
                if (neg) ppid = -ppid;

                procs[n_procs].pid  = (int32_t)pid;
                procs[n_procs].ppid = (int32_t)ppid;
                n_procs++;
            }
        }
        raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
    }

    int32_t root_pid = (g_state.init_pid > 0) ? g_state.init_pid : (int32_t)my_pid;
    int32_t sup_pid  = g_state.supervisor_pid;

    for (size_t i = 0; i < n_procs; i++) {
        int32_t cand = procs[i].pid;
        if (cand <= 1 || (long)cand == my_pid ||
            (g_state.init_pid > 0 && cand == g_state.init_pid) ||
            (sup_pid > 1 && cand == sup_pid)) {
            continue;
        }
        int32_t cur = procs[i].ppid;
        int is_desc = 0;
        for (int hop = 0; hop < 32 && cur > 1; hop++) {
            if (cur == root_pid || (sup_pid > 1 && cur == sup_pid)) {
                is_desc = 1;
                break;
            }
            int32_t next_p = 0;
            for (size_t j = 0; j < n_procs; j++) {
                if (procs[j].pid == cur) {
                    next_p = procs[j].ppid;
                    break;
                }
            }
            if (next_p <= 1 || next_p == cur) {
                break;
            }
            cur = next_p;
        }
        if (is_desc) {
            if (sigsys_check_kill_permission((long)cand, sig) == 0) {
                raw_syscall(U_NR_kill, (long)cand, sig, 0, 0, 0, 0);
            }
        }
    }

    ulexec_release_scratch(sc);

    /* If caller explicitly installed a custom handler for a non-fatal signal
     * (e.g. SIGUSR1), deliver to self safely without ever touching supervisor/PID 1. */
    if (sig > 0 && my_pid > 0 &&
        sig != 1 && sig != 2 && sig != 3 && sig != 6 &&
        sig != 9 && sig != 15 && sig != 19 && sig != 20) {
        u_kernel_sigaction_t old_act;
        u_memset(&old_act, 0, sizeof(old_act));
        if (raw_syscall(U_NR_rt_sigaction, sig, 0, (long)(uintptr_t)&old_act, 8, 0, 0) == 0 &&
            old_act.sa_handler_fn != NULL && (uintptr_t)old_act.sa_handler_fn != 1U) {
            raw_syscall(U_NR_kill, my_pid, sig, 0, 0, 0, 0);
        }
    }

    return 0;
}

/* Persist current process's virtual euid/egid into <shm_dir>/.cred_<pid> so
 * SO_PEERCRED and kill() reflect real-time setuid()/setgid() drops without execve(). */
static volatile int32_t  g_last_cred_pid      = 0;
static volatile uint64_t g_cred_drop_tick     = 0ULL;
static volatile uint8_t  g_cred_drop_has_mark = 0U;

static int parse_u32_field(const char **ps, uint32_t *out) {
    const char *s = *ps;
    if (*s < '0' || *s > '9') {
        return 0;
    }
    uint64_t v = 0;
    while (*s >= '0' && *s <= '9') {
        v = v * 10ULL + (uint64_t)(*s - '0');
        if (v > 0xffffffffULL) v = 0xffffffffULL;
        s++;
    }
    *out = (uint32_t)v;
    *ps = s;
    return 1;
}

static int parse_u64_field(const char **ps, uint64_t *out) {
    const char *s = *ps;
    if (*s < '0' || *s > '9') {
        return 0;
    }
    uint64_t v = 0ULL;
    while (*s >= '0' && *s <= '9') {
        v = v * 10ULL + (uint64_t)(*s - '0');
        s++;
    }
    *out = v;
    *ps = s;
    return 1;
}

static __attribute__((noinline)) int sigsys_read_proc_stat_info(
    int32_t   pid,
    int32_t  *out_ppid,
    int32_t  *out_pgrp,
    uint64_t *out_start
) {
    if (pid <= 0) {
        return 0;
    }
    char spath[48];
    u_memcpy(spath, "/proc/", 6);
    u_fmt_int(pid, spath + 6, 16);
    size_t slen = u_strlen(spath);
    u_memcpy(spath + slen, "/stat", 6);
    long sfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)spath,
                           U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (sfd < 0) {
        return 0;
    }
    char sbuf[512];
    size_t total = 0U;
    while (total < sizeof(sbuf) - 1U) {
        long nr = raw_syscall(U_NR_read, sfd, (long)(uintptr_t)(sbuf + total),
                              (long)(sizeof(sbuf) - 1U - total), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            break;
        }
        total += (size_t)nr;
    }
    raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
    if (total == 0U) {
        return 0;
    }
    sbuf[total] = '\0';
    long rp = (long)total - 1L;
    while (rp >= 0L && sbuf[rp] != ')') {
        rp--;
    }
    if (rp < 0L) {
        return 0;
    }
    const char *q = sbuf + rp + 1;
    while (*q == ' ') q++;
    if (*q == '\0') return 0;
    /* Field 3: state */
    while (*q != '\0' && *q != ' ') q++;
    while (*q == ' ') q++;
    /* Field 4: ppid */
    int neg = 0;
    if (*q == '-') { neg = 1; q++; }
    uint32_t ppu = 0U;
    if (!parse_u32_field(&q, &ppu)) {
        return 0;
    }
    int32_t ppid = neg ? -(int32_t)ppu : (int32_t)ppu;
    /* Field 5: pgrp */
    while (*q == ' ') q++;
    int pg_neg = 0;
    if (*q == '-') { pg_neg = 1; q++; }
    uint32_t pgu = 0U;
    if (!parse_u32_field(&q, &pgu)) {
        return 0;
    }
    int32_t pgrp = pg_neg ? -(int32_t)pgu : (int32_t)pgu;
    /* Skip fields 6..21 (16 fields) to reach field 22: starttime */
    for (int f = 6; f <= 21; f++) {
        while (*q == ' ') q++;
        if (*q == '\0') return 0;
        while (*q != '\0' && *q != ' ') q++;
    }
    while (*q == ' ') q++;
    uint64_t start = 0ULL;
    if (!parse_u64_field(&q, &start)) {
        return 0;
    }
    if (out_ppid)  *out_ppid  = ppid;
    if (out_pgrp)  *out_pgrp  = pgrp;
    if (out_start) *out_start = start;
    return 1;
}

static int sigsys_read_clock_ticks(long clk_id, uint64_t *out_ticks) {
    u_timespec_t ts;
    ts.tv_sec  = 0;
    ts.tv_nsec = 0;
    if (raw_syscall(U_NR_clock_gettime, clk_id,
                    (long)(uintptr_t)&ts, 0, 0, 0, 0) == 0 &&
        ts.tv_sec >= 0 && ts.tv_nsec >= 0) {
        *out_ticks = (uint64_t)(unsigned long)ts.tv_sec * 100ULL +
                     (uint64_t)((uint32_t)(unsigned long)ts.tv_nsec / 10000000U);
        return 1;
    }
    return 0;
}

/* Kernel-consistent clock ticks matching /proc/<pid>/stat field 22 (starttime):
 * Linux >= 3.17 uses CLOCK_BOOTTIME; Linux 3.5-3.16 used CLOCK_MONOTONIC. */
static __attribute__((noinline)) uint64_t sigsys_stat_clock_ticks(void) {
    uint64_t bt_ticks = 0ULL;
    uint64_t mt_ticks = 0ULL;
    int bt_ok = sigsys_read_clock_ticks(7L /* CLOCK_BOOTTIME */, &bt_ticks);
    int mt_ok = sigsys_read_clock_ticks(1L /* CLOCK_MONOTONIC */, &mt_ticks);
    if (!bt_ok && !mt_ok) {
        return 0ULL;
    }
    if (!bt_ok) {
        return mt_ticks;
    }
    if (!mt_ok || bt_ticks <= mt_ticks + 5ULL) {
        return bt_ticks;
    }
    /* Clocks diverged after device suspend: check /proc/self/stat starttime & host uname. */
    uint64_t self_start = 0ULL;
    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    int have_self = (my_pid > 0L &&
                     sigsys_read_proc_stat_info((int32_t)my_pid, NULL, NULL, &self_start))
                    ? 1 : 0;
    if (have_self && self_start > mt_ticks + 5ULL) {
        return bt_ticks;
    }
    char uts[390];
    u_memset(uts, 0, sizeof(uts));
    if (raw_syscall(U_NR_uname, (long)(uintptr_t)uts, 0, 0, 0, 0, 0) == 0) {
        const char *rel = uts + U_UTS_REL_OFFSET;
        uint32_t maj = 0U, min = 0U;
        if (parse_u32_field(&rel, &maj) && *rel == '.') {
            rel++;
            if (parse_u32_field(&rel, &min)) {
                if (maj < 3U || (maj == 3U && min < 17U)) {
                    return mt_ticks;
                }
                return bt_ticks;
            }
        }
    }
    if (have_self) {
        uint64_t diff_bt = (bt_ticks >= self_start) ? (bt_ticks - self_start)
                                                    : (self_start - bt_ticks);
        uint64_t diff_mt = (mt_ticks >= self_start) ? (mt_ticks - self_start)
                                                    : (self_start - mt_ticks);
        return (diff_bt <= diff_mt) ? bt_ticks : mt_ticks;
    }
    return bt_ticks;
}

static int build_cred_file_path(int32_t pid, char *out, size_t out_sz) {
    const char *sdir = g_state.cfg.shm_dir;
    if (!sdir || sdir[0] == '\0' || pid <= 0) {
        return -1;
    }
    size_t dlen = u_strlen(sdir);
    while (dlen > 1U && sdir[dlen - 1U] == '/') {
        dlen--;
    }
    char pbuf[16];
    u_fmt_int(pid, pbuf, sizeof(pbuf));
    size_t plen = u_strlen(pbuf);
    if (dlen + 7U + plen + 1U > out_sz) {
        return -1;
    }
    u_memcpy(out, sdir, dlen);
    u_memcpy(out + dlen, "/.cred_", 7);
    u_memcpy(out + dlen + 7U, pbuf, plen + 1U);
    return 0;
}

/* Sweep dead-PID <shm_dir>/.cred_<pid> files so they never accumulate. */
static __attribute__((noinline)) void sweep_dead_vcred_files(int32_t preserve_pid) {
    if (g_state.cfg.shm_dir[0] == '\0') {
        return;
    }
    long dfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)g_state.cfg.shm_dir,
                           U_O_RDONLY | U_O_DIRECTORY | U_O_CLOEXEC, 0, 0, 0);
    if (dfd < 0) {
        return;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
        return;
    }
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
            if ((u_strncmp(dname, ".cred_", 6) == 0 || u_strncmp(dname, ".proc_", 6) == 0) &&
                dname[6] >= '1' && dname[6] <= '9') {
                const char *p = dname + 6;
                uint64_t pv = 0ULL;
                while (*p >= '0' && *p <= '9') {
                    if (pv < 0x7fffffffULL) {
                        pv = pv * 10ULL + (uint64_t)(*p - '0');
                    }
                    p++;
                }
                if (pv > 0ULL && pv <= 0x7fffffffULL &&
                    (*p == '\0' || (*p == '.' && p[1] == 't')) &&
                    (int32_t)pv != preserve_pid) {
                    if (raw_syscall(U_NR_kill, (long)pv, 0, 0, 0, 0, 0) == -U_ESRCH) {
                        raw_syscall(U_NR_unlinkat, dfd, (long)(uintptr_t)dname, 0, 0, 0, 0);
                    }
                }
            }
            pos += (long)reclen;
        }
    }
    raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
    ulexec_release_scratch(sc);
}

static uint32_t s_vcred_fork_sweep_cnt = 0U;

static __attribute__((noinline)) int sigsys_read_cred_file(
    int32_t   pid,
    uint32_t *out_uid,
    uint32_t *out_gid,
    uint64_t *out_drop_tick,
    uint64_t  expected_starttime
);

static __attribute__((noinline)) void persist_self_vcred_for_pid(
    int32_t target_pid, int update_self
) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
        g_state.cfg.shm_dir[0] == '\0' || target_pid <= 0) {
        return;
    }
    uint64_t proc_start = 0ULL;
    if (!sigsys_read_proc_stat_info(target_pid, NULL, NULL, &proc_start) ||
        proc_start == 0ULL) {
        return;
    }
    char cpath[192];
    if (build_cred_file_path(target_pid, cpath, sizeof(cpath)) != 0) {
        return;
    }

    uint64_t drop_tick = (update_self && g_cred_drop_has_mark) ? g_cred_drop_tick : 0ULL;
    char buf[96];
    size_t pos = 0;
    u_fmt_uint(g_state.virt_euid, buf, sizeof(buf));
    pos = u_strlen(buf);
    if (pos + 2U < sizeof(buf)) {
        buf[pos++] = ',';
        u_fmt_uint(g_state.virt_egid, buf + pos, sizeof(buf) - pos);
        pos += u_strlen(buf + pos);
    }
    if (pos + 2U < sizeof(buf)) {
        buf[pos++] = ',';
        u_fmt_u64(proc_start, buf + pos, sizeof(buf) - pos);
        pos += u_strlen(buf + pos);
    }
    if (drop_tick > 0ULL && pos + 2U < sizeof(buf)) {
        buf[pos++] = ',';
        u_fmt_u64(drop_tick, buf + pos, sizeof(buf) - pos);
        pos += u_strlen(buf + pos);
    }
    if (pos + 1U < sizeof(buf)) {
        buf[pos++] = '\n';
    }

    if (!update_self) {
        /* Race-free initial child cred creation: never clobber a cred file that
         * the freshly forked child already wrote after calling setuid/execve. */
        if (sigsys_read_cred_file(target_pid, NULL, NULL, NULL, proc_start)) {
            return;
        }
        long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)cpath,
                              U_O_WRONLY | U_O_CREAT | U_O_EXCL | U_O_NOFOLLOW | U_O_CLOEXEC,
                              0600, 0, 0);
        if (fd == -U_EEXIST) {
            if (sigsys_read_cred_file(target_pid, NULL, NULL, NULL, proc_start)) {
                return;
            }
            /* Stale cred file from a dead recycled PID: unlink and retry O_EXCL. */
            raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)cpath, 0, 0, 0, 0);
            fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)cpath,
                             U_O_WRONLY | U_O_CREAT | U_O_EXCL | U_O_NOFOLLOW | U_O_CLOEXEC,
                             0600, 0, 0);
        } else if (fd == -U_ENOENT) {
            raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)g_state.cfg.shm_dir,
                        0700, 0, 0, 0);
            fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)cpath,
                             U_O_WRONLY | U_O_CREAT | U_O_EXCL | U_O_NOFOLLOW | U_O_CLOEXEC,
                             0600, 0, 0);
        }
        if (fd < 0) {
            return;
        }
        size_t off = 0;
        while (off < pos) {
            long w = raw_syscall(U_NR_write, fd, (long)(uintptr_t)(buf + off),
                                 (long)(pos - off), 0, 0, 0);
            if (w > 0) off += (size_t)w;
            else if (w == -U_EINTR) continue;
            else break;
        }
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        if ((++s_vcred_fork_sweep_cnt & 15U) == 0U) {
            sweep_dead_vcred_files(target_pid);
        }
        return;
    }

    char tpath[224];
    size_t clen = u_strlen(cpath);
    char tidbuf[16];
    u_fmt_uint(u_host_tid(), tidbuf, sizeof(tidbuf));
    size_t tlen = u_strlen(tidbuf);
    if (clen + 2U + tlen + 1U > sizeof(tpath)) {
        return;
    }
    u_memcpy(tpath, cpath, clen);
    u_memcpy(tpath + clen, ".t", 2);
    u_memcpy(tpath + clen + 2U, tidbuf, tlen + 1U);

    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)tpath,
                          U_O_WRONLY | U_O_CREAT | U_O_TRUNC | U_O_NOFOLLOW | U_O_CLOEXEC,
                          0600, 0, 0);
    if (fd == -U_ENOENT) {
        raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)g_state.cfg.shm_dir,
                    0700, 0, 0, 0);
        fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)tpath,
                         U_O_WRONLY | U_O_CREAT | U_O_TRUNC | U_O_NOFOLLOW | U_O_CLOEXEC,
                         0600, 0, 0);
    }
    if (fd < 0) {
        return;
    }
    size_t off = 0;
    while (off < pos) {
        long w = raw_syscall(U_NR_write, fd, (long)(uintptr_t)(buf + off),
                             (long)(pos - off), 0, 0, 0);
        if (w > 0) off += (size_t)w;
        else if (w == -U_EINTR) continue;
        else break;
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if (off == pos) {
        if (raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)tpath,
                        U_AT_FDCWD, (long)(uintptr_t)cpath, 0, 0) < 0) {
            raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tpath, 0, 0, 0, 0);
        }
    } else {
        raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tpath, 0, 0, 0, 0);
    }
    g_last_cred_pid = target_pid;
    sweep_dead_vcred_files(target_pid);
}

static __attribute__((noinline)) void persist_self_vcred(void) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) || g_state.cfg.shm_dir[0] == '\0') {
        return;
    }
    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    if (my_pid <= 0) {
        return;
    }
    persist_self_vcred_for_pid((int32_t)my_pid, 1);
}

void __attribute__((noinline)) sigsys_maybe_persist_self_vcred(void) {
    if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
        (g_state.virt_euid | g_state.virt_egid) != 0U &&
        g_state.cfg.shm_dir[0] != '\0') {
        long mp = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
        if (mp > 0 && g_last_cred_pid != (int32_t)mp) {
            persist_self_vcred_for_pid((int32_t)mp, 1);
        }
    }
}

void __attribute__((noinline)) sigsys_refresh_self_vcred(void) {
    persist_self_vcred();
}

static __attribute__((noinline)) int sigsys_read_cred_file(
    int32_t   pid,
    uint32_t *out_uid,
    uint32_t *out_gid,
    uint64_t *out_drop_tick,
    uint64_t  expected_starttime
) {
    if (expected_starttime == 0ULL) {
        if (!sigsys_read_proc_stat_info(pid, NULL, NULL, &expected_starttime) ||
            expected_starttime == 0ULL) {
            return 0;
        }
    }
    char cpath[192];
    if (build_cred_file_path(pid, cpath, sizeof(cpath)) != 0) {
        return 0;
    }
    long cfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)cpath,
                           U_O_RDONLY | U_O_NOFOLLOW | U_O_CLOEXEC, 0, 0, 0);
    if (cfd < 0) {
        return 0;
    }
    char cbuf[96];
    size_t total = 0U;
    while (total < sizeof(cbuf) - 1U) {
        long nr = raw_syscall(U_NR_read, cfd, (long)(uintptr_t)(cbuf + total),
                              (long)(sizeof(cbuf) - 1U - total), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            break;
        }
        total += (size_t)nr;
    }
    raw_syscall(U_NR_close, cfd, 0, 0, 0, 0, 0);
    if (total == 0U) {
        return 0;
    }
    cbuf[total] = '\0';
    const char *s = cbuf;
    uint32_t u = 0U, g = 0U;
    uint64_t fstart = 0ULL;
    uint64_t drop_tick = 0ULL;
    if (!parse_u32_field(&s, &u) || (*s != ',' && *s != ':')) {
        return 0;
    }
    s++;
    if (!parse_u32_field(&s, &g) || (*s != ',' && *s != ':')) {
        return 0;
    }
    s++;
    if (!parse_u64_field(&s, &fstart) || fstart == 0ULL ||
        fstart != expected_starttime) {
        return 0;
    }
    if (*s == ',' || *s == ':') {
        s++;
        (void)parse_u64_field(&s, &drop_tick);
    }
    if (out_uid)       *out_uid       = u;
    if (out_gid)       *out_gid       = g;
    if (out_drop_tick) *out_drop_tick = drop_tick;
    return 1;
}

static __attribute__((noinline)) int sigsys_is_same_exe_guest(int32_t pid) {
    if (pid <= 0 || (g_state.supervisor_pid > 0 && pid == g_state.supervisor_pid)) {
        return 0;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return 0;
    }
    char pexe[48];
    u_memcpy(pexe, "/proc/", 6);
    u_fmt_int(pid, pexe + 6, 16);
    size_t plen = u_strlen(pexe);
    u_memcpy(pexe + plen, "/exe", 5);
    long n1 = raw_syscall(U_NR_readlinkat, U_AT_FDCWD,
                          (long)(uintptr_t)"/proc/self/exe",
                          (long)(uintptr_t)sc->path_a,
                          (long)(sizeof(sc->path_a) - 1U), 0, 0);
    long n2 = raw_syscall(U_NR_readlinkat, U_AT_FDCWD,
                          (long)(uintptr_t)pexe,
                          (long)(uintptr_t)sc->path_b,
                          (long)(sizeof(sc->path_b) - 1U), 0, 0);
    int is_guest = (n1 > 0 && n1 == n2 &&
                    u_memcmp(sc->path_a, sc->path_b, (size_t)n1) == 0) ? 1 : 0;
    ulexec_release_scratch(sc);
    return is_guest;
}

static int parse_cred_env_entry(const char *entry, size_t cred_plen,
                                uint32_t *out_uid, uint32_t *out_gid) {
    if (u_strncmp(entry, ULEXEC_ENV_CRED, cred_plen) != 0) {
        return 0;
    }
    const char *s = entry + cred_plen;
    uint32_t vals[6] = {0, 0, 0, 0, 0, 0};
    for (int i = 0; i < 6 && *s != '\0'; i++) {
        parse_u32_field(&s, &vals[i]);
        while (*s != '\0' && *s != ',') s++;
        if (*s == ',') s++;
    }
    *out_uid = vals[1]; /* virt_euid */
    *out_gid = vals[4]; /* virt_egid */
    return 1;
}

/* Read peer's virtual euid/egid:
 * 1. If peer_pid == my_pid: directly return current g_state.virt_euid / virt_egid.
 * 2. Check real-time <shm_dir>/.cred_<peer_pid> (tracks setuid/setgid without execve!).
 * 3. Loop reading /proc/<peer_pid>/environ in chunks up to 256 KiB (handles >4 KB env!). */
int __attribute__((noinline)) sigsys_lookup_peer_vcred(int32_t peer_pid,
                                                       uint32_t *out_uid,
                                                       uint32_t *out_gid) {
    if (peer_pid <= 0) {
        return 0;
    }
    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    if (my_pid > 0 && (long)peer_pid == my_pid) {
        *out_uid = g_state.virt_euid;
        *out_gid = g_state.virt_egid;
        return 1;
    }

    /* Fast path: check real-time <shm_dir>/.cred_<peer_pid> sidecar (verified by starttime). */
    if (sigsys_read_cred_file(peer_pid, out_uid, out_gid, NULL, 0ULL)) {
        sweep_dead_vcred_files(peer_pid);
        return 1;
    }

    /* Fallback: chunked read of /proc/<peer_pid>/environ up to 256 KiB. */
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return 0;
    }

    char epath[48];
    u_memcpy(epath, "/proc/", 6);
    u_fmt_int(peer_pid, epath + 6, 16);
    size_t elen = u_strlen(epath);
    u_memcpy(epath + elen, "/environ", 9);

    int found = 0;
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)epath,
                          U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (fd >= 0) {
        size_t cred_plen  = u_strlen(ULEXEC_ENV_CRED);
        size_t total_read = 0;
        const size_t max_env_bytes = 262144U; /* 256 KiB */
        size_t carry = 0;
        int skip_until_nul = 0;
        char *buf = sc->path_a;
        const size_t cap = sizeof(sc->path_a) - 1U;

        while (total_read < max_env_bytes && !found) {
            size_t want = cap - carry;
            if (total_read + want > max_env_bytes) {
                want = max_env_bytes - total_read;
            }
            long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)(buf + carry),
                                  (long)want, 0, 0, 0);
            if (nr == -U_EINTR) {
                continue;
            }
            if (nr <= 0) {
                if (carry > 0 && !skip_until_nul) {
                    buf[carry] = '\0';
                    if (parse_cred_env_entry(buf, cred_plen, out_uid, out_gid)) {
                        found = 1;
                    }
                }
                break;
            }
            total_read += (size_t)nr;
            size_t valid = carry + (size_t)nr;
            size_t start = 0;

            for (size_t i = 0; i < valid; i++) {
                if (buf[i] == '\0') {
                    if (!skip_until_nul && i > start) {
                        if (parse_cred_env_entry(buf + start, cred_plen, out_uid, out_gid)) {
                            found = 1;
                            break;
                        }
                    }
                    skip_until_nul = 0;
                    start = i + 1U;
                }
            }
            if (found) {
                break;
            }
            if (start < valid) {
                size_t rem = valid - start;
                if (rem >= cap - 128U) {
                    /* Single oversized env var (> ~3968B) cannot be _TDOCKER_CRED= */
                    skip_until_nul = 1;
                    carry = 0;
                } else {
                    u_memmove(buf, buf + start, rem);
                    carry = rem;
                }
            } else {
                carry = 0;
            }
        }
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    }

    ulexec_release_scratch(sc);
    sweep_dead_vcred_files(0);
    return found;
}

static __attribute__((noinline)) int32_t sigsys_read_proc_tgid(int32_t tid) {
    if (tid <= 0) {
        return tid;
    }
    char spath[48];
    u_memcpy(spath, "/proc/", 6);
    u_fmt_int(tid, spath + 6, 16);
    size_t slen = u_strlen(spath);
    u_memcpy(spath + slen, "/status", 8);
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)spath,
                          U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return tid;
    }
    char buf[512];
    size_t total = 0U;
    while (total < sizeof(buf) - 1U) {
        long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)(buf + total),
                              (long)(sizeof(buf) - 1U - total), 0, 0, 0);
        if (nr == -U_EINTR) continue;
        if (nr <= 0) break;
        total += (size_t)nr;
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    buf[total] = '\0';
    size_t start = 0U;
    for (size_t i = 0U; i < total; i++) {
        if (buf[i] == '\n') {
            if (i - start >= 5U && u_memcmp(buf + start, "Tgid:", 5U) == 0) {
                const char *p = buf + start + 5U;
                const char *end = buf + i;
                while (p < end && (*p == ' ' || *p == '\t')) p++;
                uint32_t gv = 0U;
                if (parse_u32_field(&p, &gv) && gv > 0U && gv <= 0x7fffffffU) {
                    return (int32_t)gv;
                }
                break;
            }
            start = i + 1U;
        }
    }
    return tid;
}

static __attribute__((noinline)) uint64_t sigsys_cur_cap_eff(void);

/* Enforce Linux virtual UID permission rules on kill/tkill/tgkill/rt_*sigqueueinfo when virtual euid != 0. */
static __attribute__((noinline)) int sigsys_check_kill_permission(long target_pid, long sig) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
        g_state.virt_euid == 0U || target_pid <= 0L) {
        return 0;
    }
    if ((sigsys_cur_cap_eff() & (1ULL << 5 /* CAP_KILL */)) != 0ULL) {
        return 0;
    }
    if (sig < 0L || sig > 64L) {
        return -U_EINVAL;
    }
    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    if (my_pid > 0L &&
        (target_pid == my_pid ||
         raw_syscall(U_NR_tgkill, my_pid, target_pid, 0, 0, 0, 0) == 0)) {
        return 0;
    }
    long probe = raw_syscall(U_NR_kill, target_pid, 0, 0, 0, 0, 0);
    if (probe < 0) {
        return (int)probe;
    }
    /* Normalize non-leader thread IDs (from tkill / rt_sigqueueinfo) to their TGID. */
    int32_t target_tgid = sigsys_read_proc_tgid((int32_t)target_pid);
    if (target_tgid > 0 && (long)target_tgid != target_pid) {
        if (my_pid > 0L && (long)target_tgid == my_pid) {
            return 0;
        }
        target_pid = (long)target_tgid;
    }
    if (g_state.supervisor_pid > 0 && target_pid == (long)g_state.supervisor_pid) {
        return -U_EPERM;
    }
    /* 1. Target MUST be a guest process (same uproot exe, not supervisor)
     *    BEFORE trusting any .cred_<pid> sidecar file. */
    if (!sigsys_is_same_exe_guest((int32_t)target_pid)) {
        return -U_EPERM;
    }
    int32_t  ppid = 0;
    uint64_t child_start = 0ULL;
    int have_stat = sigsys_read_proc_stat_info((int32_t)target_pid, &ppid, NULL, &child_start);

    uint32_t tuid = 0U, tgid_v = 0U;
    /* 2. Direct real-time .cred_<target_pid> (verified against target starttime). */
    if (have_stat &&
        sigsys_read_cred_file((int32_t)target_pid, &tuid, &tgid_v, NULL, child_start)) {
        return (g_state.virt_uid == tuid || g_state.virt_euid == tuid) ? 0 : -U_EPERM;
    }
    /* 3. Fallback when .cred_<child> is unavailable: walk ppid ancestors using
     *    strict '>' against drop tick so same-10ms-tick pre-drop root children
     *    are never misclassified as post-drop children. */
    if (have_stat) {
        int32_t cur = ppid;
        for (int hop = 0; hop < 16 && cur > 1; hop++) {
            if (g_state.supervisor_pid > 0 && cur == g_state.supervisor_pid) {
                break;
            }
            if (my_pid > 0L && (long)cur == my_pid) {
                if (g_cred_drop_has_mark) {
                    if (child_start > g_cred_drop_tick) {
                        return 0;
                    }
                    break;
                }
                uint64_t my_start = 0ULL;
                uint64_t my_drop  = 0ULL;
                if (sigsys_read_proc_stat_info((int32_t)my_pid, NULL, NULL, &my_start) &&
                    sigsys_read_cred_file((int32_t)my_pid, NULL, NULL, &my_drop, my_start) &&
                    my_drop > 0ULL && child_start <= my_drop) {
                    break;
                }
                return 0;
            }
            int32_t  anc_ppid  = 0;
            uint64_t anc_start = 0ULL;
            int have_anc = sigsys_read_proc_stat_info(cur, &anc_ppid, NULL, &anc_start);
            uint32_t auid = 0U, agid = 0U;
            uint64_t adrop = 0ULL;
            if (have_anc &&
                sigsys_read_cred_file(cur, &auid, &agid, &adrop, anc_start)) {
                if (adrop == 0ULL || child_start > adrop) {
                    return (g_state.virt_uid == auid || g_state.virt_euid == auid)
                           ? 0 : -U_EPERM;
                }
                break;
            }
            if (g_state.init_pid > 0 && cur == g_state.init_pid) {
                break;
            }
            if (!have_anc || anc_ppid <= 1 || anc_ppid == cur) {
                break;
            }
            cur = anc_ppid;
        }
    }
    /* 4. Fallback: _TDOCKER_CRED= in /proc/<target_pid>/environ (execve'd peer). */
    if (sigsys_lookup_peer_vcred((int32_t)target_pid, &tuid, &tgid_v)) {
        return (g_state.virt_uid == tuid || g_state.virt_euid == tuid) ? 0 : -U_EPERM;
    }
    /* 5. Guest process with no persisted cred anywhere -> container initial UID (-0 or -i). */
    uint32_t def_uid = g_state.init_virt_uid;
    return (g_state.virt_uid == def_uid || g_state.virt_euid == def_uid) ? 0 : -U_EPERM;
}

static __attribute__((noinline)) long handle_signal_send(
    long nr, long a0, long a1, long a2, long a3
) {
    if (nr == U_NR_tkill) {
        int32_t tid32 = (int32_t)a0;
        long sig_arg  = (long)(int32_t)a1;
        if (tid32 <= 0) {
            return -U_EINVAL;
        }
        long tid = (tid32 == 1 && g_state.init_pid > 0) ? (long)g_state.init_pid : (long)tid32;
        int kperm = sigsys_check_kill_permission(tid, sig_arg);
        if (kperm < 0) {
            return kperm;
        }
        return raw_syscall(U_NR_tkill, tid, sig_arg, 0, 0, 0, 0);
    }
    if (nr == U_NR_rt_sigqueueinfo) {
        int32_t pid32 = (int32_t)a0;
        long sig_arg  = (long)(int32_t)a1;
        long pid = (pid32 == 1 && g_state.init_pid > 0) ? (long)g_state.init_pid : (long)pid32;
        if (pid > 0L) {
            int kperm = sigsys_check_kill_permission(pid, sig_arg);
            if (kperm < 0) {
                return kperm;
            }
        }
        return raw_syscall(U_NR_rt_sigqueueinfo, pid, sig_arg, a2, 0, 0, 0);
    }
    if (nr == U_NR_rt_tgsigqueueinfo) {
        int32_t tgid32 = (int32_t)a0;
        int32_t tid32  = (int32_t)a1;
        long sig_arg   = (long)(int32_t)a2;
        if (tgid32 <= 0 || tid32 <= 0) {
            return -U_EINVAL;
        }
        long tgid = (tgid32 == 1 && g_state.init_pid > 0) ? (long)g_state.init_pid : (long)tgid32;
        long tid  = (tid32  == 1 && g_state.init_pid > 0) ? (long)g_state.init_pid : (long)tid32;
        int kperm = sigsys_check_kill_permission(tgid, sig_arg);
        if (kperm < 0) {
            return kperm;
        }
        return raw_syscall(U_NR_rt_tgsigqueueinfo, tgid, tid, sig_arg, a3, 0, 0);
    }
    return -U_ENOSYS;
}

/* Virtual UID isolation for kill(0, sig) and kill(-pgrp, sig) when non-root. */
static __attribute__((noinline)) long handle_kill_pgrp(int32_t pid32, long sig_arg) {
    if (sig_arg < 0L || sig_arg > 64L) {
        return -U_EINVAL;
    }
    int32_t target_pgid = 0;
    if (pid32 == 0) {
        long pg = raw_syscall(U_NR_getpgid, 0, 0, 0, 0, 0, 0);
        if (pg <= 0L) {
            return (pg < 0L) ? pg : -U_ESRCH;
        }
        target_pgid = (int32_t)pg;
    } else {
        if (pid32 == (-2147483647 - 1)) {
            return -U_ESRCH;
        }
        target_pgid = -pid32;
    }

    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    long dfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)"/proc",
                           U_O_RDONLY | U_O_DIRECTORY | U_O_CLOEXEC, 0, 0, 0);
    if (dfd < 0) {
        return -U_ESRCH;
    }

    int signaled    = 0;
    int denied      = 0;
    int signal_self = 0;
    int cap_kill    = ((sigsys_cur_cap_eff() & (1ULL << 5 /* CAP_KILL */)) != 0ULL) ? 1 : 0;

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
        return -U_ENOMEM;
    }

    int32_t matched[64];
    for (;;) {
        /* Limit getdents64 chunk to 1536 bytes (<= 64 dirents) so matched[64] never overflows
         * and sc is always released before calling sigsys_check_kill_permission(). */
        long nread = raw_syscall(U_NR_getdents64, dfd, (long)(uintptr_t)sc->path_a,
                                 1536L, 0, 0, 0);
        if (nread == -U_EINTR) {
            continue;
        }
        if (nread <= 0L) {
            break;
        }
        size_t n_matched = 0U;
        long pos = 0L;
        while (pos + 19L < nread) {
            uint16_t reclen = 0U;
            u_memcpy(&reclen, sc->path_a + pos + 16, sizeof(reclen));
            if (reclen < 20U || pos + (long)reclen > nread) {
                break;
            }
            const char *dname = sc->path_a + pos + 19;
            pos += (long)reclen;

            if (dname[0] < '1' || dname[0] > '9') {
                continue;
            }
            int pid = 0;
            if (u_parse_int(dname, &pid) != 0 || pid <= 0) {
                continue;
            }

            char spath[48];
            u_memcpy(spath, "/proc/", 6);
            u_fmt_int(pid, spath + 6, 16);
            size_t slen = u_strlen(spath);
            u_memcpy(spath + slen, "/stat", 6);

            long sfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)spath,
                                   U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
            if (sfd < 0) {
                continue;
            }
            long nr = raw_syscall(U_NR_read, sfd, (long)(uintptr_t)sc->path_b, 511L, 0, 0, 0);
            raw_syscall(U_NR_close, sfd, 0, 0, 0, 0, 0);
            if (nr <= 0L) {
                continue;
            }
            sc->path_b[nr] = '\0';

            long rp = nr - 1L;
            while (rp >= 0L && sc->path_b[rp] != ')') {
                rp--;
            }
            if (rp < 0L) {
                continue;
            }
            const char *q = sc->path_b + rp + 1;
            while (*q == ' ') q++;
            if (*q == '\0') continue;
            /* Skip field 3 (state) and field 4 (ppid) to reach field 5 (pgrp). */
            while (*q != '\0' && *q != ' ') q++;
            while (*q == ' ') q++;
            while (*q != '\0' && *q != ' ') q++;
            while (*q == ' ') q++;
            int pg_neg = 0;
            if (*q == '-') { pg_neg = 1; q++; }
            uint32_t pgu = 0U;
            if (!parse_u32_field(&q, &pgu)) {
                continue;
            }
            int32_t pgrp = pg_neg ? -(int32_t)pgu : (int32_t)pgu;
            if (pgrp != target_pgid) {
                continue;
            }
            if (my_pid > 0L && (long)pid == my_pid) {
                signal_self = 1;
            } else if (n_matched < 64U) {
                matched[n_matched++] = (int32_t)pid;
            }
        }

        if (n_matched > 0U) {
            ulexec_release_scratch(sc);
            sc = NULL;
            for (size_t i = 0U; i < n_matched; i++) {
                int32_t cand = matched[i];
                if ((g_state.supervisor_pid > 0 && cand == g_state.supervisor_pid) ||
                    (cap_kill && !sigsys_is_same_exe_guest(cand))) {
                    denied = 1;
                    continue;
                }
                int kperm = sigsys_check_kill_permission((long)cand, sig_arg);
                if (kperm == 0) {
                    long kr = raw_syscall(U_NR_kill, (long)cand, sig_arg, 0, 0, 0, 0);
                    if (kr == 0L) {
                        signaled = 1;
                    } else if (kr == -U_EPERM) {
                        denied = 1;
                    }
                } else if (kperm == -U_EPERM) {
                    denied = 1;
                } else if (kperm == -U_EINVAL) {
                    raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
                    return -U_EINVAL;
                }
            }
            sc = ulexec_acquire_scratch();
            if (!sc) {
                break;
            }
        }
    }

    if (sc) {
        ulexec_release_scratch(sc);
    }
    raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);

    if (signal_self && my_pid > 0L) {
        long kr = raw_syscall(U_NR_kill, my_pid, sig_arg, 0, 0, 0, 0);
        if (kr == 0L) {
            signaled = 1;
        } else if (kr == -U_EPERM) {
            denied = 1;
        }
    }

    if (signaled) {
        return 0;
    }
    return denied ? -U_EPERM : -U_ESRCH;
}

/* =========================================================================
 * Shared Virtual Ownership Table (vown) & Fake-Root DAC / Cred Helpers
 * ========================================================================= */
#define VOWN_MAGIC 0x564F5732U /* "VOW2" */
#define VOWN_SLOTS 1024U

#define VOWN_F_EXPLICIT_DIR_700 (1U << 0)
#define VOWN_F_VIRT_SUID        (1U << 1)
#define VOWN_F_VIRT_SGID        (1U << 2)
#define VOWN_F_EXPLICIT_OWNER   (1U << 3)

#define VOWN_MAX_HOMES          32U
#define VOWN_HOME_PATH_MAX      64U

typedef struct {
    uint32_t uid;
    uint32_t gid;
    uint16_t len;
    char     path[VOWN_HOME_PATH_MAX];
} vown_home_entry_t;

typedef struct {
    uint8_t           loaded;
    uint8_t           count;
    uint16_t          rootfs_real_len;
    char              rootfs_real[ULEXEC_MAX_PATH];
    vown_home_entry_t entries[VOWN_MAX_HOMES];
} vown_home_cache_t;

static vown_home_cache_t g_home_cache;

typedef struct {
    uint64_t dev;
    uint64_t ino;
    uint32_t uid;
    uint32_t gid;
    uint32_t mode;
    uint32_t flags;
} vown_slot_t;

typedef struct {
    uint32_t          magic;
    uint32_t          _pad0;
    volatile uint64_t lock_owner;
    volatile uint32_t count;
    uint32_t          _pad1[11];
    vown_slot_t       slots[VOWN_SLOTS];
} vown_table_t;

static vown_table_t *g_vown_tbl = NULL;

static inline uint32_t vown_hash(uint64_t dev, uint64_t ino) {
    uint64_t h = (dev * 11400714819323198485ULL) ^ (ino * 14029467366897019727ULL);
    h ^= h >> 33;
    return (uint32_t)(h & (uint64_t)(VOWN_SLOTS - 1U));
}

static int vown_parse_u32_field(const char *s, size_t len, uint32_t *out) {
    if (len == 0U || len > 10U) {
        return 0;
    }
    uint64_t val = 0ULL;
    for (size_t i = 0U; i < len; i++) {
        char c = s[i];
        if (c < '0' || c > '9') {
            return 0;
        }
        val = val * 10ULL + (uint64_t)(c - '0');
        if (val > 0xffffffffULL) {
            return 0;
        }
    }
    *out = (uint32_t)val;
    return 1;
}

static void vown_parse_passwd_line(const char *line, size_t len) {
    if (g_home_cache.count >= VOWN_MAX_HOMES || len == 0U || line[0] == '#') {
        return;
    }
    /* name:pw:uid:gid:gecos:home:shell */
    size_t fstart[7];
    size_t flen[7];
    uint32_t nf = 0U;
    size_t cur = 0U;
    for (size_t i = 0U; i <= len && nf < 7U; i++) {
        if (i == len || line[i] == ':') {
            fstart[nf] = cur;
            flen[nf]   = i - cur;
            nf++;
            cur = i + 1U;
        }
    }
    if (nf < 6U) {
        return;
    }
    uint32_t uid = 0U, gid = 0U;
    if (!vown_parse_u32_field(line + fstart[2], flen[2], &uid) ||
        !vown_parse_u32_field(line + fstart[3], flen[3], &gid)) {
        return;
    }
    if (uid == 0U || uid == 65534U) {
        return;
    }
    const char *hp = line + fstart[5];
    size_t hlen = flen[5];
    while (hlen > 1U && hp[hlen - 1U] == '/') {
        hlen--;
    }
    if (hlen <= 6U || hlen >= VOWN_HOME_PATH_MAX || u_memcmp(hp, "/home/", 6U) != 0) {
        return;
    }
    for (size_t i = 0U; i + 2U < hlen; i++) {
        if (hp[i] == '/' && hp[i + 1U] == '.' && hp[i + 2U] == '.' &&
            (i + 3U == hlen || hp[i + 3U] == '/')) {
            return;
        }
    }
    for (uint32_t j = 0U; j < g_home_cache.count; j++) {
        if (g_home_cache.entries[j].len == (uint16_t)hlen &&
            u_memcmp(g_home_cache.entries[j].path, hp, hlen) == 0) {
            return;
        }
    }
    vown_home_entry_t *e = &g_home_cache.entries[g_home_cache.count++];
    e->uid = uid;
    e->gid = gid;
    e->len = (uint16_t)hlen;
    u_memcpy(e->path, hp, hlen);
    e->path[hlen] = '\0';
}

static long vown_open_passwd_under(const char *base) {
    if (!base || base[0] != '/') {
        return -U_ENOENT;
    }
    size_t blen = u_strlen(base);
    while (blen > 1U && base[blen - 1U] == '/') {
        blen--;
    }
    char ppath[ULEXEC_MAX_PATH + 16];
    if (blen + 12U >= sizeof(ppath)) {
        return -U_ENAMETOOLONG;
    }
    u_memcpy(ppath, base, blen);
    u_memcpy(ppath + blen, "/etc/passwd", 12U);
    return raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)ppath,
                       U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
}

static void vown_fmt_proc_fd(int fd, char *out) {
    /* Formats "/proc/self/fd/<fd>" into >= 32-byte buffer. */
    static const char pfx[] = "/proc/self/fd/";
    u_memcpy(out, pfx, 14U);
    char rev[12];
    size_t rlen = 0U;
    unsigned int v = (unsigned int)fd;
    do {
        rev[rlen++] = (char)('0' + (v % 10U));
        v /= 10U;
    } while (v != 0U && rlen < sizeof(rev));
    for (size_t i = 0U; i < rlen; i++) {
        out[14U + i] = rev[rlen - 1U - i];
    }
    out[14U + rlen] = '\0';
}

static __attribute__((noinline)) void vown_load_homes(void) {
    u_memset(&g_home_cache, 0, sizeof(g_home_cache));
    g_home_cache.loaded = 1U;
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
        g_state.cfg.rootfs[0] != '/') {
        return;
    }

    int rfd = vfs_cache_get_root_fd();
    if (rfd >= 0) {
        char pfd[32];
        vown_fmt_proc_fd(rfd, pfd);
        long lr = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)pfd,
                              (long)(uintptr_t)g_home_cache.rootfs_real,
                              (long)(sizeof(g_home_cache.rootfs_real) - 1U), 0, 0);
        if (lr > 0 && g_home_cache.rootfs_real[0] == '/') {
            size_t rl = (size_t)lr;
            while (rl > 1U && g_home_cache.rootfs_real[rl - 1U] == '/') {
                rl--;
            }
            g_home_cache.rootfs_real[rl] = '\0';
            g_home_cache.rootfs_real_len = (uint16_t)rl;
        }
    }

    long fd = -U_ENOENT;
    if ((g_state.cfg.flags & ULEXEC_FLAG_OVERLAYFS) &&
        g_state.cfg.upper_dir[0] == '/') {
        fd = vown_open_passwd_under(g_state.cfg.upper_dir);
    }
    if (fd < 0 && g_state.ovl_lower_count > 0U) {
        for (uint32_t k = 0U; k < g_state.ovl_lower_count && fd < 0; k++) {
            fd = vown_open_passwd_under(g_state.ovl_lowers[k]);
        }
    }
    if (fd < 0) {
        fd = vown_open_passwd_under(g_state.cfg.rootfs);
    }
    if (fd < 0) {
        return;
    }

    char chunk[1024];
    char line[512];
    size_t llen = 0U;
    int skip_eol = 0;
    size_t total = 0U;
    while (total < 131072U && g_home_cache.count < VOWN_MAX_HOMES) {
        long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)chunk,
                              (long)sizeof(chunk), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            break;
        }
        total += (size_t)nr;
        for (long i = 0; i < nr; i++) {
            char c = chunk[i];
            if (c == '\n') {
                if (!skip_eol && llen > 0U) {
                    if (line[llen - 1U] == '\r') {
                        llen--;
                    }
                    vown_parse_passwd_line(line, llen);
                }
                llen = 0U;
                skip_eol = 0;
            } else if (!skip_eol) {
                if (llen + 1U < sizeof(line)) {
                    line[llen++] = c;
                } else {
                    skip_eol = 1;
                }
            }
        }
    }
    if (!skip_eol && llen > 0U && g_home_cache.count < VOWN_MAX_HOMES) {
        if (line[llen - 1U] == '\r') {
            llen--;
        }
        vown_parse_passwd_line(line, llen);
    }
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
}

static const char *vown_strip_prefix(const char *hp, const char *pfx, size_t plen) {
    if (!pfx || plen == 0U) {
        return NULL;
    }
    while (plen > 1U && pfx[plen - 1U] == '/') {
        plen--;
    }
    if (plen == 0U) {
        return NULL;
    }
    if (u_memcmp(hp, pfx, plen) == 0) {
        if (hp[plen] == '/') {
            return hp + plen;
        }
        if (hp[plen] == '\0') {
            return "/";
        }
    }
    return NULL;
}

static const char *vown_host_to_vpath(const char *hp) {
    if (!hp || hp[0] != '/') {
        return NULL;
    }
    const char *vp;
    if (g_state.cfg.rootfs[0] == '/') {
        size_t rlen = g_state.rootfs_len ? g_state.rootfs_len : u_strlen(g_state.cfg.rootfs);
        vp = vown_strip_prefix(hp, g_state.cfg.rootfs, rlen);
        if (vp) {
            return vp;
        }
    }
    if (g_home_cache.rootfs_real_len > 0U) {
        vp = vown_strip_prefix(hp, g_home_cache.rootfs_real, g_home_cache.rootfs_real_len);
        if (vp) {
            return vp;
        }
    }
    if ((g_state.cfg.flags & ULEXEC_FLAG_OVERLAYFS) &&
        g_state.cfg.upper_dir[0] == '/') {
        size_t ulen = g_state.upper_dir_len ? g_state.upper_dir_len : u_strlen(g_state.cfg.upper_dir);
        vp = vown_strip_prefix(hp, g_state.cfg.upper_dir, ulen);
        if (vp) {
            return vp;
        }
    }
    for (uint32_t k = 0U; k < g_state.ovl_lower_count; k++) {
        size_t llen = g_state.ovl_lower_lens[k] ? g_state.ovl_lower_lens[k]
                                                : u_strlen(g_state.ovl_lowers[k]);
        vp = vown_strip_prefix(hp, g_state.ovl_lowers[k], llen);
        if (vp) {
            return vp;
        }
    }
    return NULL;
}

static int vown_match_home_vpath(const char *vp, uint32_t *out_uid, uint32_t *out_gid) {
    if (!g_home_cache.loaded || g_home_cache.count == 0U ||
        !vp || vp[0] != '/' || vp[1] != 'h' || u_memcmp(vp, "/home/", 6U) != 0) {
        return 0;
    }
    for (uint32_t i = 0U; i < g_home_cache.count; i++) {
        const vown_home_entry_t *e = &g_home_cache.entries[i];
        if (u_memcmp(vp, e->path, e->len) == 0 &&
            (vp[e->len] == '\0' || vp[e->len] == '/')) {
            if (out_uid) *out_uid = e->uid;
            if (out_gid) *out_gid = e->gid;
            return 1;
        }
    }
    return 0;
}

static int vown_match_home_host(const char *hp, uint32_t *out_uid, uint32_t *out_gid) {
    if (!g_home_cache.loaded || g_home_cache.count == 0U || !hp || hp[0] != '/') {
        return 0;
    }
    const char *vp = vown_host_to_vpath(hp);
    if (!vp) {
        return 0;
    }
    return vown_match_home_vpath(vp, out_uid, out_gid);
}

static int vown_match_home_fd(int fd, uint32_t *out_uid, uint32_t *out_gid) {
    if (!g_home_cache.loaded || g_home_cache.count == 0U) {
        return 0;
    }
    char pbuf[32];
    if (fd == U_AT_FDCWD) {
        u_memcpy(pbuf, "/proc/self/cwd", 15U);
    } else if (fd >= 0) {
        vown_fmt_proc_fd(fd, pbuf);
    } else {
        return 0;
    }
    char lbuf[512];
    long lr = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)pbuf,
                          (long)(uintptr_t)lbuf, (long)(sizeof(lbuf) - 1U), 0, 0);
    if (lr <= 0 || lbuf[0] != '/') {
        return 0;
    }
    lbuf[lr] = '\0';
    return vown_match_home_host(lbuf, out_uid, out_gid);
}

void vown_init(void) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT)) {
        return;
    }
    if (!g_home_cache.loaded) {
        vown_load_homes();
    }
    if (g_vown_tbl != NULL) {
        return;
    }

    char path[600];
    long fd = -1L;

    /* #26: When OverlayFS is active, persist virtual ownership & SUID/SGID in
     * <upper_dir>/.uproot_vown.bin (hidden from guest by ovl_is_hidden_name) so
     * chown/chmod 04755 survive across sessions and standalone --export-diff! */
    if ((g_state.cfg.flags & ULEXEC_FLAG_OVERLAYFS) &&
        g_state.cfg.upper_dir[0] == '/') {
        const char *udir = g_state.cfg.upper_dir;
        size_t ulen = u_strlen(udir);
        while (ulen > 1U && udir[ulen - 1U] == '/') {
            ulen--;
        }
        if (ulen + 18U <= sizeof(path)) {
            u_memcpy(path, udir, ulen);
            u_memcpy(path + ulen, "/.uproot_vown.bin", 18);
            fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                             U_O_RDWR | U_O_CREAT | U_O_NOFOLLOW | U_O_CLOEXEC,
                             0600, 0, 0);
        }
    }

    if (fd < 0) {
        if (g_state.cfg.shm_dir[0] == '\0') {
            return;
        }
        const char *sdir = g_state.cfg.shm_dir;
        size_t dlen = u_strlen(sdir);
        while (dlen > 1U && sdir[dlen - 1U] == '/') {
            dlen--;
        }
        if (dlen + 11U > sizeof(path)) {
            return;
        }
        u_memcpy(path, sdir, dlen);
        u_memcpy(path + dlen, "/.vown.bin", 11);
        fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                         U_O_RDWR | U_O_CREAT | U_O_NOFOLLOW | U_O_CLOEXEC,
                         0600, 0, 0);
        if (fd < 0) {
            return;
        }
    }
    raw_syscall(U_NR_flock, fd, U_LOCK_EX, 0, 0, 0, 0);
    struct u_stat st;
    if (raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)&st, 0, 0, 0, 0) == 0 &&
        (uint64_t)st.st_size < (uint64_t)sizeof(vown_table_t)) {
        if (raw_syscall(U_NR_ftruncate, fd, (long)sizeof(vown_table_t), 0, 0, 0, 0) < 0) {
            raw_syscall(U_NR_flock, fd, U_LOCK_UN, 0, 0, 0, 0);
            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            return;
        }
    }
    long mr = u_sys_mmap(0, sizeof(vown_table_t),
                         U_PROT_READ | U_PROT_WRITE,
                         U_MAP_SHARED, (int)fd, 0);
    if ((uintptr_t)mr < (uintptr_t)(-4095L)) {
        vown_table_t *tbl = (vown_table_t *)(uintptr_t)mr;
        if (tbl->magic != VOWN_MAGIC) {
            u_memset(tbl, 0, sizeof(vown_table_t));
            tbl->magic = VOWN_MAGIC;
        }
        g_vown_tbl = tbl;
    }
    raw_syscall(U_NR_flock, fd, U_LOCK_UN, 0, 0, 0, 0);
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
}

static inline int vown_has_entries(void) {
    return (g_vown_tbl != NULL && g_vown_tbl->count != 0U) ? 1 : 0;
}

static int vown_lookup_ex(
    uint64_t  dev,
    uint64_t  ino,
    uint32_t *out_uid,
    uint32_t *out_gid,
    uint32_t *out_flags
) {
    if (out_uid)   *out_uid   = 0U;
    if (out_gid)   *out_gid   = 0U;
    if (out_flags) *out_flags = 0U;
    if (!g_vown_tbl || g_vown_tbl->count == 0U || ino == 0ULL) {
        return 0;
    }
    uint64_t saved_mask = 0;
    u_shared_futex_lock(&g_vown_tbl->lock_owner, &saved_mask);
    int found = 0;
    uint32_t idx = vown_hash(dev, ino);
    for (uint32_t step = 0U; step < VOWN_SLOTS; step++) {
        vown_slot_t *s = &g_vown_tbl->slots[(idx + step) & (VOWN_SLOTS - 1U)];
        if (s->ino == 0ULL) {
            break;
        }
        if (s->ino == ino && s->dev == dev) {
            if (out_uid)   *out_uid   = s->uid;
            if (out_gid)   *out_gid   = s->gid;
            if (out_flags) *out_flags = s->flags;
            found = 1;
            break;
        }
    }
    u_shared_futex_unlock(&g_vown_tbl->lock_owner, saved_mask);
    return found;
}

int vown_lookup(uint64_t dev, uint64_t ino, uint32_t *out_uid, uint32_t *out_gid) {
    return vown_lookup_ex(dev, ino, out_uid, out_gid, NULL);
}

/* Resolve effective virtual ownership: explicit vown override wins, otherwise
 * files inside a user's /etc/passwd /home/<user> default to that user's uid:gid.
 * Always prefers canonical resolved host_path/fd over raw vpath to prevent
 * symlink-to-/etc ownership spoofing. */
static int vown_resolve(
    uint64_t    dev,
    uint64_t    ino,
    const char *host_path,
    int         fd,
    const char *vpath_fallback,
    uint32_t   *out_uid,
    uint32_t   *out_gid,
    uint32_t   *out_flags
) {
    if (vown_lookup_ex(dev, ino, out_uid, out_gid, out_flags)) {
        return 1;
    }
    uint32_t huid = 0U, hgid = 0U;
    int matched = 0;
    if (host_path && host_path[0] == '/') {
        matched = vown_match_home_host(host_path, &huid, &hgid);
    } else if (fd >= 0 || fd == U_AT_FDCWD) {
        matched = vown_match_home_fd(fd, &huid, &hgid);
    } else if (vpath_fallback && vpath_fallback[0] == '/') {
        matched = vown_match_home_vpath(vpath_fallback, &huid, &hgid);
    }
    if (matched) {
        if (out_uid)   *out_uid   = huid;
        if (out_gid)   *out_gid   = hgid;
        if (out_flags) *out_flags = 0U;
        return 1;
    }
    if (out_uid)   *out_uid   = 0U;
    if (out_gid)   *out_gid   = 0U;
    if (out_flags) *out_flags = 0U;
    return 0;
}

void vown_clear(uint64_t dev, uint64_t ino) {
    if (!g_vown_tbl || g_vown_tbl->count == 0U || ino == 0ULL) {
        return;
    }
    uint64_t saved_mask = 0;
    u_shared_futex_lock(&g_vown_tbl->lock_owner, &saved_mask);
    uint32_t idx = vown_hash(dev, ino);
    for (uint32_t step = 0U; step < VOWN_SLOTS; step++) {
        uint32_t pos = (idx + step) & (VOWN_SLOTS - 1U);
        vown_slot_t *s = &g_vown_tbl->slots[pos];
        if (s->ino == 0ULL) {
            break;
        }
        if (s->ino == ino && s->dev == dev) {
            /* Backward-shift deletion keeps open-addressed probe chains intact. */
            uint32_t hole = pos;
            uint32_t cur = (hole + 1U) & (VOWN_SLOTS - 1U);
            while (g_vown_tbl->slots[cur].ino != 0ULL) {
                uint32_t home = vown_hash(g_vown_tbl->slots[cur].dev,
                                          g_vown_tbl->slots[cur].ino);
                uint32_t d_cur  = (cur  - home) & (VOWN_SLOTS - 1U);
                uint32_t d_hole = (hole - home) & (VOWN_SLOTS - 1U);
                if (d_hole < d_cur) {
                    g_vown_tbl->slots[hole] = g_vown_tbl->slots[cur];
                    hole = cur;
                }
                cur = (cur + 1U) & (VOWN_SLOTS - 1U);
                if (cur == pos) {
                    break;
                }
            }
            g_vown_tbl->slots[hole].dev   = 0ULL;
            g_vown_tbl->slots[hole].ino   = 0ULL;
            g_vown_tbl->slots[hole].uid   = 0U;
            g_vown_tbl->slots[hole].gid   = 0U;
            g_vown_tbl->slots[hole].mode  = 0U;
            g_vown_tbl->slots[hole].flags = 0U;
            if (g_vown_tbl->count > 0U) {
                g_vown_tbl->count--;
            }
            break;
        }
    }
    u_shared_futex_unlock(&g_vown_tbl->lock_owner, saved_mask);
}

static void vown_set_ex(
    uint64_t dev,
    uint64_t ino,
    uint32_t uid,
    uint32_t gid,
    uint32_t mode,
    uint32_t flags
) {
    if (ino == 0ULL) {
        return;
    }
    if (uid == 0U && gid == 0U && flags == 0U) {
        vown_clear(dev, ino);
        return;
    }
    if (!g_vown_tbl) {
        vown_init();
        if (!g_vown_tbl) {
            return;
        }
    }
    uint64_t saved_mask = 0;
    u_shared_futex_lock(&g_vown_tbl->lock_owner, &saved_mask);
    uint32_t idx = vown_hash(dev, ino);
    for (uint32_t step = 0U; step < VOWN_SLOTS; step++) {
        vown_slot_t *s = &g_vown_tbl->slots[(idx + step) & (VOWN_SLOTS - 1U)];
        if (s->ino == 0ULL) {
            if (g_vown_tbl->count + 1U < VOWN_SLOTS - 16U) {
                s->dev   = dev;
                s->ino   = ino;
                s->uid   = uid;
                s->gid   = gid;
                s->mode  = mode;
                s->flags = flags;
                g_vown_tbl->count++;
            } else {
                /* Table nearly full: overwrite home slot cleanly. */
                vown_slot_t *hs = &g_vown_tbl->slots[idx];
                hs->dev   = dev;
                hs->ino   = ino;
                hs->uid   = uid;
                hs->gid   = gid;
                hs->mode  = mode;
                hs->flags = flags;
            }
            break;
        }
        if (s->ino == ino && s->dev == dev) {
            s->uid   = uid;
            s->gid   = gid;
            s->mode  = mode;
            s->flags = flags;
            break;
        }
    }
    u_shared_futex_unlock(&g_vown_tbl->lock_owner, saved_mask);
}

void vown_set(uint64_t dev, uint64_t ino, uint32_t uid, uint32_t gid) {
    uint32_t cur_uid = 0U, cur_gid = 0U, cur_flags = 0U;
    vown_lookup_ex(dev, ino, &cur_uid, &cur_gid, &cur_flags);
    vown_set_ex(dev, ino, uid, gid, 0U, cur_flags);
}

void sigsys_check_pid_ns_adopt(void) {
    if (!g_state.virt_pid_ns_pending) {
        return;
    }
    int32_t cur_pid = (int32_t)u_host_pid();
    if (cur_pid > 0 && cur_pid != g_state.virt_pid_ns_parent) {
        g_state.init_pid             = cur_pid;
        g_init_pid                   = (int)cur_pid;
        g_state.virt_ns_gen[1]       = g_state.virt_ns_gen[2];
        g_state.virt_pid_ns_pending  = 0U;
    }
}

void sigsys_apply_virt_ns(unsigned long ns_flags, int is_clone_child) {
    ns_flags &= U_CLONE_NEW_ALL;
    if (ns_flags == 0UL) {
        return;
    }
    uint32_t gen = ++g_state.virt_ns_seq;
    if (gen == 0U) {
        gen = ++g_state.virt_ns_seq;
    }
    g_state.virt_ns_mask |= (uint32_t)ns_flags;

    if (ns_flags & U_CLONE_NEWUSER) {
        g_state.virt_ns_gen[0] = gen;
        if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
            g_state.virt_uid == 0U && g_state.virt_euid == 0U &&
            g_state.virt_gid == 0U && g_state.virt_egid == 0U) {
            long hu = raw_syscall(U_NR_getuid, 0, 0, 0, 0, 0, 0);
            long hg = raw_syscall(U_NR_getgid, 0, 0, 0, 0, 0, 0);
            uint32_t u = (hu >= 0) ? (uint32_t)hu : 0U;
            uint32_t g = (hg >= 0) ? (uint32_t)hg : 0U;
            g_state.virt_uid = g_state.virt_euid = g_state.virt_suid = g_state.virt_fsuid = u;
            g_state.virt_gid = g_state.virt_egid = g_state.virt_sgid = g_state.virt_fsgid = g;
        }
        g_state.virt_uid_map_set    = 0U;
        g_state.virt_gid_map_set    = 0U;
        g_state.virt_setgroups_deny = 0U;
        /* Linux create_user_ns() grants a full capability set inside the new userns. */
        uint64_t def_caps           = sigsys_default_cap_mask();
        g_state.virt_cap_eff        = def_caps;
        g_state.virt_cap_prm        = def_caps;
        g_state.virt_cap_inh        = 0ULL;
        g_state.virt_cap_bnd        = def_caps;
        g_state.virt_cap_bnd_custom = 1U;
        g_state.virt_caps_custom    = 1U;
    }
    if (ns_flags & U_CLONE_NEWPID) {
        int32_t cur_pid = (int32_t)u_host_pid();
        g_state.virt_ns_gen[2] = gen;
        if (is_clone_child) {
            g_state.virt_ns_gen[1]      = gen;
            g_state.init_pid            = cur_pid;
            g_init_pid                  = (int)cur_pid;
            g_state.virt_pid_ns_pending = 0U;
        } else {
            g_state.virt_pid_ns_parent  = cur_pid;
            g_state.virt_pid_ns_pending = 1U;
        }
    }
    if (ns_flags & U_CLONE_NEWNET)    g_state.virt_ns_gen[3] = gen;
    if (ns_flags & U_CLONE_NEWNS) {
        g_state.virt_ns_gen[4] = gen;
        vmnt_on_newns();
    }
    if (ns_flags & U_CLONE_NEWIPC)    g_state.virt_ns_gen[5] = gen;
    if (ns_flags & U_CLONE_NEWUTS)    g_state.virt_ns_gen[6] = gen;
    if (ns_flags & U_CLONE_NEWCGROUP) g_state.virt_ns_gen[7] = gen;
}

static volatile uint32_t g_host_last_cap_p1 = 0U;

__attribute__((noinline)) uint32_t sigsys_host_last_cap(void) {
    uint32_t cached = u_atomic_load32_acq(&g_host_last_cap_p1);
    if (cached != 0U) {
        return cached - 1U;
    }
    int32_t last = -1;
    for (long cap = 0L; cap < 64L; cap++) {
        long kr = raw_syscall(U_NR_prctl, 23L /* PR_CAPBSET_READ */, cap, 0, 0, 0, 0);
        if (kr < 0) {
            break;
        }
        last = (int32_t)cap;
    }
    if (last < 0) {
        last = 37;
    }
    u_atomic_store32_rel(&g_host_last_cap_p1, (uint32_t)last + 1U);
    return (uint32_t)last;
}

__attribute__((noinline)) uint64_t sigsys_default_cap_mask(void) {
    uint32_t last = sigsys_host_last_cap();
    if (last >= 63U) {
        return ~0ULL;
    }
    return (1ULL << (last + 1U)) - 1ULL;
}

static __attribute__((noinline)) uint64_t sigsys_cur_cap_eff(void) {
    if (g_state.virt_caps_custom) {
        return g_state.virt_cap_eff;
    }
    uint64_t bnd = g_state.virt_cap_bnd_custom
                   ? g_state.virt_cap_bnd : sigsys_default_cap_mask();
    return (g_state.virt_euid == 0U &&
            ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
             (g_state.virt_ns_mask & U_CLONE_NEWUSER)))
           ? bnd : 0ULL;
}

static inline void sigsys_get_cur_caps(
    uint64_t *out_eff,
    uint64_t *out_prm,
    uint64_t *out_inh
) {
    if (g_state.virt_caps_custom) {
        *out_eff = g_state.virt_cap_eff;
        *out_prm = g_state.virt_cap_prm;
        *out_inh = g_state.virt_cap_inh;
    } else {
        uint64_t bnd = g_state.virt_cap_bnd_custom
                       ? g_state.virt_cap_bnd : sigsys_default_cap_mask();
        int has_virt = ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
                        (g_state.virt_ns_mask & U_CLONE_NEWUSER)) ? 1 : 0;
        *out_eff = (has_virt && g_state.virt_euid == 0U) ? bnd : 0ULL;
        *out_prm = (has_virt && (g_state.virt_uid == 0U || g_state.virt_euid == 0U ||
                    g_state.virt_suid == 0U)) ? bnd : 0ULL;
        *out_inh = 0ULL;
    }
}

static inline int sigsys_in_supp_group(uint32_t gid) {
    if (g_state.virt_groups_set) {
        uint32_t n = g_state.virt_ngroups;
        if (n > ULEXEC_MAX_VIRT_GROUPS) {
            n = ULEXEC_MAX_VIRT_GROUPS;
        }
        for (uint32_t i = 0U; i < n; i++) {
            if (g_state.virt_groups[i] == gid) {
                return 1;
            }
        }
    }
    return 0;
}

static inline int sigsys_in_virt_group(uint32_t gid) {
    if (gid == g_state.virt_egid || gid == g_state.virt_gid) {
        return 1;
    }
    return sigsys_in_supp_group(gid);
}

static inline int sigsys_is_proc_or_dev_vpath(const char *vp) {
    if (!vp) {
        return 0;
    }
    if (u_strncmp(vp, "/proc", 5) == 0 && (vp[5] == '\0' || vp[5] == '/')) {
        return 1;
    }
    if (u_strncmp(vp, "/dev", 4) == 0 && (vp[4] == '\0' || vp[4] == '/')) {
        if (u_strncmp(vp + 4, "/shm", 4) == 0 && (vp[8] == '\0' || vp[8] == '/')) {
            return 0;
        }
        return 1;
    }
    return 0;
}

static int sigsys_is_nosuid_vpath(const char *vpath) {
    if (!vpath || vpath[0] != '/') {
        return 0;
    }
    if (vmnt_is_nosuid_vpath(vpath)) {
        return 1;
    }
    size_t vlen = u_strlen(vpath);
    while (vlen > 1U && vpath[vlen - 1U] == '/') {
        vlen--;
    }
    int best_idx = vfs_cache_find_mount(vpath, vlen, NULL);
    if (best_idx >= 0 &&
        (g_state.cfg.mounts[best_idx].flags & ULEXEC_MOUNT_NOSUID) != 0U) {
        return 1;
    }
    return 0;
}

static volatile uint32_t g_devshm_ino_state = 0U; /* 0=unloaded, 1=initing, 2=loaded, 3=none */
static uint64_t          g_devshm_dev       = 0ULL;
static uint64_t          g_devshm_ino       = 0ULL;

static __attribute__((noinline)) int sigsys_is_dev_shm_host_ino(uint64_t dev, uint64_t ino) {
    uint32_t st = u_atomic_load32_acq(&g_devshm_ino_state);
    if (st == 0U) {
        if (u_atomic_cas32(&g_devshm_ino_state, 0U, 1U) == 0U) {
            uint32_t found = 3U;
            uint32_t mc = g_state.cfg.mount_count;
            if (mc > ULEXEC_MAX_MOUNTS) {
                mc = ULEXEC_MAX_MOUNTS;
            }
            for (uint32_t i = 0U; i < mc; i++) {
                if (u_strcmp(g_state.cfg.mounts[i].dst, "/dev/shm") == 0 &&
                    g_state.cfg.mounts[i].src[0] == '/') {
                    struct u_stat dst;
                    if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD,
                                    (long)(uintptr_t)g_state.cfg.mounts[i].src,
                                    (long)(uintptr_t)&dst, 0, 0, 0) == 0 &&
                        (dst.st_mode & U_S_IFMT) == U_S_IFDIR) {
                        g_devshm_dev = dst.st_dev;
                        g_devshm_ino = dst.st_ino;
                        found = 2U;
                    }
                    break;
                }
            }
            u_atomic_store32_rel(&g_devshm_ino_state, found);
            st = found;
        } else {
            for (int spin = 0; spin < 10000; spin++) {
                st = u_atomic_load32_acq(&g_devshm_ino_state);
                if (st >= 2U) {
                    break;
                }
                u_cpu_yield();
            }
        }
    } else if (st == 1U) {
        for (int spin = 0; spin < 10000; spin++) {
            st = u_atomic_load32_acq(&g_devshm_ino_state);
            if (st >= 2U) {
                break;
            }
            u_cpu_yield();
        }
    }
    return (st == 2U && dev == g_devshm_dev && ino == g_devshm_ino) ? 1 : 0;
}

/* #5: Normalize Termux/Android host-unpacked 0700 root-owned directories so
 * non-root processes can traverse standard rootfs dirs (/bin, /usr, /etc, etc.)
 * and write to /tmp|/var/tmp|/dev/shm, while strictly preserving 0700 on
 * /root, /etc/ssl/private, and any explicitly created/chmodded 0700 dirs. */
static uint32_t sigsys_effective_dir_mode(
    uint32_t    host_mode,
    uint32_t    fuid,
    uint32_t    fgid,
    uint32_t    vflags,
    const char *vpath
) {
    uint32_t pm = host_mode & 07777U;
    if (fuid == 0U && fgid == 0U && !(vflags & VOWN_F_EXPLICIT_DIR_700)) {
        if (vpath && vpath[0] == '/') {
            size_t vlen = u_strlen(vpath);
            while (vlen > 1U && vpath[vlen - 1U] == '/') {
                vlen--;
            }
            if (pm == 0700U) {
                if ((vlen == 4U && u_memcmp(vpath, "/tmp", 4U) == 0) ||
                    (vlen == 8U && u_memcmp(vpath, "/var/tmp", 8U) == 0) ||
                    (vlen == 8U && u_memcmp(vpath, "/dev/shm", 8U) == 0)) {
                    return (host_mode & ~07777U) | 01777U;
                }
                if ((vlen == 5U && u_memcmp(vpath, "/root", 5U) == 0) ||
                    (vlen > 5U && u_memcmp(vpath, "/root/", 6U) == 0) ||
                    (vlen == 16U && u_memcmp(vpath, "/etc/ssl/private", 16U) == 0) ||
                    (vlen > 16U && u_memcmp(vpath, "/etc/ssl/private/", 17U) == 0)) {
                    return host_mode;
                }
                return (host_mode & ~07777U) | 0755U;
            }
            if (pm == 0777U && vlen == 8U && u_memcmp(vpath, "/dev/shm", 8U) == 0) {
                return (host_mode & ~07777U) | 01777U;
            }
        } else if (pm == 0700U) {
            return (host_mode & ~07777U) | 0755U;
        }
    }
    return host_mode;
}

static int sigsys_eval_dac_bits(
    uint32_t eff_mode,
    uint32_t fuid,
    uint32_t fgid,
    uint32_t chk_uid,
    uint32_t chk_gid,
    int      need_rwx
) {
    if (chk_uid == 0U || need_rwx == 0) {
        return 0;
    }
    uint32_t perm;
    if (chk_uid == fuid) {
        perm = (eff_mode >> 6) & 7U;
    } else if (chk_gid == fgid || sigsys_in_supp_group(fgid)) {
        perm = (eff_mode >> 3) & 7U;
    } else {
        perm = eff_mode & 7U;
    }
    if (((uint32_t)need_rwx & perm) != (uint32_t)need_rwx) {
        return -U_EACCES;
    }
    return 0;
}

static void sigsys_finalize_stat_fd(const char *host_path_or_null, int fd_or_neg1, void *stat_buf) {
    vfs_uphl_adjust_stat(host_path_or_null, stat_buf);
    if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
        struct u_stat st;
        u_memcpy(&st, stat_buf, sizeof(st));
        uint32_t vuid = 0U, vgid = 0U, vflags = 0U;
        vown_resolve(st.st_dev, st.st_ino, host_path_or_null, fd_or_neg1, NULL,
                     &vuid, &vgid, &vflags);
        uint8_t *sb = (uint8_t *)stat_buf;
        u_memcpy(sb + U_STAT_UID_OFFSET, &vuid, sizeof(uint32_t));
        u_memcpy(sb + U_STAT_GID_OFFSET, &vgid, sizeof(uint32_t));
        if ((vflags & (VOWN_F_VIRT_SUID | VOWN_F_VIRT_SGID)) != 0U &&
            (st.st_mode & U_S_IFMT) == U_S_IFREG) {
            uint32_t smode = st.st_mode;
            if (vflags & VOWN_F_VIRT_SUID) smode |= 04000U;
            if (vflags & VOWN_F_VIRT_SGID) smode |= 02000U;
            u_memcpy(sb + U_STAT_MODE_OFFSET, &smode, sizeof(uint32_t));
        } else if ((st.st_mode & U_S_IFMT) == U_S_IFDIR) {
            uint32_t pm = st.st_mode & 07777U;
            if ((pm == 0700U || pm == 0777U) && vuid == 0U && vgid == 0U &&
                !(vflags & VOWN_F_EXPLICIT_DIR_700) &&
                sigsys_is_dev_shm_host_ino(st.st_dev, st.st_ino)) {
                uint32_t smode = (st.st_mode & ~07777U) | 01777U;
                u_memcpy(sb + U_STAT_MODE_OFFSET, &smode, sizeof(uint32_t));
            }
        }
    }
}

static __attribute__((unused)) void sigsys_finalize_stat(const char *host_path_or_null, void *stat_buf) {
    sigsys_finalize_stat_fd(host_path_or_null, -1, stat_buf);
}

static void sigsys_finalize_statx_fd(const char *host_path_or_null, int fd_or_neg1, void *stx_buf) {
    vfs_uphl_adjust_statx(host_path_or_null, stx_buf);
    if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
        uint8_t *sxb = (uint8_t *)stx_buf;
        uint64_t ino = 0ULL;
        uint32_t dmaj = 0U, dmin = 0U;
        u_memcpy(&ino,  sxb + 32,  sizeof(ino));
        u_memcpy(&dmaj, sxb + 136, sizeof(dmaj));
        u_memcpy(&dmin, sxb + 140, sizeof(dmin));
        uint64_t dev = ((uint64_t)(dmaj & ~0xfffU) << 32) |
                       ((uint64_t)(dmaj &  0xfffU) << 8)  |
                       ((uint64_t)(dmin & ~0xffU)  << 12) |
                       (uint64_t)(dmin & 0xffU);
        uint32_t vuid = 0U, vgid = 0U, vflags = 0U;
        vown_resolve(dev, ino, host_path_or_null, fd_or_neg1, NULL,
                     &vuid, &vgid, &vflags);
        u_memcpy(sxb + U_STATX_UID_OFFSET, &vuid, sizeof(uint32_t));
        u_memcpy(sxb + U_STATX_GID_OFFSET, &vgid, sizeof(uint32_t));
        uint16_t stx_mode = 0;
        u_memcpy(&stx_mode, sxb + U_STATX_MODE_OFFSET, sizeof(stx_mode));
        uint32_t ftype = (uint32_t)stx_mode & U_S_IFMT;
        if ((vflags & (VOWN_F_VIRT_SUID | VOWN_F_VIRT_SGID)) != 0U &&
            ftype == U_S_IFREG) {
            if (vflags & VOWN_F_VIRT_SUID) stx_mode |= 04000U;
            if (vflags & VOWN_F_VIRT_SGID) stx_mode |= 02000U;
            u_memcpy(sxb + U_STATX_MODE_OFFSET, &stx_mode, sizeof(stx_mode));
        } else if (ftype == U_S_IFDIR) {
            uint32_t pm = (uint32_t)stx_mode & 07777U;
            if ((pm == 0700U || pm == 0777U) && vuid == 0U && vgid == 0U &&
                !(vflags & VOWN_F_EXPLICIT_DIR_700) &&
                sigsys_is_dev_shm_host_ino(dev, ino)) {
                stx_mode = (uint16_t)(((uint32_t)stx_mode & ~07777U) | 01777U);
                u_memcpy(sxb + U_STATX_MODE_OFFSET, &stx_mode, sizeof(stx_mode));
            }
        }
    }
}

/* Look up parent directory S_ISGID (02000) & virtual GID using in-place NUL swap
 * on host_path (0 bytes stack path buffer, supports full 4096B paths). */
static int sigsys_parent_isgid_gid(char *host_path, uint32_t *out_gid, int *out_isgid) {
    if (out_isgid) {
        *out_isgid = 0;
    }
    if (!host_path || host_path[0] != '/') {
        return 0;
    }
    size_t len = u_strlen(host_path);
    while (len > 1U && host_path[len - 1U] == '/') {
        len--;
    }
    size_t slash = len;
    while (slash > 0U && host_path[slash - 1U] != '/') {
        slash--;
    }
    if (slash == 0U) {
        return 0;
    }
    struct u_stat pst;
    long sr;
    if (slash == 1U) {
        int p_dfd;
        const char *p_rel;
        vfs_cache_host_rel("/", &p_dfd, &p_rel);
        sr = raw_syscall(U_NR_newfstatat, (long)p_dfd, (long)(uintptr_t)p_rel,
                         (long)(uintptr_t)&pst, 0, 0, 0);
    } else {
        size_t nul_pos = slash - 1U;
        char saved = host_path[nul_pos];
        host_path[nul_pos] = '\0';
        int p_dfd;
        const char *p_rel;
        vfs_cache_host_rel(host_path, &p_dfd, &p_rel);
        sr = raw_syscall(U_NR_newfstatat, (long)p_dfd, (long)(uintptr_t)p_rel,
                         (long)(uintptr_t)&pst, 0, 0, 0);
        host_path[nul_pos] = saved;
    }
    if (sr == 0 && (pst.st_mode & 02000U /* S_ISGID */) != 0U) {
        uint32_t puid = 0U, pgid = 0U;
        if (slash == 1U) {
            vown_resolve(pst.st_dev, pst.st_ino, "/", -1, NULL, &puid, &pgid, NULL);
        } else {
            size_t nul_pos = slash - 1U;
            char saved = host_path[nul_pos];
            host_path[nul_pos] = '\0';
            vown_resolve(pst.st_dev, pst.st_ino, host_path, -1, NULL, &puid, &pgid, NULL);
            host_path[nul_pos] = saved;
        }
        if (out_gid) {
            *out_gid = pgid;
        }
        if (out_isgid) {
            *out_isgid = 1;
        }
        return 1;
    }
    return 0;
}

__attribute__((noinline)) void sigsys_vown_note_created_path(
    char *host_path,
    int   is_mkdir
) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT)) {
        return;
    }
    uint32_t def_uid = 0U, def_gid = 0U;
    int in_home = vown_match_home_host(host_path, &def_uid, &def_gid);
    int fast_skip = (!in_home && (g_state.virt_euid | g_state.virt_egid) == 0U &&
                     !vown_has_entries()) ? 1 : 0;
    if (fast_skip && !is_mkdir) {
        return;
    }
    int h_dfd;
    const char *h_rel;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
    struct u_stat st;
    if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                    (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) != 0) {
        return;
    }
    uint32_t vflags = 0U;
    if (is_mkdir && (st.st_mode & U_S_IFMT) == U_S_IFDIR &&
        (st.st_mode & 07777U) == 0700U) {
        vflags |= VOWN_F_EXPLICIT_DIR_700;
    }
    if (fast_skip && vflags == 0U) {
        return;
    }
    uint32_t gid = g_state.virt_egid;
    uint32_t pgid = 0U;
    int parent_isgid = 0;
    if (sigsys_parent_isgid_gid(host_path, &pgid, &parent_isgid)) {
        gid = pgid;
    }
    if (parent_isgid && (st.st_mode & U_S_IFMT) == U_S_IFDIR &&
        (st.st_mode & 02000U) == 0U) {
        raw_syscall(U_NR_fchmodat, (long)h_dfd, (long)(uintptr_t)h_rel,
                    (long)((st.st_mode & 07777U) | 02000U), 0, 0, 0);
    }
    if (in_home) {
        if (g_state.virt_euid == def_uid && gid == def_gid && vflags == 0U) {
            /* Matches /home/<user> default: keep 0 vown slots (unless OverlayFS export-diff has headroom). */
            if (!(g_state.cfg.flags & ULEXEC_FLAG_OVERLAYFS) ||
                !g_vown_tbl || g_vown_tbl->count >= (VOWN_SLOTS / 2U)) {
                if (vown_has_entries()) {
                    vown_clear(st.st_dev, st.st_ino);
                }
                return;
            }
        } else if (g_state.virt_euid == 0U && gid == 0U) {
            vflags |= VOWN_F_EXPLICIT_OWNER;
        }
    }
    vown_set_ex(st.st_dev, st.st_ino, g_state.virt_euid, gid,
                st.st_mode & 07777U, vflags);
}

static __attribute__((noinline)) void sigsys_vown_note_created_fd(
    int   fd,
    char *host_path,
    int   path_is_parent
) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) || fd < 0) {
        return;
    }
    uint32_t def_uid = 0U, def_gid = 0U;
    int in_home = host_path ? vown_match_home_host(host_path, &def_uid, &def_gid)
                            : vown_match_home_fd(fd, &def_uid, &def_gid);
    if (!in_home && (g_state.virt_euid | g_state.virt_egid) == 0U && !vown_has_entries()) {
        return;
    }
    uint32_t gid = g_state.virt_egid;
    if (path_is_parent) {
        if (host_path && host_path[0] == '/') {
            int p_dfd;
            const char *p_rel;
            vfs_cache_host_rel(host_path, &p_dfd, &p_rel);
            struct u_stat pst;
            if (raw_syscall(U_NR_newfstatat, (long)p_dfd, (long)(uintptr_t)p_rel,
                            (long)(uintptr_t)&pst, 0, 0, 0) == 0 &&
                (pst.st_mode & 02000U /* S_ISGID */) != 0U) {
                uint32_t puid = 0U, pgid = 0U;
                vown_resolve(pst.st_dev, pst.st_ino, host_path, -1, NULL, &puid, &pgid, NULL);
                gid = pgid;
            }
        }
    } else if (host_path) {
        uint32_t pgid = 0U;
        int parent_isgid = 0;
        if (sigsys_parent_isgid_gid(host_path, &pgid, &parent_isgid)) {
            gid = pgid;
        }
    }
    struct u_stat st;
    if (raw_syscall(U_NR_fstat, (long)fd, (long)(uintptr_t)&st, 0, 0, 0, 0) == 0) {
        uint32_t vflags = 0U;
        if (in_home) {
            if (g_state.virt_euid == def_uid && gid == def_gid) {
                if (!(g_state.cfg.flags & ULEXEC_FLAG_OVERLAYFS) ||
                    !g_vown_tbl || g_vown_tbl->count >= (VOWN_SLOTS / 2U)) {
                    if (vown_has_entries()) {
                        vown_clear(st.st_dev, st.st_ino);
                    }
                    return;
                }
            } else if (g_state.virt_euid == 0U && gid == 0U) {
                vflags |= VOWN_F_EXPLICIT_OWNER;
            }
        }
        vown_set_ex(st.st_dev, st.st_ino, g_state.virt_euid, gid, 0U, vflags);
    }
}

/* Track VOWN_F_EXPLICIT_DIR_700 on dirs and virtual SUID/SGID fallback on regfiles after chmod. */
static __attribute__((noinline)) void sigsys_vown_on_chmod_done(
    int         is_fd,
    int         fd,
    const char *host_path,
    int         cflags,
    long        req_mode
) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT)) {
        return;
    }
    struct u_stat st;
    long sr;
    if (is_fd) {
        if ((cflags & U_AT_EMPTY_PATH) && fd == U_AT_FDCWD) {
            sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)"",
                             (long)(uintptr_t)&st, (long)U_AT_EMPTY_PATH, 0, 0);
        } else {
            sr = raw_syscall(U_NR_fstat, (long)fd, (long)(uintptr_t)&st, 0, 0, 0, 0);
            if (sr == -U_EBADF && (cflags & U_AT_EMPTY_PATH)) {
                sr = raw_syscall(U_NR_newfstatat, (long)fd, (long)(uintptr_t)"",
                                 (long)(uintptr_t)&st, (long)U_AT_EMPTY_PATH, 0, 0);
            }
        }
    } else {
        if (!host_path) {
            return;
        }
        int h_dfd;
        const char *h_rel;
        vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
        sr = raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                         (long)(uintptr_t)&st,
                         (long)(cflags & U_AT_SYMLINK_NOFOLLOW), 0, 0);
    }
    if (sr != 0) {
        return;
    }
    uint32_t ftype = st.st_mode & U_S_IFMT;
    uint32_t fuid = 0U, fgid = 0U, vflags = 0U;
    vown_resolve(st.st_dev, st.st_ino, is_fd ? NULL : host_path, is_fd ? fd : -1, NULL,
                 &fuid, &fgid, &vflags);
    uint32_t new_flags = vflags;
    if (ftype == U_S_IFDIR) {
        if ((req_mode & 07777L) == 0700L) {
            new_flags |= VOWN_F_EXPLICIT_DIR_700;
        } else {
            new_flags &= ~VOWN_F_EXPLICIT_DIR_700;
        }
    } else if (ftype == U_S_IFREG) {
        /* VERIFY-ON-DEVICE(android-12-sdcardfs): virtual SUID/SGID fallback when host FS strips 06000 bits. */
        if ((req_mode & 04000L) != 0L && (st.st_mode & 04000U) == 0U) {
            new_flags |= VOWN_F_VIRT_SUID;
        } else {
            new_flags &= ~VOWN_F_VIRT_SUID;
        }
        if ((req_mode & 02000L) != 0L && (st.st_mode & 02000U) == 0U) {
            new_flags |= VOWN_F_VIRT_SGID;
        } else {
            new_flags &= ~VOWN_F_VIRT_SGID;
        }
    }
    if (new_flags != vflags) {
        vown_set_ex(st.st_dev, st.st_ino, fuid, fgid, st.st_mode & 07777U, new_flags);
    }
}

static void sigsys_vown_apply_write_suid(
    uint64_t    dev,
    uint64_t    ino,
    uint32_t    st_mode,
    uint32_t    extra_suid_bits,
    const char *host_path,
    int         fd
) {
    if ((st_mode & U_S_IFMT) != U_S_IFREG) {
        return;
    }
    if ((sigsys_cur_cap_eff() & (1ULL << 4 /* CAP_FSETID */)) != 0ULL) {
        uint32_t cur_suid_bits = (st_mode | extra_suid_bits) & 06000U;
        if (cur_suid_bits != 0U) {
            uint32_t fuid = 0U, fgid = 0U, vflags = 0U;
            vown_resolve(dev, ino, host_path, fd, NULL, &fuid, &fgid, &vflags);
            uint32_t new_flags = vflags;
            if (cur_suid_bits & 04000U) {
                new_flags |= VOWN_F_VIRT_SUID;
            }
            if (cur_suid_bits & 02000U) {
                new_flags |= VOWN_F_VIRT_SGID;
            }
            if (new_flags != vflags) {
                vown_set_ex(dev, ino, fuid, fgid,
                            (st_mode | cur_suid_bits) & 07777U, new_flags);
            }
        }
    } else if (vown_has_entries()) {
        uint32_t fuid = 0U, fgid = 0U, vflags = 0U;
        if (vown_lookup_ex(dev, ino, &fuid, &fgid, &vflags) &&
            (vflags & (VOWN_F_VIRT_SUID | VOWN_F_VIRT_SGID)) != 0U) {
            vflags &= ~(VOWN_F_VIRT_SUID | VOWN_F_VIRT_SGID);
            vown_set_ex(dev, ino, fuid, fgid, st_mode & 07777U, vflags);
        }
    }
}

static __attribute__((noinline)) void sigsys_vown_on_open_write(
    int      fd,
    int      oflags,
    uint32_t pre_suid_bits
) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) || fd < 0 ||
        (oflags & U_O_PATH) != 0) {
        return;
    }
    int accmode = oflags & 3;
    if (accmode != U_O_WRONLY && accmode != U_O_RDWR &&
        (oflags & U_O_TRUNC) == 0) {
        return;
    }
    int has_fsetid = ((sigsys_cur_cap_eff() & (1ULL << 4 /* CAP_FSETID */)) != 0ULL) ? 1 : 0;
    if (!has_fsetid && !vown_has_entries()) {
        return;
    }
    struct u_stat st;
    if (raw_syscall(U_NR_fstat, (long)fd, (long)(uintptr_t)&st, 0, 0, 0, 0) != 0) {
        return;
    }
    sigsys_vown_apply_write_suid(st.st_dev, st.st_ino, st.st_mode, pre_suid_bits, NULL, fd);
}

static __attribute__((noinline)) void sigsys_vown_pre_unlink(
    const char *host_path,
    uint64_t   *out_dev,
    uint64_t   *out_ino
) {
    *out_dev = 0ULL;
    *out_ino = 0ULL;
    if (!vown_has_entries() || !host_path) {
        return;
    }
    int h_dfd;
    const char *h_rel;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
    struct u_stat st;
    if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                    (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
        if ((st.st_mode & U_S_IFMT) == U_S_IFDIR || st.st_nlink <= 1U) {
            *out_dev = st.st_dev;
            *out_ino = st.st_ino;
        }
    }
}

/* Check POSIX target-file DAC bits for non-root virtual UID under FAKE_ROOT. */
static __attribute__((noinline)) int sigsys_nonroot_check_mode(
    uint32_t    st_mode,
    uint64_t    st_dev,
    uint64_t    st_ino,
    uint32_t    chk_uid,
    uint32_t    chk_gid,
    int         need_rwx,
    const char *vpath,
    const char *host_path,
    int         fd
) {
    if (chk_uid == 0U || need_rwx == 0) {
        return 0;
    }
    uint32_t fuid = 0U, fgid = 0U, vflags = 0U;
    vown_resolve(st_dev, st_ino, host_path, fd, vpath, &fuid, &fgid, &vflags);
    uint32_t eff_mode = st_mode;
    if ((st_mode & U_S_IFMT) == U_S_IFDIR) {
        eff_mode = sigsys_effective_dir_mode(st_mode, fuid, fgid, vflags, vpath);
    }
    return sigsys_eval_dac_bits(eff_mode, fuid, fgid, chk_uid, chk_gid, need_rwx);
}

int __attribute__((noinline)) sigsys_nonroot_check_dir_dac(
    const char *vpath,
    const char *host_path,
    uint32_t    chk_uid,
    uint32_t    chk_gid,
    int         need_rwx
) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
        chk_uid == 0U || need_rwx == 0) {
        return 0;
    }
    if (!host_path || host_path[0] == '\0' || sigsys_is_proc_or_dev_vpath(vpath)) {
        return 0;
    }
    int h_dfd;
    const char *h_rel;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
    struct u_stat st;
    long sr = raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                          (long)(uintptr_t)&st, 0, 0, 0);
    if (sr != 0 || (st.st_mode & U_S_IFMT) != U_S_IFDIR) {
        return 0;
    }
    uint32_t fuid = 0U, fgid = 0U, vflags = 0U;
    vown_resolve(st.st_dev, st.st_ino, host_path, -1, vpath, &fuid, &fgid, &vflags);
    uint32_t eff_mode = sigsys_effective_dir_mode(st.st_mode, fuid, fgid, vflags, vpath);
    return sigsys_eval_dac_bits(eff_mode, fuid, fgid, chk_uid, chk_gid, need_rwx);
}

int __attribute__((noinline)) sigsys_nonroot_check_parent_dac_path(
    char *vpath,
    char *host_path,
    int   need_rwx
) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
        g_state.virt_euid == 0U || need_rwx == 0) {
        return 0;
    }
    if (!vpath || vpath[0] != '/' || !host_path || host_path[0] != '/') {
        return 0;
    }
    size_t vlen = u_strlen(vpath);
    while (vlen > 1U && vpath[vlen - 1U] == '/') {
        vlen--;
    }
    if (vlen <= 1U) {
        return sigsys_nonroot_check_dir_dac("/", host_path,
                                            g_state.virt_euid, g_state.virt_egid,
                                            need_rwx);
    }
    size_t mdst = 0U;
    int midx = vfs_cache_find_mount(vpath, vlen, &mdst);
    int need_resolve = (midx >= 0 && mdst == vlen) ? 1 : 0;

    size_t vslash = vlen;
    while (vslash > 0U && vpath[vslash - 1U] != '/') {
        vslash--;
    }
    size_t vnul = (vslash <= 1U) ? 1U : (vslash - 1U);
    char vsaved = vpath[vnul];
    vpath[vnul] = '\0';

    int rc = 0;
    if (!need_resolve) {
        size_t hlen = u_strlen(host_path);
        while (hlen > 1U && host_path[hlen - 1U] == '/') {
            hlen--;
        }
        if (hlen <= 1U) {
            need_resolve = 1;
        } else {
            size_t hslash = hlen;
            while (hslash > 0U && host_path[hslash - 1U] != '/') {
                hslash--;
            }
            size_t hnul = (hslash <= 1U) ? 1U : (hslash - 1U);
            char hsaved = host_path[hnul];
            host_path[hnul] = '\0';
            if (vfs_overlay_active()) {
                int p_dfd;
                const char *p_rel;
                vfs_cache_host_rel(host_path, &p_dfd, &p_rel);
                struct u_stat pst;
                if (raw_syscall(U_NR_newfstatat, (long)p_dfd, (long)(uintptr_t)p_rel,
                                (long)(uintptr_t)&pst, 0, 0, 0) < 0) {
                    need_resolve = 1;
                }
            }
            if (!need_resolve) {
                rc = sigsys_nonroot_check_dir_dac(vpath, host_path,
                                                  g_state.virt_euid, g_state.virt_egid,
                                                  need_rwx);
            }
            host_path[hnul] = hsaved;
        }
    }
    if (need_resolve) {
        ulexec_scratch_t *tmp_sc = ulexec_acquire_scratch();
        if (tmp_sc) {
            if (vfs_resolve_path(vpath, VFS_FOLLOW_FINAL | VFS_RESOLVE_NO_DAC,
                                 tmp_sc->path_a, sizeof(tmp_sc->path_a)) == 0) {
                rc = sigsys_nonroot_check_dir_dac(vpath, tmp_sc->path_a,
                                                  g_state.virt_euid, g_state.virt_egid,
                                                  need_rwx);
            }
            ulexec_release_scratch(tmp_sc);
        }
    }

    vpath[vnul] = vsaved;
    return rc;
}

static __attribute__((noinline)) int sigsys_nonroot_check_target_dac(
    const char *vpath,
    const char *host_path,
    int         follow_symlink,
    int         need_rwx
) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) || g_state.virt_euid == 0U) {
        return 0;
    }
    if (need_rwx == 0 || sigsys_is_proc_or_dev_vpath(vpath)) {
        return 0;
    }
    int h_dfd;
    const char *h_rel;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
    struct u_stat st;
    long sr = raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                          (long)(uintptr_t)&st,
                          follow_symlink ? 0L : (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
    if (sr < 0) {
        return 0; /* Let kernel return ENOENT/ENOTDIR/etc. */
    }
    uint32_t ft = st.st_mode & U_S_IFMT;
    if (ft != U_S_IFREG && ft != U_S_IFDIR) {
        return 0;
    }
    return sigsys_nonroot_check_mode(st.st_mode, st.st_dev, st.st_ino,
                                     g_state.virt_euid, g_state.virt_egid,
                                     need_rwx, vpath, host_path, -1);
}

/* Enforce Linux MAY_WRITE DAC check on non-abstract AF_UNIX connect()/sendto(). */
int __attribute__((noinline)) sigsys_nonroot_check_unix_connect_dac(
    const char *vpath,
    const char *host_path
) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) || g_state.virt_euid == 0U) {
        return 0;
    }
    if (!host_path || host_path[0] == '\0') {
        return 0;
    }
    /* Exempt the container's active virtual GPU sidecar socket: the host file
     * stays 0600 for host-side isolation while per-guest-PID isolation is
     * enforced by uproot-gpud SO_PEERCRED owner_pid checks. */
    if (g_state.gpu_enabled != 0U && g_state.gpu_sock[0] == '/') {
        size_t gslen = u_strlen(g_state.gpu_sock);
        size_t hlen  = u_strlen(host_path);
        if ((hlen == gslen && u_memcmp(host_path, g_state.gpu_sock, gslen) == 0) ||
            (hlen == gslen + 3U && u_memcmp(host_path, g_state.gpu_sock, gslen) == 0 &&
             u_memcmp(host_path + gslen, ".mc", 3U) == 0)) {
            return 0;
        }
    }
    int h_dfd;
    const char *h_rel;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
    struct u_stat st;
    long sr = raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                          (long)(uintptr_t)&st, 0, 0, 0);
    if (sr < 0 || (st.st_mode & U_S_IFMT) != U_S_IFSOCK) {
        return 0;
    }
    uint32_t fuid = 0U, fgid = 0U, vflags = 0U;
    vown_resolve(st.st_dev, st.st_ino, host_path, -1, vpath, &fuid, &fgid, &vflags);
    return sigsys_eval_dac_bits(st.st_mode, fuid, fgid,
                                g_state.virt_euid, g_state.virt_egid,
                                2 /* W_OK */);
}

/* Enforce sticky bit (0o1777 / S_ISVTX) on unlink/rename when virtual euid != 0. */
static __attribute__((noinline)) int sigsys_nonroot_check_sticky(const char *host_path) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) || g_state.virt_euid == 0U) {
        return 0;
    }
    if (!host_path || host_path[0] != '/') {
        return 0;
    }
    size_t len = u_strlen(host_path);
    while (len > 1U && host_path[len - 1U] == '/') {
        len--;
    }
    size_t slash = len;
    while (slash > 0U && host_path[slash - 1U] != '/') {
        slash--;
    }
    char pdir[512];
    if (slash <= 1U) {
        pdir[0] = '/';
        pdir[1] = '\0';
    } else {
        size_t plen = slash - 1U;
        if (plen >= sizeof(pdir)) {
            return 0;
        }
        u_memcpy(pdir, host_path, plen);
        pdir[plen] = '\0';
    }
    int p_dfd;
    const char *p_rel;
    vfs_cache_host_rel(pdir, &p_dfd, &p_rel);
    struct u_stat pst;
    if (raw_syscall(U_NR_newfstatat, (long)p_dfd, (long)(uintptr_t)p_rel,
                    (long)(uintptr_t)&pst, 0, 0, 0) < 0) {
        return 0;
    }
    uint32_t dir_uid = 0U, dir_gid = 0U, dir_flags = 0U;
    int dir_resolved = 0;
    int is_sticky = ((pst.st_mode & 01000U /* S_ISVTX */) != 0U) ? 1 : 0;
    if (!is_sticky) {
        uint32_t pm = pst.st_mode & 07777U;
        if ((pm == 0700U || pm == 0777U) &&
            sigsys_is_dev_shm_host_ino(pst.st_dev, pst.st_ino)) {
            vown_resolve(pst.st_dev, pst.st_ino, pdir, -1, NULL,
                         &dir_uid, &dir_gid, &dir_flags);
            dir_resolved = 1;
            if (dir_uid == 0U && dir_gid == 0U && !(dir_flags & VOWN_F_EXPLICIT_DIR_700)) {
                is_sticky = 1;
            }
        }
    }
    if (!is_sticky) {
        return 0;
    }
    int f_dfd;
    const char *f_rel;
    vfs_cache_host_rel(host_path, &f_dfd, &f_rel);
    struct u_stat fst;
    if (raw_syscall(U_NR_newfstatat, (long)f_dfd, (long)(uintptr_t)f_rel,
                    (long)(uintptr_t)&fst, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) < 0) {
        return 0; /* Missing target: let kernel return ENOENT */
    }
    uint32_t file_uid = 0U;
    if (!dir_resolved) {
        vown_resolve(pst.st_dev, pst.st_ino, pdir, -1, NULL, &dir_uid, NULL, NULL);
    }
    vown_resolve(fst.st_dev, fst.st_ino, host_path, -1, NULL, &file_uid, NULL, NULL);
    if (g_state.virt_euid != dir_uid && g_state.virt_euid != file_uid) {
        return -U_EPERM;
    }
    return 0;
}

/* Enforce non-root virtual ownership & S_ISGID stripping on chmod/fchmod/fchmodat/fchmodat2. */
static __attribute__((noinline)) int sigsys_nonroot_check_chmod(
    int         is_fd,
    int         fd,
    const char *host_path,
    int         cflags,
    long       *mode_io
) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) || g_state.virt_euid == 0U) {
        return 0;
    }
    struct u_stat st;
    long sr;
    if (is_fd) {
        if ((cflags & U_AT_EMPTY_PATH) && fd == U_AT_FDCWD) {
            sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)"",
                             (long)(uintptr_t)&st, (long)U_AT_EMPTY_PATH, 0, 0);
        } else {
            sr = raw_syscall(U_NR_fstat, (long)fd, (long)(uintptr_t)&st, 0, 0, 0, 0);
            if (sr == -U_EBADF && (cflags & U_AT_EMPTY_PATH)) {
                sr = raw_syscall(U_NR_newfstatat, (long)fd, (long)(uintptr_t)"",
                                 (long)(uintptr_t)&st, (long)U_AT_EMPTY_PATH, 0, 0);
            }
        }
    } else {
        if (!host_path) {
            return 0;
        }
        int h_dfd;
        const char *h_rel;
        vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
        sr = raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                         (long)(uintptr_t)&st,
                         (long)(cflags & U_AT_SYMLINK_NOFOLLOW), 0, 0);
    }
    if (sr < 0) {
        return 0; /* Let kernel return exact -ENOENT/-EBADF/-ENOTDIR */
    }
    if (((cflags & U_AT_SYMLINK_NOFOLLOW) || (is_fd && (cflags & U_AT_EMPTY_PATH))) &&
        (st.st_mode & U_S_IFMT) == U_S_IFLNK) {
        return 0;
    }
    uint32_t fuid = 0U, fgid = 0U;
    vown_resolve(st.st_dev, st.st_ino, is_fd ? NULL : host_path, is_fd ? fd : -1, NULL,
                 &fuid, &fgid, NULL);
    if (fuid != g_state.virt_euid) {
        return -U_EPERM;
    }
    if (mode_io && (*mode_io & 02000L) &&
        fgid != g_state.virt_egid && !sigsys_in_virt_group(fgid)) {
        *mode_io &= ~02000L;
    }
    return 0;
}

/* Shared fake-root chown implementation: validates perms, updates vown, clears SUID/SGID. */
static __attribute__((noinline)) long sigsys_fakeroot_apply_chown(
    int         is_fd,
    int         fd,
    const char *host_path,
    int         cflags,
    uint32_t    req_uid,
    uint32_t    req_gid
) {
    struct u_stat st;
    long sr;
    int h_dfd = U_AT_FDCWD;
    const char *h_rel = "";
    if (is_fd) {
        if ((cflags & U_AT_EMPTY_PATH) && fd == U_AT_FDCWD) {
            sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)"",
                             (long)(uintptr_t)&st, (long)U_AT_EMPTY_PATH, 0, 0);
        } else {
            sr = raw_syscall(U_NR_fstat, (long)fd, (long)(uintptr_t)&st, 0, 0, 0, 0);
        }
    } else {
        vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
        sr = raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                         (long)(uintptr_t)&st,
                         (long)(cflags & U_AT_SYMLINK_NOFOLLOW), 0, 0);
    }
    if (sr < 0) {
        return sr;
    }

    uint32_t cur_uid = 0U, cur_gid = 0U, cur_flags = 0U;
    vown_resolve(st.st_dev, st.st_ino, is_fd ? NULL : host_path, is_fd ? fd : -1, NULL,
                 &cur_uid, &cur_gid, &cur_flags);
    uint32_t new_uid = (req_uid == ~0U) ? cur_uid : req_uid;
    uint32_t new_gid = (req_gid == ~0U) ? cur_gid : req_gid;

    if (g_state.virt_euid != 0U) {
        if (new_uid != cur_uid || g_state.virt_euid != cur_uid) {
            return -U_EPERM;
        }
        if (new_gid != cur_gid && !sigsys_in_virt_group(new_gid)) {
            return -U_EPERM;
        }
    }

    uint32_t new_flags = cur_flags & ~VOWN_F_EXPLICIT_OWNER;
    if ((st.st_mode & U_S_IFMT) == U_S_IFREG &&
        (req_uid != ~0U || req_gid != ~0U)) {
        new_flags &= ~(VOWN_F_VIRT_SUID | VOWN_F_VIRT_SGID);
    }
    uint32_t def_uid = 0U, def_gid = 0U;
    int in_home = is_fd ? vown_match_home_fd(fd, &def_uid, &def_gid)
                        : vown_match_home_host(host_path, &def_uid, &def_gid);
    if (in_home) {
        if (new_uid == def_uid && new_gid == def_gid && new_flags == 0U &&
            (!(g_state.cfg.flags & ULEXEC_FLAG_OVERLAYFS) ||
             !g_vown_tbl || g_vown_tbl->count >= (VOWN_SLOTS / 2U))) {
            vown_clear(st.st_dev, st.st_ino);
        } else {
            if (new_uid == 0U && new_gid == 0U) {
                new_flags |= VOWN_F_EXPLICIT_OWNER;
            }
            vown_set_ex(st.st_dev, st.st_ino, new_uid, new_gid,
                        st.st_mode & 07777U, new_flags);
        }
    } else {
        vown_set_ex(st.st_dev, st.st_ino, new_uid, new_gid,
                    st.st_mode & 07777U, new_flags);
    }

    /* POSIX/Linux: chown on a regular file clears S_ISUID (and S_ISGID when S_IXGRP set). */
    if ((st.st_mode & U_S_IFMT) == U_S_IFREG &&
        (req_uid != ~0U || req_gid != ~0U)) {
        uint32_t cur_mode = st.st_mode & 07777U;
        uint32_t new_mode = cur_mode & ~04000U;
        if (new_mode & 00010U) {
            new_mode &= ~02000U;
        }
        if (new_mode != cur_mode) {
            if (is_fd && fd >= 0) {
                raw_syscall(U_NR_fchmod, (long)fd, (long)new_mode, 0, 0, 0, 0);
            } else if (!is_fd) {
                raw_syscall(U_NR_fchmodat, (long)h_dfd, (long)(uintptr_t)h_rel,
                            (long)new_mode, 0, 0, 0);
            }
        }
    }
    return 0;
}

/* Out-of-line close_range handler protecting cfg_fd AND active vshm lock_fds
 * without inflating sigsys_handler's stack frame. */
static __attribute__((noinline)) long handle_close_range(
    unsigned int first,
    unsigned int last,
    unsigned int cflags
) {
    if (first > last || (cflags & ~(U_CLOSE_RANGE_UNSHARE | U_CLOSE_RANGE_CLOEXEC))) {
        return -U_EINVAL;
    }
    if (cflags & U_CLOSE_RANGE_UNSHARE) {
        /* Do not silently close shared fds when caller requested UNSHARE. */
        return -U_EINVAL;
    }

    /* Close merged_fds / virtual cgroup dirfds / VDRM FDs for any tracked descriptors
     * within [first, last] before collecting remaining active internal FDs to protect. */
    if (!(cflags & U_CLOSE_RANGE_CLOEXEC) && !sigsys_is_vfork_child()) {
        vfs_overlay_on_fd_close_range(first, last);
        vproc_on_fd_close_range(first, last);
        vfs_inotify_on_fd_close_range(first, last);
        if ((g_state.gpu_enabled & 12U) != 0U) {
            for (int f = ULEXEC_VDRM_FD_BASE; f <= ULEXEC_VDRM_FD_END; f++) {
                if ((unsigned int)f >= first && (unsigned int)f <= last) {
                    (void)vdrm_try_close_fd(f, NULL);
                }
            }
        }
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    /* Collect sorted unique protected FDs in [first, last]: cfg_fd + vfs_cache
     * internal FDs (root_dir_fd / upper_dir_fd / openat2_root_fd)
     * + vshm lock_fds + remaining active overlay merged_fds. */
    unsigned int *prot = (unsigned int *)(void *)sc->misc;
    int prot_cap = (int)(sizeof(sc->misc) / sizeof(unsigned int));
    int n_prot = 0;
    int cfd = g_state.cfg_fd;
    if (cfd >= 0 && (unsigned int)cfd >= first && (unsigned int)cfd <= last &&
        n_prot < prot_cap) {
        prot[n_prot++] = (unsigned int)cfd;
    }
    n_prot += vfs_cache_collect_internal_fds(first, last, prot + n_prot, prot_cap - n_prot);
    if (g_state.cfg.flags & ULEXEC_FLAG_VSHM) {
        n_prot += vshm_collect_lock_fds(first, last, prot + n_prot, prot_cap - n_prot);
    }
    if (vfs_overlay_active()) {
        n_prot += vfs_overlay_collect_internal_fds(first, last, prot + n_prot, prot_cap - n_prot);
    }
    if ((g_state.gpu_enabled & 4U) != 0U) {
        for (int f = ULEXEC_VDRM_RPC_BASE; f <= ULEXEC_VDRM_RPC_END && n_prot < prot_cap; f++) {
            if ((unsigned int)f >= first && (unsigned int)f <= last) {
                prot[n_prot++] = (unsigned int)f;
            }
        }
    }
    /* Insertion sort + deduplicate prot[0..n_prot-1]. */
    for (int i = 1; i < n_prot; i++) {
        unsigned int key = prot[i];
        int j = i - 1;
        while (j >= 0 && prot[j] > key) {
            prot[j + 1] = prot[j];
            j--;
        }
        prot[j + 1] = key;
    }
    int uniq = 0;
    for (int i = 0; i < n_prot; i++) {
        if (uniq == 0 || prot[i] != prot[uniq - 1]) {
            prot[uniq++] = prot[i];
        }
    }
    n_prot = uniq;

    /* VERIFY-ON-DEVICE(android-12/4.14): close_range(436) hits PARENT RET_TRAP (-ENOSYS)
     * on 4.14.113 while running natively on 5.10.209 -> cache -ENOSYS/-EPERM fallback. */
    static volatile uint32_t s_close_range_enosys = 0U;
    long cr = -U_ENOSYS;
    if (!u_atomic_load32_acq(&s_close_range_enosys)) {
        /* Try native Linux >= 5.9 close_range split around all protected FDs. */
        cr = 0;
        unsigned int cur = first;
        int done = 0;
        for (int i = 0; i < n_prot; i++) {
            if (prot[i] > cur) {
                cr = raw_syscall(U_NR_close_range, (long)cur,
                                 (long)(prot[i] - 1U), (long)cflags, 0, 0, 0);
                if (cr < 0) {
                    break;
                }
            }
            if (prot[i] == ~0U) {
                done = 1;
                break;
            }
            cur = prot[i] + 1U;
        }
        if (cr == 0 && !done && cur <= last) {
            cr = raw_syscall(U_NR_close_range, (long)cur, (long)last, (long)cflags, 0, 0, 0);
        }
        if (cr == -U_ENOSYS || cr == -U_EPERM) {
            u_atomic_store32_rel(&s_close_range_enosys, 1U);
        }
    }

    if (cr != -U_ENOSYS && cr != -U_EPERM) {
        if (cr == 0 && !(cflags & U_CLOSE_RANGE_CLOEXEC)) {
            vnet_on_fd_close_range(first, last);
        }
        ulexec_release_scratch(sc);
        return cr;
    }

    /* Kernel < 5.9 fallback: query RLIMIT_NOFILE instead of hardcoded 4096. */
    uint64_t rlim[2] = {4096ULL, 4096ULL};
    unsigned int max_fd = 4096U;
    if (raw_syscall(U_NR_prlimit64, 0, 7L /* RLIMIT_NOFILE */, 0,
                    (long)(uintptr_t)rlim, 0, 0) == 0 && rlim[0] > 0ULL) {
        max_fd = (rlim[0] > 65536ULL) ? 65536U : (unsigned int)rlim[0];
    }
    unsigned int cap = last > max_fd ? max_fd : last;
    int pi = 0;
    if (cflags & U_CLOSE_RANGE_CLOEXEC) {
        for (unsigned int fd = first; fd <= cap; fd++) {
            while (pi < n_prot && prot[pi] < fd) pi++;
            if (pi < n_prot && prot[pi] == fd) continue;
            raw_syscall(U_NR_fcntl, (long)fd, U_F_SETFD, U_FD_CLOEXEC, 0, 0, 0);
        }
    } else {
        for (unsigned int fd = first; fd <= cap; fd++) {
            while (pi < n_prot && prot[pi] < fd) pi++;
            if (pi < n_prot && prot[pi] == fd) continue;
            raw_syscall(U_NR_close, (long)fd, 0, 0, 0, 0, 0);
        }
        vnet_on_fd_close_range(first, cap);
    }
    ulexec_release_scratch(sc);
    return 0;
}

/* Allow legitimate guest metadata ops (e.g. PostgreSQL chmod on /run/postgresql/.s.PGSQL.5432)
 * when a writable virtual path resolved through the shadow symlink to a verified host S_IFSOCK
 * inside sock_dir. Symlinks, regular files, /proc/... paths, and :ro vpaths remain blocked. */
static __attribute__((noinline)) int is_legit_shadow_unix_sock(
    const char *vpath, const char *host_path
) {
    if (!vpath || !host_path || vpath[0] != '/') {
        return 0;
    }
    if (u_strncmp(vpath, "/proc/", 6) == 0 || u_strcmp(vpath, "/proc") == 0 ||
        u_strncmp(vpath, "/dev/fd/", 8) == 0 || u_strcmp(vpath, "/dev/fd") == 0) {
        return 0;
    }
    if (vfs_is_internal_runtime_host_path(vpath)) {
        return 0;
    }
    return (vnet_is_shadow_target(host_path) && vfs_is_real_unix_socket(host_path)) ? 1 : 0;
}

/* Helper to check BOTH resolved virtual path and resolved host path against :ro mounts
 * and OverlayFS immutable lowerdir bypasses. */
static inline int is_ro_target(const char *vpath, const char *host_path) {
    if (vfs_is_ro_vpath(vpath)) {
        return 1;
    }
    if (vfs_overlay_active() && !vfs_is_overlay_vpath(vpath) &&
        vfs_is_overlay_lower_host_path(host_path)) {
        return 1;
    }
    if (!vfs_is_ro_host_path(host_path)) {
        return 0;
    }
    if (is_legit_shadow_unix_sock(vpath, host_path)) {
        return 0;
    }
    return 1;
}

/* Helper to check if an open file descriptor (or AT_FDCWD when allow_fdcwd != 0)
 * refers to a path on an RO bind mount or protected internal runtime dir
 * (sock_dir / shm_dir). Marked noinline to keep sigsys_handler stack small. */
static __attribute__((noinline)) int is_fd_on_ro_mount_at(
    int fd, int allow_fdcwd, ulexec_scratch_t *sc
) {
    int has_ro = (vfs_has_ro_mounts() || vmnt_has_ro_mounts()) ? 1 : 0;
    if (!has_ro && !vfs_has_protected_paths()) {
        return 0;
    }
    if (fd < 0 && !(allow_fdcwd && fd == U_AT_FDCWD)) {
        return 0;
    }
    if (!sc) {
        return 1; /* Fail closed if scratch pool is exhausted while protected paths are active. */
    }
    const char *link_path;
    char fd_path[48];
    if (fd == U_AT_FDCWD) {
        link_path = "/proc/self/cwd";
    } else {
        fmt_proc_fd(fd, fd_path, sizeof(fd_path));
        link_path = fd_path;
    }
    long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)link_path,
                         (long)(uintptr_t)sc->path_a, (long)(sizeof(sc->path_a) - 1U), 0, 0);
    if (n == -U_ENAMETOOLONG || n >= (long)(sizeof(sc->path_a) - 1U)) {
        /* Deep path (> 4095 B) truncated or -ENAMETOOLONG -> fail closed
         * when :ro mounts exist; when 0 :ro mounts exist, only check sock_dir/shm_dir. */
        if (has_ro) {
            return 1;
        }
        if (n > 0) {
            sc->path_a[n] = '\0';
            if (vfs_is_internal_runtime_host_path(sc->path_a)) {
                return 1;
            }
        }
        return 0;
    }
    if (n <= 0) {
        return 0;
    }
    sc->path_a[n] = '\0';
    if (fd != U_AT_FDCWD && vfs_is_unlinked_guest_memfd_path(sc->path_a)) {
        return 0;
    }
    if (vfs_is_ro_host_path(sc->path_a)) {
        return 1;
    }
    if (has_ro && vfs_host_to_virtual(sc->path_a, sc->path_b, sizeof(sc->path_b)) == 0) {
        return (vfs_is_ro_vpath(sc->path_b) || vmnt_is_ro_vpath(sc->path_b)) ? 1 : 0;
    }
    return 0;
}

static inline int is_fd_on_ro_mount(int fd, ulexec_scratch_t *sc) {
    return is_fd_on_ro_mount_at(fd, 0, sc);
}

/* Phase 4: Route resolved host paths through cached root_dir_fd / upper_dir_fd
 * to avoid repeating the deep host rootfs/upper_dir prefix walk in the kernel. */
static inline long sigsys_host_openat(const char *host_path, long oflags, long mode) {
    int h_dfd;
    const char *h_rel;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
    return raw_syscall(U_NR_openat, (long)h_dfd, (long)(uintptr_t)h_rel,
                       oflags, mode, 0, 0);
}

static inline long sigsys_host_readlinkat(const char *host_path, long buf_ptr, long bufsz) {
    int h_dfd;
    const char *h_rel;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
    return raw_syscall(U_NR_readlinkat, (long)h_dfd, (long)(uintptr_t)h_rel,
                       buf_ptr, bufsz, 0, 0);
}

/* Virtualize readlink on /proc/<who>/cwd and /proc/<who>/fd/<digits> (avoiding host-prefix
 * leakage and host-prefix truncation when guest supplies a small bufsz). */
static __attribute__((noinline)) long handle_proc_or_host_readlink(
    const char       *host_path,
    const char       *vpath,
    long              buf_ptr,
    long              bufsz,
    ulexec_scratch_t *sc
) {
    if (g_state.cfg.flags & ULEXEC_FLAG_VPROC) {
        long ns_ret = 0;
        if (vproc_try_readlink_ns(vpath, buf_ptr, bufsz, &ns_ret)) {
            return ns_ret;
        }
        if (!is_proc_self_exe(vpath)) {
            long oret = 0;
            if (vproc_try_readlink_other_exe(vpath, buf_ptr, bufsz, &oret)) {
                return oret;
            }
        }
    }
    if (buf_ptr == 0) {
        return -U_EFAULT;
    }
    if (bufsz <= 0) {
        return -U_EINVAL;
    }
    if (is_proc_cwd_or_fd(vpath)) {
        int self_fd = -1;
        if (parse_self_proc_fd(vpath, &self_fd) && ulexec_is_internal_fd(self_fd)) {
            return -U_ENOENT;
        }
        if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) && vproc_has_active_cg_dirs() &&
            self_fd >= 0 &&
            vproc_lookup_cg_dir_vpath(self_fd, sc->misc, sizeof(sc->misc)) == 0) {
            size_t vlen = u_strlen(sc->misc);
            size_t cp = vlen < (size_t)bufsz ? vlen : (size_t)bufsz;
            u_memcpy((void *)(uintptr_t)buf_ptr, sc->misc, cp);
            return (long)cp;
        }
        long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD,
                             (long)(uintptr_t)host_path,
                             (long)(uintptr_t)sc->path_c,
                             (long)(sizeof(sc->path_c) - 1U), 0, 0);
        if (n <= 0) {
            return n;
        }
        sc->path_c[n] = '\0';
        if (str_contains_tdmemfd(sc->path_c, (size_t)n)) {
            size_t mlen = format_tdmemfd_link(sc->path_c, (size_t)n, 1,
                                              sc->misc, sizeof(sc->misc));
            size_t cp = mlen < (size_t)bufsz ? mlen : (size_t)bufsz;
            u_memcpy((void *)(uintptr_t)buf_ptr, sc->misc, cp);
            return (long)cp;
        }
        if (sc->path_c[0] == '/') {
            int is_del = 0;
            if (n >= 10L && u_memcmp(sc->path_c + n - 10L, " (deleted)", 10U) == 0) {
                is_del = 1;
                sc->path_c[n - 10L] = '\0';
            }
            if (vfs_host_to_virtual(sc->path_c, sc->misc, sizeof(sc->misc) - 12U) == 0) {
                if (vfs_is_uphl_data_basename(sc->misc)) {
                    if (vfs_uphl_lookup_guest_vpath(sc->misc, sc->path_c,
                                                    sizeof(sc->path_c) - 12U) == 0) {
                        u_strcpy_safe(sc->misc, sizeof(sc->misc) - 12U, sc->path_c);
                    } else {
                        int pfd = -1;
                        struct u_stat ust;
                        if (parse_self_proc_fd(vpath, &pfd) &&
                            raw_syscall(U_NR_fstat, (long)pfd, (long)(uintptr_t)&ust,
                                        0, 0, 0, 0) == 0 &&
                            vfs_uphl_lookup_guest_vpath_ino(ust.st_dev, ust.st_ino,
                                                            sc->path_c,
                                                            sizeof(sc->path_c) - 12U) == 0) {
                            u_strcpy_safe(sc->misc, sizeof(sc->misc) - 12U, sc->path_c);
                        }
                    }
                }
                if (g_state.virt_chroot_active) {
                    vfs_vpath_strip_chroot(sc->misc, sizeof(sc->misc) - 12U, 0);
                }
                size_t vlen = u_strlen(sc->misc);
                if (is_del) {
                    u_memcpy(sc->misc + vlen, " (deleted)", 11U);
                    vlen += 10U;
                }
                size_t cp = vlen < (size_t)bufsz ? vlen : (size_t)bufsz;
                u_memcpy((void *)(uintptr_t)buf_ptr, sc->misc, cp);
                return (long)cp;
            }
            if (is_del) {
                sc->path_c[n - 10L] = ' ';
            }
        }
        size_t cp = (size_t)n < (size_t)bufsz ? (size_t)n : (size_t)bufsz;
        u_memcpy((void *)(uintptr_t)buf_ptr, sc->path_c, cp);
        return (long)cp;
    }
    long n = sigsys_host_readlinkat(host_path, (long)(uintptr_t)sc->path_c,
                                    (long)(sizeof(sc->path_c) - 1U));
    if (n < 0) {
        return n;
    }
    sc->path_c[(size_t)n] = '\0';
    if (u_strncmp(vpath, "/proc/", 6) != 0) {
        n = (long)vfs_strip_proot_l2s_host_prefix(sc->path_c, (size_t)n);
    }
    size_t cp = (size_t)n < (size_t)bufsz ? (size_t)n : (size_t)bufsz;
    u_memcpy((void *)(uintptr_t)buf_ptr, sc->path_c, cp);
    return maybe_mask_memfd_readlink(vpath, buf_ptr, bufsz, (long)cp);
}

/* Execute faccessat/faccessat2 with exact AT_SYMLINK_NOFOLLOW semantics
 * and accurate lstat-based emulation when Linux < 5.8 returns -ENOSYS.
 * Marked noinline to keep sigsys_handler stack frame minimal. */
static __attribute__((noinline)) long handle_faccessat_host(
    long              nr,
    const char       *host_path,
    const char       *vpath,
    long              mode,
    long              flags,
    int               is_ro,
    ulexec_scratch_t *sc
) {
    int h_dfd;
    const char *h_rel;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
    long r;
    if (nr != U_NR_faccessat2) {
        r = raw_syscall(U_NR_faccessat, (long)h_dfd,
                        (long)(uintptr_t)h_rel, mode, 0, 0, 0);
    } else {
        /* VERIFY-ON-DEVICE(android-12/4.14): faccessat2(439) hits PARENT RET_TRAP on both
         * 4.14.113 & 5.10.209 -> cache s_faccessat2_enosys to skip repeated parent traps. */
        static volatile uint32_t s_faccessat2_enosys = 0U;
        if (!u_atomic_load32_acq(&s_faccessat2_enosys)) {
            r = raw_syscall(U_NR_faccessat2, (long)h_dfd,
                            (long)(uintptr_t)h_rel, mode, flags, 0, 0);
            if (r == -U_ENOSYS) {
                u_atomic_store32_rel(&s_faccessat2_enosys, 1U);
            }
        } else {
            r = -U_ENOSYS;
        }
        if (r == -U_ENOSYS) {
            if ((mode & ~7L) != 0L ||
                (flags & ~(long)(U_AT_SYMLINK_NOFOLLOW | U_AT_EACCESS)) != 0L) {
                return -U_EINVAL;
            }
            if (flags & U_AT_SYMLINK_NOFOLLOW) {
                long sr = raw_syscall(U_NR_newfstatat, (long)h_dfd,
                                      (long)(uintptr_t)h_rel,
                                      (long)(uintptr_t)sc->misc,
                                      U_AT_SYMLINK_NOFOLLOW, 0, 0);
                if (sr < 0) {
                    return sr;
                }
                uint32_t st_mode = 0;
                u_memcpy(&st_mode, sc->misc + U_STAT_MODE_OFFSET, sizeof(st_mode));
                if ((st_mode & U_S_IFMT) == U_S_IFLNK) {
                    if (mode == 0L) {
                        return 0;
                    }
                    if ((mode & U_W_OK) && is_ro) {
                        return -U_EROFS;
                    }
                    return 0;
                }
            }
            r = raw_syscall(U_NR_faccessat, (long)h_dfd,
                            (long)(uintptr_t)h_rel, mode, 0, 0, 0);
        }
    }

    if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) && (mode & 7L) != 0L) {
        int use_eff = (nr == U_NR_faccessat2 && (flags & U_AT_EACCESS)) ? 1 : 0;
        uint32_t chk_uid = use_eff ? g_state.virt_euid : g_state.virt_uid;
        uint32_t chk_gid = use_eff ? g_state.virt_egid : g_state.virt_gid;
        long sflags = (nr == U_NR_faccessat2 && (flags & U_AT_SYMLINK_NOFOLLOW))
                      ? (long)U_AT_SYMLINK_NOFOLLOW : 0L;
        if (chk_uid == 0U && r == -U_EACCES &&
            (g_state.cfg.flags & ULEXEC_FLAG_DAC_OVERRIDE) &&
            !((mode & U_W_OK) && is_ro) &&
            !sigsys_is_proc_or_dev_vpath(vpath) &&
            !(vpath && u_strncmp(vpath, "/sys", 4) == 0 && (vpath[4] == '\0' || vpath[4] == '/'))) {
            struct u_stat st;
            if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                            (long)(uintptr_t)&st, sflags, 0, 0) == 0) {
                /* Root CAP_DAC_OVERRIDE: R_OK/W_OK always granted on existing entries;
                 * X_OK granted on directories or files with any execute bit set. */
                if ((mode & U_X_OK) && (st.st_mode & U_S_IFMT) != U_S_IFDIR &&
                    (st.st_mode & 0111U) == 0U) {
                    return -U_EACCES;
                }
                return 0;
            }
        } else if (chk_uid != 0U && r == 0 && !sigsys_is_proc_or_dev_vpath(vpath)) {
            struct u_stat st;
            if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                            (long)(uintptr_t)&st, sflags, 0, 0) == 0) {
                uint32_t ft = st.st_mode & U_S_IFMT;
                if (ft == U_S_IFREG || ft == U_S_IFDIR) {
                    int dr = sigsys_nonroot_check_mode(st.st_mode, st.st_dev, st.st_ino,
                                                       chk_uid, chk_gid,
                                                       (int)(mode & 7L), vpath, host_path, -1);
                    if (dr < 0) {
                        return dr;
                    }
                }
            }
        }
    }
    return r;
}

/* Validated memfd_create with lazy SELinux F_SETLK probe & safe fallback. */
static __attribute__((noinline)) long handle_memfd_create(long name_ptr, long flags) {
    if (name_ptr == 0) {
        return -U_EFAULT;
    }
    const char *name = (const char *)(uintptr_t)name_ptr;
    size_t nlen = 0;
    while (nlen <= 250U && name[nlen] != '\0') {
        nlen++;
    }
    if (nlen > 249U) {
        return -U_EINVAL;
    }

    /* Linux SYSCALL_DEFINE2(memfd_create, ..., unsigned int, flags) masks to 32-bit
     * per AAPCS64; callers (e.g. Firefox-ESR) may leave dirty upper 32 bits in x1. */
    uint32_t mf = (uint32_t)(uint64_t)flags;
    uint32_t allowed = 0x1fU; /* MFD_CLOEXEC|MFD_ALLOW_SEALING|MFD_HUGETLB|MFD_NOEXEC_SEAL|MFD_EXEC */
    if (mf & 0x4U) { /* MFD_HUGETLB allows hugepage size shift in bits 26..31 */
        allowed |= (0x3fU << 26);
    }
    if ((mf & ~allowed) != 0U) {
        return -U_EINVAL;
    }

    /* Sealing / hugetlb / noexec-seal require real kernel memfd_create. */
    if ((mf & (0x2U | 0x4U | 0x8U)) != 0U) {
        return raw_syscall(U_NR_memfd_create, name_ptr, (long)mf, 0, 0, 0, 0);
    }

    /* Probe once whether kernel memfd_create works and allows fcntl(F_SETLK) under SELinux.
     * 0 = unprobed, 1 = native RAM memfd ok, 2 = unsupported/SELinux-blocked -> fallback. */
    static volatile uint32_t s_memfd_lock_mode = 0U;
    uint32_t mode = s_memfd_lock_mode;
    if (mode == 1U) {
        return raw_syscall(U_NR_memfd_create, name_ptr, (long)mf, 0, 0, 0, 0);
    }
    if (mode == 0U) {
        long mfd = raw_syscall(U_NR_memfd_create, name_ptr, (long)mf, 0, 0, 0, 0);
        if (mfd >= 0) {
            /* 32-byte zeroed struct flock with l_type=F_WRLCK(1) @0, l_whence=SEEK_SET(0) @2
             * is ABI-identical across aarch64, x86_64, and armv7l because start=0, len=0. */
            uint8_t fl[32];
            u_memset(fl, 0, sizeof(fl));
            int16_t ltype = 1; /* F_WRLCK */
            u_memcpy(fl, &ltype, sizeof(ltype));
            long lr = raw_syscall(U_NR_fcntl, mfd, U_F_SETLK, (long)(uintptr_t)fl, 0, 0, 0);
            if (lr == 0) {
                int16_t utype = 2; /* F_UNLCK */
                u_memcpy(fl, &utype, sizeof(utype));
                raw_syscall(U_NR_fcntl, mfd, U_F_SETLK, (long)(uintptr_t)fl, 0, 0, 0);
                s_memfd_lock_mode = 1U;
                return mfd;
            }
            if (lr != -U_EACCES && lr != -U_EPERM) {
                s_memfd_lock_mode = 1U;
                return mfd;
            }
            raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
            s_memfd_lock_mode = 2U;
        } else if (mfd == -U_ENOSYS || mfd == -U_EPERM || mfd == -U_EACCES) {
            s_memfd_lock_mode = 2U;
        }
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return raw_syscall(U_NR_memfd_create, name_ptr, flags, 0, 0, 0, 0);
    }

    static volatile uint32_t s_memfd_seq = 0U;
    uint32_t seq = u_atomic_inc_u32(&s_memfd_seq);
    long pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);

    const char *base_dir = g_state.cfg.shm_dir[0] ? g_state.cfg.shm_dir : NULL;
    char *p = sc->path_a;
    const size_t pcap = sizeof(sc->path_a);
    size_t pos = 0;

    if (base_dir) {
        raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)base_dir, 0700, 0, 0, 0);
        u_strcpy_safe(p, pcap, base_dir);
        pos = u_strlen(p);
    } else {
        const char *fallback_root = vfs_overlay_active()
                                    ? g_state.cfg.upper_dir
                                    : g_state.cfg.rootfs;
        u_strcpy_safe(p, pcap, fallback_root);
        pos = u_strlen(p);
        while (pos > 1U && p[pos - 1U] == '/') {
            p[--pos] = '\0';
        }
        if (pos + 5U < pcap) {
            u_memcpy(p + pos, "/tmp", 5);
            pos += 4;
        }
        raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)p, 01777, 0, 0, 0);
    }
    while (pos > 1U && p[pos - 1U] == '/') {
        p[--pos] = '\0';
    }

    /* W7-2: Encode caller's memfd name ('%' -> "%25", '/' -> "%2F") capped at <= 160B
     * so ".tdmemfd_<pid>_<seq>_<enc>" stays well below 255B NAME_MAX. */
    char *enc = sc->path_b;
    size_t elen = 0U;
    if (name) {
        for (size_t i = 0U; i < nlen; i++) {
            char c = name[i];
            if (c == '%' || c == '/') {
                if (elen + 3U > 160U) {
                    break;
                }
                enc[elen++] = '%';
                enc[elen++] = '2';
                enc[elen++] = (c == '%') ? '5' : 'F';
            } else {
                if (elen + 1U > 160U) {
                    break;
                }
                enc[elen++] = c;
            }
        }
    }
    enc[elen] = '\0';

    long oflags = U_O_RDWR | U_O_CREAT | U_O_EXCL | U_O_NOFOLLOW;
    if (mf & 0x1U) { /* MFD_CLOEXEC */
        oflags |= U_O_CLOEXEC;
    }

    long fd = -U_EINVAL;
    for (uint32_t attempt = 0; attempt < 8U; attempt++) {
        size_t cur = pos;
        if (cur + 48U + elen < pcap) {
            u_memcpy(p + cur, "/.tdmemfd_", 10);
            cur += 10;
            char nbuf[16];
            u_fmt_int((int)pid, nbuf, sizeof(nbuf));
            size_t nl = u_strlen(nbuf);
            u_memcpy(p + cur, nbuf, nl);
            cur += nl;
            p[cur++] = '_';
            u_fmt_uint(seq + attempt, nbuf, sizeof(nbuf));
            nl = u_strlen(nbuf);
            u_memcpy(p + cur, nbuf, nl);
            cur += nl;
            p[cur++] = '_';
            if (elen > 0U) {
                u_memcpy(p + cur, enc, elen);
                cur += elen;
            }
            p[cur] = '\0';

            fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)p,
                             oflags, 0700, 0, 0);
            if (fd >= 0) {
                raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)p, 0, 0, 0, 0);
                break;
            }
        }
    }

    ulexec_release_scratch(sc);
    return (fd >= 0) ? fd : raw_syscall(U_NR_memfd_create, name_ptr, flags, 0, 0, 0, 0);
}

#if defined(__arm__)
static __attribute__((noinline)) long handle_arm_ovl_llseek(
    long fd, long off_hi, long off_lo, long result_ptr, long whence
) {
    int is_vp = (vproc_has_active_cg_dirs() && vproc_is_tracked_cg_dir((int)fd)) ? 1 : 0;
    if (!is_vp && vmnt_has_mounts()) {
        int64_t off = (int64_t)(((uint64_t)(uint32_t)off_hi << 32) | (uint32_t)off_lo);
        long vm_ret = 0;
        if (vmnt_try_lseek((int)fd, (long)off, (int)whence, &vm_ret)) {
            if (result_ptr == 0) {
                return -U_EFAULT;
            }
            if (vm_ret < 0) {
                return vm_ret;
            }
            int64_t r64 = (int64_t)vm_ret;
            u_memcpy((void *)(uintptr_t)result_ptr, &r64, sizeof(r64));
            return 0;
        }
    }
    if (!is_vp && !vfs_overlay_is_tracked_dir((int)fd)) {
        return raw_syscall(U_NR__llseek, fd, off_hi, off_lo, result_ptr, whence, 0);
    }
    if (result_ptr == 0) {
        return -U_EFAULT;
    }
    int64_t off = (int64_t)(((uint64_t)(uint32_t)off_hi << 32) | (uint32_t)off_lo);
    int64_t r = is_vp ? vproc_try_lseek((int)fd, off, (int)whence)
                      : vfs_overlay_lseek((int)fd, off, (int)whence);
    if (r < 0) {
        return (long)r;
    }
    u_memcpy((void *)(uintptr_t)result_ptr, &r, sizeof(r));
    return 0;
}

/* Convert 104-byte ARM struct stat64 to 64-byte legacy struct stat. */
static void arm_stat64_to_stat32(const uint8_t *s64, uint8_t *s32) {
    u_memset(s32, 0, 64U);
    uint32_t v32;
    uint16_t v16;
    /* st_dev (u64 @ 0 -> u32 @ 0) */
    u_memcpy(&v32, s64 + 0, 4);  u_memcpy(s32 + 0, &v32, 4);
    /* st_ino (u64 @ 96 -> u32 @ 4) */
    u_memcpy(&v32, s64 + 96, 4); u_memcpy(s32 + 4, &v32, 4);
    /* st_mode (u32 @ 16 -> u16 @ 8) */
    u_memcpy(&v32, s64 + 16, 4); v16 = (uint16_t)v32; u_memcpy(s32 + 8, &v16, 2);
    /* st_nlink (u32 @ 20 -> u16 @ 10) */
    u_memcpy(&v32, s64 + 20, 4); v16 = (uint16_t)v32; u_memcpy(s32 + 10, &v16, 2);
    /* st_uid (u32 @ 24 -> u16 @ 12) */
    u_memcpy(&v32, s64 + 24, 4); v16 = (uint16_t)v32; u_memcpy(s32 + 12, &v16, 2);
    /* st_gid (u32 @ 28 -> u16 @ 14) */
    u_memcpy(&v32, s64 + 28, 4); v16 = (uint16_t)v32; u_memcpy(s32 + 14, &v16, 2);
    /* st_rdev (u64 @ 32 -> u32 @ 16) */
    u_memcpy(&v32, s64 + 32, 4); u_memcpy(s32 + 16, &v32, 4);
    /* st_size (i64 @ 48 -> u32 @ 20) */
    u_memcpy(&v32, s64 + 48, 4); u_memcpy(s32 + 20, &v32, 4);
    /* st_blksize (u32 @ 56 -> u32 @ 24) */
    u_memcpy(&v32, s64 + 56, 4); u_memcpy(s32 + 24, &v32, 4);
    /* st_blocks (u64 @ 64 -> u32 @ 28) */
    u_memcpy(&v32, s64 + 64, 4); u_memcpy(s32 + 28, &v32, 4);
    /* st_atime/mtime/ctime + nsec (6 x u32 @ 72..95 -> @ 32..55) */
    u_memcpy(s32 + 32, s64 + 72, 24);
}

/* Adjust l2s/uphl link counts, apply fake-root virtual uid/gid, verify 32-bit stat limits,
 * and convert 104-byte ARM struct stat64 into 64-byte legacy struct stat. */
static __attribute__((noinline)) long arm_finalize_stat32(
    const char *host_path_or_null,
    int         fd_or_neg1,
    int         vproc_done,
    void       *s64_buf,
    long        dst_addr
) {
    if (!vproc_done) {
        sigsys_finalize_stat_fd(host_path_or_null, fd_or_neg1, s64_buf);
    }
    struct u_stat st;
    u_memcpy(&st, s64_buf, sizeof(st));
    if (st.st_size < 0 || st.st_size > 0x7fffffffLL ||
        st.st_ino > 0xffffffffULL || st.st_blocks > 0xffffffffULL) {
        return -U_EOVERFLOW;
    }
    if (dst_addr == 0) {
        return -U_EFAULT;
    }
    arm_stat64_to_stat32((const uint8_t *)s64_buf, (uint8_t *)(uintptr_t)dst_addr);
    return 0;
}

static __attribute__((noinline)) long handle_arm_fstat32(long fd, long dst_addr) {
    struct u_stat st64;
    int vproc_done = 0;
    long ret = vproc_has_active_cg_dirs()
               ? vproc_try_fstat((int)fd, &st64) : -U_ENOENT;
    if (ret != -U_ENOENT) {
        vproc_done = 1;
    } else {
        ret = raw_syscall(U_NR_fstat /* fstat64 */, fd,
                          (long)(uintptr_t)&st64, 0, 0, 0, 0);
    }
    if (ret != 0) {
        return ret;
    }
    return arm_finalize_stat32(NULL, (int)fd, vproc_done, &st64, dst_addr);
}
#endif

static inline int sigsys_is_internal_fd(int fd) {
    return ulexec_is_internal_fd(fd);
}

static inline long sigsys_enforce_virt_nofile_fd(long fd) {
    if (fd >= 0 && g_state.virt_nofile_active &&
        (uint64_t)fd >= g_state.virt_nofile_cur) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return -U_EMFILE;
    }
    return fd;
}

static __attribute__((noinline)) long handle_prlimit64(
    int32_t      pid,
    unsigned int resource,
    long         new_rlim_ptr,
    long         old_rlim_ptr
) {
    if (resource != (unsigned int)U_RLIMIT_NOFILE) {
        int32_t kpid = pid;
        if (kpid == 1 && g_state.init_pid > 1) {
            kpid = g_state.init_pid;
        }
        return raw_syscall(U_NR_prlimit64, (long)kpid, (long)resource,
                           new_rlim_ptr, old_rlim_ptr, 0, 0);
    }

    int32_t self_pid = (int32_t)u_host_pid();
    int is_self = (pid == 0 || pid == self_pid ||
                   (g_state.init_pid > 1 && pid == 1 && self_pid == g_state.init_pid)) ? 1 : 0;
    if (!is_self) {
        int32_t kpid = (pid == 1 && g_state.init_pid > 1) ? g_state.init_pid : pid;
        return raw_syscall(U_NR_prlimit64, (long)kpid, (long)resource,
                           new_rlim_ptr, old_rlim_ptr, 0, 0);
    }

    uint64_t real_rlim[2] = { 0ULL, 0ULL };
    long gr = raw_syscall(U_NR_prlimit64, 0, U_RLIMIT_NOFILE, 0,
                          (long)(uintptr_t)real_rlim, 0, 0);
    if (gr < 0) {
        return gr;
    }

    uint64_t cur_v = g_state.virt_nofile_active ? g_state.virt_nofile_cur : real_rlim[0];
    uint64_t max_v = g_state.virt_nofile_active ? g_state.virt_nofile_max : real_rlim[1];

    if (new_rlim_ptr != 0) {
        uint64_t req[2];
        u_memcpy(req, (const void *)(uintptr_t)new_rlim_ptr, sizeof(req));
        if (req[0] > req[1]) {
            return -U_EINVAL;
        }
        if (req[1] > max_v) {
            if (req[1] > real_rlim[1]) {
                long sr = raw_syscall(U_NR_prlimit64, 0, U_RLIMIT_NOFILE,
                                      new_rlim_ptr, old_rlim_ptr, 0, 0);
                if (sr == 0) {
                    g_state.virt_nofile_cur    = req[0];
                    g_state.virt_nofile_max    = req[1];
                    g_state.virt_nofile_active = 0U;
                    if (old_rlim_ptr != 0) {
                        uint64_t out_old[2] = { cur_v, max_v };
                        u_memcpy((void *)(uintptr_t)old_rlim_ptr, out_old, sizeof(out_old));
                    }
                }
                return sr;
            }
            return -U_EPERM;
        }

        uint64_t floor = ULEXEC_FD_BAND_FLOOR;
        uint64_t k_cur = (req[0] < floor) ? floor : req[0];
        uint64_t k_max = (req[1] < floor) ? floor : req[1];
        if (k_max > real_rlim[1]) {
            k_max = real_rlim[1];
        }
        if (k_cur > k_max) {
            k_cur = k_max;
        }
        uint64_t k_req[2] = { k_cur, k_max };
        long sr = raw_syscall(U_NR_prlimit64, 0, U_RLIMIT_NOFILE,
                              (long)(uintptr_t)k_req, 0, 0, 0);
        if (sr < 0) {
            return sr;
        }
        g_state.virt_nofile_cur    = req[0];
        g_state.virt_nofile_max    = req[1];
        g_state.virt_nofile_active = (req[0] < k_cur || req[1] < k_max) ? 1U : 0U;
    }

    if (old_rlim_ptr != 0) {
        uint64_t out[2] = { cur_v, max_v };
        u_memcpy((void *)(uintptr_t)old_rlim_ptr, out, sizeof(out));
    }
    return 0;
}

static __attribute__((noinline)) long handle_getrlimit_legacy(
    unsigned int resource,
    long         rlim_ptr
) {
    if (rlim_ptr == 0) {
        return -U_EFAULT;
    }
    uint64_t out64[2] = { 0ULL, 0ULL };
    long r = handle_prlimit64(0, resource, 0, (long)(uintptr_t)out64);
    if (r < 0) {
        return r;
    }
    unsigned long out_l[2];
#if defined(__arm__)
    out_l[0] = (out64[0] >= 0xffffffffULL) ? 0xffffffffUL : (unsigned long)out64[0];
    out_l[1] = (out64[1] >= 0xffffffffULL) ? 0xffffffffUL : (unsigned long)out64[1];
#else
    out_l[0] = (unsigned long)out64[0];
    out_l[1] = (unsigned long)out64[1];
#endif
    u_memcpy((void *)(uintptr_t)rlim_ptr, out_l, sizeof(out_l));
    return 0;
}

static __attribute__((noinline)) long handle_setrlimit_legacy(
    unsigned int resource,
    long         rlim_ptr
) {
    if (rlim_ptr == 0) {
        return -U_EFAULT;
    }
    unsigned long in_l[2];
    u_memcpy(in_l, (const void *)(uintptr_t)rlim_ptr, sizeof(in_l));
    uint64_t in64[2];
#if defined(__arm__)
    in64[0] = (in_l[0] == 0xffffffffUL) ? U_RLIM64_INFINITY : (uint64_t)in_l[0];
    in64[1] = (in_l[1] == 0xffffffffUL) ? U_RLIM64_INFINITY : (uint64_t)in_l[1];
#else
    in64[0] = (uint64_t)in_l[0];
    in64[1] = (uint64_t)in_l[1];
#endif
    return handle_prlimit64(0, resource, (long)(uintptr_t)in64, 0);
}

/* =========================================================================
 * Feature #23: statfs(ST_NOEXEC) Probe & Strict W^X dlopen() Copy-Load
 * ========================================================================= */
/* VERIFY-ON-DEVICE(android-12-sdcardfs & android-15-16k): verify statfs(ST_NOEXEC)
 * and non-POSIX FS magics (FUSE/SDCARDFS/MSDOS/EXFAT/NTFS) allow execve() of files
 * on /sdcard while keeping regular ext4/f2fs/tmpfs 0644 files rejected with -EACCES.
 * (u_statfs_t is defined in ulexec.h.) */

static __attribute__((noinline)) int sigsys_probe_noexec_fs(
    const char *host_path,
    int         fd,
    int        *out_nonposix
) {
    if (out_nonposix) {
        *out_nonposix = 0;
    }
    u_statfs_t sfs;
    u_memset(&sfs, 0, sizeof(sfs));
    long r;
#if defined(__arm__)
    if (fd >= 0) {
        r = raw_syscall(U_NR_fstatfs64, (long)fd, (long)sizeof(sfs),
                        (long)(uintptr_t)&sfs, 0, 0, 0);
    } else if (host_path && host_path[0] != '\0') {
        r = raw_syscall(U_NR_statfs64, (long)(uintptr_t)host_path, (long)sizeof(sfs),
                        (long)(uintptr_t)&sfs, 0, 0, 0);
    } else {
        return 0;
    }
#else
    if (fd >= 0) {
        r = raw_syscall(U_NR_fstatfs, (long)fd, (long)(uintptr_t)&sfs, 0, 0, 0, 0);
    } else if (host_path && host_path[0] != '\0') {
        r = raw_syscall(U_NR_statfs, (long)(uintptr_t)host_path,
                        (long)(uintptr_t)&sfs, 0, 0, 0, 0);
    } else {
        return 0;
    }
#endif
    if (r < 0) {
        return 0;
    }
    uint32_t ftype = (uint32_t)sfs.f_type;
    int nonposix = (ftype == 0x65735546U /* FUSE_SUPER_MAGIC */ ||
                    ftype == 0x5dca2df5U /* SDCARDFS_SUPER_MAGIC */ ||
                    ftype == 0xb550ca10U /* legacy SDCARDFS / WRAPFS */ ||
                    ftype == 0x4d44U     /* MSDOS_SUPER_MAGIC */ ||
                    ftype == 0x2011bab0U /* EXFAT_SUPER_MAGIC */ ||
                    ftype == 0x5346544eU /* NTFS_SB_MAGIC */) ? 1 : 0;
    if (out_nonposix) {
        *out_nonposix = nonposix;
    }
    return ((sfs.f_flags & 0x0008 /* ST_NOEXEC */) != 0) ? 1 : 0;
}

/* VERIFY-ON-DEVICE(android-12-sdcardfs & android-15-16k): verify dlopen("/sdcard/libtest.so")
 * and EOF tail-zeroing on both 4 KB and 16 KB host pages with 0 RWE. */
static __attribute__((noinline)) long handle_mmap_noexec_copyload(
    long     addr,
    size_t   len,
    long     prot,
    long     flags,
    int      fd,
    uint64_t off
) {
    size_t ps = g_state.page_size ? g_state.page_size : 4096U;
    if (fd < 0 || len == 0U || (off & ((uint64_t)ps - 1ULL)) != 0ULL) {
        return -U_EINVAL;
    }
    if (len > ~(size_t)0U - (ps - 1U)) {
        return -U_ENOMEM;
    }
    size_t map_len = (len + ps - 1U) & ~(ps - 1U);
    if (off > 0x7fffffffffffffffULL - (uint64_t)map_len) {
        return -U_EINVAL;
    }

    /* Validate regular readable file BEFORE touching any MAP_FIXED range. */
    struct u_stat st;
    if (raw_syscall(U_NR_fstat, (long)fd, (long)(uintptr_t)&st, 0, 0, 0, 0) < 0 ||
        (st.st_mode & U_S_IFMT) != U_S_IFREG) {
        return -U_EACCES;
    }
    long fl = raw_syscall(U_NR_fcntl, (long)fd, U_F_GETFL, 0, 0, 0, 0);
    if (fl < 0 || (fl & 3L) == U_O_WRONLY || (fl & U_O_PATH) != 0L) {
        return -U_EACCES;
    }

    long anon_flags = U_MAP_PRIVATE | U_MAP_ANONYMOUS;
    if (flags & U_MAP_FIXED) {
        anon_flags |= U_MAP_FIXED;
    }
    if (flags & U_MAP_FIXED_NOREPLACE) {
        anon_flags |= U_MAP_FIXED_NOREPLACE;
    }

    long mr = u_sys_mmap(addr, map_len, U_PROT_READ | U_PROT_WRITE, anon_flags, -1, 0ULL);
    if ((uintptr_t)mr >= (uintptr_t)(-4095L)) {
        return mr;
    }

    uint8_t *dst = (uint8_t *)(uintptr_t)mr;
    size_t copied = 0U;
    while (copied < map_len) {
        size_t chunk = map_len - copied;
        if (chunk > 0x100000U) {
            chunk = 0x100000U;
        }
        long r = u_sys_pread64(fd, dst + copied, chunk, off + (uint64_t)copied);
        if (r == -U_EINTR) {
            continue;
        }
        if (r < 0) {
            if (!(flags & U_MAP_FIXED)) {
                raw_syscall(U_NR_munmap, mr, (long)map_len, 0, 0, 0, 0);
            }
            return r;
        }
        if (r == 0) {
            break; /* EOF: anonymous tail stays zero-filled per POSIX mmap(). */
        }
        copied += (size_t)r;
    }

    uintptr_t mstart = (uintptr_t)mr;
    uintptr_t mend   = mstart + map_len;
    if (!(prot & U_PROT_READ)) {
        u_sync_icache(mstart, mend);
    }
    long mp = raw_syscall(U_NR_mprotect, mr, (long)map_len, prot, 0, 0, 0);
    if (mp < 0) {
        if (!(flags & U_MAP_FIXED)) {
            raw_syscall(U_NR_munmap, mr, (long)map_len, 0, 0, 0, 0);
        }
        return mp;
    }
    if (prot & U_PROT_READ) {
        u_sync_icache(mstart, mend);
    }
    return mr;
}

static __attribute__((noinline)) long handle_mmap_trap(
    long a0, long a1, long a2, long a3, long a4, long a5
) {
    if (vdrm_is_fd((int)a4)) {
#if defined(__arm__)
        uint64_t off_bytes = (uint64_t)(uint32_t)a5 << 12;
#else
        uint64_t off_bytes = (uint64_t)a5;
#endif
        return vdrm_mmap(a0, (size_t)a1, a2, a3, (int)a4, off_bytes);
    }
    int eligible = ((a2 & U_PROT_EXEC) && !(a2 & U_PROT_WRITE) &&
                    ((a3 & (U_MAP_SHARED | U_MAP_PRIVATE | U_MAP_ANONYMOUS)) == U_MAP_PRIVATE) &&
                    (int)a4 >= 0 && (size_t)a1 > 0U) ? 1 : 0;
    long ret;
#if defined(__aarch64__)
    if (eligible && !g_state.is_go_guest &&
        !(g_state.cfg.flags & ULEXEC_FLAG_NO_FAST_SVC)) {
        ret = svc_patch_mmap_exec(a0, (size_t)a1, a2, a3, (int)a4, (uint64_t)a5);
    } else {
        ret = raw_syscall(U_NR_mmap, a0, a1, a2, a3, a4, a5);
    }
    if (eligible && (ret == -U_EACCES || ret == -U_EPERM)) {
        ret = handle_mmap_noexec_copyload(a0, (size_t)a1, a2, a3, (int)a4, (uint64_t)a5);
    }
#elif defined(__x86_64__)
    ret = raw_syscall(U_NR_mmap, a0, a1, a2, a3, a4, a5);
    if (eligible && (ret == -U_EACCES || ret == -U_EPERM)) {
        ret = handle_mmap_noexec_copyload(a0, (size_t)a1, a2, a3, (int)a4, (uint64_t)a5);
    }
#elif defined(__arm__)
    ret = raw_syscall(U_NR_mmap2, a0, a1, a2, a3, a4, a5);
    if (eligible && (ret == -U_EACCES || ret == -U_EPERM)) {
        uint64_t off = (uint64_t)(uint32_t)a5 << 12;
        ret = handle_mmap_noexec_copyload(a0, (size_t)a1, a2, a3, (int)a4, off);
    }
#endif
    return ret;
}

/* =========================================================================
 * Outlined chmod / fchmod / fchmodat / fchmodat2 & sched_set* Handlers
 * ========================================================================= */
static __attribute__((noinline)) long handle_fchmod(int fd, long mode) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    long ret;
    int copied_up = 0;
    /* Strict order: :ro (-EROFS) -> non-root check (-EPERM) -> copy-up -> host syscall */
    if (is_fd_on_ro_mount(fd, sc)) {
        ret = -U_EROFS;
    } else if ((ret = sigsys_nonroot_check_chmod(1, fd, NULL, 0, &mode)) < 0) {
        /* Non-root virtual ownership violation (-EPERM). */
    } else if (sc && vfs_overlay_active()) {
        int cu = vfs_overlay_copy_up_fd(fd, 0, 0, sc->path_a, sizeof(sc->path_a));
        if (cu < 0) {
            ret = cu;
        } else if (cu == 1) {
            copied_up = 1;
            ret = raw_syscall(U_NR_fchmodat, U_AT_FDCWD,
                              (long)(uintptr_t)sc->path_a, mode, 0, 0, 0);
        } else {
            ret = raw_syscall(U_NR_fchmod, (long)fd, mode, 0, 0, 0, 0);
        }
    } else {
        ret = raw_syscall(U_NR_fchmod, (long)fd, mode, 0, 0, 0, 0);
    }
    if (ret == 0) {
        sigsys_vown_on_chmod_done(copied_up ? 0 : 1, fd,
                                  copied_up ? sc->path_a : NULL, 0, mode);
    }
    if (sc) {
        ulexec_release_scratch(sc);
    }
    return ret;
}

static __attribute__((noinline)) long handle_fchmodat(int dirfd, long path_arg, long mode) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    /* Linux sys_fchmodat takes only 3 args (dfd, pathname, mode)
     * and ALWAYS follows symlinks. */
    long ret = vfs_resolve_at(dirfd, (const char *)(uintptr_t)path_arg, VFS_FOLLOW_FINAL,
                              sc->path_a, sizeof(sc->path_a),
                              sc->path_b, sizeof(sc->path_b));
    if (ret == 0) {
        if (is_ro_target(sc->path_b, sc->path_a)) {
            ret = -U_EROFS;
        } else if ((ret = sigsys_nonroot_check_chmod(0, -1, sc->path_a, 0, &mode)) < 0) {
            /* Non-root virtual ownership violation (-EPERM). */
        } else {
            int cu = vfs_overlay_copy_up_if_lower(sc->path_b, 0,
                                                  sc->path_a, sizeof(sc->path_a));
            ret = (cu < 0) ? cu : raw_syscall(U_NR_fchmodat, U_AT_FDCWD,
                                              (long)(uintptr_t)sc->path_a, mode, 0, 0, 0);
            if (ret == 0) {
                sigsys_vown_on_chmod_done(0, -1, sc->path_a, 0, mode);
            }
        }
    }
    ulexec_release_scratch(sc);
    return ret;
}

/* VERIFY-ON-DEVICE(android-12/4.14): fchmodat2(452) hits PARENT RET_TRAP on both
 * 4.14.113 & 5.10.209 -> s_fchmodat2_enosys caches fchmodat + AT_SYMLINK_NOFOLLOW->EOPNOTSUPP fallback */
static __attribute__((noinline)) long handle_fchmodat2(
    long dirfd, long path_arg, long mode, long flags
) {
    static volatile uint32_t s_fchmodat2_enosys = 0U;
    uint32_t cflags = (uint32_t)flags;
    if ((cflags & ~(uint32_t)(U_AT_SYMLINK_NOFOLLOW | U_AT_EMPTY_PATH)) != 0U) {
        return -U_EINVAL;
    }
    const char *path = (const char *)(uintptr_t)path_arg;
    if (!path) {
        return -U_EFAULT;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    long ret = 0;
    int  done_is_fd = 0;
    int  done_fd    = -1;
    const char *done_path = NULL;
    int  done_flags = 0;
    if ((cflags & U_AT_EMPTY_PATH) && path[0] == '\0') {
        int fd = (int)dirfd;
        if (fd != U_AT_FDCWD && sigsys_is_internal_fd(fd)) {
            ret = -U_EBADF;
            goto out;
        }
        if (is_fd_on_ro_mount_at(fd, 1, sc)) {
            ret = -U_EROFS;
            goto out;
        }
        ret = sigsys_nonroot_check_chmod(1, fd, NULL, (int)cflags, &mode);
        if (ret < 0) {
            goto out;
        }
        int copied_up = 0;
        if (vfs_overlay_active()) {
            int cu = vfs_overlay_copy_up_fd(fd, 1, 0, sc->path_a, sizeof(sc->path_a));
            if (cu < 0) {
                ret = cu;
                goto out;
            }
            copied_up = (cu == 1) ? 1 : 0;
        }
        if (copied_up) {
            done_is_fd = 0;
            done_path  = sc->path_a;
            done_flags = (int)(cflags & ~(uint32_t)U_AT_EMPTY_PATH);
        } else {
            done_is_fd = 1;
            done_fd    = fd;
            done_flags = (int)cflags;
        }
        if (!u_atomic_load32_acq(&s_fchmodat2_enosys)) {
            if (copied_up) {
                ret = raw_syscall(U_NR_fchmodat2, U_AT_FDCWD,
                                  (long)(uintptr_t)sc->path_a, mode,
                                  (long)(cflags & ~(uint32_t)U_AT_EMPTY_PATH), 0, 0);
            } else {
                ret = raw_syscall(U_NR_fchmodat2, dirfd, path_arg, mode,
                                  (long)cflags, 0, 0);
            }
            if (ret != -U_ENOSYS) {
                goto out;
            }
            u_atomic_store32_rel(&s_fchmodat2_enosys, 1U);
        }
        /* Linux < 6.6 / Android parent-seccomp fallback for AT_EMPTY_PATH. */
        if (copied_up) {
            int h_dfd;
            const char *h_rel;
            vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
            if (cflags & U_AT_SYMLINK_NOFOLLOW) {
                struct u_stat st;
                long sr = raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                                      (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
                if (sr < 0) {
                    ret = sr;
                    goto out;
                }
                if ((st.st_mode & U_S_IFMT) == U_S_IFLNK) {
                    ret = -U_EOPNOTSUPP;
                    goto out;
                }
            }
            ret = raw_syscall(U_NR_fchmodat, (long)h_dfd, (long)(uintptr_t)h_rel, mode, 0, 0, 0);
        } else if (fd == U_AT_FDCWD) {
            ret = raw_syscall(U_NR_fchmodat, U_AT_FDCWD, (long)(uintptr_t)".", mode, 0, 0, 0);
        } else {
            ret = raw_syscall(U_NR_fchmod, (long)fd, mode, 0, 0, 0, 0);
            if (ret == -U_EBADF) {
                struct u_stat st;
                long sr = raw_syscall(U_NR_newfstatat, (long)fd, (long)(uintptr_t)"",
                                      (long)(uintptr_t)&st, (long)U_AT_EMPTY_PATH, 0, 0);
                if (sr == 0) {
                    if ((st.st_mode & U_S_IFMT) == U_S_IFLNK) {
                        ret = -U_EOPNOTSUPP;
                    } else {
                        char fdpath[48];
                        fmt_proc_fd(fd, fdpath, sizeof(fdpath));
                        ret = raw_syscall(U_NR_fchmodat, U_AT_FDCWD,
                                          (long)(uintptr_t)fdpath, mode, 0, 0, 0);
                    }
                }
            }
        }
        goto out;
    }

    int follow = (cflags & U_AT_SYMLINK_NOFOLLOW) ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
    ret = vfs_resolve_at((int)dirfd, path, follow,
                         sc->path_a, sizeof(sc->path_a),
                         sc->path_b, sizeof(sc->path_b));
    if (ret < 0) {
        goto out;
    }
    if (is_ro_target(sc->path_b, sc->path_a)) {
        ret = -U_EROFS;
        goto out;
    }
    ret = sigsys_nonroot_check_chmod(0, -1, sc->path_a, (int)cflags, &mode);
    if (ret < 0) {
        goto out;
    }
    int cu = vfs_overlay_copy_up_if_lower(sc->path_b, 0, sc->path_a, sizeof(sc->path_a));
    if (cu < 0) {
        ret = cu;
        goto out;
    }
    done_is_fd = 0;
    done_path  = sc->path_a;
    done_flags = (int)(cflags & ~(uint32_t)U_AT_EMPTY_PATH);
    if (!u_atomic_load32_acq(&s_fchmodat2_enosys)) {
        ret = raw_syscall(U_NR_fchmodat2, U_AT_FDCWD,
                          (long)(uintptr_t)sc->path_a, mode,
                          (long)(cflags & ~(uint32_t)U_AT_EMPTY_PATH), 0, 0);
        if (ret != -U_ENOSYS) {
            goto out;
        }
        u_atomic_store32_rel(&s_fchmodat2_enosys, 1U);
    }
    /* Linux < 6.6 / Android parent-seccomp fallback for path mode. */
    {
        int h_dfd;
        const char *h_rel;
        vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
        if (cflags & U_AT_SYMLINK_NOFOLLOW) {
            struct u_stat st;
            long sr = raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                                  (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
            if (sr < 0) {
                ret = sr;
                goto out;
            }
            if ((st.st_mode & U_S_IFMT) == U_S_IFLNK) {
                ret = -U_EOPNOTSUPP;
                goto out;
            }
        }
        ret = raw_syscall(U_NR_fchmodat, (long)h_dfd, (long)(uintptr_t)h_rel, mode, 0, 0, 0);
    }

out:
    if (ret == 0 && (done_is_fd || done_path != NULL)) {
        sigsys_vown_on_chmod_done(done_is_fd, done_fd, done_path, done_flags, mode);
    }
    ulexec_release_scratch(sc);
    return ret;
}

/* Feature #18: Graceful sched_setparam/sched_setscheduler under FAKE_ROOT (euid == 0). */
static __attribute__((noinline)) long handle_sched_set(
    long nr, long pid_arg, long a1, long a2
) {
    int32_t pid32 = (int32_t)pid_arg;
    long pid = (pid32 == 1 && g_state.init_pid > 0)
               ? (long)g_state.init_pid : (long)pid32;
    long r = raw_syscall(nr, pid, a1, a2, 0, 0, 0);
    if (r == -U_EPERM &&
        (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
        g_state.virt_euid == 0U) {
        return 0;
    }
    return r;
}

/* Forward declarations for In-Place uexecve(). */
static __attribute__((noinline)) long sigsys_close_fd(int fd);

#if defined(__arm__)
#define ULEXEC_SELF_MAP_START ((uintptr_t)0x6e000000UL)
#define ULEXEC_SELF_MAP_END   ((uintptr_t)0x70000000UL)
#else
#define ULEXEC_SELF_MAP_START ((uintptr_t)0x6e00000000ULL)
#define ULEXEC_SELF_MAP_END   ((uintptr_t)0x7000000000ULL)
#endif

static int u_parse_hex_uptr(const char *s, const char **out_end, uintptr_t *out_val) {
    uintptr_t v = 0;
    int digits = 0;
    while (*s != '\0') {
        unsigned char c = (unsigned char)*s;
        uintptr_t d;
        if (c >= '0' && c <= '9') {
            d = (uintptr_t)(c - '0');
        } else if (c >= 'a' && c <= 'f') {
            d = (uintptr_t)(c - 'a' + 10U);
        } else if (c >= 'A' && c <= 'F') {
            d = (uintptr_t)(c - 'A' + 10U);
        } else {
            break;
        }
        v = (v << 4) | d;
        digits++;
        s++;
    }
    if (digits == 0) {
        return -1;
    }
    if (out_end) *out_end = s;
    if (out_val) *out_val = v;
    return 0;
}

static int inplace_is_kernel_special_vma(const char *line) {
    /* Format: start-end perms offset dev inode [optional pathname] */
    const char *p = line;
    for (int col = 0; col < 5; col++) {
        while (*p != '\0' && *p != ' ' && *p != '\t') p++;
        while (*p == ' ' || *p == '\t') p++;
    }
    if (*p != '[') {
        return 0;
    }
    return (u_strncmp(p, "[vdso]", 6) == 0 ||
            u_strncmp(p, "[vvar]", 6) == 0 ||
            u_strncmp(p, "[vsyscall]", 10) == 0 ||
            u_strncmp(p, "[vectors]", 9) == 0 ||
            u_strncmp(p, "[sigpage]", 9) == 0 ||
            u_strncmp(p, "[uprobes]", 9) == 0 ||
            u_strncmp(p, "[heap]", 6) == 0);
}

static __attribute__((noinline)) void inplace_close_cloexec_fds(ulexec_scratch_t *sc) {
    for (int pass = 0; pass < 8; pass++) {
        long dfd = raw_syscall(U_NR_openat, U_AT_FDCWD,
                               (long)(uintptr_t)"/proc/self/fd",
                               U_O_RDONLY | U_O_DIRECTORY | U_O_CLOEXEC, 0, 0, 0);
        if (dfd < 0) {
            return;
        }
        int *to_close = (int *)(void *)sc->path_a;
        int  cap      = (int)(sizeof(sc->path_a) / sizeof(int));
        int  n_close  = 0;
        int  more     = 0;

        for (;;) {
            long nr = raw_syscall(U_NR_getdents64, dfd,
                                  (long)(uintptr_t)sc->misc,
                                  (long)sizeof(sc->misc), 0, 0, 0);
            if (nr <= 0) {
                break;
            }
            long pos = 0;
            while (pos + 20 <= nr) {
                const uint8_t *ent = (const uint8_t *)sc->misc + pos;
                uint16_t reclen = 0;
                u_memcpy(&reclen, ent + 16, sizeof(reclen));
                if (reclen < 20 || pos + (long)reclen > nr) {
                    break;
                }
                const char *name = (const char *)(ent + 19);
                if (name[0] >= '0' && name[0] <= '9') {
                    int fd = -1;
                    if (u_parse_int(name, &fd) == 0 && fd >= 0 &&
                        fd != (int)dfd && !sigsys_is_internal_fd(fd)) {
                        long fl = raw_syscall(U_NR_fcntl, (long)fd, U_F_GETFD, 0, 0, 0, 0);
                        if (fl > 0 && (fl & 1L /* FD_CLOEXEC */)) {
                            if (n_close < cap) {
                                to_close[n_close++] = fd;
                            } else {
                                more = 1;
                            }
                        }
                    }
                }
                pos += (long)reclen;
            }
        }
        raw_syscall(U_NR_close, dfd, 0, 0, 0, 0, 0);
        for (int i = 0; i < n_close; i++) {
            (void)sigsys_close_fd(to_close[i]);
        }
        if (!more) {
            break;
        }
    }
}

static __attribute__((noinline)) void inplace_unmap_old_vmas(
    ulexec_scratch_t         *sc,
    const ulexec_vma_range_t *base_keep,
    int                       n_base_keep
) {
    /* Store up to 512 unmap ranges across sc->path_a + sc->path_b (8192 bytes). */
    ulexec_vma_range_t *unmaps = (ulexec_vma_range_t *)(void *)sc->path_a;
    int                 cap    = (int)(8192U / sizeof(ulexec_vma_range_t));

    for (int pass = 0; pass < 4; pass++) {
        long mfd = raw_syscall(U_NR_openat, U_AT_FDCWD,
                               (long)(uintptr_t)"/proc/self/maps",
                               U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
        if (mfd < 0) {
            return;
        }
        ulexec_vma_range_t keep[32];
        int n_keep = (n_base_keep < 24) ? n_base_keep : 24;
        for (int k = 0; k < n_keep; k++) {
            keep[k] = base_keep[k];
        }
        int    n_unmap  = 0;
        int    overflow = 0;
        size_t carry    = 0;

        for (;;) {
            long r = raw_syscall(U_NR_read, mfd,
                                 (long)(uintptr_t)(sc->misc + carry),
                                 (long)(sizeof(sc->misc) - 1U - carry), 0, 0, 0);
            if (r < 0) {
                if (r == -U_EINTR) continue;
                break;
            }
            size_t total = carry + (size_t)r;
            if (total == 0U) {
                break;
            }
            sc->misc[total] = '\0';

            size_t line_start = 0;
            for (size_t i = 0; i < total; i++) {
                if (sc->misc[i] != '\n') {
                    continue;
                }
                sc->misc[i] = '\0';
                const char *line = sc->misc + line_start;
                line_start = i + 1U;

                const char *p = line;
                uintptr_t vs = 0, ve = 0;
                if (u_parse_hex_uptr(p, &p, &vs) != 0 || *p != '-' ||
                    u_parse_hex_uptr(p + 1, &p, &ve) != 0 || vs >= ve) {
                    continue;
                }
                if (inplace_is_kernel_special_vma(line)) {
                    if (n_keep < 32) {
                        keep[n_keep].start = vs;
                        keep[n_keep].end   = ve;
                        n_keep++;
                    }
                    continue;
                }

                /* Subtract every keep-range from [vs, ve) to handle Linux VMA merging exactly. */
                ulexec_vma_range_t segs[20];
                int n_segs = 1;
                segs[0].start = vs;
                segs[0].end   = ve;

                for (int k = 0; k < n_keep && n_segs > 0; k++) {
                    uintptr_t ks = keep[k].start;
                    uintptr_t ke = keep[k].end;
                    if (ks >= ke) continue;
                    int next_n = 0;
                    ulexec_vma_range_t next_segs[20];
                    for (int s = 0; s < n_segs; s++) {
                        uintptr_t a = segs[s].start;
                        uintptr_t b = segs[s].end;
                        if (b <= ks || a >= ke) {
                            if (next_n < 20) {
                                next_segs[next_n].start = a;
                                next_segs[next_n].end   = b;
                                next_n++;
                            }
                        } else {
                            if (a < ks && next_n < 20) {
                                next_segs[next_n].start = a;
                                next_segs[next_n].end   = ks;
                                next_n++;
                            }
                            if (b > ke && next_n < 20) {
                                next_segs[next_n].start = ke;
                                next_segs[next_n].end   = b;
                                next_n++;
                            }
                        }
                    }
                    n_segs = next_n;
                    for (int s = 0; s < n_segs; s++) {
                        segs[s] = next_segs[s];
                    }
                }

                for (int s = 0; s < n_segs; s++) {
                    if (n_unmap < cap) {
                        unmaps[n_unmap++] = segs[s];
                    } else {
                        overflow = 1;
                    }
                }
            }

            if (r == 0) {
                break;
            }
            if (line_start < total) {
                carry = total - line_start;
                if (carry >= sizeof(sc->misc) - 1U) {
                    carry = 0U; /* overly long single line: drop cleanly */
                } else {
                    u_memmove(sc->misc, sc->misc + line_start, carry);
                }
            } else {
                carry = 0U;
            }
        }
        raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);

        /* Coalesce consecutive unmap ranges that do not cross any kept/special VMA
         * so 30-150 individual munmap() syscalls collapse into 2-4 batch munmaps! */
        int n_merged = 0;
        for (int i = 0; i < n_unmap; i++) {
            if (n_merged > 0) {
                uintptr_t prev_end = unmaps[n_merged - 1].end;
                uintptr_t next_beg = unmaps[i].start;
                if (next_beg >= prev_end) {
                    int crosses_keep = 0;
                    for (int k = 0; k < n_keep; k++) {
                        if (keep[k].start < next_beg && keep[k].end > prev_end) {
                            crosses_keep = 1;
                            break;
                        }
                    }
                    if (!crosses_keep) {
                        unmaps[n_merged - 1].end = unmaps[i].end;
                        continue;
                    }
                }
            }
            unmaps[n_merged++] = unmaps[i];
        }

        for (int i = 0; i < n_merged; i++) {
            raw_syscall(U_NR_munmap, (long)unmaps[i].start,
                        (long)(unmaps[i].end - unmaps[i].start), 0, 0, 0, 0);
        }
        if (!overflow || n_unmap == 0) {
            break;
        }
    }
}

static __attribute__((noinline)) int try_inplace_uexecve(
    ulexec_scratch_t *sc,
    int               final_argc,
    char            **final_argv,
    char            **clean_envp,
    const char       *orig_execfn,
    uint32_t          next_uid,
    uint32_t          next_euid,
    uint32_t          next_suid,
    uint32_t          next_gid,
    uint32_t          next_egid,
    uint32_t          next_sgid,
    int               elevated,
    void             *mmap_buf,
    size_t            mmap_sz,
    const void       *uctx
) {
    /* Acquire a second scratch slot so sc (host_exe, vpath, shebang arena) stays
     * intact until all guest strings have been copied onto the new guest stack. */
    ulexec_scratch_t *sc2 = ulexec_acquire_scratch();
    if (!sc2) {
        return -1;
    }

    /* Save fields we temporarily touch so any pre-commit failure is 100% lossless. */
    u_strcpy_safe(sc2->path_a, sizeof(sc2->path_a), g_state.guest_exe_vpath);
    int old_is_go    = g_state.is_go_guest;
    int old_fast_svc = g_state.fast_svc_active;

    u_strcpy_safe(g_state.guest_exe_vpath, sizeof(g_state.guest_exe_vpath), sc->path_b);
    g_state.is_go_guest     = 0;
    g_state.fast_svc_active = 0;

    ulexec_elf_loaded_t loaded;
    u_memset(&loaded, 0, sizeof(loaded));
    int err = elf_load_guest(sc->path_a, &loaded);
    if (err < 0 || loaded.exe_map_start >= loaded.exe_map_end ||
        (loaded.interp_base != 0ULL && loaded.interp_map_start >= loaded.interp_map_end)) {
        if (loaded.exe_map_start < loaded.exe_map_end) {
            raw_syscall(U_NR_munmap, (long)loaded.exe_map_start,
                        (long)(loaded.exe_map_end - loaded.exe_map_start), 0, 0, 0, 0);
        }
        if (loaded.interp_map_start < loaded.interp_map_end) {
            raw_syscall(U_NR_munmap, (long)loaded.interp_map_start,
                        (long)(loaded.interp_map_end - loaded.interp_map_start), 0, 0, 0, 0);
        }
        u_strcpy_safe(g_state.guest_exe_vpath, sizeof(g_state.guest_exe_vpath), sc2->path_a);
        g_state.is_go_guest     = old_is_go;
        g_state.fast_svc_active = old_fast_svc;
        ulexec_release_scratch(sc2);
        return -1;
    }

    /* Build AT_EXECFN into sc2->path_b before building the new guest stack. */
    sc2->path_b[0] = '\0';
    if (orig_execfn && orig_execfn[0] != '\0') {
        ulexec_build_execfn_vpath(orig_execfn, sc2->path_b, sizeof(sc2->path_b));
    }
    if (sc2->path_b[0] == '\0') {
        u_strcpy_safe(sc2->path_b, sizeof(sc2->path_b), sc->path_b);
    }

    /* Stage next virtual credentials before elf_build_guest_stack() so AT_UID,
     * AT_EUID, AT_GID, AT_EGID, and AT_SECURE in auxv[] reflect SUID/SGID
     * elevation accurately. Restored losslessly if stack setup fails. */
    uint32_t old_uid     = g_state.virt_uid;
    uint32_t old_euid    = g_state.virt_euid;
    uint32_t old_gid     = g_state.virt_gid;
    uint32_t old_egid    = g_state.virt_egid;
    uint8_t  old_secure  = g_state.virt_secure;
    uint8_t  next_secure = ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
                            (elevated || next_uid != next_euid || next_gid != next_egid))
                           ? 1U : 0U;
    g_state.virt_uid    = next_uid;
    g_state.virt_euid   = next_euid;
    g_state.virt_gid    = next_gid;
    g_state.virt_egid   = next_egid;
    g_state.virt_secure = next_secure;

    void *guest_sp = NULL;
    err = elf_build_guest_stack(&loaded, final_argc, final_argv, clean_envp,
                                sc2->path_b, &guest_sp);
    if (err < 0 || loaded.stack_start >= loaded.stack_end) {
        g_state.virt_uid    = old_uid;
        g_state.virt_euid   = old_euid;
        g_state.virt_gid    = old_gid;
        g_state.virt_egid   = old_egid;
        g_state.virt_secure = old_secure;
        if (loaded.exe_map_start < loaded.exe_map_end) {
            raw_syscall(U_NR_munmap, (long)loaded.exe_map_start,
                        (long)(loaded.exe_map_end - loaded.exe_map_start), 0, 0, 0, 0);
        }
        if (loaded.interp_map_start < loaded.interp_map_end) {
            raw_syscall(U_NR_munmap, (long)loaded.interp_map_start,
                        (long)(loaded.interp_map_end - loaded.interp_map_start), 0, 0, 0, 0);
        }
        u_strcpy_safe(g_state.guest_exe_vpath, sizeof(g_state.guest_exe_vpath), sc2->path_a);
        g_state.is_go_guest     = old_is_go;
        g_state.fast_svc_active = old_fast_svc;
        ulexec_release_scratch(sc2);
        return -1;
    }

    /* === POINT OF NO RETURN ===
     * New ELF, PT_INTERP, and 8 MiB guest stack (with copied argv/envp/auxv/execfn)
     * are live and verified. Capture remaining metadata before unmapping old guest. */
    uint64_t guest_sigmask = sigsys_guest_sigmask_from_uctx(uctx);

    u_strcpy_safe(g_state.guest_execfn_vpath, sizeof(g_state.guest_execfn_vpath), sc2->path_b);
    g_state.guest_exe_uphl_vpath[0] = '\0';
    if (vfs_host_to_virtual(sc->path_a, sc2->path_c, sizeof(sc2->path_c)) == 0 &&
        vfs_is_uphl_data_basename(sc2->path_c)) {
        u_strcpy_safe(g_state.guest_exe_uphl_vpath,
                      sizeof(g_state.guest_exe_uphl_vpath), sc2->path_c);
    }

    vproc_set_guest_cmdline(final_argc, final_argv);
    vproc_set_guest_environ(clean_envp);
    {
        const char *comm_src = (final_argc > 0 && final_argv[0] && final_argv[0][0])
                               ? final_argv[0] : g_state.guest_exe_vpath;
        const char *base = comm_src;
        for (const char *p = comm_src; *p != '\0'; p++) {
            if (*p == '/' && p[1] != '\0') {
                base = p + 1;
            }
        }
        char comm[16];
        u_strcpy_safe(comm, sizeof(comm), base);
        if (comm[0] != '\0') {
            raw_syscall(U_NR_prctl, 15L /* PR_SET_NAME */,
                        (long)(uintptr_t)comm, 0, 0, 0, 0);
        }
    }

    /* Update virtual credentials & apply Linux capabilities(7) execve transform:
     * P'(inheritable) = P(inheritable); P'(ambient) = privileged ? 0 : P(ambient);
     * non-root P'(permitted) = P'(effective) = P'(ambient). */
    g_state.virt_uid         = next_uid;
    g_state.virt_euid        = next_euid;
    g_state.virt_suid        = next_suid;
    g_state.virt_fsuid       = next_euid;
    g_state.virt_gid         = next_gid;
    g_state.virt_egid        = next_egid;
    g_state.virt_sgid        = next_sgid;
    g_state.virt_fsgid       = next_egid;
    g_state.virt_secure      = ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
                                (elevated || next_uid != next_euid || next_gid != next_egid))
                               ? 1U : 0U;
    g_state.virt_keepcaps    = 0U;
    {
        uint64_t next_inh = g_state.virt_caps_custom ? g_state.virt_cap_inh : 0ULL;
        uint64_t next_amb = (elevated || next_uid != next_euid || next_gid != next_egid)
                            ? 0ULL : g_state.virt_cap_amb;
        g_state.virt_cap_inh = next_inh;
        g_state.virt_cap_amb = next_amb;
        if (next_inh != 0ULL || next_amb != 0ULL) {
            uint64_t def_caps = g_state.virt_cap_bnd_custom
                                ? g_state.virt_cap_bnd : sigsys_default_cap_mask();
            int has_virt = ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
                            (g_state.virt_ns_mask & U_CLONE_NEWUSER)) ? 1 : 0;
            g_state.virt_cap_prm     = (has_virt && (next_uid == 0U || next_euid == 0U))
                                       ? def_caps : next_amb;
            g_state.virt_cap_eff     = (has_virt && next_euid == 0U)
                                       ? g_state.virt_cap_prm : next_amb;
            g_state.virt_caps_custom = 1U;
        } else {
            g_state.virt_caps_custom = 0U;
            g_state.virt_cap_eff     = 0ULL;
            g_state.virt_cap_prm     = 0ULL;
        }
    }

    if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
        (g_state.virt_secure ||
         g_state.virt_uid != 0U || g_state.virt_euid != 0U ||
         g_state.virt_gid != 0U || g_state.virt_egid != 0U)) {
        sigsys_refresh_self_vcred();
    }
    vproc_persist_self_meta();

    /* Release handle_execve()'s scratch slot & optional argv/envp mmap_buf now. */
    if (mmap_buf) {
        raw_syscall(U_NR_munmap, (long)(uintptr_t)mmap_buf, (long)mmap_sz, 0, 0, 0, 0);
    }
    ulexec_release_scratch(sc);

    /* Close all guest FDs marked FD_CLOEXEC while preserving internal FDs. */
    inplace_close_cloexec_fds(sc2);

    /* Reset caught guest signals (keeping SIG_IGN & SIGSYS intact per POSIX). */
    uint64_t caught = g_guest_caught_sigmask;
    if (caught != 0ULL) {
        u_kernel_sigaction_t dfl;
        u_memset(&dfl, 0, sizeof(dfl));
        for (int s = 1; s <= 64; s++) {
            if (s == 9 || s == 19 || s == U_SIGSYS) continue;
            if (caught & (1ULL << (unsigned int)(s - 1))) {
                raw_syscall(U_NR_rt_sigaction, (long)s,
                            (long)(uintptr_t)&dfl, 0, 8, 0, 0);
            }
        }
        g_guest_caught_sigmask = 0ULL;
    }
    /* Reset virtual guest SIGSYS handler if caught (keep SIG_IGN per POSIX execve). */
    if ((uintptr_t)g_guest_sigsys_act.sa_handler_fn > 1U) {
        u_memset(&g_guest_sigsys_act, 0, sizeof(g_guest_sigsys_act));
        u_atomic_store32_rel(&g_guest_sigsys_installed, 0U);
    }

#if defined(__aarch64__)
    svc_patch_reset_execve();
#endif

    /* Reset kernel [heap] back to startup brk(0) before sweeping old guest VMAs. */
    if (g_state.initial_brk != 0U) {
        raw_syscall(U_NR_brk, (long)g_state.initial_brk, 0, 0, 0, 0, 0);
    }

    /* Build exact keep-list for /proc/self/maps sweep. */
    ulexec_vma_range_t keep[32];
    int n_keep = 0;
    keep[n_keep].start = ULEXEC_SELF_MAP_START;
    keep[n_keep].end   = ULEXEC_SELF_MAP_END;
    n_keep++;
    keep[n_keep].start = loaded.exe_map_start;
    keep[n_keep].end   = loaded.exe_map_end;
    n_keep++;
    if (loaded.interp_map_start < loaded.interp_map_end) {
        keep[n_keep].start = loaded.interp_map_start;
        keep[n_keep].end   = loaded.interp_map_end;
        n_keep++;
    }
    keep[n_keep].start = loaded.stack_start;
    keep[n_keep].end   = loaded.stack_end;
    n_keep++;
    if (g_vown_tbl != NULL && n_keep < 32) {
        size_t pg = g_state.page_size ? g_state.page_size : 4096U;
        size_t sz = (sizeof(vown_table_t) + pg - 1U) & ~(pg - 1U);
        keep[n_keep].start = (uintptr_t)g_vown_tbl;
        keep[n_keep].end   = (uintptr_t)g_vown_tbl + sz;
        n_keep++;
    }
    n_keep += vnet_collect_internal_vmas(keep + n_keep, 32 - n_keep);
    n_keep += vshm_collect_internal_vmas(keep + n_keep, 32 - n_keep);
    n_keep += seccomp_chain_collect_internal_vmas(keep + n_keep, 32 - n_keep);
    n_keep += vmnt_collect_internal_vmas(keep + n_keep, 32 - n_keep);
    n_keep += lmkd_collect_internal_vmas(keep + n_keep, 32 - n_keep);

    inplace_unmap_old_vmas(sc2, keep, n_keep);
    ulexec_release_scratch(sc2);

    /* Restore POSIX inherited signal mask (keeping SIGSYS/SIGKILL/SIGSTOP unmasked)
     * and transfer control directly to the new guest image (never returns). */
    raw_syscall(U_NR_rt_sigprocmask, U_SIG_SETMASK,
                (long)(uintptr_t)&guest_sigmask, 0, 8, 0, 0);
    ulexec_jump_guest(guest_sp, (void *)(uintptr_t)loaded.entry);
}

/* Serialize virtual namespace & runtime flags into dst as "_TDOCKER_VNS=...".
 * Returns 1 if written, 0 if no state needs inheritance. */
static __attribute__((noinline)) int sigsys_serialize_vns_env(char *dst, size_t cap) {
    if (g_state.virt_ns_mask == 0U && g_state.virt_ns_seq == 0U &&
        !g_state.virt_cap_bnd_custom && !g_state.virt_pid_ns_pending &&
        !g_state.virt_uid_map_set && !g_state.virt_gid_map_set &&
        !g_state.virt_setgroups_deny &&
        g_state.init_virt_uid == 0U && g_state.dev_full_oob_bpf == 0U &&
        g_state.ovl_dir_oob_lseek_bpf == 0U) {
        return 0;
    }
    size_t plen = u_strlen(ULEXEC_ENV_VNS);
    if (cap < plen + 64U) {
        return 0;
    }
    u_memcpy(dst, ULEXEC_ENV_VNS, plen);
    size_t pos = plen;
    uint64_t vals[26];
    vals[0]  = (uint64_t)g_state.virt_ns_mask;
    vals[1]  = (uint64_t)g_state.virt_ns_seq;
    for (int i = 0; i < 8; i++) {
        vals[2 + i] = (uint64_t)g_state.virt_ns_gen[i];
    }
    vals[10] = (uint64_t)g_state.virt_uid_map_set;
    vals[11] = (uint64_t)g_state.virt_gid_map_set;
    vals[12] = (uint64_t)g_state.virt_setgroups_deny;
    vals[13] = (uint64_t)g_state.virt_pid_ns_pending;
    vals[14] = (uint64_t)(uint32_t)g_state.virt_pid_ns_parent;
    vals[15] = (uint64_t)g_state.virt_cap_bnd_custom;
    vals[16] = g_state.virt_cap_bnd;
    vals[17] = (uint64_t)g_state.virt_uid_map_in;
    vals[18] = (uint64_t)g_state.virt_uid_map_out;
    vals[19] = (uint64_t)g_state.virt_uid_map_len;
    vals[20] = (uint64_t)g_state.virt_gid_map_in;
    vals[21] = (uint64_t)g_state.virt_gid_map_out;
    vals[22] = (uint64_t)g_state.virt_gid_map_len;
    vals[23] = (uint64_t)g_state.init_virt_uid;
    vals[24] = (uint64_t)g_state.dev_full_oob_bpf;
    vals[25] = (uint64_t)g_state.ovl_dir_oob_lseek_bpf;

    for (int i = 0; i < 26; i++) {
        if (i > 0 && pos + 2U < cap) {
            dst[pos++] = ',';
        }
        if (pos + 22U >= cap) {
            break;
        }
        u_fmt_u64(vals[i], dst + pos, cap - pos);
        pos += u_strlen(dst + pos);
    }
    dst[pos] = '\0';
    return 1;
}

/* =========================================================================
 * Trapped execve / execveat handler (tiny stack frame, uses scratch pool)
 * ========================================================================= */
static __attribute__((noinline)) long handle_execve(
    int          dirfd,
    const char  *pathname,
    char *const *argv,
    char *const *envp,
    int          flags,
    const void  *uctx
) {
    if (g_state.virt_pid_ns_pending) {
        sigsys_check_pid_ns_adopt();
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    /* Scratch layout inside sc->path_c (4096 bytes):
     *   [0    .. 255 ] : file header / shebang line buffer (256 bytes)
     *   [256  .. 415 ] : struct stat buffer (160 bytes; covers 104/128/144B across arches)
     *   [416  .. 479 ] : "_TDOCKER_CFG_FD=<n>" string (64 bytes)
     *   [480  .. 2495] : shebang args & interpreter arena (2016 bytes)
     *   [2496 .. 4095] : temporary path buffer (1600 bytes)
     */
    char   *hdr       = sc->path_c;
    uint8_t *statbuf  = (uint8_t *)(sc->path_c + 256);
    char   *cfg_env   = sc->path_c + 416;
    char   *arena     = sc->path_c + 480;
    size_t  arena_cap = 2016;
    size_t  arena_pos = 0;
    char   *tmp_path  = sc->path_c + 2496;
    size_t  tmp_cap   = 1600;

    long ret = 0;
    int err;
    int exec_src_fd = -1;

    /* 1. Resolve initial target path into sc->path_a (host) and sc->path_b (vpath),
     *    or detect direct-FD execution for memfd / deleted files. */
    if ((flags & U_AT_EMPTY_PATH) && (!pathname || pathname[0] == '\0')) {
        if (dirfd < 0) {
            ret = (dirfd == U_AT_FDCWD) ? -U_EACCES : -U_EBADF;
            goto out_release;
        }
        if (sigsys_is_internal_fd(dirfd)) {
            ret = -U_EBADF;
            goto out_release;
        }
        fmt_proc_fd(dirfd, tmp_path, tmp_cap);
        long rl = raw_syscall(U_NR_readlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                              (long)(uintptr_t)sc->path_a,
                              (long)(sizeof(sc->path_a) - 1U), 0, 0);
        if (rl < 0) {
            ret = rl;
            goto out_release;
        }
        sc->path_a[rl] = '\0';
        int is_tdmemfd = 0;
        if (is_memfd_or_deleted_link(sc->path_a, (size_t)rl, &is_tdmemfd)) {
            exec_src_fd = dirfd;
            if (is_tdmemfd) {
                format_tdmemfd_link(sc->path_a, (size_t)rl, 0,
                                    sc->path_b, sizeof(sc->path_b));
            } else {
                size_t blen = (size_t)rl;
                if (blen >= 10U &&
                    u_memcmp(sc->path_a + blen - 10U, " (deleted)", 10U) == 0) {
                    blen -= 10U;
                }
                sc->path_a[blen] = '\0';
                if (vfs_host_to_virtual(sc->path_a, sc->path_b, sizeof(sc->path_b)) != 0) {
                    u_strcpy_safe(sc->path_b, sizeof(sc->path_b),
                                  (blen > 0U) ? sc->path_a : "/memfd:uproot");
                } else if (vfs_is_uphl_data_basename(sc->path_b)) {
                    if (vfs_uphl_lookup_guest_vpath(sc->path_b, sc->misc, sizeof(sc->misc)) == 0) {
                        u_strcpy_safe(sc->path_b, sizeof(sc->path_b), sc->misc);
                    } else {
                        struct u_stat ust;
                        if (raw_syscall(U_NR_fstat, (long)dirfd, (long)(uintptr_t)&ust,
                                        0, 0, 0, 0) == 0 &&
                            vfs_uphl_lookup_guest_vpath_ino(ust.st_dev, ust.st_ino,
                                                            sc->misc, sizeof(sc->misc)) == 0) {
                            u_strcpy_safe(sc->path_b, sizeof(sc->path_b), sc->misc);
                        }
                    }
                }
            }
            sc->path_a[0] = '\0';
        } else {
            err = vfs_host_to_virtual(sc->path_a, sc->path_b, sizeof(sc->path_b));
            if (err < 0) {
                ret = err;
                goto out_release;
            }
            if (vfs_is_uphl_data_basename(sc->path_b)) {
                if (vfs_uphl_lookup_guest_vpath(sc->path_b, sc->misc, sizeof(sc->misc)) == 0) {
                    u_strcpy_safe(sc->path_b, sizeof(sc->path_b), sc->misc);
                } else {
                    struct u_stat ust;
                    if (raw_syscall(U_NR_fstat, (long)dirfd, (long)(uintptr_t)&ust,
                                    0, 0, 0, 0) == 0 &&
                        vfs_uphl_lookup_guest_vpath_ino(ust.st_dev, ust.st_ino,
                                                        sc->misc, sizeof(sc->misc)) == 0) {
                        u_strcpy_safe(sc->path_b, sizeof(sc->path_b), sc->misc);
                    }
                }
            }
        }
    } else {
        if (!pathname) {
            ret = -U_EFAULT;
            goto out_release;
        }
        int follow = ((flags & U_AT_SYMLINK_NOFOLLOW) ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL) |
                     VFS_KEEP_UPHL_VPATH;
        err = vfs_resolve_at(dirfd, pathname, follow,
                             sc->path_a, sizeof(sc->path_a),
                             sc->path_b, sizeof(sc->path_b));
        if (err < 0) {
            ret = err;
            goto out_release;
        }
        if (!(flags & U_AT_SYMLINK_NOFOLLOW)) {
            int pfd = -1;
            if (parse_self_proc_fd(sc->path_b, &pfd) && pfd >= 0 &&
                !sigsys_is_internal_fd(pfd)) {
                char pfd_path[48];
                fmt_proc_fd(pfd, pfd_path, sizeof(pfd_path));
                long rl = raw_syscall(U_NR_readlinkat, U_AT_FDCWD,
                                      (long)(uintptr_t)pfd_path,
                                      (long)(uintptr_t)tmp_path,
                                      (long)(tmp_cap - 1U), 0, 0);
                if (rl > 0) {
                    tmp_path[rl] = '\0';
                    if (is_memfd_or_deleted_link(tmp_path, (size_t)rl, NULL)) {
                        exec_src_fd = pfd;
                        u_strcpy_safe(sc->path_b, sizeof(sc->path_b), pfd_path);
                        sc->path_a[0] = '\0';
                    }
                }
            }
        }
    }

    /* Capture original execfn BEFORE the #! shebang loop overwrites sc->path_b. */
    char execfn_fd_buf[48];
    const char *orig_execfn;
    if ((flags & U_AT_EMPTY_PATH) && (!pathname || pathname[0] == '\0') && dirfd >= 0) {
        u_memcpy(execfn_fd_buf, "/dev/fd/", 8);
        u_fmt_int(dirfd, execfn_fd_buf + 8, sizeof(execfn_fd_buf) - 8);
        orig_execfn = execfn_fd_buf;
    } else if (pathname && pathname[0] != '\0' &&
               (dirfd == U_AT_FDCWD || pathname[0] == '/')) {
        orig_execfn = pathname;
    } else {
        orig_execfn = arena_strdup(arena, arena_cap, &arena_pos, sc->path_b);
        if (!orig_execfn) {
            orig_execfn = pathname ? pathname : sc->path_b;
        }
    }

    /* 2. Validate regular executable file and chase up to 4 #! shebang hops. */
    char *extra_args[12];
    int   n_extra      = 0;
    int   shebang_used = 0;
    char *last_interp  = NULL;
    struct u_stat st_exec;
    u_memset(&st_exec, 0, sizeof(st_exec));
    int      have_st_exec  = 0;
    uint16_t target_e_type = 0U;

    for (int hop = 0; hop <= 4; hop++) {
        long nread = 0;
        if (hop == 0 && exec_src_fd >= 0) {
            long sr = raw_syscall(U_NR_fstat, (long)exec_src_fd,
                                  (long)(uintptr_t)statbuf, 0, 0, 0, 0);
            if (sr < 0) {
                ret = sr;
                goto out_release;
            }
            u_memcpy(&st_exec, statbuf, sizeof(st_exec));
            have_st_exec = 1;
            uint32_t st_mode = st_exec.st_mode;
            if ((st_mode & U_S_IFMT) != U_S_IFREG) {
                ret = -U_EACCES;
                goto out_release;
            }
            int is_noexec = 0;
            int is_nonposix = 0;
            int probed_noexec = 0;
            if ((st_mode & 0111U) == 0U) {
                is_noexec = sigsys_probe_noexec_fs(NULL, exec_src_fd, &is_nonposix);
                probed_noexec = 1;
                if (!(is_noexec && is_nonposix)) {
                    ret = -U_EACCES;
                    goto out_release;
                }
            }
            if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
                g_state.virt_euid != 0U && !(is_noexec && is_nonposix)) {
                if (sigsys_nonroot_check_mode(st_exec.st_mode, st_exec.st_dev, st_exec.st_ino,
                                              g_state.virt_euid, g_state.virt_egid,
                                              U_X_OK, sc->path_b, NULL, exec_src_fd) < 0) {
                    if (!probed_noexec) {
                        is_noexec = sigsys_probe_noexec_fs(NULL, exec_src_fd, &is_nonposix);
                    }
                    if (!(is_noexec && is_nonposix)) {
                        ret = -U_EACCES;
                        goto out_release;
                    }
                }
            }
            while (nread < 255) {
                long r = u_sys_pread64(exec_src_fd, hdr + nread,
                                       (size_t)(255 - nread), (uint64_t)nread);
                if (r == -U_EINTR) {
                    continue;
                }
                if (r < 0) {
                    nread = r;
                    break;
                }
                if (r == 0) {
                    break;
                }
                nread += r;
            }
            if (nread < 0) {
                ret = nread;
                goto out_release;
            }
            hdr[nread] = '\0';
        } else {
            long sflags = (hop == 0 && (flags & U_AT_SYMLINK_NOFOLLOW))
                          ? (long)U_AT_SYMLINK_NOFOLLOW : 0L;
            int h_dfd;
            const char *h_rel;
            vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
            long sr = raw_syscall(U_NR_newfstatat, (long)h_dfd,
                                  (long)(uintptr_t)h_rel,
                                  (long)(uintptr_t)statbuf, sflags, 0, 0);
            if (sr < 0) {
                ret = sr;
                goto out_release;
            }
            struct u_stat st_cur;
            u_memcpy(&st_cur, statbuf, sizeof(st_cur));
            if (hop == 0) {
                st_exec = st_cur;
                have_st_exec = 1;
            }
            uint32_t st_mode = st_cur.st_mode;
            if ((st_mode & U_S_IFMT) == U_S_IFLNK) {
                ret = -U_ELOOP;
                goto out_release;
            }
            if ((st_mode & U_S_IFMT) == U_S_IFDIR) {
                ret = -U_EACCES;
                goto out_release;
            }
            if ((st_mode & U_S_IFMT) != U_S_IFREG) {
                ret = -U_EACCES;
                goto out_release;
            }
            int probed_noexec = 0;
            int is_noexec = 0;
            int is_nonposix = 0;
            if ((st_mode & 0111U) == 0) {
                is_noexec = sigsys_probe_noexec_fs(sc->path_a, -1, &is_nonposix);
                probed_noexec = 1;
                if (!(is_noexec && is_nonposix)) {
                    ret = -U_EACCES;
                    goto out_release;
                }
            }
            if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
                g_state.virt_euid != 0U && !(is_noexec && is_nonposix)) {
                if (sigsys_nonroot_check_mode(st_cur.st_mode, st_cur.st_dev, st_cur.st_ino,
                                              g_state.virt_euid, g_state.virt_egid,
                                              U_X_OK, sc->path_b, sc->path_a, -1) < 0) {
                    if (!probed_noexec) {
                        is_noexec = sigsys_probe_noexec_fs(sc->path_a, -1, &is_nonposix);
                        probed_noexec = 1;
                    }
                    if (!(is_noexec && is_nonposix)) {
                        ret = -U_EACCES;
                        goto out_release;
                    }
                }
            }
            if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT)) {
                long ar = raw_syscall(U_NR_faccessat, (long)h_dfd,
                                      (long)(uintptr_t)h_rel, U_X_OK, 0, 0, 0);
                if (ar < 0) {
                    if (ar == -U_EACCES) {
                        if (!probed_noexec) {
                            is_noexec = sigsys_probe_noexec_fs(sc->path_a, -1, NULL);
                        }
                        if (!is_noexec) {
                            ret = ar;
                            goto out_release;
                        }
                    } else {
                        ret = ar;
                        goto out_release;
                    }
                }
            }

            long fd = raw_syscall(U_NR_openat, (long)h_dfd,
                                  (long)(uintptr_t)h_rel,
                                  U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
            if (fd < 0) {
                ret = fd;
                goto out_release;
            }
            while (nread < 255) {
                long r = raw_syscall(U_NR_read, fd, (long)(uintptr_t)(hdr + nread),
                                     255 - nread, 0, 0, 0);
                if (r == -U_EINTR) {
                    continue;
                }
                if (r < 0) {
                    nread = r;
                    break;
                }
                if (r == 0) {
                    break;
                }
                nread += r;
            }
            raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
            if (nread < 0) {
                ret = nread;
                goto out_release;
            }
            hdr[nread] = '\0';
        }

        if (nread >= 2 && hdr[0] == '#' && hdr[1] == '!') {
            if (hop >= 4) {
                ret = -U_ELOOP;
                goto out_release;
            }

            /* Terminate at first newline or CR. */
            char *p = hdr + 2;
            char *end = hdr + nread;
            for (char *q = p; q < end; q++) {
                if (*q == '\n' || *q == '\r' || *q == '\0') {
                    *q = '\0';
                    end = q;
                    break;
                }
            }

            while (p < end && is_space_tab(*p)) p++;
            char *interp = p;
            while (p < end && !is_space_tab(*p) && *p != '\0') p++;
            if (p == interp) {
                ret = -U_ENOEXEC;
                goto out_release;
            }

            char *opt_arg = NULL;
            if (p < end && *p != '\0') {
                *p++ = '\0';
                while (p < end && is_space_tab(*p)) p++;
                if (p < end && *p != '\0') {
                    char *t = end;
                    while (t > p && (t[-1] == '\0' || is_space_tab(t[-1]))) {
                        t--;
                    }
                    *t = '\0';
                    if (t > p) {
                        opt_arg = p;
                    }
                }
            } else {
                *p = '\0';
            }

            /* Record script path & optional single argument at front of extra_args. */
            char fd_script[48];
            const char *script_arg;
            if (hop == 0 && dirfd == U_AT_FDCWD && pathname && pathname[0] != '\0') {
                script_arg = pathname;
            } else if (hop == 0 && (flags & U_AT_EMPTY_PATH) &&
                       (!pathname || pathname[0] == '\0') && dirfd >= 0) {
                u_memcpy(fd_script, "/dev/fd/", 8);
                u_fmt_int(dirfd, fd_script + 8, sizeof(fd_script) - 8);
                script_arg = fd_script;
            } else if (hop == 0 && exec_src_fd >= 0) {
                fmt_proc_fd(exec_src_fd, fd_script, sizeof(fd_script));
                script_arg = fd_script;
            } else {
                script_arg = sc->path_b;
            }

            char *script_dup = arena_strdup(arena, arena_cap, &arena_pos, script_arg);
            if (!script_dup || n_extra >= 10) {
                ret = -U_ENAMETOOLONG;
                goto out_release;
            }
            for (int k = n_extra; k > 0; k--) extra_args[k] = extra_args[k - 1];
            extra_args[0] = script_dup;
            n_extra++;

            if (opt_arg) {
                char *opt_dup = arena_strdup(arena, arena_cap, &arena_pos, opt_arg);
                if (!opt_dup || n_extra >= 10) {
                    ret = -U_ENAMETOOLONG;
                    goto out_release;
                }
                for (int k = n_extra; k > 0; k--) extra_args[k] = extra_args[k - 1];
                extra_args[0] = opt_dup;
                n_extra++;
            }

            /* Preserve un-dereferenced interpreter name for argv[0] (e.g. /bin/sh -> busybox). */
            last_interp = arena_strdup(arena, arena_cap, &arena_pos, interp);
            if (!last_interp) {
                ret = -U_ENAMETOOLONG;
                goto out_release;
            }

            u_strcpy_safe(tmp_path, tmp_cap, interp);
            err = vfs_resolve_at(U_AT_FDCWD, tmp_path,
                                 VFS_FOLLOW_FINAL | VFS_KEEP_UPHL_VPATH,
                                 sc->path_a, sizeof(sc->path_a),
                                 sc->path_b, sizeof(sc->path_b));
            if (err < 0) {
                ret = err;
                goto out_release;
            }
            shebang_used = 1;
            exec_src_fd = -1;
            continue;
        }

        /* Must be an ELF binary; return -ENOEXEC so shells can run headerless scripts. */
        if (nread < 4 || hdr[0] != 0x7f || hdr[1] != 'E' ||
            hdr[2] != 'L' || hdr[3] != 'F') {
            ret = -U_ENOEXEC;
            goto out_release;
        }
        if (nread >= 18) {
            target_e_type = (uint16_t)((uint8_t)hdr[16] |
                                       ((uint16_t)(uint8_t)hdr[17] << 8));
        }
        break;
    }

    /* #6/#13: Compute post-exec virtual credentials & virtual S_ISUID / S_ISGID elevation. */
    uint32_t next_uid  = g_state.virt_uid;
    uint32_t next_euid = g_state.virt_euid;
    uint32_t next_suid = g_state.virt_suid;
    uint32_t next_gid  = g_state.virt_gid;
    uint32_t next_egid = g_state.virt_egid;
    uint32_t next_sgid = g_state.virt_sgid;
    int      elevated  = 0;

    if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) && have_st_exec &&
        !shebang_used && exec_src_fd < 0 && !g_state.virt_no_new_privs &&
        !sigsys_is_proc_or_dev_vpath(sc->path_b) &&
        !sigsys_is_nosuid_vpath(sc->path_b)) {
        uint32_t fuid = 0U, fgid = 0U, vflags = 0U;
        vown_resolve(st_exec.st_dev, st_exec.st_ino, sc->path_a, -1, sc->path_b,
                     &fuid, &fgid, &vflags);
        uint32_t eff_mode = (st_exec.st_mode & 07777U) |
                            ((vflags & VOWN_F_VIRT_SUID) ? 04000U : 0U) |
                            ((vflags & VOWN_F_VIRT_SGID) ? 02000U : 0U);
        if (eff_mode & 04000U) {
            if (next_euid != fuid) {
                elevated = 1;
            }
            next_euid = fuid;
        }
        if ((eff_mode & 02010U) == 02010U) {
            if (next_egid != fgid) {
                elevated = 1;
            }
            next_egid = fgid;
        }
    }
    next_suid = next_euid;
    next_sgid = next_egid;

    /* 3. Count incoming argv and envp. */
    size_t orig_argc = 0;
    if (argv) {
        while (argv[orig_argc] != NULL) orig_argc++;
    }
    size_t orig_envc = 0;
    if (envp) {
        while (envp[orig_envc] != NULL) orig_envc++;
    }

    size_t tail_argc = (orig_argc > 1) ? (orig_argc - 1) : 0;
    size_t guest_argc = shebang_used
                        ? (1U + (size_t)n_extra + tail_argc)
                        : (orig_argc > 0 ? orig_argc : 1U);
    size_t need_argv = 3U + guest_argc + 1U;
    size_t need_envp = orig_envc + 48U + 1U;
    size_t ovllow_plen = u_strlen(ULEXEC_ENV_OVL_LOWERS);
    size_t ovl_env_need = 0U;
    if (g_state.ovl_lower_count > 1U) {
        uint32_t nl = g_state.ovl_lower_count;
        if (nl > ULEXEC_MAX_OVL_LOWERS) nl = ULEXEC_MAX_OVL_LOWERS;
        ovl_env_need = ovllow_plen + 1U;
        for (uint32_t li = 1U; li < nl; li++) {
            ovl_env_need += u_strlen(g_state.ovl_lowers[li]) + 1U;
        }
    }
    size_t vns_env_need = (g_state.virt_ns_mask != 0U || g_state.virt_ns_seq != 0U ||
                           g_state.virt_cap_bnd_custom || g_state.virt_pid_ns_pending ||
                           g_state.virt_uid_map_set || g_state.virt_gid_map_set ||
                           g_state.virt_setgroups_deny ||
                           g_state.init_virt_uid != 0U ||
                           g_state.dev_full_oob_bpf != 0U ||
                           g_state.ovl_dir_oob_lseek_bpf != 0U) ? 352U : 0U;
    size_t chroot_env_need = (g_state.virt_chroot_active && g_state.virt_chroot_len > 1U)
                             ? (u_strlen(ULEXEC_ENV_CHROOT) + 1U + g_state.virt_chroot_len + 1U)
                             : 0U;
    size_t gpu_plen        = u_strlen(ULEXEC_ENV_GPU);
    size_t gpu_env_need    = (g_state.gpu_enabled != 0U)
                             ? (gpu_plen + u_strlen(g_state.gpu_egl_lib) +
                                u_strlen(g_state.gpu_sock) + u_strlen(g_state.gpu_vk_icd) + 8U)
                             : 0U;
    size_t ptr_bytes   = (need_argv + need_envp) * sizeof(char *);
    size_t total_bytes = ptr_bytes + ovl_env_need + vns_env_need + chroot_env_need + gpu_env_need;

    char **ptr_base = (char **)(void *)sc->misc;
    void  *mmap_buf = NULL;
    size_t mmap_sz  = 0;

    if (total_bytes > sizeof(sc->misc)) {
        size_t pg = g_state.page_size ? g_state.page_size : 4096U;
        mmap_sz = (total_bytes + pg - 1U) & ~(pg - 1U);
        long mr = u_sys_mmap(0, mmap_sz,
                             U_PROT_READ | U_PROT_WRITE,
                             U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
        if ((uintptr_t)mr >= (uintptr_t)(-4095L)) {
            ret = mr;
            goto out_release;
        }
        mmap_buf = (void *)(uintptr_t)mr;
        ptr_base = (char **)mmap_buf;
    }

    char **new_argv = ptr_base;
    char **new_envp = ptr_base + need_argv;

    /* Build new_argv: [ulexec_bin, "--guest-exec", final_vpath, guest_argv..., NULL] */
    size_t ai = 0;
    new_argv[ai++] = g_state.cfg.ulexec_bin;
    new_argv[ai++] = "--guest-exec";
    new_argv[ai++] = sc->path_b;

    if (shebang_used) {
        new_argv[ai++] = last_interp ? last_interp : sc->path_b;
        for (int k = 0; k < n_extra; k++) {
            new_argv[ai++] = extra_args[k];
        }
        for (size_t k = 1; k < orig_argc; k++) {
            new_argv[ai++] = argv[k];
        }
    } else if (orig_argc > 0) {
        for (size_t k = 0; k < orig_argc; k++) {
            new_argv[ai++] = argv[k];
        }
    } else {
        new_argv[ai++] = sc->path_b;
    }
    new_argv[ai] = NULL;

    /* Build new_envp: copy guest envp excluding internal vars, then append ours. */
    size_t cfg_plen    = u_strlen(ULEXEC_ENV_CFG_FD);
    size_t bpf_plen    = u_strlen(ULEXEC_ENV_BPF_ACTIVE);
    size_t cred_plen   = u_strlen(ULEXEC_ENV_CRED);
    size_t grp_plen    = u_strlen(ULEXEC_ENV_GROUPS);
    size_t pid_plen    = u_strlen(ULEXEC_ENV_INIT_PID);
    size_t sup_plen    = u_strlen(ULEXEC_ENV_SUP_PID);
    size_t chain_plen  = u_strlen(ULEXEC_ENV_CHAIN);
    size_t noreap_plen = u_strlen(ULEXEC_ENV_NO_REAPER);
    size_t memlim_plen = u_strlen(ULEXEC_ENV_MEM_LIMIT);
    size_t ncpu_plen   = u_strlen(ULEXEC_ENV_NANO_CPUS);
    size_t pidlim_plen = u_strlen(ULEXEC_ENV_PIDS_LIMIT);
    size_t hex_plen    = u_strlen(ULEXEC_ENV_HOST_EXE);
    size_t vatt_plen   = u_strlen(ULEXEC_ENV_VSHM_ATT);
    size_t host_plen   = u_strlen(ULEXEC_ENV_HOSTNAME);
    size_t efd_plen    = u_strlen(ULEXEC_ENV_EXEC_FD);
    size_t cgfds_plen  = u_strlen(ULEXEC_ENV_CG_FDS);
    size_t execfn_plen = u_strlen(ULEXEC_ENV_EXECFN);
    size_t nnp_plen    = u_strlen(ULEXEC_ENV_NNP);
    size_t secure_plen = u_strlen(ULEXEC_ENV_SECURE);
    size_t uts_plen    = u_strlen(ULEXEC_ENV_UTS);
    size_t pmap_plen   = u_strlen(ULEXEC_ENV_PORT_MAP);
    size_t fdhigh_plen = u_strlen(ULEXEC_ENV_FD_HIGH);
    size_t nofile_plen = u_strlen(ULEXEC_ENV_NOFILE);
    size_t vns_plen    = u_strlen(ULEXEC_ENV_VNS);
    size_t chroot_plen = u_strlen(ULEXEC_ENV_CHROOT);
    size_t ibpf_plen   = u_strlen(ULEXEC_ENV_INNER_BPF);
    size_t vmnt_plen   = u_strlen(ULEXEC_ENV_VMNT);
    size_t limits_plen = u_strlen(ULEXEC_ENV_LIMITS);
    size_t caps_plen   = u_strlen(ULEXEC_ENV_CAPS);
    size_t ei = 0;
    for (size_t k = 0; k < orig_envc; k++) {
        if (u_strncmp(envp[k], ULEXEC_ENV_CFG_FD, cfg_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_BPF_ACTIVE, bpf_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_CRED, cred_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_GROUPS, grp_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_INIT_PID, pid_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_SUP_PID, sup_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_CHAIN, chain_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_NO_REAPER, noreap_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_MEM_LIMIT, memlim_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_NANO_CPUS, ncpu_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_PIDS_LIMIT, pidlim_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_HOST_EXE, hex_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_VSHM_ATT, vatt_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_HOSTNAME, host_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_EXEC_FD, efd_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_CG_FDS, cgfds_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_EXECFN, execfn_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_NNP, nnp_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_SECURE, secure_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_UTS, uts_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_PORT_MAP, pmap_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_FD_HIGH, fdhigh_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_NOFILE, nofile_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_OVL_LOWERS, ovllow_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_VNS, vns_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_CHROOT, chroot_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_INNER_BPF, ibpf_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_VMNT, vmnt_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_LIMITS, limits_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_GPU, gpu_plen) == 0 ||
            u_strncmp(envp[k], ULEXEC_ENV_CAPS, caps_plen) == 0) {
            continue;
        }
        new_envp[ei++] = envp[k];
    }

    /* Fast-path: In-Place uexecve() skips kernel re-execve of the 590 KB uproot binary
     * for single-threaded PIE (ET_DYN) processes with full MMU isolation (0% mmap slowdown).
     * Requires running on g_main_altstack inside uProot's own high-VA .bss so sweeping old
     * guest VMAs never unmaps our live stack (e.g. fork() from a secondary pthread!).
     * Any vfork child, multi-threaded process, ET_EXEC, memfd, overlay, or vshm attachment
     * transparently falls through to the chained kernel execve(uproot) path below. */
    uintptr_t cur_sp_addr = (uintptr_t)&target_e_type;
    int on_self_altstack  = (cur_sp_addr >= ULEXEC_SELF_MAP_START &&
                             cur_sp_addr < ULEXEC_SELF_MAP_END);
    if (on_self_altstack &&
        g_state.sigsys_ready &&
        (g_state.active_tier == ULEXEC_TIER_BPF || g_state.active_tier == ULEXEC_TIER_SUD) &&
        exec_src_fd < 0 &&
        target_e_type == 3U /* ET_DYN PIE */ &&
        g_state.initial_brk != 0U &&
        !sigsys_is_vfork_child() &&
        u_atomic_load32_acq(&g_state.clone_vm_shared) == 0U &&
        !sigsys_is_multithreaded() &&
        !vfs_overlay_active() &&
        !vshm_has_attachments()) {
        new_envp[ei] = NULL;
        (void)try_inplace_uexecve(
            sc, (int)(ai - 3U), new_argv + 3, new_envp, orig_execfn,
            next_uid, next_euid, next_suid, next_gid, next_egid, next_sgid,
            elevated, mmap_buf, mmap_sz, uctx
        );
    }

    u_memcpy(cfg_env, ULEXEC_ENV_CFG_FD, cfg_plen);
    u_fmt_int(g_state.cfg_fd, cfg_env + cfg_plen, 64 - cfg_plen);
    new_envp[ei++] = cfg_env;
    /* Kernel preserves Seccomp BPF across execve (so avoid stacking filters),
     * but clears PR_SET_SYSCALL_USER_DISPATCH on execve (so child must re-arm SUD). */
    new_envp[ei++] = (g_state.active_tier == ULEXEC_TIER_SUD)
                     ? (ULEXEC_ENV_BPF_ACTIVE "0")
                     : (ULEXEC_ENV_BPF_ACTIVE "1");
    new_envp[ei++] = ULEXEC_ENV_CHAIN "1";

    char pid_env[48];
    if (g_state.init_pid > 0) {
        u_memcpy(pid_env, ULEXEC_ENV_INIT_PID, pid_plen);
        u_fmt_int(g_state.init_pid, pid_env + pid_plen, sizeof(pid_env) - pid_plen);
        new_envp[ei++] = pid_env;
    }

    char sup_env[48];
    if (g_state.supervisor_pid > 1) {
        u_memcpy(sup_env, ULEXEC_ENV_SUP_PID, sup_plen);
        u_fmt_int(g_state.supervisor_pid, sup_env + sup_plen, sizeof(sup_env) - sup_plen);
        new_envp[ei++] = sup_env;
    }

    char cred_env[96];
    if (((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
         (g_state.virt_ns_mask & U_CLONE_NEWUSER)) &&
        ((next_uid | next_euid | next_suid |
          next_gid | next_egid | next_sgid) != 0U ||
         (g_state.virt_ns_mask & U_CLONE_NEWUSER) != 0U)) {
        uint32_t vals[6] = {
            next_uid, next_euid, next_suid,
            next_gid, next_egid, next_sgid
        };
        size_t pos = 0;
        u_memcpy(cred_env, ULEXEC_ENV_CRED, cred_plen);
        pos += cred_plen;
        for (int i = 0; i < 6 && pos + 14 < sizeof(cred_env); i++) {
            if (i > 0) cred_env[pos++] = ',';
            u_fmt_uint(vals[i], cred_env + pos, sizeof(cred_env) - pos);
            pos += u_strlen(cred_env + pos);
        }
        new_envp[ei++] = cred_env;
    }

    if (g_state.virt_no_new_privs) {
        new_envp[ei++] = ULEXEC_ENV_NNP "1";
    }
    if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
        (elevated || next_uid != next_euid || next_gid != next_egid)) {
        new_envp[ei++] = ULEXEC_ENV_SECURE "1";
    }

    char caps_env[72];
    {
        uint64_t next_inh = g_state.virt_caps_custom ? g_state.virt_cap_inh : 0ULL;
        uint64_t next_amb = (elevated || next_uid != next_euid || next_gid != next_egid)
                            ? 0ULL : g_state.virt_cap_amb;
        if (next_inh != 0ULL || next_amb != 0ULL) {
            size_t cpos = caps_plen;
            u_memcpy(caps_env, ULEXEC_ENV_CAPS, caps_plen);
            u_fmt_u64(next_inh, caps_env + cpos, sizeof(caps_env) - cpos);
            cpos += u_strlen(caps_env + cpos);
            if (cpos + 2U < sizeof(caps_env)) {
                caps_env[cpos++] = ',';
                u_fmt_u64(next_amb, caps_env + cpos, sizeof(caps_env) - cpos);
                cpos += u_strlen(caps_env + cpos);
            }
            caps_env[cpos] = '\0';
            new_envp[ei++] = caps_env;
        }
    }

    char grp_env[400];
    if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) && g_state.virt_groups_set) {
        size_t pos = 0;
        u_memcpy(grp_env, ULEXEC_ENV_GROUPS, grp_plen);
        pos += grp_plen;
        uint32_t ng = g_state.virt_ngroups;
        if (ng > ULEXEC_MAX_VIRT_GROUPS) {
            ng = ULEXEC_MAX_VIRT_GROUPS;
        }
        for (uint32_t i = 0U; i < ng && pos + 14U < sizeof(grp_env); i++) {
            if (i > 0U) grp_env[pos++] = ',';
            u_fmt_uint(g_state.virt_groups[i], grp_env + pos, sizeof(grp_env) - pos);
            pos += u_strlen(grp_env + pos);
        }
        grp_env[pos] = '\0';
        new_envp[ei++] = grp_env;
    }
    char memlim_env[48];
    if (g_state.mem_limit > 0ULL) {
        u_memcpy(memlim_env, ULEXEC_ENV_MEM_LIMIT, memlim_plen);
        u_fmt_u64(g_state.mem_limit, memlim_env + memlim_plen, sizeof(memlim_env) - memlim_plen);
        new_envp[ei++] = memlim_env;
    }

    char ncpu_env[48];
    if (g_state.nano_cpus > 0ULL) {
        u_memcpy(ncpu_env, ULEXEC_ENV_NANO_CPUS, ncpu_plen);
        u_fmt_u64(g_state.nano_cpus, ncpu_env + ncpu_plen, sizeof(ncpu_env) - ncpu_plen);
        new_envp[ei++] = ncpu_env;
    }

    char pidlim_env[48];
    if (g_state.pids_limit > 0ULL) {
        u_memcpy(pidlim_env, ULEXEC_ENV_PIDS_LIMIT, pidlim_plen);
        u_fmt_u64(g_state.pids_limit, pidlim_env + pidlim_plen, sizeof(pidlim_env) - pidlim_plen);
        new_envp[ei++] = pidlim_env;
    }

    if (sc->path_a[0] == '/') {
        size_t hlen = u_strlen(sc->path_a);
        if (hex_plen + hlen + 1U <= sizeof(sc->path_a)) {
            u_memmove(sc->path_a + hex_plen, sc->path_a, hlen + 1U);
            u_memcpy(sc->path_a, ULEXEC_ENV_HOST_EXE, hex_plen);
            new_envp[ei++] = sc->path_a;
        }
    }

    if (vshm_has_attachments()) {
        new_envp[ei++] = ULEXEC_ENV_VSHM_ATT "1";
    }

    char host_env[96];
    if (g_state.virt_hostname[0] != '\0') {
        size_t hnlen = u_strlen(g_state.virt_hostname);
        if (host_plen + hnlen + 1U <= sizeof(host_env)) {
            u_memcpy(host_env, ULEXEC_ENV_HOSTNAME, host_plen);
            u_memcpy(host_env + host_plen, g_state.virt_hostname, hnlen + 1U);
            new_envp[ei++] = host_env;
        }
    }

    char uts_env[288];
    if (g_state.virt_uts_sysname[0] != '\0' || g_state.virt_uts_version[0] != '\0' ||
        g_state.virt_uts_machine[0] != '\0' || g_state.virt_uts_domainname[0] != '\0') {
        size_t pos = 0U;
        const char *uf[4] = {
            g_state.virt_uts_sysname,
            g_state.virt_uts_version,
            g_state.virt_uts_machine,
            g_state.virt_uts_domainname
        };
        u_memcpy(uts_env, ULEXEC_ENV_UTS, uts_plen);
        pos = uts_plen;
        for (int ui = 0; ui < 4; ui++) {
            if (ui > 0 && pos + 1U < sizeof(uts_env)) {
                uts_env[pos++] = '\\';
            }
            size_t fl = u_strlen(uf[ui]);
            if (pos + fl + 1U <= sizeof(uts_env)) {
                u_memcpy(uts_env + pos, uf[ui], fl);
                pos += fl;
            }
        }
        uts_env[pos] = '\0';
        new_envp[ei++] = uts_env;
    }

    char pmap_env[224];
    if (g_state.port_map_count > 0U) {
        size_t pos = pmap_plen;
        u_memcpy(pmap_env, ULEXEC_ENV_PORT_MAP, pmap_plen);
        uint32_t np = g_state.port_map_count;
        if (np > ULEXEC_MAX_PORT_MAPS) {
            np = ULEXEC_MAX_PORT_MAPS;
        }
        for (uint32_t pi = 0U; pi < np && pos + 14U < sizeof(pmap_env); pi++) {
            if (pi > 0U) {
                pmap_env[pos++] = ',';
            }
            u_fmt_uint(g_state.port_maps[pi].guest_port, pmap_env + pos, sizeof(pmap_env) - pos);
            pos += u_strlen(pmap_env + pos);
            if (pos + 2U < sizeof(pmap_env)) {
                pmap_env[pos++] = ':';
                u_fmt_uint(g_state.port_maps[pi].host_port, pmap_env + pos, sizeof(pmap_env) - pos);
                pos += u_strlen(pmap_env + pos);
            }
        }
        pmap_env[pos] = '\0';
        new_envp[ei++] = pmap_env;
    }

    new_envp[ei++] = g_state.fd_band_high
                     ? (ULEXEC_ENV_FD_HIGH "1")
                     : (ULEXEC_ENV_FD_HIGH "0");

    char nofile_env[64];
    if (g_state.virt_nofile_active) {
        size_t pos = nofile_plen;
        u_memcpy(nofile_env, ULEXEC_ENV_NOFILE, nofile_plen);
        if (g_state.virt_nofile_cur == U_RLIM64_INFINITY) {
            u_memcpy(nofile_env + pos, "inf", 3U);
            pos += 3U;
        } else {
            u_fmt_u64(g_state.virt_nofile_cur, nofile_env + pos, sizeof(nofile_env) - pos);
            pos += u_strlen(nofile_env + pos);
        }
        if (pos + 2U < sizeof(nofile_env)) {
            nofile_env[pos++] = ':';
            if (g_state.virt_nofile_max == U_RLIM64_INFINITY) {
                u_memcpy(nofile_env + pos, "inf", 3U);
                pos += 3U;
            } else {
                u_fmt_u64(g_state.virt_nofile_max, nofile_env + pos, sizeof(nofile_env) - pos);
                pos += u_strlen(nofile_env + pos);
            }
        }
        nofile_env[pos] = '\0';
        new_envp[ei++] = nofile_env;
    }

    if (ovl_env_need > 0U && g_state.ovl_lower_count > 1U) {
        char *ovl_env = (char *)ptr_base + ptr_bytes;
        size_t pos = ovllow_plen;
        u_memcpy(ovl_env, ULEXEC_ENV_OVL_LOWERS, ovllow_plen);
        uint32_t nl = g_state.ovl_lower_count;
        if (nl > ULEXEC_MAX_OVL_LOWERS) nl = ULEXEC_MAX_OVL_LOWERS;
        for (uint32_t li = 1U; li < nl; li++) {
            if (li > 1U) {
                ovl_env[pos++] = ':';
            }
            size_t ll = u_strlen(g_state.ovl_lowers[li]);
            if (pos + ll + 1U <= ovl_env_need) {
                u_memcpy(ovl_env + pos, g_state.ovl_lowers[li], ll);
                pos += ll;
            }
        }
        ovl_env[pos] = '\0';
        new_envp[ei++] = ovl_env;
    }

    int exec_dup_fd = -1;
    char exec_fd_env[48];
    if (exec_src_fd >= 0) {
        long dup_r = -1;
        if (exec_src_fd != ULEXEC_EXEC_FD_TARGET &&
            raw_syscall(U_NR_fcntl, (long)ULEXEC_EXEC_FD_TARGET, 1L /* F_GETFD */,
                        0, 0, 0, 0) < 0) {
            dup_r = raw_syscall(U_NR_dup3, (long)exec_src_fd,
                                (long)ULEXEC_EXEC_FD_TARGET, 0, 0, 0, 0);
        }
        if (dup_r < 0) {
            dup_r = raw_syscall(U_NR_dup, (long)exec_src_fd, 0, 0, 0, 0, 0);
        }
        if (dup_r < 0) {
            ret = dup_r;
            if (mmap_buf) {
                raw_syscall(U_NR_munmap, (long)(uintptr_t)mmap_buf,
                            (long)mmap_sz, 0, 0, 0, 0);
            }
            goto out_release;
        }
        exec_dup_fd = (int)dup_r;
        u_memcpy(exec_fd_env, ULEXEC_ENV_EXEC_FD, efd_plen);
        u_fmt_int(exec_dup_fd, exec_fd_env + efd_plen, sizeof(exec_fd_env) - efd_plen);
        new_envp[ei++] = exec_fd_env;
    }

    char cgfds_env[512];
    if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) && vproc_has_active_cg_dirs()) {
        u_memcpy(cgfds_env, ULEXEC_ENV_CG_FDS, cgfds_plen);
        if (vproc_serialize_cg_fds(cgfds_env + cgfds_plen, sizeof(cgfds_env) - cgfds_plen) > 0) {
            new_envp[ei++] = cgfds_env;
        }
    }

    if (orig_execfn && orig_execfn[0] != '\0') {
        size_t efn_len = u_strlen(orig_execfn);
        if (execfn_plen + efn_len + 1U <= tmp_cap) {
            u_memcpy(tmp_path, ULEXEC_ENV_EXECFN, execfn_plen);
            u_memcpy(tmp_path + execfn_plen, orig_execfn, efn_len + 1U);
            new_envp[ei++] = tmp_path;
        }
    }

    if (vns_env_need > 0U) {
        char *vns_env = (char *)ptr_base + ptr_bytes + ovl_env_need;
        if (sigsys_serialize_vns_env(vns_env, vns_env_need)) {
            new_envp[ei++] = vns_env;
        }
    }

    if (chroot_env_need > 0U && g_state.virt_chroot_active && g_state.virt_chroot_len > 1U) {
        char *ch_env = (char *)ptr_base + ptr_bytes + ovl_env_need + vns_env_need;
        u_memcpy(ch_env, ULEXEC_ENV_CHROOT, chroot_plen);
        ch_env[chroot_plen] = g_state.virt_chroot_is_fdinfo ? '1' : '0';
        u_memcpy(ch_env + chroot_plen + 1U, g_state.virt_chroot_vpath, g_state.virt_chroot_len + 1U);
        new_envp[ei++] = ch_env;
    }

    int ibpf_fd = -1;
    char ibpf_env[48];
    if (u_atomic_load32_acq(&g_inner_bpf_count) > 0U) {
        ibpf_fd = seccomp_chain_export_memfd();
        if (ibpf_fd >= 0) {
            u_memcpy(ibpf_env, ULEXEC_ENV_INNER_BPF, ibpf_plen);
            u_fmt_int(ibpf_fd, ibpf_env + ibpf_plen, sizeof(ibpf_env) - ibpf_plen);
            new_envp[ei++] = ibpf_env;
        }
    }

    char vmnt_env[48];
    if (vmnt_get_ns_id() != 0U || vmnt_has_mounts()) {
        u_memcpy(vmnt_env, ULEXEC_ENV_VMNT, vmnt_plen);
        u_fmt_uint(vmnt_get_ns_id(), vmnt_env + vmnt_plen, sizeof(vmnt_env) - vmnt_plen);
        new_envp[ei++] = vmnt_env;
    }

    char limits_env[160];
    if (g_state.lmkd_min_oom_adj >= 0 || g_state.lmkd_fake_ram > 0ULL ||
        g_state.lmkd_hard_ram > 0ULL || g_state.lmkd_fake_cpus > 0U ||
        g_state.lmkd_cpu_mask != 0ULL || g_state.lmkd_max_procs > 0U ||
        g_state.lmkd_bg_prio != 0U) {
        size_t pos = limits_plen;
        u_memcpy(limits_env, ULEXEC_ENV_LIMITS, limits_plen);
        u_fmt_int((int)g_state.lmkd_min_oom_adj, limits_env + pos, sizeof(limits_env) - pos);
        pos += u_strlen(limits_env + pos);
        if (pos + 2U < sizeof(limits_env)) {
            limits_env[pos++] = ',';
            u_fmt_u64(g_state.lmkd_fake_ram, limits_env + pos, sizeof(limits_env) - pos);
            pos += u_strlen(limits_env + pos);
        }
        if (pos + 2U < sizeof(limits_env)) {
            limits_env[pos++] = ',';
            u_fmt_u64(g_state.lmkd_hard_ram, limits_env + pos, sizeof(limits_env) - pos);
            pos += u_strlen(limits_env + pos);
        }
        if (pos + 2U < sizeof(limits_env)) {
            limits_env[pos++] = ',';
            u_fmt_uint(g_state.lmkd_fake_cpus, limits_env + pos, sizeof(limits_env) - pos);
            pos += u_strlen(limits_env + pos);
        }
        if (pos + 2U < sizeof(limits_env)) {
            limits_env[pos++] = ',';
            u_fmt_u64(g_state.lmkd_cpu_mask, limits_env + pos, sizeof(limits_env) - pos);
            pos += u_strlen(limits_env + pos);
        }
        if (pos + 2U < sizeof(limits_env)) {
            limits_env[pos++] = ',';
            u_fmt_uint(g_state.lmkd_max_procs, limits_env + pos, sizeof(limits_env) - pos);
            pos += u_strlen(limits_env + pos);
        }
        if (pos + 2U < sizeof(limits_env)) {
            limits_env[pos++] = ',';
            limits_env[pos++] = g_state.lmkd_bg_prio ? '1' : '0';
        }
        limits_env[pos] = '\0';
        new_envp[ei++] = limits_env;
    }

    if (gpu_env_need > 0U && g_state.gpu_enabled != 0U) {
        char *ge = (char *)ptr_base + ptr_bytes + ovl_env_need + vns_env_need + chroot_env_need;
        size_t pos = 0U;
        u_memcpy(ge + pos, ULEXEC_ENV_GPU, gpu_plen);
        pos += gpu_plen;
        ge[pos++] = "0123456789abcdef"[g_state.gpu_enabled & 0xFU];
        ge[pos++] = ',';
        size_t l1 = u_strlen(g_state.gpu_egl_lib);
        u_memcpy(ge + pos, g_state.gpu_egl_lib, l1);
        pos += l1;
        ge[pos++] = ',';
        size_t l2 = u_strlen(g_state.gpu_sock);
        u_memcpy(ge + pos, g_state.gpu_sock, l2);
        pos += l2;
        ge[pos++] = ',';
        size_t l3 = u_strlen(g_state.gpu_vk_icd);
        u_memcpy(ge + pos, g_state.gpu_vk_icd, l3);
        pos += l3;
        ge[pos] = '\0';
        new_envp[ei++] = ge;
    }

    new_envp[ei]   = NULL;

    /* Ensure cfg_fd survives execve even if guest ran fcntl(fd, F_SETFD, FD_CLOEXEC)
     * across all open descriptors (e.g. apt, python, go, nginx). */
    if (g_state.cfg_fd >= 0) {
        raw_syscall(U_NR_fcntl, g_state.cfg_fd, U_F_SETFD, 0, 0, 0, 0);
    }

    /* Invoke uProot/ulexec via whitelisted raw_syscall; only returns on error.
     * W6-1 Trap (a): restore guest uc_sigmask immediately before execve() so the
     * new image does not inherit SIGSYS's async-signal block mask. */
    int vfork_tracked_mmap = 0;
    if (mmap_buf && sigsys_is_vfork_child()) {
        sigsys_vfork_note_mmap(mmap_buf, mmap_sz);
        vfork_tracked_mmap = 1;
    }
    uint64_t saved_hmask = 0ULL;
    int restored_mask = sigsys_enter_guest_sigmask(uctx, &saved_hmask);
    ret = raw_syscall(U_NR_execve,
                      (long)(uintptr_t)g_state.cfg.ulexec_bin,
                      (long)(uintptr_t)new_argv,
                      (long)(uintptr_t)new_envp, 0, 0, 0);
    sigsys_leave_guest_sigmask(restored_mask, saved_hmask);
    if (vfork_tracked_mmap) {
        sigsys_vfork_note_mmap(NULL, 0U);
    }

    if (exec_dup_fd >= 0) {
        raw_syscall(U_NR_close, (long)exec_dup_fd, 0, 0, 0, 0, 0);
    }
    if (ibpf_fd >= 0) {
        raw_syscall(U_NR_close, (long)ibpf_fd, 0, 0, 0, 0, 0);
    }

    if (mmap_buf) {
        raw_syscall(U_NR_munmap, (long)(uintptr_t)mmap_buf, (long)mmap_sz, 0, 0, 0, 0);
    }

out_release:
    ulexec_release_scratch(sc);
    return ret;
}

static inline int sigsys_has_dac_override(void) {
    return ((g_state.cfg.flags & (ULEXEC_FLAG_FAKE_ROOT | ULEXEC_FLAG_DAC_OVERRIDE)) ==
            (ULEXEC_FLAG_FAKE_ROOT | ULEXEC_FLAG_DAC_OVERRIDE) &&
            g_state.virt_euid == 0U) ? 1 : 0;
}

static void sigsys_propagate_trailing_slash(
    const char *host_path,
    char       *vpath,
    size_t      vpath_sz
) {
    if (!host_path || !vpath || vpath_sz < 3U) {
        return;
    }
    size_t hlen = u_strlen(host_path);
    if (hlen <= 1U || host_path[hlen - 1U] != '/') {
        return;
    }
    size_t vlen = u_strlen(vpath);
    if (vlen > 1U && vpath[vlen - 1U] != '/' && vlen + 2U <= vpath_sz) {
        vpath[vlen]      = '/';
        vpath[vlen + 1U] = '\0';
    }
}

static long sigsys_check_rmdir_dot(const char *orig_path) {
    if (!orig_path) {
        return 0;
    }
    size_t len = u_strlen(orig_path);
    while (len > 1U && orig_path[len - 1U] == '/') {
        len--;
    }
    if (len == 1U && orig_path[0] == '.') {
        return -U_EINVAL;
    }
    if (len >= 2U && orig_path[len - 1U] == '.' && orig_path[len - 2U] == '/') {
        return -U_EINVAL;
    }
    if (len == 2U && orig_path[0] == '.' && orig_path[1] == '.') {
        return -U_ENOTEMPTY;
    }
    if (len >= 3U && orig_path[len - 1U] == '.' &&
        orig_path[len - 2U] == '.' && orig_path[len - 3U] == '/') {
        return -U_ENOTEMPTY;
    }
    return 0;
}

/* Race-free close(fd) holding subsystem slot lock across kernel close. */
static __attribute__((noinline)) long sigsys_close_fd(int fd) {
    long r = 0;
    vmnt_on_close(fd);
    if (vdrm_try_close_fd(fd, &r)) {
        return r;
    }
    if (vfs_overlay_try_close_fd(fd, &r)) {
        vnet_on_fd_close(fd);
        vproc_on_fd_close(fd);
        vfs_inotify_on_fd_close(fd);
        return r;
    }
    if (vproc_try_close_fd(fd, &r)) {
        vnet_on_fd_close(fd);
        vfs_inotify_on_fd_close(fd);
        return r;
    }
    if (vnet_try_close_fd(fd, &r)) {
        vfs_inotify_on_fd_close(fd);
        return r;
    }
    vfs_inotify_on_fd_close(fd);
    return raw_syscall(U_NR_close, (long)fd, 0, 0, 0, 0, 0);
}

static int sigsys_has_trailing_slash(const char *orig_path, const char *host_path) {
    if (host_path) {
        size_t hlen = u_strlen(host_path);
        if (hlen > 1U && host_path[hlen - 1U] == '/') {
            return 1;
        }
    }
    if (orig_path) {
        size_t olen = u_strlen(orig_path);
        if (olen > 1U && orig_path[olen - 1U] == '/') {
            return 1;
        }
    }
    return 0;
}

static __attribute__((noinline)) long sigsys_filter_selinux_xattr_list(
    ulexec_scratch_t *sc, long lr, long list_ptr, size_t size
) {
    static const char selinux_attr[] = "security.selinux";
    const size_t slen = sizeof(selinux_attr) - 1U;
    size_t in_len = (size_t)lr;
    if (in_len > sizeof(sc->misc)) {
        in_len = sizeof(sc->misc);
    }
    size_t pos = 0;
    size_t out_len = 0;
    while (pos < in_len) {
        size_t start = pos;
        while (pos < in_len && sc->misc[pos] != '\0') {
            pos++;
        }
        size_t elen = pos - start;
        int has_nul = (pos < in_len && sc->misc[pos] == '\0') ? 1 : 0;
        if (has_nul) {
            pos++;
        }
        if (elen == slen &&
            u_memcmp(sc->misc + start, selinux_attr, slen) == 0) {
            continue;
        }
        size_t copy_len = elen + (size_t)has_nul;
        if (out_len + copy_len <= sizeof(sc->path_c)) {
            u_memcpy(sc->path_c + out_len, sc->misc + start, copy_len);
            out_len += copy_len;
        }
    }
    if (size == 0U) {
        return (long)out_len;
    }
    if (list_ptr == 0) {
        return -U_EFAULT;
    }
    if (out_len > size) {
        return -U_ERANGE;
    }
    if (out_len > 0U) {
        u_memcpy((void *)(uintptr_t)list_ptr, sc->path_c, out_len);
    }
    return (long)out_len;
}

static __attribute__((noinline)) long handle_getxattr(
    long nr, long path_ptr, long name_ptr, long val_ptr, long size
) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    int follow = (nr == U_NR_lgetxattr) ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
    int want_vproc = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
    long ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)path_ptr, follow,
                              sc->path_a, sizeof(sc->path_a),
                              want_vproc ? sc->path_b : NULL,
                              want_vproc ? sizeof(sc->path_b) : 0);
    if (ret == 0) {
        const char *xname = (const char *)(uintptr_t)name_ptr;
        int handled = 0;
        if (want_vproc) {
            int trailing_slash = sigsys_has_trailing_slash(
                (const char *)(uintptr_t)path_ptr, sc->path_a);
            long vret = 0;
            if (vproc_try_getxattr(sc->path_b, trailing_slash, xname, &vret)) {
                ret = vret;
                handled = 1;
            }
        }
        if (!handled) {
            if (xname != NULL && u_strcmp(xname, "security.selinux") == 0) {
                int h_dfd;
                const char *h_rel;
                vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
                long sflags = (follow == VFS_NOFOLLOW_FINAL)
                              ? (long)U_AT_SYMLINK_NOFOLLOW : 0L;
                long sr = raw_syscall(U_NR_newfstatat, (long)h_dfd,
                                      (long)(uintptr_t)h_rel,
                                      (long)(uintptr_t)sc->misc,
                                      sflags, 0, 0);
                if (sr < 0 && want_vproc &&
                    vproc_allow_stat_flags(sc->path_b, (int)sflags) &&
                    vproc_try_stat(sc->path_b, (void *)sc->misc) == 0) {
                    sr = 0;
                }
                ret = (sr < 0) ? sr : -U_ENODATA;
            } else {
                ret = raw_syscall(nr, (long)(uintptr_t)sc->path_a,
                                  name_ptr, val_ptr, size, 0, 0);
            }
        }
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long handle_listxattr(
    long nr, long path_ptr, long list_ptr, long size
) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    int follow = (nr == U_NR_llistxattr) ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
    int want_vproc = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
    long ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)path_ptr, follow,
                              sc->path_a, sizeof(sc->path_a),
                              want_vproc ? sc->path_b : NULL,
                              want_vproc ? sizeof(sc->path_b) : 0);
    if (ret == 0) {
        int handled = 0;
        if (want_vproc) {
            int trailing_slash = sigsys_has_trailing_slash(
                (const char *)(uintptr_t)path_ptr, sc->path_a);
            long vret = 0;
            if (vproc_try_listxattr(sc->path_b, trailing_slash, list_ptr, (size_t)size, &vret)) {
                ret = vret;
                handled = 1;
            }
        }
        if (!handled) {
            long lr = raw_syscall(nr, (long)(uintptr_t)sc->path_a,
                                  (long)(uintptr_t)sc->misc,
                                  (long)sizeof(sc->misc), 0, 0, 0);
            if (lr < 0) {
                if (lr == -U_ERANGE) {
                    ret = raw_syscall(nr, (long)(uintptr_t)sc->path_a,
                                      list_ptr, size, 0, 0, 0);
                } else {
                    ret = lr;
                }
            } else {
                ret = sigsys_filter_selinux_xattr_list(sc, lr, list_ptr, (size_t)size);
            }
        }
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long handle_fgetxattr(
    long fd, long name_ptr, long val_ptr, long size
) {
    if (sigsys_is_internal_fd((int)fd)) {
        return -U_EBADF;
    }
    const char *xname = (const char *)(uintptr_t)name_ptr;
    if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) && vproc_has_active_cg_dirs()) {
        long vret = 0;
        if (vproc_try_fgetxattr((int)fd, xname, &vret)) {
            return vret;
        }
    }
    if (!xname) {
        return -U_EFAULT;
    }
    static const char selinux_attr[] = "security.selinux";
    char nbuf[20];
    size_t i = 0;
    while (i < sizeof(nbuf) - 1U && xname[i] != '\0') {
        nbuf[i] = xname[i];
        i++;
    }
    nbuf[i] = '\0';
    if (i == sizeof(selinux_attr) - 1U &&
        u_memcmp(nbuf, selinux_attr, sizeof(selinux_attr)) == 0) {
        long probe = raw_syscall(U_NR_fgetxattr, fd, (long)(uintptr_t)selinux_attr,
                                 0, 0, 0, 0);
        if (probe == -U_EBADF) {
            return -U_EBADF;
        }
        return -U_ENODATA;
    }
    return raw_syscall(U_NR_fgetxattr, fd, name_ptr, val_ptr, size, 0, 0);
}

static __attribute__((noinline)) long handle_flistxattr(
    long fd, long list_ptr, long size
) {
    if (sigsys_is_internal_fd((int)fd)) {
        return -U_EBADF;
    }
    if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) && vproc_has_active_cg_dirs()) {
        long vret = 0;
        if (vproc_try_flistxattr((int)fd, list_ptr, (size_t)size, &vret)) {
            return vret;
        }
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    long ret;
    long lr = raw_syscall(U_NR_flistxattr, fd, (long)(uintptr_t)sc->misc,
                          (long)sizeof(sc->misc), 0, 0, 0);
    if (lr < 0) {
        if (lr == -U_ERANGE) {
            ret = raw_syscall(U_NR_flistxattr, fd, list_ptr, size, 0, 0, 0);
        } else {
            ret = lr;
        }
    } else {
        ret = sigsys_filter_selinux_xattr_list(sc, lr, list_ptr, (size_t)size);
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long handle_statfs(
    long nr, long path_ptr, long a1, long a2
) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    int want_vproc = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
    long ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)path_ptr,
                              VFS_FOLLOW_FINAL, sc->path_a, sizeof(sc->path_a),
                              sc->path_b, sizeof(sc->path_b));
    if (ret == 0) {
        int handled = 0;
        if (want_vproc) {
            int trailing_slash = sigsys_has_trailing_slash(
                (const char *)(uintptr_t)path_ptr, sc->path_a);
            long vret = 0;
#if defined(__arm__)
            if (nr == U_NR_statfs64) {
                handled = vproc_try_statfs(sc->path_b, trailing_slash,
                                           (void *)(uintptr_t)a2, (size_t)a1, 0, &vret);
            } else {
                handled = vproc_try_statfs(sc->path_b, trailing_slash,
                                           (void *)(uintptr_t)a1, sizeof(u_statfs32_t), 1, &vret);
            }
#else
            (void)a2;
            handled = vproc_try_statfs(sc->path_b, trailing_slash,
                                       (void *)(uintptr_t)a1, sizeof(u_statfs_t), 0, &vret);
#endif
            if (handled) {
                ret = vret;
            }
        }
        if (!handled) {
#if defined(__arm__)
            if (nr == U_NR_statfs64) {
                ret = raw_syscall(U_NR_statfs64, (long)(uintptr_t)sc->path_a,
                                  a1, a2, 0, 0, 0);
                if (ret == 0) {
                    int vp = vmnt_has_mounts()
                             ? vmnt_patch_statfs(sc->path_b, (void *)(uintptr_t)a2, (size_t)a1, 0)
                             : 0;
                    if (!vp) {
                        vproc_patch_dev_shm_statfs(sc->path_b, (void *)(uintptr_t)a2, (size_t)a1, 0);
                    }
                }
            } else {
                ret = raw_syscall(U_NR_statfs, (long)(uintptr_t)sc->path_a,
                                  a1, 0, 0, 0, 0);
                if (ret == 0) {
                    int vp = vmnt_has_mounts()
                             ? vmnt_patch_statfs(sc->path_b, (void *)(uintptr_t)a1, sizeof(u_statfs32_t), 1)
                             : 0;
                    if (!vp) {
                        vproc_patch_dev_shm_statfs(sc->path_b, (void *)(uintptr_t)a1, sizeof(u_statfs32_t), 1);
                    }
                }
            }
#else
            ret = raw_syscall(nr, (long)(uintptr_t)sc->path_a, a1, 0, 0, 0, 0);
            if (ret == 0) {
                int vp = vmnt_has_mounts()
                         ? vmnt_patch_statfs(sc->path_b, (void *)(uintptr_t)a1, sizeof(u_statfs_t), 0)
                         : 0;
                if (!vp) {
                    vproc_patch_dev_shm_statfs(sc->path_b, (void *)(uintptr_t)a1, sizeof(u_statfs_t), 0);
                }
            }
#endif
        }
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long handle_fstatfs(
    long nr, long fd, long a1, long a2
) {
    if (sigsys_is_internal_fd((int)fd)) {
        return -U_EBADF;
    }
    if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) && vproc_has_active_cg_dirs()) {
        long vret = 0;
        int handled;
#if defined(__arm__)
        if (nr == U_NR_fstatfs64) {
            handled = vproc_try_fstatfs((int)fd, (void *)(uintptr_t)a2,
                                        (size_t)a1, 0, &vret);
        } else {
            handled = vproc_try_fstatfs((int)fd, (void *)(uintptr_t)a1,
                                        sizeof(u_statfs32_t), 1, &vret);
        }
#else
        (void)a2;
        handled = vproc_try_fstatfs((int)fd, (void *)(uintptr_t)a1,
                                    sizeof(u_statfs_t), 0, &vret);
#endif
        if (handled) {
            return vret;
        }
    }
#if defined(__arm__)
    if (nr == U_NR_fstatfs64) {
        long ret = raw_syscall(U_NR_fstatfs64, fd, a1, a2, 0, 0, 0);
        if (ret == 0) {
            vproc_patch_dev_shm_fstatfs((int)fd, (void *)(uintptr_t)a2, (size_t)a1, 0);
        }
        return ret;
    }
    {
        long ret = raw_syscall(U_NR_fstatfs, fd, a1, 0, 0, 0, 0);
        if (ret == 0) {
            vproc_patch_dev_shm_fstatfs((int)fd, (void *)(uintptr_t)a1, sizeof(u_statfs32_t), 1);
        }
        return ret;
    }
#else
    {
        long ret = raw_syscall(nr, fd, a1, 0, 0, 0, 0);
        if (ret == 0) {
            vproc_patch_dev_shm_fstatfs((int)fd, (void *)(uintptr_t)a1, sizeof(u_statfs_t), 0);
        }
        return ret;
    }
#endif
}

static __attribute__((noinline)) long handle_capget(long hdr_ptr, long data_ptr) {
    if ((!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
         !(g_state.virt_ns_mask & U_CLONE_NEWUSER)) ||
        hdr_ptr == 0) {
        return raw_syscall(U_NR_capget, hdr_ptr, data_ptr, 0, 0, 0, 0);
    }
    struct {
        uint32_t version;
        int32_t  pid;
    } hdr, khdr;
    u_memcpy(&hdr, (const void *)(uintptr_t)hdr_ptr, sizeof(hdr));
    khdr = hdr;
    if (g_state.init_pid > 1 && khdr.pid == 1) {
        khdr.pid = g_state.init_pid;
    }
    long ret = raw_syscall(U_NR_capget, (long)(uintptr_t)&khdr, data_ptr, 0, 0, 0, 0);
    if (khdr.version != hdr.version) {
        hdr.version = khdr.version;
        u_memcpy((void *)(uintptr_t)hdr_ptr, &hdr, sizeof(hdr));
    }
    if (ret == 0 && data_ptr != 0) {
        int nwords = 0;
        if (hdr.version == 0x19980330U) {
            nwords = 1; /* _LINUX_CAPABILITY_VERSION_1 */
        } else if (hdr.version == 0x20071026U || hdr.version == 0x20080522U) {
            nwords = 2; /* _LINUX_CAPABILITY_VERSION_2 / _3 */
        }
        if (nwords > 0) {
            long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
            long my_tid = raw_syscall(U_NR_gettid, 0, 0, 0, 0, 0, 0);
            int is_self = (hdr.pid == 0 || (long)hdr.pid == my_pid ||
                           (long)hdr.pid == my_tid ||
                           (g_state.init_pid > 1 && hdr.pid == 1 &&
                            my_pid == (long)g_state.init_pid)) ? 1 : 0;
            if (is_self) {
                uint64_t eff, prm, inh;
                sigsys_get_cur_caps(&eff, &prm, &inh);
                struct {
                    uint32_t effective;
                    uint32_t permitted;
                    uint32_t inheritable;
                } cap[2];
                cap[0].effective   = (uint32_t)(eff & 0xffffffffULL);
                cap[0].permitted   = (uint32_t)(prm & 0xffffffffULL);
                cap[0].inheritable = (uint32_t)(inh & 0xffffffffULL);
                cap[1].effective   = (uint32_t)(eff >> 32);
                cap[1].permitted   = (uint32_t)(prm >> 32);
                cap[1].inheritable = (uint32_t)(inh >> 32);
                u_memcpy((void *)(uintptr_t)data_ptr, cap,
                         (size_t)nwords * sizeof(cap[0]));
            }
        }
    }
    return ret;
}

static __attribute__((noinline)) long handle_capset(long hdr_ptr, long data_ptr) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
        !(g_state.virt_ns_mask & U_CLONE_NEWUSER)) {
        return raw_syscall(U_NR_capset, hdr_ptr, data_ptr, 0, 0, 0, 0);
    }
    if (hdr_ptr == 0) {
        return -U_EFAULT;
    }
    struct {
        uint32_t version;
        int32_t  pid;
    } hdr;
    u_memcpy(&hdr, (const void *)(uintptr_t)hdr_ptr, sizeof(hdr));
    int nwords = 0;
    if (hdr.version == 0x19980330U) {
        nwords = 1; /* _LINUX_CAPABILITY_VERSION_1 */
    } else if (hdr.version == 0x20071026U || hdr.version == 0x20080522U) {
        nwords = 2; /* _LINUX_CAPABILITY_VERSION_2 / _3 */
    }
    if (nwords == 0) {
        hdr.version = 0x20080522U;
        u_memcpy((void *)(uintptr_t)hdr_ptr, &hdr, sizeof(hdr));
        return -U_EINVAL;
    }
    if (data_ptr == 0) {
        return -U_EFAULT;
    }
    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    long my_tid = raw_syscall(U_NR_gettid, 0, 0, 0, 0, 0, 0);
    int is_self = (hdr.pid == 0 || (long)hdr.pid == my_pid ||
                   (long)hdr.pid == my_tid ||
                   (g_state.init_pid > 1 && hdr.pid == 1 &&
                    my_pid == (long)g_state.init_pid)) ? 1 : 0;
    if (!is_self) {
        return -U_EPERM;
    }

    struct {
        uint32_t effective;
        uint32_t permitted;
        uint32_t inheritable;
    } cap[2];
    u_memset(cap, 0, sizeof(cap));
    u_memcpy(cap, (const void *)(uintptr_t)data_ptr, (size_t)nwords * sizeof(cap[0]));

    uint64_t new_eff = (uint64_t)cap[0].effective   | ((uint64_t)cap[1].effective   << 32);
    uint64_t new_prm = (uint64_t)cap[0].permitted   | ((uint64_t)cap[1].permitted   << 32);
    uint64_t new_inh = (uint64_t)cap[0].inheritable | ((uint64_t)cap[1].inheritable << 32);

    uint64_t cur_eff, cur_prm, cur_inh;
    sigsys_get_cur_caps(&cur_eff, &cur_prm, &cur_inh);
    const uint64_t cur_bnd = g_state.virt_cap_bnd_custom
                             ? g_state.virt_cap_bnd : sigsys_default_cap_mask();

    /* Linux cap_capset() validation (before masking upper bits). */
    if ((new_inh & ~cur_inh) != 0ULL) {
        if ((cur_eff & (1ULL << 8 /* CAP_SETPCAP */)) == 0ULL &&
            (new_inh & ~(cur_inh | cur_prm)) != 0ULL) {
            return -U_EPERM;
        }
        if ((new_inh & ~(cur_inh | cur_bnd)) != 0ULL) {
            return -U_EPERM;
        }
    }
    if ((new_prm & ~cur_prm) != 0ULL) {
        return -U_EPERM;
    }
    if ((new_eff & ~new_prm) != 0ULL) {
        return -U_EPERM;
    }

    g_state.virt_cap_eff     = new_eff;
    g_state.virt_cap_prm     = new_prm;
    g_state.virt_cap_inh     = new_inh;
    g_state.virt_cap_amb    &= (new_prm & new_inh);
    g_state.virt_caps_custom = 1U;
    return 0;
}

static __attribute__((noinline)) long handle_prctl(
    long a0, long a1, long a2, long a3, long a4, long a5
) {
    if (a0 == 22L /* PR_SET_SECCOMP */) {
        return seccomp_chain_handle_prctl_set(a1, a2, sigsys_is_multithreaded());
    }
    if (a0 == 21L /* PR_GET_SECCOMP */) {
        return raw_syscall(U_NR_prctl, a0, a1, a2, a3, a4, a5);
    }
    if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
        (g_state.virt_ns_mask & U_CLONE_NEWUSER)) {
        if (a0 == 7L /* PR_GET_KEEPCAPS */) {
            return (long)g_state.virt_keepcaps;
        }
        if (a0 == 8L /* PR_SET_KEEPCAPS */) {
            if (a1 != 0L && a1 != 1L) {
                return -U_EINVAL;
            }
            g_state.virt_keepcaps = (uint8_t)a1;
            return 0;
        }
        if (a0 == 23L /* PR_CAPBSET_READ */) {
            long kr = raw_syscall(U_NR_prctl, a0, a1, 0, 0, 0, 0);
            if (kr < 0) {
                return kr; /* Preserve host kernel CAP_LAST_CAP -EINVAL boundary */
            }
            if (a1 < 0L || a1 >= 64L) {
                return -U_EINVAL;
            }
            uint64_t bnd = g_state.virt_cap_bnd_custom
                           ? g_state.virt_cap_bnd : sigsys_default_cap_mask();
            return ((bnd & (1ULL << (unsigned int)a1)) != 0ULL) ? 1L : 0L;
        }
        if (a0 == 24L /* PR_CAPBSET_DROP */) {
            if ((sigsys_cur_cap_eff() & (1ULL << 8 /* CAP_SETPCAP */)) == 0ULL) {
                return -U_EPERM;
            }
            long kr = raw_syscall(U_NR_prctl, 23L /* PR_CAPBSET_READ */, a1, 0, 0, 0, 0);
            if (kr < 0 || a1 < 0L || a1 >= 64L) {
                return -U_EINVAL;
            }
            uint64_t bnd = g_state.virt_cap_bnd_custom
                           ? g_state.virt_cap_bnd : sigsys_default_cap_mask();
            g_state.virt_cap_bnd        = bnd & ~(1ULL << (unsigned int)a1);
            g_state.virt_cap_bnd_custom = 1U;
            return 0L;
        }
    }
    if (a0 == 47L /* PR_CAP_AMBIENT */) {
        if (a3 != 0L || a4 != 0L) {
            return -U_EINVAL;
        }
        int has_virt_caps = ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
                             (g_state.virt_ns_mask & U_CLONE_NEWUSER)) ? 1 : 0;
        if (a1 == 4L /* PR_CAP_AMBIENT_CLEAR_ALL */) {
            if (a2 != 0L) {
                return -U_EINVAL;
            }
            if (has_virt_caps) {
                g_state.virt_cap_amb = 0ULL;
                return 0L;
            }
            return 0L;
        }
        if (a1 == 1L /* PR_CAP_AMBIENT_IS_SET */ ||
            a1 == 2L /* PR_CAP_AMBIENT_RAISE */  ||
            a1 == 3L /* PR_CAP_AMBIENT_LOWER */) {
            if (a2 < 0L || (uint64_t)a2 > (uint64_t)sigsys_host_last_cap()) {
                return -U_EINVAL;
            }
            uint64_t bit = 1ULL << (unsigned int)a2;
            if (has_virt_caps) {
                if (a1 == 1L /* PR_CAP_AMBIENT_IS_SET */) {
                    return ((g_state.virt_cap_amb & bit) != 0ULL) ? 1L : 0L;
                }
                if (a1 == 3L /* PR_CAP_AMBIENT_LOWER */) {
                    g_state.virt_cap_amb &= ~bit;
                    return 0L;
                }
                /* PR_CAP_AMBIENT_RAISE: requires capability in both P(prm) and P(inh). */
                uint64_t ce, cp, ci;
                sigsys_get_cur_caps(&ce, &cp, &ci);
                if (((cp & ci) & bit) == 0ULL) {
                    return -U_EPERM;
                }
                g_state.virt_cap_amb |= bit;
                return 0L;
            }
            if (a1 == 1L || a1 == 3L) {
                return 0L;
            }
        } else {
            return -U_EINVAL;
        }
    }
    long ret = raw_syscall(U_NR_prctl, a0, a1, a2, a3, a4, a5);
    if (ret == 0 && a0 == 38L /* PR_SET_NO_NEW_PRIVS */ && a1 == 1L) {
        g_state.virt_no_new_privs = 1U;
    }
    return ret;
}

static __attribute__((noinline)) void sigsys_caps_on_uid_change(
    uint32_t old_ruid,
    uint32_t old_euid,
    uint32_t old_suid
) {
    uint64_t cur_eff, cur_prm, cur_inh;
    if (g_state.virt_caps_custom) {
        cur_eff = g_state.virt_cap_eff;
        cur_prm = g_state.virt_cap_prm;
        cur_inh = g_state.virt_cap_inh;
    } else {
        uint64_t def_caps = g_state.virt_cap_bnd_custom
                            ? g_state.virt_cap_bnd : sigsys_default_cap_mask();
        cur_eff = (old_euid == 0U) ? def_caps : 0ULL;
        cur_prm = (old_ruid == 0U || old_euid == 0U || old_suid == 0U)
                  ? def_caps : 0ULL;
        cur_inh = 0ULL;
    }

    int had_root = (old_ruid == 0U || old_euid == 0U || old_suid == 0U) ? 1 : 0;
    int has_root = (g_state.virt_uid == 0U || g_state.virt_euid == 0U ||
                    g_state.virt_suid == 0U) ? 1 : 0;

    if (had_root && !has_root) {
        if (!g_state.virt_keepcaps) {
            cur_prm = 0ULL;
        }
        cur_eff = 0ULL;
        g_state.virt_cap_eff     = cur_eff;
        g_state.virt_cap_prm     = cur_prm;
        g_state.virt_cap_inh     = cur_inh;
        g_state.virt_cap_amb    &= (cur_prm & cur_inh);
        g_state.virt_caps_custom = 1U;
    } else if (old_euid == 0U && g_state.virt_euid != 0U) {
        g_state.virt_cap_eff     = 0ULL;
        g_state.virt_cap_prm     = cur_prm;
        g_state.virt_cap_inh     = cur_inh;
        g_state.virt_cap_amb    &= (cur_prm & cur_inh);
        g_state.virt_caps_custom = 1U;
    } else if (old_euid != 0U && g_state.virt_euid == 0U) {
        g_state.virt_cap_eff     = cur_prm;
        g_state.virt_cap_prm     = cur_prm;
        g_state.virt_cap_inh     = cur_inh;
        g_state.virt_cap_amb    &= (cur_prm & cur_inh);
        g_state.virt_caps_custom = 1U;
    }

    if (old_euid == 0U && g_state.virt_euid != 0U) {
        g_cred_drop_tick     = sigsys_stat_clock_ticks();
        g_cred_drop_has_mark = 1U;
    }
}

static __attribute__((noinline)) int sigsys_is_posix_acl_xattr(long name_ptr) {
    if (name_ptr == 0L) {
        return 0;
    }
    const char *name = (const char *)(uintptr_t)name_ptr;
    return (u_strcmp(name, "system.posix_acl_access") == 0 ||
            u_strcmp(name, "system.posix_acl_default") == 0) ? 1 : 0;
}

typedef struct {
    void  *iov_base;
    size_t iov_len;
} u_iovec_t;

static __attribute__((noinline)) long handle_unshare(unsigned long flags) {
    unsigned long new_ns = flags & U_CLONE_NEW_ALL;
    if (new_ns == 0UL) {
        long r = raw_syscall(U_NR_unshare, (long)flags, 0, 0, 0, 0, 0);
        if (r == 0 && (flags & U_CLONE_FS)) {
            vfs_cache_disable_cwd();
        }
        return r;
    }
    const unsigned long known = U_CLONE_NEW_ALL | U_CLONE_FS | U_CLONE_FILES |
                                U_CLONE_SYSVSEM | U_CLONE_THREAD | U_CLONE_SIGHAND | U_CLONE_VM;
    if ((flags & ~known) != 0UL) {
        return -U_EINVAL;
    }
    if ((flags & (U_CLONE_THREAD | U_CLONE_SIGHAND | U_CLONE_VM)) != 0UL) {
        return -U_EINVAL;
    }
    int has_priv = ((new_ns & U_CLONE_NEWUSER) != 0UL) ||
                   ((sigsys_cur_cap_eff() & (1ULL << 21 /* CAP_SYS_ADMIN */)) != 0ULL);
    if (!has_priv) {
        return -U_EPERM;
    }
    unsigned long kflags = flags & ~U_CLONE_NEW_ALL;
    if (kflags != 0UL) {
        long kr = raw_syscall(U_NR_unshare, (long)kflags, 0, 0, 0, 0, 0);
        if (kr < 0) {
            return kr;
        }
        if (kflags & U_CLONE_FS) {
            vfs_cache_disable_cwd();
        }
    }
    sigsys_apply_virt_ns(new_ns, 0);
    return 0;
}

static __attribute__((noinline)) long handle_setns(long fd, long nstype) {
    if (fd < 0 || sigsys_is_internal_fd((int)fd)) {
        return -U_EBADF;
    }
    if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) && vproc_has_active_cg_dirs()) {
        long vr = vproc_try_setns((int)fd, (int)nstype);
        if (vr != -U_ENOENT) {
            return vr;
        }
    }
    return raw_syscall(U_NR_setns, fd, nstype, 0, 0, 0, 0);
}

static __attribute__((noinline)) long handle_chroot(const char *path) {
    if (!path) {
        return -U_EFAULT;
    }
    if ((sigsys_cur_cap_eff() & (1ULL << 18 /* CAP_SYS_CHROOT */)) == 0ULL) {
        return -U_EPERM;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    long ret = vfs_resolve_at(U_AT_FDCWD, path, VFS_FOLLOW_FINAL,
                              sc->path_a, sizeof(sc->path_a),
                              sc->path_b, sizeof(sc->path_b));
    if (ret == 0) {
        long sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD,
                              (long)(uintptr_t)sc->path_a,
                              (long)(uintptr_t)sc->misc, 0, 0, 0);
        if (sr < 0 && (g_state.cfg.flags & ULEXEC_FLAG_VPROC)) {
            long vr = vproc_try_stat(sc->path_b, sc->misc);
            if (vr == 0) {
                sr = 0;
            }
        }
        if (sr < 0) {
            ret = sr;
        } else {
            uint32_t mode = *(const uint32_t *)(sc->misc + U_STAT_MODE_OFFSET);
            if ((mode & U_S_IFMT) != U_S_IFDIR) {
                ret = -U_ENOTDIR;
            } else {
                size_t vlen = u_strlen(sc->path_b);
                while (vlen > 1U && sc->path_b[vlen - 1U] == '/') {
                    vlen--;
                }
                sc->path_b[vlen] = '\0';
                if (vlen <= 1U && sc->path_b[0] == '/') {
                    g_state.virt_chroot_active    = 0U;
                    g_state.virt_chroot_is_fdinfo = 0U;
                    g_state.virt_chroot_vpath[0]  = '\0';
                    g_state.virt_chroot_len       = 0U;
                } else if (vlen < sizeof(g_state.virt_chroot_vpath)) {
                    u_memcpy(g_state.virt_chroot_vpath, sc->path_b, vlen + 1U);
                    g_state.virt_chroot_len       = vlen;
                    g_state.virt_chroot_active    = 1U;
                    g_state.virt_chroot_is_fdinfo =
                        (uint8_t)(vfs_is_fdinfo_vpath(sc->path_b, vlen, NULL) ? 1U : 0U);
                } else {
                    ret = -U_ENAMETOOLONG;
                }
                if (ret == 0) {
                    vfs_cache_invalidate_paths(1, 1);
                    vfs_cache_invalidate_cwd();
                }
            }
        }
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long handle_acl_fsetxattr_check(
    int fd, ulexec_scratch_t *sc
) {
    if (sigsys_is_internal_fd(fd)) {
        return -U_EBADF;
    }
    long fl = raw_syscall(U_NR_fcntl, (long)fd, U_F_GETFL, 0, 0, 0, 0);
    if (fl < 0) {
        return fl;
    }
    if ((fl & U_O_PATH) != 0L) {
        return -U_EBADF;
    }
    if (is_fd_on_ro_mount(fd, sc)) {
        return -U_EROFS;
    }
    return -U_EOPNOTSUPP;
}

static __attribute__((noinline)) long handle_acl_setxattr_path_check(
    const char *host_path, const char *vpath, int nofollow
) {
    struct u_stat st;
    long sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD, (long)(uintptr_t)host_path,
                          (long)(uintptr_t)&st,
                          nofollow ? (long)U_AT_SYMLINK_NOFOLLOW : 0L, 0, 0);
    if (sr < 0) {
        return sr;
    }
    if (is_ro_target(vpath, host_path)) {
        return -U_EROFS;
    }
    return -U_EOPNOTSUPP;
}

static __attribute__((noinline)) long handle_vproc_dev_full_write_alt(
    long nr, long a0, long a1, long a2, long a3, long a4, long a5
) {
    int fd = (int)a0;
    /* Fast pass-through for all non-tracked FDs (including stdout/pipes/files):
     * never touch untrusted user pointers before confirming fd is tracked. */
    if (!vproc_has_active_cg_dirs() || !vproc_is_write_intercept_fd(fd)) {
        return raw_syscall(nr, a0, a1, a2, a3, a4, a5);
    }

    if (!vproc_is_dev_full_fd(fd)) {
        if (nr == U_NR_pwrite64) {
            long vr = vproc_try_write(fd, a1, a2);
            if (vr != -U_ENOENT) {
                return vr;
            }
        } else if (nr == U_NR_writev || nr == U_NR_pwritev || nr == U_NR_pwritev2) {
            if (a2 < 0 || a2 > 1024) {
                return -U_EINVAL;
            }
            if (a2 == 0) {
                return 0;
            }
            if (a1 == 0) {
                return -U_EFAULT;
            }
            int pfd[2] = { -1, -1 };
            long pr = raw_syscall(U_NR_pipe2, (long)(uintptr_t)pfd,
                                  U_O_CLOEXEC | U_O_NONBLOCK, 0, 0, 0, 0);
            if (pr < 0) {
                return pr;
            }
            char flat[512];
            size_t pos = 0U;
            long err = 0;
            for (long off_i = 0; off_i < a2 && err == 0; off_i += 16) {
                long batch = a2 - off_i;
                if (batch > 16) batch = 16;
                u_iovec_t iovs[16];
                uintptr_t iov_src = (uintptr_t)a1 + (uintptr_t)off_i * sizeof(u_iovec_t);
                if (iov_src < (uintptr_t)a1 ||
                    u_safe_copy_from_user_pipe(pfd, iovs, iov_src,
                                               (size_t)batch * sizeof(u_iovec_t)) < 0) {
                    err = -U_EFAULT;
                    break;
                }
                for (long ii = 0; ii < batch; ii++) {
                    if (iovs[ii].iov_len > 0U) {
                        if (iovs[ii].iov_base == NULL) {
                            err = -U_EFAULT;
                            break;
                        }
                        size_t cp = iovs[ii].iov_len;
                        if (cp > sizeof(flat) - pos) {
                            cp = sizeof(flat) - pos;
                        }
                        if (cp > 0U) {
                            if (u_safe_copy_from_user_pipe(pfd, flat + pos,
                                                           (uintptr_t)iovs[ii].iov_base, cp) < 0) {
                                err = -U_EFAULT;
                                break;
                            }
                            pos += cp;
                        } else {
                            uint8_t chk = 0;
                            if (u_safe_copy_from_user_pipe(pfd, &chk,
                                                           (uintptr_t)iovs[ii].iov_base, 1U) < 0) {
                                err = -U_EFAULT;
                                break;
                            }
                        }
                    }
                }
            }
            raw_syscall(U_NR_close, (long)pfd[0], 0, 0, 0, 0, 0);
            raw_syscall(U_NR_close, (long)pfd[1], 0, 0, 0, 0, 0);
            if (err < 0) {
                return err;
            }
            long vr = vproc_try_write(fd, (long)(uintptr_t)flat, (long)pos);
            if (vr != -U_ENOENT) {
                return vr;
            }
        }
        return raw_syscall(nr, a0, a1, a2, a3, a4, a5);
    }

    uint8_t probe_byte = 0;
    long probe = vproc_try_write(fd, (long)(uintptr_t)&probe_byte, 1L);
    if (probe == -U_ENOENT) {
        return raw_syscall(nr, a0, a1, a2, a3, a4, a5);
    }
    if (probe != -U_ENOSPC) {
        return probe;
    }
    if (nr == U_NR_pwrite64) {
#if defined(__arm__)
        if ((int32_t)a5 < 0) {
            return -U_EINVAL;
        }
#else
        if (a3 < 0) {
            return -U_EINVAL;
        }
#endif
        if (a2 == 0) {
            return 0;
        }
        uint8_t chk = 0;
        if (u_safe_copy_from_user(&chk, (uintptr_t)a1, 1U) < 0) {
            return -U_EFAULT;
        }
        return -U_ENOSPC;
    }
    if (nr == U_NR_pwritev) {
#if defined(__arm__)
        if ((int32_t)a4 < 0) {
            return -U_EINVAL;
        }
#else
        if (a3 < 0) {
            return -U_EINVAL;
        }
#endif
    } else if (nr == U_NR_pwritev2) {
#if defined(__arm__)
        uint64_t uoff = ((uint64_t)(uint32_t)a4 << 32) | (uint64_t)(uint32_t)a3;
        if ((int64_t)uoff < -1) {
            return -U_EINVAL;
        }
#else
        if (a3 < -1) {
            return -U_EINVAL;
        }
#endif
    }
    if (a2 < 0 || a2 > 1024) {
        return -U_EINVAL;
    }
    if (a2 == 0) {
        return 0;
    }
    if (a1 == 0) {
        return -U_EFAULT;
    }
    int pfd[2] = { -1, -1 };
    long pr = raw_syscall(U_NR_pipe2, (long)(uintptr_t)pfd,
                          U_O_CLOEXEC | U_O_NONBLOCK, 0, 0, 0, 0);
    if (pr < 0) {
        return pr;
    }
    int has_nonzero = 0;
    long err = 0;
    size_t total_len = 0U;
    for (long off_i = 0; off_i < a2 && err == 0; off_i += 16) {
        long batch = a2 - off_i;
        if (batch > 16) batch = 16;
        u_iovec_t iovs[16];
        uintptr_t iov_src = (uintptr_t)a1 + (uintptr_t)off_i * sizeof(u_iovec_t);
        if (iov_src < (uintptr_t)a1 ||
            u_safe_copy_from_user_pipe(pfd, iovs, iov_src,
                                       (size_t)batch * sizeof(u_iovec_t)) < 0) {
            err = -U_EFAULT;
            break;
        }
        for (long ii = 0; ii < batch; ii++) {
            if (iovs[ii].iov_len > (size_t)__LONG_MAX__ - total_len) {
                err = -U_EINVAL;
                break;
            }
            total_len += iovs[ii].iov_len;
            if (iovs[ii].iov_len > 0U) {
                uint8_t chk = 0;
                if (u_safe_copy_from_user_pipe(pfd, &chk,
                                               (uintptr_t)iovs[ii].iov_base, 1U) < 0) {
                    err = -U_EFAULT;
                    break;
                }
                has_nonzero = 1;
            }
        }
    }
    raw_syscall(U_NR_close, (long)pfd[0], 0, 0, 0, 0, 0);
    raw_syscall(U_NR_close, (long)pfd[1], 0, 0, 0, 0, 0);
    if (err < 0) {
        return err;
    }
    return has_nonzero ? -U_ENOSPC : 0;
}

static __attribute__((noinline)) long handle_ftruncate(
    long nr, long a0, long a1, long a2, long a3, long a4, long a5
) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    long ret;
    if (is_fd_on_ro_mount((int)a0, sc)) {
        ret = -U_EROFS;
    } else if (vfs_overlay_active() && vfs_overlay_fd_is_lower((int)a0)) {
        ret = -U_EROFS;
    } else {
        int fake_root = (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ? 1 : 0;
        int has_fsetid = (fake_root &&
                          (sigsys_cur_cap_eff() & (1ULL << 4 /* CAP_FSETID */)) != 0ULL)
                         ? 1 : 0;
        uint32_t pre_suid = 0U;
        struct u_stat st;
        int have_pre = 0;
        if (has_fsetid &&
            raw_syscall(U_NR_fstat, a0, (long)(uintptr_t)&st, 0, 0, 0, 0) == 0 &&
            (st.st_mode & U_S_IFMT) == U_S_IFREG) {
            pre_suid = st.st_mode & 06000U;
            have_pre = 1;
        }
        ret = raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        if (ret == 0 && fake_root) {
            if (has_fsetid) {
                if (have_pre && pre_suid != 0U) {
                    sigsys_vown_apply_write_suid(st.st_dev, st.st_ino, st.st_mode, pre_suid, NULL, (int)a0);
                }
            } else if (vown_has_entries() &&
                       raw_syscall(U_NR_fstat, a0, (long)(uintptr_t)&st, 0, 0, 0, 0) == 0) {
                sigsys_vown_apply_write_suid(st.st_dev, st.st_ino, st.st_mode, 0U, NULL, (int)a0);
            }
        }
    }
    if (sc) {
        ulexec_release_scratch(sc);
    }
    return ret;
}

/* Fake-root (uid=0) temporary parent-directory 0555/0000 unlock & restore helpers. */
static __attribute__((noinline)) int sigsys_fakeroot_parent_unlock(
    const char *host_path,
    char       *out_pdir,
    size_t      out_cap,
    uint32_t   *out_orig_mode
) {
    if (!sigsys_has_dac_override() || !host_path || host_path[0] != '/' ||
        !out_pdir || out_cap < 4U || !out_orig_mode) {
        return 0;
    }
    size_t len = u_strlen(host_path);
    while (len > 1U && host_path[len - 1U] == '/') {
        len--;
    }
    size_t slash = len;
    while (slash > 0U && host_path[slash - 1U] != '/') {
        slash--;
    }
    if (slash <= 1U) {
        out_pdir[0] = '/';
        out_pdir[1] = '\0';
    } else {
        size_t plen = slash - 1U;
        if (plen >= out_cap) {
            return 0;
        }
        u_memcpy(out_pdir, host_path, plen);
        out_pdir[plen] = '\0';
    }
    if (vfs_is_overlay_lower_host_path(out_pdir)) {
        return 0;
    }
    int p_dfd;
    const char *p_rel;
    vfs_cache_host_rel(out_pdir, &p_dfd, &p_rel);
    struct u_stat st;
    if (raw_syscall(U_NR_newfstatat, (long)p_dfd, (long)(uintptr_t)p_rel,
                    (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) < 0) {
        return 0;
    }
    if ((st.st_mode & U_S_IFMT) != U_S_IFDIR) {
        return 0;
    }
    long host_euid = raw_syscall(U_NR_geteuid, 0, 0, 0, 0, 0, 0);
    if (host_euid < 0 || st.st_uid != (uint32_t)host_euid) {
        return 0;
    }
    uint32_t orig_perm = st.st_mode & 07777U;
    uint32_t tmp_perm  = orig_perm | 0700U;
    if (tmp_perm == orig_perm) {
        return 0;
    }
    if (raw_syscall(U_NR_fchmodat, (long)p_dfd, (long)(uintptr_t)p_rel,
                    (long)tmp_perm, 0, 0, 0) < 0) {
        return 0;
    }
    *out_orig_mode = orig_perm;
    return 1;
}

static __attribute__((noinline)) void sigsys_fakeroot_parent_restore(
    const char *pdir,
    uint32_t    orig_mode
) {
    int p_dfd;
    const char *p_rel;
    vfs_cache_host_rel(pdir, &p_dfd, &p_rel);
    raw_syscall(U_NR_fchmodat, (long)p_dfd, (long)(uintptr_t)p_rel,
                (long)orig_mode, 0, 0, 0);
}

/* Fake-root (uid=0) DAC fallback for opening own 0000/0444 files/dirs or creating in 0555 dirs. */
static __attribute__((noinline)) long sigsys_fakeroot_openat_retry(
    const char *host_path,
    long        oflags_arg,
    long        mode_arg
) {
    if (!sigsys_has_dac_override()) {
        return -U_EACCES;
    }
    int oflags = (int)oflags_arg;
    char pdir[512];
    uint32_t p_orig = 0U;
    int p_unlocked = sigsys_fakeroot_parent_unlock(host_path, pdir, sizeof(pdir), &p_orig);

    int h_dfd;
    const char *h_rel;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);

    long fd = -U_EACCES;
    if (p_unlocked) {
        /* Retry immediately with unlocked parent (handles O_CREAT in 0555 dir & 0000 parent traversal). */
        fd = raw_syscall(U_NR_openat, (long)h_dfd, (long)(uintptr_t)h_rel,
                         oflags_arg, mode_arg, 0, 0);
        if (fd != -U_EACCES) {
            sigsys_fakeroot_parent_restore(pdir, p_orig);
            return fd;
        }
    }

    struct u_stat st;
    if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                    (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) < 0) {
        if (p_unlocked) sigsys_fakeroot_parent_restore(pdir, p_orig);
        return -U_EACCES;
    }
    uint32_t ftype = st.st_mode & U_S_IFMT;
    if (ftype != U_S_IFREG && ftype != U_S_IFDIR) {
        if (p_unlocked) sigsys_fakeroot_parent_restore(pdir, p_orig);
        return -U_EACCES;
    }
    long host_euid = raw_syscall(U_NR_geteuid, 0, 0, 0, 0, 0, 0);
    if (host_euid < 0 || st.st_uid != (uint32_t)host_euid) {
        if (p_unlocked) sigsys_fakeroot_parent_restore(pdir, p_orig);
        return -U_EACCES;
    }

    if (oflags & U_O_PATH) {
        if (p_unlocked) sigsys_fakeroot_parent_restore(pdir, p_orig);
        return -U_EACCES;
    }
    int accmode = oflags & 3;
    int need_r = (accmode == U_O_RDONLY || accmode == U_O_RDWR) ? 1 : 0;
    int need_w = (accmode == U_O_WRONLY || accmode == U_O_RDWR ||
                  (oflags & (U_O_TRUNC | U_O_APPEND))) ? 1 : 0;

    uint32_t orig_perm = st.st_mode & 07777U;
    uint32_t tmp_perm;
    if (ftype == U_S_IFDIR) {
        tmp_perm = orig_perm | 0500U;
    } else {
        tmp_perm = orig_perm | (need_r ? 0400U : 0U) | (need_w ? 0200U : 0U);
    }
    if (tmp_perm == orig_perm) {
        if (p_unlocked) sigsys_fakeroot_parent_restore(pdir, p_orig);
        return -U_EACCES;
    }

    if (raw_syscall(U_NR_fchmodat, (long)h_dfd, (long)(uintptr_t)h_rel,
                    (long)tmp_perm, 0, 0, 0) < 0) {
        if (p_unlocked) sigsys_fakeroot_parent_restore(pdir, p_orig);
        return -U_EACCES;
    }

    fd = raw_syscall(U_NR_openat, (long)h_dfd, (long)(uintptr_t)h_rel,
                     oflags_arg, mode_arg, 0, 0);

    if (fd >= 0 && !(oflags & U_O_PATH)) {
        uint32_t restore_perm = ((oflags & U_O_TRUNC) != 0 &&
                                 (sigsys_cur_cap_eff() & (1ULL << 4 /* CAP_FSETID */)) == 0ULL)
                                ? (orig_perm & ~06000U) : orig_perm;
        if (raw_syscall(U_NR_fchmod, fd, (long)restore_perm, 0, 0, 0, 0) < 0) {
            raw_syscall(U_NR_fchmodat, (long)h_dfd, (long)(uintptr_t)h_rel,
                        (long)restore_perm, 0, 0, 0);
        }
    } else {
        raw_syscall(U_NR_fchmodat, (long)h_dfd, (long)(uintptr_t)h_rel,
                    (long)orig_perm, 0, 0, 0);
    }

    if (p_unlocked) {
        sigsys_fakeroot_parent_restore(pdir, p_orig);
    }
    return fd;
}

static __attribute__((noinline)) long sigsys_fakeroot_mkdir_retry(const char *host_path, long mode) {
    char pdir[512];
    uint32_t p_orig = 0U;
    if (!sigsys_fakeroot_parent_unlock(host_path, pdir, sizeof(pdir), &p_orig)) {
        return -U_EACCES;
    }
    long r = raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)host_path, mode, 0, 0, 0);
    sigsys_fakeroot_parent_restore(pdir, p_orig);
    return r;
}

static __attribute__((noinline)) long sigsys_fakeroot_mknod_retry(const char *host_path, long mode, long dev) {
    char pdir[512];
    uint32_t p_orig = 0U;
    if (!sigsys_fakeroot_parent_unlock(host_path, pdir, sizeof(pdir), &p_orig)) {
        return -U_EACCES;
    }
    long r = handle_mknodat_host(host_path, mode, dev);
    sigsys_fakeroot_parent_restore(pdir, p_orig);
    return r;
}

static __attribute__((noinline)) long sigsys_fakeroot_symlink_retry(long target, const char *host_path) {
    char pdir[512];
    uint32_t p_orig = 0U;
    if (!sigsys_fakeroot_parent_unlock(host_path, pdir, sizeof(pdir), &p_orig)) {
        return -U_EACCES;
    }
    long r = raw_syscall(U_NR_symlinkat, target, U_AT_FDCWD, (long)(uintptr_t)host_path, 0, 0, 0);
    sigsys_fakeroot_parent_restore(pdir, p_orig);
    return r;
}

static __attribute__((noinline)) long sigsys_fakeroot_unlink_retry(const char *host_path, long uflags) {
    char pdir[512];
    uint32_t p_orig = 0U;
    if (!sigsys_fakeroot_parent_unlock(host_path, pdir, sizeof(pdir), &p_orig)) {
        return -U_EACCES;
    }
    long r = raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)host_path, uflags, 0, 0, 0);
    sigsys_fakeroot_parent_restore(pdir, p_orig);
    return r;
}

static __attribute__((noinline)) long sigsys_fakeroot_rename_retry(
    long nr, const char *old_host, const char *new_host, long rflags
) {
    char pdir_a[512];
    char pdir_b[512];
    uint32_t orig_a = 0U, orig_b = 0U;
    int unl_a = sigsys_fakeroot_parent_unlock(old_host, pdir_a, sizeof(pdir_a), &orig_a);
    int unl_b = sigsys_fakeroot_parent_unlock(new_host, pdir_b, sizeof(pdir_b), &orig_b);
    if (!unl_a && !unl_b) {
        return -U_EACCES;
    }
    long r;
    if (nr == U_NR_renameat2) {
        r = raw_syscall(U_NR_renameat2, U_AT_FDCWD, (long)(uintptr_t)old_host,
                        U_AT_FDCWD, (long)(uintptr_t)new_host, rflags, 0);
    } else {
        r = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)old_host,
                        U_AT_FDCWD, (long)(uintptr_t)new_host, 0, 0);
    }
    if (unl_b) sigsys_fakeroot_parent_restore(pdir_b, orig_b);
    if (unl_a) sigsys_fakeroot_parent_restore(pdir_a, orig_a);
    return r;
}

static __attribute__((noinline)) long sigsys_fakeroot_truncate_retry(
    long nr, const char *host_path, long a1, long a2, long a3
) {
    if (!sigsys_has_dac_override()) {
        return -U_EACCES;
    }
    int h_dfd;
    const char *h_rel;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
    struct u_stat st;
    if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                    (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) < 0) {
        return -U_EACCES;
    }
    if ((st.st_mode & U_S_IFMT) != U_S_IFREG) {
        return -U_EACCES;
    }
    long host_euid = raw_syscall(U_NR_geteuid, 0, 0, 0, 0, 0, 0);
    if (host_euid < 0 || st.st_uid != (uint32_t)host_euid) {
        return -U_EACCES;
    }
    uint32_t orig_perm = st.st_mode & 07777U;
    uint32_t tmp_perm  = orig_perm | 0200U;
    if (tmp_perm == orig_perm) {
        return -U_EACCES;
    }
    if (raw_syscall(U_NR_fchmodat, (long)h_dfd, (long)(uintptr_t)h_rel,
                    (long)tmp_perm, 0, 0, 0) < 0) {
        return -U_EACCES;
    }
    long r;
#if defined(__arm__)
    if (nr == U_NR_truncate64) {
        r = raw_syscall(U_NR_truncate64, (long)(uintptr_t)host_path, a1, a2, a3, 0, 0);
    } else
#endif
    {
        (void)a2;
        (void)a3;
        r = raw_syscall(nr, (long)(uintptr_t)host_path, a1, 0, 0, 0, 0);
    }
    uint32_t restore_perm = (r == 0 &&
                             (sigsys_cur_cap_eff() & (1ULL << 4 /* CAP_FSETID */)) == 0ULL)
                            ? (orig_perm & ~06000U) : orig_perm;
    raw_syscall(U_NR_fchmodat, (long)h_dfd, (long)(uintptr_t)h_rel,
                (long)restore_perm, 0, 0, 0);
    return r;
}

static uint32_t sigsys_vown_probe_suid_path(const char *host_path) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
        (sigsys_cur_cap_eff() & (1ULL << 4 /* CAP_FSETID */)) == 0ULL) {
        return 0U;
    }
    int h_dfd;
    const char *h_rel;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
    struct u_stat st;
    if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                    (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0 &&
        (st.st_mode & U_S_IFMT) == U_S_IFREG) {
        return st.st_mode & 06000U;
    }
    return 0U;
}

static void sigsys_vown_finish_truncate_path(const char *host_path, uint32_t pre_suid) {
    if (!(g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT)) {
        return;
    }
    int has_fsetid = ((sigsys_cur_cap_eff() & (1ULL << 4 /* CAP_FSETID */)) != 0ULL) ? 1 : 0;
    if (has_fsetid && pre_suid == 0U) {
        return;
    }
    if (!has_fsetid && !vown_has_entries()) {
        return;
    }
    int h_dfd;
    const char *h_rel;
    vfs_cache_host_rel(host_path, &h_dfd, &h_rel);
    struct u_stat st;
    if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                    (long)(uintptr_t)&st, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
        sigsys_vown_apply_write_suid(st.st_dev, st.st_ino, st.st_mode, pre_suid, host_path, -1);
    }
}

static __attribute__((noinline)) long handle_path_truncate(
    long nr, const char *orig_path, long a1, long a2, long a3
) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    long ret = vfs_resolve_at(U_AT_FDCWD, orig_path, VFS_FOLLOW_FINAL,
                              sc->path_a, sizeof(sc->path_a),
                              sc->path_b, sizeof(sc->path_b));
    if (ret == 0) {
        if (is_ro_target(sc->path_b, sc->path_a)) {
            ret = -U_EROFS;
        } else {
            size_t hlen = u_strlen(sc->path_a);
            int has_trailing_slash = (hlen > 1U && sc->path_a[hlen - 1U] == '/') ? 1 : 0;
            size_t olen = orig_path ? u_strlen(orig_path) : 0U;
            if (olen > 1U && orig_path[olen - 1U] == '/') {
                has_trailing_slash = 1;
            }
#if defined(__arm__)
            if (nr == U_NR_truncate64) {
                if (has_trailing_slash) {
                    ret = raw_syscall(U_NR_truncate64, (long)(uintptr_t)sc->path_a,
                                      a1, a2, a3, 0, 0);
                } else if ((int32_t)a3 < 0) {
                    ret = -U_EINVAL;
                } else if ((ret = sigsys_nonroot_check_target_dac(sc->path_b, sc->path_a, 1, 2)) == 0) {
                    uint32_t pre_suid = sigsys_vown_probe_suid_path(sc->path_a);
                    int cu = vfs_overlay_copy_up_if_lower(sc->path_b,
                                                          (a2 == 0 && a3 == 0) ? 1 : 0,
                                                          sc->path_a, sizeof(sc->path_a));
                    ret = (cu < 0) ? cu : raw_syscall(U_NR_truncate64, (long)(uintptr_t)sc->path_a,
                                                      a1, a2, a3, 0, 0);
                    if (ret == -U_EACCES && sigsys_has_dac_override()) {
                        ret = sigsys_fakeroot_truncate_retry(U_NR_truncate64, sc->path_a, a1, a2, a3);
                    }
                    if (ret == 0) {
                        sigsys_vown_finish_truncate_path(sc->path_a, pre_suid);
                    }
                }
                ulexec_release_scratch(sc);
                return ret;
            }
#endif
            (void)a2;
            (void)a3;
            if (has_trailing_slash) {
                ret = raw_syscall(nr, (long)(uintptr_t)sc->path_a, a1, 0, 0, 0, 0);
            } else if ((int64_t)a1 < 0) {
                ret = -U_EINVAL;
            } else if ((ret = sigsys_nonroot_check_target_dac(sc->path_b, sc->path_a, 1, 2)) == 0) {
                uint32_t pre_suid = sigsys_vown_probe_suid_path(sc->path_a);
                int cu = vfs_overlay_copy_up_if_lower(sc->path_b, (a1 == 0) ? 1 : 0,
                                                      sc->path_a, sizeof(sc->path_a));
                ret = (cu < 0) ? cu : raw_syscall(nr, (long)(uintptr_t)sc->path_a,
                                                  a1, 0, 0, 0, 0);
                if (ret == -U_EACCES && sigsys_has_dac_override()) {
                    ret = sigsys_fakeroot_truncate_retry(nr, sc->path_a, a1, 0, 0);
                }
                if (ret == 0) {
                    sigsys_vown_finish_truncate_path(sc->path_a, pre_suid);
                }
            }
        }
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long handle_rename_common(
    int          olddirfd,
    const char  *oldpath,
    int          newdirfd,
    const char  *newpath,
    unsigned int rflags
) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    long ret = vfs_resolve_at(olddirfd, oldpath,
                              VFS_NOFOLLOW_PARENT, sc->path_a, sizeof(sc->path_a),
                              sc->misc, sizeof(sc->misc));
    if (ret == 0 && is_ro_target(sc->misc, sc->path_a)) {
        ret = -U_EROFS;
    }
    if (ret == 0) {
        ret = vfs_resolve_at(newdirfd, newpath,
                             VFS_NOFOLLOW_PARENT, sc->path_b, sizeof(sc->path_b),
                             sc->path_c, sizeof(sc->path_c));
        if (ret == 0 && is_ro_target(sc->path_c, sc->path_b)) {
            ret = -U_EROFS;
        }
    }
    if (ret == 0 && (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
        g_state.virt_euid != 0U) {
        int h_dfd;
        const char *h_rel;
        vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
        struct u_stat st_old;
        if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                        (long)(uintptr_t)&st_old, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
            int p1 = sigsys_nonroot_check_parent_dac_path(sc->misc, sc->path_a, 3);
            if (p1 < 0) {
                ret = p1;
            } else {
                int p2 = sigsys_nonroot_check_parent_dac_path(sc->path_c, sc->path_b, 3);
                if (p2 < 0) {
                    ret = p2;
                }
            }
        }
    }
    if (ret == 0) {
        int s1 = sigsys_nonroot_check_sticky(sc->path_a);
        if (s1 < 0) {
            ret = s1;
        }
    }
    if (ret == 0) {
        int s2 = sigsys_nonroot_check_sticky(sc->path_b);
        if (s2 < 0) {
            ret = s2;
        }
    }
    if (ret == 0) {
        int is_exchange = (rflags & U_RENAME_EXCHANGE) ? 1 : 0;
        if (!is_exchange && !(rflags & U_RENAME_NOREPLACE) &&
            u_strcmp(sc->path_a, sc->path_b) != 0 &&
            vfs_uphl_same_backing(sc->path_a, sc->path_b)) {
            /* POSIX: rename(a, b) when a and b are hardlinks to same inode is a no-op. */
            ulexec_release_scratch(sc);
            return 0;
        }
        uint64_t l2s_dev = 0ULL, l2s_ino = 0ULL;
        uint64_t vown_dev = 0ULL, vown_ino = 0ULL;
        char dst_uphl_backing[512];
        int dst_had_uphl = 0;
        if (!is_exchange && u_strcmp(sc->path_a, sc->path_b) != 0) {
            sigsys_vown_pre_unlink(sc->path_b, &vown_dev, &vown_ino);
            vfs_l2s_pre_unlink(sc->path_b, &l2s_dev, &l2s_ino);
            dst_had_uphl = vfs_uphl_pre_unlink(sc->path_b, dst_uphl_backing,
                                               sizeof(dst_uphl_backing));
        }
        long vmnt_rret = 0;
        if (vmnt_has_overlays() &&
            vmnt_ovl_rename(sc->misc, sc->path_c, rflags, &vmnt_rret)) {
            ret = vmnt_rret;
        } else if (vfs_overlay_active() &&
            (vfs_is_overlay_vpath(sc->misc) || vfs_is_overlay_vpath(sc->path_c))) {
            ret = vfs_overlay_rename(sc->misc, sc->path_a, sc->path_c, sc->path_b, rflags);
        } else {
            int dst_had_shadow = 0;
            if (!is_exchange && u_strcmp(sc->path_a, sc->path_b) != 0) {
                dst_had_shadow = vnet_pre_unlink_shadow(sc->path_b, sc->misc, 160U);
            }
            long uphl_ret = 0;
            if (vfs_uphl_try_crossdir_rename(sc->path_a, sc->path_b, rflags, &uphl_ret)) {
                ret = uphl_ret;
            } else {
                long rnr = (rflags == 0U) ? (long)U_NR_renameat : (long)U_NR_renameat2;
                if (rflags == 0U) {
                    ret = raw_syscall(U_NR_renameat, U_AT_FDCWD,
                                      (long)(uintptr_t)sc->path_a,
                                      U_AT_FDCWD, (long)(uintptr_t)sc->path_b, 0, 0);
                } else {
                    ret = raw_syscall(U_NR_renameat2, U_AT_FDCWD,
                                      (long)(uintptr_t)sc->path_a,
                                      U_AT_FDCWD, (long)(uintptr_t)sc->path_b,
                                      (long)rflags, 0);
                }
                if (ret == -U_EACCES &&
                    (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
                    g_state.virt_euid == 0U) {
                    ret = sigsys_fakeroot_rename_retry(rnr, sc->path_a, sc->path_b,
                                                       (long)rflags);
                }
            }
            if (ret == 0) {
                if (is_exchange) {
                    vnet_on_exchange_shadow(sc->path_a, sc->misc, sc->path_b, sc->path_c);
                } else {
                    if (dst_had_shadow) {
                        vnet_cleanup_shadow_file(sc->misc);
                    }
                    vnet_on_rename_shadow(sc->path_a, NULL, sc->path_b, sc->path_c);
                }
            }
        }
        if (ret == 0) {
            if (dst_had_uphl) {
                vfs_uphl_commit_unlink(dst_uphl_backing);
            }
            if (l2s_ino != 0ULL) {
                vfs_l2s_commit_unlink(l2s_dev, l2s_ino);
            }
            if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
                u_strcmp(sc->path_c, "/etc/passwd") == 0) {
                vown_load_homes();
            }
            if (vown_ino != 0ULL) {
                vown_clear(vown_dev, vown_ino);
            }
            vfs_cache_invalidate_paths(1, 1);
        }
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long handle_mkdirat_common(
    int dirfd, const char *orig_path, long mode
) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    long ret = vfs_resolve_at(dirfd, orig_path, VFS_NOFOLLOW_PARENT,
                              sc->path_a, sizeof(sc->path_a),
                              sc->path_b, sizeof(sc->path_b));
    if (ret == 0) {
        if (is_ro_target(sc->path_b, sc->path_a)) {
            ret = -U_EROFS;
        } else {
            if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) && g_state.virt_euid != 0U) {
                int h_dfd;
                const char *h_rel;
                vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
                struct u_stat st_ex;
                if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                                (long)(uintptr_t)&st_ex, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) != 0) {
                    ret = sigsys_nonroot_check_parent_dac_path(sc->path_b, sc->path_a, 3);
                }
            }
            if (ret == 0) {
                long vmnt_mret = 0;
                if (vmnt_has_overlays() &&
                    vmnt_ovl_mkdir(sc->path_b, (uint32_t)mode, &vmnt_mret)) {
                    ret = vmnt_mret;
                } else if (vfs_is_overlay_vpath(sc->path_b)) {
                    ret = vfs_overlay_mkdir(sc->path_b, mode);
                } else {
                    ret = raw_syscall(U_NR_mkdirat, U_AT_FDCWD,
                                      (long)(uintptr_t)sc->path_a, mode, 0, 0, 0);
                    if (ret == -U_EACCES &&
                        (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
                        g_state.virt_euid == 0U) {
                        ret = sigsys_fakeroot_mkdir_retry(sc->path_a, mode);
                    }
                }
                if (ret == 0) {
                    sigsys_vown_note_created_path(sc->path_a, 1);
                    vfs_cache_invalidate_paths(1, 0);
                }
            }
        }
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long handle_unlinkat_common(
    int dirfd, const char *orig_path, int uflags
) {
    if ((uflags & ~U_AT_REMOVEDIR) != 0) {
        return -U_EINVAL;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    long ret = vfs_resolve_at(dirfd, orig_path, VFS_NOFOLLOW_PARENT,
                              sc->path_a, sizeof(sc->path_a),
                              sc->path_b, sizeof(sc->path_b));
    if (ret == 0) {
        if (is_ro_target(sc->path_b, sc->path_a)) {
            ret = -U_EROFS;
        } else {
            if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) && g_state.virt_euid != 0U) {
                int h_dfd;
                const char *h_rel;
                vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
                struct u_stat st_ex;
                if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                                (long)(uintptr_t)&st_ex, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
                    ret = sigsys_nonroot_check_parent_dac_path(sc->path_b, sc->path_a, 3);
                }
            }
            if (ret == 0) {
                ret = sigsys_nonroot_check_sticky(sc->path_a);
            }
            if (ret == 0) {
                uint64_t l2s_dev = 0ULL, l2s_ino = 0ULL;
                uint64_t vown_dev = 0ULL, vown_ino = 0ULL;
                int has_uphl = 0;
                sigsys_vown_pre_unlink(sc->path_a, &vown_dev, &vown_ino);
                if (!(uflags & U_AT_REMOVEDIR)) {
                    vfs_l2s_pre_unlink(sc->path_a, &l2s_dev, &l2s_ino);
                    has_uphl = vfs_uphl_pre_unlink(sc->path_a, sc->misc, sizeof(sc->misc));
                }
                long vmnt_uret = 0;
                if (vmnt_has_overlays() &&
                    vmnt_ovl_unlink(sc->path_b, (uflags & U_AT_REMOVEDIR) ? 1 : 0, &vmnt_uret)) {
                    ret = vmnt_uret;
                } else if (vfs_is_overlay_vpath(sc->path_b)) {
                    if ((uflags & U_AT_REMOVEDIR) &&
                        (ret = sigsys_check_rmdir_dot(orig_path)) < 0) {
                        /* rmdir on "." / ".." */
                    } else {
                        sigsys_propagate_trailing_slash(sc->path_a, sc->path_b, sizeof(sc->path_b));
                        ret = vfs_overlay_unlinkat(sc->path_b, uflags);
                    }
                } else {
                    int had_shadow = 0;
                    if (!(uflags & U_AT_REMOVEDIR)) {
                        had_shadow = vnet_pre_unlink_shadow(sc->path_a, sc->path_c,
                                                            sizeof(sc->path_c));
                    }
                    ret = raw_syscall(U_NR_unlinkat, U_AT_FDCWD,
                                      (long)(uintptr_t)sc->path_a, (long)uflags, 0, 0, 0);
                    if (ret == -U_EACCES &&
                        (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
                        g_state.virt_euid == 0U) {
                        ret = sigsys_fakeroot_unlink_retry(sc->path_a, (long)uflags);
                    }
                    if ((ret == 0 || ret == -U_ENOENT) && !(uflags & U_AT_REMOVEDIR)) {
                        if (had_shadow) {
                            vnet_cleanup_shadow_file(sc->path_c);
                        } else {
                            vnet_unlink_unix_shadow(sc->path_a);
                        }
                    }
                }
                if (ret == 0) {
                    if (has_uphl) {
                        vfs_uphl_commit_unlink(sc->misc);
                    }
                    if (l2s_ino != 0ULL) {
                        vfs_l2s_commit_unlink(l2s_dev, l2s_ino);
                    }
                    if (vown_ino != 0ULL) {
                        vown_clear(vown_dev, vown_ino);
                    }
                    int rm_dir = (uflags & U_AT_REMOVEDIR) ? 1 : 0;
                    vfs_cache_invalidate_paths(rm_dir, rm_dir);
                }
            }
        }
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long handle_mknodat_common(
    int dirfd, const char *orig_path, long mode, long dev
) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    long ret = vfs_resolve_at(dirfd, orig_path, VFS_NOFOLLOW_PARENT,
                              sc->path_a, sizeof(sc->path_a),
                              sc->path_b, sizeof(sc->path_b));
    if (ret == 0) {
        if (is_ro_target(sc->path_b, sc->path_a)) {
            ret = -U_EROFS;
        } else {
            if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) && g_state.virt_euid != 0U) {
                int h_dfd;
                const char *h_rel;
                vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
                struct u_stat st_ex;
                if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                                (long)(uintptr_t)&st_ex, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) != 0) {
                    ret = sigsys_nonroot_check_parent_dac_path(sc->path_b, sc->path_a, 3);
                }
            }
            if (ret == 0) {
                if (vfs_is_overlay_vpath(sc->path_b)) {
                    sigsys_propagate_trailing_slash(sc->path_a, sc->path_b, sizeof(sc->path_b));
                    ret = vfs_overlay_mknod(sc->path_b, mode, dev);
                } else {
                    ret = handle_mknodat_host(sc->path_a, mode, dev);
                    if (ret == -U_EACCES &&
                        (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
                        g_state.virt_euid == 0U) {
                        ret = sigsys_fakeroot_mknod_retry(sc->path_a, mode, dev);
                    }
                }
                if (ret == 0) {
                    sigsys_vown_note_created_path(sc->path_a, 0);
                    vfs_cache_invalidate_paths(0, 0);
                }
            }
        }
    }
    ulexec_release_scratch(sc);
    return ret;
}

static __attribute__((noinline)) long handle_symlinkat_common(
    long target, int newdirfd, const char *linkpath
) {
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }
    long ret = vfs_resolve_at(newdirfd, linkpath, VFS_NOFOLLOW_PARENT,
                              sc->path_a, sizeof(sc->path_a),
                              sc->path_b, sizeof(sc->path_b));
    if (ret == 0) {
        if (is_ro_target(sc->path_b, sc->path_a)) {
            ret = -U_EROFS;
        } else {
            if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) && g_state.virt_euid != 0U) {
                int h_dfd;
                const char *h_rel;
                vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
                struct u_stat st_ex;
                if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                                (long)(uintptr_t)&st_ex, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) != 0) {
                    ret = sigsys_nonroot_check_parent_dac_path(sc->path_b, sc->path_a, 3);
                }
            }
            if (ret == 0) {
                if (vfs_is_overlay_vpath(sc->path_b)) {
                    sigsys_propagate_trailing_slash(sc->path_a, sc->path_b, sizeof(sc->path_b));
                    ret = vfs_overlay_symlink((const char *)(uintptr_t)target, sc->path_b);
                } else {
                    ret = raw_syscall(U_NR_symlinkat, target, U_AT_FDCWD,
                                      (long)(uintptr_t)sc->path_a, 0, 0, 0);
                    if (ret == -U_EACCES &&
                        (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
                        g_state.virt_euid == 0U) {
                        ret = sigsys_fakeroot_symlink_retry(target, sc->path_a);
                    }
                }
                if (ret == 0) {
                    sigsys_vown_note_created_path(sc->path_a, 0);
                    vfs_cache_invalidate_paths(0, 0);
                }
            }
        }
    }
    ulexec_release_scratch(sc);
    return ret;
}

static inline long handle_openat_common(
    int         dirfd,
    long        path_arg,
    long        oflags_arg,
    long        mode_arg,
    const void *uctx
) {
    const char *path = (const char *)(uintptr_t)path_arg;
    int oflags = (int)oflags_arg;
    int may_block = (uctx != NULL &&
                     !(oflags & (U_O_NONBLOCK | U_O_PATH | U_O_DIRECTORY))) ? 1 : 0;
    int fake_root = (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ? 1 : 0;
    int is_tmpfile = ((oflags & U_O_TMPFILE) == U_O_TMPFILE) ? 1 : 0;
    int has_fsetid = (fake_root &&
                      (sigsys_cur_cap_eff() & (1ULL << 4 /* CAP_FSETID */)) != 0ULL) ? 1 : 0;
    int skip_fast = (fake_root && (g_state.virt_euid != 0U ||
                     ((oflags & U_O_TRUNC) && !(oflags & U_O_PATH) && has_fsetid) ||
                     (((oflags & U_O_CREAT) || is_tmpfile) &&
                      (g_state.virt_egid != 0U || vown_has_entries() ||
                       (g_home_cache.count > 0U &&
                        (!path || path[0] != '/' || u_memcmp(path, "/home/", 6U) == 0)))))) ? 1 : 0;
    if (!skip_fast) {
        int handled = 0;
        long fast_ret;
        if (may_block && g_state.openat2_state >= 0 && !vfs_overlay_active()) {
            uint64_t saved_hmask = 0ULL;
            int restored = sigsys_enter_guest_sigmask(uctx, &saved_hmask);
            fast_ret = vfs_cache_try_openat2(dirfd, path, oflags, mode_arg, &handled);
            sigsys_leave_guest_sigmask(restored, saved_hmask);
        } else {
            fast_ret = vfs_cache_try_openat2(dirfd, path, oflags, mode_arg, &handled);
        }
        if (handled) {
            int retry_eacces = (fast_ret == -U_EACCES && sigsys_has_dac_override());
            int retry_eloop  = (fast_ret == -U_ELOOP && (oflags & U_O_NOFOLLOW) &&
                                (g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM));
            if (!retry_eacces && !retry_eloop) {
                fast_ret = sigsys_enforce_virt_nofile_fd(fast_ret);
                if (fast_ret >= 0) {
                    if ((oflags & (U_O_TMPFILE | U_O_EXCL)) == (U_O_TMPFILE | U_O_EXCL)) {
                        vfs_record_tmpfile_excl((int)fast_ret);
                    }
                    if (fake_root && !(oflags & U_O_PATH) &&
                        (((oflags & 3) == U_O_WRONLY) || ((oflags & 3) == U_O_RDWR) ||
                         (oflags & U_O_TRUNC))) {
                        sigsys_vown_on_open_write((int)fast_ret, oflags, 0U);
                    }
                }
                return fast_ret;
            }
        }
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    int is_opath = (oflags & U_O_PATH) ? 1 : 0;
    int is_write = (!is_opath &&
                    (((oflags & U_O_TMPFILE) == U_O_TMPFILE) ||
                     ((oflags & 3) != U_O_RDONLY) ||
                     (oflags & (U_O_CREAT | U_O_TRUNC | U_O_APPEND)))) ? 1 : 0;
    int follow = (!is_opath && (oflags & U_O_CREAT) && (oflags & U_O_EXCL))
                 ? VFS_NOFOLLOW_PARENT
                 : ((oflags & U_O_NOFOLLOW) ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL);
    int want_vproc = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
    int want_ovl = vfs_overlay_active();
    int want_vmnt_ovl = vmnt_has_overlays();
    int need_vpath = (want_vproc || is_write || want_ovl || want_vmnt_ovl ||
                      (g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM) ||
                      (fake_root && g_state.virt_euid != 0U)) ? 1 : 0;
    int rflags = follow | ((need_vpath && !(want_ovl && is_write)) ? VFS_KEEP_UPHL_VPATH : 0);
    uint32_t rmode = 0U;
    long ret = vfs_resolve_at_mode(dirfd, path, rflags,
                                   sc->path_a, sizeof(sc->path_a),
                                   need_vpath ? sc->path_b : NULL,
                                   need_vpath ? sizeof(sc->path_b) : 0,
                                   (want_ovl || may_block) ? &rmode : NULL);
    if (ret != 0) {
        goto out_release;
    }
    if (is_write && is_ro_target(sc->path_b, sc->path_a)) {
        ret = -U_EROFS;
        goto out_release;
    }
    if (want_vproc) {
        int pfd_chk = -1;
        if (parse_self_proc_fd(sc->path_b, &pfd_chk) && sigsys_is_internal_fd(pfd_chk)) {
            ret = -U_ENOENT;
            goto out_release;
        }
        long vfd = vproc_try_open(sc->path_b, oflags);
        if (vfd != -U_ENOENT) {
            if (vfd >= 0 && !ulexec_is_cg_fd((int)vfd) && !vdrm_is_fd((int)vfd)) {
                vfd = sigsys_enforce_virt_nofile_fd(vfd);
                if (vfd >= 0 && !sigsys_is_vfork_child() && vproc_is_dev_full_fd((int)vfd)) {
                    seccomp_install_dev_full_oob_trap();
                }
            }
            ret = vfd;
            goto out_release;
        }
    }
    if (want_vmnt_ovl && !is_opath) {
        if (!is_write) {
            long vmnt_dfd = -1;
            if (vmnt_ovl_open_dir(sc->path_b, oflags, &vmnt_dfd)) {
                ret = vmnt_dfd;
                goto out_release;
            }
        } else {
            int pr = vmnt_ovl_prepare_write(sc->path_b, (oflags & U_O_TRUNC) ? 1 : 0,
                                            sc->path_a, sizeof(sc->path_a));
            if (pr < 0) {
                ret = pr;
                goto out_release;
            }
        }
    }
    if (fake_root && g_state.virt_euid != 0U && !is_opath) {
        if (is_tmpfile) {
            int dac_r = sigsys_nonroot_check_dir_dac(sc->path_b, sc->path_a,
                                                     g_state.virt_euid, g_state.virt_egid, 3);
            if (dac_r < 0) {
                ret = dac_r;
                goto out_release;
            }
        } else {
            int accmode = oflags & 3;
            int need_rwx = 0;
            if (accmode == U_O_RDONLY || accmode == U_O_RDWR) need_rwx |= 4;
            if (accmode == U_O_WRONLY || accmode == U_O_RDWR ||
                (oflags & (U_O_TRUNC | U_O_APPEND))) need_rwx |= 2;
            int dac_r = sigsys_nonroot_check_target_dac(sc->path_b, sc->path_a,
                                                        (follow == VFS_FOLLOW_FINAL), need_rwx);
            if (dac_r < 0) {
                ret = dac_r;
                goto out_release;
            }
        }
    }

    int track_create = (fake_root && ((oflags & U_O_CREAT) || is_tmpfile) &&
                        ((g_state.virt_euid | g_state.virt_egid) != 0U ||
                         vown_has_entries() ||
                         vown_match_home_host(sc->path_a, NULL, NULL)))
                       ? 1 : 0;
    int check_creat_parent = (fake_root && g_state.virt_euid != 0U &&
                              !is_opath && !is_tmpfile && (oflags & U_O_CREAT)) ? 1 : 0;
    int probe_trunc_suid = (fake_root && !is_opath && !is_tmpfile &&
                            (oflags & U_O_TRUNC) && has_fsetid) ? 1 : 0;
    int existed_before = 0;
    uint32_t pre_suid_bits = 0U;
    if ((track_create || check_creat_parent || probe_trunc_suid) && !is_tmpfile) {
        int h_dfd;
        const char *h_rel;
        vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
        struct u_stat st_pre;
        if (raw_syscall(U_NR_newfstatat, (long)h_dfd, (long)(uintptr_t)h_rel,
                        (long)(uintptr_t)&st_pre, (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) == 0) {
            existed_before = 1;
            if (probe_trunc_suid && (st_pre.st_mode & U_S_IFMT) == U_S_IFREG) {
                pre_suid_bits = st_pre.st_mode & 06000U;
            }
        }
    }
    if (check_creat_parent && !existed_before) {
        int pdac = sigsys_nonroot_check_parent_dac_path(sc->path_b, sc->path_a, 3);
        if (pdac < 0) {
            ret = pdac;
            goto out_release;
        }
    }

    uint32_t rtype = rmode & U_S_IFMT;
    int open_unmask = (may_block && rtype != U_S_IFREG && rtype != U_S_IFDIR) ? 1 : 0;

    if (want_ovl && vfs_is_overlay_vpath(sc->path_b)) {
        uint64_t saved_hmask = 0ULL;
        int restored = open_unmask ? sigsys_enter_guest_sigmask(uctx, &saved_hmask) : 0;
        ret = vfs_overlay_open_mode(sc->path_b, sc->path_a, oflags, mode_arg, rmode);
        sigsys_leave_guest_sigmask(restored, saved_hmask);
        if (ret >= 0 && !ulexec_is_ovl_dir_band_fd((int)ret)) {
            ret = sigsys_enforce_virt_nofile_fd(ret);
            if (ret >= 0 && !sigsys_is_vfork_child() && vfs_overlay_is_tracked_dir((int)ret)) {
                seccomp_install_ovl_dir_oob_lseek_trap();
            }
        }
    } else {
        uint64_t saved_hmask = 0ULL;
        int restored = open_unmask ? sigsys_enter_guest_sigmask(uctx, &saved_hmask) : 0;
        ret = sigsys_host_openat(sc->path_a, oflags_arg, mode_arg);
        sigsys_leave_guest_sigmask(restored, saved_hmask);
        if (ret == -U_EACCES && fake_root && g_state.virt_euid == 0U) {
            const char *vp = need_vpath ? sc->path_b : NULL;
            if (!vp && vfs_resolve_at(dirfd, path, follow,
                                      sc->path_a, sizeof(sc->path_a),
                                      sc->path_b, sizeof(sc->path_b)) == 0) {
                vp = sc->path_b;
            }
            if (vp && !is_ro_target(vp, sc->path_a)) {
                ret = sigsys_fakeroot_openat_retry(sc->path_a, oflags_arg, mode_arg);
            }
        }
        ret = sigsys_enforce_virt_nofile_fd(ret);
    }

    if (ret >= 0) {
        if (vproc_has_active_cg_dirs() && !sigsys_is_vfork_child()) {
            vproc_on_fd_close((int)ret);
        }
        if ((oflags & (U_O_TMPFILE | U_O_EXCL)) == (U_O_TMPFILE | U_O_EXCL)) {
            vfs_record_tmpfile_excl((int)ret);
        }
        if (g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM) {
            vfs_uphl_note_open_vpath(sc->path_a, (int)ret, need_vpath ? sc->path_b : NULL);
        }
        if (track_create && !existed_before) {
            sigsys_vown_note_created_fd((int)ret, sc->path_a, is_tmpfile);
        }
        if (fake_root && !is_opath &&
            (((oflags & 3) == U_O_WRONLY) || ((oflags & 3) == U_O_RDWR) ||
             (oflags & U_O_TRUNC))) {
            sigsys_vown_on_open_write((int)ret, oflags, pre_suid_bits);
        }
    }

out_release:
    ulexec_release_scratch(sc);
    return ret;
}

/* =========================================================================
 * openat2(2) Emulation with Full RESOLVE_* Enforcement (Bug B4)
 * ========================================================================= */
static int openat2_vpath_mount_id(const char *vpath, size_t vlen) {
    if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) &&
        ((vlen == 14U && u_memcmp(vpath, "/sys/fs/cgroup", 14U) == 0) ||
         (vlen > 14U && u_memcmp(vpath, "/sys/fs/cgroup/", 15U) == 0))) {
        return -2;
    }
    return vfs_cache_find_mount(vpath, vlen, NULL);
}

static int openat2_is_digits(const char *s, size_t len) {
    if (len == 0U) {
        return 0;
    }
    for (size_t i = 0U; i < len; i++) {
        if (s[i] < '0' || s[i] > '9') {
            return 0;
        }
    }
    return 1;
}

/* Detect procfs magic links:
 * /proc/<self|thread-self|digits>[/task/<digits>]/{exe,root,cwd,fd/<N>,map_files/<X>,ns/<X>} */
static int openat2_is_proc_magiclink(const char *vpath, size_t vlen) {
    if (vlen < 11U || u_memcmp(vpath, "/proc/", 6U) != 0) {
        return 0;
    }
    size_t p = 6U;
    size_t pid_start = p;
    while (p < vlen && vpath[p] != '/') {
        p++;
    }
    if (p >= vlen) {
        return 0;
    }
    size_t pid_len = p - pid_start;
    int pid_ok = 0;
    if (pid_len == 4U && u_memcmp(vpath + pid_start, "self", 4U) == 0) {
        pid_ok = 1;
    } else if (pid_len == 11U && u_memcmp(vpath + pid_start, "thread-self", 11U) == 0) {
        pid_ok = 1;
    } else if (openat2_is_digits(vpath + pid_start, pid_len)) {
        pid_ok = 1;
    }
    if (!pid_ok) {
        return 0;
    }
    p++; /* skip '/' */
    if (p >= vlen) {
        return 0;
    }

    if (vlen - p > 6U && u_memcmp(vpath + p, "task/", 5U) == 0) {
        p += 5U;
        size_t tid_start = p;
        while (p < vlen && vpath[p] != '/') {
            p++;
        }
        if (p >= vlen || !openat2_is_digits(vpath + tid_start, p - tid_start)) {
            return 0;
        }
        p++; /* skip '/' */
        if (p >= vlen) {
            return 0;
        }
    }

    const char *tail = vpath + p;
    size_t tlen = vlen - p;
    if ((tlen == 3U && (u_memcmp(tail, "exe", 3U) == 0 ||
                        u_memcmp(tail, "cwd", 3U) == 0)) ||
        (tlen == 4U && u_memcmp(tail, "root", 4U) == 0)) {
        return 1;
    }
    if (tlen > 3U && u_memcmp(tail, "fd/", 3U) == 0) {
        return openat2_is_digits(tail + 3U, tlen - 3U);
    }
    if (tlen > 10U && u_memcmp(tail, "map_files/", 10U) == 0) {
        for (size_t i = 10U; i < tlen; i++) {
            if (tail[i] == '/') {
                return 0;
            }
        }
        return 1;
    }
    if (tlen > 3U && u_memcmp(tail, "ns/", 3U) == 0) {
        for (size_t i = 3U; i < tlen; i++) {
            if (tail[i] == '/') {
                return 0;
            }
        }
        return 1;
    }
    return 0;
}

static int openat2_stat_vpath_dev(
    const char *vpath,
    char       *host_buf,
    size_t      host_sz,
    uint64_t   *out_dev
) {
    struct u_stat st;
    if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) && vproc_try_stat(vpath, &st) == 0) {
        return 0;
    }
    if (vfs_resolve_at_mode(U_AT_FDCWD, vpath,
                            VFS_NOFOLLOW_RAW | VFS_RESOLVE_NO_DAC,
                            host_buf, host_sz, NULL, 0, NULL) != 0) {
        return 0;
    }
    if (raw_syscall(U_NR_newfstatat, U_AT_FDCWD,
                    (long)(uintptr_t)host_buf,
                    (long)(uintptr_t)&st,
                    (long)U_AT_SYMLINK_NOFOLLOW, 0, 0) != 0) {
        return 0;
    }
    *out_dev = st.st_dev;
    return 1;
}

/* Marked noinline to keep sigsys_handler's stack frame <= 168 bytes. */
static __attribute__((noinline)) long handle_openat2(
    int         dirfd,
    long        path_arg,
    long        how_arg,
    size_t      size,
    const void *uctx
) {
    if (size < sizeof(ulexec_open_how_t)) {
        return -U_EINVAL;
    }
    if (size > 4096U) {
        return -U_E2BIG;
    }
    if (how_arg == 0L || path_arg == 0L) {
        return -U_EFAULT;
    }

    const uint8_t *how_bytes = (const uint8_t *)(uintptr_t)how_arg;
    for (size_t i = sizeof(ulexec_open_how_t); i < size; i++) {
        if (how_bytes[i] != 0U) {
            return -U_E2BIG;
        }
    }

    ulexec_open_how_t how;
    u_memcpy(&how, how_bytes, sizeof(how));

    if ((how.resolve & ~0x3fULL) != 0ULL) {
        return -U_EINVAL;
    }
    if ((how.flags & ~U_VALID_OPEN_FLAGS) != 0ULL) {
        return -U_EINVAL;
    }
    if ((how.flags & (uint64_t)U_O_PATH) != 0ULL) {
        uint64_t opath_ok = (uint64_t)(U_O_PATH | U_O_DIRECTORY | U_O_NOFOLLOW | U_O_CLOEXEC);
        if ((how.flags & ~opath_ok) != 0ULL) {
            return -U_EINVAL;
        }
    }
    if ((how.flags & (uint64_t)U___O_TMPFILE) != 0ULL) {
        uint64_t acc = how.flags & 3ULL;
        if ((how.flags & (uint64_t)U_O_DIRECTORY) == 0ULL ||
            (how.flags & (uint64_t)U_O_CREAT) != 0ULL ||
            (acc != (uint64_t)U_O_WRONLY && acc != (uint64_t)U_O_RDWR)) {
            return -U_EINVAL;
        }
    }

    int has_create = ((how.flags & (uint64_t)U_O_CREAT) != 0ULL ||
                      (how.flags & (uint64_t)U_O_TMPFILE) == (uint64_t)U_O_TMPFILE) ? 1 : 0;
    if (!has_create) {
        if (how.mode != 0ULL) {
            return -U_EINVAL;
        }
    } else if ((how.mode & ~07777ULL) != 0ULL) {
        return -U_EINVAL;
    }

    if ((how.resolve & U_RESOLVE_BENEATH) != 0ULL &&
        (how.resolve & U_RESOLVE_IN_ROOT) != 0ULL) {
        return -U_EINVAL;
    }
    if ((how.resolve & U_RESOLVE_CACHED) != 0ULL) {
        if ((how.flags & (uint64_t)(U_O_CREAT | U_O_TRUNC | U___O_TMPFILE)) != 0ULL) {
            return -U_EINVAL;
        }
        return -U_EAGAIN;
    }

    const char *path = (const char *)(uintptr_t)path_arg;
    if (path[0] == '\0') {
        return -U_ENOENT;
    }

    /* Fast path: no RESOLVE_* flags -> delegate directly to handle_openat_common. */
    if (how.resolve == 0ULL) {
        if (dirfd >= 0 && sigsys_is_internal_fd(dirfd) && path[0] != '/') {
            return -U_EBADF;
        }
        return handle_openat_common(dirfd, path_arg, (long)how.flags, (long)how.mode, uctx);
    }

    if (path[0] == '/' && (how.resolve & U_RESOLVE_BENEATH) != 0ULL) {
        return -U_EXDEV;
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        return -U_ENOMEM;
    }

    long   ret       = 0;
    char  *cur_vpath = sc->path_a;
    size_t cur_len   = 1U;
    char  *rem_buf   = sc->path_b;
    size_t rem_cap   = sizeof(sc->path_b);
    int    have_dirfd_dev = 0;
    uint64_t dirfd_dev    = 0ULL;

    /* Resolve starting virtual directory (base_vpath). */
    vmnt_sync_pivot_root();
    if (path[0] == '/' && !(how.resolve & (U_RESOLVE_BENEATH | U_RESOLVE_IN_ROOT))) {
        if (g_state.virt_chroot_active && g_state.virt_chroot_len > 1U &&
            g_state.virt_chroot_len < sizeof(sc->path_a)) {
            u_memcpy(cur_vpath, g_state.virt_chroot_vpath, g_state.virt_chroot_len + 1U);
            cur_len = g_state.virt_chroot_len;
        } else {
            cur_vpath[0] = '/';
            cur_vpath[1] = '\0';
            cur_len      = 1U;
        }
    } else if (dirfd == U_AT_FDCWD) {
        int cg = vfs_cache_get_cwd(cur_vpath, sizeof(sc->path_a), 1);
        if (cg > 0) {
            cur_len = u_strlen(cur_vpath);
        } else {
            long r = raw_syscall(U_NR_getcwd, (long)(uintptr_t)sc->path_c,
                                 (long)sizeof(sc->path_c), 0, 0, 0, 0);
            if (r < 0) {
                ret = r;
                goto out_release;
            }
            if (vfs_host_to_virtual(sc->path_c, cur_vpath, sizeof(sc->path_a)) == 0) {
                cur_len = u_strlen(cur_vpath);
                vfs_cache_set_cwd_vpath(cur_vpath);
            } else {
                vfs_cache_set_cwd_outside();
                cur_vpath[0] = '/';
                cur_vpath[1] = '\0';
                cur_len      = 1U;
            }
        }
    } else {
        if (dirfd < 0 || sigsys_is_internal_fd(dirfd)) {
            ret = -U_EBADF;
            goto out_release;
        }
        if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) &&
            vproc_lookup_cg_dir_vpath(dirfd, cur_vpath, sizeof(sc->path_a)) == 0) {
            cur_len = u_strlen(cur_vpath);
        } else {
            struct u_stat dst;
            long fsr = raw_syscall(U_NR_fstat, (long)dirfd, (long)(uintptr_t)&dst, 0, 0, 0, 0);
            if (fsr == -U_EBADF) {
                fsr = raw_syscall(U_NR_newfstatat, (long)dirfd, (long)(uintptr_t)"",
                                  (long)(uintptr_t)&dst, (long)U_AT_EMPTY_PATH, 0, 0);
            }
            if (fsr < 0) {
                ret = fsr;
                goto out_release;
            }
            if ((dst.st_mode & U_S_IFMT) != U_S_IFDIR) {
                ret = -U_ENOTDIR;
                goto out_release;
            }
            dirfd_dev      = dst.st_dev;
            have_dirfd_dev = 1;

            char fd_path[40];
            fmt_proc_fd(dirfd, fd_path, sizeof(fd_path));
            long n = raw_syscall(U_NR_readlinkat, U_AT_FDCWD,
                                 (long)(uintptr_t)fd_path,
                                 (long)(uintptr_t)sc->path_c,
                                 (long)(sizeof(sc->path_c) - 1U), 0, 0);
            if (n == -U_ENAMETOOLONG || n >= (long)(sizeof(sc->path_c) - 1U)) {
                ret = -U_ENAMETOOLONG;
                goto out_release;
            }
            if (n < 0) {
                ret = -U_EBADF;
                goto out_release;
            }
            sc->path_c[n] = '\0';
            if (sc->path_c[0] != '/') {
                ret = -U_ENOTDIR;
                goto out_release;
            }
            if (vfs_host_to_virtual(sc->path_c, cur_vpath, sizeof(sc->path_a)) != 0) {
                ret = -U_EXDEV;
                goto out_release;
            }
            cur_len = u_strlen(cur_vpath);
        }
    }

    while (cur_len > 1U && cur_vpath[cur_len - 1U] == '/') {
        cur_len--;
    }
    cur_vpath[cur_len] = '\0';
    size_t base_len = cur_len;

    int no_xdev   = ((how.resolve & U_RESOLVE_NO_XDEV) != 0ULL) ? 1 : 0;
    int no_magic  = ((how.resolve & (U_RESOLVE_NO_MAGICLINKS | U_RESOLVE_NO_SYMLINKS)) != 0ULL) ? 1 : 0;
    int no_sym    = ((how.resolve & U_RESOLVE_NO_SYMLINKS) != 0ULL) ? 1 : 0;
    int beneath   = ((how.resolve & U_RESOLVE_BENEATH) != 0ULL) ? 1 : 0;
    int in_root   = ((how.resolve & U_RESOLVE_IN_ROOT) != 0ULL) ? 1 : 0;
    int ovl_on    = vfs_overlay_active();

    int      base_mnt     = 0;
    int      has_base_dev = 0;
    uint64_t base_dev     = 0ULL;
    if (no_xdev) {
        base_mnt = openat2_vpath_mount_id(cur_vpath, cur_len);
        if (!(ovl_on && base_mnt < 0)) {
            if (have_dirfd_dev) {
                base_dev     = dirfd_dev;
                has_base_dev = 1;
            } else {
                has_base_dev = openat2_stat_vpath_dev(cur_vpath, sc->path_c,
                                                      sizeof(sc->path_c), &base_dev);
            }
        }
    }

    size_t init_len = u_strlen(path);
    if (init_len >= rem_cap) {
        ret = -U_ENAMETOOLONG;
        goto out_release;
    }
    size_t rem_pos = (rem_cap - 1U) - init_len;
    u_memcpy(rem_buf + rem_pos, path, init_len + 1U);

    int is_opath      = ((how.flags & (uint64_t)U_O_PATH) != 0ULL) ? 1 : 0;
    int is_nofollow   = ((how.flags & (uint64_t)U_O_NOFOLLOW) != 0ULL) ? 1 : 0;
    int is_creat_excl = (!is_opath &&
                         (how.flags & (uint64_t)U_O_CREAT) != 0ULL &&
                         (how.flags & (uint64_t)U_O_EXCL) != 0ULL) ? 1 : 0;
    int had_trailing_slash = (path[init_len - 1U] == '/') ? 1 : 0;
    int hops = 0;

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
            if (beneath && cur_len == base_len) {
                ret = -U_EXDEV;
                goto out_release;
            }
            if (in_root && cur_len == base_len) {
                continue;
            }
            if (!in_root && g_state.virt_chroot_active && g_state.virt_chroot_len > 1U) {
                if (cur_len == g_state.virt_chroot_len &&
                    u_memcmp(cur_vpath, g_state.virt_chroot_vpath, g_state.virt_chroot_len) == 0) {
                    continue;
                }
                if (g_state.virt_chroot_is_fdinfo) {
                    size_t flen = 0U;
                    if (vfs_is_fdinfo_vpath(cur_vpath, cur_len, &flen) && cur_len == flen) {
                        continue;
                    }
                }
            }
            if (cur_len > 1U) {
                while (cur_len > 1U && cur_vpath[cur_len - 1U] != '/') {
                    cur_len--;
                }
                if (cur_len > 1U) {
                    cur_len--;
                }
                cur_vpath[cur_len] = '\0';
            }
            if (no_xdev) {
                if (openat2_vpath_mount_id(cur_vpath, cur_len) != base_mnt) {
                    ret = -U_EXDEV;
                    goto out_release;
                }
                if (has_base_dev && !(ovl_on && base_mnt < 0)) {
                    uint64_t cur_dev = 0ULL;
                    if (openat2_stat_vpath_dev(cur_vpath, sc->path_c,
                                               sizeof(sc->path_c), &cur_dev) &&
                        cur_dev != base_dev) {
                        ret = -U_EXDEV;
                        goto out_release;
                    }
                }
            }
            continue;
        }

        size_t prev_len = cur_len;
        size_t need = (cur_len == 1U) ? (1U + comp_len) : (cur_len + 1U + comp_len);
        if (need >= sizeof(sc->path_a)) {
            ret = -U_ENAMETOOLONG;
            goto out_release;
        }
        if (cur_len > 1U) {
            cur_vpath[cur_len++] = '/';
        }
        u_memcpy(cur_vpath + cur_len, comp, comp_len);
        cur_len += comp_len;
        cur_vpath[cur_len] = '\0';

        if (no_xdev && openat2_vpath_mount_id(cur_vpath, cur_len) != base_mnt) {
            ret = -U_EXDEV;
            goto out_release;
        }

        int want_follow = has_more ||
                          (!is_nofollow && !is_creat_excl) ||
                          (followed_by_slash && !is_creat_excl);

        /* Enforce RESOLVE_NO_MAGICLINKS / magiclink traversal rules. */
        if (want_follow && openat2_is_proc_magiclink(cur_vpath, cur_len)) {
            if (no_magic) {
                ret = -U_ELOOP;
                goto out_release;
            }
            if (beneath) {
                ret = -U_EXDEV;
                goto out_release;
            }
            const char *mtarget = NULL;
            if (is_proc_self_exe(cur_vpath) && g_state.guest_exe_vpath[0] == '/') {
                mtarget = g_state.guest_exe_vpath;
            } else if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) &&
                       vproc_resolve_other_exe_vpath(cur_vpath, sc->misc, sizeof(sc->misc)) &&
                       sc->misc[0] == '/') {
                mtarget = sc->misc;
            } else {
                long mr = vfs_resolve_at_mode(U_AT_FDCWD, cur_vpath,
                                              VFS_NOFOLLOW_RAW | VFS_RESOLVE_NO_DAC,
                                              sc->path_c, sizeof(sc->path_c),
                                              NULL, 0, NULL);
                if (mr < 0) {
                    ret = mr;
                    goto out_release;
                }
                long rn = raw_syscall(U_NR_readlinkat, U_AT_FDCWD,
                                      (long)(uintptr_t)sc->path_c,
                                      (long)(uintptr_t)sc->misc,
                                      (long)(sizeof(sc->misc) - 1U), 0, 0);
                if (rn < 0) {
                    ret = rn;
                    goto out_release;
                }
                if (rn == 0) {
                    ret = -U_ENOENT;
                    goto out_release;
                }
                if (rn >= (long)(sizeof(sc->misc) - 1U)) {
                    ret = -U_ENAMETOOLONG;
                    goto out_release;
                }
                sc->misc[rn] = '\0';
                if (sc->misc[0] != '/') {
                    if (has_more) {
                        ret = -U_ENOTDIR;
                        goto out_release;
                    }
                    if (in_root || no_xdev) {
                        ret = -U_EXDEV;
                        goto out_release;
                    }
                    break;
                }
                if (vfs_host_to_virtual(sc->misc, sc->path_c, sizeof(sc->path_c)) == 0) {
                    size_t vtl = u_strlen(sc->path_c);
                    if (vtl < sizeof(sc->misc)) {
                        u_memcpy(sc->misc, sc->path_c, vtl + 1U);
                    }
                    mtarget = sc->misc;
                } else if (in_root || no_xdev) {
                    ret = -U_EXDEV;
                    goto out_release;
                } else {
                    mtarget = sc->misc;
                }
            }

            hops++;
            if (hops > 40) {
                ret = -U_ELOOP;
                goto out_release;
            }
            const char *tail = mtarget + 1;
            while (*tail == '/') {
                tail++;
            }
            size_t tlen = u_strlen(tail);
            if (tlen == 0U && !has_more) {
                had_trailing_slash = 1;
            }
            if (tlen > rem_pos) {
                ret = -U_ENAMETOOLONG;
                goto out_release;
            }
            if (tlen > 0U) {
                rem_pos -= tlen;
                u_memcpy(rem_buf + rem_pos, tail, tlen);
            }
            if (in_root) {
                cur_len = base_len;
                cur_vpath[cur_len] = '\0';
            } else {
                cur_vpath[0] = '/';
                cur_vpath[1] = '\0';
                cur_len      = 1U;
                if (no_xdev && openat2_vpath_mount_id("/", 1U) != base_mnt) {
                    ret = -U_EXDEV;
                    goto out_release;
                }
            }
            continue;
        }

        struct u_stat st;
        if ((g_state.cfg.flags & ULEXEC_FLAG_VPROC) &&
            vproc_try_stat(cur_vpath, &st) == 0) {
            if (has_more && (st.st_mode & U_S_IFMT) != U_S_IFDIR) {
                ret = -U_ENOTDIR;
                goto out_release;
            }
            continue;
        }

        long rr = vfs_resolve_at_mode(U_AT_FDCWD, cur_vpath,
                                      VFS_NOFOLLOW_RAW | VFS_RESOLVE_NO_DAC,
                                      sc->path_c, sizeof(sc->path_c),
                                      NULL, 0, NULL);
        if (rr < 0) {
            ret = rr;
            goto out_release;
        }

        long lsr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD,
                               (long)(uintptr_t)sc->path_c,
                               (long)(uintptr_t)&st,
                               (long)U_AT_SYMLINK_NOFOLLOW, 0, 0);
        if (lsr < 0) {
            if (lsr == -U_ENOENT && !has_more) {
                break;
            }
            ret = lsr;
            goto out_release;
        }

        if (no_xdev && has_base_dev && !(ovl_on && base_mnt < 0) &&
            st.st_dev != base_dev) {
            ret = -U_EXDEV;
            goto out_release;
        }

        uint32_t ftype = st.st_mode & U_S_IFMT;
        if (ftype == U_S_IFLNK) {
            int is_real_sym = 1;
            if ((g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM) &&
                vfs_is_uphl_symlink_host(sc->path_c, NULL, 0)) {
                is_real_sym = 0;
            } else if ((g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) &&
                       vnet_is_shadow_socket(sc->path_c, NULL, 0)) {
                is_real_sym = 0;
            }

            if (is_real_sym) {
                if (want_follow) {
                    if (no_sym) {
                        ret = -U_ELOOP;
                        goto out_release;
                    }
                    hops++;
                    if (hops > 40) {
                        ret = -U_ELOOP;
                        goto out_release;
                    }
                    long rn = raw_syscall(U_NR_readlinkat, U_AT_FDCWD,
                                          (long)(uintptr_t)sc->path_c,
                                          (long)(uintptr_t)sc->misc,
                                          (long)(sizeof(sc->misc) - 1U), 0, 0);
                    if (rn < 0) {
                        ret = rn;
                        goto out_release;
                    }
                    if (rn == 0) {
                        ret = -U_ENOENT;
                        goto out_release;
                    }
                    if (rn >= (long)(sizeof(sc->misc) - 1U)) {
                        ret = -U_ENAMETOOLONG;
                        goto out_release;
                    }
                    sc->misc[rn] = '\0';
                    rn = (long)vfs_strip_proot_l2s_host_prefix(sc->misc, (size_t)rn);

                    if (sc->misc[0] == '/') {
                        if (beneath) {
                            ret = -U_EXDEV;
                            goto out_release;
                        }
                        const char *tail = sc->misc + 1;
                        while (*tail == '/') {
                            tail++;
                        }
                        size_t tlen = u_strlen(tail);
                        if (tlen == 0U && !has_more) {
                            had_trailing_slash = 1;
                        }
                        if (tlen > rem_pos) {
                            ret = -U_ENAMETOOLONG;
                            goto out_release;
                        }
                        if (tlen > 0U) {
                            rem_pos -= tlen;
                            u_memcpy(rem_buf + rem_pos, tail, tlen);
                        }
                        if (in_root) {
                            cur_len = base_len;
                            cur_vpath[cur_len] = '\0';
                        } else if (g_state.virt_chroot_active && g_state.virt_chroot_len > 1U &&
                                   g_state.virt_chroot_len < sizeof(sc->path_a)) {
                            u_memcpy(cur_vpath, g_state.virt_chroot_vpath, g_state.virt_chroot_len + 1U);
                            cur_len = g_state.virt_chroot_len;
                            if (no_xdev &&
                                openat2_vpath_mount_id(cur_vpath, cur_len) != base_mnt) {
                                ret = -U_EXDEV;
                                goto out_release;
                            }
                        } else {
                            cur_vpath[0] = '/';
                            cur_vpath[1] = '\0';
                            cur_len      = 1U;
                            if (no_xdev) {
                                if (openat2_vpath_mount_id("/", 1U) != base_mnt) {
                                    ret = -U_EXDEV;
                                    goto out_release;
                                }
                                if (has_base_dev && !(ovl_on && base_mnt < 0)) {
                                    uint64_t rdev = 0ULL;
                                    if (openat2_stat_vpath_dev("/", sc->path_c,
                                                               sizeof(sc->path_c), &rdev) &&
                                        rdev != base_dev) {
                                        ret = -U_EXDEV;
                                        goto out_release;
                                    }
                                }
                            }
                        }
                    } else {
                        cur_len = prev_len;
                        cur_vpath[cur_len] = '\0';
                        if ((size_t)rn > rem_pos) {
                            ret = -U_ENAMETOOLONG;
                            goto out_release;
                        }
                        rem_pos -= (size_t)rn;
                        u_memcpy(rem_buf + rem_pos, sc->misc, (size_t)rn);
                    }
                    continue;
                }
                /* Final symlink not followed (O_NOFOLLOW or O_CREAT|O_EXCL). */
                continue;
            }
        }

        if (has_more && ftype != U_S_IFDIR) {
            ret = -U_ENOTDIR;
            goto out_release;
        }
    }

    if (had_trailing_slash && cur_len > 1U) {
        if (cur_len + 1U >= sizeof(sc->path_a)) {
            ret = -U_ENAMETOOLONG;
            goto out_release;
        }
        cur_vpath[cur_len++] = '/';
        cur_vpath[cur_len]   = '\0';
    }

    ret = handle_openat_common(U_AT_FDCWD, (long)(uintptr_t)cur_vpath,
                               (long)how.flags, (long)how.mode, uctx);

out_release:
    ulexec_release_scratch(sc);
    return ret;
}

/* =========================================================================
 * Linux < 4.11 statx() Fallback (Phase 3B)
 * ========================================================================= */
static volatile uint32_t s_statx_enosys = 0U;

static __attribute__((noinline)) long sigsys_statx_fallback(
    int dirfd,
    const char *path,
    int sflags,
    unsigned int mask,
    u_statx_t *stx
) {
    if (stx == NULL) {
        return -U_EFAULT;
    }
    if ((mask & U_STATX__RESERVED) != 0U) {
        return -U_EINVAL;
    }
    const int allowed = U_AT_SYMLINK_NOFOLLOW | U_AT_NO_AUTOMOUNT |
                        U_AT_EMPTY_PATH | U_AT_STATX_SYNC_TYPE;
    if ((sflags & ~allowed) != 0 ||
        (sflags & U_AT_STATX_SYNC_TYPE) == U_AT_STATX_SYNC_TYPE) {
        return -U_EINVAL;
    }

    struct u_stat st;
    long sr;
    if ((sflags & U_AT_EMPTY_PATH) && (!path || path[0] == '\0')) {
        if (dirfd == U_AT_FDCWD) {
            /* U_NR_newfstatat is fstatat64 on __arm__ and newfstatat on aarch64/x86_64. */
            sr = raw_syscall(U_NR_newfstatat, U_AT_FDCWD,
                             (long)(uintptr_t)"",
                             (long)(uintptr_t)&st,
                             (long)U_AT_EMPTY_PATH, 0, 0);
        } else {
            /* U_NR_fstat is fstat64 on __arm__ and fstat on aarch64/x86_64. */
            sr = raw_syscall(U_NR_fstat, (long)dirfd,
                             (long)(uintptr_t)&st, 0, 0, 0, 0);
            if (sr == -U_EBADF) {
                /* Retry via AT_EMPTY_PATH for O_PATH descriptors on Linux >= 3.5. */
                sr = raw_syscall(U_NR_newfstatat, (long)dirfd,
                                 (long)(uintptr_t)"",
                                 (long)(uintptr_t)&st,
                                 (long)U_AT_EMPTY_PATH, 0, 0);
            }
        }
    } else {
        if (!path) {
            return -U_EFAULT;
        }
        sr = raw_syscall(U_NR_newfstatat, (long)dirfd,
                         (long)(uintptr_t)path,
                         (long)(uintptr_t)&st,
                         (long)(sflags & ~U_AT_STATX_SYNC_TYPE), 0, 0);
    }
    if (sr < 0) {
        return sr;
    }
    u_stat_to_statx(&st, stx);
    return 0;
}

static long sigsys_host_statx(
    int dirfd,
    const char *path,
    int sflags,
    unsigned int mask,
    void *stx_buf
) {
    if (!s_statx_enosys) {
        long r = raw_syscall(U_NR_statx, (long)dirfd, (long)(uintptr_t)path,
                             (long)sflags, (long)mask, (long)(uintptr_t)stx_buf, 0);
        if (r != -U_ENOSYS) {
            return r;
        }
        s_statx_enosys = 1U;
    }
    return sigsys_statx_fallback(dirfd, path, sflags, mask, (u_statx_t *)stx_buf);
}

/* =========================================================================
 * Hot Syscall Fast-Path Dispatcher (shared by sigsys_handler & AArch64 fast svc)
 * ========================================================================= */
static int sigsys_try_dispatch_hot(
    long nr, long a0, long a1, long a2, long a3, long a4, const void *uctx,
    long *out_ret
) {
    long ret = -U_ENOSYS;
    ulexec_scratch_t *sc = NULL;

    switch (nr) {
    case U_NR_openat:
        ret = handle_openat_common((int)a0, a1, a2, a3, uctx);
        break;

    case U_NR_faccessat:
    case U_NR_faccessat2: {
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        long fflags = (nr == U_NR_faccessat2) ? a3 : 0L;
        int follow = (fflags & U_AT_SYMLINK_NOFOLLOW)
                     ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
        if (!(fflags & U_AT_EACCESS)) {
            follow |= VFS_RESOLVE_USE_RUID;
        }
        int want_vproc = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
        int want_write = ((int)a2 & U_W_OK) ? 1 : 0;
        int need_vpath = (want_vproc || want_write ||
                          ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
                           (g_state.virt_uid != 0U || g_state.virt_euid != 0U))) ? 1 : 0;
        ret = vfs_resolve_at((int)a0, (const char *)(uintptr_t)a1, follow,
                             sc->path_a, sizeof(sc->path_a),
                             need_vpath ? sc->path_b : NULL,
                             need_vpath ? sizeof(sc->path_b) : 0);
        if (ret == 0) {
            int is_ro = want_write ? is_ro_target(sc->path_b, sc->path_a) : 0;
            if (want_write && is_ro) {
                ret = -U_EROFS;
                break;
            }
            if (want_vproc && vproc_allow_stat_flags(sc->path_b, (int)fflags)) {
                long vr = vproc_try_access(sc->path_b, (int)a2);
                if (vr != -U_ENOENT) {
                    ret = vr;
                    break;
                }
            }
            ret = handle_faccessat_host(nr, sc->path_a, need_vpath ? sc->path_b : NULL,
                                        a2, fflags, is_ro, sc);
        }
        break;
    }

    /* Note: U_NR_newfstatat aliases fstatat64 on __arm__. */
    case U_NR_newfstatat: {
        const char *path = (const char *)(uintptr_t)a1;
        int sflags = (int)a3;
        int vproc_done = 0;
        if ((sflags & U_AT_EMPTY_PATH) && (!path || path[0] == '\0')) {
            long vr = vproc_has_active_cg_dirs()
                      ? vproc_try_fstat((int)a0, (void *)(uintptr_t)a2)
                      : -U_ENOENT;
            if (vr != -U_ENOENT) {
                ret = vr;
                vproc_done = 1;
            } else {
                ret = raw_syscall(U_NR_newfstatat, a0, a1, a2, a3, 0, 0);
                if (ret == 0 && a2 != 0) {
                    vmnt_patch_fstat((int)a0, (void *)(uintptr_t)a2);
                }
            }
        } else {
            sc = ulexec_acquire_scratch();
            if (!sc) { ret = -U_ENOMEM; break; }
            int follow = (sflags & U_AT_SYMLINK_NOFOLLOW)
                         ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
            int want_vproc = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
            ret = vfs_resolve_at((int)a0, path, follow,
                                 sc->path_a, sizeof(sc->path_a),
                                 want_vproc ? sc->path_b : NULL,
                                 want_vproc ? sizeof(sc->path_b) : 0);
            if (ret == 0) {
                int pfd_chk = -1;
                if (want_vproc && parse_self_proc_fd(sc->path_b, &pfd_chk) &&
                    sigsys_is_internal_fd(pfd_chk)) {
                    ret = -U_ENOENT;
                    vproc_done = 1;
                }
                if (!vproc_done && want_vproc) {
                    long nsr = vproc_try_stat_ns(sc->path_b,
                                                 (sflags & U_AT_SYMLINK_NOFOLLOW) ? 1 : 0,
                                                 (void *)(uintptr_t)a2);
                    if (nsr != -U_ENOENT) {
                        ret = nsr;
                        vproc_done = 1;
                    }
                }
                if (!vproc_done && want_vproc && vproc_allow_stat_flags(sc->path_b, sflags)) {
                    long vr = vproc_try_stat(sc->path_b, (void *)(uintptr_t)a2);
                    if (vr != -U_ENOENT) {
                        ret = vr;
                        vproc_done = 1;
                    }
                }
                if (!vproc_done) {
                    int h_dfd;
                    const char *h_rel;
                    vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
                    ret = raw_syscall(U_NR_newfstatat, (long)h_dfd,
                                      (long)(uintptr_t)h_rel, a2,
                                      (long)(sflags & ~U_AT_EMPTY_PATH), 0, 0);
                    /* Hide AF_UNIX shadow symlink on lstat(): present as S_IFSOCK. */
                    if (ret == 0 && (sflags & U_AT_SYMLINK_NOFOLLOW) && a2 != 0 &&
                        (g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP)) {
                        uint8_t *sb = (uint8_t *)(uintptr_t)a2;
                        uint32_t st_mode = 0;
                        u_memcpy(&st_mode, sb + U_STAT_MODE_OFFSET, sizeof(st_mode));
                        if ((st_mode & U_S_IFMT) == U_S_IFLNK &&
                            vnet_is_shadow_socket(sc->path_a, NULL, 0)) {
                            long sr = raw_syscall(U_NR_newfstatat, (long)h_dfd,
                                                  (long)(uintptr_t)h_rel, a2, 0, 0, 0);
                            if (sr < 0) {
                                st_mode = (st_mode & ~U_S_IFMT) | U_S_IFSOCK;
                                u_memcpy(sb + U_STAT_MODE_OFFSET, &st_mode, sizeof(st_mode));
                            }
                        }
                    }
                }
            }
        }
        if (ret == 0 && a2 != 0 && !vproc_done) {
            sigsys_finalize_stat_fd(sc ? sc->path_a : NULL, sc ? -1 : (int)a0, (void *)(uintptr_t)a2);
        }
        break;
    }

    /* Note: U_NR_fstat aliases fstat64 on __arm__ (legacy U_NR_fstat32 stays in sigsys_handler). */
    case U_NR_fstat: {
        long vr = vproc_has_active_cg_dirs()
                  ? vproc_try_fstat((int)a0, (void *)(uintptr_t)a1)
                  : -U_ENOENT;
        if (vr != -U_ENOENT) {
            ret = vr;
        } else {
            ret = raw_syscall(U_NR_fstat, a0, a1, 0, 0, 0, 0);
            if (ret == 0 && a1 != 0) {
                vmnt_patch_fstat((int)a0, (void *)(uintptr_t)a1);
                sigsys_finalize_stat_fd(NULL, (int)a0, (void *)(uintptr_t)a1);
            }
        }
        break;
    }

    case U_NR_statx: {
        const char *path = (const char *)(uintptr_t)a1;
        int sflags = (int)a2;
        int vproc_done = 0;
        if ((sflags & U_AT_EMPTY_PATH) && (!path || path[0] == '\0')) {
            long vr = vproc_has_active_cg_dirs()
                      ? vproc_try_fstatx((int)a0, (unsigned int)a3, (void *)(uintptr_t)a4)
                      : -U_ENOENT;
            if (vr != -U_ENOENT) {
                ret = vr;
                vproc_done = 1;
            } else {
                ret = sigsys_host_statx((int)a0, path, sflags, (unsigned int)a3,
                                        (void *)(uintptr_t)a4);
                if (ret == 0 && a4 != 0) {
                    vmnt_patch_fstatx((int)a0, (void *)(uintptr_t)a4);
                }
            }
        } else {
            sc = ulexec_acquire_scratch();
            if (!sc) { ret = -U_ENOMEM; break; }
            int follow = (sflags & U_AT_SYMLINK_NOFOLLOW)
                         ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
            int want_vproc = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
            ret = vfs_resolve_at((int)a0, path, follow,
                                 sc->path_a, sizeof(sc->path_a),
                                 want_vproc ? sc->path_b : NULL,
                                 want_vproc ? sizeof(sc->path_b) : 0);
            if (ret == 0) {
                int pfd_chk = -1;
                if (want_vproc && parse_self_proc_fd(sc->path_b, &pfd_chk) &&
                    sigsys_is_internal_fd(pfd_chk)) {
                    ret = -U_ENOENT;
                    vproc_done = 1;
                }
                if (!vproc_done && want_vproc) {
                    long nsr = vproc_try_statx_ns(sc->path_b,
                                                  (sflags & U_AT_SYMLINK_NOFOLLOW) ? 1 : 0,
                                                  (unsigned int)a3,
                                                  (void *)(uintptr_t)a4);
                    if (nsr != -U_ENOENT) {
                        ret = nsr;
                        vproc_done = 1;
                    }
                }
                if (!vproc_done && want_vproc && vproc_allow_stat_flags(sc->path_b, sflags)) {
                    long vr = vproc_try_statx(sc->path_b, (unsigned int)a3,
                                              (void *)(uintptr_t)a4);
                    if (vr != -U_ENOENT) {
                        ret = vr;
                        vproc_done = 1;
                    }
                }
                if (!vproc_done) {
                    int h_dfd;
                    const char *h_rel;
                    vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
                    ret = sigsys_host_statx(h_dfd, h_rel,
                                            sflags & ~U_AT_EMPTY_PATH,
                                            (unsigned int)a3,
                                            (void *)(uintptr_t)a4);
                    if (ret == 0 && (sflags & U_AT_SYMLINK_NOFOLLOW) && a4 != 0 &&
                        (g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP)) {
                        uint8_t *sxb = (uint8_t *)(uintptr_t)a4;
                        uint16_t stx_mode = 0;
                        u_memcpy(&stx_mode, sxb + U_STATX_MODE_OFFSET, sizeof(stx_mode));
                        if (((uint32_t)stx_mode & U_S_IFMT) == U_S_IFLNK &&
                            vnet_is_shadow_socket(sc->path_a, NULL, 0)) {
                            long sr = sigsys_host_statx(
                                h_dfd, h_rel,
                                sflags & ~(U_AT_EMPTY_PATH | U_AT_SYMLINK_NOFOLLOW),
                                (unsigned int)a3, (void *)(uintptr_t)a4);
                            if (sr < 0) {
                                stx_mode = (uint16_t)((stx_mode & ~U_S_IFMT) | U_S_IFSOCK);
                                u_memcpy(sxb + U_STATX_MODE_OFFSET, &stx_mode, sizeof(stx_mode));
                            }
                        }
                    }
                }
            }
        }
        if (ret == 0 && a4 != 0 && !vproc_done) {
            sigsys_finalize_statx_fd(sc ? sc->path_a : NULL, sc ? -1 : (int)a0, (void *)(uintptr_t)a4);
        }
        break;
    }

    case U_NR_readlinkat: {
        const char *rpath = (const char *)(uintptr_t)a1;
        if (rpath != NULL && rpath[0] == '\0') {
            /* Linux >= 2.6.39: readlinkat(O_PATH_sym_fd, "", buf, bufsz) */
            if ((int)a0 == U_AT_FDCWD) {
                ret = -U_ENOENT;
                break;
            }
            if (sigsys_is_internal_fd((int)a0)) {
                ret = -U_EBADF;
                break;
            }
            sc = ulexec_acquire_scratch();
            if (!sc) { ret = -U_ENOMEM; break; }
            long lr = raw_syscall(U_NR_readlinkat, a0, a1,
                                  (long)(uintptr_t)sc->path_c,
                                  (long)(sizeof(sc->path_c) - 1U), 0, 0);
            if (lr < 0) {
                ret = lr;
                break;
            }
            sc->path_c[(size_t)lr] = '\0';
            if (vnet_is_shadow_target(sc->path_c)) {
                ret = -U_EINVAL;
                break;
            }
            const char *rbase = sc->path_c;
            for (const char *p = sc->path_c; *p != '\0'; p++) {
                if (*p == '/') rbase = p + 1;
            }
            if (vfs_is_uphl_basename(rbase)) {
                ret = -U_EINVAL;
                break;
            }
            if (!a2) {
                ret = -U_EFAULT;
            } else if (a3 <= 0) {
                ret = -U_EINVAL;
            } else {
                lr = (long)vfs_strip_proot_l2s_host_prefix(sc->path_c, (size_t)lr);
                size_t n = (size_t)lr < (size_t)a3 ? (size_t)lr : (size_t)a3;
                u_memcpy((void *)(uintptr_t)a2, sc->path_c, n);
                ret = (long)n;
            }
            break;
        }
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        ret = vfs_resolve_at((int)a0, rpath,
                             VFS_NOFOLLOW_RAW,
                             sc->path_a, sizeof(sc->path_a),
                             sc->path_b, sizeof(sc->path_b));
        if (ret == 0) {
            if (g_state.guest_exe_vpath[0] == '/' && is_proc_self_exe(sc->path_b)) {
                if (!a2) {
                    ret = -U_EFAULT;
                } else if (a3 <= 0) {
                    ret = -U_EINVAL;
                } else {
                    size_t vlen = u_strlen(g_state.guest_exe_vpath);
                    size_t n = vlen < (size_t)a3 ? vlen : (size_t)a3;
                    u_memcpy((void *)(uintptr_t)a2, g_state.guest_exe_vpath, n);
                    ret = (long)n;
                }
            } else if (vnet_is_shadow_socket(sc->path_a, NULL, 0) ||
                       vfs_is_uphl_symlink_host(sc->path_a, NULL, 0)) {
                /* Hide AF_UNIX shadow sockets & .uphl_ hardlinks: not symlinks. */
                ret = -U_EINVAL;
            } else {
                ret = handle_proc_or_host_readlink(sc->path_a, sc->path_b, a2, a3, sc);
            }
        }
        break;
    }

    case U_NR_getcwd: {
        vmnt_sync_pivot_root();
        if (!a0) {
            ret = -U_EFAULT;
            break;
        }
        if ((size_t)a1 == 0) {
            ret = -U_EINVAL;
            break;
        }
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        int cg = vfs_cache_get_cwd(sc->path_b, sizeof(sc->path_b), 0);
        if (cg == 0) {
            ret = -U_ENOENT;
            break;
        }
        if (cg < 0) {
            ret = raw_syscall(U_NR_getcwd, (long)(uintptr_t)sc->path_a,
                              (long)sizeof(sc->path_a), 0, 0, 0, 0);
            if (ret < 0) {
                break;
            }
            int cr = vfs_host_to_virtual(sc->path_a, sc->path_b, sizeof(sc->path_b));
            if (cr < 0) {
                vfs_cache_set_cwd_outside();
                ret = cr;
                break;
            }
            vfs_cache_set_cwd_vpath(sc->path_b);
        }
        if (g_state.virt_chroot_active) {
            vfs_vpath_strip_chroot(sc->path_b, sizeof(sc->path_b), 1);
        }
        size_t vlen = u_strlen(sc->path_b);
        if (vlen + 1 > (size_t)a1) {
            ret = -U_ERANGE;
        } else {
            u_memcpy((void *)(uintptr_t)a0, sc->path_b, vlen + 1);
            ret = (long)(vlen + 1);
        }
        break;
    }

    /* Note: U_NR_get{,e}{uid,gid} alias get{,e}{uid,gid}32 on __arm__. */
    case U_NR_getuid:
        ret = ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
               (g_state.virt_ns_mask & U_CLONE_NEWUSER))
              ? (long)g_state.virt_uid : raw_syscall(nr, 0, 0, 0, 0, 0, 0);
        break;
    case U_NR_geteuid:
        ret = ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
               (g_state.virt_ns_mask & U_CLONE_NEWUSER))
              ? (long)g_state.virt_euid : raw_syscall(nr, 0, 0, 0, 0, 0, 0);
        break;
    case U_NR_getgid:
        ret = ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
               (g_state.virt_ns_mask & U_CLONE_NEWUSER))
              ? (long)g_state.virt_gid : raw_syscall(nr, 0, 0, 0, 0, 0, 0);
        break;
    case U_NR_getegid:
        ret = ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
               (g_state.virt_ns_mask & U_CLONE_NEWUSER))
              ? (long)g_state.virt_egid : raw_syscall(nr, 0, 0, 0, 0, 0, 0);
        break;

    case U_NR_getpid: {
        if (g_state.virt_pid_ns_pending) {
            sigsys_check_pid_ns_adopt();
        }
        long p = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
        ret = (g_state.init_pid > 0 && p == (long)g_state.init_pid) ? 1L : p;
        break;
    }

    case U_NR_getppid: {
        if (g_state.virt_pid_ns_pending) {
            sigsys_check_pid_ns_adopt();
        }
        if (g_state.init_pid > 0) {
            long self = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
            if (self == (long)g_state.init_pid) {
                /* Container PID 1 has ppid == 0. */
                ret = 0L;
                break;
            }
        }
        long p = raw_syscall(U_NR_getppid, 0, 0, 0, 0, 0, 0);
        ret = (g_state.init_pid > 0 && p == (long)g_state.init_pid) ? 1L : p;
        break;
    }

    default:
        return 0;
    }

    if (sc) {
        ulexec_release_scratch(sc);
    }
    *out_ret = ret;
    return 1;
}

#if defined(__aarch64__)
long sigsys_dispatch_fast(long nr, long a0, long a1, long a2, long a3, long a4, long a5) {
    long ret = -U_ENOSYS;
    if (sigsys_try_dispatch_hot(nr, a0, a1, a2, a3, a4, NULL, &ret)) {
        return ret;
    }
    return raw_syscall(nr, a0, a1, a2, a3, a4, a5);
}
#endif

/* W6-1 Trap (c): Tier-1 SUD fallback for untrapped syscalls that may block. */
static __attribute__((noinline)) long sigsys_raw_syscall_unmasked(
    long nr, const void *uctx
) {
    long a0, a1, a2, a3, a4, a5;
    sigsys_extract_args(uctx, &a0, &a1, &a2, &a3, &a4, &a5);
    uint64_t saved_hmask = 0ULL;
    int restored = sigsys_enter_guest_sigmask(uctx, &saved_hmask);
    long ret = raw_syscall(nr, a0, a1, a2, a3, a4, a5);
    sigsys_leave_guest_sigmask(restored, saved_hmask);
    return ret;
}

/* Try-Native-First flock(2) with Android FUSE (/sdcard) ENOSYS -> fcntl(F_SETLK/W) fallback.
 * Outlined noinline + invoked from sigsys_try_dispatch_blocking() so blocking LOCK_EX/LOCK_SH
 * honors guest uc_sigmask (W6-1) and adds 0 bytes to sigsys_handler's stack frame. */
static __attribute__((noinline)) long handle_flock(int fd, int op) {
    if (sigsys_is_internal_fd(fd)) {
        return -U_EBADF;
    }
    long r = raw_syscall(U_NR_flock, (long)fd, (long)op, 0, 0, 0, 0);
    if (r != -U_ENOSYS) {
        return r;
    }

    /* Kernel/FUSE returned ENOSYS (e.g. Android 12-16 /sdcard FUSE): translate to POSIX fcntl lock. */
    long lop = (long)op;
    if ((lop & ~(U_LOCK_SH | U_LOCK_EX | U_LOCK_NB | U_LOCK_UN)) != 0L) {
        return -U_EINVAL;
    }
    long base = lop & ~U_LOCK_NB;
    int16_t l_type = 0;
    if (base == U_LOCK_SH) {
        l_type = 0; /* F_RDLCK */
    } else if (base == U_LOCK_EX) {
        l_type = 1; /* F_WRLCK */
    } else if (base == U_LOCK_UN) {
        l_type = 2; /* F_UNLCK */
    } else {
        return -U_EINVAL;
    }

    /* 32-byte zeroed struct flock: l_type @0, l_whence=SEEK_SET(0) @2, l_start=0, l_len=0, l_pid=0.
     * Binary-identical for LP64 (32 B) and ILP32 armv7l (16 B) when start/len/pid are 0. */
    uint8_t fl[32];
    u_memset(fl, 0, sizeof(fl));
    u_memcpy(fl, &l_type, sizeof(l_type));

    long cmd = (lop & U_LOCK_NB) ? (long)U_F_SETLK : (long)U_F_SETLKW;
    long lr = raw_syscall(U_NR_fcntl, (long)fd, cmd, (long)(uintptr_t)fl, 0, 0, 0);

    /* flock() permits LOCK_EX on O_RDONLY FDs and LOCK_SH on O_WRONLY FDs, whereas fcntl()
     * returns -EBADF for mismatched access mode. Only degrade when F_GETFL confirms the FD is valid. */
    if (lr == -U_EBADF && (l_type == 1 || l_type == 0)) {
        long flg = raw_syscall(U_NR_fcntl, (long)fd, U_F_GETFL, 0, 0, 0, 0);
        if (flg >= 0) {
            long acc = flg & 3L; /* O_ACCMODE */
            if (l_type == 1 && acc == 0L /* O_RDONLY */) {
                int16_t alt = 0; /* F_RDLCK */
                u_memcpy(fl, &alt, sizeof(alt));
                lr = raw_syscall(U_NR_fcntl, (long)fd, cmd, (long)(uintptr_t)fl, 0, 0, 0);
            } else if (l_type == 0 && acc == 1L /* O_WRONLY */) {
                int16_t alt = 1; /* F_WRLCK */
                u_memcpy(fl, &alt, sizeof(alt));
                lr = raw_syscall(U_NR_fcntl, (long)fd, cmd, (long)(uintptr_t)fl, 0, 0, 0);
            }
        }
    }

    if ((lop & U_LOCK_NB) && lr == -U_EACCES) {
        return -U_EAGAIN;
    }
    return lr;
}

/* =========================================================================
 * Wave 3A #27: Anti-LMKD & Anti-PPK (MAP_SHARED .procs.bin, sysinfo, cpu_pin)
 * ========================================================================= */
#define ULEXEC_PROCS_MAGIC      0x43525055U /* "UPRC" */
#define ULEXEC_PROCS_MAX_SLOTS  256U
#define ULEXEC_PROCS_PEND_BIT   0x80000000U

typedef struct {
    volatile uint64_t lock;
    uint32_t magic;
    uint32_t max_procs;
    uint32_t reserved[12];
    uint32_t pids[ULEXEC_PROCS_MAX_SLOTS];
} u_procs_table_t;

static u_procs_table_t *g_lmkd_procs_tbl = NULL;
static size_t           g_lmkd_procs_sz  = 0U;

void lmkd_procs_init(void) {
    if (g_state.lmkd_max_procs == 0U) {
        return;
    }
    if (g_lmkd_procs_tbl != NULL) {
        return;
    }
    const char *sdir = g_state.cfg.shm_dir;
    if (!sdir || sdir[0] != '/') {
        return;
    }
    size_t slen = u_strlen(sdir);
    if (slen + 16U >= 384U) {
        return;
    }
    char path[384];
    u_memcpy(path, sdir, slen);
    u_memcpy(path + slen, "/.procs.bin", 12U);

    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                          U_O_RDWR | U_O_CREAT | U_O_CLOEXEC, 0600, 0, 0);
    if (fd < 0) {
        raw_syscall(U_NR_mkdirat, U_AT_FDCWD, (long)(uintptr_t)sdir, 0700, 0, 0, 0);
        fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                         U_O_RDWR | U_O_CREAT | U_O_CLOEXEC, 0600, 0, 0);
        if (fd < 0) {
            return;
        }
    }
    size_t pg = g_state.page_size ? g_state.page_size : 4096U;
    size_t sz = (sizeof(u_procs_table_t) + pg - 1U) & ~(pg - 1U);
    (void)raw_syscall(U_NR_ftruncate, fd, (long)sz, 0, 0, 0, 0);
    long mr = u_sys_mmap(0, sz, U_PROT_READ | U_PROT_WRITE,
                         U_MAP_SHARED, (int)fd, 0);
    raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
    if ((uintptr_t)mr >= (uintptr_t)(-4095L)) {
        return;
    }

    u_procs_table_t *tbl = (u_procs_table_t *)(uintptr_t)mr;
    uint32_t cap = g_state.lmkd_max_procs;
    if (cap < 1U) cap = 1U;
    if (cap > ULEXEC_PROCS_MAX_SLOTS) cap = ULEXEC_PROCS_MAX_SLOTS;
    uint32_t my_pid = u_host_pid();

    uint64_t saved_mask = 0ULL;
    u_shared_futex_lock(&tbl->lock, &saved_mask);
    if (tbl->magic != ULEXEC_PROCS_MAGIC) {
        u_memset(tbl->pids, 0, sizeof(tbl->pids));
        tbl->max_procs = cap;
        tbl->pids[0]   = my_pid;
        u_atomic_store32_rel(&tbl->magic, ULEXEC_PROCS_MAGIC);
    } else {
        uint32_t lim = tbl->max_procs;
        if (lim < 1U || lim > ULEXEC_PROCS_MAX_SLOTS) {
            lim = cap;
            tbl->max_procs = lim;
        }
        int found = 0;
        int empty = -1;
        for (uint32_t i = 0U; i < lim; i++) {
            if (tbl->pids[i] == my_pid) {
                found = 1;
                break;
            }
            if (empty < 0 && tbl->pids[i] == 0U) {
                empty = (int)i;
            }
        }
        if (!found && empty >= 0) {
            tbl->pids[empty] = my_pid;
        }
    }
    u_shared_futex_unlock(&tbl->lock, saved_mask);

    g_lmkd_procs_tbl = tbl;
    g_lmkd_procs_sz  = sz;
}

size_t lmkd_collect_internal_vmas(ulexec_vma_range_t *out, size_t max_out) {
    if (!out || max_out == 0U || !g_lmkd_procs_tbl || g_lmkd_procs_sz == 0U) {
        return 0U;
    }
    out[0].start = (uintptr_t)g_lmkd_procs_tbl;
    out[0].end   = (uintptr_t)g_lmkd_procs_tbl + g_lmkd_procs_sz;
    return 1U;
}

/* Returns slot index [0..max_procs-1], -U_EAGAIN if full, or -2 if table disabled/unmapped. */
static __attribute__((noinline)) int lmkd_procs_acquire_slot(void) {
    if (g_state.lmkd_max_procs == 0U) {
        return -2;
    }
    if (!g_lmkd_procs_tbl) {
        lmkd_procs_init();
        if (!g_lmkd_procs_tbl) {
            return -2;
        }
    }
    u_procs_table_t *tbl = g_lmkd_procs_tbl;
    uint32_t my_pid = u_host_pid();
    uint32_t placeholder = ULEXEC_PROCS_PEND_BIT | (my_pid & 0x7FFFFFFFU);

    uint64_t saved_mask = 0ULL;
    u_shared_futex_lock(&tbl->lock, &saved_mask);
    uint32_t lim = tbl->max_procs;
    if (lim < 1U || lim > ULEXEC_PROCS_MAX_SLOTS) {
        lim = g_state.lmkd_max_procs;
        if (lim > ULEXEC_PROCS_MAX_SLOTS) lim = ULEXEC_PROCS_MAX_SLOTS;
    }
    /* Fast path: find an empty slot without any syscalls. */
    for (uint32_t i = 0U; i < lim; i++) {
        if (tbl->pids[i] == 0U) {
            tbl->pids[i] = placeholder;
            u_shared_futex_unlock(&tbl->lock, saved_mask);
            return (int)i;
        }
    }
    /* Slow path (ONLY when full): lazy ESRCH sweep reclaims dead/reaped PIDs! */
    int reclaimed = -1;
    for (uint32_t i = 0U; i < lim; i++) {
        uint32_t entry = tbl->pids[i];
        uint32_t p = entry & 0x7FFFFFFFU;
        if (p == 0U || p == my_pid) {
            continue;
        }
        long kr = raw_syscall(U_NR_kill, (long)p, 0, 0, 0, 0, 0);
        if (kr == -U_ESRCH) {
            tbl->pids[i] = 0U;
            if (reclaimed < 0) {
                reclaimed = (int)i;
            }
        }
    }
    if (reclaimed >= 0) {
        tbl->pids[reclaimed] = placeholder;
        u_shared_futex_unlock(&tbl->lock, saved_mask);
        return reclaimed;
    }
    u_shared_futex_unlock(&tbl->lock, saved_mask);
    return -U_EAGAIN;
}

static __attribute__((noinline)) void lmkd_procs_commit_slot(int slot, uint32_t real_pid) {
    if (slot < 0 || !g_lmkd_procs_tbl || (uint32_t)slot >= ULEXEC_PROCS_MAX_SLOTS) {
        return;
    }
    u_procs_table_t *tbl = g_lmkd_procs_tbl;
    uint64_t saved_mask = 0ULL;
    u_shared_futex_lock(&tbl->lock, &saved_mask);
    tbl->pids[slot] = real_pid;
    u_shared_futex_unlock(&tbl->lock, saved_mask);
}

static __attribute__((noinline)) void lmkd_procs_release_pid(uint32_t dead_pid) {
    if (dead_pid == 0U || !g_lmkd_procs_tbl) {
        return;
    }
    u_procs_table_t *tbl = g_lmkd_procs_tbl;
    uint64_t saved_mask = 0ULL;
    u_shared_futex_lock(&tbl->lock, &saved_mask);
    uint32_t lim = tbl->max_procs;
    if (lim > ULEXEC_PROCS_MAX_SLOTS) lim = ULEXEC_PROCS_MAX_SLOTS;
    for (uint32_t i = 0U; i < lim; i++) {
        if (tbl->pids[i] == dead_pid) {
            tbl->pids[i] = 0U;
            break;
        }
    }
    u_shared_futex_unlock(&tbl->lock, saved_mask);
}

static __attribute__((noinline)) long handle_sysinfo(long ptr) {
    long r = raw_syscall(U_NR_sysinfo, ptr, 0, 0, 0, 0, 0);
    if (r < 0 || ptr == 0 || g_state.lmkd_fake_ram == 0ULL) {
        return r;
    }
    u_sysinfo_t si;
    u_memcpy(&si, (const void *)(uintptr_t)ptr, sizeof(si));
    uint64_t unit = (si.mem_unit > 0U) ? (uint64_t)si.mem_unit : 1ULL;
    uint64_t fake_units = g_state.lmkd_fake_ram / unit;
    if (fake_units == 0ULL) {
        fake_units = 1ULL;
    }
    uint64_t orig_total = (uint64_t)si.totalram;
    uint64_t new_free = (orig_total > 0ULL && si.freeram > 0UL)
                        ? (((uint64_t)si.freeram <= 0xFFFFFFFFULL && fake_units <= 0xFFFFFFFFULL)
                           ? (((uint64_t)si.freeram * fake_units) / orig_total)
                           : (((uint64_t)si.freeram / 1024ULL) * fake_units / (orig_total / 1024ULL + 1ULL)))
                        : (fake_units / 2ULL);
    if (new_free == 0ULL && si.freeram > 0UL) new_free = 1ULL;
    if (new_free > fake_units) new_free = fake_units;

    uint64_t new_shared = (orig_total > 0ULL && si.sharedram > 0UL)
                          ? (((uint64_t)si.sharedram <= 0xFFFFFFFFULL && fake_units <= 0xFFFFFFFFULL)
                             ? (((uint64_t)si.sharedram * fake_units) / orig_total)
                             : (((uint64_t)si.sharedram / 1024ULL) * fake_units / (orig_total / 1024ULL + 1ULL)))
                          : 0ULL;
    if (new_shared > fake_units) new_shared = fake_units;

    uint64_t new_buf = (orig_total > 0ULL && si.bufferram > 0UL)
                       ? (((uint64_t)si.bufferram <= 0xFFFFFFFFULL && fake_units <= 0xFFFFFFFFULL)
                          ? (((uint64_t)si.bufferram * fake_units) / orig_total)
                          : (((uint64_t)si.bufferram / 1024ULL) * fake_units / (orig_total / 1024ULL + 1ULL)))
                       : 0ULL;
    if (new_buf > fake_units - new_free) {
        new_buf = fake_units - new_free;
    }
    si.totalram  = (unsigned long)fake_units;
    si.freeram   = (unsigned long)new_free;
    si.sharedram = (unsigned long)new_shared;
    si.bufferram = (unsigned long)new_buf;
    si.totalhigh = 0UL;
    si.freehigh  = 0UL;
    u_memcpy((void *)(uintptr_t)ptr, &si, sizeof(si));
    return 0;
}

static __attribute__((noinline)) long handle_sched_setaffinity(
    long pid, long len, long mask_ptr
) {
    if (g_state.lmkd_cpu_mask == 0ULL) {
        return raw_syscall(U_NR_sched_setaffinity, pid, len, mask_ptr, 0, 0, 0);
    }
    if (mask_ptr == 0) {
        return -U_EFAULT;
    }
    if (len <= 0 || len > 4096) {
        return -U_EINVAL;
    }
    uint64_t user_mask = 0ULL;
    size_t cp = ((size_t)len < sizeof(user_mask)) ? (size_t)len : sizeof(user_mask);
    u_memcpy(&user_mask, (const void *)(uintptr_t)mask_ptr, cp);
    uint64_t clamped = user_mask & g_state.lmkd_cpu_mask;
    if (clamped == 0ULL) {
        return -U_EINVAL;
    }
    return raw_syscall(U_NR_sched_setaffinity, pid, (long)sizeof(clamped),
                       (long)(uintptr_t)&clamped, 0, 0, 0);
}

static __attribute__((noinline)) long handle_sched_getaffinity(
    long pid, long len, long mask_ptr
) {
    long r = raw_syscall(U_NR_sched_getaffinity, pid, len, mask_ptr, 0, 0, 0);
    if (r <= 0 || mask_ptr == 0 || g_state.lmkd_fake_cpus == 0U || g_state.lmkd_cpu_mask != 0ULL) {
        return r;
    }
    uint32_t max_c = g_state.lmkd_fake_cpus;
    uint8_t *bytes = (uint8_t *)(uintptr_t)mask_ptr;
    size_t nbytes = (size_t)r;
    if (nbytes > (size_t)len) {
        nbytes = (size_t)len;
    }
    uint32_t kept = 0U;
    for (size_t bi = 0U; bi < nbytes; bi++) {
        uint8_t b = bytes[bi];
        uint8_t out_b = 0U;
        for (int bit = 0; bit < 8; bit++) {
            if (b & (uint8_t)(1U << bit)) {
                if (kept < max_c) {
                    out_b |= (uint8_t)(1U << bit);
                    kept++;
                }
            }
        }
        bytes[bi] = out_b;
    }
    return r;
}

/* W6-1 Trap (c): Blocking syscalls executed inside SIGSYS temporarily restore
 * the guest's uc_sigmask so SIGINT/SIGTERM/SIGALRM/SIGUSR1 interrupt blocking
 * waits/I/O normally and re-mask async signals immediately upon return. */
static __attribute__((noinline)) int sigsys_try_dispatch_blocking(
    long nr, const void *uctx, long *out_ret
) {
    switch (nr) {
    case U_NR_wait4:
#ifdef U_NR_waitid
    case U_NR_waitid:
#endif
    case U_NR_rt_sigtimedwait:
#if defined(__arm__)
    case U_NR_rt_sigtimedwait_time64:
#endif
    case U_NR_accept:
    case U_NR_accept4:
    case U_NR_connect:
    case U_NR_sendto:
    case U_NR_recvfrom:
    case U_NR_recvmsg:
    case U_NR_sendmsg:
    case U_NR_sendmmsg:
    case U_NR_recvmmsg:
    case U_NR_read:
    case U_NR_write:
    case U_NR_flock:
    case U_NR_semop:
    case U_NR_semtimedop:
#if defined(__arm__)
    case U_NR_semtimedop_time64:
#endif
        break;
    default:
        return 0;
    }

    long a0, a1, a2, a3, a4, a5;
    sigsys_extract_args(uctx, &a0, &a1, &a2, &a3, &a4, &a5);

    uint64_t saved_hmask = 0ULL;
    int restored = sigsys_enter_guest_sigmask(uctx, &saved_hmask);

    long ret = -U_ENOSYS;
    switch (nr) {
    case U_NR_wait4:
        ret = raw_syscall(U_NR_wait4, a0, a1, a2, a3, 0, 0);
        if (ret > 0) {
            vfs_cache_invalidate_paths(1, 0);
            if (g_state.lmkd_max_procs > 0U) {
                int exited = 1;
                if (a1 != 0) {
                    int wst = 0;
                    u_memcpy(&wst, (const void *)(uintptr_t)a1, sizeof(wst));
                    if ((wst & 0xFF) == 0x7F || wst == 0xFFFF) {
                        exited = 0; /* WIFSTOPPED or WIFCONTINUED */
                    }
                }
                if (exited) {
                    lmkd_procs_release_pid((uint32_t)ret);
                }
            }
        }
        break;

#ifdef U_NR_waitid
    case U_NR_waitid: {
        long wid = a1;
        if (a0 == 1L /* P_PID */ && wid == 1L && g_state.init_pid > 1) {
            wid = (long)g_state.init_pid;
        }
        ret = raw_syscall(U_NR_waitid, a0, wid, a2, a3, a4, 0);
        if (ret == 0) {
            vfs_cache_invalidate_paths(1, 0);
            if (a2 != 0) {
                uint8_t *si = (uint8_t *)(uintptr_t)a2;
                int32_t si_signo = 0;
                u_memcpy(&si_signo, si, sizeof(si_signo));
                if (si_signo != 0) {
                    if (g_state.lmkd_max_procs > 0U) {
                        int32_t si_code = 0;
                        int32_t raw_spid = 0;
                        u_memcpy(&si_code, si + 8, sizeof(si_code));
                        u_memcpy(&raw_spid, si + U_SIGINFO_PID_OFFSET, sizeof(raw_spid));
                        if (raw_spid > 0 && si_code >= 1 && si_code <= 3) {
                            lmkd_procs_release_pid((uint32_t)raw_spid);
                        }
                    }
                    if (g_state.init_pid > 1) {
                        int32_t spid = 0;
                        u_memcpy(&spid, si + U_SIGINFO_PID_OFFSET, sizeof(spid));
                        if (spid == g_state.init_pid) {
                            int32_t vpid = 1;
                            u_memcpy(si + U_SIGINFO_PID_OFFSET, &vpid, sizeof(vpid));
                        }
                    }
                    if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
                        uint32_t suid = 0U;
                        u_memcpy(&suid, si + U_SIGINFO_UID_OFFSET, sizeof(suid));
                        long host_uid = raw_syscall(U_NR_getuid, 0, 0, 0, 0, 0, 0);
                        if (host_uid >= 0 && suid == (uint32_t)host_uid) {
                            uint32_t vuid = g_state.virt_uid;
                            u_memcpy(si + U_SIGINFO_UID_OFFSET, &vuid, sizeof(vuid));
                        }
                    }
                }
            }
        }
        break;
    }
#endif

    case U_NR_rt_sigtimedwait:
#if defined(__arm__)
    case U_NR_rt_sigtimedwait_time64:
#endif
        ret = raw_syscall(nr, a0, a1, a2, a3, 0, 0);
        if (ret > 0 && a1 != 0) {
            /* Translate si_pid (virtual PID 1) and si_uid (fake-root) for
             * SI_USER (0) / SI_QUEUE (-1) / SI_TKILL (-6). */
            uint8_t *si = (uint8_t *)(uintptr_t)a1;
            int32_t si_code = 0;
            u_memcpy(&si_code, si + 8, sizeof(si_code));
            if (si_code <= 0 && si_code != U_SI_TIMER) {
                if (g_state.init_pid > 0) {
                    int32_t si_pid = 0;
                    u_memcpy(&si_pid, si + U_SIGINFO_PID_OFFSET, sizeof(si_pid));
                    if (si_pid == g_state.init_pid) {
                        int32_t vpid = 1;
                        u_memcpy(si + U_SIGINFO_PID_OFFSET, &vpid, sizeof(vpid));
                    }
                }
                if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
                    uint32_t vuid = g_state.virt_uid;
                    u_memcpy(si + U_SIGINFO_UID_OFFSET, &vuid, sizeof(vuid));
                }
            }
        }
        break;

    case U_NR_accept:
        /* Android seccomp blocks legacy accept(202) and whitelists accept4(242). */
        ret = sigsys_enforce_virt_nofile_fd(vnet_accept4((int)a0, a1, a2, 0));
        break;

    case U_NR_accept4:
        ret = sigsys_enforce_virt_nofile_fd(vnet_accept4((int)a0, a1, a2, a3));
        break;

    case U_NR_connect:
        if (a1 != 0 && a2 >= 2L) {
            uint16_t fam = 0;
            u_memcpy(&fam, (const void *)(uintptr_t)a1, 2U);
            if (fam == 1U /* AF_UNIX */) {
                sigsys_maybe_persist_self_vcred();
            }
        }
        ret = vnet_connect((int)a0, a1, a2);
        break;

    case U_NR_sendto:
        ret = vnet_sendto((int)a0, a1, a2, a3, a4, a5);
        break;

    case U_NR_recvfrom:
        ret = vnet_recvfrom((int)a0, a1, a2, a3, a4, a5);
        break;

    case U_NR_recvmsg:
        ret = vnet_recvmsg((int)a0, a1, a2);
        break;

    case U_NR_sendmsg:
        ret = vnet_sendmsg((int)a0, a1, a2);
        break;

    case U_NR_sendmmsg:
        ret = vnet_sendmmsg((int)a0, a1, a2, a3);
        break;

    case U_NR_recvmmsg:
        ret = vnet_recvmmsg((int)a0, a1, a2, a3, a4);
        break;

    case U_NR_read:
        if (ulexec_is_ino_fd((int)a0)) {
            ret = vfs_inotify_read((int)a0, (void *)(uintptr_t)a1, (size_t)a2);
        } else {
            ret = vnet_read((int)a0, a1, a2);
        }
        break;

    case U_NR_write:
        if (vproc_has_active_cg_dirs()) {
            long vr = vproc_try_write((int)a0, a1, a2);
            if (vr != -U_ENOENT) {
                ret = vr;
                break;
            }
        }
        ret = vnet_write((int)a0, a1, a2);
        break;

    case U_NR_flock:
        ret = handle_flock((int)a0, (int)a1);
        break;

    case U_NR_semop:
        ret = (g_state.cfg.flags & ULEXEC_FLAG_VSHM)
              ? vshm_semop(a0, a1, a2)
              : raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        break;

    case U_NR_semtimedop:
        ret = (g_state.cfg.flags & ULEXEC_FLAG_VSHM)
              ? vshm_semtimedop(a0, a1, a2, a3)
              : raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        break;

#if defined(__arm__)
    case U_NR_semtimedop_time64:
        ret = (g_state.cfg.flags & ULEXEC_FLAG_VSHM)
              ? vshm_semtimedop_time64(a0, a1, a2, a3)
              : raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        break;
#endif

    default:
        break;
    }

    sigsys_leave_guest_sigmask(restored, saved_hmask);
    *out_ret = ret;
    return 1;
}

/* Outlined clone() handler (keeps sigsys_handler stack frame <= 168 B) with
 * safe CLONE_VFORK|CLONE_VM pass-through using per-vfork alternate signal stacks. */
static __attribute__((noinline)) long handle_clone(
    void *uctx,
    long a0, long a1, long a2, long a3, long a4, long a5
) {
    unsigned long cflags = (unsigned long)a0;
    long ret = 0;
    int  vslot = -1;

    /* Wave 2 #8: Virtual CLONE_NEW* namespace clone (handles both stack==0 and
     * Chromium's custom child_stack != 0 cleanly via COW clone + rt_sigreturn sp swap!). */
    unsigned long new_ns = cflags & U_CLONE_NEW_ALL;
    if (new_ns != 0UL) {
        if ((new_ns & U_CLONE_NEWUSER) &&
            (cflags & (U_CLONE_THREAD | U_CLONE_FS | U_CLONE_PARENT))) {
            return -U_EINVAL;
        }
        if ((new_ns & U_CLONE_NEWPID) &&
            (cflags & (U_CLONE_THREAD | U_CLONE_SIGHAND))) {
            return -U_EINVAL;
        }
        if ((new_ns & U_CLONE_NEWNS) && (cflags & U_CLONE_FS)) {
            return -U_EINVAL;
        }
        int has_priv = ((new_ns & U_CLONE_NEWUSER) != 0UL) ||
                       ((sigsys_cur_cap_eff() & (1ULL << 21 /* CAP_SYS_ADMIN */)) != 0ULL);
        if (!has_priv) {
            return -U_EPERM;
        }
        int ns_pslot = -2;
        if (!(cflags & U_CLONE_THREAD) && g_state.lmkd_max_procs > 0U) {
            ns_pslot = lmkd_procs_acquire_slot();
            if (ns_pslot == -U_EAGAIN) {
                return -U_EAGAIN;
            }
        }
        unsigned long kflags = cflags & ~(U_CLONE_NEW_ALL | U_CLONE_VFORK | U_CLONE_VM);
        uint32_t pre_pid = 0U, pre_tid = 0U;
        int track_ibpf = (!(cflags & U_CLONE_THREAD) &&
                          u_atomic_load32_acq(&g_inner_bpf_count) != 0U) ? 1 : 0;
        if (track_ibpf) {
            pre_pid = u_host_pid();
            pre_tid = u_host_tid();
        }
        ret = raw_syscall(U_NR_clone, (long)kflags, 0, a2, a3, a4, a5);
        if (ret < 0 && ns_pslot >= 0) {
            lmkd_procs_commit_slot(ns_pslot, 0U);
        }
        if (ret == 0) {
            if (track_ibpf) {
                seccomp_chain_on_fork(pre_pid, pre_tid);
            }
            sigsys_apply_virt_ns(new_ns, 1);
            if ((new_ns & U_CLONE_NEWPID) && (kflags & U_CLONE_CHILD_SETTID)) {
#if defined(__x86_64__)
                long ctid_ptr = a3;
#else
                long ctid_ptr = a4;
#endif
                if (ctid_ptr != 0) {
                    int32_t one = 1;
                    u_memcpy((void *)(uintptr_t)ctid_ptr, &one, sizeof(one));
                }
            }
            if (a1 != 0 && uctx != NULL) {
#if defined(__aarch64__)
                uint64_t *cregs = (uint64_t *)(void *)((uint8_t *)uctx + U_UCTX_REGS_OFFSET);
                cregs[31] = (uint64_t)(uintptr_t)a1;
#elif defined(__x86_64__)
                uint64_t *cgregs = (uint64_t *)(void *)((uint8_t *)uctx + U_UCTX_GREGS_OFFSET);
                cgregs[U_X64_REG_RSP] = (uint64_t)(uintptr_t)a1;
#elif defined(__arm__)
                uint32_t *csc = (uint32_t *)(void *)((uint8_t *)uctx + U_UCTX_SC_OFFSET);
                csc[U_ARM_SC_SP] = (uint32_t)(uintptr_t)a1;
#endif
            }
            return 0;
        }
        if (ret > 0) {
            if (ns_pslot >= 0) {
                lmkd_procs_commit_slot(ns_pslot, (uint32_t)ret);
            }
            if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
                persist_self_vcred_for_pid((int32_t)ret, 0);
            }
            if (g_state.cfg.flags & ULEXEC_FLAG_VPROC) {
                vproc_persist_meta_for_pid((int32_t)ret);
            }
        }
        return ret;
    }
    int pslot = -2;
    if (!(cflags & U_CLONE_THREAD) && g_state.lmkd_max_procs > 0U) {
        pslot = lmkd_procs_acquire_slot();
        if (pslot == -U_EAGAIN) {
            return -U_EAGAIN;
        }
    }
    if (cflags & U_CLONE_THREAD) {
        u_atomic_store32_rel(&g_thread_clone_pid, u_host_pid());
    }
    if (!(cflags & U_CLONE_THREAD) && (cflags & U_CLONE_FS)) {
        vfs_cache_disable_cwd();
    }
    if (a1 != 0 && (uintptr_t)a1 > 4096U) {
        uintptr_t vfork_ss_ptr = 0;

#if defined(__aarch64__)
        const uint64_t *regs = (const uint64_t *)(const void *)((const uint8_t *)uctx + U_UCTX_REGS_OFFSET);
        uintptr_t guest_sp = (uintptr_t)regs[31];
#elif defined(__x86_64__)
        const uint64_t *gregs = (const uint64_t *)(const void *)((const uint8_t *)uctx + U_UCTX_GREGS_OFFSET);
        uintptr_t guest_sp = (uintptr_t)gregs[U_X64_REG_RSP];
#elif defined(__arm__)
        const uint32_t *sc_regs = (const uint32_t *)(const void *)((const uint8_t *)uctx + U_UCTX_SC_OFFSET);
        uintptr_t guest_sp = (uintptr_t)sc_regs[U_ARM_SC_SP];
#endif
        /* Only enable CLONE_VFORK|CLONE_VM when child has a DISTINCT stack (e.g. posix_spawn).
         * AArch64 glibc __vfork() passes a1 == current SP (shared stack), which must stay COW fork! */
        int has_distinct_stack = ((uintptr_t)a1 + 4096U <= guest_sp ||
                                  (uintptr_t)a1 >= guest_sp + 4096U);

        if ((cflags & U_CLONE_VFORK) && !(cflags & U_CLONE_THREAD)) {
            int suid_state = (g_state.virt_uid != g_state.virt_euid ||
                              g_state.virt_gid != g_state.virt_egid);
            if ((cflags & U_CLONE_VM) && has_distinct_stack && !suid_state) {
                for (int i = 0; i < ULEXEC_VFORK_SLOTS; i++) {
                    if (u_atomic_cas32(&g_vfork_slot_busy[i], 0U, 1U) == 0U) {
                        vslot = i;
                        break;
                    }
                }
            }
            if (vslot >= 0) {
                g_vfork_ss[vslot].ss_sp    = g_vfork_altstacks[vslot];
                g_vfork_ss[vslot].ss_flags = 0;
                g_vfork_ss[vslot].ss_size  = sizeof(g_vfork_altstacks[vslot]);
                g_vfork_mmap_bufs[vslot]   = NULL;
                g_vfork_mmap_szs[vslot]    = 0U;
                u_atomic_store32_rel(&g_vfork_parent_pids[vslot], u_host_pid());
                (void)u_atomic_add32_acqrel(&g_state.vfork_active, 1U);
                vfork_ss_ptr = (uintptr_t)&g_vfork_ss[vslot];
            } else {
                cflags &= ~(U_CLONE_VFORK | U_CLONE_VM);
            }
        }
        if (vslot < 0 && !(cflags & U_CLONE_THREAD) && (cflags & U_CLONE_VM)) {
            u_atomic_store32_rel(&g_state.clone_vm_shared, 1U);
        }

        uint64_t guest_sigmask = sigsys_guest_sigmask_from_uctx(uctx);
#if defined(__aarch64__)
        uint64_t *frame = (uint64_t *)(((uintptr_t)a1 & ~(uintptr_t)15U) - 288U);
        frame[0] = 0ULL;
        for (int i = 1; i < 31; i++) {
            frame[i] = regs[i];
        }
        frame[31] = regs[32];
        frame[32] = (uint64_t)(uintptr_t)a1;
        frame[33] = guest_sigmask;
        frame[34] = (uint64_t)vfork_ss_ptr;
        ret = raw_clone_trampoline((long)cflags, (long)(uintptr_t)frame, a2, a3, a4);
#elif defined(__x86_64__)
        uint64_t *frame = (uint64_t *)(((uintptr_t)a1 & ~(uintptr_t)15U) - 128U);
        frame[0]  = gregs[U_X64_REG_RBX];
        frame[1]  = gregs[U_X64_REG_RBP];
        frame[2]  = gregs[U_X64_REG_R12];
        frame[3]  = gregs[U_X64_REG_R13];
        frame[4]  = gregs[U_X64_REG_R14];
        frame[5]  = gregs[U_X64_REG_R15];
        frame[6]  = gregs[U_X64_REG_RDI];
        frame[7]  = gregs[U_X64_REG_RSI];
        frame[8]  = gregs[U_X64_REG_RDX];
        frame[9]  = gregs[U_X64_REG_R8];
        frame[10] = gregs[U_X64_REG_R9];
        frame[11] = gregs[U_X64_REG_R10];
        frame[12] = gregs[U_X64_REG_RIP];
        frame[13] = (uint64_t)(uintptr_t)a1;
        frame[14] = guest_sigmask;
        frame[15] = (uint64_t)vfork_ss_ptr;
        ret = raw_clone_trampoline((long)cflags, (long)(uintptr_t)frame, a2, a3, a4);
#elif defined(__arm__)
        uint32_t *frame = (uint32_t *)(((uintptr_t)a1 & ~(uintptr_t)7U) - 72U);
        frame[0] = 0U;
        for (int i = 1; i < 12; i++) {
            frame[i] = sc_regs[U_ARM_SC_R0 + i];
        }
        frame[12] = sc_regs[U_ARM_SC_LR];
        uint32_t guest_pc = sc_regs[U_ARM_SC_PC];
        if (sc_regs[U_ARM_SC_CPSR] & 0x20U) {
            guest_pc |= 1U; /* Preserve Thumb execution mode on bx */
        }
        frame[13] = guest_pc;
        frame[14] = (uint32_t)(uintptr_t)a1;
        frame[15] = (uint32_t)(guest_sigmask & 0xffffffffULL);
        frame[16] = (uint32_t)(guest_sigmask >> 32);
        frame[17] = (uint32_t)vfork_ss_ptr;
        ret = raw_clone_trampoline((long)cflags, (long)(uintptr_t)frame, a2, a3, a4);
#endif
        if (vslot >= 0) {
            if (ret > 0) {
                ulexec_reap_scratch_for_pid((uint32_t)ret);
            }
            if (g_vfork_mmap_bufs[vslot] != NULL) {
                raw_syscall(U_NR_munmap, (long)(uintptr_t)g_vfork_mmap_bufs[vslot],
                            (long)g_vfork_mmap_szs[vslot], 0, 0, 0, 0);
                g_vfork_mmap_bufs[vslot] = NULL;
                g_vfork_mmap_szs[vslot]  = 0U;
            }
            u_atomic_store32_rel(&g_vfork_parent_pids[vslot], 0U);
            (void)u_atomic_add32_acqrel(&g_state.vfork_active, (uint32_t)-1);
            u_atomic_store32_rel(&g_vfork_slot_busy[vslot], 0U);
        }
    } else {
        if ((cflags & (U_CLONE_VFORK | U_CLONE_VM)) && !(cflags & U_CLONE_THREAD)) {
            cflags &= ~(U_CLONE_VFORK | U_CLONE_VM);
        }
        uint32_t pre_pid = 0U, pre_tid = 0U;
        int track_ibpf = (!(cflags & U_CLONE_THREAD) &&
                          u_atomic_load32_acq(&g_inner_bpf_count) != 0U) ? 1 : 0;
        if (track_ibpf) {
            pre_pid = u_host_pid();
            pre_tid = u_host_tid();
        }
        ret = raw_syscall(U_NR_clone, (long)cflags, 0, a2, a3, a4, a5);
        if (ret == 0 && track_ibpf) {
            seccomp_chain_on_fork(pre_pid, pre_tid);
        }
    }
    if (pslot >= 0) {
        if (ret > 0) {
            lmkd_procs_commit_slot(pslot, (uint32_t)ret);
        } else if (ret < 0) {
            lmkd_procs_commit_slot(pslot, 0U);
        }
    }
    if (ret > 0 && !(cflags & U_CLONE_THREAD) && vslot < 0) {
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            persist_self_vcred_for_pid((int32_t)ret, 0);
        }
        if (g_state.cfg.flags & ULEXEC_FLAG_VPROC) {
            vproc_persist_meta_for_pid((int32_t)ret);
        }
    }
    return ret;
}

#if defined(__x86_64__) || defined(__arm__)
static __attribute__((noinline)) long handle_fork_legacy(void) {
    int fpslot = -2;
    if (g_state.lmkd_max_procs > 0U) {
        fpslot = lmkd_procs_acquire_slot();
        if (fpslot == -U_EAGAIN) {
            return -U_EAGAIN;
        }
    }
    uint32_t pre_pid = 0U, pre_tid = 0U;
    int track_ibpf = (u_atomic_load32_acq(&g_inner_bpf_count) != 0U) ? 1 : 0;
    if (track_ibpf) {
        pre_pid = u_host_pid();
        pre_tid = u_host_tid();
    }
    /* Safe COW fork semantics so sigaltstack is never corrupted. */
    long ret = raw_syscall(U_NR_clone, 17L /* SIGCHLD */, 0, 0, 0, 0, 0);
    if (ret == 0 && track_ibpf) {
        seccomp_chain_on_fork(pre_pid, pre_tid);
    }
    if (fpslot >= 0) {
        if (ret > 0) {
            lmkd_procs_commit_slot(fpslot, (uint32_t)ret);
        } else if (ret < 0) {
            lmkd_procs_commit_slot(fpslot, 0U);
        }
    }
    if (ret > 0) {
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            persist_self_vcred_for_pid((int32_t)ret, 0);
        }
        if (g_state.cfg.flags & ULEXEC_FLAG_VPROC) {
            vproc_persist_meta_for_pid((int32_t)ret);
        }
    }
    return ret;
}
#endif

/* Outlined uname field spoofer (keeps sigsys_handler stack frame <= 168 B). */
static __attribute__((noinline)) void sigsys_apply_uts_spoof(uintptr_t uts_addr) {
    char *base = (char *)uts_addr;
    if (g_state.virt_uts_sysname[0] != '\0') {
        u_memset(base + 0, 0, U_UTS_REL_SIZE);
        u_strcpy_safe(base + 0, U_UTS_REL_SIZE, g_state.virt_uts_sysname);
    }
    char *node = base + 65;
    if (g_state.virt_hostname[0] != '\0') {
        u_memset(node, 0, U_UTS_REL_SIZE);
        u_strcpy_safe(node, U_UTS_REL_SIZE, g_state.virt_hostname);
    } else if (u_strcmp(node, "localhost") == 0 || node[0] == '\0') {
        u_memset(node, 0, U_UTS_REL_SIZE);
        u_strcpy_safe(node, U_UTS_REL_SIZE, "uproot");
    }
    if (g_state.cfg.uts_release[0] != '\0') {
        char *rel = base + U_UTS_REL_OFFSET;
        u_memset(rel, 0, U_UTS_REL_SIZE);
        u_strcpy_safe(rel, U_UTS_REL_SIZE, g_state.cfg.uts_release);
    }
    if (g_state.virt_uts_version[0] != '\0') {
        char *ver = base + 195;
        u_memset(ver, 0, U_UTS_REL_SIZE);
        u_strcpy_safe(ver, U_UTS_REL_SIZE, g_state.virt_uts_version);
    }
    if (g_state.virt_uts_machine[0] != '\0') {
        char *mach = base + 260;
        u_memset(mach, 0, U_UTS_REL_SIZE);
        u_strcpy_safe(mach, U_UTS_REL_SIZE, g_state.virt_uts_machine);
    }
    if (g_state.virt_uts_domainname[0] != '\0') {
        char *dom = base + 325;
        u_memset(dom, 0, U_UTS_REL_SIZE);
        u_strcpy_safe(dom, U_UTS_REL_SIZE, g_state.virt_uts_domainname);
    }
}

/* Non-FAKE_ROOT Linux compat: Android zygote seccomp blocks SYS_setuid with
 * SIGSYS (-> -ENOSYS). Identity no-op setuid(getuid()) must succeed per POSIX
 * (unblocks non-root iputils-ping without -0); other UIDs return -EPERM. */
static __attribute__((noinline)) long sigsys_nonfakeroot_setuid(long a0) {
    if ((g_state.virt_ns_mask & U_CLONE_NEWUSER) &&
        (uint32_t)a0 == g_state.virt_uid && (uint32_t)a0 == g_state.virt_euid) {
        return 0;
    }
    long ret = raw_syscall(U_NR_setuid, a0, 0, 0, 0, 0, 0);
    if (ret == -U_ENOSYS) {
        uint32_t ruid  = (uint32_t)raw_syscall(U_NR_getuid, 0, 0, 0, 0, 0, 0);
        uint32_t reuid = (uint32_t)raw_syscall(U_NR_geteuid, 0, 0, 0, 0, 0, 0);
        if ((uint32_t)a0 == ruid && (uint32_t)a0 == reuid) {
            return 0;
        }
        return -U_EPERM;
    }
    return ret;
}

/* =========================================================================
 * Main SIGSYS Trap Dispatcher (Async-Signal-Safe, Tiny Stack Frame)
 * ========================================================================= */
static void sigsys_handler(int sig, void *info, void *uctx) {
    (void)sig;
    (void)info;

    /* NOTE: Do NOT toggle global g_sud_selector inside sigsys_handler!
     * All syscalls made here run via raw_syscall() / raw_clone_trampoline() inside
     * .trampoline [ULEXEC_TRAMPOLINE_VA, +page_size), and rt_sigreturn runs via
     * kernel/vDSO (AArch64) or ulexec_sigreturn_restorer in .trampoline (x86_64/ARMv7).
     * Keeping g_sud_selector == 1 constant eliminates the multi-thread race. */

#if defined(__aarch64__)
    uint64_t *regs = (uint64_t *)(void *)((uint8_t *)uctx + U_UCTX_REGS_OFFSET);
    /* Guard against infinite SIGSYS recursion when Android's parent seccomp filter
     * traps an unhandled syscall executed from our own raw_syscall trampoline
     * (e.g. set_robust_list on glibc). On AArch64 sigcontext, regs[31]=sp, regs[32]=pc. */
    if (regs[32] == (uint64_t)(uintptr_t)raw_syscall_svc_end) {
        regs[0] = (uint64_t)(long)(-U_ENOSYS);
        return;
    }

    long nr = (long)regs[8];
    long a0 = (long)regs[0];
    long a1 = (long)regs[1];
    long a2 = (long)regs[2];
    long a3 = (long)regs[3];
    long a4 = (long)regs[4];
    long a5 = (long)regs[5];
#elif defined(__x86_64__)
    uint64_t *gregs = (uint64_t *)(void *)((uint8_t *)uctx + U_UCTX_GREGS_OFFSET);
    if (gregs[U_X64_REG_RIP] == (uint64_t)(uintptr_t)raw_syscall_svc_end) {
        gregs[U_X64_REG_RAX] = (uint64_t)(long)(-U_ENOSYS);
        return;
    }

    long nr = (long)gregs[U_X64_REG_RAX];
    long a0 = (long)gregs[U_X64_REG_RDI];
    long a1 = (long)gregs[U_X64_REG_RSI];
    long a2 = (long)gregs[U_X64_REG_RDX];
    long a3 = (long)gregs[U_X64_REG_R10];
    long a4 = (long)gregs[U_X64_REG_R8];
    long a5 = (long)gregs[U_X64_REG_R9];
#elif defined(__arm__)
    uint32_t *sc_regs = (uint32_t *)(void *)((uint8_t *)uctx + U_UCTX_SC_OFFSET);
    if (sc_regs[U_ARM_SC_PC] == (uint32_t)(uintptr_t)raw_syscall_svc_end) {
        sc_regs[U_ARM_SC_R0] = (uint32_t)(long)(-U_ENOSYS);
        return;
    }

    long nr = (long)sc_regs[U_ARM_SC_R7];
    long a0 = (long)sc_regs[U_ARM_SC_R0];
    long a1 = (long)sc_regs[U_ARM_SC_R1];
    long a2 = (long)sc_regs[U_ARM_SC_R2];
    long a3 = (long)sc_regs[U_ARM_SC_R3];
    long a4 = (long)sc_regs[U_ARM_SC_R4];
    long a5 = (long)sc_regs[U_ARM_SC_R5];
#endif

    /* Guard 2 (MUST come AFTER Guard 1 raw_syscall_svc_end!):
     * Fast 0-syscall check for stacked inner seccomp-BPF & guest SIGSYS chaining. */
    if (u_atomic_load32_acq(&g_guest_sigsys_installed) != 0U ||
        u_atomic_load32_acq(&g_inner_bpf_count) != 0U) {
        if (sigsys_handle_inner_seccomp(sig, info, uctx)) {
            return;
        }
    }

    long ret = -U_ENOSYS;
    if (sigsys_try_dispatch_hot(nr, a0, a1, a2, a3, a4, uctx, &ret) ||
        sigsys_try_dispatch_blocking(nr, uctx, &ret)) {
#if defined(__aarch64__)
        regs[0] = (uint64_t)ret;
#elif defined(__x86_64__)
        gregs[U_X64_REG_RAX] = (uint64_t)ret;
#elif defined(__arm__)
        sc_regs[U_ARM_SC_R0] = (uint32_t)ret;
#endif
        return;
    }

    ulexec_scratch_t *sc = NULL;

    switch (nr) {
    /* ---- Phase 3A fast-svc patching (AArch64) + Feature #23 noexec dlopen() copy-load ---- */
#if defined(__arm__)
    case U_NR_mmap2:
#else
    case U_NR_mmap:
#endif
        ret = handle_mmap_trap(a0, a1, a2, a3, a4, a5);
        break;

    /* ---- Self-protection & Wave 2 #8 Guest SIGSYS Save/Readback ---- */
    case U_NR_rt_sigaction:
        if ((int)a0 == U_SIGSYS) {
            if (a3 != 8) {
                ret = -U_EINVAL;
                break;
            }
            if (a2 != 0) {
                u_memcpy((void *)(uintptr_t)a2, &g_guest_sigsys_act,
                         sizeof(g_guest_sigsys_act));
            }
            if (a1 != 0 && !sigsys_is_vfork_child()) {
                u_memcpy(&g_guest_sigsys_act, (const void *)(uintptr_t)a1,
                         sizeof(g_guest_sigsys_act));
                u_atomic_store32_rel(&g_guest_sigsys_installed,
                    (g_guest_sigsys_act.sa_handler_fn != NULL) ? 1U : 0U);
            }
            ret = 0;
        } else if (a1 != 0 && a3 == 8) {
            /* Strip SIGSYS from act->sa_mask so handlers installed with sigfillset()
             * (OpenSSL SIGILL, musl SIGRT_1 synccall, Go/JVM handlers) never mask SIGSYS. */
            u_kernel_sigaction_t ksa;
            u_memcpy(&ksa, (const void *)(uintptr_t)a1, sizeof(ksa));
#if defined(__arm__)
            ksa.sa_mask_lo &= ~(1U << (U_SIGSYS - 1));
#else
            ksa.sa_mask &= ~(1ULL << (U_SIGSYS - 1));
#endif
            ret = raw_syscall(U_NR_rt_sigaction, a0, (long)(uintptr_t)&ksa, a2, a3, a4, a5);
            if (ret == 0 && a0 >= 1 && a0 <= 64 && !sigsys_is_vfork_child()) {
                uint64_t bit = 1ULL << (unsigned int)(a0 - 1);
                if ((uintptr_t)ksa.sa_handler_fn > 1U) {
                    g_guest_caught_sigmask |= bit;
                } else {
                    g_guest_caught_sigmask &= ~bit;
                }
            }
        } else {
            ret = raw_syscall(U_NR_rt_sigaction, a0, a1, a2, a3, a4, a5);
        }
        break;

    case U_NR_rt_sigprocmask: {
        /* CRITICAL Linux rt_sigreturn semantics: returning from SIGSYS restores
         * ucontext->uc_sigmask into the kernel, overwriting any rt_sigprocmask()
         * syscall made inside the handler! We MUST read and update uc_sigmask
         * directly so rt_sigreturn atomically installs it while keeping
         * SIGSYS (bit 30), SIGKILL (bit 8), and SIGSTOP (bit 18) unblocked. */
        if (a3 != 8) {
            ret = -U_EINVAL;
            break;
        }
        uint8_t *uc_mask_ptr = (uint8_t *)uctx + U_UCTX_SIGMASK_OFFSET;
        uint64_t cur = 0;
        u_memcpy(&cur, uc_mask_ptr, sizeof(cur));
        if (a2 != 0) {
            u_memcpy((void *)(uintptr_t)a2, &cur, sizeof(cur));
        }
        if (a1 != 0) {
            uint64_t req = 0;
            u_memcpy(&req, (const void *)(uintptr_t)a1, sizeof(req));
            const uint64_t uncatchable = (1ULL << (U_SIGSYS - 1)) |
                                         (1ULL << (9 - 1)) |
                                         (1ULL << (19 - 1));
            uint64_t next = cur;
            if (a0 == 0 /* SIG_BLOCK */) {
                next = (cur | req) & ~uncatchable;
            } else if (a0 == 1 /* SIG_UNBLOCK */) {
                next = cur & ~req;
            } else if (a0 == 2 /* SIG_SETMASK */) {
                next = req & ~uncatchable;
            } else {
                ret = -U_EINVAL;
                break;
            }
            u_memcpy(uc_mask_ptr, &next, sizeof(next));
        }
        ret = 0;
        break;
    }

    case U_NR_clone:
        ret = handle_clone(uctx, a0, a1, a2, a3, a4, a5);
        break;

#if defined(__x86_64__) || defined(__arm__)
    case U_NR_fork:
    case U_NR_vfork:
        ret = handle_fork_legacy();
        break;
#endif

    case U_NR_set_robust_list:
        ret = -U_ENOSYS;
        break;

    case U_NR_close:
        if (sigsys_is_internal_fd((int)a0)) {
            ret = -U_EBADF;
        } else if (sigsys_is_vfork_child()) {
            ret = raw_syscall(U_NR_close, a0, 0, 0, 0, 0, 0);
        } else {
            ret = sigsys_close_fd((int)a0);
        }
        break;

    case U_NR_dup:
        if (sigsys_is_internal_fd((int)a0)) {
            ret = -U_EBADF;
        } else if (vdrm_is_fd((int)a0)) {
            ret = vdrm_dup_fd((int)a0, 0);
        } else if (!sigsys_is_vfork_child() && vproc_is_dev_full_fd((int)a0)) {
            ret = vproc_dup_dev_full_fd((int)a0, 0L, 0);
            if (ret >= 0 && !ulexec_is_cg_fd((int)ret)) {
                seccomp_install_dev_full_oob_trap();
            }
        } else if (!sigsys_is_vfork_child() && vfs_overlay_active()) {
            ret = vfs_overlay_dup_dir_fd((int)a0, 0L, 0);
            if (ret >= 0) {
                vnet_on_fd_dup((int)a0, (int)ret);
                vproc_on_fd_dup((int)a0, (int)ret);
                vfs_inotify_on_fd_dup((int)a0, (int)ret);
                if (!ulexec_is_ovl_dir_band_fd((int)ret) && vfs_overlay_is_tracked_dir((int)ret)) {
                    seccomp_install_ovl_dir_oob_lseek_trap();
                }
            }
        } else {
            ret = sigsys_enforce_virt_nofile_fd(raw_syscall(U_NR_dup, a0, 0, 0, 0, 0, 0));
            if (ret >= 0 && !sigsys_is_vfork_child()) {
                vnet_on_fd_dup((int)a0, (int)ret);
                vfs_overlay_on_fd_dup((int)a0, (int)ret);
                vproc_on_fd_dup((int)a0, (int)ret);
                vfs_inotify_on_fd_dup((int)a0, (int)ret);
            }
        }
        break;

    case U_NR_dup3:
        if (sigsys_is_internal_fd((int)a0) || sigsys_is_internal_fd((int)a1) ||
            (g_state.virt_nofile_active && (a1 < 0 || (uint64_t)a1 >= g_state.virt_nofile_cur))) {
            ret = -U_EBADF;
        } else {
            if (a0 != a1 && !sigsys_is_vfork_child()) {
                vproc_before_fd_overwrite((int)a1);
            }
            ret = raw_syscall(U_NR_dup3, a0, a1, a2, 0, 0, 0);
            if (ret >= 0 && !sigsys_is_vfork_child()) {
                vnet_on_fd_dup((int)a0, (int)a1);
                vfs_overlay_on_fd_dup((int)a0, (int)a1);
                vproc_on_fd_dup((int)a0, (int)a1);
                vfs_inotify_on_fd_dup((int)a0, (int)a1);
                if (!ulexec_is_cg_fd((int)a1) && vproc_is_dev_full_fd((int)a1)) {
                    seccomp_install_dev_full_oob_trap();
                }
                if (!ulexec_is_ovl_dir_band_fd((int)a1) && vfs_overlay_is_tracked_dir((int)a1)) {
                    seccomp_install_ovl_dir_oob_lseek_trap();
                }
            }
        }
        break;

#if defined(__x86_64__) || defined(__arm__)
    case U_NR_dup2:
        if (sigsys_is_internal_fd((int)a0) || sigsys_is_internal_fd((int)a1) ||
            (g_state.virt_nofile_active && (a1 < 0 || (uint64_t)a1 >= g_state.virt_nofile_cur))) {
            ret = -U_EBADF;
        } else {
            if (a0 != a1 && !sigsys_is_vfork_child()) {
                vproc_before_fd_overwrite((int)a1);
            }
            ret = raw_syscall(U_NR_dup2, a0, a1, 0, 0, 0, 0);
            if (ret >= 0 && !sigsys_is_vfork_child()) {
                vnet_on_fd_dup((int)a0, (int)a1);
                vfs_overlay_on_fd_dup((int)a0, (int)a1);
                vproc_on_fd_dup((int)a0, (int)a1);
                vfs_inotify_on_fd_dup((int)a0, (int)a1);
                if (!ulexec_is_cg_fd((int)a1) && vproc_is_dev_full_fd((int)a1)) {
                    seccomp_install_dev_full_oob_trap();
                }
                if (!ulexec_is_ovl_dir_band_fd((int)a1) && vfs_overlay_is_tracked_dir((int)a1)) {
                    seccomp_install_ovl_dir_oob_lseek_trap();
                }
            }
        }
        break;
#endif

    case U_NR_fcntl:
#if defined(__arm__)
    case U_NR_fcntl64:
#endif
        if ((unsigned int)a1 == (unsigned int)U_F_DUPFD ||
            (unsigned int)a1 == (unsigned int)U_F_DUPFD_CLOEXEC) {
            if (sigsys_is_internal_fd((int)a0)) {
                ret = -U_EBADF;
            } else if (g_state.virt_nofile_active &&
                       (a2 < 0 || (uint64_t)a2 >= g_state.virt_nofile_cur)) {
                ret = -U_EINVAL;
            } else if (vdrm_is_fd((int)a0)) {
                ret = vdrm_dup_fd((int)a0,
                                  ((unsigned int)a1 == (unsigned int)U_F_DUPFD_CLOEXEC) ? 1 : 0);
            } else if (!sigsys_is_vfork_child() && vproc_is_dev_full_fd((int)a0)) {
                ret = vproc_dup_dev_full_fd((int)a0, a2,
                                            ((unsigned int)a1 == (unsigned int)U_F_DUPFD_CLOEXEC) ? 1 : 0);
                if (ret >= 0 && !ulexec_is_cg_fd((int)ret)) {
                    seccomp_install_dev_full_oob_trap();
                }
            } else if (!sigsys_is_vfork_child() && vfs_overlay_active()) {
                ret = vfs_overlay_dup_dir_fd((int)a0, a2,
                                             ((unsigned int)a1 == (unsigned int)U_F_DUPFD_CLOEXEC) ? 1 : 0);
                if (ret >= 0) {
                    vnet_on_fd_dup((int)a0, (int)ret);
                    vproc_on_fd_dup((int)a0, (int)ret);
                    vfs_inotify_on_fd_dup((int)a0, (int)ret);
                    if (!ulexec_is_ovl_dir_band_fd((int)ret) && vfs_overlay_is_tracked_dir((int)ret)) {
                        seccomp_install_ovl_dir_oob_lseek_trap();
                    }
                }
            } else {
                ret = sigsys_enforce_virt_nofile_fd(raw_syscall(nr, a0, a1, a2, 0, 0, 0));
                if (ret >= 0 && !sigsys_is_vfork_child()) {
                    vnet_on_fd_dup((int)a0, (int)ret);
                    vfs_overlay_on_fd_dup((int)a0, (int)ret);
                    vproc_on_fd_dup((int)a0, (int)ret);
                    vfs_inotify_on_fd_dup((int)a0, (int)ret);
                }
            }
        } else if (g_state.active_tier == ULEXEC_TIER_SUD) {
            ret = sigsys_raw_syscall_unmasked(nr, uctx);
        } else {
            ret = raw_syscall(nr, a0, a1, a2, 0, 0, 0);
        }
        break;

    case U_NR_prlimit64:
        ret = handle_prlimit64((int32_t)a0, (unsigned int)a1, a2, a3);
        break;

#if defined(U_NR_getrlimit)
    case U_NR_getrlimit:
        ret = handle_getrlimit_legacy((unsigned int)a0, a1);
        break;
#endif
#if defined(U_NR_ugetrlimit)
    case U_NR_ugetrlimit:
        ret = handle_getrlimit_legacy((unsigned int)a0, a1);
        break;
#endif
#if defined(U_NR_setrlimit)
    case U_NR_setrlimit:
        ret = handle_setrlimit_legacy((unsigned int)a0, a1);
        break;
#endif

    case U_NR_getdents64: {
        long vm_gd = 0;
        if (vmnt_try_getdents64((int)a0, a1, a2, &vm_gd)) {
            ret = vm_gd;
            break;
        }
        if (vproc_has_active_cg_dirs()) {
            long vr = vproc_try_getdents64((int)a0, (void *)(uintptr_t)a1, (size_t)a2);
            if (vr != -U_ENOENT) {
                ret = vr;
                break;
            }
        }
        ret = vfs_getdents64_filtered((int)a0, (void *)(uintptr_t)a1, (size_t)a2);
        break;
    }

#if defined(__x86_64__) || defined(__arm__)
    case U_NR_getdents: {
        long vm_gd = 0;
        if (vmnt_try_getdents((int)a0, a1, a2, &vm_gd)) {
            ret = vm_gd;
            break;
        }
        if (vproc_has_active_cg_dirs()) {
            long vr = vproc_try_getdents((int)a0, (void *)(uintptr_t)a1, (size_t)a2);
            if (vr != -U_ENOENT) {
                ret = vr;
                break;
            }
        }
        ret = vfs_getdents_filtered((int)a0, (void *)(uintptr_t)a1, (size_t)a2);
        break;
    }
#endif

    case U_NR_lseek: {
        long vm_ls = 0;
        if (vmnt_try_lseek((int)a0, (int64_t)a1, (int)a2, &vm_ls)) {
            ret = vm_ls;
        } else if (vproc_has_active_cg_dirs() && vproc_is_tracked_cg_dir((int)a0)) {
            ret = (long)vproc_try_lseek((int)a0, (int64_t)a1, (int)a2);
        } else if (vfs_overlay_is_tracked_dir((int)a0)) {
            ret = (long)vfs_overlay_lseek((int)a0, (int64_t)a1, (int)a2);
        } else {
            ret = raw_syscall(U_NR_lseek, a0, a1, a2, 0, 0, 0);
        }
        break;
    }

#if defined(__arm__)
    case U_NR__llseek:
        ret = handle_arm_ovl_llseek(a0, a1, a2, a3, a4);
        break;
#endif

    case U_NR_close_range:
        ret = handle_close_range((unsigned int)a0, (unsigned int)a1, (unsigned int)a2);
        break;

    case U_NR_openat2:
        ret = handle_openat2((int)a0, a1, a2, (size_t)a3, uctx);
        break;

    /* ---- Forward-compat polyfills ---- */
    case U_NR_clone3:
    case U_NR_rseq:
    case U_NR_io_uring_setup:
    case U_NR_io_uring_enter:
    case U_NR_io_uring_register:
    case U_NR_epoll_pwait2:
    case U_NR_landlock_create_ruleset:
    case U_NR_landlock_add_rule:
    case U_NR_landlock_restrict_self:
    case U_NR_futex_waitv:
    case U_NR_mq_open:
    case U_NR_open_tree:
    case U_NR_move_mount:
    case U_NR_fsopen:
    case U_NR_fsconfig:
    case U_NR_fsmount:
    case U_NR_fspick:
    case U_NR_mount_setattr:
    case U_NR_statmount:
    case U_NR_listmount:
    case U_NR_mseal:
#ifdef U_NR_memfd_secret
    case U_NR_memfd_secret:
#endif
        ret = -U_ENOSYS;
        break;

    /* ---- Feature #18: Graceful sched_setparam / sched_setscheduler ---- */
    case U_NR_sched_setparam:
        ret = handle_sched_set(U_NR_sched_setparam, a0, a1, 0);
        break;

    case U_NR_sched_setscheduler:
        ret = handle_sched_set(U_NR_sched_setscheduler, a0, a1, a2);
        break;

    /* ---- Wave 3A #27: Anti-LMKD sysinfo & CPU pin/count clamps ---- */
    case U_NR_sysinfo:
        ret = handle_sysinfo(a0);
        break;

    case U_NR_sched_setaffinity:
        ret = handle_sched_setaffinity(a0, a1, a2);
        break;

    case U_NR_sched_getaffinity:
        ret = handle_sched_getaffinity(a0, a1, a2);
        break;

    /* ---- Fake-root virtual POSIX credentials & privileges ---- */
    /* Note: getuid/geteuid/getgid/getegid are dispatched in sigsys_try_dispatch_hot(). */
    case U_NR_getresuid:
        if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
            (g_state.virt_ns_mask & U_CLONE_NEWUSER)) {
            if (!a0 || !a1 || !a2) {
                ret = -U_EFAULT;
            } else {
                u_memcpy((void *)(uintptr_t)a0, &g_state.virt_uid, sizeof(uint32_t));
                u_memcpy((void *)(uintptr_t)a1, &g_state.virt_euid, sizeof(uint32_t));
                u_memcpy((void *)(uintptr_t)a2, &g_state.virt_suid, sizeof(uint32_t));
                ret = 0;
            }
        } else {
            ret = raw_syscall(nr, a0, a1, a2, 0, 0, 0);
        }
        break;

    case U_NR_getresgid:
        if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) ||
            (g_state.virt_ns_mask & U_CLONE_NEWUSER)) {
            if (!a0 || !a1 || !a2) {
                ret = -U_EFAULT;
            } else {
                u_memcpy((void *)(uintptr_t)a0, &g_state.virt_gid, sizeof(uint32_t));
                u_memcpy((void *)(uintptr_t)a1, &g_state.virt_egid, sizeof(uint32_t));
                u_memcpy((void *)(uintptr_t)a2, &g_state.virt_sgid, sizeof(uint32_t));
                ret = 0;
            }
        } else {
            ret = raw_syscall(nr, a0, a1, a2, 0, 0, 0);
        }
        break;

    case U_NR_setuid:
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            uint32_t u = (uint32_t)a0;
            uint32_t old_r = g_state.virt_uid;
            uint32_t old_e = g_state.virt_euid;
            uint32_t old_s = g_state.virt_suid;
            if (u == ~0U) {
                ret = -U_EINVAL;
            } else if ((sigsys_cur_cap_eff() & (1ULL << 7 /* CAP_SETUID */)) != 0ULL) {
                g_state.virt_uid = g_state.virt_euid = g_state.virt_suid = g_state.virt_fsuid = u;
                sigsys_caps_on_uid_change(old_r, old_e, old_s);
                persist_self_vcred();
                ret = 0;
            } else if (u == old_r || u == old_e || u == old_s) {
                g_state.virt_euid = g_state.virt_fsuid = u;
                sigsys_caps_on_uid_change(old_r, old_e, old_s);
                persist_self_vcred();
                ret = 0;
            } else {
                ret = -U_EPERM;
            }
        } else {
            ret = sigsys_nonfakeroot_setuid(a0);
        }
        break;

    case U_NR_setgid:
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            uint32_t g = (uint32_t)a0;
            if (g == ~0U) {
                ret = -U_EINVAL;
            } else if ((sigsys_cur_cap_eff() & (1ULL << 6 /* CAP_SETGID */)) != 0ULL) {
                g_state.virt_gid = g_state.virt_egid = g_state.virt_sgid = g_state.virt_fsgid = g;
                persist_self_vcred();
                ret = 0;
            } else if (g == g_state.virt_gid || g == g_state.virt_egid || g == g_state.virt_sgid) {
                g_state.virt_egid = g_state.virt_fsgid = g;
                persist_self_vcred();
                ret = 0;
            } else {
                ret = -U_EPERM;
            }
        } else {
            ret = raw_syscall(nr, a0, 0, 0, 0, 0, 0);
        }
        break;

    case U_NR_setreuid:
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            uint32_t r = (uint32_t)a0;
            uint32_t e = (uint32_t)a1;
            uint32_t old_r = g_state.virt_uid;
            uint32_t old_e = g_state.virt_euid;
            uint32_t old_s = g_state.virt_suid;
            if ((sigsys_cur_cap_eff() & (1ULL << 7 /* CAP_SETUID */)) == 0ULL) {
                if ((r != ~0U && r != old_r && r != old_e) ||
                    (e != ~0U && e != old_r && e != old_e && e != old_s)) {
                    ret = -U_EPERM;
                    break;
                }
            }
            uint32_t new_r = (r != ~0U) ? r : old_r;
            uint32_t new_e = (e != ~0U) ? e : old_e;
            g_state.virt_uid   = new_r;
            g_state.virt_euid  = new_e;
            g_state.virt_fsuid = new_e;
            if (r != ~0U || (e != ~0U && e != old_r)) {
                g_state.virt_suid = new_e;
            }
            sigsys_caps_on_uid_change(old_r, old_e, old_s);
            persist_self_vcred();
            ret = 0;
        } else {
            ret = raw_syscall(nr, a0, a1, 0, 0, 0, 0);
        }
        break;

    case U_NR_setregid:
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            uint32_t r = (uint32_t)a0;
            uint32_t e = (uint32_t)a1;
            uint32_t old_r = g_state.virt_gid;
            uint32_t old_e = g_state.virt_egid;
            uint32_t old_s = g_state.virt_sgid;
            if ((sigsys_cur_cap_eff() & (1ULL << 6 /* CAP_SETGID */)) == 0ULL) {
                if ((r != ~0U && r != old_r && r != old_e) ||
                    (e != ~0U && e != old_r && e != old_e && e != old_s)) {
                    ret = -U_EPERM;
                    break;
                }
            }
            uint32_t new_r = (r != ~0U) ? r : old_r;
            uint32_t new_e = (e != ~0U) ? e : old_e;
            g_state.virt_gid   = new_r;
            g_state.virt_egid  = new_e;
            g_state.virt_fsgid = new_e;
            if (r != ~0U || (e != ~0U && e != old_r)) {
                g_state.virt_sgid = new_e;
            }
            persist_self_vcred();
            ret = 0;
        } else {
            ret = raw_syscall(nr, a0, a1, 0, 0, 0, 0);
        }
        break;

    case U_NR_setresuid:
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            uint32_t r = (uint32_t)a0;
            uint32_t e = (uint32_t)a1;
            uint32_t s = (uint32_t)a2;
            uint32_t old_r = g_state.virt_uid;
            uint32_t old_e = g_state.virt_euid;
            uint32_t old_s = g_state.virt_suid;
            if ((sigsys_cur_cap_eff() & (1ULL << 7 /* CAP_SETUID */)) == 0ULL) {
                if ((r != ~0U && r != old_r && r != old_e && r != old_s) ||
                    (e != ~0U && e != old_r && e != old_e && e != old_s) ||
                    (s != ~0U && s != old_r && s != old_e && s != old_s)) {
                    ret = -U_EPERM;
                    break;
                }
            }
            if (r != ~0U) g_state.virt_uid  = r;
            if (e != ~0U) g_state.virt_euid = e;
            if (s != ~0U) g_state.virt_suid = s;
            g_state.virt_fsuid = g_state.virt_euid;
            sigsys_caps_on_uid_change(old_r, old_e, old_s);
            persist_self_vcred();
            ret = 0;
        } else {
            ret = raw_syscall(nr, a0, a1, a2, 0, 0, 0);
        }
        break;

    case U_NR_setresgid:
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            uint32_t r = (uint32_t)a0;
            uint32_t e = (uint32_t)a1;
            uint32_t s = (uint32_t)a2;
            uint32_t old_r = g_state.virt_gid;
            uint32_t old_e = g_state.virt_egid;
            uint32_t old_s = g_state.virt_sgid;
            if ((sigsys_cur_cap_eff() & (1ULL << 6 /* CAP_SETGID */)) == 0ULL) {
                if ((r != ~0U && r != old_r && r != old_e && r != old_s) ||
                    (e != ~0U && e != old_r && e != old_e && e != old_s) ||
                    (s != ~0U && s != old_r && s != old_e && s != old_s)) {
                    ret = -U_EPERM;
                    break;
                }
            }
            if (r != ~0U) g_state.virt_gid  = r;
            if (e != ~0U) g_state.virt_egid = e;
            if (s != ~0U) g_state.virt_sgid = s;
            g_state.virt_fsgid = g_state.virt_egid;
            persist_self_vcred();
            ret = 0;
        } else {
            ret = raw_syscall(nr, a0, a1, a2, 0, 0, 0);
        }
        break;

    case U_NR_sethostname:
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            if (g_state.virt_euid != 0U) {
                ret = -U_EPERM;
            } else if (a1 < 0 || (size_t)a1 >= ULEXEC_MAX_UTS) {
                ret = -U_EINVAL;
            } else if (a1 > 0 && a0 == 0) {
                ret = -U_EFAULT;
            } else {
                if (a1 > 0) {
                    u_memcpy(g_state.virt_hostname, (const void *)(uintptr_t)a0, (size_t)a1);
                }
                g_state.virt_hostname[(size_t)a1] = '\0';
                ret = 0;
            }
        } else {
            ret = raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        }
        break;

    case U_NR_setfsuid:
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            uint32_t old_fs = g_state.virt_fsuid;
            uint32_t u = (uint32_t)a0;
            if (u != ~0U && ((sigsys_cur_cap_eff() & (1ULL << 7 /* CAP_SETUID */)) != 0ULL ||
                             u == g_state.virt_uid || u == g_state.virt_euid ||
                             u == g_state.virt_suid || u == old_fs)) {
                g_state.virt_fsuid = u;
            }
            ret = (long)old_fs;
        } else {
            ret = raw_syscall(nr, a0, 0, 0, 0, 0, 0);
        }
        break;

    case U_NR_setfsgid:
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            uint32_t old_fs = g_state.virt_fsgid;
            uint32_t g = (uint32_t)a0;
            if (g != ~0U && ((sigsys_cur_cap_eff() & (1ULL << 6 /* CAP_SETGID */)) != 0ULL ||
                             g == g_state.virt_gid || g == g_state.virt_egid ||
                             g == g_state.virt_sgid || g == old_fs)) {
                g_state.virt_fsgid = g;
            }
            ret = (long)old_fs;
        } else {
            ret = raw_syscall(nr, a0, 0, 0, 0, 0, 0);
        }
        break;

    case U_NR_getgroups:
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            int sz = (int)a0;
            if (sz < 0) {
                ret = -U_EINVAL;
            } else {
                uint32_t n = g_state.virt_groups_set ? g_state.virt_ngroups : 1U;
                if (n > ULEXEC_MAX_VIRT_GROUPS) {
                    n = ULEXEC_MAX_VIRT_GROUPS;
                }
                if (sz == 0) {
                    ret = (long)n;
                } else if ((uint32_t)sz < n) {
                    ret = -U_EINVAL;
                } else if (n > 0U && a1 == 0) {
                    ret = -U_EFAULT;
                } else {
                    if (g_state.virt_groups_set) {
                        if (n > 0U) {
                            u_memcpy((void *)(uintptr_t)a1, g_state.virt_groups,
                                     (size_t)n * sizeof(uint32_t));
                        }
                    } else {
                        uint32_t defg = g_state.virt_gid;
                        u_memcpy((void *)(uintptr_t)a1, &defg, sizeof(uint32_t));
                    }
                    ret = (long)n;
                }
            }
        } else {
            ret = raw_syscall(nr, a0, a1, 0, 0, 0, 0);
        }
        break;

    case U_NR_setgroups:
        if (g_state.virt_setgroups_deny) {
            ret = -U_EPERM;
        } else if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            int sz = (int)a0;
            if ((sigsys_cur_cap_eff() & (1ULL << 6 /* CAP_SETGID */)) == 0ULL) {
                ret = -U_EPERM;
            } else if (sz < 0 || sz > 65536) {
                ret = -U_EINVAL;
            } else if (sz > 0 && a1 == 0) {
                ret = -U_EFAULT;
            } else {
                uint32_t n = (uint32_t)sz;
                if (n > ULEXEC_MAX_VIRT_GROUPS) {
                    n = ULEXEC_MAX_VIRT_GROUPS;
                }
                if (n > 0U) {
                    u_memcpy(g_state.virt_groups, (const void *)(uintptr_t)a1,
                             (size_t)n * sizeof(uint32_t));
                }
                g_state.virt_ngroups = n;
                g_state.virt_groups_set = 1U;
                ret = 0;
            }
        } else {
            ret = raw_syscall(nr, a0, a1, 0, 0, 0, 0);
        }
        break;

    case U_NR_setdomainname:
        if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            ret = (g_state.virt_euid == 0U) ? 0 : -U_EPERM;
        } else {
            ret = raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        }
        break;

    case U_NR_capget:
        ret = handle_capget(a0, a1);
        break;

    case U_NR_capset:
        ret = handle_capset(a0, a1);
        break;

    case U_NR_prctl:
        ret = handle_prctl(a0, a1, a2, a3, a4, a5);
        break;

    case U_NR_seccomp:
        ret = seccomp_chain_handle_seccomp(a0, a1, a2, sigsys_is_multithreaded());
        if (ret >= 0 && a0 == 1L /* SECCOMP_SET_MODE_FILTER */ &&
            (a1 & (1L << 3) /* SECCOMP_FILTER_FLAG_NEW_LISTENER */) != 0L) {
            ret = sigsys_enforce_virt_nofile_fd(ret);
        }
        break;

    case U_NR_fchmod:
        ret = handle_fchmod((int)a0, a1);
        break;

    case U_NR_fchown:
#if defined(__arm__)
    case U_NR_fchown16:
#endif
        /* Enforce :ro bind mounts & OverlayFS copy-up on fchown(). */
        sc = ulexec_acquire_scratch();
        if (is_fd_on_ro_mount((int)a0, sc)) {
            ret = -U_EROFS;
        } else if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
            uint32_t req_u = (uint32_t)a1;
            uint32_t req_g = (uint32_t)a2;
#if defined(__arm__)
            if (nr == U_NR_fchown16) {
                if ((uint16_t)a1 == 0xffffU) req_u = ~0U;
                if ((uint16_t)a2 == 0xffffU) req_g = ~0U;
            }
#endif
            ret = sigsys_fakeroot_apply_chown(1, (int)a0, NULL, 0, req_u, req_g);
        } else if (sc && vfs_overlay_active()) {
            int cu = vfs_overlay_copy_up_fd((int)a0, 0, 0, sc->path_a, sizeof(sc->path_a));
            if (cu < 0) {
                ret = cu;
            } else if (cu == 1) {
#if defined(__arm__)
                if (nr == U_NR_fchown16) {
                    ret = raw_syscall(U_NR_chown, (long)(uintptr_t)sc->path_a, a1, a2, 0, 0, 0);
                } else {
                    ret = raw_syscall(U_NR_fchownat, U_AT_FDCWD,
                                      (long)(uintptr_t)sc->path_a, a1, a2, 0, 0);
                }
#else
                ret = raw_syscall(U_NR_fchownat, U_AT_FDCWD,
                                  (long)(uintptr_t)sc->path_a, a1, a2, 0, 0);
#endif
            } else {
                ret = raw_syscall(nr, a0, a1, a2, 0, 0, 0);
            }
        } else {
            ret = raw_syscall(nr, a0, a1, a2, 0, 0, 0);
        }
        break;

    case U_NR_ftruncate:
#if defined(__arm__)
    case U_NR_ftruncate64:
#endif
        ret = handle_ftruncate(nr, a0, a1, a2, a3, a4, a5);
        break;

    case U_NR_writev:
    case U_NR_pwrite64:
    case U_NR_pwritev:
    case U_NR_pwritev2:
        ret = handle_vproc_dev_full_write_alt(nr, a0, a1, a2, a3, a4, a5);
        break;

    case U_NR_fsetxattr:
    case U_NR_fremovexattr:
        sc = ulexec_acquire_scratch();
        if (nr == U_NR_fsetxattr && sigsys_is_posix_acl_xattr(a1)) {
            ret = handle_acl_fsetxattr_check((int)a0, sc);
            break;
        }
        /* Enforce :ro bind mounts on fd-based xattr mutations. */
        if (is_fd_on_ro_mount((int)a0, sc)) {
            ret = -U_EROFS;
        } else if (sc && vfs_overlay_active()) {
            int cu = vfs_overlay_copy_up_fd((int)a0, 0, 0, sc->path_a, sizeof(sc->path_a));
            if (cu < 0) {
                ret = cu;
            } else if (cu == 1) {
                long pnr = (nr == U_NR_fsetxattr) ? U_NR_setxattr : U_NR_removexattr;
                ret = raw_syscall(pnr, (long)(uintptr_t)sc->path_a, a1, a2, a3, a4, 0);
            } else {
                ret = raw_syscall(nr, a0, a1, a2, a3, a4, 0);
            }
        } else {
            ret = raw_syscall(nr, a0, a1, a2, a3, a4, 0);
        }
        break;

    case U_NR_mount:
        ret = vmnt_handle_mount((const char *)(uintptr_t)a0,
                                (const char *)(uintptr_t)a1,
                                (const char *)(uintptr_t)a2,
                                (unsigned long)a3,
                                (const void *)(uintptr_t)a4,
                                (sigsys_cur_cap_eff() & (1ULL << 21 /* CAP_SYS_ADMIN */)) != 0ULL);
        break;

    case U_NR_umount2:
        ret = vmnt_handle_umount2((const char *)(uintptr_t)a0,
                                  (int)a1,
                                  (sigsys_cur_cap_eff() & (1ULL << 21 /* CAP_SYS_ADMIN */)) != 0ULL);
        break;

    case U_NR_pivot_root:
        ret = vmnt_handle_pivot_root((const char *)(uintptr_t)a0,
                                     (const char *)(uintptr_t)a1,
                                     (sigsys_cur_cap_eff() & (1ULL << 21 /* CAP_SYS_ADMIN */)) != 0ULL);
        break;

    case U_NR_unshare:
        ret = handle_unshare((unsigned long)a0);
        break;

    case U_NR_setns:
        ret = handle_setns(a0, a1);
        break;

    case U_NR_chroot:
        ret = handle_chroot((const char *)(uintptr_t)a0);
        break;

    /* ---- VFS path syscalls ---- */
    /* Note: openat/faccessat{,2}/newfstatat/fstat/statx/readlinkat are in sigsys_try_dispatch_hot(). */
    case U_NR_mkdirat:
        ret = handle_mkdirat_common((int)a0, (const char *)(uintptr_t)a1, a2);
        break;

    case U_NR_unlinkat:
        ret = handle_unlinkat_common((int)a0, (const char *)(uintptr_t)a1, (int)a2);
        break;

    case U_NR_truncate:
        ret = handle_path_truncate(U_NR_truncate, (const char *)(uintptr_t)a0, a1, 0, 0);
        break;

    case U_NR_statfs:
        ret = handle_statfs(U_NR_statfs, a0, a1, 0);
        break;

    case U_NR_fstatfs:
        ret = handle_fstatfs(U_NR_fstatfs, a0, a1, 0);
        break;

    case U_NR_inotify_init1:
        ret = vfs_inotify_init1((int)a0);
        break;

#ifdef U_NR_inotify_init
    case U_NR_inotify_init:
        ret = vfs_inotify_init1(0);
        break;
#endif

    case U_NR_inotify_add_watch:
        ret = vfs_inotify_add_watch((int)a0, (const char *)(uintptr_t)a1, (uint32_t)a2);
        break;

    case U_NR_inotify_rm_watch:
        ret = vfs_inotify_rm_watch((int)a0, (int)a1);
        break;

    case U_NR_mknodat:
        ret = handle_mknodat_common((int)a0, (const char *)(uintptr_t)a1, a2, a3);
        break;

    case U_NR_fchmodat:
        ret = handle_fchmodat((int)a0, a1, a2);
        break;

    case U_NR_fchmodat2:
        ret = handle_fchmodat2(a0, a1, a2, a3);
        break;

    case U_NR_setxattr:
    case U_NR_lsetxattr:
    case U_NR_removexattr:
    case U_NR_lremovexattr: {
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        int follow = (nr == U_NR_lsetxattr || nr == U_NR_lremovexattr)
                     ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
        ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)a0, follow,
                             sc->path_a, sizeof(sc->path_a),
                             sc->path_b, sizeof(sc->path_b));
        if (ret == 0) {
            if ((nr == U_NR_setxattr || nr == U_NR_lsetxattr) &&
                sigsys_is_posix_acl_xattr(a1)) {
                ret = handle_acl_setxattr_path_check(sc->path_a, sc->path_b,
                                                     (follow == VFS_NOFOLLOW_FINAL) ? 1 : 0);
            } else if (is_ro_target(sc->path_b, sc->path_a)) {
                ret = -U_EROFS;
            } else {
                int cu = vfs_overlay_copy_up_if_lower(sc->path_b, 0,
                                                      sc->path_a, sizeof(sc->path_a));
                ret = (cu < 0) ? cu : raw_syscall(nr, (long)(uintptr_t)sc->path_a,
                                                  a1, a2, a3, a4, 0);
            }
        }
        break;
    }

    case U_NR_getxattr:
    case U_NR_lgetxattr:
        ret = handle_getxattr(nr, a0, a1, a2, a3);
        break;

    case U_NR_fgetxattr:
        ret = handle_fgetxattr(a0, a1, a2, a3);
        break;

    case U_NR_listxattr:
    case U_NR_llistxattr:
        ret = handle_listxattr(nr, a0, a1, a2);
        break;

    case U_NR_flistxattr:
        ret = handle_flistxattr(a0, a1, a2);
        break;

    case U_NR_utimensat:
#if defined(__arm__)
    case U_NR_utimensat_time64:
#endif
    {
        const char *path = (const char *)(uintptr_t)a1;
        int uflags = (int)a3;
        if (!path || ((uflags & U_AT_EMPTY_PATH) && path[0] == '\0')) {
            int allow_fdcwd = (path != NULL) ? 1 : 0;
            sc = ulexec_acquire_scratch();
            if (is_fd_on_ro_mount_at((int)a0, allow_fdcwd, sc)) {
                ret = -U_EROFS;
            } else if (sc && vfs_overlay_active()) {
                int cu = vfs_overlay_copy_up_fd((int)a0, allow_fdcwd, 0,
                                                sc->path_a, sizeof(sc->path_a));
                if (cu < 0) {
                    ret = cu;
                } else if (cu == 1) {
                    ret = raw_syscall(nr, U_AT_FDCWD, (long)(uintptr_t)sc->path_a,
                                      a2, (long)(uflags & ~U_AT_EMPTY_PATH), 0, 0);
                } else {
                    ret = raw_syscall(nr, a0, a1, a2, a3, 0, 0);
                }
            } else {
                ret = raw_syscall(nr, a0, a1, a2, a3, 0, 0);
            }
        } else {
            sc = ulexec_acquire_scratch();
            if (!sc) { ret = -U_ENOMEM; break; }
            int follow = (uflags & U_AT_SYMLINK_NOFOLLOW)
                         ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
            ret = vfs_resolve_at((int)a0, path, follow,
                                 sc->path_a, sizeof(sc->path_a),
                                 sc->path_b, sizeof(sc->path_b));
            if (ret == 0) {
                if (is_ro_target(sc->path_b, sc->path_a)) {
                    ret = -U_EROFS;
                } else {
                    int cu = vfs_overlay_copy_up_if_lower(sc->path_b, 0,
                                                          sc->path_a, sizeof(sc->path_a));
                    ret = (cu < 0) ? cu : raw_syscall(nr, U_AT_FDCWD,
                                                      (long)(uintptr_t)sc->path_a, a2,
                                                      (long)(uflags & ~U_AT_EMPTY_PATH), 0, 0);
                }
            }
        }
        break;
    }

    case U_NR_fchownat: {
        const char *path = (const char *)(uintptr_t)a1;
        int cflags = (int)a4;
        if ((cflags & U_AT_EMPTY_PATH) && (!path || path[0] == '\0')) {
            int allow_fdcwd = (path != NULL) ? 1 : 0;
            sc = ulexec_acquire_scratch();
            if (!sc) { ret = -U_ENOMEM; break; }
            if (is_fd_on_ro_mount_at((int)a0, allow_fdcwd, sc)) {
                ret = -U_EROFS;
            } else if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
                ret = sigsys_fakeroot_apply_chown(1, (int)a0, NULL,
                                                  allow_fdcwd ? U_AT_EMPTY_PATH : 0,
                                                  (uint32_t)a2, (uint32_t)a3);
            } else if (vfs_overlay_active()) {
                int cu = vfs_overlay_copy_up_fd((int)a0, allow_fdcwd, 0,
                                                sc->path_a, sizeof(sc->path_a));
                if (cu < 0) {
                    ret = cu;
                } else if (cu == 1) {
                    ret = raw_syscall(U_NR_fchownat, U_AT_FDCWD,
                                      (long)(uintptr_t)sc->path_a, a2, a3,
                                      (long)(cflags & ~U_AT_EMPTY_PATH), 0);
                } else {
                    ret = raw_syscall(U_NR_fchownat, a0, a1, a2, a3, a4, 0);
                }
            } else {
                ret = raw_syscall(U_NR_fchownat, a0, a1, a2, a3, a4, 0);
            }
        } else {
            sc = ulexec_acquire_scratch();
            if (!sc) { ret = -U_ENOMEM; break; }
            int follow = (cflags & U_AT_SYMLINK_NOFOLLOW)
                         ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
            ret = vfs_resolve_at((int)a0, path, follow,
                                 sc->path_a, sizeof(sc->path_a),
                                 sc->path_b, sizeof(sc->path_b));
            if (ret == 0) {
                if (is_ro_target(sc->path_b, sc->path_a)) {
                    ret = -U_EROFS;
                } else {
                    int cu = vfs_overlay_copy_up_if_lower(sc->path_b, 0,
                                                          sc->path_a, sizeof(sc->path_a));
                    if (cu < 0) {
                        ret = cu;
                    } else if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
                        ret = sigsys_fakeroot_apply_chown(0, -1, sc->path_a, cflags,
                                                          (uint32_t)a2, (uint32_t)a3);
                    } else {
                        ret = raw_syscall(U_NR_fchownat, U_AT_FDCWD,
                                          (long)(uintptr_t)sc->path_a, a2, a3,
                                          (long)(cflags & ~U_AT_EMPTY_PATH), 0);
                    }
                }
            }
        }
        break;
    }

    case U_NR_symlinkat:
        /* Keep symlink target (a0) virtual inside rootfs; translate linkpath (a2) only. */
        ret = handle_symlinkat_common(a0, (int)a1, (const char *)(uintptr_t)a2);
        break;

    case U_NR_linkat:
        ret = vfs_linkat_emulated((int)a0, (const char *)(uintptr_t)a1,
                                  (int)a2, (const char *)(uintptr_t)a3, (int)a4);
        if (ret == 0) {
            vfs_cache_invalidate_paths(0, 0);
        }
        break;

    case U_NR_renameat:
    case U_NR_renameat2:
        ret = handle_rename_common((int)a0, (const char *)(uintptr_t)a1,
                                   (int)a2, (const char *)(uintptr_t)a3,
                                   (nr == U_NR_renameat2) ? (unsigned int)a4 : 0U);
        break;

    case U_NR_chdir:
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                             VFS_FOLLOW_FINAL, sc->path_a, sizeof(sc->path_a),
                             sc->path_b, sizeof(sc->path_b));
        if (ret == 0) {
            if ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) && g_state.virt_euid != 0U) {
                ret = sigsys_nonroot_check_dir_dac(sc->path_b, sc->path_a,
                                                   g_state.virt_euid, g_state.virt_egid, 1);
            }
            if (ret == 0) {
                int vfc = sigsys_is_vfork_child();
                if (!vfc) {
                    vfs_cache_invalidate_cwd();
                }
                ret = raw_syscall(U_NR_chdir, (long)(uintptr_t)sc->path_a,
                                  0, 0, 0, 0, 0);
                if ((ret == -U_EACCES || ret == -U_EPERM) &&
                    g_state.virt_chroot_is_fdinfo &&
                    vfs_is_fdinfo_vpath(sc->path_b, u_strlen(sc->path_b), NULL)) {
                    ret = 0;
                }
                if (ret == 0 && !vfc) {
                    vfs_cache_set_cwd_vpath(sc->path_b);
                }
            }
        }
        break;

    case U_NR_fchdir:
        if (!sigsys_is_vfork_child()) {
            vfs_cache_invalidate_cwd();
        }
        ret = raw_syscall(U_NR_fchdir, a0, 0, 0, 0, 0, 0);
        break;

    /* Note: getcwd is dispatched in sigsys_try_dispatch_hot(). */

    /* ---- Uname spoofing ---- */
    case U_NR_uname:
        ret = raw_syscall(U_NR_uname, a0, 0, 0, 0, 0, 0);
        if (ret == 0 && (g_state.cfg.flags & ULEXEC_FLAG_SPOOF_UNAME) && a0 != 0) {
            sigsys_apply_uts_spoof((uintptr_t)a0);
        }
        break;

    /* ---- Virtual PID 1 for s6-overlay / container init processes ---- */
    /* Note: getpid/getppid are dispatched in sigsys_try_dispatch_hot(). */
    case U_NR_gettid: {
        long t = raw_syscall(U_NR_gettid, 0, 0, 0, 0, 0, 0);
        ret = (g_state.init_pid > 0 && t == (long)g_state.init_pid) ? 1L : t;
        break;
    }

    case U_NR_kill: {
        /* Sign-extend 32-bit pid_t: glibc/musl pass pid_t in w0/edi which
         * zero-extends -1 to 0x00000000ffffffff on AArch64/x86_64! */
        int32_t pid32 = (int32_t)a0;
        long sig_arg = (long)(int32_t)a1;
        if (pid32 == -1) {
            ret = handle_kill_minus1(sig_arg);
            break;
        }
        if ((pid32 == 0 || pid32 < -1) &&
            (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
            g_state.virt_euid != 0U) {
            ret = handle_kill_pgrp(pid32, sig_arg);
            break;
        }
        long pid = (pid32 == 1 && g_state.init_pid > 0)
                   ? (long)g_state.init_pid : (long)pid32;
        if (pid > 0L) {
            int kperm = sigsys_check_kill_permission(pid, sig_arg);
            if (kperm < 0) {
                ret = kperm;
                break;
            }
        }
        ret = raw_syscall(U_NR_kill, pid, sig_arg, 0, 0, 0, 0);
        break;
    }

    case U_NR_getsockopt: {
        ret = raw_syscall(U_NR_getsockopt, a0, a1, a2, a3, a4, a5);
        if (ret == 0 && a1 == 1L /* SOL_SOCKET */ && a2 == 17L /* SO_PEERCRED */ &&
            a3 != 0 && a4 != 0) {
            uint32_t optlen = 0;
            u_memcpy(&optlen, (const void *)(uintptr_t)a4, sizeof(optlen));
            if (optlen >= 12U) {
                int32_t real_peer_pid = 0;
                u_memcpy(&real_peer_pid, (const void *)(uintptr_t)a3, 4U);
                if (g_state.init_pid > 0 && real_peer_pid == g_state.init_pid) {
                    int32_t vpid = 1;
                    u_memcpy((void *)(uintptr_t)a3, &vpid, 4U);
                }
                if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
                    long my_pid = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
                    uint32_t peer_uid = 0, peer_gid = 0;
                    u_memcpy(&peer_uid, (const uint8_t *)(uintptr_t)a3 + 4U, 4U);
                    u_memcpy(&peer_gid, (const uint8_t *)(uintptr_t)a3 + 8U, 4U);
                    uint32_t uid = peer_uid;
                    uint32_t gid = peer_gid;
                    if (real_peer_pid > 0 && (long)real_peer_pid == my_pid) {
                        uid = g_state.virt_euid;
                        gid = g_state.virt_egid;
                    } else {
                        long host_uid = raw_syscall(U_NR_getuid, 0, 0, 0, 0, 0, 0);
                        if (host_uid >= 0 && peer_uid == (uint32_t)host_uid) {
                            /* Same host UID = container peer: check peer's _TDOCKER_CRED,
                             * defaulting to container root (0:0) when absent. */
                            if (!sigsys_lookup_peer_vcred(real_peer_pid, &uid, &gid)) {
                                uid = 0U;
                                gid = 0U;
                            }
                        }
                    }
                    u_memcpy((uint8_t *)(uintptr_t)a3 + 4U, &uid, 4U);
                    u_memcpy((uint8_t *)(uintptr_t)a3 + 8U, &gid, 4U);
                }
            }
        } else if (ret == 0 && a1 == 41L /* IPPROTO_IPV6 */ && a2 == 26L /* IPV6_V6ONLY */ &&
                   (g_state.cfg.flags & ULEXEC_FLAG_NET_REMAP)) {
            vnet_on_getsockopt_v6only((int)a0, a3, a4);
        }
        break;
    }

    case U_NR_setsockopt:
        ret = vnet_setsockopt((int)a0, (int)a1, (int)a2, a3, (int)a4);
        break;

    case U_NR_tkill:
    case U_NR_rt_sigqueueinfo:
    case U_NR_rt_tgsigqueueinfo:
        ret = handle_signal_send(nr, a0, a1, a2, a3);
        break;

    case U_NR_tgkill: {
        int32_t tgid32 = (int32_t)a0;
        int32_t tid32  = (int32_t)a1;
        long sig_arg   = (long)(int32_t)a2;
        if (tgid32 <= 0 || tid32 <= 0) {
            ret = -U_EINVAL;
            break;
        }
        long tgid = (tgid32 == 1 && g_state.init_pid > 0) ? (long)g_state.init_pid : (long)tgid32;
        long tid  = (tid32  == 1 && g_state.init_pid > 0) ? (long)g_state.init_pid : (long)tid32;
        if (tgid > 0L) {
            int kperm = sigsys_check_kill_permission(tgid, sig_arg);
            if (kperm < 0) {
                ret = kperm;
                break;
            }
        }
        ret = raw_syscall(U_NR_tgkill, tgid, tid, sig_arg, 0, 0, 0);
        break;
    }

    /* ---- Android SELinux memfd_create lock workaround ---- */
    case U_NR_memfd_create:
        ret = sigsys_enforce_virt_nofile_fd(handle_memfd_create(a0, a1));
        break;

    /* ---- Phase-1 SysV SHM & SEM emulation ---- */
    case U_NR_shmget:
        ret = (g_state.cfg.flags & ULEXEC_FLAG_VSHM)
              ? vshm_shmget(a0, a1, a2)
              : raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        break;

    case U_NR_shmat:
        ret = (g_state.cfg.flags & ULEXEC_FLAG_VSHM)
              ? vshm_shmat(a0, a1, a2)
              : raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        break;

    case U_NR_shmdt:
        ret = (g_state.cfg.flags & ULEXEC_FLAG_VSHM)
              ? vshm_shmdt(a0)
              : raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        break;

    case U_NR_shmctl:
        ret = (g_state.cfg.flags & ULEXEC_FLAG_VSHM)
              ? vshm_shmctl(a0, a1, a2)
              : raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        break;

    case U_NR_semget:
        ret = (g_state.cfg.flags & ULEXEC_FLAG_VSHM)
              ? vshm_semget(a0, a1, a2)
              : raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        break;

    case U_NR_semctl:
        ret = (g_state.cfg.flags & ULEXEC_FLAG_VSHM)
              ? vshm_semctl(a0, a1, a2, a3)
              : raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        break;

    /* ---- Phase-1 Virtual Network, DNS Redirect, Netlink & AF_UNIX 108B ---- */
    /* Note: accept/accept4/connect/read/write/sendto/recvfrom/sendmsg/recvmsg/
     * sendmmsg/recvmmsg/semop/semtimedop are in sigsys_try_dispatch_blocking(). */
    case U_NR_socket:
        ret = vnet_socket((int)a0, (int)a1, (int)a2);
        break;

    case U_NR_ioctl:
        ret = vdrm_is_fd((int)a0)
              ? vdrm_ioctl((int)a0, (unsigned long)a1, (unsigned long)a2)
              : vnet_ioctl((int)a0, (unsigned long)a1, (unsigned long)a2);
        break;

    case U_NR_bind:
        if (a1 != 0 && a2 >= 2L) {
            uint16_t fam = 0;
            u_memcpy(&fam, (const void *)(uintptr_t)a1, 2U);
            if (fam == 1U /* AF_UNIX */) {
                sigsys_maybe_persist_self_vcred();
            }
        }
        ret = vnet_bind((int)a0, a1, a2);
        break;

    case U_NR_listen:
        sigsys_maybe_persist_self_vcred();
        ret = raw_syscall(U_NR_listen, a0, a1, 0, 0, 0, 0);
        if (ret == 0 && (g_state.cfg.flags & ULEXEC_FLAG_NET_REMAP)) {
            vnet_on_listen((int)a0);
        }
        break;

    case U_NR_getsockname:
        ret = vnet_getsockname((int)a0, a1, a2);
        break;

    case U_NR_getpeername:
        ret = vnet_getpeername((int)a0, a1, a2);
        break;

    /* ---- Legacy non-*at path syscalls (x86_64 & ARMv7 EABI) ---- */
#if defined(__x86_64__) || defined(__arm__)
    case U_NR_open:
        ret = handle_openat_common(U_AT_FDCWD, a0, a1, a2, uctx);
        break;

    case U_NR_creat:
        ret = handle_openat_common(U_AT_FDCWD, a0,
                                   U_O_CREAT | U_O_WRONLY | U_O_TRUNC, a1, uctx);
        break;

    case U_NR_access: {
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        int want_vproc = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
        int want_write = ((int)a1 & U_W_OK) ? 1 : 0;
        int need_vpath = (want_vproc || want_write ||
                          ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) &&
                           (g_state.virt_uid != 0U || g_state.virt_euid != 0U))) ? 1 : 0;
        ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                             VFS_FOLLOW_FINAL | VFS_RESOLVE_USE_RUID,
                             sc->path_a, sizeof(sc->path_a),
                             need_vpath ? sc->path_b : NULL,
                             need_vpath ? sizeof(sc->path_b) : 0);
        if (ret == 0) {
            int is_ro = want_write ? is_ro_target(sc->path_b, sc->path_a) : 0;
            if (want_write && is_ro) {
                ret = -U_EROFS;
                break;
            }
            if (want_vproc) {
                long vr = vproc_try_access(sc->path_b, (int)a1);
                if (vr != -U_ENOENT) {
                    ret = vr;
                    break;
                }
            }
            ret = handle_faccessat_host(U_NR_faccessat, sc->path_a,
                                        need_vpath ? sc->path_b : NULL,
                                        a1, 0L, is_ro, sc);
        }
        break;
    }

    case U_NR_mkdir:
        ret = handle_mkdirat_common(U_AT_FDCWD, (const char *)(uintptr_t)a0, a1);
        break;

    case U_NR_rmdir:
    case U_NR_unlink:
        ret = handle_unlinkat_common(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                                     (nr == U_NR_rmdir) ? U_AT_REMOVEDIR : 0);
        break;

    case U_NR_rename:
        ret = handle_rename_common(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                                   U_AT_FDCWD, (const char *)(uintptr_t)a1, 0U);
        break;

    case U_NR_symlink:
        ret = handle_symlinkat_common(a0, U_AT_FDCWD, (const char *)(uintptr_t)a1);
        break;

    case U_NR_link:
        ret = vfs_linkat_emulated(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                                  U_AT_FDCWD, (const char *)(uintptr_t)a1, 0);
        if (ret == 0) {
            vfs_cache_invalidate_paths(0, 0);
        }
        break;

    case U_NR_readlink:
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                             VFS_NOFOLLOW_RAW, sc->path_a, sizeof(sc->path_a),
                             sc->path_b, sizeof(sc->path_b));
        if (ret == 0) {
            if (g_state.guest_exe_vpath[0] == '/' && is_proc_self_exe(sc->path_b)) {
                if (!a1) {
                    ret = -U_EFAULT;
                } else if (a2 <= 0) {
                    ret = -U_EINVAL;
                } else {
                    size_t vlen = u_strlen(g_state.guest_exe_vpath);
                    size_t n = vlen < (size_t)a2 ? vlen : (size_t)a2;
                    u_memcpy((void *)(uintptr_t)a1, g_state.guest_exe_vpath, n);
                    ret = (long)n;
                }
            } else if (vnet_is_shadow_socket(sc->path_a, NULL, 0) ||
                       vfs_is_uphl_symlink_host(sc->path_a, NULL, 0)) {
                ret = -U_EINVAL;
            } else {
                ret = handle_proc_or_host_readlink(sc->path_a, sc->path_b, a1, a2, sc);
            }
        }
        break;

    case U_NR_chmod:
        ret = handle_fchmodat(U_AT_FDCWD, a0, a1);
        break;

    case U_NR_mknod:
        ret = handle_mknodat_common(U_AT_FDCWD, (const char *)(uintptr_t)a0, a1, a2);
        break;

    case U_NR_futimesat: {
        const char *path = (const char *)(uintptr_t)a1;
        if (!path) {
            sc = ulexec_acquire_scratch();
            if (is_fd_on_ro_mount((int)a0, sc)) {
                ret = -U_EROFS;
            } else if (sc && vfs_overlay_active()) {
                int cu = vfs_overlay_copy_up_fd((int)a0, 0, 0, sc->path_a, sizeof(sc->path_a));
                if (cu < 0) {
                    ret = cu;
                } else if (cu == 1) {
                    ret = raw_syscall(U_NR_futimesat, U_AT_FDCWD,
                                      (long)(uintptr_t)sc->path_a, a2, 0, 0, 0);
                } else {
                    ret = raw_syscall(U_NR_futimesat, a0, 0, a2, 0, 0, 0);
                }
            } else {
                ret = raw_syscall(U_NR_futimesat, a0, 0, a2, 0, 0, 0);
            }
        } else {
            sc = ulexec_acquire_scratch();
            if (!sc) { ret = -U_ENOMEM; break; }
            ret = vfs_resolve_at((int)a0, path, VFS_FOLLOW_FINAL,
                                 sc->path_a, sizeof(sc->path_a),
                                 sc->path_b, sizeof(sc->path_b));
            if (ret == 0) {
                if (is_ro_target(sc->path_b, sc->path_a)) {
                    ret = -U_EROFS;
                } else {
                    int cu = vfs_overlay_copy_up_if_lower(sc->path_b, 0,
                                                          sc->path_a, sizeof(sc->path_a));
                    ret = (cu < 0) ? cu : raw_syscall(U_NR_futimesat, U_AT_FDCWD,
                                                      (long)(uintptr_t)sc->path_a, a2, 0, 0, 0);
                }
            }
        }
        break;
    }

    case U_NR_utimes:
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                             VFS_FOLLOW_FINAL, sc->path_a, sizeof(sc->path_a),
                             sc->path_b, sizeof(sc->path_b));
        if (ret == 0) {
            if (is_ro_target(sc->path_b, sc->path_a)) {
                ret = -U_EROFS;
            } else {
                int cu = vfs_overlay_copy_up_if_lower(sc->path_b, 0,
                                                      sc->path_a, sizeof(sc->path_a));
                ret = (cu < 0) ? cu : raw_syscall(U_NR_utimes, (long)(uintptr_t)sc->path_a,
                                                  a1, 0, 0, 0, 0);
            }
        }
        break;
#endif

#if defined(__x86_64__)
    case U_NR_stat:
    case U_NR_lstat: {
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        int follow = (nr == U_NR_lstat) ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
        long sflags = (nr == U_NR_lstat) ? (long)U_AT_SYMLINK_NOFOLLOW : 0L;
        int want_vproc = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
        int vproc_done = 0;
        ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                             follow, sc->path_a, sizeof(sc->path_a),
                             want_vproc ? sc->path_b : NULL,
                             want_vproc ? sizeof(sc->path_b) : 0);
        if (ret == 0) {
            if (want_vproc) {
                long nsr = vproc_try_stat_ns(sc->path_b, (nr == U_NR_lstat) ? 1 : 0,
                                             (void *)(uintptr_t)a1);
                if (nsr != -U_ENOENT) {
                    ret = nsr;
                    vproc_done = 1;
                }
            }
            if (!vproc_done && want_vproc && vproc_allow_stat_flags(sc->path_b, (int)sflags)) {
                long vr = vproc_try_stat(sc->path_b, (void *)(uintptr_t)a1);
                if (vr != -U_ENOENT) {
                    ret = vr;
                    vproc_done = 1;
                }
            }
            if (!vproc_done) {
                int h_dfd;
                const char *h_rel;
                vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
                ret = raw_syscall(U_NR_newfstatat, (long)h_dfd,
                                  (long)(uintptr_t)h_rel, a1, sflags, 0, 0);
                if (ret == 0 && nr == U_NR_lstat && a1 != 0 &&
                    (g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP)) {
                    uint8_t *sb = (uint8_t *)(uintptr_t)a1;
                    uint32_t st_mode = 0;
                    u_memcpy(&st_mode, sb + U_STAT_MODE_OFFSET, sizeof(st_mode));
                    if ((st_mode & U_S_IFMT) == U_S_IFLNK &&
                        vnet_is_shadow_socket(sc->path_a, NULL, 0)) {
                        long sr = raw_syscall(U_NR_newfstatat, (long)h_dfd,
                                              (long)(uintptr_t)h_rel, a1, 0, 0, 0);
                        if (sr < 0) {
                            st_mode = (st_mode & ~U_S_IFMT) | U_S_IFSOCK;
                            u_memcpy(sb + U_STAT_MODE_OFFSET, &st_mode, sizeof(st_mode));
                        }
                    }
                }
            }
        }
        if (ret == 0 && a1 != 0 && !vproc_done) {
            sigsys_finalize_stat(sc->path_a, (void *)(uintptr_t)a1);
        }
        break;
    }

    case U_NR_chown:
    case U_NR_lchown: {
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        int follow = (nr == U_NR_lchown) ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
        long cflags = (nr == U_NR_lchown) ? (long)U_AT_SYMLINK_NOFOLLOW : 0L;
        ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                             follow, sc->path_a, sizeof(sc->path_a),
                             sc->path_b, sizeof(sc->path_b));
        if (ret == 0) {
            if (is_ro_target(sc->path_b, sc->path_a)) {
                ret = -U_EROFS;
            } else {
                int cu = vfs_overlay_copy_up_if_lower(sc->path_b, 0,
                                                      sc->path_a, sizeof(sc->path_a));
                if (cu < 0) {
                    ret = cu;
                } else if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
                    ret = sigsys_fakeroot_apply_chown(0, -1, sc->path_a, (int)cflags,
                                                      (uint32_t)a1, (uint32_t)a2);
                } else {
                    ret = raw_syscall(U_NR_fchownat, U_AT_FDCWD,
                                      (long)(uintptr_t)sc->path_a, a1, a2, cflags, 0);
                }
            }
        }
        break;
    }

    case U_NR_utime:
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                             VFS_FOLLOW_FINAL, sc->path_a, sizeof(sc->path_a),
                             sc->path_b, sizeof(sc->path_b));
        if (ret == 0) {
            if (is_ro_target(sc->path_b, sc->path_a)) {
                ret = -U_EROFS;
            } else {
                int cu = vfs_overlay_copy_up_if_lower(sc->path_b, 0,
                                                      sc->path_a, sizeof(sc->path_a));
                ret = (cu < 0) ? cu : raw_syscall(U_NR_utime, (long)(uintptr_t)sc->path_a,
                                                  a1, 0, 0, 0, 0);
            }
        }
        break;
#elif defined(__arm__)
    case U_NR_stat64:
    case U_NR_lstat64: {
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        int follow = (nr == U_NR_lstat64) ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
        long sflags = (nr == U_NR_lstat64) ? (long)U_AT_SYMLINK_NOFOLLOW : 0L;
        int want_vproc = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
        int vproc_done = 0;
        ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                             follow, sc->path_a, sizeof(sc->path_a),
                             want_vproc ? sc->path_b : NULL,
                             want_vproc ? sizeof(sc->path_b) : 0);
        if (ret == 0) {
            if (want_vproc) {
                long nsr = vproc_try_stat_ns(sc->path_b, (nr == U_NR_lstat64) ? 1 : 0,
                                             (void *)(uintptr_t)a1);
                if (nsr != -U_ENOENT) {
                    ret = nsr;
                    vproc_done = 1;
                }
            }
            if (!vproc_done && want_vproc && vproc_allow_stat_flags(sc->path_b, (int)sflags)) {
                long vr = vproc_try_stat(sc->path_b, (void *)(uintptr_t)a1);
                if (vr != -U_ENOENT) {
                    ret = vr;
                    vproc_done = 1;
                }
            }
            if (!vproc_done) {
                int h_dfd;
                const char *h_rel;
                vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
                ret = raw_syscall(U_NR_newfstatat, (long)h_dfd,
                                  (long)(uintptr_t)h_rel, a1, sflags, 0, 0);
                if (ret == 0 && nr == U_NR_lstat64 && a1 != 0 &&
                    (g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP)) {
                    uint8_t *sb = (uint8_t *)(uintptr_t)a1;
                    uint32_t st_mode = 0;
                    u_memcpy(&st_mode, sb + U_STAT_MODE_OFFSET, sizeof(st_mode));
                    if ((st_mode & U_S_IFMT) == U_S_IFLNK &&
                        vnet_is_shadow_socket(sc->path_a, NULL, 0)) {
                        long sr = raw_syscall(U_NR_newfstatat, (long)h_dfd,
                                              (long)(uintptr_t)h_rel, a1, 0, 0, 0);
                        if (sr < 0) {
                            st_mode = (st_mode & ~U_S_IFMT) | U_S_IFSOCK;
                            u_memcpy(sb + U_STAT_MODE_OFFSET, &st_mode, sizeof(st_mode));
                        }
                    }
                }
            }
        }
        if (ret == 0 && a1 != 0 && !vproc_done) {
            sigsys_finalize_stat(sc->path_a, (void *)(uintptr_t)a1);
        }
        break;
    }

    case U_NR_stat:
    case U_NR_lstat: {
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        int follow = (nr == U_NR_lstat) ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
        int sflags = (nr == U_NR_lstat) ? (int)U_AT_SYMLINK_NOFOLLOW : 0;
        int want_vproc = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
        int vproc_done = 0;
        ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                             follow, sc->path_a, sizeof(sc->path_a),
                             want_vproc ? sc->path_b : NULL,
                             want_vproc ? sizeof(sc->path_b) : 0);
        if (ret == 0) {
            if (want_vproc) {
                long nsr = vproc_try_stat_ns(sc->path_b, (nr == U_NR_lstat) ? 1 : 0,
                                             (void *)sc->misc);
                if (nsr != -U_ENOENT) {
                    ret = nsr;
                    vproc_done = 1;
                }
            }
            if (!vproc_done && want_vproc && vproc_allow_stat_flags(sc->path_b, sflags)) {
                long vr = vproc_try_stat(sc->path_b, (void *)sc->misc);
                if (vr != -U_ENOENT) {
                    ret = vr;
                    vproc_done = 1;
                }
            }
            if (!vproc_done) {
                int h_dfd;
                const char *h_rel;
                vfs_cache_host_rel(sc->path_a, &h_dfd, &h_rel);
                ret = raw_syscall(U_NR_newfstatat, (long)h_dfd,
                                  (long)(uintptr_t)h_rel,
                                  (long)(uintptr_t)sc->misc, (long)sflags, 0, 0);
                if (ret == 0 && nr == U_NR_lstat &&
                    (g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP)) {
                    uint8_t *sb = (uint8_t *)sc->misc;
                    uint32_t st_mode = 0;
                    u_memcpy(&st_mode, sb + U_STAT_MODE_OFFSET, sizeof(st_mode));
                    if ((st_mode & U_S_IFMT) == U_S_IFLNK &&
                        vnet_is_shadow_socket(sc->path_a, NULL, 0)) {
                        long sr = raw_syscall(U_NR_newfstatat, (long)h_dfd,
                                              (long)(uintptr_t)h_rel,
                                              (long)(uintptr_t)sc->misc, 0, 0, 0);
                        if (sr < 0) {
                            st_mode = (st_mode & ~U_S_IFMT) | U_S_IFSOCK;
                            u_memcpy(sb + U_STAT_MODE_OFFSET, &st_mode, sizeof(st_mode));
                        }
                    }
                }
            }
        }
        if (ret == 0) {
            ret = arm_finalize_stat32(sc->path_a, -1, vproc_done, sc->misc, a1);
        }
        break;
    }

    case U_NR_fstat32:
        ret = handle_arm_fstat32(a0, a1);
        break;

    case U_NR_chown32:
    case U_NR_lchown32:
    case U_NR_chown:
    case U_NR_lchown: {
        sc = ulexec_acquire_scratch();
        if (!sc) { ret = -U_ENOMEM; break; }
        int follow = (nr == U_NR_lchown32 || nr == U_NR_lchown)
                     ? VFS_NOFOLLOW_FINAL : VFS_FOLLOW_FINAL;
        long cflags = (nr == U_NR_lchown32 || nr == U_NR_lchown)
                      ? (long)U_AT_SYMLINK_NOFOLLOW : 0L;
        ret = vfs_resolve_at(U_AT_FDCWD, (const char *)(uintptr_t)a0,
                             follow, sc->path_a, sizeof(sc->path_a),
                             sc->path_b, sizeof(sc->path_b));
        if (ret == 0) {
            if (is_ro_target(sc->path_b, sc->path_a)) {
                ret = -U_EROFS;
            } else {
                int cu = vfs_overlay_copy_up_if_lower(sc->path_b, 0,
                                                      sc->path_a, sizeof(sc->path_a));
                if (cu < 0) {
                    ret = cu;
                } else if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
                    uint32_t req_u = (uint32_t)a1;
                    uint32_t req_g = (uint32_t)a2;
                    if (nr == U_NR_chown || nr == U_NR_lchown) {
                        if ((uint16_t)a1 == 0xffffU) req_u = ~0U;
                        if ((uint16_t)a2 == 0xffffU) req_g = ~0U;
                    }
                    ret = sigsys_fakeroot_apply_chown(0, -1, sc->path_a, (int)cflags,
                                                      req_u, req_g);
                } else if (nr == U_NR_chown || nr == U_NR_lchown) {
                    ret = raw_syscall(nr, (long)(uintptr_t)sc->path_a, a1, a2, 0, 0, 0);
                } else {
                    ret = raw_syscall(U_NR_fchownat, U_AT_FDCWD,
                                      (long)(uintptr_t)sc->path_a, a1, a2, cflags, 0);
                }
            }
        }
        break;
    }

    case U_NR_truncate64:
        ret = handle_path_truncate(U_NR_truncate64, (const char *)(uintptr_t)a0, a1, a2, a3);
        break;

    case U_NR_statfs64:
        ret = handle_statfs(U_NR_statfs64, a0, a1, a2);
        break;

    case U_NR_fstatfs64:
        ret = handle_fstatfs(U_NR_fstatfs64, a0, a1, a2);
        break;
#endif

    /* ---- Execve / Execveat ---- */
    case U_NR_execve:
        ret = handle_execve(U_AT_FDCWD,
                            (const char *)(uintptr_t)a0,
                            (char *const *)(uintptr_t)a1,
                            (char *const *)(uintptr_t)a2, 0, uctx);
        break;

    case U_NR_execveat:
        ret = handle_execve((int)a0,
                            (const char *)(uintptr_t)a1,
                            (char *const *)(uintptr_t)a2,
                            (char *const *)(uintptr_t)a3,
                            (int)a4, uctx);
        break;

    default:
        if (g_state.active_tier == ULEXEC_TIER_SUD) {
            ret = sigsys_raw_syscall_unmasked(nr, uctx);
        } else {
            ret = raw_syscall(nr, a0, a1, a2, a3, a4, a5);
        }
        break;
    }

    if (sc) {
        ulexec_release_scratch(sc);
    }

#if defined(__aarch64__)
    regs[0] = (uint64_t)ret;
#elif defined(__x86_64__)
    gregs[U_X64_REG_RAX] = (uint64_t)ret;
#elif defined(__arm__)
    sc_regs[U_ARM_SC_R0] = (uint32_t)ret;
#endif
}

int sigsys_install_handler(void) {
    u_stack_t ss;
    u_memset(&ss, 0, sizeof(ss));
    ss.ss_sp    = g_main_altstack;
    ss.ss_flags = 0;
    ss.ss_size  = sizeof(g_main_altstack);

    long r = raw_syscall(U_NR_sigaltstack, (long)(uintptr_t)&ss, 0, 0, 0, 0, 0);
    if (r < 0) {
        return (int)r;
    }

    u_kernel_sigaction_t ksa;
    u_memset(&ksa, 0, sizeof(ksa));
    ksa.sa_handler_fn = sigsys_handler;
    /* W6-1: Block all async signals during SIGSYS dispatch so guest signal
     * handlers never nest inside uProot internals; keep synchronous faults,
     * SIGKILL/SIGSTOP, and SIGSYS (with SA_NODEFER) unmasked. */
    const uint64_t async_mask = ~(
        (1ULL << (4  - 1)) | /* SIGILL  */
        (1ULL << (5  - 1)) | /* SIGTRAP */
        (1ULL << (7  - 1)) | /* SIGBUS  */
        (1ULL << (8  - 1)) | /* SIGFPE  */
        (1ULL << (9  - 1)) | /* SIGKILL */
        (1ULL << (11 - 1)) | /* SIGSEGV */
        (1ULL << (19 - 1)) | /* SIGSTOP */
        (1ULL << (U_SIGSYS - 1)) /* SIGSYS (31) */
    );
#if defined(__aarch64__)
    ksa.sa_flags      = U_SA_SIGINFO | U_SA_NODEFER | U_SA_ONSTACK;
    ksa.sa_restorer   = NULL; /* AArch64 kernel uses vDSO sigreturn */
    ksa.sa_mask       = async_mask;
#elif defined(__x86_64__)
    ksa.sa_flags      = U_SA_SIGINFO | U_SA_NODEFER | U_SA_ONSTACK | U_SA_RESTORER;
    ksa.sa_restorer   = ulexec_sigreturn_restorer;
    ksa.sa_mask       = async_mask;
#elif defined(__arm__)
    ksa.sa_flags      = U_SA_SIGINFO | U_SA_NODEFER | U_SA_ONSTACK | U_SA_RESTORER;
    ksa.sa_restorer   = ulexec_sigreturn_restorer;
    ksa.sa_mask_lo    = (uint32_t)async_mask;
    ksa.sa_mask_hi    = (uint32_t)(async_mask >> 32);
#endif

    r = raw_syscall(U_NR_rt_sigaction, U_SIGSYS, (long)(uintptr_t)&ksa, 0, 8, 0, 0);
    if (r == 0) {
        g_state.sigsys_ready = 1;
    }
    return (int)r;
}
