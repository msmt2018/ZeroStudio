package com.zerostudio.idea.terminal.runtime.backend.proroot

import android.content.Context
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Installer for the proprietary, arm64-only proroot runtime.
 *
 * The verified binaries are packaged by the Gradle download task from the
 * upstream v1.2.8 release. They are copied out of nativeLibraryDir because
 * the launcher must be executed as a regular app-private file.
 */
object RuntimeProRootInstaller {
    const val RELEASE = "v1.2.8"

    private val sha256 = linkedMapOf(
        "libproroot.so" to "a4e74d75b66cdc02b080adfe863dbf9951c3b30610d77beddc95488d5fe5de01",
        "libproroot-runtime.so" to "8c47a0a7db32d84c179ebb5bf3640f655a3181860ece5886ae44d92858730c34",
        "libproroot-bridge.so" to "1c5bc9537a270e8bf8b1c70222813f57b60b828bfb5503ddf8fe37685092de2f",
        "libproroot-linker.so" to "51a0ec5bfed00e572a0de09e22d9057e2befc386b78e426613d3e0ab03f4ecee",
        "libproroot-stub-loader.so" to "06c6624db3bdc45b9ced151cd781df439a37b47731d244b93e9d6a58cd48cde0",
    )

    fun isSupported(): Boolean =
        Build.VERSION.SDK_INT >= 26 && Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }

    fun verifyPackage(context: Context) {
        check(isSupported()) { "proroot requires Android 8.0+ on arm64-v8a" }
        val sourceDirectory = File(context.applicationInfo.nativeLibraryDir)
        sha256.forEach { (name, expected) ->
            val source = File(sourceDirectory, name)
            check(source.isFile && digest(source) == expected) {
                "Packaged PRORoot component is missing or has an invalid SHA-256 digest: $name"
            }
        }
    }

    fun installFromPackage(context: Context): File {
        verifyPackage(context)
        check(isSupported()) { "proroot requires Android 8.0+ on arm64-v8a" }
        val sourceDir = File(context.applicationInfo.nativeLibraryDir)
        val targetDir = File(context.filesDir, "runtime/proroot/$RELEASE")
        check(targetDir.exists() || targetDir.mkdirs()) {
            "Unable to create proroot runtime directory"
        }

        sha256.forEach { (name, expected) ->
            val source = File(sourceDir, name)
            check(source.isFile) { "Packaged proroot component is missing: $name" }
            val target = File(targetDir, name)
            if (!target.isFile || digest(target) != expected) {
                val temporary = File(targetDir, "$name.tmp")
                source.inputStream().buffered().use { input ->
                    temporary.outputStream().buffered().use { output -> input.copyTo(output) }
                }
                check(digest(temporary) == expected) { "proroot SHA-256 verification failed: $name" }
                check(temporary.renameTo(target) || temporary.copyTo(target, overwrite = true).exists()) {
                    "Unable to activate proroot component: $name"
                }
                temporary.delete()
            }
            check(target.setExecutable(true, true) || target.canExecute()) {
                "Unable to mark proroot component executable: $name"
            }
        }

        val launcher = File(targetDir, "libproroot.so")
        check(launcher.canExecute() && digest(launcher) == sha256.getValue("libproroot.so")) {
            "proroot launcher validation failed"
        }
        return launcher
    }

    fun runtimeDirectory(context: Context): File =
        File(context.filesDir, "runtime/proroot/$RELEASE")

    private fun digest(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                md.update(buffer, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
