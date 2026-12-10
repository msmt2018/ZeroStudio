import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.document.paging"
}

dependencies {
  api(project(":editor-core:document-storage"))
  implementation(libs.common.kotlin.coroutines.android)

  testImplementation(libs.tests.junit)
}
