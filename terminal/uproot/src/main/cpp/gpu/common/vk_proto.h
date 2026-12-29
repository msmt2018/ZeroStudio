/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Phase 6 Tahap 3A — Core Vulkan 1.1 Wire Protocol (Host <-> Guest).
 * Strictly isolated in opcode range 0x4000..0x40FF (0 impact on EGL/GLES).
 */
#ifndef UPROOT_VK_PROTO_H
#define UPROOT_VK_PROTO_H

#include <stdint.h>

/* Vulkan opcodes (0x4000..0x40FF) */
#define UGPU_OP_VK_PROBE                    0x4001U
#define UGPU_OP_VK_GET_FORMAT_PROPS         0x4002U
#define UGPU_OP_VK_GET_IMAGE_FORMAT_PROPS   0x4003U
#define UGPU_OP_VK_GET_PD_EXTS              0x4004U
#define UGPU_OP_VK_GET_PD_PROPS2            0x4005U
#define UGPU_OP_VK_GET_PD_FEATURES2         0x4006U

#define UGPU_OP_VK_CREATE_DEVICE            0x4020U
#define UGPU_OP_VK_DESTROY_DEVICE           0x4021U
#define UGPU_OP_VK_DEVICE_WAIT_IDLE         0x4022U
#define UGPU_OP_VK_QUEUE_SUBMIT             0x4023U
#define UGPU_OP_VK_QUEUE_WAIT_IDLE          0x4024U

#define UGPU_OP_VK_ALLOC_MEMORY             0x4030U
#define UGPU_OP_VK_FREE_MEMORY              0x4031U
#define UGPU_OP_VK_FLUSH_MEMORY             0x4032U
#define UGPU_OP_VK_INVALIDATE_MEMORY        0x4033U
#define UGPU_OP_VK_CREATE_FENCE             0x4034U
#define UGPU_OP_VK_DESTROY_FENCE            0x4035U
#define UGPU_OP_VK_RESET_FENCES             0x4036U
#define UGPU_OP_VK_GET_FENCE_STATUS         0x4037U
#define UGPU_OP_VK_WAIT_FENCES              0x4038U
#define UGPU_OP_VK_CREATE_SEMAPHORE         0x4039U
#define UGPU_OP_VK_DESTROY_SEMAPHORE        0x403AU
#define UGPU_OP_VK_CREATE_EVENT             0x403BU
#define UGPU_OP_VK_DESTROY_EVENT            0x403CU
#define UGPU_OP_VK_GET_EVENT_STATUS         0x403DU
#define UGPU_OP_VK_SET_EVENT                0x403EU
#define UGPU_OP_VK_RESET_EVENT              0x403FU
#define UGPU_OP_VK_GET_SEM_COUNTER          0x4040U
#define UGPU_OP_VK_WAIT_SEMAPHORES          0x4041U
#define UGPU_OP_VK_SIGNAL_SEMAPHORE         0x4042U

#define UGPU_OP_VK_CREATE_BUFFER            0x4050U
#define UGPU_OP_VK_DESTROY_BUFFER           0x4051U
#define UGPU_OP_VK_GET_BUFFER_MEM_REQS      0x4052U
#define UGPU_OP_VK_BIND_BUFFER_MEM          0x4053U
#define UGPU_OP_VK_CREATE_BUFFER_VIEW       0x4054U
#define UGPU_OP_VK_DESTROY_BUFFER_VIEW      0x4055U
#define UGPU_OP_VK_CREATE_IMAGE             0x4056U
#define UGPU_OP_VK_DESTROY_IMAGE            0x4057U
#define UGPU_OP_VK_GET_IMAGE_MEM_REQS       0x4058U
#define UGPU_OP_VK_GET_IMAGE_SUBRES_LAYOUT  0x4059U
#define UGPU_OP_VK_BIND_IMAGE_MEM           0x405AU
#define UGPU_OP_VK_CREATE_IMAGE_VIEW        0x405BU
#define UGPU_OP_VK_DESTROY_IMAGE_VIEW       0x405CU
#define UGPU_OP_VK_CREATE_SAMPLER           0x405DU
#define UGPU_OP_VK_DESTROY_SAMPLER          0x405EU
#define UGPU_OP_VK_GET_BUF_DEV_ADDR         0x405FU

#define UGPU_OP_VK_CREATE_SHADER_MODULE     0x4070U
#define UGPU_OP_VK_DESTROY_SHADER_MODULE    0x4071U
#define UGPU_OP_VK_CREATE_DESC_SET_LAYOUT   0x4072U
#define UGPU_OP_VK_DESTROY_DESC_SET_LAYOUT  0x4073U
#define UGPU_OP_VK_CREATE_PIPELINE_LAYOUT   0x4074U
#define UGPU_OP_VK_DESTROY_PIPELINE_LAYOUT  0x4075U
#define UGPU_OP_VK_CREATE_PIPELINE_CACHE    0x4076U
#define UGPU_OP_VK_DESTROY_PIPELINE_CACHE   0x4077U
#define UGPU_OP_VK_GET_PIPELINE_CACHE_DATA  0x4078U
#define UGPU_OP_VK_MERGE_PIPELINE_CACHES    0x4079U
#define UGPU_OP_VK_CREATE_RENDER_PASS       0x407AU
#define UGPU_OP_VK_DESTROY_RENDER_PASS      0x407BU
#define UGPU_OP_VK_GET_RENDER_AREA_GRAN     0x407CU
#define UGPU_OP_VK_CREATE_FRAMEBUFFER       0x407DU
#define UGPU_OP_VK_DESTROY_FRAMEBUFFER      0x407EU
#define UGPU_OP_VK_CREATE_GRAPHICS_PIPE     0x407FU
#define UGPU_OP_VK_CREATE_COMPUTE_PIPE      0x4080U
#define UGPU_OP_VK_DESTROY_PIPELINE         0x4081U
#define UGPU_OP_VK_CREATE_DESC_POOL         0x4082U
#define UGPU_OP_VK_DESTROY_DESC_POOL        0x4083U
#define UGPU_OP_VK_RESET_DESC_POOL          0x4084U
#define UGPU_OP_VK_ALLOC_DESC_SETS          0x4085U
#define UGPU_OP_VK_FREE_DESC_SETS           0x4086U
#define UGPU_OP_VK_UPDATE_DESC_SETS         0x4087U
#define UGPU_OP_VK_CREATE_QUERY_POOL        0x4088U
#define UGPU_OP_VK_DESTROY_QUERY_POOL       0x4089U
#define UGPU_OP_VK_GET_QUERY_POOL_RESULTS   0x408AU
#define UGPU_OP_VK_CREATE_RENDER_PASS2      0x408BU
#define UGPU_OP_VK_RESET_QUERY_POOL_HOST    0x408CU

#define UGPU_OP_VK_CREATE_CMD_POOL          0x40A0U
#define UGPU_OP_VK_DESTROY_CMD_POOL         0x40A1U
#define UGPU_OP_VK_RESET_CMD_POOL           0x40A2U
#define UGPU_OP_VK_ALLOC_CMD_BUFS           0x40A3U
#define UGPU_OP_VK_FREE_CMD_BUFS            0x40A4U
#define UGPU_OP_VK_RESET_CMD_BUF            0x40A5U
#define UGPU_OP_VK_RECORD_CMD_BUF           0x40A6U

#define UGPU_OP_VK_CREATE_SWAPCHAIN         0x40B0U
#define UGPU_OP_VK_DESTROY_SWAPCHAIN        0x40B1U
#define UGPU_OP_VK_PRESENT_SWAPCHAIN        0x40B2U
#define UGPU_OP_VK_ACQUIRE_SIGNAL           0x40B3U

/* Limits for wire tables */
#define UGPU_VK_MAX_QUEUES                  8U
#define UGPU_VK_MAX_SWAP_IMAGES             4U
#define UGPU_VK_MAX_ADV_EXTS                96U

/* Compact command stream opcodes inside UGPU_OP_VK_RECORD_CMD_BUF */
enum {
    UVK_CMD_BIND_PIPELINE            = 1,
    UVK_CMD_SET_VIEWPORT             = 2,
    UVK_CMD_SET_SCISSOR              = 3,
    UVK_CMD_SET_LINE_WIDTH           = 4,
    UVK_CMD_SET_DEPTH_BIAS           = 5,
    UVK_CMD_SET_BLEND_CONSTANTS      = 6,
    UVK_CMD_SET_DEPTH_BOUNDS         = 7,
    UVK_CMD_SET_STENCIL_CMP_MASK     = 8,
    UVK_CMD_SET_STENCIL_WR_MASK      = 9,
    UVK_CMD_SET_STENCIL_REF          = 10,
    UVK_CMD_BIND_DESC_SETS           = 11,
    UVK_CMD_BIND_INDEX_BUFFER        = 12,
    UVK_CMD_BIND_VERTEX_BUFFERS      = 13,
    UVK_CMD_DRAW                     = 14,
    UVK_CMD_DRAW_INDEXED             = 15,
    UVK_CMD_DRAW_INDIRECT            = 16,
    UVK_CMD_DRAW_INDEXED_INDIRECT    = 17,
    UVK_CMD_DISPATCH                 = 18,
    UVK_CMD_DISPATCH_INDIRECT        = 19,
    UVK_CMD_COPY_BUFFER              = 20,
    UVK_CMD_COPY_IMAGE               = 21,
    UVK_CMD_BLIT_IMAGE               = 22,
    UVK_CMD_COPY_BUFFER_TO_IMAGE     = 23,
    UVK_CMD_COPY_IMAGE_TO_BUFFER     = 24,
    UVK_CMD_UPDATE_BUFFER            = 25,
    UVK_CMD_FILL_BUFFER              = 26,
    UVK_CMD_CLEAR_COLOR_IMAGE        = 27,
    UVK_CMD_CLEAR_DEPTH_STENCIL      = 28,
    UVK_CMD_CLEAR_ATTACHMENTS        = 29,
    UVK_CMD_RESOLVE_IMAGE            = 30,
    UVK_CMD_SET_EVENT                = 31,
    UVK_CMD_RESET_EVENT              = 32,
    UVK_CMD_WAIT_EVENTS              = 33,
    UVK_CMD_PIPELINE_BARRIER         = 34,
    UVK_CMD_BEGIN_QUERY              = 35,
    UVK_CMD_END_QUERY                = 36,
    UVK_CMD_RESET_QUERY_POOL         = 37,
    UVK_CMD_WRITE_TIMESTAMP          = 38,
    UVK_CMD_COPY_QUERY_RESULTS       = 39,
    UVK_CMD_PUSH_CONSTANTS           = 40,
    UVK_CMD_BEGIN_RENDER_PASS        = 41,
    UVK_CMD_NEXT_SUBPASS             = 42,
    UVK_CMD_END_RENDER_PASS          = 43,
    UVK_CMD_EXECUTE_COMMANDS         = 44,
    UVK_CMD_SET_DEVICE_MASK          = 45,
    UVK_CMD_DISPATCH_BASE            = 46,
    UVK_CMD_BEGIN_RENDER_PASS2       = 47,
    UVK_CMD_NEXT_SUBPASS2            = 48,
    UVK_CMD_END_RENDER_PASS2         = 49,
    UVK_CMD_SET_LINE_STIPPLE         = 50,
    UVK_CMD_BIND_TF_BUFFERS          = 51,
    UVK_CMD_BEGIN_TF                 = 52,
    UVK_CMD_END_TF                   = 53,
    UVK_CMD_BEGIN_QUERY_INDEXED         = 54,
    UVK_CMD_END_QUERY_INDEXED           = 55,
    UVK_CMD_DRAW_INDIRECT_BYTE_COUNT    = 56,
    UVK_CMD_BEGIN_RENDERING             = 57,
    UVK_CMD_END_RENDERING               = 58,
    UVK_CMD_DRAW_INDIRECT_COUNT         = 59,
    UVK_CMD_DRAW_INDEXED_INDIRECT_COUNT = 60,
};

/* Common fixed wire structs (all naturally aligned, explicit padding) */
typedef struct {
    int32_t  vk_res;
    uint32_t obj_id;
} uvk_id_rep_t;

typedef struct {
    uint32_t dev_id;
    uint32_t obj_id;
} uvk_dev_obj_req_t;

typedef struct {
    uint32_t mem_id;
    uint32_t _pad;
    uint64_t offset;
    uint64_t size;
} uvk_mem_range_t;

typedef struct {
    int32_t  vk_res;
    uint32_t has_vk;
    uint32_t api_version;
    uint32_t num_queue_families;
    uint32_t props_size;
    uint32_t features_size;
    uint32_t mem_props_size;
    uint32_t qf_props_size;
    /* Followed by raw VkPhysicalDeviceProperties, VkPhysicalDeviceFeatures,
     * VkPhysicalDeviceMemoryProperties, and num_queue_families * VkQueueFamilyProperties. */
} uvk_probe_rep_t;

typedef struct {
    uint32_t queue_family_index;
    uint32_t queue_count;
} uvk_queue_req_t;

typedef struct {
    uint32_t num_queue_reqs;
    uint32_t num_exts;
    uint32_t has_features;
    uint32_t has_ext_feats;
    /* Followed by:
     *   num_queue_reqs * uvk_queue_req_t
     *   optional VkPhysicalDeviceFeatures (if has_features)
     *   num_exts * char[256] (extension names)
     *   optional uvk_feats2_bundle_t (if has_ext_feats)
     */
} uvk_create_dev_req_t;

typedef struct {
    int32_t  vk_res;
    uint32_t dev_id;
    uint32_t num_queues;
    uint32_t _pad;
    uint32_t queue_ids[UGPU_VK_MAX_QUEUES];
    uint32_t queue_fams[UGPU_VK_MAX_QUEUES];
    uint32_t queue_idxs[UGPU_VK_MAX_QUEUES];
} uvk_create_dev_rep_t;

typedef struct {
    uint32_t dev_id;
    uint32_t memory_type_index;
    uint64_t allocation_size;
    uint32_t dedicated_image_id;
    uint32_t dedicated_buffer_id;
    uint32_t alloc_flags;   /* VkMemoryAllocateFlags (e.g. DEVICE_ADDRESS_BIT) */
    uint32_t _pad_af;
} uvk_alloc_mem_req_t;

typedef struct {
    int32_t  vk_res;
    uint32_t mem_id;
    uint32_t has_fd;        /* 1 = memfd sent via SCM_RIGHTS for HOST_VISIBLE mapping */
    uint32_t is_coherent;   /* 1 = HOST_COHERENT */
    uint64_t mapped_size;
} uvk_alloc_mem_rep_t;

typedef struct {
    uint32_t dev_id;
    uint32_t num_ranges;
    /* Followed by num_ranges * uvk_mem_range_t */
} uvk_mem_ranges_req_t;

typedef struct {
    uint32_t dev_id;
    uint32_t width;
    uint32_t height;
    uint32_t format;        /* VkFormat */
    uint32_t image_count;
    uint32_t image_usage;
    uint32_t sharing_mode;
    uint32_t flags;         /* VkSwapchainCreateFlagsKHR */
    /* Optional trailing: uint32_t view_fmt_cnt + view_fmt_cnt * uint32_t */
} uvk_create_swapchain_req_t;

typedef struct {
    int32_t  vk_res;
    uint32_t swapchain_id;
    uint32_t image_count;
    uint32_t stride;        /* pixels per row */
    uint32_t buf_size;      /* bytes per slot */
    uint32_t wsi_fmt;       /* UGPU_FMT_BGRA8888 */
    uint32_t image_ids[UGPU_VK_MAX_SWAP_IMAGES];
    /* Followed by image_count memfd FDs via SCM_RIGHTS */
} uvk_create_swapchain_rep_t;

typedef struct {
    uint32_t dev_id;
    uint32_t queue_id;
    uint32_t swapchain_id;
    uint32_t image_index;
    uint32_t num_wait_sems;
    uint32_t _pad;
    /* Followed by num_wait_sems * uint32_t sem_ids */
} uvk_present_req_t;

/* Header for every binary record inside UGPU_OP_VK_RECORD_CMD_BUF stream */
typedef struct {
    uint32_t op;
    uint32_t len;           /* bytes following this header */
} uvk_cmd_hdr_t;

/* Additional fixed wire structs shared by host & guest */
typedef struct {
    uint32_t format;
    uint32_t type;
    uint32_t tiling;
    uint32_t usage;
    uint32_t flags;
} uvk_img_fmt_req_t;

typedef struct {
    uint32_t dev_id;
    uint32_t flags;
    uint32_t usage;
    uint32_t sharing_mode;
    uint32_t qf_count;
    uint32_t _pad;
    uint64_t size;
} uvk_create_buf_req_t;

typedef struct {
    uint32_t dev_id;
    uint32_t flags;
    uint32_t buf_id;
    uint32_t format;
    uint64_t offset;
    uint64_t range;
} uvk_create_buf_view_req_t;

typedef struct {
    uint32_t dev_id;
    uint32_t flags;
    uint32_t image_type;
    uint32_t format;
    uint32_t width;
    uint32_t height;
    uint32_t depth;
    uint32_t mip_levels;
    uint32_t array_layers;
    uint32_t samples;
    uint32_t tiling;
    uint32_t usage;
    uint32_t sharing_mode;
    uint32_t initial_layout;
    uint32_t qf_count;
    uint32_t _pad;
} uvk_create_img_req_t;

typedef struct {
    uint32_t dev_id;
    uint32_t flags;
    uint32_t img_id;
    uint32_t view_type;
    uint32_t format;
    uint32_t comp_r;
    uint32_t comp_g;
    uint32_t comp_b;
    uint32_t comp_a;
    uint32_t aspect_mask;
    uint32_t base_mip_level;
    uint32_t level_count;
    uint32_t base_array_layer;
    uint32_t layer_count;
    uint32_t usage_override; /* non-zero => VkImageViewUsageCreateInfo */
} uvk_create_img_view_req_t;

typedef struct {
    uint32_t dev_id;
    uint32_t flags;
    uint32_t mag_filter;
    uint32_t min_filter;
    uint32_t mipmap_mode;
    uint32_t addr_u;
    uint32_t addr_v;
    uint32_t addr_w;
    float    mip_lod_bias;
    uint32_t anisotropy_enable;
    float    max_anisotropy;
    uint32_t compare_enable;
    uint32_t compare_op;
    float    min_lod;
    float    max_lod;
    uint32_t border_color;
    uint32_t unnormalized_coords;
    uint32_t has_custom_border;
    uint32_t custom_border_fmt;
    uint32_t custom_border_rgba[4];
} uvk_create_sampler_req_t;

/* Shared Properties2 / Features2 bundles for Tahap 3B (Zink & Vulkan 1.1+ exts) */
#define UVK_P2_ID           (1ULL << 0)
#define UVK_P2_SUBGROUP     (1ULL << 1)
#define UVK_P2_PT_CLIP      (1ULL << 2)
#define UVK_P2_MULTIVIEW    (1ULL << 3)
#define UVK_P2_PROT_MEM     (1ULL << 4)
#define UVK_P2_MAINT3       (1ULL << 5)
#define UVK_P2_DRIVER       (1ULL << 6)
#define UVK_P2_TIMELINE     (1ULL << 7)
#define UVK_P2_DS_RESOLVE   (1ULL << 8)
#define UVK_P2_FLOAT_CTRL   (1ULL << 9)
#define UVK_P2_CUSTOM_BC    (1ULL << 10)
#define UVK_P2_PROVOKING    (1ULL << 11)
#define UVK_P2_LINE_RAST    (1ULL << 12)
#define UVK_P2_XFB          (1ULL << 13)
#define UVK_P2_VTX_DIV      (1ULL << 14)
#define UVK_P2_SUBGROUP_SZ  (1ULL << 15)
#define UVK_P2_MAINT4       (1ULL << 16)
#define UVK_P2_MAINT5       (1ULL << 17)
#define UVK_P2_ROB2         (1ULL << 18)

#define UVK_F2_16BIT        (1ULL << 0)
#define UVK_F2_MULTIVIEW    (1ULL << 1)
#define UVK_F2_VAR_PTR      (1ULL << 2)
#define UVK_F2_PROT_MEM     (1ULL << 3)
#define UVK_F2_YCBCR        (1ULL << 4)
#define UVK_F2_DRAW_PARAMS  (1ULL << 5)
#define UVK_F2_F16_I8       (1ULL << 6)
#define UVK_F2_8BIT         (1ULL << 7)
#define UVK_F2_TIMELINE     (1ULL << 8)
#define UVK_F2_IMAGELESS_FB (1ULL << 9)
#define UVK_F2_SEP_DS_LAY   (1ULL << 10)
#define UVK_F2_UBO_STD      (1ULL << 11)
#define UVK_F2_VK_MEM_MODEL (1ULL << 12)
#define UVK_F2_SCALAR_BLK   (1ULL << 13)
#define UVK_F2_IDX_U8       (1ULL << 14)
#define UVK_F2_4444_FMTS    (1ULL << 15)
#define UVK_F2_IMG_ROBUST   (1ULL << 16)
#define UVK_F2_CUSTOM_BC    (1ULL << 17)
#define UVK_F2_PROVOKING    (1ULL << 18)
#define UVK_F2_LINE_RAST    (1ULL << 19)
#define UVK_F2_XFB          (1ULL << 20)
#define UVK_F2_HOST_QRESET  (1ULL << 21)
#define UVK_F2_VTX_DIV      (1ULL << 22)
#define UVK_F2_DEPTH_CLIP   (1ULL << 23)
#define UVK_F2_BDA          (1ULL << 24)
#define UVK_F2_SUBGROUP_EXT (1ULL << 25)
#define UVK_F2_SUBGROUP_SZ  (1ULL << 26)
#define UVK_F2_SYNC2        (1ULL << 27)
#define UVK_F2_DYNR         (1ULL << 28)
#define UVK_F2_MAINT4       (1ULL << 29)
#define UVK_F2_DEMOTE       (1ULL << 30)
#define UVK_F2_MAINT5       (1ULL << 31)
#define UVK_F2_ROB2         (1ULL << 32)

#ifdef VK_VERSION_1_0
#ifndef VK_KHR_MAINTENANCE_5_EXTENSION_NAME
/* Compatibility ABI definitions when building against pre-1.3.261 Vulkan headers */
#define VK_KHR_MAINTENANCE_5_EXTENSION_NAME "VK_KHR_maintenance5"
#define VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MAINTENANCE_5_FEATURES_KHR   ((VkStructureType)1000470000)
#define VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MAINTENANCE_5_PROPERTIES_KHR ((VkStructureType)1000470001)
#define VK_STRUCTURE_TYPE_RENDERING_AREA_INFO_KHR                      ((VkStructureType)1000470003)
#define VK_STRUCTURE_TYPE_DEVICE_IMAGE_SUBRESOURCE_INFO_KHR            ((VkStructureType)1000470004)
#define VK_STRUCTURE_TYPE_SUBRESOURCE_LAYOUT_2_KHR                     ((VkStructureType)1000338002)
#define VK_STRUCTURE_TYPE_IMAGE_SUBRESOURCE_2_KHR                      ((VkStructureType)1000338003)
#define VK_STRUCTURE_TYPE_PIPELINE_CREATE_FLAGS_2_CREATE_INFO_KHR      ((VkStructureType)1000470005)
#define VK_STRUCTURE_TYPE_BUFFER_USAGE_FLAGS_2_CREATE_INFO_KHR         ((VkStructureType)1000470006)
#define VK_INDEX_TYPE_NONE_KHR                                         ((VkIndexType)1000165000)
typedef struct VkPhysicalDeviceMaintenance5FeaturesKHR {
    VkStructureType sType;
    void           *pNext;
    VkBool32        maintenance5;
} VkPhysicalDeviceMaintenance5FeaturesKHR;
typedef struct VkPhysicalDeviceMaintenance5PropertiesKHR {
    VkStructureType sType;
    void           *pNext;
    VkBool32        earlyFragmentMultisampleCoverageAfterSampleCounting;
    VkBool32        earlyFragmentSampleMaskTestBeforeSampleCounting;
    VkBool32        depthStencilSwizzleOneSupport;
    VkBool32        polygonModePointSize;
    VkBool32        nonStrictSinglePixelWideLinesUseParallelogram;
    VkBool32        nonStrictWideLinesUseParallelogram;
} VkPhysicalDeviceMaintenance5PropertiesKHR;
typedef struct VkRenderingAreaInfoKHR {
    VkStructureType sType;
    const void     *pNext;
    uint32_t        viewMask;
    uint32_t        colorAttachmentCount;
    const VkFormat *pColorAttachmentFormats;
    VkFormat        depthAttachmentFormat;
    VkFormat        stencilAttachmentFormat;
} VkRenderingAreaInfoKHR;
typedef struct VkImageSubresource2KHR {
    VkStructureType    sType;
    void              *pNext;
    VkImageSubresource imageSubresource;
} VkImageSubresource2KHR;
typedef struct VkSubresourceLayout2KHR {
    VkStructureType     sType;
    void               *pNext;
    VkSubresourceLayout subresourceLayout;
} VkSubresourceLayout2KHR;
typedef struct VkDeviceImageSubresourceInfoKHR {
    VkStructureType              sType;
    const void                  *pNext;
    const VkImageCreateInfo     *pCreateInfo;
    const VkImageSubresource2KHR *pSubresource;
} VkDeviceImageSubresourceInfoKHR;
typedef struct VkPipelineCreateFlags2CreateInfoKHR {
    VkStructureType sType;
    const void     *pNext;
    VkFlags64       flags;
} VkPipelineCreateFlags2CreateInfoKHR;
typedef struct VkBufferUsageFlags2CreateInfoKHR {
    VkStructureType sType;
    const void     *pNext;
    VkFlags64       usage;
} VkBufferUsageFlags2CreateInfoKHR;
#endif
typedef struct {
    uint64_t                                          avail_mask;
    VkPhysicalDeviceIDProperties                      id_props;
    VkPhysicalDeviceSubgroupProperties                sub_props;
    VkPhysicalDevicePointClippingProperties           pc_props;
    VkPhysicalDeviceMultiviewProperties               mv_props;
    VkPhysicalDeviceProtectedMemoryProperties         pm_props;
    VkPhysicalDeviceMaintenance3Properties            m3_props;
    VkPhysicalDeviceDriverProperties                  drv_props;
    VkPhysicalDeviceTimelineSemaphoreProperties       tl_props;
    VkPhysicalDeviceDepthStencilResolveProperties     dsr_props;
    VkPhysicalDeviceFloatControlsProperties           fc_props;
    VkPhysicalDeviceCustomBorderColorPropertiesEXT    cbc_props;
    VkPhysicalDeviceProvokingVertexPropertiesEXT      pv_props;
    VkPhysicalDeviceLineRasterizationPropertiesEXT    lr_props;
    VkPhysicalDeviceTransformFeedbackPropertiesEXT    tf_props;
    VkPhysicalDeviceVertexAttributeDivisorPropertiesEXT vad_props;
    VkPhysicalDeviceSubgroupSizeControlProperties     sgs_props;
    VkPhysicalDeviceMaintenance4Properties            m4_props;
    VkPhysicalDeviceMaintenance5PropertiesKHR         m5_props;
    VkPhysicalDeviceRobustness2PropertiesEXT          rob2_props;
} uvk_props2_bundle_t;

typedef struct {
    uint64_t                                             mask;
    VkPhysicalDevice16BitStorageFeatures                 f16;
    VkPhysicalDeviceMultiviewFeatures                    mv;
    VkPhysicalDeviceVariablePointersFeatures             vp;
    VkPhysicalDeviceProtectedMemoryFeatures              pm;
    VkPhysicalDeviceSamplerYcbcrConversionFeatures       yc;
    VkPhysicalDeviceShaderDrawParametersFeatures         sdp;
    VkPhysicalDeviceShaderFloat16Int8Features            f16i8;
    VkPhysicalDevice8BitStorageFeatures                  f8;
    VkPhysicalDeviceTimelineSemaphoreFeatures            tl;
    VkPhysicalDeviceImagelessFramebufferFeatures         ilfb;
    VkPhysicalDeviceSeparateDepthStencilLayoutsFeatures  sdsl;
    VkPhysicalDeviceUniformBufferStandardLayoutFeatures  ubsl;
    VkPhysicalDeviceVulkanMemoryModelFeatures            vmm;
    VkPhysicalDeviceScalarBlockLayoutFeatures            sbl;
    VkPhysicalDeviceIndexTypeUint8FeaturesEXT            u8idx;
    VkPhysicalDevice4444FormatsFeaturesEXT               f4444;
    VkPhysicalDeviceImageRobustnessFeaturesEXT           imgrob;
    VkPhysicalDeviceCustomBorderColorFeaturesEXT         cbc;
    VkPhysicalDeviceProvokingVertexFeaturesEXT           pv;
    VkPhysicalDeviceLineRasterizationFeaturesEXT         lr;
    VkPhysicalDeviceTransformFeedbackFeaturesEXT         tf;
    VkPhysicalDeviceHostQueryResetFeatures               hqr;
    VkPhysicalDeviceVertexAttributeDivisorFeaturesEXT    vad;
    VkPhysicalDeviceDepthClipEnableFeaturesEXT           dce;
    VkPhysicalDeviceBufferDeviceAddressFeatures          bda;
    VkPhysicalDeviceShaderSubgroupExtendedTypesFeatures  sget;
    VkPhysicalDeviceSubgroupSizeControlFeatures          sgs;
    VkPhysicalDeviceSynchronization2Features             sync2;
    VkPhysicalDeviceDynamicRenderingFeatures             dynr;
    VkPhysicalDeviceMaintenance4Features                 m4;
    VkPhysicalDeviceShaderDemoteToHelperInvocationFeatures demote;
    VkPhysicalDeviceMaintenance5FeaturesKHR              m5;
    VkPhysicalDeviceRobustness2FeaturesEXT               rob2;
} uvk_feats2_bundle_t;
#endif

typedef struct {
    uint32_t obj_id;
    uint32_t mem_id;
    uint64_t offset;
} uvk_bind_mem_item_t;

typedef struct {
    uint32_t dev_id;
    uint32_t cb_id;
    uint32_t begin_flags;
    uint32_t has_inherit;
    uint32_t inh_rp_id;
    uint32_t inh_subpass;
    uint32_t inh_fb_id;
    uint32_t inh_occ_en;
    uint32_t inh_query_flags;
    uint32_t inh_pipe_stats;
} uvk_record_hdr_t;

#ifdef VK_VERSION_1_0
typedef struct {
    uint32_t     iv_id;
    uint32_t     layout;
    uint32_t     resolve_mode;
    uint32_t     resolve_iv_id;
    uint32_t     resolve_layout;
    uint32_t     load_op;
    uint32_t     store_op;
    uint32_t     _pad;
    VkClearValue clear_val;
} uvk_dynr_att_wire_t;
#endif

/* Compact wire-safe binary reader/writer */
#include <stdlib.h>
#include <string.h>

typedef struct {
    const uint8_t *ptr;
    size_t         len;
    size_t         pos;
    int            err;
} uvk_rd_t;

static inline void uvk_rd_init(uvk_rd_t *rd, const uint8_t *p, size_t len) {
    rd->ptr = p;
    rd->len = len;
    rd->pos = 0;
    rd->err = 0;
}

static inline int uvk_rd_bytes(uvk_rd_t *rd, void *dst, size_t n) {
    if (rd->err || n > rd->len - rd->pos) {
        rd->err = 1;
        return -1;
    }
    if (n > 0) {
        if (dst) memcpy(dst, rd->ptr + rd->pos, n);
        rd->pos += n;
    }
    return 0;
}

static inline const void *uvk_rd_ptr(uvk_rd_t *rd, size_t n) {
    if (rd->err || n > rd->len - rd->pos) {
        rd->err = 1;
        return NULL;
    }
    const void *p = rd->ptr + rd->pos;
    rd->pos += n;
    return p;
}

static inline uint32_t uvk_rd_u32(uvk_rd_t *rd) {
    uint32_t v = 0;
    uvk_rd_bytes(rd, &v, 4);
    return v;
}

static inline int32_t uvk_rd_i32(uvk_rd_t *rd) {
    int32_t v = 0;
    uvk_rd_bytes(rd, &v, 4);
    return v;
}

static inline uint64_t uvk_rd_u64(uvk_rd_t *rd) {
    uint64_t v = 0;
    uvk_rd_bytes(rd, &v, 8);
    return v;
}

static inline float uvk_rd_f32(uvk_rd_t *rd) {
    float v = 0.0f;
    uvk_rd_bytes(rd, &v, 4);
    return v;
}

typedef struct {
    uint8_t *buf;
    size_t   len;
    size_t   cap;
    int      err;
} uvk_wr_t;

static inline void uvk_wr_init(uvk_wr_t *wr, size_t init_cap) {
    wr->buf = NULL;
    wr->len = 0;
    wr->cap = 0;
    wr->err = 0;
    if (init_cap > 0) {
        wr->buf = (uint8_t *)malloc(init_cap);
        if (wr->buf) wr->cap = init_cap;
        else wr->err = 1;
    }
}

static inline void uvk_wr_free(uvk_wr_t *wr) {
    free(wr->buf);
    wr->buf = NULL;
    wr->len = 0;
    wr->cap = 0;
    wr->err = 0;
}

static inline int uvk_wr_reserve(uvk_wr_t *wr, size_t extra) {
    if (wr->err) return -1;
    if (extra > SIZE_MAX - wr->len) { wr->err = 1; return -1; }
    size_t need = wr->len + extra;
    if (need <= wr->cap) return 0;
    size_t ncap = wr->cap ? wr->cap : 256;
    while (ncap < need) {
        if (ncap > SIZE_MAX / 2) { ncap = need; break; }
        ncap *= 2;
    }
    uint8_t *nb = (uint8_t *)realloc(wr->buf, ncap);
    if (!nb) { wr->err = 1; return -1; }
    wr->buf = nb;
    wr->cap = ncap;
    return 0;
}

static inline int uvk_wr_bytes(uvk_wr_t *wr, const void *src, size_t n) {
    if (n == 0) return 0;
    if (uvk_wr_reserve(wr, n) != 0) return -1;
    memcpy(wr->buf + wr->len, src, n);
    wr->len += n;
    return 0;
}

static inline void uvk_wr_u32(uvk_wr_t *wr, uint32_t v) { (void)uvk_wr_bytes(wr, &v, 4); }
static inline void uvk_wr_i32(uvk_wr_t *wr, int32_t v)  { (void)uvk_wr_bytes(wr, &v, 4); }
static inline void uvk_wr_u64(uvk_wr_t *wr, uint64_t v) { (void)uvk_wr_bytes(wr, &v, 8); }
static inline void uvk_wr_f32(uvk_wr_t *wr, float v)    { (void)uvk_wr_bytes(wr, &v, 4); }

/* Threshold above which Vulkan requests use the 2 MiB bulk arena */
#define UGPU_VK_BULK_THRESH (256U * 1024U)

#endif /* UPROOT_VK_PROTO_H */
