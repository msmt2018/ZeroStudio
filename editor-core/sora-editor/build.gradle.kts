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
  api(libs.androidx.collection)

  testImplementation(libs.tests.junit)
}
