package me.rerere.workspace

import java.io.File

/**
 * Turns an extracted Ubuntu Base / Debian minimal archive into a usable
 * PRoot development userland. The guest keeps its own glibc and loader;
 * Android's Bionic libraries are never copied into the guest rootfs.
 */
class RootfsBootstrapper(
    private val manager: WorkspaceManager,
) {
    fun initialize(
        root: String,
        linuxDir: File,
        onProgress: (RootfsInstallProgress) -> Unit = {},
    ) {
        val osRelease = File(linuxDir, "etc/os-release")
        if (!osRelease.isFile) return
        val id = OS_ID_REGEX.find(osRelease.readText())?.groupValues?.getOrNull(1)
            ?.trim('"', '\'')
            ?.lowercase()
            ?: return
        if (id !in SUPPORTED_APT_DISTRIBUTIONS) return

        onProgress(
            RootfsInstallProgress(
                stage = RootfsInstallStage.INITIALIZING,
                currentEntry = "APT packages, libc and runtime links",
            )
        )

        val script = File(manager.filesDir(root), BOOTSTRAP_SCRIPT_NAME)
        script.writeText(BOOTSTRAP_SCRIPT)
        script.setExecutable(true, false)
        try {
            val result = manager.executeCommand(
                root = root,
                command = "sh /workspace/$BOOTSTRAP_SCRIPT_NAME",
                cwd = "",
                timeoutMillis = BOOTSTRAP_TIMEOUT_MS,
            )
            if (result.exitCode != 0) {
                val detail = listOf(result.stdout, result.stderr)
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                    .take(MAX_ERROR_CHARS)
                throw IllegalStateException(
                    "Ubuntu/Debian Rootfs bootstrap failed (exit ${result.exitCode})" +
                        if (detail.isBlank()) "" else ":\n$detail"
                )
            }
        } finally {
            script.delete()
        }
    }

    private companion object {
        private const val BOOTSTRAP_SCRIPT_NAME = ".zerostudio-rootfs-bootstrap.sh"
        private const val BOOTSTRAP_TIMEOUT_MS = 20 * 60 * 1000L
        private const val MAX_ERROR_CHARS = 12 * 1024
        private val SUPPORTED_APT_DISTRIBUTIONS = setOf("ubuntu", "debian")
        private val OS_ID_REGEX = Regex("(?m)^ID=[\"']?([^\"'\\r\\n]+)")
        
        private val BOOTSTRAP_SCRIPT = """
            #!/bin/sh
            set -eu
            export DEBIAN_FRONTEND=noninteractive
            export NEEDRESTART_MODE=a

            . /etc/os-release
            ID=${'$'}{ID:-unknown}
            CODENAME=${'$'}{VERSION_CODENAME:-}
            ARCH=${'$'}(dpkg --print-architecture 2>/dev/null || true)

            case "${'$'}ID" in
              ubuntu|debian) ;;
              *) echo "Unsupported package ecosystem: ${'$'}ID"; exit 0 ;;
            esac

            mkdir -p /root /tmp /var/tmp /run /var/run /var/lock /var/lib/apt/lists/partial
            chmod 1777 /tmp /var/tmp
            umask 022

            # Restore standard usr-merge links only when the target exists and
            # the path is absent. Never replace a distribution-owned path.
            for pair in "bin usr/bin" "sbin usr/sbin" "lib usr/lib" "lib64 usr/lib64"; do
              set -- ${'$'}pair
              link=${'$'}1
              target=${'$'}2
              if [ ! -e "/${'$'}link" ] && [ -d "/${'$'}target" ]; then
                ln -s "${'$'}target" "/${'$'}link"
              fi
            done

            # Minimal Ubuntu Base archives may not ship a configured mirror.
            # Preserve existing deb822 or classic sources when present.
            if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' \
                /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
              mkdir -p /etc/apt/sources.list.d
              if [ "${'$'}ID" = ubuntu ]; then
                case "${'$'}ARCH" in
                  arm64|armhf) MIRROR=http://ports.ubuntu.com/ubuntu-ports ;;
                  *) MIRROR=http://archive.ubuntu.com/ubuntu ;;
                esac
                [ -n "${'$'}CODENAME" ] || { echo "Ubuntu VERSION_CODENAME is missing"; exit 2; }
                printf 'deb %s %s main restricted universe multiverse\ndeb %s %s-updates main restricted universe multiverse\ndeb %s %s-security main restricted universe multiverse\n' "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                printf 'deb http://deb.debian.org/debian %s main contrib non-free non-free-firmware\ndeb http://deb.debian.org/debian %s-updates main contrib non-free non-free-firmware\ndeb http://security.debian.org/debian-security %s-security main contrib non-free non-free-firmware\n' "${'$'}CODENAME" "${'$'}CODENAME" "${'$'}CODENAME" > /etc/apt/sources.list.d/zerostudio-bootstrap.list
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}MIRROR ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}MIRROR ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}MIRROR ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME > /etc/apt/sources.list
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME ${'
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}MIRROR ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}MIRROR ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}MIRROR ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME > /etc/apt/sources.list
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME ${'
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}MIRROR ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}MIRROR ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}MIRROR ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME > /etc/apt/sources.list
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME > /etc/apt/sources.list.d/zerostudio-bootstrap.list
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}MIRROR ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}MIRROR ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}MIRROR ${'
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
}CODENAME > /etc/apt/sources.list
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
                cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
            deb http://deb.debian.org/debian ${'$'}CODENAME main contrib non-free non-free-firmware
            deb http://deb.debian.org/debian ${'$'}CODENAME-updates main contrib non-free non-free-firmware
            deb http://security.debian.org/debian-security ${'$'}CODENAME-security main contrib non-free non-free-firmware
            EOF
              fi
            fi

            # Repair interrupted package configuration before resolving the
            # development toolchain. This is safe for both Ubuntu and Debian.
            dpkg --configure -a
            apt-get update -o Acquire::Retries=3
            apt-get -f install -y

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata dialog \
              bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 \
              unzip zip file tree less nano vim-tiny \
              curl wget git openssh-client rsync \
              procps psmisc iproute2 iputils-ping dnsutils net-tools \
              build-essential pkg-config \
              python3 python3-pip python3-venv \
              libc6 libc-bin libstdc++6 libgcc-s1 zlib1g

            if [ -f /etc/locale.gen ]; then
              sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
              locale-gen en_US.UTF-8 || true
            fi
            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            if command -v ldconfig >/dev/null 2>&1; then
              ldconfig
              ldconfig -p >/dev/null
            else
              echo "glibc ldconfig is missing after package installation"
              exit 3
            fi
            if ! getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc '; then
              echo "Guest glibc runtime verification failed"
              exit 4
            fi

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Ubuntu/Debian userland bootstrap completed: ${'$'}ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
