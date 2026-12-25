plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  // Gradle public API is supplied by the target Gradle runtime/daemon.
  compileOnly(gradleApi())
  compileOnly(libs.gradle.base.annotations)
  compileOnly(libs.gradle.stdlib.java.extensions)
  compileOnly(libs.gradle.java.language.extensions)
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
