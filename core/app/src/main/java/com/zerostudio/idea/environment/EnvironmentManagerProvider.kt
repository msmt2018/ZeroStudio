/*
 * This file is part of ZeroStudio.
 * Licensed under the GNU General Public License v3.0 or later.
 */
package com.zerostudio.idea.environment

import android.content.Context
import com.zerostudio.idea.utils.Environment
import com.zerostudio.idea.utils.EnvironmentPaths

/** Process-wide owner of the observable environment capability state. */
object EnvironmentManagerProvider {
  @Volatile private var instance: EnvironmentManager? = null

  fun get(context: Context): EnvironmentManager {
    instance?.let { return it }
    return synchronized(this) {
      instance ?: EnvironmentManager(
          context.applicationContext,
          Environment.getPaths(),
      ).also { instance = it }
    }
  }
}
