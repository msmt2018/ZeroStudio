plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}
dependencies {
  api(libs.kotlinx.coroutines.core)
  api(projects.core.shortcuts.core)
  testImplementation(libs.tests.junit)
}
tasks.test { useJUnit() }
