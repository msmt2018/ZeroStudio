package com.zerostudio.idea.lsp.servers.toml.server

import com.zerostudio.idea.models.Position
import com.zerostudio.idea.models.Range
import java.nio.file.Path
import java.util.regex.Pattern

/** Standalone TOML analysis features; no generic language-server protocol dependency. */
object TomlFeatureEngine {
    private val wordRegex = Regex("[a-zA-Z0-9_\\.-]+")
    private val tableRegex = Regex("^\\s*\\[(.*?)\\]\\s*$")
    private val kvRegex = Regex("^\\s*([a-zA-Z0-9_.-]+)\\s*=.*$")
    private val linkRegex = Regex("""https?://[^\s'"]+""")

    private fun getWordAt(content: String, position: Position): Triple<String, Int, Int>? {
        val lines = content.lines()
        if (position.line !in lines.indices) return null
        val line = lines[position.line]
        if (position.column !in 0..line.length) return null
        return wordRegex.findAll(line).firstOrNull {
            position.column >= it.range.first && position.column <= it.range.last + 1
        }?.let { Triple(it.value, it.range.first, it.range.last + 1) }
    }

    fun completion(content: String, params: TomlCompletionParams): List<TomlCompletionItem> {
        val prefix = params.prefix?.ifBlank { inferPrefix(content, params.position) }
            ?: inferPrefix(content, params.position)
        val items = mutableListOf<TomlCompletionItem>()
        if ("true".startsWith(prefix, ignoreCase = true)) items += createKeywordItem("true", prefix)
        if ("false".startsWith(prefix, ignoreCase = true)) items += createKeywordItem("false", prefix)

        val keys = mutableSetOf<String>()
        content.lineSequence().forEach { line ->
            kvRegex.find(line)?.groupValues?.getOrNull(1)?.let(keys::add)
            tableRegex.find(line)?.groupValues?.getOrNull(1)?.let(keys::add)
        }
        keys.asSequence()
            .filter { it.startsWith(prefix, ignoreCase = true) && it != prefix }
            .forEach { key ->
                items += TomlCompletionItem(
                    label = key,
                    detail = "Existing Key",
                    insertText = key,
                    kind = TomlCompletionKind.PROPERTY,
                    matchLevel = completionMatchLevel(key, prefix),
                )
            }
        return items
    }

    fun definition(content: String, file: Path, position: Position): List<TomlLocation> {
        val word = getWordAt(content, position)?.first ?: return emptyList()
        val defRegex = Regex("^\\s*${Pattern.quote(word)}\\s*=")
        return content.lines().mapIndexedNotNull { index, line ->
            if (!defRegex.containsMatchIn(line)) return@mapIndexedNotNull null
            val start = line.indexOf(word).coerceAtLeast(0)
            TomlLocation(file, Range(Position(index, start), Position(index, start + word.length)))
        }
    }

    fun highlight(content: String, position: Position): List<Range> {
        val word = getWordAt(content, position)?.first ?: return emptyList()
        return content.lines().flatMapIndexed { lineIndex, line ->
            wordRegex.findAll(line).mapNotNull { match ->
                if (match.value != word) return@mapNotNull null
                Range(Position(lineIndex, match.range.first), Position(lineIndex, match.range.last + 1))
            }.toList()
        }
    }

    fun rename(content: String, file: Path, position: Position, newName: String): TomlWorkspaceEdit {
        val edits = highlight(content, position).map { TomlTextEdit(it, newName) }
        return TomlWorkspaceEdit(file, edits)
    }

    fun documentSymbols(content: String): List<TomlDocumentSymbol> {
        val symbols = mutableListOf<TomlDocumentSymbol>()
        var currentTable: TomlDocumentSymbol? = null
        var currentChildren = mutableListOf<TomlDocumentSymbol>()

        content.lines().forEachIndexed { lineIndex, line ->
            val table = tableRegex.find(line)
            if (table != null) {
                currentTable?.let { symbols += it.copy(children = currentChildren.toList()) }
                currentTable = TomlDocumentSymbol(
                    name = table.groupValues[1],
                    detail = "Table",
                    kind = TomlSymbolKind.NAMESPACE,
                    range = Range(Position(lineIndex, 0), Position(lineIndex, line.length)),
                    selectionRange = Range(
                        Position(lineIndex, line.indexOf('[') + 1),
                        Position(lineIndex, line.lastIndexOf(']')),
                    ),
                )
                currentChildren = mutableListOf()
                return@forEachIndexed
            }

            val key = kvRegex.find(line)?.groupValues?.getOrNull(1) ?: return@forEachIndexed
            val keyStart = line.indexOf(key).coerceAtLeast(0)
            val keySymbol = TomlDocumentSymbol(
                name = key,
                detail = "Key",
                kind = TomlSymbolKind.PROPERTY,
                range = Range(Position(lineIndex, 0), Position(lineIndex, line.length)),
                selectionRange = Range(
                    Position(lineIndex, keyStart),
                    Position(lineIndex, keyStart + key.length),
                ),
            )
            if (currentTable != null) currentChildren += keySymbol else symbols += keySymbol
        }

        currentTable?.let { symbols += it.copy(children = currentChildren.toList()) }
        return symbols
    }

    fun foldingRanges(content: String): List<TomlFoldingRange> {
        val lines = content.lines()
        val ranges = mutableListOf<TomlFoldingRange>()
        var start = -1
        lines.forEachIndexed { index, line ->
            if (tableRegex.matches(line)) {
                if (start != -1 && index - 1 > start) {
                    ranges += TomlFoldingRange(startLine = start, endLine = index - 1)
                }
                start = index
            }
        }
        if (start != -1 && lines.lastIndex > start) {
            ranges += TomlFoldingRange(startLine = start, endLine = lines.lastIndex)
        }
        return ranges
    }

    fun documentLinks(content: String, file: Path): List<TomlDocumentLink> =
        content.lines().flatMapIndexed { lineIndex, line ->
            linkRegex.findAll(line).map { match ->
                TomlDocumentLink(
                    range = Range(
                        Position(lineIndex, match.range.first),
                        Position(lineIndex, match.range.last + 1),
                    ),
                    target = match.value,
                    tooltip = "Open link",
                )
            }.toList()
        }

    fun format(content: String): List<TomlIndexedTextEdit> {
        val kvSafeRegex = Regex("^([a-zA-Z0-9_.-]+)\\s*=\\s*(.*)$")
        val edits = mutableListOf<TomlIndexedTextEdit>()
        content.lines().forEachIndexed { lineIndex, raw ->
            val trimmed = raw.trimEnd()
            val formatted = kvSafeRegex.find(trimmed)?.let {
                "    ${it.groupValues[1]} = ${it.groupValues[2]}"
            } ?: trimmed
            if (formatted != raw) {
                edits += TomlIndexedTextEdit(start = lineIndex, end = lineIndex, newText = formatted)
            }
        }
        return edits
    }

    fun hover(content: String, file: Path, position: Position): String {
        val word = getWordAt(content, position)?.first ?: return ""
        return TomlDocumentation.forSymbol(word, file)
    }

    private fun inferPrefix(content: String, position: Position): String {
        val lines = content.lines()
        if (position.line !in lines.indices) return ""
        val line = lines[position.line]
        val end = position.column.coerceIn(0, line.length)
        return wordRegex.findAll(line.substring(0, end)).lastOrNull()?.value ?: ""
    }

    private fun createKeywordItem(keyword: String, prefix: String) = TomlCompletionItem(
        label = keyword,
        detail = "Keyword",
        insertText = keyword,
        kind = TomlCompletionKind.KEYWORD,
        matchLevel = completionMatchLevel(keyword, prefix),
    )
}
