package com.zerostudio.idea.terminal.runtime.backend

/**
 * Shared guest shell bootstrap generator for PRoot, PRORoot and Chroot.
 * Always uses Kotlin raw strings (""") with ${'$'} so shell variables are
 * never accidentally emitted as literal ${'$'}.
 */
internal object GuestShellBootstrap {
    private const val DEFAULT_GUEST_PATH =
        "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

    fun buildInteractiveOrCommand(explicitExecLine: String? = null): String {
        val execSection = explicitExecLine ?: """
            if [ "${'$'}#" -gt 0 ]; then
              [ "${'$'}1" = "--" ] && shift
              exec "${'$'}@"
            fi
            if [ -n "${'$'}{TERMIX_GUEST_SHELL:-}" ] && [ -x "${'$'}TERMIX_GUEST_SHELL" ]; then
              exec "${'$'}TERMIX_GUEST_SHELL" -l
            elif [ -x /bin/bash ]; then
              exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then
              exec /usr/bin/bash -l
            elif [ -x /bin/sh ]; then
              exec /bin/sh -l
            else
              exec /usr/bin/sh -l
            fi
        """.trimIndent()

        return """
            set -eu
            export HOME="${'$'}{TERMIX_ROOTFS_HOME:-/root}"
            export TERM="${'$'}{TERM:-xterm-256color}"
            export LANG="${'$'}{LANG:-C.UTF-8}"
            export TMPDIR=/tmp
            export PATH="${'$'}{TERMIX_GUEST_PATH:-$DEFAULT_GUEST_PATH}"
            unset LD_LIBRARY_PATH
            if [ -f /opt/zerostudio/activate.sh ]; then . /opt/zerostudio/activate.sh; fi
            if [ -n "${'$'}{TERMIX_ENV_FILE:-}" ] && [ -f "${'$'}TERMIX_ENV_FILE" ]; then . "${'$'}TERMIX_ENV_FILE"; fi
            mkdir -p "${'$'}HOME" 2>/dev/null || true
            cd "${'$'}{TERMIX_ROOTFS_WORKDIR:-/}" 2>/dev/null || cd "${'$'}HOME" 2>/dev/null || cd /
            ${RuntimeGuestCommandBootstrap.script}
            $execSection
        """.trimIndent()
    }
}