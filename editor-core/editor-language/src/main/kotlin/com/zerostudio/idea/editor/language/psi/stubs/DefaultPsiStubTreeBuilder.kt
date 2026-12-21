package com.zerostudio.idea.editor.language.psi.stubs

import com.zerostudio.idea.editor.language.psi.api.PsiElement
import com.zerostudio.idea.editor.language.psi.api.PsiStub
import com.zerostudio.idea.editor.language.psi.api.PsiStubElementType
import com.zerostudio.idea.editor.language.psi.api.PsiStubElementTypeRegistry
import com.zerostudio.idea.editor.language.psi.api.PsiFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.ArrayDeque

class PsiStubBuildLimitExceeded(
  val limitName: String,
  val limit: Int,
) : IllegalStateException("PSI Stub tree build exceeded $limitName=$limit")

/**
 * Bounded iterative Stub tree builder over the neutral PSI facade.
 *
 * It consumes paged child sequences without materializing sibling collections, keeps only the
 * active traversal path, and never closes the borrowed PSI snapshot. A file-root Stub type is
 * required so every produced record belongs to one valid Stub tree.
 */
class DefaultPsiStubTreeBuilder(
  private val elementTypes: PsiStubElementTypeRegistry,
  private val stubVersion: Int,
  private val pageSize: Int = 256,
  private val maxRecords: Int = 100_000,
  private val maxVisitedElements: Int = 1_000_000,
  private val maxDepth: Int = 4_096,
) : PsiStubTreeFactory {
  private data class Frame(
    val nearestStub: PsiStub?,
    val children: Iterator<PsiElement>,
    val depth: Int,
  )

  init {
    require(stubVersion > 0)
    require(pageSize > 0)
    require(maxRecords > 0)
    require(maxVisitedElements > 0)
    require(maxDepth > 0)
  }

  override suspend fun create(file: PsiFile): PsiStubTree? {
    val coroutineContext = currentCoroutineContext()
    coroutineContext.ensureActive()
    require(file.isValid) { "Cannot build Stub tree for an invalid PSI file" }
    require(file.isComplete) { "Cannot persist a Stub tree from an incomplete PSI snapshot" }
    val identity = file.identity
    require(file.snapshot.identity == identity) {
      "PSI file and structure snapshot identities do not match"
    }
    val rootType = elementTypes.findByKind(identity.languageId, file.kind) ?: return null
    require(rootType.shape == com.zerostudio.idea.editor.language.tree.LanguageElementShape.FILE) {
      "The root Stub element type must declare FILE shape"
    }
    require(rootType.stubVersion == stubVersion) {
      "Root Stub type version does not match the configured tree version"
    }

    val records = ArrayList<com.zerostudio.idea.editor.language.psi.api.PsiStubRecord>()
    val (rootStub, rootRecord) = createRecord(rootType, file, identity, null)
    records += rootRecord
    val stack = ArrayDeque<Frame>()
    stack.addLast(
      Frame(
        nearestStub = rootStub,
        children = file.children(pageSize).iterator(),
        depth = 0,
      ),
    )
    var visited = 1

    while (stack.isNotEmpty()) {
      coroutineContext.ensureActive()
      val frame = stack.peekLast()
      if (!frame.children.hasNext()) {
        stack.removeLast()
        continue
      }

      if (visited >= maxVisitedElements) {
        throw PsiStubBuildLimitExceeded("maxVisitedElements", maxVisitedElements)
      }
      val child = frame.children.next()
      require(file.isValid && child.isValid) {
        "PSI snapshot became invalid during Stub tree construction"
      }
      visited++
      val childDepth = frame.depth + 1
      if (childDepth > maxDepth) throw PsiStubBuildLimitExceeded("maxDepth", maxDepth)

      val childType = elementTypes.findByKind(identity.languageId, child.kind)
      val childStub = if (childType == null) {
        null
      } else {
        require(childType.shape != com.zerostudio.idea.editor.language.tree.LanguageElementShape.FILE) {
          "A nested PSI element cannot use a FILE Stub element type"
        }
        require(childType.stubVersion == stubVersion) {
          "Stub type version mismatch for " + childType.id
        }
        if (records.size >= maxRecords) {
          throw PsiStubBuildLimitExceeded("maxRecords", maxRecords)
        }
        val (stub, record) = createRecord(childType, child, identity, frame.nearestStub)
        records += record
        stub
      }

      stack.addLast(
        Frame(
          nearestStub = childStub ?: frame.nearestStub,
          children = child.children(pageSize).iterator(),
          depth = childDepth,
        ),
      )
    }

    return PsiStubTree(identity, stubVersion, records)
  }

  private fun createRecord(
    type: PsiStubElementType<out PsiStub>,
    element: PsiElement,
    identity: com.zerostudio.idea.editor.language.api.LanguageFileIdentity,
    parent: PsiStub?,
  ): Pair<PsiStub, com.zerostudio.idea.editor.language.psi.api.PsiStubRecord> =
    type.createAndEncode(element, identity, parent)

}
