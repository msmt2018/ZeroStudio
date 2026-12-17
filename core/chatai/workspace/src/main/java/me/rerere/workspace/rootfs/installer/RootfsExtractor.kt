package me.rerere.workspace.rootfs.installer

import java.io.File

fun interface RootfsCommandRunner {
    fun run(command: List<String>, workingDirectory: File, timeoutMillis: Long): RootfsCommandResult
}

data class RootfsCommandResult(val exitCode: Int, val stdout: String = "", val stderr: String = "") {
    val successful: Boolean get() = exitCode == 0
}

class RootfsExtractionException(message: String) : IllegalStateException(message)

/** Extraction is delegated to a caller-supplied runner so Android can use its PRoot linker. */
class RootfsExtractor(
    private val runner: RootfsCommandRunner,
    private val timeoutMillis: Long = 30 * 60 * 1000L,
) {
    fun extract(archive: File, stagingDirectory: File) {
        require(archive.isFile) { "Rootfs archive does not exist: $archive" }
        require(stagingDirectory.mkdirs() || stagingDirectory.isDirectory) {
            "Cannot create staging directory: $stagingDirectory"
        }
        val command = when {
            archive.name.endsWith(".tar.gz") || archive.name.endsWith(".tgz") ->
                listOf("tar", "-xpf", archive.absolutePath, "-C", stagingDirectory.absolutePath)
            archive.name.endsWith(".tar.xz") ->
                listOf("tar", "-xJpf", archive.absolutePath, "-C", stagingDirectory.absolutePath)
            else -> throw RootfsExtractionException("Unsupported archive format: ${archive.name}")
        }
        val result = runner.run(command, stagingDirectory, timeoutMillis)
        if (!result.successful) {
            stagingDirectory.deleteRecursively()
            throw RootfsExtractionException(
                "Rootfs extraction failed (exit ${result.exitCode}): ${result.stderr.ifBlank { result.stdout }}"
            )
        }
    }
}
