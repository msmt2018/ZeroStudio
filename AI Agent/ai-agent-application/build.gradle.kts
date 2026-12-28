plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.zerostudio.ai.agent.application"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        minSdk = 23
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":ai-agent:agent-runtime"))
    api(project(":ai-agent:agent-storage-android"))
    api(project(":ai-agent:chat-runtime"))
    api(project(":core:projects"))
    api(project(":editor-core:editor-api"))
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.tests.junit)
    testImplementation(libs.tests.robolectric)
    testImplementation(libs.tests.androidx.test.core)
}
