plugins {
  alias(libs.plugins.android.test)
  alias(libs.plugins.baselineprofile)
}

android {
  namespace = "com.zerostudio.baselineprofile"
  compileSdk {
    version = release(37) {
      minorApiLevel = 1
    }
  }

  defaultConfig {
    minSdk = 28
    targetSdk = 37
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  targetProjectPath = ":core:app"
}

baselineProfile {
  useConnectedDevices = true
}

dependencies {
  implementation(libs.androidx.benchmark.macro.junit4)
  implementation(libs.tests.androidx.junit)
  implementation(libs.tests.androidx.uiautomator)
}

androidComponents {
  onVariants { variant ->
    val artifactsLoader = variant.artifacts.getBuiltArtifactsLoader()
    variant.instrumentationRunnerArguments.put(
      "targetAppId",
      variant.testedApks.map { artifactsLoader.load(it)?.applicationId }
    )
  }
}
