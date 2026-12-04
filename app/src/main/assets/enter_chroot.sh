#!/system/bin/sh
# Linux KernelSU chroot entrypoint for Omalauncher.
set -e

ROOTFS=$1
TMP_DIR=$2
RUNTIME_DIR=$3
APP_GID=$4
STORAGE_DIR=$5
CJK_FONT=$6
DATA_BINDS=$7
GUEST_SCRIPT=$8

is_mounted() {
  grep -Fq " $1 " /proc/mounts 2>/dev/null
}

bind_dir() {
  src=$1
  dst=$2
  [ -d "$src" ] || mkdir -p "$src"
  [ -d "$dst" ] || mkdir -p "$dst"
  if [ -n "$APP_GID" ] && [ "$APP_GID" != "0" ]; then
    chgrp "$APP_GID" "$src" 2>/dev/null || true
    chmod g+rws "$src" 2>/dev/null || true
  fi
  if ! is_mounted "$dst"; then
    mount --bind "$src" "$dst"
  fi
}

mount -o remount,suid,dev,exec /data 2>/dev/null || true

mkdir -p "$ROOTFS/proc" "$ROOTFS/sys" "$ROOTFS/dev" "$ROOTFS/dev/pts" "$ROOTFS/dev/shm" "$ROOTFS/tmp" "$ROOTFS/run/user/0"

is_mounted "$ROOTFS/proc" || mount -t proc proc "$ROOTFS/proc"
is_mounted "$ROOTFS/sys" || mount -t sysfs sysfs "$ROOTFS/sys"
is_mounted "$ROOTFS/dev" || mount --bind /dev "$ROOTFS/dev"
is_mounted "$ROOTFS/dev/pts" || mount -t devpts -o rw,nosuid,noexec,gid=5,mode=620,ptmxmode=000 devpts "$ROOTFS/dev/pts"

bind_dir "$TMP_DIR" "$ROOTFS/tmp"
bind_dir "$TMP_DIR" "$ROOTFS/dev/shm"
bind_dir "$RUNTIME_DIR" "$ROOTFS/run/user/0"

if [ -n "$STORAGE_DIR" ] && [ -d "$STORAGE_DIR" ]; then
  mkdir -p "$ROOTFS/sdcard"
  is_mounted "$ROOTFS/sdcard" || mount --bind "$STORAGE_DIR" "$ROOTFS/sdcard"
fi

if [ -n "$CJK_FONT" ] && [ -f "$CJK_FONT" ]; then
  dst_font="$ROOTFS/usr/share/fonts/android/NotoSansCJK-Regular.ttc"
  mkdir -p "$(dirname "$dst_font")"
  [ -f "$dst_font" ] || touch "$dst_font"
  is_mounted "$dst_font" || mount --bind "$CJK_FONT" "$dst_font"
fi

if [ -n "$DATA_BINDS" ]; then
  old_ifs=$IFS
  IFS='
'
  for pair in $DATA_BINDS; do
    [ -n "$pair" ] || continue
    host_path=${pair%%:*}
    guest_path=${pair#*:}
    [ -n "$host_path" ] && [ -n "$guest_path" ] || continue
    bind_dir "$host_path" "$ROOTFS$guest_path"
  done
  IFS=$old_ifs
fi

umask 0002
set -- \
  HOME="/root" \
  USER="root" \
  LANG="C.UTF-8" \
  TZ="${OMALAUNCHER_TZ:-UTC}" \
  TERM="xterm-256color" \
  PATH="/usr/local/sbin:/usr/local/bin:/usr/bin:/usr/sbin:/root/.local/bin:/root/.local/share/mise/shims" \
  MISE_NPM_PACKAGE_MANAGER="npm" \
  DISABLE_AUTOUPDATER="1" \
  OPENCODE_DISABLE_AUTOUPDATE="1" \
  GROK_DISABLE_AUTOUPDATER="1" \
  BROWSER="xdg-open" \
  EDITOR="${OMALAUNCHER_EDITOR:-omarchy-edit}" \
  VISUAL="${OMALAUNCHER_EDITOR:-omarchy-edit}" \
  XDG_RUNTIME_DIR="/run/user/0" \
  DBUS_SESSION_BUS_ADDRESS="${OMALAUNCHER_DBUS:-unix:path=/run/user/0/bus}" \
  WAYLAND_DISPLAY="${OMALAUNCHER_WAYLAND:-wayland-0}" \
  XDG_SESSION_TYPE="wayland" \
  GDK_BACKEND="wayland" \
  QT_QPA_PLATFORM="wayland" \
  MOZ_ENABLE_WAYLAND="1" \
  SDL_VIDEODRIVER="wayland" \
  OMALAUNCHER_ROOT="ksu"

if [ -n "${OMALAUNCHER_GRAPHICS_ENV:-}" ]; then
  old_ifs=$IFS
  IFS='
'
  for kv in $OMALAUNCHER_GRAPHICS_ENV; do
    [ -n "$kv" ] && set -- "$@" "$kv"
  done
  IFS=$old_ifs
fi

exec chroot "$ROOTFS" /usr/bin/env -i "$@" /bin/sh -c "cd /root && $GUEST_SCRIPT"
