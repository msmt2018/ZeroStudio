import com.android.build.api.dsl.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

extensions.configure<LibraryExtension> {
    namespace = "com.zerostudio.idea.terminal.shared"

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
    }

    externalNativeBuild {
        ndkBuild {
            path = file("src/main/cpp/Android.mk")
        }
    }
}

dependencies {
    compileOnly(libs.google.findbugs.jsr305)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.core)
    implementation(libs.google.material)
    implementation(libs.google.guava)
    implementation(libs.common.markwon.core)
    implementation(libs.common.markwon.extStrikethrough)
    implementation(libs.common.markwon.linkify)
    implementation(libs.common.markwon.recycler)
    implementation(libs.common.hiddenApiBypass)
    implementation(libs.androidx.window.v1alpha9)
    implementation(libs.common.io)

    implementation(projects.core.common)
    implementation(projects.core.resources)
    implementation(projects.terminal.view)
    implementation(projects.utilities.buildInfo)
    implementation(projects.utilities.preferences)
    implementation(projects.terminal.am)

    testImplementation(projects.testing.unitTest)
    testImplementation(projects.testing.androidTest)
    testImplementation(libs.tests.junit)
}
