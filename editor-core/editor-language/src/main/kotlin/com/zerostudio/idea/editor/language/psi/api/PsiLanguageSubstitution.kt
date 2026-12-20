package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import java.util.Collections
import java.util.LinkedHashMap
import kotlinx.coroutines.CancellationException

/**
 * Context resolved for one source file before language substitution.
 *
 * Values are workspace-owned metadata only. Providers must not place parser-native objects,
 * mutable document buffers, credentials, or unbounded source text in [attributes].
 */
class PsiFileContext(
  val workspaceId: String,
  val projectId: String?,
  val file: PsiSourceFile,
  val path: String,
  val contentRevision: String?,
  attributes: Map<String, String> = emptyMap(),
) {
  val attributes: Map<String, String> =
    Collections.unmodifiableMap(LinkedHashMap(attributes))

  init {
    require(workspaceId.isNotBlank())
    require(projectId == null || projectId.isNotBlank())
    require(path.isNotBlank())
    require(this.attributes.keys.none { it.isBlank() })
  }

  val fileId: PsiFileId get() = file.metadata.id
}

/** Supplies project/workspace context without coupling PSI to a concrete VFS implementation. */
fun interface PsiFileContextProvider {
  suspend fun contextFor(file: PsiSourceFile): PsiFileContext
}

/** Optional project lookup used by [DefaultPsiFileContextProvider]. */
fun interface PsiProjectIdResolver {
  suspend fun projectIdFor(file: PsiSourceFile): String?
}

/** Optional bounded metadata enrichment; values are copied before entering the context. */
fun interface PsiFileContextAttributesProvider {
  suspend fun attributesFor(file: PsiSourceFile): Map<String, String>
}

class DefaultPsiFileContextProvider(
  private val workspaceId: String,
  private val projectIds: PsiProjectIdResolver,
  private val attributes: PsiFileContextAttributesProvider =
    PsiFileContextAttributesProvider { emptyMap() },
) : PsiFileContextProvider {
  init {
    require(workspaceId.isNotBlank())
  }

  override suspend fun contextFor(file: PsiSourceFile): PsiFileContext {
    val metadata = file.metadata
    require(!metadata.isDirectory) { "A directory cannot be used as a PSI source file" }
    val projectId = projectIds.projectIdFor(file)
    val values = attributes.attributesFor(file)
    return PsiFileContext(
      workspaceId = workspaceId,
      projectId = projectId,
      file = file,
      path = metadata.path,
      contentRevision = metadata.contentRevision,
      attributes = values,
    )
  }
}

/** A language substitution decision retains the winning registration for diagnostics. */
data class PsiLanguageSubstitution(
  val language: LanguageDescriptor,
  val substitutorId: String,
  val priority: Int,
) {
  init {
    require(substitutorId.isNotBlank())
  }
}

/**
 * Resolves an alternate language for a file. Returning null means "no opinion", not rejection.
 * Implementations must be deterministic for the same context and registration snapshot.
 */
interface PsiLanguageSubstitutor {
  val id: String
  val priority: Int

  suspend fun substitute(
    context: PsiFileContext,
    baseLanguage: LanguageDescriptor,
  ): LanguageDescriptor?
}

data class PsiLanguageSubstitutorRegistration(
  val substitutor: PsiLanguageSubstitutor,
  val registrationOrder: Long,
) {
  val id: String get() = substitutor.id
  val priority: Int get() = substitutor.priority
}

/** Handle for a language-substitutor registration. Closing it is idempotent. */
fun interface PsiLanguageSubstitutionRegistration : AutoCloseable {
  override fun close()
}

interface PsiLanguageSubstitutionService {
  fun register(substitutor: PsiLanguageSubstitutor): PsiLanguageSubstitutionRegistration

  suspend fun substitute(
    context: PsiFileContext,
    baseLanguage: LanguageDescriptor,
  ): PsiLanguageSubstitution?
  
  fun registrations(): List<PsiLanguageSubstitutorRegistration>
}

/**
 * Workspace-scoped registry. Higher priorities run first; equal priorities preserve registration
 * order. The first non-null language wins. A faulty substitutor is isolated from later entries.
 */
class DefaultPsiLanguageSubstitutionService : PsiLanguageSubstitutionService {
  private val lock = Any()
  private val sequence = java.util.concurrent.atomic.AtomicLong(0L)
  private val entries = LinkedHashMap<String, PsiLanguageSubstitutorRegistration>()

  override fun register(
    substitutor: PsiLanguageSubstitutor,
  ): PsiLanguageSubstitutionRegistration {
    require(substitutor.id.isNotBlank())
    val registration = PsiLanguageSubstitutorRegistration(
      substitutor = substitutor,
      registrationOrder = sequence.getAndIncrement(),
    )
    synchronized(lock) {
      require(substitutor.id !in entries) {
        "Language substitutor is already registered: ${substitutor.id}"
      }
      entries[substitutor.id] = registration
    }
    return PsiLanguageSubstitutionRegistration {
      synchronized(lock) {
        val current = entries[substitutor.id]
        if (current === registration) entries.remove(substitutor.id)
      }
    }
  }

  override suspend fun substitute(
    context: PsiFileContext,
    baseLanguage: LanguageDescriptor,
  ): PsiLanguageSubstitution? {
    val ordered = registrations()
    for (registration in ordered) {
      val language = try {
        registration.substitutor.substitute(context, baseLanguage)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: Exception) {
        null
      } ?: continue
      return PsiLanguageSubstitution(
        language = language,
        substitutorId = registration.id,
        priority = registration.priority,
      )
    }
    return null
  }

  override fun registrations(): List<PsiLanguageSubstitutorRegistration> =
    synchronized(lock) {
      entries.values.sortedWith(
        compareByDescending<PsiLanguageSubstitutorRegistration> { it.priority }
          .thenBy { it.registrationOrder }
          .thenBy { it.id },
      )
    }
}
