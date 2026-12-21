package com.zerostudio.idea.editor.language.psi.api

import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException

/**
 * One language-specific injection proposal. The host range is expressed in UTF-8 byte offsets.
 * Prefix and suffix are synthetic injected-language text and are not mapped to the host.
 */
data class PsiLanguageInjectionCandidate(
  val languageId: String,
  val place: PsiInjectionPlace,
) {
  init {
    require(languageId.isNotBlank())
  }
}

/** A language plugin contributes zero or more injection candidates for a host element. */
interface PsiLanguageInjectionProvider {
  val id: String
  val priority: Int

  fun injections(host: PsiLanguageInjectionHost): List<PsiLanguageInjectionCandidate>
}

data class PsiLanguageInjectionProviderRegistration internal constructor(
  val provider: PsiLanguageInjectionProvider,
  val registrationOrder: Long,
) {
  val id: String get() = provider.id
  val priority: Int get() = provider.priority
}

fun interface PsiLanguageInjectionProviderHandle : AutoCloseable {
  override fun close()
}

/**
 * Workspace-local provider registry with deterministic priority and registration ordering.
 *
 * Registration handles are idempotent and cannot unregister a newer provider with the same ID.
 * Provider snapshots are immutable, so a concurrent registration change affects the next query,
 * never the query already in progress.
 */
class DefaultPsiLanguageInjectionProviderRegistry : AutoCloseable {
  private val lock = Any()
  private val sequence = AtomicLong(0L)
  private val providers = LinkedHashMap<String, PsiLanguageInjectionProviderRegistration>()
  private var closed = false

  fun register(provider: PsiLanguageInjectionProvider): PsiLanguageInjectionProviderHandle {
    require(provider.id.isNotBlank())
    val entry = PsiLanguageInjectionProviderRegistration(provider, sequence.getAndIncrement())
    synchronized(lock) {
      check(!closed) { "Language injection provider registry is closed" }
      require(provider.id !in providers) { "Injection provider already registered: ${provider.id}" }
      providers[provider.id] = entry
    }
    return PsiLanguageInjectionProviderHandle {
      synchronized(lock) {
        if (providers[provider.id] === entry) providers.remove(provider.id)
      }
    }
  }

  fun registrations(): List<PsiLanguageInjectionProviderRegistration> =
    synchronized(lock) {
      check(!closed) { "Language injection provider registry is closed" }
      Collections.unmodifiableList(
        providers.values.sortedWith(
          compareByDescending<PsiLanguageInjectionProviderRegistration> { it.priority }
            .thenBy { it.registrationOrder }
            .thenBy { it.id },
        ),
      )
    }

  override fun close() {
    synchronized(lock) {
      if (closed) return
      closed = true
      providers.clear()
    }
  }
}

/**
 * Validates provider output and creates immutable injected-file descriptors.
 *
 * The service intentionally does not parse injected text or own injected PSI snapshots: parsing
 * belongs to the language frontend, and snapshot ownership belongs to its view provider. This
 * boundary only resolves candidates, decodes host text, and rejects malformed ranges/results.
 */
class DefaultPsiLanguageInjectionService(
  private val registry: DefaultPsiLanguageInjectionProviderRegistry,
  private val textProvider: (PsiLanguageInjectionHost) -> PsiTextProvider?,
  private val maxCandidatesPerHost: Int = DEFAULT_MAX_CANDIDATES_PER_HOST,
  private val maxDecodedCharactersPerPlace: Int = DEFAULT_MAX_DECODED_CHARACTERS_PER_PLACE,
) : PsiLanguageInjectionService {
  init {
    require(maxCandidatesPerHost > 0)
    require(maxDecodedCharactersPerPlace > 0)
  }

  override fun injections(host: PsiLanguageInjectionHost): List<PsiInjectedFileDescriptor> {
    require(host.isValid) { "Cannot inject into an invalid PSI host" }
    val provider = textProvider(host) ?: return emptyList()
    val registrations = registry.registrations()
    val result = ArrayList<PsiInjectedFileDescriptor>()
    val identities = HashSet<InjectionIdentity>()

    for (registration in registrations) {
      val candidates = try {
        registration.provider.injections(host)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: Exception) {
        continue
      }

      for (candidate in candidates) {
        require(result.size < maxCandidatesPerHost) {
          "Injection candidate budget exceeded: $maxCandidatesPerHost"
        }
        val range = candidate.place.hostRange
        val hostRange = host.range
        require(range.start.byteOffset >= hostRange.start.byteOffset &&
          range.end.byteOffset <= hostRange.end.byteOffset &&
          range.end.byteOffset > range.start.byteOffset
        ) { "Injection range must be a non-empty range contained by its host" }

        val hostText = provider.read(range)
        val decoded = host.createLiteralTextEscaper().decode(hostText)
        require(decoded.length <= maxDecodedCharactersPerPlace) {
          "Decoded injection text exceeds $maxDecodedCharactersPerPlace characters"
        }
        require(host.isValid) { "PSI injection host became invalid during decoding" }
        val identity = InjectionIdentity(
          candidate.languageId,
          range.start.byteOffset,
          range.end.byteOffset,
          candidate.place.prefix,
          candidate.place.suffix,
        )
        if (!identities.add(identity)) continue

        result += PsiInjectedFileDescriptor(
          hostElementId = host.id,
          languageId = candidate.languageId,
          hostRange = range,
          prefix = candidate.place.prefix,
          suffix = candidate.place.suffix,
          decodedText = decoded.toString(),
        )
      }
    }
    return Collections.unmodifiableList(result)
  }

  private data class InjectionIdentity(
    val languageId: String,
    val startByte: Long,
    val endByte: Long,
    val prefix: String,
    val suffix: String,
  )

  private companion object {
    const val DEFAULT_MAX_CANDIDATES_PER_HOST = 256
    const val DEFAULT_MAX_DECODED_CHARACTERS_PER_PLACE = 1_048_576
  }
}
