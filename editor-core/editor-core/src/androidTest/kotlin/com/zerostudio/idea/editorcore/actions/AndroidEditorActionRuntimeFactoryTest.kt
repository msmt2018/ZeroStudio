package com.zerostudio.idea.editorcore.actions

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.model.ActionId
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidEditorActionRuntimeFactoryTest {
  @Test
  fun factoryCreatesRuntimeWithAllBuiltInEditorActionProvidersRegistered() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val factory = AndroidEditorActionRuntimeFactory(
      context = context,
      dispatchers = ActionExecutionDispatchers(main = Dispatchers.Main.immediate),
    )

    val runtime = factory.create()
    try {
      val actions = runtime.actions.actionSnapshots.value.actions
      assertEquals(7, actions.size)
      listOf(
        "ide.editor.code.text.copy",
        "ide.editor.code.text.cut",
        "ide.editor.code.text.paste",
        "ide.editor.selection.select-all",
        "ide.editor.selection.clear",
        "ide.editor.history.undo",
        "ide.editor.history.redo",
      ).forEach { id ->
        assertTrue("Missing built-in Editor action $id", runtime.actions.actionSnapshots.value[ActionId(id)] != null)
      }
    } finally {
      runtime.close()
    }

    assertTrue(runtime.isClosed)
    assertTrue(runtime.actions.actionSnapshots.value.actions.isEmpty())
  }
}
