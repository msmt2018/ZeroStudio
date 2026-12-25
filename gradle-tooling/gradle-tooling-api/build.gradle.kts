plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(libs.tooling.gradleApi)
  implementation(libs.tooling.slf4j)
  runtimeOnly(project(":logging:logger"))
  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
}
