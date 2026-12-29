/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/* =========================================================================
 * start_x86_64.S - x86_64 Freestanding Trampoline, Entry Point & Guest Jump
 *
 * Sections:
 *   .trampoline  - Fixed at 0x6f00000000 (whitelisted by SECCOMP_RET_TRAP)
 *   .text._start - Process entry point (_start -> ulexec_main)
 *   .text        - Clean register handoff to guest ELF entry & rt_sigreturn restorer
 * ========================================================================= */

    .section .trampoline, "ax", @progbits
    .balign 16
    .globl raw_syscall
    .type  raw_syscall, @function
raw_syscall:
    /* SysV AMD64 C ABI: rdi=nr, rsi=a0, rdx=a1, rcx=a2, r8=a3, r9=a4, 8(%rsp)=a5
     * Linux x86_64 syscall ABI: rax=nr, rdi=a0, rsi=a1, rdx=a2, r10=a3, r8=a4, r9=a5 */
    movq    %rdi, %rax
    movq    %rsi, %rdi
    movq    %rdx, %rsi
    movq    %rcx, %rdx
    movq    %r8,  %r10
    movq    %r9,  %r8
    movq    8(%rsp), %r9
    syscall
    .globl raw_syscall_svc_end
raw_syscall_svc_end:
    ret
    .size raw_syscall, .-raw_syscall

    .balign 16
    .globl ulexec_sigreturn_restorer
    .type  ulexec_sigreturn_restorer, @function
ulexec_sigreturn_restorer:
    /* Linux x86_64 requires SA_RESTORER calling SYS_rt_sigreturn (15).
     * Lives in .trampoline so Tier-1 SUD whitelists rt_sigreturn automatically. */
    movq    $15, %rax
    syscall
    ud2
    .size ulexec_sigreturn_restorer, .-ulexec_sigreturn_restorer

    .balign 16
    .globl raw_clone_trampoline
    .type  raw_clone_trampoline, @function
raw_clone_trampoline:
    /* SysV AMD64: rdi=flags, rsi=child_frame, rdx=ptid, rcx=ctid, r8=tls.
     * x86_64 SYS_clone (56): rax=56, rdi=flags, rsi=newsp, rdx=ptid, r10=ctid, r8=tls. */
    movq    $56, %rax
    movq    %rcx, %r10
    syscall
    testq   %rax, %rax
    jnz     1f
    /* Child thread (rax==0, rsp==child_frame):
     * Optional vfork altstack switch (frame[15] @ 120(%rsp)) via SYS_sigaltstack (131)
     * so CLONE_VFORK|CLONE_VM children never clobber parent's live sigaltstack! */
    movq    120(%rsp), %rdi
    testq   %rdi, %rdi
    jz      2f
    xorq    %rsi, %rsi
    movq    $131, %rax         /* __NR_sigaltstack */
    syscall
2:
    /* Restore guest uc_sigmask (frame[14] @ 112(%rsp)) via SYS_rt_sigprocmask (14)
     * before restoring guest GPRs and resuming guest RIP with rax==0. */
    movq    $14, %rax
    movq    $2, %rdi           /* SIG_SETMASK */
    leaq    112(%rsp), %rsi    /* &frame[14] = guest uc_sigmask */
    xorq    %rdx, %rdx         /* oldset = NULL */
    movq    $8, %r10           /* sigsetsize = 8 */
    syscall
    xorq    %rax, %rax
    movq    %rsp, %rcx
    movq    0(%rcx),   %rbx
    movq    8(%rcx),   %rbp
    movq    16(%rcx),  %r12
    movq    24(%rcx),  %r13
    movq    32(%rcx),  %r14
    movq    40(%rcx),  %r15
    movq    48(%rcx),  %rdi
    movq    56(%rcx),  %rsi
    movq    64(%rcx),  %rdx
    movq    72(%rcx),  %r8
    movq    80(%rcx),  %r9
    movq    88(%rcx),  %r10
    movq    96(%rcx),  %r11
    movq    104(%rcx), %rsp
    jmp     *%r11
1:
    ret
    .size raw_clone_trampoline, .-raw_clone_trampoline

    .section .text._start, "ax", @progbits
    .balign 16
    .globl _start
    .type  _start, @function
_start:
    /* Kernel passes initial stack pointer (argc, argv[], NULL, envp[], NULL, auxv[]) in %rsp. */
    xorq    %rbp, %rbp
    movq    %rsp, %rdi
    andq    $-16, %rsp
    call    ulexec_main
1:
    ud2
    jmp     1b
    .size _start, .-_start

    .section .text, "ax", @progbits
    .balign 16
    .globl ulexec_jump_guest
    .type  ulexec_jump_guest, @function
ulexec_jump_guest:
    /* rdi = guest_sp (16-byte aligned), rsi = guest_entry */
    movq    %rdi, %rsp
    movq    %rsi, %r11
    xorq    %rax, %rax
    xorq    %rbx, %rbx
    xorq    %rcx, %rcx
    xorq    %rdx, %rdx
    xorq    %rdi, %rdi
    xorq    %rsi, %rsi
    xorq    %rbp, %rbp
    xorq    %r8,  %r8
    xorq    %r9,  %r9
    xorq    %r10, %r10
    xorq    %r12, %r12
    xorq    %r13, %r13
    xorq    %r14, %r14
    xorq    %r15, %r15
    jmp     *%r11
    .size ulexec_jump_guest, .-ulexec_jump_guest
