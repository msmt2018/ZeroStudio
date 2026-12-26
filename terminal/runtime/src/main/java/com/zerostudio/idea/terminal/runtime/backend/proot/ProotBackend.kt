package com.zerostudio.idea.terminal.runtime.backend.proot

import com.zerostudio.idea.terminal.runtime.backend.api.BackendLaunchPlan
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsExecutionBackend
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendCapabilities
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.api.requireRootfsArgument
import com.zerostudio.idea.terminal.runtime.backend.api.validateBase
import java.io.File

class ProotBackend : RootfsExecutionBackend {
    override val id = TerminalBackendId.PROOT
    override val capabilities = TerminalBackendCapabilities(
        requiresRoot = false,
        supportsInteractiveSessions = true,
        supportsRootfsMounts = true,
    )

    override fun createLaunchPlan(request: RootfsBackendLaunchRequest): BackendLaunchPlan {
        request.validateBase()
        request.requireRootfsArgument()

        val nativeDirectory = canonicalDirectory(request.nativeLibraryDirectory, "Native library directory")
        val executable = canonicalFile(File(nativeDirectory, PROOT_BINARY_NAME), nativeDirectory)
        if (!executable.isFile || !executable.canRead()) {
            throw TerminalBackendException.RuntimeUnavailable("Bundled terminal:proot is missing or unreadable: $executable")
        }

        val linker = if (File(LINKER_64).isFile) File(LINKER_64) else File(LINKER_32)
        if (!linker.isFile || !linker.canExecute()) {
            throw TerminalBackendException.RuntimeUnavailable("Android system linker is unavailable")
        }

        val appFiles = canonicalDirectory(request.appFilesDirectory, "Application files directory")
        val prootTmp = File(appFiles, "runtime/tmp/proot").apply { mkdirs() }
        if (!prootTmp.isDirectory || !prootTmp.canWrite()) {
            throw TerminalBackendException.RuntimeUnavailable("Unable to prepare PRoot temporary directory: $prootTmp")
        }

        val environment = request.environment.filterNot {
            it.substringBefore('=') == "LD_LIBRARY_PATH" ||
                it.substringBefore('=') == "PROOT_TMP_DIR"
        } + "PROOT_TMP_DIR=${prootTmp.canonicalPath}"

        return BackendLaunchPlan(
            backendId = id,
            executable = linker.canonicalFile,
            arguments = listOf(executable.canonicalPath, "--kill-on-exit") + request.arguments,
            environment = environment,
            workingDirectory = canonicalWorkingDirectory(request.workingDirectory),
        )
    }

    private fun canonicalDirectory(directory: File, label: String): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.RuntimeUnavailable("$label cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.RuntimeUnavailable("$label does not exist: $canonical")
        return canonical
    }

    private fun canonicalFile(file: File, parent: File): File {
        val canonical = runCatching { file.canonicalFile }.getOrElse {
            throw TerminalBackendException.RuntimeUnavailable("PRoot executable path cannot be resolved")
        }
        if (!canonical.path.startsWith(parent.path + File.separator)) {
            throw TerminalBackendException.RuntimeUnavailable("PRoot executable escaped the native library directory")
        }
        return canonical
    }

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private companion object {
        const val PROOT_BINARY_NAME = "libproot.so"
        const val LINKER_64 = "/system/bin/linker64"
        const val LINKER_32 = "/system/bin/linker"
    }
}
