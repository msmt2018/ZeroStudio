package com.zerostudio.idea.editor.language.psi

import com.zerostudio.idea.editor.api.document.EditorDocument
import java.util.concurrent.atomic.AtomicBoolean

@JvmInline
value class CodeInsightContext(val id: String) {
  init { require(id.isNotBlank()) }
  companion object { @JvmField val DEFAULT = CodeInsightContext("default") }
}

data class ModalityState(val id: String, val isModal: Boolean = false) {
  init { require(id.isNotBlank()) }
  companion object {
    @JvmField val NON_MODAL = ModalityState("non-modal")
    @JvmField val DEFAULT = NON_MODAL
    @JvmStatic fun defaultModalityState() = DEFAULT
  }
}

/** Host bridge; this module has no Swing/Looper/IntelliJ dependency. */
interface PsiExecutionScheduler {
  fun isDispatchThread(): Boolean
  fun isWriteActionActive(): Boolean
  fun executeOnDispatchThread(modalityState: ModalityState, action: () -> Unit)
  fun executeBackground(action: () -> Unit)
  fun <T> computeReadAction(computation: () -> T): T
  fun <T> computeWriteSafeAction(computation: () -> T): T
}

class Project(
  val psiProject: PsiProject,
  val executionScheduler: PsiExecutionScheduler,
  documentManagerFactory: (Project) -> PsiDocumentManager = { DefaultPsiDocumentManager(it) },
) : AutoCloseable {
  private val disposed = AtomicBoolean(false)
  val stableId get() = psiProject.stableId
  val isDisposed get() = disposed.get() || psiProject.isDisposed
  val documentManager: PsiDocumentManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    requireActive()
    documentManagerFactory(this)
  }
  fun requireActive() { check(!isDisposed) { "Project is disposed" } }
  override fun close() {
    if (disposed.compareAndSet(false, true)) {
      if (documentManagerInitialized()) documentManager.close()
      PsiDocumentManager.unregister(this)
      PsiDocumentEvents.disposeProject(psiProject)
    }
  }
  private fun documentManagerInitialized(): Boolean =
    runCatching { documentManager }.isSuccess && !disposed.get()
}

class VirtualFile(val psiVirtualFile: PsiVirtualFile) {
  val identity get() = psiVirtualFile.stableId?.takeIf { it.isNotBlank() } ?: psiVirtualFile.uri.toString()
  val uri get() = psiVirtualFile.uri
  val name get() = psiVirtualFile.name
  val isValid get() = psiVirtualFile.isValid
  val isWritable get() = psiVirtualFile.isWritable
  val isDirectory get() = psiVirtualFile.isDirectory
  val modificationStamp get() = psiVirtualFile.modificationStamp
  override fun equals(other: Any?) = other is VirtualFile && identity == other.identity
  override fun hashCode() = identity.hashCode()
  override fun toString() = "VirtualFile($identity)"
}

class Document(
  val editorDocument: EditorDocument,
  val virtualFile: VirtualFile,
  val context: CodeInsightContext = CodeInsightContext.DEFAULT,
  private val committedTextProjection: (() -> CharSequence)? = null,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)
  val id get() = editorDocument.id.value
  val version get() = editorDocument.version.value
  val modificationStamp get() = version
  val byteLength get() = editorDocument.byteLength
  val lineCount get() = editorDocument.lineCount
  val isDirty get() = editorDocument.isDirty
  val isClosed get() = closed.get()
  internal fun committedText(): CharSequence = committedTextProjection?.invoke()
    ?: throw IllegalStateException("No immutable committed-text projection; use DocumentSnapshot bounded reads")
  internal fun requireOpen() { check(!closed.get()) { "Document adapter is closed" } }
  override fun close() { closed.compareAndSet(false, true) }
  override fun equals(other: Any?) = other is Document && id == other.id && virtualFile.identity == other.virtualFile.identity
  override fun hashCode() = 31 * id.hashCode() + virtualFile.identity.hashCode()
}

fun interface Computable<T> { fun compute(): T }

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.CONSTRUCTOR)
@Retention(AnnotationRetention.BINARY)
annotation class RequiresBackgroundThread(val generateAssertion: Boolean = true)

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.CONSTRUCTOR)
@Retention(AnnotationRetention.BINARY)
annotation class RequiresEdt

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.CONSTRUCTOR)
@Retention(AnnotationRetention.BINARY)
annotation class RequiresReadLock
