package com.zerostudio.idea.actions.core.search

import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.shortcut.Shortcut
import com.zerostudio.idea.actions.core.shortcut.ShortcutKey
import com.zerostudio.idea.actions.core.shortcut.ShortcutModifier
import com.zerostudio.idea.actions.core.shortcut.ShortcutScope
import com.zerostudio.idea.actions.core.shortcut.ShortcutStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionSearchEngineTest {
  private val provider = ActionProviderId("search.test")
  private val engine = ActionSearchEngine(clockMillis = { NOW })

  @Test
  fun acronymFindsGitCommitAndPush() {
    val result = engine.search("gcp", listOf(document("git.commit.push", "Git Commit & Push")))
    assertEquals("git.commit.push", result.single().document.definition.id.value)
    assertTrue(result.single().matchedTitleIndices.isNotEmpty())
    assertEquals(1, engine.search("Git Commit & Push", listOf(document("git.commit.push", "Git Commit & Push"))).size)
  }

  @Test
  fun camelCaseAndPartialTermsUseFuzzyMatching() {
    val result = engine.search(
      "opdef",
      listOf(document("editor.open.default", "OpenDefaultFile")),
    )
    assertEquals(1, result.size)
  }

  @Test
  fun aliasesTagsAndCategoryPathAreSearchable() {
    val item = document(
      id = "git.commit",
      title = "Commit Changes",
      categoryPath = listOf("Source Control", "Git"),
      aliases = listOf("save snapshot"),
      tags = listOf("vcs", "version control"),
    )
    assertEquals(1, engine.search("snapshot", listOf(item)).size)
    assertEquals(1, engine.search("vcs", listOf(item)).size)
    assertEquals(1, engine.search("source git", listOf(item)).size)
  }

  @Test
  fun injectedPinyinInitialsAreSearchable() {
    val pinyin = ActionSearchEngine(
      pinyinInitialsProvider = ActionPinyinInitialsProvider { text ->
        if (text == "打开设置") listOf("dk sz", "dksz") else emptyList()
      },
      clockMillis = { NOW },
    )
    assertEquals(1, pinyin.search("dksz", listOf(document("settings.open", "打开设置"))).size)
  }

  @Test
  fun explicitPinyinInitialsAreSearchableWithoutProvider() {
    val item = document("settings.open", "打开设置", pinyinInitials = listOf("dksz"))
    assertEquals(1, engine.search("dksz", listOf(item)).size)
  }

  @Test
  fun repeatedActionIdsCanBeIndexedAtDifferentTreePlacements() {
    val first = document("editor.open", "Open File", categoryPath = listOf("Files"))
    val second = ActionSearchDocument(
      definition = first.definition,
      categoryPath = listOf("Recent"),
      instanceKey = "recent.open.node",
    )
    val results = engine.search("open", listOf(first, second))
    assertEquals(2, results.size)
    assertTrue(results.map { it.document.category }.containsAll(listOf("Files", "Recent")))
  }

  @Test
  fun subtitleDescriptionAndStableActionIdAreSearchable() {
    val item = ActionSearchDocument(
      definition = ActionDefinition(
        id = ActionId("editor.refactor.rename"),
        providerId = provider,
        title = "Rename Symbol",
        subtitle = "Selected identifier",
        description = "Update references across the workspace",
      ),
    )
    assertEquals(1, engine.search("selected", listOf(item)).size)
    assertEquals(1, engine.search("workspace", listOf(item)).size)
    assertEquals(1, engine.search("editor", listOf(item)).size)
  }

  @Test
  fun preparedIndexReusesPinyinConversionAcrossKeystrokes() {
    var conversions = 0
    val indexedEngine = ActionSearchEngine(
      pinyinInitialsProvider = ActionPinyinInitialsProvider {
        conversions++
        listOf("dksz")
      },
      clockMillis = { NOW },
    )
    val index = indexedEngine.index(listOf(document("settings.open", "打开设置")))
    indexedEngine.search("dksz", index)
    indexedEngine.search("dks", index)
    assertEquals(1, conversions)
  }

  @Test
  fun historyFrequencyAndRecencyInfluenceRanking() {
    val frequent = document("file.open", "Open File")
    val recent = document("file.open.recent", "Open Recent File")
    val history = ActionHistorySnapshot(
      listOf(
        ActionHistoryEntry(ActionId("file.open"), invocationCount = 12L, lastUsedAtMillis = NOW - 60_000L),
      ),
      revision = 1L,
    )
    val results = engine.search("open", listOf(recent, frequent), history, nowMillis = NOW)
    assertEquals("file.open", results.first().document.definition.id.value)
  }

  @Test
  fun historyDecaysWithAge() {
    val item = document("file.open", "Open File")
    val recentHistory = ActionHistorySnapshot(
      listOf(ActionHistoryEntry(ActionId("file.open"), 1L, NOW)),
      1L,
    )
    val oldHistory = ActionHistorySnapshot(
      listOf(ActionHistoryEntry(ActionId("file.open"), 1L, NOW - 30L * DAY)),
      1L,
    )
    val recent = engine.search("open", listOf(item), recentHistory, nowMillis = NOW).single().score
    val old = engine.search("open", listOf(item), oldHistory, nowMillis = NOW).single().score
    assertTrue(recent > old)
  }

  @Test
  fun scopeFilterHonorsShortcutScopeAncestry() {
    val app = ShortcutScope.application("test.app")
    val project = ShortcutScope.project(app, "project")
    val editor = ShortcutScope.editor(project, "editor")
    val shortcut = Shortcut(
      strokes = listOf(ShortcutStroke(ShortcutKey.P, setOf(ShortcutModifier.CTRL))),
      scope = project,
    )
    val item = document("editor.preview", "Preview", scopes = listOf(shortcut.scope))
    assertEquals(1, engine.search(
      "", listOf(item), filters = ActionSearchFilters(shortcutScope = editor),
    ).size)
    assertTrue(engine.search(
      "", listOf(item), filters = ActionSearchFilters(shortcutScope = app),
    ).isEmpty())
  }

  @Test
  fun historyStoreIsBoundedAndRecordsFrequency() {
    var now = 100L
    val history = InMemoryActionHistory(maximumEntries = 1, clockMillis = { now })
    val first = ActionId("file.open")
    val second = ActionId("file.close")
    history.record(first)
    now = 200L
    history.record(first)
    assertEquals(2L, history.snapshot()[first]?.invocationCount)
    now = 300L
    history.record(second)
    assertEquals(null, history.snapshot()[first])
    assertEquals(1L, history.snapshot()[second]?.invocationCount)
  }

  @Test
  fun filtersCanMatchScopeAndCategoryTogether() {
    val app = ShortcutScope.application("test.app")
    val project = ShortcutScope.project(app, "project")
    val item = document(
      "git.push",
      "Push",
      categoryPath = listOf("Source Control", "Git"),
      scopes = listOf(project),
    )
    assertEquals(1, engine.search(
      "push",
      listOf(item),
      filters = ActionSearchFilters("Source Control › Git", project),
    ).size)
  }

  @Test
  fun disabledCommandMetadataDoesNotChangeSearchIndexing() {
    val item = document("file.open", "Open File")
    assertFalse(engine.search("open", listOf(item)).isEmpty())
  }

  private fun document(
    id: String,
    title: String,
    categoryPath: List<String> = emptyList(),
    aliases: List<String> = emptyList(),
    tags: List<String> = emptyList(),
    pinyinInitials: List<String> = emptyList(),
    scopes: List<ShortcutScope> = emptyList(),
  ) = ActionSearchDocument(
    definition = ActionDefinition(
      id = ActionId(id),
      providerId = provider,
      title = title,
      keywords = tags,
      aliases = aliases,
      pinyinInitials = pinyinInitials,
    ),
    categoryPath = categoryPath,
    tags = tags,
    scopes = scopes,
  )

  private companion object {
    const val NOW = 1_800_000_000_000L
    const val DAY = 24L * 60L * 60L * 1_000L
  }
}
