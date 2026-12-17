package me.rerere.workspace.rootfs.bootstrap

class RootfsBootstrapperRegistry(
    private val bootstrappers: List<RootfsBootstrapper> = listOf(UbuntuBootstrapper(), DebianBootstrapper()),
) {
    fun resolve(osRelease: Map<String, String>): RootfsBootstrapper? =
        bootstrappers.firstOrNull { it.supports(osRelease) }

    fun supportedDistributionIds(): Set<String> = setOf("ubuntu", "debian")
}
