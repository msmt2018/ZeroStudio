package com.zerostudio.idea.terminal.runtime

import android.app.Application
import com.zerostudio.idea.terminal.libcommons.application as terminalApplication
import com.zerostudio.idea.terminal.resources.Res as TerminalResources
import com.zerostudio.idea.terminal.shared.logger.Logger
import com.zerostudio.idea.terminal.shared.termux.TermuxConstants
import com.zerostudio.idea.terminal.shared.termux.file.TermuxFileUtils
import com.zerostudio.idea.terminal.shared.termux.settings.preferences.TermuxAppSharedPreferences
import com.zerostudio.idea.terminal.shared.termux.settings.properties.TermuxAppSharedProperties
import com.zerostudio.idea.terminal.shared.termux.shell.TermuxShellManager
import com.zerostudio.idea.terminal.shared.termux.shell.am.TermuxAmSocketServer
import com.zerostudio.idea.terminal.shared.termux.shell.command.environment.TermuxShellEnvironment
import com.zerostudio.idea.terminal.shared.termux.theme.TermuxThemeUtils

/**
 * Owns initialization of the Termux-compatible runtime used by the Terminal feature.
 *
 * The IDE Application delegates to this feature entry point instead of depending on
 * terminal:shared implementation details.
 */
object TerminalRuntimeInitializer {
    @Volatile
    private var initializedApplication: Application? = null

    @Synchronized
    fun initialize(application: Application) {
        // Always refresh these globals: Robolectric and process recreation can
        // supply a new Application instance while this object remains loaded.
        terminalApplication = application
        TerminalResources.application = application
        if (initializedApplication === application) return

        val context = application.applicationContext
        Logger.setDefaultLogTag(TermuxConstants.TERMUX_APP_NAME)
        Logger.logDebug("Starting Application")

        TermuxAppSharedPreferences.build(context)?.let { preferences ->
            preferences.setLogLevel(null, preferences.logLevel)
        }

        val properties = TermuxAppSharedProperties.init(context)
        TermuxShellManager.init(context)
        TermuxThemeUtils.setAppNightMode(properties.nightMode)

        val filesDirectoryError =
            TermuxFileUtils.isTermuxFilesDirectoryAccessible(application, true, true)
        val filesDirectoryAccessible = filesDirectoryError == null

        if (filesDirectoryAccessible) {
            Logger.logInfo(TERMUX_LOG_TAG, "Termux files directory is accessible")

            val appsDirectoryError = TermuxFileUtils.isAppsTermuxAppDirectoryAccessible(true, true)
            if (appsDirectoryError != null) {
                Logger.logErrorExtended(
                    TERMUX_LOG_TAG,
                    "Create apps/termux-app directory failed\n$appsDirectoryError",
                )
                return
            }

            TermuxAmSocketServer.setupTermuxAmSocketServer(context)
        } else {
            Logger.logErrorExtended(
                TERMUX_LOG_TAG,
                "Termux files directory is not accessible\n$filesDirectoryError",
            )
        }

        TermuxShellEnvironment.init(application)
        if (filesDirectoryAccessible) {
            TermuxShellEnvironment.writeEnvironmentToFile(application)
        }

        initializedApplication = application
    }

    private const val TERMUX_LOG_TAG = "ZeroStudio-Terminal"
}
