import com.android.build.api.dsl.LibraryExtension

plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.kotlin.android)
  id("kotlin-parcelize")
  alias(libs.plugins.com.google.devtools.ksp)
  alias(libs.plugins.androidx.room)
  alias(libs.plugins.org.jetbrains.kotlin.plugin.serialization)
  alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

room {
  // Room 2.8+ requires an explicit schema output directory for migration validation.
  schemaDirectory("$projectDir/schemas")
}

extensions.configure<LibraryExtension> {
  namespace = "com.zerostudio.idea.git"

  buildFeatures {
    buildConfig = true
    // AGP's project configuration disables generated resource values; this module needs resValue below.
    resValues = true
  }

  defaultConfig {
    // Keep legacy PuppyGit constants available while this module is built as an Android library.
    buildConfigField("String", "APPLICATION_ID", "\"com.zerostudio.idea\"")
    buildConfigField("int", "VERSION_CODE", "136")
    // Preserve the module’s legacy version API while deriving the name from the repository version.
    buildConfigField("String", "VERSION_NAME", "\"${rootProject.version}\"")
    // Must match the manifest provider authority and the resource value below.
    buildConfigField("String", "FILE_PROVIDIER_AUTHORITY", "\"com.zerostudio.idea.file_provider\"")
    resValue("string", "file_provider_authority", "com.zerostudio.idea.file_provider")

    externalNativeBuild {
      cmake {
        arguments += listOf("-DANDROID_STL=none")
      }
    }
  }

  externalNativeBuild {
    cmake {
      path = file("CMakeLists.txt")
      version = "3.31.1"
    }
  }

  sourceSets {
    getByName("main") {
      java {
        // AGP 9 exposes Java source directories as a mutable directory set.
        // Replace the default source root with explicit package roots so the
        // vendored Sora implementation is not compiled alongside build-deps:editor.
        // Keep the remaining local Java/Kotlin packages and PuppyGit bridge sources.
        directories.clear()
        directories.addAll(
          listOf(
            "src/main/java/com",
            "src/main/java/dev",
            "src/main/java/io/github/rosemoe/sora/langs/textmate",
            "src/main/java/io/github/rosemoe/sora/ppgit",
            "src/main/java/me",
            "src/main/java/org",
          )
        )
      }
      jniLibs.srcDir("src/main/jniLibs")
    }
  }
}

dependencies {
  // Font resources referenced by the retained PuppyGit Compose UI.
  implementation(project(":core:resources"))

  // OpenPGP API, for sign commits by OpenKeychain or other provider apps
  implementation("com.github.open-keychain:openpgp-api:v11")

  // file encoding detector
  implementation("com.github.albfernandez:juniversalchardet:2.5.0")

  // Use the shared Sora Editor composite module instead of compiling a second
  // partial copy from this module's source tree.
  implementation(libs.common.editor)

  // Sora/editor related dependencies retained from the original module
  implementation("org.eclipse.jdt:org.eclipse.jdt.annotation:2.3.100")
  implementation("org.jruby.joni:joni:2.2.6")
  implementation("com.google.code.gson:gson:2.13.1")
  implementation("org.snakeyaml:snakeyaml-engine:2.10")

  // Temporary Markdown dependencies
  val markwonVersion = "4.6.2"
  val coilVersion = "2.7.0"
  implementation("androidx.appcompat:appcompat:1.7.1")
  implementation("io.noties.markwon:core:$markwonVersion")
  implementation("io.noties.markwon:ext-strikethrough:$markwonVersion")
  implementation("io.noties.markwon:ext-tables:$markwonVersion")
  implementation("io.noties.markwon:html:$markwonVersion")
  implementation("io.noties.markwon:linkify:$markwonVersion")
  implementation("io.noties.markwon:ext-tasklist:$markwonVersion")
  implementation("com.github.jeziellago:Markwon:58aa5aba6a")

  // File manager image thumbnails
  implementation("io.coil-kt:coil:$coilVersion")
  implementation("io.coil-kt:coil-compose:$coilVersion")
  implementation("io.coil-kt:coil-gif:$coilVersion")
  implementation("io.coil-kt:coil-svg:$coilVersion")

  // Ktor server (git pull/push API)
  val ktorVersion = "3.2.2"
  implementation("io.ktor:ktor-server-core:$ktorVersion")
  implementation("io.ktor:ktor-server-netty:$ktorVersion")
  implementation("io.ktor:ktor-serialization-kotlinx-json:$ktorVersion")
  implementation("io.ktor:ktor-server-content-negotiation:$ktorVersion")

  implementation("at.favre.lib:bcrypt:0.10.2")
  implementation("androidx.documentfile:documentfile:1.1.0")

  val lifecycleVersion = "2.10.0"
  implementation("androidx.lifecycle:lifecycle-runtime-compose:$lifecycleVersion")
  implementation("androidx.lifecycle:lifecycle-runtime-ktx:$lifecycleVersion")

  // Room
  val room_version = "2.8.4"
  implementation("androidx.room:room-runtime:$room_version")
  annotationProcessor("androidx.room:room-compiler:$room_version")
  ksp("androidx.room:room-compiler:$room_version")
  implementation("androidx.room:room-ktx:$room_version")

  implementation("com.google.code.findbugs:jsr305:3.0.2")
  implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
  implementation("androidx.navigation:navigation-compose:2.9.8")

  // Splash screen
  implementation("androidx.core:core-splashscreen:1.2.0")

  // Compose dependencies
  val composeBom = platform("androidx.compose:compose-bom:2025.07.00")
  coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
  implementation("androidx.core:core-ktx:1.18.0")
  implementation("androidx.activity:activity-compose:1.13.0")
  implementation(composeBom)
  implementation("androidx.compose.ui:ui")
  implementation("androidx.compose.ui:ui-graphics")
  implementation("androidx.compose.ui:ui-tooling-preview")
  implementation("androidx.compose.material3:material3")
  implementation("androidx.compose.material:material-icons-extended")

  testImplementation(composeBom)
  testImplementation("junit:junit:4.13.2")
  androidTestImplementation("androidx.test.ext:junit:1.3.0")
  androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
  androidTestImplementation(composeBom)
  androidTestImplementation("androidx.compose.ui:ui-test-junit4")
  debugImplementation("androidx.compose.ui:ui-tooling")
  debugImplementation("androidx.compose.ui:ui-test-manifest")
}
