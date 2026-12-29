/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Phase 6 Tahap 3A — Core Vulkan 1.1 Guest ICD (libvulkan_uproot.so / _musl.so).
 *
 * Architecture:
 *   - Implements Khronos Vulkan Loader ICD interface (v5) cleanly.
 *   - 0 link-time X11/XCB/Wayland/Android deps (pure dlopen via wsi_x11.c & wsi_wayland.c).
 *   - Async command buffer batching: vkCmd* writes to guest RAM stream, flushed in ONE
 *     UGPU_OP_VK_RECORD_CMD_BUF packet at vkEndCommandBuffer.
 *   - 2-tier/coherent vkMapMemory over host-shared memfd with epoch-tracked sync.
 *   - Native WSI swapchain (XCB, Xlib, Wayland, Headless) with zero-copy MIT-SHM memfd
 *     presentation and live window resize detection (VK_ERROR_OUT_OF_DATE_KHR).
 */
#define _GNU_SOURCE
#define VK_NO_PROTOTYPES
/* Build-time API headers: Khronos Vulkan Headers (Apache-2.0);
 * loaded at runtime by guest Khronos Vulkan-Loader (Apache-2.0). */
#include <vulkan/vulkan_core.h>
#include <vulkan/vk_icd.h>

#include "../common/uproot_gpu_proto.h"
#include "../common/uproot_gpu_ring.h"
#include "../common/vk_proto.h"
#include "wsi.h"

#include <errno.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

#define UVK_EXPORT __attribute__((visibility("default")))
#define UVK_SURF_MAGIC 0x55564B53U /* "UVKS" */

/* Platform WSI create info structs (ABI-frozen Khronos defs; 0 X11/Wayland header deps!) */
typedef struct {
    VkStructureType sType;
    const void     *pNext;
    VkFlags         flags;
    void           *connection; /* xcb_connection_t* */
    uint32_t        window;     /* xcb_window_t */
} uvk_xcb_surface_ci_t;

typedef struct {
    VkStructureType sType;
    const void     *pNext;
    VkFlags         flags;
    void           *dpy;        /* Display* */
    unsigned long   window;     /* Window */
} uvk_xlib_surface_ci_t;

typedef struct {
    VkStructureType sType;
    const void     *pNext;
    VkFlags         flags;
    void           *display;    /* struct wl_display* */
    void           *surface;    /* struct wl_surface* */
} uvk_wl_surface_ci_t;

typedef struct {
    VkStructureType sType;
    const void     *pNext;
    VkFlags         flags;
} uvk_headless_surface_ci_t;

/* Matches wsi_wayland.c struct wl_egl_window_abi */
typedef struct {
    intptr_t version;
    int      width;
    int      height;
    int      dx;
    int      dy;
    int      attached_width;
    int      attached_height;
    void    *driver_private;
    void   (*resize_callback)(void *, void *);
    void   (*destroy_window_callback)(void *);
    void    *surface;
} uvk_wl_win_shim_t;

/* -------- Per-thread ring connection to uproot-gpud -------- */
typedef struct {
    ugpu_ring_t ring;
    int         connected;
    pid_t       owner_pid;
} uvk_tls_t;

static pthread_key_t  g_vk_tls_key;
static pthread_once_t g_vk_tls_once = PTHREAD_ONCE_INIT;

static void uvk_tls_destructor(void *p) {
    uvk_tls_t *t = (uvk_tls_t *)p;
    if (!t) return;
    if (t->connected && t->owner_pid == getpid()) {
        if (!t->ring.peer_dead) {
            (void)ugpu_guest_call_sync(&t->ring, UGPU_OP_QUIT, 0, NULL, 0,
                                       NULL, 0, NULL, NULL, NULL, 0, NULL);
        }
        ugpu_ring_close(&t->ring);
    }
    free(t);
}

static void uvk_tls_init_key(void) {
    pthread_key_create(&g_vk_tls_key, uvk_tls_destructor);
}

static int uvk_ring_open_conn(ugpu_ring_t *r) {
    const char *sock_path = getenv("UPROOT_GPU_SOCK");
    if (!sock_path || !sock_path[0]) sock_path = "/tmp/.uproot-gpu.sock";
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (fd < 0) return -1;
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    snprintf(addr.sun_path, sizeof(addr.sun_path), "%s", sock_path);
    if (connect(fd, (struct sockaddr *)&addr, sizeof(addr)) != 0) {
        close(fd);
        return -1;
    }
    ugpu_handshake_t hs;
    if (ugpu_ring_connect_guest(r, fd, &hs) != 0) {
        return -1;
    }
    return 0;
}

static uvk_tls_t *uvk_get_tls(void) {
    pthread_once(&g_vk_tls_once, uvk_tls_init_key);
    uvk_tls_t *t = (uvk_tls_t *)pthread_getspecific(g_vk_tls_key);
    pid_t me = getpid();
    if (t && t->owner_pid != me) {
        /* Post-fork child: close inherited ring FDs & munmap without sending UGPU_OP_QUIT */
        if (t->connected) {
            ugpu_ring_close(&t->ring);
            t->connected = 0;
        }
        free(t);
        t = NULL;
        pthread_setspecific(g_vk_tls_key, NULL);
    }
    if (!t) {
        t = (uvk_tls_t *)calloc(1, sizeof(*t));
        if (!t) return NULL;
        t->owner_pid = me;
        pthread_setspecific(g_vk_tls_key, t);
    }
    if (!t->connected || t->ring.peer_dead) {
        if (t->connected) {
            ugpu_ring_close(&t->ring);
            t->connected = 0;
        }
        if (uvk_ring_open_conn(&t->ring) != 0) {
            return NULL;
        }
        t->connected = 1;
    }
    return t;
}

static int uvk_rpc(uint32_t op, const void *req, uint32_t req_len,
                   const void **out_rep, uint32_t *out_rep_len,
                   int *recv_fds, int max_fds, int *out_nfds) {
    uvk_tls_t *t = uvk_get_tls();
    if (!t) return -1;
    if (req_len > UGPU_VK_BULK_THRESH) {
        if (req_len > t->ring.bulk_cap) return -1;
        memcpy(t->ring.bulk_buf, req, req_len);
        return ugpu_guest_call_sync(&t->ring, op, UGPU_FLAG_BULK,
                                    &req_len, sizeof(req_len), NULL, 0,
                                    out_rep, out_rep_len, recv_fds, max_fds, out_nfds);
    }
    return ugpu_guest_call_sync(&t->ring, op, 0, req, req_len, NULL, 0,
                                out_rep, out_rep_len, recv_fds, max_fds, out_nfds);
}

static int32_t uvk_rpc_res(uint32_t op, const void *req, uint32_t req_len) {
    const void *rep = NULL;
    uint32_t rlen = 0;
    if (uvk_rpc(op, req, req_len, &rep, &rlen, NULL, 0, NULL) != 0 || rlen < 4)
        return VK_ERROR_DEVICE_LOST;
    int32_t vr = VK_SUCCESS;
    memcpy(&vr, rep, 4);
    return vr;
}

static VkResult uvk_rpc_create_id(uint32_t op, const void *req, uint32_t req_len, uint32_t *out_id) {
    const void *rep = NULL;
    uint32_t rlen = 0;
    if (uvk_rpc(op, req, req_len, &rep, &rlen, NULL, 0, NULL) != 0 || rlen < sizeof(uvk_id_rep_t))
        return VK_ERROR_DEVICE_LOST;
    uvk_id_rep_t ir;
    memcpy(&ir, rep, sizeof(ir));
    if (ir.vk_res == VK_SUCCESS) *out_id = ir.obj_id;
    return (VkResult)ir.vk_res;
}

/* -------- Dispatchable & Non-Dispatchable Guest Objects -------- */
typedef struct uvk_instance uvk_instance_t;
typedef struct uvk_phys_dev uvk_phys_dev_t;
typedef struct uvk_device   uvk_device_t;
typedef struct uvk_queue    uvk_queue_t;
typedef struct uvk_cmd_buf  uvk_cmd_buf_t;
typedef struct uvk_mem      uvk_mem_t;
typedef struct uvk_surface  uvk_surface_t;
typedef struct uvk_swapchain uvk_swapchain_t;

struct uvk_phys_dev {
    VK_LOADER_DATA  loader_magic; /* MUST be offset 0 */
    uvk_instance_t *inst;
};

struct uvk_instance {
    VK_LOADER_DATA                      loader_magic; /* MUST be offset 0 */
    uint32_t                            api_version;
    int                                 probed;
    int                                 has_vk;
    uvk_phys_dev_t                      pd;

    VkPhysicalDeviceProperties          props;
    VkPhysicalDeviceFeatures            features;
    VkPhysicalDeviceMemoryProperties    mem_props;
    VkQueueFamilyProperties             qf_props[UGPU_VK_MAX_QUEUES];
    uint32_t                            num_qfs;

    VkExtensionProperties               dev_exts[UGPU_VK_MAX_ADV_EXTS];
    uint32_t                            num_dev_exts;

    int                                 props2_loaded;
    uvk_props2_bundle_t                 props2;

    int                                 feats2_loaded;
    uvk_feats2_bundle_t                 feats2;

    /* Format property cache for standard VkFormat 0..185 (single batch RPC!) */
    int                                 fmt_cache_loaded;
    VkFormatProperties                  fmt_cache[186];
    pthread_mutex_t                     cache_mtx;
};

struct uvk_mem {
    uvk_device_t *dev;
    uint32_t      host_id;
    uint64_t      size;
    int           shm_fd;
    void         *base_map;
    uint32_t      is_coherent;
    uint32_t      zero_copy_coherent; /* 1 = AHB zero-copy & host_coherent (0 host sync needed!) */
    uint32_t      is_zero_copy;       /* 1 = AHB zero-copy DMA-BUF (guest shares physical GPU pages) */
    uint32_t      has_image;          /* 1 = bound to at least one VkImage */
    int           is_mapped;
    uint64_t      map_off;
    uint64_t      map_sz;
    uint64_t      last_sync_epoch;
    uvk_mem_t    *next_mapped;
};

struct uvk_queue {
    VK_LOADER_DATA loader_magic; /* MUST be offset 0 */
    uvk_device_t  *dev;
    uint32_t       host_id;
    uint32_t       qf_idx;
    uint32_t       q_idx;
};

struct uvk_device {
    VK_LOADER_DATA  loader_magic; /* MUST be offset 0 */
    uvk_phys_dev_t *pd;
    uint32_t        host_id;
    uint32_t        num_queues;
    uvk_queue_t     queues[UGPU_VK_MAX_QUEUES];

    pthread_mutex_t mem_mtx;
    uvk_mem_t      *mapped_list;
    uint64_t        submit_epoch;
    uint64_t        last_write_epoch;   /* submit_epoch of most recent GPU host-mem write */
    uint64_t        synced_write_epoch; /* latest write_epoch already invalidated on host */
    uint32_t        fence_ep_id[64];
    uint64_t        fence_ep_val[64];
    _Atomic int     has_shader_buf_write; /* 1 if SSBO/storage-texel/storage-img/BDA ever used */
    _Atomic int     mapped_image_cnt;     /* count of mapped slabs also bound to a VkImage */

    /* Per-device ordered command ring: guarantees strict FIFO across guest threads
     * (e.g. Mesa Zink gdrv0 -> zfq0) for async descriptor updates, deferred CB recording,
     * resets, acquire signals, leaf destroys, and queue submits without stalling TLS waits! */
    pthread_mutex_t cmd_ring_mtx;
    ugpu_ring_t     cmd_ring;
    int             cmd_ring_connected;
    pid_t           cmd_ring_pid;
    _Atomic int     cmd_ring_dirty;
    uint64_t        cmd_ring_bytes_written; /* Monotonic 64-bit C2H bytes committed (mod 2^32 == local_tail) */
    uint32_t        cmd_ring_tail_prev;     /* Shadow of cmd_ring.local_tail for delta tracking */
    uint32_t        fence_cmd_id[64];       /* Direct-mapped fence ID -> last cmd_ring byte position */
    uint64_t        fence_cmd_pos[64];      /* Byte pos of latest async QueueSubmit/Reset/Acquire on fence */
};

struct uvk_cmd_buf {
    VK_LOADER_DATA   loader_magic; /* MUST be offset 0 */
    uvk_device_t    *dev;
    uint32_t         host_id;
    uint32_t         pool_id;
    uint32_t         level;          /* VK_COMMAND_BUFFER_LEVEL_PRIMARY / SECONDARY */
    int              pending_record; /* 1 = deferred primary CB stream awaiting vkQueueSubmit */
    uint8_t          reads_host_mem; /* 1 = CB contains commands that may read host-visible buffers */
    uint8_t          writes_host_mem;/* 1 = CB contains commands that may write host-visible buffers */
    uint8_t          has_draw;       /* 1 = CB contains Draw* (writes host mem iff SSBO/BDA active) */
    uint8_t          has_img_op;     /* 1 = CB accesses VkImage (host mem iff mapped_image_cnt > 0) */
    uvk_record_hdr_t rec_hdr;
    uvk_wr_t         stream;
};

struct uvk_surface {
    VkIcdSurfaceBase base;       /* MUST be offset 0 for Khronos loader */
    uint32_t         magic;      /* UVK_SURF_MAGIC */
    wsi_kind_t       kind;
    wsi_display_t   *wd;
    wsi_surface_t   *ws;
    uvk_wl_win_shim_t wl_shim;
    uint32_t         width;
    uint32_t         height;
};

struct uvk_swapchain {
    uvk_device_t   *dev;
    uvk_surface_t  *surf;
    uint32_t        host_id;
    uint32_t        width;
    uint32_t        height;
    VkFormat        format;
    uint32_t        image_count;
    uint32_t        image_ids[UGPU_VK_MAX_SWAP_IMAGES];
    uint32_t        next_acquire;
    uint64_t        present_count;
    int             has_ready_efds;
    int             owns_slots;
};

/* -------- Per-device ordered command ring helpers (FIFO across threads!) -------- */
static inline void uvk_dev_cmd_sync_bytes_locked(uvk_device_t *d) {
    uint32_t cur = d->cmd_ring.local_tail;
    uint32_t delta = cur - d->cmd_ring_tail_prev;
    d->cmd_ring_bytes_written += (uint64_t)delta;
    d->cmd_ring_tail_prev = cur;
}

static inline uint64_t uvk_dev_cmd_host_bytes_locked(uvk_device_t *d) {
    uint32_t head = atomic_load_explicit(&d->cmd_ring.hdr->c2h_head, memory_order_acquire);
    uint32_t inflight = d->cmd_ring.local_tail - head;
    return d->cmd_ring_bytes_written - (uint64_t)inflight;
}

static inline void uvk_dev_fence_mark_locked(uvk_device_t *d, uint32_t fid, uint64_t pos) {
    if (fid) {
        d->fence_cmd_id[fid & 63U] = fid;
        d->fence_cmd_pos[fid & 63U] = pos;
    }
}

static int uvk_dev_ensure_cmd_ring_locked(uvk_device_t *d) {
    if (!d) return -1;
    pid_t me = getpid();
    if (d->cmd_ring_connected && d->cmd_ring_pid != me) {
        ugpu_ring_close(&d->cmd_ring);
        d->cmd_ring_connected = 0;
        d->cmd_ring_bytes_written = 0;
        d->cmd_ring_tail_prev = 0;
        memset(d->fence_cmd_id, 0, sizeof(d->fence_cmd_id));
        atomic_store_explicit(&d->cmd_ring_dirty, 0, memory_order_release);
    }
    if (!d->cmd_ring_connected || d->cmd_ring.peer_dead) {
        if (d->cmd_ring_connected) {
            ugpu_ring_close(&d->cmd_ring);
            d->cmd_ring_connected = 0;
            d->cmd_ring_bytes_written = 0;
            d->cmd_ring_tail_prev = 0;
            memset(d->fence_cmd_id, 0, sizeof(d->fence_cmd_id));
            atomic_store_explicit(&d->cmd_ring_dirty, 0, memory_order_release);
        }
        if (uvk_ring_open_conn(&d->cmd_ring) != 0) return -1;
        d->cmd_ring_connected = 1;
        d->cmd_ring_pid = me;
        d->cmd_ring_bytes_written = 0;
        d->cmd_ring_tail_prev = d->cmd_ring.local_tail;
    }
    return 0;
}

static int uvk_dev_cmd_call_sync_locked(uvk_device_t *d, uint32_t op, const void *req, uint32_t req_len,
                                        void *out_buf, uint32_t out_cap, uint32_t *out_len) {
    if (out_len) *out_len = 0;
    if (uvk_dev_ensure_cmd_ring_locked(d) != 0) return -1;
    const void *rep_p = NULL;
    uint32_t rlen = 0;
    int rc;
    if (req_len > UGPU_VK_BULK_THRESH) {
        if (req_len > d->cmd_ring.bulk_cap) return -1;
        memcpy(d->cmd_ring.bulk_buf, req, req_len);
        rc = ugpu_guest_call_sync(&d->cmd_ring, op, UGPU_FLAG_BULK,
                                  &req_len, sizeof(req_len), NULL, 0,
                                  &rep_p, &rlen, NULL, 0, NULL);
    } else {
        rc = ugpu_guest_call_sync(&d->cmd_ring, op, 0, req, req_len, NULL, 0,
                                  &rep_p, &rlen, NULL, 0, NULL);
    }
    uvk_dev_cmd_sync_bytes_locked(d);
    if (rc == 0) {
        atomic_store_explicit(&d->cmd_ring_dirty, 0, memory_order_release);
        if (out_buf && out_cap > 0 && rep_p && rlen > 0) {
            uint32_t cp = rlen < out_cap ? rlen : out_cap;
            memcpy(out_buf, rep_p, cp);
        }
        if (out_len) *out_len = rlen;
    }
    return rc;
}

static int uvk_dev_cmd_send_async_locked(uvk_device_t *d, uint32_t op, const void *req, uint32_t req_len) {
    if (uvk_dev_ensure_cmd_ring_locked(d) != 0) return -1;
    /* Bulk payloads (> 256 KiB) MUST be sent sync so bulk_buf is never overwritten in flight */
    if (req_len > UGPU_VK_BULK_THRESH) {
        return uvk_dev_cmd_call_sync_locked(d, op, req, req_len, NULL, 0, NULL);
    }
    int rc = ugpu_guest_send_async(&d->cmd_ring, op, 0, req, req_len);
    uvk_dev_cmd_sync_bytes_locked(d);
    if (rc == 0) {
        atomic_store_explicit(&d->cmd_ring_dirty, 1, memory_order_release);
    }
    return rc;
}

static int uvk_dev_cmd_async(uvk_device_t *d, uint32_t op, const void *req, uint32_t req_len) {
    if (!d) return -1;
    pthread_mutex_lock(&d->cmd_ring_mtx);
    int rc = uvk_dev_cmd_send_async_locked(d, op, req, req_len);
    pthread_mutex_unlock(&d->cmd_ring_mtx);
    return rc;
}

static int uvk_dev_cmd_rpc(uvk_device_t *d, uint32_t op, const void *req, uint32_t req_len,
                           void *out_buf, uint32_t out_cap, uint32_t *out_len) {
    if (!d) return -1;
    pthread_mutex_lock(&d->cmd_ring_mtx);
    int rc = uvk_dev_cmd_call_sync_locked(d, op, req, req_len, out_buf, out_cap, out_len);
    pthread_mutex_unlock(&d->cmd_ring_mtx);
    return rc;
}

static int32_t uvk_dev_cmd_rpc_res(uvk_device_t *d, uint32_t op, const void *req, uint32_t req_len) {
    int32_t vr = VK_ERROR_DEVICE_LOST;
    uint32_t rlen = 0;
    if (uvk_dev_cmd_rpc(d, op, req, req_len, &vr, sizeof(vr), &rlen) != 0 || rlen < 4)
        return VK_ERROR_DEVICE_LOST;
    return vr;
}

static void uvk_dev_destroy_obj_async(uvk_device_t *d, uint32_t op, uint32_t obj_id) {
    if (!d || obj_id == 0) return;
    uvk_dev_obj_req_t req = { d->host_id, obj_id };
    (void)uvk_dev_cmd_async(d, op, &req, sizeof(req));
}

static void uvk_dev_destroy_obj_sync(uvk_device_t *d, uint32_t op, uint32_t obj_id) {
    if (!d || obj_id == 0) return;
    uvk_dev_obj_req_t req = { d->host_id, obj_id };
    (void)uvk_dev_cmd_rpc(d, op, &req, sizeof(req), NULL, 0, NULL);
}

static void uvk_dev_drain_cmd_ring(uvk_device_t *d) {
    if (!d || atomic_load_explicit(&d->cmd_ring_dirty, memory_order_acquire) == 0) return;
    pthread_mutex_lock(&d->cmd_ring_mtx);
    if (atomic_load_explicit(&d->cmd_ring_dirty, memory_order_relaxed) != 0 &&
        d->cmd_ring_connected && !d->cmd_ring.peer_dead &&
        d->cmd_ring.hdr && d->cmd_ring_pid == getpid()) {
        uint32_t head = atomic_load_explicit(&d->cmd_ring.hdr->c2h_head, memory_order_acquire);
        if (head == d->cmd_ring.local_tail) {
            /* Host already finished & published every queued packet — 0 PING RPC needed! */
            atomic_store_explicit(&d->cmd_ring_dirty, 0, memory_order_release);
        } else {
            (void)ugpu_guest_call_sync(&d->cmd_ring, UGPU_OP_PING, 0, NULL, 0,
                                       NULL, 0, NULL, NULL, NULL, 0, NULL);
            uvk_dev_cmd_sync_bytes_locked(d);
            atomic_store_explicit(&d->cmd_ring_dirty, 0, memory_order_release);
        }
    }
    pthread_mutex_unlock(&d->cmd_ring_mtx);
}

static void uvk_dev_drain_cmd_ring_for_fences(uvk_device_t *d, uint32_t cnt, const VkFence *fs) {
    if (!d || atomic_load_explicit(&d->cmd_ring_dirty, memory_order_acquire) == 0) return;
    pthread_mutex_lock(&d->cmd_ring_mtx);
    if (atomic_load_explicit(&d->cmd_ring_dirty, memory_order_relaxed) != 0 &&
        d->cmd_ring_connected && !d->cmd_ring.peer_dead &&
        d->cmd_ring.hdr && d->cmd_ring_pid == getpid()) {
        uint64_t host_bytes = uvk_dev_cmd_host_bytes_locked(d);
        if (host_bytes == d->cmd_ring_bytes_written) {
            atomic_store_explicit(&d->cmd_ring_dirty, 0, memory_order_release);
        } else {
            int all_tracked = (cnt > 0 && fs != NULL);
            uint64_t need_pos = 0;
            for (uint32_t i = 0; i < cnt && all_tracked; i++) {
                uint32_t fid = (uint32_t)(uintptr_t)fs[i];
                if (!fid || d->fence_cmd_id[fid & 63U] != fid) {
                    all_tracked = 0;
                } else if (d->fence_cmd_pos[fid & 63U] > need_pos) {
                    need_pos = d->fence_cmd_pos[fid & 63U];
                }
            }
            if (!all_tracked || host_bytes < need_pos) {
                (void)ugpu_guest_call_sync(&d->cmd_ring, UGPU_OP_PING, 0, NULL, 0,
                                           NULL, 0, NULL, NULL, NULL, 0, NULL);
                uvk_dev_cmd_sync_bytes_locked(d);
                atomic_store_explicit(&d->cmd_ring_dirty, 0, memory_order_release);
            }
        }
    }
    pthread_mutex_unlock(&d->cmd_ring_mtx);
}

static const VkExtensionProperties k_inst_exts[] = {
    { "VK_KHR_surface",                           25 },
    { "VK_KHR_xcb_surface",                        6 },
    { "VK_KHR_xlib_surface",                       6 },
    { "VK_KHR_wayland_surface",                    6 },
    { "VK_EXT_headless_surface",                   1 },
    { "VK_KHR_get_physical_device_properties2",    2 },
    { "VK_KHR_get_surface_capabilities2",          1 },
    { "VK_KHR_device_group_creation",              1 },
    { "VK_KHR_external_memory_capabilities",       1 },
    { "VK_KHR_external_semaphore_capabilities",    1 },
    { "VK_KHR_external_fence_capabilities",        1 },
};
#define NUM_INST_EXTS ((uint32_t)(sizeof(k_inst_exts) / sizeof(k_inst_exts[0])))

/* -------- Instance probe & caching helpers -------- */
static int uvk_ensure_probe(uvk_instance_t *inst) {
    if (!inst) return -1;
    pthread_mutex_lock(&inst->cache_mtx);
    if (inst->probed) {
        int ok = inst->has_vk ? 0 : -1;
        pthread_mutex_unlock(&inst->cache_mtx);
        return ok;
    }
    inst->probed = 1;
    const void *rep = NULL;
    uint32_t rlen = 0;
    if (uvk_rpc(UGPU_OP_VK_PROBE, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 &&
        rlen >= sizeof(uvk_probe_rep_t)) {
        uvk_rd_t rd;
        uvk_rd_init(&rd, (const uint8_t *)rep, rlen);
        uvk_probe_rep_t pr;
        if (uvk_rd_bytes(&rd, &pr, sizeof(pr)) == 0 && pr.vk_res == VK_SUCCESS && pr.has_vk) {
            if (pr.props_size == sizeof(VkPhysicalDeviceProperties) &&
                pr.features_size == sizeof(VkPhysicalDeviceFeatures) &&
                pr.mem_props_size == sizeof(VkPhysicalDeviceMemoryProperties) &&
                pr.num_queue_families <= UGPU_VK_MAX_QUEUES) {
                uvk_rd_bytes(&rd, &inst->props, sizeof(inst->props));
                uvk_rd_bytes(&rd, &inst->features, sizeof(inst->features));
                uvk_rd_bytes(&rd, &inst->mem_props, sizeof(inst->mem_props));
                uvk_rd_bytes(&rd, inst->qf_props, pr.qf_props_size);
                if (!rd.err) {
                    /* Opt-in per-process GL 4.3 compute-shader shim (UPROOT_GPU_VK_GL43_SHIM=1)
                     * for apps like Blender 4.x on GPUs whose HW barrier limit is < 1024 (e.g.
                     * Bifrost Mali 384). Default OFF so native Vulkan apps always see honest limits. */
                    const char *gl43 = getenv("UPROOT_GPU_VK_GL43_SHIM");
                    if (gl43 && strcmp(gl43, "1") == 0) {
                        if (inst->props.limits.maxComputeWorkGroupInvocations < 1024U)
                            inst->props.limits.maxComputeWorkGroupInvocations = 1024U;
                        if (inst->props.limits.maxComputeWorkGroupSize[0] < 1024U)
                            inst->props.limits.maxComputeWorkGroupSize[0] = 1024U;
                        if (inst->props.limits.maxComputeWorkGroupSize[1] < 1024U)
                            inst->props.limits.maxComputeWorkGroupSize[1] = 1024U;
                        if (inst->props.limits.maxComputeWorkGroupSize[2] < 64U)
                            inst->props.limits.maxComputeWorkGroupSize[2] = 64U;
                        if (inst->props.limits.maxComputeSharedMemorySize < 32768U)
                            inst->props.limits.maxComputeSharedMemorySize = 32768U;
                    }
                    inst->num_qfs = pr.num_queue_families;
                    inst->has_vk = 1;
                }
            }
        }
    }
    if (inst->has_vk) {
        const void *erep = NULL;
        uint32_t elen = 0;
        if (uvk_rpc(UGPU_OP_VK_GET_PD_EXTS, NULL, 0, &erep, &elen, NULL, 0, NULL) == 0 && elen >= 4) {
            uvk_rd_t erd;
            uvk_rd_init(&erd, (const uint8_t *)erep, elen);
            uint32_t cnt = uvk_rd_u32(&erd);
            if (cnt > UGPU_VK_MAX_ADV_EXTS) cnt = UGPU_VK_MAX_ADV_EXTS;
            if (uvk_rd_bytes(&erd, inst->dev_exts, (size_t)cnt * sizeof(VkExtensionProperties)) == 0) {
                inst->num_dev_exts = cnt;
            }
        }
    }
    int ok = inst->has_vk ? 0 : -1;
    pthread_mutex_unlock(&inst->cache_mtx);
    return ok;
}

static void uvk_ensure_fmt_cache(uvk_instance_t *inst) {
    pthread_mutex_lock(&inst->cache_mtx);
    if (!inst->fmt_cache_loaded) {
        uint32_t req[1 + 186];
        req[0] = 186;
        for (uint32_t i = 0; i < 186; i++) req[1 + i] = i;
        const void *rep = NULL;
        uint32_t rlen = 0;
        if (uvk_rpc(UGPU_OP_VK_GET_FORMAT_PROPS, req, sizeof(req), &rep, &rlen, NULL, 0, NULL) == 0 &&
            rlen >= sizeof(inst->fmt_cache)) {
            memcpy(inst->fmt_cache, rep, sizeof(inst->fmt_cache));
            inst->fmt_cache_loaded = 1;
        }
    }
    pthread_mutex_unlock(&inst->cache_mtx);
}

static void uvk_ensure_props2(uvk_instance_t *inst) {
    pthread_mutex_lock(&inst->cache_mtx);
    if (!inst->props2_loaded) {
        const void *p = NULL;
        uint32_t plen = 0;
        if (uvk_rpc(UGPU_OP_VK_GET_PD_PROPS2, NULL, 0, &p, &plen, NULL, 0, NULL) == 0 &&
            plen >= sizeof(inst->props2)) {
            memcpy(&inst->props2, p, sizeof(inst->props2));
            inst->props2_loaded = 1;
        }
    }
    pthread_mutex_unlock(&inst->cache_mtx);
}

static void uvk_ensure_feats2(uvk_instance_t *inst) {
    pthread_mutex_lock(&inst->cache_mtx);
    if (!inst->feats2_loaded) {
        const void *p = NULL;
        uint32_t plen = 0;
        if (uvk_rpc(UGPU_OP_VK_GET_PD_FEATURES2, NULL, 0, &p, &plen, NULL, 0, NULL) == 0 &&
            plen >= sizeof(inst->feats2)) {
            memcpy(&inst->feats2, p, sizeof(inst->feats2));
            inst->feats2_loaded = 1;
        }
    }
    pthread_mutex_unlock(&inst->cache_mtx);
}

/* -------- Coherent mapped memory list helpers -------- */
static uint32_t uvk_collect_mapped_coherent(uvk_device_t *d, uvk_mem_range_t **out_arr, uint32_t *out_cnt, int mark_epoch, int include_noncoh_memfd) {
    *out_arr = NULL;
    *out_cnt = 0;
    pthread_mutex_lock(&d->mem_mtx);
    uint32_t n = 0;
    for (uvk_mem_t *m = d->mapped_list; m; m = m->next_mapped) {
        if (m->is_mapped && ((m->is_coherent && !m->zero_copy_coherent) || (include_noncoh_memfd && !m->is_zero_copy))) n++;
    }
    if (n > 0) {
        uvk_mem_range_t *arr = (uvk_mem_range_t *)malloc((size_t)n * sizeof(*arr));
        if (arr) {
            uint32_t idx = 0;
            for (uvk_mem_t *m = d->mapped_list; m && idx < n; m = m->next_mapped) {
                if (m->is_mapped && ((m->is_coherent && !m->zero_copy_coherent) || (include_noncoh_memfd && !m->is_zero_copy))) {
                    arr[idx].mem_id = m->host_id;
                    arr[idx]._pad = 0;
                    arr[idx].offset = m->map_off;
                    arr[idx].size = m->map_sz;
                    if (mark_epoch) m->last_sync_epoch = d->last_write_epoch;
                    idx++;
                }
            }
            *out_arr = arr;
            *out_cnt = idx;
        }
    }
    pthread_mutex_unlock(&d->mem_mtx);
    return *out_cnt;
}

/* -------- Command buffer binary append helper -------- */
static inline void uvk_cmd_emit(uvk_cmd_buf_t *cb, uint32_t op, const void *body, uint32_t len) {
    uvk_cmd_hdr_t h = { op, len };
    (void)uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    if (len > 0 && body) (void)uvk_wr_bytes(&cb->stream, body, len);
}

/* ============================================================================
 * 1. Instance & PhysicalDevice Entrypoints
 * ============================================================================ */

static VKAPI_ATTR VkResult VKAPI_CALL uvk_EnumerateInstanceVersion(uint32_t *pApiVersion) {
    if (!pApiVersion) return VK_ERROR_INITIALIZATION_FAILED;
    *pApiVersion = VK_API_VERSION_1_3;
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_EnumerateInstanceLayerProperties(
    uint32_t *pPropertyCount, VkLayerProperties *pProperties) {
    (void)pProperties;
    if (pPropertyCount) *pPropertyCount = 0;
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_EnumerateInstanceExtensionProperties(
    const char *pLayerName, uint32_t *pPropertyCount, VkExtensionProperties *pProperties) {
    if (pLayerName && pLayerName[0]) return VK_ERROR_LAYER_NOT_PRESENT;
    if (!pPropertyCount) return VK_ERROR_INITIALIZATION_FAILED;
    if (!pProperties) {
        *pPropertyCount = NUM_INST_EXTS;
        return VK_SUCCESS;
    }
    uint32_t n = *pPropertyCount < NUM_INST_EXTS ? *pPropertyCount : NUM_INST_EXTS;
    memcpy(pProperties, k_inst_exts, (size_t)n * sizeof(VkExtensionProperties));
    *pPropertyCount = n;
    return (n < NUM_INST_EXTS) ? VK_INCOMPLETE : VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateInstance(
    const VkInstanceCreateInfo *pCreateInfo, const VkAllocationCallbacks *pAllocator, VkInstance *pInstance) {
    (void)pAllocator;
    if (!pInstance) return VK_ERROR_INITIALIZATION_FAILED;
    uvk_instance_t *inst = (uvk_instance_t *)calloc(1, sizeof(*inst));
    if (!inst) return VK_ERROR_OUT_OF_HOST_MEMORY;
    set_loader_magic_value(inst);
    set_loader_magic_value(&inst->pd);
    inst->pd.inst = inst;
    pthread_mutex_init(&inst->cache_mtx, NULL);
    inst->api_version = (pCreateInfo && pCreateInfo->pApplicationInfo && pCreateInfo->pApplicationInfo->apiVersion)
        ? pCreateInfo->pApplicationInfo->apiVersion : VK_API_VERSION_1_0;
    *pInstance = (VkInstance)inst;
    return VK_SUCCESS;
}

static VKAPI_ATTR void VKAPI_CALL uvk_DestroyInstance(
    VkInstance instance, const VkAllocationCallbacks *pAllocator) {
    (void)pAllocator;
    uvk_instance_t *inst = (uvk_instance_t *)instance;
    if (!inst) return;
    pthread_mutex_destroy(&inst->cache_mtx);
    free(inst);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_EnumeratePhysicalDevices(
    VkInstance instance, uint32_t *pPhysicalDeviceCount, VkPhysicalDevice *pPhysicalDevices) {
    uvk_instance_t *inst = (uvk_instance_t *)instance;
    if (!inst || !pPhysicalDeviceCount) return VK_ERROR_INITIALIZATION_FAILED;
    if (uvk_ensure_probe(inst) != 0) {
        *pPhysicalDeviceCount = 0;
        return VK_SUCCESS;
    }
    if (!pPhysicalDevices) {
        *pPhysicalDeviceCount = 1;
        return VK_SUCCESS;
    }
    if (*pPhysicalDeviceCount == 0) return VK_INCOMPLETE;
    pPhysicalDevices[0] = (VkPhysicalDevice)&inst->pd;
    *pPhysicalDeviceCount = 1;
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_EnumeratePhysicalDeviceGroups(
    VkInstance instance, uint32_t *pCount, VkPhysicalDeviceGroupProperties *pProps) {
    uvk_instance_t *inst = (uvk_instance_t *)instance;
    if (!inst || !pCount) return VK_ERROR_INITIALIZATION_FAILED;
    if (uvk_ensure_probe(inst) != 0) { *pCount = 0; return VK_SUCCESS; }
    if (!pProps) { *pCount = 1; return VK_SUCCESS; }
    if (*pCount == 0) return VK_INCOMPLETE;
    pProps[0].sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_GROUP_PROPERTIES;
    pProps[0].physicalDeviceCount = 1;
    pProps[0].physicalDevices[0] = (VkPhysicalDevice)&inst->pd;
    pProps[0].subsetAllocation = VK_FALSE;
    *pCount = 1;
    return VK_SUCCESS;
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceProperties(
    VkPhysicalDevice pd, VkPhysicalDeviceProperties *pProps) {
    uvk_phys_dev_t *p = (uvk_phys_dev_t *)pd;
    if (!p || !pProps || uvk_ensure_probe(p->inst) != 0) return;
    *pProps = p->inst->props;
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceProperties2(
    VkPhysicalDevice pd, VkPhysicalDeviceProperties2 *pProps) {
    uvk_phys_dev_t *p = (uvk_phys_dev_t *)pd;
    if (!p || !pProps || uvk_ensure_probe(p->inst) != 0) return;
    pProps->properties = p->inst->props;
    if (!pProps->pNext) return;
    uvk_ensure_props2(p->inst);
    const uvk_props2_bundle_t *b = &p->inst->props2;
    for (VkBaseOutStructure *s = (VkBaseOutStructure *)pProps->pNext; s; s = s->pNext) {
        void *saved_next = s->pNext;
        switch ((uint32_t)s->sType) {
#define P2_COPY(st, bit, fld) case st: if (b->avail_mask & (bit)) memcpy(s, &b->fld, sizeof(b->fld)); break
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ID_PROPERTIES,                       UVK_P2_ID,         id_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SUBGROUP_PROPERTIES,                 UVK_P2_SUBGROUP,   sub_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_POINT_CLIPPING_PROPERTIES,           UVK_P2_PT_CLIP,    pc_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MULTIVIEW_PROPERTIES,                UVK_P2_MULTIVIEW,  mv_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROTECTED_MEMORY_PROPERTIES,         UVK_P2_PROT_MEM,   pm_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MAINTENANCE_3_PROPERTIES,            UVK_P2_MAINT3,     m3_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES,                   UVK_P2_DRIVER,     drv_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_TIMELINE_SEMAPHORE_PROPERTIES,       UVK_P2_TIMELINE,   tl_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DEPTH_STENCIL_RESOLVE_PROPERTIES,    UVK_P2_DS_RESOLVE, dsr_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FLOAT_CONTROLS_PROPERTIES,           UVK_P2_FLOAT_CTRL, fc_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_CUSTOM_BORDER_COLOR_PROPERTIES_EXT,  UVK_P2_CUSTOM_BC,  cbc_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROVOKING_VERTEX_PROPERTIES_EXT,     UVK_P2_PROVOKING,  pv_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_LINE_RASTERIZATION_PROPERTIES_EXT,   UVK_P2_LINE_RAST,  lr_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_TRANSFORM_FEEDBACK_PROPERTIES_EXT,   UVK_P2_XFB,        tf_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VERTEX_ATTRIBUTE_DIVISOR_PROPERTIES_EXT, UVK_P2_VTX_DIV, vad_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SUBGROUP_SIZE_CONTROL_PROPERTIES,    UVK_P2_SUBGROUP_SZ, sgs_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MAINTENANCE_4_PROPERTIES,            UVK_P2_MAINT4,     m4_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MAINTENANCE_5_PROPERTIES_KHR,        UVK_P2_MAINT5,     m5_props);
        P2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ROBUSTNESS_2_PROPERTIES_EXT,         UVK_P2_ROB2,       rob2_props);
#undef P2_COPY
        case VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_1_PROPERTIES: {
            VkPhysicalDeviceVulkan11Properties *v11 = (VkPhysicalDeviceVulkan11Properties *)s;
            if (b->avail_mask & UVK_P2_ID) {
                memcpy(v11->deviceUUID, b->id_props.deviceUUID, VK_UUID_SIZE);
                memcpy(v11->driverUUID, b->id_props.driverUUID, VK_UUID_SIZE);
                memcpy(v11->deviceLUID, b->id_props.deviceLUID, VK_LUID_SIZE);
                v11->deviceNodeMask = b->id_props.deviceNodeMask;
                v11->deviceLUIDValid = b->id_props.deviceLUIDValid;
            }
            if (b->avail_mask & UVK_P2_SUBGROUP) {
                v11->subgroupSize = b->sub_props.subgroupSize;
                v11->subgroupSupportedStages = b->sub_props.supportedStages;
                v11->subgroupSupportedOperations = b->sub_props.supportedOperations;
                v11->subgroupQuadOperationsInAllStages = b->sub_props.quadOperationsInAllStages;
            }
            if (b->avail_mask & UVK_P2_PT_CLIP) v11->pointClippingBehavior = b->pc_props.pointClippingBehavior;
            if (b->avail_mask & UVK_P2_MULTIVIEW) {
                v11->maxMultiviewViewCount = b->mv_props.maxMultiviewViewCount;
                v11->maxMultiviewInstanceIndex = b->mv_props.maxMultiviewInstanceIndex;
            }
            if (b->avail_mask & UVK_P2_PROT_MEM) v11->protectedNoFault = b->pm_props.protectedNoFault;
            if (b->avail_mask & UVK_P2_MAINT3) {
                v11->maxPerSetDescriptors = b->m3_props.maxPerSetDescriptors;
                v11->maxMemoryAllocationSize = b->m3_props.maxMemoryAllocationSize;
            }
            break;
        }
        case VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_PROPERTIES: {
            VkPhysicalDeviceVulkan12Properties *v12 = (VkPhysicalDeviceVulkan12Properties *)s;
            if (b->avail_mask & UVK_P2_DRIVER) {
                v12->driverID = b->drv_props.driverID;
                memcpy(v12->driverName, b->drv_props.driverName, sizeof(v12->driverName));
                memcpy(v12->driverInfo, b->drv_props.driverInfo, sizeof(v12->driverInfo));
                v12->conformanceVersion = b->drv_props.conformanceVersion;
            }
            if (b->avail_mask & UVK_P2_FLOAT_CTRL) {
                v12->denormBehaviorIndependence = b->fc_props.denormBehaviorIndependence;
                v12->roundingModeIndependence = b->fc_props.roundingModeIndependence;
                v12->shaderSignedZeroInfNanPreserveFloat16 = b->fc_props.shaderSignedZeroInfNanPreserveFloat16;
                v12->shaderSignedZeroInfNanPreserveFloat32 = b->fc_props.shaderSignedZeroInfNanPreserveFloat32;
                v12->shaderSignedZeroInfNanPreserveFloat64 = b->fc_props.shaderSignedZeroInfNanPreserveFloat64;
                v12->shaderDenormPreserveFloat16 = b->fc_props.shaderDenormPreserveFloat16;
                v12->shaderDenormPreserveFloat32 = b->fc_props.shaderDenormPreserveFloat32;
                v12->shaderDenormPreserveFloat64 = b->fc_props.shaderDenormPreserveFloat64;
                v12->shaderDenormFlushToZeroFloat16 = b->fc_props.shaderDenormFlushToZeroFloat16;
                v12->shaderDenormFlushToZeroFloat32 = b->fc_props.shaderDenormFlushToZeroFloat32;
                v12->shaderDenormFlushToZeroFloat64 = b->fc_props.shaderDenormFlushToZeroFloat64;
                v12->shaderRoundingModeRTEFloat16 = b->fc_props.shaderRoundingModeRTEFloat16;
                v12->shaderRoundingModeRTEFloat32 = b->fc_props.shaderRoundingModeRTEFloat32;
                v12->shaderRoundingModeRTEFloat64 = b->fc_props.shaderRoundingModeRTEFloat64;
                v12->shaderRoundingModeRTZFloat16 = b->fc_props.shaderRoundingModeRTZFloat16;
                v12->shaderRoundingModeRTZFloat32 = b->fc_props.shaderRoundingModeRTZFloat32;
                v12->shaderRoundingModeRTZFloat64 = b->fc_props.shaderRoundingModeRTZFloat64;
            }
            if (b->avail_mask & UVK_P2_DS_RESOLVE) {
                v12->supportedDepthResolveModes = b->dsr_props.supportedDepthResolveModes;
                v12->supportedStencilResolveModes = b->dsr_props.supportedStencilResolveModes;
                v12->independentResolveNone = b->dsr_props.independentResolveNone;
                v12->independentResolve = b->dsr_props.independentResolve;
            }
            if (b->avail_mask & UVK_P2_TIMELINE) {
                v12->maxTimelineSemaphoreValueDifference = b->tl_props.maxTimelineSemaphoreValueDifference;
            }
            v12->framebufferIntegerColorSampleCounts = VK_SAMPLE_COUNT_1_BIT;
            break;
        }
        case VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_PROPERTIES: {
            VkPhysicalDeviceVulkan13Properties *v13 = (VkPhysicalDeviceVulkan13Properties *)s;
            if (b->avail_mask & UVK_P2_SUBGROUP_SZ) {
                v13->minSubgroupSize = b->sgs_props.minSubgroupSize;
                v13->maxSubgroupSize = b->sgs_props.maxSubgroupSize;
                v13->maxComputeWorkgroupSubgroups = b->sgs_props.maxComputeWorkgroupSubgroups;
                v13->requiredSubgroupSizeStages = b->sgs_props.requiredSubgroupSizeStages;
            }
            if (b->avail_mask & UVK_P2_MAINT4) {
                v13->maxBufferSize = b->m4_props.maxBufferSize;
            }
            break;
        }
        default:
            break;
        }
        s->pNext = (VkBaseOutStructure *)saved_next;
    }
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceFeatures(
    VkPhysicalDevice pd, VkPhysicalDeviceFeatures *pFeatures) {
    uvk_phys_dev_t *p = (uvk_phys_dev_t *)pd;
    if (!p || !pFeatures || uvk_ensure_probe(p->inst) != 0) return;
    *pFeatures = p->inst->features;
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceFeatures2(
    VkPhysicalDevice pd, VkPhysicalDeviceFeatures2 *pFeatures) {
    uvk_phys_dev_t *p = (uvk_phys_dev_t *)pd;
    if (!p || !pFeatures || uvk_ensure_probe(p->inst) != 0) return;
    pFeatures->features = p->inst->features;
    if (!pFeatures->pNext) return;
    uvk_ensure_feats2(p->inst);
    const uvk_feats2_bundle_t *b = &p->inst->feats2;
    for (VkBaseOutStructure *s = (VkBaseOutStructure *)pFeatures->pNext; s; s = s->pNext) {
        void *saved_next = s->pNext;
        switch ((uint32_t)s->sType) {
#define F2_COPY(st, bit, fld) case st: if (b->mask & (bit)) memcpy(s, &b->fld, sizeof(b->fld)); break
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_16BIT_STORAGE_FEATURES,                     UVK_F2_16BIT,        f16);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MULTIVIEW_FEATURES,                         UVK_F2_MULTIVIEW,    mv);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VARIABLE_POINTERS_FEATURES,                 UVK_F2_VAR_PTR,      vp);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROTECTED_MEMORY_FEATURES,                  UVK_F2_PROT_MEM,     pm);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SAMPLER_YCBCR_CONVERSION_FEATURES,          UVK_F2_YCBCR,        yc);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_DRAW_PARAMETERS_FEATURES,            UVK_F2_DRAW_PARAMS,  sdp);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_FLOAT16_INT8_FEATURES,               UVK_F2_F16_I8,       f16i8);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_8BIT_STORAGE_FEATURES,                      UVK_F2_8BIT,         f8);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_TIMELINE_SEMAPHORE_FEATURES,                UVK_F2_TIMELINE,     tl);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGELESS_FRAMEBUFFER_FEATURES,             UVK_F2_IMAGELESS_FB, ilfb);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SEPARATE_DEPTH_STENCIL_LAYOUTS_FEATURES,    UVK_F2_SEP_DS_LAY,   sdsl);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_UNIFORM_BUFFER_STANDARD_LAYOUT_FEATURES,    UVK_F2_UBO_STD,      ubsl);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_MEMORY_MODEL_FEATURES,               UVK_F2_VK_MEM_MODEL, vmm);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SCALAR_BLOCK_LAYOUT_FEATURES,               UVK_F2_SCALAR_BLK,   sbl);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_INDEX_TYPE_UINT8_FEATURES_EXT,              UVK_F2_IDX_U8,       u8idx);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_4444_FORMATS_FEATURES_EXT,                  UVK_F2_4444_FMTS,    f4444);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGE_ROBUSTNESS_FEATURES_EXT,              UVK_F2_IMG_ROBUST,   imgrob);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_CUSTOM_BORDER_COLOR_FEATURES_EXT,           UVK_F2_CUSTOM_BC,    cbc);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROVOKING_VERTEX_FEATURES_EXT,              UVK_F2_PROVOKING,    pv);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_LINE_RASTERIZATION_FEATURES_EXT,            UVK_F2_LINE_RAST,    lr);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_TRANSFORM_FEEDBACK_FEATURES_EXT,            UVK_F2_XFB,          tf);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_HOST_QUERY_RESET_FEATURES,                  UVK_F2_HOST_QRESET,  hqr);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VERTEX_ATTRIBUTE_DIVISOR_FEATURES_EXT,      UVK_F2_VTX_DIV,      vad);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DEPTH_CLIP_ENABLE_FEATURES_EXT,             UVK_F2_DEPTH_CLIP,   dce);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_BUFFER_DEVICE_ADDRESS_FEATURES,             UVK_F2_BDA,          bda);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_SUBGROUP_EXTENDED_TYPES_FEATURES,    UVK_F2_SUBGROUP_EXT, sget);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SUBGROUP_SIZE_CONTROL_FEATURES,             UVK_F2_SUBGROUP_SZ,  sgs);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SYNCHRONIZATION_2_FEATURES,                 UVK_F2_SYNC2,        sync2);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DYNAMIC_RENDERING_FEATURES,                 UVK_F2_DYNR,         dynr);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MAINTENANCE_4_FEATURES,                     UVK_F2_MAINT4,       m4);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_DEMOTE_TO_HELPER_INVOCATION_FEATURES, UVK_F2_DEMOTE,      demote);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MAINTENANCE_5_FEATURES_KHR,                 UVK_F2_MAINT5,       m5);
        F2_COPY(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ROBUSTNESS_2_FEATURES_EXT,                  UVK_F2_ROB2,         rob2);
#undef F2_COPY
        case VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_1_FEATURES: {
            VkPhysicalDeviceVulkan11Features *v11 = (VkPhysicalDeviceVulkan11Features *)s;
            v11->storageBuffer16BitAccess = b->f16.storageBuffer16BitAccess;
            v11->uniformAndStorageBuffer16BitAccess = b->f16.uniformAndStorageBuffer16BitAccess;
            v11->storagePushConstant16 = b->f16.storagePushConstant16;
            v11->storageInputOutput16 = b->f16.storageInputOutput16;
            v11->multiview = b->mv.multiview;
            v11->multiviewGeometryShader = b->mv.multiviewGeometryShader;
            v11->multiviewTessellationShader = b->mv.multiviewTessellationShader;
            v11->variablePointersStorageBuffer = b->vp.variablePointersStorageBuffer;
            v11->variablePointers = b->vp.variablePointers;
            v11->protectedMemory = b->pm.protectedMemory;
            v11->samplerYcbcrConversion = b->yc.samplerYcbcrConversion;
            v11->shaderDrawParameters = b->sdp.shaderDrawParameters;
            break;
        }
        case VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES: {
            VkPhysicalDeviceVulkan12Features *v12 = (VkPhysicalDeviceVulkan12Features *)s;
            v12->storageBuffer8BitAccess = b->f8.storageBuffer8BitAccess;
            v12->uniformAndStorageBuffer8BitAccess = b->f8.uniformAndStorageBuffer8BitAccess;
            v12->storagePushConstant8 = b->f8.storagePushConstant8;
            v12->shaderFloat16 = b->f16i8.shaderFloat16;
            v12->shaderInt8 = b->f16i8.shaderInt8;
            v12->scalarBlockLayout = b->sbl.scalarBlockLayout;
            v12->imagelessFramebuffer = b->ilfb.imagelessFramebuffer;
            v12->uniformBufferStandardLayout = b->ubsl.uniformBufferStandardLayout;
            v12->shaderSubgroupExtendedTypes = b->sget.shaderSubgroupExtendedTypes;
            v12->separateDepthStencilLayouts = b->sdsl.separateDepthStencilLayouts;
            v12->hostQueryReset = b->hqr.hostQueryReset;
            v12->timelineSemaphore = b->tl.timelineSemaphore;
            v12->bufferDeviceAddress = b->bda.bufferDeviceAddress;
            v12->bufferDeviceAddressCaptureReplay = b->bda.bufferDeviceAddressCaptureReplay;
            v12->bufferDeviceAddressMultiDevice = b->bda.bufferDeviceAddressMultiDevice;
            v12->vulkanMemoryModel = b->vmm.vulkanMemoryModel;
            v12->vulkanMemoryModelDeviceScope = b->vmm.vulkanMemoryModelDeviceScope;
            v12->vulkanMemoryModelAvailabilityVisibilityChains = b->vmm.vulkanMemoryModelAvailabilityVisibilityChains;
            break;
        }
        case VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES: {
            VkPhysicalDeviceVulkan13Features *v13 = (VkPhysicalDeviceVulkan13Features *)s;
            v13->robustImageAccess = b->imgrob.robustImageAccess;
            v13->shaderDemoteToHelperInvocation = b->demote.shaderDemoteToHelperInvocation;
            v13->subgroupSizeControl = b->sgs.subgroupSizeControl;
            v13->computeFullSubgroups = b->sgs.computeFullSubgroups;
            v13->synchronization2 = b->sync2.synchronization2;
            v13->dynamicRendering = b->dynr.dynamicRendering;
            v13->maintenance4 = b->m4.maintenance4;
            break;
        }
        default:
            break;
        }
        s->pNext = (VkBaseOutStructure *)saved_next;
    }
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceMemoryProperties(
    VkPhysicalDevice pd, VkPhysicalDeviceMemoryProperties *pMemProps) {
    uvk_phys_dev_t *p = (uvk_phys_dev_t *)pd;
    if (!p || !pMemProps || uvk_ensure_probe(p->inst) != 0) return;
    *pMemProps = p->inst->mem_props;
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceMemoryProperties2(
    VkPhysicalDevice pd, VkPhysicalDeviceMemoryProperties2 *pMemProps) {
    if (!pMemProps) return;
    uvk_GetPhysicalDeviceMemoryProperties(pd, &pMemProps->memoryProperties);
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceQueueFamilyProperties(
    VkPhysicalDevice pd, uint32_t *pCount, VkQueueFamilyProperties *pProps) {
    uvk_phys_dev_t *p = (uvk_phys_dev_t *)pd;
    if (!p || !pCount || uvk_ensure_probe(p->inst) != 0) return;
    if (!pProps) { *pCount = p->inst->num_qfs; return; }
    uint32_t n = *pCount < p->inst->num_qfs ? *pCount : p->inst->num_qfs;
    memcpy(pProps, p->inst->qf_props, (size_t)n * sizeof(VkQueueFamilyProperties));
    *pCount = n;
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceQueueFamilyProperties2(
    VkPhysicalDevice pd, uint32_t *pCount, VkQueueFamilyProperties2 *pProps) {
    uvk_phys_dev_t *p = (uvk_phys_dev_t *)pd;
    if (!p || !pCount || uvk_ensure_probe(p->inst) != 0) return;
    if (!pProps) { *pCount = p->inst->num_qfs; return; }
    uint32_t n = *pCount < p->inst->num_qfs ? *pCount : p->inst->num_qfs;
    for (uint32_t i = 0; i < n; i++) pProps[i].queueFamilyProperties = p->inst->qf_props[i];
    *pCount = n;
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceFormatProperties(
    VkPhysicalDevice pd, VkFormat format, VkFormatProperties *pFmtProps) {
    uvk_phys_dev_t *p = (uvk_phys_dev_t *)pd;
    if (!p || !pFmtProps) return;
    memset(pFmtProps, 0, sizeof(*pFmtProps));
    if (uvk_ensure_probe(p->inst) != 0) return;
    if ((uint32_t)format < 186U) {
        uvk_ensure_fmt_cache(p->inst);
        if (p->inst->fmt_cache_loaded) {
            *pFmtProps = p->inst->fmt_cache[(uint32_t)format];
            return;
        }
    }
    uint32_t req[2] = { 1U, (uint32_t)format };
    const void *rep = NULL;
    uint32_t rlen = 0;
    if (uvk_rpc(UGPU_OP_VK_GET_FORMAT_PROPS, req, sizeof(req), &rep, &rlen, NULL, 0, NULL) == 0 &&
        rlen >= sizeof(VkFormatProperties)) {
        memcpy(pFmtProps, rep, sizeof(*pFmtProps));
    }
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceFormatProperties2(
    VkPhysicalDevice pd, VkFormat format, VkFormatProperties2 *pFmtProps) {
    if (!pFmtProps) return;
    uvk_GetPhysicalDeviceFormatProperties(pd, format, &pFmtProps->formatProperties);
    for (VkBaseOutStructure *s = (VkBaseOutStructure *)pFmtProps->pNext; s; s = s->pNext) {
        if (s->sType == VK_STRUCTURE_TYPE_FORMAT_PROPERTIES_3) {
            VkFormatProperties3 *fp3 = (VkFormatProperties3 *)s;
            fp3->linearTilingFeatures  = (VkFormatFeatureFlags2)pFmtProps->formatProperties.linearTilingFeatures;
            fp3->optimalTilingFeatures = (VkFormatFeatureFlags2)pFmtProps->formatProperties.optimalTilingFeatures;
            fp3->bufferFeatures        = (VkFormatFeatureFlags2)pFmtProps->formatProperties.bufferFeatures;
        }
    }
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetPhysicalDeviceImageFormatProperties(
    VkPhysicalDevice pd, VkFormat format, VkImageType type, VkImageTiling tiling,
    VkImageUsageFlags usage, VkImageCreateFlags flags, VkImageFormatProperties *pProps) {
    (void)pd;
    if (!pProps) return VK_ERROR_FORMAT_NOT_SUPPORTED;
    uvk_img_fmt_req_t req = { (uint32_t)format, (uint32_t)type, (uint32_t)tiling, usage, flags };
    const void *rep = NULL;
    uint32_t rlen = 0;
    struct { int32_t vk_res; VkImageFormatProperties props; } r;
    if (uvk_rpc(UGPU_OP_VK_GET_IMAGE_FORMAT_PROPS, &req, sizeof(req), &rep, &rlen, NULL, 0, NULL) != 0 ||
        rlen < sizeof(r)) {
        return VK_ERROR_FORMAT_NOT_SUPPORTED;
    }
    memcpy(&r, rep, sizeof(r));
    *pProps = r.props;
    return (VkResult)r.vk_res;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetPhysicalDeviceImageFormatProperties2(
    VkPhysicalDevice pd, const VkPhysicalDeviceImageFormatInfo2 *pInfo, VkImageFormatProperties2 *pProps) {
    if (!pInfo || !pProps) return VK_ERROR_FORMAT_NOT_SUPPORTED;
    return uvk_GetPhysicalDeviceImageFormatProperties(
        pd, pInfo->format, pInfo->type, pInfo->tiling, pInfo->usage, pInfo->flags, &pProps->imageFormatProperties);
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceSparseImageFormatProperties(
    VkPhysicalDevice pd, VkFormat f, VkImageType t, VkSampleCountFlagBits s,
    VkImageUsageFlags u, VkImageTiling ti, uint32_t *pCount, VkSparseImageFormatProperties *pProps) {
    (void)pd; (void)f; (void)t; (void)s; (void)u; (void)ti; (void)pProps;
    if (pCount) *pCount = 0;
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceSparseImageFormatProperties2(
    VkPhysicalDevice pd, const VkPhysicalDeviceSparseImageFormatInfo2 *pInfo,
    uint32_t *pCount, VkSparseImageFormatProperties2 *pProps) {
    (void)pd; (void)pInfo; (void)pProps;
    if (pCount) *pCount = 0;
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceExternalBufferProperties(
    VkPhysicalDevice pd, const VkPhysicalDeviceExternalBufferInfo *pInfo, VkExternalBufferProperties *pProps) {
    (void)pd; (void)pInfo;
    if (pProps) memset(&pProps->externalMemoryProperties, 0, sizeof(pProps->externalMemoryProperties));
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceExternalFenceProperties(
    VkPhysicalDevice pd, const VkPhysicalDeviceExternalFenceInfo *pInfo, VkExternalFenceProperties *pProps) {
    (void)pd; (void)pInfo;
    if (pProps) {
        pProps->exportFromImportedHandleTypes = 0;
        pProps->compatibleHandleTypes = 0;
        pProps->externalFenceFeatures = 0;
    }
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetPhysicalDeviceExternalSemaphoreProperties(
    VkPhysicalDevice pd, const VkPhysicalDeviceExternalSemaphoreInfo *pInfo, VkExternalSemaphoreProperties *pProps) {
    (void)pd; (void)pInfo;
    if (pProps) {
        pProps->exportFromImportedHandleTypes = 0;
        pProps->compatibleHandleTypes = 0;
        pProps->externalSemaphoreFeatures = 0;
    }
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_EnumerateDeviceLayerProperties(
    VkPhysicalDevice pd, uint32_t *pCount, VkLayerProperties *pProps) {
    (void)pd; (void)pProps;
    if (pCount) *pCount = 0;
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_EnumerateDeviceExtensionProperties(
    VkPhysicalDevice pd, const char *pLayerName, uint32_t *pCount, VkExtensionProperties *pProps) {
    uvk_phys_dev_t *p = (uvk_phys_dev_t *)pd;
    if (pLayerName && pLayerName[0]) return VK_ERROR_LAYER_NOT_PRESENT;
    if (!p || !pCount || uvk_ensure_probe(p->inst) != 0) return VK_ERROR_INITIALIZATION_FAILED;
    if (!pProps) { *pCount = p->inst->num_dev_exts; return VK_SUCCESS; }
    uint32_t n = *pCount < p->inst->num_dev_exts ? *pCount : p->inst->num_dev_exts;
    memcpy(pProps, p->inst->dev_exts, (size_t)n * sizeof(VkExtensionProperties));
    *pCount = n;
    return (n < p->inst->num_dev_exts) ? VK_INCOMPLETE : VK_SUCCESS;
}

/* ============================================================================
 * 2. Device, Queue, Memory & Sync
 * ============================================================================ */

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateDevice(
    VkPhysicalDevice pd, const VkDeviceCreateInfo *pCreateInfo,
    const VkAllocationCallbacks *pAllocator, VkDevice *pDevice) {
    (void)pAllocator;
    uvk_phys_dev_t *p = (uvk_phys_dev_t *)pd;
    if (!p || !pCreateInfo || !pDevice) return VK_ERROR_INITIALIZATION_FAILED;

    VkPhysicalDeviceFeatures core_feats;
    memset(&core_feats, 0, sizeof(core_feats));
    int has_core_feats = 0;
    if (pCreateInfo->pEnabledFeatures) {
        core_feats = *pCreateInfo->pEnabledFeatures;
        has_core_feats = 1;
    }
    uvk_feats2_bundle_t ef;
    memset(&ef, 0, sizeof(ef));
    for (const VkBaseInStructure *s = (const VkBaseInStructure *)pCreateInfo->pNext; s; s = s->pNext) {
        switch ((uint32_t)s->sType) {
        case VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2:
            core_feats = ((const VkPhysicalDeviceFeatures2 *)s)->features;
            has_core_feats = 1;
            break;
#define F2_PACK(st, bit, fld) case st: ef.mask |= (bit); memcpy(&ef.fld, s, sizeof(ef.fld)); ef.fld.pNext = NULL; break
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_16BIT_STORAGE_FEATURES,                     UVK_F2_16BIT,        f16);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MULTIVIEW_FEATURES,                         UVK_F2_MULTIVIEW,    mv);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VARIABLE_POINTERS_FEATURES,                 UVK_F2_VAR_PTR,      vp);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROTECTED_MEMORY_FEATURES,                  UVK_F2_PROT_MEM,     pm);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SAMPLER_YCBCR_CONVERSION_FEATURES,          UVK_F2_YCBCR,        yc);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_DRAW_PARAMETERS_FEATURES,            UVK_F2_DRAW_PARAMS,  sdp);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_FLOAT16_INT8_FEATURES,               UVK_F2_F16_I8,       f16i8);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_8BIT_STORAGE_FEATURES,                      UVK_F2_8BIT,         f8);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_TIMELINE_SEMAPHORE_FEATURES,                UVK_F2_TIMELINE,     tl);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGELESS_FRAMEBUFFER_FEATURES,             UVK_F2_IMAGELESS_FB, ilfb);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SEPARATE_DEPTH_STENCIL_LAYOUTS_FEATURES,    UVK_F2_SEP_DS_LAY,   sdsl);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_UNIFORM_BUFFER_STANDARD_LAYOUT_FEATURES,    UVK_F2_UBO_STD,      ubsl);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_MEMORY_MODEL_FEATURES,               UVK_F2_VK_MEM_MODEL, vmm);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SCALAR_BLOCK_LAYOUT_FEATURES,               UVK_F2_SCALAR_BLK,   sbl);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_INDEX_TYPE_UINT8_FEATURES_EXT,              UVK_F2_IDX_U8,       u8idx);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_4444_FORMATS_FEATURES_EXT,                  UVK_F2_4444_FMTS,    f4444);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGE_ROBUSTNESS_FEATURES_EXT,              UVK_F2_IMG_ROBUST,   imgrob);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_CUSTOM_BORDER_COLOR_FEATURES_EXT,           UVK_F2_CUSTOM_BC,    cbc);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROVOKING_VERTEX_FEATURES_EXT,              UVK_F2_PROVOKING,    pv);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_LINE_RASTERIZATION_FEATURES_EXT,            UVK_F2_LINE_RAST,    lr);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_TRANSFORM_FEEDBACK_FEATURES_EXT,            UVK_F2_XFB,          tf);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_HOST_QUERY_RESET_FEATURES,                  UVK_F2_HOST_QRESET,  hqr);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VERTEX_ATTRIBUTE_DIVISOR_FEATURES_EXT,      UVK_F2_VTX_DIV,      vad);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DEPTH_CLIP_ENABLE_FEATURES_EXT,             UVK_F2_DEPTH_CLIP,   dce);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_BUFFER_DEVICE_ADDRESS_FEATURES,             UVK_F2_BDA,          bda);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_SUBGROUP_EXTENDED_TYPES_FEATURES,    UVK_F2_SUBGROUP_EXT, sget);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SUBGROUP_SIZE_CONTROL_FEATURES,             UVK_F2_SUBGROUP_SZ,  sgs);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SYNCHRONIZATION_2_FEATURES,                 UVK_F2_SYNC2,        sync2);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DYNAMIC_RENDERING_FEATURES,                 UVK_F2_DYNR,         dynr);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MAINTENANCE_4_FEATURES,                     UVK_F2_MAINT4,       m4);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_DEMOTE_TO_HELPER_INVOCATION_FEATURES, UVK_F2_DEMOTE,      demote);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MAINTENANCE_5_FEATURES_KHR,                 UVK_F2_MAINT5,       m5);
        F2_PACK(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ROBUSTNESS_2_FEATURES_EXT,                  UVK_F2_ROB2,         rob2);
#undef F2_PACK
        case VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_1_FEATURES: {
            const VkPhysicalDeviceVulkan11Features *v11 = (const VkPhysicalDeviceVulkan11Features *)s;
            if (v11->storageBuffer16BitAccess || v11->uniformAndStorageBuffer16BitAccess ||
                v11->storagePushConstant16 || v11->storageInputOutput16) {
                ef.mask |= UVK_F2_16BIT;
                ef.f16.storageBuffer16BitAccess = v11->storageBuffer16BitAccess;
                ef.f16.uniformAndStorageBuffer16BitAccess = v11->uniformAndStorageBuffer16BitAccess;
                ef.f16.storagePushConstant16 = v11->storagePushConstant16;
                ef.f16.storageInputOutput16 = v11->storageInputOutput16;
            }
            if (v11->multiview || v11->multiviewGeometryShader || v11->multiviewTessellationShader) {
                ef.mask |= UVK_F2_MULTIVIEW;
                ef.mv.multiview = v11->multiview;
                ef.mv.multiviewGeometryShader = v11->multiviewGeometryShader;
                ef.mv.multiviewTessellationShader = v11->multiviewTessellationShader;
            }
            if (v11->variablePointersStorageBuffer || v11->variablePointers) {
                ef.mask |= UVK_F2_VAR_PTR;
                ef.vp.variablePointersStorageBuffer = v11->variablePointersStorageBuffer;
                ef.vp.variablePointers = v11->variablePointers;
            }
            if (v11->protectedMemory) { ef.mask |= UVK_F2_PROT_MEM; ef.pm.protectedMemory = v11->protectedMemory; }
            if (v11->samplerYcbcrConversion) { ef.mask |= UVK_F2_YCBCR; ef.yc.samplerYcbcrConversion = v11->samplerYcbcrConversion; }
            if (v11->shaderDrawParameters) { ef.mask |= UVK_F2_DRAW_PARAMS; ef.sdp.shaderDrawParameters = v11->shaderDrawParameters; }
            break;
        }
        case VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES: {
            const VkPhysicalDeviceVulkan12Features *v12 = (const VkPhysicalDeviceVulkan12Features *)s;
            if (v12->storageBuffer8BitAccess || v12->uniformAndStorageBuffer8BitAccess || v12->storagePushConstant8) {
                ef.mask |= UVK_F2_8BIT;
                ef.f8.storageBuffer8BitAccess = v12->storageBuffer8BitAccess;
                ef.f8.uniformAndStorageBuffer8BitAccess = v12->uniformAndStorageBuffer8BitAccess;
                ef.f8.storagePushConstant8 = v12->storagePushConstant8;
            }
            if (v12->shaderFloat16 || v12->shaderInt8) {
                ef.mask |= UVK_F2_F16_I8;
                ef.f16i8.shaderFloat16 = v12->shaderFloat16;
                ef.f16i8.shaderInt8 = v12->shaderInt8;
            }
            if (v12->scalarBlockLayout) { ef.mask |= UVK_F2_SCALAR_BLK; ef.sbl.scalarBlockLayout = v12->scalarBlockLayout; }
            if (v12->imagelessFramebuffer) { ef.mask |= UVK_F2_IMAGELESS_FB; ef.ilfb.imagelessFramebuffer = v12->imagelessFramebuffer; }
            if (v12->uniformBufferStandardLayout) { ef.mask |= UVK_F2_UBO_STD; ef.ubsl.uniformBufferStandardLayout = v12->uniformBufferStandardLayout; }
            if (v12->shaderSubgroupExtendedTypes) { ef.mask |= UVK_F2_SUBGROUP_EXT; ef.sget.shaderSubgroupExtendedTypes = v12->shaderSubgroupExtendedTypes; }
            if (v12->separateDepthStencilLayouts) { ef.mask |= UVK_F2_SEP_DS_LAY; ef.sdsl.separateDepthStencilLayouts = v12->separateDepthStencilLayouts; }
            if (v12->hostQueryReset) { ef.mask |= UVK_F2_HOST_QRESET; ef.hqr.hostQueryReset = v12->hostQueryReset; }
            if (v12->timelineSemaphore) { ef.mask |= UVK_F2_TIMELINE; ef.tl.timelineSemaphore = v12->timelineSemaphore; }
            if (v12->bufferDeviceAddress || v12->bufferDeviceAddressCaptureReplay || v12->bufferDeviceAddressMultiDevice) {
                ef.mask |= UVK_F2_BDA;
                ef.bda.bufferDeviceAddress = v12->bufferDeviceAddress;
                ef.bda.bufferDeviceAddressCaptureReplay = v12->bufferDeviceAddressCaptureReplay;
                ef.bda.bufferDeviceAddressMultiDevice = v12->bufferDeviceAddressMultiDevice;
            }
            if (v12->vulkanMemoryModel || v12->vulkanMemoryModelDeviceScope) {
                ef.mask |= UVK_F2_VK_MEM_MODEL;
                ef.vmm.vulkanMemoryModel = v12->vulkanMemoryModel;
                ef.vmm.vulkanMemoryModelDeviceScope = v12->vulkanMemoryModelDeviceScope;
                ef.vmm.vulkanMemoryModelAvailabilityVisibilityChains = v12->vulkanMemoryModelAvailabilityVisibilityChains;
            }
            break;
        }
        case VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES: {
            const VkPhysicalDeviceVulkan13Features *v13 = (const VkPhysicalDeviceVulkan13Features *)s;
            if (v13->robustImageAccess) { ef.mask |= UVK_F2_IMG_ROBUST; ef.imgrob.robustImageAccess = v13->robustImageAccess; }
            if (v13->shaderDemoteToHelperInvocation) { ef.mask |= UVK_F2_DEMOTE; ef.demote.shaderDemoteToHelperInvocation = v13->shaderDemoteToHelperInvocation; }
            if (v13->subgroupSizeControl || v13->computeFullSubgroups) {
                ef.mask |= UVK_F2_SUBGROUP_SZ;
                ef.sgs.subgroupSizeControl = v13->subgroupSizeControl;
                ef.sgs.computeFullSubgroups = v13->computeFullSubgroups;
            }
            if (v13->synchronization2) { ef.mask |= UVK_F2_SYNC2; ef.sync2.synchronization2 = v13->synchronization2; }
            if (v13->dynamicRendering) { ef.mask |= UVK_F2_DYNR; ef.dynr.dynamicRendering = v13->dynamicRendering; }
            if (v13->maintenance4) { ef.mask |= UVK_F2_MAINT4; ef.m4.maintenance4 = v13->maintenance4; }
            break;
        }
        default:
            break;
        }
    }

    uvk_wr_t wr;
    uvk_wr_init(&wr, 512 + sizeof(ef));
    uvk_create_dev_req_t hdr = {0};
    hdr.num_queue_reqs = pCreateInfo->queueCreateInfoCount > UGPU_VK_MAX_QUEUES
        ? UGPU_VK_MAX_QUEUES : pCreateInfo->queueCreateInfoCount;
    hdr.num_exts = pCreateInfo->enabledExtensionCount > 96 ? 96 : pCreateInfo->enabledExtensionCount;
    hdr.has_features = has_core_feats ? 1U : 0U;
    hdr.has_ext_feats = (ef.mask != 0) ? 1U : 0U;
    uvk_wr_bytes(&wr, &hdr, sizeof(hdr));

    for (uint32_t i = 0; i < hdr.num_queue_reqs; i++) {
        uvk_queue_req_t qr = { pCreateInfo->pQueueCreateInfos[i].queueFamilyIndex,
                               pCreateInfo->pQueueCreateInfos[i].queueCount };
        uvk_wr_bytes(&wr, &qr, sizeof(qr));
    }
    if (hdr.has_features) {
        uvk_wr_bytes(&wr, &core_feats, sizeof(VkPhysicalDeviceFeatures));
    }
    for (uint32_t i = 0; i < hdr.num_exts; i++) {
        char ename[256];
        memset(ename, 0, sizeof(ename));
        if (pCreateInfo->ppEnabledExtensionNames && pCreateInfo->ppEnabledExtensionNames[i])
            snprintf(ename, sizeof(ename), "%s", pCreateInfo->ppEnabledExtensionNames[i]);
        uvk_wr_bytes(&wr, ename, sizeof(ename));
    }
    if (hdr.has_ext_feats) {
        uvk_wr_bytes(&wr, &ef, sizeof(ef));
    }

    const void *rep_p = NULL;
    uint32_t rlen = 0;
    int rc = uvk_rpc(UGPU_OP_VK_CREATE_DEVICE, wr.buf, (uint32_t)wr.len, &rep_p, &rlen, NULL, 0, NULL);
    uvk_wr_free(&wr);
    if (rc != 0 || rlen < sizeof(uvk_create_dev_rep_t)) return VK_ERROR_INITIALIZATION_FAILED;

    uvk_create_dev_rep_t rep;
    memcpy(&rep, rep_p, sizeof(rep));
    if (rep.vk_res != VK_SUCCESS) return (VkResult)rep.vk_res;

    uvk_device_t *dev = (uvk_device_t *)calloc(1, sizeof(*dev));
    if (!dev) {
        uint32_t did = rep.dev_id;
        (void)uvk_rpc(UGPU_OP_VK_DESTROY_DEVICE, &did, 4, NULL, NULL, NULL, 0, NULL);
        return VK_ERROR_OUT_OF_HOST_MEMORY;
    }
    set_loader_magic_value(dev);
    dev->pd = p;
    dev->host_id = rep.dev_id;
    dev->num_queues = rep.num_queues > UGPU_VK_MAX_QUEUES ? UGPU_VK_MAX_QUEUES : rep.num_queues;
    pthread_mutex_init(&dev->mem_mtx, NULL);
    pthread_mutex_init(&dev->cmd_ring_mtx, NULL);
    atomic_init(&dev->cmd_ring_dirty, 0);
    atomic_init(&dev->has_shader_buf_write, 0);
    atomic_init(&dev->mapped_image_cnt, 0);
    for (uint32_t i = 0; i < dev->num_queues; i++) {
        set_loader_magic_value(&dev->queues[i]);
        dev->queues[i].dev = dev;
        dev->queues[i].host_id = rep.queue_ids[i];
        dev->queues[i].qf_idx = rep.queue_fams[i];
        dev->queues[i].q_idx = rep.queue_idxs[i];
    }
    *pDevice = (VkDevice)dev;
    return VK_SUCCESS;
}

static VKAPI_ATTR void VKAPI_CALL uvk_DestroyDevice(
    VkDevice device, const VkAllocationCallbacks *pAllocator) {
    (void)pAllocator;
    uvk_device_t *d = (uvk_device_t *)device;
    if (!d) return;
    /* Drain & cleanly shut down per-device ordered command ring before destroying host VkDevice! */
    pthread_mutex_lock(&d->cmd_ring_mtx);
    if (d->cmd_ring_connected) {
        if (d->cmd_ring_pid == getpid() && !d->cmd_ring.peer_dead) {
            (void)ugpu_guest_call_sync(&d->cmd_ring, UGPU_OP_QUIT, 0, NULL, 0,
                                       NULL, 0, NULL, NULL, NULL, 0, NULL);
        }
        ugpu_ring_close(&d->cmd_ring);
        d->cmd_ring_connected = 0;
        atomic_store_explicit(&d->cmd_ring_dirty, 0, memory_order_release);
    }
    pthread_mutex_unlock(&d->cmd_ring_mtx);
    uint32_t did = d->host_id;
    (void)uvk_rpc(UGPU_OP_VK_DESTROY_DEVICE, &did, 4, NULL, NULL, NULL, 0, NULL);
    pthread_mutex_destroy(&d->cmd_ring_mtx);
    pthread_mutex_destroy(&d->mem_mtx);
    free(d);
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetDeviceQueue(
    VkDevice device, uint32_t qf_idx, uint32_t q_idx, VkQueue *pQueue) {
    uvk_device_t *d = (uvk_device_t *)device;
    if (!d || !pQueue) return;
    for (uint32_t i = 0; i < d->num_queues; i++) {
        if (d->queues[i].qf_idx == qf_idx && d->queues[i].q_idx == q_idx) {
            *pQueue = (VkQueue)&d->queues[i];
            return;
        }
    }
    *pQueue = d->num_queues ? (VkQueue)&d->queues[0] : VK_NULL_HANDLE;
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetDeviceQueue2(
    VkDevice device, const VkDeviceQueueInfo2 *pInfo, VkQueue *pQueue) {
    if (!pInfo) return;
    uvk_GetDeviceQueue(device, pInfo->queueFamilyIndex, pInfo->queueIndex, pQueue);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_DeviceWaitIdle(VkDevice device) {
    uvk_device_t *d = (uvk_device_t *)device;
    if (!d) return VK_ERROR_DEVICE_LOST;
    uvk_dev_drain_cmd_ring(d);
    pthread_mutex_lock(&d->mem_mtx);
    uint64_t w_ep = d->last_write_epoch;
    int need_h2g = (w_ep > d->synced_write_epoch);
    pthread_mutex_unlock(&d->mem_mtx);
    uvk_mem_range_t *rng = NULL;
    uint32_t n = 0;
    if (need_h2g) uvk_collect_mapped_coherent(d, &rng, &n, 1, 1);
    uvk_wr_t wr;
    uvk_wr_init(&wr, 8 + (size_t)n * sizeof(*rng));
    uvk_wr_u32(&wr, d->host_id);
    uvk_wr_u32(&wr, n);
    if (n > 0) uvk_wr_bytes(&wr, rng, (size_t)n * sizeof(*rng));
    VkResult vr = (VkResult)uvk_rpc_res(UGPU_OP_VK_DEVICE_WAIT_IDLE, wr.buf, (uint32_t)wr.len);
    if (vr == VK_SUCCESS && need_h2g) {
        pthread_mutex_lock(&d->mem_mtx);
        if (d->last_write_epoch == w_ep && d->synced_write_epoch < w_ep) d->synced_write_epoch = w_ep;
        pthread_mutex_unlock(&d->mem_mtx);
    }
    uvk_wr_free(&wr);
    free(rng);
    return vr;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_QueueWaitIdle(VkQueue queue) {
    uvk_queue_t *q = (uvk_queue_t *)queue;
    if (!q || !q->dev) return VK_ERROR_DEVICE_LOST;
    uvk_device_t *d = q->dev;
    uvk_dev_drain_cmd_ring(d);
    pthread_mutex_lock(&d->mem_mtx);
    uint64_t w_ep = d->last_write_epoch;
    int need_h2g = (w_ep > d->synced_write_epoch);
    pthread_mutex_unlock(&d->mem_mtx);
    uvk_mem_range_t *rng = NULL;
    uint32_t n = 0;
    if (need_h2g) uvk_collect_mapped_coherent(d, &rng, &n, 1, 1);
    uvk_wr_t wr;
    uvk_wr_init(&wr, 12 + (size_t)n * sizeof(*rng));
    uvk_wr_u32(&wr, d->host_id);
    uvk_wr_u32(&wr, q->host_id);
    uvk_wr_u32(&wr, n);
    if (n > 0) uvk_wr_bytes(&wr, rng, (size_t)n * sizeof(*rng));
    VkResult vr = (VkResult)uvk_rpc_res(UGPU_OP_VK_QUEUE_WAIT_IDLE, wr.buf, (uint32_t)wr.len);
    if (vr == VK_SUCCESS && need_h2g && d->num_queues <= 1) {
        pthread_mutex_lock(&d->mem_mtx);
        if (d->last_write_epoch == w_ep && d->synced_write_epoch < w_ep) d->synced_write_epoch = w_ep;
        pthread_mutex_unlock(&d->mem_mtx);
    }
    uvk_wr_free(&wr);
    free(rng);
    return vr;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_QueueSubmit(
    VkQueue queue, uint32_t submitCount, const VkSubmitInfo *pSubmits, VkFence fence) {
    uvk_queue_t *q = (uvk_queue_t *)queue;
    if (!q || !q->dev) return VK_ERROR_DEVICE_LOST;
    uvk_device_t *d = q->dev;

    int any_reads = 0;
    int any_writes = 0;
    int has_sbw = atomic_load_explicit(&d->has_shader_buf_write, memory_order_acquire);
    int has_mimg = (atomic_load_explicit(&d->mapped_image_cnt, memory_order_acquire) > 0);
    for (uint32_t i = 0; i < submitCount; i++) {
        const VkSubmitInfo *s = &pSubmits[i];
        for (uint32_t j = 0; j < s->commandBufferCount; j++) {
            uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)s->pCommandBuffers[j];
            if (!cb) continue;
            if (cb->reads_host_mem || (has_mimg && cb->has_img_op)) any_reads = 1;
            if (cb->writes_host_mem || (has_sbw && cb->has_draw) || (has_mimg && cb->has_img_op)) any_writes = 1;
        }
    }

    uvk_mem_range_t *frng = NULL;
    uint32_t fcnt = 0;
    pthread_mutex_lock(&d->mem_mtx);
    uint64_t ep = ++d->submit_epoch;
    if (any_writes) d->last_write_epoch = ep;
    if (fence != VK_NULL_HANDLE) {
        uint32_t fid = (uint32_t)(uintptr_t)fence;
        d->fence_ep_id[fid & 63U] = fid;
        d->fence_ep_val[fid & 63U] = ep;
    }
    pthread_mutex_unlock(&d->mem_mtx);
    if (any_reads) {
        uvk_collect_mapped_coherent(d, &frng, &fcnt, 0, 0);
    }

    uvk_wr_t wr;
    uvk_wr_init(&wr, 256 + (size_t)fcnt * sizeof(*frng));
    uvk_wr_u32(&wr, d->host_id);
    uvk_wr_u32(&wr, q->host_id);
    uvk_wr_u32(&wr, (uint32_t)(uintptr_t)fence);
    uvk_wr_u32(&wr, submitCount);
    uvk_wr_u32(&wr, fcnt);
    if (fcnt > 0) uvk_wr_bytes(&wr, frng, (size_t)fcnt * sizeof(*frng));

    for (uint32_t i = 0; i < submitCount; i++) {
        const VkSubmitInfo *s = &pSubmits[i];
        const VkTimelineSemaphoreSubmitInfo *tl = NULL;
        for (const VkBaseInStructure *pn = (const VkBaseInStructure *)s->pNext; pn; pn = pn->pNext) {
            if (pn->sType == VK_STRUCTURE_TYPE_TIMELINE_SEMAPHORE_SUBMIT_INFO) {
                tl = (const VkTimelineSemaphoreSubmitInfo *)pn;
                break;
            }
        }
        uvk_wr_u32(&wr, s->waitSemaphoreCount);
        uvk_wr_u32(&wr, s->commandBufferCount);
        uvk_wr_u32(&wr, s->signalSemaphoreCount);
        uvk_wr_u32(&wr, tl ? 1U : 0U);
        for (uint32_t j = 0; j < s->waitSemaphoreCount; j++)
            uvk_wr_u32(&wr, (uint32_t)(uintptr_t)s->pWaitSemaphores[j]);
        for (uint32_t j = 0; j < s->waitSemaphoreCount; j++)
            uvk_wr_u32(&wr, s->pWaitDstStageMask[j]);
        for (uint32_t j = 0; j < s->commandBufferCount; j++) {
            uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)s->pCommandBuffers[j];
            uvk_wr_u32(&wr, cb ? cb->host_id : 0);
        }
        for (uint32_t j = 0; j < s->signalSemaphoreCount; j++)
            uvk_wr_u32(&wr, (uint32_t)(uintptr_t)s->pSignalSemaphores[j]);
        if (tl) {
            uint32_t twc = tl->pWaitSemaphoreValues ? tl->waitSemaphoreValueCount : 0U;
            uint32_t tsc = tl->pSignalSemaphoreValues ? tl->signalSemaphoreValueCount : 0U;
            uvk_wr_u32(&wr, twc);
            uvk_wr_u32(&wr, tsc);
            if (twc > 0) uvk_wr_bytes(&wr, tl->pWaitSemaphoreValues, (size_t)twc * sizeof(uint64_t));
            if (tsc > 0) uvk_wr_bytes(&wr, tl->pSignalSemaphoreValues, (size_t)tsc * sizeof(uint64_t));
        }
    }

    /* Enqueue deferred primary CB recordings + QUEUE_SUBMIT asynchronously on d->cmd_ring!
     * Strictly FIFO-ordered across threads & zero mutex stall while host executes! */
    pthread_mutex_lock(&d->cmd_ring_mtx);
    int ok = (uvk_dev_ensure_cmd_ring_locked(d) == 0);
    for (uint32_t i = 0; i < submitCount && ok; i++) {
        const VkSubmitInfo *s = &pSubmits[i];
        for (uint32_t j = 0; j < s->commandBufferCount; j++) {
            uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)s->pCommandBuffers[j];
            if (cb && cb->pending_record) {
                cb->pending_record = 0;
                if (uvk_dev_cmd_send_async_locked(d, UGPU_OP_VK_RECORD_CMD_BUF,
                                                  cb->stream.buf, (uint32_t)cb->stream.len) != 0) {
                    ok = 0;
                    break;
                }
            }
        }
    }
    if (ok && uvk_dev_cmd_send_async_locked(d, UGPU_OP_VK_QUEUE_SUBMIT,
                                            wr.buf, (uint32_t)wr.len) != 0) {
        ok = 0;
    }
    if (ok && fence != VK_NULL_HANDLE) {
        uvk_dev_fence_mark_locked(d, (uint32_t)(uintptr_t)fence, d->cmd_ring_bytes_written);
    }
    pthread_mutex_unlock(&d->cmd_ring_mtx);

    uvk_wr_free(&wr);
    free(frng);
    return ok ? VK_SUCCESS : VK_ERROR_DEVICE_LOST;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_AllocateMemory(
    VkDevice device, const VkMemoryAllocateInfo *pAllocInfo,
    const VkAllocationCallbacks *pAllocator, VkDeviceMemory *pMemory) {
    (void)pAllocator;
    uvk_device_t *d = (uvk_device_t *)device;
    if (!d || !pAllocInfo || !pMemory) return VK_ERROR_OUT_OF_HOST_MEMORY;

    uvk_alloc_mem_req_t req = {0};
    req.dev_id = d->host_id;
    req.memory_type_index = pAllocInfo->memoryTypeIndex;
    req.allocation_size = pAllocInfo->allocationSize;
    for (const VkBaseInStructure *s = (const VkBaseInStructure *)pAllocInfo->pNext; s; s = s->pNext) {
        if (s->sType == VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO) {
            const VkMemoryDedicatedAllocateInfo *dai = (const VkMemoryDedicatedAllocateInfo *)s;
            req.dedicated_image_id = (uint32_t)(uintptr_t)dai->image;
            req.dedicated_buffer_id = (uint32_t)(uintptr_t)dai->buffer;
        } else if (s->sType == VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_FLAGS_INFO) {
            const VkMemoryAllocateFlagsInfo *afi = (const VkMemoryAllocateFlagsInfo *)s;
            req.alloc_flags = afi->flags;
        }
    }

    const void *rep_p = NULL;
    uint32_t rlen = 0;
    int rfd = -1, nfds = 0;
    if (uvk_rpc(UGPU_OP_VK_ALLOC_MEMORY, &req, sizeof(req), &rep_p, &rlen, &rfd, 1, &nfds) != 0 ||
        rlen < sizeof(uvk_alloc_mem_rep_t)) {
        if (rfd >= 0) close(rfd);
        return VK_ERROR_OUT_OF_DEVICE_MEMORY;
    }
    uvk_alloc_mem_rep_t rep;
    memcpy(&rep, rep_p, sizeof(rep));
    if (rep.vk_res != VK_SUCCESS) {
        if (rfd >= 0) close(rfd);
        return (VkResult)rep.vk_res;
    }

    uvk_mem_t *m = (uvk_mem_t *)calloc(1, sizeof(*m));
    if (!m) {
        if (rfd >= 0) close(rfd);
        uvk_dev_destroy_obj_sync(d, UGPU_OP_VK_FREE_MEMORY, rep.mem_id);
        return VK_ERROR_OUT_OF_HOST_MEMORY;
    }
    m->dev = d;
    m->host_id = rep.mem_id;
    m->size = rep.has_fd ? rep.mapped_size : pAllocInfo->allocationSize;
    m->shm_fd = (rep.has_fd && nfds > 0) ? rfd : -1;
    m->is_coherent = (rep.is_coherent & 1U) ? 1U : 0U;
    m->zero_copy_coherent = (rep.is_coherent & 2U) ? 1U : 0U;
    m->is_zero_copy = (rep.is_coherent & 4U) ? 1U : 0U;
    pthread_mutex_lock(&d->mem_mtx);
    m->last_sync_epoch = d->last_write_epoch;
    pthread_mutex_unlock(&d->mem_mtx);
    *pMemory = (VkDeviceMemory)(uintptr_t)m;
    return VK_SUCCESS;
}

static VKAPI_ATTR void VKAPI_CALL uvk_FreeMemory(
    VkDevice device, VkDeviceMemory memory, const VkAllocationCallbacks *pAllocator) {
    (void)pAllocator;
    uvk_device_t *d = (uvk_device_t *)device;
    uvk_mem_t *m = (uvk_mem_t *)(uintptr_t)memory;
    if (!d || !m) return;
    pthread_mutex_lock(&d->mem_mtx);
    if (m->is_mapped && m->has_image) {
        atomic_fetch_sub_explicit(&d->mapped_image_cnt, 1, memory_order_release);
    }
    m->is_mapped = 0;
    uvk_mem_t **pp = &d->mapped_list;
    while (*pp) {
        if (*pp == m) { *pp = m->next_mapped; break; }
        pp = &(*pp)->next_mapped;
    }
    pthread_mutex_unlock(&d->mem_mtx);
    if (m->base_map && m->base_map != MAP_FAILED && m->size > 0) {
        munmap(m->base_map, (size_t)m->size);
    }
    if (m->shm_fd >= 0) close(m->shm_fd);
    /* Sync on d->cmd_ring so any prior async vkDestroyBuffer/Image finishes before vkFreeMemory */
    uvk_dev_destroy_obj_sync(d, UGPU_OP_VK_FREE_MEMORY, m->host_id);
    free(m);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_MapMemory(
    VkDevice device, VkDeviceMemory memory, VkDeviceSize offset, VkDeviceSize size,
    VkMemoryMapFlags flags, void **ppData) {
    (void)flags;
    uvk_device_t *d = (uvk_device_t *)device;
    uvk_mem_t *m = (uvk_mem_t *)(uintptr_t)memory;
    if (!d || !m || !ppData || m->shm_fd < 0) return VK_ERROR_MEMORY_MAP_FAILED;

    if (!m->base_map) {
        void *p = mmap(NULL, (size_t)m->size, PROT_READ | PROT_WRITE, MAP_SHARED, m->shm_fd, 0);
        if (p == MAP_FAILED) return VK_ERROR_MEMORY_MAP_FAILED;
        m->base_map = p;
    }
    uint64_t rsz = (size == VK_WHOLE_SIZE || offset + size > m->size) ? (m->size - offset) : size;

    int need_h2g = 0;
    pthread_mutex_lock(&d->mem_mtx);
    if (((m->is_coherent && !m->zero_copy_coherent) || !m->is_zero_copy) && m->last_sync_epoch < d->last_write_epoch) {
        need_h2g = 1;
        m->last_sync_epoch = d->last_write_epoch;
    }
    m->map_off = offset;
    m->map_sz = rsz;
    if (!m->is_mapped) {
        m->is_mapped = 1;
        if (m->has_image) {
            atomic_fetch_add_explicit(&d->mapped_image_cnt, 1, memory_order_release);
        }
        m->next_mapped = d->mapped_list;
        d->mapped_list = m;
    }
    pthread_mutex_unlock(&d->mem_mtx);

    if (need_h2g && rsz > 0) {
        uvk_dev_drain_cmd_ring(d);
        struct { uvk_mem_ranges_req_t hdr; uvk_mem_range_t rng; } req;
        req.hdr.dev_id = d->host_id;
        req.hdr.num_ranges = 1;
        req.rng.mem_id = m->host_id;
        req.rng._pad = 0;
        req.rng.offset = offset;
        req.rng.size = rsz;
        (void)uvk_rpc_res(UGPU_OP_VK_INVALIDATE_MEMORY, &req, sizeof(req));
    }

    *ppData = (uint8_t *)m->base_map + offset;
    return VK_SUCCESS;
}

static VKAPI_ATTR void VKAPI_CALL uvk_UnmapMemory(VkDevice device, VkDeviceMemory memory) {
    uvk_device_t *d = (uvk_device_t *)device;
    uvk_mem_t *m = (uvk_mem_t *)(uintptr_t)memory;
    if (!d || !m || !m->is_mapped) return;

    uint64_t off = m->map_off, sz = m->map_sz;
    int flush_coh = (m->is_coherent && !m->zero_copy_coherent);
    pthread_mutex_lock(&d->mem_mtx);
    if (m->is_mapped && m->has_image) {
        atomic_fetch_sub_explicit(&d->mapped_image_cnt, 1, memory_order_release);
    }
    m->is_mapped = 0;
    uvk_mem_t **pp = &d->mapped_list;
    while (*pp) {
        if (*pp == m) { *pp = m->next_mapped; break; }
        pp = &(*pp)->next_mapped;
    }
    m->next_mapped = NULL;
    pthread_mutex_unlock(&d->mem_mtx);

    if (flush_coh && sz > 0) {
        struct { uvk_mem_ranges_req_t hdr; uvk_mem_range_t rng; } req;
        req.hdr.dev_id = d->host_id;
        req.hdr.num_ranges = 1;
        req.rng.mem_id = m->host_id;
        req.rng._pad = 0;
        req.rng.offset = off;
        req.rng.size = sz;
        (void)uvk_rpc_res(UGPU_OP_VK_FLUSH_MEMORY, &req, sizeof(req));
    }
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_FlushMappedMemoryRanges(
    VkDevice device, uint32_t count, const VkMappedMemoryRange *pRanges) {
    uvk_device_t *d = (uvk_device_t *)device;
    if (!d || count == 0) return VK_SUCCESS;
    uint32_t need = 0;
    for (uint32_t i = 0; i < count; i++) {
        uvk_mem_t *m = (uvk_mem_t *)(uintptr_t)pRanges[i].memory;
        if (m && !m->zero_copy_coherent) need++;
    }
    if (need == 0) return VK_SUCCESS;
    uvk_wr_t wr;
    uvk_wr_init(&wr, sizeof(uvk_mem_ranges_req_t) + (size_t)need * sizeof(uvk_mem_range_t));
    uvk_mem_ranges_req_t h = { d->host_id, need };
    uvk_wr_bytes(&wr, &h, sizeof(h));
    for (uint32_t i = 0; i < count; i++) {
        uvk_mem_t *m = (uvk_mem_t *)(uintptr_t)pRanges[i].memory;
        if (!m || m->zero_copy_coherent) continue;
        uvk_mem_range_t r = { m->host_id, 0, pRanges[i].offset, pRanges[i].size };
        uvk_wr_bytes(&wr, &r, sizeof(r));
    }
    VkResult vr = (VkResult)uvk_rpc_res(UGPU_OP_VK_FLUSH_MEMORY, wr.buf, (uint32_t)wr.len);
    uvk_wr_free(&wr);
    return vr;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_InvalidateMappedMemoryRanges(
    VkDevice device, uint32_t count, const VkMappedMemoryRange *pRanges) {
    uvk_device_t *d = (uvk_device_t *)device;
    if (!d || count == 0) return VK_SUCCESS;
    uint32_t need = 0;
    for (uint32_t i = 0; i < count; i++) {
        uvk_mem_t *m = (uvk_mem_t *)(uintptr_t)pRanges[i].memory;
        if (m && !m->zero_copy_coherent) need++;
    }
    if (need == 0) return VK_SUCCESS;
    uvk_dev_drain_cmd_ring(d);
    uvk_wr_t wr;
    uvk_wr_init(&wr, sizeof(uvk_mem_ranges_req_t) + (size_t)need * sizeof(uvk_mem_range_t));
    uvk_mem_ranges_req_t h = { d->host_id, need };
    uvk_wr_bytes(&wr, &h, sizeof(h));
    for (uint32_t i = 0; i < count; i++) {
        uvk_mem_t *m = (uvk_mem_t *)(uintptr_t)pRanges[i].memory;
        if (!m || m->zero_copy_coherent) continue;
        uvk_mem_range_t r = { m->host_id, 0, pRanges[i].offset, pRanges[i].size };
        uvk_wr_bytes(&wr, &r, sizeof(r));
    }
    VkResult vr = (VkResult)uvk_rpc_res(UGPU_OP_VK_INVALIDATE_MEMORY, wr.buf, (uint32_t)wr.len);
    uvk_wr_free(&wr);
    return vr;
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetDeviceMemoryCommitment(
    VkDevice device, VkDeviceMemory memory, VkDeviceSize *pCommit) {
    (void)device;
    uvk_mem_t *m = (uvk_mem_t *)(uintptr_t)memory;
    if (pCommit) *pCommit = m ? m->size : 0;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateFence(
    VkDevice dev, const VkFenceCreateInfo *ci, const VkAllocationCallbacks *a, VkFence *out) {
    (void)a;
    uvk_device_t *d = (uvk_device_t *)dev;
    uint32_t req[2] = { d->host_id, ci ? ci->flags : 0 };
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_FENCE, req, sizeof(req), &id);
    if (vr == VK_SUCCESS) {
        pthread_mutex_lock(&d->cmd_ring_mtx);
        uvk_dev_fence_mark_locked(d, id, 0ULL);
        pthread_mutex_unlock(&d->cmd_ring_mtx);
        *out = (VkFence)(uintptr_t)id;
    }
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyFence(VkDevice dev, VkFence f, const VkAllocationCallbacks *a) {
    (void)a;
    uvk_device_t *d = (uvk_device_t *)dev;
    uint32_t fid = (uint32_t)(uintptr_t)f;
    if (d && fid) {
        pthread_mutex_lock(&d->mem_mtx);
        if (d->fence_ep_id[fid & 63U] == fid) d->fence_ep_id[fid & 63U] = 0;
        pthread_mutex_unlock(&d->mem_mtx);
        pthread_mutex_lock(&d->cmd_ring_mtx);
        if (d->fence_cmd_id[fid & 63U] == fid) d->fence_cmd_id[fid & 63U] = 0;
        pthread_mutex_unlock(&d->cmd_ring_mtx);
    }
    uvk_dev_destroy_obj_async(d, UGPU_OP_VK_DESTROY_FENCE, fid);
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_ResetFences(VkDevice dev, uint32_t cnt, const VkFence *fs) {
    uvk_device_t *d = (uvk_device_t *)dev;
    if (!d || cnt == 0) return VK_SUCCESS;
    pthread_mutex_lock(&d->mem_mtx);
    for (uint32_t i = 0; i < cnt; i++) {
        uint32_t fid = (uint32_t)(uintptr_t)fs[i];
        if (d->fence_ep_id[fid & 63U] == fid) d->fence_ep_id[fid & 63U] = 0;
    }
    pthread_mutex_unlock(&d->mem_mtx);
    uvk_wr_t wr; uvk_wr_init(&wr, 8 + (size_t)cnt * 4U);
    uvk_wr_u32(&wr, d->host_id); uvk_wr_u32(&wr, cnt);
    for (uint32_t i = 0; i < cnt; i++) uvk_wr_u32(&wr, (uint32_t)(uintptr_t)fs[i]);
    pthread_mutex_lock(&d->cmd_ring_mtx);
    int rc = uvk_dev_cmd_send_async_locked(d, UGPU_OP_VK_RESET_FENCES, wr.buf, (uint32_t)wr.len);
    if (rc == 0) {
        uint64_t pos = d->cmd_ring_bytes_written;
        for (uint32_t i = 0; i < cnt; i++) {
            uvk_dev_fence_mark_locked(d, (uint32_t)(uintptr_t)fs[i], pos);
        }
    }
    pthread_mutex_unlock(&d->cmd_ring_mtx);
    uvk_wr_free(&wr);
    return (rc == 0) ? VK_SUCCESS : VK_ERROR_DEVICE_LOST;
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetFenceStatus(VkDevice dev, VkFence f) {
    uvk_device_t *d = (uvk_device_t *)dev;
    pthread_mutex_lock(&d->mem_mtx);
    uint64_t w_ep = d->last_write_epoch;
    int need_h2g = (w_ep > d->synced_write_epoch);
    pthread_mutex_unlock(&d->mem_mtx);
    uvk_mem_range_t *rng = NULL; uint32_t n = 0;
    if (need_h2g) uvk_collect_mapped_coherent(d, &rng, &n, 0, 1);
    uvk_wr_t wr; uvk_wr_init(&wr, 12 + (size_t)n * sizeof(*rng));
    uvk_wr_u32(&wr, d->host_id); uvk_wr_u32(&wr, (uint32_t)(uintptr_t)f); uvk_wr_u32(&wr, n);
    if (n > 0) uvk_wr_bytes(&wr, rng, (size_t)n * sizeof(*rng));
    VkResult vr = (VkResult)uvk_dev_cmd_rpc_res(d, UGPU_OP_VK_GET_FENCE_STATUS, wr.buf, (uint32_t)wr.len);
    uvk_wr_free(&wr); free(rng);
    return vr;
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_WaitForFences(
    VkDevice dev, uint32_t cnt, const VkFence *fs, VkBool32 waitAll, uint64_t timeout) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uvk_dev_drain_cmd_ring_for_fences(d, cnt, fs);
    pthread_mutex_lock(&d->mem_mtx);
    uint64_t w_ep = d->last_write_epoch;
    int need_h2g = (w_ep > d->synced_write_epoch);
    pthread_mutex_unlock(&d->mem_mtx);
    uvk_mem_range_t *rng = NULL; uint32_t n = 0;
    if (need_h2g) uvk_collect_mapped_coherent(d, &rng, &n, 1, 1);
    uvk_wr_t wr; uvk_wr_init(&wr, 24 + (size_t)cnt * 4U + (size_t)n * sizeof(*rng));
    uvk_wr_u32(&wr, d->host_id);
    uvk_wr_u32(&wr, cnt);
    uvk_wr_u32(&wr, waitAll ? 1U : 0U);
    uvk_wr_u32(&wr, n);
    uvk_wr_u64(&wr, timeout);
    for (uint32_t i = 0; i < cnt; i++) uvk_wr_u32(&wr, (uint32_t)(uintptr_t)fs[i]);
    if (n > 0) uvk_wr_bytes(&wr, rng, (size_t)n * sizeof(*rng));
    VkResult vr = (VkResult)uvk_rpc_res(UGPU_OP_VK_WAIT_FENCES, wr.buf, (uint32_t)wr.len);
    if (vr == VK_SUCCESS && need_h2g && d->num_queues <= 1 && (waitAll || cnt == 1)) {
        pthread_mutex_lock(&d->mem_mtx);
        uint64_t max_ep = 0;
        for (uint32_t i = 0; i < cnt; i++) {
            uint32_t fid = (uint32_t)(uintptr_t)fs[i];
            if (d->fence_ep_id[fid & 63U] == fid && d->fence_ep_val[fid & 63U] > max_ep) {
                max_ep = d->fence_ep_val[fid & 63U];
            }
        }
        if (max_ep >= w_ep && d->last_write_epoch == w_ep && d->synced_write_epoch < w_ep) {
            d->synced_write_epoch = w_ep;
        }
        pthread_mutex_unlock(&d->mem_mtx);
    }
    uvk_wr_free(&wr); free(rng);
    return vr;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateSemaphore(
    VkDevice dev, const VkSemaphoreCreateInfo *ci, const VkAllocationCallbacks *a, VkSemaphore *out) {
    (void)a;
    uint32_t stype = (uint32_t)VK_SEMAPHORE_TYPE_BINARY;
    uint64_t ival = 0;
    if (ci) {
        for (const VkBaseInStructure *pn = (const VkBaseInStructure *)ci->pNext; pn; pn = pn->pNext) {
            if (pn->sType == VK_STRUCTURE_TYPE_SEMAPHORE_TYPE_CREATE_INFO) {
                const VkSemaphoreTypeCreateInfo *tci = (const VkSemaphoreTypeCreateInfo *)pn;
                stype = (uint32_t)tci->semaphoreType;
                ival = tci->initialValue;
                break;
            }
        }
    }
    uvk_wr_t wr; uvk_wr_init(&wr, 24);
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, ci ? ci->flags : 0);
    uvk_wr_u32(&wr, stype);
    uvk_wr_u64(&wr, ival);
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_SEMAPHORE, wr.buf, (uint32_t)wr.len, &id);
    uvk_wr_free(&wr);
    if (vr == VK_SUCCESS) *out = (VkSemaphore)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroySemaphore(VkDevice dev, VkSemaphore s, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_SEMAPHORE, (uint32_t)(uintptr_t)s);
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetSemaphoreCounterValue(
    VkDevice dev, VkSemaphore semaphore, uint64_t *pValue) {
    uvk_device_t *d = (uvk_device_t *)dev;
    pthread_mutex_lock(&d->mem_mtx);
    uint64_t w_ep = d->last_write_epoch;
    int need_h2g = (w_ep > d->synced_write_epoch);
    pthread_mutex_unlock(&d->mem_mtx);
    uvk_mem_range_t *rng = NULL; uint32_t n = 0;
    if (need_h2g) uvk_collect_mapped_coherent(d, &rng, &n, 0, 1);
    uvk_wr_t wr; uvk_wr_init(&wr, 12 + (size_t)n * sizeof(*rng));
    uvk_wr_u32(&wr, d->host_id);
    uvk_wr_u32(&wr, (uint32_t)(uintptr_t)semaphore);
    uvk_wr_u32(&wr, n);
    if (n > 0) uvk_wr_bytes(&wr, rng, (size_t)n * sizeof(*rng));
    uint32_t rlen = 0;
    struct { int32_t vk_res; uint32_t _pad; uint64_t value; } rep;
    int rpc_rc = uvk_dev_cmd_rpc(d, UGPU_OP_VK_GET_SEM_COUNTER, wr.buf, (uint32_t)wr.len, &rep, sizeof(rep), &rlen);
    uvk_wr_free(&wr); free(rng);
    if (rpc_rc != 0 || rlen < sizeof(rep)) {
        return VK_ERROR_DEVICE_LOST;
    }
    if (rep.vk_res == VK_SUCCESS && pValue) *pValue = rep.value;
    return (VkResult)rep.vk_res;
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_WaitSemaphores(
    VkDevice dev, const VkSemaphoreWaitInfo *pWaitInfo, uint64_t timeout) {
    uvk_device_t *d = (uvk_device_t *)dev;
    if (!d || !pWaitInfo) return VK_ERROR_DEVICE_LOST;
    uvk_dev_drain_cmd_ring(d);
    pthread_mutex_lock(&d->mem_mtx);
    int need_h2g = (d->last_write_epoch > d->synced_write_epoch);
    pthread_mutex_unlock(&d->mem_mtx);
    uvk_mem_range_t *rng = NULL; uint32_t n = 0;
    if (need_h2g) uvk_collect_mapped_coherent(d, &rng, &n, 1, 1);
    uvk_wr_t wr;
    uvk_wr_init(&wr, 24 + (size_t)pWaitInfo->semaphoreCount * 12U + (size_t)n * sizeof(*rng));
    uvk_wr_u32(&wr, d->host_id);
    uvk_wr_u32(&wr, pWaitInfo->flags);
    uvk_wr_u32(&wr, pWaitInfo->semaphoreCount);
    uvk_wr_u32(&wr, n);
    uvk_wr_u64(&wr, timeout);
    for (uint32_t i = 0; i < pWaitInfo->semaphoreCount; i++)
        uvk_wr_u32(&wr, (uint32_t)(uintptr_t)pWaitInfo->pSemaphores[i]);
    if (pWaitInfo->semaphoreCount > 0)
        uvk_wr_bytes(&wr, pWaitInfo->pValues, (size_t)pWaitInfo->semaphoreCount * sizeof(uint64_t));
    if (n > 0) uvk_wr_bytes(&wr, rng, (size_t)n * sizeof(*rng));
    VkResult vr = (VkResult)uvk_rpc_res(UGPU_OP_VK_WAIT_SEMAPHORES, wr.buf, (uint32_t)wr.len);
    uvk_wr_free(&wr); free(rng);
    return vr;
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_SignalSemaphore(
    VkDevice dev, const VkSemaphoreSignalInfo *pSignalInfo) {
    uvk_device_t *d = (uvk_device_t *)dev;
    if (!d || !pSignalInfo) return VK_ERROR_DEVICE_LOST;
    uvk_wr_t wr; uvk_wr_init(&wr, 16);
    uvk_wr_u32(&wr, d->host_id);
    uvk_wr_u32(&wr, (uint32_t)(uintptr_t)pSignalInfo->semaphore);
    uvk_wr_u64(&wr, pSignalInfo->value);
    VkResult vr = (VkResult)uvk_dev_cmd_rpc_res(d, UGPU_OP_VK_SIGNAL_SEMAPHORE, wr.buf, (uint32_t)wr.len);
    uvk_wr_free(&wr);
    return vr;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateEvent(
    VkDevice dev, const VkEventCreateInfo *ci, const VkAllocationCallbacks *a, VkEvent *out) {
    (void)a;
    uint32_t req[2] = { ((uvk_device_t *)dev)->host_id, ci ? ci->flags : 0 };
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_EVENT, req, sizeof(req), &id);
    if (vr == VK_SUCCESS) *out = (VkEvent)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyEvent(VkDevice dev, VkEvent e, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_EVENT, (uint32_t)(uintptr_t)e);
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetEventStatus(VkDevice dev, VkEvent e) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uvk_dev_obj_req_t req = { d->host_id, (uint32_t)(uintptr_t)e };
    return (VkResult)uvk_dev_cmd_rpc_res(d, UGPU_OP_VK_GET_EVENT_STATUS, &req, sizeof(req));
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_SetEvent(VkDevice dev, VkEvent e) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uvk_dev_obj_req_t req = { d->host_id, (uint32_t)(uintptr_t)e };
    return (VkResult)uvk_dev_cmd_rpc_res(d, UGPU_OP_VK_SET_EVENT, &req, sizeof(req));
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_ResetEvent(VkDevice dev, VkEvent e) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uvk_dev_obj_req_t req = { d->host_id, (uint32_t)(uintptr_t)e };
    return (VkResult)uvk_dev_cmd_rpc_res(d, UGPU_OP_VK_RESET_EVENT, &req, sizeof(req));
}

/* ============================================================================
 * 3. Buffers, Images, Views, Samplers
 * ============================================================================ */

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateBuffer(
    VkDevice dev, const VkBufferCreateInfo *ci, const VkAllocationCallbacks *a, VkBuffer *out) {
    (void)a;
    uvk_device_t *d = (uvk_device_t *)dev;
    VkBufferUsageFlags usage = ci->usage;
    for (const VkBaseInStructure *pn = (const VkBaseInStructure *)ci->pNext; pn; pn = pn->pNext) {
        if (pn->sType == VK_STRUCTURE_TYPE_BUFFER_USAGE_FLAGS_2_CREATE_INFO_KHR) {
            const VkBufferUsageFlags2CreateInfoKHR *u2 = (const VkBufferUsageFlags2CreateInfoKHR *)pn;
            usage = (VkBufferUsageFlags)(u2->usage & 0xFFFFFFFFULL);
            break;
        }
    }
    uvk_wr_t wr; uvk_wr_init(&wr, sizeof(uvk_create_buf_req_t) + 32);
    uvk_create_buf_req_t req = {
        d->host_id, ci->flags, usage, (uint32_t)ci->sharingMode,
        ci->queueFamilyIndexCount > UGPU_VK_MAX_QUEUES ? UGPU_VK_MAX_QUEUES : ci->queueFamilyIndexCount,
        0, ci->size
    };
    uvk_wr_bytes(&wr, &req, sizeof(req));
    if (req.qf_count && ci->pQueueFamilyIndices)
        uvk_wr_bytes(&wr, ci->pQueueFamilyIndices, (size_t)req.qf_count * 4U);
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_BUFFER, wr.buf, (uint32_t)wr.len, &id);
    uvk_wr_free(&wr);
    if (vr == VK_SUCCESS) *out = (VkBuffer)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyBuffer(VkDevice dev, VkBuffer b, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_BUFFER, (uint32_t)(uintptr_t)b);
}
static VKAPI_ATTR void VKAPI_CALL uvk_GetBufferMemoryRequirements(
    VkDevice dev, VkBuffer b, VkMemoryRequirements *pReqs) {
    uvk_dev_obj_req_t req = { ((uvk_device_t *)dev)->host_id, (uint32_t)(uintptr_t)b };
    const void *rep = NULL; uint32_t rlen = 0;
    struct { VkMemoryRequirements reqs; uint32_t pd; uint32_t rd; } r;
    if (uvk_rpc(UGPU_OP_VK_GET_BUFFER_MEM_REQS, &req, sizeof(req), &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= sizeof(r)) {
        memcpy(&r, rep, sizeof(r));
        *pReqs = r.reqs;
    }
}
static VKAPI_ATTR void VKAPI_CALL uvk_GetBufferMemoryRequirements2(
    VkDevice dev, const VkBufferMemoryRequirementsInfo2 *info, VkMemoryRequirements2 *pReqs) {
    uvk_dev_obj_req_t req = { ((uvk_device_t *)dev)->host_id, (uint32_t)(uintptr_t)info->buffer };
    const void *rep = NULL; uint32_t rlen = 0;
    struct { VkMemoryRequirements reqs; uint32_t pd; uint32_t rd; } r;
    if (uvk_rpc(UGPU_OP_VK_GET_BUFFER_MEM_REQS, &req, sizeof(req), &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= sizeof(r)) {
        memcpy(&r, rep, sizeof(r));
        pReqs->memoryRequirements = r.reqs;
        for (VkBaseOutStructure *s = (VkBaseOutStructure *)pReqs->pNext; s; s = s->pNext) {
            if (s->sType == VK_STRUCTURE_TYPE_MEMORY_DEDICATED_REQUIREMENTS) {
                VkMemoryDedicatedRequirements *dr = (VkMemoryDedicatedRequirements *)s;
                dr->prefersDedicatedAllocation = r.pd;
                dr->requiresDedicatedAllocation = r.rd;
            }
        }
    }
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_BindBufferMemory(
    VkDevice dev, VkBuffer b, VkDeviceMemory mem, VkDeviceSize off) {
    uvk_mem_t *m = (uvk_mem_t *)(uintptr_t)mem;
    struct { uint32_t dev_id; uint32_t cnt; uvk_bind_mem_item_t it; } req = {
        ((uvk_device_t *)dev)->host_id, 1, { (uint32_t)(uintptr_t)b, m ? m->host_id : 0, off }
    };
    return (VkResult)uvk_rpc_res(UGPU_OP_VK_BIND_BUFFER_MEM, &req, sizeof(req));
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_BindBufferMemory2(
    VkDevice dev, uint32_t cnt, const VkBindBufferMemoryInfo *infos) {
    uvk_wr_t wr; uvk_wr_init(&wr, 8 + (size_t)cnt * sizeof(uvk_bind_mem_item_t));
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, cnt);
    for (uint32_t i = 0; i < cnt; i++) {
        uvk_mem_t *m = (uvk_mem_t *)(uintptr_t)infos[i].memory;
        uvk_bind_mem_item_t it = { (uint32_t)(uintptr_t)infos[i].buffer, m ? m->host_id : 0, infos[i].memoryOffset };
        uvk_wr_bytes(&wr, &it, sizeof(it));
    }
    VkResult vr = (VkResult)uvk_rpc_res(UGPU_OP_VK_BIND_BUFFER_MEM, wr.buf, (uint32_t)wr.len);
    uvk_wr_free(&wr);
    return vr;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateBufferView(
    VkDevice dev, const VkBufferViewCreateInfo *ci, const VkAllocationCallbacks *a, VkBufferView *out) {
    (void)a;
    uvk_create_buf_view_req_t req = {
        ((uvk_device_t *)dev)->host_id, ci->flags, (uint32_t)(uintptr_t)ci->buffer,
        (uint32_t)ci->format, ci->offset, ci->range
    };
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_BUFFER_VIEW, &req, sizeof(req), &id);
    if (vr == VK_SUCCESS) *out = (VkBufferView)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyBufferView(VkDevice dev, VkBufferView bv, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_BUFFER_VIEW, (uint32_t)(uintptr_t)bv);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateImage(
    VkDevice dev, const VkImageCreateInfo *ci, const VkAllocationCallbacks *a, VkImage *out) {
    (void)a;
    uvk_wr_t wr; uvk_wr_init(&wr, sizeof(uvk_create_img_req_t) + 64);
    uvk_create_img_req_t req = {
        ((uvk_device_t *)dev)->host_id, ci->flags, (uint32_t)ci->imageType, (uint32_t)ci->format,
        ci->extent.width, ci->extent.height, ci->extent.depth,
        ci->mipLevels, ci->arrayLayers, (uint32_t)ci->samples, (uint32_t)ci->tiling,
        ci->usage, (uint32_t)ci->sharingMode, (uint32_t)ci->initialLayout,
        ci->queueFamilyIndexCount > UGPU_VK_MAX_QUEUES ? UGPU_VK_MAX_QUEUES : ci->queueFamilyIndexCount, 0
    };
    uvk_wr_bytes(&wr, &req, sizeof(req));
    if (req.qf_count && ci->pQueueFamilyIndices)
        uvk_wr_bytes(&wr, ci->pQueueFamilyIndices, (size_t)req.qf_count * 4U);
    uint32_t emask = 0;
    uint32_t stencil_usage = 0;
    const VkImageFormatListCreateInfo *flci = NULL;
    for (const VkBaseInStructure *pn = (const VkBaseInStructure *)ci->pNext; pn; pn = pn->pNext) {
        if (pn->sType == VK_STRUCTURE_TYPE_IMAGE_STENCIL_USAGE_CREATE_INFO) {
            emask |= 1U;
            stencil_usage = ((const VkImageStencilUsageCreateInfo *)pn)->stencilUsage;
        } else if (pn->sType == VK_STRUCTURE_TYPE_IMAGE_FORMAT_LIST_CREATE_INFO) {
            const VkImageFormatListCreateInfo *f = (const VkImageFormatListCreateInfo *)pn;
            if (f->viewFormatCount > 0 && f->pViewFormats) {
                emask |= 2U;
                flci = f;
            }
        }
    }
    uvk_wr_u32(&wr, emask);
    if (emask & 1U) uvk_wr_u32(&wr, stencil_usage);
    if (emask & 2U) {
        uint32_t fc = flci->viewFormatCount > 64 ? 64 : flci->viewFormatCount;
        uvk_wr_u32(&wr, fc);
        uvk_wr_bytes(&wr, flci->pViewFormats, (size_t)fc * sizeof(VkFormat));
    }
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_IMAGE, wr.buf, (uint32_t)wr.len, &id);
    uvk_wr_free(&wr);
    if (vr == VK_SUCCESS) *out = (VkImage)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyImage(VkDevice dev, VkImage im, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_IMAGE, (uint32_t)(uintptr_t)im);
}
static VKAPI_ATTR void VKAPI_CALL uvk_GetImageMemoryRequirements(
    VkDevice dev, VkImage im, VkMemoryRequirements *pReqs) {
    uvk_dev_obj_req_t req = { ((uvk_device_t *)dev)->host_id, (uint32_t)(uintptr_t)im };
    const void *rep = NULL; uint32_t rlen = 0;
    struct { VkMemoryRequirements reqs; uint32_t pd; uint32_t rd; } r;
    if (uvk_rpc(UGPU_OP_VK_GET_IMAGE_MEM_REQS, &req, sizeof(req), &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= sizeof(r)) {
        memcpy(&r, rep, sizeof(r));
        *pReqs = r.reqs;
    }
}
static VKAPI_ATTR void VKAPI_CALL uvk_GetImageMemoryRequirements2(
    VkDevice dev, const VkImageMemoryRequirementsInfo2 *info, VkMemoryRequirements2 *pReqs) {
    uvk_dev_obj_req_t req = { ((uvk_device_t *)dev)->host_id, (uint32_t)(uintptr_t)info->image };
    const void *rep = NULL; uint32_t rlen = 0;
    struct { VkMemoryRequirements reqs; uint32_t pd; uint32_t rd; } r;
    if (uvk_rpc(UGPU_OP_VK_GET_IMAGE_MEM_REQS, &req, sizeof(req), &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= sizeof(r)) {
        memcpy(&r, rep, sizeof(r));
        pReqs->memoryRequirements = r.reqs;
        for (VkBaseOutStructure *s = (VkBaseOutStructure *)pReqs->pNext; s; s = s->pNext) {
            if (s->sType == VK_STRUCTURE_TYPE_MEMORY_DEDICATED_REQUIREMENTS) {
                VkMemoryDedicatedRequirements *dr = (VkMemoryDedicatedRequirements *)s;
                dr->prefersDedicatedAllocation = r.pd;
                dr->requiresDedicatedAllocation = r.rd;
            }
        }
    }
}
static VKAPI_ATTR void VKAPI_CALL uvk_GetImageSubresourceLayout(
    VkDevice dev, VkImage im, const VkImageSubresource *sub, VkSubresourceLayout *out) {
    uint32_t req[5] = { ((uvk_device_t *)dev)->host_id, (uint32_t)(uintptr_t)im,
                        sub->aspectMask, sub->mipLevel, sub->arrayLayer };
    const void *rep = NULL; uint32_t rlen = 0;
    if (uvk_rpc(UGPU_OP_VK_GET_IMAGE_SUBRES_LAYOUT, req, sizeof(req), &rep, &rlen, NULL, 0, NULL) == 0 &&
        rlen >= sizeof(VkSubresourceLayout)) {
        memcpy(out, rep, sizeof(*out));
    }
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_BindImageMemory(
    VkDevice dev, VkImage im, VkDeviceMemory mem, VkDeviceSize off) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uvk_mem_t *m = (uvk_mem_t *)(uintptr_t)mem;
    if (d && m) {
        pthread_mutex_lock(&d->mem_mtx);
        if (!m->has_image) {
            m->has_image = 1;
            if (m->is_mapped) atomic_fetch_add_explicit(&d->mapped_image_cnt, 1, memory_order_release);
        }
        pthread_mutex_unlock(&d->mem_mtx);
    }
    struct { uint32_t dev_id; uint32_t cnt; uvk_bind_mem_item_t it; } req = {
        d->host_id, 1, { (uint32_t)(uintptr_t)im, m ? m->host_id : 0, off }
    };
    return (VkResult)uvk_rpc_res(UGPU_OP_VK_BIND_IMAGE_MEM, &req, sizeof(req));
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_BindImageMemory2(
    VkDevice dev, uint32_t cnt, const VkBindImageMemoryInfo *infos) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uvk_wr_t wr; uvk_wr_init(&wr, 8 + (size_t)cnt * sizeof(uvk_bind_mem_item_t));
    uvk_wr_u32(&wr, d->host_id);
    uvk_wr_u32(&wr, cnt);
    for (uint32_t i = 0; i < cnt; i++) {
        uvk_mem_t *m = (uvk_mem_t *)(uintptr_t)infos[i].memory;
        if (d && m) {
            pthread_mutex_lock(&d->mem_mtx);
            if (!m->has_image) {
                m->has_image = 1;
                if (m->is_mapped) atomic_fetch_add_explicit(&d->mapped_image_cnt, 1, memory_order_release);
            }
            pthread_mutex_unlock(&d->mem_mtx);
        }
        uvk_bind_mem_item_t it = { (uint32_t)(uintptr_t)infos[i].image, m ? m->host_id : 0, infos[i].memoryOffset };
        uvk_wr_bytes(&wr, &it, sizeof(it));
    }
    VkResult vr = (VkResult)uvk_rpc_res(UGPU_OP_VK_BIND_IMAGE_MEM, wr.buf, (uint32_t)wr.len);
    uvk_wr_free(&wr);
    return vr;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateImageView(
    VkDevice dev, const VkImageViewCreateInfo *ci, const VkAllocationCallbacks *a, VkImageView *out) {
    (void)a;
    uint32_t usage_ovr = 0;
    for (const VkBaseInStructure *pn = (const VkBaseInStructure *)ci->pNext; pn; pn = pn->pNext) {
        if (pn->sType == VK_STRUCTURE_TYPE_IMAGE_VIEW_USAGE_CREATE_INFO) {
            usage_ovr = ((const VkImageViewUsageCreateInfo *)pn)->usage;
            break;
        }
    }
    uvk_create_img_view_req_t req = {
        ((uvk_device_t *)dev)->host_id, ci->flags, (uint32_t)(uintptr_t)ci->image,
        (uint32_t)ci->viewType, (uint32_t)ci->format,
        (uint32_t)ci->components.r, (uint32_t)ci->components.g,
        (uint32_t)ci->components.b, (uint32_t)ci->components.a,
        ci->subresourceRange.aspectMask, ci->subresourceRange.baseMipLevel,
        ci->subresourceRange.levelCount, ci->subresourceRange.baseArrayLayer,
        ci->subresourceRange.layerCount, usage_ovr
    };
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_IMAGE_VIEW, &req, sizeof(req), &id);
    if (vr == VK_SUCCESS) *out = (VkImageView)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyImageView(VkDevice dev, VkImageView iv, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_IMAGE_VIEW, (uint32_t)(uintptr_t)iv);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateSampler(
    VkDevice dev, const VkSamplerCreateInfo *ci, const VkAllocationCallbacks *a, VkSampler *out) {
    (void)a;
    uvk_create_sampler_req_t req;
    memset(&req, 0, sizeof(req));
    req.dev_id = ((uvk_device_t *)dev)->host_id;
    req.flags = ci->flags;
    req.mag_filter = (uint32_t)ci->magFilter;
    req.min_filter = (uint32_t)ci->minFilter;
    req.mipmap_mode = (uint32_t)ci->mipmapMode;
    req.addr_u = (uint32_t)ci->addressModeU;
    req.addr_v = (uint32_t)ci->addressModeV;
    req.addr_w = (uint32_t)ci->addressModeW;
    req.mip_lod_bias = ci->mipLodBias;
    req.anisotropy_enable = ci->anisotropyEnable;
    req.max_anisotropy = ci->maxAnisotropy;
    req.compare_enable = ci->compareEnable;
    req.compare_op = (uint32_t)ci->compareOp;
    req.min_lod = ci->minLod;
    req.max_lod = ci->maxLod;
    req.border_color = (uint32_t)ci->borderColor;
    req.unnormalized_coords = ci->unnormalizedCoordinates;
    for (const VkBaseInStructure *pn = (const VkBaseInStructure *)ci->pNext; pn; pn = pn->pNext) {
        if (pn->sType == VK_STRUCTURE_TYPE_SAMPLER_CUSTOM_BORDER_COLOR_CREATE_INFO_EXT) {
            const VkSamplerCustomBorderColorCreateInfoEXT *cb = (const VkSamplerCustomBorderColorCreateInfoEXT *)pn;
            req.has_custom_border = 1;
            req.custom_border_fmt = (uint32_t)cb->format;
            memcpy(req.custom_border_rgba, &cb->customBorderColor, sizeof(req.custom_border_rgba));
            break;
        }
    }
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_SAMPLER, &req, sizeof(req), &id);
    if (vr == VK_SUCCESS) *out = (VkSampler)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroySampler(VkDevice dev, VkSampler s, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_SAMPLER, (uint32_t)(uintptr_t)s);
}

/* ============================================================================
 * 4. Shaders, Descriptors, RenderPass, Framebuffer, Pipelines, Queries
 * ============================================================================ */

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateShaderModule(
    VkDevice dev, const VkShaderModuleCreateInfo *ci, const VkAllocationCallbacks *a, VkShaderModule *out) {
    (void)a;
    uvk_wr_t wr; uvk_wr_init(&wr, 16 + ci->codeSize);
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, ci->flags);
    uvk_wr_u32(&wr, (uint32_t)ci->codeSize);
    uvk_wr_u32(&wr, 0);
    uvk_wr_bytes(&wr, ci->pCode, ci->codeSize);
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_SHADER_MODULE, wr.buf, (uint32_t)wr.len, &id);
    uvk_wr_free(&wr);
    if (vr == VK_SUCCESS) *out = (VkShaderModule)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyShaderModule(VkDevice dev, VkShaderModule sm, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_SHADER_MODULE, (uint32_t)(uintptr_t)sm);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateDescriptorSetLayout(
    VkDevice dev, const VkDescriptorSetLayoutCreateInfo *ci, const VkAllocationCallbacks *a, VkDescriptorSetLayout *out) {
    (void)a;
    uvk_wr_t wr; uvk_wr_init(&wr, 128);
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, ci->flags);
    uvk_wr_u32(&wr, ci->bindingCount);
    for (uint32_t i = 0; i < ci->bindingCount; i++) {
        const VkDescriptorSetLayoutBinding *b = &ci->pBindings[i];
        uvk_wr_u32(&wr, b->binding);
        uvk_wr_u32(&wr, (uint32_t)b->descriptorType);
        uvk_wr_u32(&wr, b->descriptorCount);
        uvk_wr_u32(&wr, b->stageFlags);
        uint32_t hi = (b->pImmutableSamplers != NULL && b->descriptorCount > 0) ? 1U : 0U;
        uvk_wr_u32(&wr, hi);
        if (hi) {
            for (uint32_t j = 0; j < b->descriptorCount; j++)
                uvk_wr_u32(&wr, (uint32_t)(uintptr_t)b->pImmutableSamplers[j]);
        }
    }
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_DESC_SET_LAYOUT, wr.buf, (uint32_t)wr.len, &id);
    uvk_wr_free(&wr);
    if (vr == VK_SUCCESS) *out = (VkDescriptorSetLayout)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyDescriptorSetLayout(VkDevice dev, VkDescriptorSetLayout dsl, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_DESC_SET_LAYOUT, (uint32_t)(uintptr_t)dsl);
}
static VKAPI_ATTR void VKAPI_CALL uvk_GetDescriptorSetLayoutSupport(
    VkDevice dev, const VkDescriptorSetLayoutCreateInfo *ci, VkDescriptorSetLayoutSupport *out) {
    (void)dev; (void)ci;
    if (out) out->supported = VK_TRUE;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreatePipelineLayout(
    VkDevice dev, const VkPipelineLayoutCreateInfo *ci, const VkAllocationCallbacks *a, VkPipelineLayout *out) {
    (void)a;
    uvk_wr_t wr; uvk_wr_init(&wr, 128);
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, ci->flags);
    uvk_wr_u32(&wr, ci->setLayoutCount);
    uvk_wr_u32(&wr, ci->pushConstantRangeCount);
    for (uint32_t i = 0; i < ci->setLayoutCount; i++)
        uvk_wr_u32(&wr, (uint32_t)(uintptr_t)ci->pSetLayouts[i]);
    if (ci->pushConstantRangeCount)
        uvk_wr_bytes(&wr, ci->pPushConstantRanges, (size_t)ci->pushConstantRangeCount * sizeof(VkPushConstantRange));
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_PIPELINE_LAYOUT, wr.buf, (uint32_t)wr.len, &id);
    uvk_wr_free(&wr);
    if (vr == VK_SUCCESS) *out = (VkPipelineLayout)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyPipelineLayout(VkDevice dev, VkPipelineLayout pl, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_PIPELINE_LAYOUT, (uint32_t)(uintptr_t)pl);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreatePipelineCache(
    VkDevice dev, const VkPipelineCacheCreateInfo *ci, const VkAllocationCallbacks *a, VkPipelineCache *out) {
    (void)a;
    uvk_wr_t wr; uvk_wr_init(&wr, 16 + (ci ? ci->initialDataSize : 0));
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, ci ? ci->flags : 0);
    uvk_wr_u32(&wr, ci ? (uint32_t)ci->initialDataSize : 0);
    uvk_wr_u32(&wr, 0);
    if (ci && ci->initialDataSize && ci->pInitialData)
        uvk_wr_bytes(&wr, ci->pInitialData, ci->initialDataSize);
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_PIPELINE_CACHE, wr.buf, (uint32_t)wr.len, &id);
    uvk_wr_free(&wr);
    if (vr == VK_SUCCESS) *out = (VkPipelineCache)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyPipelineCache(VkDevice dev, VkPipelineCache pc, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_PIPELINE_CACHE, (uint32_t)(uintptr_t)pc);
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetPipelineCacheData(
    VkDevice dev, VkPipelineCache pc, size_t *pSize, void *pData) {
    uint32_t req[3] = { ((uvk_device_t *)dev)->host_id, (uint32_t)(uintptr_t)pc,
                        pData ? (uint32_t)(*pSize > 0x7FFFFU ? 0x7FFFFU : *pSize) : 0U };
    const void *rep = NULL; uint32_t rlen = 0;
    if (uvk_rpc(UGPU_OP_VK_GET_PIPELINE_CACHE_DATA, req, sizeof(req), &rep, &rlen, NULL, 0, NULL) != 0 || rlen < 12)
        return VK_ERROR_DEVICE_LOST;
    uvk_rd_t rd; uvk_rd_init(&rd, (const uint8_t *)rep, rlen);
    int32_t vr = uvk_rd_i32(&rd);
    uint32_t total = uvk_rd_u32(&rd);
    uint32_t ret = uvk_rd_u32(&rd);
    if (!pData) { *pSize = total; return (VkResult)vr; }
    if (ret > *pSize) ret = (uint32_t)*pSize;
    if (ret > 0) uvk_rd_bytes(&rd, pData, ret);
    *pSize = ret;
    return (VkResult)vr;
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_MergePipelineCaches(
    VkDevice dev, VkPipelineCache dst, uint32_t cnt, const VkPipelineCache *srcs) {
    uvk_wr_t wr; uvk_wr_init(&wr, 12 + (size_t)cnt * 4U);
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, (uint32_t)(uintptr_t)dst);
    uvk_wr_u32(&wr, cnt);
    for (uint32_t i = 0; i < cnt; i++) uvk_wr_u32(&wr, (uint32_t)(uintptr_t)srcs[i]);
    VkResult vr = (VkResult)uvk_rpc_res(UGPU_OP_VK_MERGE_PIPELINE_CACHES, wr.buf, (uint32_t)wr.len);
    uvk_wr_free(&wr);
    return vr;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateRenderPass(
    VkDevice dev, const VkRenderPassCreateInfo *ci, const VkAllocationCallbacks *a, VkRenderPass *out) {
    (void)a;
    uvk_wr_t wr; uvk_wr_init(&wr, 256);
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, ci->flags);
    uvk_wr_u32(&wr, ci->attachmentCount);
    uvk_wr_u32(&wr, ci->subpassCount);
    uvk_wr_u32(&wr, ci->dependencyCount);
    if (ci->attachmentCount)
        uvk_wr_bytes(&wr, ci->pAttachments, (size_t)ci->attachmentCount * sizeof(VkAttachmentDescription));
    for (uint32_t i = 0; i < ci->subpassCount; i++) {
        const VkSubpassDescription *s = &ci->pSubpasses[i];
        uvk_wr_u32(&wr, s->flags);
        uvk_wr_u32(&wr, (uint32_t)s->pipelineBindPoint);
        uvk_wr_u32(&wr, s->inputAttachmentCount);
        uvk_wr_u32(&wr, s->colorAttachmentCount);
        uint32_t has_res = (s->pResolveAttachments != NULL && s->colorAttachmentCount > 0) ? 1U : 0U;
        uint32_t has_ds  = (s->pDepthStencilAttachment != NULL) ? 1U : 0U;
        uvk_wr_u32(&wr, has_res);
        uvk_wr_u32(&wr, has_ds);
        uvk_wr_u32(&wr, s->preserveAttachmentCount);
        if (s->inputAttachmentCount)
            uvk_wr_bytes(&wr, s->pInputAttachments, (size_t)s->inputAttachmentCount * sizeof(VkAttachmentReference));
        if (s->colorAttachmentCount)
            uvk_wr_bytes(&wr, s->pColorAttachments, (size_t)s->colorAttachmentCount * sizeof(VkAttachmentReference));
        if (has_res)
            uvk_wr_bytes(&wr, s->pResolveAttachments, (size_t)s->colorAttachmentCount * sizeof(VkAttachmentReference));
        if (has_ds)
            uvk_wr_bytes(&wr, s->pDepthStencilAttachment, sizeof(VkAttachmentReference));
        if (s->preserveAttachmentCount)
            uvk_wr_bytes(&wr, s->pPreserveAttachments, (size_t)s->preserveAttachmentCount * 4U);
    }
    if (ci->dependencyCount)
        uvk_wr_bytes(&wr, ci->pDependencies, (size_t)ci->dependencyCount * sizeof(VkSubpassDependency));
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_RENDER_PASS, wr.buf, (uint32_t)wr.len, &id);
    uvk_wr_free(&wr);
    if (vr == VK_SUCCESS) *out = (VkRenderPass)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyRenderPass(VkDevice dev, VkRenderPass rp, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_RENDER_PASS, (uint32_t)(uintptr_t)rp);
}
static VKAPI_ATTR void VKAPI_CALL uvk_GetRenderAreaGranularity(VkDevice dev, VkRenderPass rp, VkExtent2D *out) {
    uvk_dev_obj_req_t req = { ((uvk_device_t *)dev)->host_id, (uint32_t)(uintptr_t)rp };
    const void *rep = NULL; uint32_t rlen = 0;
    if (uvk_rpc(UGPU_OP_VK_GET_RENDER_AREA_GRAN, &req, sizeof(req), &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= sizeof(VkExtent2D))
        memcpy(out, rep, sizeof(*out));
    else { out->width = 1; out->height = 1; }
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateRenderPass2(
    VkDevice dev, const VkRenderPassCreateInfo2 *ci, const VkAllocationCallbacks *a, VkRenderPass *out) {
    (void)a;
    uvk_wr_t wr; uvk_wr_init(&wr, 512);
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, ci->flags);
    uvk_wr_u32(&wr, ci->attachmentCount);
    uvk_wr_u32(&wr, ci->subpassCount);
    uvk_wr_u32(&wr, ci->dependencyCount);
    uvk_wr_u32(&wr, ci->correlatedViewMaskCount);
    for (uint32_t i = 0; i < ci->attachmentCount; i++) {
        const VkAttachmentDescription2 *at = &ci->pAttachments[i];
        uvk_wr_u32(&wr, at->flags);
        uvk_wr_u32(&wr, (uint32_t)at->format);
        uvk_wr_u32(&wr, (uint32_t)at->samples);
        uvk_wr_u32(&wr, (uint32_t)at->loadOp);
        uvk_wr_u32(&wr, (uint32_t)at->storeOp);
        uvk_wr_u32(&wr, (uint32_t)at->stencilLoadOp);
        uvk_wr_u32(&wr, (uint32_t)at->stencilStoreOp);
        uvk_wr_u32(&wr, (uint32_t)at->initialLayout);
        uvk_wr_u32(&wr, (uint32_t)at->finalLayout);
    }
    for (uint32_t i = 0; i < ci->subpassCount; i++) {
        const VkSubpassDescription2 *s = &ci->pSubpasses[i];
        const VkSubpassDescriptionDepthStencilResolve *dsr = NULL;
        for (const VkBaseInStructure *pn = (const VkBaseInStructure *)s->pNext; pn; pn = pn->pNext) {
            if (pn->sType == VK_STRUCTURE_TYPE_SUBPASS_DESCRIPTION_DEPTH_STENCIL_RESOLVE) {
                dsr = (const VkSubpassDescriptionDepthStencilResolve *)pn;
                break;
            }
        }
        uint32_t has_res = (s->pResolveAttachments != NULL && s->colorAttachmentCount > 0) ? 1U : 0U;
        uint32_t has_ds  = (s->pDepthStencilAttachment != NULL) ? 1U : 0U;
        uvk_wr_u32(&wr, s->flags);
        uvk_wr_u32(&wr, (uint32_t)s->pipelineBindPoint);
        uvk_wr_u32(&wr, s->viewMask);
        uvk_wr_u32(&wr, s->inputAttachmentCount);
        uvk_wr_u32(&wr, s->colorAttachmentCount);
        uvk_wr_u32(&wr, has_res);
        uvk_wr_u32(&wr, has_ds);
        uvk_wr_u32(&wr, s->preserveAttachmentCount);
        uvk_wr_u32(&wr, dsr ? 1U : 0U);
        for (uint32_t j = 0; j < s->inputAttachmentCount; j++) {
            uvk_wr_u32(&wr, s->pInputAttachments[j].attachment);
            uvk_wr_u32(&wr, (uint32_t)s->pInputAttachments[j].layout);
            uvk_wr_u32(&wr, s->pInputAttachments[j].aspectMask);
        }
        for (uint32_t j = 0; j < s->colorAttachmentCount; j++) {
            uvk_wr_u32(&wr, s->pColorAttachments[j].attachment);
            uvk_wr_u32(&wr, (uint32_t)s->pColorAttachments[j].layout);
            uvk_wr_u32(&wr, s->pColorAttachments[j].aspectMask);
        }
        if (has_res) {
            for (uint32_t j = 0; j < s->colorAttachmentCount; j++) {
                uvk_wr_u32(&wr, s->pResolveAttachments[j].attachment);
                uvk_wr_u32(&wr, (uint32_t)s->pResolveAttachments[j].layout);
                uvk_wr_u32(&wr, s->pResolveAttachments[j].aspectMask);
            }
        }
        if (has_ds) {
            uvk_wr_u32(&wr, s->pDepthStencilAttachment->attachment);
            uvk_wr_u32(&wr, (uint32_t)s->pDepthStencilAttachment->layout);
            uvk_wr_u32(&wr, s->pDepthStencilAttachment->aspectMask);
        }
        if (s->preserveAttachmentCount)
            uvk_wr_bytes(&wr, s->pPreserveAttachments, (size_t)s->preserveAttachmentCount * 4U);
        if (dsr) {
            uvk_wr_u32(&wr, (uint32_t)dsr->depthResolveMode);
            uvk_wr_u32(&wr, (uint32_t)dsr->stencilResolveMode);
            uint32_t has_att = (dsr->pDepthStencilResolveAttachment != NULL) ? 1U : 0U;
            uvk_wr_u32(&wr, has_att);
            if (has_att) {
                uvk_wr_u32(&wr, dsr->pDepthStencilResolveAttachment->attachment);
                uvk_wr_u32(&wr, (uint32_t)dsr->pDepthStencilResolveAttachment->layout);
                uvk_wr_u32(&wr, dsr->pDepthStencilResolveAttachment->aspectMask);
            }
        }
    }
    for (uint32_t i = 0; i < ci->dependencyCount; i++) {
        const VkSubpassDependency2 *d = &ci->pDependencies[i];
        uvk_wr_u32(&wr, d->srcSubpass);
        uvk_wr_u32(&wr, d->dstSubpass);
        uvk_wr_u32(&wr, d->srcStageMask);
        uvk_wr_u32(&wr, d->dstStageMask);
        uvk_wr_u32(&wr, d->srcAccessMask);
        uvk_wr_u32(&wr, d->dstAccessMask);
        uvk_wr_u32(&wr, d->dependencyFlags);
        uvk_wr_i32(&wr, d->viewOffset);
    }
    if (ci->correlatedViewMaskCount && ci->pCorrelatedViewMasks)
        uvk_wr_bytes(&wr, ci->pCorrelatedViewMasks, (size_t)ci->correlatedViewMaskCount * 4U);
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_RENDER_PASS2, wr.buf, (uint32_t)wr.len, &id);
    uvk_wr_free(&wr);
    if (vr == VK_SUCCESS) *out = (VkRenderPass)(uintptr_t)id;
    return vr;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateFramebuffer(
    VkDevice dev, const VkFramebufferCreateInfo *ci, const VkAllocationCallbacks *a, VkFramebuffer *out) {
    (void)a;
    int is_imageless = !!(ci->flags & VK_FRAMEBUFFER_CREATE_IMAGELESS_BIT);
    uvk_wr_t wr; uvk_wr_init(&wr, 128);
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, ci->flags);
    uvk_wr_u32(&wr, (uint32_t)(uintptr_t)ci->renderPass);
    uvk_wr_u32(&wr, ci->attachmentCount);
    uvk_wr_u32(&wr, ci->width);
    uvk_wr_u32(&wr, ci->height);
    uvk_wr_u32(&wr, ci->layers);
    if (!is_imageless && ci->pAttachments) {
        for (uint32_t i = 0; i < ci->attachmentCount; i++)
            uvk_wr_u32(&wr, (uint32_t)(uintptr_t)ci->pAttachments[i]);
    } else if (!is_imageless) {
        for (uint32_t i = 0; i < ci->attachmentCount; i++) uvk_wr_u32(&wr, 0);
    }
    const VkFramebufferAttachmentsCreateInfo *fac = NULL;
    for (const VkBaseInStructure *pn = (const VkBaseInStructure *)ci->pNext; pn; pn = pn->pNext) {
        if (pn->sType == VK_STRUCTURE_TYPE_FRAMEBUFFER_ATTACHMENTS_CREATE_INFO) {
            fac = (const VkFramebufferAttachmentsCreateInfo *)pn;
            break;
        }
    }
    if (fac && fac->attachmentImageInfoCount > 0 && fac->pAttachmentImageInfos) {
        uvk_wr_u32(&wr, fac->attachmentImageInfoCount);
        for (uint32_t i = 0; i < fac->attachmentImageInfoCount; i++) {
            const VkFramebufferAttachmentImageInfo *ai = &fac->pAttachmentImageInfos[i];
            uvk_wr_u32(&wr, ai->flags);
            uvk_wr_u32(&wr, ai->usage);
            uvk_wr_u32(&wr, ai->width);
            uvk_wr_u32(&wr, ai->height);
            uvk_wr_u32(&wr, ai->layerCount);
            uvk_wr_u32(&wr, ai->viewFormatCount);
            if (ai->viewFormatCount && ai->pViewFormats)
                uvk_wr_bytes(&wr, ai->pViewFormats, (size_t)ai->viewFormatCount * sizeof(VkFormat));
        }
    } else {
        uvk_wr_u32(&wr, 0);
    }
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_FRAMEBUFFER, wr.buf, (uint32_t)wr.len, &id);
    uvk_wr_free(&wr);
    if (vr == VK_SUCCESS) *out = (VkFramebuffer)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyFramebuffer(VkDevice dev, VkFramebuffer fb, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_FRAMEBUFFER, (uint32_t)(uintptr_t)fb);
}

static void write_shader_stage(VkDevice dev, uvk_wr_t *wr, const VkPipelineShaderStageCreateInfo *s,
                               VkShaderModule *out_tmp_mod) {
    const char *nm = s->pName ? s->pName : "main";
    uint32_t nlen = (uint32_t)strlen(nm);
    uint32_t hspec = (s->pSpecializationInfo != NULL) ? 1U : 0U;
    VkShaderModule mod = s->module;
    if (out_tmp_mod) *out_tmp_mod = VK_NULL_HANDLE;
    /* VK_KHR_maintenance5: allow inline VkShaderModuleCreateInfo in pNext when module == VK_NULL_HANDLE */
    if (mod == VK_NULL_HANDLE && s->pNext) {
        for (const VkBaseInStructure *pn = (const VkBaseInStructure *)s->pNext; pn; pn = pn->pNext) {
            if (pn->sType == VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO) {
                const VkShaderModuleCreateInfo *smci = (const VkShaderModuleCreateInfo *)pn;
                VkShaderModule tmp = VK_NULL_HANDLE;
                if (uvk_CreateShaderModule(dev, smci, NULL, &tmp) == VK_SUCCESS && tmp != VK_NULL_HANDLE) {
                    mod = tmp;
                    if (out_tmp_mod) *out_tmp_mod = tmp;
                }
                break;
            }
        }
    }
    uvk_wr_u32(wr, s->flags);
    uvk_wr_u32(wr, (uint32_t)s->stage);
    uvk_wr_u32(wr, (uint32_t)(uintptr_t)mod);
    uvk_wr_u32(wr, nlen);
    uvk_wr_u32(wr, hspec);
    uvk_wr_bytes(wr, nm, nlen);
    if (hspec) {
        const VkSpecializationInfo *si = s->pSpecializationInfo;
        uvk_wr_u32(wr, si->mapEntryCount);
        uvk_wr_u32(wr, (uint32_t)si->dataSize);
        if (si->mapEntryCount)
            uvk_wr_bytes(wr, si->pMapEntries, (size_t)si->mapEntryCount * sizeof(VkSpecializationMapEntry));
        if (si->dataSize && si->pData)
            uvk_wr_bytes(wr, si->pData, si->dataSize);
    }
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateGraphicsPipelines(
    VkDevice dev, VkPipelineCache cache, uint32_t cnt,
    const VkGraphicsPipelineCreateInfo *cis, const VkAllocationCallbacks *a, VkPipeline *outs) {
    (void)a;
    uvk_device_t *d = (uvk_device_t *)dev;
    VkResult ret = VK_SUCCESS;
    for (uint32_t i = 0; i < cnt; i++) {
        const VkGraphicsPipelineCreateInfo *ci = &cis[i];
        uvk_wr_t wr; uvk_wr_init(&wr, 512);
        uint32_t pmask = 0;
        if (ci->pVertexInputState)   pmask |= (1U << 0);
        if (ci->pInputAssemblyState) pmask |= (1U << 1);
        if (ci->pTessellationState)  pmask |= (1U << 2);
        if (ci->pViewportState)      pmask |= (1U << 3);
        if (ci->pRasterizationState) pmask |= (1U << 4);
        if (ci->pMultisampleState)   pmask |= (1U << 5);
        if (ci->pDepthStencilState)  pmask |= (1U << 6);
        if (ci->pColorBlendState)    pmask |= (1U << 7);
        if (ci->pDynamicState)       pmask |= (1U << 8);

        const VkPipelineRenderingCreateInfo *prci = NULL;
        VkPipelineCreateFlags pipe_flags = ci->flags;
        for (const VkBaseInStructure *pn = (const VkBaseInStructure *)ci->pNext; pn; pn = pn->pNext) {
            if (pn->sType == VK_STRUCTURE_TYPE_PIPELINE_RENDERING_CREATE_INFO) {
                prci = (const VkPipelineRenderingCreateInfo *)pn;
            } else if (pn->sType == VK_STRUCTURE_TYPE_PIPELINE_CREATE_FLAGS_2_CREATE_INFO_KHR) {
                const VkPipelineCreateFlags2CreateInfoKHR *f2 = (const VkPipelineCreateFlags2CreateInfoKHR *)pn;
                pipe_flags = (VkPipelineCreateFlags)(f2->flags & 0xFFFFFFFFULL);
            }
        }
        if (prci) pmask |= (1U << 9);

        uvk_wr_u32(&wr, d->host_id);
        uvk_wr_u32(&wr, (uint32_t)(uintptr_t)cache);
        uvk_wr_u32(&wr, pipe_flags);
        uvk_wr_u32(&wr, ci->stageCount);
        uvk_wr_u32(&wr, (uint32_t)(uintptr_t)ci->layout);
        uvk_wr_u32(&wr, (uint32_t)(uintptr_t)ci->renderPass);
        uvk_wr_u32(&wr, ci->subpass);
        uint32_t base_id = (uint32_t)(uintptr_t)ci->basePipelineHandle;
        int32_t  base_idx = ci->basePipelineIndex;
        if (base_id == 0 && base_idx >= 0 && base_idx < (int32_t)i) {
            base_id = (uint32_t)(uintptr_t)outs[base_idx];
            base_idx = -1;
        }
        uvk_wr_u32(&wr, base_id);
        uvk_wr_i32(&wr, base_idx);
        uvk_wr_u32(&wr, pmask);

        VkShaderModule tmp_mods[16];
        uint32_t n_tmp_mods = 0;
        for (uint32_t s = 0; s < ci->stageCount; s++) {
            VkShaderModule tm = VK_NULL_HANDLE;
            write_shader_stage(dev, &wr, &ci->pStages[s], &tm);
            if (tm != VK_NULL_HANDLE && n_tmp_mods < 16) tmp_mods[n_tmp_mods++] = tm;
        }

        if (ci->pVertexInputState) {
            const VkPipelineVertexInputStateCreateInfo *v = ci->pVertexInputState;
            uvk_wr_u32(&wr, v->flags);
            uvk_wr_u32(&wr, v->vertexBindingDescriptionCount);
            uvk_wr_u32(&wr, v->vertexAttributeDescriptionCount);
            if (v->vertexBindingDescriptionCount)
                uvk_wr_bytes(&wr, v->pVertexBindingDescriptions, (size_t)v->vertexBindingDescriptionCount * sizeof(VkVertexInputBindingDescription));
            if (v->vertexAttributeDescriptionCount)
                uvk_wr_bytes(&wr, v->pVertexAttributeDescriptions, (size_t)v->vertexAttributeDescriptionCount * sizeof(VkVertexInputAttributeDescription));
            const VkPipelineVertexInputDivisorStateCreateInfoEXT *div = NULL;
            for (const VkBaseInStructure *pn = (const VkBaseInStructure *)v->pNext; pn; pn = pn->pNext) {
                if (pn->sType == VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_DIVISOR_STATE_CREATE_INFO_EXT) {
                    div = (const VkPipelineVertexInputDivisorStateCreateInfoEXT *)pn;
                    break;
                }
            }
            if (div && div->vertexBindingDivisorCount > 0 && div->pVertexBindingDivisors) {
                uint32_t dc = div->vertexBindingDivisorCount > 64 ? 64 : div->vertexBindingDivisorCount;
                uvk_wr_u32(&wr, dc);
                uvk_wr_bytes(&wr, div->pVertexBindingDivisors, (size_t)dc * sizeof(VkVertexInputBindingDivisorDescriptionEXT));
            } else {
                uvk_wr_u32(&wr, 0);
            }
        }
        if (ci->pInputAssemblyState) {
            const VkPipelineInputAssemblyStateCreateInfo *v = ci->pInputAssemblyState;
            uvk_wr_u32(&wr, v->flags);
            uvk_wr_u32(&wr, (uint32_t)v->topology);
            uvk_wr_u32(&wr, v->primitiveRestartEnable);
        }
        if (ci->pTessellationState) {
            uvk_wr_u32(&wr, ci->pTessellationState->flags);
            uvk_wr_u32(&wr, ci->pTessellationState->patchControlPoints);
        }
        if (ci->pViewportState) {
            const VkPipelineViewportStateCreateInfo *v = ci->pViewportState;
            uvk_wr_u32(&wr, v->flags);
            uvk_wr_u32(&wr, v->viewportCount);
            uvk_wr_u32(&wr, v->pViewports ? 1U : 0U);
            uvk_wr_u32(&wr, v->scissorCount);
            uvk_wr_u32(&wr, v->pScissors ? 1U : 0U);
            if (v->pViewports && v->viewportCount)
                uvk_wr_bytes(&wr, v->pViewports, (size_t)v->viewportCount * sizeof(VkViewport));
            if (v->pScissors && v->scissorCount)
                uvk_wr_bytes(&wr, v->pScissors, (size_t)v->scissorCount * sizeof(VkRect2D));
        }
        if (ci->pRasterizationState) {
            const VkPipelineRasterizationStateCreateInfo *v = ci->pRasterizationState;
            uvk_wr_u32(&wr, v->flags);
            uvk_wr_u32(&wr, v->depthClampEnable);
            uvk_wr_u32(&wr, v->rasterizerDiscardEnable);
            uvk_wr_u32(&wr, (uint32_t)v->polygonMode);
            uvk_wr_u32(&wr, v->cullMode);
            uvk_wr_u32(&wr, (uint32_t)v->frontFace);
            uvk_wr_u32(&wr, v->depthBiasEnable);
            uvk_wr_f32(&wr, v->depthBiasConstantFactor);
            uvk_wr_f32(&wr, v->depthBiasClamp);
            uvk_wr_f32(&wr, v->depthBiasSlopeFactor);
            uvk_wr_f32(&wr, v->lineWidth);
            uint32_t rs_pmask = 0;
            const VkPipelineRasterizationProvokingVertexStateCreateInfoEXT *pv = NULL;
            const VkPipelineRasterizationLineStateCreateInfoEXT *ln = NULL;
            const VkPipelineRasterizationStateStreamCreateInfoEXT *st = NULL;
            const VkPipelineRasterizationDepthClipStateCreateInfoEXT *dce = NULL;
            for (const VkBaseInStructure *pn = (const VkBaseInStructure *)v->pNext; pn; pn = pn->pNext) {
                if (pn->sType == VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_PROVOKING_VERTEX_STATE_CREATE_INFO_EXT) {
                    rs_pmask |= 1U; pv = (const VkPipelineRasterizationProvokingVertexStateCreateInfoEXT *)pn;
                } else if (pn->sType == VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_LINE_STATE_CREATE_INFO_EXT) {
                    rs_pmask |= 2U; ln = (const VkPipelineRasterizationLineStateCreateInfoEXT *)pn;
                } else if (pn->sType == VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_STREAM_CREATE_INFO_EXT) {
                    rs_pmask |= 4U; st = (const VkPipelineRasterizationStateStreamCreateInfoEXT *)pn;
                } else if (pn->sType == VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_DEPTH_CLIP_STATE_CREATE_INFO_EXT) {
                    rs_pmask |= 8U; dce = (const VkPipelineRasterizationDepthClipStateCreateInfoEXT *)pn;
                }
            }
            uvk_wr_u32(&wr, rs_pmask);
            if (rs_pmask & 1U) uvk_wr_u32(&wr, (uint32_t)pv->provokingVertexMode);
            if (rs_pmask & 2U) {
                uvk_wr_u32(&wr, (uint32_t)ln->lineRasterizationMode);
                uvk_wr_u32(&wr, ln->stippledLineEnable);
                uvk_wr_u32(&wr, ln->lineStippleFactor);
                uvk_wr_u32(&wr, ln->lineStipplePattern);
            }
            if (rs_pmask & 4U) {
                uvk_wr_u32(&wr, st->flags);
                uvk_wr_u32(&wr, st->rasterizationStream);
            }
            if (rs_pmask & 8U) {
                uvk_wr_u32(&wr, dce->flags);
                uvk_wr_u32(&wr, dce->depthClipEnable);
            }
        }
        if (ci->pMultisampleState) {
            const VkPipelineMultisampleStateCreateInfo *v = ci->pMultisampleState;
            uvk_wr_u32(&wr, v->flags);
            uvk_wr_u32(&wr, (uint32_t)v->rasterizationSamples);
            uvk_wr_u32(&wr, v->sampleShadingEnable);
            uvk_wr_f32(&wr, v->minSampleShading);
            uvk_wr_u32(&wr, v->pSampleMask ? 1U : 0U);
            uvk_wr_u32(&wr, v->pSampleMask ? v->pSampleMask[0] : 0xFFFFFFFFU);
            uvk_wr_u32(&wr, (v->pSampleMask && v->rasterizationSamples > 32) ? v->pSampleMask[1] : 0xFFFFFFFFU);
            uvk_wr_u32(&wr, v->alphaToCoverageEnable);
            uvk_wr_u32(&wr, v->alphaToOneEnable);
        }
        if (ci->pDepthStencilState) {
            const VkPipelineDepthStencilStateCreateInfo *v = ci->pDepthStencilState;
            uvk_wr_u32(&wr, v->flags);
            uvk_wr_u32(&wr, v->depthTestEnable);
            uvk_wr_u32(&wr, v->depthWriteEnable);
            uvk_wr_u32(&wr, (uint32_t)v->depthCompareOp);
            uvk_wr_u32(&wr, v->depthBoundsTestEnable);
            uvk_wr_u32(&wr, v->stencilTestEnable);
            uvk_wr_bytes(&wr, &v->front, sizeof(VkStencilOpState));
            uvk_wr_bytes(&wr, &v->back, sizeof(VkStencilOpState));
            uvk_wr_f32(&wr, v->minDepthBounds);
            uvk_wr_f32(&wr, v->maxDepthBounds);
        }
        if (ci->pColorBlendState) {
            const VkPipelineColorBlendStateCreateInfo *v = ci->pColorBlendState;
            uvk_wr_u32(&wr, v->flags);
            uvk_wr_u32(&wr, v->logicOpEnable);
            uvk_wr_u32(&wr, (uint32_t)v->logicOp);
            uvk_wr_u32(&wr, v->attachmentCount);
            uvk_wr_bytes(&wr, v->blendConstants, sizeof(v->blendConstants));
            if (v->attachmentCount && v->pAttachments)
                uvk_wr_bytes(&wr, v->pAttachments, (size_t)v->attachmentCount * sizeof(VkPipelineColorBlendAttachmentState));
        }
        if (ci->pDynamicState) {
            const VkPipelineDynamicStateCreateInfo *v = ci->pDynamicState;
            uvk_wr_u32(&wr, v->flags);
            uvk_wr_u32(&wr, v->dynamicStateCount);
            if (v->dynamicStateCount && v->pDynamicStates)
                uvk_wr_bytes(&wr, v->pDynamicStates, (size_t)v->dynamicStateCount * sizeof(VkDynamicState));
        }
        if (prci) {
            uint32_t cc = prci->colorAttachmentCount > 8 ? 8 : prci->colorAttachmentCount;
            uvk_wr_u32(&wr, prci->viewMask);
            uvk_wr_u32(&wr, cc);
            for (uint32_t ci_i = 0; ci_i < cc; ci_i++)
                uvk_wr_u32(&wr, prci->pColorAttachmentFormats ? (uint32_t)prci->pColorAttachmentFormats[ci_i] : (uint32_t)VK_FORMAT_UNDEFINED);
            uvk_wr_u32(&wr, (uint32_t)prci->depthAttachmentFormat);
            uvk_wr_u32(&wr, (uint32_t)prci->stencilAttachmentFormat);
        }

        uint32_t id = 0;
        VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_GRAPHICS_PIPE, wr.buf, (uint32_t)wr.len, &id);
        uvk_wr_free(&wr);
        for (uint32_t tm = 0; tm < n_tmp_mods; tm++) uvk_DestroyShaderModule(dev, tmp_mods[tm], NULL);
        outs[i] = (vr == VK_SUCCESS) ? (VkPipeline)(uintptr_t)id : VK_NULL_HANDLE;
        if (vr != VK_SUCCESS && ret == VK_SUCCESS) ret = vr;
    }
    return ret;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateComputePipelines(
    VkDevice dev, VkPipelineCache cache, uint32_t cnt,
    const VkComputePipelineCreateInfo *cis, const VkAllocationCallbacks *a, VkPipeline *outs) {
    (void)a;
    uvk_device_t *d = (uvk_device_t *)dev;
    VkResult ret = VK_SUCCESS;
    for (uint32_t i = 0; i < cnt; i++) {
        const VkComputePipelineCreateInfo *ci = &cis[i];
        VkPipelineCreateFlags pipe_flags = ci->flags;
        for (const VkBaseInStructure *pn = (const VkBaseInStructure *)ci->pNext; pn; pn = pn->pNext) {
            if (pn->sType == VK_STRUCTURE_TYPE_PIPELINE_CREATE_FLAGS_2_CREATE_INFO_KHR) {
                const VkPipelineCreateFlags2CreateInfoKHR *f2 = (const VkPipelineCreateFlags2CreateInfoKHR *)pn;
                pipe_flags = (VkPipelineCreateFlags)(f2->flags & 0xFFFFFFFFULL);
                break;
            }
        }
        uvk_wr_t wr; uvk_wr_init(&wr, 256);
        uvk_wr_u32(&wr, d->host_id);
        uvk_wr_u32(&wr, (uint32_t)(uintptr_t)cache);
        uvk_wr_u32(&wr, pipe_flags);
        uvk_wr_u32(&wr, (uint32_t)(uintptr_t)ci->layout);
        uvk_wr_u32(&wr, (uint32_t)(uintptr_t)ci->basePipelineHandle);
        uvk_wr_i32(&wr, ci->basePipelineIndex);
        VkShaderModule tmp_mod = VK_NULL_HANDLE;
        write_shader_stage(dev, &wr, &ci->stage, &tmp_mod);
        uint32_t id = 0;
        VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_COMPUTE_PIPE, wr.buf, (uint32_t)wr.len, &id);
        uvk_wr_free(&wr);
        if (tmp_mod != VK_NULL_HANDLE) uvk_DestroyShaderModule(dev, tmp_mod, NULL);
        outs[i] = (vr == VK_SUCCESS) ? (VkPipeline)(uintptr_t)id : VK_NULL_HANDLE;
        if (vr != VK_SUCCESS && ret == VK_SUCCESS) ret = vr;
    }
    return ret;
}

static VKAPI_ATTR void VKAPI_CALL uvk_DestroyPipeline(VkDevice dev, VkPipeline p, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_PIPELINE, (uint32_t)(uintptr_t)p);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateDescriptorPool(
    VkDevice dev, const VkDescriptorPoolCreateInfo *ci, const VkAllocationCallbacks *a, VkDescriptorPool *out) {
    (void)a;
    uvk_wr_t wr; uvk_wr_init(&wr, 64);
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, ci->flags);
    uvk_wr_u32(&wr, ci->maxSets);
    uvk_wr_u32(&wr, ci->poolSizeCount);
    if (ci->poolSizeCount)
        uvk_wr_bytes(&wr, ci->pPoolSizes, (size_t)ci->poolSizeCount * sizeof(VkDescriptorPoolSize));
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_DESC_POOL, wr.buf, (uint32_t)wr.len, &id);
    uvk_wr_free(&wr);
    if (vr == VK_SUCCESS) *out = (VkDescriptorPool)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyDescriptorPool(VkDevice dev, VkDescriptorPool dp, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_sync((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_DESC_POOL, (uint32_t)(uintptr_t)dp);
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_ResetDescriptorPool(VkDevice dev, VkDescriptorPool dp, VkDescriptorPoolResetFlags fl) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uint32_t req[3] = { d->host_id, (uint32_t)(uintptr_t)dp, fl };
    return (VkResult)uvk_dev_cmd_rpc_res(d, UGPU_OP_VK_RESET_DESC_POOL, req, sizeof(req));
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_AllocateDescriptorSets(
    VkDevice dev, const VkDescriptorSetAllocateInfo *ai, VkDescriptorSet *outs) {
    uvk_wr_t wr; uvk_wr_init(&wr, 12 + (size_t)ai->descriptorSetCount * 4U);
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, (uint32_t)(uintptr_t)ai->descriptorPool);
    uvk_wr_u32(&wr, ai->descriptorSetCount);
    for (uint32_t i = 0; i < ai->descriptorSetCount; i++)
        uvk_wr_u32(&wr, (uint32_t)(uintptr_t)ai->pSetLayouts[i]);
    const void *rep = NULL; uint32_t rlen = 0;
    int rc = uvk_rpc(UGPU_OP_VK_ALLOC_DESC_SETS, wr.buf, (uint32_t)wr.len, &rep, &rlen, NULL, 0, NULL);
    uvk_wr_free(&wr);
    if (rc != 0 || rlen < 8) return VK_ERROR_DEVICE_LOST;
    uvk_rd_t rd; uvk_rd_init(&rd, (const uint8_t *)rep, rlen);
    int32_t vr = uvk_rd_i32(&rd);
    uint32_t cnt = uvk_rd_u32(&rd);
    if (vr == VK_SUCCESS) {
        for (uint32_t i = 0; i < cnt && i < ai->descriptorSetCount; i++)
            outs[i] = (VkDescriptorSet)(uintptr_t)uvk_rd_u32(&rd);
    }
    return (VkResult)vr;
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_FreeDescriptorSets(
    VkDevice dev, VkDescriptorPool dp, uint32_t cnt, const VkDescriptorSet *sets) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uvk_wr_t wr; uvk_wr_init(&wr, 12 + (size_t)cnt * 4U);
    uvk_wr_u32(&wr, d->host_id);
    uvk_wr_u32(&wr, (uint32_t)(uintptr_t)dp);
    uvk_wr_u32(&wr, cnt);
    for (uint32_t i = 0; i < cnt; i++) uvk_wr_u32(&wr, (uint32_t)(uintptr_t)sets[i]);
    VkResult vr = (VkResult)uvk_dev_cmd_rpc_res(d, UGPU_OP_VK_FREE_DESC_SETS, wr.buf, (uint32_t)wr.len);
    uvk_wr_free(&wr);
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_UpdateDescriptorSets(
    VkDevice dev, uint32_t wc, const VkWriteDescriptorSet *ws, uint32_t cc, const VkCopyDescriptorSet *cs) {
    uvk_wr_t wr; uvk_wr_init(&wr, 256);
    uvk_wr_u32(&wr, ((uvk_device_t *)dev)->host_id);
    uvk_wr_u32(&wr, wc);
    uvk_wr_u32(&wr, cc);
    for (uint32_t i = 0; i < wc; i++) {
        const VkWriteDescriptorSet *w = &ws[i];
        uint32_t kind = 0;
        switch (w->descriptorType) {
        case VK_DESCRIPTOR_TYPE_STORAGE_IMAGE:
            atomic_store_explicit(&((uvk_device_t *)dev)->has_shader_buf_write, 1, memory_order_release);
            /* fallthrough */
        case VK_DESCRIPTOR_TYPE_SAMPLER:
        case VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER:
        case VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE:
        case VK_DESCRIPTOR_TYPE_INPUT_ATTACHMENT:
            kind = 1; break;
        case VK_DESCRIPTOR_TYPE_STORAGE_BUFFER:
        case VK_DESCRIPTOR_TYPE_STORAGE_BUFFER_DYNAMIC:
            atomic_store_explicit(&((uvk_device_t *)dev)->has_shader_buf_write, 1, memory_order_release);
            /* fallthrough */
        case VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER:
        case VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC:
            kind = 2; break;
        case VK_DESCRIPTOR_TYPE_STORAGE_TEXEL_BUFFER:
            atomic_store_explicit(&((uvk_device_t *)dev)->has_shader_buf_write, 1, memory_order_release);
            /* fallthrough */
        case VK_DESCRIPTOR_TYPE_UNIFORM_TEXEL_BUFFER:
            kind = 3; break;
        default: break;
        }
        uvk_wr_u32(&wr, (uint32_t)(uintptr_t)w->dstSet);
        uvk_wr_u32(&wr, w->dstBinding);
        uvk_wr_u32(&wr, w->dstArrayElement);
        uvk_wr_u32(&wr, w->descriptorCount);
        uvk_wr_u32(&wr, (uint32_t)w->descriptorType);
        uvk_wr_u32(&wr, kind);
        if (kind == 1 && w->pImageInfo) {
            for (uint32_t j = 0; j < w->descriptorCount; j++) {
                uvk_wr_u32(&wr, (uint32_t)(uintptr_t)w->pImageInfo[j].sampler);
                uvk_wr_u32(&wr, (uint32_t)(uintptr_t)w->pImageInfo[j].imageView);
                uvk_wr_u32(&wr, (uint32_t)w->pImageInfo[j].imageLayout);
            }
        } else if (kind == 2 && w->pBufferInfo) {
            for (uint32_t j = 0; j < w->descriptorCount; j++) {
                uvk_wr_u32(&wr, (uint32_t)(uintptr_t)w->pBufferInfo[j].buffer);
                uvk_wr_u32(&wr, 0);
                uvk_wr_u64(&wr, w->pBufferInfo[j].offset);
                uvk_wr_u64(&wr, w->pBufferInfo[j].range);
            }
        } else if (kind == 3 && w->pTexelBufferView) {
            for (uint32_t j = 0; j < w->descriptorCount; j++)
                uvk_wr_u32(&wr, (uint32_t)(uintptr_t)w->pTexelBufferView[j]);
        }
    }
    for (uint32_t i = 0; i < cc; i++) {
        uvk_wr_u32(&wr, (uint32_t)(uintptr_t)cs[i].srcSet);
        uvk_wr_u32(&wr, cs[i].srcBinding);
        uvk_wr_u32(&wr, cs[i].srcArrayElement);
        uvk_wr_u32(&wr, (uint32_t)(uintptr_t)cs[i].dstSet);
        uvk_wr_u32(&wr, cs[i].dstBinding);
        uvk_wr_u32(&wr, cs[i].dstArrayElement);
        uvk_wr_u32(&wr, cs[i].descriptorCount);
    }
    (void)uvk_dev_cmd_async((uvk_device_t *)dev, UGPU_OP_VK_UPDATE_DESC_SETS, wr.buf, (uint32_t)wr.len);
    uvk_wr_free(&wr);
}

/* Guest-only VK_KHR_descriptor_update_template (expands to uvk_UpdateDescriptorSets, 0 extra host RPCs!) */
typedef struct {
    uint32_t                          entry_count;
    VkDescriptorUpdateTemplateEntry   entries[];
} uvk_desc_tmpl_t;

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateDescriptorUpdateTemplate(
    VkDevice dev, const VkDescriptorUpdateTemplateCreateInfo *ci,
    const VkAllocationCallbacks *a, VkDescriptorUpdateTemplate *out) {
    (void)dev; (void)a;
    if (!ci || !out) return VK_ERROR_INITIALIZATION_FAILED;
    uint32_t ec = ci->descriptorUpdateEntryCount;
    uvk_desc_tmpl_t *t = (uvk_desc_tmpl_t *)malloc(sizeof(*t) + (size_t)ec * sizeof(VkDescriptorUpdateTemplateEntry));
    if (!t) return VK_ERROR_OUT_OF_HOST_MEMORY;
    t->entry_count = ec;
    if (ec > 0 && ci->pDescriptorUpdateEntries)
        memcpy(t->entries, ci->pDescriptorUpdateEntries, (size_t)ec * sizeof(VkDescriptorUpdateTemplateEntry));
    *out = (VkDescriptorUpdateTemplate)(uintptr_t)t;
    return VK_SUCCESS;
}

static VKAPI_ATTR void VKAPI_CALL uvk_DestroyDescriptorUpdateTemplate(
    VkDevice dev, VkDescriptorUpdateTemplate tmpl, const VkAllocationCallbacks *a) {
    (void)dev; (void)a;
    free((void *)(uintptr_t)tmpl);
}

static VKAPI_ATTR void VKAPI_CALL uvk_UpdateDescriptorSetWithTemplate(
    VkDevice dev, VkDescriptorSet dstSet, VkDescriptorUpdateTemplate tmpl, const void *pData) {
    const uvk_desc_tmpl_t *t = (const uvk_desc_tmpl_t *)(uintptr_t)tmpl;
    if (!t || t->entry_count == 0 || !pData) return;
    uint32_t ec = t->entry_count;
    VkWriteDescriptorSet *ws = (VkWriteDescriptorSet *)calloc(ec, sizeof(*ws));
    if (!ws) return;
    size_t n_img = 0, n_buf = 0, n_tbv = 0;
    for (uint32_t i = 0; i < ec; i++) {
        switch (t->entries[i].descriptorType) {
        case VK_DESCRIPTOR_TYPE_SAMPLER:
        case VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER:
        case VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE:
        case VK_DESCRIPTOR_TYPE_STORAGE_IMAGE:
        case VK_DESCRIPTOR_TYPE_INPUT_ATTACHMENT:
            n_img += t->entries[i].descriptorCount; break;
        case VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER:
        case VK_DESCRIPTOR_TYPE_STORAGE_BUFFER:
        case VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC:
        case VK_DESCRIPTOR_TYPE_STORAGE_BUFFER_DYNAMIC:
            n_buf += t->entries[i].descriptorCount; break;
        case VK_DESCRIPTOR_TYPE_UNIFORM_TEXEL_BUFFER:
        case VK_DESCRIPTOR_TYPE_STORAGE_TEXEL_BUFFER:
            n_tbv += t->entries[i].descriptorCount; break;
        default: break;
        }
    }
    VkDescriptorImageInfo  *imgs = n_img ? (VkDescriptorImageInfo  *)malloc(n_img * sizeof(*imgs)) : NULL;
    VkDescriptorBufferInfo *bufs = n_buf ? (VkDescriptorBufferInfo *)malloc(n_buf * sizeof(*bufs)) : NULL;
    VkBufferView           *tbvs = n_tbv ? (VkBufferView           *)malloc(n_tbv * sizeof(*tbvs)) : NULL;
    size_t oi = 0, ob = 0, ot = 0;
    uint32_t nw = 0;
    const uint8_t *base = (const uint8_t *)pData;
    for (uint32_t i = 0; i < ec; i++) {
        const VkDescriptorUpdateTemplateEntry *e = &t->entries[i];
        if (e->descriptorCount == 0) continue;
        VkWriteDescriptorSet *w = &ws[nw++];
        w->sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        w->dstSet = dstSet;
        w->dstBinding = e->dstBinding;
        w->dstArrayElement = e->dstArrayElement;
        w->descriptorCount = e->descriptorCount;
        w->descriptorType = e->descriptorType;
        switch (e->descriptorType) {
        case VK_DESCRIPTOR_TYPE_SAMPLER:
        case VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER:
        case VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE:
        case VK_DESCRIPTOR_TYPE_STORAGE_IMAGE:
        case VK_DESCRIPTOR_TYPE_INPUT_ATTACHMENT:
            w->pImageInfo = imgs + oi;
            for (uint32_t j = 0; j < e->descriptorCount; j++) {
                memcpy(&imgs[oi++], base + e->offset + (size_t)j * e->stride, sizeof(VkDescriptorImageInfo));
            }
            break;
        case VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER:
        case VK_DESCRIPTOR_TYPE_STORAGE_BUFFER:
        case VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC:
        case VK_DESCRIPTOR_TYPE_STORAGE_BUFFER_DYNAMIC:
            w->pBufferInfo = bufs + ob;
            for (uint32_t j = 0; j < e->descriptorCount; j++) {
                memcpy(&bufs[ob++], base + e->offset + (size_t)j * e->stride, sizeof(VkDescriptorBufferInfo));
            }
            break;
        case VK_DESCRIPTOR_TYPE_UNIFORM_TEXEL_BUFFER:
        case VK_DESCRIPTOR_TYPE_STORAGE_TEXEL_BUFFER:
            w->pTexelBufferView = tbvs + ot;
            for (uint32_t j = 0; j < e->descriptorCount; j++) {
                memcpy(&tbvs[ot++], base + e->offset + (size_t)j * e->stride, sizeof(VkBufferView));
            }
            break;
        default:
            nw--;
            break;
        }
    }
    if (nw > 0) uvk_UpdateDescriptorSets(dev, nw, ws, 0, NULL);
    free(tbvs); free(bufs); free(imgs); free(ws);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateQueryPool(
    VkDevice dev, const VkQueryPoolCreateInfo *ci, const VkAllocationCallbacks *a, VkQueryPool *out) {
    (void)a;
    uint32_t req[5] = { ((uvk_device_t *)dev)->host_id, ci->flags, (uint32_t)ci->queryType, ci->queryCount, ci->pipelineStatistics };
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_QUERY_POOL, req, sizeof(req), &id);
    if (vr == VK_SUCCESS) *out = (VkQueryPool)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyQueryPool(VkDevice dev, VkQueryPool qp, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_async((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_QUERY_POOL, (uint32_t)(uintptr_t)qp);
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetQueryPoolResults(
    VkDevice dev, VkQueryPool qp, uint32_t fq, uint32_t qc, size_t dsz, void *pData, VkDeviceSize stride, VkQueryResultFlags fl) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uvk_dev_drain_cmd_ring(d);
    struct { uint32_t dev_id, qpid, fq, qc, fl, pad; uint64_t dsz, stride; } req = {
        d->host_id, (uint32_t)(uintptr_t)qp, fq, qc, fl, 0, dsz, stride
    };
    const void *rep = NULL; uint32_t rlen = 0;
    if (uvk_rpc(UGPU_OP_VK_GET_QUERY_POOL_RESULTS, &req, sizeof(req), &rep, &rlen, NULL, 0, NULL) != 0 || rlen < 8)
        return VK_ERROR_DEVICE_LOST;
    uvk_rd_t rd; uvk_rd_init(&rd, (const uint8_t *)rep, rlen);
    int32_t vr = uvk_rd_i32(&rd);
    uint32_t got = uvk_rd_u32(&rd);
    if (got > dsz) got = (uint32_t)dsz;
    if (got > 0 && pData) uvk_rd_bytes(&rd, pData, got);
    return (VkResult)vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_ResetQueryPool(
    VkDevice dev, VkQueryPool qp, uint32_t fq, uint32_t qc) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uint32_t req[4] = { d->host_id, (uint32_t)(uintptr_t)qp, fq, qc };
    (void)uvk_dev_cmd_async(d, UGPU_OP_VK_RESET_QUERY_POOL_HOST, req, sizeof(req));
}

/* ============================================================================
 * 5. Command Pools & Async Batched Command Buffers
 * ============================================================================ */

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateCommandPool(
    VkDevice dev, const VkCommandPoolCreateInfo *ci, const VkAllocationCallbacks *a, VkCommandPool *out) {
    (void)a;
    uint32_t req[3] = { ((uvk_device_t *)dev)->host_id, ci->flags, ci->queueFamilyIndex };
    uint32_t id = 0;
    VkResult vr = uvk_rpc_create_id(UGPU_OP_VK_CREATE_CMD_POOL, req, sizeof(req), &id);
    if (vr == VK_SUCCESS) *out = (VkCommandPool)(uintptr_t)id;
    return vr;
}
static VKAPI_ATTR void VKAPI_CALL uvk_DestroyCommandPool(VkDevice dev, VkCommandPool cp, const VkAllocationCallbacks *a) {
    (void)a; uvk_dev_destroy_obj_sync((uvk_device_t *)dev, UGPU_OP_VK_DESTROY_CMD_POOL, (uint32_t)(uintptr_t)cp);
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_ResetCommandPool(VkDevice dev, VkCommandPool cp, VkCommandPoolResetFlags fl) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uint32_t req[3] = { d->host_id, (uint32_t)(uintptr_t)cp, fl };
    return (uvk_dev_cmd_async(d, UGPU_OP_VK_RESET_CMD_POOL, req, sizeof(req)) == 0)
        ? VK_SUCCESS : VK_ERROR_DEVICE_LOST;
}
static VKAPI_ATTR void VKAPI_CALL uvk_TrimCommandPool(VkDevice dev, VkCommandPool cp, VkCommandPoolTrimFlags fl) {
    (void)dev; (void)cp; (void)fl;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_AllocateCommandBuffers(
    VkDevice dev, const VkCommandBufferAllocateInfo *ai, VkCommandBuffer *outs) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uint32_t req[4] = { d->host_id, (uint32_t)(uintptr_t)ai->commandPool, (uint32_t)ai->level, ai->commandBufferCount };
    const void *rep = NULL; uint32_t rlen = 0;
    if (uvk_rpc(UGPU_OP_VK_ALLOC_CMD_BUFS, req, sizeof(req), &rep, &rlen, NULL, 0, NULL) != 0 || rlen < 8)
        return VK_ERROR_DEVICE_LOST;
    uvk_rd_t rd; uvk_rd_init(&rd, (const uint8_t *)rep, rlen);
    int32_t vr = uvk_rd_i32(&rd);
    uint32_t cnt = uvk_rd_u32(&rd);
    if (vr != VK_SUCCESS) return (VkResult)vr;
    for (uint32_t i = 0; i < cnt && i < ai->commandBufferCount; i++) {
        uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)calloc(1, sizeof(*cb));
        set_loader_magic_value(cb);
        cb->dev = d;
        cb->host_id = uvk_rd_u32(&rd);
        cb->pool_id = (uint32_t)(uintptr_t)ai->commandPool;
        cb->level = (uint32_t)ai->level;
        cb->pending_record = 0;
        outs[i] = (VkCommandBuffer)cb;
    }
    return VK_SUCCESS;
}
static VKAPI_ATTR void VKAPI_CALL uvk_FreeCommandBuffers(
    VkDevice dev, VkCommandPool cp, uint32_t cnt, const VkCommandBuffer *cbs) {
    uvk_device_t *d = (uvk_device_t *)dev;
    uvk_wr_t wr; uvk_wr_init(&wr, 12 + (size_t)cnt * 4U);
    uvk_wr_u32(&wr, d->host_id);
    uvk_wr_u32(&wr, (uint32_t)(uintptr_t)cp);
    uvk_wr_u32(&wr, cnt);
    for (uint32_t i = 0; i < cnt; i++) {
        uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)cbs[i];
        uvk_wr_u32(&wr, cb ? cb->host_id : 0);
        if (cb) { uvk_wr_free(&cb->stream); free(cb); }
    }
    (void)uvk_dev_cmd_rpc(d, UGPU_OP_VK_FREE_CMD_BUFS, wr.buf, (uint32_t)wr.len, NULL, 0, NULL);
    uvk_wr_free(&wr);
}
static VKAPI_ATTR VkResult VKAPI_CALL uvk_ResetCommandBuffer(VkCommandBuffer commandBuffer, VkCommandBufferResetFlags fl) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)commandBuffer;
    cb->stream.len = 0; cb->stream.err = 0; cb->pending_record = 0;
    cb->reads_host_mem = 0; cb->writes_host_mem = 0; cb->has_draw = 0; cb->has_img_op = 0;
    uint32_t req[3] = { cb->dev->host_id, cb->host_id, fl };
    return (uvk_dev_cmd_async(cb->dev, UGPU_OP_VK_RESET_CMD_BUF, req, sizeof(req)) == 0)
        ? VK_SUCCESS : VK_ERROR_DEVICE_LOST;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_BeginCommandBuffer(
    VkCommandBuffer commandBuffer, const VkCommandBufferBeginInfo *bi) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)commandBuffer;
    cb->stream.len = 0;
    cb->stream.err = 0;
    cb->pending_record = 0;
    cb->reads_host_mem = 0;
    cb->writes_host_mem = 0;
    cb->has_draw = 0;
    cb->has_img_op = 0;
    memset(&cb->rec_hdr, 0, sizeof(cb->rec_hdr));
    cb->rec_hdr.dev_id = cb->dev->host_id;
    cb->rec_hdr.cb_id = cb->host_id;
    cb->rec_hdr.begin_flags = bi ? bi->flags : 0;
    if (bi && bi->pInheritanceInfo) {
        const VkCommandBufferInheritanceInfo *in = bi->pInheritanceInfo;
        cb->rec_hdr.has_inherit = 1;
        cb->rec_hdr.inh_rp_id = (uint32_t)(uintptr_t)in->renderPass;
        cb->rec_hdr.inh_subpass = in->subpass;
        cb->rec_hdr.inh_fb_id = (uint32_t)(uintptr_t)in->framebuffer;
        cb->rec_hdr.inh_occ_en = in->occlusionQueryEnable;
        cb->rec_hdr.inh_query_flags = in->queryFlags;
        cb->rec_hdr.inh_pipe_stats = in->pipelineStatistics;
    }
    (void)uvk_wr_bytes(&cb->stream, &cb->rec_hdr, sizeof(cb->rec_hdr));
    return cb->stream.err ? VK_ERROR_OUT_OF_HOST_MEMORY : VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_EndCommandBuffer(VkCommandBuffer commandBuffer) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)commandBuffer;
    if (cb->stream.err) return VK_ERROR_OUT_OF_HOST_MEMORY;
    /* Defer primary non-simultaneous CBs until vkQueueSubmit (0 RPC here, coalesced on d->cmd_ring!).
     * Secondary CBs & SIMULTANEOUS_USE CBs record immediately on d->cmd_ring for safe reuse/execute. */
    if (cb->level == VK_COMMAND_BUFFER_LEVEL_PRIMARY &&
        !(cb->rec_hdr.begin_flags & VK_COMMAND_BUFFER_USAGE_SIMULTANEOUS_USE_BIT)) {
        cb->pending_record = 1;
        return VK_SUCCESS;
    }
    cb->pending_record = 0;
    return (VkResult)uvk_dev_cmd_rpc_res(cb->dev, UGPU_OP_VK_RECORD_CMD_BUF,
                                         cb->stream.buf, (uint32_t)cb->stream.len);
}

/* ---- All 46 vkCmd* streaming functions (0 syscalls per call!) ---- */
static VKAPI_ATTR void VKAPI_CALL uvk_CmdBindPipeline(VkCommandBuffer c, VkPipelineBindPoint bp, VkPipeline p) {
    uint32_t b[2] = { (uint32_t)bp, (uint32_t)(uintptr_t)p };
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_BIND_PIPELINE, b, sizeof(b));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetViewport(VkCommandBuffer c, uint32_t f, uint32_t n, const VkViewport *v) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    uvk_cmd_hdr_t h = { UVK_CMD_SET_VIEWPORT, 8U + n * (uint32_t)sizeof(VkViewport) };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h)); uvk_wr_u32(&cb->stream, f); uvk_wr_u32(&cb->stream, n);
    uvk_wr_bytes(&cb->stream, v, (size_t)n * sizeof(VkViewport));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetScissor(VkCommandBuffer c, uint32_t f, uint32_t n, const VkRect2D *r) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    uvk_cmd_hdr_t h = { UVK_CMD_SET_SCISSOR, 8U + n * (uint32_t)sizeof(VkRect2D) };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h)); uvk_wr_u32(&cb->stream, f); uvk_wr_u32(&cb->stream, n);
    uvk_wr_bytes(&cb->stream, r, (size_t)n * sizeof(VkRect2D));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetLineWidth(VkCommandBuffer c, float w) {
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_SET_LINE_WIDTH, &w, 4);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetDepthBias(VkCommandBuffer c, float a, float b, float s) {
    float v[3] = { a, b, s };
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_SET_DEPTH_BIAS, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetBlendConstants(VkCommandBuffer c, const float bc[4]) {
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_SET_BLEND_CONSTANTS, bc, 16);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetDepthBounds(VkCommandBuffer c, float mn, float mx) {
    float v[2] = { mn, mx };
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_SET_DEPTH_BOUNDS, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetStencilCompareMask(VkCommandBuffer c, VkStencilFaceFlags f, uint32_t m) {
    uint32_t v[2] = { f, m }; uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_SET_STENCIL_CMP_MASK, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetStencilWriteMask(VkCommandBuffer c, VkStencilFaceFlags f, uint32_t m) {
    uint32_t v[2] = { f, m }; uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_SET_STENCIL_WR_MASK, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetStencilReference(VkCommandBuffer c, VkStencilFaceFlags f, uint32_t r) {
    uint32_t v[2] = { f, r }; uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_SET_STENCIL_REF, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdBindDescriptorSets(
    VkCommandBuffer c, VkPipelineBindPoint bp, VkPipelineLayout pl, uint32_t first,
    uint32_t sc, const VkDescriptorSet *sets, uint32_t dc, const uint32_t *dyns) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_BIND_DESC_SETS, 20U + (sc + dc) * 4U };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)bp); uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)pl);
    uvk_wr_u32(&cb->stream, first); uvk_wr_u32(&cb->stream, sc); uvk_wr_u32(&cb->stream, dc);
    for (uint32_t i = 0; i < sc; i++) uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)sets[i]);
    if (dc && dyns) uvk_wr_bytes(&cb->stream, dyns, (size_t)dc * 4U);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdBindIndexBuffer(VkCommandBuffer c, VkBuffer b, VkDeviceSize off, VkIndexType it) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1;
    struct { uint32_t bid, it; uint64_t off; } v = { (uint32_t)(uintptr_t)b, (uint32_t)it, off };
    uvk_cmd_emit(cb, UVK_CMD_BIND_INDEX_BUFFER, &v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdBindVertexBuffers(
    VkCommandBuffer c, uint32_t first, uint32_t cnt, const VkBuffer *bs, const VkDeviceSize *offs) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_BIND_VERTEX_BUFFERS, 8U + cnt * 12U };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h)); uvk_wr_u32(&cb->stream, first); uvk_wr_u32(&cb->stream, cnt);
    for (uint32_t i = 0; i < cnt; i++) uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)bs[i]);
    for (uint32_t i = 0; i < cnt; i++) uvk_wr_u64(&cb->stream, offs[i]);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdDraw(VkCommandBuffer c, uint32_t vc, uint32_t ic, uint32_t fv, uint32_t fi) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->has_draw = 1;
    uint32_t v[4] = { vc, ic, fv, fi }; uvk_cmd_emit(cb, UVK_CMD_DRAW, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdDrawIndexed(VkCommandBuffer c, uint32_t ic, uint32_t inc, uint32_t fi, int32_t vo, uint32_t fin) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->has_draw = 1;
    struct { uint32_t a, b, c; int32_t d; uint32_t e; } v = { ic, inc, fi, vo, fin };
    uvk_cmd_emit(cb, UVK_CMD_DRAW_INDEXED, &v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdDrawIndirect(VkCommandBuffer c, VkBuffer b, VkDeviceSize off, uint32_t dc, uint32_t st) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->has_draw = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_DRAW_INDIRECT, 20U };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)b); uvk_wr_u32(&cb->stream, dc); uvk_wr_u32(&cb->stream, st); uvk_wr_u64(&cb->stream, off);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdDrawIndexedIndirect(VkCommandBuffer c, VkBuffer b, VkDeviceSize off, uint32_t dc, uint32_t st) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->has_draw = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_DRAW_INDEXED_INDIRECT, 20U };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)b); uvk_wr_u32(&cb->stream, dc); uvk_wr_u32(&cb->stream, st); uvk_wr_u64(&cb->stream, off);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdDispatch(VkCommandBuffer c, uint32_t x, uint32_t y, uint32_t z) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->writes_host_mem = 1;
    uint32_t v[3] = { x, y, z }; uvk_cmd_emit(cb, UVK_CMD_DISPATCH, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdDispatchIndirect(VkCommandBuffer c, VkBuffer b, VkDeviceSize off) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->writes_host_mem = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_DISPATCH_INDIRECT, 12U };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h)); uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)b); uvk_wr_u64(&cb->stream, off);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdCopyBuffer(VkCommandBuffer c, VkBuffer s, VkBuffer d, uint32_t n, const VkBufferCopy *r) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->writes_host_mem = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_COPY_BUFFER, 12U + n * (uint32_t)sizeof(VkBufferCopy) };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)s); uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)d); uvk_wr_u32(&cb->stream, n);
    uvk_wr_bytes(&cb->stream, r, (size_t)n * sizeof(VkBufferCopy));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdCopyImage(VkCommandBuffer c, VkImage s, VkImageLayout sl, VkImage d, VkImageLayout dl, uint32_t n, const VkImageCopy *r) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->has_img_op = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_COPY_IMAGE, 20U + n * (uint32_t)sizeof(VkImageCopy) };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)s); uvk_wr_u32(&cb->stream, (uint32_t)sl);
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)d); uvk_wr_u32(&cb->stream, (uint32_t)dl); uvk_wr_u32(&cb->stream, n);
    uvk_wr_bytes(&cb->stream, r, (size_t)n * sizeof(VkImageCopy));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdBlitImage(VkCommandBuffer c, VkImage s, VkImageLayout sl, VkImage d, VkImageLayout dl, uint32_t n, const VkImageBlit *r, VkFilter fl) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->has_img_op = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_BLIT_IMAGE, 24U + n * (uint32_t)sizeof(VkImageBlit) };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)s); uvk_wr_u32(&cb->stream, (uint32_t)sl);
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)d); uvk_wr_u32(&cb->stream, (uint32_t)dl);
    uvk_wr_u32(&cb->stream, n); uvk_wr_u32(&cb->stream, (uint32_t)fl);
    uvk_wr_bytes(&cb->stream, r, (size_t)n * sizeof(VkImageBlit));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdCopyBufferToImage(VkCommandBuffer c, VkBuffer s, VkImage d, VkImageLayout dl, uint32_t n, const VkBufferImageCopy *r) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->has_img_op = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_COPY_BUFFER_TO_IMAGE, 16U + n * (uint32_t)sizeof(VkBufferImageCopy) };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)s); uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)d);
    uvk_wr_u32(&cb->stream, (uint32_t)dl); uvk_wr_u32(&cb->stream, n);
    uvk_wr_bytes(&cb->stream, r, (size_t)n * sizeof(VkBufferImageCopy));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdCopyImageToBuffer(VkCommandBuffer c, VkImage s, VkImageLayout sl, VkBuffer d, uint32_t n, const VkBufferImageCopy *r) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->writes_host_mem = 1; cb->has_img_op = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_COPY_IMAGE_TO_BUFFER, 16U + n * (uint32_t)sizeof(VkBufferImageCopy) };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)s); uvk_wr_u32(&cb->stream, (uint32_t)sl);
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)d); uvk_wr_u32(&cb->stream, n);
    uvk_wr_bytes(&cb->stream, r, (size_t)n * sizeof(VkBufferImageCopy));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdUpdateBuffer(VkCommandBuffer c, VkBuffer b, VkDeviceSize off, VkDeviceSize sz, const void *data) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->writes_host_mem = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_UPDATE_BUFFER, 20U + (uint32_t)sz };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)b); uvk_wr_u64(&cb->stream, off); uvk_wr_u64(&cb->stream, sz);
    uvk_wr_bytes(&cb->stream, data, (size_t)sz);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdFillBuffer(VkCommandBuffer c, VkBuffer b, VkDeviceSize off, VkDeviceSize sz, uint32_t val) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->writes_host_mem = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_FILL_BUFFER, 24U };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)b); uvk_wr_u32(&cb->stream, val);
    uvk_wr_u64(&cb->stream, off); uvk_wr_u64(&cb->stream, sz);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdClearColorImage(VkCommandBuffer c, VkImage im, VkImageLayout l, const VkClearColorValue *cv, uint32_t n, const VkImageSubresourceRange *r) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->has_img_op = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_CLEAR_COLOR_IMAGE, 12U + (uint32_t)sizeof(*cv) + n * (uint32_t)sizeof(*r) };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)im); uvk_wr_u32(&cb->stream, (uint32_t)l); uvk_wr_u32(&cb->stream, n);
    uvk_wr_bytes(&cb->stream, cv, sizeof(*cv)); uvk_wr_bytes(&cb->stream, r, (size_t)n * sizeof(*r));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdClearDepthStencilImage(VkCommandBuffer c, VkImage im, VkImageLayout l, const VkClearDepthStencilValue *dv, uint32_t n, const VkImageSubresourceRange *r) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->has_img_op = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_CLEAR_DEPTH_STENCIL, 12U + (uint32_t)sizeof(*dv) + n * (uint32_t)sizeof(*r) };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)im); uvk_wr_u32(&cb->stream, (uint32_t)l); uvk_wr_u32(&cb->stream, n);
    uvk_wr_bytes(&cb->stream, dv, sizeof(*dv)); uvk_wr_bytes(&cb->stream, r, (size_t)n * sizeof(*r));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdClearAttachments(VkCommandBuffer c, uint32_t ac, const VkClearAttachment *as, uint32_t rc, const VkClearRect *rs) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->has_img_op = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_CLEAR_ATTACHMENTS, 8U + ac * (uint32_t)sizeof(*as) + rc * (uint32_t)sizeof(*rs) };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h)); uvk_wr_u32(&cb->stream, ac); uvk_wr_u32(&cb->stream, rc);
    uvk_wr_bytes(&cb->stream, as, (size_t)ac * sizeof(*as)); uvk_wr_bytes(&cb->stream, rs, (size_t)rc * sizeof(*rs));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdResolveImage(VkCommandBuffer c, VkImage s, VkImageLayout sl, VkImage d, VkImageLayout dl, uint32_t n, const VkImageResolve *r) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->has_img_op = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_RESOLVE_IMAGE, 20U + n * (uint32_t)sizeof(*r) };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)s); uvk_wr_u32(&cb->stream, (uint32_t)sl);
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)d); uvk_wr_u32(&cb->stream, (uint32_t)dl); uvk_wr_u32(&cb->stream, n);
    uvk_wr_bytes(&cb->stream, r, (size_t)n * sizeof(*r));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetEvent(VkCommandBuffer c, VkEvent e, VkPipelineStageFlags sm) {
    uint32_t v[2] = { (uint32_t)(uintptr_t)e, sm }; uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_SET_EVENT, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdResetEvent(VkCommandBuffer c, VkEvent e, VkPipelineStageFlags sm) {
    uint32_t v[2] = { (uint32_t)(uintptr_t)e, sm }; uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_RESET_EVENT, v, sizeof(v));
}
static void emit_barriers(uvk_cmd_buf_t *cb, uint32_t op, uint32_t evc, const VkEvent *evs,
                          VkPipelineStageFlags src_sm, VkPipelineStageFlags dst_sm, VkDependencyFlags dep,
                          uint32_t mc, const VkMemoryBarrier *mbs,
                          uint32_t bc, const VkBufferMemoryBarrier *bbs,
                          uint32_t ic, const VkImageMemoryBarrier *ibs) {
    uvk_wr_t tmp; uvk_wr_init(&tmp, 128);
    if (op == UVK_CMD_WAIT_EVENTS) {
        uvk_wr_u32(&tmp, evc);
        for (uint32_t i = 0; i < evc; i++) uvk_wr_u32(&tmp, (uint32_t)(uintptr_t)evs[i]);
    }
    uvk_wr_u32(&tmp, src_sm); uvk_wr_u32(&tmp, dst_sm);
    if (op == UVK_CMD_PIPELINE_BARRIER) uvk_wr_u32(&tmp, dep);
    uvk_wr_u32(&tmp, mc); uvk_wr_u32(&tmp, bc); uvk_wr_u32(&tmp, ic);
    for (uint32_t i = 0; i < mc; i++) {
        uvk_wr_u32(&tmp, mbs[i].srcAccessMask); uvk_wr_u32(&tmp, mbs[i].dstAccessMask);
    }
    for (uint32_t i = 0; i < bc; i++) {
        uvk_wr_u32(&tmp, bbs[i].srcAccessMask); uvk_wr_u32(&tmp, bbs[i].dstAccessMask);
        uvk_wr_u32(&tmp, bbs[i].srcQueueFamilyIndex); uvk_wr_u32(&tmp, bbs[i].dstQueueFamilyIndex);
        uvk_wr_u32(&tmp, (uint32_t)(uintptr_t)bbs[i].buffer);
        uvk_wr_u64(&tmp, bbs[i].offset); uvk_wr_u64(&tmp, bbs[i].size);
    }
    for (uint32_t i = 0; i < ic; i++) {
        uvk_wr_u32(&tmp, ibs[i].srcAccessMask); uvk_wr_u32(&tmp, ibs[i].dstAccessMask);
        uvk_wr_u32(&tmp, (uint32_t)ibs[i].oldLayout); uvk_wr_u32(&tmp, (uint32_t)ibs[i].newLayout);
        uvk_wr_u32(&tmp, ibs[i].srcQueueFamilyIndex); uvk_wr_u32(&tmp, ibs[i].dstQueueFamilyIndex);
        uvk_wr_u32(&tmp, (uint32_t)(uintptr_t)ibs[i].image);
        uvk_wr_bytes(&tmp, &ibs[i].subresourceRange, sizeof(VkImageSubresourceRange));
    }
    uvk_cmd_emit(cb, op, tmp.buf, (uint32_t)tmp.len);
    uvk_wr_free(&tmp);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdWaitEvents(
    VkCommandBuffer c, uint32_t evc, const VkEvent *evs,
    VkPipelineStageFlags s, VkPipelineStageFlags d,
    uint32_t mc, const VkMemoryBarrier *m, uint32_t bc, const VkBufferMemoryBarrier *b,
    uint32_t ic, const VkImageMemoryBarrier *i) {
    emit_barriers((uvk_cmd_buf_t *)c, UVK_CMD_WAIT_EVENTS, evc, evs, s, d, 0, mc, m, bc, b, ic, i);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdPipelineBarrier(
    VkCommandBuffer c, VkPipelineStageFlags s, VkPipelineStageFlags d, VkDependencyFlags dep,
    uint32_t mc, const VkMemoryBarrier *m, uint32_t bc, const VkBufferMemoryBarrier *b,
    uint32_t ic, const VkImageMemoryBarrier *i) {
    emit_barriers((uvk_cmd_buf_t *)c, UVK_CMD_PIPELINE_BARRIER, 0, NULL, s, d, dep, mc, m, bc, b, ic, i);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdBeginQuery(VkCommandBuffer c, VkQueryPool qp, uint32_t q, VkQueryControlFlags f) {
    uint32_t v[3] = { (uint32_t)(uintptr_t)qp, q, f }; uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_BEGIN_QUERY, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdEndQuery(VkCommandBuffer c, VkQueryPool qp, uint32_t q) {
    uint32_t v[2] = { (uint32_t)(uintptr_t)qp, q }; uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_END_QUERY, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdResetQueryPool(VkCommandBuffer c, VkQueryPool qp, uint32_t fq, uint32_t qc) {
    uint32_t v[3] = { (uint32_t)(uintptr_t)qp, fq, qc }; uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_RESET_QUERY_POOL, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdWriteTimestamp(VkCommandBuffer c, VkPipelineStageFlagBits s, VkQueryPool qp, uint32_t q) {
    uint32_t v[3] = { (uint32_t)s, (uint32_t)(uintptr_t)qp, q }; uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_WRITE_TIMESTAMP, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdCopyQueryPoolResults(
    VkCommandBuffer c, VkQueryPool qp, uint32_t fq, uint32_t qc, VkBuffer b, VkDeviceSize off, VkDeviceSize st, VkQueryResultFlags fl) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->writes_host_mem = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_COPY_QUERY_RESULTS, 36U };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)qp); uvk_wr_u32(&cb->stream, fq); uvk_wr_u32(&cb->stream, qc);
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)b); uvk_wr_u32(&cb->stream, fl);
    uvk_wr_u64(&cb->stream, off); uvk_wr_u64(&cb->stream, st);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdPushConstants(VkCommandBuffer c, VkPipelineLayout pl, VkShaderStageFlags sf, uint32_t off, uint32_t sz, const void *val) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    uvk_cmd_hdr_t h = { UVK_CMD_PUSH_CONSTANTS, 16U + sz };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)pl); uvk_wr_u32(&cb->stream, sf);
    uvk_wr_u32(&cb->stream, off); uvk_wr_u32(&cb->stream, sz);
    uvk_wr_bytes(&cb->stream, val, sz);
}
static void uvk_emit_begin_rp_common(uvk_cmd_buf_t *cb, uint32_t op, const VkRenderPassBeginInfo *bi, VkSubpassContents sc) {
    cb->has_img_op = 1;
    const VkRenderPassAttachmentBeginInfo *abi = NULL;
    for (const VkBaseInStructure *pn = (const VkBaseInStructure *)bi->pNext; pn; pn = pn->pNext) {
        if (pn->sType == VK_STRUCTURE_TYPE_RENDER_PASS_ATTACHMENT_BEGIN_INFO) {
            abi = (const VkRenderPassAttachmentBeginInfo *)pn;
            break;
        }
    }
    uint32_t ac = (abi && abi->attachmentCount && abi->pAttachments) ? abi->attachmentCount : 0U;
    uint32_t body_len = 20U + (uint32_t)sizeof(VkRect2D) + bi->clearValueCount * (uint32_t)sizeof(VkClearValue) + ac * 4U;
    uvk_cmd_hdr_t h = { op, body_len };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)bi->renderPass);
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)bi->framebuffer);
    uvk_wr_bytes(&cb->stream, &bi->renderArea, sizeof(VkRect2D));
    uvk_wr_u32(&cb->stream, bi->clearValueCount);
    uvk_wr_u32(&cb->stream, (uint32_t)sc);
    if (bi->clearValueCount && bi->pClearValues)
        uvk_wr_bytes(&cb->stream, bi->pClearValues, (size_t)bi->clearValueCount * sizeof(VkClearValue));
    uvk_wr_u32(&cb->stream, ac);
    for (uint32_t i = 0; i < ac; i++)
        uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)abi->pAttachments[i]);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdBeginRenderPass(VkCommandBuffer c, const VkRenderPassBeginInfo *bi, VkSubpassContents sc) {
    uvk_emit_begin_rp_common((uvk_cmd_buf_t *)c, UVK_CMD_BEGIN_RENDER_PASS, bi, sc);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdNextSubpass(VkCommandBuffer c, VkSubpassContents sc) {
    uint32_t v = (uint32_t)sc; uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_NEXT_SUBPASS, &v, 4);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdEndRenderPass(VkCommandBuffer c) {
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_END_RENDER_PASS, NULL, 0);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdBeginRenderPass2(VkCommandBuffer c, const VkRenderPassBeginInfo *bi, const VkSubpassBeginInfo *sbi) {
    uvk_emit_begin_rp_common((uvk_cmd_buf_t *)c, UVK_CMD_BEGIN_RENDER_PASS2, bi, sbi ? sbi->contents : VK_SUBPASS_CONTENTS_INLINE);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdNextSubpass2(VkCommandBuffer c, const VkSubpassBeginInfo *sbi, const VkSubpassEndInfo *sei) {
    (void)sei;
    uint32_t v = sbi ? (uint32_t)sbi->contents : (uint32_t)VK_SUBPASS_CONTENTS_INLINE;
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_NEXT_SUBPASS2, &v, 4);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdEndRenderPass2(VkCommandBuffer c, const VkSubpassEndInfo *sei) {
    (void)sei;
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_END_RENDER_PASS2, NULL, 0);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetLineStippleEXT(VkCommandBuffer c, uint32_t factor, uint16_t pattern) {
    uint32_t v[2] = { factor, (uint32_t)pattern };
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_SET_LINE_STIPPLE, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdBindTransformFeedbackBuffersEXT(
    VkCommandBuffer c, uint32_t first, uint32_t cnt, const VkBuffer *bufs, const VkDeviceSize *offs, const VkDeviceSize *szs) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->writes_host_mem = 1;
    uint32_t hsz = (szs != NULL) ? 1U : 0U;
    uint32_t len = 12U + cnt * 4U + cnt * 8U + (hsz ? cnt * 8U : 0U);
    uvk_cmd_hdr_t h = { UVK_CMD_BIND_TF_BUFFERS, len };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, first); uvk_wr_u32(&cb->stream, cnt); uvk_wr_u32(&cb->stream, hsz);
    for (uint32_t i = 0; i < cnt; i++) uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)bufs[i]);
    if (cnt) uvk_wr_bytes(&cb->stream, offs, (size_t)cnt * sizeof(VkDeviceSize));
    if (hsz && cnt) uvk_wr_bytes(&cb->stream, szs, (size_t)cnt * sizeof(VkDeviceSize));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdBeginTransformFeedbackEXT(
    VkCommandBuffer c, uint32_t first, uint32_t cnt, const VkBuffer *cbufs, const VkDeviceSize *coffs) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->writes_host_mem = 1;
    uint32_t hcb = (cbufs != NULL && cnt > 0) ? 1U : 0U;
    uint32_t hoff = (coffs != NULL && cnt > 0) ? 1U : 0U;
    uint32_t len = 16U + (hcb ? cnt * 4U : 0U) + (hoff ? cnt * 8U : 0U);
    uvk_cmd_hdr_t h = { UVK_CMD_BEGIN_TF, len };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, first); uvk_wr_u32(&cb->stream, cnt); uvk_wr_u32(&cb->stream, hcb); uvk_wr_u32(&cb->stream, hoff);
    if (hcb) { for (uint32_t i = 0; i < cnt; i++) uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)cbufs[i]); }
    if (hoff) uvk_wr_bytes(&cb->stream, coffs, (size_t)cnt * sizeof(VkDeviceSize));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdEndTransformFeedbackEXT(
    VkCommandBuffer c, uint32_t first, uint32_t cnt, const VkBuffer *cbufs, const VkDeviceSize *coffs) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    uint32_t hcb = (cbufs != NULL && cnt > 0) ? 1U : 0U;
    uint32_t hoff = (coffs != NULL && cnt > 0) ? 1U : 0U;
    uint32_t len = 16U + (hcb ? cnt * 4U : 0U) + (hoff ? cnt * 8U : 0U);
    uvk_cmd_hdr_t h = { UVK_CMD_END_TF, len };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, first); uvk_wr_u32(&cb->stream, cnt); uvk_wr_u32(&cb->stream, hcb); uvk_wr_u32(&cb->stream, hoff);
    if (hcb) { for (uint32_t i = 0; i < cnt; i++) uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)cbufs[i]); }
    if (hoff) uvk_wr_bytes(&cb->stream, coffs, (size_t)cnt * sizeof(VkDeviceSize));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdBeginQueryIndexedEXT(VkCommandBuffer c, VkQueryPool qp, uint32_t q, VkQueryControlFlags fl, uint32_t idx) {
    uint32_t v[4] = { (uint32_t)(uintptr_t)qp, q, fl, idx };
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_BEGIN_QUERY_INDEXED, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdEndQueryIndexedEXT(VkCommandBuffer c, VkQueryPool qp, uint32_t q, uint32_t idx) {
    uint32_t v[3] = { (uint32_t)(uintptr_t)qp, q, idx };
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_END_QUERY_INDEXED, v, sizeof(v));
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdDrawIndirectByteCountEXT(
    VkCommandBuffer c, uint32_t ic, uint32_t fi, VkBuffer b, VkDeviceSize off, uint32_t co, uint32_t vs) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->has_draw = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_DRAW_INDIRECT_BYTE_COUNT, 28U };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, ic); uvk_wr_u32(&cb->stream, fi);
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)b); uvk_wr_u32(&cb->stream, co); uvk_wr_u32(&cb->stream, vs);
    uvk_wr_u64(&cb->stream, off);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdExecuteCommands(VkCommandBuffer c, uint32_t cnt, const VkCommandBuffer *cbs) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    uvk_cmd_hdr_t h = { UVK_CMD_EXECUTE_COMMANDS, 4U + cnt * 4U };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h)); uvk_wr_u32(&cb->stream, cnt);
    for (uint32_t i = 0; i < cnt; i++) {
        uvk_cmd_buf_t *scb = (uvk_cmd_buf_t *)cbs[i];
        uvk_wr_u32(&cb->stream, scb->host_id);
        if (scb->reads_host_mem) cb->reads_host_mem = 1;
        if (scb->writes_host_mem) cb->writes_host_mem = 1;
        if (scb->has_draw) cb->has_draw = 1;
        if (scb->has_img_op) cb->has_img_op = 1;
    }
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetDeviceMask(VkCommandBuffer c, uint32_t m) {
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_SET_DEVICE_MASK, &m, 4);
}
static VKAPI_ATTR void VKAPI_CALL uvk_CmdDispatchBase(VkCommandBuffer c, uint32_t bx, uint32_t by, uint32_t bz, uint32_t gx, uint32_t gy, uint32_t gz) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->writes_host_mem = 1;
    uint32_t v[6] = { bx, by, bz, gx, gy, gz };
    uvk_cmd_emit(cb, UVK_CMD_DISPATCH_BASE, v, sizeof(v));
}

/* ============================================================================
 * Phase 6 Tahap 3C — DXVK / Wine / Vulkan 1.2 & 1.3 Guest Shims
 * ============================================================================ */

static VKAPI_ATTR VkDeviceAddress VKAPI_CALL uvk_GetBufferDeviceAddress(
    VkDevice dev, const VkBufferDeviceAddressInfo *pInfo) {
    uvk_device_t *d = (uvk_device_t *)dev;
    if (!d || !pInfo) return 0;
    atomic_store_explicit(&d->has_shader_buf_write, 1, memory_order_release);
    uvk_dev_obj_req_t req = { d->host_id, (uint32_t)(uintptr_t)pInfo->buffer };
    const void *rep = NULL;
    uint32_t rlen = 0;
    uint64_t addr = 0;
    if (uvk_rpc(UGPU_OP_VK_GET_BUF_DEV_ADDR, &req, sizeof(req), &rep, &rlen, NULL, 0, NULL) == 0 &&
        rlen >= sizeof(addr)) {
        memcpy(&addr, rep, sizeof(addr));
    }
    return (VkDeviceAddress)addr;
}

static VKAPI_ATTR uint64_t VKAPI_CALL uvk_GetBufferOpaqueCaptureAddress(
    VkDevice dev, const VkBufferDeviceAddressInfo *pInfo) {
    return (uint64_t)uvk_GetBufferDeviceAddress(dev, pInfo);
}

static VKAPI_ATTR uint64_t VKAPI_CALL uvk_GetDeviceMemoryOpaqueCaptureAddress(
    VkDevice dev, const VkDeviceMemoryOpaqueCaptureAddressInfo *pInfo) {
    (void)dev; (void)pInfo;
    return 0;
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdDrawIndirectCount(
    VkCommandBuffer c, VkBuffer b, VkDeviceSize boff, VkBuffer cb_buf, VkDeviceSize coff, uint32_t mdc, uint32_t st) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->has_draw = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_DRAW_INDIRECT_COUNT, 32U };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)b);
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)cb_buf);
    uvk_wr_u32(&cb->stream, mdc);
    uvk_wr_u32(&cb->stream, st);
    uvk_wr_u64(&cb->stream, boff);
    uvk_wr_u64(&cb->stream, coff);
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdDrawIndexedIndirectCount(
    VkCommandBuffer c, VkBuffer b, VkDeviceSize boff, VkBuffer cb_buf, VkDeviceSize coff, uint32_t mdc, uint32_t st) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    cb->reads_host_mem = 1; cb->has_draw = 1;
    uvk_cmd_hdr_t h = { UVK_CMD_DRAW_INDEXED_INDIRECT_COUNT, 32U };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)b);
    uvk_wr_u32(&cb->stream, (uint32_t)(uintptr_t)cb_buf);
    uvk_wr_u32(&cb->stream, mdc);
    uvk_wr_u32(&cb->stream, st);
    uvk_wr_u64(&cb->stream, boff);
    uvk_wr_u64(&cb->stream, coff);
}

static void uvk_pack_dynr_att(const VkRenderingAttachmentInfo *a, uvk_dynr_att_wire_t *w) {
    memset(w, 0, sizeof(*w));
    if (!a) return;
    w->iv_id          = (uint32_t)(uintptr_t)a->imageView;
    w->layout         = (uint32_t)a->imageLayout;
    w->resolve_mode   = (uint32_t)a->resolveMode;
    w->resolve_iv_id  = (uint32_t)(uintptr_t)a->resolveImageView;
    w->resolve_layout = (uint32_t)a->resolveImageLayout;
    w->load_op        = (uint32_t)a->loadOp;
    w->store_op       = (uint32_t)a->storeOp;
    w->clear_val      = a->clearValue;
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdBeginRendering(
    VkCommandBuffer c, const VkRenderingInfo *pRenderingInfo) {
    uvk_cmd_buf_t *cb = (uvk_cmd_buf_t *)c;
    if (!cb || !pRenderingInfo) return;
    cb->has_img_op = 1;
    uint32_t ccnt = pRenderingInfo->colorAttachmentCount > 8 ? 8 : pRenderingInfo->colorAttachmentCount;
    uint32_t has_d = (pRenderingInfo->pDepthAttachment && pRenderingInfo->pDepthAttachment->imageView) ? 1U : 0U;
    uint32_t has_s = (pRenderingInfo->pStencilAttachment && pRenderingInfo->pStencilAttachment->imageView) ? 1U : 0U;
    uint32_t natt = ccnt + has_d + has_s;
    uint32_t len = 40U + natt * (uint32_t)sizeof(uvk_dynr_att_wire_t);
    uvk_cmd_hdr_t h = { UVK_CMD_BEGIN_RENDERING, len };
    uvk_wr_bytes(&cb->stream, &h, sizeof(h));
    uvk_wr_u32(&cb->stream, pRenderingInfo->flags);
    uvk_wr_bytes(&cb->stream, &pRenderingInfo->renderArea, sizeof(VkRect2D));
    uvk_wr_u32(&cb->stream, pRenderingInfo->layerCount);
    uvk_wr_u32(&cb->stream, pRenderingInfo->viewMask);
    uvk_wr_u32(&cb->stream, ccnt);
    uvk_wr_u32(&cb->stream, has_d);
    uvk_wr_u32(&cb->stream, has_s);
    for (uint32_t i = 0; i < ccnt; i++) {
        uvk_dynr_att_wire_t w;
        uvk_pack_dynr_att(pRenderingInfo->pColorAttachments ? &pRenderingInfo->pColorAttachments[i] : NULL, &w);
        uvk_wr_bytes(&cb->stream, &w, sizeof(w));
    }
    if (has_d) {
        uvk_dynr_att_wire_t w;
        uvk_pack_dynr_att(pRenderingInfo->pDepthAttachment, &w);
        uvk_wr_bytes(&cb->stream, &w, sizeof(w));
    }
    if (has_s) {
        uvk_dynr_att_wire_t w;
        uvk_pack_dynr_att(pRenderingInfo->pStencilAttachment, &w);
        uvk_wr_bytes(&cb->stream, &w, sizeof(w));
    }
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdEndRendering(VkCommandBuffer c) {
    uvk_cmd_emit((uvk_cmd_buf_t *)c, UVK_CMD_END_RENDERING, NULL, 0);
}

/* VK_KHR_synchronization2 -> lossless Vulkan 1.1 lowering */
static VkPipelineStageFlags uvk_sync2_stage(VkPipelineStageFlags2 s2, int is_src) {
    VkPipelineStageFlags out = (VkPipelineStageFlags)(s2 & 0x0001FFFFULL);
    if (s2 & (VK_PIPELINE_STAGE_2_COPY_BIT | VK_PIPELINE_STAGE_2_RESOLVE_BIT |
              VK_PIPELINE_STAGE_2_BLIT_BIT | VK_PIPELINE_STAGE_2_CLEAR_BIT |
              VK_PIPELINE_STAGE_2_ALL_TRANSFER_BIT)) {
        out |= VK_PIPELINE_STAGE_TRANSFER_BIT;
    }
    if (s2 & (VK_PIPELINE_STAGE_2_INDEX_INPUT_BIT | VK_PIPELINE_STAGE_2_VERTEX_ATTRIBUTE_INPUT_BIT)) {
        out |= VK_PIPELINE_STAGE_VERTEX_INPUT_BIT;
    }
    if (s2 & VK_PIPELINE_STAGE_2_PRE_RASTERIZATION_SHADERS_BIT) {
        out |= VK_PIPELINE_STAGE_VERTEX_SHADER_BIT;
    }
    if (out == 0) {
        out = is_src ? VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT : VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT;
    }
    return out;
}

static VkAccessFlags uvk_sync2_access(VkAccessFlags2 a2) {
    VkAccessFlags out = (VkAccessFlags)(a2 & 0x0001FFFFULL);
    if (a2 & (VK_ACCESS_2_SHADER_SAMPLED_READ_BIT | VK_ACCESS_2_SHADER_STORAGE_READ_BIT)) {
        out |= VK_ACCESS_SHADER_READ_BIT;
    }
    if (a2 & VK_ACCESS_2_SHADER_STORAGE_WRITE_BIT) {
        out |= VK_ACCESS_SHADER_WRITE_BIT;
    }
    return out;
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdPipelineBarrier2(
    VkCommandBuffer c, const VkDependencyInfo *pDep) {
    if (!pDep) return;
    VkPipelineStageFlags src_sm = 0, dst_sm = 0;
    uint32_t mc = pDep->memoryBarrierCount, bc = pDep->bufferMemoryBarrierCount, ic = pDep->imageMemoryBarrierCount;
    VkMemoryBarrier *mbs = mc ? (VkMemoryBarrier *)calloc(mc, sizeof(*mbs)) : NULL;
    VkBufferMemoryBarrier *bbs = bc ? (VkBufferMemoryBarrier *)calloc(bc, sizeof(*bbs)) : NULL;
    VkImageMemoryBarrier *ibs = ic ? (VkImageMemoryBarrier *)calloc(ic, sizeof(*ibs)) : NULL;
    for (uint32_t i = 0; i < mc && mbs; i++) {
        const VkMemoryBarrier2 *m = &pDep->pMemoryBarriers[i];
        src_sm |= uvk_sync2_stage(m->srcStageMask, 1);
        dst_sm |= uvk_sync2_stage(m->dstStageMask, 0);
        mbs[i].sType = VK_STRUCTURE_TYPE_MEMORY_BARRIER;
        mbs[i].srcAccessMask = uvk_sync2_access(m->srcAccessMask);
        mbs[i].dstAccessMask = uvk_sync2_access(m->dstAccessMask);
    }
    for (uint32_t i = 0; i < bc && bbs; i++) {
        const VkBufferMemoryBarrier2 *b = &pDep->pBufferMemoryBarriers[i];
        src_sm |= uvk_sync2_stage(b->srcStageMask, 1);
        dst_sm |= uvk_sync2_stage(b->dstStageMask, 0);
        bbs[i].sType = VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER;
        bbs[i].srcAccessMask = uvk_sync2_access(b->srcAccessMask);
        bbs[i].dstAccessMask = uvk_sync2_access(b->dstAccessMask);
        bbs[i].srcQueueFamilyIndex = b->srcQueueFamilyIndex;
        bbs[i].dstQueueFamilyIndex = b->dstQueueFamilyIndex;
        bbs[i].buffer = b->buffer;
        bbs[i].offset = b->offset;
        bbs[i].size = b->size;
    }
    for (uint32_t i = 0; i < ic && ibs; i++) {
        const VkImageMemoryBarrier2 *im = &pDep->pImageMemoryBarriers[i];
        src_sm |= uvk_sync2_stage(im->srcStageMask, 1);
        dst_sm |= uvk_sync2_stage(im->dstStageMask, 0);
        ibs[i].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
        ibs[i].srcAccessMask = uvk_sync2_access(im->srcAccessMask);
        ibs[i].dstAccessMask = uvk_sync2_access(im->dstAccessMask);
        ibs[i].oldLayout = im->oldLayout;
        ibs[i].newLayout = im->newLayout;
        ibs[i].srcQueueFamilyIndex = im->srcQueueFamilyIndex;
        ibs[i].dstQueueFamilyIndex = im->dstQueueFamilyIndex;
        ibs[i].image = im->image;
        ibs[i].subresourceRange = im->subresourceRange;
    }
    if (src_sm == 0) src_sm = VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT;
    if (dst_sm == 0) dst_sm = VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT;
    uvk_CmdPipelineBarrier(c, src_sm, dst_sm, pDep->dependencyFlags, mc, mbs, bc, bbs, ic, ibs);
    free(mbs); free(bbs); free(ibs);
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdSetEvent2(
    VkCommandBuffer c, VkEvent ev, const VkDependencyInfo *pDep) {
    VkPipelineStageFlags sm = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
    if (pDep) {
        VkPipelineStageFlags acc = 0;
        for (uint32_t i = 0; i < pDep->memoryBarrierCount; i++) acc |= uvk_sync2_stage(pDep->pMemoryBarriers[i].srcStageMask, 1);
        for (uint32_t i = 0; i < pDep->bufferMemoryBarrierCount; i++) acc |= uvk_sync2_stage(pDep->pBufferMemoryBarriers[i].srcStageMask, 1);
        for (uint32_t i = 0; i < pDep->imageMemoryBarrierCount; i++) acc |= uvk_sync2_stage(pDep->pImageMemoryBarriers[i].srcStageMask, 1);
        if (acc) sm = acc;
    }
    uvk_CmdSetEvent(c, ev, sm);
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdResetEvent2(
    VkCommandBuffer c, VkEvent ev, VkPipelineStageFlags2 stageMask) {
    uvk_CmdResetEvent(c, ev, uvk_sync2_stage(stageMask, 1));
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdWaitEvents2(
    VkCommandBuffer c, uint32_t evCnt, const VkEvent *pEvents, const VkDependencyInfo *pDeps) {
    if (!evCnt || !pEvents || !pDeps) return;
    /* Lower each event's dependency into a WaitEvents / PipelineBarrier pair */
    VkPipelineStageFlags src_sm = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
    VkPipelineStageFlags dst_sm = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
    uvk_CmdWaitEvents(c, evCnt, pEvents, src_sm, dst_sm, 0, NULL, 0, NULL, 0, NULL);
    for (uint32_t i = 0; i < evCnt; i++) uvk_CmdPipelineBarrier2(c, &pDeps[i]);
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdWriteTimestamp2(
    VkCommandBuffer c, VkPipelineStageFlags2 stage, VkQueryPool qp, uint32_t q) {
    VkPipelineStageFlagBits s1 = (VkPipelineStageFlagBits)uvk_sync2_stage(stage, 1);
    uvk_CmdWriteTimestamp(c, s1, qp, q);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_QueueSubmit2(
    VkQueue queue, uint32_t submitCount, const VkSubmitInfo2 *pSubmits, VkFence fence) {
    if (submitCount == 0) return uvk_QueueSubmit(queue, 0, NULL, fence);
    VkSubmitInfo *sis = (VkSubmitInfo *)calloc(submitCount, sizeof(*sis));
    VkTimelineSemaphoreSubmitInfo *tls = (VkTimelineSemaphoreSubmitInfo *)calloc(submitCount, sizeof(*tls));
    VkSemaphore **wsems = (VkSemaphore **)calloc(submitCount, sizeof(*wsems));
    VkPipelineStageFlags **wstages = (VkPipelineStageFlags **)calloc(submitCount, sizeof(*wstages));
    uint64_t **wvals = (uint64_t **)calloc(submitCount, sizeof(*wvals));
    VkCommandBuffer **cbs = (VkCommandBuffer **)calloc(submitCount, sizeof(*cbs));
    VkSemaphore **ssems = (VkSemaphore **)calloc(submitCount, sizeof(*ssems));
    uint64_t **svals = (uint64_t **)calloc(submitCount, sizeof(*svals));
    if (!sis || !tls || !wsems || !wstages || !wvals || !cbs || !ssems || !svals) {
        free(sis); free(tls); free(wsems); free(wstages); free(wvals); free(cbs); free(ssems); free(svals);
        return VK_ERROR_OUT_OF_HOST_MEMORY;
    }
    for (uint32_t i = 0; i < submitCount; i++) {
        const VkSubmitInfo2 *s2 = &pSubmits[i];
        sis[i].sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
        int any_tl = 0;
        if (s2->waitSemaphoreInfoCount > 0) {
            uint32_t n = s2->waitSemaphoreInfoCount;
            wsems[i] = (VkSemaphore *)calloc(n, sizeof(VkSemaphore));
            wstages[i] = (VkPipelineStageFlags *)calloc(n, sizeof(VkPipelineStageFlags));
            wvals[i] = (uint64_t *)calloc(n, sizeof(uint64_t));
            for (uint32_t j = 0; j < n; j++) {
                wsems[i][j] = s2->pWaitSemaphoreInfos[j].semaphore;
                wstages[i][j] = uvk_sync2_stage(s2->pWaitSemaphoreInfos[j].stageMask, 0);
                wvals[i][j] = s2->pWaitSemaphoreInfos[j].value;
                if (wvals[i][j] != 0) any_tl = 1;
            }
            sis[i].waitSemaphoreCount = n;
            sis[i].pWaitSemaphores = wsems[i];
            sis[i].pWaitDstStageMask = wstages[i];
        }
        if (s2->commandBufferInfoCount > 0) {
            uint32_t n = s2->commandBufferInfoCount;
            cbs[i] = (VkCommandBuffer *)calloc(n, sizeof(VkCommandBuffer));
            for (uint32_t j = 0; j < n; j++) cbs[i][j] = s2->pCommandBufferInfos[j].commandBuffer;
            sis[i].commandBufferCount = n;
            sis[i].pCommandBuffers = cbs[i];
        }
        if (s2->signalSemaphoreInfoCount > 0) {
            uint32_t n = s2->signalSemaphoreInfoCount;
            ssems[i] = (VkSemaphore *)calloc(n, sizeof(VkSemaphore));
            svals[i] = (uint64_t *)calloc(n, sizeof(uint64_t));
            for (uint32_t j = 0; j < n; j++) {
                ssems[i][j] = s2->pSignalSemaphoreInfos[j].semaphore;
                svals[i][j] = s2->pSignalSemaphoreInfos[j].value;
                if (svals[i][j] != 0) any_tl = 1;
            }
            sis[i].signalSemaphoreCount = n;
            sis[i].pSignalSemaphores = ssems[i];
        }
        if (any_tl) {
            tls[i].sType = VK_STRUCTURE_TYPE_TIMELINE_SEMAPHORE_SUBMIT_INFO;
            tls[i].waitSemaphoreValueCount = sis[i].waitSemaphoreCount;
            tls[i].pWaitSemaphoreValues = wvals[i];
            tls[i].signalSemaphoreValueCount = sis[i].signalSemaphoreCount;
            tls[i].pSignalSemaphoreValues = svals[i];
            sis[i].pNext = &tls[i];
        }
    }
    VkResult vr = uvk_QueueSubmit(queue, submitCount, sis, fence);
    for (uint32_t i = 0; i < submitCount; i++) {
        free(wsems[i]); free(wstages[i]); free(wvals[i]);
        free(cbs[i]); free(ssems[i]); free(svals[i]);
    }
    free(sis); free(tls); free(wsems); free(wstages); free(wvals); free(cbs); free(ssems); free(svals);
    return vr;
}

/* VK_KHR_copy_commands2 -> lossless Vulkan 1.1 lowering */
static VKAPI_ATTR void VKAPI_CALL uvk_CmdCopyBuffer2(VkCommandBuffer c, const VkCopyBufferInfo2 *info) {
    if (!info || !info->regionCount) return;
    VkBufferCopy *rs = (VkBufferCopy *)malloc((size_t)info->regionCount * sizeof(*rs));
    if (!rs) return;
    for (uint32_t i = 0; i < info->regionCount; i++) {
        rs[i].srcOffset = info->pRegions[i].srcOffset;
        rs[i].dstOffset = info->pRegions[i].dstOffset;
        rs[i].size      = info->pRegions[i].size;
    }
    uvk_CmdCopyBuffer(c, info->srcBuffer, info->dstBuffer, info->regionCount, rs);
    free(rs);
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdCopyImage2(VkCommandBuffer c, const VkCopyImageInfo2 *info) {
    if (!info || !info->regionCount) return;
    VkImageCopy *rs = (VkImageCopy *)malloc((size_t)info->regionCount * sizeof(*rs));
    if (!rs) return;
    for (uint32_t i = 0; i < info->regionCount; i++) {
        rs[i].srcSubresource = info->pRegions[i].srcSubresource;
        rs[i].srcOffset      = info->pRegions[i].srcOffset;
        rs[i].dstSubresource = info->pRegions[i].dstSubresource;
        rs[i].dstOffset      = info->pRegions[i].dstOffset;
        rs[i].extent         = info->pRegions[i].extent;
    }
    uvk_CmdCopyImage(c, info->srcImage, info->srcImageLayout, info->dstImage, info->dstImageLayout, info->regionCount, rs);
    free(rs);
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdCopyBufferToImage2(VkCommandBuffer c, const VkCopyBufferToImageInfo2 *info) {
    if (!info || !info->regionCount) return;
    VkBufferImageCopy *rs = (VkBufferImageCopy *)malloc((size_t)info->regionCount * sizeof(*rs));
    if (!rs) return;
    for (uint32_t i = 0; i < info->regionCount; i++) {
        rs[i].bufferOffset      = info->pRegions[i].bufferOffset;
        rs[i].bufferRowLength   = info->pRegions[i].bufferRowLength;
        rs[i].bufferImageHeight = info->pRegions[i].bufferImageHeight;
        rs[i].imageSubresource  = info->pRegions[i].imageSubresource;
        rs[i].imageOffset       = info->pRegions[i].imageOffset;
        rs[i].imageExtent       = info->pRegions[i].imageExtent;
    }
    uvk_CmdCopyBufferToImage(c, info->srcBuffer, info->dstImage, info->dstImageLayout, info->regionCount, rs);
    free(rs);
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdCopyImageToBuffer2(VkCommandBuffer c, const VkCopyImageToBufferInfo2 *info) {
    if (!info || !info->regionCount) return;
    VkBufferImageCopy *rs = (VkBufferImageCopy *)malloc((size_t)info->regionCount * sizeof(*rs));
    if (!rs) return;
    for (uint32_t i = 0; i < info->regionCount; i++) {
        rs[i].bufferOffset      = info->pRegions[i].bufferOffset;
        rs[i].bufferRowLength   = info->pRegions[i].bufferRowLength;
        rs[i].bufferImageHeight = info->pRegions[i].bufferImageHeight;
        rs[i].imageSubresource  = info->pRegions[i].imageSubresource;
        rs[i].imageOffset       = info->pRegions[i].imageOffset;
        rs[i].imageExtent       = info->pRegions[i].imageExtent;
    }
    uvk_CmdCopyImageToBuffer(c, info->srcImage, info->srcImageLayout, info->dstBuffer, info->regionCount, rs);
    free(rs);
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdBlitImage2(VkCommandBuffer c, const VkBlitImageInfo2 *info) {
    if (!info || !info->regionCount) return;
    VkImageBlit *rs = (VkImageBlit *)malloc((size_t)info->regionCount * sizeof(*rs));
    if (!rs) return;
    for (uint32_t i = 0; i < info->regionCount; i++) {
        rs[i].srcSubresource = info->pRegions[i].srcSubresource;
        rs[i].srcOffsets[0]  = info->pRegions[i].srcOffsets[0];
        rs[i].srcOffsets[1]  = info->pRegions[i].srcOffsets[1];
        rs[i].dstSubresource = info->pRegions[i].dstSubresource;
        rs[i].dstOffsets[0]  = info->pRegions[i].dstOffsets[0];
        rs[i].dstOffsets[1]  = info->pRegions[i].dstOffsets[1];
    }
    uvk_CmdBlitImage(c, info->srcImage, info->srcImageLayout, info->dstImage, info->dstImageLayout,
                     info->regionCount, rs, info->filter);
    free(rs);
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdResolveImage2(VkCommandBuffer c, const VkResolveImageInfo2 *info) {
    if (!info || !info->regionCount) return;
    VkImageResolve *rs = (VkImageResolve *)malloc((size_t)info->regionCount * sizeof(*rs));
    if (!rs) return;
    for (uint32_t i = 0; i < info->regionCount; i++) {
        rs[i].srcSubresource = info->pRegions[i].srcSubresource;
        rs[i].srcOffset      = info->pRegions[i].srcOffset;
        rs[i].dstSubresource = info->pRegions[i].dstSubresource;
        rs[i].dstOffset      = info->pRegions[i].dstOffset;
        rs[i].extent         = info->pRegions[i].extent;
    }
    uvk_CmdResolveImage(c, info->srcImage, info->srcImageLayout, info->dstImage, info->dstImageLayout,
                        info->regionCount, rs);
    free(rs);
}

/* VK_KHR_maintenance4 */
static VKAPI_ATTR void VKAPI_CALL uvk_GetDeviceBufferMemoryRequirements(
    VkDevice dev, const VkDeviceBufferMemoryRequirements *pInfo, VkMemoryRequirements2 *pReqs) {
    if (!pInfo || !pInfo->pCreateInfo || !pReqs) return;
    VkBuffer tmp = VK_NULL_HANDLE;
    if (uvk_CreateBuffer(dev, pInfo->pCreateInfo, NULL, &tmp) == VK_SUCCESS && tmp) {
        VkBufferMemoryRequirementsInfo2 bi = { VK_STRUCTURE_TYPE_BUFFER_MEMORY_REQUIREMENTS_INFO_2, NULL, tmp };
        uvk_GetBufferMemoryRequirements2(dev, &bi, pReqs);
        uvk_DestroyBuffer(dev, tmp, NULL);
    }
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetDeviceImageMemoryRequirements(
    VkDevice dev, const VkDeviceImageMemoryRequirements *pInfo, VkMemoryRequirements2 *pReqs) {
    if (!pInfo || !pInfo->pCreateInfo || !pReqs) return;
    VkImage tmp = VK_NULL_HANDLE;
    if (uvk_CreateImage(dev, pInfo->pCreateInfo, NULL, &tmp) == VK_SUCCESS && tmp) {
        VkImageMemoryRequirementsInfo2 ii = { VK_STRUCTURE_TYPE_IMAGE_MEMORY_REQUIREMENTS_INFO_2, NULL, tmp };
        uvk_GetImageMemoryRequirements2(dev, &ii, pReqs);
        uvk_DestroyImage(dev, tmp, NULL);
    }
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetDeviceImageSparseMemoryRequirements(
    VkDevice dev, const VkDeviceImageMemoryRequirements *pInfo,
    uint32_t *pCnt, VkSparseImageMemoryRequirements2 *pReqs) {
    (void)dev; (void)pInfo; (void)pReqs;
    if (pCnt) *pCnt = 0;
}

/* VK_KHR_maintenance5 (required by Mesa 26+ Zink; clean-room Vulkan 1.1+ shim) */
static VKAPI_ATTR void VKAPI_CALL uvk_CmdBindVertexBuffers2(
    VkCommandBuffer c, uint32_t first, uint32_t cnt,
    const VkBuffer *bs, const VkDeviceSize *offs,
    const VkDeviceSize *sizes, const VkDeviceSize *strides) {
    (void)sizes; (void)strides;
    uvk_CmdBindVertexBuffers(c, first, cnt, bs, offs);
}

static VKAPI_ATTR void VKAPI_CALL uvk_CmdBindIndexBuffer2(
    VkCommandBuffer c, VkBuffer b, VkDeviceSize off, VkDeviceSize sz, VkIndexType it) {
    (void)sz;
    if (it == VK_INDEX_TYPE_NONE_KHR || b == VK_NULL_HANDLE) return;
    uvk_CmdBindIndexBuffer(c, b, off, it);
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetRenderingAreaGranularity(
    VkDevice dev, const VkRenderingAreaInfoKHR *pInfo, VkExtent2D *pGran) {
    (void)dev; (void)pInfo;
    if (pGran) { pGran->width = 1; pGran->height = 1; }
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetImageSubresourceLayout2(
    VkDevice dev, VkImage image, const VkImageSubresource2KHR *pSub, VkSubresourceLayout2KHR *pLay) {
    if (!pSub || !pLay) return;
    uvk_GetImageSubresourceLayout(dev, image, &pSub->imageSubresource, &pLay->subresourceLayout);
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetDeviceImageSubresourceLayout(
    VkDevice dev, const VkDeviceImageSubresourceInfoKHR *pInfo, VkSubresourceLayout2KHR *pLay) {
    if (!pInfo || !pInfo->pCreateInfo || !pInfo->pSubresource || !pLay) return;
    VkImage tmp = VK_NULL_HANDLE;
    if (uvk_CreateImage(dev, pInfo->pCreateInfo, NULL, &tmp) == VK_SUCCESS && tmp) {
        uvk_GetImageSubresourceLayout(dev, tmp, &pInfo->pSubresource->imageSubresource, &pLay->subresourceLayout);
        uvk_DestroyImage(dev, tmp, NULL);
    }
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetImageSparseMemoryRequirements(
    VkDevice dev, VkImage im, uint32_t *pCnt, VkSparseImageMemoryRequirements *pReqs) {
    (void)dev; (void)im; (void)pReqs;
    if (pCnt) *pCnt = 0;
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetImageSparseMemoryRequirements2(
    VkDevice dev, const VkImageSparseMemoryRequirementsInfo2 *pInfo,
    uint32_t *pCnt, VkSparseImageMemoryRequirements2 *pReqs) {
    (void)dev; (void)pInfo; (void)pReqs;
    if (pCnt) *pCnt = 0;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_QueueBindSparse(
    VkQueue queue, uint32_t bindInfoCount, const VkBindSparseInfo *pBindInfo, VkFence fence) {
    (void)queue; (void)pBindInfo;
    if (bindInfoCount > 0) return VK_ERROR_FEATURE_NOT_PRESENT;
    if (fence != VK_NULL_HANDLE) {
        /* Empty bind with a fence: submit an empty batch so the fence signals cleanly. */
        return uvk_QueueSubmit(queue, 0, NULL, fence);
    }
    return VK_SUCCESS;
}

static VKAPI_ATTR void VKAPI_CALL uvk_GetDeviceGroupPeerMemoryFeatures(
    VkDevice dev, uint32_t heapIndex, uint32_t localDeviceIndex,
    uint32_t remoteDeviceIndex, VkPeerMemoryFeatureFlags *pPeerMemoryFeatures) {
    (void)dev; (void)heapIndex; (void)localDeviceIndex; (void)remoteDeviceIndex;
    if (pPeerMemoryFeatures) {
        *pPeerMemoryFeatures = VK_PEER_MEMORY_FEATURE_COPY_SRC_BIT |
                               VK_PEER_MEMORY_FEATURE_COPY_DST_BIT |
                               VK_PEER_MEMORY_FEATURE_GENERIC_SRC_BIT |
                               VK_PEER_MEMORY_FEATURE_GENERIC_DST_BIT;
    }
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateSamplerYcbcrConversion(
    VkDevice dev, const VkSamplerYcbcrConversionCreateInfo *pCreateInfo,
    const VkAllocationCallbacks *pAlloc, VkSamplerYcbcrConversion *pYcbcrConversion) {
    (void)dev; (void)pCreateInfo; (void)pAlloc; (void)pYcbcrConversion;
    return VK_ERROR_FEATURE_NOT_PRESENT;
}

static VKAPI_ATTR void VKAPI_CALL uvk_DestroySamplerYcbcrConversion(
    VkDevice dev, VkSamplerYcbcrConversion ycbcrConversion, const VkAllocationCallbacks *pAlloc) {
    (void)dev; (void)ycbcrConversion; (void)pAlloc;
}

/* ============================================================================
 * 6. WSI Surface & Swapchain (XCB, Xlib, Wayland, Headless)
 * ============================================================================ */

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateXcbSurfaceKHR(
    VkInstance instance, const uvk_xcb_surface_ci_t *ci, const VkAllocationCallbacks *a, VkSurfaceKHR *pSurface) {
    (void)instance; (void)a;
    if (!ci || !pSurface) return VK_ERROR_INITIALIZATION_FAILED;
    uvk_surface_t *s = (uvk_surface_t *)calloc(1, sizeof(*s));
    if (!s) return VK_ERROR_OUT_OF_HOST_MEMORY;
    s->base.platform = VK_ICD_WSI_PLATFORM_XCB;
    s->magic = UVK_SURF_MAGIC;
    s->kind = WSI_KIND_X11;
    s->wd = wsi_x11_open_display(EGL_PLATFORM_XCB_EXT, ci->connection, NULL, NULL);
    if (!s->wd) { free(s); return VK_ERROR_SURFACE_LOST_KHR; }
    s->ws = wsi_x11_create_surface(s->wd, (uintptr_t)ci->window, &s->width, &s->height);
    if (!s->ws) { wsi_x11_close_display(s->wd); free(s); return VK_ERROR_SURFACE_LOST_KHR; }
    *pSurface = (VkSurfaceKHR)(uintptr_t)s;
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateXlibSurfaceKHR(
    VkInstance instance, const uvk_xlib_surface_ci_t *ci, const VkAllocationCallbacks *a, VkSurfaceKHR *pSurface) {
    (void)instance; (void)a;
    if (!ci || !pSurface) return VK_ERROR_INITIALIZATION_FAILED;
    uvk_surface_t *s = (uvk_surface_t *)calloc(1, sizeof(*s));
    if (!s) return VK_ERROR_OUT_OF_HOST_MEMORY;
    s->base.platform = VK_ICD_WSI_PLATFORM_XLIB;
    s->magic = UVK_SURF_MAGIC;
    s->kind = WSI_KIND_X11;
    s->wd = wsi_x11_open_display(EGL_PLATFORM_X11_EXT, ci->dpy, NULL, NULL);
    if (!s->wd) { free(s); return VK_ERROR_SURFACE_LOST_KHR; }
    s->ws = wsi_x11_create_surface(s->wd, (uintptr_t)ci->window, &s->width, &s->height);
    if (!s->ws) { wsi_x11_close_display(s->wd); free(s); return VK_ERROR_SURFACE_LOST_KHR; }
    *pSurface = (VkSurfaceKHR)(uintptr_t)s;
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateWaylandSurfaceKHR(
    VkInstance instance, const uvk_wl_surface_ci_t *ci, const VkAllocationCallbacks *a, VkSurfaceKHR *pSurface) {
    (void)instance; (void)a;
    if (!ci || !pSurface) return VK_ERROR_INITIALIZATION_FAILED;
    uvk_surface_t *s = (uvk_surface_t *)calloc(1, sizeof(*s));
    if (!s) return VK_ERROR_OUT_OF_HOST_MEMORY;
    s->base.platform = VK_ICD_WSI_PLATFORM_WAYLAND;
    s->magic = UVK_SURF_MAGIC;
    s->kind = WSI_KIND_WAYLAND;
    s->wd = wsi_wl_open_display(ci->display);
    if (!s->wd) { free(s); return VK_ERROR_SURFACE_LOST_KHR; }
    s->wl_shim.version = 3;
    s->wl_shim.width = 500;
    s->wl_shim.height = 500;
    s->wl_shim.surface = ci->surface;
    s->ws = wsi_wl_create_surface(s->wd, (uintptr_t)&s->wl_shim, &s->width, &s->height);
    if (!s->ws) { wsi_wl_close_display(s->wd); free(s); return VK_ERROR_SURFACE_LOST_KHR; }
    *pSurface = (VkSurfaceKHR)(uintptr_t)s;
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateHeadlessSurfaceEXT(
    VkInstance instance, const uvk_headless_surface_ci_t *ci, const VkAllocationCallbacks *a, VkSurfaceKHR *pSurface) {
    (void)instance; (void)ci; (void)a;
    if (!pSurface) return VK_ERROR_INITIALIZATION_FAILED;
    uvk_surface_t *s = (uvk_surface_t *)calloc(1, sizeof(*s));
    if (!s) return VK_ERROR_OUT_OF_HOST_MEMORY;
    s->base.platform = VK_ICD_WSI_PLATFORM_HEADLESS;
    s->magic = UVK_SURF_MAGIC;
    s->kind = WSI_KIND_SURFACELESS;
    *pSurface = (VkSurfaceKHR)(uintptr_t)s;
    return VK_SUCCESS;
}

static VKAPI_ATTR void VKAPI_CALL uvk_DestroySurfaceKHR(
    VkInstance instance, VkSurfaceKHR surface, const VkAllocationCallbacks *a) {
    (void)instance; (void)a;
    uvk_surface_t *s = (uvk_surface_t *)(uintptr_t)surface;
    if (!s || s->magic != UVK_SURF_MAGIC) return;
    if (s->kind == WSI_KIND_X11) {
        if (s->ws) wsi_x11_destroy_surface(s->ws);
        if (s->wd) wsi_x11_close_display(s->wd);
    } else if (s->kind == WSI_KIND_WAYLAND) {
        if (s->ws) wsi_wl_destroy_surface(s->ws);
        if (s->wd) wsi_wl_close_display(s->wd);
    }
    s->magic = 0;
    free(s);
}

static VKAPI_ATTR VkBool32 VKAPI_CALL uvk_GetPhysicalDeviceXcbPresentationSupportKHR(
    VkPhysicalDevice pd, uint32_t qf, void *conn, uint32_t visual_id) {
    (void)pd; (void)qf; (void)conn; (void)visual_id;
    return VK_TRUE;
}
static VKAPI_ATTR VkBool32 VKAPI_CALL uvk_GetPhysicalDeviceXlibPresentationSupportKHR(
    VkPhysicalDevice pd, uint32_t qf, void *dpy, unsigned long visual_id) {
    (void)pd; (void)qf; (void)dpy; (void)visual_id;
    return VK_TRUE;
}
static VKAPI_ATTR VkBool32 VKAPI_CALL uvk_GetPhysicalDeviceWaylandPresentationSupportKHR(
    VkPhysicalDevice pd, uint32_t qf, void *dpy) {
    (void)pd; (void)qf; (void)dpy;
    return VK_TRUE;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetPhysicalDeviceSurfaceSupportKHR(
    VkPhysicalDevice pd, uint32_t qf, VkSurfaceKHR surface, VkBool32 *pSupported) {
    (void)pd; (void)qf; (void)surface;
    if (pSupported) *pSupported = VK_TRUE;
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetPhysicalDeviceSurfaceCapabilitiesKHR(
    VkPhysicalDevice pd, VkSurfaceKHR surface, VkSurfaceCapabilitiesKHR *caps) {
    (void)pd;
    if (!caps) return VK_ERROR_SURFACE_LOST_KHR;
    memset(caps, 0, sizeof(*caps));
    caps->minImageCount = 3;
    caps->maxImageCount = UGPU_VK_MAX_SWAP_IMAGES;
    caps->minImageExtent.width = 1;
    caps->minImageExtent.height = 1;
    caps->maxImageExtent.width = 8192;
    caps->maxImageExtent.height = 8192;
    caps->maxImageArrayLayers = 1;
    caps->supportedTransforms = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
    caps->currentTransform = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
    caps->supportedCompositeAlpha = VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR |
                                    VK_COMPOSITE_ALPHA_PRE_MULTIPLIED_BIT_KHR |
                                    VK_COMPOSITE_ALPHA_POST_MULTIPLIED_BIT_KHR |
                                    VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR;
    caps->supportedUsageFlags = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT |
                                VK_IMAGE_USAGE_TRANSFER_SRC_BIT |
                                VK_IMAGE_USAGE_TRANSFER_DST_BIT |
                                VK_IMAGE_USAGE_SAMPLED_BIT |
                                VK_IMAGE_USAGE_STORAGE_BIT |
                                VK_IMAGE_USAGE_INPUT_ATTACHMENT_BIT;

    uvk_surface_t *s = (uvk_surface_t *)(uintptr_t)surface;
    if (s && s->magic == UVK_SURF_MAGIC && s->kind == WSI_KIND_X11 && s->ws) {
        uint32_t w = s->width ? s->width : 256U, h = s->height ? s->height : 256U;
        if (wsi_x11_query_size(s->ws, &w, &h) == 0) { s->width = w; s->height = h; }
        caps->currentExtent.width = w;
        caps->currentExtent.height = h;
    } else {
        /* Wayland & Headless let app pick any swapchain extent */
        caps->currentExtent.width = 0xFFFFFFFFU;
        caps->currentExtent.height = 0xFFFFFFFFU;
    }
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetPhysicalDeviceSurfaceCapabilities2KHR(
    VkPhysicalDevice pd, const VkPhysicalDeviceSurfaceInfo2KHR *info, VkSurfaceCapabilities2KHR *caps) {
    if (!info || !caps) return VK_ERROR_SURFACE_LOST_KHR;
    return uvk_GetPhysicalDeviceSurfaceCapabilitiesKHR(pd, info->surface, &caps->surfaceCapabilities);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetPhysicalDeviceSurfaceFormatsKHR(
    VkPhysicalDevice pd, VkSurfaceKHR surface, uint32_t *pCount, VkSurfaceFormatKHR *pFmts) {
    (void)surface;
    static const VkFormat k_candidates[4] = {
        VK_FORMAT_B8G8R8A8_SRGB,
        VK_FORMAT_B8G8R8A8_UNORM,
        VK_FORMAT_R8G8B8A8_SRGB,
        VK_FORMAT_R8G8B8A8_UNORM,
    };
    VkSurfaceFormatKHR avail[4];
    uint32_t navail = 0;
    for (int i = 0; i < 4; i++) {
        VkFormatProperties fp = {0};
        uvk_GetPhysicalDeviceFormatProperties(pd, k_candidates[i], &fp);
        VkFormatFeatureFlags need = VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT | VK_FORMAT_FEATURE_TRANSFER_SRC_BIT;
        if ((fp.optimalTilingFeatures & need) == need) {
            avail[navail].format = k_candidates[i];
            avail[navail].colorSpace = VK_COLOR_SPACE_SRGB_NONLINEAR_KHR;
            navail++;
        }
    }
    if (navail == 0) {
        avail[0].format = VK_FORMAT_R8G8B8A8_UNORM;
        avail[0].colorSpace = VK_COLOR_SPACE_SRGB_NONLINEAR_KHR;
        navail = 1;
    }
    if (!pFmts) { *pCount = navail; return VK_SUCCESS; }
    uint32_t n = *pCount < navail ? *pCount : navail;
    memcpy(pFmts, avail, (size_t)n * sizeof(VkSurfaceFormatKHR));
    *pCount = n;
    return (n < navail) ? VK_INCOMPLETE : VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetPhysicalDeviceSurfaceFormats2KHR(
    VkPhysicalDevice pd, const VkPhysicalDeviceSurfaceInfo2KHR *info, uint32_t *pCount, VkSurfaceFormat2KHR *pFmts) {
    if (!info || !pCount) return VK_ERROR_SURFACE_LOST_KHR;
    if (!pFmts) return uvk_GetPhysicalDeviceSurfaceFormatsKHR(pd, info->surface, pCount, NULL);
    VkSurfaceFormatKHR tmp[4];
    uint32_t n = *pCount > 4 ? 4 : *pCount;
    VkResult vr = uvk_GetPhysicalDeviceSurfaceFormatsKHR(pd, info->surface, &n, tmp);
    for (uint32_t i = 0; i < n; i++) pFmts[i].surfaceFormat = tmp[i];
    *pCount = n;
    return vr;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetPhysicalDeviceSurfacePresentModesKHR(
    VkPhysicalDevice pd, VkSurfaceKHR surface, uint32_t *pCount, VkPresentModeKHR *pModes) {
    (void)pd; (void)surface;
    static const VkPresentModeKHR k_modes[2] = {
        VK_PRESENT_MODE_FIFO_KHR,
        VK_PRESENT_MODE_IMMEDIATE_KHR,
    };
    if (!pModes) { *pCount = 2; return VK_SUCCESS; }
    uint32_t n = *pCount < 2 ? *pCount : 2;
    memcpy(pModes, k_modes, (size_t)n * sizeof(VkPresentModeKHR));
    *pCount = n;
    return (n < 2) ? VK_INCOMPLETE : VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_CreateSwapchainKHR(
    VkDevice dev, const VkSwapchainCreateInfoKHR *ci, const VkAllocationCallbacks *a, VkSwapchainKHR *out) {
    (void)a;
    uvk_device_t *d = (uvk_device_t *)dev;
    if (!d || !ci || !out) return VK_ERROR_INITIALIZATION_FAILED;
    uvk_surface_t *s = (uvk_surface_t *)(uintptr_t)ci->surface;

    /* Flush any pending presents on oldSwapchain before detaching slots */
    if (ci->oldSwapchain != VK_NULL_HANDLE) {
        uvk_swapchain_t *old = (uvk_swapchain_t *)(uintptr_t)ci->oldSwapchain;
        if (old && old->surf && old->surf->magic == UVK_SURF_MAGIC && old->surf->kind == WSI_KIND_X11 && old->surf->ws) {
            wsi_x11_flush_sync(old->surf->ws);
        }
        uvk_dev_drain_cmd_ring(d);
        if (old) old->owns_slots = 0;
    }

    uint32_t cnt = ci->minImageCount;
    if (cnt < 2) cnt = 2;
    if (cnt > UGPU_VK_MAX_SWAP_IMAGES) cnt = UGPU_VK_MAX_SWAP_IMAGES;

    uvk_create_swapchain_req_t req = {
        d->host_id,
        ci->imageExtent.width ? ci->imageExtent.width : 1U,
        ci->imageExtent.height ? ci->imageExtent.height : 1U,
        (uint32_t)ci->imageFormat,
        cnt,
        ci->imageUsage,
        (uint32_t)ci->imageSharingMode,
        ci->flags
    };
    uvk_wr_t sc_wr; uvk_wr_init(&sc_wr, sizeof(req) + 64);
    uvk_wr_bytes(&sc_wr, &req, sizeof(req));
    const VkImageFormatListCreateInfo *sc_fl = NULL;
    for (const VkBaseInStructure *pn = (const VkBaseInStructure *)ci->pNext; pn; pn = pn->pNext) {
        if (pn->sType == VK_STRUCTURE_TYPE_IMAGE_FORMAT_LIST_CREATE_INFO) {
            sc_fl = (const VkImageFormatListCreateInfo *)pn;
            break;
        }
    }
    if (sc_fl && sc_fl->viewFormatCount > 0 && sc_fl->pViewFormats) {
        uint32_t fc = sc_fl->viewFormatCount > 16 ? 16 : sc_fl->viewFormatCount;
        uvk_wr_u32(&sc_wr, fc);
        uvk_wr_bytes(&sc_wr, sc_fl->pViewFormats, (size_t)fc * sizeof(VkFormat));
    } else {
        uvk_wr_u32(&sc_wr, 0);
    }

    const void *rep_p = NULL;
    uint32_t rlen = 0;
    int fds[UGPU_VK_MAX_SWAP_IMAGES * 2];
    int nfds = 0;
    for (uint32_t i = 0; i < UGPU_VK_MAX_SWAP_IMAGES * 2; i++) fds[i] = -1;

    int sc_rc = uvk_rpc(UGPU_OP_VK_CREATE_SWAPCHAIN, sc_wr.buf, (uint32_t)sc_wr.len, &rep_p, &rlen,
                        fds, UGPU_VK_MAX_SWAP_IMAGES * 2, &nfds);
    uvk_wr_free(&sc_wr);
    if (sc_rc != 0 || rlen < sizeof(uvk_create_swapchain_rep_t)) {
        for (int i = 0; i < nfds; i++) if (fds[i] >= 0) close(fds[i]);
        return VK_ERROR_OUT_OF_DEVICE_MEMORY;
    }

    uvk_create_swapchain_rep_t rep;
    memcpy(&rep, rep_p, sizeof(rep));
    if (rep.vk_res != VK_SUCCESS || (uint32_t)nfds < rep.image_count) {
        for (int i = 0; i < nfds; i++) if (fds[i] >= 0) close(fds[i]);
        return rep.vk_res != VK_SUCCESS ? (VkResult)rep.vk_res : VK_ERROR_OUT_OF_DEVICE_MEMORY;
    }

    uvk_swapchain_t *sc = (uvk_swapchain_t *)calloc(1, sizeof(*sc));
    if (!sc) {
        for (int i = 0; i < nfds; i++) if (fds[i] >= 0) close(fds[i]);
        uvk_dev_destroy_obj_sync(d, UGPU_OP_VK_DESTROY_SWAPCHAIN, rep.swapchain_id);
        return VK_ERROR_OUT_OF_HOST_MEMORY;
    }
    sc->dev = d;
    sc->surf = (s && s->magic == UVK_SURF_MAGIC) ? s : NULL;
    sc->host_id = rep.swapchain_id;
    sc->width = req.width;
    sc->height = req.height;
    sc->format = ci->imageFormat;
    sc->image_count = rep.image_count;
    sc->owns_slots = 1;
    for (uint32_t i = 0; i < rep.image_count; i++) sc->image_ids[i] = rep.image_ids[i];

    int has_efds = ((uint32_t)nfds >= rep.image_count * 2U);
    sc->has_ready_efds = has_efds;
    wsi_slot_t slots[UGPU_VK_MAX_SWAP_IMAGES];
    memset(slots, 0, sizeof(slots));
    for (uint32_t i = 0; i < UGPU_VK_MAX_SWAP_IMAGES; i++) {
        slots[i].fd = -1;
        slots[i].ready_efd = -1;
    }
    for (uint32_t i = 0; i < rep.image_count; i++) {
        slots[i].fd = fds[i];
        slots[i].ready_efd = has_efds ? fds[rep.image_count + i] : -1;
        slots[i].stride = rep.stride;
        slots[i].buf_size = rep.buf_size;
        slots[i].backing_type = UGPU_BACKING_MEMFD;
    }
    uint32_t used_fds = has_efds ? (rep.image_count * 2U) : rep.image_count;
    for (int i = (int)used_fds; i < nfds; i++) {
        if (fds[i] >= 0) close(fds[i]);
    }

    if (sc->surf && sc->surf->kind == WSI_KIND_X11 && sc->surf->ws) {
        wsi_x11_set_slots(sc->surf->ws, sc->width, sc->height, slots, rep.image_count);
        pthread_mutex_lock(&d->cmd_ring_mtx);
        if (uvk_dev_ensure_cmd_ring_locked(d) == 0) {
            wsi_x11_set_peer_fd(sc->surf->ws, d->cmd_ring.sock_fd);
        }
        pthread_mutex_unlock(&d->cmd_ring_mtx);
    } else if (sc->surf && sc->surf->kind == WSI_KIND_WAYLAND && sc->surf->ws) {
        sc->surf->wl_shim.width = (int)sc->width;
        sc->surf->wl_shim.height = (int)sc->height;
        wsi_wl_set_slots(sc->surf->ws, sc->width, sc->height, slots, rep.image_count);
    } else {
        for (uint32_t i = 0; i < used_fds; i++) {
            if (fds[i] >= 0) close(fds[i]);
        }
    }

    *out = (VkSwapchainKHR)(uintptr_t)sc;
    return VK_SUCCESS;
}

static VKAPI_ATTR void VKAPI_CALL uvk_DestroySwapchainKHR(
    VkDevice dev, VkSwapchainKHR swapchain, const VkAllocationCallbacks *a) {
    (void)a;
    uvk_device_t *d = (uvk_device_t *)dev;
    uvk_swapchain_t *sc = (uvk_swapchain_t *)(uintptr_t)swapchain;
    if (!d || !sc) return;
    if (sc->owns_slots && sc->surf && sc->surf->magic == UVK_SURF_MAGIC &&
        sc->surf->kind == WSI_KIND_X11 && sc->surf->ws) {
        pthread_mutex_lock(&d->cmd_ring_mtx);
        int dead = (!d->cmd_ring_connected || ugpu_ring_check_peer_dead(&d->cmd_ring));
        pthread_mutex_unlock(&d->cmd_ring_mtx);
        if (dead) wsi_x11_mark_peer_dead(sc->surf->ws);
        wsi_x11_flush_sync(sc->surf->ws);
        wsi_x11_set_peer_fd(sc->surf->ws, -1);
    }
    uvk_dev_destroy_obj_sync(d, UGPU_OP_VK_DESTROY_SWAPCHAIN, sc->host_id);
    free(sc);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetSwapchainImagesKHR(
    VkDevice dev, VkSwapchainKHR swapchain, uint32_t *pCount, VkImage *pImages) {
    (void)dev;
    uvk_swapchain_t *sc = (uvk_swapchain_t *)(uintptr_t)swapchain;
    if (!sc || !pCount) return VK_ERROR_OUT_OF_DATE_KHR;
    if (!pImages) { *pCount = sc->image_count; return VK_SUCCESS; }
    uint32_t n = *pCount < sc->image_count ? *pCount : sc->image_count;
    for (uint32_t i = 0; i < n; i++) pImages[i] = (VkImage)(uintptr_t)sc->image_ids[i];
    *pCount = n;
    return (n < sc->image_count) ? VK_INCOMPLETE : VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_AcquireNextImageKHR(
    VkDevice dev, VkSwapchainKHR swapchain, uint64_t timeout,
    VkSemaphore semaphore, VkFence fence, uint32_t *pImageIndex) {
    (void)timeout;
    uvk_device_t *d = (uvk_device_t *)dev;
    uvk_swapchain_t *sc = (uvk_swapchain_t *)(uintptr_t)swapchain;
    if (!d || !sc || !pImageIndex) return VK_ERROR_OUT_OF_DATE_KHR;

    uint32_t idx = sc->next_acquire % sc->image_count;
    if (sc->surf && sc->surf->magic == UVK_SURF_MAGIC && sc->surf->kind == WSI_KIND_X11 && sc->surf->ws) {
        if (wsi_x11_is_peer_dead(sc->surf->ws)) {
            return VK_ERROR_DEVICE_LOST;
        }
        uint32_t cw = 0, ch = 0;
        if (wsi_x11_poll_resize(sc->surf->ws, &cw, &ch) == 0 &&
            (cw != sc->width || ch != sc->height)) {
            return VK_ERROR_OUT_OF_DATE_KHR;
        }
        wsi_x11_wait_slot(sc->surf->ws, idx);
        if (wsi_x11_is_peer_dead(sc->surf->ws)) {
            return VK_ERROR_DEVICE_LOST;
        }
    } else if (sc->surf && sc->surf->magic == UVK_SURF_MAGIC && sc->surf->kind == WSI_KIND_WAYLAND && sc->surf->ws) {
        int widx = wsi_wl_acquire_slot(sc->surf->ws, 0);
        if (widx >= 0 && (uint32_t)widx < sc->image_count) idx = (uint32_t)widx;
    }

    sc->next_acquire = (idx + 1U) % sc->image_count;
    *pImageIndex = idx;

    if (semaphore != VK_NULL_HANDLE || fence != VK_NULL_HANDLE) {
        uint32_t req[4] = {
            d->host_id,
            d->num_queues ? d->queues[0].host_id : 0U,
            (uint32_t)(uintptr_t)semaphore,
            (uint32_t)(uintptr_t)fence
        };
        pthread_mutex_lock(&d->cmd_ring_mtx);
        int rc = uvk_dev_cmd_send_async_locked(d, UGPU_OP_VK_ACQUIRE_SIGNAL, req, sizeof(req));
        if (rc == 0 && fence != VK_NULL_HANDLE) {
            uvk_dev_fence_mark_locked(d, (uint32_t)(uintptr_t)fence, d->cmd_ring_bytes_written);
        }
        pthread_mutex_unlock(&d->cmd_ring_mtx);
        if (rc != 0) {
            return VK_ERROR_DEVICE_LOST;
        }
    }
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_AcquireNextImage2KHR(
    VkDevice dev, const VkAcquireNextImageInfoKHR *info, uint32_t *pImageIndex) {
    if (!info) return VK_ERROR_OUT_OF_DATE_KHR;
    return uvk_AcquireNextImageKHR(dev, info->swapchain, info->timeout, info->semaphore, info->fence, pImageIndex);
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_QueuePresentKHR(
    VkQueue queue, const VkPresentInfoKHR *pi) {
    uvk_queue_t *q = (uvk_queue_t *)queue;
    if (!q || !q->dev || !pi) return VK_ERROR_DEVICE_LOST;
    VkResult overall = VK_SUCCESS;

    for (uint32_t i = 0; i < pi->swapchainCount; i++) {
        uvk_swapchain_t *sc = (uvk_swapchain_t *)(uintptr_t)pi->pSwapchains[i];
        uint32_t idx = pi->pImageIndices[i];
        VkResult vr = VK_SUCCESS;
        if (!sc) {
            vr = VK_ERROR_OUT_OF_DATE_KHR;
        } else {
            uint32_t nw = (i == 0) ? pi->waitSemaphoreCount : 0U;
            int is_x11_wsi = (sc->surf && sc->surf->magic == UVK_SURF_MAGIC &&
                              sc->surf->kind == WSI_KIND_X11 && sc->surf->ws != NULL);
            int has_wsi = (is_x11_wsi ||
                           (sc->surf && sc->surf->magic == UVK_SURF_MAGIC &&
                            sc->surf->kind == WSI_KIND_WAYLAND && sc->surf->ws != NULL));
            /* 3-slot fully pipelined async present on Frame 1+:
             * Guest enqueues PRESENT_SWAPCHAIN asynchronously on FIFO d->cmd_ring (0 IPC stalls!)
             * and hands WSI_FENCE_SLOT_READY to x11_present_thread; backpressure is enforced
             * per-slot in AcquireNextImageKHR via wsi_x11_wait_slot()! */
            int use_async_present = (pi->swapchainCount == 1U && is_x11_wsi &&
                                     sc->image_count >= 3U && sc->has_ready_efds &&
                                     sc->present_count > 0ULL &&
                                     wsi_x11_can_async_present(sc->surf->ws));
            uvk_wr_t wr; uvk_wr_init(&wr, sizeof(uvk_present_req_t) + (size_t)nw * 4U);
            uint32_t pflags = (has_wsi ? 1U : 0U) | (use_async_present ? 2U : 0U);
            uvk_present_req_t preq = { q->dev->host_id, q->host_id, sc->host_id, idx, nw, pflags };
            uvk_wr_bytes(&wr, &preq, sizeof(preq));
            for (uint32_t s = 0; s < nw; s++)
                uvk_wr_u32(&wr, (uint32_t)(uintptr_t)pi->pWaitSemaphores[s]);

            int fence_arg = -1;
            if (use_async_present) {
                int dead = wsi_x11_is_peer_dead(sc->surf->ws);
                if (!dead && (sc->present_count & 15U) == 0ULL) {
                    pthread_mutex_lock(&q->dev->cmd_ring_mtx);
                    dead = ugpu_ring_check_peer_dead(&q->dev->cmd_ring);
                    pthread_mutex_unlock(&q->dev->cmd_ring_mtx);
                    if (dead) wsi_x11_mark_peer_dead(sc->surf->ws);
                }
                if (dead || uvk_dev_cmd_async(q->dev, UGPU_OP_VK_PRESENT_SWAPCHAIN, wr.buf, (uint32_t)wr.len) != 0) {
                    wsi_x11_mark_peer_dead(sc->surf->ws);
                    vr = VK_ERROR_DEVICE_LOST;
                } else {
                    vr = VK_SUCCESS;
                    fence_arg = WSI_FENCE_SLOT_READY;
                    sc->present_count++;
                }
            } else {
                int32_t pres_rep[2] = { VK_ERROR_DEVICE_LOST, 0 };
                uint32_t rep_len = 0;
                /* Frame 0 / double-buffer / Wayland / headless: sync on d->cmd_ring so startup
                 * frame is immediately visible and persistent ready_efd availability is confirmed. */
                if (uvk_dev_cmd_rpc(q->dev, UGPU_OP_VK_PRESENT_SWAPCHAIN, wr.buf, (uint32_t)wr.len,
                                    pres_rep, sizeof(pres_rep), &rep_len) != 0 || rep_len < 4) {
                    vr = VK_ERROR_DEVICE_LOST;
                } else {
                    vr = (VkResult)pres_rep[0];
                    if (vr == VK_SUCCESS) sc->present_count++;
                }
                uint32_t async_flag = (rep_len >= 8) ? (uint32_t)pres_rep[1] : 0U;
                fence_arg = async_flag ? WSI_FENCE_SLOT_READY : -1;
            }
            uvk_wr_free(&wr);

            if (vr == VK_SUCCESS && sc->surf && sc->surf->magic == UVK_SURF_MAGIC) {
                if (sc->surf->kind == WSI_KIND_X11 && sc->surf->ws) {
                    (void)wsi_x11_present(sc->surf->ws, idx, fence_arg);
                } else if (sc->surf->kind == WSI_KIND_WAYLAND && sc->surf->ws) {
                    (void)wsi_wl_present(sc->surf->ws, idx, fence_arg);
                }
            }
        }
        if (pi->pResults) pi->pResults[i] = vr;
        if (vr != VK_SUCCESS && overall == VK_SUCCESS) overall = vr;
    }
    return overall;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetDeviceGroupPresentCapabilitiesKHR(
    VkDevice dev, VkDeviceGroupPresentCapabilitiesKHR *caps) {
    (void)dev;
    if (!caps) return VK_ERROR_INITIALIZATION_FAILED;
    memset(caps->presentMask, 0, sizeof(caps->presentMask));
    caps->presentMask[0] = 1U;
    caps->modes = VK_DEVICE_GROUP_PRESENT_MODE_LOCAL_BIT_KHR;
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetDeviceGroupSurfacePresentModesKHR(
    VkDevice dev, VkSurfaceKHR s, VkDeviceGroupPresentModeFlagsKHR *modes) {
    (void)dev; (void)s;
    if (modes) *modes = VK_DEVICE_GROUP_PRESENT_MODE_LOCAL_BIT_KHR;
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL uvk_GetPhysicalDevicePresentRectanglesKHR(
    VkPhysicalDevice pd, VkSurfaceKHR s, uint32_t *pCount, VkRect2D *pRects) {
    VkSurfaceCapabilitiesKHR caps;
    uvk_GetPhysicalDeviceSurfaceCapabilitiesKHR(pd, s, &caps);
    if (!pRects) { *pCount = 1; return VK_SUCCESS; }
    if (*pCount == 0) return VK_INCOMPLETE;
    pRects[0].offset.x = 0; pRects[0].offset.y = 0;
    pRects[0].extent = caps.currentExtent;
    *pCount = 1;
    return VK_SUCCESS;
}

/* ============================================================================
 * 7. Dispatch Tables & Khronos Loader ICD Exports
 * ============================================================================ */

static VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL uvk_GetDeviceProcAddr(VkDevice dev, const char *pName);
UVK_EXPORT VKAPI_ATTR VkResult VKAPI_CALL vk_icdNegotiateLoaderICDInterfaceVersion(uint32_t *pVersion);
UVK_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vk_icdGetInstanceProcAddr(VkInstance instance, const char *pName);
UVK_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vk_icdGetPhysicalDeviceProcAddr(VkInstance instance, const char *pName);

typedef struct {
    const char        *name;
    PFN_vkVoidFunction fn;
} uvk_proc_entry_t;

static const uvk_proc_entry_t k_dev_procs[] = {
    { "vkGetDeviceProcAddr",                  (PFN_vkVoidFunction)uvk_GetDeviceProcAddr },
    { "vkDestroyDevice",                      (PFN_vkVoidFunction)uvk_DestroyDevice },
    { "vkGetDeviceQueue",                     (PFN_vkVoidFunction)uvk_GetDeviceQueue },
    { "vkGetDeviceQueue2",                    (PFN_vkVoidFunction)uvk_GetDeviceQueue2 },
    { "vkQueueSubmit",                        (PFN_vkVoidFunction)uvk_QueueSubmit },
    { "vkQueueBindSparse",                    (PFN_vkVoidFunction)uvk_QueueBindSparse },
    { "vkQueueWaitIdle",                      (PFN_vkVoidFunction)uvk_QueueWaitIdle },
    { "vkDeviceWaitIdle",                     (PFN_vkVoidFunction)uvk_DeviceWaitIdle },

    { "vkAllocateMemory",                     (PFN_vkVoidFunction)uvk_AllocateMemory },
    { "vkFreeMemory",                         (PFN_vkVoidFunction)uvk_FreeMemory },
    { "vkMapMemory",                          (PFN_vkVoidFunction)uvk_MapMemory },
    { "vkUnmapMemory",                        (PFN_vkVoidFunction)uvk_UnmapMemory },
    { "vkFlushMappedMemoryRanges",            (PFN_vkVoidFunction)uvk_FlushMappedMemoryRanges },
    { "vkInvalidateMappedMemoryRanges",       (PFN_vkVoidFunction)uvk_InvalidateMappedMemoryRanges },
    { "vkGetDeviceMemoryCommitment",          (PFN_vkVoidFunction)uvk_GetDeviceMemoryCommitment },

    { "vkBindBufferMemory",                   (PFN_vkVoidFunction)uvk_BindBufferMemory },
    { "vkBindBufferMemory2",                  (PFN_vkVoidFunction)uvk_BindBufferMemory2 },
    { "vkBindBufferMemory2KHR",               (PFN_vkVoidFunction)uvk_BindBufferMemory2 },
    { "vkBindImageMemory",                    (PFN_vkVoidFunction)uvk_BindImageMemory },
    { "vkBindImageMemory2",                   (PFN_vkVoidFunction)uvk_BindImageMemory2 },
    { "vkBindImageMemory2KHR",                (PFN_vkVoidFunction)uvk_BindImageMemory2 },
    { "vkGetBufferMemoryRequirements",        (PFN_vkVoidFunction)uvk_GetBufferMemoryRequirements },
    { "vkGetBufferMemoryRequirements2",       (PFN_vkVoidFunction)uvk_GetBufferMemoryRequirements2 },
    { "vkGetBufferMemoryRequirements2KHR",    (PFN_vkVoidFunction)uvk_GetBufferMemoryRequirements2 },
    { "vkGetImageMemoryRequirements",         (PFN_vkVoidFunction)uvk_GetImageMemoryRequirements },
    { "vkGetImageMemoryRequirements2",        (PFN_vkVoidFunction)uvk_GetImageMemoryRequirements2 },
    { "vkGetImageMemoryRequirements2KHR",     (PFN_vkVoidFunction)uvk_GetImageMemoryRequirements2 },
    { "vkGetImageSparseMemoryRequirements",   (PFN_vkVoidFunction)uvk_GetImageSparseMemoryRequirements },
    { "vkGetImageSparseMemoryRequirements2",  (PFN_vkVoidFunction)uvk_GetImageSparseMemoryRequirements2 },
    { "vkGetImageSparseMemoryRequirements2KHR",(PFN_vkVoidFunction)uvk_GetImageSparseMemoryRequirements2 },
    { "vkGetDeviceGroupPeerMemoryFeatures",   (PFN_vkVoidFunction)uvk_GetDeviceGroupPeerMemoryFeatures },
    { "vkGetDeviceGroupPeerMemoryFeaturesKHR",(PFN_vkVoidFunction)uvk_GetDeviceGroupPeerMemoryFeatures },
    { "vkGetImageSubresourceLayout",          (PFN_vkVoidFunction)uvk_GetImageSubresourceLayout },

    { "vkCreateFence",                        (PFN_vkVoidFunction)uvk_CreateFence },
    { "vkDestroyFence",                       (PFN_vkVoidFunction)uvk_DestroyFence },
    { "vkResetFences",                        (PFN_vkVoidFunction)uvk_ResetFences },
    { "vkGetFenceStatus",                     (PFN_vkVoidFunction)uvk_GetFenceStatus },
    { "vkWaitForFences",                      (PFN_vkVoidFunction)uvk_WaitForFences },

    { "vkCreateSemaphore",                    (PFN_vkVoidFunction)uvk_CreateSemaphore },
    { "vkDestroySemaphore",                   (PFN_vkVoidFunction)uvk_DestroySemaphore },
    { "vkGetSemaphoreCounterValue",           (PFN_vkVoidFunction)uvk_GetSemaphoreCounterValue },
    { "vkGetSemaphoreCounterValueKHR",        (PFN_vkVoidFunction)uvk_GetSemaphoreCounterValue },
    { "vkWaitSemaphores",                     (PFN_vkVoidFunction)uvk_WaitSemaphores },
    { "vkWaitSemaphoresKHR",                  (PFN_vkVoidFunction)uvk_WaitSemaphores },
    { "vkSignalSemaphore",                    (PFN_vkVoidFunction)uvk_SignalSemaphore },
    { "vkSignalSemaphoreKHR",                 (PFN_vkVoidFunction)uvk_SignalSemaphore },

    { "vkCreateEvent",                        (PFN_vkVoidFunction)uvk_CreateEvent },
    { "vkDestroyEvent",                       (PFN_vkVoidFunction)uvk_DestroyEvent },
    { "vkGetEventStatus",                     (PFN_vkVoidFunction)uvk_GetEventStatus },
    { "vkSetEvent",                           (PFN_vkVoidFunction)uvk_SetEvent },
    { "vkResetEvent",                         (PFN_vkVoidFunction)uvk_ResetEvent },

    { "vkCreateQueryPool",                    (PFN_vkVoidFunction)uvk_CreateQueryPool },
    { "vkDestroyQueryPool",                   (PFN_vkVoidFunction)uvk_DestroyQueryPool },
    { "vkGetQueryPoolResults",                (PFN_vkVoidFunction)uvk_GetQueryPoolResults },
    { "vkResetQueryPool",                     (PFN_vkVoidFunction)uvk_ResetQueryPool },
    { "vkResetQueryPoolEXT",                  (PFN_vkVoidFunction)uvk_ResetQueryPool },

    { "vkCreateBuffer",                       (PFN_vkVoidFunction)uvk_CreateBuffer },
    { "vkDestroyBuffer",                      (PFN_vkVoidFunction)uvk_DestroyBuffer },
    { "vkCreateBufferView",                   (PFN_vkVoidFunction)uvk_CreateBufferView },
    { "vkDestroyBufferView",                  (PFN_vkVoidFunction)uvk_DestroyBufferView },

    { "vkCreateImage",                        (PFN_vkVoidFunction)uvk_CreateImage },
    { "vkDestroyImage",                       (PFN_vkVoidFunction)uvk_DestroyImage },
    { "vkCreateImageView",                    (PFN_vkVoidFunction)uvk_CreateImageView },
    { "vkDestroyImageView",                   (PFN_vkVoidFunction)uvk_DestroyImageView },

    { "vkCreateShaderModule",                 (PFN_vkVoidFunction)uvk_CreateShaderModule },
    { "vkDestroyShaderModule",                (PFN_vkVoidFunction)uvk_DestroyShaderModule },
    { "vkCreatePipelineCache",                (PFN_vkVoidFunction)uvk_CreatePipelineCache },
    { "vkDestroyPipelineCache",               (PFN_vkVoidFunction)uvk_DestroyPipelineCache },
    { "vkGetPipelineCacheData",               (PFN_vkVoidFunction)uvk_GetPipelineCacheData },
    { "vkMergePipelineCaches",                (PFN_vkVoidFunction)uvk_MergePipelineCaches },
    { "vkCreateGraphicsPipelines",            (PFN_vkVoidFunction)uvk_CreateGraphicsPipelines },
    { "vkCreateComputePipelines",             (PFN_vkVoidFunction)uvk_CreateComputePipelines },
    { "vkDestroyPipeline",                    (PFN_vkVoidFunction)uvk_DestroyPipeline },
    { "vkCreatePipelineLayout",               (PFN_vkVoidFunction)uvk_CreatePipelineLayout },
    { "vkDestroyPipelineLayout",              (PFN_vkVoidFunction)uvk_DestroyPipelineLayout },

    { "vkCreateSampler",                      (PFN_vkVoidFunction)uvk_CreateSampler },
    { "vkDestroySampler",                     (PFN_vkVoidFunction)uvk_DestroySampler },
    { "vkCreateSamplerYcbcrConversion",       (PFN_vkVoidFunction)uvk_CreateSamplerYcbcrConversion },
    { "vkCreateSamplerYcbcrConversionKHR",    (PFN_vkVoidFunction)uvk_CreateSamplerYcbcrConversion },
    { "vkDestroySamplerYcbcrConversion",      (PFN_vkVoidFunction)uvk_DestroySamplerYcbcrConversion },
    { "vkDestroySamplerYcbcrConversionKHR",   (PFN_vkVoidFunction)uvk_DestroySamplerYcbcrConversion },
    { "vkCreateDescriptorSetLayout",          (PFN_vkVoidFunction)uvk_CreateDescriptorSetLayout },
    { "vkDestroyDescriptorSetLayout",         (PFN_vkVoidFunction)uvk_DestroyDescriptorSetLayout },
    { "vkGetDescriptorSetLayoutSupport",      (PFN_vkVoidFunction)uvk_GetDescriptorSetLayoutSupport },
    { "vkGetDescriptorSetLayoutSupportKHR",   (PFN_vkVoidFunction)uvk_GetDescriptorSetLayoutSupport },
    { "vkCreateDescriptorPool",               (PFN_vkVoidFunction)uvk_CreateDescriptorPool },
    { "vkDestroyDescriptorPool",              (PFN_vkVoidFunction)uvk_DestroyDescriptorPool },
    { "vkResetDescriptorPool",                (PFN_vkVoidFunction)uvk_ResetDescriptorPool },
    { "vkAllocateDescriptorSets",             (PFN_vkVoidFunction)uvk_AllocateDescriptorSets },
    { "vkFreeDescriptorSets",                 (PFN_vkVoidFunction)uvk_FreeDescriptorSets },
    { "vkUpdateDescriptorSets",               (PFN_vkVoidFunction)uvk_UpdateDescriptorSets },
    { "vkCreateDescriptorUpdateTemplate",     (PFN_vkVoidFunction)uvk_CreateDescriptorUpdateTemplate },
    { "vkCreateDescriptorUpdateTemplateKHR",  (PFN_vkVoidFunction)uvk_CreateDescriptorUpdateTemplate },
    { "vkDestroyDescriptorUpdateTemplate",    (PFN_vkVoidFunction)uvk_DestroyDescriptorUpdateTemplate },
    { "vkDestroyDescriptorUpdateTemplateKHR", (PFN_vkVoidFunction)uvk_DestroyDescriptorUpdateTemplate },
    { "vkUpdateDescriptorSetWithTemplate",    (PFN_vkVoidFunction)uvk_UpdateDescriptorSetWithTemplate },
    { "vkUpdateDescriptorSetWithTemplateKHR", (PFN_vkVoidFunction)uvk_UpdateDescriptorSetWithTemplate },

    { "vkCreateFramebuffer",                  (PFN_vkVoidFunction)uvk_CreateFramebuffer },
    { "vkDestroyFramebuffer",                 (PFN_vkVoidFunction)uvk_DestroyFramebuffer },
    { "vkCreateRenderPass",                   (PFN_vkVoidFunction)uvk_CreateRenderPass },
    { "vkCreateRenderPass2",                  (PFN_vkVoidFunction)uvk_CreateRenderPass2 },
    { "vkCreateRenderPass2KHR",               (PFN_vkVoidFunction)uvk_CreateRenderPass2 },
    { "vkDestroyRenderPass",                  (PFN_vkVoidFunction)uvk_DestroyRenderPass },
    { "vkGetRenderAreaGranularity",           (PFN_vkVoidFunction)uvk_GetRenderAreaGranularity },

    { "vkCreateCommandPool",                  (PFN_vkVoidFunction)uvk_CreateCommandPool },
    { "vkDestroyCommandPool",                 (PFN_vkVoidFunction)uvk_DestroyCommandPool },
    { "vkResetCommandPool",                   (PFN_vkVoidFunction)uvk_ResetCommandPool },
    { "vkTrimCommandPool",                    (PFN_vkVoidFunction)uvk_TrimCommandPool },
    { "vkTrimCommandPoolKHR",                 (PFN_vkVoidFunction)uvk_TrimCommandPool },
    { "vkAllocateCommandBuffers",             (PFN_vkVoidFunction)uvk_AllocateCommandBuffers },
    { "vkFreeCommandBuffers",                 (PFN_vkVoidFunction)uvk_FreeCommandBuffers },
    { "vkBeginCommandBuffer",                 (PFN_vkVoidFunction)uvk_BeginCommandBuffer },
    { "vkEndCommandBuffer",                   (PFN_vkVoidFunction)uvk_EndCommandBuffer },
    { "vkResetCommandBuffer",                 (PFN_vkVoidFunction)uvk_ResetCommandBuffer },

    { "vkCmdBindPipeline",                    (PFN_vkVoidFunction)uvk_CmdBindPipeline },
    { "vkCmdSetViewport",                     (PFN_vkVoidFunction)uvk_CmdSetViewport },
    { "vkCmdSetScissor",                      (PFN_vkVoidFunction)uvk_CmdSetScissor },
    { "vkCmdSetLineWidth",                    (PFN_vkVoidFunction)uvk_CmdSetLineWidth },
    { "vkCmdSetDepthBias",                    (PFN_vkVoidFunction)uvk_CmdSetDepthBias },
    { "vkCmdSetBlendConstants",               (PFN_vkVoidFunction)uvk_CmdSetBlendConstants },
    { "vkCmdSetDepthBounds",                  (PFN_vkVoidFunction)uvk_CmdSetDepthBounds },
    { "vkCmdSetStencilCompareMask",           (PFN_vkVoidFunction)uvk_CmdSetStencilCompareMask },
    { "vkCmdSetStencilWriteMask",             (PFN_vkVoidFunction)uvk_CmdSetStencilWriteMask },
    { "vkCmdSetStencilReference",             (PFN_vkVoidFunction)uvk_CmdSetStencilReference },
    { "vkCmdBindDescriptorSets",              (PFN_vkVoidFunction)uvk_CmdBindDescriptorSets },
    { "vkCmdBindIndexBuffer",                 (PFN_vkVoidFunction)uvk_CmdBindIndexBuffer },
    { "vkCmdBindVertexBuffers",               (PFN_vkVoidFunction)uvk_CmdBindVertexBuffers },
    { "vkCmdDraw",                            (PFN_vkVoidFunction)uvk_CmdDraw },
    { "vkCmdDrawIndexed",                     (PFN_vkVoidFunction)uvk_CmdDrawIndexed },
    { "vkCmdDrawIndirect",                    (PFN_vkVoidFunction)uvk_CmdDrawIndirect },
    { "vkCmdDrawIndexedIndirect",             (PFN_vkVoidFunction)uvk_CmdDrawIndexedIndirect },
    { "vkCmdDispatch",                        (PFN_vkVoidFunction)uvk_CmdDispatch },
    { "vkCmdDispatchIndirect",                (PFN_vkVoidFunction)uvk_CmdDispatchIndirect },
    { "vkCmdCopyBuffer",                      (PFN_vkVoidFunction)uvk_CmdCopyBuffer },
    { "vkCmdCopyImage",                       (PFN_vkVoidFunction)uvk_CmdCopyImage },
    { "vkCmdBlitImage",                       (PFN_vkVoidFunction)uvk_CmdBlitImage },
    { "vkCmdCopyBufferToImage",               (PFN_vkVoidFunction)uvk_CmdCopyBufferToImage },
    { "vkCmdCopyImageToBuffer",               (PFN_vkVoidFunction)uvk_CmdCopyImageToBuffer },
    { "vkCmdUpdateBuffer",                    (PFN_vkVoidFunction)uvk_CmdUpdateBuffer },
    { "vkCmdFillBuffer",                      (PFN_vkVoidFunction)uvk_CmdFillBuffer },
    { "vkCmdClearColorImage",                 (PFN_vkVoidFunction)uvk_CmdClearColorImage },
    { "vkCmdClearDepthStencilImage",          (PFN_vkVoidFunction)uvk_CmdClearDepthStencilImage },
    { "vkCmdClearAttachments",                (PFN_vkVoidFunction)uvk_CmdClearAttachments },
    { "vkCmdResolveImage",                    (PFN_vkVoidFunction)uvk_CmdResolveImage },
    { "vkCmdSetEvent",                        (PFN_vkVoidFunction)uvk_CmdSetEvent },
    { "vkCmdResetEvent",                      (PFN_vkVoidFunction)uvk_CmdResetEvent },
    { "vkCmdWaitEvents",                      (PFN_vkVoidFunction)uvk_CmdWaitEvents },
    { "vkCmdPipelineBarrier",                 (PFN_vkVoidFunction)uvk_CmdPipelineBarrier },
    { "vkCmdBeginQuery",                      (PFN_vkVoidFunction)uvk_CmdBeginQuery },
    { "vkCmdEndQuery",                        (PFN_vkVoidFunction)uvk_CmdEndQuery },
    { "vkCmdResetQueryPool",                  (PFN_vkVoidFunction)uvk_CmdResetQueryPool },
    { "vkCmdWriteTimestamp",                  (PFN_vkVoidFunction)uvk_CmdWriteTimestamp },
    { "vkCmdCopyQueryPoolResults",            (PFN_vkVoidFunction)uvk_CmdCopyQueryPoolResults },
    { "vkCmdPushConstants",                   (PFN_vkVoidFunction)uvk_CmdPushConstants },
    { "vkCmdBeginRenderPass",                 (PFN_vkVoidFunction)uvk_CmdBeginRenderPass },
    { "vkCmdNextSubpass",                     (PFN_vkVoidFunction)uvk_CmdNextSubpass },
    { "vkCmdEndRenderPass",                   (PFN_vkVoidFunction)uvk_CmdEndRenderPass },
    { "vkCmdBeginRenderPass2",                (PFN_vkVoidFunction)uvk_CmdBeginRenderPass2 },
    { "vkCmdBeginRenderPass2KHR",             (PFN_vkVoidFunction)uvk_CmdBeginRenderPass2 },
    { "vkCmdNextSubpass2",                    (PFN_vkVoidFunction)uvk_CmdNextSubpass2 },
    { "vkCmdNextSubpass2KHR",                 (PFN_vkVoidFunction)uvk_CmdNextSubpass2 },
    { "vkCmdEndRenderPass2",                  (PFN_vkVoidFunction)uvk_CmdEndRenderPass2 },
    { "vkCmdEndRenderPass2KHR",               (PFN_vkVoidFunction)uvk_CmdEndRenderPass2 },
    { "vkCmdSetLineStipple",                  (PFN_vkVoidFunction)uvk_CmdSetLineStippleEXT },
    { "vkCmdSetLineStippleKHR",               (PFN_vkVoidFunction)uvk_CmdSetLineStippleEXT },
    { "vkCmdSetLineStippleEXT",               (PFN_vkVoidFunction)uvk_CmdSetLineStippleEXT },
    { "vkCmdBindTransformFeedbackBuffersEXT", (PFN_vkVoidFunction)uvk_CmdBindTransformFeedbackBuffersEXT },
    { "vkCmdBeginTransformFeedbackEXT",       (PFN_vkVoidFunction)uvk_CmdBeginTransformFeedbackEXT },
    { "vkCmdEndTransformFeedbackEXT",         (PFN_vkVoidFunction)uvk_CmdEndTransformFeedbackEXT },
    { "vkCmdBeginQueryIndexedEXT",            (PFN_vkVoidFunction)uvk_CmdBeginQueryIndexedEXT },
    { "vkCmdEndQueryIndexedEXT",              (PFN_vkVoidFunction)uvk_CmdEndQueryIndexedEXT },
    { "vkCmdDrawIndirectByteCountEXT",        (PFN_vkVoidFunction)uvk_CmdDrawIndirectByteCountEXT },
    { "vkCmdExecuteCommands",                 (PFN_vkVoidFunction)uvk_CmdExecuteCommands },
    { "vkCmdSetDeviceMask",                   (PFN_vkVoidFunction)uvk_CmdSetDeviceMask },
    { "vkCmdSetDeviceMaskKHR",                (PFN_vkVoidFunction)uvk_CmdSetDeviceMask },
    { "vkCmdDispatchBase",                    (PFN_vkVoidFunction)uvk_CmdDispatchBase },
    { "vkCmdDispatchBaseKHR",                 (PFN_vkVoidFunction)uvk_CmdDispatchBase },

    /* Phase 6 Tahap 3C — DXVK / Wine / Vulkan 1.2 & 1.3 entrypoints (core + KHR aliases) */
    { "vkGetBufferDeviceAddress",             (PFN_vkVoidFunction)uvk_GetBufferDeviceAddress },
    { "vkGetBufferDeviceAddressKHR",          (PFN_vkVoidFunction)uvk_GetBufferDeviceAddress },
    { "vkGetBufferDeviceAddressEXT",          (PFN_vkVoidFunction)uvk_GetBufferDeviceAddress },
    { "vkGetBufferOpaqueCaptureAddress",      (PFN_vkVoidFunction)uvk_GetBufferOpaqueCaptureAddress },
    { "vkGetBufferOpaqueCaptureAddressKHR",   (PFN_vkVoidFunction)uvk_GetBufferOpaqueCaptureAddress },
    { "vkGetDeviceMemoryOpaqueCaptureAddress",    (PFN_vkVoidFunction)uvk_GetDeviceMemoryOpaqueCaptureAddress },
    { "vkGetDeviceMemoryOpaqueCaptureAddressKHR", (PFN_vkVoidFunction)uvk_GetDeviceMemoryOpaqueCaptureAddress },
    { "vkCmdDrawIndirectCount",               (PFN_vkVoidFunction)uvk_CmdDrawIndirectCount },
    { "vkCmdDrawIndirectCountKHR",            (PFN_vkVoidFunction)uvk_CmdDrawIndirectCount },
    { "vkCmdDrawIndirectCountAMD",            (PFN_vkVoidFunction)uvk_CmdDrawIndirectCount },
    { "vkCmdDrawIndexedIndirectCount",        (PFN_vkVoidFunction)uvk_CmdDrawIndexedIndirectCount },
    { "vkCmdDrawIndexedIndirectCountKHR",     (PFN_vkVoidFunction)uvk_CmdDrawIndexedIndirectCount },
    { "vkCmdDrawIndexedIndirectCountAMD",     (PFN_vkVoidFunction)uvk_CmdDrawIndexedIndirectCount },
    { "vkCmdBeginRendering",                  (PFN_vkVoidFunction)uvk_CmdBeginRendering },
    { "vkCmdBeginRenderingKHR",               (PFN_vkVoidFunction)uvk_CmdBeginRendering },
    { "vkCmdEndRendering",                    (PFN_vkVoidFunction)uvk_CmdEndRendering },
    { "vkCmdEndRenderingKHR",                 (PFN_vkVoidFunction)uvk_CmdEndRendering },
    { "vkCmdPipelineBarrier2",                (PFN_vkVoidFunction)uvk_CmdPipelineBarrier2 },
    { "vkCmdPipelineBarrier2KHR",             (PFN_vkVoidFunction)uvk_CmdPipelineBarrier2 },
    { "vkCmdSetEvent2",                       (PFN_vkVoidFunction)uvk_CmdSetEvent2 },
    { "vkCmdSetEvent2KHR",                    (PFN_vkVoidFunction)uvk_CmdSetEvent2 },
    { "vkCmdResetEvent2",                     (PFN_vkVoidFunction)uvk_CmdResetEvent2 },
    { "vkCmdResetEvent2KHR",                  (PFN_vkVoidFunction)uvk_CmdResetEvent2 },
    { "vkCmdWaitEvents2",                     (PFN_vkVoidFunction)uvk_CmdWaitEvents2 },
    { "vkCmdWaitEvents2KHR",                  (PFN_vkVoidFunction)uvk_CmdWaitEvents2 },
    { "vkCmdWriteTimestamp2",                 (PFN_vkVoidFunction)uvk_CmdWriteTimestamp2 },
    { "vkCmdWriteTimestamp2KHR",              (PFN_vkVoidFunction)uvk_CmdWriteTimestamp2 },
    { "vkQueueSubmit2",                       (PFN_vkVoidFunction)uvk_QueueSubmit2 },
    { "vkQueueSubmit2KHR",                    (PFN_vkVoidFunction)uvk_QueueSubmit2 },
    { "vkCmdCopyBuffer2",                     (PFN_vkVoidFunction)uvk_CmdCopyBuffer2 },
    { "vkCmdCopyBuffer2KHR",                  (PFN_vkVoidFunction)uvk_CmdCopyBuffer2 },
    { "vkCmdCopyImage2",                      (PFN_vkVoidFunction)uvk_CmdCopyImage2 },
    { "vkCmdCopyImage2KHR",                   (PFN_vkVoidFunction)uvk_CmdCopyImage2 },
    { "vkCmdCopyBufferToImage2",              (PFN_vkVoidFunction)uvk_CmdCopyBufferToImage2 },
    { "vkCmdCopyBufferToImage2KHR",           (PFN_vkVoidFunction)uvk_CmdCopyBufferToImage2 },
    { "vkCmdCopyImageToBuffer2",              (PFN_vkVoidFunction)uvk_CmdCopyImageToBuffer2 },
    { "vkCmdCopyImageToBuffer2KHR",           (PFN_vkVoidFunction)uvk_CmdCopyImageToBuffer2 },
    { "vkCmdBlitImage2",                      (PFN_vkVoidFunction)uvk_CmdBlitImage2 },
    { "vkCmdBlitImage2KHR",                   (PFN_vkVoidFunction)uvk_CmdBlitImage2 },
    { "vkCmdResolveImage2",                   (PFN_vkVoidFunction)uvk_CmdResolveImage2 },
    { "vkCmdResolveImage2KHR",                (PFN_vkVoidFunction)uvk_CmdResolveImage2 },
    { "vkGetDeviceBufferMemoryRequirements",  (PFN_vkVoidFunction)uvk_GetDeviceBufferMemoryRequirements },
    { "vkCmdBindVertexBuffers2",              (PFN_vkVoidFunction)uvk_CmdBindVertexBuffers2 },
    { "vkCmdBindVertexBuffers2EXT",           (PFN_vkVoidFunction)uvk_CmdBindVertexBuffers2 },
    { "vkCmdBindIndexBuffer2",                (PFN_vkVoidFunction)uvk_CmdBindIndexBuffer2 },
    { "vkCmdBindIndexBuffer2KHR",             (PFN_vkVoidFunction)uvk_CmdBindIndexBuffer2 },
    { "vkGetRenderingAreaGranularity",        (PFN_vkVoidFunction)uvk_GetRenderingAreaGranularity },
    { "vkGetRenderingAreaGranularityKHR",     (PFN_vkVoidFunction)uvk_GetRenderingAreaGranularity },
    { "vkGetImageSubresourceLayout2",         (PFN_vkVoidFunction)uvk_GetImageSubresourceLayout2 },
    { "vkGetImageSubresourceLayout2KHR",      (PFN_vkVoidFunction)uvk_GetImageSubresourceLayout2 },
    { "vkGetImageSubresourceLayout2EXT",      (PFN_vkVoidFunction)uvk_GetImageSubresourceLayout2 },
    { "vkGetDeviceImageSubresourceLayout",    (PFN_vkVoidFunction)uvk_GetDeviceImageSubresourceLayout },
    { "vkGetDeviceImageSubresourceLayoutKHR", (PFN_vkVoidFunction)uvk_GetDeviceImageSubresourceLayout },
    { "vkGetDeviceBufferMemoryRequirementsKHR", (PFN_vkVoidFunction)uvk_GetDeviceBufferMemoryRequirements },
    { "vkGetDeviceImageMemoryRequirements",   (PFN_vkVoidFunction)uvk_GetDeviceImageMemoryRequirements },
    { "vkGetDeviceImageMemoryRequirementsKHR", (PFN_vkVoidFunction)uvk_GetDeviceImageMemoryRequirements },
    { "vkGetDeviceImageSparseMemoryRequirements", (PFN_vkVoidFunction)uvk_GetDeviceImageSparseMemoryRequirements },
    { "vkGetDeviceImageSparseMemoryRequirementsKHR", (PFN_vkVoidFunction)uvk_GetDeviceImageSparseMemoryRequirements },

    /* Swapchain WSI */
    { "vkCreateSwapchainKHR",                 (PFN_vkVoidFunction)uvk_CreateSwapchainKHR },
    { "vkDestroySwapchainKHR",                (PFN_vkVoidFunction)uvk_DestroySwapchainKHR },
    { "vkGetSwapchainImagesKHR",              (PFN_vkVoidFunction)uvk_GetSwapchainImagesKHR },
    { "vkAcquireNextImageKHR",                (PFN_vkVoidFunction)uvk_AcquireNextImageKHR },
    { "vkAcquireNextImage2KHR",               (PFN_vkVoidFunction)uvk_AcquireNextImage2KHR },
    { "vkQueuePresentKHR",                    (PFN_vkVoidFunction)uvk_QueuePresentKHR },
    { "vkGetDeviceGroupPresentCapabilitiesKHR", (PFN_vkVoidFunction)uvk_GetDeviceGroupPresentCapabilitiesKHR },
    { "vkGetDeviceGroupSurfacePresentModesKHR", (PFN_vkVoidFunction)uvk_GetDeviceGroupSurfacePresentModesKHR },
    { NULL, NULL }
};

static const uvk_proc_entry_t k_pd_procs[] = {
    { "vkGetPhysicalDeviceProperties",               (PFN_vkVoidFunction)uvk_GetPhysicalDeviceProperties },
    { "vkGetPhysicalDeviceProperties2",              (PFN_vkVoidFunction)uvk_GetPhysicalDeviceProperties2 },
    { "vkGetPhysicalDeviceProperties2KHR",           (PFN_vkVoidFunction)uvk_GetPhysicalDeviceProperties2 },
    { "vkGetPhysicalDeviceFeatures",                 (PFN_vkVoidFunction)uvk_GetPhysicalDeviceFeatures },
    { "vkGetPhysicalDeviceFeatures2",                (PFN_vkVoidFunction)uvk_GetPhysicalDeviceFeatures2 },
    { "vkGetPhysicalDeviceFeatures2KHR",             (PFN_vkVoidFunction)uvk_GetPhysicalDeviceFeatures2 },
    { "vkGetPhysicalDeviceMemoryProperties",         (PFN_vkVoidFunction)uvk_GetPhysicalDeviceMemoryProperties },
    { "vkGetPhysicalDeviceMemoryProperties2",        (PFN_vkVoidFunction)uvk_GetPhysicalDeviceMemoryProperties2 },
    { "vkGetPhysicalDeviceMemoryProperties2KHR",     (PFN_vkVoidFunction)uvk_GetPhysicalDeviceMemoryProperties2 },
    { "vkGetPhysicalDeviceQueueFamilyProperties",    (PFN_vkVoidFunction)uvk_GetPhysicalDeviceQueueFamilyProperties },
    { "vkGetPhysicalDeviceQueueFamilyProperties2",   (PFN_vkVoidFunction)uvk_GetPhysicalDeviceQueueFamilyProperties2 },
    { "vkGetPhysicalDeviceQueueFamilyProperties2KHR",(PFN_vkVoidFunction)uvk_GetPhysicalDeviceQueueFamilyProperties2 },
    { "vkGetPhysicalDeviceFormatProperties",         (PFN_vkVoidFunction)uvk_GetPhysicalDeviceFormatProperties },
    { "vkGetPhysicalDeviceFormatProperties2",        (PFN_vkVoidFunction)uvk_GetPhysicalDeviceFormatProperties2 },
    { "vkGetPhysicalDeviceFormatProperties2KHR",     (PFN_vkVoidFunction)uvk_GetPhysicalDeviceFormatProperties2 },
    { "vkGetPhysicalDeviceImageFormatProperties",    (PFN_vkVoidFunction)uvk_GetPhysicalDeviceImageFormatProperties },
    { "vkGetPhysicalDeviceImageFormatProperties2",   (PFN_vkVoidFunction)uvk_GetPhysicalDeviceImageFormatProperties2 },
    { "vkGetPhysicalDeviceImageFormatProperties2KHR",(PFN_vkVoidFunction)uvk_GetPhysicalDeviceImageFormatProperties2 },
    { "vkGetPhysicalDeviceSparseImageFormatProperties",    (PFN_vkVoidFunction)uvk_GetPhysicalDeviceSparseImageFormatProperties },
    { "vkGetPhysicalDeviceSparseImageFormatProperties2",   (PFN_vkVoidFunction)uvk_GetPhysicalDeviceSparseImageFormatProperties2 },
    { "vkGetPhysicalDeviceSparseImageFormatProperties2KHR",(PFN_vkVoidFunction)uvk_GetPhysicalDeviceSparseImageFormatProperties2 },
    { "vkGetPhysicalDeviceExternalBufferProperties",       (PFN_vkVoidFunction)uvk_GetPhysicalDeviceExternalBufferProperties },
    { "vkGetPhysicalDeviceExternalBufferPropertiesKHR",    (PFN_vkVoidFunction)uvk_GetPhysicalDeviceExternalBufferProperties },
    { "vkGetPhysicalDeviceExternalFenceProperties",        (PFN_vkVoidFunction)uvk_GetPhysicalDeviceExternalFenceProperties },
    { "vkGetPhysicalDeviceExternalFencePropertiesKHR",     (PFN_vkVoidFunction)uvk_GetPhysicalDeviceExternalFenceProperties },
    { "vkGetPhysicalDeviceExternalSemaphoreProperties",    (PFN_vkVoidFunction)uvk_GetPhysicalDeviceExternalSemaphoreProperties },
    { "vkGetPhysicalDeviceExternalSemaphorePropertiesKHR", (PFN_vkVoidFunction)uvk_GetPhysicalDeviceExternalSemaphoreProperties },
    { "vkEnumerateDeviceLayerProperties",            (PFN_vkVoidFunction)uvk_EnumerateDeviceLayerProperties },
    { "vkEnumerateDeviceExtensionProperties",        (PFN_vkVoidFunction)uvk_EnumerateDeviceExtensionProperties },
    { "vkCreateDevice",                              (PFN_vkVoidFunction)uvk_CreateDevice },
    { "vkGetPhysicalDeviceSurfaceSupportKHR",        (PFN_vkVoidFunction)uvk_GetPhysicalDeviceSurfaceSupportKHR },
    { "vkGetPhysicalDeviceSurfaceCapabilitiesKHR",   (PFN_vkVoidFunction)uvk_GetPhysicalDeviceSurfaceCapabilitiesKHR },
    { "vkGetPhysicalDeviceSurfaceCapabilities2KHR",  (PFN_vkVoidFunction)uvk_GetPhysicalDeviceSurfaceCapabilities2KHR },
    { "vkGetPhysicalDeviceSurfaceFormatsKHR",        (PFN_vkVoidFunction)uvk_GetPhysicalDeviceSurfaceFormatsKHR },
    { "vkGetPhysicalDeviceSurfaceFormats2KHR",       (PFN_vkVoidFunction)uvk_GetPhysicalDeviceSurfaceFormats2KHR },
    { "vkGetPhysicalDeviceSurfacePresentModesKHR",   (PFN_vkVoidFunction)uvk_GetPhysicalDeviceSurfacePresentModesKHR },
    { "vkGetPhysicalDevicePresentRectanglesKHR",     (PFN_vkVoidFunction)uvk_GetPhysicalDevicePresentRectanglesKHR },
    { "vkGetPhysicalDeviceXcbPresentationSupportKHR",(PFN_vkVoidFunction)uvk_GetPhysicalDeviceXcbPresentationSupportKHR },
    { "vkGetPhysicalDeviceXlibPresentationSupportKHR",(PFN_vkVoidFunction)uvk_GetPhysicalDeviceXlibPresentationSupportKHR },
    { "vkGetPhysicalDeviceWaylandPresentationSupportKHR",(PFN_vkVoidFunction)uvk_GetPhysicalDeviceWaylandPresentationSupportKHR },
    { NULL, NULL }
};

static const uvk_proc_entry_t k_inst_procs[] = {
    { "vkGetInstanceProcAddr",                    (PFN_vkVoidFunction)vk_icdGetInstanceProcAddr },
    { "vk_icdGetInstanceProcAddr",                (PFN_vkVoidFunction)vk_icdGetInstanceProcAddr },
    { "vk_icdNegotiateLoaderICDInterfaceVersion", (PFN_vkVoidFunction)vk_icdNegotiateLoaderICDInterfaceVersion },
    { "vk_icdGetPhysicalDeviceProcAddr",          (PFN_vkVoidFunction)vk_icdGetPhysicalDeviceProcAddr },
    { "vkEnumerateInstanceVersion",               (PFN_vkVoidFunction)uvk_EnumerateInstanceVersion },
    { "vkEnumerateInstanceLayerProperties",       (PFN_vkVoidFunction)uvk_EnumerateInstanceLayerProperties },
    { "vkEnumerateInstanceExtensionProperties",   (PFN_vkVoidFunction)uvk_EnumerateInstanceExtensionProperties },
    { "vkCreateInstance",                         (PFN_vkVoidFunction)uvk_CreateInstance },
    { "vkDestroyInstance",                        (PFN_vkVoidFunction)uvk_DestroyInstance },
    { "vkEnumeratePhysicalDevices",               (PFN_vkVoidFunction)uvk_EnumeratePhysicalDevices },
    { "vkEnumeratePhysicalDeviceGroups",          (PFN_vkVoidFunction)uvk_EnumeratePhysicalDeviceGroups },
    { "vkEnumeratePhysicalDeviceGroupsKHR",       (PFN_vkVoidFunction)uvk_EnumeratePhysicalDeviceGroups },
    { "vkCreateXcbSurfaceKHR",                    (PFN_vkVoidFunction)uvk_CreateXcbSurfaceKHR },
    { "vkCreateXlibSurfaceKHR",                   (PFN_vkVoidFunction)uvk_CreateXlibSurfaceKHR },
    { "vkCreateWaylandSurfaceKHR",                (PFN_vkVoidFunction)uvk_CreateWaylandSurfaceKHR },
    { "vkCreateHeadlessSurfaceEXT",               (PFN_vkVoidFunction)uvk_CreateHeadlessSurfaceEXT },
    { "vkDestroySurfaceKHR",                      (PFN_vkVoidFunction)uvk_DestroySurfaceKHR },
    { NULL, NULL }
};

static PFN_vkVoidFunction lookup_table(const uvk_proc_entry_t *tab, const char *name) {
    if (!name) return NULL;
    for (size_t i = 0; tab[i].name; i++) {
        if (strcmp(tab[i].name, name) == 0) return tab[i].fn;
    }
    return NULL;
}

static VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL uvk_GetDeviceProcAddr(VkDevice dev, const char *pName) {
    (void)dev;
    return lookup_table(k_dev_procs, pName);
}

UVK_EXPORT VKAPI_ATTR VkResult VKAPI_CALL vk_icdNegotiateLoaderICDInterfaceVersion(uint32_t *pVersion) {
    if (!pVersion) return VK_ERROR_INCOMPATIBLE_DRIVER;
    if (*pVersion > 5U) *pVersion = 5U;
    return VK_SUCCESS;
}

UVK_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vk_icdGetPhysicalDeviceProcAddr(
    VkInstance instance, const char *pName) {
    (void)instance;
    return lookup_table(k_pd_procs, pName);
}

UVK_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vk_icdGetInstanceProcAddr(
    VkInstance instance, const char *pName) {
    if (!pName) return NULL;
    PFN_vkVoidFunction fn = lookup_table(k_inst_procs, pName);
    if (fn) return fn;
    if (!instance) return NULL;
    fn = lookup_table(k_pd_procs, pName);
    if (fn) return fn;
    return lookup_table(k_dev_procs, pName);
}

UVK_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vkGetInstanceProcAddr(
    VkInstance instance, const char *pName) {
    return vk_icdGetInstanceProcAddr(instance, pName);
}
