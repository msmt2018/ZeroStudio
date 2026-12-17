package me.zerostudio.rootfscatalog.source

import java.net.URI

/** Registry of canonical upstreams and explicitly configured mirrors. */
class RootfsSourceRegistry(
    sources: List<RootfsSource> = defaults(),
    mirrors: Map<String, List<RootfsMirror>> = emptyMap(),
) {
    private val sourceById = sources.associateBy(RootfsSource::id)
    private val mirrorsBySource = mirrors.mapValues { (_, values) -> values.sortedBy(RootfsMirror::priority) }

    init {
        require(sourceById.size == sources.size) { "Duplicate Rootfs source id" }
    }

    fun all(): List<RootfsSource> = sourceById.values.sortedBy(RootfsSource::priority)
    fun get(id: String): RootfsSource? = sourceById[id]
    fun find(uri: URI): RootfsSource? = sourceById.values.firstOrNull { it.owns(uri) }
    fun mirrors(sourceId: String): List<RootfsMirror> = mirrorsBySource[sourceId].orEmpty()
    fun candidates(sourceId: String, canonical: URI): List<URI> {
        val source = sourceById[sourceId] ?: return emptyList()
        if (!source.owns(canonical)) return emptyList()
        return buildList {
            mirrors(sourceId).forEach { it.rewrite(canonical, source.baseUri)?.let(::add) }
            add(canonical)
        }.distinct()
    }

    companion object {
        fun defaults(): List<RootfsSource> = listOf(
            RootfsSource("ubuntu-base-minimal", "Ubuntu Base · Minimal", RootfsDistribution.UBUNTU,
                RootfsSourceProfile.BASE_MINIMAL, URI("https://cdimage.ubuntu.com/ubuntu-base/"),
                setOf("arm64", "armhf", "amd64", "i386", "ppc64el", "s390x", "riscv64"),
                setOf("tar.gz"), 10),
            RootfsSource("ubuntu-wsl-standard", "Ubuntu WSL · Standard", RootfsDistribution.UBUNTU,
                RootfsSourceProfile.WSL_STANDARD, URI("https://cloud-images.ubuntu.com/wsl/"),
                setOf("arm64", "amd64"), setOf("tar.gz"), 20),
            RootfsSource("debian-lxc-default", "Debian LXC · Default", RootfsDistribution.DEBIAN,
                RootfsSourceProfile.LXC_DEFAULT, URI("https://images.linuxcontainers.org/images/debian/"),
                setOf("arm64", "armhf", "amd64", "riscv64", "loong64"), setOf("tar.xz"), 30),
            RootfsSource("debian-lxc-cloud", "Debian LXC · Cloud", RootfsDistribution.DEBIAN,
                RootfsSourceProfile.LXC_CLOUD, URI("https://images.linuxcontainers.org/images/debian/"),
                setOf("arm64", "armhf", "amd64", "riscv64", "loong64"), setOf("tar.xz"), 40),
        )
    }
}
