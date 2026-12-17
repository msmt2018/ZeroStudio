package com.zerostudio.idea.terminal.rootfs

/**
 * A single source of truth for Android ABI -> Ubuntu archive architecture.
 *
 * Keep this mapping shared by the downloader, installer, Rootfs state and
 * terminal session environment. Never derive the rootfs ID independently.
 */
enum class RootfsArchitecture(
    val androidAbi: String,
    val ubuntuArchiveAbi: String,
) {
    ARM64("arm64-v8a", "arm64"),
    ARMHF("armeabi-v7a", "armhf"),
    AMD64("x86_64", "amd64");

    companion object {
        fun fromAndroidAbi(abi: String): RootfsArchitecture? =
            entries.firstOrNull { it.androidAbi == abi }

        fun fromSupportedAbis(supportedAbis: Array<String>): RootfsArchitecture? =
            supportedAbis.firstNotNullOfOrNull { abi -> fromAndroidAbi(abi) }
    }
}

/** Immutable, fully resolved Ubuntu Base artifact. */
data class UbuntuRootfsArtifact(
    val release: String,
    val archiveVersion: String,
    val releasePath: String,
    val architecture: RootfsArchitecture,
    val archiveFileName: String,
    val localArchiveFileName: String,
    val downloadUrl: String,
    val checksumUrl: String,
    val rootfsId: String,
) {
    val rootfsRelativePath: String
        get() = "LinuxSystem/$rootfsId"

    val readyMarkerName: String
        get() = ".zerostudio-rootfs-ready"
}

/**
 * Ubuntu Base release catalogue.
 *
 * Release paths and archive names follow the official cdimage Ubuntu Base
 * directory layout. SHA256SUMS is downloaded from the same release directory.
 */
object UbuntuRootfsCatalog {
    private const val BASE_URL = "https://cdimage.ubuntu.com/ubuntu-base/releases"

    private data class Release(
        val id: String,
        val archiveVersion: String,
        val path: String,
        val supportedAbis: Set<RootfsArchitecture>,
    )

    private val allArchitectures = setOf(
        RootfsArchitecture.ARM64,
        RootfsArchitecture.ARMHF,
        RootfsArchitecture.AMD64,
    )

    private val releases = listOf(
        Release("18.04", "18.04.5", "18.04/release", allArchitectures),
        Release("20.04", "20.04.5", "20.04/release", allArchitectures),
        Release("22.04", "22.04.5", "22.04/release", allArchitectures),
        Release("24.04", "24.04.5", "24.04/release", allArchitectures),
        Release("25.10", "25.10", "25.10/release", allArchitectures),
        Release("26.04", "26.04.1", "26.04/release", allArchitectures),
        Release(
            "26.10 snapshot-1",
            "26.10-snapshot1",
            "26.10/release/snapshot-1",
            allArchitectures,
        ),
        Release(
            "26.10 snapshot-2",
            "26.10-snapshot2",
            "26.10/release/snapshot-2",
            allArchitectures,
        ),
    )

    val supportedVersions: List<String> = releases.map(Release::id)

    fun resolve(
        version: String,
        supportedAndroidAbis: Array<String>,
    ): UbuntuRootfsArtifact? {
        val release = releases.firstOrNull { it.id == version.trim() } ?: return null
        val architecture = RootfsArchitecture.fromSupportedAbis(supportedAndroidAbis)
            ?.takeIf { it in release.supportedAbis }
            ?: return null

        return createArtifact(release, architecture)
    }

    fun resolve(
        version: String,
        androidAbi: String,
    ): UbuntuRootfsArtifact? {
        val release = releases.firstOrNull { it.id == version.trim() } ?: return null
        val architecture = RootfsArchitecture.fromAndroidAbi(androidAbi)
            ?.takeIf { it in release.supportedAbis }
            ?: return null

        return createArtifact(release, architecture)
    }

    fun rootfsId(version: String, supportedAndroidAbis: Array<String>): String? =
        resolve(version, supportedAndroidAbis)?.rootfsId

    private fun createArtifact(
        release: Release,
        architecture: RootfsArchitecture,
    ): UbuntuRootfsArtifact {
        val archiveFileName =
            "ubuntu-base-${release.archiveVersion}-base-${architecture.ubuntuArchiveAbi}.tar.gz"
        val localVersion = release.id.trim().lowercase().replace(Regex("\\s+"), "-")
        val localArchiveFileName =
            "ubuntu-$localVersion-${architecture.ubuntuArchiveAbi}.tar.gz"
        val releaseUrl = "$BASE_URL/${release.path}"

        return UbuntuRootfsArtifact(
            release = release.id,
            archiveVersion = release.archiveVersion,
            releasePath = release.path,
            architecture = architecture,
            archiveFileName = archiveFileName,
            localArchiveFileName = localArchiveFileName,
            downloadUrl = "$releaseUrl/$archiveFileName",
            checksumUrl = "$releaseUrl/SHA256SUMS",
            rootfsId = "ubuntu-$localVersion-${architecture.ubuntuArchiveAbi}",
        )
    }
}
