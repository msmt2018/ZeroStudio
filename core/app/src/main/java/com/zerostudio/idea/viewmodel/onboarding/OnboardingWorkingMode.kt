/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.viewmodel.onboarding

/**
 * Stable persisted onboarding mode values retained for migration compatibility.
 * New Rootfs execution is owned by terminal:runtime and does not depend on
 * terminal:app's WorkingMode type.
 */
internal object OnboardingWorkingMode {
    const val ALPINE = 0
    const val ANDROID = 1
    const val ALPINE_ROOT = 2
    const val ARCH = 3
    const val ARCH_ROOT = 4
    const val UBUNTU = 5
    const val UBUNTU_ROOT = 6
    const val DEBIAN = 7
    const val DEBIAN_ROOT = 8
}
