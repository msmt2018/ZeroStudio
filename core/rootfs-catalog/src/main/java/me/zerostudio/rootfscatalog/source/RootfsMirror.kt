package me.zerostudio.rootfscatalog.source

import java.net.URI

data class RootfsMirror(
    val id: String,
    val title: String,
    val baseUri: URI,
    val priority: Int = 100,
    val enabled: Boolean = true,
) {
    init {
        require(id.isNotBlank())
        require(baseUri.scheme == "https") { "Mirror must use HTTPS" }
    }

    fun rewrite(original: URI, origin: URI): URI? {
        if (!enabled || !original.host.equals(origin.host, ignoreCase = true)) return null
        val prefix = origin.path.trimEnd('/')
        if (original.path != prefix && !original.path.startsWith("$prefix/")) return null
        val suffix = original.path.removePrefix(prefix)
        return URI(
            baseUri.scheme, null, baseUri.host, baseUri.port,
            baseUri.path.trimEnd('/') + suffix,
            original.query, original.fragment,
        )
    }
}
