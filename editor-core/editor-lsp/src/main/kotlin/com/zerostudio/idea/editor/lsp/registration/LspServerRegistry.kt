package com.zerostudio.idea.editor.lsp.registration

import com.zerostudio.idea.editor.lsp.model.LspServerDefinition
import com.zerostudio.idea.editor.lsp.model.LspServerDefinitionStore
import java.io.File

enum class LspDefinitionSourceKind(val priority: Int) {
  BUILTIN(10),
  USER_GLOBAL(20),
  PROJECT(30),
}

enum class LspRegistrationStatus {
  ENABLED,
  DISABLED,
  INVALID,
  SHADOWED,
  CONFLICT,
}

data class LspRegisteredServer(
  val id: String,
  val sourceKind: LspDefinitionSourceKind,
  val sourceLocation: String,
  val definition: LspServerDefinition?,
  val status: LspRegistrationStatus,
  val error: String? = null,
)

sealed interface LspServerResolution {
  data class Matched(
    val entry: LspRegisteredServer,
    val definition: LspServerDefinition,
    val languageId: String,
    val workspaceRoot: File?,
  ) : LspServerResolution

  data class Ambiguous(
    val fileName: String,
    val candidates: List<LspRegisteredServer>,
  ) : LspServerResolution

  data class NotFound(
    val fileName: String,
    val languageId: String?,
  ) : LspServerResolution
}

/**
 * Declarative LSP Server Registry:
 * discovers definitions from built-in, user-global and project sources, merges by server ID
 * (`PROJECT > USER_GLOBAL > BUILTIN`), isolates corrupt entries, and resolves the exact server
 * and workspace root for `(fileName, languageId)`.
 */
class LspServerRegistry(
  private val extensionOverrides: Map<String, String> = emptyMap(),
) {
  private val lock = Any()
  private var entriesById: Map<String, LspRegisteredServer> = emptyMap()
  private var allDiscovered: List<LspRegisteredServer> = emptyList()

  fun discoverAndMerge(
    builtInDefinitions: Collection<LspServerDefinition> = emptyList(),
    userGlobalEntries: Collection<LspRegisteredServer> = emptyList(),
    projectEntries: Collection<LspRegisteredServer> = emptyList(),
  ): List<LspRegisteredServer> {
    val candidates = ArrayList<LspRegisteredServer>()
    builtInDefinitions.forEach { definition ->
      candidates += LspRegisteredServer(
        id = definition.id,
        sourceKind = LspDefinitionSourceKind.BUILTIN,
        sourceLocation = "builtin:${definition.id}",
        definition = definition,
        status = if (definition.enabled) LspRegistrationStatus.ENABLED else LspRegistrationStatus.DISABLED,
      )
    }
    candidates.addAll(userGlobalEntries)
    candidates.addAll(projectEntries)

    val ordered = candidates.sortedWith(
      compareBy<LspRegisteredServer> { it.id }
        .thenByDescending { it.sourceKind.priority },
    )
    val active = LinkedHashMap<String, LspRegisteredServer>()
    val merged = ArrayList<LspRegisteredServer>(ordered.size)

    for (entry in ordered) {
      val currentWinner = active[entry.id]
      if (currentWinner == null) {
        active[entry.id] = entry
        merged += entry
      } else {
        merged += entry.copy(status = LspRegistrationStatus.SHADOWED)
      }
    }

    synchronized(lock) {
      entriesById = active
      allDiscovered = merged.toList()
    }
    return merged
  }

  suspend fun discoverFromStores(
    builtInDefinitions: Collection<LspServerDefinition> = emptyList(),
    globalStore: LspServerDefinitionStore? = null,
    projectStore: LspServerDefinitionStore? = null,
  ): List<LspRegisteredServer> {
    val globalEntries = globalStore?.list()?.map { item ->
      LspRegisteredServer(
        id = item.id,
        sourceKind = LspDefinitionSourceKind.USER_GLOBAL,
        sourceLocation = item.file.absolutePath,
        definition = item.definition,
        status = when (item.status) {
          com.zerostudio.idea.editor.lsp.model.LspServerDefinitionStatus.ENABLED -> LspRegistrationStatus.ENABLED
          com.zerostudio.idea.editor.lsp.model.LspServerDefinitionStatus.DISABLED -> LspRegistrationStatus.DISABLED
          com.zerostudio.idea.editor.lsp.model.LspServerDefinitionStatus.INVALID -> LspRegistrationStatus.INVALID
        },
        error = item.error,
      )
    }.orEmpty()

    val projectEntries = projectStore?.list()?.map { item ->
      LspRegisteredServer(
        id = item.id,
        sourceKind = LspDefinitionSourceKind.PROJECT,
        sourceLocation = item.file.absolutePath,
        definition = item.definition,
        status = when (item.status) {
          com.zerostudio.idea.editor.lsp.model.LspServerDefinitionStatus.ENABLED -> LspRegistrationStatus.ENABLED
          com.zerostudio.idea.editor.lsp.model.LspServerDefinitionStatus.DISABLED -> LspRegistrationStatus.DISABLED
          com.zerostudio.idea.editor.lsp.model.LspServerDefinitionStatus.INVALID -> LspRegistrationStatus.INVALID
        },
        error = item.error,
      )
    }.orEmpty()

    return discoverAndMerge(builtInDefinitions, globalEntries, projectEntries)
  }

  fun all(): List<LspRegisteredServer> = synchronized(lock) { allDiscovered }

  fun active(): List<LspRegisteredServer> = synchronized(lock) { entriesById.values.toList() }

  fun find(id: String): LspRegisteredServer? = synchronized(lock) { entriesById[id] }

  fun resolve(
    fileName: String,
    languageId: String? = null,
    documentDirectory: File? = null,
    projectRoot: File? = null,
  ): LspServerResolution {
    val activeEntries = synchronized(lock) { entriesById.values.toList() }
    val matching = activeEntries.filter { entry ->
      entry.status == LspRegistrationStatus.ENABLED &&
        entry.definition?.matches(fileName, languageId) == true
    }
    if (matching.isEmpty()) return LspServerResolution.NotFound(fileName, languageId)

    val extension = fileName.substringAfterLast('.', "").lowercase()
    val overrideId = extensionOverrides[extension] ?: extensionOverrides[fileName]
    val selected = if (matching.size > 1 && overrideId != null) {
      matching.firstOrNull { it.id == overrideId } ?: return LspServerResolution.Ambiguous(fileName, matching)
    } else if (matching.size > 1) {
      return LspServerResolution.Ambiguous(fileName, matching)
    } else {
      matching.single()
    }

    val definition = checkNotNull(selected.definition)
    val resolvedLanguage = languageId?.takeIf(String::isNotBlank) ?: definition.languageIdForFile(fileName)
    val workspaceRoot = resolveWorkspaceRoot(definition, documentDirectory, projectRoot)
    return LspServerResolution.Matched(selected, definition, resolvedLanguage, workspaceRoot)
  }

  private fun resolveWorkspaceRoot(
    definition: LspServerDefinition,
    documentDirectory: File?,
    projectRoot: File?,
  ): File? {
    definition.root?.takeIf(String::isNotBlank)?.let { return File(it) }
    val boundary = projectRoot?.canonicalFile
    var current = documentDirectory?.canonicalFile
    while (current != null) {
      if (definition.rootMarkers.any { marker -> File(current, marker).exists() }) {
        return current
      }
      if (boundary != null && current == boundary) return boundary
      current = current.parentFile
      if (boundary != null && current != null && !current.path.startsWith(boundary.path)) {
        return boundary
      }
    }
    return projectRoot ?: documentDirectory
  }
}