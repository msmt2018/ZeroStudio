/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Phase 7 Endgame — Virtual /dev/dri/renderD128 (virtio-gpu DRM + VirGL + Venus)
 * Shared freestanding-safe wire protocol between core src/vdrm.c and host
 * gpu/host/vdrm_host.c inside uproot-gpud.
 *
 * Strict rule: ONLY <stdint.h> types — zero libc/system header dependencies so
 * freestanding zero-libc src/vdrm.c compiles cleanly on aarch64, x86_64, armv7l.
 */
#ifndef UPROOT_VDRM_PROTO_H
#define UPROOT_VDRM_PROTO_H

#include <stdint.h>

/* First 4 bytes sent on uproot-gpud UNIX socket to enter VDRM mode (vs UGPU) */
#define UGPU_VDRM_MAGIC          0x4D524456U /* "VDRM" LE */
#define UGPU_VDRM_PROTO_VER      1U

/* Virtual DRM device identity (virtio-gpu PCI 1af4:1050, renderD128 = 226:128) */
#define UGPU_VDRM_MAJOR          226U
#define UGPU_VDRM_MINOR          128U
#define UGPU_VDRM_PCI_VENDOR     0x1AF4U
#define UGPU_VDRM_PCI_DEVICE     0x1050U
#define UGPU_VDRM_PCI_SUB_VENDOR 0x1AF4U
#define UGPU_VDRM_PCI_SUB_DEVICE 0x1100U

/* Mode bitmask for uproot-gpud --enable-vdrm */
#define UGPU_VDRM_CAP_VIRGL      (1U << 0)
#define UGPU_VDRM_CAP_VENUS      (1U << 1)
#define UGPU_VDRM_CAP_ALL        (UGPU_VDRM_CAP_VIRGL | UGPU_VDRM_CAP_VENUS)

/* RPC Opcodes */
enum {
    VDRM_OP_HELLO                = 0x01U,
    VDRM_OP_GETPARAM             = 0x02U,
    VDRM_OP_GET_CAPS             = 0x03U,
    VDRM_OP_CONTEXT_INIT         = 0x04U,
    VDRM_OP_RESOURCE_CREATE      = 0x05U,
    VDRM_OP_RESOURCE_CREATE_BLOB = 0x06U,
    VDRM_OP_RESOURCE_INFO        = 0x07U,
    VDRM_OP_MAP                  = 0x08U,
    VDRM_OP_EXECBUFFER           = 0x09U,
    VDRM_OP_TRANSFER_TO_HOST     = 0x0AU,
    VDRM_OP_TRANSFER_FROM_HOST   = 0x0BU,
    VDRM_OP_WAIT                 = 0x0CU,
    VDRM_OP_GEM_CLOSE            = 0x0DU,
    VDRM_OP_PRIME_HANDLE_TO_FD   = 0x0EU,
    VDRM_OP_PRIME_FD_TO_HANDLE   = 0x0FU,
    VDRM_OP_GET_BO_FD            = 0x10U, /* mmap(vdrm_fd, fake_offset) -> SCM_RIGHTS BO fd */
    VDRM_OP_SYNCOBJ_CREATE       = 0x11U,
    VDRM_OP_SYNCOBJ_DESTROY      = 0x12U,
    VDRM_OP_SYNCOBJ_HANDLE_TO_FD = 0x13U,
    VDRM_OP_SYNCOBJ_FD_TO_HANDLE = 0x14U,
    VDRM_OP_SYNCOBJ_WAIT         = 0x15U,
    VDRM_OP_SYNCOBJ_RESET        = 0x16U,
    VDRM_OP_SYNCOBJ_SIGNAL       = 0x17U,
    VDRM_OP_SYNCOBJ_TIMELINE_WAIT   = 0x18U,
    VDRM_OP_SYNCOBJ_QUERY           = 0x19U,
    VDRM_OP_SYNCOBJ_TRANSFER        = 0x1AU,
    VDRM_OP_SYNCOBJ_TIMELINE_SIGNAL = 0x1BU,
    VDRM_OP_SYNCOBJ_EVENTFD         = 0x1CU
};

#define VDRM_MSG_HAS_FD          (1U << 0)
#define VDRM_MAX_PAYLOAD         (4U * 1024U * 1024U) /* 4 MiB max execbuf/caps */

typedef struct {
    uint32_t op;
    uint32_t flags;       /* VDRM_MSG_HAS_FD if 1 SCM_RIGHTS FD attached */
    uint32_t payload_len;
    uint32_t arg0;
} vdrm_req_hdr_t;

typedef struct {
    int32_t  err;         /* 0 or negative Linux errno (e.g. -EINVAL) */
    uint32_t flags;       /* VDRM_MSG_HAS_FD if 1 SCM_RIGHTS FD attached */
    uint32_t payload_len;
    uint32_t res0;
} vdrm_rep_hdr_t;

typedef struct {
    uint32_t magic;       /* UGPU_VDRM_MAGIC */
    uint32_t proto_ver;   /* UGPU_VDRM_PROTO_VER */
    int32_t  guest_pid;
    uint32_t flags;       /* bit0: has event_pipe_wfd via SCM_RIGHTS */
} vdrm_hello_req_t;

typedef struct {
    uint32_t ctx_id;
    uint32_t capset_mask; /* Bitmask of VIRTGPU_DRM_CAPSET_* */
    uint32_t max_rings;
    uint32_t flags;
} vdrm_hello_rep_t;

/* Mirrors Linux struct drm_virtgpu_resource_create (56 B) */
typedef struct {
    uint32_t target;
    uint32_t format;
    uint32_t bind;
    uint32_t width;
    uint32_t height;
    uint32_t depth;
    uint32_t array_size;
    uint32_t last_level;
    uint32_t nr_samples;
    uint32_t flags;
    uint32_t bo_handle;
    uint32_t res_handle;
    uint32_t size;
    uint32_t stride;
} vdrm_res_create_t;

typedef struct {
    vdrm_res_create_t rc;
    uint64_t          mmap_offset;
} vdrm_res_create_rep_t;

/* Request header for VDRM_OP_RESOURCE_CREATE_BLOB (followed by cmd[cmd_size]) */
typedef struct {
    uint32_t blob_mem;
    uint32_t blob_flags;
    uint32_t cmd_size;
    uint32_t pad;
    uint64_t size;
    uint64_t blob_id;
} vdrm_res_create_blob_req_t;

typedef struct {
    uint32_t bo_handle;
    uint32_t res_handle;
    uint64_t size;
    uint64_t mmap_offset;
} vdrm_res_create_blob_rep_t;

typedef struct {
    uint32_t bo_handle;
    uint32_t res_handle;
    uint32_t size;
    uint32_t blob_mem;
} vdrm_res_info_t;

typedef struct {
    uint32_t cap_set_id;
    uint32_t cap_set_ver;
    uint32_t size;
    uint32_t pad;
} vdrm_get_caps_req_t;

typedef struct {
    uint64_t param;
    uint64_t value;
} vdrm_ctx_param_t;

/* Wire payload for VDRM_OP_EXECBUFFER:
 *   vdrm_execbuf_req_t
 *   uint32_t bo_handles[num_bo_handles]
 *   vdrm_execbuf_syncobj_t in_syncobjs[num_in_syncobjs]
 *   vdrm_execbuf_syncobj_t out_syncobjs[num_out_syncobjs]
 *   uint8_t cmd[cmd_size]
 */
typedef struct {
    uint32_t handle;
    uint32_t flags;
    uint64_t point;
} vdrm_execbuf_syncobj_t;

typedef struct {
    uint32_t flags;
    uint32_t cmd_size;
    uint32_t ring_idx;
    uint32_t num_bo_handles;
    uint32_t num_in_syncobjs;
    uint32_t num_out_syncobjs;
} vdrm_execbuf_req_t;

/* Mirrors Linux struct drm_virtgpu_3d_transfer_{to,from}_host */
typedef struct {
    uint32_t bo_handle;
    uint32_t x, y, z, w, h, d;
    uint32_t level;
    uint32_t offset;
    uint32_t stride;
    uint32_t layer_stride;
} vdrm_transfer_req_t;

typedef struct {
    uint32_t handle;
    uint32_t flags;
} vdrm_wait_req_t;

typedef struct {
    uint64_t mmap_offset;
} vdrm_get_bo_fd_req_t;

typedef struct {
    uint64_t bo_size;
    uint64_t bo_base_offset;
} vdrm_get_bo_fd_rep_t;

typedef struct {
    uint32_t handle;
    uint32_t flags;
    uint64_t mmap_offset;
    uint64_t size;
} vdrm_prime_rep_t;

/* Syncobj wire structs */
typedef struct {
    uint32_t handle;
    uint32_t flags;
    int32_t  fd;
    uint32_t pad;
} vdrm_syncobj_handle_t;

typedef struct {
    int64_t  timeout_nsec;
    uint32_t count_handles;
    uint32_t flags;
    uint32_t first_signaled;
    uint32_t pad;
} vdrm_syncobj_wait_req_t; /* followed by uint32_t handles[count], optional uint64_t points[count] */

typedef struct {
    uint32_t first_signaled;
    uint32_t pad;
} vdrm_syncobj_wait_rep_t;

typedef struct {
    uint32_t src_handle;
    uint32_t dst_handle;
    uint64_t src_point;
    uint64_t dst_point;
    uint32_t flags;
    uint32_t pad;
} vdrm_syncobj_transfer_t;

typedef struct {
    uint32_t handle;
    uint32_t flags;
    uint64_t point;
} vdrm_syncobj_eventfd_req_t; /* eventfd passed via SCM_RIGHTS */

#endif /* UPROOT_VDRM_PROTO_H */
