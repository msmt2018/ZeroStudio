/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * svc_bridge.S - AArch64 Userspace svc #0 Fast-Path GPR Bridge
 *
 * Entry contract from 24-byte per-site BTI-guarded veneer:
 *   +0:  bti  c                      // hint #34 (NOP on ARMv8.0-8.4)
 *   +4:  stp  x16, x30, [sp, #-16]!
 *   +8:  ldr  x16, [island]          // loads &svc_fast_bridge
 *   +12: blr  x16                    // x30 = veneer + 16
 *   +16: ldp  x16, x30, [sp], #16
 *   +20: b    svc_addr + 4
 *
 * Preserves all Linux AArch64 syscall-invariant state (x1..x15, x17, x18,
 * x19..x28 via AAPCS64 callee-save, x29, x30, NZCV; x16/guest x30 saved by
 * veneer) while returning the syscall result in x0.
 *
 * All AArch64 C compilation units are built with -mgeneral-regs-only, so
 * sigsys_dispatch_fast() and its callees never touch FP/NEON registers.
 */

#if defined(__aarch64__)

    .section .text, "ax", %progbits
    .balign 16
    .globl svc_fast_bridge
    .type  svc_fast_bridge, %function
svc_fast_bridge:
    /* VERIFY-ON-DEVICE(armv9-bti/android-15+): veneer invokes svc_fast_bridge
     * via blr x16 (PSTATE.BTYPE=0b10); hint #34 (bti c, 0xd503245f) is a 1-cycle
     * NOP on ARMv8.0-8.4 and prevents BTI SIGILL if .text is mapped PROT_BTI. */
    hint    #34
    /* Wave 2 #8: When guest installed >=1 inner seccomp-BPF filter, bounce via
     * a real non-trampoline svc #0 so the kernel enforces inner KILL/TRAP/ERRNO
     * and delivers genuine siginfo_t + ucontext_t to guest Trap::SigSys.
     * x16 is already saved on stack by the 24-byte veneer (+4: stp x16, x30). */
    adrp    x16, g_inner_bpf_count
    ldr     w16, [x16, :lo12:g_inner_bpf_count]
    cbnz    w16, guest_seccomp_bounce_svc
    sub     sp, sp, #176
    stp     x0,  x1,  [sp, #0]
    stp     x2,  x3,  [sp, #16]
    stp     x4,  x5,  [sp, #32]
    stp     x6,  x7,  [sp, #48]
    stp     x8,  x9,  [sp, #64]
    stp     x10, x11, [sp, #80]
    stp     x12, x13, [sp, #96]
    stp     x14, x15, [sp, #112]
    mrs     x9,  nzcv
    stp     x18, x9,  [sp, #128]
    stp     x29, x30, [sp, #144]
    str     x17,      [sp, #160]

    /* Linux AArch64 syscall ABI (x8=nr, x0..x5=a0..a5) ->
     * AAPCS64 call ABI (x0=nr, x1..x6=a0..a5). */
    mov     x6, x5
    mov     x5, x4
    mov     x4, x3
    mov     x3, x2
    mov     x2, x1
    mov     x1, x0
    mov     x0, x8
    bl      sigsys_dispatch_fast

    /* Restore all volatile GPRs & NZCV while keeping return value in x0. */
    ldr     x17,      [sp, #160]
    ldp     x29, x30, [sp, #144]
    ldp     x18, x9,  [sp, #128]
    msr     nzcv, x9
    ldp     x14, x15, [sp, #112]
    ldp     x12, x13, [sp, #96]
    ldp     x10, x11, [sp, #80]
    ldp     x8,  x9,  [sp, #64]
    ldp     x6,  x7,  [sp, #48]
    ldp     x4,  x5,  [sp, #32]
    ldp     x2,  x3,  [sp, #16]
    ldr     x1,       [sp, #8]
    add     sp, sp, #176
    ret
    .size svc_fast_bridge, .-svc_fast_bridge

    .balign 4
    .globl guest_seccomp_bounce_svc
    .type  guest_seccomp_bounce_svc, %function
guest_seccomp_bounce_svc:
    /* Non-trampoline svc #0 site in .text: x0..x5 and x8 are intact from guest;
     * veneer restores x16 and guest x30 right after ret. */
    svc     #0
    ret
    .size guest_seccomp_bounce_svc, .-guest_seccomp_bounce_svc

#endif /* __aarch64__ */

    .section .note.GNU-stack,"",@progbits
