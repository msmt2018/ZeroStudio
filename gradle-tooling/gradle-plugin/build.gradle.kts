plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-tooling:gradle-core"))
  implementation(project(":gradle-tooling:gradle-extension"))
  compileOnly(gradleApi())
  testImplementation(libs.tests.junit)
  testImplementation(gradleTestKit())
}

tasks.test {
  useJUnit()
}
