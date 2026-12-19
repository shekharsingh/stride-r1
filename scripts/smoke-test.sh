#!/usr/bin/env bash
# Installs the APK on the running emulator, walks through the main screens, saves screenshots,
# and fails if the app crashes or a step can't find its target. Usage: smoke-test.sh <apk> <outdir>
set -u
APK="$1"; OUT="$2"; PKG=app.readshelf
mkdir -p "$OUT"
adb install -r "$APK" || exit 1
adb logcat -c
FAILS=0
read -r W H < <(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1 | tr 'x' ' ')
scroll() { adb shell input swipe $((W/2)) $((H*3/4)) $((W/2)) $((H/4)) 500; }

dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml; }
shot() { sleep "${2:-3}"; adb exec-out screencap -p > "$OUT/$1.png"; dump > "$OUT/$1.xml"; }

scrollv() {
  if [ "$1" = down ]; then adb shell input swipe $((W/2)) $((H*2/3)) $((W/2)) $((H/3)) 400
  else adb shell input swipe $((W/2)) $((H/3)) $((W/2)) $((H*2/3)) 400; fi
  sleep 1
}

# tap <resource-id or exact text>
tap() {
  local b="" try
  for try in 1 2 3 4 5 6 7 8 9 10 11 12; do
    # After a few plain retries, scroll down (then up) looking for it.
    if [ $try -gt 3 ] && [ $try -le 6 ]; then scrollv down; elif [ $try -gt 6 ]; then scrollv up; fi
    b=$(dump | tr '>' '\n' | grep -E "(resource-id|text|content-desc)=\"$1\"" | head -1 \
        | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]')
    [ -n "$b" ] && break
    [ $try -le 3 ] && sleep 2
  done
  if [ -z "$b" ]; then echo "could not find '$1'"; FAILS=$((FAILS+1)); return 1; fi
  local x1 y1 x2 y2
  read -r x1 y1 x2 y2 < <(echo "$b" | tr -c '0-9' ' ')
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

adb shell am start -W -n $PKG/.MainActivity
shot 01-dashboard-empty 6
tap tab-library && shot 02-library-empty
tap add && shot 03-add
tap title && adb shell input text "Dune" && shot 04-typed 1
tap find && shot 05-search-results 12
tap candidate-0 && shot 06-picked 5
tap save && shot 07-detail 6
tap start && shot 08-start-dialog 2
tap progress-input && adb shell input text "10" && tap progress-save && shot 09-session-open 3
sleep 5
tap stop && shot 10-stop-dialog 2
tap progress-input && adb shell input text "45" && tap progress-save && shot 11-session-closed 3
adb shell input keyevent KEYCODE_BACK; sleep 2
# Second item so the library views have something to show
tap add && tap title && adb shell input text "Project%sHail%sMary" && tap find && sleep 10 && tap candidate-0 && sleep 4 && tap save && sleep 4
adb shell input keyevent KEYCODE_BACK; sleep 2
# ISBN typed into the title box (same path as a scanned barcode)
tap add && tap title && adb shell input text "9780441172719" && tap find && shot 11b-isbn-lookup 12
tap save && sleep 4 && shot 11c-isbn-detail 3
adb shell input keyevent KEYCODE_BACK; sleep 2
shot 12-library-list 3
tap view-grid && shot 13-library-grid 4
tap view-cards && shot 14-library-cards 4
tap sort && shot 15-sort-menu 2
adb shell input keyevent KEYCODE_BACK; sleep 1
tap tab-dashboard && shot 16-dashboard 5
scroll; shot 16b-dashboard-goals 2
scroll; shot 16c-dashboard-calendar 2
scroll; shot 16d-dashboard-when 2
scroll; shot 16e-dashboard-glance 2
scroll; shot 16f-dashboard-genres 2
scroll; shot 16g-dashboard-facts 2
scroll; shot 16h-dashboard-year 2
tap tab-settings && shot 17-settings 2
scroll; shot 17b-settings 2
scroll; shot 17c-settings-data 2
scroll; shot 17d-settings-import 2
scroll; shot 17e-settings-ai 2
scroll; shot 17f-settings-notion 2
tap tab-library; tap tab-settings
for i in 1 2 3 4 5 6 7 8 9 10; do scrollv up; done
tap theme-Ocean && sleep 1 && tap font-Serif && shot 18-settings-ocean 2
tap tab-dashboard && shot 19-dashboard-ocean 4
tap tab-settings && tap theme-Sakura && tap tab-dashboard && shot 20-dashboard-sakura 4
tap tab-settings && tap theme-Sunset && tap tab-dashboard && shot 21-dashboard-sunset 4
scroll; shot 21b-sunset-tiles 2
scroll; shot 21c-sunset-charts 2
tap tab-settings && tap theme-Galaxy && tap tab-dashboard && shot 22-dashboard-galaxy 4
scroll; scroll; shot 22b-galaxy-charts 2
tap tab-settings && tap theme-Rainbow && tap tab-dashboard && scroll; scroll; scroll; shot 23-rainbow-charts 2

adb logcat -d > "$OUT/logcat.txt"
if grep -q "FATAL EXCEPTION" "$OUT/logcat.txt"; then
  echo "App crashed:"; grep -A 30 "FATAL EXCEPTION" "$OUT/logcat.txt"; exit 1
fi
adb shell pidof $PKG >/dev/null || { echo "App is not running at the end"; exit 1; }
echo "Steps that could not find their target: $FAILS"
[ "$FAILS" -eq 0 ] || exit 1
echo "Smoke test passed"
