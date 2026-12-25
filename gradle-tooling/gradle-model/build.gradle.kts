plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":tooling-api"))
  api(project(":tooling-model"))
  implementation(project(":gradle-core"))
  implementation(project(":gradle-tooling-api"))
  testImplementation(libs.tests.junit)
}
