plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

android {
    namespace = "com.zerostudio.terminal"
    defaultConfig {
        applicationId = "com.zerostudio.terminal"
        versionCode = 1
        versionName = "1.0.0"
    }
    buildFeatures {
        compose = true
    }
    // PRoot is an executable ELF payload named *.so, not a JNI-loaded library.
    // It must be extracted into ApplicationInfo.nativeLibraryDir so the system
    // linker can execute it directly; APK-internal mmap packaging is insufficient.
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

configurations.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-android-extensions-runtime")
}

dependencies {
    implementation(projects.terminal.ui)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    coreLibraryDesugaring(libs.androidx.libDesugaring)
}
