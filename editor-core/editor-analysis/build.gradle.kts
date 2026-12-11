import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.editor.analysis"
}

dependencies {
  api(projects.editorCore.editorApi)
  implementation(libs.common.kotlin.coroutines.android)

  testImplementation(libs.tests.junit)
}
