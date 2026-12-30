package com.zerostudio.idea.terminal.runtime.service

import android.content.Context
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException
import java.io.File

internal object BackendLauncherAssets {
    fun ensureInstalled(context: Context, backendId: TerminalBackendId): File {
        val relativeAsset = when (backendId) {
            TerminalBackendId.PROOT -> "backend/proot/start-rootfs.sh"
            TerminalBackendId.PROROOT -> "backend/proroot/start-rootfs.sh"
            TerminalBackendId.UPROOT -> throw TerminalBackendException.InvalidArguments("uProot is launched directly from nativeLibraryDir")
            TerminalBackendId.CHROOT -> throw IllegalArgumentException("Chroot does not use a host launcher asset")
        }
        val targetDirectory = File(context.filesDir, "runtime/backend/${backendId.persistedValue}")
        check(targetDirectory.exists() || targetDirectory.mkdirs()) {
            "Unable to create backend launcher directory: $targetDirectory"
        }
        val target = File(targetDirectory, "start-rootfs.sh").canonicalFile
        check(target.path.startsWith(targetDirectory.canonicalPath + File.separator)) {
            "Backend launcher path escaped its private directory"
        }

        val assetBytes = context.assets.open(relativeAsset).use { it.readBytes() }
        val currentMatches = target.isFile && runCatching { target.readBytes().contentEquals(assetBytes) }.getOrDefault(false)
        if (!currentMatches) {
            val temporary = File(targetDirectory, "start-rootfs.sh.tmp")
            temporary.writeBytes(assetBytes)
            check(temporary.renameTo(target) || runCatching {
                target.writeBytes(assetBytes)
                temporary.delete()
                true
            }.getOrDefault(false)) {
                "Unable to atomically install backend launcher: $target"
            }
        }
        check(target.setReadable(true, true) && target.setExecutable(true, true)) {
            "Unable to set backend launcher permissions: $target"
        }
        return target
    }
}
