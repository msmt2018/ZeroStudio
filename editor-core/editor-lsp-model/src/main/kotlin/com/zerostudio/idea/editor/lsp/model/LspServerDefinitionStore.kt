package com.zerostudio.idea.editor.lsp.model

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

enum class LspServerDefinitionStatus { ENABLED, DISABLED, INVALID }

data class LspServerDefinitionEntry(
  val id: String,
  val file: File,
  val status: LspServerDefinitionStatus,
  val definition: LspServerDefinition? = null,
  val error: String? = null,
)

fun interface LspServerPresetProvider {
  /** Returns a JSONC preset for [id], or null when no preset is shipped. */
  fun preset(id: String): String?
}

/**
 * Owns the durable per-server JSONC registry. File names are server IDs and the ID is never
 * accepted from the file body, preventing duplicate or path-derived identities.
 *
 * The directory is supplied by the Android host (normally
 * getExternalFilesDir(null)/lsp/servers); this module does not hard-code an application ID.
 */
class LspServerDefinitionStore(
  private val directory: File,
  private val presetProvider: LspServerPresetProvider = LspServerPresetProvider { null },
  private val maxDefinitionBytes: Long = DEFAULT_MAX_DEFINITION_BYTES,
) {
  init {
    require(maxDefinitionBytes > 0L)
  }

  suspend fun list(): List<LspServerDefinitionEntry> = withContext(Dispatchers.IO) {
    if (!directory.exists()) return@withContext emptyList()
    val files = directory.listFiles()
      ?.filter { it.isFile && it.extension.equals("json", ignoreCase = true) }
      .orEmpty()
    files.map { file ->
      val id = file.nameWithoutExtension
      if (!LspServerDefinition.isValidServerId(id)) {
        LspServerDefinitionEntry(id, file, LspServerDefinitionStatus.INVALID, error = "Invalid server filename")
      } else {
        runCatching { readDefinition(file, id) }
          .fold(
            onSuccess = { definition ->
              LspServerDefinitionEntry(
                id = id,
                file = file,
                status = if (definition.enabled) LspServerDefinitionStatus.ENABLED else LspServerDefinitionStatus.DISABLED,
                definition = definition,
              )
            },
            onFailure = { failure ->
              LspServerDefinitionEntry(
                id = id,
                file = file,
                status = LspServerDefinitionStatus.INVALID,
                error = failure.message ?: failure.javaClass.simpleName,
              )
            },
          )
      }
    }.sortedBy { it.id }
  }

  suspend fun get(id: String): LspServerDefinitionEntry? = withContext(Dispatchers.IO) {
    require(LspServerDefinition.isValidServerId(id))
    val file = fileFor(id)
    if (!file.isFile) return@withContext null
    runCatching { readDefinition(file, id) }.fold(
      onSuccess = { definition ->
        LspServerDefinitionEntry(
          id, file,
          if (definition.enabled) LspServerDefinitionStatus.ENABLED else LspServerDefinitionStatus.DISABLED,
          definition,
        )
      },
      onFailure = { LspServerDefinitionEntry(id, file, LspServerDefinitionStatus.INVALID, error = it.message) },
    )
  }

  /**
   * Returns an unsaved draft. A shipped preset wins; otherwise the generic template is filled.
   * This method never creates a file. The caller must explicitly call [save].
   */
  suspend fun createDraft(
    id: String,
    extension: String?,
    template: String,
    command: String = id,
  ): String = withContext(Dispatchers.IO) {
    require(LspServerDefinition.isValidServerId(id))
    presetProvider.preset(id) ?: fillTemplate(template, id, extension, command)
  }

  /** Validates and atomically replaces servers/<id>.json. Disabled is the default for drafts. */
  suspend fun save(id: String, jsonc: String): LspServerDefinition = withContext(Dispatchers.IO) {
    require(LspServerDefinition.isValidServerId(id))
    require(jsonc.toByteArray(Charsets.UTF_8).size.toLong() <= maxDefinitionBytes) {
      "LSP server definition exceeds $maxDefinitionBytes bytes"
    }
    val definition = LspServerDefinition.parse(id, jsonc)
    directory.mkdirs()
    if (!directory.isDirectory) throw IOException("Cannot create LSP server directory: $directory")

    val target = fileFor(id)
    val temporary = File(directory, ".$id.${System.nanoTime()}.tmp")
    try {
      FileOutputStream(temporary).use { output ->
        output.write(jsonc.toByteArray(Charsets.UTF_8))
        output.fd.sync()
      }
      try {
        Files.move(
          temporary.toPath(),
          target.toPath(),
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING,
        )
      } catch (_: AtomicMoveNotSupportedException) {
        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
      }
    } finally {
      if (temporary.exists()) temporary.delete()
    }
    definition
  }

  suspend fun delete(id: String): Boolean = withContext(Dispatchers.IO) {
    require(LspServerDefinition.isValidServerId(id))
    val target = fileFor(id)
    !target.exists() || target.delete()
  }

  private fun readDefinition(file: File, id: String): LspServerDefinition {
    val size = file.length()
    if (size > maxDefinitionBytes) {
      throw IOException("Definition is $size bytes; maximum is $maxDefinitionBytes bytes")
    }
    return LspServerDefinition.parse(id, file.readText(Charsets.UTF_8))
  }

  private fun fileFor(id: String): File = File(directory, "$id.json")

  private fun fillTemplate(template: String, id: String, extension: String?, command: String): String {
    val normalizedExtension = extension?.trim()?.removePrefix(".")?.lowercase()
    val extensionValue = normalizedExtension
      ?.takeIf(String::isNotBlank)
      ?.let(::jsonString)
      ?: ""
    return template
      .replace("\"{{name}}\"", jsonString(command))
      .replace("\"{{extension}}\"", extensionValue)
      .replace("{{name}}", command)
      .replace("{{extension}}", normalizedExtension.orEmpty())
  }

  private fun jsonString(value: String): String =
    kotlinx.serialization.json.Json.encodeToString(
      kotlinx.serialization.serializer<String>(),
      value,
    )

  companion object {
    const val DEFAULT_MAX_DEFINITION_BYTES = 1024L * 1024L

    /** Standard app-private external-files location: <externalFilesDir>/lsp/servers. */
    fun defaultDirectory(externalFilesDir: File): File =
      File(File(externalFilesDir, "lsp"), "servers")
  }
}
