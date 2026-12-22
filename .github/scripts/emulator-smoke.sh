#!/usr/bin/env bash
set -euo pipefail
PKG=com.whispertype.keyboard.debug
mkdir -p emulator-diagnostics
trap 'adb logcat -d > emulator-diagnostics/logcat.txt; adb exec-out screencap -p > emulator-diagnostics/final.png' EXIT
APK=$(find app/build/outputs/apk/debugNoMinify -name '*.apk' -type f -print -quit)
adb install -r "$APK"
adb shell pm grant "$PKG" android.permission.RECORD_AUDIO
adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p "$PKG" > emulator-diagnostics/launchers.txt
test "$(grep -c "^$PKG/" emulator-diagnostics/launchers.txt)" -eq 1
IME=$(adb shell ime list -a -s | tr -d '\r' | grep "^$PKG/" | head -1)
test -n "$IME"
adb shell ime enable "$IME"
adb shell ime set "$IME"
adb shell am start -W -n "$PKG/helium314.keyboard.settings.SettingsActivity"
tap_text() {
  local label="$1"
  for attempt in $(seq 1 12); do
    adb shell uiautomator dump /sdcard/window.xml >/dev/null
    adb pull /sdcard/window.xml emulator-diagnostics/window.xml >/dev/null
    if python3 - "$label" <<'PY' > /tmp/tap-coords
import sys,re,xml.etree.ElementTree as ET
for n in ET.parse('emulator-diagnostics/window.xml').iter('node'):
    if sys.argv[1].lower() in n.get('text','').lower():
        x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds','')))
        print((x1+x2)//2,(y1+y2)//2)
        sys.exit(0)
sys.exit(1)
PY
    then
      adb shell input tap $(cat /tmp/tap-coords)
      return 0
    fi
    sleep 2
  done
  echo "Missing UI label: $label" >&2
  return 1
}
tap_text "Offline voice models"
tap_text "Choose model"
adb exec-out screencap -p > emulator-diagnostics/model-selector.png
tap_text "Fast — Tiny English"
adb shell uiautomator dump /sdcard/window.xml >/dev/null
adb pull /sdcard/window.xml emulator-diagnostics/selected.xml >/dev/null
grep -qi 'Download tiny.en' emulator-diagnostics/selected.xml
adb exec-out screencap -p > emulator-diagnostics/tiny-selected.png
echo "Launcher, IME activation and model selection smoke tests passed."
