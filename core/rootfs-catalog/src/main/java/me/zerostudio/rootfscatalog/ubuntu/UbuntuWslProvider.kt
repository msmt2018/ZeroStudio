package me.zerostudio.rootfscatalog.ubuntu

import me.zerostudio.rootfscatalog.RootfsCatalogEntry
import me.zerostudio.rootfscatalog.source.RootfsSource
import java.net.URI

class UbuntuWslProvider(
    override val source: RootfsSource = me.zerostudio.rootfscatalog.source.RootfsSourceRegistry.defaults()
        .first { it.id == "ubuntu-wsl-standard" },
) : UbuntuRootfsProvider {
    override fun parse(uri: URI, lastModified: String?, sizeBytes: Long?): RootfsCatalogEntry? {
        if (!supports(uri) || !uri.path.endsWith(".rootfs.tar.gz")) return null
        val parts = uri.path.split('/').filter(String::isNotBlank)
        val index = parts.indexOf("wsl")
        if (index < 0) return null
        val codename = if (parts.getOrNull(index + 1) == "releases") parts.getOrNull(index + 2)
            else parts.getOrNull(index + 1)
        val name = parts.lastOrNull() ?: return null
        val arch = ubuntuArchitecture(name) ?: return null
        return RootfsCatalogEntry(uri.toString(), name, source.id, "ubuntu", codename.orEmpty(),
            ubuntuReleaseLabel(codename.orEmpty()), "standard", arch, parts.dropLast(1).lastOrNull(),
            "tar.gz", lastModified, sizeBytes?.toString())
    }
}
