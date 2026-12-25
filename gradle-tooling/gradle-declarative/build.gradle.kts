plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:gradle-dsl"))
  implementation(libs.gradle.declarative.dsl.api)
  compileOnly(libs.gradle.declarative.dsl.core)
  implementation(libs.gradle.declarative.dsl.tooling.models)
  // Evaluator is isolated from the Android Host and is loaded only by the
  // dedicated Gradle-side integration when that capability is enabled.
  compileOnly(libs.gradle.declarative.dsl.evaluator)
  testImplementation(libs.tests.junit)
}
