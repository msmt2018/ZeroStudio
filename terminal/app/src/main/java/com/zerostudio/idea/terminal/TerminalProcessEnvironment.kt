package com.zerostudio.idea.terminal

import android.content.Context
import com.zerostudio.idea.utils.Environment
import java.io.File
import java.util.LinkedHashMap
import java.util.LinkedHashSet

/**
 * Builds the Android-host process environment used by terminal sessions and
 * Rootfs bootstrap processes.
 *
 * Environment owns IDE toolchain paths. Terminal-specific callers must still
 * override HOME, TMPDIR and LD_LIBRARY_PATH for the process they are launching.
 * In particular, the IDE's generic LD_LIBRARY_PATH must never leak into a
 * glibc guest; PRoot/PROROOT launchers provide their own host-library path.
 */
internal object TerminalProcessEnvironment {
    private val androidRuntimeVariables = arrayOf(
        "ANDROID_ASSETS",
        "ANDROID_DATA",
        "ANDROID_ROOT",
        "ANDROID_STORAGE",
        "ANDROID_RUNTIME_ROOT",
        "ANDROID_ART_ROOT",
        "ANDROID_I18N_ROOT",
        "ANDROID_TZDATA_ROOT",
        "BOOTCLASSPATH",
        "DEX2OATBOOTCLASSPATH",
        "SYSTEMSERVERCLASSPATH",
        "EXTERNAL_STORAGE",
        "ASEC_MOUNTPOINT",
        "LOOP_MOUNTPOINT",
    )

    fun create(context: Context): LinkedHashMap<String, String> {
        Environment.init(context.applicationContext)
        val environment = LinkedHashMap<String, String>()
        Environment.putEnvironment(environment, false)

        androidRuntimeVariables.forEach { name ->
            System.getenv(name)?.takeIf(String::isNotBlank)?.let { environment[name] = it }
        }

        // The generic IDE environment points at IDE/JDK libraries. Runtime
        // owners set a narrower value for PRoot, PROROOT or Android processes.
        environment.remove("LD_LIBRARY_PATH")
        environment["PATH"] = buildPath(
            System.getenv("PATH"),
            "/sbin",
            Environment.BIN_DIR.absolutePath,
            File(Environment.JAVA_HOME, "bin").absolutePath,
            File(Environment.ANDROID_HOME, "cmdline-tools/latest/bin").absolutePath,
            File(Environment.ANDROID_HOME, "platform-tools").absolutePath,
            Environment.CMAKE_BIN.absolutePath,
            Environment.PROTOC_BIN.absolutePath,
        )
        return environment
    }

    fun buildPath(vararg values: String?): String =
        LinkedHashSet<String>().apply {
            values.asSequence()
                .filterNotNull()
                .flatMap { it.split(':').asSequence() }
                .map(String::trim)
                .filter(String::isNotEmpty)
                .forEach(::add)
        }.joinToString(":")

    /** Merge KEY=value assignments without creating duplicate environment keys. */
    fun putAssignments(target: MutableMap<String, String>, assignments: Iterable<String>) {
        assignments.forEach { assignment ->
            val separator = assignment.indexOf('=')
            if (separator <= 0) return@forEach
            val name = assignment.substring(0, separator)
            if (name.any { it.isWhitespace() || it == '=' }) return@forEach
            target[name] = assignment.substring(separator + 1)
        }
    }
}
