import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.runtime"
}

dependencies {
  api(project(":editor-core:editor-api"))
  api(project(":core:actions:core"))
  api(project(":flow-event:flow-event-core"))
  implementation(project(":editor-core:document-engine"))
  implementation(libs.common.kotlin.coroutines.android)

  testImplementation(libs.tests.junit)
}
