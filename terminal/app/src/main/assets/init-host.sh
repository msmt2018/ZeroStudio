ALPINE_DIR=$TERMIX_PREFIX/local/alpine

resolve_guest_hostname() {
    if [ -r "$ALPINE_DIR/etc/hostname" ]; then
        IFS= read -r guest_name < "$ALPINE_DIR/etc/hostname" || true
        guest_name=${guest_name%%[[:space:]]*}
        if [ -n "$guest_name" ]; then
            printf '%s' "$guest_name"
            return 0
        fi
    fi

    printf '%s' "alpine"
}

GUEST_HOSTNAME=$(resolve_guest_hostname)

mkdir -p $ALPINE_DIR

if [ -z "$(ls -A "$ALPINE_DIR" | grep -vE '^(root|tmp)$')" ]; then
    tar -xf "$TERMIX_PREFIX/files/alpine.tar.gz" -C "$ALPINE_DIR"
fi

[ ! -e "$TERMIX_PREFIX/local/bin/proot" ] && cp "$TERMIX_PREFIX/files/proot" "$TERMIX_PREFIX/local/bin"

for sofile in "$TERMIX_PREFIX/files/"*.so.2; do
    dest="$TERMIX_PREFIX/local/lib/$(basename "$sofile")"
    [ ! -e "$dest" ] && cp "$sofile" "$dest"
done


ARGS="--kill-on-exit"
ARGS="$ARGS -w /"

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
ARGS="$ARGS -b $TERMIX_PREFIX"
ARGS="$ARGS -b $TERMIX_PREFIX/dev-environment:/opt/zerostudio"
ARGS="$ARGS -b $TERMIX_PREFIX/local/stat:/proc/stat"
ARGS="$ARGS -b $TERMIX_PREFIX/local/vmstat:/proc/vmstat"

if [ -e "/proc/self/fd" ]; then
  ARGS="$ARGS -b /proc/self/fd:/dev/fd"
fi

if [ -e "/proc/self/fd/0" ]; then
  ARGS="$ARGS -b /proc/self/fd/0:/dev/stdin"
fi

if [ -e "/proc/self/fd/1" ]; then
  ARGS="$ARGS -b /proc/self/fd/1:/dev/stdout"
fi

if [ -e "/proc/self/fd/2" ]; then
  ARGS="$ARGS -b /proc/self/fd/2:/dev/stderr"
fi


ARGS="$ARGS -b $PREFIX"
ARGS="$ARGS -b $PREFIX/dev-environment:/opt/zerostudio"
ARGS="$ARGS -b /sys"

if [ ! -d "$TERMIX_PREFIX/local/alpine/tmp" ]; then
 mkdir -p "$TERMIX_PREFIX/local/alpine/tmp"
 chmod 1777 "$TERMIX_PREFIX/local/alpine/tmp"
fi
ARGS="$ARGS -b $TERMIX_PREFIX/local/alpine/tmp:/dev/shm"

ARGS="$ARGS -r $TERMIX_PREFIX/local/alpine"
ARGS="$ARGS -0"
ARGS="$ARGS --link2symlink"
ARGS="$ARGS --sysvipc"
ARGS="$ARGS -L"

export TERMIX_GUEST_HOSTNAME="$GUEST_HOSTNAME"

exec "$LINKER" "$TERMIX_PREFIX/local/bin/proot" $ARGS env TERMIX_GUEST_HOSTNAME="$TERMIX_GUEST_HOSTNAME" sh "$TERMIX_PREFIX/local/bin/init" "$@"
