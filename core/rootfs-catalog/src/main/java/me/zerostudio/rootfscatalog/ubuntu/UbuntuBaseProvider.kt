package me.zerostudio.rootfscatalog.ubuntu

import me.zerostudio.rootfscatalog.RootfsCatalogEntry
import me.zerostudio.rootfscatalog.source.RootfsDistribution
import me.zerostudio.rootfscatalog.source.RootfsSource
import me.zerostudio.rootfscatalog.source.RootfsSourceProfile
import java.net.URI

class UbuntuBaseProvider(
    override val source: RootfsSource = me.zerostudio.rootfscatalog.source.RootfsSourceRegistry.defaults()
        .first { it.id == "ubuntu-base-minimal" },
) : UbuntuRootfsProvider {
    override fun parse(uri: URI, lastModified: String?, sizeBytes: Long?): RootfsCatalogEntry? {
        if (!supports(uri) || !uri.path.endsWith(".tar.gz")) return null
        val parts = uri.path.split('/').filter(String::isNotBlank)
        val index = parts.indexOf("ubuntu-base")
        if (index < 0) return null
        val release = if (parts.getOrNull(index + 1) == "releases") parts.getOrNull(index + 2)
            else parts.getOrNull(index + 1)
        val name = parts.lastOrNull() ?: return null
        val arch = ubuntuArchitecture(name) ?: return null
        val buildStart = if (parts.getOrNull(index + 1) == "releases") index + 3 else index + 2
        val build = parts.drop(buildStart).dropLast(1).joinToString("/").ifBlank { null }
        val codename = release ?: return null
        return RootfsCatalogEntry(uri.toString(), name, source.id, "ubuntu", codename,
            ubuntuReleaseLabel(codename), "minimal", arch, build, "tar.gz", lastModified, sizeBytes?.toString())
    }
}
