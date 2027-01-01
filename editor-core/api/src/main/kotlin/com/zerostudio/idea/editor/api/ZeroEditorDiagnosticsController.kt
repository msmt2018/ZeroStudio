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
import java.util.concurrent.atomic.AtomicLong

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
 * Each analysis result must carry the document version captured when analysis started. A result
 * is rejected if the editor has changed since that version was captured, preventing late analysis
 * responses from reintroducing stale ranges after a newer edit.
 */
class ZeroEditorDiagnosticsController(
    private val editor: CodeEditor,
) : AutoCloseable {

    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val documentVersion = AtomicLong(0L)

    private companion object {
        const val MAX_DIAGNOSTICS = 5_000
    }

    @Volatile
    private var snapshot: List<ZeroEditorDiagnostic> = emptyList()

    /**
     * Sora's DiagnosticsContainer is created with shifting disabled by CodeEditor.invalidateDiagnostics.
     * Its DiagnosticRegion objects are therefore not mutated after publication and can be reused
     * until the immutable source snapshot changes.
     */
    @Volatile
    private var cachedSourceSnapshot: List<ZeroEditorDiagnostic>? = null

    @Volatile
    private var cachedSoraRegions: List<DiagnosticRegion> = emptyList()

    /**
     * Version to capture when starting an analysis request. Submit its result with this same value.
     */
    val currentDocumentVersion: Long
        get() = documentVersion.get()

    private val provider = DiagnosticProvider { container: DiagnosticsContainer ->
        val current = snapshot
        val regions = regionsFor(current, editor.text.length)
        if (regions.isNotEmpty()) {
            container.addDiagnostics(regions)
        }
    }

    private fun regionsFor(
        current: List<ZeroEditorDiagnostic>,
        documentLength: Int,
    ): List<DiagnosticRegion> {
        if (cachedSourceSnapshot === current) return cachedSoraRegions

        val mapped = ArrayList<DiagnosticRegion>(current.size)
        for (diagnostic in current) {
            if (diagnostic.startIndex >= 0 &&
                diagnostic.endIndex >= diagnostic.startIndex &&
                diagnostic.endIndex <= documentLength
            ) {
                mapped.add(diagnostic.toSoraRegion())
            }
        }
        val immutable = mapped.toList()
        cachedSoraRegions = immutable
        cachedSourceSnapshot = current
        return immutable
    }

    private val subscription = editor.subscribeEvent<ContentChangeEvent> { _, _ ->
        val changed = synchronized(lock) {
            if (closed.get()) {
                false
            } else {
                documentVersion.incrementAndGet()
                val hadDiagnostics = snapshot.isNotEmpty()
                snapshot = emptyList()
                hadDiagnostics
            }
        }
        if (changed) invalidateOnEditorThread()
    }

    init {
        editor.registerDiagnosticProvider(provider)
    }

    fun diagnostics(): List<ZeroEditorDiagnostic> = snapshot.toList()

    /**
     * Replace the complete diagnostic snapshot only if it belongs to the current document version.
     *
     * @return false when the result is stale and was not published.
     */
    fun setDiagnostics(
        expectedDocumentVersion: Long,
        diagnostics: Collection<ZeroEditorDiagnostic>,
    ): Boolean {
        checkOpen()
        require(diagnostics.size <= MAX_DIAGNOSTICS) {
            "Diagnostic snapshot exceeds the limit of $MAX_DIAGNOSTICS entries"
        }
        val ids = HashSet<Long>(diagnostics.size)
        val validated = diagnostics.map { diagnostic ->
            validateRangeShape(diagnostic)
            require(ids.add(diagnostic.id)) {
                "Diagnostic IDs must be unique within a snapshot"
            }
            diagnostic.immutableCopy()
        }.sortedWith(
            compareBy<ZeroEditorDiagnostic> { it.startIndex }
                .thenBy { it.endIndex }
                .thenBy { it.id },
        )
        synchronized(lock) {
            checkOpen()
            if (documentVersion.get() != expectedDocumentVersion) return false
            snapshot = validated
        }
        invalidateOnEditorThread()
        return true
    }

    fun addDiagnostic(
        expectedDocumentVersion: Long,
        diagnostic: ZeroEditorDiagnostic,
    ): Boolean {
        checkOpen()
        validateRangeShape(diagnostic)
        val immutable = diagnostic.immutableCopy()
        synchronized(lock) {
            checkOpen()
            if (documentVersion.get() != expectedDocumentVersion) return false
            val existing = snapshot.any { it.id == immutable.id }
            require(existing || snapshot.size < MAX_DIAGNOSTICS) {
                "Diagnostic snapshot exceeds the limit of $MAX_DIAGNOSTICS entries"
            }
            snapshot = (snapshot.filterNot { it.id == immutable.id } + immutable)
                .sortedWith(
                    compareBy<ZeroEditorDiagnostic> { it.startIndex }
                        .thenBy { it.endIndex }
                        .thenBy { it.id },
                )
        }
        invalidateOnEditorThread()
        return true
    }

    fun removeDiagnostic(expectedDocumentVersion: Long, id: Long): Boolean {
        checkOpen()
        val changed = synchronized(lock) {
            if (documentVersion.get() != expectedDocumentVersion) return false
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
            cachedSourceSnapshot = null
            cachedSoraRegions = emptyList()
        }
        editor.unregisterDiagnosticProvider(provider)
    }
}
