/*
 * WindowInsets-based IME visibility query.
 * This avoids hidden InputMethodManager fields and reflection-based keyboard detection.
 */
package com.zerostudio.idea.utils

import android.app.Activity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

fun Activity.isImeVisible(): Boolean {
  val decorView = window?.decorView ?: return false
  return ViewCompat.getRootWindowInsets(decorView)
    ?.isVisible(WindowInsetsCompat.Type.ime()) == true
}
