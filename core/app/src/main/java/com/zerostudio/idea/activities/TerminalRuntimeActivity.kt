/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.activities

import androidx.compose.runtime.Composable
import com.zerostudio.idea.app.ComposeBaseActivity
import com.zerostudio.idea.terminal.ui.TerminalProductScreen

/** Host entry point for the terminal product; Linux processes remain owned by Terminal Runtime. */
class TerminalRuntimeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialRootfsId = intent.getStringExtra(EXTRA_ROOTFS_ID)
        val initialBackendId = intent.getStringExtra(EXTRA_BACKEND_ID)
        val autoStartSession = intent.getBooleanExtra(EXTRA_AUTO_START_SESSION, false)
        val rootAccessConfirmed = intent.getBooleanExtra(EXTRA_ROOT_ACCESS_CONFIRMED, false)
        setContent {
            ZeroStudioTheme {
                TerminalProductScreen(
                    onBack = { finish() },
                    initialRootfsId = initialRootfsId,
                    initialBackendId = initialBackendId,
                    autoStartSession = autoStartSession,
                    rootAccessConfirmed = rootAccessConfirmed,
                )
            }
        }
    }

    companion object {
        const val EXTRA_ROOTFS_ID = "com.zerostudio.idea.terminal.extra.ROOTFS_ID"
        const val EXTRA_BACKEND_ID = "com.zerostudio.idea.terminal.extra.BACKEND_ID"
        const val EXTRA_AUTO_START_SESSION = "com.zerostudio.idea.terminal.extra.AUTO_START_SESSION"
        const val EXTRA_ROOT_ACCESS_CONFIRMED = "com.zerostudio.idea.terminal.extra.ROOT_ACCESS_CONFIRMED"
    }
}
