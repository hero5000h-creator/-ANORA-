#!/usr/bin/env bash
# CI: the own Quran recogniser inside the app on an emulator. It must decode in its own process, and ending that
# process (as a native failure would) must leave the app running. One APK, or all the split APKs of a bundle.
set -u
PKG=app.anora.quran
OUT=${GITHUB_WORKSPACE:-.}/logcat.txt
adb install-multiple -r -g "$@" || exit 1
adb shell pm grant $PKG android.permission.RECORD_AUDIO || true
adb logcat -c
adb shell am start -W -n $PKG/.MainActivity --ez qasrSelfTest true
ok=""
for i in $(seq 1 120); do
  sleep 1
  if adb logcat -d -s qasr:* | grep -q "selftest ok"; then ok=1; break; fi
  if adb logcat -d -s qasr:* | grep -q "selftest failed\|model failed"; then break; fi
  adb shell pidof $PKG >/dev/null || break
done
# the harakat judge's model (when this build carries it), in its own process
mu=0
for f in "$@"; do unzip -l "$f" | grep -q assets/muaalem/model.tflite && mu=1; done
if [ "$mu" != 0 ]; then
  for i in $(seq 1 90); do
    adb logcat -d -s muaalem:* | grep -q "selftest" && break
    sleep 1
  done
fi
adb logcat -d > "$OUT"
adb logcat -d -b crash >> "$OUT"
grep -a "qasr" "$OUT" | tail -20
main=$(adb shell pidof $PKG | tr -d '\r')
asr=$(adb shell pidof $PKG:qasr | tr -d '\r')
echo "main=$main qasr=$asr"
[ -n "$ok" ] || { echo "::error::the recogniser self-test did not pass"; exit 1; }
if [ "$mu" != 0 ]; then
  grep -a "muaalem *:" "$OUT" | tail -8
  grep -aq "muaalem *:.*selftest ok" "$OUT" || { echo "::error::the harakat judge self-test did not pass"; exit 1; }
fi
[ -n "$main" ] || { echo "::error::the app is not running after the self-test"; exit 1; }
if [ -n "$asr" ]; then
  adb shell run-as $PKG kill -9 "$asr" || adb shell kill -9 "$asr" || true
  sleep 3
  main2=$(adb shell pidof $PKG | tr -d '\r')
  echo "after ending :qasr main=$main2"
  [ "$main2" = "$main" ] || { echo "::error::ending the recogniser's process took the app down"; exit 1; }
fi
echo "QASR EMULATOR OK"
