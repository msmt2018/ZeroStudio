#!/system/bin/sh
set -e

ROOTFS_ID=${TERMIX_ROOTFS_ID:-debian-bookworm-aarch64}
ROOTFS_DIR=$PREFIX/files/LinuxSystem/$ROOTFS_ID
PROOT_BIN=$PREFIX/local/bin/proot
LIB_DIR=$PREFIX/local/lib
LINKER=${LINKER:-/system/bin/linker}
[ -f /system/bin/linker64 ] && LINKER=/system/bin/linker64

if [ ! -f "$ROOTFS_DIR/.zerostudio-rootfs-ready" ] || [ ! -x "$ROOTFS_DIR/bin/sh" ] && [ ! -x "$ROOTFS_DIR/usr/bin/sh" ]; then
    echo "Debian rootfs is not installed or is incomplete: $ROOTFS_DIR"
    exit 1
fi
[ -x "$PROOT_BIN" ] || { echo "Missing PRoot runtime: $PROOT_BIN"; exit 1; }
mkdir -p "$LIB_DIR" "$ROOTFS_DIR/tmp" "$ROOTFS_DIR/root"
chmod 1777 "$ROOTFS_DIR/tmp" 2>/dev/null || true

for sofile in "$PREFIX/files/"*.so.2; do
    [ -e "$sofile" ] || continue
    cp -f "$sofile" "$LIB_DIR/$(basename "$sofile")"
done

GUEST_SH=/bin/sh
[ -x "$ROOTFS_DIR$GUEST_SH" ] || GUEST_SH=/usr/bin/sh
ARGS="--kill-on-exit -w /root"
for system_mnt in /apex /odm /product /system /system_ext /vendor \
 /linkerconfig/ld.config.txt /linkerconfig/com.android.art/ld.config.txt \
 /plat_property_contexts /property_contexts; do
    if [ -e "$system_mnt" ]; then
        system_mnt=$(realpath "$system_mnt")
        ARGS="$ARGS -b $system_mnt"
    fi
done
ARGS="$ARGS -b /sdcard -b /storage -b /dev -b /data -b /sys -b /proc"
ARGS="$ARGS -b /dev/urandom:/dev/random"
ARGS="$ARGS -b $PREFIX"
ARGS="$ARGS -b $PREFIX/dev-environment:/opt/zerostudio"
ARGS="$ARGS -b $ROOTFS_DIR/tmp:/dev/shm"
ARGS="$ARGS -r $ROOTFS_DIR -0 --link2symlink --sysvipc -L"

export TERMIX_PROOT_ARGS="$ARGS"
export TERMIX_GUEST_SH="$GUEST_SH"
export TERMIX_ROOTFS_DIR="$ROOTFS_DIR"
export TERMIX_PROOT_BIN="$PROOT_BIN"
export TERMIX_LINKER="$LINKER"
export TERMIX_LIB_DIR="$LIB_DIR"

# su -p retains the per-session TERMIX_ENV_FILE and PRoot runtime configuration.
exec su -p -c '
    mkdir -p "$PROOT_TMP_DIR"
    export LD_LIBRARY_PATH="$TERMIX_LIB_DIR"
    export HOME=/root TERM=${TERM:-xterm-256color} LANG=${LANG:-C.UTF-8}
    exec "$TERMIX_LINKER" "$TERMIX_PROOT_BIN" $TERMIX_PROOT_ARGS "$TERMIX_GUEST_SH" -lc '"'"'
        export HOME=/root TMPDIR=/tmp
        unset LD_LIBRARY_PATH
        cd /root 2>/dev/null || cd /
        if [ -n "${TERMIX_ENV_FILE:-}" ] && [ -f "$TERMIX_ENV_FILE" ]; then . "$TERMIX_ENV_FILE"; fi
        if [ -f /opt/zerostudio/run-rootfs-command.sh ]; then . /opt/zerostudio/run-rootfs-command.sh; fi
        if [ -n "${TERMIX_SHELL:-}" ] && [ "$(basename "$TERMIX_SHELL")" = bash ] && [ -s /opt/zerostudio/bashrc ]; then exec "$TERMIX_SHELL" --rcfile /opt/zerostudio/bashrc -i; fi
        if [ -n "${TERMIX_SHELL:-}" ] && [ -x "$TERMIX_SHELL" ]; then
            exec "$TERMIX_SHELL" -i
        elif [ -x /bin/bash ]; then
            exec /bin/bash -i
        else
            exec /bin/sh -i
        fi
    '"'"'
'
