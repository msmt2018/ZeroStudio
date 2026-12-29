/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

#include "ulexec.h"

/* =========================================================================
 * Linux AArch64 cBPF & Seccomp ABI Definitions (Freestanding)
 * Verified against <linux/filter.h> and <linux/seccomp.h> on AArch64:
 *   sizeof(struct sock_filter)  = 8
 *   sizeof(struct sock_fprog)   = 16
 *   sizeof(struct seccomp_data) = 64
 *     nr                  @ 0
 *     arch                @ 4
 *     instruction_pointer @ 8  (lo @ 8, hi @ 12 on LE)
 *     args[0..5]          @ 16 (args[0] lo @ 16, hi @ 20 on LE)
 * ========================================================================= */

#define U_BPF_LD   0x00
#define U_BPF_W    0x00
#define U_BPF_ALU  0x04
#define U_BPF_ABS  0x20
#define U_BPF_AND  0x50
#define U_BPF_JMP  0x05
#define U_BPF_JEQ  0x10
#define U_BPF_JGT  0x20
#define U_BPF_JGE  0x30
#define U_BPF_JSET 0x40
#define U_BPF_K    0x00
#define U_BPF_RET  0x06

#define U_SECCOMP_RET_ALLOW             0x7fff0000U
#define U_SECCOMP_RET_TRAP              (0x00030000U | UPROOT_TRAP_TAG)
#define U_SECCOMP_SET_MODE_FILTER       1L
#define U_SECCOMP_MODE_FILTER           2L
#define U_PR_GET_KEEPCAPS               7L
#define U_PR_SET_KEEPCAPS               8L
#define U_PR_GET_SECCOMP                21L
#define U_PR_SET_SECCOMP                22L
#define U_PR_CAPBSET_READ               23L
#define U_PR_CAPBSET_DROP               24L
#define U_PR_SET_NO_NEW_PRIVS           38L
#define U_PR_CAP_AMBIENT                47L
#define U_PR_SET_SYSCALL_USER_DISPATCH  59L
#define U_PR_SYS_DISPATCH_ON            1L

#define U_OFF_NR       0U
#define U_OFF_ARCH     4U
#define U_OFF_IP_LO    8U
#define U_OFF_IP_HI    12U
#define U_OFF_ARG0_LO  16U
#define U_OFF_ARG1_LO  24U
#define U_OFF_ARG2_LO  32U
#define U_OFF_ARG3_LO  40U
#define U_OFF_ARG4_LO  48U
#define U_OFF_ARG4_HI  52U

#define U_SIGSYS       31U

#define SECCOMP_MAX_TRAPS 224U
#define SECCOMP_MAX_INSNS 768U

/* Userspace selector byte for Tier-1 PR_SET_SYSCALL_USER_DISPATCH (0=allow, 1=block). */
volatile uint8_t g_sud_selector = 0;

typedef struct {
    uint16_t code;
    uint8_t  jt;
    uint8_t  jf;
    uint32_t k;
} u_sock_filter_t;

typedef struct {
    uint16_t               len;
    const u_sock_filter_t *filter;
} u_sock_fprog_t;

static inline u_sock_filter_t bpf_stmt(uint16_t code, uint32_t k) {
    u_sock_filter_t f;
    f.code = code;
    f.jt   = 0;
    f.jf   = 0;
    f.k    = k;
    return f;
}

static inline u_sock_filter_t bpf_jump(uint16_t code, uint32_t k, uint8_t jt, uint8_t jf) {
    u_sock_filter_t f;
    f.code = code;
    f.jt   = jt;
    f.jf   = jf;
    f.k    = k;
    return f;
}

static int add_trap_list(uint32_t *dst, size_t *count, size_t cap,
                         const uint32_t *src, size_t n) {
    for (size_t i = 0; i < n; i++) {
        uint32_t nr = src[i];
        int dup = 0;
        for (size_t j = 0; j < *count; j++) {
            if (dst[j] == nr) {
                dup = 1;
                break;
            }
        }
        if (!dup) {
            if (*count >= cap) {
                return -U_EINVAL;
            }
            dst[(*count)++] = nr;
        }
    }
    return 0;
}

static int bpf_emit(u_sock_filter_t *insns, size_t *n, size_t cap, u_sock_filter_t f) {
    if (*n >= cap) {
        return -U_EINVAL;
    }
    insns[(*n)++] = f;
    return 0;
}

/* Trap `nr` when arg at `arg_off` matches `eq_val` and/or lies in [lo, hi]. */
static int bpf_emit_nr_arg_match(u_sock_filter_t *insns, size_t *n, size_t cap,
                                 uint32_t nr, uint32_t arg_off,
                                 int has_eq, uint32_t eq_val,
                                 int has_range, uint32_t lo, uint32_t hi) {
    if (!has_eq && !has_range) {
        return 0;
    }
    uint8_t skip = (has_eq && has_range) ? 6U : (has_range ? 5U : 4U);
    if (*n + (size_t)skip + 1U > cap) {
        return -U_EINVAL;
    }
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, nr, 0, skip);
    insns[(*n)++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, arg_off);
    if (has_eq && has_range) {
        insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, eq_val, 2, 0);
        insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, lo, 0, 2);
        insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGT | U_BPF_K, hi, 1, 0);
    } else if (has_eq) {
        insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, eq_val, 0, 1);
    } else {
        insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, lo, 0, 2);
        insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGT | U_BPF_K, hi, 1, 0);
    }
    insns[(*n)++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
    insns[(*n)++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    return 0;
}

static int bpf_emit_nr_two_eq(u_sock_filter_t *insns, size_t *n, size_t cap,
                              uint32_t nr, uint32_t off1, uint32_t v1,
                              uint32_t off2, uint32_t v2) {
    if (*n + 7U > cap) {
        return -U_EINVAL;
    }
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, nr, 0, 6);
    insns[(*n)++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, off1);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, v1, 0, 3);
    insns[(*n)++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, off2);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, v2, 0, 1);
    insns[(*n)++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
    insns[(*n)++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    return 0;
}

/* Trap `nr` when arg0 lies in [fd_lo, fd_hi] OR 64-bit arg at (off_lo, off_hi) != 0. */
static int bpf_emit_nr_nz64_or_fd_range(u_sock_filter_t *insns, size_t *n, size_t cap,
                                        uint32_t nr, uint32_t off_lo, uint32_t off_hi,
                                        uint32_t fd_lo, uint32_t fd_hi) {
    if (*n + 10U > cap) {
        return -U_EINVAL;
    }
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, nr, 0, 9);
    insns[(*n)++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, U_OFF_ARG0_LO);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, fd_lo, 0, 1);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGT | U_BPF_K, fd_hi, 0, 4);
    insns[(*n)++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, off_lo);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 0U, 0, 2);
    insns[(*n)++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, off_hi);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 0U, 1, 0);
    insns[(*n)++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
    insns[(*n)++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    return 0;
}

/* Trap `nr` when arg0 lies in [lo1, hi1] OR [lo2, hi2] OR 64-bit arg != 0. */
static int bpf_emit_nr_nz64_or_two_fd_ranges(u_sock_filter_t *insns, size_t *n, size_t cap,
                                             uint32_t nr, uint32_t off_lo, uint32_t off_hi,
                                             uint32_t lo1, uint32_t hi1,
                                             uint32_t lo2, uint32_t hi2) {
    if (*n + 12U > cap) {
        return -U_EINVAL;
    }
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, nr, 0, 11);
    insns[(*n)++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG0_LO);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, lo1, 0, 1);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGT | U_BPF_K, hi1, 0, 6);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, lo2, 0, 1);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGT | U_BPF_K, hi2, 0, 4);
    insns[(*n)++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, off_lo);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 0U, 0, 2);
    insns[(*n)++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, off_hi);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 0U, 1, 0);
    insns[(*n)++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
    insns[(*n)++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    return 0;
}

/* Trap `nr` when arg at `arg_off` lies in [lo1, hi1] OR [lo2, hi2] (or == eq_val). */
static int bpf_emit_nr_arg_two_ranges(u_sock_filter_t *insns, size_t *n, size_t cap,
                                      uint32_t nr, uint32_t arg_off,
                                      uint32_t lo1, uint32_t hi1,
                                      uint32_t lo2, uint32_t hi2,
                                      int has_eq, uint32_t eq_val) {
    uint8_t skip = has_eq ? 8U : 7U;
    if (*n + (size_t)skip + 1U > cap) {
        return -U_EINVAL;
    }
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, nr, 0, skip);
    insns[(*n)++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, arg_off);
    if (has_eq) {
        insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, eq_val, 4, 0);
    }
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, lo1, 0, 1);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGT | U_BPF_K, hi1, 0, 2);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, lo2, 0, 2);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JGT | U_BPF_K, hi2, 1, 0);
    insns[(*n)++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
    insns[(*n)++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    return 0;
}

/* Trap fcntl/fcntl64 only for F_DUPFD / F_DUPFD_CLOEXEC; other cmds stay native. */
static int bpf_emit_fcntl_dup(u_sock_filter_t *insns, size_t *n, size_t cap, uint32_t nr) {
    if (*n + 6U > cap) {
        return -U_EINVAL;
    }
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, nr, 0, 5);
    insns[(*n)++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, U_OFF_ARG1_LO);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, (uint32_t)U_F_DUPFD, 1, 0);
    insns[(*n)++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, (uint32_t)U_F_DUPFD_CLOEXEC, 0, 1);
    insns[(*n)++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
    insns[(*n)++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    return 0;
}

/* Check /proc/self/environ for "<name>=1" (used for TDOCKER_NO_RECVMSG_TRAP=1). */
static __attribute__((noinline)) int seccomp_env_enabled(const char *name) {
    size_t klen = u_strlen(name);
    if (klen == 0U || klen > 64U) {
        return 0;
    }
    long fd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)"/proc/self/environ",
                          U_O_RDONLY | U_O_CLOEXEC, 0, 0, 0);
    if (fd < 0) {
        return 0;
    }
    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (!sc) {
        raw_syscall(U_NR_close, fd, 0, 0, 0, 0, 0);
        return 0;
    }
    char *buf = sc->path_a;
    const size_t cap = sizeof(sc->path_a) - 1U;
    size_t carry = 0;
    int skip_until_nul = 0;
    int enabled = 0;
    size_t total = 0;

    while (total < 262144U && !enabled) {
        long nr = raw_syscall(U_NR_read, fd, (long)(uintptr_t)(buf + carry),
                              (long)(cap - carry), 0, 0, 0);
        if (nr == -U_EINTR) {
            continue;
        }
        if (nr <= 0) {
            if (carry > klen + 1U && !skip_until_nul &&
                u_strncmp(buf, name, klen) == 0 && buf[klen] == '=' &&
                buf[klen + 1U] == '1') {
                enabled = 1;
            }
            break;
        }
        total += (size_t)nr;
        size_t valid = carry + (size_t)nr;
        size_t start = 0;
        for (size_t i = 0; i < valid; i++) {
            if (buf[i] == '\0') {
                if (!skip_until_nul && i >= start + klen + 2U &&
                    u_strncmp(buf + start, name, klen) == 0 &&
                    buf[start + klen] == '=' &&
                    buf[start + klen + 1U] == '1' &&
                    (i == start + klen + 2U)) {
                    enabled = 1;
                    break;
                }
                skip_until_nul = 0;
                start = i + 1U;
            }
        }
        if (enabled) {
            break;
        }
        if (start < valid) {
            size_t rem = valid - start;
            if (rem >= cap - 128U) {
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
    ulexec_release_scratch(sc);
    return enabled;
}

int seccomp_install_bpf(void) {
    static const uint32_t vfs_traps[] = {
        U_NR_openat,
        U_NR_faccessat,
        U_NR_faccessat2,
        U_NR_newfstatat,
        U_NR_fstat,
        U_NR_statx,
        U_NR_readlinkat,
        U_NR_mknodat,
        U_NR_mkdirat,
        U_NR_unlinkat,
        U_NR_renameat,
        U_NR_renameat2,
        U_NR_symlinkat,
        U_NR_linkat,
        U_NR_chdir,
        U_NR_fchdir,
        U_NR_getcwd,
        U_NR_wait4,
        U_NR_waitid,
        U_NR_fchmod,
        U_NR_fchmodat,
        U_NR_fchmodat2,
        U_NR_fchown,
        U_NR_fchownat,
        U_NR_utimensat,
        U_NR_truncate,
        U_NR_ftruncate,
        U_NR_setxattr,
        U_NR_lsetxattr,
        U_NR_fsetxattr,
        U_NR_getxattr,
        U_NR_lgetxattr,
        U_NR_fgetxattr,
        U_NR_listxattr,
        U_NR_llistxattr,
        U_NR_flistxattr,
        U_NR_removexattr,
        U_NR_lremovexattr,
        U_NR_fremovexattr,
        U_NR_statfs,
        U_NR_flock,
        U_NR_inotify_add_watch,
        U_NR_execve,
        U_NR_execveat,
#if defined(__x86_64__)
        U_NR_open,
        U_NR_creat,
        U_NR_stat,
        U_NR_lstat,
        U_NR_access,
        U_NR_mkdir,
        U_NR_rmdir,
        U_NR_unlink,
        U_NR_rename,
        U_NR_symlink,
        U_NR_link,
        U_NR_readlink,
        U_NR_chmod,
        U_NR_chown,
        U_NR_lchown,
        U_NR_mknod,
        U_NR_utime,
        U_NR_utimes,
        U_NR_futimesat,
#elif defined(__arm__)
        U_NR_open,
        U_NR_creat,
        U_NR_stat,
        U_NR_lstat,
        U_NR_fstat32,
        U_NR_stat64,
        U_NR_lstat64,
        U_NR_access,
        U_NR_mkdir,
        U_NR_rmdir,
        U_NR_unlink,
        U_NR_rename,
        U_NR_symlink,
        U_NR_link,
        U_NR_readlink,
        U_NR_chmod,
        U_NR_mknod,
        U_NR_lchown,
        U_NR_fchown16,
        U_NR_chown,
        U_NR_lchown32,
        U_NR_chown32,
        U_NR_truncate64,
        U_NR_ftruncate64,
        U_NR_statfs64,
        U_NR_utimensat_time64,
        U_NR_utimes,
        U_NR_futimesat,
#endif
    };

    static const uint32_t fakeroot_traps[] = {
        U_NR_getuid,
        U_NR_geteuid,
        U_NR_getgid,
        U_NR_getegid,
        U_NR_getresuid,
        U_NR_getresgid,
        U_NR_setregid,
        U_NR_setgid,
        U_NR_setreuid,
        U_NR_setresuid,
        U_NR_setresgid,
        U_NR_setfsuid,
        U_NR_setfsgid,
        U_NR_getgroups,
        U_NR_setgroups,
        U_NR_sethostname,
        U_NR_setdomainname,
        U_NR_mount,
        U_NR_umount2,
        U_NR_listen,
        U_NR_sched_setparam,
        U_NR_sched_setscheduler,
    };

    static const uint32_t id_read_traps[] = {
        U_NR_getuid,
        U_NR_geteuid,
        U_NR_getgid,
        U_NR_getegid,
        U_NR_getresuid,
        U_NR_getresgid,
    };

    static const uint32_t pid_traps[] = {
        U_NR_getpid,
        U_NR_getppid,
        /* Do NOT trap U_NR_gettid in BPF: Go's runtime.clone (sys_linux_arm64.s)
         * stashes fn/gp/mp below SP ([sp-0x18..-0x08]) in new threads and calls
         * SYS_gettid BEFORE installing sigaltstack; a SIGSYS rt_sigframe pushed
         * onto SP clobbers those slots and SIGSEGVs every Go ARM64 binary. */
        U_NR_rt_sigtimedwait,
#if defined(__arm__)
        U_NR_rt_sigtimedwait_time64,
#endif
    };

    static const uint32_t polyfill_traps[] = {
        U_NR_kill,
        U_NR_tkill,
        U_NR_tgkill,
        U_NR_rt_sigqueueinfo,
        U_NR_rt_tgsigqueueinfo,
#if defined(__x86_64__) || defined(__arm__)
        U_NR_vfork,
#endif
        U_NR_clone3,
        U_NR_rseq,
        U_NR_io_uring_setup,
        U_NR_io_uring_enter,
        U_NR_io_uring_register,
        U_NR_openat2,
        U_NR_close_range,
        U_NR_accept,
        U_NR_epoll_pwait2,
        U_NR_landlock_create_ruleset,
        U_NR_landlock_add_rule,
        U_NR_landlock_restrict_self,
        U_NR_futex_waitv,
        U_NR_memfd_create,
        U_NR_setuid,
        U_NR_seccomp,
        U_NR_unshare,
        U_NR_setns,
        U_NR_mount,
        U_NR_umount2,
        U_NR_pivot_root,
        U_NR_open_tree,
        U_NR_move_mount,
        U_NR_fsopen,
        U_NR_fsconfig,
        U_NR_fsmount,
        U_NR_fspick,
        U_NR_mount_setattr,
        U_NR_statmount,
        U_NR_listmount,
        U_NR_capget,
        U_NR_capset,
        U_NR_chroot,
    };

    static const uint32_t uname_traps[] = {
        U_NR_uname,
    };

    static const uint32_t net_traps[] = {
        U_NR_bind,
        U_NR_listen,
        U_NR_accept4,
        U_NR_connect,
        U_NR_getsockname,
        U_NR_getpeername,
        U_NR_sendmsg,
        U_NR_sendmmsg,
    };

    static const uint32_t cred_msg_traps[] = {
        U_NR_sendmsg,
        U_NR_sendmmsg,
    };

    static const uint32_t vshm_traps[] = {
        U_NR_shmget,
        U_NR_shmat,
        U_NR_shmdt,
        U_NR_shmctl,
        U_NR_semget,
        U_NR_semop,
        U_NR_semctl,
        U_NR_semtimedop,
#if defined(__arm__)
        U_NR_semtimedop_time64,
#endif
    };

    static const uint32_t ovl_traps[] = {
        U_NR_getdents64,
#if defined(__x86_64__) || defined(__arm__)
        U_NR_getdents,
#endif
    };

    static const uint32_t ino_traps[] = {
        U_NR_inotify_init1,
        U_NR_inotify_rm_watch,
#ifdef U_NR_inotify_init
        U_NR_inotify_init,
#endif
    };

    static const uint32_t vproc_traps[] = {
        U_NR_fstatfs,
#if defined(__arm__)
        U_NR_fstatfs64,
#endif
    };

    int ovl_active      = vfs_overlay_active();
    int vproc_active    = (g_state.cfg.flags & ULEXEC_FLAG_VPROC) ? 1 : 0;
    int link2sym_active = (g_state.cfg.flags & ULEXEC_FLAG_LINK2SYM) ? 1 : 0;
    int want_peercred   = ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) || g_state.init_pid > 0) ? 1 : 0;

    uint32_t trap_nrs[SECCOMP_MAX_TRAPS];
    size_t n_traps = 0;
    int bpf_err = 0;

    bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, vfs_traps,
                             sizeof(vfs_traps) / sizeof(vfs_traps[0]));
    bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, polyfill_traps,
                             sizeof(polyfill_traps) / sizeof(polyfill_traps[0]));

    if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, fakeroot_traps,
                                 sizeof(fakeroot_traps) / sizeof(fakeroot_traps[0]));
    } else if (vproc_active) {
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, id_read_traps,
                                 sizeof(id_read_traps) / sizeof(id_read_traps[0]));
    }
    if (g_state.init_pid > 0 || (g_state.cfg.flags & (ULEXEC_FLAG_FAKE_ROOT | ULEXEC_FLAG_VPROC))) {
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, pid_traps,
                                 sizeof(pid_traps) / sizeof(pid_traps[0]));
    }
    if (g_state.cfg.flags & ULEXEC_FLAG_SPOOF_UNAME) {
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, uname_traps,
                                 sizeof(uname_traps) / sizeof(uname_traps[0]));
    }
    if (g_state.cfg.flags & (ULEXEC_FLAG_NET_REMAP | ULEXEC_FLAG_UNIX_REMAP)) {
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, net_traps,
                                 sizeof(net_traps) / sizeof(net_traps[0]));
    }
    if (want_peercred) {
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, cred_msg_traps,
                                 sizeof(cred_msg_traps) / sizeof(cred_msg_traps[0]));
    }
    if (g_state.cfg.flags & ULEXEC_FLAG_VSHM) {
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, vshm_traps,
                                 sizeof(vshm_traps) / sizeof(vshm_traps[0]));
    }
    if (ovl_active || vproc_active || link2sym_active) {
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, ovl_traps,
                                 sizeof(ovl_traps) / sizeof(ovl_traps[0]));
    }
    if (vproc_active) {
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, vproc_traps,
                                 sizeof(vproc_traps) / sizeof(vproc_traps[0]));
    }
    if (link2sym_active) {
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, ino_traps,
                                 sizeof(ino_traps) / sizeof(ino_traps[0]));
    }
    /* Wave 3A #27: Strictly conditional BPF traps (0% overhead when inactive!). */
    if (g_state.lmkd_fake_ram > 0ULL) {
        static const uint32_t sysinfo_trap[] = { U_NR_sysinfo };
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, sysinfo_trap, 1U);
    }
    if (g_state.lmkd_cpu_mask != 0ULL) {
        static const uint32_t aff_set_trap[] = { U_NR_sched_setaffinity };
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, aff_set_trap, 1U);
    } else if (g_state.lmkd_fake_cpus > 0U) {
        static const uint32_t aff_get_trap[] = { U_NR_sched_getaffinity };
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, aff_get_trap, 1U);
    }
#if defined(__x86_64__) || defined(__arm__)
    if (g_state.lmkd_max_procs > 0U || (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT)) {
        static const uint32_t fork_trap[] = { U_NR_fork };
        bpf_err |= add_trap_list(trap_nrs, &n_traps, SECCOMP_MAX_TRAPS, fork_trap, 1U);
    }
#endif
    if (bpf_err != 0 || n_traps > 255U) {
        return -U_EINVAL;
    }

    u_sock_filter_t insns[SECCOMP_MAX_INSNS];
    size_t n = 0;

    uint64_t tramp_base = (uint64_t)ULEXEC_TRAMPOLINE_VA;
    uint32_t tramp_len  = (g_state.page_size >= 4096U && g_state.page_size <= 65536U)
                          ? (uint32_t)g_state.page_size : 4096U;
    uint32_t tramp_lo   = (uint32_t)(tramp_base & 0xffffffffULL);
    uint32_t tramp_hi   = (uint32_t)(tramp_base >> 32);
    uint32_t tramp_end  = tramp_lo + tramp_len;

    /* 1. Whitelist all syscalls originating from .trampoline
     *    (raw_syscall, raw_clone_trampoline, ulexec_sigreturn_restorer). */
    insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_IP_HI);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, tramp_hi, 0, 4);
    insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_IP_LO);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, tramp_lo, 0, 2);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, tramp_end, 1, 0);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);

    /* 1b. Verify seccomp_data.arch matches native AUDIT_ARCH_* before matching nr. */
    insns[n++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, U_OFF_ARCH);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_AUDIT_ARCH, 1, 0);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);

    /* 2. Load syscall number into accumulator A. */
    insns[n++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, U_OFF_NR);

    /* 3. Always trap rt_sigaction (cold startup path):
     *    - Blocks overriding SIGSYS handler (a0 == 31)
     *    - Strips SIGSYS bit from act->sa_mask for ALL other signals (e.g. OpenSSL
     *      SIGILL probe, musl SIGRT_1/SIGSETXID, JVM SIGSEGV) so no signal handler
     *      can ever run with SIGSYS masked and die on a trapped syscall! */
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_rt_sigaction, 0, 1);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);

    /* 3b. Conditional hot-path check: rt_sigprocmask(SIG_BLOCK|SIG_SETMASK, ...) -> TRAP
     *     so guest libc (e.g. musl setresuid/fork) can never block SIGSYS (which causes
     *     the kernel to force SIG_DFL and kill the process on the next trapped syscall!). */
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_rt_sigprocmask, 0, 4);
    insns[n++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, U_OFF_ARG0_LO);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 1U /* SIG_UNBLOCK */, 1, 0);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);

    /* 4. Conditional hot-path checks: protect cfg_fd (999), lazy root_dir_fd (998),
     *    upper_dir_fd (997), vshm lock_fds (900..963), and overlay dir_fds/merged_fds
     *    (700..899) while letting regular guest close(fd < 700) and lseek(fd < 700)
     *    run natively. */
    int vnet_active = (g_state.cfg.flags & (ULEXEC_FLAG_NET_REMAP | ULEXEC_FLAG_UNIX_REMAP)) ? 1 : 0;
    int vshm_active = (g_state.cfg.flags & ULEXEC_FLAG_VSHM) ? 1 : 0;
    int has_cfg_fd  = (g_state.cfg_fd >= 0) ? 1 : 0;
    uint32_t cfg_fd_u = has_cfg_fd ? (uint32_t)g_state.cfg_fd : 0U;

    int close_has_eq    = has_cfg_fd;
    uint32_t close_eq   = cfg_fd_u;
    uint32_t close_lo   = 0U;
    uint32_t close_hi   = 0U;
    if (g_state.fd_band_high) {
        /* High-FD dual-tier mode:
         *  Low tier  [960..1023]: select()-safe INO [960..975], NL [976..991], CG [992..1023]
         *  High tier [3712..4095]: overflow INO/NL/CG + OVL_DIR/MERGED + VSHM + OVL_LOWER + EXEC/UPPER/ROOT/CFG */
        uint32_t lo1 = link2sym_active ? (uint32_t)ULEXEC_INO_LO_BASE : (uint32_t)ULEXEC_NL_LO_BASE;
        uint32_t hi1 = vproc_active    ? (uint32_t)ULEXEC_CG_LO_END   : (uint32_t)ULEXEC_NL_LO_END;
        uint32_t lo2 = link2sym_active ? (uint32_t)ULEXEC_INO_FD_BASE : (uint32_t)ULEXEC_NL_FD_BASE;
        uint32_t hi2 = (uint32_t)ULEXEC_CFG_FD_TARGET;
        if (has_cfg_fd && cfg_fd_u >= lo2 && cfg_fd_u <= hi2) {
            close_has_eq = 0;
        }
        bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_close,
                                              U_OFF_ARG0_LO, lo1, hi1, lo2, hi2,
                                              close_has_eq, close_eq);
    } else {
        uint32_t fd_band_lo = link2sym_active ? (uint32_t)ULEXEC_INO_FD_BASE
                                              : (vproc_active ? (uint32_t)ULEXEC_CG_FD_BASE
                                                              : (uint32_t)ULEXEC_NL_FD_BASE);
        if (ovl_active) {
            close_lo = fd_band_lo;
            close_hi = (uint32_t)ULEXEC_CFG_FD_TARGET;
            if (has_cfg_fd && cfg_fd_u >= close_lo && cfg_fd_u <= close_hi) {
                close_has_eq = 0;
            }
            bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_close,
                                             U_OFF_ARG0_LO, close_has_eq, close_eq,
                                             1, close_lo, close_hi);
        } else {
            if (has_cfg_fd && cfg_fd_u == (uint32_t)ULEXEC_CFG_FD_TARGET) {
                close_has_eq = 0;
                close_lo     = vshm_active ? (uint32_t)ULEXEC_VSHM_FD_BASE
                                           : (((g_state.gpu_enabled & 12U) != 0U)
                                              ? (uint32_t)ULEXEC_VDRM_FD_BASE
                                              : (uint32_t)ULEXEC_UPPER_FD_TARGET);
                close_hi     = (uint32_t)ULEXEC_CFG_FD_TARGET;
            } else {
                close_lo = vshm_active ? (uint32_t)ULEXEC_VSHM_FD_BASE
                                       : (((g_state.gpu_enabled & 12U) != 0U)
                                          ? (uint32_t)ULEXEC_VDRM_FD_BASE
                                          : (uint32_t)ULEXEC_UPPER_FD_TARGET);
                close_hi = (uint32_t)ULEXEC_ROOT_FD_TARGET;
            }
            bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_close,
                                                  U_OFF_ARG0_LO,
                                                  fd_band_lo,
                                                  (uint32_t)ULEXEC_NL_FD_END,
                                                  close_lo, close_hi,
                                                  close_has_eq, close_eq);
        }
    }

    if (ovl_active || vproc_active) {
        /* Trap lseek/_llseek only for tracked cgroup/vproc dir and overlay dir bands. */
        uint32_t lseek_lo = vproc_active ? (uint32_t)ULEXEC_CG_FD_BASE
                                         : (uint32_t)ULEXEC_OVL_DIR_FD_BASE;
        uint32_t lseek_hi = ovl_active   ? (uint32_t)ULEXEC_OVL_FD_BAND_END
                                         : (uint32_t)ULEXEC_CG_FD_END;
        if (g_state.fd_band_high && vproc_active) {
            bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_lseek,
                                                  U_OFF_ARG0_LO,
                                                  (uint32_t)ULEXEC_CG_LO_BASE,
                                                  (uint32_t)ULEXEC_CG_LO_END,
                                                  lseek_lo, lseek_hi, 0, 0U);
#if defined(__arm__)
            bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR__llseek,
                                                  U_OFF_ARG0_LO,
                                                  (uint32_t)ULEXEC_CG_LO_BASE,
                                                  (uint32_t)ULEXEC_CG_LO_END,
                                                  lseek_lo, lseek_hi, 0, 0U);
#endif
        } else {
            bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_lseek,
                                             U_OFF_ARG0_LO, 0, 0U,
                                             1, lseek_lo, lseek_hi);
#if defined(__arm__)
            bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR__llseek,
                                             U_OFF_ARG0_LO, 0, 0U,
                                             1, lseek_lo, lseek_hi);
#endif
        }
    }

    /* Always trap dup/dup2/dup3/fcntl(F_DUPFD*) to protect internal FDs and enforce
     * virtual RLIMIT_NOFILE exact errnos (EMFILE/EBADF/EINVAL) across all modes. */
    (void)vnet_active;
    bpf_err |= bpf_emit(insns, &n, SECCOMP_MAX_INSNS,
                        bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_dup, 0, 1));
    bpf_err |= bpf_emit(insns, &n, SECCOMP_MAX_INSNS,
                        bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP));
    bpf_err |= bpf_emit(insns, &n, SECCOMP_MAX_INSNS,
                        bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_dup3, 0, 1));
    bpf_err |= bpf_emit(insns, &n, SECCOMP_MAX_INSNS,
                        bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP));
#if defined(__x86_64__) || defined(__arm__)
    bpf_err |= bpf_emit(insns, &n, SECCOMP_MAX_INSNS,
                        bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_dup2, 0, 1));
    bpf_err |= bpf_emit(insns, &n, SECCOMP_MAX_INSNS,
                        bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP));
#endif
    bpf_err |= bpf_emit_fcntl_dup(insns, &n, SECCOMP_MAX_INSNS, U_NR_fcntl);
#if defined(__arm__)
    bpf_err |= bpf_emit_fcntl_dup(insns, &n, SECCOMP_MAX_INSNS, U_NR_fcntl64);
#endif

    /* #4 Dynamic High-FD Band: Trap ONLY RLIMIT_NOFILE(7) on prlimit64/getrlimit/setrlimit
     * so kernel RLIMIT_NOFILE stays >= ULEXEC_FD_BAND_FLOOR while guest sees exact limits. */
    bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_prlimit64,
                                     U_OFF_ARG1_LO, 1, (uint32_t)U_RLIMIT_NOFILE,
                                     0, 0U, 0U);
#if defined(U_NR_getrlimit)
    bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_getrlimit,
                                     U_OFF_ARG0_LO, 1, (uint32_t)U_RLIMIT_NOFILE,
                                     0, 0U, 0U);
#endif
#if defined(U_NR_ugetrlimit)
    bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_ugetrlimit,
                                     U_OFF_ARG0_LO, 1, (uint32_t)U_RLIMIT_NOFILE,
                                     0, 0U, 0U);
#endif
#if defined(U_NR_setrlimit)
    bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_setrlimit,
                                     U_OFF_ARG0_LO, 1, (uint32_t)U_RLIMIT_NOFILE,
                                     0, 0U, 0U);
#endif

    /* 4a. Conditional hot-path check: getsockopt(fd, SOL_SOCKET(1), SO_PEERCRED(17), ...)
     *     and getsockopt(fd, IPPROTO_IPV6(41), IPV6_V6ONLY(26), ...) when NET_REMAP is set.
     *     SO_ERROR/TCP_INFO/etc. stay at native kernel speed! */
    int want_v6only   = (g_state.cfg.flags & ULEXEC_FLAG_NET_REMAP) ? 1 : 0;
    if (want_peercred && want_v6only) {
        if (n + 10U > SECCOMP_MAX_INSNS) {
            return -U_EINVAL;
        }
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_getsockopt, 0, 9);
        insns[n++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, U_OFF_ARG1_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 1U /* SOL_SOCKET */, 0, 2);
        insns[n++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, U_OFF_ARG2_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 17U /* SO_PEERCRED */, 3, 4);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 41U /* IPPROTO_IPV6 */, 0, 3);
        insns[n++] = bpf_stmt(U_BPF_LD | U_BPF_W | U_BPF_ABS, U_OFF_ARG2_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 26U /* IPV6_V6ONLY */, 0, 1);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    } else if (want_peercred) {
        bpf_err |= bpf_emit_nr_two_eq(insns, &n, SECCOMP_MAX_INSNS, U_NR_getsockopt,
                                      U_OFF_ARG1_LO, 1U /* SOL_SOCKET */,
                                      U_OFF_ARG2_LO, 17U /* SO_PEERCRED */);
    } else if (want_v6only) {
        bpf_err |= bpf_emit_nr_two_eq(insns, &n, SECCOMP_MAX_INSNS, U_NR_getsockopt,
                                      U_OFF_ARG1_LO, 41U /* IPPROTO_IPV6 */,
                                      U_OFF_ARG2_LO, 26U /* IPV6_V6ONLY */);
    }

    if (want_v6only) {
        /* Non-root ICMPv6/raw ping & IPv6 dual-stack: trap setsockopt for SOL_RAW(255) /
         * IPPROTO_ICMPV6(58) (even after dup2/xmove_fd!) OR IPV6_V6ONLY while
         * leaving all TCP/UDP/UNIX setsockopt() at native kernel speed. */
        if (n + 9U > SECCOMP_MAX_INSNS) {
            return -U_EINVAL;
        }
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_setsockopt, 0, 8);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG1_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 255U /* SOL_RAW */, 4, 0);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 58U /* IPPROTO_ICMPV6 */, 3, 0);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 41U /* IPPROTO_IPV6 */, 0, 3);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG2_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 26U /* IPV6_V6ONLY */, 0, 1);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    } else {
        /* #5 non-root ping: Trap setsockopt ONLY for SOL_RAW(255) / IPPROTO_ICMPV6(58)
         * (works even after dup2/xmove_fd to low FDs!). */
        if (n + 6U > SECCOMP_MAX_INSNS) {
            return -U_EINVAL;
        }
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_setsockopt, 0, 5);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG1_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 255U /* SOL_RAW */, 1, 0);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, 58U /* IPPROTO_ICMPV6 */, 0, 1);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    }

    /* 4b. Conditional hot-path checks: sendto/recvfrom(..., addr != NULL, ...) OR
     *     netlink FD band -> TRAP, else ALLOW so connected TCP/UDP send()/recv()
     *     on regular FDs run at native kernel speed! */
    if (vnet_active) {
        if (g_state.fd_band_high) {
            bpf_err |= bpf_emit_nr_nz64_or_two_fd_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_sendto,
                                                         U_OFF_ARG4_LO, U_OFF_ARG4_HI,
                                                         (uint32_t)ULEXEC_NL_LO_BASE,
                                                         (uint32_t)ULEXEC_NL_LO_END,
                                                         (uint32_t)ULEXEC_NL_FD_BASE,
                                                         (uint32_t)ULEXEC_NL_FD_END);
        } else {
            bpf_err |= bpf_emit_nr_nz64_or_fd_range(insns, &n, SECCOMP_MAX_INSNS, U_NR_sendto,
                                                    U_OFF_ARG4_LO, U_OFF_ARG4_HI,
                                                    (uint32_t)ULEXEC_NL_FD_BASE,
                                                    (uint32_t)ULEXEC_NL_FD_END);
        }
    } else if (g_state.fd_band_high) {
        bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_sendto,
                                              U_OFF_ARG0_LO,
                                              (uint32_t)ULEXEC_NL_LO_BASE, (uint32_t)ULEXEC_NL_LO_END,
                                              (uint32_t)ULEXEC_NL_FD_BASE, (uint32_t)ULEXEC_NL_FD_END,
                                              0, 0U);
        bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_bind,
                                              U_OFF_ARG0_LO,
                                              (uint32_t)ULEXEC_NL_LO_BASE, (uint32_t)ULEXEC_NL_LO_END,
                                              (uint32_t)ULEXEC_NL_FD_BASE, (uint32_t)ULEXEC_NL_FD_END,
                                              0, 0U);
        if (!want_peercred) {
            bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_sendmsg,
                                                  U_OFF_ARG0_LO,
                                                  (uint32_t)ULEXEC_NL_LO_BASE, (uint32_t)ULEXEC_NL_LO_END,
                                                  (uint32_t)ULEXEC_NL_FD_BASE, (uint32_t)ULEXEC_NL_FD_END,
                                                  0, 0U);
        }
    } else {
        bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_sendto,
                                         U_OFF_ARG0_LO, 0, 0U,
                                         1, (uint32_t)ULEXEC_NL_FD_BASE,
                                         (uint32_t)ULEXEC_NL_FD_END);
        bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_bind,
                                         U_OFF_ARG0_LO, 0, 0U,
                                         1, (uint32_t)ULEXEC_NL_FD_BASE,
                                         (uint32_t)ULEXEC_NL_FD_END);
        if (!want_peercred) {
            bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_sendmsg,
                                             U_OFF_ARG0_LO, 0, 0U,
                                             1, (uint32_t)ULEXEC_NL_FD_BASE,
                                             (uint32_t)ULEXEC_NL_FD_END);
        }
    }

    int has_dns = ((g_state.cfg.flags & ULEXEC_FLAG_NET_REMAP) &&
                   g_state.cfg.dns_ip_be != 0U && g_state.cfg.dns_port != 0U) ? 1 : 0;
    int has_unix_remap = (g_state.cfg.flags & ULEXEC_FLAG_UNIX_REMAP) ? 1 : 0;
    int has_port_off   = ((g_state.cfg.flags & ULEXEC_FLAG_NET_REMAP) &&
                          ((g_state.cfg.port_offset > 0U && g_state.cfg.port_offset <= 64511U) ||
                           g_state.cfg.virt_ip_be != 0U ||
                           g_state.port_map_count > 0U)) ? 1 : 0;

    if (has_dns || has_unix_remap || has_port_off) {
        if (g_state.fd_band_high) {
            bpf_err |= bpf_emit_nr_nz64_or_two_fd_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_recvfrom,
                                                         U_OFF_ARG4_LO, U_OFF_ARG4_HI,
                                                         (uint32_t)ULEXEC_NL_LO_BASE,
                                                         (uint32_t)ULEXEC_NL_LO_END,
                                                         (uint32_t)ULEXEC_NL_FD_BASE,
                                                         (uint32_t)ULEXEC_NL_FD_END);
        } else {
            bpf_err |= bpf_emit_nr_nz64_or_fd_range(insns, &n, SECCOMP_MAX_INSNS, U_NR_recvfrom,
                                                    U_OFF_ARG4_LO, U_OFF_ARG4_HI,
                                                    (uint32_t)ULEXEC_NL_FD_BASE,
                                                    (uint32_t)ULEXEC_NL_FD_END);
        }
    } else if (g_state.fd_band_high) {
        bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_recvfrom,
                                              U_OFF_ARG0_LO,
                                              (uint32_t)ULEXEC_NL_LO_BASE, (uint32_t)ULEXEC_NL_LO_END,
                                              (uint32_t)ULEXEC_NL_FD_BASE, (uint32_t)ULEXEC_NL_FD_END,
                                              0, 0U);
    } else {
        bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_recvfrom,
                                         U_OFF_ARG0_LO, 0, 0U,
                                         1, (uint32_t)ULEXEC_NL_FD_BASE,
                                         (uint32_t)ULEXEC_NL_FD_END);
    }

    /* Trap recvmsg/recvmmsg when DNS/AF_UNIX/has_port_off/peercred is active
     * (opt out via ULEXEC_FLAG_NO_RECVMSG_TRAP or {TDOCKER,UPROOT}_NO_RECVMSG_TRAP=1). */
    int no_recvmsg_trap = ((g_state.cfg.flags & ULEXEC_FLAG_NO_RECVMSG_TRAP) != 0U) ||
                          seccomp_env_enabled("TDOCKER_NO_RECVMSG_TRAP") ||
                          seccomp_env_enabled("UPROOT_NO_RECVMSG_TRAP");
    if (!no_recvmsg_trap && (has_dns || has_unix_remap || has_port_off || want_peercred)) {
        bpf_err |= bpf_emit(insns, &n, SECCOMP_MAX_INSNS,
                            bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_recvmsg, 0, 1));
        bpf_err |= bpf_emit(insns, &n, SECCOMP_MAX_INSNS,
                            bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP));
        bpf_err |= bpf_emit(insns, &n, SECCOMP_MAX_INSNS,
                            bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_recvmmsg, 0, 1));
        bpf_err |= bpf_emit(insns, &n, SECCOMP_MAX_INSNS,
                            bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP));
    } else if (g_state.fd_band_high) {
        bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_recvmsg,
                                              U_OFF_ARG0_LO,
                                              (uint32_t)ULEXEC_NL_LO_BASE, (uint32_t)ULEXEC_NL_LO_END,
                                              (uint32_t)ULEXEC_NL_FD_BASE, (uint32_t)ULEXEC_NL_FD_END,
                                              0, 0U);
        bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_recvmmsg,
                                              U_OFF_ARG0_LO,
                                              (uint32_t)ULEXEC_NL_LO_BASE, (uint32_t)ULEXEC_NL_LO_END,
                                              (uint32_t)ULEXEC_NL_FD_BASE, (uint32_t)ULEXEC_NL_FD_END,
                                              0, 0U);
    } else {
        bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_recvmsg,
                                         U_OFF_ARG0_LO, 0, 0U,
                                         1, (uint32_t)ULEXEC_NL_FD_BASE,
                                         (uint32_t)ULEXEC_NL_FD_END);
        bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_recvmmsg,
                                         U_OFF_ARG0_LO, 0, 0U,
                                         1, (uint32_t)ULEXEC_NL_FD_BASE,
                                         (uint32_t)ULEXEC_NL_FD_END);
    }

    /* 4b2. Trap read() ONLY for inotify (when link2sym_active) and netlink FD bands;
     *      trap write*() ONLY for virtual /dev/full (vproc) and netlink FD bands. */
    if (g_state.fd_band_high) {
        uint32_t rlo1 = link2sym_active ? (uint32_t)ULEXEC_INO_LO_BASE : (uint32_t)ULEXEC_NL_LO_BASE;
        uint32_t rlo2 = link2sym_active ? (uint32_t)ULEXEC_INO_FD_BASE : (uint32_t)ULEXEC_NL_FD_BASE;
        bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_read,
                                              U_OFF_ARG0_LO,
                                              rlo1, (uint32_t)ULEXEC_NL_LO_END,
                                              rlo2, (uint32_t)ULEXEC_NL_FD_END,
                                              0, 0U);
        uint32_t whi1 = vproc_active ? (uint32_t)ULEXEC_CG_LO_END : (uint32_t)ULEXEC_NL_LO_END;
        uint32_t whi2 = vproc_active ? (uint32_t)ULEXEC_CG_FD_END : (uint32_t)ULEXEC_NL_FD_END;
        bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_write,
                                              U_OFF_ARG0_LO,
                                              (uint32_t)ULEXEC_NL_LO_BASE, whi1,
                                              (uint32_t)ULEXEC_NL_FD_BASE, whi2,
                                              0, 0U);
        if (vproc_active) {
            bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_writev,
                                                  U_OFF_ARG0_LO,
                                                  (uint32_t)ULEXEC_NL_LO_BASE, whi1,
                                                  (uint32_t)ULEXEC_NL_FD_BASE, whi2, 0, 0U);
            bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_pwrite64,
                                                  U_OFF_ARG0_LO,
                                                  (uint32_t)ULEXEC_NL_LO_BASE, whi1,
                                                  (uint32_t)ULEXEC_NL_FD_BASE, whi2, 0, 0U);
            bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_pwritev,
                                                  U_OFF_ARG0_LO,
                                                  (uint32_t)ULEXEC_NL_LO_BASE, whi1,
                                                  (uint32_t)ULEXEC_NL_FD_BASE, whi2, 0, 0U);
            bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_pwritev2,
                                                  U_OFF_ARG0_LO,
                                                  (uint32_t)ULEXEC_NL_LO_BASE, whi1,
                                                  (uint32_t)ULEXEC_NL_FD_BASE, whi2, 0, 0U);
        }
    } else {
        if (link2sym_active) {
            bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_read,
                                                  U_OFF_ARG0_LO,
                                                  (uint32_t)ULEXEC_INO_FD_BASE,
                                                  (uint32_t)ULEXEC_INO_FD_END,
                                                  (uint32_t)ULEXEC_NL_FD_BASE,
                                                  (uint32_t)ULEXEC_NL_FD_END,
                                                  0, 0U);
        } else {
            bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_read,
                                             U_OFF_ARG0_LO, 0, 0U,
                                             1, (uint32_t)ULEXEC_NL_FD_BASE,
                                             (uint32_t)ULEXEC_NL_FD_END);
        }
        uint32_t write_band_lo = vproc_active ? (uint32_t)ULEXEC_CG_FD_BASE
                                              : (uint32_t)ULEXEC_NL_FD_BASE;
        bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_write,
                                         U_OFF_ARG0_LO, 0, 0U,
                                         1, write_band_lo,
                                         (uint32_t)ULEXEC_NL_FD_END);
        if (vproc_active) {
            bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_writev,
                                             U_OFF_ARG0_LO, 0, 0U,
                                             1, (uint32_t)ULEXEC_CG_FD_BASE,
                                             (uint32_t)ULEXEC_NL_FD_END);
            bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_pwrite64,
                                             U_OFF_ARG0_LO, 0, 0U,
                                             1, (uint32_t)ULEXEC_CG_FD_BASE,
                                             (uint32_t)ULEXEC_NL_FD_END);
            bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_pwritev,
                                             U_OFF_ARG0_LO, 0, 0U,
                                             1, (uint32_t)ULEXEC_CG_FD_BASE,
                                             (uint32_t)ULEXEC_NL_FD_END);
            bpf_err |= bpf_emit_nr_arg_match(insns, &n, SECCOMP_MAX_INSNS, U_NR_pwritev2,
                                             U_OFF_ARG0_LO, 0, 0U,
                                             1, (uint32_t)ULEXEC_CG_FD_BASE,
                                             (uint32_t)ULEXEC_NL_FD_END);
        }
    }

    /* 4b3. Phase 7 Endgame: when --gpu=drm|virgl|venus is active, trap ioctl()
     *      for FDs in [ULEXEC_VDRM_FD_BASE..ULEXEC_VDRM_FD_END], falling through
     *      with A reloaded to U_OFF_NR for SIOCGIF* / TCGETS2 below. Zero BPF
     *      instructions added when VDRM is inactive! */
    if ((g_state.gpu_enabled & 12U) != 0U) {
        if (n + 6U > SECCOMP_MAX_INSNS) {
            return -U_EINVAL;
        }
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_ioctl, 0, 5);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG0_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, (uint32_t)ULEXEC_VDRM_FD_BASE, 0, 2);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGT | U_BPF_K, (uint32_t)ULEXEC_VDRM_FD_END,  1, 0);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_NR);
    }

    /* 4b3. Trap ioctl() ONLY for SIOCGIF* interface queries [0x8910..0x8942]
     *      and termios2 ioctls TCGETS2 (0x802c542a) / TCSETS*2 [0x402c542b..0x402c542d]
     *      so all other TTY/pipe/file ioctls stay 100% native while Android AF_UNIX
     *      SIOCGIF* EACCES proxies via AF_INET SOCK_DGRAM and Android 4.14 SELinux
     *      TCGETS2/TCSETS*2 EACCES transparently falls back to legacy TCGETS/TCSETS*. */
    bpf_err |= bpf_emit_nr_arg_two_ranges(insns, &n, SECCOMP_MAX_INSNS, U_NR_ioctl,
                                          U_OFF_ARG1_LO,
                                          0x8910U /* SIOCGIFNAME */,   0x8942U /* SIOCGIFTXQLEN */,
                                          0x402c542bU /* TCSETS2 */,   0x402c542dU /* TCSETSF2 */,
                                          1, 0x802c542aU /* TCGETS2 */);

    /* 4c. Trap non-thread clone() using CLONE_VM/CLONE_VFORK (converted to COW fork),
     *     CLONE_FS (disables CWD cache so shared fs_struct stays coherent), or any
     *     CLONE_NEW* namespace bit (virtual user/pid/net/mnt/ipc/uts ns).
     *     When --max-procs or virtual UID virtualization (FAKE_ROOT) is active, trap
     *     ALL non-thread clone() calls so process counts and child credentials stay
     *     coherent across double-forks and cred drops, while still allowing
     *     CLONE_THREAD pthreads at 100% native kernel speed! */
    if (g_state.lmkd_max_procs > 0U || (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT)) {
        if (n + 5U > SECCOMP_MAX_INSNS) {
            return -U_EINVAL;
        }
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ  | U_BPF_K, U_NR_clone, 0, 4);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W    | U_BPF_ABS, U_OFF_ARG0_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JSET | U_BPF_K, (uint32_t)U_CLONE_THREAD, 1, 0);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    } else {
        if (n + 6U > SECCOMP_MAX_INSNS) {
            return -U_EINVAL;
        }
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ  | U_BPF_K, U_NR_clone, 0, 5);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W    | U_BPF_ABS, U_OFF_ARG0_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JSET | U_BPF_K, (uint32_t)U_CLONE_THREAD, 2, 0);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JSET | U_BPF_K,
                              (uint32_t)(U_CLONE_VM | U_CLONE_VFORK | U_CLONE_FS | U_CLONE_NEW_ALL), 0, 1);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    }

    /* 4d. Trap socket(AF_NETLINK, *, NETLINK_ROUTE [| NETLINK_AUDIT under FAKE_ROOT])
     *     AND socket(AF_INET/AF_INET6, SOCK_RAW, IPPROTO_ICMP/ICMPV6) for #5 non-root ping.
     *     All regular TCP/UDP/UNIX sockets stay at native kernel speed! */
    if (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) {
        if (n + 17U > SECCOMP_MAX_INSNS) {
            return -U_EINVAL;
        }
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_socket, 0, 16);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG0_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_AF_NETLINK, 0, 3);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG2_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NETLINK_ROUTE, 10, 0);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NETLINK_AUDIT, 9, 10);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_AF_INET, 0, 2);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG2_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_IPPROTO_ICMP, 3, 7);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_AF_INET6, 0, 6);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG2_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_IPPROTO_ICMPV6, 0, 4);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG1_LO);
        insns[n++] = bpf_stmt(U_BPF_ALU | U_BPF_AND | U_BPF_K, 0xfU);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_SOCK_RAW, 0, 1);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    } else {
        if (n + 16U > SECCOMP_MAX_INSNS) {
            return -U_EINVAL;
        }
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_socket, 0, 15);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG0_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_AF_NETLINK, 0, 2);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG2_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NETLINK_ROUTE, 9, 10);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_AF_INET, 0, 2);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG2_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_IPPROTO_ICMP, 3, 7);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_AF_INET6, 0, 6);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG2_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_IPPROTO_ICMPV6, 0, 4);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG1_LO);
        insns[n++] = bpf_stmt(U_BPF_ALU | U_BPF_AND | U_BPF_K, 0xfU);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_SOCK_RAW, 0, 1);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    }

    /* 4d2. Always trap sandbox/capability prctl ops:
     *   [7..8]   PR_GET_KEEPCAPS / PR_SET_KEEPCAPS
     *   [21..24] PR_GET_SECCOMP / PR_SET_SECCOMP / PR_CAPBSET_READ / PR_CAPBSET_DROP
     *   38       PR_SET_NO_NEW_PRIVS
     *   47       PR_CAP_AMBIENT
     * Hot prctl ops (PR_SET_NAME, PR_GET_NAME, PR_SET_PDEATHSIG, etc.) stay native. */
    if (n + 10U > SECCOMP_MAX_INSNS) {
        return -U_EINVAL;
    }
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_prctl, 0, 9);
    insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG0_LO);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, (uint32_t)U_PR_SET_NO_NEW_PRIVS, 5, 0);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, (uint32_t)U_PR_CAP_AMBIENT,      4, 0);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, (uint32_t)U_PR_GET_KEEPCAPS,     0, 1);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGT | U_BPF_K, (uint32_t)U_PR_SET_KEEPCAPS,     0, 2);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, (uint32_t)U_PR_GET_SECCOMP,      0, 2);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGT | U_BPF_K, (uint32_t)U_PR_CAPBSET_DROP,     1, 0);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);

    /* 4e0. Phase 7 Endgame: when --gpu=drm|virgl|venus is active, trap mmap/mmap2
     *      when arg4 (fd) is in [ULEXEC_VDRM_FD_BASE..ULEXEC_VDRM_FD_END] so Mesa BO
     *      mappings become zero-copy host memfd/dmabuf mmaps; reload A for 4e below. */
    if ((g_state.gpu_enabled & 4U) != 0U) {
#if defined(__arm__)
        const uint32_t vdrm_mmap_nr = U_NR_mmap2;
#else
        const uint32_t vdrm_mmap_nr = U_NR_mmap;
#endif
        if (n + 6U > SECCOMP_MAX_INSNS) {
            return -U_EINVAL;
        }
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, vdrm_mmap_nr, 0, 5);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARG4_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, (uint32_t)ULEXEC_VDRM_FD_BASE, 0, 2);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGT | U_BPF_K, (uint32_t)ULEXEC_VDRM_FD_END,  1, 0);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_NR);
    }

    /* 4e. Trap ONLY file-backed MAP_PRIVATE PROT_EXEC (non-RWX) mmap/mmap2 on all
     *     3 arches (even with --no-fast-svc):
     *     - AArch64 fast-svc: zero-RWX svc #0 patching for ld-linux/libc.so.6
     *     - All arches (#23): strict W^X copy-load fallback for dlopen() .so on
     *       noexec mounts (e.g. Android /sdcard) when kernel returns -EACCES/-EPERM.
     *     Anon/heap/stack/RW/JIT mmaps stay 100% native. */
    {
#if defined(__arm__)
        const uint32_t mmap_nr = U_NR_mmap2;
#else
        const uint32_t mmap_nr = U_NR_mmap;
#endif
        if (n + 9U > SECCOMP_MAX_INSNS) {
            return -U_EINVAL;
        }
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ  | U_BPF_K, mmap_nr, 0, 8);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W    | U_BPF_ABS, U_OFF_ARG2_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JSET | U_BPF_K, (uint32_t)U_PROT_EXEC, 0, 5);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JSET | U_BPF_K, (uint32_t)U_PROT_WRITE, 4, 0);
        insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W    | U_BPF_ABS, U_OFF_ARG3_LO);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JSET | U_BPF_K,
                              (uint32_t)(U_MAP_SHARED | U_MAP_ANONYMOUS), 2, 0);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JSET | U_BPF_K, (uint32_t)U_MAP_PRIVATE, 0, 1);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);
        insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    }

    if (bpf_err != 0 || n + n_traps + 2U > SECCOMP_MAX_INSNS) {
        return -U_EINVAL;
    }

    /* 5. Always-trap syscall dispatch table (A still holds seccomp_data.nr).
     *    Layout after loop: [ALLOW] then [TRAP].
     *    From index i, jt = (n_traps - i) lands on [TRAP]; jf = 0 advances. */
    for (size_t i = 0; i < n_traps; i++) {
        uint8_t jt = (uint8_t)(n_traps - i);
        insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, trap_nrs[i], jt, 0);
    }

    /* Default: allow all other syscalls at native kernel speed. */
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);

    u_sock_fprog_t prog;
    u_memset(&prog, 0, sizeof(prog));
    prog.len    = (uint16_t)n;
    prog.filter = insns;

    long r = raw_syscall(U_NR_prctl, U_PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0, 0);
    if (r < 0) {
        return (int)r;
    }

    r = raw_syscall(U_NR_seccomp, U_SECCOMP_SET_MODE_FILTER, 0,
                    (long)(uintptr_t)&prog, 0, 0, 0);
    if (r == -U_ENOSYS) {
        /* Linux 3.5 - 3.16 compatibility: seccomp(2) was added in 3.17,
         * while prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, &prog) works since 3.5. */
        r = raw_syscall(U_NR_prctl, U_PR_SET_SECCOMP, U_SECCOMP_MODE_FILTER,
                        (long)(uintptr_t)&prog, 0, 0, 0);
    }
    if (r < 0) {
        return (int)r;
    }

    g_state.bpf_active  = 1;
    g_state.active_tier = ULEXEC_TIER_BPF;
    return 0;
}

int seccomp_detect_and_install(void) {
    /* Primary dispatch engine on ALL kernels (Linux 3.5 - 6.12+): Tier-2 cBPF
     * leaves hot I/O, futex, epoll, mmap, fork, gettid, and CLONE_THREAD at
     * native speed (also required for Go runtime.clone on Android 13-16). */
    int err = seccomp_install_bpf();
    if (err == 0) {
        g_state.active_tier = ULEXEC_TIER_BPF;
        return 0;
    }

    /* Emergency fallback ONLY when seccomp(2) filter installation fails. */
    if (g_state.cfg.flags & ULEXEC_FLAG_AUTO_SUD) {
        g_sud_selector = 0;
        size_t tramp_len = g_state.page_size ? g_state.page_size : 4096U;
        long r = raw_syscall(U_NR_prctl, U_PR_SET_SYSCALL_USER_DISPATCH,
                             U_PR_SYS_DISPATCH_ON,
                             (long)ULEXEC_TRAMPOLINE_VA,
                             (long)tramp_len,
                             (long)(uintptr_t)&g_sud_selector, 0);
        if (r == 0) {
            g_state.active_tier = ULEXEC_TIER_SUD;
            g_sud_selector = 1;
            return 0;
        }
    }
    return err;
}

static volatile uint32_t g_dev_full_oob_lock = 0U;

/* Lazily stack a tiny .trampoline-whitelisted write* trap ONLY inside processes
 * that duplicate a virtual /dev/full FD outside the outer BPF CG write-trap band
 * (e.g. shell redirection dup2/dup3 to fd 1 or F_DUPFD >= 3900). Zero hot-path
 * write(1) overhead for all normal processes that never redirect /dev/full. */
__attribute__((noinline)) void seccomp_install_dev_full_oob_trap(void) {
    if (g_state.active_tier != ULEXEC_TIER_BPF || g_state.dev_full_oob_bpf != 0U) {
        return;
    }

    uint64_t saved_mask = 0ULL;
    u_pid_spin_lock_sig(&g_dev_full_oob_lock, &saved_mask);
    if (g_state.dev_full_oob_bpf != 0U) {
        u_pid_spin_unlock_sig(&g_dev_full_oob_lock, saved_mask);
        return;
    }

    uint64_t tramp_base = (uint64_t)ULEXEC_TRAMPOLINE_VA;
    uint32_t tramp_len  = (g_state.page_size >= 4096U && g_state.page_size <= 65536U)
                          ? (uint32_t)g_state.page_size : 4096U;
    uint32_t tramp_lo   = (uint32_t)(tramp_base & 0xffffffffULL);
    uint32_t tramp_hi   = (uint32_t)(tramp_base >> 32);
    uint32_t tramp_end  = tramp_lo + tramp_len;

    u_sock_filter_t insns[18];
    size_t n = 0U;

    /* 1. Whitelist .trampoline so raw_syscall() never recurses. */
    insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_IP_HI);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, tramp_hi, 0, 4);
    insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_IP_LO);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, tramp_lo, 0, 2);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, tramp_end, 1, 0);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);

    /* 2. Verify native arch before matching syscall numbers. */
    insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARCH);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_AUDIT_ARCH, 1, 0);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);

    /* 3. Trap write/writev/pwrite64/pwritev/pwritev2 with uProot's trap tag. */
    insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_NR);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_write,    5, 0);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_writev,   4, 0);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_pwrite64, 3, 0);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_pwritev,  2, 0);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_pwritev2, 1, 0);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);

    u_sock_fprog_t prog;
    u_memset(&prog, 0, sizeof(prog));
    prog.len    = (uint16_t)n;
    prog.filter = insns;

    /* Try TSYNC first so sibling threads sharing the FD table also enforce ENOSPC;
     * fall back to thread-local seccomp/prctl if TSYNC is unavailable or divergent. */
    long r = raw_syscall(U_NR_seccomp, U_SECCOMP_SET_MODE_FILTER, 1L /* TSYNC */,
                         (long)(uintptr_t)&prog, 0, 0, 0);
    if (r != 0) {
        r = raw_syscall(U_NR_seccomp, U_SECCOMP_SET_MODE_FILTER, 0L,
                        (long)(uintptr_t)&prog, 0, 0, 0);
        if (r == -U_ENOSYS) {
            r = raw_syscall(U_NR_prctl, U_PR_SET_SECCOMP, U_SECCOMP_MODE_FILTER,
                            (long)(uintptr_t)&prog, 0, 0, 0);
        }
    }
    if (r == 0) {
        g_state.dev_full_oob_bpf = 1U;
    }
    u_pid_spin_unlock_sig(&g_dev_full_oob_lock, saved_mask);
}

static volatile uint32_t g_ovl_dir_oob_lseek_lock = 0U;

/* Lazily stack a tiny .trampoline-whitelisted lseek/_llseek trap ONLY inside
 * processes that place a tracked OverlayFS directory FD outside the outer BPF
 * lseek band (e.g. dup2/dup3 to a low FD). Zero overhead for normal processes. */
__attribute__((noinline)) void seccomp_install_ovl_dir_oob_lseek_trap(void) {
    if (g_state.active_tier != ULEXEC_TIER_BPF || g_state.ovl_dir_oob_lseek_bpf != 0U) {
        return;
    }

    uint64_t saved_mask = 0ULL;
    u_pid_spin_lock_sig(&g_ovl_dir_oob_lseek_lock, &saved_mask);
    if (g_state.ovl_dir_oob_lseek_bpf != 0U) {
        u_pid_spin_unlock_sig(&g_ovl_dir_oob_lseek_lock, saved_mask);
        return;
    }

    uint64_t tramp_base = (uint64_t)ULEXEC_TRAMPOLINE_VA;
    uint32_t tramp_len  = (g_state.page_size >= 4096U && g_state.page_size <= 65536U)
                          ? (uint32_t)g_state.page_size : 4096U;
    uint32_t tramp_lo   = (uint32_t)(tramp_base & 0xffffffffULL);
    uint32_t tramp_hi   = (uint32_t)(tramp_base >> 32);
    uint32_t tramp_end  = tramp_lo + tramp_len;

    u_sock_filter_t insns[16];
    size_t n = 0U;

    /* 1. Whitelist .trampoline so raw_syscall() never recurses. */
    insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_IP_HI);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, tramp_hi, 0, 4);
    insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_IP_LO);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, tramp_lo, 0, 2);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JGE | U_BPF_K, tramp_end, 1, 0);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);

    /* 2. Verify native arch before matching syscall numbers. */
    insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_ARCH);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_AUDIT_ARCH, 1, 0);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);

    /* 3. Trap lseek (and _llseek on armv7l) with uProot's trap tag. */
    insns[n++] = bpf_stmt(U_BPF_LD  | U_BPF_W   | U_BPF_ABS, U_OFF_NR);
#if defined(__arm__)
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_lseek,   2, 0);
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR__llseek, 1, 0);
#else
    insns[n++] = bpf_jump(U_BPF_JMP | U_BPF_JEQ | U_BPF_K, U_NR_lseek,   1, 0);
#endif
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_ALLOW);
    insns[n++] = bpf_stmt(U_BPF_RET | U_BPF_K, U_SECCOMP_RET_TRAP);

    u_sock_fprog_t prog;
    u_memset(&prog, 0, sizeof(prog));
    prog.len    = (uint16_t)n;
    prog.filter = insns;

    long r = raw_syscall(U_NR_seccomp, U_SECCOMP_SET_MODE_FILTER, 1L /* TSYNC */,
                         (long)(uintptr_t)&prog, 0, 0, 0);
    if (r != 0) {
        r = raw_syscall(U_NR_seccomp, U_SECCOMP_SET_MODE_FILTER, 0L,
                        (long)(uintptr_t)&prog, 0, 0, 0);
        if (r == -U_ENOSYS) {
            r = raw_syscall(U_NR_prctl, U_PR_SET_SECCOMP, U_SECCOMP_MODE_FILTER,
                            (long)(uintptr_t)&prog, 0, 0, 0);
        }
    }
    if (r == 0) {
        g_state.ovl_dir_oob_lseek_bpf = 1U;
    }
    u_pid_spin_unlock_sig(&g_ovl_dir_oob_lseek_lock, saved_mask);
}
