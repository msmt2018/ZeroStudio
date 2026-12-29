/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Phase 6 Tahap 3C — GPU Compute BC1..BC7 (S3TC / RGTC / BPTC) Emulation.
 * Strictly Try-Native-First & 100% lazy (0 allocations until a BCn image is used).
 */
#ifndef UPROOT_VK_BCN_EMU_H
#define UPROOT_VK_BCN_EMU_H

#define VK_NO_PROTOTYPES
/* Build-time API header: Khronos Vulkan Headers <vulkan/vulkan_core.h> (Apache-2.0). */
#include <vulkan/vulkan_core.h>
#include <stdint.h>

typedef struct {
    PFN_vkCreateShaderModule         vkCreateShaderModule;
    PFN_vkDestroyShaderModule        vkDestroyShaderModule;
    PFN_vkCreateDescriptorSetLayout  vkCreateDescriptorSetLayout;
    PFN_vkDestroyDescriptorSetLayout vkDestroyDescriptorSetLayout;
    PFN_vkCreatePipelineLayout       vkCreatePipelineLayout;
    PFN_vkDestroyPipelineLayout      vkDestroyPipelineLayout;
    PFN_vkCreateComputePipelines     vkCreateComputePipelines;
    PFN_vkDestroyPipeline            vkDestroyPipeline;
    PFN_vkCreateDescriptorPool       vkCreateDescriptorPool;
    PFN_vkDestroyDescriptorPool      vkDestroyDescriptorPool;
    PFN_vkAllocateDescriptorSets     vkAllocateDescriptorSets;
    PFN_vkFreeDescriptorSets         vkFreeDescriptorSets;
    PFN_vkUpdateDescriptorSets       vkUpdateDescriptorSets;
    PFN_vkCreateImageView            vkCreateImageView;
    PFN_vkDestroyImageView           vkDestroyImageView;
    PFN_vkCmdPipelineBarrier         vkCmdPipelineBarrier;
    PFN_vkCmdBindPipeline            vkCmdBindPipeline;
    PFN_vkCmdBindDescriptorSets      vkCmdBindDescriptorSets;
    PFN_vkCmdPushConstants           vkCmdPushConstants;
    PFN_vkCmdDispatch                vkCmdDispatch;
} uvk_bcn_fns_t;

typedef struct uvk_bcn_ctx uvk_bcn_ctx_t;

/* Pure format classification helpers (no GPU state required) */
int      uvk_bcn_is_bc_format(VkFormat fmt);
int      uvk_bcn_is_srgb_format(VkFormat fmt);
uint32_t uvk_bcn_block_bytes(VkFormat fmt);
VkFormat uvk_bcn_host_image_format(VkFormat fmt);
VkFormat uvk_bcn_host_view_format(VkFormat fmt);

/* Physical device format/image-format query emulation */
void uvk_bcn_get_format_props(
    PFN_vkGetPhysicalDeviceFormatProperties fn_gfp,
    VkPhysicalDevice pd, VkFormat guest_fmt, VkFormatProperties *out_fp);
VkResult uvk_bcn_get_image_format_props(
    PFN_vkGetPhysicalDeviceImageFormatProperties fn_gifp,
    VkPhysicalDevice pd, VkFormat guest_fmt, VkImageType type,
    VkImageTiling tiling, VkImageUsageFlags usage, VkImageCreateFlags flags,
    VkImageFormatProperties *out_props);

/* Per-device BCn context lifecycle (created lazily on first BCn image) */
uvk_bcn_ctx_t *uvk_bcn_create(VkDevice dev, const uvk_bcn_fns_t *fns, uint64_t min_ssbo_align);
void           uvk_bcn_destroy(uvk_bcn_ctx_t *ctx);

/* Track / untrack emulated BCn images by guest img_id */
int  uvk_bcn_register_image(
    uvk_bcn_ctx_t *ctx, uint32_t img_id, VkImage host_img,
    VkFormat orig_fmt, VkImageType image_type,
    uint32_t width, uint32_t height, uint32_t depth,
    uint32_t mip_levels, uint32_t array_layers, VkImageUsageFlags guest_usage);
void uvk_bcn_unregister_image(uvk_bcn_ctx_t *ctx, uint32_t img_id);
int  uvk_bcn_is_tracked_image(const uvk_bcn_ctx_t *ctx, uint32_t img_id);
int  uvk_bcn_get_image_info(
    const uvk_bcn_ctx_t *ctx, uint32_t img_id,
    VkFormat *out_orig_fmt, VkImageUsageFlags *out_guest_usage,
    uint32_t *out_w, uint32_t *out_h, uint32_t *out_d);

/* Clamp VkImageCopy extent to host uncompressed mip dims when src or dst is BCn */
void uvk_bcn_clamp_image_copy(
    const uvk_bcn_ctx_t *ctx, uint32_t src_img_id, uint32_t dst_img_id,
    uint32_t count, const VkImageCopy *in_regs, VkImageCopy *out_regs);

/* Record GPU compute BC1..BC7 decode instead of vkCmdCopyBufferToImage.
 * Returns 1 if handled (dst_img_id is BCn), 0 if dst_img_id is NOT BCn. */
int uvk_bcn_record_copy_buf_to_img(
    uvk_bcn_ctx_t *ctx, VkCommandBuffer cb, uint32_t cb_id, uint32_t cmd_pool_id,
    VkBuffer src_buf, uint64_t src_buf_size, uint32_t dst_img_id, VkImageLayout dst_layout,
    uint32_t region_count, const VkBufferImageCopy *regions);

/* Leak-free descriptor recycling on CB/Pool reset/free/re-record */
void uvk_bcn_release_cb(uvk_bcn_ctx_t *ctx, uint32_t cb_id);
void uvk_bcn_release_cmd_pool(uvk_bcn_ctx_t *ctx, uint32_t cmd_pool_id);

#endif /* UPROOT_VK_BCN_EMU_H */
