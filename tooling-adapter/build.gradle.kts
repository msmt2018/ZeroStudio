plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":tooling-api"))
  api(project(":tooling-model"))
  implementation(project(":gradle-model"))
  implementation(project(":gradle-extension"))
  implementation(project(":gradle-dependency"))
  implementation(project(":gradle-plugin"))
  implementation(project(":gradle-script"))
  implementation(project(":gradle-declarative"))
  implementation(project(":gradle-compatibility"))

  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
}
