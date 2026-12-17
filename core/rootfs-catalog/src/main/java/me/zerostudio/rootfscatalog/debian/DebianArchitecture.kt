package me.zerostudio.rootfscatalog.debian

import me.zerostudio.rootfscatalog.catalog.RootfsArchitecture

object DebianArchitecture {
    val supportedByLxc = setOf(
        RootfsArchitecture.ARM64, RootfsArchitecture.ARMHF, RootfsArchitecture.AMD64,
        RootfsArchitecture.RISCV64, RootfsArchitecture.LOONG64,
    )

    fun parse(value: String): RootfsArchitecture? =
        RootfsArchitecture.fromArchive(value)?.takeIf { it in supportedByLxc }

    fun isRunnableOnAndroid(architecture: RootfsArchitecture, supportedAbis: Array<String>): Boolean =
        supportedAbis.any { it in architecture.androidAbis }
}
