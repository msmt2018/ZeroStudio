/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * svc_patch.c - AArch64 Clean-Room Userspace svc #0 Fast-Path Patcher
 *
 * Freestanding (-nostdlib -ffreestanding -fno-builtin -mgeneral-regs-only).
 * Strict W^X: patches guest code while mapped RW before mprotect(RX), emits
 * 24-byte BTI-guarded per-site veneers into a nearby RW page then transitions
 * to RX, uses per-site icache flushing + persistent per-file offset caching in
 * shm_dir, and falls back cleanly to untouched seccomp SIGSYS on any failure.
 */

#include "ulexec.h"

#if defined(__aarch64__)

#ifndef U_EOPNOTSUPP
#define U_EOPNOTSUPP 95
#endif

/* uProot high VA band to keep veneer allocations away from our own image. */
#define SVC_SELF_VA_START    0x6e00000000ULL
#define SVC_SELF_VA_END      0x7000000000ULL

/* Stay strictly inside ±120 MiB (8 MiB safety margin under ±128 MiB b imm26). */
#define SVC_MAX_VENEER_DIST  (120ULL * 1024ULL * 1024ULL)

/* Maximum dynamically allocated veneer pages per process (mmap exec path). */
#define SVC_MAX_DYN_VENEERS  8U

/* Candidate batch size on stack (128 * 12 = 1536 bytes; SIGSYS-stack-safe). */
#define SVC_CAND_BATCH       128U

/* Persistent per-file svc #0 offset cache format (fits in 4 KB scratch). */
#define SVC_CACHE_MAGIC      0x53564331U /* "SVC1" */
#define SVC_CACHE_MAX_ENT    160U

/* Bounded ELF64 parsing limits for dynamic libc/ld.so mmap inspection. */
#define SVC_MAX_PHDRS        64U
#define SVC_MAX_SHDRS        256U
#define SVC_SHDR_CHUNK       64U
#define SVC_MAX_NOTE_READ    512U

/* AArch64 fixed instruction encodings & 24-byte BTI-guarded veneer layout. */
#define SVC_INSN             0xd4000001U /* svc #0 */
#define VENEER_BTI_C         0xd503245fU /* bti c (hint #34; architectural NOP on ARMv8.0-8.4) */
#define VENEER_STP_X16_X30   0xa9bf7bf0U /* stp x16, x30, [sp, #-16]! */
#define VENEER_BLR_X16       0xd63f0200U /* blr x16 */
#define VENEER_LDP_X16_X30   0xa8c17bf0U /* ldp x16, x30, [sp], #16 */
#define SVC_VENEER_SIZE      24U
#define SVC_VENEER_LDR_OFF   8U
#define SVC_VENEER_RET_OFF   20U
#define SVC_VENEER_MIN_BUF   (8U + SVC_VENEER_SIZE) /* 32U */

/* Minimal freestanding ELF64 ABI constants & structs. */
#define SVC_EI_CLASS         4U
#define SVC_EI_DATA          5U
#define SVC_EI_VERSION       6U
#define SVC_ELFCLASS64       2U
#define SVC_ELFDATA2LSB      1U
#define SVC_EV_CURRENT       1U
#define SVC_ET_DYN           3U
#define SVC_EM_AARCH64       183U
#define SVC_PT_LOAD          1U
#define SVC_PT_NOTE          4U
#define SVC_PF_X             0x1U
#define SVC_SHT_PROGBITS     1U
#define SVC_SHF_EXECINSTR    0x4ULL

typedef struct {
    unsigned char e_ident[16];
    uint16_t      e_type;
    uint16_t      e_machine;
    uint32_t      e_version;
    uint64_t      e_entry;
    uint64_t      e_phoff;
    uint64_t      e_shoff;
    uint32_t      e_flags;
    uint16_t      e_ehsize;
    uint16_t      e_phentsize;
    uint16_t      e_phnum;
    uint16_t      e_shentsize;
    uint16_t      e_shnum;
    uint16_t      e_shstrndx;
} svc_elf64_ehdr_t;

typedef struct {
    uint32_t p_type;
    uint32_t p_flags;
    uint64_t p_offset;
    uint64_t p_vaddr;
    uint64_t p_paddr;
    uint64_t p_filesz;
    uint64_t p_memsz;
    uint64_t p_align;
} svc_elf64_phdr_t;

typedef struct {
    uint32_t sh_name;
    uint32_t sh_type;
    uint64_t sh_flags;
    uint64_t sh_addr;
    uint64_t sh_offset;
    uint64_t sh_size;
    uint32_t sh_link;
    uint32_t sh_info;
    uint64_t sh_addralign;
    uint64_t sh_entsize;
} svc_elf64_shdr_t;

typedef struct {
    uint32_t n_namesz;
    uint32_t n_descsz;
    uint32_t n_type;
} svc_elf64_nhdr_t;

typedef struct {
    uint32_t mov_idx;
    uint32_t svc_idx;
    uint16_t nr;
    uint16_t _pad;
} svc_cand_t;

typedef struct {
    uint32_t vaddr_off; /* unbiased ELF vaddr of svc #0 instruction */
    uint16_t nr;        /* decoded syscall nr from movz x8/w8, #imm */
    uint16_t _pad;
} svc_cache_ent_t;

typedef struct {
    uint32_t magic;
    uint32_t count;        /* 0..SVC_CACHE_MAX_ENT */
    uint64_t st_dev;
    uint64_t st_ino;
    int64_t  st_size;
    int64_t  st_mtime;
    uint64_t st_mtime_nsec;
    uint64_t load_off;     /* optional: first PF_X PT_LOAD p_offset */
    uint64_t load_vaddr;   /* optional: first PF_X PT_LOAD p_vaddr */
    uint64_t load_filesz;  /* optional: first PF_X PT_LOAD p_filesz */
} svc_cache_hdr_t;

typedef struct {
    svc_cache_hdr_t hdr;
    svc_cache_ent_t entries[SVC_CACHE_MAX_ENT];
} svc_cache_file_t;

_Static_assert(sizeof(svc_elf64_ehdr_t) == 64U, "ELF64 ehdr size");
_Static_assert(sizeof(svc_elf64_phdr_t) == 56U, "ELF64 phdr size");
_Static_assert(sizeof(svc_elf64_shdr_t) == 64U, "ELF64 shdr size");
_Static_assert(sizeof(svc_elf64_nhdr_t) == 12U, "ELF64 nhdr size");
_Static_assert(sizeof(svc_cache_ent_t) == 8U, "svc_cache_ent_t size");
_Static_assert(sizeof(svc_cache_hdr_t) == 72U, "svc_cache_hdr_t size");
_Static_assert(offsetof(svc_cache_file_t, entries) == sizeof(svc_cache_hdr_t),
               "svc_cache_file_t entries offset");
_Static_assert(sizeof(svc_cache_file_t) <= 4096U, "svc_cache_file_t fits in 4 KB");
_Static_assert(SVC_MAX_PHDRS * sizeof(svc_elf64_phdr_t) <= 4096U, "phdrs fit in path_a");
_Static_assert(SVC_SHDR_CHUNK * sizeof(svc_elf64_shdr_t) <= 4096U, "shdr chunk fits in path_b");

static volatile uint32_t s_dyn_veneers   = 0U;
static volatile uint32_t s_cache_tmp_seq = 0U;

static inline int svc_is_sys_err(long ret) {
    return (uintptr_t)ret >= (uintptr_t)(-4095L);
}

static inline size_t svc_get_page_size(void) {
    return g_state.page_size ? g_state.page_size : 4096U;
}

static inline int64_t svc_sign_ext(uint32_t val, unsigned int bits) {
    uint64_t mask = 1ULL << (bits - 1U);
    uint64_t v    = (uint64_t)(val & ((1U << bits) - 1U));
    return (int64_t)((v ^ mask) - mask);
}

static inline int svc_decode_veneer_site(const void *veneer_base, size_t off,
                                         uintptr_t *out_svc_addr) {
    uintptr_t v_addr = (uintptr_t)veneer_base + off;
    uint32_t  b_insn = *(const uint32_t *)(v_addr + SVC_VENEER_RET_OFF);
    if ((b_insn & 0xfc000000U) != 0x14000000U) {
        return 0;
    }
    int64_t rel_bytes = svc_sign_ext(b_insn, 26U) * 4LL;
    *out_svc_addr = (v_addr + SVC_VENEER_RET_OFF) + (uintptr_t)rel_bytes - 4U;
    return 1;
}

/* =========================================================================
 * 1. Instruction / Data Cache Coherency
 * ========================================================================= */

void svc_sync_icache(void *start, size_t len) {
    if (start == NULL || len == 0U) {
        return;
    }

    uintptr_t s = (uintptr_t)start;
    if (s > UINTPTR_MAX - len) {
        return;
    }
    uintptr_t e = s + len;

    uint64_t ctr = 0;
    __asm__ volatile("mrs %0, ctr_el0" : "=r"(ctr));

    /* ARMv8 CTR_EL0: IminLine = bits[3:0], DminLine = bits[19:16] (log2 words). */
    size_t iline = (size_t)4UL << (ctr & 0xfU);
    size_t dline = (size_t)4UL << ((ctr >> 16) & 0xfU);
    if (dline < 16U) {
        dline = 16U;
    }
    if (iline < 16U) {
        iline = 16U;
    }

    for (uintptr_t p = s & ~((uintptr_t)dline - 1U); p < e; p += dline) {
        __asm__ volatile("dc cvau, %0" :: "r"(p) : "memory");
    }
    __asm__ volatile("dsb ish" ::: "memory");

    for (uintptr_t p = s & ~((uintptr_t)iline - 1U); p < e; p += iline) {
        __asm__ volatile("ic ivau, %0" :: "r"(p) : "memory");
    }
    __asm__ volatile("dsb ish\n\tisb" ::: "memory");
}

void svc_sync_patched_sites(const svc_patch_ctx_t *ctx) {
    if (ctx == NULL || ctx->veneer_base == NULL || ctx->veneer_used <= 8U) {
        return;
    }

    size_t limit = (ctx->veneer_used <= ctx->veneer_size)
                   ? ctx->veneer_used : ctx->veneer_size;

    for (size_t off = 8U; off + SVC_VENEER_SIZE <= limit; off += SVC_VENEER_SIZE) {
        uintptr_t svc_addr = 0U;
        if (svc_decode_veneer_site(ctx->veneer_base, off, &svc_addr)) {
            __asm__ volatile("dc cvau, %0" :: "r"(svc_addr) : "memory");
        }
    }
    __asm__ volatile("dsb ish" ::: "memory");

    for (size_t off = 8U; off + SVC_VENEER_SIZE <= limit; off += SVC_VENEER_SIZE) {
        uintptr_t svc_addr = 0U;
        if (svc_decode_veneer_site(ctx->veneer_base, off, &svc_addr)) {
            __asm__ volatile("ic ivau, %0" :: "r"(svc_addr) : "memory");
        }
    }
    __asm__ volatile("dsb ish\n\tisb" ::: "memory");
}

/* =========================================================================
 * 2. Syscall Allowlist (Cacheable vs Runtime-Whitelisted)
 * ========================================================================= */

static int svc_is_cacheable_nr(uint32_t nr) {
    switch (nr) {
    case U_NR_getcwd:
    case U_NR_faccessat:
    case U_NR_openat:
    case U_NR_readlinkat:
    case U_NR_newfstatat:
    case U_NR_fstat:
    case U_NR_getpid:
    case U_NR_getppid:
    case U_NR_getuid:
    case U_NR_geteuid:
    case U_NR_getgid:
    case U_NR_getegid:
    case U_NR_statx:
    case U_NR_faccessat2:
        return 1;
    default:
        return 0;
    }
}

static int svc_is_whitelisted_nr(uint32_t nr) {
    switch (nr) {
    /* Always trapped in seccomp vfs_traps: */
    case U_NR_getcwd:
    case U_NR_faccessat:
    case U_NR_openat:
    case U_NR_readlinkat:
    case U_NR_newfstatat:
    case U_NR_fstat:
    case U_NR_statx:
    case U_NR_faccessat2:
        return 1;

    /* Trapped only when fake-root is enabled: */
    case U_NR_getuid:
    case U_NR_geteuid:
    case U_NR_getgid:
    case U_NR_getegid:
        return ((g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) != 0U) ? 1 : 0;

    /* Trapped only when PID virtualization or fake-root is enabled: */
    case U_NR_getpid:
    case U_NR_getppid:
        return (g_state.init_pid > 0 ||
                (g_state.cfg.flags & ULEXEC_FLAG_FAKE_ROOT) != 0U) ? 1 : 0;

    default:
        return 0;
    }
}

/* =========================================================================
 * 3. AArch64 Instruction Classifiers, Encoders & Veneer Emission
 * ========================================================================= */

static inline int decode_movz_x8_imm16(uint32_t insn, uint32_t *out_nr) {
    /* movz x8/w8, #imm16, lsl #0 */
    if ((insn & 0x7fe0001fU) == 0x52800008U) {
        *out_nr = (insn >> 5) & 0xffffU;
        return 1;
    }
    return 0;
}

static inline int is_control_flow(uint32_t insn) {
    if ((insn & 0x7c000000U) == 0x14000000U) { /* b / bl */
        return 1;
    }
    if ((insn & 0xff000000U) == 0x54000000U) { /* b.cond / bc.cond */
        return 1;
    }
    if ((insn & 0x7e000000U) == 0x34000000U) { /* cbz / cbnz */
        return 1;
    }
    if ((insn & 0x7e000000U) == 0x36000000U) { /* tbz / tbnz */
        return 1;
    }
    if ((insn & 0xfe000000U) == 0xd6000000U) { /* br / blr / ret / eret / drps */
        return 1;
    }
    if ((insn & 0xff000000U) == 0xd4000000U) { /* svc / hvc / smc / brk / hlt */
        return 1;
    }
    if ((insn & 0xffffff3fU) == 0xd503241fU || /* bti / bti c / bti j / bti jc */
        (insn & 0xffffffbfU) == 0xd503233fU) { /* paciasp / pacibsp */
        return 1;
    }
    return 0;
}

static inline int writes_reg8(uint32_t insn) {
    /* Conservative Rd/Rt == x8/w8 check. */
    if ((insn & 0x1fU) == 8U) {
        return 1;
    }
    /* Load pair Rt2 == x8/w8 (LDP / LDNP / LDPSW / LDXP / LDAXP). */
    if (((insn >> 10) & 0x1fU) == 8U) {
        if ((insn & 0x3a400000U) == 0x28400000U ||
            (insn & 0x3fe00000U) == 0x08600000U) {
            return 1;
        }
    }
    /* Pre/post-index writeback modifying Rn == x8. */
    if (((insn >> 5) & 0x1fU) == 8U) {
        if ((insn & 0x3b200400U) == 0x38000400U ||
            (insn & 0x3a800000U) == 0x28800000U) {
            return 1;
        }
    }
    /* Exclusive store status or CAS/CASP writing Rs == w8/x8. */
    if (((insn >> 16) & 0x1fU) == 8U && (insn & 0x3f000000U) == 0x08000000U) {
        return 1;
    }
    return 0;
}

static int encode_b_imm26(uintptr_t from, uintptr_t to, uint32_t *out) {
    if (((from | to) & 3U) != 0U) {
        return -1;
    }
    int64_t delta;
    if (to >= from) {
        uint64_t diff = (uint64_t)(to - from);
        if (diff > 0x07fffffcULL) {
            return -1;
        }
        delta = (int64_t)diff;
    } else {
        uint64_t diff = (uint64_t)(from - to);
        if (diff > 0x08000000ULL) {
            return -1;
        }
        delta = -(int64_t)diff;
    }
    *out = 0x14000000U | (((uint32_t)((uint64_t)delta >> 2)) & 0x03ffffffU);
    return 0;
}

static int encode_ldr_x16_lit(uintptr_t from, uintptr_t lit, uint32_t *out) {
    if (((from | lit) & 3U) != 0U) {
        return -1;
    }
    int64_t delta;
    if (lit >= from) {
        uint64_t diff = (uint64_t)(lit - from);
        if (diff > 0x000ffffcULL) {
            return -1;
        }
        delta = (int64_t)diff;
    } else {
        uint64_t diff = (uint64_t)(from - lit);
        if (diff > 0x00100000ULL) {
            return -1;
        }
        delta = -(int64_t)diff;
    }
    *out = 0x58000010U | ((((uint32_t)((uint64_t)delta >> 2)) & 0x7ffffU) << 5);
    return 0;
}

static int svc_emit_site_veneer(svc_patch_ctx_t *ctx, uintptr_t svc_addr) {
    if (ctx == NULL || ctx->veneer_base == NULL ||
        ctx->veneer_used < 8U || ctx->veneer_used + SVC_VENEER_SIZE > ctx->veneer_size) {
        return 0;
    }

    uintptr_t lit_addr = (uintptr_t)ctx->veneer_base;
    uintptr_t v_addr   = lit_addr + ctx->veneer_used;

    uint32_t insn_ldr    = 0U;
    uint32_t insn_ret_b  = 0U;
    uint32_t insn_site_b = 0U;

    if (encode_ldr_x16_lit(v_addr + SVC_VENEER_LDR_OFF, lit_addr, &insn_ldr) != 0 ||
        encode_b_imm26(v_addr + SVC_VENEER_RET_OFF, svc_addr + 4U, &insn_ret_b) != 0 ||
        encode_b_imm26(svc_addr, v_addr, &insn_site_b) != 0) {
        return 0;
    }

    /* VERIFY-ON-DEVICE(armv9-bti/android-15+): verify BTI-compiled libc.so.6
     * (PROT_BTI / PTE_GP=1) executes patched b -> veneer (bti c) -> blr x16 ->
     * svc_fast_bridge -> ret -> b svc+4 with zero SIGILL. */
    uint32_t *v = (uint32_t *)v_addr;
    v[0] = VENEER_BTI_C;
    v[1] = VENEER_STP_X16_X30;
    v[2] = insn_ldr;
    v[3] = VENEER_BLR_X16;
    v[4] = VENEER_LDP_X16_X30;
    v[5] = insn_ret_b;

    *(uint32_t *)svc_addr = insn_site_b;
    ctx->veneer_used += SVC_VENEER_SIZE;
    ctx->patched_count++;
    return 1;
}

/* =========================================================================
 * 4. Branch-Target Hazard Verification & Candidate Patching / Recording
 * ========================================================================= */

static void svc_record_entry(svc_cache_file_t *rec, uint64_t vaddr_off, uint16_t nr) {
    if (rec == NULL || rec->hdr.magic != SVC_CACHE_MAGIC) {
        return;
    }
    if (vaddr_off > 0xffffffffULL) {
        /* Unrepresentable >4 GiB vaddr: invalidate record so we never persist
         * a misleading 0-entry cache file. */
        rec->hdr.magic = 0U;
        return;
    }
    if (rec->hdr.count >= SVC_CACHE_MAX_ENT) {
        return;
    }
    uint32_t off32 = (uint32_t)vaddr_off;
    for (uint32_t i = 0; i < rec->hdr.count; i++) {
        if (rec->entries[i].vaddr_off == off32) {
            return;
        }
    }
    uint32_t idx = rec->hdr.count++;
    rec->entries[idx].vaddr_off = off32;
    rec->entries[idx].nr        = nr;
    rec->entries[idx]._pad      = 0U;
}

static int svc_filter_and_patch_batch(svc_patch_ctx_t *ctx,
                                      uint32_t *code, size_t n_insns,
                                      uint64_t sec_vaddr,
                                      svc_cand_t *cands, size_t n_cands,
                                      svc_cache_file_t *rec) {
    if (n_cands == 0U) {
        return 0;
    }

    uint32_t min_mov = cands[0].mov_idx;
    uint32_t max_svc = cands[0].svc_idx;
    for (size_t k = 1U; k < n_cands; k++) {
        if (cands[k].mov_idx < min_mov) {
            min_mov = cands[k].mov_idx;
        }
        if (cands[k].svc_idx > max_svc) {
            max_svc = cands[k].svc_idx;
        }
    }

    /* Scan all direct PC-relative branches in [sec_base, sec_end) and reject
     * any candidate whose (mov_idx, svc_idx] interval is a branch target. */
    for (size_t j = 0; j < n_insns; j++) {
        uint32_t insn = code[j];
        int64_t  imm  = 0;

        if ((insn & 0x7c000000U) == 0x14000000U) {
            imm = svc_sign_ext(insn, 26U);
        } else if ((insn & 0xff000000U) == 0x54000000U) {
            imm = svc_sign_ext(insn >> 5, 19U);
        } else if ((insn & 0x7e000000U) == 0x34000000U) {
            imm = svc_sign_ext(insn >> 5, 19U);
        } else if ((insn & 0x7e000000U) == 0x36000000U) {
            imm = svc_sign_ext(insn >> 5, 14U);
        } else {
            continue;
        }

        int64_t target = (int64_t)j + imm;
        if (target > (int64_t)min_mov && target <= (int64_t)max_svc) {
            uint32_t t = (uint32_t)target;
            for (size_t k = 0; k < n_cands; k++) {
                if (cands[k].svc_idx != 0U &&
                    cands[k].mov_idx < t && t <= cands[k].svc_idx) {
                    cands[k].svc_idx = 0U;
                }
            }
        }
    }

    int patched = 0;
    uintptr_t sec_base = (uintptr_t)code;

    for (size_t k = 0; k < n_cands; k++) {
        if (cands[k].svc_idx == 0U) {
            continue;
        }

        uint64_t site_vaddr = sec_vaddr + ((uint64_t)cands[k].svc_idx * 4ULL);
        if (rec != NULL) {
            svc_record_entry(rec, site_vaddr, cands[k].nr);
        }

        if (!svc_is_whitelisted_nr((uint32_t)cands[k].nr)) {
            continue;
        }

        uintptr_t svc_addr = sec_base + ((uintptr_t)cands[k].svc_idx * 4U);
        if (svc_emit_site_veneer(ctx, svc_addr)) {
            patched++;
        }
    }

    return patched;
}

/* =========================================================================
 * 5. Persistent Per-File Offset Cache (g_state.cfg.shm_dir)
 * ========================================================================= */

static int svc_cache_build_path(char *out, size_t out_sz, uint64_t ino, int64_t fsize) {
    if (out == NULL || out_sz == 0U || g_state.cfg.shm_dir[0] != '/' || fsize < 0) {
        return -1;
    }

    size_t dlen = u_strlen(g_state.cfg.shm_dir);
    while (dlen > 1U && g_state.cfg.shm_dir[dlen - 1U] == '/') {
        dlen--;
    }

    char ino_s[24];
    char sz_s[24];
    u_fmt_u64(ino, ino_s, sizeof(ino_s));
    u_fmt_u64((uint64_t)fsize, sz_s, sizeof(sz_s));

    size_t ilen = u_strlen(ino_s);
    size_t slen = u_strlen(sz_s);
    /* "<dir>/.svcpatch_<ino>_<size>.bin\0" */
    size_t need = dlen + 11U + ilen + 1U + slen + 4U + 1U;
    if (need > out_sz) {
        return -1;
    }

    size_t pos = 0U;
    u_memcpy(out + pos, g_state.cfg.shm_dir, dlen);
    pos += dlen;
    u_memcpy(out + pos, "/.svcpatch_", 11U);
    pos += 11U;
    u_memcpy(out + pos, ino_s, ilen);
    pos += ilen;
    out[pos++] = '_';
    u_memcpy(out + pos, sz_s, slen);
    pos += slen;
    u_memcpy(out + pos, ".bin", 5U);
    return 0;
}

static int svc_cache_build_tmp_path(char *out, size_t out_sz) {
    if (out == NULL || out_sz == 0U || g_state.cfg.shm_dir[0] != '/') {
        return -1;
    }

    size_t dlen = u_strlen(g_state.cfg.shm_dir);
    while (dlen > 1U && g_state.cfg.shm_dir[dlen - 1U] == '/') {
        dlen--;
    }

    uint32_t pid = u_host_pid();
    uint32_t seq = u_atomic_add32_acqrel(&s_cache_tmp_seq, 1U) + 1U;

    char pid_s[16];
    char seq_s[16];
    u_fmt_uint(pid, pid_s, sizeof(pid_s));
    u_fmt_uint(seq, seq_s, sizeof(seq_s));

    size_t plen = u_strlen(pid_s);
    size_t qlen = u_strlen(seq_s);
    /* "<dir>/.svcpatch_tmp_<pid>_<seq>\0" */
    size_t need = dlen + 15U + plen + 1U + qlen + 1U;
    if (need > out_sz) {
        return -1;
    }

    size_t pos = 0U;
    u_memcpy(out + pos, g_state.cfg.shm_dir, dlen);
    pos += dlen;
    u_memcpy(out + pos, "/.svcpatch_tmp_", 15U);
    pos += 15U;
    u_memcpy(out + pos, pid_s, plen);
    pos += plen;
    out[pos++] = '_';
    u_memcpy(out + pos, seq_s, qlen + 1U);
    return 0;
}

static int svc_write_full(int fd, const void *buf, size_t len) {
    const unsigned char *p = (const unsigned char *)buf;
    size_t done = 0U;

    while (done < len) {
        long r = raw_syscall(U_NR_write, fd, (long)(uintptr_t)(p + done),
                             (long)(len - done), 0, 0, 0);
        if (r > 0) {
            done += (size_t)r;
        } else if (r == -U_EINTR) {
            continue;
        } else {
            return -1;
        }
    }
    return 0;
}

void svc_patch_cache_init_record(void *record_buf_4k) {
    if (record_buf_4k == NULL) {
        return;
    }
    svc_cache_file_t *cf = (svc_cache_file_t *)record_buf_4k;
    u_memset(&cf->hdr, 0, sizeof(cf->hdr));
    cf->hdr.magic = SVC_CACHE_MAGIC;
    cf->hdr.count = 0U;
}

int svc_patch_cache_load(int fd, void *buf_4k) {
    if (fd < 0 || buf_4k == NULL || g_state.cfg.shm_dir[0] != '/') {
        return 0;
    }

    struct u_stat st;
    if (svc_is_sys_err(raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)&st, 0, 0, 0, 0))) {
        return 0;
    }
    if (st.st_size < 0) {
        return 0;
    }

    char path[256];
    if (svc_cache_build_path(path, sizeof(path), st.st_ino, st.st_size) != 0) {
        return 0;
    }

    long cfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)path,
                           U_O_RDONLY | U_O_CLOEXEC | U_O_NOFOLLOW, 0, 0, 0);
    if (svc_is_sys_err(cfd)) {
        return 0;
    }

    unsigned char *dst = (unsigned char *)buf_4k;
    size_t got = 0U;
    int read_err = 0;

    while (got < 4096U) {
        long r = raw_syscall(U_NR_read, cfd, (long)(uintptr_t)(dst + got),
                             (long)(4096U - got), 0, 0, 0);
        if (r > 0) {
            got += (size_t)r;
        } else if (r == 0) {
            break;
        } else if (r == -U_EINTR) {
            continue;
        } else {
            read_err = 1;
            break;
        }
    }
    raw_syscall(U_NR_close, cfd, 0, 0, 0, 0, 0);

    if (read_err || got < sizeof(svc_cache_hdr_t)) {
        return 0;
    }

    const svc_cache_file_t *cf = (const svc_cache_file_t *)buf_4k;
    if (cf->hdr.magic != SVC_CACHE_MAGIC || cf->hdr.count > SVC_CACHE_MAX_ENT) {
        return 0;
    }

    size_t expected_sz = offsetof(svc_cache_file_t, entries) +
                         (size_t)cf->hdr.count * sizeof(svc_cache_ent_t);
    if (got != expected_sz) {
        return 0;
    }

    if (cf->hdr.st_dev        != st.st_dev ||
        cf->hdr.st_ino        != st.st_ino ||
        cf->hdr.st_size       != st.st_size ||
        cf->hdr.st_mtime      != st.st_mtime ||
        cf->hdr.st_mtime_nsec != st.st_mtime_nsec) {
        return 0;
    }

    return (cf->hdr.count > 0U) ? 1 : 2;
}

int svc_patch_apply_cached(svc_patch_ctx_t *ctx, const void *buf_4k,
                           uintptr_t map_base, size_t map_len, uint64_t map_vaddr) {
    if (ctx == NULL || buf_4k == NULL || ctx->veneer_base == NULL ||
        ctx->veneer_used < 8U || ctx->veneer_size < SVC_VENEER_MIN_BUF ||
        map_base == 0U || map_len < 4U) {
        return 0;
    }

    const svc_cache_file_t *cf = (const svc_cache_file_t *)buf_4k;
    if (cf->hdr.magic != SVC_CACHE_MAGIC || cf->hdr.count > SVC_CACHE_MAX_ENT) {
        return -1;
    }

    uint64_t map_vend = (map_vaddr <= UINT64_MAX - (uint64_t)map_len)
                        ? (map_vaddr + (uint64_t)map_len)
                        : UINT64_MAX;

    /* Pass 1: verify every in-range whitelisted entry points at an intact svc #0
     * before modifying any bytes, so a stale/corrupt cache leaves memory clean. */
    for (uint32_t i = 0; i < cf->hdr.count; i++) {
        uint64_t voff = (uint64_t)cf->entries[i].vaddr_off;
        uint32_t nr   = (uint32_t)cf->entries[i].nr;
        if (!svc_is_whitelisted_nr(nr) ||
            voff < map_vaddr || voff > UINT64_MAX - 4ULL || voff + 4ULL > map_vend) {
            continue;
        }
        uintptr_t svc_addr = map_base + (uintptr_t)(voff - map_vaddr);
        if ((svc_addr & 3U) != 0U || *(const uint32_t *)svc_addr != SVC_INSN) {
            return -1;
        }
    }

    /* Pass 2: emit 24-byte BTI-guarded veneers and patch each verified site. */
    int patched = 0;
    for (uint32_t i = 0; i < cf->hdr.count; i++) {
        if (ctx->veneer_used + SVC_VENEER_SIZE > ctx->veneer_size) {
            break;
        }
        uint64_t voff = (uint64_t)cf->entries[i].vaddr_off;
        uint32_t nr   = (uint32_t)cf->entries[i].nr;
        if (!svc_is_whitelisted_nr(nr) ||
            voff < map_vaddr || voff > UINT64_MAX - 4ULL || voff + 4ULL > map_vend) {
            continue;
        }
        uintptr_t svc_addr = map_base + (uintptr_t)(voff - map_vaddr);
        if (*(const uint32_t *)svc_addr != SVC_INSN) {
            /* Guard against duplicate vaddr_off entries in malformed cache files. */
            continue;
        }
        if (svc_emit_site_veneer(ctx, svc_addr)) {
            patched++;
        }
    }

    return patched;
}

void svc_patch_cache_save(int fd, const void *record_buf_4k,
                          uint64_t load_off, uint64_t load_vaddr, uint64_t load_filesz) {
    if (fd < 0 || record_buf_4k == NULL || g_state.cfg.shm_dir[0] != '/') {
        return;
    }

    const svc_cache_file_t *src = (const svc_cache_file_t *)record_buf_4k;
    svc_cache_hdr_t hdr;
    u_memcpy(&hdr, &src->hdr, sizeof(hdr));
    if (hdr.magic != SVC_CACHE_MAGIC || hdr.count > SVC_CACHE_MAX_ENT) {
        return;
    }

    struct u_stat st;
    if (svc_is_sys_err(raw_syscall(U_NR_fstat, fd, (long)(uintptr_t)&st, 0, 0, 0, 0))) {
        return;
    }
    if (st.st_size < 0) {
        return;
    }

    char dst_path[256];
    char tmp_path[256];
    if (svc_cache_build_path(dst_path, sizeof(dst_path), st.st_ino, st.st_size) != 0 ||
        svc_cache_build_tmp_path(tmp_path, sizeof(tmp_path)) != 0) {
        return;
    }

    hdr.st_dev        = st.st_dev;
    hdr.st_ino        = st.st_ino;
    hdr.st_size       = st.st_size;
    hdr.st_mtime      = st.st_mtime;
    hdr.st_mtime_nsec = st.st_mtime_nsec;
    hdr.load_off      = load_off;
    hdr.load_vaddr    = load_vaddr;
    hdr.load_filesz   = load_filesz;

    long tfd = raw_syscall(U_NR_openat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                           U_O_WRONLY | U_O_CREAT | U_O_EXCL | U_O_CLOEXEC,
                           0600, 0, 0);
    if (svc_is_sys_err(tfd)) {
        return;
    }

    int ok = 1;
    if (svc_write_full((int)tfd, &hdr, sizeof(hdr)) != 0) {
        ok = 0;
    }
    if (ok && hdr.count > 0U) {
        size_t ent_bytes = (size_t)hdr.count * sizeof(svc_cache_ent_t);
        if (svc_write_full((int)tfd, src->entries, ent_bytes) != 0) {
            ok = 0;
        }
    }
    long cr = raw_syscall(U_NR_close, tfd, 0, 0, 0, 0, 0);
    if (svc_is_sys_err(cr) && cr != -U_EINTR) {
        ok = 0;
    }

    if (ok) {
        long rr = raw_syscall(U_NR_renameat, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                              U_AT_FDCWD, (long)(uintptr_t)dst_path, 0, 0);
        if (rr == -U_ENOSYS) {
            rr = raw_syscall(U_NR_renameat2, U_AT_FDCWD, (long)(uintptr_t)tmp_path,
                             U_AT_FDCWD, (long)(uintptr_t)dst_path, 0, 0);
        }
        if (!svc_is_sys_err(rr)) {
            return;
        }
    }

    raw_syscall(U_NR_unlinkat, U_AT_FDCWD, (long)(uintptr_t)tmp_path, 0, 0, 0, 0);
}

/* =========================================================================
 * 6. Patch Context Lifecycle
 * ========================================================================= */

void svc_patch_ctx_init(svc_patch_ctx_t *ctx, void *veneer_base, size_t veneer_size) {
    if (ctx == NULL) {
        return;
    }
    u_memset(ctx, 0, sizeof(*ctx));
    ctx->veneer_base = veneer_base;
    ctx->veneer_size = veneer_size;
    if (veneer_base != NULL && veneer_size >= SVC_VENEER_MIN_BUF) {
        uint64_t bridge_addr = (uint64_t)(uintptr_t)&svc_fast_bridge;
        *(uint64_t *)veneer_base = bridge_addr;
        ctx->veneer_used = 8U;
    }
}

int svc_patch_elf_range_record(svc_patch_ctx_t *ctx, uintptr_t map_base,
                               size_t map_len, uint64_t map_vaddr,
                               void *record_buf_4k) {
    if (ctx == NULL || map_base == 0U || map_len < 8U || ctx->n_ranges == 0U) {
        return 0;
    }
    if (record_buf_4k == NULL &&
        (ctx->veneer_base == NULL || ctx->veneer_used < 8U ||
         ctx->veneer_size < SVC_VENEER_MIN_BUF)) {
        return 0;
    }

    svc_cache_file_t *rec = (svc_cache_file_t *)record_buf_4k;
    if (rec != NULL && rec->hdr.magic != SVC_CACHE_MAGIC) {
        rec = NULL;
    }

    uint32_t nranges = ctx->n_ranges;
    if (nranges > SVC_MAX_EXEC_RANGES) {
        nranges = SVC_MAX_EXEC_RANGES;
    }

    uint64_t map_vend = (map_vaddr <= UINT64_MAX - (uint64_t)map_len)
                        ? (map_vaddr + (uint64_t)map_len)
                        : UINT64_MAX;

    svc_cand_t cands[SVC_CAND_BATCH];
    int total_patched = 0;

    for (uint32_t r = 0; r < nranges; r++) {
        int veneer_full = (ctx->veneer_base == NULL || ctx->veneer_used < 8U ||
                           ctx->veneer_used + SVC_VENEER_SIZE > ctx->veneer_size);
        int rec_full    = (rec == NULL || rec->hdr.magic != SVC_CACHE_MAGIC ||
                           rec->hdr.count >= SVC_CACHE_MAX_ENT);
        if (veneer_full && rec_full) {
            break;
        }

        uint64_t r_start = ctx->ranges[r].vaddr_start;
        uint64_t r_end   = ctx->ranges[r].vaddr_end;
        if (r_end <= r_start) {
            continue;
        }

        uint64_t clip_start = (r_start > map_vaddr) ? r_start : map_vaddr;
        uint64_t clip_end   = (r_end   < map_vend)  ? r_end   : map_vend;
        if (clip_end <= clip_start) {
            continue;
        }

        uintptr_t sec_base = map_base + (uintptr_t)(clip_start - map_vaddr);
        uintptr_t sec_end  = map_base + (uintptr_t)(clip_end   - map_vaddr);
        sec_base = (sec_base + 3U) & ~(uintptr_t)3U;
        sec_end  = sec_end & ~(uintptr_t)3U;
        if (sec_end <= sec_base || (sec_end - sec_base) < 8U) {
            continue;
        }

        uint64_t sec_vaddr = map_vaddr + (uint64_t)(sec_base - map_base);
        size_t n_insns = (size_t)((sec_end - sec_base) / 4U);
        if (n_insns > 0x3fffffffU) {
            n_insns = 0x3fffffffU;
        }

        uint32_t *code    = (uint32_t *)sec_base;
        size_t    n_cands = 0U;

        for (size_t i = 1U; i < n_insns; i++) {
            if (code[i] != SVC_INSN) {
                continue;
            }

            size_t max_d = (i < 6U) ? i : 6U;
            for (size_t d = 1U; d <= max_d; d++) {
                uint32_t prev = code[i - d];
                if (is_control_flow(prev)) {
                    break;
                }

                uint32_t nr = 0U;
                if (decode_movz_x8_imm16(prev, &nr)) {
                    int want = (rec != NULL) ? svc_is_cacheable_nr(nr)
                                             : svc_is_whitelisted_nr(nr);
                    if (want) {
                        cands[n_cands].mov_idx = (uint32_t)(i - d);
                        cands[n_cands].svc_idx = (uint32_t)i;
                        cands[n_cands].nr      = (uint16_t)nr;
                        cands[n_cands]._pad    = 0U;
                        n_cands++;
                        if (n_cands == SVC_CAND_BATCH) {
                            total_patched += svc_filter_and_patch_batch(
                                ctx, code, n_insns, sec_vaddr, cands, n_cands, rec);
                            n_cands = 0U;
                        }
                    }
                    break;
                }

                if (writes_reg8(prev)) {
                    break;
                }
            }

            veneer_full = (ctx->veneer_base == NULL || ctx->veneer_used < 8U ||
                           ctx->veneer_used + SVC_VENEER_SIZE > ctx->veneer_size);
            rec_full    = (rec == NULL || rec->hdr.magic != SVC_CACHE_MAGIC ||
                           rec->hdr.count >= SVC_CACHE_MAX_ENT);
            if (veneer_full && rec_full) {
                break;
            }
        }

        if (n_cands > 0U) {
            total_patched += svc_filter_and_patch_batch(
                ctx, code, n_insns, sec_vaddr, cands, n_cands, rec);
        }
    }

    return total_patched;
}

int svc_patch_elf_range(svc_patch_ctx_t *ctx, uintptr_t map_base,
                        size_t map_len, uint64_t map_vaddr) {
    return svc_patch_elf_range_record(ctx, map_base, map_len, map_vaddr, NULL);
}

int svc_patch_ctx_finalize(svc_patch_ctx_t *ctx) {
    if (ctx == NULL || ctx->veneer_base == NULL) {
        return 0;
    }

    if (ctx->patched_count == 0U) {
        raw_syscall(U_NR_munmap, (long)(uintptr_t)ctx->veneer_base,
                    (long)ctx->veneer_size, 0, 0, 0, 0);
        ctx->veneer_base = NULL;
        ctx->veneer_size = 0U;
        ctx->veneer_used = 0U;
        return 0;
    }

    long mr = raw_syscall(U_NR_mprotect, (long)(uintptr_t)ctx->veneer_base,
                          (long)ctx->veneer_size,
                          U_PROT_READ | U_PROT_EXEC, 0, 0, 0);
    if (svc_is_sys_err(mr)) {
        /* Revert every patched svc #0 site by decoding b (svc_addr + 4) at veneer + 20. */
        for (size_t off = 8U; off + SVC_VENEER_SIZE <= ctx->veneer_used; off += SVC_VENEER_SIZE) {
            uintptr_t svc_addr = 0U;
            if (svc_decode_veneer_site(ctx->veneer_base, off, &svc_addr)) {
                *(uint32_t *)svc_addr = SVC_INSN;
            }
        }
        raw_syscall(U_NR_munmap, (long)(uintptr_t)ctx->veneer_base,
                    (long)ctx->veneer_size, 0, 0, 0, 0);
        ctx->veneer_base   = NULL;
        ctx->veneer_size   = 0U;
        ctx->veneer_used   = 0U;
        ctx->patched_count = 0U;
        return (int)mr;
    }

    svc_sync_icache(ctx->veneer_base, ctx->veneer_used);
    return 0;
}

/* =========================================================================
 * 7. Nearby Veneer Page Allocator (±120 MiB)
 * ========================================================================= */

static int svc_addr_in_veneer_range(uintptr_t cand, size_t ps,
                                    uintptr_t target_start, uintptr_t target_end) {
    if (cand < 0x10000U || (cand & ((uintptr_t)ps - 1U)) != 0U) {
        return 0;
    }
    if (cand > UINTPTR_MAX - ps) {
        return 0;
    }
    uintptr_t cand_end = cand + ps;

    /* Avoid uProot's own high VA band [0x6e00000000, 0x7000000000). */
    if (cand < (uintptr_t)SVC_SELF_VA_END && cand_end > (uintptr_t)SVC_SELF_VA_START) {
        return 0;
    }

    uint64_t d_start = (cand >= target_start) ? (uint64_t)(cand - target_start)
                                              : (uint64_t)(target_start - cand);
    uint64_t d_end   = (cand >= target_end)   ? (uint64_t)(cand - target_end)
                                              : (uint64_t)(target_end - cand);
    if (d_start > SVC_MAX_VENEER_DIST || d_end > SVC_MAX_VENEER_DIST) {
        return 0;
    }

    uint64_t de_start = (cand_end >= target_start) ? (uint64_t)(cand_end - target_start)
                                                   : (uint64_t)(target_start - cand_end);
    uint64_t de_end   = (cand_end >= target_end)   ? (uint64_t)(cand_end - target_end)
                                                   : (uint64_t)(target_end - cand_end);
    if (de_start > SVC_MAX_VENEER_DIST || de_end > SVC_MAX_VENEER_DIST) {
        return 0;
    }
    return 1;
}

static void *svc_try_map_veneer_at(uintptr_t cand, size_t ps,
                                   uintptr_t target_start, uintptr_t target_end,
                                   int *no_noreplace) {
    if (!svc_addr_in_veneer_range(cand, ps, target_start, target_end)) {
        return NULL;
    }

    if (!*no_noreplace) {
        long r = raw_syscall(U_NR_mmap, (long)cand, (long)ps,
                             U_PROT_READ | U_PROT_WRITE,
                             U_MAP_PRIVATE | U_MAP_ANONYMOUS | U_MAP_FIXED_NOREPLACE,
                             -1, 0);
        if (!svc_is_sys_err(r)) {
            return (void *)(uintptr_t)r;
        }
        if (r != -U_EINVAL && r != -U_EOPNOTSUPP) {
            return NULL;
        }
        *no_noreplace = 1;
    }

    /* Kernel < 4.17 fallback: hint-only mapping with strict ±120 MiB check. */
    long hr = raw_syscall(U_NR_mmap, (long)cand, (long)ps,
                          U_PROT_READ | U_PROT_WRITE,
                          U_MAP_PRIVATE | U_MAP_ANONYMOUS, -1, 0);
    if (!svc_is_sys_err(hr)) {
        uintptr_t got = (uintptr_t)hr;
        if (svc_addr_in_veneer_range(got, ps, target_start, target_end)) {
            return (void *)got;
        }
        raw_syscall(U_NR_munmap, hr, (long)ps, 0, 0, 0, 0);
    }
    return NULL;
}

void *svc_alloc_nearby_veneer(uintptr_t target_start, uintptr_t target_end, size_t page_size) {
    size_t ps = page_size ? page_size : svc_get_page_size();
    if (ps < 4096U || (ps & (ps - 1U)) != 0U) {
        ps = 4096U;
    }
    if (target_end < target_start) {
        return NULL;
    }
    if (target_end == target_start) {
        if (target_start > UINTPTR_MAX - ps) {
            return NULL;
        }
        target_end = target_start + ps;
    }

    uintptr_t base_lo = target_start & ~((uintptr_t)ps - 1U);
    uintptr_t base_hi = (target_end <= UINTPTR_MAX - (ps - 1U))
                        ? ((target_end + (uintptr_t)ps - 1U) & ~((uintptr_t)ps - 1U))
                        : 0U;

    static const size_t steps[12] = {
        1U,
        2U,
        4U,
        64U * 1024U,
        256U * 1024U,
        1U * 1024U * 1024U,
        4U * 1024U * 1024U,
        16U * 1024U * 1024U,
        32U * 1024U * 1024U,
        64U * 1024U * 1024U,
        96U * 1024U * 1024U,
        112U * 1024U * 1024U
    };

    int no_noreplace = 0;

    /* First probe immediately after target_end (distance 0 from base_hi). */
    if (base_hi != 0U) {
        void *v = svc_try_map_veneer_at(base_hi, ps, target_start, target_end, &no_noreplace);
        if (v != NULL) {
            return v;
        }
    }

    for (size_t i = 0; i < 12U; i++) {
        size_t off = (i < 3U) ? (steps[i] * ps)
                              : ((steps[i] + ps - 1U) & ~(ps - 1U));

        if (base_lo > off) {
            void *v = svc_try_map_veneer_at(base_lo - off, ps,
                                            target_start, target_end, &no_noreplace);
            if (v != NULL) {
                return v;
            }
        }

        if (base_hi != 0U && base_hi <= UINTPTR_MAX - off) {
            void *v = svc_try_map_veneer_at(base_hi + off, ps,
                                            target_start, target_end, &no_noreplace);
            if (v != NULL) {
                return v;
            }
        }
    }

    return NULL;
}

/* =========================================================================
 * 8. Dynamic Shared Library mmap(PROT_EXEC) Patcher (libc / ld.so)
 * ========================================================================= */

static int svc_pread_full(int fd, void *buf, size_t len, uint64_t off) {
    unsigned char *p = (unsigned char *)buf;
    size_t done = 0U;

    while (done < len) {
        long r = raw_syscall(U_NR_pread64, fd, (long)(uintptr_t)(p + done),
                             (long)(len - done), (long)(off + done), 0, 0);
        if (r > 0) {
            done += (size_t)r;
        } else if (r == -U_EINTR) {
            continue;
        } else {
            return -1;
        }
    }
    return 0;
}

static size_t svc_pread_some(int fd, void *buf, size_t len, uint64_t off) {
    unsigned char *p = (unsigned char *)buf;
    size_t done = 0U;

    while (done < len) {
        long r = raw_syscall(U_NR_pread64, fd, (long)(uintptr_t)(p + done),
                             (long)(len - done), (long)(off + done), 0, 0);
        if (r > 0) {
            done += (size_t)r;
        } else if (r == -U_EINTR) {
            continue;
        } else {
            break;
        }
    }
    return done;
}

static int svc_note_is_go(int fd, uint64_t note_off, uint64_t note_sz, unsigned char *buf) {
    if (note_sz < sizeof(svc_elf64_nhdr_t)) {
        return 0;
    }
    size_t to_read = (note_sz > SVC_MAX_NOTE_READ) ? SVC_MAX_NOTE_READ : (size_t)note_sz;
    if (note_off > UINT64_MAX - (uint64_t)to_read) {
        return 0;
    }
    size_t got = svc_pread_some(fd, buf, to_read, note_off);
    size_t pos = 0U;

    while (pos + sizeof(svc_elf64_nhdr_t) <= got) {
        svc_elf64_nhdr_t nh;
        u_memcpy(&nh, buf + pos, sizeof(nh));
        pos += sizeof(nh);

        if (nh.n_namesz > got - pos) {
            break;
        }
        if (nh.n_namesz >= 3U && nh.n_namesz <= 8U &&
            buf[pos] == 'G' && buf[pos + 1U] == 'o' && buf[pos + 2U] == '\0') {
            return 1;
        }

        size_t name_step = ((size_t)nh.n_namesz + 3U) & ~(size_t)3U;
        if (name_step > got - pos) {
            break;
        }
        pos += name_step;

        if (nh.n_descsz > got - pos) {
            break;
        }
        size_t desc_step = ((size_t)nh.n_descsz + 3U) & ~(size_t)3U;
        if (desc_step > got - pos) {
            break;
        }
        pos += desc_step;
    }

    return 0;
}

long svc_patch_mmap_exec(long addr, size_t len, long prot, long flags, int fd, uint64_t off) {
    size_t ps = svc_get_page_size();

    /* Fast gate: skip ineligible mmaps, opt-out flag, Go guests, or capped veneers. */
    if (fd < 0 || len == 0U ||
        (off & ((uint64_t)ps - 1ULL)) != 0ULL ||
        (prot & U_PROT_EXEC) == 0 || (prot & U_PROT_WRITE) != 0 ||
        (flags & (U_MAP_SHARED | U_MAP_ANONYMOUS)) != 0 ||
        (flags & U_MAP_PRIVATE) == 0 ||
        (g_state.cfg.flags & ULEXEC_FLAG_NO_FAST_SVC) != 0U ||
        g_state.is_go_guest != 0 ||
        u_atomic_load32_acq(&g_inner_bpf_count) != 0U ||
        u_atomic_load32_acq(&s_dyn_veneers) >= SVC_MAX_DYN_VENEERS) {
        return raw_syscall(U_NR_mmap, addr, (long)len, prot, flags, fd, (long)off);
    }

    /* Resolve host path of fd without acquiring a scratch slot. */
    char fdlink[32];
    u_memcpy(fdlink, "/proc/self/fd/", 14U);
    u_fmt_uint((uint32_t)fd, fdlink + 14U, sizeof(fdlink) - 14U);

    char fpath[256];
    long rlen = raw_syscall(U_NR_readlinkat, U_AT_FDCWD,
                            (long)(uintptr_t)fdlink,
                            (long)(uintptr_t)fpath,
                            (long)(sizeof(fpath) - 1U), 0, 0);
    if (rlen <= 0) {
        return raw_syscall(U_NR_mmap, addr, (long)len, prot, flags, fd, (long)off);
    }
    if ((size_t)rlen >= sizeof(fpath)) {
        rlen = (long)(sizeof(fpath) - 1U);
    }
    fpath[rlen] = '\0';

    const char *base = fpath;
    for (long i = 0; i < rlen; i++) {
        if (fpath[i] == '/') {
            base = fpath + i + 1;
        }
    }

    /* Fast-exit for non-libc/ld shared libraries. */
    if (u_strncmp(base, "libc.so", 7U) != 0 &&
        u_strncmp(base, "libc-", 5U) != 0 &&
        u_strncmp(base, "ld-", 3U) != 0) {
        return raw_syscall(U_NR_mmap, addr, (long)len, prot, flags, fd, (long)off);
    }

    ulexec_scratch_t *sc = ulexec_acquire_scratch();
    if (sc == NULL) {
        return raw_syscall(U_NR_mmap, addr, (long)len, prot, flags, fd, (long)off);
    }

    svc_patch_ctx_t pctx;

    /* Fast-path: check persistent per-file offset cache in sc->path_c. */
    int chit = svc_patch_cache_load(fd, sc->path_c);
    if (chit == 2) {
        /* Valid cache hit with 0 sites: skip all ELF pread64s and RW mmap! */
        goto passthrough;
    }

    if (chit == 1) {
        const svc_cache_file_t *cf = (const svc_cache_file_t *)(const void *)sc->path_c;
        if (cf->hdr.load_filesz > 0ULL &&
            cf->hdr.load_off   <= UINT64_MAX - cf->hdr.load_filesz &&
            cf->hdr.load_vaddr <= UINT64_MAX - cf->hdr.load_filesz &&
            (cf->hdr.load_vaddr & ((uint64_t)ps - 1ULL)) ==
                (cf->hdr.load_off & ((uint64_t)ps - 1ULL))) {
            uint64_t seg_off_lo = cf->hdr.load_off & ~((uint64_t)ps - 1ULL);
            uint64_t seg_off_hi = cf->hdr.load_off + cf->hdr.load_filesz;

            if (off >= seg_off_lo && off < seg_off_hi) {
                int      valid_mv  = 1;
                uint64_t map_vaddr = 0ULL;
                if (off >= cf->hdr.load_off) {
                    map_vaddr = cf->hdr.load_vaddr + (off - cf->hdr.load_off);
                } else {
                    uint64_t lead = cf->hdr.load_off - off;
                    if (cf->hdr.load_vaddr < lead) {
                        valid_mv = 0;
                    } else {
                        map_vaddr = cf->hdr.load_vaddr - lead;
                    }
                }

                if (valid_mv) {
                    uint64_t avail     = seg_off_hi - off;
                    size_t   patch_len = ((uint64_t)len < avail) ? len : (size_t)avail;
                    if (patch_len >= 8U) {
                        uint64_t map_vend = (map_vaddr <= UINT64_MAX - (uint64_t)patch_len)
                                            ? (map_vaddr + (uint64_t)patch_len)
                                            : UINT64_MAX;
                        int has_any = 0;
                        for (uint32_t i = 0; i < cf->hdr.count; i++) {
                            uint64_t voff = (uint64_t)cf->entries[i].vaddr_off;
                            if (voff >= map_vaddr && voff <= UINT64_MAX - 4ULL &&
                                voff + 4ULL <= map_vend &&
                                svc_is_whitelisted_nr(cf->entries[i].nr)) {
                                has_any = 1;
                                break;
                            }
                        }
                        if (!has_any) {
                            goto passthrough;
                        }

                        /* ZERO ELF pread64s: map RW, apply cached sites, restore RX. */
                        long mr = raw_syscall(U_NR_mmap, addr, (long)len,
                                              U_PROT_READ | U_PROT_WRITE, flags, fd, (long)off);
                        if (svc_is_sys_err(mr)) {
                            ulexec_release_scratch(sc);
                            return mr;
                        }

                        uintptr_t map_base   = (uintptr_t)mr;
                        uintptr_t target_end = (map_base <= UINTPTR_MAX - len)
                                               ? (map_base + len) : UINTPTR_MAX;

                        u_memset(&pctx, 0, sizeof(pctx));

                        int applied = 0;
                        void *veneer = svc_alloc_nearby_veneer(map_base, target_end, ps);
                        if (veneer != NULL) {
                            svc_patch_ctx_init(&pctx, veneer, ps);
                            applied = svc_patch_apply_cached(&pctx, sc->path_c,
                                                             map_base, patch_len, map_vaddr);
                            if (applied < 0) {
                                raw_syscall(U_NR_munmap, (long)(uintptr_t)pctx.veneer_base,
                                            (long)pctx.veneer_size, 0, 0, 0, 0);
                                pctx.veneer_base   = NULL;
                                pctx.veneer_size   = 0U;
                                pctx.veneer_used   = 0U;
                                pctx.patched_count = 0U;
                            } else {
                                (void)svc_patch_ctx_finalize(&pctx);
                            }
                        }

                        /* For execute-only (--x) mmaps, flush while still RW so
                         * dc cvau / ic ivau never fault on missing PROT_READ. */
                        if ((prot & U_PROT_READ) == 0) {
                            if (pctx.patched_count > 0U) {
                                svc_sync_patched_sites(&pctx);
                            } else if (applied > 0) {
                                svc_sync_icache((void *)map_base, patch_len);
                            }
                        }

                        long mpr = raw_syscall(U_NR_mprotect, (long)map_base, (long)len,
                                               prot, 0, 0, 0);
                        if (svc_is_sys_err(mpr)) {
                            if (pctx.veneer_base != NULL) {
                                raw_syscall(U_NR_munmap, (long)(uintptr_t)pctx.veneer_base,
                                            (long)pctx.veneer_size, 0, 0, 0, 0);
                            }
                            if ((flags & U_MAP_FIXED) == 0) {
                                raw_syscall(U_NR_munmap, (long)map_base, (long)len, 0, 0, 0, 0);
                            }
                            ulexec_release_scratch(sc);
                            return raw_syscall(U_NR_mmap, addr, (long)len, prot, flags,
                                               fd, (long)off);
                        }

                        if (pctx.patched_count > 0U) {
                            if ((prot & U_PROT_READ) != 0) {
                                svc_sync_patched_sites(&pctx);
                            }
                            u_atomic_add32_acqrel(&s_dyn_veneers, 1U);
                            g_state.fast_svc_active = 1;
                        } else if (applied > 0 && (prot & U_PROT_READ) != 0) {
                            /* Veneer finalize failed & reverted sites: flush full range. */
                            svc_sync_icache((void *)map_base, patch_len);
                        }

                        ulexec_release_scratch(sc);
                        return (long)map_base;
                    }
                }
            }
        }
    }

    /* Cache miss (or segment offset mismatch): full ELF64 header/phdr/shdr parse. */
    size_t hdr_n = svc_pread_some(fd, sc->misc, sizeof(sc->misc), 0ULL);
    if (hdr_n < sizeof(svc_elf64_ehdr_t)) {
        goto passthrough;
    }

    svc_elf64_ehdr_t ehdr;
    u_memcpy(&ehdr, sc->misc, sizeof(ehdr));

    if (ehdr.e_ident[0] != 0x7f || ehdr.e_ident[1] != 'E' ||
        ehdr.e_ident[2] != 'L'  || ehdr.e_ident[3] != 'F' ||
        ehdr.e_ident[SVC_EI_CLASS]   != SVC_ELFCLASS64 ||
        ehdr.e_ident[SVC_EI_DATA]    != SVC_ELFDATA2LSB ||
        ehdr.e_ident[SVC_EI_VERSION] != SVC_EV_CURRENT ||
        ehdr.e_type      != SVC_ET_DYN ||
        ehdr.e_machine   != SVC_EM_AARCH64 ||
        ehdr.e_phentsize != sizeof(svc_elf64_phdr_t) ||
        ehdr.e_phnum == 0U || ehdr.e_phnum > SVC_MAX_PHDRS ||
        ehdr.e_shoff == 0ULL ||
        ehdr.e_shentsize != sizeof(svc_elf64_shdr_t) ||
        ehdr.e_shnum == 0U || ehdr.e_shnum > SVC_MAX_SHDRS) {
        goto passthrough;
    }

    /* Load program headers into sc->path_a. */
    size_t phdr_bytes = (size_t)ehdr.e_phnum * sizeof(svc_elf64_phdr_t);
    if (ehdr.e_phoff > UINT64_MAX - (uint64_t)phdr_bytes) {
        goto passthrough;
    }

    svc_elf64_phdr_t *phdrs = (svc_elf64_phdr_t *)(void *)sc->path_a;
    if (ehdr.e_phoff + (uint64_t)phdr_bytes <= (uint64_t)hdr_n) {
        u_memcpy(phdrs, sc->misc + (size_t)ehdr.e_phoff, phdr_bytes);
    } else if (svc_pread_full(fd, phdrs, phdr_bytes, ehdr.e_phoff) != 0) {
        goto passthrough;
    }

    int      found_load       = 0;
    uint64_t map_vaddr        = 0ULL;
    size_t   patch_len        = 0U;
    uint64_t matched_off      = 0ULL;
    uint64_t matched_vaddr_lo = 0ULL;
    uint64_t matched_vaddr_hi = 0ULL;
    uint64_t matched_filesz   = 0ULL;

    for (uint16_t i = 0; i < ehdr.e_phnum; i++) {
        const svc_elf64_phdr_t *p = &phdrs[i];

        if (p->p_type == SVC_PT_NOTE && p->p_filesz > 0ULL) {
            if (svc_note_is_go(fd, p->p_offset, p->p_filesz, (unsigned char *)sc->path_b)) {
                goto passthrough;
            }
            continue;
        }

        if (p->p_type != SVC_PT_LOAD || (p->p_flags & SVC_PF_X) == 0U || p->p_filesz == 0ULL) {
            continue;
        }
        if (p->p_filesz > p->p_memsz ||
            p->p_offset > UINT64_MAX - p->p_filesz ||
            p->p_vaddr  > UINT64_MAX - p->p_memsz) {
            continue;
        }
        if ((p->p_vaddr & ((uint64_t)ps - 1ULL)) != (p->p_offset & ((uint64_t)ps - 1ULL))) {
            continue;
        }

        uint64_t seg_off_lo = p->p_offset & ~((uint64_t)ps - 1ULL);
        uint64_t seg_off_hi = p->p_offset + p->p_filesz;

        if (!found_load && off >= seg_off_lo && off < seg_off_hi) {
            uint64_t mv = 0ULL;
            if (off >= p->p_offset) {
                mv = p->p_vaddr + (off - p->p_offset);
            } else {
                uint64_t lead = p->p_offset - off;
                if (p->p_vaddr < lead) {
                    continue;
                }
                mv = p->p_vaddr - lead;
            }
            uint64_t avail = seg_off_hi - off;
            map_vaddr        = mv;
            patch_len        = ((uint64_t)len < avail) ? len : (size_t)avail;
            matched_off      = p->p_offset;
            matched_vaddr_lo = p->p_vaddr;
            matched_vaddr_hi = p->p_vaddr + p->p_filesz;
            matched_filesz   = p->p_filesz;
            found_load       = 1;
        }
    }

    if (!found_load || patch_len < 8U) {
        goto passthrough;
    }

    /* Read bounded .shstrtab into sc->path_c for .gopclntab Go detection. */
    char  *shstr     = sc->path_c;
    size_t shstr_len = 0U;
    if (ehdr.e_shstrndx < ehdr.e_shnum) {
        uint64_t str_shoff = ehdr.e_shoff + (uint64_t)ehdr.e_shstrndx * sizeof(svc_elf64_shdr_t);
        svc_elf64_shdr_t str_sh;
        if (str_shoff >= ehdr.e_shoff &&
            svc_pread_full(fd, &str_sh, sizeof(str_sh), str_shoff) == 0 &&
            str_sh.sh_size > 0ULL) {
            size_t want = (str_sh.sh_size >= sizeof(sc->path_c))
                          ? (sizeof(sc->path_c) - 1U)
                          : (size_t)str_sh.sh_size;
            shstr_len = svc_pread_some(fd, shstr, want, str_sh.sh_offset);
            shstr[shstr_len] = '\0';
        }
    }

    /* Scan bounded section headers in 64-entry chunks inside sc->path_b. */
    svc_exec_range_t ranges[SVC_MAX_EXEC_RANGES];
    uint32_t         n_ranges = 0U;
    uint64_t         map_vend = (map_vaddr <= UINT64_MAX - (uint64_t)patch_len)
                                ? (map_vaddr + (uint64_t)patch_len)
                                : UINT64_MAX;
    uint64_t         clip_lo  = (matched_vaddr_lo > map_vaddr) ? matched_vaddr_lo : map_vaddr;
    uint64_t         clip_hi  = (matched_vaddr_hi < map_vend)  ? matched_vaddr_hi : map_vend;

    svc_elf64_shdr_t *sh_chunk = (svc_elf64_shdr_t *)(void *)sc->path_b;
    for (uint16_t si = 0; si < ehdr.e_shnum; si += SVC_SHDR_CHUNK) {
        uint16_t cnt = ehdr.e_shnum - si;
        if (cnt > SVC_SHDR_CHUNK) {
            cnt = SVC_SHDR_CHUNK;
        }
        uint64_t chunk_off = ehdr.e_shoff + (uint64_t)si * sizeof(svc_elf64_shdr_t);
        if (chunk_off < ehdr.e_shoff ||
            svc_pread_full(fd, sh_chunk, (size_t)cnt * sizeof(svc_elf64_shdr_t), chunk_off) != 0) {
            goto passthrough;
        }

        for (uint16_t k = 0; k < cnt; k++) {
            const svc_elf64_shdr_t *sh = &sh_chunk[k];

            if (shstr_len > 0U && sh->sh_name < shstr_len) {
                const char *sname = shstr + sh->sh_name;
                if (u_strcmp(sname, ".gopclntab") == 0 ||
                    u_strcmp(sname, ".go.buildinfo") == 0) {
                    goto passthrough;
                }
            }

            if (sh->sh_type != SVC_SHT_PROGBITS ||
                (sh->sh_flags & SVC_SHF_EXECINSTR) == 0ULL ||
                sh->sh_size < 8ULL ||
                sh->sh_addr > UINT64_MAX - sh->sh_size) {
                continue;
            }

            uint64_t s_lo = (sh->sh_addr > clip_lo) ? sh->sh_addr : clip_lo;
            uint64_t s_hi = (sh->sh_addr + sh->sh_size < clip_hi)
                            ? (sh->sh_addr + sh->sh_size) : clip_hi;
            if (s_hi > s_lo && (s_hi - s_lo) >= 8ULL && n_ranges < SVC_MAX_EXEC_RANGES) {
                ranges[n_ranges].vaddr_start = s_lo;
                ranges[n_ranges].vaddr_end   = s_hi;
                n_ranges++;
            }
        }
    }

    if (n_ranges == 0U) {
        goto passthrough;
    }

    /* Reuse sc->path_c (.shstrtab no longer needed) to record discovered sites. */
    void *rec_buf = NULL;
    if (chit == 0) {
        svc_patch_cache_init_record(sc->path_c);
        rec_buf = sc->path_c;
    }

    /* Strict W^X: map RW first, patch in place, transition to requested prot. */
    long mr = raw_syscall(U_NR_mmap, addr, (long)len,
                          U_PROT_READ | U_PROT_WRITE, flags, fd, (long)off);
    if (svc_is_sys_err(mr)) {
        ulexec_release_scratch(sc);
        return mr;
    }

    uintptr_t map_base   = (uintptr_t)mr;
    uintptr_t target_end = (map_base <= UINTPTR_MAX - len) ? (map_base + len) : UINTPTR_MAX;

    u_memset(&pctx, 0, sizeof(pctx));

    int patched_any = 0;
    int scanned_ok  = 0;
    void *veneer = svc_alloc_nearby_veneer(map_base, target_end, ps);
    if (veneer != NULL) {
        svc_patch_ctx_init(&pctx, veneer, ps);
        for (uint32_t r = 0; r < n_ranges; r++) {
            pctx.ranges[r].vaddr_start = ranges[r].vaddr_start;
            pctx.ranges[r].vaddr_end   = ranges[r].vaddr_end;
        }
        pctx.n_ranges = n_ranges;

        patched_any = svc_patch_elf_range_record(&pctx, map_base, patch_len, map_vaddr, rec_buf);
        scanned_ok  = 1;
        (void)svc_patch_ctx_finalize(&pctx);
    }

    /* For execute-only (--x) mmaps, flush while still RW so dc cvau / ic ivau
     * never fault on missing PROT_READ. */
    if ((prot & U_PROT_READ) == 0) {
        if (pctx.patched_count > 0U) {
            svc_sync_patched_sites(&pctx);
        } else if (patched_any > 0) {
            for (uint32_t r = 0; r < n_ranges; r++) {
                uintptr_t sb = map_base + (uintptr_t)(ranges[r].vaddr_start - map_vaddr);
                size_t    sl = (size_t)(ranges[r].vaddr_end - ranges[r].vaddr_start);
                svc_sync_icache((void *)sb, sl);
            }
        }
    }

    long mpr = raw_syscall(U_NR_mprotect, (long)map_base, (long)len, prot, 0, 0, 0);
    if (svc_is_sys_err(mpr)) {
        /* Fallback when host denies RW->RX (e.g. SELinux execmod): discard COW
         * changes and map cleanly with the original caller prot. */
        if (pctx.veneer_base != NULL) {
            raw_syscall(U_NR_munmap, (long)(uintptr_t)pctx.veneer_base,
                        (long)pctx.veneer_size, 0, 0, 0, 0);
        }
        if ((flags & U_MAP_FIXED) == 0) {
            raw_syscall(U_NR_munmap, (long)map_base, (long)len, 0, 0, 0, 0);
        }
        ulexec_release_scratch(sc);
        return raw_syscall(U_NR_mmap, addr, (long)len, prot, flags, fd, (long)off);
    }

    if (pctx.patched_count > 0U) {
        if ((prot & U_PROT_READ) != 0) {
            svc_sync_patched_sites(&pctx);
        }
        u_atomic_add32_acqrel(&s_dyn_veneers, 1U);
        g_state.fast_svc_active = 1;
    } else if (patched_any > 0 && (prot & U_PROT_READ) != 0) {
        /* Rare veneer finalize revert fallback: flush clipped exec subranges. */
        for (uint32_t r = 0; r < n_ranges; r++) {
            uintptr_t sb = map_base + (uintptr_t)(ranges[r].vaddr_start - map_vaddr);
            size_t    sl = (size_t)(ranges[r].vaddr_end - ranges[r].vaddr_start);
            svc_sync_icache((void *)sb, sl);
        }
    }

    if (scanned_ok && rec_buf != NULL) {
        svc_patch_cache_save(fd, rec_buf, matched_off, matched_vaddr_lo, matched_filesz);
    }

    ulexec_release_scratch(sc);
    return (long)map_base;

passthrough:
    ulexec_release_scratch(sc);
    return raw_syscall(U_NR_mmap, addr, (long)len, prot, flags, fd, (long)off);
}

void svc_patch_reset_execve(void) {
    u_atomic_store32_rel(&s_dyn_veneers, 0U);
}

#endif /* __aarch64__ */
