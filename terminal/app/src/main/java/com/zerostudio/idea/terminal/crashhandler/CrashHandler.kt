package com.zerostudio.idea.terminal.crashhandler

import android.content.Context
import android.os.Build
import android.util.Log

/**
 * Terminal diagnostics compatibility facade.
 *
 * Runtime crash handling is owned by terminal:shared. This facade keeps the
 * app-facing event and diagnostic-report contract without duplicating handlers.
 */
object CrashHandler {
    private const val TAG = "ZeroStudio-Terminal"

    @JvmStatic
    fun event(message: String) {
        Log.i(TAG, message)
    }

    @JvmStatic
    fun report(context: Context): String = buildString {
        appendLine("ZeroStudio Terminal diagnostics")
        appendLine("Package: ${context.packageName}")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Supported ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("Terminal files: ${context.filesDir.absolutePath}")
        appendLine("Cache directory: ${context.cacheDir.absolutePath}")
    }
}
