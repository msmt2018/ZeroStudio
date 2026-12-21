package com.zerostudio.idea.editor.language.psi.stubs

import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.psi.api.PsiStubIndex
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Durable storage contract for validated, versioned PSI stub trees. */
interface PsiStubPersistenceStore {
  fun save(tree: PsiStubTree)
  fun load(
    identity: LanguageFileIdentity,
    expectedStubVersion: Int,
  ): PsiStubTree?
  fun remove(identity: LanguageFileIdentity)
}

/**
 * File-backed stub store.
 *
 * Each complete tree is encoded by [PsiStubCodec], written to a sibling temporary file, and
 * atomically renamed over its previous generation. The file name is a stable SHA-256 digest of
 * the full document/frontend identity; the encoded payload repeats and validates that identity.
 */
class FilePsiStubPersistenceStore(
  private val rootDirectory: Path,
) : PsiStubPersistenceStore {
  init {
    Files.createDirectories(rootDirectory)
    require(Files.isDirectory(rootDirectory)) {
      "PSI stub storage root must be a directory"
    }
  }

  override fun save(tree: PsiStubTree) {
    val destination = pathFor(tree.fileIdentity)
    val encoded = PsiStubCodec.encode(tree)
    Files.createDirectories(rootDirectory)
    val temporary = Files.createTempFile(rootDirectory, ".psi-stub-", ".pending")
    try {
      Files.write(temporary, encoded)
      try {
        Files.move(
          temporary,
          destination,
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING,
        )
      } catch (_: AtomicMoveNotSupportedException) {
        Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING)
      }
    } finally {
      Files.deleteIfExists(temporary)
    }
  }

  override fun load(
    identity: LanguageFileIdentity,
    expectedStubVersion: Int,
  ): PsiStubTree? {
    require(expectedStubVersion > 0)
    val source = pathFor(identity)
    if (!Files.exists(source)) return null
    require(Files.isRegularFile(source)) { "PSI stub storage entry is not a regular file" }
    val size = Files.size(source)
    require(size in 1L..MAX_STUB_FILE_BYTES) {
      "PSI stub payload exceeds the maximum file size: $size"
    }
    val bytes = Files.readAllBytes(source)
    return PsiStubCodec.decode(bytes, identity, expectedStubVersion)
  }

  override fun remove(identity: LanguageFileIdentity) {
    Files.deleteIfExists(pathFor(identity))
  }

  private fun pathFor(identity: LanguageFileIdentity): Path {
    val digest = MessageDigest.getInstance("SHA-256")
      .digest(identity.toString().toByteArray(Charsets.UTF_8))
      .joinToString("") { "%02x".format(it) }
    return rootDirectory.resolve("$digest.psi-stub")
  }

  private companion object {
    const val MAX_STUB_FILE_BYTES = 64L * 1024L * 1024L
  }
}

/**
 * Coordinates persistent storage and the live index.
 *
 * Trees are validated before either store is mutated. The durable write precedes live-index
 * replacement, so a process restart can recover the new generation even if the process exits
 * immediately after persistence. Removal deletes the live index first and then durable state.
 */
class PsiStubIndexCoordinator(
  private val index: PsiStubIndex,
  private val persistence: PsiStubPersistenceStore,
) {
  suspend fun replace(tree: PsiStubTree) {
    val validated = PsiStubTree(tree.fileIdentity, tree.stubVersion, tree.records)
    persistence.save(validated)
    index.replaceFile(validated.fileIdentity, validated.records)
  }

  suspend fun restore(
    identity: LanguageFileIdentity,
    expectedStubVersion: Int,
  ): PsiStubTree? {
    val tree = persistence.load(identity, expectedStubVersion) ?: return null
    index.replaceFile(identity, tree.records)
    return tree
  }

  suspend fun remove(identity: LanguageFileIdentity) {
    index.removeFile(identity)
    persistence.remove(identity)
  }
}
