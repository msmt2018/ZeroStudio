/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
#define _GNU_SOURCE
#include "uproot_egl.h"
#include "wsi.h"

#include <errno.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

#define UGPU_MAX_DISPLAYS 16
#define UGPU_NUM_CONFIGS  11

typedef struct {
    int32_t id;
    int32_t r, g, b, a;
    int32_t depth, stencil;
    int32_t samples, sample_bufs;
    int32_t buffer_size;
    int32_t is_rgba32;
} ugpu_cfg_t;

static const ugpu_cfg_t g_cfg_table[UGPU_NUM_CONFIGS] = {
    /* 1: RGBA8888 + D24S8 on root 24-bit visual (matches Mesa 0x04 — required by Chromium/ANGLE X11!) */
    { 1, 8, 8, 8, 8, 24, 8, 0, 0, 32, 0 },
    /* 2: RGBA8888 + D24S8 on 32-bit ARGB visual (for transparent composited windows) */
    { 2, 8, 8, 8, 8, 24, 8, 0, 0, 32, 1 },
    /* 3: RGB888 (XRGB) + D24S8 on 24-bit visual */
    { 3, 8, 8, 8, 0, 24, 8, 0, 0, 24, 0 },
    /* 4: RGBA8888 + D16S0 on 24-bit visual */
    { 4, 8, 8, 8, 8, 16, 0, 0, 0, 32, 0 },
    /* 5: RGBA8888 + D16S0 on 32-bit visual */
    { 5, 8, 8, 8, 8, 16, 0, 0, 0, 32, 1 },
    /* 6: RGB888 + D16S0 on 24-bit visual */
    { 6, 8, 8, 8, 0, 16, 0, 0, 0, 24, 0 },
    /* 7: RGBA8888 + D0S0 on 24-bit visual */
    { 7, 8, 8, 8, 8,  0, 0, 0, 0, 32, 0 },
    /* 8: RGBA8888 + D0S0 on 32-bit visual */
    { 8, 8, 8, 8, 8,  0, 0, 0, 0, 32, 1 },
    /* 9: RGB888 + D0S0 on 24-bit visual */
    { 9, 8, 8, 8, 0,  0, 0, 0, 0, 24, 0 },
    /* 10: RGB565 + D16S0 */
    { 10, 5, 6, 5, 0, 16, 0, 0, 0, 16, 0 },
    /* 11: RGB565 + D0S0 */
    { 11, 5, 6, 5, 0,  0, 0, 0, 0, 16, 0 },
};

typedef struct ugpu_surface ugpu_surface_t;
typedef struct ugpu_context ugpu_context_t;

typedef struct {
    int               used;
    int               initialized;
    EGLenum           platform;
    void             *native_dpy;
    wsi_kind_t        wsi_kind;
    wsi_display_t    *wsi_dpy;
    uint32_t          visual24;
    uint32_t          visual32;
    int32_t           default_swap_interval;
    ugpu_caps_reply_t caps;
    int               caps_valid;
    char              ext_str[512];
    ugpu_surface_t   *surf_list;
    ugpu_context_t   *ctx_list;
} ugpu_display_t;

struct ugpu_surface {
    ugpu_display_t *dpy;
    uint32_t        host_id;
    int32_t         cfg_id;
    uint32_t        surf_type; /* 1=window, 2=pbuffer, 3=pixmap */
    uint32_t        width;
    uint32_t        height;
    int32_t         swap_interval;
    int32_t         swap_behavior;
    int32_t         buffer_age;
    uint32_t        last_ctx_id;
    uint32_t        last_vp_w;
    uint32_t        last_vp_h;
    wsi_surface_t  *wsi_surf;
    uint32_t        nslots;
    wsi_slot_t      slots[UGPU_WSI_MAX_SLOTS];
    int             bind_count;
    int             marked_destroy;
    ugpu_surface_t *next;
};

struct ugpu_context {
    ugpu_display_t     *dpy;
    uint32_t            host_id;
    int32_t             cfg_id;
    int32_t             client_major;
    int32_t             client_minor;
    int                 bind_count;
    int                 marked_destroy;
    ugpu_context_t     *next;
    ugpu_gl_ctx_state_t gl_state;
};

typedef struct {
    ugpu_ring_t     ring;
    int             connected;
    pid_t           owner_pid;
    EGLint          last_err;
    EGLenum         bound_api;
    ugpu_display_t *cur_dpy;
    ugpu_surface_t *cur_draw;
    ugpu_surface_t *cur_read;
    ugpu_context_t *cur_ctx;
} ugpu_tls_t;

static const __EGLapiExports *g_exports = NULL;
static __EGLvendorInfo       *g_vendor = NULL;
static pthread_mutex_t        g_dpy_mtx = PTHREAD_MUTEX_INITIALIZER;
static ugpu_display_t         g_displays[UGPU_MAX_DISPLAYS];
static pthread_key_t          g_tls_key;
static pthread_once_t         g_tls_once = PTHREAD_ONCE_INIT;

/* Dynamic dispatch indices registered by libglvnd via setDispatchIndex */
enum {
    DI_CREATE_IMAGE_KHR = 0,
    DI_DESTROY_IMAGE_KHR,
    DI_CREATE_SYNC_KHR,
    DI_DESTROY_SYNC_KHR,
    DI_CLIENT_WAIT_SYNC_KHR,
    DI_WAIT_SYNC_KHR,
    DI_GET_SYNC_ATTRIB_KHR,
    DI_SWAP_DAMAGE_KHR,
    DI_SWAP_DAMAGE_EXT,
    DI_QUERY_DMABUF_FMTS,
    DI_QUERY_DMABUF_MODS,
    DI_QUERY_DPY_ATTRIB_EXT,
    DI_COUNT
};
static int g_disp_idx[DI_COUNT] = { -1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1 };

static void release_ctx_ref(ugpu_ring_t *r, ugpu_context_t *ctx);
static void release_surf_ref(ugpu_ring_t *r, ugpu_surface_t *s);

static void tls_destructor(void *p) {
    ugpu_tls_t *t = (ugpu_tls_t *)p;
    if (!t) return;
    ugpu_context_t *oc = t->cur_ctx;
    ugpu_surface_t *od = t->cur_draw;
    ugpu_surface_t *or = t->cur_read;
    t->cur_ctx = NULL;
    t->cur_draw = NULL;
    t->cur_read = NULL;
    if (t->owner_pid == getpid()) {
        ugpu_ring_t *r = (t->connected && !t->ring.peer_dead) ? &t->ring : NULL;
        if (oc) release_ctx_ref(r, oc);
        if (od) release_surf_ref(r, od);
        if (or) release_surf_ref(r, or);
    }
    if (t->connected) {
        ugpu_ring_close(&t->ring);
        t->connected = 0;
    }
    free(t);
}

static void tls_key_init(void) {
    pthread_key_create(&g_tls_key, tls_destructor);
}

static ugpu_tls_t *get_tls(void) {
    pthread_once(&g_tls_once, tls_key_init);
    ugpu_tls_t *t = (ugpu_tls_t *)pthread_getspecific(g_tls_key);
    pid_t me = getpid();
    if (t && t->owner_pid != me) {
        /* Post-fork child: detach inherited ring without disturbing parent */
        if (t->connected) {
            ugpu_ring_close(&t->ring);
            t->connected = 0;
        }
        t->cur_dpy = NULL;
        t->cur_draw = NULL;
        t->cur_read = NULL;
        t->cur_ctx = NULL;
        t->owner_pid = me;
    }
    if (!t) {
        t = (ugpu_tls_t *)calloc(1, sizeof(*t));
        if (!t) return NULL;
        t->owner_pid = me;
        t->last_err = EGL_SUCCESS;
        t->bound_api = EGL_OPENGL_ES_API;
        pthread_setspecific(g_tls_key, t);
    }
    return t;
}

static void set_egl_error(EGLint err) {
    ugpu_tls_t *t = get_tls();
    if (t) t->last_err = err;
    if (g_exports && g_exports->setEGLError) g_exports->setEGLError(err);
}

static const char *gpu_sock_path(void) {
    const char *p = getenv("UPROOT_GPU_SOCK");
    if (p && p[0]) return p;
    return "/tmp/.uproot-gpu.sock";
}

static int connect_daemon_socket(void) {
    const char *sp = gpu_sock_path();
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (fd < 0) return -1;
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    size_t sp_len = strlen(sp);
    if (sp_len >= sizeof(addr.sun_path)) {
        close(fd);
        return -1;
    }
    memcpy(addr.sun_path, sp, sp_len + 1U);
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

static ugpu_ring_t *ensure_ring(void) {
    ugpu_tls_t *t = get_tls();
    if (!t) return NULL;
    if (t->connected && !t->ring.peer_dead) return &t->ring;
    if (t->connected) {
        ugpu_ring_close(&t->ring);
        t->connected = 0;
    }
    int fd = connect_daemon_socket();
    if (fd < 0) return NULL;
    ugpu_handshake_t hs;
    if (ugpu_ring_connect_guest(&t->ring, fd, &hs) != 0) {
        return NULL;
    }
    t->connected = 1;
    return &t->ring;
}

ugpu_ring_t *uproot_gles_ring(void) {
    ugpu_tls_t *t = get_tls();
    if (!t || !t->cur_ctx) return NULL;
    return ensure_ring();
}

ugpu_gl_ctx_state_t *uproot_gles_ctx_state(void) {
    ugpu_tls_t *t = get_tls();
    if (!t || !t->cur_ctx) return NULL;
    return &t->cur_ctx->gl_state;
}

static int is_valid_display(EGLDisplay dpy) {
    if (!dpy) return 0;
    for (int i = 0; i < UGPU_MAX_DISPLAYS; i++) {
        if (g_displays[i].used && (EGLDisplay)&g_displays[i] == dpy) return 1;
    }
    return 0;
}

static const ugpu_cfg_t *cfg_from_handle(EGLConfig cfg) {
    uintptr_t idx = (uintptr_t)cfg;
    if (idx >= 1 && idx <= UGPU_NUM_CONFIGS) return &g_cfg_table[idx - 1];
    return NULL;
}

static EGLConfig handle_from_cfg_id(int32_t id) {
    if (id >= 1 && id <= UGPU_NUM_CONFIGS) return (EGLConfig)(uintptr_t)id;
    return NULL;
}

/* ---- EGL Vendor Entrypoints ---- */

static EGLDisplay uproot_egl_get_platform_display(EGLenum platform, void *nativeDisplay,
                                                  const EGLAttrib *attrib_list) {
    (void)attrib_list;

    /* Reject platforms we don't own (GBM, Device) so Mesa handles them cleanly */
    if (platform == EGL_PLATFORM_GBM_KHR || platform == EGL_PLATFORM_DEVICE_EXT) {
        return EGL_NO_DISPLAY;
    }

    /* Check if host uproot-gpud is actually reachable; if not, fall through cleanly to Mesa! */
    if (!ensure_ring()) {
        return EGL_NO_DISPLAY;
    }

    wsi_kind_t kind = WSI_KIND_SURFACELESS;
    if (platform == EGL_PLATFORM_X11_KHR || platform == EGL_PLATFORM_XCB_EXT) {
        kind = WSI_KIND_X11;
    } else if (platform == EGL_PLATFORM_WAYLAND_KHR) {
        kind = WSI_KIND_WAYLAND;
    } else if (platform == EGL_PLATFORM_SURFACELESS_MESA) {
        kind = WSI_KIND_SURFACELESS;
    } else if (platform == EGL_NONE) {
        /* EGL_DEFAULT_DISPLAY: auto-select X11 -> Wayland -> Surfaceless */
        const char *env_d = getenv("DISPLAY");
        const char *env_w = getenv("WAYLAND_DISPLAY");
        if (env_d && env_d[0]) kind = WSI_KIND_X11;
        else if (env_w && env_w[0]) kind = WSI_KIND_WAYLAND;
        else kind = WSI_KIND_SURFACELESS;
    } else {
        return EGL_NO_DISPLAY;
    }

    pthread_mutex_lock(&g_dpy_mtx);
    for (int i = 0; i < UGPU_MAX_DISPLAYS; i++) {
        if (g_displays[i].used && g_displays[i].platform == platform &&
            g_displays[i].native_dpy == nativeDisplay) {
            pthread_mutex_unlock(&g_dpy_mtx);
            return (EGLDisplay)&g_displays[i];
        }
    }

    int slot = -1;
    for (int i = 0; i < UGPU_MAX_DISPLAYS; i++) {
        if (!g_displays[i].used) { slot = i; break; }
    }
    if (slot < 0) {
        pthread_mutex_unlock(&g_dpy_mtx);
        return EGL_NO_DISPLAY;
    }

    wsi_display_t *wd = NULL;
    uint32_t vis24 = 0, vis32 = 0;
    if (kind == WSI_KIND_X11) {
        wd = wsi_x11_open_display(platform, nativeDisplay, &vis24, &vis32);
        if (!wd) {
            if (platform == EGL_NONE) {
                /* Fallback to surfaceless if $DISPLAY was stale */
                kind = WSI_KIND_SURFACELESS;
            } else {
                pthread_mutex_unlock(&g_dpy_mtx);
                return EGL_NO_DISPLAY;
            }
        }
    } else if (kind == WSI_KIND_WAYLAND) {
        wd = wsi_wl_open_display(nativeDisplay);
        if (!wd) {
            if (platform == EGL_NONE) {
                kind = WSI_KIND_SURFACELESS;
            } else {
                pthread_mutex_unlock(&g_dpy_mtx);
                return EGL_NO_DISPLAY;
            }
        }
    }

    ugpu_display_t *d = &g_displays[slot];
    memset(d, 0, sizeof(*d));
    d->used = 1;
    d->platform = platform;
    d->native_dpy = nativeDisplay;
    d->wsi_kind = kind;
    d->wsi_dpy = wd;
    d->visual24 = vis24;
    d->visual32 = vis32;
    d->default_swap_interval = 1;
    pthread_mutex_unlock(&g_dpy_mtx);
    if (getenv("UPROOT_GPU_DEBUG")) {
        fprintf(stderr, "[uproot_egl] getPlatformDisplay platform=0x%x native=%p -> kind=%d wd=%p vis24=0x%x vis32=0x%x\n",
                platform, nativeDisplay, (int)kind, (void *)wd, vis24, vis32);
    }
    return (EGLDisplay)d;
}

static EGLDisplay uproot_eglGetDisplay(EGLNativeDisplayType display_id) {
    return uproot_egl_get_platform_display(EGL_NONE, (void *)display_id, NULL);
}

static EGLDisplay uproot_eglGetPlatformDisplay(EGLenum platform, void *native_display, const EGLAttrib *attrib_list) {
    return uproot_egl_get_platform_display(platform, native_display, attrib_list);
}

static EGLDisplay uproot_eglGetPlatformDisplayEXT(EGLenum platform, void *native_display, const EGLint *attrib_list) {
    (void)attrib_list;
    return uproot_egl_get_platform_display(platform, native_display, NULL);
}

static EGLBoolean uproot_eglInitialize(EGLDisplay dpy, EGLint *major, EGLint *minor) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    ugpu_display_t *d = (ugpu_display_t *)dpy;
    ugpu_ring_t *r = ensure_ring();
    if (!r) { set_egl_error(EGL_NOT_INITIALIZED); return EGL_FALSE; }

    if (!d->caps_valid) {
        const void *rep = NULL;
        uint32_t rlen = 0;
        if (ugpu_guest_call_sync(r, UGPU_OP_GET_CAPS, 0, NULL, 0, NULL, 0,
                                 &rep, &rlen, NULL, 0, NULL) != 0 ||
            rlen < sizeof(ugpu_caps_reply_t)) {
            set_egl_error(EGL_NOT_INITIALIZED);
            return EGL_FALSE;
        }
        memcpy(&d->caps, rep, sizeof(d->caps));
        d->caps_valid = 1;
        snprintf(d->ext_str, sizeof(d->ext_str),
                 "EGL_KHR_surfaceless_context EGL_KHR_create_context EGL_KHR_config_attribs "
                 "EGL_KHR_image_base EGL_KHR_image EGL_KHR_gl_texture_2D_image "
                 "EGL_EXT_image_dma_buf_import EGL_EXT_image_dma_buf_import_modifiers "
                 "EGL_EXT_device_query "
                 "EGL_KHR_fence_sync EGL_KHR_wait_sync EGL_KHR_get_all_proc_addresses "
                 "EGL_KHR_swap_buffers_with_damage EGL_EXT_swap_buffers_with_damage "
                 "EGL_EXT_buffer_age EGL_EXT_create_context_robustness");
    }

    d->initialized = 1;
    if (major) *major = 1;
    if (minor) *minor = 5;
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static void destroy_context_now(ugpu_ring_t *r, ugpu_context_t *ctx) {
    if (!ctx) return;
    if (r && ctx->host_id) {
        (void)ugpu_guest_call_sync(r, UGPU_OP_EGL_DESTROY_CONTEXT, 0,
                                   &ctx->host_id, sizeof(ctx->host_id), NULL, 0, NULL, NULL, NULL, 0, NULL);
    }
    uproot_gles_state_free(&ctx->gl_state);
    free(ctx);
}

static void destroy_surface_now(ugpu_ring_t *r, ugpu_surface_t *s) {
    if (!s) return;
    /* Drain async X11 present thread BEFORE host cancels/closes persistent ready_efds & AHBs */
    if (s->wsi_surf && s->dpy->wsi_kind == WSI_KIND_X11) {
        wsi_x11_flush_sync(s->wsi_surf);
    }
    if (r && s->host_id) {
        (void)ugpu_guest_call_sync(r, UGPU_OP_EGL_DESTROY_SURFACE, 0,
                                   &s->host_id, sizeof(s->host_id), NULL, 0, NULL, NULL, NULL, 0, NULL);
    }
    if (s->wsi_surf) {
        if (s->dpy->wsi_kind == WSI_KIND_X11) wsi_x11_destroy_surface(s->wsi_surf);
        else if (s->dpy->wsi_kind == WSI_KIND_WAYLAND) wsi_wl_destroy_surface(s->wsi_surf);
    }
    for (uint32_t i = 0; i < s->nslots; i++) {
        if (s->slots[i].fd >= 0) close(s->slots[i].fd);
        if (s->slots[i].ready_efd >= 0) close(s->slots[i].ready_efd);
    }
    free(s);
}

static void unlink_ctx_locked(ugpu_display_t *d, ugpu_context_t *ctx) {
    if (!d || !ctx) return;
    ugpu_context_t **pp = &d->ctx_list;
    while (*pp) {
        if (*pp == ctx) { *pp = ctx->next; ctx->next = NULL; return; }
        pp = &(*pp)->next;
    }
}

static void unlink_surf_locked(ugpu_display_t *d, ugpu_surface_t *s) {
    if (!d || !s) return;
    ugpu_surface_t **pp = &d->surf_list;
    while (*pp) {
        if (*pp == s) { *pp = s->next; s->next = NULL; return; }
        pp = &(*pp)->next;
    }
}

static void release_ctx_ref(ugpu_ring_t *r, ugpu_context_t *ctx) {
    if (!ctx) return;
    int do_free = 0;
    pthread_mutex_lock(&g_dpy_mtx);
    if (ctx->bind_count > 0) ctx->bind_count--;
    if (ctx->bind_count == 0 && ctx->marked_destroy) {
        unlink_ctx_locked(ctx->dpy, ctx);
        do_free = 1;
    }
    pthread_mutex_unlock(&g_dpy_mtx);
    if (do_free) destroy_context_now(r, ctx);
}

static void release_surf_ref(ugpu_ring_t *r, ugpu_surface_t *s) {
    if (!s) return;
    int do_free = 0;
    pthread_mutex_lock(&g_dpy_mtx);
    if (s->bind_count > 0) s->bind_count--;
    if (s->bind_count == 0 && s->marked_destroy) {
        unlink_surf_locked(s->dpy, s);
        do_free = 1;
    }
    pthread_mutex_unlock(&g_dpy_mtx);
    if (do_free) destroy_surface_now(r, s);
}

static EGLBoolean uproot_eglTerminate(EGLDisplay dpy) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    ugpu_display_t *d = (ugpu_display_t *)dpy;
    ugpu_context_t *dead_ctxs = NULL;
    ugpu_surface_t *dead_surfs = NULL;

    pthread_mutex_lock(&g_dpy_mtx);
    d->initialized = 0;
    ugpu_context_t **cp = &d->ctx_list;
    while (*cp) {
        ugpu_context_t *c = *cp;
        c->marked_destroy = 1;
        if (c->bind_count == 0) {
            *cp = c->next;
            c->next = dead_ctxs;
            dead_ctxs = c;
        } else {
            cp = &c->next;
        }
    }
    ugpu_surface_t **sp = &d->surf_list;
    while (*sp) {
        ugpu_surface_t *s = *sp;
        s->marked_destroy = 1;
        if (s->bind_count == 0) {
            *sp = s->next;
            s->next = dead_surfs;
            dead_surfs = s;
        } else {
            sp = &s->next;
        }
    }
    pthread_mutex_unlock(&g_dpy_mtx);

    ugpu_ring_t *r = ensure_ring();
    while (dead_ctxs) {
        ugpu_context_t *nx = dead_ctxs->next;
        destroy_context_now(r, dead_ctxs);
        dead_ctxs = nx;
    }
    while (dead_surfs) {
        ugpu_surface_t *nx = dead_surfs->next;
        destroy_surface_now(r, dead_surfs);
        dead_surfs = nx;
    }
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static const char *uproot_eglQueryString(EGLDisplay dpy, EGLint name) {
    if (dpy == EGL_NO_DISPLAY) {
        if (name == EGL_VERSION) {
            set_egl_error(EGL_SUCCESS);
            return "1.5";
        }
        if (name == EGL_EXTENSIONS) {
            set_egl_error(EGL_SUCCESS);
            return "EGL_EXT_client_extensions EGL_EXT_platform_base "
                   "EGL_EXT_device_base EGL_EXT_device_query "
                   "EGL_KHR_platform_x11 EGL_EXT_platform_x11 EGL_EXT_platform_xcb "
                   "EGL_KHR_platform_wayland EGL_EXT_platform_wayland "
                   "EGL_MESA_platform_surfaceless EGL_KHR_client_get_all_proc_addresses";
        }
        set_egl_error(EGL_BAD_DISPLAY);
        return NULL;
    }
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return NULL; }
    ugpu_display_t *d = (ugpu_display_t *)dpy;
    if (!d->initialized) { set_egl_error(EGL_NOT_INITIALIZED); return NULL; }
    set_egl_error(EGL_SUCCESS);
    switch (name) {
    case EGL_VENDOR:      return "uProot-GPU";
    case EGL_VERSION:     return "1.5 uProot-GPU";
    case EGL_CLIENT_APIS: return "OpenGL_ES";
    case EGL_EXTENSIONS:  return d->ext_str;
    default:
        set_egl_error(EGL_BAD_PARAMETER);
        return NULL;
    }
}

static EGLint get_cfg_attr_val(const ugpu_display_t *d, const ugpu_cfg_t *c, EGLint attr) {
    int32_t rend = EGL_OPENGL_ES2_BIT;
    if (d && (d->caps.host_caps & UGPU_CAP_GLES3)) rend |= EGL_OPENGL_ES3_BIT;

    switch (attr) {
    case EGL_CONFIG_ID:           return c->id;
    case EGL_BUFFER_SIZE:         return c->buffer_size;
    case EGL_RED_SIZE:            return c->r;
    case EGL_GREEN_SIZE:          return c->g;
    case EGL_BLUE_SIZE:           return c->b;
    case EGL_ALPHA_SIZE:          return c->a;
    case EGL_DEPTH_SIZE:          return c->depth;
    case EGL_STENCIL_SIZE:        return c->stencil;
    case EGL_SAMPLES:             return c->samples;
    case EGL_SAMPLE_BUFFERS:      return c->sample_bufs;
    case EGL_SURFACE_TYPE:        return EGL_WINDOW_BIT | EGL_PBUFFER_BIT | EGL_PIXMAP_BIT;
    case EGL_RENDERABLE_TYPE:     return rend;
    case EGL_CONFORMANT:          return rend;
    case EGL_COLOR_BUFFER_TYPE:   return EGL_RGB_BUFFER;
    case EGL_CONFIG_CAVEAT:       return EGL_NONE;
    case EGL_LEVEL:               return 0;
    case EGL_LUMINANCE_SIZE:      return 0;
    case EGL_ALPHA_MASK_SIZE:     return 0;
    case EGL_MAX_PBUFFER_WIDTH:   return d && d->caps.max_texture_size ? (EGLint)d->caps.max_texture_size : 4096;
    case EGL_MAX_PBUFFER_HEIGHT:  return d && d->caps.max_texture_size ? (EGLint)d->caps.max_texture_size : 4096;
    case EGL_MAX_PBUFFER_PIXELS:  return 4096 * 4096;
    case EGL_NATIVE_RENDERABLE:   return EGL_TRUE;
    case EGL_NATIVE_VISUAL_ID:
        if (d && d->wsi_kind == WSI_KIND_X11)
            return (EGLint)(c->is_rgba32 && d->visual32 ? d->visual32 : d->visual24);
        return 0;
    case EGL_NATIVE_VISUAL_TYPE:  return (d && d->wsi_kind == WSI_KIND_X11) ? 4 /* TrueColor */ : EGL_NONE;
    case EGL_TRANSPARENT_TYPE:    return EGL_NONE;
    case EGL_TRANSPARENT_RED_VALUE:
    case EGL_TRANSPARENT_GREEN_VALUE:
    case EGL_TRANSPARENT_BLUE_VALUE: return 0;
    case EGL_BIND_TO_TEXTURE_RGB:  return EGL_TRUE;
    case EGL_BIND_TO_TEXTURE_RGBA: return EGL_TRUE;
    case EGL_MIN_SWAP_INTERVAL:   return 0;
    case EGL_MAX_SWAP_INTERVAL:   return 4;
    default:                      return EGL_NONE;
    }
}

static EGLBoolean uproot_eglGetConfigAttrib(EGLDisplay dpy, EGLConfig config, EGLint attribute, EGLint *value) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    const ugpu_cfg_t *c = cfg_from_handle(config);
    if (!c) { set_egl_error(EGL_BAD_CONFIG); return EGL_FALSE; }
    if (!value) { set_egl_error(EGL_BAD_PARAMETER); return EGL_FALSE; }
    *value = get_cfg_attr_val((const ugpu_display_t *)dpy, c, attribute);
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLBoolean uproot_eglGetConfigs(EGLDisplay dpy, EGLConfig *configs, EGLint config_size, EGLint *num_config) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    if (!num_config) { set_egl_error(EGL_BAD_PARAMETER); return EGL_FALSE; }
    if (!configs) {
        *num_config = UGPU_NUM_CONFIGS;
        set_egl_error(EGL_SUCCESS);
        return EGL_TRUE;
    }
    EGLint n = config_size < UGPU_NUM_CONFIGS ? config_size : UGPU_NUM_CONFIGS;
    for (EGLint i = 0; i < n; i++) configs[i] = handle_from_cfg_id(g_cfg_table[i].id);
    *num_config = n;
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static int cfg_matches(const ugpu_display_t *d, const ugpu_cfg_t *c, const EGLint *attribs) {
    if (!attribs) return 1;
    for (int i = 0; attribs[i] != EGL_NONE; i += 2) {
        EGLint k = attribs[i];
        EGLint v = attribs[i + 1];
        if (v == EGL_DONT_CARE) continue;
        EGLint cv = get_cfg_attr_val(d, c, k);
        switch (k) {
        case EGL_RED_SIZE:
        case EGL_GREEN_SIZE:
        case EGL_BLUE_SIZE:
        case EGL_ALPHA_SIZE:
        case EGL_DEPTH_SIZE:
        case EGL_STENCIL_SIZE:
        case EGL_BUFFER_SIZE:
        case EGL_SAMPLES:
        case EGL_SAMPLE_BUFFERS:
            if (cv < v) return 0;
            break;
        case EGL_SURFACE_TYPE:
        case EGL_RENDERABLE_TYPE:
        case EGL_CONFORMANT:
            if ((cv & v) != v) return 0;
            break;
        case EGL_CONFIG_ID:
        case EGL_COLOR_BUFFER_TYPE:
        case EGL_CONFIG_CAVEAT:
        case EGL_TRANSPARENT_TYPE:
        case EGL_LEVEL:
            if (cv != v) return 0;
            break;
        case EGL_NATIVE_VISUAL_ID:
            if (v != 0 && cv != 0 && cv != v) return 0;
            break;
        default:
            break;
        }
    }
    return 1;
}

static EGLBoolean uproot_eglChooseConfig(EGLDisplay dpy, const EGLint *attrib_list,
                                         EGLConfig *configs, EGLint config_size, EGLint *num_config) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    if (!num_config) { set_egl_error(EGL_BAD_PARAMETER); return EGL_FALSE; }
    const ugpu_display_t *d = (const ugpu_display_t *)dpy;

    EGLint found = 0;
    for (int i = 0; i < UGPU_NUM_CONFIGS; i++) {
        if (cfg_matches(d, &g_cfg_table[i], attrib_list)) {
            if (configs && found < config_size) {
                configs[found] = handle_from_cfg_id(g_cfg_table[i].id);
            }
            found++;
        }
    }
    if (configs && found > config_size) found = config_size;
    if (found == 0 && getenv("UPROOT_GPU_DEBUG")) {
        fprintf(stderr, "[uproot_egl] ChooseConfig found=0/%d dpy_wsi=%d v24=0x%x v32=0x%x attrs:",
                (int)config_size, (int)d->wsi_kind, d->visual24, d->visual32);
        if (attrib_list) {
            for (int i = 0; attrib_list[i] != EGL_NONE; i += 2) {
                fprintf(stderr, " 0x%x=0x%x", attrib_list[i], attrib_list[i + 1]);
            }
        }
        fprintf(stderr, "\n");
    }
    *num_config = found;
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLSurface create_surface_common(EGLDisplay dpy, EGLConfig config,
                                        uint32_t surf_type, uintptr_t native_win,
                                        uint32_t req_w, uint32_t req_h) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_NO_SURFACE; }
    ugpu_display_t *d = (ugpu_display_t *)dpy;
    if (!d->initialized) { set_egl_error(EGL_NOT_INITIALIZED); return EGL_NO_SURFACE; }
    const ugpu_cfg_t *c = cfg_from_handle(config);
    if (!c) { set_egl_error(EGL_BAD_CONFIG); return EGL_NO_SURFACE; }
    ugpu_ring_t *r = ensure_ring();
    if (!r) { set_egl_error(EGL_BAD_ALLOC); return EGL_NO_SURFACE; }

    wsi_surface_t *ws = NULL;
    uint32_t w = req_w > 0 ? req_w : 256U;
    uint32_t h = req_h > 0 ? req_h : 256U;
    if (surf_type == 1U && native_win != 0) {
        if (d->wsi_kind == WSI_KIND_X11 && d->wsi_dpy) {
            ws = wsi_x11_create_surface(d->wsi_dpy, native_win, &w, &h);
            if (!ws) { set_egl_error(EGL_BAD_NATIVE_WINDOW); return EGL_NO_SURFACE; }
        } else if (d->wsi_kind == WSI_KIND_WAYLAND && d->wsi_dpy) {
            ws = wsi_wl_create_surface(d->wsi_dpy, native_win, &w, &h);
            if (!ws) { set_egl_error(EGL_BAD_NATIVE_WINDOW); return EGL_NO_SURFACE; }
        }
    }

    ugpu_egl_create_surf_req_t req;
    memset(&req, 0, sizeof(req));
    req.config_id = (uint32_t)c->id;
    req.width = w;
    req.height = h;
    req.surf_type = surf_type;
    req.depth_bits = (uint32_t)c->depth;
    req.stencil_bits = (uint32_t)c->stencil;
    req.samples = (uint32_t)c->samples;

    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    int fds[UGPU_WSI_MAX_SLOTS * 2];
    for (int i = 0; i < UGPU_WSI_MAX_SLOTS * 2; i++) fds[i] = -1;
    int nfds = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_EGL_CREATE_SURFACE, UGPU_FLAG_EXPECT_FDS,
                             &req, sizeof(req), NULL, 0,
                             &rep_p, &rep_len, fds, UGPU_WSI_MAX_SLOTS * 2, &nfds) != 0 ||
        rep_len < sizeof(ugpu_egl_create_surf_rep_t)) {
        for (int i = 0; i < nfds; i++) if (fds[i] >= 0) close(fds[i]);
        if (ws) {
            if (d->wsi_kind == WSI_KIND_X11) wsi_x11_destroy_surface(ws);
            else if (d->wsi_kind == WSI_KIND_WAYLAND) wsi_wl_destroy_surface(ws);
        }
        set_egl_error(EGL_BAD_ALLOC);
        return EGL_NO_SURFACE;
    }

    ugpu_egl_create_surf_rep_t rep;
    memcpy(&rep, rep_p, sizeof(rep));
    if (rep.egl_err != EGL_SUCCESS || rep.surf_id == 0) {
        for (int i = 0; i < nfds; i++) if (fds[i] >= 0) close(fds[i]);
        if (ws) {
            if (d->wsi_kind == WSI_KIND_X11) wsi_x11_destroy_surface(ws);
            else if (d->wsi_kind == WSI_KIND_WAYLAND) wsi_wl_destroy_surface(ws);
        }
        set_egl_error((EGLint)rep.egl_err);
        return EGL_NO_SURFACE;
    }

    ugpu_surface_t *s = (ugpu_surface_t *)calloc(1, sizeof(*s));
    if (!s) {
        for (int i = 0; i < nfds; i++) if (fds[i] >= 0) close(fds[i]);
        set_egl_error(EGL_BAD_ALLOC);
        return EGL_NO_SURFACE;
    }
    s->dpy = d;
    s->host_id = rep.surf_id;
    s->cfg_id = c->id;
    s->surf_type = surf_type;
    s->width = rep.width;
    s->height = rep.height;
    s->last_vp_w = rep.width;
    s->last_vp_h = rep.height;
    s->swap_interval = d->default_swap_interval;
    s->swap_behavior = EGL_BUFFER_DESTROYED;
    s->wsi_surf = ws;
    uint32_t nslots = rep.num_slots > 0 ? rep.num_slots : (uint32_t)nfds;
    if (nslots > UGPU_WSI_MAX_SLOTS) nslots = UGPU_WSI_MAX_SLOTS;
    if (nslots > (uint32_t)nfds) nslots = (uint32_t)nfds;
    int has_efds = (nslots > 0 && (uint32_t)nfds >= nslots * 2U);
    s->nslots = nslots;
    for (int i = 0; i < UGPU_WSI_MAX_SLOTS; i++) {
        s->slots[i].fd = -1;
        s->slots[i].ready_efd = -1;
    }
    for (uint32_t i = 0; i < nslots; i++) {
        s->slots[i].fd = fds[i];
        s->slots[i].ready_efd = has_efds ? fds[nslots + i] : -1;
        s->slots[i].stride = rep.stride;
        s->slots[i].buf_size = rep.buf_size;
        s->slots[i].backing_type = rep.backing_type;
    }
    uint32_t used_fds = has_efds ? (nslots * 2U) : nslots;
    for (int i = (int)used_fds; i < nfds; i++) {
        if (fds[i] >= 0) close(fds[i]);
    }
    if (ws && nslots > 0) {
        if (d->wsi_kind == WSI_KIND_X11) {
            wsi_x11_set_slots(ws, s->width, s->height, s->slots, s->nslots);
            for (uint32_t i = 0; i < nslots; i++) { s->slots[i].fd = -1; s->slots[i].ready_efd = -1; }
        } else if (d->wsi_kind == WSI_KIND_WAYLAND) {
            wsi_wl_set_slots(ws, s->width, s->height, s->slots, s->nslots);
            for (uint32_t i = 0; i < nslots; i++) { s->slots[i].fd = -1; s->slots[i].ready_efd = -1; }
        }
    }

    pthread_mutex_lock(&g_dpy_mtx);
    s->next = d->surf_list;
    d->surf_list = s;
    pthread_mutex_unlock(&g_dpy_mtx);

    set_egl_error(EGL_SUCCESS);
    return (EGLSurface)s;
}

static EGLSurface uproot_eglCreateWindowSurface(EGLDisplay dpy, EGLConfig config,
                                                EGLNativeWindowType win, const EGLint *attrib_list) {
    (void)attrib_list;
    return create_surface_common(dpy, config, 1U, (uintptr_t)win, 0, 0);
}

static EGLSurface uproot_eglCreatePlatformWindowSurface(EGLDisplay dpy, EGLConfig config,
                                                        void *native_window, const EGLAttrib *attrib_list) {
    (void)attrib_list;
    /* Per EGL_EXT_platform_x11, native_window is pointer to Window (uint32_t*) on X11,
     * whereas on Wayland native_window IS struct wl_egl_window* directly! */
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_NO_SURFACE; }
    ugpu_display_t *d = (ugpu_display_t *)dpy;
    uintptr_t win_val = (uintptr_t)native_window;
    if (d->wsi_kind == WSI_KIND_X11 && native_window != NULL) {
        win_val = (uintptr_t)(*(const uint32_t *)native_window);
    }
    return create_surface_common(dpy, config, 1U, win_val, 0, 0);
}

static EGLSurface uproot_eglCreatePbufferSurface(EGLDisplay dpy, EGLConfig config, const EGLint *attrib_list) {
    uint32_t w = 1, h = 1;
    if (attrib_list) {
        for (int i = 0; attrib_list[i] != EGL_NONE; i += 2) {
            if (attrib_list[i] == EGL_WIDTH && attrib_list[i + 1] > 0) w = (uint32_t)attrib_list[i + 1];
            else if (attrib_list[i] == EGL_HEIGHT && attrib_list[i + 1] > 0) h = (uint32_t)attrib_list[i + 1];
        }
    }
    return create_surface_common(dpy, config, 2U, 0, w, h);
}

static EGLSurface uproot_eglCreatePixmapSurface(EGLDisplay dpy, EGLConfig config,
                                                EGLNativePixmapType pixmap, const EGLint *attrib_list) {
    (void)attrib_list;
    return create_surface_common(dpy, config, 3U, (uintptr_t)pixmap, 256, 256);
}

static EGLSurface uproot_eglCreatePlatformPixmapSurface(EGLDisplay dpy, EGLConfig config,
                                                        void *native_pixmap, const EGLAttrib *attrib_list) {
    (void)attrib_list;
    return create_surface_common(dpy, config, 3U, (uintptr_t)native_pixmap, 256, 256);
}

static EGLSurface uproot_eglCreatePbufferFromClientBuffer(EGLDisplay dpy, EGLenum buftype,
                                                          EGLClientBuffer buffer, EGLConfig config,
                                                          const EGLint *attrib_list) {
    (void)buftype; (void)buffer;
    return uproot_eglCreatePbufferSurface(dpy, config, attrib_list);
}

static EGLBoolean uproot_eglDestroySurface(EGLDisplay dpy, EGLSurface surface) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    ugpu_display_t *d = (ugpu_display_t *)dpy;
    ugpu_surface_t *s = (ugpu_surface_t *)surface;
    if (!s) { set_egl_error(EGL_BAD_SURFACE); return EGL_FALSE; }

    /* EGL 1.5 §3.5.5: if surface is current to any thread, mark for deletion and
     * defer actual destruction + free until it is unbound by eglMakeCurrent/ReleaseThread! */
    int found = 0, do_free = 0;
    pthread_mutex_lock(&g_dpy_mtx);
    for (ugpu_surface_t *it = d->surf_list; it; it = it->next) {
        if (it == s) { found = 1; break; }
    }
    if (!found || s->marked_destroy) {
        pthread_mutex_unlock(&g_dpy_mtx);
        set_egl_error(EGL_BAD_SURFACE);
        return EGL_FALSE;
    }
    s->marked_destroy = 1;
    if (s->bind_count == 0) {
        unlink_surf_locked(d, s);
        do_free = 1;
    }
    pthread_mutex_unlock(&g_dpy_mtx);

    if (do_free) destroy_surface_now(ensure_ring(), s);
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static void resize_surface_if_needed(ugpu_ring_t *r, ugpu_surface_t *s, uint32_t nw, uint32_t nh);

static EGLBoolean uproot_eglQuerySurface(EGLDisplay dpy, EGLSurface surface, EGLint attribute, EGLint *value) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    ugpu_surface_t *s = (ugpu_surface_t *)surface;
    if (!s || !value) { set_egl_error(EGL_BAD_SURFACE); return EGL_FALSE; }

    if (s->wsi_surf && (attribute == EGL_WIDTH || attribute == EGL_HEIGHT)) {
        uint32_t nw = s->width, nh = s->height;
        int got = 0;
        if (s->dpy->wsi_kind == WSI_KIND_X11)
            got = (wsi_x11_query_size(s->wsi_surf, &nw, &nh) == 0);
        else if (s->dpy->wsi_kind == WSI_KIND_WAYLAND)
            got = (wsi_wl_query_size(s->wsi_surf, &nw, &nh) == 0);
        if (got && (nw != s->width || nh != s->height)) {
            ugpu_ring_t *r = ensure_ring();
            if (r) resize_surface_if_needed(r, s, nw, nh);
        }
    }

    switch (attribute) {
    case EGL_CONFIG_ID:            *value = s->cfg_id; break;
    case EGL_WIDTH:                *value = (EGLint)s->width; break;
    case EGL_HEIGHT:               *value = (EGLint)s->height; break;
    case EGL_RENDER_BUFFER:        *value = EGL_BACK_BUFFER; break;
    case EGL_SWAP_BEHAVIOR:        *value = s->swap_behavior; break;
    case EGL_BUFFER_AGE_EXT:       *value = s->buffer_age; break;
    case EGL_TEXTURE_FORMAT:       *value = EGL_NO_TEXTURE; break;
    case EGL_TEXTURE_TARGET:       *value = EGL_NO_TEXTURE; break;
    case EGL_MIPMAP_TEXTURE:       *value = EGL_FALSE; break;
    case EGL_MIPMAP_LEVEL:         *value = 0; break;
    case EGL_LARGEST_PBUFFER:      *value = EGL_FALSE; break;
    case EGL_HORIZONTAL_RESOLUTION:*value = -1; break;
    case EGL_VERTICAL_RESOLUTION:  *value = -1; break;
    case EGL_PIXEL_ASPECT_RATIO:   *value = -1; break;
    case EGL_MULTISAMPLE_RESOLVE:  *value = EGL_MULTISAMPLE_RESOLVE_DEFAULT; break;
    default:
        set_egl_error(EGL_BAD_ATTRIBUTE);
        return EGL_FALSE;
    }
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLBoolean uproot_eglSurfaceAttrib(EGLDisplay dpy, EGLSurface surface, EGLint attribute, EGLint value) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    ugpu_surface_t *s = (ugpu_surface_t *)surface;
    if (!s) { set_egl_error(EGL_BAD_SURFACE); return EGL_FALSE; }
    if (attribute == EGL_SWAP_BEHAVIOR) {
        if (value == EGL_BUFFER_PRESERVED) {
            /* Configs do not advertise EGL_SWAP_BEHAVIOR_PRESERVED_BIT; keep DESTROYED per EGL 1.5 */
            set_egl_error(EGL_BAD_MATCH);
            return EGL_FALSE;
        }
        s->swap_behavior = value;
    }
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLBoolean uproot_eglBindAPI(EGLenum api) {
    if (api != EGL_OPENGL_ES_API && api != EGL_OPENGL_API) {
        set_egl_error(EGL_BAD_PARAMETER);
        return EGL_FALSE;
    }
    ugpu_tls_t *t = get_tls();
    if (t) t->bound_api = api;
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLenum uproot_eglQueryAPI(void) {
    ugpu_tls_t *t = get_tls();
    return t ? t->bound_api : EGL_OPENGL_ES_API;
}

static EGLContext uproot_eglCreateContext(EGLDisplay dpy, EGLConfig config,
                                          EGLContext share_context, const EGLint *attrib_list) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_NO_CONTEXT; }
    ugpu_display_t *d = (ugpu_display_t *)dpy;
    if (!d->initialized) { set_egl_error(EGL_NOT_INITIALIZED); return EGL_NO_CONTEXT; }

    /* Support EGL_KHR_no_config_context (config == NULL) cleanly too */
    const ugpu_cfg_t *c = config ? cfg_from_handle(config) : &g_cfg_table[0];
    if (!c) { set_egl_error(EGL_BAD_CONFIG); return EGL_NO_CONTEXT; }

    ugpu_tls_t *t = get_tls();
    if (t && t->bound_api == EGL_OPENGL_API) {
        set_egl_error(EGL_BAD_MATCH);
        return EGL_NO_CONTEXT;
    }

    uint32_t major = 2, minor = 0;
    if (attrib_list) {
        for (int i = 0; attrib_list[i] != EGL_NONE; i += 2) {
            if (attrib_list[i] == EGL_CONTEXT_CLIENT_VERSION) major = (uint32_t)attrib_list[i + 1];
            else if (attrib_list[i] == EGL_CONTEXT_MINOR_VERSION) minor = (uint32_t)attrib_list[i + 1];
        }
    }
    if (major < 2) major = 2;

    ugpu_ring_t *r = ensure_ring();
    if (!r) { set_egl_error(EGL_BAD_ALLOC); return EGL_NO_CONTEXT; }

    ugpu_egl_create_ctx_req_t req;
    memset(&req, 0, sizeof(req));
    req.config_id = (uint32_t)c->id;
    req.share_ctx_id = share_context ? ((ugpu_context_t *)share_context)->host_id : 0U;
    req.client_major = major;
    req.client_minor = minor;

    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_EGL_CREATE_CONTEXT, 0, &req, sizeof(req),
                             NULL, 0, &rep_p, &rep_len, NULL, 0, NULL) != 0 ||
        rep_len < sizeof(ugpu_egl_create_ctx_rep_t)) {
        set_egl_error(EGL_BAD_ALLOC);
        return EGL_NO_CONTEXT;
    }
    ugpu_egl_create_ctx_rep_t rep;
    memcpy(&rep, rep_p, sizeof(rep));
    if (rep.egl_err != EGL_SUCCESS || rep.ctx_id == 0) {
        set_egl_error((EGLint)rep.egl_err);
        return EGL_NO_CONTEXT;
    }

    ugpu_context_t *ctx = (ugpu_context_t *)calloc(1, sizeof(*ctx));
    if (!ctx) { set_egl_error(EGL_BAD_ALLOC); return EGL_NO_CONTEXT; }
    ctx->dpy = d;
    ctx->host_id = rep.ctx_id;
    ctx->cfg_id = c->id;
    ctx->client_major = (int32_t)major;
    ctx->client_minor = (int32_t)minor;
    uproot_gles_state_init(&ctx->gl_state);

    pthread_mutex_lock(&g_dpy_mtx);
    ctx->next = d->ctx_list;
    d->ctx_list = ctx;
    pthread_mutex_unlock(&g_dpy_mtx);

    set_egl_error(EGL_SUCCESS);
    return (EGLContext)ctx;
}

static EGLBoolean uproot_eglDestroyContext(EGLDisplay dpy, EGLContext ctx_h) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    ugpu_display_t *d = (ugpu_display_t *)dpy;
    ugpu_context_t *ctx = (ugpu_context_t *)ctx_h;
    if (!ctx) { set_egl_error(EGL_BAD_CONTEXT); return EGL_FALSE; }

    /* EGL 1.5 §3.7.2: if context is current to any thread, mark for deletion and keep
     * its handle + host context alive until unbound. Critical for libglvnd pointer
     * identity (prevents calloc() recycling cur_ctx address in glmark2-es2!). */
    int found = 0, do_free = 0;
    pthread_mutex_lock(&g_dpy_mtx);
    for (ugpu_context_t *it = d->ctx_list; it; it = it->next) {
        if (it == ctx) { found = 1; break; }
    }
    if (!found || ctx->marked_destroy) {
        pthread_mutex_unlock(&g_dpy_mtx);
        set_egl_error(EGL_BAD_CONTEXT);
        return EGL_FALSE;
    }
    ctx->marked_destroy = 1;
    if (ctx->bind_count == 0) {
        unlink_ctx_locked(d, ctx);
        do_free = 1;
    }
    pthread_mutex_unlock(&g_dpy_mtx);

    if (do_free) destroy_context_now(ensure_ring(), ctx);
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLBoolean uproot_eglMakeCurrent(EGLDisplay dpy, EGLSurface draw, EGLSurface read, EGLContext ctx_h) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    ugpu_ring_t *r = ensure_ring();
    if (!r) { set_egl_error(EGL_BAD_ACCESS); return EGL_FALSE; }

    ugpu_surface_t *ns_draw = (ugpu_surface_t *)draw;
    ugpu_surface_t *ns_read = (ugpu_surface_t *)read;
    ugpu_context_t *nc = (ugpu_context_t *)ctx_h;

    ugpu_egl_make_current_req_t req;
    req.draw_surf_id = ns_draw ? ns_draw->host_id : 0U;
    req.read_surf_id = ns_read ? ns_read->host_id : 0U;
    req.ctx_id = nc ? nc->host_id : 0U;

    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_EGL_MAKE_CURRENT, 0, &req, sizeof(req),
                             NULL, 0, &rep_p, &rep_len, NULL, 0, NULL) != 0 ||
        rep_len < 4) {
        set_egl_error(EGL_BAD_MATCH);
        return EGL_FALSE;
    }
    uint32_t err = EGL_SUCCESS;
    memcpy(&err, rep_p, 4);
    if (err != EGL_SUCCESS) {
        set_egl_error((EGLint)err);
        return EGL_FALSE;
    }

    ugpu_tls_t *t = get_tls();
    if (t) {
        ugpu_context_t *oc = t->cur_ctx;
        ugpu_surface_t *od = t->cur_draw;
        ugpu_surface_t *or = t->cur_read;

        /* Increment new bindings BEFORE releasing old ones so re-binding never hits 0! */
        pthread_mutex_lock(&g_dpy_mtx);
        if (nc) nc->bind_count++;
        if (ns_draw) {
            ns_draw->bind_count++;
            if (nc && ns_draw->last_ctx_id != nc->host_id) {
                ns_draw->buffer_age = 0;
                ns_draw->last_ctx_id = nc->host_id;
            }
        }
        if (ns_read) ns_read->bind_count++;
        pthread_mutex_unlock(&g_dpy_mtx);

        t->cur_dpy = nc ? (ugpu_display_t *)dpy : NULL;
        t->cur_draw = ns_draw;
        t->cur_read = ns_read;
        t->cur_ctx = nc;

        if (oc) release_ctx_ref(r, oc);
        if (od) release_surf_ref(r, od);
        if (or) release_surf_ref(r, or);
    }
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLBoolean uproot_eglQueryContext(EGLDisplay dpy, EGLContext ctx_h, EGLint attribute, EGLint *value) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    ugpu_context_t *ctx = (ugpu_context_t *)ctx_h;
    if (!ctx || !value) { set_egl_error(EGL_BAD_CONTEXT); return EGL_FALSE; }
    switch (attribute) {
    case EGL_CONFIG_ID:            *value = ctx->cfg_id; break;
    case EGL_CONTEXT_CLIENT_TYPE:  *value = EGL_OPENGL_ES_API; break;
    case EGL_CONTEXT_CLIENT_VERSION: *value = ctx->client_major; break;
    case EGL_RENDER_BUFFER:        *value = EGL_BACK_BUFFER; break;
    default: set_egl_error(EGL_BAD_ATTRIBUTE); return EGL_FALSE;
    }
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static void resize_surface_if_needed(ugpu_ring_t *r, ugpu_surface_t *s, uint32_t nw, uint32_t nh) {
    if (!s || nw == 0 || nh == 0 || (nw == s->width && nh == s->height)) return;
    if (s->wsi_surf && s->dpy->wsi_kind == WSI_KIND_X11) {
        wsi_x11_flush_sync(s->wsi_surf);
    }
    ugpu_egl_resize_surf_req_t req = { s->host_id, nw, nh };
    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    int fds[UGPU_WSI_MAX_SLOTS * 2];
    for (int i = 0; i < UGPU_WSI_MAX_SLOTS * 2; i++) fds[i] = -1;
    int nfds = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_EGL_RESIZE_SURFACE, UGPU_FLAG_EXPECT_FDS,
                             &req, sizeof(req), NULL, 0,
                             &rep_p, &rep_len, fds, UGPU_WSI_MAX_SLOTS * 2, &nfds) != 0 ||
        rep_len < sizeof(ugpu_egl_create_surf_rep_t)) {
        for (int i = 0; i < nfds; i++) if (fds[i] >= 0) close(fds[i]);
        return;
    }
    ugpu_egl_create_surf_rep_t rep;
    memcpy(&rep, rep_p, sizeof(rep));
    if (rep.egl_err != EGL_SUCCESS) {
        for (int i = 0; i < nfds; i++) if (fds[i] >= 0) close(fds[i]);
        return;
    }
    for (uint32_t i = 0; i < s->nslots; i++) {
        if (s->slots[i].fd >= 0) { close(s->slots[i].fd); s->slots[i].fd = -1; }
        if (s->slots[i].ready_efd >= 0) { close(s->slots[i].ready_efd); s->slots[i].ready_efd = -1; }
    }
    s->width = rep.width;
    s->height = rep.height;
    s->buffer_age = 0;
    s->last_vp_w = rep.width;
    s->last_vp_h = rep.height;
    uint32_t nslots = rep.num_slots > 0 ? rep.num_slots : (uint32_t)nfds;
    if (nslots > UGPU_WSI_MAX_SLOTS) nslots = UGPU_WSI_MAX_SLOTS;
    if (nslots > (uint32_t)nfds) nslots = (uint32_t)nfds;
    int has_efds = (nslots > 0 && (uint32_t)nfds >= nslots * 2U);
    s->nslots = nslots;
    for (int i = 0; i < UGPU_WSI_MAX_SLOTS; i++) {
        s->slots[i].fd = -1;
        s->slots[i].ready_efd = -1;
    }
    for (uint32_t i = 0; i < nslots; i++) {
        s->slots[i].fd = fds[i];
        s->slots[i].ready_efd = has_efds ? fds[nslots + i] : -1;
        s->slots[i].stride = rep.stride;
        s->slots[i].buf_size = rep.buf_size;
        s->slots[i].backing_type = rep.backing_type;
    }
    uint32_t used_fds = has_efds ? (nslots * 2U) : nslots;
    for (int i = (int)used_fds; i < nfds; i++) {
        if (fds[i] >= 0) close(fds[i]);
    }
    if (s->wsi_surf && nslots > 0) {
        if (s->dpy->wsi_kind == WSI_KIND_X11) {
            wsi_x11_set_slots(s->wsi_surf, s->width, s->height, s->slots, s->nslots);
            for (uint32_t i = 0; i < nslots; i++) { s->slots[i].fd = -1; s->slots[i].ready_efd = -1; }
        } else if (s->dpy->wsi_kind == WSI_KIND_WAYLAND) {
            wsi_wl_set_slots(s->wsi_surf, s->width, s->height, s->slots, s->nslots);
            for (uint32_t i = 0; i < nslots; i++) { s->slots[i].fd = -1; s->slots[i].ready_efd = -1; }
        }
    }
}

void uproot_egl_maybe_resize_before_draw(GLsizei vp_w, GLsizei vp_h) {
    ugpu_tls_t *t = get_tls();
    if (!t || !t->cur_ctx || !t->cur_draw || !t->cur_draw->wsi_surf) return;
    if (t->cur_ctx->gl_state.draw_fbo != 0) return;
    ugpu_surface_t *s = t->cur_draw;
    uint32_t nw = s->width, nh = s->height;
    int need = 0;
    if (s->dpy->wsi_kind == WSI_KIND_WAYLAND) {
        need = wsi_wl_has_pending_resize(s->wsi_surf, &nw, &nh);
    } else if (s->dpy->wsi_kind == WSI_KIND_X11) {
        if (wsi_x11_poll_resize(s->wsi_surf, &nw, &nh) == 0 && (nw != s->width || nh != s->height)) {
            need = 1;
        } else if (vp_w > 0 && vp_h > 0 &&
                   ((uint32_t)vp_w != s->width || (uint32_t)vp_h != s->height) &&
                   ((uint32_t)vp_w != s->last_vp_w || (uint32_t)vp_h != s->last_vp_h)) {
            s->last_vp_w = (uint32_t)vp_w;
            s->last_vp_h = (uint32_t)vp_h;
            if (wsi_x11_query_size(s->wsi_surf, &nw, &nh) == 0 && (nw != s->width || nh != s->height)) {
                need = 1;
            }
        }
    }
    if (need && nw > 0 && nh > 0 && (nw != s->width || nh != s->height)) {
        ugpu_ring_t *r = ensure_ring();
        if (r) resize_surface_if_needed(r, s, nw, nh);
    }
}

static EGLBoolean swap_buffers_common(EGLDisplay dpy, EGLSurface surface,
                                      const EGLint *rects, EGLint n_rects) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    ugpu_surface_t *s = (ugpu_surface_t *)surface;
    if (!s) { set_egl_error(EGL_BAD_SURFACE); return EGL_FALSE; }
    ugpu_ring_t *r = ensure_ring();
    if (!r) { set_egl_error(EGL_CONTEXT_LOST); return EGL_FALSE; }

    /* Convert EGL bottom-left damage rects -> top-left WSI rects (int64_t avoids signed y+h overflow UB) */
    wsi_rect_t wrects[UGPU_WSI_MAX_DAMAGE_RECTS];
    int wnrects = 0;
    if (rects && n_rects > 0 && n_rects <= UGPU_WSI_MAX_DAMAGE_RECTS) {
        int64_t sw = (int64_t)s->width;
        int64_t sh = (int64_t)s->height;
        if (sw > INT32_MAX) sw = INT32_MAX;
        if (sh > INT32_MAX) sh = INT32_MAX;
        for (EGLint i = 0; i < n_rects; i++) {
            int64_t x0 = (int64_t)rects[i * 4 + 0];
            int64_t y0 = (int64_t)rects[i * 4 + 1];
            int64_t w = (int64_t)rects[i * 4 + 2];
            int64_t h = (int64_t)rects[i * 4 + 3];
            if (w <= 0 || h <= 0) continue;
            int64_t x1 = x0 + w;
            int64_t top = sh - (y0 + h);
            int64_t bot = sh - y0;
            if (x0 < 0) x0 = 0;
            if (top < 0) top = 0;
            if (x1 > sw) x1 = sw;
            if (bot > sh) bot = sh;
            if (x1 <= x0 || bot <= top) continue;
            wrects[wnrects].x = (int32_t)x0;
            wrects[wnrects].y = (int32_t)top;
            wrects[wnrects].w = (int32_t)(x1 - x0);
            wrects[wnrects].h = (int32_t)(bot - top);
            wnrects++;
        }
    }

    /* Ensure target swap slot is free and apply vsync/frame pacing before the host GPU blits into it! */
    int wl_slot_hint = -1;
    if (s->wsi_surf) {
        if (s->dpy->wsi_kind == WSI_KIND_X11) {
            wsi_x11_begin_swap(s->wsi_surf);
            wsi_x11_pace_swap(s->wsi_surf, s->swap_interval);
        } else if (s->dpy->wsi_kind == WSI_KIND_WAYLAND) {
            wl_slot_hint = wsi_wl_acquire_slot(s->wsi_surf, s->swap_interval);
        }
    }

    /* Present rendered frame with GPU Y-flip (flags: bit0=want_fence, bit1=flip_y, bit2=use_persistent_efd,
     * bits 8..10 = optional 1-based target slot hint for Wayland mailbox slot selection) */
    ugpu_egl_swap_req_t req;
    req.surf_id = s->host_id;
    req.width = s->width;
    req.height = s->height;
    req.flags = 1U | 2U | 4U; /* want fence + Y-flip + persistent EFD_SEMAPHORE (0 SCM_RIGHTS/frame!) */
    if (wl_slot_hint >= 0 && wl_slot_hint < UGPU_WSI_MAX_SLOTS) {
        req.flags |= ((uint32_t)(wl_slot_hint + 1) << 8);
    }

    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    int fds[4] = { -1, -1, -1, -1 };
    int nfds = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_EGL_SWAP_BUFFERS, 0,
                             &req, sizeof(req), NULL, 0,
                             &rep_p, &rep_len, fds, 4, &nfds) != 0 ||
        rep_len < sizeof(ugpu_egl_swap_rep_t)) {
        for (int i = 0; i < nfds; i++) if (fds[i] >= 0) close(fds[i]);
        if (s->wsi_surf && s->dpy->wsi_kind == WSI_KIND_X11) {
            wsi_x11_mark_peer_dead(s->wsi_surf);
        }
        set_egl_error(EGL_CONTEXT_LOST);
        return EGL_FALSE;
    }

    ugpu_egl_swap_rep_t rep;
    memcpy(&rep, rep_p, sizeof(rep));
    int fence_fd = -1;
    if (rep.has_fence_fd == 2U) {
        fence_fd = WSI_FENCE_SLOT_READY;
        for (int i = 0; i < nfds; i++) if (fds[i] >= 0) close(fds[i]);
    } else if (rep.has_fence_fd == 1U && nfds > 0) {
        fence_fd = fds[nfds - 1];
        for (int i = 0; i < nfds - 1; i++) if (fds[i] >= 0) close(fds[i]);
    } else {
        for (int i = 0; i < nfds; i++) if (fds[i] >= 0) close(fds[i]);
    }

    if (rep.egl_err != EGL_SUCCESS) {
        if (fence_fd >= 0) close(fence_fd);
        set_egl_error((EGLint)rep.egl_err);
        return EGL_FALSE;
    }

    /* Host render_color_tex is preserved across swaps until resize or context change */
    s->buffer_age = 1;

    if (s->wsi_surf) {
        if (s->dpy->wsi_kind == WSI_KIND_X11) {
            (void)wsi_x11_present_damage(s->wsi_surf, rep.slot_idx, fence_fd,
                                         wnrects > 0 ? wrects : NULL, wnrects);
            uint32_t nw = s->width, nh = s->height;
            if (wsi_x11_poll_resize(s->wsi_surf, &nw, &nh) == 0 && (nw != s->width || nh != s->height)) {
                resize_surface_if_needed(r, s, nw, nh);
            }
        } else if (s->dpy->wsi_kind == WSI_KIND_WAYLAND) {
            (void)wsi_wl_present_damage(s->wsi_surf, rep.slot_idx, fence_fd, s->swap_interval,
                                        wnrects > 0 ? wrects : NULL, wnrects);
            uint32_t nw = s->width, nh = s->height;
            if (wsi_wl_query_size(s->wsi_surf, &nw, &nh) == 0 && (nw != s->width || nh != s->height)) {
                resize_surface_if_needed(r, s, nw, nh);
            }
        } else if (fence_fd == WSI_FENCE_SLOT_READY) {
            if (rep.slot_idx < s->nslots) wsi_wait_persistent_efd(s->slots[rep.slot_idx].ready_efd);
        } else {
            wsi_wait_fence(fence_fd);
        }
    } else if (fence_fd == WSI_FENCE_SLOT_READY) {
        if (rep.slot_idx < s->nslots) wsi_wait_persistent_efd(s->slots[rep.slot_idx].ready_efd);
    } else {
        wsi_wait_fence(fence_fd);
    }

    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLBoolean uproot_eglSwapBuffers(EGLDisplay dpy, EGLSurface surface) {
    return swap_buffers_common(dpy, surface, NULL, 0);
}

static EGLBoolean uproot_eglSwapBuffersWithDamage(EGLDisplay dpy, EGLSurface surface,
                                                  const EGLint *rects, EGLint n_rects) {
    return swap_buffers_common(dpy, surface, rects, n_rects);
}

static EGLBoolean uproot_eglSwapInterval(EGLDisplay dpy, EGLint interval) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    if (interval < 0) interval = 0;
    if (interval > 4) interval = 4;
    ugpu_tls_t *t = get_tls();
    if (t && t->cur_draw) {
        t->cur_draw->swap_interval = interval;
    } else {
        /* Some legacy Wayland clients (e.g. Weston 10 weston-simple-egl -b) invoke
         * eglSwapInterval(dpy, 0) before creating/binding the window surface. */
        ((ugpu_display_t *)dpy)->default_swap_interval = interval;
    }
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLBoolean uproot_eglWaitGL(void) {
    ugpu_ring_t *r = ensure_ring();
    if (r) (void)ugpu_guest_call_sync(r, UGPU_OP_EGL_WAIT_GL, 0, NULL, 0, NULL, 0, NULL, NULL, NULL, 0, NULL);
    ugpu_tls_t *t = get_tls();
    if (t && t->cur_draw && t->cur_draw->wsi_surf && t->cur_draw->dpy->wsi_kind == WSI_KIND_X11) {
        wsi_x11_flush_sync(t->cur_draw->wsi_surf);
    }
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLBoolean uproot_eglWaitClient(void) { return uproot_eglWaitGL(); }
static EGLBoolean uproot_eglWaitNative(EGLint engine) { (void)engine; set_egl_error(EGL_SUCCESS); return EGL_TRUE; }

static EGLBoolean uproot_eglReleaseThread(void) {
    ugpu_tls_t *t = get_tls();
    if (t) {
        ugpu_context_t *oc = t->cur_ctx;
        ugpu_surface_t *od = t->cur_draw;
        ugpu_surface_t *or = t->cur_read;
        ugpu_ring_t *r = (t->connected && !t->ring.peer_dead) ? &t->ring : NULL;
        if (r) {
            (void)ugpu_guest_call_sync(r, UGPU_OP_EGL_RELEASE_THREAD, 0,
                                       NULL, 0, NULL, 0, NULL, NULL, NULL, 0, NULL);
        }
        t->cur_dpy = NULL;
        t->cur_ctx = NULL;
        t->cur_draw = NULL;
        t->cur_read = NULL;
        if (oc) release_ctx_ref(r, oc);
        if (od) release_surf_ref(r, od);
        if (or) release_surf_ref(r, or);
    }
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLint uproot_eglGetError(void) {
    ugpu_tls_t *t = get_tls();
    if (!t) return EGL_SUCCESS;
    EGLint e = t->last_err;
    t->last_err = EGL_SUCCESS;
    return e;
}

static EGLContext uproot_eglGetCurrentContext(void) { ugpu_tls_t *t = get_tls(); return t ? (EGLContext)t->cur_ctx : EGL_NO_CONTEXT; }
static EGLDisplay uproot_eglGetCurrentDisplay(void) { ugpu_tls_t *t = get_tls(); return t ? (EGLDisplay)t->cur_dpy : EGL_NO_DISPLAY; }
static EGLSurface uproot_eglGetCurrentSurface(EGLint readdraw) {
    ugpu_tls_t *t = get_tls();
    if (!t) return EGL_NO_SURFACE;
    return (readdraw == EGL_READ) ? (EGLSurface)t->cur_read : (EGLSurface)t->cur_draw;
}

#ifndef EGL_LINUX_DMA_BUF_EXT
#define EGL_LINUX_DMA_BUF_EXT              0x3270
#define EGL_LINUX_DRM_FOURCC_EXT           0x3271
#define EGL_DMA_BUF_PLANE0_FD_EXT          0x3272
#define EGL_DMA_BUF_PLANE0_OFFSET_EXT      0x3273
#define EGL_DMA_BUF_PLANE0_PITCH_EXT       0x3274
#define EGL_DMA_BUF_PLANE1_FD_EXT          0x3275
#define EGL_DMA_BUF_PLANE1_OFFSET_EXT      0x3276
#define EGL_DMA_BUF_PLANE1_PITCH_EXT       0x3277
#define EGL_YUV_COLOR_SPACE_HINT_EXT       0x327B
#define EGL_SAMPLE_RANGE_HINT_EXT          0x327C
#endif

static const EGLint k_dmabuf_formats[] = {
    0x20203852, /* DRM_FORMAT_R8       */
    0x38385247, /* DRM_FORMAT_GR88     */
    0x38384752, /* DRM_FORMAT_RG88     */
    0x34324241, /* DRM_FORMAT_ABGR8888 */
    0x34324258, /* DRM_FORMAT_XBGR8888 */
    0x34325241, /* DRM_FORMAT_ARGB8888 */
    0x34325258, /* DRM_FORMAT_XRGB8888 */
    0x3231564E, /* DRM_FORMAT_NV12     */
};

#ifndef EGL_DEVICE_EXT
#define EGL_BAD_DEVICE_EXT                 0x322B
#define EGL_DEVICE_EXT                     0x322C
#define EGL_DRM_DEVICE_FILE_EXT            0x3233
#define EGL_DRM_RENDER_NODE_FILE_EXT       0x3377
#endif

static int g_uproot_egl_device_sentinel = 0x55444556; /* "UDEV" */

static EGLBoolean uproot_eglQueryDisplayAttribEXT(EGLDisplay dpy, EGLint attribute, EGLAttrib *value) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    if (!value) { set_egl_error(EGL_BAD_PARAMETER); return EGL_FALSE; }
    if (attribute == EGL_DEVICE_EXT) {
        *value = (EGLAttrib)(uintptr_t)&g_uproot_egl_device_sentinel;
        set_egl_error(EGL_SUCCESS);
        return EGL_TRUE;
    }
    set_egl_error(EGL_BAD_ATTRIBUTE);
    return EGL_FALSE;
}

static EGLBoolean uproot_eglQueryDeviceAttribEXT(void *device, EGLint attribute, EGLAttrib *value) {
    (void)attribute; (void)value;
    if (device != (void *)&g_uproot_egl_device_sentinel) { set_egl_error(EGL_BAD_DEVICE_EXT); return EGL_FALSE; }
    set_egl_error(EGL_BAD_ATTRIBUTE);
    return EGL_FALSE;
}

static const char *uproot_eglQueryDeviceStringEXT(void *device, EGLint name) {
    if (device != (void *)&g_uproot_egl_device_sentinel) { set_egl_error(EGL_BAD_DEVICE_EXT); return NULL; }
    int has_drm_node = (access("/dev/dri/renderD128", R_OK) == 0);
    if (name == EGL_EXTENSIONS) {
        set_egl_error(EGL_SUCCESS);
        return has_drm_node ? "EGL_EXT_device_drm EGL_EXT_device_drm_render_node" : "";
    }
    if (has_drm_node && (name == EGL_DRM_RENDER_NODE_FILE_EXT || name == EGL_DRM_DEVICE_FILE_EXT)) {
        set_egl_error(EGL_SUCCESS);
        return "/dev/dri/renderD128";
    }
    set_egl_error(EGL_BAD_PARAMETER);
    return NULL;
}

static EGLBoolean uproot_eglQueryDmaBufFormatsEXT(EGLDisplay dpy, EGLint max_formats,
                                                  EGLint *formats, EGLint *num_formats) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    if (!num_formats) { set_egl_error(EGL_BAD_PARAMETER); return EGL_FALSE; }
    EGLint total = (EGLint)(sizeof(k_dmabuf_formats) / sizeof(k_dmabuf_formats[0]));
    if (!formats || max_formats <= 0) {
        *num_formats = total;
        set_egl_error(EGL_SUCCESS);
        return EGL_TRUE;
    }
    EGLint cnt = max_formats < total ? max_formats : total;
    for (EGLint i = 0; i < cnt; i++) formats[i] = k_dmabuf_formats[i];
    *num_formats = cnt;
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLBoolean uproot_eglQueryDmaBufModifiersEXT(EGLDisplay dpy, EGLint format,
                                                    EGLint max_modifiers, uint64_t *modifiers,
                                                    EGLBoolean *external_only, EGLint *num_modifiers) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    if (!num_modifiers) { set_egl_error(EGL_BAD_PARAMETER); return EGL_FALSE; }
    int found = 0;
    for (size_t i = 0; i < sizeof(k_dmabuf_formats) / sizeof(k_dmabuf_formats[0]); i++) {
        if (k_dmabuf_formats[i] == format) { found = 1; break; }
    }
    if (!found) {
        *num_modifiers = 0;
        set_egl_error(EGL_BAD_PARAMETER);
        return EGL_FALSE;
    }
    if (!modifiers || max_modifiers <= 0) {
        *num_modifiers = 1;
        set_egl_error(EGL_SUCCESS);
        return EGL_TRUE;
    }
    modifiers[0] = 0ULL; /* DRM_FORMAT_MOD_LINEAR */
    if (external_only) external_only[0] = EGL_FALSE;
    *num_modifiers = 1;
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLImageKHR uproot_eglCreateImageKHR(EGLDisplay dpy, EGLContext ctx_h, EGLenum target,
                                            EGLClientBuffer buffer, const EGLint *attrib_list) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_NO_IMAGE_KHR; }
    ugpu_ring_t *r = ensure_ring();
    if (!r) { set_egl_error(EGL_BAD_ALLOC); return EGL_NO_IMAGE_KHR; }

    if (target == EGL_LINUX_DMA_BUF_EXT) {
        if (ctx_h != EGL_NO_CONTEXT || buffer != NULL) {
            set_egl_error(EGL_BAD_PARAMETER);
            return EGL_NO_IMAGE_KHR;
        }
        ugpu_egl_dmabuf_req_t req;
        memset(&req, 0, sizeof(req));
        int fd0 = -1, fd1 = -1;
        if (attrib_list) {
            for (int i = 0; attrib_list[i] != EGL_NONE; i += 2) {
                EGLint k = attrib_list[i], v = attrib_list[i + 1];
                switch (k) {
                case EGL_WIDTH:                      req.width = (uint32_t)v; break;
                case EGL_HEIGHT:                     req.height = (uint32_t)v; break;
                case EGL_LINUX_DRM_FOURCC_EXT:       req.fourcc = (uint32_t)v; break;
                case EGL_DMA_BUF_PLANE0_FD_EXT:      fd0 = (int)v; break;
                case EGL_DMA_BUF_PLANE0_OFFSET_EXT:  req.offset[0] = (uint32_t)v; break;
                case EGL_DMA_BUF_PLANE0_PITCH_EXT:   req.pitch[0] = (uint32_t)v; break;
                case EGL_DMA_BUF_PLANE1_FD_EXT:      fd1 = (int)v; break;
                case EGL_DMA_BUF_PLANE1_OFFSET_EXT:  req.offset[1] = (uint32_t)v; break;
                case EGL_DMA_BUF_PLANE1_PITCH_EXT:   req.pitch[1] = (uint32_t)v; break;
                case EGL_YUV_COLOR_SPACE_HINT_EXT:   req.color_space = (uint32_t)v; break;
                case EGL_SAMPLE_RANGE_HINT_EXT:      req.sample_range = (uint32_t)v; break;
                default: break;
                }
            }
        }
        if (req.width == 0 || req.height == 0 || fd0 < 0 || req.pitch[0] == 0) {
            set_egl_error(EGL_BAD_PARAMETER);
            return EGL_NO_IMAGE_KHR;
        }
        int fds[2];
        int nfds = 1;
        fds[0] = fd0;
        if (fd1 >= 0) {
            req.num_planes = 2;
            if (fd1 == fd0) {
                req.same_fd = 1;
            } else {
                req.same_fd = 0;
                fds[1] = fd1;
                nfds = 2;
            }
        } else {
            req.num_planes = 1;
        }
        const void *rep_p = NULL;
        uint32_t rep_len = 0;
        if (ugpu_guest_call_sync(r, UGPU_OP_EGL_CREATE_IMAGE_DMABUF, 0, &req, sizeof(req),
                                 fds, nfds, &rep_p, &rep_len, NULL, 0, NULL) != 0 || rep_len < 8) {
            set_egl_error(EGL_BAD_ALLOC);
            return EGL_NO_IMAGE_KHR;
        }
        uint32_t out[2];
        memcpy(out, rep_p, 8);
        if (out[0] == 0) { set_egl_error((EGLint)out[1]); return EGL_NO_IMAGE_KHR; }
        set_egl_error(EGL_SUCCESS);
        return (EGLImageKHR)(uintptr_t)out[0];
    }

    int32_t level = 0;
    if (attrib_list) {
        for (int i = 0; attrib_list[i] != EGL_NONE; i += 2) {
            if (attrib_list[i] == EGL_GL_TEXTURE_LEVEL_KHR) level = attrib_list[i + 1];
        }
    }
    struct { uint32_t ctx_id; uint32_t target; uint32_t buffer; int32_t level; } req = {
        ctx_h ? ((ugpu_context_t *)ctx_h)->host_id : 0U, target, (uint32_t)(uintptr_t)buffer, level
    };
    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_EGL_CREATE_IMAGE, 0, &req, sizeof(req),
                             NULL, 0, &rep_p, &rep_len, NULL, 0, NULL) != 0 || rep_len < 8) {
        set_egl_error(EGL_BAD_ALLOC);
        return EGL_NO_IMAGE_KHR;
    }
    uint32_t out[2];
    memcpy(out, rep_p, 8);
    if (out[0] == 0) { set_egl_error((EGLint)out[1]); return EGL_NO_IMAGE_KHR; }
    set_egl_error(EGL_SUCCESS);
    return (EGLImageKHR)(uintptr_t)out[0];
}

static EGLImage uproot_eglCreateImage(EGLDisplay dpy, EGLContext ctx, EGLenum target,
                                      EGLClientBuffer buffer, const EGLAttrib *attrib_list) {
    EGLint iattrs[64];
    int n = 0;
    if (attrib_list) {
        for (int i = 0; attrib_list[i] != EGL_NONE && n < 62; i += 2) {
            iattrs[n++] = (EGLint)attrib_list[i];
            iattrs[n++] = (EGLint)attrib_list[i + 1];
        }
    }
    iattrs[n] = EGL_NONE;
    return uproot_eglCreateImageKHR(dpy, ctx, target, buffer, iattrs);
}

static EGLBoolean uproot_eglDestroyImageKHR(EGLDisplay dpy, EGLImageKHR image) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    uint32_t iid = (uint32_t)(uintptr_t)image;
    ugpu_ring_t *r = ensure_ring();
    if (r && iid) {
        (void)ugpu_guest_call_sync(r, UGPU_OP_EGL_DESTROY_IMAGE, 0, &iid, sizeof(iid),
                                   NULL, 0, NULL, NULL, NULL, 0, NULL);
    }
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLSyncKHR uproot_eglCreateSyncKHR(EGLDisplay dpy, EGLenum type, const EGLint *attrib_list) {
    (void)attrib_list;
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_NO_SYNC_KHR; }
    ugpu_ring_t *r = ensure_ring();
    if (!r) { set_egl_error(EGL_BAD_ALLOC); return EGL_NO_SYNC_KHR; }
    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_EGL_CREATE_SYNC, 0, &type, sizeof(type),
                             NULL, 0, &rep_p, &rep_len, NULL, 0, NULL) != 0 || rep_len < 8) {
        set_egl_error(EGL_BAD_ALLOC);
        return EGL_NO_SYNC_KHR;
    }
    uint32_t out[2];
    memcpy(out, rep_p, 8);
    if (out[0] == 0) { set_egl_error((EGLint)out[1]); return EGL_NO_SYNC_KHR; }
    set_egl_error(EGL_SUCCESS);
    return (EGLSyncKHR)(uintptr_t)out[0];
}

static EGLSync uproot_eglCreateSync(EGLDisplay dpy, EGLenum type, const EGLAttrib *attrib_list) {
    (void)attrib_list;
    return uproot_eglCreateSyncKHR(dpy, type, NULL);
}

static EGLBoolean uproot_eglDestroySyncKHR(EGLDisplay dpy, EGLSyncKHR sync) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    uint32_t sid = (uint32_t)(uintptr_t)sync;
    ugpu_ring_t *r = ensure_ring();
    if (r && sid) {
        (void)ugpu_guest_call_sync(r, UGPU_OP_EGL_DESTROY_SYNC, 0, &sid, sizeof(sid),
                                   NULL, 0, NULL, NULL, NULL, 0, NULL);
    }
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLint uproot_eglClientWaitSyncKHR(EGLDisplay dpy, EGLSyncKHR sync, EGLint flags, EGLTimeKHR timeout) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    ugpu_ring_t *r = ensure_ring();
    if (!r) return EGL_CONDITION_SATISFIED_KHR;
    struct { uint32_t sid; uint32_t flags; uint64_t timeout; } req = {
        (uint32_t)(uintptr_t)sync, (uint32_t)flags, timeout
    };
    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    uint32_t res = EGL_CONDITION_SATISFIED_KHR;
    if (ugpu_guest_call_sync(r, UGPU_OP_EGL_CLIENT_WAIT_SYNC, 0, &req, sizeof(req),
                             NULL, 0, &rep_p, &rep_len, NULL, 0, NULL) == 0 && rep_len >= 4) {
        memcpy(&res, rep_p, 4);
    }
    set_egl_error(EGL_SUCCESS);
    return (EGLint)res;
}

static EGLint uproot_eglWaitSyncKHR(EGLDisplay dpy, EGLSyncKHR sync, EGLint flags) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    ugpu_ring_t *r = ensure_ring();
    if (!r) return EGL_TRUE;
    uint32_t req[2] = { (uint32_t)(uintptr_t)sync, (uint32_t)flags };
    (void)ugpu_guest_call_sync(r, UGPU_OP_EGL_WAIT_SYNC, 0, req, sizeof(req),
                               NULL, 0, NULL, NULL, NULL, 0, NULL);
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLBoolean uproot_eglWaitSync(EGLDisplay dpy, EGLSync sync, EGLint flags) {
    return (EGLBoolean)uproot_eglWaitSyncKHR(dpy, sync, flags);
}

static EGLBoolean uproot_eglGetSyncAttrib(EGLDisplay dpy, EGLSync sync, EGLint attr, EGLAttrib *value) {
    if (!is_valid_display(dpy)) { set_egl_error(EGL_BAD_DISPLAY); return EGL_FALSE; }
    if (!value || !sync) { set_egl_error(EGL_BAD_PARAMETER); return EGL_FALSE; }
    ugpu_ring_t *r = ensure_ring();
    if (!r) { set_egl_error(EGL_BAD_ACCESS); return EGL_FALSE; }
    struct { uint32_t sid; int32_t attr; } req = { (uint32_t)(uintptr_t)sync, attr };
    const void *rep_p = NULL;
    uint32_t rep_len = 0;
    struct { uint32_t ok; int32_t val; uint32_t egl_err; } rep = { EGL_FALSE, 0, EGL_BAD_PARAMETER };
    if (ugpu_guest_call_sync(r, UGPU_OP_EGL_GET_SYNC_ATTRIB, 0, &req, sizeof(req),
                             NULL, 0, &rep_p, &rep_len, NULL, 0, NULL) == 0 && rep_len >= sizeof(rep)) {
        memcpy(&rep, rep_p, sizeof(rep));
    }
    if (!rep.ok) {
        set_egl_error((EGLint)rep.egl_err);
        return EGL_FALSE;
    }
    *value = (EGLAttrib)rep.val;
    set_egl_error(EGL_SUCCESS);
    return EGL_TRUE;
}

static EGLBoolean uproot_eglGetSyncAttribKHR(EGLDisplay dpy, EGLSyncKHR sync, EGLint attr, EGLint *value) {
    EGLAttrib v = 0;
    if (!value) { set_egl_error(EGL_BAD_PARAMETER); return EGL_FALSE; }
    if (!uproot_eglGetSyncAttrib(dpy, (EGLSync)sync, attr, &v)) return EGL_FALSE;
    *value = (EGLint)v;
    return EGL_TRUE;
}

static EGLBoolean uproot_eglBindTexImage(EGLDisplay dpy, EGLSurface surf, EGLint buf) { (void)dpy; (void)surf; (void)buf; return EGL_TRUE; }
static EGLBoolean uproot_eglReleaseTexImage(EGLDisplay dpy, EGLSurface surf, EGLint buf) { (void)dpy; (void)surf; (void)buf; return EGL_TRUE; }
static EGLBoolean uproot_eglCopyBuffers(EGLDisplay dpy, EGLSurface surf, EGLNativePixmapType target) { (void)dpy; (void)surf; (void)target; return EGL_FALSE; }

/* ---- libglvnd vendor-neutral dispatch stubs for EGL display extensions ---- */
static EGLImageKHR disp_eglCreateImageKHR(EGLDisplay dpy, EGLContext ctx, EGLenum target, EGLClientBuffer buf, const EGLint *a) {
    __EGLvendorInfo *v = g_exports ? g_exports->getVendorFromDisplay(dpy) : NULL;
    if (!v || g_disp_idx[DI_CREATE_IMAGE_KHR] < 0) return EGL_NO_IMAGE_KHR;
    typedef EGLImageKHR (*fn_t)(EGLDisplay, EGLContext, EGLenum, EGLClientBuffer, const EGLint *);
    fn_t fn = (fn_t)g_exports->fetchDispatchEntry(v, g_disp_idx[DI_CREATE_IMAGE_KHR]);
    return fn ? fn(dpy, ctx, target, buf, a) : EGL_NO_IMAGE_KHR;
}
static EGLBoolean disp_eglDestroyImageKHR(EGLDisplay dpy, EGLImageKHR img) {
    __EGLvendorInfo *v = g_exports ? g_exports->getVendorFromDisplay(dpy) : NULL;
    if (!v || g_disp_idx[DI_DESTROY_IMAGE_KHR] < 0) return EGL_FALSE;
    typedef EGLBoolean (*fn_t)(EGLDisplay, EGLImageKHR);
    fn_t fn = (fn_t)g_exports->fetchDispatchEntry(v, g_disp_idx[DI_DESTROY_IMAGE_KHR]);
    return fn ? fn(dpy, img) : EGL_FALSE;
}
static EGLSyncKHR disp_eglCreateSyncKHR(EGLDisplay dpy, EGLenum ty, const EGLint *a) {
    __EGLvendorInfo *v = g_exports ? g_exports->getVendorFromDisplay(dpy) : NULL;
    if (!v || g_disp_idx[DI_CREATE_SYNC_KHR] < 0) return EGL_NO_SYNC_KHR;
    typedef EGLSyncKHR (*fn_t)(EGLDisplay, EGLenum, const EGLint *);
    fn_t fn = (fn_t)g_exports->fetchDispatchEntry(v, g_disp_idx[DI_CREATE_SYNC_KHR]);
    return fn ? fn(dpy, ty, a) : EGL_NO_SYNC_KHR;
}
static EGLBoolean disp_eglDestroySyncKHR(EGLDisplay dpy, EGLSyncKHR s) {
    __EGLvendorInfo *v = g_exports ? g_exports->getVendorFromDisplay(dpy) : NULL;
    if (!v || g_disp_idx[DI_DESTROY_SYNC_KHR] < 0) return EGL_FALSE;
    typedef EGLBoolean (*fn_t)(EGLDisplay, EGLSyncKHR);
    fn_t fn = (fn_t)g_exports->fetchDispatchEntry(v, g_disp_idx[DI_DESTROY_SYNC_KHR]);
    return fn ? fn(dpy, s) : EGL_FALSE;
}
static EGLint disp_eglClientWaitSyncKHR(EGLDisplay dpy, EGLSyncKHR s, EGLint fl, EGLTimeKHR to) {
    __EGLvendorInfo *v = g_exports ? g_exports->getVendorFromDisplay(dpy) : NULL;
    if (!v || g_disp_idx[DI_CLIENT_WAIT_SYNC_KHR] < 0) return EGL_FALSE;
    typedef EGLint (*fn_t)(EGLDisplay, EGLSyncKHR, EGLint, EGLTimeKHR);
    fn_t fn = (fn_t)g_exports->fetchDispatchEntry(v, g_disp_idx[DI_CLIENT_WAIT_SYNC_KHR]);
    return fn ? fn(dpy, s, fl, to) : EGL_FALSE;
}
static EGLint disp_eglWaitSyncKHR(EGLDisplay dpy, EGLSyncKHR s, EGLint fl) {
    __EGLvendorInfo *v = g_exports ? g_exports->getVendorFromDisplay(dpy) : NULL;
    if (!v || g_disp_idx[DI_WAIT_SYNC_KHR] < 0) return EGL_FALSE;
    typedef EGLint (*fn_t)(EGLDisplay, EGLSyncKHR, EGLint);
    fn_t fn = (fn_t)g_exports->fetchDispatchEntry(v, g_disp_idx[DI_WAIT_SYNC_KHR]);
    return fn ? fn(dpy, s, fl) : EGL_FALSE;
}
static EGLBoolean disp_eglGetSyncAttribKHR(EGLDisplay dpy, EGLSyncKHR s, EGLint attr, EGLint *val) {
    __EGLvendorInfo *v = g_exports ? g_exports->getVendorFromDisplay(dpy) : NULL;
    if (!v || g_disp_idx[DI_GET_SYNC_ATTRIB_KHR] < 0) return EGL_FALSE;
    typedef EGLBoolean (*fn_t)(EGLDisplay, EGLSyncKHR, EGLint, EGLint *);
    fn_t fn = (fn_t)g_exports->fetchDispatchEntry(v, g_disp_idx[DI_GET_SYNC_ATTRIB_KHR]);
    return fn ? fn(dpy, s, attr, val) : EGL_FALSE;
}
static EGLBoolean disp_eglSwapDamageKHR(EGLDisplay dpy, EGLSurface s, const EGLint *r, EGLint n) {
    __EGLvendorInfo *v = g_exports ? g_exports->getVendorFromDisplay(dpy) : NULL;
    if (!v || g_disp_idx[DI_SWAP_DAMAGE_KHR] < 0) return EGL_FALSE;
    typedef EGLBoolean (*fn_t)(EGLDisplay, EGLSurface, const EGLint *, EGLint);
    fn_t fn = (fn_t)g_exports->fetchDispatchEntry(v, g_disp_idx[DI_SWAP_DAMAGE_KHR]);
    return fn ? fn(dpy, s, r, n) : EGL_FALSE;
}
static EGLBoolean disp_eglSwapDamageEXT(EGLDisplay dpy, EGLSurface s, const EGLint *r, EGLint n) {
    __EGLvendorInfo *v = g_exports ? g_exports->getVendorFromDisplay(dpy) : NULL;
    if (!v || g_disp_idx[DI_SWAP_DAMAGE_EXT] < 0) return EGL_FALSE;
    typedef EGLBoolean (*fn_t)(EGLDisplay, EGLSurface, const EGLint *, EGLint);
    fn_t fn = (fn_t)g_exports->fetchDispatchEntry(v, g_disp_idx[DI_SWAP_DAMAGE_EXT]);
    return fn ? fn(dpy, s, r, n) : EGL_FALSE;
}
static EGLBoolean disp_eglQueryDmaBufFormatsEXT(EGLDisplay dpy, EGLint max_f, EGLint *fmts, EGLint *num_f) {
    __EGLvendorInfo *v = g_exports ? g_exports->getVendorFromDisplay(dpy) : NULL;
    if (!v || g_disp_idx[DI_QUERY_DMABUF_FMTS] < 0) return EGL_FALSE;
    typedef EGLBoolean (*fn_t)(EGLDisplay, EGLint, EGLint *, EGLint *);
    fn_t fn = (fn_t)g_exports->fetchDispatchEntry(v, g_disp_idx[DI_QUERY_DMABUF_FMTS]);
    return fn ? fn(dpy, max_f, fmts, num_f) : EGL_FALSE;
}
static EGLBoolean disp_eglQueryDmaBufModifiersEXT(EGLDisplay dpy, EGLint fmt, EGLint max_m,
                                                 uint64_t *mods, EGLBoolean *ext_only, EGLint *num_m) {
    __EGLvendorInfo *v = g_exports ? g_exports->getVendorFromDisplay(dpy) : NULL;
    if (!v || g_disp_idx[DI_QUERY_DMABUF_MODS] < 0) return EGL_FALSE;
    typedef EGLBoolean (*fn_t)(EGLDisplay, EGLint, EGLint, uint64_t *, EGLBoolean *, EGLint *);
    fn_t fn = (fn_t)g_exports->fetchDispatchEntry(v, g_disp_idx[DI_QUERY_DMABUF_MODS]);
    return fn ? fn(dpy, fmt, max_m, mods, ext_only, num_m) : EGL_FALSE;
}
static EGLBoolean disp_eglQueryDisplayAttribEXT(EGLDisplay dpy, EGLint attr, EGLAttrib *val) {
    __EGLvendorInfo *v = g_exports ? g_exports->getVendorFromDisplay(dpy) : NULL;
    if (!v || g_disp_idx[DI_QUERY_DPY_ATTRIB_EXT] < 0) return EGL_FALSE;
    typedef EGLBoolean (*fn_t)(EGLDisplay, EGLint, EGLAttrib *);
    fn_t fn = (fn_t)g_exports->fetchDispatchEntry(v, g_disp_idx[DI_QUERY_DPY_ATTRIB_EXT]);
    return fn ? fn(dpy, attr, val) : EGL_FALSE;
}

static void *uproot_egl_get_proc_address(const char *name);
static __eglMustCastToProperFunctionPointerType uproot_eglGetProcAddress(const char *procname) {
    return (__eglMustCastToProperFunctionPointerType)uproot_egl_get_proc_address(procname);
}

static void *uproot_egl_get_proc_address(const char *name) {
    if (!name) return NULL;
    if (strncmp(name, "gl", 2) == 0) {
        return uproot_gles_get_proc_address(name);
    }
    static const struct { const char *n; void *fn; } egl_procs[] = {
        { "eglGetDisplay",                 (void *)uproot_eglGetDisplay },
        { "eglGetPlatformDisplay",         (void *)uproot_eglGetPlatformDisplay },
        { "eglGetPlatformDisplayEXT",      (void *)uproot_eglGetPlatformDisplayEXT },
        { "eglInitialize",                 (void *)uproot_eglInitialize },
        { "eglTerminate",                  (void *)uproot_eglTerminate },
        { "eglQueryString",                (void *)uproot_eglQueryString },
        { "eglGetConfigs",                 (void *)uproot_eglGetConfigs },
        { "eglChooseConfig",               (void *)uproot_eglChooseConfig },
        { "eglGetConfigAttrib",            (void *)uproot_eglGetConfigAttrib },
        { "eglCreateWindowSurface",        (void *)uproot_eglCreateWindowSurface },
        { "eglCreatePlatformWindowSurface",(void *)uproot_eglCreatePlatformWindowSurface },
        { "eglCreatePlatformWindowSurfaceEXT",(void *)uproot_eglCreatePlatformWindowSurface },
        { "eglCreatePbufferSurface",       (void *)uproot_eglCreatePbufferSurface },
        { "eglCreatePbufferFromClientBuffer",(void *)uproot_eglCreatePbufferFromClientBuffer },
        { "eglCreatePixmapSurface",        (void *)uproot_eglCreatePixmapSurface },
        { "eglCreatePlatformPixmapSurface",(void *)uproot_eglCreatePlatformPixmapSurface },
        { "eglCreatePlatformPixmapSurfaceEXT",(void *)uproot_eglCreatePlatformPixmapSurface },
        { "eglDestroySurface",             (void *)uproot_eglDestroySurface },
        { "eglQuerySurface",               (void *)uproot_eglQuerySurface },
        { "eglSurfaceAttrib",              (void *)uproot_eglSurfaceAttrib },
        { "eglBindAPI",                    (void *)uproot_eglBindAPI },
        { "eglQueryAPI",                   (void *)uproot_eglQueryAPI },
        { "eglCreateContext",              (void *)uproot_eglCreateContext },
        { "eglDestroyContext",             (void *)uproot_eglDestroyContext },
        { "eglMakeCurrent",                (void *)uproot_eglMakeCurrent },
        { "eglGetCurrentContext",          (void *)uproot_eglGetCurrentContext },
        { "eglGetCurrentDisplay",          (void *)uproot_eglGetCurrentDisplay },
        { "eglGetCurrentSurface",          (void *)uproot_eglGetCurrentSurface },
        { "eglQueryContext",               (void *)uproot_eglQueryContext },
        { "eglSwapBuffers",                (void *)uproot_eglSwapBuffers },
        { "eglSwapBuffersWithDamageKHR",   (void *)uproot_eglSwapBuffersWithDamage },
        { "eglSwapBuffersWithDamageEXT",   (void *)uproot_eglSwapBuffersWithDamage },
        { "eglSwapInterval",               (void *)uproot_eglSwapInterval },
        { "eglWaitGL",                     (void *)uproot_eglWaitGL },
        { "eglWaitNative",                 (void *)uproot_eglWaitNative },
        { "eglWaitClient",                 (void *)uproot_eglWaitClient },
        { "eglReleaseThread",              (void *)uproot_eglReleaseThread },
        { "eglGetError",                   (void *)uproot_eglGetError },
        { "eglGetProcAddress",             (void *)uproot_eglGetProcAddress },
        { "eglCreateImage",                (void *)uproot_eglCreateImage },
        { "eglDestroyImage",               (void *)uproot_eglDestroyImageKHR },
        { "eglCreateImageKHR",             (void *)uproot_eglCreateImageKHR },
        { "eglDestroyImageKHR",            (void *)uproot_eglDestroyImageKHR },
        { "eglQueryDmaBufFormatsEXT",      (void *)uproot_eglQueryDmaBufFormatsEXT },
        { "eglQueryDmaBufModifiersEXT",    (void *)uproot_eglQueryDmaBufModifiersEXT },
        { "eglQueryDisplayAttribEXT",      (void *)uproot_eglQueryDisplayAttribEXT },
        { "eglQueryDisplayAttribKHR",      (void *)uproot_eglQueryDisplayAttribEXT },
        { "eglQueryDeviceAttribEXT",       (void *)uproot_eglQueryDeviceAttribEXT },
        { "eglQueryDeviceStringEXT",       (void *)uproot_eglQueryDeviceStringEXT },
        { "eglCreateSync",                 (void *)uproot_eglCreateSync },
        { "eglDestroySync",                (void *)uproot_eglDestroySyncKHR },
        { "eglClientWaitSync",             (void *)uproot_eglClientWaitSyncKHR },
        { "eglWaitSync",                   (void *)uproot_eglWaitSync },
        { "eglGetSyncAttrib",              (void *)uproot_eglGetSyncAttrib },
        { "eglCreateSyncKHR",              (void *)uproot_eglCreateSyncKHR },
        { "eglDestroySyncKHR",             (void *)uproot_eglDestroySyncKHR },
        { "eglClientWaitSyncKHR",          (void *)uproot_eglClientWaitSyncKHR },
        { "eglWaitSyncKHR",                (void *)uproot_eglWaitSyncKHR },
        { "eglGetSyncAttribKHR",           (void *)uproot_eglGetSyncAttribKHR },
        { "eglBindTexImage",               (void *)uproot_eglBindTexImage },
        { "eglReleaseTexImage",            (void *)uproot_eglReleaseTexImage },
        { "eglCopyBuffers",                (void *)uproot_eglCopyBuffers },
    };
    for (size_t i = 0; i < sizeof(egl_procs) / sizeof(egl_procs[0]); i++) {
        if (strcmp(name, egl_procs[i].n) == 0) return egl_procs[i].fn;
    }
    return NULL;
}

static void *uproot_egl_get_dispatch_address(const char *name) {
    if (!name) return NULL;
    if (strcmp(name, "eglCreateImageKHR") == 0)           return (void *)disp_eglCreateImageKHR;
    if (strcmp(name, "eglDestroyImageKHR") == 0)          return (void *)disp_eglDestroyImageKHR;
    if (strcmp(name, "eglCreateSyncKHR") == 0)            return (void *)disp_eglCreateSyncKHR;
    if (strcmp(name, "eglDestroySyncKHR") == 0)           return (void *)disp_eglDestroySyncKHR;
    if (strcmp(name, "eglClientWaitSyncKHR") == 0)        return (void *)disp_eglClientWaitSyncKHR;
    if (strcmp(name, "eglWaitSyncKHR") == 0)              return (void *)disp_eglWaitSyncKHR;
    if (strcmp(name, "eglGetSyncAttribKHR") == 0)         return (void *)disp_eglGetSyncAttribKHR;
    if (strcmp(name, "eglSwapBuffersWithDamageKHR") == 0) return (void *)disp_eglSwapDamageKHR;
    if (strcmp(name, "eglSwapBuffersWithDamageEXT") == 0) return (void *)disp_eglSwapDamageEXT;
    if (strcmp(name, "eglQueryDmaBufFormatsEXT") == 0)    return (void *)disp_eglQueryDmaBufFormatsEXT;
    if (strcmp(name, "eglQueryDmaBufModifiersEXT") == 0)  return (void *)disp_eglQueryDmaBufModifiersEXT;
    if (strcmp(name, "eglQueryDisplayAttribEXT") == 0)    return (void *)disp_eglQueryDisplayAttribEXT;
    if (strcmp(name, "eglQueryDisplayAttribKHR") == 0)    return (void *)disp_eglQueryDisplayAttribEXT;
    return NULL;
}

static void uproot_egl_set_dispatch_index(const char *name, int index) {
    if (!name) return;
    if (strcmp(name, "eglCreateImageKHR") == 0)           g_disp_idx[DI_CREATE_IMAGE_KHR] = index;
    else if (strcmp(name, "eglDestroyImageKHR") == 0)     g_disp_idx[DI_DESTROY_IMAGE_KHR] = index;
    else if (strcmp(name, "eglCreateSyncKHR") == 0)       g_disp_idx[DI_CREATE_SYNC_KHR] = index;
    else if (strcmp(name, "eglDestroySyncKHR") == 0)      g_disp_idx[DI_DESTROY_SYNC_KHR] = index;
    else if (strcmp(name, "eglClientWaitSyncKHR") == 0)   g_disp_idx[DI_CLIENT_WAIT_SYNC_KHR] = index;
    else if (strcmp(name, "eglWaitSyncKHR") == 0)         g_disp_idx[DI_WAIT_SYNC_KHR] = index;
    else if (strcmp(name, "eglGetSyncAttribKHR") == 0)    g_disp_idx[DI_GET_SYNC_ATTRIB_KHR] = index;
    else if (strcmp(name, "eglSwapBuffersWithDamageKHR") == 0) g_disp_idx[DI_SWAP_DAMAGE_KHR] = index;
    else if (strcmp(name, "eglSwapBuffersWithDamageEXT") == 0) g_disp_idx[DI_SWAP_DAMAGE_EXT] = index;
    else if (strcmp(name, "eglQueryDmaBufFormatsEXT") == 0)    g_disp_idx[DI_QUERY_DMABUF_FMTS] = index;
    else if (strcmp(name, "eglQueryDmaBufModifiersEXT") == 0)  g_disp_idx[DI_QUERY_DMABUF_MODS] = index;
    else if (strcmp(name, "eglQueryDisplayAttribEXT") == 0 ||
             strcmp(name, "eglQueryDisplayAttribKHR") == 0)    g_disp_idx[DI_QUERY_DPY_ATTRIB_EXT] = index;
}

static EGLBoolean uproot_egl_get_supports_api(EGLenum api) {
    return (api == EGL_OPENGL_ES_API) ? EGL_TRUE : EGL_FALSE;
}

static const char *uproot_egl_get_vendor_string(int name) {
    if (name == __EGL_VENDOR_STRING_PLATFORM_EXTENSIONS) {
        return "EGL_EXT_platform_base EGL_KHR_platform_x11 EGL_EXT_platform_x11 "
               "EGL_EXT_platform_xcb EGL_KHR_platform_wayland EGL_EXT_platform_wayland "
               "EGL_MESA_platform_surfaceless";
    }
    return NULL;
}

__attribute__((visibility("default")))
EGLBoolean __egl_Main(uint32_t version, const __EGLapiExports *exports,
                      __EGLvendorInfo *vendor, __EGLapiImports *imports) {
    if ((version >> 16) != 0 || !exports || !imports) return EGL_FALSE;
    g_exports = exports;
    g_vendor = vendor;

    imports->getPlatformDisplay = uproot_egl_get_platform_display;
    imports->getSupportsAPI     = uproot_egl_get_supports_api;
    imports->getVendorString    = uproot_egl_get_vendor_string;
    imports->getProcAddress     = uproot_egl_get_proc_address;
    imports->getDispatchAddress = uproot_egl_get_dispatch_address;
    imports->setDispatchIndex   = uproot_egl_set_dispatch_index;
    return EGL_TRUE;
}

#ifdef UGPU_EXPORT_DIRECT_API
/* Direct EGL 1.5 + KHR/EXT exports for non-libglvnd distros (e.g. Alpine musl). */
#define UGPU_EGL_EXPORT(pub, priv) \
    extern __typeof(priv) pub __attribute__((alias(#priv), visibility("default")))

UGPU_EGL_EXPORT(eglGetDisplay,                   uproot_eglGetDisplay);
UGPU_EGL_EXPORT(eglGetPlatformDisplay,           uproot_eglGetPlatformDisplay);
UGPU_EGL_EXPORT(eglGetPlatformDisplayEXT,        uproot_eglGetPlatformDisplayEXT);
UGPU_EGL_EXPORT(eglInitialize,                   uproot_eglInitialize);
UGPU_EGL_EXPORT(eglTerminate,                    uproot_eglTerminate);
UGPU_EGL_EXPORT(eglQueryString,                  uproot_eglQueryString);
UGPU_EGL_EXPORT(eglGetConfigs,                   uproot_eglGetConfigs);
UGPU_EGL_EXPORT(eglChooseConfig,                 uproot_eglChooseConfig);
UGPU_EGL_EXPORT(eglGetConfigAttrib,              uproot_eglGetConfigAttrib);
UGPU_EGL_EXPORT(eglCreateWindowSurface,          uproot_eglCreateWindowSurface);
UGPU_EGL_EXPORT(eglCreatePlatformWindowSurface,  uproot_eglCreatePlatformWindowSurface);
UGPU_EGL_EXPORT(eglCreatePlatformWindowSurfaceEXT, uproot_eglCreatePlatformWindowSurface);
UGPU_EGL_EXPORT(eglCreatePbufferSurface,         uproot_eglCreatePbufferSurface);
UGPU_EGL_EXPORT(eglCreatePbufferFromClientBuffer, uproot_eglCreatePbufferFromClientBuffer);
UGPU_EGL_EXPORT(eglCreatePixmapSurface,          uproot_eglCreatePixmapSurface);
UGPU_EGL_EXPORT(eglCreatePlatformPixmapSurface,  uproot_eglCreatePlatformPixmapSurface);
UGPU_EGL_EXPORT(eglCreatePlatformPixmapSurfaceEXT, uproot_eglCreatePlatformPixmapSurface);
UGPU_EGL_EXPORT(eglDestroySurface,               uproot_eglDestroySurface);
UGPU_EGL_EXPORT(eglQuerySurface,                 uproot_eglQuerySurface);
UGPU_EGL_EXPORT(eglSurfaceAttrib,                uproot_eglSurfaceAttrib);
UGPU_EGL_EXPORT(eglBindAPI,                      uproot_eglBindAPI);
UGPU_EGL_EXPORT(eglQueryAPI,                     uproot_eglQueryAPI);
UGPU_EGL_EXPORT(eglCreateContext,                uproot_eglCreateContext);
UGPU_EGL_EXPORT(eglDestroyContext,               uproot_eglDestroyContext);
UGPU_EGL_EXPORT(eglMakeCurrent,                  uproot_eglMakeCurrent);
UGPU_EGL_EXPORT(eglGetCurrentContext,            uproot_eglGetCurrentContext);
UGPU_EGL_EXPORT(eglGetCurrentDisplay,            uproot_eglGetCurrentDisplay);
UGPU_EGL_EXPORT(eglGetCurrentSurface,            uproot_eglGetCurrentSurface);
UGPU_EGL_EXPORT(eglQueryContext,                 uproot_eglQueryContext);
UGPU_EGL_EXPORT(eglSwapBuffers,                  uproot_eglSwapBuffers);
UGPU_EGL_EXPORT(eglSwapBuffersWithDamageKHR,     uproot_eglSwapBuffersWithDamage);
UGPU_EGL_EXPORT(eglSwapBuffersWithDamageEXT,     uproot_eglSwapBuffersWithDamage);
UGPU_EGL_EXPORT(eglSwapInterval,                 uproot_eglSwapInterval);
UGPU_EGL_EXPORT(eglWaitGL,                       uproot_eglWaitGL);
UGPU_EGL_EXPORT(eglWaitNative,                   uproot_eglWaitNative);
UGPU_EGL_EXPORT(eglWaitClient,                   uproot_eglWaitClient);
UGPU_EGL_EXPORT(eglReleaseThread,                uproot_eglReleaseThread);
UGPU_EGL_EXPORT(eglGetError,                     uproot_eglGetError);
UGPU_EGL_EXPORT(eglGetProcAddress,               uproot_eglGetProcAddress);
UGPU_EGL_EXPORT(eglCreateImage,                  uproot_eglCreateImage);
UGPU_EGL_EXPORT(eglDestroyImage,                 uproot_eglDestroyImageKHR);
UGPU_EGL_EXPORT(eglCreateImageKHR,               uproot_eglCreateImageKHR);
UGPU_EGL_EXPORT(eglDestroyImageKHR,              uproot_eglDestroyImageKHR);
UGPU_EGL_EXPORT(eglQueryDmaBufFormatsEXT,        uproot_eglQueryDmaBufFormatsEXT);
UGPU_EGL_EXPORT(eglQueryDmaBufModifiersEXT,      uproot_eglQueryDmaBufModifiersEXT);
UGPU_EGL_EXPORT(eglQueryDisplayAttribEXT,        uproot_eglQueryDisplayAttribEXT);
UGPU_EGL_EXPORT(eglQueryDisplayAttribKHR,        uproot_eglQueryDisplayAttribEXT);
UGPU_EGL_EXPORT(eglQueryDeviceAttribEXT,         uproot_eglQueryDeviceAttribEXT);
UGPU_EGL_EXPORT(eglQueryDeviceStringEXT,         uproot_eglQueryDeviceStringEXT);
UGPU_EGL_EXPORT(eglCreateSync,                   uproot_eglCreateSync);
UGPU_EGL_EXPORT(eglDestroySync,                  uproot_eglDestroySyncKHR);
UGPU_EGL_EXPORT(eglClientWaitSync,               uproot_eglClientWaitSyncKHR);
UGPU_EGL_EXPORT(eglWaitSync,                     uproot_eglWaitSync);
UGPU_EGL_EXPORT(eglGetSyncAttrib,                uproot_eglGetSyncAttrib);
UGPU_EGL_EXPORT(eglCreateSyncKHR,                uproot_eglCreateSyncKHR);
UGPU_EGL_EXPORT(eglDestroySyncKHR,               uproot_eglDestroySyncKHR);
UGPU_EGL_EXPORT(eglClientWaitSyncKHR,            uproot_eglClientWaitSyncKHR);
UGPU_EGL_EXPORT(eglWaitSyncKHR,                  uproot_eglWaitSyncKHR);
UGPU_EGL_EXPORT(eglGetSyncAttribKHR,             uproot_eglGetSyncAttribKHR);
UGPU_EGL_EXPORT(eglBindTexImage,                 uproot_eglBindTexImage);
UGPU_EGL_EXPORT(eglReleaseTexImage,              uproot_eglReleaseTexImage);
UGPU_EGL_EXPORT(eglCopyBuffers,                  uproot_eglCopyBuffers);
#endif
