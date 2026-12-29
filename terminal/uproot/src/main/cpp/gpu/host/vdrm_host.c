/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Phase 7 Endgame — Host Virtual /dev/dri/renderD128 Backend (virglrenderer).
 */
#define _GNU_SOURCE
#include "vdrm_host.h"
#include "../common/vdrm_proto.h"
#include "../common/uproot_gpu_ring.h"

#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/eventfd.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/uio.h>
#include <time.h>
#include <unistd.h>

/* =========================================================================
 * 1. virglrenderer C ABI (MIT, loaded purely via dlopen/dlsym)
 * ========================================================================= */

#define VR_USE_EGL            (1 << 0)
#define VR_THREAD_SYNC        (1 << 1)
#define VR_USE_GLX            (1 << 2)
#define VR_USE_SURFACELESS    (1 << 3)
#define VR_USE_GLES           (1 << 4)
#define VR_USE_EXTERNAL_BLOB  (1 << 5)
#define VR_VENUS              (1 << 6)
#define VR_NO_VIRGL           (1 << 7)
#define VR_ASYNC_FENCE_CB     (1 << 8)
#define VR_RENDER_SERVER      (1 << 9)

#define VR_CAPSET_VIRGL       1U
#define VR_CAPSET_VIRGL2      2U
#define VR_CAPSET_VENUS       4U

#define VR_BLOB_MEM_GUEST        1U
#define VR_BLOB_MEM_HOST3D       2U
#define VR_BLOB_MEM_HOST3D_GUEST 3U
#define VR_BLOB_FLAG_MAPPABLE    1U

#define VR_FD_DMABUF          1U
#define VR_FD_OPAQUE          2U
#define VR_FD_SHM             3U

#define VIRTGPU_EXECBUF_FENCE_FD_IN  0x01U
#define VIRTGPU_EXECBUF_FENCE_FD_OUT 0x02U
#define VIRTGPU_EXECBUF_RING_IDX     0x04U
#define VIRTGPU_WAIT_NOWAIT          0x01U
#define VIRTGPU_EVENT_FENCE_SIGNALED 0x90000000U

#define VIRTGPU_PARAM_3D_FEATURES          1ULL
#define VIRTGPU_PARAM_CAPSET_QUERY_FIX     2ULL
#define VIRTGPU_PARAM_RESOURCE_BLOB        3ULL
#define VIRTGPU_PARAM_HOST_VISIBLE         4ULL
#define VIRTGPU_PARAM_CROSS_DEVICE         5ULL
#define VIRTGPU_PARAM_CONTEXT_INIT         6ULL
#define VIRTGPU_PARAM_SUPPORTED_CAPSET_IDs 7ULL
#define VIRTGPU_PARAM_EXPLICIT_DEBUG_NAME  8ULL

#define VIRTGPU_CTX_PARAM_CAPSET_ID        1ULL
#define VIRTGPU_CTX_PARAM_NUM_RINGS        2ULL
#define VIRTGPU_CTX_PARAM_POLL_RINGS_MASK  3ULL
#define VIRTGPU_CTX_PARAM_DEBUG_NAME       4ULL

#define DRM_SYNCOBJ_CREATE_SIGNALED        (1U << 0)
#define DRM_SYNCOBJ_WAIT_FLAGS_WAIT_ALL        (1U << 0)
#define DRM_SYNCOBJ_WAIT_FLAGS_WAIT_FOR_SUBMIT (1U << 1)
#define DRM_SYNCOBJ_WAIT_FLAGS_WAIT_AVAILABLE  (1U << 2)

typedef struct {
    int version;
    void (*write_fence)(void *cookie, uint32_t fence);
    void *(*create_gl_context)(void *cookie, int scanout_idx, void *param);
    void (*destroy_gl_context)(void *cookie, void *ctx);
    int (*make_current)(void *cookie, int scanout_idx, void *ctx);
    int (*get_drm_fd)(void *cookie);
    void (*write_context_fence)(void *cookie, uint32_t ctx_id, uint32_t ring_idx, uint64_t fence_id);
    int (*get_server_fd)(void *cookie, uint32_t version);
    void *(*get_egl_display)(void *cookie);
} vr_callbacks_t;

typedef struct {
    uint32_t handle, target, format, bind;
    uint32_t width, height, depth, array_size;
    uint32_t last_level, nr_samples, flags;
} vr_res_create_args_t;

typedef struct {
    uint32_t            res_handle;
    uint32_t            ctx_id;
    uint32_t            blob_mem;
    uint32_t            blob_flags;
    uint64_t            blob_id;
    uint64_t            size;
    const struct iovec *iovecs;
    uint32_t            num_iovs;
} vr_res_create_blob_args_t;

typedef struct {
    uint32_t x, y, z, w, h, d;
} vr_box_t;

typedef struct {
    void *lib_epoxy;
    void *lib_vr;
    int (*init)(void *cookie, int flags, vr_callbacks_t *cb);
    void (*cleanup)(void *cookie);
    void (*poll)(void);
    void (*get_cap_set)(uint32_t set, uint32_t *max_ver, uint32_t *max_size);
    void (*fill_caps)(uint32_t set, uint32_t version, void *caps);
    int (*ctx_create)(uint32_t handle, uint32_t nlen, const char *name);
    int (*ctx_create_flags)(uint32_t ctx_id, uint32_t ctx_flags, uint32_t nlen, const char *name);
    void (*ctx_destroy)(uint32_t handle);
    int (*ctx_get_poll_fd)(uint32_t ctx_id);
    void (*ctx_poll)(uint32_t ctx_id);
    void (*ctx_attach_res)(int ctx_id, int res_handle);
    void (*ctx_detach_res)(int ctx_id, int res_handle);
    int (*res_create)(vr_res_create_args_t *args, struct iovec *iov, uint32_t num_iovs);
    int (*res_attach_iov)(int res_handle, struct iovec *iov, int num_iovs);
    void (*res_detach_iov)(int res_handle, struct iovec **iov, int *num_iovs);
    int (*res_create_blob)(const vr_res_create_blob_args_t *args);
    int (*res_export_blob)(uint32_t res_id, uint32_t *fd_type, int *fd);
    int (*res_map)(uint32_t res_handle, void **map, uint64_t *out_size);
    int (*res_unmap)(uint32_t res_handle);
    void (*res_unref)(uint32_t res_handle);
    int (*submit_cmd)(void *buffer, int ctx_id, int ndw);
    int (*create_fence)(int client_fence_id, uint32_t ctx_type);
    int (*ctx_create_fence)(uint32_t ctx_id, uint32_t flags, uint32_t ring_idx, uint64_t fence_id);
    int (*transfer_write_iov)(uint32_t handle, uint32_t ctx_id, int level, uint32_t stride,
                              uint32_t layer_stride, vr_box_t *box, uint64_t offset,
                              struct iovec *iov, int iovec_cnt);
    int (*transfer_read_iov)(uint32_t handle, uint32_t ctx_id, uint32_t level, uint32_t stride,
                             uint32_t layer_stride, vr_box_t *box, uint64_t offset,
                             struct iovec *iov, int iovec_cnt);
} vr_api_t;

/* =========================================================================
 * 2. Shared Host State & Single-Owner virglrenderer Worker Thread
 * ========================================================================= */

#define VDRM_MAX_CLIENTS   64
#define VDRM_MAX_BOS       2048
#define VDRM_MAX_SYNCOBJS  256
#define VDRM_MAX_FENCES    512

typedef struct {
    int       used;
    uint32_t  gem_handle;
    uint32_t  res_handle;
    uint64_t  size;
    uint64_t  mmap_offset;
    uint32_t  blob_mem;
    uint32_t  handle_refs;   /* Per-client GEM handle refcount (PRIME re-import dedup) */
    int       fd;            /* memfd or dmabuf (-1 if non-mappable DEVICE_LOCAL) */
    void     *host_ptr;      /* mmap of memfd (owned by g_shared_res when shared_res==1) */
    void     *vr_map_ptr;    /* virgl_renderer_resource_map ptr if shadow-synced HOST3D */
    uint64_t  vr_map_size;
    struct iovec *iov;       /* owned by g_shared_res when shared_res==1 */
    int       has_vr_res;
    int       shared_res;    /* 1 if backed by cross-process g_shared_res table */
    int       attached_ctx;
    int       shadow_sync;   /* 1 if host_ptr <-> vr_map_ptr copied on submit/wait */
    uint64_t  last_fence_id;
} vdrm_bo_t;

/* Global cross-process shared VirGL resource table (owned exclusively by vr_worker thread) */
typedef struct {
    int           used;
    uint32_t      res_handle;
    dev_t         st_dev;
    ino_t         st_ino;
    int           has_ino;
    uint64_t      size;
    uint32_t      blob_mem;
    uint32_t      refcount;
    struct iovec *iov;
    void         *iov_map;
    uint64_t      iov_map_sz;
    void         *vr_map_ptr;
    uint64_t      vr_map_size;
} vdrm_shared_res_t;

typedef struct {
    int      used;
    uint32_t handle;
    uint64_t point;          /* Binary: 0=unsignaled, 1=signaled; Timeline: >= point */
    int      ev_fd;          /* Optional DRM_IOCTL_SYNCOBJ_EVENTFD */
    uint64_t ev_point;
} vdrm_syncobj_t;

typedef struct vdrm_client {
    int             active;
    int             sock_fd;
    int             event_pipe_wfd;
    int32_t         guest_pid;
    uint32_t        ctx_id;
    int             ctx_created;
    uint32_t        capset_id;
    uint64_t        poll_rings_mask;
    uint32_t        next_gem;
    uint32_t        next_syncobj;
    vdrm_bo_t      *bos;
    uint32_t        bo_cap;
    vdrm_syncobj_t  syncobjs[VDRM_MAX_SYNCOBJS];
    pthread_mutex_t mtx;
    pthread_cond_t  cond;
} vdrm_client_t;

typedef struct {
    int            used;
    uint64_t       fence_id;
    uint32_t       ctx_id;
    uint32_t       ring_idx;
    int            signaled;
    int            out_efd;    /* Optional eventfd for EXECBUF_FENCE_FD_OUT */
    vdrm_client_t *client;
    uint32_t       out_sync_handles[8];
    uint64_t       out_sync_points[8];
    uint32_t       num_out_syncobjs;
} vdrm_fence_t;

typedef void (*vr_work_fn_t)(void *arg);
typedef struct vr_work_item {
    vr_work_fn_t         fn;
    void                *arg;
    int                  done;
    pthread_mutex_t      mtx;
    pthread_cond_t       cond;
    struct vr_work_item *next;
} vr_work_item_t;

static vr_api_t        g_vr;
static vr_callbacks_t  g_vr_cb;
static int             g_vr_inited = 0;
static int             g_vr_verbose = 0;
static uint32_t        g_vr_capset_mask = 0;
static uint32_t        g_vr_req_mode = UGPU_VDRM_CAP_ALL;
static int             g_vr_stop = 0;
static int             g_vr_drain_polls = 0;
static int             g_vr_wake_efd = -1;
static pthread_t       g_vr_thread;
static pthread_mutex_t g_vr_q_mtx = PTHREAD_MUTEX_INITIALIZER;
static vr_work_item_t *g_vr_q_head = NULL;
static vr_work_item_t *g_vr_q_tail = NULL;

static pthread_mutex_t g_vdrm_state_mtx = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t  g_vdrm_fence_cond = PTHREAD_COND_INITIALIZER;
static vdrm_client_t  *g_vdrm_clients[VDRM_MAX_CLIENTS];
static vdrm_fence_t    g_vdrm_fences[VDRM_MAX_FENCES];
static _Atomic uint32_t g_next_ctx_id = 1;
static _Atomic uint32_t g_next_res_id = 1;
static _Atomic uint64_t g_next_fence_id = 1;
static _Atomic uint64_t g_next_mmap_slot = 1;

static vdrm_shared_res_t *g_shared_res = NULL;
static uint32_t           g_shared_res_cap = 0;

static int vr_cookie_sentinel = 0x5644524D;

/* =========================================================================
 * 3. Fence Callbacks & Async Event Pipe Delivery
 * ========================================================================= */

static void signal_fence_locked(vdrm_fence_t *f) {
    if (!f->used || f->signaled) return;
    f->signaled = 1;
    if (f->out_efd >= 0) {
        uint64_t one = 1ULL;
        (void)write(f->out_efd, &one, sizeof(one));
        close(f->out_efd);
        f->out_efd = -1;
    }
    vdrm_client_t *cl = f->client;
    if (cl && cl->active) {
        for (uint32_t i = 0; i < f->num_out_syncobjs; i++) {
            uint32_t sh = f->out_sync_handles[i];
            uint64_t pt = f->out_sync_points[i];
            for (int s = 0; s < VDRM_MAX_SYNCOBJS; s++) {
                if (cl->syncobjs[s].used && cl->syncobjs[s].handle == sh) {
                    uint64_t new_pt = (pt > 0ULL) ? pt : 1ULL;
                    if (new_pt > cl->syncobjs[s].point) cl->syncobjs[s].point = new_pt;
                    if (cl->syncobjs[s].ev_fd >= 0 && cl->syncobjs[s].point >= cl->syncobjs[s].ev_point) {
                        uint64_t one = 1ULL;
                        (void)write(cl->syncobjs[s].ev_fd, &one, sizeof(one));
                        close(cl->syncobjs[s].ev_fd);
                        cl->syncobjs[s].ev_fd = -1;
                    }
                    break;
                }
            }
        }
        /* Deliver DRM VIRTGPU_EVENT_FENCE_SIGNALED if ring is in poll_rings_mask */
        if (cl->event_pipe_wfd >= 0 && f->ring_idx < 64U &&
            ((cl->poll_rings_mask >> f->ring_idx) & 1ULL)) {
            uint32_t ev[2] = { VIRTGPU_EVENT_FENCE_SIGNALED, 8U };
            (void)write(cl->event_pipe_wfd, ev, sizeof(ev));
        }
    }
}

static void on_vr_write_fence(void *cookie, uint32_t fence_id) {
    (void)cookie;
    pthread_mutex_lock(&g_vdrm_state_mtx);
    for (int i = 0; i < VDRM_MAX_FENCES; i++) {
        if (g_vdrm_fences[i].used && g_vdrm_fences[i].ctx_id == 0U &&
            g_vdrm_fences[i].fence_id <= (uint64_t)fence_id) {
            signal_fence_locked(&g_vdrm_fences[i]);
        }
    }
    pthread_cond_broadcast(&g_vdrm_fence_cond);
    pthread_mutex_unlock(&g_vdrm_state_mtx);
}

static void on_vr_write_context_fence(void *cookie, uint32_t ctx_id, uint32_t ring_idx, uint64_t fence_id) {
    (void)cookie;
    pthread_mutex_lock(&g_vdrm_state_mtx);
    for (int i = 0; i < VDRM_MAX_FENCES; i++) {
        if (g_vdrm_fences[i].used && g_vdrm_fences[i].ctx_id == ctx_id &&
            g_vdrm_fences[i].ring_idx == ring_idx &&
            g_vdrm_fences[i].fence_id <= fence_id) {
            signal_fence_locked(&g_vdrm_fences[i]);
        }
    }
    /* Also notify poll_rings_mask even for ring-internal fences */
    for (int c = 0; c < VDRM_MAX_CLIENTS; c++) {
        vdrm_client_t *cl = g_vdrm_clients[c];
        if (cl && cl->active && cl->ctx_id == ctx_id &&
            cl->event_pipe_wfd >= 0 && ring_idx < 64U &&
            ((cl->poll_rings_mask >> ring_idx) & 1ULL)) {
            uint32_t ev[2] = { VIRTGPU_EVENT_FENCE_SIGNALED, 8U };
            (void)write(cl->event_pipe_wfd, ev, sizeof(ev));
            break;
        }
    }
    pthread_cond_broadcast(&g_vdrm_fence_cond);
    pthread_mutex_unlock(&g_vdrm_state_mtx);
}

static int on_vr_get_drm_fd(void *cookie) {
    (void)cookie;
    return -1;
}

/* =========================================================================
 * 4. Dedicated Single-Owner virglrenderer Thread & Work Queue
 * ========================================================================= */

static void vr_run_sync(vr_work_fn_t fn, void *arg) {
    vr_work_item_t item;
    item.fn = fn;
    item.arg = arg;
    item.done = 0;
    item.next = NULL;
    pthread_mutex_init(&item.mtx, NULL);
    pthread_cond_init(&item.cond, NULL);

    pthread_mutex_lock(&g_vr_q_mtx);
    if (g_vr_q_tail) g_vr_q_tail->next = &item;
    else g_vr_q_head = &item;
    g_vr_q_tail = &item;
    pthread_mutex_unlock(&g_vr_q_mtx);

    if (g_vr_wake_efd >= 0) {
        uint64_t one = 1ULL;
        (void)write(g_vr_wake_efd, &one, sizeof(one));
    }

    pthread_mutex_lock(&item.mtx);
    while (!item.done) {
        pthread_cond_wait(&item.cond, &item.mtx);
    }
    pthread_mutex_unlock(&item.mtx);
    pthread_cond_destroy(&item.cond);
    pthread_mutex_destroy(&item.mtx);
}

static void vr_drain_queue(void) {
    for (;;) {
        pthread_mutex_lock(&g_vr_q_mtx);
        vr_work_item_t *it = g_vr_q_head;
        if (it) {
            g_vr_q_head = it->next;
            if (!g_vr_q_head) g_vr_q_tail = NULL;
        }
        pthread_mutex_unlock(&g_vr_q_mtx);
        if (!it) break;
        it->fn(it->arg);
        pthread_mutex_lock(&it->mtx);
        it->done = 1;
        pthread_cond_signal(&it->cond);
        pthread_mutex_unlock(&it->mtx);
    }
}

typedef struct {
    int      ready;
    int      ok;
    uint32_t capsets;
    pthread_mutex_t mtx;
    pthread_cond_t  cond;
} vr_init_sync_t;

static int vr_load_libs(void) {
    /* Optional runtime dlopen() dependencies for --gpu=drm / --gpu=venus only
     * (never statically linked or bundled into uProot):
     *   - libvirglrenderer.so : VirGL / Venus renderer (MIT License)
     *   - libepoxy.so         : OpenGL function pointer helper (MIT License) */
    const char *env_lib = getenv("UPROOT_VIRGL_LIB");
    const char *epoxy_paths[] = {
        "/data/data/com.termux/files/usr/opt/virglrenderer-android/lib/libepoxy.so",
        "/data/data/com.termux/files/usr/lib/libepoxy.so",
        "libepoxy.so.0", "libepoxy.so", NULL
    };
    for (int i = 0; epoxy_paths[i] && !g_vr.lib_epoxy; i++) {
        g_vr.lib_epoxy = dlopen(epoxy_paths[i], RTLD_NOW | RTLD_GLOBAL);
    }
    if (env_lib && env_lib[0]) {
        g_vr.lib_vr = dlopen(env_lib, RTLD_NOW | RTLD_LOCAL);
    }
    const char *vr_paths[] = {
        "/data/data/com.termux/files/usr/opt/virglrenderer-android/lib/libvirglrenderer.so",
        "/data/data/com.termux/files/usr/lib/libvirglrenderer.so",
        "libvirglrenderer.so.1", "libvirglrenderer.so", NULL
    };
    for (int i = 0; vr_paths[i] && !g_vr.lib_vr; i++) {
        g_vr.lib_vr = dlopen(vr_paths[i], RTLD_NOW | RTLD_LOCAL);
    }
    if (!g_vr.lib_vr) {
        if (g_vr_verbose) fprintf(stderr, "[uproot-gpud] vdrm: libvirglrenderer.so not found (%s)\n", dlerror());
        return -1;
    }
#define VSYM(field, name) *(void **)(&g_vr.field) = dlsym(g_vr.lib_vr, name)
    VSYM(init, "virgl_renderer_init");
    VSYM(cleanup, "virgl_renderer_cleanup");
    VSYM(poll, "virgl_renderer_poll");
    VSYM(get_cap_set, "virgl_renderer_get_cap_set");
    VSYM(fill_caps, "virgl_renderer_fill_caps");
    VSYM(ctx_create, "virgl_renderer_context_create");
    VSYM(ctx_create_flags, "virgl_renderer_context_create_with_flags");
    VSYM(ctx_destroy, "virgl_renderer_context_destroy");
    VSYM(ctx_get_poll_fd, "virgl_renderer_context_get_poll_fd");
    VSYM(ctx_poll, "virgl_renderer_context_poll");
    VSYM(ctx_attach_res, "virgl_renderer_ctx_attach_resource");
    VSYM(ctx_detach_res, "virgl_renderer_ctx_detach_resource");
    VSYM(res_create, "virgl_renderer_resource_create");
    VSYM(res_attach_iov, "virgl_renderer_resource_attach_iov");
    VSYM(res_detach_iov, "virgl_renderer_resource_detach_iov");
    VSYM(res_create_blob, "virgl_renderer_resource_create_blob");
    VSYM(res_export_blob, "virgl_renderer_resource_export_blob");
    VSYM(res_map, "virgl_renderer_resource_map");
    VSYM(res_unmap, "virgl_renderer_resource_unmap");
    VSYM(res_unref, "virgl_renderer_resource_unref");
    VSYM(submit_cmd, "virgl_renderer_submit_cmd");
    VSYM(create_fence, "virgl_renderer_create_fence");
    VSYM(ctx_create_fence, "virgl_renderer_context_create_fence");
    VSYM(transfer_write_iov, "virgl_renderer_transfer_write_iov");
    VSYM(transfer_read_iov, "virgl_renderer_transfer_read_iov");
#undef VSYM
    if (!g_vr.init || !g_vr.cleanup || !g_vr.get_cap_set || !g_vr.fill_caps ||
        !g_vr.res_create || !g_vr.submit_cmd) {
        if (g_vr_verbose) fprintf(stderr, "[uproot-gpud] vdrm: missing core virglrenderer symbols\n");
        return -1;
    }
    return 0;
}

static uint32_t probe_nonzero_capset(uint32_t cid) {
    uint32_t mv = 0, ms = 0;
    g_vr.get_cap_set(cid, &mv, &ms);
    if (ms == 0 || ms > 65536U) return 0;
    uint8_t *tmp = (uint8_t *)calloc(1, ms);
    if (!tmp) return 0;
    g_vr.fill_caps(cid, mv, tmp);
    int nz = 0;
    for (uint32_t i = 0; i < ms; i++) {
        if (tmp[i] != 0) { nz = 1; break; }
    }
    free(tmp);
    return nz ? (1U << cid) : 0U;
}

static void *vr_worker_main(void *arg) {
    vr_init_sync_t *isync = (vr_init_sync_t *)arg;
    memset(&g_vr_cb, 0, sizeof(g_vr_cb));
    g_vr_cb.version = 3;
    g_vr_cb.write_fence = on_vr_write_fence;
    g_vr_cb.get_drm_fd = on_vr_get_drm_fd;
    g_vr_cb.write_context_fence = on_vr_write_context_fence;

    int rc = -1;
    uint32_t want_virgl = (g_vr_req_mode & UGPU_VDRM_CAP_VIRGL) != 0U;
    uint32_t want_venus = (g_vr_req_mode & UGPU_VDRM_CAP_VENUS) != 0U;

    /* Try-Native-First capability ladder: combined -> virgl-only -> venus-only */
    if (want_virgl && want_venus) {
        int fl = VR_USE_EGL | VR_USE_GLES | VR_USE_SURFACELESS | VR_USE_EXTERNAL_BLOB |
                 VR_VENUS | VR_ASYNC_FENCE_CB | VR_RENDER_SERVER;
        rc = g_vr.init(&vr_cookie_sentinel, fl, &g_vr_cb);
    }
    if (rc != 0 && want_virgl) {
        int fl = VR_USE_EGL | VR_USE_GLES | VR_USE_SURFACELESS | VR_USE_EXTERNAL_BLOB | VR_ASYNC_FENCE_CB;
        rc = g_vr.init(&vr_cookie_sentinel, fl, &g_vr_cb);
    }
    if (rc != 0 && want_venus) {
        int fl = VR_USE_SURFACELESS | VR_USE_EXTERNAL_BLOB | VR_VENUS | VR_NO_VIRGL |
                 VR_ASYNC_FENCE_CB | VR_RENDER_SERVER;
        rc = g_vr.init(&vr_cookie_sentinel, fl, &g_vr_cb);
    }

    uint32_t capmask = 0;
    if (rc == 0) {
        if (want_virgl) {
            capmask |= probe_nonzero_capset(VR_CAPSET_VIRGL);
            capmask |= probe_nonzero_capset(VR_CAPSET_VIRGL2);
        }
        if (want_venus) {
            capmask |= probe_nonzero_capset(VR_CAPSET_VENUS);
        }
        if (g_vr_verbose) {
            fprintf(stderr, "[uproot-gpud] vdrm: virglrenderer READY capset_mask=0x%x (virgl=%d virgl2=%d venus=%d)\n",
                    capmask,
                    (capmask >> VR_CAPSET_VIRGL) & 1U,
                    (capmask >> VR_CAPSET_VIRGL2) & 1U,
                    (capmask >> VR_CAPSET_VENUS) & 1U);
        }
    }

    pthread_mutex_lock(&isync->mtx);
    isync->ok = (rc == 0 && capmask != 0U) ? 1 : 0;
    isync->capsets = capmask;
    isync->ready = 1;
    pthread_cond_signal(&isync->cond);
    pthread_mutex_unlock(&isync->mtx);

    if (rc != 0 || capmask == 0U) {
        if (rc == 0) g_vr.cleanup(&vr_cookie_sentinel);
        return NULL;
    }

    /* Main virglrenderer service loop: drain work queue + poll context FDs + virgl_renderer_poll */
    while (!g_vr_stop) {
        vr_drain_queue();

        struct pollfd pfds[VDRM_MAX_CLIENTS + 1];
        uint32_t pctx[VDRM_MAX_CLIENTS + 1];
        int nfds = 0;
        pfds[nfds].fd = g_vr_wake_efd;
        pfds[nfds].events = POLLIN;
        pfds[nfds].revents = 0;
        pctx[nfds++] = 0;

        int has_active_ctx = 0;
        pthread_mutex_lock(&g_vdrm_state_mtx);
        for (int i = 0; i < VDRM_MAX_CLIENTS && nfds < VDRM_MAX_CLIENTS + 1; i++) {
            vdrm_client_t *cl = g_vdrm_clients[i];
            if (cl && cl->active && cl->ctx_created) {
                has_active_ctx = 1;
                if (g_vr.ctx_get_poll_fd) {
                    int pfd = g_vr.ctx_get_poll_fd(cl->ctx_id);
                    if (pfd >= 0) {
                        pfds[nfds].fd = pfd;
                        pfds[nfds].events = POLLIN;
                        pfds[nfds].revents = 0;
                        pctx[nfds++] = cl->ctx_id;
                    }
                }
            }
        }
        pthread_mutex_unlock(&g_vdrm_state_mtx);

        int need_poll = has_active_ctx || (g_vr_drain_polls > 0);
        int timeout_ms = need_poll ? 5 : 100;
        int pr = poll(pfds, (nfds_t)nfds, timeout_ms);
        if (pr > 0) {
            if (pfds[0].revents & POLLIN) {
                uint64_t val = 0;
                (void)read(g_vr_wake_efd, &val, sizeof(val));
            }
            for (int i = 1; i < nfds; i++) {
                if ((pfds[i].revents & (POLLIN | POLLHUP)) && g_vr.ctx_poll) {
                    g_vr.ctx_poll(pctx[i]);
                }
            }
        }
        if (need_poll && g_vr.poll) {
            g_vr.poll();
            if (!has_active_ctx && g_vr_drain_polls > 0) {
                g_vr_drain_polls--;
            }
        }
    }

    vr_drain_queue();
    g_vr.cleanup(&vr_cookie_sentinel);
    return NULL;
}

int ugpu_vdrm_host_init(uint32_t mode_mask, int verbose, uint32_t *out_capsets) {
    if (g_vr_inited) {
        if (out_capsets) *out_capsets = g_vr_capset_mask;
        return 0;
    }
    g_vr_verbose = verbose;
    g_vr_req_mode = mode_mask ? mode_mask : UGPU_VDRM_CAP_ALL;
    if (vr_load_libs() != 0) return -1;

    g_vr_wake_efd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
    if (g_vr_wake_efd < 0) return -1;
    g_vr_stop = 0;

    vr_init_sync_t isync;
    memset(&isync, 0, sizeof(isync));
    pthread_mutex_init(&isync.mtx, NULL);
    pthread_cond_init(&isync.cond, NULL);

    if (pthread_create(&g_vr_thread, NULL, vr_worker_main, &isync) != 0) {
        close(g_vr_wake_efd);
        g_vr_wake_efd = -1;
        return -1;
    }

    pthread_mutex_lock(&isync.mtx);
    while (!isync.ready) {
        pthread_cond_wait(&isync.cond, &isync.mtx);
    }
    pthread_mutex_unlock(&isync.mtx);
    pthread_cond_destroy(&isync.cond);
    pthread_mutex_destroy(&isync.mtx);

    if (!isync.ok) {
        pthread_join(g_vr_thread, NULL);
        close(g_vr_wake_efd);
        g_vr_wake_efd = -1;
        return -1;
    }
    g_vr_capset_mask = isync.capsets;
    g_vr_inited = 1;
    if (out_capsets) *out_capsets = g_vr_capset_mask;
    return 0;
}

void ugpu_vdrm_host_shutdown(void) {
    if (!g_vr_inited) return;
    g_vr_stop = 1;
    if (g_vr_wake_efd >= 0) {
        uint64_t one = 1ULL;
        (void)write(g_vr_wake_efd, &one, sizeof(one));
    }
    pthread_join(g_vr_thread, NULL);
    if (g_vr_wake_efd >= 0) {
        close(g_vr_wake_efd);
        g_vr_wake_efd = -1;
    }
    g_vr_inited = 0;
}

/* =========================================================================
 * 5. Socket Wire Helpers (with SCM_RIGHTS)
 * ========================================================================= */

static int recv_msg_exact(int fd, void *buf, size_t len, int *out_fd) {
    if (out_fd) *out_fd = -1;
    uint8_t *p = (uint8_t *)buf;
    size_t got = 0;
    int first = 1;
    while (got < len) {
        struct iovec iov = { p + got, len - got };
        char cbuf[CMSG_SPACE(sizeof(int) * 4)];
        struct msghdr msg;
        memset(&msg, 0, sizeof(msg));
        msg.msg_iov = &iov;
        msg.msg_iovlen = 1;
        if (first && out_fd) {
            msg.msg_control = cbuf;
            msg.msg_controllen = sizeof(cbuf);
        }
        ssize_t n = recvmsg(fd, &msg, MSG_CMSG_CLOEXEC);
        if (n < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        if (n == 0) return -1;
        if (first && out_fd) {
            first = 0;
            for (struct cmsghdr *cm = CMSG_FIRSTHDR(&msg); cm; cm = CMSG_NXTHDR(&msg, cm)) {
                if (cm->cmsg_level == SOL_SOCKET && cm->cmsg_type == SCM_RIGHTS) {
                    int cnt = (int)((cm->cmsg_len - CMSG_LEN(0)) / sizeof(int));
                    int *fds = (int *)CMSG_DATA(cm);
                    for (int i = 0; i < cnt; i++) {
                        if (*out_fd < 0) *out_fd = fds[i];
                        else close(fds[i]);
                    }
                }
            }
        }
        got += (size_t)n;
    }
    return 0;
}

static int send_reply_msg(int fd, int32_t err, const void *payload, uint32_t plen, int send_fd) {
    vdrm_rep_hdr_t hdr;
    hdr.err = err;
    hdr.flags = (send_fd >= 0) ? VDRM_MSG_HAS_FD : 0U;
    hdr.payload_len = plen;
    hdr.res0 = 0U;

    struct iovec iov[2];
    int iovcnt = 1;
    iov[0].iov_base = &hdr;
    iov[0].iov_len = sizeof(hdr);
    if (plen > 0 && payload) {
        iov[1].iov_base = (void *)(uintptr_t)payload;
        iov[1].iov_len = plen;
        iovcnt = 2;
    }
    char cbuf[CMSG_SPACE(sizeof(int))];
    struct msghdr msg;
    memset(&msg, 0, sizeof(msg));
    msg.msg_iov = iov;
    msg.msg_iovlen = (size_t)iovcnt;
    if (send_fd >= 0) {
        msg.msg_control = cbuf;
        msg.msg_controllen = sizeof(cbuf);
        struct cmsghdr *cm = CMSG_FIRSTHDR(&msg);
        cm->cmsg_level = SOL_SOCKET;
        cm->cmsg_type = SCM_RIGHTS;
        cm->cmsg_len = CMSG_LEN(sizeof(int));
        memcpy(CMSG_DATA(cm), &send_fd, sizeof(int));
    }

    size_t total = sizeof(hdr) + (size_t)plen;
    size_t sent = 0;
    while (sent < total) {
        ssize_t n = sendmsg(fd, &msg, MSG_NOSIGNAL);
        if (n < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        if (n == 0) return -1;
        sent += (size_t)n;
        /* Subsequent writes (if partial) must not resend SCM_RIGHTS */
        msg.msg_control = NULL;
        msg.msg_controllen = 0;
        if (sent < total) {
            if (sent < sizeof(hdr)) {
                iov[0].iov_base = (uint8_t *)&hdr + sent;
                iov[0].iov_len = sizeof(hdr) - sent;
            } else {
                size_t po = sent - sizeof(hdr);
                iov[0].iov_base = (uint8_t *)payload + po;
                iov[0].iov_len = plen - po;
                msg.msg_iovlen = 1;
            }
        }
    }
    return 0;
}

/* =========================================================================
 * 6. Per-Client BO & Context Management (Executed on virglrenderer Thread)
 * ========================================================================= */

static uint64_t align_page_u64(uint64_t sz) {
    uint64_t ps = (uint64_t)sysconf(_SC_PAGESIZE);
    if (ps < 4096ULL) ps = 4096ULL;
    if (sz == 0) return ps;
    return (sz + ps - 1ULL) & ~(ps - 1ULL);
}

static vdrm_bo_t *client_find_bo(vdrm_client_t *cl, uint32_t gem_handle) {
    if (!cl || gem_handle == 0) return NULL;
    for (uint32_t i = 0; i < cl->bo_cap; i++) {
        if (cl->bos[i].used && cl->bos[i].gem_handle == gem_handle) return &cl->bos[i];
    }
    return NULL;
}

static vdrm_bo_t *client_find_bo_by_offset(vdrm_client_t *cl, uint64_t mmap_offset) {
    if (!cl) return NULL;
    for (uint32_t i = 0; i < cl->bo_cap; i++) {
        if (cl->bos[i].used && mmap_offset >= cl->bos[i].mmap_offset &&
            mmap_offset < cl->bos[i].mmap_offset + cl->bos[i].size) {
            return &cl->bos[i];
        }
    }
    return NULL;
}

static vdrm_bo_t *client_alloc_bo_slot(vdrm_client_t *cl) {
    for (uint32_t i = 0; i < cl->bo_cap; i++) {
        if (!cl->bos[i].used) return &cl->bos[i];
    }
    if (cl->bo_cap >= VDRM_MAX_BOS) return NULL;
    uint32_t ncap = cl->bo_cap ? cl->bo_cap * 2U : 64U;
    if (ncap > VDRM_MAX_BOS) ncap = VDRM_MAX_BOS;
    vdrm_bo_t *nb = (vdrm_bo_t *)realloc(cl->bos, ncap * sizeof(vdrm_bo_t));
    if (!nb) return NULL;
    memset(nb + cl->bo_cap, 0, (ncap - cl->bo_cap) * sizeof(vdrm_bo_t));
    uint32_t idx = cl->bo_cap;
    cl->bos = nb;
    cl->bo_cap = ncap;
    return &cl->bos[idx];
}

static vdrm_shared_res_t *shared_res_find_by_id_vr(uint32_t res_handle) {
    for (uint32_t i = 0; i < g_shared_res_cap; i++) {
        if (g_shared_res[i].used && g_shared_res[i].res_handle == res_handle) return &g_shared_res[i];
    }
    return NULL;
}

static vdrm_shared_res_t *shared_res_find_by_ino_vr(dev_t dev, ino_t ino) {
    for (uint32_t i = 0; i < g_shared_res_cap; i++) {
        if (g_shared_res[i].used && g_shared_res[i].has_ino &&
            g_shared_res[i].st_dev == dev && g_shared_res[i].st_ino == ino) {
            return &g_shared_res[i];
        }
    }
    return NULL;
}

static vdrm_shared_res_t *shared_res_register_vr(
    uint32_t res_handle, int fd, uint64_t size, uint32_t blob_mem,
    struct iovec *iov, void *iov_map, uint64_t iov_map_sz,
    void *vr_map_ptr, uint64_t vr_map_size
) {
    vdrm_shared_res_t *slot = NULL;
    for (uint32_t i = 0; i < g_shared_res_cap; i++) {
        if (!g_shared_res[i].used) { slot = &g_shared_res[i]; break; }
    }
    if (!slot) {
        uint32_t ncap = g_shared_res_cap ? g_shared_res_cap * 2U : 128U;
        if (ncap > 16384U) return NULL;
        vdrm_shared_res_t *nr = (vdrm_shared_res_t *)realloc(g_shared_res, ncap * sizeof(vdrm_shared_res_t));
        if (!nr) return NULL;
        memset(nr + g_shared_res_cap, 0, (ncap - g_shared_res_cap) * sizeof(vdrm_shared_res_t));
        slot = &nr[g_shared_res_cap];
        g_shared_res = nr;
        g_shared_res_cap = ncap;
    }
    memset(slot, 0, sizeof(*slot));
    slot->used = 1;
    slot->res_handle = res_handle;
    slot->size = size;
    slot->blob_mem = blob_mem;
    slot->refcount = 1;
    slot->iov = iov;
    slot->iov_map = iov_map;
    slot->iov_map_sz = iov_map_sz;
    slot->vr_map_ptr = vr_map_ptr;
    slot->vr_map_size = vr_map_size;
    if (fd >= 0) {
        struct stat st;
        if (fstat(fd, &st) == 0) {
            slot->st_dev = st.st_dev;
            slot->st_ino = st.st_ino;
            slot->has_ino = 1;
        }
    }
    return slot;
}

static void shared_res_unref_vr(uint32_t res_handle) {
    vdrm_shared_res_t *sr = shared_res_find_by_id_vr(res_handle);
    if (!sr) {
        if (g_vr.res_unref) g_vr.res_unref(res_handle);
        return;
    }
    if (sr->refcount > 1U) {
        sr->refcount--;
        return;
    }
    if (sr->vr_map_ptr && g_vr.res_unmap) {
        (void)g_vr.res_unmap(sr->res_handle);
        sr->vr_map_ptr = NULL;
    }
    if (sr->iov && g_vr.res_detach_iov) {
        g_vr.res_detach_iov((int)sr->res_handle, NULL, NULL);
    }
    if (g_vr.res_unref) {
        g_vr.res_unref(sr->res_handle);
    }
    if (sr->iov) {
        free(sr->iov);
        sr->iov = NULL;
    }
    if (sr->iov_map && sr->iov_map != MAP_FAILED && sr->iov_map_sz > 0) {
        munmap(sr->iov_map, (size_t)sr->iov_map_sz);
        sr->iov_map = NULL;
    }
    sr->used = 0;
}

static void vr_attach_existing_bos_on_vr_thread(vdrm_client_t *cl) {
    if (!cl || !cl->ctx_created || !g_vr.ctx_attach_res) return;
    for (uint32_t i = 0; i < cl->bo_cap; i++) {
        vdrm_bo_t *bo = &cl->bos[i];
        if (bo->used && bo->has_vr_res && !bo->attached_ctx) {
            g_vr.ctx_attach_res((int)cl->ctx_id, (int)bo->res_handle);
            bo->attached_ctx = 1;
        }
    }
}

static void vr_ensure_default_ctx_on_vr_thread(vdrm_client_t *cl) {
    if (cl->ctx_created) return;
    char name[32];
    snprintf(name, sizeof(name), "uproot-%d", cl->guest_pid);
    int rc = -1;
    if (g_vr.ctx_create_flags && (g_vr_capset_mask & (1U << VR_CAPSET_VIRGL2))) {
        rc = g_vr.ctx_create_flags(cl->ctx_id, VR_CAPSET_VIRGL2, (uint32_t)strlen(name), name);
        if (rc == 0) cl->capset_id = VR_CAPSET_VIRGL2;
    }
    if (rc != 0 && g_vr.ctx_create) {
        rc = g_vr.ctx_create(cl->ctx_id, (uint32_t)strlen(name), name);
        if (rc == 0) cl->capset_id = VR_CAPSET_VIRGL;
    }
    if (rc == 0) {
        cl->ctx_created = 1;
        vr_attach_existing_bos_on_vr_thread(cl);
    }
}

static void vr_destroy_bo_on_vr_thread(vdrm_client_t *cl, vdrm_bo_t *bo) {
    if (!bo || !bo->used) return;
    if (bo->has_vr_res) {
        if (bo->attached_ctx && cl->ctx_created && g_vr.ctx_detach_res) {
            g_vr.ctx_detach_res((int)cl->ctx_id, (int)bo->res_handle);
        }
        bo->attached_ctx = 0;
        if (bo->shared_res) {
            shared_res_unref_vr(bo->res_handle);
            bo->iov = NULL;
            bo->host_ptr = NULL;
            bo->vr_map_ptr = NULL;
            bo->shared_res = 0;
        } else {
            if (bo->vr_map_ptr && g_vr.res_unmap) {
                (void)g_vr.res_unmap(bo->res_handle);
                bo->vr_map_ptr = NULL;
            }
            if (bo->iov && g_vr.res_detach_iov) {
                g_vr.res_detach_iov((int)bo->res_handle, NULL, NULL);
            }
            if (g_vr.res_unref) {
                g_vr.res_unref(bo->res_handle);
            }
        }
        bo->has_vr_res = 0;
    }
    if (bo->iov) {
        free(bo->iov);
        bo->iov = NULL;
    }
    if (bo->host_ptr && bo->host_ptr != MAP_FAILED) {
        munmap(bo->host_ptr, (size_t)bo->size);
        bo->host_ptr = NULL;
    }
    if (bo->fd >= 0) {
        close(bo->fd);
        bo->fd = -1;
    }
    bo->used = 0;
}

typedef struct {
    vdrm_client_t *cl;
    uint32_t       cap_set_id;
    uint32_t       cap_set_ver;
    uint32_t       size;
    uint8_t       *out_buf;
    int32_t        err;
} w_get_caps_t;

static void vr_do_get_caps(void *p) {
    w_get_caps_t *w = (w_get_caps_t *)p;
    uint32_t mv = 0, ms = 0;
    g_vr.get_cap_set(w->cap_set_id, &mv, &ms);
    if (ms == 0) { w->err = -EINVAL; return; }
    uint32_t alloc_sz = (ms > w->size) ? ms : w->size;
    uint8_t *tmp = (uint8_t *)calloc(1, alloc_sz);
    if (!tmp) { w->err = -ENOMEM; return; }
    uint32_t ver = (w->cap_set_ver <= mv) ? w->cap_set_ver : mv;
    g_vr.fill_caps(w->cap_set_id, ver, tmp);
    memcpy(w->out_buf, tmp, w->size);
    free(tmp);
    w->err = 0;
}

typedef struct {
    vdrm_client_t   *cl;
    vdrm_ctx_param_t *params;
    uint32_t         nparams;
    int32_t          err;
} w_ctx_init_t;

static void vr_do_ctx_init(void *p) {
    w_ctx_init_t *w = (w_ctx_init_t *)p;
    vdrm_client_t *cl = w->cl;
    if (cl->ctx_created) { w->err = -EEXIST; return; }

    uint32_t capset_id = VR_CAPSET_VIRGL2;
    uint64_t poll_mask = 0;
    for (uint32_t i = 0; i < w->nparams; i++) {
        if (w->params[i].param == VIRTGPU_CTX_PARAM_CAPSET_ID) {
            capset_id = (uint32_t)w->params[i].value;
        } else if (w->params[i].param == VIRTGPU_CTX_PARAM_POLL_RINGS_MASK) {
            poll_mask = w->params[i].value;
        }
    }
    if (capset_id >= 32U || !(g_vr_capset_mask & (1U << capset_id))) {
        w->err = -EINVAL;
        return;
    }
    char name[48];
    snprintf(name, sizeof(name), "uproot-%d-c%u", cl->guest_pid, capset_id);
    int rc = g_vr.ctx_create_flags
        ? g_vr.ctx_create_flags(cl->ctx_id, capset_id, (uint32_t)strlen(name), name)
        : g_vr.ctx_create(cl->ctx_id, (uint32_t)strlen(name), name);
    if (rc != 0) {
        if (g_vr_verbose) {
            fprintf(stderr, "[uproot-gpud] vdrm: ctx_init ctx=%u capset=%u failed rc=%d\n",
                    cl->ctx_id, capset_id, rc);
        }
        w->err = (rc < 0) ? rc : -EINVAL;
        return;
    }
    cl->ctx_created = 1;
    cl->capset_id = capset_id;
    cl->poll_rings_mask = poll_mask;
    vr_attach_existing_bos_on_vr_thread(cl);
    w->err = 0;
}

typedef struct {
    vdrm_client_t    *cl;
    vdrm_res_create_t rc;
    uint64_t          mmap_offset;
    int32_t           err;
} w_res_create_t;

static void vr_do_res_create(void *p) {
    w_res_create_t *w = (w_res_create_t *)p;
    vdrm_client_t *cl = w->cl;
    vr_ensure_default_ctx_on_vr_thread(cl);

    vdrm_bo_t *bo = client_alloc_bo_slot(cl);
    if (!bo) { w->err = -ENOMEM; return; }

    uint64_t bw = w->rc.width ? w->rc.width : 1ULL;
    uint64_t bh = w->rc.height ? w->rc.height : 1ULL;
    uint64_t bd = w->rc.depth ? w->rc.depth : 1ULL;
    uint64_t ba = w->rc.array_size ? w->rc.array_size : 1ULL;
    uint64_t min_sz = (w->rc.target == 0U) ? bw : (bw * bh * bd * ba * 4ULL);
    uint64_t req_sz = (w->rc.size >= min_sz) ? (uint64_t)w->rc.size : min_sz;
    uint64_t alloc_sz = align_page_u64(req_sz);

    int mfd = ugpu_create_memfd("vdrm_bo", (size_t)alloc_sz);
    if (mfd < 0) { w->err = -ENOMEM; return; }
    void *ptr = mmap(NULL, (size_t)alloc_sz, PROT_READ | PROT_WRITE, MAP_SHARED, mfd, 0);
    if (ptr == MAP_FAILED) { close(mfd); w->err = -ENOMEM; return; }

    uint32_t res_id = atomic_fetch_add(&g_next_res_id, 1U);
    vr_res_create_args_t args;
    args.handle = res_id;
    args.target = w->rc.target;
    args.format = w->rc.format;
    args.bind = w->rc.bind;
    args.width = w->rc.width;
    args.height = w->rc.height;
    args.depth = w->rc.depth;
    args.array_size = w->rc.array_size;
    args.last_level = w->rc.last_level;
    args.nr_samples = w->rc.nr_samples;
    args.flags = w->rc.flags;

    bo->iov = (struct iovec *)malloc(sizeof(struct iovec));
    if (!bo->iov) {
        munmap(ptr, (size_t)alloc_sz);
        close(mfd);
        w->err = -ENOMEM;
        return;
    }
    bo->iov->iov_base = ptr;
    bo->iov->iov_len = (size_t)alloc_sz;
    int rc = g_vr.res_create(&args, NULL, 0);
    if (rc == 0 && g_vr.res_attach_iov) {
        rc = g_vr.res_attach_iov((int)res_id, bo->iov, 1);
    }
    if (rc != 0) {
        if (g_vr_verbose) {
            fprintf(stderr, "[uproot-gpud] vdrm: res_create res=%u failed rc=%d\n", res_id, rc);
        }
        if (g_vr.res_unref) g_vr.res_unref(res_id);
        free(bo->iov);
        bo->iov = NULL;
        munmap(ptr, (size_t)alloc_sz);
        close(mfd);
        w->err = (rc < 0) ? rc : -EINVAL;
        return;
    }
    if (cl->ctx_created && g_vr.ctx_attach_res) {
        g_vr.ctx_attach_res((int)cl->ctx_id, (int)res_id);
        bo->attached_ctx = 1;
    }

    uint64_t slot = atomic_fetch_add(&g_next_mmap_slot, 1ULL);
    bo->used = 1;
    bo->gem_handle = ++cl->next_gem;
    bo->res_handle = res_id;
    bo->size = alloc_sz;
    bo->mmap_offset = slot << 32; /* Unique page-aligned 64-bit fake offset */
    bo->blob_mem = 0;
    bo->handle_refs = 1;
    bo->fd = mfd;
    bo->host_ptr = ptr;
    bo->vr_map_ptr = NULL;
    bo->has_vr_res = 1;
    bo->shadow_sync = 0;
    if (shared_res_register_vr(res_id, mfd, alloc_sz, 0U, bo->iov, ptr, alloc_sz, NULL, 0ULL)) {
        bo->shared_res = 1;
    }

    w->rc.bo_handle = bo->gem_handle;
    w->rc.res_handle = bo->res_handle;
    w->rc.size = (uint32_t)alloc_sz;
    if (w->rc.stride == 0 && w->rc.width > 0) w->rc.stride = w->rc.width * 4U;
    w->mmap_offset = bo->mmap_offset;
    w->err = 0;
}

typedef struct {
    vdrm_client_t              *cl;
    vdrm_res_create_blob_req_t  req;
    const void                 *cmd;
    vdrm_res_create_blob_rep_t  rep;
    int32_t                     err;
} w_res_create_blob_t;

static void vr_do_res_create_blob(void *p) {
    w_res_create_blob_t *w = (w_res_create_blob_t *)p;
    vdrm_client_t *cl = w->cl;
    vr_ensure_default_ctx_on_vr_thread(cl);
    if (!g_vr.res_create_blob) { w->err = -ENOSYS; return; }

    /* Submit embedded blob setup command first (Venus vkAllocateMemory/AssignResourceId) */
    if (w->req.cmd_size > 0 && w->cmd) {
        int sr = g_vr.submit_cmd((void *)(uintptr_t)w->cmd, (int)cl->ctx_id, (int)(w->req.cmd_size / 4U));
        if (sr != 0) {
            w->err = (sr < 0) ? sr : -EINVAL;
            return;
        }
    }

    vdrm_bo_t *bo = client_alloc_bo_slot(cl);
    if (!bo) { w->err = -ENOMEM; return; }
    memset(bo, 0, sizeof(*bo));
    bo->fd = -1;

    uint64_t alloc_sz = align_page_u64(w->req.size);
    uint32_t res_id = atomic_fetch_add(&g_next_res_id, 1U);

    int need_guest_iov = (w->req.blob_mem == VR_BLOB_MEM_GUEST ||
                          w->req.blob_mem == VR_BLOB_MEM_HOST3D_GUEST);
    if (need_guest_iov) {
        bo->fd = ugpu_create_memfd("vdrm_blob", (size_t)alloc_sz);
        if (bo->fd < 0) { w->err = -ENOMEM; return; }
        bo->host_ptr = mmap(NULL, (size_t)alloc_sz, PROT_READ | PROT_WRITE, MAP_SHARED, bo->fd, 0);
        if (bo->host_ptr == MAP_FAILED) {
            close(bo->fd); bo->fd = -1; bo->host_ptr = NULL;
            w->err = -ENOMEM;
            return;
        }
        bo->iov = (struct iovec *)malloc(sizeof(struct iovec));
        if (!bo->iov) {
            munmap(bo->host_ptr, (size_t)alloc_sz); bo->host_ptr = NULL;
            close(bo->fd); bo->fd = -1;
            w->err = -ENOMEM;
            return;
        }
        bo->iov->iov_base = bo->host_ptr;
        bo->iov->iov_len = (size_t)alloc_sz;
    }

    vr_res_create_blob_args_t bargs;
    memset(&bargs, 0, sizeof(bargs));
    bargs.res_handle = res_id;
    bargs.ctx_id = cl->ctx_id;
    bargs.blob_mem = w->req.blob_mem;
    bargs.blob_flags = w->req.blob_flags;
    bargs.blob_id = w->req.blob_id;
    bargs.size = alloc_sz;
    bargs.iovecs = need_guest_iov ? bo->iov : NULL;
    bargs.num_iovs = need_guest_iov ? 1U : 0U;

    int rc = g_vr.res_create_blob(&bargs);
    if (rc != 0) {
        if (g_vr_verbose) {
            fprintf(stderr, "[uproot-gpud] vdrm: blob res=%u mem=%u bid=%llu failed rc=%d\n",
                    res_id, w->req.blob_mem, (unsigned long long)w->req.blob_id, rc);
        }
        if (bo->iov) { free(bo->iov); bo->iov = NULL; }
        if (bo->host_ptr) { munmap(bo->host_ptr, (size_t)alloc_sz); bo->host_ptr = NULL; }
        if (bo->fd >= 0) { close(bo->fd); bo->fd = -1; }
        w->err = (rc < 0) ? rc : -EINVAL;
        return;
    }

    /* For mappable HOST3D blobs, try true zero-copy export_blob FD first, then resource_map bridge */
    if (!need_guest_iov && (w->req.blob_flags & VR_BLOB_FLAG_MAPPABLE)) {
        int got_fd = 0;
        if (g_vr.res_export_blob) {
            uint32_t fd_type = 0;
            int efd = -1;
            int erc = g_vr.res_export_blob(res_id, &fd_type, &efd);
            if (erc == 0 && efd >= 0) {
                if (fd_type == VR_FD_DMABUF || fd_type == VR_FD_SHM || fd_type == VR_FD_OPAQUE) {
                    void *probe = mmap(NULL, 4096, PROT_READ | PROT_WRITE, MAP_SHARED, efd, 0);
                    if (probe != MAP_FAILED) {
                        munmap(probe, 4096);
                        bo->fd = efd;
                        got_fd = 1;
                    } else {
                        close(efd);
                    }
                } else {
                    close(efd);
                }
            }
        }
        if (!got_fd && g_vr.res_map) {
            void *vmap = NULL;
            uint64_t vsz = 0;
            int mrc = g_vr.res_map(res_id, &vmap, &vsz);
            if (mrc == 0 && vmap != NULL) {
                bo->vr_map_ptr = vmap;
                bo->vr_map_size = (vsz > 0 && vsz < alloc_sz) ? vsz : alloc_sz;
                bo->fd = ugpu_create_memfd("vdrm_h3d", (size_t)alloc_sz);
                if (bo->fd >= 0) {
                    bo->host_ptr = mmap(NULL, (size_t)alloc_sz, PROT_READ | PROT_WRITE, MAP_SHARED, bo->fd, 0);
                    if (bo->host_ptr != MAP_FAILED) {
                        bo->shadow_sync = 1;
                        memcpy(bo->host_ptr, bo->vr_map_ptr, (size_t)bo->vr_map_size);
                        got_fd = 1;
                    } else {
                        close(bo->fd); bo->fd = -1; bo->host_ptr = NULL;
                    }
                }
            }
        }
        if (!got_fd) {
            /* Last-resort local memfd so guest mmap never fails with ENODEV */
            bo->fd = ugpu_create_memfd("vdrm_fb", (size_t)alloc_sz);
        }
    }

    if (cl->ctx_created && g_vr.ctx_attach_res) {
        g_vr.ctx_attach_res((int)cl->ctx_id, (int)res_id);
        bo->attached_ctx = 1;
    }

    uint64_t slot = atomic_fetch_add(&g_next_mmap_slot, 1ULL);
    bo->used = 1;
    bo->gem_handle = ++cl->next_gem;
    bo->res_handle = res_id;
    bo->size = alloc_sz;
    bo->mmap_offset = slot << 32;
    bo->blob_mem = w->req.blob_mem;
    bo->handle_refs = 1;
    bo->has_vr_res = 1;
    if (shared_res_register_vr(res_id, bo->fd, alloc_sz, w->req.blob_mem,
                               bo->iov, bo->host_ptr, bo->host_ptr ? alloc_sz : 0ULL,
                               bo->vr_map_ptr, bo->vr_map_size)) {
        bo->shared_res = 1;
    }

    w->rep.bo_handle = bo->gem_handle;
    w->rep.res_handle = bo->res_handle;
    w->rep.size = alloc_sz;
    w->rep.mmap_offset = bo->mmap_offset;
    w->err = 0;
}

static void sync_client_shadow_bos(vdrm_client_t *cl, int guest_to_host) {
    for (uint32_t i = 0; i < cl->bo_cap; i++) {
        vdrm_bo_t *bo = &cl->bos[i];
        if (bo->used && bo->shadow_sync && bo->host_ptr && bo->vr_map_ptr && bo->vr_map_size > 0) {
            if (guest_to_host) memcpy(bo->vr_map_ptr, bo->host_ptr, (size_t)bo->vr_map_size);
            else memcpy(bo->host_ptr, bo->vr_map_ptr, (size_t)bo->vr_map_size);
        }
    }
}

typedef struct {
    vdrm_client_t          *cl;
    vdrm_execbuf_req_t      req;
    const uint32_t         *bo_handles;
    const vdrm_execbuf_syncobj_t *out_syncs;
    const void             *cmd;
    int                     want_out_fence;
    int                     out_fence_fd;
    int32_t                 err;
} w_execbuf_t;

static void vr_do_execbuf(void *p) {
    w_execbuf_t *w = (w_execbuf_t *)p;
    vdrm_client_t *cl = w->cl;
    vr_ensure_default_ctx_on_vr_thread(cl);
    w->out_fence_fd = -1;

    sync_client_shadow_bos(cl, 1);

    /* Ensure referenced BOs are attached to this context */
    if (cl->ctx_created && g_vr.ctx_attach_res) {
        for (uint32_t i = 0; i < w->req.num_bo_handles; i++) {
            vdrm_bo_t *bo = client_find_bo(cl, w->bo_handles[i]);
            if (bo && bo->has_vr_res && !bo->attached_ctx) {
                g_vr.ctx_attach_res((int)cl->ctx_id, (int)bo->res_handle);
                bo->attached_ctx = 1;
            }
        }
    }

    if (w->req.cmd_size > 0 && w->cmd) {
        int sr = g_vr.submit_cmd((void *)(uintptr_t)w->cmd, (int)cl->ctx_id, (int)(w->req.cmd_size / 4U));
        if (sr != 0) {
            w->err = (sr < 0) ? sr : -EINVAL;
            return;
        }
    }

    /* Create fence whenever out_fence, out_syncobjs, BOs, or ring polling needs completion tracking */
    uint32_t ring_idx = (w->req.flags & VIRTGPU_EXECBUF_RING_IDX) ? w->req.ring_idx : 0U;
    int need_fence = (w->want_out_fence || w->req.num_out_syncobjs > 0 || w->req.num_bo_handles > 0 ||
                      (ring_idx < 64U && ((cl->poll_rings_mask >> ring_idx) & 1ULL)));

    if (need_fence) {
        uint64_t fid = atomic_fetch_add(&g_next_fence_id, 1ULL);
        int out_efd = -1;
        if (w->want_out_fence) {
            out_efd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
            if (out_efd >= 0) w->out_fence_fd = dup(out_efd);
        }

        int use_ctx_fence = (cl->capset_id == VR_CAPSET_VENUS && g_vr.ctx_create_fence != NULL);
        pthread_mutex_lock(&g_vdrm_state_mtx);
        vdrm_fence_t *slot = NULL;
        for (int i = 0; i < VDRM_MAX_FENCES; i++) {
            if (!g_vdrm_fences[i].used || g_vdrm_fences[i].signaled) {
                slot = &g_vdrm_fences[i];
                break;
            }
        }
        if (slot) {
            if (slot->used && slot->out_efd >= 0) close(slot->out_efd);
            memset(slot, 0, sizeof(*slot));
            slot->used = 1;
            slot->fence_id = fid;
            slot->ctx_id = use_ctx_fence ? cl->ctx_id : 0U;
            slot->ring_idx = use_ctx_fence ? ring_idx : 0U;
            slot->signaled = 0;
            slot->out_efd = out_efd;
            slot->client = cl;
            uint32_t nos = w->req.num_out_syncobjs;
            if (nos > 8U) nos = 8U;
            slot->num_out_syncobjs = nos;
            for (uint32_t i = 0; i < nos; i++) {
                slot->out_sync_handles[i] = w->out_syncs[i].handle;
                slot->out_sync_points[i] = w->out_syncs[i].point;
            }
        } else if (out_efd >= 0) {
            uint64_t one = 1ULL;
            (void)write(out_efd, &one, sizeof(one));
            close(out_efd);
        }
        pthread_mutex_unlock(&g_vdrm_state_mtx);

        for (uint32_t i = 0; i < w->req.num_bo_handles; i++) {
            vdrm_bo_t *bo = client_find_bo(cl, w->bo_handles[i]);
            if (bo) bo->last_fence_id = fid;
        }

        int frc = 0;
        if (use_ctx_fence) {
            frc = g_vr.ctx_create_fence(cl->ctx_id, 0U, ring_idx, fid);
        } else if (g_vr.create_fence) {
            frc = g_vr.create_fence((int)(uint32_t)fid, 0U);
        } else {
            frc = -1;
        }
        if (frc != 0 && slot) {
            pthread_mutex_lock(&g_vdrm_state_mtx);
            signal_fence_locked(slot);
            pthread_cond_broadcast(&g_vdrm_fence_cond);
            pthread_mutex_unlock(&g_vdrm_state_mtx);
        }
        if (g_vr.poll) g_vr.poll();
        if (cl->ctx_created && g_vr.ctx_poll) g_vr.ctx_poll(cl->ctx_id);
    }

    sync_client_shadow_bos(cl, 0);
    w->err = 0;
}

typedef struct {
    vdrm_client_t     *cl;
    vdrm_transfer_req_t req;
    int                to_host;
    int32_t            err;
} w_transfer_t;

static void vr_do_transfer(void *p) {
    w_transfer_t *w = (w_transfer_t *)p;
    vdrm_client_t *cl = w->cl;
    vr_ensure_default_ctx_on_vr_thread(cl);
    vdrm_bo_t *bo = client_find_bo(cl, w->req.bo_handle);
    if (!bo || !bo->has_vr_res) { w->err = -ENOENT; return; }
    vr_box_t box = { w->req.x, w->req.y, w->req.z, w->req.w, w->req.h, w->req.d };
    int rc = 0;
    if (w->to_host) {
        if (bo->shadow_sync && bo->host_ptr && bo->vr_map_ptr) {
            memcpy(bo->vr_map_ptr, bo->host_ptr, (size_t)bo->vr_map_size);
        } else if (g_vr.transfer_write_iov) {
            rc = g_vr.transfer_write_iov(bo->res_handle, cl->ctx_id, (int)w->req.level,
                                         w->req.stride, w->req.layer_stride, &box,
                                         w->req.offset, NULL, 0);
        }
    } else {
        if (bo->shadow_sync && bo->host_ptr && bo->vr_map_ptr) {
            memcpy(bo->host_ptr, bo->vr_map_ptr, (size_t)bo->vr_map_size);
        } else if (g_vr.transfer_read_iov) {
            rc = g_vr.transfer_read_iov(bo->res_handle, cl->ctx_id, w->req.level,
                                        w->req.stride, w->req.layer_stride, &box,
                                        w->req.offset, NULL, 0);
        }
    }
    w->err = (rc == 0) ? 0 : ((rc < 0) ? rc : -EIO);
}

typedef struct {
    vdrm_client_t *cl;
    uint32_t       bo_handle;
    uint32_t       flags;
    int32_t        err;
} w_wait_t;

static void vr_do_poll_once(void *p) {
    vdrm_client_t *cl = (vdrm_client_t *)p;
    if (g_vr.poll) g_vr.poll();
    if (cl->ctx_created && g_vr.ctx_poll) g_vr.ctx_poll(cl->ctx_id);
    sync_client_shadow_bos(cl, 0);
}

typedef struct {
    vdrm_client_t *cl;
    uint32_t       gem_handle;
    int32_t        err;
} w_gem_close_t;

static void vr_do_gem_close(void *p) {
    w_gem_close_t *w = (w_gem_close_t *)p;
    vdrm_bo_t *bo = client_find_bo(w->cl, w->gem_handle);
    if (!bo) { w->err = -ENOENT; return; }
    if (bo->handle_refs > 1U) {
        bo->handle_refs--;
        w->err = 0;
        return;
    }
    vr_destroy_bo_on_vr_thread(w->cl, bo);
    w->err = 0;
}

typedef struct {
    vdrm_client_t *cl;
    uint32_t       gem_handle;
    int            out_fd;
    int32_t        err;
} w_prime_export_t;

static void vr_do_prime_export(void *p) {
    w_prime_export_t *w = (w_prime_export_t *)p;
    w->out_fd = -1;
    vdrm_bo_t *bo = client_find_bo(w->cl, w->gem_handle);
    if (!bo) { w->err = -ENOENT; return; }
    if (bo->fd < 0 && bo->has_vr_res) {
        /* Shareable GPU-only blob without prior mappable FD: allocate a 4 KiB identity memfd token */
        int mfd = ugpu_create_memfd("vdrm_share", 4096);
        if (mfd < 0) { w->err = -ENOMEM; return; }
        bo->fd = mfd;
        vdrm_shared_res_t *sr = shared_res_find_by_id_vr(bo->res_handle);
        if (sr && !sr->has_ino) {
            struct stat st;
            if (fstat(mfd, &st) == 0) {
                sr->st_dev = st.st_dev;
                sr->st_ino = st.st_ino;
                sr->has_ino = 1;
            }
        }
    }
    if (bo->fd < 0) { w->err = -ENOENT; return; }
    w->out_fd = dup(bo->fd);
    w->err = (w->out_fd >= 0) ? 0 : -errno;
}

typedef struct {
    vdrm_client_t   *cl;
    int              in_fd;
    vdrm_prime_rep_t rep;
    int32_t          err;
} w_prime_import_t;

static void vr_do_prime_import(void *p) {
    w_prime_import_t *w = (w_prime_import_t *)p;
    vdrm_client_t *cl = w->cl;
    if (w->in_fd < 0) { w->err = -EBADF; return; }
    struct stat st_in;
    if (fstat(w->in_fd, &st_in) != 0) { w->err = -EBADF; return; }

    /* 1. Same-client dedup by (st_dev, st_ino): return existing GEM handle & bump handle_refs */
    for (uint32_t i = 0; i < cl->bo_cap; i++) {
        if (cl->bos[i].used && cl->bos[i].fd >= 0) {
            struct stat st_b;
            if (fstat(cl->bos[i].fd, &st_b) == 0 &&
                st_b.st_dev == st_in.st_dev && st_b.st_ino == st_in.st_ino) {
                cl->bos[i].handle_refs++;
                w->rep.handle = cl->bos[i].gem_handle;
                w->rep.flags = 0;
                w->rep.mmap_offset = cl->bos[i].mmap_offset;
                w->rep.size = cl->bos[i].size;
                w->err = 0;
                return;
            }
        }
    }

    /* 2. Cross-process VDRM resource match in g_shared_res (Wayland/GBM/compositor zero-copy sharing!) */
    vdrm_shared_res_t *sr = shared_res_find_by_ino_vr(st_in.st_dev, st_in.st_ino);
    if (sr) {
        vdrm_bo_t *bo = client_alloc_bo_slot(cl);
        if (!bo) { w->err = -ENOMEM; return; }
        memset(bo, 0, sizeof(*bo));
        uint64_t slot = atomic_fetch_add(&g_next_mmap_slot, 1ULL);
        sr->refcount++;
        bo->used = 1;
        bo->gem_handle = ++cl->next_gem;
        bo->res_handle = sr->res_handle;
        bo->size = sr->size;
        bo->mmap_offset = slot << 32;
        bo->blob_mem = sr->blob_mem;
        bo->handle_refs = 1;
        bo->fd = w->in_fd;
        w->in_fd = -1; /* ownership transferred to BO */
        bo->host_ptr = sr->iov_map;
        bo->vr_map_ptr = sr->vr_map_ptr;
        bo->vr_map_size = sr->vr_map_size;
        bo->iov = sr->iov;
        bo->has_vr_res = 1;
        bo->shared_res = 1;
        bo->shadow_sync = (sr->vr_map_ptr != NULL);
        if (cl->ctx_created && g_vr.ctx_attach_res) {
            g_vr.ctx_attach_res((int)cl->ctx_id, (int)bo->res_handle);
            bo->attached_ctx = 1;
        }
        w->rep.handle = bo->gem_handle;
        w->rep.flags = 0;
        w->rep.mmap_offset = bo->mmap_offset;
        w->rep.size = bo->size;
        w->err = 0;
        return;
    }

    /* 3. External/guest-allocated DMA-BUF/memfd (not created via VDRM) */
    size_t fsz = ugpu_fd_size(w->in_fd);
    if (fsz == 0) fsz = (size_t)st_in.st_size;
    if (fsz == 0) fsz = 4096;
    uint64_t alloc_sz = align_page_u64((uint64_t)fsz);
    vdrm_bo_t *bo = client_alloc_bo_slot(cl);
    if (!bo) { w->err = -ENOMEM; return; }
    memset(bo, 0, sizeof(*bo));
    uint64_t slot = atomic_fetch_add(&g_next_mmap_slot, 1ULL);
    bo->used = 1;
    bo->gem_handle = ++cl->next_gem;
    bo->res_handle = atomic_fetch_add(&g_next_res_id, 1U);
    bo->size = alloc_sz;
    bo->mmap_offset = slot << 32;
    bo->handle_refs = 1;
    bo->fd = w->in_fd;
    w->in_fd = -1;
    w->rep.handle = bo->gem_handle;
    w->rep.flags = 0;
    w->rep.mmap_offset = bo->mmap_offset;
    w->rep.size = bo->size;
    w->err = 0;
}

static void vr_do_client_cleanup(void *p) {
    vdrm_client_t *cl = (vdrm_client_t *)p;
    for (uint32_t i = 0; i < cl->bo_cap; i++) {
        if (cl->bos[i].used) vr_destroy_bo_on_vr_thread(cl, &cl->bos[i]);
    }
    if (cl->ctx_created && g_vr.ctx_destroy) {
        g_vr.ctx_destroy(cl->ctx_id);
        cl->ctx_created = 0;
    }
    if (g_vr.poll) {
        g_vr.poll();
        g_vr_drain_polls = 25;
    }
}

/* =========================================================================
 * 7. Syncobj Operations
 * ========================================================================= */

static vdrm_syncobj_t *find_syncobj_locked(vdrm_client_t *cl, uint32_t handle) {
    for (int i = 0; i < VDRM_MAX_SYNCOBJS; i++) {
        if (cl->syncobjs[i].used && cl->syncobjs[i].handle == handle) return &cl->syncobjs[i];
    }
    return NULL;
}

static int syncobj_wait_check_locked(
    vdrm_client_t *cl, const uint32_t *handles, const uint64_t *points,
    uint32_t cnt, uint32_t flags, uint32_t *first_sig
) {
    int wait_all = (flags & DRM_SYNCOBJ_WAIT_FLAGS_WAIT_ALL) != 0U;
    uint32_t done_cnt = 0;
    uint32_t first = 0;
    int got_first = 0;
    for (uint32_t i = 0; i < cnt; i++) {
        vdrm_syncobj_t *so = find_syncobj_locked(cl, handles[i]);
        if (!so) return -ENOENT;
        uint64_t need = (points && points[i] > 0ULL) ? points[i] : 1ULL;
        if (so->point >= need) {
            if (!got_first) { first = i; got_first = 1; }
            done_cnt++;
        }
    }
    if ((wait_all && done_cnt == cnt) || (!wait_all && done_cnt > 0)) {
        if (first_sig) *first_sig = first;
        return 1;
    }
    return 0;
}

static int32_t handle_syncobj_wait(
    vdrm_client_t *cl, const vdrm_syncobj_wait_req_t *req,
    const uint32_t *handles, const uint64_t *points, uint32_t *out_first
) {
    if (req->count_handles == 0) return 0;
    struct timespec now;
    clock_gettime(CLOCK_MONOTONIC, &now);
    int64_t now_ns = (int64_t)now.tv_sec * 1000000000LL + (int64_t)now.tv_nsec;
    int64_t deadline = req->timeout_nsec;

    for (;;) {
        vr_run_sync(vr_do_poll_once, cl);
        pthread_mutex_lock(&g_vdrm_state_mtx);
        int st = syncobj_wait_check_locked(cl, handles, points, req->count_handles, req->flags, out_first);
        if (st < 0) { pthread_mutex_unlock(&g_vdrm_state_mtx); return st; }
        if (st > 0) { pthread_mutex_unlock(&g_vdrm_state_mtx); return 0; }
        clock_gettime(CLOCK_MONOTONIC, &now);
        now_ns = (int64_t)now.tv_sec * 1000000000LL + (int64_t)now.tv_nsec;
        if (deadline <= 0 || now_ns >= deadline) {
            pthread_mutex_unlock(&g_vdrm_state_mtx);
            return -ETIME;
        }
        int64_t rem = deadline - now_ns;
        if (rem > 5000000LL) rem = 5000000LL; /* re-poll virglrenderer every 5ms */
        struct timespec ts;
        clock_gettime(CLOCK_REALTIME, &ts);
        ts.tv_nsec += rem;
        while (ts.tv_nsec >= 1000000000L) { ts.tv_sec++; ts.tv_nsec -= 1000000000L; }
        pthread_cond_timedwait(&g_vdrm_fence_cond, &g_vdrm_state_mtx, &ts);
        pthread_mutex_unlock(&g_vdrm_state_mtx);
    }
}

/* =========================================================================
 * 8. Per-Client Socket Dispatch Loop
 * ========================================================================= */

void ugpu_vdrm_client_main(int cfd) {
    /* Read remaining bytes of vdrm_hello_req_t (magic already verified or read full) */
    vdrm_hello_req_t hello;
    int ev_pipe_fd = -1;
    if (recv_msg_exact(cfd, &hello, sizeof(hello), &ev_pipe_fd) != 0 ||
        hello.magic != UGPU_VDRM_MAGIC) {
        if (ev_pipe_fd >= 0) close(ev_pipe_fd);
        close(cfd);
        return;
    }

    if (!g_vr_inited) {
        if (ugpu_vdrm_host_init(UGPU_VDRM_CAP_ALL, g_vr_verbose, NULL) != 0) {
            (void)send_reply_msg(cfd, -ENODEV, NULL, 0, -1);
            if (ev_pipe_fd >= 0) close(ev_pipe_fd);
            close(cfd);
            return;
        }
    }

    if (ev_pipe_fd >= 0) {
        int fl = fcntl(ev_pipe_fd, F_GETFL, 0);
        if (fl >= 0) fcntl(ev_pipe_fd, F_SETFL, fl | O_NONBLOCK);
    }

    vdrm_client_t *cl = (vdrm_client_t *)calloc(1, sizeof(*cl));
    if (!cl) {
        (void)send_reply_msg(cfd, -ENOMEM, NULL, 0, -1);
        if (ev_pipe_fd >= 0) close(ev_pipe_fd);
        close(cfd);
        return;
    }
    cl->active = 1;
    cl->sock_fd = cfd;
    cl->event_pipe_wfd = ev_pipe_fd;
    cl->guest_pid = hello.guest_pid;
    cl->ctx_id = atomic_fetch_add(&g_next_ctx_id, 1U);
    for (int i = 0; i < VDRM_MAX_SYNCOBJS; i++) cl->syncobjs[i].ev_fd = -1;
    pthread_mutex_init(&cl->mtx, NULL);
    pthread_cond_init(&cl->cond, NULL);

    int slot_idx = -1;
    pthread_mutex_lock(&g_vdrm_state_mtx);
    for (int i = 0; i < VDRM_MAX_CLIENTS; i++) {
        if (!g_vdrm_clients[i]) { g_vdrm_clients[i] = cl; slot_idx = i; break; }
    }
    pthread_mutex_unlock(&g_vdrm_state_mtx);
    if (slot_idx < 0) {
        (void)send_reply_msg(cfd, -ENOMEM, NULL, 0, -1);
        if (ev_pipe_fd >= 0) close(ev_pipe_fd);
        free(cl);
        close(cfd);
        return;
    }

    vdrm_hello_rep_t hrep;
    hrep.ctx_id = cl->ctx_id;
    hrep.capset_mask = g_vr_capset_mask;
    hrep.max_rings = 64U;
    hrep.flags = 0U;
    if (send_reply_msg(cfd, 0, &hrep, sizeof(hrep), -1) != 0) goto done;

    uint8_t *pbuf = NULL;
    size_t   pcap = 0;

    for (;;) {
        vdrm_req_hdr_t req;
        int in_fd = -1;
        if (recv_msg_exact(cfd, &req, sizeof(req), &in_fd) != 0) break;
        if (req.payload_len > VDRM_MAX_PAYLOAD) {
            if (in_fd >= 0) close(in_fd);
            (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
            break;
        }
        if (req.payload_len > 0) {
            if (req.payload_len > pcap) {
                uint8_t *np = (uint8_t *)realloc(pbuf, req.payload_len);
                if (!np) {
                    if (in_fd >= 0) close(in_fd);
                    (void)send_reply_msg(cfd, -ENOMEM, NULL, 0, -1);
                    break;
                }
                pbuf = np;
                pcap = req.payload_len;
            }
            if (recv_msg_exact(cfd, pbuf, req.payload_len, NULL) != 0) {
                if (in_fd >= 0) close(in_fd);
                break;
            }
        }

        switch (req.op) {
        case VDRM_OP_GETPARAM: {
            if (req.payload_len < sizeof(uint64_t)) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            uint64_t param = 0, val = 0;
            memcpy(&param, pbuf, sizeof(param));
            int32_t err = 0;
            switch (param) {
            case VIRTGPU_PARAM_3D_FEATURES:          val = 1ULL; break;
            case VIRTGPU_PARAM_CAPSET_QUERY_FIX:     val = 1ULL; break;
            case VIRTGPU_PARAM_RESOURCE_BLOB:        val = 1ULL; break;
            case VIRTGPU_PARAM_HOST_VISIBLE:         val = 1ULL; break;
            case VIRTGPU_PARAM_CROSS_DEVICE:         val = 0ULL; break;
            case VIRTGPU_PARAM_CONTEXT_INIT:         val = 1ULL; break;
            case VIRTGPU_PARAM_SUPPORTED_CAPSET_IDs: val = (uint64_t)g_vr_capset_mask; break;
            case VIRTGPU_PARAM_EXPLICIT_DEBUG_NAME:  val = 1ULL; break;
            default: err = -EINVAL; break;
            }
            (void)send_reply_msg(cfd, err, err == 0 ? &val : NULL, err == 0 ? sizeof(val) : 0U, -1);
            break;
        }

        case VDRM_OP_GET_CAPS: {
            if (req.payload_len < sizeof(vdrm_get_caps_req_t)) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            vdrm_get_caps_req_t gc;
            memcpy(&gc, pbuf, sizeof(gc));
            if (gc.size == 0 || gc.size > 65536U) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            uint8_t *out = (uint8_t *)calloc(1, gc.size);
            if (!out) { (void)send_reply_msg(cfd, -ENOMEM, NULL, 0, -1); break; }
            w_get_caps_t w = { cl, gc.cap_set_id, gc.cap_set_ver, gc.size, out, 0 };
            vr_run_sync(vr_do_get_caps, &w);
            (void)send_reply_msg(cfd, w.err, w.err == 0 ? out : NULL, w.err == 0 ? gc.size : 0U, -1);
            free(out);
            break;
        }

        case VDRM_OP_CONTEXT_INIT: {
            uint32_t np = req.payload_len / (uint32_t)sizeof(vdrm_ctx_param_t);
            w_ctx_init_t w = { cl, (vdrm_ctx_param_t *)pbuf, np, 0 };
            vr_run_sync(vr_do_ctx_init, &w);
            (void)send_reply_msg(cfd, w.err, NULL, 0, -1);
            break;
        }

        case VDRM_OP_RESOURCE_CREATE: {
            if (req.payload_len < sizeof(vdrm_res_create_t)) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            w_res_create_t w;
            memset(&w, 0, sizeof(w));
            w.cl = cl;
            memcpy(&w.rc, pbuf, sizeof(w.rc));
            vr_run_sync(vr_do_res_create, &w);
            vdrm_res_create_rep_t rep;
            rep.rc = w.rc;
            rep.mmap_offset = w.mmap_offset;
            (void)send_reply_msg(cfd, w.err, w.err == 0 ? &rep : NULL, w.err == 0 ? sizeof(rep) : 0U, -1);
            break;
        }

        case VDRM_OP_RESOURCE_CREATE_BLOB: {
            if (req.payload_len < sizeof(vdrm_res_create_blob_req_t)) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            w_res_create_blob_t w;
            memset(&w, 0, sizeof(w));
            w.cl = cl;
            memcpy(&w.req, pbuf, sizeof(w.req));
            if (sizeof(w.req) + w.req.cmd_size > req.payload_len) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            w.cmd = (w.req.cmd_size > 0) ? (pbuf + sizeof(w.req)) : NULL;
            vr_run_sync(vr_do_res_create_blob, &w);
            (void)send_reply_msg(cfd, w.err, w.err == 0 ? &w.rep : NULL, w.err == 0 ? sizeof(w.rep) : 0U, -1);
            break;
        }

        case VDRM_OP_RESOURCE_INFO: {
            vdrm_bo_t *bo = client_find_bo(cl, req.arg0);
            if (!bo) { (void)send_reply_msg(cfd, -ENOENT, NULL, 0, -1); break; }
            vdrm_res_info_t info = { bo->gem_handle, bo->res_handle, (uint32_t)bo->size, bo->blob_mem };
            (void)send_reply_msg(cfd, 0, &info, sizeof(info), -1);
            break;
        }

        case VDRM_OP_MAP: {
            vdrm_bo_t *bo = client_find_bo(cl, req.arg0);
            if (!bo) { (void)send_reply_msg(cfd, -ENOENT, NULL, 0, -1); break; }
            uint64_t off = bo->mmap_offset;
            (void)send_reply_msg(cfd, 0, &off, sizeof(off), -1);
            break;
        }

        case VDRM_OP_GET_BO_FD: {
            if (req.payload_len < sizeof(vdrm_get_bo_fd_req_t)) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            vdrm_get_bo_fd_req_t gr;
            memcpy(&gr, pbuf, sizeof(gr));
            vdrm_bo_t *bo = client_find_bo_by_offset(cl, gr.mmap_offset);
            if (!bo || bo->fd < 0) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            vdrm_get_bo_fd_rep_t rep = { bo->size, bo->mmap_offset };
            (void)send_reply_msg(cfd, 0, &rep, sizeof(rep), bo->fd);
            break;
        }

        case VDRM_OP_EXECBUFFER: {
            if (req.payload_len < sizeof(vdrm_execbuf_req_t)) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            vdrm_execbuf_req_t eb;
            memcpy(&eb, pbuf, sizeof(eb));
            size_t need = sizeof(eb) +
                          (size_t)eb.num_bo_handles * sizeof(uint32_t) +
                          (size_t)eb.num_in_syncobjs * sizeof(vdrm_execbuf_syncobj_t) +
                          (size_t)eb.num_out_syncobjs * sizeof(vdrm_execbuf_syncobj_t) +
                          (size_t)eb.cmd_size;
            if (need > req.payload_len) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            size_t off = sizeof(eb);
            const uint32_t *bos = (const uint32_t *)(pbuf + off);
            off += (size_t)eb.num_bo_handles * sizeof(uint32_t);
            const vdrm_execbuf_syncobj_t *in_s = (const vdrm_execbuf_syncobj_t *)(pbuf + off);
            off += (size_t)eb.num_in_syncobjs * sizeof(vdrm_execbuf_syncobj_t);
            const vdrm_execbuf_syncobj_t *out_s = (const vdrm_execbuf_syncobj_t *)(pbuf + off);
            off += (size_t)eb.num_out_syncobjs * sizeof(vdrm_execbuf_syncobj_t);
            const void *cmd = (eb.cmd_size > 0) ? (pbuf + off) : NULL;

            /* Wait on in_fence_fd if provided */
            if (in_fd >= 0 && (eb.flags & VIRTGPU_EXECBUF_FENCE_FD_IN)) {
                struct pollfd pf = { in_fd, POLLIN, 0 };
                (void)poll(&pf, 1, 2000);
            }
            /* Wait on in_syncobjs if any */
            if (eb.num_in_syncobjs > 0) {
                uint32_t ih[16];
                uint64_t ip[16];
                uint32_t nc = eb.num_in_syncobjs < 16U ? eb.num_in_syncobjs : 16U;
                for (uint32_t i = 0; i < nc; i++) { ih[i] = in_s[i].handle; ip[i] = in_s[i].point; }
                struct timespec now;
                clock_gettime(CLOCK_MONOTONIC, &now);
                vdrm_syncobj_wait_req_t wr = {
                    (int64_t)now.tv_sec * 1000000000LL + (int64_t)now.tv_nsec + 2000000000LL,
                    nc, DRM_SYNCOBJ_WAIT_FLAGS_WAIT_ALL, 0, 0
                };
                (void)handle_syncobj_wait(cl, &wr, ih, ip, NULL);
            }

            w_execbuf_t w;
            memset(&w, 0, sizeof(w));
            w.cl = cl;
            w.req = eb;
            w.bo_handles = bos;
            w.out_syncs = out_s;
            w.cmd = cmd;
            w.want_out_fence = (eb.flags & VIRTGPU_EXECBUF_FENCE_FD_OUT) ? 1 : 0;
            w.out_fence_fd = -1;
            vr_run_sync(vr_do_execbuf, &w);

            (void)send_reply_msg(cfd, w.err, NULL, 0, w.out_fence_fd);
            if (w.out_fence_fd >= 0) close(w.out_fence_fd);
            break;
        }

        case VDRM_OP_TRANSFER_TO_HOST:
        case VDRM_OP_TRANSFER_FROM_HOST: {
            if (req.payload_len < sizeof(vdrm_transfer_req_t)) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            w_transfer_t w;
            w.cl = cl;
            memcpy(&w.req, pbuf, sizeof(w.req));
            w.to_host = (req.op == VDRM_OP_TRANSFER_TO_HOST) ? 1 : 0;
            w.err = 0;
            vr_run_sync(vr_do_transfer, &w);
            (void)send_reply_msg(cfd, w.err, NULL, 0, -1);
            break;
        }

        case VDRM_OP_WAIT: {
            if (req.payload_len < sizeof(vdrm_wait_req_t)) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            vdrm_wait_req_t wr;
            memcpy(&wr, pbuf, sizeof(wr));
            vdrm_bo_t *bo = client_find_bo(cl, wr.handle);
            if (!bo) { (void)send_reply_msg(cfd, -ENOENT, NULL, 0, -1); break; }
            uint64_t target_fid = bo->last_fence_id;
            int32_t err = 0;
            for (int iter = 0; iter < 400; iter++) {
                vr_run_sync(vr_do_poll_once, cl);
                int done = 1;
                if (target_fid > 0) {
                    pthread_mutex_lock(&g_vdrm_state_mtx);
                    for (int i = 0; i < VDRM_MAX_FENCES; i++) {
                        if (g_vdrm_fences[i].used && g_vdrm_fences[i].fence_id == target_fid &&
                            !g_vdrm_fences[i].signaled) {
                            done = 0;
                            break;
                        }
                    }
                    pthread_mutex_unlock(&g_vdrm_state_mtx);
                }
                if (done) break;
                if (wr.flags & VIRTGPU_WAIT_NOWAIT) { err = -EBUSY; break; }
                usleep(1000);
            }
            (void)send_reply_msg(cfd, err, NULL, 0, -1);
            break;
        }

        case VDRM_OP_GEM_CLOSE: {
            w_gem_close_t w = { cl, req.arg0, 0 };
            vr_run_sync(vr_do_gem_close, &w);
            (void)send_reply_msg(cfd, w.err, NULL, 0, -1);
            break;
        }

        case VDRM_OP_PRIME_HANDLE_TO_FD: {
            w_prime_export_t w = { cl, req.arg0, -1, 0 };
            vr_run_sync(vr_do_prime_export, &w);
            (void)send_reply_msg(cfd, w.err, NULL, 0, w.out_fd);
            if (w.out_fd >= 0) close(w.out_fd);
            break;
        }

        case VDRM_OP_PRIME_FD_TO_HANDLE: {
            w_prime_import_t w;
            memset(&w, 0, sizeof(w));
            w.cl = cl;
            w.in_fd = in_fd;
            vr_run_sync(vr_do_prime_import, &w);
            in_fd = w.in_fd; /* -1 if transferred to BO, else closed at end of loop */
            (void)send_reply_msg(cfd, w.err, w.err == 0 ? &w.rep : NULL, w.err == 0 ? sizeof(w.rep) : 0U, -1);
            break;
        }

        case VDRM_OP_SYNCOBJ_CREATE: {
            uint32_t flags = req.arg0;
            uint32_t h = 0;
            pthread_mutex_lock(&g_vdrm_state_mtx);
            for (int i = 0; i < VDRM_MAX_SYNCOBJS; i++) {
                if (!cl->syncobjs[i].used) {
                    cl->syncobjs[i].used = 1;
                    cl->syncobjs[i].handle = ++cl->next_syncobj;
                    cl->syncobjs[i].point = (flags & DRM_SYNCOBJ_CREATE_SIGNALED) ? 1ULL : 0ULL;
                    cl->syncobjs[i].ev_fd = -1;
                    cl->syncobjs[i].ev_point = 0ULL;
                    h = cl->syncobjs[i].handle;
                    break;
                }
            }
            pthread_mutex_unlock(&g_vdrm_state_mtx);
            (void)send_reply_msg(cfd, h ? 0 : -ENOMEM, &h, h ? sizeof(h) : 0U, -1);
            break;
        }

        case VDRM_OP_SYNCOBJ_DESTROY: {
            int32_t err = -ENOENT;
            pthread_mutex_lock(&g_vdrm_state_mtx);
            vdrm_syncobj_t *so = find_syncobj_locked(cl, req.arg0);
            if (so) {
                if (so->ev_fd >= 0) close(so->ev_fd);
                so->ev_fd = -1;
                so->used = 0;
                err = 0;
            }
            pthread_mutex_unlock(&g_vdrm_state_mtx);
            (void)send_reply_msg(cfd, err, NULL, 0, -1);
            break;
        }

        case VDRM_OP_SYNCOBJ_HANDLE_TO_FD: {
            int efd = -1;
            int32_t err = 0;
            pthread_mutex_lock(&g_vdrm_state_mtx);
            vdrm_syncobj_t *so = find_syncobj_locked(cl, req.arg0);
            if (!so) err = -ENOENT;
            else efd = eventfd(so->point > 0ULL ? 1U : 0U, EFD_NONBLOCK | EFD_CLOEXEC);
            pthread_mutex_unlock(&g_vdrm_state_mtx);
            if (err == 0 && efd < 0) err = -ENOMEM;
            (void)send_reply_msg(cfd, err, NULL, 0, efd);
            if (efd >= 0) close(efd);
            break;
        }

        case VDRM_OP_SYNCOBJ_FD_TO_HANDLE: {
            if (in_fd < 0) { (void)send_reply_msg(cfd, -EBADF, NULL, 0, -1); break; }
            struct pollfd pf = { in_fd, POLLIN, 0 };
            int sig = (poll(&pf, 1, 0) > 0 && (pf.revents & POLLIN)) ? 1 : 0;
            uint32_t h = req.arg0;
            int32_t err = 0;
            pthread_mutex_lock(&g_vdrm_state_mtx);
            vdrm_syncobj_t *so = (h != 0) ? find_syncobj_locked(cl, h) : NULL;
            if (!so && h == 0) {
                for (int i = 0; i < VDRM_MAX_SYNCOBJS; i++) {
                    if (!cl->syncobjs[i].used) {
                        cl->syncobjs[i].used = 1;
                        cl->syncobjs[i].handle = ++cl->next_syncobj;
                        cl->syncobjs[i].ev_fd = -1;
                        so = &cl->syncobjs[i];
                        h = so->handle;
                        break;
                    }
                }
            }
            if (!so) err = -ENOENT;
            else so->point = sig ? 1ULL : 0ULL;
            pthread_mutex_unlock(&g_vdrm_state_mtx);
            (void)send_reply_msg(cfd, err, err == 0 ? &h : NULL, err == 0 ? sizeof(h) : 0U, -1);
            break;
        }

        case VDRM_OP_SYNCOBJ_WAIT:
        case VDRM_OP_SYNCOBJ_TIMELINE_WAIT: {
            if (req.payload_len < sizeof(vdrm_syncobj_wait_req_t)) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            vdrm_syncobj_wait_req_t wr;
            memcpy(&wr, pbuf, sizeof(wr));
            int is_tl = (req.op == VDRM_OP_SYNCOBJ_TIMELINE_WAIT);
            size_t need = sizeof(wr) + (size_t)wr.count_handles * (sizeof(uint32_t) + (is_tl ? sizeof(uint64_t) : 0U));
            if (wr.count_handles > 64U || need > req.payload_len) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            const uint32_t *hs = (const uint32_t *)(pbuf + sizeof(wr));
            const uint64_t *pts = is_tl ? (const uint64_t *)(pbuf + sizeof(wr) + (size_t)wr.count_handles * sizeof(uint32_t)) : NULL;
            uint32_t first = 0;
            int32_t err = handle_syncobj_wait(cl, &wr, hs, pts, &first);
            vdrm_syncobj_wait_rep_t rep = { first, 0 };
            (void)send_reply_msg(cfd, err, err == 0 ? &rep : NULL, err == 0 ? sizeof(rep) : 0U, -1);
            break;
        }

        case VDRM_OP_SYNCOBJ_RESET:
        case VDRM_OP_SYNCOBJ_SIGNAL: {
            uint32_t cnt = req.payload_len / (uint32_t)sizeof(uint32_t);
            const uint32_t *hs = (const uint32_t *)pbuf;
            pthread_mutex_lock(&g_vdrm_state_mtx);
            for (uint32_t i = 0; i < cnt; i++) {
                vdrm_syncobj_t *so = find_syncobj_locked(cl, hs[i]);
                if (so) {
                    so->point = (req.op == VDRM_OP_SYNCOBJ_SIGNAL) ? 1ULL : 0ULL;
                    if (so->point > 0ULL && so->ev_fd >= 0 && so->point >= so->ev_point) {
                        uint64_t one = 1ULL;
                        (void)write(so->ev_fd, &one, sizeof(one));
                        close(so->ev_fd);
                        so->ev_fd = -1;
                    }
                }
            }
            pthread_cond_broadcast(&g_vdrm_fence_cond);
            pthread_mutex_unlock(&g_vdrm_state_mtx);
            (void)send_reply_msg(cfd, 0, NULL, 0, -1);
            break;
        }

        case VDRM_OP_SYNCOBJ_QUERY:
        case VDRM_OP_SYNCOBJ_TIMELINE_SIGNAL: {
            uint32_t cnt = req.arg0;
            size_t need = (size_t)cnt * (sizeof(uint32_t) + sizeof(uint64_t));
            if (cnt > 64U || req.payload_len < need) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            const uint32_t *hs = (const uint32_t *)pbuf;
            uint64_t pts_out[64];
            const uint64_t *pts_in = (const uint64_t *)(pbuf + (size_t)cnt * sizeof(uint32_t));
            vr_run_sync(vr_do_poll_once, cl);
            pthread_mutex_lock(&g_vdrm_state_mtx);
            for (uint32_t i = 0; i < cnt; i++) {
                vdrm_syncobj_t *so = find_syncobj_locked(cl, hs[i]);
                if (req.op == VDRM_OP_SYNCOBJ_QUERY) {
                    pts_out[i] = so ? so->point : 0ULL;
                } else if (so && pts_in[i] > so->point) {
                    so->point = pts_in[i];
                    if (so->ev_fd >= 0 && so->point >= so->ev_point) {
                        uint64_t one = 1ULL;
                        (void)write(so->ev_fd, &one, sizeof(one));
                        close(so->ev_fd);
                        so->ev_fd = -1;
                    }
                }
            }
            if (req.op == VDRM_OP_SYNCOBJ_TIMELINE_SIGNAL) pthread_cond_broadcast(&g_vdrm_fence_cond);
            pthread_mutex_unlock(&g_vdrm_state_mtx);
            if (req.op == VDRM_OP_SYNCOBJ_QUERY) {
                (void)send_reply_msg(cfd, 0, pts_out, cnt * (uint32_t)sizeof(uint64_t), -1);
            } else {
                (void)send_reply_msg(cfd, 0, NULL, 0, -1);
            }
            break;
        }

        case VDRM_OP_SYNCOBJ_TRANSFER: {
            if (req.payload_len < sizeof(vdrm_syncobj_transfer_t)) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            vdrm_syncobj_transfer_t tr;
            memcpy(&tr, pbuf, sizeof(tr));
            int32_t err = 0;
            pthread_mutex_lock(&g_vdrm_state_mtx);
            vdrm_syncobj_t *src = find_syncobj_locked(cl, tr.src_handle);
            vdrm_syncobj_t *dst = find_syncobj_locked(cl, tr.dst_handle);
            if (!src || !dst) err = -ENOENT;
            else {
                uint64_t val = tr.dst_point ? tr.dst_point : src->point;
                if (src->point >= (tr.src_point ? tr.src_point : 1ULL)) {
                    if (val > dst->point) dst->point = val;
                }
                pthread_cond_broadcast(&g_vdrm_fence_cond);
            }
            pthread_mutex_unlock(&g_vdrm_state_mtx);
            (void)send_reply_msg(cfd, err, NULL, 0, -1);
            break;
        }

        case VDRM_OP_SYNCOBJ_EVENTFD: {
            if (req.payload_len < sizeof(vdrm_syncobj_eventfd_req_t) || in_fd < 0) {
                (void)send_reply_msg(cfd, -EINVAL, NULL, 0, -1);
                break;
            }
            vdrm_syncobj_eventfd_req_t er;
            memcpy(&er, pbuf, sizeof(er));
            int32_t err = 0;
            pthread_mutex_lock(&g_vdrm_state_mtx);
            vdrm_syncobj_t *so = find_syncobj_locked(cl, er.handle);
            if (!so) err = -ENOENT;
            else if (so->point >= (er.point ? er.point : 1ULL)) {
                uint64_t one = 1ULL;
                (void)write(in_fd, &one, sizeof(one));
            } else {
                if (so->ev_fd >= 0) close(so->ev_fd);
                so->ev_fd = in_fd;
                so->ev_point = er.point ? er.point : 1ULL;
                in_fd = -1;
            }
            pthread_mutex_unlock(&g_vdrm_state_mtx);
            (void)send_reply_msg(cfd, err, NULL, 0, -1);
            break;
        }

        default:
            (void)send_reply_msg(cfd, -ENOSYS, NULL, 0, -1);
            break;
        }

        if (in_fd >= 0) close(in_fd);
    }

    free(pbuf);

done:
    /* Leak-free client teardown (even after guest SIGKILL!) */
    pthread_mutex_lock(&g_vdrm_state_mtx);
    cl->active = 0;
    for (int i = 0; i < VDRM_MAX_FENCES; i++) {
        if (g_vdrm_fences[i].used && g_vdrm_fences[i].client == cl) {
            if (g_vdrm_fences[i].out_efd >= 0) close(g_vdrm_fences[i].out_efd);
            g_vdrm_fences[i].out_efd = -1;
            g_vdrm_fences[i].client = NULL;
            g_vdrm_fences[i].used = 0;
        }
    }
    for (int i = 0; i < VDRM_MAX_SYNCOBJS; i++) {
        if (cl->syncobjs[i].used && cl->syncobjs[i].ev_fd >= 0) {
            close(cl->syncobjs[i].ev_fd);
            cl->syncobjs[i].ev_fd = -1;
        }
    }
    if (slot_idx >= 0) g_vdrm_clients[slot_idx] = NULL;
    pthread_mutex_unlock(&g_vdrm_state_mtx);

    vr_run_sync(vr_do_client_cleanup, cl);

    free(cl->bos);
    if (cl->event_pipe_wfd >= 0) close(cl->event_pipe_wfd);
    pthread_cond_destroy(&cl->cond);
    pthread_mutex_destroy(&cl->mtx);
    free(cl);
    close(cfd);
}
