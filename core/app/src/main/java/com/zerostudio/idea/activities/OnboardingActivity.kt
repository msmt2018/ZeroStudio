package com.zerostudio.idea.activities

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import com.zerostudio.idea.ui.onboarding.OnboardingFlow
import com.zerostudio.idea.ui.compose.theme.ZeroStudioTheme
import com.zerostudio.idea.ui.themes.IThemeManager

/** Hosts the Compose onboarding flow; screen state and workflows live outside the Activity. */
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
            ZeroStudioTheme {
                OnboardingFlow(
                    onFinished = {
                        startActivity(Intent(this, MainActivity::class.java))
                        finish()
                    },
                )
            }
        }
    }
}
