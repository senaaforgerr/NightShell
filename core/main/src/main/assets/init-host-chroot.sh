#!/bin/sh
SU="/system/bin/su"
UBUNTU_DIR=$PREFIX/local/ubuntu

if [ ! -f "$UBUNTU_DIR/etc/os-release" ]; then
    echo "NightShell: Ubuntu rootfs is missing. Open NightShell and finish setup."
    exit 1
fi

for dir in dev proc sys tmp root; do
    if [ ! -d "$UBUNTU_DIR/$dir" ]; then
        mkdir -p "$UBUNTU_DIR/$dir"
    fi
done
chmod 1777 "$UBUNTU_DIR/tmp" 2>/dev/null

MOUNTS=""

mnt_bind() {
    src="$1"
    dst="$UBUNTU_DIR${2:-$1}"
    if [ -e "$src" ] && [ ! -e "$dst" ]; then
        mkdir -p "$(dirname "$dst")" 2>/dev/null
        if [ -d "$src" ]; then
            $SU -c "mkdir -p '$dst'"
        else
            $SU -c "touch '$dst'"
        fi
    fi
    if [ -e "$src" ]; then
        $SU -c "mount --bind '$src' '$dst'" 2>/dev/null
        MOUNTS="$MOUNTS $dst"
    fi
}

for system_mnt in /apex /odm /product /system /system_ext /vendor \
 /linkerconfig/ld.config.txt \
 /linkerconfig/com.android.art/ld.config.txt \
 /plat_property_contexts /property_contexts; do
    if [ -e "$system_mnt" ]; then
        system_mnt=$(realpath "$system_mnt")
        mnt_bind "$system_mnt"
    fi
done
unset system_mnt

mnt_bind /sdcard
mnt_bind /storage
mnt_bind /dev
mnt_bind /data
mnt_bind /proc
mnt_bind /sys
mnt_bind /dev/urandom /dev/random
mnt_bind $PREFIX

if [ -e "/proc/self/fd" ]; then mnt_bind /proc/self/fd /dev/fd; fi
if [ -e "/proc/self/fd/0" ]; then mnt_bind /proc/self/fd/0 /dev/stdin; fi
if [ -e "/proc/self/fd/1" ]; then mnt_bind /proc/self/fd/1 /dev/stdout; fi
if [ -e "/proc/self/fd/2" ]; then mnt_bind /proc/self/fd/2 /dev/stderr; fi

mnt_bind "$UBUNTU_DIR/tmp" /dev/shm

cleanup() {
    for m in $MOUNTS; do
        $SU -c "umount -l '$m'" 2>/dev/null
    done
}
trap cleanup EXIT INT TERM

$SU -c "'$CHROOT' '$UBUNTU_DIR' /usr/bin/env -i HOME=/root PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin LANG=C.UTF-8 TERM=xterm-256color RETERM_LOGIN_SHELL=${RETERM_LOGIN_SHELL:-0} sh '$PREFIX/local/bin/init' $*"
cleanup
