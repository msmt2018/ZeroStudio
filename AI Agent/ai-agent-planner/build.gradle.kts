plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":ai-agent:api"))
    testImplementation(libs.tests.junit)
    testImplementation(libs.tests.kotlinx.coroutines.test)
}
