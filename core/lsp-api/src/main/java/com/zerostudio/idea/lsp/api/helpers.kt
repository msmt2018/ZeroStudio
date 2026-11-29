/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.zerostudio.idea.lsp.api

import com.zerostudio.idea.lsp.models.DocumentSymbolsResult
import com.zerostudio.idea.lsp.models.SemanticTokens
import com.zerostudio.idea.lsp.models.SemanticTokensParams
import com.zerostudio.idea.lsp.models.SnippetDescription
import io.github.rosemoe.sora.lang.completion.snippet.CodeSnippet
import java.nio.file.Path

@JvmOverloads
fun describeSnippet(
    prefix: String,
    deleteSelected: Boolean = true,
    snippet: CodeSnippet? = null,
    allowCommandExecution: Boolean = false,
) = SnippetDescription(prefix.length, deleteSelected, snippet, allowCommandExecution)

/** Capability helpers for newly added extended protocol surfaces. */
suspend fun ILanguageServer.safeDocumentSymbols(file: Path): DocumentSymbolsResult =
    runCatching { documentSymbols(file) }.getOrDefault(DocumentSymbolsResult())

suspend fun ILanguageServer.safeSemanticTokens(params: SemanticTokensParams): SemanticTokens =
    runCatching { semanticTokensFull(params) }.getOrDefault(SemanticTokens())
