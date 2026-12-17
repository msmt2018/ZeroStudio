package me.zerostudio.rootfscatalog.catalog

import me.zerostudio.rootfscatalog.RootfsCatalogEntry
import me.zerostudio.rootfscatalog.debian.DebianLxcProvider
import me.zerostudio.rootfscatalog.debian.DebianRootfsProvider
import me.zerostudio.rootfscatalog.ubuntu.UbuntuBaseProvider
import me.zerostudio.rootfscatalog.ubuntu.UbuntuRootfsProvider
import me.zerostudio.rootfscatalog.ubuntu.UbuntuWslProvider
import java.net.URI

/** Routes every archive URL through the distribution-specific provider. */
class RootfsProviderRegistry(
    private val ubuntuProviders: List<UbuntuRootfsProvider> = listOf(UbuntuBaseProvider(), UbuntuWslProvider()),
    private val debianProviders: List<DebianRootfsProvider> = listOf(
        DebianLxcProvider("default"), DebianLxcProvider("cloud"),
    ),
) {
    fun parse(uri: URI, lastModified: String? = null, sizeBytes: Long? = null): RootfsCatalogEntry? {
        // Source indexes are data, not trusted configuration. Reject credentials, non-standard
        // ports and fragments before routing a URL to a distribution provider.
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank()) return null
        if (uri.userInfo != null || (uri.port != -1 && uri.port != 443) || uri.fragment != null) return null
        return ubuntuProviders.firstNotNullOfOrNull { it.parse(uri, lastModified, sizeBytes) }
            ?: debianProviders.firstNotNullOfOrNull { it.parse(uri, lastModified, sizeBytes) }
    }

    fun parse(url: String, lastModified: String? = null, sizeBytes: Long? = null): RootfsCatalogEntry? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        return runCatching { parse(uri, lastModified, sizeBytes) }.getOrNull()
    }
}
