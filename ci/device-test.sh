#!/usr/bin/env bash
# Drives Termux Manager against a real Termux on a connected emulator. Screenshots go to screenshots/.
set -euo pipefail
trap 'echo "Stopped at line $LINENO"' ERR
APP=io.github.idea90.termuxmanager
mkdir -p screenshots

shot() { adb exec-out screencap -p > "screenshots/$1.png"; }

dump() {
  adb shell "rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml" > /dev/null 2>&1 || true
  adb shell cat /sdcard/ui.xml 2> /dev/null || true
}

# Waits until the text or description $1 is on screen. $2: seconds to wait.
wait_for() {
  for _ in $(seq "${2:-30}"); do
    if dump | grep -qF "\"$1\""; then return 0; fi
    sleep 1
  done
  echo "Not on screen: $1"
  dump | grep -oE '(text|content-desc)="[^"]+"' || true
  shot failure
  adb logcat -d | grep -iE "AndroidRuntime|termux" | tail -80
  exit 1
}

# Reading the screen can fail while something on it moves, so this tries again.
tap() {
  local node="" x1 y1 x2 y2
  wait_for "$1"
  for _ in $(seq 20); do
    node=$(dump | sed 's/></>\n</g' | grep -F "=\"$1\"" | tail -1) || true
    if [ -n "$node" ]; then break; fi
    sleep 1
  done
  if [ -z "$node" ]; then echo "Could not tap: $1"; shot failure; exit 1; fi
  read -r x1 y1 x2 y2 <<< "$(sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' <<< "$node")"
  adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2))
  sleep 2
}

in_termux() { adb shell "run-as com.termux files/usr/bin/bash -c 'export PREFIX=/data/data/com.termux/files/usr HOME=/data/data/com.termux/files/home PATH=/data/data/com.termux/files/usr/bin LD_LIBRARY_PATH=/data/data/com.termux/files/usr/lib TMPDIR=/data/data/com.termux/files/usr/tmp; $1'"; }

open_app() { adb shell am start -W -n "$APP/.MainActivity" > /dev/null; }

# A slow emulator can freeze its own launcher; that dialog would cover the app. Crashes are still found in the log below.
adb shell settings put global hide_error_dialogs 1
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null || true
adb install -r termux.apk
adb install -r TermuxManager.apk
adb shell pm grant com.termux android.permission.POST_NOTIFICATIONS || true

echo "== first start asks for the permission"
open_app
wait_for "Allow access to Termux"
shot 1-permission
adb shell pm grant "$APP" com.termux.permission.RUN_COMMAND

echo "== Termux unpacks itself on its first start"
adb shell am start -W -n com.termux/.app.TermuxActivity > /dev/null
for _ in $(seq 90); do
  if in_termux "command -v apt" > /dev/null 2>&1; then break; fi
  sleep 1
done
sleep 5

echo "== Termux still blocks other apps"
open_app
wait_for "One setting left" 40
shot 2-blocked
in_termux "mkdir -p ~/.termux; echo allow-external-apps=true > ~/.termux/termux.properties"

echo "== connected, without tmux"
tap "Check again"
wait_for "Get full session control" 40
wait_for "Tabs in Termux"
shot 3-sessions-no-tmux

echo "== packages"
tap "Packages"
wait_for "All" 60
tap "All"
wait_for "Remove apt" 60
shot 4-packages

echo "== a quiet script returns its output"
tap "Scripts"
tap "New script"
tap "Name"
adb shell input text "Hello"
# The keyboard moves the sheet, so close it before looking for the next field.
adb shell input keyevent KEYCODE_BACK
sleep 2
tap "Command"
adb shell input text 'echo\ sum-\$\(\(40+2\)\)'
adb shell input keyevent KEYCODE_BACK
sleep 1
tap "Quiet"
shot 5-script-editor
tap "Save"
tap "Run Hello"
wait_for "sum-42"
shot 6-script-output
adb shell input keyevent KEYCODE_BACK
sleep 1

echo "== monitor"
tap "Monitor"
wait_for "CPU used by Termux"
sleep 5
shot 7-monitor

echo "== tmux sessions"
in_termux "yes | pkg install -y tmux" > screenshots/pkg.log 2>&1 || true
if in_termux "command -v tmux" > /dev/null 2>&1; then
  tap "Sessions"
  tap "New session"
  tap "Name (optional)"
  adb shell input text "work"
  adb shell input keyevent KEYCODE_BACK
  sleep 1
  tap "Create"
  wait_for "work"
  shot 8-sessions
  tap "work"
  wait_for "Type into this session"
  sleep 3
  shot 9-session
  adb shell input keyevent KEYCODE_BACK
  sleep 1

  echo "== session timer"
  tap "Session timer"
  tap "15m"
  shot 11-session-timer
  tap "Save"
  wait_for "Closes Termux after 15 minutes without activity"
  # The shortest choice is too long to wait for here.
  in_termux "echo 1 1 > ~/.termux-manager/idle.conf"

  tap "Open work in Termux"
  sleep 4
  shot 10-termux-tab
  front=$(adb shell dumpsys activity activities | grep topResumedActivity)
  echo "$front"
  grep -qF com.termux/ <<< "$front"

  # tmux is open in Termux and redraws its clock every minute, which must not count as activity.
  for _ in $(seq 50); do
    if in_termux "cat ~/.termux-manager/closed" 2> /dev/null; then break; fi
    sleep 5
  done
  in_termux "cat ~/.termux-manager/closed" > /dev/null
  sleep 10
  shot 12-after-timer
  if in_termux "ps -eo args=" | grep -E "tmux|bash -l|login"; then echo "Still running after the timer"; exit 1; fi
  if adb shell dumpsys activity services com.termux | grep "ServiceRecord.*TermuxService"; then exit 1; fi
  echo "The timer closed Termux"
else
  echo "::warning::tmux could not be installed on the emulator, so tmux screens were not tested"
  tail -5 screenshots/pkg.log
fi

if adb logcat -d | grep -A20 "FATAL EXCEPTION" | grep "$APP"; then exit 1; fi
echo "All good"
