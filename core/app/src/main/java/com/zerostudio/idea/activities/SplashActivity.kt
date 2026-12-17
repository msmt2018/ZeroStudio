package com.zerostudio.idea.activities

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.zerostudio.idea.app.BaseApplication
import com.zerostudio.idea.environment.EnvironmentManager
import com.zerostudio.idea.startup.StartupCoordinator
import com.zerostudio.idea.startup.StartupRoute
import com.zerostudio.idea.utils.Environment
import kotlinx.coroutines.launch

/** Lightweight launcher; routing and environment validation are asynchronous. */
class SplashActivity : ComponentActivity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    installSplashScreen()
    super.onCreate(savedInstanceState)

    lifecycleScope.launch {
      val application = application as BaseApplication
      val coordinator =
          StartupCoordinator(
              environmentManager = EnvironmentManager(application, Environment.getPaths()),
              hasRequiredPermissions = { hasRequiredPermissions() },
          )
      val route = coordinator.resolve()
      val destination =
          when (route) {
            StartupRoute.MAIN -> MainActivity::class.java
            StartupRoute.ONBOARDING, StartupRoute.ENVIRONMENT_REPAIR ->
                OnboardingActivity::class.java
          }
      val launchIntent = Intent(this@SplashActivity, destination).apply {
        putExtra(
            OnboardingActivity.EXTRA_SHOW_ENVIRONMENT_SETUP,
            route == StartupRoute.ENVIRONMENT_REPAIR,
        )
      }
      startActivity(launchIntent)
      finish()
      overridePendingTransition(0, 0)
    }
  }

  private fun hasRequiredPermissions(): Boolean {
    if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !packageManager.canRequestPackageInstalls()) return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      android.os.Environment.isExternalStorageManager()
    } else {
      listOf(
          Manifest.permission.READ_EXTERNAL_STORAGE,
          Manifest.permission.WRITE_EXTERNAL_STORAGE,
      ).all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
      }
    }
  }
}
