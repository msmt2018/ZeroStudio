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
        "If root authorization, mount namespace isolation or required chroot utilities are unavailable, the session will not start. A later Chroot launch may request root again to terminate a namespace left by an interrupted previous session.",
        "Chroot is not a virtual machine or a security sandbox. A root process can potentially escape chroot or create processes in other namespaces; run only trusted guest software and commands.",
        "Chroot enters the guest filesystem and starts its shell; it does not boot a separate kernel or start systemd as PID 1. Services that require a full system boot must be started explicitly and may not work.",
    )

    const val confirmLabel = "Request root access"
    const val cancelLabel = "Cancel"
}
