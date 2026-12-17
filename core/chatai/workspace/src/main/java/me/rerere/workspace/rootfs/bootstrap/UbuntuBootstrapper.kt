package me.rerere.workspace.rootfs.bootstrap

class UbuntuBootstrapper : RootfsBootstrapper {
    override fun supports(osRelease: Map<String, String>) = osRelease["ID"] == "ubuntu"

    override fun bootstrapScript(): String = """
        #!/bin/sh
        set -eu
        export DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=a
        . /etc/os-release
        [ "${'$'}ID" = ubuntu ] || { echo "Not Ubuntu" >&2; exit 10; }
        ARCH=${'$'}(dpkg --print-architecture)
        CODENAME=${'$'}{VERSION_CODENAME:?Ubuntu VERSION_CODENAME missing}
        case "${'$'}ARCH" in
          arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
          amd64|i386) MIRROR=https://archive.ubuntu.com/ubuntu ;;
          *) echo "Unsupported Ubuntu architecture: ${'$'}ARCH" >&2; exit 11 ;;
        esac
        mkdir -p /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp
        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
          printf 'deb %s %s main restricted universe multiverse\ndeb %s %s-updates main restricted universe multiverse\ndeb %s %s-security main restricted universe multiverse\n'             "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }ID" = ubuntu ] || { echo "Not Ubuntu" >&2; exit 10; }
        ARCH=${'$'}{'(dpkg --print-architecture)
        CODENAME=${'$'}{VERSION_CODENAME:?Ubuntu VERSION_CODENAME missing}
        case "${'$'}ARCH" in
          arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
          amd64|i386) MIRROR=https://archive.ubuntu.com/ubuntu ;;
          *) echo "Unsupported Ubuntu architecture: ${'$'}ARCH" >&2; exit 11 ;;
        esac
        mkdir -p /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp
        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
          printf 'deb %s %s main restricted universe multiverse\ndeb %s %s-updates main restricted universe multiverse\ndeb %s %s-security main restricted universe multiverse\n'             "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }(dpkg --print-architecture)
        CODENAME=${'$'}{'{VERSION_CODENAME:?Ubuntu VERSION_CODENAME missing}
        case "${'$'}ARCH" in
          arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
          amd64|i386) MIRROR=https://archive.ubuntu.com/ubuntu ;;
          *) echo "Unsupported Ubuntu architecture: ${'$'}ARCH" >&2; exit 11 ;;
        esac
        mkdir -p /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp
        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
          printf 'deb %s %s main restricted universe multiverse\ndeb %s %s-updates main restricted universe multiverse\ndeb %s %s-security main restricted universe multiverse\n'             "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }{VERSION_CODENAME:?Ubuntu VERSION_CODENAME missing}
        case "${'$'}ARCH" in
          arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
          amd64|i386) MIRROR=https://archive.ubuntu.com/ubuntu ;;
          *) echo "Unsupported Ubuntu architecture: ${'$'}ARCH" >&2; exit 11 ;;
        esac
        mkdir -p /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp
        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
          printf 'deb %s %s main restricted universe multiverse\ndeb %s %s-updates main restricted universe multiverse\ndeb %s %s-security main restricted universe multiverse\n'             "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }ARCH" in
          arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
          amd64|i386) MIRROR=https://archive.ubuntu.com/ubuntu ;;
          *) echo "Unsupported Ubuntu architecture: ${'$'}ARCH" >&2; exit 11 ;;
        esac
        mkdir -p /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp
        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
          printf 'deb %s %s main restricted universe multiverse\ndeb %s %s-updates main restricted universe multiverse\ndeb %s %s-security main restricted universe multiverse\n'             "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }ARCH" >&2; exit 11 ;;
        esac
        mkdir -p /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp
        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
          printf 'deb %s %s main restricted universe multiverse\ndeb %s %s-updates main restricted universe multiverse\ndeb %s %s-security main restricted universe multiverse\n'             "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }CODENAME" > /etc/apt/sources.list
        fi
        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends ca-certificates locales tzdata bash coreutils curl wget git python3 build-essential libc6 libc-bin libstdc++6 zlib1g
        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        echo "Ubuntu bootstrap complete: ${'$'}CODENAME ${'$'}ARCH"
    }CODENAME ${'$'}ARCH"
    }ARCH"
    """.trimIndent()
}
