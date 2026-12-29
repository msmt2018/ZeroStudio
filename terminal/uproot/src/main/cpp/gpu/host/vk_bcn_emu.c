/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Phase 6 Tahap 3C — GPU Compute BC1..BC7 (S3TC / RGTC / BPTC) Emulation.
 *
 * Design:
 *   - 100% lazy pipeline compilation: each BC format compute pipeline is created
 *     only on the first vkCmdCopyBufferToImage targeting that format.
 *   - Uses Vulkan 1.0 mandatory storage image formats (R8G8B8A8_UNORM,
 *     R8G8B8A8_SNORM, R16G16B16A16_SFLOAT) + R8G8B8A8_SRGB image views for SRGB
 *     BC formats so it works portably on Mali, Adreno, PowerVR, and Xclipse.
 *   - Leak-free per-command-buffer descriptor set recycling via freeable pool
 *     chunks (handles unlimited streaming texture uploads with 0 leaks).
 */
#include "vk_bcn_emu.h"
#include "vk_bcn_shaders.h"

#include <stdlib.h>
#include <string.h>

#define UVK_BCN_MAX_MIPS 16U

enum {
    UVK_BCN_PIPE_BC1       = 0,
    UVK_BCN_PIPE_BC2       = 1,
    UVK_BCN_PIPE_BC3       = 2,
    UVK_BCN_PIPE_BC4_UNORM = 3,
    UVK_BCN_PIPE_BC4_SNORM = 4,
    UVK_BCN_PIPE_BC5_UNORM = 5,
    UVK_BCN_PIPE_BC5_SNORM = 6,
    UVK_BCN_PIPE_BC6H      = 7,
    UVK_BCN_PIPE_BC7       = 8,
    UVK_BCN_PIPE_COUNT     = 9,
};

typedef struct {
    uint32_t src_u32_offset;
    uint32_t row_blocks;
    uint32_t slice_blocks;
    uint32_t dst_x;
    uint32_t dst_y;
    uint32_t dst_z;
    uint32_t extent_w;
    uint32_t extent_h;
    uint32_t mode_flags;
} uvk_bcn_pc_t;

typedef struct {
    uint32_t          img_id;
    VkImage           host_img;
    VkFormat          orig_fmt;
    VkFormat          host_img_fmt;
    VkImageType       image_type;
    uint32_t          width;
    uint32_t          height;
    uint32_t          depth;
    uint32_t          mip_levels;
    uint32_t          array_layers;
    VkImageUsageFlags guest_usage;
    VkImageView       mip_views[UVK_BCN_MAX_MIPS];
} uvk_bcn_img_t;

typedef struct {
    VkDescriptorPool pool;
    VkDescriptorSet  set;
    uint32_t         cb_id;
    uint32_t         cmd_pool_id;
} uvk_bcn_ds_alloc_t;

struct uvk_bcn_ctx {
    VkDevice              dev;
    uvk_bcn_fns_t         fn;
    uint64_t              min_ssbo_align;

    VkDescriptorSetLayout dsl;
    VkPipelineLayout      pipe_layout;
    VkPipeline            pipes[UVK_BCN_PIPE_COUNT];

    uvk_bcn_img_t        *imgs;
    uint32_t              img_count;
    uint32_t              img_cap;

    VkDescriptorPool     *pools;
    uint32_t              pool_count;
    uint32_t              pool_cap;

    uvk_bcn_ds_alloc_t   *ds_allocs;
    uint32_t              ds_count;
    uint32_t              ds_cap;
};

int uvk_bcn_is_bc_format(VkFormat fmt) {
    return (fmt >= VK_FORMAT_BC1_RGB_UNORM_BLOCK && fmt <= VK_FORMAT_BC7_SRGB_BLOCK) ? 1 : 0;
}

int uvk_bcn_is_srgb_format(VkFormat fmt) {
    switch (fmt) {
    case VK_FORMAT_BC1_RGB_SRGB_BLOCK:
    case VK_FORMAT_BC1_RGBA_SRGB_BLOCK:
    case VK_FORMAT_BC2_SRGB_BLOCK:
    case VK_FORMAT_BC3_SRGB_BLOCK:
    case VK_FORMAT_BC7_SRGB_BLOCK:
        return 1;
    default:
        return 0;
    }
}

uint32_t uvk_bcn_block_bytes(VkFormat fmt) {
    switch (fmt) {
    case VK_FORMAT_BC1_RGB_UNORM_BLOCK:
    case VK_FORMAT_BC1_RGB_SRGB_BLOCK:
    case VK_FORMAT_BC1_RGBA_UNORM_BLOCK:
    case VK_FORMAT_BC1_RGBA_SRGB_BLOCK:
    case VK_FORMAT_BC4_UNORM_BLOCK:
    case VK_FORMAT_BC4_SNORM_BLOCK:
        return 8U;
    default:
        return 16U;
    }
}

VkFormat uvk_bcn_host_image_format(VkFormat fmt) {
    switch (fmt) {
    case VK_FORMAT_BC4_SNORM_BLOCK:
    case VK_FORMAT_BC5_SNORM_BLOCK:
        return VK_FORMAT_R8G8B8A8_SNORM;
    case VK_FORMAT_BC6H_UFLOAT_BLOCK:
    case VK_FORMAT_BC6H_SFLOAT_BLOCK:
        return VK_FORMAT_R16G16B16A16_SFLOAT;
    default:
        return VK_FORMAT_R8G8B8A8_UNORM;
    }
}

VkFormat uvk_bcn_host_view_format(VkFormat fmt) {
    if (!uvk_bcn_is_bc_format(fmt)) return fmt;
    if (uvk_bcn_is_srgb_format(fmt)) return VK_FORMAT_R8G8B8A8_SRGB;
    return uvk_bcn_host_image_format(fmt);
}

static int bcn_pipe_index(VkFormat fmt, uint32_t *out_mode_flags) {
    *out_mode_flags = 0U;
    switch (fmt) {
    case VK_FORMAT_BC1_RGB_UNORM_BLOCK:
    case VK_FORMAT_BC1_RGB_SRGB_BLOCK:
        *out_mode_flags = 0U;
        return UVK_BCN_PIPE_BC1;
    case VK_FORMAT_BC1_RGBA_UNORM_BLOCK:
    case VK_FORMAT_BC1_RGBA_SRGB_BLOCK:
        *out_mode_flags = 1U;
        return UVK_BCN_PIPE_BC1;
    case VK_FORMAT_BC2_UNORM_BLOCK:
    case VK_FORMAT_BC2_SRGB_BLOCK:
        return UVK_BCN_PIPE_BC2;
    case VK_FORMAT_BC3_UNORM_BLOCK:
    case VK_FORMAT_BC3_SRGB_BLOCK:
        return UVK_BCN_PIPE_BC3;
    case VK_FORMAT_BC4_UNORM_BLOCK:
        return UVK_BCN_PIPE_BC4_UNORM;
    case VK_FORMAT_BC4_SNORM_BLOCK:
        return UVK_BCN_PIPE_BC4_SNORM;
    case VK_FORMAT_BC5_UNORM_BLOCK:
        return UVK_BCN_PIPE_BC5_UNORM;
    case VK_FORMAT_BC5_SNORM_BLOCK:
        return UVK_BCN_PIPE_BC5_SNORM;
    case VK_FORMAT_BC6H_UFLOAT_BLOCK:
        *out_mode_flags = 0U;
        return UVK_BCN_PIPE_BC6H;
    case VK_FORMAT_BC6H_SFLOAT_BLOCK:
        *out_mode_flags = 1U;
        return UVK_BCN_PIPE_BC6H;
    case VK_FORMAT_BC7_UNORM_BLOCK:
    case VK_FORMAT_BC7_SRGB_BLOCK:
        return UVK_BCN_PIPE_BC7;
    default:
        return -1;
    }
}

void uvk_bcn_get_format_props(
    PFN_vkGetPhysicalDeviceFormatProperties fn_gfp,
    VkPhysicalDevice pd, VkFormat guest_fmt, VkFormatProperties *out_fp) {
    memset(out_fp, 0, sizeof(*out_fp));
    if (!fn_gfp || !uvk_bcn_is_bc_format(guest_fmt)) return;
    VkFormatProperties base = {0};
    fn_gfp(pd, uvk_bcn_host_view_format(guest_fmt), &base);
    VkFormatFeatureFlags allow =
        VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT |
        VK_FORMAT_FEATURE_BLIT_SRC_BIT |
        VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT |
        VK_FORMAT_FEATURE_TRANSFER_SRC_BIT |
        VK_FORMAT_FEATURE_TRANSFER_DST_BIT;
    out_fp->optimalTilingFeatures = base.optimalTilingFeatures & allow;
    out_fp->linearTilingFeatures  = 0;
    out_fp->bufferFeatures        = 0;
}

VkResult uvk_bcn_get_image_format_props(
    PFN_vkGetPhysicalDeviceImageFormatProperties fn_gifp,
    VkPhysicalDevice pd, VkFormat guest_fmt, VkImageType type,
    VkImageTiling tiling, VkImageUsageFlags usage, VkImageCreateFlags flags,
    VkImageFormatProperties *out_props) {
    memset(out_props, 0, sizeof(*out_props));
    if (!fn_gifp || !uvk_bcn_is_bc_format(guest_fmt)) return VK_ERROR_FORMAT_NOT_SUPPORTED;
    if (type == VK_IMAGE_TYPE_1D || tiling != VK_IMAGE_TILING_OPTIMAL) {
        return VK_ERROR_FORMAT_NOT_SUPPORTED;
    }
    if (usage & (VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT |
                 VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT |
                 VK_IMAGE_USAGE_STORAGE_BIT |
                 VK_IMAGE_USAGE_INPUT_ATTACHMENT_BIT)) {
        return VK_ERROR_FORMAT_NOT_SUPPORTED;
    }
    VkImageCreateFlags hflags = flags & ~VK_IMAGE_CREATE_BLOCK_TEXEL_VIEW_COMPATIBLE_BIT;
    VkImageUsageFlags husage = (usage | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT);
    VkResult vr = fn_gifp(pd, uvk_bcn_host_view_format(guest_fmt), type, tiling, husage, hflags, out_props);
    if (vr == VK_SUCCESS) {
        out_props->sampleCounts = VK_SAMPLE_COUNT_1_BIT;
    }
    return vr;
}

uvk_bcn_ctx_t *uvk_bcn_create(VkDevice dev, const uvk_bcn_fns_t *fns, uint64_t min_ssbo_align) {
    if (!dev || !fns) return NULL;
    uvk_bcn_ctx_t *ctx = (uvk_bcn_ctx_t *)calloc(1, sizeof(*ctx));
    if (!ctx) return NULL;
    ctx->dev = dev;
    ctx->fn = *fns;
    ctx->min_ssbo_align = (min_ssbo_align && (min_ssbo_align & (min_ssbo_align - 1ULL)) == 0)
                          ? min_ssbo_align : 256ULL;
    return ctx;
}

void uvk_bcn_destroy(uvk_bcn_ctx_t *ctx) {
    if (!ctx) return;
    if (ctx->imgs) {
        for (uint32_t i = 0; i < ctx->img_count; i++) {
            for (uint32_t m = 0; m < UVK_BCN_MAX_MIPS; m++) {
                if (ctx->imgs[i].mip_views[m] && ctx->fn.vkDestroyImageView) {
                    ctx->fn.vkDestroyImageView(ctx->dev, ctx->imgs[i].mip_views[m], NULL);
                }
            }
        }
        free(ctx->imgs);
    }
    if (ctx->pools) {
        for (uint32_t i = 0; i < ctx->pool_count; i++) {
            if (ctx->pools[i] && ctx->fn.vkDestroyDescriptorPool) {
                ctx->fn.vkDestroyDescriptorPool(ctx->dev, ctx->pools[i], NULL);
            }
        }
        free(ctx->pools);
    }
    free(ctx->ds_allocs);
    for (int i = 0; i < UVK_BCN_PIPE_COUNT; i++) {
        if (ctx->pipes[i] && ctx->fn.vkDestroyPipeline) {
            ctx->fn.vkDestroyPipeline(ctx->dev, ctx->pipes[i], NULL);
        }
    }
    if (ctx->pipe_layout && ctx->fn.vkDestroyPipelineLayout) {
        ctx->fn.vkDestroyPipelineLayout(ctx->dev, ctx->pipe_layout, NULL);
    }
    if (ctx->dsl && ctx->fn.vkDestroyDescriptorSetLayout) {
        ctx->fn.vkDestroyDescriptorSetLayout(ctx->dev, ctx->dsl, NULL);
    }
    free(ctx);
}

static uvk_bcn_img_t *find_img(const uvk_bcn_ctx_t *ctx, uint32_t img_id) {
    if (!ctx || img_id == 0) return NULL;
    for (uint32_t i = 0; i < ctx->img_count; i++) {
        if (ctx->imgs[i].img_id == img_id) return &ctx->imgs[i];
    }
    return NULL;
}

int uvk_bcn_register_image(
    uvk_bcn_ctx_t *ctx, uint32_t img_id, VkImage host_img,
    VkFormat orig_fmt, VkImageType image_type,
    uint32_t width, uint32_t height, uint32_t depth,
    uint32_t mip_levels, uint32_t array_layers, VkImageUsageFlags guest_usage) {
    if (!ctx || img_id == 0 || !host_img) return -1;
    uvk_bcn_unregister_image(ctx, img_id);
    if (ctx->img_count == ctx->img_cap) {
        uint32_t ncap = ctx->img_cap ? ctx->img_cap * 2U : 32U;
        uvk_bcn_img_t *ni = (uvk_bcn_img_t *)realloc(ctx->imgs, (size_t)ncap * sizeof(*ni));
        if (!ni) return -1;
        ctx->imgs = ni;
        ctx->img_cap = ncap;
    }
    uvk_bcn_img_t *e = &ctx->imgs[ctx->img_count++];
    memset(e, 0, sizeof(*e));
    e->img_id = img_id;
    e->host_img = host_img;
    e->orig_fmt = orig_fmt;
    e->host_img_fmt = uvk_bcn_host_image_format(orig_fmt);
    e->image_type = image_type;
    e->width = width ? width : 1U;
    e->height = height ? height : 1U;
    e->depth = depth ? depth : 1U;
    e->mip_levels = mip_levels ? mip_levels : 1U;
    e->array_layers = array_layers ? array_layers : 1U;
    e->guest_usage = guest_usage;
    return 0;
}

void uvk_bcn_unregister_image(uvk_bcn_ctx_t *ctx, uint32_t img_id) {
    if (!ctx || img_id == 0) return;
    for (uint32_t i = 0; i < ctx->img_count; i++) {
        if (ctx->imgs[i].img_id == img_id) {
            for (uint32_t m = 0; m < UVK_BCN_MAX_MIPS; m++) {
                if (ctx->imgs[i].mip_views[m] && ctx->fn.vkDestroyImageView) {
                    ctx->fn.vkDestroyImageView(ctx->dev, ctx->imgs[i].mip_views[m], NULL);
                }
            }
            ctx->imgs[i] = ctx->imgs[--ctx->img_count];
            return;
        }
    }
}

int uvk_bcn_is_tracked_image(const uvk_bcn_ctx_t *ctx, uint32_t img_id) {
    return find_img(ctx, img_id) ? 1 : 0;
}

int uvk_bcn_get_image_info(
    const uvk_bcn_ctx_t *ctx, uint32_t img_id,
    VkFormat *out_orig_fmt, VkImageUsageFlags *out_guest_usage,
    uint32_t *out_w, uint32_t *out_h, uint32_t *out_d) {
    uvk_bcn_img_t *e = find_img(ctx, img_id);
    if (!e) return 0;
    if (out_orig_fmt) *out_orig_fmt = e->orig_fmt;
    if (out_guest_usage) *out_guest_usage = e->guest_usage;
    if (out_w) *out_w = e->width;
    if (out_h) *out_h = e->height;
    if (out_d) *out_d = e->depth;
    return 1;
}

void uvk_bcn_clamp_image_copy(
    const uvk_bcn_ctx_t *ctx, uint32_t src_img_id, uint32_t dst_img_id,
    uint32_t count, const VkImageCopy *in_regs, VkImageCopy *out_regs) {
    memcpy(out_regs, in_regs, (size_t)count * sizeof(VkImageCopy));
    uvk_bcn_img_t *si = find_img(ctx, src_img_id);
    uvk_bcn_img_t *di = find_img(ctx, dst_img_id);
    if (!si && !di) return;
    for (uint32_t i = 0; i < count; i++) {
        VkImageCopy *r = &out_regs[i];
        if (si) {
            uint32_t smip = r->srcSubresource.mipLevel;
            uint32_t mw = (smip < 32U) ? (si->width >> smip) : 0U;  if (!mw) mw = 1U;
            uint32_t mh = (smip < 32U) ? (si->height >> smip) : 0U; if (!mh) mh = 1U;
            uint32_t md = (smip < 32U) ? (si->depth >> smip) : 0U;  if (!md) md = 1U;
            if (r->srcOffset.x >= 0 && (uint32_t)r->srcOffset.x < mw &&
                r->extent.width > mw - (uint32_t)r->srcOffset.x)
                r->extent.width = mw - (uint32_t)r->srcOffset.x;
            if (r->srcOffset.y >= 0 && (uint32_t)r->srcOffset.y < mh &&
                r->extent.height > mh - (uint32_t)r->srcOffset.y)
                r->extent.height = mh - (uint32_t)r->srcOffset.y;
            if (r->srcOffset.z >= 0 && (uint32_t)r->srcOffset.z < md &&
                r->extent.depth > md - (uint32_t)r->srcOffset.z)
                r->extent.depth = md - (uint32_t)r->srcOffset.z;
        }
        if (di) {
            uint32_t dmip = r->dstSubresource.mipLevel;
            uint32_t mw = (dmip < 32U) ? (di->width >> dmip) : 0U;  if (!mw) mw = 1U;
            uint32_t mh = (dmip < 32U) ? (di->height >> dmip) : 0U; if (!mh) mh = 1U;
            uint32_t md = (dmip < 32U) ? (di->depth >> dmip) : 0U;  if (!md) md = 1U;
            if (r->dstOffset.x >= 0 && (uint32_t)r->dstOffset.x < mw &&
                r->extent.width > mw - (uint32_t)r->dstOffset.x)
                r->extent.width = mw - (uint32_t)r->dstOffset.x;
            if (r->dstOffset.y >= 0 && (uint32_t)r->dstOffset.y < mh &&
                r->extent.height > mh - (uint32_t)r->dstOffset.y)
                r->extent.height = mh - (uint32_t)r->dstOffset.y;
            if (r->dstOffset.z >= 0 && (uint32_t)r->dstOffset.z < md &&
                r->extent.depth > md - (uint32_t)r->dstOffset.z)
                r->extent.depth = md - (uint32_t)r->dstOffset.z;
        }
    }
}

static int ensure_layouts(uvk_bcn_ctx_t *ctx) {
    if (ctx->dsl && ctx->pipe_layout) return 0;
    if (!ctx->fn.vkCreateDescriptorSetLayout || !ctx->fn.vkCreatePipelineLayout) return -1;

    VkDescriptorSetLayoutBinding bnd[2];
    memset(bnd, 0, sizeof(bnd));
    bnd[0].binding = 0;
    bnd[0].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
    bnd[0].descriptorCount = 1;
    bnd[0].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
    bnd[1].binding = 1;
    bnd[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
    bnd[1].descriptorCount = 1;
    bnd[1].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;

    VkDescriptorSetLayoutCreateInfo dci = {0};
    dci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
    dci.bindingCount = 2;
    dci.pBindings = bnd;
    if (ctx->fn.vkCreateDescriptorSetLayout(ctx->dev, &dci, NULL, &ctx->dsl) != VK_SUCCESS) {
        return -1;
    }

    VkPushConstantRange pcr = { VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(uvk_bcn_pc_t) };
    VkPipelineLayoutCreateInfo pci = {0};
    pci.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    pci.setLayoutCount = 1;
    pci.pSetLayouts = &ctx->dsl;
    pci.pushConstantRangeCount = 1;
    pci.pPushConstantRanges = &pcr;
    if (ctx->fn.vkCreatePipelineLayout(ctx->dev, &pci, NULL, &ctx->pipe_layout) != VK_SUCCESS) {
        return -1;
    }
    return 0;
}

static VkPipeline get_or_create_pipeline(uvk_bcn_ctx_t *ctx, int idx) {
    if (idx < 0 || idx >= UVK_BCN_PIPE_COUNT) return VK_NULL_HANDLE;
    if (ctx->pipes[idx]) return ctx->pipes[idx];
    if (ensure_layouts(ctx) != 0) return VK_NULL_HANDLE;
    if (!ctx->fn.vkCreateShaderModule || !ctx->fn.vkCreateComputePipelines) return VK_NULL_HANDLE;

    const uint32_t *code = NULL;
    size_t code_sz = 0;
    switch (idx) {
    case UVK_BCN_PIPE_BC1:       code = k_spv_bc1;       code_sz = sizeof(k_spv_bc1);       break;
    case UVK_BCN_PIPE_BC2:       code = k_spv_bc2;       code_sz = sizeof(k_spv_bc2);       break;
    case UVK_BCN_PIPE_BC3:       code = k_spv_bc3;       code_sz = sizeof(k_spv_bc3);       break;
    case UVK_BCN_PIPE_BC4_UNORM: code = k_spv_bc4_unorm; code_sz = sizeof(k_spv_bc4_unorm); break;
    case UVK_BCN_PIPE_BC4_SNORM: code = k_spv_bc4_snorm; code_sz = sizeof(k_spv_bc4_snorm); break;
    case UVK_BCN_PIPE_BC5_UNORM: code = k_spv_bc5_unorm; code_sz = sizeof(k_spv_bc5_unorm); break;
    case UVK_BCN_PIPE_BC5_SNORM: code = k_spv_bc5_snorm; code_sz = sizeof(k_spv_bc5_snorm); break;
    case UVK_BCN_PIPE_BC6H:      code = k_spv_bc6h;      code_sz = sizeof(k_spv_bc6h);      break;
    case UVK_BCN_PIPE_BC7:       code = k_spv_bc7;       code_sz = sizeof(k_spv_bc7);       break;
    default: return VK_NULL_HANDLE;
    }

    VkShaderModuleCreateInfo smci = {0};
    smci.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    smci.codeSize = code_sz;
    smci.pCode = code;
    VkShaderModule sm = VK_NULL_HANDLE;
    if (ctx->fn.vkCreateShaderModule(ctx->dev, &smci, NULL, &sm) != VK_SUCCESS || !sm) {
        return VK_NULL_HANDLE;
    }

    VkComputePipelineCreateInfo cpci = {0};
    cpci.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
    cpci.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    cpci.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
    cpci.stage.module = sm;
    cpci.stage.pName = "main";
    cpci.layout = ctx->pipe_layout;

    VkPipeline pipe = VK_NULL_HANDLE;
    VkResult vr = ctx->fn.vkCreateComputePipelines(ctx->dev, VK_NULL_HANDLE, 1, &cpci, NULL, &pipe);
    if (ctx->fn.vkDestroyShaderModule) ctx->fn.vkDestroyShaderModule(ctx->dev, sm, NULL);
    if (vr != VK_SUCCESS) return VK_NULL_HANDLE;
    ctx->pipes[idx] = pipe;
    return pipe;
}

static VkDescriptorSet alloc_ds(uvk_bcn_ctx_t *ctx, uint32_t cb_id, uint32_t cmd_pool_id) {
    if (ensure_layouts(ctx) != 0) return VK_NULL_HANDLE;
    VkDescriptorSet ds = VK_NULL_HANDLE;
    VkDescriptorPool used_pool = VK_NULL_HANDLE;

    VkDescriptorSetAllocateInfo ai = {0};
    ai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
    ai.descriptorSetCount = 1;
    ai.pSetLayouts = &ctx->dsl;

    for (uint32_t i = 0; i < ctx->pool_count; i++) {
        ai.descriptorPool = ctx->pools[i];
        if (ctx->fn.vkAllocateDescriptorSets(ctx->dev, &ai, &ds) == VK_SUCCESS && ds) {
            used_pool = ctx->pools[i];
            break;
        }
    }
    if (!ds) {
        VkDescriptorPoolSize ps[2] = {
            { VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 128 },
            { VK_DESCRIPTOR_TYPE_STORAGE_IMAGE,  128 },
        };
        VkDescriptorPoolCreateInfo pci = {0};
        pci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
        pci.flags = VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT;
        pci.maxSets = 128;
        pci.poolSizeCount = 2;
        pci.pPoolSizes = ps;
        VkDescriptorPool np = VK_NULL_HANDLE;
        if (ctx->fn.vkCreateDescriptorPool(ctx->dev, &pci, NULL, &np) != VK_SUCCESS || !np) {
            return VK_NULL_HANDLE;
        }
        if (ctx->pool_count == ctx->pool_cap) {
            uint32_t ncap = ctx->pool_cap ? ctx->pool_cap * 2U : 8U;
            VkDescriptorPool *arr = (VkDescriptorPool *)realloc(ctx->pools, (size_t)ncap * sizeof(*arr));
            if (!arr) {
                ctx->fn.vkDestroyDescriptorPool(ctx->dev, np, NULL);
                return VK_NULL_HANDLE;
            }
            ctx->pools = arr;
            ctx->pool_cap = ncap;
        }
        ctx->pools[ctx->pool_count++] = np;
        ai.descriptorPool = np;
        if (ctx->fn.vkAllocateDescriptorSets(ctx->dev, &ai, &ds) != VK_SUCCESS || !ds) {
            return VK_NULL_HANDLE;
        }
        used_pool = np;
    }

    if (ctx->ds_count == ctx->ds_cap) {
        uint32_t ncap = ctx->ds_cap ? ctx->ds_cap * 2U : 64U;
        uvk_bcn_ds_alloc_t *na = (uvk_bcn_ds_alloc_t *)realloc(ctx->ds_allocs, (size_t)ncap * sizeof(*na));
        if (!na) {
            if (ctx->fn.vkFreeDescriptorSets) ctx->fn.vkFreeDescriptorSets(ctx->dev, used_pool, 1, &ds);
            return VK_NULL_HANDLE;
        }
        ctx->ds_allocs = na;
        ctx->ds_cap = ncap;
    }
    ctx->ds_allocs[ctx->ds_count++] = (uvk_bcn_ds_alloc_t){ used_pool, ds, cb_id, cmd_pool_id };
    return ds;
}

static VkImageView get_or_create_mip_view(uvk_bcn_ctx_t *ctx, uvk_bcn_img_t *img, uint32_t mip) {
    if (mip >= UVK_BCN_MAX_MIPS || mip >= img->mip_levels) return VK_NULL_HANDLE;
    if (img->mip_views[mip]) return img->mip_views[mip];
    if (!ctx->fn.vkCreateImageView) return VK_NULL_HANDLE;

    uint32_t layers = img->array_layers;
    if (img->image_type == VK_IMAGE_TYPE_3D) {
        layers = img->depth >> mip;
        if (!layers) layers = 1U;
    }

    VkImageViewUsageCreateInfo uci = {0};
    uci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_USAGE_CREATE_INFO;
    uci.usage = VK_IMAGE_USAGE_STORAGE_BIT;

    VkImageViewCreateInfo ivci = {0};
    ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
    ivci.pNext = &uci;
    ivci.image = img->host_img;
    ivci.viewType = VK_IMAGE_VIEW_TYPE_2D_ARRAY;
    ivci.format = img->host_img_fmt;
    ivci.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    ivci.subresourceRange.baseMipLevel = mip;
    ivci.subresourceRange.levelCount = 1;
    ivci.subresourceRange.baseArrayLayer = 0;
    ivci.subresourceRange.layerCount = layers;

    VkImageView iv = VK_NULL_HANDLE;
    if (ctx->fn.vkCreateImageView(ctx->dev, &ivci, NULL, &iv) != VK_SUCCESS) {
        return VK_NULL_HANDLE;
    }
    img->mip_views[mip] = iv;
    return iv;
}

int uvk_bcn_record_copy_buf_to_img(
    uvk_bcn_ctx_t *ctx, VkCommandBuffer cb, uint32_t cb_id, uint32_t cmd_pool_id,
    VkBuffer src_buf, uint64_t src_buf_size, uint32_t dst_img_id, VkImageLayout dst_layout,
    uint32_t region_count, const VkBufferImageCopy *regions) {
    uvk_bcn_img_t *img = find_img(ctx, dst_img_id);
    if (!img) return 0;
    if (!cb || !src_buf || src_buf_size == 0ULL || !regions || region_count == 0) return 1;

    uint32_t mode_flags = 0U;
    int pidx = bcn_pipe_index(img->orig_fmt, &mode_flags);
    VkPipeline pipe = get_or_create_pipeline(ctx, pidx);
    if (!pipe) return 1;

    uint32_t blk_bytes = uvk_bcn_block_bytes(img->orig_fmt);
    uint64_t align = ctx->min_ssbo_align;

    /* Global memory barrier so staging buffer writes are visible to compute shader */
    VkMemoryBarrier mb_pre = {0};
    mb_pre.sType = VK_STRUCTURE_TYPE_MEMORY_BARRIER;
    mb_pre.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT | VK_ACCESS_HOST_WRITE_BIT |
                           VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_MEMORY_WRITE_BIT;
    mb_pre.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
    ctx->fn.vkCmdPipelineBarrier(
        cb,
        VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
        VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
        0, 1, &mb_pre, 0, NULL, 0, NULL);

    ctx->fn.vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_COMPUTE, pipe);

    /* Dispatch one compute decode per VkBufferImageCopy region with exact subresource barriers */
    for (uint32_t r = 0; r < region_count; r++) {
        const VkBufferImageCopy *reg = &regions[r];
        uint32_t mip = reg->imageSubresource.mipLevel;
        if (mip >= img->mip_levels || mip >= UVK_BCN_MAX_MIPS) continue;

        uint32_t mip_w = img->width >> mip;  if (!mip_w) mip_w = 1U;
        uint32_t mip_h = img->height >> mip; if (!mip_h) mip_h = 1U;
        uint32_t mip_d = img->depth >> mip;  if (!mip_d) mip_d = 1U;

        uint32_t dst_x = (uint32_t)(reg->imageOffset.x > 0 ? reg->imageOffset.x : 0);
        uint32_t dst_y = (uint32_t)(reg->imageOffset.y > 0 ? reg->imageOffset.y : 0);
        uint32_t dst_z = (img->image_type == VK_IMAGE_TYPE_3D)
                         ? (uint32_t)(reg->imageOffset.z > 0 ? reg->imageOffset.z : 0)
                         : reg->imageSubresource.baseArrayLayer;

        /* Overflow-safe subtraction clamping on X, Y, and Z/layers */
        if (dst_x >= mip_w || dst_y >= mip_h) continue;
        uint32_t ext_w = reg->imageExtent.width;
        uint32_t ext_h = reg->imageExtent.height;
        if (ext_w > mip_w - dst_x) ext_w = mip_w - dst_x;
        if (ext_h > mip_h - dst_y) ext_h = mip_h - dst_y;

        uint32_t layers = (img->image_type == VK_IMAGE_TYPE_3D)
                          ? reg->imageExtent.depth
                          : reg->imageSubresource.layerCount;
        uint32_t max_z = (img->image_type == VK_IMAGE_TYPE_3D) ? mip_d : img->array_layers;
        if (dst_z >= max_z) continue;
        if (layers == VK_REMAINING_ARRAY_LAYERS || layers > max_z - dst_z) {
            layers = max_z - dst_z;
        }
        if (ext_w == 0 || ext_h == 0 || layers == 0) continue;

        /* Overflow-safe 64-bit block/byte math and strict VkBuffer range validation
         * performed BEFORE allocating descriptors or recording image layout barriers. */
        uint64_t row_texels = reg->bufferRowLength ? (uint64_t)reg->bufferRowLength : (uint64_t)ext_w;
        uint64_t img_texels = reg->bufferImageHeight ? (uint64_t)reg->bufferImageHeight : (uint64_t)ext_h;
        uint64_t row_blocks64 = (row_texels + 3ULL) >> 2;
        if (row_blocks64 == 0ULL) row_blocks64 = 1ULL;
        uint64_t col_blocks64 = (img_texels + 3ULL) >> 2;
        if (col_blocks64 == 0ULL) col_blocks64 = 1ULL;
        if (row_blocks64 > UINT32_MAX || col_blocks64 > UINT32_MAX) continue;
        if (row_blocks64 > UINT32_MAX / col_blocks64) continue;
        uint64_t slice_blocks64 = row_blocks64 * col_blocks64;

        uint64_t ext_bx = ((uint64_t)ext_w + 3ULL) >> 2; if (!ext_bx) ext_bx = 1ULL;
        uint64_t ext_by = ((uint64_t)ext_h + 3ULL) >> 2; if (!ext_by) ext_by = 1ULL;

        uint64_t layers_m1 = (uint64_t)(layers - 1U);
        if (layers_m1 > 0ULL && slice_blocks64 > UINT64_MAX / layers_m1) continue;
        uint64_t t_layers = layers_m1 * slice_blocks64;
        uint64_t ext_by_m1 = ext_by - 1ULL;
        if (ext_by_m1 > 0ULL && row_blocks64 > UINT64_MAX / ext_by_m1) continue;
        uint64_t t_rows = ext_by_m1 * row_blocks64;
        if (t_layers > UINT64_MAX - t_rows) continue;
        uint64_t needed_blocks = t_layers + t_rows;
        if (needed_blocks > UINT64_MAX - ext_bx) continue;
        needed_blocks += ext_bx;

        if (needed_blocks > UINT64_MAX / (uint64_t)blk_bytes) continue;
        uint64_t data_bytes = needed_blocks * (uint64_t)blk_bytes;

        uint64_t aligned_off = reg->bufferOffset & ~(align - 1ULL);
        uint64_t byte_rem = reg->bufferOffset - aligned_off;
        if (byte_rem > UINT64_MAX - data_bytes) continue;
        uint64_t range = byte_rem + data_bytes;

        if (aligned_off > src_buf_size || range == 0ULL || range > src_buf_size - aligned_off) {
            continue;
        }

        VkImageView iv = get_or_create_mip_view(ctx, img, mip);
        if (!iv) continue;
        VkDescriptorSet ds = alloc_ds(ctx, cb_id, cmd_pool_id);
        if (!ds) continue;

        VkImageMemoryBarrier ib_pre = {0};
        ib_pre.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
        ib_pre.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT | VK_ACCESS_TRANSFER_READ_BIT |
                               VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT;
        ib_pre.dstAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
        ib_pre.oldLayout = dst_layout;
        ib_pre.newLayout = VK_IMAGE_LAYOUT_GENERAL;
        ib_pre.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        ib_pre.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        ib_pre.image = img->host_img;
        ib_pre.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
        ib_pre.subresourceRange.baseMipLevel = mip;
        ib_pre.subresourceRange.levelCount = 1;
        ib_pre.subresourceRange.baseArrayLayer = (img->image_type == VK_IMAGE_TYPE_3D) ? 0U : dst_z;
        ib_pre.subresourceRange.layerCount     = (img->image_type == VK_IMAGE_TYPE_3D) ? 1U : layers;
        ctx->fn.vkCmdPipelineBarrier(
            cb,
            VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
            VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
            0, 0, NULL, 0, NULL, 1, &ib_pre);

        VkDescriptorBufferInfo dbi = { src_buf, aligned_off, range };
        VkDescriptorImageInfo dii = { VK_NULL_HANDLE, iv, VK_IMAGE_LAYOUT_GENERAL };
        VkWriteDescriptorSet ws[2];
        memset(ws, 0, sizeof(ws));
        ws[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        ws[0].dstSet = ds;
        ws[0].dstBinding = 0;
        ws[0].descriptorCount = 1;
        ws[0].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        ws[0].pBufferInfo = &dbi;
        ws[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        ws[1].dstSet = ds;
        ws[1].dstBinding = 1;
        ws[1].descriptorCount = 1;
        ws[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
        ws[1].pImageInfo = &dii;
        ctx->fn.vkUpdateDescriptorSets(ctx->dev, 2, ws, 0, NULL);

        uvk_bcn_pc_t pc;
        pc.src_u32_offset = (uint32_t)(byte_rem >> 2);
        pc.row_blocks     = (uint32_t)row_blocks64;
        pc.slice_blocks   = (uint32_t)slice_blocks64;
        pc.dst_x          = dst_x;
        pc.dst_y          = dst_y;
        pc.dst_z          = dst_z;
        pc.extent_w       = ext_w;
        pc.extent_h       = ext_h;
        pc.mode_flags     = mode_flags;

        ctx->fn.vkCmdBindDescriptorSets(cb, VK_PIPELINE_BIND_POINT_COMPUTE, ctx->pipe_layout, 0, 1, &ds, 0, NULL);
        ctx->fn.vkCmdPushConstants(cb, ctx->pipe_layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(pc), &pc);
        uint32_t gx = (uint32_t)(((uint64_t)ext_w + 7ULL) >> 3);
        uint32_t gy = (uint32_t)(((uint64_t)ext_h + 7ULL) >> 3);
        ctx->fn.vkCmdDispatch(cb, gx, gy, layers);

        VkImageMemoryBarrier ib_post = ib_pre;
        ib_post.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
        ib_post.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT | VK_ACCESS_TRANSFER_READ_BIT |
                                VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT;
        ib_post.oldLayout = VK_IMAGE_LAYOUT_GENERAL;
        ib_post.newLayout = dst_layout;
        ctx->fn.vkCmdPipelineBarrier(
            cb,
            VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
            VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
            0, 0, NULL, 0, NULL, 1, &ib_post);
    }

    return 1;
}

void uvk_bcn_release_cb(uvk_bcn_ctx_t *ctx, uint32_t cb_id) {
    if (!ctx || cb_id == 0 || ctx->ds_count == 0) return;
    uint32_t w = 0;
    for (uint32_t i = 0; i < ctx->ds_count; i++) {
        if (ctx->ds_allocs[i].cb_id == cb_id) {
            if (ctx->fn.vkFreeDescriptorSets) {
                ctx->fn.vkFreeDescriptorSets(ctx->dev, ctx->ds_allocs[i].pool, 1, &ctx->ds_allocs[i].set);
            }
        } else {
            ctx->ds_allocs[w++] = ctx->ds_allocs[i];
        }
    }
    ctx->ds_count = w;
}

void uvk_bcn_release_cmd_pool(uvk_bcn_ctx_t *ctx, uint32_t cmd_pool_id) {
    if (!ctx || cmd_pool_id == 0 || ctx->ds_count == 0) return;
    uint32_t w = 0;
    for (uint32_t i = 0; i < ctx->ds_count; i++) {
        if (ctx->ds_allocs[i].cmd_pool_id == cmd_pool_id) {
            if (ctx->fn.vkFreeDescriptorSets) {
                ctx->fn.vkFreeDescriptorSets(ctx->dev, ctx->ds_allocs[i].pool, 1, &ctx->ds_allocs[i].set);
            }
        } else {
            ctx->ds_allocs[w++] = ctx->ds_allocs[i];
        }
    }
    ctx->ds_count = w;
}
