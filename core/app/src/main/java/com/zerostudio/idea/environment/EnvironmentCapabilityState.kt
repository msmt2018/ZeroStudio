/*
 * This file is part of ZeroStudio.
 * Licensed under the GNU General Public License v3.0 or later.
 */
package com.zerostudio.idea.environment

import com.zerostudio.idea.utils.EnvironmentCapability

enum class CapabilityStatus {
  UNKNOWN,
  CHECKING,
  READY,
  MISSING,
  INVALID,
  PREPARING,
  FAILED
}

data class EnvironmentCapabilityState(
    val capability: EnvironmentCapability,
    val status: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val checkedAtEpochMillis: Long? = null,
    val fingerprint: String? = null,
    val detail: String? = null,
) {
  val isReady: Boolean get() = status == CapabilityStatus.READY
}
