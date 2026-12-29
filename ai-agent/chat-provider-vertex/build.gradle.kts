plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.org.jetbrains.kotlin.plugin.serialization)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":ai-agent:chat-runtime"))
    api(project(":ai-agent:provider-vertex"))
    api(project(":ai-agent:provider-gemini"))
    api(project(":ai-agent:provider-api"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.tests.junit)
    testImplementation(libs.okhttp)
}
