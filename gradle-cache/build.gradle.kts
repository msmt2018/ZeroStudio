plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":tooling-api"))
  api(libs.gradle.build.cache.spi)
  // These implementation artifacts are isolated from the public cache API.
  compileOnly(libs.gradle.hashing)
  compileOnly(libs.gradle.hashing)
  compileOnly(libs.gradle.persistent.cache)
  compileOnly(libs.gradle.build.cache.base)
  compileOnly(libs.gradle.snapshots)
  compileOnly(libs.gradle.io)
  compileOnly(libs.gradle.time)
  testImplementation(libs.tests.junit)
}
