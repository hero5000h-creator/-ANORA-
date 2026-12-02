#!/usr/bin/env bash
# Installs the R8-shrunk APK on the running emulator, opens the app, lets the page call its native
# plugins for a while, then fails if the app died, its own log shows code that R8 removed or renamed,
# or the page never drew (an empty WebView).
set -u
APK="$1"; PKG=app.anora.quran
adb install -r "$APK" || exit 1
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity"
sleep 45
# a background/foreground round trip exercises the resume path too
adb shell input keyevent KEYCODE_HOME; sleep 3
adb shell am start -W -n "$PKG/.MainActivity"; sleep 15
adb logcat -d > r8-logcat-all.txt
ok=1
PID=$(adb shell pidof "$PKG" | tr -d '\r')
if [ -z "$PID" ]; then echo "::error::the app is not running"; ok=0; fi
# only the app's own lines (the emulator's system apps log missing classes of their own) plus crash reports
{ [ -n "$PID" ] && adb logcat -d --pid="$PID"; grep -A30 "FATAL EXCEPTION" r8-logcat-all.txt | grep -B2 -A30 "$PKG"; } > r8-logcat.txt
if grep -E "FATAL EXCEPTION|ClassNotFoundException|NoSuchMethodError|NoSuchFieldError|AbstractMethodError|NoClassDefFoundError|not implemented on android|Unable to load plugin" r8-logcat.txt; then
  echo "::error::the shrunk app logged a missing class, method or plugin (see r8-logcat.txt)"; ok=0
fi
# the page must have drawn: the WebView's text shows up in the accessibility tree
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml r8-ui.xml >/dev/null 2>&1
N=$(grep -o 'text="[^"]\+"' r8-ui.xml 2>/dev/null | wc -l)
echo "text nodes on screen: $N"
if [ "${N:-0}" -lt 5 ]; then echo "::error::the page did not draw (only $N text nodes on screen)"; ok=0; fi
[ $ok = 1 ] && echo "R8 check passed" || exit 1
