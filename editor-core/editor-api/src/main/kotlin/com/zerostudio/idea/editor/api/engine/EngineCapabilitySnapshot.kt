package com.zerostudio.idea.editor.api.engine

import java.util.Collections
import java.util.EnumMap

/**
 * Runtime state of one editor-engine capability.
 *
 * NOT_DECLARED is deliberately different from UNSUPPORTED: the engine has not made a claim
 * about the feature, so callers must not infer that the feature is impossible or available.
 */
enum class EngineFeatureStatus {
  SUPPORTED,
  EXPERIMENTAL,
  UNSUPPORTED,
  NOT_DECLARED,
}

/**
 * Machine-readable availability information for one EngineFeature.
 *
 * providerId identifies the concrete provider responsible for the capability when one exists.
 * reason explains a limitation, an experimental restriction, or why a capability is unavailable.
 * The model contains no UI or engine implementation types and is safe to expose across modules.
 */
data class EngineFeatureAvailability(
  val feature: EngineFeature,
  val status: EngineFeatureStatus,
  val providerId: String? = null,
  val reason: String? = null,
) {
  init {
    require(providerId == null || providerId.isNotBlank()) {
      "providerId must be null or non-blank"
    }
    require(reason == null || reason.isNotBlank()) {
      "reason must be null or non-blank"
    }
    require(status != EngineFeatureStatus.SUPPORTED || reason == null) {
      "A supported feature must not carry an availability failure reason"
    }
    require(
      status != EngineFeatureStatus.UNSUPPORTED &&
        status != EngineFeatureStatus.NOT_DECLARED || reason != null,
    ) {
      "Unsupported and undeclared features must explain their availability state"
    }
  }

  val isAvailable: Boolean
    get() = status == EngineFeatureStatus.SUPPORTED ||
      status == EngineFeatureStatus.EXPERIMENTAL

  val isProductionReady: Boolean
    get() = status == EngineFeatureStatus.SUPPORTED
}

/**
 * Immutable, exhaustive capability report for one engine instance.
 *
 * Every EngineFeature has exactly one status. This prevents consumers from treating an omitted
 * entry as supported and lets them distinguish a declared limitation from an unreported feature.
 * The input map is defensively copied and cannot be mutated through a cast.
 */
class EngineCapabilitySnapshot(
  val engineId: String?,
  availability: Map<EngineFeature, EngineFeatureAvailability>,
) {
  val availability: Map<EngineFeature, EngineFeatureAvailability>

  init {
    require(engineId == null || engineId.isNotBlank()) {
      "engineId must be null or non-blank"
    }
    require(availability.keys == EngineFeature.entries.toSet()) {
      "Capability snapshot must declare every EngineFeature exactly once"
    }
    availability.forEach { (feature, detail) ->
      require(detail.feature == feature) {
        "Capability map key " + feature + " does not match detail " + detail.feature
      }
    }
    val copy = EnumMap<EngineFeature, EngineFeatureAvailability>(EngineFeature::class.java)
    copy.putAll(availability)
    this.availability = Collections.unmodifiableMap(copy)
  }

  operator fun get(feature: EngineFeature): EngineFeatureAvailability =
    availability.getValue(feature)

  fun supports(feature: EngineFeature): Boolean = get(feature).isAvailable

  fun isProductionReady(feature: EngineFeature): Boolean =
    get(feature).isProductionReady

  fun unsupportedFeatures(): Set<EngineFeature> =
    availability.values.asSequence()
      .filter { it.status == EngineFeatureStatus.UNSUPPORTED }
      .mapTo(LinkedHashSet()) { it.feature }

  fun undeclaredFeatures(): Set<EngineFeature> =
    availability.values.asSequence()
      .filter { it.status == EngineFeatureStatus.NOT_DECLARED }
      .mapTo(LinkedHashSet()) { it.feature }

  companion object {
    /**
     * Creates a complete report from the legacy set-based declaration.
     *
     * details may add provider identity and diagnostic text, but cannot contradict the feature
     * sets. Features omitted from all three sets become NOT_DECLARED.
     */
    fun from(
      capabilities: EngineCapabilities,
      engineId: String? = null,
      details: Map<EngineFeature, EngineFeatureAvailability> = emptyMap(),
    ): EngineCapabilitySnapshot {
      val allDeclared = capabilities.supported + capabilities.experimental +
        capabilities.unsupported
      require(details.keys.all { it in allDeclared }) {
        "Detailed availability cannot declare a feature absent from EngineCapabilities"
      }

      val complete = EnumMap<EngineFeature, EngineFeatureAvailability>(EngineFeature::class.java)
      EngineFeature.entries.forEach { feature ->
        val expectedStatus = when (feature) {
          in capabilities.supported -> EngineFeatureStatus.SUPPORTED
          in capabilities.experimental -> EngineFeatureStatus.EXPERIMENTAL
          in capabilities.unsupported -> EngineFeatureStatus.UNSUPPORTED
          else -> EngineFeatureStatus.NOT_DECLARED
        }
        val detail = details[feature]
        if (detail != null) {
          require(detail.feature == feature) {
            "Capability detail key " + feature + " does not match " + detail.feature
          }
          require(detail.status == expectedStatus) {
            "Detailed status for " + feature + " contradicts EngineCapabilities"
          }
          complete[feature] = detail
        } else {
          complete[feature] = EngineFeatureAvailability(
            feature = feature,
            status = expectedStatus,
            reason = when (expectedStatus) {
              EngineFeatureStatus.UNSUPPORTED -> "Not supported by this engine"
              EngineFeatureStatus.NOT_DECLARED -> "Not declared by this engine"
              EngineFeatureStatus.SUPPORTED,
              EngineFeatureStatus.EXPERIMENTAL -> null
            },
          )
        }
      }
      return EngineCapabilitySnapshot(engineId, complete)
    }
  }

  override fun equals(other: Any?): Boolean =
    other is EngineCapabilitySnapshot &&
      engineId == other.engineId &&
      availability == other.availability

  override fun hashCode(): Int = 31 * (engineId?.hashCode() ?: 0) + availability.hashCode()

  override fun toString(): String =
    "EngineCapabilitySnapshot(engineId=" + engineId + ", availability=" + availability + ")"
}

/** Builds the exhaustive capability report without changing existing engine declarations. */
fun EngineCapabilities.toSnapshot(
  engineId: String? = null,
  details: Map<EngineFeature, EngineFeatureAvailability> = emptyMap(),
): EngineCapabilitySnapshot = EngineCapabilitySnapshot.from(this, engineId, details)
