plugins {
    id("com.android.library")
    id("kotlin-android")
}

android {
    namespace = "com.zerostudio.idea.editor.api"

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(project(":editor-core:sora-editor"))
    api(project(":core:shortcuts:android"))
    api(project(":flow-event:flow-event-editor"))
    api(libs.androidx.compose.foundation)
    api(libs.androidx.compose.material3)

    implementation(libs.common.kotlin.coroutines.android)

    testImplementation(libs.tests.junit)
    testImplementation(libs.tests.robolectric)
}
