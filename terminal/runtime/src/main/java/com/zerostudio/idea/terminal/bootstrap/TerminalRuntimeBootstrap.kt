package com.zerostudio.idea.terminal.bootstrap

import android.app.Application
import android.content.Context
import com.zerostudio.idea.terminal.libcommons.application as termuxApplication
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
 * Process-scoped initialization for the Termux-compatible terminal runtime.
 *
 * This implementation belongs to terminal:runtime so every host application
 * (the IDE and the standalone Terminal APK) shares one implementation without
 * depending on terminal:app's legacy UI module.
 */
object TerminalRuntimeBootstrap {
    private val mutex = Mutex()

    @Volatile
    private var initialized = false

    /**
     * Assigns Termux process references without performing filesystem work.
     * This method is safe to call before the first runtime operation.
     */
    fun attach(context: Context) {
        val app = context.applicationContext as Application
        termuxApplication = app
    }

    /**
     * Initializes Termux process services exactly once per process.
     *
     * Filesystem preparation runs on IO. A failure to prepare the required
     * apps/termux-app directory is propagated so a later invocation can retry;
     * the process is never marked initialized after a partial bootstrap.
     */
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
                    if (appsError != null) {
                        val message =
                            "Unable to prepare apps/termux-app directory\\n$appsError"
                        Logger.logErrorExtended(TermuxConstants.TERMUX_APP_NAME, message)
                        throw IllegalStateException(message)
                    }

                    TermuxAmSocketServer.setupTermuxAmSocketServer(app)
                } else {
                    Logger.logErrorExtended(
                        TermuxConstants.TERMUX_APP_NAME,
                        "Termux files directory is not accessible\\n$filesError",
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
