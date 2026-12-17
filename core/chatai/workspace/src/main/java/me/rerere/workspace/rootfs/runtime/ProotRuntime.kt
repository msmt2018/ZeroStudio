package me.rerere.workspace.rootfs.runtime

import java.io.File

data class ProotLaunchConfig(
    val rootfs: File,
    val prootBinary: File,
    val workingDirectory: String = "/root",
    val binds: List<Pair<String, String>> = listOf("/dev" to "/dev", "/proc" to "/proc", "/sys" to "/sys"),
    val environment: Map<String, String> = emptyMap(),
    val command: List<String> = listOf("/bin/sh", "-l"),
)

class ProotRuntime {
    fun command(config: ProotLaunchConfig): List<String> {
        require(config.rootfs.isDirectory) { "Rootfs does not exist" }
        require(config.prootBinary.isFile && config.prootBinary.canExecute()) { "PRoot binary is unavailable" }
        require(config.workingDirectory.startsWith('/')) { "Guest working directory must be absolute" }
        val args = mutableListOf(config.prootBinary.absolutePath, "--kill-on-exit", "-0", "--link2symlink",
            "-r", config.rootfs.absolutePath, "-w", config.workingDirectory)
        config.binds.forEach { (host, guest) ->
            require(host.isNotBlank() && guest.startsWith('/'))
            args += listOf("-b", "$host:$guest")
        }
        config.environment.forEach { (key, value) ->
            require(key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")))
            args += listOf("-E", "$key=$value")
        }
        args += config.command
        return args
    }
}
