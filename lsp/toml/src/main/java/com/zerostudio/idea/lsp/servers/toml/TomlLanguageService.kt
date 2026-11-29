package com.zerostudio.idea.lsp.servers.toml

import com.zerostudio.idea.lsp.servers.toml.server.*
import com.zerostudio.idea.models.Position
import java.nio.file.Path

/**
 * Standalone TOML analysis service.
 *
 * This service preserves TOML completion, navigation, diagnostics, formatting, outline,
 * folding, links, hover documentation and semantic-token analysis without depending on
 * the removed application-wide LSP framework.
 */
class TomlLanguageService {
    private val documents = TomlTextDocumentService()
    private val workspace = TomlWorkspaceService()

    fun openDocument(file: Path, content: String) = documents.open(file, content)

    fun updateDocument(file: Path, content: String) = documents.change(file, content)

    fun closeDocument(file: Path) = documents.close(file)

    fun completions(file: Path, position: Position, prefix: String? = null): List<TomlCompletionItem> =
        TomlFeatureEngine.completion(
            TomlDocumentCache.get(file).orEmpty(),
            TomlCompletionParams(position, prefix),
        )

    fun definitions(file: Path, position: Position): List<TomlLocation> =
        TomlFeatureEngine.definition(TomlDocumentCache.get(file).orEmpty(), file, position)

    fun diagnostics(file: Path): List<TomlDiagnostic> =
        TomlDiagnostics.compute(file, TomlDocumentCache.get(file).orEmpty())

    fun format(file: Path): List<TomlIndexedTextEdit> =
        TomlFeatureEngine.format(TomlDocumentCache.get(file).orEmpty())

    fun documentSymbols(file: Path): List<TomlDocumentSymbol> =
        TomlFeatureEngine.documentSymbols(TomlDocumentCache.get(file).orEmpty())

    fun rename(file: Path, position: Position, newName: String): TomlWorkspaceEdit =
        TomlFeatureEngine.rename(TomlDocumentCache.get(file).orEmpty(), file, position, newName)

    fun foldingRanges(file: Path): List<TomlFoldingRange> =
        TomlFeatureEngine.foldingRanges(TomlDocumentCache.get(file).orEmpty())

    fun documentLinks(file: Path): List<TomlDocumentLink> =
        TomlFeatureEngine.documentLinks(TomlDocumentCache.get(file).orEmpty(), file)

    fun hover(file: Path, position: Position): String =
        TomlFeatureEngine.hover(TomlDocumentCache.get(file).orEmpty(), file, position)

    fun semanticTokens(file: Path): List<Int> =
        TomlSemanticTokens(TomlDocumentCache.get(file).orEmpty()).compute()

    fun onWorkspaceChanged() = workspace.onWorkspaceChanged()

    fun shutdown() = TomlDocumentCache.clear()
}
