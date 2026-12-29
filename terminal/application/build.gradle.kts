@file:Suppress("DEPRECATION")

import com.android.build.api.dsl.ApplicationExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

extensions.configure<ApplicationExtension> {
    namespace = "com.zerostudio.idea.terminal"
    defaultConfig {
        applicationId = "com.zerostudio.idea.terminal.standalone"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
        compose = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

configurations.configureEach {
    // The legacy Android Extensions runtime duplicates IgnoredOnParcel from Parcelize.
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-android-extensions-runtime")
}

dependencies {
    coreLibraryDesugaring(libs.androidx.libDesugaring)
    implementation(projects.terminal.proot)
    implementation(projects.terminal.runtime)
    implementation(project(":core:rootfs-catalog"))
    implementation(projects.core.resources)
    implementation(projects.core.common)
    implementation(projects.terminal.shared)
    implementation(libs.androidx.appcompat)
    implementation(libs.google.material)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.navigation.fragment)
    implementation(libs.androidx.navigation.ui)
    implementation(libs.androidx.nav.fragment)
    implementation(libs.androidx.nav.ui)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.palette.ktx)
    implementation(libs.com.google.accompanist.systemuicontroller)

    implementation(project(":terminal:view"))
    implementation(project(":terminal:emulator"))
    implementation(libs.common.utilcode)
    implementation(libs.okhttp)
    implementation(libs.common.org.tukaani.tarxzip)
    implementation(project(":terminal:components"))

    testImplementation(libs.tests.junit)
    androidTestImplementation(libs.tests.androidx.junit)
    androidTestImplementation(libs.tests.androidx.test.runner)
}
