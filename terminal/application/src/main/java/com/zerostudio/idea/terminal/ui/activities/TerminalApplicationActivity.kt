package com.zerostudio.idea.terminal.ui.activities

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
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
        applyStatusBarVisibility(settingsViewModel.state.value.statusBar)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsViewModel.effects.collect { effect ->
                    when (effect) {
                        is com.zerostudio.idea.terminal.ui.screens.settings.TerminalSettingsEffect.WindowChromeChanged -> {
                            applyStatusBarVisibility(effect.statusBarVisible)
                        }
                        com.zerostudio.idea.terminal.ui.screens.settings.TerminalSettingsEffect.TerminalAppearanceChanged -> Unit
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
                    openDeploymentOnLaunch = intent?.action == ACTION_OPEN_DEPLOYMENT,
                    onExitRequested = { finish() },
                )
            }
        }
    }

    private fun applyStatusBarVisibility(visible: Boolean) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (visible) controller.show(WindowInsetsCompat.Type.statusBars())
        else controller.hide(WindowInsetsCompat.Type.statusBars())
    }

    companion object {
        private const val ACTION_OPEN_DEPLOYMENT = "com.zerostudio.idea.action.OPEN_DEPLOYMENT"
    }
}
