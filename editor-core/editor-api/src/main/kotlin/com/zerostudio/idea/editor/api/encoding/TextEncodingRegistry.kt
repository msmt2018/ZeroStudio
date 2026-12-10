package com.zerostudio.idea.editor.api.encoding

import com.zerostudio.idea.editor.api.model.TextEncodingId
import java.nio.charset.Charset

enum class TextEncodingFamily {
  UNICODE,
  LEGACY_SINGLE_BYTE,
  LEGACY_MULTIBYTE,
  STATEFUL,
  CUSTOM,
}

data class TextEncodingDescriptor(
  val id: TextEncodingId,
  val displayName: String,
  val aliases: Set<String>,
  val family: TextEncodingFamily,
  val averageBytesPerCharacter: Float,
  val maximumBytesPerCharacter: Float,
  val isUnicode: Boolean,
  val isStateful: Boolean = false,
) {
  init {
    require(displayName.isNotBlank())
    require(aliases.none { it.isBlank() })
    require(averageBytesPerCharacter.isFinite() && averageBytesPerCharacter > 0f)
    require(maximumBytesPerCharacter.isFinite() &&
      maximumBytesPerCharacter >= averageBytesPerCharacter)
  }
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

  override fun charsets(): Collection<Charset> = Charset.availableCharsets().values.toList()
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

    val descriptors = charsets.mapValues { (id, charset) ->
      val aliases = charset.aliases().toSortedSet(String.CASE_INSENSITIVE_ORDER)
      val canonical = id.canonicalName.uppercase()
      val unicode = canonical.startsWith("UTF-") || canonical.startsWith("UTF")
      val stateful = canonical.contains("2022") || canonical.contains("HZ-")
      val encoder = charset.newEncoder()
      val averageBytesPerCharacter = encoder.averageBytesPerChar()
      val maximumBytesPerCharacter = encoder.maxBytesPerChar()
      val family = when {
        unicode -> TextEncodingFamily.UNICODE
        stateful -> TextEncodingFamily.STATEFUL
        maximumBytesPerCharacter <= 1f -> TextEncodingFamily.LEGACY_SINGLE_BYTE
        else -> TextEncodingFamily.LEGACY_MULTIBYTE
      }
      TextEncodingDescriptor(
        id = id,
        displayName = id.canonicalName,
        aliases = aliases,
        family = family,
        averageBytesPerCharacter = averageBytesPerCharacter,
        maximumBytesPerCharacter = maximumBytesPerCharacter,
        isUnicode = unicode,
        isStateful = stateful,
      )
    }

    charsetById = charsets.toMap()
    descriptorById = descriptors
    val mutableNames = linkedMapOf<String, MutableList<TextEncodingDescriptor>>()
    descriptors.values.forEach { descriptor ->
      (descriptor.aliases + descriptor.id.canonicalName).forEach { name ->
        mutableNames.getOrPut(normalize(name)) { mutableListOf() }.add(descriptor)
      }
    }
    names = mutableNames.mapValues { (_, values) ->
      values.distinctBy { it.id }.sortedBy { it.id.canonicalName }
    }
  }

  override fun all(): List<TextEncodingDescriptor> =
    descriptorById.values.sortedBy { it.id.canonicalName }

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
      else -> TextEncodingResolution.Ambiguous(nameOrAlias, candidates)
    }
  }

  override fun charset(id: TextEncodingId): Charset? =
    charsetById.entries.firstOrNull {
      it.key.canonicalName.equals(id.canonicalName, ignoreCase = true)
    }?.value

  private fun normalize(value: String): String =
    value.trim().replace('_', '-').replace(" ", "").lowercase()
}
