import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.presentation"
}

dependencies {
  api(project(":editor-core:editor-api"))
  implementation(project(":editor-core:document-paging"))

  // Compose UI is the rendering backend; this module deliberately does not own
  // an Activity, View hierarchy, or lifecycle integration.
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.compose.ui)

  testImplementation(libs.tests.junit)
}
