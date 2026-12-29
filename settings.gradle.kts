@file:Suppress("UnstableApiUsage")

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
  includeBuild("composite-builds/build-logic") { name = "build-logic" }

  repositories {
    // Resolve Android Gradle Plugin and AndroidX plugin markers from their authoritative Google Maven first.
    google()
    maven("https://maven-central.storage-download.googleapis.com/maven2/")
    maven("https://repo1.maven.org/maven2/")
    gradlePluginPortal()
    // Alternate Central endpoint avoids a single-host HTTP 429 blocking plugin marker resolution.
    maven("https://repo1.maven.org/maven2/")
    mavenCentral()
    maven("https://maven.scijava.org/content/repositories/public/")
    mavenLocal()
    maven("https://cache-redirector.jetbrains.com/kotlin.bintray.com/kotlin-plugin")
    // JitPack artifacts use the com.github.* namespace. Keep io.github.msmt2018
    // dependencies on Maven Central so unpublished Central coordinates do not fall
    // through to JitPack and surface misleading 401 responses.
    maven("https://jitpack.io") {
      content {
        includeGroupByRegex("com\\.github\\..*")
      }
    }
    maven("https://repo.itextsupport.com/android")
    maven(url = "https://repo.gradle.org/gradle/libs-releases/")
    maven { url = uri("${rootProject.projectDir}/gradle/libs") }
    google()
  }

  resolutionStrategy {
    eachPlugin {
      if (requested.id.id == "io.objectbox") {
        useModule("io.objectbox:objectbox-gradle-plugin:${requested.version}")
      }
    }
  }
}

dependencyResolutionManagement {
  val dependencySubstitutions =
      mapOf(
          "build-deps" to
              arrayOf(
                  "appintro",
                  "fuzzysearch",
                  "google-java-format",
                  "java-compiler",
                  "javac",
                  "javapoet",
                  "jaxp",
                  "jdk-compiler",
                  "jdk-jdeps",
                  "jdt",
                  "layoutlib-api",
                  "logback-core",
                  
                  // "kotlinc",

              ),
      )

    for ((build, modules) in dependencySubstitutions) {
    includeBuild("composite-builds/${build}") {
      this.name = build
      dependencySubstitution {
        for (module in modules) {
          substitute(module("com.zerostudio.idea.build:${module}"))
            .using(project(":${module}"))
        }
        
      }
    }
  }

  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    maven("https://maven-central.storage-download.googleapis.com/maven2/")
    maven("https://repo1.maven.org/maven2/")
    mavenCentral()
    // This must be in dependencyResolutionManagement, not only pluginManagement.
    maven("https://maven.scijava.org/content/repositories/public/")
    mavenLocal()
    // Only resolve com.github.* coordinates from JitPack.
    maven("https://jitpack.io") {
      content {
        includeGroupByRegex("com\\.github\\..*")
      }
    }
    maven("https://repo.itextsupport.com/android")
    maven(url = "https://repo.gradle.org/gradle/libs-releases/")
    maven(url = "https://www.jetbrains.com/intellij-repository/releases/")
    maven { url = uri("${rootProject.projectDir}/gradle/libs") }
  }
  // versionCatalogs { create("ktlib") { from(files("gradle/kotlin.versions.toml")) } }
}

val skipNyx = System.getenv("ZEROSTUDIO_SKIP_NYX") == "true"

buildscript {
  repositories {
    maven("https://maven-central.storage-download.googleapis.com/maven2/")
    maven("https://repo1.maven.org/maven2/")
    mavenCentral()
  }
  dependencies {
    if (System.getenv("ZEROSTUDIO_SKIP_NYX") != "true") classpath("com.mooltiverse.oss.nyx:gradle:2.5.2")
  }
}

val isGitRepo by lazy {
  // 如果遇到"git",构建报错，就设置git的绝对路径，比如d：/git/git.exe
  cmdOutput("git", "rev-parse", "--is-inside-work-tree").trim() == "true"
}

private fun cmdOutput(vararg args: String): String {
  return ProcessBuilder(*args)
      .directory(File("."))
      .redirectErrorStream(true)
      .start()
      .inputStream
      .bufferedReader()
      .readText()
      .trim()
}

FDroidConfig.load(rootDir)

if (FDroidConfig.hasRead && FDroidConfig.isFDroidBuild) {
  gradle.rootProject {
    val regex = Regex("^v\\d+\\.?\\d+\\.?\\d+-\\w+")

    val simpleVersion =
        regex.find(FDroidConfig.fDroidVersionName!!)?.value
            ?: throw IllegalArgumentException(
                "Invalid version '${FDroidConfig.fDroidVersionName}. Version name must have semantic version format.'"
            )

    project.setProperty("version", simpleVersion)
  }
} else if (isGitRepo && !skipNyx) {
  apply { plugin("com.mooltiverse.oss.nyx") }
}

rootProject.name = "ZeroStudio"

// ZeroStudio AI Agent platform. Human-facing source directory intentionally contains a space.
include(":ai-agent:api")
project(":ai-agent:api").projectDir = file("AI Agent/ai-agent-api")
include(":ai-agent:agent-runtime")
project(":ai-agent:agent-runtime").projectDir = file("AI Agent/ai-agent-runtime")
include(":ai-agent:planner")
project(":ai-agent:planner").projectDir = file("AI Agent/ai-agent-planner")
include(":ai-agent:agent-storage-android")
project(":ai-agent:agent-storage-android").projectDir = file("AI Agent/ai-agent-storage-android")
include(":ai-agent:application")
project(":ai-agent:application").projectDir = file("AI Agent/ai-agent-application")
include(":ai-agent:ui")
project(":ai-agent:ui").projectDir = file("AI Agent/ai-agent-ui")
include(":ai-agent:credential")
project(":ai-agent:credential").projectDir = file("AI Agent/ai-credential")
include(":ai-agent:credential-android")
project(":ai-agent:credential-android").projectDir = file("AI Agent/ai-credential-android")
include(":ai-agent:credential-google")
project(":ai-agent:credential-google").projectDir = file("AI Agent/ai-credential-google")
include(":ai-agent:provider-api")
project(":ai-agent:provider-api").projectDir = file("AI Agent/ai-provider-api")
include(":ai-agent:provider-discovery")
project(":ai-agent:provider-discovery").projectDir = file("AI Agent/ai-provider-discovery")
include(":ai-agent:model-registry")
project(":ai-agent:model-registry").projectDir = file("AI Agent/ai-model-registry")
include(":ai-agent:provider-openai")
project(":ai-agent:provider-openai").projectDir = file("AI Agent/ai-provider-openai")
include(":ai-agent:provider-compatible")
project(":ai-agent:provider-compatible").projectDir = file("AI Agent/ai-provider-compatible")
include(":ai-agent:provider-anthropic")
project(":ai-agent:provider-anthropic").projectDir = file("AI Agent/ai-provider-anthropic")
include(":ai-agent:provider-gemini")
project(":ai-agent:provider-gemini").projectDir = file("AI Agent/ai-provider-gemini")
include(":ai-agent:provider-vertex")
project(":ai-agent:provider-vertex").projectDir = file("AI Agent/ai-provider-vertex")
include(":ai-agent:provider-vertex-adc")
project(":ai-agent:provider-vertex-adc").projectDir = file("AI Agent/ai-provider-vertex-adc")
include(":ai-agent:chat-model")
project(":ai-agent:chat-model").projectDir = file("AI Agent/ai-chat-model")
include(":ai-agent:chat-storage")
project(":ai-agent:chat-storage").projectDir = file("AI Agent/ai-chat-storage")
include(":ai-agent:chat-storage-android")
project(":ai-agent:chat-storage-android").projectDir = file("AI Agent/ai-chat-storage-android")
include(":ai-agent:chat-context")
project(":ai-agent:chat-context").projectDir = file("AI Agent/ai-chat-context")
include(":ai-agent:chat-runtime")
project(":ai-agent:chat-runtime").projectDir = file("AI Agent/ai-chat-runtime")
include(":ai-agent:chat-provider-openai")
project(":ai-agent:chat-provider-openai").projectDir = file("AI Agent/ai-chat-provider-openai")
include(":ai-agent:chat-provider-anthropic")
project(":ai-agent:chat-provider-anthropic").projectDir = file("AI Agent/ai-chat-provider-anthropic")
include(":ai-agent:chat-provider-gemini")
project(":ai-agent:chat-provider-gemini").projectDir = file("AI Agent/ai-chat-provider-gemini")
include(":ai-agent:chat-provider-vertex")
project(":ai-agent:chat-provider-vertex").projectDir = file("AI Agent/ai-chat-provider-vertex")

// keep this sorted alphabetically
include(
    ":gradle-tooling",
    ":gradle-tooling:gradle-build",
    ":gradle-tooling:gradle-cache",
    ":gradle-tooling:gradle-compatibility",
    ":gradle-tooling:gradle-core",
    ":gradle-tooling:gradle-declarative",
    ":gradle-tooling:gradle-dependency",
    ":gradle-tooling:gradle-diagnostics",
    ":gradle-tooling:gradle-dsl",
    ":gradle-tooling:gradle-extension",
    ":gradle-tooling:gradle-groovy",
    ":gradle-tooling:gradle-kotlin",
    ":gradle-tooling:gradle-model",
    ":gradle-tooling:gradle-plugin",
    ":gradle-tooling:gradle-script",
    ":gradle-tooling:gradle-task",
    ":gradle-tooling:gradle-tooling-api",
    ":gradle-tooling:tooling-adapter",
    ":gradle-tooling:tooling-api",
    ":gradle-tooling:tooling-event",
    ":gradle-tooling:tooling-model",
    ":gradle-tooling:tooling-runtime",
    ":gradle-tooling:tooling-ui",
    ":decompile:api",
    ":decompile:engine-cfr",
    ":decompile:engine-fernflower",
    ":decompile:engine-jadx",
    ":decompile:engine-vineflower",
    ":annotation:annotations",
    ":annotation:processors",
    ":annotation:processors-ksp",
    ":core:actions",
    ":core:actions:core",
    ":core:actions:compose",
    ":core:app",
    ":core:app:baselineprofile",
    ":core:common",
    ":core:rootfs-catalog",
    ":core:indexing-api",
    ":core:indexing-core",
    ":core:projects",
    ":core:resources",
    ":core:shortcuts:android",
    ":core:shortcuts:compose",
    ":core:shortcuts:core",
    ":core:shortcuts:desktop",
    ":core:git",
    ":core:layout-editor",
    
    ":core:chatai:ai",
    ":core:chatai:app",
    ":core:chatai:common",
    ":core:chatai:document",
    ":core:chatai:highlight",
    ":core:chatai:search",
    ":core:chatai:speech",
    ":core:chatai:web",
    ":core:chatai:workspace",
    ":core:chatai:material3",
    
    ":editor-core:document-engine",
    ":editor-core:document-io",
    ":editor-core:document-paging",
    ":editor-core:editor-api",
    ":editor-core:editor-app",
    ":editor-core:editor-core",
    ":editor-core:editor-language",
    ":editor-core:editor-lsp",
    ":editor-core:editor-lsp-android",
    ":editor-core:editor-presentation",
    ":editor-core:editor-runtime",
    ":editor-core:editor-tools",
    ":editor-core:sora-editor",

    ":editor:api",
    ":editor:impl",
    ":editor:lexers",
    ":editor:ide-language",
    
    ":event:eventbus",
    ":event:eventbus-android",
    ":event:eventbus-events",
    ":flow-event:flow-event-core",
    ":flow-event:flow-event-contracts",
    ":flow-event:flow-event-android",
    ":flow-event:flow-event-benchmark",
    ":flow-event:flow-event-editor",
    ":flow-event:flow-event-runtime",

    ":java:javac-services",
    ":logging:idestats",
    ":logging:logger",
    ":logging:logsender",
    ":logging:logger-bundle",
    ":terminal:am",
    ":terminal:application",
    ":terminal:components",
    ":terminal:emulator",
    ":terminal:shared",
    ":terminal:view",
    ":terminal:shell",
    ":terminal:proot",
    ":terminal:runtime",
    ":testing:androidTest",
    ":testing:benchmarks",
    ":testing:commonTest",
    ":testing:gradleToolingTest",
    ":testing:unitTest",
    
    ":tooling:api",
    ":tooling:builder-model-impl",
    ":tooling:events",
    ":tooling:impl",
    ":tooling:model",
    ":tooling:plugin",
    ":tooling:plugin-config",

    ":utilities:build-info",
    ":utilities:flashbar",
    ":utilities:framework-stubs",
    ":utilities:lookup",
    ":utilities:preferences",
    ":utilities:shared",
    ":utilities:templates-api",
    ":utilities:templates-impl",
    ":utilities:FileTree",
    // ":utilities:uidesigner",  //已经完全归档
    // ":utilities:xml-inflater", //归档
    ":xml:aaptcompiler",
    ":xml:resources-api",
    ":xml:utils",
    ":xml:vectormaster",
    ":modules:colorpicker",
    ":modules:compose-preview",
    ":modules:deviceCompat",
  //  ":modules:image-preview",
    ":modules:kotlinc",
    ":modules:mt-data-files-provider",
    ":modules:soraOnigurumaNative",
    ":modules:thinkmap-treeview",
    ":modules:zero-symbol-input-v2-compose",
    ":modules:zero-mcp-server",
    ":modules:zero-regular-preview",
    ":modules:universal-preview",
    ":modules:web-preview",
    ":modules:zero-onboarding-guide",


)


object FDroidConfig {

  var hasRead: Boolean = false
    private set

  var isFDroidBuild: Boolean = false
    private set

  var fDroidVersionName: String? = null
    private set

  var fDroidVersionCode: Int? = null
    private set

  const val PROP_FDROID_BUILD = "ide.build.fdroid"
  const val PROP_FDROID_BUILD_VERSION = "ide.build.fdroid.version"
  const val PROP_FDROID_BUILD_VERCODE = "ide.build.fdroid.vercode"

  fun load(rootDir: File) {
    val propsFile = File(rootDir, "fdroid.properties")
    if (!propsFile.exists() || !propsFile.isFile) {
      hasRead = true
      isFDroidBuild = false
      return
    }

    val properties = propsFile.let { props ->
      java.util.Properties().also { it.load(props.reader()) }
    }

    hasRead = true
    isFDroidBuild = properties.getProperty(PROP_FDROID_BUILD, null).toBoolean()

    fDroidVersionName = properties.getProperty(PROP_FDROID_BUILD_VERSION, null)
    fDroidVersionCode = properties.getProperty(PROP_FDROID_BUILD_VERCODE, null)?.toInt()
  }
}

include(":ai-agent:mcp")
project(":ai-agent:mcp").projectDir = file("AI Agent/ai-agent-mcp")
