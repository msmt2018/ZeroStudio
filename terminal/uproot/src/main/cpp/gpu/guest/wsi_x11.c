/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
/*
 * X11 Display WSI for libEGL_uproot.so.0 (0 link-time X11/XCB deps; pure dlopen).
 *
 * 4-Tier Runtime Capability Ladder (Try-Native-First, 0 device hardcodes):
 *   Tier 1: DRI3 1.2 zero-copy (xcb_dri3_pixmap_from_buffer on /dmabuf, skip dri3_open) + CopyArea
 *   Tier 2: MIT-SHM zero-copy (xcb_shm_attach_fd on /dmabuf) + ShmPutImage
 *   Tier 3: MIT-SHM persistent memfd bridge (automatic when kernel fstat(dmabuf).st_size == 0,
 *           e.g. Linux 4.14 Exynos ION! Copies dmabuf_mmap -> attached memfd + ShmPutImage)
 *   Tier 4: xcb_put_image (ultimate fallback when MIT-SHM extension unavailable)
 */
#define _GNU_SOURCE
#include "wsi.h"
#include "../common/uproot_gpu_ring.h"

#include <dlfcn.h>
#include <errno.h>
#include <poll.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>

#define DMA_BUF_IOCTL_SYNC 0x40086200UL

/* Minimal XCB wire structs (ABI-frozen since XCB 1.0) */
typedef struct xcb_connection_t xcb_connection_t;
typedef struct { uint32_t sequence; } xcb_void_cookie_t;
typedef struct { uint32_t sequence; } xcb_get_geometry_cookie_t;
typedef struct { uint32_t sequence; } xcb_get_input_focus_cookie_t;
typedef struct { uint32_t sequence; } xcb_dri3_query_version_cookie_t;
typedef struct { uint32_t sequence; } xcb_shm_query_version_cookie_t;

typedef struct {
    uint8_t  response_type;
    uint8_t  depth;
    uint16_t sequence;
    uint32_t length;
    uint32_t root;
    int16_t  x, y;
    uint16_t width, height;
    uint16_t border_width;
    uint8_t  pad0[2];
} xcb_get_geometry_reply_t;

typedef struct {
    uint8_t  response_type;
    uint8_t  error_code;
    uint16_t sequence;
    uint32_t resource_id;
    uint16_t minor_code;
    uint8_t  major_code;
    uint8_t  pad0[21];
} xcb_generic_error_t;

typedef struct {
    uint32_t root;
    uint32_t default_colormap;
    uint32_t white_pixel;
    uint32_t black_pixel;
    uint32_t current_input_masks;
    uint16_t width_in_pixels;
    uint16_t height_in_pixels;
    uint16_t width_in_millimeters;
    uint16_t height_in_millimeters;
    uint16_t min_installed_maps;
    uint16_t max_installed_maps;
    uint32_t root_visual;
    uint8_t  backing_stores;
    uint8_t  save_unders;
    uint8_t  root_depth;
    uint8_t  allowed_depths_len;
} xcb_screen_t;

typedef struct { xcb_screen_t *data; int rem; int index; } xcb_screen_iterator_t;

typedef struct {
    uint8_t  depth;
    uint8_t  pad0;
    uint16_t visuals_len;
    uint8_t  pad1[4];
} xcb_depth_t;
typedef struct { xcb_depth_t *data; int rem; int index; } xcb_depth_iterator_t;

typedef struct {
    uint32_t visual_id;
    uint8_t  _class;
    uint8_t  bits_per_rgb_value;
    uint16_t colormap_entries;
    uint32_t red_mask;
    uint32_t green_mask;
    uint32_t blue_mask;
    uint8_t  pad0[4];
} xcb_visualtype_t;
typedef struct { xcb_visualtype_t *data; int rem; int index; } xcb_visualtype_iterator_t;

typedef struct {
    uint8_t  response_type;
    uint8_t  pad0;
    uint16_t sequence;
    uint32_t length;
    uint8_t  present;
    uint8_t  major_opcode;
    uint8_t  first_event;
    uint8_t  first_error;
} xcb_query_extension_reply_t;

typedef struct {
    void *libxcb;
    void *libx11;
    void *libshm;
    void *libdri3;
    int   loaded;

    const char *(*XDisplayString)(void *);
    int (*XFlush)(void *);
    xcb_connection_t *(*xcb_connect)(const char *, int *);
    void (*xcb_disconnect)(xcb_connection_t *);
    int (*xcb_connection_has_error)(xcb_connection_t *);
    const xcb_query_extension_reply_t *(*xcb_get_extension_data)(xcb_connection_t *, void *);
    void *xcb_shm_id;
    void *xcb_dri3_id;
    const void *(*xcb_get_setup)(xcb_connection_t *);
    xcb_screen_iterator_t (*xcb_setup_roots_iterator)(const void *);
    xcb_depth_iterator_t (*xcb_screen_allowed_depths_iterator)(const xcb_screen_t *);
    void (*xcb_depth_next)(xcb_depth_iterator_t *);
    xcb_visualtype_iterator_t (*xcb_depth_visuals_iterator)(const xcb_depth_t *);
    void (*xcb_visualtype_next)(xcb_visualtype_iterator_t *);
    uint32_t (*xcb_generate_id)(xcb_connection_t *);
    xcb_void_cookie_t (*xcb_create_gc)(xcb_connection_t *, uint32_t, uint32_t, uint32_t, const void *);
    xcb_void_cookie_t (*xcb_free_gc)(xcb_connection_t *, uint32_t);
    xcb_void_cookie_t (*xcb_free_pixmap)(xcb_connection_t *, uint32_t);
    xcb_void_cookie_t (*xcb_copy_area)(xcb_connection_t *, uint32_t, uint32_t, uint32_t,
                                       int16_t, int16_t, int16_t, int16_t, uint16_t, uint16_t);
    xcb_void_cookie_t (*xcb_put_image)(xcb_connection_t *, uint8_t, uint32_t, uint32_t,
                                       uint16_t, uint16_t, int16_t, int16_t, uint8_t, uint8_t,
                                       uint32_t, const uint8_t *);
    xcb_get_geometry_cookie_t (*xcb_get_geometry)(xcb_connection_t *, uint32_t);
    xcb_get_geometry_reply_t *(*xcb_get_geometry_reply)(xcb_connection_t *, xcb_get_geometry_cookie_t, xcb_generic_error_t **);
    xcb_get_input_focus_cookie_t (*xcb_get_input_focus)(xcb_connection_t *);
    void *(*xcb_get_input_focus_reply)(xcb_connection_t *, xcb_get_input_focus_cookie_t, xcb_generic_error_t **);
    xcb_generic_error_t *(*xcb_request_check)(xcb_connection_t *, xcb_void_cookie_t);
    int (*xcb_flush)(xcb_connection_t *);

    /* MIT-SHM */
    xcb_shm_query_version_cookie_t (*xcb_shm_query_version)(xcb_connection_t *);
    void *(*xcb_shm_query_version_reply)(xcb_connection_t *, xcb_shm_query_version_cookie_t, xcb_generic_error_t **);
    xcb_void_cookie_t (*xcb_shm_attach_fd_checked)(xcb_connection_t *, uint32_t, int32_t, uint8_t);
    xcb_void_cookie_t (*xcb_shm_detach)(xcb_connection_t *, uint32_t);
    xcb_void_cookie_t (*xcb_shm_put_image)(xcb_connection_t *, uint32_t, uint32_t,
                                           uint16_t, uint16_t, uint16_t, uint16_t,
                                           uint16_t, uint16_t, int16_t, int16_t,
                                           uint8_t, uint8_t, uint8_t, uint32_t, uint32_t);
    xcb_void_cookie_t (*xcb_shm_put_image_checked)(xcb_connection_t *, uint32_t, uint32_t,
                                                   uint16_t, uint16_t, uint16_t, uint16_t,
                                                   uint16_t, uint16_t, int16_t, int16_t,
                                                   uint8_t, uint8_t, uint8_t, uint32_t, uint32_t);

    /* DRI3 */
    xcb_dri3_query_version_cookie_t (*xcb_dri3_query_version)(xcb_connection_t *, uint32_t, uint32_t);
    void *(*xcb_dri3_query_version_reply)(xcb_connection_t *, xcb_dri3_query_version_cookie_t, xcb_generic_error_t **);
    xcb_void_cookie_t (*xcb_dri3_pixmap_from_buffer_checked)(xcb_connection_t *, uint32_t, uint32_t,
                                                             uint32_t, uint16_t, uint16_t, uint16_t,
                                                             uint8_t, uint8_t, int32_t);
} xcb_api_t;

static xcb_api_t g_xcb;

static int xcb_load_once(void) {
    if (g_xcb.loaded) return g_xcb.libxcb ? 0 : -1;
    g_xcb.loaded = 1;
    /* Runtime dlopen() of guest X11/XCB libraries (0 link-time dependency, not bundled):
     *   - libxcb.so.1 / libxcb.so, libxcb-shm.so.0 / libxcb-shm.so,
     *     libxcb-dri3.so.0 / libxcb-dri3.so : XCB (MIT License)
     *   - libX11.so.6 / libX11.so           : X.Org libX11 (MIT License) */
    g_xcb.libxcb = dlopen("libxcb.so.1", RTLD_LAZY | RTLD_LOCAL);
    if (!g_xcb.libxcb) g_xcb.libxcb = dlopen("libxcb.so", RTLD_LAZY | RTLD_LOCAL);
    if (!g_xcb.libxcb) return -1;

#define LX(f) *(void **)(&g_xcb.f) = dlsym(g_xcb.libxcb, #f)
    LX(xcb_connect); LX(xcb_disconnect); LX(xcb_connection_has_error);
    LX(xcb_get_extension_data);
    LX(xcb_get_setup); LX(xcb_setup_roots_iterator);
    LX(xcb_screen_allowed_depths_iterator); LX(xcb_depth_next);
    LX(xcb_depth_visuals_iterator); LX(xcb_visualtype_next);
    LX(xcb_generate_id); LX(xcb_create_gc); LX(xcb_free_gc);
    LX(xcb_free_pixmap); LX(xcb_copy_area); LX(xcb_put_image);
    LX(xcb_get_geometry); LX(xcb_get_geometry_reply);
    LX(xcb_get_input_focus); LX(xcb_get_input_focus_reply);
    LX(xcb_request_check); LX(xcb_flush);
#undef LX

    g_xcb.libx11 = dlopen("libX11.so.6", RTLD_LAZY | RTLD_LOCAL);
    if (!g_xcb.libx11) g_xcb.libx11 = dlopen("libX11.so", RTLD_LAZY | RTLD_LOCAL);
    if (g_xcb.libx11) {
        *(void **)(&g_xcb.XDisplayString) = dlsym(g_xcb.libx11, "XDisplayString");
        *(void **)(&g_xcb.XFlush) = dlsym(g_xcb.libx11, "XFlush");
    }
    g_xcb.libshm = dlopen("libxcb-shm.so.0", RTLD_LAZY | RTLD_LOCAL);
    if (!g_xcb.libshm) g_xcb.libshm = dlopen("libxcb-shm.so", RTLD_LAZY | RTLD_LOCAL);
    if (g_xcb.libshm) {
        g_xcb.xcb_shm_id = dlsym(g_xcb.libshm, "xcb_shm_id");
        *(void **)(&g_xcb.xcb_shm_query_version) = dlsym(g_xcb.libshm, "xcb_shm_query_version");
        *(void **)(&g_xcb.xcb_shm_query_version_reply) = dlsym(g_xcb.libshm, "xcb_shm_query_version_reply");
        *(void **)(&g_xcb.xcb_shm_attach_fd_checked) = dlsym(g_xcb.libshm, "xcb_shm_attach_fd_checked");
        *(void **)(&g_xcb.xcb_shm_detach) = dlsym(g_xcb.libshm, "xcb_shm_detach");
        *(void **)(&g_xcb.xcb_shm_put_image) = dlsym(g_xcb.libshm, "xcb_shm_put_image");
        *(void **)(&g_xcb.xcb_shm_put_image_checked) = dlsym(g_xcb.libshm, "xcb_shm_put_image_checked");
    }
    g_xcb.libdri3 = dlopen("libxcb-dri3.so.0", RTLD_LAZY | RTLD_LOCAL);
    if (!g_xcb.libdri3) g_xcb.libdri3 = dlopen("libxcb-dri3.so", RTLD_LAZY | RTLD_LOCAL);
    if (g_xcb.libdri3) {
        g_xcb.xcb_dri3_id = dlsym(g_xcb.libdri3, "xcb_dri3_id");
        *(void **)(&g_xcb.xcb_dri3_query_version) = dlsym(g_xcb.libdri3, "xcb_dri3_query_version");
        *(void **)(&g_xcb.xcb_dri3_query_version_reply) = dlsym(g_xcb.libdri3, "xcb_dri3_query_version_reply");
        *(void **)(&g_xcb.xcb_dri3_pixmap_from_buffer_checked) = dlsym(g_xcb.libdri3, "xcb_dri3_pixmap_from_buffer_checked");
    }
    return g_xcb.xcb_connect ? 0 : -1;
}

typedef enum {
    X11_MODE_UNINIT = 0,
    X11_MODE_DRI3_DMABUF,
    X11_MODE_SHM_DMABUF,
    X11_MODE_SHM_MEMFD,
    X11_MODE_PUT_IMAGE,
} x11_present_mode_t;

struct wsi_display {
    xcb_connection_t *conn;
    void             *xlib_dpy;
    int               owns_conn;
    uint32_t          root;
    uint8_t           root_depth;
    uint32_t          visual24;
    uint32_t          visual32;
    int               has_dri3;
    int               has_shm;
};

struct wsi_surface {
    wsi_display_t      *wd;
    uint32_t            win;
    uint32_t            gc;
    uint8_t             depth;
    uint32_t            width;
    uint32_t            height;
    x11_present_mode_t  mode;

    uint32_t            nslots;
    wsi_slot_t          slots[UGPU_WSI_MAX_SLOTS];

    /* Tier 1 (DRI3) pixmaps per slot */
    uint32_t            dri3_pix[UGPU_WSI_MAX_SLOTS];
    /* Tier 2 (MIT-SHM direct dmabuf) shm segs per slot */
    uint32_t            shm_seg[UGPU_WSI_MAX_SLOTS];
    /* Tier 3 (MIT-SHM persistent memfd bridge, double-buffered per slot!) */
    int                 bridge_mfd[UGPU_WSI_MAX_SLOTS];
    void               *bridge_map[UGPU_WSI_MAX_SLOTS];
    size_t              bridge_size;
    uint32_t            bridge_seg[UGPU_WSI_MAX_SLOTS];

    /* Pipelined async double-buffer presentation state (3-stage GPU || memcpy || X11 overlap!) */
    pthread_mutex_t     pres_mtx;
    pthread_cond_t      pres_cv;
    pthread_t           pres_thr;
    int                 pres_started;
    int                 pres_stop;
    int                 pres_active;
    pid_t               pres_owner_pid;

    uint32_t            q_slot[UGPU_WSI_MAX_SLOTS];
    int                 q_fence[UGPU_WSI_MAX_SLOTS];
    wsi_rect_t          q_rects[UGPU_WSI_MAX_SLOTS][UGPU_WSI_MAX_DAMAGE_RECTS];
    int                 q_nrects[UGPU_WSI_MAX_SLOTS];
    uint32_t            q_head;
    uint32_t            q_tail;
    uint32_t            q_count;
    int                 slot_busy[UGPU_WSI_MAX_SLOTS];
    xcb_void_cookie_t   pending_ck[UGPU_WSI_MAX_SLOTS];
    xcb_get_input_focus_cookie_t pending_sync[UGPU_WSI_MAX_SLOTS];
    int                 last_shm_slot;
    int                 drain_last_req;
    uint32_t            next_slot;
    uint64_t            present_count;
    uint64_t            last_geom_ns;
    uint64_t            last_pace_ns;
    _Atomic uint64_t    obs_size; /* packed ((uint64_t)w << 32) | h for lock-free poll_resize */
    _Atomic int         peer_sock_fd; /* Optional monitored daemon socket FD (-1 if unset) */
    _Atomic int         peer_dead;    /* Set on daemon POLLHUP or explicit abort */
};

void wsi_wait_fence(int fence_fd) {
    if (fence_fd < 0) return;
    struct pollfd pfd = { fence_fd, POLLIN, 0 };
    int rc;
    do {
        rc = poll(&pfd, 1, 2000);
    } while (rc < 0 && errno == EINTR);
    close(fence_fd);
}

void wsi_wait_persistent_efd(int efd) {
    if (efd < 0) return;
    for (;;) {
        uint64_t val = 0;
        ssize_t r = read(efd, &val, sizeof(val));
        if (r == (ssize_t)sizeof(val)) return;
        if (r < 0 && errno == EINTR) continue;
        if (r < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
            struct pollfd pfd = { efd, POLLIN, 0 };
            int pr;
            do {
                pr = poll(&pfd, 1, 2000);
            } while (pr < 0 && errno == EINTR);
            if (pr <= 0) return;
            continue;
        }
        return;
    }
}

wsi_display_t *wsi_x11_open_display(EGLenum platform, void *native_dpy,
                                    uint32_t *out_visual_id, uint32_t *out_visual32_id) {
    if (xcb_load_once() != 0) return NULL;

    xcb_connection_t *conn = NULL;
    int owns = 0;

    if (native_dpy == NULL) {
        const char *disp = getenv("DISPLAY");
        if (!disp || !disp[0]) return NULL;
        conn = g_xcb.xcb_connect(disp, NULL);
        owns = 1;
    } else if (platform == EGL_PLATFORM_XCB_EXT) {
        conn = (xcb_connection_t *)native_dpy;
    } else {
        /*
         * Always open a dedicated XCB connection for Xlib Display*!
         * Sharing Xlib's internal XCB connection without owning its event queue
         * causes sequence-number/reply desync (XIO fatal error 29) and races in
         * multi-threaded apps (Chromium/GTK4/Qt5). X11 Window IDs are server-global,
         * so a private XCB connection to XDisplayString(native_dpy) is 100% safe.
         */
        const char *disp = NULL;
        if (g_xcb.XDisplayString) disp = g_xcb.XDisplayString(native_dpy);
        if (!disp || !disp[0]) disp = getenv("DISPLAY");
        if (disp && disp[0]) {
            conn = g_xcb.xcb_connect(disp, NULL);
            owns = 1;
        }
    }

    if (!conn || (g_xcb.xcb_connection_has_error && g_xcb.xcb_connection_has_error(conn))) {
        if (conn && owns) g_xcb.xcb_disconnect(conn);
        return NULL;
    }

    const void *setup = g_xcb.xcb_get_setup(conn);
    if (!setup) {
        if (owns) g_xcb.xcb_disconnect(conn);
        return NULL;
    }
    xcb_screen_iterator_t sit = g_xcb.xcb_setup_roots_iterator(setup);
    if (!sit.data) {
        if (owns) g_xcb.xcb_disconnect(conn);
        return NULL;
    }

    wsi_display_t *wd = (wsi_display_t *)calloc(1, sizeof(*wd));
    if (!wd) {
        if (owns) g_xcb.xcb_disconnect(conn);
        return NULL;
    }
    wd->conn = conn;
    wd->xlib_dpy = (platform != EGL_PLATFORM_XCB_EXT) ? native_dpy : NULL;
    wd->owns_conn = owns;
    wd->root = sit.data->root;
    wd->root_depth = sit.data->root_depth;
    wd->visual24 = sit.data->root_visual;
    wd->visual32 = sit.data->root_visual;

    /* Find a 32-bit TrueColor visual if available (for RGBA/transparent windows like GTK4) */
    if (g_xcb.xcb_screen_allowed_depths_iterator && g_xcb.xcb_depth_next &&
        g_xcb.xcb_depth_visuals_iterator && g_xcb.xcb_visualtype_next) {
        for (xcb_depth_iterator_t dit = g_xcb.xcb_screen_allowed_depths_iterator(sit.data);
             dit.rem; g_xcb.xcb_depth_next(&dit)) {
            if (dit.data->depth == 32) {
                for (xcb_visualtype_iterator_t vit = g_xcb.xcb_depth_visuals_iterator(dit.data);
                     vit.rem; g_xcb.xcb_visualtype_next(&vit)) {
                    if (vit.data->_class == 4 /* TrueColor */) {
                        wd->visual32 = vit.data->visual_id;
                        break;
                    }
                }
            }
        }
    }

    /*
     * Probe extension presence safely via xcb_get_extension_data() BEFORE sending any
     * extension request — calling xcb_dri3_query_version() on a server without DRI3
     * (like Xvfb) poisons conn with XCB_CONN_CLOSED_EXT_NOTSUPPORTED!
     */
    if (g_xcb.xcb_get_extension_data && g_xcb.xcb_dri3_id) {
        const xcb_query_extension_reply_t *ext = g_xcb.xcb_get_extension_data(conn, g_xcb.xcb_dri3_id);
        if (ext && ext->present && g_xcb.xcb_dri3_query_version && g_xcb.xcb_dri3_query_version_reply) {
            void *dr = g_xcb.xcb_dri3_query_version_reply(conn, g_xcb.xcb_dri3_query_version(conn, 1, 2), NULL);
            if (dr) { wd->has_dri3 = 1; free(dr); }
        }
    }
    if (g_xcb.xcb_get_extension_data && g_xcb.xcb_shm_id) {
        const xcb_query_extension_reply_t *ext = g_xcb.xcb_get_extension_data(conn, g_xcb.xcb_shm_id);
        if (ext && ext->present && g_xcb.xcb_shm_query_version && g_xcb.xcb_shm_query_version_reply) {
            void *sr = g_xcb.xcb_shm_query_version_reply(conn, g_xcb.xcb_shm_query_version(conn), NULL);
            if (sr) { wd->has_shm = 1; free(sr); }
        }
    }

    if (getenv("UPROOT_GPU_DEBUG")) {
        fprintf(stderr, "[wsi_x11] open_display has_dri3=%d has_shm=%d libshm=%p root=0x%x depth=%u vis24=0x%x\n",
                wd->has_dri3, wd->has_shm, g_xcb.libshm, wd->root, wd->root_depth, wd->visual24);
    }
    if (out_visual_id) *out_visual_id = wd->visual24;
    if (out_visual32_id) *out_visual32_id = wd->visual32;
    return wd;
}

void wsi_x11_close_display(wsi_display_t *wd) {
    if (!wd) return;
    if (wd->owns_conn && wd->conn && g_xcb.xcb_disconnect) {
        g_xcb.xcb_disconnect(wd->conn);
    }
    free(wd);
}

static void x11_release_slot_resources(wsi_surface_t *ws) {
    if (!ws || !ws->wd || !ws->wd->conn) return;
    xcb_connection_t *c = ws->wd->conn;
    for (uint32_t i = 0; i < UGPU_WSI_MAX_SLOTS; i++) {
        if (ws->dri3_pix[i]) {
            g_xcb.xcb_free_pixmap(c, ws->dri3_pix[i]);
            ws->dri3_pix[i] = 0;
        }
        if (ws->shm_seg[i] && g_xcb.xcb_shm_detach) {
            g_xcb.xcb_shm_detach(c, ws->shm_seg[i]);
            ws->shm_seg[i] = 0;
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
    for (uint32_t i = 0; i < UGPU_WSI_MAX_SLOTS; i++) {
        if (ws->bridge_seg[i] && g_xcb.xcb_shm_detach) {
            g_xcb.xcb_shm_detach(c, ws->bridge_seg[i]);
            ws->bridge_seg[i] = 0;
        }
        if (ws->bridge_map[i] && ws->bridge_map[i] != MAP_FAILED && ws->bridge_size > 0) {
            munmap(ws->bridge_map[i], ws->bridge_size);
        }
        ws->bridge_map[i] = NULL;
        if (ws->bridge_mfd[i] >= 0) {
            close(ws->bridge_mfd[i]);
            ws->bridge_mfd[i] = -1;
        }
    }
    ws->bridge_size = 0;
    ws->mode = X11_MODE_UNINIT;
}

wsi_surface_t *wsi_x11_create_surface(wsi_display_t *wd, uintptr_t native_win,
                                      uint32_t *out_w, uint32_t *out_h) {
    if (!wd || !wd->conn || !native_win) return NULL;
    /* Flush app's Xlib output buffer so server has processed XCreateWindow before our private XCB queries it! */
    if (wd->xlib_dpy && g_xcb.XFlush) g_xcb.XFlush(wd->xlib_dpy);
    uint32_t win = (uint32_t)native_win;
    uint32_t w = 256, h = 256;
    uint8_t depth = wd->root_depth ? wd->root_depth : 24;

    xcb_get_geometry_reply_t *geom = g_xcb.xcb_get_geometry_reply(
        wd->conn, g_xcb.xcb_get_geometry(wd->conn, win), NULL);
    if (geom) {
        if (geom->width > 0) w = geom->width;
        if (geom->height > 0) h = geom->height;
        if (geom->depth > 0) depth = geom->depth;
        free(geom);
    }

    wsi_surface_t *ws = (wsi_surface_t *)calloc(1, sizeof(*ws));
    if (!ws) return NULL;
    ws->wd = wd;
    ws->win = win;
    ws->depth = depth;
    ws->width = w;
    ws->height = h;
    atomic_init(&ws->obs_size, ((uint64_t)w << 32) | (uint64_t)h);
    atomic_init(&ws->peer_sock_fd, -1);
    atomic_init(&ws->peer_dead, 0);
    pthread_mutex_init(&ws->pres_mtx, NULL);
    pthread_cond_init(&ws->pres_cv, NULL);
    for (uint32_t i = 0; i < UGPU_WSI_MAX_SLOTS; i++) {
        ws->slots[i].fd = -1;
        ws->slots[i].ready_efd = -1;
        ws->bridge_mfd[i] = -1;
        ws->q_fence[i] = -1;
    }

    ws->gc = g_xcb.xcb_generate_id(wd->conn);
    g_xcb.xcb_create_gc(wd->conn, ws->gc, win, 0, NULL);
    g_xcb.xcb_flush(wd->conn);

    if (out_w) *out_w = w;
    if (out_h) *out_h = h;
    return ws;
}

static void x11_stop_present_thread(wsi_surface_t *ws);

void wsi_x11_destroy_surface(wsi_surface_t *ws) {
    if (!ws) return;
    wsi_x11_flush_sync(ws);
    x11_stop_present_thread(ws);
    x11_release_slot_resources(ws);
    if (ws->gc && ws->wd && ws->wd->conn) {
        g_xcb.xcb_free_gc(ws->wd->conn, ws->gc);
        g_xcb.xcb_flush(ws->wd->conn);
    }
    pthread_cond_destroy(&ws->pres_cv);
    pthread_mutex_destroy(&ws->pres_mtx);
    free(ws);
}

int wsi_x11_query_size(wsi_surface_t *ws, uint32_t *out_w, uint32_t *out_h) {
    if (!ws || !ws->wd || !ws->wd->conn) return -1;
    xcb_get_geometry_reply_t *geom = g_xcb.xcb_get_geometry_reply(
        ws->wd->conn, g_xcb.xcb_get_geometry(ws->wd->conn, ws->win), NULL);
    if (!geom) return -1;
    uint32_t w = geom->width > 0 ? geom->width : 1U;
    uint32_t h = geom->height > 0 ? geom->height : 1U;
    if (geom->depth > 0) ws->depth = geom->depth;
    free(geom);
    atomic_store_explicit(&ws->obs_size, ((uint64_t)w << 32) | (uint64_t)h, memory_order_release);
    if (out_w) *out_w = w;
    if (out_h) *out_h = h;
    return 0;
}

int wsi_x11_poll_resize(wsi_surface_t *ws, uint32_t *out_w, uint32_t *out_h) {
    if (!ws) return -1;
    uint64_t sz = atomic_load_explicit(&ws->obs_size, memory_order_acquire);
    uint32_t w = (uint32_t)(sz >> 32);
    uint32_t h = (uint32_t)(sz & 0xFFFFFFFFULL);
    if (w == 0 || h == 0) return -1;
    if (out_w) *out_w = w;
    if (out_h) *out_h = h;
    return 0;
}

void wsi_x11_set_peer_fd(wsi_surface_t *ws, int sock_fd) {
    if (!ws) return;
    atomic_store_explicit(&ws->peer_sock_fd, sock_fd, memory_order_release);
}

void wsi_x11_mark_peer_dead(wsi_surface_t *ws) {
    if (!ws) return;
    atomic_store_explicit(&ws->peer_dead, 1, memory_order_release);
}

int wsi_x11_is_peer_dead(wsi_surface_t *ws) {
    if (!ws) return 0;
    return atomic_load_explicit(&ws->peer_dead, memory_order_acquire);
}

static void x11_probe_and_attach_slots(wsi_surface_t *ws) {
    xcb_connection_t *c = ws->wd->conn;
    if (ws->nslots == 0 || ws->slots[0].fd < 0) return;

    /* Tier 1: Try DRI3 1.2 pixmap_from_buffer directly on slot FDs (skipping dri3_open!) */
    if (ws->wd->has_dri3 && g_xcb.xcb_dri3_pixmap_from_buffer_checked) {
        int all_ok = 1;
        for (uint32_t i = 0; i < ws->nslots; i++) {
            uint32_t pix = g_xcb.xcb_generate_id(c);
            int dup_fd = dup(ws->slots[i].fd);
            if (dup_fd < 0) { all_ok = 0; break; }
            xcb_void_cookie_t ck = g_xcb.xcb_dri3_pixmap_from_buffer_checked(
                c, pix, ws->win, ws->slots[i].buf_size,
                (uint16_t)ws->width, (uint16_t)ws->height,
                (uint16_t)(ws->slots[i].stride * 4U), ws->depth, 32, dup_fd);
            if (ck.sequence == 0) { close(dup_fd); all_ok = 0; break; }
            xcb_generic_error_t *err = g_xcb.xcb_request_check(c, ck);
            if (err) {
                free(err);
                all_ok = 0;
                break;
            }
            ws->dri3_pix[i] = pix;
        }
        if (all_ok) {
            ws->mode = X11_MODE_DRI3_DMABUF;
            return;
        }
        for (uint32_t i = 0; i < ws->nslots; i++) {
            if (ws->dri3_pix[i]) { g_xcb.xcb_free_pixmap(c, ws->dri3_pix[i]); ws->dri3_pix[i] = 0; }
        }
    }

    /* Tier 2: Try MIT-SHM attach_fd directly on backing_fd (zero-copy on 5.4+ dma_heap & MEMFD mode!) */
    if (ws->wd->has_shm && g_xcb.xcb_shm_attach_fd_checked && g_xcb.xcb_shm_put_image_checked) {
        int all_ok = 1;
        for (uint32_t i = 0; i < ws->nslots; i++) {
            uint32_t seg = g_xcb.xcb_generate_id(c);
            int dup_fd = dup(ws->slots[i].fd);
            if (dup_fd < 0) { all_ok = 0; break; }
            xcb_void_cookie_t ck = g_xcb.xcb_shm_attach_fd_checked(c, seg, dup_fd, 1);
            if (ck.sequence == 0) { close(dup_fd); all_ok = 0; break; }
            xcb_generic_error_t *err = g_xcb.xcb_request_check(c, ck);
            if (err) {
                free(err);
                all_ok = 0;
                break;
            }
            ws->shm_seg[i] = seg;
        }
        if (all_ok) {
            ws->mode = X11_MODE_SHM_DMABUF;
            return;
        }
        for (uint32_t i = 0; i < ws->nslots; i++) {
            if (ws->shm_seg[i]) { g_xcb.xcb_shm_detach(c, ws->shm_seg[i]); ws->shm_seg[i] = 0; }
        }

        /* Tier 3: Persistent per-slot memfd MIT-SHM bridge (automatic on Linux 4.14 Exynos ION where fstat_sz==0!) */
        size_t bsz = (size_t)ws->width * (size_t)ws->height * 4UL;
        int all_br = (bsz > 0) ? 1 : 0;
        for (uint32_t i = 0; i < ws->nslots && all_br; i++) {
            int mfd = ugpu_create_memfd("uproot_x11_shm", bsz);
            if (mfd < 0) { all_br = 0; break; }
            void *mm = mmap(NULL, bsz, PROT_READ | PROT_WRITE, MAP_SHARED, mfd, 0);
            if (mm == MAP_FAILED) { close(mfd); all_br = 0; break; }
            uint32_t seg = g_xcb.xcb_generate_id(c);
            int dup_fd = dup(mfd);
            if (dup_fd < 0) { munmap(mm, bsz); close(mfd); all_br = 0; break; }
            xcb_void_cookie_t ck = g_xcb.xcb_shm_attach_fd_checked(c, seg, dup_fd, 1);
            if (ck.sequence == 0) close(dup_fd);
            xcb_generic_error_t *err = (ck.sequence != 0) ? g_xcb.xcb_request_check(c, ck) : (xcb_generic_error_t *)1;
            if (err) {
                if (err != (xcb_generic_error_t *)1) free(err);
                munmap(mm, bsz);
                close(mfd);
                all_br = 0;
                break;
            }
            ws->bridge_mfd[i] = mfd;
            ws->bridge_map[i] = mm;
            ws->bridge_seg[i] = seg;
        }
        if (all_br) {
            ws->bridge_size = bsz;
            ws->mode = X11_MODE_SHM_MEMFD;
            return;
        }
        for (uint32_t i = 0; i < ws->nslots; i++) {
            if (ws->bridge_seg[i]) { g_xcb.xcb_shm_detach(c, ws->bridge_seg[i]); ws->bridge_seg[i] = 0; }
            if (ws->bridge_map[i] && ws->bridge_map[i] != MAP_FAILED) { munmap(ws->bridge_map[i], bsz); ws->bridge_map[i] = NULL; }
            if (ws->bridge_mfd[i] >= 0) { close(ws->bridge_mfd[i]); ws->bridge_mfd[i] = -1; }
        }
    }

    /* Tier 4: Ultimate fallback — xcb_put_image */
    ws->mode = X11_MODE_PUT_IMAGE;
}

void wsi_x11_set_slots(wsi_surface_t *ws, uint32_t w, uint32_t h,
                       const wsi_slot_t *slots, uint32_t nslots) {
    if (!ws) return;
    wsi_x11_flush_sync(ws);
    x11_release_slot_resources(ws);
    ws->width = w;
    ws->height = h;
    atomic_store_explicit(&ws->obs_size, ((uint64_t)w << 32) | (uint64_t)h, memory_order_release);
    ws->next_slot = 0;
    ws->present_count = 0;
    ws->last_shm_slot = -1;
    atomic_store_explicit(&ws->peer_dead, 0, memory_order_release);
    ws->nslots = nslots > UGPU_WSI_MAX_SLOTS ? UGPU_WSI_MAX_SLOTS : nslots;
    for (uint32_t i = 0; i < ws->nslots; i++) {
        ws->slots[i] = slots[i];
        ws->slots[i].map = NULL;
    }
    x11_probe_and_attach_slots(ws);

    /* For Tier 3 & Tier 4, pre-map the backing FDs once so per-frame copy has 0 mmap syscalls! */
    if (ws->mode == X11_MODE_SHM_MEMFD || ws->mode == X11_MODE_PUT_IMAGE) {
        for (uint32_t i = 0; i < ws->nslots; i++) {
            if (ws->slots[i].fd >= 0 && ws->slots[i].buf_size > 0) {
                void *m = mmap(NULL, ws->slots[i].buf_size, PROT_READ, MAP_SHARED, ws->slots[i].fd, 0);
                if (m != MAP_FAILED) ws->slots[i].map = m;
            }
        }
    }
    if (getenv("UPROOT_GPU_DEBUG")) {
        fprintf(stderr, "[wsi_x11] set_slots win=0x%x %ux%u depth=%u nslots=%u mode=%s fd0=%d sz0=%u map0=%p\n",
                ws->win, w, h, ws->depth, ws->nslots, wsi_x11_mode_name(ws),
                ws->nslots ? ws->slots[0].fd : -1, ws->nslots ? ws->slots[0].buf_size : 0,
                ws->nslots ? ws->slots[0].map : NULL);
    }
}

static int x11_clamp_damage(const wsi_surface_t *ws, const wsi_rect_t *in_rects, int in_n,
                            wsi_rect_t *out_rects) {
    int n = 0;
    int32_t sw = (ws->width > (uint32_t)INT32_MAX) ? INT32_MAX : (int32_t)ws->width;
    int32_t sh = (ws->height > (uint32_t)INT32_MAX) ? INT32_MAX : (int32_t)ws->height;
    if (in_rects && in_n > 0 && in_n <= UGPU_WSI_MAX_DAMAGE_RECTS && sw > 0 && sh > 0) {
        for (int i = 0; i < in_n; i++) {
            int32_t rx = in_rects[i].x, ry = in_rects[i].y;
            int32_t rw = in_rects[i].w, rh = in_rects[i].h;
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
                out_rects[n].x = rx;
                out_rects[n].y = ry;
                out_rects[n].w = rw;
                out_rects[n].h = rh;
                n++;
            }
        }
    }
    if (n == 0) {
        out_rects[0].x = 0;
        out_rects[0].y = 0;
        out_rects[0].w = sw;
        out_rects[0].h = sh;
        n = 1;
    }
    return n;
}

/* Drain any pending pipelined X11 ShmPutImage sync cookie for a single slot.
 * Using xcb_get_input_focus() issued right after ShmPutImage lets the X server reply
 * asynchronously while subsequent slots are in flight (true 3-slot X11 pipelining!),
 * instead of xcb_request_check() which emits a brand-new trailing GetInputFocus that
 * forces a full drain of newer frames too. */
static void x11_drain_slot_sync(wsi_surface_t *ws, uint32_t slot_idx) {
    if (!ws || !ws->wd || !ws->wd->conn || slot_idx >= UGPU_WSI_MAX_SLOTS) return;
    xcb_connection_t *c = ws->wd->conn;
    if (g_xcb.xcb_connection_has_error && g_xcb.xcb_connection_has_error(c)) {
        ws->pending_sync[slot_idx].sequence = 0;
        ws->pending_ck[slot_idx].sequence = 0;
        return;
    }
    if (ws->pending_sync[slot_idx].sequence != 0 && g_xcb.xcb_get_input_focus_reply) {
        void *rep = g_xcb.xcb_get_input_focus_reply(c, ws->pending_sync[slot_idx], NULL);
        ws->pending_sync[slot_idx].sequence = 0;
        if (rep) free(rep);
    }
    if (ws->pending_ck[slot_idx].sequence != 0 && g_xcb.xcb_request_check) {
        xcb_generic_error_t *perr = g_xcb.xcb_request_check(c, ws->pending_ck[slot_idx]);
        ws->pending_ck[slot_idx].sequence = 0;
        if (perr) free(perr);
    }
}

/* Fast-path zero-overhead persistent EFD wait that wakes immediately (<1 ms) if
 * the monitored host daemon socket closes (POLLHUP) or peer_dead is marked. */
static int x11_wait_slot_ready(wsi_surface_t *ws, int efd) {
    if (efd < 0) return 0;
    if (ws && atomic_load_explicit(&ws->peer_dead, memory_order_acquire)) return -1;
    int slices = 0;
    for (;;) {
        uint64_t val = 0;
        ssize_t r = read(efd, &val, sizeof(val));
        if (r == (ssize_t)sizeof(val)) return 0;
        if (r < 0 && errno == EINTR) continue;
        if (r < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
            if (ws && atomic_load_explicit(&ws->peer_dead, memory_order_acquire)) return -1;
            int pfd_sock = ws ? atomic_load_explicit(&ws->peer_sock_fd, memory_order_acquire) : -1;
            struct pollfd pfds[2];
            pfds[0].fd = efd;
            pfds[0].events = POLLIN;
            pfds[0].revents = 0;
            nfds_t nf = 1;
            if (pfd_sock >= 0) {
                pfds[1].fd = pfd_sock;
                pfds[1].events = POLLHUP | POLLERR;
                pfds[1].revents = 0;
                nf = 2;
            }
            int pr;
            do {
                pr = poll(pfds, nf, 250);
            } while (pr < 0 && errno == EINTR);
            if (pr > 0 && (pfds[0].revents & POLLIN)) continue;
            if (nf == 2 && pr > 0 && (pfds[1].revents & (POLLHUP | POLLERR | POLLNVAL))) {
                if (ws) atomic_store_explicit(&ws->peer_dead, 1, memory_order_release);
                return -1;
            }
            if (ws && atomic_load_explicit(&ws->peer_dead, memory_order_acquire)) return -1;
            if (++slices >= 8) return 0; /* 2000 ms total safety cap */
            continue;
        }
        return 0;
    }
}

/* Core per-slot X11 presentation executed either synchronously (Frame 0 / fallback)
 * or on the dedicated async present thread (Frame 1+, overlapping GPU || memcpy || X11 blit!). */
static int x11_do_present_slot(wsi_surface_t *ws, uint32_t slot_idx, int fence_fd, int sync_check,
                               const wsi_rect_t *in_rects, int in_nrects) {
    /* Overlap draining the 3-frames-old X11 ShmPutImage sync reply (recvmsg) IN PARALLEL
     * with host GPU rendering of the current slot before blocking on ready_efd/fence_fd! */
    if (ws && slot_idx < ws->nslots &&
        (ws->mode == X11_MODE_DRI3_DMABUF || ws->mode == X11_MODE_SHM_MEMFD || ws->mode == X11_MODE_SHM_DMABUF)) {
        x11_drain_slot_sync(ws, slot_idx);
    }
    if (fence_fd == WSI_FENCE_SLOT_READY) {
        if (ws && slot_idx < ws->nslots) {
            if (x11_wait_slot_ready(ws, ws->slots[slot_idx].ready_efd) != 0) return -1;
        }
    } else {
        wsi_wait_fence(fence_fd);
    }
    if (!ws || !ws->wd || !ws->wd->conn || slot_idx >= ws->nslots) return -1;

    xcb_connection_t *c = ws->wd->conn;
    wsi_slot_t *sl = &ws->slots[slot_idx];
    int is_dmabuf = (sl->backing_type == UGPU_BACKING_AHB_DMABUF);
    wsi_rect_t drects[UGPU_WSI_MAX_DAMAGE_RECTS];
    int n_drects = x11_clamp_damage(ws, in_rects, in_nrects, drects);

    if (getenv("UPROOT_GPU_DEBUG")) {
        static int dbg_cnt = 0;
        if (dbg_cnt++ < 3) {
            uint8_t px[4] = {0,0,0,0};
            if (sl->map) memcpy(px, sl->map, 4);
            fprintf(stderr, "[wsi_x11] present slot=%u mode=%s win=0x%x depth=%u map=%p px0=[%u,%u,%u,%u]\n",
                    slot_idx, wsi_x11_mode_name(ws), ws->win, ws->depth, sl->map, px[0], px[1], px[2], px[3]);
        }
    }

    if (ws->mode == X11_MODE_DRI3_DMABUF && ws->dri3_pix[slot_idx]) {
        x11_drain_slot_sync(ws, slot_idx);
        for (int i = 0; i < n_drects; i++) {
            g_xcb.xcb_copy_area(c, ws->dri3_pix[slot_idx], ws->win, ws->gc,
                                (int16_t)drects[i].x, (int16_t)drects[i].y,
                                (int16_t)drects[i].x, (int16_t)drects[i].y,
                                (uint16_t)drects[i].w, (uint16_t)drects[i].h);
        }
        if (!sync_check && ws->nslots >= 3 &&
            g_xcb.xcb_get_input_focus && g_xcb.xcb_get_input_focus_reply) {
            ws->pending_sync[slot_idx] = g_xcb.xcb_get_input_focus(c);
        }
        g_xcb.xcb_flush(c);
        return 0;
    }

    if (ws->mode == X11_MODE_SHM_DMABUF && ws->shm_seg[slot_idx]) {
        /* Drain any prior pending X11 ShmPutImage on THIS slot first */
        x11_drain_slot_sync(ws, slot_idx);
        uint64_t s_start = 1, s_end = 5;
        int rc = 0;
        if (is_dmabuf) (void)ioctl(sl->fd, DMA_BUF_IOCTL_SYNC, &s_start);
        int do_async = (!sync_check && !is_dmabuf && ws->nslots >= 3);
        int use_pipe = (do_async && g_xcb.xcb_shm_put_image &&
                        g_xcb.xcb_get_input_focus && g_xcb.xcb_get_input_focus_reply);
        if (use_pipe) {
            for (int i = 0; i < n_drects; i++) {
                g_xcb.xcb_shm_put_image(
                    c, ws->win, ws->gc,
                    (uint16_t)sl->stride, (uint16_t)ws->height,
                    (uint16_t)drects[i].x, (uint16_t)drects[i].y,
                    (uint16_t)drects[i].w, (uint16_t)drects[i].h,
                    (int16_t)drects[i].x, (int16_t)drects[i].y,
                    ws->depth, 2 /* ZPixmap */, 0, ws->shm_seg[slot_idx], 0);
            }
            ws->pending_sync[slot_idx] = g_xcb.xcb_get_input_focus(c);
            g_xcb.xcb_flush(c);
        } else {
            for (int i = 0; i < n_drects; i++) {
                xcb_void_cookie_t ck = g_xcb.xcb_shm_put_image_checked(
                    c, ws->win, ws->gc,
                    (uint16_t)sl->stride, (uint16_t)ws->height,
                    (uint16_t)drects[i].x, (uint16_t)drects[i].y,
                    (uint16_t)drects[i].w, (uint16_t)drects[i].h,
                    (int16_t)drects[i].x, (int16_t)drects[i].y,
                    ws->depth, 2 /* ZPixmap */, 0, ws->shm_seg[slot_idx], 0);
                int is_last = (i == n_drects - 1);
                if (!do_async || !is_last) {
                    xcb_generic_error_t *err = g_xcb.xcb_request_check(c, ck);
                    if (err) { free(err); rc = -1; break; }
                } else {
                    ws->pending_ck[slot_idx] = ck;
                    g_xcb.xcb_flush(c);
                }
            }
        }
        if (is_dmabuf) (void)ioctl(sl->fd, DMA_BUF_IOCTL_SYNC, &s_end);
        return rc;
    }

    if (ws->mode == X11_MODE_SHM_MEMFD && ws->bridge_seg[slot_idx] && ws->bridge_map[slot_idx] && sl->map) {
        /* Drain the PREVIOUS X11 ShmPutImage sync fence for THIS bridge slot before overwriting it!
         * Because bridge_map is triple-buffered and each slot gets its own pipelined GetInputFocus
         * cookie right after ShmPutImage, this reply is already sitting in the socket buffer from
         * 2 frames ago — true 3-slot X11 pipelining with ZERO tearing & ZERO mid-blit overwrite! */
        x11_drain_slot_sync(ws, slot_idx);

        uint64_t s_start = 1, s_end = 5;
        if (is_dmabuf) (void)ioctl(sl->fd, DMA_BUF_IOCTL_SYNC, &s_start);
        const uint8_t *src = (const uint8_t *)sl->map;
        uint8_t *dst = (uint8_t *)ws->bridge_map[slot_idx];
        size_t d_pitch = (size_t)ws->width * 4UL;
        size_t s_pitch = (size_t)sl->stride * 4UL;
        if (n_drects == 1 && drects[0].x == 0 && drects[0].y == 0 &&
            drects[0].w == (int32_t)ws->width && drects[0].h == (int32_t)ws->height &&
            sl->stride == ws->width) {
            memcpy(dst, src, d_pitch * (size_t)ws->height);
        } else {
            for (int i = 0; i < n_drects; i++) {
                size_t x_off = (size_t)drects[i].x * 4UL;
                size_t copy_b = (size_t)drects[i].w * 4UL;
                if (drects[i].x == 0 && drects[i].w == (int32_t)ws->width && sl->stride == ws->width) {
                    memcpy(dst + (size_t)drects[i].y * d_pitch,
                           src + (size_t)drects[i].y * s_pitch,
                           d_pitch * (size_t)drects[i].h);
                } else {
                    for (int32_t r = 0; r < drects[i].h; r++) {
                        size_t y = (size_t)(drects[i].y + r);
                        memcpy(dst + y * d_pitch + x_off, src + y * s_pitch + x_off, copy_b);
                    }
                }
            }
        }
        if (is_dmabuf) (void)ioctl(sl->fd, DMA_BUF_IOCTL_SYNC, &s_end);

        int use_pipe = (!sync_check && g_xcb.xcb_shm_put_image &&
                        g_xcb.xcb_get_input_focus && g_xcb.xcb_get_input_focus_reply);
        if (use_pipe) {
            for (int i = 0; i < n_drects; i++) {
                g_xcb.xcb_shm_put_image(
                    c, ws->win, ws->gc,
                    (uint16_t)ws->width, (uint16_t)ws->height,
                    (uint16_t)drects[i].x, (uint16_t)drects[i].y,
                    (uint16_t)drects[i].w, (uint16_t)drects[i].h,
                    (int16_t)drects[i].x, (int16_t)drects[i].y,
                    ws->depth, 2 /* ZPixmap */, 0, ws->bridge_seg[slot_idx], 0);
            }
            ws->pending_sync[slot_idx] = g_xcb.xcb_get_input_focus(c);
            g_xcb.xcb_flush(c);
        } else {
            for (int i = 0; i < n_drects; i++) {
                xcb_void_cookie_t ck = g_xcb.xcb_shm_put_image_checked(
                    c, ws->win, ws->gc,
                    (uint16_t)ws->width, (uint16_t)ws->height,
                    (uint16_t)drects[i].x, (uint16_t)drects[i].y,
                    (uint16_t)drects[i].w, (uint16_t)drects[i].h,
                    (int16_t)drects[i].x, (int16_t)drects[i].y,
                    ws->depth, 2 /* ZPixmap */, 0, ws->bridge_seg[slot_idx], 0);
                int is_last = (i == n_drects - 1);
                if (sync_check || !is_last) {
                    xcb_generic_error_t *err = g_xcb.xcb_request_check(c, ck);
                    if (err) { free(err); return -1; }
                } else {
                    ws->pending_ck[slot_idx] = ck;
                    g_xcb.xcb_flush(c);
                }
            }
        }
        return 0;
    }

    if (sl->map && g_xcb.xcb_put_image) {
        /* Chunked rows to stay under X11 max request length (256 KiB) */
        uint64_t s_start = 1, s_end = 5;
        if (is_dmabuf) (void)ioctl(sl->fd, DMA_BUF_IOCTL_SYNC, &s_start);
        uint32_t row_b = ws->width * 4U;
        uint32_t rows_per_chunk = (row_b > 0) ? (131072U / row_b) : 1U;
        if (rows_per_chunk == 0) rows_per_chunk = 1;
        uint8_t *tmp = (sl->stride != ws->width) ? (uint8_t *)malloc((size_t)rows_per_chunk * row_b) : NULL;
        for (uint32_t y = 0; y < ws->height; y += rows_per_chunk) {
            uint32_t ch = ws->height - y;
            if (ch > rows_per_chunk) ch = rows_per_chunk;
            const uint8_t *data_p;
            if (sl->stride == ws->width) {
                data_p = (const uint8_t *)sl->map + (size_t)y * row_b;
            } else if (tmp) {
                for (uint32_t r = 0; r < ch; r++) {
                    memcpy(tmp + (size_t)r * row_b,
                           (const uint8_t *)sl->map + (size_t)(y + r) * (size_t)sl->stride * 4UL,
                           row_b);
                }
                data_p = tmp;
            } else {
                break;
            }
            g_xcb.xcb_put_image(c, 2 /* ZPixmap */, ws->win, ws->gc,
                                (uint16_t)ws->width, (uint16_t)ch, 0, (int16_t)y,
                                0, ws->depth, ch * row_b, data_p);
        }
        free(tmp);
        if (is_dmabuf) (void)ioctl(sl->fd, DMA_BUF_IOCTL_SYNC, &s_end);
        g_xcb.xcb_flush(c);
        /* Wait for X server to finish applying all chunked xcb_put_image bands
         * so multi-connection XGetImage / compositors never observe mid-frame tearing. */
        if (sync_check && g_xcb.xcb_get_input_focus && g_xcb.xcb_get_input_focus_reply) {
            void *rep = g_xcb.xcb_get_input_focus_reply(c, g_xcb.xcb_get_input_focus(c), NULL);
            free(rep);
        }
        return 0;
    }

    return -1;
}

static void *x11_present_thread_main(void *arg) {
    wsi_surface_t *ws = (wsi_surface_t *)arg;
    pthread_mutex_lock(&ws->pres_mtx);
    for (;;) {
        while (ws->q_count == 0 && !ws->pres_stop && !ws->drain_last_req) {
            pthread_cond_wait(&ws->pres_cv, &ws->pres_mtx);
        }
        if (ws->q_count == 0 && ws->drain_last_req) {
            ws->drain_last_req = 0;
            int prev = ws->last_shm_slot;
            ws->last_shm_slot = -1;
            ws->pres_active = 1;
            pthread_mutex_unlock(&ws->pres_mtx);
            if (prev >= 0 && (uint32_t)prev < ws->nslots) {
                x11_drain_slot_sync(ws, (uint32_t)prev);
            }
            pthread_mutex_lock(&ws->pres_mtx);
            if (prev >= 0 && (uint32_t)prev < ws->nslots) ws->slot_busy[prev] = 0;
            ws->pres_active = 0;
            pthread_cond_broadcast(&ws->pres_cv);
            continue;
        }
        if (ws->q_count == 0 && ws->pres_stop) {
            break;
        }
        uint32_t slot = ws->q_slot[ws->q_head];
        int ffd = ws->q_fence[ws->q_head];
        wsi_rect_t rects[UGPU_WSI_MAX_DAMAGE_RECTS];
        int nrects = ws->q_nrects[ws->q_head];
        if (nrects > 0 && nrects <= UGPU_WSI_MAX_DAMAGE_RECTS) {
            memcpy(rects, ws->q_rects[ws->q_head], (size_t)nrects * sizeof(wsi_rect_t));
        } else {
            nrects = 0;
        }
        ws->q_fence[ws->q_head] = -1;
        ws->q_nrects[ws->q_head] = 0;
        ws->q_head = (ws->q_head + 1U) % UGPU_WSI_MAX_SLOTS;
        ws->q_count--;
        ws->pres_active = 1;
        pthread_mutex_unlock(&ws->pres_mtx);

        (void)x11_do_present_slot(ws, slot, ffd, 0 /* pipelined! */, nrects > 0 ? rects : NULL, nrects);

        /* Release slot once X11 is safe to let host write it again:
         * - MIT_SHM_MEMFD uses a separate bridge_map[slot], so backing slot is free immediately.
         * - DRI3_DMABUF & MIT_SHM_DMABUF with >=3 slots keep current slot busy while draining
         *   the PREVIOUSLY presented slot's pending X11 sync cookie (100% tear-free + full 3-stage overlap!). */
        int release_slot = -1;
        if ((ws->mode == X11_MODE_DRI3_DMABUF || ws->mode == X11_MODE_SHM_DMABUF) && ws->nslots >= 3 &&
            (ws->pending_sync[slot].sequence != 0 || ws->pending_ck[slot].sequence != 0)) {
            pthread_mutex_lock(&ws->pres_mtx);
            int prev = ws->last_shm_slot;
            ws->last_shm_slot = (int)slot;
            pthread_mutex_unlock(&ws->pres_mtx);
            if (prev >= 0 && (uint32_t)prev != slot && (uint32_t)prev < ws->nslots) {
                x11_drain_slot_sync(ws, (uint32_t)prev);
                release_slot = prev;
            }
        } else {
            release_slot = (int)slot;
        }

        /* Periodic non-intrusive geometry check (~20 Hz) for apps that resize without eglQuerySurface.
         * Release slot BEFORE the 20Hz XCB reply when due so producers aren't delayed by geometry poll. */
        uint64_t now = ugpu_now_ns();
        if (now - ws->last_geom_ns >= 50000000ULL && ws->wd && ws->wd->conn) {
            if (release_slot >= 0) {
                pthread_mutex_lock(&ws->pres_mtx);
                ws->slot_busy[release_slot] = 0;
                pthread_cond_broadcast(&ws->pres_cv);
                pthread_mutex_unlock(&ws->pres_mtx);
                release_slot = -1;
            }
            ws->last_geom_ns = now;
            xcb_get_geometry_reply_t *geom = g_xcb.xcb_get_geometry_reply(
                ws->wd->conn, g_xcb.xcb_get_geometry(ws->wd->conn, ws->win), NULL);
            if (geom) {
                uint32_t gw = geom->width > 0 ? geom->width : 1U;
                uint32_t gh = geom->height > 0 ? geom->height : 1U;
                free(geom);
                atomic_store_explicit(&ws->obs_size, ((uint64_t)gw << 32) | (uint64_t)gh, memory_order_release);
            }
        }

        pthread_mutex_lock(&ws->pres_mtx);
        if (release_slot >= 0) ws->slot_busy[release_slot] = 0;
        ws->pres_active = 0;
        pthread_cond_broadcast(&ws->pres_cv);
    }
    pthread_mutex_unlock(&ws->pres_mtx);
    return NULL;
}

static void x11_stop_present_thread(wsi_surface_t *ws) {
    if (!ws || !ws->pres_started) return;
    if (ws->pres_owner_pid != getpid()) {
        /* Post-fork child did not inherit the thread */
        ws->pres_started = 0;
        ws->q_count = 0;
        ws->pres_active = 0;
        return;
    }
    pthread_mutex_lock(&ws->pres_mtx);
    ws->pres_stop = 1;
    pthread_cond_broadcast(&ws->pres_cv);
    pthread_mutex_unlock(&ws->pres_mtx);
    pthread_join(ws->pres_thr, NULL);
    ws->pres_started = 0;
    ws->pres_stop = 0;
}

void wsi_x11_flush_sync(wsi_surface_t *ws) {
    if (!ws) return;
    if (ws->pres_started && ws->pres_owner_pid == getpid()) {
        pthread_mutex_lock(&ws->pres_mtx);
        while (ws->q_count > 0 || ws->pres_active || ws->drain_last_req) {
            pthread_cond_wait(&ws->pres_cv, &ws->pres_mtx);
        }
        if (ws->wd && ws->wd->conn) {
            for (uint32_t i = 0; i < UGPU_WSI_MAX_SLOTS; i++) {
                x11_drain_slot_sync(ws, i);
                ws->slot_busy[i] = 0;
            }
        } else {
            for (uint32_t i = 0; i < UGPU_WSI_MAX_SLOTS; i++) ws->slot_busy[i] = 0;
        }
        ws->last_shm_slot = -1;
        pthread_cond_broadcast(&ws->pres_cv);
        pthread_mutex_unlock(&ws->pres_mtx);
        return;
    }
    if (ws->wd && ws->wd->conn) {
        for (uint32_t i = 0; i < UGPU_WSI_MAX_SLOTS; i++) {
            x11_drain_slot_sync(ws, i);
            ws->slot_busy[i] = 0;
        }
        ws->last_shm_slot = -1;
    }
}

void wsi_x11_wait_slot(wsi_surface_t *ws, uint32_t slot_idx) {
    if (!ws || !ws->pres_started || ws->pres_owner_pid != getpid() || ws->nslots == 0) return;
    uint32_t slot = slot_idx % ws->nslots;
    pthread_mutex_lock(&ws->pres_mtx);
    while (ws->slot_busy[slot]) {
        if (ws->q_count == 0 && !ws->pres_active && ws->last_shm_slot == (int)slot) {
            ws->drain_last_req = 1;
            pthread_cond_signal(&ws->pres_cv);
        }
        pthread_cond_wait(&ws->pres_cv, &ws->pres_mtx);
    }
    pthread_mutex_unlock(&ws->pres_mtx);
}

void wsi_x11_begin_swap(wsi_surface_t *ws) {
    if (!ws || ws->nslots == 0) return;
    wsi_x11_wait_slot(ws, ws->next_slot % ws->nslots);
}

int wsi_x11_can_async_present(wsi_surface_t *ws) {
    if (!ws || !ws->wd || !ws->wd->conn || ws->present_count == 0) return 0;
    if (ws->pres_started && ws->pres_owner_pid != getpid()) return 0;
    return ((ws->nslots >= 3 && ws->mode == X11_MODE_DRI3_DMABUF) ||
            (ws->nslots >= 2 &&
             (ws->mode == X11_MODE_SHM_MEMFD || ws->mode == X11_MODE_SHM_DMABUF))) ? 1 : 0;
}

void wsi_x11_pace_swap(wsi_surface_t *ws, int swap_interval) {
    if (!ws || swap_interval <= 0) return;
    const char *env_v = getenv("UPROOT_GPU_VSYNC");
    const char *env_vb = getenv("vblank_mode");
    if ((env_v && strcmp(env_v, "0") == 0) || (env_vb && strcmp(env_vb, "0") == 0)) return;
    int force_on = (env_v && strcmp(env_v, "1") == 0);
    /* Auto-pace on real DRI3 composited displays (Termux:X11/Xorg) or explicit UPROOT_GPU_VSYNC=1 / interval>=2;
     * leave headless Xvfb unlocked at default interval=1 just like desktop Mesa Xvfb! */
    if (!force_on && swap_interval < 2 && !(ws->wd && ws->wd->has_dri3)) return;

    uint64_t hz = 60ULL;
    const char *env_hz = getenv("UPROOT_GPU_REFRESH_HZ");
    if (env_hz && env_hz[0]) {
        /* Inline decimal parse avoids glibc 2.38+ __isoc23_strtol symbol dependency,
         * keeping guest ICDs portable to Debian 12 (glibc 2.36) / Ubuntu 22.04 (2.35) / RHEL 9 (2.34). */
        long v = 0;
        for (const char *p = env_hz; *p >= '0' && *p <= '9' && v < 1000; p++) {
            v = v * 10 + (*p - '0');
        }
        if (v >= 20 && v <= 240) hz = (uint64_t)v;
    }
    uint64_t period_ns = (uint64_t)swap_interval * (1000000000ULL / hz);
    uint64_t now = ugpu_now_ns();
    if (ws->last_pace_ns != 0 && now < ws->last_pace_ns + period_ns) {
        uint64_t rem = (ws->last_pace_ns + period_ns) - now;
        struct timespec ts;
        ts.tv_sec = (time_t)(rem / 1000000000ULL);
        ts.tv_nsec = (long)(rem % 1000000000ULL);
        while (nanosleep(&ts, &ts) < 0 && errno == EINTR) {}
        now = ugpu_now_ns();
    }
    if (ws->last_pace_ns == 0 || now > ws->last_pace_ns + period_ns * 2ULL) {
        ws->last_pace_ns = now;
    } else {
        ws->last_pace_ns += period_ns;
    }
}

int wsi_x11_present_damage(wsi_surface_t *ws, uint32_t slot_idx, int fence_fd,
                           const wsi_rect_t *rects, int n_rects) {
    if (!ws || !ws->wd || !ws->wd->conn || slot_idx >= ws->nslots ||
        (g_xcb.xcb_connection_has_error && g_xcb.xcb_connection_has_error(ws->wd->conn))) {
        if (fence_fd == WSI_FENCE_SLOT_READY) {
            if (ws && slot_idx < ws->nslots) wsi_wait_persistent_efd(ws->slots[slot_idx].ready_efd);
        } else {
            wsi_wait_fence(fence_fd);
        }
        return -1;
    }

    /* Frame 0 after create/resize (and single-slot surfaces or post-fork children):
     * present synchronously so single-frame XGetImage/startup paints are 100% visible immediately! */
    int can_async = (ws->present_count > 0 &&
                     ((ws->nslots >= 3 && ws->mode == X11_MODE_DRI3_DMABUF) ||
                      (ws->nslots >= 2 &&
                       (ws->mode == X11_MODE_SHM_MEMFD || ws->mode == X11_MODE_SHM_DMABUF))));

    if (can_async) {
        pid_t me = getpid();
        if (ws->pres_started && ws->pres_owner_pid != me) {
            can_async = 0;
        } else if (!ws->pres_started) {
            ws->pres_stop = 0;
            ws->pres_owner_pid = me;
            ws->last_geom_ns = ugpu_now_ns();
            if (pthread_create(&ws->pres_thr, NULL, x11_present_thread_main, ws) == 0) {
                ws->pres_started = 1;
            } else {
                can_async = 0;
            }
        }
    }

    ws->next_slot = (slot_idx + 1U) % ws->nslots;
    ws->present_count++;

    if (!can_async) {
        int rc = x11_do_present_slot(ws, slot_idx, fence_fd, 1, rects, n_rects);
        /* Also keep 20 Hz geometry poll active in sync modes (PUT_IMAGE / 1-frame resize storms) */
        uint64_t now = ugpu_now_ns();
        if (rc == 0 && now - ws->last_geom_ns >= 50000000ULL && ws->wd && ws->wd->conn) {
            ws->last_geom_ns = now;
            xcb_get_geometry_reply_t *geom = g_xcb.xcb_get_geometry_reply(
                ws->wd->conn, g_xcb.xcb_get_geometry(ws->wd->conn, ws->win), NULL);
            if (geom) {
                uint32_t gw = geom->width > 0 ? geom->width : 1U;
                uint32_t gh = geom->height > 0 ? geom->height : 1U;
                free(geom);
                atomic_store_explicit(&ws->obs_size, ((uint64_t)gw << 32) | (uint64_t)gh, memory_order_release);
            }
        }
        return rc;
    }

    pthread_mutex_lock(&ws->pres_mtx);
    while (ws->slot_busy[slot_idx] || ws->q_count >= UGPU_WSI_MAX_SLOTS) {
        if (ws->slot_busy[slot_idx] && ws->q_count == 0 && !ws->pres_active &&
            ws->last_shm_slot == (int)slot_idx) {
            ws->drain_last_req = 1;
            pthread_cond_signal(&ws->pres_cv);
        }
        pthread_cond_wait(&ws->pres_cv, &ws->pres_mtx);
    }
    ws->slot_busy[slot_idx] = 1;
    ws->q_slot[ws->q_tail] = slot_idx;
    ws->q_fence[ws->q_tail] = fence_fd;
    if (rects && n_rects > 0 && n_rects <= UGPU_WSI_MAX_DAMAGE_RECTS) {
        memcpy(ws->q_rects[ws->q_tail], rects, (size_t)n_rects * sizeof(wsi_rect_t));
        ws->q_nrects[ws->q_tail] = n_rects;
    } else {
        ws->q_nrects[ws->q_tail] = 0;
    }
    ws->q_tail = (ws->q_tail + 1U) % UGPU_WSI_MAX_SLOTS;
    ws->q_count++;
    pthread_cond_signal(&ws->pres_cv);
    pthread_mutex_unlock(&ws->pres_mtx);
    return 0;
}

int wsi_x11_present(wsi_surface_t *ws, uint32_t slot_idx, int fence_fd) {
    return wsi_x11_present_damage(ws, slot_idx, fence_fd, NULL, 0);
}

const char *wsi_x11_mode_name(wsi_surface_t *ws) {
    if (!ws) return "none";
    switch (ws->mode) {
    case X11_MODE_DRI3_DMABUF: return "DRI3_DMABUF";
    case X11_MODE_SHM_DMABUF:  return "MIT_SHM_DMABUF";
    case X11_MODE_SHM_MEMFD:   return "MIT_SHM_MEMFD";
    case X11_MODE_PUT_IMAGE:   return "XCB_PUT_IMAGE";
    default:                   return "UNINIT";
    }
}
