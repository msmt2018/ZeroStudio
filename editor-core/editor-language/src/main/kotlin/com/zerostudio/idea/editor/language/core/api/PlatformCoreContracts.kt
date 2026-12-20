package com.zerostudio.idea.editor.language.core.api

import java.util.Collections
import java.util.LinkedHashMap
import java.util.LinkedHashSet

/**
 * Stable revision identifier for a language-platform input or implementation.
 *
 * Revisions are opaque: callers may compare them for equality but must not infer ordering.
 */
@JvmInline
value class PlatformRevision(val value: String) {
  init {
    require(value.isNotBlank()) { "Platform revision must not be blank" }
  }

  override fun toString(): String = value
}

/** Stable identifier for a platform capability. */
@JvmInline
value class CapabilityId(val value: String) {
  init {
    require(value.isNotBlank()) { "Capability ID must not be blank" }
  }

  override fun toString(): String = value
}

/** Stable identifier for a provider in one platform registry. */
@JvmInline
value class ProviderId(val value: String) {
  init {
    require(value.isNotBlank()) { "Provider ID must not be blank" }
  }

  override fun toString(): String = value
}

/** Provider lifecycle and availability state exposed to registry observers. */
enum class ProviderAvailability {
  ENABLED,
  DISABLED,
  DEGRADED,
}

/** Execution scope required by a capability provider. */
enum class ProviderScope {
  DOCUMENT,
  PROJECT,
  WORKSPACE,
  GLOBAL,
}

/** Declares how compatible providers may contribute to one capability request. */
enum class ProviderCompositionPolicy {
  AUTHORITATIVE_SINGLE,
  FALLBACK_CHAIN,
  MERGE,
  AGGREGATE,
  STREAMING_AGGREGATE,
  PARTITIONED_PARALLEL,
  NESTED_ROUTING,
}

/**
 * A capability declaration independent of any frontend implementation.
 *
 * Required capabilities are checked during provider selection. Optional capabilities describe
 * additional results that a provider may supply without making the provider incompatible.
 */
class CapabilityDescriptor(
  val id: CapabilityId,
  val compositionPolicy: ProviderCompositionPolicy,
  requiredCapabilities: Set<CapabilityId> = emptySet(),
  optionalCapabilities: Set<CapabilityId> = emptySet(),
  val scope: ProviderScope = ProviderScope.DOCUMENT,
) {
  val requiredCapabilities: Set<CapabilityId> =
    Collections.unmodifiableSet(LinkedHashSet(requiredCapabilities))
  val optionalCapabilities: Set<CapabilityId> =
    Collections.unmodifiableSet(LinkedHashSet(optionalCapabilities))

  init {
    require(id !in this.requiredCapabilities) {
      "A capability cannot require itself"
    }
    require(this.requiredCapabilities.intersect(this.optionalCapabilities).isEmpty()) {
      "Required and optional capabilities must be disjoint"
    }
  }

  override fun equals(other: Any?): Boolean =
    other is CapabilityDescriptor &&
      id == other.id &&
      compositionPolicy == other.compositionPolicy &&
      requiredCapabilities == other.requiredCapabilities &&
      optionalCapabilities == other.optionalCapabilities &&
      scope == other.scope

  override fun hashCode(): Int {
    var result = id.hashCode()
    result = 31 * result + compositionPolicy.hashCode()
    result = 31 * result + requiredCapabilities.hashCode()
    result = 31 * result + optionalCapabilities.hashCode()
    result = 31 * result + scope.hashCode()
    return result
  }
}

/**
 * Immutable provider metadata used for compatibility filtering and deterministic ordering.
 *
 * Language matching remains owned by editor-api's LanguageId/LanguageDescriptor contracts.
 * This descriptor intentionally does not duplicate those types.
 */
class ProviderDescriptor(
  val id: ProviderId,
  val revision: PlatformRevision,
  val priority: Int = 0,
  val availability: ProviderAvailability = ProviderAvailability.ENABLED,
  val scope: ProviderScope = ProviderScope.DOCUMENT,
  supportedLanguageIds: Set<String>,
  capabilities: Set<CapabilityId>,
  requiredContextKeys: Set<String> = emptySet(),
  attributes: Map<String, String> = emptyMap(),
) {
  val supportedLanguageIds: Set<String> =
    Collections.unmodifiableSet(LinkedHashSet(supportedLanguageIds))
  val capabilities: Set<CapabilityId> =
    Collections.unmodifiableSet(LinkedHashSet(capabilities))
  val requiredContextKeys: Set<String> =
    Collections.unmodifiableSet(LinkedHashSet(requiredContextKeys))
  val attributes: Map<String, String> =
    Collections.unmodifiableMap(LinkedHashMap(attributes))

  init {
    require(this.supportedLanguageIds.none { it.isBlank() }) {
      "Supported language IDs must not be blank"
    }
    require(this.capabilities.isNotEmpty()) {
      "A provider must declare at least one capability"
    }
    require(this.requiredContextKeys.none { it.isBlank() }) {
      "Required context keys must not be blank"
    }
    require(this.attributes.keys.none { it.isBlank() }) {
      "Provider attribute keys must not be blank"
    }
  }

  fun supportsLanguage(languageId: String): Boolean =
    "*" in supportedLanguageIds || languageId in supportedLanguageIds

  fun supports(capability: CapabilityId): Boolean = capability in capabilities

  override fun equals(other: Any?): Boolean =
    other is ProviderDescriptor &&
      id == other.id &&
      revision == other.revision &&
      priority == other.priority &&
      availability == other.availability &&
      scope == other.scope &&
      supportedLanguageIds == other.supportedLanguageIds &&
      capabilities == other.capabilities &&
      requiredContextKeys == other.requiredContextKeys &&
      attributes == other.attributes

  override fun hashCode(): Int {
    var result = id.hashCode()
    result = 31 * result + revision.hashCode()
    result = 31 * result + priority
    result = 31 * result + availability.hashCode()
    result = 31 * result + scope.hashCode()
    result = 31 * result + supportedLanguageIds.hashCode()
    result = 31 * result + capabilities.hashCode()
    result = 31 * result + requiredContextKeys.hashCode()
    result = 31 * result + attributes.hashCode()
    return result
  }
}

/** Hard resource ceilings for one language-platform operation. */
data class OperationBudget(
  val maxInputBytes: Long = DEFAULT_MAX_INPUT_BYTES,
  val maxOutputItems: Int = DEFAULT_MAX_OUTPUT_ITEMS,
  val maxVisitedNodes: Int = DEFAULT_MAX_VISITED_NODES,
  val maxDepth: Int = DEFAULT_MAX_DEPTH,
  val maxIntermediateBytes: Long = DEFAULT_MAX_INTERMEDIATE_BYTES,
) {
  init {
    require(maxInputBytes > 0L)
    require(maxOutputItems > 0)
    require(maxVisitedNodes > 0)
    require(maxDepth > 0)
    require(maxIntermediateBytes > 0L)
  }

  companion object {
    const val DEFAULT_MAX_INPUT_BYTES = 4L * 1024L * 1024L
    const val DEFAULT_MAX_OUTPUT_ITEMS = 10_000
    const val DEFAULT_MAX_VISITED_NODES = 100_000
    const val DEFAULT_MAX_DEPTH = 512
    const val DEFAULT_MAX_INTERMEDIATE_BYTES = 16L * 1024L * 1024L
  }
}

/** Cooperative cancellation contract independent of kotlinx.coroutines. */
fun interface CancellationProbe {
  fun ensureActive()
}

/** A no-op cancellation probe for synchronous operations without a cancellation source. */
object NeverCancelled : CancellationProbe {
  override fun ensureActive() = Unit
}

/** Result completeness is explicit; partial data must never masquerade as complete data. */
enum class OperationCompleteness {
  COMPLETE,
  PARTIAL,
  TRUNCATED,
  UNAVAILABLE,
}

/** Machine-readable failure categories shared by provider orchestration and diagnostics. */
enum class PlatformFailureCode {
  CANCELLED,
  PROVIDER_UNAVAILABLE,
  UNSUPPORTED_LANGUAGE,
  UNSUPPORTED_CAPABILITY,
  MISSING_CONTEXT,
  INPUT_BUDGET_EXCEEDED,
  OUTPUT_BUDGET_EXCEEDED,
  TIME_BUDGET_EXCEEDED,
  STALE_INPUT,
  INVALID_PROVIDER_RESULT,
  PROVIDER_FAILURE,
  RESOURCE_CLOSED,
  INTERNAL_ERROR,
}

/** Immutable failure metadata; exception instances are deliberately not retained in results. */
class PlatformFailure(
  val code: PlatformFailureCode,
  val message: String,
  val providerId: ProviderId? = null,
  val retryable: Boolean = false,
  attributes: Map<String, String> = emptyMap(),
) {
  val attributes: Map<String, String> =
    Collections.unmodifiableMap(LinkedHashMap(attributes))

  init {
    require(message.isNotBlank())
    require(this.attributes.keys.none { it.isBlank() })
  }

  operator fun component1(): PlatformFailureCode = code
  operator fun component2(): String = message
  operator fun component3(): ProviderId? = providerId
  operator fun component4(): Boolean = retryable
  operator fun component5(): Map<String, String> = attributes

  fun copy(
    code: PlatformFailureCode = this.code,
    message: String = this.message,
    providerId: ProviderId? = this.providerId,
    retryable: Boolean = this.retryable,
    attributes: Map<String, String> = this.attributes,
  ): PlatformFailure = PlatformFailure(code, message, providerId, retryable, attributes)

  override fun equals(other: Any?): Boolean =
    other is PlatformFailure &&
      code == other.code &&
      message == other.message &&
      providerId == other.providerId &&
      retryable == other.retryable &&
      attributes == other.attributes

  override fun hashCode(): Int {
    var result = code.hashCode()
    result = 31 * result + message.hashCode()
    result = 31 * result + (providerId?.hashCode() ?: 0)
    result = 31 * result + retryable.hashCode()
    result = 31 * result + attributes.hashCode()
    return result
  }

  override fun toString(): String =
    "PlatformFailure(code=$code, message=$message, providerId=$providerId, retryable=$retryable, attributes=$attributes)"
}

/** Common outcome envelope for bounded platform operations. */
sealed interface PlatformOutcome<out T> {
  data class Success<T>(
    val value: T,
    val completeness: OperationCompleteness = OperationCompleteness.COMPLETE,
    val continuationToken: String? = null,
  ) : PlatformOutcome<T> {
    init {
      require(
        (completeness == OperationCompleteness.TRUNCATED) == (continuationToken != null),
      ) {
        "Truncated success must have a continuation token, and only truncated success may have one"
      }
    }
  }

  data class Failure(
    val failure: PlatformFailure,
  ) : PlatformOutcome<Nothing>
}

/** Explicit ownership contract for platform resources. */
fun interface PlatformDisposable {
  fun dispose()
}

/** Resource ownership scope that closes registered resources in reverse registration order. */
interface PlatformResourceScope : PlatformDisposable {
  val isDisposed: Boolean

  /**
   * Registers a resource. If the scope is already disposed, the resource is disposed immediately
   * and this method returns false. A successful registration returns true.
   */
  fun register(resource: PlatformDisposable): Boolean

  /** Detaches a resource without disposing it. Returns false when it was not registered. */
  fun detach(resource: PlatformDisposable): Boolean
}

/** Immutable operation context passed to provider implementations. */
class PlatformOperationContext(
  val cancellation: CancellationProbe = NeverCancelled,
  val budget: OperationBudget = OperationBudget(),
  attributes: Map<String, String> = emptyMap(),
) {
  val attributes: Map<String, String> =
    Collections.unmodifiableMap(LinkedHashMap(attributes))

  init {
    require(this.attributes.keys.none { it.isBlank() })
  }

  fun requireAttribute(key: String): String =
    attributes[key] ?: throw MissingPlatformContextException(key)
}

/** Raised when a provider requires a context value that was not supplied. */
class MissingPlatformContextException(
  val contextKey: String,
) : IllegalArgumentException("Required platform context '$contextKey' was not supplied")
