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


  @Test fun parserDefinitionsArePriorityOrderedAndCloseable() {
    val project = TestProject()
    val language = PsiLanguage("test-language")
    val type = PsiElementType("FILE", language)
    val registry = PsiParserDefinitionRegistry(project)
    fun definition(name: String) = object : PsiParserDefinition {
      override val language = PsiLanguage("test-language", name)
      override val fileNodeType = PsiElementType("FILE", language)
      override val whitespaceTokens = emptySet<PsiElementType>()
      override val commentTokens = emptySet<PsiElementType>()
      override val stringLiteralTokens = emptySet<PsiElementType>()
      override fun createLexer(project: PsiProject): PsiLexer = error("not used")
      override fun createParser(project: PsiProject): PsiParser = PsiParser { root, builder ->
        builder.createNode(root, PsiTextRange(builder.windowStartOffset, builder.windowEndOffset))
      }
    }
    val low = registry.register(definition("low"), priority = 1)
    val high = registry.register(definition("high"), priority = 10)
    try {
      assertEquals("high", registry.find(language)?.language?.displayName)
      assertEquals(2, registry.all().size)
    } finally {
      high.close()
      low.close()
    }
    assertNull(registry.find(language))
    assertTrue(registry.all().isEmpty())
  }

  @Test fun versionedParseCoordinatorRejectsSupersededResults() {
    val coordinator = VersionedPsiParseCoordinator()
    val first = coordinator.begin("document-1", 1)
    val second = coordinator.begin("document-1", 2)
    assertTrue(first.isCancelled)
    assertFalse(coordinator.isCurrent(first))
    assertTrue(coordinator.isCurrent(second))
    val language = PsiLanguage("test-language")
    val rootType = PsiElementType("FILE", language)
    val result = VersionedPsiParseCoordinator.ParseResult(
      documentId = "document-1",
      documentVersion = 1,
      windowStartOffset = 0,
      windowEndOffset = 0,
      root = PsiAstNode(rootType, PsiTextRange(0, 0)),
      errors = emptyList(),
      parsingTimeNs = 0,
    )
    var delivered = false
    assertFalse(coordinator.publish(first, result) { delivered = true })
    assertFalse(delivered)
    coordinator.cancel("document-1")
    assertFalse(coordinator.isCurrent(second))
  }

  @Test fun emptyResolveResultIsStableNegativeSingleton() {
    assertNull(EmptyResolveResult.INSTANCE.element)
    assertFalse(EmptyResolveResult.INSTANCE.isValidResult)
    assertTrue(EmptyResolveResult.INSTANCE === EmptyResolveResult.INSTANCE)
  }

  @Test fun astTreeIndexesParentsAndFindsDeepestNode() {
    val language = PsiLanguage("ast-test")
    val rootType = PsiElementType("ROOT", language)
    val groupType = PsiElementType("GROUP", language)
    val tokenType = PsiElementType("TOKEN", language)
    val token = PsiAstNode(tokenType, PsiTextRange(1, 3))
    val group = PsiAstNode(groupType, PsiTextRange(0, 4), listOf(token))
    val root = PsiAstNode(rootType, PsiTextRange(0, 5), listOf(group))
    val tree = PsiAstTree(root, "abcde")
    assertTrue(tree.findDeepestNodeAt(2) === token)
    assertTrue(tree.findParentOf(token) === group)
    assertEquals("bc", tree.textOf(token).toString())
    assertTrue(tree.findNodeAt(2, rootType) === root)
  }

  @Test fun astPsiWrappersShareTreeAndPreserveParentIdentity() {
    val project = TestProject()
    val language = PsiLanguage("ast-wrapper-test")
    val rootType = PsiElementType("ROOT", language)
    val leafType = PsiElementType("LEAF", language)
    val leaf = PsiAstNode(leafType, PsiTextRange(1, 3))
    val root = PsiAstNode(rootType, PsiTextRange(0, 3), listOf(leaf))
    val psiRoot = PsiAstElement.create(project, PsiAstTree(root, "abc"))
    val child = psiRoot.children.single() as PsiAstElement
    assertTrue(child.parent === psiRoot)
    assertEquals("bc", child.text.toString())
    assertTrue(psiRoot.findElementAt(1) === child)
  }

  @Test fun parseResultStoreRejectsOlderVersionsAndEvictsLeastRecentlyUsed() {
    val store = PsiParseResultStore(maxDocuments = 2)
    val language = PsiLanguage("store-test")
    val type = PsiElementType("ROOT", language)
    fun result(id: String, version: Long) =
      VersionedPsiParseCoordinator.ParseResult(
        documentId = id,
        documentVersion = version,
        windowStartOffset = 0,
        windowEndOffset = 1,
        root = PsiAstNode(type, PsiTextRange(0, 1)),
        errors = emptyList(),
        parsingTimeNs = 0,
        sourceWindow = "x",
      )
    assertTrue(store.put(result("a", 2)))
    assertTrue(store.put(result("b", 1)))
    assertEquals(2L, store.get("a", 2)?.documentVersion)
    assertTrue(store.put(result("c", 1)))
    assertNull(store.get("b", 1))
    assertFalse(store.put(result("a", 1)))
    assertEquals(2, store.size())
    store.close()
  }
}
