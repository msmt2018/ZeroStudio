package com.zerostudio.idea.terminal.ui.activities

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.ui.screens.TerminalApplicationRootScreen
import com.zerostudio.idea.terminal.ui.screens.deployment.RootfsDeploymentViewModel
import com.zerostudio.idea.terminal.ui.screens.terminal.TerminalApplicationViewModel
import com.zerostudio.idea.terminal.ui.screens.settings.TerminalSettingsViewModel
import com.zerostudio.idea.terminal.ui.theme.TermixTheme
import com.zerostudio.idea.terminal.ui.theme.colorscheme.ColorSchemeManager

/** Thin APK host; terminal state and runtime session ownership live outside this Activity. */
class TerminalApplicationActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TerminalRuntimeBootstrap.attach(applicationContext)
        val viewModel = ViewModelProvider(this)[TerminalApplicationViewModel::class.java]
        val deploymentViewModel = ViewModelProvider(this)[RootfsDeploymentViewModel::class.java]
        val settingsViewModel = ViewModelProvider(this)[TerminalSettingsViewModel::class.java]
        setContent {
            val colorScheme by ColorSchemeManager.currentScheme
            TermixTheme(terminalColorScheme = colorScheme) {
                TerminalApplicationRootScreen(
                    viewModel = viewModel,
                    deploymentViewModel = deploymentViewModel,
                    settingsViewModel = settingsViewModel,
                    openDeploymentOnLaunch = intent?.action == ACTION_OPEN_DEPLOYMENT,
                    onExitRequested = { finish() },
                )
            }
        }
    }

    companion object {
        private const val ACTION_OPEN_DEPLOYMENT = "com.zerostudio.idea.action.OPEN_DEPLOYMENT"
    }
}
