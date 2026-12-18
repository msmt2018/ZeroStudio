/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.zerostudio.idea.activities

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.fragment.app.Fragment
import com.github.appintro.AppIntro2
import com.github.appintro.AppIntroPageTransformerType
import com.zerostudio.idea.R
import com.zerostudio.idea.R.string
import com.zerostudio.idea.app.configuration.IDEBuildConfigProvider
import com.zerostudio.idea.fragments.onboarding.GreetingFragment
import com.zerostudio.idea.fragments.onboarding.OdSdkToolInstallFragment
import com.zerostudio.idea.fragments.onboarding.OnboardingInfoFragment
import com.zerostudio.idea.fragments.onboarding.PermissionsFragment
import com.zerostudio.idea.preferences.internal.prefManager
import com.zerostudio.idea.repository.sdkmanager.SdkChecker
import com.zerostudio.idea.ui.themes.old.IThemeManager
import com.zerostudio.idea.utils.*
import com.zerostudio.idea.terminal.shared.android.PackageUtils
import com.zerostudio.idea.terminal.shared.markdown.MarkdownUtils
import com.zerostudio.idea.terminal.shared.termux.TermuxConstants
import dagger.hilt.android.AndroidEntryPoint
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 引导页与环境初始化 Activity
 *
 * @author Akash Yadav
 * @author android_zero
 */
@AndroidEntryPoint
class OnboardingActivity : AppIntro2() {

  private var startupValidationJob: Job? = null
  private var navigatedToMain = false
  private var firstResume = true

  companion object {
    const val EXTRA_SHOW_ENVIRONMENT_SETUP = "startup.show_environment_setup"
    private const val TAG = "OnboardingActivity"
    private const val KEY_ARCHCONFIG_WARNING_IS_SHOWN = "ide.archConfig.experimentalWarning.isShown"
  }

  @SuppressLint("SourceLockedOrientationActivity")
  override fun onCreate(savedInstanceState: Bundle?) {
    IThemeManager.getInstance().applyTheme(this)
    try {
      requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    } catch (e: Exception) {}

    super.onCreate(savedInstanceState)

    WindowCompat.getInsetsController(this.window, this.window.decorView).apply {
      isAppearanceLightStatusBars = !isSystemInDarkMode()
      isAppearanceLightNavigationBars = !isSystemInDarkMode()
    }

    if (isAtLeastV()) {
      ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { view, insets ->
        view.setBackgroundColor(resolveAttr(R.attr.colorSurface))
        insets
      }
    } else {
      @Suppress("DEPRECATION")
      window.statusBarColor = resolveAttr(R.attr.colorSurface)
    }

    isWizardMode = false
    setSwipeLock(true)

    setTransformer(AppIntroPageTransformerType.Fade)
    setProgressIndicator()
    showStatusBar(true)
    isIndicatorEnabled = true

    addSlide(GreetingFragment())

    if (!PackageUtils.isCurrentUserThePrimaryUser(this)) {
      val errorMessage =
          getString(
              string.bootstrap_error_not_primary_user_message,
              MarkdownUtils.getMarkdownCodeForString(TermuxConstants.TERMUX_PREFIX_DIR_PATH, false),
          )
      addSlide(
          OnboardingInfoFragment.newInstance(
              getString(string.title_unsupported_user),
              errorMessage,
              R.drawable.ic_alert,
              ContextCompat.getColor(this, R.color.color_error),
          )
      )
      return
    }

    if (isInstalledOnSdCard()) {
      val errorMessage =
          getString(
              string.bootstrap_error_installed_on_portable_sd,
              MarkdownUtils.getMarkdownCodeForString(TermuxConstants.TERMUX_PREFIX_DIR_PATH, false),
          )
      addSlide(
          OnboardingInfoFragment.newInstance(
              getString(string.title_install_location_error),
              errorMessage,
              R.drawable.ic_alert,
              ContextCompat.getColor(this, R.color.color_error),
          )
      )
      return
    }

    if (!checkDeviceSupported()) {
      return
    }

    if (!checkAllPermissionsGranted()) {
      addSlide(PermissionsFragment.newInstance(this))
    }

    // Splash has already performed an asynchronous capability check. Only show the
    // installation wizard when the startup coordinator explicitly selected repair.
    if (intent.getBooleanExtra(EXTRA_SHOW_ENVIRONMENT_SETUP, false)) {
      addSlide(OdSdkToolInstallFragment.newInstance(this))
    }
  }

  override fun onResume() {
    super.onResume()
    if (firstResume) {
      // Splash already validated the required capabilities before routing here.
      firstResume = false
    } else {
      // Revalidate only when returning from external permission/settings flows.
      validateAndNavigateIfReady()
    }
  }

  override fun onDonePressed(currentFragment: Fragment?) {
    if (!IDEBuildConfigProvider.getInstance().supportsCpuAbi()) {
      finishAffinity()
      return
    }

    lifecycleScope.launch {
      val environmentReady = SdkChecker.verifyRequired()
      if (!environmentReady && currentFragment is OdSdkToolInstallFragment) {
        flashError(getString(string.msg_install_tools))
        return@launch
      }
      if (environmentReady && checkAllPermissionsGranted()) {
        navigateToMain()
      }
    }
  }

  fun onSetupCompleted() {
    lifecycleScope.launch {
      val hasJdk = SdkChecker.hasValidJdk()
      val hasSdk = SdkChecker.hasValidSdk()
      if (hasJdk && hasSdk && checkAllPermissionsGranted()) {
        navigateToMain()
        return@launch
      }
      val msg =
          when {
            !hasJdk && !hasSdk -> "Both JDK and Android SDK are missing."
            !hasJdk -> "JDK installation is missing or invalid."
            !hasSdk -> "Android SDK installation is missing or invalid."
            !checkAllPermissionsGranted() -> "Permissions are not fully granted."
            else -> "Environment setup is incomplete."
          }
      flashError(msg)
    }
  }

  private fun checkAllPermissionsGranted(): Boolean {
    val context = this
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      if (!context.packageManager.canRequestPackageInstalls()) return false
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      if (!android.os.Environment.isExternalStorageManager()) return false
    } else {
      val legacyPerms =
          listOf(
              Manifest.permission.READ_EXTERNAL_STORAGE,
              Manifest.permission.WRITE_EXTERNAL_STORAGE,
          )
      if (
          legacyPerms.any {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
          }
      ) {
        return false
      }
    }
    return true
  }

  private fun validateAndNavigateIfReady() {
    if (navigatedToMain || isFinishing || isDestroyed || startupValidationJob?.isActive == true) return
    startupValidationJob = lifecycleScope.launch {
      if (SdkChecker.verifyRequired() && checkAllPermissionsGranted()) {
        navigateToMain()
      }
    }
  }

  private fun navigateToMain() {
    if (navigatedToMain || isFinishing || isDestroyed) return
    navigatedToMain = true
    startActivity(Intent(this, MainActivity::class.java))
    finish()
  }

  private fun isInstalledOnSdCard(): Boolean {
    return PackageUtils.isAppInstalledOnExternalStorage(this) &&
        TermuxConstants.TERMUX_FILES_DIR_PATH !=
            filesDir.absolutePath.replace("^/data/user/0/".toRegex(), "/data/data/")
  }

  private fun checkDeviceSupported(): Boolean {
    val configProvider = IDEBuildConfigProvider.getInstance()
    if (!configProvider.supportsCpuAbi()) {
      addSlide(
          OnboardingInfoFragment.newInstance(
              getString(string.title_unsupported_device),
              getString(
                  string.msg_unsupported_device,
                  configProvider.cpuArch.abi,
                  configProvider.deviceArch.abi,
              ),
              R.drawable.ic_alert,
              ContextCompat.getColor(this, R.color.color_error),
          )
      )
      return false
    }

    if (configProvider.cpuArch != configProvider.deviceArch) {
      if (!prefManager.getBoolean(KEY_ARCHCONFIG_WARNING_IS_SHOWN, false)) {
        addSlide(
            OnboardingInfoFragment.newInstance(
                getString(string.title_experiment_flavor),
                getString(
                    string.msg_experimental_flavor,
                    configProvider.cpuArch.abi,
                    configProvider.deviceArch.abi,
                ),
                R.drawable.ic_alert,
                ContextCompat.getColor(this, R.color.color_warning),
            )
        )
        prefManager.putBoolean(KEY_ARCHCONFIG_WARNING_IS_SHOWN, true)
      }
    }
    return true
  }
}
