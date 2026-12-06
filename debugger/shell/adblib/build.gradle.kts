plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.cgutman.adblib"

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        baseline = file("lint-baseline.xml")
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
    api(fileTree("libs") { include("*.jar") })
    testImplementation(libs.tests.junit)
}
