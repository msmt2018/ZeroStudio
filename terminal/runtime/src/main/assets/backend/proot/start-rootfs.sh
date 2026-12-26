#!/system/bin/sh
set -eu

: "${TERMIX_PREFIX:?TERMIX_PREFIX is required}"
: "${TERMIX_ROOTFS_ID:?TERMIX_ROOTFS_ID is required}"
: "${NATIVE_LIB_DIR:?NATIVE_LIB_DIR is required}"

ROOTFS_DIR="$TERMIX_PREFIX/files/LinuxSystem/$TERMIX_ROOTFS_ID"
PROOT_BIN="$NATIVE_LIB_DIR/libproot.so"
PROOT_LOADER="${PROOT_LOADER:-$NATIVE_LIB_DIR/libloader.so}"
LINKER=/system/bin/linker
[ -x /system/bin/linker64 ] && LINKER=/system/bin/linker64
DEV_ENV_DIR="$TERMIX_PREFIX/dev-environment"
LIB_DIR="$TERMIX_PREFIX/local/lib"

[ -d "$ROOTFS_DIR" ] || { echo "Registered Rootfs directory is missing: $ROOTFS_DIR" >&2; exit 120; }
[ -r "$PROOT_BIN" ] || { echo "Bundled terminal:proot is missing: $PROOT_BIN" >&2; exit 121; }
[ -x "$PROOT_LOADER" ] || { echo "Bundled PRoot loader is missing: $PROOT_LOADER" >&2; exit 122; }
[ -x "$LINKER" ] || { echo "Android system linker is unavailable: $LINKER" >&2; exit 123; }

mkdir -p "$ROOTFS_DIR/tmp" "$ROOTFS_DIR/dev/shm" "$ROOTFS_DIR/etc/profile.d" "$TERMIX_PREFIX/tmp" "$LIB_DIR"
mkdir -p "$DEV_ENV_DIR"
export PROOT_TMP_DIR="${PROOT_TMP_DIR:-$TERMIX_PREFIX/tmp/proot-$TERMIX_ROOTFS_ID}"
mkdir -p "$PROOT_TMP_DIR"

for sofile in "$TERMIX_PREFIX/files/"*.so.2; do
  [ -e "$sofile" ] || continue
  cp -f "$sofile" "$LIB_DIR/$(basename "$sofile")"
done

GUEST_SH="${TERMIX_SHELL:-/bin/bash}"
[ -x "$ROOTFS_DIR$GUEST_SH" ] || GUEST_SH=/usr/bin/bash
[ -x "$ROOTFS_DIR$GUEST_SH" ] || GUEST_SH=/bin/sh
[ -x "$ROOTFS_DIR$GUEST_SH" ] || GUEST_SH=/usr/bin/sh
[ -x "$ROOTFS_DIR$GUEST_SH" ] || { echo "No executable guest shell exists in Rootfs" >&2; exit 124; }

printf '%s\n' 'if [ -n "${TERMIX_ENV_FILE:-}" ] && [ -f "$TERMIX_ENV_FILE" ]; then' '  . "$TERMIX_ENV_FILE"' 'fi' > "$ROOTFS_DIR/etc/profile.d/zerostudio-environment.sh"

set -- --kill-on-exit -w "${TERMIX_ROOTFS_HOME:-/root}"

for system_mnt in /apex /odm /product /system /system_ext /vendor \
  /linkerconfig/ld.config.txt /linkerconfig/com.android.art/ld.config.txt \
  /plat_property_contexts /property_contexts; do
  if [ -e "$system_mnt" ]; then
    set -- "$@" -b "$system_mnt"
  fi
done

for host_path in /sdcard /storage /dev /data /proc /sys; do
  [ ! -e "$host_path" ] || set -- "$@" -b "$host_path"
done
set -- "$@" -b /dev/urandom:/dev/random
set -- "$@" -b "$TERMIX_PREFIX"
[ ! -d "$DEV_ENV_DIR" ] || set -- "$@" -b "$DEV_ENV_DIR:/opt/zerostudio"
set -- "$@" -b "$ROOTFS_DIR/tmp:/dev/shm"

if [ -e /proc/self/fd ]; then set -- "$@" -b /proc/self/fd:/dev/fd; fi
if [ -e /proc/self/fd/0 ]; then set -- "$@" -b /proc/self/fd/0:/dev/stdin; fi
if [ -e /proc/self/fd/1 ]; then set -- "$@" -b /proc/self/fd/1:/dev/stdout; fi
if [ -e /proc/self/fd/2 ]; then set -- "$@" -b /proc/self/fd/2:/dev/stderr; fi

set -- "$@" -r "$ROOTFS_DIR"
[ "${TERMIX_ROOTFS_ROOT:-1}" != "1" ] || set -- "$@" -0
set -- "$@" --link2symlink --sysvipc -L

unset LD_LIBRARY_PATH
export HOME=/root
export TERM="${TERM:-xterm-256color}"
export LANG="${LANG:-C.UTF-8}"
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

exec "$LINKER" "$PROOT_BIN" "$@" "$GUEST_SH" -lc '
export HOME="${TERMIX_ROOTFS_HOME:-/root}" TERM="${TERM:-xterm-256color}" LANG="${LANG:-C.UTF-8}" PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
mkdir -p "$HOME" 2>/dev/null || true
cd "$HOME" 2>/dev/null || cd /
if [ -f /opt/zerostudio/activate.sh ]; then . /opt/zerostudio/activate.sh; fi
if [ -n "${TERMIX_ENV_FILE:-}" ] && [ -f "$TERMIX_ENV_FILE" ]; then . "$TERMIX_ENV_FILE"; fi
if [ -n "${TERMIX_ROOTFS_COMMAND:-}" ]; then
  echo "[ZeroStudio] Running onboarding command"
  if /bin/bash -lc "$TERMIX_ROOTFS_COMMAND"; then
    echo "[ZeroStudio] Onboarding command completed"
  else
    _zs_status=$?
    echo "[ZeroStudio] Onboarding command failed with status $_zs_status" >&2
    exit "$_zs_status"
  fi
  unset TERMIX_ROOTFS_COMMAND
fi
if [ -n "${TERMIX_SHELL:-}" ] && [ -x "$TERMIX_SHELL" ]; then exec "$TERMIX_SHELL" -l
elif [ -x /bin/bash ]; then exec /bin/bash -l
elif [ -x /usr/bin/bash ]; then exec /usr/bin/bash -l
else exec /bin/sh -l
fi'
