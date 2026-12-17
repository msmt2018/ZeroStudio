package com.zerostudio.idea.terminal.rootfs

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zerostudio.idea.utils.Environment
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ARM64 device smoke test for the Debian Bookworm RootFS environment contract.
 *
 * Install Debian 12 Bookworm in Terminal before running this test:
 * ./gradlew :terminal:app:connectedDebugAndroidTest
 *
 * It deliberately exercises one RootFS in both Host and Root modes. It does not
 * download archives or attempt to certify every Linux toolchain.
 */
@RunWith(AndroidJUnit4::class)
class DebianBookwormEnvironmentInstrumentationTest {

    @Test
    fun bookwormHostAndRootSessionsReceiveEnvironmentSnapshot() {
        assumeTrue(
            "This device test targets ARM64 only",
            Build.SUPPORTED_ABIS.contains("arm64-v8a"),
        )

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Environment.init(context.applicationContext)

        val debianVersions = UbuntuRootfsCatalog.supportedVersions
            .filter { it.startsWith("Debian ", ignoreCase = true) }
        assertEquals(
            listOf("Debian 12 Bookworm", "Debian 12 Bookworm Cloud"),
            debianVersions,
        )

        val artifact = checkNotNull(
            UbuntuRootfsCatalog.resolve(
                version = "Debian 12 Bookworm",
                supportedAndroidAbis = arrayOf("arm64-v8a"),
            )
        ) { "Debian Bookworm ARM64 catalog entry is missing" }

        val rootfsDir = File(context.filesDir, artifact.rootfsRelativePath)
        assertTrue(
            "Debian Bookworm is not installed. Install it from Terminal before running this test: ${rootfsDir.absolutePath}",
            RootfsInstaller.isInstalled(context, artifact),
        )
        assertTrue("Debian rootfs must contain /etc/os-release", File(rootfsDir, "etc/os-release").isFile)
        val nonRootHome = File(rootfsDir, "home/zerostudio")
        if (!nonRootHome.isDirectory) assertTrue("Unable to create Debian Host home", nonRootHome.mkdirs())

        val prefix = context.filesDir.parentFile
            ?: throw AssertionError("Unable to resolve Terminal app data prefix")
        val proot = File(prefix, "local/bin/proot")
        assertTrue("Missing PRoot binary: ${proot.absolutePath}", proot.isFile)

        val devEnvironment = File(prefix, "dev-environment")
        assertTrue(
            "Development environment mount point is missing: ${devEnvironment.absolutePath}",
            devEnvironment.isDirectory,
        )

        val environment = linkedMapOf<String, String>()
        Environment.putEnvironment(environment, false)

        val requiredKeys = listOf(
            "PREFIX",
            "HOME",
            "JAVA_HOME",
            "ANDROID_HOME",
            "ANDROID_SDK_ROOT",
            "ANDROID_NDK_HOME",
            "ANDROID_NDK_ROOT",
            "NDK_HOME",
            "CMAKE_HOME",
            "GRADLE_USER_HOME",
            "ANDROIDIDE_TOOLCHAIN_PATH",
            "PATH",
        )
        requiredKeys.forEach { key ->
            val value = environment[key]
            assertFalse("Environment.$key must not be blank", value.isNullOrBlank())
            if (key.endsWith("_HOME") || key == "PREFIX" || key == "ANDROIDIDE_TOOLCHAIN_PATH") {
                assertTrue("Environment.$key must be an absolute path: $value", value!!.startsWith("/"))
            }
        }

        val hostPathDirectories = linkedMapOf(
            "PREFIX_ACCESSIBLE" to Environment.PREFIX,
            "JAVA_HOME_ACCESSIBLE" to Environment.JAVA_HOME,
            "ANDROID_HOME_ACCESSIBLE" to Environment.ANDROID_HOME,
            "ANDROID_NDK_HOME_ACCESSIBLE" to Environment.ANDROID_NDK_HOME,
        )

        val hostSession = runSession(
            context = context,
            prefix = prefix,
            proot = proot,
            rootfsDir = rootfsDir,
            devEnvironment = devEnvironment,
            baseEnvironment = environment,
            rootMode = false,
            marker = "debian-host-session",
            hostPathDirectories = hostPathDirectories,
        )
        val rootSession = runSession(
            context = context,
            prefix = prefix,
            proot = proot,
            rootfsDir = rootfsDir,
            devEnvironment = devEnvironment,
            baseEnvironment = environment,
            rootMode = true,
            marker = "debian-root-session",
            hostPathDirectories = hostPathDirectories,
        )

        assertEquals("Host session must retain its own marker", "debian-host-session", hostSession["ZERO_SESSION_MARKER"])
        assertEquals("Root session must retain its own marker", "debian-root-session", rootSession["ZERO_SESSION_MARKER"])
        assertFalse("Host session environment leaked into Root session", rootSession.values.contains("debian-host-session"))
        assertFalse("Root session environment leaked into Host session", hostSession.values.contains("debian-root-session"))
    }

    private fun runSession(
        context: android.content.Context,
        prefix: File,
        proot: File,
        rootfsDir: File,
        devEnvironment: File,
        baseEnvironment: Map<String, String>,
        rootMode: Boolean,
        marker: String,
        hostPathDirectories: Map<String, File>,
    ): Map<String, String> {
        val sessionId = if (rootMode) "device-test-root" else "device-test-host"
        val guestEnvironmentPath = "/opt/zerostudio/env.d/sessions/$sessionId.sh"
        val sessionEnvironmentFile = File(devEnvironment, "env.d/sessions/$sessionId.sh")
        assertTrue(
            "Unable to create per-session environment directory",
            sessionEnvironmentFile.parentFile?.mkdirs() == true || sessionEnvironmentFile.parentFile?.isDirectory == true,
        )

        val sessionEnvironment = baseEnvironment.toMutableMap().apply {
            put("TERMIX_ENV_FILE", guestEnvironmentPath)
            put("TERMIX_ROOTFS_ROOT", if (rootMode) "1" else "0")
            put("TERMIX_ROOTFS_HOME", if (rootMode) "/root" else "/home/zerostudio")
            put("ZERO_SESSION_MARKER", marker)
        }
        sessionEnvironmentFile.writeText(buildEnvironmentSnapshot(sessionEnvironment))

        val sessionTmp = File(prefix, "tmp/debian-device-test/$sessionId").apply { mkdirs() }
        val command = buildList {
            add("/system/bin/linker64")
            add(proot.absolutePath)
            add("--kill-on-exit")
            add("--link2symlink")
            add("-r")
            add(rootfsDir.absolutePath)
            add("-w")
            add(if (rootMode) "/root" else "/home/zerostudio")
            if (rootMode) add("-0")
            addAll(listOf("-b", "/dev", "-b", "/proc", "-b", "/sys", "-b", "/data"))
            addAll(listOf("-b", "${devEnvironment.absolutePath}:/opt/zerostudio"))
            addAll(listOf("-E", "LD_LIBRARY_PATH="))
            add("/bin/sh")
            add("-c")
            add(
                """
                . "$TERMIX_ENV_FILE"
                . /etc/os-release
                printf 'ROOTFS_ID=%s\n' "$ID"
                printf 'ROOTFS_CODENAME=%s\n' "$VERSION_CODENAME"
                printf 'SESSION_UID=%s\n' "$(id -u)"
                printf 'GLIBC_VERSION=%s\n' "$(getconf GNU_LIBC_VERSION)"
                printf 'PREFIX_ACCESSIBLE=%s\n' "$(test -d "$PREFIX" && echo yes || echo no)"
                printf 'JAVA_HOME_ACCESSIBLE=%s\n' "$(test -d "$JAVA_HOME" && echo yes || echo no)"
                printf 'ANDROID_HOME_ACCESSIBLE=%s\n' "$(test -d "$ANDROID_HOME" && echo yes || echo no)"
                printf 'ANDROID_NDK_HOME_ACCESSIBLE=%s\n' "$(test -d "$ANDROID_NDK_HOME" && echo yes || echo no)"
                exec /usr/bin/env
                """.trimIndent(),
            )
        }

        val process = ProcessBuilder(command)
            .directory(prefix)
            .redirectErrorStream(true)
            .apply {
                environment().clear()
                environment()["LD_LIBRARY_PATH"] =
                    "${context.filesDir.absolutePath}:${File(prefix, "local/lib").absolutePath}"
                environment()["PROOT_TMP_DIR"] = sessionTmp.absolutePath
                environment()["TERMIX_ENV_FILE"] = guestEnvironmentPath
                environment()["TERM"] = "xterm-256color"
                environment()["LANG"] = "C.UTF-8"
                environment()["PATH"] = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
            }
            .start()

        val finished = process.waitFor(45, TimeUnit.SECONDS)
        if (!finished) {
            process.destroy()
            if (process.isAlive) process.destroyForcibly()
            throw AssertionError("Debian ${if (rootMode) "Root" else "Host"} PRoot session timed out")
        }

        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertEquals(
            "Debian ${if (rootMode) "Root" else "Host"} session failed:\n$output",
            0,
            process.exitValue(),
        )

        val values = output.lineSequence()
            .mapNotNull { line ->
                val separator = line.indexOf('=')
                if (separator <= 0) null else line.substring(0, separator) to line.substring(separator + 1)
            }
            .toMap()

        assertEquals("debian", values["ROOTFS_ID"])
        assertEquals("bookworm", values["ROOTFS_CODENAME"])
        assertTrue("Guest must use glibc, not Android Bionic", values["GLIBC_VERSION"]?.startsWith("glibc ") == true)
        assertFalse("Guest uid must be returned", values["SESSION_UID"].isNullOrBlank())
        if (rootMode) {
            assertEquals("Root mode must map the guest uid to 0", "0", values["SESSION_UID"])
        } else {
            assertFalse("Host mode must not map the guest uid to 0", values["SESSION_UID"] == "0")
        }
        assertEquals(marker, values["ZERO_SESSION_MARKER"])
        assertEquals(if (rootMode) "/root" else "/home/zerostudio", values["HOME"])
        assertEquals("/tmp", values["TMPDIR"])
        assertFalse("Android host LD_LIBRARY_PATH leaked into guest", values.containsKey("LD_LIBRARY_PATH"))

        val guestPath = values["PATH"].orEmpty()
        assertFalse("Android /system/bin must not be present in guest PATH", guestPath.split(':').contains("/system/bin"))
        assertFalse("Android /vendor/bin must not be present in guest PATH", guestPath.split(':').contains("/vendor/bin"))

        requiredEnvironmentKeys().forEach { key ->
            if (key !in setOf("HOME", "PATH")) {
                assertEquals("Environment variable $key did not reach Debian guest", baseEnvironment[key], values[key])
            }
        }

        hostPathDirectories.forEach { (key, hostDirectory) ->
            assertEquals(
                "Guest path visibility mismatch for ${hostDirectory.absolutePath}",
                hostDirectory.isDirectory,
                values[key] == "yes",
            )
        }

        sessionEnvironmentFile.delete()
        sessionTmp.deleteRecursively()
        return values
    }

    private fun buildEnvironmentSnapshot(environment: Map<String, String>): String = buildString {
        environment.forEach { (name, value) ->
            if (!name.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) return@forEach
            if (name in setOf("HOME", "TMPDIR", "LD_LIBRARY_PATH", "PATH")) return@forEach
            append("export ").append(name).append("='")
                .append(value.replace("'", "'\"'\"'"))
                .appendLine("'")
        }
        appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
        appendLine("export TMPDIR=/tmp")
        appendLine("unset LD_LIBRARY_PATH")
        appendLine("PATH=\"/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:\${ANDROIDIDE_TOOLCHAIN_PATH:-}\"")
        appendLine("export PATH")
    }

    private fun requiredEnvironmentKeys(): List<String> = listOf(
        "PREFIX",
        "JAVA_HOME",
        "ANDROID_HOME",
        "ANDROID_SDK_ROOT",
        "ANDROID_NDK_HOME",
        "ANDROID_NDK_ROOT",
        "NDK_HOME",
        "CMAKE_HOME",
        "GRADLE_USER_HOME",
        "ANDROIDIDE_TOOLCHAIN_PATH",
    )
}
