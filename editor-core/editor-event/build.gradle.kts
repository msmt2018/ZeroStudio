import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.editor.event"
}

dependencies {
  api(project(":editor-core:editor-api"))
  api(project(":flow-event:flow-event-core"))
  testImplementation(libs.tests.junit)
}
