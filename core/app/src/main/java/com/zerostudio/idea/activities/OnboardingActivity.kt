/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.activities

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.zerostudio.idea.R
import com.zerostudio.idea.app.configuration.IDEBuildConfigProvider
import com.zerostudio.idea.viewmodel.onboarding.ToolchainInstallViewModel
import com.zerostudio.idea.viewmodel.onboarding.TerminalInitializationViewModel
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.settings.TerminalSettings
import com.zerostudio.idea.terminal.ui.screens.terminal.Rootfs
import com.zerostudio.idea.utils.Environment
import com.zerostudio.idea.preferences.internal.prefManager
import com.zerostudio.idea.repository.sdkmanager.SdkChecker
import com.zerostudio.idea.repository.sdkmanager.StartupStateStore
import com.zerostudio.idea.terminal.shared.android.PackageUtils
import com.zerostudio.idea.terminal.shared.markdown.MarkdownUtils
import com.zerostudio.idea.terminal.shared.termux.TermuxConstants
import com.zerostudio.idea.ui.onboarding.OnboardingFlowScreen
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@AndroidEntryPoint
class OnboardingActivity : ComponentActivity() {

  private val setupViewModel: ToolchainInstallViewModel by viewModels()
  private val terminalViewModel: TerminalInitializationViewModel by viewModels()
  private var startupValidationJob: Job? = null
  private var navigatedToMain = false
  private var firstResume = true

  companion object {
    const val EXTRA_SHOW_ENVIRONMENT_SETUP = "startup.show_environment_setup"
    private const val KEY_ARCHCONFIG_WARNING_IS_SHOWN = "ide.archConfig.experimentalWarning.isShown"
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    TerminalRuntimeBootstrap.attach(this)

    if (!validateDeviceAndInstallLocation()) {
      finish()
      return
    }

    setContent {
      OnboardingFlowScreen(
        setupViewModel = setupViewModel,
        terminalViewModel = terminalViewModel,
        onFinish = ::onSetupCompleted
      )
    }
  }

  override fun onResume() {
    super.onResume()
    if (firstResume) {
      firstResume = false
    } else {
      validateAndNavigateIfReady()
    }
  }

  private fun onSetupCompleted() {
    if (navigatedToMain || isFinishing || isDestroyed) return
    lifecycleScope.launch {
      if (!checkAllPermissionsGranted()) {
        Toast.makeText(this@OnboardingActivity, "请完成全部系统权限授权。", Toast.LENGTH_LONG).show()
        return@launch
      }

      val environmentReady = verifySetupReady()
      if (!environmentReady) {
        Toast.makeText(this@OnboardingActivity, "JDK 或 Android SDK 尚未通过完整校验。", Toast.LENGTH_LONG).show()
        return@launch
      }

      val persisted = withContext(Dispatchers.IO) {
        StartupStateStore.markSetupComplete(this@OnboardingActivity)
      }
      if (!persisted) {
        Toast.makeText(this@OnboardingActivity, "无法保存环境完成状态，请检查 JDK 与 Android SDK。", Toast.LENGTH_LONG).show()
        return@launch
      }
      navigateToMain()
    }
  }

  private suspend fun verifySetupReady(): Boolean = withContext(Dispatchers.IO) {
    Environment.init(this@OnboardingActivity)
    val workingMode = TerminalSettings.working_Mode
    workingMode != WorkingMode.ANDROID &&
      Rootfs.isFilesDownloaded(workingMode) &&
      SdkChecker.verifyRequired() &&
      Environment.SDKMAN_INIT_SCRIPT.isFile &&
      Environment.SDKMAN_JAVA_VERSIONS_FILE.isFile &&
      Environment.SDKMAN_JAVA_VERSIONS_FILE.length() > 0L &&
      java.io.File(Environment.SDKMAN_DIR, "java-selected.txt").let { it.isFile && it.readText().isNotBlank() }
  }

  private fun checkAllPermissionsGranted(): Boolean {
    if (Build.VERSION.SDK_INT >= 33 &&
      ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return false
    if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return false

    if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) return false

    if (Build.VERSION.SDK_INT >= 30) {
      if (!android.os.Environment.isExternalStorageManager()) return false
    } else if (Build.VERSION.SDK_INT >= 23) {
      val legacyPermissions = listOf(
        Manifest.permission.READ_EXTERNAL_STORAGE,
        Manifest.permission.WRITE_EXTERNAL_STORAGE
      )
      if (legacyPermissions.any {
        ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
      }) return false
    }
    return true
  }

  private fun validateAndNavigateIfReady() {
    if (navigatedToMain || isFinishing || isDestroyed || startupValidationJob?.isActive == true) return
    startupValidationJob = lifecycleScope.launch {
      if (verifySetupReady() && checkAllPermissionsGranted()) {
        val persisted = withContext(Dispatchers.IO) {
          StartupStateStore.markSetupComplete(this@OnboardingActivity)
        }
        if (persisted) navigateToMain()
      }
    }
  }

  private fun navigateToMain() {
    if (navigatedToMain || isFinishing || isDestroyed) return
    navigatedToMain = true
    startActivity(Intent(this, MainActivity::class.java))
    finish()
  }

  private fun validateDeviceAndInstallLocation(): Boolean {
    if (!PackageUtils.isCurrentUserThePrimaryUser(this)) {
      showBlockingError(
        getString(R.string.title_unsupported_user),
        getString(
          com.zerostudio.idea.resources.R.string.bootstrap_error_not_primary_user_message,
          MarkdownUtils.getMarkdownCodeForString(TermuxConstants.TERMUX_PREFIX_DIR_PATH, false)
        )
      )
      return false
    }

    if (PackageUtils.isAppInstalledOnExternalStorage(this) &&
      TermuxConstants.TERMUX_FILES_DIR_PATH !=
      filesDir.absolutePath.replace("^/data/user/0/".toRegex(), "/data/data/")
    ) {
      showBlockingError(
        getString(com.zerostudio.idea.resources.R.string.title_install_location_error),
        getString(
          com.zerostudio.idea.resources.R.string.bootstrap_error_installed_on_portable_sd,
          MarkdownUtils.getMarkdownCodeForString(TermuxConstants.TERMUX_PREFIX_DIR_PATH, false)
        )
      )
      return false
    }

    val configProvider = IDEBuildConfigProvider.getInstance()
    if (!configProvider.supportsCpuAbi()) {
      showBlockingError(
        getString(com.zerostudio.idea.resources.R.string.title_unsupported_device),
        getString(
          com.zerostudio.idea.resources.R.string.msg_unsupported_device,
          configProvider.cpuArch.abi,
          configProvider.deviceArch.abi
        )
      )
      return false
    }

    if (configProvider.cpuArch != configProvider.deviceArch &&
      !prefManager.getBoolean(KEY_ARCHCONFIG_WARNING_IS_SHOWN, false)
    ) {
      prefManager.putBoolean(KEY_ARCHCONFIG_WARNING_IS_SHOWN, true)
      Toast.makeText(
        this,
        getString(
          com.zerostudio.idea.resources.R.string.msg_experimental_flavor,
          configProvider.cpuArch.abi,
          configProvider.deviceArch.abi
        ),
        Toast.LENGTH_LONG
      ).show()
    }
    return true
  }

  private fun showBlockingError(title: String, message: String) {
    androidx.appcompat.app.AlertDialog.Builder(this)
      .setTitle(title)
      .setMessage(message)
      .setCancelable(false)
      .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
      .show()
  }
}
