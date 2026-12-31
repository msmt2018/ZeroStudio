import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
  id("com.zerostudio.idea.editor-grammar-kit")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.editor.language"
}

dependencies {
  implementation(libs.common.kotlin.coroutines.android)

  testImplementation(libs.tests.junit)
}
