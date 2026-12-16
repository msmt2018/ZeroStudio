plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.org.jetbrains.kotlin.plugin.serialization)
}

dependencies {
  api(libs.kotlinx.coroutines.core)
  api(libs.kotlinx.serialization.json)
  testImplementation(libs.tests.junit)
}

tasks.test { useJUnit() }
