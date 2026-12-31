@file:Suppress("UnstableApiUsage")

import com.zerostudio.idea.build.config.BuildConfig
import com.zerostudio.idea.plugins.AndroidIDEAssetsPlugin
import java.io.FileInputStream
import java.util.Properties
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

plugins {
  id("com.zerostudio.idea.core-app")
  id("com.android.application")
  alias(libs.plugins.baselineprofile)
  id("kotlin-android")
  id("kotlin-kapt")
  id("kotlin-parcelize")
  id("androidx.navigation.safeargs.kotlin")
  alias(libs.plugins.google.services)
  alias(libs.plugins.firebase.crashlytics)
  id("org.jetbrains.kotlin.plugin.compose")
  alias(libs.plugins.hilt)
  alias(libs.plugins.org.jetbrains.kotlin.plugin.serialization)
}

abstract class StagePuppyGitAppSources : DefaultTask() {
  @get:InputDirectory
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val sourceDirectory: DirectoryProperty

  @get:OutputDirectory
  abstract val outputDirectory: DirectoryProperty

  @get:Inject
  abstract val fileSystemOperations: FileSystemOperations

  @TaskAction
  fun stageSources() {
    fileSystemOperations.sync {
      from(sourceDirectory)
      into(outputDirectory)
      include("com/zerostudio/idea/git/**")
      // Only Git24j's Java API and native libgit2 bridge are compiled by :core:git.
      // All PuppyGit Kotlin sources stay in the application module so their
      // references to app utilities, generated resources and UI remain local.
    }
  }
}

val useIntelliJFernflower = providers.gradleProperty("zero.decompile.fernflower").orNull == "true"

// Resource shrinking is enabled only in the dedicated audit invocation. Normal
// release builds keep their existing behavior until the shrunk artifact is validated.
val auditResourceShrinkingEnabled =
    providers.gradleProperty("zero.audit.enableResourceShrinking").orNull == "true"

val auditUnusedResourcesOnly =
    providers.gradleProperty("zero.audit.unusedResourcesOnly").orNull == "true"

apply { plugin(AndroidIDEAssetsPlugin::class.java) }

// PuppyGit keeps its Android-facing data, settings, utility and Compose UI
// sources alongside the Git engine. core:git intentionally compiles only the
// engine boundary to avoid a dependency cycle back to core:app. Stage the
// remaining PuppyGit sources here so they are compiled in the application
// module, where their app/UI dependencies and generated resources are available.
val stagePuppyGitAppSources by tasks.registering(StagePuppyGitAppSources::class) {
  sourceDirectory.set(rootProject.layout.projectDirectory.dir("core/git/src/main/java"))
  outputDirectory.set(layout.buildDirectory.dir("generated/source/puppygit-app/main"))
}

// Register task-generated sources through the AGP Variant API. AGP 9.5
// rejects Provider-backed directories added through android.sourceSets.
androidComponents.onVariants { variant ->
  variant.sources.java?.addGeneratedSourceDirectory(
      stagePuppyGitAppSources,
  ) { task ->
    task.outputDirectory
  }
}

buildscript {
  repositories {
    // Prefer a mirror to reduce Maven Central throttling during CI classpath resolution.
    maven("https://maven-central.storage-download.googleapis.com/maven2/")
    mavenCentral()
  }
  dependencies { classpath(libs.logging.logback.core) }
}

android {
  packaging {
    jniLibs {
      // uProot is an executable ELF stored under lib/<abi>; force extraction to nativeLibraryDir.
      useLegacyPackaging = true
      keepDebugSymbols += "**/libuproot.so"
    }
  }

  splits {
    abi {
      isEnable = true
      reset()
      include("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
      isUniversalApk = false
    }
  }

  namespace = BuildConfig.packageName

  // compileSdk and compileSdkMinor are supplied by the shared AndroidModuleConf.

  defaultConfig {
    applicationId = BuildConfig.packageName
    vectorDrawables.useSupportLibrary = true
  }

      androidResources {
        generateLocaleConfig = true
    }

  signingConfigs {
    create("all") {
      val localProperties = Properties()
      val localPropertiesFile = rootProject.file("signing.properties")
      enableV1Signing = true // 启用 V1 签名
      enableV2Signing = true // 启用 V2 签名 (推荐，Android 7.0+)
      enableV3Signing = true // 启用 V3 签名 (推荐，Android 9+)
      enableV4Signing = true
      if (localPropertiesFile.exists()) {
        localProperties.load(FileInputStream(localPropertiesFile))
        val storeFilePath = localProperties.getProperty("storeFile")
        val storePasswordValue = localProperties.getProperty("storePassword")
        val keyAliasValue = localProperties.getProperty("keyAlias")
        val keyPasswordValue = localProperties.getProperty("keyPassword")
        if (
            storeFilePath != null &&
                storePasswordValue != null &&
                keyAliasValue != null &&
                keyPasswordValue != null
        ) {
          storeFile = file(storeFilePath)
          storePassword = storePasswordValue
          keyAlias = keyAliasValue
          keyPassword = keyPasswordValue
        }
      }
    }
  }

  buildTypes {
    all { signingConfig = signingConfigs.getByName("all") }
    debug { isShrinkResources = false }
    release {
      isMinifyEnabled = auditResourceShrinkingEnabled
      isShrinkResources = auditResourceShrinkingEnabled
      if (auditResourceShrinkingEnabled) {
        proguardFiles(
            getDefaultProguardFile("proguard-android-optimize.txt"),
            "proguard-rules.pro",
        )
      }
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    isCoreLibraryDesugaringEnabled = true
  }
  buildFeatures { compose = true }
  packaging.resources.excludes +=
      listOf(
          "**/*.kotlin_builtins",
          "kotlin/kotlin.kotlin_builtins",
          "THIRD-PARTY",
          "META-INF/DEPENDENCIES",
          "META-INF/kotlin-stdlib.kotlin_module",
          "META-INF/NOTICE.md",
          "META-INF/plugin.xml",
          "META-INF/services/reactor.blockhound.integration.BlockHoundIntegration",
          "com/android/builder/model/version.properties",
          "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
          // gRPC/protobuf modules carry proto descriptors that are compile-time
          // inputs only. Exclude them from the APK to avoid duplicate Java
          // resource merge failures from overlapping proto artifacts.
          "**/*.proto",
      )
  packaging {
    jniLibs {
      // matrix-backtrace 与 zero-regular-preview 都携带 libc++_shared.so，合并时需去重
      pickFirsts += setOf("lib/*/libc++_shared.so")
    }
    resources {
      pickFirsts +=
          setOf(
              "messages/KotlinNJ2KServicesBundle.properties",
              "META-INF/io.netty.versions.properties",
              "META-INF/kotlinx_coroutines_core.version",
          )
    }
  }

  lint {
    // Analyze library resources in the context of the consuming application.
    checkDependencies = true
    if (auditUnusedResourcesOnly) {
      checkOnly += "UnusedResources"
    }
    abortOnError = false
    checkReleaseBuilds = false
    disable.addAll(arrayOf("VectorPath", "NestedWeights", "ContentDescription", "SmallSp"))
  }
}

kapt { arguments { arg("eventBusIndex", "${BuildConfig.packageName}.events.AppEventsIndex") } }

configurations.all {
  // resolutionStrategy {
  // force(libs.org.jetbrains.kotlin.jvm)
  // }

  exclude(group = "com.google.googlejavaformat", module = "google-java-format")
  exclude(group = "org.jetbrains.kotlin", module = "kotlin-android-extensions-runtime")
  exclude(group = "org.jetbrains.kotlin", module = "kotlin-compiler")
  // exclude(group = "org.jetbrains.kotlin", module = "kotlin-compiler-embeddable")
  exclude(group = "com.google.firebase", module = "protolite-well-known-types")
  exclude(group = "com.google.protobuf", module = "protobuf-java")
  exclude(group = "com.android.tools.build", module = "builder-model")
}

dependencies {
  baselineProfile(projects.core.app.baselineprofile)
  implementation(libs.androidx.profileinstaller)
  implementation(libs.androidx.work.ktx)
  implementation(projects.core.rootfsCatalog)
  implementation(projects.terminal.ui)
    // WindowCompat.enableEdgeToEdge(Window) is available from AndroidX Core 1.17.0.
    // Keep the resolved API floor high enough for ComposeBaseActivity and migrated View hosts.
    constraints {
        implementation("androidx.core:core-ktx:1.17.0")
        implementation("androidx.core:core:1.17.0")
    }


  // Annotation processors
  kapt(libs.common.glide.ap)
  kapt(libs.google.auto.service)
  kapt(projects.annotation.processors)

  implementation(projects.editorCore.soraEditor)
  // Legacy Android editor UI implementation remains the app-facing editor adapter.
  implementation(projects.editor.impl)
  implementation(libs.common.utilcode)
  implementation(libs.common.glide)
  implementation(libs.common.jsoup)
  // Staged PuppyGit Kotlin sources use OpenPGP API directly; core:git's implementation dependency is not exposed.
  implementation("com.github.open-keychain:openpgp-api:v11")
  // PuppyGit encoding detection is compiled from staged sources in :core:app.
  implementation(libs.github.juniversalchardet)
  // Runtime libraries used by the staged PuppyGit settings and hashing utilities.
  implementation(libs.common.bcrypt)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.common.kotlin.coroutines.android)
  implementation(libs.common.retrofit)
  implementation(libs.common.retrofit.gson)
  implementation(libs.common.charts)
  implementation(libs.common.hiddenApiBypass)
  implementation(libs.aapt2.common)
  implementation(libs.common.org.apache.commons.compress)
  implementation(libs.common.org.tukaani.tarxzip)
  implementation(libs.bundles.io.markwon) // io.noties.markwon (still used by DisclaimerFragment onboarding)
  // compose-markdown 内部使用 coil 2.x(与 core/app 自己的 coil 3.x 是分开的版本,
  // 只为 MarkdownImageSources 暴露的 coil.request.ImageRequest / Disposable 类型存在)
  implementation("io.coil-kt:coil:2.7.0")
  // MarkdownRender uses Coil 2.x animated GIF/ImageDecoder implementations.
  implementation("io.coil-kt:coil-gif:2.7.0")
  // PuppyGit's staged Compose image helpers still use Coil 2 Compose and SVG decoders.
  implementation("io.coil-kt:coil-compose:2.7.0")
  implementation("io.coil-kt:coil-svg:2.7.0")
  // PuppyGit's optional HTTP Git service sources are staged into this app source set.
  implementation("io.ktor:ktor-server-core:3.2.2")
  implementation("io.ktor:ktor-server-netty:3.2.2")
  implementation("io.ktor:ktor-serialization-kotlinx-json:3.2.2")
  implementation("io.ktor:ktor-server-content-negotiation:3.2.2")
  // 【图片预览】Coil 3.x —— 用于 SVG / 位图 / GIF 解码 (ImagePreviewFragment).
  // 跟上面 coil 2.x 互不干扰, 各自走自己的 ImageLoader.
  implementation(libs.io.coil.core)
  implementation(libs.io.coil.svg)
  implementation(libs.io.coil.gif)
  // 【图片预览】xml/vectormaster —— Android XML vector drawable 解析器,
  // 让我们从 raw .xml 文件 (在 drawable/ 或 res/ 之外) 也能渲染 vector.
  implementation(projects.xml.vectormaster)

  implementation(libs.google.auto.service.annotations)
  implementation(libs.google.gson)
  implementation(libs.google.guava)
  // Bytecode decompilers are app features, not shared core/common API dependencies.
  implementation(projects.decompile.api)
  // Vineflower and IntelliJ Fernflower share org.jetbrains.java.decompiler classes.
  // Select exactly one implementation at build time to avoid duplicate DEX classes.
  if (useIntelliJFernflower) {
    implementation(projects.decompile.engineFernflower)
  } else {
    implementation(projects.decompile.engineVineflower)
  }
  implementation(projects.decompile.engineJadx)
  implementation(projects.decompile.engineCfr)
  implementation(libs.google.baksmali)
  implementation(libs.google.smali)
  implementation(libs.google.smali.dexlib2)
  implementation(libs.google.smali.util)

  // AndroidX
  implementation(libs.androidx.splashscreen)
  implementation(libs.androidx.appcompat)
  implementation(libs.androidx.cardview)
  implementation(libs.androidx.annotation)
  implementation(libs.androidx.constraintlayout)
  implementation(libs.androidx.coordinatorlayout)
  implementation(libs.androidx.drawer)
  implementation(libs.androidx.grid)
  implementation(libs.androidx.nav.fragment)
  implementation(libs.androidx.nav.ui)
  implementation(libs.androidx.preference)
  implementation(libs.androidx.recyclerview)
  implementation(libs.androidx.transition)
  implementation(libs.androidx.vectors)
  implementation(libs.androidx.animated.vectors)
  implementation(libs.androidx.work)
  implementation(libs.androidx.work.ktx)
  implementation(libs.androidx.multidex)
  implementation(libs.google.material)
  implementation(libs.google.flexbox)
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.analytics)
  implementation(libs.firebase.crashlytics)
  implementation(libs.firebase.config)
  implementation(libs.androidx.compose.material.icons.extended)

  // UI/UX
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.bundles.compose) // androidx compose
  // Compose Navigation — 用于 GitHostScreen 的 NavHost (puppygit Screen 跳转栈)
  implementation(libs.androidx.navigation.compose)
  // Compose Foundation — HorizontalPager / rememberPagerState (GitHostScreen 标签页)
  implementation(libs.androidx.compose.foundation)
  // 磨砂玻璃 (Frosted glass) - 音频/视频预览 fragment 控件
  implementation(libs.haze)
  implementation(libs.haze.blur)
  implementation(libs.haze.blur.materials)

  // Media3 - 音频/视频预览 fragment 播放引擎
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.ui)
  implementation(libs.androidx.media3.session)
  implementation(libs.androidx.media3.datasource)
  implementation(libs.androidx.media3.extractor)
  // androidx.compose.runtime.livedata.observeAsState (used by MarkdownPreviewFragment)
  implementation(libs.androidx.compose.runtime.livedata)
  implementation(libs.androidx.core.ktx)

  implementation(libs.common.kotlin)

  // Dependencies in composite build
  implementation(libs.composite.javapoet)

  // java格式化
  implementation(libs.composite.googleJavaFormat) {
    exclude(group = "com.google.googlejavaformat", module = "google-java-format")
    exclude(group = "com.google.guava", module = "guava")
  }

  // Local projects here
  implementation(projects.core.actions)
  implementation(projects.core.common)
  implementation(project(":flow-event:flow-event-android"))
  implementation(project(":flow-event:flow-event-runtime"))
  implementation(projects.core.indexingApi)
  implementation(projects.core.indexingCore)
  implementation(projects.core.projects)
  implementation(project(":ai-agent:application"))
  implementation(project(":ai-agent:ui"))
  implementation(projects.core.resources)
  implementation(projects.modules.zeroMcpServer)
  implementation(projects.modules.zeroOnboardingGuide)
  implementation(projects.editor.lexers)
  implementation(projects.java.javacServices)
  implementation(projects.logging.idestats)
  implementation(projects.logging.logsender)
  implementation(projects.terminal.view)
  implementation(projects.terminal.runtime)
  implementation(projects.terminal.shared)
  implementation(projects.terminal.emulator)
  implementation(projects.terminal.shell)
  implementation(projects.xml.aaptcompiler)
  implementation(projects.xml.utils)
  implementation(projects.xml.vectormaster)
  implementation(projects.tooling.api)
 
  implementation(projects.tooling.pluginConfig)
  implementation(projects.utilities.buildInfo)
  implementation(projects.utilities.lookup)
  implementation(projects.utilities.flashbar)
  implementation(projects.utilities.preferences)
  implementation(projects.utilities.templatesApi)
  implementation(projects.utilities.templatesImpl)
  // implementation(projects.utilities.treeview)
  implementation(projects.utilities.fileTree)
  // implementation(projects.utilities.xmlInflater) //归档
  implementation(projects.event.eventbusAndroid)
  implementation(projects.event.eventbusEvents)
  implementation(projects.event.eventbus)
  implementation(projects.modules.mtDataFilesProvider)
  implementation(projects.modules.deviceCompat)
  implementation(projects.modules.zeroSymbolInputV2Compose)
  implementation(projects.core.git)
  implementation(projects.core.layoutEditor)
  implementation(projects.core.chatai.app)
  // QuickJS 原生库 —— IDEApplication.onCreate() 调用 QuickJSLoader.init() 加载 .so,
  // chatai 模块 (highlight/common/search) 虽然用 api(libs.quickjs) 声明,
  // 但 core/app 是通过 implementation(projects.core.chatai.app) 引入它们的,
  // implementation 不传递 api 依赖, 所以 core/app 自己也要声明一条。
  implementation(libs.quickjs)
  implementation(projects.modules.zeroRegularPreview)
  implementation(projects.modules.composePreview)
  implementation(projects.modules.colorpicker)
  implementation(projects.modules.universalPreview)
  implementation(projects.modules.webPreview)


  // libsu: Root 通道探测/执行用, 跟 debugger/android-adb-shell 参考工程一致。
  // - Shell.getShell().isRoot 检测 root 可用性
  // - Shell.cmd(...).exec() / .submit() 执行 root 命令
  // - Shell.Builder.setCommands() 支持自定义 su 路径 (DebugConnectionPreferences.rootSuBin)
  implementation(libs.libsu.core)

  // ADB 连接管理模块 (复刻自 debugger/android-adb-shell 参考工程)
  // - adblib: Cameron Gutman 的 ADB 协议 Java 实现 (OTG/USB ADB 用)
  // - libadb: Muntashirakon 的 ADB 库 (WiFi/TLS ADB 用, 含 mDNS + SPAKE2 配对)
  // - fastbootlib: Fastboot 协议 Kotlin 实现
  // - connection: 完整复刻 app/shell+core 源码, 提供 AdbConnectionManager/Repositories
  //   /ViewModels/Services 等真正实现 (Clean Architecture + Hilt + Room)

  // JmDNS —— WiFi ADB mDNS 服务发现 (_adb-tls-connect._tcp / _adb-tls-pairing._tcp)
  implementation(libs.jmdns)

  // Hilt 依赖注入 (设备连接管理 connection 模块需要 @HiltAndroidApp + @HiltViewModel)
  // 使用 kapt 而非 ksp 处理 Hilt 注解, 规避 Dagger #3965 类加载器冲突
  // (Hilt 插件与 KSP 插件在不同作用域声明导致 classloader 不一致)
  implementation(libs.hilt.android)
  add("kapt", libs.hilt.android.compiler)
  implementation(libs.hilt.navigation.compose)
  implementation(libs.hilt.work)
  add("kapt", libs.hilt.compiler)

  // Room (connection 模块的 WifiAdbDeviceDao/BookmarkDao 在 app 进程内运行)
  // 使用 kapt 而非 ksp, 因为本模块未应用 KSP 插件 (规避 Hilt + KSP classloader 冲突)
  implementation(libs.androidx.room.ktx)
  add("kapt", libs.androidx.room.compiler)

  // QR 码生成 (WiFi ADB Pairing 二维码 UI)
  implementation(libs.nayuki.qrcode)
  // 形状指示器组件
  // 加密 SharedPreferences (ADB 配对凭据)
  implementation(libs.androidx.security.crypto)
  // Ktor CIO client
  implementation(libs.io.ktor.client.cio)

  coreLibraryDesugaring(libs.androidx.libDesugaring) // 脱糖
  testImplementation("org.conscrypt:conscrypt-openjdk:2.5.2")
  testImplementation(projects.testing.unitTest)
  androidTestImplementation(projects.testing.androidTest)
  debugImplementation(libs.common.leakcanary)
  implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))
}
