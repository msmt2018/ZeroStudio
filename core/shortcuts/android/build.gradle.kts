plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.zerostudio.idea.shortcuts.android"
    compileSdk = 37
    defaultConfig { minSdk = 23 }
}

dependencies {
    api(projects.core.shortcuts.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
}
