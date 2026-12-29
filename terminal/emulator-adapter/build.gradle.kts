import com.android.build.api.dsl.LibraryExtension

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

extensions.configure<LibraryExtension> {
    namespace = "com.zerostudio.idea.terminal.emulator.adapter"

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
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
}

dependencies {
    api(projects.terminal.runtime)
    api(projects.terminal.emulator)
    api(projects.terminal.view)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.annotation)

    testImplementation(libs.tests.junit)
    testImplementation(libs.tests.kotlinx.coroutines.test)
}
