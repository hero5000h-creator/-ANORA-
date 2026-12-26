"""Fetches a translation of the meanings of the Quran from QuranEnc.com and writes data/tr/<key>.json.

QuranEnc's terms (https://quranenc.com): no change, addition or deletion of the text; name the publisher and the
source (QuranEnc.com); give the version; keep to the latest version. So the text is stored exactly as published,
with its version, and is refreshed by running this again:  python3 tools/fetch_translation.py english_saheeh
Output: {"key","title","version","source","url","a":[[text, footnotes], ...]} with one entry per ayah, 6236 in mushaf order.
"""
import csv, io, json, os, sys, urllib.request
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
def get(u):
    return urllib.request.urlopen(urllib.request.Request(u, headers={'User-Agent': 'anora-build'}), timeout=120).read()
lst = {t['key']: t for t in json.loads(get('https://quranenc.com/api/v1/translations/list'))['translations']}
for key in sys.argv[1:] or ['english_saheeh', 'english_rwwad']:
    t = lst[key]
    raw = get(t['csv_url']).decode('utf-8-sig')
    rows = list(csv.reader(io.StringIO(raw)))
    head = next(i for i, r in enumerate(rows) if r[:3] == ['id', 'sura', 'aya'])
    out = []
    for r in rows[head + 1:]:
        if not r or not r[0].strip():
            continue
        assert int(r[0]) == len(out) + 1, ('ayah order', r[:3])
        out.append([r[3], r[4] if len(r) > 4 else ''])
    assert len(out) == 6236, len(out)
    doc = {'key': key, 'title': t['title'], 'version': t['version'], 'source': 'QuranEnc.com',
           'url': 'https://quranenc.com/en/browse/' + key, 'a': out}
    fn = os.path.join(root, 'data', 'tr', key + '.json')
    json.dump(doc, open(fn, 'w', encoding='utf-8'), ensure_ascii=False, separators=(',', ':'))
    print(key, t['version'], os.path.getsize(fn))
