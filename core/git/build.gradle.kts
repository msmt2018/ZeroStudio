plugins {
  alias(libs.plugins.android.library)
}

android {
  namespace = "com.zerostudio.idea.git"

  defaultConfig {
    // Keep the native Git bridge aligned with the ABI set configured by
    // AndroidModuleConf (armeabi-v7a, arm64-v8a and x86_64).
    externalNativeBuild {
      cmake {
        arguments += listOf("-DANDROID_STL=none")
      }
    }
  }

  externalNativeBuild {
    cmake {
      path = file("CMakeLists.txt")
      version = "3.31.1"
    }
  }

  sourceSets {
    getByName("main") {
      // This module owns only the Git24j Java binding and the native libgit2
      // bridge. PuppyGit's Android-facing Kotlin sources are staged into
      // :core:app, where their application resources and services live.
      java {
        setSrcDirs(listOf("src/main/java"))
        include("com/github/git24j/core/**")
      }
      jniLibs.srcDir("src/main/jniLibs")
    }
  }
}

dependencies {
  // Git24j uses javax.annotation annotations on its public Java API.
  implementation(libs.google.findbugs.jsr305)
}
