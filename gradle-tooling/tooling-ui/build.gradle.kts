import com.android.build.api.dsl.LibraryExtension

plugins {
  id("com.android.library")
  id("org.jetbrains.kotlin.android")
  alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

extensions.configure<LibraryExtension> {
  namespace = "com.zerostudio.idea.tooling.ui"
  buildFeatures {
    compose = true
  }
}

dependencies {
  api(project(":gradle-tooling:tooling-api"))
  implementation(project(":gradle-tooling:tooling-event"))
  implementation(project(":gradle-tooling:tooling-model"))
  implementation(project(":gradle-tooling:gradle-tooling"))

  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.foundation)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.lifecycle.runtime.compose)

  debugImplementation(libs.androidx.compose.ui.tooling)
  testImplementation(libs.tests.junit)
}
