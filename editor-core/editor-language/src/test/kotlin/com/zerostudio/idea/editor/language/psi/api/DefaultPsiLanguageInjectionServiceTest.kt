package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class DefaultPsiLanguageInjectionServiceTest {
  private class Host : PsiLanguageInjectionHost {
    override val id = ElementId("injection-host")
    override val kind = "string"
    override val range = TextRange(TextOffset(10L), TextOffset(30L))
    override val name: String? = "query"
    override val parent: PsiElement? = null
    override var isValid: Boolean = true

    override fun children(pageSize: Int): Sequence<PsiElement> {
      require(pageSize > 0)
      return emptySequence()
    }

    override fun findElementAt(byteOffset: Long): PsiElement? =
      takeIf { byteOffset >= range.start.byteOffset && byteOffset < range.end.byteOffset }

    override fun accept(visitor: PsiElementVisitor) = visitor.visitElement(this)

    override fun text(textProvider: PsiTextProvider): CharSequence = textProvider.read(range)

    override fun injectionPlaces(): List<PsiInjectionPlace> = emptyList()

    override fun createLiteralTextEscaper(): PsiLiteralTextEscaper =
      object : PsiLiteralTextEscaper {
        override fun decode(hostText: CharSequence): CharSequence = hostText.toString().uppercase()

        override fun getOffsetInHost(
          decodedOffset: Int,
          hostText: CharSequence,
          decodedText: CharSequence,
        ): Long? = decodedOffset.toLong()
      }
  }

  private fun candidate(
    languageId: String = "sql",
    start: Long = 12L,
    end: Long = 20L,
    prefix: String = "",
    suffix: String = "",
  ) = PsiLanguageInjectionCandidate(
    languageId,
    PsiInjectionPlace(TextRange(TextOffset(start), TextOffset(end)), prefix, suffix),
  )

  private fun provider(
    providerId: String,
    providerPriority: Int,
    block: (PsiLanguageInjectionHost) -> List<PsiLanguageInjectionCandidate>,
  ) = object : PsiLanguageInjectionProvider {
    override val id: String = providerId
    override val priority: Int = providerPriority
    override fun injections(host: PsiLanguageInjectionHost) = block(host)
  }

  private fun service(
    registry: DefaultPsiLanguageInjectionProviderRegistry,
    maxCandidates: Int = 16,
  ) = DefaultPsiLanguageInjectionService(
    registry = registry,
    textProvider = { PsiTextProvider { _ -> "select *" } },
    maxCandidatesPerHost = maxCandidates,
  )

  @Test
  fun providersRunByPriorityAndProduceDecodedImmutableDescriptors() {
    val registry = DefaultPsiLanguageInjectionProviderRegistry()
    val order = ArrayList<String>()
    registry.register(provider("low", 1) {
      order += "low"
      listOf(candidate(languageId = "json"))
    })
    registry.register(provider("high", 10) {
      order += "high"
      listOf(candidate(prefix = "SELECT "))
    })

    val result = service(registry).injections(Host())

    assertEquals(listOf("high", "low"), order)
    assertEquals(listOf("sql", "json"), result.map { it.languageId })
    assertEquals("SELECT *", result.first().decodedText)
    assertEquals(12L, result.first().hostRange.start.byteOffset)
    assertThrows(UnsupportedOperationException::class.java) {
      (result as MutableList).clear()
    }
    registry.close()
  }

  @Test
  fun duplicateCandidatesAreRemovedAndRegistrationCanBeUnregisteredIdempotently() {
    val registry = DefaultPsiLanguageInjectionProviderRegistry()
    val handle = registry.register(provider("duplicate", 0) {
      listOf(candidate(), candidate())
    })

    assertEquals(1, service(registry).injections(Host()).size)
    handle.close()
    handle.close()
    assertEquals(0, registry.registrations().size)
    registry.close()
  }

  @Test
  fun invalidHostRangesFailClosed() {
    val registry = DefaultPsiLanguageInjectionProviderRegistry()
    registry.register(provider("outside", 0) {
      listOf(candidate(start = 9L, end = 20L))
    })

    assertThrows(IllegalArgumentException::class.java) {
      service(registry).injections(Host())
    }
    registry.close()
  }

  @Test
  fun providerFailureDoesNotPreventLaterProviders() {
    val registry = DefaultPsiLanguageInjectionProviderRegistry()
    registry.register(provider("broken", 10) {
      throw IllegalStateException("provider failure")
    })
    registry.register(provider("working", 0) { listOf(candidate()) })

    assertEquals(1, service(registry).injections(Host()).size)
    registry.close()
  }

  @Test
  fun closedRegistryRejectsRegistrationAndQueries() {
    val registry = DefaultPsiLanguageInjectionProviderRegistry()
    registry.close()

    assertThrows(IllegalStateException::class.java) {
      registry.register(provider("late", 0) { emptyList() })
    }
    assertThrows(IllegalStateException::class.java) {
      registry.registrations()
    }
  }

  @Test
  fun invalidHostIsRejectedBeforeProviderExecution() {
    val registry = DefaultPsiLanguageInjectionProviderRegistry()
    var called = false
    registry.register(provider("provider", 0) {
      called = true
      listOf(candidate())
    })
    val host = Host().apply { isValid = false }

    assertThrows(IllegalArgumentException::class.java) {
      service(registry).injections(host)
    }
    assertFalse(called)
    registry.close()
  }
}
