plugins {
  id("java-library")
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":gradle-core"))
  implementation(project(":gradle-extension"))
  compileOnly(gradleApi())
  testImplementation(libs.tests.junit)
  testImplementation(gradleTestKit())
}

tasks.test {
  useJUnit()
}
