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
            if (index <= 0) null
            else line.substring(0, index).trim() to line.substring(index + 1).trim().trim('"', '\'')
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
        mkdir -p /root /run /var/run /var/lock /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp
        umask 022
        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
          printf 'deb %s %s main restricted universe multiverse\n' "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
          printf 'deb %s %s-updates main restricted universe multiverse\n' "${'$'}MIRROR" "${'$'}CODENAME" >> /etc/apt/sources.list
          printf 'deb %s %s-security main restricted universe multiverse\n' "${'$'}MIRROR" "${'$'}CODENAME" >> /etc/apt/sources.list
        fi
        if ! dpkg --configure -a; then
          echo "dpkg configuration is incomplete; attempting dependency repair" >&2
          apt-get -f install -y
          dpkg --configure -a
        fi
        echo "[ZeroStudio] Ubuntu bootstrap: suite=${'$'}CODENAME architecture=${'$'}ARCH mirror=${'$'}MIRROR"
        if ! apt-get update -o Acquire::Retries=3; then
          echo "APT metadata refresh failed for Ubuntu suite ${'$'}CODENAME (${'$'}ARCH). Existing APT sources were preserved; refusing to rewrite an active or development release to old-releases." >&2
          exit 31
        fi
        apt-get -f install -y
        apt-get install -y --no-install-recommends ubuntu-keyring apt-utils ca-certificates locales tzdata dialog bash bash-completion sudo passwd coreutils findutils grep sed gawk tar gzip xz-utils bzip2 patch unzip zip file tree less nano vim-tiny curl wget rsync procps psmisc iproute2 iputils-ping dnsutils net-tools python3 libc6 libc-bin libstdc++6 zlib1g
        if [ -x /bin/busybox ] && [ ! -e /bin/ash ]; then ln -s /bin/busybox /bin/ash; fi
        if [ -f /etc/locale.gen ]; then
          sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
          locale-gen en_US.UTF-8 || true
        fi
        mkdir -p /etc/default
        printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
        printf '%s\n' 'ZeroStudio' > /etc/hostname
        ldconfig
        ldconfig -p >/dev/null
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        case "${'$'}ARCH" in
          arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
          armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
          amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
          i386) test -e /lib/ld-linux.so.2 || test -e /lib/i386-linux-gnu/ld-linux.so.2 ;;
        esac
        command -v bash >/dev/null
        command -v python3 >/dev/null
        command -v curl >/dev/null
        apt-get clean
        test -x /bin/sh && test -d /usr/lib
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
        touch /.zerostudio-runtime-bootstrap-ready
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
        case "${'$'}ARCH" in arm64|armhf|amd64|i386) ;; *) echo "Unsupported Debian Android architecture: ${'$'}ARCH" >&2; exit 21 ;; esac
        mkdir -p /root /run /var/run /var/lock /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp
        umask 022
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
        if ! dpkg --configure -a; then
          echo "dpkg configuration is incomplete; attempting dependency repair" >&2
          apt-get -f install -y
          dpkg --configure -a
        fi
        echo "[ZeroStudio] Debian bootstrap: suite=${'$'}CODENAME architecture=${'$'}ARCH"
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends debian-archive-keyring apt-utils ca-certificates locales tzdata dialog bash bash-completion sudo passwd coreutils findutils grep sed gawk tar gzip xz-utils bzip2 patch unzip zip file tree less nano vim-tiny curl wget rsync procps psmisc iproute2 iputils-ping dnsutils net-tools python3 libc6 libc-bin libstdc++6 zlib1g
        if [ -f /etc/locale.gen ]; then
          sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
          locale-gen en_US.UTF-8 || true
        fi
        mkdir -p /etc/default
        printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
        printf '%s\n' 'ZeroStudio' > /etc/hostname
        ldconfig
        ldconfig -p >/dev/null
        case "${'$'}ARCH" in
          arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
          armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
          amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
          i386) test -e /lib/ld-linux.so.2 || test -e /lib/i386-linux-gnu/ld-linux.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        command -v bash >/dev/null
        command -v python3 >/dev/null
        command -v curl >/dev/null
        apt-get clean
        test -x /bin/sh && test -d /usr/lib
        echo "Debian bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
        touch /.zerostudio-runtime-bootstrap-ready
    """.trimIndent()
}

class AlpineBootstrapper : RuntimeRootfsBootstrapper {
    override fun supports(osRelease: Map<String, String>): Boolean =
        osRelease["ID"]?.equals("alpine", ignoreCase = true) == true

    override fun bootstrapScript(): String = """
        #!/bin/sh
        set -eu
        . /etc/os-release
        [ "${'$'}{ID:-}" = alpine ] || { echo "Not Alpine" >&2; exit 30; }
        mkdir -p /root /run /var/run /var/lock /tmp /var/tmp /etc/profile.d
        chmod 1777 /tmp /var/tmp
        if [ -L /etc/resolv.conf ]; then rm -f /etc/resolv.conf; fi
        if [ ! -s /etc/resolv.conf ]; then
          printf 'nameserver 1.1.1.1\nnameserver 8.8.8.8\n' > /etc/resolv.conf
        fi
        missing=""
        for pkg in bash gcompat ca-certificates; do
          apk info -e "${'$'}pkg" >/dev/null 2>&1 || missing="${'$'}missing ${'$'}pkg"
        done
        if [ -n "${'$'}missing" ]; then
          apk update
          apk add --no-cache ${'$'}missing
        fi
        test -x /bin/sh || test -x /usr/bin/sh
        echo "Alpine bootstrap complete"
        touch /.zerostudio-runtime-bootstrap-ready
    """.trimIndent()
}

class ArchBootstrapper : RuntimeRootfsBootstrapper {
    override fun supports(osRelease: Map<String, String>): Boolean {
        val id = osRelease["ID"]?.lowercase().orEmpty()
        val idLike = osRelease["ID_LIKE"]?.lowercase().orEmpty()
        return id == "arch" || id == "archarm" || idLike.split(Regex("\\s+")).contains("arch")
    }

    override fun bootstrapScript(): String = """
        #!/bin/sh
        set -eu
        . /etc/os-release
        case "${'$'}{ID:-}" in
          arch|archarm) ;;
          *)
            case " ${'$'}{ID_LIKE:-} " in
              *" arch "*) ;;
              *) echo "Not Arch Linux" >&2; exit 40 ;;
            esac
            ;;
        esac
        mkdir -p /root /run /var/run /var/lock /tmp /var/tmp /etc/profile.d
        chmod 1777 /tmp /var/tmp
        if [ -f /etc/pacman.conf ]; then
          sed -i 's/^#DisableSandbox/DisableSandbox/' /etc/pacman.conf || true
        fi
        if [ ! -f /etc/pacman.d/gnupg/trustdb.gpg ]; then
          pacman-key --init
          case "${'$'}(uname -m)" in
            aarch64|armv7l|armv6l) pacman-key --populate archlinuxarm ;;
            *) pacman-key --populate archlinux ;;
          esac
        fi
        test -x /bin/sh || test -x /usr/bin/sh
        echo "Arch bootstrap complete"
        touch /.zerostudio-runtime-bootstrap-ready
    """.trimIndent()
}

/**
 * Fallback bootstrapper for arbitrary custom/local POSIX Rootfs tarballs.
 * Does not assume apt, apk or pacman; verifies a usable guest shell and prepares
 * standard runtime directories so any distribution can boot out of the box.
 */
class GenericPosixBootstrapper : RuntimeRootfsBootstrapper {
    override fun supports(osRelease: Map<String, String>): Boolean = true

    override fun bootstrapScript(): String = """
        #!/bin/sh
        set -eu
        mkdir -p /root /run /var/run /var/lock /tmp /var/tmp /etc/profile.d
        chmod 1777 /tmp /var/tmp
        if [ -L /etc/resolv.conf ]; then rm -f /etc/resolv.conf; fi
        if [ ! -s /etc/resolv.conf ]; then
          printf 'nameserver 1.1.1.1\nnameserver 8.8.8.8\n' > /etc/resolv.conf
        fi
        test -x /bin/sh || test -x /usr/bin/sh
        echo "Generic POSIX Rootfs bootstrap complete"
        touch /.zerostudio-runtime-bootstrap-ready
    """.trimIndent()
}

class RuntimeRootfsBootstrapperRegistry(
    private val bootstrappers: List<RuntimeRootfsBootstrapper> = listOf(
        UbuntuBootstrapper(),
        DebianBootstrapper(),
        AlpineBootstrapper(),
        ArchBootstrapper(),
    ),
    private val allowGenericFallback: Boolean = false,
) {
    fun resolve(osRelease: Map<String, String>): RuntimeRootfsBootstrapper? =
        bootstrappers.firstOrNull { it.supports(osRelease) }
            ?: if (allowGenericFallback) GenericPosixBootstrapper() else null

    fun supportedDistributionIds(): Set<String> = setOf("ubuntu", "debian", "alpine", "arch")
}