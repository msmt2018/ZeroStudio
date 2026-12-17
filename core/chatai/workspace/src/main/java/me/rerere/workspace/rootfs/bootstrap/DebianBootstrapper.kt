package me.rerere.workspace.rootfs.bootstrap

class DebianBootstrapper : RootfsBootstrapper {
    override fun supports(osRelease: Map<String, String>) = osRelease["ID"] == "debian"

    override fun bootstrapScript(): String = """
        #!/bin/sh
        set -eu
        export DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=a
        . /etc/os-release
        [ "${'$'}ID" = debian ] || { echo "Not Debian" >&2; exit 20; }
        ARCH=${'$'}(dpkg --print-architecture)
        CODENAME=${'$'}{VERSION_CODENAME:?Debian VERSION_CODENAME missing}
        case "${'$'}ARCH" in
          arm64|armhf|amd64|riscv64|loong64) ;;
          *) echo "Unsupported Debian architecture: ${'$'}ARCH" >&2; exit 21 ;;
        esac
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
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Debian bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }ID" = debian ] || { echo "Not Debian" >&2; exit 20; }
        ARCH=${'$'}{'(dpkg --print-architecture)
        CODENAME=${'$'}{VERSION_CODENAME:?Debian VERSION_CODENAME missing}
        case "${'$'}ARCH" in
          arm64|armhf|amd64|riscv64|loong64) ;;
          *) echo "Unsupported Debian architecture: ${'$'}ARCH" >&2; exit 21 ;;
        esac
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
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Debian bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }(dpkg --print-architecture)
        CODENAME=${'$'}{'{VERSION_CODENAME:?Debian VERSION_CODENAME missing}
        case "${'$'}ARCH" in
          arm64|armhf|amd64|riscv64|loong64) ;;
          *) echo "Unsupported Debian architecture: ${'$'}ARCH" >&2; exit 21 ;;
        esac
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
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Debian bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }{VERSION_CODENAME:?Debian VERSION_CODENAME missing}
        case "${'$'}ARCH" in
          arm64|armhf|amd64|riscv64|loong64) ;;
          *) echo "Unsupported Debian architecture: ${'$'}ARCH" >&2; exit 21 ;;
        esac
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
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Debian bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }ARCH" in
          arm64|armhf|amd64|riscv64|loong64) ;;
          *) echo "Unsupported Debian architecture: ${'$'}ARCH" >&2; exit 21 ;;
        esac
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
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Debian bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }ARCH" >&2; exit 21 ;;
        esac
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
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Debian bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }CODENAME ${'$'}CODENAME-updates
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
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Debian bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }CODENAME-updates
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
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Debian bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }CODENAME-security
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
        EOF
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Debian bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }CODENAME ${'$'}ARCH"
    }ARCH"
    """.trimIndent()
}
