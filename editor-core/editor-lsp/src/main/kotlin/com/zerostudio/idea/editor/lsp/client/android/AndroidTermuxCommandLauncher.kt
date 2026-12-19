package com.zerostudio.idea.editor.lsp.client

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.zerostudio.idea.editor.lsp.model.TermuxCommandConfig
import java.io.IOException

/** Starts background commands through Termux's documented RUN_COMMAND service. */
class AndroidTermuxCommandLauncher(
  context: Context,
) : TermuxCommandLauncher {
  private val appContext = context.applicationContext

  override fun launch(command: TermuxCommandConfig) {
    if (!isInstalled()) throw IOException("Termux is not installed")
    if (appContext.checkSelfPermission(RUN_COMMAND_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
      throw IOException("Termux RUN_COMMAND permission is not granted")
    }
    val executable = if (command.command.startsWith("/")) command.command else "$TERMUX_BIN/${command.command}"
    val intent = Intent(RUN_COMMAND_ACTION).apply {
      component = ComponentName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
      putExtra(EXTRA_PATH, executable)
      putExtra(EXTRA_ARGUMENTS, command.arguments.toTypedArray())
      putExtra(EXTRA_WORKDIR, command.workingDirectory ?: TERMUX_HOME)
      putExtra(EXTRA_BACKGROUND, true)
    }
    try {
      @Suppress("DEPRECATION")
      appContext.startService(intent)
    } catch (failure: SecurityException) {
      throw IOException("Termux refused to start ${command.command}: ${failure.message}", failure)
    } catch (failure: IllegalStateException) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        try {
          appContext.startForegroundService(intent)
        } catch (foregroundFailure: Throwable) {
          throw IOException("Cannot start Termux while the app is in the background", foregroundFailure)
        }
      } else {
        throw IOException("Cannot start Termux command service", failure)
      }
    }
  }

  private fun isInstalled(): Boolean = try {
    @Suppress("DEPRECATION")
    appContext.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
    true
  } catch (_: PackageManager.NameNotFoundException) {
    false
  }

  private companion object {
    const val TERMUX_PACKAGE = "com.termux"
    const val TERMUX_BIN = "/data/data/com.termux/files/usr/bin"
    const val TERMUX_HOME = "/data/data/com.termux/files/home"
    const val RUN_COMMAND_PERMISSION = "com.termux.permission.RUN_COMMAND"
    const val RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND"
    const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
    const val EXTRA_PATH = "com.termux.RUN_COMMAND_PATH"
    const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
  }
}
