/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.domain.usecase.toolchain

data class OnboardingRootfsLaunchConfig(
    val rootfsId: String,
    val distribution: String,
    val archiveFileName: String,
    val environmentOverrides: Map<String, String>,
)
