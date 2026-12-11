package com.zerostudio.idea.editor.api.command

import com.zerostudio.idea.editor.api.features.KeyModifier
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Test

class EditorCommandContractTest {

  @Test
  fun insertTextSnapshotsMutableCharSequence() {
    val source = StringBuilder("before")
    val command = EditorCommand.InsertText(source)

    source.replace(0, source.length, "after")

    assertEquals("before", command.text.toString())
    assertEquals(command, command.copy())
  }

  @Test
  fun replaceRangeSnapshotsMutableCharSequence() {
    val source = StringBuilder("replacement")
    val range = TextRange(TextOffset(2), TextOffset(5))
    val command = EditorCommand.ReplaceRange(range, source)

    source.clear().append("changed")

    assertEquals(range, command.range)
    assertEquals("replacement", command.text.toString())
    assertEquals(command, command.copy())
  }

  @Test
  fun customCommandSnapshotsAndProtectsArguments() {
    val source = linkedMapOf("mode" to "safe")
    val command = EditorCommand.Custom("test.command", source)

    source["mode"] = "mutated"
    source["extra"] = "value"

    assertEquals(mapOf("mode" to "safe"), command.arguments)
    assertThrows(UnsupportedOperationException::class.java) {
      (command.arguments as MutableMap<String, String>)["mode"] = "changed"
    }
    assertEquals(command, command.copy())
  }

  @Suppress("DEPRECATION")
  @Test
  fun legacySelectionCommandSnapshotsAndProtectsOffsets() {
    val source = mutableListOf(TextOffset(1) to TextOffset(3))
    val command = EditorCommand.SetSelections(source)

    source += TextOffset(5) to TextOffset(8)

    assertEquals(1, command.offsets.size)
    assertThrows(UnsupportedOperationException::class.java) {
      (command.offsets as MutableList<Pair<TextOffset, TextOffset>>).clear()
    }
    assertEquals(command, command.copy())
  }

  @Test
  fun commandCopyAndDestructuringKeepConstructorOrder() {
    val command = EditorCommand.ReplaceRange(
      TextRange(TextOffset(4), TextOffset(7)),
      "new",
    )
    val (range, text) = command

    assertEquals(command.range, range)
    assertEquals("new", text.toString())
    assertEquals("next", command.copy(text = "next").text.toString())
  }

  @Test
  fun commandPayloadIsDetachedFromCallerBuffer() {
    val buffer = StringBuilder("queued")
    val first = EditorCommand.InsertText(buffer)
    val second = first.copy()

    assertNotSame(first.text, buffer)
    buffer.append("-later")

    assertEquals("queued", first.text.toString())
    assertEquals("queued", second.text.toString())
  }
  @Test
  fun replaceSelectionsSnapshotsMutableCharSequence() {
    val source = StringBuilder("selected")
    val command = AdvancedEditorCommand.ReplaceSelections(source)

    source.clear().append("changed")

    assertEquals("selected", command.text.toString())
    assertEquals(command, command.copy())
  }

  @Test
  fun executeLspCommandSnapshotsArgumentListStructure() {
    val source = mutableListOf<Any?>("argument", 42)
    val command = AdvancedEditorCommand.ExecuteLspCommand("workspace.test", source)

    source.clear()
    source += "later"

    assertEquals(listOf("argument", 42), command.arguments)
    assertThrows(UnsupportedOperationException::class.java) {
      (command.arguments as MutableList<Any?>).clear()
    }
    assertEquals(command, command.copy())
  }
}
