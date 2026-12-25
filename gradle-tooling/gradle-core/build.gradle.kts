plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  // Gradle public API is supplied by the target Gradle runtime/daemon.
  // The 9.9.4 distribution API is the supported source for these types;
  // do not resolve removed standalone Gradle implementation modules.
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
