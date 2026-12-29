package me.zerostudio.rootfscatalog.ubuntu

import me.zerostudio.rootfscatalog.RootfsCatalogEntry
import me.zerostudio.rootfscatalog.source.RootfsSource
import java.net.URI

interface UbuntuRootfsProvider {
    val source: RootfsSource
    fun parse(uri: URI, lastModified: String? = null, sizeBytes: Long? = null): RootfsCatalogEntry?
    fun supports(uri: URI): Boolean = source.owns(uri)
}

internal fun canonicalUbuntuCodename(raw: String): String {
    val value = raw.trim().lowercase()
    return when {
        value.startsWith("14.04") -> "trusty"
        value.startsWith("16.04") -> "xenial"
        value.startsWith("18.04") -> "bionic"
        value.startsWith("20.04") -> "focal"
        value.startsWith("22.04") -> "jammy"
        value.startsWith("22.10") -> "kinetic"
        value.startsWith("23.04") -> "lunar"
        value.startsWith("23.10") -> "mantic"
        value.startsWith("24.04") -> "noble"
        value.startsWith("25.10") -> "questing"
        value.startsWith("26.04") -> "resolute"
        value.startsWith("26.10") -> "stonking"
        value.startsWith("27.04") -> "tenacious"
        else -> value
    }
}

internal fun ubuntuReleaseLabel(codename: String): String = when (canonicalUbuntuCodename(codename)) {
    "trusty" -> "14.04 Trusty"
    "xenial" -> "16.04 Xenial"
    "bionic" -> "18.04 Bionic"
    "focal" -> "20.04 Focal"
    "jammy" -> "22.04 Jammy"
    "kinetic" -> "22.10 Kinetic"
    "lunar" -> "23.04 Lunar"
    "mantic" -> "23.10 Mantic"
    "noble" -> "24.04 Noble"
    "questing" -> "25.10 Questing"
    "resolute" -> "26.04 Resolute"
    "stonking" -> "26.10 Stonking"
    "tenacious" -> "27.04 Tenacious"
    else -> codename
}

internal fun ubuntuArchitecture(fileName: String): String? =
    listOf("arm64", "armhf", "amd64", "i386", "ppc64el", "powerpc", "s390x", "riscv64")
        .firstOrNull { Regex("(^|[-_.])$it([-.]|$)", RegexOption.IGNORE_CASE).containsMatchIn(fileName) }