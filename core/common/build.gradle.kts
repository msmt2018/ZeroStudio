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

import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
  id("org.jetbrains.kotlin.plugin.compose")
}

android {
  namespace = "${BuildConfig.packageName}.common"
  buildFeatures { compose = true }
}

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

  api(libs.androidx.core.ktx)
  api(libs.androidx.activity.compose)
  api("androidx.activity:activity:1.13.0")
  api(libs.androidx.lifecycle.runtime.compose)
  api(libs.androidx.lifecycle.runtime.ktx)
  api(libs.common.kotlin)

  api(projects.core.resources)
  api(projects.editor.lexers)
  api(projects.event.eventbusAndroid)
  api(projects.event.eventbusEvents)
  api(projects.logging.logger)
  api(projects.utilities.buildInfo)
  api(projects.utilities.flashbar)
  api(projects.utilities.shared)

  api(platform(libs.androidx.compose.bom))
  api("androidx.compose.ui:ui")
  api("androidx.compose.ui:ui-graphics")
  api("androidx.compose.foundation:foundation")
  api("androidx.compose.material3:material3")
  api("androidx.compose.material:material-icons-extended")
  api("androidx.compose.material3.adaptive:adaptive:1.3.0")
  api(libs.androidx.window.v1alpha9)
  api(libs.haze)
  api("dev.chrisbanes.haze:haze-blur:2.1.0")
  api(libs.androidx.datastore.preferences)

  api(project(":flow-event:flow-event-runtime"))
  implementation(libs.hilt.android)

  testImplementation(libs.tests.junit)
  testImplementation(libs.tests.google.truth)
  testImplementation(libs.tests.robolectric)
  testImplementation(libs.tests.kotlinx.coroutines.test)
}
