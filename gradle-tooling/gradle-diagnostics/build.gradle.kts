plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:tooling-api"))
  implementation(project(":gradle-tooling:gradle-tooling-api"))
  // Build Operations is an internal Gradle integration surface.
  compileOnly(libs.gradle.build.operations)
  compileOnly(gradleApi())
  testImplementation(libs.tests.junit)
}
