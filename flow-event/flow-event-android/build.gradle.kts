import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.flowevent.android"

  defaultConfig {
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }
}

dependencies {
  api(project(":flow-event:flow-event-core"))
  api(libs.androidx.lifecycle.runtime.ktx)
  api(libs.kotlinx.coroutines.core)

  testImplementation(libs.tests.junit)
}
