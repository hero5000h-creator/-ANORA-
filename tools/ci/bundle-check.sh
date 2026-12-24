#!/usr/bin/env bash
# What a phone gets from the Google Play bundle: makes the APKs Play would make for one phone (bundletool, the tool
# Play itself uses), fails unless the harakat judge's model is in them, whole and uncompressed (MuaalemService reads it
# in place; compressed, the setting would silently not show), and prints the download size.
#   tools/ci/bundle-check.sh app-release.aab arm64-v8a <out dir> [keystore password alias]
set -euo pipefail
AAB=$1 ABI=$2 OUT=$3
V=1.18.3 SHA=a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29
JAR=${RUNNER_TEMP:-/tmp}/bundletool-$V.jar
[ -f "$JAR" ] || curl -fsSL --retry 5 --retry-delay 5 -o "$JAR" "https://github.com/google/bundletool/releases/download/$V/bundletool-all-$V.jar"
echo "$SHA  $JAR" | sha256sum -c -
rm -rf "$OUT"; mkdir -p "$OUT"
echo "{\"supportedAbis\":[\"$ABI\"],\"supportedLocales\":[\"ar\"],\"screenDensity\":420,\"sdkVersion\":34}" > "$OUT/device.json"
KEY=()
[ $# -ge 6 ] && KEY=(--ks "$4" --ks-pass "pass:$5" --ks-key-alias "$6" --key-pass "pass:$5")
java -jar "$JAR" build-apks --bundle "$AAB" --output "$OUT/app.apks" --device-spec "$OUT/device.json" "${KEY[@]}"
unzip -q -j "$OUT/app.apks" 'splits/*.apk' -d "$OUT/splits"
python3 - "$OUT/splits" "$(dirname "$0")/../muaalem.sh" <<'PY'
import sys, glob, zipfile, hashlib, re
want = dict(re.findall(r'^get \S+ (\S+) ([0-9a-f]{64})', open(sys.argv[2]).read(), re.M))
got = {}
for f in glob.glob(sys.argv[1] + '/*.apk'):
    z = zipfile.ZipFile(f)
    for i in z.infolist():
        if i.filename.startswith('assets/muaalem/'):
            n = i.filename.split('/')[-1]
            got[n] = (i.compress_type == zipfile.ZIP_STORED, hashlib.sha256(z.read(i)).hexdigest())
            print(f.split('/')[-1], i.filename, i.file_size, 'stored' if got[n][0] else 'compressed')
bad = [n for n, h in want.items() if got.get(n) != (True, h)]
if not want or bad:
    print('::error::the harakat judge is not whole and uncompressed in what Google Play sends:', ', '.join(bad))
    sys.exit(1)
PY
# Tilawa's judge: its engine and its three files, whole (tools/tilawa.sh)
python3 - "$OUT/splits" "$(dirname "$0")/../tilawa.sh" <<'PY'
import sys, glob, zipfile, hashlib, re
want = dict(re.findall(r'^get \S+ (\S+) ([0-9a-f]{64})', open(sys.argv[2]).read(), re.M))
got, lib = {}, False
for f in glob.glob(sys.argv[1] + '/*.apk'):
    z = zipfile.ZipFile(f)
    for i in z.infolist():
        if i.filename.startswith('assets/tilawa-v6/'): got[i.filename.split('/')[-1]] = hashlib.sha256(z.read(i)).hexdigest()
        if i.filename.endswith('/libtilawa.so'): lib = True
bad = [n for n, h in want.items() if got.get(n) != h]
if not want or bad or not lib:
    print("::error::Tilawa's judge is not whole in what Google Play sends:", ', '.join(bad) or 'libtilawa.so')
    sys.exit(1)
print("Tilawa's judge is in what Google Play sends:", ', '.join(sorted(got)), '+ libtilawa.so')
PY
SIZE=$(java -jar "$JAR" get-size total --apks "$OUT/app.apks" --device-spec "$OUT/device.json" | tail -1 | cut -d, -f2 | tr -cd 0-9)  # (its lines end in CR LF)
LINE="Google Play download on a $ABI phone: $((SIZE / 1000000)) MB (bundle file $(($(stat -c %s "$AAB") / 1000000)) MB; limit 500 MB, over 200 MB Play asks before using mobile data)"
echo "$LINE"
[ -z "${GITHUB_STEP_SUMMARY:-}" ] || echo "$LINE" >> "$GITHUB_STEP_SUMMARY"
[ "$SIZE" -lt 500000000 ] || { echo "::error::over Google Play's 500 MB limit"; exit 1; }
