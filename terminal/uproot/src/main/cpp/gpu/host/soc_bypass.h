/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Phase 6 Tahap 4 — Optional Per-SoC Native Vulkan Bypass Prober & ELF Verifier.
 *
 * Strictly Runtime Capability Probing (ZERO device/brand/uname hardcodes):
 *   - Qualcomm Adreno KGSL (/dev/kgsl-3d0): DEVICE_INFO + GPUMEM_ALLOC_ID SELinux probe
 *   - ARM Mali kbase (/dev/mali0): JM/CSF VERSION_CHECK + SET_FLAGS + GET_GPUPROPS TLV
 *   - Strict ELF64/32 + DT_NEEDED libc match (rejects Bionic & wrong libc!) +
 *     vk_icdGetInstanceProcAddr export check + kernel node string verification.
 *   - Always gracefully falls back to portable uproot-gpud on any mismatch/denial.
 */
#ifndef UPROOT_GPU_SOC_BYPASS_H
#define UPROOT_GPU_SOC_BYPASS_H

#include <stddef.h>
#include <stdint.h>

typedef enum {
    UGPU_BYPASS_OFF    = 0,
    UGPU_BYPASS_AUTO   = 1, /* Turnip KGSL auto-bypass only; PanVK remains opt-in */
    UGPU_BYPASS_TURNIP = 2, /* Explicit Turnip /dev/kgsl-3d0 request */
    UGPU_BYPASS_PANVK  = 3  /* Explicit experimental panvk-kbase /dev/mali0 opt-in */
} ugpu_bypass_mode_t;

typedef enum {
    UGPU_LIBC_GLIBC = 0,
    UGPU_LIBC_MUSL  = 1
} ugpu_guest_libc_t;

typedef enum {
    UGPU_BYPASS_RES_NONE = 0,
    UGPU_BYPASS_RES_SO   = 1, /* Standalone .so host path -> map via 00_uproot_icd.json */
    UGPU_BYPASS_RES_JSON = 2  /* Guest-rootfs icd.d JSON path -> VK_ICD_FILENAMES (0 dupes) */
} ugpu_bypass_res_kind_t;

typedef struct {
    int      present;
    int      open_ok;
    int      open_errno;
    int      devinfo_ok;
    int      alloc_ok;
    int      alloc_errno;
    uint32_t device_id;
    uint32_t chip_id;
    uint32_t gpu_id;
    uint32_t mmu_enabled;
    uint64_t gmem_sizebytes;
    uint32_t adreno_core;   /* e.g. 6 for A6xx, 7 for A7xx */
    int      turnip_hw_ok;  /* mmu_enabled && adreno_core >= 6 && alloc_ok */
} ugpu_kgsl_info_t;

typedef struct {
    int      present;
    int      open_ok;
    int      open_errno;
    int      is_csf;
    uint16_t kbase_major;
    uint16_t kbase_minor;
    int      set_flags_ok;
    int      gpuprops_ok;
    uint32_t product_id;
    uint32_t major_rev;
    uint32_t minor_rev;
    uint32_t arch_major;    /* (product_id >> 12) & 0xF (6/7=Bifrost, 9/10=Valhall, ...) */
    uint32_t l2_bytes;
    uint32_t shader_cores;
    int      panvk_hw_ok;   /* set_flags_ok && gpuprops_ok && arch_major >= 6 */
} ugpu_mali_info_t;

typedef struct {
    int dma_heap_system_ok;
    int dri_card0_ok;
    int dri_render128_ok;
} ugpu_aux_nodes_t;

typedef struct {
    ugpu_bypass_res_kind_t kind;
    char backend[16];       /* "turnip" or "panvk" */
    char path[512];         /* Host .so path (RES_SO) or guest .json path (RES_JSON) */
    char reason[160];       /* Diagnostic reason when NONE or active */
} ugpu_bypass_result_t;

/* Low-level hardware probes (read-only / self-cleaning) */
void ugpu_probe_kgsl(ugpu_kgsl_info_t *out);
void ugpu_probe_mali(ugpu_mali_info_t *out);
void ugpu_probe_aux_nodes(ugpu_aux_nodes_t *out);

/* Verify a candidate Vulkan ICD .so against architecture, guest libc, ICD export, and kmd marker */
int ugpu_verify_bypass_icd(
    const char        *host_so_path,
    ugpu_guest_libc_t  guest_libc,
    const char        *required_dev_marker, /* "/dev/kgsl-3d0" or "/dev/mali0" */
    char              *reason_out,
    size_t             reason_sz
);

/* Resolve optional per-SoC bypass (returns 1 if bypass activated, 0 to stay on uproot-gpud) */
int ugpu_resolve_soc_bypass(
    ugpu_bypass_mode_t    mode,
    const char           *rootfs_dir,
    const char           *upper_dir,
    const char           *bin_dir,
    ugpu_guest_libc_t     guest_libc,
    int                   verbose,
    ugpu_bypass_result_t *out
);

/* Standalone CLI probe (--probe-soc [--json]) */
int ugpu_run_probe_soc_cli(
    const char        *rootfs_dir,
    const char        *upper_dir,
    const char        *bin_dir,
    ugpu_guest_libc_t  guest_libc,
    int                as_json
);

#endif /* UPROOT_GPU_SOC_BYPASS_H */
