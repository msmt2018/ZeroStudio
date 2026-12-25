plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:tooling-api"))
  implementation(project(":gradle-tooling:gradle-model"))
  // Depend only on Gradle's supported API surface. The internal
  // dependency-management implementation is not a published SDK artifact.
  compileOnly(gradleApi())
  testImplementation(libs.tests.junit)
}
