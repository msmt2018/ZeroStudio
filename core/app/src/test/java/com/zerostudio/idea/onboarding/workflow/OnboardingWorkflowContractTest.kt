package com.zerostudio.idea.onboarding.workflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingWorkflowContractTest {

  @Test
  fun everyPersistedStepMapsToItsPagerPage() {
    assertEquals(0, OnboardingWorkflowContract.pageForStep(OnboardingWorkflowContract.STEP_WELCOME))
    assertEquals(1, OnboardingWorkflowContract.pageForStep(OnboardingWorkflowContract.STEP_PERMISSIONS))
    assertEquals(2, OnboardingWorkflowContract.pageForStep(OnboardingWorkflowContract.STEP_ROOTFS))
    assertEquals(3, OnboardingWorkflowContract.pageForStep(OnboardingWorkflowContract.STEP_TOOLCHAIN))
    assertEquals(4, OnboardingWorkflowContract.pageForStep(OnboardingWorkflowContract.STEP_INSTALLATION))
  }

  @Test
  fun everyPagerPageMapsToItsPersistedStep() {
    assertEquals(OnboardingWorkflowContract.STEP_WELCOME, OnboardingWorkflowContract.stepForPage(0))
    assertEquals(OnboardingWorkflowContract.STEP_PERMISSIONS, OnboardingWorkflowContract.stepForPage(1))
    assertEquals(OnboardingWorkflowContract.STEP_ROOTFS, OnboardingWorkflowContract.stepForPage(2))
    assertEquals(OnboardingWorkflowContract.STEP_TOOLCHAIN, OnboardingWorkflowContract.stepForPage(3))
    assertEquals(OnboardingWorkflowContract.STEP_INSTALLATION, OnboardingWorkflowContract.stepForPage(4))
  }

  @Test
  fun onlyInstallAndValidationStepsAreRequired() {
    assertEquals(
      setOf(
        OnboardingWorkflowContract.STEP_PERMISSIONS,
        OnboardingWorkflowContract.STEP_ROOTFS,
        OnboardingWorkflowContract.STEP_TOOLCHAIN,
        OnboardingWorkflowContract.STEP_INSTALLATION
      ),
      OnboardingWorkflowContract.REQUIRED_STEP_IDS
    )
    assertTrue(OnboardingWorkflowContract.VERSION > 0)
  }
}
