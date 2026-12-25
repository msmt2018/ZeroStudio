plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:tooling-api"))
  api(project(":gradle-tooling:tooling-model"))
  implementation(project(":gradle-tooling:gradle-model"))
  implementation(project(":gradle-tooling:gradle-extension"))
  implementation(project(":gradle-tooling:gradle-dependency"))
  implementation(project(":gradle-tooling:gradle-plugin"))
  implementation(project(":gradle-tooling:gradle-script"))
  implementation(project(":gradle-tooling:gradle-declarative"))
  implementation(project(":gradle-tooling:gradle-compatibility"))

  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
}
