#!/bin/sh
# Arch Linux backup and restore helper for Omalauncher widgets, style, home layout, and themes.
set -eu

MODE=${1:-backup}
OUT_DIR="/sdcard/Download"
LATEST="$OUT_DIR/omalauncher-backup-latest.tar.gz"

case "$MODE" in
  backup)
    mkdir -p "$OUT_DIR"
    STAMP=$(date +%Y%m%d-%H%M%S)
    ARCHIVE="$OUT_DIR/omalauncher-backup-$STAMP.tar.gz"
    tar -czf "$ARCHIVE" -C /root \
      .config/omalauncher/widgets \
      .config/omalauncher/style \
      .config/omalauncher/home \
      .config/omarchy 2>/dev/null || tar -czf "$ARCHIVE" -C /root .config/omalauncher
    cp "$ARCHIVE" "$LATEST"
    echo "Saved backup to: $ARCHIVE"
    echo "Latest link copy: $LATEST"
    ;;
  restore)
    ARCHIVE=${2:-$LATEST}
    [ -f "$ARCHIVE" ] || { echo "Backup not found: $ARCHIVE" >&2; exit 1; }
    tar -xzf "$ARCHIVE" -C /root
    echo "Restored backup from: $ARCHIVE"
    ;;
  *)
    echo "Usage: $0 [backup | restore [archive.tar.gz]]" >&2
    exit 2
    ;;
esac
