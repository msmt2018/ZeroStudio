import com.android.build.api.dsl.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

extensions.configure<LibraryExtension> {
    namespace = "com.zerostudio.idea.terminal.runtime"

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = false
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

dependencies {
    implementation(project(":core:chatai:workspace"))
    api(project(":flow-event:flow-event-core"))
    implementation(projects.terminal.emulator)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.common.kotlin.coroutines.android)
    implementation(libs.androidx.annotation)

    testImplementation(libs.tests.junit)
    testImplementation(libs.tests.kotlinx.coroutines.test)
    testImplementation(libs.tests.robolectric)
    testImplementation(libs.tests.mockito.kotlin)
}
