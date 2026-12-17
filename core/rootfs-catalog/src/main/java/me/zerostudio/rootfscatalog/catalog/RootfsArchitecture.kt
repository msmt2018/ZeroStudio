package me.zerostudio.rootfscatalog.catalog

enum class RootfsArchitecture(val archiveName: String, val androidAbis: Set<String>, val elfMachine: Int) {
    ARM64("arm64", setOf("arm64-v8a"), 183),
    ARMHF("armhf", setOf("armeabi-v7a", "armeabi"), 40),
    AMD64("amd64", setOf("x86_64"), 62),
    I386("i386", setOf("x86"), 3),
    RISCV64("riscv64", emptySet(), 243),
    LOONG64("loong64", emptySet(), 258),
    PPC64EL("ppc64el", emptySet(), 21),
    POWERPC("powerpc", emptySet(), 20),
    S390X("s390x", emptySet(), 22);

    companion object {
        fun fromArchive(value: String): RootfsArchitecture? =
            entries.firstOrNull { it.archiveName.equals(value, true) }

        fun fromAndroidAbi(abi: String): RootfsArchitecture? =
            entries.firstOrNull { abi in it.androidAbis }

        fun firstCompatible(supportedAbis: Array<String>): RootfsArchitecture? =
            supportedAbis.firstNotNullOfOrNull(::fromAndroidAbi)
    }
}
