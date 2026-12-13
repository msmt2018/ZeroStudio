package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldRegion
import com.zerostudio.idea.editor.api.features.FoldRegionSource
import com.zerostudio.idea.editor.api.features.FoldingProvider
import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldingPipelineTest {
  private val documentId = DocumentId("folding-document")
  private val version = DocumentVersion(4L)

  @Test
  fun registryOrdersProvidersByPriorityAndStableId() {
    val registry = FoldingProviderRegistry()
    val low = registry.register("z-low", provider(), priority = 1)
    val highZ = registry.register("z-high", provider(), priority = 10)
    val highA = registry.register("a-high", provider(), priority = 10)

    val snapshot = registry.snapshot()
    assertEquals(3L, snapshot.generation)
    assertEquals(listOf("a-high", "z-high", "z-low"), snapshot.providers.map { it.id })
    assertEquals(3, snapshot.providers.size)

    highZ.close()
    highZ.close()
    assertEquals(listOf("a-high", "z-low"), registry.snapshot().providers.map { it.id })
    assertEquals(4L, registry.snapshot().generation)
    assertTrue(highZ.isClosed)
    low.close()
    highA.close()
    assertTrue(registry.snapshot().providers.isEmpty())
  }

  @Test
  fun registryEnforcesProviderCapacityBeforeMutation() {
    val registry = FoldingProviderRegistry(maxProviders = 1)
    registry.register("first", provider())
    assertTrue(runCatching {
      registry.register("second", provider())
    }.exceptionOrNull() is IllegalArgumentException)
    assertEquals(1, registry.snapshot().providers.size)
    assertEquals(1L, registry.snapshot().generation)
  }

  @Test
  fun staleRegistrationHandleCannotRemoveAReusedProviderId() {
    val registry = FoldingProviderRegistry()
    val old = registry.register("syntax", provider())
    assertTrue(registry.unregister("syntax"))
    val replacement = registry.register("syntax", provider(), priority = 5)

    old.close()
    assertEquals(1, registry.snapshot().providers.size)
    assertEquals(5, registry.snapshot().providers.single().priority)
    replacement.close()
  }

  @Test(expected = IllegalArgumentException::class)
  fun registryRejectsDuplicateProviderIds() {
    val registry = FoldingProviderRegistry()
    registry.register("syntax", provider())
    registry.register("syntax", provider())
  }

  @Test
  fun normalizerBuildsNearestParentForNestedAndDisjointRegions() {
    val normalized = FoldingRegionNormalizer().normalize(
      listOf(
        region("inner", 20, 30),
        region("outer", 0, 40),
        region("sibling", 50, 70),
      ),
    )

    assertEquals(
      listOf("outer", "inner", "sibling"),
      normalized.map { it.id },
    )
    assertNull(normalized[0].parentId)
    assertEquals("outer", normalized[1].parentId)
    assertNull(normalized[2].parentId)
  }

  @Test
  fun regionTreeSupportsDeepestContainingPathAndHalfOpenEnd() {
    val snapshot = snapshot(
      listOf(
        region("outer", 0, 100),
        region("middle", 10, 90),
        region("inner", 20, 30),
        region("sibling", 40, 50),
      ),
    )
    val tree = FoldingRegionTree.build(snapshot)

    assertEquals(listOf("outer", "middle", "inner"), tree.containingPath(25).map { it.region.id })
    assertEquals("inner", tree.deepestContaining(29)?.region?.id)
    assertEquals("middle", tree.deepestContaining(30)?.region?.id)
    assertEquals("sibling", tree.deepestContaining(40)?.region?.id)
    assertNull(tree.deepestContaining(100))
    assertEquals(listOf("outer", "middle"), tree.ancestors("inner").map { it.region.id })
  }

  @Test
  fun treeConstructionIsSafeForDeeplyNestedRegions() {
    val depth = 2_000
    val regions = (0 until depth).map { index ->
      region("r$index", index.toLong(), (depth * 2L - index).coerceAtLeast(index.toLong() + 1L))
    }
    val tree = FoldingRegionTree.build(snapshot(regions))

    assertEquals(depth, tree.nodes.size)
    assertEquals(depth, tree.containingPath(depth.toLong()).size)
  }

  @Test(expected = IllegalArgumentException::class)
  fun normalizerRejectsCrossingRanges() {
    FoldingRegionNormalizer().normalize(
      listOf(region("left", 0, 20), region("right", 10, 30)),
    )
  }

  @Test
  fun normalizerRejectsUnknownOrNonContainingExplicitParents() {
    val unknownParent = region("child", 10, 20, parentId = "missing")
    assertTrue(runCatching {
      FoldingRegionNormalizer().normalize(listOf(unknownParent))
    }.exceptionOrNull() is IllegalArgumentException)

    val invalidParent = listOf(
      region("parent", 0, 10),
      region("child", 5, 20, parentId = "parent"),
    )
    assertTrue(runCatching {
      FoldingRegionNormalizer().normalize(invalidParent)
    }.exceptionOrNull() is IllegalArgumentException)
  }

  @Test
  fun mergerNamespacesIdsAndResolvesDuplicateRangesByPriority() {
    val merged = FoldingSnapshotMerger().merge(
      documentId,
      version,
      listOf(
        result("syntax", 10, listOf(region("same", 0, 50), region("child", 10, 20))),
        result("lsp", 5, listOf(region("same", 0, 50), region("lsp-child", 30, 40))),
      ),
    )

    assertEquals(3, merged.regions.size)
    assertEquals(listOf("6:syntax:same", "6:syntax:child", "3:lsp:lsp-child"), merged.regions.map { it.id })
    assertEquals("6:syntax:same", merged.regions[1].parentId)
    assertEquals("6:syntax:same", merged.regions[2].parentId)
  }

  @Test
  fun mergerReparentsSurvivingChildrenWhenDuplicateParentComesFromHigherPriorityProvider() {
    val merged = FoldingSnapshotMerger().merge(
      documentId,
      version,
      listOf(
        result("lsp", 20, listOf(region("shared-parent", 0, 100))),
        result(
          "syntax",
          10,
          listOf(
            region("shared-parent", 0, 100),
            region("syntax-child", 20, 40, parentId = "shared-parent"),
          ),
        ),
      ),
    )

    assertEquals(2, merged.regions.size)
    assertEquals("3:lsp:shared-parent", merged.regions[0].id)
    assertEquals("6:syntax:syntax-child", merged.regions[1].id)
    assertEquals("3:lsp:shared-parent", merged.regions[1].parentId)
  }

  @Test(expected = IllegalArgumentException::class)
  fun mergerRejectsCrossingRangesInsteadOfSilentlyDroppingOne() {
    FoldingSnapshotMerger().merge(
      documentId,
      version,
      listOf(
        result("syntax", 10, listOf(region("a", 0, 20))),
        result("lsp", 5, listOf(region("b", 10, 30))),
      ),
    )
  }

  @Test
  fun mergerRejectsMixedDocumentVersionsAndScopes() {
    assertTrue(runCatching {
      FoldingSnapshotMerger().merge(
        documentId,
        version,
        listOf(
          result("syntax", 10, listOf(region("a", 0, 20))),
          FoldingProviderResult(
            "lsp",
            5,
            FoldingSnapshot(
              documentId,
              DocumentVersion(3),
              listOf(region("b", 30, 40)),
            ),
          ),
        ),
      )
    }.exceptionOrNull() is IllegalArgumentException)

    assertTrue(runCatching {
      FoldingSnapshotMerger().merge(
        documentId,
        version,
        listOf(
          result("syntax", 10, listOf(region("a", 0, 20))),
          FoldingProviderResult(
            "lsp",
            5,
            FoldingSnapshot(
              documentId,
              version,
              listOf(region("b", 2, 4)),
              computedRange = range(0, 10),
            ),
          ),
        ),
      )
    }.exceptionOrNull() is IllegalArgumentException)
  }

  private fun provider() = object : FoldingProvider {
    override suspend fun computeFoldRegions(
      documentId: DocumentId,
      version: DocumentVersion,
      range: TextRange?,
    ) = FoldingSnapshot(documentId, version, emptyList(), computedRange = range)
  }

  private fun result(id: String, priority: Int, regions: List<FoldRegion>) =
    FoldingProviderResult(id, priority, snapshot(regions))

  private fun snapshot(regions: List<FoldRegion>) =
    FoldingSnapshot(documentId, version, regions)

  private fun region(
    id: String,
    start: Long,
    end: Long,
    parentId: String? = null,
  ) = FoldRegion(
    id = id,
    range = range(start, end),
    source = FoldRegionSource.SYNTAX_TREE,
    parentId = parentId,
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))
}
