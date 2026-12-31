package com.zerostudio.idea.editorcore

import com.zerostudio.idea.editor.api.document.DocumentOpenResult
import com.zerostudio.idea.editor.api.document.DocumentSaveOptions
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.encoding.BomEncodingDetectionProvider
import com.zerostudio.idea.editor.api.encoding.CompositeTextEncodingDetectionService
import com.zerostudio.idea.editor.api.encoding.CompositeTextEncodingRegistry
import com.zerostudio.idea.editor.api.encoding.StrictUtf8EncodingDetectionProvider
import com.zerostudio.idea.editor.api.features.DiffKind
import com.zerostudio.idea.editor.api.features.SearchQuery
import com.zerostudio.idea.editor.api.input.EditorInputEvent
import com.zerostudio.idea.editor.api.input.EditorInputResult
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.io.encoding.EncodingProbe
import com.zerostudio.idea.editor.document.io.encoding.EncodingSelectionPolicy
import com.zerostudio.idea.editor.document.io.load.DocumentOpenCoordinator
import com.zerostudio.idea.editor.document.io.load.StreamingDocumentLoader
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.provider.DefaultDocumentProviderRouter
import com.zerostudio.idea.editor.document.io.provider.FileDocumentProvider
import com.zerostudio.idea.editor.document.io.provider.StorageProviderRegistry
import com.zerostudio.idea.editor.document.io.save.DocumentSaveCoordinator
import com.zerostudio.idea.editor.tools.diff.SnapshotDiffProvider
import com.zerostudio.idea.editor.tools.search.PieceTreeSearchProvider
import com.zerostudio.idea.editorcore.runtime.DefaultEditorEngine
import com.zerostudio.idea.editorcore.runtime.DefaultEditorInputHandler
import com.zerostudio.idea.editorcore.runtime.DefaultEditorSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class EditorCoreEndToEndIntegrationTest {
  @get:Rule
  val tempFolder = TemporaryFolder()

  @Test
  fun openEditImeSearchDiffAndAtomicSaveRoundTrip() = runBlocking {
    val file = tempFolder.newFile("sample.kt")
    Files.writeString(file.toPath(), "fun hello() {\n    println(\"world\")\n}\n")

    val registry = CompositeTextEncodingRegistry()
    val metadataStore = DocumentIoMetadataStore()
    val router = DefaultDocumentProviderRouter(
      StorageProviderRegistry(listOf(FileDocumentProvider())),
    )
    val saver = DocumentSaveCoordinator(router, registry, metadataStore)
    val loader = StreamingDocumentLoader(
      saveHandlerFactory = { initial -> saver.saveHandler(initial) },
      metadataStore = metadataStore,
    )
    val detector = CompositeTextEncodingDetectionService(
      registry,
      listOf(BomEncodingDetectionProvider(), StrictUtf8EncodingDetectionProvider()),
    )
    val opener = DocumentOpenCoordinator(
      router = router,
      probe = EncodingProbe(detector),
      selectionPolicy = EncodingSelectionPolicy(registry),
      loader = loader,
    )

    val opened = opener.open(DocumentSource(file.toURI())) as DocumentOpenResult.Opened
    val document = opened.document
    val initialSnapshot = document.snapshot()
    val engine = DefaultEditorEngine()
    val session = engine.createSession(document) as DefaultEditorSession
    val input = DefaultEditorInputHandler(session)
    val search = PieceTreeSearchProvider(document)

    try {
      assertEquals(EditorInputResult.Handled, input.dispatch(EditorInputEvent.SetComposingText("// ")))
      assertEquals(EditorInputResult.Handled, input.dispatch(EditorInputEvent.CommitText("// ")))

      val replaced = search.replaceAll(SearchQuery("world"), "ZeroStudio")
      assertEquals(1L, replaced)
      assertTrue(document.isDirty)

      val editedSnapshot = document.snapshot()
      try {
        val diff = SnapshotDiffProvider { null }.compareSnapshots(initialSnapshot, editedSnapshot)
        assertEquals(2, diff.hunks.size)
        assertEquals(DiffKind.MODIFY, diff.hunks.first().kind)
      } finally {
        editedSnapshot.close()
      }

      val saveResult = saver.save(document, DocumentSaveOptions(atomicReplace = true))
      assertTrue(saveResult is SaveResult.Saved)
      assertTrue(!document.isDirty)
      assertEquals(
        "// fun hello() {\n    println(\"ZeroStudio\")\n}\n",
        Files.readString(file.toPath()),
      )

      // Snapshot acquired before edits must still hold the original text even after save.
      assertEquals(
        "fun hello()",
        initialSnapshot.read(TextRange(TextOffset(0L), TextOffset(11L)), 64).text,
      )
    } finally {
      initialSnapshot.close()
      engine.close()
      document.close()
    }
  }
}