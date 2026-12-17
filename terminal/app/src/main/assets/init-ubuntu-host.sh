#!/system/bin/sh
set -eu

# Ubuntu-specific entrypoint for the shared glibc/PRoot runtime.
export TERMIX_ROOTFS_DISTRIBUTION=ubuntu
SCRIPT_DIR=${0%/*}
[ "$SCRIPT_DIR" = "$0" ] && SCRIPT_DIR=.
exec "$SCRIPT_DIR/init-glibc-host" "$@"
