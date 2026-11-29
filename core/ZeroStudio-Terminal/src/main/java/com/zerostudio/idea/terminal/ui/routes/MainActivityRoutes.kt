package com.zerostudio.idea.termux.ui.routes

sealed class MainActivityRoutes(val route: String) {
    data object Settings : MainActivityRoutes("settings")
    data object MainScreen : MainActivityRoutes("main")
}