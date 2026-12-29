plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.zerostudio.ai.credential.android"
}

dependencies {
    api(project(":ai-agent:credential"))
}
