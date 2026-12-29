package com.zerostudio.idea.terminal.runtime.rootfs.catalog

import java.io.File

enum class RootfsVerificationPolicy {
    /** Reject any archive lacking a verified SHA-256 (manifest or pinned catalog digest). */
    REQUIRED,
    /** Explicit caller opt-in only; surfaces VERIFICATION_SKIPPED state in the result. */
    ALLOW_UNVERIFIED_EXPLICIT,
}

enum class RootfsSourceTrust {
    OFFICIAL_PINNED,
    OFFICIAL_MANIFEST,
    CUSTOM_HTTPS,
    LOCAL_FILE,
}

data class ResolvedRootfsSource(
    val item: RuntimeRootfsCatalogItem,
    val trust: RootfsSourceTrust,
    val verificationPolicy: RootfsVerificationPolicy,
) {
    init {
        if (verificationPolicy == RootfsVerificationPolicy.REQUIRED &&
            item.expectedSha256 == null &&
            item.checksumUrl == null
        ) {
            throw IllegalArgumentException(
                "Rootfs source '${item.rootfsId}' requires SHA-256 verification but has no digest or checksum manifest URL",
            )
        }
    }
}

interface RootfsSourceProvider {
    val id: String
    fun list(supportedAndroidAbis: Array<String>): List<ResolvedRootfsSource>
    fun resolveByUrl(
        url: String,
        supportedAndroidAbis: Array<String>,
        verificationPolicy: RootfsVerificationPolicy = RootfsVerificationPolicy.REQUIRED,
    ): ResolvedRootfsSource? = null
}

class BuiltInRootfsSourceProvider : RootfsSourceProvider {
    override val id: String = "builtin-official"

    override fun list(supportedAndroidAbis: Array<String>): List<ResolvedRootfsSource> =
        RuntimeRootfsCatalog.listForAbis(supportedAndroidAbis).map { item ->
            val trust = if (item.expectedSha256 != null) RootfsSourceTrust.OFFICIAL_PINNED
            else RootfsSourceTrust.OFFICIAL_MANIFEST
            val policy = if (item.expectedSha256 != null || item.checksumUrl != null) {
                RootfsVerificationPolicy.REQUIRED
            } else {
                RootfsVerificationPolicy.ALLOW_UNVERIFIED_EXPLICIT
            }
            ResolvedRootfsSource(item = item, trust = trust, verificationPolicy = policy)
        }

    override fun resolveByUrl(
        url: String,
        supportedAndroidAbis: Array<String>,
        verificationPolicy: RootfsVerificationPolicy,
    ): ResolvedRootfsSource? =
        RuntimeRootfsCatalog.resolveDebianLxc(url, supportedAndroidAbis)?.let { item ->
            ResolvedRootfsSource(
                item = item,
                trust = RootfsSourceTrust.OFFICIAL_MANIFEST,
                verificationPolicy = verificationPolicy,
            )
        }
}

class CustomHttpsRootfsSourceProvider : RootfsSourceProvider {
    override val id: String = "custom-https"

    override fun list(supportedAndroidAbis: Array<String>): List<ResolvedRootfsSource> = emptyList()

    override fun resolveByUrl(
        url: String,
        supportedAndroidAbis: Array<String>,
        verificationPolicy: RootfsVerificationPolicy,
    ): ResolvedRootfsSource? =
        RuntimeRootfsCatalog.resolveCustomHttps(url, supportedAndroidAbis)?.let { item ->
            ResolvedRootfsSource(
                item = item,
                trust = RootfsSourceTrust.CUSTOM_HTTPS,
                verificationPolicy = verificationPolicy,
            )
        }
}

class LocalFileRootfsSourceProvider : RootfsSourceProvider {
    override val id: String = "local-file"

    override fun list(supportedAndroidAbis: Array<String>): List<ResolvedRootfsSource> = emptyList()

    fun resolveFile(
        archiveFile: File,
        architecture: RuntimeRootfsArchitecture,
        distribution: String = "custom",
        release: String = "local",
        expectedSha256: String? = null,
        allowUnverified: Boolean = false,
    ): ResolvedRootfsSource {
        val policy = if (expectedSha256 != null || !allowUnverified) {
            RootfsVerificationPolicy.REQUIRED
        } else {
            RootfsVerificationPolicy.ALLOW_UNVERIFIED_EXPLICIT
        }
        val item = RuntimeRootfsCatalog.resolveLocalArchive(
            archiveFile = archiveFile,
            architecture = architecture,
            distribution = distribution,
            release = release,
            expectedSha256 = expectedSha256,
        )
        return ResolvedRootfsSource(
            item = item,
            trust = RootfsSourceTrust.LOCAL_FILE,
            verificationPolicy = policy,
        )
    }
}

class CompositeRootfsCatalog(
    private val providers: List<RootfsSourceProvider> = listOf(
        BuiltInRootfsSourceProvider(),
        CustomHttpsRootfsSourceProvider(),
        LocalFileRootfsSourceProvider(),
    ),
) {
    fun listAvailable(supportedAndroidAbis: Array<String>): List<ResolvedRootfsSource> =
        providers.flatMap { it.list(supportedAndroidAbis) }

    fun resolveUrl(
        url: String,
        supportedAndroidAbis: Array<String>,
        verificationPolicy: RootfsVerificationPolicy = RootfsVerificationPolicy.REQUIRED,
    ): ResolvedRootfsSource? =
        providers.firstNotNullOfOrNull { it.resolveByUrl(url, supportedAndroidAbis, verificationPolicy) }
}