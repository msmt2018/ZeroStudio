/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
/*
 * Wayland Display WSI for libEGL_uproot.so.0 (0 link-time Wayland deps; pure dlopen).
 *
 * Try-Native-First 3-Tier Ladder (0 device hardcodes):
 *   Tier 1: zwp_linux_dmabuf_v1 zero-copy (non-fatal params.create() probe on /dmabuf or memfd ->
 *           0 guest mmap, 0 guest memcpy, 0 bridge memfd when compositor supports linear AR24!)
 *   Tier 2: wl_shm direct FD zero-copy (when fstat(fd).st_size >= stride*h*4)
 *   Tier 3: wl_shm persistent memfd bridge (automatic on Linux 4.14 ION with pixman compositors)
 */
#define _GNU_SOURCE
#include "wsi.h"
#include "../common/uproot_gpu_ring.h"

#include <dlfcn.h>
#include <errno.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#define DMA_BUF_IOCTL_SYNC 0x40086200UL

/* Wayland ABI types (frozen since libwayland-client 1.0) */
struct wl_proxy;
struct wl_display;
struct wl_event_queue;
struct wl_interface;
struct wl_surface;

/* Matches upstream wayland-egl-backend.h v3 (verified empirically on Debian 13 aarch64) */
struct wl_egl_window_abi {
    intptr_t version;
    int      width;
    int      height;
    int      dx;
    int      dy;
    int      attached_width;
    int      attached_height;
    void    *driver_private;
    void   (*resize_callback)(struct wl_egl_window_abi *, void *);
    void   (*destroy_window_callback)(void *);
    struct wl_surface *surface;
};

struct wl_registry_listener_abi {
    void (*global)(void *data, struct wl_proxy *reg, uint32_t name, const char *iface, uint32_t ver);
    void (*global_remove)(void *data, struct wl_proxy *reg, uint32_t name);
};

struct wl_buffer_listener_abi {
    void (*release)(void *data, struct wl_proxy *buf);
};

struct wl_callback_listener_abi {
    void (*done)(void *data, struct wl_proxy *cb, uint32_t callback_data);
};

/* Clean-room libwayland-client ABI descriptors for zwp_linux_dmabuf_v1 (v1..v3) */
struct wl_message_abi {
    const char *name;
    const char *signature;
    const struct wl_interface **types;
};

struct wl_interface_abi {
    const char *name;
    int version;
    int method_count;
    const struct wl_message_abi *methods;
    int event_count;
    const struct wl_message_abi *events;
};

struct zwp_dmabuf_listener_abi {
    void (*format)(void *data, struct wl_proxy *dmabuf, uint32_t format);
    void (*modifier)(void *data, struct wl_proxy *dmabuf, uint32_t format,
                     uint32_t mod_hi, uint32_t mod_lo);
};

struct zwp_params_listener_abi {
    void (*created)(void *data, struct wl_proxy *params, struct wl_proxy *buffer);
    void (*failed)(void *data, struct wl_proxy *params);
};

/* Wayland protocol opcodes (standard wayland.xml & linux-dmabuf-unstable-v1.xml) */
#define WL_DISPLAY_GET_REGISTRY  1U
#define WL_REGISTRY_BIND         0U
#define WL_SHM_CREATE_POOL       0U
#define WL_SHM_POOL_CREATE_BUF   0U
#define WL_SHM_POOL_DESTROY      1U
#define WL_BUFFER_DESTROY        0U
#define WL_SURFACE_ATTACH        1U
#define WL_SURFACE_DAMAGE        2U
#define WL_SURFACE_FRAME         3U
#define WL_SURFACE_COMMIT        6U
#define WL_SHM_FORMAT_ARGB8888   0U

#define ZWP_DMABUF_DESTROY       0U
#define ZWP_DMABUF_CREATE_PARAMS 1U
#define ZWP_PARAMS_DESTROY       0U
#define ZWP_PARAMS_ADD           1U
#define ZWP_PARAMS_CREATE        2U
#define DRM_FORMAT_ARGB8888      0x34325241U

static const struct wl_interface *g_null_types[6] = { NULL, NULL, NULL, NULL, NULL, NULL };
static const struct wl_interface *g_dmabuf_buf_types[5] = { NULL, NULL, NULL, NULL, NULL };

static const struct wl_message_abi g_zwp_params_reqs[4] = {
    { "destroy",      "",       g_null_types },
    { "add",          "huuuuu", g_null_types },
    { "create",       "iiuu",   g_null_types },
    { "create_immed", "2niiuu", g_dmabuf_buf_types },
};

static const struct wl_message_abi g_zwp_params_evs[2] = {
    { "created", "n", g_dmabuf_buf_types },
    { "failed",  "",  g_null_types },
};

static const struct wl_interface_abi g_zwp_params_iface = {
    "zwp_linux_buffer_params_v1", 3,
    4, g_zwp_params_reqs,
    2, g_zwp_params_evs,
};

static const struct wl_interface *g_dmabuf_create_params_types[1] = {
    (const struct wl_interface *)&g_zwp_params_iface
};

static const struct wl_message_abi g_zwp_dmabuf_reqs[2] = {
    { "destroy",       "",  g_null_types },
    { "create_params", "n", g_dmabuf_create_params_types },
};

static const struct wl_message_abi g_zwp_dmabuf_evs[2] = {
    { "format",   "u",    g_null_types },
    { "modifier", "3uuu", g_null_types },
};

static const struct wl_interface_abi g_zwp_dmabuf_iface = {
    "zwp_linux_dmabuf_v1", 3,
    2, g_zwp_dmabuf_reqs,
    2, g_zwp_dmabuf_evs,
};

static struct {
    void *libwl;
    int   loaded;
    struct wl_display *(*wl_display_connect)(const char *);
    void (*wl_display_disconnect)(struct wl_display *);
    int (*wl_display_get_fd)(struct wl_display *);
    struct wl_event_queue *(*wl_display_create_queue)(struct wl_display *);
    void (*wl_event_queue_destroy)(struct wl_event_queue *);
    int (*wl_display_roundtrip_queue)(struct wl_display *, struct wl_event_queue *);
    int (*wl_display_dispatch_queue_pending)(struct wl_display *, struct wl_event_queue *);
    int (*wl_display_prepare_read_queue)(struct wl_display *, struct wl_event_queue *);
    int (*wl_display_read_events)(struct wl_display *);
    void (*wl_display_cancel_read)(struct wl_display *);
    int (*wl_display_flush)(struct wl_display *);
    void *(*wl_proxy_create_wrapper)(void *);
    void (*wl_proxy_wrapper_destroy)(void *);
    void (*wl_proxy_set_queue)(struct wl_proxy *, struct wl_event_queue *);
    int (*wl_proxy_add_listener)(struct wl_proxy *, void (**)(void), void *);
    void (*wl_proxy_destroy)(struct wl_proxy *);
    struct wl_proxy *(*wl_proxy_marshal_constructor)(struct wl_proxy *, uint32_t, const struct wl_interface *, ...);
    struct wl_proxy *(*wl_proxy_marshal_constructor_versioned)(struct wl_proxy *, uint32_t, const struct wl_interface *, uint32_t, ...);
    void (*wl_proxy_marshal)(struct wl_proxy *, uint32_t, ...);

    const struct wl_interface *wl_registry_interface;
    const struct wl_interface *wl_shm_interface;
    const struct wl_interface *wl_shm_pool_interface;
    const struct wl_interface *wl_buffer_interface;
    const struct wl_interface *wl_callback_interface;
} g_wl;

static int wl_load_once(void) {
    if (g_wl.loaded) return g_wl.libwl ? 0 : -1;
    g_wl.loaded = 1;
    /* Runtime dlopen() of guest Wayland client library (0 link-time dependency, not bundled):
     *   - libwayland-client.so.0 : Wayland (MIT License) */
    g_wl.libwl = dlopen("libwayland-client.so.0", RTLD_LAZY | RTLD_LOCAL);
    if (!g_wl.libwl) g_wl.libwl = dlopen("libwayland-client.so", RTLD_LAZY | RTLD_LOCAL);
    if (!g_wl.libwl) return -1;

#define LW(f) *(void **)(&g_wl.f) = dlsym(g_wl.libwl, #f)
    LW(wl_display_connect); LW(wl_display_disconnect); LW(wl_display_get_fd);
    LW(wl_display_create_queue); LW(wl_event_queue_destroy);
    LW(wl_display_roundtrip_queue); LW(wl_display_dispatch_queue_pending);
    LW(wl_display_prepare_read_queue); LW(wl_display_read_events);
    LW(wl_display_cancel_read); LW(wl_display_flush);
    LW(wl_proxy_create_wrapper); LW(wl_proxy_wrapper_destroy);
    LW(wl_proxy_set_queue); LW(wl_proxy_add_listener);
    LW(wl_proxy_destroy); LW(wl_proxy_marshal_constructor);
    LW(wl_proxy_marshal_constructor_versioned); LW(wl_proxy_marshal);
    g_wl.wl_registry_interface = (const struct wl_interface *)dlsym(g_wl.libwl, "wl_registry_interface");
    g_wl.wl_shm_interface = (const struct wl_interface *)dlsym(g_wl.libwl, "wl_shm_interface");
    g_wl.wl_shm_pool_interface = (const struct wl_interface *)dlsym(g_wl.libwl, "wl_shm_pool_interface");
    g_wl.wl_buffer_interface = (const struct wl_interface *)dlsym(g_wl.libwl, "wl_buffer_interface");
    g_wl.wl_callback_interface = (const struct wl_interface *)dlsym(g_wl.libwl, "wl_callback_interface");
#undef LW
    g_dmabuf_buf_types[0] = g_wl.wl_buffer_interface;

    return (g_wl.wl_display_connect && g_wl.wl_proxy_marshal_constructor && g_wl.wl_shm_interface) ? 0 : -1;
}

typedef struct {
    wsi_surface_t *ws;
    uint32_t       idx;
} wl_slot_cb_t;

struct wsi_display {
    struct wl_display     *dpy;
    int                    owns_dpy;
    struct wl_event_queue *queue;
    struct wl_proxy       *registry;
    struct wl_proxy       *shm;
    struct wl_proxy       *dmabuf;
    uint32_t               dmabuf_ver;
    int                    dmabuf_has_ar24;
};

struct wsi_surface {
    wsi_display_t            *wd;
    struct wl_egl_window_abi *egl_win;
    uint32_t                  width;
    uint32_t                  height;
    uint32_t                  nslots;
    wsi_slot_t                slots[UGPU_WSI_MAX_SLOTS];

    /* Persistent buffer transport (Tier 1: zwp_linux_dmabuf_v1, Tier 2/3: wl_shm) */
    int                       use_dmabuf;
    int                       use_direct_fd;
    struct wl_proxy          *pool[UGPU_WSI_MAX_SLOTS];
    struct wl_proxy          *buf[UGPU_WSI_MAX_SLOTS];
    wl_slot_cb_t              slot_cbs[UGPU_WSI_MAX_SLOTS];
    int                       buf_busy[UGPU_WSI_MAX_SLOTS];
    uint32_t                  next_slot;
    int                       bridge_mfd[UGPU_WSI_MAX_SLOTS];
    void                     *bridge_map[UGPU_WSI_MAX_SLOTS];
    size_t                    bridge_size;

    /* Compositor-driven frame pacing (wl_surface.frame) + wl_egl_window resize state */
    struct wl_proxy          *frame_cb;
    int                       frame_cb_timeouts;
    int                       resize_pending;
};

static void on_dmabuf_format(void *data, struct wl_proxy *dmabuf, uint32_t format) {
    (void)dmabuf;
    wsi_display_t *wd = (wsi_display_t *)data;
    if (wd && format == DRM_FORMAT_ARGB8888) {
        wd->dmabuf_has_ar24 = 1;
    }
}

static void on_dmabuf_modifier(void *data, struct wl_proxy *dmabuf, uint32_t format,
                               uint32_t mod_hi, uint32_t mod_lo) {
    (void)dmabuf;
    wsi_display_t *wd = (wsi_display_t *)data;
    if (wd && format == DRM_FORMAT_ARGB8888 &&
        ((mod_hi == 0U && mod_lo == 0U) ||
         (mod_hi == 0x00FFFFFFU && mod_lo == 0xFFFFFFFFU))) {
        wd->dmabuf_has_ar24 = 1;
    }
}

static const struct zwp_dmabuf_listener_abi g_dmabuf_listener = {
    on_dmabuf_format,
    on_dmabuf_modifier,
};

static void on_wl_global(void *data, struct wl_proxy *reg, uint32_t name, const char *iface, uint32_t ver) {
    wsi_display_t *wd = (wsi_display_t *)data;
    if (strcmp(iface, "wl_shm") == 0 && !wd->shm && g_wl.wl_proxy_marshal_constructor_versioned) {
        (void)ver;
        wd->shm = g_wl.wl_proxy_marshal_constructor_versioned(
            reg, WL_REGISTRY_BIND, g_wl.wl_shm_interface, 1U, name, "wl_shm", 1U, NULL);
    } else if (strcmp(iface, "zwp_linux_dmabuf_v1") == 0 && !wd->dmabuf &&
               g_wl.wl_proxy_marshal_constructor_versioned && g_wl.wl_buffer_interface) {
        uint32_t bind_v = ver < 3U ? ver : 3U;
        if (bind_v >= 1U) {
            wd->dmabuf = g_wl.wl_proxy_marshal_constructor_versioned(
                reg, WL_REGISTRY_BIND, (const struct wl_interface *)&g_zwp_dmabuf_iface,
                bind_v, name, "zwp_linux_dmabuf_v1", bind_v, NULL);
            if (wd->dmabuf) {
                wd->dmabuf_ver = bind_v;
                g_wl.wl_proxy_add_listener(wd->dmabuf, (void (**)(void))&g_dmabuf_listener, wd);
            }
        }
    }
}

static void on_wl_global_remove(void *data, struct wl_proxy *reg, uint32_t name) {
    (void)data; (void)reg; (void)name;
}

static const struct wl_registry_listener_abi g_reg_listener = {
    on_wl_global,
    on_wl_global_remove,
};

wsi_display_t *wsi_wl_open_display(void *native_dpy) {
    if (wl_load_once() != 0) return NULL;
    struct wl_display *dpy = (struct wl_display *)native_dpy;
    int owns = 0;
    if (!dpy) {
        if (!getenv("WAYLAND_DISPLAY")) return NULL;
        dpy = g_wl.wl_display_connect(NULL);
        if (!dpy) return NULL;
        owns = 1;
    }

    wsi_display_t *wd = (wsi_display_t *)calloc(1, sizeof(*wd));
    if (!wd) {
        if (owns) g_wl.wl_display_disconnect(dpy);
        return NULL;
    }
    wd->dpy = dpy;
    wd->owns_dpy = owns;
    wd->queue = g_wl.wl_display_create_queue(dpy);
    struct wl_proxy *dpy_wrap = (struct wl_proxy *)g_wl.wl_proxy_create_wrapper(dpy);
    if (wd->queue && dpy_wrap) {
        g_wl.wl_proxy_set_queue(dpy_wrap, wd->queue);
        wd->registry = g_wl.wl_proxy_marshal_constructor(
            dpy_wrap, WL_DISPLAY_GET_REGISTRY, g_wl.wl_registry_interface, NULL);
        g_wl.wl_proxy_wrapper_destroy(dpy_wrap);
        if (wd->registry) {
            g_wl.wl_proxy_add_listener(wd->registry, (void (**)(void))&g_reg_listener, wd);
            g_wl.wl_display_roundtrip_queue(dpy, wd->queue);
            if (wd->dmabuf) {
                /* Second roundtrip receives zwp_linux_dmabuf_v1 format/modifier events */
                g_wl.wl_display_roundtrip_queue(dpy, wd->queue);
            }
        }
    }
    if (!wd->shm && !wd->dmabuf) {
        wsi_wl_close_display(wd);
        return NULL;
    }
    return wd;
}

void wsi_wl_close_display(wsi_display_t *wd) {
    if (!wd) return;
    if (wd->dmabuf) {
        g_wl.wl_proxy_marshal(wd->dmabuf, ZWP_DMABUF_DESTROY);
        g_wl.wl_proxy_destroy(wd->dmabuf);
    }
    if (wd->shm) g_wl.wl_proxy_destroy(wd->shm);
    if (wd->registry) g_wl.wl_proxy_destroy(wd->registry);
    if (wd->queue) g_wl.wl_event_queue_destroy(wd->queue);
    if (wd->owns_dpy && wd->dpy) g_wl.wl_display_disconnect(wd->dpy);
    free(wd);
}

static int wl_vsync_allowed(void) {
    const char *v = getenv("UPROOT_GPU_VSYNC");
    if (v && strcmp(v, "0") == 0) return 0;
    const char *vb = getenv("vblank_mode");
    if (vb && strcmp(vb, "0") == 0) return 0;
    return 1;
}

static void on_wl_buffer_release(void *data, struct wl_proxy *buf) {
    (void)buf;
    wl_slot_cb_t *cb = (wl_slot_cb_t *)data;
    if (cb && cb->ws && cb->idx < UGPU_WSI_MAX_SLOTS) {
        cb->ws->buf_busy[cb->idx] = 0;
    }
}

static const struct wl_buffer_listener_abi g_buf_listener = {
    on_wl_buffer_release,
};

static void on_wl_frame_done(void *data, struct wl_proxy *cb, uint32_t callback_data) {
    (void)callback_data;
    wsi_surface_t *ws = (wsi_surface_t *)data;
    if (ws && ws->frame_cb == cb) {
        ws->frame_cb = NULL;
        ws->frame_cb_timeouts = 0;
    }
    if (cb && g_wl.wl_proxy_destroy) {
        g_wl.wl_proxy_destroy(cb);
    }
}

static const struct wl_callback_listener_abi g_cb_listener = {
    on_wl_frame_done,
};

static void on_wl_egl_resize(struct wl_egl_window_abi *ew, void *priv) {
    (void)ew;
    wsi_surface_t *ws = (wsi_surface_t *)priv;
    if (ws) ws->resize_pending = 1;
}

static void on_wl_egl_destroy(void *priv) {
    wsi_surface_t *ws = (wsi_surface_t *)priv;
    if (ws) ws->egl_win = NULL;
}

static int wl_pump_queue_once(wsi_display_t *wd, int timeout_ms) {
    if (!wd || !wd->dpy || !wd->queue || !g_wl.wl_display_dispatch_queue_pending) return -1;
    if (g_wl.wl_display_dispatch_queue_pending(wd->dpy, wd->queue) > 0) return 1;
    if (timeout_ms <= 0 || !g_wl.wl_display_prepare_read_queue ||
        !g_wl.wl_display_get_fd || !g_wl.wl_display_read_events || !g_wl.wl_display_cancel_read) {
        return 0;
    }
    while (g_wl.wl_display_prepare_read_queue(wd->dpy, wd->queue) != 0) {
        if (g_wl.wl_display_dispatch_queue_pending(wd->dpy, wd->queue) < 0) return -1;
        return 1;
    }
    g_wl.wl_display_flush(wd->dpy);
    struct pollfd pfd = { g_wl.wl_display_get_fd(wd->dpy), POLLIN, 0 };
    int prc;
    do {
        prc = poll(&pfd, 1, timeout_ms);
    } while (prc < 0 && errno == EINTR);
    if (prc > 0 && (pfd.revents & POLLIN)) {
        if (g_wl.wl_display_read_events(wd->dpy) == 0) {
            g_wl.wl_display_dispatch_queue_pending(wd->dpy, wd->queue);
            return 1;
        }
        return -1;
    }
    g_wl.wl_display_cancel_read(wd->dpy);
    return 0;
}

static void wl_cancel_frame_cb(wsi_surface_t *ws) {
    if (ws && ws->frame_cb) {
        g_wl.wl_proxy_destroy(ws->frame_cb);
        ws->frame_cb = NULL;
    }
}

static void wl_release_slots(wsi_surface_t *ws) {
    wl_cancel_frame_cb(ws);
    for (uint32_t i = 0; i < UGPU_WSI_MAX_SLOTS; i++) {
        if (ws->buf[i]) {
            g_wl.wl_proxy_marshal(ws->buf[i], WL_BUFFER_DESTROY);
            g_wl.wl_proxy_destroy(ws->buf[i]);
            ws->buf[i] = NULL;
        }
        ws->buf_busy[i] = 0;
        if (ws->pool[i]) {
            g_wl.wl_proxy_marshal(ws->pool[i], WL_SHM_POOL_DESTROY);
            g_wl.wl_proxy_destroy(ws->pool[i]);
            ws->pool[i] = NULL;
        }
        if (ws->bridge_map[i] && ws->bridge_map[i] != MAP_FAILED && ws->bridge_size > 0) {
            munmap(ws->bridge_map[i], ws->bridge_size);
        }
        ws->bridge_map[i] = NULL;
        if (ws->bridge_mfd[i] >= 0) {
            close(ws->bridge_mfd[i]);
            ws->bridge_mfd[i] = -1;
        }
        if (ws->slots[i].map && ws->slots[i].map != MAP_FAILED && ws->slots[i].buf_size > 0) {
            munmap(ws->slots[i].map, ws->slots[i].buf_size);
        }
        ws->slots[i].map = NULL;
        if (ws->slots[i].fd >= 0) {
            close(ws->slots[i].fd);
            ws->slots[i].fd = -1;
        }
        if (ws->slots[i].ready_efd >= 0) {
            close(ws->slots[i].ready_efd);
            ws->slots[i].ready_efd = -1;
        }
    }
    ws->bridge_size = 0;
    ws->next_slot = 0;
}

wsi_surface_t *wsi_wl_create_surface(wsi_display_t *wd, uintptr_t native_win,
                                     uint32_t *out_w, uint32_t *out_h) {
    if (!wd || (!wd->shm && !wd->dmabuf) || !native_win) return NULL;
    struct wl_egl_window_abi *ew = (struct wl_egl_window_abi *)native_win;
    wsi_surface_t *ws = (wsi_surface_t *)calloc(1, sizeof(*ws));
    if (!ws) return NULL;
    ws->wd = wd;
    ws->egl_win = ew;
    ws->width = ew->width > 0 ? (uint32_t)ew->width : 256U;
    ws->height = ew->height > 0 ? (uint32_t)ew->height : 256U;
    for (uint32_t i = 0; i < UGPU_WSI_MAX_SLOTS; i++) {
        ws->slots[i].fd = -1;
        ws->slots[i].ready_efd = -1;
        ws->bridge_mfd[i] = -1;
        ws->slot_cbs[i].ws = ws;
        ws->slot_cbs[i].idx = i;
    }
    if (ew->version >= 3) {
        ew->driver_private = ws;
        ew->resize_callback = on_wl_egl_resize;
        ew->destroy_window_callback = on_wl_egl_destroy;
    }
    if (out_w) *out_w = ws->width;
    if (out_h) *out_h = ws->height;
    return ws;
}

void wsi_wl_destroy_surface(wsi_surface_t *ws) {
    if (!ws) return;
    if (ws->egl_win && ws->egl_win->driver_private == ws) {
        ws->egl_win->driver_private = NULL;
        ws->egl_win->resize_callback = NULL;
        ws->egl_win->destroy_window_callback = NULL;
    }
    wl_release_slots(ws);
    free(ws);
}

int wsi_wl_query_size(wsi_surface_t *ws, uint32_t *out_w, uint32_t *out_h) {
    if (!ws || !ws->egl_win) return -1;
    if (out_w) *out_w = ws->egl_win->width > 0 ? (uint32_t)ws->egl_win->width : ws->width;
    if (out_h) *out_h = ws->egl_win->height > 0 ? (uint32_t)ws->egl_win->height : ws->height;
    return 0;
}

int wsi_wl_has_pending_resize(wsi_surface_t *ws, uint32_t *out_w, uint32_t *out_h) {
    if (!ws || !ws->egl_win) return 0;
    uint32_t nw = ws->egl_win->width > 0 ? (uint32_t)ws->egl_win->width : ws->width;
    uint32_t nh = ws->egl_win->height > 0 ? (uint32_t)ws->egl_win->height : ws->height;
    if (!ws->resize_pending && nw == ws->width && nh == ws->height) return 0;
    if (out_w) *out_w = nw;
    if (out_h) *out_h = nh;
    return (nw != ws->width || nh != ws->height) ? 1 : 0;
}

static void wl_attach_buf_listener(wsi_surface_t *ws, uint32_t i) {
    if (!ws->buf[i]) return;
    if (g_wl.wl_proxy_set_queue && ws->wd && ws->wd->queue) {
        g_wl.wl_proxy_set_queue(ws->buf[i], ws->wd->queue);
    }
    if (g_wl.wl_proxy_add_listener) {
        g_wl.wl_proxy_add_listener(ws->buf[i], (void (**)(void))&g_buf_listener, &ws->slot_cbs[i]);
    }
}

typedef struct {
    struct wl_proxy *buf;
    int              status; /* 0=pending, 1=created, -1=failed */
} wl_dmabuf_probe_t;

static void on_dmabuf_params_created(void *data, struct wl_proxy *params, struct wl_proxy *buf) {
    (void)params;
    wl_dmabuf_probe_t *st = (wl_dmabuf_probe_t *)data;
    if (st) {
        st->buf = buf;
        st->status = buf ? 1 : -1;
    }
}

static void on_dmabuf_params_failed(void *data, struct wl_proxy *params) {
    (void)params;
    wl_dmabuf_probe_t *st = (wl_dmabuf_probe_t *)data;
    if (st) {
        st->buf = NULL;
        st->status = -1;
    }
}

static const struct zwp_params_listener_abi g_zwp_params_listener = {
    on_dmabuf_params_created,
    on_dmabuf_params_failed,
};

static int wl_force_shm(void) {
    const char *v = getenv("UPROOT_GPU_WL_SHM");
    return (v && strcmp(v, "1") == 0) ? 1 : 0;
}

void wsi_wl_set_slots(wsi_surface_t *ws, uint32_t w, uint32_t h,
                      const wsi_slot_t *slots, uint32_t nslots) {
    if (!ws || !ws->wd || (!ws->wd->shm && !ws->wd->dmabuf)) return;
    wl_release_slots(ws);
    ws->width = w;
    ws->height = h;
    ws->resize_pending = 0;
    ws->use_dmabuf = 0;
    ws->use_direct_fd = 0;
    ws->nslots = nslots > UGPU_WSI_MAX_SLOTS ? UGPU_WSI_MAX_SLOTS : nslots;
    for (uint32_t i = 0; i < ws->nslots; i++) {
        ws->slots[i] = slots[i];
        ws->slots[i].map = NULL;
        ws->buf_busy[i] = 0;
    }

    /* Tier 1 (Try-Native-First): zwp_linux_dmabuf_v1 zero-copy via non-fatal params.create().
     * If compositor accepts the FD (e.g. Weston gl-renderer), zero guest mmap / zero memcpy!
     * If compositor sends failed() on any slot, fall back cleanly to wl_shm on the same connection. */
    if (ws->wd->dmabuf && ws->wd->dmabuf_has_ar24 && !wl_force_shm() &&
        ws->nslots > 0 && ws->slots[0].fd >= 0 && g_wl.wl_display_roundtrip_queue) {
        int all_dmabuf = 1;
        for (uint32_t i = 0; i < ws->nslots; i++) {
            if (ws->slots[i].fd < 0) { all_dmabuf = 0; break; }
            struct wl_proxy *params = g_wl.wl_proxy_marshal_constructor(
                ws->wd->dmabuf, ZWP_DMABUF_CREATE_PARAMS,
                (const struct wl_interface *)&g_zwp_params_iface, NULL);
            if (!params) { all_dmabuf = 0; break; }
            wl_dmabuf_probe_t probe = { NULL, 0 };
            g_wl.wl_proxy_add_listener(params, (void (**)(void))&g_zwp_params_listener, &probe);
            uint32_t stride_b = ws->slots[i].stride * 4U;
            g_wl.wl_proxy_marshal(params, ZWP_PARAMS_ADD,
                                  ws->slots[i].fd, 0U, 0U, stride_b, 0U, 0U);
            g_wl.wl_proxy_marshal(params, ZWP_PARAMS_CREATE,
                                  (int32_t)w, (int32_t)h, DRM_FORMAT_ARGB8888, 0U);
            int rc = g_wl.wl_display_roundtrip_queue(ws->wd->dpy, ws->wd->queue);
            g_wl.wl_proxy_marshal(params, ZWP_PARAMS_DESTROY);
            g_wl.wl_proxy_destroy(params);
            if (rc < 0 || probe.status != 1 || !probe.buf) {
                if (probe.buf) {
                    g_wl.wl_proxy_marshal(probe.buf, WL_BUFFER_DESTROY);
                    g_wl.wl_proxy_destroy(probe.buf);
                }
                all_dmabuf = 0;
                break;
            }
            ws->buf[i] = probe.buf;
            wl_attach_buf_listener(ws, i);
        }
        if (all_dmabuf) {
            ws->use_dmabuf = 1;
            ws->use_direct_fd = 1;
            if (getenv("UPROOT_GPU_DEBUG")) {
                fprintf(stderr, "[wsi_wl] set_slots %ux%u nslots=%u mode=ZWP_LINUX_DMABUF_V1 (zero-copy!)\n",
                        w, h, ws->nslots);
            }
            return;
        }
        for (uint32_t i = 0; i < ws->nslots; i++) {
            if (ws->buf[i]) {
                g_wl.wl_proxy_marshal(ws->buf[i], WL_BUFFER_DESTROY);
                g_wl.wl_proxy_destroy(ws->buf[i]);
                ws->buf[i] = NULL;
            }
        }
    }

    if (!ws->wd->shm) return;

    /* Tier 2/3: wl_shm fallback — validate ALL slots have sufficient fstat size for direct wl_shm */
    int direct_ok = (ws->nslots > 0) ? 1 : 0;
    for (uint32_t i = 0; i < ws->nslots && direct_ok; i++) {
        struct stat st;
        uint64_t need_b = (uint64_t)ws->slots[i].stride * (uint64_t)h * 4ULL;
        if (ws->slots[i].fd < 0 ||
            ws->slots[i].buf_size == 0 ||
            (uint64_t)ws->slots[i].buf_size < need_b ||
            ws->slots[i].buf_size > (uint32_t)INT32_MAX ||
            fstat(ws->slots[i].fd, &st) != 0 ||
            st.st_size <= 0 ||
            (uint64_t)ws->slots[i].buf_size > (uint64_t)st.st_size) {
            direct_ok = 0;
        }
    }
    ws->use_direct_fd = direct_ok;

    if (direct_ok) {
        for (uint32_t i = 0; i < ws->nslots; i++) {
            uint32_t stride_b = ws->slots[i].stride * 4U;
            ws->pool[i] = g_wl.wl_proxy_marshal_constructor(
                ws->wd->shm, WL_SHM_CREATE_POOL, g_wl.wl_shm_pool_interface,
                NULL, ws->slots[i].fd, (int32_t)ws->slots[i].buf_size);
            if (ws->pool[i]) {
                ws->buf[i] = g_wl.wl_proxy_marshal_constructor(
                    ws->pool[i], WL_SHM_POOL_CREATE_BUF, g_wl.wl_buffer_interface,
                    NULL, 0, (int32_t)w, (int32_t)h, (int32_t)stride_b, WL_SHM_FORMAT_ARGB8888);
                wl_attach_buf_listener(ws, i);
            }
        }
    } else {
        size_t bsz = (size_t)w * (size_t)h * 4UL;
        ws->bridge_size = bsz;
        for (uint32_t i = 0; i < ws->nslots; i++) {
            if (ws->slots[i].fd >= 0 && ws->slots[i].buf_size > 0) {
                void *m = mmap(NULL, ws->slots[i].buf_size, PROT_READ, MAP_SHARED, ws->slots[i].fd, 0);
                if (m != MAP_FAILED) ws->slots[i].map = m;
            }
            int mfd = ugpu_create_memfd("uproot_wl_shm", bsz);
            if (mfd < 0) continue;
            void *mm = mmap(NULL, bsz, PROT_READ | PROT_WRITE, MAP_SHARED, mfd, 0);
            if (mm == MAP_FAILED) { close(mfd); continue; }
            ws->bridge_mfd[i] = mfd;
            ws->bridge_map[i] = mm;
            ws->pool[i] = g_wl.wl_proxy_marshal_constructor(
                ws->wd->shm, WL_SHM_CREATE_POOL, g_wl.wl_shm_pool_interface,
                NULL, mfd, (int32_t)bsz);
            if (ws->pool[i]) {
                ws->buf[i] = g_wl.wl_proxy_marshal_constructor(
                    ws->pool[i], WL_SHM_POOL_CREATE_BUF, g_wl.wl_buffer_interface,
                    NULL, 0, (int32_t)w, (int32_t)h, (int32_t)(w * 4U), WL_SHM_FORMAT_ARGB8888);
                wl_attach_buf_listener(ws, i);
            }
        }
    }
}

int wsi_wl_acquire_slot(wsi_surface_t *ws, int swap_interval) {
    if (!ws || !ws->wd || !ws->wd->dpy || ws->nslots == 0) return -1;
    (void)wl_pump_queue_once(ws->wd, 0);

    /* Compositor-driven vsync via wl_surface.frame (bounded so unmapped/headless never stalls) */
    if (swap_interval > 0 && ws->frame_cb && wl_vsync_allowed()) {
        if (ws->frame_cb_timeouts < 2) {
            uint64_t deadline = ugpu_now_ns() + 60000000ULL; /* 60 ms max wait */
            while (ws->frame_cb) {
                uint64_t now = ugpu_now_ns();
                if (now >= deadline) {
                    ws->frame_cb_timeouts++;
                    break;
                }
                int rem_ms = (int)((deadline - now + 999999ULL) / 1000000ULL);
                if (rem_ms < 1) rem_ms = 1;
                if (wl_pump_queue_once(ws->wd, rem_ms) <= 0) {
                    if (ws->frame_cb) ws->frame_cb_timeouts++;
                    break;
                }
            }
        }
    }

    /* True tear-free triple-buffer mailbox slot selection: skip any slot still pinned
     * on-screen by compositor scanout (dmabuf) and pick an already-released free slot! */
    for (uint32_t k = 0; k < ws->nslots; k++) {
        uint32_t s = (ws->next_slot + k) % ws->nslots;
        if (!ws->buf_busy[s]) return (int)s;
    }

    uint64_t deadline = ugpu_now_ns() + 35000000ULL; /* 35 ms bounded wait */
    for (;;) {
        uint64_t now = ugpu_now_ns();
        if (now >= deadline) break;
        int rem_ms = (int)((deadline - now + 999999ULL) / 1000000ULL);
        if (rem_ms < 1) rem_ms = 1;
        if (wl_pump_queue_once(ws->wd, rem_ms) <= 0) break;
        for (uint32_t k = 0; k < ws->nslots; k++) {
            uint32_t s = (ws->next_slot + k) % ws->nslots;
            if (!ws->buf_busy[s]) return (int)s;
        }
    }
    return (int)(ws->next_slot % ws->nslots);
}

void wsi_wl_begin_swap(wsi_surface_t *ws, int swap_interval) {
    (void)wsi_wl_acquire_slot(ws, swap_interval);
}

int wsi_wl_present_damage(wsi_surface_t *ws, uint32_t slot_idx, int fence_fd,
                          int swap_interval, const wsi_rect_t *rects, int n_rects) {
    if (fence_fd == WSI_FENCE_SLOT_READY) {
        if (ws && slot_idx < ws->nslots) {
            wsi_wait_persistent_efd(ws->slots[slot_idx].ready_efd);
        }
    } else {
        wsi_wait_fence(fence_fd);
    }
    if (!ws || !ws->egl_win || !ws->egl_win->surface || slot_idx >= ws->nslots || !ws->buf[slot_idx])
        return -1;

    if (!ws->use_direct_fd && ws->bridge_map[slot_idx] && ws->slots[slot_idx].map) {
        wsi_slot_t *sl = &ws->slots[slot_idx];
        uint64_t s_start = 1, s_end = 5;
        int is_dmabuf = (sl->backing_type == UGPU_BACKING_AHB_DMABUF);
        if (is_dmabuf) (void)ioctl(sl->fd, DMA_BUF_IOCTL_SYNC, &s_start);
        if (sl->stride == ws->width) {
            memcpy(ws->bridge_map[slot_idx], sl->map, (size_t)ws->width * (size_t)ws->height * 4UL);
        } else {
            size_t row_b = (size_t)ws->width * 4UL;
            size_t s_pitch = (size_t)sl->stride * 4UL;
            for (uint32_t y = 0; y < ws->height; y++) {
                memcpy((uint8_t *)ws->bridge_map[slot_idx] + (size_t)y * row_b,
                       (const uint8_t *)sl->map + (size_t)y * s_pitch, row_b);
            }
        }
        if (is_dmabuf) (void)ioctl(sl->fd, DMA_BUF_IOCTL_SYNC, &s_end);
    }

    struct wl_proxy *surf = (struct wl_proxy *)ws->egl_win->surface;
    /* Request wl_surface.frame on our private queue for next-frame compositor vsync */
    if (swap_interval > 0 && !ws->frame_cb && wl_vsync_allowed() &&
        g_wl.wl_callback_interface && g_wl.wl_proxy_create_wrapper &&
        g_wl.wl_proxy_set_queue && g_wl.wl_proxy_wrapper_destroy && ws->wd->queue) {
        struct wl_proxy *surf_wrap = (struct wl_proxy *)g_wl.wl_proxy_create_wrapper(surf);
        if (surf_wrap) {
            g_wl.wl_proxy_set_queue(surf_wrap, ws->wd->queue);
            struct wl_proxy *cb = g_wl.wl_proxy_marshal_constructor(
                surf_wrap, WL_SURFACE_FRAME, g_wl.wl_callback_interface, NULL);
            g_wl.wl_proxy_wrapper_destroy(surf_wrap);
            if (cb) {
                ws->frame_cb = cb;
                g_wl.wl_proxy_add_listener(cb, (void (**)(void))&g_cb_listener, ws);
            }
        }
    }

    ws->buf_busy[slot_idx] = 1;
    ws->next_slot = (slot_idx + 1U) % ws->nslots;
    g_wl.wl_proxy_marshal(surf, WL_SURFACE_ATTACH, ws->buf[slot_idx], ws->egl_win->dx, ws->egl_win->dy);

    int32_t sw = (ws->width > (uint32_t)INT32_MAX) ? INT32_MAX : (int32_t)ws->width;
    int32_t sh = (ws->height > (uint32_t)INT32_MAX) ? INT32_MAX : (int32_t)ws->height;
    if (rects && n_rects > 0 && n_rects <= UGPU_WSI_MAX_DAMAGE_RECTS && sw > 0 && sh > 0) {
        int emitted = 0;
        for (int i = 0; i < n_rects; i++) {
            int32_t rx = rects[i].x, ry = rects[i].y, rw = rects[i].w, rh = rects[i].h;
            if (rw <= 0 || rh <= 0) continue;
            if (rx < 0) {
                if (rx <= -rw) continue;
                rw += rx;
                rx = 0;
            }
            if (ry < 0) {
                if (ry <= -rh) continue;
                rh += ry;
                ry = 0;
            }
            if (rx >= sw || ry >= sh) continue;
            if (rw > sw - rx) rw = sw - rx;
            if (rh > sh - ry) rh = sh - ry;
            if (rw > 0 && rh > 0) {
                g_wl.wl_proxy_marshal(surf, WL_SURFACE_DAMAGE, rx, ry, rw, rh);
                emitted++;
            }
        }
        if (emitted == 0) {
            g_wl.wl_proxy_marshal(surf, WL_SURFACE_DAMAGE, 0, 0, sw, sh);
        }
    } else {
        g_wl.wl_proxy_marshal(surf, WL_SURFACE_DAMAGE, 0, 0, sw, sh);
    }

    g_wl.wl_proxy_marshal(surf, WL_SURFACE_COMMIT);
    ws->egl_win->attached_width = (int)ws->width;
    ws->egl_win->attached_height = (int)ws->height;
    ws->egl_win->dx = 0;
    ws->egl_win->dy = 0;
    g_wl.wl_display_flush(ws->wd->dpy);
    return 0;
}

int wsi_wl_present(wsi_surface_t *ws, uint32_t slot_idx, int fence_fd) {
    return wsi_wl_present_damage(ws, slot_idx, fence_fd, 0, NULL, 0);
}
