#!/system/bin/sh
set -e

ROOTFS_ID=${TERMIX_ROOTFS_ID:-ubuntu-24.04-arm64}
ROOTFS_DIR=$TERMIX_PREFIX/files/LinuxSystem/$ROOTFS_ID
ROOTFS_ARCHIVE=$TERMIX_PREFIX/files/${TERMIX_ROOTFS_ARCHIVE:-$ROOTFS_ID.tar.gz}
NATIVE_LIB_DIR=${NATIVE_LIB_DIR:-}
PROOT_BIN=$NATIVE_LIB_DIR/libproot.so
PROROOT_BIN=$TERMIX_PREFIX/files/runtime/proroot/v1.2.8/libproroot.so
LIB_DIR=$TERMIX_PREFIX/local/lib
LINKER=${LINKER:-/system/bin/linker}
[ -f /system/bin/linker64 ] && LINKER=/system/bin/linker64
export PROOT_TMP_DIR=${PROOT_TMP_DIR:-$TERMIX_PREFIX/tmp}

mkdir -p "$ROOTFS_DIR" "$TERMIX_PREFIX/local/bin" "$LIB_DIR" "$TERMIX_PREFIX/tmp"

run_rootfs_runtime() {
  if [ "${TERMIX_ROOTFS_RUNTIME:-proot}" = "proroot" ]; then
    if [ ! -x "$PROROOT_BIN" ]; then
      echo "Selected proroot runtime is not installed: $PROROOT_BIN" >&2
      return 127
    fi
    PROROOT_TMP_DIR="${PROROOT_TMP_DIR:-$TERMIX_PREFIX/tmp}" "$PROROOT_BIN" "$@"
  else
    if [ ! -r "$PROOT_BIN" ]; then
      echo "terminal:proot native executable is missing: $PROOT_BIN" >&2
      return 127
    fi
    if [ ! -r "${PROOT_LOADER:-}" ]; then
      echo "terminal:proot static loader is missing: ${PROOT_LOADER:-unset}" >&2
      return 127
    fi
    "$LINKER" "$PROOT_BIN" --kill-on-exit "$@"
  fi
}
if [ "${TERMIX_ROOTFS_RUNTIME:-proot}" = "proot" ]; then
  [ -n "$NATIVE_LIB_DIR" ] || {
    echo "NATIVE_LIB_DIR is required by terminal:proot" >&2
    exit 1
  }
  # The in-tree terminal:proot statically links talloc and uses Android's
  # system linker. It must not inherit the obsolete downloaded-runtime path.
  unset LD_LIBRARY_PATH
fi

for sofile in "$TERMIX_PREFIX/files/"*.so.2; do
  [ -e "$sofile" ] || continue
  dest="$LIB_DIR/$(basename "$sofile")"
  cp -f "$sofile" "$dest"
done

ROOTFS_READY_MARKER=$ROOTFS_DIR/.zerostudio-rootfs-ready

report_stage() {
  printf '[stage] %s\n' "$1"
}


ensure_usrmerge_link() {
  link_path=$1
  target_path=$2

  if [ -L "$ROOTFS_DIR/$link_path" ]; then
    return 0
  fi

  if [ -e "$ROOTFS_DIR/$link_path" ]; then
    return 0
  fi

  if [ -d "$ROOTFS_DIR/$target_path" ]; then
    ln -s "$target_path" "$ROOTFS_DIR/$link_path" 2>/dev/null || true
  fi
}

repair_usrmerge_links() {
  # Ubuntu base images are usr-merged. Android tar implementations normally
  # restore these symlinks, but interrupted extraction or limited tar builds can
  # leave them missing. Recreate them idempotently before validation.
  ensure_usrmerge_link bin usr/bin
  ensure_usrmerge_link sbin usr/sbin
  ensure_usrmerge_link lib usr/lib
  ensure_usrmerge_link lib64 usr/lib64
}

bootstrap_apt_rootfs() {
  BOOTSTRAP_MARKER="$ROOTFS_DIR/.zerostudio-apt-bootstrap-ready"
  [ -f "$BOOTSTRAP_MARKER" ] && return 0

  GUEST_ID=$(sed -n 's/^ID=//p' "$ROOTFS_DIR/etc/os-release" 2>/dev/null | head -n 1 | tr -d '"')
  case "$GUEST_ID" in
    ubuntu|debian) ;;
    *) echo "Skipping APT bootstrap for unsupported distribution: $GUEST_ID"; : > "$BOOTSTRAP_MARKER"; return 0 ;;
  esac

  mkdir -p "$ROOTFS_DIR/tmp"
  cat > "$ROOTFS_DIR/tmp/.zerostudio-bootstrap.sh" <<'BOOTSTRAP'
#!/bin/sh
set -eu
export DEBIAN_FRONTEND=noninteractive
export NEEDRESTART_MODE=a
. /etc/os-release
ID=${ID:-unknown}
CODENAME=${VERSION_CODENAME:-}
ARCH=$(dpkg --print-architecture 2>/dev/null || true)

echo "[stage] CONFIGURING_APT"
mkdir -p /root /tmp /var/tmp /run /var/run /var/lock /var/lib/apt/lists/partial
chmod 1777 /tmp /var/tmp
umask 022

for pair in "bin usr/bin" "sbin usr/sbin" "lib usr/lib" "lib64 usr/lib64"; do
  set -- $pair
  [ -e "/$1" ] || { [ -d "/$2" ] && ln -s "$2" "/$1"; }
done

if ! grep -RhsE '^[[:space:]]*(deb[[:space:]]|URIs:)' \
    /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep -q .; then
  mkdir -p /etc/apt/sources.list.d
  if [ "$ID" = ubuntu ]; then
    case "$ARCH" in
      arm64|armhf) MIRROR=http://ports.ubuntu.com/ubuntu-ports ;;
      *) MIRROR=http://archive.ubuntu.com/ubuntu ;;
    esac
    [ -n "$CODENAME" ] || { echo "Ubuntu VERSION_CODENAME is missing"; exit 2; }
    cat > /etc/apt/sources.list <<EOF
deb $MIRROR $CODENAME main restricted universe multiverse
deb $MIRROR $CODENAME-updates main restricted universe multiverse
deb $MIRROR $CODENAME-security main restricted universe multiverse
EOF
  else
    [ -n "$CODENAME" ] || { echo "Debian VERSION_CODENAME is missing"; exit 2; }
    cat > /etc/apt/sources.list.d/zerostudio-bootstrap.list <<EOF
deb http://deb.debian.org/debian $CODENAME main contrib non-free non-free-firmware
deb http://deb.debian.org/debian $CODENAME-updates main contrib non-free non-free-firmware
deb http://security.debian.org/debian-security $CODENAME-security main contrib non-free non-free-firmware
EOF
  fi
fi

dpkg --configure -a
if ! apt-get update -o Acquire::Retries=3; then
  if [ "$ID" = ubuntu ]; then
    sed -i 's|ports.ubuntu.com/ubuntu-ports|old-releases.ubuntu.com/ubuntu|g; s|archive.ubuntu.com/ubuntu|old-releases.ubuntu.com/ubuntu|g; s|security.ubuntu.com/ubuntu|old-releases.ubuntu.com/ubuntu|g' /etc/apt/sources.list /etc/apt/sources.list.d/*.sources /etc/apt/sources.list.d/*.list 2>/dev/null || true
    apt-get update -o Acquire::Retries=3
  else
    exit 5
  fi
fi
apt-get -f install -y

RUNTIME_PACKAGES="libc6 libc-bin libstdc++6 zlib1g"
if apt-cache show libgcc-s1 >/dev/null 2>&1; then
  RUNTIME_PACKAGES="$RUNTIME_PACKAGES libgcc-s1"
else
  RUNTIME_PACKAGES="$RUNTIME_PACKAGES libgcc1"
fi
# Keep the base image focused on Rootfs operation. SDKMAN and the Android
# toolchain installer own language runtimes, build systems, NDK and CMake.
ONBOARDING_OPTIONAL_PACKAGES=""
if [ "${TERMIX_INSTALL_GIT:-0}" = "1" ]; then
  ONBOARDING_OPTIONAL_PACKAGES="$ONBOARDING_OPTIONAL_PACKAGES git"
fi
if [ "${TERMIX_INSTALL_SSH:-0}" = "1" ]; then
  ONBOARDING_OPTIONAL_PACKAGES="$ONBOARDING_OPTIONAL_PACKAGES openssh-client"
fi
echo "[stage] INSTALLING_BASE_PACKAGES"
apt-get install -y --no-install-recommends \
  apt-utils ca-certificates locales tzdata dialog \
  bash bash-completion sudo passwd \
  coreutils findutils grep sed gawk tar gzip xz-utils bzip2 patch \
  unzip zip file tree less nano vim-tiny \
  curl wget rsync \
  procps psmisc iproute2 iputils-ping dnsutils net-tools \
  python3 $RUNTIME_PACKAGES $ONBOARDING_OPTIONAL_PACKAGES

if [ -f /etc/locale.gen ]; then
  sed -i 's/^[# ]*en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
  locale-gen en_US.UTF-8 || true
fi
mkdir -p /etc/default
printf '%s\n' 'LANG=C.UTF-8' 'LC_ALL=C.UTF-8' > /etc/default/locale
printf '%s\n' 'ZeroStudio' > /etc/hostname

echo "[stage] VERIFYING_ROOTFS_RUNTIME"
command -v ldconfig >/dev/null 2>&1 || { echo "glibc ldconfig is missing"; exit 3; }
ldconfig
ldconfig -p >/dev/null
getconf GNU_LIBC_VERSION 2>/dev/null | grep -q '^glibc ' || {
  echo "Guest glibc runtime verification failed"
  exit 4
}
case "$ARCH" in
  arm64) test -e /lib/ld-linux-aarch64.so.1 ;;
  armhf) test -e /lib/ld-linux-armhf.so.3 ;;
  amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/ld-linux-x86-64.so.2 ;;
esac
command -v bash >/dev/null
command -v python3 >/dev/null
command -v curl >/dev/null
if [ "${TERMIX_INSTALL_GIT:-0}" = "1" ]; then command -v git >/dev/null; fi
if [ "${TERMIX_INSTALL_SSH:-0}" = "1" ]; then command -v ssh >/dev/null; fi
apt-get clean
echo "ZeroStudio bootstrap complete: $ID $CODENAME $ARCH"
BOOTSTRAP

  GUEST_SH=/bin/sh
  [ -x "$ROOTFS_DIR$GUEST_SH" ] || GUEST_SH=/usr/bin/sh
  if [ ! -x "$ROOTFS_DIR$GUEST_SH" ]; then
    echo "Cannot bootstrap Rootfs: no executable /bin/sh"
    return 1
  fi

  echo "Initializing Ubuntu/Debian package ecosystem and glibc runtime"
  if [ "${TERMIX_ROOTFS_RUNTIME:-proot}" = "proroot" ]; then
    run_rootfs_runtime -0 --link2symlink -r "$ROOTFS_DIR" -w / \
      -b /dev -b /proc -b /sys -b /data -b "$TERMIX_PREFIX" \
      "$GUEST_SH" -c 'unset LD_LIBRARY_PATH; exec /bin/sh /tmp/.zerostudio-bootstrap.sh'
  else
    run_rootfs_runtime -0 --link2symlink -r "$ROOTFS_DIR" -w / \
      -b /dev -b /proc -b /sys -b /data -b "$TERMIX_PREFIX" \
      "$GUEST_SH" /tmp/.zerostudio-bootstrap.sh
  fi
  rm -f "$ROOTFS_DIR/tmp/.zerostudio-bootstrap.sh"
  : > "$BOOTSTRAP_MARKER"
}

ensure_toolchain_prerequisites() {
  mkdir -p "$ROOTFS_DIR/tmp"
  cat > "$ROOTFS_DIR/tmp/.zerostudio-toolchain-prerequisites.sh" <<'PREREQUISITES'
#!/bin/sh
set -eu
export DEBIAN_FRONTEND=noninteractive
missing=""
add_missing() {
  command -v "$1" >/dev/null 2>&1 || missing="$missing $2"
}
add_missing bash bash
add_missing curl curl
add_missing unzip unzip
add_missing zip zip
add_missing tar tar
[ -f /etc/ssl/certs/ca-certificates.crt ] || missing="$missing ca-certificates"
if [ "${TERMIX_INSTALL_GIT:-0}" = "1" ]; then add_missing git git; fi
if [ "${TERMIX_INSTALL_SSH:-0}" = "1" ]; then add_missing ssh openssh-client; fi
if [ "${TERMIX_APPLY_CMAKE_PATCH:-0}" = "1" ]; then add_missing patch patch; fi
if [ -n "$missing" ]; then
  command -v apt-get >/dev/null 2>&1 || {
    echo "apt-get is unavailable; cannot install required toolchain prerequisites" >&2
    exit 127
  }
  apt-get update -o Acquire::Retries=3
  apt-get install -y --no-install-recommends $missing
fi
PREREQUISITES

  PREREQUISITE_GUEST_SH=/bin/sh
  [ -x "$ROOTFS_DIR$PREREQUISITE_GUEST_SH" ] || PREREQUISITE_GUEST_SH=/usr/bin/sh
  [ -x "$ROOTFS_DIR$PREREQUISITE_GUEST_SH" ] || {
    echo "Cannot prepare toolchain prerequisites: guest /bin/sh is missing" >&2
    return 1
  }

  echo "Checking only the packages required by the selected toolchain"
  if [ "${TERMIX_ROOTFS_RUNTIME:-proot}" = "proroot" ]; then
    run_rootfs_runtime -0 --link2symlink -r "$ROOTFS_DIR" -w / \
      -b /dev -b /proc -b /sys -b /data -b "$TERMIX_PREFIX" \
      "$PREREQUISITE_GUEST_SH" -c 'unset LD_LIBRARY_PATH; exec /bin/sh /tmp/.zerostudio-toolchain-prerequisites.sh'
  else
    run_rootfs_runtime -0 --link2symlink -r "$ROOTFS_DIR" -w / \
      -b /dev -b /proc -b /sys -b /data -b "$TERMIX_PREFIX" \
      "$PREREQUISITE_GUEST_SH" /tmp/.zerostudio-toolchain-prerequisites.sh
  fi
  rm -f "$ROOTFS_DIR/tmp/.zerostudio-toolchain-prerequisites.sh"
}


normalize_l2s_hardlinks() {
  # proot --link2symlink converts hardlinks into .l2s.* symlinks. New Ubuntu
  # coreutils multicall binaries reject execution when argv[0] resolves to a
  # .l2s.* backing name, so convert those symlinks into regular file copies.
  find "$ROOTFS_DIR" -type l 2>/dev/null | while IFS= read -r link_path; do
    link_target=$(readlink "$link_path" 2>/dev/null || true)
    case "/$link_target" in
      */.l2s.*) ;;
      *) continue ;;
    esac

    link_dir=${link_path%/*}
    case "$link_target" in
      /*) target_path="$ROOTFS_DIR$link_target" ;;
      *) target_path="$link_dir/$link_target" ;;
    esac

    if [ -f "$target_path" ]; then
      tmp_path="$link_path.copy.$$"
      cp "$target_path" "$tmp_path" && chmod 755 "$tmp_path" 2>/dev/null || true
      if [ -f "$tmp_path" ]; then
        rm -f "$link_path"
        mv "$tmp_path" "$link_path"
      fi
    fi
  done
}

probe_guest_bins() {
  GUEST_SH=/bin/sh
  [ -x "$ROOTFS_DIR$GUEST_SH" ] || GUEST_SH=/usr/bin/sh
  GUEST_BASH=/bin/bash
  [ -x "$ROOTFS_DIR$GUEST_BASH" ] || GUEST_BASH=/usr/bin/bash
  GUEST_ENV=/usr/bin/env
  [ -x "$ROOTFS_DIR$GUEST_ENV" ] || GUEST_ENV=/bin/env
}

rootfs_is_complete() {
  [ -d "$ROOTFS_DIR/etc" ] || return 1
  [ -d "$ROOTFS_DIR/usr/bin" ] || return 1

  repair_usrmerge_links
  normalize_l2s_hardlinks
  probe_guest_bins

  [ -x "$ROOTFS_DIR$GUEST_SH" ] || return 1
  return 0
}

extract_ubuntu_rootfs() {
  if [ ! -f "$ROOTFS_ARCHIVE" ]; then
    echo "Ubuntu rootfs archive not found: $ROOTFS_ARCHIVE"
    exit 1
  fi

  rm -rf "$ROOTFS_DIR"
  mkdir -p "$ROOTFS_DIR"

  echo "Extracting Ubuntu rootfs into $ROOTFS_DIR"
  # Android app sandboxes cannot create the character devices shipped in
  # Ubuntu WSL rootfs archives (console, null, ptmx, random, tty, ...).
  # Extracting those entries makes Toybox tar report follow-up chown/settime
  # failures and return non-zero. /dev is supplied by the host bind mount when
  # a guest session starts, so omit the archive's entire /dev tree and recreate
  # only the mount-point directories required by PRoot and Linux userspace.
  #
  # -o skips ownership restoration and -m skips archive timestamps: neither is
  # meaningful for an unprivileged Android app-private installation.
  run_rootfs_runtime -0 --link2symlink -r / -w / \
    -b /dev -b /proc -b /sys -b /data -b "$TERMIX_PREFIX" \
    /system/bin/sh -c "cd '$ROOTFS_DIR' && tar -x -p -o -m -f '$ROOTFS_ARCHIVE' --exclude=dev --exclude=./dev --exclude='dev/*' --exclude='./dev/*' && mkdir -p dev/pts dev/shm"
  normalize_l2s_hardlinks
  repair_usrmerge_links
}

if [ ! -f "$ROOTFS_READY_MARKER" ] || ! rootfs_is_complete; then
  report_stage EXTRACTING_ROOTFS
  ROOTFS_FINAL_DIR=$ROOTFS_DIR
  ROOTFS_STAGING_DIR="${ROOTFS_DIR}.installing"
  mkdir -p "$(dirname "$ROOTFS_FINAL_DIR")"
  rm -rf "$ROOTFS_STAGING_DIR"

  # Keep the previous rootfs intact until the staged archive has been extracted
  # and validated successfully.
  ROOTFS_DIR=$ROOTFS_STAGING_DIR
  extract_ubuntu_rootfs
  if ! rootfs_is_complete; then
    echo "Ubuntu rootfs extraction failed: missing required symlinks or shell executable (/bin/sh)."
    rm -rf "$ROOTFS_STAGING_DIR"
    exit 1
  fi

  ROOTFS_BACKUP_DIR="${ROOTFS_FINAL_DIR}.previous"
  rm -rf "$ROOTFS_BACKUP_DIR"
  if [ -d "$ROOTFS_FINAL_DIR" ]; then
    if ! mv "$ROOTFS_FINAL_DIR" "$ROOTFS_BACKUP_DIR"; then
      echo "Ubuntu rootfs installation failed: cannot preserve the previous rootfs."
      rm -rf "$ROOTFS_STAGING_DIR"
      exit 1
    fi
  fi

  if ! mv "$ROOTFS_STAGING_DIR" "$ROOTFS_FINAL_DIR"; then
    echo "Ubuntu rootfs installation failed: cannot activate staged rootfs."
    if [ -d "$ROOTFS_BACKUP_DIR" ]; then
      mv "$ROOTFS_BACKUP_DIR" "$ROOTFS_FINAL_DIR" || true
    fi
    exit 1
  fi

  ROOTFS_DIR=$ROOTFS_FINAL_DIR
  ROOTFS_READY_MARKER=$ROOTFS_DIR/.zerostudio-rootfs-ready
  report_stage ACTIVATING_ROOTFS
  if ! : > "$ROOTFS_READY_MARKER"; then
    echo "Ubuntu rootfs installation failed: cannot write readiness marker."
    rm -rf "$ROOTFS_FINAL_DIR"
    if [ -d "$ROOTFS_BACKUP_DIR" ]; then
      mv "$ROOTFS_BACKUP_DIR" "$ROOTFS_FINAL_DIR" || true
    fi
    exit 1
  fi
  if [ -d "$ROOTFS_BACKUP_DIR" ]; then
    rm -rf "$ROOTFS_BACKUP_DIR" || echo "Warning: unable to remove previous Ubuntu rootfs backup."
  fi
else
  probe_guest_bins
fi

mkdir -p "$ROOTFS_DIR/tmp" "$ROOTFS_DIR/root" "$ROOTFS_DIR/home/zerostudio" "$ROOTFS_DIR/proc" "$ROOTFS_DIR/sys" "$ROOTFS_DIR/dev" "$TERMIX_PREFIX/tmp" 2>/dev/null || true
DEV_ENV_DIR="$TERMIX_PREFIX/dev-environment"

chmod 1777 "$ROOTFS_DIR/tmp" 2>/dev/null || true

# Replace resolver/hosts symlinks before writing so host absolute paths are never followed.
[ -L "$ROOTFS_DIR/etc/resolv.conf" ] && rm -f "$ROOTFS_DIR/etc/resolv.conf"
[ -L "$ROOTFS_DIR/etc/hosts" ] && rm -f "$ROOTFS_DIR/etc/hosts"
cat > "$ROOTFS_DIR/etc/resolv.conf" <<DNS
nameserver 1.1.1.1
nameserver 8.8.8.8
DNS
printf '%s\n' "ZeroStudio" > "$ROOTFS_DIR/etc/hostname" 2>/dev/null || true
cat > "$ROOTFS_DIR/etc/hosts" <<HOSTS
127.0.# Rootfs activation and APT preparation are part of installation, not an optional
# post-install toolchain step. The marker is written only after apt and runtime
# validation complete successfully, so an interrupted run can safely resume.
if [ "${TERMIX_BOOTSTRAP_APT:-0}" = "1" ]; then
  bootstrap_apt_rootfs
fi
report_stage REGISTERING_ENVIRONMENT
if [ "${TERMIX_ENSURE_TOOLCHAIN_PREREQUISITES:-0}" = "1" ]; then
  ensure_toolchain_prerequisites
fi

# Shared ZeroStudio development toolchain; kept outside individual distro rootfs.
DEV_ENV_DIR="$TERMIX_PREFIX/dev-environment"
mkdir -p "$DEV_ENV_DIR/bin" "$DEV_ENV_DIR/android-sdk" "$DEV_ENV_DIR/sdkman" "$DEV_ENV_DIR/rustup" "$DEV_ENV_DIR/cargo" "$DEV_ENV_DIR/env.d"

# Do not overwrite the user-managed activation file on subsequent launches.
if [ ! -f "$DEV_ENV_DIR/activate.sh" ]; then
  cat > "$DEV_ENV_DIR/activate.sh" <<'DEVENV'
# Shared development environment mounted by ZeroStudio at /opt/zerostudio.
export ZEROSTUDIO_DEV_HOME=/opt/zerostudio
export ANDROID_HOME="${ANDROID_HOME:-/opt/zerostudio/android-sdk}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
export SDKMAN_DIR="${SDKMAN_DIR:-/opt/zerostudio/sdkman}"
export CARGO_HOME="${CARGO_HOME:-/opt/zerostudio/cargo}"
export RUSTUP_HOME="${RUSTUP_HOME:-/opt/zerostudio/rustup}"
[ -d "$ANDROID_HOME/cmdline-tools/latest/bin" ] && PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
[ -d "$ANDROID_HOME/platform-tools" ] && PATH="$ANDROID_HOME/platform-tools:$PATH"
[ -d "$CARGO_HOME/bin" ] && PATH="$CARGO_HOME/bin:$PATH"
[ -d /opt/zerostudio/bin ] && PATH="/opt/zerostudio/bin:$PATH"
export PATH
if [ -d /opt/zerostudio/env.d ]; then
  for env_file in /opt/zerostudio/env.d/*.sh; do
    [ -f "$env_file" ] && . "$env_file"
  done
fi
DEVENV
fi
# Migrate only the generated activation file's legacy JDK/Gradle defaults.
# SDKMAN is now the sole owner of Java/Kotlin/Maven/Gradle installations.
if [ -f "$DEV_ENV_DIR/activate.sh" ]; then
  sed -i '/JAVA_HOME/d; /GRADLE_USER_HOME/d; /\/gradle\/current\/bin/d' "$DEV_ENV_DIR/activate.sh"
  grep -q '^export SDKMAN_DIR=' "$DEV_ENV_DIR/activate.sh" ||
    printf '%s\n' 'export SDKMAN_DIR="${SDKMAN_DIR:-/opt/zerostudio/sdkman}"' >> "$DEV_ENV_DIR/activate.sh"
  rmdir "$DEV_ENV_DIR/jdk" "$DEV_ENV_DIR/gradle" 2>/dev/null || true
fi

# The installer invokes this script in install-only mode after extraction.
# Do not start a foreground interactive shell while preparing the RootFS.
if [ "${TERMIX_INSTALL_ONLY:-0}" = "1" ]; then
  echo "Ubuntu rootfs is installed and ready: $ROOTFS_DIR"
  exit 0
fi

ARGS="--kill-on-exit"
ARGS="$ARGS -w ${TERMIX_ROOTFS_HOME:-/root}"

for system_mnt in /apex /odm /product /system /system_ext /vendor \
 /linkerconfig/ld.config.txt \
 /linkerconfig/com.android.art/ld.config.txt \
 /plat_property_contexts /property_contexts; do
  if [ -e "$system_mnt" ]; then
    system_mnt=$(realpath "$system_mnt")
    ARGS="$ARGS -b ${system_mnt}"
  fi
done
unset system_mnt

ARGS="$ARGS -b /sdcard"
ARGS="$ARGS -b /storage"
ARGS="$ARGS -b /dev"
ARGS="$ARGS -b /data"
ARGS="$ARGS -b /dev/urandom:/dev/random"
ARGS="$ARGS -b /proc"
ARGS="$ARGS -b /sys"
ARGS="$ARGS -b $TERMIX_PREFIX"
ARGS="$ARGS -b $DEV_ENV_DIR:/opt/zerostudio"
ARGS="$ARGS -b $ROOTFS_DIR/tmp:/dev/shm"

if [ -e "/proc/self/fd" ]; then ARGS="$ARGS -b /proc/self/fd:/dev/fd"; fi
if [ -e "/proc/self/fd/0" ]; then ARGS="$ARGS -b /proc/self/fd/0:/dev/stdin"; fi
if [ -e "/proc/self/fd/1" ]; then ARGS="$ARGS -b /proc/self/fd/1:/dev/stdout"; fi
if [ -e "/proc/self/fd/2" ]; then ARGS="$ARGS -b /proc/self/fd/2:/dev/stderr"; fi

ARGS="$ARGS -r $ROOTFS_DIR"

# Apply the session Environment after Ubuntu/Debian login profile defaults.
mkdir -p "$ROOTFS_DIR/etc/profile.d"
printf '%s\n' 'if [ -n "${TERMIX_ENV_FILE:-}" ] && [ -f "$TERMIX_ENV_FILE" ]; then' '  . "$TERMIX_ENV_FILE"' 'fi' > "$ROOTFS_DIR/etc/profile.d/zerostudio-environment.sh"
if [ "${TERMIX_ROOTFS_ROOT:-1}" = "1" ]; then ARGS="$ARGS -0"; fi
ARGS="$ARGS --link2symlink"
ARGS="$ARGS --sysvipc"
ARGS="$ARGS -L"

export HOME=/root
export TERM=${TERM:-xterm-256color}
export LANG=C.UTF-8
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

# Start through the guest shell instead of /usr/bin/env. Ubuntu 25.10+ may ship
# coreutils as hardlinked multicall applets; after link2symlink extraction, env can
# reject the .l2s.* backing name even though the rootfs is otherwise usable.
if [ "${TERMIX_ROOTFS_RUNTIME:-proot}" = "proroot" ]; then
  # Use only proroot's documented CLI options; unsupported PRoot-only switches
  # such as --sysvipc, -E and --kill-on-exit are intentionally omitted.
  unset LD_LIBRARY_PATH
  PROROOT_ROOT_ARGS=""
  if [ "${TERMIX_ROOTFS_ROOT:-1}" = "1" ]; then PROROOT_ROOT_ARGS="-0"; fi
  exec "$PROROOT_BIN" -r "$ROOTFS_DIR" -w "${TERMIX_ROOTFS_HOME:-/root}" $PROROOT_ROOT_ARGS --link2symlink \
    -b /dev -b /proc -b /sys -b /data -b /sdcard -b /storage \
    -b "$TERMIX_PREFIX" -b "$DEV_ENV_DIR:/opt/zerostudio" \
    -b "$ROOTFS_DIR/tmp:/dev/shm" \
    -b /proc/self/fd:/dev/fd \
    "$GUEST_SH" -lc 'unset LD_LIBRARY_PATH; export HOME="${TERMIX_ROOTFS_HOME:-/root}" TERM="${TERM:-xterm-256color}" LANG="${LANG:-C.UTF-8}" PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin; mkdir -p "$HOME" 2>/dev/null || true; cd "$HOME" 2>/dev/null || cd /; if [ -f /opt/zerostudio/activate.sh ]; then . /opt/zerostudio/activate.sh; fi; if [ -n "${TERMIX_ENV_FILE:-}" ] && [ -f "$TERMIX_ENV_FILE" ]; then . "$TERMIX_ENV_FILE"; fi; if [ -n "${TERMIX_ROOTFS_COMMAND:-}" ]; then echo "[ZeroStudio] Running onboarding command"; if /bin/bash -lc "$TERMIX_ROOTFS_COMMAND"; then echo "[ZeroStudio] Onboarding command completed"; else _zs_status=$?; echo "[ZeroStudio] Onboarding command failed with status $_zs_status" >&2; exit "$_zs_status"; fi; unset TERMIX_ROOTFS_COMMAND; fi; if [ -n "${TERMIX_SHELL:-}" ] && [ -x "$TERMIX_SHELL" ]; then exec "$TERMIX_SHELL" -l; elif [ -x /bin/bash ]; then exec /bin/bash -l; elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l; else exec /bin/sh -l; fi'
fi
exec "$LINKER" "$PROOT_BIN" $ARGS "$GUEST_SH" -lc 'export HOME="${TERMIX_ROOTFS_HOME:-/root}" TERM="${TERM:-xterm-256color}" LANG="${LANG:-C.UTF-8}" PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin; mkdir -p "$HOME" 2>/dev/null || true; cd "$HOME" 2>/dev/null || cd /; if [ -f /opt/zerostudio/activate.sh ]; then . /opt/zerostudio/activate.sh; fi; if [ -n "${TERMIX_ENV_FILE:-}" ] && [ -f "$TERMIX_ENV_FILE" ]; then . "$TERMIX_ENV_FILE"; fi; if [ -n "${TERMIX_ROOTFS_COMMAND:-}" ]; then echo "[ZeroStudio] Running onboarding command"; if /bin/bash -lc "$TERMIX_ROOTFS_COMMAND"; then echo "[ZeroStudio] Onboarding command completed"; else _zs_status=$?; echo "[ZeroStudio] Onboarding command failed with status $_zs_status" >&2; exit "$_zs_status"; fi; unset TERMIX_ROOTFS_COMMAND; fi; if [ -n "${TERMIX_SHELL:-}" ] && [ -x "$TERMIX_SHELL" ]; then exec "$TERMIX_SHELL" -l; elif [ -x /bin/bash ]; then exec /bin/bash -l; elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l; else exec /bin/sh -l; fi'
