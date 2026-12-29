/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Phase 6 Tahap 4 — Optional Per-SoC Native Vulkan Bypass Prober & ELF Verifier.
 */
#define _GNU_SOURCE
#include "soc_bypass.h"
#include "uproot_gpud.h"

#include <dirent.h>
#include <elf.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

/* =========================================================================
 * 1. Kernel UAPI Definitions (Clean-room standard Linux ioctl ABI;
 *    Linux kernel UAPI headers are GPL-2.0 WITH Linux-syscall-note;
 *    optional user-installed guest Mesa Turnip/PanVK ICDs are MIT,
 *    discovered dynamically on the user's rootfs and never bundled.)
 * ========================================================================= */

/* Qualcomm KGSL (/dev/kgsl-3d0) — include/uapi/linux/msm_kgsl.h */
#define UGPU_KGSL_IOC_TYPE            0x09
#define UGPU_KGSL_PROP_DEVICE_INFO    0x00000001U

struct ugpu_kgsl_device_getproperty {
    unsigned int type;
    void        *value;
    size_t       sizebytes;
};

struct ugpu_kgsl_devinfo {
    unsigned int  device_id;
    unsigned int  chip_id;
    unsigned int  mmu_enabled;
    unsigned long gmem_gpubaseaddr;
    unsigned int  gpu_id;
    size_t        gmem_sizebytes;
};

struct ugpu_kgsl_gpumem_alloc_id {
    unsigned int  id;
    unsigned int  flags;
    size_t        size;
    size_t        mmapsize;
    unsigned long gpuaddr;
    unsigned long pad[2];
};

struct ugpu_kgsl_gpumem_free_id {
    unsigned int id;
    unsigned int pad;
};

#define UGPU_IOCTL_KGSL_DEVICE_GETPROPERTY \
    _IOWR(UGPU_KGSL_IOC_TYPE, 0x02, struct ugpu_kgsl_device_getproperty)
#define UGPU_IOCTL_KGSL_GPUMEM_ALLOC_ID \
    _IOWR(UGPU_KGSL_IOC_TYPE, 0x34, struct ugpu_kgsl_gpumem_alloc_id)
#define UGPU_IOCTL_KGSL_GPUMEM_FREE_ID \
    _IOWR(UGPU_KGSL_IOC_TYPE, 0x35, struct ugpu_kgsl_gpumem_free_id)

#if defined(__aarch64__) || defined(__x86_64__)
_Static_assert(sizeof(struct ugpu_kgsl_device_getproperty) == 24, "kgsl_device_getproperty 64-bit ABI");
_Static_assert(sizeof(struct ugpu_kgsl_devinfo) == 40, "kgsl_devinfo 64-bit ABI");
_Static_assert(sizeof(struct ugpu_kgsl_gpumem_alloc_id) == 48, "kgsl_gpumem_alloc_id 64-bit ABI");
_Static_assert(sizeof(struct ugpu_kgsl_gpumem_free_id) == 8, "kgsl_gpumem_free_id ABI");
#endif

/* ARM Mali kbase (/dev/mali0) — mali_kbase_ioctl.h */
#define UGPU_KBASE_IOCTL_TYPE         0x80

struct ugpu_kbase_version_check {
    uint16_t major;
    uint16_t minor;
};

struct ugpu_kbase_set_flags {
    uint32_t create_flags;
};

struct ugpu_kbase_get_gpuprops {
    uint64_t buffer;
    uint32_t size;
    uint32_t flags;
};

#define UGPU_KBASE_IOCTL_VERSION_CHECK \
    _IOWR(UGPU_KBASE_IOCTL_TYPE, 0, struct ugpu_kbase_version_check)
#define UGPU_KBASE_IOCTL_SET_FLAGS \
    _IOW(UGPU_KBASE_IOCTL_TYPE, 1, struct ugpu_kbase_set_flags)
#define UGPU_KBASE_IOCTL_GET_GPUPROPS \
    _IOW(UGPU_KBASE_IOCTL_TYPE, 3, struct ugpu_kbase_get_gpuprops)
#define UGPU_KBASE_IOCTL_VERSION_CHECK_CSF \
    _IOWR(UGPU_KBASE_IOCTL_TYPE, 52, struct ugpu_kbase_version_check)

/* Mali kbase GET_GPUPROPS property IDs */
#define UGPU_MALI_PROP_PRODUCT_ID          1U
#define UGPU_MALI_PROP_MINOR_REV           3U
#define UGPU_MALI_PROP_MAJOR_REV           4U
#define UGPU_MALI_PROP_L2_LOG2_CACHE_SIZE  14U
#define UGPU_MALI_PROP_L2_NUM_L2_SLICES    15U
#define UGPU_MALI_PROP_COHERENCY_GROUPS    61U
#define UGPU_MALI_PROP_COHERENCY_GROUP_0   64U

static uint32_t popcount64_u32(uint64_t v) {
    uint32_t c = 0;
    while (v) {
        v &= (v - 1ULL);
        c++;
    }
    return c;
}

/* =========================================================================
 * 2. Real Kernel Hardware Capability Probes
 * ========================================================================= */

/* Probe /dev/kgsl-3d0 DEVICE_INFO + GPUMEM_ALLOC_ID SELinux permission
 * (verified on physical Snapdragon 680 / Adreno 610 A6xx hardware). */
void ugpu_probe_kgsl(ugpu_kgsl_info_t *out) {
    memset(out, 0, sizeof(*out));
    struct stat st;
    if (stat("/dev/kgsl-3d0", &st) != 0) {
        out->open_errno = errno;
        return;
    }
    if (!S_ISCHR(st.st_mode)) {
        out->open_errno = ENODEV;
        return;
    }
    out->present = 1;

    int fd = open("/dev/kgsl-3d0", O_RDWR | O_CLOEXEC);
    if (fd < 0) {
        out->open_errno = errno;
        return;
    }
    out->open_ok = 1;

    struct ugpu_kgsl_devinfo di;
    memset(&di, 0, sizeof(di));
    struct ugpu_kgsl_device_getproperty prop;
    prop.type = UGPU_KGSL_PROP_DEVICE_INFO;
    prop.value = &di;
    prop.sizebytes = sizeof(di);

    if (ioctl(fd, UGPU_IOCTL_KGSL_DEVICE_GETPROPERTY, &prop) == 0) {
        out->devinfo_ok = 1;
        out->device_id = di.device_id;
        out->chip_id = di.chip_id;
        out->gpu_id = di.gpu_id;
        out->mmu_enabled = di.mmu_enabled;
        out->gmem_sizebytes = (uint64_t)di.gmem_sizebytes;
        /* Adreno chip_id format: 0xCCMMmmPP (CC=core gen, e.g. 6=A6xx, 7=A7xx) */
        uint32_t core = (di.chip_id >> 24) & 0xFFU;
        if (core == 0 && di.gpu_id >= 100U) {
            core = di.gpu_id / 100U;
        }
        out->adreno_core = core;
    }

    /* Probe real GPU memory allocation to catch SELinux denials on GPUMEM_ALLOC_ID */
    struct ugpu_kgsl_gpumem_alloc_id al;
    memset(&al, 0, sizeof(al));
    al.size = 4096U;
    al.flags = 0U;
    if (ioctl(fd, UGPU_IOCTL_KGSL_GPUMEM_ALLOC_ID, &al) == 0 && al.id != 0U) {
        out->alloc_ok = 1;
        struct ugpu_kgsl_gpumem_free_id fr;
        fr.id = al.id;
        fr.pad = 0U;
        (void)ioctl(fd, UGPU_IOCTL_KGSL_GPUMEM_FREE_ID, &fr);
    } else {
        out->alloc_errno = errno;
    }

    close(fd);

    /* Mesa Turnip requires Adreno A6xx+ with MMU enabled and permitted GPUMEM_ALLOC_ID */
    if (out->devinfo_ok && out->alloc_ok && out->mmu_enabled != 0U && out->adreno_core >= 6U) {
        out->turnip_hw_ok = 1;
    }
}

void ugpu_probe_mali(ugpu_mali_info_t *out) {
    memset(out, 0, sizeof(*out));
    struct stat st;
    if (stat("/dev/mali0", &st) != 0) {
        out->open_errno = errno;
        return;
    }
    if (!S_ISCHR(st.st_mode)) {
        out->open_errno = ENODEV;
        return;
    }
    out->present = 1;

    int fd = open("/dev/mali0", O_RDWR | O_CLOEXEC);
    if (fd < 0) {
        out->open_errno = errno;
        return;
    }
    out->open_ok = 1;

    struct ugpu_kbase_version_check vc = { 0, 0 };
    if (ioctl(fd, UGPU_KBASE_IOCTL_VERSION_CHECK, &vc) == 0 && vc.major > 0) {
        out->kbase_major = vc.major;
        out->kbase_minor = vc.minor;
        out->is_csf = 0;
    } else {
        vc.major = 0;
        vc.minor = 0;
        if (ioctl(fd, UGPU_KBASE_IOCTL_VERSION_CHECK_CSF, &vc) == 0 && vc.major > 0) {
            out->kbase_major = vc.major;
            out->kbase_minor = vc.minor;
            out->is_csf = 1;
        } else {
            close(fd);
            return;
        }
    }

    struct ugpu_kbase_set_flags sf = { 0U };
    if (ioctl(fd, UGPU_KBASE_IOCTL_SET_FLAGS, &sf) == 0) {
        out->set_flags_ok = 1;
    } else {
        close(fd);
        return;
    }

    struct ugpu_kbase_get_gpuprops req = { 0ULL, 0U, 0U };
    int sz = ioctl(fd, UGPU_KBASE_IOCTL_GET_GPUPROPS, &req);
    if (sz > 0 && sz <= 65536) {
        uint8_t *buf = (uint8_t *)malloc((size_t)sz);
        if (buf) {
            req.buffer = (uint64_t)(uintptr_t)buf;
            req.size = (uint32_t)sz;
            req.flags = 0U;
            if (ioctl(fd, UGPU_KBASE_IOCTL_GET_GPUPROPS, &req) >= 0) {
                out->gpuprops_ok = 1;
                uint32_t l2_log2 = 0U, l2_slices = 1U;
                uint32_t num_groups = 0U;
                uint64_t core_mask = 0ULL;
                size_t off = 0;
                while (off + 4U <= (size_t)sz) {
                    uint32_t hdr = 0;
                    memcpy(&hdr, buf + off, 4);
                    off += 4;
                    uint32_t pid = hdr >> 2;
                    uint32_t sc = hdr & 3U;
                    size_t vsz = (size_t)1U << sc;
                    if (off + vsz > (size_t)sz) break;
                    uint64_t val = 0;
                    if (sc == 0U) {
                        val = buf[off];
                    } else if (sc == 1U) {
                        uint16_t v16 = 0; memcpy(&v16, buf + off, 2); val = v16;
                    } else if (sc == 2U) {
                        uint32_t v32 = 0; memcpy(&v32, buf + off, 4); val = v32;
                    } else {
                        memcpy(&val, buf + off, 8);
                    }
                    off += vsz;

                    if (pid == UGPU_MALI_PROP_PRODUCT_ID) out->product_id = (uint32_t)val;
                    else if (pid == UGPU_MALI_PROP_MAJOR_REV) out->major_rev = (uint32_t)val;
                    else if (pid == UGPU_MALI_PROP_MINOR_REV) out->minor_rev = (uint32_t)val;
                    else if (pid == UGPU_MALI_PROP_L2_LOG2_CACHE_SIZE) l2_log2 = (uint32_t)val;
                    else if (pid == UGPU_MALI_PROP_L2_NUM_L2_SLICES) l2_slices = (uint32_t)val;
                    else if (pid == UGPU_MALI_PROP_COHERENCY_GROUPS) num_groups = (uint32_t)val;
                    else if (pid >= UGPU_MALI_PROP_COHERENCY_GROUP_0 &&
                             pid < UGPU_MALI_PROP_COHERENCY_GROUP_0 + 16U) {
                        if (num_groups == 0U || (pid - UGPU_MALI_PROP_COHERENCY_GROUP_0) < num_groups) {
                            core_mask |= val;
                        }
                    }
                }
                if (l2_log2 >= 10U && l2_log2 <= 26U && l2_slices >= 1U && l2_slices <= 32U) {
                    out->l2_bytes = (1U << l2_log2) * l2_slices;
                }
                out->shader_cores = popcount64_u32(core_mask);
                if (out->product_id >= 0x10000U) {
                    /* Valhall/5th-gen 32-bit GPU_ID: arch_major in bits 28..31 */
                    out->arch_major = (out->product_id >> 28) & 0xFU;
                } else {
                    /* Bifrost/Midgard 16-bit PRODUCT_ID: arch_major in bits 12..15 */
                    out->arch_major = (out->product_id >> 12) & 0xFU;
                }
            }
            free(buf);
        }
    }

    close(fd);

    /* PanVK requires Bifrost (v6/v7), Valhall (v9/v10), or 5th-Gen (v11+) */
    if (out->set_flags_ok && out->gpuprops_ok && out->arch_major >= 6U) {
        out->panvk_hw_ok = 1;
    }
}

void ugpu_probe_aux_nodes(ugpu_aux_nodes_t *out) {
    memset(out, 0, sizeof(*out));
    int fd = open("/dev/dma_heap/system", O_RDONLY | O_CLOEXEC);
    if (fd >= 0) { out->dma_heap_system_ok = 1; close(fd); }
    fd = open("/dev/dri/card0", O_RDWR | O_CLOEXEC);
    if (fd >= 0) { out->dri_card0_ok = 1; close(fd); }
    fd = open("/dev/dri/renderD128", O_RDWR | O_CLOEXEC);
    if (fd >= 0) { out->dri_render128_ok = 1; close(fd); }
}

static const char *mali_arch_name(uint32_t arch) {
    if (arch == 6U || arch == 7U) return "Bifrost";
    if (arch == 9U || arch == 10U) return "Valhall";
    if (arch >= 11U) return "5th-Gen";
    if (arch > 0U) return "Midgard";
    return "Unknown";
}

/* =========================================================================
 * 3. Strict ELF64/32 + Guest Libc + Vulkan ICD Export + KMD Marker Verifier
 * ========================================================================= */

static void set_reason(char *buf, size_t sz, const char *msg) {
    if (buf && sz > 0) snprintf(buf, sz, "%s", msg);
}

static uint16_t expected_elf_machine(void) {
#if defined(__aarch64__)
    return EM_AARCH64;
#elif defined(__arm__)
    return EM_ARM;
#elif defined(__x86_64__)
    return EM_X86_64;
#else
    return EM_NONE;
#endif
}

static uint8_t expected_elf_class(void) {
#if defined(__aarch64__) || defined(__x86_64__)
    return ELFCLASS64;
#else
    return ELFCLASS32;
#endif
}

static int check_needed_libc(
    const char        *name,
    int               *saw_glibc,
    int               *saw_musl,
    int               *saw_bionic,
    int               *saw_unver_dl_m
) {
    if (!name) return 0;
    if (strcmp(name, "libc.so.6") == 0) {
        *saw_glibc = 1;
    } else if (strcmp(name, "libc.so") == 0 || strncmp(name, "ld-musl-", 8) == 0) {
        *saw_musl = 1;
    } else if (strcmp(name, "libandroid.so") == 0 ||
               strcmp(name, "liblog.so") == 0 ||
               strcmp(name, "libcutils.so") == 0 ||
               strcmp(name, "libnativewindow.so") == 0 ||
               strcmp(name, "libvndksupport.so") == 0) {
        *saw_bionic = 1;
    } else if (strcmp(name, "libdl.so") == 0 || strcmp(name, "libm.so") == 0) {
        /* Android Bionic links unversioned libdl.so/libm.so; musl folds both into libc.so */
        *saw_unver_dl_m = 1;
    }
    return 0;
}

static int verify_elf64_icd(
    const uint8_t     *base,
    size_t             flen,
    ugpu_guest_libc_t  guest_libc,
    const char        *required_dev_marker,
    char              *reason_out,
    size_t             reason_sz
) {
    if (flen < sizeof(Elf64_Ehdr)) {
        set_reason(reason_out, reason_sz, "truncated ELF64 header");
        return 0;
    }
    const Elf64_Ehdr *eh = (const Elf64_Ehdr *)base;
    if (eh->e_type != ET_DYN) {
        set_reason(reason_out, reason_sz, "not ET_DYN shared library");
        return 0;
    }
    if (eh->e_machine != expected_elf_machine()) {
        set_reason(reason_out, reason_sz, "ELF architecture mismatch");
        return 0;
    }

    int saw_glibc = 0, saw_musl = 0, saw_bionic = 0, saw_unver_dl_m = 0;
    int saw_icd_export = 0;
    int saw_marker = 0;
    int parsed_dynamic = 0;
    int parsed_dynsym = 0;
    size_t marker_len = strlen(required_dev_marker) + 1U; /* include trailing NUL */

    /* Primary path: parse section headers (standard on Debian/Ubuntu/Alpine/Mesa .so) */
    if (eh->e_shoff != 0 && eh->e_shentsize == sizeof(Elf64_Shdr) &&
        eh->e_shnum > 0 && eh->e_shnum < 4096U &&
        eh->e_shoff + (uint64_t)eh->e_shnum * sizeof(Elf64_Shdr) <= flen) {
        const Elf64_Shdr *shdrs = (const Elf64_Shdr *)(base + eh->e_shoff);
        const char *shstr = NULL;
        size_t shstr_sz = 0;
        if (eh->e_shstrndx < eh->e_shnum) {
            const Elf64_Shdr *ss = &shdrs[eh->e_shstrndx];
            if (ss->sh_offset + ss->sh_size <= flen) {
                shstr = (const char *)(base + ss->sh_offset);
                shstr_sz = (size_t)ss->sh_size;
            }
        }

        for (uint16_t i = 0; i < eh->e_shnum; i++) {
            const Elf64_Shdr *sh = &shdrs[i];
            if (sh->sh_type == SHT_NOBITS || sh->sh_offset + sh->sh_size > flen) continue;

            if (sh->sh_type == SHT_DYNAMIC && sh->sh_link < eh->e_shnum) {
                const Elf64_Shdr *strsh = &shdrs[sh->sh_link];
                if (strsh->sh_offset + strsh->sh_size <= flen) {
                    const char *strtab = (const char *)(base + strsh->sh_offset);
                    size_t strsz = (size_t)strsh->sh_size;
                    size_t nent = (size_t)(sh->sh_size / sizeof(Elf64_Dyn));
                    const Elf64_Dyn *dyn = (const Elf64_Dyn *)(base + sh->sh_offset);
                    parsed_dynamic = 1;
                    for (size_t k = 0; k < nent; k++) {
                        if (dyn[k].d_tag == DT_NULL) break;
                        if (dyn[k].d_tag == DT_NEEDED && dyn[k].d_un.d_val < strsz) {
                            check_needed_libc(strtab + dyn[k].d_un.d_val,
                                              &saw_glibc, &saw_musl, &saw_bionic, &saw_unver_dl_m);
                        }
                    }
                }
            } else if (sh->sh_type == SHT_DYNSYM && sh->sh_link < eh->e_shnum) {
                const Elf64_Shdr *strsh = &shdrs[sh->sh_link];
                if (strsh->sh_offset + strsh->sh_size <= flen) {
                    const char *strtab = (const char *)(base + strsh->sh_offset);
                    size_t strsz = (size_t)strsh->sh_size;
                    size_t nsym = (size_t)(sh->sh_size / sizeof(Elf64_Sym));
                    const Elf64_Sym *syms = (const Elf64_Sym *)(base + sh->sh_offset);
                    parsed_dynsym = 1;
                    for (size_t k = 0; k < nsym; k++) {
                        uint8_t bind = ELF64_ST_BIND(syms[k].st_info);
                        if (syms[k].st_shndx != SHN_UNDEF &&
                            (bind == STB_GLOBAL || bind == STB_WEAK) &&
                            syms[k].st_name < strsz) {
                            if (strcmp(strtab + syms[k].st_name, "vk_icdGetInstanceProcAddr") == 0) {
                                saw_icd_export = 1;
                                break;
                            }
                        }
                    }
                }
            } else if (!saw_marker && shstr && sh->sh_name < shstr_sz &&
                       strcmp(shstr + sh->sh_name, ".rodata") == 0) {
                if (sh->sh_size >= marker_len &&
                    memmem(base + sh->sh_offset, (size_t)sh->sh_size,
                           required_dev_marker, marker_len) != NULL) {
                    saw_marker = 1;
                }
            }
        }
    }

    /* Fallback for section-stripped ELF: walk PT_LOAD + PT_DYNAMIC */
    if ((!parsed_dynamic || !parsed_dynsym || !saw_marker) &&
        eh->e_phoff != 0 && eh->e_phentsize == sizeof(Elf64_Phdr) &&
        eh->e_phnum > 0 && eh->e_phnum < 256U &&
        eh->e_phoff + (uint64_t)eh->e_phnum * sizeof(Elf64_Phdr) <= flen) {
        const Elf64_Phdr *phdrs = (const Elf64_Phdr *)(base + eh->e_phoff);
        const Elf64_Phdr *dyn_ph = NULL;
        for (uint16_t i = 0; i < eh->e_phnum; i++) {
            if (phdrs[i].p_type == PT_DYNAMIC) dyn_ph = &phdrs[i];
            if (!saw_marker && phdrs[i].p_type == PT_LOAD &&
                (phdrs[i].p_flags & PF_R) && !(phdrs[i].p_flags & PF_X) &&
                phdrs[i].p_offset + phdrs[i].p_filesz <= flen &&
                phdrs[i].p_filesz >= marker_len) {
                if (memmem(base + phdrs[i].p_offset, (size_t)phdrs[i].p_filesz,
                           required_dev_marker, marker_len) != NULL) {
                    saw_marker = 1;
                }
            }
        }
        /* Also check RX PT_LOAD (some linkers merge .rodata into the RX segment) */
        if (!saw_marker) {
            for (uint16_t i = 0; i < eh->e_phnum; i++) {
                if (phdrs[i].p_type == PT_LOAD && (phdrs[i].p_flags & PF_R) &&
                    phdrs[i].p_offset + phdrs[i].p_filesz <= flen &&
                    phdrs[i].p_filesz >= marker_len) {
                    if (memmem(base + phdrs[i].p_offset, (size_t)phdrs[i].p_filesz,
                               required_dev_marker, marker_len) != NULL) {
                        saw_marker = 1;
                        break;
                    }
                }
            }
        }

        if ((!parsed_dynamic || !parsed_dynsym) && dyn_ph &&
            dyn_ph->p_offset + dyn_ph->p_filesz <= flen) {
            uint64_t str_va = 0, str_sz = 0, sym_va = 0, hash_va = 0;
            size_t nent = (size_t)(dyn_ph->p_filesz / sizeof(Elf64_Dyn));
            const Elf64_Dyn *dyn = (const Elf64_Dyn *)(base + dyn_ph->p_offset);
            for (size_t k = 0; k < nent; k++) {
                if (dyn[k].d_tag == DT_NULL) break;
                if (dyn[k].d_tag == DT_STRTAB) str_va = dyn[k].d_un.d_ptr;
                else if (dyn[k].d_tag == DT_STRSZ) str_sz = dyn[k].d_un.d_val;
                else if (dyn[k].d_tag == DT_SYMTAB) sym_va = dyn[k].d_un.d_ptr;
                else if (dyn[k].d_tag == DT_HASH) hash_va = dyn[k].d_un.d_ptr;
            }
            /* Translate vaddr -> file offset via PT_LOAD */
            uint64_t str_off = UINT64_MAX, sym_off = UINT64_MAX, hash_off = UINT64_MAX;
            for (uint16_t i = 0; i < eh->e_phnum; i++) {
                if (phdrs[i].p_type != PT_LOAD) continue;
                uint64_t v0 = phdrs[i].p_vaddr, v1 = v0 + phdrs[i].p_filesz;
                if (str_va >= v0 && str_va < v1) str_off = phdrs[i].p_offset + (str_va - v0);
                if (sym_va >= v0 && sym_va < v1) sym_off = phdrs[i].p_offset + (sym_va - v0);
                if (hash_va >= v0 && hash_va < v1) hash_off = phdrs[i].p_offset + (hash_va - v0);
            }
            if (!parsed_dynamic && str_off != UINT64_MAX && str_sz > 0 && str_off + str_sz <= flen) {
                const char *strtab = (const char *)(base + str_off);
                parsed_dynamic = 1;
                for (size_t k = 0; k < nent; k++) {
                    if (dyn[k].d_tag == DT_NULL) break;
                    if (dyn[k].d_tag == DT_NEEDED && dyn[k].d_un.d_val < str_sz) {
                        check_needed_libc(strtab + dyn[k].d_un.d_val,
                                          &saw_glibc, &saw_musl, &saw_bionic, &saw_unver_dl_m);
                    }
                }
            }
            if (!parsed_dynsym && sym_off != UINT64_MAX && str_off != UINT64_MAX &&
                str_off + str_sz <= flen && sym_off < str_off) {
                size_t nsym = (size_t)((str_off - sym_off) / sizeof(Elf64_Sym));
                if (hash_off != UINT64_MAX && hash_off + 8U <= flen) {
                    uint32_t nchain = 0;
                    memcpy(&nchain, base + hash_off + 4U, 4);
                    if (nchain > 0 && nchain < nsym) nsym = nchain;
                }
                if (nsym > 65536U) nsym = 65536U;
                const char *strtab = (const char *)(base + str_off);
                const Elf64_Sym *syms = (const Elf64_Sym *)(base + sym_off);
                parsed_dynsym = 1;
                for (size_t k = 0; k < nsym; k++) {
                    uint8_t bind = ELF64_ST_BIND(syms[k].st_info);
                    if (syms[k].st_shndx != SHN_UNDEF &&
                        (bind == STB_GLOBAL || bind == STB_WEAK) &&
                        syms[k].st_name < str_sz &&
                        strcmp(strtab + syms[k].st_name, "vk_icdGetInstanceProcAddr") == 0) {
                        saw_icd_export = 1;
                        break;
                    }
                }
            }
        }
    }

    if (!parsed_dynamic) {
        set_reason(reason_out, reason_sz, "missing ELF dynamic table");
        return 0;
    }
    if (saw_bionic) {
        set_reason(reason_out, reason_sz, "rejected Android Bionic library (incompatible with Linux guest)");
        return 0;
    }
    if (guest_libc == UGPU_LIBC_GLIBC) {
        if (!saw_glibc || saw_musl || saw_unver_dl_m) {
            set_reason(reason_out, reason_sz, "libc ABI mismatch (guest requires glibc libc.so.6)");
            return 0;
        }
    } else {
        if (!saw_musl || saw_glibc || saw_unver_dl_m) {
            set_reason(reason_out, reason_sz, "libc ABI mismatch (guest requires musl libc.so)");
            return 0;
        }
    }
    if (!saw_icd_export) {
        set_reason(reason_out, reason_sz, "missing exported vk_icdGetInstanceProcAddr symbol");
        return 0;
    }
    if (!saw_marker) {
        snprintf(reason_out, reason_sz, "missing required Android KMD backend (%s)", required_dev_marker);
        return 0;
    }

    set_reason(reason_out, reason_sz, "verified ELF + libc + Vulkan ICD + KMD backend");
    return 1;
}

static int verify_elf32_icd(
    const uint8_t     *base,
    size_t             flen,
    ugpu_guest_libc_t  guest_libc,
    const char        *required_dev_marker,
    char              *reason_out,
    size_t             reason_sz
) {
    if (flen < sizeof(Elf32_Ehdr)) {
        set_reason(reason_out, reason_sz, "truncated ELF32 header");
        return 0;
    }
    const Elf32_Ehdr *eh = (const Elf32_Ehdr *)base;
    if (eh->e_type != ET_DYN) {
        set_reason(reason_out, reason_sz, "not ET_DYN shared library");
        return 0;
    }
    if (eh->e_machine != expected_elf_machine()) {
        set_reason(reason_out, reason_sz, "ELF architecture mismatch");
        return 0;
    }

    int saw_glibc = 0, saw_musl = 0, saw_bionic = 0, saw_unver_dl_m = 0;
    int saw_icd_export = 0;
    int saw_marker = 0;
    int parsed_dynamic = 0;
    size_t marker_len = strlen(required_dev_marker) + 1U;

    if (eh->e_shoff != 0 && eh->e_shentsize == sizeof(Elf32_Shdr) &&
        eh->e_shnum > 0 && eh->e_shnum < 4096U &&
        (uint64_t)eh->e_shoff + (uint64_t)eh->e_shnum * sizeof(Elf32_Shdr) <= flen) {
        const Elf32_Shdr *shdrs = (const Elf32_Shdr *)(base + eh->e_shoff);
        for (uint16_t i = 0; i < eh->e_shnum; i++) {
            const Elf32_Shdr *sh = &shdrs[i];
            if (sh->sh_type == SHT_NOBITS || (uint64_t)sh->sh_offset + sh->sh_size > flen) continue;
            if (sh->sh_type == SHT_DYNAMIC && sh->sh_link < eh->e_shnum) {
                const Elf32_Shdr *strsh = &shdrs[sh->sh_link];
                if ((uint64_t)strsh->sh_offset + strsh->sh_size <= flen) {
                    const char *strtab = (const char *)(base + strsh->sh_offset);
                    size_t nent = sh->sh_size / sizeof(Elf32_Dyn);
                    const Elf32_Dyn *dyn = (const Elf32_Dyn *)(base + sh->sh_offset);
                    parsed_dynamic = 1;
                    for (size_t k = 0; k < nent; k++) {
                        if (dyn[k].d_tag == DT_NULL) break;
                        if (dyn[k].d_tag == DT_NEEDED && (uint32_t)dyn[k].d_un.d_val < strsh->sh_size) {
                            check_needed_libc(strtab + (uint32_t)dyn[k].d_un.d_val,
                                              &saw_glibc, &saw_musl, &saw_bionic, &saw_unver_dl_m);
                        }
                    }
                }
            } else if (sh->sh_type == SHT_DYNSYM && sh->sh_link < eh->e_shnum) {
                const Elf32_Shdr *strsh = &shdrs[sh->sh_link];
                if ((uint64_t)strsh->sh_offset + strsh->sh_size <= flen) {
                    const char *strtab = (const char *)(base + strsh->sh_offset);
                    size_t nsym = sh->sh_size / sizeof(Elf32_Sym);
                    const Elf32_Sym *syms = (const Elf32_Sym *)(base + sh->sh_offset);
                    for (size_t k = 0; k < nsym; k++) {
                        uint8_t bind = ELF32_ST_BIND(syms[k].st_info);
                        if (syms[k].st_shndx != SHN_UNDEF &&
                            (bind == STB_GLOBAL || bind == STB_WEAK) &&
                            syms[k].st_name < strsh->sh_size &&
                            strcmp(strtab + syms[k].st_name, "vk_icdGetInstanceProcAddr") == 0) {
                            saw_icd_export = 1;
                            break;
                        }
                    }
                }
            }
        }
    }
    if (eh->e_phoff != 0 && eh->e_phentsize == sizeof(Elf32_Phdr) &&
        eh->e_phnum > 0 && eh->e_phnum < 256U &&
        (uint64_t)eh->e_phoff + (uint64_t)eh->e_phnum * sizeof(Elf32_Phdr) <= flen) {
        const Elf32_Phdr *phdrs = (const Elf32_Phdr *)(base + eh->e_phoff);
        for (uint16_t i = 0; i < eh->e_phnum && !saw_marker; i++) {
            if (phdrs[i].p_type == PT_LOAD && (phdrs[i].p_flags & PF_R) &&
                (uint64_t)phdrs[i].p_offset + phdrs[i].p_filesz <= flen &&
                phdrs[i].p_filesz >= marker_len) {
                if (memmem(base + phdrs[i].p_offset, phdrs[i].p_filesz,
                           required_dev_marker, marker_len) != NULL) {
                    saw_marker = 1;
                }
            }
        }
    }

    if (!parsed_dynamic) { set_reason(reason_out, reason_sz, "missing ELF32 dynamic table"); return 0; }
    if (saw_bionic) { set_reason(reason_out, reason_sz, "rejected Android Bionic library"); return 0; }
    if (guest_libc == UGPU_LIBC_GLIBC) {
        if (!saw_glibc || saw_musl || saw_unver_dl_m) {
            set_reason(reason_out, reason_sz, "libc ABI mismatch (guest requires glibc)"); return 0;
        }
    } else {
        if (!saw_musl || saw_glibc || saw_unver_dl_m) {
            set_reason(reason_out, reason_sz, "libc ABI mismatch (guest requires musl)"); return 0;
        }
    }
    if (!saw_icd_export) { set_reason(reason_out, reason_sz, "missing vk_icdGetInstanceProcAddr"); return 0; }
    if (!saw_marker) {
        snprintf(reason_out, reason_sz, "missing required Android KMD backend (%s)", required_dev_marker);
        return 0;
    }
    set_reason(reason_out, reason_sz, "verified ELF32 + libc + Vulkan ICD + KMD backend");
    return 1;
}

int ugpu_verify_bypass_icd(
    const char        *host_so_path,
    ugpu_guest_libc_t  guest_libc,
    const char        *required_dev_marker,
    char              *reason_out,
    size_t             reason_sz
) {
    if (!host_so_path || !host_so_path[0] || !required_dev_marker) {
        set_reason(reason_out, reason_sz, "empty path");
        return 0;
    }
    int fd = open(host_so_path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        snprintf(reason_out, reason_sz, "open failed (%s)", strerror(errno));
        return 0;
    }
    struct stat st;
    if (fstat(fd, &st) != 0 || !S_ISREG(st.st_mode)) {
        close(fd);
        set_reason(reason_out, reason_sz, "not a regular file");
        return 0;
    }
    if (st.st_size < 64 || st.st_size > (off_t)(128 * 1024 * 1024)) {
        close(fd);
        set_reason(reason_out, reason_sz, "invalid file size");
        return 0;
    }
    size_t flen = (size_t)st.st_size;
    void *map = mmap(NULL, flen, PROT_READ, MAP_PRIVATE, fd, 0);
    close(fd);
    if (map == MAP_FAILED) {
        set_reason(reason_out, reason_sz, "mmap failed");
        return 0;
    }

    const uint8_t *base = (const uint8_t *)map;
    int ok = 0;
    if (base[0] != ELFMAG0 || base[1] != ELFMAG1 || base[2] != ELFMAG2 || base[3] != ELFMAG3) {
        set_reason(reason_out, reason_sz, "not an ELF binary");
    } else if (base[EI_CLASS] != expected_elf_class()) {
        set_reason(reason_out, reason_sz, "ELF class (32/64-bit) mismatch");
    } else if (base[EI_CLASS] == ELFCLASS64) {
        ok = verify_elf64_icd(base, flen, guest_libc, required_dev_marker, reason_out, reason_sz);
    } else {
        ok = verify_elf32_icd(base, flen, guest_libc, required_dev_marker, reason_out, reason_sz);
    }

    munmap(map, flen);
    return ok;
}

/* =========================================================================
 * 4. Guest Rootfs (with OverlayFS upper support) & Host Sidecar Discovery
 * ========================================================================= */

static int overlay_is_whiteout(const char *upper_dir, const char *guest_vpath) {
    if (!upper_dir || !upper_dir[0] || !guest_vpath || guest_vpath[0] != '/') return 0;
    const char *slash = strrchr(guest_vpath, '/');
    if (!slash || !slash[1]) return 0;
    char wh[PATH_MAX];
    size_t dlen = (size_t)(slash - guest_vpath);
    int n = snprintf(wh, sizeof(wh), "%s%.*s/.wh.%s", upper_dir, (int)dlen, guest_vpath, slash + 1);
    if (n <= 0 || (size_t)n >= sizeof(wh)) return 0;
    struct stat st;
    return (lstat(wh, &st) == 0);
}

/* Resolve a guest absolute path against upper_dir (if set) then rootfs_dir. */
static int resolve_guest_file(
    const char *rootfs_dir,
    const char *upper_dir,
    const char *guest_vpath,
    char       *out_host,
    size_t      out_sz
) {
    if (!guest_vpath || guest_vpath[0] != '/') return 0;
    char cand[PATH_MAX];
    struct stat st;

    if (upper_dir && upper_dir[0] == '/') {
        if (overlay_is_whiteout(upper_dir, guest_vpath)) return 0;
        int n = snprintf(cand, sizeof(cand), "%s%s", upper_dir, guest_vpath);
        if (n > 0 && (size_t)n < sizeof(cand) && stat(cand, &st) == 0 && S_ISREG(st.st_mode)) {
            if ((size_t)n + 1U <= out_sz) {
                memcpy(out_host, cand, (size_t)n + 1U);
                return 1;
            }
        }
    }
    if (rootfs_dir && rootfs_dir[0] == '/') {
        int n = snprintf(cand, sizeof(cand), "%s%s", rootfs_dir, guest_vpath);
        if (n > 0 && (size_t)n < sizeof(cand) && stat(cand, &st) == 0 && S_ISREG(st.st_mode)) {
            if ((size_t)n + 1U <= out_sz) {
                memcpy(out_host, cand, (size_t)n + 1U);
                return 1;
            }
        }
    }
    return 0;
}

/* Minimal strict JSON extractor for "library_path" : "<value>" */
static int extract_json_library_path(const char *json_host_path, char *out_lib, size_t out_sz) {
    int fd = open(json_host_path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return 0;
    char buf[4096];
    ssize_t rn = read(fd, buf, sizeof(buf) - 1U);
    close(fd);
    if (rn <= 0) return 0;
    buf[rn] = '\0';

    const char *key = strstr(buf, "\"library_path\"");
    if (!key) return 0;
    const char *p = key + 14;
    while (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n') p++;
    if (*p != ':') return 0;
    p++;
    while (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n') p++;
    if (*p != '"') return 0;
    p++;

    size_t oi = 0;
    while (*p && *p != '"' && oi + 1U < out_sz) {
        if (*p == '\\' && p[1]) p++;
        out_lib[oi++] = *p++;
    }
    if (*p != '"' || oi == 0) return 0;
    out_lib[oi] = '\0';
    return 1;
}

static int resolve_guest_icd_lib(
    const char *rootfs_dir,
    const char *upper_dir,
    const char *lib_spec,
    char       *out_host,
    size_t      out_sz
) {
    if (!lib_spec || !lib_spec[0]) return 0;
    if (lib_spec[0] == '/') {
        return resolve_guest_file(rootfs_dir, upper_dir, lib_spec, out_host, out_sz);
    }
    /* Relative soname (e.g. "libvulkan_freedreno.so"): search standard guest libdirs */
    static const char *const libdirs[] = {
        "/usr/lib/aarch64-linux-gnu",
        "/usr/lib/x86_64-linux-gnu",
        "/usr/lib/arm-linux-gnueabihf",
        "/usr/local/lib",
        "/usr/lib64",
        "/usr/lib"
    };
    char vpath[512];
    for (size_t i = 0; i < sizeof(libdirs) / sizeof(libdirs[0]); i++) {
        int n = snprintf(vpath, sizeof(vpath), "%s/%s", libdirs[i], lib_spec);
        if (n > 0 && (size_t)n < sizeof(vpath) &&
            resolve_guest_file(rootfs_dir, upper_dir, vpath, out_host, out_sz)) {
            return 1;
        }
    }
    return 0;
}

static int filename_matches_backend(const char *fname, int is_turnip) {
    size_t len = strlen(fname);
    if (len < 6U || strcmp(fname + len - 5U, ".json") != 0) return 0;
    if (is_turnip) {
        return (strstr(fname, "freedreno") != NULL || strstr(fname, "turnip") != NULL);
    }
    return (strstr(fname, "panfrost") != NULL || strstr(fname, "panvk") != NULL ||
            strstr(fname, "mali") != NULL);
}

static int scan_guest_icd_dir(
    const char           *rootfs_dir,
    const char           *upper_dir,
    const char           *layer_root,
    const char           *guest_dir,
    int                   is_turnip,
    ugpu_guest_libc_t     guest_libc,
    const char           *marker,
    int                   verbose,
    ugpu_bypass_result_t *out
) {
    if (!layer_root || layer_root[0] != '/') return 0;
    char host_dir[PATH_MAX];
    int dn = snprintf(host_dir, sizeof(host_dir), "%s%s", layer_root, guest_dir);
    if (dn <= 0 || (size_t)dn >= sizeof(host_dir)) return 0;

    DIR *d = opendir(host_dir);
    if (!d) return 0;

    int found = 0;
    struct dirent *de;
    while ((de = readdir(d)) != NULL) {
        if (de->d_name[0] == '.') continue;
        if (!filename_matches_backend(de->d_name, is_turnip)) continue;

        char guest_json[512];
        int gn = snprintf(guest_json, sizeof(guest_json), "%s/%s", guest_dir, de->d_name);
        if (gn <= 0 || (size_t)gn >= sizeof(guest_json)) continue;

        /* Always resolve through overlay (respects upper overrides & whiteouts) */
        char host_json[PATH_MAX];
        if (!resolve_guest_file(rootfs_dir, upper_dir, guest_json, host_json, sizeof(host_json))) {
            continue;
        }

        char lib_spec[384];
        if (!extract_json_library_path(host_json, lib_spec, sizeof(lib_spec))) continue;

        char host_so[PATH_MAX];
        if (!resolve_guest_icd_lib(rootfs_dir, upper_dir, lib_spec, host_so, sizeof(host_so))) {
            continue;
        }

        char reason[160] = {0};
        if (ugpu_verify_bypass_icd(host_so, guest_libc, marker, reason, sizeof(reason))) {
            out->kind = UGPU_BYPASS_RES_JSON;
            snprintf(out->backend, sizeof(out->backend), "%s", is_turnip ? "turnip" : "panvk");
            snprintf(out->path, sizeof(out->path), "%s", guest_json);
            snprintf(out->reason, sizeof(out->reason), "%s (%s)", reason, host_so);
            found = 1;
            break;
        } else if (verbose) {
            fprintf(stderr, "[uproot-gpud] soc-bypass: skip %s -> %s: %s\n",
                    guest_json, host_so, reason);
        } else if (!out->reason[0]) {
            snprintf(out->reason, sizeof(out->reason), "%s: %s", de->d_name, reason);
        }
    }
    closedir(d);
    return found;
}

static int probe_backend_icds(
    int                   is_turnip,
    const char           *rootfs_dir,
    const char           *upper_dir,
    const char           *bin_dir,
    ugpu_guest_libc_t     guest_libc,
    int                   verbose,
    ugpu_bypass_result_t *out
) {
    const char *marker = is_turnip ? "/dev/kgsl-3d0" : "/dev/mali0";
    const char *bname  = is_turnip ? "turnip" : "panvk";
    const char *env_var = is_turnip ? "UPROOT_TURNIP_ICD" : "UPROOT_PANVK_ICD";
    char reason[160] = {0};

    /* 1. Explicit env override (host path or guest path inside rootfs/upper) */
    const char *env_icd = getenv(env_var);
    if (env_icd && env_icd[0] == '/') {
        char resolved[PATH_MAX];
        const char *target = NULL;
        struct stat st;
        if (stat(env_icd, &st) == 0 && S_ISREG(st.st_mode)) {
            target = env_icd;
        } else if (resolve_guest_file(rootfs_dir, upper_dir, env_icd, resolved, sizeof(resolved))) {
            target = resolved;
        }
        if (target) {
            if (ugpu_verify_bypass_icd(target, guest_libc, marker, reason, sizeof(reason))) {
                out->kind = UGPU_BYPASS_RES_SO;
                snprintf(out->backend, sizeof(out->backend), "%s", bname);
                snprintf(out->path, sizeof(out->path), "%s", target);
                snprintf(out->reason, sizeof(out->reason), "env %s: %s", env_var, reason);
                return 1;
            }
            snprintf(out->reason, sizeof(out->reason), "env %s rejected: %s", env_var, reason);
            if (verbose) {
                fprintf(stderr, "[uproot-gpud] soc-bypass: %s=%s rejected: %s\n",
                        env_var, target, reason);
            }
            return 0; /* Explicit env override failed verification -> fail safe to uproot-gpud */
        }
        snprintf(out->reason, sizeof(out->reason), "env %s not found: %s", env_var, env_icd);
        return 0;
    }

    /* 2. Guest rootfs / OverlayFS ICD JSON directories (preferred: 0 duplicates & native deps) */
    static const char *const icd_dirs[] = {
        "/etc/vulkan/icd.d",
        "/usr/share/vulkan/icd.d",
        "/usr/local/share/vulkan/icd.d"
    };
    for (size_t i = 0; i < sizeof(icd_dirs) / sizeof(icd_dirs[0]); i++) {
        if (upper_dir && upper_dir[0] == '/') {
            if (scan_guest_icd_dir(rootfs_dir, upper_dir, upper_dir, icd_dirs[i],
                                   is_turnip, guest_libc, marker, verbose, out)) {
                return 1;
            }
        }
        if (rootfs_dir && rootfs_dir[0] == '/') {
            if (scan_guest_icd_dir(rootfs_dir, upper_dir, rootfs_dir, icd_dirs[i],
                                   is_turnip, guest_libc, marker, verbose, out)) {
                return 1;
            }
        }
    }

    /* 3. Direct standalone .so inside guest rootfs (no JSON in icd.d) */
    static const char *const turnip_guest_sos[] = {
        "/usr/local/lib/libvulkan_turnip.so",
        "/usr/local/lib/libvulkan_freedreno.so",
        "/opt/turnip/libvulkan_freedreno.so",
        "/usr/lib/libvulkan_turnip.so"
    };
    static const char *const panvk_guest_sos[] = {
        "/usr/local/lib/libvulkan_panvk_kbase.so",
        "/usr/local/lib/libvulkan_panvk.so",
        "/usr/local/lib/libvulkan_panfrost.so",
        "/opt/panvk/libvulkan_panfrost.so",
        "/usr/lib/libvulkan_panvk_kbase.so"
    };
    const char *const *gsos = is_turnip ? turnip_guest_sos : panvk_guest_sos;
    size_t n_gsos = is_turnip ? (sizeof(turnip_guest_sos) / sizeof(turnip_guest_sos[0]))
                              : (sizeof(panvk_guest_sos) / sizeof(panvk_guest_sos[0]));
    for (size_t i = 0; i < n_gsos; i++) {
        char host_so[PATH_MAX];
        if (resolve_guest_file(rootfs_dir, upper_dir, gsos[i], host_so, sizeof(host_so))) {
            if (ugpu_verify_bypass_icd(host_so, guest_libc, marker, reason, sizeof(reason))) {
                out->kind = UGPU_BYPASS_RES_SO;
                snprintf(out->backend, sizeof(out->backend), "%s", bname);
                snprintf(out->path, sizeof(out->path), "%s", host_so);
                snprintf(out->reason, sizeof(out->reason), "%s", reason);
                return 1;
            } else if (verbose) {
                fprintf(stderr, "[uproot-gpud] soc-bypass: skip %s: %s\n", host_so, reason);
            }
        }
    }

    /* 4. Host sidecar drop-in .so paths (zero rootfs mutation!) */
    const char *suf = (guest_libc == UGPU_LIBC_MUSL) ? "_musl" : "";
    const char *bases[2];
    if (is_turnip) {
        bases[0] = "libvulkan_turnip";
        bases[1] = "libvulkan_freedreno";
    } else {
        bases[0] = "libvulkan_panvk_kbase";
        bases[1] = "libvulkan_panvk";
    }
    const char *host_dirs[5];
    int ndirs = 0;
    char bd_gpu[PATH_MAX];
    char bd_lib[PATH_MAX];
    if (bin_dir && bin_dir[0] == '/') {
        snprintf(bd_gpu, sizeof(bd_gpu), "%s/gpu", bin_dir);
        snprintf(bd_lib, sizeof(bd_lib), "%s/../lib/uproot", bin_dir);
        host_dirs[ndirs++] = bd_gpu;
        host_dirs[ndirs++] = bin_dir;
        host_dirs[ndirs++] = bd_lib;
    }
    host_dirs[ndirs++] = "/data/data/com.termux/files/usr/lib/uproot";
    host_dirs[ndirs++] = "/usr/lib/uproot";

    for (int di = 0; di < ndirs; di++) {
        for (int bi = 0; bi < 2; bi++) {
            char cand[PATH_MAX];
            int n = snprintf(cand, sizeof(cand), "%s/%s%s.so", host_dirs[di], bases[bi], suf);
            if (n <= 0 || (size_t)n >= sizeof(cand)) continue;
            struct stat st;
            if (stat(cand, &st) != 0 || !S_ISREG(st.st_mode)) continue;
            if (ugpu_verify_bypass_icd(cand, guest_libc, marker, reason, sizeof(reason))) {
                out->kind = UGPU_BYPASS_RES_SO;
                snprintf(out->backend, sizeof(out->backend), "%s", bname);
                snprintf(out->path, sizeof(out->path), "%s", cand);
                snprintf(out->reason, sizeof(out->reason), "%s", reason);
                return 1;
            } else if (verbose) {
                fprintf(stderr, "[uproot-gpud] soc-bypass: skip %s: %s\n", cand, reason);
            }
        }
    }

    if (!out->reason[0]) {
        snprintf(out->reason, sizeof(out->reason), "no compatible %s ICD found", bname);
    }
    return 0;
}

int ugpu_resolve_soc_bypass(
    ugpu_bypass_mode_t    mode,
    const char           *rootfs_dir,
    const char           *upper_dir,
    const char           *bin_dir,
    ugpu_guest_libc_t     guest_libc,
    int                   verbose,
    ugpu_bypass_result_t *out
) {
    memset(out, 0, sizeof(*out));
    if (mode == UGPU_BYPASS_OFF) {
        set_reason(out->reason, sizeof(out->reason), "bypass disabled");
        return 0;
    }

    if (mode == UGPU_BYPASS_AUTO || mode == UGPU_BYPASS_TURNIP) {
        /* Fast-path (~5 us): skip all disk scans if /dev/kgsl-3d0 does not exist */
        ugpu_kgsl_info_t kgsl;
        ugpu_probe_kgsl(&kgsl);
        if (!kgsl.turnip_hw_ok) {
            if (!kgsl.present) {
                set_reason(out->reason, sizeof(out->reason), "/dev/kgsl-3d0 absent");
            } else if (!kgsl.open_ok) {
                snprintf(out->reason, sizeof(out->reason), "/dev/kgsl-3d0 open failed (%s)",
                         strerror(kgsl.open_errno));
            } else if (!kgsl.devinfo_ok || kgsl.adreno_core < 6U || !kgsl.mmu_enabled) {
                snprintf(out->reason, sizeof(out->reason),
                         "Adreno chip_id=0x%08x (core=%u, mmu=%u) unsupported by Turnip",
                         kgsl.chip_id, kgsl.adreno_core, kgsl.mmu_enabled);
            } else {
                snprintf(out->reason, sizeof(out->reason),
                         "KGSL GPUMEM_ALLOC_ID blocked by SELinux/kernel (%s)",
                         strerror(kgsl.alloc_errno));
            }
            if (verbose && mode == UGPU_BYPASS_TURNIP) {
                fprintf(stderr, "[uproot-gpud] soc-bypass(turnip): %s -> fallback uproot-gpud\n",
                        out->reason);
            }
            return 0;
        }
        if (probe_backend_icds(1, rootfs_dir, upper_dir, bin_dir, guest_libc, verbose, out)) {
            if (verbose) {
                fprintf(stderr, "[uproot-gpud] soc-bypass(turnip): ACTIVE (%s, chip_id=0x%08x, path=%s)\n",
                        out->kind == UGPU_BYPASS_RES_JSON ? "json" : "so", kgsl.chip_id, out->path);
            }
            return 1;
        }
        if (verbose && mode == UGPU_BYPASS_TURNIP) {
            fprintf(stderr, "[uproot-gpud] soc-bypass(turnip): %s -> fallback uproot-gpud\n",
                    out->reason);
        }
        return 0;
    }

    if (mode == UGPU_BYPASS_PANVK) {
        ugpu_mali_info_t mali;
        ugpu_probe_mali(&mali);
        if (!mali.panvk_hw_ok) {
            if (!mali.present) {
                set_reason(out->reason, sizeof(out->reason), "/dev/mali0 absent");
            } else if (!mali.open_ok) {
                snprintf(out->reason, sizeof(out->reason), "/dev/mali0 open failed (%s)",
                         strerror(mali.open_errno));
            } else if (!mali.set_flags_ok || !mali.gpuprops_ok) {
                snprintf(out->reason, sizeof(out->reason),
                         "/dev/mali0 kbase %u.%u ioctl probe failed",
                         mali.kbase_major, mali.kbase_minor);
            } else {
                snprintf(out->reason, sizeof(out->reason),
                         "Mali product_id=0x%x arch=v%u (<Bifrost v6) unsupported by PanVK",
                         mali.product_id, mali.arch_major);
            }
            if (verbose) {
                fprintf(stderr, "[uproot-gpud] soc-bypass(panvk): %s -> fallback uproot-gpud\n",
                        out->reason);
            }
            return 0;
        }
        if (probe_backend_icds(0, rootfs_dir, upper_dir, bin_dir, guest_libc, verbose, out)) {
            if (verbose) {
                fprintf(stderr, "[uproot-gpud] soc-bypass(panvk): ACTIVE (%s, product=0x%x kbase=%u.%u, path=%s)\n",
                        out->kind == UGPU_BYPASS_RES_JSON ? "json" : "so",
                        mali.product_id, mali.kbase_major, mali.kbase_minor, out->path);
            }
            return 1;
        }
        if (verbose) {
            fprintf(stderr, "[uproot-gpud] soc-bypass(panvk): %s -> fallback uproot-gpud\n",
                    out->reason);
        }
        return 0;
    }

    return 0;
}

/* =========================================================================
 * 5. Standalone --probe-soc Diagnostic CLI
 * ========================================================================= */

static void print_json_escaped(const char *s) {
    putchar('"');
    for (; s && *s; s++) {
        if (*s == '"' || *s == '\\') { putchar('\\'); putchar(*s); }
        else if (*s == '\n') fputs("\\n", stdout);
        else putchar(*s);
    }
    putchar('"');
}

int ugpu_run_probe_soc_cli(
    const char        *rootfs_dir,
    const char        *upper_dir,
    const char        *bin_dir,
    ugpu_guest_libc_t  guest_libc,
    int                as_json
) {
    ugpu_kgsl_info_t kgsl;
    ugpu_mali_info_t mali;
    ugpu_aux_nodes_t aux;
    ugpu_probe_kgsl(&kgsl);
    ugpu_probe_mali(&mali);
    ugpu_probe_aux_nodes(&aux);

    ugpu_bypass_result_t turnip_res, panvk_res;
    memset(&turnip_res, 0, sizeof(turnip_res));
    memset(&panvk_res, 0, sizeof(panvk_res));

    int turnip_ready = ugpu_resolve_soc_bypass(
        UGPU_BYPASS_TURNIP, rootfs_dir, upper_dir, bin_dir, guest_libc, 0, &turnip_res);
    int panvk_ready = ugpu_resolve_soc_bypass(
        UGPU_BYPASS_PANVK, rootfs_dir, upper_dir, bin_dir, guest_libc, 0, &panvk_res);
    int host_zink_ready = ugpu_host_vk_zink_ready();

    const char *rec = turnip_ready ? "turnip" : "uproot-gpud";

    if (as_json) {
        printf("{\n");
        printf("  \"guest_libc\": \"%s\",\n", guest_libc == UGPU_LIBC_MUSL ? "musl" : "glibc");
        printf("  \"kgsl\": {\"present\": %s, \"open_ok\": %s, \"devinfo_ok\": %s, \"alloc_ok\": %s, "
               "\"chip_id\": \"0x%08x\", \"gpu_id\": %u, \"adreno_core\": %u, \"mmu_enabled\": %u, "
               "\"turnip_hw_ok\": %s, \"turnip_icd_ready\": %s, \"turnip_kind\": \"%s\", \"turnip_path\": ",
               kgsl.present ? "true" : "false",
               kgsl.open_ok ? "true" : "false",
               kgsl.devinfo_ok ? "true" : "false",
               kgsl.alloc_ok ? "true" : "false",
               kgsl.chip_id, kgsl.gpu_id, kgsl.adreno_core, kgsl.mmu_enabled,
               kgsl.turnip_hw_ok ? "true" : "false",
               turnip_ready ? "true" : "false",
               turnip_res.kind == UGPU_BYPASS_RES_JSON ? "json" :
               (turnip_res.kind == UGPU_BYPASS_RES_SO ? "so" : "none"));
        print_json_escaped(turnip_res.path);
        printf(", \"reason\": ");
        print_json_escaped(turnip_res.reason);
        printf("},\n");

        printf("  \"mali\": {\"present\": %s, \"open_ok\": %s, \"mode\": \"%s\", \"kbase_version\": \"%u.%u\", "
               "\"set_flags_ok\": %s, \"gpuprops_ok\": %s, \"product_id\": \"0x%x\", \"rev\": \"r%up%u\", "
               "\"arch_major\": %u, \"arch_name\": \"%s\", \"shader_cores\": %u, \"l2_kib\": %u, "
               "\"panvk_hw_ok\": %s, \"panvk_icd_ready\": %s, \"panvk_kind\": \"%s\", \"panvk_path\": ",
               mali.present ? "true" : "false",
               mali.open_ok ? "true" : "false",
               mali.is_csf ? "CSF" : "JM",
               mali.kbase_major, mali.kbase_minor,
               mali.set_flags_ok ? "true" : "false",
               mali.gpuprops_ok ? "true" : "false",
               mali.product_id, mali.major_rev, mali.minor_rev,
               mali.arch_major, mali_arch_name(mali.arch_major),
               mali.shader_cores, mali.l2_bytes / 1024U,
               mali.panvk_hw_ok ? "true" : "false",
               panvk_ready ? "true" : "false",
               panvk_res.kind == UGPU_BYPASS_RES_JSON ? "json" :
               (panvk_res.kind == UGPU_BYPASS_RES_SO ? "so" : "none"));
        print_json_escaped(panvk_res.path);
        printf(", \"reason\": ");
        print_json_escaped(panvk_res.reason);
        printf("},\n");

        printf("  \"aux_nodes\": {\"dma_heap_system\": %s, \"dri_card0\": %s, \"dri_renderD128\": %s},\n",
               aux.dma_heap_system_ok ? "true" : "false",
               aux.dri_card0_ok ? "true" : "false",
               aux.dri_render128_ok ? "true" : "false");
        printf("  \"host_ndk_vk_zink_ready\": %s,\n", host_zink_ready ? "true" : "false");
        printf("  \"recommended_vk_backend\": \"%s\"\n", rec);
        printf("}\n");
        return 0;
    }

    printf("uProot GPU SoC Bypass Probe (guest_libc=%s)\n",
           guest_libc == UGPU_LIBC_MUSL ? "musl" : "glibc");
    printf("  /dev/kgsl-3d0 (Adreno Turnip): present=%d open=%d devinfo=%d alloc=%d chip_id=0x%08x core=A%uxx mmu=%u hw_ok=%d\n",
           kgsl.present, kgsl.open_ok, kgsl.devinfo_ok, kgsl.alloc_ok,
           kgsl.chip_id, kgsl.adreno_core, kgsl.mmu_enabled, kgsl.turnip_hw_ok);
    printf("    Turnip ICD : ready=%d (%s) %s\n",
           turnip_ready, turnip_res.reason, turnip_ready ? turnip_res.path : "");
    printf("  /dev/mali0    (Mali PanVK)   : present=%d open=%d kbase=%u.%u(%s) set_flags=%d props=%d product=0x%x(r%up%u) arch=v%u(%s) cores=%u l2=%uKiB hw_ok=%d\n",
           mali.present, mali.open_ok, mali.kbase_major, mali.kbase_minor,
           mali.is_csf ? "CSF" : "JM",
           mali.set_flags_ok, mali.gpuprops_ok, mali.product_id, mali.major_rev, mali.minor_rev,
           mali.arch_major, mali_arch_name(mali.arch_major), mali.shader_cores,
           mali.l2_bytes / 1024U, mali.panvk_hw_ok);
    printf("    PanVK ICD  : ready=%d (%s) %s [experimental opt-in: --gpu=panvk]\n",
           panvk_ready, panvk_res.reason, panvk_ready ? panvk_res.path : "");
    printf("  Aux nodes    : dma_heap/system=%d dri/card0=%d dri/renderD128=%d\n",
           aux.dma_heap_system_ok, aux.dri_card0_ok, aux.dri_render128_ok);
    printf("  Host NDK VK  : zink_ready=%d\n", host_zink_ready);
    printf("  Recommended  : %s (EGL/GLES always via uproot-gpud)\n", rec);
    return 0;
}
