#!/system/bin/sh
set -eu

# Debian has a distinct Terminal dispatch entry point but shares the
# hardened glibc/PRoot runtime and os-release-driven bootstrap engine.
export TERMIX_ROOTFS_DISTRIBUTION=debian
SCRIPT_DIR=${0%/*}
[ "$SCRIPT_DIR" = "$0" ] && SCRIPT_DIR=.
exec "$SCRIPT_DIR/init-ubuntu-host" "$@"
