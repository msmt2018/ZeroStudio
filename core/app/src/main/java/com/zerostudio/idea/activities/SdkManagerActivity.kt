package com.zerostudio.idea.activities

import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.activity.enableEdgeToEdge
import com.zerostudio.idea.app.IDEActivity
import com.zerostudio.idea.repository.sdkmanager.SdkHostFragment

/** @author android_zero */
class SdkManagerActivity : IDEActivity() {

  override var enableSystemBarTheming: Boolean = false

  override fun bindLayout(): View {
    return FrameLayout(this).apply { id = android.R.id.content }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    WindowCompat.enableEdgeToEdge(window)
    super.onCreate(savedInstanceState)

    if (savedInstanceState == null) {
      supportFragmentManager
          .beginTransaction()
          .replace(android.R.id.content, SdkHostFragment())
          .commit()
    }
  }
}
