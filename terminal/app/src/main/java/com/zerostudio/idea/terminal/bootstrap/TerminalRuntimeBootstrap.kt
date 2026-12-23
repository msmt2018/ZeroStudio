package com.zerostudio.idea.terminal.bootstrap

import android.app.Application
import android.content.Context
import com.zerostudio.idea.terminal.libcommons.application as termuxApplication
import com.zerostudio.idea.terminal.resources.Res as TermuxRes
import com.zerostudio.idea.terminal.shared.logger.Logger
import com.zerostudio.idea.terminal.shared.termux.TermuxConstants
import com.zerostudio.idea.terminal.shared.termux.file.TermuxFileUtils
import com.zerostudio.idea.terminal.shared.termux.settings.preferences.TermuxAppSharedPreferences
import com.zerostudio.idea.terminal.shared.termux.settings.properties.TermuxAppSharedProperties
import com.zerostudio.idea.terminal.shared.termux.shell.TermuxShellManager
import com.zerostudio.idea.terminal.shared.termux.shell.am.TermuxAmSocketServer
import com.zerostudio.idea.terminal.shared.termux.shell.command.environment.TermuxShellEnvironment
import com.zerostudio.idea.terminal.shared.termux.theme.TermuxThemeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Terminal process runtime. This is invoked by the terminal entry point, never by
 * IDEApplication, and all filesystem/service preparation runs on Dispatchers.IO.
 */
object TerminalRuntimeBootstrap {
    private val mutex = Mutex()
    @Volatile private var initialized = false

    /** Assigns Termux's process references without touching the filesystem. */
    fun attach(context: Context) {
        val app = context.applicationContext as Application
        termuxApplication = app
        TermuxRes.application = app
    }

    suspend fun ensureInitialized(context: Context) {
        if (initialized) return
        mutex.withLock {
            if (initialized) return
            attach(context)
            withContext(Dispatchers.IO) {
                val app = context.applicationContext

                Logger.setDefaultLogTag(TermuxConstants.TERMUX_APP_NAME)
                Logger.logDebug("Starting Terminal runtime")

                TermuxAppSharedPreferences.build(app)?.let { preferences ->
                    preferences.setLogLevel(null, preferences.logLevel)
                }
                val properties = TermuxAppSharedProperties.init(app)
                TermuxShellManager.init(app)
                TermuxThemeUtils.setAppNightMode(properties.nightMode)

                val filesError = TermuxFileUtils.isTermuxFilesDirectoryAccessible(app, true, true)
                val filesAccessible = filesError == null
                if (filesAccessible) {
                    val appsError = TermuxFileUtils.isAppsTermuxAppDirectoryAccessible(true, true)
                    if (appsError == null) {
                        TermuxAmSocketServer.setupTermuxAmSocketServer(app)
                    } else {
                        Logger.logErrorExtended(
                            TermuxConstants.TERMUX_APP_NAME,
                            "Unable to prepare apps/termux-app directory\n$appsError",
                        )
                    }
                } else {
                    Logger.logErrorExtended(
                        TermuxConstants.TERMUX_APP_NAME,
                        "Termux files directory is not accessible\n$filesError",
                    )
                }

                TermuxShellEnvironment.init(app)
                if (filesAccessible) {
                    TermuxShellEnvironment.writeEnvironmentToFile(app)
                }
            }
            initialized = true
        }
    }
}
