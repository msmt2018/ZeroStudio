plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":tooling-api"))
  api(project(":tooling-event"))
  implementation(project(":gradle-tooling-api"))
  implementation(project(":gradle-build"))
  implementation(project(":gradle-model"))
  implementation(project(":gradle-task"))
  implementation(project(":gradle-diagnostics"))
  implementation(project(":gradle-cache"))
  implementation(project(":gradle-compatibility"))

  testImplementation(libs.tests.junit)
  testImplementation(libs.tests.kotlinx.coroutines.test)
  testImplementation(gradleTestKit())
}

tasks.test {
  useJUnit()
}
