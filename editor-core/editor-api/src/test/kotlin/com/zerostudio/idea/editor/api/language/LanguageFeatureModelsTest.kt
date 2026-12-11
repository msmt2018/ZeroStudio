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
}
