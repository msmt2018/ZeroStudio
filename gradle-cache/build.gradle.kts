plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":tooling-api"))
  api(libs.gradle.build.cache.spi)
  // These implementation artifacts are isolated from the public cache API.
  compileOnly(libs.gradle.hashing)
  compileOnly(libs.gradle.persistent.cache)
  testImplementation(libs.tests.junit)
}
