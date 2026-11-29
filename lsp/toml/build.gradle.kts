import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android { namespace = "${BuildConfig.packageName}.lsp.toml" }

dependencies {
  implementation(files("libs/toml.jar"))
  implementation(projects.utilities.shared)
}
