/*
 * This file is part of ZeroStudio.
 * Licensed under the GNU General Public License v3.0 or later.
 */
package com.zerostudio.idea.repository.sdkmanager

import com.zerostudio.idea.app.BaseApplication
import com.zerostudio.idea.environment.EnvironmentManagerProvider
import com.zerostudio.idea.utils.Environment
import com.zerostudio.idea.utils.EnvironmentCapability

/**
 * Compatibility facade for environment checks.
 *
 * All filesystem inspection is delegated to EnvironmentManager and is suspend-only;
 * callers must collect/await the result from a lifecycle or feature coroutine.
 */
object SdkChecker {
  private fun manager(): com.zerostudio.idea.environment.EnvironmentManager {
    val application = BaseApplication.getBaseInstance()
        ?: error("Application has not been created")
    return EnvironmentManagerProvider.get(application)
  }

  suspend fun verifyRequired(): Boolean {
    val states = manager().verifyRequired()
    return states[EnvironmentCapability.JAVA]?.isReady == true &&
        states[EnvironmentCapability.ANDROID_SDK]?.isReady == true
  }

  suspend fun hasValidJdk(): Boolean =
      manager().verify(EnvironmentCapability.JAVA).isReady

  suspend fun hasValidSdk(): Boolean =
      manager().verify(EnvironmentCapability.ANDROID_SDK).isReady
}
