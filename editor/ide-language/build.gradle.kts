plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val useIntelliJFernflower =
    providers.gradleProperty("zero.decompile.fernflower").orNull == "true"

android {
    namespace = "com.zerostudio.language"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // JavaParserFacade directly instantiates JavaParser at runtime.
    implementation("com.github.javaparser:javaparser-core:3.27.1")

    // Shared in-process decompiler API and Android engine providers.
    implementation(projects.decompile.api)
    if (useIntelliJFernflower) {
        implementation(projects.decompile.engineFernflower)
    } else {
        implementation(projects.decompile.engineVineflower)
    }
    implementation(projects.decompile.engineJadx)
    implementation(projects.decompile.engineCfr)

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.hamcrest:hamcrest-core:1.3")
}
