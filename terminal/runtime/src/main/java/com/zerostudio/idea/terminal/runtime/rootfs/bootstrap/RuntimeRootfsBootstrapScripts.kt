package com.zerostudio.idea.terminal.runtime.rootfs.bootstrap

import java.io.File

data class RootfsBootstrapResult(val exitCode: Int, val output: String) {
    val successful get() = exitCode == 0
}

interface RuntimeRootfsBootstrapper {
    fun supports(osRelease: Map<String, String>): Boolean
    fun bootstrapScript(): String
    fun run(rootfs: File, runner: (rootfs: File, script: String) -> RootfsBootstrapResult): RootfsBootstrapResult {
        require(rootfs.isDirectory) { "Rootfs directory does not exist" }
        val osReleaseFile = File(rootfs, "etc/os-release")
        require(osReleaseFile.isFile) { "Rootfs /etc/os-release is missing" }
        val values = osReleaseFile.readLines().mapNotNull { line ->
            val index = line.indexOf('=')
            if (index <= 0) null else line.substring(0, index) to line.substring(index + 1).trim().trim('"')
        }.toMap()
        require(supports(values)) { "Bootstrapper does not support ${values["ID"]}" }
        return runner(rootfs, bootstrapScript())
    }
}


class UbuntuBootstrapper : RuntimeRootfsBootstrapper {
    override fun supports(osRelease: Map<String, String>): Boolean =
        osRelease["ID"]?.equals("ubuntu", ignoreCase = true) == true

    override fun bootstrapScript(): String = """
        #!/bin/sh
        set -eu
        export DEBIAN_FRONTEND=noninteractive
        export NEEDRESTART_MODE=a
        . /etc/os-release
        [ "${'$'}{ID:-}" = ubuntu ] || { echo "Not Ubuntu" >&2; exit 10; }
        ARCH=${'$'}(dpkg --print-architecture)
        CODENAME=${'$'}{VERSION_CODENAME:-}
        [ -n "${'$'}CODENAME" ] || { echo "Missing Ubuntu codename" >&2; exit 12; }
        case "${'$'}ARCH" in
          arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
          amd64|i386) MIRROR=https://archive.ubuntu.com/ubuntu ;;
          *) echo "Unsupported Ubuntu architecture: ${'$'}ARCH" >&2; exit 11 ;;
        esac
        mkdir -p /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp
        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
          printf 'deb %s %s main restricted universe multiverse\n' "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
          printf 'deb %s %s-updates main restricted universe multiverse\n' "${'$'}MIRROR" "${'$'}CODENAME" >> /etc/apt/sources.list
          printf 'deb %s %s-security main restricted universe multiverse\n' "${'$'}MIRROR" "${'$'}CODENAME" >> /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ubuntu-keyring ca-certificates locales tzdata bash coreutils findutils tar gzip xz-utils curl wget git python3 python3-venv build-essential pkg-config cmake ninja-build clang lld libc6 libc-bin libstdc++6 zlib1g busybox zsh
        if [ -x /bin/busybox ] && [ ! -e /bin/ash ]; then ln -s /bin/busybox /bin/ash; fi
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh && test -d /usr/lib
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    """.trimIndent()
}


class DebianBootstrapper : RuntimeRootfsBootstrapper {
    override fun supports(osRelease: Map<String, String>): Boolean =
        osRelease["ID"]?.equals("debian", ignoreCase = true) == true

    override fun bootstrapScript(): String = """
        #!/bin/sh
        set -eu
        export DEBIAN_FRONTEND=noninteractive
        export NEEDRESTART_MODE=a
        . /etc/os-release
        [ "${'$'}{ID:-}" = debian ] || { echo "Not Debian" >&2; exit 20; }
        ARCH=${'$'}(dpkg --print-architecture)
        CODENAME=${'$'}{VERSION_CODENAME:-}
        [ -n "${'$'}CODENAME" ] || { echo "Missing Debian codename" >&2; exit 22; }
        case "${'$'}ARCH" in arm64|armhf|amd64) ;; *) echo "Unsupported Debian Android architecture: ${'$'}ARCH" >&2; exit 21 ;; esac
        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp
        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
          cat > /etc/apt/sources.list.d/zerostudio.sources <<EOF
        Types: deb
        URIs: https://deb.debian.org/debian
        Suites: ${'$'}CODENAME ${'$'}CODENAME-updates
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

        Types: deb
        URIs: https://security.debian.org/debian-security
        Suites: ${'$'}CODENAME-security
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
        EOF
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends debian-archive-keyring ca-certificates locales tzdata bash coreutils findutils tar gzip xz-utils curl wget git python3 python3-venv build-essential pkg-config cmake ninja-build clang lld libc6 libc-bin libstdc++6 zlib1g busybox zsh
        ldconfig
        case "${'$'}ARCH" in
          arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
          armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
          amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh && test -d /usr/lib
        echo "Debian bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    """.trimIndent()
}


class RuntimeRootfsBootstrapperRegistry(
    private val bootstrappers: List<RuntimeRootfsBootstrapper> = listOf(UbuntuBootstrapper(), DebianBootstrapper()),
) {
    fun resolve(osRelease: Map<String, String>): RuntimeRootfsBootstrapper? =
        bootstrappers.firstOrNull { it.supports(osRelease) }

    fun supportedDistributionIds(): Set<String> = setOf("ubuntu", "debian")
}
