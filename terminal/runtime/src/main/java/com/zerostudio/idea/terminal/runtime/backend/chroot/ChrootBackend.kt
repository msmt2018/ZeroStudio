package com.zerostudio.idea.terminal.runtime.backend.chroot

import com.zerostudio.idea.terminal.runtime.backend.api.BackendLaunchPlan
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsExecutionBackend
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendCapabilities
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendPaths
import com.zerostudio.idea.terminal.runtime.backend.api.validateBase
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Privileged chroot backend. It does not execute Android's shell as a guest:
 * the root manager starts a fixed app-private helper, which creates a private
 * mount namespace and then enters the selected Rootfs with chroot.
 */
class ChrootBackend(
    private val rootAccessCoordinator: RootAccessRequester = RootAccessCoordinator(),
    private val deviceArchitectures: List<String> = runCatching {
        android.os.Build.SUPPORTED_ABIS.toList()
    }.getOrElse { listOf(System.getProperty("os.arch").orEmpty()) },
) : RootfsExecutionBackend {
    private val activeNamespaceMarkers = ConcurrentHashMap.newKeySet<String>()
    private val recoveredSessionIds = ConcurrentHashMap.newKeySet<String>()

    override val id = TerminalBackendId.CHROOT
    override val capabilities = TerminalBackendCapabilities(
        requiresRoot = true,
        supportsInteractiveSessions = true,
        supportsRootfsMounts = true,
    )

    override fun createLaunchPlan(request: RootfsBackendLaunchRequest): BackendLaunchPlan {
        request.validateBase()
        if (!request.rootAccessConfirmed) {
            throw TerminalBackendException.PermissionRequired(
                "Chroot requires an explicit user confirmation before requesting root access",
            )
        }
        if (request.arguments.isNotEmpty()) {
            throw TerminalBackendException.InvalidArguments(
                "Chroot does not accept PRoot arguments; use guestCommand for the guest executable",
            )
        }

        validateArchitecture(request.architecture, deviceArchitectures)
        val rootfs = canonicalRootfs(request.rootfsDirectory, request.appFilesDirectory)
        val guestCommand = resolveGuestCommand(rootfs, request.guestCommand)
        val launchWorkingDirectory = canonicalWorkingDirectory(request.workingDirectory)
        val rootGrant = rootAccessCoordinator.requestRootAccess(userConfirmed = true)
        if (!rootGrant.isGranted) {
            throw TerminalBackendException.PermissionRequired(
                "Root authorization failed: ${rootGrant.status}: ${rootGrant.diagnostic}",
            )
        }
        val su = rootGrant.suExecutable
            ?: throw TerminalBackendException.PermissionRequired("Root manager did not provide a su executable")

        val helperDirectory = File(request.appFilesDirectory, "runtime/chroot/helpers").apply {
            if (!exists() && !mkdirs()) {
                throw TerminalBackendException.RuntimeUnavailable("Unable to create Chroot helper directory")
            }
        }.canonicalFile
        val namespaceDirectory = File(request.appFilesDirectory, TerminalBackendPaths.CHROOT_NAMESPACE_MARKERS).apply {
            if (!exists() && !mkdirs()) {
                throw TerminalBackendException.RuntimeUnavailable("Unable to create Chroot namespace marker directory")
            }
        }.canonicalFile
        recoverOrphanedNamespaces(su, namespaceDirectory)
        val sessionId = request.sessionId
        if (!sessionId.matches(SESSION_ID_PATTERN)) {
            throw TerminalBackendException.InvalidArguments("Invalid session ID for Chroot helper")
        }
        val helper = File(helperDirectory, "$sessionId.sh").canonicalFile
        val namespaceMarker = File(namespaceDirectory, "$sessionId.mntns").canonicalFile
        if (!helper.path.startsWith(helperDirectory.path + File.separator) ||
            !namespaceMarker.path.startsWith(namespaceDirectory.path + File.separator)
        ) {
            throw TerminalBackendException.InvalidArguments("Chroot helper path escaped its private directory")
        }

        val script = createHelperScript(rootfs, guestCommand, request.environment, namespaceMarker)
        try {
            helper.writeText(script, Charsets.UTF_8)
            if (!helper.setReadable(true, true) || !helper.setExecutable(true, true)) {
                throw TerminalBackendException.RuntimeUnavailable("Unable to set Chroot helper permissions")
            }
        } catch (error: TerminalBackendException) {
            throw error
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to create Chroot helper: ${error.message ?: error.javaClass.simpleName}",
            )
        }

        activeNamespaceMarkers.add(namespaceMarker.absolutePath)
        val command = "exec ${shellQuote(helper.absolutePath)}"
        return BackendLaunchPlan(
            backendId = id,
            executable = su,
            arguments = listOf("-c", command),
            environment = listOf(
                "PATH=/system/bin:/system/xbin:/vendor/bin",
                "HOME=/data/local/tmp",
                "TERM=xterm-256color",
                "LANG=C.UTF-8",
            ),
            workingDirectory = launchWorkingDirectory,
            cleanupAction = {
                try {
                    if (namespaceMarker.isFile) cleanupOrphanedNamespace(su, namespaceMarker)
                    if (helper.exists() && !helper.delete()) {
                        throw TerminalBackendException.RuntimeUnavailable("Unable to remove Chroot helper file")
                    }
                    if (namespaceMarker.exists() && !namespaceMarker.delete()) {
                        throw TerminalBackendException.RuntimeUnavailable("Unable to remove Chroot namespace marker")
                    }
                } finally {
                    activeNamespaceMarkers.remove(namespaceMarker.absolutePath)
                }
            },
        )
    }

    private fun validateArchitecture(rootfsArchitecture: String, supportedDeviceArchitectures: List<String>) {
        fun family(value: String): String {
            val normalized = value.lowercase()
            return when {
                normalized.contains("aarch64") || normalized.contains("arm64") -> "arm64"
                normalized.contains("arm") || normalized.contains("armeabi") -> "arm32"
                normalized.contains("x86_64") || normalized.contains("amd64") -> "x86_64"
                normalized == "x86" || normalized.startsWith("i386") || normalized.startsWith("i686") -> "x86"
                else -> "unknown"
            }
        }
        val guest = family(rootfsArchitecture)
        val supportedFamilies = supportedDeviceArchitectures.map(::family).filter { it != "unknown" }.toSet()
        if (guest == "unknown" || guest !in supportedFamilies) {
            throw TerminalBackendException.InvalidRootfs(
                "Chroot requires a Rootfs architecture supported by this device; guest=$rootfsArchitecture device=" +
                    supportedDeviceArchitectures.joinToString(),
            )
        }
    }

    private fun canonicalRootfs(rootfsDirectory: File, appFilesDirectory: File): File {
        val rootfs = runCatching { rootfsDirectory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidRootfs("Unable to canonicalize Chroot Rootfs")
        }
        val files = runCatching { appFilesDirectory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidRootfs("Unable to canonicalize application files directory")
        }
        val managedRootfs = File(files, "LinuxSystem").canonicalFile
        if (!rootfs.isDirectory || !rootfs.canRead() ||
            !rootfs.path.startsWith(managedRootfs.path + File.separator)
        ) {
            throw TerminalBackendException.InvalidRootfs("Chroot Rootfs must be an installed directory managed by this application")
        }
        if (!File(rootfs, "etc/os-release").isFile) {
            throw TerminalBackendException.InvalidRootfs("Chroot Rootfs is missing etc/os-release")
        }
        val devDirectory = File(rootfs, "dev")
        if (devDirectory.isSymbolicLink()) {
            throw TerminalBackendException.InvalidRootfs("Rootfs /dev must not be a symbolic link")
        }
        if (!devDirectory.exists() && !devDirectory.mkdirs()) {
            throw TerminalBackendException.InvalidRootfs("Unable to prepare Rootfs /dev mount point")
        }
        listOf(
            "tmp",
            "run",
            "proc",
            "sys",
            "dev/pts",
            "dev/shm",
            "opt",
            "opt/zerostudio",
            "sdcard",
            "storage",
        ).forEach { relative ->
            val mountPoint = File(rootfs, relative)
            if (mountPoint.isSymbolicLink()) {
                throw TerminalBackendException.InvalidRootfs("Chroot mount point must not be a symbolic link: /$relative")
            }
            if (!mountPoint.exists() && !mountPoint.mkdirs()) {
                throw TerminalBackendException.InvalidRootfs("Unable to prepare Rootfs mount point: /$relative")
            }
            if (!mountPoint.isDirectory) {
                throw TerminalBackendException.InvalidRootfs("Chroot mount point is not a directory: /$relative")
            }
        }
        return rootfs
    }

    private fun resolveGuestCommand(rootfs: File, supplied: List<String>): List<String> {
        val shell = when {
            File(rootfs, "bin/bash").canExecute() -> "/bin/bash"
            File(rootfs, "usr/bin/bash").canExecute() -> "/usr/bin/bash"
            File(rootfs, "bin/sh").canExecute() -> "/bin/sh"
            File(rootfs, "usr/bin/sh").canExecute() -> "/usr/bin/sh"
            else -> throw TerminalBackendException.InvalidRootfs("Rootfs has no executable guest shell")
        }
        if (supplied.isNotEmpty()) {
            val executable = supplied.first()
            if (!executable.startsWith("/") ||
                executable.split('/').any { it == ".." } ||
                !File(rootfs, executable.removePrefix("/")).canExecute()
            ) {
                throw TerminalBackendException.InvalidArguments("Guest executable must be an executable absolute path inside Rootfs")
            }
            if (supplied.any { '\\u0000' in it }) {
                throw TerminalBackendException.InvalidArguments("Guest command contains a NUL character")
            }
        }

        val guestEntry = if (supplied.isNotEmpty()) {
            "exec " + supplied.joinToString(" ", transform = ::shellQuote)
        } else {
            """
            if [ -n "${'$'}{TERMIX_SHELL:-}" ] && [ -x "${'$'}TERMIX_SHELL" ]; then exec "${'$'}TERMIX_SHELL" -l
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        val bootstrap = """
            set -eu
            export HOME="${'$'}{TERMIX_ROOTFS_HOME:-/root}"
            export TERM="${'$'}{TERM:-xterm-256color}" LANG="${'$'}{LANG:-C.UTF-8}"
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp
            if [ -f /opt/zerostudio/activate.sh ]; then . /opt/zerostudio/activate.sh; fi
            if [ -n "${'$'}{TERMIX_ENV_FILE:-}" ] && [ -f "${'$'}TERMIX_ENV_FILE" ]; then . "${'$'}TERMIX_ENV_FILE"; fi
            if [ -n "${'$'}{TERMIX_ROOTFS_COMMAND:-}" ]; then
              if [ -x /bin/bash ]; then /bin/bash -lc "${'$'}TERMIX_ROOTFS_COMMAND"
              else /bin/sh -c "${'$'}TERMIX_ROOTFS_COMMAND"; fi
              unset TERMIX_ROOTFS_COMMAND
            fi
            mkdir -p "${'$'}HOME" 2>/dev/null || true
            cd "${'
            $guestEntry
        """.trimIndent()
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", bootstrap)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  if [ -n \"\$UNSHARE_BIN\" ]; then exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace; fi")
            appendLine("  TOYBOX_BIN=\$(command -v toybox 2>/dev/null || true)")
            appendLine("  if [ -n \"\$TOYBOX_BIN\" ] && \"\$TOYBOX_BIN\" unshare -m true >/dev/null 2>&1; then exec \"\$TOYBOX_BIN\" unshare -m \"\$0\" __zerostudio_private_mount_namespace; fi")
            appendLine("  BUSYBOX_BIN=\$(command -v busybox 2>/dev/null || true)")
            appendLine("  if [ -n \"\$BUSYBOX_BIN\" ] && \"\$BUSYBOX_BIN\" unshare -m true >/dev/null 2>&1; then exec \"\$BUSYBOX_BIN\" unshare -m \"\$0\" __zerostudio_private_mount_namespace; fi")
            appendLine("  echo 'Chroot requires mount-namespace support (unshare)' >&2")
            appendLine("  exit 126")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && return 1")
            appendLine("  done")
            appendLine("  return 0")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes || { echo 'Unable to terminate every process in Chroot mount namespace' >&2; return 1; }")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, TerminalBackendPaths.CHROOT_NAMESPACE_MARKERS)
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            val builder = ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
            builder.environment()["PATH"] = "/system/bin:/system/xbin:/vendor/bin"
            builder.start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{TERMIX_ROOTFS_HOME:-/root}"
            export TERM="${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{TERM:-xterm-256color}" LANG="${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{LANG:-C.UTF-8}"
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp
            if [ -f /opt/zerostudio/activate.sh ]; then . /opt/zerostudio/activate.sh; fi
            if [ -n "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{TERMIX_ENV_FILE:-}" ] && [ -f "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}TERMIX_ENV_FILE" ]; then . "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}TERMIX_ENV_FILE"; fi
            if [ -n "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{TERMIX_ROOTFS_COMMAND:-}" ]; then
              if [ -x /bin/bash ]; then /bin/bash -lc "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}TERMIX_ROOTFS_COMMAND"
              else /bin/sh -c "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}TERMIX_ROOTFS_COMMAND"; fi
              unset TERMIX_ROOTFS_COMMAND
            fi
            mkdir -p "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}HOME" 2>/dev/null || true
            cd "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}HOME" 2>/dev/null || cd /
            if [ -n "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{TERMIX_SHELL:-}" ] && [ -x "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}TERMIX_SHELL" ]; then exec "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}TERMIX_SHELL" -l
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{TERMIX_ROOTFS_WORKDIR:-/}" 2>/dev/null || cd /
            $guestEntry
        """.trimIndent()
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", bootstrap)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  if [ -n \"\$UNSHARE_BIN\" ]; then exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace; fi")
            appendLine("  TOYBOX_BIN=\$(command -v toybox 2>/dev/null || true)")
            appendLine("  if [ -n \"\$TOYBOX_BIN\" ] && \"\$TOYBOX_BIN\" unshare -m true >/dev/null 2>&1; then exec \"\$TOYBOX_BIN\" unshare -m \"\$0\" __zerostudio_private_mount_namespace; fi")
            appendLine("  BUSYBOX_BIN=\$(command -v busybox 2>/dev/null || true)")
            appendLine("  if [ -n \"\$BUSYBOX_BIN\" ] && \"\$BUSYBOX_BIN\" unshare -m true >/dev/null 2>&1; then exec \"\$BUSYBOX_BIN\" unshare -m \"\$0\" __zerostudio_private_mount_namespace; fi")
            appendLine("  echo 'Chroot requires mount-namespace support (unshare)' >&2")
            appendLine("  exit 126")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && return 1")
            appendLine("  done")
            appendLine("  return 0")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes || { echo 'Unable to terminate every process in Chroot mount namespace' >&2; return 1; }")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, TerminalBackendPaths.CHROOT_NAMESPACE_MARKERS)
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            val builder = ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
            builder.environment()["PATH"] = "/system/bin:/system/xbin:/vendor/bin"
            builder.start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{TERMIX_ROOTFS_HOME:-/root}"
            export TERM="${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{TERM:-xterm-256color}" LANG="${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{LANG:-C.UTF-8}"
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp
            if [ -f /opt/zerostudio/activate.sh ]; then . /opt/zerostudio/activate.sh; fi
            if [ -n "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{TERMIX_ENV_FILE:-}" ] && [ -f "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}TERMIX_ENV_FILE" ]; then . "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}TERMIX_ENV_FILE"; fi
            if [ -n "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{TERMIX_ROOTFS_COMMAND:-}" ]; then
              if [ -x /bin/bash ]; then /bin/bash -lc "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}TERMIX_ROOTFS_COMMAND"
              else /bin/sh -c "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}TERMIX_ROOTFS_COMMAND"; fi
              unset TERMIX_ROOTFS_COMMAND
            fi
            mkdir -p "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}HOME" 2>/dev/null || true
            cd "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}HOME" 2>/dev/null || cd /
            if [ -n "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}{TERMIX_SHELL:-}" ] && [ -x "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}TERMIX_SHELL" ]; then exec "${'
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
}TERMIX_SHELL" -l
            elif [ -x /bin/bash ]; then exec /bin/bash -l
            elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
            else exec /bin/sh -l
            fi
            """.trimIndent()
        }
        return listOf(shell, if (shell.endsWith("bash")) "-lc" else "-c", guestCommand)
    }

    private fun createHelperScript(
        rootfs: File,
        guestCommand: List<String>,
        environment: List<String>,
        namespaceMarker: File,
    ): String {
        val rootfsPath = shellQuote(rootfs.absolutePath)
        val commandLine = guestCommand.joinToString(" ", transform = ::shellQuote)
        val exports = environment.mapNotNull { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=')
            if (!key.matches(ENVIRONMENT_NAME)) {
                throw TerminalBackendException.InvalidArguments("Invalid guest environment variable: $key")
            }
            if (key in HOST_ONLY_ENVIRONMENT_KEYS) null else "export $key=${shellQuote(value)}"
        }
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -eu")
            appendLine("ROOTFS=$rootfsPath")
            appendLine("if [ \"\${1:-}\" != \"__zerostudio_private_mount_namespace\" ]; then")
            appendLine("  UNSHARE_BIN=\$(command -v unshare 2>/dev/null || true)")
            appendLine("  [ -n \"\$UNSHARE_BIN\" ] || { echo 'Chroot requires mount-namespace support (unshare)' >&2; exit 126; }")
            appendLine("  exec \"\$UNSHARE_BIN\" -m \"\$0\" __zerostudio_private_mount_namespace")
            appendLine("fi")
            appendLine("READLINK_BIN=\$(command -v readlink 2>/dev/null || true)")
            appendLine("[ -n \"\$READLINK_BIN\" ] || { echo 'Chroot requires readlink for mount-namespace cleanup' >&2; exit 126; }")
            appendLine("NAMESPACE_ID=\$(\"\$READLINK_BIN\" /proc/self/ns/mnt 2>/dev/null || true)")
            appendLine("[ -n \"\$NAMESPACE_ID\" ] || { echo 'Unable to identify private mount namespace' >&2; exit 126; }")
            appendLine("NAMESPACE_MARKER=" + shellQuote(namespaceMarker.absolutePath))
            appendLine("printf '%s\\n' \"\$NAMESPACE_ID\" > \"\$NAMESPACE_MARKER\"")
            appendLine("MOUNT_BIN=\$(command -v mount 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] || { echo 'Chroot requires mount utility' >&2; exit 126; }")
            appendLine("\"\$MOUNT_BIN\" --make-rprivate / || { echo 'Unable to make mount namespace private' >&2; exit 126; }")
            appendLine("UMOUNT_BIN=\$(command -v umount 2>/dev/null || true)")
            appendLine("CHROOT_BIN=\$(command -v chroot 2>/dev/null || true)")
            appendLine("[ -n \"\$MOUNT_BIN\" ] && [ -n \"\$UMOUNT_BIN\" ] && [ -n \"\$CHROOT_BIN\" ] || { echo 'Chroot requires mount, umount and chroot utilities' >&2; exit 126; }")
            appendLine("terminate_namespace_processes() {")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -TERM \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("  for proc_entry in /proc/[0-9]*; do")
            appendLine("    [ -d \"\$proc_entry\" ] || continue")
            appendLine("    pid=\${proc_entry##*/}")
            appendLine("    [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("    namespace_id=\$(\"\$READLINK_BIN\" \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("    [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("    kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("  done")
            appendLine("}")
            appendLine("cleanup() {")
            appendLine("  terminate_namespace_processes")
            appendLine("  rm -f \"\$NAMESPACE_MARKER\"")
            listOf(
                "dev/urandom", "dev/random", "dev/full", "dev/zero", "dev/null",
                "dev/tty", "sdcard", "storage", "opt/zerostudio", "dev/shm", "run", "tmp", "dev/pts", "sys", "proc",
            ).forEach { relative ->
                appendLine("  \"\$UMOUNT_BIN\" \"\$ROOTFS/$relative\" 2>/dev/null || true")
            }
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine("trap 'exit 129' HUP")
            appendLine("trap 'exit 130' INT")
            appendLine("trap 'exit 143' TERM")
            appendLine("mkdir -p \"\$ROOTFS/tmp\" \"\$ROOTFS/run\" \"\$ROOTFS/proc\" \"\$ROOTFS/sys\" \"\$ROOTFS/dev/pts\" \"\$ROOTFS/dev/shm\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t proc -o nosuid,nodev,noexec proc \"\$ROOTFS/proc\"")
            appendLine("\"\$MOUNT_BIN\" -t sysfs -o ro,nosuid,nodev,noexec sysfs \"\$ROOTFS/sys\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=0755,size=32m tmpfs \"\$ROOTFS/run\"")
            appendLine("mkdir -p \"\$ROOTFS/run/lock\" \"\$ROOTFS/run/user/0\" \"\$ROOTFS/run/zerostudio\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=128m tmpfs \"\$ROOTFS/tmp\"")
            appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/pts \"\$ROOTFS/dev/pts\"")
            appendLine("\"\$MOUNT_BIN\" -t tmpfs -o nosuid,nodev,mode=1777,size=64m tmpfs \"\$ROOTFS/dev/shm\"")
            appendLine("DEV_ENV_DIR=${shellQuote(File(rootfs.parentFile?.parentFile?.parentFile, "dev-environment").absolutePath)}")
            appendLine("[ ! -d \"\$DEV_ENV_DIR\" ] || \"\$MOUNT_BIN\" --bind \"\$DEV_ENV_DIR\" \"\$ROOTFS/opt/zerostudio\"")
            appendLine("[ ! -d /sdcard ] || { mkdir -p \"\$ROOTFS/sdcard\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /sdcard \"\$ROOTFS/sdcard\"; }")
            appendLine("[ ! -d /storage ] || { mkdir -p \"\$ROOTFS/storage\"; \"\$MOUNT_BIN\" -o bind,nosuid,nodev,noexec /storage \"\$ROOTFS/storage\"; }")
            listOf("null", "zero", "full", "random", "urandom", "tty").forEach { device ->
                appendLine("[ -e /dev/$device ] || { echo 'Required host device /dev/$device is missing' >&2; exit 126; }")
                appendLine("[ -L \"\$ROOTFS/dev/$device\" ] && { echo 'Rootfs device mount point is a symbolic link: /dev/$device' >&2; exit 126; }")
                appendLine("[ -e \"\$ROOTFS/dev/$device\" ] || : > \"\$ROOTFS/dev/$device\"")
                appendLine("\"\$MOUNT_BIN\" -o bind,nosuid,noexec /dev/$device \"\$ROOTFS/dev/$device\"")
            }
            appendLine("if [ -L \"\$ROOTFS/dev/ptmx\" ]; then")
            appendLine("  PTMX_TARGET=\$(\"\$READLINK_BIN\" \"\$ROOTFS/dev/ptmx\")")
            appendLine("  case \"\$PTMX_TARGET\" in pts/ptmx|/dev/pts/ptmx) ;; *) echo 'Unexpected Rootfs /dev/ptmx symlink' >&2; exit 126 ;; esac")
            appendLine("else rm -f \"\$ROOTFS/dev/ptmx\"; ln -s pts/ptmx \"\$ROOTFS/dev/ptmx\"; fi")
            exports.forEach(::appendLine)
            appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
            appendLine("export TERM=\"\${TERM:-xterm-256color}\" LANG=\"\${LANG:-C.UTF-8}\"")
            appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TMPDIR=/tmp")
            appendLine("unset LD_LIBRARY_PATH")
            appendLine("cd /")
            appendLine("\"\$CHROOT_BIN\" \"\$ROOTFS\" $commandLine")
            appendLine("exit \$?")
        }
    }

    fun hasOrphanedNamespaces(appFilesDirectory: File): Boolean {
        val directory = File(appFilesDirectory, "runtime/chroot/namespaces")
        return directory.listFiles().orEmpty().any { marker ->
            marker.isFile &&
                marker.name.endsWith(".mntns") &&
                runCatching { marker.canonicalPath }.getOrNull() !in activeNamespaceMarkers
        }
    }

    fun drainRecoveredSessionIds(): Set<String> {
        val recovered = recoveredSessionIds.toSet()
        recoveredSessionIds.removeAll(recovered)
        return recovered
    }

    private fun recoverOrphanedNamespaces(su: File, directory: File) {
        directory.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.name.endsWith(".mntns") &&
                    runCatching { it.canonicalPath }.getOrNull() !in activeNamespaceMarkers
            }
            .forEach { marker ->
                cleanupOrphanedNamespace(su, marker)
                recoveredSessionIds.add(marker.name.removeSuffix(".mntns"))
            }
    }

    private fun cleanupOrphanedNamespace(su: File, marker: File) {
        val markerPath = shellQuote(marker.absolutePath)
        val command = buildString {
            appendLine("MARKER=$markerPath")
            appendLine("NAMESPACE_ID=\$(cat \"\$MARKER\" 2>/dev/null || true)")
            appendLine("if [ -z \"\$NAMESPACE_ID\" ]; then rm -f \"\$MARKER\"; exit 0; fi")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  pid=\${proc_entry##*/}")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] || continue")
            appendLine("  kill -KILL \"\$pid\" 2>/dev/null || true")
            appendLine("done")
            appendLine("sleep 1")
            appendLine("for proc_entry in /proc/[0-9]*; do")
            appendLine("  [ -d \"\$proc_entry\" ] || continue")
            appendLine("  namespace_id=\$(readlink \"\$proc_entry/ns/mnt\" 2>/dev/null || true)")
            appendLine("  [ \"\$namespace_id\" = \"\$NAMESPACE_ID\" ] && exit 2")
            appendLine("done")
            appendLine("rm -f \"\$MARKER\"")
        }
        val process = try {
            ProcessBuilder(su.absolutePath, "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Unable to start privileged Chroot namespace cleanup: " + (error.message ?: error.javaClass.simpleName),
            )
        }
        try {
            if (!process.waitFor(NAMESPACE_CLEANUP_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                throw TerminalBackendException.RuntimeUnavailable("Timed out cleaning orphaned Chroot mount namespace")
            }
            val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_CLEANUP_DIAGNOSTIC_CHARS) }.trim()
            if (process.exitValue() != 0 || marker.exists()) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Unable to confirm Chroot namespace cleanup: " + output.ifBlank { "namespace processes remain" },
                )
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw TerminalBackendException.RuntimeUnavailable("Chroot namespace cleanup was interrupted", error)
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private fun shellQuote(value: String): String {
        if ('\u0000' in value) throw TerminalBackendException.InvalidArguments("Shell argument contains a NUL character")
        return "'" + value.replace("'", "'\\''") + "'"
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = android.system.Os.lstat(absolutePath)
        (stat.st_mode and android.system.OsConstants.S_IFMT) == android.system.OsConstants.S_IFLNK
    }.getOrDefault(false)

    private companion object {
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
        val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val NAMESPACE_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val MAX_CLEANUP_DIAGNOSTIC_CHARS = 512
        val HOST_ONLY_ENVIRONMENT_KEYS = setOf(
            "HOME", "PATH", "LD_LIBRARY_PATH", "TMPDIR", "PREFIX", "BIN",
            "TERMIX_PREFIX", "NATIVE_LIB_DIR", "LINKER", "PROOT_LOADER",
            "PROOT_LOADER_32", "PROOT_TMP_DIR", "PROROOT_TMP_DIR",
        )
    }
}
