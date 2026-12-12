import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

kotlin {
  jvmToolchain(BuildConfig.javaVersion.majorVersion.toInt())
}

dependencies {
  api(project(":flow-event:flow-event-core"))

  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
}
