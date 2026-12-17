/*
 * This file is part of ZeroStudio.
 * Licensed under the GNU General Public License v3.0 or later.
 */
package com.zerostudio.idea.startup

import com.zerostudio.idea.environment.EnvironmentManager
import com.zerostudio.idea.utils.EnvironmentCapability
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class StartupRoute {
  ONBOARDING,
  MAIN,
  ENVIRONMENT_REPAIR
}

/**
 * Resolves the initial destination without doing filesystem work on the caller's thread.
 * The onboarding-completed flag is supplied by the preference layer to avoid coupling
 * startup routing to a particular preference implementation.
 */
class StartupCoordinator(
    private val environmentManager: EnvironmentManager,
    private val isOnboardingCompleted: suspend () -> Boolean,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  suspend fun resolve(): StartupRoute = withContext(ioDispatcher) {
    if (!isOnboardingCompleted()) return@withContext StartupRoute.ONBOARDING
    environmentManager.loadPersistedIndex()
    val states = environmentManager.verifyRequired()
    val javaReady = states[EnvironmentCapability.JAVA]?.isReady == true
    val sdkReady = states[EnvironmentCapability.ANDROID_SDK]?.isReady == true
    if (javaReady && sdkReady) StartupRoute.MAIN else StartupRoute.ENVIRONMENT_REPAIR
  }
}
