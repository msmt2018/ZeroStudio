plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:gradle-dsl"))
  // Gradle embeds the Groovy runtime used by its Groovy DSL; consume it only
  // from the Gradle-side runtime instead of shipping another Groovy runtime.
  compileOnly(gradleApi())
  testImplementation(libs.tests.junit)
}
