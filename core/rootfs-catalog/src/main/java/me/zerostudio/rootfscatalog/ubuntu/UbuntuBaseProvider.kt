package me.zerostudio.rootfscatalog.ubuntu

import me.zerostudio.rootfscatalog.RootfsCatalogEntry
import me.zerostudio.rootfscatalog.source.RootfsSource
import me.zerostudio.rootfscatalog.source.RootfsSourceRegistry
import java.net.URI

class UbuntuBaseProvider(
    override val source: RootfsSource = RootfsSourceRegistry.defaults()
        .first { it.id == "ubuntu-base-minimal" },
) : UbuntuRootfsProvider {
    override fun parse(uri: URI, lastModified: String?, sizeBytes: Long?): RootfsCatalogEntry? {
        if (!supports(uri) || !(uri.path.endsWith(".tar.gz") || uri.path.endsWith(".tgz"))) return null
        val parts = uri.path.split('/').filter(String::isNotBlank)
        val index = parts.indexOf("ubuntu-base")
        if (index < 0) return null
        val rawRelease = if (parts.getOrNull(index + 1) == "releases") parts.getOrNull(index + 2)
        else parts.getOrNull(index + 1)
        val name = parts.lastOrNull() ?: return null
        val arch = ubuntuArchitecture(name) ?: return null
        val buildStart = if (parts.getOrNull(index + 1) == "releases") index + 3 else index + 2
        val build = parts.drop(buildStart).dropLast(1).joinToString("/").ifBlank { null }
        val codename = canonicalUbuntuCodename(rawRelease ?: return null)
        val format = if (name.endsWith(".tgz")) "tgz" else "tar.gz"
        return RootfsCatalogEntry(
            url = uri.toString(),
            name = name,
            sourceId = source.id,
            distribution = "ubuntu",
            release = codename,
            releaseLabel = ubuntuReleaseLabel(codename),
            profile = "minimal",
            architecture = arch,
            build = build,
            format = format,
            lastModified = lastModified,
            size = sizeBytes?.toString(),
        )
    }
}