plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:tooling-api"))
  api(project(":gradle-tooling:tooling-model"))
  implementation(project(":gradle-tooling:gradle-core"))
  implementation(project(":gradle-tooling:gradle-tooling-api"))
  testImplementation(libs.tests.junit)
}
