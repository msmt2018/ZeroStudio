#!/usr/bin/env python3
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
"""
Phase 6 Tahap 3C — BC1..BC7 (S3TC / RGTC / BPTC) GPU Compute Shader Codegen.

Clean-room GLSL 450 compute shaders implementing the public Khronos Data Format
Specification v1.3 for all 16 Vulkan BCn formats (BC1..BC7, UNORM/SNORM/SRGB/
UFLOAT/SFLOAT). Compiled into gpu/host/vk_bcn_shaders.h using optional build-time
tool glslangValidator (Khronos Group, Apache-2.0 / BSD-3-Clause).
"""

import os
import struct
import subprocess
import sys
import tempfile

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
OUT_HEADER = os.path.normpath(os.path.join(SCRIPT_DIR, "..", "host", "vk_bcn_shaders.h"))

# Official Khronos BPTC 2-subset (64 entries; BC6H uses entries 0..31) & 3-subset (64 entries) tables.
# Each entry lists 16 texel subset IDs in row-major order (y*4 + x).
P2_TABLE = [
    [0,0,1,1, 0,0,1,1, 0,0,1,1, 0,0,1,1], [0,0,0,1, 0,0,0,1, 0,0,0,1, 0,0,0,1],
    [0,1,1,1, 0,1,1,1, 0,1,1,1, 0,1,1,1], [0,0,0,1, 0,0,1,1, 0,0,1,1, 0,1,1,1],
    [0,0,0,0, 0,0,0,1, 0,0,0,1, 0,0,1,1], [0,0,1,1, 0,1,1,1, 0,1,1,1, 1,1,1,1],
    [0,0,0,1, 0,0,1,1, 0,1,1,1, 1,1,1,1], [0,0,0,0, 0,0,0,1, 0,0,1,1, 0,1,1,1],
    [0,0,0,0, 0,0,0,0, 0,0,0,1, 0,0,1,1], [0,0,1,1, 0,1,1,1, 1,1,1,1, 1,1,1,1],
    [0,0,0,0, 0,0,0,1, 0,1,1,1, 1,1,1,1], [0,0,0,0, 0,0,0,0, 0,0,0,1, 0,1,1,1],
    [0,0,0,1, 0,1,1,1, 1,1,1,1, 1,1,1,1], [0,0,0,0, 0,0,0,0, 1,1,1,1, 1,1,1,1],
    [0,0,0,0, 1,1,1,1, 1,1,1,1, 1,1,1,1], [0,0,0,0, 0,0,0,0, 0,0,0,0, 1,1,1,1],
    [0,0,0,0, 1,0,0,0, 1,1,1,0, 1,1,1,1], [0,1,1,1, 0,0,0,1, 0,0,0,0, 0,0,0,0],
    [0,0,0,0, 0,0,0,0, 1,0,0,0, 1,1,1,0], [0,1,1,1, 0,0,1,1, 0,0,0,1, 0,0,0,0],
    [0,0,1,1, 0,0,0,1, 0,0,0,0, 0,0,0,0], [0,0,0,0, 1,0,0,0, 1,1,0,0, 1,1,1,0],
    [0,0,0,0, 0,0,0,0, 1,0,0,0, 1,1,0,0], [0,1,1,1, 0,0,1,1, 0,0,1,1, 0,0,0,1],
    [0,0,1,1, 0,0,0,1, 0,0,0,1, 0,0,0,0], [0,0,0,0, 1,0,0,0, 1,0,0,0, 1,1,0,0],
    [0,1,1,0, 0,1,1,0, 0,1,1,0, 0,1,1,0], [0,0,1,1, 0,1,1,0, 0,1,1,0, 1,1,0,0],
    [0,0,0,1, 0,1,1,1, 1,1,1,0, 1,0,0,0], [0,0,0,0, 1,1,1,1, 1,1,1,1, 0,0,0,0],
    [0,1,1,1, 0,0,0,1, 1,0,0,0, 1,1,1,0], [0,0,1,1, 1,0,0,1, 1,0,0,1, 1,1,0,0],
    [0,1,0,1, 0,1,0,1, 0,1,0,1, 0,1,0,1], [0,0,0,0, 1,1,1,1, 0,0,0,0, 1,1,1,1],
    [0,1,0,1, 1,0,1,0, 0,1,0,1, 1,0,1,0], [0,0,1,1, 0,0,1,1, 1,1,0,0, 1,1,0,0],
    [0,0,1,1, 1,1,0,0, 0,0,1,1, 1,1,0,0], [0,1,0,1, 0,1,0,1, 1,0,1,0, 1,0,1,0],
    [0,1,1,0, 1,0,0,1, 0,1,1,0, 1,0,0,1], [0,1,0,1, 1,0,1,0, 1,0,1,0, 0,1,0,1],
    [0,1,1,1, 0,0,1,1, 1,1,0,0, 1,1,1,0], [0,0,0,1, 0,0,1,1, 1,1,0,0, 1,0,0,0],
    [0,0,1,1, 0,0,1,0, 0,1,0,0, 1,1,0,0], [0,0,1,1, 1,0,1,1, 1,1,0,1, 1,1,0,0],
    [0,1,1,0, 1,0,0,1, 1,0,0,1, 0,1,1,0], [0,0,1,1, 1,1,0,0, 1,1,0,0, 0,0,1,1],
    [0,1,1,0, 0,1,1,0, 1,0,0,1, 1,0,0,1], [0,0,0,0, 0,1,1,0, 0,1,1,0, 0,0,0,0],
    [0,1,0,0, 1,1,1,0, 0,1,0,0, 0,0,0,0], [0,0,1,0, 0,1,1,1, 0,0,1,0, 0,0,0,0],
    [0,0,0,0, 0,0,1,0, 0,1,1,1, 0,0,1,0], [0,0,0,0, 0,1,0,0, 1,1,1,0, 0,1,0,0],
    [0,1,1,0, 1,1,0,0, 1,0,0,1, 0,0,1,1], [0,0,1,1, 0,1,1,0, 1,1,0,0, 1,0,0,1],
    [0,1,1,0, 0,0,1,1, 1,0,0,1, 1,1,0,0], [0,0,1,1, 1,0,0,1, 1,1,0,0, 0,1,1,0],
    [0,1,1,0, 1,1,0,0, 1,1,0,0, 1,0,0,1], [0,1,1,0, 0,0,1,1, 0,0,1,1, 1,0,0,1],
    [0,1,1,1, 1,1,1,0, 1,0,0,0, 0,0,0,1], [0,0,0,1, 1,0,0,0, 1,1,1,0, 0,1,1,1],
    [0,0,0,0, 1,1,1,1, 0,0,1,1, 0,0,1,1], [0,0,1,1, 0,0,1,1, 1,1,1,1, 0,0,0,0],
    [0,0,1,0, 0,0,1,0, 1,1,1,0, 1,1,1,0], [0,1,0,0, 0,1,0,0, 0,1,1,1, 0,1,1,1],
]

P3_TABLE = [
    [0,0,1,1, 0,0,1,1, 0,2,2,1, 2,2,2,2], [0,0,0,1, 0,0,1,1, 2,2,1,1, 2,2,2,1],
    [0,0,0,0, 2,0,0,1, 2,2,1,1, 2,2,1,1], [0,2,2,2, 0,0,2,2, 0,0,1,1, 0,1,1,1],
    [0,0,0,0, 0,0,0,0, 1,1,2,2, 1,1,2,2], [0,0,1,1, 0,0,1,1, 0,0,2,2, 0,0,2,2],
    [0,0,2,2, 0,0,2,2, 1,1,1,1, 1,1,1,1], [0,0,1,1, 0,0,1,1, 2,2,1,1, 2,2,1,1],
    [0,0,0,0, 0,0,0,0, 1,1,1,1, 2,2,2,2], [0,0,0,0, 1,1,1,1, 1,1,1,1, 2,2,2,2],
    [0,0,0,0, 1,1,1,1, 2,2,2,2, 2,2,2,2], [0,0,1,2, 0,0,1,2, 0,0,1,2, 0,0,1,2],
    [0,1,1,2, 0,1,1,2, 0,1,1,2, 0,1,1,2], [0,1,2,2, 0,1,2,2, 0,1,2,2, 0,1,2,2],
    [0,0,1,1, 0,1,1,2, 1,1,2,2, 1,2,2,2], [0,0,1,1, 2,0,0,1, 2,2,0,0, 2,2,2,0],
    [0,0,0,1, 0,0,1,1, 0,1,1,2, 1,1,2,2], [0,1,1,1, 0,0,1,1, 2,0,0,1, 2,2,0,0],
    [0,0,0,0, 1,1,2,2, 1,1,2,2, 1,1,2,2], [0,0,2,2, 0,0,2,2, 0,0,2,2, 1,1,1,1],
    [0,1,1,1, 0,1,1,1, 0,2,2,2, 0,2,2,2], [0,0,0,1, 0,0,0,1, 2,2,2,1, 2,2,2,1],
    [0,0,0,0, 0,0,1,1, 0,1,2,2, 0,1,2,2], [0,0,0,0, 1,1,0,0, 2,2,1,0, 2,2,1,0],
    [0,1,2,2, 0,1,2,2, 0,0,1,1, 0,0,0,0], [0,0,1,2, 0,0,1,2, 1,1,2,2, 2,2,2,2],
    [0,1,1,0, 1,2,2,1, 1,2,2,1, 0,1,1,0], [0,0,0,0, 0,1,1,0, 1,2,2,1, 1,2,2,1],
    [0,0,2,2, 1,1,0,2, 1,1,0,2, 0,0,2,2], [0,1,1,0, 0,1,1,0, 2,0,0,2, 2,2,2,2],
    [0,0,1,1, 0,1,2,2, 0,1,2,2, 0,0,1,1], [0,0,0,0, 2,0,0,0, 2,2,1,1, 2,2,2,1],
    [0,0,0,0, 0,0,0,2, 1,1,2,2, 1,2,2,2], [0,2,2,2, 0,0,2,2, 0,0,1,2, 0,0,1,1],
    [0,0,1,1, 0,0,1,2, 0,0,2,2, 0,2,2,2], [0,1,2,0, 0,1,2,0, 0,1,2,0, 0,1,2,0],
    [0,0,0,0, 1,1,1,1, 2,2,2,2, 0,0,0,0], [0,1,2,0, 1,2,0,1, 2,0,1,2, 0,1,2,0],
    [0,1,2,0, 2,0,1,2, 1,2,0,1, 0,1,2,0], [0,0,1,1, 2,2,0,0, 1,1,2,2, 0,0,1,1],
    [0,0,1,1, 1,1,2,2, 2,2,0,0, 0,0,1,1], [0,1,0,1, 0,1,0,1, 2,2,2,2, 2,2,2,2],
    [0,0,0,0, 0,0,0,0, 2,1,2,1, 2,1,2,1], [0,0,2,2, 1,1,2,2, 0,0,2,2, 1,1,2,2],
    [0,0,2,2, 0,0,1,1, 0,0,2,2, 0,0,1,1], [0,2,2,0, 1,2,2,1, 0,2,2,0, 1,2,2,1],
    [0,1,0,1, 2,2,2,2, 2,2,2,2, 0,1,0,1], [0,0,0,0, 2,1,2,1, 2,1,2,1, 2,1,2,1],
    [0,1,0,1, 0,1,0,1, 0,1,0,1, 2,2,2,2], [0,2,2,2, 0,1,1,1, 0,2,2,2, 0,1,1,1],
    [0,0,0,2, 1,1,1,2, 0,0,0,2, 1,1,1,2], [0,0,0,0, 2,1,1,2, 2,1,1,2, 2,1,1,2],
    [0,2,2,2, 0,1,1,1, 0,1,1,1, 0,2,2,2], [0,0,0,2, 1,1,1,2, 1,1,1,2, 0,0,0,2],
    [0,1,1,0, 0,1,1,0, 0,1,1,0, 2,2,2,2], [0,0,0,0, 0,0,0,0, 2,1,1,2, 2,1,1,2],
    [0,1,1,0, 0,1,1,0, 2,2,2,2, 2,2,2,2], [0,0,2,2, 0,0,1,1, 0,0,1,1, 0,0,2,2],
    [0,0,2,2, 1,1,2,2, 1,1,2,2, 0,0,2,2], [0,0,0,0, 0,0,0,0, 0,0,0,0, 2,1,1,2],
    [0,0,0,2, 0,0,0,1, 0,0,0,2, 0,0,0,1], [0,2,2,2, 1,2,2,2, 0,2,2,2, 1,2,2,2],
    [0,1,0,1, 2,2,2,2, 2,2,2,2, 2,2,2,2], [0,1,1,1, 2,0,1,1, 2,2,0,1, 2,2,2,0],
]

assert len(P2_TABLE) == 64 and len(P3_TABLE) == 64

def pack_part2(row):
    assert len(row) == 16 and row[0] == 0 and 1 in row
    v = 0
    for i, s in enumerate(row):
        assert s in (0, 1)
        v |= (s << i)
    return v

def pack_part3(row):
    assert len(row) == 16 and row[0] == 0 and 1 in row and 2 in row
    v = 0
    for i, s in enumerate(row):
        assert s in (0, 1, 2)
        v |= (s << (i * 2))
    return v

P2_PACKED = [pack_part2(r) for r in P2_TABLE]
P3_PACKED = [pack_part3(r) for r in P3_TABLE]

# Official Khronos BPTC Data Format Specification v1.3 Anchor Index Tables
# (BC6H uses ANCHOR2[0..31]; BC7 uses ANCHOR2[0..63], ANCHOR3A[0..63], ANCHOR3B[0..63]).
ANCHOR2 = [
    15, 15, 15, 15, 15, 15, 15, 15,
    15, 15, 15, 15, 15, 15, 15, 15,
    15,  2,  8,  2,  2,  8,  8, 15,
     2,  8,  2,  2,  8,  8,  2,  2,
    15, 15,  6,  8,  2,  8, 15, 15,
     2,  8,  2,  2,  2, 15, 15,  6,
     6,  2,  6,  8, 15, 15,  2,  2,
    15, 15, 15, 15, 15,  2,  2, 15,
]
ANCHOR3A = [
     3,  3, 15, 15,  8,  3, 15, 15,
     8,  8,  6,  6,  6,  5,  3,  3,
     3,  3,  8, 15,  3,  3,  6, 10,
     5,  8,  8,  6,  8,  5, 15, 15,
     8, 15,  3,  5,  6, 10,  8, 15,
    15,  3, 15,  5, 15, 15, 15, 15,
     3, 15,  5,  5,  5,  8,  5, 10,
     5, 10,  8, 13, 15, 12,  3,  3,
]
ANCHOR3B = [
    15,  8,  8,  3, 15, 15,  3,  8,
    15, 15, 15, 15, 15, 15, 15,  8,
    15,  8, 15,  3, 15,  8, 15,  8,
     3, 15,  6, 10, 15, 15, 10,  8,
    15,  3, 15, 10, 10,  8,  9, 10,
     6, 15,  8, 15,  3,  6,  6,  8,
    15,  3, 15, 15, 15, 15, 15, 15,
    15, 15, 15, 15,  3, 15, 15,  8,
]

# Verify every anchor points to its exact subset in the Khronos partition tables
for _p in range(64):
    assert P2_TABLE[_p][ANCHOR2[_p]] == 1, f"bad ANCHOR2[{_p}]"
    assert P3_TABLE[_p][ANCHOR3A[_p]] == 1, f"bad ANCHOR3A[{_p}]"
    assert P3_TABLE[_p][ANCHOR3B[_p]] == 2, f"bad ANCHOR3B[{_p}]"

def fmt_u32_list(vals):
    return ", ".join(f"0x{v:08x}u" for v in vals)

def fmt_uint_list(vals):
    return ", ".join(f"{v}u" for v in vals)

COMMON_HEADER = """#version 450
layout(local_size_x = 8, local_size_y = 8, local_size_z = 1) in;
layout(set = 0, binding = 0) readonly buffer SrcBuf { uint data[]; } u_src;
layout(push_constant) uniform PC {
    uint src_u32_offset;
    uint row_blocks;
    uint slice_blocks;
    uint dst_x;
    uint dst_y;
    uint dst_z;
    uint extent_w;
    uint extent_h;
    uint mode_flags;
} pc;
"""

SHADERS = {}

# -------- BC1 (RGB & RGBA, UNORM & SRGB via rgba8) --------
SHADERS["bc1"] = COMMON_HEADER + """
layout(set = 0, binding = 1, rgba8) writeonly uniform image2DArray u_dst;

vec3 rgb565(uint c) {
    uint r = (c >> 11u) & 31u; r = (r << 3u) | (r >> 2u);
    uint g = (c >> 5u)  & 63u; g = (g << 2u) | (g >> 4u);
    uint b =  c         & 31u; b = (b << 3u) | (b >> 2u);
    return vec3(float(r), float(g), float(b));
}

void main() {
    uint lx = gl_GlobalInvocationID.x;
    uint ly = gl_GlobalInvocationID.y;
    uint lz = gl_GlobalInvocationID.z;
    if (lx >= pc.extent_w || ly >= pc.extent_h) return;

    uint bx = lx >> 2u;
    uint by = ly >> 2u;
    uint blk_idx = lz * pc.slice_blocks + by * pc.row_blocks + bx;
    uint base = pc.src_u32_offset + blk_idx * 2u;
    uint w0 = u_src.data[base];
    uint w1 = u_src.data[base + 1u];

    uint c0_raw = w0 & 0xFFFFu;
    uint c1_raw = w0 >> 16u;
    vec3 c0 = rgb565(c0_raw);
    vec3 c1 = rgb565(c1_raw);

    uint ti = ((ly & 3u) << 2u) | (lx & 3u);
    uint code = (w1 >> (ti * 2u)) & 3u;

    vec4 out_col;
    if (c0_raw > c1_raw) {
        if (code == 0u)      out_col = vec4(c0, 255.0);
        else if (code == 1u) out_col = vec4(c1, 255.0);
        else if (code == 2u) out_col = vec4((2.0 * c0 + c1) / 3.0, 255.0);
        else                 out_col = vec4((c0 + 2.0 * c1) / 3.0, 255.0);
    } else {
        if (code == 0u)      out_col = vec4(c0, 255.0);
        else if (code == 1u) out_col = vec4(c1, 255.0);
        else if (code == 2u) out_col = vec4((c0 + c1) * 0.5, 255.0);
        else                 out_col = vec4(0.0, 0.0, 0.0, (pc.mode_flags != 0u) ? 0.0 : 255.0);
    }

    imageStore(u_dst, ivec3(int(pc.dst_x + lx), int(pc.dst_y + ly), int(pc.dst_z + lz)), out_col / 255.0);
}
"""

# -------- BC2 (Explicit 4-bit alpha + 4-color RGB) --------
SHADERS["bc2"] = COMMON_HEADER + """
layout(set = 0, binding = 1, rgba8) writeonly uniform image2DArray u_dst;

vec3 rgb565(uint c) {
    uint r = (c >> 11u) & 31u; r = (r << 3u) | (r >> 2u);
    uint g = (c >> 5u)  & 63u; g = (g << 2u) | (g >> 4u);
    uint b =  c         & 31u; b = (b << 3u) | (b >> 2u);
    return vec3(float(r), float(g), float(b));
}

void main() {
    uint lx = gl_GlobalInvocationID.x;
    uint ly = gl_GlobalInvocationID.y;
    uint lz = gl_GlobalInvocationID.z;
    if (lx >= pc.extent_w || ly >= pc.extent_h) return;

    uint bx = lx >> 2u;
    uint by = ly >> 2u;
    uint blk_idx = lz * pc.slice_blocks + by * pc.row_blocks + bx;
    uint base = pc.src_u32_offset + blk_idx * 4u;
    uint a_lo = u_src.data[base];
    uint a_hi = u_src.data[base + 1u];
    uint w0   = u_src.data[base + 2u];
    uint w1   = u_src.data[base + 3u];

    uint ti = ((ly & 3u) << 2u) | (lx & 3u);
    uint a4 = (ti < 8u) ? ((a_lo >> (ti * 4u)) & 0xFu) : ((a_hi >> ((ti - 8u) * 4u)) & 0xFu);
    uint a8 = (a4 << 4u) | a4;

    vec3 c0 = rgb565(w0 & 0xFFFFu);
    vec3 c1 = rgb565(w0 >> 16u);
    uint code = (w1 >> (ti * 2u)) & 3u;
    vec3 rgb;
    if (code == 0u)      rgb = c0;
    else if (code == 1u) rgb = c1;
    else if (code == 2u) rgb = (2.0 * c0 + c1) / 3.0;
    else                 rgb = (c0 + 2.0 * c1) / 3.0;

    imageStore(u_dst, ivec3(int(pc.dst_x + lx), int(pc.dst_y + ly), int(pc.dst_z + lz)),
               vec4(rgb, float(a8)) / 255.0);
}
"""

# -------- BC3 (Interpolated 8-bit alpha + 4-color RGB) --------
SHADERS["bc3"] = COMMON_HEADER + """
layout(set = 0, binding = 1, rgba8) writeonly uniform image2DArray u_dst;

vec3 rgb565(uint c) {
    uint r = (c >> 11u) & 31u; r = (r << 3u) | (r >> 2u);
    uint g = (c >> 5u)  & 63u; g = (g << 2u) | (g >> 4u);
    uint b =  c         & 31u; b = (b << 3u) | (b >> 2u);
    return vec3(float(r), float(g), float(b));
}

float decode_rgtc_u8(uint lo, uint hi, uint ti) {
    uint e0 = lo & 0xFFu;
    uint e1 = (lo >> 8u) & 0xFFu;
    uint bitpos = 16u + ti * 3u;
    uint idx;
    if (bitpos <= 29u) {
        idx = (lo >> bitpos) & 7u;
    } else if (bitpos >= 32u) {
        idx = (hi >> (bitpos - 32u)) & 7u;
    } else {
        uint lo_bits = 32u - bitpos;
        idx = ((lo >> bitpos) | (hi << lo_bits)) & 7u;
    }
    if (idx == 0u) return float(e0) / 255.0;
    if (idx == 1u) return float(e1) / 255.0;
    if (e0 > e1) {
        float w = float(idx - 1u);
        return ((7.0 - w) * float(e0) + w * float(e1)) / (7.0 * 255.0);
    } else {
        if (idx == 6u) return 0.0;
        if (idx == 7u) return 1.0;
        float w = float(idx - 1u);
        return ((5.0 - w) * float(e0) + w * float(e1)) / (5.0 * 255.0);
    }
}

void main() {
    uint lx = gl_GlobalInvocationID.x;
    uint ly = gl_GlobalInvocationID.y;
    uint lz = gl_GlobalInvocationID.z;
    if (lx >= pc.extent_w || ly >= pc.extent_h) return;

    uint bx = lx >> 2u;
    uint by = ly >> 2u;
    uint blk_idx = lz * pc.slice_blocks + by * pc.row_blocks + bx;
    uint base = pc.src_u32_offset + blk_idx * 4u;
    uint a_lo = u_src.data[base];
    uint a_hi = u_src.data[base + 1u];
    uint w0   = u_src.data[base + 2u];
    uint w1   = u_src.data[base + 3u];

    uint ti = ((ly & 3u) << 2u) | (lx & 3u);
    float alpha = decode_rgtc_u8(a_lo, a_hi, ti);

    vec3 c0 = rgb565(w0 & 0xFFFFu);
    vec3 c1 = rgb565(w0 >> 16u);
    uint code = (w1 >> (ti * 2u)) & 3u;
    vec3 rgb;
    if (code == 0u)      rgb = c0;
    else if (code == 1u) rgb = c1;
    else if (code == 2u) rgb = (2.0 * c0 + c1) / 3.0;
    else                 rgb = (c0 + 2.0 * c1) / 3.0;

    imageStore(u_dst, ivec3(int(pc.dst_x + lx), int(pc.dst_y + ly), int(pc.dst_z + lz)),
               vec4(rgb / 255.0, alpha));
}
"""

RGTC_FUNCS = """
float decode_rgtc_u8(uint lo, uint hi, uint ti) {
    uint e0 = lo & 0xFFu;
    uint e1 = (lo >> 8u) & 0xFFu;
    uint bitpos = 16u + ti * 3u;
    uint idx;
    if (bitpos <= 29u) {
        idx = (lo >> bitpos) & 7u;
    } else if (bitpos >= 32u) {
        idx = (hi >> (bitpos - 32u)) & 7u;
    } else {
        uint lo_bits = 32u - bitpos;
        idx = ((lo >> bitpos) | (hi << lo_bits)) & 7u;
    }
    if (idx == 0u) return float(e0) / 255.0;
    if (idx == 1u) return float(e1) / 255.0;
    if (e0 > e1) {
        float w = float(idx - 1u);
        return ((7.0 - w) * float(e0) + w * float(e1)) / (7.0 * 255.0);
    } else {
        if (idx == 6u) return 0.0;
        if (idx == 7u) return 1.0;
        float w = float(idx - 1u);
        return ((5.0 - w) * float(e0) + w * float(e1)) / (5.0 * 255.0);
    }
}

float decode_rgtc_s8(uint lo, uint hi, uint ti) {
    int e0_raw = int(bitfieldExtract(int(lo), 0, 8));
    int e1_raw = int(bitfieldExtract(int(lo), 8, 8));
    int e0 = (e0_raw == -128) ? -127 : e0_raw;
    int e1 = (e1_raw == -128) ? -127 : e1_raw;
    uint bitpos = 16u + ti * 3u;
    uint idx;
    if (bitpos <= 29u) {
        idx = (lo >> bitpos) & 7u;
    } else if (bitpos >= 32u) {
        idx = (hi >> (bitpos - 32u)) & 7u;
    } else {
        uint lo_bits = 32u - bitpos;
        idx = ((lo >> bitpos) | (hi << lo_bits)) & 7u;
    }
    if (idx == 0u) return float(e0) / 127.0;
    if (idx == 1u) return float(e1) / 127.0;
    if (e0_raw > e1_raw) {
        float w = float(idx - 1u);
        return ((7.0 - w) * float(e0) + w * float(e1)) / (7.0 * 127.0);
    } else {
        if (idx == 6u) return -1.0;
        if (idx == 7u) return 1.0;
        float w = float(idx - 1u);
        return ((5.0 - w) * float(e0) + w * float(e1)) / (5.0 * 127.0);
    }
}
"""

# -------- BC4 UNORM & SNORM --------
SHADERS["bc4_unorm"] = COMMON_HEADER + """
layout(set = 0, binding = 1, rgba8) writeonly uniform image2DArray u_dst;
""" + RGTC_FUNCS + """
void main() {
    uint lx = gl_GlobalInvocationID.x, ly = gl_GlobalInvocationID.y, lz = gl_GlobalInvocationID.z;
    if (lx >= pc.extent_w || ly >= pc.extent_h) return;
    uint base = pc.src_u32_offset + (lz * pc.slice_blocks + (ly >> 2u) * pc.row_blocks + (lx >> 2u)) * 2u;
    uint ti = ((ly & 3u) << 2u) | (lx & 3u);
    float r = decode_rgtc_u8(u_src.data[base], u_src.data[base + 1u], ti);
    imageStore(u_dst, ivec3(int(pc.dst_x + lx), int(pc.dst_y + ly), int(pc.dst_z + lz)), vec4(r, 0.0, 0.0, 1.0));
}
"""

SHADERS["bc4_snorm"] = COMMON_HEADER + """
layout(set = 0, binding = 1, rgba8_snorm) writeonly uniform image2DArray u_dst;
""" + RGTC_FUNCS + """
void main() {
    uint lx = gl_GlobalInvocationID.x, ly = gl_GlobalInvocationID.y, lz = gl_GlobalInvocationID.z;
    if (lx >= pc.extent_w || ly >= pc.extent_h) return;
    uint base = pc.src_u32_offset + (lz * pc.slice_blocks + (ly >> 2u) * pc.row_blocks + (lx >> 2u)) * 2u;
    uint ti = ((ly & 3u) << 2u) | (lx & 3u);
    float r = decode_rgtc_s8(u_src.data[base], u_src.data[base + 1u], ti);
    imageStore(u_dst, ivec3(int(pc.dst_x + lx), int(pc.dst_y + ly), int(pc.dst_z + lz)), vec4(r, 0.0, 0.0, 1.0));
}
"""

# -------- BC5 UNORM & SNORM --------
SHADERS["bc5_unorm"] = COMMON_HEADER + """
layout(set = 0, binding = 1, rgba8) writeonly uniform image2DArray u_dst;
""" + RGTC_FUNCS + """
void main() {
    uint lx = gl_GlobalInvocationID.x, ly = gl_GlobalInvocationID.y, lz = gl_GlobalInvocationID.z;
    if (lx >= pc.extent_w || ly >= pc.extent_h) return;
    uint base = pc.src_u32_offset + (lz * pc.slice_blocks + (ly >> 2u) * pc.row_blocks + (lx >> 2u)) * 4u;
    uint ti = ((ly & 3u) << 2u) | (lx & 3u);
    float r = decode_rgtc_u8(u_src.data[base], u_src.data[base + 1u], ti);
    float g = decode_rgtc_u8(u_src.data[base + 2u], u_src.data[base + 3u], ti);
    imageStore(u_dst, ivec3(int(pc.dst_x + lx), int(pc.dst_y + ly), int(pc.dst_z + lz)), vec4(r, g, 0.0, 1.0));
}
"""

SHADERS["bc5_snorm"] = COMMON_HEADER + """
layout(set = 0, binding = 1, rgba8_snorm) writeonly uniform image2DArray u_dst;
""" + RGTC_FUNCS + """
void main() {
    uint lx = gl_GlobalInvocationID.x, ly = gl_GlobalInvocationID.y, lz = gl_GlobalInvocationID.z;
    if (lx >= pc.extent_w || ly >= pc.extent_h) return;
    uint base = pc.src_u32_offset + (lz * pc.slice_blocks + (ly >> 2u) * pc.row_blocks + (lx >> 2u)) * 4u;
    uint ti = ((ly & 3u) << 2u) | (lx & 3u);
    float r = decode_rgtc_s8(u_src.data[base], u_src.data[base + 1u], ti);
    float g = decode_rgtc_s8(u_src.data[base + 2u], u_src.data[base + 3u], ti);
    imageStore(u_dst, ivec3(int(pc.dst_x + lx), int(pc.dst_y + ly), int(pc.dst_z + lz)), vec4(r, g, 0.0, 1.0));
}
"""

# -------- BC6H (All 14 Khronos HDR modes, UFLOAT & SFLOAT -> rgba16f) --------
SHADERS["bc6h"] = COMMON_HEADER + f"""
layout(set = 0, binding = 1, rgba16f) writeonly uniform image2DArray u_dst;

const uint P2_32[32] = uint[32]({fmt_u32_list(P2_PACKED[:32])});
const uint ANCHOR2_32[32] = uint[32]({fmt_uint_list(ANCHOR2[:32])});
const int W3[8]  = int[8](0, 9, 18, 27, 37, 46, 55, 64);
const int W4[16] = int[16](0, 4, 9, 13, 17, 21, 26, 30, 34, 38, 43, 47, 51, 55, 60, 64);

uint get_bits(uvec4 blk, uint pos, uint n) {{
    if (n == 0u) return 0u;
    uint w = pos >> 5u;
    uint b = pos & 31u;
    uint mask = (n == 32u) ? 0xFFFFFFFFu : ((1u << n) - 1u);
    uint v = blk[w] >> b;
    if (b + n > 32u) {{
        v |= blk[w + 1u] << (32u - b);
    }}
    return v & mask;
}}

uint get_bits_rev(uvec4 blk, uint pos, uint n) {{
    uint v = get_bits(blk, pos, n);
    uint r = 0u;
    for (uint i = 0u; i < n; i++) {{
        r = (r << 1u) | ((v >> i) & 1u);
    }}
    return r;
}}

int sext(int v, int bits) {{
    int sh = 32 - bits;
    return (v << sh) >> sh;
}}

int unquantize(int val, int prec, bool is_signed) {{
    if (!is_signed) {{
        if (prec >= 15) return val;
        if (val == 0) return 0;
        if (val == ((1 << prec) - 1)) return 0xFFFF;
        return ((val << 16) + 0x8000) >> prec;
    }} else {{
        if (prec >= 16) return val;
        bool neg = (val < 0);
        int s = neg ? -val : val;
        int u;
        if (s == 0) {{
            u = 0;
        }} else if (s >= ((1 << (prec - 1)) - 1)) {{
            u = 0x7FFF;
        }} else {{
            u = ((s << 15) + 0x4000) >> (prec - 1);
        }}
        return neg ? -u : u;
    }}
}}

float finish_unquantize(int val, bool is_signed) {{
    uint h;
    if (!is_signed) {{
        int v = (val * 31) >> 6;
        h = uint(clamp(v, 0, 0x7BFF));
    }} else {{
        int v = (val < 0) ? -(((-val) * 31) >> 5) : ((val * 31) >> 5);
        if (v < 0) {{
            h = 0x8000u | uint(min(-v, 0x7BFF));
        }} else {{
            h = uint(min(v, 0x7BFF));
        }}
    }}
    return unpackHalf2x16(h).x;
}}

void main() {{
    uint lx = gl_GlobalInvocationID.x, ly = gl_GlobalInvocationID.y, lz = gl_GlobalInvocationID.z;
    if (lx >= pc.extent_w || ly >= pc.extent_h) return;

    uint base = pc.src_u32_offset + (lz * pc.slice_blocks + (ly >> 2u) * pc.row_blocks + (lx >> 2u)) * 4u;
    uvec4 blk = uvec4(u_src.data[base], u_src.data[base + 1u], u_src.data[base + 2u], u_src.data[base + 3u]);
    bool is_signed = (pc.mode_flags != 0u);
    uint ti = ((ly & 3u) << 2u) | (lx & 3u);

    uint m2 = blk.x & 3u;
    uint m5 = blk.x & 31u;

    int ep_prec = 0;
    ivec3 d_bits = ivec3(0);
    bool transformed = true;
    bool two_sub = true;
    ivec3 e0 = ivec3(0), e1 = ivec3(0), e2 = ivec3(0), e3 = ivec3(0);
    bool valid = true;

    if (m2 == 0u) {{ // Mode 1: 2-sub, 10, (5,5,5), transformed
        ep_prec = 10; d_bits = ivec3(5, 5, 5);
        e0.r = int(get_bits(blk, 5u, 10u));
        e0.g = int(get_bits(blk, 15u, 10u));
        e0.b = int(get_bits(blk, 25u, 10u));
        e1.r = int(get_bits(blk, 35u, 5u));
        e1.g = int(get_bits(blk, 45u, 5u));
        e1.b = int(get_bits(blk, 55u, 5u));
        e2.r = int(get_bits(blk, 65u, 5u));
        e2.g = int(get_bits(blk, 41u, 4u) | (get_bits(blk, 2u, 1u) << 4u));
        e2.b = int(get_bits(blk, 61u, 4u) | (get_bits(blk, 3u, 1u) << 4u));
        e3.r = int(get_bits(blk, 71u, 5u));
        e3.g = int(get_bits(blk, 51u, 4u) | (get_bits(blk, 40u, 1u) << 4u));
        e3.b = int(get_bits(blk, 50u, 1u) | (get_bits(blk, 60u, 1u) << 1u) | (get_bits(blk, 70u, 1u) << 2u) | (get_bits(blk, 76u, 1u) << 3u) | (get_bits(blk, 4u, 1u) << 4u));
    }} else if (m2 == 1u) {{ // Mode 2: 2-sub, 7, (6,6,6), transformed
        ep_prec = 7; d_bits = ivec3(6, 6, 6);
        e0.r = int(get_bits(blk, 5u, 7u));
        e0.g = int(get_bits(blk, 15u, 7u));
        e0.b = int(get_bits(blk, 25u, 7u));
        e1.r = int(get_bits(blk, 35u, 6u));
        e1.g = int(get_bits(blk, 45u, 6u));
        e1.b = int(get_bits(blk, 55u, 6u));
        e2.r = int(get_bits(blk, 65u, 6u));
        e2.g = int(get_bits(blk, 41u, 4u) | (get_bits(blk, 24u, 1u) << 4u) | (get_bits(blk, 2u, 1u) << 5u));
        e2.b = int(get_bits(blk, 61u, 4u) | (get_bits(blk, 14u, 1u) << 4u) | (get_bits(blk, 22u, 1u) << 5u));
        e3.r = int(get_bits(blk, 71u, 6u));
        e3.g = int(get_bits(blk, 51u, 4u) | (get_bits(blk, 3u, 2u) << 4u));
        e3.b = int(get_bits(blk, 12u, 2u) | (get_bits(blk, 23u, 1u) << 2u) | (get_bits(blk, 32u, 1u) << 3u) | (get_bits(blk, 34u, 1u) << 4u) | (get_bits(blk, 33u, 1u) << 5u));
    }} else if (m5 == 2u) {{ // Mode 3: 2-sub, 11, (5,4,4), transformed
        ep_prec = 11; d_bits = ivec3(5, 4, 4);
        e0.r = int(get_bits(blk, 5u, 10u) | (get_bits(blk, 40u, 1u) << 10u));
        e0.g = int(get_bits(blk, 15u, 10u) | (get_bits(blk, 49u, 1u) << 10u));
        e0.b = int(get_bits(blk, 25u, 10u) | (get_bits(blk, 59u, 1u) << 10u));
        e1.r = int(get_bits(blk, 35u, 5u));
        e1.g = int(get_bits(blk, 45u, 4u));
        e1.b = int(get_bits(blk, 55u, 4u));
        e2.r = int(get_bits(blk, 65u, 5u));
        e2.g = int(get_bits(blk, 41u, 4u));
        e2.b = int(get_bits(blk, 61u, 4u));
        e3.r = int(get_bits(blk, 71u, 5u));
        e3.g = int(get_bits(blk, 51u, 4u));
        e3.b = int(get_bits(blk, 50u, 1u) | (get_bits(blk, 60u, 1u) << 1u) | (get_bits(blk, 70u, 1u) << 2u) | (get_bits(blk, 76u, 1u) << 3u));
    }} else if (m5 == 6u) {{ // Mode 4: 2-sub, 11, (4,5,4), transformed
        ep_prec = 11; d_bits = ivec3(4, 5, 4);
        e0.r = int(get_bits(blk, 5u, 10u) | (get_bits(blk, 39u, 1u) << 10u));
        e0.g = int(get_bits(blk, 15u, 10u) | (get_bits(blk, 50u, 1u) << 10u));
        e0.b = int(get_bits(blk, 25u, 10u) | (get_bits(blk, 59u, 1u) << 10u));
        e1.r = int(get_bits(blk, 35u, 4u));
        e1.g = int(get_bits(blk, 45u, 5u));
        e1.b = int(get_bits(blk, 55u, 4u));
        e2.r = int(get_bits(blk, 65u, 4u));
        e2.g = int(get_bits(blk, 41u, 4u) | (get_bits(blk, 75u, 1u) << 4u));
        e2.b = int(get_bits(blk, 61u, 4u));
        e3.r = int(get_bits(blk, 71u, 4u));
        e3.g = int(get_bits(blk, 51u, 4u) | (get_bits(blk, 40u, 1u) << 4u));
        e3.b = int(get_bits(blk, 69u, 1u) | (get_bits(blk, 60u, 1u) << 1u) | (get_bits(blk, 70u, 1u) << 2u) | (get_bits(blk, 76u, 1u) << 3u));
    }} else if (m5 == 10u) {{ // Mode 5: 2-sub, 11, (4,4,5), transformed
        ep_prec = 11; d_bits = ivec3(4, 4, 5);
        e0.r = int(get_bits(blk, 5u, 10u) | (get_bits(blk, 39u, 1u) << 10u));
        e0.g = int(get_bits(blk, 15u, 10u) | (get_bits(blk, 49u, 1u) << 10u));
        e0.b = int(get_bits(blk, 25u, 10u) | (get_bits(blk, 60u, 1u) << 10u));
        e1.r = int(get_bits(blk, 35u, 4u));
        e1.g = int(get_bits(blk, 45u, 4u));
        e1.b = int(get_bits(blk, 55u, 5u));
        e2.r = int(get_bits(blk, 65u, 4u));
        e2.g = int(get_bits(blk, 41u, 4u));
        e2.b = int(get_bits(blk, 61u, 4u) | (get_bits(blk, 40u, 1u) << 4u));
        e3.r = int(get_bits(blk, 71u, 4u));
        e3.g = int(get_bits(blk, 51u, 4u));
        e3.b = int(get_bits(blk, 50u, 1u) | (get_bits(blk, 69u, 1u) << 1u) | (get_bits(blk, 70u, 1u) << 2u) | (get_bits(blk, 76u, 1u) << 3u) | (get_bits(blk, 75u, 1u) << 4u));
    }} else if (m5 == 14u) {{ // Mode 6: 2-sub, 9, (5,5,5), transformed
        ep_prec = 9; d_bits = ivec3(5, 5, 5);
        e0.r = int(get_bits(blk, 5u, 9u));
        e0.g = int(get_bits(blk, 15u, 9u));
        e0.b = int(get_bits(blk, 25u, 9u));
        e1.r = int(get_bits(blk, 35u, 5u));
        e1.g = int(get_bits(blk, 45u, 5u));
        e1.b = int(get_bits(blk, 55u, 5u));
        e2.r = int(get_bits(blk, 65u, 5u));
        e2.g = int(get_bits(blk, 41u, 4u) | (get_bits(blk, 24u, 1u) << 4u));
        e2.b = int(get_bits(blk, 61u, 4u) | (get_bits(blk, 14u, 1u) << 4u));
        e3.r = int(get_bits(blk, 71u, 5u));
        e3.g = int(get_bits(blk, 51u, 4u) | (get_bits(blk, 40u, 1u) << 4u));
        e3.b = int(get_bits(blk, 50u, 1u) | (get_bits(blk, 60u, 1u) << 1u) | (get_bits(blk, 70u, 1u) << 2u) | (get_bits(blk, 76u, 1u) << 3u) | (get_bits(blk, 34u, 1u) << 4u));
    }} else if (m5 == 18u) {{ // Mode 7: 2-sub, 8, (6,5,5), transformed
        ep_prec = 8; d_bits = ivec3(6, 5, 5);
        e0.r = int(get_bits(blk, 5u, 8u));
        e0.g = int(get_bits(blk, 15u, 8u));
        e0.b = int(get_bits(blk, 25u, 8u));
        e1.r = int(get_bits(blk, 35u, 6u));
        e1.g = int(get_bits(blk, 45u, 5u));
        e1.b = int(get_bits(blk, 55u, 5u));
        e2.r = int(get_bits(blk, 65u, 6u));
        e2.g = int(get_bits(blk, 41u, 4u) | (get_bits(blk, 24u, 1u) << 4u));
        e2.b = int(get_bits(blk, 61u, 4u) | (get_bits(blk, 14u, 1u) << 4u));
        e3.r = int(get_bits(blk, 71u, 6u));
        e3.g = int(get_bits(blk, 51u, 4u) | (get_bits(blk, 13u, 1u) << 4u));
        e3.b = int(get_bits(blk, 50u, 1u) | (get_bits(blk, 60u, 1u) << 1u) | (get_bits(blk, 23u, 1u) << 2u) | (get_bits(blk, 33u, 1u) << 3u) | (get_bits(blk, 34u, 1u) << 4u));
    }} else if (m5 == 22u) {{ // Mode 8: 2-sub, 8, (5,6,5), transformed
        ep_prec = 8; d_bits = ivec3(5, 6, 5);
        e0.r = int(get_bits(blk, 5u, 8u));
        e0.g = int(get_bits(blk, 15u, 8u));
        e0.b = int(get_bits(blk, 25u, 8u));
        e1.r = int(get_bits(blk, 35u, 5u));
        e1.g = int(get_bits(blk, 45u, 6u));
        e1.b = int(get_bits(blk, 55u, 5u));
        e2.r = int(get_bits(blk, 65u, 5u));
        e2.g = int(get_bits(blk, 41u, 4u) | (get_bits(blk, 24u, 1u) << 4u) | (get_bits(blk, 23u, 1u) << 5u));
        e2.b = int(get_bits(blk, 61u, 4u) | (get_bits(blk, 14u, 1u) << 4u));
        e3.r = int(get_bits(blk, 71u, 5u));
        e3.g = int(get_bits(blk, 51u, 4u) | (get_bits(blk, 40u, 1u) << 4u) | (get_bits(blk, 33u, 1u) << 5u));
        e3.b = int(get_bits(blk, 13u, 1u) | (get_bits(blk, 60u, 1u) << 1u) | (get_bits(blk, 70u, 1u) << 2u) | (get_bits(blk, 76u, 1u) << 3u) | (get_bits(blk, 34u, 1u) << 4u));
    }} else if (m5 == 26u) {{ // Mode 9: 2-sub, 8, (5,5,6), transformed
        ep_prec = 8; d_bits = ivec3(5, 5, 6);
        e0.r = int(get_bits(blk, 5u, 8u));
        e0.g = int(get_bits(blk, 15u, 8u));
        e0.b = int(get_bits(blk, 25u, 8u));
        e1.r = int(get_bits(blk, 35u, 5u));
        e1.g = int(get_bits(blk, 45u, 5u));
        e1.b = int(get_bits(blk, 55u, 6u));
        e2.r = int(get_bits(blk, 65u, 5u));
        e2.g = int(get_bits(blk, 41u, 4u) | (get_bits(blk, 24u, 1u) << 4u));
        e2.b = int(get_bits(blk, 61u, 4u) | (get_bits(blk, 14u, 1u) << 4u) | (get_bits(blk, 23u, 1u) << 5u));
        e3.r = int(get_bits(blk, 71u, 5u));
        e3.g = int(get_bits(blk, 51u, 4u) | (get_bits(blk, 40u, 1u) << 4u));
        e3.b = int(get_bits(blk, 50u, 1u) | (get_bits(blk, 13u, 1u) << 1u) | (get_bits(blk, 70u, 1u) << 2u) | (get_bits(blk, 76u, 1u) << 3u) | (get_bits(blk, 34u, 1u) << 4u) | (get_bits(blk, 33u, 1u) << 5u));
    }} else if (m5 == 30u) {{ // Mode 10: 2-sub, 6, (6,6,6), UNTRANSFORMED
        ep_prec = 6; transformed = false;
        e0.r = int(get_bits(blk, 5u, 6u));
        e0.g = int(get_bits(blk, 15u, 6u));
        e0.b = int(get_bits(blk, 25u, 6u));
        e1.r = int(get_bits(blk, 35u, 6u));
        e1.g = int(get_bits(blk, 45u, 6u));
        e1.b = int(get_bits(blk, 55u, 6u));
        e2.r = int(get_bits(blk, 65u, 6u));
        e2.g = int(get_bits(blk, 41u, 4u) | (get_bits(blk, 24u, 1u) << 4u) | (get_bits(blk, 21u, 1u) << 5u));
        e2.b = int(get_bits(blk, 61u, 4u) | (get_bits(blk, 14u, 1u) << 4u) | (get_bits(blk, 22u, 1u) << 5u));
        e3.r = int(get_bits(blk, 71u, 6u));
        e3.g = int(get_bits(blk, 51u, 4u) | (get_bits(blk, 11u, 1u) << 4u) | (get_bits(blk, 31u, 1u) << 5u));
        e3.b = int(get_bits(blk, 12u, 2u) | (get_bits(blk, 23u, 1u) << 2u) | (get_bits(blk, 32u, 1u) << 3u) | (get_bits(blk, 34u, 1u) << 4u) | (get_bits(blk, 33u, 1u) << 5u));
    }} else if (m5 == 3u) {{ // Mode 11: 1-sub, 10, (10,10,10), UNTRANSFORMED
        ep_prec = 10; transformed = false; two_sub = false;
        e0.r = int(get_bits(blk, 5u, 10u));
        e0.g = int(get_bits(blk, 15u, 10u));
        e0.b = int(get_bits(blk, 25u, 10u));
        e1.r = int(get_bits(blk, 35u, 10u));
        e1.g = int(get_bits(blk, 45u, 10u));
        e1.b = int(get_bits(blk, 55u, 10u));
    }} else if (m5 == 7u) {{ // Mode 12: 1-sub, 11, (9,9,9), transformed
        ep_prec = 11; d_bits = ivec3(9, 9, 9); two_sub = false;
        e0.r = int(get_bits(blk, 5u, 10u) | (get_bits(blk, 44u, 1u) << 10u));
        e0.g = int(get_bits(blk, 15u, 10u) | (get_bits(blk, 54u, 1u) << 10u));
        e0.b = int(get_bits(blk, 25u, 10u) | (get_bits(blk, 64u, 1u) << 10u));
        e1.r = int(get_bits(blk, 35u, 9u));
        e1.g = int(get_bits(blk, 45u, 9u));
        e1.b = int(get_bits(blk, 55u, 9u));
    }} else if (m5 == 11u) {{ // Mode 13: 1-sub, 12, (8,8,8), transformed
        ep_prec = 12; d_bits = ivec3(8, 8, 8); two_sub = false;
        e0.r = int(get_bits(blk, 5u, 10u) | (get_bits_rev(blk, 43u, 2u) << 10u));
        e0.g = int(get_bits(blk, 15u, 10u) | (get_bits_rev(blk, 53u, 2u) << 10u));
        e0.b = int(get_bits(blk, 25u, 10u) | (get_bits_rev(blk, 63u, 2u) << 10u));
        e1.r = int(get_bits(blk, 35u, 8u));
        e1.g = int(get_bits(blk, 45u, 8u));
        e1.b = int(get_bits(blk, 55u, 8u));
    }} else if (m5 == 15u) {{ // Mode 14: 1-sub, 16, (4,4,4), transformed
        ep_prec = 16; d_bits = ivec3(4, 4, 4); two_sub = false;
        e0.r = int(get_bits(blk, 5u, 10u) | (get_bits_rev(blk, 39u, 6u) << 10u));
        e0.g = int(get_bits(blk, 15u, 10u) | (get_bits_rev(blk, 49u, 6u) << 10u));
        e0.b = int(get_bits(blk, 25u, 10u) | (get_bits_rev(blk, 59u, 6u) << 10u));
        e1.r = int(get_bits(blk, 35u, 4u));
        e1.g = int(get_bits(blk, 45u, 4u));
        e1.b = int(get_bits(blk, 55u, 4u));
    }} else {{
        valid = false;
    }}

    if (!valid) {{
        imageStore(u_dst, ivec3(int(pc.dst_x + lx), int(pc.dst_y + ly), int(pc.dst_z + lz)), vec4(0.0, 0.0, 0.0, 1.0));
        return;
    }}

    if (is_signed) {{
        e0 = ivec3(sext(e0.r, ep_prec), sext(e0.g, ep_prec), sext(e0.b, ep_prec));
        if (!transformed) {{
            e1 = ivec3(sext(e1.r, ep_prec), sext(e1.g, ep_prec), sext(e1.b, ep_prec));
            if (two_sub) {{
                e2 = ivec3(sext(e2.r, ep_prec), sext(e2.g, ep_prec), sext(e2.b, ep_prec));
                e3 = ivec3(sext(e3.r, ep_prec), sext(e3.g, ep_prec), sext(e3.b, ep_prec));
            }}
        }}
    }}

    if (transformed) {{
        int mask = (1 << ep_prec) - 1;
        e1 = ivec3(sext(e1.r, d_bits.r), sext(e1.g, d_bits.g), sext(e1.b, d_bits.b));
        e1 = (e0 + e1) & mask;
        if (is_signed) e1 = ivec3(sext(e1.r, ep_prec), sext(e1.g, ep_prec), sext(e1.b, ep_prec));
        if (two_sub) {{
            e2 = ivec3(sext(e2.r, d_bits.r), sext(e2.g, d_bits.g), sext(e2.b, d_bits.b));
            e3 = ivec3(sext(e3.r, d_bits.r), sext(e3.g, d_bits.g), sext(e3.b, d_bits.b));
            e2 = (e0 + e2) & mask;
            e3 = (e0 + e3) & mask;
            if (is_signed) {{
                e2 = ivec3(sext(e2.r, ep_prec), sext(e2.g, ep_prec), sext(e2.b, ep_prec));
                e3 = ivec3(sext(e3.r, ep_prec), sext(e3.g, ep_prec), sext(e3.b, ep_prec));
            }}
        }}
    }}

    ivec3 a, b;
    int w;
    if (two_sub) {{
        uint part = get_bits(blk, 77u, 5u);
        uint subset = (P2_32[part] >> ti) & 1u;
        uint anc = ANCHOR2_32[part];
        // Compute bit offset in 46-bit index stream starting at bit 82
        uint ipos = 82u;
        for (uint k = 0u; k < ti; k++) {{
            ipos += (k == 0u || k == anc) ? 2u : 3u;
        }}
        uint ibits = (ti == 0u || ti == anc) ? 2u : 3u;
        uint idx = get_bits(blk, ipos, ibits);
        w = W3[idx];
        a = (subset == 0u) ? e0 : e2;
        b = (subset == 0u) ? e1 : e3;
    }} else {{
        // 1-subset: 63-bit index stream starting at bit 65 (texel 0 has 3 bits, others 4 bits)
        uint ipos = (ti == 0u) ? 65u : (64u + ti * 4u);
        uint ibits = (ti == 0u) ? 3u : 4u;
        uint idx = get_bits(blk, ipos, ibits);
        w = W4[idx];
        a = e0;
        b = e1;
    }}

    a = ivec3(unquantize(a.r, ep_prec, is_signed), unquantize(a.g, ep_prec, is_signed), unquantize(a.b, ep_prec, is_signed));
    b = ivec3(unquantize(b.r, ep_prec, is_signed), unquantize(b.g, ep_prec, is_signed), unquantize(b.b, ep_prec, is_signed));
    ivec3 interp = (a * (64 - w) + b * w + 32) >> 6;

    vec4 out_col = vec4(
        finish_unquantize(interp.r, is_signed),
        finish_unquantize(interp.g, is_signed),
        finish_unquantize(interp.b, is_signed),
        1.0
    );
    imageStore(u_dst, ivec3(int(pc.dst_x + lx), int(pc.dst_y + ly), int(pc.dst_z + lz)), out_col);
}}
"""

# -------- BC7 (All 8 Khronos modes 0..7, all 64 2-sub & 64 3-sub partitions -> rgba8) --------
SHADERS["bc7"] = COMMON_HEADER + f"""
layout(set = 0, binding = 1, rgba8) writeonly uniform image2DArray u_dst;

const uint P2[64] = uint[64]({fmt_u32_list(P2_PACKED)});
const uint P3[64] = uint[64]({fmt_u32_list(P3_PACKED)});
const uint A2[64] = uint[64]({fmt_uint_list(ANCHOR2)});
const uint A3A[64] = uint[64]({fmt_uint_list(ANCHOR3A)});
const uint A3B[64] = uint[64]({fmt_uint_list(ANCHOR3B)});

const uint NS[8]  = uint[8](3u, 2u, 3u, 2u, 1u, 1u, 1u, 2u);
const uint PB[8]  = uint[8](4u, 6u, 6u, 6u, 0u, 0u, 0u, 6u);
const uint RB[8]  = uint[8](0u, 0u, 0u, 0u, 2u, 2u, 0u, 0u);
const uint ISB[8] = uint[8](0u, 0u, 0u, 0u, 1u, 0u, 0u, 0u);
const uint CB[8]  = uint[8](4u, 6u, 5u, 7u, 5u, 7u, 7u, 5u);
const uint AB[8]  = uint[8](0u, 0u, 0u, 0u, 6u, 8u, 7u, 5u);
const uint EPB[8] = uint[8](1u, 0u, 0u, 1u, 0u, 0u, 1u, 1u);
const uint SPB[8] = uint[8](0u, 1u, 0u, 0u, 0u, 0u, 0u, 0u);
const uint IB1[8] = uint[8](3u, 3u, 2u, 2u, 2u, 2u, 4u, 2u);
const uint IB2[8] = uint[8](0u, 0u, 0u, 0u, 3u, 2u, 0u, 0u);

const uint W2[4]  = uint[4](0u, 21u, 43u, 64u);
const uint W3[8]  = uint[8](0u, 9u, 18u, 27u, 37u, 46u, 55u, 64u);
const uint W4[16] = uint[16](0u, 4u, 9u, 13u, 17u, 21u, 26u, 30u, 34u, 38u, 43u, 47u, 51u, 55u, 60u, 64u);

uint get_bits(uvec4 blk, uint pos, uint n) {{
    if (n == 0u) return 0u;
    uint w = pos >> 5u;
    uint b = pos & 31u;
    uint mask = (n == 32u) ? 0xFFFFFFFFu : ((1u << n) - 1u);
    uint v = blk[w] >> b;
    if (b + n > 32u) {{
        v |= blk[w + 1u] << (32u - b);
    }}
    return v & mask;
}}

uint expand8(uint v, uint bits) {{
    return (v << (8u - bits)) | (v >> (2u * bits - 8u));
}}

uint get_weight(uint bits, uint idx) {{
    if (bits == 2u) return W2[idx];
    if (bits == 3u) return W3[idx];
    return W4[idx];
}}

void main() {{
    uint lx = gl_GlobalInvocationID.x, ly = gl_GlobalInvocationID.y, lz = gl_GlobalInvocationID.z;
    if (lx >= pc.extent_w || ly >= pc.extent_h) return;

    uint base = pc.src_u32_offset + (lz * pc.slice_blocks + (ly >> 2u) * pc.row_blocks + (lx >> 2u)) * 4u;
    uvec4 blk = uvec4(u_src.data[base], u_src.data[base + 1u], u_src.data[base + 2u], u_src.data[base + 3u]);
    uint ti = ((ly & 3u) << 2u) | (lx & 3u);

    int lsb = findLSB(blk.x & 0xFFu);
    if (lsb < 0) {{
        imageStore(u_dst, ivec3(int(pc.dst_x + lx), int(pc.dst_y + ly), int(pc.dst_z + lz)), vec4(0.0));
        return;
    }}
    uint m = uint(lsb);
    uint pos = m + 1u;

    uint ns  = NS[m];
    uint pb  = PB[m];
    uint rb  = RB[m];
    uint isb = ISB[m];
    uint cb  = CB[m];
    uint ab  = AB[m];
    uint epb = EPB[m];
    uint spb = SPB[m];
    uint ib1 = IB1[m];
    uint ib2 = IB2[m];

    uint part = get_bits(blk, pos, pb); pos += pb;
    uint rot  = get_bits(blk, pos, rb); pos += rb;
    uint isel = get_bits(blk, pos, isb); pos += isb;

    uint subset = 0u;
    uint anc1 = 0u, anc2 = 0u;
    if (ns == 2u) {{
        subset = (P2[part] >> ti) & 1u;
        anc1 = A2[part];
    }} else if (ns == 3u) {{
        subset = (P3[part] >> (ti * 2u)) & 3u;
        anc1 = A3A[part];
        anc2 = A3B[part];
    }}

    uint nep = ns * 2u;
    uint r_off = pos;
    uint g_off = r_off + nep * cb;
    uint b_off = g_off + nep * cb;
    uint a_off = b_off + nep * cb;
    uint p_off = a_off + nep * ab;
    uint i1_off = p_off + nep * epb + ns * spb;

    uint ep0_i = subset * 2u;
    uint ep1_i = ep0_i + 1u;

    uvec4 c0, c1;
    c0.r = get_bits(blk, r_off + ep0_i * cb, cb);
    c1.r = get_bits(blk, r_off + ep1_i * cb, cb);
    c0.g = get_bits(blk, g_off + ep0_i * cb, cb);
    c1.g = get_bits(blk, g_off + ep1_i * cb, cb);
    c0.b = get_bits(blk, b_off + ep0_i * cb, cb);
    c1.b = get_bits(blk, b_off + ep1_i * cb, cb);
    if (ab > 0u) {{
        c0.a = get_bits(blk, a_off + ep0_i * ab, ab);
        c1.a = get_bits(blk, a_off + ep1_i * ab, ab);
    }} else {{
        c0.a = 255u;
        c1.a = 255u;
    }}

    uint cprec = cb;
    uint aprec = ab;
    if (epb != 0u) {{
        uint p0 = get_bits(blk, p_off + ep0_i, 1u);
        uint p1 = get_bits(blk, p_off + ep1_i, 1u);
        c0.rgb = (c0.rgb << 1u) | p0;
        c1.rgb = (c1.rgb << 1u) | p1;
        cprec++;
        if (ab > 0u) {{
            c0.a = (c0.a << 1u) | p0;
            c1.a = (c1.a << 1u) | p1;
            aprec++;
        }}
    }} else if (spb != 0u) {{
        uint ps = get_bits(blk, p_off + subset, 1u);
        c0.rgb = (c0.rgb << 1u) | ps;
        c1.rgb = (c1.rgb << 1u) | ps;
        cprec++;
    }}

    c0.r = expand8(c0.r, cprec); c1.r = expand8(c1.r, cprec);
    c0.g = expand8(c0.g, cprec); c1.g = expand8(c1.g, cprec);
    c0.b = expand8(c0.b, cprec); c1.b = expand8(c1.b, cprec);
    if (ab > 0u) {{
        c0.a = expand8(c0.a, aprec);
        c1.a = expand8(c1.a, aprec);
    }}

    // Primary index stream (anchors: 0, plus anc1 for ns>=2, plus anc2 for ns==3)
    uint idx1_pos = i1_off;
    for (uint k = 0u; k < ti; k++) {{
        bool is_anc = (k == 0u) || (ns >= 2u && k == anc1) || (ns == 3u && k == anc2);
        idx1_pos += is_anc ? (ib1 - 1u) : ib1;
    }}
    bool ti_anc = (ti == 0u) || (ns >= 2u && ti == anc1) || (ns == 3u && ti == anc2);
    uint idx1 = get_bits(blk, idx1_pos, ti_anc ? (ib1 - 1u) : ib1);

    uint wc = get_weight(ib1, idx1);
    uint wa = wc;

    if (ib2 > 0u) {{
        // Modes 4 & 5 always have ns==1 (single anchor at texel 0)
        uint i2_off = i1_off + (16u * ib1 - 1u);
        uint idx2_pos = i2_off + ((ti == 0u) ? 0u : (ti * ib2 - 1u));
        uint idx2 = get_bits(blk, idx2_pos, (ti == 0u) ? (ib2 - 1u) : ib2);
        uint w2 = get_weight(ib2, idx2);
        if (isel == 0u) {{
            wa = w2;
        }} else {{
            wc = w2;
            wa = get_weight(ib1, idx1);
        }}
    }}

    uvec4 res;
    res.r = (c0.r * (64u - wc) + c1.r * wc + 32u) >> 6u;
    res.g = (c0.g * (64u - wc) + c1.g * wc + 32u) >> 6u;
    res.b = (c0.b * (64u - wc) + c1.b * wc + 32u) >> 6u;
    res.a = (ab > 0u) ? ((c0.a * (64u - wa) + c1.a * wa + 32u) >> 6u) : 255u;

    if (rot == 1u)      {{ uint t = res.a; res.a = res.r; res.r = t; }}
    else if (rot == 2u) {{ uint t = res.a; res.a = res.g; res.g = t; }}
    else if (rot == 3u) {{ uint t = res.a; res.a = res.b; res.b = t; }}

    imageStore(u_dst, ivec3(int(pc.dst_x + lx), int(pc.dst_y + ly), int(pc.dst_z + lz)), vec4(res) / 255.0);
}}
"""


def compile_glsl(name: str, src: str) -> list[int]:
    with tempfile.TemporaryDirectory() as td:
        in_path = os.path.join(td, f"{name}.comp")
        out_path = os.path.join(td, f"{name}.spv")
        with open(in_path, "w", encoding="utf-8") as f:
            f.write(src)
        proc = subprocess.run(
            ["glslangValidator", "-V", "--target-env", "vulkan1.0", "-o", out_path, in_path],
            capture_output=True, text=True
        )
        if proc.returncode != 0:
            sys.stderr.write(f"ERROR compiling {name}.comp:\n{proc.stdout}\n{proc.stderr}\n")
            sys.exit(1)
        data = open(out_path, "rb").read()
        assert len(data) >= 20 and (len(data) & 3) == 0
        words = list(struct.unpack(f"<{len(data)//4}I", data))
        assert words[0] == 0x07230203
        return words


def main() -> None:
    lines = [
        "/*",
        " * This Source Code Form is subject to the terms of the Mozilla Public",
        " * License, v. 2.0. If a copy of the MPL was not distributed with this",
        " * file, You can obtain one at https://mozilla.org/MPL/2.0/.",
        " */",
        "/* Auto-generated by gpu/codegen/gen_bcn_shaders.py — DO NOT EDIT BY HAND.",
        " * Clean-room BC1..BC7 GPU compute decompression SPIR-V 1.0 shaders written from",
        " * the public Khronos Data Format Specification v1.3 (compiled via optional",
        " * build-time tool glslangValidator, Apache-2.0 / BSD-3-Clause). */",
        "#ifndef UPROOT_VK_BCN_SHADERS_H",
        "#define UPROOT_VK_BCN_SHADERS_H",
        "",
        "#include <stdint.h>",
        "",
    ]
    total_bytes = 0
    for name, src in SHADERS.items():
        words = compile_glsl(name, src)
        total_bytes += len(words) * 4
        print(f"  compiled {name:10s}: {len(words):5d} words ({len(words)*4:6d} bytes)")
        lines.append(f"static const uint32_t k_spv_{name}[] = {{")
        for i in range(0, len(words), 8):
            chunk = ", ".join(f"0x{w:08x}u" for w in words[i:i+8])
            lines.append(f"    {chunk},")
        lines.append("};")
        lines.append("")

    lines.append("#endif /* UPROOT_VK_BCN_SHADERS_H */")
    with open(OUT_HEADER, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    print(f"Generated {OUT_HEADER} ({total_bytes} bytes total across {len(SHADERS)} SPIR-V shaders)")


if __name__ == "__main__":
    main()
