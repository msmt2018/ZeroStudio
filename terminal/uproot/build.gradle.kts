import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.OutputDirectory
import java.io.File
import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.library)
    id("com.zerostudio.idea.android-sdk")
}

abstract class UprootAndroidBinariesTask : DefaultTask() {
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty
}

val generatedUprootJniLibs = layout.buildDirectory.dir("generated/uproot/androidJniLibs")
val uprootAndroidApi = providers.gradleProperty("uproot.androidApi").orElse("21")
val uprootNdkVersion = providers.provider {
    extensions.getByType<LibraryExtension>().ndkVersion
}

extensions.configure<LibraryExtension> {
    namespace = "com.zerostudio.idea.terminal.uproot"


    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/libuproot.so"
        }
    }

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

fun File.sha256Hex(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().buffered().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
}

fun shellQuote(value: String): String =
    "'" + value.replace("'", "'\\''") + "'"

fun runUprootBuildCommand(
    command: List<String>,
    workingDirectory: File,
    environment: Map<String, String> = emptyMap(),
): String {
    val process = ProcessBuilder(command)
        .directory(workingDirectory)
        .redirectErrorStream(true)
        .apply { environment().putAll(environment) }
        .start()

    val output = process.inputStream.bufferedReader().use { it.readText() }
    val exitCode = process.waitFor()
    if (output.isNotBlank()) {
        logger.lifecycle(output.trimEnd())
    }
    check(exitCode == 0) {
        "uProot Android build command failed (exit=$exitCode): ${command.joinToString(" ")}"
    }
    return output
}

fun verifyNdkRevision(directory: File, expectedVersion: String): File {
    if (expectedVersion == "latest-installed") return directory.canonicalFile

    val sourceProperties = directory.resolve("source.properties")
    check(sourceProperties.isFile) {
        "NDK source.properties is missing: $sourceProperties"
    }
    val properties = Properties()
    sourceProperties.inputStream().use { input -> properties.load(input) }
    val actualVersion = properties.getProperty("Pkg.Revision")
    check(actualVersion == expectedVersion) {
        "uProot requires Android NDK $expectedVersion, but $directory is $actualVersion"
    }
    return directory.canonicalFile
}

fun resolveAndroidNdk(): File {
    val requestedVersion = uprootNdkVersion.get()
    val explicitNdkDirectories = sequenceOf(
        System.getenv("ANDROID_NDK_HOME"),
        System.getenv("ANDROID_NDK_ROOT"),
        System.getenv("NDK_HOME"),
    ).filterNotNull()
        .map(::File)
        .filter(File::isDirectory)
        .distinctBy { it.canonicalPath }

    val sdkDirectories = mutableListOf<File>()
    sequenceOf(
        System.getenv("ANDROID_SDK_ROOT"),
        System.getenv("ANDROID_HOME"),
    ).filterNotNull().map(::File).forEach(sdkDirectories::add)

    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.isFile) {
        val properties = Properties()
        localPropertiesFile.inputStream().use { input -> properties.load(input) }
        properties.getProperty("sdk.dir")
            ?.takeIf(String::isNotBlank)
            ?.let(::File)
            ?.let(sdkDirectories::add)
    }

    sdkDirectories += File(System.getProperty("user.home"), "Android/Sdk")
    System.getenv("LOCALAPPDATA")
        ?.takeIf(String::isNotBlank)
        ?.let { sdkDirectories += File(it, "Android/Sdk") }

    val installedSdkNdkDirectories = sdkDirectories
        .distinctBy { it.absolutePath }
        .map { File(it, "ndk") }
        .filter(File::isDirectory)
        .flatMap { ndkDirectory ->
            ndkDirectory.listFiles()?.filter(File::isDirectory).orEmpty()
        }

    val candidates = (explicitNdkDirectories + installedSdkNdkDirectories)
        .distinctBy { it.canonicalPath }

    if (requestedVersion == "latest-installed") {
        return (explicitNdkDirectories + installedSdkNdkDirectories.sortedByDescending(File::getName))
            .firstOrNull()
            ?.canonicalFile
            ?: throw GradleException(
                "Android NDK was not found. Install an NDK from Android SDK Manager, " +
                    "or set ANDROID_NDK_HOME/ANDROID_NDK_ROOT.",
            )
    }

    val matchingNdk = candidates.firstOrNull { directory ->
        val sourceProperties = directory.resolve("source.properties")
        if (!sourceProperties.isFile) return@firstOrNull false
        runCatching {
            val properties = Properties()
            sourceProperties.inputStream().use { input -> properties.load(input) }
            properties.getProperty("Pkg.Revision") == requestedVersion
        }.getOrDefault(false)
    }

    return matchingNdk?.let { verifyNdkRevision(it, requestedVersion) }
        ?: throw GradleException(
            "Android NDK $requestedVersion was not found. Checked: " +
                candidates.joinToString { directory ->
                    val sourceProperties = directory.resolve("source.properties")
                    val actualVersion = if (sourceProperties.isFile) {
                        runCatching {
                            val properties = Properties()
                            sourceProperties.inputStream().use { input -> properties.load(input) }
                            properties.getProperty("Pkg.Revision").orEmpty()
                        }.getOrDefault("unknown")
                    } else {
                        "missing source.properties"
                    }
                    "${directory.absolutePath} ($actualVersion)"
                }.ifBlank { "<no installed NDK directories>" } +
                ". Install NDK $requestedVersion or set -Puproot.ndkVersion=<installed revision>.",
        )
}

fun resolveHostTag(): String {
    val osName = System.getProperty("os.name").lowercase()
    return when {
        osName.contains("win") -> "windows-x86_64"
        osName.contains("mac") || osName.contains("darwin") -> "darwin-x86_64"
        osName.contains("linux") -> "linux-x86_64"
        else -> throw GradleException("Unsupported uProot NDK build host: $osName")
    }
}

val buildUprootAndroidBinaries = tasks.register<UprootAndroidBinariesTask>("buildUprootAndroidBinaries") {
    group = "build"
    description = "Builds uProot static ELF executables for Android ABIs using the installed NDK and the upstream Makefile."

    inputs.files(fileTree("src/main/cpp") {
        exclude(
            "uproot", "prebuilt/**", "**/*.o", "**/*.d", "**/*.a",
            "gpu/uproot-gpud", "gpu/*.so", "gpu/*.so.*", "gpu/tests/test_tahap1_transport",
        )
    }).withPropertyName("uprootSourceAndMakefiles")
        .withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE)
    inputs.file(providers.provider { resolveAndroidNdk().resolve("source.properties") })
    inputs.property("androidApi", uprootAndroidApi)
    inputs.property("ndkVersion", uprootNdkVersion)
    inputs.property("gpuCrossCompiler", "ziglang-0.13.0")
    outputDirectory.set(generatedUprootJniLibs)

    doLast {
        val apiLevel = uprootAndroidApi.get().toIntOrNull()
            ?: throw GradleException("uproot.androidApi must be a positive Android API level")
        check(apiLevel >= 21) {
            "uProot Android targets require API 21 or newer; received API $apiLevel"
        }

        val ndk = resolveAndroidNdk()
        val hostTag = resolveHostTag()
        val toolchainBin = ndk.resolve("toolchains/llvm/prebuilt/$hostTag/bin")
        val clang = toolchainBin.resolve(if (hostTag.startsWith("windows")) "clang.exe" else "clang")
        val clangxx = toolchainBin.resolve(if (hostTag.startsWith("windows")) "clang++.exe" else "clang++")
        val llvmReadelf = toolchainBin.resolve(if (hostTag.startsWith("windows")) "llvm-readelf.exe" else "llvm-readelf")
        check(clang.isFile && clangxx.isFile && llvmReadelf.isFile) {
            "Incomplete NDK LLVM toolchain at $toolchainBin"
        }

        val sourceRoot = layout.projectDirectory.dir("src/main/cpp").asFile
        check(sourceRoot.resolve("Makefile").isFile && sourceRoot.resolve("src/Makefile").isFile) {
            "The upstream uProot Makefile build entrypoints are missing from $sourceRoot"
        }

        val makeCandidates = if (hostTag.startsWith("windows")) {
            listOf("make", "mingw32-make")
        } else {
            listOf("make")
        }
        val makeCommand = makeCandidates.firstOrNull { candidate ->
            runCatching {
                ProcessBuilder(candidate, "--version")
                    .redirectErrorStream(true)
                    .start()
                    .waitFor() == 0
            }.getOrDefault(false)
        } ?: throw GradleException(
            "GNU Make is required to build uProot from its upstream Makefile. " +
                "Install make and ensure it is available on PATH."
        )

        data class AndroidTarget(
            val upstreamArch: String,
            val abi: String,
            val triple: String,
            val expectedMachine: String,
            val glibcTriple: String,
            val muslTriple: String,
        )

        val targets = listOf(
            AndroidTarget(
                "aarch64", "arm64-v8a", "aarch64-linux-android", "AArch64",
                "aarch64-linux-gnu", "aarch64-linux-musl",
            ),
            AndroidTarget(
                "armv7l", "armeabi-v7a", "armv7a-linux-androideabi", "ARM",
                "arm-linux-gnueabihf", "arm-linux-musleabihf",
            ),
            AndroidTarget(
                "x86_64", "x86_64", "x86_64-linux-android", "Advanced Micro Devices X86-64",
                "x86_64-linux-gnu", "x86_64-linux-musl",
            ),
        )

        val outputRoot = outputDirectory.get().asFile
        if (outputRoot.exists()) {
            check(outputRoot.deleteRecursively()) {
                "Unable to clear stale generated uProot ABI outputs: $outputRoot"
            }
        }
        check(outputRoot.mkdirs()) {
            "Unable to create generated JNI library directory: $outputRoot"
        }

        val wrapperDirectory = temporaryDir.resolve("ndk-clang-wrappers")
        check(wrapperDirectory.exists() || wrapperDirectory.mkdirs()) {
            "Unable to create NDK wrapper directory: $wrapperDirectory"
        }
        val ndkSysrootInclude = ndk.resolve("toolchains/llvm/prebuilt/$hostTag/sysroot/usr/include")
        val ndkVulkanHeaders = ndkSysrootInclude.resolve("vulkan")
        val ndkVulkanVideoHeaders = ndkSysrootInclude.resolve("vk_video")
        check(ndkVulkanHeaders.isDirectory) {
            "The NDK Vulkan headers are missing: $ndkVulkanHeaders"
        }
        check(ndkVulkanVideoHeaders.isDirectory) {
            "The NDK Vulkan video headers are missing: $ndkVulkanVideoHeaders"
        }
        val zigVulkanIncludeRoot = wrapperDirectory.resolve("zig-vulkan-headers")
        check(zigVulkanIncludeRoot.exists() || zigVulkanIncludeRoot.mkdirs()) {
            "Unable to create Zig Vulkan include directory: $zigVulkanIncludeRoot"
        }
        val copiedVulkanHeaders = zigVulkanIncludeRoot.resolve("vulkan")
        val copiedVulkanVideoHeaders = zigVulkanIncludeRoot.resolve("vk_video")
        if (copiedVulkanHeaders.exists()) {
            check(copiedVulkanHeaders.deleteRecursively()) {
                "Unable to clear generated Vulkan header directory: $copiedVulkanHeaders"
            }
        }
        if (copiedVulkanVideoHeaders.exists()) {
            check(copiedVulkanVideoHeaders.deleteRecursively()) {
                "Unable to clear generated Vulkan video header directory: $copiedVulkanVideoHeaders"
            }
        }
        ndkVulkanHeaders.copyRecursively(copiedVulkanHeaders, overwrite = true)
        ndkVulkanVideoHeaders.copyRecursively(copiedVulkanVideoHeaders, overwrite = true)
        check(
            copiedVulkanHeaders.isDirectory &&
                copiedVulkanVideoHeaders.resolve("vulkan_video_codec_h264std.h").isFile
        ) {
            "Unable to stage complete NDK Vulkan and Vulkan video headers for Zig guest cross-compilation"
        }

        targets.forEach { target ->
            val androidTriple = "${target.triple}$apiLevel"
            val clangWrapperName = if (hostTag.startsWith("windows")) "clang.cmd" else "clang"
            val clangxxWrapperName = if (hostTag.startsWith("windows")) "clang++.cmd" else "clang++"
            val clangWrapper = wrapperDirectory.resolve(clangWrapperName)
            val clangxxWrapper = wrapperDirectory.resolve(clangxxWrapperName)

            if (hostTag.startsWith("windows")) {
                clangWrapper.writeText(
                    "@echo off\r\n\"${clang.absolutePath}\" %* --target=$androidTriple\r\n"
                )
                clangxxWrapper.writeText(
                    "@echo off\r\n\"${clangxx.absolutePath}\" %* --target=$androidTriple\r\n"
                )
            } else {
                clangWrapper.writeText(
                    "#!/bin/sh\nexec ${shellQuote(clang.absolutePath)} \"\$@\" --target=$androidTriple\n"
                )
                clangxxWrapper.writeText(
                    "#!/bin/sh\nexec ${shellQuote(clangxx.absolutePath)} \"\$@\" --target=$androidTriple\n"
                )
                check(clangWrapper.setExecutable(true, false) && clangxxWrapper.setExecutable(true, false)) {
                    "Unable to mark NDK compiler wrappers executable"
                }
            }

            val inheritedPath = System.getenv("PATH").orEmpty()
            val buildEnvironment = mapOf(
                "PATH" to listOf(wrapperDirectory.absolutePath, toolchainBin.absolutePath, inheritedPath)
                    .filter(String::isNotBlank)
                    .joinToString(File.pathSeparator),
            )

            logger.lifecycle("Building uProot for ${target.abi} using NDK target $androidTriple")
            runUprootBuildCommand(listOf(makeCommand, "clean"), sourceRoot, buildEnvironment)
            runUprootBuildCommand(
                listOf(
                    makeCommand,
                    "ARCH=${target.upstreamArch}",
                    "CC=${clangWrapperName.removeSuffix(".cmd")}",
                    "LD=lld",
                ),
                sourceRoot,
                buildEnvironment,
            )

            val builtExecutable = sourceRoot.resolve("uproot")
            check(builtExecutable.isFile && builtExecutable.length() > 0L) {
                "The upstream Makefile did not produce the expected executable: $builtExecutable"
            }

            val header = runUprootBuildCommand(
                listOf(llvmReadelf.absolutePath, "-h", builtExecutable.absolutePath),
                sourceRoot,
            )
            check(header.contains("Type:") && header.contains("EXEC")) {
                "uProot ${target.abi} must be a static ET_EXEC binary, not a shared object or PIE: $header"
            }
            check(header.contains("Machine:") && header.contains(target.expectedMachine)) {
                "uProot ${target.abi} has the wrong ELF machine. Expected ${target.expectedMachine}: $header"
            }

            val programHeaders = runUprootBuildCommand(
                listOf(llvmReadelf.absolutePath, "-l", builtExecutable.absolutePath),
                sourceRoot,
            )
            check(!programHeaders.contains("INTERP")) {
                "uProot ${target.abi} unexpectedly contains PT_INTERP and is not a freestanding static executable"
            }

            val dynamicInfo = runUprootBuildCommand(
                listOf(llvmReadelf.absolutePath, "-d", builtExecutable.absolutePath),
                sourceRoot,
            )
            check(!dynamicInfo.contains("(NEEDED)")) {
                "uProot ${target.abi} unexpectedly depends on dynamic shared libraries"
            }

            val abiDirectory = outputRoot.resolve(target.abi)
            check(abiDirectory.exists() || abiDirectory.mkdirs()) {
                "Unable to create ABI output directory: $abiDirectory"
            }

            val packagedExecutable = abiDirectory.resolve("libuproot.so")
            builtExecutable.copyTo(packagedExecutable, overwrite = true)
            check(packagedExecutable.setExecutable(true, false)) {
                "Unable to mark packaged uProot executable for ${target.abi}"
            }

            logger.lifecycle(
                "Built ${packagedExecutable.relativeTo(outputRoot)} " +
                    "(${packagedExecutable.length()} bytes, SHA-256 ${packagedExecutable.sha256Hex()})"
            )

            val gpuDirectory = sourceRoot.resolve("gpu")
            check(gpuDirectory.resolve("Makefile").isFile) {
                "The upstream uProot GPU Makefile is missing: $gpuDirectory"
            }
            val zigPythonPath = sequenceOf(
                System.getenv("ZEROSTUDIO_ZIG_PYTHONPATH"),
                System.getenv("PYTHONPATH"),
                System.getenv("RUNNER_TEMP")?.let { File(it, "ziglang-python").absolutePath },
            ).filterNotNull().firstOrNull { candidate ->
                candidate.split(File.pathSeparator).any { path -> path.isNotBlank() && File(path).isDirectory }
            }
            val zigPythonEnvironment = zigPythonPath?.let { mapOf("PYTHONPATH" to it) } ?: emptyMap()
            val pythonCommand = if (hostTag.startsWith("windows")) "python" else "python3"
            val zigVersion = runUprootBuildCommand(
                listOf(pythonCommand, "-m", "ziglang", "version"),
                sourceRoot,
                zigPythonEnvironment,
            ).trim()
            check(zigVersion == "0.13.0") {
                "uProot GPU cross-compilation requires Zig 0.13.0; found $zigVersion"
            }

            val zigWrapperExtension = if (hostTag.startsWith("windows")) ".cmd" else ".sh"
            fun createZigWrapper(name: String, targetTriple: String): File {
                val wrapper = wrapperDirectory.resolve(name + zigWrapperExtension)
                if (hostTag.startsWith("windows")) {
                    wrapper.writeText(
                        "@echo off\r\n" +
                            "${pythonCommand} -m ziglang cc -target=${targetTriple} -I${zigVulkanIncludeRoot.absolutePath} %*\r\n"
                    )
                } else {
                    wrapper.writeText(
                        "#!/bin/sh\nexec ${shellQuote(pythonCommand)} -m ziglang cc " +
                            "-target ${targetTriple} -I${shellQuote(zigVulkanIncludeRoot.absolutePath)} \"$@\"\n"
                    )
                    check(wrapper.setExecutable(true, false)) {
                        "Unable to mark Zig cross-compiler wrapper executable: $wrapper"
                    }
                }
                return wrapper.canonicalFile
            }

            val guestCompiler = createZigWrapper("guest-${target.abi}", target.glibcTriple)
            val muslCompiler = createZigWrapper("musl-${target.abi}", target.muslTriple)
            val gpuEnvironment = mapOf(
                // uproot-gpud is packaged for the target Android ABI and must use the NDK compiler.
                "HOST_CC" to clangWrapper.canonicalPath,
                "TEST_CC" to "cc",
                "BIONIC_CC" to clangWrapper.canonicalPath,
                "GUEST_CC" to guestCompiler.path,
                "MUSL_CC" to muslCompiler.path,
            ) + zigPythonEnvironment
            runUprootBuildCommand(
                listOf(makeCommand, "-C", gpuDirectory.absolutePath, "clean"),
                sourceRoot,
                gpuEnvironment,
            )
            runUprootBuildCommand(
                listOf(
                    makeCommand, "-C", gpuDirectory.absolutePath,
                    "HOST_CC=${clangWrapper.canonicalPath}",
                    "TEST_CC=cc",
                    "BIONIC_CC=${clangWrapper.canonicalPath}",
                    "GUEST_CC=${guestCompiler.path}",
                    "MUSL_CC=${muslCompiler.path}",
                    "host", "guest", "vk", "mc", "vaapi",
                    "guest-musl", "vk-musl", "mc-musl", "vaapi-musl",
                    "bionic",
                ),
                sourceRoot,
                gpuEnvironment,
            )

            val gpuArtifacts = listOf(
                "uproot-gpud" to "libuproot-gpud.so",
                "libEGL_uproot.so.0" to "libEGL_uproot.so",
                "libEGL_uproot_musl.so.0" to "libEGL_uproot_musl.so",
                "libEGL_uproot_bionic.so.0" to "libEGL_uproot_bionic.so",
                "libvulkan_uproot.so" to "libvulkan_uproot.so",
                "libvulkan_uproot_musl.so" to "libvulkan_uproot_musl.so",
                "libvulkan_uproot_bionic.so" to "libvulkan_uproot_bionic.so",
                "libuproot_mediacodec.so" to "libuproot_mediacodec.so",
                "libuproot_mediacodec_musl.so" to "libuproot_mediacodec_musl.so",
                "libuproot_mediacodec_bionic.so" to "libuproot_mediacodec_bionic.so",
                "uproot_drv_video.so" to "uproot_drv_video.so",
                "uproot_drv_video_musl.so" to "uproot_drv_video_musl.so",
                "uproot_drv_video_bionic.so" to "uproot_drv_video_bionic.so",
            )
            gpuArtifacts.forEach { (sourceName, outputName) ->
                val sourceArtifact = gpuDirectory.resolve(sourceName)
                check(sourceArtifact.isFile && sourceArtifact.length() > 0L) {
                    "The upstream GPU Makefile did not produce required artifact: $sourceArtifact"
                }
                val packagedArtifact = abiDirectory.resolve(outputName)
                sourceArtifact.copyTo(packagedArtifact, overwrite = true)
                check(packagedArtifact.setReadable(true, false)) {
                    "Unable to mark packaged uProot GPU artifact readable: $packagedArtifact"
                }
                if (sourceName == "uproot-gpud") {
                    check(packagedArtifact.setExecutable(true, false)) {
                        "Unable to mark uproot-gpud sidecar executable for ${target.abi}"
                    }
                }
                val artifactHeader = runUprootBuildCommand(
                    listOf(llvmReadelf.absolutePath, "-h", packagedArtifact.absolutePath),
                    sourceRoot,
                )
                check(artifactHeader.contains("Type:") && artifactHeader.contains("DYN")) {
                    "uProot GPU artifact must be an ELF ET_DYN image: $packagedArtifact"
                }
                check(artifactHeader.contains(target.expectedMachine)) {
                    "uProot GPU artifact has the wrong ELF machine for ${target.abi}: $artifactHeader"
                }
                logger.lifecycle(
                    "Packaged ${target.abi}/$outputName " +
                        "(${packagedArtifact.length()} bytes, SHA-256 ${packagedArtifact.sha256Hex()})"
                )
            }
        }
    }
}

extensions.configure<LibraryAndroidComponentsExtension> {
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(buildUprootAndroidBinaries) { task ->
            task.outputDirectory
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn(buildUprootAndroidBinaries)
}
