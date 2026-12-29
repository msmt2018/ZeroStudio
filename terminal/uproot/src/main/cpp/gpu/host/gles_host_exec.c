/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
#define _GNU_SOURCE
#include "uproot_gpud.h"

#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <unistd.h>

#define UGPU_DMA_BUF_IOCTL_SYNC 0x40086200UL

static int g_bgra_ext_state = 0; /* 0=untested, 1=GL_EXT_texture_format_BGRA8888 OK, -1=absent */

/* Core GLES function pointers loaded dynamically from host NDK libGLESv3/v2 */
static struct {
    const GLubyte *(*GetString)(GLenum);
    const GLubyte *(*GetStringi)(GLenum, GLuint);
    GLenum (*GetError)(void);
    void (*GetIntegerv)(GLenum, GLint *);
    void (*GetFloatv)(GLenum, GLfloat *);
    void (*GetBooleanv)(GLenum, GLboolean *);
    void (*GetInteger64v)(GLenum, GLint64 *);
    void (*GetIntegeri_v)(GLenum, GLuint, GLint *);
    void (*GetInteger64i_v)(GLenum, GLuint, GLint64 *);
    void (*GetBooleani_v)(GLenum, GLuint, GLboolean *);
    GLboolean (*IsEnabled)(GLenum);
    void (*Enable)(GLenum);
    void (*Disable)(GLenum);
    void (*Viewport)(GLint, GLint, GLsizei, GLsizei);
    void (*ColorMask)(GLboolean, GLboolean, GLboolean, GLboolean);
    void (*DepthMask)(GLboolean);
    void (*ActiveTexture)(GLenum);
    void (*BindTexture)(GLenum, GLuint);
    void (*TexImage2D)(GLenum, GLint, GLint, GLsizei, GLsizei, GLint, GLenum, GLenum, const void *);
    void (*TexSubImage2D)(GLenum, GLint, GLint, GLint, GLsizei, GLsizei, GLenum, GLenum, const void *);
    void (*TexImage3D)(GLenum, GLint, GLint, GLsizei, GLsizei, GLsizei, GLint, GLenum, GLenum, const void *);
    void (*TexSubImage3D)(GLenum, GLint, GLint, GLint, GLint, GLsizei, GLsizei, GLsizei, GLenum, GLenum, const void *);
    void (*CompressedTexImage2D)(GLenum, GLint, GLenum, GLsizei, GLsizei, GLint, GLsizei, const void *);
    void (*CompressedTexSubImage2D)(GLenum, GLint, GLint, GLint, GLsizei, GLsizei, GLenum, GLsizei, const void *);
    void (*CompressedTexImage3D)(GLenum, GLint, GLenum, GLsizei, GLsizei, GLsizei, GLint, GLsizei, const void *);
    void (*CompressedTexSubImage3D)(GLenum, GLint, GLint, GLint, GLint, GLsizei, GLsizei, GLsizei, GLenum, GLsizei, const void *);
    void (*TexParameteri)(GLenum, GLenum, GLint);
    void (*TexParameterfv)(GLenum, GLenum, const GLfloat *);
    void (*TexParameteriv)(GLenum, GLenum, const GLint *);
    void (*GetTexParameterfv)(GLenum, GLenum, GLfloat *);
    void (*GetTexParameteriv)(GLenum, GLenum, GLint *);
    void (*SamplerParameterfv)(GLuint, GLenum, const GLfloat *);
    void (*SamplerParameteriv)(GLuint, GLenum, const GLint *);
    void (*GetSamplerParameterfv)(GLuint, GLenum, GLfloat *);
    void (*GetSamplerParameteriv)(GLuint, GLenum, GLint *);
    void (*PixelStorei)(GLenum, GLint);
    void (*ReadPixels)(GLint, GLint, GLsizei, GLsizei, GLenum, GLenum, void *);
    void (*Flush)(void);
    void (*Finish)(void);

    void (*GenBuffers)(GLsizei, GLuint *);
    void (*DeleteBuffers)(GLsizei, const GLuint *);
    void (*BindBuffer)(GLenum, GLuint);
    void (*BindBufferBase)(GLenum, GLuint, GLuint);
    void (*BindBufferRange)(GLenum, GLuint, GLuint, GLintptr, GLsizeiptr);
    void (*BufferData)(GLenum, GLsizeiptr, const void *, GLenum);
    void (*BufferSubData)(GLenum, GLintptr, GLsizeiptr, const void *);
    void *(*MapBufferRange)(GLenum, GLintptr, GLsizeiptr, GLbitfield);
    GLboolean (*UnmapBuffer)(GLenum);
    void (*GetBufferParameteriv)(GLenum, GLenum, GLint *);
    void (*GetBufferParameteri64v)(GLenum, GLenum, GLint64 *);

    void (*GenTextures)(GLsizei, GLuint *);
    void (*DeleteTextures)(GLsizei, const GLuint *);
    void (*GenFramebuffers)(GLsizei, GLuint *);
    void (*DeleteFramebuffers)(GLsizei, const GLuint *);
    void (*BindFramebuffer)(GLenum, GLuint);
    void (*FramebufferTexture2D)(GLenum, GLenum, GLenum, GLuint, GLint);
    void (*FramebufferRenderbuffer)(GLenum, GLenum, GLenum, GLuint);
    GLenum (*CheckFramebufferStatus)(GLenum);
    void (*GetFramebufferAttachmentParameteriv)(GLenum, GLenum, GLenum, GLint *);

    void (*GenRenderbuffers)(GLsizei, GLuint *);
    void (*DeleteRenderbuffers)(GLsizei, const GLuint *);
    void (*BindRenderbuffer)(GLenum, GLuint);
    void (*RenderbufferStorage)(GLenum, GLenum, GLsizei, GLsizei);
    void (*GetRenderbufferParameteriv)(GLenum, GLenum, GLint *);

    void (*GenVertexArrays)(GLsizei, GLuint *);
    void (*DeleteVertexArrays)(GLsizei, const GLuint *);
    void (*BindVertexArray)(GLuint);
    void (*GenQueries)(GLsizei, GLuint *);
    void (*DeleteQueries)(GLsizei, const GLuint *);
    void (*GenSamplers)(GLsizei, GLuint *);
    void (*DeleteSamplers)(GLsizei, const GLuint *);
    void (*GenTransformFeedbacks)(GLsizei, GLuint *);
    void (*DeleteTransformFeedbacks)(GLsizei, const GLuint *);
    void (*GenProgramPipelines)(GLsizei, GLuint *);
    void (*DeleteProgramPipelines)(GLsizei, const GLuint *);

    GLuint (*CreateShader)(GLenum);
    void (*ShaderSource)(GLuint, GLsizei, const GLchar *const *, const GLint *);
    void (*CompileShader)(GLuint);
    void (*DeleteShader)(GLuint);
    void (*GetShaderiv)(GLuint, GLenum, GLint *);
    void (*GetShaderInfoLog)(GLuint, GLsizei, GLsizei *, GLchar *);
    void (*GetShaderSource)(GLuint, GLsizei, GLsizei *, GLchar *);
    void (*GetShaderPrecisionFormat)(GLenum, GLenum, GLint *, GLint *);

    GLuint (*CreateProgram)(void);
    void (*AttachShader)(GLuint, GLuint);
    void (*LinkProgram)(GLuint);
    void (*UseProgram)(GLuint);
    void (*DeleteProgram)(GLuint);
    void (*GetProgramiv)(GLuint, GLenum, GLint *);
    void (*GetProgramInfoLog)(GLuint, GLsizei, GLsizei *, GLchar *);
    void (*BindAttribLocation)(GLuint, GLuint, const GLchar *);
    GLint (*GetAttribLocation)(GLuint, const GLchar *);
    GLint (*GetUniformLocation)(GLuint, const GLchar *);
    void (*GetActiveAttrib)(GLuint, GLuint, GLsizei, GLsizei *, GLint *, GLenum *, GLchar *);
    void (*GetActiveUniform)(GLuint, GLuint, GLsizei, GLsizei *, GLint *, GLenum *, GLchar *);
    GLuint (*GetUniformBlockIndex)(GLuint, const GLchar *);
    void (*GetActiveUniformBlockiv)(GLuint, GLuint, GLenum, GLint *);
    void (*GetActiveUniformBlockName)(GLuint, GLuint, GLsizei, GLsizei *, GLchar *);
    void (*GetActiveUniformsiv)(GLuint, GLsizei, const GLuint *, GLenum, GLint *);
    void (*GetUniformIndices)(GLuint, GLsizei, const GLchar *const *, GLuint *);
    GLint (*GetFragDataLocation)(GLuint, const GLchar *);
    void (*TransformFeedbackVaryings)(GLuint, GLsizei, const GLchar *const *, GLenum);
    void (*GetTransformFeedbackVarying)(GLuint, GLuint, GLsizei, GLsizei *, GLsizei *, GLenum *, GLchar *);
    void (*GetProgramBinary)(GLuint, GLsizei, GLsizei *, GLenum *, void *);
    void (*ProgramBinary)(GLuint, GLenum, const void *, GLsizei);

    void (*EnableVertexAttribArray)(GLuint);
    void (*DisableVertexAttribArray)(GLuint);
    void (*VertexAttribDivisor)(GLuint, GLuint);
    void (*VertexAttribPointer)(GLuint, GLint, GLenum, GLboolean, GLsizei, const void *);
    void (*VertexAttribIPointer)(GLuint, GLint, GLenum, GLsizei, const void *);
    void (*VertexAttrib1f)(GLuint, GLfloat);
    void (*VertexAttrib2f)(GLuint, GLfloat, GLfloat);
    void (*VertexAttrib3f)(GLuint, GLfloat, GLfloat, GLfloat);
    void (*VertexAttrib4f)(GLuint, GLfloat, GLfloat, GLfloat, GLfloat);
    void (*VertexAttribI4i)(GLuint, GLint, GLint, GLint, GLint);
    void (*VertexAttribI4ui)(GLuint, GLuint, GLuint, GLuint, GLuint);
    void (*GetVertexAttribfv)(GLuint, GLenum, GLfloat *);
    void (*GetVertexAttribiv)(GLuint, GLenum, GLint *);
    void (*GetVertexAttribIiv)(GLuint, GLenum, GLint *);
    void (*GetVertexAttribIuiv)(GLuint, GLenum, GLuint *);
    void (*GetVertexAttribPointerv)(GLuint, GLenum, void **);
    void (*BlitFramebuffer)(GLint, GLint, GLint, GLint, GLint, GLint, GLint, GLint, GLbitfield, GLenum);

    void (*DrawArrays)(GLenum, GLint, GLsizei);
    void (*DrawArraysInstanced)(GLenum, GLint, GLsizei, GLsizei);
    void (*DrawElements)(GLenum, GLsizei, GLenum, const void *);
    void (*DrawRangeElements)(GLenum, GLuint, GLuint, GLsizei, GLenum, const void *);
    void (*DrawElementsInstanced)(GLenum, GLsizei, GLenum, const void *, GLsizei);
    void (*DrawElementsBaseVertex)(GLenum, GLsizei, GLenum, const void *, GLint);
    void (*DrawRangeElementsBaseVertex)(GLenum, GLuint, GLuint, GLsizei, GLenum, const void *, GLint);
    void (*DrawElementsInstancedBaseVertex)(GLenum, GLsizei, GLenum, const void *, GLsizei, GLint);
    void (*ReadBuffer)(GLenum);
    void (*GetTexLevelParameteriv)(GLenum, GLint, GLenum, GLint *);
    void (*GetTexLevelParameterfv)(GLenum, GLint, GLenum, GLfloat *);

    void (*Uniform1fv)(GLint, GLsizei, const GLfloat *);
    void (*Uniform2fv)(GLint, GLsizei, const GLfloat *);
    void (*Uniform3fv)(GLint, GLsizei, const GLfloat *);
    void (*Uniform4fv)(GLint, GLsizei, const GLfloat *);
    void (*Uniform1iv)(GLint, GLsizei, const GLint *);
    void (*Uniform2iv)(GLint, GLsizei, const GLint *);
    void (*Uniform3iv)(GLint, GLsizei, const GLint *);
    void (*Uniform4iv)(GLint, GLsizei, const GLint *);
    void (*Uniform1uiv)(GLint, GLsizei, const GLuint *);
    void (*Uniform2uiv)(GLint, GLsizei, const GLuint *);
    void (*Uniform3uiv)(GLint, GLsizei, const GLuint *);
    void (*Uniform4uiv)(GLint, GLsizei, const GLuint *);
    void (*Uniform1i)(GLint, GLint);
    void (*UniformMatrix2fv)(GLint, GLsizei, GLboolean, const GLfloat *);
    void (*UniformMatrix3fv)(GLint, GLsizei, GLboolean, const GLfloat *);
    void (*UniformMatrix4fv)(GLint, GLsizei, GLboolean, const GLfloat *);
    void (*UniformMatrix2x3fv)(GLint, GLsizei, GLboolean, const GLfloat *);
    void (*UniformMatrix3x2fv)(GLint, GLsizei, GLboolean, const GLfloat *);
    void (*UniformMatrix2x4fv)(GLint, GLsizei, GLboolean, const GLfloat *);
    void (*UniformMatrix4x2fv)(GLint, GLsizei, GLboolean, const GLfloat *);
    void (*UniformMatrix3x4fv)(GLint, GLsizei, GLboolean, const GLfloat *);
    void (*UniformMatrix4x3fv)(GLint, GLsizei, GLboolean, const GLfloat *);
    void (*ProgramUniform1fv)(GLuint, GLint, GLsizei, const GLfloat *);
    void (*ProgramUniform2fv)(GLuint, GLint, GLsizei, const GLfloat *);
    void (*ProgramUniform3fv)(GLuint, GLint, GLsizei, const GLfloat *);
    void (*ProgramUniform4fv)(GLuint, GLint, GLsizei, const GLfloat *);
    void (*ProgramUniform1iv)(GLuint, GLint, GLsizei, const GLint *);
    void (*ProgramUniform2iv)(GLuint, GLint, GLsizei, const GLint *);
    void (*ProgramUniform3iv)(GLuint, GLint, GLsizei, const GLint *);
    void (*ProgramUniform4iv)(GLuint, GLint, GLsizei, const GLint *);
    void (*ProgramUniform1uiv)(GLuint, GLint, GLsizei, const GLuint *);
    void (*ProgramUniform2uiv)(GLuint, GLint, GLsizei, const GLuint *);
    void (*ProgramUniform3uiv)(GLuint, GLint, GLsizei, const GLuint *);
    void (*ProgramUniform4uiv)(GLuint, GLint, GLsizei, const GLuint *);
    void (*ProgramUniformMatrix2fv)(GLuint, GLint, GLsizei, GLboolean, const GLfloat *);
    void (*ProgramUniformMatrix3fv)(GLuint, GLint, GLsizei, GLboolean, const GLfloat *);
    void (*ProgramUniformMatrix4fv)(GLuint, GLint, GLsizei, GLboolean, const GLfloat *);
    void (*ProgramUniformMatrix2x3fv)(GLuint, GLint, GLsizei, GLboolean, const GLfloat *);
    void (*ProgramUniformMatrix3x2fv)(GLuint, GLint, GLsizei, GLboolean, const GLfloat *);
    void (*ProgramUniformMatrix2x4fv)(GLuint, GLint, GLsizei, GLboolean, const GLfloat *);
    void (*ProgramUniformMatrix4x2fv)(GLuint, GLint, GLsizei, GLboolean, const GLfloat *);
    void (*ProgramUniformMatrix3x4fv)(GLuint, GLint, GLsizei, GLboolean, const GLfloat *);
    void (*ProgramUniformMatrix4x3fv)(GLuint, GLint, GLsizei, GLboolean, const GLfloat *);
    void (*GetUniformfv)(GLuint, GLint, GLfloat *);
    void (*GetUniformiv)(GLuint, GLint, GLint *);
    void (*GetUniformuiv)(GLuint, GLint, GLuint *);

    void (*DrawBuffers)(GLsizei, const GLenum *);
    void (*InvalidateFramebuffer)(GLenum, GLsizei, const GLenum *);
    void (*InvalidateSubFramebuffer)(GLenum, GLsizei, const GLenum *, GLint, GLint, GLsizei, GLsizei);
    void (*DiscardFramebufferEXT)(GLenum, GLsizei, const GLenum *);
    void (*ClearBufferfv)(GLenum, GLint, const GLfloat *);
    void (*ClearBufferiv)(GLenum, GLint, const GLint *);
    void (*ClearBufferuiv)(GLenum, GLint, const GLuint *);

    GLsync (*FenceSync)(GLenum, GLbitfield);
    void (*DeleteSync)(GLsync);
    GLenum (*ClientWaitSync)(GLsync, GLbitfield, GLuint64);
    void (*WaitSync)(GLsync, GLbitfield, GLuint64);
    void (*GetSynciv)(GLsync, GLenum, GLsizei, GLsizei *, GLint *);

    void (*GetQueryiv)(GLenum, GLenum, GLint *);
    void (*GetQueryObjectuiv)(GLuint, GLenum, GLuint *);
    void (*GetInternalformativ)(GLenum, GLenum, GLenum, GLsizei, GLint *);
    void (*GetMultisamplefv)(GLenum, GLuint, GLfloat *);
    void (*GetAttachedShaders)(GLuint, GLsizei, GLsizei *, GLuint *);
    GLboolean (*IsSync)(GLsync);
    void (*GetFramebufferParameteriv)(GLenum, GLenum, GLint *);
    void (*DrawArraysIndirect)(GLenum, const void *);
    void (*DrawElementsIndirect)(GLenum, GLenum, const void *);
    void (*GetProgramInterfaceiv)(GLuint, GLenum, GLenum, GLint *);
    GLuint (*GetProgramResourceIndex)(GLuint, GLenum, const GLchar *);
    GLint (*GetProgramResourceLocation)(GLuint, GLenum, const GLchar *);
    void (*GetProgramResourceName)(GLuint, GLenum, GLuint, GLsizei, GLsizei *, GLchar *);
    void (*GetProgramResourceiv)(GLuint, GLenum, GLuint, GLsizei, const GLenum *, GLsizei, GLsizei *, GLint *);
    void (*TexParameterIiv)(GLenum, GLenum, const GLint *);
    void (*TexParameterIuiv)(GLenum, GLenum, const GLuint *);
    void (*GetTexParameterIiv)(GLenum, GLenum, GLint *);
    void (*GetTexParameterIuiv)(GLenum, GLenum, GLuint *);
    void (*SamplerParameterIiv)(GLuint, GLenum, const GLint *);
    void (*SamplerParameterIuiv)(GLuint, GLenum, const GLuint *);
    void (*GetSamplerParameterIiv)(GLuint, GLenum, GLint *);
    void (*GetSamplerParameterIuiv)(GLuint, GLenum, GLuint *);
    void (*GetProgramPipelineiv)(GLuint, GLenum, GLint *);
    void (*GetProgramPipelineInfoLog)(GLuint, GLsizei, GLsizei *, GLchar *);
    GLuint (*CreateShaderProgramv)(GLenum, GLsizei, const GLchar *const *);
    void (*ShaderBinary)(GLsizei, const GLuint *, GLenum, const void *, GLsizei);
} g_gl;

#include "gles_host_gen.inc"

void ugpu_host_gles_init_procs(void) {
#define L(name) *(void **)(&g_gl.name) = ugpu_host_gl_sym("gl" #name)
    L(GetString); L(GetStringi); L(GetError);
    L(GetIntegerv); L(GetFloatv); L(GetBooleanv); L(GetInteger64v);
    L(GetIntegeri_v); L(GetInteger64i_v); L(GetBooleani_v);
    L(IsEnabled); L(Enable); L(Disable); L(Viewport); L(ColorMask); L(DepthMask);
    L(ActiveTexture); L(BindTexture);
    L(TexImage2D); L(TexSubImage2D); L(TexImage3D); L(TexSubImage3D);
    L(CompressedTexImage2D); L(CompressedTexSubImage2D);
    L(CompressedTexImage3D); L(CompressedTexSubImage3D);
    L(TexParameteri); L(TexParameterfv); L(TexParameteriv);
    L(GetTexParameterfv); L(GetTexParameteriv);
    L(SamplerParameterfv); L(SamplerParameteriv);
    L(GetSamplerParameterfv); L(GetSamplerParameteriv);
    L(PixelStorei); L(ReadPixels); L(Flush); L(Finish);

    L(GenBuffers); L(DeleteBuffers); L(BindBuffer); L(BindBufferBase); L(BindBufferRange);
    L(BufferData); L(BufferSubData); L(MapBufferRange); L(UnmapBuffer);
    L(GetBufferParameteriv); L(GetBufferParameteri64v);

    L(GenTextures); L(DeleteTextures);
    L(GenFramebuffers); L(DeleteFramebuffers); L(BindFramebuffer);
    L(FramebufferTexture2D); L(FramebufferRenderbuffer); L(CheckFramebufferStatus);
    L(GetFramebufferAttachmentParameteriv);

    L(GenRenderbuffers); L(DeleteRenderbuffers); L(BindRenderbuffer);
    L(RenderbufferStorage); L(GetRenderbufferParameteriv);

    L(GenVertexArrays); L(DeleteVertexArrays); L(BindVertexArray);
    L(GenQueries); L(DeleteQueries); L(GenSamplers); L(DeleteSamplers);
    L(GenTransformFeedbacks); L(DeleteTransformFeedbacks);
    L(GenProgramPipelines); L(DeleteProgramPipelines);

    L(CreateShader); L(ShaderSource); L(CompileShader); L(DeleteShader);
    L(GetShaderiv); L(GetShaderInfoLog); L(GetShaderSource); L(GetShaderPrecisionFormat);

    L(CreateProgram); L(AttachShader); L(LinkProgram); L(UseProgram); L(DeleteProgram);
    L(GetProgramiv); L(GetProgramInfoLog);
    L(BindAttribLocation); L(GetAttribLocation); L(GetUniformLocation);
    L(GetActiveAttrib); L(GetActiveUniform);
    L(GetUniformBlockIndex); L(GetActiveUniformBlockiv); L(GetActiveUniformBlockName);
    L(GetActiveUniformsiv); L(GetUniformIndices); L(GetFragDataLocation);
    L(TransformFeedbackVaryings); L(GetTransformFeedbackVarying);
    L(GetProgramBinary); L(ProgramBinary);

    L(EnableVertexAttribArray); L(DisableVertexAttribArray); L(VertexAttribDivisor);
    L(VertexAttribPointer); L(VertexAttribIPointer);
    L(VertexAttrib1f); L(VertexAttrib2f); L(VertexAttrib3f); L(VertexAttrib4f);
    L(VertexAttribI4i); L(VertexAttribI4ui);
    L(GetVertexAttribfv); L(GetVertexAttribiv); L(GetVertexAttribIiv); L(GetVertexAttribIuiv);
    L(GetVertexAttribPointerv); L(BlitFramebuffer);

    L(DrawArrays); L(DrawArraysInstanced);
    L(DrawElements); L(DrawRangeElements); L(DrawElementsInstanced);
    L(DrawElementsBaseVertex); L(DrawRangeElementsBaseVertex); L(DrawElementsInstancedBaseVertex);
    L(ReadBuffer); L(GetTexLevelParameteriv); L(GetTexLevelParameterfv);

    L(Uniform1fv); L(Uniform2fv); L(Uniform3fv); L(Uniform4fv);
    L(Uniform1iv); L(Uniform2iv); L(Uniform3iv); L(Uniform4iv);
    L(Uniform1uiv); L(Uniform2uiv); L(Uniform3uiv); L(Uniform4uiv);
    L(Uniform1i);
    L(UniformMatrix2fv); L(UniformMatrix3fv); L(UniformMatrix4fv);
    L(UniformMatrix2x3fv); L(UniformMatrix3x2fv);
    L(UniformMatrix2x4fv); L(UniformMatrix4x2fv);
    L(UniformMatrix3x4fv); L(UniformMatrix4x3fv);
    L(ProgramUniform1fv); L(ProgramUniform2fv); L(ProgramUniform3fv); L(ProgramUniform4fv);
    L(ProgramUniform1iv); L(ProgramUniform2iv); L(ProgramUniform3iv); L(ProgramUniform4iv);
    L(ProgramUniform1uiv); L(ProgramUniform2uiv); L(ProgramUniform3uiv); L(ProgramUniform4uiv);
    L(ProgramUniformMatrix2fv); L(ProgramUniformMatrix3fv); L(ProgramUniformMatrix4fv);
    L(ProgramUniformMatrix2x3fv); L(ProgramUniformMatrix3x2fv);
    L(ProgramUniformMatrix2x4fv); L(ProgramUniformMatrix4x2fv);
    L(ProgramUniformMatrix3x4fv); L(ProgramUniformMatrix4x3fv);
    L(GetUniformfv); L(GetUniformiv); L(GetUniformuiv);

    L(DrawBuffers); L(InvalidateFramebuffer); L(InvalidateSubFramebuffer);
    L(DiscardFramebufferEXT);
    L(ClearBufferfv); L(ClearBufferiv); L(ClearBufferuiv);

    L(FenceSync); L(DeleteSync); L(ClientWaitSync); L(WaitSync); L(GetSynciv);
    L(GetQueryiv); L(GetQueryObjectuiv); L(GetInternalformativ); L(GetMultisamplefv);
    L(GetAttachedShaders); L(IsSync); L(GetFramebufferParameteriv);
    L(DrawArraysIndirect); L(DrawElementsIndirect);
    L(GetProgramInterfaceiv); L(GetProgramResourceIndex); L(GetProgramResourceLocation);
    L(GetProgramResourceName); L(GetProgramResourceiv);
    L(TexParameterIiv); L(TexParameterIuiv); L(GetTexParameterIiv); L(GetTexParameterIuiv);
    L(SamplerParameterIiv); L(SamplerParameterIuiv); L(GetSamplerParameterIiv); L(GetSamplerParameterIuiv);
    L(GetProgramPipelineiv); L(GetProgramPipelineInfoLog); L(CreateShaderProgramv); L(ShaderBinary);
#undef L
    ugpu_host_load_gen_procs(ugpu_host_gl_sym);
}

static ugpu_host_ctx_t *get_cur_ctx(ugpu_host_thread_t *th) {
    /* cur_ctx is pinned via cur_ctx->in_use++ for the entire time it is bound on th */
    return th ? th->cur_ctx : NULL;
}

/* Verify that a host buffer object is actually bound before interpreting guest offset as a GPU buffer offset */
static int host_has_bound_buffer(ugpu_host_thread_t *th, GLenum binding_pname) {
    if (!th || !th->cur_ctx_id || !g_gl.GetIntegerv) return 0;
    if ((binding_pname == 0x88EDU /* GL_PIXEL_PACK_BUFFER_BINDING */ ||
         binding_pname == 0x88EFU /* GL_PIXEL_UNPACK_BUFFER_BINDING */ ||
         binding_pname == 0x8F43U /* GL_DRAW_INDIRECT_BUFFER_BINDING */) &&
        th->gl_major < 3) {
        return 0;
    }
    GLint bound = 0;
    g_gl.GetIntegerv(binding_pname, &bound);
    return bound != 0;
}

/* Verify that a guest-supplied string buffer contains a NUL terminator within max_len bytes. */
static const char *host_cstr_bounded(const uint8_t *p, size_t max_len) {
    if (!p || max_len == 0) return NULL;
    if (memchr(p, '\0', max_len) == NULL) return NULL;
    return (const char *)p;
}

/* Defense-in-depth validation of DMABUF plane dimensions, stride multiple, and mapped byte span. */
static int host_dmabuf_plane_valid(uint32_t w, uint32_t h, uint32_t bpp, uint32_t pitch, size_t avail) {
    if (w == 0U || h == 0U || w > 8192U || h > 8192U || bpp == 0U) return 0;
    if (pitch == 0U || (pitch % bpp) != 0U) return 0;
    uint64_t row_bytes = (uint64_t)w * (uint64_t)bpp;
    if ((uint64_t)pitch < row_bytes) return 0;
    uint64_t span = (uint64_t)pitch * (uint64_t)(h - 1U) + row_bytes;
    return span <= (uint64_t)avail;
}

static uint64_t host_gl_type_size(GLenum type) {
    switch (type) {
    case GL_BYTE:
    case GL_UNSIGNED_BYTE:  return 1ULL;
    case GL_SHORT:
    case GL_UNSIGNED_SHORT:
    case GL_HALF_FLOAT:
    case 0x8D61 /* GL_HALF_FLOAT_OES */: return 2ULL;
    case GL_INT:
    case GL_UNSIGNED_INT:
    case GL_FLOAT:
    case GL_FIXED:          return 4ULL;
    default:                return 4ULL; /* conservative upper bound for unknown component type */
    }
}

static uint64_t host_gl_pixel_bpp(GLenum format, GLenum type) {
    switch (type) {
    case 0x8032 /* GL_UNSIGNED_BYTE_3_3_2 */:
    case 0x8362 /* GL_UNSIGNED_BYTE_2_3_3_REV */: return 1ULL;
    case GL_UNSIGNED_SHORT_5_6_5:
    case 0x8364 /* GL_UNSIGNED_SHORT_5_6_5_REV */:
    case GL_UNSIGNED_SHORT_4_4_4_4:
    case 0x8365 /* GL_UNSIGNED_SHORT_4_4_4_4_REV */:
    case GL_UNSIGNED_SHORT_5_5_5_1:
    case 0x8366 /* GL_UNSIGNED_SHORT_1_5_5_5_REV */: return 2ULL;
    case 0x8035 /* GL_UNSIGNED_INT_8_8_8_8 */:
    case 0x8367 /* GL_UNSIGNED_INT_8_8_8_8_REV */:
    case 0x8036 /* GL_UNSIGNED_INT_10_10_10_2 */:
    case GL_UNSIGNED_INT_2_10_10_10_REV:
    case GL_INT_2_10_10_10_REV:
    case GL_UNSIGNED_INT_10F_11F_11F_REV:
    case GL_UNSIGNED_INT_5_9_9_9_REV:
    case GL_UNSIGNED_INT_24_8: return 4ULL;
    case GL_FLOAT_32_UNSIGNED_INT_24_8_REV: return 8ULL;
    default: break;
    }
    uint64_t comps = 4ULL;
    switch (format) {
    case GL_RED:
    case GL_RED_INTEGER:
    case GL_ALPHA:
    case GL_LUMINANCE:
    case GL_DEPTH_COMPONENT:
    case 0x1901 /* GL_STENCIL_INDEX */: comps = 1ULL; break;
    case GL_RG:
    case GL_RG_INTEGER:
    case GL_LUMINANCE_ALPHA:
    case GL_DEPTH_STENCIL: comps = 2ULL; break;
    case GL_RGB:
    case GL_RGB_INTEGER:
    case 0x8C40 /* GL_SRGB */:
    case 0x80E0 /* GL_BGR_EXT */: comps = 3ULL; break;
    case GL_RGBA:
    case GL_RGBA_INTEGER:
    case GL_BGRA_EXT:
    case 0x8C42 /* GL_SRGB_ALPHA */:
    case 0x8C43 /* GL_SRGB8_ALPHA8 */: comps = 4ULL; break;
    default: comps = 4ULL; break;
    }
    return comps * host_gl_type_size(type);
}

/* Overflow-safe byte-span computation for GLES pixel pack/unpack transfers.
 * Returns 1 on valid dimensions (writing byte count to *out_bytes), 0 on negative dims or overflow. */
static int host_gl_image_bytes_checked(int32_t width, int32_t height, int32_t depth,
                                       GLenum format, GLenum type,
                                       int32_t align, int32_t row_len,
                                       int32_t skip_rows, int32_t skip_pixels,
                                       int32_t img_height, int32_t skip_images,
                                       uint64_t *out_bytes) {
    *out_bytes = 0ULL;
    if (width < 0 || height < 0 || depth < 0) return 0;
    if (width == 0 || height == 0 || depth == 0) return 1;
    uint64_t bpp = host_gl_pixel_bpp(format, type);
    if (bpp == 0ULL) return 0;
    uint64_t w = (uint64_t)width;
    uint64_t h = (uint64_t)height;
    uint64_t d = (uint64_t)depth;
    uint64_t rpx = (row_len > 0) ? (uint64_t)row_len : w;
    if (rpx > UINT64_MAX / bpp) return 0;
    uint64_t row_b = rpx * bpp;
    uint64_t al = (align == 1 || align == 2 || align == 4 || align == 8) ? (uint64_t)align : 4ULL;
    if (row_b > UINT64_MAX - (al - 1ULL)) return 0;
    uint64_t stride = (row_b + al - 1ULL) & ~(al - 1ULL);
    uint64_t ih = (img_height > 0) ? (uint64_t)img_height : h;
    uint64_t sp = (skip_pixels > 0) ? (uint64_t)skip_pixels : 0ULL;
    uint64_t sr = (skip_rows > 0) ? (uint64_t)skip_rows : 0ULL;
    uint64_t si = (skip_images > 0) ? (uint64_t)skip_images : 0ULL;

    if (sp > UINT64_MAX - w) return 0;
    uint64_t last_px = sp + w;
    if (last_px > UINT64_MAX / bpp) return 0;
    uint64_t last_row = last_px * bpp;

    if (si > UINT64_MAX - (d - 1ULL)) return 0;
    uint64_t total_slices = si + (d - 1ULL);
    if (ih > 0ULL && total_slices > UINT64_MAX / ih) return 0;
    uint64_t slice_rows = total_slices * ih;
    if (slice_rows > UINT64_MAX - sr) return 0;
    uint64_t prefix_rows = slice_rows + sr;
    if (prefix_rows > UINT64_MAX - (h - 1ULL)) return 0;
    uint64_t full_rows = prefix_rows + (h - 1ULL);
    if (stride > 0ULL && full_rows > UINT64_MAX / stride) return 0;
    uint64_t body = full_rows * stride;
    if (body > UINT64_MAX - last_row) return 0;
    *out_bytes = body + last_row;
    return 1;
}

static uint64_t host_gl_unif_vec_bytes(uint32_t kind) {
    switch (kind) {
    case UGPU_UNIF_1FV: case UGPU_UNIF_1IV: case UGPU_UNIF_1UIV: return 4ULL;
    case UGPU_UNIF_2FV: case UGPU_UNIF_2IV: case UGPU_UNIF_2UIV: return 8ULL;
    case UGPU_UNIF_3FV: case UGPU_UNIF_3IV: case UGPU_UNIF_3UIV: return 12ULL;
    case UGPU_UNIF_4FV: case UGPU_UNIF_4IV: case UGPU_UNIF_4UIV: return 16ULL;
    default: return 0ULL;
    }
}

static uint64_t host_gl_unif_mat_bytes(uint32_t kind) {
    switch (kind) {
    case UGPU_UMAT_2FV: return 16ULL;
    case UGPU_UMAT_3FV: return 36ULL;
    case UGPU_UMAT_4FV: return 64ULL;
    case UGPU_UMAT_2X3FV: case UGPU_UMAT_3X2FV: return 24ULL;
    case UGPU_UMAT_2X4FV: case UGPU_UMAT_4X2FV: return 32ULL;
    case UGPU_UMAT_3X4FV: case UGPU_UMAT_4X3FV: return 48ULL;
    default: return 0ULL;
    }
}

void ugpu_host_delete_gl_items(const ugpu_def_gl_t *items, uint32_t cnt) {
    if (!items || cnt == 0) return;
    for (uint32_t i = 0; i < cnt; i++) {
        GLuint id = items[i].id;
        if (!id) continue;
        if (items[i].kind == UGPU_DEF_GL_FBO) {
            if (g_gl.DeleteFramebuffers) g_gl.DeleteFramebuffers(1, &id);
        } else if (items[i].kind == UGPU_DEF_GL_TEX) {
            if (g_gl.DeleteTextures) g_gl.DeleteTextures(1, &id);
        } else if (items[i].kind == UGPU_DEF_GL_RB) {
            if (g_gl.DeleteRenderbuffers) g_gl.DeleteRenderbuffers(1, &id);
        }
    }
}

GLuint ugpu_host_resolve_fbo(ugpu_host_thread_t *th, GLenum target, GLuint guest_fbo) {
    if (guest_fbo != 0) return guest_fbo;
    uint32_t sid = (target == GL_READ_FRAMEBUFFER) ? th->cur_read_surf_id : th->cur_draw_surf_id;
    if (!sid || !th->cur_ctx) return 0;

    ugpu_host_surf_t *s = NULL;
    pthread_mutex_lock(&g_reg_mtx);
    for (int i = 0; i < UGPU_MAX_SURF; i++) {
        if (g_surfs[i].used && !g_surfs[i].destroying && g_surfs[i].id == sid &&
            ugpu_pid_owns(th->peer_pid, g_surfs[i].owner_pid)) {
            s = &g_surfs[i];
            s->refcnt++;
            break;
        }
    }
    pthread_mutex_unlock(&g_reg_mtx);
    if (!s) return 0;

    th->surf_guard = (ugpu_surf_op_guard_t){ th, s, NULL, NULL };
    ugpu_bus_push_cleanup(ugpu_host_surf_op_guard_cleanup_cb, &th->surf_guard);

    GLuint fbo = 0;
    pthread_mutex_lock(s->mtx);
    th->surf_guard.held_mtx = s->mtx;
    if (!s->destroying) {
        ugpu_host_ensure_surf_gl(th, s);
        fbo = s->render_fbo;
    }
    th->surf_guard.held_mtx = NULL;
    pthread_mutex_unlock(s->mtx);

    ugpu_bus_pop_cleanup();
    th->surf_guard = (ugpu_surf_op_guard_t){ NULL, NULL, NULL, NULL };

    pthread_mutex_lock(&g_reg_mtx);
    if (s->destroying) fbo = 0;
    ugpu_host_surf_release_locked(th, s);
    pthread_mutex_unlock(&g_reg_mtx);
    return fbo;
}

void ugpu_host_destroy_surf_gl(ugpu_host_surf_t *s) {
    if (!s || !s->gl_ready) return;
    if (s->render_fbo && g_gl.DeleteFramebuffers) g_gl.DeleteFramebuffers(1, &s->render_fbo);
    if (s->render_color_tex && g_gl.DeleteTextures) g_gl.DeleteTextures(1, &s->render_color_tex);
    if (s->render_ds_rb && g_gl.DeleteRenderbuffers) g_gl.DeleteRenderbuffers(1, &s->render_ds_rb);
    s->render_fbo = 0;
    s->render_color_tex = 0;
    s->render_ds_rb = 0;
    for (uint32_t i = 0; i < s->num_slots; i++) {
        if (s->slots[i].present_fbo && g_gl.DeleteFramebuffers)
            g_gl.DeleteFramebuffers(1, &s->slots[i].present_fbo);
        if (s->slots[i].present_tex && g_gl.DeleteTextures)
            g_gl.DeleteTextures(1, &s->slots[i].present_tex);
        s->slots[i].present_fbo = 0;
        s->slots[i].present_tex = 0;
    }
    s->gl_ready = 0;
    s->owner_ctx_id = 0;
}

int ugpu_host_ensure_surf_gl(ugpu_host_thread_t *th, ugpu_host_surf_t *s) {
    if (!s || !th->cur_ctx_id) return -1;
    if (s->gl_ready && s->owner_ctx_id == th->cur_ctx_id) return 0;

    /* Save minimal GL state */
    GLint prev_fbo = 0, prev_tex = 0, prev_rb = 0, prev_unpack_align = 4;
    if (g_gl.GetIntegerv) {
        g_gl.GetIntegerv(GL_FRAMEBUFFER_BINDING, &prev_fbo);
        g_gl.GetIntegerv(GL_TEXTURE_BINDING_2D, &prev_tex);
        g_gl.GetIntegerv(GL_RENDERBUFFER_BINDING, &prev_rb);
        g_gl.GetIntegerv(GL_UNPACK_ALIGNMENT, &prev_unpack_align);
    }

    if (s->gl_ready) {
        if (s->owner_ctx_id == th->cur_ctx_id) {
            ugpu_host_destroy_surf_gl(s);
        } else {
            /* Objects belonged to another context; defer their deletion onto that owner context */
            ugpu_def_gl_t items[3 + 2 * UGPU_SWAP_SLOTS];
            uint32_t cnt = 0, old_owner = 0;
            ugpu_host_surf_extract_gl(s, items, &cnt, &old_owner);
            if (cnt > 0 && old_owner) {
                pthread_mutex_lock(&g_reg_mtx);
                ugpu_host_defer_gl_locked(old_owner, items, cnt);
                pthread_mutex_unlock(&g_reg_mtx);
            }
        }
    } else {
        s->render_fbo = 0;
        s->render_color_tex = 0;
        s->render_ds_rb = 0;
        for (uint32_t i = 0; i < s->num_slots; i++) {
            s->slots[i].present_fbo = 0;
            s->slots[i].present_tex = 0;
        }
    }

    /* 1. Render FBO (RGBA8 color texture + Depth24/Stencil8 renderbuffer) */
    g_gl.GenTextures(1, &s->render_color_tex);
    g_gl.BindTexture(GL_TEXTURE_2D, s->render_color_tex);
    g_gl.TexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
    g_gl.TexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    g_gl.TexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    g_gl.TexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    g_gl.PixelStorei(GL_UNPACK_ALIGNMENT, 4);
    g_gl.TexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, (GLsizei)s->width, (GLsizei)s->height,
                    0, GL_RGBA, GL_UNSIGNED_BYTE, NULL);

    g_gl.GenFramebuffers(1, &s->render_fbo);
    g_gl.BindFramebuffer(GL_FRAMEBUFFER, s->render_fbo);
    g_gl.FramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, s->render_color_tex, 0);

    if (s->depth_bits > 0 || s->stencil_bits > 0) {
        g_gl.GenRenderbuffers(1, &s->render_ds_rb);
        g_gl.BindRenderbuffer(GL_RENDERBUFFER, s->render_ds_rb);
        if (th->gl_major >= 3 || s->stencil_bits > 0) {
            g_gl.RenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, (GLsizei)s->width, (GLsizei)s->height);
            g_gl.FramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, s->render_ds_rb);
            g_gl.FramebufferRenderbuffer(GL_FRAMEBUFFER, GL_STENCIL_ATTACHMENT, GL_RENDERBUFFER, s->render_ds_rb);
        } else {
            g_gl.RenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT16, (GLsizei)s->width, (GLsizei)s->height);
            g_gl.FramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, s->render_ds_rb);
        }
        if (g_gl.CheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            /* Fallback to GL_DEPTH_COMPONENT16 without stencil on older GPUs */
            g_gl.FramebufferRenderbuffer(GL_FRAMEBUFFER, GL_STENCIL_ATTACHMENT, GL_RENDERBUFFER, 0);
            g_gl.RenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT16, (GLsizei)s->width, (GLsizei)s->height);
            g_gl.FramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, s->render_ds_rb);
        }
    }

    /* 2. Present AHB FBOs (when backed by AHardwareBuffer) */
    if (s->backing_type == UGPU_BACKING_AHB_DMABUF && g_api.glEGLImageTargetTexture2DOES) {
        for (uint32_t i = 0; i < s->num_slots; i++) {
            if (!s->slots[i].egl_img) continue;
            g_gl.GenTextures(1, &s->slots[i].present_tex);
            g_gl.BindTexture(GL_TEXTURE_2D, s->slots[i].present_tex);
            g_gl.TexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            g_gl.TexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            g_api.glEGLImageTargetTexture2DOES(GL_TEXTURE_2D, s->slots[i].egl_img);
            g_gl.GenFramebuffers(1, &s->slots[i].present_fbo);
            g_gl.BindFramebuffer(GL_FRAMEBUFFER, s->slots[i].present_fbo);
            g_gl.FramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D,
                                      s->slots[i].present_tex, 0);
        }
    }

    s->owner_ctx_id = th->cur_ctx_id;
    s->gl_ready = 1;

    /* Restore state */
    g_gl.PixelStorei(GL_UNPACK_ALIGNMENT, prev_unpack_align);
    g_gl.BindRenderbuffer(GL_RENDERBUFFER, (GLuint)prev_rb);
    g_gl.BindTexture(GL_TEXTURE_2D, (GLuint)prev_tex);
    g_gl.BindFramebuffer(GL_FRAMEBUFFER, (GLuint)prev_fbo);
    return 0;
}

static int ensure_present_shader(ugpu_host_ctx_t *ctx) {
    if (ctx->present_prog) return 0;
    /* GLSL ES 1.00 works seamlessly in BOTH OpenGL ES 2.0 and OpenGL ES 3.x contexts! */
    static const char *vs_src =
        "#version 100\n"
        "attribute vec2 aPos;\n"
        "varying vec2 vUv;\n"
        "uniform int uFlipY;\n"
        "void main() {\n"
        "  vec2 uv = aPos * 0.5 + 0.5;\n"
        "  if (uFlipY != 0) uv.y = 1.0 - uv.y;\n"
        "  vUv = uv;\n"
        "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
        "}\n";
    static const char *fs_src =
        "#version 100\n"
        "precision mediump float;\n"
        "varying vec2 vUv;\n"
        "uniform sampler2D uTex;\n"
        "uniform int uSwizzleRB;\n"
        "void main() {\n"
        "  vec4 c = texture2D(uTex, vUv);\n"
        "  if (uSwizzleRB != 0) c = c.bgra;\n"
        "  gl_FragColor = c;\n"
        "}\n";

    GLuint vs = g_gl.CreateShader(GL_VERTEX_SHADER);
    g_gl.ShaderSource(vs, 1, &vs_src, NULL);
    g_gl.CompileShader(vs);
    GLint ok = 0;
    g_gl.GetShaderiv(vs, GL_COMPILE_STATUS, &ok);
    if (!ok) { g_gl.DeleteShader(vs); return -1; }

    GLuint fs = g_gl.CreateShader(GL_FRAGMENT_SHADER);
    g_gl.ShaderSource(fs, 1, &fs_src, NULL);
    g_gl.CompileShader(fs);
    ok = 0;
    g_gl.GetShaderiv(fs, GL_COMPILE_STATUS, &ok);
    if (!ok) { g_gl.DeleteShader(vs); g_gl.DeleteShader(fs); return -1; }

    GLuint prog = g_gl.CreateProgram();
    g_gl.AttachShader(prog, vs);
    g_gl.AttachShader(prog, fs);
    g_gl.BindAttribLocation(prog, 0, "aPos");
    g_gl.LinkProgram(prog);
    g_gl.DeleteShader(vs);
    g_gl.DeleteShader(fs);
    ok = 0;
    g_gl.GetProgramiv(prog, GL_LINK_STATUS, &ok);
    if (!ok) { g_gl.DeleteProgram(prog); return -1; }

    ctx->present_prog = prog;
    ctx->u_tex_loc = g_gl.GetUniformLocation(prog, "uTex");
    ctx->u_flip_y_loc = g_gl.GetUniformLocation(prog, "uFlipY");
    ctx->u_swizzle_loc = g_gl.GetUniformLocation(prog, "uSwizzleRB");

    /* Create fullscreen triangle VBO (and VAO on ES3) */
    static const GLfloat tri[6] = { -1.0f, -1.0f, 3.0f, -1.0f, -1.0f, 3.0f };
    GLint prev_vbo = 0, prev_vao = 0;
    g_gl.GetIntegerv(GL_ARRAY_BUFFER_BINDING, &prev_vbo);
    if (ctx->client_major >= 3 && g_gl.GenVertexArrays && g_gl.BindVertexArray) {
        g_gl.GetIntegerv(GL_VERTEX_ARRAY_BINDING, &prev_vao);
        g_gl.GenVertexArrays(1, &ctx->present_vao);
        g_gl.BindVertexArray(ctx->present_vao);
    }
    g_gl.GenBuffers(1, &ctx->present_vbo);
    g_gl.BindBuffer(GL_ARRAY_BUFFER, ctx->present_vbo);
    g_gl.BufferData(GL_ARRAY_BUFFER, sizeof(tri), tri, GL_STATIC_DRAW);
    if (ctx->present_vao) {
        g_gl.EnableVertexAttribArray(0);
        g_gl.VertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, (const void *)0);
        g_gl.BindVertexArray((GLuint)prev_vao);
    }
    g_gl.BindBuffer(GL_ARRAY_BUFFER, (GLuint)prev_vbo);
    return 0;
}

/* Discard depth/stencil on the render FBO right before closing its TBDR renderpass
 * for present/readback. Per EGL 1.4 §3.9.1, depth/stencil are always undefined after
 * eglSwapBuffers (even with EGL_BUFFER_PRESERVED), while color stays 100% preserved!
 * Eliminates up to 8.3 MB/frame of depth+stencil DRAM writeback at 1080p on TBDR GPUs. */
static void discard_surf_depth_stencil(ugpu_host_ctx_t *ctx, ugpu_host_surf_t *s, GLenum bound_target) {
    if (!ctx || !s || s->render_ds_rb == 0) return;
    static const GLenum disc[2] = { GL_DEPTH_ATTACHMENT, GL_STENCIL_ATTACHMENT };
    if (ctx->client_major >= 3) {
        if (g_gl.InvalidateFramebuffer) {
            g_gl.InvalidateFramebuffer(bound_target, 2, disc);
        }
        return;
    }
    if (ctx->discard_ext_state == 0) {
        int ok = 0;
        if (g_gl.DiscardFramebufferEXT && g_gl.GetString) {
            const char *exts = (const char *)g_gl.GetString(GL_EXTENSIONS);
            if (exts && strstr(exts, "GL_EXT_discard_framebuffer") != NULL) ok = 1;
        }
        ctx->discard_ext_state = ok ? 1 : -1;
    }
    if (ctx->discard_ext_state == 1 && g_gl.DiscardFramebufferEXT) {
        g_gl.DiscardFramebufferEXT(bound_target, 2, disc);
    }
}

int ugpu_host_present_surf(ugpu_host_thread_t *th, ugpu_host_ctx_t *ctx,
                           ugpu_host_surf_t *s,
                           int flip_y, int want_fence, int *out_fence_fd) {
    if (out_fence_fd) *out_fence_fd = -1;
    if (!ctx) ctx = get_cur_ctx(th);
    if (!ctx || !s || !s->gl_ready) return -1;

    ugpu_swap_slot_t *slot = &s->slots[s->cur_slot];

    if (s->backing_type == UGPU_BACKING_MEMFD) {
        if (!slot->memfd_map || slot->memfd_map == MAP_FAILED) return -1;
        /* Universal MEMFD fallback: glReadPixels + Y-flip + RGBA->BGRA into shared memfd */
        GLint prev_read_fbo = 0, prev_pack_align = 4;
        GLint prev_pbo = 0, prev_row_len = 0, prev_skip_rows = 0, prev_skip_px = 0;
        g_gl.GetIntegerv(ctx->client_major >= 3 ? GL_READ_FRAMEBUFFER_BINDING : GL_FRAMEBUFFER_BINDING,
                         &prev_read_fbo);
        g_gl.GetIntegerv(GL_PACK_ALIGNMENT, &prev_pack_align);
        if (ctx->client_major >= 3) {
            g_gl.GetIntegerv(0x88ED /* GL_PIXEL_PACK_BUFFER_BINDING */, &prev_pbo);
            g_gl.GetIntegerv(0x0D02 /* GL_PACK_ROW_LENGTH */, &prev_row_len);
            g_gl.GetIntegerv(0x0D03 /* GL_PACK_SKIP_ROWS */, &prev_skip_rows);
            g_gl.GetIntegerv(0x0D04 /* GL_PACK_SKIP_PIXELS */, &prev_skip_px);
            if (prev_pbo) g_gl.BindBuffer(0x88EB /* GL_PIXEL_PACK_BUFFER */, 0);
            if (prev_row_len) g_gl.PixelStorei(0x0D02, 0);
            if (prev_skip_rows) g_gl.PixelStorei(0x0D03, 0);
            if (prev_skip_px) g_gl.PixelStorei(0x0D04, 0);
        }

        g_gl.BindFramebuffer(ctx->client_major >= 3 ? GL_READ_FRAMEBUFFER : GL_FRAMEBUFFER, s->render_fbo);
        discard_surf_depth_stencil(ctx, s, ctx->client_major >= 3 ? GL_READ_FRAMEBUFFER : GL_FRAMEBUFFER);
        g_gl.PixelStorei(GL_PACK_ALIGNMENT, 4);
        size_t row_bytes = (size_t)s->width * 4U;
        size_t need_bytes = row_bytes * (size_t)s->height;
        if (s->memfd_read_tmp_cap < need_bytes) {
            uint8_t *nb = (uint8_t *)realloc(s->memfd_read_tmp, need_bytes);
            if (!nb) {
                if (ctx->client_major >= 3) {
                    if (prev_skip_px) g_gl.PixelStorei(0x0D04, prev_skip_px);
                    if (prev_skip_rows) g_gl.PixelStorei(0x0D03, prev_skip_rows);
                    if (prev_row_len) g_gl.PixelStorei(0x0D02, prev_row_len);
                    if (prev_pbo) g_gl.BindBuffer(0x88EB, (GLuint)prev_pbo);
                }
                g_gl.PixelStorei(GL_PACK_ALIGNMENT, prev_pack_align);
                g_gl.BindFramebuffer(ctx->client_major >= 3 ? GL_READ_FRAMEBUFFER : GL_FRAMEBUFFER, (GLuint)prev_read_fbo);
                return -1;
            }
            s->memfd_read_tmp = nb;
            s->memfd_read_tmp_cap = need_bytes;
        }
        uint8_t *tmp = s->memfd_read_tmp;
        g_gl.ReadPixels(0, 0, (GLsizei)s->width, (GLsizei)s->height, GL_RGBA, GL_UNSIGNED_BYTE, tmp);
        uint8_t *dst = (uint8_t *)slot->memfd_map;
        for (uint32_t y = 0; y < s->height; y++) {
            uint32_t sy = flip_y ? (s->height - 1U - y) : y;
            const uint32_t *sr = (const uint32_t *)(tmp + (size_t)sy * row_bytes);
            uint32_t *dr = (uint32_t *)(dst + (size_t)y * (size_t)slot->stride * 4U);
            for (uint32_t x = 0; x < s->width; x++) {
                uint32_t p = sr[x];
                dr[x] = (p & 0xFF00FF00U) | ((p & 0x000000FFU) << 16) | ((p & 0x00FF0000U) >> 16);
            }
        }
        if (ctx->client_major >= 3) {
            if (prev_skip_px) g_gl.PixelStorei(0x0D04, prev_skip_px);
            if (prev_skip_rows) g_gl.PixelStorei(0x0D03, prev_skip_rows);
            if (prev_row_len) g_gl.PixelStorei(0x0D02, prev_row_len);
            if (prev_pbo) g_gl.BindBuffer(0x88EB, (GLuint)prev_pbo);
        }
        g_gl.PixelStorei(GL_PACK_ALIGNMENT, prev_pack_align);
        g_gl.BindFramebuffer(ctx->client_major >= 3 ? GL_READ_FRAMEBUFFER : GL_FRAMEBUFFER, (GLuint)prev_read_fbo);
        return 0;
    }

    /* Ultra-fast hardware glBlitFramebuffer Y-flip path (ES 3.0+ & native BGRA AHB):
     * Saves only 3 GL states (read/draw FBO + scissor) instead of 18+ queries + shader/VAO switch!
     * Runtime-probed once on first clean frame; falls back to fullscreen shader if any driver rejects it. */
    int blit_state = atomic_load_explicit(&g_api.blit_present_state, memory_order_relaxed);
    if (ctx->client_major >= 3 && (g_api.caps & UGPU_CAP_AHB_BGRA) &&
        g_gl.BlitFramebuffer && blit_state >= 0) {
        int can_use_blit = (blit_state == 1);
        int probing = 0;
        if (!can_use_blit && g_gl.GetError) {
            /* Only probe when guest has no pending GL error so we never mask guest errors */
            GLenum pre_err = g_gl.GetError();
            if (pre_err == GL_NO_ERROR) {
                can_use_blit = 1;
                probing = 1;
            }
        }
        if (can_use_blit) {
            GLint prev_draw_fbo = 0, prev_read_fbo = 0;
            GLboolean prev_scissor = g_gl.IsEnabled(GL_SCISSOR_TEST);
            g_gl.GetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING, &prev_draw_fbo);
            g_gl.GetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &prev_read_fbo);
            if (prev_scissor) g_gl.Disable(GL_SCISSOR_TEST);

            g_gl.BindFramebuffer(GL_READ_FRAMEBUFFER, s->render_fbo);
            if (!probing) discard_surf_depth_stencil(ctx, s, GL_READ_FRAMEBUFFER);
            g_gl.BindFramebuffer(GL_DRAW_FRAMEBUFFER, slot->present_fbo);
            g_gl.BlitFramebuffer(0, 0, (GLint)s->width, (GLint)s->height,
                                 0, flip_y ? (GLint)s->height : 0,
                                 (GLint)s->width, flip_y ? 0 : (GLint)s->height,
                                 GL_COLOR_BUFFER_BIT, GL_NEAREST);

            int blit_ok = 1;
            if (probing) {
                GLenum post_err = g_gl.GetError();
                if (post_err == GL_NO_ERROR) {
                    atomic_store_explicit(&g_api.blit_present_state, 1, memory_order_relaxed);
                } else {
                    atomic_store_explicit(&g_api.blit_present_state, -1, memory_order_relaxed);
                    blit_ok = 0;
                }
            }

            if (blit_ok) {
                int ffd = -1;
                if (want_fence && (g_api.caps & UGPU_CAP_NATIVE_FENCE) &&
                    g_api.eglCreateSyncKHR && g_api.eglDupNativeFenceFDANDROID && g_api.eglDestroySyncKHR) {
                    EGLSyncKHR sync = g_api.eglCreateSyncKHR(g_api.dpy, EGL_SYNC_NATIVE_FENCE_ANDROID, NULL);
                    g_gl.Flush();
                    if (sync != EGL_NO_SYNC_KHR) {
                        ffd = g_api.eglDupNativeFenceFDANDROID(g_api.dpy, sync);
                        g_api.eglDestroySyncKHR(g_api.dpy, sync);
                    }
                }
                if (ffd < 0) {
                    g_gl.Finish();
                }
                if (out_fence_fd) *out_fence_fd = ffd;

                g_gl.BindFramebuffer(GL_DRAW_FRAMEBUFFER, (GLuint)prev_draw_fbo);
                g_gl.BindFramebuffer(GL_READ_FRAMEBUFFER, (GLuint)prev_read_fbo);
                if (prev_scissor) g_gl.Enable(GL_SCISSOR_TEST);
                return 0;
            }
            /* Probe failed: restore FBO/scissor and fall through cleanly to shader pass */
            g_gl.BindFramebuffer(GL_DRAW_FRAMEBUFFER, (GLuint)prev_draw_fbo);
            g_gl.BindFramebuffer(GL_READ_FRAMEBUFFER, (GLuint)prev_read_fbo);
            if (prev_scissor) g_gl.Enable(GL_SCISSOR_TEST);
        }
    }

    /* Fast GPU shader path: 1 fullscreen triangle blit from render_color_tex -> AHB present_fbo (Y-flip + auto RB swizzle!) */
    if (ensure_present_shader(ctx) != 0) return -1;

    /* Snapshot exact host GLES state */
    GLint prev_prog = 0, prev_draw_fbo = 0, prev_read_fbo = 0;
    GLint prev_active_tex = GL_TEXTURE0, prev_tex0 = 0, prev_sampler0 = 0, prev_vbo = 0, prev_vao = 0;
    GLint prev_vp[4] = {0};
    GLboolean prev_scissor = g_gl.IsEnabled(GL_SCISSOR_TEST);
    GLboolean prev_blend = g_gl.IsEnabled(GL_BLEND);
    GLboolean prev_depth = g_gl.IsEnabled(GL_DEPTH_TEST);
    GLboolean prev_cull = g_gl.IsEnabled(GL_CULL_FACE);
    GLboolean prev_stencil = g_gl.IsEnabled(GL_STENCIL_TEST);
    GLboolean prev_samp_atc = g_gl.IsEnabled(0x809E /* GL_SAMPLE_ALPHA_TO_COVERAGE */);
    GLboolean prev_samp_cov = g_gl.IsEnabled(0x80A0 /* GL_SAMPLE_COVERAGE */);
    GLboolean prev_rast_discard = (ctx->client_major >= 3) ? g_gl.IsEnabled(0x8C89 /* GL_RASTERIZER_DISCARD */) : GL_FALSE;
    GLboolean prev_cmask[4] = { GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE };

    g_gl.GetIntegerv(GL_CURRENT_PROGRAM, &prev_prog);
    if (ctx->client_major >= 3) {
        g_gl.GetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING, &prev_draw_fbo);
        g_gl.GetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &prev_read_fbo);
        g_gl.GetIntegerv(GL_VERTEX_ARRAY_BINDING, &prev_vao);
    } else {
        g_gl.GetIntegerv(GL_FRAMEBUFFER_BINDING, &prev_draw_fbo);
        prev_read_fbo = prev_draw_fbo;
    }
    g_gl.GetIntegerv(GL_ACTIVE_TEXTURE, &prev_active_tex);
    g_gl.ActiveTexture(GL_TEXTURE0);
    g_gl.GetIntegerv(GL_TEXTURE_BINDING_2D, &prev_tex0);
    if (ctx->client_major >= 3 && g_host_gen.p_glBindSampler) {
        g_gl.GetIntegerv(0x8919 /* GL_SAMPLER_BINDING */, &prev_sampler0);
    }
    g_gl.GetIntegerv(GL_ARRAY_BUFFER_BINDING, &prev_vbo);
    g_gl.GetIntegerv(GL_VIEWPORT, prev_vp);
    g_gl.GetBooleanv(GL_COLOR_WRITEMASK, prev_cmask);

    /* Save ES2 attrib 0 state when no VAO */
    GLint prev_a0_en = 0, prev_a0_sz = 4, prev_a0_ty = GL_FLOAT, prev_a0_norm = 0, prev_a0_str = 0, prev_a0_vbo = 0;
    void *prev_a0_ptr = NULL;
    if (!ctx->present_vao) {
        g_gl.GetVertexAttribiv(0, GL_VERTEX_ATTRIB_ARRAY_ENABLED, &prev_a0_en);
        g_gl.GetVertexAttribiv(0, GL_VERTEX_ATTRIB_ARRAY_SIZE, &prev_a0_sz);
        g_gl.GetVertexAttribiv(0, GL_VERTEX_ATTRIB_ARRAY_TYPE, &prev_a0_ty);
        g_gl.GetVertexAttribiv(0, GL_VERTEX_ATTRIB_ARRAY_NORMALIZED, &prev_a0_norm);
        g_gl.GetVertexAttribiv(0, GL_VERTEX_ATTRIB_ARRAY_STRIDE, &prev_a0_str);
        g_gl.GetVertexAttribiv(0, GL_VERTEX_ATTRIB_ARRAY_BUFFER_BINDING, &prev_a0_vbo);
        if (g_gl.GetVertexAttribPointerv) g_gl.GetVertexAttribPointerv(0, GL_VERTEX_ATTRIB_ARRAY_POINTER, &prev_a0_ptr);
    }

    /* Discard render_fbo depth/stencil BEFORE switching to present_fbo (saves TBDR DRAM writeback!) */
    if (s->render_ds_rb != 0) {
        GLenum dt = (ctx->client_major >= 3) ? GL_READ_FRAMEBUFFER : GL_FRAMEBUFFER;
        g_gl.BindFramebuffer(dt, s->render_fbo);
        discard_surf_depth_stencil(ctx, s, dt);
    }

    /* Execute GPU present pass */
    g_gl.BindFramebuffer(GL_FRAMEBUFFER, slot->present_fbo);
    g_gl.Viewport(0, 0, (GLsizei)s->width, (GLsizei)s->height);
    if (prev_scissor) g_gl.Disable(GL_SCISSOR_TEST);
    if (prev_blend) g_gl.Disable(GL_BLEND);
    if (prev_depth) g_gl.Disable(GL_DEPTH_TEST);
    if (prev_cull) g_gl.Disable(GL_CULL_FACE);
    if (prev_stencil) g_gl.Disable(GL_STENCIL_TEST);
    if (prev_samp_atc) g_gl.Disable(0x809E /* GL_SAMPLE_ALPHA_TO_COVERAGE */);
    if (prev_samp_cov) g_gl.Disable(0x80A0 /* GL_SAMPLE_COVERAGE */);
    if (prev_rast_discard) g_gl.Disable(0x8C89 /* GL_RASTERIZER_DISCARD */);
    if (prev_sampler0 && g_host_gen.p_glBindSampler) g_host_gen.p_glBindSampler(0, 0);
    g_gl.ColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);

    g_gl.UseProgram(ctx->present_prog);
    g_gl.BindTexture(GL_TEXTURE_2D, s->render_color_tex);
    g_gl.Uniform1i(ctx->u_tex_loc, 0);
    g_gl.Uniform1i(ctx->u_flip_y_loc, flip_y ? 1 : 0);
    /* If AHB is HAL_BGRA_8888 (UGPU_CAP_AHB_BGRA), hardware writes BGRA directly (swizzle=0).
     * If AHB fell back to RGBA8, shader swaps R<->B so X11/Wayland STILL gets zero-swizzle BGRA! */
    g_gl.Uniform1i(ctx->u_swizzle_loc, (g_api.caps & UGPU_CAP_AHB_BGRA) ? 0 : 1);

    if (ctx->present_vao && g_gl.BindVertexArray) {
        g_gl.BindVertexArray(ctx->present_vao);
    } else {
        g_gl.BindBuffer(GL_ARRAY_BUFFER, ctx->present_vbo);
        g_gl.EnableVertexAttribArray(0);
        g_gl.VertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, (const void *)0);
    }
    g_gl.DrawArrays(GL_TRIANGLES, 0, 3);

    /* Export native async GPU sync_file fence (zero glFinish stall!) or fallback to glFinish */
    int ffd = -1;
    if (want_fence && (g_api.caps & UGPU_CAP_NATIVE_FENCE) &&
        g_api.eglCreateSyncKHR && g_api.eglDupNativeFenceFDANDROID && g_api.eglDestroySyncKHR) {
        EGLSyncKHR sync = g_api.eglCreateSyncKHR(g_api.dpy, EGL_SYNC_NATIVE_FENCE_ANDROID, NULL);
        g_gl.Flush();
        if (sync != EGL_NO_SYNC_KHR) {
            ffd = g_api.eglDupNativeFenceFDANDROID(g_api.dpy, sync);
            g_api.eglDestroySyncKHR(g_api.dpy, sync);
        }
    }
    if (ffd < 0) {
        g_gl.Finish();
    }
    if (out_fence_fd) *out_fence_fd = ffd;

    /* Restore exact guest GL state */
    if (ctx->present_vao && g_gl.BindVertexArray) {
        g_gl.BindVertexArray((GLuint)prev_vao);
    } else {
        g_gl.BindBuffer(GL_ARRAY_BUFFER, (GLuint)prev_a0_vbo);
        if (prev_a0_vbo != 0) {
            g_gl.VertexAttribPointer(0, prev_a0_sz, (GLenum)prev_a0_ty, (GLboolean)prev_a0_norm, prev_a0_str, prev_a0_ptr);
        }
        if (!prev_a0_en) g_gl.DisableVertexAttribArray(0);
    }
    g_gl.BindBuffer(GL_ARRAY_BUFFER, (GLuint)prev_vbo);
    if (prev_sampler0 && g_host_gen.p_glBindSampler) g_host_gen.p_glBindSampler(0, (GLuint)prev_sampler0);
    g_gl.BindTexture(GL_TEXTURE_2D, (GLuint)prev_tex0);
    g_gl.ActiveTexture((GLenum)prev_active_tex);
    g_gl.UseProgram((GLuint)prev_prog);
    g_gl.ColorMask(prev_cmask[0], prev_cmask[1], prev_cmask[2], prev_cmask[3]);
    if (prev_rast_discard) g_gl.Enable(0x8C89 /* GL_RASTERIZER_DISCARD */);
    if (prev_stencil) g_gl.Enable(GL_STENCIL_TEST);
    if (prev_samp_cov) g_gl.Enable(0x80A0 /* GL_SAMPLE_COVERAGE */);
    if (prev_samp_atc) g_gl.Enable(0x809E /* GL_SAMPLE_ALPHA_TO_COVERAGE */);
    if (prev_cull) g_gl.Enable(GL_CULL_FACE);
    if (prev_depth) g_gl.Enable(GL_DEPTH_TEST);
    if (prev_blend) g_gl.Enable(GL_BLEND);
    if (prev_scissor) g_gl.Enable(GL_SCISSOR_TEST);
    g_gl.Viewport(prev_vp[0], prev_vp[1], prev_vp[2], prev_vp[3]);
    if (ctx->client_major >= 3) {
        g_gl.BindFramebuffer(GL_DRAW_FRAMEBUFFER, (GLuint)prev_draw_fbo);
        g_gl.BindFramebuffer(GL_READ_FRAMEBUFFER, (GLuint)prev_read_fbo);
    } else {
        g_gl.BindFramebuffer(GL_FRAMEBUFFER, (GLuint)prev_draw_fbo);
    }
    return 0;
}

/* Return exact element count written by glGet{Integer,Float,Boolean,Integer64}v for pname.
 * Returns:
 *   > 0 : exact element count (within max_cap)
 *     0 : valid dynamic array with 0 elements (do not invoke glGet*v)
 *    -1 : unproxied/unbounded pname or count exceeding max_cap (reject with -EINVAL)
 */
static int32_t gl_pname_exact_count(GLenum pname, int has_ctx, uint32_t max_cap) {
    switch (pname) {
    case GL_COMPRESSED_TEXTURE_FORMATS:
    case GL_SHADER_BINARY_FORMATS:
    case GL_PROGRAM_BINARY_FORMATS: {
        if (!has_ctx || !g_gl.GetIntegerv) return 0;
        GLint n = 0;
        if (pname == GL_COMPRESSED_TEXTURE_FORMATS)
            g_gl.GetIntegerv(GL_NUM_COMPRESSED_TEXTURE_FORMATS, &n);
        else if (pname == GL_SHADER_BINARY_FORMATS)
            g_gl.GetIntegerv(GL_NUM_SHADER_BINARY_FORMATS, &n);
        else
            g_gl.GetIntegerv(GL_NUM_PROGRAM_BINARY_FORMATS, &n);
        if (n < 0 || (uint64_t)n > (uint64_t)max_cap) return -1;
        return (int32_t)n;
    }
    /* Reject unproxied vendor/extension array pnames whose output size is dynamic or unguarded */
    case 0x91B7U: /* GL_SUPPORTED_MULTISAMPLE_MODES_AMD */
    case 0x9583U: /* GL_TILING_TYPES_EXT */
    case 0x9597U: /* GL_DEVICE_UUID_EXT */
    case 0x9598U: /* GL_DRIVER_UUID_EXT */
    case 0x9599U: /* GL_DEVICE_LUID_EXT */
    case 0x913EU: /* GL_DOWNSAMPLE_SCALES_IMG */
        return -1;
    case 0x92BEU: /* GL_PRIMITIVE_BOUNDING_BOX */
        return (8U <= max_cap) ? 8 : -1;
    case GL_VIEWPORT:
    case GL_SCISSOR_BOX:
    case GL_COLOR_WRITEMASK:
    case GL_COLOR_CLEAR_VALUE:
    case GL_BLEND_COLOR:
    case 0x8E74U: /* GL_PATCH_DEFAULT_OUTER_LEVEL */
        return (4U <= max_cap) ? 4 : -1;
    case GL_ALIASED_LINE_WIDTH_RANGE:
    case GL_ALIASED_POINT_SIZE_RANGE:
    case GL_DEPTH_RANGE:
    case GL_MAX_VIEWPORT_DIMS:
    case 0x825DU: /* GL_VIEWPORT_BOUNDS_RANGE */
    case 0x8E73U: /* GL_PATCH_DEFAULT_INNER_LEVEL */
    case 0x8E4EU: /* GL_MULTISAMPLE_LINE_WIDTH_RANGE */
    case 0x0B22U: /* GL_LINE_WIDTH_RANGE */
    case 0x0B12U: /* GL_POINT_SIZE_RANGE */
        return (2U <= max_cap) ? 2 : -1;
    default:
        return (1U <= max_cap) ? 1 : -1;
    }
}

/* Return exact element count (1..4) for valid indexed glGet*i_v pnames, or 0 to reject. */
static uint32_t gl_indexed_pname_count(GLenum pname) {
    switch (pname) {
    case GL_COLOR_WRITEMASK:
    case GL_VIEWPORT:
    case GL_SCISSOR_BOX:
    case 0x8F12U: /* GL_WINDOW_RECTANGLE_EXT */
        return 4U;
    case GL_DEPTH_RANGE:
        return 2U;
    case 0x8C8FU: /* GL_TRANSFORM_FEEDBACK_BUFFER_BINDING */
    case 0x8C84U: /* GL_TRANSFORM_FEEDBACK_BUFFER_START */
    case 0x8C85U: /* GL_TRANSFORM_FEEDBACK_BUFFER_SIZE */
    case 0x8A28U: /* GL_UNIFORM_BUFFER_BINDING */
    case 0x8A29U: /* GL_UNIFORM_BUFFER_START */
    case 0x8A2AU: /* GL_UNIFORM_BUFFER_SIZE */
    case 0x90D3U: /* GL_SHADER_STORAGE_BUFFER_BINDING */
    case 0x90D4U: /* GL_SHADER_STORAGE_BUFFER_START */
    case 0x90D5U: /* GL_SHADER_STORAGE_BUFFER_SIZE */
    case 0x92C1U: /* GL_ATOMIC_COUNTER_BUFFER_BINDING */
    case 0x92C2U: /* GL_ATOMIC_COUNTER_BUFFER_START */
    case 0x92C3U: /* GL_ATOMIC_COUNTER_BUFFER_SIZE */
    case 0x91BEU: /* GL_MAX_COMPUTE_WORK_GROUP_COUNT */
    case 0x91BFU: /* GL_MAX_COMPUTE_WORK_GROUP_SIZE */
    case 0x8E52U: /* GL_SAMPLE_MASK_VALUE */
    case 0x8F4FU: /* GL_VERTEX_BINDING_BUFFER */
    case 0x82D6U: /* GL_VERTEX_BINDING_DIVISOR */
    case 0x82D7U: /* GL_VERTEX_BINDING_OFFSET */
    case 0x82D8U: /* GL_VERTEX_BINDING_STRIDE */
    case 0x8F3AU: /* GL_IMAGE_BINDING_NAME */
    case 0x8F3BU: /* GL_IMAGE_BINDING_LEVEL */
    case 0x8F3CU: /* GL_IMAGE_BINDING_LAYERED */
    case 0x8F3DU: /* GL_IMAGE_BINDING_LAYER */
    case 0x8F3EU: /* GL_IMAGE_BINDING_ACCESS */
    case 0x906EU: /* GL_IMAGE_BINDING_FORMAT */
    case GL_BLEND:
    case 0x8009U: /* GL_BLEND_EQUATION_RGB */
    case 0x883DU: /* GL_BLEND_EQUATION_ALPHA */
    case 0x80C9U: /* GL_BLEND_SRC_RGB */
    case 0x80CBU: /* GL_BLEND_SRC_ALPHA */
    case 0x80C8U: /* GL_BLEND_DST_RGB */
    case 0x80CAU: /* GL_BLEND_DST_ALPHA */
    case GL_SCISSOR_TEST:
        return 1U;
    default:
        return 0U;
    }
}

/* Return exact element count (1 or 3) for valid glGetProgramiv pnames, or 0 to reject. */
static uint32_t gl_programiv_pname_count(GLenum pname) {
    switch (pname) {
    case 0x8267U: /* GL_COMPUTE_WORK_GROUP_SIZE */
        return 3U;
    case GL_DELETE_STATUS:
    case GL_LINK_STATUS:
    case GL_VALIDATE_STATUS:
    case GL_INFO_LOG_LENGTH:
    case GL_ATTACHED_SHADERS:
    case GL_ACTIVE_UNIFORMS:
    case GL_ACTIVE_UNIFORM_MAX_LENGTH:
    case GL_ACTIVE_ATTRIBUTES:
    case GL_ACTIVE_ATTRIBUTE_MAX_LENGTH:
    case GL_TRANSFORM_FEEDBACK_BUFFER_MODE:
    case GL_TRANSFORM_FEEDBACK_VARYINGS:
    case GL_TRANSFORM_FEEDBACK_VARYING_MAX_LENGTH:
    case GL_ACTIVE_UNIFORM_BLOCKS:
    case GL_ACTIVE_UNIFORM_BLOCK_MAX_NAME_LENGTH:
    case GL_PROGRAM_BINARY_RETRIEVABLE_HINT:
    case GL_PROGRAM_BINARY_LENGTH:
    case 0x8258U: /* GL_PROGRAM_SEPARABLE */
    case 0x92D9U: /* GL_ACTIVE_ATOMIC_COUNTER_BUFFERS */
    case 0x8916U: /* GL_GEOMETRY_LINKED_VERTICES_OUT */
    case 0x8917U: /* GL_GEOMETRY_LINKED_INPUT_TYPE */
    case 0x8918U: /* GL_GEOMETRY_LINKED_OUTPUT_TYPE */
    case 0x887FU: /* GL_GEOMETRY_SHADER_INVOCATIONS */
    case 0x8DDAU: /* GL_GEOMETRY_VERTICES_OUT_EXT */
    case 0x8DDBU: /* GL_GEOMETRY_INPUT_TYPE_EXT */
    case 0x8DDCU: /* GL_GEOMETRY_OUTPUT_TYPE_EXT */
    case 0x8E75U: /* GL_TESS_CONTROL_OUTPUT_VERTICES */
    case 0x8E76U: /* GL_TESS_GEN_MODE */
    case 0x8E77U: /* GL_TESS_GEN_SPACING */
    case 0x8E78U: /* GL_TESS_GEN_VERTEX_ORDER */
    case 0x8E79U: /* GL_TESS_GEN_POINT_MODE */
        return 1U;
    default:
        return 0U;
    }
}

static int gl_active_ub_scalar_pname(GLenum pname) {
    switch (pname) {
    case GL_UNIFORM_BLOCK_BINDING:
    case GL_UNIFORM_BLOCK_DATA_SIZE:
    case GL_UNIFORM_BLOCK_NAME_LENGTH:
    case GL_UNIFORM_BLOCK_ACTIVE_UNIFORMS:
    case GL_UNIFORM_BLOCK_REFERENCED_BY_VERTEX_SHADER:
    case 0x8A45U: /* GL_UNIFORM_BLOCK_REFERENCED_BY_GEOMETRY_SHADER */
    case GL_UNIFORM_BLOCK_REFERENCED_BY_FRAGMENT_SHADER:
    case 0x84F0U: /* GL_UNIFORM_BLOCK_REFERENCED_BY_TESS_CONTROL_SHADER */
    case 0x84F1U: /* GL_UNIFORM_BLOCK_REFERENCED_BY_TESS_EVALUATION_SHADER */
    case 0x90ECU: /* GL_UNIFORM_BLOCK_REFERENCED_BY_COMPUTE_SHADER */
        return 1;
    default:
        return 0;
    }
}

static GLenum remap_default_fbo_attachment(GLenum att) {
    switch (att) {
    case GL_BACK:    return GL_COLOR_ATTACHMENT0;
    case GL_COLOR:   return GL_COLOR_ATTACHMENT0;
    case GL_DEPTH:   return GL_DEPTH_ATTACHMENT;
    case GL_STENCIL: return GL_STENCIL_ATTACHMENT;
    default:         return att;
    }
}

/* Filter host GL_EXTENSIONS so we never advertise vendor extensions whose
 * custom entrypoints are not proxied over the ringbuffer (prevents ANGLE/Skia/GTK
 * from calling NULL function pointers on any Android SoC: Adreno/Mali/PowerVR/Xclipse). */
static int is_blocked_gl_ext(const char *tok, size_t len) {
    static const char *const blocked[] = {
        "GL_EXT_multisampled_render_to_texture",
        "GL_EXT_multisampled_render_to_texture2",
        "GL_EXT_buffer_storage",
        "GL_EXT_external_buffer",
        "GL_EXT_disjoint_timer_query",
        "GL_EXT_robustness",
        "GL_KHR_robustness",
        "GL_EXT_protected_textures",
        "GL_EXT_YUV_target",
        "GL_EXT_EGL_image_array",
        "GL_EXT_EGL_image_storage",
        "GL_EXT_shader_pixel_local_storage",
        "GL_EXT_shader_pixel_local_storage2",
        "GL_EXT_primitive_bounding_box",
        "GL_OES_primitive_bounding_box",
        "GL_EXT_geometry_shader",
        "GL_OES_geometry_shader",
        "GL_EXT_tessellation_shader",
        "GL_OES_tessellation_shader",
        "GL_EXT_texture_buffer",
        "GL_OES_texture_buffer",
        "GL_OES_texture_storage_multisample_2d_array",
        "GL_OES_sample_shading",
        "GL_ARM_mali_shader_binary",
        "GL_EXT_memory_object",
        "GL_EXT_memory_object_fd",
        "GL_EXT_semaphore",
        "GL_EXT_semaphore_fd",
        "GL_OVR_multiview",
        "GL_OVR_multiview2",
        "GL_OVR_multiview_multisampled_render_to_texture",
        "GL_ANDROID_extension_pack_es31a",
        "GL_EXT_multi_draw_indirect",
        "GL_EXT_base_instance",
        "GL_EXT_draw_elements_base_vertex",
        "GL_OES_draw_elements_base_vertex",
        "GL_EXT_clip_cull_distance",
        "GL_EXT_polygon_offset_clamp",
        "GL_NV_framebuffer_blit",
        "GL_NV_read_buffer",
        "GL_ARM_shader_framebuffer_fetch",
        "GL_ARM_shader_framebuffer_fetch_depth_stencil",
        "GL_EXT_shader_framebuffer_fetch",
        "GL_EXT_shader_framebuffer_fetch_non_coherent",
        "GL_KHR_blend_equation_advanced",
        "GL_KHR_blend_equation_advanced_coherent",
        "GL_QCOM_tiled_rendering",
        "GL_QCOM_framebuffer_foveated",
        "GL_QCOM_texture_foveated",
        "GL_QCOM_texture_foveated_subsampled_layout",
        "GL_QCOM_alpha_test",
        "GL_QCOM_shader_framebuffer_fetch_noncoherent",
        "GL_QCOM_shader_framebuffer_fetch_rate",
        "GL_QCOM_validate_shader_binary",
        "GL_QCOM_shading_rate",
        "GL_QCOM_motion_estimation",
        "GL_EXT_blend_func_extended",
        "GL_EXT_clip_control",
        "GL_EXT_blit_framebuffer_params",
        "GL_EXT_fragment_invocation_density",
        "GL_EXT_debug_label",
        "GL_EXT_debug_marker",
        "GL_OES_texture_view",
        "GL_EXT_texture_view",
        "GL_IMG_multisampled_render_to_texture",
        NULL
    };
    for (int i = 0; blocked[i] != NULL; i++) {
        if (strlen(blocked[i]) == len && memcmp(blocked[i], tok, len) == 0) return 1;
    }
    return 0;
}

static uint32_t filter_gl_extensions(const char *raw, char *out, uint32_t out_cap, uint32_t *out_count) {
    uint32_t pos = 0, cnt = 0;
    const char *p = raw ? raw : "";
    while (*p) {
        while (*p == ' ') p++;
        if (!*p) break;
        const char *s = p;
        while (*p && *p != ' ') p++;
        size_t len = (size_t)(p - s);
        if (len == 0 || is_blocked_gl_ext(s, len)) continue;
        if (pos + (pos ? 1U : 0U) + len + 1U > out_cap) break;
        if (pos > 0) out[pos++] = ' ';
        memcpy(out + pos, s, len);
        pos += (uint32_t)len;
        cnt++;
    }
    if (out_cap > 0) out[pos] = '\0';
    if (out_count) *out_count = cnt;
    return pos + 1U;
}

static const char *get_filtered_ext_at(const char *raw, uint32_t target_idx, uint32_t *out_len) {
    uint32_t idx = 0;
    const char *p = raw ? raw : "";
    while (*p) {
        while (*p == ' ') p++;
        if (!*p) break;
        const char *s = p;
        while (*p && *p != ' ') p++;
        size_t len = (size_t)(p - s);
        if (len == 0 || is_blocked_gl_ext(s, len)) continue;
        if (idx == target_idx) {
            if (out_len) *out_len = (uint32_t)len;
            return s;
        }
        idx++;
    }
    return NULL;
}

int ugpu_host_gles_dispatch(ugpu_host_thread_t *th, uint32_t op, uint32_t flags,
                            const uint8_t *payload, uint32_t plen) {
    ugpu_ring_t *r = &th->ring;

    /* Fast path: auto-generated scalar GLES 2.0-3.2 opcodes */
    if (op >= UGPU_OP_GEN_BASE) {
        if (!ugpu_host_dispatch_gen(r, op, payload, plen, flags)) {
            if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, -ENOSYS, NULL, 0, NULL, 0);
        }
        return 0;
    }

    switch (op) {
    case UGPU_OP_GL_GET_STRING: {
        uint32_t name = 0;
        if (plen >= 4) memcpy(&name, payload, 4);
        const char *s = (g_gl.GetString && th->cur_ctx_id) ? (const char *)g_gl.GetString(name) : NULL;
        if (!s) {
            ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
        } else if (name == GL_EXTENSIONS) {
            uint32_t fcnt = 0;
            uint32_t flen = filter_gl_extensions(s, (char *)r->h2c_buf, r->h2c_cap, &fcnt);
            ugpu_host_reply(r, 0, r->h2c_buf, flen, NULL, 0);
        } else {
            uint32_t len = (uint32_t)strlen(s) + 1U;
            if (len > r->h2c_cap) len = r->h2c_cap;
            ugpu_host_reply(r, 0, s, len, NULL, 0);
        }
        return 0;
    }

    case UGPU_OP_GL_GET_STRINGI: {
        uint32_t a[2] = {0, 0};
        if (plen >= 8) memcpy(a, payload, 8);
        if (a[0] == GL_EXTENSIONS && g_gl.GetString && th->cur_ctx_id) {
            const char *raw = (const char *)g_gl.GetString(GL_EXTENSIONS);
            uint32_t tlen = 0;
            const char *tok = get_filtered_ext_at(raw, a[1], &tlen);
            if (!tok) {
                ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
            } else {
                if (tlen + 1U > r->h2c_cap) tlen = r->h2c_cap - 1U;
                memcpy(r->h2c_buf, tok, tlen);
                r->h2c_buf[tlen] = '\0';
                ugpu_host_reply(r, 0, r->h2c_buf, tlen + 1U, NULL, 0);
            }
            return 0;
        }
        const char *s = (g_gl.GetStringi && th->cur_ctx_id) ? (const char *)g_gl.GetStringi(a[0], a[1]) : NULL;
        if (!s) {
            ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
        } else {
            uint32_t len = (uint32_t)strlen(s) + 1U;
            if (len > r->h2c_cap) len = r->h2c_cap;
            ugpu_host_reply(r, 0, s, len, NULL, 0);
        }
        return 0;
    }

    case UGPU_OP_GL_GET_ERROR: {
        uint32_t err = (g_gl.GetError && th->cur_ctx_id) ? g_gl.GetError() : GL_NO_ERROR;
        ugpu_host_reply(r, 0, &err, sizeof(err), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_INTEGERV: {
        if (plen < 4U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t pname = 0;
        memcpy(&pname, payload, 4);
        if (pname == GL_NUM_EXTENSIONS && g_gl.GetString && th->cur_ctx_id) {
            const char *raw = (const char *)g_gl.GetString(GL_EXTENSIONS);
            uint32_t fcnt = 0;
            filter_gl_extensions(raw, (char *)r->h2c_buf, r->h2c_cap, &fcnt);
            GLint v = (GLint)fcnt;
            ugpu_host_reply(r, 0, &v, sizeof(v), NULL, 0);
            return 0;
        }
        if (pname == GL_FRAMEBUFFER_BINDING || pname == GL_DRAW_FRAMEBUFFER_BINDING) {
            GLint v = (GLint)th->guest_draw_fbo;
            ugpu_host_reply(r, 0, &v, sizeof(v), NULL, 0);
            return 0;
        }
        if (pname == GL_READ_FRAMEBUFFER_BINDING) {
            GLint v = (GLint)th->guest_read_fbo;
            ugpu_host_reply(r, 0, &v, sizeof(v), NULL, 0);
            return 0;
        }
        uint32_t max_cap = (uint32_t)(r->h2c_cap / sizeof(GLint));
        int32_t cnt = gl_pname_exact_count(pname, th->cur_ctx_id != 0, max_cap);
        if (cnt < 0) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        if (cnt == 0) {
            ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
            return 0;
        }
        GLint sbuf[64];
        GLint *hbuf = NULL;
        GLint *dst = sbuf;
        if ((uint32_t)cnt > 64U) {
            hbuf = (GLint *)calloc((size_t)cnt, sizeof(GLint));
            if (!hbuf) {
                ugpu_host_reply(r, -ENOMEM, NULL, 0, NULL, 0);
                return 0;
            }
            dst = hbuf;
        } else {
            memset(sbuf, 0, sizeof(sbuf));
        }
        if (g_gl.GetIntegerv && th->cur_ctx_id) g_gl.GetIntegerv(pname, dst);
        ugpu_host_reply(r, 0, dst, (uint32_t)cnt * (uint32_t)sizeof(GLint), NULL, 0);
        free(hbuf);
        return 0;
    }

    case UGPU_OP_GL_GET_FLOATV: {
        if (plen < 4U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t pname = 0;
        memcpy(&pname, payload, 4);
        uint32_t max_cap = (uint32_t)(r->h2c_cap / sizeof(GLfloat));
        int32_t cnt = gl_pname_exact_count(pname, th->cur_ctx_id != 0, max_cap);
        if (cnt < 0) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        if (cnt == 0) {
            ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
            return 0;
        }
        GLfloat sbuf[64];
        GLfloat *hbuf = NULL;
        GLfloat *dst = sbuf;
        if ((uint32_t)cnt > 64U) {
            hbuf = (GLfloat *)calloc((size_t)cnt, sizeof(GLfloat));
            if (!hbuf) {
                ugpu_host_reply(r, -ENOMEM, NULL, 0, NULL, 0);
                return 0;
            }
            dst = hbuf;
        } else {
            memset(sbuf, 0, sizeof(sbuf));
        }
        if (g_gl.GetFloatv && th->cur_ctx_id) g_gl.GetFloatv(pname, dst);
        ugpu_host_reply(r, 0, dst, (uint32_t)cnt * (uint32_t)sizeof(GLfloat), NULL, 0);
        free(hbuf);
        return 0;
    }

    case UGPU_OP_GL_GET_BOOLEANV: {
        if (plen < 4U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t pname = 0;
        memcpy(&pname, payload, 4);
        uint32_t max_cap = (uint32_t)(r->h2c_cap / sizeof(GLboolean));
        int32_t cnt = gl_pname_exact_count(pname, th->cur_ctx_id != 0, max_cap);
        if (cnt < 0) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        if (cnt == 0) {
            ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
            return 0;
        }
        GLboolean sbuf[64];
        GLboolean *hbuf = NULL;
        GLboolean *dst = sbuf;
        if ((uint32_t)cnt > 64U) {
            hbuf = (GLboolean *)calloc((size_t)cnt, sizeof(GLboolean));
            if (!hbuf) {
                ugpu_host_reply(r, -ENOMEM, NULL, 0, NULL, 0);
                return 0;
            }
            dst = hbuf;
        } else {
            memset(sbuf, 0, sizeof(sbuf));
        }
        if (g_gl.GetBooleanv && th->cur_ctx_id) g_gl.GetBooleanv(pname, dst);
        ugpu_host_reply(r, 0, dst, (uint32_t)cnt * (uint32_t)sizeof(GLboolean), NULL, 0);
        free(hbuf);
        return 0;
    }

    case UGPU_OP_GL_GET_INTEGER64V: {
        if (plen < 4U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t pname = 0;
        memcpy(&pname, payload, 4);
        uint32_t max_cap = (uint32_t)(r->h2c_cap / sizeof(GLint64));
        int32_t cnt = gl_pname_exact_count(pname, th->cur_ctx_id != 0, max_cap);
        if (cnt < 0) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        if (cnt == 0) {
            ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
            return 0;
        }
        GLint64 sbuf[64];
        GLint64 *hbuf = NULL;
        GLint64 *dst = sbuf;
        if ((uint32_t)cnt > 64U) {
            hbuf = (GLint64 *)calloc((size_t)cnt, sizeof(GLint64));
            if (!hbuf) {
                ugpu_host_reply(r, -ENOMEM, NULL, 0, NULL, 0);
                return 0;
            }
            dst = hbuf;
        } else {
            memset(sbuf, 0, sizeof(sbuf));
        }
        if (g_gl.GetInteger64v && th->cur_ctx_id) g_gl.GetInteger64v(pname, dst);
        ugpu_host_reply(r, 0, dst, (uint32_t)cnt * (uint32_t)sizeof(GLint64), NULL, 0);
        free(hbuf);
        return 0;
    }

    case UGPU_OP_GL_GET_INTEGERI_V: {
        if (plen < 8U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[2] = {0, 0};
        memcpy(a, payload, 8);
        uint32_t cnt = gl_indexed_pname_count(a[0]);
        if (cnt == 0U || cnt > 4U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        GLint v[4] = {0, 0, 0, 0};
        if (g_gl.GetIntegeri_v && th->cur_ctx_id) g_gl.GetIntegeri_v(a[0], a[1], v);
        ugpu_host_reply(r, 0, v, cnt * (uint32_t)sizeof(GLint), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_INTEGER64I_V: {
        if (plen < 8U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[2] = {0, 0};
        memcpy(a, payload, 8);
        uint32_t cnt = gl_indexed_pname_count(a[0]);
        if (cnt == 0U || cnt > 4U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        GLint64 v[4] = {0, 0, 0, 0};
        if (g_gl.GetInteger64i_v && th->cur_ctx_id) g_gl.GetInteger64i_v(a[0], a[1], v);
        ugpu_host_reply(r, 0, v, cnt * (uint32_t)sizeof(GLint64), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_BOOLEANI_V: {
        if (plen < 8U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[2] = {0, 0};
        memcpy(a, payload, 8);
        uint32_t cnt = gl_indexed_pname_count(a[0]);
        if (cnt == 0U || cnt > 4U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        GLboolean v[4] = {0, 0, 0, 0};
        if (g_gl.GetBooleani_v && th->cur_ctx_id) g_gl.GetBooleani_v(a[0], a[1], v);
        ugpu_host_reply(r, 0, v, cnt * (uint32_t)sizeof(GLboolean), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GEN_OBJECTS: {
        uint32_t a[2] = {0, 0}; /* obj_type, count */
        if (plen >= 8) memcpy(a, payload, 8);
        uint32_t cnt = a[1];
        uint32_t max_cnt = (uint32_t)(r->h2c_cap / sizeof(GLuint));
        if (max_cnt > 4096U) max_cnt = 4096U;
        if (cnt > max_cnt) cnt = max_cnt;
        GLuint *ids = (GLuint *)r->h2c_buf;
        memset(ids, 0, (size_t)cnt * sizeof(GLuint));
        if (th->cur_ctx_id && cnt > 0) {
            switch (a[0]) {
            case UGPU_OBJ_BUFFER: if (g_gl.GenBuffers) g_gl.GenBuffers((GLsizei)cnt, ids); break;
            case UGPU_OBJ_TEXTURE: if (g_gl.GenTextures) g_gl.GenTextures((GLsizei)cnt, ids); break;
            case UGPU_OBJ_FRAMEBUFFER: if (g_gl.GenFramebuffers) g_gl.GenFramebuffers((GLsizei)cnt, ids); break;
            case UGPU_OBJ_RENDERBUFFER: if (g_gl.GenRenderbuffers) g_gl.GenRenderbuffers((GLsizei)cnt, ids); break;
            case UGPU_OBJ_VERTEX_ARRAY: if (g_gl.GenVertexArrays) g_gl.GenVertexArrays((GLsizei)cnt, ids); break;
            case UGPU_OBJ_QUERY: if (g_gl.GenQueries) g_gl.GenQueries((GLsizei)cnt, ids); break;
            case UGPU_OBJ_SAMPLER: if (g_gl.GenSamplers) g_gl.GenSamplers((GLsizei)cnt, ids); break;
            case UGPU_OBJ_TRANSFORM_FEEDBACK: if (g_gl.GenTransformFeedbacks) g_gl.GenTransformFeedbacks((GLsizei)cnt, ids); break;
            case UGPU_OBJ_PROGRAM_PIPELINE: if (g_gl.GenProgramPipelines) g_gl.GenProgramPipelines((GLsizei)cnt, ids); break;
            }
        }
        ugpu_host_reply(r, 0, ids, cnt * (uint32_t)sizeof(GLuint), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_DELETE_OBJECTS: {
        int err = 0;
        if (plen >= 8 && th->cur_ctx_id) {
            uint32_t obj_type = 0, cnt = 0;
            memcpy(&obj_type, payload, 4);
            memcpy(&cnt, payload + 4, 4);
            const GLuint *ids = NULL;
            GLuint *bulk_copy = NULL;
            if (cnt > 65536U) {
                err = -EINVAL;
            } else if (cnt > 0U) {
                uint64_t avail_src = (flags & UGPU_FLAG_BULK)
                    ? (uint64_t)r->bulk_cap
                    : (uint64_t)(plen - 8U);
                if ((uint64_t)cnt > avail_src / 4ULL) {
                    err = -EINVAL;
                } else if (flags & UGPU_FLAG_BULK) {
                    bulk_copy = (GLuint *)malloc((size_t)cnt * sizeof(GLuint));
                    if (bulk_copy) {
                        memcpy(bulk_copy, r->bulk_buf, (size_t)cnt * sizeof(GLuint));
                        ids = bulk_copy;
                    } else {
                        err = -ENOMEM;
                    }
                } else {
                    ids = (const GLuint *)(payload + 8);
                }
            }
            if (ids) {
                switch (obj_type) {
                case UGPU_OBJ_BUFFER:
                    /* Clear any current-VAO attrib referencing a deleted VBO so no dangling non-NULL offset remains */
                    if (g_gl.GetIntegerv && g_gl.GetVertexAttribiv && g_gl.BindBuffer && g_gl.VertexAttribPointer) {
                        GLint max_va = 8, prev_ab = 0;
                        g_gl.GetIntegerv(GL_MAX_VERTEX_ATTRIBS, &max_va);
                        if (max_va > 32) max_va = 32;
                        if (max_va < 0) max_va = 0;
                        g_gl.GetIntegerv(GL_ARRAY_BUFFER_BINDING, &prev_ab);
                        int ab_cleared = 0;
                        for (GLint ai = 0; ai < max_va; ai++) {
                            GLint ab = 0;
                            g_gl.GetVertexAttribiv((GLuint)ai, GL_VERTEX_ATTRIB_ARRAY_BUFFER_BINDING, &ab);
                            if (ab == 0) continue;
                            int hit = 0;
                            for (uint32_t j = 0; j < cnt; j++) {
                                if (ids[j] == (GLuint)ab) { hit = 1; break; }
                            }
                            if (hit) {
                                if (!ab_cleared) { g_gl.BindBuffer(GL_ARRAY_BUFFER, 0); ab_cleared = 1; }
                                g_gl.VertexAttribPointer((GLuint)ai, 4, GL_FLOAT, GL_FALSE, 0, NULL);
                                if (g_gl.DisableVertexAttribArray) g_gl.DisableVertexAttribArray((GLuint)ai);
                            }
                        }
                        if (ab_cleared && prev_ab != 0) {
                            int prev_del = 0;
                            for (uint32_t j = 0; j < cnt; j++) {
                                if (ids[j] == (GLuint)prev_ab) { prev_del = 1; break; }
                            }
                            if (!prev_del) g_gl.BindBuffer(GL_ARRAY_BUFFER, (GLuint)prev_ab);
                        }
                    }
                    if (g_gl.DeleteBuffers) g_gl.DeleteBuffers((GLsizei)cnt, ids);
                    break;
                case UGPU_OBJ_TEXTURE: if (g_gl.DeleteTextures) g_gl.DeleteTextures((GLsizei)cnt, ids); break;
                case UGPU_OBJ_FRAMEBUFFER:
                    if (g_gl.DeleteFramebuffers) g_gl.DeleteFramebuffers((GLsizei)cnt, ids);
                    /* Per GLES spec, deleting a bound FBO reverts binding to default FBO 0
                     * (which on host GLES must be remapped back to our surface's render_fbo!). */
                    for (uint32_t j = 0; j < cnt; j++) {
                        if (ids[j] == 0) continue;
                        if (th->guest_draw_fbo == ids[j]) {
                            th->guest_draw_fbo = 0;
                            if (g_gl.BindFramebuffer) {
                                GLenum tgt = (th->gl_major >= 3) ? GL_DRAW_FRAMEBUFFER : GL_FRAMEBUFFER;
                                g_gl.BindFramebuffer(tgt, ugpu_host_resolve_fbo(th, tgt, 0));
                            }
                        }
                        if (th->guest_read_fbo == ids[j]) {
                            th->guest_read_fbo = 0;
                            if (g_gl.BindFramebuffer && th->gl_major >= 3) {
                                g_gl.BindFramebuffer(GL_READ_FRAMEBUFFER,
                                                     ugpu_host_resolve_fbo(th, GL_READ_FRAMEBUFFER, 0));
                            }
                        }
                    }
                    break;
                case UGPU_OBJ_RENDERBUFFER: if (g_gl.DeleteRenderbuffers) g_gl.DeleteRenderbuffers((GLsizei)cnt, ids); break;
                case UGPU_OBJ_VERTEX_ARRAY:
                    if (g_gl.DeleteVertexArrays) g_gl.DeleteVertexArrays((GLsizei)cnt, ids);
                    for (uint32_t j = 0; j < cnt; j++) {
                        if (ids[j] != 0 && th->guest_vao == ids[j]) th->guest_vao = 0;
                    }
                    break;
                case UGPU_OBJ_QUERY: if (g_gl.DeleteQueries) g_gl.DeleteQueries((GLsizei)cnt, ids); break;
                case UGPU_OBJ_SAMPLER: if (g_gl.DeleteSamplers) g_gl.DeleteSamplers((GLsizei)cnt, ids); break;
                case UGPU_OBJ_TRANSFORM_FEEDBACK: if (g_gl.DeleteTransformFeedbacks) g_gl.DeleteTransformFeedbacks((GLsizei)cnt, ids); break;
                case UGPU_OBJ_PROGRAM_PIPELINE: if (g_gl.DeleteProgramPipelines) g_gl.DeleteProgramPipelines((GLsizei)cnt, ids); break;
                }
            }
            free(bulk_copy);
        } else if (plen < 8) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_SHADER_SOURCE: {
        int err = 0;
        if (plen >= 8 && th->cur_ctx_id && g_gl.ShaderSource) {
            uint32_t shader = 0, slen = 0;
            memcpy(&shader, payload, 4);
            memcpy(&slen, payload + 4, 4);
            uint64_t avail_src = (flags & UGPU_FLAG_BULK)
                ? (uint64_t)r->bulk_cap
                : (uint64_t)(plen - 8U);
            if ((int32_t)slen < 0 || (uint64_t)slen > avail_src) {
                err = -EINVAL;
            } else {
                const char *src = (slen == 0U)
                    ? ""
                    : ((flags & UGPU_FLAG_BULK) ? (const char *)r->bulk_buf : (const char *)(payload + 8));
                GLint len = (GLint)slen;
                g_gl.ShaderSource(shader, 1, &src, &len);
            }
        } else if (plen < 8) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_SHADERIV: {
        if (plen < 8U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[2] = {0, 0};
        memcpy(a, payload, 8);
        GLint v[4] = {0, 0, 0, 0};
        if (g_gl.GetShaderiv && th->cur_ctx_id) g_gl.GetShaderiv(a[0], a[1], v);
        ugpu_host_reply(r, 0, &v[0], sizeof(GLint), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_SHADER_INFO_LOG: {
        uint32_t a[2] = {0, 0}; /* shader, bufSize */
        if (plen >= 8) memcpy(a, payload, 8);
        uint32_t maxb = a[1];
        uint32_t cap = (r->h2c_cap > 8U) ? (r->h2c_cap - 8U) : 0U;
        if (maxb > cap) maxb = cap;
        GLsizei len = 0;
        char *dst = (char *)r->h2c_buf + 4;
        if (maxb > 0) dst[0] = '\0';
        if (g_gl.GetShaderInfoLog && th->cur_ctx_id && maxb > 0) {
            g_gl.GetShaderInfoLog(a[0], (GLsizei)maxb, &len, dst);
        }
        uint32_t ulen = (uint32_t)(len >= 0 ? len : 0);
        if (maxb > 0 && ulen >= maxb) ulen = maxb - 1U;
        if (maxb == 0) ulen = 0U;
        memcpy(r->h2c_buf, &ulen, 4);
        ugpu_host_reply(r, 0, r->h2c_buf, 4U + ulen + (maxb > 0 ? 1U : 0U), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_SHADER_SOURCE: {
        uint32_t a[2] = {0, 0};
        if (plen >= 8) memcpy(a, payload, 8);
        uint32_t maxb = a[1];
        uint32_t cap = (r->h2c_cap > 8U) ? (r->h2c_cap - 8U) : 0U;
        if (maxb > cap) maxb = cap;
        GLsizei len = 0;
        char *dst = (char *)r->h2c_buf + 4;
        if (maxb > 0) dst[0] = '\0';
        if (g_gl.GetShaderSource && th->cur_ctx_id && maxb > 0) {
            g_gl.GetShaderSource(a[0], (GLsizei)maxb, &len, dst);
        }
        uint32_t ulen = (uint32_t)(len >= 0 ? len : 0);
        if (maxb > 0 && ulen >= maxb) ulen = maxb - 1U;
        if (maxb == 0) ulen = 0U;
        memcpy(r->h2c_buf, &ulen, 4);
        ugpu_host_reply(r, 0, r->h2c_buf, 4U + ulen + (maxb > 0 ? 1U : 0U), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_PROGRAMIV: {
        if (plen < 8U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[2] = {0, 0};
        memcpy(a, payload, 8);
        uint32_t cnt = gl_programiv_pname_count(a[1]);
        if (cnt == 0U || cnt > 4U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        GLint v[4] = {0, 0, 0, 0};
        if (g_gl.GetProgramiv && th->cur_ctx_id) g_gl.GetProgramiv(a[0], a[1], v);
        ugpu_host_reply(r, 0, v, cnt * (uint32_t)sizeof(GLint), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_PROGRAM_INFO_LOG: {
        uint32_t a[2] = {0, 0};
        if (plen >= 8) memcpy(a, payload, 8);
        uint32_t maxb = a[1];
        uint32_t cap = (r->h2c_cap > 8U) ? (r->h2c_cap - 8U) : 0U;
        if (maxb > cap) maxb = cap;
        GLsizei len = 0;
        char *dst = (char *)r->h2c_buf + 4;
        if (maxb > 0) dst[0] = '\0';
        if (g_gl.GetProgramInfoLog && th->cur_ctx_id && maxb > 0) {
            g_gl.GetProgramInfoLog(a[0], (GLsizei)maxb, &len, dst);
        }
        uint32_t ulen = (uint32_t)(len >= 0 ? len : 0);
        if (maxb > 0 && ulen >= maxb) ulen = maxb - 1U;
        if (maxb == 0) ulen = 0U;
        memcpy(r->h2c_buf, &ulen, 4);
        ugpu_host_reply(r, 0, r->h2c_buf, 4U + ulen + (maxb > 0 ? 1U : 0U), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_ATTRIB_LOCATION: {
        GLint loc = -1;
        int err = 0;
        if (plen >= 5 && g_gl.GetAttribLocation && th->cur_ctx_id) {
            const char *name = host_cstr_bounded(payload + 4, (size_t)(plen - 4U));
            if (!name) {
                err = -EINVAL;
            } else {
                uint32_t prog = 0;
                memcpy(&prog, payload, 4);
                loc = g_gl.GetAttribLocation(prog, name);
            }
        } else if (plen < 5) {
            err = -EINVAL;
        }
        ugpu_host_reply(r, err, &loc, sizeof(loc), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_UNIFORM_LOCATION: {
        GLint loc = -1;
        int err = 0;
        if (plen >= 5 && g_gl.GetUniformLocation && th->cur_ctx_id) {
            const char *name = host_cstr_bounded(payload + 4, (size_t)(plen - 4U));
            if (!name) {
                err = -EINVAL;
            } else {
                uint32_t prog = 0;
                memcpy(&prog, payload, 4);
                loc = g_gl.GetUniformLocation(prog, name);
            }
        } else if (plen < 5) {
            err = -EINVAL;
        }
        ugpu_host_reply(r, err, &loc, sizeof(loc), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_BIND_ATTRIB_LOCATION: {
        int err = 0;
        if (plen >= 9 && g_gl.BindAttribLocation && th->cur_ctx_id) {
            const char *name = host_cstr_bounded(payload + 8, (size_t)(plen - 8U));
            if (!name) {
                err = -EINVAL;
            } else {
                uint32_t prog = 0, idx = 0;
                memcpy(&prog, payload, 4);
                memcpy(&idx, payload + 4, 4);
                g_gl.BindAttribLocation(prog, idx, name);
            }
        } else if (plen < 9) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_ACTIVE_ATTRIB:
    case UGPU_OP_GL_GET_ACTIVE_UNIFORM: {
        uint32_t a[3] = {0, 0, 0}; /* prog, idx, bufSize */
        if (plen >= 12) memcpy(a, payload, 12);
        uint32_t maxb = a[2];
        if (maxb > 4096) maxb = 4096;
        struct { uint32_t len; int32_t size; uint32_t type; } hdr = { 0, 0, 0 };
        GLsizei len = 0;
        GLint sz = 0;
        GLenum ty = 0;
        char *nbuf = (char *)r->h2c_buf + sizeof(hdr);
        if (maxb > 0) nbuf[0] = '\0';
        if (th->cur_ctx_id && maxb > 0) {
            if (op == UGPU_OP_GL_GET_ACTIVE_ATTRIB && g_gl.GetActiveAttrib)
                g_gl.GetActiveAttrib(a[0], a[1], (GLsizei)maxb, &len, &sz, &ty, nbuf);
            else if (op == UGPU_OP_GL_GET_ACTIVE_UNIFORM && g_gl.GetActiveUniform)
                g_gl.GetActiveUniform(a[0], a[1], (GLsizei)maxb, &len, &sz, &ty, nbuf);
        }
        hdr.len = (uint32_t)(len >= 0 ? len : 0);
        if (maxb > 0 && hdr.len >= maxb) hdr.len = maxb - 1U;
        if (maxb == 0) hdr.len = 0U;
        hdr.size = sz;
        hdr.type = ty;
        memcpy(r->h2c_buf, &hdr, sizeof(hdr));
        ugpu_host_reply(r, 0, r->h2c_buf, (uint32_t)sizeof(hdr) + hdr.len + 1U, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_BUFFER_DATA: {
        struct { uint32_t target; uint32_t usage; int64_t size; uint32_t has_data; uint32_t data_len; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.BufferData && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            const void *dp = NULL;
            if (req.size < 0) {
                err = -EINVAL;
            } else if (req.has_data) {
                uint64_t avail_src = (flags & UGPU_FLAG_BULK)
                    ? (uint64_t)r->bulk_cap
                    : (uint64_t)(plen - (uint32_t)sizeof(req));
                if ((uint64_t)req.size > avail_src) {
                    err = -EINVAL;
                } else if (req.size > 0) {
                    dp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                }
            }
            if (err == 0) {
                g_gl.BufferData(req.target, (GLsizeiptr)req.size, dp, req.usage);
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_BUFFER_SUB_DATA: {
        struct { uint32_t target; uint32_t pad; int64_t offset; int64_t size; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.BufferSubData && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            uint64_t avail_src = (flags & UGPU_FLAG_BULK)
                ? (uint64_t)r->bulk_cap
                : (uint64_t)(plen - (uint32_t)sizeof(req));
            if (req.offset < 0 || req.size < 0 || (uint64_t)req.size > avail_src) {
                err = -EINVAL;
            } else if (req.size > 0) {
                const void *dp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                g_gl.BufferSubData(req.target, (GLintptr)req.offset, (GLsizeiptr)req.size, dp);
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_BUFFER_SUB_DATA: {
        struct { uint32_t target; uint32_t pad; int64_t offset; int64_t size; } req = {0};
        if (plen >= sizeof(req)) memcpy(&req, payload, sizeof(req));
        uint32_t want = 0;
        if (req.offset >= 0 && req.size > 0) {
            uint64_t w64 = (uint64_t)req.size;
            if (w64 > (uint64_t)r->h2c_cap) w64 = (uint64_t)r->h2c_cap;
            want = (uint32_t)w64;
        }
        if (g_gl.MapBufferRange && g_gl.UnmapBuffer && th->cur_ctx_id && want > 0) {
            void *p = g_gl.MapBufferRange(req.target, (GLintptr)req.offset, (GLsizeiptr)want, GL_MAP_READ_BIT);
            if (p) {
                memcpy(r->h2c_buf, p, want);
                g_gl.UnmapBuffer(req.target);
                ugpu_host_reply(r, 0, r->h2c_buf, want, NULL, 0);
                return 0;
            }
        }
        ugpu_host_reply(r, -EIO, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_TEX_IMAGE_2D: {
        struct {
            uint32_t target; int32_t level; int32_t internalformat;
            int32_t width; int32_t height; int32_t border;
            uint32_t format; uint32_t type; uint32_t has_data; uint32_t pbo_mode; uint64_t pbo_off;
        } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.TexImage2D && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            const void *dp = NULL;
            if (req.pbo_mode) {
                if (!host_has_bound_buffer(th, 0x88EFU /* GL_PIXEL_UNPACK_BUFFER_BINDING */)) {
                    err = -EINVAL;
                } else {
                    dp = (const void *)(uintptr_t)req.pbo_off;
                }
            } else if (req.has_data) {
                ugpu_host_ctx_t *ctx = get_cur_ctx(th);
                if (!ctx) {
                    err = -EINVAL;
                } else {
                    uint64_t avail_src = (flags & UGPU_FLAG_BULK)
                        ? (uint64_t)r->bulk_cap
                        : (uint64_t)(plen - (uint32_t)sizeof(req));
                    uint64_t needed = 0ULL;
                    int ok = host_gl_image_bytes_checked(
                        req.width, req.height, 1, req.format, req.type,
                        ctx->unpack_align,
                        (th->gl_major >= 3) ? ctx->unpack_row_len : 0,
                        (th->gl_major >= 3) ? ctx->unpack_skip_rows : 0,
                        (th->gl_major >= 3) ? ctx->unpack_skip_pixels : 0,
                        0, 0, &needed);
                    if (!ok || needed > avail_src) {
                        err = -EINVAL;
                    } else if (needed > 0ULL) {
                        dp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                    }
                }
            }
            if (err == 0) {
                g_gl.TexImage2D(req.target, req.level, req.internalformat, req.width, req.height,
                                req.border, req.format, req.type, dp);
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_TEX_SUB_IMAGE_2D: {
        struct {
            uint32_t target; int32_t level; int32_t xoff; int32_t yoff;
            int32_t width; int32_t height; uint32_t format; uint32_t type;
            uint32_t has_data; uint32_t pbo_mode; uint64_t pbo_off;
        } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.TexSubImage2D && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            const void *dp = NULL;
            if (req.pbo_mode) {
                if (!host_has_bound_buffer(th, 0x88EFU /* GL_PIXEL_UNPACK_BUFFER_BINDING */)) {
                    err = -EINVAL;
                } else {
                    dp = (const void *)(uintptr_t)req.pbo_off;
                }
            } else if (req.has_data) {
                ugpu_host_ctx_t *ctx = get_cur_ctx(th);
                if (!ctx) {
                    err = -EINVAL;
                } else {
                    uint64_t avail_src = (flags & UGPU_FLAG_BULK)
                        ? (uint64_t)r->bulk_cap
                        : (uint64_t)(plen - (uint32_t)sizeof(req));
                    uint64_t needed = 0ULL;
                    int ok = host_gl_image_bytes_checked(
                        req.width, req.height, 1, req.format, req.type,
                        ctx->unpack_align,
                        (th->gl_major >= 3) ? ctx->unpack_row_len : 0,
                        (th->gl_major >= 3) ? ctx->unpack_skip_rows : 0,
                        (th->gl_major >= 3) ? ctx->unpack_skip_pixels : 0,
                        0, 0, &needed);
                    if (!ok || needed > avail_src) {
                        err = -EINVAL;
                    } else if (needed > 0ULL) {
                        dp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                    } else {
                        err = 1; /* 0x0 sub-upload: safe no-op without passing NULL */
                    }
                }
            } else {
                err = -EINVAL;
            }
            if (err == 0) {
                g_gl.TexSubImage2D(req.target, req.level, req.xoff, req.yoff, req.width, req.height,
                                   req.format, req.type, dp);
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err < 0 ? err : 0, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_TEX_IMAGE_3D: {
        struct {
            uint32_t target; int32_t level; int32_t internalformat;
            int32_t width; int32_t height; int32_t depth; int32_t border;
            uint32_t format; uint32_t type; uint32_t has_data; uint32_t pbo_mode; uint32_t pad; uint64_t pbo_off;
        } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.TexImage3D && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            const void *dp = NULL;
            if (req.pbo_mode) {
                if (!host_has_bound_buffer(th, 0x88EFU /* GL_PIXEL_UNPACK_BUFFER_BINDING */)) {
                    err = -EINVAL;
                } else {
                    dp = (const void *)(uintptr_t)req.pbo_off;
                }
            } else if (req.has_data) {
                ugpu_host_ctx_t *ctx = get_cur_ctx(th);
                if (!ctx) {
                    err = -EINVAL;
                } else {
                    uint64_t avail_src = (flags & UGPU_FLAG_BULK)
                        ? (uint64_t)r->bulk_cap
                        : (uint64_t)(plen - (uint32_t)sizeof(req));
                    uint64_t needed = 0ULL;
                    int ok = host_gl_image_bytes_checked(
                        req.width, req.height, req.depth, req.format, req.type,
                        ctx->unpack_align,
                        (th->gl_major >= 3) ? ctx->unpack_row_len : 0,
                        (th->gl_major >= 3) ? ctx->unpack_skip_rows : 0,
                        (th->gl_major >= 3) ? ctx->unpack_skip_pixels : 0,
                        (th->gl_major >= 3) ? ctx->unpack_img_height : 0,
                        (th->gl_major >= 3) ? ctx->unpack_skip_images : 0,
                        &needed);
                    if (!ok || needed > avail_src) {
                        err = -EINVAL;
                    } else if (needed > 0ULL) {
                        dp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                    }
                }
            }
            if (err == 0) {
                g_gl.TexImage3D(req.target, req.level, req.internalformat, req.width, req.height, req.depth,
                                req.border, req.format, req.type, dp);
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_TEX_SUB_IMAGE_3D: {
        struct {
            uint32_t target; int32_t level; int32_t xoff; int32_t yoff; int32_t zoff;
            int32_t width; int32_t height; int32_t depth; uint32_t format; uint32_t type;
            uint32_t has_data; uint32_t pbo_mode; uint64_t pbo_off;
        } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.TexSubImage3D && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            const void *dp = NULL;
            if (req.pbo_mode) {
                if (!host_has_bound_buffer(th, 0x88EFU /* GL_PIXEL_UNPACK_BUFFER_BINDING */)) {
                    err = -EINVAL;
                } else {
                    dp = (const void *)(uintptr_t)req.pbo_off;
                }
            } else if (req.has_data) {
                ugpu_host_ctx_t *ctx = get_cur_ctx(th);
                if (!ctx) {
                    err = -EINVAL;
                } else {
                    uint64_t avail_src = (flags & UGPU_FLAG_BULK)
                        ? (uint64_t)r->bulk_cap
                        : (uint64_t)(plen - (uint32_t)sizeof(req));
                    uint64_t needed = 0ULL;
                    int ok = host_gl_image_bytes_checked(
                        req.width, req.height, req.depth, req.format, req.type,
                        ctx->unpack_align,
                        (th->gl_major >= 3) ? ctx->unpack_row_len : 0,
                        (th->gl_major >= 3) ? ctx->unpack_skip_rows : 0,
                        (th->gl_major >= 3) ? ctx->unpack_skip_pixels : 0,
                        (th->gl_major >= 3) ? ctx->unpack_img_height : 0,
                        (th->gl_major >= 3) ? ctx->unpack_skip_images : 0,
                        &needed);
                    if (!ok || needed > avail_src) {
                        err = -EINVAL;
                    } else if (needed > 0ULL) {
                        dp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                    } else {
                        err = 1;
                    }
                }
            } else {
                err = -EINVAL;
            }
            if (err == 0) {
                g_gl.TexSubImage3D(req.target, req.level, req.xoff, req.yoff, req.zoff,
                                   req.width, req.height, req.depth, req.format, req.type, dp);
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err < 0 ? err : 0, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_COMPRESSED_TEX_2D: {
        struct {
            uint32_t target; int32_t level; uint32_t internalformat;
            int32_t width; int32_t height; int32_t border; int32_t imageSize;
            uint32_t has_data; uint32_t pbo_mode; uint32_t pad; uint64_t pbo_off;
        } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.CompressedTexImage2D && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            const void *dp = NULL;
            if (req.pbo_mode) {
                if (!host_has_bound_buffer(th, 0x88EFU /* GL_PIXEL_UNPACK_BUFFER_BINDING */)) {
                    err = -EINVAL;
                } else {
                    dp = (const void *)(uintptr_t)req.pbo_off;
                }
            } else if (req.has_data) {
                uint64_t avail_src = (flags & UGPU_FLAG_BULK)
                    ? (uint64_t)r->bulk_cap
                    : (uint64_t)(plen - (uint32_t)sizeof(req));
                if (req.imageSize < 0 || (uint64_t)req.imageSize > avail_src) {
                    err = -EINVAL;
                } else if (req.imageSize > 0) {
                    dp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                }
            } else if (req.imageSize < 0) {
                err = -EINVAL;
            }
            if (err == 0) {
                g_gl.CompressedTexImage2D(req.target, req.level, req.internalformat, req.width, req.height,
                                          req.border, req.imageSize, dp);
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_COMPRESSED_TEX_SUB_2D: {
        struct {
            uint32_t target; int32_t level; int32_t xoff; int32_t yoff;
            int32_t width; int32_t height; uint32_t format; int32_t imageSize;
            uint32_t has_data; uint32_t pbo_mode; uint64_t pbo_off;
        } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.CompressedTexSubImage2D && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            const void *dp = NULL;
            if (req.pbo_mode) {
                if (!host_has_bound_buffer(th, 0x88EFU /* GL_PIXEL_UNPACK_BUFFER_BINDING */)) {
                    err = -EINVAL;
                } else {
                    dp = (const void *)(uintptr_t)req.pbo_off;
                }
            } else if (req.has_data) {
                uint64_t avail_src = (flags & UGPU_FLAG_BULK)
                    ? (uint64_t)r->bulk_cap
                    : (uint64_t)(plen - (uint32_t)sizeof(req));
                if (req.imageSize < 0 || (uint64_t)req.imageSize > avail_src) {
                    err = -EINVAL;
                } else if (req.imageSize > 0) {
                    dp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                } else {
                    err = 1;
                }
            } else {
                err = -EINVAL;
            }
            if (err == 0) {
                g_gl.CompressedTexSubImage2D(req.target, req.level, req.xoff, req.yoff, req.width, req.height,
                                             req.format, req.imageSize, dp);
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err < 0 ? err : 0, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_COMPRESSED_TEX_3D: {
        struct {
            uint32_t target; int32_t level; uint32_t internalformat;
            int32_t width; int32_t height; int32_t depth; int32_t border; int32_t imageSize;
            uint32_t has_data; uint32_t pbo_mode; uint64_t pbo_off;
        } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.CompressedTexImage3D && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            const void *dp = NULL;
            if (req.pbo_mode) {
                if (!host_has_bound_buffer(th, 0x88EFU /* GL_PIXEL_UNPACK_BUFFER_BINDING */)) {
                    err = -EINVAL;
                } else {
                    dp = (const void *)(uintptr_t)req.pbo_off;
                }
            } else if (req.has_data) {
                uint64_t avail_src = (flags & UGPU_FLAG_BULK)
                    ? (uint64_t)r->bulk_cap
                    : (uint64_t)(plen - (uint32_t)sizeof(req));
                if (req.imageSize < 0 || (uint64_t)req.imageSize > avail_src) {
                    err = -EINVAL;
                } else if (req.imageSize > 0) {
                    dp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                }
            } else if (req.imageSize < 0) {
                err = -EINVAL;
            }
            if (err == 0) {
                g_gl.CompressedTexImage3D(req.target, req.level, req.internalformat, req.width, req.height,
                                          req.depth, req.border, req.imageSize, dp);
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_COMPRESSED_TEX_SUB_3D: {
        struct {
            uint32_t target; int32_t level; int32_t xoff; int32_t yoff; int32_t zoff;
            int32_t width; int32_t height; int32_t depth; uint32_t format; int32_t imageSize;
            uint32_t has_data; uint32_t pbo_mode; uint64_t pbo_off;
        } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.CompressedTexSubImage3D && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            const void *dp = NULL;
            if (req.pbo_mode) {
                if (!host_has_bound_buffer(th, 0x88EFU /* GL_PIXEL_UNPACK_BUFFER_BINDING */)) {
                    err = -EINVAL;
                } else {
                    dp = (const void *)(uintptr_t)req.pbo_off;
                }
            } else if (req.has_data) {
                uint64_t avail_src = (flags & UGPU_FLAG_BULK)
                    ? (uint64_t)r->bulk_cap
                    : (uint64_t)(plen - (uint32_t)sizeof(req));
                if (req.imageSize < 0 || (uint64_t)req.imageSize > avail_src) {
                    err = -EINVAL;
                } else if (req.imageSize > 0) {
                    dp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                } else {
                    err = 1;
                }
            } else {
                err = -EINVAL;
            }
            if (err == 0) {
                g_gl.CompressedTexSubImage3D(req.target, req.level, req.xoff, req.yoff, req.zoff,
                                             req.width, req.height, req.depth, req.format, req.imageSize, dp);
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err < 0 ? err : 0, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_READ_PIXELS: {
        struct {
            int32_t x; int32_t y; int32_t width; int32_t height;
            uint32_t format; uint32_t type; uint32_t byte_len; uint32_t pbo_mode; uint64_t pbo_off;
        } req = {0};
        if (plen < sizeof(req)) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        memcpy(&req, payload, sizeof(req));
        if (req.pbo_mode) {
            if (!host_has_bound_buffer(th, 0x88EDU /* GL_PIXEL_PACK_BUFFER_BINDING */)) {
                ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
                return 0;
            }
            if (g_gl.ReadPixels && th->cur_ctx_id)
                g_gl.ReadPixels(req.x, req.y, req.width, req.height, req.format, req.type, (void *)(uintptr_t)req.pbo_off);
            ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
            return 0;
        }
        ugpu_host_ctx_t *ctx = get_cur_ctx(th);
        uint64_t avail_dst = (flags & UGPU_FLAG_BULK) ? (uint64_t)r->bulk_cap : (uint64_t)r->h2c_cap;
        uint64_t needed = 0ULL;
        int ok = ctx ? host_gl_image_bytes_checked(
            req.width, req.height, 1, req.format, req.type,
            ctx->pack_align,
            (th->gl_major >= 3) ? ctx->pack_row_len : 0,
            (th->gl_major >= 3) ? ctx->pack_skip_rows : 0,
            (th->gl_major >= 3) ? ctx->pack_skip_pixels : 0,
            0, 0, &needed) : 0;
        if (!ok || needed > avail_dst) {
            uint32_t zero = 0U;
            if (flags & UGPU_FLAG_BULK)
                ugpu_host_reply(r, -EINVAL, &zero, sizeof(zero), NULL, 0);
            else
                ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t blen = req.byte_len;
        if ((uint64_t)blen > avail_dst) blen = (uint32_t)avail_dst;
        if (flags & UGPU_FLAG_BULK) {
            if (needed > 0ULL && g_gl.ReadPixels && th->cur_ctx_id)
                g_gl.ReadPixels(req.x, req.y, req.width, req.height, req.format, req.type, r->bulk_buf);
            ugpu_host_reply(r, 0, &blen, sizeof(blen), NULL, 0);
        } else {
            if (needed > 0ULL && g_gl.ReadPixels && th->cur_ctx_id)
                g_gl.ReadPixels(req.x, req.y, req.width, req.height, req.format, req.type, r->h2c_buf);
            ugpu_host_reply(r, 0, r->h2c_buf, blen, NULL, 0);
        }
        return 0;
    }

    case UGPU_OP_GL_BIND_FRAMEBUFFER: {
        uint32_t a[2] = {0, 0}; /* target, guest_fbo */
        if (plen >= 8 && g_gl.BindFramebuffer && th->cur_ctx_id) {
            memcpy(a, payload, 8);
            if (a[0] == GL_FRAMEBUFFER) {
                th->guest_draw_fbo = a[1];
                th->guest_read_fbo = a[1];
                if (a[1] == 0 && th->cur_draw_surf_id != th->cur_read_surf_id && th->gl_major >= 3) {
                    g_gl.BindFramebuffer(GL_DRAW_FRAMEBUFFER, ugpu_host_resolve_fbo(th, GL_DRAW_FRAMEBUFFER, 0));
                    g_gl.BindFramebuffer(GL_READ_FRAMEBUFFER, ugpu_host_resolve_fbo(th, GL_READ_FRAMEBUFFER, 0));
                } else {
                    g_gl.BindFramebuffer(GL_FRAMEBUFFER, ugpu_host_resolve_fbo(th, GL_FRAMEBUFFER, a[1]));
                }
            } else if (a[0] == GL_DRAW_FRAMEBUFFER) {
                th->guest_draw_fbo = a[1];
                g_gl.BindFramebuffer(GL_DRAW_FRAMEBUFFER, ugpu_host_resolve_fbo(th, GL_DRAW_FRAMEBUFFER, a[1]));
            } else if (a[0] == GL_READ_FRAMEBUFFER) {
                th->guest_read_fbo = a[1];
                g_gl.BindFramebuffer(GL_READ_FRAMEBUFFER, ugpu_host_resolve_fbo(th, GL_READ_FRAMEBUFFER, a[1]));
            } else {
                g_gl.BindFramebuffer(a[0], a[1]);
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_CHECK_FBO_STATUS: {
        uint32_t target = GL_FRAMEBUFFER;
        if (plen >= 4) memcpy(&target, payload, 4);
        GLenum st = GL_FRAMEBUFFER_COMPLETE;
        if (g_gl.CheckFramebufferStatus && th->cur_ctx_id) {
            st = g_gl.CheckFramebufferStatus(target);
            if (st != GL_FRAMEBUFFER_COMPLETE && getenv("UPROOT_GPU_DEBUG")) {
                GLint draw_f = 0, read_f = 0, obj_t = 0, obj_n = 0;
                g_gl.GetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING, &draw_f);
                g_gl.GetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &read_f);
                if (g_gl.GetFramebufferAttachmentParameteriv) {
                    g_gl.GetFramebufferAttachmentParameteriv(target, GL_COLOR_ATTACHMENT0, 0x8CD0, &obj_t);
                    g_gl.GetFramebufferAttachmentParameteriv(target, GL_COLOR_ATTACHMENT0, 0x8CD1, &obj_n);
                }
                fprintf(stderr, "[uproot-gpud] CheckFBO(0x%x)=0x%x guest_fbo=%u/%u host_fbo=%d/%d att0_type=0x%x att0_name=%d\n",
                        target, st, th->guest_draw_fbo, th->guest_read_fbo, draw_f, read_f, obj_t, obj_n);
            }
        }
        ugpu_host_reply(r, 0, &st, sizeof(st), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_VERTEX_ATTRIB_PTR: {
        struct { uint32_t index; int32_t size; uint32_t type; uint32_t normalized; int32_t stride; uint32_t pad; uint64_t offset; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.VertexAttribPointer && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            if (!host_has_bound_buffer(th, GL_ARRAY_BUFFER_BINDING)) {
                err = -EINVAL;
            } else {
                g_gl.VertexAttribPointer(req.index, req.size, req.type, (GLboolean)req.normalized, req.stride, (const void *)(uintptr_t)req.offset);
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_VERTEX_ATTRIB_IPTR: {
        struct { uint32_t index; int32_t size; uint32_t type; int32_t stride; uint64_t offset; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.VertexAttribIPointer && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            if (!host_has_bound_buffer(th, GL_ARRAY_BUFFER_BINDING)) {
                err = -EINVAL;
            } else {
                g_gl.VertexAttribIPointer(req.index, req.size, req.type, req.stride, (const void *)(uintptr_t)req.offset);
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_SCRATCH_CLIENT_ARRAYS: {
        /*
         * Header:
         *   uint32_t num_attribs;
         *   uint32_t vbo_bytes;
         *   uint32_t ibo_bytes;
         *   uint32_t draw_op;     (0=none, 1=DrawArrays, 2=DrawElements, 3=DrawArraysInst, 4=DrawElementsInst, 5=DrawRangeElements)
         *   uint32_t draw_mode;
         *   int32_t  draw_first_or_start;
         *   int32_t  draw_count;
         *   uint32_t draw_type_or_inst;
         *   uint32_t draw_end_or_inst;
         *   uint32_t pad;
         *   attrib_desc[num_attribs]: { uint32_t index; int32_t size; uint32_t type; uint32_t norm; uint32_t is_int; int32_t stride; uint32_t data_off; uint32_t pad; }
         *   raw bytes (in bulk_buf if UGPU_FLAG_BULK else right after descs): [vbo_bytes][ibo_bytes]
         */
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

        int err = 0;
        ugpu_host_ctx_t *ctx = get_cur_ctx(th);
        if (ctx && plen >= sizeof(scratch_hdr_t)) {
            scratch_hdr_t sh;
            memcpy(&sh, payload, sizeof(sh));
            const uint8_t *descs_p = payload + sizeof(sh);
            uint64_t descs_len64 = (uint64_t)sh.num_attribs * (uint64_t)sizeof(scratch_attr_t);
            uint64_t rem_inline = (uint64_t)(plen - (uint32_t)sizeof(sh));
            uint64_t total_raw64 = (uint64_t)sh.vbo_bytes + (uint64_t)sh.ibo_bytes;
            int bounds_ok = (sh.num_attribs <= 64U && descs_len64 <= rem_inline);
            if (bounds_ok) {
                uint64_t avail_raw = (flags & UGPU_FLAG_BULK)
                    ? (uint64_t)r->bulk_cap
                    : (rem_inline - descs_len64);
                if (total_raw64 > avail_raw) bounds_ok = 0;
            }
            if (!bounds_ok) {
                err = -EINVAL;
            } else {
                const uint8_t *raw = (flags & UGPU_FLAG_BULK) ? r->bulk_buf : (descs_p + (size_t)descs_len64);

                GLint prev_vbo = 0, prev_ibo = 0;
                g_gl.GetIntegerv(GL_ARRAY_BUFFER_BINDING, &prev_vbo);
                g_gl.GetIntegerv(GL_ELEMENT_ARRAY_BUFFER_BINDING, &prev_ibo);

                if (sh.vbo_bytes > 0) {
                    if (!ctx->scratch_vbo) g_gl.GenBuffers(1, &ctx->scratch_vbo);
                    if (ctx->scratch_vbo) {
                        g_gl.BindBuffer(GL_ARRAY_BUFFER, ctx->scratch_vbo);
                        if (sh.vbo_bytes > ctx->scratch_vbo_cap) {
                            g_gl.BufferData(GL_ARRAY_BUFFER, (GLsizeiptr)sh.vbo_bytes, raw, GL_STREAM_DRAW);
                            ctx->scratch_vbo_cap = sh.vbo_bytes;
                        } else {
                            g_gl.BufferSubData(GL_ARRAY_BUFFER, 0, (GLsizeiptr)sh.vbo_bytes, raw);
                        }
                        for (uint32_t i = 0; i < sh.num_attribs; i++) {
                            scratch_attr_t ad;
                            memcpy(&ad, descs_p + i * sizeof(ad), sizeof(ad));
                            if (ad.is_int && g_gl.VertexAttribIPointer) {
                                g_gl.VertexAttribIPointer(ad.index, ad.size, ad.type, ad.stride, (const void *)(uintptr_t)ad.data_off);
                            } else if (g_gl.VertexAttribPointer) {
                                g_gl.VertexAttribPointer(ad.index, ad.size, ad.type, (GLboolean)ad.norm, ad.stride, (const void *)(uintptr_t)ad.data_off);
                            }
                        }
                        g_gl.BindBuffer(GL_ARRAY_BUFFER, (GLuint)prev_vbo);
                    }
                }

                int bound_scratch_ibo = 0;
                if (sh.ibo_bytes > 0) {
                    if (!ctx->scratch_ibo) g_gl.GenBuffers(1, &ctx->scratch_ibo);
                    if (ctx->scratch_ibo) {
                        g_gl.BindBuffer(GL_ELEMENT_ARRAY_BUFFER, ctx->scratch_ibo);
                        if (sh.ibo_bytes > ctx->scratch_ibo_cap) {
                            g_gl.BufferData(GL_ELEMENT_ARRAY_BUFFER, (GLsizeiptr)sh.ibo_bytes, raw + sh.vbo_bytes, GL_STREAM_DRAW);
                            ctx->scratch_ibo_cap = sh.ibo_bytes;
                        } else {
                            g_gl.BufferSubData(GL_ELEMENT_ARRAY_BUFFER, 0, (GLsizeiptr)sh.ibo_bytes, raw + sh.vbo_bytes);
                        }
                        bound_scratch_ibo = 1;
                    }
                }

                int has_ibo = bound_scratch_ibo || (prev_ibo != 0);
                if (sh.draw_op == 1 && g_gl.DrawArrays) {
                    g_gl.DrawArrays(sh.draw_mode, sh.draw_a, sh.draw_count);
                } else if (sh.draw_op == 2 && g_gl.DrawElements) {
                    if (!has_ibo) err = -EINVAL;
                    else g_gl.DrawElements(sh.draw_mode, sh.draw_count, sh.draw_b, (const void *)(uintptr_t)(bound_scratch_ibo ? 0U : (uint32_t)sh.draw_a));
                } else if (sh.draw_op == 3 && g_gl.DrawArraysInstanced) {
                    g_gl.DrawArraysInstanced(sh.draw_mode, sh.draw_a, sh.draw_count, (GLsizei)sh.draw_b);
                } else if (sh.draw_op == 4 && g_gl.DrawElementsInstanced) {
                    if (!has_ibo) err = -EINVAL;
                    else g_gl.DrawElementsInstanced(sh.draw_mode, sh.draw_count, sh.draw_b, (const void *)(uintptr_t)(bound_scratch_ibo ? 0U : (uint32_t)sh.draw_a), (GLsizei)sh.draw_c);
                } else if (sh.draw_op == 5 && g_gl.DrawRangeElements) {
                    if (!has_ibo) err = -EINVAL;
                    else g_gl.DrawRangeElements(sh.draw_mode, (GLuint)sh.draw_a, sh.draw_c, sh.draw_count, sh.draw_b, (const void *)0);
                }

                if (bound_scratch_ibo) {
                    g_gl.BindBuffer(GL_ELEMENT_ARRAY_BUFFER, (GLuint)prev_ibo);
                }
            }
        } else if (plen < sizeof(scratch_hdr_t)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_DRAW_ELEMENTS: {
        struct { uint32_t mode; int32_t count; uint32_t type; uint32_t pad; uint64_t off; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.DrawElements && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            if (!host_has_bound_buffer(th, GL_ELEMENT_ARRAY_BUFFER_BINDING)) {
                err = -EINVAL;
            } else {
                g_gl.DrawElements(req.mode, req.count, req.type, (const void *)(uintptr_t)req.off);
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_DRAW_RANGE_ELEMENTS: {
        struct { uint32_t mode; uint32_t start; uint32_t end; int32_t count; uint32_t type; uint32_t pad; uint64_t off; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.DrawRangeElements && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            if (!host_has_bound_buffer(th, GL_ELEMENT_ARRAY_BUFFER_BINDING)) {
                err = -EINVAL;
            } else {
                g_gl.DrawRangeElements(req.mode, req.start, req.end, req.count, req.type, (const void *)(uintptr_t)req.off);
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_DRAW_ELEMENTS_INST: {
        struct { uint32_t mode; int32_t count; uint32_t type; int32_t inst; uint64_t off; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.DrawElementsInstanced && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            if (!host_has_bound_buffer(th, GL_ELEMENT_ARRAY_BUFFER_BINDING)) {
                err = -EINVAL;
            } else {
                g_gl.DrawElementsInstanced(req.mode, req.count, req.type, (const void *)(uintptr_t)req.off, req.inst);
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_UNIFORM_VEC: {
        struct { uint32_t kind; int32_t loc; int32_t count; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            uint64_t eb = host_gl_unif_vec_bytes(req.kind);
            uint64_t avail_src = (flags & UGPU_FLAG_BULK) ? (uint64_t)r->bulk_cap : (uint64_t)(plen - (uint32_t)sizeof(req));
            if (req.count < 0 || eb == 0ULL || (uint64_t)req.count > avail_src / eb) {
                err = -EINVAL;
            } else if (req.count > 0) {
                const void *vp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                switch (req.kind) {
                case UGPU_UNIF_1FV: if (g_gl.Uniform1fv) g_gl.Uniform1fv(req.loc, req.count, (const GLfloat *)vp); break;
                case UGPU_UNIF_2FV: if (g_gl.Uniform2fv) g_gl.Uniform2fv(req.loc, req.count, (const GLfloat *)vp); break;
                case UGPU_UNIF_3FV: if (g_gl.Uniform3fv) g_gl.Uniform3fv(req.loc, req.count, (const GLfloat *)vp); break;
                case UGPU_UNIF_4FV: if (g_gl.Uniform4fv) g_gl.Uniform4fv(req.loc, req.count, (const GLfloat *)vp); break;
                case UGPU_UNIF_1IV: if (g_gl.Uniform1iv) g_gl.Uniform1iv(req.loc, req.count, (const GLint *)vp); break;
                case UGPU_UNIF_2IV: if (g_gl.Uniform2iv) g_gl.Uniform2iv(req.loc, req.count, (const GLint *)vp); break;
                case UGPU_UNIF_3IV: if (g_gl.Uniform3iv) g_gl.Uniform3iv(req.loc, req.count, (const GLint *)vp); break;
                case UGPU_UNIF_4IV: if (g_gl.Uniform4iv) g_gl.Uniform4iv(req.loc, req.count, (const GLint *)vp); break;
                case UGPU_UNIF_1UIV: if (g_gl.Uniform1uiv) g_gl.Uniform1uiv(req.loc, req.count, (const GLuint *)vp); break;
                case UGPU_UNIF_2UIV: if (g_gl.Uniform2uiv) g_gl.Uniform2uiv(req.loc, req.count, (const GLuint *)vp); break;
                case UGPU_UNIF_3UIV: if (g_gl.Uniform3uiv) g_gl.Uniform3uiv(req.loc, req.count, (const GLuint *)vp); break;
                case UGPU_UNIF_4UIV: if (g_gl.Uniform4uiv) g_gl.Uniform4uiv(req.loc, req.count, (const GLuint *)vp); break;
                }
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_UNIFORM_MAT: {
        struct { uint32_t kind; int32_t loc; int32_t count; uint32_t transpose; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            uint64_t eb = host_gl_unif_mat_bytes(req.kind);
            uint64_t avail_src = (flags & UGPU_FLAG_BULK) ? (uint64_t)r->bulk_cap : (uint64_t)(plen - (uint32_t)sizeof(req));
            if (req.count < 0 || eb == 0ULL || (uint64_t)req.count > avail_src / eb) {
                err = -EINVAL;
            } else if (req.count > 0) {
                const GLfloat *vp = (flags & UGPU_FLAG_BULK) ? (const GLfloat *)r->bulk_buf : (const GLfloat *)(payload + sizeof(req));
                switch (req.kind) {
                case UGPU_UMAT_2FV:   if (g_gl.UniformMatrix2fv)   g_gl.UniformMatrix2fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                case UGPU_UMAT_3FV:   if (g_gl.UniformMatrix3fv)   g_gl.UniformMatrix3fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                case UGPU_UMAT_4FV:   if (g_gl.UniformMatrix4fv)   g_gl.UniformMatrix4fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                case UGPU_UMAT_2X3FV: if (g_gl.UniformMatrix2x3fv) g_gl.UniformMatrix2x3fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                case UGPU_UMAT_3X2FV: if (g_gl.UniformMatrix3x2fv) g_gl.UniformMatrix3x2fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                case UGPU_UMAT_2X4FV: if (g_gl.UniformMatrix2x4fv) g_gl.UniformMatrix2x4fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                case UGPU_UMAT_4X2FV: if (g_gl.UniformMatrix4x2fv) g_gl.UniformMatrix4x2fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                case UGPU_UMAT_3X4FV: if (g_gl.UniformMatrix3x4fv) g_gl.UniformMatrix3x4fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                case UGPU_UMAT_4X3FV: if (g_gl.UniformMatrix4x3fv) g_gl.UniformMatrix4x3fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                }
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_PROG_UNIFORM_VEC: {
        struct { uint32_t kind; uint32_t prog; int32_t loc; int32_t count; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            uint64_t eb = host_gl_unif_vec_bytes(req.kind);
            uint64_t avail_src = (flags & UGPU_FLAG_BULK) ? (uint64_t)r->bulk_cap : (uint64_t)(plen - (uint32_t)sizeof(req));
            if (req.count < 0 || eb == 0ULL || (uint64_t)req.count > avail_src / eb) {
                err = -EINVAL;
            } else if (req.count > 0) {
                const void *vp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                int handled = 1;
                switch (req.kind) {
                case UGPU_UNIF_1FV: if (g_gl.ProgramUniform1fv) g_gl.ProgramUniform1fv(req.prog, req.loc, req.count, (const GLfloat *)vp); else handled = 0; break;
                case UGPU_UNIF_2FV: if (g_gl.ProgramUniform2fv) g_gl.ProgramUniform2fv(req.prog, req.loc, req.count, (const GLfloat *)vp); else handled = 0; break;
                case UGPU_UNIF_3FV: if (g_gl.ProgramUniform3fv) g_gl.ProgramUniform3fv(req.prog, req.loc, req.count, (const GLfloat *)vp); else handled = 0; break;
                case UGPU_UNIF_4FV: if (g_gl.ProgramUniform4fv) g_gl.ProgramUniform4fv(req.prog, req.loc, req.count, (const GLfloat *)vp); else handled = 0; break;
                case UGPU_UNIF_1IV: if (g_gl.ProgramUniform1iv) g_gl.ProgramUniform1iv(req.prog, req.loc, req.count, (const GLint *)vp); else handled = 0; break;
                case UGPU_UNIF_2IV: if (g_gl.ProgramUniform2iv) g_gl.ProgramUniform2iv(req.prog, req.loc, req.count, (const GLint *)vp); else handled = 0; break;
                case UGPU_UNIF_3IV: if (g_gl.ProgramUniform3iv) g_gl.ProgramUniform3iv(req.prog, req.loc, req.count, (const GLint *)vp); else handled = 0; break;
                case UGPU_UNIF_4IV: if (g_gl.ProgramUniform4iv) g_gl.ProgramUniform4iv(req.prog, req.loc, req.count, (const GLint *)vp); else handled = 0; break;
                case UGPU_UNIF_1UIV: if (g_gl.ProgramUniform1uiv) g_gl.ProgramUniform1uiv(req.prog, req.loc, req.count, (const GLuint *)vp); else handled = 0; break;
                case UGPU_UNIF_2UIV: if (g_gl.ProgramUniform2uiv) g_gl.ProgramUniform2uiv(req.prog, req.loc, req.count, (const GLuint *)vp); else handled = 0; break;
                case UGPU_UNIF_3UIV: if (g_gl.ProgramUniform3uiv) g_gl.ProgramUniform3uiv(req.prog, req.loc, req.count, (const GLuint *)vp); else handled = 0; break;
                case UGPU_UNIF_4UIV: if (g_gl.ProgramUniform4uiv) g_gl.ProgramUniform4uiv(req.prog, req.loc, req.count, (const GLuint *)vp); else handled = 0; break;
                }
                if (!handled && g_gl.UseProgram && g_gl.GetIntegerv) {
                    GLint prev_p = 0;
                    g_gl.GetIntegerv(GL_CURRENT_PROGRAM, &prev_p);
                    if ((GLuint)prev_p != req.prog) g_gl.UseProgram(req.prog);
                    switch (req.kind) {
                    case UGPU_UNIF_1FV: if (g_gl.Uniform1fv) g_gl.Uniform1fv(req.loc, req.count, (const GLfloat *)vp); break;
                    case UGPU_UNIF_2FV: if (g_gl.Uniform2fv) g_gl.Uniform2fv(req.loc, req.count, (const GLfloat *)vp); break;
                    case UGPU_UNIF_3FV: if (g_gl.Uniform3fv) g_gl.Uniform3fv(req.loc, req.count, (const GLfloat *)vp); break;
                    case UGPU_UNIF_4FV: if (g_gl.Uniform4fv) g_gl.Uniform4fv(req.loc, req.count, (const GLfloat *)vp); break;
                    case UGPU_UNIF_1IV: if (g_gl.Uniform1iv) g_gl.Uniform1iv(req.loc, req.count, (const GLint *)vp); break;
                    case UGPU_UNIF_2IV: if (g_gl.Uniform2iv) g_gl.Uniform2iv(req.loc, req.count, (const GLint *)vp); break;
                    case UGPU_UNIF_3IV: if (g_gl.Uniform3iv) g_gl.Uniform3iv(req.loc, req.count, (const GLint *)vp); break;
                    case UGPU_UNIF_4IV: if (g_gl.Uniform4iv) g_gl.Uniform4iv(req.loc, req.count, (const GLint *)vp); break;
                    case UGPU_UNIF_1UIV: if (g_gl.Uniform1uiv) g_gl.Uniform1uiv(req.loc, req.count, (const GLuint *)vp); break;
                    case UGPU_UNIF_2UIV: if (g_gl.Uniform2uiv) g_gl.Uniform2uiv(req.loc, req.count, (const GLuint *)vp); break;
                    case UGPU_UNIF_3UIV: if (g_gl.Uniform3uiv) g_gl.Uniform3uiv(req.loc, req.count, (const GLuint *)vp); break;
                    case UGPU_UNIF_4UIV: if (g_gl.Uniform4uiv) g_gl.Uniform4uiv(req.loc, req.count, (const GLuint *)vp); break;
                    }
                    if ((GLuint)prev_p != req.prog) g_gl.UseProgram((GLuint)prev_p);
                }
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_PROG_UNIFORM_MAT: {
        struct { uint32_t kind; uint32_t prog; int32_t loc; int32_t count; uint32_t transpose; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            uint64_t eb = host_gl_unif_mat_bytes(req.kind);
            uint64_t avail_src = (flags & UGPU_FLAG_BULK) ? (uint64_t)r->bulk_cap : (uint64_t)(plen - (uint32_t)sizeof(req));
            if (req.count < 0 || eb == 0ULL || (uint64_t)req.count > avail_src / eb) {
                err = -EINVAL;
            } else if (req.count > 0) {
                const GLfloat *vp = (flags & UGPU_FLAG_BULK) ? (const GLfloat *)r->bulk_buf : (const GLfloat *)(payload + sizeof(req));
                int handled = 1;
                switch (req.kind) {
                case UGPU_UMAT_2FV:   if (g_gl.ProgramUniformMatrix2fv)   g_gl.ProgramUniformMatrix2fv(req.prog, req.loc, req.count, (GLboolean)req.transpose, vp); else handled = 0; break;
                case UGPU_UMAT_3FV:   if (g_gl.ProgramUniformMatrix3fv)   g_gl.ProgramUniformMatrix3fv(req.prog, req.loc, req.count, (GLboolean)req.transpose, vp); else handled = 0; break;
                case UGPU_UMAT_4FV:   if (g_gl.ProgramUniformMatrix4fv)   g_gl.ProgramUniformMatrix4fv(req.prog, req.loc, req.count, (GLboolean)req.transpose, vp); else handled = 0; break;
                case UGPU_UMAT_2X3FV: if (g_gl.ProgramUniformMatrix2x3fv) g_gl.ProgramUniformMatrix2x3fv(req.prog, req.loc, req.count, (GLboolean)req.transpose, vp); else handled = 0; break;
                case UGPU_UMAT_3X2FV: if (g_gl.ProgramUniformMatrix3x2fv) g_gl.ProgramUniformMatrix3x2fv(req.prog, req.loc, req.count, (GLboolean)req.transpose, vp); else handled = 0; break;
                case UGPU_UMAT_2X4FV: if (g_gl.ProgramUniformMatrix2x4fv) g_gl.ProgramUniformMatrix2x4fv(req.prog, req.loc, req.count, (GLboolean)req.transpose, vp); else handled = 0; break;
                case UGPU_UMAT_4X2FV: if (g_gl.ProgramUniformMatrix4x2fv) g_gl.ProgramUniformMatrix4x2fv(req.prog, req.loc, req.count, (GLboolean)req.transpose, vp); else handled = 0; break;
                case UGPU_UMAT_3X4FV: if (g_gl.ProgramUniformMatrix3x4fv) g_gl.ProgramUniformMatrix3x4fv(req.prog, req.loc, req.count, (GLboolean)req.transpose, vp); else handled = 0; break;
                case UGPU_UMAT_4X3FV: if (g_gl.ProgramUniformMatrix4x3fv) g_gl.ProgramUniformMatrix4x3fv(req.prog, req.loc, req.count, (GLboolean)req.transpose, vp); else handled = 0; break;
                }
                if (!handled && g_gl.UseProgram && g_gl.GetIntegerv) {
                    GLint prev_p = 0;
                    g_gl.GetIntegerv(GL_CURRENT_PROGRAM, &prev_p);
                    if ((GLuint)prev_p != req.prog) g_gl.UseProgram(req.prog);
                    switch (req.kind) {
                    case UGPU_UMAT_2FV:   if (g_gl.UniformMatrix2fv)   g_gl.UniformMatrix2fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                    case UGPU_UMAT_3FV:   if (g_gl.UniformMatrix3fv)   g_gl.UniformMatrix3fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                    case UGPU_UMAT_4FV:   if (g_gl.UniformMatrix4fv)   g_gl.UniformMatrix4fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                    case UGPU_UMAT_2X3FV: if (g_gl.UniformMatrix2x3fv) g_gl.UniformMatrix2x3fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                    case UGPU_UMAT_3X2FV: if (g_gl.UniformMatrix3x2fv) g_gl.UniformMatrix3x2fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                    case UGPU_UMAT_2X4FV: if (g_gl.UniformMatrix2x4fv) g_gl.UniformMatrix2x4fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                    case UGPU_UMAT_4X2FV: if (g_gl.UniformMatrix4x2fv) g_gl.UniformMatrix4x2fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                    case UGPU_UMAT_3X4FV: if (g_gl.UniformMatrix3x4fv) g_gl.UniformMatrix3x4fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                    case UGPU_UMAT_4X3FV: if (g_gl.UniformMatrix4x3fv) g_gl.UniformMatrix4x3fv(req.loc, req.count, (GLboolean)req.transpose, vp); break;
                    }
                    if ((GLuint)prev_p != req.prog) g_gl.UseProgram((GLuint)prev_p);
                }
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_READ_BUFFER: {
        if (plen >= 4 && g_gl.ReadBuffer && th->cur_ctx_id) {
            GLenum src = 0;
            memcpy(&src, payload, 4);
            if (th->guest_read_fbo == 0) src = remap_default_fbo_attachment(src);
            g_gl.ReadBuffer(src);
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_DRAW_ELEM_BASEV: {
        struct { uint32_t kind, mode; int32_t count; uint32_t type; uint32_t start, end; int32_t inst, basev; uint64_t off; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            if (!host_has_bound_buffer(th, GL_ELEMENT_ARRAY_BUFFER_BINDING)) {
                err = -EINVAL;
            } else if (req.kind == 1 && g_gl.DrawElementsBaseVertex) {
                g_gl.DrawElementsBaseVertex(req.mode, req.count, req.type, (const void *)(uintptr_t)req.off, req.basev);
            } else if (req.kind == 2 && g_gl.DrawRangeElementsBaseVertex) {
                g_gl.DrawRangeElementsBaseVertex(req.mode, req.start, req.end, req.count, req.type, (const void *)(uintptr_t)req.off, req.basev);
            } else if (req.kind == 3 && g_gl.DrawElementsInstancedBaseVertex) {
                g_gl.DrawElementsInstancedBaseVertex(req.mode, req.count, req.type, (const void *)(uintptr_t)req.off, req.inst, req.basev);
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_TEX_LEVEL_PARAM: {
        struct { uint32_t is_float, target; int32_t level; uint32_t pname; } req = {0};
        if (plen < sizeof(req)) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        memcpy(&req, payload, sizeof(req));
        uint32_t out[4] = {0, 0, 0, 0};
        if (th->cur_ctx_id) {
            if (req.is_float && g_gl.GetTexLevelParameterfv)
                g_gl.GetTexLevelParameterfv(req.target, req.level, req.pname, (GLfloat *)out);
            else if (!req.is_float && g_gl.GetTexLevelParameteriv)
                g_gl.GetTexLevelParameteriv(req.target, req.level, req.pname, (GLint *)out);
        }
        ugpu_host_reply(r, 0, &out[0], 4, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_UNIFORM_INDICES: {
        uint32_t hdr[2] = {0, 0}; /* prog, count */
        int err = 0;
        if (plen >= 8) memcpy(hdr, payload, 8);
        else err = -EINVAL;
        uint32_t cnt = hdr[1];
        if (cnt > 256U) {
            err = -EINVAL;
            cnt = 0U;
        }
        GLuint idxs[256];
        for (uint32_t i = 0; i < cnt; i++) idxs[i] = 0xFFFFFFFFU;
        if (err == 0 && cnt > 0U && g_gl.GetUniformIndices && th->cur_ctx_id) {
            const GLchar *ptrs[256];
            uint32_t pos = 8;
            uint32_t parsed = 0;
            while (parsed < cnt && pos < plen) {
                const uint8_t *nul = (const uint8_t *)memchr(payload + pos, '\0', (size_t)(plen - pos));
                if (!nul) break;
                ptrs[parsed++] = (const GLchar *)(payload + pos);
                pos = (uint32_t)(nul - payload) + 1U;
            }
            if (parsed == cnt) {
                g_gl.GetUniformIndices(hdr[0], (GLsizei)cnt, ptrs, idxs);
            } else {
                err = -EINVAL;
            }
        }
        ugpu_host_reply(r, err, idxs, cnt * 4U, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_DRAW_BUFFERS: {
        int err = 0;
        if (plen >= 4 && g_gl.DrawBuffers && th->cur_ctx_id) {
            uint32_t n = 0;
            memcpy(&n, payload, 4);
            if (n > 16U || (uint64_t)n > (uint64_t)(plen - 4U) / 4ULL) {
                err = -EINVAL;
            } else if (n > 0U) {
                GLenum bufs[16];
                memcpy(bufs, payload + 4, (size_t)n * sizeof(GLenum));
                if (th->guest_draw_fbo == 0) {
                    for (uint32_t i = 0; i < n; i++) bufs[i] = remap_default_fbo_attachment(bufs[i]);
                }
                g_gl.DrawBuffers((GLsizei)n, bufs);
            }
        } else if (plen < 4) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_INVALIDATE_FBO:
    case UGPU_OP_GL_INVALIDATE_SUB_FBO: {
        int err = 0;
        if (plen >= 8 && th->cur_ctx_id) {
            uint32_t target = 0, n = 0;
            memcpy(&target, payload, 4);
            memcpy(&n, payload + 4, 4);
            GLenum atts[16];
            if (op == UGPU_OP_GL_INVALIDATE_FBO) {
                if (n > 16U || (uint64_t)n > (uint64_t)(plen - 8U) / 4ULL) {
                    err = -EINVAL;
                } else if (g_gl.InvalidateFramebuffer && n > 0U) {
                    memcpy(atts, payload + 8, (size_t)n * 4U);
                    int is_def = (target == GL_READ_FRAMEBUFFER) ? (th->guest_read_fbo == 0) : (th->guest_draw_fbo == 0);
                    if (is_def) {
                        for (uint32_t i = 0; i < n; i++) atts[i] = remap_default_fbo_attachment(atts[i]);
                    }
                    g_gl.InvalidateFramebuffer(target, (GLsizei)n, atts);
                }
            } else {
                if (plen < 24U || n > 16U || (uint64_t)n > (uint64_t)(plen - 24U) / 4ULL) {
                    err = -EINVAL;
                } else if (g_gl.InvalidateSubFramebuffer && n > 0U) {
                    int32_t xywh[4];
                    memcpy(xywh, payload + 8, 16);
                    memcpy(atts, payload + 24, (size_t)n * 4U);
                    int is_def = (target == GL_READ_FRAMEBUFFER) ? (th->guest_read_fbo == 0) : (th->guest_draw_fbo == 0);
                    if (is_def) {
                        for (uint32_t i = 0; i < n; i++) atts[i] = remap_default_fbo_attachment(atts[i]);
                    }
                    g_gl.InvalidateSubFramebuffer(target, (GLsizei)n, atts, xywh[0], xywh[1], xywh[2], xywh[3]);
                }
            }
        } else if (plen < 8) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_CLEAR_BUFFER_FV: {
        struct { uint32_t buf; int32_t drawbuf; float v[4]; } req = {0};
        if (plen >= sizeof(req) && g_gl.ClearBufferfv && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            g_gl.ClearBufferfv(req.buf, req.drawbuf, req.v);
        }
        return 0;
    }
    case UGPU_OP_GL_CLEAR_BUFFER_IV: {
        struct { uint32_t buf; int32_t drawbuf; int32_t v[4]; } req = {0};
        if (plen >= sizeof(req) && g_gl.ClearBufferiv && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            g_gl.ClearBufferiv(req.buf, req.drawbuf, req.v);
        }
        return 0;
    }
    case UGPU_OP_GL_CLEAR_BUFFER_UIV: {
        struct { uint32_t buf; int32_t drawbuf; uint32_t v[4]; } req = {0};
        if (plen >= sizeof(req) && g_gl.ClearBufferuiv && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            g_gl.ClearBufferuiv(req.buf, req.drawbuf, req.v);
        }
        return 0;
    }

    case UGPU_OP_GL_GET_UNIFORM_BLOCK_IDX: {
        GLuint idx = GL_INVALID_INDEX;
        int err = 0;
        if (plen >= 5 && g_gl.GetUniformBlockIndex && th->cur_ctx_id) {
            const char *name = host_cstr_bounded(payload + 4, (size_t)(plen - 4U));
            if (!name) {
                err = -EINVAL;
            } else {
                uint32_t prog = 0; memcpy(&prog, payload, 4);
                idx = g_gl.GetUniformBlockIndex(prog, name);
            }
        } else if (plen < 5) {
            err = -EINVAL;
        }
        ugpu_host_reply(r, err, &idx, sizeof(idx), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_ACTIVE_UB_IV: {
        if (plen < 12U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[3] = {0, 0, 0};
        memcpy(a, payload, 12);
        if (a[2] == GL_UNIFORM_BLOCK_ACTIVE_UNIFORM_INDICES) {
            if (!g_gl.GetActiveUniformBlockiv || !th->cur_ctx_id) {
                ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
                return 0;
            }
            GLint n = 0;
            g_gl.GetActiveUniformBlockiv(a[0], a[1], GL_UNIFORM_BLOCK_ACTIVE_UNIFORMS, &n);
            if (n <= 0) {
                ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
                return 0;
            }
            uint32_t max_n = (uint32_t)(r->h2c_cap / sizeof(GLint));
            if ((uint64_t)n > (uint64_t)max_n) {
                ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
                return 0;
            }
            GLint sv[64];
            GLint *hv = NULL;
            GLint *dst = sv;
            if ((uint32_t)n > 64U) {
                hv = (GLint *)calloc((size_t)n, sizeof(GLint));
                if (!hv) {
                    ugpu_host_reply(r, -ENOMEM, NULL, 0, NULL, 0);
                    return 0;
                }
                dst = hv;
            } else {
                memset(sv, 0, sizeof(sv));
            }
            g_gl.GetActiveUniformBlockiv(a[0], a[1], a[2], dst);
            ugpu_host_reply(r, 0, dst, (uint32_t)n * (uint32_t)sizeof(GLint), NULL, 0);
            free(hv);
            return 0;
        }
        if (!gl_active_ub_scalar_pname(a[2])) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        GLint v[4] = {0, 0, 0, 0};
        if (g_gl.GetActiveUniformBlockiv && th->cur_ctx_id) {
            g_gl.GetActiveUniformBlockiv(a[0], a[1], a[2], v);
        }
        ugpu_host_reply(r, 0, &v[0], sizeof(GLint), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_ACTIVE_UB_NAME: {
        uint32_t a[3] = {0, 0, 0};
        if (plen >= 12) memcpy(a, payload, 12);
        uint32_t maxb = a[2] > 4096 ? 4096 : a[2];
        GLsizei len = 0;
        char *dst = (char *)r->h2c_buf + 4;
        if (maxb > 0) dst[0] = '\0';
        if (g_gl.GetActiveUniformBlockName && th->cur_ctx_id && maxb > 0)
            g_gl.GetActiveUniformBlockName(a[0], a[1], (GLsizei)maxb, &len, dst);
        uint32_t ulen = (uint32_t)(len >= 0 ? len : 0);
        if (maxb > 0 && ulen >= maxb) ulen = maxb - 1U;
        if (maxb == 0) ulen = 0U;
        memcpy(r->h2c_buf, &ulen, 4);
        ugpu_host_reply(r, 0, r->h2c_buf, 4U + ulen + 1U, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_FRAG_DATA_LOC: {
        GLint loc = -1;
        int err = 0;
        if (plen >= 5 && g_gl.GetFragDataLocation && th->cur_ctx_id) {
            const char *name = host_cstr_bounded(payload + 4, (size_t)(plen - 4U));
            if (!name) {
                err = -EINVAL;
            } else {
                uint32_t prog = 0; memcpy(&prog, payload, 4);
                loc = g_gl.GetFragDataLocation(prog, name);
            }
        } else if (plen < 5) {
            err = -EINVAL;
        }
        ugpu_host_reply(r, err, &loc, sizeof(loc), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_SHADER_PREC_FMT: {
        uint32_t a[2] = {0, 0};
        if (plen >= 8) memcpy(a, payload, 8);
        GLint out[3] = { 0, 0, 0 }; /* range[2], precision */
        if (g_gl.GetShaderPrecisionFormat && th->cur_ctx_id)
            g_gl.GetShaderPrecisionFormat(a[0], a[1], out, &out[2]);
        ugpu_host_reply(r, 0, out, sizeof(out), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_TEX_PARAM: {
        if (plen < 12U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[3] = {0, 0, 0}; /* is_float, target, pname */
        memcpy(a, payload, 12);
        if (a[2] == 0x9583U /* GL_TILING_TYPES_EXT */) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t out[16];
        memset(out, 0, sizeof(out));
        if (th->cur_ctx_id) {
            if (a[0] && g_gl.GetTexParameterfv) g_gl.GetTexParameterfv(a[1], a[2], (GLfloat *)out);
            else if (!a[0] && g_gl.GetTexParameteriv) g_gl.GetTexParameteriv(a[1], a[2], (GLint *)out);
        }
        ugpu_host_reply(r, 0, out, 4U * (uint32_t)sizeof(uint32_t), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_TEX_PARAM_V: {
        struct { uint32_t is_float; uint32_t target; uint32_t pname; uint32_t vals[4]; } req = {0};
        if (plen >= sizeof(req) && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            if (req.is_float && g_gl.TexParameterfv) g_gl.TexParameterfv(req.target, req.pname, (const GLfloat *)req.vals);
            else if (!req.is_float && g_gl.TexParameteriv) g_gl.TexParameteriv(req.target, req.pname, (const GLint *)req.vals);
        }
        return 0;
    }

    case UGPU_OP_GL_SAMPLER_PARAM_V: {
        struct { uint32_t is_float; uint32_t sampler; uint32_t pname; uint32_t vals[4]; } req = {0};
        if (plen >= sizeof(req) && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            if (req.is_float && g_gl.SamplerParameterfv) g_gl.SamplerParameterfv(req.sampler, req.pname, (const GLfloat *)req.vals);
            else if (!req.is_float && g_gl.SamplerParameteriv) g_gl.SamplerParameteriv(req.sampler, req.pname, (const GLint *)req.vals);
        }
        return 0;
    }

    case UGPU_OP_GL_GET_SAMPLER_PARAM: {
        if (plen < 12U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[3] = {0, 0, 0};
        memcpy(a, payload, 12);
        uint32_t out[16];
        memset(out, 0, sizeof(out));
        if (th->cur_ctx_id) {
            if (a[0] && g_gl.GetSamplerParameterfv) g_gl.GetSamplerParameterfv(a[1], a[2], (GLfloat *)out);
            else if (!a[0] && g_gl.GetSamplerParameteriv) g_gl.GetSamplerParameteriv(a[1], a[2], (GLint *)out);
        }
        ugpu_host_reply(r, 0, out, 4U * (uint32_t)sizeof(uint32_t), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_BUFFER_PARAM: {
        if (plen < 12U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[3] = {0, 0, 0}; /* is64, target, pname */
        memcpy(a, payload, 12);
        int64_t v[4] = {0, 0, 0, 0};
        if (th->cur_ctx_id) {
            if (a[0] && g_gl.GetBufferParameteri64v) g_gl.GetBufferParameteri64v(a[1], a[2], v);
            else if (g_gl.GetBufferParameteriv) { GLint iv[4] = {0, 0, 0, 0}; g_gl.GetBufferParameteriv(a[1], a[2], iv); v[0] = iv[0]; }
        }
        ugpu_host_reply(r, 0, &v[0], sizeof(int64_t), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_FBO_ATTACH_PARAM: {
        if (plen < 12U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[3] = {0, 0, 0};
        memcpy(a, payload, 12);
        GLint v[4] = {0, 0, 0, 0};
        if (g_gl.GetFramebufferAttachmentParameteriv && th->cur_ctx_id) {
            GLenum att = a[1];
            int is_def = (a[0] == GL_READ_FRAMEBUFFER) ? (th->guest_read_fbo == 0) : (th->guest_draw_fbo == 0);
            if (is_def) att = remap_default_fbo_attachment(att);
            g_gl.GetFramebufferAttachmentParameteriv(a[0], att, a[2], v);
        }
        ugpu_host_reply(r, 0, &v[0], sizeof(GLint), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_RBO_PARAM: {
        if (plen < 8U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[2] = {0, 0};
        memcpy(a, payload, 8);
        GLint v[4] = {0, 0, 0, 0};
        if (g_gl.GetRenderbufferParameteriv && th->cur_ctx_id)
            g_gl.GetRenderbufferParameteriv(a[0], a[1], v);
        ugpu_host_reply(r, 0, &v[0], sizeof(GLint), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_VERTEX_ATTRIB: {
        if (plen < 12U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[3] = {0, 0, 0}; /* kind(0=iv,1=fv,2=Iiv,3=Iuiv), index, pname */
        memcpy(a, payload, 12);
        uint32_t out[4] = {0, 0, 0, 0};
        if (th->cur_ctx_id) {
            if (a[0] == 0 && g_gl.GetVertexAttribiv) g_gl.GetVertexAttribiv(a[1], a[2], (GLint *)out);
            else if (a[0] == 1 && g_gl.GetVertexAttribfv) g_gl.GetVertexAttribfv(a[1], a[2], (GLfloat *)out);
            else if (a[0] == 2 && g_gl.GetVertexAttribIiv) g_gl.GetVertexAttribIiv(a[1], a[2], (GLint *)out);
            else if (a[0] == 3 && g_gl.GetVertexAttribIuiv) g_gl.GetVertexAttribIuiv(a[1], a[2], (GLuint *)out);
        }
        ugpu_host_reply(r, 0, out, sizeof(out), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_UNIFORM_VAL: {
        if (plen < 12U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[3] = {0, 0, 0}; /* kind(0=fv,1=iv,2=uiv), prog, loc */
        memcpy(a, payload, 12);
        uint32_t out[16] = {0};
        uint32_t comps = 1;
        if (th->cur_ctx_id) {
            if (g_gl.GetProgramiv && g_gl.GetActiveUniform && g_gl.GetUniformLocation) {
                GLint nu = 0;
                g_gl.GetProgramiv(a[1], GL_ACTIVE_UNIFORMS, &nu);
                for (GLint i = 0; i < nu && i < 512; i++) {
                    char uname[256];
                    GLsizei ulen = 0; GLint usz = 0; GLenum utype = 0;
                    g_gl.GetActiveUniform(a[1], (GLuint)i, (GLsizei)sizeof(uname), &ulen, &usz, &utype, uname);
                    if (ulen <= 0) continue;
                    GLint base_loc = g_gl.GetUniformLocation(a[1], uname);
                    if (base_loc >= 0 && (GLint)a[2] >= base_loc && (GLint)a[2] < base_loc + (usz > 0 ? usz : 1)) {
                        switch (utype) {
                        case GL_FLOAT_VEC2: case GL_INT_VEC2: case GL_UNSIGNED_INT_VEC2: case GL_BOOL_VEC2: comps = 2; break;
                        case GL_FLOAT_VEC3: case GL_INT_VEC3: case GL_UNSIGNED_INT_VEC3: case GL_BOOL_VEC3: comps = 3; break;
                        case GL_FLOAT_VEC4: case GL_INT_VEC4: case GL_UNSIGNED_INT_VEC4: case GL_BOOL_VEC4:
                        case GL_FLOAT_MAT2: comps = 4; break;
                        case GL_FLOAT_MAT2x3: case GL_FLOAT_MAT3x2: comps = 6; break;
                        case GL_FLOAT_MAT2x4: case GL_FLOAT_MAT4x2: comps = 8; break;
                        case GL_FLOAT_MAT3: comps = 9; break;
                        case GL_FLOAT_MAT3x4: case GL_FLOAT_MAT4x3: comps = 12; break;
                        case GL_FLOAT_MAT4: comps = 16; break;
                        default: comps = 1; break;
                        }
                        break;
                    }
                }
            }
            if (a[0] == 0 && g_gl.GetUniformfv) g_gl.GetUniformfv(a[1], (GLint)a[2], (GLfloat *)out);
            else if (a[0] == 1 && g_gl.GetUniformiv) g_gl.GetUniformiv(a[1], (GLint)a[2], (GLint *)out);
            else if (a[0] == 2 && g_gl.GetUniformuiv) g_gl.GetUniformuiv(a[1], (GLint)a[2], (GLuint *)out);
        }
        ugpu_host_reply(r, 0, out, comps * 4U, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_FENCE_SYNC: {
        uint32_t a[2] = {0, 0};
        if (plen >= 8) memcpy(a, payload, 8);
        uint32_t hid = 0;
        if (g_gl.FenceSync && th->cur_ctx_id) {
            GLsync s = g_gl.FenceSync(a[0], a[1]);
            if (s) {
                /* Flush immediately so cross-thread shared-context glWaitSync/glClientWaitSync
                 * never races against an async glFlush still queued on the producer's 1:1 ring. */
                if (g_gl.Flush) g_gl.Flush();
                pthread_mutex_lock(&g_reg_mtx);
                for (int i = 1; i < UGPU_MAX_SYNC; i++) {
                    if (!g_gl_syncs[i]) {
                        g_gl_syncs[i] = s;
                        g_gl_sync_pids[i] = th->peer_pid;
                        hid = (uint32_t)i;
                        break;
                    }
                }
                pthread_mutex_unlock(&g_reg_mtx);
                if (!hid && g_gl.DeleteSync) g_gl.DeleteSync(s);
            }
        }
        ugpu_host_reply(r, 0, &hid, sizeof(hid), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_DELETE_SYNC: {
        uint32_t hid = 0;
        if (plen >= 4) memcpy(&hid, payload, 4);
        if (hid > 0 && hid < UGPU_MAX_SYNC) {
            pthread_mutex_lock(&g_reg_mtx);
            GLsync s = NULL;
            if (g_gl_syncs[hid] && ugpu_pid_owns(th->peer_pid, g_gl_sync_pids[hid])) {
                s = g_gl_syncs[hid];
                g_gl_syncs[hid] = NULL;
                g_gl_sync_pids[hid] = 0;
            }
            pthread_mutex_unlock(&g_reg_mtx);
            if (s && g_gl.DeleteSync && th->cur_ctx_id) g_gl.DeleteSync(s);
        }
        return 0;
    }

    case UGPU_OP_GL_CLIENT_WAIT_SYNC: {
        struct { uint32_t hid; uint32_t flags; uint64_t timeout; } req = {0};
        if (plen >= sizeof(req)) memcpy(&req, payload, sizeof(req));
        GLenum res = GL_WAIT_FAILED;
        if (req.hid > 0 && req.hid < UGPU_MAX_SYNC && g_gl.ClientWaitSync && th->cur_ctx_id) {
            pthread_mutex_lock(&g_reg_mtx);
            GLsync s = ugpu_pid_owns(th->peer_pid, g_gl_sync_pids[req.hid]) ? g_gl_syncs[req.hid] : NULL;
            pthread_mutex_unlock(&g_reg_mtx);
            if (s) res = g_gl.ClientWaitSync(s, req.flags, req.timeout);
        }
        ugpu_host_reply(r, 0, &res, sizeof(res), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_WAIT_SYNC: {
        struct { uint32_t hid; uint32_t flags; uint64_t timeout; } req = {0};
        if (plen >= sizeof(req)) {
            memcpy(&req, payload, sizeof(req));
            if (req.hid > 0 && req.hid < UGPU_MAX_SYNC && g_gl.WaitSync && th->cur_ctx_id) {
                pthread_mutex_lock(&g_reg_mtx);
                GLsync s = ugpu_pid_owns(th->peer_pid, g_gl_sync_pids[req.hid]) ? g_gl_syncs[req.hid] : NULL;
                pthread_mutex_unlock(&g_reg_mtx);
                if (s) g_gl.WaitSync(s, req.flags, req.timeout);
            }
        }
        return 0;
    }

    case UGPU_OP_GL_GET_SYNCIV: {
        if (plen < 12U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[3] = {0, 0, 0}; /* hid, pname, bufSize */
        memcpy(a, payload, 12);
        GLint v[4] = { GL_SIGNALED, 0, 0, 0 };
        GLsizei len = 1;
        if (a[0] > 0 && a[0] < UGPU_MAX_SYNC && g_gl.GetSynciv && th->cur_ctx_id) {
            pthread_mutex_lock(&g_reg_mtx);
            GLsync s = ugpu_pid_owns(th->peer_pid, g_gl_sync_pids[a[0]]) ? g_gl_syncs[a[0]] : NULL;
            pthread_mutex_unlock(&g_reg_mtx);
            if (s) g_gl.GetSynciv(s, a[1], 1, &len, v);
        }
        int32_t out[2] = { len, v[0] };
        ugpu_host_reply(r, 0, out, sizeof(out), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_QUERYIV: {
        if (plen < 8U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[2] = {0, 0};
        memcpy(a, payload, 8);
        GLint v[4] = {0, 0, 0, 0};
        if (g_gl.GetQueryiv && th->cur_ctx_id) g_gl.GetQueryiv(a[0], a[1], v);
        ugpu_host_reply(r, 0, &v[0], sizeof(GLint), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_QUERY_OBJECT: {
        if (plen < 8U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[2] = {0, 0};
        memcpy(a, payload, 8);
        GLuint v[4] = {0, 0, 0, 0};
        if (g_gl.GetQueryObjectuiv && th->cur_ctx_id) g_gl.GetQueryObjectuiv(a[0], a[1], v);
        ugpu_host_reply(r, 0, &v[0], sizeof(GLuint), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_INTERNALFORMATIV: {
        if (plen < 16U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[4] = {0, 0, 0, 0}; /* target, internalformat, pname, bufSize */
        memcpy(a, payload, 16);
        uint32_t cnt = a[3] > 32 ? 32 : a[3];
        GLint vals[32];
        memset(vals, 0, sizeof(vals));
        if (g_gl.GetInternalformativ && th->cur_ctx_id && cnt > 0)
            g_gl.GetInternalformativ(a[0], a[1], a[2], (GLsizei)cnt, vals);
        ugpu_host_reply(r, 0, vals, cnt * (uint32_t)sizeof(GLint), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_MULTISAMPLEFV: {
        if (plen < 8U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[2] = {0, 0};
        memcpy(a, payload, 8);
        GLfloat v[4] = { 0.5f, 0.5f, 0.0f, 0.0f };
        if (g_gl.GetMultisamplefv && th->cur_ctx_id) g_gl.GetMultisamplefv(a[0], a[1], v);
        ugpu_host_reply(r, 0, v, 2U * (uint32_t)sizeof(GLfloat), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_VERTEX_ATTRIB_V: {
        struct { uint32_t kind; uint32_t idx; uint32_t v[4]; } req = {0};
        if (plen >= sizeof(req) && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            const float *f = (const float *)req.v;
            const int32_t *iv = (const int32_t *)req.v;
            switch (req.kind) {
            case 1: if (g_gl.VertexAttrib1f) g_gl.VertexAttrib1f(req.idx, f[0]); break;
            case 2: if (g_gl.VertexAttrib2f) g_gl.VertexAttrib2f(req.idx, f[0], f[1]); break;
            case 3: if (g_gl.VertexAttrib3f) g_gl.VertexAttrib3f(req.idx, f[0], f[1], f[2]); break;
            case 4: if (g_gl.VertexAttrib4f) g_gl.VertexAttrib4f(req.idx, f[0], f[1], f[2], f[3]); break;
            case 5: if (g_gl.VertexAttribI4i) g_gl.VertexAttribI4i(req.idx, iv[0], iv[1], iv[2], iv[3]); break;
            case 6: if (g_gl.VertexAttribI4ui) g_gl.VertexAttribI4ui(req.idx, req.v[0], req.v[1], req.v[2], req.v[3]); break;
            }
        }
        return 0;
    }

    case UGPU_OP_GL_EGL_IMAGE_TEX2D: {
        uint32_t a[2] = {0, 0}; /* target, img_id */
        if (plen >= 8 && th->cur_ctx_id) {
            memcpy(a, payload, 8);
            uint32_t target = a[0], iid = a[1];
            int handled_dmabuf = 0;
            if (iid > 0 && iid < UGPU_MAX_IMG) {
                pthread_mutex_lock(&g_reg_mtx);
                ugpu_bus_push_cleanup(ugpu_bus_unlock_mtx_cb, &g_reg_mtx);
                ugpu_host_dmabuf_img_t *db = &g_egl_dmabufs[iid];
                if (db->active && db->map[0] && g_gl.TexImage2D &&
                    ugpu_pid_owns(th->peer_pid, g_egl_img_pids[iid])) {
                    handled_dmabuf = 1;
                    uint32_t w = db->width, h = db->height, fc = db->fourcc;
                    uint32_t off0 = db->offset[0], pit0 = db->pitch[0];
                    const uint8_t *p0 = (off0 < db->map_sz[0]) ? (db->map[0] + off0) : NULL;
                    size_t avail0 = (off0 < db->map_sz[0]) ? (db->map_sz[0] - off0) : 0;

                    /* Ensure Android Gralloc/ION /dmabuf CPU cache coherency before reading mapped pages */
                    uint64_t sync_start = 1ULL, sync_end = 5ULL;
                    if (db->fd[0] >= 0) (void)ioctl(db->fd[0], UGPU_DMA_BUF_IOCTL_SYNC, &sync_start);
                    if (db->fd[1] >= 0 && db->fd[1] != db->fd[0]) {
                        (void)ioctl(db->fd[1], UGPU_DMA_BUF_IOCTL_SYNC, &sync_start);
                    }
                    if (g_bgra_ext_state == 0 && g_gl.GetString) {
                        const char *exts = (const char *)g_gl.GetString(GL_EXTENSIONS);
                        g_bgra_ext_state = (exts && strstr(exts, "GL_EXT_texture_format_BGRA8888")) ? 1 : -1;
                    }

                    GLint prev_align = 4, prev_rowlen = 0, prev_skip_px = 0, prev_skip_rows = 0;
                    GLint prev_tex2d = 0, prev_unpack_pbo = 0;
                    if (g_gl.GetIntegerv) {
                        g_gl.GetIntegerv(GL_UNPACK_ALIGNMENT, &prev_align);
                        if (th->gl_major >= 3) {
                            g_gl.GetIntegerv(0x0CF2 /* GL_UNPACK_ROW_LENGTH */, &prev_rowlen);
                            g_gl.GetIntegerv(0x0CF4 /* GL_UNPACK_SKIP_PIXELS */, &prev_skip_px);
                            g_gl.GetIntegerv(0x0CF3 /* GL_UNPACK_SKIP_ROWS */, &prev_skip_rows);
                            g_gl.GetIntegerv(0x88EF /* GL_PIXEL_UNPACK_BUFFER_BINDING */, &prev_unpack_pbo);
                        }
                        g_gl.GetIntegerv(GL_TEXTURE_BINDING_2D, &prev_tex2d);
                    }
                    if (prev_unpack_pbo && g_gl.BindBuffer) {
                        g_gl.BindBuffer(0x88EC /* GL_PIXEL_UNPACK_BUFFER */, 0);
                    }
                    int is_ext = (target == 0x8D65U /* GL_TEXTURE_EXTERNAL_OES */);
                    GLenum upload_tgt = GL_TEXTURE_2D;
                    GLuint tmp_ext_tex = 0;
                    if (is_ext) {
                        /* Use a short-lived temporary GL_TEXTURE_2D, attach it to a fresh EGLImageKHR,
                         * then DeleteTextures immediately so EGLImageKHR holds the sole VRAM ref (0 leaks!). */
                        if (g_gl.GenTextures) g_gl.GenTextures(1, &tmp_ext_tex);
                        if (tmp_ext_tex && g_gl.BindTexture) {
                            g_gl.BindTexture(GL_TEXTURE_2D, tmp_ext_tex);
                            if (g_gl.TexParameteri) {
                                g_gl.TexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
                                g_gl.TexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
                                g_gl.TexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
                                g_gl.TexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
                            }
                        }
                    }

                    if (g_gl.PixelStorei) {
                        g_gl.PixelStorei(GL_UNPACK_ALIGNMENT, 1);
                        if (th->gl_major >= 3) {
                            g_gl.PixelStorei(0x0CF4 /* GL_UNPACK_SKIP_PIXELS */, 0);
                            g_gl.PixelStorei(0x0CF3 /* GL_UNPACK_SKIP_ROWS */, 0);
                        }
                    }

                    if (p0 && (fc == 0x20203852U /* R8 */) &&
                        host_dmabuf_plane_valid(w, h, 1U, pit0, avail0)) {
                        if (th->gl_major >= 3) {
                            if (g_gl.PixelStorei) g_gl.PixelStorei(0x0CF2, (GLint)pit0);
                            g_gl.TexImage2D(upload_tgt, 0, 0x8229 /* GL_R8 */, (GLsizei)w, (GLsizei)h,
                                            0, 0x1903 /* GL_RED */, GL_UNSIGNED_BYTE, p0);
                        } else if (pit0 == w) {
                            g_gl.TexImage2D(upload_tgt, 0, 0x1909 /* GL_LUMINANCE */, (GLsizei)w, (GLsizei)h,
                                            0, 0x1909, GL_UNSIGNED_BYTE, p0);
                        } else {
                            uint8_t *pk = (uint8_t *)malloc((size_t)w * h);
                            if (pk) {
                                for (uint32_t r = 0; r < h; r++) memcpy(pk + (size_t)r * w, p0 + (size_t)r * pit0, w);
                                g_gl.TexImage2D(upload_tgt, 0, 0x1909, (GLsizei)w, (GLsizei)h, 0, 0x1909, GL_UNSIGNED_BYTE, pk);
                                free(pk);
                            }
                        }
                    } else if (p0 && (fc == 0x38385247U /* GR88 */ || fc == 0x38384752U /* RG88 */) &&
                               host_dmabuf_plane_valid(w, h, 2U, pit0, avail0)) {
                        if (th->gl_major >= 3) {
                            if (g_gl.PixelStorei) g_gl.PixelStorei(0x0CF2, (GLint)(pit0 / 2U));
                            g_gl.TexImage2D(upload_tgt, 0, 0x822B /* GL_RG8 */, (GLsizei)w, (GLsizei)h,
                                            0, 0x8227 /* GL_RG */, GL_UNSIGNED_BYTE, p0);
                        } else if (pit0 == w * 2U) {
                            g_gl.TexImage2D(upload_tgt, 0, 0x190A /* GL_LUMINANCE_ALPHA */, (GLsizei)w, (GLsizei)h,
                                            0, 0x190A, GL_UNSIGNED_BYTE, p0);
                        } else {
                            uint8_t *pk = (uint8_t *)malloc((size_t)w * h * 2U);
                            if (pk) {
                                for (uint32_t r = 0; r < h; r++) memcpy(pk + (size_t)r * w * 2U, p0 + (size_t)r * pit0, (size_t)w * 2U);
                                g_gl.TexImage2D(upload_tgt, 0, 0x190A, (GLsizei)w, (GLsizei)h, 0, 0x190A, GL_UNSIGNED_BYTE, pk);
                                free(pk);
                            }
                        }
                    } else if (p0 && (fc == 0x34324241U /* ABGR8888 */ || fc == 0x34324258U /* XBGR8888 */) &&
                               host_dmabuf_plane_valid(w, h, 4U, pit0, avail0)) {
                        if (th->gl_major >= 3) {
                            if (g_gl.PixelStorei) g_gl.PixelStorei(0x0CF2, (GLint)(pit0 / 4U));
                            g_gl.TexImage2D(upload_tgt, 0, 0x8058 /* GL_RGBA8 */, (GLsizei)w, (GLsizei)h,
                                            0, GL_RGBA, GL_UNSIGNED_BYTE, p0);
                        } else if (pit0 == w * 4U) {
                            g_gl.TexImage2D(upload_tgt, 0, GL_RGBA, (GLsizei)w, (GLsizei)h, 0, GL_RGBA, GL_UNSIGNED_BYTE, p0);
                        } else {
                            uint8_t *pk = (uint8_t *)malloc((size_t)w * h * 4U);
                            if (pk) {
                                for (uint32_t r = 0; r < h; r++) memcpy(pk + (size_t)r * w * 4U, p0 + (size_t)r * pit0, (size_t)w * 4U);
                                g_gl.TexImage2D(upload_tgt, 0, GL_RGBA, (GLsizei)w, (GLsizei)h, 0, GL_RGBA, GL_UNSIGNED_BYTE, pk);
                                free(pk);
                            }
                        }
                    } else if (p0 && (fc == 0x34325241U /* ARGB8888 */ || fc == 0x34325258U /* XRGB8888 */) &&
                               host_dmabuf_plane_valid(w, h, 4U, pit0, avail0)) {
                        if (!is_ext && fc == 0x34325241U && g_bgra_ext_state == 1 &&
                            (th->gl_major >= 3 || pit0 == w * 4U)) {
                            /* Try-Native-First zero-swizzle upload for DRM_FORMAT_ARGB8888 (Wayland dmabuf!) */
                            if (th->gl_major >= 3 && g_gl.PixelStorei) {
                                g_gl.PixelStorei(0x0CF2, (GLint)(pit0 / 4U));
                            }
                            g_gl.TexImage2D(upload_tgt, 0, 0x80E1 /* GL_BGRA_EXT */, (GLsizei)w, (GLsizei)h,
                                            0, 0x80E1 /* GL_BGRA_EXT */, GL_UNSIGNED_BYTE, p0);
                        } else {
                            uint8_t *tmp = (uint8_t *)malloc((size_t)w * h * 4U);
                            if (tmp) {
                                uint8_t amask = (fc == 0x34325258U) ? 0xFFU : 0x00U;
                                for (uint32_t r = 0; r < h; r++) {
                                    const uint8_t *sr = p0 + (size_t)r * pit0;
                                    uint8_t *dr = tmp + (size_t)r * w * 4U;
                                    for (uint32_t c = 0; c < w; c++) {
                                        dr[c*4+0] = sr[c*4+2];
                                        dr[c*4+1] = sr[c*4+1];
                                        dr[c*4+2] = sr[c*4+0];
                                        dr[c*4+3] = sr[c*4+3] | amask;
                                    }
                                }
                                if (th->gl_major >= 3 && g_gl.PixelStorei) g_gl.PixelStorei(0x0CF2, 0);
                                g_gl.TexImage2D(upload_tgt, 0, th->gl_major >= 3 ? 0x8058 : GL_RGBA,
                                                (GLsizei)w, (GLsizei)h, 0, GL_RGBA, GL_UNSIGNED_BYTE, tmp);
                                free(tmp);
                            }
                        }
                    } else if (p0 && fc == 0x3231564EU /* NV12 */ &&
                               host_dmabuf_plane_valid(w, h, 1U, pit0, avail0)) {
                        const uint8_t *p1 = NULL;
                        size_t avail1 = 0;
                        uint32_t pit1 = (db->num_planes >= 2 && db->pitch[1]) ? db->pitch[1] : pit0;
                        uint64_t y_total = (uint64_t)pit0 * (uint64_t)h;
                        if (db->num_planes >= 2 && db->map[1] && db->offset[1] < db->map_sz[1]) {
                            p1 = db->map[1] + db->offset[1];
                            avail1 = db->map_sz[1] - db->offset[1];
                        } else if (db->num_planes == 1 && y_total < (uint64_t)avail0) {
                            p1 = p0 + (size_t)y_total;
                            avail1 = avail0 - (size_t)y_total;
                        }
                        uint32_t uv_w = (w + 1U) / 2U;
                        uint32_t uv_h = (h + 1U) / 2U;
                        if (p1 && host_dmabuf_plane_valid(uv_w, uv_h, 2U, pit1, avail1)) {
                            uint8_t *rgba = (uint8_t *)malloc((size_t)w * h * 4U);
                            if (rgba) {
                                /* Select YUV->RGB matrix honoring EGL_YUV_COLOR_SPACE_HINT_EXT & sample_range */
                                int full_rng = (db->sample_range == 0x3282U /* EGL_YUV_FULL_RANGE_EXT */);
                                int y_off = full_rng ? 0 : 16;
                                int cy = full_rng ? 256 : 298;
                                int crv = 409, cgu = 100, cgv = 208, cbu = 516; /* BT.601 narrow default */
                                if (db->color_space == 0x3280U /* EGL_ITU_REC709_EXT */) {
                                    if (full_rng) { crv = 403; cgu = 48; cgv = 120; cbu = 475; }
                                    else          { crv = 459; cgu = 55; cgv = 136; cbu = 541; }
                                } else if (db->color_space == 0x3281U /* EGL_ITU_REC2020_EXT */) {
                                    if (full_rng) { crv = 378; cgu = 42; cgv = 146; cbu = 482; }
                                    else          { crv = 430; cgu = 48; cgv = 166; cbu = 548; }
                                } else if (full_rng) {
                                    crv = 359; cgu = 88; cgv = 183; cbu = 454;
                                }
                                for (uint32_t y = 0; y < h; y++) {
                                    const uint8_t *yr = p0 + (size_t)y * pit0;
                                    const uint8_t *uvr = p1 + (size_t)(y >> 1) * pit1;
                                    uint8_t *dr = rgba + (size_t)y * w * 4U;
                                    for (uint32_t x = 0; x < w; x++) {
                                        int Y = (int)yr[x] - y_off;
                                        int U = (int)uvr[(x & ~1U)] - 128;
                                        int V = (int)uvr[(x & ~1U) + 1U] - 128;
                                        int C = cy * (Y < 0 ? 0 : Y);
                                        int R = (C + crv * V + 128) >> 8;
                                        int G = (C - cgu * U - cgv * V + 128) >> 8;
                                        int B = (C + cbu * U + 128) >> 8;
                                        dr[x*4+0] = (uint8_t)(R < 0 ? 0 : (R > 255 ? 255 : R));
                                        dr[x*4+1] = (uint8_t)(G < 0 ? 0 : (G > 255 ? 255 : G));
                                        dr[x*4+2] = (uint8_t)(B < 0 ? 0 : (B > 255 ? 255 : B));
                                        dr[x*4+3] = 255;
                                    }
                                }
                                if (th->gl_major >= 3 && g_gl.PixelStorei) g_gl.PixelStorei(0x0CF2, 0);
                                g_gl.TexImage2D(upload_tgt, 0, th->gl_major >= 3 ? 0x8058 : GL_RGBA,
                                                (GLsizei)w, (GLsizei)h, 0, GL_RGBA, GL_UNSIGNED_BYTE, rgba);
                                free(rgba);
                            }
                        }
                    }

                    if (db->fd[1] >= 0 && db->fd[1] != db->fd[0]) {
                        (void)ioctl(db->fd[1], UGPU_DMA_BUF_IOCTL_SYNC, &sync_end);
                    }
                    if (db->fd[0] >= 0) (void)ioctl(db->fd[0], UGPU_DMA_BUF_IOCTL_SYNC, &sync_end);

                    if (g_gl.PixelStorei) {
                        g_gl.PixelStorei(GL_UNPACK_ALIGNMENT, prev_align);
                        if (th->gl_major >= 3) {
                            g_gl.PixelStorei(0x0CF2, prev_rowlen);
                            g_gl.PixelStorei(0x0CF4, prev_skip_px);
                            g_gl.PixelStorei(0x0CF3, prev_skip_rows);
                        }
                    }
                    if (prev_unpack_pbo && g_gl.BindBuffer) {
                        g_gl.BindBuffer(0x88EC /* GL_PIXEL_UNPACK_BUFFER */, (GLuint)prev_unpack_pbo);
                    }

                    if (is_ext) {
                        if (g_gl.BindTexture) g_gl.BindTexture(GL_TEXTURE_2D, (GLuint)prev_tex2d);
                        if (tmp_ext_tex && g_api.eglCreateImageKHR && g_api.glEGLImageTargetTexture2DOES) {
                            EGLContext cur_ectx = EGL_NO_CONTEXT;
                            for (int ci = 0; ci < UGPU_MAX_CTX; ci++) {
                                if (g_ctxs[ci].used && g_ctxs[ci].id == th->cur_ctx_id) {
                                    cur_ectx = g_ctxs[ci].egl_ctx;
                                    break;
                                }
                            }
                            if (cur_ectx != EGL_NO_CONTEXT) {
                                if (db->ext_egl_img && g_api.eglDestroyImageKHR) {
                                    g_api.eglDestroyImageKHR(g_api.dpy, db->ext_egl_img);
                                    db->ext_egl_img = NULL;
                                }
                                EGLint ia[] = { EGL_GL_TEXTURE_LEVEL_KHR, 0, EGL_NONE };
                                db->ext_egl_img = g_api.eglCreateImageKHR(
                                    g_api.dpy, cur_ectx, EGL_GL_TEXTURE_2D_KHR,
                                    (EGLClientBuffer)(uintptr_t)tmp_ext_tex, ia);
                            }
                            if (db->ext_egl_img) {
                                g_api.glEGLImageTargetTexture2DOES(target, db->ext_egl_img);
                            }
                        }
                        if (tmp_ext_tex && g_gl.DeleteTextures) {
                            g_gl.DeleteTextures(1, &tmp_ext_tex);
                        }
                    }
                }
                ugpu_bus_pop_cleanup();
                pthread_mutex_unlock(&g_reg_mtx);
            }
            if (!handled_dmabuf && g_api.glEGLImageTargetTexture2DOES) {
                EGLImageKHR img = ugpu_host_lookup_egl_image(iid, th->peer_pid);
                if (img) g_api.glEGLImageTargetTexture2DOES(target, img);
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_EGL_IMAGE_RBO: {
        uint32_t a[2] = {0, 0};
        if (plen >= 8 && g_api.glEGLImageTargetRenderbufferStorageOES && th->cur_ctx_id) {
            memcpy(a, payload, 8);
            EGLImageKHR img = ugpu_host_lookup_egl_image(a[1], th->peer_pid);
            if (img) g_api.glEGLImageTargetRenderbufferStorageOES(a[0], img);
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_FLUSH_FINISH: {
        uint32_t is_finish = 0;
        if (plen >= 4) memcpy(&is_finish, payload, 4);
        if (th->cur_ctx_id) {
            if (is_finish && g_gl.Finish) g_gl.Finish();
            else if (g_gl.Flush) g_gl.Flush();
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
        return 0;
    }

    /* Hand-written scalar forwarders whose guest side also updates local state */
    case UGPU_OP_GL_GET_PROGRAM_BINARY: {
        uint32_t a[2] = {0, 0}; /* prog, bufSize */
        if (plen >= 8) memcpy(a, payload, 8);
        uint32_t maxb = a[1];
        uint32_t cap = (r->h2c_cap > 16U) ? (r->h2c_cap - 16U) : 0U;
        if (maxb > cap) maxb = cap;
        GLsizei len = 0;
        GLenum fmt = 0;
        if (g_gl.GetProgramBinary && th->cur_ctx_id && maxb > 0)
            g_gl.GetProgramBinary(a[0], (GLsizei)maxb, &len, &fmt, r->h2c_buf + 8);
        uint32_t ulen = (uint32_t)(len >= 0 ? len : 0);
        if (ulen > maxb) ulen = maxb;
        uint32_t hdr[2] = { ulen, fmt };
        memcpy(r->h2c_buf, hdr, 8);
        ugpu_host_reply(r, 0, r->h2c_buf, 8U + hdr[0], NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_PROGRAM_BINARY: {
        struct { uint32_t prog; uint32_t fmt; uint32_t len; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.ProgramBinary && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            uint64_t avail_src = (flags & UGPU_FLAG_BULK) ? (uint64_t)r->bulk_cap : (uint64_t)(plen - (uint32_t)sizeof(req));
            if ((int32_t)req.len < 0 || (uint64_t)req.len > avail_src) {
                err = -EINVAL;
            } else {
                const void *bp = (flags & UGPU_FLAG_BULK) ? (const void *)r->bulk_buf : (const void *)(payload + sizeof(req));
                g_gl.ProgramBinary(req.prog, req.fmt, bp, (GLsizei)req.len);
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_ACTIVE_UNIFORMSIV: {
        if (plen >= 12 && g_gl.GetActiveUniformsiv && th->cur_ctx_id) {
            uint32_t prog = 0, cnt = 0, pname = 0;
            memcpy(&prog, payload, 4);
            memcpy(&cnt, payload + 4, 4);
            memcpy(&pname, payload + 8, 4);
            uint32_t max_cnt = (uint32_t)(r->h2c_cap / sizeof(GLint));
            if (max_cnt > 1024U) max_cnt = 1024U;
            if (cnt > max_cnt || (uint64_t)cnt > (uint64_t)(plen - 12U) / 4ULL) {
                ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
                return 0;
            }
            GLint *out = (GLint *)r->h2c_buf;
            if (cnt > 0U) {
                memset(out, 0, (size_t)cnt * sizeof(GLint));
                g_gl.GetActiveUniformsiv(prog, (GLsizei)cnt, (const GLuint *)(payload + 12), pname, out);
            }
            ugpu_host_reply(r, 0, out, cnt * (uint32_t)sizeof(GLint), NULL, 0);
        } else {
            ugpu_host_reply(r, plen < 12 ? -EINVAL : 0, NULL, 0, NULL, 0);
        }
        return 0;
    }

    case UGPU_OP_GL_GET_ATTACHED_SHADERS: {
        uint32_t a[2] = {0, 0}; /* prog, maxCount */
        if (plen >= 8) memcpy(a, payload, 8);
        uint32_t maxc = a[1] > 64 ? 64 : a[1];
        GLsizei cnt = 0;
        GLuint out[65];
        memset(out, 0, sizeof(out));
        if (g_gl.GetAttachedShaders && th->cur_ctx_id && maxc > 0)
            g_gl.GetAttachedShaders(a[0], (GLsizei)maxc, &cnt, &out[1]);
        if (cnt > (GLsizei)maxc) cnt = (GLsizei)maxc;
        out[0] = (uint32_t)(cnt >= 0 ? cnt : 0);
        ugpu_host_reply(r, 0, out, (1U + out[0]) * 4U, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_IS_SYNC: {
        uint32_t hid = 0;
        if (plen >= 4) memcpy(&hid, payload, 4);
        GLboolean res = GL_FALSE;
        if (hid > 0 && hid < UGPU_MAX_SYNC && th->cur_ctx_id) {
            pthread_mutex_lock(&g_reg_mtx);
            GLsync s = ugpu_pid_owns(th->peer_pid, g_gl_sync_pids[hid]) ? g_gl_syncs[hid] : NULL;
            pthread_mutex_unlock(&g_reg_mtx);
            if (s) res = g_gl.IsSync ? g_gl.IsSync(s) : GL_TRUE;
        }
        ugpu_host_reply(r, 0, &res, 1, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_FBO_PARAM: {
        if (plen < 8U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[2] = {0, 0};
        memcpy(a, payload, 8);
        GLint v[4] = {0, 0, 0, 0};
        if (th->cur_ctx_id) {
            if ((a[1] == 0x8B9AU /* GL_IMPLEMENTATION_COLOR_READ_TYPE */ ||
                 a[1] == 0x8B9BU /* GL_IMPLEMENTATION_COLOR_READ_FORMAT */) &&
                (a[0] == GL_FRAMEBUFFER || a[0] == GL_READ_FRAMEBUFFER) &&
                g_gl.GetIntegerv) {
                /* OpenGL 4.5 / Mesa accept IMPLEMENTATION_COLOR_READ_* in glGetFramebufferParameteriv
                 * (used by GTK 4.8 gdk_gl_texture_download), while strict GLES 3.1/3.2 drivers
                 * (e.g. ARM Mali) reject it with GL_INVALID_ENUM and require glGetIntegerv. */
                g_gl.GetIntegerv(a[1], v);
            } else if (g_gl.GetFramebufferParameteriv) {
                g_gl.GetFramebufferParameteriv(a[0], a[1], v);
                if (v[0] == 0 && (a[1] == 0x8B9AU || a[1] == 0x8B9BU) && g_gl.GetIntegerv) {
                    if (g_gl.GetError) (void)g_gl.GetError();
                    g_gl.GetIntegerv(a[1], v);
                }
            }
        }
        ugpu_host_reply(r, 0, &v[0], sizeof(GLint), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_DRAW_INDIRECT: {
        struct { uint32_t is_elem, mode, type, pad; uint64_t off; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            if (!host_has_bound_buffer(th, 0x8F43U /* GL_DRAW_INDIRECT_BUFFER_BINDING */)) {
                err = -EINVAL;
            } else if (req.is_elem) {
                if (!host_has_bound_buffer(th, GL_ELEMENT_ARRAY_BUFFER_BINDING)) {
                    err = -EINVAL;
                } else if (g_gl.DrawElementsIndirect) {
                    g_gl.DrawElementsIndirect(req.mode, req.type, (const void *)(uintptr_t)req.off);
                }
            } else if (g_gl.DrawArraysIndirect) {
                g_gl.DrawArraysIndirect(req.mode, (const void *)(uintptr_t)req.off);
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_TRANSFORM_FB_VARYINGS: {
        int err = 0;
        if (plen >= 12 && g_gl.TransformFeedbackVaryings && th->cur_ctx_id) {
            uint32_t prog = 0, cnt = 0, mode = 0;
            memcpy(&prog, payload, 4);
            memcpy(&cnt, payload + 4, 4);
            memcpy(&mode, payload + 8, 4);
            if (cnt > 256U) {
                err = -EINVAL;
            } else {
                const GLchar *ptrs[256];
                uint32_t pos = 12, parsed = 0;
                while (parsed < cnt && pos < plen) {
                    const uint8_t *nul = (const uint8_t *)memchr(payload + pos, '\0', (size_t)(plen - pos));
                    if (!nul) break;
                    ptrs[parsed++] = (const GLchar *)(payload + pos);
                    pos = (uint32_t)(nul - payload) + 1U;
                }
                if (parsed == cnt) {
                    g_gl.TransformFeedbackVaryings(prog, (GLsizei)cnt, ptrs, mode);
                } else {
                    err = -EINVAL;
                }
            }
        } else if (plen < 12) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_TF_VARYING: {
        uint32_t a[3] = {0, 0, 0}; /* prog, idx, bufSize */
        if (plen >= 12) memcpy(a, payload, 12);
        uint32_t maxb = a[2] > 4096 ? 4096 : a[2];
        struct { uint32_t len; int32_t sz; uint32_t ty; } hdr = {0, 0, 0};
        GLsizei len = 0, sz = 0; GLenum ty = 0;
        char *nbuf = (char *)r->h2c_buf + sizeof(hdr);
        if (maxb > 0) nbuf[0] = '\0';
        if (g_gl.GetTransformFeedbackVarying && th->cur_ctx_id && maxb > 0)
            g_gl.GetTransformFeedbackVarying(a[0], a[1], (GLsizei)maxb, &len, &sz, &ty, nbuf);
        hdr.len = (uint32_t)(len >= 0 ? len : 0);
        if (maxb > 0 && hdr.len >= maxb) hdr.len = maxb - 1U;
        if (maxb == 0) hdr.len = 0U;
        hdr.sz = (int32_t)sz;
        hdr.ty = ty;
        memcpy(r->h2c_buf, &hdr, sizeof(hdr));
        ugpu_host_reply(r, 0, r->h2c_buf, (uint32_t)sizeof(hdr) + hdr.len + 1U, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_PROGRAM_IFACE: {
        if (plen < 12U) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t a[3] = {0, 0, 0};
        memcpy(a, payload, 12);
        GLint v[4] = {0, 0, 0, 0};
        if (g_gl.GetProgramInterfaceiv && th->cur_ctx_id)
            g_gl.GetProgramInterfaceiv(a[0], a[1], a[2], v);
        ugpu_host_reply(r, 0, &v[0], sizeof(GLint), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_PROGRAM_RES_IDX: {
        GLuint idx = GL_INVALID_INDEX;
        int err = 0;
        if (plen >= 9 && g_gl.GetProgramResourceIndex && th->cur_ctx_id) {
            const char *name = host_cstr_bounded(payload + 8, (size_t)(plen - 8U));
            if (!name) {
                err = -EINVAL;
            } else {
                uint32_t a[2]; memcpy(a, payload, 8);
                idx = g_gl.GetProgramResourceIndex(a[0], a[1], name);
            }
        } else if (plen < 9) {
            err = -EINVAL;
        }
        ugpu_host_reply(r, err, &idx, sizeof(idx), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_PROGRAM_RES_LOC: {
        GLint loc = -1;
        int err = 0;
        if (plen >= 9 && g_gl.GetProgramResourceLocation && th->cur_ctx_id) {
            const char *name = host_cstr_bounded(payload + 8, (size_t)(plen - 8U));
            if (!name) {
                err = -EINVAL;
            } else {
                uint32_t a[2]; memcpy(a, payload, 8);
                loc = g_gl.GetProgramResourceLocation(a[0], a[1], name);
            }
        } else if (plen < 9) {
            err = -EINVAL;
        }
        ugpu_host_reply(r, err, &loc, sizeof(loc), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_PROGRAM_RES_NAME: {
        uint32_t a[4] = {0, 0, 0, 0};
        if (plen >= 16) memcpy(a, payload, 16);
        uint32_t maxb = a[3] > 4096 ? 4096 : a[3];
        GLsizei len = 0;
        char *dst = (char *)r->h2c_buf + 4;
        if (maxb > 0) dst[0] = '\0';
        if (g_gl.GetProgramResourceName && th->cur_ctx_id && maxb > 0)
            g_gl.GetProgramResourceName(a[0], a[1], a[2], (GLsizei)maxb, &len, dst);
        uint32_t ulen = (uint32_t)(len >= 0 ? len : 0);
        if (maxb > 0 && ulen >= maxb) ulen = maxb - 1U;
        if (maxb == 0) ulen = 0U;
        memcpy(r->h2c_buf, &ulen, 4);
        ugpu_host_reply(r, 0, r->h2c_buf, 4U + ulen + 1U, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_GET_PROGRAM_RES_IV: {
        struct { uint32_t prog, iface, idx, propCount, bufSize; } hdr = {0};
        if (plen < sizeof(hdr)) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        memcpy(&hdr, payload, sizeof(hdr));
        if (hdr.propCount > 64U || (uint64_t)hdr.propCount > (uint64_t)(plen - (uint32_t)sizeof(hdr)) / 4ULL) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t pc = hdr.propCount;
        uint32_t bs = hdr.bufSize > 128U ? 128U : hdr.bufSize;
        GLsizei len = 0;
        GLint out[129];
        memset(out, 0, sizeof(out));
        if (g_gl.GetProgramResourceiv && th->cur_ctx_id && pc > 0 && bs > 0) {
            g_gl.GetProgramResourceiv(hdr.prog, hdr.iface, hdr.idx, (GLsizei)pc,
                                      (const GLenum *)(payload + sizeof(hdr)), (GLsizei)bs, &len, &out[1]);
        }
        if (len > (GLsizei)bs) len = (GLsizei)bs;
        out[0] = (GLint)(len >= 0 ? len : 0);
        ugpu_host_reply(r, 0, out, (1U + (uint32_t)out[0]) * 4U, NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_TEX_SAMPLER_I_PARAM: {
        struct { uint32_t kind, obj, pname; uint32_t v[4]; } req = {0};
        if (plen < sizeof(req)) {
            if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        memcpy(&req, payload, sizeof(req));
        if ((req.kind == 2 || req.kind == 3) && req.pname == 0x9583U /* GL_TILING_TYPES_EXT */) {
            if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        uint32_t out[16];
        memset(out, 0, sizeof(out));
        if (th->cur_ctx_id) {
            switch (req.kind) {
            case 0: if (g_gl.TexParameterIiv) g_gl.TexParameterIiv(req.obj, req.pname, (const GLint *)req.v); break;
            case 1: if (g_gl.TexParameterIuiv) g_gl.TexParameterIuiv(req.obj, req.pname, req.v); break;
            case 2: if (g_gl.GetTexParameterIiv) g_gl.GetTexParameterIiv(req.obj, req.pname, (GLint *)out); break;
            case 3: if (g_gl.GetTexParameterIuiv) g_gl.GetTexParameterIuiv(req.obj, req.pname, out); break;
            case 4: if (g_gl.SamplerParameterIiv) g_gl.SamplerParameterIiv(req.obj, req.pname, (const GLint *)req.v); break;
            case 5: if (g_gl.SamplerParameterIuiv) g_gl.SamplerParameterIuiv(req.obj, req.pname, req.v); break;
            case 6: if (g_gl.GetSamplerParameterIiv) g_gl.GetSamplerParameterIiv(req.obj, req.pname, (GLint *)out); break;
            case 7: if (g_gl.GetSamplerParameterIuiv) g_gl.GetSamplerParameterIuiv(req.obj, req.pname, out); break;
            }
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, 0, out, 4U * (uint32_t)sizeof(uint32_t), NULL, 0);
        return 0;
    }

    case UGPU_OP_GL_PROG_PIPELINE_OP: {
        uint32_t a[3] = {0, 0, 0};
        if (plen < 12) {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
            return 0;
        }
        memcpy(a, payload, 12);
        if (a[0] == 0) {
            GLint v[4] = {0, 0, 0, 0};
            if (g_gl.GetProgramPipelineiv && th->cur_ctx_id) g_gl.GetProgramPipelineiv(a[1], a[2], v);
            ugpu_host_reply(r, 0, &v[0], sizeof(GLint), NULL, 0);
        } else if (a[0] == 1) {
            uint32_t maxb = a[2] > 4096 ? 4096 : a[2];
            GLsizei len = 0;
            char *dst = (char *)r->h2c_buf + 4;
            if (maxb > 0) dst[0] = '\0';
            if (g_gl.GetProgramPipelineInfoLog && th->cur_ctx_id && maxb > 0)
                g_gl.GetProgramPipelineInfoLog(a[1], (GLsizei)maxb, &len, dst);
            uint32_t ulen = (uint32_t)(len >= 0 ? len : 0);
            if (maxb > 0 && ulen >= maxb) ulen = maxb - 1U;
            if (maxb == 0) ulen = 0U;
            memcpy(r->h2c_buf, &ulen, 4);
            ugpu_host_reply(r, 0, r->h2c_buf, 4U + ulen + 1U, NULL, 0);
        } else if (a[0] == 2) {
            GLuint pid = 0;
            int err = 0;
            if (flags & UGPU_FLAG_BULK) {
                if ((uint64_t)a[2] > (uint64_t)r->bulk_cap) {
                    err = -EINVAL;
                } else if (g_gl.CreateShaderProgramv && th->cur_ctx_id) {
                    /* Snapshot bulk shader source into a private NUL-terminated buffer to prevent shared-memory TOCTOU */
                    char *copy = (char *)malloc((size_t)a[2] + 1U);
                    if (!copy) {
                        err = -ENOMEM;
                    } else {
                        if (a[2] > 0U) memcpy(copy, r->bulk_buf, (size_t)a[2]);
                        copy[a[2]] = '\0';
                        const char *src = copy;
                        pid = g_gl.CreateShaderProgramv(a[1], 1, &src);
                        free(copy);
                    }
                }
            } else {
                const char *src = host_cstr_bounded(payload + 12, (size_t)(plen - 12U));
                if (!src) {
                    err = -EINVAL;
                } else if (g_gl.CreateShaderProgramv && th->cur_ctx_id) {
                    pid = g_gl.CreateShaderProgramv(a[1], 1, &src);
                }
            }
            ugpu_host_reply(r, err, &pid, sizeof(pid), NULL, 0);
        } else {
            ugpu_host_reply(r, -EINVAL, NULL, 0, NULL, 0);
        }
        return 0;
    }

    case UGPU_OP_GL_SHADER_BINARY: {
        struct { uint32_t count, fmt, len; } req = {0};
        int err = 0;
        if (plen >= sizeof(req) && g_gl.ShaderBinary && th->cur_ctx_id) {
            memcpy(&req, payload, sizeof(req));
            uint64_t avail_src = (flags & UGPU_FLAG_BULK) ? (uint64_t)r->bulk_cap : (uint64_t)(plen - (uint32_t)sizeof(req));
            if ((int32_t)req.count < 0 || (int32_t)req.len < 0 ||
                req.count > 65536U || (uint64_t)req.count > avail_src / 4ULL) {
                err = -EINVAL;
            } else {
                uint64_t sh_bytes = (uint64_t)req.count * 4ULL;
                if ((uint64_t)req.len > avail_src - sh_bytes) {
                    err = -EINVAL;
                } else {
                    const uint8_t *raw = (flags & UGPU_FLAG_BULK) ? r->bulk_buf : (payload + sizeof(req));
                    const GLuint *sh = (const GLuint *)raw;
                    const void *bin = raw + (size_t)sh_bytes;
                    g_gl.ShaderBinary((GLsizei)req.count, sh, req.fmt, bin, (GLsizei)req.len);
                }
            }
        } else if (plen < sizeof(req)) {
            err = -EINVAL;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, err, NULL, 0, NULL, 0);
        return 0;
    }

    default:
        /* Fallback for hand-tracked scalar ops forwarded via explicit sub-opcodes */
        if (op == UGPU_OP_GL_IS_OBJECT) {
            /* Sub-ops for guest-tracked scalar calls:
             * sub=1 BindBuffer(target, buf)
             * sub=2 BindBufferBase(target, idx, buf)
             * sub=3 BindBufferRange(target, idx, buf, off, size)
             * sub=4 BindVertexArray(vao)
             * sub=5 EnableVertexAttribArray(idx)
             * sub=6 DisableVertexAttribArray(idx)
             * sub=7 VertexAttribDivisor(idx, div)
             * sub=8 PixelStorei(pname, param)
             * sub=9 DrawArrays(mode, first, count)
             * sub=10 DrawArraysInstanced(mode, first, count, inst)
             * sub=11 BindTexture(target, tex)
             * sub=12 ActiveTexture(tex)
             */
            struct { uint32_t sub; uint32_t a0; uint32_t a1; uint32_t a2; int64_t p0; int64_t p1; } req = {0};
            if (plen >= sizeof(req) && th->cur_ctx_id) {
                memcpy(&req, payload, sizeof(req));
                switch (req.sub) {
                case 1:  if (g_gl.BindBuffer) g_gl.BindBuffer(req.a0, req.a1); break;
                case 2:  if (g_gl.BindBufferBase) g_gl.BindBufferBase(req.a0, req.a1, req.a2); break;
                case 3:  if (g_gl.BindBufferRange) g_gl.BindBufferRange(req.a0, req.a1, req.a2, (GLintptr)req.p0, (GLsizeiptr)req.p1); break;
                case 4:  if (g_gl.BindVertexArray) g_gl.BindVertexArray(req.a0); th->guest_vao = req.a0; break;
                case 5:  if (g_gl.EnableVertexAttribArray) g_gl.EnableVertexAttribArray(req.a0); break;
                case 6:  if (g_gl.DisableVertexAttribArray) g_gl.DisableVertexAttribArray(req.a0); break;
                case 7:  if (g_gl.VertexAttribDivisor) g_gl.VertexAttribDivisor(req.a0, req.a1); break;
                case 8:
                    if (g_gl.PixelStorei) g_gl.PixelStorei(req.a0, (GLint)req.a1);
                    {
                        ugpu_host_ctx_t *pctx = get_cur_ctx(th);
                        int32_t pv = (int32_t)req.a1;
                        if (pctx) {
                            switch (req.a0) {
                            case GL_PACK_ALIGNMENT:
                                if (pv == 1 || pv == 2 || pv == 4 || pv == 8) pctx->pack_align = pv;
                                break;
                            case 0x0D02 /* GL_PACK_ROW_LENGTH */:
                                if (th->gl_major >= 3 && pv >= 0) pctx->pack_row_len = pv;
                                break;
                            case 0x0D03 /* GL_PACK_SKIP_ROWS */:
                                if (th->gl_major >= 3 && pv >= 0) pctx->pack_skip_rows = pv;
                                break;
                            case 0x0D04 /* GL_PACK_SKIP_PIXELS */:
                                if (th->gl_major >= 3 && pv >= 0) pctx->pack_skip_pixels = pv;
                                break;
                            case GL_UNPACK_ALIGNMENT:
                                if (pv == 1 || pv == 2 || pv == 4 || pv == 8) pctx->unpack_align = pv;
                                break;
                            case 0x0CF2 /* GL_UNPACK_ROW_LENGTH */:
                                if (th->gl_major >= 3 && pv >= 0) pctx->unpack_row_len = pv;
                                break;
                            case 0x0CF3 /* GL_UNPACK_SKIP_ROWS */:
                                if (th->gl_major >= 3 && pv >= 0) pctx->unpack_skip_rows = pv;
                                break;
                            case 0x0CF4 /* GL_UNPACK_SKIP_PIXELS */:
                                if (th->gl_major >= 3 && pv >= 0) pctx->unpack_skip_pixels = pv;
                                break;
                            case 0x806E /* GL_UNPACK_IMAGE_HEIGHT */:
                                if (th->gl_major >= 3 && pv >= 0) pctx->unpack_img_height = pv;
                                break;
                            case 0x806D /* GL_UNPACK_SKIP_IMAGES */:
                                if (th->gl_major >= 3 && pv >= 0) pctx->unpack_skip_images = pv;
                                break;
                            default: break;
                            }
                        }
                    }
                    break;
                case 9:  if (g_gl.DrawArrays) g_gl.DrawArrays(req.a0, (GLint)req.a1, (GLsizei)req.a2); break;
                case 10: if (g_gl.DrawArraysInstanced) g_gl.DrawArraysInstanced(req.a0, (GLint)req.a1, (GLsizei)req.a2, (GLsizei)req.p0); break;
                case 11: if (g_gl.BindTexture) g_gl.BindTexture(req.a0, req.a1); break;
                case 12: if (g_gl.ActiveTexture) g_gl.ActiveTexture(req.a0); break;
                }
            }
            if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, 0, NULL, 0, NULL, 0);
            return 0;
        }
        if (flags & UGPU_FLAG_SYNC) ugpu_host_reply(r, -ENOSYS, NULL, 0, NULL, 0);
        return 0;
    }
}
