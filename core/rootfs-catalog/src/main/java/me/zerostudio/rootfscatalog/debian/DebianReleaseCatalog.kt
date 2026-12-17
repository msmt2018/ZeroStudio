package me.zerostudio.rootfscatalog.debian

data class DebianRelease(
    val codename: String,
    val majorVersion: Int,
    val displayName: String,
    val recommended: Boolean,
)

object DebianReleaseCatalog {
    val releases = listOf(
        DebianRelease("bookworm", 12, "Debian 12 Bookworm", false),
        DebianRelease("trixie", 13, "Debian 13 Trixie", true),
        DebianRelease("forky", 14, "Debian 14 Forky", false),
    )

    fun find(codename: String): DebianRelease? =
        releases.firstOrNull { it.codename.equals(codename, ignoreCase = true) }

    fun latestStable(): DebianRelease = releases.first { it.recommended }
}
