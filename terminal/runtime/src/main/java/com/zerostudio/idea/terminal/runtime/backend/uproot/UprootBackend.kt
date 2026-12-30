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
import java.nio.file.Files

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
        val rootfs = request.rootfsDirectory.canonicalFile
        val executable = File(native, "libuproot.so").canonicalFile
        if (!native.isDirectory || !executable.isFile || !executable.canRead() || !executable.canExecute()) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Bundled uProot static executable is missing or not executable: " + executable,
            )
        }
        verifyElfArchitecture(executable, request.architecture)
        val workdir = validateGuestWorkingDirectory(rootfs, request.guestWorkingDirectory)
        val options = UprootArguments.validate(request.arguments)
        val temp = File(files, "runtime/tmp/uproot/" + request.sessionId).canonicalFile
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

            val skippedMounts = ArrayList<RuntimeGuestMountArguments.SkippedMount>()
            val seenDestinations = HashSet<String>()
            hostMounts(request.appFilesDirectory).forEach { mount ->
                if (mount.guestPath in INTERNAL_MOUNTS) return@forEach
                appendMount(rootfs, args, mount, seenDestinations, skippedMounts)
            }

            request.environment
                .filterNot { it.startsWith("TERMIX_ROOTFS_ROOT=") || it.startsWith("UPROOT_GPU_") }
                .forEach { args += listOf("--env", it) }

            validateGpuRequest(options, native, rootfs)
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
                workingDirectory = files,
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
        val parent = if (source.isDirectory) target else target.parentFile
        if (parent == null || (!parent.exists() && !parent.mkdirs() && !parent.isDirectory)) {
            if (mount.required) throw TerminalBackendException.InvalidRootfs("Cannot prepare bind target: " + guest)
            skipped += RuntimeGuestMountArguments.SkippedMount(source.path, guest, "target parent unavailable")
            return
        }
        if (Files.isSymbolicLink(target.toPath())) {
            if (mount.required) throw TerminalBackendException.InvalidRootfs("Bind target is a symlink: " + guest)
            skipped += RuntimeGuestMountArguments.SkippedMount(source.path, guest, "target is a symlink")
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

    private fun validateGpuRequest(options: List<String>, native: File, rootfs: File) {
        val gpuOption = options.firstOrNull { it == "--gpu" || it.startsWith("--gpu=") } ?: return
        if (gpuOption == "--gpu=off") return
        val gpuDir = File(native, "gpu")
        val sidecar = sequenceOf(File(gpuDir, "uproot-gpud"), File(native, "uproot-gpud"))
            .firstOrNull { it.isFile && it.canRead() && it.canExecute() }
        if (sidecar == null) {
            throw TerminalBackendException.RuntimeUnavailable(
                "GPU was requested but uproot-gpud is not packaged for this ABI",
            )
        }
        val musl = MUSL_INTERPRETERS.any { File(rootfs, it).exists() }
        val eglName = if (musl) "libEGL_uproot_musl.so.0" else "libEGL_uproot.so.0"
        if (!File(gpuDir, eglName).isFile) {
            throw TerminalBackendException.RuntimeUnavailable(
                "GPU was requested but the matching guest EGL ICD is missing: " + eglName,
            )
        }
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
        val READ_ONLY_PATHS = setOf(
            "/system", "/apex", "/odm", "/product", "/system_ext", "/vendor",
            "/linkerconfig", "/plat_property_contexts", "/property_contexts",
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
        "--ashmem-memfd", "--shm-helper", "--kill-on-exit", "--pid1", "--no-recvmsg-trap",
        "--no-fast-svc", "--keep-env", "--no-host-abstract", "--host-abstract", "--netcoop",
        "--ephemeral", "--diff", "--anti-lmkd", "--bg", "--low-prio", "--version", "--about", "--help", "--usage",
    )
    private val values = setOf(
        "--change-id", "--kernel-release", "--hostname", "--env", "--port-offset", "--upper",
        "--lower", "--export-diff", "--oom-adj", "--fake-ram", "--hard-ram", "--fake-cpus",
        "--cpu-pin", "--max-procs", "--gpu-sock", "--gpu-lib", "--gpu-vk-icd", "--bind", "--mount",
    )
    private val optional = setOf("--port", "--verbose", "--gpu")
    private val shortValues = setOf('b', 'm', 'k', 'i', 'e')
    private val shortFlags = setOf('0', 'l', 'L', 'H', 'n', 'p', 'v', 'V', 'h')

    fun validate(input: List<String>): List<String> {
        require(input.size <= 256 && input.none { it.isBlank() || '\u0000' in it }) {
            "uProot options must contain at most 256 non-empty, NUL-free tokens"
        }
        var index = 0
        while (index < input.size) {
            val token = input[index]
            require(token != "--") { "The '--' delimiter is managed by Terminal Runtime" }
            if (token.startsWith("--")) {
                val name = token.substringBefore('=')
                require(name !in setOf("--rootfs", "--workdir", "--cwd", "--pwd")) {
                    name + " is managed by Terminal Runtime"
                }
                when {
                    name in flags -> require(token == name) { name + " does not accept a value" }
                    name in values -> {
                        if (token == name) {
                            require(index + 1 < input.size && !input[index + 1].startsWith("-")) {
                                "Missing value for " + name
                            }
                            index++
                        } else require(token.substringAfter('=').isNotEmpty()) { "Missing value for " + name }
                    }
                    name in optional -> {
                        if (token == "--verbose" && index + 1 < input.size &&
                            input[index + 1].toIntOrNull() != null
                        ) index++
                        if (token == "--port" && index + 1 < input.size &&
                            input[index + 1].matches(Regex("[0-9]+:[0-9]+"))
                        ) index++
                    }
                    else -> throw TerminalBackendException.InvalidArguments("Unsupported uProot option: " + token)
                }
                index++
                continue
            }

            require(token.startsWith("-") && token.length > 1) {
                "Expected a uProot option token, received: " + token
            }
            var cursor = 1
            while (cursor < token.length) {
                val option = token[cursor]
                require(option != 'r' && option != 'w') { "-r/-w are managed by Terminal Runtime" }
                if (option in shortValues) {
                    if (cursor == token.lastIndex) {
                        require(index + 1 < input.size && input[index + 1].isNotEmpty()) {
                            "Missing value for -" + option
                        }
                        index++
                    }
                    break
                }
                if (option == 'p') {
                    if (cursor == token.lastIndex && index + 1 < input.size &&
                        input[index + 1].matches(Regex("[0-9]+:[0-9]+"))
                    ) index++
                    break
                }
                if (option == 'v') {
                    val attached = token.substring(cursor + 1)
                    if (attached.isNotEmpty()) {
                        require(attached.toIntOrNull() != null) { "Invalid -v verbosity level: " + attached }
                        break
                    }
                    if (cursor == token.lastIndex && index + 1 < input.size &&
                        input[index + 1].toIntOrNull() != null
                    ) index++
                    break
                }
                require(option in shortFlags) { "Unsupported uProot short option: -" + option }
                cursor++
            }
            index++
        }
        return input.toList()
    }
}
