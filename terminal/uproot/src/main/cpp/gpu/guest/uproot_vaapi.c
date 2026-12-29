/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
/*
 * Phase 8 — Universal Linux VA-API Driver backed by Android AMediaCodec (uproot-gpud).
 *
 * Exports __vaDriverInit_1_0 .. __vaDriverInit_1_24 for stock distro libva.so.2
 * (Intel libva, MIT License; dynamically loaded by libva at runtime, 0 link-time dep)
 * on Debian, Ubuntu, Alpine musl, Arch, Fedora over BOTH:
 *   - X11 (vaGetDisplay under --gpu)
 *   - DRM /dev/dri/renderD128 (vaGetDisplayDRM under --gpu=drm)
 *
 * Supported hardware pipelines (dynamically gated by Runtime Capability Probing):
 *   - H.264 (ConstrainedBaseline / Main / High): VLD decode (clean-room SPS+PPS synth) + EncSlice
 *   - HEVC (Main):                               EncSlice (+ VLD raw Annex-B / slice)
 *   - VP9 (Profile0) & VP8 (Version0_3):         VLD decode (direct bitstream)
 */
#define _GNU_SOURCE
#include "va_abi.h"
#include "uproot_mediacodec.h"
#include "../common/uproot_gpu_ring.h"

#include <errno.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

#define VA_API_EXPORT __attribute__((visibility("default")))

#define MAX_CONFIGS   64
#define MAX_SURFACES  128
#define MAX_CONTEXTS  32
#define MAX_BUFFERS   512
#define MAX_IMAGES    128
#define MAX_PEND_SLICES 64

typedef struct {
    int          used;
    VAConfigID   id;
    VAProfile    profile;
    VAEntrypoint entrypoint;
    uint32_t     rt_format;
} va_config_t;

typedef struct {
    int             used;
    VASurfaceID     id;
    uint32_t        width;
    uint32_t        height;
    uint32_t        stride;
    uint32_t        uv_offset;
    size_t          mem_size;
    int             mfd;
    uint8_t        *map;
    VASurfaceStatus status;
    int             has_frame;
    VAContextID     owner_ctx;
} va_surface_t;

typedef struct {
    int          used;
    VABufferID   id;
    VAContextID  ctx_id;
    VABufferType type;
    uint32_t     size;
    uint32_t     num_elements;
    uint8_t     *data;
    size_t       alloc_size;
    int          is_derived_surface;
    VASurfaceID  derived_surf_id;
} va_buffer_t;

typedef struct {
    int       used;
    VAImageID id;
    VAImage   va_img;
    int       is_derived;
} va_image_t;

typedef struct {
    int            used;
    VAContextID    id;
    VAConfigID     config_id;
    VAProfile      profile;
    VAEntrypoint   entrypoint;
    uint32_t       codec_id;
    int            is_encoder;
    uint32_t       width;
    uint32_t       height;
    uint32_t       bitrate;
    uint32_t       fps;
    uint32_t       gop_sec;
    umc_session_t *mc;
    uint64_t       frame_seq;

    /* Active picture submission state (BeginPicture .. EndPicture) */
    VASurfaceID    cur_target;
    VABufferID     pic_param_buf;
    VABufferID     iq_matrix_buf;
    VABufferID     enc_seq_buf;
    VABufferID     enc_pic_buf;
    VABufferID     slice_param_bufs[MAX_PEND_SLICES];
    int            n_slice_params;
    VABufferID     slice_data_bufs[MAX_PEND_SLICES];
    int            n_slice_datas;

    /* Cached synthesized H.264 SPS+PPS to detect changes */
    uint8_t        last_csd[512];
    size_t         last_csd_len;

    /* Scratch Annex-B staging buffer */
    uint8_t       *au_buf;
    size_t         au_cap;

    /* Pending decoded surfaces awaiting reordered output (matched by pts_us == surf_id) */
    VASurfaceID    pending_surfs[32];
    int            n_pending;
} va_context_t;

typedef struct {
    pthread_mutex_t     mtx;
    ugpu_mc_probe_rep_t probe;
    char                vendor_str[128];
    uint32_t            next_id;
    va_config_t         configs[MAX_CONFIGS];
    va_surface_t        surfaces[MAX_SURFACES];
    va_context_t        contexts[MAX_CONTEXTS];
    va_buffer_t         buffers[MAX_BUFFERS];
    va_image_t          images[MAX_IMAGES];
} va_drv_t;

/* =========================================================================
 * 1. Clean-Room ITU-T H.264 Exp-Golomb RBSP Bit-Writer & SPS/PPS Synthesizer
 * ========================================================================= */
typedef struct {
    uint8_t buf[256];
    size_t  bit_pos;
} h264_bw_t;

static void bw_put_bits(h264_bw_t *bw, uint32_t val, int nbits) {
    for (int i = nbits - 1; i >= 0; i--) {
        size_t byte_i = bw->bit_pos >> 3;
        if (byte_i >= sizeof(bw->buf)) return;
        if ((bw->bit_pos & 7U) == 0U) bw->buf[byte_i] = 0;
        if ((val >> i) & 1U) bw->buf[byte_i] |= (uint8_t)(1U << (7U - (bw->bit_pos & 7U)));
        bw->bit_pos++;
    }
}

static void bw_put_ue(h264_bw_t *bw, uint32_t v) {
    uint32_t code = v + 1U;
    int len = 0;
    for (uint32_t t = code; t > 0; t >>= 1) len++;
    if (len > 1) bw_put_bits(bw, 0U, len - 1);
    bw_put_bits(bw, code, len);
}

static void bw_put_se(h264_bw_t *bw, int32_t v) {
    uint32_t uv = (v <= 0) ? (uint32_t)(-2 * v) : (uint32_t)(2 * v - 1);
    bw_put_ue(bw, uv);
}

/* Finalize RBSP (stop bit + align) and write Annex-B NALU with 0x03 emulation prevention */
static size_t bw_emit_annexb_nalu(h264_bw_t *bw, uint8_t nal_hdr, uint8_t *dst, size_t dst_cap) {
    bw_put_bits(bw, 1U, 1); /* rbsp_stop_one_bit */
    while (bw->bit_pos & 7U) bw_put_bits(bw, 0U, 1);
    size_t rbsp_len = bw->bit_pos >> 3;
    if (dst_cap < 6U) return 0;
    size_t pos = 0;
    dst[pos++] = 0x00; dst[pos++] = 0x00; dst[pos++] = 0x00; dst[pos++] = 0x01;
    dst[pos++] = nal_hdr;
    int zeros = 0;
    for (size_t i = 0; i < rbsp_len; i++) {
        uint8_t b = bw->buf[i];
        if (zeros >= 2 && b <= 0x03) {
            if (pos + 2 > dst_cap) return 0;
            dst[pos++] = 0x03;
            zeros = 0;
        }
        if (pos + 1 > dst_cap) return 0;
        dst[pos++] = b;
        zeros = (b == 0x00) ? (zeros + 1) : 0;
    }
    return pos;
}

static size_t h264_synth_sps_pps(
    VAProfile profile, uint32_t disp_w, uint32_t disp_h,
    const VAPictureParameterBufferH264 *pp,
    const VASliceParameterBufferH264 *sp,
    uint8_t *dst, size_t dst_cap
) {
    uint8_t profile_idc = 77;
    uint8_t constraint = 0x40; /* constraint_set1_flag (Main) */
    if (profile == VAProfileH264Baseline) {
        profile_idc = 66; constraint = 0x80; /* set0 (Baseline) */
    } else if (profile == VAProfileH264ConstrainedBaseline) {
        profile_idc = 66; constraint = 0xC0; /* set0 + set1 */
    } else if (profile == VAProfileH264High || pp->pic_fields.bits.transform_8x8_mode_flag ||
               pp->bit_depth_luma_minus8 > 0 || pp->bit_depth_chroma_minus8 > 0) {
        profile_idc = 100; constraint = 0x00;
    }
    uint32_t coded_mbs = ((uint32_t)pp->picture_width_in_mbs_minus1 + 1U) *
                         ((uint32_t)pp->picture_height_in_mbs_minus1 + 1U);
    uint32_t nref = pp->num_ref_frames ? (uint32_t)pp->num_ref_frames : 1U;
    uint8_t level_idc = 41;
    if (coded_mbs <= 1620U && nref <= 4U)      level_idc = 30;
    else if (coded_mbs <= 3600U && nref <= 5U) level_idc = 31;
    else if (coded_mbs <= 8192U && nref <= 4U) level_idc = 40;
    else if (coded_mbs > 8192U)                level_idc = 51;

    /* 1. SPS NALU (nal_ref_idc=3, nal_unit_type=7 -> 0x67) */
    h264_bw_t bw;
    memset(&bw, 0, sizeof(bw));
    bw_put_bits(&bw, profile_idc, 8);
    bw_put_bits(&bw, constraint, 8);
    bw_put_bits(&bw, level_idc, 8);
    bw_put_ue(&bw, 0U); /* seq_parameter_set_id */
    if (profile_idc == 100) {
        uint32_t cfi = pp->seq_fields.bits.chroma_format_idc ? pp->seq_fields.bits.chroma_format_idc : 1U;
        bw_put_ue(&bw, cfi);
        if (cfi == 3U) bw_put_bits(&bw, pp->seq_fields.bits.residual_colour_transform_flag, 1);
        bw_put_ue(&bw, pp->bit_depth_luma_minus8);
        bw_put_ue(&bw, pp->bit_depth_chroma_minus8);
        bw_put_bits(&bw, 0U, 1); /* qpprime_y_zero_transform_bypass_flag */
        bw_put_bits(&bw, 0U, 1); /* seq_scaling_matrix_present_flag */
    }
    bw_put_ue(&bw, pp->seq_fields.bits.log2_max_frame_num_minus4);
    uint32_t poc_type = pp->seq_fields.bits.pic_order_cnt_type;
    bw_put_ue(&bw, poc_type);
    if (poc_type == 0U) {
        bw_put_ue(&bw, pp->seq_fields.bits.log2_max_pic_order_cnt_lsb_minus4);
    } else if (poc_type == 1U) {
        bw_put_bits(&bw, pp->seq_fields.bits.delta_pic_order_always_zero_flag, 1);
        bw_put_se(&bw, 0);
        bw_put_se(&bw, 0);
        bw_put_ue(&bw, 0U);
    }
    bw_put_ue(&bw, nref);
    bw_put_bits(&bw, pp->seq_fields.bits.gaps_in_frame_num_value_allowed_flag, 1);
    bw_put_ue(&bw, pp->picture_width_in_mbs_minus1);
    uint32_t fmo = pp->seq_fields.bits.frame_mbs_only_flag;
    uint32_t h_mbs_m1 = pp->picture_height_in_mbs_minus1;
    uint32_t h_map_m1 = fmo ? h_mbs_m1 : ((h_mbs_m1 + 1U) / 2U - 1U);
    bw_put_ue(&bw, h_map_m1);
    bw_put_bits(&bw, fmo, 1);
    if (!fmo) bw_put_bits(&bw, pp->seq_fields.bits.mb_adaptive_frame_field_flag, 1);
    bw_put_bits(&bw, pp->seq_fields.bits.direct_8x8_inference_flag, 1);

    uint32_t coded_w = ((uint32_t)pp->picture_width_in_mbs_minus1 + 1U) * 16U;
    uint32_t coded_h = ((uint32_t)pp->picture_height_in_mbs_minus1 + 1U) * 16U;
    if (disp_w > 0 && disp_h > 0 && (disp_w < coded_w || disp_h < coded_h)) {
        uint32_t crop_r = (coded_w > disp_w) ? ((coded_w - disp_w) / 2U) : 0U;
        uint32_t crop_b = (coded_h > disp_h) ? ((coded_h - disp_h) / (fmo ? 2U : 4U)) : 0U;
        bw_put_bits(&bw, 1U, 1);
        bw_put_ue(&bw, 0U); bw_put_ue(&bw, crop_r);
        bw_put_ue(&bw, 0U); bw_put_ue(&bw, crop_b);
    } else {
        bw_put_bits(&bw, 0U, 1);
    }
    /* Emit VUI bitstream_restriction_flag so hardware decoders cap reorder DPB to nref
     * instead of defaulting to 16 frames (which stalls/greens short or 480p/720p clips!). */
    uint32_t dpb_max = nref <= 16U ? nref : 16U;
    uint32_t reord_max = (poc_type == 2U) ? 0U : (dpb_max <= 4U ? dpb_max : 4U);
    bw_put_bits(&bw, 1U, 1); /* vui_parameters_present_flag */
    bw_put_bits(&bw, 0U, 1); /* aspect_ratio_info_present_flag */
    bw_put_bits(&bw, 0U, 1); /* overscan_info_present_flag */
    bw_put_bits(&bw, 0U, 1); /* video_signal_type_present_flag */
    bw_put_bits(&bw, 0U, 1); /* chroma_loc_info_present_flag */
    bw_put_bits(&bw, 0U, 1); /* timing_info_present_flag */
    bw_put_bits(&bw, 0U, 1); /* nal_hrd_parameters_present_flag */
    bw_put_bits(&bw, 0U, 1); /* vcl_hrd_parameters_present_flag */
    bw_put_bits(&bw, 0U, 1); /* pic_struct_present_flag */
    bw_put_bits(&bw, 1U, 1); /* bitstream_restriction_flag */
    bw_put_bits(&bw, 1U, 1); /* motion_vectors_over_pic_boundaries_flag */
    bw_put_ue(&bw, 0U);      /* max_bytes_per_pic_denom */
    bw_put_ue(&bw, 0U);      /* max_bits_per_mb_denom */
    bw_put_ue(&bw, 11U);     /* log2_max_mv_length_horizontal */
    bw_put_ue(&bw, 11U);     /* log2_max_mv_length_vertical */
    bw_put_ue(&bw, reord_max);
    bw_put_ue(&bw, dpb_max);
    size_t sps_len = bw_emit_annexb_nalu(&bw, 0x67, dst, dst_cap);
    if (sps_len == 0) return 0;

    /* 2. PPS NALU (nal_ref_idc=3, nal_unit_type=8 -> 0x68) */
    memset(&bw, 0, sizeof(bw));
    bw_put_ue(&bw, 0U); /* pic_parameter_set_id */
    bw_put_ue(&bw, 0U); /* seq_parameter_set_id */
    bw_put_bits(&bw, pp->pic_fields.bits.entropy_coding_mode_flag, 1);
    bw_put_bits(&bw, pp->pic_fields.bits.pic_order_present_flag, 1);
    bw_put_ue(&bw, 0U); /* num_slice_groups_minus1 */
    uint32_t def_l0 = (sp && (sp->slice_type % 5U) != 2U)
        ? (uint32_t)sp->num_ref_idx_l0_active_minus1
        : (nref > 1U ? (nref <= 3U ? nref - 1U : 2U) : 0U);
    uint32_t def_l1 = (sp && (sp->slice_type % 5U) == 1U)
        ? (uint32_t)sp->num_ref_idx_l1_active_minus1
        : 0U;
    bw_put_ue(&bw, def_l0);
    bw_put_ue(&bw, def_l1);
    bw_put_bits(&bw, pp->pic_fields.bits.weighted_pred_flag, 1);
    bw_put_bits(&bw, pp->pic_fields.bits.weighted_bipred_idc, 2);
    bw_put_se(&bw, pp->pic_init_qp_minus26);
    bw_put_se(&bw, pp->pic_init_qs_minus26);
    bw_put_se(&bw, pp->chroma_qp_index_offset);
    bw_put_bits(&bw, pp->pic_fields.bits.deblocking_filter_control_present_flag, 1);
    bw_put_bits(&bw, pp->pic_fields.bits.constrained_intra_pred_flag, 1);
    bw_put_bits(&bw, pp->pic_fields.bits.redundant_pic_cnt_present_flag, 1);
    if (profile_idc == 100 &&
        (pp->pic_fields.bits.transform_8x8_mode_flag ||
         pp->second_chroma_qp_index_offset != pp->chroma_qp_index_offset)) {
        bw_put_bits(&bw, pp->pic_fields.bits.transform_8x8_mode_flag, 1);
        bw_put_bits(&bw, 0U, 1); /* pic_scaling_matrix_present_flag */
        bw_put_se(&bw, pp->second_chroma_qp_index_offset);
    }
    size_t pps_len = bw_emit_annexb_nalu(&bw, 0x68, dst + sps_len, dst_cap - sps_len);
    if (pps_len == 0) return 0;
    return sps_len + pps_len;
}

/* =========================================================================
 * 2. Object Lookup Helpers
 * ========================================================================= */
static uint32_t alloc_id(va_drv_t *d) {
    uint32_t id = ++d->next_id;
    if (id == 0 || id == VA_INVALID_ID) id = d->next_id = 1;
    return id;
}

static va_config_t *find_cfg(va_drv_t *d, VAConfigID id) {
    for (int i = 0; i < MAX_CONFIGS; i++) if (d->configs[i].used && d->configs[i].id == id) return &d->configs[i];
    return NULL;
}
static va_surface_t *find_surf(va_drv_t *d, VASurfaceID id) {
    for (int i = 0; i < MAX_SURFACES; i++) if (d->surfaces[i].used && d->surfaces[i].id == id) return &d->surfaces[i];
    return NULL;
}
static va_context_t *find_ctx(va_drv_t *d, VAContextID id) {
    for (int i = 0; i < MAX_CONTEXTS; i++) if (d->contexts[i].used && d->contexts[i].id == id) return &d->contexts[i];
    return NULL;
}
static va_buffer_t *find_buf(va_drv_t *d, VABufferID id) {
    for (int i = 0; i < MAX_BUFFERS; i++) if (d->buffers[i].used && d->buffers[i].id == id) return &d->buffers[i];
    return NULL;
}
static va_image_t *find_img(va_drv_t *d, VAImageID id) {
    for (int i = 0; i < MAX_IMAGES; i++) if (d->images[i].used && d->images[i].id == id) return &d->images[i];
    return NULL;
}

static uint32_t profile_to_codec_id(VAProfile p) {
    switch (p) {
    case VAProfileH264Baseline:
    case VAProfileH264ConstrainedBaseline:
    case VAProfileH264Main:
    case VAProfileH264High:    return UGPU_MC_CODEC_H264;
    case VAProfileHEVCMain:    return UGPU_MC_CODEC_HEVC;
    case VAProfileVP9Profile0: return UGPU_MC_CODEC_VP9;
    case VAProfileVP8Version0_3: return UGPU_MC_CODEC_VP8;
    case VAProfileAV1Profile0: return UGPU_MC_CODEC_AV1;
    default:                   return 0;
    }
}

static uint32_t profile_to_cap_bit(VAProfile p) {
    switch (p) {
    case VAProfileH264Baseline:
    case VAProfileH264ConstrainedBaseline:
    case VAProfileH264Main:
    case VAProfileH264High:      return UGPU_MC_CAP_H264;
    case VAProfileHEVCMain:      return UGPU_MC_CAP_HEVC;
    case VAProfileVP9Profile0:   return UGPU_MC_CAP_VP9;
    case VAProfileVP8Version0_3: return UGPU_MC_CAP_VP8;
    case VAProfileAV1Profile0:   return UGPU_MC_CAP_AV1;
    default:                     return 0;
    }
}

static void store_decoded_nv12_into_surface(va_surface_t *s, const uint8_t *src, const ugpu_mc_decode_rep_t *rep) {
    if (!s || !s->map || !src || !rep || !rep->has_frame) return;
    uint32_t cw = rep->width < s->width ? rep->width : s->width;
    uint32_t ch = rep->height < s->height ? rep->height : s->height;
    uint32_t sstr = rep->stride ? rep->stride : rep->width;
    for (uint32_t y = 0; y < ch; y++) {
        memcpy(s->map + (size_t)y * s->stride, src + (size_t)y * sstr, cw);
    }
    const uint8_t *src_uv = src + rep->uv_offset;
    uint8_t *dst_uv = s->map + s->uv_offset;
    for (uint32_t y = 0; y < ch / 2U; y++) {
        memcpy(dst_uv + (size_t)y * s->stride, src_uv + (size_t)y * sstr, cw);
    }
    s->has_frame = 1;
    s->status = VASurfaceReady;
}

static void dispatch_decoded_frame(va_drv_t *d, va_context_t *c, const ugpu_mc_decode_rep_t *rep) {
    if (!rep || !rep->has_frame || !c->mc) return;
    const uint8_t *out_p = (const uint8_t *)umc_out_buf(c->mc, NULL);
    if (!out_p) return;
    /* Match decoded frame to its exact VASurfaceID via pts_us (handles B-frame reordering!),
     * falling back to FIFO pending_surfs[0] if codec dropped/zeroed pts_us. */
    VASurfaceID target_id = (VASurfaceID)(uint32_t)rep->pts_us;
    va_surface_t *dst = find_surf(d, target_id);
    int matched_idx = -1;
    for (int i = 0; i < c->n_pending; i++) {
        if (c->pending_surfs[i] == target_id) { matched_idx = i; break; }
    }
    if (!dst && c->n_pending > 0) {
        dst = find_surf(d, c->pending_surfs[0]);
        matched_idx = 0;
    }
    if (matched_idx >= 0) {
        for (int i = matched_idx; i + 1 < c->n_pending; i++) c->pending_surfs[i] = c->pending_surfs[i + 1];
        c->n_pending--;
    }
    if (dst) store_decoded_nv12_into_surface(dst, out_p, rep);
}

/* =========================================================================
 * 3. VA-API Driver VTable Entrypoints
 * ========================================================================= */
static VAStatus uproot_vaQueryConfigProfiles(VADriverContextP ctx, VAProfile *list, int *num) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    int n = 0;
    uint32_t all_m = d->probe.dec_mask | d->probe.enc_mask;
    if (all_m & UGPU_MC_CAP_H264) {
        /* Omit deprecated VAProfileH264Baseline (printed as <unknown profile> in libva 2.12+);
         * still accepted in vaCreateConfig for legacy callers. */
        list[n++] = VAProfileH264ConstrainedBaseline;
        list[n++] = VAProfileH264Main;
        list[n++] = VAProfileH264High;
    }
    /* HEVC VA-API exposes EncSlice only (libva VLD omits SPS st_ref_pic_set required by
     * bitstream-level AMediaCodec decoders; direct libuproot_mediacodec.so decodes HEVC in HW). */
    if (d->probe.enc_mask & UGPU_MC_CAP_HEVC) list[n++] = VAProfileHEVCMain;
    if (d->probe.dec_mask & UGPU_MC_CAP_VP9)  list[n++] = VAProfileVP9Profile0;
    if (d->probe.dec_mask & UGPU_MC_CAP_VP8)  list[n++] = VAProfileVP8Version0_3;
    *num = n;
    return VA_STATUS_SUCCESS;
}

static int profile_supports_vld(VAProfile p) {
    return (p == VAProfileH264Baseline || p == VAProfileH264ConstrainedBaseline ||
            p == VAProfileH264Main || p == VAProfileH264High ||
            p == VAProfileVP9Profile0 || p == VAProfileVP8Version0_3);
}

static int profile_supports_enc(VAProfile p) {
    return (p == VAProfileH264Baseline || p == VAProfileH264ConstrainedBaseline ||
            p == VAProfileH264Main || p == VAProfileH264High ||
            p == VAProfileHEVCMain);
}

static VAStatus uproot_vaQueryConfigEntrypoints(VADriverContextP ctx, VAProfile profile,
                                                VAEntrypoint *list, int *num) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    uint32_t bit = profile_to_cap_bit(profile);
    if (!bit) { *num = 0; return VA_STATUS_ERROR_UNSUPPORTED_PROFILE; }
    int n = 0;
    if (profile_supports_vld(profile) && (d->probe.dec_mask & bit)) {
        list[n++] = VAEntrypointVLD;
    }
    if (profile_supports_enc(profile) && (d->probe.enc_mask & bit)) {
        list[n++] = VAEntrypointEncSlice;
    }
    *num = n;
    return n > 0 ? VA_STATUS_SUCCESS : VA_STATUS_ERROR_UNSUPPORTED_PROFILE;
}

static VAStatus uproot_vaGetConfigAttributes(VADriverContextP ctx, VAProfile profile,
                                             VAEntrypoint entrypoint, VAConfigAttrib *list, int n) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    uint32_t bit = profile_to_cap_bit(profile);
    if (!bit) return VA_STATUS_ERROR_UNSUPPORTED_PROFILE;
    if (entrypoint == VAEntrypointVLD && (!profile_supports_vld(profile) || !(d->probe.dec_mask & bit)))
        return VA_STATUS_ERROR_UNSUPPORTED_ENTRYPOINT;
    if (entrypoint == VAEntrypointEncSlice && (!profile_supports_enc(profile) || !(d->probe.enc_mask & bit)))
        return VA_STATUS_ERROR_UNSUPPORTED_ENTRYPOINT;
    for (int i = 0; i < n; i++) {
        switch (list[i].type) {
        case VAConfigAttribRTFormat:
            list[i].value = VA_RT_FORMAT_YUV420;
            break;
        case VAConfigAttribRateControl:
            list[i].value = (entrypoint == VAEntrypointEncSlice)
                ? (VA_RC_CBR | VA_RC_VBR | VA_RC_CQP) : VA_ATTRIB_NOT_SUPPORTED;
            break;
        case VAConfigAttribEncPackedHeaders:
            list[i].value = (entrypoint == VAEntrypointEncSlice) ? VA_ENC_PACKED_HEADER_NONE : VA_ATTRIB_NOT_SUPPORTED;
            break;
        case VAConfigAttribEncMaxRefFrames:
            list[i].value = (entrypoint == VAEntrypointEncSlice) ? 1U : VA_ATTRIB_NOT_SUPPORTED;
            break;
        case VAConfigAttribEncMaxSlices:
            list[i].value = (entrypoint == VAEntrypointEncSlice) ? 1U : VA_ATTRIB_NOT_SUPPORTED;
            break;
        case VAConfigAttribEncSliceStructure:
            list[i].value = (entrypoint == VAEntrypointEncSlice)
                ? VA_ENC_SLICE_STRUCTURE_ARBITRARY_ROWS : VA_ATTRIB_NOT_SUPPORTED;
            break;
        case VAConfigAttribMaxPictureWidth:
            list[i].value = d->probe.max_width ? d->probe.max_width : 3840U;
            break;
        case VAConfigAttribMaxPictureHeight:
            list[i].value = d->probe.max_height ? d->probe.max_height : 2160U;
            break;
        default:
            list[i].value = VA_ATTRIB_NOT_SUPPORTED;
            break;
        }
    }
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaCreateConfig(VADriverContextP ctx, VAProfile profile, VAEntrypoint entrypoint,
                                      VAConfigAttrib *attrs, int nattrs, VAConfigID *out_id) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    uint32_t bit = profile_to_cap_bit(profile);
    if (!bit) return VA_STATUS_ERROR_UNSUPPORTED_PROFILE;
    if (entrypoint == VAEntrypointVLD && (!profile_supports_vld(profile) || !(d->probe.dec_mask & bit)))
        return VA_STATUS_ERROR_UNSUPPORTED_ENTRYPOINT;
    if (entrypoint == VAEntrypointEncSlice && (!profile_supports_enc(profile) || !(d->probe.enc_mask & bit)))
        return VA_STATUS_ERROR_UNSUPPORTED_ENTRYPOINT;
    if (entrypoint == VAEntrypointEncSlice && !(d->probe.enc_mask & bit)) return VA_STATUS_ERROR_UNSUPPORTED_ENTRYPOINT;
    if (entrypoint != VAEntrypointVLD && entrypoint != VAEntrypointEncSlice) return VA_STATUS_ERROR_UNSUPPORTED_ENTRYPOINT;

    uint32_t rt = VA_RT_FORMAT_YUV420;
    for (int i = 0; i < nattrs; i++) {
        if (attrs[i].type == VAConfigAttribRTFormat) {
            if (!(attrs[i].value & VA_RT_FORMAT_YUV420)) return VA_STATUS_ERROR_UNSUPPORTED_RT_FORMAT;
            rt = attrs[i].value;
        }
    }

    pthread_mutex_lock(&d->mtx);
    va_config_t *c = NULL;
    for (int i = 0; i < MAX_CONFIGS; i++) if (!d->configs[i].used) { c = &d->configs[i]; break; }
    if (!c) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_ALLOCATION_FAILED; }
    c->used = 1;
    c->id = alloc_id(d);
    c->profile = profile;
    c->entrypoint = entrypoint;
    c->rt_format = rt;
    *out_id = c->id;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaDestroyConfig(VADriverContextP ctx, VAConfigID config_id) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_config_t *c = find_cfg(d, config_id);
    if (!c) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_CONFIG; }
    c->used = 0;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaQueryConfigAttributes(VADriverContextP ctx, VAConfigID config_id,
                                               VAProfile *profile, VAEntrypoint *entrypoint,
                                               VAConfigAttrib *list, int *num) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_config_t *c = find_cfg(d, config_id);
    if (!c) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_CONFIG; }
    if (profile) *profile = c->profile;
    if (entrypoint) *entrypoint = c->entrypoint;
    int n = 0;
    if (list) {
        list[n].type = VAConfigAttribRTFormat; list[n].value = c->rt_format; n++;
    }
    if (num) *num = n;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaQuerySurfaceAttributes(VADriverContextP ctx, VAConfigID config_id,
                                                VASurfaceAttrib *list, unsigned int *num) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    (void)config_id;
    if (!num) return VA_STATUS_ERROR_INVALID_PARAMETER;
    VASurfaceAttrib attrs[6];
    memset(attrs, 0, sizeof(attrs));
    attrs[0].type = VASurfaceAttribPixelFormat; attrs[0].flags = VA_SURFACE_ATTRIB_READABLE | VA_SURFACE_ATTRIB_WRITABLE; attrs[0].value.type = VAGenericValueTypeInteger; attrs[0].value.value.i = (int32_t)VA_FOURCC_NV12;
    attrs[1].type = VASurfaceAttribMinWidth;    attrs[1].flags = VA_SURFACE_ATTRIB_READABLE; attrs[1].value.type = VAGenericValueTypeInteger; attrs[1].value.value.i = 16;
    attrs[2].type = VASurfaceAttribMaxWidth;    attrs[2].flags = VA_SURFACE_ATTRIB_READABLE; attrs[2].value.type = VAGenericValueTypeInteger; attrs[2].value.value.i = (int32_t)(d->probe.max_width ? d->probe.max_width : 3840U);
    attrs[3].type = VASurfaceAttribMinHeight;   attrs[3].flags = VA_SURFACE_ATTRIB_READABLE; attrs[3].value.type = VAGenericValueTypeInteger; attrs[3].value.value.i = 16;
    attrs[4].type = VASurfaceAttribMaxHeight;   attrs[4].flags = VA_SURFACE_ATTRIB_READABLE; attrs[4].value.type = VAGenericValueTypeInteger; attrs[4].value.value.i = (int32_t)(d->probe.max_height ? d->probe.max_height : 2160U);
    attrs[5].type = VASurfaceAttribMemoryType;  attrs[5].flags = VA_SURFACE_ATTRIB_READABLE | VA_SURFACE_ATTRIB_WRITABLE; attrs[5].value.type = VAGenericValueTypeInteger; attrs[5].value.value.i = (int32_t)(VA_SURFACE_ATTRIB_MEM_TYPE_VA | VA_SURFACE_ATTRIB_MEM_TYPE_DRM_PRIME_2);
    if (!list) { *num = 6; return VA_STATUS_SUCCESS; }
    unsigned int n = (*num < 6U) ? *num : 6U;
    memcpy(list, attrs, n * sizeof(VASurfaceAttrib));
    *num = n;
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaCreateSurfaces2(VADriverContextP ctx, unsigned int format,
                                         unsigned int width, unsigned int height,
                                         VASurfaceID *surfaces, unsigned int num_surfaces,
                                         VASurfaceAttrib *attribs, unsigned int num_attribs) {
    (void)attribs; (void)num_attribs;
    if (!(format & VA_RT_FORMAT_YUV420)) return VA_STATUS_ERROR_UNSUPPORTED_RT_FORMAT;
    if (width < 16 || height < 16 || width > 4096 || height > 4096 || num_surfaces == 0)
        return VA_STATUS_ERROR_RESOLUTION_NOT_SUPPORTED;
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;

    uint32_t stride = (width + 15U) & ~15U;
    uint32_t ah = (height + 1U) & ~1U;
    uint32_t uv_off = stride * ah;
    size_t msz = ((size_t)uv_off + (size_t)stride * (ah / 2U) + 4095U) & ~4095U;

    pthread_mutex_lock(&d->mtx);
    unsigned int created = 0;
    for (unsigned int k = 0; k < num_surfaces; k++) {
        va_surface_t *s = NULL;
        for (int i = 0; i < MAX_SURFACES; i++) if (!d->surfaces[i].used) { s = &d->surfaces[i]; break; }
        if (!s) break;
        int mfd = ugpu_create_memfd("uproot_va_surf", msz);
        if (mfd < 0) break;
        uint8_t *mm = (uint8_t *)mmap(NULL, msz, PROT_READ | PROT_WRITE, MAP_SHARED, mfd, 0);
        if (mm == MAP_FAILED) { close(mfd); break; }
        /* Initialize NV12 surface to neutral video black (Y=16, UV=128) instead of 0x00 (neon green) */
        memset(mm, 16, uv_off);
        memset(mm + uv_off, 128, (size_t)stride * (ah / 2U));
        memset(s, 0, sizeof(*s));
        s->used = 1;
        s->id = alloc_id(d);
        s->width = width;
        s->height = height;
        s->stride = stride;
        s->uv_offset = uv_off;
        s->mem_size = msz;
        s->mfd = mfd;
        s->map = mm;
        s->status = VASurfaceReady;
        surfaces[k] = s->id;
        created++;
    }
    if (created < num_surfaces) {
        for (unsigned int k = 0; k < created; k++) {
            va_surface_t *s = find_surf(d, surfaces[k]);
            if (s) { munmap(s->map, s->mem_size); close(s->mfd); s->used = 0; }
        }
        pthread_mutex_unlock(&d->mtx);
        return VA_STATUS_ERROR_ALLOCATION_FAILED;
    }
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaCreateSurfaces(VADriverContextP ctx, int width, int height, int format,
                                        int num_surfaces, VASurfaceID *surfaces) {
    return uproot_vaCreateSurfaces2(ctx, (unsigned int)format, (unsigned int)width,
                                    (unsigned int)height, surfaces, (unsigned int)num_surfaces, NULL, 0);
}

static VAStatus uproot_vaDestroySurfaces(VADriverContextP ctx, VASurfaceID *list, int num) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    for (int i = 0; i < num; i++) {
        va_surface_t *s = find_surf(d, list[i]);
        if (s) {
            if (s->map) munmap(s->map, s->mem_size);
            if (s->mfd >= 0) close(s->mfd);
            s->used = 0;
        }
    }
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaCreateContext(VADriverContextP ctx, VAConfigID config_id,
                                       int picture_width, int picture_height, int flag,
                                       VASurfaceID *render_targets, int num_render_targets,
                                       VAContextID *out_ctx) {
    (void)flag; (void)render_targets; (void)num_render_targets;
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_config_t *cfg = find_cfg(d, config_id);
    if (!cfg) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_CONFIG; }
    va_context_t *c = NULL;
    for (int i = 0; i < MAX_CONTEXTS; i++) if (!d->contexts[i].used) { c = &d->contexts[i]; break; }
    if (!c) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_ALLOCATION_FAILED; }
    memset(c, 0, sizeof(*c));
    c->used = 1;
    c->id = alloc_id(d);
    c->config_id = config_id;
    c->profile = cfg->profile;
    c->entrypoint = cfg->entrypoint;
    c->codec_id = profile_to_codec_id(cfg->profile);
    c->is_encoder = (cfg->entrypoint == VAEntrypointEncSlice) ? 1 : 0;
    c->width = picture_width > 0 ? (uint32_t)picture_width : 640U;
    c->height = picture_height > 0 ? (uint32_t)picture_height : 480U;
    c->fps = 30U;
    c->gop_sec = 1U;
    c->cur_target = VA_INVALID_SURFACE;
    *out_ctx = c->id;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaDestroyContext(VADriverContextP ctx, VAContextID context_id) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_context_t *c = find_ctx(d, context_id);
    if (!c) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_CONTEXT; }
    if (c->mc) { umc_close(c->mc); c->mc = NULL; }
    free(c->au_buf); c->au_buf = NULL;
    c->used = 0;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaCreateBuffer(VADriverContextP ctx, VAContextID context_id, VABufferType type,
                                      unsigned int size, unsigned int num_elements, void *data, VABufferID *out_id) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    size_t total = (size_t)size * (size_t)(num_elements ? num_elements : 1U);
    size_t alloc = (type == VAEncCodedBufferType) ? (total + sizeof(VACodedBufferSegment) + 64U) : (total ? total : 64U);
    uint8_t *mem = (uint8_t *)calloc(1, alloc);
    if (!mem) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    if (data && total > 0 && type != VAEncCodedBufferType) memcpy(mem, data, total);
    if (type == VAEncCodedBufferType) {
        VACodedBufferSegment *seg = (VACodedBufferSegment *)mem;
        seg->size = 0;
        seg->buf = mem + sizeof(VACodedBufferSegment);
        seg->next = NULL;
    }

    pthread_mutex_lock(&d->mtx);
    va_buffer_t *b = NULL;
    for (int i = 0; i < MAX_BUFFERS; i++) if (!d->buffers[i].used) { b = &d->buffers[i]; break; }
    if (!b) { pthread_mutex_unlock(&d->mtx); free(mem); return VA_STATUS_ERROR_ALLOCATION_FAILED; }
    memset(b, 0, sizeof(*b));
    b->used = 1;
    b->id = alloc_id(d);
    b->ctx_id = context_id;
    b->type = type;
    b->size = size;
    b->num_elements = num_elements ? num_elements : 1U;
    b->data = mem;
    b->alloc_size = alloc;
    *out_id = b->id;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaCreateBuffer2(VADriverContextP ctx, VAContextID context_id, VABufferType type,
                                       unsigned int width, unsigned int height,
                                       unsigned int *unit_size, unsigned int *pitch, VABufferID *buf_id) {
    unsigned int p = (width + 15U) & ~15U;
    unsigned int sz = p * height;
    if (unit_size) *unit_size = sz;
    if (pitch) *pitch = p;
    return uproot_vaCreateBuffer(ctx, context_id, type, sz, 1, NULL, buf_id);
}

static VAStatus uproot_vaBufferSetNumElements(VADriverContextP ctx, VABufferID buf_id, unsigned int n) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_buffer_t *b = find_buf(d, buf_id);
    if (!b) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_BUFFER; }
    b->num_elements = n;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaMapBuffer2(VADriverContextP ctx, VABufferID buf_id, void **pbuf, uint32_t flags) {
    (void)flags;
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_buffer_t *b = find_buf(d, buf_id);
    if (!b) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_BUFFER; }
    if (b->is_derived_surface) {
        va_surface_t *s = find_surf(d, b->derived_surf_id);
        if (!s || !s->map) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_SURFACE; }
        *pbuf = s->map;
    } else {
        *pbuf = b->data;
    }
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaMapBuffer(VADriverContextP ctx, VABufferID buf_id, void **pbuf) {
    return uproot_vaMapBuffer2(ctx, buf_id, pbuf, 0);
}

static VAStatus uproot_vaUnmapBuffer(VADriverContextP ctx, VABufferID buf_id) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    int ok = (find_buf(d, buf_id) != NULL);
    pthread_mutex_unlock(&d->mtx);
    return ok ? VA_STATUS_SUCCESS : VA_STATUS_ERROR_INVALID_BUFFER;
}

static VAStatus uproot_vaDestroyBuffer(VADriverContextP ctx, VABufferID buf_id) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_buffer_t *b = find_buf(d, buf_id);
    if (!b) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_BUFFER; }
    if (!b->is_derived_surface) free(b->data);
    b->data = NULL;
    b->used = 0;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaBufferInfo(VADriverContextP ctx, VABufferID buf_id,
                                    VABufferType *type, unsigned int *size, unsigned int *num_elements) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_buffer_t *b = find_buf(d, buf_id);
    if (!b) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_BUFFER; }
    if (type) *type = b->type;
    if (size) *size = b->size;
    if (num_elements) *num_elements = b->num_elements;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaBeginPicture(VADriverContextP ctx, VAContextID context_id, VASurfaceID target) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_context_t *c = find_ctx(d, context_id);
    va_surface_t *s = find_surf(d, target);
    if (!c) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_CONTEXT; }
    if (!s) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_SURFACE; }
    c->cur_target = target;
    c->pic_param_buf = VA_INVALID_ID;
    c->iq_matrix_buf = VA_INVALID_ID;
    c->enc_seq_buf = VA_INVALID_ID;
    c->enc_pic_buf = VA_INVALID_ID;
    c->n_slice_params = 0;
    c->n_slice_datas = 0;
    s->owner_ctx = context_id;
    s->status = VASurfaceRendering;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaRenderPicture(VADriverContextP ctx, VAContextID context_id,
                                       VABufferID *buffers, int num_buffers) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_context_t *c = find_ctx(d, context_id);
    if (!c) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_CONTEXT; }
    for (int i = 0; i < num_buffers; i++) {
        va_buffer_t *b = find_buf(d, buffers[i]);
        if (!b) continue;
        switch (b->type) {
        case VAPictureParameterBufferType:     c->pic_param_buf = b->id; break;
        case VAIQMatrixBufferType:             c->iq_matrix_buf = b->id; break;
        case VAEncSequenceParameterBufferType: c->enc_seq_buf = b->id; break;
        case VAEncPictureParameterBufferType:  c->enc_pic_buf = b->id; break;
        case VASliceParameterBufferType:
            if (c->n_slice_params < MAX_PEND_SLICES) c->slice_param_bufs[c->n_slice_params++] = b->id;
            break;
        case VASliceDataBufferType:
            if (c->n_slice_datas < MAX_PEND_SLICES) c->slice_data_bufs[c->n_slice_datas++] = b->id;
            break;
        default:
            break;
        }
    }
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static uint8_t *ensure_au_buf(va_context_t *c, size_t need) {
    if (c->au_cap >= need) return c->au_buf;
    size_t ncap = need + 65536U;
    uint8_t *nb = (uint8_t *)realloc(c->au_buf, ncap);
    if (!nb) return NULL;
    c->au_buf = nb;
    c->au_cap = ncap;
    return nb;
}

static VAStatus va_end_picture_encode(va_drv_t *d, va_context_t *c, va_surface_t *s) {
    va_buffer_t *seq_b = find_buf(d, c->enc_seq_buf);
    va_buffer_t *pic_b = find_buf(d, c->enc_pic_buf);
    if (!pic_b || !pic_b->data) return VA_STATUS_ERROR_INVALID_PARAMETER;

    VABufferID coded_id = VA_INVALID_ID;
    int is_idr = (c->frame_seq == 0) ? 1 : 0;

    if (c->codec_id == UGPU_MC_CODEC_H264) {
        if (seq_b && seq_b->data && seq_b->size >= sizeof(VAEncSequenceParameterBufferH264_Prefix)) {
            const VAEncSequenceParameterBufferH264_Prefix *sq =
                (const VAEncSequenceParameterBufferH264_Prefix *)seq_b->data;
            if (sq->bits_per_second > 0) c->bitrate = sq->bits_per_second;
            if (sq->intra_idr_period > 0 && c->fps > 0) {
                uint32_t g = sq->intra_idr_period / c->fps;
                c->gop_sec = g > 0 ? g : 1U;
            }
        }
        if (pic_b->size >= sizeof(VAEncPictureParameterBufferH264_Prefix)) {
            const VAEncPictureParameterBufferH264_Prefix *pp =
                (const VAEncPictureParameterBufferH264_Prefix *)pic_b->data;
            coded_id = pp->coded_buf;
            if (pp->pic_fields.bits.idr_pic_flag) is_idr = 1;
        }
    } else if (c->codec_id == UGPU_MC_CODEC_HEVC) {
        if (seq_b && seq_b->data && seq_b->size >= sizeof(VAEncSequenceParameterBufferHEVC_Prefix)) {
            const VAEncSequenceParameterBufferHEVC_Prefix *sq =
                (const VAEncSequenceParameterBufferHEVC_Prefix *)seq_b->data;
            if (sq->bits_per_second > 0) c->bitrate = sq->bits_per_second;
        }
        if (pic_b->size >= sizeof(VAEncPictureParameterBufferHEVC_Prefix)) {
            const VAEncPictureParameterBufferHEVC_Prefix *pp =
                (const VAEncPictureParameterBufferHEVC_Prefix *)pic_b->data;
            coded_id = pp->coded_buf;
            if (pp->pic_fields.bits.coding_type == 1U) is_idr = 1;
        }
    }

    va_buffer_t *coded_b = find_buf(d, coded_id);
    if (!coded_b || !coded_b->data) return VA_STATUS_ERROR_INVALID_BUFFER;

    if (!c->mc) {
        c->mc = umc_open(c->codec_id, 1, c->width, c->height, c->bitrate, c->fps, c->gop_sec, NULL, 0);
        if (!c->mc) return VA_STATUS_ERROR_OPERATION_FAILED;
    }

    ugpu_mc_encode_rep_t rep;
    memset(&rep, 0, sizeof(rep));
    uint32_t fl = UGPU_MC_FLAG_DRAIN | (is_idr ? UGPU_MC_FLAG_KEYFRAME : 0U);
    int64_t pts = (int64_t)(c->frame_seq++ * 33333ULL);
    int rc = umc_encode(c->mc, s->map, s->map + s->uv_offset, s->width, s->height, s->stride, pts, fl, 80, &rep);
    if (rc != 0) return VA_STATUS_ERROR_OPERATION_FAILED;
    for (int p = 0; p < 3 && !rep.has_packet; p++) {
        (void)umc_poll_encode(c->mc, 40, &rep);
    }

    VACodedBufferSegment *seg = (VACodedBufferSegment *)coded_b->data;
    size_t max_payload = (coded_b->alloc_size > sizeof(VACodedBufferSegment))
        ? (coded_b->alloc_size - sizeof(VACodedBufferSegment)) : 0;
    if (rep.has_packet && rep.out_size > 0) {
        const void *pkt = umc_out_buf(c->mc, NULL);
        size_t copy_sz = rep.out_size <= max_payload ? rep.out_size : max_payload;
        if (pkt && copy_sz > 0) memcpy(coded_b->data + sizeof(VACodedBufferSegment), pkt, copy_sz);
        seg->size = (uint32_t)copy_sz;
    } else {
        seg->size = 0;
    }
    seg->bit_offset = 0;
    seg->status = 0;
    seg->buf = coded_b->data + sizeof(VACodedBufferSegment);
    seg->next = NULL;
    s->status = VASurfaceReady;
    return VA_STATUS_SUCCESS;
}

static VAStatus va_end_picture_decode(va_drv_t *d, va_context_t *c, va_surface_t *s) {
    /* Detect H.264 IDR upfront so SPS+PPS is only emitted on startup or IDR (never mid-GOP!). */
    int has_h264_idr = 0;
    if (c->codec_id == UGPU_MC_CODEC_H264) {
        for (int i = 0; i < c->n_slice_datas && !has_h264_idr; i++) {
            va_buffer_t *db = find_buf(d, c->slice_data_bufs[i]);
            if (!db || !db->data) continue;
            size_t db_total = (size_t)db->size * (size_t)db->num_elements;
            va_buffer_t *pb = (i < c->n_slice_params) ? find_buf(d, c->slice_param_bufs[i]) : NULL;
            uint32_t off = (pb && pb->data && pb->size >= sizeof(VASliceParameterBufferBase) && pb->num_elements > 0)
                ? ((const VASliceParameterBufferBase *)pb->data)->slice_data_offset : 0U;
            if (off < db_total) {
                const uint8_t *sp = db->data + off;
                size_t rem = db_total - off;
                if (rem >= 4 && sp[0] == 0 && sp[1] == 0 && sp[2] == 1) { sp += 3; rem -= 3; }
                else if (rem >= 5 && sp[0] == 0 && sp[1] == 0 && sp[2] == 0 && sp[3] == 1) { sp += 4; rem -= 4; }
                if (rem >= 1 && (sp[0] & 0x1FU) == 5U) has_h264_idr = 1;
            }
        }
    }

    /* Synthesize H.264 Annex-B SPS+PPS if H.264 VLD */
    uint8_t csd_buf[512];
    size_t csd_len = 0;
    int send_csd = 0;
    if (c->codec_id == UGPU_MC_CODEC_H264) {
        va_buffer_t *pp_b = find_buf(d, c->pic_param_buf);
        va_buffer_t *sp_b = (c->n_slice_params > 0) ? find_buf(d, c->slice_param_bufs[0]) : NULL;
        if (pp_b && pp_b->data && pp_b->size >= 640U) {
            const VAPictureParameterBufferH264 *pp = (const VAPictureParameterBufferH264 *)pp_b->data;
            const VASliceParameterBufferH264 *sp = (sp_b && sp_b->data && sp_b->size >= sizeof(VASliceParameterBufferH264))
                ? (const VASliceParameterBufferH264 *)sp_b->data : NULL;
            csd_len = h264_synth_sps_pps(c->profile, c->width, c->height, pp, sp, csd_buf, sizeof(csd_buf));
            if (csd_len > 0 && (c->last_csd_len == 0 || has_h264_idr)) {
                memcpy(c->last_csd, csd_buf, csd_len);
                c->last_csd_len = csd_len;
                send_csd = 1;
            }
        }
    }

    if (!c->mc) {
        c->mc = umc_open(c->codec_id, 0, c->width, c->height, 0, 0, 0, NULL, 0);
        if (!c->mc) {
            if (getenv("UPROOT_GPU_DEBUG"))
                fprintf(stderr, "[uproot-vaapi] umc_open dec failed codec=%u %ux%u\n",
                        c->codec_id, c->width, c->height);
            return VA_STATUS_ERROR_OPERATION_FAILED;
        }
    }

    /* Assemble access unit from VASliceParameterBuffer + VASliceDataBuffer */
    size_t est = csd_len + 64U;
    for (int i = 0; i < c->n_slice_datas; i++) {
        va_buffer_t *db = find_buf(d, c->slice_data_bufs[i]);
        if (db) est += (size_t)db->size * (size_t)db->num_elements + 16U;
    }
    uint8_t *au = ensure_au_buf(c, est);
    if (!au) return VA_STATUS_ERROR_ALLOCATION_FAILED;

    size_t au_len = 0;
    int is_key = has_h264_idr;
    if (send_csd && csd_len > 0) {
        memcpy(au + au_len, csd_buf, csd_len);
        au_len += csd_len;
    }

    /* VP8 VA-API callers (FFmpeg/mpv/Firefox) strip the 3/10-byte uncompressed RFC 6386 frame tag
     * before VASliceDataBufferType; reconstruct it from VAPictureParameterBufferVP8 + SliceParam! */
    if (c->codec_id == UGPU_MC_CODEC_VP8) {
        va_buffer_t *pp_b = find_buf(d, c->pic_param_buf);
        va_buffer_t *sp_b = (c->n_slice_params > 0) ? find_buf(d, c->slice_param_bufs[0]) : NULL;
        va_buffer_t *db0  = (c->n_slice_datas > 0) ? find_buf(d, c->slice_data_bufs[0]) : NULL;
        if (pp_b && pp_b->data && pp_b->size >= sizeof(VAPictureParameterBufferVP8_Prefix) &&
            sp_b && sp_b->data && sp_b->size >= sizeof(VASliceParameterBufferVP8_Prefix) &&
            db0 && db0->data) {
            const VAPictureParameterBufferVP8_Prefix *vp =
                (const VAPictureParameterBufferVP8_Prefix *)pp_b->data;
            const VASliceParameterBufferVP8_Prefix *vsp =
                (const VASliceParameterBufferVP8_Prefix *)sp_b->data;
            uint32_t kf = vp->pic_fields.bits.key_frame & 1U; /* 0 = keyframe, 1 = inter */
            uint32_t ver = vp->pic_fields.bits.version & 7U;
            size_t d0sz = (size_t)db0->size * (size_t)db0->num_elements;
            const uint8_t *d0p = db0->data + (vsp->slice_data_offset < d0sz ? vsp->slice_data_offset : 0U);
            size_t d0rem = (vsp->slice_data_offset < d0sz) ? (d0sz - vsp->slice_data_offset) : 0U;
            int already_has_tag = (kf == 0U && d0rem >= 10U &&
                                   d0p[3] == 0x9DU && d0p[4] == 0x01U && d0p[5] == 0x2AU);
            if (!already_has_tag) {
                uint32_t fpsz = vsp->partition_size[0] + ((vsp->macroblock_offset + 7U) >> 3);
                if (fpsz == 0U || fpsz > d0rem) fpsz = (uint32_t)d0rem;
                uint32_t tag = kf | (ver << 1) | (1U << 4) | ((fpsz & 0x7FFFFU) << 5);
                au[au_len++] = (uint8_t)(tag & 0xFFU);
                au[au_len++] = (uint8_t)((tag >> 8) & 0xFFU);
                au[au_len++] = (uint8_t)((tag >> 16) & 0xFFU);
                if (kf == 0U) {
                    uint32_t fw = vp->frame_width ? vp->frame_width : c->width;
                    uint32_t fh = vp->frame_height ? vp->frame_height : c->height;
                    au[au_len++] = 0x9DU;
                    au[au_len++] = 0x01U;
                    au[au_len++] = 0x2AU;
                    au[au_len++] = (uint8_t)(fw & 0xFFU);
                    au[au_len++] = (uint8_t)((fw >> 8) & 0x3FU);
                    au[au_len++] = (uint8_t)(fh & 0xFFU);
                    au[au_len++] = (uint8_t)((fh >> 8) & 0x3FU);
                    is_key = 1;
                }
            }
        }
    }

    int need_startcode = (c->codec_id == UGPU_MC_CODEC_H264 || c->codec_id == UGPU_MC_CODEC_HEVC);
    for (int i = 0; i < c->n_slice_datas; i++) {
        va_buffer_t *db = find_buf(d, c->slice_data_bufs[i]);
        if (!db || !db->data) continue;
        size_t db_total = (size_t)db->size * (size_t)db->num_elements;
        va_buffer_t *pb = (i < c->n_slice_params) ? find_buf(d, c->slice_param_bufs[i]) : NULL;

        if (pb && pb->data && pb->size >= sizeof(VASliceParameterBufferBase) && pb->num_elements > 0) {
            for (uint32_t e = 0; e < pb->num_elements; e++) {
                const VASliceParameterBufferBase *sb =
                    (const VASliceParameterBufferBase *)(pb->data + (size_t)e * pb->size);
                uint32_t off = sb->slice_data_offset;
                uint32_t sz = sb->slice_data_size;
                if (off >= db_total) continue;
                if ((size_t)off + sz > db_total) sz = (uint32_t)(db_total - off);
                if (sz == 0) continue;
                const uint8_t *sp = db->data + off;
                int has_sc = (sz >= 3 && sp[0] == 0 && sp[1] == 0 && (sp[2] == 1 || (sz >= 4 && sp[2] == 0 && sp[3] == 1)));
                if (need_startcode && !has_sc) {
                    au[au_len++] = 0x00; au[au_len++] = 0x00; au[au_len++] = 0x00; au[au_len++] = 0x01;
                }
                if (c->codec_id == UGPU_MC_CODEC_H264 && !has_sc && (sp[0] & 0x1FU) == 5U) is_key = 1;
                memcpy(au + au_len, sp, sz);
                au_len += sz;
            }
        } else if (db_total > 0) {
            const uint8_t *sp = db->data;
            int has_sc = (db_total >= 3 && sp[0] == 0 && sp[1] == 0 && (sp[2] == 1 || (db_total >= 4 && sp[2] == 0 && sp[3] == 1)));
            if (need_startcode && !has_sc) {
                au[au_len++] = 0x00; au[au_len++] = 0x00; au[au_len++] = 0x00; au[au_len++] = 0x01;
            }
            memcpy(au + au_len, sp, db_total);
            au_len += db_total;
        }
    }

    if (au_len == 0) {
        s->status = VASurfaceReady;
        return VA_STATUS_SUCCESS;
    }

    if (c->n_pending < 32) c->pending_surfs[c->n_pending++] = s->id;
    s->has_frame = 0;

    ugpu_mc_decode_rep_t rep;
    memset(&rep, 0, sizeof(rep));
    /* Encode target VASurfaceID in pts_us so B-frame/reordered outputs match their exact VASurface! */
    int rc = umc_decode(c->mc, au, au_len, (int64_t)s->id, is_key ? UGPU_MC_FLAG_KEYFRAME : 0U, 20, &rep);
    if (getenv("UPROOT_GPU_DEBUG")) {
        va_buffer_t *pp_b = find_buf(d, c->pic_param_buf);
        fprintf(stderr, "[uproot-vaapi] dec codec=%u pp_sz=%u(want=%zu) csd=%zu au=%zu rc=%d has=%u\n",
                c->codec_id, pp_b ? pp_b->size : 0U, sizeof(VAPictureParameterBufferH264),
                csd_len, au_len, rc, rep.has_frame);
    }
    if (rc != 0) return VA_STATUS_ERROR_OPERATION_FAILED;
    if (rep.has_frame) {
        dispatch_decoded_frame(d, c, &rep);
    }
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaEndPicture(VADriverContextP ctx, VAContextID context_id) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_context_t *c = find_ctx(d, context_id);
    if (!c) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_CONTEXT; }
    va_surface_t *s = find_surf(d, c->cur_target);
    if (!s) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_SURFACE; }
    VAStatus st = c->is_encoder ? va_end_picture_encode(d, c, s) : va_end_picture_decode(d, c, s);
    c->cur_target = VA_INVALID_SURFACE;
    pthread_mutex_unlock(&d->mtx);
    return st;
}

static void va_sync_surface_locked(va_drv_t *d, va_surface_t *s) {
    if (!s) return;
    if (!s->has_frame && s->owner_ctx != 0) {
        va_context_t *c = find_ctx(d, s->owner_ctx);
        if (c && !c->is_encoder && c->mc) {
            int empty_polls = 0;
            for (int p = 0; p < 8 && !s->has_frame; p++) {
                ugpu_mc_decode_rep_t rep;
                memset(&rep, 0, sizeof(rep));
                int prc = umc_poll_decode(c->mc, 25, &rep);
                if (prc == 0 && rep.has_frame) {
                    dispatch_decoded_frame(d, c, &rep);
                    empty_polls = 0;
                } else if (prc != 0 || ++empty_polls >= 2) {
                    break;
                }
            }
        }
    }
    s->status = VASurfaceReady;
}

static VAStatus uproot_vaSyncSurface(VADriverContextP ctx, VASurfaceID target) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_surface_t *s = find_surf(d, target);
    if (!s) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_SURFACE; }
    va_sync_surface_locked(d, s);
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaSyncSurface2(VADriverContextP ctx, VASurfaceID target, uint64_t timeout_ns) {
    (void)timeout_ns;
    return uproot_vaSyncSurface(ctx, target);
}

static VAStatus uproot_vaSyncBuffer(VADriverContextP ctx, VABufferID buf_id, uint64_t timeout_ns) {
    (void)ctx; (void)buf_id; (void)timeout_ns;
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaQuerySurfaceStatus(VADriverContextP ctx, VASurfaceID target, VASurfaceStatus *status) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_surface_t *s = find_surf(d, target);
    if (!s) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_SURFACE; }
    if (status) *status = s->status;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaQuerySurfaceError(VADriverContextP ctx, VASurfaceID target, VAStatus err, void **info) {
    (void)ctx; (void)target; (void)err;
    if (info) *info = NULL;
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaPutSurface(VADriverContextP ctx, VASurfaceID surface, void *draw,
                                    short sx, short sy, unsigned short sw, unsigned short sh,
                                    short dx, short dy, unsigned short dw, unsigned short dh,
                                    void *clip, unsigned int nclip, unsigned int flags) {
    (void)ctx; (void)surface; (void)draw; (void)sx; (void)sy; (void)sw; (void)sh;
    (void)dx; (void)dy; (void)dw; (void)dh; (void)clip; (void)nclip; (void)flags;
    return VA_STATUS_ERROR_UNIMPLEMENTED;
}

static VAStatus uproot_vaQueryImageFormats(VADriverContextP ctx, VAImageFormat *list, int *num) {
    (void)ctx;
    int n = 0;
    memset(&list[n], 0, sizeof(list[n]));
    list[n].fourcc = VA_FOURCC_NV12; list[n].byte_order = VA_LSB_FIRST; list[n].bits_per_pixel = 12; n++;
    memset(&list[n], 0, sizeof(list[n]));
    list[n].fourcc = VA_FOURCC_I420; list[n].byte_order = VA_LSB_FIRST; list[n].bits_per_pixel = 12; n++;
    *num = n;
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaCreateImage(VADriverContextP ctx, VAImageFormat *fmt, int width, int height, VAImage *out) {
    if (!fmt || !out || width < 2 || height < 2) return VA_STATUS_ERROR_INVALID_PARAMETER;
    if (fmt->fourcc != VA_FOURCC_NV12 && fmt->fourcc != VA_FOURCC_I420) return VA_STATUS_ERROR_INVALID_IMAGE_FORMAT;
    uint32_t w = (uint32_t)width, h = (uint32_t)height;
    uint32_t stride = (w + 15U) & ~15U;
    uint32_t ah = (h + 1U) & ~1U;
    uint32_t y_sz = stride * ah;
    uint32_t total = y_sz + stride * (ah / 2U);

    VABufferID bid = VA_INVALID_ID;
    VAStatus st = uproot_vaCreateBuffer(ctx, VA_INVALID_ID, VAImageBufferType, total, 1, NULL, &bid);
    if (st != VA_STATUS_SUCCESS) return st;

    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_image_t *im = NULL;
    for (int i = 0; i < MAX_IMAGES; i++) if (!d->images[i].used) { im = &d->images[i]; break; }
    if (!im) { pthread_mutex_unlock(&d->mtx); uproot_vaDestroyBuffer(ctx, bid); return VA_STATUS_ERROR_ALLOCATION_FAILED; }
    memset(im, 0, sizeof(*im));
    im->used = 1;
    im->id = alloc_id(d);
    im->va_img.image_id = im->id;
    im->va_img.format = *fmt;
    im->va_img.buf = bid;
    im->va_img.width = (uint16_t)w;
    im->va_img.height = (uint16_t)h;
    im->va_img.data_size = total;
    if (fmt->fourcc == VA_FOURCC_NV12) {
        im->va_img.num_planes = 2;
        im->va_img.pitches[0] = stride; im->va_img.offsets[0] = 0;
        im->va_img.pitches[1] = stride; im->va_img.offsets[1] = y_sz;
    } else {
        im->va_img.num_planes = 3;
        im->va_img.pitches[0] = stride;      im->va_img.offsets[0] = 0;
        im->va_img.pitches[1] = stride / 2U; im->va_img.offsets[1] = y_sz;
        im->va_img.pitches[2] = stride / 2U; im->va_img.offsets[2] = y_sz + (stride / 2U) * (ah / 2U);
    }
    *out = im->va_img;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaDeriveImage(VADriverContextP ctx, VASurfaceID surface, VAImage *out) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_surface_t *s = find_surf(d, surface);
    if (!s) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_SURFACE; }
    if (!s->has_frame && s->owner_ctx != 0) va_sync_surface_locked(d, s);
    va_buffer_t *b = NULL;
    for (int i = 0; i < MAX_BUFFERS; i++) if (!d->buffers[i].used) { b = &d->buffers[i]; break; }
    va_image_t *im = NULL;
    for (int i = 0; i < MAX_IMAGES; i++) if (!d->images[i].used) { im = &d->images[i]; break; }
    if (!b || !im) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_ALLOCATION_FAILED; }
    memset(b, 0, sizeof(*b));
    b->used = 1;
    b->id = alloc_id(d);
    b->type = VAImageBufferType;
    b->size = (uint32_t)s->mem_size;
    b->num_elements = 1;
    b->is_derived_surface = 1;
    b->derived_surf_id = s->id;

    memset(im, 0, sizeof(*im));
    im->used = 1;
    im->is_derived = 1;
    im->id = alloc_id(d);
    im->va_img.image_id = im->id;
    im->va_img.format.fourcc = VA_FOURCC_NV12;
    im->va_img.format.byte_order = VA_LSB_FIRST;
    im->va_img.format.bits_per_pixel = 12;
    im->va_img.buf = b->id;
    im->va_img.width = (uint16_t)s->width;
    im->va_img.height = (uint16_t)s->height;
    im->va_img.data_size = (uint32_t)s->mem_size;
    im->va_img.num_planes = 2;
    im->va_img.pitches[0] = s->stride; im->va_img.offsets[0] = 0;
    im->va_img.pitches[1] = s->stride; im->va_img.offsets[1] = s->uv_offset;
    *out = im->va_img;
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaDestroyImage(VADriverContextP ctx, VAImageID img_id) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_image_t *im = find_img(d, img_id);
    if (!im) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_IMAGE; }
    VABufferID bid = im->va_img.buf;
    im->used = 0;
    pthread_mutex_unlock(&d->mtx);
    if (bid != VA_INVALID_ID) (void)uproot_vaDestroyBuffer(ctx, bid);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaSetImagePalette(VADriverContextP ctx, VAImageID img, unsigned char *pal) {
    (void)ctx; (void)img; (void)pal;
    return VA_STATUS_ERROR_UNIMPLEMENTED;
}

static VAStatus uproot_vaGetImage(VADriverContextP ctx, VASurfaceID surface,
                                  int x, int y, unsigned int width, unsigned int height, VAImageID img_id) {
    (void)x; (void)y;
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_surface_t *s = find_surf(d, surface);
    va_image_t *im = find_img(d, img_id);
    if (!s || !im) { pthread_mutex_unlock(&d->mtx); return !s ? VA_STATUS_ERROR_INVALID_SURFACE : VA_STATUS_ERROR_INVALID_IMAGE; }
    if (!s->has_frame && s->owner_ctx != 0) va_sync_surface_locked(d, s);
    va_buffer_t *b = find_buf(d, im->va_img.buf);
    uint8_t *dst = b ? (b->is_derived_surface ? s->map : b->data) : NULL;
    if (!dst || !s->map) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_BUFFER; }

    uint32_t cw = width < s->width ? width : s->width;
    uint32_t ch = height < s->height ? height : s->height;
    if (cw > im->va_img.width) cw = im->va_img.width;
    if (ch > im->va_img.height) ch = im->va_img.height;

    for (uint32_t r = 0; r < ch; r++) {
        memcpy(dst + im->va_img.offsets[0] + (size_t)r * im->va_img.pitches[0],
               s->map + (size_t)r * s->stride, cw);
    }
    const uint8_t *suv = s->map + s->uv_offset;
    if (im->va_img.format.fourcc == VA_FOURCC_NV12) {
        for (uint32_t r = 0; r < ch / 2U; r++) {
            memcpy(dst + im->va_img.offsets[1] + (size_t)r * im->va_img.pitches[1],
                   suv + (size_t)r * s->stride, cw);
        }
    } else if (im->va_img.format.fourcc == VA_FOURCC_I420) {
        for (uint32_t r = 0; r < ch / 2U; r++) {
            const uint8_t *ruv = suv + (size_t)r * s->stride;
            uint8_t *du = dst + im->va_img.offsets[1] + (size_t)r * im->va_img.pitches[1];
            uint8_t *dv = dst + im->va_img.offsets[2] + (size_t)r * im->va_img.pitches[2];
            for (uint32_t c = 0; c < cw / 2U; c++) { du[c] = ruv[c * 2U]; dv[c] = ruv[c * 2U + 1U]; }
        }
    }
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaPutImage(VADriverContextP ctx, VASurfaceID surface, VAImageID img_id,
                                  int sx, int sy, unsigned int sw, unsigned int sh,
                                  int dx, int dy, unsigned int dw, unsigned int dh) {
    (void)sx; (void)sy; (void)dx; (void)dy; (void)dw; (void)dh;
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_surface_t *s = find_surf(d, surface);
    va_image_t *im = find_img(d, img_id);
    if (!s || !im) { pthread_mutex_unlock(&d->mtx); return !s ? VA_STATUS_ERROR_INVALID_SURFACE : VA_STATUS_ERROR_INVALID_IMAGE; }
    if (!s->has_frame && s->owner_ctx != 0) va_sync_surface_locked(d, s);
    va_buffer_t *b = find_buf(d, im->va_img.buf);
    const uint8_t *src = b ? (b->is_derived_surface ? s->map : b->data) : NULL;
    if (!src || !s->map) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_BUFFER; }

    uint32_t cw = sw < s->width ? sw : s->width;
    uint32_t ch = sh < s->height ? sh : s->height;
    if (cw > im->va_img.width) cw = im->va_img.width;
    if (ch > im->va_img.height) ch = im->va_img.height;

    for (uint32_t r = 0; r < ch; r++) {
        memcpy(s->map + (size_t)r * s->stride,
               src + im->va_img.offsets[0] + (size_t)r * im->va_img.pitches[0], cw);
    }
    uint8_t *duv = s->map + s->uv_offset;
    if (im->va_img.format.fourcc == VA_FOURCC_NV12) {
        for (uint32_t r = 0; r < ch / 2U; r++) {
            memcpy(duv + (size_t)r * s->stride,
                   src + im->va_img.offsets[1] + (size_t)r * im->va_img.pitches[1], cw);
        }
    } else if (im->va_img.format.fourcc == VA_FOURCC_I420) {
        for (uint32_t r = 0; r < ch / 2U; r++) {
            const uint8_t *su = src + im->va_img.offsets[1] + (size_t)r * im->va_img.pitches[1];
            const uint8_t *sv = src + im->va_img.offsets[2] + (size_t)r * im->va_img.pitches[2];
            uint8_t *ruv = duv + (size_t)r * s->stride;
            for (uint32_t c = 0; c < cw / 2U; c++) { ruv[c * 2U] = su[c]; ruv[c * 2U + 1U] = sv[c]; }
        }
    }
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaExportSurfaceHandle(VADriverContextP ctx, VASurfaceID surface_id,
                                             uint32_t mem_type, uint32_t flags, void *descriptor) {
    if (mem_type != VA_SURFACE_ATTRIB_MEM_TYPE_DRM_PRIME_2 || !descriptor)
        return VA_STATUS_ERROR_UNSUPPORTED_MEMORY_TYPE;
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    pthread_mutex_lock(&d->mtx);
    va_surface_t *s = find_surf(d, surface_id);
    if (!s || s->mfd < 0) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_INVALID_SURFACE; }
    /* Players like mpv call vaExportSurfaceHandle BEFORE vaSyncSurface; ensure
     * pending AMediaCodec decode output is materialized before exporting the FD
     * (0 ns fast-path when s->has_frame is already 1 or on unused probe surfaces). */
    if (!s->has_frame && s->owner_ctx != 0) va_sync_surface_locked(d, s);
    int dfd = dup(s->mfd);
    if (dfd < 0) { pthread_mutex_unlock(&d->mtx); return VA_STATUS_ERROR_ALLOCATION_FAILED; }
    VADRMPRIMESurfaceDescriptor *desc = (VADRMPRIMESurfaceDescriptor *)descriptor;
    memset(desc, 0, sizeof(*desc));
    desc->fourcc = VA_FOURCC_NV12;
    desc->width = s->width;
    desc->height = s->height;
    desc->num_objects = 1;
    desc->objects[0].fd = dfd;
    desc->objects[0].size = (uint32_t)s->mem_size;
    desc->objects[0].drm_format_modifier = 0; /* DRM_FORMAT_MOD_LINEAR */
    /* Respect VA_EXPORT_SURFACE_SEPARATE_LAYERS (0x4, used by Firefox/mpv/GStreamer)
     * vs VA_EXPORT_SURFACE_COMPOSED_LAYERS (0x8, used by Chromium/Brave). */
    if (flags & 0x00000004U) {
        desc->num_layers = 2;
        desc->layers[0].drm_format = 0x20203852U; /* DRM_FORMAT_R8   ('R','8',' ',' ') */
        desc->layers[0].num_planes = 1;
        desc->layers[0].object_index[0] = 0;
        desc->layers[0].offset[0] = 0;
        desc->layers[0].pitch[0] = s->stride;
        desc->layers[1].drm_format = 0x38385247U; /* DRM_FORMAT_GR88 ('G','R','8','8') */
        desc->layers[1].num_planes = 1;
        desc->layers[1].object_index[0] = 0;
        desc->layers[1].offset[0] = s->uv_offset;
        desc->layers[1].pitch[0] = s->stride;
    } else {
        desc->num_layers = 1;
        desc->layers[0].drm_format = VA_FOURCC_NV12;
        desc->layers[0].num_planes = 2;
        desc->layers[0].object_index[0] = 0; desc->layers[0].offset[0] = 0;            desc->layers[0].pitch[0] = s->stride;
        desc->layers[0].object_index[1] = 0; desc->layers[0].offset[1] = s->uv_offset; desc->layers[0].pitch[1] = s->stride;
    }
    pthread_mutex_unlock(&d->mtx);
    return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaQuerySubpictureFormats(VADriverContextP ctx, VAImageFormat *fmt_list,
                                                unsigned int *flags, unsigned int *num_formats) {
    (void)ctx; (void)fmt_list; (void)flags;
    if (num_formats) *num_formats = 0;
    return VA_STATUS_SUCCESS;
}
static VAStatus uproot_vaSubpicUnimpl(VADriverContextP ctx) {
    (void)ctx;
    return VA_STATUS_ERROR_UNIMPLEMENTED;
}

static VAStatus uproot_vaQueryDisplayAttributes(VADriverContextP ctx, VADisplayAttribute *l, int *n) {
    (void)ctx; (void)l; if (n) *n = 0; return VA_STATUS_SUCCESS;
}
static VAStatus uproot_vaGetDisplayAttributes(VADriverContextP ctx, VADisplayAttribute *l, int n) {
    (void)ctx; (void)l; (void)n; return VA_STATUS_SUCCESS;
}
static VAStatus uproot_vaSetDisplayAttributes(VADriverContextP ctx, VADisplayAttribute *l, int n) {
    (void)ctx; (void)l; (void)n; return VA_STATUS_SUCCESS;
}

static VAStatus uproot_vaTerminate(VADriverContextP ctx) {
    va_drv_t *d = (va_drv_t *)ctx->pDriverData;
    if (!d) return VA_STATUS_SUCCESS;
    for (int i = 0; i < MAX_CONTEXTS; i++) {
        if (d->contexts[i].used) {
            if (d->contexts[i].mc) umc_close(d->contexts[i].mc);
            free(d->contexts[i].au_buf);
        }
    }
    for (int i = 0; i < MAX_BUFFERS; i++) {
        if (d->buffers[i].used && !d->buffers[i].is_derived_surface) free(d->buffers[i].data);
    }
    for (int i = 0; i < MAX_SURFACES; i++) {
        if (d->surfaces[i].used) {
            if (d->surfaces[i].map) munmap(d->surfaces[i].map, d->surfaces[i].mem_size);
            if (d->surfaces[i].mfd >= 0) close(d->surfaces[i].mfd);
        }
    }
    pthread_mutex_destroy(&d->mtx);
    free(d);
    ctx->pDriverData = NULL;
    return VA_STATUS_SUCCESS;
}

/* =========================================================================
 * 4. Driver Init & Multi-Version __vaDriverInit_1_XX Entrypoints
 * ========================================================================= */
static int mc_codec_is_sw(const char *name) {
    if (!name || !name[0]) return 0;
    return (strncmp(name, "c2.android.", 11) == 0 ||
            strncmp(name, "OMX.google.", 11) == 0);
}

static VAStatus uproot_va_driver_init(VADriverContextP ctx) {
    if (!ctx || !ctx->vtable) return VA_STATUS_ERROR_INVALID_DISPLAY;

    ugpu_mc_probe_rep_t pr;
    if (umc_probe(&pr) != 0 || !pr.available || (pr.dec_mask == 0 && pr.enc_mask == 0)) {
        return VA_STATUS_ERROR_OPERATION_FAILED;
    }

    /* Filter out Android software-only decoders/encoders (e.g. c2.android.av1.decoder,
     * OMX.google.*) so browsers/players only advertise genuine SoC hardware VA-API codecs.
     * Opt-in override: UPROOT_VAAPI_ALLOW_SW_CODEC=1. */
    const char *allow_sw = getenv("UPROOT_VAAPI_ALLOW_SW_CODEC");
    if (!allow_sw || strcmp(allow_sw, "1") != 0) {
        for (int i = 0; i < 5; i++) {
            uint32_t bit = (1U << i);
            if ((pr.dec_mask & bit) && mc_codec_is_sw(pr.dec_names[i])) {
                pr.dec_mask &= ~bit;
            }
            if ((pr.enc_mask & bit) && mc_codec_is_sw(pr.enc_names[i])) {
                pr.enc_mask &= ~bit;
            }
        }
        if (pr.dec_mask == 0 && pr.enc_mask == 0) {
            return VA_STATUS_ERROR_OPERATION_FAILED;
        }
    }

    va_drv_t *d = (va_drv_t *)calloc(1, sizeof(*d));
    if (!d) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    pthread_mutex_init(&d->mtx, NULL);
    d->probe = pr;
    snprintf(d->vendor_str, sizeof(d->vendor_str),
             "uProot-AMediaCodec VA-API (%s)",
             (pr.dec_mask & UGPU_MC_CAP_H264) ? pr.dec_names[0] : "Android-HW");

    ctx->pDriverData = d;
    ctx->max_profiles = 12;
    ctx->max_entrypoints = 4;
    ctx->max_attributes = 16;
    ctx->max_image_formats = 4;
    ctx->max_subpic_formats = 1;
    ctx->max_display_attributes = 1;
    ctx->str_vendor = d->vendor_str;

    struct VADriverVTable *vt = ctx->vtable;
    vt->vaTerminate                = uproot_vaTerminate;
    vt->vaQueryConfigProfiles      = uproot_vaQueryConfigProfiles;
    vt->vaQueryConfigEntrypoints   = uproot_vaQueryConfigEntrypoints;
    vt->vaGetConfigAttributes      = uproot_vaGetConfigAttributes;
    vt->vaCreateConfig             = uproot_vaCreateConfig;
    vt->vaDestroyConfig            = uproot_vaDestroyConfig;
    vt->vaQueryConfigAttributes    = uproot_vaQueryConfigAttributes;
    vt->vaCreateSurfaces           = uproot_vaCreateSurfaces;
    vt->vaDestroySurfaces          = uproot_vaDestroySurfaces;
    vt->vaCreateContext            = uproot_vaCreateContext;
    vt->vaDestroyContext           = uproot_vaDestroyContext;
    vt->vaCreateBuffer             = uproot_vaCreateBuffer;
    vt->vaBufferSetNumElements     = uproot_vaBufferSetNumElements;
    vt->vaMapBuffer                = uproot_vaMapBuffer;
    vt->vaUnmapBuffer              = uproot_vaUnmapBuffer;
    vt->vaDestroyBuffer            = uproot_vaDestroyBuffer;
    vt->vaBeginPicture             = uproot_vaBeginPicture;
    vt->vaRenderPicture            = uproot_vaRenderPicture;
    vt->vaEndPicture               = uproot_vaEndPicture;
    vt->vaSyncSurface              = uproot_vaSyncSurface;
    vt->vaQuerySurfaceStatus       = uproot_vaQuerySurfaceStatus;
    vt->vaQuerySurfaceError        = uproot_vaQuerySurfaceError;
    vt->vaPutSurface               = uproot_vaPutSurface;
    vt->vaQueryImageFormats        = uproot_vaQueryImageFormats;
    vt->vaCreateImage              = uproot_vaCreateImage;
    vt->vaDeriveImage              = uproot_vaDeriveImage;
    vt->vaDestroyImage             = uproot_vaDestroyImage;
    vt->vaSetImagePalette          = uproot_vaSetImagePalette;
    vt->vaGetImage                 = uproot_vaGetImage;
    vt->vaPutImage                 = uproot_vaPutImage;
    vt->vaQuerySubpictureFormats   = (void *)uproot_vaQuerySubpictureFormats;
    vt->vaCreateSubpicture         = (void *)uproot_vaSubpicUnimpl;
    vt->vaDestroySubpicture        = (void *)uproot_vaSubpicUnimpl;
    vt->vaSetSubpictureImage       = (void *)uproot_vaSubpicUnimpl;
    vt->vaSetSubpictureChromakey   = (void *)uproot_vaSubpicUnimpl;
    vt->vaSetSubpictureGlobalAlpha = (void *)uproot_vaSubpicUnimpl;
    vt->vaAssociateSubpicture      = (void *)uproot_vaSubpicUnimpl;
    vt->vaDeassociateSubpicture    = (void *)uproot_vaSubpicUnimpl;
    vt->vaQueryDisplayAttributes   = uproot_vaQueryDisplayAttributes;
    vt->vaGetDisplayAttributes     = uproot_vaGetDisplayAttributes;
    vt->vaSetDisplayAttributes     = uproot_vaSetDisplayAttributes;
    vt->vaBufferInfo               = uproot_vaBufferInfo;
    vt->vaCreateSurfaces2          = uproot_vaCreateSurfaces2;
    vt->vaQuerySurfaceAttributes   = uproot_vaQuerySurfaceAttributes;
    vt->vaCreateBuffer2            = uproot_vaCreateBuffer2;
    vt->vaExportSurfaceHandle      = uproot_vaExportSurfaceHandle;
    vt->vaSyncSurface2             = uproot_vaSyncSurface2;
    vt->vaSyncBuffer               = uproot_vaSyncBuffer;
    vt->vaMapBuffer2               = uproot_vaMapBuffer2;
    return VA_STATUS_SUCCESS;
}

/* Export across libva 1.0..1.24 so the exact same .so loads on Debian 11-14, Ubuntu 20-26, Alpine, Arch, Fedora! */
#define DEF_VA_INIT(maj, min) \
    VA_API_EXPORT VAStatus __vaDriverInit_##maj##_##min(VADriverContextP ctx) { return uproot_va_driver_init(ctx); }

DEF_VA_INIT(1, 0)  DEF_VA_INIT(1, 1)  DEF_VA_INIT(1, 2)  DEF_VA_INIT(1, 3)  DEF_VA_INIT(1, 4)
DEF_VA_INIT(1, 5)  DEF_VA_INIT(1, 6)  DEF_VA_INIT(1, 7)  DEF_VA_INIT(1, 8)  DEF_VA_INIT(1, 9)
DEF_VA_INIT(1, 10) DEF_VA_INIT(1, 11) DEF_VA_INIT(1, 12) DEF_VA_INIT(1, 13) DEF_VA_INIT(1, 14)
DEF_VA_INIT(1, 15) DEF_VA_INIT(1, 16) DEF_VA_INIT(1, 17) DEF_VA_INIT(1, 18) DEF_VA_INIT(1, 19)
DEF_VA_INIT(1, 20) DEF_VA_INIT(1, 21) DEF_VA_INIT(1, 22) DEF_VA_INIT(1, 23) DEF_VA_INIT(1, 24)
