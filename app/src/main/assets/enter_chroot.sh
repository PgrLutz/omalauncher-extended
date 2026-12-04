#!/system/bin/sh
# Linux KernelSU chroot entrypoint for Omalauncher.
set -e

ROOTFS=$(realpath "$1" 2>/dev/null || printf '%s' "$1")
TMP_DIR=$(realpath "$2" 2>/dev/null || printf '%s' "$2")
RUNTIME_DIR=$(realpath "$3" 2>/dev/null || printf '%s' "$3")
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
  fix_perms=$3
  [ -d "$src" ] || mkdir -p "$src"
  [ -d "$dst" ] || mkdir -p "$dst"
  if [ "$fix_perms" = "1" ] && [ -n "$APP_GID" ] && [ "$APP_GID" != "0" ]; then
    chgrp "$APP_GID" "$src" 2>/dev/null || true
    chmod g+rws "$src" 2>/dev/null || true
  fi
  if ! is_mounted "$dst"; then
    mount --bind "$src" "$dst"
  fi
}

if [ ! -e "$ROOTFS/proc/self" ] || ! is_mounted "$ROOTFS/run/user/0" || ! is_mounted "$ROOTFS/dev/pts"; then
  mkdir -p "$ROOTFS/proc" "$ROOTFS/sys" "$ROOTFS/dev" "$ROOTFS/dev/pts" "$ROOTFS/dev/shm" "$ROOTFS/tmp" "$ROOTFS/run/user/0"

  is_mounted "$ROOTFS/proc" || mount -t proc proc "$ROOTFS/proc"
  is_mounted "$ROOTFS/sys" || mount -t sysfs sysfs "$ROOTFS/sys"

  # Android /dev is a shared mount; isolate the chroot view and bind host /dev/pts so /dev/ptmx matches it.
  if ! is_mounted "$ROOTFS/dev"; then
    mount --bind /dev "$ROOTFS/dev"
    mount --make-private "$ROOTFS/dev" 2>/dev/null || mount --make-slave "$ROOTFS/dev" 2>/dev/null || true
  fi
  if ! is_mounted "$ROOTFS/dev/pts"; then
    mkdir -p "$ROOTFS/dev/pts" 2>/dev/null || true
    mount --bind /dev/pts "$ROOTFS/dev/pts"
  fi

  bind_dir "$TMP_DIR" "$ROOTFS/tmp" 1
  bind_dir "$TMP_DIR" "$ROOTFS/dev/shm" 0
  # Wayland and XDG clients expect XDG_RUNTIME_DIR to stay 0700 rather than group-writable.
  bind_dir "$RUNTIME_DIR" "$ROOTFS/run/user/0" 0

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
      bind_dir "$host_path" "$ROOTFS$guest_path" 1
    done
    IFS=$old_ifs
  fi

  # proot --link2symlink stores targets under $ROOTFS/var/lib/proot/l2s; mirror that path inside chroot.
  if [ -d "$ROOTFS/var/lib/proot/l2s" ]; then
    l2s_parent="$ROOTFS$ROOTFS/var/lib/proot"
    if [ ! -e "$l2s_parent/l2s" ]; then
      mkdir -p "$l2s_parent" 2>/dev/null || true
      ln -sfn /var/lib/proot/l2s "$l2s_parent/l2s" 2>/dev/null || true
    fi
  fi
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
    if [ -n "$kv" ]; then
      set -- "$@" "$kv"
    fi
  done
  IFS=$old_ifs
fi

exec chroot "$ROOTFS" /usr/bin/env -i "$@" /bin/sh -c 'cd /root && exec /bin/sh -c "$1"' _ "$GUEST_SCRIPT"
