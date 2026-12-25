plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:gradle-dsl"))
  api(libs.tooling.gradleApi)
  compileOnly(gradleApi())
  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
}
