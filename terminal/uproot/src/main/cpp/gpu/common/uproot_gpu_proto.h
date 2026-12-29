/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
#ifndef UPROOT_GPU_PROTO_H
#define UPROOT_GPU_PROTO_H

#include <stdint.h>
#include <stdalign.h>
#include <stdatomic.h>

#define UPROOT_GPU_MAGIC          0x55475031U /* "UGP1" */
#define UPROOT_GPU_PROTO_VER      1U

/* Default 4 MiB per-thread memfd layout (demand-paged by kernel) */
#define UGPU_RING_HDR_SIZE        4096U
#define UGPU_C2H_OFF              4096U
#define UGPU_C2H_CAP              (1024U * 1024U)          /* 1 MiB C2H ring */
#define UGPU_H2C_OFF              (UGPU_C2H_OFF + UGPU_C2H_CAP)
#define UGPU_H2C_CAP              (512U * 1024U)           /* 512 KiB H2C reply */
#define UGPU_BULK_OFF             (UGPU_H2C_OFF + UGPU_H2C_CAP)
#define UGPU_BULK_CAP             (2U * 1024U * 1024U)     /* 2 MiB bulk arena */
#define UGPU_RING_TOTAL_SIZE      (UGPU_BULK_OFF + UGPU_BULK_CAP)

/* Packet opcode flags (top bits of opcode_flags) */
#define UGPU_OP_MASK              0x0000FFFFU
#define UGPU_FLAG_SYNC            (1U << 31) /* Host must publish H2C reply & bump h2c_seq */
#define UGPU_FLAG_BULK            (1U << 30) /* Payload references bulk staging arena */
#define UGPU_FLAG_EXPECT_FDS      (1U << 29) /* Host will send FDs over UNIX socket via SCM_RIGHTS */
#define UGPU_FLAG_SEND_FDS        (1U << 28) /* Guest sent FDs over UNIX socket via SCM_RIGHTS */

/* Host GPU capability bitmask */
#define UGPU_CAP_AHB              (1U << 0)  /* AHardwareBuffer_allocate available */
#define UGPU_CAP_AHB_BGRA         (1U << 1)  /* HAL_PIXEL_FORMAT_BGRA_8888 (5) FBO supported */
#define UGPU_CAP_NATIVE_FENCE     (1U << 2)  /* EGL_ANDROID_native_fence_sync available */
#define UGPU_CAP_SURFACELESS      (1U << 3)  /* EGL_KHR_surfaceless_context available */
#define UGPU_CAP_GLES3            (1U << 4)  /* OpenGL ES 3.0+ */
#define UGPU_CAP_GLES31           (1U << 5)  /* OpenGL ES 3.1+ */
#define UGPU_CAP_GLES32           (1U << 6)  /* OpenGL ES 3.2 */
#define UGPU_CAP_MEMFD_FALLBACK   (1U << 7)  /* Surface backing uses memfd instead of AHB */

/* Backing buffer format reported to guest WSI */
#define UGPU_FMT_BGRA8888         1U         /* B,G,R,A bytes in memory (native X11 BGRX / Wayland ARGB8888) */
#define UGPU_FMT_RGBA8888         2U         /* R,G,B,A bytes in memory */

/* Surface backing type */
#define UGPU_BACKING_AHB_DMABUF   1U         /* AHardwareBuffer exported /dmabuf FD */
#define UGPU_BACKING_MEMFD        2U         /* Host-shared memfd (fallback when AHB absent) */

/* Control opcodes (0x0000..0x00FF) */
#define UGPU_OP_WRAP              0x0000U
#define UGPU_OP_NOP               0x0001U
#define UGPU_OP_PING              0x0002U
#define UGPU_OP_GET_CAPS          0x0003U
#define UGPU_OP_QUIT              0x000FU

/* EGL opcodes (0x0100..0x01FF) */
#define UGPU_OP_EGL_GET_CONFIGS       0x0101U
#define UGPU_OP_EGL_CREATE_CONTEXT    0x0102U
#define UGPU_OP_EGL_DESTROY_CONTEXT   0x0103U
#define UGPU_OP_EGL_CREATE_SURFACE    0x0104U
#define UGPU_OP_EGL_DESTROY_SURFACE   0x0105U
#define UGPU_OP_EGL_RESIZE_SURFACE    0x0106U
#define UGPU_OP_EGL_MAKE_CURRENT      0x0107U
#define UGPU_OP_EGL_SWAP_BUFFERS      0x0108U
#define UGPU_OP_EGL_WAIT_GL           0x0109U
#define UGPU_OP_EGL_CREATE_SYNC       0x010AU
#define UGPU_OP_EGL_DESTROY_SYNC      0x010BU
#define UGPU_OP_EGL_CLIENT_WAIT_SYNC  0x010CU
#define UGPU_OP_EGL_WAIT_SYNC         0x010DU
#define UGPU_OP_EGL_CREATE_IMAGE      0x010EU
#define UGPU_OP_EGL_DESTROY_IMAGE     0x010FU
#define UGPU_OP_EGL_QUERY_SURFACE     0x0110U
#define UGPU_OP_EGL_RELEASE_THREAD    0x0111U
#define UGPU_OP_EGL_FLUSH_SURFACE     0x0112U
#define UGPU_OP_EGL_GET_SYNC_ATTRIB   0x0113U
#define UGPU_OP_EGL_CREATE_IMAGE_DMABUF 0x0114U

/* Hand-tuned GLES opcodes (0x0200..0x02FF) */
#define UGPU_OP_GL_GET_STRING             0x0200U
#define UGPU_OP_GL_GET_STRINGI            0x0201U
#define UGPU_OP_GL_GET_ERROR              0x0202U
#define UGPU_OP_GL_GET_INTEGERV           0x0203U
#define UGPU_OP_GL_GET_FLOATV             0x0204U
#define UGPU_OP_GL_GET_BOOLEANV           0x0205U
#define UGPU_OP_GL_GET_INTEGER64V         0x0206U
#define UGPU_OP_GL_GET_INTEGERI_V         0x0207U
#define UGPU_OP_GL_GET_INTEGER64I_V       0x0208U
#define UGPU_OP_GL_GEN_OBJECTS            0x0209U
#define UGPU_OP_GL_DELETE_OBJECTS         0x020AU
#define UGPU_OP_GL_SHADER_SOURCE          0x020BU
#define UGPU_OP_GL_GET_SHADERIV           0x020CU
#define UGPU_OP_GL_GET_SHADER_INFO_LOG    0x020DU
#define UGPU_OP_GL_GET_SHADER_SOURCE      0x020EU
#define UGPU_OP_GL_GET_PROGRAMIV          0x020FU
#define UGPU_OP_GL_GET_PROGRAM_INFO_LOG   0x0210U
#define UGPU_OP_GL_GET_ATTRIB_LOCATION    0x0211U
#define UGPU_OP_GL_GET_UNIFORM_LOCATION   0x0212U
#define UGPU_OP_GL_BIND_ATTRIB_LOCATION   0x0213U
#define UGPU_OP_GL_GET_ACTIVE_ATTRIB      0x0214U
#define UGPU_OP_GL_GET_ACTIVE_UNIFORM     0x0215U
#define UGPU_OP_GL_BUFFER_DATA            0x0216U
#define UGPU_OP_GL_BUFFER_SUB_DATA        0x0217U
#define UGPU_OP_GL_GET_BUFFER_SUB_DATA    0x0218U /* Host readback for glMapBufferRange(READ) */
#define UGPU_OP_GL_TEX_IMAGE_2D           0x0219U
#define UGPU_OP_GL_TEX_SUB_IMAGE_2D       0x021AU
#define UGPU_OP_GL_TEX_IMAGE_3D           0x021BU
#define UGPU_OP_GL_TEX_SUB_IMAGE_3D       0x021CU
#define UGPU_OP_GL_COMPRESSED_TEX_2D      0x021DU
#define UGPU_OP_GL_COMPRESSED_TEX_SUB_2D  0x021EU
#define UGPU_OP_GL_COMPRESSED_TEX_3D      0x021FU
#define UGPU_OP_GL_COMPRESSED_TEX_SUB_3D  0x0220U
#define UGPU_OP_GL_READ_PIXELS            0x0221U
#define UGPU_OP_GL_BIND_FRAMEBUFFER       0x0222U
#define UGPU_OP_GL_CHECK_FBO_STATUS       0x0223U
#define UGPU_OP_GL_VERTEX_ATTRIB_PTR      0x0224U
#define UGPU_OP_GL_VERTEX_ATTRIB_IPTR     0x0225U
#define UGPU_OP_GL_SCRATCH_CLIENT_ARRAYS  0x0226U /* Upload client-side VBO/IBO for Draw* */
#define UGPU_OP_GL_DRAW_ELEMENTS          0x0227U
#define UGPU_OP_GL_DRAW_RANGE_ELEMENTS    0x0228U
#define UGPU_OP_GL_DRAW_ELEMENTS_INST     0x0229U
#define UGPU_OP_GL_UNIFORM_VEC            0x022AU
#define UGPU_OP_GL_UNIFORM_MAT            0x022BU
#define UGPU_OP_GL_DRAW_BUFFERS           0x022CU
#define UGPU_OP_GL_INVALIDATE_FBO         0x022DU
#define UGPU_OP_GL_INVALIDATE_SUB_FBO     0x022EU
#define UGPU_OP_GL_CLEAR_BUFFER_FV        0x022FU
#define UGPU_OP_GL_CLEAR_BUFFER_IV        0x0230U
#define UGPU_OP_GL_CLEAR_BUFFER_UIV       0x0231U
#define UGPU_OP_GL_GET_UNIFORM_BLOCK_IDX  0x0232U
#define UGPU_OP_GL_GET_UNIFORM_INDICES    0x0233U
#define UGPU_OP_GL_GET_ACTIVE_UNIFORMSIV  0x0234U
#define UGPU_OP_GL_GET_ACTIVE_UB_IV       0x0235U
#define UGPU_OP_GL_GET_ACTIVE_UB_NAME     0x0236U
#define UGPU_OP_GL_GET_FRAG_DATA_LOC      0x0237U
#define UGPU_OP_GL_TRANSFORM_FB_VARYINGS  0x0238U
#define UGPU_OP_GL_GET_TF_VARYING         0x0239U
#define UGPU_OP_GL_GET_SHADER_PREC_FMT    0x023AU
#define UGPU_OP_GL_GET_PROGRAM_BINARY     0x023BU
#define UGPU_OP_GL_PROGRAM_BINARY         0x023CU
#define UGPU_OP_GL_GET_TEX_PARAM          0x023DU
#define UGPU_OP_GL_GET_BUFFER_PARAM       0x023EU
#define UGPU_OP_GL_GET_FBO_ATTACH_PARAM   0x023FU
#define UGPU_OP_GL_GET_RBO_PARAM          0x0240U
#define UGPU_OP_GL_GET_VERTEX_ATTRIB      0x0241U
#define UGPU_OP_GL_GET_UNIFORM_VAL        0x0242U
#define UGPU_OP_GL_GET_QUERY_OBJECT       0x0243U
#define UGPU_OP_GL_GET_QUERYIV            0x0244U
#define UGPU_OP_GL_GET_SYNCIV             0x0245U
#define UGPU_OP_GL_FENCE_SYNC             0x0246U
#define UGPU_OP_GL_DELETE_SYNC            0x0247U
#define UGPU_OP_GL_CLIENT_WAIT_SYNC       0x0248U
#define UGPU_OP_GL_WAIT_SYNC              0x0249U
#define UGPU_OP_GL_GET_INTERNALFORMATIV   0x024AU
#define UGPU_OP_GL_TEX_PARAM_V            0x024BU
#define UGPU_OP_GL_SAMPLER_PARAM_V        0x024CU
#define UGPU_OP_GL_GET_SAMPLER_PARAM      0x024DU
#define UGPU_OP_GL_EGL_IMAGE_TEX2D        0x024EU
#define UGPU_OP_GL_EGL_IMAGE_RBO          0x024FU
#define UGPU_OP_GL_GET_PROGRAM_IFACE      0x0250U
#define UGPU_OP_GL_GET_PROGRAM_RES_IDX    0x0251U
#define UGPU_OP_GL_GET_PROGRAM_RES_NAME   0x0252U
#define UGPU_OP_GL_GET_PROGRAM_RES_IV     0x0253U
#define UGPU_OP_GL_GET_PROGRAM_RES_LOC    0x0254U
#define UGPU_OP_GL_SHADER_BINARY          0x0255U
#define UGPU_OP_GL_GET_MULTISAMPLEFV      0x0256U
#define UGPU_OP_GL_VERTEX_ATTRIB_V        0x0257U
#define UGPU_OP_GL_FLUSH_FINISH           0x0258U
#define UGPU_OP_GL_IS_OBJECT              0x0259U
#define UGPU_OP_GL_GET_BOOLEANI_V         0x025AU
#define UGPU_OP_GL_PROG_UNIFORM_VEC       0x025BU
#define UGPU_OP_GL_PROG_UNIFORM_MAT       0x025CU
#define UGPU_OP_GL_READ_BUFFER            0x025DU
#define UGPU_OP_GL_DRAW_ELEM_BASEV        0x025EU
#define UGPU_OP_GL_GET_TEX_LEVEL_PARAM    0x025FU
#define UGPU_OP_GL_GET_ATTACHED_SHADERS   0x0260U
#define UGPU_OP_GL_IS_SYNC                0x0261U
#define UGPU_OP_GL_GET_FBO_PARAM          0x0262U
#define UGPU_OP_GL_DRAW_INDIRECT          0x0263U
#define UGPU_OP_GL_TEX_SAMPLER_I_PARAM    0x0264U
#define UGPU_OP_GL_PROG_PIPELINE_OP       0x0265U

/* Auto-generated GLES scalar/simple opcodes start at 0x1000 */
#define UGPU_OP_GEN_BASE                  0x1000U

/* Object types for UGPU_OP_GL_GEN_OBJECTS / DELETE_OBJECTS / IS_OBJECT */
enum {
    UGPU_OBJ_BUFFER = 1,
    UGPU_OBJ_TEXTURE = 2,
    UGPU_OBJ_FRAMEBUFFER = 3,
    UGPU_OBJ_RENDERBUFFER = 4,
    UGPU_OBJ_VERTEX_ARRAY = 5,
    UGPU_OBJ_QUERY = 6,
    UGPU_OBJ_SAMPLER = 7,
    UGPU_OBJ_TRANSFORM_FEEDBACK = 8,
    UGPU_OBJ_PROGRAM_PIPELINE = 9,
    UGPU_OBJ_SHADER = 10,
    UGPU_OBJ_PROGRAM = 11,
};

/* Uniform vector/matrix sub-types */
enum {
    UGPU_UNIF_1FV = 1, UGPU_UNIF_2FV, UGPU_UNIF_3FV, UGPU_UNIF_4FV,
    UGPU_UNIF_1IV, UGPU_UNIF_2IV, UGPU_UNIF_3IV, UGPU_UNIF_4IV,
    UGPU_UNIF_1UIV, UGPU_UNIF_2UIV, UGPU_UNIF_3UIV, UGPU_UNIF_4UIV,
};
enum {
    UGPU_UMAT_2FV = 1, UGPU_UMAT_3FV, UGPU_UMAT_4FV,
    UGPU_UMAT_2X3FV, UGPU_UMAT_3X2FV,
    UGPU_UMAT_2X4FV, UGPU_UMAT_4X2FV,
    UGPU_UMAT_3X4FV, UGPU_UMAT_4X3FV,
};

/*
 * Lock-free 1:1 shared memfd ringbuffer header (4096 bytes).
 * Strict alignas(64) cacheline separation prevents false sharing on ARM64/x86_64.
 */
typedef struct {
    /* Cacheline 0: written ONLY by host consumer */
    alignas(64) _Atomic uint32_t c2h_head;
    uint8_t _pad0[60];

    /* Cacheline 1: written ONLY by guest producer */
    alignas(64) _Atomic uint32_t c2h_tail;
    uint8_t _pad1[60];

    /* Cacheline 2: sleep/wake handshake & H2C sync reply state */
    alignas(64) _Atomic uint32_t host_sleeping;
    _Atomic uint32_t guest_waiting;
    _Atomic uint32_t h2c_seq;
    _Atomic uint32_t h2c_len;
    _Atomic int32_t  h2c_status;
    _Atomic uint32_t h2c_nfds;
    uint8_t _pad2[40];

    /* Cacheline 3: immutable geometry set once at handshake */
    alignas(64) uint32_t magic;
    uint32_t version;
    uint32_t total_size;
    uint32_t c2h_off;
    uint32_t c2h_cap;
    uint32_t h2c_off;
    uint32_t h2c_cap;
    uint32_t bulk_off;
    uint32_t bulk_cap;
    uint32_t host_caps;
    uint32_t thread_id;
    uint32_t reserved0;
} uproot_gpu_ring_hdr_t;

typedef struct {
    uint32_t opcode_flags;
    uint32_t payload_len;
} uproot_gpu_pkt_t;

/* Initial handshake struct sent over UNIX socket alongside [ring_fd, kick_efd, done_efd] */
typedef struct {
    uint32_t magic;
    uint32_t version;
    uint32_t total_size;
    uint32_t host_caps;
    uint32_t thread_id;
    uint32_t reserved;
} ugpu_handshake_t;

/* Reply to UGPU_OP_GET_CAPS */
typedef struct {
    uint32_t host_caps;
    uint32_t egl_major;
    uint32_t egl_minor;
    uint32_t gl_major;
    uint32_t gl_minor;
    uint32_t max_texture_size;
    uint32_t max_renderbuffer_size;
    uint32_t max_vertex_attribs;
    uint32_t max_color_attachments;
    uint32_t max_samples;
    char     gl_vendor[128];
    char     gl_renderer[128];
    char     gl_version[192];
    char     glsl_version[128];
    char     gl_extensions[4096];
} ugpu_caps_reply_t;

/* EGL request/reply payloads */
typedef struct {
    uint32_t config_id;
    uint32_t share_ctx_id;
    uint32_t client_major;
    uint32_t client_minor;
    uint32_t flags;
} ugpu_egl_create_ctx_req_t;

typedef struct {
    uint32_t ctx_id;
    uint32_t egl_err;
} ugpu_egl_create_ctx_rep_t;

typedef struct {
    uint32_t config_id;
    uint32_t width;
    uint32_t height;
    uint32_t surf_type; /* 1 = window, 2 = pbuffer, 3 = pixmap */
    uint32_t depth_bits;
    uint32_t stencil_bits;
    uint32_t samples;
    uint32_t flags;
} ugpu_egl_create_surf_req_t;

typedef struct {
    uint32_t surf_id;
    uint32_t width;
    uint32_t height;
    uint32_t stride;       /* pixels per row */
    uint32_t buf_size;     /* bytes of backing FD */
    uint32_t format;       /* UGPU_FMT_BGRA8888 / UGPU_FMT_RGBA8888 */
    uint32_t backing_type; /* UGPU_BACKING_AHB_DMABUF / UGPU_BACKING_MEMFD */
    uint32_t num_slots;    /* swapchain slot count (e.g., 2) */
    uint32_t egl_err;
} ugpu_egl_create_surf_rep_t;

typedef struct {
    uint32_t surf_id;
    uint32_t width;
    uint32_t height;
} ugpu_egl_resize_surf_req_t;

typedef struct {
    uint32_t draw_surf_id;
    uint32_t read_surf_id;
    uint32_t ctx_id;
} ugpu_egl_make_current_req_t;

typedef struct {
    uint32_t surf_id;
    uint32_t width;   /* current window width (0 = keep existing) */
    uint32_t height;  /* current window height (0 = keep existing) */
    uint32_t flags;   /* bit 0 = want_fence_fd, bit 1 = flip_y */
} ugpu_egl_swap_req_t;

typedef struct {
    uint32_t slot_idx;
    uint32_t width;
    uint32_t height;
    uint32_t stride;       /* pixels per row */
    uint32_t buf_size;     /* total FD byte size */
    uint32_t format;       /* UGPU_FMT_BGRA8888 / UGPU_FMT_RGBA8888 */
    uint32_t backing_type; /* UGPU_BACKING_AHB_DMABUF / UGPU_BACKING_MEMFD */
    uint32_t resized;      /* 1 if backing FDs were re-exported in this reply */
    uint32_t has_fence_fd; /* 1 if last FD in SCM_RIGHTS is anon_inode:sync_file */
    uint32_t egl_err;
} ugpu_egl_swap_rep_t;

typedef struct {
    uint32_t width;
    uint32_t height;
    uint32_t fourcc;
    uint32_t num_planes;     /* 1 or 2 */
    uint32_t offset[2];
    uint32_t pitch[2];
    uint32_t same_fd;        /* 1 if plane 1 shares plane 0's FD */
    uint32_t color_space;    /* EGL_ITU_REC601_EXT / REC709_EXT / REC2020_EXT */
    uint32_t sample_range;   /* EGL_YUV_NARROW_RANGE_EXT / FULL_RANGE_EXT */
    uint32_t reserved;
} ugpu_egl_dmabuf_req_t;

#define UGPU_ALIGN8(n) (((uint32_t)(n) + 7U) & ~7U)

#endif /* UPROOT_GPU_PROTO_H */
