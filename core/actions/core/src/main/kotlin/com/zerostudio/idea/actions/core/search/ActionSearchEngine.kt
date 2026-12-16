package com.zerostudio.idea.actions.core.search

import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.shortcut.ShortcutScope
import java.text.Normalizer
import java.util.Collections
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Optional host-provided transliterator for languages whose initials are not represented by
 * Latin characters. Android hosts can use ICU/Pinyin libraries; Core remains pure Kotlin/JVM.
 */
fun interface ActionPinyinInitialsProvider {
  fun initials(text: String): Collection<String>
}

/** Searchable, renderer-independent projection of an ActionDefinition. */
class ActionSearchDocument(
  val definition: ActionDefinition,
  categoryPath: Collection<String> = emptyList(),
  aliases: Collection<String> = definition.aliases,
  tags: Collection<String> = definition.keywords,
  pinyinInitials: Collection<String> = definition.pinyinInitials,
  scopes: Collection<ShortcutScope> = definition.shortcuts.map { it.scope },
  val instanceKey: String = definition.id.value,
) {
  val categoryPath: List<String> = immutableStrings(categoryPath)
  val aliases: List<String> = immutableStrings(aliases)
  val tags: List<String> = immutableStrings(tags)
  val pinyinInitials: List<String> = immutableStrings(pinyinInitials)
  val scopes: Set<ShortcutScope> = Collections.unmodifiableSet(scopes.toSet())

  val category: String get() = categoryPath.joinToString(" › ")

  init { require(instanceKey.isNotBlank()) { "Search document instanceKey cannot be blank" } }

  private fun immutableStrings(values: Collection<String>): List<String> =
    Collections.unmodifiableList(values.map(String::trim).filter(String::isNotEmpty).distinct())
}

data class ActionSearchFilters(
  /** Exact category-path filter; null means all categories. */
  val categoryPath: String? = null,
  /** Only commands whose shortcut scope is active in this scope are retained. */
  val shortcutScope: ShortcutScope? = null,
)

data class ActionSearchMatch(
  val document: ActionSearchDocument,
  val score: Double,
  val matchedFields: Set<String>,
  /** Character offsets in the original title, suitable for Compose match highlighting. */
  val matchedTitleIndices: Set<Int>,
)

/** Tunable ranking parameters; time decay uses a half-life rather than a hard expiry. */
data class ActionSearchRanking(
  val titleWeight: Double = 100.0,
  val aliasWeight: Double = 92.0,
  val pinyinWeight: Double = 90.0,
  val tagWeight: Double = 82.0,
  val categoryWeight: Double = 68.0,
  val subtitleWeight: Double = 54.0,
  val descriptionWeight: Double = 38.0,
  val idWeight: Double = 26.0,
  val historyFrequencyWeight: Double = 5.0,
  val historyRecencyWeight: Double = 18.0,
  val historyFrequencyCap: Double = 18.0,
  val historyHalfLifeMillis: Long = 7L * 24L * 60L * 60L * 1_000L,
) {
  init {
    require(
      listOf(
        titleWeight, aliasWeight, pinyinWeight, tagWeight, categoryWeight, subtitleWeight,
        descriptionWeight, idWeight, historyFrequencyWeight, historyRecencyWeight,
        historyFrequencyCap,
      ).all { it >= 0.0 && it.isFinite() },
    )
    require(historyHalfLifeMillis > 0L)
  }
}

internal data class ActionSearchField(
  val name: String,
  val value: String,
  val weight: Double,
)

internal data class IndexedActionSearchDocument(
  val document: ActionSearchDocument,
  val fields: List<ActionSearchField>,
)

/** Precomputed immutable search fields; expensive pinyin conversion runs only at index creation. */
class ActionSearchIndex internal constructor(
  entries: Collection<IndexedActionSearchDocument>,
) {
  internal val entries: List<IndexedActionSearchDocument> =
    Collections.unmodifiableList(entries.toList())
}

/**
 * Multi-field fuzzy search with acronym/camel-hump matching and history-aware ranking.
 *
 * Prepare an [ActionSearchIndex] once per immutable Action tree snapshot. Repeated keystrokes then
 * reuse precomputed fields and pinyin initials instead of retransliterating every command.
 */
class ActionSearchEngine(
  private val ranking: ActionSearchRanking = ActionSearchRanking(),
  private val pinyinInitialsProvider: ActionPinyinInitialsProvider? = null,
  private val clockMillis: () -> Long = System::currentTimeMillis,
) {
  fun index(documents: Collection<ActionSearchDocument>): ActionSearchIndex {
    return ActionSearchIndex(documents.map { document ->
      IndexedActionSearchDocument(document, fieldsFor(document))
    })
  }

  fun search(
    query: String,
    documents: Collection<ActionSearchDocument>,
    history: ActionHistorySnapshot = ActionHistorySnapshot.Empty,
    filters: ActionSearchFilters = ActionSearchFilters(),
    nowMillis: Long = clockMillis(),
  ): List<ActionSearchMatch> = search(
    query = query,
    index = index(documents),
    history = history,
    filters = filters,
    nowMillis = nowMillis,
  )

  fun search(
    query: String,
    index: ActionSearchIndex,
    history: ActionHistorySnapshot = ActionHistorySnapshot.Empty,
    filters: ActionSearchFilters = ActionSearchFilters(),
    nowMillis: Long = clockMillis(),
  ): List<ActionSearchMatch> {
    require(query.length <= MAX_QUERY_LENGTH) { "Search query cannot exceed $MAX_QUERY_LENGTH characters" }
    require(nowMillis >= 0L)
    val terms = tokenize(query)
    if (query.isNotBlank() && terms.isEmpty()) return emptyList()
    return index.entries.asSequence()
      .filter { indexed -> matchesFilters(indexed.document, filters) }
      .mapNotNull { indexed ->
        matchDocument(indexed, terms, history[indexed.document.definition.id], nowMillis)
      }
      .sortedWith(
        compareByDescending<ActionSearchMatch> { it.score }
          .thenByDescending { it.document.definition.priority }
          .thenBy { it.document.definition.order }
          .thenBy { it.document.definition.id.value },
      )
      .toList()
  }

  private fun fieldsFor(document: ActionSearchDocument): List<ActionSearchField> {
    val definition = document.definition
    return buildList {
      add(ActionSearchField("title", definition.title, ranking.titleWeight))
      definition.subtitle?.let { add(ActionSearchField("subtitle", it, ranking.subtitleWeight)) }
      definition.description?.let { add(ActionSearchField("description", it, ranking.descriptionWeight)) }
      add(ActionSearchField("id", definition.id.value, ranking.idWeight))
      document.aliases.forEach { add(ActionSearchField("alias", it, ranking.aliasWeight)) }
      document.tags.forEach { add(ActionSearchField("tag", it, ranking.tagWeight)) }
      document.categoryPath.forEach { add(ActionSearchField("category", it, ranking.categoryWeight)) }
      document.pinyinInitials.forEach { add(ActionSearchField("pinyin", it, ranking.pinyinWeight)) }
      pinyinInitialsProvider?.let { provider ->
        (listOf(definition.title) + document.categoryPath + document.aliases).forEach { value ->
          runCatching { provider.initials(value) }
            .getOrDefault(emptyList())
            .filter(String::isNotBlank)
            .forEach { add(ActionSearchField("pinyin", it, ranking.pinyinWeight)) }
        }
      }
      acronym(definition.title)?.let {
        add(ActionSearchField("acronym", it, ranking.titleWeight + 4.0))
      }
      document.categoryPath.joinToString(" ").takeIf(String::isNotBlank)?.let { path ->
        acronym(path)?.let {
          add(ActionSearchField("category-acronym", it, ranking.categoryWeight + 4.0))
        }
      }
    }
  }

  private fun matchesFilters(
    document: ActionSearchDocument,
    filters: ActionSearchFilters,
  ): Boolean {
    if (filters.categoryPath != null && document.category != filters.categoryPath) return false
    val activeScope = filters.shortcutScope ?: return true
    return document.scopes.any { it.contains(activeScope) }
  }

  private fun matchDocument(
    indexed: IndexedActionSearchDocument,
    terms: List<String>,
    history: ActionHistoryEntry?,
    nowMillis: Long,
  ): ActionSearchMatch? {
    val document = indexed.document
    val title = document.definition.title
    var textScore = 0.0
    val matchedFields = LinkedHashSet<String>()
    val titleIndices = LinkedHashSet<Int>()

    if (terms.isNotEmpty()) {
      for (term in terms) {
        val best = indexed.fields.mapNotNull { field ->
          fuzzyMatch(term, field.value)?.let { field to it }
        }.maxByOrNull { (field, match) -> field.weight * match.score } ?: return null
        textScore += best.first.weight * best.second.score
        matchedFields += best.first.name
        if (best.first.name == "title") titleIndices += best.second.indices
        if (best.first.name == "acronym") titleIndices += acronymIndices(title, term)
      }
      textScore /= terms.size
    }

    val historyScore = history?.let { historyScore(it, nowMillis) } ?: 0.0
    val priorityScore = document.definition.priority.coerceIn(-100, 100) * 0.05
    return ActionSearchMatch(
      document = document,
      score = textScore + historyScore + priorityScore,
      matchedFields = Collections.unmodifiableSet(matchedFields),
      matchedTitleIndices = Collections.unmodifiableSet(titleIndices),
    )
  }

  private fun historyScore(entry: ActionHistoryEntry, nowMillis: Long): Double {
    val frequency = min(
      ranking.historyFrequencyCap,
      ln(1.0 + entry.invocationCount.toDouble()) * ranking.historyFrequencyWeight,
    )
    val age = max(0L, nowMillis - entry.lastUsedAtMillis)
    val decay = exp(-ln(2.0) * age.toDouble() / ranking.historyHalfLifeMillis.toDouble())
    return frequency + ranking.historyRecencyWeight * decay
  }

  private data class FuzzyMatch(val score: Double, val indices: Set<Int>)

  private fun fuzzyMatch(query: String, candidate: String): FuzzyMatch? {
    val q = normalize(query)
    val c = normalize(candidate)
    if (q.isEmpty() || c.isEmpty() || q.length > c.length) return null
    var queryIndex = 0
    var previousMatch = -2
    var raw = 0.0
    val indices = LinkedHashSet<Int>()
    for (index in c.indices) {
      if (c[index] != q[queryIndex]) continue
      val boundary = index == 0 || !c[index - 1].isLetterOrDigit()
      val contiguous = index == previousMatch + 1
      raw += 1.0 + if (boundary) 1.25 else 0.0
      if (contiguous) raw += 1.1
      if (previousMatch >= 0) raw -= max(0, index - previousMatch - 1) * 0.12
      indices += index
      previousMatch = index
      queryIndex++
      if (queryIndex == q.length) break
    }
    if (queryIndex != q.length) return null
    val ideal = q.length * 3.35
    val compactness = q.length.toDouble() / c.length.toDouble()
    val normalized = (raw / ideal * 0.78 + compactness * 0.22).coerceIn(0.0, 1.0)
    val prefixBonus = if (c.startsWith(q)) 0.12 else 0.0
    val exactBonus = if (c == q) 0.22 else 0.0
    return FuzzyMatch((normalized + prefixBonus + exactBonus).coerceAtMost(1.0), indices)
  }

  private fun normalize(value: String): String =
    Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
      .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }

  private fun acronym(value: String): String? {
    val words = splitWords(value)
    return words.mapNotNull { it.firstOrNull()?.lowercaseChar() }.joinToString("")
      .takeIf(String::isNotBlank)
  }

  private fun acronymIndices(title: String, query: String): Set<Int> {
    val result = LinkedHashSet<Int>()
    val words = splitWordsWithOffsets(title)
    query.forEachIndexed { index, char ->
      words.getOrNull(index)?.let { (word, start) ->
        if (word.firstOrNull()?.lowercaseChar() == char.lowercaseChar()) result += start
      }
    }
    return result
  }

  private fun splitWords(value: String): List<String> =
    splitWordsWithOffsets(value).map { it.first }

  private fun splitWordsWithOffsets(value: String): List<Pair<String, Int>> {
    val words = ArrayList<Pair<String, Int>>()
    var start = -1
    for (index in value.indices) {
      val current = value[index]
      val previous = value.getOrNull(index - 1)
      val next = value.getOrNull(index + 1)
      val separator = !current.isLetterOrDigit()
      val camelBoundary = current.isUpperCase() && previous?.isLowerCase() == true
      val acronymBoundary = current.isUpperCase() && previous?.isUpperCase() == true &&
        next?.isLowerCase() == true
      if (separator || camelBoundary || acronymBoundary) {
        if (start >= 0) {
          words += value.substring(start, index) to start
          start = -1
        }
      }
      if (!separator && start < 0) start = index
    }
    if (start >= 0) words += value.substring(start) to start
    return words
  }

  private fun tokenize(query: String): List<String> =
    query.trim().split(Regex("[^\\p{L}\\p{N}]+"))
      .map { it.trim() }
      .filter(String::isNotEmpty)

  private companion object {
    const val MAX_QUERY_LENGTH = 256
  }
}
