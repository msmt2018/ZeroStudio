plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.org.jetbrains.kotlin.plugin.serialization)
}
kotlin { jvmToolchain(17) }
dependencies {
    api(libs.kotlinx.serialization.json)
    testImplementation(libs.tests.junit)
}
