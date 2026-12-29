/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
/*
 * Phase 8 — AMediaCodec Hardware Video Decode/Encode Shared Wire Protocol.
 * Pure freestanding <stdint.h> definitions shared between Host uproot-gpud
 * (Bionic libmediandk.so) and Guest libuproot_mediacodec.so / uproot_drv_video.so.
 *
 * Strictly isolated opcode range: 0x6000..0x60FF (reuses Tahap 1 1:1 memfd ring
 * + SCM_RIGHTS FD passing + dead-PID GC; 0 new daemons, 0 new sockets).
 */
#ifndef UPROOT_GPU_MC_PROTO_H
#define UPROOT_GPU_MC_PROTO_H

#include <stdint.h>

/* Opcode range 0x6000..0x60FF */
#define UGPU_OP_MC_BASE          0x6000U
#define UGPU_OP_MC_PROBE         0x6001U
#define UGPU_OP_MC_CREATE        0x6002U
#define UGPU_OP_MC_DESTROY       0x6003U
#define UGPU_OP_MC_FLUSH         0x6004U
#define UGPU_OP_MC_DECODE        0x6005U
#define UGPU_OP_MC_ENCODE        0x6006U
#define UGPU_OP_MC_POLL_OUT      0x6007U
#define UGPU_OP_MC_MAX           0x60FFU

/* Codec IDs */
#define UGPU_MC_CODEC_H264       1U  /* video/avc */
#define UGPU_MC_CODEC_HEVC       2U  /* video/hevc */
#define UGPU_MC_CODEC_VP9        3U  /* video/x-vnd.on2.vp9 */
#define UGPU_MC_CODEC_VP8        4U  /* video/x-vnd.on2.vp8 */
#define UGPU_MC_CODEC_AV1        5U  /* video/av01 */

/* Probe capability bitmasks */
#define UGPU_MC_CAP_H264         (1U << 0)
#define UGPU_MC_CAP_HEVC         (1U << 1)
#define UGPU_MC_CAP_VP9          (1U << 2)
#define UGPU_MC_CAP_VP8          (1U << 3)
#define UGPU_MC_CAP_AV1          (1U << 4)

/* Packet / Buffer flags (aligned with Android AMEDIACODEC_BUFFER_FLAG_*) */
#define UGPU_MC_FLAG_KEYFRAME    (1U << 0)
#define UGPU_MC_FLAG_CSD         (1U << 1) /* Codec Specific Data (SPS/PPS/VPS) */
#define UGPU_MC_FLAG_EOS         (1U << 2) /* End of stream */
#define UGPU_MC_FLAG_DRAIN       (1U << 3) /* Wait longer for decoded/encoded frame */

/* Session create flags */
#define UGPU_MC_CREATE_ENCODER   (1U << 0)
#define UGPU_MC_CREATE_LOW_LAT   (1U << 1)

/* Output pixel format normalized by host into shared memfd */
#define UGPU_MC_FMT_NV12         1U  /* Y plane (stride*h) + interleaved UV (stride*h/2) */

/* Probe reply */
typedef struct {
    uint32_t available;          /* 1 if libmediandk.so loaded on host */
    uint32_t dec_mask;           /* UGPU_MC_CAP_* available decoders */
    uint32_t enc_mask;           /* UGPU_MC_CAP_* available encoders */
    uint32_t max_width;          /* Advertised safe max width (e.g. 3840) */
    uint32_t max_height;         /* Advertised safe max height (e.g. 2160) */
    uint32_t reserved;
    char     dec_names[5][48];   /* H264, HEVC, VP9, VP8, AV1 decoder names */
    char     enc_names[5][48];   /* H264, HEVC, VP9, VP8, AV1 encoder names */
} ugpu_mc_probe_rep_t;

/* Create session request (optional trailing CSD bytes of length csd_size) */
typedef struct {
    uint32_t codec_id;           /* UGPU_MC_CODEC_* */
    uint32_t flags;              /* UGPU_MC_CREATE_* */
    uint32_t width;
    uint32_t height;
    uint32_t bitrate;            /* Encoder target bitrate (bps; 0 = auto) */
    uint32_t framerate;          /* Encoder fps (0 = 30) */
    uint32_t i_frame_interval;   /* Encoder keyframe interval in seconds (0 = 1) */
    uint32_t csd_size;           /* Optional trailing CSD bytes */
} ugpu_mc_create_req_t;

/* Create session reply + 2 SCM_RIGHTS memfds: fd[0]=in_memfd, fd[1]=out_memfd */
typedef struct {
    int32_t  status;             /* 0 = OK, negative errno */
    uint32_t session_id;
    uint32_t in_buf_size;        /* Shared input memfd size (bytes) */
    uint32_t out_buf_size;       /* Shared output memfd size (bytes) */
    uint32_t width;
    uint32_t height;
    uint32_t out_fmt;            /* UGPU_MC_FMT_NV12 */
    uint32_t reserved;
    char     codec_name[64];     /* Actual host AMediaCodec name */
} ugpu_mc_create_rep_t;

/* Submit packet for decode (guest wrote packet bytes into in_memfd[0..in_size]) */
typedef struct {
    uint32_t session_id;
    uint32_t in_size;
    uint32_t flags;              /* UGPU_MC_FLAG_* */
    uint32_t timeout_ms;         /* Max wait for output frame (0 = default 5ms) */
    int64_t  pts_us;
} ugpu_mc_decode_req_t;

/* Decode / Poll-out reply (decoded NV12 frame written to out_memfd[0..out_size]) */
typedef struct {
    int32_t  status;             /* 0 = OK, negative errno */
    uint32_t has_frame;          /* 1 if a decoded NV12 frame is ready in out_memfd */
    uint32_t width;              /* Cropped display width */
    uint32_t height;             /* Cropped display height */
    uint32_t stride;             /* Y & UV row stride in bytes (tight = width) */
    uint32_t uv_offset;          /* Byte offset of UV plane in out_memfd */
    uint32_t out_size;           /* Total bytes written to out_memfd */
    uint32_t flags;              /* UGPU_MC_FLAG_* (e.g. EOS) */
    int64_t  pts_us;
    uint32_t host_color_fmt;     /* Original host AMediaCodec color-format */
    uint32_t reserved;
} ugpu_mc_decode_rep_t;

/* Submit raw NV12 frame for encode (guest wrote NV12 into in_memfd) */
typedef struct {
    uint32_t session_id;
    uint32_t width;
    uint32_t height;
    uint32_t stride;             /* Y & UV row stride in in_memfd */
    uint32_t uv_offset;          /* Byte offset of UV plane in in_memfd */
    uint32_t flags;              /* UGPU_MC_FLAG_* (KEYFRAME, EOS, DRAIN) */
    uint32_t timeout_ms;
    uint32_t reserved;
    int64_t  pts_us;
} ugpu_mc_encode_req_t;

/* Encode / Poll-out reply (coded Annex-B / VPx packet written to out_memfd[0..out_size]) */
typedef struct {
    int32_t  status;             /* 0 = OK, negative errno */
    uint32_t has_packet;         /* 1 if an encoded packet is ready in out_memfd */
    uint32_t out_size;           /* Encoded packet byte length in out_memfd */
    uint32_t flags;              /* UGPU_MC_FLAG_CSD | KEYFRAME | EOS */
    int64_t  pts_us;
} ugpu_mc_encode_rep_t;

/* Poll-out request (for both decoder & encoder) */
typedef struct {
    uint32_t session_id;
    uint32_t timeout_ms;
} ugpu_mc_poll_req_t;

#endif /* UPROOT_GPU_MC_PROTO_H */
