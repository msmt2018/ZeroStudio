plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

dependencies {
    implementation(libs.common.brotli.dec)
    testImplementation(libs.tests.junit)
    testImplementation(libs.tests.robolectric)
}

android {
    namespace = "me.zerostudio.rootfscatalog"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

