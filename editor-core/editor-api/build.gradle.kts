import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.api"
}

dependencies {
  testImplementation("org.jetbrains.kotlin:kotlin-test-junit5:2.4.21")
  testRuntimeOnly(libs.tests.junit.platformLauncher)
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
  useJUnitPlatform()
}
