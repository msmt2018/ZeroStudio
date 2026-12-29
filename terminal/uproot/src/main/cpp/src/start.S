/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/* =========================================================================
 * start.S - ARM64 Freestanding Trampoline, Entry Point & Guest Jump
 *
 * Sections:
 *   .trampoline  - Fixed at 0x6f00000000 (whitelisted by SECCOMP_RET_TRAP)
 *   .text._start - Process entry point (_start -> ulexec_main)
 *   .text        - Clean register handoff to guest ELF entry
 * ========================================================================= */

    .section .trampoline, "ax", %progbits
    .balign 4
    .globl raw_syscall
    .type  raw_syscall, %function
raw_syscall:
    /* AAPCS64: x0=nr, x1=a0, x2=a1, x3=a2, x4=a3, x5=a4, x6=a5
     * Linux AArch64 syscall ABI: x8=nr, x0..x5=args, x0=return */
    mov     x8, x0
    mov     x0, x1
    mov     x1, x2
    mov     x2, x3
    mov     x3, x4
    mov     x4, x5
    mov     x5, x6
    svc     #0
    .globl raw_syscall_svc_end
raw_syscall_svc_end:
    ret
    .size raw_syscall, .-raw_syscall

    .section .text._start, "ax", %progbits
    .balign 4
    .globl _start
    .type  _start, %function
_start:
    /* Kernel passes initial stack pointer (argc, argv[], NULL, envp[], NULL, auxv[]) in sp. */
    mov     x0, sp
    and     sp, x0, #-16
    mov     x29, xzr
    mov     x30, xzr
    bl      ulexec_main
1:
    brk     #0
    b       1b
    .size _start, .-_start

    .section .text, "ax", %progbits
    .balign 4
    .globl ulexec_jump_guest
    .type  ulexec_jump_guest, %function
ulexec_jump_guest:
    /* x0 = guest_sp (16-byte aligned), x1 = guest_entry */
    mov     sp, x0
    mov     x16, x1
    mov     x0, xzr
    mov     x1, xzr
    mov     x2, xzr
    mov     x3, xzr
    mov     x4, xzr
    mov     x5, xzr
    mov     x6, xzr
    mov     x7, xzr
    mov     x8, xzr
    mov     x9, xzr
    mov     x10, xzr
    mov     x11, xzr
    mov     x12, xzr
    mov     x13, xzr
    mov     x14, xzr
    mov     x15, xzr
    mov     x17, xzr
    mov     x18, xzr
    mov     x19, xzr
    mov     x20, xzr
    mov     x21, xzr
    mov     x22, xzr
    mov     x23, xzr
    mov     x24, xzr
    mov     x25, xzr
    mov     x26, xzr
    mov     x27, xzr
    mov     x28, xzr
    mov     x29, xzr
    mov     x30, xzr
    /* VERIFY-ON-DEVICE(armv9-bti/android-15+): ret x16 sets PSTATE.BTYPE=0b00
     * (matching kernel ERET), preventing BTI SIGILL on PROT_BTI guest _start. */
    ret     x16
    .size ulexec_jump_guest, .-ulexec_jump_guest
