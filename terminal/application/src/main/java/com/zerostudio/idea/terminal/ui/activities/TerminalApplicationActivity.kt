package com.zerostudio.idea.terminal.ui.activities

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.ui.screens.TerminalApplicationRootScreen
import com.zerostudio.idea.terminal.ui.screens.deployment.RootfsDeploymentViewModel
import com.zerostudio.idea.terminal.ui.screens.settings.TerminalSettingsEffect
import com.zerostudio.idea.terminal.ui.screens.settings.TerminalSettingsViewModel
import com.zerostudio.idea.terminal.ui.screens.terminal.TerminalApplicationViewModel
import com.zerostudio.idea.terminal.ui.theme.TermixTheme
import com.zerostudio.idea.terminal.ui.theme.colorscheme.ColorSchemeManager
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Thin APK host; terminal state and runtime session ownership live outside this Activity. */
class TerminalApplicationActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TerminalRuntimeBootstrap.attach(applicationContext)

        val viewModel = ViewModelProvider(this)[TerminalApplicationViewModel::class.java]
        val deploymentViewModel = ViewModelProvider(this)[RootfsDeploymentViewModel::class.java]
        val settingsViewModel = ViewModelProvider(this)[TerminalSettingsViewModel::class.java]

        applyStatusBarVisibility(
            statusBarVisible = settingsViewModel.state.value.statusBar,
            horizontalStatusBar = settingsViewModel.state.value.horizontalStatusBar,
            forceVisible = false,
        )

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsViewModel.effects.collect { effect ->
                    when (effect) {
                        is TerminalSettingsEffect.WindowChromeChanged -> {
                            applyStatusBarVisibility(
                                statusBarVisible = effect.statusBarVisible,
                                horizontalStatusBar = effect.horizontalStatusBar,
                                forceVisible = effect.forceStatusBarVisible,
                            )
                        }
                        TerminalSettingsEffect.TerminalAppearanceChanged -> Unit
                    }
                }
            }
        }

        setContent {
            val colorScheme by ColorSchemeManager.currentScheme
            TermixTheme(terminalColorScheme = colorScheme) {
                TerminalApplicationRootScreen(
                    viewModel = viewModel,
                    deploymentViewModel = deploymentViewModel,
                    settingsViewModel = settingsViewModel,
                    // The standalone APK is an installer-first experience. Notification
                    // re-entry also lands on this same deployment screen.
                    openDeploymentOnLaunch = true,
                    onExitRequested = { finish() },
                )
            }
        }
    }

    private fun applyStatusBarVisibility(
        statusBarVisible: Boolean,
        horizontalStatusBar: Boolean,
        forceVisible: Boolean,
    ) {
        val isLandscape =
            resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val visible = forceVisible || if (isLandscape) horizontalStatusBar else statusBarVisible
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (visible) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            controller.show(WindowInsetsCompat.Type.statusBars())
        } else {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.statusBars())
        }
    }
}
