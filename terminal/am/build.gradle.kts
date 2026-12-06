plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.zerostudio.idea.terminal.am"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}
