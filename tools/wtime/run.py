"""Word timings for one or more reciters: python3 tools/wtime/run.py <reciter> [...]
For every ayah in data/audio/<reciter>.json the MP3Quran surah file is cut to the ayah's own span and the
app's recogniser (quran-asr-tiny, android/app/src/main/assets/qasr/model.onnx) is forced through the ayah's
letters (CTC alignment to known text, not recognition), which gives the moment each word starts.

Writes data/audio/w/<reciter>.json:
  {"v":1,"s":{"<surah>":["<ayah 1>","<ayah 2>",...]}}
each ayah a string of base-36 numbers joined by ".": the first word's start after the ayah's own start (the
timing file's row), then the gap from each word's start to the next one's, in hundredths of a second. An empty
string is an ayah the alignment was not sure of (the app then spreads its words by their letters).
Runs on CI (the dev sandbox cannot reach the audio host)."""
import json, os, sys, time, urllib.request, tempfile, subprocess
import numpy as np
sys.path.insert(0, os.path.dirname(__file__))
from walign import Model, align, spoken, RATE
from words import ayat, mk, ROOT

MIN_SCORE = -0.55   # mean log-prob per 40 ms frame of the aligned path; clean murattal sits near -0.03
PAD = 0.12          # seconds of the file kept around the ayah's span (the timing rows are rounded)
LEAD = 2            # hundredths taken off each start: CTC marks a letter a little after it begins

def b36(n):
    n = max(0, int(n)); d = '0123456789abcdefghijklmnopqrstuvwxyz'; o = ''
    while True:
        o = d[n % 36] + o; n //= 36
        if not n: return o

def fetch(url, path):
    for i in range(5):
        try:
            req = urllib.request.Request(url, headers={'User-Agent': 'ANORA-wordtimes/1'})
            with urllib.request.urlopen(req, timeout=120) as r, open(path, 'wb') as f:
                while True:
                    b = r.read(1 << 20)
                    if not b: break
                    f.write(b)
            return True
        except Exception as e:
            print('retry', url, e, flush=True); time.sleep(3 * (i + 1))
    return False

def pcm(path):
    raw = subprocess.run(['ffmpeg', '-v', 'quiet', '-i', path, '-ac', '1', '-ar', str(RATE), '-f', 's16le', '-'],
                         capture_output=True, check=True).stdout
    return np.frombuffer(raw, np.int16)

def reciter(key, model, A):
    src = json.load(open(os.path.join(ROOT, 'data', 'audio', key + '.json'), encoding='utf-8'))
    out, stats, tmp = {}, {'ok': 0, 'low': 0, 'miss': 0, 'sec': 0.0}, tempfile.mkdtemp()
    surahs = [int(x) for x in os.environ.get('SURAHS', '').split(',') if x] or range(1, 115)
    for s in surahs:
        rows = {r[0]: r for r in src['surahs'].get(str(s), [])}
        n = len(A[s]); res = [''] * n
        f = os.path.join(tmp, '%03d.mp3' % s)
        if not rows or not fetch(src['folder'] + '%03d.mp3' % s, f):
            stats['miss'] += n; out[str(s)] = res; print(key, s, 'no audio', flush=True); continue
        w = pcm(f); os.remove(f); dur = len(w) / RATE
        for a in range(1, n + 1):
            r = rows.get(a)
            if not r or r[1] is None: stats['miss'] += 1; continue
            t0 = r[1] / 1000.0; t1 = (r[2] / 1000.0) if r[2] is not None else dur
            if t1 <= t0: stats['miss'] += 1; continue
            lo = max(0.0, t0 - PAD); hi = min(dur, t1 + PAD)
            seg = w[int(lo * RATE):int(hi * RATE)].astype(np.float32) / 32768.0
            if len(seg) < RATE // 4: stats['miss'] += 1; continue
            raw = A[s][a - 1]; ws = [mk(x) for x in raw]
            lp = model.scores(seg)
            first, sc = align(lp, spoken(ws, raw))
            if first is None or sc < MIN_SCORE or any(x is None for x in first):
                stats['low'] += 1; continue
            # absolute starts (hundredths after the ayah's row start), never before the row nor going back
            st, prev = [], 0
            for fr in first:
                v = round((lo + fr * 0.04 - t0) * 100) - LEAD
                v = max(prev, v, 0); st.append(v); prev = v
            res[a - 1] = '.'.join([b36(st[0])] + [b36(st[i] - st[i - 1]) for i in range(1, len(st))])
            stats['ok'] += 1; stats['sec'] += t1 - t0
        out[str(s)] = res
        print(key, s, 'done', stats, flush=True)
    od = os.path.join(ROOT, 'data', 'audio', 'w'); os.makedirs(od, exist_ok=True)
    json.dump({'v': 1, 's': out}, open(os.path.join(od, key + '.json'), 'w', encoding='utf-8'), separators=(',', ':'))
    print('RESULT', key, json.dumps(stats), flush=True)

if __name__ == '__main__':
    M = Model(os.path.join(ROOT, 'android', 'app', 'src', 'main', 'assets', 'qasr', 'model.onnx'), threads=os.cpu_count() or 4)
    A = ayat()
    for k in sys.argv[1:]: reciter(k, M, A)
