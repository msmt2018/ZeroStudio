plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-dsl"))
  api(libs.gradle.kotlin.dsl.tooling.models)
  compileOnly(libs.gradle.kotlin.dsl)
  compileOnly(libs.gradle.kotlin.dsl.tooling.builders)
  testImplementation(libs.tests.junit)
}
