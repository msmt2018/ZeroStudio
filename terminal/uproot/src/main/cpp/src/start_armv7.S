/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/* =========================================================================
 * start_armv7.S - ARMv7 EABI Freestanding Trampoline, Entry Point & Guest Jump
 *
 * Sections:
 *   .trampoline  - Fixed at 0x6f000000 (whitelisted by SECCOMP_RET_TRAP)
 *   .text._start - Process entry point (_start -> ulexec_main)
 *   .text        - Clean register handoff to guest ELF entry & rt_sigreturn restorer
 * ========================================================================= */

    .syntax unified
    .arm

    .section .trampoline, "ax", %progbits
    .balign 4
    .globl raw_syscall
    .type  raw_syscall, %function
raw_syscall:
    /* AAPCS32: r0=nr, r1=a0, r2=a1, r3=a2, [sp+0]=a3, [sp+4]=a4, [sp+8]=a5
     * Linux ARM EABI syscall: r7=nr, r0..r5=args, r0=return */
    push    {r4, r5, r7, lr}
    mov     r7, r0
    mov     r0, r1
    mov     r1, r2
    mov     r2, r3
    ldr     r3, [sp, #16]
    ldr     r4, [sp, #20]
    ldr     r5, [sp, #24]
    svc     #0
    .globl raw_syscall_svc_end
raw_syscall_svc_end:
    pop     {r4, r5, r7, pc}
    .size raw_syscall, .-raw_syscall

    .balign 4
    .globl ulexec_sigreturn_restorer
    .type  ulexec_sigreturn_restorer, %function
ulexec_sigreturn_restorer:
    /* Linux ARM EABI SYS_rt_sigreturn = 173.
     * Lives in .trampoline so Tier-1 SUD whitelists rt_sigreturn automatically. */
    mov     r7, #173
    svc     #0
    udf     #0
    .size ulexec_sigreturn_restorer, .-ulexec_sigreturn_restorer

    .balign 4
    .globl raw_clone_trampoline
    .type  raw_clone_trampoline, %function
raw_clone_trampoline:
    /* AAPCS32: r0=flags, r1=child_frame, r2=ptid, r3=tls, [sp+0]=ctid.
     * ARM EABI SYS_clone (120): r7=120, r0=flags, r1=newsp, r2=ptid, r3=tls, r4=ctid. */
    push    {r4, r7, lr}
    ldr     r4, [sp, #12]
    mov     r7, #120
    svc     #0
    cmp     r0, #0
    bne     1f
    /* Child thread (r0==0, sp==child_frame, 72-byte frame):
     * Optional vfork altstack switch (frame[17] @ [sp, #68]) via SYS_sigaltstack (186)
     * so CLONE_VFORK|CLONE_VM children never clobber parent's live sigaltstack! */
    ldr     r0, [sp, #68]
    cmp     r0, #0
    beq     2f
    mov     r1, #0
    mov     r7, #186            /* __NR_sigaltstack */
    svc     #0
2:
    /* Restore guest uc_sigmask (frame[15..16] @ [sp, #60]) via ARM EABI
     * SYS_rt_sigprocmask (175) before restoring guest regs & resuming guest PC. */
    mov     r0, #2              /* SIG_SETMASK */
    add     r1, sp, #60         /* &frame[15] = guest uc_sigmask */
    mov     r2, #0              /* oldset = NULL */
    mov     r3, #8              /* sigsetsize = 8 */
    mov     r7, #175            /* __NR_rt_sigprocmask */
    svc     #0
    mov     r12, sp
    ldmia   r12, {r0-r11}
    ldr     lr, [r12, #48]
    ldr     sp, [r12, #56]
    ldr     r12, [r12, #52]
    bx      r12
1:
    pop     {r4, r7, pc}
    .size raw_clone_trampoline, .-raw_clone_trampoline

    .section .text._start, "ax", %progbits
    .balign 4
    .globl _start
    .type  _start, %function
_start:
    /* Kernel passes initial stack pointer (argc, argv[], NULL, envp[], NULL, auxv[]) in sp. */
    mov     r0, sp
    bic     sp, r0, #7
    mov     fp, #0
    mov     lr, #0
    bl      ulexec_main
1:
    udf     #0
    b       1b
    .size _start, .-_start

    .section .text, "ax", %progbits
    .balign 4
    .globl ulexec_jump_guest
    .type  ulexec_jump_guest, %function
ulexec_jump_guest:
    /* r0 = guest_sp (8/16-byte aligned), r1 = guest_entry */
    mov     sp, r0
    mov     r12, r1
    mov     r0, #0
    mov     r1, #0
    mov     r2, #0
    mov     r3, #0
    mov     r4, #0
    mov     r5, #0
    mov     r6, #0
    mov     r7, #0
    mov     r8, #0
    mov     r9, #0
    mov     r10, #0
    mov     r11, #0
    mov     lr, #0
    bx      r12
    .size ulexec_jump_guest, .-ulexec_jump_guest
