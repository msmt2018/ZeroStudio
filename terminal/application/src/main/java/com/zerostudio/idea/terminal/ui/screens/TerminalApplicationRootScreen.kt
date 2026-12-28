package com.zerostudio.idea.terminal.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.zerostudio.idea.terminal.ui.screens.settings.Settings
import com.zerostudio.idea.terminal.ui.screens.terminal.TerminalApplicationScreen
import com.zerostudio.idea.terminal.ui.screens.terminal.TerminalApplicationViewModel

private object TerminalApplicationRoutes {
    const val TERMINAL = "terminal"
    const val SETTINGS = "settings"
}

/**
 * Navigation root for the standalone APK and embeddable module.
 * The caller supplies the ViewModel; all terminal behavior remains in Screens/ViewModels.
 */
@Composable
fun TerminalApplicationRootScreen(
    viewModel: TerminalApplicationViewModel,
    onExitRequested: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = TerminalApplicationRoutes.TERMINAL,
        modifier = modifier,
    ) {
        composable(TerminalApplicationRoutes.TERMINAL) {
            TerminalApplicationScreen(
                viewModel = viewModel,
                onExitRequested = onExitRequested,
                onOpenSettings = {
                    navController.navigate(TerminalApplicationRoutes.SETTINGS) {
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(TerminalApplicationRoutes.SETTINGS) {
            Settings(navController = navController)
        }
    }
}
