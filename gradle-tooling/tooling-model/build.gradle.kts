plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:tooling-api"))
  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
}
