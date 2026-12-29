package me.zerostudio.rootfscatalog.ubuntu

import me.zerostudio.rootfscatalog.RootfsCatalogEntry
import me.zerostudio.rootfscatalog.source.RootfsSource
import me.zerostudio.rootfscatalog.source.RootfsSourceRegistry
import java.net.URI

class UbuntuWslProvider(
    override val source: RootfsSource = RootfsSourceRegistry.defaults()
        .first { it.id == "ubuntu-wsl-standard" },
) : UbuntuRootfsProvider {
    override fun parse(uri: URI, lastModified: String?, sizeBytes: Long?): RootfsCatalogEntry? {
        val path = uri.path
        val isWslExt = path.endsWith(".wsl", ignoreCase = true)
        val isRootfsTarGz = path.endsWith(".rootfs.tar.gz", ignoreCase = true)
        if (!supports(uri) || (!isWslExt && !isRootfsTarGz)) return null
        val parts = path.split('/').filter(String::isNotBlank)
        val index = parts.indexOf("wsl")
        if (index < 0) return null
        val rawCodename = if (parts.getOrNull(index + 1) == "releases") parts.getOrNull(index + 2)
        else parts.getOrNull(index + 1)
        val name = parts.lastOrNull() ?: return null
        val arch = ubuntuArchitecture(name) ?: return null
        val codename = canonicalUbuntuCodename(rawCodename ?: return null)
        val format = if (isWslExt) "wsl" else "tar.gz"
        return RootfsCatalogEntry(
            url = uri.toString(),
            name = name,
            sourceId = source.id,
            distribution = "ubuntu",
            release = codename,
            releaseLabel = ubuntuReleaseLabel(codename),
            profile = "standard",
            architecture = arch,
            build = parts.dropLast(1).lastOrNull(),
            format = format,
            lastModified = lastModified,
            size = sizeBytes?.toString(),
        )
    }
}