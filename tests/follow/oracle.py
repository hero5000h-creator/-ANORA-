"""Truth for a real reader's recording (tests/follow): when each word was said, from the recording heard whole.
The recording is decoded freely in long overlapping windows (a word is heard far better with seconds on both sides
than in the follow-along's short live window), each word heard is timed by its last letter, and the words heard are
lined up with the mushaf from the first word read. Words that line up give their end times; slips are named by hand.
python3 tests/follow/oracle.py <audio.s16> <first word "gid:j"> <out.truth.json> [slip "gid:j" ...]"""
import json, os, sys
import numpy as np
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
sys.path.insert(0, os.path.join(ROOT, 'tools', 'wtime'))
sys.path.insert(0, os.path.dirname(__file__))
from walign import Model, LET, RATE
from words import mk
from synth import pages, lev

def words_timed(lp, off):
    k = lp.argmax(1); out = []; cur = ''; last = -1; p = -1
    for t, x in enumerate(k):
        if x != p and x != 0:
            if x == 30:
                if cur: out.append((cur, off + last * 0.04 + 0.04)); cur = ''
            elif x <= len(LET): cur += LET[x - 1]; last = t
        p = x
    if cur: out.append((cur, off + last * 0.04 + 0.04))
    return out

def forced_last(lp, words):
    """CTC forced alignment of the words' letters: the last frame of each word"""
    T = len(lp)
    blank = np.logaddexp(lp[:, 0], lp[:, 30])
    lab, wid = [], []
    for i, x in enumerate(words):
        for c in x:
            k = LET.find(c)
            if k >= 0: lab.append(k + 1); wid.append(i)
    L = len(lab); S = 2 * L + 1
    em = np.empty((T, S), np.float32); em[:, 0::2] = blank[:, None]; em[:, 1::2] = lp[:, lab]
    NEG = -1e9
    dp = np.full(S, NEG, np.float32); dp[0] = em[0, 0]; dp[1] = em[0, 1]
    bp = np.zeros((T, S), np.int8)
    skip = np.zeros(S, bool)
    for s in range(3, S, 2): skip[s] = lab[(s - 1) // 2] != lab[(s - 3) // 2]
    for t in range(1, T):
        a = dp; b = np.concatenate(([NEG], dp[:-1])); c = np.concatenate(([NEG, NEG], dp[:-2])); c = np.where(skip, c, NEG)
        mm = np.maximum(np.maximum(a, b), c)
        bp[t] = np.where(mm == a, 0, np.where(mm == b, 1, 2)); dp = mm + em[t]
    s = S - 1 if dp[S - 1] >= dp[S - 2] else S - 2
    last = [None] * len(words)
    for t in range(T - 1, -1, -1):
        if s % 2 == 1 and last[wid[(s - 1) // 2]] is None: last[wid[(s - 1) // 2]] = t
        s -= int(bp[t, s]) if t > 0 else 0
    return last

def main():
    audio, first, outp = sys.argv[1], sys.argv[2], sys.argv[3]
    slips = sys.argv[4:]
    w = np.fromfile(audio, np.int16).astype(np.float32) / 32768
    m = Model(os.path.join(ROOT, 'android/app/src/main/assets/qasr/model.onnx'))
    WIN, HOP = 16.0, 8.0
    heard = []
    s = 0.0
    while s < len(w) / RATE:
        seg = w[int(s * RATE):int((s + WIN) * RATE)]
        if len(seg) < RATE // 2: break
        ws = words_timed(m.scores(seg), s)
        lo = s + (WIN - HOP) / 2 if s > 0 else 0
        hi = s + (WIN + HOP) / 2
        heard += [x for x in ws if lo <= x[1] < hi or (hi >= len(w) / RATE)]
        s += HOP
    heard.sort(key=lambda x: x[1])
    AW, PG, SA = pages()
    g0, j0 = map(int, first.split(':'))
    ref = []
    g, j = g0, j0
    while len(ref) < len(heard) + 40 and g < len(AW):
        ref.append(('%d:%d' % (g, j), mk(AW[g][j])))
        j += 1
        if j >= len(AW[g]): g += 1; j = 0
    # monotone line-up: heard words against the mushaf's words (a repeat is passed over as extra heard words)
    H, R = len(heard), len(ref)
    INF = 1e9
    d = np.full((H + 1, R + 1), INF); d[0, 0] = 0; bt = np.zeros((H + 1, R + 1), np.int8)
    for i in range(H + 1):
        for k in range(R + 1):
            if i == 0 and k == 0: continue
            best, b = INF, 0
            if i > 0 and k > 0:
                a, r = heard[i - 1][0], ref[k - 1][1]
                c = lev(a, r) / max(len(a), len(r))
                c = c if c <= 0.5 else 1.5
                if d[i - 1, k - 1] + c < best: best, b = d[i - 1, k - 1] + c, 0
            if i > 0 and d[i - 1, k] + 0.9 < best: best, b = d[i - 1, k] + 0.9, 1
            if k > 0 and d[i, k - 1] + 0.9 < best: best, b = d[i, k - 1] + 0.9, 2
            d[i, k] = best; bt[i, k] = b
    kEnd = int(np.argmin(d[H, :] + 0.3 * np.arange(R + 1)[::-1] * 0))
    # the reading ends at the last mushaf word lined up well
    kEnd = min(range(R + 1), key=lambda k: d[H, k] + 0.9 * (R - k) * 0)
    i, k, match = H, int(np.argmin(d[H, :])), {}
    while i > 0 and k > 0:
        b = bt[i, k]
        if b == 0:
            a, r = heard[i - 1][0], ref[k - 1][1]
            if lev(a, r) <= max(1, len(r) // 3): match[ref[k - 1][0]] = round(heard[i - 1][1], 2)
            i -= 1; k -= 1
        elif b == 1: i -= 1
        else: k -= 1
    lastk = max((idx for idx, (key, _) in enumerate(ref) if key in match), default=-1)
    # the matched words only fix how far the reading went; their times come from the whole reading forced through the
    # mushaf's letters (free decoding merges and splits words, and a short word matched one further on)
    LP, s = [], 0.0
    while s < len(w) / RATE:
        lp = m.scores(w[int(s * RATE):int((s + WIN) * RATE)])
        a = 0 if s == 0 else int(2.0 / 0.04)
        b = len(lp) if s + WIN >= len(w) / RATE else int((WIN - 2.0) / 0.04)
        LP.append(lp[a:b]); s += WIN - 4.0
        if s + 2.0 >= len(w) / RATE and b == len(lp): break
    lp = np.concatenate(LP)
    span = ref[:lastk + 1]
    from walign import spoken
    words = spoken([r for _, r in span], [AW[int(k.split(':')[0])][int(k.split(':')[1])] for k, _ in span])
    last = forced_last(lp, words)
    match = {key: round((last[i] + 1) * 0.04, 2) for i, (key, _) in enumerate(span) if last[i] is not None}
    wordsT = [{'k': key, 'end': match[key]} for key, _ in ref[:lastk + 1] if key in match and key not in slips]
    unmatched = [key for key, _ in ref[:lastk + 1] if key not in match]
    ev = [{'k': s_, 'type': 'sub', 't': match.get(s_, 0)} for s_ in slips]
    json.dump({'rec': 'mn', 'first': first, 'dur': round(len(w) / RATE, 2), 'words': wordsT, 'events': ev, 'nolag': [],
               'unmatched': unmatched}, open(outp, 'w'), ensure_ascii=False)
    print(outp, len(wordsT), 'words timed,', len(unmatched), 'not heard clearly:', ' '.join(unmatched[:20]))

if __name__ == '__main__':
    main()
