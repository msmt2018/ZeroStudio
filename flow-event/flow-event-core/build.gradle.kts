plugins {
  id("kotlin-jvm")
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  api(libs.kotlinx.coroutines.core)
  testImplementation(kotlin("test"))
  testImplementation(libs.tests.junit)
}
