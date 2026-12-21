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
    this.levels.forEachIndexed { index, level ->
      val expectedParentId = this.levels.getOrNull(index + 1)?.id
      require(level.parentLevelId == expectedParentId) {
        "Scope level ${level.id} must point to the next outer level ${expectedParentId ?: "<root>"}"
      }
    }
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
    var state = initialState
    for (level in chain.levels) {
      for (declaration in level.declarations) {
        if (processed >= maxDeclarations) {
          return PsiScopeProcessingResult(
            processedDeclarations = processed,
            stopped = false,
            exhausted = false,
            stoppedAtLevelId = level.id,
          )
        }

        state = processor.stateFor(declaration, state)
        processed++
        if (!processor.execute(declaration, state)) {
          return PsiScopeProcessingResult(
            processedDeclarations = processed,
            stopped = true,
            exhausted = false,
            stoppedAtLevelId = level.id,
          )
        }

        when (processor.event(declaration, state)) {
          PsiScopeProcessorEvent.CONTINUE -> Unit
          PsiScopeProcessorEvent.STOP -> return PsiScopeProcessingResult(
            processedDeclarations = processed,
            stopped = true,
            exhausted = false,
            stoppedAtLevelId = level.id,
          )
          PsiScopeProcessorEvent.CHANGE_LEVEL -> break
        }
      }
    }
    return PsiScopeProcessingResult(
      processedDeclarations = processed,
      stopped = false,
      exhausted = true,
      stoppedAtLevelId = null,
    )
  }
}
