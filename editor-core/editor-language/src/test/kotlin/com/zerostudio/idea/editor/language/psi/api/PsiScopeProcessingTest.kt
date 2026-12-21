package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PsiScopeProcessingTest {
  @Test
  fun scopeChainRequiresExactInnermostToOutermostParentLinks() {
    val inner = level("inner", "outer")
    val outer = level("outer", null)

    assertEquals(listOf("inner", "outer"), PsiScopeChain(listOf(inner, outer)).levels.map { it.id })
    assertTrue(runCatching { PsiScopeChain(listOf(inner, level("other", null))) }.isFailure)
  }

  @Test
  fun processorStateFlowsAcrossDeclarationsAndLevels() {
    val declarations = listOf(element("inner-a"), element("outer-a"))
    val chain = PsiScopeChain(
      listOf(
        level("inner", "outer", declarations.take(1)),
        level("outer", null, declarations.drop(1)),
      ),
    )
    val seen = ArrayList<String>()
    val processor = object : PsiScopeProcessor {
      override fun execute(element: PsiElement, state: PsiResolveState): Boolean {
        seen += "${element.id.value}:${state["count"]}"
        return true
      }

      override fun stateFor(element: PsiElement, current: PsiResolveState): PsiResolveState =
        current.with("count", ((current["count"] as? Int) ?: 0) + 1)
    }

    val result = PsiScopeProcessing.process(chain, processor)

    assertEquals(listOf("inner-a:1", "outer-a:2"), seen)
    assertEquals(2, result.processedDeclarations)
    assertTrue(result.exhausted)
    assertFalse(result.stopped)
  }

  @Test
  fun changeLevelSkipsRemainingDeclarationsInCurrentScope() {
    val inner = listOf(element("inner-a"), element("inner-b"))
    val outer = element("outer-a")
    val chain = PsiScopeChain(
      listOf(level("inner", "outer", inner), level("outer", null, listOf(outer))),
    )
    val seen = ArrayList<String>()
    val processor = object : PsiScopeProcessor {
      override fun execute(element: PsiElement, state: PsiResolveState): Boolean {
        seen += element.id.value
        return true
      }

      override fun event(element: PsiElement, state: PsiResolveState): PsiScopeProcessorEvent =
        if (element.id.value == "inner-a") PsiScopeProcessorEvent.CHANGE_LEVEL
        else PsiScopeProcessorEvent.CONTINUE
    }

    val result = PsiScopeProcessing.process(chain, processor)

    assertEquals(listOf("inner-a", "outer-a"), seen)
    assertTrue(result.exhausted)
  }

  @Test
  fun stopEventStopsTheCompleteWalk() {
    val chain = PsiScopeChain(listOf(level("root", null, listOf(element("one"), element("two")))))
    val processor = object : PsiScopeProcessor {
      override fun execute(element: PsiElement, state: PsiResolveState): Boolean = true
      override fun event(element: PsiElement, state: PsiResolveState): PsiScopeProcessorEvent =
        PsiScopeProcessorEvent.STOP
    }

    val result = PsiScopeProcessing.process(chain, processor)

    assertTrue(result.stopped)
    assertFalse(result.exhausted)
    assertEquals(1, result.processedDeclarations)
  }

  private fun level(id: String, parent: String?, declarations: List<PsiElement> = emptyList()) =
    PsiScopeLevel(id, declarations, parent)

  private fun element(id: String): PsiElement = object : PsiElement {
    override val id = ElementId(id)
    override val kind = "declaration"
    override val range = TextRange(TextOffset(0L), TextOffset(1L))
    override val name: String? = id
    override val parent: PsiElement? = null
    override val isValid: Boolean = true
    override fun children(pageSize: Int): Sequence<PsiElement> = emptySequence()
    override fun findElementAt(byteOffset: Long): PsiElement? = null
    override fun accept(visitor: PsiElementVisitor) = visitor.visitElement(this)
    override fun text(textProvider: PsiTextProvider): CharSequence = textProvider.read(range)
  }
}
