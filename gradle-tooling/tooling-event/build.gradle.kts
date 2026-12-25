plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:tooling-api"))
  api(libs.kotlinx.coroutines.core)
  testImplementation(libs.tests.junit)
  testImplementation(libs.tests.kotlinx.coroutines.test)
}

tasks.test {
  useJUnit()
}
