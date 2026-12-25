plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:tooling-api"))
  api(project(":gradle-tooling:tooling-event"))
  testImplementation(libs.tests.junit)
}
