plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:tooling-api"))
  api(project(":gradle-tooling:tooling-event"))
  api(project(":gradle-tooling:tooling-model"))
  implementation(project(":gradle-tooling:tooling-runtime"))
  implementation(project(":gradle-tooling:tooling-adapter"))
  implementation(project(":gradle-tooling:gradle-build"))
  implementation(project(":gradle-tooling:gradle-model"))
  implementation(project(":gradle-tooling:gradle-task"))
  implementation(project(":gradle-tooling:gradle-dsl"))
  implementation(project(":gradle-tooling:gradle-extension"))
  implementation(project(":gradle-tooling:gradle-compatibility"))

  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
}
