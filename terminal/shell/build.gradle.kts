plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.termux.shell"
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.core.resources)
    implementation(projects.terminal.shared)
    // The shell source directly consumes Termux Shared API types. The shared
    // module keeps this dependency internal, so declare it explicitly here.
    implementation(projects.terminal.am)
    implementation(projects.terminal.emulator)
}
