import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.api"
}

dependencies {
  // Public contracts expose these protocol and reactive-state types to API consumers.
  api(libs.common.org.eclipse.lsp4j)
  api(libs.kotlinx.coroutines.core)

  testImplementation(libs.tests.junit)
}
