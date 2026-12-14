package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.lsp.model.LspServerDefinition
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.WorkspaceFolder

/** Builds the official LSP4J initialize payload from a validated registered server definition. */
object LspInitializeParamsFactory {
  fun create(
    definition: LspServerDefinition,
    rootUri: String?,
    capabilities: ClientCapabilities,
    workspaceFolders: List<WorkspaceFolder> = rootUri?.let {
      listOf(WorkspaceFolder(it, it.substringAfterLast('/').ifBlank { "workspace" }))
    }.orEmpty(),
    processId: Int? = null,
  ): InitializeParams {
    require(definition.enabled) { "Disabled LSP server definitions cannot be initialized" }
    return InitializeParams().apply {
      this.processId = processId
      this.rootUri = rootUri
      this.capabilities = capabilities
      this.workspaceFolders = workspaceFolders
      this.initializationOptions = definition.initializationOptions?.toPlainValue()
    }
  }

  private fun JsonElement.toPlainValue(): Any? = when (this) {
    JsonNull -> null
    is JsonObject -> entries.associate { (key, value) -> key to value.toPlainValue() }
    is JsonArray -> map { it.toPlainValue() }
    is JsonPrimitive -> when {
      isString -> contentOrNull ?: toString()
      booleanOrNull != null -> booleanOrNull!!
      longOrNull != null -> longOrNull!!
      doubleOrNull != null -> doubleOrNull!!
      else -> contentOrNull ?: toString()
    }
  }
}
