#!/system/bin/sh
SKIPUNZIP=0

ui_print "- Installing TanukiSMS (狸短信) Zygisk Module"

# Enforce Android 11 (API 30) minimum per DEC-002
if [ "$API" -lt 30 ]; then
  abort "! TanukiSMS requires Android 11 (API 30) or higher. Current API: $API"
fi

# Verify ABI
if [ "$ARCH" != "arm64" ] && [ "$ARCH" != "arm" ]; then
  abort "! Unsupported architecture: $ARCH"
fi

ui_print "- Preparing /data/adb/tanukisms data directory (0700 root:root)"
mkdir -p /data/adb/tanukisms/events /data/adb/tanukisms/logs
chmod 0700 /data/adb/tanukisms /data/adb/tanukisms/events /data/adb/tanukisms/logs
chown -R 0:0 /data/adb/tanukisms

# Seed default rules preset on first install only
if [ ! -f /data/adb/tanukisms/rules.json ] && [ -f "$MODPATH/default_rules_preset.json" ]; then
  ui_print "- Seeding default_rules_preset.json -> /data/adb/tanukisms/rules.json"
  cp "$MODPATH/default_rules_preset.json" /data/adb/tanukisms/rules.json
  chmod 0600 /data/adb/tanukisms/rules.json
  chown 0:0 /data/adb/tanukisms/rules.json
fi

set_perm_recursive "$MODPATH" 0 0 0755 0644
[ -f "$MODPATH/post-fs-data.sh" ] && chmod 0755 "$MODPATH/post-fs-data.sh"
[ -f "$MODPATH/uninstall.sh" ] && chmod 0755 "$MODPATH/uninstall.sh"
ui_print "- Installation complete. Reboot to activate TanukiSMS in com.android.phone."
