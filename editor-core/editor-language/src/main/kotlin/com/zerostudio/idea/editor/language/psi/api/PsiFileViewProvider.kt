package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import java.util.Collections
import java.util.LinkedHashMap
import java.util.IdentityHashMap

/** Multi-language view over one physical source document. */
interface PsiFileViewProvider : AutoCloseable {
  val physicalFile: PsiSourceFile?
  val baseLanguageId: String
  val basePsi: PsiFile
  val languages: Set<String>
  val isEventSystemEnabled: Boolean
  fun psi(languageId: String): PsiFile?
  fun snapshot(languageId: String): LanguageStructureSnapshot?
  fun identity(languageId: String): LanguageFileIdentity?
  override fun close()
}

/**
 * Immutable provider containing independently parsed language views of one document revision.
 * Snapshot ownership transfers to this provider; each distinct snapshot is closed exactly once.
 */
class MultiLanguagePsiFileViewProvider(
  override val physicalFile: PsiSourceFile?,
  override val baseLanguageId: String,
  override val basePsi: PsiFile,
  languageFiles: Map<String, PsiFile>,
  override val isEventSystemEnabled: Boolean = true,
) : PsiFileViewProvider {
  private val views: Map<String, PsiFile>
  private val ownedSnapshots: List<LanguageStructureSnapshot>
  private var closed = false

  init {
    require(baseLanguageId.isNotBlank())
    require(languageFiles.isNotEmpty())
    require(basePsi.identity.languageId == baseLanguageId) {
      "Base PSI language does not match baseLanguageId"
    }
    val copy = LinkedHashMap<String, PsiFile>(languageFiles.size + 1)
    languageFiles.forEach { (languageId, file) ->
      require(languageId.isNotBlank())
      require(file.identity.languageId == languageId) {
        "Language key does not match snapshot language: " + languageId
      }
      copy[languageId] = file
    }
    val existingBase = copy[baseLanguageId]
    require(existingBase == null || existingBase.snapshot === basePsi.snapshot) {
      "Base language view conflicts with basePsi identity"
    }
    copy[baseLanguageId] = basePsi

    val baseIdentity = basePsi.identity
    require(copy.values.all { file ->
      file.identity.documentId == baseIdentity.documentId &&
        file.identity.documentVersion == baseIdentity.documentVersion
    }) { "All language views must describe the same document revision" }

    views = Collections.unmodifiableMap(copy)
    val seenSnapshots = Collections.newSetFromMap(
      IdentityHashMap<LanguageStructureSnapshot, Boolean>(),
    )
    val snapshots = ArrayList<LanguageStructureSnapshot>()
    copy.values.forEach { file ->
      if (seenSnapshots.add(file.snapshot)) snapshots += file.snapshot
    }
    ownedSnapshots = snapshots.toList()
  }

  override val languages: Set<String>
    get() = synchronized(this) {
      checkOpen()
      Collections.unmodifiableSet(LinkedHashSet(views.keys))
    }

  override fun psi(languageId: String): PsiFile? = synchronized(this) {
    checkOpen()
    views[languageId]
  }

  override fun snapshot(languageId: String): LanguageStructureSnapshot? =
    psi(languageId)?.snapshot

  override fun identity(languageId: String): LanguageFileIdentity? =
    psi(languageId)?.identity

  override fun close() {
    val snapshots = synchronized(this) {
      if (closed) return
      closed = true
      ownedSnapshots
    }
    var failure: Throwable? = null
    snapshots.forEach { snapshot ->
      try {
        snapshot.close()
      } catch (error: Throwable) {
        if (failure == null) failure = error else if (failure !== error) failure?.addSuppressed(error)
      }
    }
    failure?.let { throw it }
  }

  private fun checkOpen() {
    check(!closed) { "PsiFileViewProvider is closed" }
  }
}

/** Immutable provider for a single parsed language view. */
class SingleLanguagePsiFileViewProvider(
  override val physicalFile: PsiSourceFile?,
  override val baseLanguageId: String,
  override val basePsi: PsiFile,
  override val isEventSystemEnabled: Boolean = true,
) : PsiFileViewProvider {
  private val delegate = MultiLanguagePsiFileViewProvider(
    physicalFile = physicalFile,
    baseLanguageId = baseLanguageId,
    basePsi = basePsi,
    languageFiles = mapOf(baseLanguageId to basePsi),
    isEventSystemEnabled = isEventSystemEnabled,
  )

  override val languages: Set<String>
    get() = delegate.languages
  override fun psi(languageId: String): PsiFile? = delegate.psi(languageId)
  override fun snapshot(languageId: String): LanguageStructureSnapshot? =
    delegate.snapshot(languageId)
  override fun identity(languageId: String): LanguageFileIdentity? =
    delegate.identity(languageId)
  override fun close() = delegate.close()
}
