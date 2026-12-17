#!/system/bin/sh
set -eu

# Debian-specific entrypoint for the shared glibc/PRoot runtime.
export TERMIX_ROOTFS_DISTRIBUTION=debian
SCRIPT_DIR=${0%/*}
[ "$SCRIPT_DIR" = "$0" ] && SCRIPT_DIR=.
exec "$SCRIPT_DIR/init-glibc-host" "$@"
