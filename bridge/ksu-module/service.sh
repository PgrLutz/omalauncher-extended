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
fix_external_status_bar_insets=true
allow_omalauncher_in_desk=true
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

set_oma_prop() {
  setprop "persist.wm.debug.oma.$1" "$2" 2>/dev/null || true
}

init_state_prop() {
  cur=$(getprop "persist.wm.debug.oma.$1" 2>/dev/null)
  [ -n "$cur" ] || set_oma_prop "$1" "$2"
}

sync_config_props() {
  MAX_TASKS=$(read_prop max_tasks 12)
  set_oma_prop max_tasks "$MAX_TASKS"
  case "$MAX_TASKS" in
    '' | *[!0-9]*) ;;
    0)
      setprop persist.wm.debug.desktop_max_task_limit "" 2>/dev/null || true
      ;;
    *)
      setprop persist.wm.debug.desktop_max_task_limit "$MAX_TASKS" 2>/dev/null || true
      ;;
  esac
  set_oma_prop hide_taskbar "$(read_prop hide_external_taskbar sway)"
  set_oma_prop sway_fs "$(read_prop respect_sway_fullscreen true)"
  set_oma_prop hud_insets "$(read_prop reserve_hud_insets false)"
  set_oma_prop hud_h "$(read_prop hud_height_px 48)"
  set_oma_prop theme_cap "$(read_prop theme_captions true)"
  set_oma_prop key_pass "$(read_prop key_passthrough true)"
  set_oma_prop sec_home "$(read_prop prefer_secondary_home true)"
  set_oma_prop cap_bg "$(read_prop caption_bg_hex '#1A1B26')"
  set_oma_prop cap_fg "$(read_prop caption_fg_hex '#C0CAF5')"
  set_oma_prop fix_insets "$(read_prop fix_external_status_bar_insets true)"
  set_oma_prop unified_desk "$(read_prop allow_omalauncher_in_desk true)"
}

init_state_prop mode sway
init_state_prop sway_active false
init_state_prop sway_fg false
init_state_prop ext_id 0

sync_config_props
LAST_MTIME=$(stat -c %Y "$CONF_FILE" 2>/dev/null || echo "")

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
  CUR_MTIME=$(stat -c %Y "$CONF_FILE" 2>/dev/null || echo "")
  if [ "$CUR_MTIME" != "$LAST_MTIME" ]; then
    LAST_MTIME=$CUR_MTIME
    sync_config_props
  fi
  apply_oom_guard
done
