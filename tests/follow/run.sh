#!/bin/bash
# Follow-along replay of every recording in a set: node, Java and the ONNX Runtime jar needed (see README.md).
# tests/follow/run.sh <set dir: *.s16 + *.truth.json> <out dir> [jobs]
set -e
SET=$(realpath "$1"); OUT=$(mkdir -p "$2" && realpath "$2"); JOBS=${3:-2}
ROOT=$(cd "$(dirname "$0")/../.." && pwd); J=$ROOT/android/app/src/main/java/app/anora/quran
ORT=${ORT_JAR:-/tmp/fh/ort.jar}
rm -rf "$OUT/cls"; javac -nowarn -encoding UTF-8 -cp "$ORT" -d "$OUT/cls" $J/QuranAsr.java $J/QuranListen.java $J/QuranTrack.java $J/Muaalem.java $J/Sounds.java $J/QuranAlign.java $J/HarakatAsr.java $ROOT/tests/follow/Bridge.java 2>&1 | grep -v '^Picked up' >&2 || true
[ -f "$OUT/cls/Bridge.class" ] || { echo 'the recogniser did not compile' >&2; exit 1; }
[ -f "$ROOT/www/index.html" ] || (cd "$ROOT" && npm run build >/dev/null)
# the app's model, joined from its parts as the phone does (MODEL= another .onnx, with its .fb beside it if a FastConformer)
if [ -z "$MODEL" ]; then A=$ROOT/android/app/src/main/assets/qasr; cat "$A"/model.onnx.* > "$OUT/model.onnx"; cp "$A/model.fb" "$OUT/model.fb"; export MODEL=$OUT/model.onnx; fi
rm -f "$OUT"/*.case.json "$OUT"/*.run.json; for t in "$SET"/*.truth.json; do n=$(basename "$t" .truth.json)
  python3 - "$t" "$SET/$n.s16" "$OUT/$n.case.json" "$ORT:$OUT/cls" "$ROOT" <<'PY'
import json,sys,os
t=json.load(open(sys.argv[1]));g,j=t['first'].split(':')
c={'audio':sys.argv[2],'truth':sys.argv[1],'model':os.environ['MODEL'],'cp':sys.argv[4],
   'page':t.get('page'),'firstKey':t['first']}
json.dump(c,open(sys.argv[3],'w'))
PY
done
ls "$OUT"/*.case.json | xargs -P "$JOBS" -I{} sh -c 'n=$(basename {} .case.json); node '"$ROOT"'/tests/follow/drive.js {} '"$OUT"'/$n.run.json >'"$OUT"'/$n.log 2>&1 || echo "FAILED $n"'
python3 "$ROOT/tests/follow/score.py" "$OUT" --json "$OUT/score.json"
