#!/system/bin/sh
# Linux KernelSU chroot entrypoint for Omalauncher.

ROOTFS=$(realpath "$1" 2>/dev/null || printf '%s' "$1")
RAW_ROOTFS=$1
TMP_DIR=$(realpath "$2" 2>/dev/null || printf '%s' "$2")
RUNTIME_DIR=$(realpath "$3" 2>/dev/null || printf '%s' "$3")
APP_GID=$4
STORAGE_DIR=$5
CJK_FONT=$6
DATA_BINDS=$7
GUEST_SCRIPT=$8

mkdir -p "$TMP_DIR" 2>/dev/null || true
LOG_FILE="$TMP_DIR/chroot-err.log"

log_err() {
  printf '%s\n' "$*" >&2
  printf '%s\n' "$*" >>"$LOG_FILE" 2>/dev/null || true
  chmod 666 "$LOG_FILE" 2>/dev/null || true
}

is_mounted() {
  grep -Fq " $1 " /proc/mounts 2>/dev/null
}

bind_dir() {
  src=$1
  dst=$2
  fix_perms=$3
  [ -d "$src" ] || mkdir -p "$src" 2>>"$LOG_FILE" || true
  [ -d "$dst" ] || mkdir -p "$dst" 2>>"$LOG_FILE" || true
  if [ "$fix_perms" = "1" ] && [ -n "$APP_GID" ] && [ "$APP_GID" != "0" ]; then
    chgrp "$APP_GID" "$src" 2>/dev/null || true
    chmod g+rws "$src" 2>/dev/null || true
  fi
  if ! is_mounted "$dst"; then
    mount --bind "$src" "$dst" 2>>"$LOG_FILE" || {
      log_err "bind_dir failed: $src -> $dst"
      return 1
    }
  fi
  return 0
}

bind_dev_node() {
  node=$1
  [ -e "/dev/$node" ] || return 0
  target="$ROOTFS/dev/$node"
  if [ -d "/dev/$node" ]; then
    mkdir -p "$target" 2>/dev/null || return 0
  else
    [ -e "$target" ] || : >"$target" 2>/dev/null || return 0
  fi
  is_mounted "$target" || mount --bind "/dev/$node" "$target" 2>>"$LOG_FILE" || true
}

setup_mounts() {
  LOCK_DIR="$TMP_DIR/.chroot-mount.lock"
  i=0
  while ! mkdir "$LOCK_DIR" 2>/dev/null; do
    i=$((i + 1))
    if [ "$i" -ge 100 ]; then
      rmdir "$LOCK_DIR" 2>/dev/null || true
      mkdir "$LOCK_DIR" 2>/dev/null || true
      break
    fi
    sleep 0.1 2>/dev/null || sleep 1
  done
  trap 'rmdir "$LOCK_DIR" 2>/dev/null || true' EXIT INT TERM

  mkdir -p "$ROOTFS/proc" "$ROOTFS/sys" "$ROOTFS/dev" "$ROOTFS/tmp" "$ROOTFS/run/user/0" 2>>"$LOG_FILE" || true

  if ! is_mounted "$ROOTFS/proc"; then
    mount -t proc proc "$ROOTFS/proc" 2>>"$LOG_FILE" || mount --bind /proc "$ROOTFS/proc" 2>>"$LOG_FILE" || {
      log_err "failed to mount $ROOTFS/proc"
      return 1
    }
  fi

  if ! is_mounted "$ROOTFS/sys"; then
    mount -t sysfs sysfs "$ROOTFS/sys" 2>>"$LOG_FILE" || mount --bind /sys "$ROOTFS/sys" 2>>"$LOG_FILE" || true
  fi

  # Android /dev is a shared mount; a private tmpfs avoids propagating mounts or unmounts into host /dev.
  if ! is_mounted "$ROOTFS/dev"; then
    if mount -t tmpfs -o mode=755,nosuid tmpfs "$ROOTFS/dev" 2>>"$LOG_FILE"; then
      ln -sfn /proc/self/fd "$ROOTFS/dev/fd" 2>/dev/null || true
      ln -sfn /proc/self/fd/0 "$ROOTFS/dev/stdin" 2>/dev/null || true
      ln -sfn /proc/self/fd/1 "$ROOTFS/dev/stdout" 2>/dev/null || true
      ln -sfn /proc/self/fd/2 "$ROOTFS/dev/stderr" 2>/dev/null || true
      for n in null zero full random urandom tty ptmx ashmem kgsl-3d0 ion tun dri dma_heap; do
        bind_dev_node "$n"
      done
    else
      mount --bind /dev "$ROOTFS/dev" 2>>"$LOG_FILE" || {
        log_err "failed to mount $ROOTFS/dev"
        return 1
      }
      mount -o rslave "$ROOTFS/dev" 2>/dev/null || mount -o private "$ROOTFS/dev" 2>/dev/null || mount --make-private "$ROOTFS/dev" 2>/dev/null || true
    fi
  fi

  mkdir -p "$ROOTFS/dev/pts" "$ROOTFS/dev/shm" 2>/dev/null || true
  if ! is_mounted "$ROOTFS/dev/pts"; then
    mount --bind /dev/pts "$ROOTFS/dev/pts" 2>>"$LOG_FILE" || {
      log_err "failed to bind /dev/pts -> $ROOTFS/dev/pts"
      return 1
    }
  fi

  bind_dir "$TMP_DIR" "$ROOTFS/tmp" 1 || return 1
  bind_dir "$TMP_DIR" "$ROOTFS/dev/shm" 0 || true
  # Wayland and XDG clients expect XDG_RUNTIME_DIR to stay 0700 rather than group-writable.
  bind_dir "$RUNTIME_DIR" "$ROOTFS/run/user/0" 0 || return 1

  if ! is_mounted "$ROOTFS/sdcard"; then
    mkdir -p "$ROOTFS/sdcard" 2>/dev/null || true
    for cand in "$STORAGE_DIR" /mnt/user/0/emulated/0 /data/media/0; do
      [ -n "$cand" ] && [ -d "$cand" ] || continue
      if mount --bind "$cand" "$ROOTFS/sdcard" 2>>"$LOG_FILE"; then
        break
      fi
    done
  fi

  if [ -n "$CJK_FONT" ] && [ -f "$CJK_FONT" ]; then
    dst_font="$ROOTFS/usr/share/fonts/android/NotoSansCJK-Regular.ttc"
    mkdir -p "$(dirname "$dst_font")" 2>/dev/null || true
    [ -f "$dst_font" ] || touch "$dst_font" 2>/dev/null || true
    is_mounted "$dst_font" || mount --bind "$CJK_FONT" "$dst_font" 2>>"$LOG_FILE" || true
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
      bind_dir "$host_path" "$ROOTFS$guest_path" 1 || true
    done
    IFS=$old_ifs
  fi

  # proot --link2symlink stores targets under $ROOTFS/var/lib/proot/l2s; mirror that path inside chroot.
  if [ -d "$ROOTFS/var/lib/proot/l2s" ]; then
    for base in "$ROOTFS" "$RAW_ROOTFS"; do
      [ -n "$base" ] || continue
      l2s_parent="$ROOTFS$base/var/lib/proot"
      if [ ! -e "$l2s_parent/l2s" ]; then
        mkdir -p "$l2s_parent" 2>/dev/null || true
        ln -sfn /var/lib/proot/l2s "$l2s_parent/l2s" 2>/dev/null || true
      fi
    done
  fi

  rmdir "$LOCK_DIR" 2>/dev/null || true
  trap - EXIT INT TERM
  return 0
}

if [ ! -e "$ROOTFS/proc/self" ] || ! is_mounted "$ROOTFS/run/user/0" || ! is_mounted "$ROOTFS/dev/pts"; then
  setup_mounts || exit 1
fi

CHROOT_BIN=$(command -v chroot 2>/dev/null || true)
if [ -z "$CHROOT_BIN" ]; then
  for c in /system/bin/chroot /sbin/chroot /debug_ramdisk/chroot; do
    if [ -x "$c" ]; then
      CHROOT_BIN=$c
      break
    fi
  done
fi
if [ -z "$CHROOT_BIN" ]; then
  log_err "chroot binary not found in PATH=$PATH"
  exit 127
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

exec "$CHROOT_BIN" "$ROOTFS" /usr/bin/env -i "$@" /bin/sh -c 'cd /root && exec /bin/sh -c "$1"' _ "$GUEST_SCRIPT"
