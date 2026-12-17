package me.rerere.workspace.rootfs.bootstrap

class UbuntuBootstrapper : RootfsBootstrapper {
    override fun supports(osRelease: Map<String, String>): Boolean =
        osRelease["ID"]?.equals("ubuntu", ignoreCase = true) == true

    override fun bootstrapScript(): String = """
        #!/bin/sh
        set -eu
        export DEBIAN_FRONTEND=noninteractive
        export NEEDRESTART_MODE=a

        . /etc/os-release
        [ "${'{ID:-}" = ubuntu ] || { echo "Not an Ubuntu Rootfs" >&2; exit 10; }

        ARCH=\${'$'}(dpkg --print-architecture)
        CODENAME=\${'$'}{VERSION_CODENAME:-}
        [ -n "\${'$'}CODENAME" ] || { echo "Ubuntu VERSION_CODENAME is missing" >&2; exit 12; }

        case "\${'$'}ARCH" in
            arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
            amd64|i386) MIRROR=https://archive.ubuntu.com/ubuntu ;;
            *) echo "Unsupported Ubuntu architecture: \${'$'}ARCH" >&2; exit 11 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            printf 'deb %s %s main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" > /etc/apt/sources.list
            printf 'deb %s %s-updates main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
            printf 'deb %s %s-security main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}{ID:-}" = ubuntu ] || { echo "Not an Ubuntu Rootfs" >&2; exit 10; }

        ARCH=${'(dpkg --print-architecture)
        CODENAME=\${'$'}{VERSION_CODENAME:-}
        [ -n "\${'$'}CODENAME" ] || { echo "Ubuntu VERSION_CODENAME is missing" >&2; exit 12; }

        case "\${'$'}ARCH" in
            arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
            amd64|i386) MIRROR=https://archive.ubuntu.com/ubuntu ;;
            *) echo "Unsupported Ubuntu architecture: \${'$'}ARCH" >&2; exit 11 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            printf 'deb %s %s main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" > /etc/apt/sources.list
            printf 'deb %s %s-updates main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
            printf 'deb %s %s-security main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}(dpkg --print-architecture)
        CODENAME=${'{VERSION_CODENAME:-}
        [ -n "\${'$'}CODENAME" ] || { echo "Ubuntu VERSION_CODENAME is missing" >&2; exit 12; }

        case "\${'$'}ARCH" in
            arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
            amd64|i386) MIRROR=https://archive.ubuntu.com/ubuntu ;;
            *) echo "Unsupported Ubuntu architecture: \${'$'}ARCH" >&2; exit 11 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            printf 'deb %s %s main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" > /etc/apt/sources.list
            printf 'deb %s %s-updates main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
            printf 'deb %s %s-security main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}{VERSION_CODENAME:-}
        [ -n "${'CODENAME" ] || { echo "Ubuntu VERSION_CODENAME is missing" >&2; exit 12; }

        case "\${'$'}ARCH" in
            arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
            amd64|i386) MIRROR=https://archive.ubuntu.com/ubuntu ;;
            *) echo "Unsupported Ubuntu architecture: \${'$'}ARCH" >&2; exit 11 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            printf 'deb %s %s main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" > /etc/apt/sources.list
            printf 'deb %s %s-updates main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
            printf 'deb %s %s-security main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}CODENAME" ] || { echo "Ubuntu VERSION_CODENAME is missing" >&2; exit 12; }

        case "${'ARCH" in
            arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
            amd64|i386) MIRROR=https://archive.ubuntu.com/ubuntu ;;
            *) echo "Unsupported Ubuntu architecture: \${'$'}ARCH" >&2; exit 11 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            printf 'deb %s %s main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" > /etc/apt/sources.list
            printf 'deb %s %s-updates main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
            printf 'deb %s %s-security main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}ARCH" in
            arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
            amd64|i386) MIRROR=https://archive.ubuntu.com/ubuntu ;;
            *) echo "Unsupported Ubuntu architecture: ${'ARCH" >&2; exit 11 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            printf 'deb %s %s main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" > /etc/apt/sources.list
            printf 'deb %s %s-updates main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
            printf 'deb %s %s-security main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}ARCH" >&2; exit 11 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            printf 'deb %s %s main restricted universe multiverse\\n' "${'MIRROR" "\${'$'}CODENAME" > /etc/apt/sources.list
            printf 'deb %s %s-updates main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
            printf 'deb %s %s-security main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}MIRROR" "${'CODENAME" > /etc/apt/sources.list
            printf 'deb %s %s-updates main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
            printf 'deb %s %s-security main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}CODENAME" > /etc/apt/sources.list
            printf 'deb %s %s-updates main restricted universe multiverse\\n' "${'MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
            printf 'deb %s %s-security main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}MIRROR" "${'CODENAME" >> /etc/apt/sources.list
            printf 'deb %s %s-security main restricted universe multiverse\\n' "\${'$'}MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}CODENAME" >> /etc/apt/sources.list
            printf 'deb %s %s-security main restricted universe multiverse\\n' "${'MIRROR" "\${'$'}CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}MIRROR" "${'CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}CODENAME" >> /etc/apt/sources.list
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            ubuntu-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Ubuntu bootstrap complete: ${'CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}CODENAME ${'ARCH"
    """.trimIndent()
}
}ARCH"
    """.trimIndent()
}
