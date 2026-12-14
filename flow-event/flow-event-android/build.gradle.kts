import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("org.jetbrains.kotlin.android")
  alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

android {
  namespace = "${BuildConfig.packageName}.flow.event.android"
}

dependencies {
  api(project(":flow-event:flow-event-core"))
  api(project(":flow-event:flow-event-runtime"))
  api(project(":flow-event:flow-event-editor"))

  api(libs.androidx.lifecycle.runtime.ktx)
  api(libs.androidx.lifecycle.runtime.compose)
  api(libs.androidx.compose.runtime)
  implementation(libs.common.kotlin.coroutines.android)

  testImplementation(libs.tests.junit)
  testImplementation(libs.tests.kotlinx.coroutines.test)
}
