/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Phase 7 Endgame — Host Virtual /dev/dri/renderD128 Backend (uproot-gpud).
 * Lazily dlopen()s libvirglrenderer.so (VirGL + VirGL2 + Venus) on a dedicated
 * single-owner renderer thread so multi-process & multi-thread stock Mesa
 * guests (virtio_gpu_dri.so, libvulkan_virtio.so, zink_dri.so, libgbm,
 * libEGL_mesa) share one thread-safe host virglrenderer instance with 0 leaks.
 */
#ifndef UPROOT_VDRM_HOST_H
#define UPROOT_VDRM_HOST_H

#include <stdint.h>

/* Initialize virglrenderer backend for --enable-vdrm (mode_mask = UGPU_VDRM_CAP_*).
 * Returns 0 on success (writes active capset bitmask to *out_capsets if non-NULL), -1 on failure. */
int ugpu_vdrm_host_init(uint32_t mode_mask, int verbose, uint32_t *out_capsets);

/* Clean shutdown of virglrenderer thread & resources (0 orphan virgl_render_server). */
void ugpu_vdrm_host_shutdown(void);

/* Serve one guest /dev/dri/renderD128 client connection (takes ownership of cfd).
 * Called from render_thread_main after peeking UGPU_VDRM_MAGIC on the first 4 bytes. */
void ugpu_vdrm_client_main(int cfd);

#endif /* UPROOT_VDRM_HOST_H */
