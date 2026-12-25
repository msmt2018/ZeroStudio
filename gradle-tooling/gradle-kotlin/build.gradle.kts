plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:gradle-dsl"))
  api(libs.tooling.gradleApi)
  compileOnly(libs.gradle.kotlin.dsl)
  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
}
