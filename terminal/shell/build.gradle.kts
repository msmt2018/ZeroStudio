plugins {
  id("com.android.library")
  id("kotlin-android")
}

android { namespace = "com.termux.shell" }

dependencies {
  implementation(projects.core.common)
  implementation(projects.core.resources)
  implementation(projects.terminal.shared)
  implementation(projects.terminal.emulator)
}
