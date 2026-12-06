#!/system/bin/sh
SKIPUNZIP=0

ui_print "- Installing Omalauncher Desktop Bridge..."
set_perm_recursive "$MODPATH" 0 0 0755 0644
set_perm "$MODPATH/service.sh" 0 0 0755

CONF_DIR=/data/adb/omalauncher-bridge
mkdir -p "$CONF_DIR"
chmod 0755 "$CONF_DIR"
ui_print "- Config path: $CONF_DIR/config.properties"
ui_print "- Install omalauncher-bridge-lsposed.apk and enable scopes [android, com.android.systemui, com.google.android.apps.nexuslauncher] in Vector/LSPosed."
