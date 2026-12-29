/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
/*
 * Self-contained clean-room Khronos EGL 1.5 (Apache-2.0), OpenGL ES 3.2 (Apache-2.0/MIT),
 * and libglvnd v0.2 vendor ICD (MIT) ABI type definitions so gpu/guest/ compiles on any
 * Linux distro with zero external libegl-dev/libgles-dev/libglvnd-dev header packages.
 */
#ifndef UPROOT_GLES_EGL_TYPES_H
#define UPROOT_GLES_EGL_TYPES_H

#include <stddef.h>
#include <stdint.h>

/* ---- Khronos GLES 2.0/3.2 basic types ---- */
typedef unsigned int   GLenum;
typedef unsigned char  GLboolean;
typedef unsigned int   GLbitfield;
typedef signed char    GLbyte;
typedef short          GLshort;
typedef int            GLint;
typedef int            GLsizei;
typedef unsigned char  GLubyte;
typedef unsigned short GLushort;
typedef unsigned int   GLuint;
typedef float          GLfloat;
typedef int            GLfixed;
typedef char           GLchar;
typedef intptr_t       GLintptr;
typedef intptr_t       GLsizeiptr;
typedef int64_t        GLint64;
typedef uint64_t       GLuint64;
typedef struct __GLsync *GLsync;
typedef void          *GLeglImageOES;
typedef void (*GLDEBUGPROC)(GLenum, GLenum, GLuint, GLenum, GLsizei, const GLchar *, const void *);

#define GL_FALSE 0
#define GL_TRUE  1
#define GL_NONE  0
#define GL_NO_ERROR 0
#define GL_INVALID_ENUM      0x0500
#define GL_INVALID_VALUE     0x0501
#define GL_INVALID_OPERATION 0x0502
#define GL_OUT_OF_MEMORY     0x0505
#define GL_INVALID_INDEX     0xFFFFFFFFU

#define GL_BYTE              0x1400
#define GL_UNSIGNED_BYTE     0x1401
#define GL_SHORT             0x1402
#define GL_UNSIGNED_SHORT    0x1403
#define GL_INT               0x1404
#define GL_UNSIGNED_INT      0x1405
#define GL_FLOAT             0x1406
#define GL_FIXED             0x140C
#define GL_HALF_FLOAT        0x140B
#define GL_UNSIGNED_SHORT_4_4_4_4         0x8033
#define GL_UNSIGNED_SHORT_5_5_5_1         0x8034
#define GL_UNSIGNED_SHORT_5_6_5           0x8363
#define GL_UNSIGNED_INT_2_10_10_10_REV    0x8368
#define GL_INT_2_10_10_10_REV             0x8D9F
#define GL_UNSIGNED_INT_10F_11F_11F_REV   0x8C3B
#define GL_UNSIGNED_INT_5_9_9_9_REV       0x8C3E
#define GL_UNSIGNED_INT_24_8              0x84FA
#define GL_FLOAT_32_UNSIGNED_INT_24_8_REV 0x8DAD

#define GL_RED               0x1903
#define GL_ALPHA             0x1906
#define GL_RGB               0x1907
#define GL_RGBA              0x1908
#define GL_LUMINANCE         0x1909
#define GL_LUMINANCE_ALPHA   0x190A
#define GL_RG                0x8227
#define GL_RED_INTEGER       0x8D94
#define GL_RG_INTEGER        0x8228
#define GL_RGB_INTEGER       0x8D98
#define GL_RGBA_INTEGER      0x8D99
#define GL_DEPTH_COMPONENT   0x1902
#define GL_DEPTH_STENCIL     0x84F9
#define GL_BGRA_EXT          0x80E1

#define GL_VENDOR            0x1F00
#define GL_RENDERER          0x1F01
#define GL_VERSION           0x1F02
#define GL_EXTENSIONS        0x1F03
#define GL_SHADING_LANGUAGE_VERSION 0x8B8C
#define GL_NUM_EXTENSIONS    0x821D

#define GL_ARRAY_BUFFER               0x8892
#define GL_ELEMENT_ARRAY_BUFFER       0x8893
#define GL_PIXEL_PACK_BUFFER          0x88EB
#define GL_PIXEL_UNPACK_BUFFER        0x88EC
#define GL_UNIFORM_BUFFER             0x8A11
#define GL_TRANSFORM_FEEDBACK_BUFFER  0x8C8E
#define GL_COPY_READ_BUFFER           0x8F36
#define GL_COPY_WRITE_BUFFER          0x8F37
#define GL_SHADER_STORAGE_BUFFER      0x90D2
#define GL_DRAW_INDIRECT_BUFFER       0x8F3F
#define GL_DISPATCH_INDIRECT_BUFFER   0x90EE
#define GL_ATOMIC_COUNTER_BUFFER      0x92C0
#define GL_TEXTURE_BUFFER             0x8C2A

#define GL_UNPACK_ALIGNMENT           0x0CF5
#define GL_UNPACK_ROW_LENGTH          0x0CF2
#define GL_UNPACK_SKIP_ROWS           0x0CF3
#define GL_UNPACK_SKIP_PIXELS         0x0CF4
#define GL_UNPACK_IMAGE_HEIGHT        0x806E
#define GL_UNPACK_SKIP_IMAGES         0x806D
#define GL_PACK_ALIGNMENT             0x0D05
#define GL_PACK_ROW_LENGTH            0x0D02
#define GL_PACK_SKIP_ROWS             0x0D03
#define GL_PACK_SKIP_PIXELS           0x0D04

#define GL_MAP_READ_BIT               0x0001
#define GL_MAP_WRITE_BIT              0x0002
#define GL_MAP_INVALIDATE_RANGE_BIT   0x0004
#define GL_MAP_INVALIDATE_BUFFER_BIT  0x0008
#define GL_MAP_FLUSH_EXPLICIT_BIT     0x0010
#define GL_MAP_UNSYNCHRONIZED_BIT     0x0020
#define GL_BUFFER_SIZE                0x8764
#define GL_VERTEX_ATTRIB_ARRAY_POINTER 0x8645

#define GL_FRAMEBUFFER                0x8D40
#define GL_READ_FRAMEBUFFER           0x8CA8
#define GL_DRAW_FRAMEBUFFER           0x8CA9
#define GL_FRAMEBUFFER_COMPLETE       0x8CD5
#define GL_ALREADY_SIGNALED           0x911A
#define GL_SIGNALED                   0x9119
#define GL_SYNC_STATUS                0x9114

/* ---- Khronos EGL 1.5 basic types & constants ---- */
typedef int32_t  EGLint;
typedef unsigned int EGLBoolean;
typedef unsigned int EGLenum;
typedef intptr_t EGLAttrib;
typedef uint64_t EGLTime;
typedef uint64_t EGLTimeKHR;
typedef void    *EGLDisplay;
typedef void    *EGLConfig;
typedef void    *EGLSurface;
typedef void    *EGLContext;
typedef void    *EGLClientBuffer;
typedef void    *EGLImage;
typedef void    *EGLImageKHR;
typedef void    *EGLSync;
typedef void    *EGLSyncKHR;
typedef void    *EGLDeviceEXT;
typedef void    *EGLNativeDisplayType;
typedef uintptr_t EGLNativeWindowType;
typedef uintptr_t EGLNativePixmapType;
typedef void (*__eglMustCastToProperFunctionPointerType)(void);

#define EGL_FALSE                       0
#define EGL_TRUE                        1
#define EGL_DEFAULT_DISPLAY             ((EGLNativeDisplayType)0)
#define EGL_NO_DISPLAY                  ((EGLDisplay)0)
#define EGL_NO_CONTEXT                  ((EGLContext)0)
#define EGL_NO_SURFACE                  ((EGLSurface)0)
#define EGL_NO_IMAGE                    ((EGLImage)0)
#define EGL_NO_IMAGE_KHR                ((EGLImageKHR)0)
#define EGL_NO_SYNC                     ((EGLSync)0)
#define EGL_NO_SYNC_KHR                 ((EGLSyncKHR)0)
#define EGL_DONT_CARE                   ((EGLint)-1)

#define EGL_SUCCESS                     0x3000
#define EGL_NOT_INITIALIZED             0x3001
#define EGL_BAD_ACCESS                  0x3002
#define EGL_BAD_ALLOC                   0x3003
#define EGL_BAD_ATTRIBUTE               0x3004
#define EGL_BAD_CONFIG                  0x3005
#define EGL_BAD_CONTEXT                 0x3006
#define EGL_BAD_CURRENT_SURFACE         0x3007
#define EGL_BAD_DISPLAY                 0x3008
#define EGL_BAD_MATCH                   0x3009
#define EGL_BAD_NATIVE_PIXMAP           0x300A
#define EGL_BAD_NATIVE_WINDOW           0x300B
#define EGL_BAD_PARAMETER               0x300C
#define EGL_BAD_SURFACE                 0x300D
#define EGL_CONTEXT_LOST                0x300E

#define EGL_BUFFER_SIZE                 0x3020
#define EGL_ALPHA_SIZE                  0x3021
#define EGL_BLUE_SIZE                   0x3022
#define EGL_GREEN_SIZE                  0x3023
#define EGL_RED_SIZE                    0x3024
#define EGL_DEPTH_SIZE                  0x3025
#define EGL_STENCIL_SIZE                0x3026
#define EGL_CONFIG_CAVEAT               0x3027
#define EGL_CONFIG_ID                   0x3028
#define EGL_LEVEL                       0x3029
#define EGL_MAX_PBUFFER_HEIGHT          0x302A
#define EGL_MAX_PBUFFER_PIXELS          0x302B
#define EGL_MAX_PBUFFER_WIDTH           0x302C
#define EGL_NATIVE_RENDERABLE           0x302D
#define EGL_NATIVE_VISUAL_ID            0x302E
#define EGL_NATIVE_VISUAL_TYPE          0x302F
#define EGL_SAMPLES                     0x3031
#define EGL_SAMPLE_BUFFERS              0x3032
#define EGL_SURFACE_TYPE                0x3033
#define EGL_TRANSPARENT_TYPE            0x3034
#define EGL_TRANSPARENT_BLUE_VALUE      0x3035
#define EGL_TRANSPARENT_GREEN_VALUE     0x3036
#define EGL_TRANSPARENT_RED_VALUE       0x3037
#define EGL_NONE                        0x3038
#define EGL_BIND_TO_TEXTURE_RGB         0x3039
#define EGL_BIND_TO_TEXTURE_RGBA        0x303A
#define EGL_MIN_SWAP_INTERVAL           0x303B
#define EGL_MAX_SWAP_INTERVAL           0x303C
#define EGL_LUMINANCE_SIZE              0x303D
#define EGL_ALPHA_MASK_SIZE             0x303E
#define EGL_COLOR_BUFFER_TYPE           0x303F
#define EGL_RENDERABLE_TYPE             0x3040
#define EGL_MATCH_NATIVE_PIXMAP         0x3041
#define EGL_CONFORMANT                  0x3042
#define EGL_SLOW_CONFIG                 0x3050
#define EGL_NON_CONFORMANT_CONFIG       0x3051
#define EGL_TRANSPARENT_RGB             0x3052
#define EGL_RGB_BUFFER                  0x308E
#define EGL_PBUFFER_BIT                 0x0001
#define EGL_PIXMAP_BIT                  0x0002
#define EGL_WINDOW_BIT                  0x0004
#define EGL_OPENGL_ES_BIT               0x0001
#define EGL_OPENGL_ES2_BIT              0x0004
#define EGL_OPENGL_BIT                  0x0008
#define EGL_OPENGL_ES3_BIT              0x0040
#define EGL_OPENGL_ES3_BIT_KHR          0x0040

#define EGL_VENDOR                      0x3053
#define EGL_VERSION                     0x3054
#define EGL_EXTENSIONS                  0x3055
#define EGL_CLIENT_APIS                 0x308D
#define EGL_HEIGHT                      0x3056
#define EGL_WIDTH                       0x3057
#define EGL_LARGEST_PBUFFER             0x3058
#define EGL_DRAW                        0x3059
#define EGL_READ                        0x305A
#define EGL_CORE_NATIVE_ENGINE          0x305B
#define EGL_TEXTURE_FORMAT              0x3080
#define EGL_TEXTURE_TARGET              0x3081
#define EGL_MIPMAP_TEXTURE              0x3082
#define EGL_MIPMAP_LEVEL                0x3083
#define EGL_NO_TEXTURE                  0x305C
#define EGL_TEXTURE_RGB                 0x305D
#define EGL_TEXTURE_RGBA                0x305E
#define EGL_TEXTURE_2D                  0x305F
#define EGL_RENDER_BUFFER               0x3086
#define EGL_BACK_BUFFER                 0x3084
#define EGL_SINGLE_BUFFER               0x3085
#define EGL_SWAP_BEHAVIOR               0x3093
#define EGL_BUFFER_PRESERVED            0x3094
#define EGL_BUFFER_DESTROYED            0x3095
#define EGL_HORIZONTAL_RESOLUTION       0x3090
#define EGL_VERTICAL_RESOLUTION         0x3091
#define EGL_PIXEL_ASPECT_RATIO          0x3092
#define EGL_MULTISAMPLE_RESOLVE         0x3099
#define EGL_MULTISAMPLE_RESOLVE_DEFAULT 0x309A
#define EGL_BUFFER_AGE_EXT              0x313D

#define EGL_CONTEXT_CLIENT_TYPE         0x3097
#define EGL_CONTEXT_CLIENT_VERSION      0x3098
#define EGL_CONTEXT_MAJOR_VERSION       0x3098
#define EGL_CONTEXT_MINOR_VERSION       0x30FB
#define EGL_OPENGL_ES_API               0x30A0
#define EGL_OPENGL_API                  0x30A2

#define EGL_PLATFORM_X11_KHR            0x31D5
#define EGL_PLATFORM_X11_EXT            0x31D5
#define EGL_PLATFORM_XCB_EXT            0x31DC
#define EGL_PLATFORM_WAYLAND_KHR        0x31D8
#define EGL_PLATFORM_WAYLAND_EXT        0x31D8
#define EGL_PLATFORM_SURFACELESS_MESA   0x31DD
#define EGL_PLATFORM_DEVICE_EXT         0x313F
#define EGL_PLATFORM_GBM_KHR            0x31D7

#define EGL_GL_TEXTURE_2D_KHR           0x30B1
#define EGL_GL_TEXTURE_LEVEL_KHR        0x30BC
#define EGL_SYNC_FENCE_KHR              0x30F9
#define EGL_SYNC_CONDITION_KHR          0x30F8
#define EGL_SYNC_STATUS_KHR             0x30F1
#define EGL_SIGNALED_KHR                0x30F2
#define EGL_UNSIGNALED_KHR              0x30F3
#define EGL_SYNC_PRIOR_COMMANDS_COMPLETE_KHR 0x30F0
#define EGL_CONDITION_SATISFIED_KHR     0x30F6
#define EGL_TIMEOUT_EXPIRED_KHR         0x30F5
#define EGL_SYNC_FLUSH_COMMANDS_BIT_KHR 0x0001
#define EGL_FOREVER_KHR                 0xFFFFFFFFFFFFFFFFULL

/* ---- libglvnd EGL Vendor ABI v0.2 (matching glvnd/libeglabi.h) ---- */
typedef struct __EGLvendorInfoRec __EGLvendorInfo;
typedef GLboolean (*DispatchPatchLookupStubOffset)(const char *funcName,
                                                   void **writePtr,
                                                   const void **execPtr);

typedef struct __EGLapiExportsRec {
    void (*threadInit)(void);
    EGLenum (*getCurrentApi)(void);
    __EGLvendorInfo *(*getCurrentVendor)(void);
    EGLContext (*getCurrentContext)(void);
    EGLDisplay (*getCurrentDisplay)(void);
    EGLSurface (*getCurrentSurface)(EGLint readDraw);
    __eglMustCastToProperFunctionPointerType (*fetchDispatchEntry)(__EGLvendorInfo *dynDispatch, int index);
    void (*setEGLError)(EGLint errorCode);
    EGLBoolean (*setLastVendor)(__EGLvendorInfo *vendor);
    __EGLvendorInfo *(*getVendorFromDisplay)(EGLDisplay dpy);
    __EGLvendorInfo *(*getVendorFromDevice)(EGLDeviceEXT dev);
    EGLBoolean (*setVendorForDevice)(EGLDeviceEXT dev, __EGLvendorInfo *vendor);
} __EGLapiExports;

enum {
    __EGL_VENDOR_STRING_PLATFORM_EXTENSIONS = 0,
};

typedef struct __EGLapiImportsRec {
    EGLDisplay (*getPlatformDisplay)(EGLenum platform, void *nativeDisplay,
                                     const EGLAttrib *attrib_list);
    EGLBoolean (*getSupportsAPI)(EGLenum api);
    const char *(*getVendorString)(int name);
    void *(*getProcAddress)(const char *procName);
    void *(*getDispatchAddress)(const char *procName);
    void (*setDispatchIndex)(const char *procName, int index);
    GLboolean (*isPatchSupported)(int type, int stubSize);
    GLboolean (*initiatePatch)(int type, int stubSize,
                               DispatchPatchLookupStubOffset lookupStubOffset);
    void (*releasePatch)(void);
    void (*patchThreadAttach)(void);
    EGLenum (*findNativeDisplayPlatform)(void *native_display);
} __EGLapiImports;

#endif /* UPROOT_GLES_EGL_TYPES_H */
