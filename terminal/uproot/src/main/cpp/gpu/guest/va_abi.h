/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
/*
 * Clean-room VA-API 1.0–1.22 binary ABI definitions matching Intel libva (MIT License),
 * verified empirically against libva.so.2 2.22.0 on LP64 aarch64/x86_64
 * (0 build-time libva-dev header dependency; loaded dynamically by guest libva.so.2).
 */
#ifndef UPROOT_GPU_VA_ABI_H
#define UPROOT_GPU_VA_ABI_H

#include <stddef.h>
#include <stdint.h>

typedef int      VAStatus;
typedef uint32_t VAGenericID;
typedef VAGenericID VAConfigID;
typedef VAGenericID VAContextID;
typedef VAGenericID VASurfaceID;
typedef VAGenericID VABufferID;
typedef VAGenericID VAImageID;
typedef VAGenericID VASubpictureID;
typedef uint32_t VABufferType;
typedef int      VAProfile;
typedef int      VAEntrypoint;
typedef int      VAConfigAttribType;
typedef int      VASurfaceStatus;
typedef int      VASurfaceAttribType;
typedef int      VADisplayAttribType;

#define VA_INVALID_ID                 0xffffffffU
#define VA_INVALID_SURFACE            VA_INVALID_ID

/* VAStatus codes */
#define VA_STATUS_SUCCESS                       0x00000000
#define VA_STATUS_ERROR_OPERATION_FAILED        0x00000001
#define VA_STATUS_ERROR_ALLOCATION_FAILED       0x00000002
#define VA_STATUS_ERROR_INVALID_DISPLAY         0x00000003
#define VA_STATUS_ERROR_INVALID_CONFIG          0x00000004
#define VA_STATUS_ERROR_INVALID_CONTEXT         0x00000005
#define VA_STATUS_ERROR_INVALID_SURFACE         0x00000006
#define VA_STATUS_ERROR_INVALID_BUFFER          0x00000007
#define VA_STATUS_ERROR_INVALID_IMAGE           0x00000008
#define VA_STATUS_ERROR_INVALID_SUBPICTURE      0x00000009
#define VA_STATUS_ERROR_ATTR_NOT_SUPPORTED      0x0000000a
#define VA_STATUS_ERROR_MAX_NUM_EXCEEDED        0x0000000b
#define VA_STATUS_ERROR_UNSUPPORTED_PROFILE     0x0000000c
#define VA_STATUS_ERROR_UNSUPPORTED_ENTRYPOINT  0x0000000d
#define VA_STATUS_ERROR_UNSUPPORTED_RT_FORMAT   0x0000000e
#define VA_STATUS_ERROR_UNSUPPORTED_BUFFERTYPE  0x0000000f
#define VA_STATUS_ERROR_SURFACE_BUSY            0x00000010
#define VA_STATUS_ERROR_FLAG_NOT_SUPPORTED      0x00000011
#define VA_STATUS_ERROR_INVALID_PARAMETER       0x00000012
#define VA_STATUS_ERROR_RESOLUTION_NOT_SUPPORTED 0x00000013
#define VA_STATUS_ERROR_UNIMPLEMENTED           0x00000014
#define VA_STATUS_ERROR_SURFACE_IN_DISPLAYING   0x00000015
#define VA_STATUS_ERROR_INVALID_IMAGE_FORMAT    0x00000016
#define VA_STATUS_ERROR_UNSUPPORTED_MEMORY_TYPE 0x00000023

/* Profiles */
#define VAProfileNone                   (-1)
#define VAProfileH264Baseline           5
#define VAProfileH264Main               6
#define VAProfileH264High               7
#define VAProfileH264ConstrainedBaseline 13
#define VAProfileVP8Version0_3          14
#define VAProfileHEVCMain               17
#define VAProfileVP9Profile0            19
#define VAProfileAV1Profile0            32

/* Entrypoints */
#define VAEntrypointVLD                 1
#define VAEntrypointEncSlice            6
#define VAEntrypointEncSliceLP          8
#define VAEntrypointVideoProc           10

/* RT formats & FourCC */
#define VA_RT_FORMAT_YUV420             0x00000001U
#define VA_FOURCC(a,b,c,d) ((uint32_t)(a) | ((uint32_t)(b)<<8) | ((uint32_t)(c)<<16) | ((uint32_t)(d)<<24))
#define VA_FOURCC_NV12                  VA_FOURCC('N','V','1','2')
#define VA_FOURCC_I420                  VA_FOURCC('I','4','2','0')
#define VA_LSB_FIRST                    1

/* Config attributes */
#define VAConfigAttribRTFormat              0
#define VAConfigAttribRateControl           5
#define VAConfigAttribEncPackedHeaders      10
#define VAConfigAttribEncMaxRefFrames       13
#define VAConfigAttribEncMaxSlices          14
#define VAConfigAttribEncSliceStructure     15
#define VAConfigAttribMaxPictureWidth       34
#define VAConfigAttribMaxPictureHeight      35
#define VA_ATTRIB_NOT_SUPPORTED             0x80000000U
#define VA_RC_NONE                          0x00000001U
#define VA_RC_CBR                           0x00000002U
#define VA_RC_VBR                           0x00000004U
#define VA_RC_CQP                           0x00000010U
#define VA_ENC_PACKED_HEADER_NONE           0x00000000U
#define VA_ENC_PACKED_HEADER_SEQUENCE       0x00000001U
#define VA_ENC_PACKED_HEADER_PICTURE        0x00000002U
#define VA_ENC_SLICE_STRUCTURE_ARBITRARY_ROWS 0x00000002U

/* Buffer types */
#define VAPictureParameterBufferType        0
#define VAIQMatrixBufferType                1
#define VASliceParameterBufferType          4
#define VASliceDataBufferType               5
#define VAImageBufferType                   7
#define VAEncCodedBufferType                21
#define VAEncSequenceParameterBufferType    22
#define VAEncPictureParameterBufferType     23
#define VAEncSliceParameterBufferType       24
#define VAEncPackedHeaderParameterBufferType 25
#define VAEncPackedHeaderDataBufferType     26
#define VAEncMiscParameterBufferType        27

/* Surface status & attributes */
#define VASurfaceRendering                  1
#define VASurfaceReady                      4
#define VASurfaceAttribNone                 0
#define VASurfaceAttribPixelFormat          1
#define VASurfaceAttribMinWidth             2
#define VASurfaceAttribMaxWidth             3
#define VASurfaceAttribMinHeight            4
#define VASurfaceAttribMaxHeight            5
#define VASurfaceAttribMemoryType           6
#define VASurfaceAttribUsageHint            9
#define VA_SURFACE_ATTRIB_READABLE          0x00000001U
#define VA_SURFACE_ATTRIB_WRITABLE          0x00000002U
#define VA_SURFACE_ATTRIB_MEM_TYPE_VA       0x00000001U
#define VA_SURFACE_ATTRIB_MEM_TYPE_DRM_PRIME   0x20000000U
#define VA_SURFACE_ATTRIB_MEM_TYPE_DRM_PRIME_2 0x40000000U
#define VAGenericValueTypeInteger           1

/* Picture flags */
#define VA_PICTURE_H264_INVALID                     0x00000001U
#define VA_PICTURE_H264_TOP_FIELD                   0x00000002U
#define VA_PICTURE_H264_BOTTOM_FIELD                0x00000004U
#define VA_PICTURE_H264_SHORT_TERM_REFERENCE        0x00000008U
#define VA_PICTURE_H264_LONG_TERM_REFERENCE         0x00000010U
#define VA_PICTURE_HEVC_INVALID                     0x00000001U

/* Coded buffer status flags */
#define VA_CODED_BUF_STATUS_PICTURE_AVE_QP_MASK     0x000000ffU

typedef struct {
    VAConfigAttribType type;
    uint32_t           value;
} VAConfigAttrib;

typedef struct {
    int type;
    union {
        int32_t  i;
        float    f;
        void    *p;
        void   (*fn)(void);
    } value;
} VAGenericValue;

typedef struct {
    VASurfaceAttribType type;
    uint32_t            flags;
    VAGenericValue      value;
} VASurfaceAttrib;

typedef struct {
    uint32_t fourcc;
    uint32_t byte_order;
    uint32_t bits_per_pixel;
    uint32_t depth;
    uint32_t red_mask;
    uint32_t green_mask;
    uint32_t blue_mask;
    uint32_t alpha_mask;
    uint32_t va_reserved[4];
} VAImageFormat;

typedef struct {
    VAImageID     image_id;
    VAImageFormat format;
    VABufferID    buf;
    uint16_t      width;
    uint16_t      height;
    uint32_t      data_size;
    uint32_t      num_planes;
    uint32_t      pitches[3];
    uint32_t      offsets[3];
    int32_t       num_palette_entries;
    int32_t       entry_bytes;
    int8_t        component_order[4];
    uint32_t      va_reserved[4];
} VAImage;

typedef struct {
    VADisplayAttribType type;
    int32_t             min_value;
    int32_t             max_value;
    int32_t             value;
    uint32_t            flags;
    uint32_t            va_reserved[4];
} VADisplayAttribute;

typedef struct _VACodedBufferSegment {
    uint32_t                      size;
    uint32_t                      bit_offset;
    uint32_t                      status;
    uint32_t                      reserved;
    void                         *buf;
    void                         *next;
    uint32_t                      va_reserved[4];
} VACodedBufferSegment;

typedef struct {
    uint32_t fourcc;
    uint32_t width;
    uint32_t height;
    uint32_t num_objects;
    struct {
        int      fd;
        uint32_t size;
        uint64_t drm_format_modifier;
    } objects[4];
    uint32_t num_layers;
    struct {
        uint32_t drm_format;
        uint32_t num_planes;
        uint32_t object_index[4];
        uint32_t offset[4];
        uint32_t pitch[4];
    } layers[4];
} VADRMPRIMESurfaceDescriptor;

/* ---- H.264 Decode Parameter Structs (ABI-frozen since libva 1.0) ---- */
typedef struct {
    VASurfaceID picture_id;
    uint32_t    frame_idx;
    uint32_t    flags;
    int32_t     TopFieldOrderCnt;
    int32_t     BottomFieldOrderCnt;
    uint32_t    va_reserved[4];
} VAPictureH264;

typedef struct {
    VAPictureH264 CurrPic;
    VAPictureH264 ReferenceFrames[16];
    uint16_t      picture_width_in_mbs_minus1;
    uint16_t      picture_height_in_mbs_minus1;
    uint8_t       bit_depth_luma_minus8;
    uint8_t       bit_depth_chroma_minus8;
    uint8_t       num_ref_frames;
    union {
        struct {
            uint32_t chroma_format_idc                    : 2;
            uint32_t residual_colour_transform_flag       : 1;
            uint32_t gaps_in_frame_num_value_allowed_flag : 1;
            uint32_t frame_mbs_only_flag                  : 1;
            uint32_t mb_adaptive_frame_field_flag         : 1;
            uint32_t direct_8x8_inference_flag            : 1;
            uint32_t MinLumaBiPredSize8x8                 : 1;
            uint32_t log2_max_frame_num_minus4            : 4;
            uint32_t pic_order_cnt_type                   : 2;
            uint32_t log2_max_pic_order_cnt_lsb_minus4    : 4;
            uint32_t delta_pic_order_always_zero_flag     : 1;
        } bits;
        uint32_t value;
    } seq_fields;
    uint8_t       num_slice_groups_minus1;
    uint8_t       slice_group_map_type;
    uint16_t      slice_group_change_rate_minus1;
    int8_t        pic_init_qp_minus26;
    int8_t        pic_init_qs_minus26;
    int8_t        chroma_qp_index_offset;
    int8_t        second_chroma_qp_index_offset;
    union {
        struct {
            uint32_t entropy_coding_mode_flag               : 1;
            uint32_t weighted_pred_flag                     : 1;
            uint32_t weighted_bipred_idc                    : 2;
            uint32_t transform_8x8_mode_flag                : 1;
            uint32_t field_pic_flag                         : 1;
            uint32_t constrained_intra_pred_flag            : 1;
            uint32_t pic_order_present_flag                 : 1;
            uint32_t deblocking_filter_control_present_flag : 1;
            uint32_t redundant_pic_cnt_present_flag         : 1;
            uint32_t reference_pic_flag                     : 1;
        } bits;
        uint32_t value;
    } pic_fields;
    uint16_t      frame_num;
    uint32_t      va_reserved[8];
} VAPictureParameterBufferH264;

typedef struct {
    uint8_t  ScalingList4x4[6][16];
    uint8_t  ScalingList8x8[2][64];
    uint32_t va_reserved[4];
} VAIQMatrixBufferH264;

typedef struct {
    uint32_t      slice_data_size;
    uint32_t      slice_data_offset;
    uint32_t      slice_data_flag;
    uint16_t      slice_data_bit_offset;
    uint16_t      first_mb_in_slice;
    uint8_t       slice_type;
    uint8_t       direct_spatial_mv_pred_flag;
    uint8_t       num_ref_idx_l0_active_minus1;
    uint8_t       num_ref_idx_l1_active_minus1;
    uint8_t       cabac_init_idc;
    int8_t        slice_qp_delta;
    uint8_t       disable_deblocking_filter_idc;
    int8_t        slice_alpha_c0_offset_div2;
    int8_t        slice_beta_offset_div2;
    VAPictureH264 RefPicList0[32];
    VAPictureH264 RefPicList1[32];
    uint8_t       luma_log2_weight_denom;
    uint8_t       chroma_log2_weight_denom;
    uint8_t       luma_weight_l0_flag;
    int16_t       luma_weight_l0[32];
    int16_t       luma_offset_l0[32];
    uint8_t       chroma_weight_l0_flag;
    int16_t       chroma_weight_l0[32][2];
    int16_t       chroma_offset_l0[32][2];
    uint8_t       luma_weight_l1_flag;
    int16_t       luma_weight_l1[32];
    int16_t       luma_offset_l1[32];
    uint8_t       chroma_weight_l1_flag;
    int16_t       chroma_weight_l1[32][2];
    int16_t       chroma_offset_l1[32][2];
    uint32_t      va_reserved[4];
} VASliceParameterBufferH264;

/* ---- H.264 / HEVC Encode Parameter Prefix Structs ---- */
typedef struct {
    uint32_t seq_parameter_set_id;
    uint8_t  level_idc;
    uint32_t intra_period;
    uint32_t intra_idr_period;
    uint32_t ip_period;
    uint32_t bits_per_second;
    uint32_t max_num_ref_frames;
    uint16_t picture_width_in_mbs;
    uint16_t picture_height_in_mbs;
} VAEncSequenceParameterBufferH264_Prefix;

typedef struct {
    VAPictureH264 CurrPic;
    VAPictureH264 ReferenceFrames[16];
    VABufferID    coded_buf;
    uint8_t       pic_parameter_set_id;
    uint8_t       seq_parameter_set_id;
    uint8_t       last_picture;
    uint16_t      frame_num;
    uint8_t       pic_init_qp;
    uint8_t       num_ref_idx_l0_active_minus1;
    uint8_t       num_ref_idx_l1_active_minus1;
    int8_t        chroma_qp_index_offset;
    int8_t        second_chroma_qp_index_offset;
    union {
        struct {
            uint32_t idr_pic_flag : 1;
            uint32_t reference_pic_flag : 2;
        } bits;
        uint32_t value;
    } pic_fields;
} VAEncPictureParameterBufferH264_Prefix;

typedef struct {
    uint8_t  general_profile_idc;
    uint8_t  general_level_idc;
    uint8_t  general_tier_flag;
    uint32_t intra_period;
    uint32_t intra_idr_period;
    uint32_t ip_period;
    uint32_t bits_per_second;
    uint16_t pic_width_in_luma_samples;
    uint16_t pic_height_in_luma_samples;
} VAEncSequenceParameterBufferHEVC_Prefix;

typedef struct {
    VASurfaceID picture_id;
    int32_t     pic_order_cnt;
    uint32_t    flags;
    uint32_t    va_reserved[4];
} VAPictureHEVC;

typedef struct {
    VAPictureHEVC decoded_curr_pic;
    VAPictureHEVC reference_frames[15];
    VABufferID    coded_buf;
    uint32_t      collocated_ref_pic_index;
    uint8_t       last_picture;
    uint8_t       pic_init_qp;
    int8_t        diff_cu_qp_delta_depth;
    int8_t        pps_cb_qp_offset;
    int8_t        pps_cr_qp_offset;
    uint8_t       num_tile_columns_minus1;
    uint8_t       num_tile_rows_minus1;
    uint8_t       column_width_minus1[19];
    uint8_t       row_height_minus1[21];
    uint8_t       log2_parallel_merge_level_minus2;
    uint8_t       ctu_max_bitsize_allowed;
    uint8_t       num_ref_idx_l0_default_active_minus1;
    uint8_t       num_ref_idx_l1_default_active_minus1;
    uint8_t       slice_pic_parameter_set_id;
    uint8_t       nal_unit_type;
    union {
        struct {
            uint32_t coding_type : 2; /* 1=I, 2=P, 3=B */
        } bits;
        uint32_t value;
    } pic_fields;
} VAEncPictureParameterBufferHEVC_Prefix;

/* ---- Generic Slice Param Prefix (H.264 / HEVC / VP9 / VP8 all share slice_data_size, slice_data_offset, slice_data_flag!) ---- */
typedef struct {
    uint32_t slice_data_size;
    uint32_t slice_data_offset;
    uint32_t slice_data_flag;
} VASliceParameterBufferBase;

/* ---- VP8 Decode Parameter Prefix Structs (ABI-frozen since libva 1.2 va_dec_vp8.h) ---- */
typedef struct {
    uint32_t    frame_width;
    uint32_t    frame_height;
    VASurfaceID last_ref_frame;
    VASurfaceID golden_ref_frame;
    VASurfaceID alt_ref_frame;
    VASurfaceID out_of_loop_frame;
    union {
        struct {
            uint32_t key_frame                  : 1; /* 0 = keyframe, 1 = interframe */
            uint32_t version                    : 3;
            uint32_t segmentation_enabled       : 1;
            uint32_t update_mb_segmentation_map : 1;
            uint32_t update_segment_feature_data: 1;
            uint32_t filter_type                : 1;
            uint32_t sharpness_level            : 3;
            uint32_t loop_filter_adj_enable     : 1;
            uint32_t mode_ref_lf_delta_update   : 1;
            uint32_t sign_bias_golden           : 1;
            uint32_t sign_bias_alternate        : 1;
            uint32_t mb_no_coeff_skip           : 1;
            uint32_t loop_filter_disable        : 1;
        } bits;
        uint32_t value;
    } pic_fields;
} VAPictureParameterBufferVP8_Prefix;

typedef struct {
    uint32_t slice_data_size;
    uint32_t slice_data_offset;
    uint32_t slice_data_flag;
    uint32_t macroblock_offset;
    uint8_t  num_of_partitions;
    uint32_t partition_size[9];
} VASliceParameterBufferVP8_Prefix;

/* ---- VADriverVTable & VADriverContext (60-slot vtable verified against libva.so.2 2.22.0) ---- */
typedef struct VADriverContext *VADriverContextP;

struct VADriverVTable {
    /* 0x000 (0)  */ VAStatus (*vaTerminate)(VADriverContextP ctx);
    /* 0x008 (1)  */ VAStatus (*vaQueryConfigProfiles)(VADriverContextP ctx, VAProfile *profile_list, int *num_profiles);
    /* 0x010 (2)  */ VAStatus (*vaQueryConfigEntrypoints)(VADriverContextP ctx, VAProfile profile, VAEntrypoint *entrypoint_list, int *num_entrypoints);
    /* 0x018 (3)  */ VAStatus (*vaGetConfigAttributes)(VADriverContextP ctx, VAProfile profile, VAEntrypoint entrypoint, VAConfigAttrib *attrib_list, int num_attribs);
    /* 0x020 (4)  */ VAStatus (*vaCreateConfig)(VADriverContextP ctx, VAProfile profile, VAEntrypoint entrypoint, VAConfigAttrib *attrib_list, int num_attribs, VAConfigID *config_id);
    /* 0x028 (5)  */ VAStatus (*vaDestroyConfig)(VADriverContextP ctx, VAConfigID config_id);
    /* 0x030 (6)  */ VAStatus (*vaQueryConfigAttributes)(VADriverContextP ctx, VAConfigID config_id, VAProfile *profile, VAEntrypoint *entrypoint, VAConfigAttrib *attrib_list, int *num_attribs);
    /* 0x038 (7)  */ VAStatus (*vaCreateSurfaces)(VADriverContextP ctx, int width, int height, int format, int num_surfaces, VASurfaceID *surfaces);
    /* 0x040 (8)  */ VAStatus (*vaDestroySurfaces)(VADriverContextP ctx, VASurfaceID *surface_list, int num_surfaces);
    /* 0x048 (9)  */ VAStatus (*vaCreateContext)(VADriverContextP ctx, VAConfigID config_id, int picture_width, int picture_height, int flag, VASurfaceID *render_targets, int num_render_targets, VAContextID *context);
    /* 0x050 (10) */ VAStatus (*vaDestroyContext)(VADriverContextP ctx, VAContextID context);
    /* 0x058 (11) */ VAStatus (*vaCreateBuffer)(VADriverContextP ctx, VAContextID context, VABufferType type, unsigned int size, unsigned int num_elements, void *data, VABufferID *buf_id);
    /* 0x060 (12) */ VAStatus (*vaBufferSetNumElements)(VADriverContextP ctx, VABufferID buf_id, unsigned int num_elements);
    /* 0x068 (13) */ VAStatus (*vaMapBuffer)(VADriverContextP ctx, VABufferID buf_id, void **pbuf);
    /* 0x070 (14) */ VAStatus (*vaUnmapBuffer)(VADriverContextP ctx, VABufferID buf_id);
    /* 0x078 (15) */ VAStatus (*vaDestroyBuffer)(VADriverContextP ctx, VABufferID buffer_id);
    /* 0x080 (16) */ VAStatus (*vaBeginPicture)(VADriverContextP ctx, VAContextID context, VASurfaceID render_target);
    /* 0x088 (17) */ VAStatus (*vaRenderPicture)(VADriverContextP ctx, VAContextID context, VABufferID *buffers, int num_buffers);
    /* 0x090 (18) */ VAStatus (*vaEndPicture)(VADriverContextP ctx, VAContextID context);
    /* 0x098 (19) */ VAStatus (*vaSyncSurface)(VADriverContextP ctx, VASurfaceID render_target);
    /* 0x0a0 (20) */ VAStatus (*vaQuerySurfaceStatus)(VADriverContextP ctx, VASurfaceID render_target, VASurfaceStatus *status);
    /* 0x0a8 (21) */ VAStatus (*vaQuerySurfaceError)(VADriverContextP ctx, VASurfaceID render_target, VAStatus error_status, void **error_info);
    /* 0x0b0 (22) */ VAStatus (*vaPutSurface)(VADriverContextP ctx, VASurfaceID surface, void *draw, short srcx, short srcy, unsigned short srcw, unsigned short srch, short destx, short desty, unsigned short destw, unsigned short desth, void *cliprects, unsigned int number_cliprects, unsigned int flags);
    /* 0x0b8 (23) */ VAStatus (*vaQueryImageFormats)(VADriverContextP ctx, VAImageFormat *format_list, int *num_formats);
    /* 0x0c0 (24) */ VAStatus (*vaCreateImage)(VADriverContextP ctx, VAImageFormat *format, int width, int height, VAImage *image);
    /* 0x0c8 (25) */ VAStatus (*vaDeriveImage)(VADriverContextP ctx, VASurfaceID surface, VAImage *image);
    /* 0x0d0 (26) */ VAStatus (*vaDestroyImage)(VADriverContextP ctx, VAImageID image);
    /* 0x0d8 (27) */ VAStatus (*vaSetImagePalette)(VADriverContextP ctx, VAImageID image, unsigned char *palette);
    /* 0x0e0 (28) */ VAStatus (*vaGetImage)(VADriverContextP ctx, VASurfaceID surface, int x, int y, unsigned int width, unsigned int height, VAImageID image);
    /* 0x0e8 (29) */ VAStatus (*vaPutImage)(VADriverContextP ctx, VASurfaceID surface, VAImageID image, int src_x, int src_y, unsigned int src_width, unsigned int src_height, int dest_x, int dest_y, unsigned int dest_width, unsigned int dest_height);
    /* 0x0f0 (30) */ void *vaQuerySubpictureFormats;
    /* 0x0f8 (31) */ void *vaCreateSubpicture;
    /* 0x100 (32) */ void *vaDestroySubpicture;
    /* 0x108 (33) */ void *vaSetSubpictureImage;
    /* 0x110 (34) */ void *vaSetSubpictureChromakey;
    /* 0x118 (35) */ void *vaSetSubpictureGlobalAlpha;
    /* 0x120 (36) */ void *vaAssociateSubpicture;
    /* 0x128 (37) */ void *vaDeassociateSubpicture;
    /* 0x130 (38) */ VAStatus (*vaQueryDisplayAttributes)(VADriverContextP ctx, VADisplayAttribute *attr_list, int *num_attributes);
    /* 0x138 (39) */ VAStatus (*vaGetDisplayAttributes)(VADriverContextP ctx, VADisplayAttribute *attr_list, int num_attributes);
    /* 0x140 (40) */ VAStatus (*vaSetDisplayAttributes)(VADriverContextP ctx, VADisplayAttribute *attr_list, int num_attributes);
    /* 0x148 (41) */ VAStatus (*vaBufferInfo)(VADriverContextP ctx, VABufferID buf_id, VABufferType *type, unsigned int *size, unsigned int *num_elements);
    /* 0x150 (42) */ void *vaLockSurface;
    /* 0x158 (43) */ void *vaUnlockSurface;
    /* 0x160 (44) */ void *vaGetSurfaceAttributes;
    /* 0x168 (45) */ VAStatus (*vaCreateSurfaces2)(VADriverContextP ctx, unsigned int format, unsigned int width, unsigned int height, VASurfaceID *surfaces, unsigned int num_surfaces, VASurfaceAttrib *attrib_list, unsigned int num_attribs);
    /* 0x170 (46) */ VAStatus (*vaQuerySurfaceAttributes)(VADriverContextP ctx, VAConfigID config, VASurfaceAttrib *attrib_list, unsigned int *num_attribs);
    /* 0x178 (47) */ void *vaAcquireBufferHandle;
    /* 0x180 (48) */ void *vaReleaseBufferHandle;
    /* 0x188 (49) */ void *vaCreateMFContext;
    /* 0x190 (50) */ void *vaMFAddContext;
    /* 0x198 (51) */ void *vaMFReleaseContext;
    /* 0x1a0 (52) */ void *vaMFSubmit;
    /* 0x1a8 (53) */ VAStatus (*vaCreateBuffer2)(VADriverContextP ctx, VAContextID context, VABufferType type, unsigned int width, unsigned int height, unsigned int *unit_size, unsigned int *pitch, VABufferID *buf_id);
    /* 0x1b0 (54) */ void *vaQueryProcessingRate;
    /* 0x1b8 (55) */ VAStatus (*vaExportSurfaceHandle)(VADriverContextP ctx, VASurfaceID surface_id, uint32_t mem_type, uint32_t flags, void *descriptor);
    /* 0x1c0 (56) */ VAStatus (*vaSyncSurface2)(VADriverContextP ctx, VASurfaceID surface, uint64_t timeout_ns);
    /* 0x1c8 (57) */ VAStatus (*vaSyncBuffer)(VADriverContextP ctx, VABufferID buf_id, uint64_t timeout_ns);
    /* 0x1d0 (58) */ void *vaCopy;
    /* 0x1d8 (59) */ VAStatus (*vaMapBuffer2)(VADriverContextP ctx, VABufferID buf_id, void **pbuf, uint32_t flags);
};

struct VADriverContext {
    /* 0x00 */ void                  *pDriverData;
    /* 0x08 */ struct VADriverVTable *vtable;
    /* 0x10 */ void                  *vtable_glx;
    /* 0x18 */ void                  *vtable_egl;
    /* 0x20 */ void                  *vtable_tpi;
    /* 0x28 */ void                  *native_dpy;
    /* 0x30 */ int                    x11_screen;
    /* 0x34 */ int                    version_major;
    /* 0x38 */ int                    version_minor;
    /* 0x3c */ int                    max_profiles;
    /* 0x40 */ int                    max_entrypoints;
    /* 0x44 */ int                    max_attributes;
    /* 0x48 */ int                    max_image_formats;
    /* 0x4c */ int                    max_subpic_formats;
    /* 0x50 */ int                    max_display_attributes;
    /* 0x58 */ const char            *str_vendor;
    /* 0x60 */ void                  *handle;
    /* 0x68 */ void                  *drm_state;
    /* 0x70 */ void                  *glx;
    /* 0x78 */ int                    display_type;
    /* 0x80 */ void                  *vtable_wayland;
    /* 0x88 */ void                  *vtable_vpp;
};

#if defined(__LP64__)
_Static_assert(offsetof(struct VADriverContext, vtable) == 0x08, "VADriverContext.vtable ABI mismatch");
_Static_assert(offsetof(struct VADriverContext, max_profiles) == 0x3c, "VADriverContext.max_profiles ABI mismatch");
_Static_assert(offsetof(struct VADriverContext, str_vendor) == 0x58, "VADriverContext.str_vendor ABI mismatch");
_Static_assert(offsetof(struct VADriverContext, vtable_vpp) == 0x88, "VADriverContext.vtable_vpp ABI mismatch");
_Static_assert(offsetof(struct VADriverVTable, vaQueryConfigProfiles) == 0x008, "vtable slot 1 mismatch");
_Static_assert(offsetof(struct VADriverVTable, vaCreateSurfaces2) == 0x168, "vtable slot 45 mismatch");
_Static_assert(offsetof(struct VADriverVTable, vaExportSurfaceHandle) == 0x1b8, "vtable slot 55 mismatch");
_Static_assert(offsetof(struct VADriverVTable, vaMapBuffer2) == 0x1d8, "vtable slot 59 mismatch");
#endif

#endif /* UPROOT_GPU_VA_ABI_H */
