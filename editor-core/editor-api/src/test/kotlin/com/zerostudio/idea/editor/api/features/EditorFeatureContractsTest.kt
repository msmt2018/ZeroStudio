package com.zerostudio.idea.editor.api.features

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Test

class EditorFeatureContractsTest {
  @Test
  fun searchMatchSnapshotsCapturesAndPreservesValueSemantics() {
    val captures = mutableListOf(TextRange(TextOffset(2), TextOffset(4)))
    val match = SearchMatch(DocumentId("doc"), DocumentVersion(7), TextRange(TextOffset(1), TextOffset(5)), "abcd", captures)
    captures += TextRange(TextOffset(5), TextOffset(6))

    assertEquals(1, match.captures.size)
    assertNotSame(captures, match.captures)
    assertThrows(UnsupportedOperationException::class.java) {
      (match.captures as MutableList<TextRange>).clear()
    }
    assertEquals(match, match.copy())
    assertEquals(match.hashCode(), match.copy().hashCode())
    assertEquals(match.captures, match.component5())
  }

  @Test
  fun documentDiffSnapshotsHunksAndPreservesValueSemantics() {
    val hunks = mutableListOf(DiffHunk(DiffKind.MODIFY, TextRange(TextOffset(1), TextOffset(2)), TextRange(TextOffset(3), TextOffset(4))))
    val diff = DocumentDiff(DocumentVersion(2), DocumentVersion(3), hunks)
    hunks.clear()

    assertEquals(1, diff.hunks.size)
    assertThrows(UnsupportedOperationException::class.java) {
      (diff.hunks as MutableList<DiffHunk>).add(
        DiffHunk(DiffKind.EQUAL, TextRange(TextOffset(0), TextOffset(0)), TextRange(TextOffset(0), TextOffset(0))),
      )
    }
    assertEquals(diff, diff.copy())
    assertEquals(diff.hashCode(), diff.copy().hashCode())
    assertEquals(diff.hunks, diff.component3())
  }

  @Test
  fun decorationSnapshotsMetadataAndValidatesStableIdentity() {
    val metadata = linkedMapOf("source" to "lsp")
    val decoration = EditorDecoration("diag-1", DecorationKind.DIAGNOSTIC, TextRange(TextOffset(0), TextOffset(2)), DocumentVersion(4), metadata = metadata)
    metadata["source"] = "mutated"
    metadata["extra"] = "value"

    assertEquals(mapOf("source" to "lsp"), decoration.metadata)
    assertThrows(UnsupportedOperationException::class.java) {
      (decoration.metadata as MutableMap<String, String>)["source"] = "changed"
    }
    assertEquals(decoration, decoration.copy())
    assertEquals(decoration.hashCode(), decoration.copy().hashCode())
    assertThrows(IllegalArgumentException::class.java) {
      EditorDecoration(" ", DecorationKind.CUSTOM, TextRange(TextOffset(0), TextOffset(0)), DocumentVersion(0))
    }
    assertThrows(IllegalArgumentException::class.java) {
      EditorDecoration("valid", DecorationKind.CUSTOM, TextRange(TextOffset(0), TextOffset(0)), DocumentVersion(0), metadata = mapOf("" to "value"))
    }
  }

  @Test
  fun foldRegionRejectsBlankIdentityAndEmptyPlaceholder() {
    assertThrows(IllegalArgumentException::class.java) {
      FoldRegion("", TextRange(TextOffset(0), TextOffset(1)))
    }
    assertThrows(IllegalArgumentException::class.java) {
      FoldRegion("fold-1", TextRange(TextOffset(0), TextOffset(1)), placeholder = "")
    }
    assertThrows(IllegalArgumentException::class.java) {
      FoldRegion("fold-1", TextRange(TextOffset(0), TextOffset(1)), kind = " ")
    }
  }

  @Test
  fun snippetVariableSnapshotsChoicesAndValidatesDefinition() {
    val choices = mutableListOf("public", "private")
    val variable = SnippetVariable("visibility", "private", choices)
    choices += "internal"

    assertEquals(listOf("public", "private"), variable.choices)
    assertThrows(UnsupportedOperationException::class.java) {
      (variable.choices as MutableList<String>).add("internal")
    }
    assertEquals(variable, variable.copy())
    assertEquals(variable.choices, variable.component3())
    assertThrows(IllegalArgumentException::class.java) { SnippetVariable(" ") }
    assertThrows(IllegalArgumentException::class.java) { SnippetVariable("mode", choices = listOf("")) }
    assertThrows(IllegalArgumentException::class.java) { SnippetVariable("mode", choices = listOf("x", "x")) }
  }

  @Test
  fun snippetDefinitionSnapshotsNestedCollectionsAndPreservesBodyVerbatim() {
    val languageIds = linkedSetOf("kotlin")
    val variables = mutableListOf(SnippetVariable("name", "value"))
    val snippet = SnippetDefinition(
      id = "kotlin.class",
      name = "Class",
      prefix = "class",
      body = "class \${1:Name} {\n  \${0}\n}",
      languageIds = languageIds,
      variables = variables,
    )
    languageIds += "java"
    variables.clear()

    assertEquals(setOf("kotlin"), snippet.languageIds)
    assertEquals(1, snippet.variables.size)
    assertEquals("class \${1:Name} {\n  \${0}\n}", snippet.body)
    assertThrows(UnsupportedOperationException::class.java) {
      (snippet.languageIds as MutableSet<String>).add("java")
    }
    assertThrows(UnsupportedOperationException::class.java) {
      (snippet.variables as MutableList<SnippetVariable>).clear()
    }
    assertEquals(snippet, snippet.copy())
    assertEquals(snippet.variables, snippet.component7())
    assertThrows(IllegalArgumentException::class.java) {
      SnippetDefinition("id", "Name", "prefix", "body", variables = listOf(SnippetVariable("x"), SnippetVariable("x")) )
    }
    assertThrows(IllegalArgumentException::class.java) {
      SnippetDefinition(" ", "Name", "prefix", "body")
    }
    assertThrows(IllegalArgumentException::class.java) {
      SnippetDefinition("id", "Name", "prefix", "body", languageIds = setOf(""))
    }
  }

  @Test
  fun keyBindingSnapshotsModifiersAndValidatesStableKeys() {
    val modifiers = linkedSetOf(KeyModifier.CTRL, KeyModifier.SHIFT)
    val binding = KeyBinding("editor.save", "S", modifiers, "editorTextFocus")
    modifiers.clear()

    assertEquals(setOf(KeyModifier.CTRL, KeyModifier.SHIFT), binding.modifiers)
    assertThrows(UnsupportedOperationException::class.java) {
      (binding.modifiers as MutableSet<KeyModifier>).add(KeyModifier.ALT)
    }
    assertEquals(binding, binding.copy())
    assertEquals(binding.modifiers, binding.component3())
    assertThrows(IllegalArgumentException::class.java) { KeyBinding("", "S") }
    assertThrows(IllegalArgumentException::class.java) { KeyBinding("editor.save", " ") }
    assertThrows(IllegalArgumentException::class.java) {
      KeyBinding("editor.save", "S", whenExpression = " ")
    }
  }

  @Test
  fun inlayHintValidatesDisplayAndConditionFields() {
    assertEquals(
      InlayHint(TextOffset(4), "String", kind = "TYPE"),
      InlayHint(TextOffset(4), "String", kind = "TYPE").copy(),
    )
    assertThrows(IllegalArgumentException::class.java) { InlayHint(TextOffset(0), "") }
    assertThrows(IllegalArgumentException::class.java) {
      InlayHint(TextOffset(0), "hint", kind = " ")
    }
  }

  @Test
  fun codeLensSnapshotsArgumentsAndPreservesValueSemantics() {
    val arguments = mutableListOf("file:///main.kt", "42")
    val lens = CodeLens(
      TextRange(TextOffset(0), TextOffset(5)),
      "Run tests",
      commandId = "test.run",
      arguments = arguments,
    )
    arguments.clear()

    assertEquals(listOf("file:///main.kt", "42"), lens.arguments)
    assertThrows(UnsupportedOperationException::class.java) {
      (lens.arguments as MutableList<String>).add("mutated")
    }
    assertEquals(lens, lens.copy())
    assertEquals(lens.hashCode(), lens.copy().hashCode())
    assertEquals(lens.arguments, lens.component4())
    assertThrows(IllegalArgumentException::class.java) {
      CodeLens(TextRange(TextOffset(0), TextOffset(0)), " ")
    }
    assertThrows(IllegalArgumentException::class.java) {
      CodeLens(TextRange(TextOffset(0), TextOffset(0)), "Run", commandId = " ")
    }
  }
}
