package me.rerere.rikkahub.utils

import android.content.Context
import android.util.Log
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/**
 * Persists the last uncaught application failure so the next launch can enter
 * Safe Mode instead of immediately repeating the same failing startup path.
 *
 * The previous process handler is always invoked after the diagnostic snapshot
 * is committed. This class never consumes an uncaught exception.
 */
object CrashHandler {
    private const val TAG = "RikkaHubCrashHandler"
    private const val PREFERENCES = "rikkahub_crash_state"
    private const val KEY_CRASHED = "crashed"
    private const val KEY_STACK_TRACE = "stack_trace"

    private val installed = AtomicBoolean(false)

    @Volatile
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    @JvmStatic
    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return

        val applicationContext = context.applicationContext
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            persistCrash(applicationContext, throwable)
            val delegate = previousHandler
            if (delegate != null) {
                delegate.uncaughtException(thread, throwable)
            } else {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
    }

    @JvmStatic
    fun hasCrashed(context: Context): Boolean =
        preferences(context).getBoolean(KEY_CRASHED, false)

    @JvmStatic
    fun getStackTrace(context: Context): String =
        preferences(context).getString(KEY_STACK_TRACE, "").orEmpty()

    @JvmStatic
    fun clearCrashed(context: Context) {
        preferences(context).edit()
            .remove(KEY_CRASHED)
            .remove(KEY_STACK_TRACE)
            .commit()
    }

    private fun persistCrash(context: Context, throwable: Throwable) {
        val stackTrace = throwable.stackTraceToString()
        val persisted = runCatching {
            preferences(context).edit()
                .putBoolean(KEY_CRASHED, true)
                .putString(KEY_STACK_TRACE, stackTrace)
                .commit()
        }.onFailure {
            Log.e(TAG, "Unable to persist crash diagnostics", it)
        }.getOrDefault(false)

        if (!persisted) {
            Log.e(TAG, "Crash diagnostics could not be committed", throwable)
        }
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
}
