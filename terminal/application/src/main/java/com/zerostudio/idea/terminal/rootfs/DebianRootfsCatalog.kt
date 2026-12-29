package com.zerostudio.idea.terminal.rootfs

/** Pinned Debian Bookworm rootfs artifacts published by Termux proot-distro. */
enum class DebianRootfsArchitecture(
    val androidAbi: String,
    val upstreamArch: String,
) {
    ARM64("arm64-v8a", "aarch64"),
    ARMHF("armeabi-v7a", "arm"),
    AMD64("x86_64", "x86_64");

    companion object {
        fun fromAndroidAbi(abi: String): DebianRootfsArchitecture? =
            entries.firstOrNull { it.androidAbi == abi }

        fun fromSupportedAbis(abis: Array<String>): DebianRootfsArchitecture? =
            abis.firstNotNullOfOrNull { fromAndroidAbi(it) }
    }
}

data class DebianRootfsArtifact(
    val release: String,
    val architecture: DebianRootfsArchitecture,
    val archiveFileName: String,
    val localArchiveFileName: String,
    val downloadUrl: String,
    val sha256: String,
    val rootfsId: String,
) {
    val rootfsRelativePath: String
        get() = "LinuxSystem/$rootfsId"

    val readyMarkerName: String
        get() = ".zerostudio-rootfs-ready"
}

object DebianRootfsCatalog {
    const val DEFAULT_VERSION = "bookworm"
    val supportedVersions: List<String> = listOf(DEFAULT_VERSION)

    private const val RELEASE = "v4.7.0"
    private const val BASE_URL =
        "https://github.com/termux/proot-distro/releases/download/$RELEASE"

    private data class Checksums(val archiveName: String, val sha256: String)

    private val checksums = mapOf(
        DebianRootfsArchitecture.ARM64 to Checksums(
            "debian-bookworm-aarch64-pd-v4.7.0.tar.xz",
            "4baa32280cc70b67e2c650777c1d974349f0cdf23afaabc305ad3bc6182b8df8",
        ),
        DebianRootfsArchitecture.ARMHF to Checksums(
            "debian-bookworm-arm-pd-v4.7.0.tar.xz",
            "0eba2cb93261d6e73c2f3c32ed7ebe9de408ceef584c5e0c0b7e237d294f7a8d",
        ),
        DebianRootfsArchitecture.AMD64 to Checksums(
            "debian-bookworm-x86_64-pd-v4.7.0.tar.xz",
            "164932ab77a0b94a8e355c9b68158a5b76d5abef89ada509488c44ff54655d61",
        ),
    )

    fun resolve(version: String, supportedAndroidAbis: Array<String>): DebianRootfsArtifact? {
        if (version.trim().lowercase() !in supportedVersions) return null
        val architecture = DebianRootfsArchitecture.fromSupportedAbis(supportedAndroidAbis)
            ?: return null
        return createArtifact(architecture)
    }

    fun resolve(version: String, androidAbi: String): DebianRootfsArtifact? {
        if (version.trim().lowercase() !in supportedVersions) return null
        val architecture = DebianRootfsArchitecture.fromAndroidAbi(androidAbi)
            ?: return null
        return createArtifact(architecture)
    }

    private fun createArtifact(architecture: DebianRootfsArchitecture): DebianRootfsArtifact {
        val checksum = requireNotNull(checksums[architecture])
        val localName = "debian-$DEFAULT_VERSION-${architecture.upstreamArch}.tar.xz"
        return DebianRootfsArtifact(
            release = DEFAULT_VERSION,
            architecture = architecture,
            archiveFileName = checksum.archiveName,
            localArchiveFileName = localName,
            downloadUrl = "$BASE_URL/${checksum.archiveName}",
            sha256 = checksum.sha256,
            rootfsId = "debian-$DEFAULT_VERSION-${architecture.upstreamArch}",
        )
    }
}
