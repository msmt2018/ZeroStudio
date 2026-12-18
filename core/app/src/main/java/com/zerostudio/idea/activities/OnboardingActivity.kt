package com.zerostudio.idea.activities

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.zerostudio.idea.ui.compose.theme.ZeroStudioTheme
import com.zerostudio.idea.ui.onboarding.OnboardingFlow
import com.zerostudio.idea.ui.themes.IThemeManager

/** Compose host only. Onboarding state and feature workflows are owned by the Compose flow. */
class OnboardingActivity : ComponentActivity() {
    companion object {
        const val EXTRA_SHOW_ENVIRONMENT_SETUP = "startup.show_environment_setup"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        IThemeManager.getInstance().applyTheme(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        setContent {
            var darkTheme by rememberSaveable { mutableStateOf(isSystemInDarkTheme()) }
            ZeroStudioTheme(darkTheme = darkTheme) {
                OnboardingFlow(
                    darkTheme = darkTheme,
                    onToggleDarkTheme = { darkTheme = !darkTheme },
                    onFinished = {
                        startActivity(Intent(this, MainActivity::class.java))
                        finish()
                    },
                )
            }
            WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = !darkTheme
            WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightNavigationBars = !darkTheme
        }
    }
}
