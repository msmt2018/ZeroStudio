package me.zerostudio.rootfscatalog.catalog

import java.net.URI

data class RootfsBuild(
    val id: String,
    val archiveUri: URI,
    val checksumUri: URI?,
    val architecture: RootfsArchitecture,
    val format: String,
    val buildId: String?,
    val sizeBytes: Long? = null,
    val lastModified: String? = null,
    val isStable: Boolean = false,
) {
    init {
        require(id.isNotBlank())
        require(archiveUri.scheme == "https")
        require(format in setOf("tar.gz", "tar.xz"))
        require(archiveUri.path.endsWith(".$format"))
    }
}
