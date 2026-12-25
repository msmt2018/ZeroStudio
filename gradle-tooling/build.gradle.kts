plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":tooling-api"))
  api(project(":tooling-event"))
  api(project(":tooling-model"))
  implementation(project(":tooling-runtime"))
  implementation(project(":tooling-adapter"))
  implementation(project(":gradle-build"))
  implementation(project(":gradle-model"))
  implementation(project(":gradle-task"))
  implementation(project(":gradle-dsl"))
  implementation(project(":gradle-extension"))
  implementation(project(":gradle-compatibility"))

  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
}
