import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  alias(libs.plugins.kotlin.android)
  alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

android {
  namespace = "${BuildConfig.packageName}.flowevent.android"

  buildFeatures {
    compose = true
  }

  defaultConfig {
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }
}

dependencies {
  api(platform(libs.androidx.compose.bom))
  api(project(":flow-event:flow-event-core"))
  api(project(":flow-event:flow-event-runtime"))
  api(project(":flow-event:flow-event-editor"))

  api(libs.androidx.lifecycle.runtime.ktx)
  api(libs.androidx.lifecycle.runtime.compose)
  api(libs.androidx.activity.ktx)
  api(libs.androidx.fragment.ktx)
  api(libs.androidx.compose.runtime)
  api(libs.kotlinx.coroutines.core)

  implementation(libs.common.kotlin.coroutines.android)

  testImplementation(libs.tests.junit)
}
