/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
/*
 * Phase 8 — Host Bionic AMediaCodec Hardware Video Engine (uproot-gpud).
 *
 * Design principles:
 *   - 100% lazy dlopen("/system/lib64/libmediandk.so") — 0 mandatory build/runtime deps
 *     (works across Android 6-16 API 23-36 AND degrades cleanly on Desktop Linux).
 *   - Pure Runtime Capability Probing (0 device/SoC/vendor hardcodes).
 *   - Zero-copy shared memfd buffers (SCM_RIGHTS 1x on session create).
 *   - Dynamic format/stride/slice-height/crop normalization to linear NV12 across
 *     NV12 (21), I420 (19), NV21 (39/17), and vendor semi-planar variants.
 *   - Automatic dead-PID reclamation (0 leaked codec instances or FDs on SIGKILL).
 */
#define _GNU_SOURCE
#include "mc_host.h"

#include <dlfcn.h>
#include <errno.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

typedef struct AMediaCodec  AMediaCodec;
typedef struct AMediaFormat AMediaFormat;

typedef struct {
    int32_t  offset;
    int32_t  size;
    int64_t  presentationTimeUs;
    uint32_t flags;
} mc_buf_info_t;

/* Android NDK MediaCodec constants */
#define MC_INFO_TRY_AGAIN_LATER         (-1)
#define MC_INFO_OUTPUT_FORMAT_CHANGED   (-2)
#define MC_INFO_OUTPUT_BUFFERS_CHANGED  (-3)
#define MC_FLAG_KEY_FRAME               1U
#define MC_FLAG_CODEC_CONFIG            2U
#define MC_FLAG_END_OF_STREAM           4U
#define MC_CONFIGURE_ENCODE             1U
#define MC_CF_YUV420_PLANAR             19          /* I420 */
#define MC_CF_YUV420_SEMIPLANAR         21          /* NV12 */
#define MC_CF_YUV420_PACKED_SEMIPLANAR  39          /* NV21 / packed SP */
#define MC_CF_NV21                      17
#define MC_CF_YUV420_FLEXIBLE           0x7F420888

#define MC_MAX_SESSIONS                 32

static struct {
    int   loaded;
    int   available;
    void *lib;

    AMediaCodec *(*createDecoderByType)(const char *mime);
    AMediaCodec *(*createEncoderByType)(const char *mime);
    int          (*del)(AMediaCodec *);
    int          (*getName)(AMediaCodec *, char **out_name);
    void         (*releaseName)(AMediaCodec *, char *name);
    int          (*configure)(AMediaCodec *, const AMediaFormat *, void *surface, void *crypto, uint32_t flags);
    int          (*start)(AMediaCodec *);
    int          (*stop)(AMediaCodec *);
    int          (*flush)(AMediaCodec *);
    int          (*setParameters)(AMediaCodec *, const AMediaFormat *);
    ssize_t      (*dequeueInputBuffer)(AMediaCodec *, int64_t timeoutUs);
    uint8_t     *(*getInputBuffer)(AMediaCodec *, size_t idx, size_t *out_size);
    int          (*queueInputBuffer)(AMediaCodec *, size_t idx, size_t offset, size_t size, uint64_t timeUs, uint32_t flags);
    ssize_t      (*dequeueOutputBuffer)(AMediaCodec *, mc_buf_info_t *info, int64_t timeoutUs);
    uint8_t     *(*getOutputBuffer)(AMediaCodec *, size_t idx, size_t *out_size);
    int          (*releaseOutputBuffer)(AMediaCodec *, size_t idx, bool render);
    AMediaFormat *(*getOutputFormat)(AMediaCodec *);
    AMediaFormat *(*getInputFormat)(AMediaCodec *);

    AMediaFormat *(*fmt_new)(void);
    int           (*fmt_delete)(AMediaFormat *);
    void          (*fmt_setString)(AMediaFormat *, const char *name, const char *value);
    void          (*fmt_setInt32)(AMediaFormat *, const char *name, int32_t value);
    void          (*fmt_setBuffer)(AMediaFormat *, const char *name, const void *data, size_t size);
    bool          (*fmt_getInt32)(AMediaFormat *, const char *name, int32_t *out);
    bool          (*fmt_getRect)(AMediaFormat *, const char *name, int32_t *l, int32_t *t, int32_t *r, int32_t *b);
} g_mc_api;

typedef struct {
    int           used;
    uint32_t      id;
    uint64_t      owner_conn;
    uint32_t      codec_id;
    int           is_encoder;
    AMediaCodec  *codec;
    int           started;

    uint32_t      width;
    uint32_t      height;
    int32_t       in_cf;
    int32_t       in_stride;
    int32_t       in_slice_h;

    /* Dynamic output format tracked on OUTPUT_FORMAT_CHANGED */
    int32_t       out_cf;
    int32_t       out_raw_w;
    int32_t       out_raw_h;
    int32_t       out_stride;
    int32_t       out_slice_h;
    int32_t       crop_l, crop_t, crop_r, crop_b;
    int           has_crop;

    /* Zero-copy shared memfds mapped into host + exported once to guest */
    int           in_mfd;
    void         *in_map;
    size_t        in_size;
    int           out_mfd;
    void         *out_map;
    size_t        out_size;

    char          codec_name[64];
    pthread_mutex_t mtx;
} mc_session_t;

static pthread_mutex_t     g_mc_mtx = PTHREAD_MUTEX_INITIALIZER;
static mc_session_t        g_mc_sessions[MC_MAX_SESSIONS];
static uint32_t            g_mc_next_id = 1;
static ugpu_mc_probe_rep_t g_mc_probe_cache;
static int                 g_mc_probe_done = 0;

static const char *codec_id_to_mime(uint32_t id) {
    switch (id) {
    case UGPU_MC_CODEC_H264: return "video/avc";
    case UGPU_MC_CODEC_HEVC: return "video/hevc";
    case UGPU_MC_CODEC_VP9:  return "video/x-vnd.on2.vp9";
    case UGPU_MC_CODEC_VP8:  return "video/x-vnd.on2.vp8";
    case UGPU_MC_CODEC_AV1:  return "video/av01";
    default:                 return NULL;
    }
}

static size_t align_page_sz(size_t n) {
    size_t ps = (size_t)sysconf(_SC_PAGESIZE);
    if (ps < 4096U) ps = 4096U;
    return (n + ps - 1U) & ~(ps - 1U);
}

static int mc_load_ndk_locked(void) {
    if (g_mc_api.loaded) return g_mc_api.available ? 0 : -1;
    g_mc_api.loaded = 1;

    /* Optional runtime dlopen() of Android NDK Media library (AMediaCodec / AMediaFormat,
     * Android NDK system ABI — Apache-2.0; not linked or bundled). */
    static const char *const k_paths[] = {
        "/system/lib64/libmediandk.so",
        "libmediandk.so",
        "/system/lib/libmediandk.so",
        NULL
    };
    void *h = NULL;
    for (int i = 0; k_paths[i]; i++) {
        h = dlopen(k_paths[i], RTLD_LAZY | RTLD_LOCAL);
        if (h) break;
    }
    if (!h) return -1;
    g_mc_api.lib = h;

#define SYM(field, name) *(void **)(&g_mc_api.field) = dlsym(h, name)
    SYM(createDecoderByType, "AMediaCodec_createDecoderByType");
    SYM(createEncoderByType, "AMediaCodec_createEncoderByType");
    SYM(del,                 "AMediaCodec_delete");
    SYM(getName,             "AMediaCodec_getName");
    SYM(releaseName,         "AMediaCodec_releaseName");
    SYM(configure,           "AMediaCodec_configure");
    SYM(start,               "AMediaCodec_start");
    SYM(stop,                "AMediaCodec_stop");
    SYM(flush,               "AMediaCodec_flush");
    SYM(setParameters,       "AMediaCodec_setParameters");
    SYM(dequeueInputBuffer,  "AMediaCodec_dequeueInputBuffer");
    SYM(getInputBuffer,      "AMediaCodec_getInputBuffer");
    SYM(queueInputBuffer,    "AMediaCodec_queueInputBuffer");
    SYM(dequeueOutputBuffer, "AMediaCodec_dequeueOutputBuffer");
    SYM(getOutputBuffer,     "AMediaCodec_getOutputBuffer");
    SYM(releaseOutputBuffer, "AMediaCodec_releaseOutputBuffer");
    SYM(getOutputFormat,     "AMediaCodec_getOutputFormat");
    SYM(getInputFormat,      "AMediaCodec_getInputFormat");
    SYM(fmt_new,             "AMediaFormat_new");
    SYM(fmt_delete,          "AMediaFormat_delete");
    SYM(fmt_setString,       "AMediaFormat_setString");
    SYM(fmt_setInt32,        "AMediaFormat_setInt32");
    SYM(fmt_setBuffer,       "AMediaFormat_setBuffer");
    SYM(fmt_getInt32,        "AMediaFormat_getInt32");
    SYM(fmt_getRect,         "AMediaFormat_getRect");
#undef SYM

    if (!g_mc_api.createDecoderByType || !g_mc_api.del || !g_mc_api.configure ||
        !g_mc_api.start || !g_mc_api.stop || !g_mc_api.dequeueInputBuffer ||
        !g_mc_api.getInputBuffer || !g_mc_api.queueInputBuffer ||
        !g_mc_api.dequeueOutputBuffer || !g_mc_api.getOutputBuffer ||
        !g_mc_api.releaseOutputBuffer || !g_mc_api.fmt_new || !g_mc_api.fmt_delete ||
        !g_mc_api.fmt_setString || !g_mc_api.fmt_setInt32) {
        return -1;
    }
    g_mc_api.available = 1;
    return 0;
}

static void query_codec_name(AMediaCodec *c, char *dst, size_t dst_sz) {
    snprintf(dst, dst_sz, "AMediaCodec");
    if (!c || !g_mc_api.getName) return;
    char *nm = NULL;
    if (g_mc_api.getName(c, &nm) == 0 && nm) {
        snprintf(dst, dst_sz, "%s", nm);
        if (g_mc_api.releaseName) g_mc_api.releaseName(c, nm);
    }
}

int ugpu_mc_probe_host(ugpu_mc_probe_rep_t *out) {
    if (!out) return -1;
    pthread_mutex_lock(&g_mc_mtx);
    if (!g_mc_probe_done) {
        memset(&g_mc_probe_cache, 0, sizeof(g_mc_probe_cache));
        if (mc_load_ndk_locked() == 0) {
            g_mc_probe_cache.available = 1;
            g_mc_probe_cache.max_width = 3840;
            g_mc_probe_cache.max_height = 2160;
            static const uint32_t k_ids[5] = {
                UGPU_MC_CODEC_H264, UGPU_MC_CODEC_HEVC, UGPU_MC_CODEC_VP9,
                UGPU_MC_CODEC_VP8, UGPU_MC_CODEC_AV1
            };
            static const uint32_t k_caps[5] = {
                UGPU_MC_CAP_H264, UGPU_MC_CAP_HEVC, UGPU_MC_CAP_VP9,
                UGPU_MC_CAP_VP8, UGPU_MC_CAP_AV1
            };
            for (int i = 0; i < 5; i++) {
                const char *mime = codec_id_to_mime(k_ids[i]);
                AMediaCodec *d = g_mc_api.createDecoderByType(mime);
                if (d) {
                    g_mc_probe_cache.dec_mask |= k_caps[i];
                    query_codec_name(d, g_mc_probe_cache.dec_names[i], sizeof(g_mc_probe_cache.dec_names[i]));
                    g_mc_api.del(d);
                }
                if (g_mc_api.createEncoderByType) {
                    AMediaCodec *e = g_mc_api.createEncoderByType(mime);
                    if (e) {
                        g_mc_probe_cache.enc_mask |= k_caps[i];
                        query_codec_name(e, g_mc_probe_cache.enc_names[i], sizeof(g_mc_probe_cache.enc_names[i]));
                        g_mc_api.del(e);
                    }
                }
            }
        }
        g_mc_probe_done = 1;
    }
    *out = g_mc_probe_cache;
    pthread_mutex_unlock(&g_mc_mtx);
    return out->available ? 0 : -1;
}

int ugpu_mc_print_probe(int json_mode) {
    ugpu_mc_probe_rep_t rep;
    ugpu_mc_probe_host(&rep);
    static const char *const k_lbl[5] = { "h264", "hevc", "vp9", "vp8", "av1" };
    if (json_mode) {
        printf("{\"available\":%s,\"dec_mask\":%u,\"enc_mask\":%u,\"max_width\":%u,\"max_height\":%u,\"decoders\":{",
               rep.available ? "true" : "false", rep.dec_mask, rep.enc_mask, rep.max_width, rep.max_height);
        for (int i = 0; i < 5; i++) {
            printf("%s\"%s\":\"%s\"", i ? "," : "", k_lbl[i],
                   (rep.dec_mask & (1U << i)) ? rep.dec_names[i] : "");
        }
        printf("},\"encoders\":{");
        for (int i = 0; i < 5; i++) {
            printf("%s\"%s\":\"%s\"", i ? "," : "", k_lbl[i],
                   (rep.enc_mask & (1U << i)) ? rep.enc_names[i] : "");
        }
        printf("}}\n");
    } else {
        printf("uproot-gpud AMediaCodec hardware probe (libmediandk.so):\n");
        printf("  available : %s (max %ux%u)\n", rep.available ? "yes" : "no", rep.max_width, rep.max_height);
        for (int i = 0; i < 5; i++) {
            printf("  %-5s : dec=%-28s enc=%s\n", k_lbl[i],
                   (rep.dec_mask & (1U << i)) ? rep.dec_names[i] : "none",
                   (rep.enc_mask & (1U << i)) ? rep.enc_names[i] : "none");
        }
    }
    return rep.available ? 0 : 1;
}

static void destroy_session_unlocked(mc_session_t *s) {
    if (!s || !s->used) return;
    if (s->codec) {
        if (s->started) {
            (void)g_mc_api.stop(s->codec);
            s->started = 0;
        }
        (void)g_mc_api.del(s->codec);
        s->codec = NULL;
    }
    if (s->in_map && s->in_map != MAP_FAILED && s->in_size > 0) {
        munmap(s->in_map, s->in_size);
    }
    s->in_map = NULL;
    if (s->in_mfd >= 0) { close(s->in_mfd); s->in_mfd = -1; }
    if (s->out_map && s->out_map != MAP_FAILED && s->out_size > 0) {
        munmap(s->out_map, s->out_size);
    }
    s->out_map = NULL;
    if (s->out_mfd >= 0) { close(s->out_mfd); s->out_mfd = -1; }
    s->used = 0;
    pthread_mutex_destroy(&s->mtx);
}

static mc_session_t *find_session_locked(uint32_t sid, uint64_t owner_conn) {
    if (sid == 0U || owner_conn == 0ULL) return NULL;
    for (int i = 0; i < MC_MAX_SESSIONS; i++) {
        if (g_mc_sessions[i].used && g_mc_sessions[i].id == sid &&
            g_mc_sessions[i].owner_conn == owner_conn) {
            return &g_mc_sessions[i];
        }
    }
    return NULL;
}

static void refresh_output_format(mc_session_t *s) {
    if (!s->codec || !g_mc_api.getOutputFormat) return;
    AMediaFormat *of = g_mc_api.getOutputFormat(s->codec);
    if (!of) return;
    int32_t v = 0;
    if (g_mc_api.fmt_getInt32 && g_mc_api.fmt_getInt32(of, "color-format", &v)) s->out_cf = v;
    if (g_mc_api.fmt_getInt32 && g_mc_api.fmt_getInt32(of, "width", &v) && v > 0) s->out_raw_w = v;
    if (g_mc_api.fmt_getInt32 && g_mc_api.fmt_getInt32(of, "height", &v) && v > 0) s->out_raw_h = v;
    if (g_mc_api.fmt_getInt32 && g_mc_api.fmt_getInt32(of, "stride", &v) && v > 0) s->out_stride = v;
    if (g_mc_api.fmt_getInt32 && g_mc_api.fmt_getInt32(of, "slice-height", &v) && v > 0) s->out_slice_h = v;
    int32_t cl = 0, ct = 0, cr = 0, cb = 0;
    if (g_mc_api.fmt_getRect && g_mc_api.fmt_getRect(of, "crop", &cl, &ct, &cr, &cb) && cr >= cl && cb >= ct) {
        s->crop_l = cl; s->crop_t = ct; s->crop_r = cr; s->crop_b = cb; s->has_crop = 1;
    } else if (g_mc_api.fmt_getInt32 &&
               g_mc_api.fmt_getInt32(of, "crop-left", &cl) &&
               g_mc_api.fmt_getInt32(of, "crop-top", &ct) &&
               g_mc_api.fmt_getInt32(of, "crop-right", &cr) &&
               g_mc_api.fmt_getInt32(of, "crop-bottom", &cb) && cr >= cl && cb >= ct) {
        s->crop_l = cl; s->crop_t = ct; s->crop_r = cr; s->crop_b = cb; s->has_crop = 1;
    }
    g_mc_api.fmt_delete(of);
}

/* Normalize host AMediaCodec YUV420 output (NV12 / I420 / NV21, padded stride & slice-height + crop)
 * into clean tightly-packed NV12 inside s->out_map. */
static int normalize_output_to_nv12(mc_session_t *s, const uint8_t *src, size_t src_sz,
                                    ugpu_mc_decode_rep_t *rep) {
    if (!src || !s->out_map || s->out_map == MAP_FAILED) return -EIO;
    uint32_t raw_w = (s->out_raw_w > 0) ? (uint32_t)s->out_raw_w : s->width;
    uint32_t raw_h = (s->out_raw_h > 0) ? (uint32_t)s->out_raw_h : s->height;
    uint32_t stride = (s->out_stride > 0) ? (uint32_t)s->out_stride : raw_w;
    uint32_t slice_h = (s->out_slice_h > 0) ? (uint32_t)s->out_slice_h : raw_h;
    if (stride < raw_w) stride = raw_w;
    if (slice_h < raw_h) slice_h = raw_h;

    uint32_t cl = 0, ct = 0, disp_w = raw_w, disp_h = raw_h;
    if (s->has_crop && s->crop_l >= 0 && s->crop_t >= 0 &&
        s->crop_r >= s->crop_l && s->crop_b >= s->crop_t) {
        cl = (uint32_t)s->crop_l & ~1U;
        ct = (uint32_t)s->crop_t & ~1U;
        if (cl >= stride || ct >= slice_h) return -EIO;
        disp_w = (uint32_t)(s->crop_r - s->crop_l + 1);
        disp_h = (uint32_t)(s->crop_b - s->crop_t + 1);
        if (disp_w > stride - cl) disp_w = stride - cl;
        if (disp_h > slice_h - ct) disp_h = slice_h - ct;
    }
    disp_w &= ~1U;
    disp_h &= ~1U;
    if (disp_w < 2U || disp_h < 2U) return -EINVAL;

    uint64_t dst_y_sz64 = (uint64_t)disp_w * (uint64_t)disp_h;
    uint64_t dst_uv_sz64 = dst_y_sz64 / 2ULL;
    if (dst_y_sz64 > (uint64_t)s->out_size || dst_uv_sz64 > (uint64_t)s->out_size - dst_y_sz64) return -ENOSPC;
    size_t dst_y_sz = (size_t)dst_y_sz64;
    size_t dst_uv_sz = (size_t)dst_uv_sz64;

    uint32_t uv_h = disp_h / 2U;
    uint32_t uv_w_half = disp_w / 2U;
    uint64_t need_uv_rows = (uint64_t)(ct / 2U) + (uint64_t)uv_h;
    uint64_t need_uv_span = (need_uv_rows > 0ULL)
        ? ((need_uv_rows - 1ULL) * (uint64_t)stride + (uint64_t)cl + (uint64_t)disp_w)
        : 0ULL;
    uint64_t src_y_plane64 = (uint64_t)stride * (uint64_t)slice_h;
    if (src_y_plane64 > (uint64_t)src_sz || need_uv_span > (uint64_t)src_sz - src_y_plane64) {
        /* Fallback: slice_h may equal raw_h or disp_h on some OMX codecs */
        uint64_t raw_y_plane = (uint64_t)stride * (uint64_t)raw_h;
        uint64_t disp_y_plane = (uint64_t)stride * (uint64_t)disp_h;
        if (raw_h >= ct + disp_h && raw_y_plane <= (uint64_t)src_sz &&
            need_uv_span <= (uint64_t)src_sz - raw_y_plane) {
            slice_h = raw_h;
            src_y_plane64 = raw_y_plane;
        } else if (ct == 0U && disp_y_plane <= (uint64_t)src_sz &&
                   need_uv_span <= (uint64_t)src_sz - disp_y_plane) {
            slice_h = disp_h;
            src_y_plane64 = disp_y_plane;
        } else {
            return -EIO;
        }
    }
    uint64_t src_y_end = (uint64_t)(ct + disp_h - 1U) * (uint64_t)stride + (uint64_t)cl + (uint64_t)disp_w;
    if (src_y_end > (uint64_t)src_sz) return -EIO;
    size_t src_y_plane = (size_t)src_y_plane64;

    uint8_t *dst_y = (uint8_t *)s->out_map;
    uint8_t *dst_uv = dst_y + dst_y_sz;

    /* Copy Y plane */
    if (cl == 0 && ct == 0 && stride == disp_w) {
        memcpy(dst_y, src, dst_y_sz);
    } else {
        for (uint32_t y = 0; y < disp_h; y++) {
            memcpy(dst_y + (size_t)y * disp_w,
                   src + (size_t)(ct + y) * stride + cl,
                   disp_w);
        }
    }

    /* Copy & normalize UV plane */
    if (s->out_cf == MC_CF_YUV420_PLANAR) {
        /* I420 (separate U and V planes) -> NV12 interleaved UV */
        uint64_t u_stride64 = (uint64_t)(stride / 2U);
        uint64_t u_plane_sz64 = u_stride64 * (uint64_t)(slice_h / 2U);
        uint64_t v_off64 = src_y_plane64 + u_plane_sz64;
        uint64_t uv_row_end = (uint64_t)(cl / 2U) + (uint64_t)uv_w_half;
        uint64_t v_span64 = (uint64_t)(ct / 2U + uv_h - 1U) * u_stride64 + uv_row_end;
        if (u_stride64 < uv_row_end || v_off64 > (uint64_t)src_sz ||
            v_span64 > (uint64_t)src_sz - v_off64) {
            return -EIO;
        }
        size_t u_stride = (size_t)u_stride64;
        size_t u_plane_sz = (size_t)u_plane_sz64;
        const uint8_t *src_u = src + src_y_plane;
        const uint8_t *src_v = src_u + u_plane_sz;
        for (uint32_t y = 0; y < uv_h; y++) {
            const uint8_t *ru = src_u + (size_t)(ct / 2U + y) * u_stride + (cl / 2U);
            const uint8_t *rv = src_v + (size_t)(ct / 2U + y) * u_stride + (cl / 2U);
            uint8_t *duv = dst_uv + (size_t)y * disp_w;
            for (uint32_t x = 0; x < uv_w_half; x++) {
                duv[x * 2U + 0U] = ru[x];
                duv[x * 2U + 1U] = rv[x];
            }
        }
    } else if (s->out_cf == MC_CF_YUV420_PACKED_SEMIPLANAR || s->out_cf == MC_CF_NV21) {
        /* NV21 (VU) -> NV12 (UV) */
        const uint8_t *src_uv = src + src_y_plane;
        for (uint32_t y = 0; y < uv_h; y++) {
            const uint8_t *ruv = src_uv + (size_t)(ct / 2U + y) * stride + cl;
            uint8_t *duv = dst_uv + (size_t)y * disp_w;
            for (uint32_t x = 0; x < uv_w_half; x++) {
                duv[x * 2U + 0U] = ruv[x * 2U + 1U];
                duv[x * 2U + 1U] = ruv[x * 2U + 0U];
            }
        }
    } else {
        /* NV12 (COLOR_FormatYUV420SemiPlanar = 21 & vendor linear SP) */
        const uint8_t *src_uv = src + src_y_plane;
        if (cl == 0 && ct == 0 && stride == disp_w) {
            memcpy(dst_uv, src_uv, dst_uv_sz);
        } else {
            for (uint32_t y = 0; y < uv_h; y++) {
                memcpy(dst_uv + (size_t)y * disp_w,
                       src_uv + (size_t)(ct / 2U + y) * stride + cl,
                       disp_w);
            }
        }
    }

    rep->has_frame = 1;
    rep->width = disp_w;
    rep->height = disp_h;
    rep->stride = disp_w;
    rep->uv_offset = (uint32_t)dst_y_sz;
    rep->out_size = (uint32_t)(dst_y_sz + dst_uv_sz);
    rep->host_color_fmt = (uint32_t)s->out_cf;
    return 0;
}

static void mc_decode_poll_locked(mc_session_t *s, uint32_t timeout_ms, ugpu_mc_decode_rep_t *rep) {
    uint64_t deadline = ugpu_now_ns() + (uint64_t)(timeout_ms ? timeout_ms : 5U) * 1000000ULL;
    for (;;) {
        uint64_t now = ugpu_now_ns();
        int64_t rem_us = (now < deadline) ? (int64_t)((deadline - now) / 1000ULL) : 0;
        if (rem_us > 10000) rem_us = 10000;
        mc_buf_info_t bi;
        memset(&bi, 0, sizeof(bi));
        ssize_t oidx = g_mc_api.dequeueOutputBuffer(s->codec, &bi, rem_us);
        if (oidx == MC_INFO_OUTPUT_FORMAT_CHANGED) {
            refresh_output_format(s);
            continue;
        }
        if (oidx == MC_INFO_OUTPUT_BUFFERS_CHANGED) {
            continue;
        }
        if (oidx >= 0) {
            if (bi.flags & MC_FLAG_END_OF_STREAM) rep->flags |= UGPU_MC_FLAG_EOS;
            if (bi.size > 0 && bi.offset >= 0) {
                size_t obsz = 0;
                uint8_t *obuf = g_mc_api.getOutputBuffer(s->codec, (size_t)oidx, &obsz);
                if (obuf && (uint64_t)bi.offset <= (uint64_t)obsz &&
                    (uint64_t)bi.size <= (uint64_t)obsz - (uint64_t)bi.offset) {
                    int nrc = normalize_output_to_nv12(s, obuf + (size_t)bi.offset, (size_t)bi.size, rep);
                    if (nrc != 0) rep->status = nrc;
                    rep->pts_us = bi.presentationTimeUs;
                }
                g_mc_api.releaseOutputBuffer(s->codec, (size_t)oidx, false);
                return;
            }
            g_mc_api.releaseOutputBuffer(s->codec, (size_t)oidx, false);
            if (bi.flags & MC_FLAG_END_OF_STREAM) return;
            continue;
        }
        if (ugpu_now_ns() >= deadline) return;
    }
}

static void mc_encode_poll_locked(mc_session_t *s, uint32_t timeout_ms, ugpu_mc_encode_rep_t *rep) {
    uint64_t deadline = ugpu_now_ns() + (uint64_t)(timeout_ms ? timeout_ms : 10U) * 1000000ULL;
    size_t written = 0;
    int has_frame_data = 0;
    for (;;) {
        uint64_t now = ugpu_now_ns();
        int64_t rem_us = (now < deadline) ? (int64_t)((deadline - now) / 1000ULL) : 0;
        if (rem_us > 10000) rem_us = 10000;
        mc_buf_info_t bi;
        memset(&bi, 0, sizeof(bi));
        ssize_t oidx = g_mc_api.dequeueOutputBuffer(s->codec, &bi, rem_us);
        if (oidx == MC_INFO_OUTPUT_FORMAT_CHANGED || oidx == MC_INFO_OUTPUT_BUFFERS_CHANGED) {
            continue;
        }
        if (oidx >= 0) {
            int is_pure_csd = ((bi.flags & MC_FLAG_CODEC_CONFIG) != 0U) &&
                              ((bi.flags & MC_FLAG_KEY_FRAME) == 0U);
            if (bi.flags & MC_FLAG_END_OF_STREAM) rep->flags |= UGPU_MC_FLAG_EOS;
            if (is_pure_csd)                      rep->flags |= UGPU_MC_FLAG_CSD;
            if (bi.size > 0 && bi.offset >= 0 && s->out_map && s->out_map != MAP_FAILED) {
                size_t obsz = 0;
                uint8_t *obuf = g_mc_api.getOutputBuffer(s->codec, (size_t)oidx, &obsz);
                if (obuf && (uint64_t)bi.offset <= (uint64_t)obsz &&
                    (uint64_t)bi.size <= (uint64_t)obsz - (uint64_t)bi.offset &&
                    written <= s->out_size &&
                    (uint64_t)bi.size <= (uint64_t)(s->out_size - written)) {
                    memcpy((uint8_t *)s->out_map + written, obuf + (size_t)bi.offset, (size_t)bi.size);
                    written += (size_t)bi.size;
                    rep->has_packet = 1;
                    rep->out_size = (uint32_t)written;
                    rep->pts_us = bi.presentationTimeUs;
                    if (bi.flags & MC_FLAG_KEY_FRAME) rep->flags |= UGPU_MC_FLAG_KEYFRAME;
                    if (!is_pure_csd) has_frame_data = 1;
                }
            }
            g_mc_api.releaseOutputBuffer(s->codec, (size_t)oidx, false);
            /* If we just received pure CSD (SPS/PPS), immediately try to coalesce the following IDR frame
             * into one complete Annex-B access unit if it arrives within the remaining budget. */
            if (is_pure_csd && !(bi.flags & MC_FLAG_END_OF_STREAM)) {
                continue;
            }
            if (rep->has_packet || (bi.flags & MC_FLAG_END_OF_STREAM)) {
                /* Only keep UGPU_MC_FLAG_CSD when returning a pure CSD packet without frame data. */
                if (has_frame_data) rep->flags &= ~UGPU_MC_FLAG_CSD;
                return;
            }
            continue;
        }
        if (ugpu_now_ns() >= deadline) {
            if (has_frame_data) rep->flags &= ~UGPU_MC_FLAG_CSD;
            return;
        }
    }
}

static void handle_mc_create(ugpu_ring_t *r, uint64_t owner_conn, const void *payload, uint32_t plen) {
    ugpu_mc_create_rep_t rep;
    memset(&rep, 0, sizeof(rep));
    rep.status = -EINVAL;
    if (owner_conn == 0ULL || plen < sizeof(ugpu_mc_create_req_t)) {
        ugpu_host_reply(r, -EINVAL, &rep, sizeof(rep), NULL, 0);
        return;
    }
    ugpu_mc_create_req_t req;
    memcpy(&req, payload, sizeof(req));
    const char *mime = codec_id_to_mime(req.codec_id);
    if (!mime || req.width < 16 || req.height < 16 || req.width > 4096 || req.height > 4096 ||
        req.csd_size > 4096U || (uint64_t)sizeof(req) + (uint64_t)req.csd_size > (uint64_t)plen) {
        ugpu_host_reply(r, -EINVAL, &rep, sizeof(rep), NULL, 0);
        return;
    }

    pthread_mutex_lock(&g_mc_mtx);
    if (mc_load_ndk_locked() != 0) {
        pthread_mutex_unlock(&g_mc_mtx);
        rep.status = -ENOSYS;
        ugpu_host_reply(r, -ENOSYS, &rep, sizeof(rep), NULL, 0);
        return;
    }
    mc_session_t *s = NULL;
    for (int i = 0; i < MC_MAX_SESSIONS; i++) {
        if (!g_mc_sessions[i].used) { s = &g_mc_sessions[i]; break; }
    }
    if (!s) {
        pthread_mutex_unlock(&g_mc_mtx);
        rep.status = -ENOMEM;
        ugpu_host_reply(r, -ENOMEM, &rep, sizeof(rep), NULL, 0);
        return;
    }
    memset(s, 0, sizeof(*s));
    s->used = 1;
    if (g_mc_next_id == 0U) g_mc_next_id = 1U;
    s->id = g_mc_next_id++;
    s->owner_conn = owner_conn;
    s->codec_id = req.codec_id;
    s->is_encoder = (req.flags & UGPU_MC_CREATE_ENCODER) ? 1 : 0;
    s->width = req.width;
    s->height = req.height;
    s->in_mfd = -1;
    s->out_mfd = -1;
    pthread_mutex_init(&s->mtx, NULL);
    pthread_mutex_unlock(&g_mc_mtx);

    /* Allocate codec outside global lock */
    AMediaCodec *codec = s->is_encoder
        ? (g_mc_api.createEncoderByType ? g_mc_api.createEncoderByType(mime) : NULL)
        : g_mc_api.createDecoderByType(mime);
    if (!codec) {
        rep.status = -ENOENT;
        goto fail;
    }
    s->codec = codec;
    query_codec_name(codec, s->codec_name, sizeof(s->codec_name));

    AMediaFormat *fmt = g_mc_api.fmt_new();
    if (!fmt) { rep.status = -ENOMEM; goto fail; }
    g_mc_api.fmt_setString(fmt, "mime", mime);
    g_mc_api.fmt_setInt32(fmt, "width", (int32_t)req.width);
    g_mc_api.fmt_setInt32(fmt, "height", (int32_t)req.height);

    int st = -1;
    int csd_inband_fallback = 0;
    if (s->is_encoder) {
        uint32_t br = req.bitrate ? req.bitrate : (req.width * req.height * 4U);
        if (br < 256000U) br = 256000U;
        uint32_t fps = req.framerate ? req.framerate : 30U;
        uint32_t gop = req.i_frame_interval ? req.i_frame_interval : 1U;
        g_mc_api.fmt_setInt32(fmt, "bitrate", (int32_t)br);
        g_mc_api.fmt_setInt32(fmt, "frame-rate", (int32_t)fps);
        g_mc_api.fmt_setInt32(fmt, "i-frame-interval", (int32_t)gop);
        static const int32_t k_enc_cfs[3] = { MC_CF_YUV420_SEMIPLANAR, MC_CF_YUV420_FLEXIBLE, MC_CF_YUV420_PLANAR };
        /* For H.264, prefer AVCProfileHigh (8) + Level 4.1 (0x1000) so encoded bitstreams
         * use CABAC & High profile (universally accepted by FFmpeg/mpv VA-API decoders),
         * falling back seamlessly to codec default profile if rejected by an OEM encoder. */
        if (req.codec_id == UGPU_MC_CODEC_H264) {
            AMediaFormat *hfmt = g_mc_api.fmt_new();
            if (hfmt) {
                g_mc_api.fmt_setString(hfmt, "mime", mime);
                g_mc_api.fmt_setInt32(hfmt, "width", (int32_t)req.width);
                g_mc_api.fmt_setInt32(hfmt, "height", (int32_t)req.height);
                g_mc_api.fmt_setInt32(hfmt, "bitrate", (int32_t)br);
                g_mc_api.fmt_setInt32(hfmt, "frame-rate", (int32_t)fps);
                g_mc_api.fmt_setInt32(hfmt, "i-frame-interval", (int32_t)gop);
                g_mc_api.fmt_setInt32(hfmt, "profile", 8 /* AVCProfileHigh */);
                g_mc_api.fmt_setInt32(hfmt, "level", (req.width > 1920 || req.height > 1088) ? 0x8000 : 0x1000);
                for (int i = 0; i < 3; i++) {
                    g_mc_api.fmt_setInt32(hfmt, "color-format", k_enc_cfs[i]);
                    st = g_mc_api.configure(codec, hfmt, NULL, NULL, MC_CONFIGURE_ENCODE);
                    if (st == 0) { s->in_cf = k_enc_cfs[i]; break; }
                }
                g_mc_api.fmt_delete(hfmt);
            }
        }
        if (st != 0) {
            for (int i = 0; i < 3; i++) {
                g_mc_api.fmt_setInt32(fmt, "color-format", k_enc_cfs[i]);
                st = g_mc_api.configure(codec, fmt, NULL, NULL, MC_CONFIGURE_ENCODE);
                if (st == 0) { s->in_cf = k_enc_cfs[i]; break; }
            }
        }
    } else {
        if (req.csd_size > 0 && g_mc_api.fmt_setBuffer) {
            g_mc_api.fmt_setBuffer(fmt, "csd-0", (const uint8_t *)payload + sizeof(req), req.csd_size);
        }
        g_mc_api.fmt_setInt32(fmt, "color-format", MC_CF_YUV420_FLEXIBLE);
        st = g_mc_api.configure(codec, fmt, NULL, NULL, 0);
        if (st != 0) {
            g_mc_api.fmt_setInt32(fmt, "color-format", MC_CF_YUV420_SEMIPLANAR);
            st = g_mc_api.configure(codec, fmt, NULL, NULL, 0);
        }
        if (st != 0 && req.csd_size > 0) {
            /* Try-Native-First OEM fallback: if a strict Codec2/OMX decoder rejects csd-0
             * at configure() time, configure without csd-0 and submit CSD in-band after start(). */
            AMediaFormat *cfmt = g_mc_api.fmt_new();
            if (cfmt) {
                g_mc_api.fmt_setString(cfmt, "mime", mime);
                g_mc_api.fmt_setInt32(cfmt, "width", (int32_t)req.width);
                g_mc_api.fmt_setInt32(cfmt, "height", (int32_t)req.height);
                g_mc_api.fmt_setInt32(cfmt, "color-format", MC_CF_YUV420_FLEXIBLE);
                st = g_mc_api.configure(codec, cfmt, NULL, NULL, 0);
                if (st != 0) {
                    g_mc_api.fmt_setInt32(cfmt, "color-format", MC_CF_YUV420_SEMIPLANAR);
                    st = g_mc_api.configure(codec, cfmt, NULL, NULL, 0);
                }
                g_mc_api.fmt_delete(cfmt);
                if (st == 0) csd_inband_fallback = 1;
            }
        }
    }
    g_mc_api.fmt_delete(fmt);
    if (st != 0) { rep.status = -EINVAL; goto fail; }

    if (g_mc_api.start(codec) != 0) { rep.status = -EIO; goto fail; }
    s->started = 1;

    if (csd_inband_fallback && req.csd_size > 0) {
        ssize_t idx = g_mc_api.dequeueInputBuffer(codec, 15000);
        if (idx >= 0) {
            size_t bsz = 0;
            uint8_t *ibuf = g_mc_api.getInputBuffer(codec, (size_t)idx, &bsz);
            size_t cpy = (req.csd_size <= bsz) ? req.csd_size : bsz;
            if (ibuf && cpy > 0) {
                memcpy(ibuf, (const uint8_t *)payload + sizeof(req), cpy);
                (void)g_mc_api.queueInputBuffer(codec, (size_t)idx, 0, cpy, 0, MC_FLAG_CODEC_CONFIG);
            }
        }
    }

    if (s->is_encoder && g_mc_api.getInputFormat) {
        AMediaFormat *inf = g_mc_api.getInputFormat(codec);
        if (inf) {
            int32_t v = 0;
            if (g_mc_api.fmt_getInt32 && g_mc_api.fmt_getInt32(inf, "stride", &v) && v > 0) s->in_stride = v;
            if (g_mc_api.fmt_getInt32 && g_mc_api.fmt_getInt32(inf, "slice-height", &v) && v > 0) s->in_slice_h = v;
            if (g_mc_api.fmt_getInt32 && g_mc_api.fmt_getInt32(inf, "color-format", &v) && v > 0) s->in_cf = v;
            g_mc_api.fmt_delete(inf);
        }
    }
    if (s->in_stride <= 0) s->in_stride = (int32_t)req.width;
    if (s->in_slice_h <= 0) s->in_slice_h = (int32_t)req.height;

    size_t yuv_sz = align_page_sz((size_t)req.width * (size_t)req.height * 3U / 2U + 65536U);
    size_t bit_sz = align_page_sz((size_t)req.width * (size_t)req.height);
    if (bit_sz < 4U * 1024U * 1024U) bit_sz = 4U * 1024U * 1024U;

    s->in_size  = s->is_encoder ? yuv_sz : bit_sz;
    s->out_size = s->is_encoder ? bit_sz : yuv_sz;

    s->in_mfd = ugpu_create_memfd("uproot_mc_in", s->in_size);
    s->out_mfd = ugpu_create_memfd("uproot_mc_out", s->out_size);
    if (s->in_mfd < 0 || s->out_mfd < 0) { rep.status = -ENOMEM; goto fail; }
    s->in_map = mmap(NULL, s->in_size, PROT_READ | PROT_WRITE, MAP_SHARED, s->in_mfd, 0);
    s->out_map = mmap(NULL, s->out_size, PROT_READ | PROT_WRITE, MAP_SHARED, s->out_mfd, 0);
    if (s->in_map == MAP_FAILED || s->out_map == MAP_FAILED) { rep.status = -ENOMEM; goto fail; }

    rep.status = 0;
    rep.session_id = s->id;
    rep.in_buf_size = (uint32_t)s->in_size;
    rep.out_buf_size = (uint32_t)s->out_size;
    rep.width = s->width;
    rep.height = s->height;
    rep.out_fmt = UGPU_MC_FMT_NV12;
    snprintf(rep.codec_name, sizeof(rep.codec_name), "%s", s->codec_name);

    int fds[2] = { s->in_mfd, s->out_mfd };
    ugpu_host_reply(r, 0, &rep, sizeof(rep), fds, 2);
    return;

fail:
    pthread_mutex_lock(&g_mc_mtx);
    destroy_session_unlocked(s);
    pthread_mutex_unlock(&g_mc_mtx);
    ugpu_host_reply(r, rep.status, &rep, sizeof(rep), NULL, 0);
}

static void handle_mc_decode(ugpu_ring_t *r, uint64_t owner_conn, const void *payload, uint32_t plen) {
    ugpu_mc_decode_rep_t rep;
    memset(&rep, 0, sizeof(rep));
    rep.status = -EINVAL;
    if (plen < sizeof(ugpu_mc_decode_req_t)) {
        ugpu_host_reply(r, -EINVAL, &rep, sizeof(rep), NULL, 0);
        return;
    }
    ugpu_mc_decode_req_t req;
    memcpy(&req, payload, sizeof(req));

    pthread_mutex_lock(&g_mc_mtx);
    mc_session_t *s = find_session_locked(req.session_id, owner_conn);
    if (s) pthread_mutex_lock(&s->mtx);
    pthread_mutex_unlock(&g_mc_mtx);

    if (!s || s->is_encoder || !s->codec) {
        if (s) pthread_mutex_unlock(&s->mtx);
        rep.status = -ENOENT;
        ugpu_host_reply(r, -ENOENT, &rep, sizeof(rep), NULL, 0);
        return;
    }
    if (!s->in_map || s->in_map == MAP_FAILED || req.in_size > s->in_size) {
        pthread_mutex_unlock(&s->mtx);
        rep.status = -EINVAL;
        ugpu_host_reply(r, -EINVAL, &rep, sizeof(rep), NULL, 0);
        return;
    }

    rep.status = 0;
    /* Safety guard: a packet flagged with both CSD and KEYFRAME carries an IDR access unit
     * (e.g. coalesced SPS/PPS+IDR); never pass MC_FLAG_CODEC_CONFIG or skip output polling for it. */
    int is_pure_csd = ((req.flags & UGPU_MC_FLAG_CSD) != 0U) &&
                      ((req.flags & (UGPU_MC_FLAG_KEYFRAME | UGPU_MC_FLAG_EOS | UGPU_MC_FLAG_DRAIN)) == 0U);
    uint32_t mc_fl = 0;
    if (req.flags & UGPU_MC_FLAG_KEYFRAME) mc_fl |= MC_FLAG_KEY_FRAME;
    if (is_pure_csd)                       mc_fl |= MC_FLAG_CODEC_CONFIG;
    if (req.flags & UGPU_MC_FLAG_EOS)      mc_fl |= MC_FLAG_END_OF_STREAM;

    /* Submit input packet (pump output if input queue is full to prevent pipeline deadlock) */
    int queued = 0;
    for (int attempt = 0; attempt < 20 && !queued; attempt++) {
        ssize_t idx = g_mc_api.dequeueInputBuffer(s->codec, 15000);
        if (idx >= 0) {
            size_t bsz = 0;
            uint8_t *ibuf = g_mc_api.getInputBuffer(s->codec, (size_t)idx, &bsz);
            size_t cpy = req.in_size;
            if (cpy > bsz) cpy = bsz;
            if (cpy > 0 && ibuf) memcpy(ibuf, s->in_map, cpy);
            int qrc = g_mc_api.queueInputBuffer(s->codec, (size_t)idx, 0, cpy,
                                                (uint64_t)(req.pts_us > 0 ? req.pts_us : 0), mc_fl);
            if (qrc != 0) rep.status = -EIO;
            queued = 1;
        } else if (!rep.has_frame) {
            mc_decode_poll_locked(s, 5, &rep);
        }
    }
    if (!queued && rep.status == 0) rep.status = -EAGAIN;

    if (rep.status == 0 && !rep.has_frame && !is_pure_csd) {
        uint32_t to = req.timeout_ms ? req.timeout_ms : ((req.flags & (UGPU_MC_FLAG_DRAIN | UGPU_MC_FLAG_EOS)) ? 40U : 8U);
        mc_decode_poll_locked(s, to, &rep);
    }

    pthread_mutex_unlock(&s->mtx);
    ugpu_host_reply(r, rep.status, &rep, sizeof(rep), NULL, 0);
}

static void handle_mc_encode(ugpu_ring_t *r, uint64_t owner_conn, const void *payload, uint32_t plen) {
    ugpu_mc_encode_rep_t rep;
    memset(&rep, 0, sizeof(rep));
    rep.status = -EINVAL;
    if (plen < sizeof(ugpu_mc_encode_req_t)) {
        ugpu_host_reply(r, -EINVAL, &rep, sizeof(rep), NULL, 0);
        return;
    }
    ugpu_mc_encode_req_t req;
    memcpy(&req, payload, sizeof(req));

    pthread_mutex_lock(&g_mc_mtx);
    mc_session_t *s = find_session_locked(req.session_id, owner_conn);
    if (s) pthread_mutex_lock(&s->mtx);
    pthread_mutex_unlock(&g_mc_mtx);

    if (!s || !s->is_encoder || !s->codec) {
        if (s) pthread_mutex_unlock(&s->mtx);
        rep.status = -ENOENT;
        ugpu_host_reply(r, -ENOENT, &rep, sizeof(rep), NULL, 0);
        return;
    }

    int is_eos = (req.flags & UGPU_MC_FLAG_EOS) ? 1 : 0;
    uint32_t gw = 0, gh = 0, gstr = 0, guv = 0;
    if (!is_eos) {
        if (req.width > 16384U || req.height > 16384U) {
            pthread_mutex_unlock(&s->mtx);
            rep.status = -EINVAL;
            ugpu_host_reply(r, -EINVAL, &rep, sizeof(rep), NULL, 0);
            return;
        }
        gw = req.width ? req.width : s->width;
        gh = req.height ? req.height : s->height;
        if (gw > s->width) gw = s->width;
        if (gh > s->height) gh = s->height;
        /* NV12 4:2:0 encoding requires at least 2 rows so chroma height (gh / 2) >= 1. */
        if (gw == 0U || gh < 2U || gw > 16384U || gh > 16384U) {
            pthread_mutex_unlock(&s->mtx);
            rep.status = -EINVAL;
            ugpu_host_reply(r, -EINVAL, &rep, sizeof(rep), NULL, 0);
            return;
        }
        gstr = req.stride ? req.stride : gw;
        if (gstr < gw) {
            pthread_mutex_unlock(&s->mtx);
            rep.status = -EINVAL;
            ugpu_host_reply(r, -EINVAL, &rep, sizeof(rep), NULL, 0);
            return;
        }
        uint64_t y_span = (uint64_t)(gh - 1U) * (uint64_t)gstr + (uint64_t)gw;
        uint64_t guv64 = req.uv_offset ? (uint64_t)req.uv_offset : ((uint64_t)gstr * (uint64_t)gh);
        uint64_t uv_h = (uint64_t)(gh / 2U);
        uint64_t uv_span = (uv_h - 1ULL) * (uint64_t)gstr + (uint64_t)gw;
        if (!s->in_map || s->in_map == MAP_FAILED ||
            y_span > (uint64_t)s->in_size ||
            guv64 > (uint64_t)s->in_size ||
            uv_span > (uint64_t)s->in_size - guv64) {
            pthread_mutex_unlock(&s->mtx);
            rep.status = -EINVAL;
            ugpu_host_reply(r, -EINVAL, &rep, sizeof(rep), NULL, 0);
            return;
        }
        guv = (uint32_t)guv64;
    }

    rep.status = 0;
    if ((req.flags & UGPU_MC_FLAG_KEYFRAME) && g_mc_api.setParameters) {
        AMediaFormat *pf = g_mc_api.fmt_new();
        if (pf) {
            g_mc_api.fmt_setInt32(pf, "request-sync", 0);
            (void)g_mc_api.setParameters(s->codec, pf);
            g_mc_api.fmt_delete(pf);
        }
    }

    int queued = 0;
    for (int attempt = 0; attempt < 20 && !queued; attempt++) {
        ssize_t idx = g_mc_api.dequeueInputBuffer(s->codec, 15000);
        if (idx >= 0) {
            if (is_eos) {
                if (g_mc_api.queueInputBuffer(s->codec, (size_t)idx, 0, 0, 0, MC_FLAG_END_OF_STREAM) != 0)
                    rep.status = -EIO;
                queued = 1;
            } else {
                size_t bsz = 0;
                uint8_t *ibuf = g_mc_api.getInputBuffer(s->codec, (size_t)idx, &bsz);
                uint32_t dstr = (s->in_stride > 0) ? (uint32_t)s->in_stride : 0U;
                uint32_t dsh  = (s->in_slice_h > 0) ? (uint32_t)s->in_slice_h : 0U;
                uint64_t uv_h = (uint64_t)(gh / 2U);
                uint64_t dst_y_plane = (uint64_t)dstr * (uint64_t)dsh;
                uint64_t total_dst64 = dst_y_plane + (dst_y_plane / 2ULL);
                uint64_t dst_y_span = (uint64_t)(gh - 1U) * (uint64_t)dstr + (uint64_t)gw;
                uint64_t dst_uv_end = 0ULL;
                int dst_ok = (ibuf != NULL && dstr >= gw && dsh >= gh &&
                              dst_y_span <= (uint64_t)bsz && total_dst64 <= (uint64_t)bsz);
                if (dst_ok) {
                    if (s->in_cf == MC_CF_YUV420_PLANAR) {
                        uint64_t u_str = (uint64_t)(dstr / 2U);
                        uint64_t u_sh  = (uint64_t)(dsh / 2U);
                        if (u_str < (uint64_t)(gw / 2U) || u_sh < uv_h) {
                            dst_ok = 0;
                        } else {
                            uint64_t dv_off = dst_y_plane + u_str * u_sh;
                            dst_uv_end = dv_off + (uv_h - 1ULL) * u_str + (uint64_t)(gw / 2U);
                            if (dst_uv_end > (uint64_t)bsz) dst_ok = 0;
                        }
                    } else {
                        dst_uv_end = dst_y_plane + (uv_h - 1ULL) * (uint64_t)dstr + (uint64_t)gw;
                        if (dst_uv_end > (uint64_t)bsz) dst_ok = 0;
                    }
                }
                size_t total_dst = (size_t)(dst_uv_end > total_dst64 ? dst_uv_end : total_dst64);

                if (!dst_ok || total_dst > bsz) {
                    rep.status = -EINVAL;
                    (void)g_mc_api.queueInputBuffer(s->codec, (size_t)idx, 0, 0, 0, 0);
                } else {
                    const uint8_t *src_y = (const uint8_t *)s->in_map;
                    const uint8_t *src_uv = src_y + guv;
                    for (uint32_t y = 0; y < gh; y++) {
                        memcpy(ibuf + (size_t)y * dstr, src_y + (size_t)y * gstr, gw);
                    }
                    if (s->in_cf == MC_CF_YUV420_PLANAR) {
                        uint8_t *du = ibuf + (size_t)dst_y_plane;
                        uint8_t *dv = du + (size_t)(dstr / 2U) * (dsh / 2U);
                        for (uint32_t y = 0; y < gh / 2U; y++) {
                            const uint8_t *ruv = src_uv + (size_t)y * gstr;
                            uint8_t *ru = du + (size_t)y * (dstr / 2U);
                            uint8_t *rv = dv + (size_t)y * (dstr / 2U);
                            for (uint32_t x = 0; x < gw / 2U; x++) {
                                ru[x] = ruv[x * 2U + 0U];
                                rv[x] = ruv[x * 2U + 1U];
                            }
                        }
                    } else {
                        uint8_t *duv = ibuf + (size_t)dst_y_plane;
                        for (uint32_t y = 0; y < gh / 2U; y++) {
                            memcpy(duv + (size_t)y * dstr, src_uv + (size_t)y * gstr, gw);
                        }
                    }
                    if (g_mc_api.queueInputBuffer(s->codec, (size_t)idx, 0, total_dst,
                                                  (uint64_t)(req.pts_us > 0 ? req.pts_us : 0), 0) != 0)
                        rep.status = -EIO;
                }
                queued = 1;
            }
        } else if (!rep.has_packet) {
            mc_encode_poll_locked(s, 5, &rep);
        }
    }
    if (!queued && rep.status == 0) rep.status = -EAGAIN;

    if (rep.status == 0 && !rep.has_packet) {
        uint32_t to = req.timeout_ms ? req.timeout_ms : ((req.flags & (UGPU_MC_FLAG_DRAIN | UGPU_MC_FLAG_EOS)) ? 50U : 15U);
        mc_encode_poll_locked(s, to, &rep);
    }

    pthread_mutex_unlock(&s->mtx);
    ugpu_host_reply(r, rep.status, &rep, sizeof(rep), NULL, 0);
}

static void handle_mc_poll_out(ugpu_ring_t *r, uint64_t owner_conn, const void *payload, uint32_t plen) {
    if (plen < sizeof(ugpu_mc_poll_req_t)) {
        ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
        return;
    }
    ugpu_mc_poll_req_t req;
    memcpy(&req, payload, sizeof(req));

    pthread_mutex_lock(&g_mc_mtx);
    mc_session_t *s = find_session_locked(req.session_id, owner_conn);
    if (s) pthread_mutex_lock(&s->mtx);
    pthread_mutex_unlock(&g_mc_mtx);

    if (!s || !s->codec) {
        if (s) pthread_mutex_unlock(&s->mtx);
        ugpu_host_reply(r, -ENOENT, NULL, 0, NULL, 0);
        return;
    }

    if (s->is_encoder) {
        ugpu_mc_encode_rep_t rep;
        memset(&rep, 0, sizeof(rep));
        mc_encode_poll_locked(s, req.timeout_ms ? req.timeout_ms : 15U, &rep);
        pthread_mutex_unlock(&s->mtx);
        ugpu_host_reply(r, rep.status, &rep, sizeof(rep), NULL, 0);
    } else {
        ugpu_mc_decode_rep_t rep;
        memset(&rep, 0, sizeof(rep));
        mc_decode_poll_locked(s, req.timeout_ms ? req.timeout_ms : 15U, &rep);
        pthread_mutex_unlock(&s->mtx);
        ugpu_host_reply(r, rep.status, &rep, sizeof(rep), NULL, 0);
    }
}

void ugpu_host_mc_handle(ugpu_ring_t *r, uint64_t owner_conn, uint32_t op,
                         const void *payload, uint32_t plen) {
    switch (op) {
    case UGPU_OP_MC_PROBE: {
        ugpu_mc_probe_rep_t rep;
        ugpu_mc_probe_host(&rep);
        ugpu_host_reply(r, 0, &rep, sizeof(rep), NULL, 0);
        return;
    }
    case UGPU_OP_MC_CREATE:
        handle_mc_create(r, owner_conn, payload, plen);
        return;
    case UGPU_OP_MC_DESTROY: {
        int32_t st = -ENOENT;
        if (plen >= 4) {
            uint32_t sid = 0;
            memcpy(&sid, payload, 4);
            pthread_mutex_lock(&g_mc_mtx);
            mc_session_t *s = find_session_locked(sid, owner_conn);
            if (s) {
                pthread_mutex_lock(&s->mtx);
                pthread_mutex_unlock(&s->mtx);
                destroy_session_unlocked(s);
                st = 0;
            }
            pthread_mutex_unlock(&g_mc_mtx);
        }
        ugpu_host_reply(r, st, &st, sizeof(st), NULL, 0);
        return;
    }
    case UGPU_OP_MC_FLUSH: {
        int32_t st = -ENOENT;
        if (plen >= 4) {
            uint32_t sid = 0;
            memcpy(&sid, payload, 4);
            pthread_mutex_lock(&g_mc_mtx);
            mc_session_t *s = find_session_locked(sid, owner_conn);
            if (s) pthread_mutex_lock(&s->mtx);
            pthread_mutex_unlock(&g_mc_mtx);
            if (s) {
                st = (s->codec && g_mc_api.flush && g_mc_api.flush(s->codec) == 0) ? 0 : -EIO;
                pthread_mutex_unlock(&s->mtx);
            }
        }
        ugpu_host_reply(r, st, &st, sizeof(st), NULL, 0);
        return;
    }
    case UGPU_OP_MC_DECODE:
        handle_mc_decode(r, owner_conn, payload, plen);
        return;
    case UGPU_OP_MC_ENCODE:
        handle_mc_encode(r, owner_conn, payload, plen);
        return;
    case UGPU_OP_MC_POLL_OUT:
        handle_mc_poll_out(r, owner_conn, payload, plen);
        return;
    default:
        ugpu_host_reply(r, -ENOSYS, NULL, 0, NULL, 0);
        return;
    }
}

void ugpu_host_mc_gc_conn(uint64_t owner_conn) {
    if (owner_conn == 0ULL) return;
    pthread_mutex_lock(&g_mc_mtx);
    for (int i = 0; i < MC_MAX_SESSIONS; i++) {
        if (g_mc_sessions[i].used && g_mc_sessions[i].owner_conn == owner_conn) {
            pthread_mutex_lock(&g_mc_sessions[i].mtx);
            pthread_mutex_unlock(&g_mc_sessions[i].mtx);
            destroy_session_unlocked(&g_mc_sessions[i]);
        }
    }
    pthread_mutex_unlock(&g_mc_mtx);
}
