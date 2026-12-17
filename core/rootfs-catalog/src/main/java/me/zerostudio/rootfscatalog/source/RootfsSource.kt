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

    fun owns(uri: URI): Boolean {
        if (!enabled || uri.scheme != "https" ||
            uri.host?.equals(baseUri.host, ignoreCase = true) != true) return false
        val prefix = baseUri.path.trimEnd('/')
        if (uri.path != prefix && !uri.path.startsWith("$prefix/")) return false
        val segments = uri.path.split('/').filter(String::isNotBlank)
        return when (profile) {
            RootfsSourceProfile.BASE_MINIMAL -> "ubuntu-base" in segments
            RootfsSourceProfile.WSL_STANDARD -> "wsl" in segments
            RootfsSourceProfile.LXC_DEFAULT -> "debian" in segments && "default" in segments
            RootfsSourceProfile.LXC_CLOUD -> "debian" in segments && "cloud" in segments
        }
    }
}
