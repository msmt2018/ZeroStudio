package com.zerostudio.idea.terminal.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.zerostudio.idea.terminal.ui.screens.settings.Settings
import com.zerostudio.idea.terminal.ui.screens.settings.TerminalSettingsViewModel
import com.zerostudio.idea.terminal.ui.screens.deployment.RootfsDeploymentScreen
import com.zerostudio.idea.terminal.ui.screens.deployment.RootfsDeploymentViewModel
import com.zerostudio.idea.terminal.ui.screens.terminal.TerminalApplicationScreen
import com.zerostudio.idea.terminal.ui.screens.terminal.TerminalApplicationViewModel

private object TerminalApplicationRoutes {
    const val TERMINAL = "terminal"
    const val SETTINGS = "settings"
    const val DEPLOYMENT = "deployment"
}

/**
 * Navigation root for the standalone APK and embeddable module.
 * The caller supplies the ViewModels; all terminal behavior remains in Screens/ViewModels.
 */
@Composable
fun TerminalApplicationRootScreen(
    viewModel: TerminalApplicationViewModel,
    deploymentViewModel: RootfsDeploymentViewModel,
    settingsViewModel: TerminalSettingsViewModel,
    openDeploymentOnLaunch: Boolean = false,
    onExitRequested: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()

    fun openTerminalFromDeployment() {
        viewModel.refreshRootfs()
        navController.navigate(TerminalApplicationRoutes.TERMINAL) {
            popUpTo(TerminalApplicationRoutes.DEPLOYMENT) {
                inclusive = true
            }
            launchSingleTop = true
        }
    }

    fun leaveDeployment() {
        val returned = navController.popBackStack()
        if (!returned) {
            navController.navigate(TerminalApplicationRoutes.TERMINAL) {
                popUpTo(TerminalApplicationRoutes.DEPLOYMENT) {
                    inclusive = true
                }
                launchSingleTop = true
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = if (openDeploymentOnLaunch) {
            TerminalApplicationRoutes.DEPLOYMENT
        } else {
            TerminalApplicationRoutes.TERMINAL
        },
        modifier = modifier,
    ) {
        composable(TerminalApplicationRoutes.TERMINAL) {
            TerminalApplicationScreen(
                viewModel = viewModel,
                settingsViewModel = settingsViewModel,
                onExitRequested = onExitRequested,
                onOpenSettings = {
                    navController.navigate(TerminalApplicationRoutes.SETTINGS) {
                        launchSingleTop = true
                    }
                },
                onOpenDeployment = {
                    navController.navigate(TerminalApplicationRoutes.DEPLOYMENT) {
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(TerminalApplicationRoutes.SETTINGS) {
            Settings(navController = navController, viewModel = settingsViewModel)
        }
        composable(TerminalApplicationRoutes.DEPLOYMENT) {
            RootfsDeploymentScreen(
                viewModel = deploymentViewModel,
                onBack = ::leaveDeployment,
                onCompleted = ::openTerminalFromDeployment,
            )
        }
    }
}
