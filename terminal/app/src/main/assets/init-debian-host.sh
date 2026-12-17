#!/system/bin/sh
set -eu

# Debian uses the same hardened glibc/PRoot engine as Ubuntu, but has its
# own explicit entry point so distribution dispatch is visible and testable.
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
exec "$SCRIPT_DIR/init-ubuntu-host" "$@"
