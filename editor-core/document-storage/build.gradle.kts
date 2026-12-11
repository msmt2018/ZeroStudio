import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.document.storage"
}

dependencies {
  api(project(":editor-core:piecetable"))
  api(project(":editor-core:editor-api"))
  implementation(libs.common.kotlin.coroutines.android)

  testImplementation(libs.tests.junit)
  testImplementation(libs.common.kotlin.coroutines.android)
}
