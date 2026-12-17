package me.rerere.workspace.rootfs.bootstrap

import java.io.File

data class RootfsBootstrapResult(val exitCode: Int, val output: String) {
    val successful get() = exitCode == 0
}

interface RootfsBootstrapper {
    fun supports(osRelease: Map<String, String>): Boolean
    fun bootstrapScript(): String
    fun run(rootfs: File, runner: (rootfs: File, script: String) -> RootfsBootstrapResult): RootfsBootstrapResult {
        require(rootfs.isDirectory) { "Rootfs directory does not exist" }
        val osReleaseFile = File(rootfs, "etc/os-release")
        require(osReleaseFile.isFile) { "Rootfs /etc/os-release is missing" }
        val values = osReleaseFile.readLines().mapNotNull { line ->
            val index = line.indexOf('=')
            if (index <= 0) null else line.substring(0, index) to line.substring(index + 1).trim().trim('"')
        }.toMap()
        require(supports(values)) { "Bootstrapper does not support ${values["ID"]}" }
        return runner(rootfs, bootstrapScript())
    }
}
