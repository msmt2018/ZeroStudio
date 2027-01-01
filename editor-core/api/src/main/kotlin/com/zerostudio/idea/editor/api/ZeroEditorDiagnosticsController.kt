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
}

/**
 * Lifecycle-owned adapter for Sora's native diagnostic provider and renderer.
 *
 * Analysis engines may compute diagnostics off-thread and submit immutable snapshots here.
 * Diagnostics are cleared on every text mutation so stale offsets are never rendered against a
 * changed document. The analysis owner is responsible for publishing a fresh snapshot.
 */
class ZeroEditorDiagnosticsController(
    private val editor: CodeEditor,
) : AutoCloseable {

    private val lock = Any()
    private val closed = AtomicBoolean(false)

    @Volatile
    private var snapshot: List<ZeroEditorDiagnostic> = emptyList()

    private val provider = DiagnosticProvider { container ->
        val current = snapshot
        if (current.isNotEmpty()) {
            container.addDiagnostics(current.map(ZeroEditorDiagnostic::toSoraRegion))
        }
    }

    private val subscription = editor.subscribeEvent<ContentChangeEvent> { _, _ ->
        if (!closed.get() && snapshot.isNotEmpty()) {
            snapshot = emptyList()
            invalidateOnEditorThread()
        }
    }

    init {
        editor.registerDiagnosticProvider(provider)
    }

    fun diagnostics(): List<ZeroEditorDiagnostic> = snapshot

    fun setDiagnostics(diagnostics: Collection<ZeroEditorDiagnostic>) {
        checkOpen()
        val documentLength = editor.text.length
        val validated = diagnostics.map { diagnostic ->
            require(diagnostic.startIndex >= 0) { "Diagnostic start index must not be negative" }
            require(diagnostic.endIndex >= diagnostic.startIndex) {
                "Diagnostic end index must not precede its start index"
            }
            require(diagnostic.endIndex <= documentLength) {
                "Diagnostic range exceeds the current document length"
            }
            diagnostic
        }.sortedWith(compareBy<ZeroEditorDiagnostic> { it.startIndex }.thenBy { it.endIndex })
        synchronized(lock) {
            checkOpen()
            snapshot = validated
        }
        invalidateOnEditorThread()
    }

    fun addDiagnostic(diagnostic: ZeroEditorDiagnostic) {
        checkOpen()
        val current = snapshot.toMutableList()
        current.removeAll { it.id == diagnostic.id }
        current.add(diagnostic)
        setDiagnostics(current)
    }

    fun removeDiagnostic(id: Long): Boolean {
        checkOpen()
        val current = snapshot
        val updated = current.filterNot { it.id == id }
        if (updated.size == current.size) return false
        setDiagnostics(updated)
        return true
    }

    fun clear() {
        checkOpen()
        if (snapshot.isEmpty()) return
        snapshot = emptyList()
        invalidateOnEditorThread()
    }

    private fun invalidateOnEditorThread() {
        if (closed.get()) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            editor.invalidateDiagnostics()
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
        snapshot = emptyList()
        editor.unregisterDiagnosticProvider(provider)
    }
}
