plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  // Gradle public API is supplied by the target Gradle runtime/daemon.
  // Gradle 9.9.4 no longer publishes gradle-base-annotations or
  // gradle-java-language-extensions as standalone Maven modules.
  // Keep this module on the Gradle API supplied by gradleApi() instead
  // of resolving stale standalone coordinates.
  compileOnly(gradleApi())
  compileOnly(libs.gradle.stdlib.java.extensions)
  compileOnly(libs.gradle.concurrent)
  compileOnly(libs.gradle.functional)
  compileOnly(libs.gradle.io)
  compileOnly(libs.gradle.time)
  testImplementation(libs.tests.junit)
  testImplementation(gradleTestKit())
}

tasks.test {
  useJUnit()
}
