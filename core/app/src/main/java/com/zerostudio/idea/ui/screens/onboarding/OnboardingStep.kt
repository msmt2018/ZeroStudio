/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.screens.onboarding

internal enum class OnboardingStep(val label: String) {
    Welcome("欢迎"),
    Permissions("权限申请"),
    Rootfs("容器与 Rootfs"),
    Toolchain("SDK 与工具链"),
    Installation("安装与初始化"),
}
