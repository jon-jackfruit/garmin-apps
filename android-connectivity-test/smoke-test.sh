#!/usr/bin/env bash
# Run by CI with an emulator attached.
set -euo pipefail
app=dev.jackfruit.garmintest
mkdir -p smoke
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb pull /sdcard/ui.xml smoke/ui.xml >/dev/null
  read -r x y < <(python3 - "$1" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
for n in ET.parse("smoke/ui.xml").iter("node"):
    if n.get("text") == sys.argv[1]:
        a, b, c, d = map(int, re.findall(r"\d+", n.get("bounds")))
        print((a + c) // 2, (b + d) // 2)
        break
else:
    sys.exit(f"Not on screen: {sys.argv[1]}")
PY
  )
  adb shell input tap "$x" "$y"
  sleep 4
}
adb install -r "$(find apk -name '*.apk' | head -1)"
adb shell settings put global hide_error_dialogs 1 # the emulator's own apps can hang while it boots
adb logcat -c
adb shell am start -W -n $app/.MainActivity
sleep 6
adb exec-out screencap -p > smoke/1-start.png
tap "Check connection"
adb exec-out screencap -p > smoke/2-check.png
tap "Copy report"
adb exec-out screencap -p > smoke/3-copied.png
adb logcat -d > smoke/logcat.txt
if grep -A20 "FATAL EXCEPTION" smoke/logcat.txt; then exit 1; fi
adb shell pidof $app
adb shell uiautomator dump /sdcard/ui.xml >/dev/null && adb pull /sdcard/ui.xml smoke/ui.xml
grep -q "USB devices the phone can see" smoke/ui.xml
