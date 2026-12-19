#!/usr/bin/env bash
# Installs the APK on the running emulator, walks through the main screens, saves screenshots,
# and fails if the app crashes. Usage: smoke-test.sh <apk> <outdir>
set -u
APK="$1"; OUT="$2"; PKG=app.readshelf
mkdir -p "$OUT"
adb install -r "$APK" || exit 1
adb logcat -c

FAILS=0
shot() { sleep "${2:-3}"; adb exec-out screencap -p > "$OUT/$1.png"; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/$1.xml"; }

tap_text() {
  local b="" try
  for try in 1 2 3; do
    adb shell uiautomator dump /sdcard/ui.xml 2>&1 | grep -v "dumped to" || true
    # Match the node's text or content-desc; bounds come later in the same node.
    b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -E "(text|content-desc)=\"$1\"" | head -1 \
        | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]')
    [ -n "$b" ] && break
    sleep 2
  done
  if [ -z "$b" ]; then echo "could not find '$1'"; FAILS=$((FAILS+1)); return 1; fi
  local x1 y1 x2 y2
  read -r x1 y1 x2 y2 < <(echo "$b" | tr -c '0-9' ' ')
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

adb shell am start -W -n $PKG/.MainActivity
shot 01-dashboard 6
tap_text "Library" && shot 02-library
tap_text "Add" && shot 03-add
tap_text "Title"; adb shell input text "Dune"; shot 04-typed 1
tap_text "Find cover &amp; details" && shot 05-search-results 10
tap_text "Dune"; shot 06-picked 4
tap_text "Save" && shot 07-detail 5
tap_text "Start reading" && shot 08-start-dialog 2
adb shell input text "10"; tap_text "Save" && shot 09-session-open 3
tap_text "Stop reading" && shot 10-stop-dialog 2
adb shell input text "45"; tap_text "Save" && shot 11-session-closed 3
adb shell input keyevent KEYCODE_BACK; sleep 1
tap_text "Dashboard" && shot 12-dashboard-after 4
tap_text "Settings" && shot 13-settings

adb logcat -d > "$OUT/logcat.txt"
if grep -q "FATAL EXCEPTION" "$OUT/logcat.txt"; then
  echo "App crashed:"; grep -A 30 "FATAL EXCEPTION" "$OUT/logcat.txt"; exit 1
fi
adb shell pidof $PKG >/dev/null || { echo "App is not running at the end"; exit 1; }
echo "Steps that could not find their target: $FAILS"
[ "$FAILS" -eq 0 ] || exit 1
echo "Smoke test passed"
