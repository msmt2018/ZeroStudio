package com.zerostudio.idea.editor.language.psi

import java.util.concurrent.atomic.AtomicReference

/**
 * Parser instrumentation hook. Metrics are scoped to one immutable document version; handlers
 * must not retain builders or snapshots beyond their callback unless they acquire their own lease.
 */
object ParsingDiagnostics {
  fun interface ParserDiagnosticsHandler {
    fun registerParse(builder: PsiBuilder, language: PsiLanguage, parsingTimeNs: Long)
  }

  private val handler = AtomicReference<ParserDiagnosticsHandler?>(null)

  @JvmStatic fun registerHandler(value: ParserDiagnosticsHandler?): AutoCloseable {
    handler.set(value)
    return AutoCloseable { handler.compareAndSet(value, null) }
  }

  @JvmStatic fun registerParse(builder: PsiBuilder, language: PsiLanguage, parsingTimeNs: Long) {
    require(parsingTimeNs >= 0L)
    handler.get()?.registerParse(builder, language, parsingTimeNs)
  }
}

/** Minimal parser-runtime contract, independent of IntelliJ's parser builder. */
interface PsiBuilder {
  val documentId: String
  val documentVersion: Long
  val consumedByteLength: Long
  val createdNodeCount: Long
  val errorCount: Long
}
