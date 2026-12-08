#!/system/bin/sh
# Linux KernelSU chroot entrypoint for Omalauncher.

RAW_ROOTFS=$1
ROOTFS=$(realpath "$RAW_ROOTFS" 2>/dev/null || printf '%s' "$RAW_ROOTFS")
TMP_DIR=$2
RUNTIME_DIR=$3
APP_GID=$4
STORAGE_DIR=$5
CJK_FONT=$6
DATA_BINDS=$7
GUEST_SCRIPT=$8

LOG_FILE="$TMP_DIR/chroot-err.log"

log_err() {
  printf '%s\n' "$*" >&2
  printf '%s\n' "$*" >>"$LOG_FILE" 2>/dev/null || true
  chmod 666 "$LOG_FILE" 2>/dev/null || true
}

is_mounted() {
  target=$1
  if [ -r /proc/self/mountinfo ]; then
    while read -r _id _pid _dev _root mp _rest; do
      [ "$mp" = "$target" ] && return 0
    done </proc/self/mountinfo
    return 1
  fi
  grep -Fq " $target " /proc/mounts 2>/dev/null
}

is_private_dev_tmpfs() {
  target="$ROOTFS/dev"
  if [ -r /proc/self/mountinfo ]; then
    while read -r _id _pid _dev _root mp _rest; do
      if [ "$mp" = "$target" ]; then
        case "$_rest" in
          *' - tmpfs '*) return 0 ;;
        esac
      fi
    done </proc/self/mountinfo
    return 1
  fi
  grep -Fq " $target tmpfs " /proc/mounts 2>/dev/null
}

bind_dir() {
  src=$1
  dst=$2
  fix_perms=$3
  [ -d "$src" ] || mkdir -p "$src" 2>>"$LOG_FILE" || true
  [ -d "$dst" ] || mkdir -p "$dst" 2>>"$LOG_FILE" || true
  if [ "$fix_perms" = "1" ] && [ -n "$APP_GID" ] && [ "$APP_GID" != "0" ]; then
    chgrp "$APP_GID" "$src" 2>/dev/null || true
    chmod g+rwxs "$src" 2>/dev/null || true
  elif [ "$fix_perms" = "2" ]; then
    chmod 1777 "$src" 2>/dev/null || true
  fi
  if ! is_mounted "$dst"; then
    mount -o bind "$src" "$dst" 2>>"$LOG_FILE" || {
      log_err "bind_dir failed: $src -> $dst"
      return 1
    }
  fi
  return 0
}

copy_dev_node() {
  node=$1
  [ -e "/dev/$node" ] || return 0
  target="$ROOTFS/dev/$node"
  if [ -d "/dev/$node" ]; then
    mkdir -p "$target" 2>/dev/null || return 0
    is_mounted "$target" || mount -o bind "/dev/$node" "$target" 2>>"$LOG_FILE" || true
  else
    [ -c "$target" ] || [ -b "$target" ] && return 0
    rm -f "$target" 2>/dev/null || true
    cp -a "/dev/$node" "$target" 2>>"$LOG_FILE" || true
  fi
}

sync_char_node() {
  src=$1
  dst=$2
  mode=$3
  [ -c "$src" ] || return 0
  src_dev=$(stat -c '%t:%T' "$src" 2>/dev/null || true)
  dst_dev=$(stat -c '%t:%T' "$dst" 2>/dev/null || true)
  if [ ! -c "$dst" ] || [ -z "$src_dev" ] || [ "$src_dev" != "$dst_dev" ]; then
    rm -f "$dst" 2>/dev/null || true
    cp -a "$src" "$dst" 2>>"$LOG_FILE" || true
  fi
  if [ -n "$mode" ] && [ -c "$dst" ]; then
    chmod "$mode" "$dst" 2>/dev/null || true
  fi
}

ensure_gpu_dev_nodes() {
  is_private_dev_tmpfs || return 0
  for n in mali0 kgsl-3d0; do
    [ -c "/dev/$n" ] && sync_char_node "/dev/$n" "$ROOTFS/dev/$n" 666
  done
  if [ -d /dev/dma_heap ] && ! is_mounted "$ROOTFS/dev/dma_heap"; then
    mkdir -p "$ROOTFS/dev/dma_heap" 2>/dev/null || true
    chmod 755 "$ROOTFS/dev/dma_heap" 2>/dev/null || true
    for dh in /dev/dma_heap/*; do
      [ -c "$dh" ] || continue
      dh_name=${dh##*/}
      case "$dh_name" in
        system | system-uncached) sync_char_node "$dh" "$ROOTFS/dev/dma_heap/$dh_name" 666 ;;
        *) sync_char_node "$dh" "$ROOTFS/dev/dma_heap/$dh_name" "" ;;
      esac
    done
  fi
}

ensure_chrome_sandbox() {
  for sb in "$ROOTFS"/opt/brave.com/*/chrome-sandbox "$ROOTFS/usr/lib/chromium/chrome-sandbox"; do
    if [ -f "$sb" ]; then
      chown 0:0 "$sb" 2>/dev/null || true
      chmod 4755 "$sb" 2>/dev/null || true
    fi
  done
}

setup_mounts() {
  ROOTFS=$(realpath "$RAW_ROOTFS" 2>/dev/null || printf '%s' "$RAW_ROOTFS")
  TMP_DIR=$(realpath "$TMP_DIR" 2>/dev/null || printf '%s' "$TMP_DIR")
  RUNTIME_DIR=$(realpath "$RUNTIME_DIR" 2>/dev/null || printf '%s' "$RUNTIME_DIR")
  mkdir -p "$TMP_DIR" 2>/dev/null || true
  LOG_FILE="$TMP_DIR/chroot-err.log"

  LOCK_DIR="$TMP_DIR/.chroot-mount.lock"
  i=0
  while ! mkdir "$LOCK_DIR" 2>/dev/null; do
    lock_pid=$(cat "$LOCK_DIR/pid" 2>/dev/null || true)
    if [ -n "$lock_pid" ] && ! kill -0 "$lock_pid" 2>/dev/null; then
      rm -rf "$LOCK_DIR" 2>/dev/null || true
      continue
    fi
    i=$((i + 1))
    if [ "$i" -ge 100 ]; then
      rm -rf "$LOCK_DIR" 2>/dev/null || true
      mkdir "$LOCK_DIR" 2>/dev/null || true
      break
    fi
    sleep 0.1 2>/dev/null || sleep 1
  done
  printf '%s\n' "$$" >"$LOCK_DIR/pid" 2>/dev/null || true
  trap 'rm -rf "$LOCK_DIR" 2>/dev/null || true' EXIT INT TERM

  if [ -e "$ROOTFS/dev/.omalauncher-ready" ] && [ -e "$ROOTFS/proc/self" ]; then
    rm -rf "$LOCK_DIR" 2>/dev/null || true
    trap - EXIT INT TERM
    return 0
  fi

  : >"$LOG_FILE" 2>/dev/null || true
  chmod 666 "$LOG_FILE" 2>/dev/null || true

  mkdir -p "$ROOTFS/proc" "$ROOTFS/sys" "$ROOTFS/dev" "$ROOTFS/tmp" "$ROOTFS/run/user/0" 2>>"$LOG_FILE" || true

  if ! is_mounted "$ROOTFS" && ! is_mounted "$RAW_ROOTFS"; then
    mount -o bind "$ROOTFS" "$ROOTFS" 2>>"$LOG_FILE" || true
  fi
  if is_mounted "$ROOTFS"; then
    mount -o remount,bind,suid,dev "$ROOTFS" 2>>"$LOG_FILE" || true
  elif is_mounted "$RAW_ROOTFS"; then
    mount -o remount,bind,suid,dev "$RAW_ROOTFS" 2>>"$LOG_FILE" || true
  fi

  if ! is_mounted "$ROOTFS/proc"; then
    mount -t proc proc "$ROOTFS/proc" 2>>"$LOG_FILE" || mount -o bind /proc "$ROOTFS/proc" 2>>"$LOG_FILE" || {
      log_err "failed to mount $ROOTFS/proc"
      return 1
    }
  fi

  if ! is_mounted "$ROOTFS/sys"; then
    mount -t sysfs sysfs "$ROOTFS/sys" 2>>"$LOG_FILE" || mount -o bind /sys "$ROOTFS/sys" 2>>"$LOG_FILE" || true
  fi

  # Android /dev is a shared mount; a private tmpfs with copied/mknod device nodes avoids toybox losetup and host propagation.
  fresh_dev=0
  if ! is_mounted "$ROOTFS/dev"; then
    if mount -t tmpfs -o mode=755,nosuid tmpfs "$ROOTFS/dev" 2>>"$LOG_FILE"; then
      fresh_dev=1
      ln -sfn /proc/self/fd "$ROOTFS/dev/fd" 2>/dev/null || true
      ln -sfn /proc/self/fd/0 "$ROOTFS/dev/stdin" 2>/dev/null || true
      ln -sfn /proc/self/fd/1 "$ROOTFS/dev/stdout" 2>/dev/null || true
      ln -sfn /proc/self/fd/2 "$ROOTFS/dev/stderr" 2>/dev/null || true
      for n in null zero full random urandom tty ptmx ashmem mali0 kgsl-3d0 ion tun dri kvm vhost-vsock fuse loop-control; do
        copy_dev_node "$n"
      done
      mkdir -p "$ROOTFS/dev/net" 2>/dev/null || true
      [ -e "$ROOTFS/dev/tun" ] && ln -sfn ../tun "$ROOTFS/dev/net/tun" 2>/dev/null || true
      for lp in /dev/block/loop[0-9]*; do
        [ -b "$lp" ] && [ ! -e "$ROOTFS/dev/${lp#/dev/block/}" ] && cp -a "$lp" "$ROOTFS/dev/${lp#/dev/block/}" 2>/dev/null || true
      done
      mkdir -p /dev/bus "$ROOTFS/dev/bus" 2>/dev/null || true
      mount -o bind /dev/bus "$ROOTFS/dev/bus" 2>>"$LOG_FILE" || true
      [ -c "$ROOTFS/dev/null" ] || mknod -m 666 "$ROOTFS/dev/null" c 1 3 2>>"$LOG_FILE" || true
      [ -c "$ROOTFS/dev/zero" ] || mknod -m 666 "$ROOTFS/dev/zero" c 1 5 2>>"$LOG_FILE" || true
      [ -c "$ROOTFS/dev/full" ] || mknod -m 666 "$ROOTFS/dev/full" c 1 7 2>>"$LOG_FILE" || true
      [ -c "$ROOTFS/dev/random" ] || mknod -m 666 "$ROOTFS/dev/random" c 1 8 2>>"$LOG_FILE" || true
      [ -c "$ROOTFS/dev/urandom" ] || mknod -m 666 "$ROOTFS/dev/urandom" c 1 9 2>>"$LOG_FILE" || true
      [ -c "$ROOTFS/dev/tty" ] || mknod -m 666 "$ROOTFS/dev/tty" c 5 0 2>>"$LOG_FILE" || true
      [ -c "$ROOTFS/dev/ptmx" ] || mknod -m 666 "$ROOTFS/dev/ptmx" c 5 2 2>>"$LOG_FILE" || true
    else
      mount -o bind /dev "$ROOTFS/dev" 2>>"$LOG_FILE" || {
        log_err "failed to mount $ROOTFS/dev"
        return 1
      }
      mount -o rslave "$ROOTFS/dev" 2>/dev/null || mount -o private "$ROOTFS/dev" 2>/dev/null || true
    fi
  fi

  ensure_gpu_dev_nodes

  mkdir -p "$ROOTFS/dev/pts" "$ROOTFS/dev/shm" 2>/dev/null || true
  if [ "$fresh_dev" = "1" ] || [ ! -e "$ROOTFS/dev/pts/ptmx" ] || ! is_mounted "$ROOTFS/dev/pts"; then
    mount -o bind /dev/pts "$ROOTFS/dev/pts" 2>>"$LOG_FILE" || {
      log_err "failed to bind /dev/pts -> $ROOTFS/dev/pts"
      return 1
    }
  fi

  bind_dir "$TMP_DIR" "$ROOTFS/tmp" 2 || return 1
  if [ "$fresh_dev" = "1" ] || ! is_mounted "$ROOTFS/dev/shm"; then
    mount -t tmpfs -o mode=1777,nosuid,nodev,size=512m tmpfs "$ROOTFS/dev/shm" 2>>"$LOG_FILE" \
      || bind_dir "$TMP_DIR" "$ROOTFS/dev/shm" 2 || true
  fi
  # Wayland and XDG clients expect XDG_RUNTIME_DIR to stay 0700 rather than group-writable.
  bind_dir "$RUNTIME_DIR" "$ROOTFS/run/user/0" 0 || return 1

  if ! is_mounted "$ROOTFS/sdcard"; then
    mkdir -p "$ROOTFS/sdcard" 2>/dev/null || true
    for cand in "$STORAGE_DIR" /mnt/user/0/emulated/0 /data/media/0; do
      [ -n "$cand" ] && [ -d "$cand" ] || continue
      if mount -o bind "$cand" "$ROOTFS/sdcard" 2>>"$LOG_FILE"; then
        break
      fi
    done
  fi

  if [ -n "$CJK_FONT" ] && [ -f "$CJK_FONT" ]; then
    dst_font="$ROOTFS/usr/share/fonts/android/NotoSansCJK-Regular.ttc"
    mkdir -p "$(dirname "$dst_font")" 2>/dev/null || true
    [ -f "$dst_font" ] || touch "$dst_font" 2>/dev/null || true
    is_mounted "$dst_font" || mount -o bind "$CJK_FONT" "$dst_font" 2>>"$LOG_FILE" || true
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

  ensure_chrome_sandbox
  : >"$ROOTFS/dev/.omalauncher-ready" 2>/dev/null || true

  rm -rf "$LOCK_DIR" 2>/dev/null || true
  trap - EXIT INT TERM
  return 0
}

# Android SELinux MCS blocks untrusted_app (proot/Wayland/MCP/agent-status) from accessing app_data_file:s0 files created by KSU chroot without the app's categories.
ensure_selinux_mcs() {
  LOCK_MCS="$TMP_DIR/.chroot-mcs.lock"
  i=0
  while ! mkdir "$LOCK_MCS" 2>/dev/null; do
    [ -e "$ROOTFS/dev/.omalauncher-ctx-ready" ] && return 0
    lock_pid=$(cat "$LOCK_MCS/pid" 2>/dev/null || true)
    if [ -n "$lock_pid" ] && ! kill -0 "$lock_pid" 2>/dev/null; then
      rm -rf "$LOCK_MCS" 2>/dev/null || true
      continue
    fi
    i=$((i + 1))
    if [ "$i" -ge 150 ]; then
      rm -rf "$LOCK_MCS" 2>/dev/null || true
      mkdir "$LOCK_MCS" 2>/dev/null || true
      break
    fi
    sleep 0.1 2>/dev/null || sleep 1
  done
  printf '%s\n' "$$" >"$LOCK_MCS/pid" 2>/dev/null || true
  trap 'rm -rf "$LOCK_MCS" 2>/dev/null || true' EXIT INT TERM
  if [ -e "$ROOTFS/dev/.omalauncher-ctx-ready" ]; then
    rm -rf "$LOCK_MCS" 2>/dev/null || true
    trap - EXIT INT TERM
    return 0
  fi

  APP_CTX=$(stat -c %C "$RUNTIME_DIR" 2>/dev/null || stat -c %C "$TMP_DIR" 2>/dev/null || true)
  case "$APP_CTX" in
    u:object_r:app_data_file:s0:c*)
      if [ "$(cat "$ROOTFS/var/lib/omalauncher-mcs" 2>/dev/null || true)" != "$APP_CTX" ]; then
        find "$ROOTFS" -xdev -user root -exec chcon -h "$APP_CTX" {} + 2>/dev/null || true
        chcon -Rh "$APP_CTX" "$TMP_DIR" "$RUNTIME_DIR" 2>/dev/null || true
        if [ -n "$DATA_BINDS" ]; then
          old_ifs=$IFS
          IFS='
'
          for pair in $DATA_BINDS; do
            host_path=${pair%%:*}
            [ -d "$host_path" ] && chcon -Rh "$APP_CTX" "$host_path" 2>/dev/null || true
          done
          IFS=$old_ifs
        fi
        mkdir -p "$ROOTFS/var/lib" 2>/dev/null || true
        printf '%s\n' "$APP_CTX" >"$ROOTFS/var/lib/omalauncher-mcs" 2>/dev/null || true
        chcon -h "$APP_CTX" "$ROOTFS/var/lib/omalauncher-mcs" 2>/dev/null || true
      fi
      chcon -h "$APP_CTX" "$LOG_FILE" 2>/dev/null || true
      CUR_CTX=$(tr -d '\0' </proc/self/attr/current 2>/dev/null || true)
      case "$CUR_CTX" in
        u:r:*:s0)
          CAND_CTX="${CUR_CTX%:s0}:${APP_CTX#u:object_r:*:}"
          if [ -x /system/bin/runcon ] && /system/bin/runcon "$CAND_CTX" /system/bin/true 2>/dev/null; then
            printf '%s\n' "$CAND_CTX" >"$ROOTFS/dev/.omalauncher-ctx" 2>/dev/null || true
          else
            rm -f "$ROOTFS/dev/.omalauncher-ctx" 2>/dev/null || true
          fi
          ;;
      esac
      ;;
  esac
  : >"$ROOTFS/dev/.omalauncher-ctx-ready" 2>/dev/null || true
  rm -rf "$LOCK_MCS" 2>/dev/null || true
  trap - EXIT INT TERM
}

ensure_wayland_sepolicy() {
  [ -e "$ROOTFS/dev/.omalauncher-wl-sepolicy" ] && return 0
  WL_POLICY="allow untrusted_app tmpfs file { read write getattr map }; allow untrusted_app ksu fd use; allow untrusted_app ksu fifo_file { read write getattr }"
  KSUD_BIN=""
  for c in /data/adb/ksu/bin/ksud /data/adb/ksud; do
    if [ -x "$c" ]; then
      KSUD_BIN=$c
      break
    fi
  done
  if [ -z "$KSUD_BIN" ]; then
    KSUD_BIN=$(command -v ksud 2>/dev/null || true)
  fi
  if [ -n "$KSUD_BIN" ] && [ -x "$KSUD_BIN" ]; then
    "$KSUD_BIN" sepolicy patch "$WL_POLICY" >/dev/null 2>&1 && : >"$ROOTFS/dev/.omalauncher-wl-sepolicy" 2>/dev/null || true
  elif command -v magiskpolicy >/dev/null 2>&1; then
    magiskpolicy --live \
      "allow untrusted_app tmpfs file { read write getattr map }" \
      "allow untrusted_app ksu fd use" \
      "allow untrusted_app ksu fifo_file { read write getattr }" \
      >/dev/null 2>&1 && : >"$ROOTFS/dev/.omalauncher-wl-sepolicy" 2>/dev/null || true
  else
    : >"$ROOTFS/dev/.omalauncher-wl-sepolicy" 2>/dev/null || true
  fi
}

if [ ! -e "$ROOTFS/dev/.omalauncher-ready" ] || [ ! -e "$ROOTFS/proc/self" ]; then
  setup_mounts || exit 1
else
  ensure_gpu_dev_nodes
fi

if [ ! -e "$ROOTFS/dev/.omalauncher-ctx-ready" ]; then
  ensure_selinux_mcs
fi

if [ ! -e "$ROOTFS/dev/.omalauncher-wl-sepolicy" ]; then
  ensure_wayland_sepolicy
fi

CHROOT_BIN=/system/bin/chroot
if [ ! -x "$CHROOT_BIN" ]; then
  CHROOT_BIN=$(command -v chroot 2>/dev/null || true)
  if [ -z "$CHROOT_BIN" ]; then
    for c in /sbin/chroot /debug_ramdisk/chroot; do
      if [ -x "$c" ]; then
        CHROOT_BIN=$c
        break
      fi
    done
  fi
fi
if [ -z "$CHROOT_BIN" ] || [ ! -x "$CHROOT_BIN" ]; then
  log_err "chroot binary not found in PATH=$PATH"
  exit 127
fi

GUEST_XDG_RUNTIME_DIR="/run/user/0"
USER_NAME="root"
if [ "${OMALAUNCHER_DROP_UID:-0}" = "1" ]; then
  if [ "${APP_GID:-0}" -le 0 ] 2>/dev/null || [ ! -x "$ROOTFS/usr/bin/setpriv" ]; then
    log_err "cannot drop uid for guest app"
    exit 1
  fi
  USER_NAME="oma"
  if ! grep -q ":x:${APP_GID}:" "$ROOTFS/etc/passwd" 2>/dev/null; then
    printf 'oma:x:%s:%s::/root:/bin/bash\n' "$APP_GID" "$APP_GID" >>"$ROOTFS/etc/passwd" 2>/dev/null || true
  fi
  if ! grep -q "^oma:" "$ROOTFS/etc/group" 2>/dev/null; then
    printf 'oma:x:%s:\n' "$APP_GID" >>"$ROOTFS/etc/group" 2>/dev/null || true
  fi
  if ! grep -q ":3003:" "$ROOTFS/etc/group" 2>/dev/null; then
    printf 'aid_inet:x:3003:\n' >>"$ROOTFS/etc/group" 2>/dev/null || true
  fi
  if ! grep -q ":1023:" "$ROOTFS/etc/group" 2>/dev/null; then
    printf 'aid_media_rw:x:1023:\n' >>"$ROOTFS/etc/group" 2>/dev/null || true
  fi
  GUEST_XDG_RUNTIME_DIR="/run/user/$APP_GID"
  OMA_RUN="$ROOTFS$GUEST_XDG_RUNTIME_DIR"
  mkdir -p "$OMA_RUN" 2>/dev/null || true
  chown "$APP_GID:$APP_GID" "$OMA_RUN" 2>/dev/null || true
  chmod 700 "$OMA_RUN" 2>/dev/null || true
  for s in "$ROOTFS"/run/user/0/wayland-* "$ROOTFS"/run/user/0/pipewire-* "$ROOTFS"/run/user/0/bus "$ROOTFS"/run/user/0/sway-ipc.*.sock; do
    case "$s" in
      *.lock) continue ;;
    esac
    if [ -S "$s" ]; then
      s_base=${s##*/}
      ln -sfn "/run/user/0/$s_base" "$OMA_RUN/$s_base" 2>/dev/null || true
      chown -h "$APP_GID:$APP_GID" "$OMA_RUN/$s_base" 2>/dev/null || true
    fi
  done
  if [ -S "$ROOTFS/run/user/0/pulse/native" ]; then
    mkdir -p "$OMA_RUN/pulse" 2>/dev/null || true
    chown "$APP_GID:$APP_GID" "$OMA_RUN/pulse" 2>/dev/null || true
    chmod 700 "$OMA_RUN/pulse" 2>/dev/null || true
    ln -sfn /run/user/0/pulse/native "$OMA_RUN/pulse/native" 2>/dev/null || true
    chown -h "$APP_GID:$APP_GID" "$OMA_RUN/pulse/native" 2>/dev/null || true
  fi
  if [ ! -e "$ROOTFS/dev/.omalauncher-uid-fixed-v4" ]; then
    ensure_chrome_sandbox
    for rel in .mozilla .config/chromium .config/google-chrome .config/Code .config/BraveSoftware .cache/mozilla .cache/chromium .cache/BraveSoftware .cache/mesa_shader_cache .cache/mise .cache/omarchy .cache/flea .local/share/pki .local/state/flea Downloads; do
      target="$ROOTFS/root/$rel"
      [ -e "$target" ] && find "$target" -user 0 -exec chown -h "$APP_GID:$APP_GID" {} + 2>/dev/null || true
    done
    for rel in .cache/mise .cache/omarchy .cache/flea Downloads; do
      target="$ROOTFS/root/$rel"
      if [ -d "$target" ]; then
        find "$target" -type d -exec chgrp "$APP_GID" {} + -exec chmod g+rws {} + 2>/dev/null || true
        find "$target" -type f -exec chgrp "$APP_GID" {} + -exec chmod g+rw {} + 2>/dev/null || true
      fi
    done
    if [ -x "$ROOTFS/usr/bin/setfacl" ]; then
      "$CHROOT_BIN" "$ROOTFS" /bin/sh -c '
        gid=$1
        for rel in .cache/mise .cache/omarchy .cache/flea Downloads; do
          d="/root/$rel"
          if [ -d "$d" ]; then
            /usr/bin/setfacl -R -m "u:${gid}:rwX,g:${gid}:rwX" "$d" 2>/dev/null || true
            find "$d" -type d -exec /usr/bin/setfacl -m "d:u:${gid}:rwX,d:g:${gid}:rwX" {} + 2>/dev/null || true
          fi
        done
      ' _ "$APP_GID" 2>/dev/null || true
    fi
    : >"$ROOTFS/dev/.omalauncher-uid-fixed-v4" 2>/dev/null || true
  fi
fi

umask 0002
set -- \
  HOME="/root" \
  USER="$USER_NAME" \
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
  XDG_RUNTIME_DIR="$GUEST_XDG_RUNTIME_DIR" \
  DBUS_SESSION_BUS_ADDRESS="${OMALAUNCHER_DBUS:-unix:path=/run/user/0/bus}" \
  PULSE_SERVER="unix:/run/user/0/pulse/native" \
  GIT_CONFIG_COUNT="1" \
  GIT_CONFIG_KEY_0="safe.directory" \
  GIT_CONFIG_VALUE_0="*" \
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

TARGET_CTX=""
if [ -r "$ROOTFS/dev/.omalauncher-ctx" ]; then
  read -r TARGET_CTX <"$ROOTFS/dev/.omalauncher-ctx" 2>/dev/null || true
fi
if [ "$USER_NAME" = "oma" ]; then
  if [ -n "$TARGET_CTX" ] && [ -x /system/bin/runcon ]; then
    exec /system/bin/runcon "$TARGET_CTX" "$CHROOT_BIN" "$ROOTFS" /usr/bin/env -i "$@" /usr/bin/setpriv --reuid="$APP_GID" --regid="$APP_GID" --groups="$APP_GID,3003,1023" /bin/sh -c 'cd /root && exec /bin/sh -c "$1"' _ "$GUEST_SCRIPT"
  fi
  exec "$CHROOT_BIN" "$ROOTFS" /usr/bin/env -i "$@" /usr/bin/setpriv --reuid="$APP_GID" --regid="$APP_GID" --groups="$APP_GID,3003,1023" /bin/sh -c 'cd /root && exec /bin/sh -c "$1"' _ "$GUEST_SCRIPT"
fi
if [ -n "$TARGET_CTX" ] && [ -x /system/bin/runcon ]; then
  exec /system/bin/runcon "$TARGET_CTX" "$CHROOT_BIN" "$ROOTFS" /usr/bin/env -i "$@" /bin/sh -c 'cd /root && exec /bin/sh -c "$1"' _ "$GUEST_SCRIPT"
fi
exec "$CHROOT_BIN" "$ROOTFS" /usr/bin/env -i "$@" /bin/sh -c 'cd /root && exec /bin/sh -c "$1"' _ "$GUEST_SCRIPT"
