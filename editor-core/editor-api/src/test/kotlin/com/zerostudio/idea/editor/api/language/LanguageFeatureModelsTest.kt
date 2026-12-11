package com.zerostudio.idea.editor.api.language

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LanguageFeatureModelsTest {
  @Test
  fun characterTriggerRequiresTriggerCharacter() {
    assertThrows(IllegalArgumentException::class.java) {
      SignatureHelpContext(SignatureTriggerKind.CHARACTER)
    }
  }

  @Test
  fun activeSignatureParameterMustBeInRange() {
    assertThrows(IllegalArgumentException::class.java) {
      SignatureHelp(
        signatures = listOf(SignatureInformation("f(x)", parameters = listOf(ParameterInformation("x")))),
        activeParameter = 1,
      )
    }
  }

  @Test
  fun completionRequiresVisibleLabel() {
    assertThrows(IllegalArgumentException::class.java) {
      CompletionItem(label = "")
    }
  }

  @Test
  fun codeActionRequiresTitle() {
    assertThrows(IllegalArgumentException::class.java) {
      CodeAction(title = "")
    }
  }

  @Test
  fun hoverRequiresAtLeastOneContentBlock() {
    assertThrows(IllegalArgumentException::class.java) {
      HoverInformation(emptyList())
    }
  }

  @Test
  fun languageDescriptorDefensivelyCopiesAndLocksMetadataSets() {
    val extensions = linkedSetOf("kt", "kts")
    val mimeTypes = linkedSetOf("text/x-kotlin")
    val aliases = linkedSetOf("kotlin", "kt")
    val descriptor = LanguageDescriptor(
      id = LanguageId("kotlin"),
      displayName = "Kotlin",
      fileExtensions = extensions,
      mimeTypes = mimeTypes,
      aliases = aliases,
    )
    extensions.clear()
    mimeTypes.add("application/x-mutated")
    aliases.clear()

    assertEquals(setOf("kt", "kts"), descriptor.fileExtensions)
    assertEquals(setOf("text/x-kotlin"), descriptor.mimeTypes)
    assertEquals(setOf("kotlin", "kt"), descriptor.aliases)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (descriptor.fileExtensions as MutableSet<String>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (descriptor.mimeTypes as MutableSet<String>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (descriptor.aliases as MutableSet<String>).clear()
    }

    val copy = descriptor.copy()
    assertEquals(descriptor, copy)
    assertEquals(descriptor.hashCode(), copy.hashCode())
    val (id, name, copiedExtensions, copiedMimeTypes, copiedAliases) = descriptor
    assertEquals(descriptor.id, id)
    assertEquals(descriptor.displayName, name)
    assertEquals(descriptor.fileExtensions, copiedExtensions)
    assertEquals(descriptor.mimeTypes, copiedMimeTypes)
    assertEquals(descriptor.aliases, copiedAliases)
  }

  @Test
  fun syntaxTokenDefensivelyCopiesModifiersAndPreservesValueSemantics() {
    val modifiers = linkedSetOf("declaration", "async")
    val token = SyntaxToken(
      range = TextRange(TextOffset(0), TextOffset(4)),
      scope = "keyword",
      modifiers = modifiers,
    )
    modifiers.clear()

    assertEquals(setOf("declaration", "async"), token.modifiers)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (token.modifiers as MutableSet<String>).clear()
    }
    assertEquals(token, token.copy())
    assertEquals(token.hashCode(), token.copy().hashCode())
    val (range, scope, copiedModifiers) = token
    assertEquals(token.range, range)
    assertEquals(token.scope, scope)
    assertEquals(token.modifiers, copiedModifiers)
  }

  @Test
  fun documentSymbolSnapshotsChildListAndPreservesValueSemantics() {
    val range = TextRange(TextOffset(0), TextOffset(8))
    val childRange = TextRange(TextOffset(2), TextOffset(5))
    val child = DocumentSymbol(
      name = "child",
      kind = SymbolKind.FUNCTION,
      range = childRange,
      selectionRange = childRange,
    )
    val children = mutableListOf(child)
    val symbol = DocumentSymbol(
      name = "root",
      kind = SymbolKind.MODULE,
      range = range,
      selectionRange = childRange,
      children = children,
    )
    children.clear()

    assertEquals(listOf(child), symbol.children)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (symbol.children as MutableList<DocumentSymbol>).clear()
    }
    assertEquals(symbol, symbol.copy())
    assertEquals(symbol.hashCode(), symbol.copy().hashCode())
    val (_, _, _, _, copiedChildren, _) = symbol
    assertEquals(symbol.children, copiedChildren)
  }
  @Test
  fun completionDiagnosticAndCodeActionPayloadsAreImmutableSnapshots() {
    val range = TextRange(TextOffset(1), TextOffset(3))
    val edits = mutableListOf(TextEditProposal(range, "new"))
    val commits = mutableListOf(".", "(")
    val arguments = mutableListOf("arg")
    val completion = CompletionItem(
      label = "value",
      additionalTextEdits = edits,
      commitCharacters = commits,
      commandArguments = arguments,
    )
    edits.clear()
    commits.clear()
    arguments.add("late")

    assertEquals(1, completion.additionalTextEdits.size)
    assertEquals(listOf(".", "("), completion.commitCharacters)
    assertEquals(listOf("arg"), completion.commandArguments)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (completion.additionalTextEdits as MutableList<TextEditProposal>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (completion.commitCharacters as MutableList<String>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (completion.commandArguments as MutableList<String>).clear()
    }
    assertEquals(completion, completion.copy())
    assertEquals(completion.hashCode(), completion.copy().hashCode())
    val (label, _, _, _, _, _, _, _, copiedEdits, copiedCommits) = completion
    assertEquals("value", label)
    assertEquals(completion.additionalTextEdits, copiedEdits)
    assertEquals(completion.commitCharacters, copiedCommits)
    val (_, _, _, _, _, _, _, _, _, _, _, _, _, _, copiedArguments) = completion
    assertEquals(completion.commandArguments, copiedArguments)

    val tags = linkedSetOf("unnecessary")
    val related = mutableListOf(DiagnosticRelatedInformation("file:///a", range, "related"))
    val diagnostic = Diagnostic(range, "message", DiagnosticSeverity.WARNING, tags = tags, relatedInformation = related)
    tags.clear()
    related.clear()
    assertEquals(setOf("unnecessary"), diagnostic.tags)
    assertEquals(1, diagnostic.relatedInformation.size)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (diagnostic.tags as MutableSet<String>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (diagnostic.relatedInformation as MutableList<DiagnosticRelatedInformation>).clear()
    }
    assertEquals(diagnostic, diagnostic.copy())
    assertEquals(diagnostic.hashCode(), diagnostic.copy().hashCode())
    val (_, _, _, _, _, copiedTags, copiedRelated, _) = diagnostic
    assertEquals(diagnostic.tags, copiedTags)
    assertEquals(diagnostic.relatedInformation, copiedRelated)

    val actionEdits = mutableListOf(TextEditProposal(range, "replacement"))
    val diagnostics = mutableListOf(diagnostic)
    val action = CodeAction("Fix", edits = actionEdits, diagnostics = diagnostics)
    actionEdits.clear()
    diagnostics.clear()
    assertEquals(1, action.edits.size)
    assertEquals(listOf(diagnostic), action.diagnostics)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (action.edits as MutableList<TextEditProposal>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (action.diagnostics as MutableList<Diagnostic>).clear()
    }
    assertEquals(action, action.copy())
    assertEquals(action.hashCode(), action.copy().hashCode())
    val (_, _, actionEditSnapshot, _, _, actionDiagnosticSnapshot, _) = action
    assertEquals(action.edits, actionEditSnapshot)
    assertEquals(action.diagnostics, actionDiagnosticSnapshot)
  }

  @Test
  fun hoverSignatureAndCompletionListsSnapshotTheirNestedValues() {
    val hoverBlocks = mutableListOf(MarkupContent("docs", MarkupKind.MARKDOWN))
    val hover = HoverInformation(hoverBlocks)
    hoverBlocks.clear()
    assertEquals(1, hover.contents.size)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (hover.contents as MutableList<MarkupContent>).clear()
    }
    assertEquals(hover, hover.copy())
    assertEquals(hover.hashCode(), hover.copy().hashCode())
    val (hoverContentSnapshot, _) = hover
    assertEquals(hover.contents, hoverContentSnapshot)

    val parameters = mutableListOf(ParameterInformation("value"))
    val signature = SignatureInformation("f(value)", parameters = parameters)
    parameters.clear()
    assertEquals(1, signature.parameters.size)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (signature.parameters as MutableList<ParameterInformation>).clear()
    }
    assertEquals(signature, signature.copy())
    assertEquals(signature.hashCode(), signature.copy().hashCode())
    val (signatureLabel, _, parameterSnapshot, _) = signature
    assertEquals(signature.label, signatureLabel)
    assertEquals(signature.parameters, parameterSnapshot)

    val signatures = mutableListOf(signature)
    val help = SignatureHelp(signatures)
    signatures.clear()
    assertEquals(1, help.signatures.size)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (help.signatures as MutableList<SignatureInformation>).clear()
    }
    assertEquals(help, help.copy())
    assertEquals(help.hashCode(), help.copy().hashCode())
    val (signatureSnapshot, _, _) = help
    assertEquals(help.signatures, signatureSnapshot)

    val items = mutableListOf(CompletionItem("item"))
    val list = CompletionList(items)
    items.clear()
    assertEquals(1, list.items.size)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (list.items as MutableList<CompletionItem>).clear()
    }
    assertEquals(list, list.copy())
    assertEquals(list.hashCode(), list.copy().hashCode())
    val (itemSnapshot, _) = list
    assertEquals(list.items, itemSnapshot)
  }

}
