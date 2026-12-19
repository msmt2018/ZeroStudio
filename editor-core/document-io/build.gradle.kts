import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.document.io"
}

dependencies {
  api(project(":editor-core:editor-api"))
  implementation(project(":editor-core:document-engine"))
  implementation(libs.common.kotlin.coroutines.android)

  testImplementation(libs.tests.junit)
  androidTestImplementation(libs.tests.androidx.junit)
}
