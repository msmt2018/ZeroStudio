package com.zerostudio.idea.repository.materials

import com.zerostudio.decompile.api.DecompileRequest
import com.zerostudio.decompile.api.DecompilerEngines
import com.zerostudio.decompile.api.JavaDecompiler
import com.zerostudio.decompile.cfr.CfrEngine
import com.zerostudio.decompile.jadx.JadxEngine
import com.zerostudio.decompile.vineflower.VineflowerEngine
import java.io.File

/** App-level engine composition. All work is synchronous and must run off the main thread. */
internal object JavaDecompilerRuntime {
    private val decompiler: JavaDecompiler by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        JavaDecompiler().apply {
            registerEngine(VineflowerEngine())
            registerEngine(JadxEngine())
            registerEngine(CfrEngine())
            setDefaultEngine(DecompilerEngines.VINEFLOWER)
        }
    }

    fun decompile(bytes: ByteArray, entryName: String, selectedEngine: String): String? {
        val suffix = if (entryName.endsWith(".class")) ".class" else ".class"
        val input = File.createTempFile("zerostudio_decompile_", suffix)
        val output = File(input.parentFile, input.nameWithoutExtension + "_out")
        return try {
            input.writeBytes(bytes)
            output.mkdirs()
            val builder = DecompileRequest.builder(input, output)
            // Keep Vineflower as the preferred default. Its provider may reject an older ART
            // runtime, in which case JavaDecompiler selects the registered compatible fallback.
            if (selectedEngine.isNotBlank() && selectedEngine != DecompilerEngines.VINEFLOWER) {
                builder.engine(selectedEngine)
            }
            decompiler.decompile(builder.build())
            output.walkTopDown()
                .firstOrNull { it.isFile && it.extension.equals("java", ignoreCase = true) }
                ?.readText(Charsets.UTF_8)
        } finally {
            input.delete()
            output.deleteRecursively()
        }
    }
}
