package com.zerostudio.idea.editor.language.psi

import com.zerostudio.idea.editor.api.document.EditorDocument
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Project-scoped document/PSI lifecycle listener. Dispatch is serialized per project, preserves
 * registration order, isolates listener failures, and makes close idempotent. A callback already
 * admitted by a dispatch may finish after its subscription is closed.
 */
interface PsiDocumentListener {
  fun documentCreated(document: EditorDocument, psiFile: PsiFile?, project: PsiProject)
  fun fileCreated(psiFile: PsiFile, document: EditorDocument) {}

  companion object {
    @JvmStatic fun subscribe(project: PsiProject, listener: PsiDocumentListener): AutoCloseable =
      PsiDocumentEvents.subscribe(project, listener)

    @JvmStatic fun publishDocumentCreated(
      project: PsiProject,
      document: EditorDocument,
      psiFile: PsiFile?,
    ) = PsiDocumentEvents.publishDocumentCreated(project, document, psiFile)

    @JvmStatic fun publishFileCreated(psiFile: PsiFile, document: EditorDocument) =
      PsiDocumentEvents.publishFileCreated(psiFile.project, psiFile, document)
  }
}

object PsiDocumentEvents {
  private data class Entry(
    val listener: PsiDocumentListener,
    val active: AtomicBoolean = AtomicBoolean(true),
  )
  private class ProjectBus {
    val entries = CopyOnWriteArrayList<Entry>()
    val dispatchLock = ReentrantLock()
  }

  private val buses = ConcurrentHashMap<String, ProjectBus>()
  @Volatile var listenerFailureHandler: (PsiDocumentListener, Throwable) -> Unit = { _, _ -> }

  fun subscribe(project: PsiProject, listener: PsiDocumentListener): AutoCloseable {
    check(!project.isDisposed) { "Cannot subscribe to a disposed project" }
    val bus = buses.computeIfAbsent(project.stableId) { ProjectBus() }
    val entry = Entry(listener)
    bus.entries.add(entry)
    return AutoCloseable {
      if (entry.active.compareAndSet(true, false)) {
        bus.entries.remove(entry)
        if (bus.entries.isEmpty()) buses.remove(project.stableId, bus)
      }
    }
  }

  fun publishDocumentCreated(project: PsiProject, document: EditorDocument, psiFile: PsiFile?) {
    dispatch(project) { it.documentCreated(document, psiFile, project) }
  }

  fun publishFileCreated(project: PsiProject, psiFile: PsiFile, document: EditorDocument) {
    dispatch(project) { it.fileCreated(psiFile, document) }
  }

  fun disposeProject(project: PsiProject) {
    buses.remove(project.stableId)?.entries?.forEach { it.active.set(false) }
  }

  private inline fun dispatch(project: PsiProject, crossinline callback: (PsiDocumentListener) -> Unit) {
    if (project.isDisposed) return
    val bus = buses[project.stableId] ?: return
    bus.dispatchLock.withLock {
      bus.entries.toList().forEach { entry ->
        if (!entry.active.get()) return@forEach
        try {
          callback(entry.listener)
        } catch (failure: Throwable) {
          try { listenerFailureHandler(entry.listener, failure) } catch (_: Throwable) { }
        }
      }
    }
  }
}
