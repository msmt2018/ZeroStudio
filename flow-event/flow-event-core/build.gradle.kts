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

  testImplementation(kotlin("test"))
  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
}
