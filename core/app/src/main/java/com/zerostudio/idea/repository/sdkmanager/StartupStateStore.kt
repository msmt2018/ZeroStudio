package com.zerostudio.idea.repository.sdkmanager

import android.content.Context
import androidx.preference.PreferenceManager
import com.zerostudio.idea.environment.EnvironmentManagerProvider
import java.io.File

/**
 * Persisted onboarding state plus minimal environment integrity anchors.
 *
 * The launcher reads a Boolean/schema and performs two direct stat-style checks.
 * Expensive JDK directory enumeration and SDK discovery happen only while
 * completing onboarding or when the user explicitly repairs the toolchain.
 */
object StartupStateStore {

  private const val PREF_COMPLETED = "startup.onboarding.completed"
  private const val PREF_SCHEMA = "startup.onboarding.schema"
  private const val PREF_JDK_EXECUTABLE = "startup.environment.jdkExecutable"
  private const val PREF_SDK_ANCHOR = "startup.environment.sdkAnchor"
  private const val CURRENT_SCHEMA = 1

  fun wasSetupMarkedComplete(context: Context): Boolean =
    PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_COMPLETED, false)

  fun isSetupComplete(context: Context): Boolean {
    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    if (!prefs.getBoolean(PREF_COMPLETED, false)) return false
    if (prefs.getInt(PREF_SCHEMA, 0) != CURRENT_SCHEMA) return false

    val jdkPath = prefs.getString(PREF_JDK_EXECUTABLE, null) ?: return false
    val sdkAnchorPath = prefs.getString(PREF_SDK_ANCHOR, null) ?: return false

    // Do not enumerate directories or inspect the full SDK package inventory here.
    val javaExecutable = File(jdkPath)
    val sdkAnchor = File(sdkAnchorPath)
    return javaExecutable.isFile && javaExecutable.canExecute() && sdkAnchor.isDirectory
  }

  /**
   * Called only after onboarding's full checks have passed.
   * Uses commit() intentionally: navigation must not race process death before
   * the completion marker and integrity anchors are durable.
   */
  fun markSetupComplete(context: Context): Boolean {
    val paths = EnvironmentManagerProvider.get(context).paths
    val jdkExecutable = sequenceOf(
        File(paths.prefix, "lib/jvm"),
        File(paths.prefix, "opt"),
    ).flatMap { root ->
      root.listFiles()?.asSequence()
          ?.filter(File::isDirectory)
          ?.map { File(it, "bin/java") }
          ?: emptySequence()
    }.firstOrNull { it.isFile && it.canExecute() } ?: return false
    val sdkAnchor = listOf("build-tools", "platform-tools", "cmdline-tools", "platforms")
        .asSequence()
        .map { File(paths.androidHome, it) }
        .firstOrNull(File::isDirectory) ?: return false

    return PreferenceManager.getDefaultSharedPreferences(context)
        .edit()
        .putBoolean(PREF_COMPLETED, true)
        .putInt(PREF_SCHEMA, CURRENT_SCHEMA)
        .putString(PREF_JDK_EXECUTABLE, jdkExecutable.absolutePath)
        .putString(PREF_SDK_ANCHOR, sdkAnchor.absolutePath)
        .commit()
  }

  fun invalidate(context: Context) {
    PreferenceManager.getDefaultSharedPreferences(context)
        .edit()
        .remove(PREF_COMPLETED)
        .remove(PREF_SCHEMA)
        .remove(PREF_JDK_EXECUTABLE)
        .remove(PREF_SDK_ANCHOR)
        .apply()
  }
}
