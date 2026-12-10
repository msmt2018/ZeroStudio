import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.api"
}

dependencies {
  // Public LSP contracts deliberately expose Eclipse LSP4J protocol types.
  api(libs.common.org.eclipse.lsp4j)

  testImplementation(libs.tests.junit)
  testImplementation(libs.common.kotlin.coroutines.android)
}
