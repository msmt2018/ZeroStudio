package me.zerostudio.rootfscatalog.source

import java.net.URI

enum class RootfsDistribution { UBUNTU, DEBIAN }
enum class RootfsSourceProfile { BASE_MINIMAL, WSL_STANDARD, LXC_DEFAULT, LXC_CLOUD }

data class RootfsSource(
    val id: String,
    val title: String,
    val distribution: RootfsDistribution,
    val profile: RootfsSourceProfile,
    val baseUri: URI,
    val supportedArchitectures: Set<String>,
    val archiveFormats: Set<String>,
    val priority: Int = 100,
    val enabled: Boolean = true,
) {
    init {
        require(id.isNotBlank())
        require(baseUri.scheme == "https") { "Rootfs source must use HTTPS: $baseUri" }
        require(supportedArchitectures.isNotEmpty())
        require(archiveFormats.isNotEmpty())
    }

    fun owns(uri: URI): Boolean =
        uri.scheme == "https" && uri.host.equals(baseUri.host, ignoreCase = true) &&
            (uri.path == baseUri.path.trimEnd('/') || uri.path.startsWith(baseUri.path.trimEnd('/') + "/"))
}
