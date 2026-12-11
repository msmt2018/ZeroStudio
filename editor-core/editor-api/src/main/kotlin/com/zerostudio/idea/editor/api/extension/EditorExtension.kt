package com.zerostudio.idea.editor.api.extension

import com.zerostudio.idea.editor.api.command.EditorCommandHandler
import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import com.zerostudio.idea.editor.api.language.LanguageSession
import com.zerostudio.idea.editor.api.session.EditorSession
import java.util.Collections

/**
 * An editor extension contributes editor-facing behavior to one or more editor sessions.
 *
 * Implementations must be thread-safe when the same extension instance is registered with more
 * than one editor host. [createLanguageSession] is called for a language attachment attempt;
 * returning null means that this extension does not handle the descriptor. Exceptions are
 * propagated to the host and must not be converted to an empty language session.
 *
 * The returned [LanguageSession] is owned by the caller and must be closed exactly once when the
 * language attachment is replaced or the owning editor session is closed. Command handlers are
 * session-scoped: hosts must discard their snapshot when that editor session closes. They must not
 * retain a handler for use by a different session.
 */
interface EditorExtension {
  /** Stable extension identifier. It must match [EditorExtensionDescriptor.id]. */
  val id: String

  /** Human-readable name. It is not used as a stable identity or ordering key. */
  val displayName: String

  /**
   * Extension precedence. Higher values are considered before lower values. Equal priorities are
   * ordered by extension ID, so host behavior does not depend on registration iteration order.
   */
  val priority: Int get() = 0

  /**
   * Creates a language session for [descriptor], or returns null when this extension does not
   * provide that language. The host owns and closes a returned session. This method is synchronous;
   * expensive initialization must be deferred or performed by the provider's own managed runtime.
   */
  fun createLanguageSession(
    descriptor: LanguageDescriptor,
    session: EditorSession,
  ): LanguageSession? = null

  /**
   * Returns handlers scoped to [session]. The host snapshots the returned list immediately and
   * discards it when the session closes. Handlers must honor coroutine cancellation and must not
   * mutate the editor document outside the public document transaction contract.
   */
  fun commandHandlers(session: EditorSession): List<EditorCommandHandler> = emptyList()
}

/**
 * Validated immutable extension metadata.
 *
 * IDs are stable, lowercase, dot/hyphen-separated identifiers (for example
 * `com.zerostudio.kotlin`). Versions use Semantic Versioning 2.0.0. Capability identifiers use
 * the same lowercase dotted/hyphenated namespace. This metadata contains no executable code or
 * platform-specific types.
 */
class EditorExtensionDescriptor(
  val id: String,
  val version: String,
  requiredCapabilities: Set<String> = emptySet(),
) {
  val requiredCapabilities: Set<String>

  init {
    require(EXTENSION_ID.matches(id)) {
      "Extension id must be a lowercase dotted identifier: $id"
    }
    require(SEMVER.matches(version)) {
      "Extension version must follow Semantic Versioning 2.0.0: $version"
    }
    require(requiredCapabilities.all(CAPABILITY_ID::matches)) {
      "Required capability identifiers must be lowercase dotted identifiers"
    }
    this.requiredCapabilities = Collections.unmodifiableSet(LinkedHashSet(requiredCapabilities))
  }

  /**
   * Resolves the extension's declared requirements against capabilities actually provided by the
   * target host. Missing requirements are returned explicitly; an empty/unknown capability set
   * never implies that requirements are satisfied.
   */
  fun resolveCapabilities(availableCapabilities: Set<String>): ExtensionCapabilityResolution {
    require(availableCapabilities.all(CAPABILITY_ID::matches)) {
      "Available capability identifiers must be lowercase dotted identifiers"
    }
    val available = availableCapabilities.toSet()
    val missing = requiredCapabilities - available
    return ExtensionCapabilityResolution(
      extensionId = id,
      required = requiredCapabilities,
      available = available,
      missing = missing,
    )
  }

  operator fun component1(): String = id
  operator fun component2(): String = version
  operator fun component3(): Set<String> = requiredCapabilities

  fun copy(
    id: String = this.id,
    version: String = this.version,
    requiredCapabilities: Set<String> = this.requiredCapabilities,
  ): EditorExtensionDescriptor = EditorExtensionDescriptor(id, version, requiredCapabilities)

  override fun equals(other: Any?): Boolean =
    other is EditorExtensionDescriptor &&
      id == other.id &&
      version == other.version &&
      requiredCapabilities == other.requiredCapabilities

  override fun hashCode(): Int =
    31 * (31 * id.hashCode() + version.hashCode()) + requiredCapabilities.hashCode()

  override fun toString(): String =
    "EditorExtensionDescriptor(id=$id, version=$version, requiredCapabilities=$requiredCapabilities)"

  companion object {
    private val EXTENSION_ID = Regex("^[a-z0-9]+(?:[.-][a-z0-9]+)*$")
    private val CAPABILITY_ID = Regex("^[a-z][a-z0-9]*(?:[.-][a-z0-9]+)*$")
    private val SEMVER = Regex(
      "^(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)" +
        "(?:-((?:0|[1-9][0-9]*|[0-9A-Za-z-]*[A-Za-z-][0-9A-Za-z-]*)(?:\\.(?:0|[1-9][0-9]*|[0-9A-Za-z-]*[A-Za-z-][0-9A-Za-z-]*))*))?" +
        "(?:\\+[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?$",
    )
  }
}

/** Immutable result of resolving an extension's required capabilities. */
class ExtensionCapabilityResolution internal constructor(
  val extensionId: String,
  required: Set<String>,
  available: Set<String>,
  missing: Set<String>,
) {
  val required: Set<String> = Collections.unmodifiableSet(LinkedHashSet(required))
  val available: Set<String> = Collections.unmodifiableSet(LinkedHashSet(available))
  val missing: Set<String> = Collections.unmodifiableSet(LinkedHashSet(missing))

  val isSatisfied: Boolean get() = missing.isEmpty()

  init {
    require(extensionId.isNotBlank())
    require(this.missing == this.required - this.available) {
      "Missing capabilities must equal required capabilities not provided by the host"
    }
  }

  override fun equals(other: Any?): Boolean =
    other is ExtensionCapabilityResolution &&
      extensionId == other.extensionId &&
      required == other.required &&
      available == other.available &&
      missing == other.missing

  override fun hashCode(): Int =
    31 * (31 * (31 * extensionId.hashCode() + required.hashCode()) + available.hashCode()) +
      missing.hashCode()

  override fun toString(): String =
    "ExtensionCapabilityResolution(extensionId=$extensionId, required=$required, available=$available, missing=$missing)"
}

/**
 * A validated pairing of executable extension and its declared metadata.
 *
 * This is a registration value, not a registry implementation. The host owns collision handling,
 * enable/disable state, persistence and extension-wide disposal. Keeping those policies outside
 * editor-api prevents the stable contract module from owning an extension runtime.
 */
class EditorExtensionRegistration(
  val extension: EditorExtension,
  val descriptor: EditorExtensionDescriptor,
) {
  init {
    require(extension.id == descriptor.id) {
      "Extension implementation id ${extension.id} does not match descriptor id ${descriptor.id}"
    }
    require(extension.displayName.isNotBlank()) {
      "Extension displayName must not be blank"
    }
  }

  /** Priority is captured at registration so ordering cannot drift after publication. */
  val priority: Int = extension.priority

  companion object {
    /** Higher priority first; extension ID provides deterministic tie-breaking. */
    val ORDER: Comparator<EditorExtensionRegistration> =
      compareByDescending<EditorExtensionRegistration> { it.priority }
        .thenBy { it.descriptor.id }
  }
}

/** Takes an immediate immutable snapshot of session-scoped handlers returned by an extension. */
fun EditorExtension.snapshotCommandHandlers(session: EditorSession): List<EditorCommandHandler> =
  Collections.unmodifiableList(ArrayList(commandHandlers(session)))
