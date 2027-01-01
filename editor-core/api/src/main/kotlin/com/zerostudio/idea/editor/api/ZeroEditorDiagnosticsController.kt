package com.zerostudio.idea.editor.api

import android.os.Looper
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticDetail
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticProvider
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticRegion
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticsContainer
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.subscribeEvent
import java.util.concurrent.atomic.AtomicBoolean

enum class ZeroEditorDiagnosticSeverity(val soraValue: Short) {
    NONE(DiagnosticRegion.SEVERITY_NONE),
    TYPO(DiagnosticRegion.SEVERITY_TYPO),
    WARNING(DiagnosticRegion.SEVERITY_WARNING),
    ERROR(DiagnosticRegion.SEVERITY_ERROR),
}

data class ZeroEditorDiagnostic(
    val id: Long,
    val startIndex: Int,
    val endIndex: Int,
    val severity: ZeroEditorDiagnosticSeverity,
    val briefMessage: CharSequence,
    val detailedMessage: CharSequence? = null,
) {
    internal fun toSoraRegion(): DiagnosticRegion = DiagnosticRegion(
        startIndex,
        endIndex,
        severity.soraValue,
        id,
        DiagnosticDetail(briefMessage, detailedMessage),
    )

    internal fun immutableCopy(): ZeroEditorDiagnostic = copy(
        briefMessage = briefMessage.toString(),
        detailedMessage = detailedMessage?.toString(),
    )
}

/**
 * Lifecycle-owned adapter for Sora's native diagnostic provider and renderer.
 *
 * Diagnostic snapshots may be submitted from analysis worker threads. These APIs never read
 * CodeEditor or Content from the caller thread. The provider is invoked by Sora on its editor
 * thread and filters offsets against the then-current document length.
 *
 * Text mutations clear the snapshot because the controller cannot infer the source document
 * version of an analysis result. The analysis owner must publish a fresh snapshot.
 */
class ZeroEditorDiagnosticsController(
    private val editor: CodeEditor,
) : AutoCloseable {

    private val lock = Any()
    private val closed = AtomicBoolean(false)

    @Volatile
    private var snapshot: List<ZeroEditorDiagnostic> = emptyList()

    private val provider = DiagnosticProvider { container ->
        val documentLength = editor.text.length
        val current = snapshot
        val valid = current.asSequence()
            .filter { it.startIndex >= 0 && it.endIndex >= it.startIndex && it.endIndex <= documentLength }
            .map(ZeroEditorDiagnostic::toSoraRegion)
            .toList()
        if (valid.isNotEmpty()) {
            container.addDiagnostics(valid)
        }
    }

    private val subscription = editor.subscribeEvent<ContentChangeEvent> { _, _ ->
        val changed = synchronized(lock) {
            if (closed.get() || snapshot.isEmpty()) {
                false
            } else {
                snapshot = emptyList()
                true
            }
        }
        if (changed) invalidateOnEditorThread()
    }

    init {
        editor.registerDiagnosticProvider(provider)
    }

    fun diagnostics(): List<ZeroEditorDiagnostic> = snapshot.toList()

    /**
     * Replace the complete diagnostic snapshot. Safe to call from a background analysis thread.
     * Ranges are checked for internal consistency here; the editor-thread provider additionally
     * checks their upper bound against the current document length before publishing to Sora.
     */
    fun setDiagnostics(diagnostics: Collection<ZeroEditorDiagnostic>) {
        checkOpen()
        val validated = diagnostics.map { diagnostic ->
            validateRangeShape(diagnostic)
            diagnostic.immutableCopy()
        }.sortedWith(
            compareBy<ZeroEditorDiagnostic> { it.startIndex }
                .thenBy { it.endIndex }
                .thenBy { it.id },
        )
        require(validated.map { it.id }.toSet().size == validated.size) {
            "Diagnostic IDs must be unique within a snapshot"
        }
        synchronized(lock) {
            checkOpen()
            snapshot = validated
        }
        invalidateOnEditorThread()
    }

    fun addDiagnostic(diagnostic: ZeroEditorDiagnostic) {
        checkOpen()
        validateRangeShape(diagnostic)
        val immutable = diagnostic.immutableCopy()
        synchronized(lock) {
            checkOpen()
            snapshot = (snapshot.filterNot { it.id == immutable.id } + immutable)
                .sortedWith(
                    compareBy<ZeroEditorDiagnostic> { it.startIndex }
                        .thenBy { it.endIndex }
                        .thenBy { it.id },
                )
        }
        invalidateOnEditorThread()
    }

    fun removeDiagnostic(id: Long): Boolean {
        checkOpen()
        val changed = synchronized(lock) {
            val updated = snapshot.filterNot { it.id == id }
            if (updated.size == snapshot.size) {
                false
            } else {
                snapshot = updated
                true
            }
        }
        if (changed) invalidateOnEditorThread()
        return changed
    }

    fun clear() {
        checkOpen()
        val changed = synchronized(lock) {
            if (snapshot.isEmpty()) {
                false
            } else {
                snapshot = emptyList()
                true
            }
        }
        if (changed) invalidateOnEditorThread()
    }

    private fun validateRangeShape(diagnostic: ZeroEditorDiagnostic) {
        require(diagnostic.startIndex >= 0) { "Diagnostic start index must not be negative" }
        require(diagnostic.endIndex >= diagnostic.startIndex) {
            "Diagnostic end index must not precede its start index"
        }
    }

    private fun invalidateOnEditorThread() {
        if (closed.get()) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (!closed.get()) editor.invalidateDiagnostics()
        } else {
            editor.post {
                if (!closed.get()) editor.invalidateDiagnostics()
            }
        }
    }

    private fun checkOpen() {
        check(!closed.get()) { "Diagnostics controller has been closed" }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        subscription.unsubscribe()
        synchronized(lock) {
            snapshot = emptyList()
        }
        editor.unregisterDiagnosticProvider(provider)
    }
}
