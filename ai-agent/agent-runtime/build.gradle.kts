plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.org.jetbrains.kotlin.plugin.serialization)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":ai-agent:api"))
    api(project(":ai-agent:chat-model"))
    api(project(":ai-agent:chat-context"))
    api(project(":ai-agent:chat-runtime"))
    api(project(":ai-agent:planner"))
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    testImplementation(libs.tests.junit)
    testImplementation(libs.tests.kotlinx.coroutines.test)
}
