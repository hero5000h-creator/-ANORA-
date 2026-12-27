"""Adds to data/mutashabihat.json the word-for-word twins that the huffaz' list leaves out.

The list from Waqar144/Quran_Mutashabihat_Data (tools/mutashabihat.py) is curated by hand and misses some
ayat that share a long, distinctive phrase, for example al-Hajj 22:5 and Fussilat 41:39
(«فإذا أنزلنا عليها الماء اهتزت وربت»). This script finds such pairs in the mushaf text itself.

A pair is added when the two ayat
  - share a run of at least MIN_RUN words (letters only, vowels and hamza seats ignored),
  - and that run appears in at most MAX_AYAT ayat of the whole Quran (a phrase that two or three ayat share
    is the kind a hafiz mixes up; one found in many is a formula such as «إن الله على كل شيء قدير»),
  - and the run holds at least MIN_RARE words that are not among the commonest words of the Quran,
  - and the two ayat are not word-for-word the same (a refrain), and the huffaz' list does not already link them.
Short ayat rarely share five words in a row, so a second rule adds a pair whose words, in order, are mostly the same:
  - the words the two have in common in the same order (longest common subsequence) number at least SHORT_MIN
    and make up at least SHORT_SHARE of the longer ayah, with at least MIN_RARE uncommon words among them,
  - and they share at least two words in a row somewhere (the app colours runs of two or more).
  For example ash-Shura 42:32 and ar-Rahman 55:24 («الجوار ... في البحر كالأعلام»), or al-Haqqah 69:34 and al-Fajr 89:18.
A third rule catches a short phrase that comes back with one word changed, the commonest slip of all, even inside long ayat:
  - two ayat each hold a run of PHRASE_LEN words, the same except for one word (or the same four words with a different
    word beside them), and that pattern is found in at most MAX_AYAT ayat,
  - with at least MIN_RARE uncommon words among the words they share.
  For example Luqman 31:17 «إن ذلك من عزم الأمور», ash-Shura 42:43 «إن ذلك لمن عزم الأمور» and Al Imran 3:186
  «فإن ذلك من عزم الأمور».
Added entries carry a third item, 1, so the app can tell them apart from the huffaz' list:
  [[src ids], [[mut ids]], 1]. Run tools/mutashabihat.py first when refreshing the list; this script is
idempotent and replaces any earlier added entries.

Usage: python3 tools/mutashabihat_extra.py"""
import collections, json, os, re

MIN_RUN, MAX_AYAT, MIN_RARE, COMMON = 5, 3, 2, 150
SHORT_MIN, SHORT_SHARE, SHORT_GRAM_AYAT = 4, 0.6, 60
PHRASE_LEN = 5
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
out_path = os.path.join(root, 'data', 'mutashabihat.json')

src = open(os.path.join(root, 'src', 'data.js'), encoding='utf-8').read()
Q = json.loads(re.search(r'const Q=(.*?);?\s*\nconst ', src, re.S).group(1).rstrip().rstrip(';'))
ayat = [a for s in Q for a in s]
assert len(ayat) == 6236, len(ayat)

FOLD = str.maketrans({'ٱ': 'ا', 'أ': 'ا', 'إ': 'ا', 'آ': 'ا', 'ى': 'ي', 'ة': 'ه', 'ؤ': 'و', 'ئ': 'ي'})
def norm(w):
    w = re.sub('[\u064B-\u065F\u0670\u06D6-\u06ED\u0640]', '', w).translate(FOLD)
    return re.sub('[^ء-ي]', '', w)
W = [[x for x in map(norm, a.split()) if x] for a in ayat]
freq = collections.Counter(w for ws in W for w in ws)

data = [e for e in json.load(open(out_path, encoding='utf-8')) if len(e) == 2]  # the huffaz' list only
linked = set()
for s, ms in data:
    grp = set(s) | {x for m in ms for x in m}
    linked |= {(a, b) for a in grp for b in grp}

def longest(a, b):
    A, B = W[a - 1], W[b - 1]
    best, end, prev = 0, 0, [0] * (len(B) + 1)
    for i in range(1, len(A) + 1):
        cur = [0] * (len(B) + 1)
        for j in range(1, len(B) + 1):
            if A[i - 1] == B[j - 1]:
                cur[j] = prev[j - 1] + 1
                if cur[j] > best: best, end = cur[j], i
        prev = cur
    return tuple(A[end - best:end])

grams = collections.defaultdict(set)
for i, ws in enumerate(W):
    for j in range(len(ws) - MIN_RUN + 1):
        grams[tuple(ws[j:j + MIN_RUN])].add(i + 1)
pairs = {(a, b) for ids in grams.values() if len(ids) > 1
         for a in ids for b in ids if a < b and (a, b) not in linked and W[a - 1] != W[b - 1]}

seen_in = {}
def ayat_with(ph):
    if ph not in seen_in:
        k = len(ph)
        seen_in[ph] = sum(1 for ws in W if any(tuple(ws[j:j + k]) == ph for j in range(len(ws) - k + 1)))
    return seen_in[ph]

extra = []
for a, b in sorted(pairs):
    ph = longest(a, b)
    if len(ph) >= MIN_RUN and ayat_with(ph) <= MAX_AYAT and sum(freq[w] < COMMON for w in ph) >= MIN_RARE:
        extra.append([[a], [[b]], 1])
# the second rule: short ayat that are mostly the same words in the same order
def common_in_order(A, B):
    T = [[0] * (len(B) + 1) for _ in range(len(A) + 1)]
    for i in range(len(A)):
        for j in range(len(B)):
            T[i + 1][j + 1] = T[i][j] + 1 if A[i] == B[j] else max(T[i][j + 1], T[i + 1][j])
    out, i, j = [], len(A), len(B)
    while i and j:
        if A[i - 1] == B[j - 1]: out.append(A[i - 1]); i -= 1; j -= 1
        elif T[i - 1][j] >= T[i][j - 1]: i -= 1
        else: j -= 1
    return out

taken = linked | {(e[0][0], e[1][0][0]) for e in extra}
pairs2 = collections.defaultdict(set)
for i, ws in enumerate(W):
    for j in range(len(ws) - 1): pairs2[tuple(ws[j:j + 2])].add(i + 1)
short = set()
for ids in pairs2.values():
    if 1 < len(ids) <= SHORT_GRAM_AYAT:  # a pair of words found in very many ayat is no sign of a twin
        short |= {(a, b) for a in ids for b in ids if a < b and (a, b) not in taken and W[a - 1] != W[b - 1]}
for a, b in sorted(short):
    A, B = W[a - 1], W[b - 1]
    if min(len(A), len(B)) < SHORT_SHARE * max(len(A), len(B)): continue
    c = common_in_order(A, B)
    if len(c) >= SHORT_MIN and len(c) >= SHORT_SHARE * max(len(A), len(B)) and sum(freq[w] < COMMON for w in c) >= MIN_RARE:
        extra.append([[a], [[b]], 1])
# the third rule: a phrase of PHRASE_LEN words with one word changed
taken |= {(e[0][0], e[1][0][0]) for e in extra}
variants = collections.defaultdict(dict)
for i, ws in enumerate(W):
    for j in range(len(ws) - PHRASE_LEN + 1):
        win = tuple(ws[j:j + PHRASE_LEN])
        for k in range(PHRASE_LEN):
            variants[(k,) + win[:k] + win[k + 1:]].setdefault(i + 1, set()).add(win[k])
found = set()
for key, by in variants.items():
    if not 1 < len(by) <= MAX_AYAT or sum(freq[w] < COMMON for w in key[1:]) < MIN_RARE: continue
    found |= {(a, b) for a in by for b in by if a < b and by[a] != by[b] and (a, b) not in taken and W[a - 1] != W[b - 1]}
extra += [[[a], [[b]], 1] for a, b in sorted(found)]
json.dump(data + extra, open(out_path, 'w', encoding='utf-8'), separators=(',', ':'))
print(len(data), 'from the huffaz\' list,', len(extra), 'added from the mushaf text')
