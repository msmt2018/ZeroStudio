/*
 * This file is part of ZeroStudio.
 * Licensed under the GNU General Public License v3.0 or later.
 */
package com.zerostudio.idea.repository.sdkmanager

import com.zerostudio.idea.app.BaseApplication
import com.zerostudio.idea.environment.EnvironmentManager
import com.zerostudio.idea.utils.Environment
import com.zerostudio.idea.utils.EnvironmentCapability
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Compatibility facade for environment checks.
 *
 * All filesystem inspection is delegated to EnvironmentManager and is suspend-only;
 * callers must collect/await the result from a lifecycle or feature coroutine.
 */
object SdkChecker {
  private val managerMutex = Mutex()
  @Volatile private var cachedManager: EnvironmentManager? = null

  private suspend fun manager(): EnvironmentManager {
    cachedManager?.let { return it }
    return managerMutex.withLock {
      cachedManager ?: run {
        val application = BaseApplication.getBaseInstance()
            ?: error("Application has not been created")
        EnvironmentManager(application, Environment.getPaths()).also { cachedManager = it }
      }
    }
  }

  suspend fun verifyRequired(): Boolean {
    val states = manager().verifyRequired()
    return states[EnvironmentCapability.JAVA]?.isReady == true &&
        states[EnvironmentCapability.ANDROID_SDK]?.isReady == true
  }

  suspend fun hasValidJdk(): Boolean =
      manager().verify(EnvironmentCapability.JAVA, force = true).isReady

  suspend fun hasValidSdk(): Boolean =
      manager().verify(EnvironmentCapability.ANDROID_SDK, force = true).isReady
}
