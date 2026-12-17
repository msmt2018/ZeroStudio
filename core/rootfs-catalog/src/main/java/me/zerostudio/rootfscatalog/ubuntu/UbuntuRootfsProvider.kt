package me.zerostudio.rootfscatalog.ubuntu

import me.zerostudio.rootfscatalog.RootfsCatalogEntry
import me.zerostudio.rootfscatalog.source.RootfsDistribution
import me.zerostudio.rootfscatalog.source.RootfsSource
import me.zerostudio.rootfscatalog.source.RootfsSourceProfile
import java.net.URI

interface UbuntuRootfsProvider {
    val source: RootfsSource
    fun parse(uri: URI, lastModified: String? = null, sizeBytes: Long? = null): RootfsCatalogEntry?
    fun supports(uri: URI): Boolean = source.owns(uri)
}

internal fun ubuntuReleaseLabel(codename: String): String = when (codename) {
    "bionic" -> "18.04 Bionic"
    "focal" -> "20.04 Focal"
    "jammy" -> "22.04 Jammy"
    "noble" -> "24.04 Noble"
    "resolute" -> "26.04 Resolute"
    else -> codename
}

internal fun ubuntuArchitecture(fileName: String): String? =
    listOf("arm64", "armhf", "amd64", "i386", "ppc64el", "s390x", "riscv64")
        .firstOrNull { Regex("(^|[-_.])$it([-.]|$)", RegexOption.IGNORE_CASE).containsMatchIn(fileName) }
