/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.zerostudio.idea.repository.materials

import com.android.tools.smali.baksmali.Baksmali
import com.android.tools.smali.baksmali.BaksmaliOptions
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.zerostudio.idea.preferences.internal.GeneralPreferences
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipFile

/**
 * Decompilation service backed by the in-process engine adapters in the `decompile/` Gradle
 * modules. Java bytecode is routed through the shared JavaDecompiler API; smali output continues
 * to use baksmali. Vineflower is the preferred Java engine, with runtime-aware fallback to CFR on
 * older ART releases and JADX for DEX/APK-family inputs.
 *
 * Calls are blocking and must run on a background dispatcher. Results are cached on disk under
 * the app's temporary directory.
 *
 * @author android_zero
 */
internal object ClassDecompilerService {

  private val cacheDir: File by lazy {
    File(System.getProperty("java.io.tmpdir"), "materials-decompiled-cache").apply { mkdirs() }
  }

  /**
   * Produce a Java source rendering of the class entry. The result is written
   * to the cache directory and re-used on subsequent calls for the same
   * (archive, entry) tuple.
   *
   * @param target Description of the class entry to decompile.
   * @param onProgress Optional progress callback. Invoked from the caller's thread.
   */
  fun decompileToJava(target: ClassEntryTarget, onProgress: ((String) -> Unit)? = null): File {
    onProgress?.invoke("Loading class bytes…")
    val cached = cachedFile(target, "java")
    if (cached.exists() && cached.length() > 0) return cached
    val bytes =
        readEntryBytes(target)
            ?: error("Could not read ${target.entryName} from ${target.archive.name}")
    val engine = preferredJavaEngine()
    onProgress?.invoke("Decompiling with $engine…")

    val source =
        runCatching {
              // Try the real engine first. If it fails for any reason (missing
              // class, version mismatch, ...), fall back to the in-house reader.
              JavaDecompilerRuntime.decompile(bytes, target.entryName, engine)
            }
            .getOrNull()
            ?.let { decompiled ->
              // Always annotate the output with the engine name so the user
              // can tell at a glance which engine produced it.
              "// Decompiled by $engine\n" + decompiled
            }
            ?: run {
              // Real engine failed or returned null. Use the structural reader
              // so the user still sees something useful.
              val model =
                  ClassFileAnalyzer.read(bytes)
                      ?: error(
                          "Neither the $engine decompiler nor the built-in reader could parse " +
                              target.entryName,
                      )
              "/* Real engine '$engine' unavailable for this class; " +
                  "falling back to built-in structural reader. */\n\n" +
                  ClassFileAnalyzer.renderJava(model, engine)
            }

    onProgress?.invoke("Writing source to cache…")
    FileOutputStream(cached).use { it.write(source.toByteArray(Charsets.UTF_8)) }
    return cached
  }

  /**
   * Produce a smali rendering of the class entry. The result is written to the
   * cache directory and re-used on subsequent calls.
   *
   * For `.class` files (i.e. raw JVM bytecode) the class file is first parsed
   * by the in-house reader to obtain the structural information needed to
   * produce a smali-style listing. For `.dex` or archive entries that already
   * contain Dalvik bytecode (e.g. `classes.dex` inside a jar/apk), the
   * baksmali disassembler is used directly.
   */
  fun decompileToSmali(target: ClassEntryTarget, onProgress: ((String) -> Unit)? = null): File {
    onProgress?.invoke("Loading class bytes…")
    val cached = cachedFile(target, "smali")
    if (cached.exists() && cached.length() > 0) return cached
    val bytes =
        readEntryBytes(target)
            ?: error("Could not read ${target.entryName} from ${target.archive.name}")
    onProgress?.invoke("Disassembling with baksmali…")
    val smali =
        runCatching { BaksmaliDecompiler.disassemble(bytes, target.entryName, target.archive) }
            .getOrElse { dexErr ->
              // Fall back to a JVM bytecode disassembly so the user gets a usable
              // listing even if the bytes are not a Dalvik dex.
              val model = ClassFileAnalyzer.read(bytes)
              if (model != null) {
                "/* baksmali failed (${dexErr.message}); falling back to JVM bytecode listing. */\n" +
                    ClassFileAnalyzer.renderSmali(model)
              } else {
                throw dexErr
              }
            }
    onProgress?.invoke("Writing disassembly to cache…")
    FileOutputStream(cached).use { it.write(smali.toByteArray(Charsets.UTF_8)) }
    return cached
  }

  /**
   * Extracts [target.entryName] from [target.archive] to a temporary file.
   * Used for non-class entries inside archives that the user wants to open
   * as-is.
   */
  fun extractToTemp(target: ClassEntryTarget): File {
    ZipFile(target.archive).use { zip ->
      val entry =
          zip.getEntry(target.entryName)
              ?: error("Entry ${target.entryName} not found inside ${target.archive.name}")
      val out = File.createTempFile("material_", "_" + target.entryName.substringAfterLast('/'))
      zip.getInputStream(entry).use { input ->
        out.outputStream().use { input.copyTo(it) }
      }
      return out
    }
  }

  private fun readEntryBytes(target: ClassEntryTarget): ByteArray? =
      ZipFile(target.archive).use { zip ->
        val entry = zip.getEntry(target.entryName) ?: return@use null
        zip.getInputStream(entry).use { it.readBytes() }
      }

  /** Returns the user's preferred in-process Java decompiler. Defaults to Vineflower. */
  private fun preferredJavaEngine(): String {
    val raw = GeneralPreferences.decompilerEngine.trim().lowercase()
    return when (raw) {
      "", "vineflower" -> "vineflower"
      "fernflower" -> "fernflower"
      "jadx", "cfr" -> raw
      else -> "vineflower"
    }
  }

  private fun cachedFile(target: ClassEntryTarget, extension: String): File {
    val key = (target.archive.absolutePath + "!" + target.entryName).hashCode().toString(16)
    val name =
        "${target.archive.nameWithoutExtension}_${target.entryName.replace('/', '_')}.$extension"
    val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(200)
    return File(cacheDir, "${key}_$safeName")
  }
}

/**
 * Reflection-based bridge to the external decompiler libraries. The bridge
 * intentionally avoids `import`ing the engine types so this file still
 * compiles when the libraries aren't on the classpath (the build may not have
 * been able to resolve them yet, or the API may have changed).
 */
private object BaksmaliDecompiler {

  fun disassemble(bytes: ByteArray, entryName: String, archive: File): String {
    // Try to parse the bytes as a Dalvik dex. If it isn't a dex, throw a
    // descriptive error so the caller can fall back to the JVM disassembler.
    val dex = try {
      DexBackedDexFile(Opcodes.forApi(35), bytes)
    } catch (e: Throwable) {
      throw IllegalArgumentException(
          "Entry $entryName inside ${archive.name} is not a valid Dalvik dex file",
          e,
      )
    }
    val classes = dex.classes
    if (classes.isEmpty()) error("Dex file $entryName has no classes")
    val options = BaksmaliOptions().apply {
      // Register-aware smali: emit the actual register count instead of a
      // generic .registers 0 placeholder.
      debugInfo = true
      apiLevel = 35
    }
    val targetClass = pickTargetClass(classes, entryName) ?: classes.first()

    // The 3-arg `Baksmali.disassembleClass(...)` overload is private in
    // baksmali 3.0.9 (and Kotlin would otherwise resolve to the wrong
    // overload). The only public single-call surface is
    // `Baksmali.disassembleDexFile(...)`, which writes every class of the
    // dex as a separate `.smali` file into the given directory. We dump to
    // a temp directory, read the file that matches the requested class, and
    // clean up afterwards.
    val outDir = Files.createTempDirectory(
        File(System.getProperty("java.io.tmpdir")).toPath(),
        "baksmali-",
    ).toFile()
    try {
      Baksmali.disassembleDexFile(dex, outDir, options.apiLevel, options)
      val smaliFile = locateSmaliFile(outDir, targetClass.type)
      if (smaliFile != null) {
        return smaliFile.readText(Charsets.UTF_8)
      }
      // Fallback: if baksmali mangled the filename (e.g. for Windows reserved
      // names) and the expected path is missing, fall back to the first
      // .smali file the disassembler produced.
      outDir
          .walkTopDown()
          .firstOrNull { it.isFile && it.extension == "smali" }
          ?.let { return it.readText(Charsets.UTF_8) }
      error(
          "Baksmali did not produce a smali file for ${targetClass.type} " +
              "in $outDir"
      )
    } finally {
      outDir.deleteRecursively()
    }
  }

  /**
   * Convert a Dalvik type descriptor to the relative path used by baksmali's
   * default file layout. `Lcom/example/Foo;` becomes `com/example/Foo.smali`;
   * the leading `L` and trailing `;` are dropped and inner classes keep the
   * `$Inner` segment.
   */
  private fun smaliRelativePath(type: String): String {
    val stripped = type.removePrefix("L").removeSuffix(";")
    return "$stripped.smali"
  }

  private fun locateSmaliFile(outDir: File, type: String): File? {
    val expected = File(outDir, smaliRelativePath(type))
    if (expected.isFile) return expected
    // Baksmali may shorten paths that exceed the filesystem limit or replace
    // Windows-reserved names. Look for a case-insensitive suffix match.
    val suffix = "/" + smaliRelativePath(type)
    return outDir.walkTopDown().firstOrNull {
      it.isFile &&
          it.extension.equals("smali", ignoreCase = true) &&
          it.absolutePath.endsWith(suffix, ignoreCase = true)
    }
  }

  /**
   * Pick the class that best matches the user's request. If the user clicked
   * `com/foo/Bar.class` we look for a class with the corresponding type
   * `Lcom/foo/Bar;`. If we can't find a match we return null so the caller
   * can use the first class as a sensible default.
   */
  private fun pickTargetClass(classes: Iterable<ClassDef>, entryName: String): ClassDef? {
    val targetType = "L" + entryName.removeSuffix(".class") + ";"
    for (c in classes) {
      if (c.type == targetType) return c
    }
    return null
  }
}

// endregion
