/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android { namespace = "${BuildConfig.packageName}.common" }

dependencies {
  api(projects.editorCore.soraEditor)
  api(libs.common.lang3)
  api(libs.common.utilcode)
  api(libs.google.guava)
  api(libs.google.material)

  api(libs.androidx.appcompat)
  api(libs.androidx.collection)
  api(libs.androidx.preference)
  api(libs.androidx.documentfile)
  api(libs.androidx.vectors)
  api(libs.androidx.animated.vectors)
  api(libs.androidx.nav.ui)
  api(libs.androidx.nav.fragment)
  api(libs.androidx.window.v1alpha9)
  implementation(libs.androidx.datastore.preferences)

  api(libs.androidx.core.ktx)
  api(libs.common.kotlin)

  api(projects.core.resources)
  api(projects.editor.lexers)
  api(projects.event.eventbusAndroid)
  api(projects.event.eventbusEvents)
  api(projects.logging.logger)
  api(projects.utilities.buildInfo)
  api(projects.utilities.flashbar)
  api(projects.utilities.shared)

  val composeBom = platform("androidx.compose:compose-bom:2025.11.00")

  implementation("androidx.core:core-ktx:1.16.0")
  implementation("androidx.activity:activity-compose:1.10.1")
  implementation(composeBom)
  implementation("androidx.compose.ui:ui")
  implementation("androidx.compose.foundation:foundation")
  implementation("androidx.compose.ui:ui-graphics")
  implementation("androidx.compose.ui:ui-tooling-preview")
  implementation("androidx.compose.material3:material3")
  implementation("androidx.compose.material:material-icons-extended")

  testImplementation(libs.tests.junit)
  testImplementation(libs.tests.google.truth)
  testImplementation(libs.tests.robolectric)
}
