package com.zerostudio.idea.terminal.runtime.api

import android.os.Build

/**
 * Supported execution backends for a registered Rootfs.
 *
 * PRoot is the stable default. Proot-rs is opt-in and is exposed only when its
 * packaged ARM64 runtime can execute on this Android device. Chroot is deliberately
 * not advertised until a separately audited mount-namespace implementation exists.
 */
enum class RootfsRuntimeBackend(val id: String) {
    PROOT("proot"),
    PROROOT("proroot");

    companion object {
        fun parse(value: String?): RootfsRuntimeBackend =
            entries.firstOrNull { it.id == value } ?: PROOT

        fun isSupported(backend: RootfsRuntimeBackend): Boolean = when (backend) {
            PROOT -> true
            PROROOT -> Build.VERSION.SDK_INT >= 26 &&
                Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }
        }

        fun resolve(value: String?): RootfsRuntimeBackend {
            val requested = parse(value)
            return requested.takeIf(::isSupported) ?: PROOT
        }

        fun available(): List<RootfsRuntimeBackend> =
            entries.filter(::isSupported)
    }
}
