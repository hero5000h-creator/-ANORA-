#!/usr/bin/env bash
# Installs the R8-shrunk APK on the running emulator, opens the app, lets the page call its native
# plugins for a while, calls each plugin method the page uses (r8-probe.mjs), then fails if the app died,
# a plugin call did not answer, its own log shows code that R8 removed or renamed, or the page never drew.
set -u
APK="$1"; PKG=app.anora.quran
adb install -r "$APK" || exit 1
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity"
sleep 45
# a background/foreground round trip exercises the resume path too
adb shell input keyevent KEYCODE_HOME; sleep 3
adb shell am start -W -n "$PKG/.MainActivity"; sleep 15
ok=1
# call every native plugin the page uses through the web view's devtools (the check build turns them on)
SOCK=$(adb shell cat /proc/net/unix | tr -d '\r' | grep -o 'webview_devtools_remote_[0-9]*' | head -1)
if [ -n "$SOCK" ] && adb forward tcp:9222 "localabstract:$SOCK"; then
  node "$(dirname "$0")/r8-probe.mjs" 9222 > r8-probe.txt 2>&1; rc=$?
  cat r8-probe.txt; [ $rc = 0 ] || ok=0
  # the rolled page turn in the real web view (reports only: an emulator's GPU is not a phone's)
  node "$(dirname "$0")/turn-probe.mjs" 9222 > turn-probe.txt 2>&1; cat turn-probe.txt
else
  echo "::error::the web view's devtools socket is not there, so the plugins could not be probed"; ok=0
fi
sleep 3
adb logcat -d > r8-logcat-all.txt
PID=$(adb shell pidof "$PKG" | tr -d '\r')
if [ -z "$PID" ]; then
  echo "::error::the app is not running"; ok=0
  # say why it went: a native crash, the low-memory killer or a WebView renderer kill leave no Java trace
  echo "---- how the app went away ----"
  grep -E "Fatal signal|tombstone|lowmemorykiller|lmkd|ActivityManager: (Process|Killing) .*$PKG|$PKG.* died|Render process|renderer.*(crash|gone|kill)" r8-logcat-all.txt | tail -n 40
fi
# only the app's own lines (the emulator's system apps log missing classes of their own) plus crash reports
{ [ -n "$PID" ] && adb logcat -d --pid="$PID"; grep -A30 "FATAL EXCEPTION" r8-logcat-all.txt | grep -B2 -A30 "$PKG"; } > r8-logcat.txt
if grep -E "FATAL EXCEPTION|ClassNotFoundException|NoSuchMethodError|NoSuchFieldError|AbstractMethodError|NoClassDefFoundError|not implemented on android|Unable to load plugin|Unable to execute plugin method|Serious error executing plugin" r8-logcat.txt; then
  echo "::error::the shrunk app logged a missing class, method or plugin (see r8-logcat.txt)"; ok=0
fi
# the page must have drawn: a blank WebView is one flat colour, a drawn mushaf page has many
adb exec-out screencap -p > r8-screen.png
python3 - <<'PY' > r8-colours.txt
import zlib, struct
d = open('r8-screen.png', 'rb').read(); i = 8; w = h = 0; idat = b''
while i < len(d):
    n, t = struct.unpack('>I4s', d[i:i+8]); c = d[i+8:i+8+n]; i += 12 + n
    if t == b'IHDR': w, h, bd, ct = struct.unpack('>IIBB', c[:10])
    elif t == b'IDAT': idat += c
raw = zlib.decompress(idat); bpp = 4 if ct == 6 else 3; stride = w * bpp
# sample the raw scanlines (filters make exact pixels fuzzy, but a flat screen still gives very few distinct values)
seen = set()
for y in range(h // 4, 3 * h // 4, 7):
    row = raw[y * (stride + 1) + 1:(y + 1) * (stride + 1)]
    for x in range(0, len(row) - bpp, bpp * 5): seen.add(row[x:x + 3])
print(len(seen))
PY
C=$(cat r8-colours.txt); echo "distinct colour samples on screen: $C"
if [ "${C:-0}" -lt 40 ]; then echo "::error::the page looks blank (only $C distinct colours)"; ok=0; fi
echo "---- last lines the app logged ----"; tail -n 60 r8-logcat.txt
[ $ok = 1 ] && echo "R8 check passed" || exit 1
