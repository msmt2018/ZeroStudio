/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import android.app.AlarmManager
import android.content.ActivityNotFoundException
import androidx.activity.ComponentActivity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Looper
import android.provider.Settings
import androidx.annotation.MainThread
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Special app access categories; these are not Android runtime permissions. */
enum class ComposeSpecialAccess {
  OVERLAY,
  EXACT_ALARMS,
  ALL_FILES,
}

data class ComposeSpecialAccessSnapshot(
  val access: ComposeSpecialAccess,
  val isSupported: Boolean,
  val isGranted: Boolean,
)

data class ComposeSpecialAccessState(
  val accesses: Map<ComposeSpecialAccess, ComposeSpecialAccessSnapshot> =
    ComposeSpecialAccess.entries.associateWith { access ->
      ComposeSpecialAccessSnapshot(access, isSupported = false, isGranted = false)
    },
  val lastUpdatedAtElapsedRealtime: Long = 0L,
) {
  fun isGranted(access: ComposeSpecialAccess): Boolean =
    accesses[access]?.isGranted == true
}

/**
 * Owns special app-access inspection and Settings navigation for one Activity.
 *
 * It deliberately does not use ActivityResult permission contracts: these Settings screens do
 * not represent dangerous runtime permission requests. The host refreshes this state on resume,
 * which also covers returning from Settings and Activity recreation.
 */
class ComposeActivitySpecialAccessCoordinator(
  private val activity: ComponentActivity,
) : Closeable {

  private val closed = AtomicBoolean(false)
  private val alarmManager: AlarmManager? =
    activity.getSystemService(AlarmManager::class.java)

  private val mutableState = MutableStateFlow(ComposeSpecialAccessState())
  val state: StateFlow<ComposeSpecialAccessState> = mutableState.asStateFlow()

  init {
    refresh()
  }

  @MainThread
  fun refresh(): ComposeSpecialAccessState {
    checkMainThread()
    check(!closed.get()) { "Special access coordinator is closed" }

    val snapshots = ComposeSpecialAccess.entries.associateWith(::inspect)
    return ComposeSpecialAccessState(
      accesses = snapshots,
      lastUpdatedAtElapsedRealtime = android.os.SystemClock.elapsedRealtime(),
    ).also { mutableState.value = it }
  }

  /**
   * Opens the relevant system Settings screen when access is missing.
   *
   * @return true when a Settings Activity was launched; false when access is already available
   * or the access category is not applicable to this Android version.
   * @throws ActivityNotFoundException when neither the specific nor fallback Settings screen
   * can be opened.
   */
  @MainThread
  fun request(access: ComposeSpecialAccess): Boolean {
    checkMainThread()
    check(!closed.get()) { "Special access coordinator is closed" }

    val current = inspect(access)
    if (!current.isSupported || current.isGranted) {
      refresh()
      return false
    }

    val intents = ComposeSpecialAccessIntentFactory.create(
      access = access,
      packageName = activity.packageName,
      sdkInt = Build.VERSION.SDK_INT,
    )
    var lastFailure: ActivityNotFoundException? = null
    intents.forEach { intent ->
      try {
        activity.startActivity(intent)
        return true
      } catch (failure: ActivityNotFoundException) {
        lastFailure = failure
      }
    }
    throw lastFailure ?: ActivityNotFoundException(
      "No Settings Activity is available for special access: $access",
    )
  }

  @MainThread
  private fun inspect(access: ComposeSpecialAccess): ComposeSpecialAccessSnapshot {
    checkMainThread()
    val supported = ComposeSpecialAccessPolicy.isSupported(access, Build.VERSION.SDK_INT)
    val granted = when {
      !supported -> true
      access == ComposeSpecialAccess.OVERLAY -> android.provider.Settings.canDrawOverlays(activity)
      access == ComposeSpecialAccess.EXACT_ALARMS ->
        alarmManager?.canScheduleExactAlarms() == true
      access == ComposeSpecialAccess.ALL_FILES ->
        runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
      else -> false
    }
    return ComposeSpecialAccessSnapshot(
      access = access,
      isSupported = supported,
      isGranted = granted,
    )
  }

  private fun checkMainThread() {
    check(Looper.myLooper() == Looper.getMainLooper()) {
      "Special access platform operations must run on the main thread"
    }
  }

  override fun close() {
    closed.compareAndSet(false, true)
  }
}

internal object ComposeSpecialAccessPolicy {
  fun isSupported(access: ComposeSpecialAccess, sdkInt: Int): Boolean =
    when (access) {
      ComposeSpecialAccess.OVERLAY -> sdkInt >= Build.VERSION_CODES.M
      ComposeSpecialAccess.EXACT_ALARMS -> sdkInt >= Build.VERSION_CODES.S
      ComposeSpecialAccess.ALL_FILES -> sdkInt >= Build.VERSION_CODES.R
    }
}

internal object ComposeSpecialAccessIntentFactory {
  fun create(
    access: ComposeSpecialAccess,
    packageName: String,
    sdkInt: Int,
  ): List<Intent> {
    val packageUri = Uri.parse("package:$packageName")
    return when (access) {
      ComposeSpecialAccess.OVERLAY -> {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
        if (sdkInt < Build.VERSION_CODES.R) intent.data = packageUri
        listOf(intent)
      }
      ComposeSpecialAccess.EXACT_ALARMS -> listOf(
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).setData(packageUri),
      )
      ComposeSpecialAccess.ALL_FILES -> listOf(
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).setData(packageUri),
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
      )
    }
  }
}
