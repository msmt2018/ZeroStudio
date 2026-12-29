plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.org.jetbrains.kotlin.plugin.serialization)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":ai-agent:credential"))
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    api(libs.google.auth.library.oauth2.http)
    testImplementation(libs.tests.junit)
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
}
