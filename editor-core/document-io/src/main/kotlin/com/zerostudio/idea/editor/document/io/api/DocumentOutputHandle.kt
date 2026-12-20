package com.zerostudio.idea.editor.document.io.api

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicReference

enum class DocumentOutputState { NEW, WRITING, PREPARED, COMMITTED, ABORTED }

interface DocumentOutputHandle : AutoCloseable {
  val metadata: DocumentResourceMetadata
  val state: DocumentOutputState
  fun outputStream(): OutputStream
  suspend fun prepare()
  suspend fun commit(): DocumentResourceMetadata
  suspend fun abort()
  override fun close()
}

class ManagedDocumentOutputHandle(
  override val metadata: DocumentResourceMetadata,
  private val output: OutputStream,
  private val prepareAction: suspend () -> Unit,
  private val commitAction: suspend () -> DocumentResourceMetadata,
  private val abortAction: suspend () -> Unit,
  private val closeAction: () -> Unit = {},
) : DocumentOutputHandle {
  private val stateRef = AtomicReference(DocumentOutputState.NEW)
  private val operationMutex = Mutex()
  @Volatile private var committedMetadata: DocumentResourceMetadata? = null
  override val state: DocumentOutputState get() = stateRef.get()

  @Synchronized
  override fun outputStream(): OutputStream {
    check(stateRef.compareAndSet(DocumentOutputState.NEW, DocumentOutputState.WRITING) ||
      stateRef.get() == DocumentOutputState.WRITING) {
      "Output handle is not writable: ${stateRef.get()}"
    }
    return output
  }

  override suspend fun prepare() = operationMutex.withLock {
    when (stateRef.get()) {
      DocumentOutputState.PREPARED -> return@withLock
      DocumentOutputState.WRITING -> Unit
      else -> throw DocumentIoFailure.InvalidState("Cannot prepare output in ${stateRef.get()}")
    }
    try {
      output.flush()
      prepareAction()
      output.close()
      stateRef.set(DocumentOutputState.PREPARED)
    } catch (failure: Throwable) {
      stateRef.set(DocumentOutputState.ABORTED)
      runCatching { output.close() }
      try { abortAction() } catch (abortFailure: Throwable) { failure.addSuppressed(abortFailure) }
      throw failure
    }
  }

  override suspend fun commit(): DocumentResourceMetadata = operationMutex.withLock {
    when (stateRef.get()) {
      DocumentOutputState.COMMITTED -> return@withLock (committedMetadata ?: metadata)
      DocumentOutputState.PREPARED -> Unit
      else -> throw DocumentIoFailure.InvalidState("Cannot commit output in ${stateRef.get()}")
    }
    val result = commitAction()
    committedMetadata = result
    stateRef.set(DocumentOutputState.COMMITTED)
    result
  }

  override suspend fun abort() = operationMutex.withLock {
    val previous = stateRef.get()
    if (previous == DocumentOutputState.ABORTED || previous == DocumentOutputState.COMMITTED) {
      return@withLock
    }
    stateRef.set(DocumentOutputState.ABORTED)
    try { output.close() } finally { abortAction() }
  }

  @Synchronized
  override fun close() {
    val previous = stateRef.get()
    if (previous == DocumentOutputState.NEW || previous == DocumentOutputState.WRITING ||
      previous == DocumentOutputState.PREPARED) {
      stateRef.set(DocumentOutputState.ABORTED)
      runCatching { output.close() }
      runCatching { closeAction() }
    }
  }
}