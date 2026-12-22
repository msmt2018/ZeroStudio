package com.zerostudio.idea.editor.language.psi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PsiReplacementRuntimeTest {
  private class TestProject : PsiProject {
    override val stableId = "test-project"
    override val isDisposed = false
    override val extensionRegistry = PsiExtensionRegistry()
    override val navigationService = object : PsiNavigationService {
      override fun canNavigate(element: PsiElement) = element.isValid
      override fun navigate(element: PsiElement, offset: Int, requestFocus: Boolean) = Unit
    }
    override val reparseScheduler = object : PsiReparseScheduler {
      override fun schedule(file: PsiVirtualFile, previousLanguage: PsiLanguage, newLanguage: PsiLanguage) = Unit
      override fun cancel(file: PsiVirtualFile) = Unit
    }
    override val filePropertyStore = object : PsiFilePropertyStore {
      private val values = HashMap<String, ByteArray>()
      override fun read(fileStableId: String, propertyId: String, schemaVersion: Int): ByteArray? =
        values["$fileStableId:$propertyId:$schemaVersion"]?.copyOf()
      override fun write(fileStableId: String, propertyId: String, schemaVersion: Int, value: ByteArray): Boolean {
        val key = "$fileStableId:$propertyId:$schemaVersion"
        val previous = values[key]
        if (previous != null && previous.contentEquals(value)) return false
        values[key] = value.copyOf()
        return true
      }
      override fun remove(fileStableId: String, propertyId: String) {
        values.keys.removeAll { it.startsWith("$fileStableId:$propertyId:") }
      }
    }
  }

  private open class TestElement(
    override val project: PsiProject,
    override val text: String,
  ) : PsiElement {
    override val textRange = PsiTextRange.from(0, text.length)
    override val isValid = true
    override fun replaceText(range: PsiTextRange, newText: String): PsiElement {
      require(textRange.contains(range))
      return TestElement(project, text.substring(0, range.startOffset) + newText + text.substring(range.endOffset))
    }
  }

  private class TestHost(project: PsiProject, text: String) :
    TestElement(project, text), PsiLanguageInjectionHost

  @Test fun textRangeUsesHalfOpenUtf16ElementCoordinates() {
    val range = PsiTextRange(1, 4)
    assertTrue(range.contains(1))
    assertFalse(range.contains(4))
    assertEquals("bcd", range.substring("abcde"))
    assertTrue(PsiTextRange(0, 5).contains(range))
  }

  @Test fun manipulatorRegistrySelectsAndExecutesRegisteredManipulator() {
    val project = TestProject()
    val element = TestElement(project, "prefix:value")
    val registration = ElementManipulators.register(
      TestElement::class.java,
      object : AbstractElementManipulator<TestElement>() {
        override fun getRangeInElement(element: TestElement) = PsiTextRange(7, element.textLength)
      },
    )
    try {
      assertEquals("value", ElementManipulators.getValueText(element))
      val changed = ElementManipulators.handleContentChange(element, "updated")
      assertEquals("prefix:updated", changed.text)
    } finally {
      registration.close()
    }
  }

  @Test fun simpleEscaperDecodesAndMapsOnlyInRangeOffsets() {
    val host = TestHost(TestProject(), "\"abc\"")
    val escaper = LiteralTextEscaper.createSimple(host)
    val decoded = StringBuilder()
    assertTrue(escaper.decode(PsiTextRange(1, 4), decoded))
    assertEquals("abc", decoded.toString())
    assertEquals(2, escaper.getOffsetInHost(1, PsiTextRange(1, 4)))
    assertEquals(-1, escaper.getOffsetInHost(3, PsiTextRange(1, 4)))
  }

  @Test fun emptyResolveResultIsStableNegativeSingleton() {
    assertNull(EmptyResolveResult.INSTANCE.element)
    assertFalse(EmptyResolveResult.INSTANCE.isValidResult)
    assertTrue(EmptyResolveResult.INSTANCE === EmptyResolveResult.INSTANCE)
  }
}
