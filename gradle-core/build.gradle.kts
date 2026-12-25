plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  // Gradle public API is supplied by the target Gradle runtime/daemon.
  compileOnly(gradleApi())
  testImplementation(libs.tests.junit)
  testImplementation(gradleTestKit())
}

tasks.test {
  useJUnit()
}
