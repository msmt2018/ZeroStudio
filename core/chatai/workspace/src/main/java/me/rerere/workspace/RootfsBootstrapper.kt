package me.rerere.workspace

import java.io.File

/**
 * Bootstraps minimal Ubuntu/Debian userlands after extraction.
 *
 * The guest owns its glibc, dynamic loader, package database and library links.
 * Android/Bionic libraries are never copied into the guest root filesystem.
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
        val id = OS_ID_REGEX.find(osRelease.readText())
            ?.groupValues?.getOrNull(1)
            ?.trim('"', '\'')
            ?.lowercase()
            ?: return
        require(id in SUPPORTED_DISTRIBUTIONS) {
            "Unsupported Rootfs distribution for APT bootstrap: $id"
        }

        onProgress(
            RootfsInstallProgress(
                stage = RootfsInstallStage.INITIALIZING,
                currentEntry = "APT bootstrap, base tools and glibc validation",
            )
        )

        val script = File(manager.filesDir(root), BOOTSTRAP_SCRIPT_NAME)
        script.parentFile?.let { directory ->\n            check(directory.isDirectory || directory.mkdirs()) { "Unable to create bootstrap script directory" }\n        }
        script.writeText(BOOTSTRAP_SCRIPT)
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
        private const val BOOTSTRAP_TIMEOUT_MS = 45 * 60 * 1000L
        private const val MAX_ERROR_CHARS = 12 * 1024
        private val SUPPORTED_DISTRIBUTIONS = setOf("ubuntu", "debian")
        private val OS_ID_REGEX = Regex("(?m)^ID=[\"']?([^\"'\\r\\n]+)")

        private val BOOTSTRAP_SCRIPT = """
            #!/bin/sh
            set -eu
            export DEBIAN_FRONTEND=noninteractive
            export NEEDRESTART_MODE=a
            export APT_LISTCHANGES_FRONTEND=none
            umask 022

            . /etc/os-release
            DISTRO_ID=${'$'}{ID:-unknown}
            CODENAME=${'$'}{VERSION_CODENAME:-}
            ARCH=${'$'}(dpkg --print-architecture 2>/dev/null || true)

            case "${'$'}DISTRO_ID" in
              ubuntu|debian) ;;
              *) echo "Unsupported APT distribution: ${'$'}DISTRO_ID" >&2; exit 2 ;;
            esac

            mkdir -p /root /tmp /var/tmp /run /var/run /var/lock \
              /var/lib/apt/lists/partial /var/cache/apt/archives/partial
            chmod 1777 /tmp /var/tmp

            # Restore conventional links only when absent; never replace real paths.
            for pair in "bin usr/bin" "sbin usr/sbin" "lib usr/lib"; do
              set -- ${'$'}pair
              if [ ! -e "/${'$'}1" ] && [ -d "/${'$'}2" ]; then
                ln -s "${'$'}2" "/${'$'}1"
              fi
            done

            if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' \
                /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
              mkdir -p /etc/apt/sources.list.d
              if [ "${'$'}DISTRO_ID" = ubuntu ]; then
                case "${'$'}ARCH" in
                  arm64|armhf) MIRROR=https://ports.ubuntu.com/ubuntu-ports ;;
                  *) MIRROR=https://archive.ubuntu.com/ubuntu ;;
                esac
                [ -n "${'$'}CODENAME" ] || { echo "Ubuntu VERSION_CODENAME is missing" >&2; exit 3; }
                printf 'deb %s %s main restricted universe multiverse\ndeb %s %s-updates main restricted universe multiverse\ndeb %s %s-security main restricted universe multiverse\n' \
                  "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" "${'$'}MIRROR" "${'$'}CODENAME" > /etc/apt/sources.list
              else
                [ -n "${'$'}CODENAME" ] || { echo "Debian VERSION_CODENAME is missing" >&2; exit 3; }
                printf 'deb https://deb.debian.org/debian %s main contrib non-free non-free-firmware\ndeb https://deb.debian.org/debian %s-updates main contrib non-free non-free-firmware\ndeb https://security.debian.org/debian-security %s-security main contrib non-free non-free-firmware\n' \
                  "${'$'}CODENAME" "${'$'}CODENAME" "${'$'}CODENAME" > /etc/apt/sources.list.d/zerostudio-bootstrap.list
              fi
            fi

            if command -v dpkg >/dev/null 2>&1; then
              dpkg --configure -a || true
            fi

            if ! apt-get update -o Acquire::Retries=3 -o Acquire::http::Timeout=30 -o Acquire::https::Timeout=30; then
              # Ubuntu EOL fallback is scoped to Ubuntu only. Debian suites are never rewritten.
              if [ "${'$'}DISTRO_ID" = ubuntu ] && [ -n "${'$'}CODENAME" ]; then
                case "${'$'}CODENAME" in
                  trusty|xenial|bionic|focal|groovy|hirsute|impish|kinetic|lunar|mantic)
                    sed -i \
                      -e 's|https\?://ports.ubuntu.com/ubuntu-ports|https://old-releases.ubuntu.com/ubuntu|g' \
                      -e 's|https\?://archive.ubuntu.com/ubuntu|https://old-releases.ubuntu.com/ubuntu|g' \
                      -e 's|https\?://security.ubuntu.com/ubuntu|https://old-releases.ubuntu.com/ubuntu|g' \
                      /etc/apt/sources.list /etc/apt/sources.list.d/*.list 2>/dev/null || true
                    apt-get update -o Acquire::Retries=3
                    ;;
                  *)
                    echo "APT index update failed; refusing unsafe mirror rewrite for ${'$'}CODENAME" >&2
                    exit 4
                    ;;
                esac
              else
                echo "APT index update failed" >&2
                exit 4
              fi
            fi

            apt-get -f install -y

            RUNTIME_PACKAGES="libc6 libc-bin libstdc++6 zlib1g"
            if apt-cache show libgcc-s1 >/dev/null 2>&1; then
              RUNTIME_PACKAGES="${'$'}RUNTIME_PACKAGES libgcc-s1"
            else
              RUNTIME_PACKAGES="${'$'}RUNTIME_PACKAGES libgcc1"
            fi

            OPTIONAL_PACKAGES=""
            for package in python3-pip python3-venv cmake ninja-build clang lld gdb strace \
              libssl-dev zlib1g-dev libffi-dev libxml2-dev libncurses-dev sqlite3 \
              libsqlite3-dev git-lfs; do
              if apt-cache show "${'$'}package" >/dev/null 2>&1; then
                OPTIONAL_PACKAGES="${'$'}OPTIONAL_PACKAGES ${'$'}package"
              fi
            done

            apt-get install -y --no-install-recommends \
              apt-utils ca-certificates locales tzdata bash bash-completion sudo passwd \
              coreutils findutils grep sed gawk tar gzip xz-utils bzip2 unzip zip file \
              less nano vim-tiny curl wget git openssh-client rsync procps psmisc \
              iproute2 iputils-ping dnsutils net-tools build-essential pkg-config python3 \
              ${'$'}RUNTIME_PACKAGES ${'$'}OPTIONAL_PACKAGES

            mkdir -p /etc/default
            printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
            printf '%s\n' 'zerostudio' > /etc/hostname

            command -v ldconfig >/dev/null 2>&1 || {
              echo "glibc ldconfig is missing after installing libc-bin" >&2
              exit 5
            }
            ldconfig
            ldconfig -p >/dev/null
            getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc ' || {
              echo "Guest glibc runtime verification failed" >&2
              exit 6
            }

            case "${'$'}ARCH" in
              arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
              armhf) test -e /lib/ld-linux-armhf.so.3 ;;
              amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
              *) echo "Unsupported guest architecture: ${'$'}ARCH" >&2; exit 7 ;;
            esac

            command -v bash >/dev/null
            command -v apt-get >/dev/null
            command -v python3 >/dev/null
            command -v git >/dev/null
            command -v curl >/dev/null
            apt-get clean
            echo "ZeroStudio Rootfs bootstrap completed: ${'$'}DISTRO_ID ${'$'}CODENAME ${'$'}ARCH"
        """.trimIndent()
    }
}
