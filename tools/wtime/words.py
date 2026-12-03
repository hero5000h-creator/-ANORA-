"""The words of every ayah as the app numbers them on the page (src/k.js, the same walk as AW in app.html),
in the recogniser's bare letters (mk() in app.html)."""
import json, os, re
ROOT = os.path.join(os.path.dirname(__file__), '..', '..')
MKF = {"أ": "ا", "إ": "ا", "آ": "ا", "ٱ": "ا", "ٲ": "ا", "ٳ": "ا", "ى": "ي", "ئ": "ي", "ی": "ي", "ے": "ي", "ؤ": "و", "ة": "ه", "ک": "ك"}
MKL = "ءابتثجحخدذرزسشصضطظعغفقكلمنهوي"
def mk(t): return ''.join(MKF.get(c, c) for c in t if MKF.get(c, c) in MKL)
def ayat():
    src = open(os.path.join(ROOT, 'src', 'k.js'), encoding='utf-8').read()
    K = json.loads(src[src.index('['):src.rstrip().rstrip(';').rindex(']') + 1])
    AW = [None, []]
    for pg in K:
        for ln in pg:
            if ln[0] != 't': continue
            for t in ln[6]:
                x = t if isinstance(t, str) else t[0]
                if '۝' in x: AW.append([])
                else: AW[-1].append(x)
    AW.pop()  # the list opened after the last ayah's number
    meta = open(os.path.join(ROOT, 'src', 'data.js'), encoding='utf-8').read()
    counts = [int(m) for m in re.findall(r'\["[^"]+",(\d+),\d+,\d+\]', meta[meta.index('"surahs":'):])][:114]
    assert len(counts) == 114 and sum(counts) == 6236 == len(AW) - 1, (len(counts), sum(counts), len(AW))
    out, i = {}, 1
    for s, n in enumerate(counts, 1):
        out[s] = AW[i:i + n]; i += n
    return out  # surah -> [words of ayah 1, words of ayah 2, ...]
