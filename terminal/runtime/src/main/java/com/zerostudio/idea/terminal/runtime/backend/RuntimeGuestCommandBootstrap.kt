package com.zerostudio.idea.terminal.runtime.backend

/**
 * Executes the optional one-shot onboarding command before handing the PTY to
 * the interactive guest shell. A non-zero command exit terminates the session
 * so the onboarding coordinator can report the failure instead of waiting for
 * a success marker that will never be written.
 */
internal object RuntimeGuestCommandBootstrap {
    val script: String = """
        if [ -n "${'$'}{TERMIX_ROOTFS_COMMAND:-}" ]; then
          if /bin/bash -lc "${'$'}TERMIX_ROOTFS_COMMAND"; then
            echo "[ZeroStudio] Onboarding command completed"
          else
            _zs_status=${'$'}?
            echo "[ZeroStudio] Onboarding command failed with status ${'$'}_zs_status" >&2
            exit "${'$'}_zs_status"
          fi
          unset TERMIX_ROOTFS_COMMAND
        fi
    """.trimIndent()
}
