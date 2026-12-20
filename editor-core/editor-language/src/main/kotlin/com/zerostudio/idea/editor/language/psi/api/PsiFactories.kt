package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.LanguageFile
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot

/**
 * Backend boundary for constructing language structures.
 *
 * Concrete adapters route this to a registered language frontend. This interface deliberately
 * does not expose compiler PSI, AST nodes, parser instances, or frontend-specific object types.
 */
fun interface PsiStructureFactory {
  suspend fun parse(file: LanguageFile): LanguageStructureSnapshot
}

data class PsiCreateFileRequest(
  val file: LanguageFile,
  val expectedLanguageId: String = file.language.id.value,
) {
  init {
    require(expectedLanguageId.isNotBlank())
    require(expectedLanguageId == file.language.id.value) {
      "Requested language does not match the supplied language file"
    }
  }
}

interface PsiFileFactory {
  suspend fun createFile(request: PsiCreateFileRequest): PsiFile
}

/** Language-neutral operations over source-backed PSI facades. */
interface PsiElementFactory {
  suspend fun createFile(file: LanguageFile): PsiFile

  suspend fun createFile(
    file: LanguageFile,
    expectedLanguageId: String,
  ): PsiFile

  fun createSyntheticElement(
    id: String,
    kind: String,
    range: TextRange,
    name: String? = null,
  ): PsiElement
}

/**
 * Parser facade for fragment parsing and syntax-level convenience operations.
 * Fragment parsing returns a file facade so ownership and snapshot lifetime remain explicit.
 */
interface PsiParserFacade {
  suspend fun parseFragment(
    file: LanguageFile,
    requestedRange: TextRange? = null,
  ): PsiFile

  fun isWhitespace(text: CharSequence): Boolean

  fun isComment(element: PsiElement): Boolean = element is PsiComment

  fun isError(element: PsiElement): Boolean = element is PsiErrorElement
}

/** Default file factory that delegates all parsing to a neutral structure factory. */
class DefaultPsiFileFactory(
  private val structureFactory: PsiStructureFactory,
) : PsiFileFactory {
  override suspend fun createFile(request: PsiCreateFileRequest): PsiFile {
    val snapshot = structureFactory.parse(request.file)
    try {
      require(snapshot.identity.documentId == request.file.snapshot.documentId) {
        "Parsed snapshot document identity does not match input"
      }
      require(snapshot.identity.documentVersion == request.file.snapshot.version) {
        "Parsed snapshot document version does not match input"
      }
      require(snapshot.identity.languageId == request.expectedLanguageId) {
        "Parsed snapshot language does not match request"
      }
      return snapshot.asPsiFile()
    } catch (error: Throwable) {
      try {
        snapshot.close()
      } catch (closeError: Throwable) {
        if (error !== closeError) error.addSuppressed(closeError)
      }
      throw error
    }
  }
}

/** Default element factory with an injectable file parser. */
class DefaultPsiElementFactory(
  private val fileFactory: PsiFileFactory,
) : PsiElementFactory {
  override suspend fun createFile(file: LanguageFile): PsiFile =
    fileFactory.createFile(PsiCreateFileRequest(file))

  override suspend fun createFile(
    file: LanguageFile,
    expectedLanguageId: String,
  ): PsiFile = fileFactory.createFile(PsiCreateFileRequest(file, expectedLanguageId))

  override fun createSyntheticElement(
    id: String,
    kind: String,
    range: TextRange,
    name: String?,
  ): PsiElement = SyntheticPsiElement(id, kind, range, name)
}

/** Parser facade that preserves requested byte-range bounds in the delegated parse operation. */
fun interface PsiFragmentStructureFactory {
  suspend fun parse(file: LanguageFile, requestedRange: TextRange?): LanguageStructureSnapshot
}

class DefaultPsiParserFacade(
  private val fragmentFactory: PsiFragmentStructureFactory,
) : PsiParserFacade {
  override suspend fun parseFragment(
    file: LanguageFile,
    requestedRange: TextRange?,
  ): PsiFile {
    requestedRange?.let {
      require(it.start.byteOffset >= 0L)
      require(it.end.byteOffset <= file.snapshot.byteLength)
    }
    val snapshot = fragmentFactory.parse(file, requestedRange)
    try {
      require(snapshot.identity.documentId == file.snapshot.documentId) {
        "Fragment snapshot document identity does not match input"
      }
      require(snapshot.identity.documentVersion == file.snapshot.version) {
        "Fragment snapshot document version does not match input"
      }
      require(snapshot.identity.languageId == file.language.id.value) {
        "Fragment snapshot language does not match input"
      }
      return snapshot.asPsiFile()
    } catch (error: Throwable) {
      try {
        snapshot.close()
      } catch (closeError: Throwable) {
        if (error !== closeError) error.addSuppressed(closeError)
      }
      throw error
    }
  }

  override fun isWhitespace(text: CharSequence): Boolean =
    text.all { it == ' ' || it == '\t' || it == '\n' || it == '\r' || it == '\u000C' }
}

private class SyntheticPsiElement(
  override val id: com.zerostudio.idea.editor.language.api.ElementId,
  override val kind: String,
  override val range: TextRange,
  override val name: String?,
) : PsiElement {
  constructor(id: String, kind: String, range: TextRange, name: String?) : this(
    com.zerostudio.idea.editor.language.api.ElementId(id),
    kind,
    range,
    name,
  )

  override val parent: PsiElement? = null
  override val isValid: Boolean = true
  override fun children(pageSize: Int): Sequence<PsiElement> {
    require(pageSize > 0)
    return emptySequence()
  }
  override fun findElementAt(byteOffset: Long): PsiElement? =
    if (byteOffset >= range.start.byteOffset && byteOffset < range.end.byteOffset) this else null
  override fun accept(visitor: PsiElementVisitor) = visitor.visitElement(this)
  override fun text(textProvider: PsiTextProvider): CharSequence = textProvider.read(range)
}
