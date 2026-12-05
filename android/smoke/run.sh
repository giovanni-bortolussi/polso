#!/usr/bin/env bash
# Starts Polso on the emulator with sample data ("demo"), asks the coach a question, opens Settings and "What is on this phone",
# and checks that each screen shows what it should. Screens and the app's log are saved in smoke-out/.
# Used by .github/workflows/android.yml. Usage: run.sh debug|release
set -u
kind="${1:-debug}"
apk=$(find apks -name "app-$kind.apk" | head -1)
out=smoke-out; mkdir -p "$out"
fail=0
ui() { python3 android/smoke/ui.py "$@"; }
shot() {
  adb exec-out screencap -p > "$out/$1.png"
  # A small copy printed into the log, so the run can be looked at without downloading anything.
  python3 android/smoke/small.py "$out/$1.png" "$out/$1.jpg" 2>/dev/null && { echo "SCREEN-BEGIN $1"; base64 -w 0 "$out/$1.jpg"; echo; echo "SCREEN-END $1"; }
}
# Looks for words in what was on screen at one step (the saved lists of everything shown, before and after scrolling).
seen() { if grep -qiF -- "$2" "$out"/$1*.txt 2>/dev/null; then echo "OK: step $1 showed: $2"; else echo "MISSING at step $1: $2"; fail=1; fi; }
page() { adb shell am start -n com.polso.app/.MainActivity --es page "$1" >/dev/null; sleep 4; }
up() { adb shell input swipe 540 1500 540 600 400; sleep 2; }

echo "Installing $apk"
adb install -r "$apk" || exit 1
adb logcat -c
adb shell am start -n com.polso.app/.MainActivity --ez demo true
ui wait "Settings" 90 || { echo "Today did not appear"; fail=1; }
sleep 3
# Polso opens on Today: the brief on its own, with Regenerate. The km in the sample note change with the weekday, so only fixed words are checked.
shot 0-today
ui dump > "$out/0a.txt"
seen 0 "Split the last"
seen 0 "Regenerate"
adb shell am start -n com.polso.app/.MainActivity --es tab COACH >/dev/null
sleep 3
shot 1-coach
ui dump > "$out/1a.txt"
up; up
shot 1-coach-chat
ui dump > "$out/1b.txt"
up
ui dump > "$out/1c.txt"
seen 1 "read today's brief"
seen 1 "Pace on your runs, by month"
seen 1 "Remember this?"

# Ask the coach something: the answer comes from the scripted stand-in, but the lookups and charts run on the app's real database.
# The Ask field floats at the bottom of the screen; if it cannot be found by its kind, tap where it is drawn.
ui tapfield || { read -r w h < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' '); adb shell input tap $((w * 4 / 10)) $((h * 925 / 1000)); }
sleep 2
adb shell input text "How%sis%smy%srunning"
sleep 1
shot 2-typed
ui dump > "$out/2-typed.txt"
ui tapdesc "Send" || adb shell input keyevent 66
ui wait "This is a sample answer" 90 || { echo "No answer arrived"; fail=1; }
sleep 3
shot 2-answer
ui dump > "$out/2a.txt"
up
shot 2-answer-charts
ui dump > "$out/2b.txt"
up
shot 2-answer-end
ui dump > "$out/2c.txt"
seen 2 "This is a sample answer"
seen 2 "Looked at"
seen 2 "Running distance, week by week"
seen 2 "Heart rate and pace along your last run"

# Settings and its pages. The keyboard is put away first, so it does not cover half of each page.
if adb shell dumpsys input_method | grep -q "mInputShown=true"; then adb shell input keyevent 4; sleep 2; fi
page settings
shot 3-settings
ui dump > "$out/3a.txt"
up
ui dump > "$out/3b.txt"
seen 3 "What is on this phone"
seen 3 "WHOOP"
seen 3 "Garmin"
page data
ui wait "WHOOP nights" 30 || true
shot 4-your-data
ui dump > "$out/4a.txt"
up
ui dump > "$out/4b.txt"
seen 4 "WHOOP nights"
seen 4 "Your runs, month by month"
page claude
shot 5-coach-ai
ui dump > "$out/5a.txt"
seen 5 "Spent this month"
page garmin
shot 6-garmin
ui dump > "$out/6a.txt"
seen 6 "Personal API"
page settings
ui tap "Privacy and your data"; sleep 3
ui tap "What the AI sees"
ui wait "WHAT DATA EXISTS" 30 || true
shot 7-what-the-ai-sees
ui dump > "$out/7a.txt"
seen 7 "WHAT DATA EXISTS"

adb logcat -d > "$out/logcat.txt"
echo "---- crashes, if any ----"
grep -A 45 "FATAL EXCEPTION" "$out/logcat.txt" | head -200
echo "---- the app's own log lines ----"
grep -E "PolsoDemo| E AndroidRuntime" "$out/logcat.txt" | tail -80
echo "---- what was on screen at each step ----"
for f in "$out"/*.txt; do [ "$f" = "$out/logcat.txt" ] && continue; echo "== $f"; head -70 "$f" | cut -c1-260; done
if grep -q "FATAL EXCEPTION" "$out/logcat.txt"; then echo "The app crashed"; fail=1; fi
if grep -q "LOOKUP FAILED" "$out/logcat.txt"; then echo "A lookup failed"; fail=1; fi
[ "$fail" = 0 ] && echo "SMOKE TEST PASSED ($kind)" || echo "SMOKE TEST FAILED ($kind)"
exit $fail
