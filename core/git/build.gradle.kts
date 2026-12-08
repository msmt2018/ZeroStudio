import com.zerostudio.idea.build.config.BuildConfig
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
  alias(libs.plugins.android.library)
  id("org.jetbrains.kotlin.android")
  id("kotlin-parcelize")
  id("org.jetbrains.kotlin.plugin.serialization")
}

val anyAbi = "arm64-v8a"
val prebuiltNativeLibsAvailable =
    file("src/main/jniLibs/$anyAbi/libgit2.so").exists()

val gitEngineSourcesDir = layout.buildDirectory.dir("generated/source/gitEngine/main")

// The upstream PuppyGit checkout keeps application and engine code in one tree.
// Stage only the engine boundary so app/UI sources cannot leak into this library.
val stageGitEngineSources by tasks.registering(Sync::class) {
  from("src/main/java") {
    include("com/github/git24j/**")
    // App-facing, presentation-independent Git DTOs are compiled from this module too.
    include("com/zerostudio/idea/git/git/BranchNameAndTypeDto.kt")
    include("com/zerostudio/idea/git/git/Upstream.kt")
    include("com/zerostudio/idea/git/jni/**")
    include("com/zerostudio/idea/git/utils/Lg2HomeUtils.kt")
    include("com/zerostudio/idea/git/utils/cert/CertMan.kt")
    include("com/zerostudio/idea/git/etc/CertSaver.kt")
  }
  into(gitEngineSourcesDir)
}

android {
  val packageName = "com.zerostudio.idea.git"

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

  // Compile only the staged Git engine sources. Android's Java source-set DSL in
  // the current AGP version does not expose include() on AndroidSourceDirectorySet.
  sourceSets {
    getByName("main") {
      java.setSrcDirs(listOf(gitEngineSourcesDir))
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
  dependsOn(stageGitEngineSources)
  compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

tasks.withType<JavaCompile>().configureEach {
  dependsOn(stageGitEngineSources)
}
