package com.zerostudio.idea.terminal.runtime.backend

/**
 * Executes the optional one-shot onboarding command before handing the PTY to
 * the interactive guest shell. Compatible with minimal Rootfs images that only
 * provide /bin/sh, while preserving non-zero exit codes under `set -eu`.
 */
internal object RuntimeGuestCommandBootstrap {
    val script: String = """
        if [ -n "${'$'}{TERMIX_ROOTFS_COMMAND:-}" ]; then
          _zs_status=0
          if [ -x /bin/bash ]; then
            /bin/bash -lc "${'$'}TERMIX_ROOTFS_COMMAND" || _zs_status=${'$'}?
          elif [ -x /usr/bin/bash ]; then
            /usr/bin/bash -lc "${'$'}TERMIX_ROOTFS_COMMAND" || _zs_status=${'$'}?
          else
            /bin/sh -c "${'$'}TERMIX_ROOTFS_COMMAND" || _zs_status=${'$'}?
          fi
          if [ "${'$'}_zs_status" -eq 0 ]; then
            echo "[ZeroStudio] Onboarding command completed"
          else
            echo "[ZeroStudio] Onboarding command failed with status ${'$'}_zs_status" >&2
            exit "${'$'}_zs_status"
          fi
          unset TERMIX_ROOTFS_COMMAND
        fi
    """.trimIndent()
}