"""Test recitations with known mistakes, for the follow-along replay (tests/follow).

Real reciters' ayat (everyayah.com, one file per ayah) are cut into words by forced alignment with the app's own
recogniser (tools/wtime/walign.py), and put together again as a reader would read them, with mistakes put in on
purpose at known words:
  sub   another word said in the word's place (a close word of the Quran when there is one: قال for قيل)
  omit  the word left out
  rep   not a mistake: the reader stops and reads the last three words again (common while memorising)
After a sub or omit the reader reads two more words, stops, and goes back two words before the mistake to read on
right (as the app asks), so the clip is the same whether the app caught the mistake or not.
The audio is made to sound like a phone in a room (band limits, room echo, noise) at a chosen level.

python3 tests/follow/synth.py <out dir> [reciter:page:events:style ...]
Writes <name>.s16 (16 kHz mono s16le), <name>.truth.json and <name>.case.json per clip.
"""
import json, os, random, subprocess, sys, urllib.request
import numpy as np
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
sys.path.insert(0, os.path.join(ROOT, 'tools', 'wtime'))
from walign import Model, align, spoken, RATE, load, default_model
from words import mk

CACHE = os.environ.get('EA_CACHE', '/tmp/fh/ea')
EA = {'husary': 'Husary_128kbps', 'minshawi': 'Minshawy_Murattal_128kbps', 'alafasy': 'Alafasy_128kbps',
      'basfar': 'Abdullah_Basfar_64kbps', 'ayyoub': 'Muhammad_Ayyoub_128kbps', 'rifai': 'Hani_Rifai_192kbps'}

def pages():
    """the app's own page walk (src/k.js): for each ayah (global id from 1) its page and its words as the page has them"""
    src = open(os.path.join(ROOT, 'src', 'k.js'), encoding='utf-8').read()
    K = json.loads(src[src.index('['):src.rstrip().rstrip(';').rindex(']') + 1])
    AW, PG = [None, []], [None, None]
    for p, pg in enumerate(K, 1):
        for ln in pg:
            if ln[0] != 't': continue
            for t in ln[6]:
                x = t if isinstance(t, str) else t[0]
                if '۝' in x: AW.append([]); PG.append(None)
                else:
                    if PG[-1] is None: PG[-1] = p
                    AW[-1].append(x)
    AW.pop(); PG.pop()
    meta = open(os.path.join(ROOT, 'src', 'data.js'), encoding='utf-8').read()
    import re
    counts = [int(m) for m in re.findall(r'\["[^"]+",(\d+),\d+,\d+\]', meta[meta.index('"surahs":'):])][:114]
    SA = [None]
    for s, n in enumerate(counts, 1):
        for a in range(1, n + 1): SA.append((s, a))
    return AW, PG, SA

def fetch(url, path):
    if os.path.exists(path) and os.path.getsize(path) > 1000: return True
    os.makedirs(os.path.dirname(path), exist_ok=True)
    for i in range(4):
        try:
            req = urllib.request.Request(url, headers={'User-Agent': 'follow-test/1'})
            with urllib.request.urlopen(req, timeout=60) as r: b = r.read()
            open(path, 'wb').write(b); return True
        except Exception as e:
            print('retry', url, e, flush=True)
    return False

class Ayah:
    """one ayah's audio, cut into words: piece j = samples [cut[j], cut[j+1])"""
    def __init__(s, w, starts, end, ends):
        s.w = w; s.cut = starts + [end]; s.ends = ends

def voiced_end(w):
    e = np.sqrt(np.convolve(w * w, np.ones(160) / 160, 'same'))
    thr = max(0.004, e.max() * 0.04)
    idx = np.where(e > thr)[0]
    return int(idx[-1]) if len(idx) else len(w)

def squeeze(w, keep=0.6):
    """long silences inside an ayah (a reciter's breath) cut to keep seconds: word ends are then where the voice ends"""
    H = RATE // 100
    e = np.sqrt(np.add.reduceat(w * w, np.arange(0, len(w), H)) / H)
    thr = max(0.003, np.percentile(e, 95) * 0.03)
    quiet = e < thr
    out, run, i = [], 0, 0
    for k in range(len(e)):
        run = run + 1 if quiet[k] else 0
        if run * H <= keep * RATE: out.append(w[k * H:(k + 1) * H])
    return np.concatenate(out)

def ayah(model, rec, gid, AW, SA):
    s, a = SA[gid]
    f = os.path.join(CACHE, rec, '%03d%03d.mp3' % (s, a))
    if not fetch('https://everyayah.com/data/%s/%03d%03d.mp3' % (EA[rec], s, a), f): return None
    w = squeeze(load(f))
    words = AW[gid]
    m = [mk(x) for x in words]
    lp = model.scores(w)
    first, score = align(lp, spoken(m, words))
    if first is None or any(x is None for x in first) or score < -0.6: return None
    # a reciter who says part of the ayah twice (common in murattal recordings) cannot be cut into words: what the
    # model writes between one word's start and the next must be about that word, no more
    from oracle import words_timed
    for j in range(len(m)):
        a_, b_ = first[j], (first[j + 1] if j + 1 < len(m) else len(lp))
        said_ = ''.join(x for x, _ in words_timed(lp[a_:b_], 0))
        if len(said_) > len(m[j]) + 4: print('  said more than the word', gid, m[j], said_, flush=True); return None
    st = [max(0, int((x * 0.04 - 0.03) * RATE)) for x in first]
    for i in range(1, len(st)): st[i] = max(st[i], st[i - 1] + 1)
    end = min(len(w), voiced_end(w) + int(0.12 * RATE))
    from oracle import forced_last
    last = forced_last(lp, spoken(m, words))
    # where each word's voice ends: a little after its last letter (CTC marks a letter late, and the letter lasts)
    ends = [min(len(w), int(((x if x is not None else first[i]) + 1) * 0.04 * RATE) + int(0.1 * RATE)) for i, x in enumerate(last)]
    return Ayah(w, st, max(end, st[-1] + int(0.2 * RATE)), ends), m

def trim(x):
    e = np.sqrt(np.convolve(x * x, np.ones(160) / 160, 'same'))
    idx = np.where(e > max(0.004, e.max() * 0.05))[0]
    return x[max(0, idx[0] - 800):idx[-1] + 1600] if len(idx) else x

def lev(a, b):
    p = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        c = [i]
        for j, y in enumerate(b, 1): c.append(min(c[-1] + 1, p[j] + 1, p[j - 1] + (x != y)))
        p = c
    return p[-1]

def degrade(x, style, rnd):
    """a phone in a room: band limits, a little room echo, noise at the given level (dB below the voice)"""
    # (a phone records at 16 kHz up to about 7-8 kHz: the band is cut there, not at a telephone line's 3.4 kHz,
    # which takes away the very sounds (س ش ث ف) that tell many words apart)
    if style == 'clean': snr, fl = 35, 'highpass=f=80'
    elif style == 'phone': snr, fl = 24, 'highpass=f=120,lowpass=f=7000,aecho=0.8:0.5:30:0.2'
    else: snr, fl = 15, 'highpass=f=150,lowpass=f=6000,aecho=0.8:0.6:40|75:0.3|0.2'
    raw = (np.clip(x, -1, 1) * 32767).astype(np.int16).tobytes()
    y = subprocess.run(['ffmpeg', '-v', 'quiet', '-f', 's16le', '-ar', str(RATE), '-ac', '1', '-i', '-', '-af', fl,
                        '-f', 's16le', '-'], input=raw, capture_output=True, check=True).stdout
    y = np.frombuffer(y, np.int16).astype(np.float32) / 32768
    y = y[:len(x)] if len(y) >= len(x) else np.pad(y, (0, len(x) - len(y)))
    v = np.sqrt(np.mean(y[np.abs(y) > 0.01] ** 2)) if np.any(np.abs(y) > 0.01) else 0.1
    n = rnd.standard_normal(len(y)).astype(np.float32)
    # brown-ish room noise: mostly low hum, some hiss
    n = np.convolve(n, np.ones(8) / 8, 'same') * 0.7 + n * 0.3
    n *= v / (10 ** (snr / 20)) / (np.sqrt(np.mean(n ** 2)) + 1e-9)
    y = y + n
    # a reader holds the phone a little further away now and then: the level drifts by up to 6 dB
    g = 10 ** ((np.sin(np.arange(len(y)) / RATE / 7.0 * 2 * np.pi) * 3 - 3) / 20)
    return (y * g * (0.5 / max(0.05, np.abs(y).max()))).astype(np.float32)

def build(model, AW, PG, SA, rec, page, nev, style, seed, maxsec=50):
    rnd = random.Random(seed); nrnd = np.random.default_rng(seed)
    ids = [g for g in range(1, len(PG)) if PG[g] == page]
    A, M = [], []
    tot = 0
    for g in ids:
        r = ayah(model, rec, g, AW, SA)
        if r is None: print('  ayah not aligned', g, flush=True); break
        A.append((g, r[0])); M.append(r[1])
        tot += len(r[0].w) / RATE
        if tot > maxsec: break
    if not A: return None
    # the words in reading order: (gid, j, mk)
    seq = [(g, j, M[k][j]) for k, (g, ay) in enumerate(A) for j in range(len(ay.cut) - 1)]
    piece = {}
    for g, ay in A:
        for j in range(len(ay.cut) - 1): piece[(g, j)] = ay.w[ay.cut[j]:ay.cut[j + 1]]
    lead = {g: ay.w[:ay.cut[0]] for g, ay in A}
    ayd = {g: ay for g, ay in A}
    wend = {(g, j): ay.ends[j] for g, ay in A for j in range(len(ay.cut) - 1)}
    # a word bank for what is said in a word's place: the reciter's words from the other ayat of the clip and the
    # ayat around it (a close word when there is one)
    bank = {}
    for (g, j), x in piece.items():
        bank.setdefault(M[[a for a, _ in A].index(g)][j], trim(x))
    # events, spread out, never in the first five or last six words, never on a word of under four letters
    n = len(seq)
    slots = [i for i in range(5, n - 6) if len(seq[i][2]) >= 4]
    kinds = (['sub', 'omit', 'rep', 'sub', 'rep', 'omit', 'sub'] * 3)[:nev]
    # SYN_OMIT=short: only words left out, and only short ones (من، في، لا: two or three letters); SYN_OMIT=long: only
    # words left out, of four letters or more
    if os.environ.get('SYN_OMIT'):
        kinds = ['omit'] * nev
        if os.environ['SYN_OMIT'] == 'short': slots = [i for i in range(5, n - 6) if 2 <= len(seq[i][2]) <= 3]
    # SYN_JUMP=back|fwd: no mistakes; the reader goes back to the start of an ayah eight words or more behind and reads on
    # from there (jback), or leaves the rest and goes on from the start of an ayah fifteen words or more ahead (jfwd)
    if os.environ.get('SYN_JUMP'):
        kinds = ['jfwd' if os.environ['SYN_JUMP'] == 'fwd' else 'jback'] * nev
        slots = [i for i in range(12, n - 6)] if kinds[0] == 'jback' else [i for i in range(6, n - 20)]
    rnd.shuffle(slots)
    ev, used = {}, []
    for kind in kinds:
        for i in slots:
            if all(abs(i - u) >= (30 if kind[0] == 'j' else 10) for u in used):
                if kind == 'sub':
                    w = seq[i][2]
                    near = [b for b in bank if b != w and len(b) >= 4 and 1 <= lev(b, w) <= 2 and b.replace('ا', '') != w.replace('ا', '')
                            and all(b != seq[k][2] for k in range(max(0, i - 4), min(n, i + 5)))]
                    far = [b for b in bank if len(b) >= 4 and lev(b, w) >= 3 and all(b != seq[k][2] for k in range(max(0, i - 6), min(n, i + 7)))]
                    alt = rnd.choice(near) if near else (rnd.choice(far) if far else None)
                    if alt is None: continue
                    ev[i] = ('sub', alt)
                else: ev[i] = (kind, None)
                used.append(i); break
    out, t = [], 0.0
    said = []
    starts = [k for k in range(n) if k == 0 or seq[k][0] != seq[k - 1][0]]
    truth_w, mistakes, skip_lag = {}, [], set()
    def put(x):
        nonlocal t
        out.append(x); t += len(x) / RATE
    def gap(s): put(np.zeros(int(s * RATE), np.float32))
    prev_g = None
    i = 0
    while i < n:
        g, j, w = seq[i]
        if g != prev_g:
            put(lead[g]); prev_g = g
        e = ev.get(i)
        if e and e[0] in ('sub', 'omit'):
            t0 = t
            if e[0] == 'sub': put(bank[e[1]] * (np.abs(piece[(g, j)]).max() / max(1e-3, np.abs(bank[e[1]]).max())))
            mistakes.append({'k': '%d:%d' % (g, j), 'type': e[0], 'said': e[1] or '', 'word': w, 't': round(t, 2), 't0': round(t0, 2)})
            # two more words, a stop, back two words before the mistake, and on
            for k in range(i + 1, min(n, i + 3)):
                if seq[k][0] != g: break
                put(piece[seq[k][:2]]); skip_lag.add('%d:%d' % seq[k][:2])
            gap(1.0)
            back = max(0, i - 2)
            while seq[back][0] != g: back += 1
            for k in range(back, i): put(piece[seq[k][:2]])
            for k in range(max(0, i - 2), min(n, i + 3)): skip_lag.add('%d:%d' % seq[k][:2])
            del ev[i]
            continue                                          # word i again, said right this time
        t_w = t
        put(piece[(g, j)])
        key = '%d:%d' % (g, j)
        # the word ends where its voice ends (a piece runs on through the pause after it)
        if key not in truth_w: truth_w[key] = round(t_w + min(len(piece[(g, j)]), max(0, wend[(g, j)] - ayd[g].cut[j])) / RATE, 2)
        said.append([key, round(t, 2)])
        if e and e[0] in ('jback', 'jfwd'):
            to = [s for s in starts if s <= i - 8][-1:] if e[0] == 'jback' else [s for s in starts if s >= i + 15][:1]
            del ev[i]
            if to:
                gap(0.8)
                mistakes.append({'k': key, 'type': e[0], 't': round(t, 2), 'to': '%d:%d' % seq[to[0]][:2], 'words': to[0] - i})
                i = to[0]
                continue
        if e and e[0] == 'rep':
            gap(0.7)
            back = max(0, i - 2)
            while seq[back][0] != g: back += 1
            for k in range(back, i + 1): put(piece[seq[k][:2]])
            mistakes.append({'k': key, 'type': 'rep', 't': round(t, 2)})
            for k in range(back, min(n, i + 3)): skip_lag.add('%d:%d' % seq[k][:2])
        i += 1
    gap(1.5)
    x = np.concatenate(out)
    y = degrade(x, style, nrnd)
    return y, {'rec': rec, 'page': page, 'style': style, 'dur': round(len(y) / RATE, 2),
               'start': ' '.join(s[2] for s in seq[:3]), 'first': '%d:%d' % seq[0][:2],
               'words': [{'k': k, 'end': v} for k, v in truth_w.items()], 'events': mistakes, 'nolag': sorted(skip_lag), 'said': said}

def main():
    out = sys.argv[1]; os.makedirs(out, exist_ok=True)
    model = Model(default_model())
    AW, PG, SA = pages()
    for spec in sys.argv[2:]:
        rec, page, nev, style = spec.split(':')
        name = '%s-p%s-%s' % (rec, page, style)
        r = build(model, AW, PG, SA, rec, int(page), int(nev), style, seed=hash(name) & 0xffff)
        if r is None: print('skip', name); continue
        y, truth = r
        (y * 32767).astype(np.int16).tofile(os.path.join(out, name + '.s16'))
        json.dump(truth, open(os.path.join(out, name + '.truth.json'), 'w'), ensure_ascii=False)
        print(name, truth['dur'], 's', len(truth['words']), 'words', [(e['type'], e.get('word'), e.get('said')) for e in truth['events']], flush=True)

if __name__ == '__main__':
    main()
