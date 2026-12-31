/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ComposeActivitySpecialAccessCoordinatorTest {

  @Test
  fun accessAvailabilityUsesThePlatformIntroductionApi() {
    assertThat(
      ComposeSpecialAccessPolicy.isSupported(ComposeSpecialAccess.OVERLAY, Build.VERSION_CODES.M - 1),
    ).isFalse()
    assertThat(
      ComposeSpecialAccessPolicy.isSupported(ComposeSpecialAccess.OVERLAY, Build.VERSION_CODES.M),
    ).isTrue()

    assertThat(
      ComposeSpecialAccessPolicy.isSupported(ComposeSpecialAccess.EXACT_ALARMS, Build.VERSION_CODES.S - 1),
    ).isFalse()
    assertThat(
      ComposeSpecialAccessPolicy.isSupported(ComposeSpecialAccess.EXACT_ALARMS, Build.VERSION_CODES.S),
    ).isTrue()

    assertThat(
      ComposeSpecialAccessPolicy.isSupported(ComposeSpecialAccess.ALL_FILES, Build.VERSION_CODES.R - 1),
    ).isFalse()
    assertThat(
      ComposeSpecialAccessPolicy.isSupported(ComposeSpecialAccess.ALL_FILES, Build.VERSION_CODES.R),
    ).isTrue()
  }

  @Test
  fun overlaySettingsIntentUsesPackageUriOnlyBeforeAndroid11() {
    val beforeAndroid11 = ComposeSpecialAccessIntentFactory.create(
      ComposeSpecialAccess.OVERLAY,
      PACKAGE_NAME,
      Build.VERSION_CODES.Q,
    ).single()
    val android11OrLater = ComposeSpecialAccessIntentFactory.create(
      ComposeSpecialAccess.OVERLAY,
      PACKAGE_NAME,
      Build.VERSION_CODES.R,
    ).single()

    assertThat(beforeAndroid11.action).isEqualTo(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
    assertThat(beforeAndroid11.data).isEqualTo(Uri.parse("package:$PACKAGE_NAME"))
    assertThat(android11OrLater.action).isEqualTo(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
    assertThat(android11OrLater.data).isNull()
  }

  @Test
  fun exactAlarmIntentTargetsThisApplication() {
    val intent = ComposeSpecialAccessIntentFactory.create(
      ComposeSpecialAccess.EXACT_ALARMS,
      PACKAGE_NAME,
      Build.VERSION_CODES.S,
    ).single()

    assertThat(intent.action).isEqualTo(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
    assertThat(intent.data).isEqualTo(Uri.parse("package:$PACKAGE_NAME"))
  }

  @Test
  fun allFilesAccessPrefersAppSpecificSettingsAndProvidesGenericFallback() {
    val intents = ComposeSpecialAccessIntentFactory.create(
      ComposeSpecialAccess.ALL_FILES,
      PACKAGE_NAME,
      Build.VERSION_CODES.R,
    )

    assertThat(intents).hasSize(2)
    assertThat(intents[0].action)
      .isEqualTo(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
    assertThat(intents[0].data).isEqualTo(Uri.parse("package:$PACKAGE_NAME"))
    assertThat(intents[1].action).isEqualTo(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
    assertThat(intents[1].data).isNull()
  }

  private companion object {
    const val PACKAGE_NAME = "com.zerostudio.idea"
  }
}
