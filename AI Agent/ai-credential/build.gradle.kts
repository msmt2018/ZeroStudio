plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":ai-agent:provider-api"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.tests.junit)
}
