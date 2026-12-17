package me.rerere.workspace

import java.io.File

/** Runtime backend used by the workspace terminal. */
enum class WorkspaceRuntimeBackend {
    PROOT,
    CHROOT,
}

data class WorkspaceRuntimeMount(
    val source: File,
    val target: String,
) {
    init {
        require(target.startsWith('/') && target != "/") { "Guest mount target must be an absolute non-root path" }
        require(!target.split('/').any { it == ".." }) { "Guest mount target cannot escape the guest root" }
    }
}

data class WorkspaceRuntimeConfig(
    val backend: WorkspaceRuntimeBackend = WorkspaceRuntimeBackend.PROOT,
    val workingDirectory: String = "/workspace",
    val shell: String = "/bin/bash",
    val loginShell: Boolean = true,
    val environment: Map<String, String> = emptyMap(),
    val mounts: List<WorkspaceRuntimeMount> = emptyList(),
    val bindDev: Boolean = true,
    val bindProc: Boolean = true,
    val bindSys: Boolean = true,
) {
    init {
        require(workingDirectory.startsWith('/')) { "Guest working directory must be absolute" }
        require(!workingDirectory.split('/').any { it == ".." }) { "Guest working directory cannot escape the guest root" }
        require(shell.startsWith('/')) { "Guest shell must be an absolute path" }
        environment.keys.forEach { key ->
            require(ENV_KEY.matches(key)) { "Invalid environment variable name: $key" }
        }
    }

    companion object {
        private val ENV_KEY = Regex("[A-Za-z_][A-Za-z0-9_]*")
    }
}

data class WorkspaceRuntimeCapability(
    val prootAvailable: Boolean,
    val rootAvailable: Boolean,
    val chrootAvailable: Boolean,
    val suBinary: File?,
    val details: List<String> = emptyList(),
)

data class ChrootLaunchCommand(
    val executable: File,
    val arguments: List<String>,
    val workingDirectory: File,
)

/**
 * Builds a real root/chroot launch. The returned command does not claim that root exists;
 * callers must run [RootCapabilityProbe] and only expose CHROOT as available after a successful probe.
 *
 * Mounts are scoped to this shell process and unmounted in reverse order on normal exit or signals.
 */
class ChrootLaunchCommandBuilder {
    fun build(
        suBinary: File,
        rootfs: File,
        hostWorkingDirectory: File,
        mounts: List<WorkspaceRuntimeMount>,
        config: WorkspaceRuntimeConfig,
    ): ChrootLaunchCommand {
        require(config.backend == WorkspaceRuntimeBackend.CHROOT) { "CHROOT backend is required" }
        require(suBinary.isFile && suBinary.canExecute()) { "su binary is unavailable" }
        require(rootfs.isDirectory) { "Rootfs directory is missing" }
        require(File(rootfs, config.shell.removePrefix('/')).canExecute()) { "Guest shell is missing: ${config.shell}" }
        require(hostWorkingDirectory.isDirectory) { "Host working directory is missing" }

        val root = rootfs.canonicalPath
        val allMounts = (mounts + config.mounts).distinctBy { it.target }
        val script = buildString {
            appendLine("set -eu")
            appendLine("ROOT=${shellQuote(root)}")
            appendLine("MOUNTS=''")
            appendLine("cleanup() {")
            appendLine("  for target in ${'$'}MOUNTS; do umount -l \"${'$'}target\" 2>/dev/null || true; done")
            appendLine("}")
            appendLine("trap cleanup EXIT HUP INT TERM")
            appendLine("mount_guest() {")
            appendLine("  source=\"${'$'}1\"; target=\"${'$'}ROOT${'$'}2\"")
            appendLine("  mkdir -p \"${'$'}target\"")
            appendLine("  mount --bind \"${'$'}source\" \"${'$'}target\"")
            appendLine("  MOUNTS=\"${'$'}target ${'$'}MOUNTS\"")
            appendLine("}")
            if (config.bindDev) appendLine("mount_guest /dev /dev")
            if (config.bindProc) appendLine("mount_guest /proc /proc")
            if (config.bindSys) appendLine("mount_guest /sys /sys")
            allMounts.forEach { mount ->
                require(mount.source.exists()) { "Bind mount source is missing: ${mount.source}" }
                appendLine("mount_guest ${shellQuote(mount.source.canonicalPath)} ${shellQuote(mount.target)}")
            }
            
            append("exec chroot \"${'$'}ROOT\" /usr/bin/env -i")
            val environment = linkedMapOf(
                "HOME" to "/root",
                "USER" to "root",
                "LOGNAME" to "root",
                "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                "TERM" to "xterm-256color",
                "LANG" to "C.UTF-8",
                "LC_ALL" to "C.UTF-8",
            )
            environment.putAll(config.environment)
            environment.forEach { (key, value) -> append(" ${shellQuote("$key=$value")}") }
            append(" ${shellQuote(config.shell)}")
            append(if (config.loginShell) " -lc " else " -c ")
            append(shellQuote("cd -- \\"$1\\" && exec \\"$2\\""))
            append(" terminal ")
            append(shellQuote(config.workingDirectory))
            append(" ")
            append(shellQuote(config.shell))
            if (config.loginShell) append(" -l")
            appendLine()
        }
        return ChrootLaunchCommand(
            executable = suBinary,
            arguments = listOf("-c", script),
            workingDirectory = hostWorkingDirectory,
        )
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}

/** Executes a non-interactive root check. This is a capability probe, not a root-enabling mechanism. */
class RootCapabilityProbe(
    private val candidates: List<File> = listOf(File("/system/bin/su"), File("/system/xbin/su")),
) {
    fun detect(timeoutMillis: Long = 3_000): WorkspaceRuntimeCapability {
        val su = candidates.firstOrNull { it.isFile && it.canExecute() }
        if (su == null) {
            return WorkspaceRuntimeCapability(
                prootAvailable = true,
                rootAvailable = false,
                chrootAvailable = false,
                suBinary = null,
                details = listOf("No executable su binary found; PRoot remains available."),
            )
        }
        val process = runCatching { ProcessBuilder(su.absolutePath, "-c", "id -u").redirectErrorStream(true).start() }.getOrNull()
            ?: return WorkspaceRuntimeCapability(true, false, false, su, listOf("Unable to start su capability probe."))
        val output = process.inputStream.bufferedReader().use { it.readText().take(1024) }.trim()
        val finished = runCatching { process.waitFor(timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!finished) process.destroyForcibly()
        val root = finished && process.exitValue() == 0 && output.lineSequence().any { it.trim() == "0" }
        return WorkspaceRuntimeCapability(
            prootAvailable = true,
            rootAvailable = root,
            chrootAvailable = root,
            suBinary = su,
            details = if (root) listOf("su -c id -u returned uid 0.") else listOf("Root permission was not granted or chroot capability is unavailable."),
        )
    }
}
