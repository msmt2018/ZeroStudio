package com.zerostudio.idea.repository.materials

import com.zerostudio.decompile.api.DecompileRequest
import com.zerostudio.decompile.api.DecompilerEngine
import com.zerostudio.decompile.api.DecompilerEngines
import com.zerostudio.decompile.api.JavaDecompiler
import java.io.File

/** App-level engine composition. All work is synchronous and must run off the main thread. */
internal object JavaDecompilerRuntime {
    private val decompiler: JavaDecompiler by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        JavaDecompiler().apply {
            // Reflection keeps the host independent from the selected Fernflower/Vineflower
            // implementation. Exactly one of those providers is packaged in the APK.
            registerIfPresent("com.zerostudio.decompile.vineflower.VineflowerEngine")
            registerIfPresent("com.zerostudio.decompile.fernflower.FernflowerEngine")
            registerIfPresent("com.zerostudio.decompile.jadx.JadxEngine")
            registerIfPresent("com.zerostudio.decompile.cfr.CfrEngine")

            val preferred = when {
                isEngineAvailable(DecompilerEngines.VINEFLOWER) -> DecompilerEngines.VINEFLOWER
                isEngineAvailable(DecompilerEngines.FERNFLOWER) -> DecompilerEngines.FERNFLOWER
                isEngineAvailable(DecompilerEngines.CFR) -> DecompilerEngines.CFR
                else -> DecompilerEngines.JADX
            }
            setDefaultEngine(preferred)
        }
    }

    fun isEngineAvailable(engineId: String): Boolean = decompiler.isEngineAvailable(engineId)

    fun getDefaultEngine(): String = decompiler.defaultEngine

    private fun JavaDecompiler.registerIfPresent(className: String) {
        runCatching {
            val type = Class.forName(className)
            type.getDeclaredConstructor().newInstance() as DecompilerEngine
        }.getOrNull()?.let { engine -> this.registerEngine(engine) }
    }

    fun decompile(bytes: ByteArray, entryName: String, selectedEngine: String): Pair<String, String>? {
        val input = File.createTempFile("zerostudio_decompile_", ".class")
        val output = File(input.parentFile, input.nameWithoutExtension + "_out")
        return try {
            input.writeBytes(bytes)
            output.mkdirs()
            val builder = DecompileRequest.builder(input, output)
            val explicitEngine = when (selectedEngine) {
                "", DecompilerEngines.VINEFLOWER -> null
                DecompilerEngines.FERNFLOWER ->
                    if (decompiler.isEngineAvailable(DecompilerEngines.FERNFLOWER)) {
                        DecompilerEngines.FERNFLOWER
                    } else null
                else -> selectedEngine
            }
            if (explicitEngine != null) builder.engine(explicitEngine)
            val result = decompiler.decompile(builder.build())
            output.walkTopDown()
                .firstOrNull { it.isFile && it.extension.equals("java", ignoreCase = true) }
                ?.readText(Charsets.UTF_8)
                ?.let { source -> result.engineId to source }
        } finally {
            input.delete()
            output.deleteRecursively()
        }
    }
}
