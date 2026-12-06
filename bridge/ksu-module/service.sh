#!/system/bin/sh
MODDIR=${0%/*}
CONF_DIR=/data/adb/omalauncher-bridge
CONF_FILE="$CONF_DIR/config.properties"
STATE_FILE="$CONF_DIR/state.properties"

while [ "$(getprop sys.boot_completed)" != "1" ]; do
  sleep 2
done

mkdir -p "$CONF_DIR"
chmod 755 "$CONF_DIR"

if [ ! -f "$CONF_FILE" ]; then
  cat >"$CONF_FILE" <<'EOF'
max_tasks=12
protect_oom=true
hide_external_taskbar=sway
respect_sway_fullscreen=true
reserve_hud_insets=false
hud_height_px=48
theme_captions=true
key_passthrough=true
prefer_secondary_home=true
caption_bg_hex=#1A1B26
caption_fg_hex=#C0CAF5
EOF
fi
chmod 644 "$CONF_FILE"

if [ ! -f "$STATE_FILE" ]; then
  cat >"$STATE_FILE" <<'EOF'
desktop_mode=sway
sway_active=false
sway_foreground=false
external_display_id=0
EOF
fi
chmod 644 "$STATE_FILE"

read_prop() {
  key=$1
  def=$2
  val=$(grep -E "^[[:space:]]*${key}=" "$CONF_FILE" 2>/dev/null | tail -n 1 | cut -d= -f2- | tr -d '\r' | xargs 2>/dev/null)
  if [ -n "$val" ]; then
    printf '%s' "$val"
  else
    printf '%s' "$def"
  fi
}

MAX_TASKS=$(read_prop max_tasks 12)
case "$MAX_TASKS" in
  '' | *[!0-9]*) ;;
  0)
    setprop persist.wm.debug.desktop_max_task_limit "" 2>/dev/null || true
    ;;
  *)
    setprop persist.wm.debug.desktop_max_task_limit "$MAX_TASKS" 2>/dev/null || true
    ;;
esac

apply_oom_guard() {
  protect=$(read_prop protect_oom true)
  [ "$protect" = "true" ] || return 0
  for pid in $(pidof dev.omalauncher 2>/dev/null); do
    [ -w "/proc/$pid/oom_score_adj" ] && printf '%s' "-900" >"/proc/$pid/oom_score_adj" 2>/dev/null || true
  done
}

apply_oom_guard

while true; do
  sleep 45
  apply_oom_guard
done
