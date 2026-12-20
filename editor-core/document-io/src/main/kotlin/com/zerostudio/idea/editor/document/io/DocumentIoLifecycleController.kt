package com.zerostudio.idea.editor.document.io

import com.zerostudio.idea.editor.api.document.DocumentLifecycleController
import com.zerostudio.idea.editor.api.document.DocumentOpenOptions
import com.zerostudio.idea.editor.api.document.DocumentOpenResult
import com.zerostudio.idea.editor.api.document.DocumentReloadResult
import com.zerostudio.idea.editor.api.document.DocumentSaveOptions
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.ExternalDocumentChange
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.external.DocumentReloadCoordinator
import com.zerostudio.idea.editor.document.io.external.ExternalDocumentChangeMonitor
import com.zerostudio.idea.editor.document.io.load.DocumentOpenCoordinator
import com.zerostudio.idea.editor.document.io.save.DocumentSaveCoordinator

class DocumentIoLifecycleController(
  private val opener: DocumentOpenCoordinator,
  private val saver: DocumentSaveCoordinator,
  private val reloader: DocumentReloadCoordinator,
  private val externalChanges: ExternalDocumentChangeMonitor,
) : DocumentLifecycleController {
  override suspend fun open(source: DocumentSource, options: DocumentOpenOptions): DocumentOpenResult =
    opener.open(source, options)

  override suspend fun save(document: EditorDocument, options: DocumentSaveOptions): SaveResult =
    saver.save(document, options)

  override suspend fun saveAs(
    document: EditorDocument,
    destination: DocumentSource,
    options: DocumentSaveOptions,
  ): SaveResult = saver.saveAs(document, destination, options)

  override suspend fun reload(document: EditorDocument): DocumentReloadResult =
    reloader.reload(document)

  override suspend fun checkExternalChanges(document: EditorDocument): ExternalDocumentChange? =
    externalChanges.check(document)
}