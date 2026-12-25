plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:tooling-api"))
  implementation(project(":gradle-tooling:gradle-core"))
  implementation(project(":gradle-tooling:gradle-tooling-api"))
  implementation(project(":gradle-tooling:gradle-model"))
  testImplementation(libs.tests.junit)
}
