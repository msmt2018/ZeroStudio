package me.rerere.workspace.rootfs.bootstrap

class DebianBootstrapper : RootfsBootstrapper {
    override fun supports(osRelease: Map<String, String>): Boolean =
        osRelease["ID"]?.equals("debian", ignoreCase = true) == true

    override fun bootstrapScript(): String = """
        #!/bin/sh
        set -eu
        export DEBIAN_FRONTEND=noninteractive
        export NEEDRESTART_MODE=a

        . /etc/os-release
        [ "${'{ID:-}" = debian ] || { echo "Not a Debian Rootfs" >&2; exit 20; }

        ARCH=\${'$'}(dpkg --print-architecture)
        CODENAME=\${'$'}{VERSION_CODENAME:-}
        [ -n "\${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing" >&2; exit 22; }

        case "\${'$'}ARCH" in
            arm64|armhf|amd64) ;;
            *) echo "Unsupported Debian architecture for Android runtime: \${'$'}ARCH" >&2; exit 21 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            cat > /etc/apt/sources.list.d/zerostudio.sources <<EOF
        Types: deb
        URIs: https://deb.debian.org/debian
        Suites: \${'$'}CODENAME \${'$'}CODENAME-updates
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

        Types: deb
        URIs: https://security.debian.org/debian-security
        Suites: \${'$'}CODENAME-security
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
        EOF
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            debian-archive-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        case "\${'$'}ARCH" in
            arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
            armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
            amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Debian bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}{ID:-}" = debian ] || { echo "Not a Debian Rootfs" >&2; exit 20; }

        ARCH=${'(dpkg --print-architecture)
        CODENAME=\${'$'}{VERSION_CODENAME:-}
        [ -n "\${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing" >&2; exit 22; }

        case "\${'$'}ARCH" in
            arm64|armhf|amd64) ;;
            *) echo "Unsupported Debian architecture for Android runtime: \${'$'}ARCH" >&2; exit 21 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            cat > /etc/apt/sources.list.d/zerostudio.sources <<EOF
        Types: deb
        URIs: https://deb.debian.org/debian
        Suites: \${'$'}CODENAME \${'$'}CODENAME-updates
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

        Types: deb
        URIs: https://security.debian.org/debian-security
        Suites: \${'$'}CODENAME-security
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
        EOF
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            debian-archive-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        case "\${'$'}ARCH" in
            arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
            armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
            amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Debian bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}(dpkg --print-architecture)
        CODENAME=${'{VERSION_CODENAME:-}
        [ -n "\${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing" >&2; exit 22; }

        case "\${'$'}ARCH" in
            arm64|armhf|amd64) ;;
            *) echo "Unsupported Debian architecture for Android runtime: \${'$'}ARCH" >&2; exit 21 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            cat > /etc/apt/sources.list.d/zerostudio.sources <<EOF
        Types: deb
        URIs: https://deb.debian.org/debian
        Suites: \${'$'}CODENAME \${'$'}CODENAME-updates
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

        Types: deb
        URIs: https://security.debian.org/debian-security
        Suites: \${'$'}CODENAME-security
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
        EOF
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            debian-archive-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        case "\${'$'}ARCH" in
            arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
            armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
            amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Debian bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}{VERSION_CODENAME:-}
        [ -n "${'CODENAME" ] || { echo "Debian VERSION_CODENAME is missing" >&2; exit 22; }

        case "\${'$'}ARCH" in
            arm64|armhf|amd64) ;;
            *) echo "Unsupported Debian architecture for Android runtime: \${'$'}ARCH" >&2; exit 21 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            cat > /etc/apt/sources.list.d/zerostudio.sources <<EOF
        Types: deb
        URIs: https://deb.debian.org/debian
        Suites: \${'$'}CODENAME \${'$'}CODENAME-updates
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

        Types: deb
        URIs: https://security.debian.org/debian-security
        Suites: \${'$'}CODENAME-security
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
        EOF
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            debian-archive-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        case "\${'$'}ARCH" in
            arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
            armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
            amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Debian bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing" >&2; exit 22; }

        case "${'ARCH" in
            arm64|armhf|amd64) ;;
            *) echo "Unsupported Debian architecture for Android runtime: \${'$'}ARCH" >&2; exit 21 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            cat > /etc/apt/sources.list.d/zerostudio.sources <<EOF
        Types: deb
        URIs: https://deb.debian.org/debian
        Suites: \${'$'}CODENAME \${'$'}CODENAME-updates
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

        Types: deb
        URIs: https://security.debian.org/debian-security
        Suites: \${'$'}CODENAME-security
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
        EOF
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            debian-archive-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        case "\${'$'}ARCH" in
            arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
            armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
            amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Debian bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}ARCH" in
            arm64|armhf|amd64) ;;
            *) echo "Unsupported Debian architecture for Android runtime: ${'ARCH" >&2; exit 21 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            cat > /etc/apt/sources.list.d/zerostudio.sources <<EOF
        Types: deb
        URIs: https://deb.debian.org/debian
        Suites: \${'$'}CODENAME \${'$'}CODENAME-updates
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

        Types: deb
        URIs: https://security.debian.org/debian-security
        Suites: \${'$'}CODENAME-security
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
        EOF
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            debian-archive-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        case "\${'$'}ARCH" in
            arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
            armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
            amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Debian bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}ARCH" >&2; exit 21 ;;
        esac

        mkdir -p /etc/apt/sources.list.d /var/lib/apt/lists/partial /var/cache/apt/archives/partial /tmp /var/tmp
        chmod 1777 /tmp /var/tmp

        if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
            cat > /etc/apt/sources.list.d/zerostudio.sources <<EOF
        Types: deb
        URIs: https://deb.debian.org/debian
        Suites: ${'CODENAME \${'$'}CODENAME-updates
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

        Types: deb
        URIs: https://security.debian.org/debian-security
        Suites: \${'$'}CODENAME-security
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
        EOF
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            debian-archive-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        case "\${'$'}ARCH" in
            arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
            armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
            amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Debian bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}CODENAME ${'CODENAME-updates
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

        Types: deb
        URIs: https://security.debian.org/debian-security
        Suites: \${'$'}CODENAME-security
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
        EOF
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            debian-archive-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        case "\${'$'}ARCH" in
            arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
            armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
            amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Debian bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}CODENAME-updates
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

        Types: deb
        URIs: https://security.debian.org/debian-security
        Suites: ${'CODENAME-security
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
        EOF
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            debian-archive-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        case "\${'$'}ARCH" in
            arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
            armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
            amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Debian bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}CODENAME-security
        Components: main contrib non-free non-free-firmware
        Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
        EOF
        fi

        dpkg --configure -a || true
        apt-get update -o Acquire::Retries=3
        apt-get -f install -y
        apt-get install -y --no-install-recommends \\
            debian-archive-keyring ca-certificates locales tzdata \\
            bash coreutils findutils tar gzip xz-utils \\
            curl wget git python3 python3-venv \\
            build-essential pkg-config cmake ninja-build clang lld \\
            libc6 libc-bin libstdc++6 zlib1g

        ldconfig
        case "${'ARCH" in
            arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
            armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
            amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Debian bootstrap complete: \${'$'}CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}ARCH" in
            arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
            armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
            amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
        esac
        getconf GNU_LIBC_VERSION | grep -q '^glibc '
        test -x /bin/sh
        test -d /usr/lib
        echo "Debian bootstrap complete: ${'CODENAME \${'$'}ARCH"
    """.trimIndent()
}
}CODENAME ${'ARCH"
    """.trimIndent()
}
}ARCH"
    """.trimIndent()
}
