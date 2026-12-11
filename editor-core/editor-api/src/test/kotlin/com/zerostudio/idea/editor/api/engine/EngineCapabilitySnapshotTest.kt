package com.zerostudio.idea.editor.api.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineCapabilitySnapshotTest {

  @Test
  fun legacyCapabilitySetsProduceAnExhaustiveSnapshot() {
    val capabilities = EngineCapabilities(
      supported = setOf(EngineFeature.DOCUMENT_TRANSACTIONS),
      experimental = setOf(EngineFeature.MULTI_CURSOR),
      unsupported = setOf(EngineFeature.MINIMAP),
    )

    val snapshot = capabilities.toSnapshot(engineId = "piece-tree-compose")

    assertEquals(EngineFeatureStatus.SUPPORTED, snapshot[EngineFeature.DOCUMENT_TRANSACTIONS].status)
    assertEquals(EngineFeatureStatus.EXPERIMENTAL, snapshot[EngineFeature.MULTI_CURSOR].status)
    assertEquals(EngineFeatureStatus.UNSUPPORTED, snapshot[EngineFeature.MINIMAP].status)
    assertEquals(EngineFeatureStatus.NOT_DECLARED, snapshot[EngineFeature.LSP].status)
    assertEquals(EngineFeature.entries.size, snapshot.availability.size)
    assertEquals(setOf(EngineFeature.MINIMAP), snapshot.unsupportedFeatures())
    assertTrue(EngineFeature.LSP in snapshot.undeclaredFeatures())
  }

  @Test
  fun detailedProviderMetadataMustAgreeWithLegacyDeclaration() {
    val capabilities = EngineCapabilities(
      supported = setOf(EngineFeature.DOCUMENT_TRANSACTIONS),
      experimental = emptySet(),
      unsupported = emptySet(),
    )
    val detail = EngineFeatureAvailability(
      feature = EngineFeature.DOCUMENT_TRANSACTIONS,
      status = EngineFeatureStatus.SUPPORTED,
      providerId = "piece-tree-document",
    )

    val snapshot = capabilities.toSnapshot(
      engineId = "production-editor",
      details = mapOf(EngineFeature.DOCUMENT_TRANSACTIONS to detail),
    )

    assertEquals("production-editor", snapshot.engineId)
    assertEquals("piece-tree-document", snapshot[EngineFeature.DOCUMENT_TRANSACTIONS].providerId)
    assertTrue(snapshot.isProductionReady(EngineFeature.DOCUMENT_TRANSACTIONS))
  }

  @Test
  fun detailedMetadataCannotInventOrContradictCapabilities() {
    val capabilities = EngineCapabilities(
      supported = emptySet(),
      experimental = emptySet(),
      unsupported = setOf(EngineFeature.MINIMAP),
    )

    assertThrows(IllegalArgumentException::class.java) {
      capabilities.toSnapshot(
        details = mapOf(
          EngineFeature.LSP to EngineFeatureAvailability(
            EngineFeature.LSP,
            EngineFeatureStatus.SUPPORTED,
          ),
        ),
      )
    }

    assertThrows(IllegalArgumentException::class.java) {
      capabilities.toSnapshot(
        details = mapOf(
          EngineFeature.MINIMAP to EngineFeatureAvailability(
            EngineFeature.MINIMAP,
            EngineFeatureStatus.EXPERIMENTAL,
          ),
        ),
      )
    }
  }

  @Test
  fun legacyCapabilityDeclarationCopiesAndProtectsAllFeatureSets() {
    val supported = mutableSetOf(EngineFeature.DOCUMENT_TRANSACTIONS)
    val experimental = mutableSetOf(EngineFeature.MULTI_CURSOR)
    val unsupported = mutableSetOf(EngineFeature.MINIMAP)
    val capabilities = EngineCapabilities(supported, experimental, unsupported)

    supported.clear()
    experimental += EngineFeature.LSP
    unsupported.clear()

    assertEquals(setOf(EngineFeature.DOCUMENT_TRANSACTIONS), capabilities.supported)
    assertEquals(setOf(EngineFeature.MULTI_CURSOR), capabilities.experimental)
    assertEquals(setOf(EngineFeature.MINIMAP), capabilities.unsupported)

    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (capabilities.supported as MutableSet<EngineFeature>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (capabilities.experimental as MutableSet<EngineFeature>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (capabilities.unsupported as MutableSet<EngineFeature>).clear()
    }
  }

  @Test
  fun legacyCapabilityCopyRetainsDataClassValueSemantics() {
    val original = EngineCapabilities(
      supported = setOf(EngineFeature.DOCUMENT_TRANSACTIONS),
      experimental = setOf(EngineFeature.MULTI_CURSOR),
    )
    val (supported, experimental, unsupported) = original
    val copy = original.copy(unsupported = setOf(EngineFeature.MINIMAP))

    assertEquals(original.supported, supported)
    assertEquals(original.experimental, experimental)
    assertEquals(emptySet<EngineFeature>(), unsupported)
    assertEquals(original, original.copy())
    assertEquals(original.hashCode(), original.copy().hashCode())
    assertEquals(setOf(EngineFeature.MINIMAP), copy.unsupported)
  }

  @Test
  fun snapshotCopiesAndProtectsItsAvailabilityMap() {
    val source = EngineFeature.entries.associateWith { feature ->
      EngineFeatureAvailability(
        feature,
        EngineFeatureStatus.NOT_DECLARED,
        reason = "Not declared by test engine",
      )
    }.toMutableMap()
    val snapshot = EngineCapabilitySnapshot(null, source)
    source.clear()

    assertEquals(EngineFeature.entries.size, snapshot.availability.size)
    assertNotSame(source, snapshot.availability)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (snapshot.availability as MutableMap<EngineFeature, EngineFeatureAvailability>).clear()
    }
  }

  @Test
  fun experimentalIsAvailableButNotProductionReady() {
    val availability = EngineFeatureAvailability(
      EngineFeature.SEARCH,
      EngineFeatureStatus.EXPERIMENTAL,
      reason = "Large-document incremental search is still being validated",
    )

    assertTrue(availability.isAvailable)
    assertFalse(availability.isProductionReady)
  }

  @Test
  fun unavailableFeatureRequiresAnActionableReason() {
    assertThrows(IllegalArgumentException::class.java) {
      EngineFeatureAvailability(
        EngineFeature.MINIMAP,
        EngineFeatureStatus.UNSUPPORTED,
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      EngineFeatureAvailability(
        EngineFeature.LSP,
        EngineFeatureStatus.NOT_DECLARED,
      )
    }
  }

  @Test
  fun supportedFeatureCannotCarryFailureReason() {
    assertThrows(IllegalArgumentException::class.java) {
      EngineFeatureAvailability(
        EngineFeature.SEARCH,
        EngineFeatureStatus.SUPPORTED,
        reason = "Provider failed",
      )
    }
  }
}
