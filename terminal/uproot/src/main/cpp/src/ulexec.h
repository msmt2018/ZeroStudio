/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

#ifndef TDOCKER_ULEXEC_H
#define TDOCKER_ULEXEC_H

#include <stddef.h>
#include <stdint.h>

/* =========================================================================
 * Shared ABI & Constants for uProot / ulexec (Freestanding Multi-Arch)
 * ========================================================================= */

#define ULEXEC_MAGIC            0x554C4558U /* "ULEX" */
#define ULEXEC_VERSION_V2       2U
#define ULEXEC_VERSION_V3       3U
#define ULEXEC_VERSION          ULEXEC_VERSION_V3
#define ULEXEC_CONFIG_V2_SIZE   18524U

#define ULEXEC_FLAG_FAKE_ROOT   (1U << 0)
#define ULEXEC_FLAG_NET_REMAP   (1U << 1)
#define ULEXEC_FLAG_LINK2SYM    (1U << 2)
#define ULEXEC_FLAG_SPOOF_UNAME (1U << 3)
#define ULEXEC_FLAG_DEBUG       (1U << 4)
#define ULEXEC_FLAG_VPROC       (1U << 5)
#define ULEXEC_FLAG_VSHM        (1U << 6)
#define ULEXEC_FLAG_UNIX_REMAP  (1U << 7)
#define ULEXEC_FLAG_AUTO_SUD        (1U << 8)
#define ULEXEC_FLAG_SUBREAPER       (1U << 9)
#define ULEXEC_FLAG_NO_RECVMSG_TRAP (1U << 10)
#define ULEXEC_FLAG_OVERLAYFS       (1U << 11)
#define ULEXEC_FLAG_CANONICAL_PATHS (1U << 12)
#define ULEXEC_FLAG_NO_FAST_SVC     (1U << 13)
#define ULEXEC_FLAG_DAC_OVERRIDE    (1U << 14)
#define ULEXEC_FLAG_HIDE_PROOT      (1U << 15)
#define ULEXEC_FLAG_HOST_ABSTRACT   (1U << 16)

#define ULEXEC_MAX_PATH         512
#define ULEXEC_MAX_MOUNTS       32
#define ULEXEC_MAX_UTS          64
#define ULEXEC_SHORT_DIR          128
#define ULEXEC_INO_FD_COUNT       16
#define ULEXEC_CG_FD_COUNT        32
#define ULEXEC_NL_FD_COUNT        16
#define ULEXEC_OVL_DIR_FD_COUNT   100
#define ULEXEC_OVL_MERGED_COUNT   100
#define ULEXEC_VSHM_FD_COUNT      64
#define ULEXEC_OVL_LOWER_FD_COUNT 16
#define ULEXEC_FD_BAND_FLOOR_HIGH 4096ULL
#define ULEXEC_FD_BAND_FLOOR_LOW  1000ULL
#define ULEXEC_FD_BAND_FLOOR      (g_state.fd_band_high ? ULEXEC_FD_BAND_FLOOR_HIGH : ULEXEC_FD_BAND_FLOOR_LOW)
/* Dual-tier FD band in High Mode (host hard RLIMIT_NOFILE >= 4096):
 *  - Guest-visible select()-able virtual FDs prefer < FD_SETSIZE(1024) primary
 *    slots [960..1023] so POSIX select()/FD_SET() never overflows on normal
 *    workloads (< 960 open FDs), and overflow cleanly into [3712..3775] when
 *    > 960 regular FDs occupy [960..1023].
 *  - All OVL_DIR and internal engine FDs live strictly in [3776..4095].
 * Fallback Mode (host hard RLIMIT_NOFILE < 4096): classic [632..999] (< 1024). */
#define ULEXEC_INO_LO_BASE        960
#define ULEXEC_INO_LO_END         975
#define ULEXEC_NL_LO_BASE         976
#define ULEXEC_NL_LO_END          991
#define ULEXEC_CG_LO_BASE         992
#define ULEXEC_CG_LO_END          1023
#define ULEXEC_INO_FD_BASE        (g_state.fd_band_high ? 3712 : 632)
#define ULEXEC_INO_FD_END         (g_state.fd_band_high ? 3727 : 647)
#define ULEXEC_NL_FD_BASE         (g_state.fd_band_high ? 3728 : 680)
#define ULEXEC_NL_FD_END          (g_state.fd_band_high ? 3743 : 695)
#define ULEXEC_CG_FD_BASE         (g_state.fd_band_high ? 3744 : 648)
#define ULEXEC_CG_FD_END          (g_state.fd_band_high ? 3775 : 679)
#define ULEXEC_OVL_DIR_FD_BASE    (g_state.fd_band_high ? 3776 : 700)
#define ULEXEC_OVL_MERGED_FD_BASE (g_state.fd_band_high ? 3876 : 800)
#define ULEXEC_OVL_FD_BAND_END    (g_state.fd_band_high ? 3975 : 899)
#define ULEXEC_VSHM_FD_BASE       (g_state.fd_band_high ? 3976 : 900)
#define ULEXEC_VSHM_FD_END        (g_state.fd_band_high ? 4039 : 963)
/* Phase 7 Endgame: Virtual /dev/dri/renderD128 FD band (guest FDs + paired internal RPC FDs) */
#define ULEXEC_VDRM_FD_BASE       (g_state.fd_band_high ? 4040 : 964)
#define ULEXEC_VDRM_FD_END        (g_state.fd_band_high ? 4055 : 971)
#define ULEXEC_VDRM_RPC_BASE      (g_state.fd_band_high ? 4056 : 972)
#define ULEXEC_VDRM_RPC_END       (g_state.fd_band_high ? 4071 : 979)
#define ULEXEC_OVL_LOWER_FD_BASE  (g_state.fd_band_high ? 4076 : 980)
#define ULEXEC_OVL_LOWER_FD_END   (g_state.fd_band_high ? 4091 : 995)
#define ULEXEC_EXEC_FD_TARGET     (g_state.fd_band_high ? 4092 : 996)
#define ULEXEC_UPPER_FD_TARGET    (g_state.fd_band_high ? 4093 : 997)
#define ULEXEC_ROOT_FD_TARGET     (g_state.fd_band_high ? 4094 : 998)
#define ULEXEC_CFG_FD_TARGET      (g_state.fd_band_high ? 4095 : 999)
#define ULEXEC_MAX_VIRT_GROUPS    32U
#define ULEXEC_MAX_PORT_MAPS      16U
#define ULEXEC_MAX_OVL_LOWERS     16U

typedef struct {
    uint16_t guest_port;
    uint16_t host_port;
} ulexec_port_map_t;

/* Historical note: uProot's ulexec core began as an experimental freestanding
 * container/Docker-style runtime ("tdocker") before being spun out into a
 * standalone chroot & syscall virtualization binary. The _TDOCKER_* / TDOCKER_*
 * ABI names below are preserved verbatim for wire compatibility with
 * downstream container runners (e.g., termux-docker). */
#define ULEXEC_ENV_CFG_FD       "_TDOCKER_CFG_FD="
#define ULEXEC_ENV_BPF_ACTIVE   "_TDOCKER_BPF="
#define ULEXEC_ENV_CRED         "_TDOCKER_CRED="
#define ULEXEC_ENV_GROUPS       "_TDOCKER_GROUPS="
#define ULEXEC_ENV_INIT_PID     "_TDOCKER_INIT_PID="
#define ULEXEC_ENV_SUP_PID      "_TDOCKER_SUP_PID="
#define ULEXEC_ENV_CHAIN        "_TDOCKER_CHAIN="
#define ULEXEC_ENV_NO_REAPER    "_TDOCKER_NO_REAPER="
#define ULEXEC_ENV_MEM_LIMIT    "_TDOCKER_MEM_LIMIT="
#define ULEXEC_ENV_NANO_CPUS    "_TDOCKER_NANO_CPUS="
#define ULEXEC_ENV_PIDS_LIMIT   "_TDOCKER_PIDS_LIMIT="
#define ULEXEC_ENV_HOST_EXE     "_TDOCKER_HOST_EXE="
#define ULEXEC_ENV_VSHM_ATT     "_TDOCKER_VSHM_ATT="
#define ULEXEC_ENV_HOSTNAME     "_TDOCKER_HOSTNAME="
#define ULEXEC_ENV_EXEC_FD      "_TDOCKER_EXEC_FD="
#define ULEXEC_ENV_CG_FDS       "_TDOCKER_CG_FDS="
#define ULEXEC_ENV_EXECFN       "_TDOCKER_EXECFN="
#define ULEXEC_ENV_NNP          "_TDOCKER_NNP="
#define ULEXEC_ENV_SECURE       "_TDOCKER_SECURE="
#define ULEXEC_ENV_UTS          "_TDOCKER_UTS="
#define ULEXEC_ENV_PORT_MAP     "_TDOCKER_PMAP="
#define ULEXEC_ENV_FD_HIGH      "_TDOCKER_FD_HIGH="
#define ULEXEC_ENV_NOFILE       "_TDOCKER_NOFILE="
#define ULEXEC_ENV_OVL_LOWERS   "_TDOCKER_OVL_LOWERS="
#define ULEXEC_ENV_VNS          "_TDOCKER_VNS="
#define ULEXEC_ENV_CHROOT       "_TDOCKER_CHROOT="
#define ULEXEC_ENV_INNER_BPF    "_TDOCKER_IBPF="
#define ULEXEC_ENV_VMNT         "_TDOCKER_VMNT="
#define ULEXEC_ENV_LIMITS       "_TDOCKER_LIMITS="
#define ULEXEC_ENV_GPU          "_TDOCKER_GPU="
#define ULEXEC_ENV_CAPS         "_TDOCKER_CAPS="

/* 16-bit tag embedded in uProot's outer SECCOMP_RET_TRAP data (delivered in
 * siginfo_t->si_errno) so sigsys_handler distinguishes uProot traps from
 * guest browser/sandbox inner seccomp RET_TRAP filters in O(1) with 0 syscalls. */
#define UPROOT_TRAP_TAG         0x554CU

/* Mount flags for ulexec_mount_t.flags (must match Python ULEXEC_MOUNT_*). */
#define ULEXEC_MOUNT_RO         (1U << 0)
#define ULEXEC_MOUNT_NOSUID     (1U << 1)

#define ULEXEC_SCRATCH_SLOTS    128
#define ULEXEC_SCRATCH_SIZE     16384

/* Fixed virtual address of .trampoline section (must match arch linker script). */
#if defined(__arm__)
#define ULEXEC_TRAMPOLINE_VA    0x6f000000UL
#else
#define ULEXEC_TRAMPOLINE_VA    0x6f00000000ULL
#endif

/* Interception tier reported at runtime. */
#define ULEXEC_TIER_BPF         2
#define ULEXEC_TIER_SUD         1
#define U_RLIMIT_DATA           2L
#define U_RLIMIT_NOFILE         7L
#define U_RLIM64_INFINITY       (~0ULL)

/* Binary config wire format v2 (packed/aligned identically to Python struct). */
typedef struct {
    char     src[256]; /* host absolute path */
    char     dst[256]; /* container absolute path */
    uint32_t flags;    /* reserved (0 = rw bind) */
    uint32_t _pad;
} ulexec_mount_t;

typedef struct {
    uint32_t       magic;
    uint32_t       version;
    uint32_t       flags;
    uint32_t       virt_ip_be;          /* IPv4 in network byte order, 0 = disabled */
    uint16_t       port_offset;         /* offset for port < 1024 (default 10000) */
    uint16_t       dns_port;            /* host UDP port of tdocker-dns (e.g. 5353), 0 = off */
    uint32_t       dns_ip_be;           /* host IPv4 (network order) of tdocker-dns (127.10.0.1) */
    uint32_t       mount_count;
    char           ulexec_bin[ULEXEC_MAX_PATH];
    char           rootfs[ULEXEC_MAX_PATH];
    char           workdir[ULEXEC_MAX_PATH];
    char           uts_release[ULEXEC_MAX_UTS];
    char           sock_dir[ULEXEC_SHORT_DIR]; /* short host dir for AF_UNIX >100B remap */
    char           shm_dir[ULEXEC_SHORT_DIR];  /* host dir for emulated SysV SHM files */
    ulexec_mount_t mounts[ULEXEC_MAX_MOUNTS];
    char           upper_dir[ULEXEC_MAX_PATH]; /* ABI v3: writable OverlayFS upperdir */
} ulexec_config_t;

_Static_assert(sizeof(ulexec_config_t) == 19036, "ulexec_config_t ABI v3 size must remain 19036 bytes");
_Static_assert(offsetof(ulexec_config_t, upper_dir) == ULEXEC_CONFIG_V2_SIZE, "ulexec_config_t.upper_dir must start at offset 18524");

/* Scratch buffer slot for async-signal-safe, tiny-stack SIGSYS handling. */
typedef struct __attribute__((aligned(8))) {
    volatile int      in_use;
    volatile uint32_t owner_pid;
    char              path_a[4096];
    char         path_b[4096];
    char         path_c[4096];
    char         misc[4096];
} ulexec_scratch_t;

_Static_assert(_Alignof(ulexec_scratch_t) >= 8, "ulexec_scratch_t must be 8-byte aligned");
_Static_assert(offsetof(ulexec_scratch_t, path_a) % 8 == 0, "ulexec_scratch_t.path_a must be 8-byte aligned");
_Static_assert(offsetof(ulexec_scratch_t, path_b) % 8 == 0, "ulexec_scratch_t.path_b must be 8-byte aligned");
_Static_assert(offsetof(ulexec_scratch_t, path_c) % 8 == 0, "ulexec_scratch_t.path_c must be 8-byte aligned");
_Static_assert(offsetof(ulexec_scratch_t, misc) % 8 == 0,   "ulexec_scratch_t.misc must be 8-byte aligned");

/* Global runtime state (in .bss). */
typedef struct {
    ulexec_config_t cfg;
    int             cfg_fd;
    int             bpf_active;
    int             active_tier;        /* ULEXEC_TIER_SUD or ULEXEC_TIER_BPF */
    size_t          page_size;
    size_t          rootfs_len;
    size_t          upper_dir_len;
    uint32_t        virt_uid;
    uint32_t        virt_euid;
    uint32_t        virt_suid;
    uint32_t        virt_fsuid;
    uint32_t        virt_gid;
    uint32_t        virt_egid;
    uint32_t        virt_sgid;
    uint32_t        virt_fsgid;
    uint32_t        virt_groups[ULEXEC_MAX_VIRT_GROUPS];
    uint32_t        virt_ngroups;
    uint8_t         virt_groups_set;
    uint8_t         virt_no_new_privs;  /* 1 if guest called prctl(PR_SET_NO_NEW_PRIVS, 1) */
    uint8_t         virt_secure;        /* 1 if SUID/SGID elevated across execve (AT_SECURE) */
    uint8_t         virt_keepcaps;      /* PR_GET_KEEPCAPS / PR_SET_KEEPCAPS state */
    uint8_t         virt_caps_custom;   /* 1 once capset() or KEEPCAPS drop sets explicit caps */
    uint8_t         _virt_caps_pad[7];
    uint64_t        virt_cap_eff;
    uint64_t        virt_cap_prm;
    uint64_t        virt_cap_inh;
    uint64_t        virt_cap_amb;
    uint32_t        init_virt_uid;      /* initial virtual uid configured via -i (0 for -0) */
    uint8_t         dev_full_oob_bpf;      /* 1 once lazy out-of-band /dev/full write trap is stacked */
    uint8_t         ovl_dir_oob_lseek_bpf; /* 1 once lazy out-of-band OverlayFS dir lseek trap is stacked */
    uint8_t         _virt_ext_pad[2];
    int32_t         init_pid;           /* real host PID virtualized as container PID 1 */
    int32_t         supervisor_pid;     /* real host PID of subreaper supervisor (if any) */
    uintptr_t       host_hwcap;
    uintptr_t       host_hwcap2;
    uintptr_t       host_sysinfo_ehdr;
    uintptr_t       host_minsigstksz;
    int             has_hwcap;
    int             has_hwcap2;
    int             has_sysinfo_ehdr;
    int             has_minsigstksz;
    volatile int    sigsys_ready;       /* 1 once sigsys_install_handler() completed */
    volatile int    openat2_state;      /* 0=unprobed, 1=ready(openat2_root_fd), -1=off */
    int             openat2_root_fd;
    volatile int    root_dir_state;     /* 0=unopened, 1=ready(root_dir_fd), -1=off */
    int             root_dir_fd;
    volatile int    upper_dir_state;    /* 0=unopened, 1=ready(upper_dir_fd), -1=off */
    int             upper_dir_fd;
    int             is_go_guest;        /* 1 if main guest ELF is a Go binary (skip svc patch) */
    int             fast_svc_active;    /* 1 if >=1 AArch64 svc #0 site patched in this process */
    volatile uint32_t clone_vm_shared;  /* 1 if clone(CLONE_VM|!CLONE_THREAD) shares .bss across PIDs */
    volatile uint32_t vfork_active;     /* >0 while a CLONE_VFORK|CLONE_VM child shares .bss */
    uintptr_t       initial_brk;        /* kernel brk(0) captured at ulexec startup */
    uint64_t        mem_limit;          /* bytes from _TDOCKER_MEM_LIMIT (0 = unlimited) */
    uint64_t        nano_cpus;          /* nanocpus from _TDOCKER_NANO_CPUS (0 = unlimited) */
    uint64_t        pids_limit;         /* max pids from _TDOCKER_PIDS_LIMIT (0 = unlimited) */
    char            guest_exe_vpath[ULEXEC_MAX_PATH];
    char            guest_exe_uphl_vpath[ULEXEC_MAX_PATH];
    char            guest_execfn_vpath[ULEXEC_MAX_PATH];
    char            virt_hostname[ULEXEC_MAX_UTS];
    char            virt_uts_sysname[ULEXEC_MAX_UTS];
    char            virt_uts_version[ULEXEC_MAX_UTS];
    char            virt_uts_machine[ULEXEC_MAX_UTS];
    char            virt_uts_domainname[ULEXEC_MAX_UTS];
    ulexec_port_map_t port_maps[ULEXEC_MAX_PORT_MAPS];
    uint32_t        port_map_count;
    uint8_t         fd_band_high;       /* 1 = [3712..4095] high band, 0 = [632..999] fallback */
    uint8_t         virt_nofile_active; /* 1 = guest lowered RLIMIT_NOFILE below kernel floor */
    uint8_t         _fd_band_pad[6];
    uint64_t        virt_nofile_cur;    /* guest-visible soft RLIMIT_NOFILE */
    uint64_t        virt_nofile_max;    /* guest-visible hard RLIMIT_NOFILE */
    uint32_t        ovl_lower_count;    /* 0 or 1 = single-layer (cfg.rootfs); 2..16 = multi-layer */
    char            ovl_lowers[ULEXEC_MAX_OVL_LOWERS][ULEXEC_MAX_PATH];
    size_t          ovl_lower_lens[ULEXEC_MAX_OVL_LOWERS];
    volatile int    ovl_lower_fd_state[ULEXEC_MAX_OVL_LOWERS]; /* 0=unopened, 1=ready, -1=off */
    int             ovl_lower_fds[ULEXEC_MAX_OVL_LOWERS];
    /* Wave 2 #8: Virtual User/PID/Net/Mnt/IPC/UTS/Cgroup/Time Namespaces & chroot */
    uint32_t        virt_ns_mask;       /* active virtual CLONE_NEW* bitmask */
    uint32_t        virt_ns_gen[8];     /* 0=user,1=pid,2=pid_child,3=net,4=mnt,5=ipc,6=uts,7=cgroup */
    uint32_t        virt_ns_seq;        /* monotonic virtual namespace generation counter */
    int32_t         virt_pid_ns_parent; /* host PID that called unshare(CLONE_NEWPID) */
    uint8_t         virt_pid_ns_pending;/* 1 after unshare(CLONE_NEWPID): next child becomes PID 1 */
    uint8_t         virt_setgroups_deny;/* 1 once "deny" written to /proc/self/setgroups */
    uint8_t         virt_uid_map_set;   /* 1 once /proc/self/uid_map written (write-once per userns) */
    uint8_t         virt_gid_map_set;   /* 1 once /proc/self/gid_map written (write-once per userns) */
    uint32_t        virt_uid_map_in;
    uint32_t        virt_uid_map_out;
    uint32_t        virt_uid_map_len;
    uint32_t        virt_gid_map_in;
    uint32_t        virt_gid_map_out;
    uint32_t        virt_gid_map_len;
    uint64_t        virt_cap_bnd;       /* virtual bounding capability set when custom */
    uint8_t         virt_cap_bnd_custom;/* 1 once PR_CAPBSET_DROP / userns customized cap_bnd */
    uint8_t         virt_chroot_active; /* 1 once virtual chroot() narrowed root */
    uint8_t         virt_chroot_is_fdinfo; /* 1 when chrooted into /proc/<self>/fdinfo */
    uint8_t         _virt_ns_pad[5];
    char            virt_chroot_vpath[ULEXEC_MAX_PATH];
    size_t          virt_chroot_len;
    /* Wave 3A #27: Anti-LMKD & Phantom Process Killer Guard (0-ABI-Break via _TDOCKER_LIMITS=) */
    int32_t         lmkd_min_oom_adj;   /* >=0: active minimum oom_score_adj clamp; -1 = off */
    uint32_t        lmkd_fake_cpus;     /* >0: spoofed online/possible/present CPU count */
    uint64_t        lmkd_fake_ram;      /* >0: spoofed MemTotal/sysinfo totalram in bytes */
    uint64_t        lmkd_hard_ram;      /* >0: RLIMIT_DATA cap in bytes (PROT_NONE safe) */
    uint64_t        lmkd_cpu_mask;      /* !=0: allowed CPU bitmask enforced on sched_setaffinity */
    uint32_t        lmkd_max_procs;     /* >0: Anti-PPK max processes in MAP_SHARED .procs.bin */
    uint8_t         lmkd_bg_prio;       /* 1: --bg / --low-prio (IOPRIO_CLASS_IDLE + nice +10) */
    uint8_t         gpu_enabled;        /* Phase 6.5: 1 = zero-config in-memory GPU VFS hook */
    uint8_t         _lmkd_pad[2];
    char            gpu_egl_lib[256];   /* Host path to libEGL_uproot.so.0 */
    char            gpu_sock[256];      /* Host path to uproot-gpud UNIX socket */
    char            gpu_vk_icd[256];    /* Optional host path to libvulkan_uproot.so */
} ulexec_state_t;

extern ulexec_state_t g_state;
extern int            g_init_pid;
/* Userspace selector byte for Tier-1 PR_SET_SYSCALL_USER_DISPATCH (0=allow, 1=block/trap). */
extern volatile uint8_t g_sud_selector;

/* =========================================================================
 * Multi-Arch Linux Syscall Numbers (AArch64 / x86_64 / ARMv7 EABI)
 * ========================================================================= */
#if defined(__aarch64__)
#define U_AUDIT_ARCH                 0xc00000b7U /* AUDIT_ARCH_AARCH64 */
#define U_NR_setxattr                5
#define U_NR_lsetxattr               6
#define U_NR_fsetxattr               7
#define U_NR_getxattr                8
#define U_NR_lgetxattr               9
#define U_NR_fgetxattr               10
#define U_NR_listxattr               11
#define U_NR_llistxattr              12
#define U_NR_flistxattr              13
#define U_NR_removexattr             14
#define U_NR_lremovexattr            15
#define U_NR_fremovexattr            16
#define U_NR_getcwd                  17
#define U_NR_dup                     23
#define U_NR_dup3                    24
#define U_NR_fcntl                   25
#define U_NR_inotify_init1           26
#define U_NR_inotify_add_watch       27
#define U_NR_inotify_rm_watch        28
#define U_NR_ioctl                   29
#define U_NR_flock                   32
#define U_NR_mknodat                 33
#define U_NR_mkdirat                 34
#define U_NR_unlinkat                35
#define U_NR_symlinkat               36
#define U_NR_linkat                  37
#define U_NR_renameat                38
#define U_NR_umount2                 39
#define U_NR_mount                   40
#define U_NR_pivot_root              41
#define U_NR_statfs                  43
#define U_NR_fstatfs                 44
#define U_NR_truncate                45
#define U_NR_ftruncate               46
#define U_NR_faccessat               48
#define U_NR_chdir                   49
#define U_NR_fchdir                  50
#define U_NR_chroot                  51
#define U_NR_fchmod                  52
#define U_NR_fchmodat                53
#define U_NR_fchownat                54
#define U_NR_fchown                  55
#define U_NR_openat                  56
#define U_NR_close                   57
#define U_NR_pipe2                   59
#define U_NR_getdents64              61
#define U_NR_lseek                   62
#define U_NR_read                    63
#define U_NR_write                   64
#define U_NR_writev                  66
#define U_NR_pread64                 67
#define U_NR_pwrite64                68
#define U_NR_pwritev                 70
#define U_NR_readlinkat              78
#define U_NR_newfstatat              79
#define U_NR_fstat                   80
#define U_NR_utimensat               88
#define U_NR_capget                  90
#define U_NR_capset                  91
#define U_NR_exit                    93
#define U_NR_exit_group              94
#define U_NR_waitid                  95
#define U_NR_unshare                 97
#define U_NR_futex                   98
#define U_NR_set_robust_list         99
#define U_NR_nanosleep               101
#define U_NR_clock_gettime           113
#define U_NR_sched_setparam          118
#define U_NR_sched_setscheduler      119
#define U_NR_sched_yield             124
#define U_NR_sched_setaffinity       122
#define U_NR_sched_getaffinity       123
#define U_NR_kill                    129
#define U_NR_tkill                   130
#define U_NR_tgkill                  131
#define U_NR_sigaltstack             132
#define U_NR_rt_sigaction            134
#define U_NR_rt_sigprocmask          135
#define U_NR_rt_sigtimedwait         137
#define U_NR_rt_sigqueueinfo         138
#define U_NR_setregid                143
#define U_NR_setgid                  144
#define U_NR_setreuid                145
#define U_NR_setuid                  146
#define U_NR_setresuid               147
#define U_NR_getresuid               148
#define U_NR_setresgid               149
#define U_NR_getresgid               150
#define U_NR_setfsuid                151
#define U_NR_setfsgid                152
#define U_NR_setpgid                 154
#define U_NR_getpgid                 155
#define U_NR_getsid                  156
#define U_NR_setsid                  157
#define U_NR_getgroups               158
#define U_NR_setgroups               159
#define U_NR_uname                   160
#define U_NR_sethostname             161
#define U_NR_setdomainname           162
#define U_NR_getrlimit               163
#define U_NR_setrlimit               164
#define U_NR_prctl                   167
#define U_NR_getpid                  172
#define U_NR_getppid                 173
#define U_NR_getuid                  174
#define U_NR_geteuid                 175
#define U_NR_getgid                  176
#define U_NR_getegid                 177
#define U_NR_gettid                  178
#define U_NR_mq_open                 180
#define U_NR_semget                  190
#define U_NR_semctl                  191
#define U_NR_semtimedop              192
#define U_NR_semop                   193
#define U_NR_shmget                  194
#define U_NR_shmctl                  195
#define U_NR_shmat                   196
#define U_NR_shmdt                   197
#define U_NR_socket                  198
#define U_NR_bind                    200
#define U_NR_listen                  201
#define U_NR_accept                  202
#define U_NR_connect                 203
#define U_NR_getsockname             204
#define U_NR_getpeername             205
#define U_NR_sendto                  206
#define U_NR_recvfrom                207
#define U_NR_setsockopt              208
#define U_NR_getsockopt              209
#define U_NR_sendmsg                 211
#define U_NR_recvmsg                 212
#define U_NR_brk                     214
#define U_NR_munmap                  215
#define U_NR_clone                   220
#define U_NR_execve                  221
#define U_NR_mmap                    222
#define U_NR_mprotect                226
#define U_NR_rt_tgsigqueueinfo       240
#define U_NR_accept4                 242
#define U_NR_recvmmsg                243
#define U_NR_wait4                   260
#define U_NR_prlimit64               261
#define U_NR_setns                   268
#define U_NR_sendmmsg                269
#define U_NR_renameat2               276
#define U_NR_seccomp                 277
#define U_NR_getrandom               278
#define U_NR_memfd_create            279
#define U_NR_execveat                281
#define U_NR_pwritev2                287
#define U_NR_statx                   291
#define U_NR_rseq                    293
#define U_NR_pidfd_send_signal       424
#define U_NR_io_uring_setup          425
#define U_NR_io_uring_enter          426
#define U_NR_io_uring_register       427
#define U_NR_open_tree               428
#define U_NR_move_mount              429
#define U_NR_fsopen                  430
#define U_NR_fsconfig                431
#define U_NR_fsmount                 432
#define U_NR_fspick                  433
#define U_NR_pidfd_open              434
#define U_NR_clone3                  435
#define U_NR_close_range             436
#define U_NR_openat2                 437
#define U_NR_faccessat2              439
#define U_NR_epoll_pwait2            441
#define U_NR_mount_setattr           442
#define U_NR_landlock_create_ruleset 444
#define U_NR_landlock_add_rule       445
#define U_NR_landlock_restrict_self  446
#define U_NR_memfd_secret            447
#define U_NR_futex_waitv             449
#define U_NR_fchmodat2               452
#define U_NR_statmount               457
#define U_NR_listmount               458
#define U_NR_mseal                   462
#define U_NR_ioprio_set              30
#define U_NR_setpriority             140
#define U_NR_sysinfo                 179

#elif defined(__x86_64__)
#define U_AUDIT_ARCH                 0xc000003eU /* AUDIT_ARCH_X86_64 */
#define U_NR_read                    0
#define U_NR_write                   1
#define U_NR_open                    2
#define U_NR_close                   3
#define U_NR_stat                    4
#define U_NR_fstat                   5
#define U_NR_lstat                   6
#define U_NR_lseek                   8
#define U_NR_mmap                    9
#define U_NR_mprotect                10
#define U_NR_munmap                  11
#define U_NR_brk                     12
#define U_NR_rt_sigaction            13
#define U_NR_rt_sigprocmask          14
#define U_NR_rt_sigreturn            15
#define U_NR_ioctl                   16
#define U_NR_pread64                 17
#define U_NR_pwrite64                18
#define U_NR_writev                  20
#define U_NR_access                  21
#define U_NR_sched_yield             24
#define U_NR_sched_setaffinity       203
#define U_NR_sched_getaffinity       204
#define U_NR_shmget                  29
#define U_NR_shmat                   30
#define U_NR_shmctl                  31
#define U_NR_dup                     32
#define U_NR_dup2                    33
#define U_NR_nanosleep               35
#define U_NR_getpid                  39
#define U_NR_socket                  41
#define U_NR_connect                 42
#define U_NR_accept                  43
#define U_NR_sendto                  44
#define U_NR_recvfrom                45
#define U_NR_sendmsg                 46
#define U_NR_recvmsg                 47
#define U_NR_bind                    49
#define U_NR_listen                  50
#define U_NR_getsockname             51
#define U_NR_getpeername             52
#define U_NR_setsockopt              54
#define U_NR_getsockopt              55
#define U_NR_clone                   56
#define U_NR_vfork                   58
#define U_NR_execve                  59
#define U_NR_exit                    60
#define U_NR_wait4                   61
#define U_NR_kill                    62
#define U_NR_uname                   63
#define U_NR_semget                  64
#define U_NR_semop                   65
#define U_NR_semctl                  66
#define U_NR_shmdt                   67
#define U_NR_fcntl                   72
#define U_NR_flock                   73
#define U_NR_truncate                76
#define U_NR_ftruncate               77
#define U_NR_getdents                78
#define U_NR_getcwd                  79
#define U_NR_chdir                   80
#define U_NR_fchdir                  81
#define U_NR_rename                  82
#define U_NR_mkdir                   83
#define U_NR_rmdir                   84
#define U_NR_creat                   85
#define U_NR_link                    86
#define U_NR_unlink                  87
#define U_NR_symlink                 88
#define U_NR_readlink                89
#define U_NR_chmod                   90
#define U_NR_fchmod                  91
#define U_NR_chown                   92
#define U_NR_fchown                  93
#define U_NR_lchown                  94
#define U_NR_getrlimit               97
#define U_NR_getuid                  102
#define U_NR_getgid                  104
#define U_NR_setuid                  105
#define U_NR_setgid                  106
#define U_NR_geteuid                 107
#define U_NR_getegid                 108
#define U_NR_setpgid                 109
#define U_NR_getppid                 110
#define U_NR_setsid                  112
#define U_NR_setreuid                113
#define U_NR_setregid                114
#define U_NR_getgroups               115
#define U_NR_setgroups               116
#define U_NR_setresuid               117
#define U_NR_getresuid               118
#define U_NR_setresgid               119
#define U_NR_getresgid               120
#define U_NR_getpgid                 121
#define U_NR_setfsuid                122
#define U_NR_setfsgid                123
#define U_NR_getsid                  124
#define U_NR_capget                  125
#define U_NR_capset                  126
#define U_NR_rt_sigtimedwait         128
#define U_NR_rt_sigqueueinfo         129
#define U_NR_sigaltstack             131
#define U_NR_utime                   132
#define U_NR_mknod                   133
#define U_NR_statfs                  137
#define U_NR_fstatfs                 138
#define U_NR_sched_setparam          142
#define U_NR_sched_setscheduler      144
#define U_NR_prctl                   157
#define U_NR_pivot_root              155
#define U_NR_setrlimit               160
#define U_NR_chroot                  161
#define U_NR_mount                   165
#define U_NR_umount2                 166
#define U_NR_sethostname             170
#define U_NR_setdomainname           171
#define U_NR_gettid                  186
#define U_NR_setxattr                188
#define U_NR_lsetxattr               189
#define U_NR_fsetxattr               190
#define U_NR_getxattr                191
#define U_NR_lgetxattr               192
#define U_NR_fgetxattr               193
#define U_NR_listxattr               194
#define U_NR_llistxattr              195
#define U_NR_flistxattr              196
#define U_NR_removexattr             197
#define U_NR_lremovexattr            198
#define U_NR_fremovexattr            199
#define U_NR_tkill                   200
#define U_NR_futex                   202
#define U_NR_getdents64              217
#define U_NR_semtimedop              220
#define U_NR_clock_gettime           228
#define U_NR_exit_group              231
#define U_NR_tgkill                  234
#define U_NR_utimes                  235
#define U_NR_mq_open                 240
#define U_NR_inotify_init            253
#define U_NR_inotify_add_watch       254
#define U_NR_inotify_rm_watch        255
#define U_NR_openat                  257
#define U_NR_mkdirat                 258
#define U_NR_mknodat                 259
#define U_NR_fchownat                260
#define U_NR_futimesat               261
#define U_NR_newfstatat              262
#define U_NR_unlinkat                263
#define U_NR_renameat                264
#define U_NR_linkat                  265
#define U_NR_symlinkat               266
#define U_NR_readlinkat              267
#define U_NR_fchmodat                268
#define U_NR_faccessat               269
#define U_NR_unshare                 272
#define U_NR_set_robust_list         273
#define U_NR_utimensat               280
#define U_NR_accept4                 288
#define U_NR_dup3                    292
#define U_NR_pipe2                   293
#define U_NR_inotify_init1           294
#define U_NR_pwritev                 296
#define U_NR_rt_tgsigqueueinfo       297
#define U_NR_recvmmsg                299
#define U_NR_prlimit64               302
#define U_NR_sendmmsg                307
#define U_NR_setns                   308
#define U_NR_renameat2               316
#define U_NR_seccomp                 317
#define U_NR_getrandom               318
#define U_NR_memfd_create            319
#define U_NR_execveat                322
#define U_NR_pwritev2                328
#define U_NR_waitid                  247
#define U_NR_statx                   332
#define U_NR_rseq                    334
#define U_NR_pidfd_send_signal       424
#define U_NR_io_uring_setup          425
#define U_NR_io_uring_enter          426
#define U_NR_io_uring_register       427
#define U_NR_open_tree               428
#define U_NR_move_mount              429
#define U_NR_fsopen                  430
#define U_NR_fsconfig                431
#define U_NR_fsmount                 432
#define U_NR_fspick                  433
#define U_NR_pidfd_open              434
#define U_NR_clone3                  435
#define U_NR_close_range             436
#define U_NR_openat2                 437
#define U_NR_faccessat2              439
#define U_NR_epoll_pwait2            441
#define U_NR_mount_setattr           442
#define U_NR_landlock_create_ruleset 444
#define U_NR_landlock_add_rule       445
#define U_NR_landlock_restrict_self  446
#define U_NR_memfd_secret            447
#define U_NR_futex_waitv             449
#define U_NR_fchmodat2               452
#define U_NR_statmount               457
#define U_NR_listmount               458
#define U_NR_mseal                   462
#define U_NR_fork                    57
#define U_NR_sysinfo                 99
#define U_NR_setpriority             141
#define U_NR_ioprio_set              251

#elif defined(__arm__)
#define U_AUDIT_ARCH                 0x40000028U /* AUDIT_ARCH_ARM */
#define U_NR_exit                    1
#define U_NR_read                    3
#define U_NR_write                   4
#define U_NR_open                    5
#define U_NR_close                   6
#define U_NR_creat                   8
#define U_NR_link                    9
#define U_NR_unlink                  10
#define U_NR_execve                  11
#define U_NR_chdir                   12
#define U_NR_mknod                   14
#define U_NR_chmod                   15
#define U_NR_lchown                  16
#define U_NR_lseek                   19
#define U_NR_getpid                  20
#define U_NR_mount                   21
#define U_NR_access                  33
#define U_NR_kill                    37
#define U_NR_rename                  38
#define U_NR_mkdir                   39
#define U_NR_rmdir                   40
#define U_NR_dup                     41
#define U_NR_brk                     45
#define U_NR_umount2                 52
#define U_NR_ioctl                   54
#define U_NR_fcntl                   55
#define U_NR_setpgid                 57
#define U_NR_chroot                  61
#define U_NR_dup2                    63
#define U_NR_getppid                 64
#define U_NR_setsid                  66
#define U_NR_sethostname             74
#define U_NR_setrlimit               75
#define U_NR_symlink                 83
#define U_NR_readlink                85
#define U_NR_munmap                  91
#define U_NR_truncate                92
#define U_NR_ftruncate               93
#define U_NR_fchmod                  94
#define U_NR_fchown16                95
#define U_NR_statfs                  99
#define U_NR_fstatfs                 100
#define U_NR_stat                    106
#define U_NR_lstat                   107
#define U_NR_fstat32                 108
#define U_NR_wait4                   114
#define U_NR_clone                   120
#define U_NR_setdomainname           121
#define U_NR_uname                   122
#define U_NR_mprotect                125
#define U_NR_getpgid                 132
#define U_NR_fchdir                  133
#define U_NR__llseek                 140
#define U_NR_getdents                141
#define U_NR_flock                   143
#define U_NR_writev                  146
#define U_NR_getsid                  147
#define U_NR_sched_setparam          154
#define U_NR_sched_setscheduler      156
#define U_NR_sched_yield             158
#define U_NR_sched_setaffinity       241
#define U_NR_sched_getaffinity       242
#define U_NR_nanosleep               162
#define U_NR_prctl                   172
#define U_NR_rt_sigreturn            173
#define U_NR_rt_sigaction            174
#define U_NR_rt_sigprocmask          175
#define U_NR_rt_sigtimedwait         177
#define U_NR_rt_sigqueueinfo         178
#define U_NR_pread64                 180
#define U_NR_pwrite64                181
#define U_NR_chown                   182
#define U_NR_getcwd                  183
#define U_NR_capget                  184
#define U_NR_capset                  185
#define U_NR_sigaltstack             186
#define U_NR_vfork                   190
#define U_NR_ugetrlimit              191
#define U_NR_mmap2                   192
#define U_NR_truncate64              193
#define U_NR_ftruncate64             194
#define U_NR_stat64                  195
#define U_NR_lstat64                 196
#define U_NR_fstat                   197 /* fstat64 */
#define U_NR_lchown32                198
#define U_NR_getuid                  199 /* getuid32 */
#define U_NR_getgid                  200 /* getgid32 */
#define U_NR_geteuid                 201 /* geteuid32 */
#define U_NR_getegid                 202 /* getegid32 */
#define U_NR_setreuid                203 /* setreuid32 */
#define U_NR_setregid                204 /* setregid32 */
#define U_NR_getgroups               205 /* getgroups32 */
#define U_NR_setgroups               206 /* setgroups32 */
#define U_NR_fchown                  207 /* fchown32 */
#define U_NR_setresuid               208 /* setresuid32 */
#define U_NR_getresuid               209 /* getresuid32 */
#define U_NR_setresgid               210 /* setresgid32 */
#define U_NR_getresgid               211 /* getresgid32 */
#define U_NR_chown32                 212
#define U_NR_setuid                  213 /* setuid32 */
#define U_NR_setgid                  214 /* setgid32 */
#define U_NR_setfsuid                215 /* setfsuid32 */
#define U_NR_setfsgid                216 /* setfsgid32 */
#define U_NR_getdents64              217
#define U_NR_pivot_root              218
#define U_NR_fcntl64                 221
#define U_NR_gettid                  224
#define U_NR_setxattr                226
#define U_NR_lsetxattr               227
#define U_NR_fsetxattr               228
#define U_NR_getxattr                229
#define U_NR_lgetxattr               230
#define U_NR_fgetxattr               231
#define U_NR_listxattr               232
#define U_NR_llistxattr              233
#define U_NR_flistxattr              234
#define U_NR_removexattr             235
#define U_NR_lremovexattr            236
#define U_NR_fremovexattr            237
#define U_NR_tkill                   238
#define U_NR_futex                   240
#define U_NR_exit_group              248
#define U_NR_clock_gettime           263
#define U_NR_statfs64                266
#define U_NR_fstatfs64               267
#define U_NR_tgkill                  268
#define U_NR_utimes                  269
#define U_NR_mq_open                 274
#define U_NR_socket                  281
#define U_NR_bind                    282
#define U_NR_connect                 283
#define U_NR_listen                  284
#define U_NR_accept                  285
#define U_NR_getsockname             286
#define U_NR_getpeername             287
#define U_NR_waitid                  280
#define U_NR_sendto                  290
#define U_NR_recvfrom                292
#define U_NR_setsockopt              294
#define U_NR_getsockopt              295
#define U_NR_sendmsg                 296
#define U_NR_recvmsg                 297
#define U_NR_semop                   298
#define U_NR_semget                  299
#define U_NR_semctl                  300
#define U_NR_shmat                   305
#define U_NR_shmdt                   306
#define U_NR_shmget                  307
#define U_NR_shmctl                  308
#define U_NR_semtimedop              312
#define U_NR_inotify_init            316
#define U_NR_inotify_add_watch       317
#define U_NR_inotify_rm_watch        318
#define U_NR_openat                  322
#define U_NR_mkdirat                 323
#define U_NR_mknodat                 324
#define U_NR_fchownat                325
#define U_NR_futimesat               326
#define U_NR_newfstatat              327 /* fstatat64 */
#define U_NR_unlinkat                328
#define U_NR_renameat                329
#define U_NR_linkat                  330
#define U_NR_symlinkat               331
#define U_NR_readlinkat              332
#define U_NR_fchmodat                333
#define U_NR_faccessat               334
#define U_NR_unshare                 337
#define U_NR_pwritev                 362
#define U_NR_rt_tgsigqueueinfo       363
#define U_NR_pwritev2                393
#define U_NR_set_robust_list         338
#define U_NR_utimensat               348
#define U_NR_dup3                    358
#define U_NR_pipe2                   359
#define U_NR_inotify_init1           360
#define U_NR_recvmmsg                365
#define U_NR_accept4                 366
#define U_NR_prlimit64               369
#define U_NR_sendmmsg                374
#define U_NR_setns                   375
#define U_NR_renameat2               382
#define U_NR_seccomp                 383
#define U_NR_getrandom               384
#define U_NR_memfd_create            385
#define U_NR_execveat                387
#define U_NR_statx                   397
#define U_NR_rseq                    398
#define U_NR_utimensat_time64        412
#define U_NR_semtimedop_time64       420
#define U_NR_rt_sigtimedwait_time64  421
#define U_NR_pidfd_send_signal       424
#define U_NR_io_uring_setup          425
#define U_NR_io_uring_enter          426
#define U_NR_io_uring_register       427
#define U_NR_open_tree               428
#define U_NR_move_mount              429
#define U_NR_fsopen                  430
#define U_NR_fsconfig                431
#define U_NR_fsmount                 432
#define U_NR_fspick                  433
#define U_NR_pidfd_open              434
#define U_NR_clone3                  435
#define U_NR_close_range             436
#define U_NR_openat2                 437
#define U_NR_faccessat2              439
#define U_NR_epoll_pwait2            441
#define U_NR_mount_setattr           442
#define U_NR_landlock_create_ruleset 444
#define U_NR_landlock_add_rule       445
#define U_NR_landlock_restrict_self  446
#define U_NR_futex_waitv             449
#define U_NR_fchmodat2               452
#define U_NR_statmount               457
#define U_NR_listmount               458
#define U_NR_mseal                   462
#define U_NR_fork                    2
#define U_NR_setpriority             97
#define U_NR_sysinfo                 116
#define U_NR_ioprio_set              314
#define U_ARM_NR_cacheflush          0x0f0002L
#else
#error "Unsupported target architecture for tdocker-ulexec"
#endif

/* Basic errno values (negated for raw kernel returns). */
#define U_EPERM          1
#define U_ENOENT         2
#define U_ESRCH          3
#define U_EINTR          4
#define U_EIO            5
#define U_E2BIG          7
#define U_ENOEXEC        8
#define U_EBADF          9
#define U_ECHILD         10
#define U_EAGAIN         11
#define U_ENOMEM         12
#define U_EACCES         13
#define U_EFAULT         14
#define U_EBUSY          16
#define U_EEXIST         17
#define U_EXDEV          18
#define U_ENODEV         19
#define U_ENOTDIR        20
#define U_EISDIR         21
#define U_EINVAL         22
#define U_EMFILE         24
#define U_ENOSPC         28
#define U_EROFS          30
#define U_ERANGE         34
#define U_ENAMETOOLONG   36
#define U_ENOSYS         38
#define U_ENOTEMPTY      39
#define U_ELOOP          40
#define U_EIDRM          43
#define U_ENODATA        61
#define U_EOVERFLOW      75
#define U_ENOPROTOOPT    92
#define U_EPROTONOSUPPORT 93
#define U_EOPNOTSUPP      95
#define U_EADDRNOTAVAIL   99
#define U_ENETUNREACH     101
#define U_EKEYEXPIRED     127

#define U_IN_DONT_FOLLOW  0x02000000U

#define U_AF_INET        2U
#define U_AF_INET6       10U
#define U_AF_NETLINK     16U
#define U_SOCK_RAW       3U
#define U_IPPROTO_ICMP   1U
#define U_IPPROTO_ICMPV6 58U
#define U_NETLINK_ROUTE  0U
#define U_NETLINK_AUDIT  9U

#define U_RENAME_NOREPLACE    1U
#define U_RENAME_EXCHANGE     2U

#define U_AT_FDCWD            (-100)
#define U_AT_SYMLINK_NOFOLLOW 0x100
#define U_AT_REMOVEDIR        0x200
#define U_AT_SYMLINK_FOLLOW   0x400
#define U_AT_NO_AUTOMOUNT     0x800
#define U_AT_EMPTY_PATH       0x1000
#define U_AT_STATX_SYNC_TYPE  0x6000
#define U_AT_EACCESS          0x200

#define U_STATX_BASIC_STATS   0x000007ffU
#define U_STATX__RESERVED     0x80000000U

#define U_O_RDONLY       0
#define U_O_WRONLY       1
#define U_O_RDWR         2
#define U_O_CREAT        0100
#define U_O_EXCL         0200
#define U_O_TRUNC        01000
#define U_O_APPEND       02000
#define U_O_NONBLOCK     04000
#if defined(__x86_64__)
#define U_O_DIRECTORY    0200000
#define U_O_NOFOLLOW     0400000 /* x86_64 asm-generic/fcntl.h */
#else
#define U_O_DIRECTORY    040000
#define U_O_NOFOLLOW     0100000 /* ARM / AArch64 asm/fcntl.h */
#endif
#define U_O_CLOEXEC      02000000
#define U_O_PATH         010000000
#define U___O_TMPFILE    020000000
#define U_O_TMPFILE      (U___O_TMPFILE | U_O_DIRECTORY)
#define U_VALID_OPEN_FLAGS 037777703ULL

#define U_RESOLVE_NO_XDEV       0x01ULL
#define U_RESOLVE_NO_MAGICLINKS 0x02ULL
#define U_RESOLVE_NO_SYMLINKS   0x04ULL
#define U_RESOLVE_BENEATH       0x08ULL
#define U_RESOLVE_IN_ROOT       0x10ULL
#define U_RESOLVE_CACHED        0x20ULL

typedef struct {
    uint64_t flags;
    uint64_t mode;
    uint64_t resolve;
} ulexec_open_how_t;

_Static_assert(sizeof(ulexec_open_how_t) == 24U, "open_how ABI");

#define U_PROT_NONE      0
#define U_PROT_READ      1
#define U_PROT_WRITE     2
#define U_PROT_EXEC      4

#define U_MAP_SHARED          0x01
#define U_MAP_PRIVATE         0x02
#define U_MAP_FIXED           0x10
#define U_MAP_ANONYMOUS       0x20
#define U_MAP_FIXED_NOREPLACE 0x100000

#define U_SEEK_SET       0
#define U_SEEK_CUR       1
#define U_SEEK_END       2

#define U_CLONE_VM        0x00000100UL
#define U_CLONE_FS        0x00000200UL
#define U_CLONE_FILES     0x00000400UL
#define U_CLONE_SIGHAND   0x00000800UL
#define U_CLONE_VFORK     0x00004000UL
#define U_CLONE_PARENT    0x00008000UL
#define U_CLONE_THREAD    0x00010000UL
#define U_CLONE_SYSVSEM   0x00040000UL
#define U_CLONE_CHILD_SETTID 0x01000000UL
#define U_CLONE_NEWTIME   0x00000080UL
#define U_CLONE_NEWNS     0x00020000UL
#define U_CLONE_NEWCGROUP 0x02000000UL
#define U_CLONE_NEWUTS    0x04000000UL
#define U_CLONE_NEWIPC    0x08000000UL
#define U_CLONE_NEWUSER   0x10000000UL
#define U_CLONE_NEWPID    0x20000000UL
#define U_CLONE_NEWNET    0x40000000UL
#define U_CLONE_NEW_ALL   (U_CLONE_NEWTIME | U_CLONE_NEWNS | U_CLONE_NEWCGROUP | \
                           U_CLONE_NEWUTS | U_CLONE_NEWIPC | U_CLONE_NEWUSER | \
                           U_CLONE_NEWPID | U_CLONE_NEWNET)

#define U_F_DUPFD         0L
#define U_F_GETFD         1L
#define U_F_SETFD         2L
#define U_F_GETFL         3L
#define U_F_SETFL         4L
#define U_F_DUPFD_CLOEXEC 1030L
#define U_LOCK_EX         2L
#define U_LOCK_UN         8L
#define U_SIG_SETMASK     2L
#define U_SIGSYS_NUM      31
#define U_FUTEX_WAIT      0L
#define U_FUTEX_WAKE      1L

typedef struct {
    long tv_sec;
    long tv_nsec;
} u_timespec_t;

#if defined(__aarch64__)
/* AArch64 LP64 struct stat (asm-generic/stat.h, 128 bytes). */
struct u_stat {
    uint64_t st_dev;
    uint64_t st_ino;
    uint32_t st_mode;
    uint32_t st_nlink;
    uint32_t st_uid;
    uint32_t st_gid;
    uint64_t st_rdev;
    uint64_t __pad1;
    int64_t  st_size;
    int32_t  st_blksize;
    int32_t  __pad2;
    int64_t  st_blocks;
    int64_t  st_atime;
    uint64_t st_atime_nsec;
    int64_t  st_mtime;
    uint64_t st_mtime_nsec;
    int64_t  st_ctime;
    uint64_t st_ctime_nsec;
    uint32_t __unused4;
    uint32_t __unused5;
};
_Static_assert(sizeof(struct u_stat) == 128, "aarch64 struct stat must be 128 bytes");
#elif defined(__x86_64__)
/* x86_64 LP64 struct stat (arch/x86/include/uapi/asm/stat.h, 144 bytes). */
struct u_stat {
    uint64_t st_dev;
    uint64_t st_ino;
    uint64_t st_nlink;
    uint32_t st_mode;
    uint32_t st_uid;
    uint32_t st_gid;
    uint32_t __pad0;
    uint64_t st_rdev;
    int64_t  st_size;
    int64_t  st_blksize;
    int64_t  st_blocks;
    int64_t  st_atime;
    uint64_t st_atime_nsec;
    int64_t  st_mtime;
    uint64_t st_mtime_nsec;
    int64_t  st_ctime;
    uint64_t st_ctime_nsec;
    int64_t  __unused[3];
};
_Static_assert(sizeof(struct u_stat) == 144, "x86_64 struct stat must be 144 bytes");
#elif defined(__arm__)
/* ARM EABI struct stat64 (arch/arm/include/uapi/asm/stat.h, 104 bytes). */
struct u_stat {
    uint64_t st_dev;
    uint32_t __pad0;
    uint32_t __st_ino;
    uint32_t st_mode;
    uint32_t st_nlink;
    uint32_t st_uid;
    uint32_t st_gid;
    uint64_t st_rdev;
    uint32_t __pad3;
    int64_t  st_size;
    uint32_t st_blksize;
    uint64_t st_blocks;
    uint32_t st_atime;
    uint32_t st_atime_nsec;
    uint32_t st_mtime;
    uint32_t st_mtime_nsec;
    uint32_t st_ctime;
    uint32_t st_ctime_nsec;
    uint64_t st_ino;
};
_Static_assert(sizeof(struct u_stat) == 104, "arm struct stat64 must be 104 bytes");
#endif

#define U_STAT_MODE_OFFSET ((unsigned int)offsetof(struct u_stat, st_mode))
#define U_STAT_UID_OFFSET  ((unsigned int)offsetof(struct u_stat, st_uid))
#define U_STAT_GID_OFFSET  ((unsigned int)offsetof(struct u_stat, st_gid))
#define U_STAT_SIZE_OFFSET ((unsigned int)offsetof(struct u_stat, st_size))
#define U_STAT_INO_OFFSET  ((unsigned int)offsetof(struct u_stat, st_ino))

/* Linux kernel struct statx (256 bytes, ABI-identical on aarch64/x86_64/armv7l). */
typedef struct {
    int64_t  tv_sec;
    uint32_t tv_nsec;
    int32_t  __reserved;
} u_statx_ts_t;

typedef struct {
    uint32_t     stx_mask;
    uint32_t     stx_blksize;
    uint64_t     stx_attributes;
    uint32_t     stx_nlink;
    uint32_t     stx_uid;
    uint32_t     stx_gid;
    uint16_t     stx_mode;
    uint16_t     __spare0[1];
    uint64_t     stx_ino;
    uint64_t     stx_size;
    uint64_t     stx_blocks;
    uint64_t     stx_attributes_mask;
    u_statx_ts_t stx_atime;
    u_statx_ts_t stx_btime;
    u_statx_ts_t stx_ctime;
    u_statx_ts_t stx_mtime;
    uint32_t     stx_rdev_major;
    uint32_t     stx_rdev_minor;
    uint32_t     stx_dev_major;
    uint32_t     stx_dev_minor;
    uint64_t     stx_mnt_id;
    uint32_t     stx_dio_mem_align;
    uint32_t     stx_dio_offset_align;
    uint64_t     __spare3[12];
} u_statx_t;

_Static_assert(sizeof(u_statx_t) == 256, "u_statx_t must be 256 bytes");
_Static_assert(offsetof(u_statx_t, stx_uid) == 20, "u_statx_t.stx_uid offset");
_Static_assert(offsetof(u_statx_t, stx_gid) == 24, "u_statx_t.stx_gid offset");
_Static_assert(offsetof(u_statx_t, stx_mode) == 28, "u_statx_t.stx_mode offset");
_Static_assert(offsetof(u_statx_t, stx_size) == 40, "u_statx_t.stx_size offset");

static inline uint32_t u_dev_major(uint64_t dev) {
    return (uint32_t)(((dev >> 8) & 0xfffULL) | ((dev >> 32) & ~0xfffULL));
}

static inline uint32_t u_dev_minor(uint64_t dev) {
    return (uint32_t)((dev & 0xffULL) | ((dev >> 12) & ~0xffULL));
}

/* =========================================================================
 * Module 1: start.S & util.c (Trampoline, Entry, Freestanding Helpers)
 * ========================================================================= */
extern long raw_syscall(long nr, long a0, long a1, long a2, long a3, long a4, long a5);
extern char raw_syscall_svc_end[];
extern long raw_clone_trampoline(long flags, long child_frame, long ptid, long a3, long a4);
extern void ulexec_jump_guest(void *guest_sp, void *guest_entry) __attribute__((noreturn));
#if defined(__x86_64__) || defined(__arm__)
extern void ulexec_sigreturn_restorer(void);
#endif

static inline long u_sys_mmap(long addr, size_t len, long prot, long flags, long fd, uint64_t off) {
#if defined(__arm__)
    return raw_syscall(U_NR_mmap2, addr, (long)len, prot, flags, fd, (long)(off >> 12));
#else
    return raw_syscall(U_NR_mmap, addr, (long)len, prot, flags, fd, (long)off);
#endif
}

static inline long u_sys_pread64(int fd, void *buf, size_t len, uint64_t off) {
#if defined(__arm__)
    /* ARM EABI aligns 64-bit offset argument to even register pair (r4=lo, r5=hi). */
    return raw_syscall(U_NR_pread64, fd, (long)(uintptr_t)buf, (long)len,
                       0, (long)(uint32_t)off, (long)(uint32_t)(off >> 32));
#else
    return raw_syscall(U_NR_pread64, fd, (long)(uintptr_t)buf, (long)len, (long)off, 0, 0);
#endif
}

/* Shared inline arch atomics (never emit -moutline-atomics calls under -nostdlib). */
#if defined(__aarch64__)
static inline uint32_t u_atomic_load32_acq(const volatile uint32_t *ptr) {
    uint32_t val;
    __asm__ volatile("ldar %w0, [%1]" : "=r"(val) : "r"(ptr) : "memory");
    return val;
}
static inline void u_atomic_store32_rel(volatile uint32_t *ptr, uint32_t val) {
    __asm__ volatile("stlr %w1, [%0]" :: "r"(ptr), "r"(val) : "memory");
}
static inline uint32_t u_atomic_cas32(volatile uint32_t *ptr, uint32_t exp, uint32_t des) {
    uint32_t old, st;
    __asm__ volatile(
        "1:\n\t"
        "ldaxr %w0, [%2]\n\t"
        "cmp   %w0, %w3\n\t"
        "b.ne  2f\n\t"
        "stlxr %w1, %w4, [%2]\n\t"
        "cbnz  %w1, 1b\n\t"
        "2:\n\t"
        : "=&r"(old), "=&r"(st)
        : "r"(ptr), "r"(exp), "r"(des)
        : "cc", "memory"
    );
    return old;
}
static inline uint32_t u_atomic_add32_acqrel(volatile uint32_t *ptr, uint32_t add) {
    uint32_t old, nv, st;
    __asm__ volatile(
        "1:\n\t"
        "ldaxr %w0, [%3]\n\t"
        "add   %w1, %w0, %w4\n\t"
        "stlxr %w2, %w1, [%3]\n\t"
        "cbnz  %w2, 1b\n\t"
        : "=&r"(old), "=&r"(nv), "=&r"(st)
        : "r"(ptr), "r"(add)
        : "memory"
    );
    return old;
}
static inline uint64_t u_atomic_cas64(volatile uint64_t *ptr, uint64_t exp, uint64_t des) {
    uint64_t old;
    uint32_t st;
    __asm__ volatile(
        "1:\n\t"
        "ldaxr %0, [%2]\n\t"
        "cmp   %0, %3\n\t"
        "b.ne  2f\n\t"
        "stlxr %w1, %4, [%2]\n\t"
        "cbnz  %w1, 1b\n\t"
        "2:\n\t"
        : "=&r"(old), "=&r"(st)
        : "r"(ptr), "r"(exp), "r"(des)
        : "cc", "memory"
    );
    return old;
}
static inline void u_atomic_store64_rel(volatile uint64_t *ptr, uint64_t val) {
    __asm__ volatile("stlr %1, [%0]" :: "r"(ptr), "r"(val) : "memory");
}
static inline int u_atomic_xchg_acq(volatile int *ptr, int val) {
    int old, st;
    __asm__ volatile(
        "1:\n\t"
        "ldaxr %w0, [%2]\n\t"
        "stxr  %w1, %w3, [%2]\n\t"
        "cbnz  %w1, 1b\n\t"
        : "=&r"(old), "=&r"(st)
        : "r"(ptr), "r"(val)
        : "memory"
    );
    return old;
}
static inline void u_atomic_store_rel(volatile int *ptr, int val) {
    __asm__ volatile("stlr %w1, [%0]" :: "r"(ptr), "r"(val) : "memory");
}
static inline void u_cpu_yield(void) {
    __asm__ volatile("yield" ::: "memory");
}
static inline void u_cpu_trap(void) {
    __asm__ volatile("brk #0");
}
#elif defined(__x86_64__)
static inline uint32_t u_atomic_load32_acq(const volatile uint32_t *ptr) {
    uint32_t val = *ptr;
    __asm__ volatile("" ::: "memory");
    return val;
}
static inline void u_atomic_store32_rel(volatile uint32_t *ptr, uint32_t val) {
    __asm__ volatile("" ::: "memory");
    *ptr = val;
}
static inline uint32_t u_atomic_cas32(volatile uint32_t *ptr, uint32_t exp, uint32_t des) {
    uint32_t prev = exp;
    __asm__ volatile(
        "lock cmpxchgl %2, %1"
        : "+a"(prev), "+m"(*ptr)
        : "r"(des)
        : "cc", "memory"
    );
    return prev;
}
static inline uint32_t u_atomic_add32_acqrel(volatile uint32_t *ptr, uint32_t add) {
    uint32_t res = add;
    __asm__ volatile(
        "lock xaddl %0, %1"
        : "+r"(res), "+m"(*ptr)
        :
        : "cc", "memory"
    );
    return res;
}
static inline uint64_t u_atomic_cas64(volatile uint64_t *ptr, uint64_t exp, uint64_t des) {
    uint64_t prev = exp;
    __asm__ volatile(
        "lock cmpxchgq %2, %1"
        : "+a"(prev), "+m"(*ptr)
        : "r"(des)
        : "cc", "memory"
    );
    return prev;
}
static inline void u_atomic_store64_rel(volatile uint64_t *ptr, uint64_t val) {
    __asm__ volatile("" ::: "memory");
    *ptr = val;
}
static inline int u_atomic_xchg_acq(volatile int *ptr, int val) {
    __asm__ volatile(
        "lock xchgl %0, %1"
        : "+r"(val), "+m"(*ptr)
        :
        : "memory"
    );
    return val;
}
static inline void u_atomic_store_rel(volatile int *ptr, int val) {
    __asm__ volatile(
        "movl %1, %0"
        : "=m"(*ptr)
        : "r"(val)
        : "memory"
    );
}
static inline void u_cpu_yield(void) {
    __asm__ volatile("pause" ::: "memory");
}
static inline void u_cpu_trap(void) {
    __asm__ volatile("ud2");
}
#elif defined(__arm__)
static inline uint32_t u_atomic_load32_acq(const volatile uint32_t *ptr) {
    uint32_t val = *ptr;
    __asm__ volatile("dmb ish" ::: "memory");
    return val;
}
static inline void u_atomic_store32_rel(volatile uint32_t *ptr, uint32_t val) {
    __asm__ volatile("dmb ish" ::: "memory");
    *ptr = val;
}
static inline uint32_t u_atomic_cas32(volatile uint32_t *ptr, uint32_t exp, uint32_t des) {
    uint32_t old, st;
    __asm__ volatile(
        "dmb   ish\n\t"
        "1:\n\t"
        "ldrex %0, [%2]\n\t"
        "cmp   %0, %3\n\t"
        "bne   2f\n\t"
        "strex %1, %4, [%2]\n\t"
        "cmp   %1, #0\n\t"
        "bne   1b\n\t"
        "dmb   ish\n\t"
        "2:\n\t"
        : "=&r"(old), "=&r"(st)
        : "r"(ptr), "r"(exp), "r"(des)
        : "cc", "memory"
    );
    return old;
}
static inline uint32_t u_atomic_add32_acqrel(volatile uint32_t *ptr, uint32_t add) {
    uint32_t old, nv, st;
    __asm__ volatile(
        "dmb   ish\n\t"
        "1:\n\t"
        "ldrex %0, [%3]\n\t"
        "add   %1, %0, %4\n\t"
        "strex %2, %1, [%3]\n\t"
        "cmp   %2, #0\n\t"
        "bne   1b\n\t"
        "dmb   ish\n\t"
        : "=&r"(old), "=&r"(nv), "=&r"(st)
        : "r"(ptr), "r"(add)
        : "cc", "memory"
    );
    return old;
}
static inline uint64_t u_atomic_cas64(volatile uint64_t *ptr, uint64_t exp, uint64_t des) {
    register volatile uint64_t *p_reg __asm__("r6") = ptr;
    register uint32_t exp_lo __asm__("r2") = (uint32_t)exp;
    register uint32_t exp_hi __asm__("r3") = (uint32_t)(exp >> 32);
    register uint32_t des_lo __asm__("r4") = (uint32_t)des;
    register uint32_t des_hi __asm__("r5") = (uint32_t)(des >> 32);
    register uint32_t old_lo __asm__("r0");
    register uint32_t old_hi __asm__("r1");
    register uint32_t st_reg __asm__("r12");
    __asm__ volatile(
        "dmb    ish\n\t"
        "1:\n\t"
        "ldrexd r0, r1, [r6]\n\t"
        "cmp    r0, r2\n\t"
        "cmpeq  r1, r3\n\t"
        "bne    2f\n\t"
        "strexd r12, r4, r5, [r6]\n\t"
        "cmp    r12, #0\n\t"
        "bne    1b\n\t"
        "dmb    ish\n\t"
        "2:\n\t"
        : "=&r"(old_lo), "=&r"(old_hi), "=&r"(st_reg)
        : "r"(p_reg), "r"(exp_lo), "r"(exp_hi), "r"(des_lo), "r"(des_hi)
        : "cc", "memory"
    );
    return ((uint64_t)old_hi << 32) | (uint64_t)old_lo;
}
static inline void u_atomic_store64_rel(volatile uint64_t *ptr, uint64_t val) {
    register volatile uint64_t *p_reg __asm__("r6") = ptr;
    register uint32_t v_lo __asm__("r2") = (uint32_t)val;
    register uint32_t v_hi __asm__("r3") = (uint32_t)(val >> 32);
    register uint32_t tmp_lo __asm__("r0");
    register uint32_t tmp_hi __asm__("r1");
    register uint32_t st_reg __asm__("r12");
    __asm__ volatile(
        "dmb    ish\n\t"
        "1:\n\t"
        "ldrexd r0, r1, [r6]\n\t"
        "strexd r12, r2, r3, [r6]\n\t"
        "cmp    r12, #0\n\t"
        "bne    1b\n\t"
        "dmb    ish\n\t"
        : "=&r"(tmp_lo), "=&r"(tmp_hi), "=&r"(st_reg)
        : "r"(p_reg), "r"(v_lo), "r"(v_hi)
        : "cc", "memory"
    );
}
static inline int u_atomic_xchg_acq(volatile int *ptr, int val) {
    int old, st;
    __asm__ volatile(
        "1:\n\t"
        "ldrex %0, [%2]\n\t"
        "strex %1, %3, [%2]\n\t"
        "cmp   %1, #0\n\t"
        "bne   1b\n\t"
        "dmb   ish\n\t"
        : "=&r"(old), "=&r"(st)
        : "r"(ptr), "r"(val)
        : "cc", "memory"
    );
    return old;
}
static inline void u_atomic_store_rel(volatile int *ptr, int val) {
    __asm__ volatile(
        "dmb ish\n\t"
        "str %1, [%0]\n\t"
        :
        : "r"(ptr), "r"(val)
        : "memory"
    );
}
static inline void u_cpu_yield(void) {
    __asm__ volatile("yield" ::: "memory");
}
static inline void u_cpu_trap(void) {
    __asm__ volatile("udf #0");
}
#endif

static inline uint32_t u_host_pid(void) {
    long p = raw_syscall(U_NR_getpid, 0, 0, 0, 0, 0, 0);
    return (p > 0) ? (uint32_t)p : 1U;
}

static inline uint32_t u_host_tid(void) {
    long t = raw_syscall(U_NR_gettid, 0, 0, 0, 0, 0, 0);
    return (t > 0) ? (uint32_t)t : u_host_pid();
}

/* Freestanding string/memory helpers (never call libc!). */
size_t u_strlen(const char *s);
int    u_strcmp(const char *a, const char *b);
int    u_strncmp(const char *a, const char *b, size_t n);
void  *u_memcpy(void *dst, const void *src, size_t n);
void  *u_memmove(void *dst, const void *src, size_t n);
void  *u_memset(void *dst, int c, size_t n);
int    u_memcmp(const void *a, const void *b, size_t n);
char  *u_strcpy_safe(char *dst, size_t dst_sz, const char *src);
int    u_parse_int(const char *s, int *out);
int    u_parse_u64(const char *s, uint64_t *out);
void   u_fmt_int(int val, char *buf, size_t buf_sz);
void   u_fmt_uint(uint32_t val, char *buf, size_t buf_sz);
void   u_fmt_u64(uint64_t val, char *buf, size_t buf_sz);
uint32_t u_atomic_inc_u32(volatile uint32_t *ptr);
void     u_mask_async_signals(uint64_t *saved_mask);
void     u_restore_signals(uint64_t saved_mask);
void     u_pid_spin_lock_sig(volatile uint32_t *lock, uint64_t *saved_mask);
void     u_pid_spin_unlock_sig(volatile uint32_t *lock, uint64_t saved_mask);
void     u_shared_futex_lock(volatile uint64_t *lock_owner, uint64_t *saved_mask);
void     u_shared_futex_unlock(volatile uint64_t *lock_owner, uint64_t saved_mask);
void   u_log(const char *msg);
void   u_log_hex(const char *prefix, uint64_t val);
void   u_die(const char *msg, int code) __attribute__((noreturn));
void   u_stat_to_statx(const struct u_stat *st, u_statx_t *stx);
void   u_sync_icache(uintptr_t start, uintptr_t end);

/* Lock-free scratch pool for SIGSYS handler. */
ulexec_scratch_t *ulexec_acquire_scratch(void);
void              ulexec_release_scratch(ulexec_scratch_t *s);
void              ulexec_reap_scratch_for_pid(uint32_t pid);

/* =========================================================================
 * Module 2: elf_loader.c (Userspace ARM64 ELF64 Loader)
 * ========================================================================= */
typedef struct {
    uintptr_t start;
    uintptr_t end;
} ulexec_vma_range_t;

typedef struct {
    uint64_t  entry;      /* final entry PC (interp entry if PT_INTERP, else exe entry) */
    uint64_t  exe_entry;  /* main executable entry (for AT_ENTRY) */
    uint64_t  phdr_addr;  /* virtual address of main exe phdr table (AT_PHDR) */
    uint64_t  phent;      /* AT_PHENT */
    uint64_t  phnum;      /* AT_PHNUM */
    uint64_t  interp_base;/* base of PT_INTERP loader, or 0 if static (AT_BASE) */
    uintptr_t exe_map_start;
    uintptr_t exe_map_end;
    uintptr_t interp_map_start;
    uintptr_t interp_map_end;
    uintptr_t stack_start;
    uintptr_t stack_end;
} ulexec_elf_loaded_t;

int elf_load_guest(const char *host_path, ulexec_elf_loaded_t *out);
int elf_load_guest_fd(int exec_fd, ulexec_elf_loaded_t *out);
int elf_build_guest_stack(
    ulexec_elf_loaded_t *loaded,
    int                  guest_argc,
    char *const         *guest_argv,
    char *const         *guest_envp,
    const char          *execfn,
    void               **out_sp
);

/* Multi-arch statfs / statfs64 ABI structs (shared by vproc.c & sigsys.c). */
#if defined(__arm__)
typedef struct __attribute__((packed, aligned(4))) {
    uint32_t f_type;
    uint32_t f_bsize;
    uint64_t f_blocks;
    uint64_t f_bfree;
    uint64_t f_bavail;
    uint64_t f_files;
    uint64_t f_ffree;
    int32_t  f_fsid[2];
    uint32_t f_namelen;
    uint32_t f_frsize;
    uint32_t f_flags;
    uint32_t f_spare[4];
} u_statfs_t;
_Static_assert(sizeof(u_statfs_t) == 84, "arm struct statfs64 must be 84 bytes");
_Static_assert(offsetof(u_statfs_t, f_flags) == 64, "arm statfs64 f_flags offset");

typedef struct {
    uint32_t f_type;
    uint32_t f_bsize;
    uint32_t f_blocks;
    uint32_t f_bfree;
    uint32_t f_bavail;
    uint32_t f_files;
    uint32_t f_ffree;
    int32_t  f_fsid[2];
    uint32_t f_namelen;
    uint32_t f_frsize;
    uint32_t f_flags;
    uint32_t f_spare[4];
} u_statfs32_t;
_Static_assert(sizeof(u_statfs32_t) == 64, "arm struct statfs must be 64 bytes");
#else
typedef struct {
    long     f_type;
    long     f_bsize;
    uint64_t f_blocks;
    uint64_t f_bfree;
    uint64_t f_bavail;
    uint64_t f_files;
    uint64_t f_ffree;
    int32_t  f_fsid[2];
    long     f_namelen;
    long     f_frsize;
    long     f_flags;
    long     f_spare[4];
} u_statfs_t;
_Static_assert(sizeof(u_statfs_t) == 120, "lp64 struct statfs must be 120 bytes");
_Static_assert(offsetof(u_statfs_t, f_flags) == 80, "lp64 statfs f_flags offset");
#endif

/* =========================================================================
 * Module 3: vfs.c (Virtual Rootfs Path Resolver, Mount Table & link2symlink)
 * ========================================================================= */
#define VFS_FOLLOW_FINAL     1
#define VFS_NOFOLLOW_FINAL   0
#define VFS_NOFOLLOW_RAW     2 /* Do not follow final symlink even if it is an internal .uphl_ hardlink */
#define VFS_NOFOLLOW_PARENT  3 /* filename_parentat semantics: never follow final symlink even with trailing '/' */
#define VFS_KEEP_UPHL_VPATH  0x100 /* Preserve pre-.uphl_store guest path in out_vpath (W9-R1) */
#define VFS_RESOLVE_USE_RUID 0x200 /* Use real UID/GID for ancestor DAC check (access/faccessat without AT_EACCESS) */
#define VFS_RESOLVE_NO_DAC   0x400 /* Skip non-root ancestor DAC check for internal lookups */

int vfs_resolve_at(
    int         dirfd,
    const char *path,
    int         follow_final,
    char       *out_host,
    size_t      out_host_sz,
    char       *out_vpath,
    size_t      out_vpath_sz
);
int vfs_resolve_at_mode(
    int         dirfd,
    const char *path,
    int         follow_final,
    char       *out_host,
    size_t      out_host_sz,
    char       *out_vpath,
    size_t      out_vpath_sz,
    uint32_t   *out_mode
);
int vfs_resolve_path(
    const char *vpath,
    int         follow_final,
    char       *out_host,
    size_t      out_host_sz
);
int vfs_host_to_virtual(
    const char *host_path,
    char       *out_vpath,
    size_t      out_vpath_sz
);
int vfs_is_fdinfo_vpath(const char *vp, size_t vlen, size_t *out_pfx_len);
void vfs_vpath_strip_chroot(char *vpath, size_t cap, int mark_unreachable);
void vfs_init_mounts(void);
int vfs_has_ro_mounts(void);
int vfs_has_protected_paths(void);
int vfs_is_internal_runtime_host_path(const char *host_path);
int vfs_is_unlinked_guest_memfd_path(const char *host_path);
int vfs_is_real_unix_socket(const char *host_path);
int vfs_is_ro_vpath(const char *vpath);
int vfs_is_ro_host_path(const char *host_path);
int vfs_resolve_proc_fd_vpath(
    const char *vpath,
    char       *out_vpath,
    size_t      out_sz,
    int        *out_fd
);
long vfs_linkat_emulated(
    int         olddirfd,
    const char *oldpath,
    int         newdirfd,
    const char *newpath,
    int         flags
);
void vfs_l2s_adjust_stat(void *stat_buf);
void vfs_l2s_adjust_statx(void *stx_buf);
void vfs_l2s_pre_unlink(const char *host_path, uint64_t *out_dev, uint64_t *out_ino);
void vfs_l2s_commit_unlink(uint64_t dev, uint64_t ino);
size_t vfs_strip_proot_l2s_host_prefix(char *buf, size_t len);

/* Shared-inode .uphl_<16hex> emulated hardlinks & O_TMPFILE|O_EXCL tracking. */
int  vfs_is_uphl_basename(const char *name);
int  vfs_is_uphl_data_basename(const char *path);
int  vfs_is_uphl_symlink_host(const char *host_path, char *out_backing, size_t out_sz);
void vfs_uphl_note_open(const char *host_path, int fd);
void vfs_uphl_note_open_vpath(const char *host_path, int fd, const char *guest_vpath);
int  vfs_uphl_lookup_guest_vpath(const char *uphl_vpath, char *out_vpath, size_t out_sz);
int  vfs_uphl_lookup_guest_vpath_ino(uint64_t dev, uint64_t ino, char *out_vpath, size_t out_sz);
void vfs_uphl_adjust_stat(const char *host_path_or_null, void *stat_buf);
void vfs_uphl_adjust_statx(const char *host_path_or_null, void *stx_buf);
int  vfs_uphl_pre_unlink(const char *host_path, char *out_backing, size_t out_sz);
void vfs_uphl_commit_unlink(const char *backing_path);
int  vfs_uphl_same_backing(const char *host_a, const char *host_b);
int  vfs_uphl_try_crossdir_rename(const char *old_host, const char *new_host, unsigned int flags, long *out_ret);
long vfs_getdents64_filtered(int fd, void *dirp, size_t count);
#if defined(__x86_64__) || defined(__arm__)
long vfs_getdents_filtered(int fd, void *dirp, size_t count);
#endif
void vfs_record_tmpfile_excl(int fd);

/* Inotify FD-band [632..647] filtering for .uphl_* & IN_MOVE_SELF (W6-5/W6-7). */
long vfs_inotify_init1(int flags);
long vfs_inotify_add_watch(int fd, const char *pathname, uint32_t mask);
long vfs_inotify_rm_watch(int fd, int wd);
long vfs_inotify_read(int fd, void *buf, size_t count);
void vfs_inotify_on_fd_close(int fd);
void vfs_inotify_on_fd_dup(int oldfd, int newfd);
void vfs_inotify_on_fd_close_range(unsigned int first, unsigned int last);

/* Userspace OverlayFS / Copy-on-Write. */
int  vfs_overlay_active(void);
int  vfs_is_overlay_vpath(const char *vpath);
int  vfs_is_overlay_lower_host_path(const char *host_path);
int  vfs_overlay_fd_is_lower(int fd);
int  vfs_overlay_prepare_unix_bind(
    const char *vpath,
    char       *out_upper,
    size_t      out_upper_sz
);
void vfs_overlay_clear_whiteout(const char *vpath);
int  vfs_overlay_copy_up_if_lower(
    const char *vpath,
    int         truncate_only,
    char       *out_host,
    size_t      out_host_sz
);
int  vfs_overlay_copy_up_fd(
    int         fd,
    int         allow_fdcwd,
    int         truncate_only,
    char       *out_upper,
    size_t      out_upper_sz
);
long vfs_overlay_open(
    const char *vpath,
    const char *resolved_host,
    int         oflags,
    long        mode
);
long vfs_overlay_open_mode(
    const char *vpath,
    const char *resolved_host,
    int         oflags,
    long        mode,
    uint32_t    known_mode
);
long vfs_overlay_mkdir(const char *vpath, long mode);
long vfs_overlay_mknod(const char *vpath, long mode, long dev);
long vfs_overlay_symlink(const char *target, const char *vpath);
long vfs_overlay_unlinkat(const char *vpath, int flags);
long vfs_overlay_rename(
    const char  *old_vpath,
    const char  *old_host,
    const char  *new_vpath,
    const char  *new_host,
    unsigned int flags
);
long    vfs_overlay_getdents64(int fd, void *dirp, size_t count);
#if defined(__x86_64__) || defined(__arm__)
long    vfs_overlay_getdents(int fd, void *dirp, size_t count);
#endif
int     vfs_overlay_is_tracked_dir(int fd);
int64_t vfs_overlay_lseek(int fd, int64_t offset, int whence);
int     vfs_overlay_is_internal_fd(int fd);
int     vfs_overlay_collect_internal_fds(
    unsigned int  first,
    unsigned int  last,
    unsigned int *out_fds,
    int           cap
);
int  vfs_overlay_try_close_fd(int fd, long *out_ret);
void vfs_overlay_on_fd_close(int fd);
void vfs_overlay_on_fd_dup(int oldfd, int newfd);
long vfs_overlay_dup_dir_fd(int oldfd, long min_fd, int cloexec);
void vfs_overlay_on_fd_close_range(unsigned int first, unsigned int last);

/* Module 3b: vfs_cache.c (Zero-Exec-Tax Mount Meta, CWD, Prefix & Opq Caches + openat2) */
typedef struct {
    uint16_t mount_dst_len[ULEXEC_MAX_MOUNTS];
    uint16_t mount_src_len[ULEXEC_MAX_MOUNTS];
    uint16_t mount_real_src_len[ULEXEC_MAX_MOUNTS];
    uint8_t  mount_passthrough[ULEXEC_MAX_MOUNTS];
    uint8_t  mount_ro[ULEXEC_MAX_MOUNTS];
    uint16_t rootfs_trim_len;
    uint16_t rootfs_real_len;
    uint16_t upper_trim_len;
    uint16_t upper_real_len;
    uint16_t sock_dir_len;
    uint16_t sock_dir_real_len;
    uint16_t shm_dir_len;
    uint16_t shm_dir_real_len;
    uint8_t  has_ro_mounts;
    uint8_t  has_internal_dirs;
    uint8_t  rootfs_in_internal_dir;
    uint8_t  ready;
} vfs_cache_meta_t;

typedef struct {
    char     canon_vpath[256];
    uint16_t canon_len;
    uint16_t lower_alive_mask; /* bit k = lower layer L_k is an eligible dir at this prefix */
    uint8_t  in_ovl;
    uint8_t  upper_alive;
    uint8_t  self_opq;
    uint8_t  root_opq;
    uint8_t  hops;
} vfs_prefix_hit_t;

void vfs_cache_on_mounts_ready(
    const char *rootfs_real,
    const char *upper_real,
    const char *sock_real,
    const char *shm_real,
    char        mount_real_src[ULEXEC_MAX_MOUNTS][ULEXEC_MAX_PATH]
);
const vfs_cache_meta_t *vfs_cache_meta(void);
int      vfs_cache_find_mount(const char *vpath, size_t vlen, size_t *out_dst_len);
uint32_t vfs_cache_prefix_gen(void);
uint32_t vfs_cache_opq_gen(void);
void vfs_cache_invalidate_paths(int inv_opq, int inv_cwd);
int  vfs_cache_get_cwd(char *out_vpath, size_t out_sz, int clamp_outside);
void vfs_cache_set_cwd_vpath(const char *vpath);
void vfs_cache_set_cwd_outside(void);
void vfs_cache_invalidate_cwd(void);
void vfs_cache_disable_cwd(void);
int  vfs_cache_lookup_prefix(const char *raw_dir, size_t raw_len,
                             vfs_prefix_hit_t *out, uint32_t *out_gen);
void vfs_cache_store_prefix(const char *raw_dir, size_t raw_len, uint32_t snap_gen,
                            const vfs_prefix_hit_t *val);
int  vfs_cache_get_root_opq(uint32_t snap_gen);
void vfs_cache_set_root_opq(uint32_t snap_gen, int val);
int  vfs_cache_get_root_lower_mask(uint32_t snap_gen, uint16_t *out_mask);
void vfs_cache_set_root_lower_mask(uint32_t snap_gen, uint16_t mask);
int  vfs_cache_lookup_opq(const char *upper_dir_host, size_t len, uint32_t snap_gen);
void vfs_cache_store_opq(const char *upper_dir_host, size_t len, uint32_t snap_gen, int has_opq);
long vfs_cache_try_openat2(int dirfd, const char *path, int oflags, long mode, int *out_handled);
int  vfs_cache_get_root_fd(void);
int  vfs_cache_get_upper_fd(void);
int  vfs_cache_get_lower_fd(uint32_t idx);
void vfs_cache_host_rel(const char *host_path, int *out_dirfd, const char **out_rel);
int  vfs_cache_is_internal_fd(int fd);
int  vfs_cache_collect_internal_fds(
    unsigned int  first,
    unsigned int  last,
    unsigned int *out_fds,
    int           cap
);

/* =========================================================================
 * Module 4: vproc.c (Virtual /proc & /sys Synthesizer — Phase 1)
 * ========================================================================= */
void vproc_set_guest_cmdline(int argc, char *const *argv);
void vproc_set_guest_environ(char *const *envp);
int  vproc_collect_internal_vmas(ulexec_vma_range_t *out, int cap);
void vproc_set_guest_auxv(const void *buf, size_t len);
void vproc_persist_self_meta(void);
void vproc_persist_meta_for_pid(int32_t pid);
int  vproc_resolve_other_exe_vpath(const char *vpath, char *out_vpath, size_t out_sz);
int  vproc_try_readlink_other_exe(const char *vpath, long buf_ptr, long bufsz, long *out_ret);
int  vproc_try_readlink_ns(const char *vpath, long buf_ptr, long bufsz, long *out_ret);
long vproc_try_stat_ns(const char *vpath, int nofollow, void *statbuf);
long vproc_try_statx_ns(const char *vpath, int nofollow, unsigned int mask, void *statxbuf);
int  vproc_is_guest_pid(int32_t pid);
int  vproc_check_host_proc_access(const char *vpath);
int  vproc_is_dev_full_fd(int fd);
int  vproc_is_write_intercept_fd(int fd);
long vproc_dup_dev_full_fd(int oldfd, long min_fd, int cloexec);
long vproc_try_setns(int fd, int nstype);

/* Returns >= 0 (memfd) if virtualized, -U_ENOENT if not handled by vproc
 * (caller should fall through to normal host openat), or another negative errno. */
long    vproc_try_open(const char *vpath, int flags);
long    vproc_try_stat(const char *vpath, void *statbuf);
long    vproc_try_statx(const char *vpath, unsigned int mask, void *statxbuf);
long    vproc_try_access(const char *vpath, int mode);
int     vproc_try_listxattr(const char *vpath, int trailing_slash, long list_ptr, size_t size, long *out_ret);
int     vproc_try_getxattr(const char *vpath, int trailing_slash, const char *name, long *out_ret);
int     vproc_try_flistxattr(int fd, long list_ptr, size_t size, long *out_ret);
int     vproc_try_fgetxattr(int fd, const char *name, long *out_ret);
int     vproc_try_statfs(const char *vpath, int trailing_slash, void *buf, size_t buf_sz, int is_arm32, long *out_ret);
int     vproc_try_fstatfs(int fd, void *buf, size_t buf_sz, int is_arm32, long *out_ret);
void    vproc_patch_dev_shm_statfs(const char *vpath, void *buf, size_t buf_sz, int is_arm32);
void    vproc_patch_dev_shm_fstatfs(int fd, void *buf, size_t buf_sz, int is_arm32);
int     vproc_try_inotify_watch(int ino_fd, const char *vpath, int trailing_slash, uint32_t mask, long *out_ret);
long    vproc_try_write(int fd, long buf, long len);
int     vproc_has_active_cg_dirs(void);
int     vproc_lookup_cg_dir_vpath(int dirfd, char *out_vpath, size_t out_sz);
long    vproc_try_fstat(int fd, void *statbuf);
long    vproc_try_fstatx(int fd, unsigned int mask, void *statxbuf);
long    vproc_try_getdents64(int fd, void *dirp, size_t count);
#if defined(__x86_64__) || defined(__arm__)
long    vproc_try_getdents(int fd, void *dirp, size_t count);
#endif
int     vproc_is_tracked_cg_dir(int fd);
int64_t vproc_try_lseek(int fd, int64_t offset, int whence);
int     vproc_try_close_fd(int fd, long *out_ret);
void    vproc_on_fd_close(int fd);
void    vproc_before_fd_overwrite(int fd);
void    vproc_on_fd_dup(int oldfd, int newfd);
void    vproc_on_fd_close_range(unsigned int first, unsigned int last);
int     vproc_serialize_cg_fds(char *buf, size_t buf_sz);
void    vproc_init_cg_dirs_from_env(const char *val);

/* =========================================================================
 * Module 5: vshm.c (SysV SHM & SEM Userspace Emulation — Phase 1)
 * ========================================================================= */
long vshm_shmget(long key, long size, long shmflg);
long vshm_shmat(long shmid, long shmaddr, long shmflg);
long vshm_shmdt(long shmaddr);
long vshm_shmctl(long shmid, long cmd, long buf);
long vshm_semget(long key, long nsems, long semflg);
long vshm_semctl(long semid, long semnum, long cmd, long arg);
long vshm_semop(long semid, long sops, long nsops);
long vshm_semtimedop(long semid, long sops, long nsops, long timeout_ptr);
long vshm_semtimedop_time64(long semid, long sops, long nsops, long timeout64_ptr);
int  vshm_is_lock_fd(int fd);
int  vshm_has_attachments(void);
int  vshm_collect_lock_fds(unsigned int first, unsigned int last,
                           unsigned int *out_fds, int cap);
void vshm_on_execve_cleanup(void);
int  vshm_collect_internal_vmas(ulexec_vma_range_t *out, int cap);

/* =========================================================================
 * Module 6: vnet.c (Virtual Network, Port Remap, DNS Remap & AF_UNIX 108B)
 * ========================================================================= */
long vnet_socket(int domain, int type, int protocol);
long vnet_ioctl(int fd, unsigned long req, unsigned long arg);
long vnet_read(int fd, long buf, long len);
long vnet_write(int fd, long buf, long len);
long vnet_bind(int fd, long addr, long addrlen);
long vnet_connect(int fd, long addr, long addrlen);
long vnet_accept4(int fd, long addr, long addrlen_ptr, long flags);
long vnet_getsockname(int fd, long addr, long addrlen_ptr);
long vnet_getpeername(int fd, long addr, long addrlen_ptr);
long vnet_sendto(int fd, long buf, long len, long flags, long addr, long addrlen);
long vnet_recvfrom(int fd, long buf, long len, long flags, long addr, long addrlen_ptr);
long vnet_recvmsg(int fd, long msg_ptr, long flags);
long vnet_sendmsg(int fd, long msg_ptr, long flags);
long vnet_sendmmsg(int fd, long msgvec_ptr, long vlen, long flags);
long vnet_recvmmsg(int fd, long msgvec_ptr, long vlen, long flags, long timeout_ptr);
int  vnet_is_shadow_target(const char *path);
int  vnet_is_shadow_socket(const char *host_path, char *out_vpath, size_t out_vpath_sz);
void vnet_on_rename_shadow(const char *old_host, const char *old_vpath,
                           const char *new_host, const char *new_vpath);
void vnet_on_exchange_shadow(const char *host_a, const char *vpath_a,
                             const char *host_b, const char *vpath_b);
void vnet_on_listen(int fd);
void vnet_on_getsockopt_v6only(int fd, long optval, long optlen_ptr);
void vnet_on_setsockopt_v6only(int fd, long optval, long optlen);
long vnet_setsockopt(int fd, int level, int optname, long optval, int optlen);
int  vnet_pre_unlink_shadow(const char *host_path, char *out_shadow, size_t out_sz);
void vnet_cleanup_shadow_file(const char *shadow_path);
void vnet_unlink_unix_shadow(const char *host_path);
int  vnet_try_close_fd(int fd, long *out_ret);
void vnet_on_fd_close(int fd);
void vnet_on_fd_dup(int oldfd, int newfd);
void vnet_on_fd_close_range(unsigned int first, unsigned int last);
int  vnet_collect_internal_vmas(ulexec_vma_range_t *out, int cap);

/* =========================================================================
 * Module 7: seccomp_bpf.c, sigsys.c, svc_patch.c & main.c
 * ========================================================================= */
int  sigsys_install_handler(void);
static inline int ulexec_is_ino_fd(int fd) {
    if (fd >= ULEXEC_INO_FD_BASE && fd <= ULEXEC_INO_FD_END) {
        return 1;
    }
    return g_state.fd_band_high && fd >= ULEXEC_INO_LO_BASE && fd <= ULEXEC_INO_LO_END;
}
static inline int ulexec_is_nl_fd(int fd) {
    if (fd >= ULEXEC_NL_FD_BASE && fd <= ULEXEC_NL_FD_END) {
        return 1;
    }
    return g_state.fd_band_high && fd >= ULEXEC_NL_LO_BASE && fd <= ULEXEC_NL_LO_END;
}
static inline int ulexec_is_cg_fd(int fd) {
    if (fd >= ULEXEC_CG_FD_BASE && fd <= ULEXEC_CG_FD_END) {
        return 1;
    }
    return g_state.fd_band_high && fd >= ULEXEC_CG_LO_BASE && fd <= ULEXEC_CG_LO_END;
}
static inline int ulexec_is_ovl_dir_band_fd(int fd) {
    return fd >= ULEXEC_OVL_DIR_FD_BASE && fd <= ULEXEC_OVL_FD_BAND_END;
}
/* Phase 7 Endgame: Virtual /dev/dri/renderD128 (vdrm.c) */
int  vdrm_is_fd(int fd);
int  vdrm_is_internal_fd(int fd);
long vdrm_try_open(const char *vpath, int flags);
long vdrm_try_stat(const char *vpath, int nofollow, void *statbuf);
long vdrm_try_statx(const char *vpath, int nofollow, unsigned int mask, void *statxbuf);
long vdrm_try_access(const char *vpath, int mode);
int  vdrm_try_readlink(const char *vpath, long buf_ptr, long bufsz, long *out_ret);
long vdrm_try_fstat(int fd, void *statbuf);
long vdrm_try_fstatx(int fd, unsigned int mask, void *statxbuf);
long vdrm_dup_fd(int oldfd, int cloexec);
int  vdrm_try_close_fd(int fd, long *out_ret);
void vdrm_on_fork_child(void);
long vdrm_mmap(long addr, size_t len, long prot, long flags, int fd, uint64_t offset_bytes);
long vdrm_ioctl(int fd, unsigned long cmd, unsigned long arg);

static inline int ulexec_is_internal_fd(int fd) {
    return (g_state.cfg_fd >= 0 && fd == g_state.cfg_fd) ||
           vshm_is_lock_fd(fd) ||
           vfs_overlay_is_internal_fd(fd) ||
           vfs_cache_is_internal_fd(fd) ||
           vdrm_is_internal_fd(fd);
}
void sigsys_maybe_persist_self_vcred(void);
void sigsys_refresh_self_vcred(void);
void sigsys_vown_note_created_path(char *host_path, int is_mkdir);
int  sigsys_lookup_peer_vcred(int32_t peer_pid, uint32_t *out_uid, uint32_t *out_gid);
int  sigsys_nonroot_check_dir_dac(const char *vpath, const char *host_path,
                                  uint32_t chk_uid, uint32_t chk_gid, int need_rwx);
int  sigsys_nonroot_check_parent_dac_path(char *vpath, char *host_path, int need_rwx);
int  sigsys_nonroot_check_unix_connect_dac(const char *vpath, const char *host_path);
uint32_t sigsys_host_last_cap(void);
uint64_t sigsys_default_cap_mask(void);
void vown_init(void);
int  vown_lookup(uint64_t dev, uint64_t ino, uint32_t *out_uid, uint32_t *out_gid);
void vown_set(uint64_t dev, uint64_t ino, uint32_t uid, uint32_t gid);
void vown_clear(uint64_t dev, uint64_t ino);
int  seccomp_install_bpf(void);
int  seccomp_detect_and_install(void);
void seccomp_install_dev_full_oob_trap(void);
void seccomp_install_ovl_dir_oob_lseek_trap(void);
/* Fault-safe copy from untrusted guest memory via non-blocking pipe2. */
int  u_safe_copy_from_user_pipe(const int pfd[2], void *dst, uintptr_t src_addr, size_t len);
int  u_safe_copy_from_user(void *dst, uintptr_t src_addr, size_t len);
/* Module 7b: seccomp_chain.c (Wave 2 #8 Stacked Seccomp-BPF + eval_cbpf) */
extern volatile uint32_t g_inner_bpf_count;
long seccomp_chain_handle_seccomp(long op, long flags, long args, int is_multithreaded);
long seccomp_chain_handle_prctl_set(long mode, long prog_ptr, int is_multithreaded);
int  seccomp_chain_eval(long nr, uint64_t ip,
                        uint64_t a0, uint64_t a1, uint64_t a2,
                        uint64_t a3, uint64_t a4, uint64_t a5,
                        uint32_t *out_action);
void seccomp_chain_on_fork(uint32_t parent_pid, uint32_t parent_tid);
int  seccomp_chain_collect_internal_vmas(ulexec_vma_range_t *out, int cap);
int  seccomp_chain_export_memfd(void);
void seccomp_chain_import_memfd(int fd);

/* Module 3b: vmount.c (#1 Virtual mount/umount2/pivot_root + Matryoshka CLONE_NEWNS) */
#define VMNT_TYPE_BIND     1U
#define VMNT_TYPE_TMPFS    2U
#define VMNT_TYPE_PROC     3U
#define VMNT_TYPE_SYSFS    4U
#define VMNT_TYPE_DEVPTS   5U
#define VMNT_TYPE_DEVTMPFS 6U
#define VMNT_TYPE_OVERLAY  7U

void     vmnt_init(uint32_t ns_id);
void     vmnt_on_newns(void);
uint32_t vmnt_get_ns_id(void);
int      vmnt_has_mounts(void);
int      vmnt_has_overlays(void);
int      vmnt_has_vproc_mounts(void);
int      vmnt_has_ro_mounts(void);
int      vmnt_covers_vpath(const char *vpath, size_t vlen);
void     vmnt_sync_pivot_root(void);
int      vmnt_collect_internal_vmas(ulexec_vma_range_t *out, int cap);
int      vmnt_is_tmpfs_host_path(const char *host_path, size_t hlen);
long     vmnt_handle_mount(const char *source, const char *target,
                           const char *fstype, unsigned long flags,
                           const void *data, int has_cap_sys_admin);
long     vmnt_handle_umount2(const char *target, int flags, int has_cap_sys_admin);
long     vmnt_handle_pivot_root(const char *new_root, const char *put_old,
                                int has_cap_sys_admin);
int      vmnt_map_vpath_to_host(const char *vpath, size_t vlen,
                                size_t min_dst_len,
                                char *out_host, size_t out_host_sz,
                                size_t *out_host_len, int *out_passthrough,
                                uint32_t *out_mode);
int      vmnt_host_to_virtual(const char *host_path, size_t hlen,
                              char *out_vpath, size_t out_vpath_sz,
                              size_t *out_matched_host_len);
int      vmnt_is_ro_vpath(const char *vpath);
int      vmnt_is_nosuid_vpath(const char *vpath);
const char *vmnt_vproc_alias(const char *vpath, char *buf, size_t cap);
int      vmnt_patch_statfs(const char *vpath, void *buf, size_t buf_sz, int is_32);
int      vmnt_ovl_prepare_write(const char *vpath, int is_trunc,
                                char *out_host, size_t out_host_sz);
int      vmnt_ovl_mkdir(const char *vpath, uint32_t mode, long *out_ret);
int      vmnt_ovl_unlink(const char *vpath, int is_rmdir, long *out_ret);
int      vmnt_ovl_rename(const char *old_vpath, const char *new_vpath,
                         unsigned int flags, long *out_ret);
int      vmnt_ovl_open_dir(const char *vpath, int oflags, long *out_fd);
int      vmnt_try_getdents64(int fd, long dirp, long count, long *out_ret);
int      vmnt_try_getdents(int fd, long dirp, long count, long *out_ret);
int      vmnt_try_lseek(int fd, int64_t off, int whence, long *out_ret);
void     vmnt_on_close(int fd);
int      vmnt_is_tracked_dir_fd(int fd);
void     vmnt_patch_fstat(int fd, void *statbuf);
void     vmnt_patch_fstatx(int fd, void *statxbuf);
int      vmnt_emit_proc_mounts(int is_mountinfo, int out_fd,
                               char *scratch_buf, size_t scratch_cap,
                               uint64_t *io_mnt_id, uint64_t *io_minor);
/* Wave 3A #27: Multi-arch struct sysinfo prefix (LP64 & ILP32 exact ABI). */
typedef struct {
    long          uptime;
    unsigned long loads[3];
    unsigned long totalram;
    unsigned long freeram;
    unsigned long sharedram;
    unsigned long bufferram;
    unsigned long totalswap;
    unsigned long freeswap;
    uint16_t      procs;
    uint16_t      pad;
    unsigned long totalhigh;
    unsigned long freehigh;
    uint32_t      mem_unit;
} u_sysinfo_t;
#if defined(__arm__)
_Static_assert(offsetof(u_sysinfo_t, totalram) == 16, "arm sysinfo totalram offset");
_Static_assert(offsetof(u_sysinfo_t, mem_unit) == 52, "arm sysinfo mem_unit offset");
#else
_Static_assert(offsetof(u_sysinfo_t, totalram) == 32, "lp64 sysinfo totalram offset");
_Static_assert(offsetof(u_sysinfo_t, mem_unit) == 104, "lp64 sysinfo mem_unit offset");
#endif

/* Wave 3A #27: Anti-PPK MAP_SHARED PID slot table (shm_dir/.procs.bin). */
void   lmkd_procs_init(void);
size_t lmkd_collect_internal_vmas(ulexec_vma_range_t *out, size_t max_out);

void sigsys_check_pid_ns_adopt(void);
void sigsys_apply_virt_ns(unsigned long ns_flags, int is_clone_child);
void ulexec_main(uintptr_t *initial_sp) __attribute__((noreturn));
void ulexec_build_execfn_vpath(const char *raw, char *out, size_t out_sz);
void uproot_rm_tree_fd(int parent_dfd, const char *name, int depth);
void uproot_rm_tree_path(const char *path);
int  ovl_diff_print(const char *upper_dir, const char lowers[][ULEXEC_MAX_PATH],
                    uint32_t n_lowers, int out_fd);
int  ovl_export_diff_tar(const char *upper_dir, const char lowers[][ULEXEC_MAX_PATH],
                         uint32_t n_lowers, const char *out_tar_path,
                         const char *vown_fallback_path, int fake_root);

#if defined(__aarch64__)
#define SVC_MAX_EXEC_RANGES 16U

typedef struct {
    uint64_t vaddr_start;
    uint64_t vaddr_end;
} svc_exec_range_t;

typedef struct {
    void            *veneer_base;
    size_t           veneer_size;
    size_t           veneer_used;
    uint32_t         patched_count;
    uint32_t         n_ranges;
    svc_exec_range_t ranges[SVC_MAX_EXEC_RANGES];
} svc_patch_ctx_t;

extern void svc_fast_bridge(void);
long   sigsys_dispatch_fast(long nr, long a0, long a1, long a2, long a3, long a4, long a5);
void   svc_sync_icache(void *start, size_t len);
void   svc_sync_patched_sites(const svc_patch_ctx_t *ctx);
void   svc_patch_ctx_init(svc_patch_ctx_t *ctx, void *veneer_base, size_t veneer_size);
int    svc_patch_elf_range(svc_patch_ctx_t *ctx, uintptr_t map_base,
                           size_t map_len, uint64_t map_vaddr);
int    svc_patch_cache_load(int fd, void *buf_4k);
void   svc_patch_cache_init_record(void *record_buf_4k);
int    svc_patch_apply_cached(svc_patch_ctx_t *ctx, const void *buf_4k,
                              uintptr_t map_base, size_t map_len, uint64_t map_vaddr);
int    svc_patch_elf_range_record(svc_patch_ctx_t *ctx, uintptr_t map_base,
                                  size_t map_len, uint64_t map_vaddr, void *record_buf_4k);
void   svc_patch_cache_save(int fd, const void *record_buf_4k,
                            uint64_t load_off, uint64_t load_vaddr, uint64_t load_filesz);
int    svc_patch_ctx_finalize(svc_patch_ctx_t *ctx);
void  *svc_alloc_nearby_veneer(uintptr_t target_start, uintptr_t target_end, size_t page_size);
long   svc_patch_mmap_exec(long addr, size_t len, long prot, long flags, int fd, uint64_t off);
void   svc_patch_reset_execve(void);
#endif

#endif /* TDOCKER_ULEXEC_H */
