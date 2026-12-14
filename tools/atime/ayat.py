"""Ayah timings for a recitation that MP3Quran serves without them: python3 tools/atime/ayat.py <key> <folder-url> <name>
Each surah file is scored by the alignment model (quran-asr-small, walign.default_model()) in overlapping windows, then
the ayat are found one after another: each ayah's letters are forced through the frames that follow the previous ayah
(CTC Viterbi with a free start, so the isti'adha, the basmala or a pause before it are passed over, and a free end).
An ayah starts a little before its first letter and runs to the next ayah's start, as MP3Quran's own timing rows do.

Writes data/audio/<key>.json in the app's format: {"reader","folder","surahs":{"1":[[ayah,start_ms,end_ms],...]},"sizes"}.
CHECK=<key> instead compares the method with a reciter that has MP3Quran timings (SURAHS=1,36,... to limit it).
Runs on CI (the dev sandbox cannot reach the audio host)."""
import json, os, sys, tempfile, urllib.request, time
import numpy as np
sys.path.insert(0, os.path.join(os.path.dirname(__file__), '..', 'wtime'))
from walign import Model, spoken, RATE, LET, default_model
from words import ayat, mk, ROOT
from run import fetch, pcm

WIN, CTX = 30.0, 2.0      # seconds scored at once, and context kept on each side (dropped when stitching)
FR = 0.04                 # one frame of the model's output
LEAD = 0.35               # seconds before an ayah's first letter where its row starts
GARB = 0.6                # cost per frame of speech passed over before an ayah's first letter
OK = -1.2                 # mean log-prob per frame below which an ayah's place is not trusted
GROUP = 3                 # ayat aligned together (only the first is kept each time)
BASM = []                 # the basmala's letters, filled in at start
ISTI = []                 # the isti'adha's letters, filled in at start

def scores(model, w):
    """log-probs of the whole file, scored in windows with context so each frame sees speech on both sides"""
    n, step, ctx = len(w), int(WIN * RATE), int(CTX * RATE)
    out = []
    for a in range(0, n, step):
        lo, hi = max(0, a - ctx), min(n, a + step + ctx)
        lp = model.scores(w[lo:hi].astype(np.float32) / 32768.0)
        f0 = int(round((a - lo) / RATE / FR)); f1 = f0 + int(round((min(n, a + step) - a) / RATE / FR))
        out.append(lp[f0:min(f1, len(lp))])
    return np.concatenate(out)

def labels(words):
    lab = []
    for w in words:
        for c in w:
            k = LET.find(c)
            if k >= 0: lab.append(k + 1)
    return lab

def find(lp, lab, n1=None):
    """free-start, free-end CTC Viterbi of the letters over lp: (first letter frame, last frame of the first n1 letters
    (all of them when n1 is None), score). A group of ayat is aligned together and only the first is kept: a look-alike
    of one ayah elsewhere must then also be followed by the right ayat to win."""
    T, L = len(lp), len(lab)
    if L == 0 or T < L: return None
    blank = np.logaddexp(lp[:, 0], lp[:, 30])
    S = 2 * L + 1
    NEG = np.float32(-1e9)
    em = np.empty((T, S), np.float32); em[:, 0::2] = blank[:, None]; em[:, 1::2] = lp[:, lab]
    skip = np.zeros(S, bool)
    for s in range(3, S, 2): skip[s] = lab[(s - 1) // 2] != lab[(s - 3) // 2]
    dp = np.full(S, NEG, np.float32); dp[0] = em[0, 0]; dp[1] = em[0, 1]
    n1 = L if n1 is None else n1
    mine = np.zeros(S, bool); mine[1:2 * n1:2] = True   # the states of the first ayah's letters
    st = np.zeros(S, np.int32)            # frame where the path's first letter is emitted
    fst = np.zeros(S, np.int32)           # frame of the path's last letter so far
    best, bt = NEG, None
    # what comes before the ayah is passed over at a price: silence almost free, speech about GARB a frame, so the
    # earliest place where the letters fit wins over a later look-alike (a repeated phrase, the next ayah)
    pre = np.concatenate(([0.0], np.cumsum(np.maximum(blank, -GARB))))
    for t in range(1, T):
        a = dp; b = np.concatenate(([NEG], dp[:-1])); c = np.concatenate(([NEG, NEG], dp[:-2])); c = np.where(skip, c, NEG)
        sb = np.concatenate(([0], st[:-1])); sc = np.concatenate(([0, 0], st[:-2])); sb[1] = t   # the first letter starts now
        fb = np.concatenate(([0], fst[:-1])); fc = np.concatenate(([0, 0], fst[:-2]))
        m = np.maximum(np.maximum(a, b), c)
        pick_b = (m == b) & (m != a); pick_c = (m == c) & (m != a) & (m != b)
        st = np.where(pick_c, sc, np.where(pick_b, sb, st)); fst = np.where(pick_c, fc, np.where(pick_b, fb, fst))
        dp = m + em[t]
        # free start: the ayah may begin at any frame (what came before costs nothing); its first letter comes after a blank
        if pre[t] + em[t, 0] > dp[0]: dp[0] = pre[t] + em[t, 0]; st[0] = t
        fst = np.where(mine & (dp > NEG / 2), t, fst)
        # free end: the best place to have finished all the letters (the silence after them costs almost nothing)
        e = max(dp[S - 1], dp[S - 2])
        if e > best:
            best = e; k = S - 1 if dp[S - 1] >= dp[S - 2] else S - 2; bt = (int(st[k]), int(fst[k]), t)
    if bt is None: return None
    s0, s1, te = bt
    return s0, s1, float(best - pre[s0]) / max(1, s1 - s0 + 1)

def surah_rows(lp, A, s):
    """the ayat of one surah, one after another: [[ayah, start_ms, end_ms], ...] and their scores"""
    n, cur, out, sc = len(A[s]), 0, [], []
    L = [labels(spoken([mk(x) for x in raw], raw)) for raw in A[s]]
    # the basmala the reciter reads before the first ayah (not an ayah but in Al-Fatiha, none before At-Tawba) is
    # passed first: Ar-Rahman's first ayah is a word of it
    # the isti'adha some reciters read at the start of a surah file is passed the same way
    nxt = BASM if s not in (1, 9) else L[0]
    r = find(lp[:int(25 / FR)], ISTI + nxt, len(ISTI))
    if r and r[2] > -0.6: cur = r[1] + 1
    if s not in (1, 9):
        r = find(lp[cur:cur + int((len(BASM) * .35 + 60) / FR)], BASM + L[0], len(BASM))
        if r and r[2] > -0.6: cur = cur + r[1] + 1
    for a in range(1, n + 1):
        grp = L[a - 1:a + GROUP - 1]; lab = sum(grp, [])
        # the window: generous for the group's length (a slow reading, a pause, the isti'adha first)
        span = int((len(lab) * 0.35 + 25) / FR) * (2 if a == 1 else 1)
        r = find(lp[cur:cur + span], lab, len(grp[0]))
        if r is None: out.append([a, None, None]); sc.append(-99); continue
        f0, f1, q = r
        out.append([a, cur + f0, cur + f1]); sc.append(q); cur = cur + f1 + 1
    # an ayah the model is not sure of is left out: the app spreads the missing ones between their sure neighbours
    # by their letters (audFill), which beats a wrong place
    rows, T = [], len(lp)
    keep = [o[1] is not None and q >= OK for o, q in zip(out, sc)]
    for i, (a, f0, f1) in enumerate(out):
        if not keep[i]: continue
        st = int(round((f0 * FR - LEAD) * 1000))
        if rows: st = max(rows[-1][2] if rows[-1][0] == a - 1 else rows[-1][1] + 1, st)
        st = max(0, st)
        if i + 1 < len(out) and keep[i + 1]: en = int(round((out[i + 1][1] * FR - LEAD) * 1000))
        elif i + 1 < len(out): en = int(round((f1 * FR + 0.4) * 1000))
        else: en = int(round(T * FR * 1000))
        rows.append([a, st, max(st + 1, en)])
    return rows, sc

def size(url):
    for i in range(3):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, method='HEAD', headers={'User-Agent': 'ANORA/0.1'}), timeout=60) as r:
                return int(r.headers.get('Content-Length') or 0)
        except Exception as e:
            print('retry', url, e); time.sleep(2 * (i + 1))
    return 0

def run(folder, surahs, model, A):
    tmp = tempfile.mkdtemp(); S, Z, low = {}, {}, []
    for s in surahs:
        f = os.path.join(tmp, '%03d.mp3' % s)
        if not fetch(folder + '%03d.mp3' % s, f): print('no audio', s, flush=True); continue
        Z[str(s)] = os.path.getsize(f)
        w = pcm(f); os.remove(f)
        lp = scores(model, w)
        rows, sc = surah_rows(lp, A, s)
        S[str(s)] = rows
        bad = [a for a, q in zip(range(1, len(sc) + 1), sc) if q < -1.2]
        low += [(s, a) for a in bad]
        print('surah', s, 'ayat', len(rows), '/', len(A[s]), 'low', bad[:12], 'median score %.3f' % float(np.median(sc)), flush=True)
    return S, Z, low

if __name__ == '__main__':
    M = Model(default_model(), threads=os.cpu_count() or 4)
    A = ayat()
    BASM[:] = labels(spoken([mk(x) for x in A[1][0]], A[1][0]))
    ISTI[:] = labels([mk(x) for x in 'أعوذ بالله من الشيطان الرجيم'.split()])
    surahs = [int(x) for x in os.environ.get('SURAHS', '').split(',') if x] or list(range(1, 115))
    chk = os.environ.get('CHECK')
    if chk:
        ref = json.load(open(os.path.join(ROOT, 'data', 'audio', chk + '.json'), encoding='utf-8'))
        S, _, _ = run(ref['folder'], surahs, M, A)
        errs = []
        for s, rows in S.items():
            R = {r[0]: r for r in ref['surahs'].get(s, [])}
            es = [st - R[a][1] for a, st, en in rows if a in R and R[a][1] is not None]
            errs += [abs(x) for x in es]
            if es: print('surah', s, 'start error ms: median', int(np.median(es)), 'abs p90', int(np.percentile(np.abs(es), 90)), 'first rows', [(a, st, R[a][1]) for a, st, en in rows[:3] if a in R], flush=True)
        e = np.array(errs)
        print('CHECK', chk, 'ayat', len(e), 'median start error ms', int(np.median(e)), 'p90', int(np.percentile(e, 90)), 'within 0.5 s %.1f%%' % (100 * np.mean(e < 500)), flush=True)
        sys.exit(0)
    key, folder, name = sys.argv[1], sys.argv[2], sys.argv[3]
    if not folder.endswith('/'): folder += '/'
    S, Z, low = run(folder, surahs, M, A)
    n = sum(len(v) for v in S.values())
    print('RESULT', key, 'ayat', n, 'low', len(low), low[:40], flush=True)
    if n < 5600: sys.exit('timings incomplete: %d ayat' % n)
    json.dump({'reader': name, 'folder': folder, 'surahs': S, 'sizes': Z},
              open(os.path.join(ROOT, 'data', 'audio', key + '.json'), 'w', encoding='utf-8'), ensure_ascii=False, separators=(',', ':'))
