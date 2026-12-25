plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-dsl"))
  implementation(project(":gradle-kotlin"))
  implementation(project(":gradle-groovy"))
  compileOnly(libs.gradle.files)
  compileOnly(libs.gradle.classloaders)
  testImplementation(libs.tests.junit)
}
