import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.paged.engine"
}

dependencies {
  api(project(":editor-core:editor-api"))
  implementation(project(":editor-core:document-model"))
  implementation(project(":editor-core:document-paging"))
  implementation(libs.kotlinx.coroutines.core)

  testImplementation(libs.tests.junit)
}
