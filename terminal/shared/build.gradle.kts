plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.zerostudio.idea.terminal.shared"

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
    }

    externalNativeBuild {
        ndkBuild {
            path = file("src/main/cpp/Android.mk")
        }
    }
}

dependencies {
    // ShareUtils uses javax.annotation.Nullable in source signatures.
    compileOnly(libs.common.javax.annotation.api)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.core)
    implementation(libs.google.material)
    implementation(libs.google.guava)

    implementation(libs.common.markwon.core)
    implementation(libs.common.markwon.extStrikethrough)
    implementation(libs.common.markwon.linkify)
    implementation(libs.common.markwon.recycler)
    implementation(libs.common.hiddenApiBypass)
    implementation(libs.androidx.window.v1alpha9)

    // minSdk is centrally configured as 26, so the current Commons IO API level is supported.
    implementation(libs.common.io)

    implementation(projects.core.common)
    implementation(projects.core.resources)
    implementation(projects.terminal.view)
    implementation(projects.utilities.buildInfo)
    implementation(projects.utilities.preferences)

    implementation(projects.terminal.am)

    testImplementation(projects.testing.unitTest)
    testImplementation(projects.testing.androidTest)
    testImplementation(libs.tests.junit)
}
