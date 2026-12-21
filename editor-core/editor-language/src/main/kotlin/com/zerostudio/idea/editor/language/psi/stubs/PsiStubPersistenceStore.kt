package com.zerostudio.idea.editor.language.psi.stubs

import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.psi.api.PsiStubIndex
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
  private val lock = Any()

  init {
    Files.createDirectories(rootDirectory)
    require(Files.isDirectory(rootDirectory)) {
      "PSI stub storage root must be a directory"
    }
  }

  override fun save(tree: PsiStubTree) {
    synchronized(lock) {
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
  }

  override fun load(
    identity: LanguageFileIdentity,
    expectedStubVersion: Int,
  ): PsiStubTree? {
    require(expectedStubVersion > 0)
    return synchronized(lock) {
      val source = pathFor(identity)
      if (!Files.exists(source)) return@synchronized null
      require(Files.isRegularFile(source)) { "PSI stub storage entry is not a regular file" }
      val size = Files.size(source)
      require(size in 1L..MAX_STUB_FILE_BYTES) {
        "PSI stub payload exceeds the maximum file size: $size"
      }
      PsiStubCodec.decode(Files.readAllBytes(source), identity, expectedStubVersion)
    }
  }

  override fun remove(identity: LanguageFileIdentity) {
    synchronized(lock) {
      Files.deleteIfExists(pathFor(identity))
    }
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
 * The per-file transaction boundary includes both durable storage and live-index mutation inside
 * one NonCancellable section. This prevents prompt cancellation at an IO dispatcher return from
 * leaving the persisted generation updated while the in-memory index still exposes the old one.
 *
 * A fixed striped lock set bounds synchronization memory independently of the number of document
 * identities observed by a long-lived workspace. Hash collisions only serialize unrelated files;
 * they never weaken same-file ordering.
 */
class PsiStubIndexCoordinator(
  private val index: PsiStubIndex,
  private val persistence: PsiStubPersistenceStore,
) {
  private val fileLocks = Array(STRIPED_LOCK_COUNT) { Mutex() }

  suspend fun replace(tree: PsiStubTree) {
    val validated = PsiStubTree(tree.fileIdentity, tree.stubVersion, tree.records)
    lockFor(tree.fileIdentity).withLock {
      withContext(NonCancellable) {
        withContext(Dispatchers.IO) {
          persistence.save(validated)
        }
        index.replaceFile(validated.fileIdentity, validated.records)
      }
    }
  }

  suspend fun restore(
    identity: LanguageFileIdentity,
    expectedStubVersion: Int,
  ): PsiStubTree? {
    require(expectedStubVersion > 0)
    return lockFor(identity).withLock {
      withContext(NonCancellable) {
        val tree = withContext(Dispatchers.IO) {
          persistence.load(identity, expectedStubVersion)
        } ?: return@withContext null
        index.replaceFile(identity, tree.records)
        tree
      }
    }
  }

  suspend fun remove(identity: LanguageFileIdentity) {
    lockFor(identity).withLock {
      withContext(NonCancellable) {
        withContext(Dispatchers.IO) {
          persistence.remove(identity)
        }
        index.removeFile(identity)
      }
    }
  }

  private fun lockFor(identity: LanguageFileIdentity): Mutex {
    val hash = identity.hashCode()
    val index = (hash xor (hash ushr 16)) and Int.MAX_VALUE
    return fileLocks[index % fileLocks.size]
  }

  private companion object {
    const val STRIPED_LOCK_COUNT = 64
  }
}
