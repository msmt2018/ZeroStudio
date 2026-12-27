plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":ai-agent:provider-vertex"))
    api(project(":ai-agent:credential-google"))
    testImplementation(libs.tests.junit)
}
