plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:gradle-dsl"))
  implementation(project(":gradle-tooling:gradle-kotlin"))
  implementation(project(":gradle-tooling:gradle-groovy"))
  compileOnly(libs.gradle.files)
  compileOnly(libs.gradle.classloaders)
  testImplementation(libs.tests.junit)
}
