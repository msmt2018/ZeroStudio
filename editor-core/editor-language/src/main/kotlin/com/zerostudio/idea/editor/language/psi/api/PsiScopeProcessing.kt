package com.zerostudio.idea.editor.language.psi.api

import java.util.Collections

/** Scope level supplied by a language frontend (file, block, type, module, or custom scope). */
data class PsiScopeLevel(
  val id: String,
  val declarations: List<PsiElement>,
  val parentLevelId: String? = null,
) {
  init {
    require(id.isNotBlank())
    require(parentLevelId == null || parentLevelId.isNotBlank())
  }
}

/** Ordered scope chain; the first level is the innermost lexical scope. */
class PsiScopeChain(levels: List<PsiScopeLevel>) {
  val levels: List<PsiScopeLevel> = Collections.unmodifiableList(levels.toList())

  init {
    require(this.levels.map { it.id }.distinct().size == this.levels.size)
    require(this.levels.isNotEmpty())
  }
}

/** Result of a bounded scope walk. */
data class PsiScopeProcessingResult(
  val processedDeclarations: Int,
  val stopped: Boolean,
  val exhausted: Boolean,
  val stoppedAtLevelId: String?,
) {
  init {
    require(processedDeclarations >= 0)
    require(!(stopped && exhausted))
  }
}

/**
 * Executes a scope processor from the innermost level outward.
 * Returning false from execute stops immediately, matching the processor contract.
 */
object PsiScopeProcessing {
  fun process(
    chain: PsiScopeChain,
    processor: PsiScopeProcessor,
    initialState: PsiResolveState = PsiResolveState(),
    maxDeclarations: Int = 100_000,
  ): PsiScopeProcessingResult {
    require(maxDeclarations > 0)
    var processed = 0
    for (level in chain.levels) {
      for (declaration in level.declarations) {
        if (processed >= maxDeclarations) {
          return PsiScopeProcessingResult(processed, stopped = false, exhausted = false, stoppedAtLevelId = level.id)
        }
        processed++
        if (!processor.execute(declaration, initialState)) {
          return PsiScopeProcessingResult(processed, stopped = true, exhausted = false, stoppedAtLevelId = level.id)
        }
      }
    }
    return PsiScopeProcessingResult(processed, stopped = false, exhausted = true, stoppedAtLevelId = null)
  }
}
