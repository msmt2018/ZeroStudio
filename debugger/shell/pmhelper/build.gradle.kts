plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.zerostudio.idea.shell.core.pmhelper"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

configurations.configureEach {
    if (
        name == "implementation" ||
        name.endsWith("RuntimeClasspath") ||
        name.endsWith("CompileClasspath")
    ) {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    }
}

dependencies {
    compileOnly(project(":debugger:shell:pmhelper-stubs"))
    testImplementation(libs.tests.junit)
}
