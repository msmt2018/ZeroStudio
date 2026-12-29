/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
/*
 * Public Guest C API for uProot AMediaCodec Hardware Video Decode/Encode.
 * Communicates with host uproot-gpud via 1:1 lock-free memfd ringbuffer +
 * zero-copy shared memfd buffers (works under both --gpu and --gpu=drm).
 *
 * Discovery: load via dlopen("libuproot_mediacodec.so", RTLD_NOW) or open
 * /usr/lib/libuproot_mediacodec.so (and /usr/lib/<multiarch>/libuproot_mediacodec.so).
 * Note: /usr/lib/.uproot is intentionally absent in --gpu=drm mode so stock Mesa
 * VirGL/Venus never loads sidecar EGL/Vulkan ICDs.
 */
#ifndef UPROOT_GUEST_MEDIACODEC_H
#define UPROOT_GUEST_MEDIACODEC_H

#include <stddef.h>
#include <stdint.h>
#include "../common/mc_proto.h"

#ifdef __cplusplus
extern "C" {
#endif

typedef struct umc_session umc_session_t;

/* Query host AMediaCodec hardware capabilities (0 on success, negative errno on error). */
int umc_probe(ugpu_mc_probe_rep_t *out);

/* Open a hardware decoder (is_encoder=0) or encoder (is_encoder=1).
 * Optional csd/csd_size supplies initial SPS/PPS/VPS for decoders. */
umc_session_t *umc_open(uint32_t codec_id, int is_encoder, uint32_t width, uint32_t height,
                        uint32_t bitrate, uint32_t framerate, uint32_t i_frame_interval,
                        const void *csd, size_t csd_size);

/* Close session and release host AMediaCodec + shared memfds. */
void umc_close(umc_session_t *s);

/* Flush queued buffers (e.g. on video seek). */
int umc_flush(umc_session_t *s);

/* Direct zero-copy access to session shared memfds & metadata. */
void       *umc_in_buf(umc_session_t *s, size_t *out_cap);
const void *umc_out_buf(umc_session_t *s, size_t *out_cap);
int         umc_out_fd(umc_session_t *s);
const char *umc_codec_name(umc_session_t *s);

/* Decode one compressed packet (copies pkt if pkt != NULL, or reads directly from umc_in_buf if pkt == NULL).
 * Decoded NV12 frame is placed in umc_out_buf(s) when out_rep->has_frame == 1. */
int umc_decode(umc_session_t *s, const void *pkt, size_t pkt_size,
               int64_t pts_us, uint32_t flags, uint32_t timeout_ms,
               ugpu_mc_decode_rep_t *out_rep);

/* Poll for a delayed/reordered decoded NV12 frame without queueing new input. */
int umc_poll_decode(umc_session_t *s, uint32_t timeout_ms, ugpu_mc_decode_rep_t *out_rep);

/* Encode one raw NV12 frame (copies y_plane/uv_plane if non-NULL, or reads directly from umc_in_buf if y_plane == NULL).
 * Encoded packet is placed in umc_out_buf(s) when out_rep->has_packet == 1. */
int umc_encode(umc_session_t *s, const void *y_plane, const void *uv_plane,
               uint32_t width, uint32_t height, uint32_t stride,
               int64_t pts_us, uint32_t flags, uint32_t timeout_ms,
               ugpu_mc_encode_rep_t *out_rep);

/* Poll for a delayed encoded bitstream packet without queueing new input. */
int umc_poll_encode(umc_session_t *s, uint32_t timeout_ms, ugpu_mc_encode_rep_t *out_rep);

#ifdef __cplusplus
}
#endif

#endif /* UPROOT_GUEST_MEDIACODEC_H */
