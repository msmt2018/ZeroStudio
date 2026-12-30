package com.zerostudio.idea.editor.api.encoding

import com.zerostudio.idea.editor.api.model.TextEncodingId
import java.nio.charset.Charset
import java.util.Collections
import java.util.LinkedHashSet

enum class TextEncodingFamily {
  UNICODE,
  LEGACY_SINGLE_BYTE,
  LEGACY_MULTIBYTE,
  STATEFUL,
  CUSTOM,
}

/**
 * Immutable description of a usable charset.
 *
 * The aliases collection is copied and exposed as an unmodifiable snapshot. This value retains
 * the former data-class component, copy and structural equality semantics for source compatibility.
 */
class TextEncodingDescriptor(
  val id: TextEncodingId,
  val displayName: String,
  aliases: Set<String>,
  val family: TextEncodingFamily,
  val averageBytesPerCharacter: Float,
  val maximumBytesPerCharacter: Float,
  val isUnicode: Boolean,
  val isStateful: Boolean = false,
) {
  val aliases: Set<String> = Collections.unmodifiableSet(LinkedHashSet(aliases))

  init {
    require(displayName.isNotBlank())
    require(this.aliases.none { it.isBlank() })
    require(averageBytesPerCharacter.isFinite() && averageBytesPerCharacter > 0f)
    require(maximumBytesPerCharacter.isFinite() &&
      maximumBytesPerCharacter >= averageBytesPerCharacter)
  }

  operator fun component1(): TextEncodingId = id
  operator fun component2(): String = displayName
  operator fun component3(): Set<String> = aliases
  operator fun component4(): TextEncodingFamily = family
  operator fun component5(): Float = averageBytesPerCharacter
  operator fun component6(): Float = maximumBytesPerCharacter
  operator fun component7(): Boolean = isUnicode
  operator fun component8(): Boolean = isStateful

  fun copy(
    id: TextEncodingId = this.id,
    displayName: String = this.displayName,
    aliases: Set<String> = this.aliases,
    family: TextEncodingFamily = this.family,
    averageBytesPerCharacter: Float = this.averageBytesPerCharacter,
    maximumBytesPerCharacter: Float = this.maximumBytesPerCharacter,
    isUnicode: Boolean = this.isUnicode,
    isStateful: Boolean = this.isStateful,
  ): TextEncodingDescriptor = TextEncodingDescriptor(
    id, displayName, aliases, family, averageBytesPerCharacter, maximumBytesPerCharacter,
    isUnicode, isStateful,
  )

  override fun equals(other: Any?): Boolean =
    other is TextEncodingDescriptor &&
      id == other.id &&
      displayName == other.displayName &&
      aliases == other.aliases &&
      family == other.family &&
      averageBytesPerCharacter == other.averageBytesPerCharacter &&
      maximumBytesPerCharacter == other.maximumBytesPerCharacter &&
      isUnicode == other.isUnicode &&
      isStateful == other.isStateful

  override fun hashCode(): Int {
    var result = id.hashCode()
    result = 31 * result + displayName.hashCode()
    result = 31 * result + aliases.hashCode()
    result = 31 * result + family.hashCode()
    result = 31 * result + averageBytesPerCharacter.hashCode()
    result = 31 * result + maximumBytesPerCharacter.hashCode()
    result = 31 * result + isUnicode.hashCode()
    result = 31 * result + isStateful.hashCode()
    return result
  }

  override fun toString(): String =
    "TextEncodingDescriptor(id=$id, displayName=$displayName, aliases=$aliases, " +
      "family=$family, averageBytesPerCharacter=$averageBytesPerCharacter, " +
      "maximumBytesPerCharacter=$maximumBytesPerCharacter, isUnicode=$isUnicode, " +
      "isStateful=$isStateful)"
}

/** A provider contributes real JVM Charset implementations, not name-only placeholders. */
interface TextEncodingProvider {
  val providerId: String
  fun charsets(): Collection<Charset>
}

interface TextEncodingRegistry {
  fun all(): List<TextEncodingDescriptor>
  fun find(id: TextEncodingId): TextEncodingDescriptor?
  fun resolve(nameOrAlias: String): TextEncodingResolution
  fun charset(id: TextEncodingId): Charset?
}

sealed interface TextEncodingResolution {
  data class Found(val descriptor: TextEncodingDescriptor) : TextEncodingResolution
  data class Ambiguous(val name: String, val candidates: List<TextEncodingDescriptor>) :
    TextEncodingResolution
  data class Unsupported(val name: String) : TextEncodingResolution
}

/** Exposes every charset registered with the active Java/Android runtime. */
class PlatformCharsetProvider : TextEncodingProvider {
  override val providerId: String = "platform-charsets"

  override fun charsets(): Collection<Charset> = try {
    Charset.availableCharsets().values.toList()
  } catch (_: UnsupportedOperationException) {
    // A broken optional charset provider must not prevent opening documents with core encodings.
    listOf(
      Charset.forName("UTF-8"),
      Charset.forName("UTF-16"),
      Charset.forName("ISO-8859-1"),
      Charset.forName("US-ASCII"),
    )
  }
}

/**
 * Immutable registry snapshot. Additional providers can be supplied by the host for ICU,
 * juniversalchardet companion codecs, vendor charsets or application-specific encodings.
 */
class CompositeTextEncodingRegistry(
  providers: Collection<TextEncodingProvider> = listOf(PlatformCharsetProvider()),
) : TextEncodingRegistry {
  private val charsetById: Map<TextEncodingId, Charset>
  private val descriptorById: Map<TextEncodingId, TextEncodingDescriptor>
  private val names: Map<String, List<TextEncodingDescriptor>>

  init {
    require(providers.map { it.providerId }.distinct().size == providers.size) {
      "Encoding provider IDs must be unique"
    }

    val charsets = linkedMapOf<TextEncodingId, Charset>()
    providers.forEach { provider ->
      provider.charsets().forEach { charset ->
        val id = TextEncodingId(charset.name())
        val previous = charsets.putIfAbsent(id, charset)
        require(previous == null || previous.name().equals(charset.name(), ignoreCase = true)) {
          "Conflicting charset implementations for canonical name ${id.canonicalName}"
        }
      }
    }

    val usableCharsets = linkedMapOf<TextEncodingId, Charset>()
    val descriptors = linkedMapOf<TextEncodingId, TextEncodingDescriptor>()
    charsets.forEach { (id, charset) ->
      // Some Android/JVM charset providers expose aliases through unsupported provider hooks.
      // Canonical names remain authoritative; an unavailable alias set must not disable the
      // entire registry.
      val aliases = java.util.TreeSet(String.CASE_INSENSITIVE_ORDER)
      try {
        charset.aliases().forEach { alias -> aliases.add(alias) }
      } catch (_: UnsupportedOperationException) {
        // Canonical names remain available when a provider does not expose aliases.
      }
      val canonical = id.canonicalName.uppercase()
      val unicode = canonical.startsWith("UTF-") || canonical.startsWith("UTF")
      val stateful = canonical.contains("2022") || canonical.contains("HZ-")
      val metrics = try {
        val encoder = charset.newEncoder()
        encoder.averageBytesPerChar() to encoder.maxBytesPerChar()
      } catch (_: UnsupportedOperationException) {
        fallbackMetrics(canonical, unicode)
      }
      val averageBytesPerCharacter = metrics.first
      val maximumBytesPerCharacter = metrics.second
      val family = when {
        unicode -> TextEncodingFamily.UNICODE
        stateful -> TextEncodingFamily.STATEFUL
        maximumBytesPerCharacter <= 1f -> TextEncodingFamily.LEGACY_SINGLE_BYTE
        else -> TextEncodingFamily.LEGACY_MULTIBYTE
      }
      usableCharsets[id] = charset
      descriptors[id] = TextEncodingDescriptor(
        id = id,
        displayName = id.canonicalName,
        aliases = aliases,
        family = family,
        averageBytesPerCharacter = averageBytesPerCharacter,
        maximumBytesPerCharacter = maximumBytesPerCharacter,
        isUnicode = unicode,
        isStateful = stateful,
      )
      usableCharsets[id] = charset
    }

    charsetById = Collections.unmodifiableMap(usableCharsets)
    descriptorById = Collections.unmodifiableMap(descriptors)
    val mutableNames = linkedMapOf<String, MutableList<TextEncodingDescriptor>>()
    descriptors.values.forEach { descriptor ->
      (descriptor.aliases + descriptor.id.canonicalName).forEach { name ->
        mutableNames.getOrPut(normalize(name)) { mutableListOf() }.add(descriptor)
      }
    }
    names = mutableNames.mapValues { (_, values) ->
      Collections.unmodifiableList(values.distinctBy { it.id }.sortedBy { it.id.canonicalName })
    }
  }

  override fun all(): List<TextEncodingDescriptor> = Collections.unmodifiableList(
    descriptorById.values.sortedBy { it.id.canonicalName },
  )

  override fun find(id: TextEncodingId): TextEncodingDescriptor? =
    descriptorById.entries.firstOrNull {
      it.key.canonicalName.equals(id.canonicalName, ignoreCase = true)
    }?.value

  override fun resolve(nameOrAlias: String): TextEncodingResolution {
    require(nameOrAlias.isNotBlank())
    val candidates = names[normalize(nameOrAlias)].orEmpty()
    return when (candidates.size) {
      0 -> TextEncodingResolution.Unsupported(nameOrAlias)
      1 -> TextEncodingResolution.Found(candidates.single())
      else -> TextEncodingResolution.Ambiguous(
        nameOrAlias,
        Collections.unmodifiableList(candidates.toList()),
      )
    }
  }

  override fun charset(id: TextEncodingId): Charset? =
    charsetById.entries.firstOrNull {
      it.key.canonicalName.equals(id.canonicalName, ignoreCase = true)
    }?.value

  private fun fallbackMetrics(canonicalName: String, unicode: Boolean): Pair<Float, Float> =
    when {
      canonicalName.startsWith("UTF-8") -> 3f to 4f
      canonicalName.startsWith("UTF-16") -> 2f to 4f
      canonicalName.startsWith("UTF-32") -> 4f to 4f
      unicode -> 2f to 4f
      else -> 1.5f to 4f
    }

  private fun normalize(value: String): String =
    value.trim().replace('_', '-').replace(" ", "").lowercase()
}
