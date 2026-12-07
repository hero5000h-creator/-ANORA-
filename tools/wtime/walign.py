"""Word timings for recitations by CTC forced alignment with the app's own recogniser (quran-asr-tiny)."""
import numpy as np, onnxruntime as ort, subprocess, json, sys
RATE, SHIFT, LENGTH, FFT, BINS = 16000, 160, 400, 512, 80
LET = "ءابتثجحخدذرزسشصضطظعغفقكلمنهوي"
def _mel(f): return 1127.0 * np.log(1.0 + f / 700.0)
WIN = np.power(0.5 - 0.5 * np.cos(2 * np.pi * np.arange(LENGTH) / (LENGTH - 1)), 0.85)
_w = RATE / FFT; lo = _mel(20.0); hi = _mel(RATE / 2 - 400.0); de = (hi - lo) / (BINS + 1)
_m = _mel(_w * np.arange(FFT // 2))
BANK = np.zeros((BINS, FFT // 2))
for b in range(BINS):
    l, c, r = lo + b * de, lo + (b + 1) * de, lo + (b + 2) * de
    up = (_m - l) / (c - l); dn = (r - _m) / (r - c)
    BANK[b] = np.where((_m > l) & (_m < r), np.where(_m <= c, up, dn), 0)
def fbank(w):
    n = len(w); t = (n + SHIFT // 2) // SHIFT
    st = np.arange(t) * SHIFT + SHIFT // 2 - LENGTH // 2
    idx = st[:, None] + np.arange(LENGTH)[None, :]
    idx = np.where(idx < 0, -idx - 1, idx); idx = np.where(idx >= n, 2 * n - 1 - idx, idx); idx = np.clip(idx, 0, n - 1)
    fr = w[idx].astype(np.float64)
    fr -= fr.mean(1, keepdims=True)
    fr[:, 1:] -= 0.97 * fr[:, :-1].copy(); fr[:, 0] *= 1 - 0.97
    # Kaldi pre-emphasis is applied from the end backwards: fr[k]-=0.97*fr[k-1] with the original fr[k-1]
    sp = np.fft.rfft(fr * WIN, FFT)[:, :FFT // 2]
    e = (np.abs(sp) ** 2) @ BANK.T
    return np.log(np.maximum(e, 1.1920929e-07)).astype(np.float32)
def load(path, ss=None, to=None):
    cmd = ['ffmpeg', '-v', 'quiet']
    if ss is not None: cmd += ['-ss', '%.3f' % ss]
    cmd += ['-i', path]
    if to is not None: cmd += ['-t', '%.3f' % to]
    cmd += ['-ac', '1', '-ar', str(RATE), '-f', 's16le', '-']
    return np.frombuffer(subprocess.run(cmd, capture_output=True, check=True).stdout, np.int16).astype(np.float32) / 32768.0
def default_model():
    """The model these tools line words up with: quran-asr-small (its Kaldi features, 31 tokens). The app now ships a
    larger model of another kind, so this one is fetched once: QASR_ALIGN_MODEL=path, or
    curl -L -o ~/.cache/anora/quran-asr-small.onnx https://huggingface.co/Abdou/quran-asr-small/resolve/main/model.onnx"""
    import os
    p = os.environ.get('QASR_ALIGN_MODEL') or os.path.expanduser('~/.cache/anora/quran-asr-small.onnx')
    if not os.path.exists(p): sys.exit('no alignment model at %s: see walign.default_model()' % p)
    return p

class Model:
    def __init__(s, path, threads=4):
        o = ort.SessionOptions(); o.intra_op_num_threads = threads
        s.s = ort.InferenceSession(path, o, providers=['CPUExecutionProvider'])
    def scores(s, w):
        f = fbank(w)
        out = s.s.run(None, {'x': f[None], 'x_lens': np.array([len(f)], np.int64)})
        lp = out[0][0]
        if len(out) > 1:
            lp = lp[:int(np.array(out[1]).reshape(-1)[0])]
        return lp  # [frames(40 ms), 31] log-probs
SPELL = {'ا': 'الف', 'ل': 'لام', 'م': 'ميم', 'ر': 'را', 'ص': 'صاد', 'ك': 'كاف', 'ه': 'ها', 'ي': 'يا', 'ع': 'عين', 'ط': 'طا', 'س': 'سين', 'ح': 'حا', 'ق': 'قاف', 'ن': 'نون'}
def spoken(words, raw):
    """the opening letters (الٓمٓ، حمٓ…) are recited by their names"""
    out = []
    for w, r in zip(words, raw):
        if 'ٓ' in r and len(w) <= 5 and all(c in SPELL for c in w) and r.count('ٓ') >= 1 and len(w) >= 1 and sum(1 for c in r if c in LET or c in 'ٱأإآ') <= 5 and _muq(r):
            out.append(''.join(SPELL[c] for c in w))
        else: out.append(w)
    return out
def _muq(r):
    # a word of opening letters carries maddah over (almost) every letter, and no harakat
    return not any(c in r for c in 'ًٌٍَُِْ') or r in ('طسٓمٓ',)
def align(lp, words):
    """Viterbi CTC alignment of the words' letters (the word separator counts as silence). Returns the first frame
    of each word and the mean log-prob of the path per frame."""
    T = len(lp)
    blank = np.logaddexp(lp[:, 0], lp[:, 30])
    lab, wid = [], []
    for i, w in enumerate(words):
        for c in w:
            k = LET.find(c)
            if k >= 0: lab.append(k + 1); wid.append(i)
    L = len(lab)
    if L == 0 or T < L: return None, -99
    S = 2 * L + 1
    em = np.empty((T, S), np.float32)
    em[:, 0::2] = blank[:, None]
    em[:, 1::2] = lp[:, lab]
    NEG = -1e9
    dp = np.full(S, NEG, np.float32); dp[0] = em[0, 0]; dp[1] = em[0, 1]
    bp = np.zeros((T, S), np.int8)
    skip = np.zeros(S, bool)
    for s in range(3, S, 2):
        skip[s] = lab[(s - 1) // 2] != lab[(s - 3) // 2]
    for t in range(1, T):
        a = dp
        b = np.concatenate(([NEG], dp[:-1]))
        c = np.concatenate(([NEG, NEG], dp[:-2])); c = np.where(skip, c, NEG)
        m = np.maximum(np.maximum(a, b), c)
        bp[t] = np.where(m == a, 0, np.where(m == b, 1, 2))
        dp = m + em[t]
    s = S - 1 if dp[S - 1] >= dp[S - 2] else S - 2
    score = float(max(dp[S - 1], dp[S - 2])) / T
    first = [None] * len(words)
    for t in range(T - 1, -1, -1):
        if s % 2 == 1:
            first[wid[(s - 1) // 2]] = t
        s -= int(bp[t, s]) if t > 0 else 0
    # first[i] holds the earliest frame on the path that emits a letter of word i
    return first, score
