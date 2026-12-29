/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
#define _GNU_SOURCE
#include "uproot_mediacodec.h"
#include "../common/uproot_gpu_ring.h"

#include <errno.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

#ifdef UMC_NO_PUBLIC_EXPORTS
#define UMC_API
#else
#define UMC_API __attribute__((visibility("default")))
#endif

struct umc_session {
    ugpu_ring_t ring;
    int         connected;
    pid_t       owner_pid;
    uint32_t    session_id;
    uint32_t    codec_id;
    int         is_encoder;
    uint32_t    width;
    uint32_t    height;
    int         in_fd;
    void       *in_map;
    size_t      in_size;
    int         out_fd;
    void       *out_map;
    size_t      out_size;
    char        codec_name[64];
    pthread_mutex_t mtx;
};

static int connect_unix_path(const char *path) {
    if (!path || !path[0]) return -1;
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (fd < 0) return -1;
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    size_t path_len = strlen(path);
    if (path_len >= sizeof(addr.sun_path)) {
        close(fd);
        return -1;
    }
    memcpy(addr.sun_path, path, path_len + 1U);
    int rc;
    do {
        rc = connect(fd, (struct sockaddr *)&addr, sizeof(addr));
    } while (rc < 0 && errno == EINTR);
    if (rc != 0) {
        close(fd);
        return -1;
    }
    return fd;
}

static int connect_mc_socket(void) {
    const char *base = getenv("UPROOT_GPU_SOCK");
    if (!base || !base[0]) base = "/tmp/.uproot-gpu.sock";
    /* In --gpu=drm mode, uproot-gpud opens companion <sock>.mc for AMediaCodec ring clients;
     * try <sock>.mc first, then fall back cleanly to <sock> (standard --gpu mode). */
    char mc_path[120];
    if (strlen(base) + 4 < sizeof(mc_path)) {
        snprintf(mc_path, sizeof(mc_path), "%s.mc", base);
        int fd = connect_unix_path(mc_path);
        if (fd >= 0) return fd;
    }
    return connect_unix_path(base);
}

UMC_API int umc_probe(ugpu_mc_probe_rep_t *out) {
    if (!out) return -EINVAL;
    memset(out, 0, sizeof(*out));
    int fd = connect_mc_socket();
    if (fd < 0) return -ENOENT;
    ugpu_ring_t ring;
    ugpu_handshake_t hs;
    if (ugpu_ring_connect_guest(&ring, fd, &hs) != 0) {
        return -EIO;
    }
    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    int rc = ugpu_guest_call_sync(&ring, UGPU_OP_MC_PROBE, 0, NULL, 0, NULL, 0,
                                  &rep_p, &rep_len, NULL, 0, NULL);
    if (rc == 0 && rep_len >= sizeof(ugpu_mc_probe_rep_t)) {
        memcpy(out, rep_p, sizeof(*out));
    } else {
        rc = -EIO;
    }
    ugpu_ring_close(&ring);
    return (rc == 0 && out->available) ? 0 : (rc != 0 ? rc : -ENOSYS);
}

UMC_API umc_session_t *umc_open(uint32_t codec_id, int is_encoder, uint32_t width, uint32_t height,
                                uint32_t bitrate, uint32_t framerate, uint32_t i_frame_interval,
                                const void *csd, size_t csd_size) {
    int fd = connect_mc_socket();
    if (fd < 0) return NULL;
    umc_session_t *s = (umc_session_t *)calloc(1, sizeof(*s));
    if (!s) { close(fd); return NULL; }
    s->in_fd = -1;
    s->out_fd = -1;
    s->owner_pid = getpid();
    pthread_mutex_init(&s->mtx, NULL);

    ugpu_handshake_t hs;
    if (ugpu_ring_connect_guest(&s->ring, fd, &hs) != 0) {
        pthread_mutex_destroy(&s->mtx);
        free(s);
        return NULL;
    }
    s->connected = 1;

    ugpu_mc_create_req_t req;
    memset(&req, 0, sizeof(req));
    req.codec_id = codec_id;
    req.flags = is_encoder ? UGPU_MC_CREATE_ENCODER : 0U;
    req.width = width;
    req.height = height;
    req.bitrate = bitrate;
    req.framerate = framerate;
    req.i_frame_interval = i_frame_interval;
    req.csd_size = (csd && csd_size > 0 && csd_size <= 4096U) ? (uint32_t)csd_size : 0U;

    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    int fds[2] = { -1, -1 };
    int nfds = 0;
    int rc;
    if (req.csd_size > 0) {
        size_t total_len = sizeof(req) + req.csd_size;
        uint8_t *buf = (uint8_t *)malloc(total_len);
        if (!buf) {
            umc_close(s);
            return NULL;
        }
        memcpy(buf, &req, sizeof(req));
        memcpy(buf + sizeof(req), csd, req.csd_size);
        rc = ugpu_guest_call_sync(&s->ring, UGPU_OP_MC_CREATE, UGPU_FLAG_EXPECT_FDS,
                                  buf, (uint32_t)total_len, NULL, 0,
                                  &rep_p, &rep_len, fds, 2, &nfds);
        free(buf);
    } else {
        rc = ugpu_guest_call_sync(&s->ring, UGPU_OP_MC_CREATE, UGPU_FLAG_EXPECT_FDS,
                                  &req, sizeof(req), NULL, 0,
                                  &rep_p, &rep_len, fds, 2, &nfds);
    }
    if (rc != 0 || rep_len < sizeof(ugpu_mc_create_rep_t) || nfds < 2) {
        for (int i = 0; i < nfds; i++) close(fds[i]);
        umc_close(s);
        return NULL;
    }
    ugpu_mc_create_rep_t rep;
    memcpy(&rep, rep_p, sizeof(rep));
    if (rep.status != 0 || rep.session_id == 0) {
        for (int i = 0; i < nfds; i++) close(fds[i]);
        umc_close(s);
        return NULL;
    }

    s->session_id = rep.session_id;
    s->codec_id = codec_id;
    s->is_encoder = is_encoder ? 1 : 0;
    s->width = rep.width;
    s->height = rep.height;
    s->in_fd = fds[0];
    s->out_fd = fds[1];
    s->in_size = rep.in_buf_size;
    s->out_size = rep.out_buf_size;
    snprintf(s->codec_name, sizeof(s->codec_name), "%s", rep.codec_name);

    s->in_map = mmap(NULL, s->in_size, PROT_READ | PROT_WRITE, MAP_SHARED, s->in_fd, 0);
    s->out_map = mmap(NULL, s->out_size, PROT_READ | PROT_WRITE, MAP_SHARED, s->out_fd, 0);
    if (s->in_map == MAP_FAILED || s->out_map == MAP_FAILED) {
        if (s->in_map == MAP_FAILED) s->in_map = NULL;
        if (s->out_map == MAP_FAILED) s->out_map = NULL;
        umc_close(s);
        return NULL;
    }
    return s;
}

UMC_API void umc_close(umc_session_t *s) {
    if (!s) return;
    if (s->connected && s->session_id && !s->ring.peer_dead && s->owner_pid == getpid()) {
        uint32_t sid = s->session_id;
        (void)ugpu_guest_call_sync(&s->ring, UGPU_OP_MC_DESTROY, 0, &sid, sizeof(sid),
                                   NULL, 0, NULL, NULL, NULL, 0, NULL);
    }
    if (s->in_map && s->in_size > 0) munmap(s->in_map, s->in_size);
    if (s->out_map && s->out_size > 0) munmap(s->out_map, s->out_size);
    if (s->in_fd >= 0) close(s->in_fd);
    if (s->out_fd >= 0) close(s->out_fd);
    if (s->connected) ugpu_ring_close(&s->ring);
    pthread_mutex_destroy(&s->mtx);
    free(s);
}

UMC_API int umc_flush(umc_session_t *s) {
    if (!s || !s->connected || s->owner_pid != getpid()) return -EINVAL;
    pthread_mutex_lock(&s->mtx);
    uint32_t sid = s->session_id;
    int rc = ugpu_guest_call_sync(&s->ring, UGPU_OP_MC_FLUSH, 0, &sid, sizeof(sid),
                                  NULL, 0, NULL, NULL, NULL, 0, NULL);
    pthread_mutex_unlock(&s->mtx);
    return rc;
}

UMC_API void *umc_in_buf(umc_session_t *s, size_t *out_cap) {
    if (!s) return NULL;
    if (out_cap) *out_cap = s->in_size;
    return s->in_map;
}

UMC_API const void *umc_out_buf(umc_session_t *s, size_t *out_cap) {
    if (!s) return NULL;
    if (out_cap) *out_cap = s->out_size;
    return s->out_map;
}

UMC_API int umc_out_fd(umc_session_t *s) {
    return s ? s->out_fd : -1;
}

UMC_API const char *umc_codec_name(umc_session_t *s) {
    return s ? s->codec_name : "";
}

UMC_API int umc_decode(umc_session_t *s, const void *pkt, size_t pkt_size,
                       int64_t pts_us, uint32_t flags, uint32_t timeout_ms,
                       ugpu_mc_decode_rep_t *out_rep) {
    if (!s || !s->connected || s->is_encoder || s->owner_pid != getpid()) return -EINVAL;
    if (pkt_size > s->in_size) return -ENOSPC;
    pthread_mutex_lock(&s->mtx);
    if (pkt && pkt_size > 0) memcpy(s->in_map, pkt, pkt_size);
    ugpu_mc_decode_req_t req;
    memset(&req, 0, sizeof(req));
    req.session_id = s->session_id;
    req.in_size = (uint32_t)pkt_size;
    req.flags = flags;
    req.timeout_ms = timeout_ms;
    req.pts_us = pts_us;
    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    int rc = ugpu_guest_call_sync(&s->ring, UGPU_OP_MC_DECODE, 0, &req, sizeof(req),
                                  NULL, 0, &rep_p, &rep_len, NULL, 0, NULL);
    if (rc == 0 && rep_len >= sizeof(ugpu_mc_decode_rep_t)) {
        ugpu_mc_decode_rep_t rep;
        memcpy(&rep, rep_p, sizeof(rep));
        if (out_rep) *out_rep = rep;
        rc = rep.status;
    } else if (rc == 0) {
        rc = -EIO;
    }
    pthread_mutex_unlock(&s->mtx);
    return rc;
}

UMC_API int umc_poll_decode(umc_session_t *s, uint32_t timeout_ms, ugpu_mc_decode_rep_t *out_rep) {
    if (!s || !s->connected || s->is_encoder || s->owner_pid != getpid()) return -EINVAL;
    pthread_mutex_lock(&s->mtx);
    ugpu_mc_poll_req_t req = { s->session_id, timeout_ms };
    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    int rc = ugpu_guest_call_sync(&s->ring, UGPU_OP_MC_POLL_OUT, 0, &req, sizeof(req),
                                  NULL, 0, &rep_p, &rep_len, NULL, 0, NULL);
    if (rc == 0 && rep_len >= sizeof(ugpu_mc_decode_rep_t)) {
        ugpu_mc_decode_rep_t rep;
        memcpy(&rep, rep_p, sizeof(rep));
        if (out_rep) *out_rep = rep;
        rc = rep.status;
    } else if (rc == 0) {
        rc = -EIO;
    }
    pthread_mutex_unlock(&s->mtx);
    return rc;
}

UMC_API int umc_encode(umc_session_t *s, const void *y_plane, const void *uv_plane,
                       uint32_t width, uint32_t height, uint32_t stride,
                       int64_t pts_us, uint32_t flags, uint32_t timeout_ms,
                       ugpu_mc_encode_rep_t *out_rep) {
    if (!s || !s->connected || !s->is_encoder || s->owner_pid != getpid()) return -EINVAL;
    uint32_t w = width ? width : s->width;
    uint32_t h = height ? height : s->height;
    uint32_t str = stride ? stride : w;
    uint32_t uv_off = str * h;
    if (!(flags & UGPU_MC_FLAG_EOS) && (size_t)uv_off + (size_t)str * (h / 2U) > s->in_size) {
        return -ENOSPC;
    }
    pthread_mutex_lock(&s->mtx);
    if (!(flags & UGPU_MC_FLAG_EOS) && y_plane) {
        memcpy(s->in_map, y_plane, (size_t)str * h);
        if (uv_plane) {
            memcpy((uint8_t *)s->in_map + uv_off, uv_plane, (size_t)str * (h / 2U));
        } else {
            /* Caller passed contiguous NV12 buffer starting at y_plane */
            memcpy((uint8_t *)s->in_map + uv_off, (const uint8_t *)y_plane + uv_off, (size_t)str * (h / 2U));
        }
    }
    ugpu_mc_encode_req_t req;
    memset(&req, 0, sizeof(req));
    req.session_id = s->session_id;
    req.width = w;
    req.height = h;
    req.stride = str;
    req.uv_offset = uv_off;
    req.flags = flags;
    req.timeout_ms = timeout_ms;
    req.pts_us = pts_us;
    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    int rc = ugpu_guest_call_sync(&s->ring, UGPU_OP_MC_ENCODE, 0, &req, sizeof(req),
                                  NULL, 0, &rep_p, &rep_len, NULL, 0, NULL);
    if (rc == 0 && rep_len >= sizeof(ugpu_mc_encode_rep_t)) {
        ugpu_mc_encode_rep_t rep;
        memcpy(&rep, rep_p, sizeof(rep));
        if (out_rep) *out_rep = rep;
        rc = rep.status;
    } else if (rc == 0) {
        rc = -EIO;
    }
    pthread_mutex_unlock(&s->mtx);
    return rc;
}

UMC_API int umc_poll_encode(umc_session_t *s, uint32_t timeout_ms, ugpu_mc_encode_rep_t *out_rep) {
    if (!s || !s->connected || !s->is_encoder || s->owner_pid != getpid()) return -EINVAL;
    pthread_mutex_lock(&s->mtx);
    ugpu_mc_poll_req_t req = { s->session_id, timeout_ms };
    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    int rc = ugpu_guest_call_sync(&s->ring, UGPU_OP_MC_POLL_OUT, 0, &req, sizeof(req),
                                  NULL, 0, &rep_p, &rep_len, NULL, 0, NULL);
    if (rc == 0 && rep_len >= sizeof(ugpu_mc_encode_rep_t)) {
        ugpu_mc_encode_rep_t rep;
        memcpy(&rep, rep_p, sizeof(rep));
        if (out_rep) *out_rep = rep;
        rc = rep.status;
    } else if (rc == 0) {
        rc = -EIO;
    }
    pthread_mutex_unlock(&s->mtx);
    return rc;
}
