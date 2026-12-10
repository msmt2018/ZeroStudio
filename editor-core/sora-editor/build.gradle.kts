import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.sora"
}

dependencies {
  api(project(":editor-core:editor-api"))
  implementation("com.zerostudio.idea.build:editor")

  testImplementation(libs.tests.junit)
}
