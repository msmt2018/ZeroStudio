plugins {
    alias(libs.plugins.ashell.android.library)
}

android {
    namespace = "com.zerostudio.idea.shell.core.pmhelper"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

configurations.configureEach {
    if (name == "implementation" || name.endsWith("RuntimeClasspath") || name.endsWith("CompileClasspath")) {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    }
}

dependencies {
    compileOnly(project(":core:pmhelper-stubs"))

    testImplementation(libs.junit)
}
