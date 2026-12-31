package com.zerostudio.idea.terminal.runtime.backend.uproot

import com.zerostudio.idea.terminal.runtime.backend.api.AndroidHostMounts
import com.zerostudio.idea.terminal.runtime.backend.api.BackendLaunchPlan
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsExecutionBackend
import com.zerostudio.idea.terminal.runtime.backend.api.RuntimeGuestEnvironmentMount
import com.zerostudio.idea.terminal.runtime.backend.api.RuntimeGuestEnvironmentMounts
import com.zerostudio.idea.terminal.runtime.backend.api.RuntimeGuestMountArguments
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendCapabilities
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.api.validateBase
import java.io.File
import java.io.RandomAccessFile

/**
 * Starts the freestanding uProot ELF directly. The libuproot.so filename is an
 * AGP ABI-extraction convention; this executable is never passed to System.loadLibrary().
 */
class UprootBackend(
    private val hostMounts: (File) -> List<RuntimeGuestEnvironmentMount> = { files ->
        AndroidHostMounts.prepare(files) + RuntimeGuestEnvironmentMounts.prepare(files)
    },
) : RootfsExecutionBackend {
    override val id = TerminalBackendId.UPROOT
    override val capabilities = TerminalBackendCapabilities(
        requiresRoot = false,
        supportsInteractiveSessions = true,
        supportsRootfsMounts = true,
    )

    override fun createLaunchPlan(request: RootfsBackendLaunchRequest): BackendLaunchPlan {
        request.validateBase()
        val native = request.nativeLibraryDirectory.canonicalFile
        val files = request.appFilesDirectory.canonicalFile
        val hostWorkingDirectory = request.workingDirectory.canonicalFile
        val rootfs = request.rootfsDirectory.canonicalFile
        val executable = File(native, "libuproot.so").canonicalFile
        if (executable.parentFile != native) {
            throw TerminalBackendException.RuntimeUnavailable("uProot executable resolves outside nativeLibraryDir")
        }
        if (!native.isDirectory || !executable.isFile || !executable.canRead() || !executable.canExecute()) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Bundled uProot static executable is missing or not executable: " + executable,
            )
        }
        verifyElfArchitecture(executable, request.architecture)
        val workdir = validateGuestWorkingDirectory(rootfs, request.guestWorkingDirectory)
        val validatedOptions = UprootArguments.validate(request.arguments, rootfs, workdir)
        val options = resolveGpuHostOptionPaths(validatedOptions, hostWorkingDirectory)
        val tempRoot = File(files, "runtime/tmp/uproot").canonicalFile
        val temp = File(tempRoot, request.sessionId).canonicalFile
        if (temp.parentFile != tempRoot) {
            throw TerminalBackendException.InvalidArguments("uProot session id escapes its private temp directory")
        }
        if (temp.exists() && !temp.deleteRecursively()) {
            throw TerminalBackendException.RuntimeUnavailable("Unable to reset uProot temp directory: " + temp)
        }
        if (!temp.mkdirs() && !temp.isDirectory) {
            throw TerminalBackendException.RuntimeUnavailable("Unable to create uProot temp directory: " + temp)
        }

        try {
            val args = ArrayList<String>(64)
            args += listOf("--rootfs", rootfs.path, "--workdir", workdir)
            args += "--kill-on-exit"
            val identityOverridden = options.any {
                it == "-0" || it == "--root-id" || it == "-i" ||
                    it.startsWith("-i") || it == "--change-id" || it.startsWith("--change-id=")
            }
            val rootIdentity = request.environment.firstOrNull { it.startsWith("TERMIX_ROOTFS_ROOT=") }
                ?.substringAfter('=')
            if (!identityOverridden && rootIdentity != "0") args += "--root-id"

            validateGpuRequest(options, native, rootfs, hostWorkingDirectory)
            val skippedMounts = ArrayList<RuntimeGuestMountArguments.SkippedMount>()
            val seenDestinations = HashSet<String>()
            val bionicGuest = isBionicRootfs(rootfs)
            val mountDefinitions = hostMounts(request.appFilesDirectory)
                .filterNot { bionicGuest && it.guestPath in ANDROID_SYSTEM_MOUNTS }
                .toMutableList()
            mountDefinitions += gpuGuestMounts(options, native, rootfs, request.architecture)
            mountDefinitions.forEach { mount ->
                if (mount.guestPath in INTERNAL_MOUNTS) return@forEach
                appendMount(rootfs, args, mount, seenDestinations, skippedMounts)
            }

            val bindCount = args.count { it == "--bind" } +
                UprootArguments.countOptions(options, setOf("--bind", "--mount"))
            if (bindCount > MAX_BIND_MOUNTS) {
                throw TerminalBackendException.InvalidArguments(
                    "uProot supports at most " + MAX_BIND_MOUNTS + " bind mounts per session",
                )
            }
            val runtimeEnvironmentCount = request.environment.count {
                !it.startsWith("TERMIX_ROOTFS_ROOT=") && !it.startsWith("UPROOT_GPU_")
            }
            val environmentCount = runtimeEnvironmentCount +
                UprootArguments.countOptions(options, setOf("--env"))
            if (environmentCount > MAX_EXTRA_ENVIRONMENT) {
                throw TerminalBackendException.InvalidArguments(
                    "uProot supports at most " + MAX_EXTRA_ENVIRONMENT + " extra environment entries",
                )
            }
            val lowerCount = UprootArguments.countOptions(options, setOf("--lower"))
            if (lowerCount > MAX_LOWER_DIRECTORIES) {
                throw TerminalBackendException.InvalidArguments(
                    "uProot supports at most " + MAX_LOWER_DIRECTORIES + " lower directories",
                )
            }

            request.environment
                .filterNot { it.startsWith("TERMIX_ROOTFS_ROOT=") || it.startsWith("UPROOT_GPU_") }
                .forEach { args += listOf("--env", it) }

            args += options
            args += "--"
            if (request.guestCommand.isNotEmpty()) {
                args += request.guestCommand
            } else {
                val shell = request.environment.firstOrNull { it.startsWith("SHELL=") }
                    ?.substringAfter('=')
                    ?.takeIf { it.startsWith("/") && isGuestExecutable(rootfs, it) }
                    ?: "/bin/sh"
                args += listOf(shell, "-l")
            }

            val hostEnvironment = linkedMapOf(
                "PATH" to "/system/bin:/system/xbin",
                "HOME" to files.path,
                "TMPDIR" to temp.path,
                "UPROOT_TMP_DIR" to temp.path,
            )
            request.environment.filter { it.startsWith("UPROOT_GPU_") }.forEach {
                hostEnvironment[it.substringBefore('=')] = it.substringAfter('=', "")
            }

            return BackendLaunchPlan(
                backendId = id,
                executable = executable,
                arguments = args,
                environment = hostEnvironment.map { (key, value) -> "$key=$value" },
                workingDirectory = hostWorkingDirectory,
                mountDiagnostics = skippedMounts,
                cleanupAction = {
                    if (temp.exists() && !temp.deleteRecursively()) {
                        throw TerminalBackendException.RuntimeUnavailable(
                            "Unable to remove uProot session temp directory: " + temp,
                        )
                    }
                },
            )
        } catch (error: Throwable) {
            runCatching { temp.deleteRecursively() }
            throw error
        }
    }

    private fun appendMount(
        rootfs: File,
        args: MutableList<String>,
        mount: RuntimeGuestEnvironmentMount,
        seen: MutableSet<String>,
        skipped: MutableList<RuntimeGuestMountArguments.SkippedMount>,
    ) {
        val guest = mount.guestPath
        if (!guest.startsWith("/") || guest == "/" || '\u0000' in guest ||
            guest.split('/').any { it == ".." }
        ) throw TerminalBackendException.InvalidArguments("Unsafe uProot bind destination: " + guest)
        if (!seen.add(guest)) return

        val source = mount.source.toPath().toAbsolutePath().normalize().toFile()
        val reason = when {
            !source.exists() -> "source does not exist"
            !source.canRead() -> "source is not readable by the Android app UID"
            !source.isDirectory && !source.isFile -> "source is not a regular file or directory"
            else -> null
        }
        if (reason != null) {
            if (mount.required) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Required host mapping " + source.path + " -> " + guest + " is unavailable: " + reason,
                )
            }
            skipped += RuntimeGuestMountArguments.SkippedMount(source.path, guest, reason)
            return
        }

        val target = File(rootfs, guest.removePrefix("/"))
        val canonicalTarget = target.canonicalFile
        if (canonicalTarget != rootfs && !canonicalTarget.path.startsWith(rootfs.path + File.separator)) {
            throw TerminalBackendException.InvalidRootfs("uProot bind destination escapes Rootfs: " + guest)
        }
        val parent = if (source.isDirectory) target else target.parentFile
        val parentReady = parent != null &&
            (parent.isDirectory || (!parent.exists() && parent.mkdirs() && parent.isDirectory))
        if (!parentReady) {
            if (mount.required) throw TerminalBackendException.InvalidRootfs("Cannot prepare bind target: " + guest)
            skipped += RuntimeGuestMountArguments.SkippedMount(source.path, guest, "target parent unavailable")
            return
        }
        if (source.isDirectory) {
            if (target.exists() && !target.isDirectory) {
                throw TerminalBackendException.InvalidRootfs("Bind target is not a directory: " + guest)
            }
            if (!target.exists() && !target.mkdirs() && !target.isDirectory) {
                throw TerminalBackendException.InvalidRootfs("Cannot create bind target: " + guest)
            }
        } else {
            if (target.exists() && !target.isFile) {
                throw TerminalBackendException.InvalidRootfs("Bind target is not a file: " + guest)
            }
            if (!target.exists() && !target.createNewFile()) {
                throw TerminalBackendException.InvalidRootfs("Cannot create bind target: " + guest)
            }
        }

        val readOnly = READ_ONLY_PATHS.any { guest == it || guest.startsWith("$it/") }
        args += listOf("--bind", source.path + ":" + guest + if (readOnly) ":ro" else "")
    }

    private fun validateGpuRequest(
        options: List<String>,
        native: File,
        rootfs: File,
        hostWorkingDirectory: File,
    ) {
        val mode = effectiveGpuMode(options)
        if (mode == null) {
            if (optionValue(options, "--gpu-lib") != null || optionValue(options, "--gpu-vk-icd") != null) {
                throw TerminalBackendException.InvalidArguments(
                    "--gpu-lib and --gpu-vk-icd require --gpu or --gpu-sock",
                )
            }
            return
        }
        if (mode in GPU_OFF_MODES) return
        if (mode !in GPU_MODES) {
            throw TerminalBackendException.InvalidArguments("Unsupported uProot GPU mode: " + mode)
        }
        val externalSocket = optionValue(options, "--gpu-sock")
        if (externalSocket != null) {
            if (!resolveHostOptionPath(externalSocket, hostWorkingDirectory).exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "The requested uproot-gpud socket does not exist: " + externalSocket,
                )
            }
        } else {
            val gpuDir = File(native, "gpu")
            val sidecar = sequenceOf(
                File(gpuDir, "libuproot-gpud.so"),
                File(native, "libuproot-gpud.so"),
                File(gpuDir, "uproot-gpud"),
                File(native, "uproot-gpud"),
            ).firstOrNull { it.isFile && it.canRead() && it.canExecute() }
            if (sidecar == null) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "GPU was requested but uproot-gpud is not packaged for this ABI",
                )
            }
        }
        val customVulkan = optionValue(options, "--gpu-vk-icd")
        if (customVulkan != null && (!resolveHostOptionPath(customVulkan, hostWorkingDirectory).isFile ||
                !resolveHostOptionPath(customVulkan, hostWorkingDirectory).canRead())
        ) {
            throw TerminalBackendException.RuntimeUnavailable(
                "The requested uProot Vulkan ICD is unavailable: " + customVulkan,
            )
        }
        if (mode in VDRM_GPU_MODES) return

        val customEgl = optionValue(options, "--gpu-lib")
        if (customEgl != null) {
            if (!resolveHostOptionPath(customEgl, hostWorkingDirectory).isFile ||
                !resolveHostOptionPath(customEgl, hostWorkingDirectory).canRead()
            ) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "The requested uProot EGL ICD is unavailable: " + customEgl,
                )
            }
            return
        }
        val bionic = isBionicRootfs(rootfs)
        val musl = MUSL_INTERPRETERS.any { File(rootfs, it).exists() }
        val eglName = when {
            bionic -> "libEGL_uproot_bionic.so"
            musl -> "libEGL_uproot_musl.so"
            else -> "libEGL_uproot.so"
        }
        if (!File(native, eglName).isFile) {
            throw TerminalBackendException.RuntimeUnavailable(
                "GPU was requested but the matching guest EGL ICD is missing: " + eglName,
            )
        }
    }

    private fun effectiveGpuMode(options: List<String>): String? {
        var mode: String? = null
        var index = 0
        while (index < options.size) {
            val token = options[index]
            when {
                token == "--gpu" -> mode = "auto"
                token.startsWith("--gpu=") -> mode = token.substringAfter('=')
                token == "--gpu-sock" -> {
                    if (mode == null || mode in GPU_OFF_MODES) mode = "auto"
                    index++
                }
                token.startsWith("--gpu-sock=") -> {
                    if (mode == null || mode in GPU_OFF_MODES) mode = "auto"
                }
                token == "--gpu-lib" || token == "--gpu-vk-icd" -> index++
            }
            index++
        }
        return mode
    }

    private fun resolveHostOptionPath(path: String, workingDirectory: File): File {
        val candidate = File(path)
        return (if (candidate.isAbsolute) candidate else File(workingDirectory, path)).canonicalFile
    }

    private fun resolveGpuHostOptionPaths(options: List<String>, workingDirectory: File): List<String> {
        val pathOptions = setOf("--gpu-sock", "--gpu-lib", "--gpu-vk-icd")
        val resolved = ArrayList<String>(options.size)
        var index = 0
        while (index < options.size) {
            val token = options[index]
            val name = token.substringBefore('=')
            if (name in pathOptions) {
                val supplied = if (token == name) {
                    if (index + 1 >= options.size) {
                        throw TerminalBackendException.InvalidArguments("Missing value for " + name)
                    }
                    options[++index]
                } else {
                    token.substringAfter('=')
                }
                if (supplied.isBlank()) {
                    throw TerminalBackendException.InvalidArguments("Missing value for " + name)
                }
                resolved += name + "=" + resolveHostOptionPath(supplied, workingDirectory).path
            } else {
                resolved += token
            }
            index++
        }
        return resolved
    }

    private fun optionValue(options: List<String>, name: String): String? {
        var value: String? = null
        var index = 0
        while (index < options.size) {
            val token = options[index]
            when {
                token == name && index + 1 < options.size -> {
                    value = options[index + 1]
                    index++
                }
                token.startsWith(name + "=") -> value = token.substringAfter('=')
            }
            index++
        }
        return value
    }

    private fun gpuGuestMounts(
        options: List<String>,
        native: File,
        rootfs: File,
        architecture: String,
    ): List<RuntimeGuestEnvironmentMount> {
        val mode = effectiveGpuMode(options) ?: return emptyList()
        if (mode in GPU_OFF_MODES) return emptyList()
        val bionic = isBionicRootfs(rootfs)
        val musl = MUSL_INTERPRETERS.any { File(rootfs, it).exists() }
        val mediaCodecName = when {
            bionic -> "libuproot_mediacodec_bionic.so"
            musl -> "libuproot_mediacodec_musl.so"
            else -> "libuproot_mediacodec.so"
        }
        val mediaCodec = File(native, mediaCodecName)
        if (!mediaCodec.isFile || !mediaCodec.canRead()) {
            throw TerminalBackendException.RuntimeUnavailable(
                "GPU video acceleration library is missing for this guest libc: " + mediaCodecName,
            )
        }

        val driverName = when {
            bionic -> "uproot_drv_video_bionic.so"
            musl -> "uproot_drv_video_musl.so"
            else -> "uproot_drv_video.so"
        }
        val driver = File(native, driverName)
        if (!driver.isFile || !driver.canRead()) {
            throw TerminalBackendException.RuntimeUnavailable(
                "GPU VA-API driver is missing for this guest libc: " + driverName,
            )
        }

        val mediaCodecPath = if (bionic) {
            if (architecture.contains("64") || architecture.contains("aarch64", ignoreCase = true)) {
                "/system/lib64/libuproot_mediacodec.so"
            } else {
                "/system/lib/libuproot_mediacodec.so"
            }
        } else {
            "/usr/lib/libuproot_mediacodec.so"
        }
        return listOf(
            RuntimeGuestEnvironmentMount(mediaCodec, mediaCodecPath),
            RuntimeGuestEnvironmentMount(
                driver,
                "/usr/lib/.uproot/uproot_drv_video.so",
            ),
            RuntimeGuestEnvironmentMount(
                driver,
                "/usr/lib/dri/uproot_drv_video.so",
                required = false,
            ),
        )
    }

    private fun isBionicRootfs(rootfs: File): Boolean = BIONIC_MARKERS.any {
        File(rootfs, it).isFile
    }

    private fun verifyElfArchitecture(file: File, architecture: String) {
        val header = ByteArray(20)
        RandomAccessFile(file, "r").use {
            if (it.read(header) != header.size) {
                throw TerminalBackendException.RuntimeUnavailable("Truncated uProot ELF header: " + file)
            }
        }
        if ((header[0].toInt() and 0xff) != 0x7f || header[1].toInt() != 'E'.code ||
            header[2].toInt() != 'L'.code || header[3].toInt() != 'F'.code
        ) throw TerminalBackendException.RuntimeUnavailable("uProot payload is not ELF: " + file)

        val elfClass = header[4].toInt() and 0xff
        val machine = (header[18].toInt() and 0xff) or ((header[19].toInt() and 0xff) shl 8)
        val expected = when (architecture.lowercase()) {
            "aarch64", "arm64", "arm64-v8a" -> 2 to 183
            "arm", "armv7", "armv7l", "armeabi-v7a" -> 1 to 40
            "x86_64", "amd64" -> 2 to 62
            "x86", "i686" -> 1 to 3
            "unknown", "" -> null
            else -> throw TerminalBackendException.RuntimeUnavailable("Unsupported uProot architecture: " + architecture)
        }
        if (expected != null && (elfClass != expected.first || machine != expected.second)) {
            throw TerminalBackendException.RuntimeUnavailable(
                "uProot ELF architecture mismatch: rootfs=" + architecture +
                    ", class=" + elfClass + ", machine=" + machine,
            )
        }
    }

    private fun validateGuestWorkingDirectory(rootfs: File, path: String): String {
        if (!path.startsWith("/") || '\u0000' in path || path.split('/').any { it == ".." }) {
            throw TerminalBackendException.InvalidArguments("Guest working directory must be an absolute safe path")
        }
        val target = File(rootfs, path.removePrefix("/")).canonicalFile
        if ((target != rootfs && !target.path.startsWith(rootfs.path + File.separator)) || !target.isDirectory) {
            throw TerminalBackendException.InvalidArguments("Guest working directory is unavailable: " + path)
        }
        return path
    }

    private fun isGuestExecutable(rootfs: File, path: String): Boolean {
        if (!path.startsWith("/") || '\u0000' in path || path.split('/').any { it == ".." }) return false
        val target = File(rootfs, path.removePrefix("/")).canonicalFile
        return target.path.startsWith(rootfs.path + File.separator) && target.isFile && target.canExecute()
    }

    private companion object {
        val INTERNAL_MOUNTS = setOf("/dev", "/proc", "/sys")
        val ANDROID_SYSTEM_MOUNTS = setOf(
            "/system", "/apex", "/odm", "/product", "/system_ext", "/vendor", "/linkerconfig",
            "/linkerconfig/ld.config.txt", "/linkerconfig/com.android.art/ld.config.txt",
            "/plat_property_contexts", "/property_contexts",
        )
        val BIONIC_MARKERS = listOf(
            "system/bin/linker64", "system/bin/linker",
            "apex/com.android.runtime/bin/linker64",
            "system/lib64/libc.so", "system/lib/libc.so",
        )
        const val MAX_BIND_MOUNTS = 64
        const val MAX_EXTRA_ENVIRONMENT = 64
        const val MAX_LOWER_DIRECTORIES = 16
        val GPU_MODES = setOf(
            "auto", "1", "on", "gles", "uproot", "memfd", "turnip", "panvk",
            "drm", "vdrm", "virgl", "venus", "off", "0", "none",
        )
        val GPU_OFF_MODES = setOf("off", "0", "none")
        val VDRM_GPU_MODES = setOf("drm", "vdrm", "virgl", "venus")
        val READ_ONLY_PATHS = setOf(
            "/system", "/apex", "/odm", "/product", "/system_ext", "/vendor",
            "/linkerconfig", "/plat_property_contexts", "/property_contexts",
            "/usr/lib/libuproot_mediacodec.so",
            "/usr/lib/.uproot/uproot_drv_video.so",
            "/usr/lib/dri/uproot_drv_video.so",
        )
        val MUSL_INTERPRETERS = listOf(
            "lib/ld-musl-aarch64.so.1", "lib/ld-musl-x86_64.so.1",
            "lib/ld-musl-armhf.so.1", "lib/ld-musl-arm.so.1",
        )
    }
}

/** Keeps upstream CLI spelling intact while preventing Runtime-owned path overrides. */
internal object UprootArguments {
    private val flags = setOf(
        "--root-id", "--link2symlink", "--no-link2symlink", "--sysvipc", "--no-sysvipc",
        "--ashmem-memfd", "--shm-helper", "--kill-on-exit", "--pid1", "--no-recvmsg-trap", "--no-fast-svc",
        "--keep-env", "--host-abstract", "--no-host-abstract", "--netcoop", "--ephemeral", "--diff",
        "--anti-lmkd", "--bg", "--low-prio", "--version", "--about", "--help", "--usage",
    )
    private val values = setOf(
        "--change-id", "--kernel-release", "--hostname", "--env", "--port-offset", "--upper",
        "--lower", "--export-diff", "--oom-adj", "--fake-ram", "--hard-ram", "--fake-cpus",
        "--cpu-pin", "--max-procs", "--gpu-sock", "--gpu-lib", "--gpu-vk-icd", "--bind", "--mount",
    )
    private val optional = setOf("--port", "--verbose", "--gpu")
    private val shortValues = setOf('b', 'm', 'k', 'i', 'e')

    fun countOptions(options: List<String>, names: Set<String>): Int {
        var count = 0
        var index = 0
        while (index < options.size) {
            val token = options[index]
            val name = token.substringBefore('=')
            if (name in names) {
                count++
                if (token == name && index + 1 < options.size) index++
            }
            index++
        }
        return count
    }

    fun validate(
        input: List<String>,
        selectedRootfs: File? = null,
        selectedWorkdir: String? = null,
    ): List<String> {
        if (input.size > 256 || input.any { it.isBlank() || '\u0000' in it }) {
            throw TerminalBackendException.InvalidArguments(
                "uProot options must contain at most 256 non-empty, NUL-free tokens",
            )
        }
        val output = ArrayList<String>(input.size)
        var index = 0
        while (index < input.size) {
            val token = input[index]
            if (token == "--") {
                throw TerminalBackendException.InvalidArguments(
                    "The '--' delimiter is managed by Terminal Runtime; pass guest commands separately",
                )
            }
            if (token.startsWith("--")) {
                val name = token.substringBefore('=')
                if (name == "--rootfs" || name == "--workdir" || name == "--cwd" || name == "--pwd") {
                    val supplied = if (token == name) {
                        if (index + 1 >= input.size) {
                            throw TerminalBackendException.InvalidArguments("Missing value for " + name)
                        }
                        input[++index]
                    } else {
                        token.substringAfter('=').takeIf(String::isNotEmpty)
                            ?: throw TerminalBackendException.InvalidArguments("Missing value for " + name)
                    }
                    val matches = when (name) {
                        "--rootfs" -> supplied.startsWith("/") && selectedRootfs != null &&
                            runCatching { File(supplied).canonicalFile == selectedRootfs.canonicalFile }.getOrDefault(false)
                        else -> supplied.startsWith("/") && selectedRootfs != null && selectedWorkdir != null &&
                            runCatching {
                                File(selectedRootfs, supplied.removePrefix("/")).canonicalFile ==
                                    File(selectedRootfs, selectedWorkdir.removePrefix("/")).canonicalFile
                            }.getOrDefault(false)
                    }
                    if (!matches) {
                        throw TerminalBackendException.InvalidArguments(
                            name + " cannot replace the Rootfs or working directory selected by Runtime",
                        )
                    }
                    index++
                    continue
                }

                when {
                    name in flags -> {
                        if (token != name) {
                            throw TerminalBackendException.InvalidArguments(name + " does not accept a value")
                        }
                        output += token
                    }
                    name in values -> {
                        if (token == name) {
                            if (index + 1 >= input.size || input[index + 1].isEmpty()) {
                                throw TerminalBackendException.InvalidArguments("Missing value for " + name)
                            }
                            output += token
                            output += input[++index]
                        } else {
                            if (token.substringAfter('=').isEmpty()) {
                                throw TerminalBackendException.InvalidArguments("Missing value for " + name)
                            }
                            output += token
                        }
                    }
                    name in optional -> {
                        if (token.startsWith(name + "=") && token.substringAfter('=').isEmpty()) {
                            throw TerminalBackendException.InvalidArguments("Missing value for " + name)
                        }
                        when {
                            name == "--verbose" && token == name &&
                                index + 1 < input.size && input[index + 1].toIntOrNull() != null -> {
                                output += token + "=" + input[++index]
                            }
                            name == "--port" && token == name &&
                                index + 1 < input.size && input[index + 1].matches(Regex("[0-9]+:[0-9]+")) -> {
                                output += token + "=" + input[++index]
                            }
                            name == "--gpu" && token == name -> output += token
                            else -> output += token
                        }
                    }
                    else -> throw TerminalBackendException.InvalidArguments("Unsupported uProot option: " + token)
                }
                index++
                continue
            }

            if (!token.startsWith("-") || token.length <= 1) {
                throw TerminalBackendException.InvalidArguments(
                    "Expected a uProot option token, received: " + token,
                )
            }
            var cursor = 1
            var outputAdded = false
            var runtimePathOption = false
            while (cursor < token.length) {
                val option = token[cursor]
                if (option == 'r' || option == 'w') {
                    val prefix = token.substring(0, cursor)
                    val attached = token.substring(cursor + 1)
                    val supplied = if (attached.isNotEmpty()) attached else {
                        if (index + 1 >= input.size || input[index + 1].isEmpty()) {
                            throw TerminalBackendException.InvalidArguments("Missing value for -" + option)
                        }
                        input[++index]
                    }
                    val matches = if (option == 'r') {
                        supplied.startsWith("/") && selectedRootfs != null &&
                            runCatching { File(supplied).canonicalFile == selectedRootfs.canonicalFile }.getOrDefault(false)
                    } else {
                        supplied.startsWith("/") && selectedRootfs != null && selectedWorkdir != null &&
                            runCatching {
                                File(selectedRootfs, supplied.removePrefix("/")).canonicalFile ==
                                    File(selectedRootfs, selectedWorkdir.removePrefix("/")).canonicalFile
                            }.getOrDefault(false)
                    }
                    if (!matches) {
                        throw TerminalBackendException.InvalidArguments(
                            "-$option cannot replace the Rootfs or working directory selected by Runtime",
                        )
                    }
                    if (prefix.length > 1) output += prefix
                    runtimePathOption = true
                    break
                }
                if (option in shortValues) {
                    val prefix = token.substring(0, cursor)
                    val attached = token.substring(cursor + 1).removePrefix("=")
                    val longName = when (option) {
                        'b' -> "--bind"
                        'm' -> "--mount"
                        'k' -> "--kernel-release"
                        'i' -> "--change-id"
                        else -> "--env"
                    }
                    val value = if (attached.isNotEmpty()) attached else {
                        if (index + 1 >= input.size || input[index + 1].isEmpty()) {
                            throw TerminalBackendException.InvalidArguments("Missing value for -" + option)
                        }
                        input[++index]
                    }
                    if (prefix.length > 1) output += prefix
                    output += longName + "=" + value
                    outputAdded = true
                    break
                }
                if (option == 'p') {
                    val prefix = token.substring(0, cursor)
                    val attached = token.substring(cursor + 1).removePrefix("=")
                    when {
                        attached.isNotEmpty() -> {
                            if (!attached.matches(Regex("[0-9]+:[0-9]+"))) {
                                throw TerminalBackendException.InvalidArguments("Invalid -p port mapping: " + attached)
                            }
                            if (prefix.length > 1) output += prefix
                            output += "--port=" + attached
                        }
                        index + 1 < input.size && input[index + 1].matches(Regex("[0-9]+:[0-9]+")) -> {
                            if (prefix.length > 1) output += prefix
                            output += "--port=" + input[++index]
                        }
                        else -> output += token
                    }
                    outputAdded = true
                    break
                }
                if (option == 'v') {
                    val prefix = token.substring(0, cursor)
                    val attached = token.substring(cursor + 1).removePrefix("=")
                    when {
                        attached.isNotEmpty() -> {
                            if (attached.toIntOrNull() == null) {
                                throw TerminalBackendException.InvalidArguments("Invalid -v verbosity level: " + attached)
                            }
                            if (prefix.length > 1) output += prefix
                            output += "--verbose=" + attached
                        }
                        index + 1 < input.size && input[index + 1].toIntOrNull() != null -> {
                            if (prefix.length > 1) output += prefix
                            output += "--verbose=" + input[++index]
                        }
                        else -> output += token
                    }
                    outputAdded = true
                    break
                }
                if (option !in setOf('0', 'l', 'L', 'H', 'n', 'V', 'h')) {
                    throw TerminalBackendException.InvalidArguments("Unsupported uProot short option: -" + option)
                }
                cursor++
            }
            if (runtimePathOption) {
                index++
                continue
            }
            if (!outputAdded) output += token
            index++
        }
        return output
    }
}
