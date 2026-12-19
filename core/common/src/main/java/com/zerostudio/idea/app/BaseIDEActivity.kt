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
package com.zerostudio.idea.app

// import com.zerostudio.idea.common.R
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.Fragment
import com.google.android.material.R.attr
import com.zerostudio.idea.tasks.cancelIfActive
import com.zerostudio.idea.utils.resolveAttr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.greenrobot.eventbus.EventBus

abstract class BaseIDEActivity : AppCompatActivity() {

  companion object {
  }

  // Default to true to ensure we catch theme events.
  // Subclasses can override to register custom events, but Base always listens.
  open val subscribeToEvents: Boolean = true

  open var enableSystemBarTheming: Boolean = true

  open val navigationBarColor: Int
    get() = resolveAttr(attr.colorSurface)

  open val statusBarColor: Int
    get() = resolveAttr(attr.colorSurface)

  /** [CoroutineScope] for executing tasks with the [Default][Dispatchers.Default] dispatcher. */
  val activityScope = CoroutineScope(Dispatchers.Default)

  override fun onCreate(savedInstanceState: Bundle?) {
    // System Bar Theming (for non-EdgeToEdge activities)
    if (enableSystemBarTheming) {
      window?.apply {
        navigationBarColor = this@BaseIDEActivity.navigationBarColor
        statusBarColor = this@BaseIDEActivity.statusBarColor
      }
      applySystemBarIconAppearance()
    }
    super.onCreate(savedInstanceState)
    preSetContentLayout()
    setContentView(bindLayout())
  }

  override fun onResume() {
    super.onResume()
    if (enableSystemBarTheming) {
      applySystemBarIconAppearance()
    }
  }

  override fun onDestroy() {
    super.onDestroy()
    activityScope.cancelIfActive("Activity is being destroyed")
  }

  override fun onStart() {
    super.onStart()
    if (!EventBus.getDefault().isRegistered(this) && subscribeToEvents) {
      EventBus.getDefault().register(this)
    }
  }

  override fun onStop() {
    super.onStop()
    if (EventBus.getDefault().isRegistered(this)) {
      EventBus.getDefault().unregister(this)
    }
  }

  private fun applySystemBarIconAppearance() {
    val controller = WindowInsetsControllerCompat(window, window.decorView)
    val isNightMode =
        resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    controller.isAppearanceLightStatusBars = !isNightMode
    controller.isAppearanceLightNavigationBars = !isNightMode
  }

  /** Recreates the activity with state preservation. */
  protected fun recreateActivitySafe() {
    // Calling recreate() forces the Activity to destroy and create again with new Resources.
    // This is necessary to load values-night or new style attributes.
    // Android automatically restores savedInstanceState (Edit text content, scroll position, etc.)
    recreate()
  }

  fun loadFragment(fragment: Fragment, id: Int) {
    val transaction = supportFragmentManager.beginTransaction()
    transaction.replace(id, fragment)
    transaction.commit()
  }

  protected open fun preSetContentLayout() {}

  protected abstract fun bindLayout(): View
}
