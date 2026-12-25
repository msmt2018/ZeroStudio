plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":tooling-api"))
  api(project(":tooling-event"))
  testImplementation(libs.tests.junit)
}
