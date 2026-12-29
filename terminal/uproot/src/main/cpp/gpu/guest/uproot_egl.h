/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
#ifndef UPROOT_GUEST_EGL_H
#define UPROOT_GUEST_EGL_H

#include "gles_egl_types.h"
#include "../common/uproot_gpu_proto.h"
#include "../common/uproot_gpu_ring.h"

/* Thread-local connection & current GLES client state shared between uproot_egl.c & uproot_gles.c */
#define UGPU_MAX_ATTRIBS   32
#define UGPU_MAX_VAOS      128
#define UGPU_MAX_MAPPED    32
#define UGPU_CAP_CACHE_MAX 64

typedef struct {
    uint32_t pname;
    uint8_t  kind; /* 1=int, 2=float, 3=bool, 4=int64 */
    uint8_t  len;
    uint8_t  data[16];
} ugpu_cap_entry_t;

typedef struct {
    uint8_t valid;
    int32_t range[2];
    int32_t prec;
} ugpu_prec_entry_t;

typedef struct {
    GLboolean   enabled;
    GLint       size;
    GLenum      type;
    GLboolean   normalized;
    GLboolean   is_integer;
    GLsizei     stride;
    GLuint      divisor;
    GLuint      vbo_id;      /* 0 => client-side CPU pointer! */
    const void *client_ptr;
} ugpu_attrib_state_t;

typedef struct {
    GLuint              vao_id;
    int                 used;
    GLuint              elem_buf;
    ugpu_attrib_state_t attribs[UGPU_MAX_ATTRIBS];
} ugpu_vao_state_t;

typedef struct {
    int        used;
    GLenum     target;
    GLuint     buf_id;
    GLintptr   offset;
    GLsizeiptr length;
    GLbitfield access;
    uint8_t   *shadow;
} ugpu_mapped_buf_t;

typedef struct {
    /* Bound buffers */
    GLuint array_buf;
    GLuint pixel_unpack_buf;
    GLuint pixel_pack_buf;
    GLuint uniform_buf;
    GLuint copy_read_buf;
    GLuint copy_write_buf;
    GLuint tf_buf;
    GLuint ssbo_buf;
    GLuint draw_fbo;
    GLuint read_fbo;
    GLenum active_tex;

    /* Pixel store parameters */
    GLint unpack_align;
    GLint unpack_row_len;
    GLint unpack_skip_rows;
    GLint unpack_skip_pixels;
    GLint unpack_img_height;
    GLint unpack_skip_images;
    GLint pack_align;
    GLint pack_row_len;
    GLint pack_skip_rows;
    GLint pack_skip_pixels;

    /* VAO 0 (default) + named VAOs */
    GLuint           cur_vao;
    ugpu_vao_state_t default_vao;
    ugpu_vao_state_t vaos[UGPU_MAX_VAOS];

    /* Mapped buffer shadows */
    ugpu_mapped_buf_t mapped[UGPU_MAX_MAPPED];

    /* Cached strings from host (valid for lifetime of context) */
    char *str_vendor;
    char *str_renderer;
    char *str_version;
    char *str_glsl;
    char *str_exts;
    char *ext_tokens[512];
    int   num_ext_tokens;
    int   total_ext_tokens;
    int   ext_tokens_parsed;

    /* Per-context immutable implementation-cap & shader-precision caches (0 hardcodes) */
    ugpu_cap_entry_t  cap_cache[UGPU_CAP_CACHE_MAX];
    uint32_t          cap_cache_cnt;
    ugpu_prec_entry_t prec_cache[12];
} ugpu_gl_ctx_state_t;

ugpu_ring_t         *uproot_gles_ring(void);
ugpu_gl_ctx_state_t *uproot_gles_ctx_state(void);
void                 uproot_egl_maybe_resize_before_draw(GLsizei vp_w, GLsizei vp_h);
void                 uproot_gles_state_init(ugpu_gl_ctx_state_t *st);
void                 uproot_gles_state_free(ugpu_gl_ctx_state_t *st);
void                *uproot_gles_get_proc_address(const char *name);

#endif /* UPROOT_GUEST_EGL_H */
