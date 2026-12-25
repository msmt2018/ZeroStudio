plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:tooling-api"))
  api(project(":gradle-tooling:tooling-event"))
  implementation(project(":gradle-tooling:gradle-tooling-api"))
  implementation(project(":gradle-tooling:gradle-build"))
  implementation(project(":gradle-tooling:gradle-model"))
  implementation(project(":gradle-tooling:gradle-task"))
  implementation(project(":gradle-tooling:gradle-diagnostics"))
  implementation(project(":gradle-tooling:gradle-cache"))
  implementation(project(":gradle-tooling:gradle-compatibility"))

  testImplementation(libs.tests.junit)
  testImplementation(libs.tests.kotlinx.coroutines.test)
  testImplementation(gradleTestKit())
}

tasks.test {
  useJUnit()
}
