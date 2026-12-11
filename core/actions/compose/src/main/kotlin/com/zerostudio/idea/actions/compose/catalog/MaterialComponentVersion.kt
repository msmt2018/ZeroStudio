package com.zerostudio.idea.actions.compose.catalog

import java.util.Collections

/**
 * Strict semantic version with SemVer precedence. Build metadata is retained for diagnostics but
 * does not affect ordering. Numeric pre-release identifiers are compared without integer parsing,
 * so large identifiers cannot overflow.
 */
class SemanticVersion private constructor(
    val major: Int,
    val minor: Int,
    val patch: Int,
    preRelease: Collection<String>,
    val buildMetadata: String?,
) : Comparable<SemanticVersion> {

    val preRelease: List<String> = Collections.unmodifiableList(preRelease.toList())

    override fun compareTo(other: SemanticVersion): Int {
        compareValues(major, other.major).takeIf { it != 0 }?.let { return it }
        compareValues(minor, other.minor).takeIf { it != 0 }?.let { return it }
        compareValues(patch, other.patch).takeIf { it != 0 }?.let { return it }
        if (preRelease.isEmpty() && other.preRelease.isEmpty()) return 0
        if (preRelease.isEmpty()) return 1
        if (other.preRelease.isEmpty()) return -1

        val commonSize = minOf(preRelease.size, other.preRelease.size)
        for (index in 0 until commonSize) {
            val left = preRelease[index]
            val right = other.preRelease[index]
            val leftNumeric = left.all(Char::isDigit)
            val rightNumeric = right.all(Char::isDigit)
            val comparison = when {
                leftNumeric && rightNumeric -> compareNumericIdentifiers(left, right)
                leftNumeric -> -1
                rightNumeric -> 1
                else -> left.compareTo(right)
            }
            if (comparison != 0) return comparison
        }
        return compareValues(preRelease.size, other.preRelease.size)
    }

    override fun equals(other: Any?): Boolean =
        other is SemanticVersion &&
            major == other.major &&
            minor == other.minor &&
            patch == other.patch &&
            preRelease == other.preRelease &&
            buildMetadata == other.buildMetadata

    override fun hashCode(): Int {
        var result = major
        result = 31 * result + minor
        result = 31 * result + patch
        result = 31 * result + preRelease.hashCode()
        result = 31 * result + (buildMetadata?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String = buildString {
        append(major).append('.').append(minor).append('.').append(patch)
        if (preRelease.isNotEmpty()) append('-').append(preRelease.joinToString("."))
        buildMetadata?.let { append('+').append(it) }
    }

    companion object {
        private val VERSION_PATTERN = Regex(
            """^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-([0-9A-Za-z.-]+))?(?:\+([0-9A-Za-z.-]+))?$""",
        )

        fun parse(value: String): SemanticVersion {
            val match = VERSION_PATTERN.matchEntire(value)
                ?: throw IllegalArgumentException("Invalid semantic version: '$value'")
            val preRelease = match.groupValues[4].takeIf(String::isNotEmpty)?.split('.').orEmpty()
            val buildMetadata = match.groupValues[5].takeIf(String::isNotEmpty)
            require(preRelease.none(String::isEmpty)) {
                "Semantic version contains an empty pre-release identifier: '$value'"
            }
            require(preRelease.none { it.length > 1 && it.all(Char::isDigit) && it.startsWith('0') }) {
                "Numeric pre-release identifiers cannot contain leading zeroes: '$value'"
            }
            require(buildMetadata == null || buildMetadata.split('.').none(String::isEmpty)) {
                "Semantic version contains an empty build metadata identifier: '$value'"
            }
            return SemanticVersion(
                major = match.groupValues[1].toIntChecked(value),
                minor = match.groupValues[2].toIntChecked(value),
                patch = match.groupValues[3].toIntChecked(value),
                preRelease = preRelease,
                buildMetadata = buildMetadata,
            )
        }

        private fun String.toIntChecked(original: String): Int =
            toIntOrNull() ?: throw IllegalArgumentException(
                "Semantic version component is outside the supported integer range: '$original'",
            )

        private fun compareNumericIdentifiers(left: String, right: String): Int {
            val normalizedLeft = left.dropWhile { it == '0' }.ifEmpty { "0" }
            val normalizedRight = right.dropWhile { it == '0' }.ifEmpty { "0" }
            return compareValues(normalizedLeft.length, normalizedRight.length)
                .takeIf { it != 0 }
                ?: normalizedLeft.compareTo(normalizedRight)
        }
    }
}

/** Strict calendar version used by the Compose BOM (yyyy.MM.dd), validated without API-26 java.time. */
@JvmInline
value class ComposeBomVersion private constructor(val value: String) : Comparable<ComposeBomVersion> {
    override fun compareTo(other: ComposeBomVersion): Int = value.compareTo(other.value)
    override fun toString(): String = value

    companion object {
        private val VERSION_PATTERN = Regex("""^(\d{4})\.(\d{2})\.(\d{2})$""")

        fun parse(value: String): ComposeBomVersion {
            val match = VERSION_PATTERN.matchEntire(value)
                ?: throw IllegalArgumentException("Invalid Compose BOM version: '$value'; expected yyyy.MM.dd")
            val year = match.groupValues[1].toInt()
            val month = match.groupValues[2].toInt()
            val day = match.groupValues[3].toInt()
            require(month in 1..12) { "Invalid Compose BOM month in '$value'" }
            val maximumDay = when (month) {
                2 -> if (isLeapYear(year)) 29 else 28
                4, 6, 9, 11 -> 30
                else -> 31
            }
            require(day in 1..maximumDay) { "Invalid Compose BOM day in '$value'" }
            return ComposeBomVersion(value)
        }

        private fun isLeapYear(year: Int): Boolean =
            year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
    }
}

/**
 * Exact dependency/API baseline against which a Material component entry was reviewed.
 * Values are supplied from the consuming build's Version Catalog; this type never resolves or
 * overrides Gradle dependencies.
 */
data class MaterialComponentVersion(
    val catalogApi: SemanticVersion,
    val composeBom: ComposeBomVersion,
    val material3: SemanticVersion,
    val material3Adaptive: SemanticVersion? = null,
    val material3AdaptiveNavigationSuite: SemanticVersion? = null,
) {
    companion object {
        fun fromVersionCatalog(
            catalogApi: String,
            composeBom: String,
            material3: String,
            material3Adaptive: String? = null,
            material3AdaptiveNavigationSuite: String? = null,
        ): MaterialComponentVersion = MaterialComponentVersion(
            catalogApi = SemanticVersion.parse(catalogApi),
            composeBom = ComposeBomVersion.parse(composeBom),
            material3 = SemanticVersion.parse(material3),
            material3Adaptive = material3Adaptive?.let(SemanticVersion::parse),
            material3AdaptiveNavigationSuite =
                material3AdaptiveNavigationSuite?.let(SemanticVersion::parse),
        )
    }
}
