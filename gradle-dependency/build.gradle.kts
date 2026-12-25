plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":tooling-api"))
  implementation(project(":gradle-model"))
  // Gradle's dependency-management implementation is internal. Keep it
  // compile-only and behind normalized models; never expose its types.
  compileOnly(libs.gradle.dependency.management)
  compileOnly(gradleApi())
  testImplementation(libs.tests.junit)
}
