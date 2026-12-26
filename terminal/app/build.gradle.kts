@file:Suppress("DEPRECATION")

import com.android.build.api.dsl.LibraryExtension
import java.net.URL
import java.security.MessageDigest
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

val proRootRelease = "v1.2.8"
val proRootArtifacts = mapOf(
    "libproroot.so" to "a4e74d75b66cdc02b080adfe863dbf9951c3b30610d77beddc95488d5fe5de01",
    "libproroot-runtime.so" to "8c47a0a7db32d84c179ebb5bf3640f655a3181860ece5886ae44d92858730c34",
    "libproroot-bridge.so" to "1c5bc9537a270e8bf8b1c70222813f57b60b828bfb5503ddf8fe37685092de2f",
    "libproroot-linker.so" to "51a0ec5bfed00e572a0de09e22d9057e2befc386b78e426613d3e0ab03f4ecee",
    "libproroot-stub-loader.so" to "06c6624db3bdc45b9ced151cd781df439a37b47731d244b93e9d6a58cd48cde0",
)
val proRootJniLibs = layout.buildDirectory.dir("generated/proroot/jniLibs")

val downloadProRootBinaries by tasks.registering {
    val outputDir = proRootJniLibs.map { it.dir("arm64-v8a") }
    outputs.dir(outputDir)
    doLast {
        val dir = outputDir.get().asFile
        dir.mkdirs()
        proRootArtifacts.forEach { (name, expectedSha256) ->
            val target = dir.resolve(name)
            if (target.isFile && target.inputStream().use { input ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                    digest.digest().joinToString("") { "%02x".format(it) }
                } == expectedSha256) return@forEach

            val url = URL("https://github.com/coderredlab/proroot/releases/download/$proRootRelease/$name")
            val temporary = dir.resolve("$name.download")
            url.openStream().use { input -> temporary.outputStream().use(input::copyTo) }
            val actual = temporary.inputStream().use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
            check(actual == expectedSha256) {
                "proroot artifact SHA-256 mismatch for $name: $actual"
            }
            check(temporary.renameTo(target)) { "Unable to install verified proroot artifact: $name" }
        }
    }
}

extensions.configure<LibraryExtension> {
    // AGP 9's Android SourceSet API rejects Provider<Directory>.
    // Resolve the stable generated path here; preBuild below owns the task dependency.
    sourceSets.getByName("main").jniLibs.srcDir(proRootJniLibs.get().asFile)
    namespace = "com.zerostudio.idea.terminal"

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
        compose = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

dependencies {
    implementation(projects.terminal.proot)
    implementation(projects.terminal.runtime)
    implementation(project(":core:rootfs-catalog"))
    api(projects.core.resources)
    implementation(projects.core.common)
    implementation(projects.terminal.shared)
    api(libs.androidx.appcompat)
    api(libs.google.material)
    api(libs.androidx.constraintlayout)
    api(libs.androidx.navigation.fragment)
    api(libs.androidx.navigation.ui)
    api(libs.androidx.nav.fragment)
    api(libs.androidx.nav.ui)
    api(libs.androidx.activity)
    api(libs.androidx.lifecycle.viewmodel.ktx)
    api(libs.androidx.lifecycle.runtime.ktx)

    api(libs.androidx.activity.compose)
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.ui.graphics)
    api(libs.androidx.compose.material3)
    api(libs.androidx.navigation.compose)
    api(libs.androidx.compose.material.icons.core)
    api(libs.androidx.palette.ktx)
    api(libs.com.google.accompanist.systemuicontroller)

    api(project(":terminal:view"))
    api(project(":terminal:emulator"))
    api(libs.common.utilcode)
    api(libs.okhttp)
    implementation(libs.common.org.tukaani.tarxzip)
    api(project(":terminal:components"))

    testImplementation(libs.tests.junit)
    androidTestImplementation(libs.tests.androidx.junit)
    androidTestImplementation(libs.tests.androidx.test.runner)
}

tasks.named("preBuild").configure { dependsOn(downloadProRootBinaries) }
