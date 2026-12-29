/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
#ifndef UPROOT_GPU_WSI_H
#define UPROOT_GPU_WSI_H

#include <stdint.h>
#include "gles_egl_types.h"
#include "../common/uproot_gpu_proto.h"

#define UGPU_WSI_MAX_SLOTS        4
#define UGPU_WSI_MAX_DAMAGE_RECTS 8
#define WSI_FENCE_SLOT_READY      (-2) /* Wait on persistent wsi_slot_t.ready_efd (do NOT close!) */

typedef struct {
    int32_t x;
    int32_t y;
    int32_t w;
    int32_t h;
} wsi_rect_t;

typedef enum {
    WSI_KIND_SURFACELESS = 0,
    WSI_KIND_X11         = 1,
    WSI_KIND_WAYLAND     = 2,
} wsi_kind_t;

typedef struct {
    int       fd;        /* Host-exported /dmabuf or memfd */
    int       ready_efd; /* Optional persistent EFD_SEMAPHORE per slot (-1 if unused) */
    void     *map;       /* mmap'd backing FD (for bridge fallback) */
    uint32_t  stride;    /* pixels per row */
    uint32_t  buf_size;  /* bytes */
    uint32_t  backing_type;
} wsi_slot_t;

typedef struct wsi_display wsi_display_t;
typedef struct wsi_surface wsi_surface_t;

/* X11 WSI backend (runtime dlopen of libxcb / libX11-xcb) */
wsi_display_t *wsi_x11_open_display(EGLenum platform, void *native_dpy, uint32_t *out_visual_id, uint32_t *out_visual32_id);
void           wsi_x11_close_display(wsi_display_t *wd);
wsi_surface_t *wsi_x11_create_surface(wsi_display_t *wd, uintptr_t native_win, uint32_t *out_w, uint32_t *out_h);
void           wsi_x11_destroy_surface(wsi_surface_t *ws);
int            wsi_x11_query_size(wsi_surface_t *ws, uint32_t *out_w, uint32_t *out_h);
void           wsi_x11_set_slots(wsi_surface_t *ws, uint32_t w, uint32_t h,
                                 const wsi_slot_t *slots, uint32_t nslots);
void           wsi_x11_begin_swap(wsi_surface_t *ws);
void           wsi_x11_wait_slot(wsi_surface_t *ws, uint32_t slot_idx);
int            wsi_x11_can_async_present(wsi_surface_t *ws);
void           wsi_x11_pace_swap(wsi_surface_t *ws, int swap_interval);
int            wsi_x11_present(wsi_surface_t *ws, uint32_t slot_idx, int fence_fd);
int            wsi_x11_present_damage(wsi_surface_t *ws, uint32_t slot_idx, int fence_fd,
                                      const wsi_rect_t *rects, int n_rects);
void           wsi_x11_flush_sync(wsi_surface_t *ws);
int            wsi_x11_poll_resize(wsi_surface_t *ws, uint32_t *out_w, uint32_t *out_h);
void           wsi_x11_set_peer_fd(wsi_surface_t *ws, int sock_fd);
void           wsi_x11_mark_peer_dead(wsi_surface_t *ws);
int            wsi_x11_is_peer_dead(wsi_surface_t *ws);
const char    *wsi_x11_mode_name(wsi_surface_t *ws);

/* Wayland WSI backend (runtime dlopen of libwayland-client) */
wsi_display_t *wsi_wl_open_display(void *native_dpy);
void           wsi_wl_close_display(wsi_display_t *wd);
wsi_surface_t *wsi_wl_create_surface(wsi_display_t *wd, uintptr_t native_win, uint32_t *out_w, uint32_t *out_h);
void           wsi_wl_destroy_surface(wsi_surface_t *ws);
int            wsi_wl_query_size(wsi_surface_t *ws, uint32_t *out_w, uint32_t *out_h);
int            wsi_wl_has_pending_resize(wsi_surface_t *ws, uint32_t *out_w, uint32_t *out_h);
void           wsi_wl_set_slots(wsi_surface_t *ws, uint32_t w, uint32_t h,
                                const wsi_slot_t *slots, uint32_t nslots);
void           wsi_wl_begin_swap(wsi_surface_t *ws, int swap_interval);
int            wsi_wl_acquire_slot(wsi_surface_t *ws, int swap_interval);
int            wsi_wl_present(wsi_surface_t *ws, uint32_t slot_idx, int fence_fd);
int            wsi_wl_present_damage(wsi_surface_t *ws, uint32_t slot_idx, int fence_fd,
                                     int swap_interval, const wsi_rect_t *rects, int n_rects);

/* Shared helpers: wait on one-shot sync_file FD (closes) or persistent EFD_SEMAPHORE (keeps open) */
void wsi_wait_fence(int fence_fd);
void wsi_wait_persistent_efd(int efd);

#endif /* UPROOT_GPU_WSI_H */
