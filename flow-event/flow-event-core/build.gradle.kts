import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

kotlin {
  jvmToolchain(BuildConfig.javaVersion.majorVersion.toInt())
}

dependencies {
  api(libs.kotlinx.coroutines.core)

  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
  testLogging {
    events("failed")
    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
  }
}
