/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Easter egg: congrats on finding part 2! ("tahap" = "stage" in Indonesian —
 * kept intentionally as a nod to the early Termux GPU bring-up.)
 *
 * Phase 6 Tahap 2 Deep Verification Test (runs inside guest Linux via libglvnd):
 *   1. EGL 1.5 + GLES 3.0+ hardware renderer identity (uProot-GPU)
 *   2. glMapBufferRange / glUnmapBuffer + VAO + VBO triangle draw + pixel check
 *   3. Client-side vertex arrays (VBO=0) + client-side index buffer glDrawElements
 *   4. Offscreen FBO + glTexStorage2D + glBlitFramebuffer + glReadPixels
 *   5. Multi-threaded 1:1 shared EGL contexts (2 concurrent threads + shared texture)
 *   6. fork() safety after eglInitialize()
 *   7. Optional Wayland wl_egl_window live surface + swap + resize (when WAYLAND_DISPLAY set)
 */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <unistd.h>

#include "../guest/gles_egl_types.h"

#ifndef GL_VERTEX_SHADER
#define GL_VERTEX_SHADER       0x8B31
#define GL_FRAGMENT_SHADER     0x8B30
#define GL_COMPILE_STATUS      0x8B81
#define GL_LINK_STATUS         0x8B82
#define GL_TEXTURE_2D          0x0DE1
#define GL_TEXTURE0            0x84C0
#define GL_RGBA8               0x8058
#define GL_COLOR_ATTACHMENT0   0x8CE0
#define GL_COLOR_BUFFER_BIT    0x00004000
#define GL_TRIANGLES           0x0004
#define GL_TRIANGLE_STRIP      0x0005
#define GL_DYNAMIC_DRAW        0x88E8
#define GL_TEXTURE_MIN_FILTER  0x2801
#define GL_TEXTURE_MAG_FILTER  0x2800
#define GL_NEAREST             0x2600
#endif

/* Load via distro libEGL.so.1 + libGLESv2.so.2 (zero direct link to libEGL_uproot.so.0!) */
static EGLDisplay (*p_eglGetDisplay)(EGLNativeDisplayType);
static EGLDisplay (*p_eglGetPlatformDisplay)(EGLenum, void *, const EGLAttrib *);
static EGLBoolean (*p_eglInitialize)(EGLDisplay, EGLint *, EGLint *);
static EGLBoolean (*p_eglTerminate)(EGLDisplay);
static const char *(*p_eglQueryString)(EGLDisplay, EGLint);
static EGLBoolean (*p_eglBindAPI)(EGLenum);
static EGLBoolean (*p_eglChooseConfig)(EGLDisplay, const EGLint *, EGLConfig *, EGLint, EGLint *);
static EGLContext (*p_eglCreateContext)(EGLDisplay, EGLConfig, EGLContext, const EGLint *);
static EGLBoolean (*p_eglDestroyContext)(EGLDisplay, EGLContext);
static EGLSurface (*p_eglCreatePbufferSurface)(EGLDisplay, EGLConfig, const EGLint *);
static EGLSurface (*p_eglCreateWindowSurface)(EGLDisplay, EGLConfig, EGLNativeWindowType, const EGLint *);
static EGLBoolean (*p_eglDestroySurface)(EGLDisplay, EGLSurface);
static EGLBoolean (*p_eglMakeCurrent)(EGLDisplay, EGLSurface, EGLSurface, EGLContext);
static EGLBoolean (*p_eglSwapBuffers)(EGLDisplay, EGLSurface);

static const GLubyte *(*p_glGetString)(GLenum);
static GLenum (*p_glGetError)(void);
static void (*p_glViewport)(GLint, GLint, GLsizei, GLsizei);
static void (*p_glClearColor)(GLfloat, GLfloat, GLfloat, GLfloat);
static void (*p_glClear)(GLbitfield);
static void (*p_glFinish)(void);
static void (*p_glReadPixels)(GLint, GLint, GLsizei, GLsizei, GLenum, GLenum, void *);
static GLuint (*p_glCreateShader)(GLenum);
static void (*p_glShaderSource)(GLuint, GLsizei, const GLchar *const *, const GLint *);
static void (*p_glCompileShader)(GLuint);
static void (*p_glGetShaderiv)(GLuint, GLenum, GLint *);
static GLuint (*p_glCreateProgram)(void);
static void (*p_glAttachShader)(GLuint, GLuint);
static void (*p_glLinkProgram)(GLuint);
static void (*p_glGetProgramiv)(GLuint, GLenum, GLint *);
static void (*p_glUseProgram)(GLuint);
static GLint (*p_glGetAttribLocation)(GLuint, const GLchar *);
static GLint (*p_glGetUniformLocation)(GLuint, const GLchar *);
static void (*p_glUniform4f)(GLint, GLfloat, GLfloat, GLfloat, GLfloat);
static void (*p_glUniform1i)(GLint, GLint);
static void (*p_glGenVertexArrays)(GLsizei, GLuint *);
static void (*p_glBindVertexArray)(GLuint);
static void (*p_glGenBuffers)(GLsizei, GLuint *);
static void (*p_glBindBuffer)(GLenum, GLuint);
static void (*p_glBufferData)(GLenum, GLsizeiptr, const void *, GLenum);
static void *(*p_glMapBufferRange)(GLenum, GLintptr, GLsizeiptr, GLbitfield);
static GLboolean (*p_glUnmapBuffer)(GLenum);
static void (*p_glEnableVertexAttribArray)(GLuint);
static void (*p_glDisableVertexAttribArray)(GLuint);
static void (*p_glVertexAttribPointer)(GLuint, GLint, GLenum, GLboolean, GLsizei, const void *);
static void (*p_glDrawArrays)(GLenum, GLint, GLsizei);
static void (*p_glDrawElements)(GLenum, GLsizei, GLenum, const void *);
static void (*p_glGenTextures)(GLsizei, GLuint *);
static void (*p_glBindTexture)(GLenum, GLuint);
static void (*p_glActiveTexture)(GLenum);
static void (*p_glTexStorage2D)(GLenum, GLsizei, GLenum, GLsizei, GLsizei);
static void (*p_glTexSubImage2D)(GLenum, GLint, GLint, GLint, GLsizei, GLsizei, GLenum, GLenum, const void *);
static void (*p_glTexParameteri)(GLenum, GLenum, GLint);
static void (*p_glGenFramebuffers)(GLsizei, GLuint *);
static void (*p_glBindFramebuffer)(GLenum, GLuint);
static void (*p_glFramebufferTexture2D)(GLenum, GLenum, GLenum, GLuint, GLint);
static GLenum (*p_glCheckFramebufferStatus)(GLenum);
static void (*p_glBlitFramebuffer)(GLint, GLint, GLint, GLint, GLint, GLint, GLint, GLint, GLbitfield, GLenum);

static int load_libs(void) {
    void *legl = dlopen("libEGL.so.1", RTLD_NOW | RTLD_GLOBAL);
    void *lgl  = dlopen("libGLESv2.so.2", RTLD_NOW | RTLD_GLOBAL);
    if (!legl || !lgl) { fprintf(stderr, "dlopen libEGL/libGLESv2 failed: %s\n", dlerror()); return -1; }
#define LE(x) do { *(void **)(&p_##x) = dlsym(legl, #x); if (!p_##x) { fprintf(stderr, "missing %s\n", #x); return -1; } } while (0)
#define LG(x) do { *(void **)(&p_##x) = dlsym(lgl, #x); if (!p_##x) { fprintf(stderr, "missing %s\n", #x); return -1; } } while (0)
    LE(eglGetDisplay); LE(eglGetPlatformDisplay); LE(eglInitialize); LE(eglTerminate);
    LE(eglQueryString); LE(eglBindAPI); LE(eglChooseConfig); LE(eglCreateContext);
    LE(eglDestroyContext); LE(eglCreatePbufferSurface); LE(eglCreateWindowSurface);
    LE(eglDestroySurface); LE(eglMakeCurrent); LE(eglSwapBuffers);
    LG(glGetString); LG(glGetError); LG(glViewport); LG(glClearColor); LG(glClear);
    LG(glFinish); LG(glReadPixels); LG(glCreateShader); LG(glShaderSource);
    LG(glCompileShader); LG(glGetShaderiv); LG(glCreateProgram); LG(glAttachShader);
    LG(glLinkProgram); LG(glGetProgramiv); LG(glUseProgram); LG(glGetAttribLocation);
    LG(glGetUniformLocation); LG(glUniform4f); LG(glUniform1i);
    LG(glGenVertexArrays); LG(glBindVertexArray); LG(glGenBuffers); LG(glBindBuffer);
    LG(glBufferData); LG(glMapBufferRange); LG(glUnmapBuffer);
    LG(glEnableVertexAttribArray); LG(glDisableVertexAttribArray);
    LG(glVertexAttribPointer); LG(glDrawArrays); LG(glDrawElements);
    LG(glGenTextures); LG(glBindTexture); LG(glActiveTexture); LG(glTexStorage2D);
    LG(glTexSubImage2D); LG(glTexParameteri); LG(glGenFramebuffers); LG(glBindFramebuffer);
    LG(glFramebufferTexture2D); LG(glCheckFramebufferStatus); LG(glBlitFramebuffer);
#undef LE
#undef LG
    return 0;
}

static GLuint make_prog(const char *vs_s, const char *fs_s) {
    GLuint vs = p_glCreateShader(GL_VERTEX_SHADER);
    p_glShaderSource(vs, 1, &vs_s, NULL);
    p_glCompileShader(vs);
    GLint ok = 0; p_glGetShaderiv(vs, GL_COMPILE_STATUS, &ok);
    if (!ok) { fprintf(stderr, "VS compile failed\n"); return 0; }
    GLuint fs = p_glCreateShader(GL_FRAGMENT_SHADER);
    p_glShaderSource(fs, 1, &fs_s, NULL);
    p_glCompileShader(fs);
    p_glGetShaderiv(fs, GL_COMPILE_STATUS, &ok);
    if (!ok) { fprintf(stderr, "FS compile failed\n"); return 0; }
    GLuint prog = p_glCreateProgram();
    p_glAttachShader(prog, vs);
    p_glAttachShader(prog, fs);
    p_glLinkProgram(prog);
    p_glGetProgramiv(prog, GL_LINK_STATUS, &ok);
    if (!ok) { fprintf(stderr, "Program link failed\n"); return 0; }
    return prog;
}

typedef struct {
    EGLDisplay dpy;
    EGLConfig  cfg;
    EGLContext share_ctx;
    GLuint     shared_tex;
    int        tid;
    int        ok;
    uint8_t    px[4];
} mt_arg_t;

static void *mt_worker(void *arg) {
    mt_arg_t *a = (mt_arg_t *)arg;
    p_eglBindAPI(EGL_OPENGL_ES_API);
    const EGLint ctx_attr[] = { EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE };
    const EGLint pb_attr[]  = { EGL_WIDTH, 64, EGL_HEIGHT, 64, EGL_NONE };
    EGLContext ctx = p_eglCreateContext(a->dpy, a->cfg, a->share_ctx, ctx_attr);
    EGLSurface pb  = p_eglCreatePbufferSurface(a->dpy, a->cfg, pb_attr);
    if (!ctx || !pb || !p_eglMakeCurrent(a->dpy, pb, pb, ctx)) {
        fprintf(stderr, "MT[%d] MakeCurrent failed\n", a->tid);
        a->ok = 0;
        return NULL;
    }

    /* Sample shared_tex (created on main thread!) if tid==1, else draw distinct solid color */
    GLuint fbo = 0, tex = 0;
    p_glGenFramebuffers(1, &fbo);
    p_glGenTextures(1, &tex);
    p_glBindTexture(GL_TEXTURE_2D, tex);
    p_glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, 64, 64);
    p_glBindFramebuffer(GL_FRAMEBUFFER, fbo);
    p_glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0);
    if (p_glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
        fprintf(stderr, "MT[%d] FBO incomplete\n", a->tid);
        a->ok = 0;
        return NULL;
    }
    p_glViewport(0, 0, 64, 64);
    if (a->tid == 0) {
        for (int iter = 0; iter < 50; iter++) {
            p_glClearColor(0.0f, 0.0f, 1.0f, 1.0f);
            p_glClear(GL_COLOR_BUFFER_BIT);
        }
    } else {
        /* Render a fullscreen quad sampling shared_tex created on the main thread! */
        const char *vs =
            "#version 300 es\n"
            "in vec2 aPos; out vec2 vUv;\n"
            "void main(){ vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }\n";
        const char *fs =
            "#version 300 es\n"
            "precision mediump float; in vec2 vUv; uniform sampler2D uTex; out vec4 oCol;\n"
            "void main(){ oCol = texture(uTex, vUv); }\n";
        GLuint prog = make_prog(vs, fs);
        p_glUseProgram(prog);
        p_glActiveTexture(GL_TEXTURE0);
        p_glBindTexture(GL_TEXTURE_2D, a->shared_tex);
        p_glUniform1i(p_glGetUniformLocation(prog, "uTex"), 0);
        static const float quad[8] = { -1,-1, 1,-1, -1,1, 1,1 };
        GLint loc = p_glGetAttribLocation(prog, "aPos");
        p_glBindBuffer(GL_ARRAY_BUFFER, 0);
        p_glEnableVertexAttribArray((GLuint)loc);
        p_glVertexAttribPointer((GLuint)loc, 2, GL_FLOAT, GL_FALSE, 0, quad);
        for (int iter = 0; iter < 20; iter++) {
            p_glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
        }
    }
    p_glFinish();
    p_glReadPixels(32, 32, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, a->px);
    p_eglMakeCurrent(a->dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    p_eglDestroySurface(a->dpy, pb);
    p_eglDestroyContext(a->dpy, ctx);
    a->ok = 1;
    return NULL;
}

typedef struct {
    void *compositor;
    const void *comp_iface;
    void *(*marshal_flags)(void *, uint32_t, const void *, uint32_t, uint32_t, ...);
} wl_reg_state_t;

static void on_wl_global(void *data, void *reg, uint32_t name, const char *iface, uint32_t ver) {
    wl_reg_state_t *st = (wl_reg_state_t *)data;
    if (strcmp(iface, "wl_compositor") == 0 && !st->compositor) {
        uint32_t v = ver < 4 ? ver : 4;
        st->compositor = st->marshal_flags(reg, 0 /* bind */, st->comp_iface, v, 0, name, iface, v, NULL);
    }
}
static void on_wl_global_remove(void *data, void *reg, uint32_t name) { (void)data; (void)reg; (void)name; }

static int test_wayland_live(void) {
    const char *wld = getenv("WAYLAND_DISPLAY");
    if (!wld || !wld[0]) return 0;
    void *lwl  = dlopen("libwayland-client.so.0", RTLD_NOW);
    void *lwle = dlopen("libwayland-egl.so.1", RTLD_NOW);
    if (!lwl || !lwle) return -1;

    void *(*wl_display_connect)(const char *) = dlsym(lwl, "wl_display_connect");
    void  (*wl_display_disconnect)(void *) = dlsym(lwl, "wl_display_disconnect");
    int   (*wl_display_roundtrip)(void *) = dlsym(lwl, "wl_display_roundtrip");
    void *(*wl_proxy_marshal_flags)(void *, uint32_t, const void *, uint32_t, uint32_t, ...) = dlsym(lwl, "wl_proxy_marshal_flags");
    int   (*wl_proxy_add_listener)(void *, void (**)(void), void *) = dlsym(lwl, "wl_proxy_add_listener");
    void *(*wl_egl_window_create)(void *, int, int) = dlsym(lwle, "wl_egl_window_create");
    void  (*wl_egl_window_resize)(void *, int, int, int, int) = dlsym(lwle, "wl_egl_window_resize");
    void  (*wl_egl_window_destroy)(void *) = dlsym(lwle, "wl_egl_window_destroy");
    const void *wl_registry_iface = dlsym(lwl, "wl_registry_interface");
    const void *wl_compositor_iface = dlsym(lwl, "wl_compositor_interface");
    const void *wl_surface_iface = dlsym(lwl, "wl_surface_interface");

    void *wdisp = wl_display_connect(NULL);
    if (!wdisp) { fprintf(stderr, "WL: wl_display_connect failed\n"); return -1; }
    void *reg = wl_proxy_marshal_flags(wdisp, 1 /* get_registry */, wl_registry_iface, 1, 0, NULL);
    wl_reg_state_t st = { NULL, wl_compositor_iface, wl_proxy_marshal_flags };
    void (*listeners[2])(void) = { (void (*)(void))on_wl_global, (void (*)(void))on_wl_global_remove };
    wl_proxy_add_listener(reg, listeners, &st);
    wl_display_roundtrip(wdisp);
    if (!st.compositor) { fprintf(stderr, "WL: no wl_compositor\n"); wl_display_disconnect(wdisp); return -1; }

    void *wsurf = wl_proxy_marshal_flags(st.compositor, 0 /* create_surface */, wl_surface_iface, 1, 0, NULL);
    void *wegl  = wl_egl_window_create(wsurf, 128, 128);
    if (!wsurf || !wegl) { fprintf(stderr, "WL: surface/window create failed\n"); wl_display_disconnect(wdisp); return -1; }

    EGLDisplay dpy = p_eglGetPlatformDisplay(EGL_PLATFORM_WAYLAND_KHR, wdisp, NULL);
    EGLint maj = 0, min = 0;
    if (!dpy || !p_eglInitialize(dpy, &maj, &min)) { fprintf(stderr, "WL: eglInitialize failed\n"); return -1; }
    p_eglBindAPI(EGL_OPENGL_ES_API);
    const EGLint ca[] = { EGL_SURFACE_TYPE, EGL_WINDOW_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_NONE };
    EGLConfig cfg = NULL; EGLint nc = 0;
    p_eglChooseConfig(dpy, ca, &cfg, 1, &nc);
    const EGLint ctxa[] = { EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE };
    EGLContext ctx = p_eglCreateContext(dpy, cfg, EGL_NO_CONTEXT, ctxa);
    EGLSurface es  = p_eglCreateWindowSurface(dpy, cfg, (EGLNativeWindowType)(uintptr_t)wegl, NULL);
    if (!ctx || !es || !p_eglMakeCurrent(dpy, es, es, ctx)) { fprintf(stderr, "WL: MakeCurrent failed\n"); return -1; }

    p_glViewport(0, 0, 128, 128);
    p_glClearColor(0.25f, 0.5f, 1.0f, 1.0f);
    p_glClear(GL_COLOR_BUFFER_BIT);
    if (!p_eglSwapBuffers(dpy, es)) { fprintf(stderr, "WL: eglSwapBuffers #1 failed\n"); return -1; }
    /* Test dynamic resize on wl_egl_window (128x128 -> 200x150)! */
    wl_egl_window_resize(wegl, 200, 150, 0, 0);
    if (!p_eglSwapBuffers(dpy, es)) { fprintf(stderr, "WL: eglSwapBuffers resize trigger failed\n"); return -1; }
    p_glViewport(0, 0, 200, 150);
    p_glClearColor(1.0f, 0.25f, 0.5f, 1.0f);
    p_glClear(GL_COLOR_BUFFER_BIT);
    p_glFinish();
    uint8_t px[4] = {0};
    /* Sample at (180, 140) — strictly outside original 128x128 to prove FBO resized to 200x150! */
    p_glReadPixels(180, 140, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px);
    if (!p_eglSwapBuffers(dpy, es)) { fprintf(stderr, "WL: eglSwapBuffers #2 after resize failed\n"); return -1; }
    if (px[0] < 240 || px[1] < 55 || px[1] > 72 || px[2] < 120 || px[2] > 135) {
        fprintf(stderr, "WL: unexpected resized pixel [%u,%u,%u,%u]\n", px[0], px[1], px[2], px[3]);
        return -1;
    }
    wl_display_roundtrip(wdisp);
    p_eglMakeCurrent(dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    p_eglDestroySurface(dpy, es);
    p_eglDestroyContext(dpy, ctx);
    p_eglTerminate(dpy);
    wl_egl_window_destroy(wegl);
    wl_display_disconnect(wdisp);
    printf("PASS_WAYLAND_WSI: swap+resize(128x128->200x150) px=[%u,%u,%u,%u]\n", px[0], px[1], px[2], px[3]);
    return 0;
}

int main(void) {
    if (load_libs() != 0) return 1;

    EGLDisplay dpy = p_eglGetDisplay(EGL_DEFAULT_DISPLAY);
    EGLint maj = 0, min = 0;
    if (!dpy || !p_eglInitialize(dpy, &maj, &min)) { fprintf(stderr, "eglInitialize failed\n"); return 1; }
    const char *ev = p_eglQueryString(dpy, EGL_VENDOR);
    if (!ev || strcmp(ev, "uProot-GPU") != 0) {
        fprintf(stderr, "Expected EGL_VENDOR=uProot-GPU, got '%s'\n", ev ? ev : "(null)");
        return 1;
    }
    p_eglBindAPI(EGL_OPENGL_ES_API);
    const EGLint ca[] = {
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_NONE
    };
    EGLConfig cfg = NULL; EGLint nc = 0;
    if (!p_eglChooseConfig(dpy, ca, &cfg, 1, &nc) || nc < 1) { fprintf(stderr, "eglChooseConfig failed\n"); return 1; }
    const EGLint pb_a[] = { EGL_WIDTH, 128, EGL_HEIGHT, 128, EGL_NONE };
    const EGLint ctx_a[] = { EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE };
    EGLSurface pb  = p_eglCreatePbufferSurface(dpy, cfg, pb_a);
    EGLContext ctx = p_eglCreateContext(dpy, cfg, EGL_NO_CONTEXT, ctx_a);
    if (!pb || !ctx || !p_eglMakeCurrent(dpy, pb, pb, ctx)) { fprintf(stderr, "MakeCurrent failed\n"); return 1; }

    const char *gl_ven = (const char *)p_glGetString(GL_VENDOR);
    const char *gl_ren = (const char *)p_glGetString(GL_RENDERER);
    const char *gl_ver = (const char *)p_glGetString(GL_VERSION);
    printf("PASS_IDENTITY: egl=%d.%d vendor=%s gl=%s | %s | %s\n", maj, min, ev, gl_ven, gl_ren, gl_ver);

    /* Test 2: VAO + VBO + glMapBufferRange/glUnmapBuffer */
    const char *vs =
        "#version 300 es\n"
        "in vec2 aPos;\n"
        "void main(){ gl_Position = vec4(aPos, 0.0, 1.0); }\n";
    const char *fs =
        "#version 300 es\n"
        "precision mediump float; uniform vec4 uCol; out vec4 oCol;\n"
        "void main(){ oCol = uCol; }\n";
    GLuint prog = make_prog(vs, fs);
    if (!prog) return 1;
    p_glUseProgram(prog);
    GLint loc_pos = p_glGetAttribLocation(prog, "aPos");
    GLint loc_col = p_glGetUniformLocation(prog, "uCol");

    GLuint vao = 0, vbo = 0;
    p_glGenVertexArrays(1, &vao);
    p_glBindVertexArray(vao);
    p_glGenBuffers(1, &vbo);
    p_glBindBuffer(GL_ARRAY_BUFFER, vbo);
    p_glBufferData(GL_ARRAY_BUFFER, 6 * sizeof(float), NULL, GL_DYNAMIC_DRAW);
    float *mapped = (float *)p_glMapBufferRange(GL_ARRAY_BUFFER, 0, 6 * sizeof(float),
                                                GL_MAP_WRITE_BIT | GL_MAP_INVALIDATE_BUFFER_BIT);
    if (!mapped) { fprintf(stderr, "glMapBufferRange returned NULL\n"); return 1; }
    const float tri[6] = { -1.0f, -1.0f, 3.0f, -1.0f, -1.0f, 3.0f };
    memcpy(mapped, tri, sizeof(tri));
    if (!p_glUnmapBuffer(GL_ARRAY_BUFFER)) { fprintf(stderr, "glUnmapBuffer failed\n"); return 1; }

    p_glViewport(0, 0, 128, 128);
    p_glClearColor(0, 0, 0, 1);
    p_glClear(GL_COLOR_BUFFER_BIT);
    p_glUniform4f(loc_col, 1.0f, 0.0f, 0.5f, 1.0f);
    p_glEnableVertexAttribArray((GLuint)loc_pos);
    p_glVertexAttribPointer((GLuint)loc_pos, 2, GL_FLOAT, GL_FALSE, 0, (const void *)0);
    p_glDrawArrays(GL_TRIANGLES, 0, 3);
    p_glFinish();
    uint8_t px[4] = {0};
    p_glReadPixels(64, 64, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px);
    if (px[0] < 245 || px[1] > 10 || px[2] < 120 || px[2] > 135) {
        fprintf(stderr, "MapBufferRange pixel mismatch [%u,%u,%u,%u]\n", px[0], px[1], px[2], px[3]);
        return 1;
    }
    printf("PASS_MAP_BUFFER_RANGE: px=[%u,%u,%u,%u]\n", px[0], px[1], px[2], px[3]);

    /* Test 3: Client-side vertex arrays (VBO=0) + client-side indices glDrawElements */
    p_glBindVertexArray(0);
    p_glBindBuffer(GL_ARRAY_BUFFER, 0);
    p_glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
    const float cverts[8] = { -1,-1, 1,-1, 1,1, -1,1 };
    const uint16_t cidx[6] = { 0, 1, 2, 0, 2, 3 };
    p_glUniform4f(loc_col, 0.0f, 1.0f, 1.0f, 1.0f);
    p_glEnableVertexAttribArray((GLuint)loc_pos);
    p_glVertexAttribPointer((GLuint)loc_pos, 2, GL_FLOAT, GL_FALSE, 0, cverts);
    p_glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_SHORT, cidx);
    p_glFinish();
    p_glReadPixels(64, 64, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px);
    if (px[0] > 10 || px[1] < 245 || px[2] < 245) {
        fprintf(stderr, "ClientArrays pixel mismatch [%u,%u,%u,%u]\n", px[0], px[1], px[2], px[3]);
        return 1;
    }
    printf("PASS_CLIENT_ARRAYS: px=[%u,%u,%u,%u]\n", px[0], px[1], px[2], px[3]);

    /* Test 4: FBO + glTexStorage2D + glBlitFramebuffer */
    GLuint fbo_src = 0, fbo_dst = 0, tex_src = 0, tex_dst = 0;
    p_glGenFramebuffers(1, &fbo_src);
    p_glGenFramebuffers(1, &fbo_dst);
    p_glGenTextures(1, &tex_src);
    p_glGenTextures(1, &tex_dst);
    p_glBindTexture(GL_TEXTURE_2D, tex_src);
    p_glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, 64, 64);
    p_glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
    p_glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    uint8_t orange[4 * 64 * 64];
    for (int k = 0; k < 64 * 64; k++) { orange[k*4]=255; orange[k*4+1]=128; orange[k*4+2]=0; orange[k*4+3]=255; }
    p_glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 64, 64, GL_RGBA, GL_UNSIGNED_BYTE, orange);

    p_glBindTexture(GL_TEXTURE_2D, tex_dst);
    p_glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, 64, 64);
    p_glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo_src);
    p_glFramebufferTexture2D(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex_src, 0);
    p_glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo_dst);
    p_glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex_dst, 0);
    if (p_glCheckFramebufferStatus(GL_READ_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE ||
        p_glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
        fprintf(stderr, "FBO src/dst incomplete\n");
        return 1;
    }
    p_glBlitFramebuffer(0, 0, 64, 64, 0, 0, 64, 64, GL_COLOR_BUFFER_BIT, GL_NEAREST);
    p_glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo_dst);
    p_glReadPixels(32, 32, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px);
    if (px[0] != 255 || px[1] != 128 || px[2] != 0) {
        fprintf(stderr, "BlitFramebuffer pixel mismatch [%u,%u,%u,%u]\n", px[0], px[1], px[2], px[3]);
        return 1;
    }
    p_glBindFramebuffer(GL_FRAMEBUFFER, 0);
    p_glFinish();
    printf("PASS_FBO_TEXSTORAGE_BLIT: px=[%u,%u,%u,%u]\n", px[0], px[1], px[2], px[3]);

    /* Test 5: Multi-threaded 1:1 shared EGL contexts (worker 1 samples tex_src created by main thread!) */
    mt_arg_t mta[2] = {
        { dpy, cfg, ctx, tex_src, 0, 0, {0} },
        { dpy, cfg, ctx, tex_src, 1, 0, {0} },
    };
    pthread_t th[2];
    pthread_create(&th[0], NULL, mt_worker, &mta[0]);
    pthread_create(&th[1], NULL, mt_worker, &mta[1]);
    pthread_join(th[0], NULL);
    pthread_join(th[1], NULL);
    if (!mta[0].ok || !mta[1].ok ||
        mta[0].px[2] < 245 || mta[0].px[0] > 10 ||
        mta[1].px[0] < 245 || mta[1].px[1] < 120 || mta[1].px[1] > 135 || mta[1].px[2] > 10) {
        fprintf(stderr, "MT shared-context mismatch t0=[%u,%u,%u] t1=[%u,%u,%u]\n",
                mta[0].px[0], mta[0].px[1], mta[0].px[2],
                mta[1].px[0], mta[1].px[1], mta[1].px[2]);
        return 1;
    }
    printf("PASS_MT_SHARED_RINGS: t0=[%u,%u,%u,%u] t1_shared_tex=[%u,%u,%u,%u]\n",
           mta[0].px[0], mta[0].px[1], mta[0].px[2], mta[0].px[3],
           mta[1].px[0], mta[1].px[1], mta[1].px[2], mta[1].px[3]);

    /* Test 6: fork() safety after eglInitialize() */
    pid_t fp = fork();
    if (fp == 0) {
        EGLDisplay cdpy = p_eglGetDisplay(EGL_DEFAULT_DISPLAY);
        EGLint cm = 0, cn = 0;
        if (!cdpy || !p_eglInitialize(cdpy, &cm, &cn)) _exit(2);
        const EGLint cpb_a[] = { EGL_WIDTH, 32, EGL_HEIGHT, 32, EGL_NONE };
        EGLSurface cpb = p_eglCreatePbufferSurface(cdpy, cfg, cpb_a);
        EGLContext cctx = p_eglCreateContext(cdpy, cfg, EGL_NO_CONTEXT, ctx_a);
        if (!cpb || !cctx || !p_eglMakeCurrent(cdpy, cpb, cpb, cctx)) _exit(3);
        p_glClearColor(0.0f, 1.0f, 0.0f, 1.0f);
        p_glClear(GL_COLOR_BUFFER_BIT);
        p_glFinish();
        uint8_t cpx[4] = {0};
        p_glReadPixels(16, 16, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, cpx);
        _exit((cpx[0] == 0 && cpx[1] == 255 && cpx[2] == 0) ? 0 : 4);
    }
    int wst = 0;
    waitpid(fp, &wst, 0);
    if (!WIFEXITED(wst) || WEXITSTATUS(wst) != 0) {
        fprintf(stderr, "fork() child EGL failed: status=0x%x\n", wst);
        return 1;
    }
    /* Verify parent context still works cleanly after child exit! */
    p_glClearColor(1.0f, 1.0f, 0.0f, 1.0f);
    p_glClear(GL_COLOR_BUFFER_BIT);
    p_glFinish();
    p_glReadPixels(64, 64, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px);
    if (px[0] < 245 || px[1] < 245 || px[2] > 10) {
        fprintf(stderr, "Parent ctx corrupted after fork(): [%u,%u,%u,%u]\n", px[0], px[1], px[2], px[3]);
        return 1;
    }
    printf("PASS_FORK_SAFETY: child_ok=1 parent_px=[%u,%u,%u,%u]\n", px[0], px[1], px[2], px[3]);

    p_eglMakeCurrent(dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    p_eglDestroySurface(dpy, pb);
    p_eglDestroyContext(dpy, ctx);
    p_eglTerminate(dpy);

    /* Test 7: Live Wayland wl_egl_window surface + swap + resize (if WAYLAND_DISPLAY set) */
    if (test_wayland_live() != 0) return 1;

    printf("TAHAP2_DEEP_GLES_WSI_PASS\n");
    return 0;
}
