package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.LanguageFile
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import com.zerostudio.idea.editor.language.api.ParserRequest
import com.zerostudio.idea.editor.language.impl.LanguageFrontendSession
import com.zerostudio.idea.editor.language.impl.LanguageFrontendSessionFactory
import com.zerostudio.idea.editor.language.impl.LanguageFrontendSelectionRequest
import java.util.Collections

/**
 * Bidirectional mapping between injected UTF-16 character boundaries and host UTF-8 byte offsets.
 *
 * The escaper owns language-specific decoding semantics. A mapping is retained only when the
 * escaper returns a valid, monotonic host byte boundary. Prefix/suffix positions are synthetic
 * and deliberately have no host mapping.
 */
class PsiInjectedOffsetMap private constructor(
  val prefixLength: Int,
  val decodedLength: Int,
  val suffixLength: Int,
  private val injectedToHostOffsets: Map<Int, Long>,
  private val hostToInjectedOffsets: Map<Long, Int>,
) {
  val injectedTextLength: Int
    get() = prefixLength + decodedLength + suffixLength

  fun injectedToHost(injectedUtf16Offset: Int): Long? {
    if (injectedUtf16Offset < prefixLength ||
      injectedUtf16Offset > prefixLength + decodedLength
    ) return null
    return injectedToHostOffsets[injectedUtf16Offset]
  }

  fun hostToInjected(hostUtf8ByteOffset: Long): Int? =
    hostToInjectedOffsets[hostUtf8ByteOffset]

  companion object {
    fun create(
      place: PsiInjectionPlace,
      hostText: CharSequence,
      decodedText: CharSequence,
      escaper: PsiLiteralTextEscaper,
    ): PsiInjectedOffsetMap {
      val hostUtf8Length = hostText.toString().toByteArray(Charsets.UTF_8).size.toLong()
      require(hostUtf8Length == place.hostRange.length) {
        "Host text provider must return exactly the requested UTF-8 byte range"
      }
      val validHostBoundaries = utf8Boundaries(hostText)
      val forward = LinkedHashMap<Int, Long>()
      val reverseCandidates = LinkedHashMap<Long, MutableList<Int>>()
      var previousHostOffset = -1L

      for (decodedOffset in 0..decodedText.length) {
        if (!isUnicodeScalarBoundary(decodedText, decodedOffset)) continue
        val relativeHostOffset = escaper.getOffsetInHost(
          decodedOffset = decodedOffset,
          hostText = hostText,
          decodedText = decodedText,
        ) ?: continue
        if (relativeHostOffset < 0L ||
          relativeHostOffset > hostUtf8Length ||
          relativeHostOffset !in validHostBoundaries ||
          relativeHostOffset < previousHostOffset
        ) continue

        val absoluteHostOffset = Math.addExact(
          place.hostRange.start.byteOffset,
          relativeHostOffset,
        )
        val injectedOffset = Math.addExact(place.prefix.length, decodedOffset)
        forward[injectedOffset] = absoluteHostOffset
        reverseCandidates.getOrPut(absoluteHostOffset) { ArrayList(1) }.add(injectedOffset)
        previousHostOffset = relativeHostOffset
      }

      val reverse = LinkedHashMap<Long, Int>()
      reverseCandidates.forEach { (hostOffset, injectedOffsets) ->
        if (injectedOffsets.size == 1) reverse[hostOffset] = injectedOffsets.single()
      }
      return PsiInjectedOffsetMap(
        prefixLength = place.prefix.length,
        decodedLength = decodedText.length,
        suffixLength = place.suffix.length,
        injectedToHostOffsets = Collections.unmodifiableMap(forward),
        hostToInjectedOffsets = Collections.unmodifiableMap(reverse),
      )
    }

    private fun isUnicodeScalarBoundary(text: CharSequence, offset: Int): Boolean {
      if (offset < 0 || offset > text.length) return false
      if (offset == 0 || offset == text.length) return true
      return !(Character.isHighSurrogate(text[offset - 1]) &&
        Character.isLowSurrogate(text[offset]))
    }

    private fun utf8Boundaries(text: CharSequence): Set<Long> {
      val result = HashSet<Long>()
      var byteOffset = 0L
      result += byteOffset
      var index = 0
      while (index < text.length) {
        val codePoint = Character.codePointAt(text, index)
        val charCount = Character.charCount(codePoint)
        byteOffset += String(Character.toChars(codePoint))
          .toByteArray(Charsets.UTF_8).size.toLong()
        index += charCount
        result += byteOffset
      }
      return result
    }
  }
}

/** Immutable ancestry prevents recursive language-injection cycles and excessive nesting. */
data class PsiInjectionAncestry private constructor(
  val entries: List<Entry>,
  val maxDepth: Int,
) {
  data class Entry(
    val languageId: String,
    val hostElementId: com.zerostudio.idea.editor.language.api.ElementId,
    val startByte: Long,
    val endByte: Long,
    val documentVersion: String,
  )

  val depth: Int
    get() = entries.size

  fun descend(
    descriptor: PsiInjectedFileDescriptor,
    parentIdentity: LanguageFileIdentity,
  ): PsiInjectionAncestry {
    require(descriptor.languageId.isNotBlank())
    require(descriptor.hostRange.start.byteOffset >= 0L)
    require(descriptor.hostRange.end.byteOffset > descriptor.hostRange.start.byteOffset)
    require(parentIdentity.documentVersion.toString().isNotBlank())
    check(entries.size < maxDepth) { "Language injection nesting exceeds maxDepth=$maxDepth" }
    val next = Entry(
      languageId = descriptor.languageId,
      hostElementId = descriptor.hostElementId,
      startByte = descriptor.hostRange.start.byteOffset,
      endByte = descriptor.hostRange.end.byteOffset,
      documentVersion = parentIdentity.documentVersion.toString(),
    )
    check(entries.none { it == next }) { "Language injection cycle detected" }
    return PsiInjectionAncestry(entries + next, maxDepth)
  }

  companion object {
    fun root(maxDepth: Int = DEFAULT_MAX_DEPTH): PsiInjectionAncestry {
      require(maxDepth > 0)
      return PsiInjectionAncestry(emptyList(), maxDepth)
    }

    private const val DEFAULT_MAX_DEPTH = 16
  }
}

/** A parsed injected PSI file and the mapping back to its physical host. */
class PsiInjectedFile internal constructor(
  val descriptor: PsiInjectedFileDescriptor,
  val file: PsiFile,
  val viewProvider: PsiFileViewProvider,
  val offsetMap: PsiInjectedOffsetMap,
  val ancestry: PsiInjectionAncestry,
) : AutoCloseable {
  override fun close() = viewProvider.close()
}

/**
 * Creates injected PSI using the normal language frontend pipeline.
 *
 * [languageFileFactory] must create an immutable injected DocumentSnapshot carrying the same
 * document ID and document version as [host.identity], while supplying the injected text and
 * requested language descriptor. This keeps the injected parse pinned to the exact host revision.
 */
class DefaultPsiInjectedFileFactory(
  private val frontendSessions: LanguageFrontendSessionFactory,
  private val textProvider: (PsiLanguageInjectionHost) -> PsiTextProvider?,
  private val languageFileFactory: (
    descriptor: PsiInjectedFileDescriptor,
    injectedText: String,
    hostIdentity: LanguageFileIdentity,
  ) -> LanguageFile?,
  private val maxNestingDepth: Int = 16,
) {
  init {
    require(maxNestingDepth > 0)
  }

  suspend fun create(
    host: PsiLanguageInjectionHost,
    descriptor: PsiInjectedFileDescriptor,
    ancestry: PsiInjectionAncestry = PsiInjectionAncestry.root(maxNestingDepth),
  ): PsiInjectedFile? {
    require(host.isValid) { "Cannot create injected PSI from an invalid host" }
    require(descriptor.hostElementId == host.id) {
      "Injection descriptor belongs to a different host element"
    }
    require(descriptor.hostRange.start.byteOffset >= host.range.start.byteOffset &&
      descriptor.hostRange.end.byteOffset <= host.range.end.byteOffset
    ) { "Injection descriptor range is outside its host" }

    val parentIdentity = host.containingFileIdentity()
      ?: return null
    val nextAncestry = ancestry.descend(descriptor, parentIdentity)
    val provider = textProvider(host) ?: return null
    val hostText = provider.read(descriptor.hostRange)
    val decodedText = descriptor.decodedText.toString()
    val place = PsiInjectionPlace(
      hostRange = descriptor.hostRange,
      prefix = descriptor.prefix,
      suffix = descriptor.suffix,
    )
    val offsetMap = PsiInjectedOffsetMap.create(
      place = place,
      hostText = hostText,
      decodedText = decodedText,
      escaper = host.createLiteralTextEscaper(),
    )
    val injectedText = descriptor.prefix + decodedText + descriptor.suffix
    val languageFile = languageFileFactory(descriptor, injectedText, parentIdentity) ?: return null
    require(languageFile.snapshot.documentId == parentIdentity.documentId) {
      "Injected language input must retain the host document ID"
    }
    require(languageFile.snapshot.version == parentIdentity.documentVersion) {
      "Injected language input must retain the exact host document version"
    }
    require(languageFile.language.id.value == descriptor.languageId) {
      "Injected language input does not match the descriptor language"
    }

    var session: LanguageFrontendSession? = null
    try {
      check(host.isValid) { "Injection host became invalid before parsing" }
      session = frontendSessions.open(
        file = languageFile,
        request = ParserRequest(languageFile),
        selection = LanguageFrontendSelectionRequest(languageId = descriptor.languageId),
      )
      check(host.isValid) { "Injection host became invalid while parsing" }
      val ownedSnapshot = SessionOwnedLanguageStructureSnapshot(session)
      val psiFile = ownedSnapshot.asPsiFile()
      val viewProvider = SingleLanguagePsiFileViewProvider(
        physicalFile = null,
        baseLanguageId = descriptor.languageId,
        basePsi = psiFile,
      )
      val injectedFile = PsiInjectedFile(
        descriptor = descriptor,
        file = psiFile,
        viewProvider = viewProvider,
        offsetMap = offsetMap,
        ancestry = nextAncestry,
      )
      session = null
      return injectedFile
    } finally {
      session?.close()
    }
  }

  private fun PsiLanguageInjectionHost.containingFileIdentity(): LanguageFileIdentity? {
    var current: PsiElement? = this
    while (current != null) {
      if (current is PsiFile) return current.identity
      current = current.parent
    }
    return null
  }

  private class SessionOwnedLanguageStructureSnapshot(
    private val session: LanguageFrontendSession,
  ) : LanguageStructureSnapshot {
    private val delegate: LanguageStructureSnapshot
      get() = session.requireSnapshot()

    override val identity: LanguageFileIdentity
      get() = delegate.identity

    override val rootId: com.zerostudio.idea.editor.language.api.ElementId
      get() = delegate.rootId

    override val isComplete: Boolean
      get() = delegate.isComplete

    override fun find(
      id: com.zerostudio.idea.editor.language.api.ElementId,
    ): com.zerostudio.idea.editor.language.api.LanguageElement? = delegate.find(id)

    override fun children(
      parentId: com.zerostudio.idea.editor.language.api.ElementId,
      offset: Long,
      limit: Int,
    ): com.zerostudio.idea.editor.language.api.ElementPage =
      delegate.children(parentId, offset, limit)

    override fun close() = session.close()
  }
}
