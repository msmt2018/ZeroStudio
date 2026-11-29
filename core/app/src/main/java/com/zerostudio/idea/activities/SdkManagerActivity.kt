package com.zerostudio.idea.activities

import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import com.zerostudio.idea.app.EdgeToEdgeIDEActivity
import com.zerostudio.idea.repository.sdkmanager.SdkHostFragment

/** @author android_zero */
class SdkManagerActivity : EdgeToEdgeIDEActivity() {

  override fun bindLayout(): View {
    return FrameLayout(this).apply { id = android.R.id.content }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    if (savedInstanceState == null) {
      supportFragmentManager
          .beginTransaction()
          .replace(android.R.id.content, SdkHostFragment())
          .commit()
    }
  }
}
