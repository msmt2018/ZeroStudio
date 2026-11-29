// SPDX-License-Identifier: GPL-3.0-or-later OR Apache-2.0

plugins {
    alias(libs.plugins.android.library)
}

group = "com.zerostudio.idea"
version = "3.1.0"

android {
    namespace = "com.zerostudio.idea.adb"

    defaultConfig {
        aarMetadata {
            minCompileSdk = 1
        }
    }

    testOptions {
    }

    lint {
        baseline = file("lint-baseline.xml")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
            withJavadocJar()
        }
    }
}

dependencies {
    implementation(libs.androidx.annotation)
    implementation(libs.bcprov.jdk15to18)
    implementation(libs.spake2.android)

    testImplementation(libs.tests.junit)
}
