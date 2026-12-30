/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class ComposePermissionStatus {
  GRANTED,
  NOT_DECLARED,
  NOT_RUNTIME_PERMISSION,
  DENIED_CAN_ASK_AGAIN,
  DENIED_PERMANENTLY,
  SYSTEM_RESTRICTED,
}

data class ComposePermissionSnapshot(
  val permission: String,
  val status: ComposePermissionStatus,
  val denialCount: Int,
  val shouldShowRationale: Boolean,
  val isGranted: Boolean,
)

data class ComposePermissionState(
  val permissions: Map<String, ComposePermissionSnapshot> = emptyMap(),
  val requestInProgress: Boolean = false,
  val lastUpdatedAtMillis: Long = 0L,
) {
  fun isGranted(permission: String): Boolean =
    permissions[permission]?.isGranted == true

  fun allGranted(requested: Collection<String>): Boolean =
    requested.all(::isGranted)
}

/**
 * Activity-scoped permission owner. The Activity Result launcher is registered while the
 * Activity is CREATED, and the PackageManager listener is removed with this resource.
 *
 * This coordinator handles dangerous runtime permissions. Special access such as all-files
 * access, exact alarms, notification listener access and overlay access must use their dedicated
 * platform Settings APIs rather than being treated as runtime grants.
 */
class ComposeActivityPermissionCoordinator(
  private val activity: ComponentActivity,
) : Closeable {

  private val appContext: Context = activity.applicationContext
  private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
  private val mainHandler = Handler(Looper.getMainLooper())
  private val requestMutex = Mutex()
  private val closed = AtomicBoolean(false)
  private var pendingResult: CompletableDeferred<Map<String, Boolean>>? = null

  private val mutableState = MutableStateFlow(ComposePermissionState())
  val state: StateFlow<ComposePermissionState> = mutableState.asStateFlow()

  private val launcher: ActivityResultLauncher<Array<String>> =
    activity.activityResultRegistry.register(
      REGISTRY_KEY,
      activity,
      ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
      handleRequestResult(result)
    }

  private val permissionChangeListener =
    PackageManager.OnPermissionsChangedListener { uid ->
      if (uid == Process.myUid() && !closed.get()) {
        mainHandler.post {
          if (!closed.get()) refresh()
        }
      }
    }

  init {
    appContext.packageManager.addOnPermissionsChangedListener(permissionChangeListener)
    refresh()
  }

  @MainThread
  fun refresh(): ComposePermissionState {
    checkMainThread()
    check(!closed.get()) { "Permission coordinator is closed" }
    return publish(
      declaredPermissions().associateWith(::inspectPermission),
      requestInProgress = pendingResult != null,
    )
  }

  /**
   * Requests one or more dangerous permissions. Requests are serialized; a second request
   * cannot replace a system dialog that is already active.
   */
  suspend fun request(vararg permissions: String): Map<String, ComposePermissionSnapshot> {
    val requested = permissions.asList().distinct()
    require(requested.isNotEmpty()) { "At least one permission is required" }
    require(requested.none(String::isBlank)) { "Permission names must not be blank" }

    return requestMutex.withLock {
      withContext(Dispatchers.Main.immediate) {
        check(!closed.get()) { "Permission coordinator is closed" }
        check(pendingResult == null) { "A permission request is already active" }

        val before = requested.associateWith(::inspectPermission)
        val toRequest = before.values
          .filter { it.status == ComposePermissionStatus.DENIED_CAN_ASK_AGAIN }
          .map { it.permission }

        if (toRequest.isEmpty()) {
          publish(before, requestInProgress = false)
          return@withContext requested.associateWith { before.getValue(it) }
        }

        val deferred = CompletableDeferred<Map<String, Boolean>>()
        pendingResult = deferred
        publish(before, requestInProgress = true)
        try {
          launcher.launch(toRequest.toTypedArray())
        } catch (failure: Throwable) {
          pendingResult = null
          publish(before, requestInProgress = false)
          deferred.completeExceptionally(failure)
          throw failure
        }

        val platformResults = deferred.await()
        val after = requested.associateWith { permission ->
          val inspected = inspectPermission(permission)
          if (platformResults[permission] == true && !inspected.isGranted) {
            inspected.copy(
              status = ComposePermissionStatus.GRANTED,
              denialCount = denialCount(permission),
              shouldShowRationale = false,
              isGranted = true,
            )
          } else {
            inspected
          }
        }
        publish(after, requestInProgress = false)
        after
      }
    }
  }

  @MainThread
  private fun handleRequestResult(result: Map<String, Boolean>) {
    if (closed.get()) return
    checkMainThread()

    result.forEach { (permission, granted) ->
      if (granted) {
        preferences.edit().remove(denialKey(permission)).apply()
      } else {
        preferences.edit()
          .putInt(denialKey(permission), denialCount(permission) + 1)
          .apply()
      }
    }

    val deferred = pendingResult
    pendingResult = null
    publish(result.keys.associateWith(::inspectPermission), requestInProgress = false)
    deferred?.complete(result)
  }

  @MainThread
  private fun inspectPermission(permission: String): ComposePermissionSnapshot {
    checkMainThread()

    if (permission !in declaredPermissions()) {
      return snapshot(permission, ComposePermissionStatus.NOT_DECLARED)
    }

    val permissionInfo = permissionInfoOrNull(permission)
      ?: return snapshot(permission, ComposePermissionStatus.SYSTEM_RESTRICTED)

    val protection = permissionInfo.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE
    if (protection != PermissionInfo.PROTECTION_DANGEROUS) {
      return snapshot(permission, ComposePermissionStatus.NOT_RUNTIME_PERMISSION)
    }

    if (ContextCompat.checkSelfPermission(appContext, permission) ==
      PackageManager.PERMISSION_GRANTED
    ) {
      return snapshot(permission, ComposePermissionStatus.GRANTED)
    }

    if (isSystemRestricted(permission)) {
      return snapshot(permission, ComposePermissionStatus.SYSTEM_RESTRICTED)
    }

    val rationale = activity.shouldShowRequestPermissionRationale(permission)
    val status = ComposePermissionStateEvaluator.deniedStatus(
      shouldShowRationale = rationale,
      previousDenials = denialCount(permission),
    )
    return snapshot(permission, status, rationale)
  }

  private fun snapshot(
    permission: String,
    status: ComposePermissionStatus,
    rationale: Boolean = false,
  ): ComposePermissionSnapshot = ComposePermissionSnapshot(
    permission = permission,
    status = status,
    denialCount = denialCount(permission),
    shouldShowRationale = rationale,
    isGranted = status == ComposePermissionStatus.GRANTED,
  )

  private fun isSystemRestricted(permission: String): Boolean =
    runCatching {
      appContext.packageManager.isPermissionRevokedByPolicy(permission, appContext.packageName)
    }.getOrDefault(false)

  private fun declaredPermissions(): Set<String> =
    packageInfo().requestedPermissions?.toSet().orEmpty()

  private fun packageInfo(): PackageInfo {
    val manager = appContext.packageManager
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      manager.getPackageInfo(
        appContext.packageName,
        PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
      )
    } else {
      @Suppress("DEPRECATION")
      manager.getPackageInfo(appContext.packageName, PackageManager.GET_PERMISSIONS)
    }
  }

  private fun permissionInfoOrNull(permission: String): PermissionInfo? {
    val manager = appContext.packageManager
    return runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        manager.getPermissionInfo(permission, PackageManager.PermissionInfoFlags.of(0))
      } else {
        @Suppress("DEPRECATION")
        manager.getPermissionInfo(permission, 0)
      }
    }.getOrNull()
  }

  private fun denialCount(permission: String): Int =
    preferences.getInt(denialKey(permission), 0).coerceAtLeast(0)

  private fun publish(
    snapshots: Map<String, ComposePermissionSnapshot>,
    requestInProgress: Boolean,
  ): ComposePermissionState {
    val merged = mutableState.value.permissions.toMutableMap().apply {
      putAll(snapshots)
    }
    return ComposePermissionState(
      permissions = merged.toMap(),
      requestInProgress = requestInProgress,
      lastUpdatedAtMillis = System.currentTimeMillis(),
    ).also { mutableState.value = it }
  }

  private fun checkMainThread() {
    check(Looper.myLooper() == Looper.getMainLooper()) {
      "Permission coordinator platform operations must run on the main thread"
    }
  }

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    appContext.packageManager.removeOnPermissionsChangedListener(permissionChangeListener)
    launcher.unregister()
    pendingResult?.cancel()
    pendingResult = null
  }

  private fun denialKey(permission: String): String = "denial_count:$permission"

  companion object {
    private const val PREFERENCES_NAME = "compose_activity_permission_history"
    private const val REGISTRY_KEY = "zerostudio.compose_activity.permission_request"
  }
}

internal object ComposePermissionStateEvaluator {
  fun deniedStatus(
    shouldShowRationale: Boolean,
    previousDenials: Int,
  ): ComposePermissionStatus {
    return if (shouldShowRationale || previousDenials == 0) {
      ComposePermissionStatus.DENIED_CAN_ASK_AGAIN
    } else {
      ComposePermissionStatus.DENIED_PERMANENTLY
    }
  }
}
