/*
 * Stable identifiers and versioning for the persistent onboarding workflow.
 */
package com.zerostudio.idea.onboarding.workflow

object OnboardingWorkflowContract {
  const val VERSION = 1

  const val STEP_WELCOME = "welcome"
  const val STEP_PERMISSIONS = "permissions"
  const val STEP_ROOTFS = "rootfs"
  const val STEP_TOOLCHAIN = "toolchain"
  const val STEP_INSTALLATION = "installation"

  val REQUIRED_STEP_IDS: Set<String> = setOf(
    STEP_PERMISSIONS,
    STEP_ROOTFS,
    STEP_TOOLCHAIN,
    STEP_INSTALLATION
  )

  fun pageForStep(stepId: String?): Int = when (stepId) {
    STEP_PERMISSIONS -> 1
    STEP_ROOTFS -> 2
    STEP_TOOLCHAIN -> 3
    STEP_INSTALLATION -> 4
    else -> 0
  }

  fun stepForPage(page: Int): String = when (page) {
    1 -> STEP_PERMISSIONS
    2 -> STEP_ROOTFS
    3 -> STEP_TOOLCHAIN
    4 -> STEP_INSTALLATION
    else -> STEP_WELCOME
  }
}
