#!/system/bin/sh
set -eu

: "${TERMIX_PREFIX:?TERMIX_PREFIX is required}"
: "${TERMIX_ROOTFS_ID:?TERMIX_ROOTFS_ID is required}"

ROOTFS_DIR="$TERMIX_PREFIX/files/LinuxSystem/$TERMIX_ROOTFS_ID"
PROROOT_BIN="$TERMIX_PREFIX/files/runtime/proroot/v1.2.8/libproroot.so"
DEV_ENV_DIR="$TERMIX_PREFIX/dev-environment"

[ -d "$ROOTFS_DIR" ] || { echo "Registered Rootfs directory is missing: $ROOTFS_DIR" >&2; exit 120; }
[ -x "$PROROOT_BIN" ] || { echo "Selected PRORoot runtime is not installed: $PROROOT_BIN" >&2; exit 121; }

mkdir -p "$ROOTFS_DIR/tmp" "$ROOTFS_DIR/dev/shm" "$ROOTFS_DIR/etc/profile.d" "$TERMIX_PREFIX/tmp"
export PROROOT_TMP_DIR="${PROROOT_TMP_DIR:-$TERMIX_PREFIX/tmp/proroot-$TERMIX_ROOTFS_ID}"
mkdir -p "$PROROOT_TMP_DIR"

GUEST_SH="${TERMIX_SHELL:-/bin/bash}"
[ -x "$ROOTFS_DIR$GUEST_SH" ] || GUEST_SH=/usr/bin/bash
[ -x "$ROOTFS_DIR$GUEST_SH" ] || GUEST_SH=/bin/sh
[ -x "$ROOTFS_DIR$GUEST_SH" ] || GUEST_SH=/usr/bin/sh
[ -x "$ROOTFS_DIR$GUEST_SH" ] || { echo "No executable guest shell exists in Rootfs" >&2; exit 124; }

printf '%s\n' 'if [ -n "${TERMIX_ENV_FILE:-}" ] && [ -f "$TERMIX_ENV_FILE" ]; then' '  . "$TERMIX_ENV_FILE"' 'fi' > "$ROOTFS_DIR/etc/profile.d/zerostudio-environment.sh"

set -- -r "$ROOTFS_DIR" -w "${TERMIX_ROOTFS_HOME:-/root}"
[ "${TERMIX_ROOTFS_ROOT:-1}" != "1" ] || set -- "$@" -0
set -- "$@" --link2symlink
for host_path in /dev /proc /sys /data /sdcard /storage; do
  [ ! -e "$host_path" ] || set -- "$@" -b "$host_path"
done
set -- "$@" -b "$TERMIX_PREFIX"
[ ! -d "$DEV_ENV_DIR" ] || set -- "$@" -b "$DEV_ENV_DIR:/opt/zerostudio"
set -- "$@" -b "$ROOTFS_DIR/tmp:/dev/shm"
[ ! -e /proc/self/fd ] || set -- "$@" -b /proc/self/fd:/dev/fd

unset LD_LIBRARY_PATH
export HOME="${TERMIX_ROOTFS_HOME:-/root}"
export TERM="${TERM:-xterm-256color}"
export LANG="${LANG:-C.UTF-8}"
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

exec "$PROROOT_BIN" "$@" "$GUEST_SH" -lc '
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
