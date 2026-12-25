plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":tooling-api"))
  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
}
