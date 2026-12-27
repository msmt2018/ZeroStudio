plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.org.jetbrains.kotlin.plugin.serialization)
}
kotlin { jvmToolchain(17) }
dependencies {
    api(project(":ai-agent:chat-model"))
    api(project(":ai-agent:chat-storage"))
    api(project(":ai-agent:chat-context"))
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    testImplementation(libs.tests.junit)
    testImplementation(libs.tests.kotlinx.coroutines.test)
}
