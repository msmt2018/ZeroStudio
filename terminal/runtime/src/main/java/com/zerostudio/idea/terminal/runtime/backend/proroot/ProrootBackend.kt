package com.zerostudio.idea.terminal.runtime.backend.proroot

import com.zerostudio.idea.terminal.runtime.backend.api.BackendLaunchPlan
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsExecutionBackend
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendCapabilities
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.api.requireRootfsArgument
import com.zerostudio.idea.terminal.runtime.backend.api.validateBase
import java.io.File

class ProrootBackend(
    private val runtimeVersion: String = DEFAULT_RUNTIME_VERSION,
) : RootfsExecutionBackend {
    override val id = TerminalBackendId.PROROOT
    override val capabilities = TerminalBackendCapabilities(
        requiresRoot = false,
        supportsInteractiveSessions = true,
        supportsRootfsMounts = true,
    )

    override fun createLaunchPlan(request: RootfsBackendLaunchRequest): BackendLaunchPlan {
        request.validateBase()
        request.requireRootfsArgument()
        if (!runtimeVersion.matches(Regex("[A-Za-z0-9._-]{1,64}"))) {
            throw TerminalBackendException.RuntimeUnavailable("Invalid PRORoot runtime version")
        }

        val appFiles = canonicalDirectory(request.appFilesDirectory, "Application files directory")
        val runtimeDirectory = canonicalDirectory(
            File(appFiles, "runtime/proroot/$runtimeVersion"),
            "PRORoot runtime directory",
        )
        val executable = runCatching { File(runtimeDirectory, PROROOT_BINARY_NAME).canonicalFile }.getOrElse {
            throw TerminalBackendException.RuntimeUnavailable("PRORoot executable path cannot be resolved")
        }
        if (!executable.path.startsWith(runtimeDirectory.path + File.separator) ||
            !executable.isFile ||
            !executable.canExecute()
        ) {
            throw TerminalBackendException.RuntimeUnavailable("PRORoot runtime is missing or not executable: $executable")
        }

        val temporaryDirectory = File(appFiles, "runtime/tmp/proroot").apply { mkdirs() }
        if (!temporaryDirectory.isDirectory || !temporaryDirectory.canWrite()) {
            throw TerminalBackendException.RuntimeUnavailable("Unable to prepare PRORoot temporary directory")
        }

        val environment = request.environment.filterNot {
            it.substringBefore('=') == "PROROOT_TMP_DIR"
        } + "PROROOT_TMP_DIR=${temporaryDirectory.canonicalPath}"

        return BackendLaunchPlan(
            backendId = id,
            executable = executable,
            arguments = request.arguments.toList(),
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

    private fun canonicalWorkingDirectory(directory: File): File {
        val canonical = runCatching { directory.canonicalFile }.getOrElse {
            throw TerminalBackendException.InvalidArguments("Working directory cannot be resolved")
        }
        if (!canonical.isDirectory) throw TerminalBackendException.InvalidArguments("Working directory does not exist: $canonical")
        return canonical
    }

    private companion object {
        const val DEFAULT_RUNTIME_VERSION = "v1.2.8"
        const val PROROOT_BINARY_NAME = "libproroot.so"
    }
}
