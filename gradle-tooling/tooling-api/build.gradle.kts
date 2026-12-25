plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
}
