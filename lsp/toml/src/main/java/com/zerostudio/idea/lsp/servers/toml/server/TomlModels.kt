package com.zerostudio.idea.lsp.servers.toml.server

import com.zerostudio.idea.models.Position
import com.zerostudio.idea.models.Range
import java.nio.file.Path

/** TOML-only data structures. They deliberately do not depend on the removed generic LSP models. */
data class TomlCompletionParams(val position: Position, val prefix: String? = null)

enum class TomlCompletionKind { KEYWORD, PROPERTY }

data class TomlCompletionItem(
    val label: String,
    val detail: String,
    val insertText: String,
    val kind: TomlCompletionKind,
    val matchLevel: Int,
)

data class TomlLocation(val file: Path, val range: Range)

data class TomlTextEdit(val range: Range, val newText: String)

data class TomlWorkspaceEdit(val file: Path, val edits: List<TomlTextEdit>)

enum class TomlSymbolKind { NAMESPACE, PROPERTY }

data class TomlDocumentSymbol(
    val name: String,
    val detail: String,
    val kind: TomlSymbolKind,
    val range: Range,
    val selectionRange: Range,
    val children: List<TomlDocumentSymbol> = emptyList(),
)

data class TomlFoldingRange(val startLine: Int, val endLine: Int)

data class TomlDocumentLink(val range: Range, val target: String, val tooltip: String)

data class TomlIndexedTextEdit(val start: Int, val end: Int, val newText: String)

enum class TomlDiagnosticSeverity { ERROR, WARNING }

data class TomlDiagnostic(
    val message: String,
    val code: String,
    val range: Range,
    val severity: TomlDiagnosticSeverity,
    val source: String = "toml",
)

internal fun completionMatchLevel(candidate: String, prefix: String): Int = when {
    candidate == prefix -> 0
    candidate.startsWith(prefix, ignoreCase = true) -> 1
    candidate.contains(prefix, ignoreCase = true) -> 2
    else -> 3
}
