package com.zerostudio.idea.actions.compose.catalog

import java.time.DateTimeException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/** Strict semantic version with SemVer precedence (build metadata does not affect ordering). */
data class SemanticVersion private constructor(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: List<String>,
    val buildMetadata: String?,
) : Comparable<SemanticVersion> {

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
            val leftNumber = left.toLongOrNull()
            val rightNumber = right.toLongOrNull()
            val comparison = when {
                leftNumber != null && rightNumber != null -> leftNumber.compareTo(rightNumber)
                leftNumber != null -> -1
                rightNumber != null -> 1
                else -> left.compareTo(right)
            }
            if (comparison != 0) return comparison
        }
        return compareValues(preRelease.size, other.preRelease.size)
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
            require(preRelease.none(String::isEmpty)) {
                "Semantic version contains an empty pre-release identifier: '$value'"
            }
            require(preRelease.none { identifier ->
                identifier.length > 1 && identifier.all(Char::isDigit) && identifier.startsWith('0')
            }) {
                "Numeric pre-release identifiers cannot contain leading zeroes: '$value'"
            }
            return SemanticVersion(
                major = match.groupValues[1].toIntChecked(value),
                minor = match.groupValues[2].toIntChecked(value),
                patch = match.groupValues[3].toIntChecked(value),
                preRelease = preRelease.toList(),
                buildMetadata = match.groupValues[5].takeIf(String::isNotEmpty),
            )
        }

        private fun String.toIntChecked(original: String): Int =
            toIntOrNull() ?: throw IllegalArgumentException(
                "Semantic version component is outside the supported integer range: '$original'",
            )
    }
}

/** Strict calendar version used by the Compose BOM (yyyy.MM.dd). */
@JvmInline
value class ComposeBomVersion private constructor(val value: String) : Comparable<ComposeBomVersion> {
    private val date: LocalDate
        get() = LocalDate.parse(value, FORMATTER)

    override fun compareTo(other: ComposeBomVersion): Int = date.compareTo(other.date)
    override fun toString(): String = value

    companion object {
        private val FORMATTER = DateTimeFormatter
            .ofPattern("uuuu.MM.dd", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)

        fun parse(value: String): ComposeBomVersion {
            require(Regex("""^\d{4}\.\d{2}\.\d{2}$""").matches(value)) {
                "Invalid Compose BOM version: '$value'; expected yyyy.MM.dd"
            }
            try {
                LocalDate.parse(value, FORMATTER)
            } catch (exception: DateTimeException) {
                throw IllegalArgumentException("Invalid Compose BOM calendar date: '$value'", exception)
            }
            return ComposeBomVersion(value)
        }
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
) {
    companion object {
        fun fromVersionCatalog(
            catalogApi: String,
            composeBom: String,
            material3: String,
            material3Adaptive: String? = null,
        ): MaterialComponentVersion = MaterialComponentVersion(
            catalogApi = SemanticVersion.parse(catalogApi),
            composeBom = ComposeBomVersion.parse(composeBom),
            material3 = SemanticVersion.parse(material3),
            material3Adaptive = material3Adaptive?.let(SemanticVersion::parse),
        )
    }
}
