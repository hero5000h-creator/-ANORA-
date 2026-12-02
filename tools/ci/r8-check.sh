#!/usr/bin/env bash
# Installs the R8-shrunk APK on the running emulator, opens the app, lets the page call its native
# plugins for a while, then fails if the app died or the log shows code that R8 removed or renamed.
set -u
APK="$1"; PKG=app.anora.quran
adb install -r "$APK" || exit 1
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity"
sleep 45
# a second start after a background/foreground round trip exercises the resume path too
adb shell input keyevent KEYCODE_HOME; sleep 3
adb shell am start -W -n "$PKG/.MainActivity"; sleep 15
adb logcat -d > r8-logcat.txt
ok=1
if ! adb shell pidof "$PKG" >/dev/null; then echo "::error::the app is not running"; ok=0; fi
if grep -E "FATAL EXCEPTION|ClassNotFoundException|NoSuchMethodError|NoSuchFieldError|AbstractMethodError|NoClassDefFoundError|not implemented on android|Unable to load plugin|Plugin .* not found" r8-logcat.txt; then
  echo "::error::the shrunk app logged a missing class, method or plugin (see r8-logcat.txt)"; ok=0
fi
grep -E "Capacitor.*(Registering plugin|Loaded plugin)|Capacitor/Console" r8-logcat.txt | head -40
[ $ok = 1 ] && echo "R8 check passed" || exit 1
