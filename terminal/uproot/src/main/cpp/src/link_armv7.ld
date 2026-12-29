/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/* Linker script for freestanding high-VA static ARMv7 (32-bit EABI) tdocker-ulexec.
 *
 * - Strictly W^X: separate R E (.text, .trampoline), R (.rodata), R W (.data/.bss)
 * - 64 KB (0x10000) aligned segments for universal page-size compatibility
 * - High 32-bit VA (0x6e000000 / 0x6f000000): safe inside 3 GB user VA space,
 *   avoids colliding with guest ET_EXEC (0x00010000) and ET_DYN PIE mappings.
 */

ENTRY(_start)

PHDRS {
    text      PT_LOAD      FLAGS(5); /* PF_R | PF_X */
    ro        PT_LOAD      FLAGS(4); /* PF_R        */
    data      PT_LOAD      FLAGS(6); /* PF_R | PF_W */
    tramp     PT_LOAD      FLAGS(5); /* PF_R | PF_X */
    gnu_stack PT_GNU_STACK FLAGS(6); /* PF_R | PF_W (non-exec stack; avoids READ_IMPLIES_EXEC on Linux < 5.8) */
}

SECTIONS {
    . = 0x6e000000;
    .text : ALIGN(0x10000) {
        *(.text._start)
        *(.text .text.*)
    } :text

    .rodata : ALIGN(0x10000) {
        *(.rodata .rodata.*)
    } :ro

    .data : ALIGN(0x10000) {
        LONG(0x554C4558); /* ensure non-zero p_filesz for older kernel elf_map */
        *(.data .data.*)
    } :data

    .bss : ALIGN(0x10000) {
        *(.bss .bss.* COMMON)
    } :data

    . = 0x6f000000;
    .trampoline : ALIGN(0x10000) {
        KEEP(*(.trampoline))
    } :tramp

    /DISCARD/ : {
        *(.comment)
        *(.note*)
        *(.eh_frame*)
        *(.ARM.exidx*)
        *(.ARM.extab*)
        *(.ARM.attributes*)
    }
}
