package com.zerostudio.idea.editor.language.tree

import java.util.Collections
import java.util.LinkedHashMap
import java.util.LinkedHashSet

@JvmInline
value class LanguageElementTypeId(val value: String) {
  init { require(value.isNotBlank()) { "Element type ID must not be blank" } }
  override fun toString(): String = value
}

enum class LanguageElementShape {
  FILE, COMPOSITE, LEAF, LAZY_COMPOSITE, REPARSEABLE_COMPOSITE, REPARSEABLE_LEAF,
}

interface LanguageElementType {
  val id: LanguageElementTypeId
  val languageId: String
  val debugName: String
  val shape: LanguageElementShape
  val isWhitespace: Boolean get() = false
  val isComment: Boolean get() = false
  val isError: Boolean get() = false
}

data class FileElementType(
  override val id: LanguageElementTypeId,
  override val languageId: String,
  override val debugName: String,
) : LanguageElementType {
  override val shape = LanguageElementShape.FILE
  init { require(languageId.isNotBlank()); require(debugName.isNotBlank()) }
}

data class CompositeElementType(
  override val id: LanguageElementTypeId,
  override val languageId: String,
  override val debugName: String,
  val supportsLazyParsing: Boolean = false,
  val supportsIncrementalReparse: Boolean = false,
  override val isError: Boolean = false,
) : LanguageElementType {
  override val shape: LanguageElementShape
    get() = when {
      supportsLazyParsing -> LanguageElementShape.LAZY_COMPOSITE
      supportsIncrementalReparse -> LanguageElementShape.REPARSEABLE_COMPOSITE
      else -> LanguageElementShape.COMPOSITE
    }
  init { require(languageId.isNotBlank()); require(debugName.isNotBlank()) }
}

data class LeafElementType(
  override val id: LanguageElementTypeId,
  override val languageId: String,
  override val debugName: String,
  override val isWhitespace: Boolean = false,
  override val isComment: Boolean = false,
  override val isError: Boolean = false,
  val supportsIncrementalReparse: Boolean = false,
) : LanguageElementType {
  override val shape
    get() = if (supportsIncrementalReparse) {
      LanguageElementShape.REPARSEABLE_LEAF
    } else {
      LanguageElementShape.LEAF
    }
  init {
    require(languageId.isNotBlank()); require(debugName.isNotBlank())
    require(listOf(isWhitespace, isComment, isError).count { it } <= 1)
  }
}

class LanguageElementTypeRegistry private constructor(
  val languageId: String,
  types: Map<LanguageElementTypeId, LanguageElementType>,
) {
  private val types = Collections.unmodifiableMap(LinkedHashMap(types))
  val size: Int get() = types.size
  fun find(id: LanguageElementTypeId): LanguageElementType? = types[id]
  fun require(id: LanguageElementTypeId): LanguageElementType =
    types[id] ?: throw NoSuchElementException("Unknown element type '$id' for language '$languageId'")
  fun all(): List<LanguageElementType> = Collections.unmodifiableList(types.values.toList())

  class Builder(private val languageId: String) {
    private val types = LinkedHashMap<LanguageElementTypeId, LanguageElementType>()
    private var built = false
    init { require(languageId.isNotBlank()) }

    fun register(type: LanguageElementType): Builder {
      check(!built) { "Element type registry builder is already consumed" }
      require(type.languageId == languageId) {
        "Element type '${type.id}' belongs to '${type.languageId}', expected '$languageId'"
      }
      require(types.putIfAbsent(type.id, type) == null) {
        "Duplicate element type ID '${type.id}' for language '$languageId'"
      }
      return this
    }

    fun build(): LanguageElementTypeRegistry {
      check(!built) { "Element type registry builder is already consumed" }
      built = true
      require(types.isNotEmpty()) { "An element type registry cannot be empty" }
      require(types.values.count { it.shape == LanguageElementShape.FILE } == 1) {
        "A language element type registry must contain exactly one file root type"
      }
      return LanguageElementTypeRegistry(languageId, types)
    }
  }

  companion object { fun builder(languageId: String) = Builder(languageId) }
}

class LanguageTokenSet private constructor(
  private val ids: Set<LanguageElementTypeId>,
) : Iterable<LanguageElementTypeId> {
  val size: Int get() = ids.size
  val isEmpty: Boolean get() = ids.isEmpty()
  operator fun contains(type: LanguageElementType): Boolean = type.id in ids
  operator fun contains(id: LanguageElementTypeId): Boolean = id in ids
  fun union(other: LanguageTokenSet) = of(ids + other.ids)
  fun intersect(other: LanguageTokenSet) = of(ids.intersect(other.ids))
  fun subtract(other: LanguageTokenSet) = of(ids - other.ids)
  fun isDisjoint(other: LanguageTokenSet) = ids.intersect(other.ids).isEmpty()
  fun toSet(): Set<LanguageElementTypeId> = ids
  override fun iterator() = ids.iterator()
  override fun equals(other: Any?) = other is LanguageTokenSet && ids == other.ids
  override fun hashCode() = ids.hashCode()
  override fun toString() = "LanguageTokenSet($ids)"

  companion object {
    val EMPTY = LanguageTokenSet(emptySet())
    fun of(id: LanguageElementTypeId): LanguageTokenSet = of(listOf(id))
    fun of(first: LanguageElementTypeId, second: LanguageElementTypeId): LanguageTokenSet = of(listOf(first, second))
    fun of(first: LanguageElementTypeId, second: LanguageElementTypeId, third: LanguageElementTypeId): LanguageTokenSet = of(listOf(first, second, third))
    fun of(first: LanguageElementTypeId, second: LanguageElementTypeId, third: LanguageElementTypeId, fourth: LanguageElementTypeId): LanguageTokenSet = of(listOf(first, second, third, fourth))
    fun of(ids: Iterable<LanguageElementTypeId>): LanguageTokenSet {
      val copy = LinkedHashSet<LanguageElementTypeId>()
      ids.forEach(copy::add)
      return if (copy.isEmpty()) EMPTY else LanguageTokenSet(Collections.unmodifiableSet(copy))
    }
    fun fromTypes(types: Iterable<LanguageElementType>) = of(types.map { it.id })
  }
}

class ParentAwareLanguageTokenSet(
  private val languageId: String,
  private val tokens: LanguageTokenSet,
  private val allowedParentTypes: LanguageTokenSet = LanguageTokenSet.EMPTY,
) {
  init { require(languageId.isNotBlank()) }
  fun accepts(type: LanguageElementType, parentType: LanguageElementType?): Boolean {
    if (type.languageId != languageId || type !in tokens) return false
    if (allowedParentTypes.isEmpty) return true
    return parentType != null &&
      parentType.languageId == languageId &&
      parentType.id in allowedParentTypes
  }
}

data class ReparseRequest(
  val oldType: LanguageElementTypeId,
  val newType: LanguageElementTypeId,
  val oldRangeStart: Long,
  val oldRangeEnd: Long,
  val newRangeStart: Long,
  val newRangeEnd: Long,
  val oldTextHash: Long,
  val newTextHash: Long,
) {
  init {
    require(oldRangeStart >= 0L && oldRangeEnd >= oldRangeStart)
    require(newRangeStart >= 0L && newRangeEnd >= newRangeStart)
  }
  val rangeLengthChanged: Boolean
    get() = oldRangeEnd - oldRangeStart != newRangeEnd - newRangeStart
}

sealed interface ReparseDecision {
  data object ReuseUnchanged : ReparseDecision
  data object ReparseInPlace : ReparseDecision
  data object RebuildSubtree : ReparseDecision
  data class Reject(val reason: String) : ReparseDecision {
    init { require(reason.isNotBlank()) }
  }
}

fun interface IncrementalReparsePolicy {
  fun decide(request: ReparseRequest): ReparseDecision
}

enum class LazyParseState { UNPARSED, PARSING, PARSED, FAILED }

/** Lazy implementations publish a complete immutable child list atomically. */
interface LazyCompositeNode {
  val elementType: LanguageElementTypeId
  val state: LazyParseState
  fun materializeChildren(cancellation: () -> Unit = {}): List<String>
}
