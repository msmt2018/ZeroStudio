package com.zerostudio.idea.terminal.runtime.backend.chroot

/**
 * User-visible disclosure that must be presented before setting
 * rootAccessConfirmed=true in a terminal session request.
 */
object ChrootConsentDisclosure {
    const val title = "Enable Chroot with root access?"
    const val message =
        "Chroot runs the selected Linux filesystem with device-level root privileges. " +
            "ZeroStudio will ask your installed root manager to authorize this session."

    val details = listOf(
        "The root process can read and modify files accessible to root on this device.",
        "ZeroStudio creates a private mount namespace and mounts only the guest filesystems and selected shared paths required by the session.",
        "The guest Linux system shares the Android device kernel; this is not a virtual machine or a security boundary.",
        "Root access is requested from the installed su-compatible manager (including compatible Magisk, KernelSU and APatch installations).",
        "If root authorization, mount namespace isolation or required chroot utilities are unavailable, the session will not start.",
        "The session's root process and mount namespace are terminated during session shutdown; a forced device shutdown may interrupt normal cleanup, while namespace teardown remains the final isolation boundary.",
    )

    const val confirmLabel = "Request root access"
    const val cancelLabel = "Cancel"
}
