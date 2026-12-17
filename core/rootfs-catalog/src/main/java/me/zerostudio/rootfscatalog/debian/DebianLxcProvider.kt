package me.zerostudio.rootfscatalog.debian

import me.zerostudio.rootfscatalog.RootfsCatalogEntry
import me.zerostudio.rootfscatalog.source.RootfsSource
import me.zerostudio.rootfscatalog.source.RootfsSourceRegistry
import java.net.URI

class DebianLxcProvider(
    private val profile: String,
    override val source: RootfsSource = RootfsSourceRegistry.defaults().first {
        it.id == if (profile == "cloud") "debian-lxc-cloud" else "debian-lxc-default"
    },
) : DebianRootfsProvider {
    init { require(profile == "default" || profile == "cloud") }

    override fun parse(uri: URI, lastModified: String?, sizeBytes: Long?): RootfsCatalogEntry? {
        if (!source.owns(uri) || uri.path.substringAfterLast('/') != "rootfs.tar.xz") return null
        val parts = uri.path.split('/').filter(String::isNotBlank)
        val index = parts.indexOf("debian")
        if (index < 0) return null
        val codename = parts.getOrNull(index + 1) ?: return null
        val architecture = DebianArchitecture.parse(parts.getOrNull(index + 2).orEmpty()) ?: return null
        val actualProfile = parts.getOrNull(index + 3) ?: return null
        if (actualProfile != profile) return null
        val build = parts.getOrNull(index + 4)
        val release = DebianReleaseCatalog.find(codename)
        return RootfsCatalogEntry(uri.toString(), "rootfs.tar.xz", source.id, "debian", codename,
            release?.displayName ?: codename, profile, architecture.archiveName, build, "tar.xz",
            lastModified, sizeBytes?.toString())
    }
}
