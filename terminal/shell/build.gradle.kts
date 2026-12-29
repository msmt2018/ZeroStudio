import com.android.build.api.dsl.LibraryExtension

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

extensions.configure<LibraryExtension> {
    namespace = "com.termux.shell"
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.core.resources)
    implementation(projects.terminal.shared)
    implementation(projects.terminal.emulator)
    implementation(projects.terminal.runtime)

    testImplementation(libs.tests.junit)
}
