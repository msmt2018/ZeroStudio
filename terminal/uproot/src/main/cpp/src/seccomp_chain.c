/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/*
 * seccomp_chain.c - Wave 2 (#8) Stacked Guest Seccomp-BPF + Freestanding cBPF Evaluator
 *
 * Allows sandboxed guests (Firefox-ESR, Chromium, Electron, VS Code, bwrap,
 * OpenSSH, etc.) to install real kernel seccomp-BPF filters on top of uProot's
 * outer seccomp filter without disabling sandboxing (--no-sandbox / MOZ_DISABLE_*):
 *
 *   1. Wraps each guest filter with a 12-instruction .trampoline IP whitelist
 *      (so uProot's own raw_syscall() helper survives inner RET_KILL/RET_ERRNO
 *      and can probe exact per-thread kernel filter membership via getpid(magic))
 *      and forwards TSYNC | SPEC_ALLOW | LOG | NEW_LISTENER verbatim to the kernel.
 *   2. Stores an unmodified copy of every installed guest filter in lazy-mmapped
 *      memory (0 B allocated when no guest filter is active).
 *   3. Evaluates the stacked inner filters in newest-to-oldest order with exact
 *      Linux signed action precedence (KILL_PROCESS < KILL_THREAD < TRAP < ERRNO
 *      < USER_NOTIF < TRACE < LOG < ALLOW) to close the RET_TRAP < RET_ERRNO
 *      precedence gap and disambiguate inner RET_TRAP|0 from Android parent traps.
 *   4. Survives fork(), In-Place uexecve() (via internal VMA keep-list), and
 *      fallback chained execve(uproot) (via sealed-copy memfd serialization).
 */

#include "ulexec.h"

/* cBPF instruction classes & encodings (Linux uapi/linux/bpf_common.h + filter.h). */
#define C_BPF_LD    0x00U
#define C_BPF_LDX   0x01U
#define C_BPF_ST    0x02U
#define C_BPF_STX   0x03U
#define C_BPF_ALU   0x04U
#define C_BPF_JMP   0x05U
#define C_BPF_RET   0x06U
#define C_BPF_MISC  0x07U

#define C_BPF_W     0x00U
#define C_BPF_IMM   0x00U
#define C_BPF_ABS   0x20U
#define C_BPF_MEM   0x60U
#define C_BPF_LEN   0x80U

#define C_BPF_K     0x00U
#define C_BPF_X     0x08U
#define C_BPF_A     0x10U

#define C_BPF_ADD   0x00U
#define C_BPF_SUB   0x10U
#define C_BPF_MUL   0x20U
#define C_BPF_DIV   0x30U
#define C_BPF_OR    0x40U
#define C_BPF_AND   0x50U
#define C_BPF_LSH   0x60U
#define C_BPF_RSH   0x70U
#define C_BPF_NEG   0x80U
#define C_BPF_MOD   0x90U
#define C_BPF_XOR   0xa0U

#define C_BPF_JA    0x00U
#define C_BPF_JEQ   0x10U
#define C_BPF_JGT   0x20U
#define C_BPF_JGE   0x30U
#define C_BPF_JSET  0x40U

#define C_BPF_TAX   0x00U
#define C_BPF_TXA   0x80U

#define C_SECCOMP_SET_MODE_STRICT       0L
#define C_SECCOMP_SET_MODE_FILTER       1L
#define C_SECCOMP_MODE_STRICT           1L
#define C_SECCOMP_MODE_FILTER           2L
#define C_PR_SET_SECCOMP                22L
#define C_SECCOMP_FILTER_FLAG_TSYNC        (1UL << 0)
#define C_SECCOMP_FILTER_FLAG_NEW_LISTENER (1UL << 3)
#define C_SECCOMP_FILTER_FLAG_TSYNC_ESRCH  (1UL << 4)

#define C_SECCOMP_RET_KILL_PROCESS      0x80000000U
#define C_SECCOMP_RET_KILL_THREAD       0x00000000U
#define C_SECCOMP_RET_ERRNO             0x00050000U
#define C_SECCOMP_RET_ALLOW             0x7fff0000U
#define C_SECCOMP_RET_ACTION_FULL       0xffff0000U

#define C_OFF_NR       0U
#define C_OFF_IP_LO    8U
#define C_OFF_IP_HI    12U
#define C_OFF_ARG0_LO  16U

#define SECCOMP_INNER_MAX_FILTERS       16U
#define SECCOMP_WRAP_INSNS              12U
#define SECCOMP_INNER_MAX_INSNS         (4096U - SECCOMP_WRAP_INSNS)
#define SECCOMP_TID_CACHE_SIZE          64U
#define SECCOMP_TID_CACHE_MASK          (SECCOMP_TID_CACHE_SIZE - 1U)
#define SECCOMP_IBPF_MAGIC              0x49425046U /* "IBPF" */
/* Passed as arg0 to universally whitelisted U_NR_getpid from .trampoline so
 * Android's parent app seccomp filter ALWAYS returns SECCOMP_RET_ALLOW,
 * avoiding parent RET_TRAP preemption over our inner RET_ERRNO|EKEYEXPIRED. */
#define SECCOMP_PROBE_MAGIC_BASE        0x554C0000U

typedef struct {
    uint16_t code;
    uint8_t  jt;
    uint8_t  jf;
    uint32_t k;
} u_cbpf_insn_t;

_Static_assert(sizeof(u_cbpf_insn_t) == 8U, "sock_filter ABI must be 8 bytes");

typedef struct {
    uint16_t             len;
    const u_cbpf_insn_t *filter;
} u_cbpf_fprog_t;

#if defined(__arm__)
_Static_assert(sizeof(u_cbpf_fprog_t) == 8U, "arm sock_fprog ABI must be 8 bytes");
#else
_Static_assert(sizeof(u_cbpf_fprog_t) == 16U, "lp64 sock_fprog ABI must be 16 bytes");
#endif

typedef struct {
    int32_t  nr;
    uint32_t arch;
    uint64_t instruction_pointer;
    uint64_t args[6];
} u_seccomp_data_t;

_Static_assert(sizeof(u_seccomp_data_t) == 64U, "seccomp_data ABI must be 64 bytes");

typedef struct {
    u_cbpf_insn_t *insns;
    size_t         map_sz;
    uint32_t       owner_pid;
    uint32_t       scope_tid; /* 0 = process-wide (TSYNC or single-thread), else creator TID */
    uint32_t       probe_magic; /* .trampoline-gated getpid(arg0) magic probing kernel membership */
    uint16_t       len;
    uint16_t       _pad;
} inner_bpf_slot_t;

/* Global counter checked in O(1) by svc_bridge.S and sigsys_handler(). */
volatile uint32_t g_inner_bpf_count = 0U;

static inner_bpf_slot_t  g_inner_slots[SECCOMP_INNER_MAX_FILTERS];
static volatile uint32_t g_inner_bpf_lock = 0U;

/* Lock-free direct-mapped per-TID filter membership cache:
 * bits 0..31 = tid, bits 32..47 = checked_mask, bits 48..63 = present_mask.
 * g_tid_cache_gen is odd while TSYNC invalidation is in progress. */
static volatile uint64_t g_tid_cache[SECCOMP_TID_CACHE_SIZE];
static volatile uint32_t g_tid_cache_gen = 0U;

static inline u_cbpf_insn_t cbpf_stmt(uint16_t code, uint32_t k) {
    u_cbpf_insn_t f;
    f.code = code;
    f.jt   = 0U;
    f.jf   = 0U;
    f.k    = k;
    return f;
}

static inline u_cbpf_insn_t cbpf_jump(uint16_t code, uint32_t k, uint8_t jt, uint8_t jf) {
    u_cbpf_insn_t f;
    f.code = code;
    f.jt   = jt;
    f.jf   = jf;
    f.k    = k;
    return f;
}

static size_t round_up_page(size_t n) {
    size_t ps = (g_state.page_size >= 4096U && g_state.page_size <= 65536U)
                ? g_state.page_size : 4096U;
    return (n + ps - 1U) & ~(ps - 1U);
}

/* Fault-safe guest memory copy using an existing non-blocking pipe so invalid
 * or unmapped pointers return -EFAULT cleanly instead of crashing with SIGSEGV. */
__attribute__((noinline)) int u_safe_copy_from_user_pipe(
    const int pfd[2],
    void     *dst,
    uintptr_t src_addr,
    size_t    len
) {
    if (len == 0U) {
        return 0;
    }
    if (!pfd || pfd[0] < 0 || pfd[1] < 0) {
        return -U_EINVAL;
    }
    if (src_addr == 0U || src_addr + len < src_addr) {
        return -U_EFAULT;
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
    return err;
}

/* Fault-safe guest memory copy allocating a transient non-blocking pipe2 pair. */
__attribute__((noinline)) int u_safe_copy_from_user(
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
    int err = u_safe_copy_from_user_pipe(pfd, dst, src_addr, len);
    raw_syscall(U_NR_close, (long)pfd[0], 0, 0, 0, 0, 0);
    raw_syscall(U_NR_close, (long)pfd[1], 0, 0, 0, 0, 0);
    return err;
}

/* Query exact kernel filter membership for cur_tid via the .trampoline-gated
 * magic syscall probe, with a lock-free per-TID cache for O(1) steady-state hits. */
static __attribute__((noinline)) int slot_applies_to_cur_tid(
    const inner_bpf_slot_t *sl,
    uint32_t                slot_idx,
    uint32_t                cur_tid
) {
    if (sl->scope_tid == 0U || cur_tid == sl->scope_tid) {
        return 1;
    }
    uint32_t probe_magic = sl->probe_magic;
    if (probe_magic == 0U) {
        return 1;
    }
    uint16_t bit = (uint16_t)(1U << (slot_idx & 15U));
    uint32_t b   = cur_tid & SECCOMP_TID_CACHE_MASK;
    uint32_t g0  = u_atomic_load32_acq(&g_tid_cache_gen);
    if ((g0 & 1U) == 0U) {
        uint64_t val = u_atomic_cas64(&g_tid_cache[b], 0ULL, 0ULL);
        if (u_atomic_load32_acq(&g_tid_cache_gen) == g0 &&
            (uint32_t)val == cur_tid &&
            (((uint16_t)(val >> 32)) & bit) != 0U) {
            return (((uint16_t)(val >> 48)) & bit) ? 1 : 0;
        }
    }

    long pr = raw_syscall(U_NR_getpid, (long)probe_magic, 0, 0, 0, 0, 0);
    int present = (pr == -U_EKEYEXPIRED) ? 1 : 0;

    if ((g0 & 1U) == 0U && u_atomic_load32_acq(&g_tid_cache_gen) == g0) {
        uint64_t old_val = u_atomic_cas64(&g_tid_cache[b], 0ULL, 0ULL);
        uint16_t cm = 0U;
        uint16_t pm = 0U;
        if ((uint32_t)old_val == cur_tid) {
            cm = (uint16_t)(old_val >> 32);
            pm = (uint16_t)(old_val >> 48);
        }
        cm |= bit;
        if (present) {
            pm |= bit;
        } else {
            pm &= (uint16_t)~bit;
        }
        uint64_t new_val = (uint64_t)cur_tid |
                           ((uint64_t)cm << 32) |
                           ((uint64_t)pm << 48);
        if (u_atomic_cas64(&g_tid_cache[b], old_val, new_val) == old_val &&
            u_atomic_load32_acq(&g_tid_cache_gen) != g0) {
            (void)u_atomic_cas64(&g_tid_cache[b], new_val, 0ULL);
        }
    }
    return present;
}

/* Freestanding Linux seccomp cBPF interpreter (0 syscalls, 0 locks, tiny stack). */
static __attribute__((noinline)) uint32_t eval_cbpf_one(
    const u_cbpf_insn_t    *insns,
    uint16_t                len,
    const u_seccomp_data_t *sd
) {
    uint32_t A = 0U;
    uint32_t X = 0U;
    uint32_t M[16];
    u_memset(M, 0, sizeof(M));
    const uint8_t *buf = (const uint8_t *)sd;

    uint32_t pc = 0U;
    uint32_t limit = (uint32_t)len;
    while (pc < limit) {
        const u_cbpf_insn_t *f = &insns[pc++];
        uint16_t code = f->code;
        uint32_t k    = f->k;

        switch (code) {
        case C_BPF_LD | C_BPF_W | C_BPF_ABS:
            if ((k & 3U) != 0U || k + 4U > (uint32_t)sizeof(*sd)) {
                return C_SECCOMP_RET_KILL_PROCESS;
            }
            u_memcpy(&A, buf + k, 4U);
            break;
        case C_BPF_LD | C_BPF_W | C_BPF_LEN:
            A = (uint32_t)sizeof(*sd);
            break;
        case C_BPF_LD | C_BPF_IMM:
            A = k;
            break;
        case C_BPF_LD | C_BPF_MEM:
            A = M[k & 15U];
            break;
        case C_BPF_LDX | C_BPF_W | C_BPF_LEN:
            X = (uint32_t)sizeof(*sd);
            break;
        case C_BPF_LDX | C_BPF_IMM:
            X = k;
            break;
        case C_BPF_LDX | C_BPF_MEM:
            X = M[k & 15U];
            break;
        case C_BPF_ST:
            M[k & 15U] = A;
            break;
        case C_BPF_STX:
            M[k & 15U] = X;
            break;
        case C_BPF_ALU | C_BPF_ADD | C_BPF_K: A += k; break;
        case C_BPF_ALU | C_BPF_SUB | C_BPF_K: A -= k; break;
        case C_BPF_ALU | C_BPF_MUL | C_BPF_K: A *= k; break;
        case C_BPF_ALU | C_BPF_DIV | C_BPF_K:
            if (k == 0U) return C_SECCOMP_RET_KILL_PROCESS;
            A /= k;
            break;
        case C_BPF_ALU | C_BPF_MOD | C_BPF_K:
            if (k == 0U) return C_SECCOMP_RET_KILL_PROCESS;
            A %= k;
            break;
        case C_BPF_ALU | C_BPF_OR  | C_BPF_K: A |= k; break;
        case C_BPF_ALU | C_BPF_AND | C_BPF_K: A &= k; break;
        case C_BPF_ALU | C_BPF_LSH | C_BPF_K: A = (k < 32U) ? (A << k) : 0U; break;
        case C_BPF_ALU | C_BPF_RSH | C_BPF_K: A = (k < 32U) ? (A >> k) : 0U; break;
        case C_BPF_ALU | C_BPF_XOR | C_BPF_K: A ^= k; break;
        case C_BPF_ALU | C_BPF_NEG:           A = (uint32_t)(-(int32_t)A); break;
        case C_BPF_ALU | C_BPF_ADD | C_BPF_X: A += X; break;
        case C_BPF_ALU | C_BPF_SUB | C_BPF_X: A -= X; break;
        case C_BPF_ALU | C_BPF_MUL | C_BPF_X: A *= X; break;
        case C_BPF_ALU | C_BPF_DIV | C_BPF_X:
            if (X == 0U) return C_SECCOMP_RET_KILL_PROCESS;
            A /= X;
            break;
        case C_BPF_ALU | C_BPF_MOD | C_BPF_X:
            if (X == 0U) return C_SECCOMP_RET_KILL_PROCESS;
            A %= X;
            break;
        case C_BPF_ALU | C_BPF_OR  | C_BPF_X: A |= X; break;
        case C_BPF_ALU | C_BPF_AND | C_BPF_X: A &= X; break;
        case C_BPF_ALU | C_BPF_LSH | C_BPF_X: A = (X < 32U) ? (A << X) : 0U; break;
        case C_BPF_ALU | C_BPF_RSH | C_BPF_X: A = (X < 32U) ? (A >> X) : 0U; break;
        case C_BPF_ALU | C_BPF_XOR | C_BPF_X: A ^= X; break;
        case C_BPF_JMP | C_BPF_JA:
            if (k > limit - pc) return C_SECCOMP_RET_KILL_PROCESS;
            pc += k;
            break;
        case C_BPF_JMP | C_BPF_JEQ  | C_BPF_K: pc += (A == k) ? (uint32_t)f->jt : (uint32_t)f->jf; break;
        case C_BPF_JMP | C_BPF_JGT  | C_BPF_K: pc += (A >  k) ? (uint32_t)f->jt : (uint32_t)f->jf; break;
        case C_BPF_JMP | C_BPF_JGE  | C_BPF_K: pc += (A >= k) ? (uint32_t)f->jt : (uint32_t)f->jf; break;
        case C_BPF_JMP | C_BPF_JSET | C_BPF_K: pc += ((A & k) != 0U) ? (uint32_t)f->jt : (uint32_t)f->jf; break;
        case C_BPF_JMP | C_BPF_JEQ  | C_BPF_X: pc += (A == X) ? (uint32_t)f->jt : (uint32_t)f->jf; break;
        case C_BPF_JMP | C_BPF_JGT  | C_BPF_X: pc += (A >  X) ? (uint32_t)f->jt : (uint32_t)f->jf; break;
        case C_BPF_JMP | C_BPF_JGE  | C_BPF_X: pc += (A >= X) ? (uint32_t)f->jt : (uint32_t)f->jf; break;
        case C_BPF_JMP | C_BPF_JSET | C_BPF_X: pc += ((A & X) != 0U) ? (uint32_t)f->jt : (uint32_t)f->jf; break;
        case C_BPF_MISC | C_BPF_TAX: X = A; break;
        case C_BPF_MISC | C_BPF_TXA: A = X; break;
        case C_BPF_RET | C_BPF_K:    return k;
        case C_BPF_RET | C_BPF_A:    return A;
        default:
            return C_SECCOMP_RET_KILL_PROCESS;
        }
    }
    return C_SECCOMP_RET_KILL_PROCESS;
}

int seccomp_chain_eval(
    long      nr,
    uint64_t  ip,
    uint64_t  a0,
    uint64_t  a1,
    uint64_t  a2,
    uint64_t  a3,
    uint64_t  a4,
    uint64_t  a5,
    uint32_t *out_action
) {
    uint32_t cnt = u_atomic_load32_acq(&g_inner_bpf_count);
    if (cnt == 0U) {
        if (out_action) *out_action = C_SECCOMP_RET_ALLOW;
        return 0;
    }
    if (cnt > SECCOMP_INNER_MAX_FILTERS) {
        cnt = SECCOMP_INNER_MAX_FILTERS;
    }

    u_seccomp_data_t sd;
    sd.nr                  = (int32_t)nr;
    sd.arch                = U_AUDIT_ARCH;
    sd.instruction_pointer = ip;
    sd.args[0]             = a0;
    sd.args[1]             = a1;
    sd.args[2]             = a2;
    sd.args[3]             = a3;
    sd.args[4]             = a4;
    sd.args[5]             = a5;

    uint32_t cur_tid = 0U;
    int      have_id = 0;

    uint32_t best = C_SECCOMP_RET_ALLOW;
    int      evaluated = 0;

    /* Evaluate newest-to-oldest with Linux signed precedence so:
     * KILL_PROCESS (0x80000000, INT32_MIN) < KILL_THREAD (0) < TRAP (0x30000)
     * < ERRNO (0x50000) < USER_NOTIF < TRACE < LOG < ALLOW (0x7fff0000),
     * and on equal action class the newest filter wins (strict '<'). */
    for (uint32_t rev = cnt; rev > 0U; rev--) {
        uint32_t slot_idx = rev - 1U;
        const inner_bpf_slot_t *sl = &g_inner_slots[slot_idx];
        if (!sl->insns || sl->len == 0U) {
            continue;
        }
        if (sl->scope_tid != 0U) {
            if (!have_id) {
                cur_tid = u_host_tid();
                have_id = 1;
            }
            if (!slot_applies_to_cur_tid(sl, slot_idx, cur_tid)) {
                continue;
            }
        }
        uint32_t act = eval_cbpf_one(sl->insns, sl->len, &sd);
        evaluated = 1;
        if ((int32_t)(act & C_SECCOMP_RET_ACTION_FULL) <
            (int32_t)(best & C_SECCOMP_RET_ACTION_FULL)) {
            best = act;
        }
    }

    if (out_action) {
        *out_action = best;
    }
    return evaluated;
}

__attribute__((noinline)) void seccomp_chain_on_fork(uint32_t parent_pid, uint32_t parent_tid) {
    (void)parent_pid;
    uint32_t cnt = u_atomic_load32_acq(&g_inner_bpf_count);
    if (cnt == 0U) {
        return;
    }
    if (cnt > SECCOMP_INNER_MAX_FILTERS) {
        cnt = SECCOMP_INNER_MAX_FILTERS;
    }
    u_memset((void *)g_tid_cache, 0, sizeof(g_tid_cache));
    g_tid_cache_gen = 0U;
    uint32_t child_pid = u_host_pid();
    for (uint32_t i = 0U; i < cnt; i++) {
        inner_bpf_slot_t *sl = &g_inner_slots[i];
        if (!sl->insns || sl->len == 0U) {
            continue;
        }
        int applies = 1;
        if (sl->scope_tid != 0U && parent_tid != sl->scope_tid && sl->probe_magic != 0U) {
            applies = (raw_syscall(U_NR_getpid, (long)sl->probe_magic, 0, 0, 0, 0, 0) == -U_EKEYEXPIRED) ? 1 : 0;
        }
        if (!applies) {
            sl->insns       = NULL;
            sl->len         = 0U;
            sl->probe_magic = 0U;
        } else {
            sl->owner_pid = child_pid;
            sl->scope_tid = 0U;
        }
    }
}

static __attribute__((noinline)) long install_wrapped_program(
    const u_cbpf_insn_t *inner_insns,
    uint16_t             inner_len,
    unsigned long        flags,
    int                  via_prctl,
    int                  is_multithreaded,
    int                  is_user_ptr
) {
    if (inner_len == 0U || inner_len > 4096U) {
        return -U_EINVAL;
    }
    if (inner_len > SECCOMP_INNER_MAX_INSNS) {
        return -U_ENOMEM;
    }
    if (inner_insns == NULL) {
        return -U_EFAULT;
    }

    /* Fault-safe copy of untrusted guest instructions BEFORE taking g_inner_bpf_lock
     * so invalid pointers return -EFAULT cleanly without crashing or deadlocking. */
    size_t inner_bytes = (size_t)inner_len * sizeof(u_cbpf_insn_t);
    size_t slot_sz     = round_up_page(inner_bytes);
    long   slot_map    = u_sys_mmap(0, slot_sz, U_PROT_READ | U_PROT_WRITE,
                                    U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
    if (slot_map < 0 && slot_map >= -4095) {
        return slot_map;
    }
    u_cbpf_insn_t *slot_buf = (u_cbpf_insn_t *)(uintptr_t)slot_map;
    if (is_user_ptr) {
        int cerr = u_safe_copy_from_user(slot_buf, (uintptr_t)inner_insns, inner_bytes);
        if (cerr < 0) {
            raw_syscall(U_NR_munmap, slot_map, (long)slot_sz, 0, 0, 0, 0);
            return cerr;
        }
    } else {
        u_memcpy(slot_buf, inner_insns, inner_bytes);
    }

    size_t wrap_len   = (size_t)inner_len + SECCOMP_WRAP_INSNS;
    size_t wrap_bytes = wrap_len * sizeof(u_cbpf_insn_t);
    size_t wrap_sz    = round_up_page(wrap_bytes);
    long   wrap_map   = u_sys_mmap(0, wrap_sz, U_PROT_READ | U_PROT_WRITE,
                                   U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
    if (wrap_map < 0 && wrap_map >= -4095) {
        raw_syscall(U_NR_munmap, slot_map, (long)slot_sz, 0, 0, 0, 0);
        return wrap_map;
    }
    u_cbpf_insn_t *wrap_buf = (u_cbpf_insn_t *)(uintptr_t)wrap_map;
    u_memcpy(wrap_buf + SECCOMP_WRAP_INSNS, slot_buf, inner_bytes);

    uint64_t tramp_base = (uint64_t)ULEXEC_TRAMPOLINE_VA;
    uint32_t tramp_len  = (g_state.page_size >= 4096U && g_state.page_size <= 65536U)
                          ? (uint32_t)g_state.page_size : 4096U;
    uint32_t tramp_lo   = (uint32_t)(tramp_base & 0xffffffffULL);
    uint32_t tramp_hi   = (uint32_t)(tramp_base >> 32);
    uint32_t tramp_end  = tramp_lo + tramp_len;

    uint64_t saved_mask = 0ULL;
    u_pid_spin_lock_sig(&g_inner_bpf_lock, &saved_mask);

    uint32_t idx = u_atomic_load32_acq(&g_inner_bpf_count);
    if (idx >= SECCOMP_INNER_MAX_FILTERS) {
        u_pid_spin_unlock_sig(&g_inner_bpf_lock, saved_mask);
        raw_syscall(U_NR_munmap, wrap_map, (long)wrap_sz, 0, 0, 0, 0);
        raw_syscall(U_NR_munmap, slot_map, (long)slot_sz, 0, 0, 0, 0);
        return -U_ENOMEM;
    }

    /* Pick a collision-free .trampoline-only getpid(magic) probe tag across both
     * current process slots and any filters inherited across execve(). */
    uint32_t probe_magic = 0U;
    for (uint32_t off = 0U; off < 256U; off++) {
        uint32_t cand = SECCOMP_PROBE_MAGIC_BASE | ((idx + off) & 0xffU);
        int clash = 0;
        for (uint32_t j = 0U; j < idx; j++) {
            if (g_inner_slots[j].probe_magic == cand) {
                clash = 1;
                break;
            }
        }
        if (clash) {
            continue;
        }
        if (raw_syscall(U_NR_getpid, (long)cand, 0, 0, 0, 0, 0) != -U_EKEYEXPIRED) {
            probe_magic = cand;
            break;
        }
    }
    if (probe_magic == 0U) {
        u_pid_spin_unlock_sig(&g_inner_bpf_lock, saved_mask);
        raw_syscall(U_NR_munmap, wrap_map, (long)wrap_sz, 0, 0, 0, 0);
        raw_syscall(U_NR_munmap, slot_map, (long)slot_sz, 0, 0, 0, 0);
        return -U_ENOMEM;
    }

    /* 12-instruction .trampoline IP whitelist + slot probe + accumulator reset (A = 0):
     * - Guest IPs outside .trampoline jump straight to wrap_buf[11] (A = 0 -> guest[0]),
     *   preserving exact Linux cBPF entry state on PIE/shared-lib PCs >= 4 GiB.
     * - .trampoline IPs return ERRNO|EKEYEXPIRED for getpid(probe_magic) (for exact
     *   kernel-truth per-thread membership checks that pass Android parent seccomp)
     *   and ALLOW for all other host syscalls. */
    wrap_buf[0]  = cbpf_stmt(C_BPF_LD  | C_BPF_W   | C_BPF_ABS, C_OFF_IP_HI);
    wrap_buf[1]  = cbpf_jump(C_BPF_JMP | C_BPF_JEQ | C_BPF_K,   tramp_hi,    0U, 9U);
    wrap_buf[2]  = cbpf_stmt(C_BPF_LD  | C_BPF_W   | C_BPF_ABS, C_OFF_IP_LO);
    wrap_buf[3]  = cbpf_jump(C_BPF_JMP | C_BPF_JGE | C_BPF_K,   tramp_lo,    0U, 7U);
    wrap_buf[4]  = cbpf_jump(C_BPF_JMP | C_BPF_JGE | C_BPF_K,   tramp_end,   6U, 0U);
    wrap_buf[5]  = cbpf_stmt(C_BPF_LD  | C_BPF_W   | C_BPF_ABS, C_OFF_NR);
    wrap_buf[6]  = cbpf_jump(C_BPF_JMP | C_BPF_JEQ | C_BPF_K,   (uint32_t)U_NR_getpid, 0U, 3U);
    wrap_buf[7]  = cbpf_stmt(C_BPF_LD  | C_BPF_W   | C_BPF_ABS, C_OFF_ARG0_LO);
    wrap_buf[8]  = cbpf_jump(C_BPF_JMP | C_BPF_JEQ | C_BPF_K,   probe_magic, 0U, 1U);
    wrap_buf[9]  = cbpf_stmt(C_BPF_RET | C_BPF_K,               C_SECCOMP_RET_ERRNO | (uint32_t)U_EKEYEXPIRED);
    wrap_buf[10] = cbpf_stmt(C_BPF_RET | C_BPF_K,               C_SECCOMP_RET_ALLOW);
    wrap_buf[11] = cbpf_stmt(C_BPF_LD  | C_BPF_IMM,             0U);

    u_cbpf_fprog_t wfp;
    u_memset(&wfp, 0, sizeof(wfp));
    wfp.len    = (uint16_t)wrap_len;
    wfp.filter = wrap_buf;

    long r;
    if (via_prctl) {
        r = raw_syscall(U_NR_prctl, C_PR_SET_SECCOMP, C_SECCOMP_MODE_FILTER,
                        (long)(uintptr_t)&wfp, 0, 0, 0);
    } else {
        r = raw_syscall(U_NR_seccomp, C_SECCOMP_SET_MODE_FILTER, (long)flags,
                        (long)(uintptr_t)&wfp, 0, 0, 0);
        if (r == -U_ENOSYS && flags == 0UL) {
            /* Linux 3.5 - 3.16 fallback when seccomp(2) is absent. */
            r = raw_syscall(U_NR_prctl, C_PR_SET_SECCOMP, C_SECCOMP_MODE_FILTER,
                            (long)(uintptr_t)&wfp, 0, 0, 0);
        }
    }

    /* Only record an active slot when the kernel actually installed the filter:
     * failed SECCOMP_FILTER_FLAG_TSYNC (without TSYNC_ESRCH) returns a positive
     * offending TID > 0 without installing anything, while NEW_LISTENER returns
     * a non-negative listener FD on success (never combined with plain TSYNC). */
    int installed = 0;
    if (r == 0) {
        installed = 1;
    } else if (r > 0 && (flags & C_SECCOMP_FILTER_FLAG_NEW_LISTENER) != 0UL &&
               ((flags & C_SECCOMP_FILTER_FLAG_TSYNC) == 0UL ||
                (flags & C_SECCOMP_FILTER_FLAG_TSYNC_ESRCH) != 0UL)) {
        installed = 1;
    }

    if (!installed) {
        u_pid_spin_unlock_sig(&g_inner_bpf_lock, saved_mask);
        raw_syscall(U_NR_munmap, wrap_map, (long)wrap_sz, 0, 0, 0, 0);
        raw_syscall(U_NR_munmap, slot_map, (long)slot_sz, 0, 0, 0, 0);
        return r;
    }

    uint32_t pid = u_host_pid();
    uint32_t tid = ((flags & C_SECCOMP_FILTER_FLAG_TSYNC) != 0UL || !is_multithreaded)
                   ? 0U : u_host_tid();

    g_inner_slots[idx].insns       = slot_buf;
    g_inner_slots[idx].map_sz      = slot_sz;
    g_inner_slots[idx].owner_pid   = pid;
    g_inner_slots[idx].scope_tid   = tid;
    g_inner_slots[idx].probe_magic = probe_magic;
    g_inner_slots[idx].len         = inner_len;
    g_inner_slots[idx]._pad        = 0U;

    if ((flags & C_SECCOMP_FILTER_FLAG_TSYNC) != 0UL) {
        /* TSYNC may synchronize earlier non-TSYNC filters onto sibling threads;
         * invalidate the per-TID cache so siblings re-probe kernel truth. */
        u_atomic_add32_acqrel(&g_tid_cache_gen, 1U);
        for (uint32_t k = 0U; k < SECCOMP_TID_CACHE_SIZE; k++) {
            u_atomic_store64_rel(&g_tid_cache[k], 0ULL);
        }
        u_atomic_add32_acqrel(&g_tid_cache_gen, 1U);
    }

    u_atomic_store32_rel(&g_inner_bpf_count, idx + 1U);
    u_pid_spin_unlock_sig(&g_inner_bpf_lock, saved_mask);
    raw_syscall(U_NR_munmap, wrap_map, (long)wrap_sz, 0, 0, 0, 0);
    return r;
}

static __attribute__((noinline)) long install_strict_mode(int is_multithreaded) {
    /* Emulate SECCOMP_MODE_STRICT safely without killing uProot's .trampoline:
     * allow only read, write, exit, exit_group, rt_sigreturn (plus .trampoline). */
    u_cbpf_insn_t strict_prog[12];
    uint16_t n = 0U;
    strict_prog[n++] = cbpf_stmt(C_BPF_LD  | C_BPF_W   | C_BPF_ABS, C_OFF_NR);
    strict_prog[n++] = cbpf_jump(C_BPF_JMP | C_BPF_JEQ | C_BPF_K, (uint32_t)U_NR_read,       4U, 0U);
    strict_prog[n++] = cbpf_jump(C_BPF_JMP | C_BPF_JEQ | C_BPF_K, (uint32_t)U_NR_write,      3U, 0U);
    strict_prog[n++] = cbpf_jump(C_BPF_JMP | C_BPF_JEQ | C_BPF_K, (uint32_t)U_NR_exit,       2U, 0U);
    strict_prog[n++] = cbpf_jump(C_BPF_JMP | C_BPF_JEQ | C_BPF_K, (uint32_t)U_NR_exit_group, 1U, 0U);
#if defined(U_NR_rt_sigreturn)
    strict_prog[n++] = cbpf_jump(C_BPF_JMP | C_BPF_JEQ | C_BPF_K, (uint32_t)U_NR_rt_sigreturn, 0U, 1U);
#else
    /* aarch64: rt_sigreturn = 139 */
    strict_prog[n++] = cbpf_jump(C_BPF_JMP | C_BPF_JEQ | C_BPF_K, 139U, 0U, 1U);
#endif
    strict_prog[n++] = cbpf_stmt(C_BPF_RET | C_BPF_K, C_SECCOMP_RET_ALLOW);
    strict_prog[n++] = cbpf_stmt(C_BPF_RET | C_BPF_K, C_SECCOMP_RET_KILL_THREAD);
    return install_wrapped_program(strict_prog, n, 0UL, 0, is_multithreaded, 0);
}

long seccomp_chain_handle_seccomp(long op, long flags, long args, int is_multithreaded) {
    if (op == C_SECCOMP_SET_MODE_STRICT) {
        if (flags != 0L || args != 0L) {
            return -U_EINVAL;
        }
        return install_strict_mode(is_multithreaded);
    }
    if (op == C_SECCOMP_SET_MODE_FILTER) {
        if (args == 0L) {
            /* Forward NULL prog probe verbatim so kernel returns -EFAULT for
             * supported flags (e.g. TSYNC, SPEC_ALLOW) and -EINVAL for unsupported
             * flags (e.g. TSYNC_ESRCH on 4.14). */
            return raw_syscall(U_NR_seccomp, op, flags, 0, 0, 0, 0);
        }
        u_cbpf_fprog_t fp;
        int cerr = u_safe_copy_from_user(&fp, (uintptr_t)args, sizeof(fp));
        if (cerr < 0) {
            return cerr;
        }
        if (fp.len == 0U || fp.len > 4096U) {
            return -U_EINVAL;
        }
        if (fp.filter == NULL) {
            return -U_EFAULT;
        }
        return install_wrapped_program(fp.filter, fp.len, (unsigned long)flags, 0, is_multithreaded, 1);
    }
    /* SECCOMP_GET_ACTION_AVAIL (2), SECCOMP_GET_NOTIF_SIZES (3), etc. */
    return raw_syscall(U_NR_seccomp, op, flags, args, 0, 0, 0);
}

long seccomp_chain_handle_prctl_set(long mode, long prog_ptr, int is_multithreaded) {
    if (mode == C_SECCOMP_MODE_STRICT) {
        return install_strict_mode(is_multithreaded);
    }
    if (mode == C_SECCOMP_MODE_FILTER) {
        if (prog_ptr == 0L) {
            return -U_EFAULT;
        }
        u_cbpf_fprog_t fp;
        int cerr = u_safe_copy_from_user(&fp, (uintptr_t)prog_ptr, sizeof(fp));
        if (cerr < 0) {
            return cerr;
        }
        if (fp.len == 0U || fp.len > 4096U) {
            return -U_EINVAL;
        }
        if (fp.filter == NULL) {
            return -U_EFAULT;
        }
        return install_wrapped_program(fp.filter, fp.len, 0UL, 1, is_multithreaded, 1);
    }
    return -U_EINVAL;
}

int seccomp_chain_collect_internal_vmas(ulexec_vma_range_t *out, int cap) {
    if (!out || cap <= 0) {
        return 0;
    }
    uint32_t cnt = u_atomic_load32_acq(&g_inner_bpf_count);
    if (cnt > SECCOMP_INNER_MAX_FILTERS) {
        cnt = SECCOMP_INNER_MAX_FILTERS;
    }
    int n = 0;
    for (uint32_t i = 0U; i < cnt && n < cap; i++) {
        if (g_inner_slots[i].insns != NULL && g_inner_slots[i].map_sz > 0U) {
            out[n].start = (uintptr_t)g_inner_slots[i].insns;
            out[n].end   = (uintptr_t)g_inner_slots[i].insns + g_inner_slots[i].map_sz;
            n++;
        }
    }
    return n;
}

static long write_all_raw(int fd, const void *buf, size_t len) {
    const uint8_t *p = (const uint8_t *)buf;
    size_t off = 0U;
    while (off < len) {
        long w = raw_syscall(U_NR_write, (long)fd, (long)(uintptr_t)(p + off),
                             (long)(len - off), 0, 0, 0);
        if (w == -U_EINTR) continue;
        if (w <= 0) return (w < 0) ? w : -U_EIO;
        off += (size_t)w;
    }
    return 0;
}

static long read_all_raw(int fd, void *buf, size_t len) {
    uint8_t *p = (uint8_t *)buf;
    size_t off = 0U;
    while (off < len) {
        long r = raw_syscall(U_NR_read, (long)fd, (long)(uintptr_t)(p + off),
                             (long)(len - off), 0, 0, 0);
        if (r == -U_EINTR) continue;
        if (r <= 0) return (r < 0) ? r : -U_EIO;
        off += (size_t)r;
    }
    return 0;
}

/* Serialize active inner filters into a non-CLOEXEC memfd for fallback re-execve. */
int seccomp_chain_export_memfd(void) {
    uint32_t cnt = u_atomic_load32_acq(&g_inner_bpf_count);
    if (cnt == 0U) {
        return -1;
    }
    if (cnt > SECCOMP_INNER_MAX_FILTERS) {
        cnt = SECCOMP_INNER_MAX_FILTERS;
    }
    uint32_t cur_tid = u_host_tid();

    long mfd = raw_syscall(U_NR_memfd_create, (long)(uintptr_t)"uproot_ibpf", 0, 0, 0, 0, 0);
    if (mfd < 0) {
        return -1;
    }

    uint32_t active = 0U;
    for (uint32_t i = 0U; i < cnt; i++) {
        const inner_bpf_slot_t *sl = &g_inner_slots[i];
        if (!sl->insns || sl->len == 0U) continue;
        if (!slot_applies_to_cur_tid(sl, i, cur_tid)) continue;
        active++;
    }

    uint32_t hdr[2] = { SECCOMP_IBPF_MAGIC, active };
    if (write_all_raw((int)mfd, hdr, sizeof(hdr)) < 0) {
        raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
        return -1;
    }
    for (uint32_t i = 0U; i < cnt; i++) {
        const inner_bpf_slot_t *sl = &g_inner_slots[i];
        if (!sl->insns || sl->len == 0U) continue;
        if (!slot_applies_to_cur_tid(sl, i, cur_tid)) continue;
        uint32_t flen = (uint32_t)sl->len;
        if (write_all_raw((int)mfd, &flen, sizeof(flen)) < 0 ||
            write_all_raw((int)mfd, sl->insns, (size_t)sl->len * sizeof(u_cbpf_insn_t)) < 0) {
            raw_syscall(U_NR_close, mfd, 0, 0, 0, 0, 0);
            return -1;
        }
    }
    raw_syscall(U_NR_lseek, mfd, 0, U_SEEK_SET, 0, 0, 0);
    return (int)mfd;
}

void seccomp_chain_import_memfd(int fd) {
    if (fd < 0) {
        return;
    }
    raw_syscall(U_NR_lseek, (long)fd, 0, U_SEEK_SET, 0, 0, 0);
    uint32_t hdr[2] = { 0U, 0U };
    if (read_all_raw(fd, hdr, sizeof(hdr)) < 0 || hdr[0] != SECCOMP_IBPF_MAGIC) {
        raw_syscall(U_NR_close, (long)fd, 0, 0, 0, 0, 0);
        return;
    }
    uint32_t cnt = hdr[1];
    if (cnt > SECCOMP_INNER_MAX_FILTERS) {
        cnt = SECCOMP_INNER_MAX_FILTERS;
    }
    uint32_t pid = u_host_pid();
    uint32_t loaded = 0U;
    for (uint32_t i = 0U; i < cnt; i++) {
        uint32_t flen = 0U;
        if (read_all_raw(fd, &flen, sizeof(flen)) < 0 ||
            flen == 0U || flen > SECCOMP_INNER_MAX_INSNS) {
            break;
        }
        size_t bytes = (size_t)flen * sizeof(u_cbpf_insn_t);
        size_t msz   = round_up_page(bytes);
        long   mp    = u_sys_mmap(0, msz, U_PROT_READ | U_PROT_WRITE,
                                  U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
        if (mp < 0 && mp >= -4095) {
            break;
        }
        if (read_all_raw(fd, (void *)(uintptr_t)mp, bytes) < 0) {
            raw_syscall(U_NR_munmap, mp, (long)msz, 0, 0, 0, 0);
            break;
        }
        g_inner_slots[loaded].insns       = (u_cbpf_insn_t *)(uintptr_t)mp;
        g_inner_slots[loaded].map_sz      = msz;
        g_inner_slots[loaded].owner_pid   = pid;
        g_inner_slots[loaded].scope_tid   = 0U;
        g_inner_slots[loaded].probe_magic = 0U;
        g_inner_slots[loaded].len         = (uint16_t)flen;
        g_inner_slots[loaded]._pad        = 0U;
        loaded++;
    }
    u_atomic_store32_rel(&g_inner_bpf_count, loaded);
    raw_syscall(U_NR_close, (long)fd, 0, 0, 0, 0, 0);
}
