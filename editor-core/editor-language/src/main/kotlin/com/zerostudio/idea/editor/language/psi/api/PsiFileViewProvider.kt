package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import java.util.Collections
import java.util.IdentityHashMap
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Multi-language view over one physical source document. */
interface PsiFileViewProvider : AutoCloseable {
  val physicalFile: PsiSourceFile?
  val baseLanguageId: String
  val basePsi: PsiFile
  val languages: Set<String>
  val isEventSystemEnabled: Boolean

  /** Borrowed snapshot. It remains valid only while this provider is open. */
  fun snapshot(languageId: String): LanguageStructureSnapshot?

  /**
   * Acquires a stable snapshot lease. Provider close prevents new leases and defers snapshot
   * disposal until all existing leases have been released.
   */
  fun acquireSnapshot(languageId: String): PsiSnapshotLease?

  fun psi(languageId: String): PsiFile?
  fun identity(languageId: String): LanguageFileIdentity?
  override fun close()
}

/**
 * Explicit retained ownership of a provider snapshot.
 *
 * The snapshot must not be used after this lease is closed. Closing a lease is idempotent.
 */
class PsiSnapshotLease internal constructor(
  snapshot: LanguageStructureSnapshot,
  private val release: () -> Unit,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)
  private val retainedSnapshot = snapshot

  val snapshot: LanguageStructureSnapshot
    get() {
      check(!closed.get()) { "Psi snapshot lease is closed" }
      return retainedSnapshot
    }

  override fun close() {
    if (closed.compareAndSet(false, true)) release()
  }
}

/**
 * Immutable provider containing independently parsed language views of one document revision.
 *
 * Snapshot ownership transfers to this provider. Each distinct snapshot is closed exactly once.
 * Existing leases remain valid after provider close; new lookups and leases are rejected.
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
  private var activeLeases = 0
  private var snapshotsDisposed = false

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
    synchronized(this) {
      checkOpen()
      views[languageId]?.snapshot
    }

  override fun acquireSnapshot(languageId: String): PsiSnapshotLease? =
    synchronized(this) {
      checkOpen()
      val snapshot = views[languageId]?.snapshot ?: return@synchronized null
      check(activeLeases < Int.MAX_VALUE) { "Too many active PSI snapshot leases" }
      activeLeases++
      PsiSnapshotLease(snapshot) { releaseLease() }
    }

  override fun identity(languageId: String): LanguageFileIdentity? =
    synchronized(this) {
      checkOpen()
      views[languageId]?.identity
    }

  override fun close() {
    val snapshotsToClose = synchronized(this) {
      if (closed) return
      closed = true
      takeSnapshotsForDisposalIfReady()
    }
    closeSnapshots(snapshotsToClose)
  }

  private fun releaseLease() {
    val snapshotsToClose = synchronized(this) {
      check(activeLeases > 0) { "PSI snapshot lease accounting underflow" }
      activeLeases--
      takeSnapshotsForDisposalIfReady()
    }
    closeSnapshots(snapshotsToClose)
  }

  private fun takeSnapshotsForDisposalIfReady(): List<LanguageStructureSnapshot> {
    if (!closed || activeLeases != 0 || snapshotsDisposed) return emptyList()
    snapshotsDisposed = true
    return ownedSnapshots
  }

  private fun checkOpen() {
    check(!closed) { "PsiFileViewProvider is closed" }
  }

  private fun closeSnapshots(snapshots: List<LanguageStructureSnapshot>) {
    var failure: Throwable? = null
    snapshots.forEach { snapshot ->
      try {
        snapshot.close()
      } catch (error: Throwable) {
        if (failure == null) failure = error
        else if (failure !== error) failure?.addSuppressed(error)
      }
    }
    failure?.let { throw it }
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

  override fun acquireSnapshot(languageId: String): PsiSnapshotLease? =
    delegate.acquireSnapshot(languageId)

  override fun identity(languageId: String): LanguageFileIdentity? =
    delegate.identity(languageId)

  override fun close() = delegate.close()
}
