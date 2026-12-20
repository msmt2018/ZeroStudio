package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.document.DocumentReloadResult
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.encoding.TextEncodingRegistry
import com.zerostudio.idea.editor.document.io.external.DocumentReloadTransaction
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import com.zerostudio.idea.editor.document.io.load.DocumentLoadPlan
import com.zerostudio.idea.editor.document.io.load.StreamingDocumentLoader
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.provider.DefaultDocumentProviderRouter
import kotlinx.coroutines.CancellationException

/**
 * Re-decodes the original provider bytes into a temporary document and delegates the only
 * destructive step to the host's atomic Piece Tree replacement transaction.
 */
class SourceReDecodeCoordinator(
  private val router: DefaultDocumentProviderRouter,
  private val registry: TextEncodingRegistry,
  private val loader: StreamingDocumentLoader,
  private val metadataStore: DocumentIoMetadataStore,
  private val replacementTransaction: DocumentReloadTransaction,
) {
  suspend fun reDecode(
    document: EditorDocument,
    plan: SourceReDecodePlan,
  ): DocumentReloadResult {
    if (document.version != plan.expectedDocumentVersion) {
      return DocumentReloadResult.Conflict(document.version, null)
    }
    if (document.isDirty) {
      return DocumentReloadResult.Conflict(document.version, null)
    }
    val currentMetadata = metadataStore.get(document.id)
      ?: return DocumentReloadResult.Failed(IllegalStateException("Document source metadata is unavailable"))
    if (plan.source.uri != currentMetadata.resource.uri) {
      return DocumentReloadResult.Failed(IllegalArgumentException("Source re-decode cannot change document resource identity"))
    }
    val charset = registry.charset(plan.targetEncoding)
      ?: return DocumentReloadResult.Failed(IllegalArgumentException(
        "Target source encoding is unavailable: ${plan.targetEncoding.canonicalName}",
      ))
    val provider = try {
      router.resolve(plan.source)
    } catch (failure: CancellationException) {
      throw failure
    } catch (failure: Throwable) {
      return DocumentReloadResult.Failed(failure)
    }

    val loaded = try {
      val resource = provider.metadata(plan.source)
      val input = provider.openInput(plan.source)
      val nextMetadata = currentMetadata.copy(
        resource = resource,
        encoding = currentMetadata.encoding.copy(
          sourceEncoding = plan.targetEncoding,
          sourceBom = plan.targetBom,
        ),
        detectedBom = plan.targetBom,
      )
      loader.load(
        plan = DocumentLoadPlan(
          source = plan.source,
          input = input,
          charsetId = plan.targetEncoding,
          charset = charset,
          bom = plan.targetBom,
          options = plan.openOptions,
          strictDecoding = true,
        ),
        initialMetadata = nextMetadata,
      )
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (failure: Throwable) {
      return DocumentReloadResult.Failed(failure)
    }

    try {
      if (document.version != plan.expectedDocumentVersion || document.isDirty) {
        return DocumentReloadResult.Conflict(document.version, null)
      }
      val result = replacementTransaction.replaceAtomically(document, loaded.document)
      if (result is DocumentReloadResult.Reloaded) {
        metadataStore.put(document.id, loaded.metadata)
      }
      return result
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (failure: Throwable) {
      return DocumentReloadResult.Failed(failure)
    } finally {
      metadataStore.remove(loaded.document.id)
      loaded.document.close()
    }
  }
}
