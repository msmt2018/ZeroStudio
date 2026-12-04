import com.zerostudio.idea.build.config.BuildConfig
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
  alias(libs.plugins.android.library)
  id("org.jetbrains.kotlin.android")
  id("kotlin-parcelize")
  id("com.google.devtools.ksp")
  id("androidx.room")
  id("org.jetbrains.kotlin.plugin.serialization")
}

val dbSchemaLocation = "$projectDir/schemas"

room { schemaDirectory(dbSchemaLocation) }

val anyAbi = "arm64-v8a"
val prebuiltNativeLibsAvailable =
    file("src/main/jniLibs/$anyAbi/libgit2.so").exists()

android {
  val packageName = "com.catpuppyapp.puppygit.play.pro"

  namespace = packageName
  defaultConfig {
    buildConfigField("String", "FILE_PROVIDIER_AUTHORITY", "\"$packageName.file_provider\"")
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    vectorDrawables { useSupportLibrary = true }
    ndk { abiFilters += listOf("arm64-v8a", "x86_64", "armeabi-v7a") }

    if (prebuiltNativeLibsAvailable) {
      externalNativeBuild {
        cmake {
          arguments += listOf("-DANDROID_STL=none")
        }
      }
    }
    multiDexEnabled = true
  }
  if (prebuiltNativeLibsAvailable) {
    externalNativeBuild {
      cmake {
        path = file("CMakeLists.txt")
        version = "3.31.1"
      }
    }
  } else {
    logger.warn(
        "core:git prebuilt native libs not found at src/main/jniLibs/*/libgit2.so; " +
            "skipping externalNativeBuild. JNI calls will fail to load at runtime."
    )
  }

  // The upstream PuppyGit checkout contains its application implementation in the
  // same source tree as the Git engine. Compile only the engine boundary here:
  // Git24j bindings, ZeroStudio's JNI bridge, and the two UI-independent trust-store
  // adapters. App screens, Compose state, editor/file-manager helpers, repositories,
  // notifications, and PuppyGit application services remain outside core:git.
  sourceSets {
    getByName("main") {
      java {
        setSrcDirs(listOf("src/main/java"))
        include("com/github/git24j/**")
        include("com/zerostudio/idea/git/jni/**")
        include("com/zerostudio/idea/git/utils/Lg2HomeUtils.kt")
        include("com/zerostudio/idea/git/utils/cert/CertMan.kt")
        include("com/zerostudio/idea/git/etc/CertSaver.kt")
      }
    }
  }

  buildTypes {
    release {
      proguardFiles(
          getDefaultProguardFile("proguard-android-optimize.txt"),
          "proguard-rules.pro",
          "gson.pro",
      )
    }
  }
  compileOptions {
    isCoreLibraryDesugaringEnabled = true
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = false
    buildConfig = true
  }
  packaging {
    resources {
      excludes.add("/META-INF/{AL2.0,LGPL2.1}")
      excludes.add("META-INF/INDEX.LIST")
      excludes.add("META-INF/io.netty.versions.properties")
      excludes.add("META-INF/versions/9/module-info.class")
    }
  }
}

dependencies {
  implementation("com.google.code.findbugs:jsr305:3.0.2")
  implementation("androidx.core:core-ktx:1.16.0")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
  coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
  testImplementation(libs.tests.junit)
  androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

kotlin { jvmToolchain(17) }

tasks.withType<KotlinCompile>().configureEach {
  compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}
