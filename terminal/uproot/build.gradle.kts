import com.android.build.api.dsl.LibraryExtension

plugins {
    alias(libs.plugins.android.library)
}

val generatedProotJniLibs = layout.buildDirectory.dir("generated/uproot-jniLibs")

extensions.configure<LibraryExtension> {
    // Keep the library resource namespace distinct from the host application.
    // Kotlin/Java package names remain unchanged.
    namespace = "com.zerostudio.idea.terminal.uproot"

    sourceSets.getByName("main").jniLibs.directories.add(generatedProotJniLibs.get().asFile.absolutePath)

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
        externalNativeBuild {
            cmake {
                arguments += "-DPROOT_JNI_LIBS_DIR=${generatedProotJniLibs.get().asFile.absolutePath}"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.google.material)
    testImplementation(libs.tests.junit)
    androidTestImplementation(libs.tests.androidx.junit)
    androidTestImplementation(libs.tests.androidx.espresso.core)
}
