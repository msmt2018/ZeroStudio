/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
#define _GNU_SOURCE
#include "uproot_egl.h"
#include "../common/gles_opcodes_gen.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

/* Include 142 auto-generated scalar GLES 2.0-3.2 functions & proc table */
#include "gles_guest_gen.inc"

void uproot_gles_state_init(ugpu_gl_ctx_state_t *st) {
    memset(st, 0, sizeof(*st));
    st->unpack_align = 4;
    st->pack_align = 4;
    st->active_tex = 0x84C0U; /* GL_TEXTURE0 */
}

void uproot_gles_state_free(ugpu_gl_ctx_state_t *st) {
    if (!st) return;
    for (int i = 0; i < UGPU_MAX_MAPPED; i++) {
        free(st->mapped[i].shadow);
        st->mapped[i].shadow = NULL;
        st->mapped[i].used = 0;
    }
    free(st->str_vendor);
    free(st->str_renderer);
    free(st->str_version);
    free(st->str_glsl);
    free(st->str_exts);
    for (int i = 0; i < st->num_ext_tokens; i++) free(st->ext_tokens[i]);
    memset(st, 0, sizeof(*st));
}

static ugpu_vao_state_t *get_cur_vao(ugpu_gl_ctx_state_t *st) {
    if (!st) return NULL;
    if (st->cur_vao == 0) return &st->default_vao;
    for (int i = 0; i < UGPU_MAX_VAOS; i++) {
        if (st->vaos[i].used && st->vaos[i].vao_id == st->cur_vao) return &st->vaos[i];
    }
    for (int i = 0; i < UGPU_MAX_VAOS; i++) {
        if (!st->vaos[i].used) {
            memset(&st->vaos[i], 0, sizeof(st->vaos[i]));
            st->vaos[i].used = 1;
            st->vaos[i].vao_id = st->cur_vao;
            return &st->vaos[i];
        }
    }
    return &st->default_vao;
}

static GLuint get_bound_buf_for_target(ugpu_gl_ctx_state_t *st, GLenum target) {
    if (!st) return 0;
    switch (target) {
    case GL_ARRAY_BUFFER:              return st->array_buf;
    case GL_ELEMENT_ARRAY_BUFFER:      return get_cur_vao(st)->elem_buf;
    case GL_PIXEL_UNPACK_BUFFER:       return st->pixel_unpack_buf;
    case GL_PIXEL_PACK_BUFFER:         return st->pixel_pack_buf;
    case GL_UNIFORM_BUFFER:            return st->uniform_buf;
    case GL_COPY_READ_BUFFER:          return st->copy_read_buf;
    case GL_COPY_WRITE_BUFFER:         return st->copy_write_buf;
    case GL_TRANSFORM_FEEDBACK_BUFFER: return st->tf_buf;
    case GL_SHADER_STORAGE_BUFFER:     return st->ssbo_buf;
    default:                           return 0;
    }
}

static void send_tracked_sub(ugpu_ring_t *r, uint32_t sub, uint32_t a0, uint32_t a1, uint32_t a2, int64_t p0, int64_t p1) {
    struct { uint32_t sub, a0, a1, a2; int64_t p0, p1; } req = { sub, a0, a1, a2, p0, p1 };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_IS_OBJECT, 0, &req, sizeof(req));
}

/* ---- Helpers for pixel & vertex byte-size calculations ---- */
static size_t gl_type_size(GLenum type) {
    switch (type) {
    case GL_BYTE:
    case GL_UNSIGNED_BYTE:  return 1;
    case GL_SHORT:
    case GL_UNSIGNED_SHORT:
    case GL_HALF_FLOAT:
    case 0x8D61 /* GL_HALF_FLOAT_OES */: return 2;
    case GL_INT:
    case GL_UNSIGNED_INT:
    case GL_FLOAT:
    case GL_FIXED:          return 4;
    default:                return 4;
    }
}

static size_t gl_pixel_bpp(GLenum format, GLenum type) {
    switch (type) {
    case 0x8032 /* GL_UNSIGNED_BYTE_3_3_2 */:
    case 0x8362 /* GL_UNSIGNED_BYTE_2_3_3_REV */: return 1;
    case GL_UNSIGNED_SHORT_5_6_5:
    case 0x8364 /* GL_UNSIGNED_SHORT_5_6_5_REV */:
    case GL_UNSIGNED_SHORT_4_4_4_4:
    case 0x8365 /* GL_UNSIGNED_SHORT_4_4_4_4_REV */:
    case GL_UNSIGNED_SHORT_5_5_5_1:
    case 0x8366 /* GL_UNSIGNED_SHORT_1_5_5_5_REV */: return 2;
    case 0x8035 /* GL_UNSIGNED_INT_8_8_8_8 */:
    case 0x8367 /* GL_UNSIGNED_INT_8_8_8_8_REV */:
    case 0x8036 /* GL_UNSIGNED_INT_10_10_10_2 */:
    case GL_UNSIGNED_INT_2_10_10_10_REV:
    case GL_INT_2_10_10_10_REV:
    case GL_UNSIGNED_INT_10F_11F_11F_REV:
    case GL_UNSIGNED_INT_5_9_9_9_REV:
    case GL_UNSIGNED_INT_24_8:           return 4;
    case GL_FLOAT_32_UNSIGNED_INT_24_8_REV: return 8;
    default: break;
    }
    size_t comps = 4;
    switch (format) {
    case GL_RED:
    case GL_RED_INTEGER:
    case GL_ALPHA:
    case GL_LUMINANCE:
    case GL_DEPTH_COMPONENT: comps = 1; break;
    case GL_RG:
    case GL_RG_INTEGER:
    case GL_LUMINANCE_ALPHA: comps = 2; break;
    case GL_RGB:
    case GL_RGB_INTEGER:     comps = 3; break;
    case GL_RGBA:
    case GL_RGBA_INTEGER:
    case GL_BGRA_EXT:        comps = 4; break;
    default:                 comps = 4; break;
    }
    return comps * gl_type_size(type);
}

static size_t gl_image_bytes(int width, int height, int depth, GLenum format, GLenum type,
                             int align, int row_len, int skip_rows, int skip_pixels,
                             int img_height, int skip_images) {
    if (width <= 0 || height <= 0 || depth <= 0) return 0;
    size_t bpp = gl_pixel_bpp(format, type);
    size_t rpx = (row_len > 0) ? (size_t)row_len : (size_t)width;
    size_t row_b = rpx * bpp;
    size_t al = (align == 1 || align == 2 || align == 4 || align == 8) ? (size_t)align : 4UL;
    size_t stride = (row_b + al - 1UL) & ~(al - 1UL);
    size_t ih = (img_height > 0) ? (size_t)img_height : (size_t)height;
    size_t prefix_rows = (size_t)skip_images * ih + (size_t)(depth - 1) * ih + (size_t)skip_rows;
    size_t last_row = ((size_t)skip_pixels + (size_t)width) * bpp;
    return (prefix_rows + (size_t)(height - 1)) * stride + last_row;
}

/* Send packet with large trailing data: inline if <= 64 KiB, else sync via 2 MiB bulk arena */
static void send_with_data(ugpu_ring_t *r, uint32_t op, const void *hdr, uint32_t hlen,
                           const void *data, size_t dlen) {
    if (!data || dlen == 0) {
        (void)ugpu_guest_send_async(r, op, 0, hdr, hlen);
        return;
    }
    if (hlen + dlen <= 65536UL) {
        uint32_t new_tail = 0;
        uint8_t *dst = (uint8_t *)ugpu_c2h_begin(r, op, hlen + (uint32_t)dlen, 0, &new_tail);
        if (!dst) return;
        memcpy(dst, hdr, hlen);
        memcpy(dst + hlen, data, dlen);
        ugpu_c2h_commit(r, new_tail, 0);
        return;
    }
    if (dlen <= r->bulk_cap) {
        /* Copy into bulk staging arena and do SYNC call so host finishes reading bulk_buf before return */
        memcpy(r->bulk_buf, data, dlen);
        (void)ugpu_guest_call_sync(r, op, UGPU_FLAG_BULK, hdr, hlen, NULL, 0, NULL, NULL, NULL, 0, NULL);
    }
}

/* ---- Hand-Written / Stateful GLES 2.0-3.2 Entrypoints ---- */

static const GLubyte *uproot_glGetString(GLenum name) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r || !st) return NULL;
    char **slot = NULL;
    switch (name) {
    case GL_VENDOR:   slot = &st->str_vendor; break;
    case GL_RENDERER: slot = &st->str_renderer; break;
    case GL_VERSION:  slot = &st->str_version; break;
    case GL_SHADING_LANGUAGE_VERSION: slot = &st->str_glsl; break;
    case GL_EXTENSIONS: slot = &st->str_exts; break;
    default: break;
    }
    if (slot && *slot) return (const GLubyte *)*slot;
    const void *rep = NULL;
    uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_STRING, 0, &name, 4, NULL, 0, &rep, &rlen, NULL, 0, NULL) != 0 || rlen == 0)
        return NULL;
    char *copy = (char *)malloc(rlen + 1);
    if (!copy) return NULL;
    memcpy(copy, rep, rlen);
    copy[rlen] = '\0';
    if (slot) { *slot = copy; return (const GLubyte *)*slot; }
    return (const GLubyte *)copy;
}

static ugpu_vao_state_t *find_cur_vao_exact(ugpu_gl_ctx_state_t *st) {
    if (!st) return NULL;
    if (st->cur_vao == 0) return &st->default_vao;
    for (int i = 0; i < UGPU_MAX_VAOS; i++) {
        if (st->vaos[i].used && st->vaos[i].vao_id == st->cur_vao) return &st->vaos[i];
    }
    return NULL;
}

static int is_immutable_gl_cap(GLenum pname) {
    switch (pname) {
    case 0x821B: /* GL_MAJOR_VERSION */
    case 0x821C: /* GL_MINOR_VERSION */
    case 0x0D33: /* GL_MAX_TEXTURE_SIZE */
    case 0x851C: /* GL_MAX_CUBE_MAP_TEXTURE_SIZE */
    case 0x8073: /* GL_MAX_3D_TEXTURE_SIZE */
    case 0x88FF: /* GL_MAX_ARRAY_TEXTURE_LAYERS */
    case 0x84E8: /* GL_MAX_RENDERBUFFER_SIZE */
    case 0x0D3A: /* GL_MAX_VIEWPORT_DIMS */
    case 0x8869: /* GL_MAX_VERTEX_ATTRIBS */
    case 0x8DFB: /* GL_MAX_VERTEX_UNIFORM_VECTORS */
    case 0x8DFD: /* GL_MAX_FRAGMENT_UNIFORM_VECTORS */
    case 0x8DFC: /* GL_MAX_VARYING_VECTORS */
    case 0x8B4D: /* GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS */
    case 0x8872: /* GL_MAX_TEXTURE_IMAGE_UNITS */
    case 0x8B4C: /* GL_MAX_VERTEX_TEXTURE_IMAGE_UNITS */
    case 0x8824: /* GL_MAX_DRAW_BUFFERS */
    case 0x8CDF: /* GL_MAX_COLOR_ATTACHMENTS */
    case 0x8D57: /* GL_MAX_SAMPLES */
    case 0x8A2F: /* GL_MAX_UNIFORM_BUFFER_BINDINGS */
    case 0x8A30: /* GL_MAX_UNIFORM_BLOCK_SIZE */
    case 0x8A34: /* GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT */
    case 0x8A2E: /* GL_MAX_COMBINED_UNIFORM_BLOCKS */
    case 0x8A2B: /* GL_MAX_VERTEX_UNIFORM_BLOCKS */
    case 0x8A2D: /* GL_MAX_FRAGMENT_UNIFORM_BLOCKS */
    case 0x8B4A: /* GL_MAX_VERTEX_UNIFORM_COMPONENTS */
    case 0x8B49: /* GL_MAX_FRAGMENT_UNIFORM_COMPONENTS */
    case 0x80E8: /* GL_MAX_ELEMENTS_VERTICES */
    case 0x80E9: /* GL_MAX_ELEMENTS_INDICES */
    case 0x84FD: /* GL_MAX_TEXTURE_LOD_BIAS */
    case 0x86A2: /* GL_NUM_COMPRESSED_TEXTURE_FORMATS */
    case 0x8DF9: /* GL_NUM_SHADER_BINARY_FORMATS */
    case 0x87FE: /* GL_NUM_PROGRAM_BINARY_FORMATS */
    case 0x0D50: /* GL_SUBPIXEL_BITS */
    case 0x84FF: /* GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT */
    case 0x90DD: /* GL_MAX_SHADER_STORAGE_BUFFER_BINDINGS */
    case 0x90DF: /* GL_SHADER_STORAGE_BUFFER_OFFSET_ALIGNMENT */
    case 0x90EB: /* GL_MAX_COMPUTE_WORK_GROUP_INVOCATIONS */
    case 0x8DFA: /* GL_SHADER_COMPILER */
    case 0x846D: /* GL_ALIASED_POINT_SIZE_RANGE */
    case 0x846E: /* GL_ALIASED_LINE_WIDTH_RANGE */
    case 0x9111: /* GL_MAX_SERVER_WAIT_TIMEOUT */
    case 0x8D6B: /* GL_MAX_ELEMENT_INDEX */
        return 1;
    default:
        return 0;
    }
}

static int cap_cache_lookup(const ugpu_gl_ctx_state_t *st, GLenum pname, uint8_t kind, void *out) {
    if (!st) return 0;
    for (uint32_t i = 0; i < st->cap_cache_cnt; i++) {
        if (st->cap_cache[i].pname == pname && st->cap_cache[i].kind == kind) {
            memcpy(out, st->cap_cache[i].data, st->cap_cache[i].len);
            return 1;
        }
    }
    return 0;
}

static void cap_cache_store(ugpu_gl_ctx_state_t *st, GLenum pname, uint8_t kind, const void *src, uint32_t len) {
    if (!st || len == 0 || len > 16U || st->cap_cache_cnt >= UGPU_CAP_CACHE_MAX) return;
    ugpu_cap_entry_t *e = &st->cap_cache[st->cap_cache_cnt++];
    e->pname = pname;
    e->kind = kind;
    e->len = (uint8_t)len;
    memcpy(e->data, src, len);
}

static void ensure_ext_tokens(ugpu_gl_ctx_state_t *st) {
    if (!st || st->ext_tokens_parsed) return;
    const GLubyte *exts = uproot_glGetString(GL_EXTENSIONS);
    if (!exts) return;
    st->ext_tokens_parsed = 1;
    const char *p = (const char *)exts;
    while (*p) {
        while (*p == ' ') p++;
        if (!*p) break;
        const char *s = p;
        while (*p && *p != ' ') p++;
        size_t len = (size_t)(p - s);
        if (len == 0) continue;
        if (st->num_ext_tokens < 512) {
            char *tok = (char *)malloc(len + 1);
            if (tok) {
                memcpy(tok, s, len);
                tok[len] = '\0';
                st->ext_tokens[st->num_ext_tokens] = tok;
            }
            st->num_ext_tokens++;
        }
        st->total_ext_tokens++;
    }
}

static const GLubyte *uproot_glGetStringi(GLenum name, GLuint index) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r || !st) return NULL;
    if (name == GL_EXTENSIONS) {
        ensure_ext_tokens(st);
        if (st->ext_tokens_parsed && (int)index < st->num_ext_tokens && st->ext_tokens[index]) {
            return (const GLubyte *)st->ext_tokens[index];
        }
    }
    uint32_t req[2] = { name, index };
    const void *rep = NULL;
    uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_STRINGI, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) != 0 || rlen == 0)
        return NULL;
    char *copy = (char *)malloc(rlen + 1);
    if (!copy) return NULL;
    memcpy(copy, rep, rlen);
    copy[rlen] = '\0';
    if (name == GL_EXTENSIONS && index < 512 && !st->ext_tokens[index]) {
        st->ext_tokens[index] = copy;
        if ((int)index + 1 > st->num_ext_tokens) st->num_ext_tokens = (int)index + 1;
    }
    return (const GLubyte *)copy;
}

static GLenum uproot_glGetError(void) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r) return GL_NO_ERROR;
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_ERROR, 0, NULL, 0, NULL, 0, &rep, &rlen, NULL, 0, NULL) != 0 || rlen < 4)
        return GL_NO_ERROR;
    GLenum e = 0; memcpy(&e, rep, 4);
    return e;
}

static void uproot_glGetIntegerv(GLenum pname, GLint *data) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !data) return;
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (st) {
        /* 1. Context-local bindings & pixel-store state (GLES 3.2 §5.1: never shared across contexts!) */
        switch (pname) {
        case 0x8894: /* GL_ARRAY_BUFFER_BINDING */              *data = (GLint)st->array_buf; return;
        case 0x8895: /* GL_ELEMENT_ARRAY_BUFFER_BINDING */ {
            ugpu_vao_state_t *v = find_cur_vao_exact(st);
            if (v) { *data = (GLint)v->elem_buf; return; }
            break;
        }
        case 0x88EF: /* GL_PIXEL_UNPACK_BUFFER_BINDING */       *data = (GLint)st->pixel_unpack_buf; return;
        case 0x88ED: /* GL_PIXEL_PACK_BUFFER_BINDING */         *data = (GLint)st->pixel_pack_buf; return;
        case 0x8A28: /* GL_UNIFORM_BUFFER_BINDING */            *data = (GLint)st->uniform_buf; return;
        case 0x8F36: /* GL_COPY_READ_BUFFER_BINDING */          *data = (GLint)st->copy_read_buf; return;
        case 0x8F37: /* GL_COPY_WRITE_BUFFER_BINDING */         *data = (GLint)st->copy_write_buf; return;
        case 0x8C8F: /* GL_TRANSFORM_FEEDBACK_BUFFER_BINDING */ *data = (GLint)st->tf_buf; return;
        case 0x90D3: /* GL_SHADER_STORAGE_BUFFER_BINDING */     *data = (GLint)st->ssbo_buf; return;
        case 0x85B5: /* GL_VERTEX_ARRAY_BINDING */              *data = (GLint)st->cur_vao; return;
        case 0x8CA6: /* GL_FRAMEBUFFER_BINDING / DRAW_FBO */    *data = (GLint)st->draw_fbo; return;
        case 0x8CAA: /* GL_READ_FRAMEBUFFER_BINDING */          *data = (GLint)st->read_fbo; return;
        case 0x84E0: /* GL_ACTIVE_TEXTURE */
            if (st->active_tex != 0) { *data = (GLint)st->active_tex; return; }
            break;
        case 0x0CF5: /* GL_UNPACK_ALIGNMENT */                  *data = st->unpack_align; return;
        case 0x0CF2: /* GL_UNPACK_ROW_LENGTH */                 *data = st->unpack_row_len; return;
        case 0x0CF3: /* GL_UNPACK_SKIP_ROWS */                  *data = st->unpack_skip_rows; return;
        case 0x0CF4: /* GL_UNPACK_SKIP_PIXELS */                *data = st->unpack_skip_pixels; return;
        case 0x806E: /* GL_UNPACK_IMAGE_HEIGHT */               *data = st->unpack_img_height; return;
        case 0x806D: /* GL_UNPACK_SKIP_IMAGES */                *data = st->unpack_skip_images; return;
        case 0x0D05: /* GL_PACK_ALIGNMENT */                    *data = st->pack_align; return;
        case 0x0D02: /* GL_PACK_ROW_LENGTH */                   *data = st->pack_row_len; return;
        case 0x0D03: /* GL_PACK_SKIP_ROWS */                    *data = st->pack_skip_rows; return;
        case 0x0D04: /* GL_PACK_SKIP_PIXELS */                  *data = st->pack_skip_pixels; return;
        case 0x821D: /* GL_NUM_EXTENSIONS */
            ensure_ext_tokens(st);
            if (st->ext_tokens_parsed) { *data = (GLint)st->total_ext_tokens; return; }
            break;
        default: break;
        }
        /* 2. Immutable per-context implementation limits (queried once from real host driver) */
        if (is_immutable_gl_cap(pname) && cap_cache_lookup(st, pname, 1, data)) {
            return;
        }
    }
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_INTEGERV, 0, &pname, 4, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4) {
        memcpy(data, rep, rlen);
        if (st && is_immutable_gl_cap(pname)) cap_cache_store(st, pname, 1, rep, rlen);
    }
}

static void uproot_glGetFloatv(GLenum pname, GLfloat *data) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !data) return;
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (st && is_immutable_gl_cap(pname) && cap_cache_lookup(st, pname, 2, data)) return;
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_FLOATV, 0, &pname, 4, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4) {
        memcpy(data, rep, rlen);
        if (st && is_immutable_gl_cap(pname)) cap_cache_store(st, pname, 2, rep, rlen);
    }
}

static void uproot_glGetBooleanv(GLenum pname, GLboolean *data) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !data) return;
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (st && is_immutable_gl_cap(pname) && cap_cache_lookup(st, pname, 3, data)) return;
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_BOOLEANV, 0, &pname, 4, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 1) {
        memcpy(data, rep, rlen);
        if (st && is_immutable_gl_cap(pname)) cap_cache_store(st, pname, 3, rep, rlen);
    }
}

static void uproot_glGetInteger64v(GLenum pname, GLint64 *data) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !data) return;
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (st && is_immutable_gl_cap(pname) && cap_cache_lookup(st, pname, 4, data)) return;
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_INTEGER64V, 0, &pname, 4, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 8) {
        memcpy(data, rep, 8);
        if (st && is_immutable_gl_cap(pname)) cap_cache_store(st, pname, 4, rep, 8);
    }
}

static void uproot_glGetIntegeri_v(GLenum target, GLuint index, GLint *data) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !data) return;
    uint32_t req[2] = { target, index };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_INTEGERI_V, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(data, rep, 4);
}

static void uproot_glGetInteger64i_v(GLenum target, GLuint index, GLint64 *data) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !data) return;
    uint32_t req[2] = { target, index };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_INTEGER64I_V, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 8)
        memcpy(data, rep, 8);
}

static void uproot_glGetBooleani_v(GLenum target, GLuint index, GLboolean *data) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !data) return;
    uint32_t req[2] = { target, index };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_BOOLEANI_V, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 1)
        memcpy(data, rep, 1);
}

static void gen_objects_common(uint32_t kind, GLsizei n, GLuint *ids) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || n <= 0 || !ids) return;
    uint32_t req[2] = { kind, (uint32_t)n };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GEN_OBJECTS, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 &&
        rlen >= (uint32_t)n * 4U) {
        memcpy(ids, rep, (size_t)n * 4U);
    }
}

static void del_objects_common(uint32_t kind, GLsizei n, const GLuint *ids) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || n <= 0 || !ids) return;
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (st && kind == UGPU_OBJ_VERTEX_ARRAY) {
        for (GLsizei j = 0; j < n; j++) {
            if (ids[j] == 0) continue;
            if (st->cur_vao == ids[j]) st->cur_vao = 0;
            for (int i = 0; i < UGPU_MAX_VAOS; i++) {
                if (st->vaos[i].used && st->vaos[i].vao_id == ids[j]) st->vaos[i].used = 0;
            }
        }
    } else if (st && kind == UGPU_OBJ_BUFFER) {
        /* Per GLES 3.0 spec §2.9: deleting a bound buffer resets its binding to 0.
         * Critical for PBOs so subsequent CPU glTexSubImage2D never mistakes a pointer for pbo_off! */
        for (GLsizei j = 0; j < n; j++) {
            GLuint id = ids[j];
            if (id == 0) continue;
            if (st->array_buf == id)        st->array_buf = 0;
            if (st->pixel_unpack_buf == id) st->pixel_unpack_buf = 0;
            if (st->pixel_pack_buf == id)   st->pixel_pack_buf = 0;
            if (st->uniform_buf == id)      st->uniform_buf = 0;
            if (st->copy_read_buf == id)    st->copy_read_buf = 0;
            if (st->copy_write_buf == id)   st->copy_write_buf = 0;
            if (st->tf_buf == id)           st->tf_buf = 0;
            if (st->ssbo_buf == id)         st->ssbo_buf = 0;
            if (st->default_vao.elem_buf == id) st->default_vao.elem_buf = 0;
            for (int i = 0; i < UGPU_MAX_VAOS; i++) {
                if (st->vaos[i].used && st->vaos[i].elem_buf == id) st->vaos[i].elem_buf = 0;
            }
            for (int i = 0; i < UGPU_MAX_MAPPED; i++) {
                if (st->mapped[i].used && st->mapped[i].buf_id == id) {
                    free(st->mapped[i].shadow);
                    st->mapped[i].shadow = NULL;
                    st->mapped[i].used = 0;
                }
            }
        }
    } else if (st && kind == UGPU_OBJ_FRAMEBUFFER) {
        /* Per GLES 3.0 spec §4.4.1: deleting a bound framebuffer resets its binding to 0 */
        for (GLsizei j = 0; j < n; j++) {
            GLuint id = ids[j];
            if (id == 0) continue;
            if (st->draw_fbo == id) st->draw_fbo = 0;
            if (st->read_fbo == id) st->read_fbo = 0;
        }
    }
    uint32_t hdr[2] = { kind, (uint32_t)n };
    send_with_data(r, UGPU_OP_GL_DELETE_OBJECTS, hdr, 8, ids, (size_t)n * 4U);
}

static void uproot_glGenBuffers(GLsizei n, GLuint *b)            { gen_objects_common(UGPU_OBJ_BUFFER, n, b); }
static void uproot_glDeleteBuffers(GLsizei n, const GLuint *b)   { del_objects_common(UGPU_OBJ_BUFFER, n, b); }
static void uproot_glGenTextures(GLsizei n, GLuint *b)           { gen_objects_common(UGPU_OBJ_TEXTURE, n, b); }
static void uproot_glDeleteTextures(GLsizei n, const GLuint *b)  { del_objects_common(UGPU_OBJ_TEXTURE, n, b); }
static void uproot_glGenFramebuffers(GLsizei n, GLuint *b)       { gen_objects_common(UGPU_OBJ_FRAMEBUFFER, n, b); }
static void uproot_glDeleteFramebuffers(GLsizei n, const GLuint *b){ del_objects_common(UGPU_OBJ_FRAMEBUFFER, n, b); }
static void uproot_glGenRenderbuffers(GLsizei n, GLuint *b)      { gen_objects_common(UGPU_OBJ_RENDERBUFFER, n, b); }
static void uproot_glDeleteRenderbuffers(GLsizei n, const GLuint *b){ del_objects_common(UGPU_OBJ_RENDERBUFFER, n, b); }
static void uproot_glGenVertexArrays(GLsizei n, GLuint *b)       { gen_objects_common(UGPU_OBJ_VERTEX_ARRAY, n, b); }
static void uproot_glDeleteVertexArrays(GLsizei n, const GLuint *b){ del_objects_common(UGPU_OBJ_VERTEX_ARRAY, n, b); }
static void uproot_glGenQueries(GLsizei n, GLuint *b)            { gen_objects_common(UGPU_OBJ_QUERY, n, b); }
static void uproot_glDeleteQueries(GLsizei n, const GLuint *b)   { del_objects_common(UGPU_OBJ_QUERY, n, b); }
static void uproot_glGenSamplers(GLsizei n, GLuint *b)           { gen_objects_common(UGPU_OBJ_SAMPLER, n, b); }
static void uproot_glDeleteSamplers(GLsizei n, const GLuint *b)  { del_objects_common(UGPU_OBJ_SAMPLER, n, b); }
static void uproot_glGenTransformFeedbacks(GLsizei n, GLuint *b) { gen_objects_common(UGPU_OBJ_TRANSFORM_FEEDBACK, n, b); }
static void uproot_glDeleteTransformFeedbacks(GLsizei n, const GLuint *b){ del_objects_common(UGPU_OBJ_TRANSFORM_FEEDBACK, n, b); }
static void uproot_glGenProgramPipelines(GLsizei n, GLuint *b)   { gen_objects_common(UGPU_OBJ_PROGRAM_PIPELINE, n, b); }
static void uproot_glDeleteProgramPipelines(GLsizei n, const GLuint *b){ del_objects_common(UGPU_OBJ_PROGRAM_PIPELINE, n, b); }

static void uproot_glBindFramebuffer(GLenum target, GLuint fbo) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (st) {
        if (target == GL_FRAMEBUFFER) {
            st->draw_fbo = fbo;
            st->read_fbo = fbo;
        } else if (target == GL_DRAW_FRAMEBUFFER) {
            st->draw_fbo = fbo;
        } else if (target == GL_READ_FRAMEBUFFER) {
            st->read_fbo = fbo;
        }
    }
    if (!r) return;
    uint32_t req[2] = { target, fbo };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_BIND_FRAMEBUFFER, 0, req, 8);
}

static void uproot_glViewport_hook(GLint x, GLint y, GLsizei width, GLsizei height) {
    uproot_egl_maybe_resize_before_draw(width, height);
    uproot_glViewport(x, y, width, height);
}

static void uproot_glClear_hook(GLbitfield mask) {
    uproot_egl_maybe_resize_before_draw(0, 0);
    uproot_glClear(mask);
}

static GLenum uproot_glCheckFramebufferStatus(GLenum target) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r) return 0;
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_CHECK_FBO_STATUS, 0, &target, 4, NULL, 0, &rep, &rlen, NULL, 0, NULL) != 0 || rlen < 4)
        return 0;
    GLenum st = 0; memcpy(&st, rep, 4);
    return st;
}

static void uproot_glBindBuffer(GLenum target, GLuint buffer) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    if (st) {
        switch (target) {
        case GL_ARRAY_BUFFER:              st->array_buf = buffer; break;
        case GL_ELEMENT_ARRAY_BUFFER:      get_cur_vao(st)->elem_buf = buffer; break;
        case GL_PIXEL_UNPACK_BUFFER:       st->pixel_unpack_buf = buffer; break;
        case GL_PIXEL_PACK_BUFFER:         st->pixel_pack_buf = buffer; break;
        case GL_UNIFORM_BUFFER:            st->uniform_buf = buffer; break;
        case GL_COPY_READ_BUFFER:          st->copy_read_buf = buffer; break;
        case GL_COPY_WRITE_BUFFER:         st->copy_write_buf = buffer; break;
        case GL_TRANSFORM_FEEDBACK_BUFFER: st->tf_buf = buffer; break;
        case GL_SHADER_STORAGE_BUFFER:     st->ssbo_buf = buffer; break;
        default: break;
        }
    }
    send_tracked_sub(r, 1, target, buffer, 0, 0, 0);
}

static void uproot_glBindBufferBase(GLenum target, GLuint index, GLuint buffer) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    if (st) {
        if (target == GL_UNIFORM_BUFFER) st->uniform_buf = buffer;
        else if (target == GL_TRANSFORM_FEEDBACK_BUFFER) st->tf_buf = buffer;
        else if (target == GL_SHADER_STORAGE_BUFFER) st->ssbo_buf = buffer;
    }
    send_tracked_sub(r, 2, target, index, buffer, 0, 0);
}

static void uproot_glBindBufferRange(GLenum target, GLuint index, GLuint buffer, GLintptr off, GLsizeiptr sz) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    if (st) {
        if (target == GL_UNIFORM_BUFFER) st->uniform_buf = buffer;
        else if (target == GL_TRANSFORM_FEEDBACK_BUFFER) st->tf_buf = buffer;
        else if (target == GL_SHADER_STORAGE_BUFFER) st->ssbo_buf = buffer;
    }
    send_tracked_sub(r, 3, target, index, buffer, (int64_t)off, (int64_t)sz);
}

static void uproot_glBindVertexArray(GLuint vao) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    if (st) st->cur_vao = vao;
    send_tracked_sub(r, 4, vao, 0, 0, 0, 0);
}

static void uproot_glEnableVertexAttribArray(GLuint index) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    if (st && index < UGPU_MAX_ATTRIBS) get_cur_vao(st)->attribs[index].enabled = GL_TRUE;
    send_tracked_sub(r, 5, index, 0, 0, 0, 0);
}

static void uproot_glDisableVertexAttribArray(GLuint index) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    if (st && index < UGPU_MAX_ATTRIBS) get_cur_vao(st)->attribs[index].enabled = GL_FALSE;
    send_tracked_sub(r, 6, index, 0, 0, 0, 0);
}

static void uproot_glVertexAttribDivisor(GLuint index, GLuint divisor) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    if (st && index < UGPU_MAX_ATTRIBS) get_cur_vao(st)->attribs[index].divisor = divisor;
    send_tracked_sub(r, 7, index, divisor, 0, 0, 0);
}

static void uproot_glPixelStorei(GLenum pname, GLint param) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    if (st) {
        switch (pname) {
        case GL_UNPACK_ALIGNMENT:
            if (param == 1 || param == 2 || param == 4 || param == 8) st->unpack_align = param;
            break;
        case GL_UNPACK_ROW_LENGTH:   if (param >= 0) st->unpack_row_len = param; break;
        case GL_UNPACK_SKIP_ROWS:    if (param >= 0) st->unpack_skip_rows = param; break;
        case GL_UNPACK_SKIP_PIXELS:  if (param >= 0) st->unpack_skip_pixels = param; break;
        case GL_UNPACK_IMAGE_HEIGHT: if (param >= 0) st->unpack_img_height = param; break;
        case GL_UNPACK_SKIP_IMAGES:  if (param >= 0) st->unpack_skip_images = param; break;
        case GL_PACK_ALIGNMENT:
            if (param == 1 || param == 2 || param == 4 || param == 8) st->pack_align = param;
            break;
        case GL_PACK_ROW_LENGTH:     if (param >= 0) st->pack_row_len = param; break;
        case GL_PACK_SKIP_ROWS:      if (param >= 0) st->pack_skip_rows = param; break;
        case GL_PACK_SKIP_PIXELS:    if (param >= 0) st->pack_skip_pixels = param; break;
        default: break;
        }
    }
    send_tracked_sub(r, 8, pname, (uint32_t)param, 0, 0, 0);
}

static void uproot_glBindTexture(GLenum target, GLuint tex) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r) return;
    send_tracked_sub(r, 11, target, tex, 0, 0, 0);
}

static void uproot_glActiveTexture(GLenum tex) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    if (st) {
        /* Units 0..7 are spec-guaranteed on every ES 2.0/3.x GPU; higher units fall back to host query */
        st->active_tex = (tex >= 0x84C0U && tex < 0x84C8U) ? tex : 0U;
    }
    send_tracked_sub(r, 12, tex, 0, 0, 0, 0);
}

static void uproot_glVertexAttribPointer(GLuint index, GLint size, GLenum type, GLboolean normalized,
                                         GLsizei stride, const void *pointer) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    GLuint vbo = st ? st->array_buf : 0;
    if (st && index < UGPU_MAX_ATTRIBS) {
        ugpu_attrib_state_t *a = &get_cur_vao(st)->attribs[index];
        a->size = size; a->type = type; a->normalized = normalized;
        a->is_integer = GL_FALSE; a->stride = stride;
        a->vbo_id = vbo; a->client_ptr = pointer;
    }
    if (vbo != 0) {
        struct { uint32_t index; int32_t size; uint32_t type; uint32_t normalized; int32_t stride; uint32_t pad; uint64_t offset; } req = {
            index, size, type, normalized, stride, 0, (uint64_t)(uintptr_t)pointer
        };
        (void)ugpu_guest_send_async(r, UGPU_OP_GL_VERTEX_ATTRIB_PTR, 0, &req, sizeof(req));
    }
}

static void uproot_glVertexAttribIPointer(GLuint index, GLint size, GLenum type, GLsizei stride, const void *pointer) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    GLuint vbo = st ? st->array_buf : 0;
    if (st && index < UGPU_MAX_ATTRIBS) {
        ugpu_attrib_state_t *a = &get_cur_vao(st)->attribs[index];
        a->size = size; a->type = type; a->normalized = GL_FALSE;
        a->is_integer = GL_TRUE; a->stride = stride;
        a->vbo_id = vbo; a->client_ptr = pointer;
    }
    if (vbo != 0) {
        struct { uint32_t index; int32_t size; uint32_t type; int32_t stride; uint64_t offset; } req = {
            index, size, type, stride, (uint64_t)(uintptr_t)pointer
        };
        (void)ugpu_guest_send_async(r, UGPU_OP_GL_VERTEX_ATTRIB_IPTR, 0, &req, sizeof(req));
    }
}

/* Client-side vertex array & index uploader for DrawArrays / DrawElements */
static int has_client_attribs(ugpu_vao_state_t *vao) {
    if (!vao) return 0;
    for (int i = 0; i < UGPU_MAX_ATTRIBS; i++) {
        if (vao->attribs[i].enabled && vao->attribs[i].vbo_id == 0 && vao->attribs[i].client_ptr != NULL)
            return 1;
    }
    return 0;
}

static void upload_client_and_draw(ugpu_ring_t *r, ugpu_vao_state_t *vao,
                                   uint32_t draw_op, GLenum mode, int32_t draw_a, GLsizei draw_count,
                                   uint32_t draw_b, uint32_t draw_c,
                                   uint32_t max_vertex_idx, uint32_t instance_count,
                                   const void *client_indices, size_t ibo_bytes) {
    typedef struct {
        uint32_t num_attribs, vbo_bytes, ibo_bytes, draw_op;
        uint32_t draw_mode;
        int32_t  draw_a, draw_count;
        uint32_t draw_b, draw_c, pad;
    } scratch_hdr_t;
    typedef struct {
        uint32_t index; int32_t size; uint32_t type; uint32_t norm;
        uint32_t is_int; int32_t stride; uint32_t data_off; uint32_t pad;
    } scratch_attr_t;

    scratch_attr_t descs[UGPU_MAX_ATTRIBS];
    const uint8_t *ptrs[UGPU_MAX_ATTRIBS];
    uint32_t lens[UGPU_MAX_ATTRIBS];
    uint32_t nattr = 0;
    uint32_t total_vbo = 0;

    for (uint32_t i = 0; i < UGPU_MAX_ATTRIBS; i++) {
        ugpu_attrib_state_t *a = &vao->attribs[i];
        if (!a->enabled || a->vbo_id != 0 || !a->client_ptr) continue;
        size_t elem_sz = (size_t)a->size * gl_type_size(a->type);
        size_t eff_stride = (a->stride > 0) ? (size_t)a->stride : elem_sz;
        uint32_t nverts = (a->divisor > 0)
            ? ((instance_count + a->divisor - 1U) / a->divisor)
            : (max_vertex_idx + 1U);
        if (nverts == 0) nverts = 1;
        size_t need = (size_t)(nverts - 1U) * eff_stride + elem_sz;
        uint32_t off = (total_vbo + 7U) & ~7U;
        descs[nattr].index = i;
        descs[nattr].size = a->size;
        descs[nattr].type = a->type;
        descs[nattr].norm = a->normalized;
        descs[nattr].is_int = a->is_integer;
        descs[nattr].stride = a->stride;
        descs[nattr].data_off = off;
        descs[nattr].pad = 0;
        ptrs[nattr] = (const uint8_t *)a->client_ptr;
        lens[nattr] = (uint32_t)need;
        total_vbo = off + (uint32_t)need;
        nattr++;
    }
    total_vbo = (total_vbo + 7U) & ~7U;

    scratch_hdr_t sh;
    sh.num_attribs = nattr;
    sh.vbo_bytes = total_vbo;
    sh.ibo_bytes = (uint32_t)ibo_bytes;
    sh.draw_op = draw_op;
    sh.draw_mode = mode;
    sh.draw_a = draw_a;
    sh.draw_count = draw_count;
    sh.draw_b = draw_b;
    sh.draw_c = draw_c;
    sh.pad = 0;

    uint32_t hdr_bytes = (uint32_t)sizeof(sh) + nattr * (uint32_t)sizeof(scratch_attr_t);
    size_t raw_bytes = (size_t)total_vbo + ibo_bytes;

    if (hdr_bytes + raw_bytes <= 65536UL) {
        uint32_t new_tail = 0;
        uint8_t *dst = (uint8_t *)ugpu_c2h_begin(r, UGPU_OP_GL_SCRATCH_CLIENT_ARRAYS,
                                                 hdr_bytes + (uint32_t)raw_bytes, 0, &new_tail);
        if (!dst) return;
        memcpy(dst, &sh, sizeof(sh));
        if (nattr > 0) memcpy(dst + sizeof(sh), descs, nattr * sizeof(scratch_attr_t));
        uint8_t *raw = dst + hdr_bytes;
        for (uint32_t i = 0; i < nattr; i++) memcpy(raw + descs[i].data_off, ptrs[i], lens[i]);
        if (ibo_bytes > 0 && client_indices) memcpy(raw + total_vbo, client_indices, ibo_bytes);
        ugpu_c2h_commit(r, new_tail, 0);
    } else if (raw_bytes <= r->bulk_cap) {
        uint8_t *raw = r->bulk_buf;
        for (uint32_t i = 0; i < nattr; i++) memcpy(raw + descs[i].data_off, ptrs[i], lens[i]);
        if (ibo_bytes > 0 && client_indices) memcpy(raw + total_vbo, client_indices, ibo_bytes);
        uint8_t hdr_buf[sizeof(sh) + UGPU_MAX_ATTRIBS * sizeof(scratch_attr_t)];
        memcpy(hdr_buf, &sh, sizeof(sh));
        if (nattr > 0) memcpy(hdr_buf + sizeof(sh), descs, nattr * sizeof(scratch_attr_t));
        (void)ugpu_guest_call_sync(r, UGPU_OP_GL_SCRATCH_CLIENT_ARRAYS, UGPU_FLAG_BULK,
                                   hdr_buf, hdr_bytes, NULL, 0, NULL, NULL, NULL, 0, NULL);
    }
}

static uint32_t scan_max_index(const void *indices, GLsizei count, GLenum type) {
    uint32_t mx = 0;
    if (!indices || count <= 0) return 0;
    if (type == GL_UNSIGNED_BYTE) {
        const uint8_t *p = (const uint8_t *)indices;
        for (GLsizei i = 0; i < count; i++) if (p[i] > mx) mx = p[i];
    } else if (type == GL_UNSIGNED_SHORT) {
        const uint16_t *p = (const uint16_t *)indices;
        for (GLsizei i = 0; i < count; i++) if (p[i] > mx) mx = p[i];
    } else if (type == GL_UNSIGNED_INT) {
        const uint32_t *p = (const uint32_t *)indices;
        for (GLsizei i = 0; i < count; i++) if (p[i] > mx) mx = p[i];
    }
    return mx;
}

static void uproot_glDrawArrays(GLenum mode, GLint first, GLsizei count) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r || count <= 0) return;
    ugpu_vao_state_t *vao = get_cur_vao(st);
    if (has_client_attribs(vao)) {
        upload_client_and_draw(r, vao, 1, mode, first, count, 0, 0,
                               (uint32_t)(first + count - 1), 1, NULL, 0);
        return;
    }
    send_tracked_sub(r, 9, mode, (uint32_t)first, (uint32_t)count, 0, 0);
}

static void uproot_glDrawArraysInstanced(GLenum mode, GLint first, GLsizei count, GLsizei inst) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r || count <= 0 || inst <= 0) return;
    ugpu_vao_state_t *vao = get_cur_vao(st);
    if (has_client_attribs(vao)) {
        upload_client_and_draw(r, vao, 3, mode, first, count, (uint32_t)inst, 0,
                               (uint32_t)(first + count - 1), (uint32_t)inst, NULL, 0);
        return;
    }
    send_tracked_sub(r, 10, mode, (uint32_t)first, (uint32_t)count, inst, 0);
}

static uint32_t scan_gpu_ibo_max_index(ugpu_ring_t *r, const void *indices_off, GLsizei count, GLenum type) {
    size_t ibo_b = (size_t)count * gl_type_size(type);
    if (!r || count <= 0 || ibo_b == 0 || ibo_b > r->h2c_cap) return (uint32_t)(count > 0 ? count : 1);
    struct { uint32_t target, pad; int64_t offset, size; } req = {
        GL_ELEMENT_ARRAY_BUFFER, 0, (int64_t)(uintptr_t)indices_off, (int64_t)ibo_b
    };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_BUFFER_SUB_DATA, 0, &req, sizeof(req),
                             NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= ibo_b) {
        return scan_max_index(rep, count, type);
    }
    return (uint32_t)count;
}

static void uproot_glDrawElements(GLenum mode, GLsizei count, GLenum type, const void *indices) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r || count <= 0) return;
    ugpu_vao_state_t *vao = get_cur_vao(st);
    int client_ibo = (vao && vao->elem_buf == 0 && indices != NULL);
    int client_vbo = has_client_attribs(vao);
    if (client_ibo || client_vbo) {
        size_t ibo_b = client_ibo ? (size_t)count * gl_type_size(type) : 0;
        uint32_t max_idx = client_ibo ? scan_max_index(indices, count, type)
                                      : scan_gpu_ibo_max_index(r, indices, count, type);
        upload_client_and_draw(r, vao, 2, mode, client_ibo ? 0 : (int32_t)(uintptr_t)indices,
                               count, type, 0, max_idx, 1, client_ibo ? indices : NULL, ibo_b);
        return;
    }
    struct { uint32_t mode; int32_t count; uint32_t type; uint32_t pad; uint64_t off; } req = {
        mode, count, type, 0, (uint64_t)(uintptr_t)indices
    };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_DRAW_ELEMENTS, 0, &req, sizeof(req));
}

static void uproot_glDrawRangeElements(GLenum mode, GLuint start, GLuint end, GLsizei count, GLenum type, const void *indices) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r || count <= 0) return;
    ugpu_vao_state_t *vao = get_cur_vao(st);
    int client_ibo = (vao && vao->elem_buf == 0 && indices != NULL);
    if (client_ibo || has_client_attribs(vao)) {
        size_t ibo_b = client_ibo ? (size_t)count * gl_type_size(type) : 0;
        upload_client_and_draw(r, vao, 5, mode, (int32_t)start, count, type, end,
                               end, 1, client_ibo ? indices : NULL, ibo_b);
        return;
    }
    struct { uint32_t mode; uint32_t start; uint32_t end; int32_t count; uint32_t type; uint32_t pad; uint64_t off; } req = {
        mode, start, end, count, type, 0, (uint64_t)(uintptr_t)indices
    };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_DRAW_RANGE_ELEMENTS, 0, &req, sizeof(req));
}

static void uproot_glDrawElementsInstanced(GLenum mode, GLsizei count, GLenum type, const void *indices, GLsizei inst) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r || count <= 0 || inst <= 0) return;
    ugpu_vao_state_t *vao = get_cur_vao(st);
    int client_ibo = (vao && vao->elem_buf == 0 && indices != NULL);
    if (client_ibo || has_client_attribs(vao)) {
        size_t ibo_b = client_ibo ? (size_t)count * gl_type_size(type) : 0;
        uint32_t max_idx = client_ibo ? scan_max_index(indices, count, type)
                                      : scan_gpu_ibo_max_index(r, indices, count, type);
        upload_client_and_draw(r, vao, 4, mode, client_ibo ? 0 : (int32_t)(uintptr_t)indices,
                               count, type, (uint32_t)inst, max_idx, (uint32_t)inst,
                               client_ibo ? indices : NULL, ibo_b);
        return;
    }
    struct { uint32_t mode; int32_t count; uint32_t type; int32_t inst; uint64_t off; } req = {
        mode, count, type, inst, (uint64_t)(uintptr_t)indices
    };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_DRAW_ELEMENTS_INST, 0, &req, sizeof(req));
}

static void uproot_glShaderSource(GLuint shader, GLsizei count, const GLchar *const *string, const GLint *length) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || count <= 0 || !string) return;
    size_t total = 0;
    for (GLsizei i = 0; i < count; i++) {
        if (!string[i]) continue;
        total += (length && length[i] >= 0) ? (size_t)length[i] : strlen(string[i]);
    }
    char *joined = (char *)malloc(total + 1);
    if (!joined) return;
    size_t pos = 0;
    for (GLsizei i = 0; i < count; i++) {
        if (!string[i]) continue;
        size_t n = (length && length[i] >= 0) ? (size_t)length[i] : strlen(string[i]);
        memcpy(joined + pos, string[i], n);
        pos += n;
    }
    joined[total] = '\0';
    uint32_t hdr[2] = { shader, (uint32_t)total };
    send_with_data(r, UGPU_OP_GL_SHADER_SOURCE, hdr, 8, joined, total + 1);
    free(joined);
}

static void uproot_glGetShaderiv(GLuint shader, GLenum pname, GLint *params) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !params) return;
    uint32_t req[2] = { shader, pname };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_SHADERIV, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(params, rep, 4);
}

static void get_log_common(uint32_t op, GLuint obj, GLsizei bufSize, GLsizei *length, GLchar *infoLog) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r) return;
    uint32_t req[2] = { obj, (uint32_t)(bufSize > 0 ? bufSize : 0) };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, op, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4) {
        uint32_t slen = 0; memcpy(&slen, rep, 4);
        if (length) *length = (GLsizei)slen;
        if (infoLog && bufSize > 0) {
            uint32_t cp = slen < (uint32_t)(bufSize - 1) ? slen : (uint32_t)(bufSize - 1);
            if (cp > rlen - 4U) cp = rlen - 4U;
            if (cp > 0) memcpy(infoLog, (const uint8_t *)rep + 4, cp);
            infoLog[cp] = '\0';
        }
    }
}

static void uproot_glGetShaderInfoLog(GLuint s, GLsizei bs, GLsizei *l, GLchar *log)  { get_log_common(UGPU_OP_GL_GET_SHADER_INFO_LOG, s, bs, l, log); }
static void uproot_glGetShaderSource(GLuint s, GLsizei bs, GLsizei *l, GLchar *src)   { get_log_common(UGPU_OP_GL_GET_SHADER_SOURCE, s, bs, l, src); }
static void uproot_glGetProgramInfoLog(GLuint p, GLsizei bs, GLsizei *l, GLchar *log) { get_log_common(UGPU_OP_GL_GET_PROGRAM_INFO_LOG, p, bs, l, log); }

static void uproot_glGetProgramiv(GLuint prog, GLenum pname, GLint *params) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !params) return;
    uint32_t req[2] = { prog, pname };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_PROGRAMIV, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(params, rep, 4);
}

static GLint get_named_loc(uint32_t op, GLuint prog, const GLchar *name) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !name) return -1;
    size_t nlen = strlen(name) + 1;
    uint8_t buf[512];
    if (4 + nlen > sizeof(buf)) return -1;
    memcpy(buf, &prog, 4);
    memcpy(buf + 4, name, nlen);
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, op, 0, buf, (uint32_t)(4 + nlen), NULL, 0, &rep, &rlen, NULL, 0, NULL) != 0 || rlen < 4)
        return -1;
    GLint loc = -1; memcpy(&loc, rep, 4);
    return loc;
}

static GLint uproot_glGetAttribLocation(GLuint p, const GLchar *n)  { return get_named_loc(UGPU_OP_GL_GET_ATTRIB_LOCATION, p, n); }
static GLint uproot_glGetUniformLocation(GLuint p, const GLchar *n) { return get_named_loc(UGPU_OP_GL_GET_UNIFORM_LOCATION, p, n); }
static GLint uproot_glGetFragDataLocation(GLuint p, const GLchar *n){ return get_named_loc(UGPU_OP_GL_GET_FRAG_DATA_LOC, p, n); }

static GLuint uproot_glGetUniformBlockIndex(GLuint prog, const GLchar *name) {
    return (GLuint)get_named_loc(UGPU_OP_GL_GET_UNIFORM_BLOCK_IDX, prog, name);
}

static void uproot_glBindAttribLocation(GLuint prog, GLuint index, const GLchar *name) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !name) return;
    size_t nlen = strlen(name) + 1;
    uint8_t buf[512];
    if (8 + nlen > sizeof(buf)) return;
    memcpy(buf, &prog, 4);
    memcpy(buf + 4, &index, 4);
    memcpy(buf + 8, name, nlen);
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_BIND_ATTRIB_LOCATION, 0, buf, (uint32_t)(8 + nlen));
}

static void get_active_common(uint32_t op, GLuint prog, GLuint idx, GLsizei bufSize,
                              GLsizei *length, GLint *size, GLenum *type, GLchar *name) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r) return;
    uint32_t req[3] = { prog, idx, (uint32_t)(bufSize > 0 ? bufSize : 0) };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, op, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 12) {
        struct { uint32_t len; int32_t sz; uint32_t ty; } h;
        memcpy(&h, rep, 12);
        if (length) *length = (GLsizei)h.len;
        if (size) *size = h.sz;
        if (type) *type = h.ty;
        if (name && bufSize > 0) {
            uint32_t cp = h.len < (uint32_t)(bufSize - 1) ? h.len : (uint32_t)(bufSize - 1);
            if (cp > rlen - 12U) cp = rlen - 12U;
            if (cp > 0) memcpy(name, (const uint8_t *)rep + 12, cp);
            name[cp] = '\0';
        }
    }
}

static void uproot_glGetActiveAttrib(GLuint p, GLuint i, GLsizei bs, GLsizei *l, GLint *s, GLenum *t, GLchar *n)  { get_active_common(UGPU_OP_GL_GET_ACTIVE_ATTRIB, p, i, bs, l, s, t, n); }
static void uproot_glGetActiveUniform(GLuint p, GLuint i, GLsizei bs, GLsizei *l, GLint *s, GLenum *t, GLchar *n) { get_active_common(UGPU_OP_GL_GET_ACTIVE_UNIFORM, p, i, bs, l, s, t, n); }

static void uproot_glBufferData(GLenum target, GLsizeiptr size, const void *data, GLenum usage) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || size < 0) return;
    if (data && (size_t)size > r->bulk_cap) {
        /* Allocate empty buffer on host, then upload in 1 MiB chunks */
        struct { uint32_t target, usage; int64_t size; uint32_t has_data, data_len; } req = {
            target, usage, (int64_t)size, 0, 0
        };
        (void)ugpu_guest_send_async(r, UGPU_OP_GL_BUFFER_DATA, 0, &req, sizeof(req));
        size_t off = 0;
        while (off < (size_t)size) {
            size_t chunk = (size_t)size - off;
            if (chunk > 1048576UL) chunk = 1048576UL;
            struct { uint32_t target, pad; int64_t offset, size; } sreq = { target, 0, (int64_t)off, (int64_t)chunk };
            send_with_data(r, UGPU_OP_GL_BUFFER_SUB_DATA, &sreq, sizeof(sreq), (const uint8_t *)data + off, chunk);
            off += chunk;
        }
        return;
    }
    struct { uint32_t target, usage; int64_t size; uint32_t has_data, data_len; } req = {
        target, usage, (int64_t)size, data ? 1U : 0U, data ? (uint32_t)size : 0U
    };
    send_with_data(r, UGPU_OP_GL_BUFFER_DATA, &req, sizeof(req), data, data ? (size_t)size : 0);
}

static void uproot_glBufferSubData(GLenum target, GLintptr offset, GLsizeiptr size, const void *data) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || size <= 0 || !data) return;
    size_t done = 0;
    while (done < (size_t)size) {
        size_t chunk = (size_t)size - done;
        if (chunk > 1048576UL) chunk = 1048576UL;
        struct { uint32_t target, pad; int64_t offset, size; } req = { target, 0, (int64_t)(offset + (GLintptr)done), (int64_t)chunk };
        send_with_data(r, UGPU_OP_GL_BUFFER_SUB_DATA, &req, sizeof(req), (const uint8_t *)data + done, chunk);
        done += chunk;
    }
}

static void *uproot_glMapBufferRange(GLenum target, GLintptr offset, GLsizeiptr length, GLbitfield access) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r || !st || length <= 0) return NULL;
    int slot = -1;
    for (int i = 0; i < UGPU_MAX_MAPPED; i++) {
        if (!st->mapped[i].used) { slot = i; break; }
    }
    if (slot < 0) return NULL;
    uint8_t *shadow = (uint8_t *)malloc((size_t)length);
    if (!shadow) return NULL;

    if ((access & GL_MAP_READ_BIT) && !(access & (GL_MAP_INVALIDATE_RANGE_BIT | GL_MAP_INVALIDATE_BUFFER_BIT))) {
        size_t done = 0;
        while (done < (size_t)length) {
            size_t chunk = (size_t)length - done;
            if (chunk > r->h2c_cap) chunk = r->h2c_cap;
            struct { uint32_t target, pad; int64_t offset, size; } req = { target, 0, (int64_t)(offset + (GLintptr)done), (int64_t)chunk };
            const void *rep = NULL; uint32_t rlen = 0;
            if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_BUFFER_SUB_DATA, 0, &req, sizeof(req),
                                     NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= chunk) {
                memcpy(shadow + done, rep, chunk);
            }
            done += chunk;
        }
    }

    st->mapped[slot].used = 1;
    st->mapped[slot].target = target;
    st->mapped[slot].buf_id = get_bound_buf_for_target(st, target);
    st->mapped[slot].offset = offset;
    st->mapped[slot].length = length;
    st->mapped[slot].access = access;
    st->mapped[slot].shadow = shadow;
    return shadow;
}

static void uproot_glFlushMappedBufferRange(GLenum target, GLintptr offset, GLsizeiptr length) {
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!st || length <= 0) return;
    GLuint bid = get_bound_buf_for_target(st, target);
    for (int i = 0; i < UGPU_MAX_MAPPED; i++) {
        if (st->mapped[i].used && st->mapped[i].buf_id == bid) {
            uproot_glBufferSubData(target, st->mapped[i].offset + offset, length, st->mapped[i].shadow + offset);
            return;
        }
    }
}

static GLboolean uproot_glUnmapBuffer(GLenum target) {
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!st) return GL_FALSE;
    GLuint bid = get_bound_buf_for_target(st, target);
    for (int i = 0; i < UGPU_MAX_MAPPED; i++) {
        if (st->mapped[i].used && st->mapped[i].buf_id == bid) {
            if ((st->mapped[i].access & GL_MAP_WRITE_BIT) && !(st->mapped[i].access & GL_MAP_FLUSH_EXPLICIT_BIT)) {
                uproot_glBufferSubData(target, st->mapped[i].offset, st->mapped[i].length, st->mapped[i].shadow);
            }
            free(st->mapped[i].shadow);
            st->mapped[i].shadow = NULL;
            st->mapped[i].used = 0;
            return GL_TRUE;
        }
    }
    return GL_TRUE;
}

static void uproot_glGetBufferParameteriv(GLenum target, GLenum pname, GLint *params) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !params) return;
    uint32_t req[3] = { 0, target, pname };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_BUFFER_PARAM, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 8) {
        int64_t v = 0; memcpy(&v, rep, 8);
        *params = (GLint)v;
    }
}

static void uproot_glGetBufferParameteri64v(GLenum target, GLenum pname, GLint64 *params) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !params) return;
    uint32_t req[3] = { 1, target, pname };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_BUFFER_PARAM, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 8)
        memcpy(params, rep, 8);
}

static void *uproot_glMapBufferOES(GLenum target, GLenum access) {
    GLint sz = 0;
    uproot_glGetBufferParameteriv(target, GL_BUFFER_SIZE, &sz);
    if (sz <= 0) return NULL;
    (void)access;
    return uproot_glMapBufferRange(target, 0, sz, GL_MAP_WRITE_BIT);
}

static void uproot_glTexImage2D(GLenum target, GLint level, GLint internalformat, GLsizei width, GLsizei height,
                                GLint border, GLenum format, GLenum type, const void *pixels) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    int pbo = (st && st->pixel_unpack_buf != 0);
    struct {
        uint32_t target; int32_t level, internalformat, width, height, border;
        uint32_t format, type, has_data, pbo_mode; uint64_t pbo_off;
    } req = { target, level, internalformat, width, height, border, format, type,
              (!pbo && pixels != NULL) ? 1U : 0U, pbo ? 1U : 0U, pbo ? (uint64_t)(uintptr_t)pixels : 0ULL };
    if (pbo || !pixels) {
        (void)ugpu_guest_send_async(r, UGPU_OP_GL_TEX_IMAGE_2D, 0, &req, sizeof(req));
        return;
    }
    size_t sz = gl_image_bytes(width, height, 1, format, type,
                               st ? st->unpack_align : 4, st ? st->unpack_row_len : 0,
                               st ? st->unpack_skip_rows : 0, st ? st->unpack_skip_pixels : 0, 0, 0);
    if (sz <= r->bulk_cap) {
        send_with_data(r, UGPU_OP_GL_TEX_IMAGE_2D, &req, sizeof(req), pixels, sz);
    } else {
        /* Large texture (> 2 MiB, e.g. 1080p/4K): allocate empty then upload row bands! */
        req.has_data = 0;
        (void)ugpu_guest_send_async(r, UGPU_OP_GL_TEX_IMAGE_2D, 0, &req, sizeof(req));
        size_t bpp = gl_pixel_bpp(format, type);
        int rlen = (st && st->unpack_row_len > 0) ? st->unpack_row_len : width;
        int skip_r = (st && st->unpack_skip_rows > 0) ? st->unpack_skip_rows : 0;
        int skip_p = (st && st->unpack_skip_pixels > 0) ? st->unpack_skip_pixels : 0;
        size_t al = (st && (st->unpack_align == 1 || st->unpack_align == 2 || st->unpack_align == 4 || st->unpack_align == 8))
            ? (size_t)st->unpack_align : 4UL;
        size_t stride = (((size_t)rlen * bpp) + al - 1UL) & ~(al - 1UL);
        int rows_per = (stride > 0) ? (int)(1048576UL / stride) : 1;
        if (rows_per < 1) rows_per = 1;
        const uint8_t *base = (const uint8_t *)pixels + (size_t)skip_r * stride + (size_t)skip_p * bpp;
        if (skip_r) send_tracked_sub(r, 8, GL_UNPACK_SKIP_ROWS, 0, 0, 0, 0);
        if (skip_p) send_tracked_sub(r, 8, GL_UNPACK_SKIP_PIXELS, 0, 0, 0, 0);
        for (int y = 0; y < height; y += rows_per) {
            int bh = height - y;
            if (bh > rows_per) bh = rows_per;
            size_t band_sz = (size_t)(bh - 1) * stride + (size_t)width * bpp;
            struct {
                uint32_t target; int32_t level, xoff, yoff, width, height;
                uint32_t format, type, has_data, pbo_mode; uint64_t pbo_off;
            } sreq = { target, level, 0, y, width, bh, format, type, 1U, 0U, 0ULL };
            send_with_data(r, UGPU_OP_GL_TEX_SUB_IMAGE_2D, &sreq, sizeof(sreq),
                           base + (size_t)y * stride, band_sz);
        }
        if (skip_r) send_tracked_sub(r, 8, GL_UNPACK_SKIP_ROWS, (uint32_t)skip_r, 0, 0, 0);
        if (skip_p) send_tracked_sub(r, 8, GL_UNPACK_SKIP_PIXELS, (uint32_t)skip_p, 0, 0, 0);
    }
}

static void uproot_glTexSubImage2D(GLenum target, GLint level, GLint xoff, GLint yoff, GLsizei width, GLsizei height,
                                   GLenum format, GLenum type, const void *pixels) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    int pbo = (st && st->pixel_unpack_buf != 0);
    struct {
        uint32_t target; int32_t level, xoff, yoff, width, height;
        uint32_t format, type, has_data, pbo_mode; uint64_t pbo_off;
    } req = { target, level, xoff, yoff, width, height, format, type,
              (!pbo && pixels != NULL) ? 1U : 0U, pbo ? 1U : 0U, pbo ? (uint64_t)(uintptr_t)pixels : 0ULL };
    if (pbo || !pixels) {
        (void)ugpu_guest_send_async(r, UGPU_OP_GL_TEX_SUB_IMAGE_2D, 0, &req, sizeof(req));
        return;
    }
    size_t sz = gl_image_bytes(width, height, 1, format, type,
                               st ? st->unpack_align : 4, st ? st->unpack_row_len : 0,
                               st ? st->unpack_skip_rows : 0, st ? st->unpack_skip_pixels : 0, 0, 0);
    if (sz <= r->bulk_cap) {
        send_with_data(r, UGPU_OP_GL_TEX_SUB_IMAGE_2D, &req, sizeof(req), pixels, sz);
    } else {
        size_t bpp = gl_pixel_bpp(format, type);
        int rlen = (st && st->unpack_row_len > 0) ? st->unpack_row_len : width;
        int skip_r = (st && st->unpack_skip_rows > 0) ? st->unpack_skip_rows : 0;
        int skip_p = (st && st->unpack_skip_pixels > 0) ? st->unpack_skip_pixels : 0;
        size_t al = (st && (st->unpack_align == 1 || st->unpack_align == 2 || st->unpack_align == 4 || st->unpack_align == 8))
            ? (size_t)st->unpack_align : 4UL;
        size_t stride = (((size_t)rlen * bpp) + al - 1UL) & ~(al - 1UL);
        int rows_per = (stride > 0) ? (int)(1048576UL / stride) : 1;
        if (rows_per < 1) rows_per = 1;
        const uint8_t *base = (const uint8_t *)pixels + (size_t)skip_r * stride + (size_t)skip_p * bpp;
        if (skip_r) send_tracked_sub(r, 8, GL_UNPACK_SKIP_ROWS, 0, 0, 0, 0);
        if (skip_p) send_tracked_sub(r, 8, GL_UNPACK_SKIP_PIXELS, 0, 0, 0, 0);
        for (int y = 0; y < height; y += rows_per) {
            int bh = height - y;
            if (bh > rows_per) bh = rows_per;
            size_t band_sz = (size_t)(bh - 1) * stride + (size_t)width * bpp;
            req.yoff = yoff + y;
            req.height = bh;
            send_with_data(r, UGPU_OP_GL_TEX_SUB_IMAGE_2D, &req, sizeof(req),
                           base + (size_t)y * stride, band_sz);
        }
        if (skip_r) send_tracked_sub(r, 8, GL_UNPACK_SKIP_ROWS, (uint32_t)skip_r, 0, 0, 0);
        if (skip_p) send_tracked_sub(r, 8, GL_UNPACK_SKIP_PIXELS, (uint32_t)skip_p, 0, 0, 0);
    }
}

static void uproot_glTexImage3D(GLenum target, GLint level, GLint internalformat,
                                GLsizei width, GLsizei height, GLsizei depth, GLint border,
                                GLenum format, GLenum type, const void *pixels) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    int pbo = (st && st->pixel_unpack_buf != 0);
    struct {
        uint32_t target; int32_t level, internalformat, width, height, depth, border;
        uint32_t format, type, has_data, pbo_mode, pad; uint64_t pbo_off;
    } req = { target, level, internalformat, width, height, depth, border, format, type,
              (!pbo && pixels != NULL) ? 1U : 0U, pbo ? 1U : 0U, 0U, pbo ? (uint64_t)(uintptr_t)pixels : 0ULL };
    if (pbo || !pixels) {
        (void)ugpu_guest_send_async(r, UGPU_OP_GL_TEX_IMAGE_3D, 0, &req, sizeof(req));
        return;
    }
    size_t sz = gl_image_bytes(width, height, depth, format, type,
                               st ? st->unpack_align : 4, st ? st->unpack_row_len : 0,
                               st ? st->unpack_skip_rows : 0, st ? st->unpack_skip_pixels : 0,
                               st ? st->unpack_img_height : 0, st ? st->unpack_skip_images : 0);
    if (sz <= r->bulk_cap) {
        send_with_data(r, UGPU_OP_GL_TEX_IMAGE_3D, &req, sizeof(req), pixels, sz);
    } else {
        req.has_data = 0;
        (void)ugpu_guest_send_async(r, UGPU_OP_GL_TEX_IMAGE_3D, 0, &req, sizeof(req));
        size_t bpp = gl_pixel_bpp(format, type);
        int rlen = (st && st->unpack_row_len > 0) ? st->unpack_row_len : width;
        int ih = (st && st->unpack_img_height > 0) ? st->unpack_img_height : height;
        int skip_i = (st && st->unpack_skip_images > 0) ? st->unpack_skip_images : 0;
        int skip_r = (st && st->unpack_skip_rows > 0) ? st->unpack_skip_rows : 0;
        int skip_p = (st && st->unpack_skip_pixels > 0) ? st->unpack_skip_pixels : 0;
        size_t al = (st && (st->unpack_align == 1 || st->unpack_align == 2 || st->unpack_align == 4 || st->unpack_align == 8))
            ? (size_t)st->unpack_align : 4UL;
        size_t stride = (((size_t)rlen * bpp) + al - 1UL) & ~(al - 1UL);
        size_t slice_stride = (size_t)ih * stride;
        const uint8_t *base = (const uint8_t *)pixels + (size_t)skip_i * slice_stride + (size_t)skip_r * stride + (size_t)skip_p * bpp;
        if (skip_i) send_tracked_sub(r, 8, GL_UNPACK_SKIP_IMAGES, 0, 0, 0, 0);
        if (skip_r) send_tracked_sub(r, 8, GL_UNPACK_SKIP_ROWS, 0, 0, 0, 0);
        if (skip_p) send_tracked_sub(r, 8, GL_UNPACK_SKIP_PIXELS, 0, 0, 0, 0);
        size_t slice_sz = (size_t)(height - 1) * stride + (size_t)width * bpp;
        for (int z = 0; z < depth; z++) {
            struct {
                uint32_t target; int32_t level, xoff, yoff, zoff, width, height, depth;
                uint32_t format, type, has_data, pbo_mode; uint64_t pbo_off;
            } sreq = { target, level, 0, 0, z, width, height, 1, format, type, 1U, 0U, 0ULL };
            send_with_data(r, UGPU_OP_GL_TEX_SUB_IMAGE_3D, &sreq, sizeof(sreq),
                           base + (size_t)z * slice_stride, slice_sz);
        }
        if (skip_i) send_tracked_sub(r, 8, GL_UNPACK_SKIP_IMAGES, (uint32_t)skip_i, 0, 0, 0);
        if (skip_r) send_tracked_sub(r, 8, GL_UNPACK_SKIP_ROWS, (uint32_t)skip_r, 0, 0, 0);
        if (skip_p) send_tracked_sub(r, 8, GL_UNPACK_SKIP_PIXELS, (uint32_t)skip_p, 0, 0, 0);
    }
}

static void uproot_glTexSubImage3D(GLenum target, GLint level, GLint xoff, GLint yoff, GLint zoff,
                                   GLsizei width, GLsizei height, GLsizei depth,
                                   GLenum format, GLenum type, const void *pixels) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    int pbo = (st && st->pixel_unpack_buf != 0);
    struct {
        uint32_t target; int32_t level, xoff, yoff, zoff, width, height, depth;
        uint32_t format, type, has_data, pbo_mode; uint64_t pbo_off;
    } req = { target, level, xoff, yoff, zoff, width, height, depth, format, type,
              (!pbo && pixels != NULL) ? 1U : 0U, pbo ? 1U : 0U, pbo ? (uint64_t)(uintptr_t)pixels : 0ULL };
    if (pbo || !pixels) {
        (void)ugpu_guest_send_async(r, UGPU_OP_GL_TEX_SUB_IMAGE_3D, 0, &req, sizeof(req));
        return;
    }
    size_t sz = gl_image_bytes(width, height, depth, format, type,
                               st ? st->unpack_align : 4, st ? st->unpack_row_len : 0,
                               st ? st->unpack_skip_rows : 0, st ? st->unpack_skip_pixels : 0,
                               st ? st->unpack_img_height : 0, st ? st->unpack_skip_images : 0);
    if (sz <= r->bulk_cap) {
        send_with_data(r, UGPU_OP_GL_TEX_SUB_IMAGE_3D, &req, sizeof(req), pixels, sz);
    } else {
        size_t bpp = gl_pixel_bpp(format, type);
        int rlen = (st && st->unpack_row_len > 0) ? st->unpack_row_len : width;
        int ih = (st && st->unpack_img_height > 0) ? st->unpack_img_height : height;
        int skip_i = (st && st->unpack_skip_images > 0) ? st->unpack_skip_images : 0;
        int skip_r = (st && st->unpack_skip_rows > 0) ? st->unpack_skip_rows : 0;
        int skip_p = (st && st->unpack_skip_pixels > 0) ? st->unpack_skip_pixels : 0;
        size_t al = (st && (st->unpack_align == 1 || st->unpack_align == 2 || st->unpack_align == 4 || st->unpack_align == 8))
            ? (size_t)st->unpack_align : 4UL;
        size_t stride = (((size_t)rlen * bpp) + al - 1UL) & ~(al - 1UL);
        size_t slice_stride = (size_t)ih * stride;
        const uint8_t *base = (const uint8_t *)pixels + (size_t)skip_i * slice_stride + (size_t)skip_r * stride + (size_t)skip_p * bpp;
        if (skip_i) send_tracked_sub(r, 8, GL_UNPACK_SKIP_IMAGES, 0, 0, 0, 0);
        if (skip_r) send_tracked_sub(r, 8, GL_UNPACK_SKIP_ROWS, 0, 0, 0, 0);
        if (skip_p) send_tracked_sub(r, 8, GL_UNPACK_SKIP_PIXELS, 0, 0, 0, 0);
        size_t slice_sz = (size_t)(height - 1) * stride + (size_t)width * bpp;
        for (int z = 0; z < depth; z++) {
            req.zoff = zoff + z;
            req.depth = 1;
            send_with_data(r, UGPU_OP_GL_TEX_SUB_IMAGE_3D, &req, sizeof(req),
                           base + (size_t)z * slice_stride, slice_sz);
        }
        if (skip_i) send_tracked_sub(r, 8, GL_UNPACK_SKIP_IMAGES, (uint32_t)skip_i, 0, 0, 0);
        if (skip_r) send_tracked_sub(r, 8, GL_UNPACK_SKIP_ROWS, (uint32_t)skip_r, 0, 0, 0);
        if (skip_p) send_tracked_sub(r, 8, GL_UNPACK_SKIP_PIXELS, (uint32_t)skip_p, 0, 0, 0);
    }
}

static void uproot_glCompressedTexImage3D(GLenum target, GLint level, GLenum internalformat,
                                          GLsizei width, GLsizei height, GLsizei depth, GLint border,
                                          GLsizei imageSize, const void *data) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    int pbo = (st && st->pixel_unpack_buf != 0);
    struct {
        uint32_t target; int32_t level; uint32_t internalformat;
        int32_t width, height, depth, border, imageSize;
        uint32_t has_data, pbo_mode; uint64_t pbo_off;
    } req = { target, level, internalformat, width, height, depth, border, imageSize,
              (!pbo && data != NULL) ? 1U : 0U, pbo ? 1U : 0U, pbo ? (uint64_t)(uintptr_t)data : 0ULL };
    send_with_data(r, UGPU_OP_GL_COMPRESSED_TEX_3D, &req, sizeof(req),
                   pbo ? NULL : data, (pbo || !data || imageSize <= 0) ? 0 : (size_t)imageSize);
}

static void uproot_glCompressedTexSubImage3D(GLenum target, GLint level, GLint xoff, GLint yoff, GLint zoff,
                                             GLsizei width, GLsizei height, GLsizei depth, GLenum format,
                                             GLsizei imageSize, const void *data) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    int pbo = (st && st->pixel_unpack_buf != 0);
    struct {
        uint32_t target; int32_t level, xoff, yoff, zoff, width, height, depth;
        uint32_t format; int32_t imageSize;
        uint32_t has_data, pbo_mode; uint64_t pbo_off;
    } req = { target, level, xoff, yoff, zoff, width, height, depth, format, imageSize,
              (!pbo && data != NULL) ? 1U : 0U, pbo ? 1U : 0U, pbo ? (uint64_t)(uintptr_t)data : 0ULL };
    send_with_data(r, UGPU_OP_GL_COMPRESSED_TEX_SUB_3D, &req, sizeof(req),
                   pbo ? NULL : data, (pbo || !data || imageSize <= 0) ? 0 : (size_t)imageSize);
}

static void uproot_glCompressedTexImage2D(GLenum target, GLint level, GLenum internalformat,
                                          GLsizei width, GLsizei height, GLint border,
                                          GLsizei imageSize, const void *data) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    int pbo = (st && st->pixel_unpack_buf != 0);
    struct {
        uint32_t target; int32_t level; uint32_t internalformat;
        int32_t width, height, border, imageSize;
        uint32_t has_data, pbo_mode, pad; uint64_t pbo_off;
    } req = { target, level, internalformat, width, height, border, imageSize,
              (!pbo && data != NULL) ? 1U : 0U, pbo ? 1U : 0U, 0U, pbo ? (uint64_t)(uintptr_t)data : 0ULL };
    send_with_data(r, UGPU_OP_GL_COMPRESSED_TEX_2D, &req, sizeof(req),
                   pbo ? NULL : data, (pbo || !data || imageSize <= 0) ? 0 : (size_t)imageSize);
}

static void uproot_glCompressedTexSubImage2D(GLenum target, GLint level, GLint xoff, GLint yoff,
                                             GLsizei width, GLsizei height, GLenum format,
                                             GLsizei imageSize, const void *data) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r) return;
    int pbo = (st && st->pixel_unpack_buf != 0);
    struct {
        uint32_t target; int32_t level, xoff, yoff, width, height;
        uint32_t format; int32_t imageSize;
        uint32_t has_data, pbo_mode; uint64_t pbo_off;
    } req = { target, level, xoff, yoff, width, height, format, imageSize,
              (!pbo && data != NULL) ? 1U : 0U, pbo ? 1U : 0U, pbo ? (uint64_t)(uintptr_t)data : 0ULL };
    send_with_data(r, UGPU_OP_GL_COMPRESSED_TEX_SUB_2D, &req, sizeof(req),
                   pbo ? NULL : data, (pbo || !data || imageSize <= 0) ? 0 : (size_t)imageSize);
}

static void uproot_glReadPixels(GLint x, GLint y, GLsizei width, GLsizei height,
                                GLenum format, GLenum type, void *pixels) {
    ugpu_ring_t *r = uproot_gles_ring();
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!r || width <= 0 || height <= 0) return;
    int pbo = (st && st->pixel_pack_buf != 0);
    if (pbo) {
        struct { int32_t x, y, width, height; uint32_t format, type, byte_len, pbo_mode; uint64_t pbo_off; } req = {
            x, y, width, height, format, type, 0, 1U, (uint64_t)(uintptr_t)pixels
        };
        (void)ugpu_guest_call_sync(r, UGPU_OP_GL_READ_PIXELS, 0, &req, sizeof(req), NULL, 0, NULL, NULL, NULL, 0, NULL);
        return;
    }
    if (!pixels || format == 0 || type == 0) return;
    size_t sz = gl_image_bytes(width, height, 1, format, type,
                               st ? st->pack_align : 4, st ? st->pack_row_len : 0,
                               st ? st->pack_skip_rows : 0, st ? st->pack_skip_pixels : 0, 0, 0);
    if (sz <= r->h2c_cap) {
        struct { int32_t x, y, width, height; uint32_t format, type, byte_len, pbo_mode; uint64_t pbo_off; } req = {
            x, y, width, height, format, type, (uint32_t)sz, 0, 0
        };
        const void *rep = NULL; uint32_t rlen = 0;
        if (ugpu_guest_call_sync(r, UGPU_OP_GL_READ_PIXELS, 0, &req, sizeof(req), NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen > 0)
            memcpy(pixels, rep, rlen < sz ? rlen : sz);
    } else if (sz <= r->bulk_cap) {
        struct { int32_t x, y, width, height; uint32_t format, type, byte_len, pbo_mode; uint64_t pbo_off; } req = {
            x, y, width, height, format, type, (uint32_t)sz, 0, 0
        };
        const void *rep = NULL; uint32_t rlen = 0;
        if (ugpu_guest_call_sync(r, UGPU_OP_GL_READ_PIXELS, UGPU_FLAG_BULK, &req, sizeof(req), NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0)
            memcpy(pixels, r->bulk_buf, sz);
    } else {
        /* Chunk by rows for huge >2 MiB readbacks (honoring PACK_ROW_LENGTH & PACK_SKIP_*) */
        size_t bpp = gl_pixel_bpp(format, type);
        int rlen = (st && st->pack_row_len > 0) ? st->pack_row_len : width;
        int skip_r = (st && st->pack_skip_rows > 0) ? st->pack_skip_rows : 0;
        int skip_p = (st && st->pack_skip_pixels > 0) ? st->pack_skip_pixels : 0;
        size_t al = (st && (st->pack_align == 1 || st->pack_align == 2 || st->pack_align == 4 || st->pack_align == 8))
            ? (size_t)st->pack_align : 4UL;
        size_t stride = (((size_t)rlen * bpp) + al - 1UL) & ~(al - 1UL);
        int rows_per = (stride > 0) ? (int)(1048576UL / stride) : 1;
        if (rows_per < 1) rows_per = 1;
        uint8_t *base = (uint8_t *)pixels + (size_t)skip_r * stride + (size_t)skip_p * bpp;
        if (skip_r) send_tracked_sub(r, 8, GL_PACK_SKIP_ROWS, 0, 0, 0, 0);
        if (skip_p) send_tracked_sub(r, 8, GL_PACK_SKIP_PIXELS, 0, 0, 0, 0);
        for (int ry = 0; ry < height; ry += rows_per) {
            int bh = height - ry;
            if (bh > rows_per) bh = rows_per;
            size_t bsz = (size_t)(bh - 1) * stride + (size_t)width * bpp;
            struct { int32_t x, y, width, height; uint32_t format, type, byte_len, pbo_mode; uint64_t pbo_off; } req = {
                x, y + ry, width, bh, format, type, (uint32_t)bsz, 0, 0
            };
            const void *rep = NULL; uint32_t rep_l = 0;
            if (ugpu_guest_call_sync(r, UGPU_OP_GL_READ_PIXELS, UGPU_FLAG_BULK, &req, sizeof(req), NULL, 0, &rep, &rep_l, NULL, 0, NULL) == 0)
                memcpy(base + (size_t)ry * stride, r->bulk_buf, bsz);
        }
        if (skip_r) send_tracked_sub(r, 8, GL_PACK_SKIP_ROWS, (uint32_t)skip_r, 0, 0, 0);
        if (skip_p) send_tracked_sub(r, 8, GL_PACK_SKIP_PIXELS, (uint32_t)skip_p, 0, 0, 0);
    }
}

static void uproot_glReadnPixels(GLint x, GLint y, GLsizei w, GLsizei h, GLenum f, GLenum t, GLsizei bs, void *p) {
    (void)bs;
    uproot_glReadPixels(x, y, w, h, f, t, p);
}

/* Uniform vectors & matrices */
static void uniform_vec_common(uint32_t kind, GLint loc, GLsizei count, uint32_t comps, const void *v) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || count <= 0 || !v) return;
    struct { uint32_t kind; int32_t loc; int32_t count; } hdr = { kind, loc, count };
    send_with_data(r, UGPU_OP_GL_UNIFORM_VEC, &hdr, sizeof(hdr), v, (size_t)count * comps * 4U);
}
static void uproot_glUniform1fv(GLint l, GLsizei c, const GLfloat *v)  { uniform_vec_common(UGPU_UNIF_1FV, l, c, 1, v); }
static void uproot_glUniform2fv(GLint l, GLsizei c, const GLfloat *v)  { uniform_vec_common(UGPU_UNIF_2FV, l, c, 2, v); }
static void uproot_glUniform3fv(GLint l, GLsizei c, const GLfloat *v)  { uniform_vec_common(UGPU_UNIF_3FV, l, c, 3, v); }
static void uproot_glUniform4fv(GLint l, GLsizei c, const GLfloat *v)  { uniform_vec_common(UGPU_UNIF_4FV, l, c, 4, v); }
static void uproot_glUniform1iv(GLint l, GLsizei c, const GLint *v)    { uniform_vec_common(UGPU_UNIF_1IV, l, c, 1, v); }
static void uproot_glUniform2iv(GLint l, GLsizei c, const GLint *v)    { uniform_vec_common(UGPU_UNIF_2IV, l, c, 2, v); }
static void uproot_glUniform3iv(GLint l, GLsizei c, const GLint *v)    { uniform_vec_common(UGPU_UNIF_3IV, l, c, 3, v); }
static void uproot_glUniform4iv(GLint l, GLsizei c, const GLint *v)    { uniform_vec_common(UGPU_UNIF_4IV, l, c, 4, v); }
static void uproot_glUniform1uiv(GLint l, GLsizei c, const GLuint *v)  { uniform_vec_common(UGPU_UNIF_1UIV, l, c, 1, v); }
static void uproot_glUniform2uiv(GLint l, GLsizei c, const GLuint *v)  { uniform_vec_common(UGPU_UNIF_2UIV, l, c, 2, v); }
static void uproot_glUniform3uiv(GLint l, GLsizei c, const GLuint *v)  { uniform_vec_common(UGPU_UNIF_3UIV, l, c, 3, v); }
static void uproot_glUniform4uiv(GLint l, GLsizei c, const GLuint *v)  { uniform_vec_common(UGPU_UNIF_4UIV, l, c, 4, v); }

static void uniform_mat_common(uint32_t kind, GLint loc, GLsizei count, GLboolean tr, uint32_t floats, const GLfloat *v) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || count <= 0 || !v) return;
    struct { uint32_t kind; int32_t loc; int32_t count; uint32_t tr; } hdr = { kind, loc, count, tr };
    send_with_data(r, UGPU_OP_GL_UNIFORM_MAT, &hdr, sizeof(hdr), v, (size_t)count * floats * 4U);
}
static void uproot_glUniformMatrix2fv(GLint l, GLsizei c, GLboolean t, const GLfloat *v)   { uniform_mat_common(UGPU_UMAT_2FV, l, c, t, 4, v); }
static void uproot_glUniformMatrix3fv(GLint l, GLsizei c, GLboolean t, const GLfloat *v)   { uniform_mat_common(UGPU_UMAT_3FV, l, c, t, 9, v); }
static void uproot_glUniformMatrix4fv(GLint l, GLsizei c, GLboolean t, const GLfloat *v)   { uniform_mat_common(UGPU_UMAT_4FV, l, c, t, 16, v); }
static void uproot_glUniformMatrix2x3fv(GLint l, GLsizei c, GLboolean t, const GLfloat *v) { uniform_mat_common(UGPU_UMAT_2X3FV, l, c, t, 6, v); }
static void uproot_glUniformMatrix3x2fv(GLint l, GLsizei c, GLboolean t, const GLfloat *v) { uniform_mat_common(UGPU_UMAT_3X2FV, l, c, t, 6, v); }
static void uproot_glUniformMatrix2x4fv(GLint l, GLsizei c, GLboolean t, const GLfloat *v) { uniform_mat_common(UGPU_UMAT_2X4FV, l, c, t, 8, v); }
static void uproot_glUniformMatrix4x2fv(GLint l, GLsizei c, GLboolean t, const GLfloat *v) { uniform_mat_common(UGPU_UMAT_4X2FV, l, c, t, 8, v); }
static void uproot_glUniformMatrix3x4fv(GLint l, GLsizei c, GLboolean t, const GLfloat *v) { uniform_mat_common(UGPU_UMAT_3X4FV, l, c, t, 12, v); }
static void uproot_glUniformMatrix4x3fv(GLint l, GLsizei c, GLboolean t, const GLfloat *v) { uniform_mat_common(UGPU_UMAT_4X3FV, l, c, t, 12, v); }

/* GLES 3.1 ProgramUniform vector & matrix entrypoints (required by Chromium ANGLE/Skia!) */
static void prog_uniform_vec_common(uint32_t kind, GLuint prog, GLint loc, GLsizei count, uint32_t comps, const void *v) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || count <= 0 || !v) return;
    struct { uint32_t kind; uint32_t prog; int32_t loc; int32_t count; } hdr = { kind, prog, loc, count };
    send_with_data(r, UGPU_OP_GL_PROG_UNIFORM_VEC, &hdr, sizeof(hdr), v, (size_t)count * comps * 4U);
}
static void uproot_glProgramUniform1fv(GLuint p, GLint l, GLsizei c, const GLfloat *v)  { prog_uniform_vec_common(UGPU_UNIF_1FV, p, l, c, 1, v); }
static void uproot_glProgramUniform2fv(GLuint p, GLint l, GLsizei c, const GLfloat *v)  { prog_uniform_vec_common(UGPU_UNIF_2FV, p, l, c, 2, v); }
static void uproot_glProgramUniform3fv(GLuint p, GLint l, GLsizei c, const GLfloat *v)  { prog_uniform_vec_common(UGPU_UNIF_3FV, p, l, c, 3, v); }
static void uproot_glProgramUniform4fv(GLuint p, GLint l, GLsizei c, const GLfloat *v)  { prog_uniform_vec_common(UGPU_UNIF_4FV, p, l, c, 4, v); }
static void uproot_glProgramUniform1iv(GLuint p, GLint l, GLsizei c, const GLint *v)    { prog_uniform_vec_common(UGPU_UNIF_1IV, p, l, c, 1, v); }
static void uproot_glProgramUniform2iv(GLuint p, GLint l, GLsizei c, const GLint *v)    { prog_uniform_vec_common(UGPU_UNIF_2IV, p, l, c, 2, v); }
static void uproot_glProgramUniform3iv(GLuint p, GLint l, GLsizei c, const GLint *v)    { prog_uniform_vec_common(UGPU_UNIF_3IV, p, l, c, 3, v); }
static void uproot_glProgramUniform4iv(GLuint p, GLint l, GLsizei c, const GLint *v)    { prog_uniform_vec_common(UGPU_UNIF_4IV, p, l, c, 4, v); }
static void uproot_glProgramUniform1uiv(GLuint p, GLint l, GLsizei c, const GLuint *v)  { prog_uniform_vec_common(UGPU_UNIF_1UIV, p, l, c, 1, v); }
static void uproot_glProgramUniform2uiv(GLuint p, GLint l, GLsizei c, const GLuint *v)  { prog_uniform_vec_common(UGPU_UNIF_2UIV, p, l, c, 2, v); }
static void uproot_glProgramUniform3uiv(GLuint p, GLint l, GLsizei c, const GLuint *v)  { prog_uniform_vec_common(UGPU_UNIF_3UIV, p, l, c, 3, v); }
static void uproot_glProgramUniform4uiv(GLuint p, GLint l, GLsizei c, const GLuint *v)  { prog_uniform_vec_common(UGPU_UNIF_4UIV, p, l, c, 4, v); }

static void prog_uniform_mat_common(uint32_t kind, GLuint prog, GLint loc, GLsizei count, GLboolean tr, uint32_t floats, const GLfloat *v) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || count <= 0 || !v) return;
    struct { uint32_t kind; uint32_t prog; int32_t loc; int32_t count; uint32_t tr; } hdr = { kind, prog, loc, count, tr };
    send_with_data(r, UGPU_OP_GL_PROG_UNIFORM_MAT, &hdr, sizeof(hdr), v, (size_t)count * floats * 4U);
}
static void uproot_glProgramUniformMatrix2fv(GLuint p, GLint l, GLsizei c, GLboolean t, const GLfloat *v)   { prog_uniform_mat_common(UGPU_UMAT_2FV, p, l, c, t, 4, v); }
static void uproot_glProgramUniformMatrix3fv(GLuint p, GLint l, GLsizei c, GLboolean t, const GLfloat *v)   { prog_uniform_mat_common(UGPU_UMAT_3FV, p, l, c, t, 9, v); }
static void uproot_glProgramUniformMatrix4fv(GLuint p, GLint l, GLsizei c, GLboolean t, const GLfloat *v)   { prog_uniform_mat_common(UGPU_UMAT_4FV, p, l, c, t, 16, v); }
static void uproot_glProgramUniformMatrix2x3fv(GLuint p, GLint l, GLsizei c, GLboolean t, const GLfloat *v) { prog_uniform_mat_common(UGPU_UMAT_2X3FV, p, l, c, t, 6, v); }
static void uproot_glProgramUniformMatrix3x2fv(GLuint p, GLint l, GLsizei c, GLboolean t, const GLfloat *v) { prog_uniform_mat_common(UGPU_UMAT_3X2FV, p, l, c, t, 6, v); }
static void uproot_glProgramUniformMatrix2x4fv(GLuint p, GLint l, GLsizei c, GLboolean t, const GLfloat *v) { prog_uniform_mat_common(UGPU_UMAT_2X4FV, p, l, c, t, 8, v); }
static void uproot_glProgramUniformMatrix4x2fv(GLuint p, GLint l, GLsizei c, GLboolean t, const GLfloat *v) { prog_uniform_mat_common(UGPU_UMAT_4X2FV, p, l, c, t, 8, v); }
static void uproot_glProgramUniformMatrix3x4fv(GLuint p, GLint l, GLsizei c, GLboolean t, const GLfloat *v) { prog_uniform_mat_common(UGPU_UMAT_3X4FV, p, l, c, t, 12, v); }
static void uproot_glProgramUniformMatrix4x3fv(GLuint p, GLint l, GLsizei c, GLboolean t, const GLfloat *v) { prog_uniform_mat_common(UGPU_UMAT_4X3FV, p, l, c, t, 12, v); }

static void uproot_glReadBuffer_remap(GLenum src) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r) return;
    uint32_t s = src;
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_READ_BUFFER, 0, &s, 4);
}

static void uproot_glGetUniformIndices(GLuint prog, GLsizei cnt, const GLchar *const *names, GLuint *idxs) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || cnt <= 0 || !names || !idxs) return;
    uint32_t n = (uint32_t)(cnt > 256 ? 256 : cnt);
    size_t total = 8;
    for (uint32_t i = 0; i < n; i++) total += (names[i] ? strlen(names[i]) : 0) + 1;
    uint8_t *buf = (uint8_t *)malloc(total);
    if (!buf) return;
    memcpy(buf, &prog, 4);
    memcpy(buf + 4, &n, 4);
    size_t pos = 8;
    for (uint32_t i = 0; i < n; i++) {
        const char *s = names[i] ? names[i] : "";
        size_t sl = strlen(s) + 1;
        memcpy(buf + pos, s, sl);
        pos += sl;
    }
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_UNIFORM_INDICES, 0, buf, (uint32_t)total,
                             NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= n * 4U) {
        memcpy(idxs, rep, n * 4U);
    }
    free(buf);
}

static void uproot_glDrawElementsBaseVertex(GLenum mode, GLsizei count, GLenum type, const void *indices, GLint basev) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || count <= 0) return;
    struct { uint32_t kind, mode; int32_t count; uint32_t type; uint32_t start, end; int32_t inst, basev; uint64_t off; } req = {
        1, mode, count, type, 0, 0, 1, basev, (uint64_t)(uintptr_t)indices
    };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_DRAW_ELEM_BASEV, 0, &req, sizeof(req));
}
static void uproot_glDrawRangeElementsBaseVertex(GLenum mode, GLuint start, GLuint end, GLsizei count, GLenum type, const void *indices, GLint basev) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || count <= 0) return;
    struct { uint32_t kind, mode; int32_t count; uint32_t type; uint32_t start, end; int32_t inst, basev; uint64_t off; } req = {
        2, mode, count, type, start, end, 1, basev, (uint64_t)(uintptr_t)indices
    };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_DRAW_ELEM_BASEV, 0, &req, sizeof(req));
}
static void uproot_glDrawElementsInstancedBaseVertex(GLenum mode, GLsizei count, GLenum type, const void *indices, GLsizei inst, GLint basev) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || count <= 0 || inst <= 0) return;
    struct { uint32_t kind, mode; int32_t count; uint32_t type; uint32_t start, end; int32_t inst, basev; uint64_t off; } req = {
        3, mode, count, type, 0, 0, inst, basev, (uint64_t)(uintptr_t)indices
    };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_DRAW_ELEM_BASEV, 0, &req, sizeof(req));
}

static void uproot_glGetTexLevelParameteriv(GLenum target, GLint level, GLenum pname, GLint *params) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !params) return;
    struct { uint32_t is_float, target; int32_t level; uint32_t pname; } req = { 0, target, level, pname };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_TEX_LEVEL_PARAM, 0, &req, sizeof(req), NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(params, rep, 4);
}
static void uproot_glGetTexLevelParameterfv(GLenum target, GLint level, GLenum pname, GLfloat *params) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || !params) return;
    struct { uint32_t is_float, target; int32_t level; uint32_t pname; } req = { 1, target, level, pname };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_TEX_LEVEL_PARAM, 0, &req, sizeof(req), NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(params, rep, 4);
}

static void uproot_glDrawBuffers(GLsizei n, const GLenum *bufs) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || n <= 0 || !bufs) return;
    uint32_t cnt = (uint32_t)(n > 16 ? 16 : n);
    uint32_t msg[17];
    msg[0] = cnt;
    memcpy(&msg[1], bufs, cnt * 4U);
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_DRAW_BUFFERS, 0, msg, 4U + cnt * 4U);
}

static void uproot_glInvalidateFramebuffer(GLenum target, GLsizei n, const GLenum *atts) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || n <= 0 || !atts) return;
    uint32_t cnt = (uint32_t)(n > 16 ? 16 : n);
    uint32_t msg[18];
    msg[0] = target; msg[1] = cnt;
    memcpy(&msg[2], atts, cnt * 4U);
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_INVALIDATE_FBO, 0, msg, 8U + cnt * 4U);
}

static void uproot_glInvalidateSubFramebuffer(GLenum target, GLsizei n, const GLenum *atts,
                                              GLint x, GLint y, GLsizei w, GLsizei h) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || n <= 0 || !atts) return;
    uint32_t cnt = (uint32_t)(n > 16 ? 16 : n);
    uint32_t msg[22];
    msg[0] = target; msg[1] = cnt;
    msg[2] = (uint32_t)x; msg[3] = (uint32_t)y; msg[4] = (uint32_t)w; msg[5] = (uint32_t)h;
    memcpy(&msg[6], atts, cnt * 4U);
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_INVALIDATE_SUB_FBO, 0, msg, 24U + cnt * 4U);
}

static void uproot_glClearBufferfv(GLenum buf, GLint db, const GLfloat *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    struct { uint32_t buf; int32_t db; float v[4]; } req = { buf, db, { v[0], 0, 0, 0 } };
    if (buf == 0x1800 /* GL_COLOR */) memcpy(req.v, v, 16);
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_CLEAR_BUFFER_FV, 0, &req, sizeof(req));
}
static void uproot_glClearBufferiv(GLenum buf, GLint db, const GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    struct { uint32_t buf; int32_t db; int32_t v[4]; } req = { buf, db, { v[0], 0, 0, 0 } };
    if (buf == 0x1800) memcpy(req.v, v, 16);
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_CLEAR_BUFFER_IV, 0, &req, sizeof(req));
}
static void uproot_glClearBufferuiv(GLenum buf, GLint db, const GLuint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    struct { uint32_t buf; int32_t db; uint32_t v[4]; } req = { buf, db, { v[0], 0, 0, 0 } };
    if (buf == 0x1800) memcpy(req.v, v, 16);
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_CLEAR_BUFFER_UIV, 0, &req, sizeof(req));
}

static void uproot_glFlush(void) {
    /* Sync over the 0.3 us memfd ring (host calls non-blocking glFlush, NOT glFinish!)
     * so cross-thread shared contexts observe causal submission order before returning. */
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    uint32_t fin = 0;
    (void)ugpu_guest_call_sync(r, UGPU_OP_GL_FLUSH_FINISH, 0, &fin, 4, NULL, 0, NULL, NULL, NULL, 0, NULL);
}

static void uproot_glFinish(void) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    uint32_t fin = 1;
    (void)ugpu_guest_call_sync(r, UGPU_OP_GL_FLUSH_FINISH, 0, &fin, 4, NULL, 0, NULL, NULL, NULL, 0, NULL);
}

static void uproot_glVertexAttrib1f(GLuint idx, GLfloat x) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    struct { uint32_t k, i; float v[4]; } req = { 1, idx, { x, 0, 0, 1 } };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_VERTEX_ATTRIB_V, 0, &req, sizeof(req));
}
static void uproot_glVertexAttrib2f(GLuint idx, GLfloat x, GLfloat y) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    struct { uint32_t k, i; float v[4]; } req = { 2, idx, { x, y, 0, 1 } };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_VERTEX_ATTRIB_V, 0, &req, sizeof(req));
}
static void uproot_glVertexAttrib3f(GLuint idx, GLfloat x, GLfloat y, GLfloat z) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    struct { uint32_t k, i; float v[4]; } req = { 3, idx, { x, y, z, 1 } };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_VERTEX_ATTRIB_V, 0, &req, sizeof(req));
}
static void uproot_glVertexAttrib4f(GLuint idx, GLfloat x, GLfloat y, GLfloat z, GLfloat w) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    struct { uint32_t k, i; float v[4]; } req = { 4, idx, { x, y, z, w } };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_VERTEX_ATTRIB_V, 0, &req, sizeof(req));
}
static void uproot_glVertexAttrib1fv(GLuint idx, const GLfloat *v) { if (v) uproot_glVertexAttrib1f(idx, v[0]); }
static void uproot_glVertexAttrib2fv(GLuint idx, const GLfloat *v) { if (v) uproot_glVertexAttrib2f(idx, v[0], v[1]); }
static void uproot_glVertexAttrib3fv(GLuint idx, const GLfloat *v) { if (v) uproot_glVertexAttrib3f(idx, v[0], v[1], v[2]); }
static void uproot_glVertexAttrib4fv(GLuint idx, const GLfloat *v) { if (v) uproot_glVertexAttrib4f(idx, v[0], v[1], v[2], v[3]); }
static void uproot_glVertexAttribI4i(GLuint idx, GLint x, GLint y, GLint z, GLint w) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    struct { uint32_t k, i; int32_t v[4]; } req = { 5, idx, { x, y, z, w } };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_VERTEX_ATTRIB_V, 0, &req, sizeof(req));
}
static void uproot_glVertexAttribI4ui(GLuint idx, GLuint x, GLuint y, GLuint z, GLuint w) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    struct { uint32_t k, i; uint32_t v[4]; } req = { 6, idx, { x, y, z, w } };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_VERTEX_ATTRIB_V, 0, &req, sizeof(req));
}
static void uproot_glVertexAttribI4iv(GLuint idx, const GLint *v) { if (v) uproot_glVertexAttribI4i(idx, v[0], v[1], v[2], v[3]); }
static void uproot_glVertexAttribI4uiv(GLuint idx, const GLuint *v) { if (v) uproot_glVertexAttribI4ui(idx, v[0], v[1], v[2], v[3]); }

/* Query & parameter getters */
static void uproot_glGetShaderPrecisionFormat(GLenum st_type, GLenum pt, GLint *range, GLint *prec) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    int idx = -1;
    if (st && (st_type == 0x8B30U /* FRAGMENT */ || st_type == 0x8B31U /* VERTEX */) &&
        pt >= 0x8DF0U && pt <= 0x8DF5U) {
        idx = ((st_type == 0x8B31U) ? 6 : 0) + (int)(pt - 0x8DF0U);
        if (st->prec_cache[idx].valid) {
            if (range) { range[0] = st->prec_cache[idx].range[0]; range[1] = st->prec_cache[idx].range[1]; }
            if (prec) *prec = st->prec_cache[idx].prec;
            return;
        }
    }
    uint32_t req[2] = { st_type, pt };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_SHADER_PREC_FMT, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 12) {
        int32_t out[3]; memcpy(out, rep, 12);
        if (range) { range[0] = out[0]; range[1] = out[1]; }
        if (prec) *prec = out[2];
        if (idx >= 0) {
            st->prec_cache[idx].range[0] = out[0];
            st->prec_cache[idx].range[1] = out[1];
            st->prec_cache[idx].prec = out[2];
            st->prec_cache[idx].valid = 1;
        }
    }
}

static void uproot_glTexParameterfv(GLenum t, GLenum p, const GLfloat *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    struct { uint32_t f, t, p; float v[4]; } req = { 1, t, p, { v[0], 0, 0, 0 } };
    if (p == 0x1004 /* GL_TEXTURE_BORDER_COLOR */) memcpy(req.v, v, 16);
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_TEX_PARAM_V, 0, &req, sizeof(req));
}
static void uproot_glTexParameteriv(GLenum t, GLenum p, const GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    struct { uint32_t f, t, p; int32_t v[4]; } req = { 0, t, p, { v[0], 0, 0, 0 } };
    if (p == 0x1004) memcpy(req.v, v, 16);
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_TEX_PARAM_V, 0, &req, sizeof(req));
}
static void uproot_glGetTexParameterfv(GLenum t, GLenum p, GLfloat *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { 1, t, p }; const void *rep = NULL; uint32_t rlen = 0;
    uint32_t want = (p == 0x1004) ? 16U : 4U;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_TEX_PARAM, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= want)
        memcpy(v, rep, want);
}
static void uproot_glGetTexParameteriv(GLenum t, GLenum p, GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { 0, t, p }; const void *rep = NULL; uint32_t rlen = 0;
    uint32_t want = (p == 0x1004) ? 16U : 4U;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_TEX_PARAM, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= want)
        memcpy(v, rep, want);
}
static void uproot_glSamplerParameterfv(GLuint s, GLenum p, const GLfloat *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    struct { uint32_t f, s, p; float v[4]; } req = { 1, s, p, { v[0], 0, 0, 0 } };
    if (p == 0x1004) memcpy(req.v, v, 16);
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_SAMPLER_PARAM_V, 0, &req, sizeof(req));
}
static void uproot_glSamplerParameteriv(GLuint s, GLenum p, const GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    struct { uint32_t f, s, p; int32_t v[4]; } req = { 0, s, p, { v[0], 0, 0, 0 } };
    if (p == 0x1004) memcpy(req.v, v, 16);
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_SAMPLER_PARAM_V, 0, &req, sizeof(req));
}
static void uproot_glGetSamplerParameterfv(GLuint s, GLenum p, GLfloat *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { 1, s, p }; const void *rep = NULL; uint32_t rlen = 0;
    uint32_t want = (p == 0x1004) ? 16U : 4U;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_SAMPLER_PARAM, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= want)
        memcpy(v, rep, want);
}
static void uproot_glGetSamplerParameteriv(GLuint s, GLenum p, GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { 0, s, p }; const void *rep = NULL; uint32_t rlen = 0;
    uint32_t want = (p == 0x1004) ? 16U : 4U;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_SAMPLER_PARAM, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= want)
        memcpy(v, rep, want);
}
static void uproot_glGetFramebufferAttachmentParameteriv(GLenum t, GLenum att, GLenum p, GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { t, att, p }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_FBO_ATTACH_PARAM, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(v, rep, 4);
}
static void uproot_glGetRenderbufferParameteriv(GLenum t, GLenum p, GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[2] = { t, p }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_RBO_PARAM, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(v, rep, 4);
}
static void uproot_glGetVertexAttribiv(GLuint i, GLenum p, GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { 0, i, p }; const void *rep = NULL; uint32_t rlen = 0;
    uint32_t want = (p == 0x8626 /* GL_CURRENT_VERTEX_ATTRIB */) ? 16U : 4U;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_VERTEX_ATTRIB, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= want)
        memcpy(v, rep, want);
}
static void uproot_glGetVertexAttribfv(GLuint i, GLenum p, GLfloat *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { 1, i, p }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_VERTEX_ATTRIB, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 16)
        memcpy(v, rep, 16);
}
static void uproot_glGetVertexAttribIiv(GLuint i, GLenum p, GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { 2, i, p }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_VERTEX_ATTRIB, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 16)
        memcpy(v, rep, 16);
}
static void uproot_glGetVertexAttribIuiv(GLuint i, GLenum p, GLuint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { 3, i, p }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_VERTEX_ATTRIB, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 16)
        memcpy(v, rep, 16);
}
static void uproot_glGetVertexAttribPointerv(GLuint idx, GLenum pname, void **ptr) {
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!ptr) return;
    if (st && idx < UGPU_MAX_ATTRIBS && pname == GL_VERTEX_ATTRIB_ARRAY_POINTER)
        *ptr = (void *)get_cur_vao(st)->attribs[idx].client_ptr;
    else
        *ptr = NULL;
}
static void uproot_glGetUniformfv(GLuint prog, GLint loc, GLfloat *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { 0, prog, (uint32_t)loc }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_UNIFORM_VAL, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(v, rep, rlen <= 64 ? rlen : 64);
}
static void uproot_glGetUniformiv(GLuint prog, GLint loc, GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { 1, prog, (uint32_t)loc }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_UNIFORM_VAL, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(v, rep, rlen <= 64 ? rlen : 64);
}
static void uproot_glGetUniformuiv(GLuint prog, GLint loc, GLuint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { 2, prog, (uint32_t)loc }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_UNIFORM_VAL, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(v, rep, rlen <= 64 ? rlen : 64);
}
static void uproot_glGetnUniformfv(GLuint prog, GLint loc, GLsizei bs, GLfloat *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v || bs <= 0) return;
    uint32_t req[3] = { 0, prog, (uint32_t)loc }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_UNIFORM_VAL, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(v, rep, rlen < (uint32_t)bs ? rlen : (uint32_t)bs);
}
static void uproot_glGetnUniformiv(GLuint prog, GLint loc, GLsizei bs, GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v || bs <= 0) return;
    uint32_t req[3] = { 1, prog, (uint32_t)loc }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_UNIFORM_VAL, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(v, rep, rlen < (uint32_t)bs ? rlen : (uint32_t)bs);
}
static void uproot_glGetnUniformuiv(GLuint prog, GLint loc, GLsizei bs, GLuint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v || bs <= 0) return;
    uint32_t req[3] = { 2, prog, (uint32_t)loc }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_UNIFORM_VAL, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(v, rep, rlen < (uint32_t)bs ? rlen : (uint32_t)bs);
}

static void uproot_glGetActiveUniformBlockiv(GLuint prog, GLuint idx, GLenum pname, GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    uint32_t req[3] = { prog, idx, pname }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_ACTIVE_UB_IV, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(v, rep, rlen);
}
static void uproot_glGetActiveUniformBlockName(GLuint prog, GLuint idx, GLsizei bs, GLsizei *l, GLchar *n) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    uint32_t req[3] = { prog, idx, (uint32_t)(bs > 0 ? bs : 0) }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_ACTIVE_UB_NAME, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4) {
        uint32_t sl = 0; memcpy(&sl, rep, 4);
        if (l) *l = (GLsizei)sl;
        if (n && bs > 0) {
            uint32_t cp = sl < (uint32_t)(bs - 1) ? sl : (uint32_t)(bs - 1);
            if (cp > rlen - 4U) cp = rlen - 4U;
            if (cp > 0) memcpy(n, (const uint8_t *)rep + 4, cp);
            n[cp] = '\0';
        }
    }
}
static void uproot_glGetActiveUniformsiv(GLuint prog, GLsizei cnt, const GLuint *idxs, GLenum pname, GLint *out) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || cnt <= 0 || !idxs || !out) return;
    uint32_t n = (uint32_t)(cnt > 1024 ? 1024 : cnt);
    uint8_t *buf = (uint8_t *)malloc(12 + n * 4U);
    if (!buf) return;
    memcpy(buf, &prog, 4); memcpy(buf + 4, &n, 4); memcpy(buf + 8, &pname, 4);
    memcpy(buf + 12, idxs, n * 4U);
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_ACTIVE_UNIFORMSIV, 0, buf, 12 + n * 4U, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= n * 4U)
        memcpy(out, rep, n * 4U);
    free(buf);
}

static void uproot_glGetProgramBinary(GLuint prog, GLsizei bs, GLsizei *len, GLenum *fmt, void *bin) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    uint32_t req[2] = { prog, (uint32_t)(bs > 0 ? bs : 0) }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_PROGRAM_BINARY, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 8) {
        uint32_t hdr[2]; memcpy(hdr, rep, 8);
        if (len) *len = (GLsizei)hdr[0];
        if (fmt) *fmt = hdr[1];
        if (bin && hdr[0] > 0 && rlen >= 8U + hdr[0]) memcpy(bin, (const uint8_t *)rep + 8, hdr[0]);
    }
}
static void uproot_glProgramBinary(GLuint prog, GLenum fmt, const void *bin, GLsizei len) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !bin || len <= 0) return;
    struct { uint32_t prog, fmt, len; } hdr = { prog, fmt, (uint32_t)len };
    send_with_data(r, UGPU_OP_GL_PROGRAM_BINARY, &hdr, sizeof(hdr), bin, (size_t)len);
}

/* GL Sync objects */
static GLsync uproot_glFenceSync(GLenum cond, GLbitfield flags) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return NULL;
    uint32_t req[2] = { cond, flags }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_FENCE_SYNC, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) != 0 || rlen < 4)
        return NULL;
    uint32_t hid = 0; memcpy(&hid, rep, 4);
    return (GLsync)(uintptr_t)hid;
}
static void uproot_glDeleteSync(GLsync sync) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !sync) return;
    uint32_t hid = (uint32_t)(uintptr_t)sync;
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_DELETE_SYNC, 0, &hid, 4);
}
static GLenum uproot_glClientWaitSync(GLsync sync, GLbitfield flags, GLuint64 timeout) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !sync) return GL_ALREADY_SIGNALED;
    struct { uint32_t hid, flags; uint64_t timeout; } req = { (uint32_t)(uintptr_t)sync, flags, timeout };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_CLIENT_WAIT_SYNC, 0, &req, sizeof(req), NULL, 0, &rep, &rlen, NULL, 0, NULL) != 0 || rlen < 4)
        return GL_ALREADY_SIGNALED;
    GLenum res = GL_ALREADY_SIGNALED; memcpy(&res, rep, 4);
    return res;
}
static void uproot_glWaitSync(GLsync sync, GLbitfield flags, GLuint64 timeout) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !sync) return;
    struct { uint32_t hid, flags; uint64_t timeout; } req = { (uint32_t)(uintptr_t)sync, flags, timeout };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_WAIT_SYNC, 0, &req, sizeof(req));
}
static void uproot_glGetSynciv(GLsync sync, GLenum pname, GLsizei bs, GLsizei *len, GLint *vals) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !sync) return;
    uint32_t req[3] = { (uint32_t)(uintptr_t)sync, pname, (uint32_t)bs };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_SYNCIV, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 8) {
        int32_t out[2]; memcpy(out, rep, 8);
        if (len) *len = out[0];
        if (vals && bs > 0) vals[0] = out[1];
    }
}

static void uproot_glGetQueryiv(GLenum target, GLenum pname, GLint *params) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !params) return;
    uint32_t req[2] = { target, pname }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_QUERYIV, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(params, rep, 4);
}
static void uproot_glGetQueryObjectuiv(GLuint id, GLenum pname, GLuint *params) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !params) return;
    uint32_t req[2] = { id, pname }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_QUERY_OBJECT, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(params, rep, 4);
}
static void uproot_glGetInternalformativ(GLenum t, GLenum inf, GLenum p, GLsizei bs, GLint *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v || bs <= 0) return;
    uint32_t req[4] = { t, inf, p, (uint32_t)bs }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_INTERNALFORMATIV, 0, req, 16, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen > 0)
        memcpy(v, rep, rlen < (uint32_t)bs * 4U ? rlen : (uint32_t)bs * 4U);
}
static void uproot_glGetMultisamplefv(GLenum pname, GLuint idx, GLfloat *val) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !val) return;
    uint32_t req[2] = { pname, idx }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_MULTISAMPLEFV, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 8)
        memcpy(val, rep, 8);
}

/* EGLImage GLES OES extensions + Debug/Marker no-ops */
static void uproot_glEGLImageTargetTexture2DOES(GLenum target, GLeglImageOES img) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    uint32_t req[2] = { target, (uint32_t)(uintptr_t)img };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_EGL_IMAGE_TEX2D, 0, req, 8);
}
static void uproot_glEGLImageTargetRenderbufferStorageOES(GLenum target, GLeglImageOES img) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    uint32_t req[2] = { target, (uint32_t)(uintptr_t)img };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_EGL_IMAGE_RBO, 0, req, 8);
}
static void uproot_glDebugNoop4(GLenum a, GLenum b, GLuint c, GLenum d, GLsizei e, const GLchar *f) { (void)a;(void)b;(void)c;(void)d;(void)e;(void)f; }
static void uproot_glDebugCbNoop(GLDEBUGPROC cb, const void *up) { (void)cb; (void)up; }
static void uproot_glDebugCtrlNoop(GLenum a, GLenum b, GLenum c, GLsizei d, const GLuint *e, GLboolean f) { (void)a;(void)b;(void)c;(void)d;(void)e;(void)f; }
static void uproot_glPushDebugNoop(GLenum a, GLuint b, GLsizei c, const GLchar *d) { (void)a;(void)b;(void)c;(void)d; }
static void uproot_glPopDebugNoop(void) {}
static void uproot_glObjectLabelNoop(GLenum a, GLuint b, GLsizei c, const GLchar *d) { (void)a;(void)b;(void)c;(void)d; }
static void uproot_glObjectPtrLabelNoop(const void *a, GLsizei b, const GLchar *c) { (void)a;(void)b;(void)c; }
static GLuint uproot_glGetDebugMessageLog(GLuint count, GLsizei bufSize, GLenum *sources, GLenum *types,
                                          GLuint *ids, GLenum *severities, GLsizei *lengths, GLchar *log) {
    (void)count;(void)bufSize;(void)sources;(void)types;(void)ids;(void)severities;(void)lengths;(void)log;
    return 0;
}
static void uproot_glGetObjectLabel(GLenum id, GLuint name, GLsizei bs, GLsizei *len, GLchar *lbl) {
    (void)id;(void)name;
    if (len) *len = 0;
    if (lbl && bs > 0) lbl[0] = '\0';
}
static void uproot_glGetObjectPtrLabel(const void *ptr, GLsizei bs, GLsizei *len, GLchar *lbl) {
    (void)ptr;
    if (len) *len = 0;
    if (lbl && bs > 0) lbl[0] = '\0';
}
static void uproot_glGetPointerv(GLenum pname, void **params) { (void)pname; if (params) *params = NULL; }

/* Remaining GLES 2.0 / 3.0 / 3.1 / 3.2 standard entrypoints (100% libGLESv2 coverage!) */
static void uproot_glGetAttachedShaders(GLuint prog, GLsizei maxCount, GLsizei *count, GLuint *shaders) {
    ugpu_ring_t *r = uproot_gles_ring();
    if (!r || maxCount < 0) return;
    uint32_t req[2] = { prog, (uint32_t)(maxCount > 64 ? 64 : maxCount) };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_ATTACHED_SHADERS, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4) {
        uint32_t cnt = 0; memcpy(&cnt, rep, 4);
        if (cnt > (uint32_t)maxCount) cnt = (uint32_t)maxCount;
        if (count) *count = (GLsizei)cnt;
        if (shaders && cnt > 0 && rlen >= (1U + cnt) * 4U) memcpy(shaders, (const uint8_t *)rep + 4, cnt * 4U);
    } else if (count) {
        *count = 0;
    }
}

static void uproot_glGetBufferPointerv(GLenum target, GLenum pname, void **params) {
    ugpu_gl_ctx_state_t *st = uproot_gles_ctx_state();
    if (!params) return;
    *params = NULL;
    if (!st || pname != 0x88BD /* GL_BUFFER_MAP_POINTER */) return;
    GLuint bid = get_bound_buf_for_target(st, target);
    for (int i = 0; i < UGPU_MAX_MAPPED; i++) {
        if (st->mapped[i].used && st->mapped[i].buf_id == bid) {
            *params = st->mapped[i].shadow;
            return;
        }
    }
}

static GLboolean uproot_glIsSync(GLsync sync) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !sync) return GL_FALSE;
    uint32_t hid = (uint32_t)(uintptr_t)sync;
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_IS_SYNC, 0, &hid, 4, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 1)
        return *(const GLboolean *)rep;
    return GL_FALSE;
}

static void uproot_glGetFramebufferParameteriv(GLenum target, GLenum pname, GLint *params) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !params) return;
    uint32_t req[2] = { target, pname }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_FBO_PARAM, 0, req, 8, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(params, rep, 4);
}

static void uproot_glDrawArraysIndirect(GLenum mode, const void *indirect) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    struct { uint32_t is_elem, mode, type, pad; uint64_t off; } req = { 0, mode, 0, 0, (uint64_t)(uintptr_t)indirect };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_DRAW_INDIRECT, 0, &req, sizeof(req));
}

static void uproot_glDrawElementsIndirect(GLenum mode, GLenum type, const void *indirect) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    struct { uint32_t is_elem, mode, type, pad; uint64_t off; } req = { 1, mode, type, 0, (uint64_t)(uintptr_t)indirect };
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_DRAW_INDIRECT, 0, &req, sizeof(req));
}

static void uproot_glTransformFeedbackVaryings(GLuint prog, GLsizei count, const GLchar *const *varyings, GLenum mode) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || count < 0 || (count > 0 && !varyings)) return;
    uint32_t n = (uint32_t)(count > 256 ? 256 : count);
    size_t total = 12;
    for (uint32_t i = 0; i < n; i++) total += (varyings[i] ? strlen(varyings[i]) : 0) + 1;
    uint8_t *buf = (uint8_t *)malloc(total);
    if (!buf) return;
    memcpy(buf, &prog, 4); memcpy(buf + 4, &n, 4); memcpy(buf + 8, &mode, 4);
    size_t pos = 12;
    for (uint32_t i = 0; i < n; i++) {
        const char *s = varyings[i] ? varyings[i] : "";
        size_t sl = strlen(s) + 1;
        memcpy(buf + pos, s, sl); pos += sl;
    }
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_TRANSFORM_FB_VARYINGS, 0, buf, (uint32_t)total);
    free(buf);
}

static void uproot_glGetTransformFeedbackVarying(GLuint prog, GLuint idx, GLsizei bs, GLsizei *len, GLsizei *sz, GLenum *ty, GLchar *name) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    uint32_t req[3] = { prog, idx, (uint32_t)(bs > 0 ? bs : 0) };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_TF_VARYING, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 12) {
        struct { uint32_t len; int32_t sz; uint32_t ty; } h;
        memcpy(&h, rep, 12);
        if (len) *len = (GLsizei)h.len;
        if (sz) *sz = (GLsizei)h.sz;
        if (ty) *ty = h.ty;
        if (name && bs > 0) {
            uint32_t cp = h.len < (uint32_t)(bs - 1) ? h.len : (uint32_t)(bs - 1);
            if (cp > rlen - 12U) cp = rlen - 12U;
            if (cp > 0) memcpy(name, (const uint8_t *)rep + 12, cp);
            name[cp] = '\0';
        }
    }
}

static void uproot_glGetProgramInterfaceiv(GLuint prog, GLenum iface, GLenum pname, GLint *params) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !params) return;
    uint32_t req[3] = { prog, iface, pname }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_PROGRAM_IFACE, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(params, rep, 4);
}
static GLuint uproot_glGetProgramResourceIndex(GLuint prog, GLenum iface, const GLchar *name) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !name) return GL_INVALID_INDEX;
    size_t nlen = strlen(name) + 1; uint8_t buf[512];
    if (8 + nlen > sizeof(buf)) return GL_INVALID_INDEX;
    memcpy(buf, &prog, 4); memcpy(buf + 4, &iface, 4); memcpy(buf + 8, name, nlen);
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_PROGRAM_RES_IDX, 0, buf, (uint32_t)(8 + nlen), NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4) {
        GLuint idx = GL_INVALID_INDEX; memcpy(&idx, rep, 4); return idx;
    }
    return GL_INVALID_INDEX;
}
static GLint uproot_glGetProgramResourceLocation(GLuint prog, GLenum iface, const GLchar *name) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !name) return -1;
    size_t nlen = strlen(name) + 1; uint8_t buf[512];
    if (8 + nlen > sizeof(buf)) return -1;
    memcpy(buf, &prog, 4); memcpy(buf + 4, &iface, 4); memcpy(buf + 8, name, nlen);
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_PROGRAM_RES_LOC, 0, buf, (uint32_t)(8 + nlen), NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4) {
        GLint loc = -1; memcpy(&loc, rep, 4); return loc;
    }
    return -1;
}
static void uproot_glGetProgramResourceName(GLuint prog, GLenum iface, GLuint idx, GLsizei bs, GLsizei *len, GLchar *name) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    uint32_t req[4] = { prog, iface, idx, (uint32_t)(bs > 0 ? bs : 0) };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_PROGRAM_RES_NAME, 0, req, 16, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4) {
        uint32_t sl = 0; memcpy(&sl, rep, 4);
        if (len) *len = (GLsizei)sl;
        if (name && bs > 0) {
            uint32_t cp = sl < (uint32_t)(bs - 1) ? sl : (uint32_t)(bs - 1);
            if (cp > rlen - 4U) cp = rlen - 4U;
            if (cp > 0) memcpy(name, (const uint8_t *)rep + 4, cp);
            name[cp] = '\0';
        }
    }
}
static void uproot_glGetProgramResourceiv(GLuint prog, GLenum iface, GLuint idx, GLsizei propCount,
                                          const GLenum *props, GLsizei bs, GLsizei *len, GLint *params) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || propCount <= 0 || !props || bs <= 0 || !params) return;
    uint32_t pc = (uint32_t)(propCount > 64 ? 64 : propCount);
    uint32_t bufsz = (uint32_t)(bs > 128 ? 128 : bs);
    struct { uint32_t prog, iface, idx, propCount, bufSize; } hdr = { prog, iface, idx, pc, bufsz };
    uint8_t msg[sizeof(hdr) + 64 * 4];
    memcpy(msg, &hdr, sizeof(hdr));
    memcpy(msg + sizeof(hdr), props, pc * 4U);
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_GET_PROGRAM_RES_IV, 0, msg, (uint32_t)(sizeof(hdr) + pc * 4U),
                             NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4) {
        GLint n = 0; memcpy(&n, rep, 4);
        if (n > (GLint)bufsz) n = (GLint)bufsz;
        if (len) *len = n;
        if (n > 0 && rlen >= (1U + (uint32_t)n) * 4U) memcpy(params, (const uint8_t *)rep + 4, (size_t)n * 4U);
    }
}

static void tex_samp_iparam_set(uint32_t kind, uint32_t obj, GLenum p, const void *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    struct { uint32_t kind, obj, pname; uint32_t v[4]; } req = { kind, obj, p, {0,0,0,0} };
    memcpy(req.v, v, (p == 0x1004) ? 16 : 4);
    (void)ugpu_guest_send_async(r, UGPU_OP_GL_TEX_SAMPLER_I_PARAM, 0, &req, sizeof(req));
}
static void tex_samp_iparam_get(uint32_t kind, uint32_t obj, GLenum p, void *v) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !v) return;
    struct { uint32_t kind, obj, pname; uint32_t v[4]; } req = { kind, obj, p, {0,0,0,0} };
    const void *rep = NULL; uint32_t rlen = 0;
    uint32_t want = (p == 0x1004) ? 16U : 4U;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_TEX_SAMPLER_I_PARAM, 0, &req, sizeof(req), NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= want)
        memcpy(v, rep, want);
}
static void uproot_glTexParameterIiv(GLenum t, GLenum p, const GLint *v)        { tex_samp_iparam_set(0, t, p, v); }
static void uproot_glTexParameterIuiv(GLenum t, GLenum p, const GLuint *v)      { tex_samp_iparam_set(1, t, p, v); }
static void uproot_glGetTexParameterIiv(GLenum t, GLenum p, GLint *v)           { tex_samp_iparam_get(2, t, p, v); }
static void uproot_glGetTexParameterIuiv(GLenum t, GLenum p, GLuint *v)         { tex_samp_iparam_get(3, t, p, v); }
static void uproot_glSamplerParameterIiv(GLuint s, GLenum p, const GLint *v)    { tex_samp_iparam_set(4, s, p, v); }
static void uproot_glSamplerParameterIuiv(GLuint s, GLenum p, const GLuint *v)  { tex_samp_iparam_set(5, s, p, v); }
static void uproot_glGetSamplerParameterIiv(GLuint s, GLenum p, GLint *v)       { tex_samp_iparam_get(6, s, p, v); }
static void uproot_glGetSamplerParameterIuiv(GLuint s, GLenum p, GLuint *v)     { tex_samp_iparam_get(7, s, p, v); }

static void uproot_glGetProgramPipelineiv(GLuint pipe, GLenum pname, GLint *params) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || !params) return;
    uint32_t req[3] = { 0, pipe, pname }; const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_PROG_PIPELINE_OP, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
        memcpy(params, rep, 4);
}
static void uproot_glGetProgramPipelineInfoLog(GLuint pipe, GLsizei bs, GLsizei *len, GLchar *log) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r) return;
    uint32_t req[3] = { 1, pipe, (uint32_t)(bs > 0 ? bs : 0) };
    const void *rep = NULL; uint32_t rlen = 0;
    if (ugpu_guest_call_sync(r, UGPU_OP_GL_PROG_PIPELINE_OP, 0, req, 12, NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4) {
        uint32_t sl = 0; memcpy(&sl, rep, 4);
        if (len) *len = (GLsizei)sl;
        if (log && bs > 0) {
            uint32_t cp = sl < (uint32_t)(bs - 1) ? sl : (uint32_t)(bs - 1);
            if (cp > rlen - 4U) cp = rlen - 4U;
            if (cp > 0) memcpy(log, (const uint8_t *)rep + 4, cp);
            log[cp] = '\0';
        }
    }
}
static GLuint uproot_glCreateShaderProgramv(GLenum type, GLsizei count, const GLchar *const *strings) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || count <= 0 || !strings) return 0;
    size_t total = 0;
    for (GLsizei i = 0; i < count; i++) if (strings[i]) total += strlen(strings[i]);
    char *joined = (char *)malloc(total + 1);
    if (!joined) return 0;
    size_t pos = 0;
    for (GLsizei i = 0; i < count; i++) {
        if (!strings[i]) continue;
        size_t n = strlen(strings[i]); memcpy(joined + pos, strings[i], n); pos += n;
    }
    joined[total] = '\0';
    uint32_t hdr[3] = { 2, type, (uint32_t)total };
    const void *rep = NULL; uint32_t rlen = 0;
    GLuint pid = 0;
    if (12 + total + 1 <= 65536UL) {
        uint8_t *msg = (uint8_t *)malloc(12 + total + 1);
        if (msg) {
            memcpy(msg, hdr, 12); memcpy(msg + 12, joined, total + 1);
            if (ugpu_guest_call_sync(r, UGPU_OP_GL_PROG_PIPELINE_OP, 0, msg, (uint32_t)(12 + total + 1),
                                     NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
                memcpy(&pid, rep, 4);
            free(msg);
        }
    } else if (total + 1 <= r->bulk_cap) {
        memcpy(r->bulk_buf, joined, total + 1);
        if (ugpu_guest_call_sync(r, UGPU_OP_GL_PROG_PIPELINE_OP, UGPU_FLAG_BULK, hdr, 12,
                                 NULL, 0, &rep, &rlen, NULL, 0, NULL) == 0 && rlen >= 4)
            memcpy(&pid, rep, 4);
    }
    free(joined);
    return pid;
}

static void uproot_glShaderBinary(GLsizei count, const GLuint *shaders, GLenum binaryFormat,
                                  const void *binary, GLsizei length) {
    ugpu_ring_t *r = uproot_gles_ring(); if (!r || count <= 0 || !shaders || !binary || length <= 0) return;
    size_t raw_len = (size_t)count * 4UL + (size_t)length;
    if (raw_len > r->bulk_cap) return;
    struct { uint32_t count, fmt, len; } hdr = { (uint32_t)count, binaryFormat, (uint32_t)length };
    uint8_t *tmp = (uint8_t *)malloc(raw_len);
    if (!tmp) return;
    memcpy(tmp, shaders, (size_t)count * 4UL);
    memcpy(tmp + (size_t)count * 4UL, binary, (size_t)length);
    send_with_data(r, UGPU_OP_GL_SHADER_BINARY, &hdr, sizeof(hdr), tmp, raw_len);
    free(tmp);
}

/* Full GLES proc table (hand-written + 142 auto-generated scalar entrypoints!) */
static const ugpu_proc_entry_t g_gles_hand_procs[] = {
    { "glGetString", (void *)uproot_glGetString },
    { "glGetStringi", (void *)uproot_glGetStringi },
    { "glGetError", (void *)uproot_glGetError },
    { "glGetIntegerv", (void *)uproot_glGetIntegerv },
    { "glGetFloatv", (void *)uproot_glGetFloatv },
    { "glGetBooleanv", (void *)uproot_glGetBooleanv },
    { "glGetInteger64v", (void *)uproot_glGetInteger64v },
    { "glGetIntegeri_v", (void *)uproot_glGetIntegeri_v },
    { "glGetInteger64i_v", (void *)uproot_glGetInteger64i_v },
    { "glGetBooleani_v", (void *)uproot_glGetBooleani_v },
    { "glGenBuffers", (void *)uproot_glGenBuffers },
    { "glDeleteBuffers", (void *)uproot_glDeleteBuffers },
    { "glGenTextures", (void *)uproot_glGenTextures },
    { "glDeleteTextures", (void *)uproot_glDeleteTextures },
    { "glGenFramebuffers", (void *)uproot_glGenFramebuffers },
    { "glDeleteFramebuffers", (void *)uproot_glDeleteFramebuffers },
    { "glGenRenderbuffers", (void *)uproot_glGenRenderbuffers },
    { "glDeleteRenderbuffers", (void *)uproot_glDeleteRenderbuffers },
    { "glGenVertexArrays", (void *)uproot_glGenVertexArrays },
    { "glGenVertexArraysOES", (void *)uproot_glGenVertexArrays },
    { "glDeleteVertexArrays", (void *)uproot_glDeleteVertexArrays },
    { "glDeleteVertexArraysOES", (void *)uproot_glDeleteVertexArrays },
    { "glGenQueries", (void *)uproot_glGenQueries },
    { "glDeleteQueries", (void *)uproot_glDeleteQueries },
    { "glGenSamplers", (void *)uproot_glGenSamplers },
    { "glDeleteSamplers", (void *)uproot_glDeleteSamplers },
    { "glGenTransformFeedbacks", (void *)uproot_glGenTransformFeedbacks },
    { "glDeleteTransformFeedbacks", (void *)uproot_glDeleteTransformFeedbacks },
    { "glGenProgramPipelines", (void *)uproot_glGenProgramPipelines },
    { "glDeleteProgramPipelines", (void *)uproot_glDeleteProgramPipelines },
    { "glBindFramebuffer", (void *)uproot_glBindFramebuffer },
    { "glViewport", (void *)uproot_glViewport_hook },
    { "glClear", (void *)uproot_glClear_hook },
    { "glCheckFramebufferStatus", (void *)uproot_glCheckFramebufferStatus },
    { "glBindBuffer", (void *)uproot_glBindBuffer },
    { "glBindBufferBase", (void *)uproot_glBindBufferBase },
    { "glBindBufferRange", (void *)uproot_glBindBufferRange },
    { "glBindVertexArray", (void *)uproot_glBindVertexArray },
    { "glBindVertexArrayOES", (void *)uproot_glBindVertexArray },
    { "glEnableVertexAttribArray", (void *)uproot_glEnableVertexAttribArray },
    { "glDisableVertexAttribArray", (void *)uproot_glDisableVertexAttribArray },
    { "glVertexAttribDivisor", (void *)uproot_glVertexAttribDivisor },
    { "glPixelStorei", (void *)uproot_glPixelStorei },
    { "glBindTexture", (void *)uproot_glBindTexture },
    { "glActiveTexture", (void *)uproot_glActiveTexture },
    { "glVertexAttribPointer", (void *)uproot_glVertexAttribPointer },
    { "glVertexAttribIPointer", (void *)uproot_glVertexAttribIPointer },
    { "glDrawArrays", (void *)uproot_glDrawArrays },
    { "glDrawArraysInstanced", (void *)uproot_glDrawArraysInstanced },
    { "glDrawElements", (void *)uproot_glDrawElements },
    { "glDrawRangeElements", (void *)uproot_glDrawRangeElements },
    { "glDrawElementsInstanced", (void *)uproot_glDrawElementsInstanced },
    { "glShaderSource", (void *)uproot_glShaderSource },
    { "glGetShaderiv", (void *)uproot_glGetShaderiv },
    { "glGetShaderInfoLog", (void *)uproot_glGetShaderInfoLog },
    { "glGetShaderSource", (void *)uproot_glGetShaderSource },
    { "glGetProgramiv", (void *)uproot_glGetProgramiv },
    { "glGetProgramInfoLog", (void *)uproot_glGetProgramInfoLog },
    { "glGetAttribLocation", (void *)uproot_glGetAttribLocation },
    { "glGetUniformLocation", (void *)uproot_glGetUniformLocation },
    { "glGetFragDataLocation", (void *)uproot_glGetFragDataLocation },
    { "glGetUniformBlockIndex", (void *)uproot_glGetUniformBlockIndex },
    { "glBindAttribLocation", (void *)uproot_glBindAttribLocation },
    { "glGetActiveAttrib", (void *)uproot_glGetActiveAttrib },
    { "glGetActiveUniform", (void *)uproot_glGetActiveUniform },
    { "glBufferData", (void *)uproot_glBufferData },
    { "glBufferSubData", (void *)uproot_glBufferSubData },
    { "glMapBufferRange", (void *)uproot_glMapBufferRange },
    { "glMapBufferRangeEXT", (void *)uproot_glMapBufferRange },
    { "glFlushMappedBufferRange", (void *)uproot_glFlushMappedBufferRange },
    { "glFlushMappedBufferRangeEXT", (void *)uproot_glFlushMappedBufferRange },
    { "glUnmapBuffer", (void *)uproot_glUnmapBuffer },
    { "glUnmapBufferOES", (void *)uproot_glUnmapBuffer },
    { "glMapBufferOES", (void *)uproot_glMapBufferOES },
    { "glGetBufferParameteriv", (void *)uproot_glGetBufferParameteriv },
    { "glGetBufferParameteri64v", (void *)uproot_glGetBufferParameteri64v },
    { "glTexImage2D", (void *)uproot_glTexImage2D },
    { "glTexSubImage2D", (void *)uproot_glTexSubImage2D },
    { "glTexImage3D", (void *)uproot_glTexImage3D },
    { "glTexSubImage3D", (void *)uproot_glTexSubImage3D },
    { "glCompressedTexImage2D", (void *)uproot_glCompressedTexImage2D },
    { "glCompressedTexSubImage2D", (void *)uproot_glCompressedTexSubImage2D },
    { "glReadPixels", (void *)uproot_glReadPixels },
    { "glReadnPixels", (void *)uproot_glReadnPixels },
    { "glUniform1fv", (void *)uproot_glUniform1fv },
    { "glUniform2fv", (void *)uproot_glUniform2fv },
    { "glUniform3fv", (void *)uproot_glUniform3fv },
    { "glUniform4fv", (void *)uproot_glUniform4fv },
    { "glUniform1iv", (void *)uproot_glUniform1iv },
    { "glUniform2iv", (void *)uproot_glUniform2iv },
    { "glUniform3iv", (void *)uproot_glUniform3iv },
    { "glUniform4iv", (void *)uproot_glUniform4iv },
    { "glUniform1uiv", (void *)uproot_glUniform1uiv },
    { "glUniform2uiv", (void *)uproot_glUniform2uiv },
    { "glUniform3uiv", (void *)uproot_glUniform3uiv },
    { "glUniform4uiv", (void *)uproot_glUniform4uiv },
    { "glUniformMatrix2fv", (void *)uproot_glUniformMatrix2fv },
    { "glUniformMatrix3fv", (void *)uproot_glUniformMatrix3fv },
    { "glUniformMatrix4fv", (void *)uproot_glUniformMatrix4fv },
    { "glUniformMatrix2x3fv", (void *)uproot_glUniformMatrix2x3fv },
    { "glUniformMatrix3x2fv", (void *)uproot_glUniformMatrix3x2fv },
    { "glUniformMatrix2x4fv", (void *)uproot_glUniformMatrix2x4fv },
    { "glUniformMatrix4x2fv", (void *)uproot_glUniformMatrix4x2fv },
    { "glUniformMatrix3x4fv", (void *)uproot_glUniformMatrix3x4fv },
    { "glUniformMatrix4x3fv", (void *)uproot_glUniformMatrix4x3fv },
    { "glProgramUniform1fv", (void *)uproot_glProgramUniform1fv },
    { "glProgramUniform2fv", (void *)uproot_glProgramUniform2fv },
    { "glProgramUniform3fv", (void *)uproot_glProgramUniform3fv },
    { "glProgramUniform4fv", (void *)uproot_glProgramUniform4fv },
    { "glProgramUniform1iv", (void *)uproot_glProgramUniform1iv },
    { "glProgramUniform2iv", (void *)uproot_glProgramUniform2iv },
    { "glProgramUniform3iv", (void *)uproot_glProgramUniform3iv },
    { "glProgramUniform4iv", (void *)uproot_glProgramUniform4iv },
    { "glProgramUniform1uiv", (void *)uproot_glProgramUniform1uiv },
    { "glProgramUniform2uiv", (void *)uproot_glProgramUniform2uiv },
    { "glProgramUniform3uiv", (void *)uproot_glProgramUniform3uiv },
    { "glProgramUniform4uiv", (void *)uproot_glProgramUniform4uiv },
    { "glProgramUniformMatrix2fv", (void *)uproot_glProgramUniformMatrix2fv },
    { "glProgramUniformMatrix3fv", (void *)uproot_glProgramUniformMatrix3fv },
    { "glProgramUniformMatrix4fv", (void *)uproot_glProgramUniformMatrix4fv },
    { "glProgramUniformMatrix2x3fv", (void *)uproot_glProgramUniformMatrix2x3fv },
    { "glProgramUniformMatrix3x2fv", (void *)uproot_glProgramUniformMatrix3x2fv },
    { "glProgramUniformMatrix2x4fv", (void *)uproot_glProgramUniformMatrix2x4fv },
    { "glProgramUniformMatrix4x2fv", (void *)uproot_glProgramUniformMatrix4x2fv },
    { "glProgramUniformMatrix3x4fv", (void *)uproot_glProgramUniformMatrix3x4fv },
    { "glProgramUniformMatrix4x3fv", (void *)uproot_glProgramUniformMatrix4x3fv },
    { "glProgramUniform1fvEXT", (void *)uproot_glProgramUniform1fv },
    { "glProgramUniform2fvEXT", (void *)uproot_glProgramUniform2fv },
    { "glProgramUniform3fvEXT", (void *)uproot_glProgramUniform3fv },
    { "glProgramUniform4fvEXT", (void *)uproot_glProgramUniform4fv },
    { "glProgramUniform1ivEXT", (void *)uproot_glProgramUniform1iv },
    { "glProgramUniform2ivEXT", (void *)uproot_glProgramUniform2iv },
    { "glProgramUniform3ivEXT", (void *)uproot_glProgramUniform3iv },
    { "glProgramUniform4ivEXT", (void *)uproot_glProgramUniform4iv },
    { "glProgramUniform1uivEXT", (void *)uproot_glProgramUniform1uiv },
    { "glProgramUniform2uivEXT", (void *)uproot_glProgramUniform2uiv },
    { "glProgramUniform3uivEXT", (void *)uproot_glProgramUniform3uiv },
    { "glProgramUniform4uivEXT", (void *)uproot_glProgramUniform4uiv },
    { "glProgramUniformMatrix2fvEXT", (void *)uproot_glProgramUniformMatrix2fv },
    { "glProgramUniformMatrix3fvEXT", (void *)uproot_glProgramUniformMatrix3fv },
    { "glProgramUniformMatrix4fvEXT", (void *)uproot_glProgramUniformMatrix4fv },
    { "glProgramUniformMatrix2x3fvEXT", (void *)uproot_glProgramUniformMatrix2x3fv },
    { "glProgramUniformMatrix3x2fvEXT", (void *)uproot_glProgramUniformMatrix3x2fv },
    { "glProgramUniformMatrix2x4fvEXT", (void *)uproot_glProgramUniformMatrix2x4fv },
    { "glProgramUniformMatrix4x2fvEXT", (void *)uproot_glProgramUniformMatrix4x2fv },
    { "glProgramUniformMatrix3x4fvEXT", (void *)uproot_glProgramUniformMatrix3x4fv },
    { "glProgramUniformMatrix4x3fvEXT", (void *)uproot_glProgramUniformMatrix4x3fv },
    { "glReadBuffer", (void *)uproot_glReadBuffer_remap },
    { "glGetUniformIndices", (void *)uproot_glGetUniformIndices },
    { "glDrawElementsBaseVertex", (void *)uproot_glDrawElementsBaseVertex },
    { "glDrawElementsBaseVertexOES", (void *)uproot_glDrawElementsBaseVertex },
    { "glDrawElementsBaseVertexEXT", (void *)uproot_glDrawElementsBaseVertex },
    { "glDrawRangeElementsBaseVertex", (void *)uproot_glDrawRangeElementsBaseVertex },
    { "glDrawRangeElementsBaseVertexOES", (void *)uproot_glDrawRangeElementsBaseVertex },
    { "glDrawRangeElementsBaseVertexEXT", (void *)uproot_glDrawRangeElementsBaseVertex },
    { "glDrawElementsInstancedBaseVertex", (void *)uproot_glDrawElementsInstancedBaseVertex },
    { "glDrawElementsInstancedBaseVertexOES", (void *)uproot_glDrawElementsInstancedBaseVertex },
    { "glDrawElementsInstancedBaseVertexEXT", (void *)uproot_glDrawElementsInstancedBaseVertex },
    { "glGetTexLevelParameteriv", (void *)uproot_glGetTexLevelParameteriv },
    { "glGetTexLevelParameterfv", (void *)uproot_glGetTexLevelParameterfv },
    { "glDrawBuffers", (void *)uproot_glDrawBuffers },
    { "glDrawBuffersEXT", (void *)uproot_glDrawBuffers },
    { "glInvalidateFramebuffer", (void *)uproot_glInvalidateFramebuffer },
    { "glDiscardFramebufferEXT", (void *)uproot_glInvalidateFramebuffer },
    { "glInvalidateSubFramebuffer", (void *)uproot_glInvalidateSubFramebuffer },
    { "glClearBufferfv", (void *)uproot_glClearBufferfv },
    { "glClearBufferiv", (void *)uproot_glClearBufferiv },
    { "glClearBufferuiv", (void *)uproot_glClearBufferuiv },
    { "glFlush", (void *)uproot_glFlush },
    { "glFinish", (void *)uproot_glFinish },
    { "glVertexAttrib1f", (void *)uproot_glVertexAttrib1f },
    { "glVertexAttrib2f", (void *)uproot_glVertexAttrib2f },
    { "glVertexAttrib3f", (void *)uproot_glVertexAttrib3f },
    { "glVertexAttrib4f", (void *)uproot_glVertexAttrib4f },
    { "glVertexAttrib1fv", (void *)uproot_glVertexAttrib1fv },
    { "glVertexAttrib2fv", (void *)uproot_glVertexAttrib2fv },
    { "glVertexAttrib3fv", (void *)uproot_glVertexAttrib3fv },
    { "glVertexAttrib4fv", (void *)uproot_glVertexAttrib4fv },
    { "glVertexAttribI4i", (void *)uproot_glVertexAttribI4i },
    { "glVertexAttribI4ui", (void *)uproot_glVertexAttribI4ui },
    { "glVertexAttribI4iv", (void *)uproot_glVertexAttribI4iv },
    { "glVertexAttribI4uiv", (void *)uproot_glVertexAttribI4uiv },
    { "glGetShaderPrecisionFormat", (void *)uproot_glGetShaderPrecisionFormat },
    { "glTexParameterfv", (void *)uproot_glTexParameterfv },
    { "glTexParameteriv", (void *)uproot_glTexParameteriv },
    { "glGetTexParameterfv", (void *)uproot_glGetTexParameterfv },
    { "glGetTexParameteriv", (void *)uproot_glGetTexParameteriv },
    { "glSamplerParameterfv", (void *)uproot_glSamplerParameterfv },
    { "glSamplerParameteriv", (void *)uproot_glSamplerParameteriv },
    { "glGetSamplerParameterfv", (void *)uproot_glGetSamplerParameterfv },
    { "glGetSamplerParameteriv", (void *)uproot_glGetSamplerParameteriv },
    { "glGetFramebufferAttachmentParameteriv", (void *)uproot_glGetFramebufferAttachmentParameteriv },
    { "glGetRenderbufferParameteriv", (void *)uproot_glGetRenderbufferParameteriv },
    { "glGetVertexAttribiv", (void *)uproot_glGetVertexAttribiv },
    { "glGetVertexAttribfv", (void *)uproot_glGetVertexAttribfv },
    { "glGetVertexAttribIiv", (void *)uproot_glGetVertexAttribIiv },
    { "glGetVertexAttribIuiv", (void *)uproot_glGetVertexAttribIuiv },
    { "glGetVertexAttribPointerv", (void *)uproot_glGetVertexAttribPointerv },
    { "glGetUniformfv", (void *)uproot_glGetUniformfv },
    { "glGetUniformiv", (void *)uproot_glGetUniformiv },
    { "glGetUniformuiv", (void *)uproot_glGetUniformuiv },
    { "glGetActiveUniformBlockiv", (void *)uproot_glGetActiveUniformBlockiv },
    { "glGetActiveUniformBlockName", (void *)uproot_glGetActiveUniformBlockName },
    { "glGetActiveUniformsiv", (void *)uproot_glGetActiveUniformsiv },
    { "glGetProgramBinary", (void *)uproot_glGetProgramBinary },
    { "glProgramBinary", (void *)uproot_glProgramBinary },
    { "glFenceSync", (void *)uproot_glFenceSync },
    { "glDeleteSync", (void *)uproot_glDeleteSync },
    { "glClientWaitSync", (void *)uproot_glClientWaitSync },
    { "glWaitSync", (void *)uproot_glWaitSync },
    { "glGetSynciv", (void *)uproot_glGetSynciv },
    { "glGetQueryiv", (void *)uproot_glGetQueryiv },
    { "glGetQueryObjectuiv", (void *)uproot_glGetQueryObjectuiv },
    { "glGetInternalformativ", (void *)uproot_glGetInternalformativ },
    { "glGetMultisamplefv", (void *)uproot_glGetMultisamplefv },
    { "glEGLImageTargetTexture2DOES", (void *)uproot_glEGLImageTargetTexture2DOES },
    { "glEGLImageTargetRenderbufferStorageOES", (void *)uproot_glEGLImageTargetRenderbufferStorageOES },
    { "glDebugMessageInsert", (void *)uproot_glDebugNoop4 },
    { "glDebugMessageInsertKHR", (void *)uproot_glDebugNoop4 },
    { "glDebugMessageCallback", (void *)uproot_glDebugCbNoop },
    { "glDebugMessageCallbackKHR", (void *)uproot_glDebugCbNoop },
    { "glDebugMessageControl", (void *)uproot_glDebugCtrlNoop },
    { "glDebugMessageControlKHR", (void *)uproot_glDebugCtrlNoop },
    { "glPushDebugGroup", (void *)uproot_glPushDebugNoop },
    { "glPushDebugGroupKHR", (void *)uproot_glPushDebugNoop },
    { "glPopDebugGroup", (void *)uproot_glPopDebugNoop },
    { "glPopDebugGroupKHR", (void *)uproot_glPopDebugNoop },
    { "glObjectLabel", (void *)uproot_glObjectLabelNoop },
    { "glObjectLabelKHR", (void *)uproot_glObjectLabelNoop },
    /* Core ES3/ES3.2 EXT/OES aliases required by ANGLE, Skia, GTK4, Qt6, SDL2 */
    { "glTexStorage2DEXT", (void *)uproot_glTexStorage2D },
    { "glTexStorage3DEXT", (void *)uproot_glTexStorage3D },
    { "glBindVertexArrayOES", (void *)uproot_glBindVertexArray },
    { "glGenVertexArraysOES", (void *)uproot_glGenVertexArrays },
    { "glDeleteVertexArraysOES", (void *)uproot_glDeleteVertexArrays },
    { "glIsVertexArrayOES", (void *)uproot_glIsVertexArray },
    { "glMapBufferRangeEXT", (void *)uproot_glMapBufferRange },
    { "glFlushMappedBufferRangeEXT", (void *)uproot_glFlushMappedBufferRange },
    { "glUnmapBufferOES", (void *)uproot_glUnmapBuffer },
    { "glCopyImageSubDataEXT", (void *)uproot_glCopyImageSubData },
    { "glCopyImageSubDataOES", (void *)uproot_glCopyImageSubData },
    { "glColorMaskiEXT", (void *)uproot_glColorMaski },
    { "glColorMaskiOES", (void *)uproot_glColorMaski },
    { "glEnableiEXT", (void *)uproot_glEnablei },
    { "glEnableiOES", (void *)uproot_glEnablei },
    { "glDisableiEXT", (void *)uproot_glDisablei },
    { "glDisableiOES", (void *)uproot_glDisablei },
    { "glIsEnablediEXT", (void *)uproot_glIsEnabledi },
    { "glIsEnablediOES", (void *)uproot_glIsEnabledi },
    { "glBlendEquationiEXT", (void *)uproot_glBlendEquationi },
    { "glBlendEquationiOES", (void *)uproot_glBlendEquationi },
    { "glBlendEquationSeparateiEXT", (void *)uproot_glBlendEquationSeparatei },
    { "glBlendEquationSeparateiOES", (void *)uproot_glBlendEquationSeparatei },
    { "glBlendFunciEXT", (void *)uproot_glBlendFunci },
    { "glBlendFunciOES", (void *)uproot_glBlendFunci },
    { "glBlendFuncSeparateiEXT", (void *)uproot_glBlendFuncSeparatei },
    { "glBlendFuncSeparateiOES", (void *)uproot_glBlendFuncSeparatei },
    { "glTexImage3DOES", (void *)uproot_glTexImage3D },
    { "glTexSubImage3DOES", (void *)uproot_glTexSubImage3D },
    { "glRenderbufferStorageMultisampleEXT", (void *)uproot_glRenderbufferStorageMultisample },
    { "glRenderbufferStorageMultisampleANGLE", (void *)uproot_glRenderbufferStorageMultisample },
    { "glBlitFramebufferANGLE", (void *)uproot_glBlitFramebuffer },
    { "glBlitFramebufferNV", (void *)uproot_glBlitFramebuffer },
    { "glBeginQueryEXT", (void *)uproot_glBeginQuery },
    { "glEndQueryEXT", (void *)uproot_glEndQuery },
    { "glGenQueriesEXT", (void *)uproot_glGenQueries },
    { "glDeleteQueriesEXT", (void *)uproot_glDeleteQueries },
    { "glIsQueryEXT", (void *)uproot_glIsQuery },
    { "glGetQueryivEXT", (void *)uproot_glGetQueryiv },
    { "glGetQueryObjectuivEXT", (void *)uproot_glGetQueryObjectuiv },
    { "glGetProgramBinaryOES", (void *)uproot_glGetProgramBinary },
    { "glProgramBinaryOES", (void *)uproot_glProgramBinary },
    /* Remaining standard GLES 2.0/3.0/3.1/3.2 entrypoints (100% libGLESv2 coverage!) */
    { "glCompressedTexImage3D", (void *)uproot_glCompressedTexImage3D },
    { "glCompressedTexSubImage3D", (void *)uproot_glCompressedTexSubImage3D },
    { "glGetAttachedShaders", (void *)uproot_glGetAttachedShaders },
    { "glGetBufferPointerv", (void *)uproot_glGetBufferPointerv },
    { "glGetBufferPointervOES", (void *)uproot_glGetBufferPointerv },
    { "glIsSync", (void *)uproot_glIsSync },
    { "glGetFramebufferParameteriv", (void *)uproot_glGetFramebufferParameteriv },
    { "glDrawArraysIndirect", (void *)uproot_glDrawArraysIndirect },
    { "glDrawElementsIndirect", (void *)uproot_glDrawElementsIndirect },
    { "glTransformFeedbackVaryings", (void *)uproot_glTransformFeedbackVaryings },
    { "glGetTransformFeedbackVarying", (void *)uproot_glGetTransformFeedbackVarying },
    { "glGetProgramInterfaceiv", (void *)uproot_glGetProgramInterfaceiv },
    { "glGetProgramResourceIndex", (void *)uproot_glGetProgramResourceIndex },
    { "glGetProgramResourceLocation", (void *)uproot_glGetProgramResourceLocation },
    { "glGetProgramResourceName", (void *)uproot_glGetProgramResourceName },
    { "glGetProgramResourceiv", (void *)uproot_glGetProgramResourceiv },
    { "glTexParameterIiv", (void *)uproot_glTexParameterIiv },
    { "glTexParameterIivEXT", (void *)uproot_glTexParameterIiv },
    { "glTexParameterIivOES", (void *)uproot_glTexParameterIiv },
    { "glTexParameterIuiv", (void *)uproot_glTexParameterIuiv },
    { "glTexParameterIuivEXT", (void *)uproot_glTexParameterIuiv },
    { "glTexParameterIuivOES", (void *)uproot_glTexParameterIuiv },
    { "glGetTexParameterIiv", (void *)uproot_glGetTexParameterIiv },
    { "glGetTexParameterIivEXT", (void *)uproot_glGetTexParameterIiv },
    { "glGetTexParameterIivOES", (void *)uproot_glGetTexParameterIiv },
    { "glGetTexParameterIuiv", (void *)uproot_glGetTexParameterIuiv },
    { "glGetTexParameterIuivEXT", (void *)uproot_glGetTexParameterIuiv },
    { "glGetTexParameterIuivOES", (void *)uproot_glGetTexParameterIuiv },
    { "glSamplerParameterIiv", (void *)uproot_glSamplerParameterIiv },
    { "glSamplerParameterIivEXT", (void *)uproot_glSamplerParameterIiv },
    { "glSamplerParameterIivOES", (void *)uproot_glSamplerParameterIiv },
    { "glSamplerParameterIuiv", (void *)uproot_glSamplerParameterIuiv },
    { "glSamplerParameterIuivEXT", (void *)uproot_glSamplerParameterIuiv },
    { "glSamplerParameterIuivOES", (void *)uproot_glSamplerParameterIuiv },
    { "glGetSamplerParameterIiv", (void *)uproot_glGetSamplerParameterIiv },
    { "glGetSamplerParameterIivEXT", (void *)uproot_glGetSamplerParameterIiv },
    { "glGetSamplerParameterIivOES", (void *)uproot_glGetSamplerParameterIiv },
    { "glGetSamplerParameterIuiv", (void *)uproot_glGetSamplerParameterIuiv },
    { "glGetSamplerParameterIuivEXT", (void *)uproot_glGetSamplerParameterIuiv },
    { "glGetSamplerParameterIuivOES", (void *)uproot_glGetSamplerParameterIuiv },
    { "glGetProgramPipelineiv", (void *)uproot_glGetProgramPipelineiv },
    { "glGetProgramPipelineInfoLog", (void *)uproot_glGetProgramPipelineInfoLog },
    { "glCreateShaderProgramv", (void *)uproot_glCreateShaderProgramv },
    { "glShaderBinary", (void *)uproot_glShaderBinary },
    { "glGetnUniformfv", (void *)uproot_glGetnUniformfv },
    { "glGetnUniformiv", (void *)uproot_glGetnUniformiv },
    { "glGetnUniformuiv", (void *)uproot_glGetnUniformuiv },
    { "glGetDebugMessageLog", (void *)uproot_glGetDebugMessageLog },
    { "glGetDebugMessageLogKHR", (void *)uproot_glGetDebugMessageLog },
    { "glObjectPtrLabel", (void *)uproot_glObjectPtrLabelNoop },
    { "glObjectPtrLabelKHR", (void *)uproot_glObjectPtrLabelNoop },
    { "glGetObjectLabel", (void *)uproot_glGetObjectLabel },
    { "glGetObjectLabelKHR", (void *)uproot_glGetObjectLabel },
    { "glGetObjectPtrLabel", (void *)uproot_glGetObjectPtrLabel },
    { "glGetObjectPtrLabelKHR", (void *)uproot_glGetObjectPtrLabel },
    { "glGetPointerv", (void *)uproot_glGetPointerv },
    { "glGetPointervKHR", (void *)uproot_glGetPointerv },
    { NULL, NULL }
};

void *uproot_gles_get_proc_address(const char *name) {
    if (!name) return NULL;
    for (size_t i = 0; g_gles_hand_procs[i].name != NULL; i++) {
        if (strcmp(name, g_gles_hand_procs[i].name) == 0) return g_gles_hand_procs[i].fn;
    }
    for (size_t i = 0; g_gles_gen_procs[i].name != NULL; i++) {
        if (strcmp(name, g_gles_gen_procs[i].name) == 0) return g_gles_gen_procs[i].fn;
    }
    return NULL;
}

#ifdef UGPU_EXPORT_DIRECT_API
#include "gles_direct_exports.inc"
#endif
