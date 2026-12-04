#!/bin/sh
# Android host root shell from inside the KernelSU chroot via /proc/1/root.

HOST_ROOT=${ANDROID_SU_ROOT:-/proc/1/root}
HOST_PATH="/data/adb/ksu/bin:/product/bin:/apex/com.android.runtime/bin:/apex/com.android.art/bin:/system_ext/bin:/system/bin:/system/xbin:/odm/bin:/vendor/bin:/vendor/xbin"

usage() {
  cat <<'USAGE'
usage: android-su                   interactive Android host root shell
       android-su -c <command>      run a shell command in Android host root
       android-su [--] <cmd> [args] execute a host command directly
USAGE
}

case "${1-}" in
  -h | --help)
    usage
    exit 0
    ;;
esac

if [ ! -x "$HOST_ROOT/system/bin/sh" ] || [ ! -x "$HOST_ROOT/system/bin/env" ]; then
  echo "android-su: requires KernelSU root chroot (enable in Settings -> Linux)" >&2
  exit 1
fi

run_host() {
  exec chroot "$HOST_ROOT" /system/bin/env -i \
    PATH="$HOST_PATH" \
    ANDROID_ROOT=/system \
    ANDROID_DATA=/data \
    ANDROID_STORAGE=/storage \
    EXTERNAL_STORAGE=/sdcard \
    HOME=/data/local/tmp \
    USER=root \
    LOGNAME=root \
    SHELL=/system/bin/sh \
    TERM="${TERM:-xterm-256color}" \
    /system/bin/sh "$@"
}

if [ $# -eq 0 ]; then
  run_host -c 'cd / && exec /system/bin/sh'
elif [ "$1" = "-c" ]; then
  shift
  if [ $# -eq 0 ]; then
    usage >&2
    exit 2
  fi
  if [ $# -eq 1 ]; then
    cmd=$1
  else
    cmd="$*"
  fi
  run_host -c 'cd / && exec /system/bin/sh -c "$1"' _ "$cmd"
else
  [ "$1" = "--" ] && shift
  if [ $# -eq 0 ]; then
    run_host -c 'cd / && exec /system/bin/sh'
  fi
  run_host -c 'cd / && exec "$@"' _ "$@"
fi
