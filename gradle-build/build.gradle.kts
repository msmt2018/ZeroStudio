plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":tooling-api"))
  implementation(project(":gradle-core"))
  implementation(project(":gradle-tooling-api"))
  implementation(project(":gradle-model"))
  testImplementation(libs.tests.junit)
}
