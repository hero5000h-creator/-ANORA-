"""Builds www/ (the web app Capacitor ships) from src/ and data/."""
import os, shutil
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
S = lambda *p: os.path.join(root, 'src', *p)
app = open(S('app.html'), encoding='utf-8').read()
import base64, json as _json, re as _re
# Startup speed: the page used to carry 5.8 MB inline (fonts as base64, the mushaf layout and text as JS
# literals), all parsed on the main thread before the first page could show. Now:
#  - each font is its own .woff2/.ttf file next to the page (no base64 to decode, read when the font is used);
#  - the data scripts are separate files (the web view parses them off the main thread and caches the code),
#    and plain-data constants are written as JSON.parse('...'), which V8 reads several times faster than the
#    same array written as a JavaScript literal.
FONTS = {}
def unfont(css, name):
    def rep(m):
        i = len([k for k in FONTS if k.startswith('fonts/' + name)])
        fn = f'fonts/{name}{i}.{ {"woff2":"woff2","woff":"woff","ttf":"ttf","truetype":"ttf","otf":"otf","opentype":"otf"}.get(m.group(1), m.group(1)) }'
        FONTS[fn] = base64.b64decode(m.group(2))
        return f'url({fn})'
    return _re.sub(r'url\(["\']?data:(?:font|application)/(?:x-font-)?([\w-]+);base64,([A-Za-z0-9+/=]+)["\']?\)', rep, css)
def asjson(src):
    # 'const X=<json>;' blocks become 'const X=JSON.parse("...")' when the value is plain JSON
    out = []
    for m in _re.finditer(r'(?:^|\n)const (\w+)=(.*?);?\s*(?=\nconst |$)', src, _re.S):
        try:
            v = _json.loads(m.group(2).rstrip().rstrip(';'))
            j = _json.dumps(v, ensure_ascii=False, separators=(",", ":"))
            j = j.replace('\\', '\\\\').replace("'", "\\'").replace('\u2028', '\\u2028').replace('\u2029', '\\u2029')
            out.append(f"const {m.group(1)}=JSON.parse('{j}');")
        except ValueError:
            out.append(f'const {m.group(1)}={m.group(2).rstrip().rstrip(";")};')
    return '\n'.join(out) + '\n'
fontcss = unfont(open(S('font.css'), encoding='utf-8').read(), 'mushaf') + unfont(open(S('amiri.css'), encoding='utf-8').read(), 'amiri') + unfont(open(S('suranames.css'), encoding='utf-8').read(), 'suranames') + unfont(open(S('qurantitles.css'), encoding='utf-8').read(), 'qurantitles') + unfont(open(S('alexandria.css'), encoding='utf-8').read(), 'alexandria') + unfont(open(S('enfont.css'), encoding='utf-8').read(), 'fraunces')
# ---- English: en.js carries the interface's words (src/i18n/en.json, Arabic → English) and the surah names; it is
#      loaded only when English is chosen, so the Arabic app is unchanged ----
def en_js():
    d = _json.load(open(S('i18n', 'en.json'), encoding='utf-8')) if os.path.exists(S('i18n', 'en.json')) else {}
    sur = [l.rstrip('\n').split('\t') for l in open(S('i18n', 'surahs.tsv'), encoding='utf-8') if l.strip()]
    assert len(sur) == 114, 'src/i18n/surahs.tsv must have 114 lines'
    src = open(S('i18n', 'sources-en.html'), encoding='utf-8').read().strip()
    az = _json.load(open(S('i18n', 'adhkar-en.json'), encoding='utf-8')) if os.path.exists(S('i18n', 'adhkar-en.json')) else {}
    trv = {}
    for fn in sorted(os.listdir(os.path.join(root, 'data', 'tr'))):
        if fn.endswith('.json'):
            m = _re.search(r'"version":"([^"]+)"', open(os.path.join(root, 'data', 'tr', fn), encoding='utf-8').read(400))
            trv[fn[:-5]] = m.group(1) if m else ''
    return 'window.ANORA_EN=' + _json.dumps({'sur': sur, 'd': d, 'src': src, 'trv': trv, 'az': az}, ensure_ascii=False, separators=(',', ':')) + ';\n'
SCRIPTS = {'en.js': en_js(), 'adhan.js': open(S('adhan.js'), encoding='utf-8').read(), 'data.js': asjson(open(S('data.js'), encoding='utf-8').read()), 'k.js': asjson(open(S('k.js'), encoding='utf-8').read())}
app = app.replace('/*SKIN*/', open(S('skin-clean.css'), encoding='utf-8').read())
app = app.replace('/*TFONT*/', unfont(open(S('textfonts.css'), encoding='utf-8').read(), 'text'))
app = app.replace('/*FONT*/', fontcss).replace('/*QP*/', '')
assert '<script>/*ADHAN*/</script>' in app and '<script>\n/*DATA*/\n/*K*/\n</script>' in app
app = (app.replace('<script>/*ADHAN*/</script>', '<script src="adhan.js"></script>')
          .replace('<script>\n/*DATA*/\n/*K*/\n</script>', '<script src="data.js"></script>\n<script src="k.js"></script>'))
# ---- Quran text lock: the mushaf text and the page words must match the reviewed release ----
import hashlib, json, re, sys
# ---- release builds: the version typed in the release button is the one the app shows (srcBox, error report) ----
ver = os.environ.get('ANORA_VERSION_NAME', '').strip()
if ver:
    if not re.fullmatch(r'\d+(\.\d+){1,3}', ver):
        sys.exit(f'ANORA_VERSION_NAME must look like 1.0.3, got {ver!r}')
    app, n = re.subn(r'const APP_VER="[^"]*";', f'const APP_VER="{ver}";', app)
    assert n == 1, 'APP_VER not found in src/app.html'
# ---- the Google Play build: no developer account number to send money to (Play payments policy: money to the
#      developer inside a Play app must go through Play billing). GitHub and Windows downloads keep the card ----
# store builds (Google Play, Microsoft Store): no personal donation card, outside the stores' payment rules
if os.environ.get('ANORA_STORE') in ('play', 'msstore'):
    app, n = re.subn(r'const DONATE=\{number:"[^"]*"', 'const DONATE={number:""', app)
    assert n == 1, 'DONATE not found in src/app.html'
    print(os.environ['ANORA_STORE'] + ' build: donate card off')
def jsval(path, name):
    src = open(S(path), encoding='utf-8').read()
    m = re.search(r'const ' + name + r'=(.*?);?\s*(?:\nconst |$)', src, re.S)
    return json.loads(m.group(1).rstrip().rstrip(';'))
def canon_q(Q): return '\n\n'.join('\n'.join(s) for s in Q)
def canon_k(K): return '\f'.join('\n'.join(' '.join(w if isinstance(w, str) else w[0] for w in l[-1]) for l in p) for p in K)
hq = hashlib.sha256(canon_q(jsval('data.js', 'Q')).encode('utf-8')).hexdigest()
hk = hashlib.sha256(canon_k(jsval('k.js', 'K')).encode('utf-8')).hexdigest()
lockf = os.path.join(root, 'tools', 'quran.lock')
if os.path.exists(lockf):
    want = json.load(open(lockf))
    if (want['text'], want['pages']) != (hq, hk) and os.environ.get('ALLOW_TEXT_CHANGE') != '1':
        sys.exit(f'Quran text changed!\n text  {hq}\n want  {want["text"]}\n pages {hk}\n want  {want["pages"]}\nIf this change was reviewed, rebuild with ALLOW_TEXT_CHANGE=1 and commit tools/quran.lock.')
json.dump({'text': hq, 'pages': hk}, open(lockf, 'w'), indent=1)
app = app.replace('/*QLOCK*/null', json.dumps({'text': hq, 'pages': hk}))
print('quran lock ok', hq[:12], hk[:12])
# ---- lighter code: the app's own script is a file of its own (app.js) instead of 0.7 MB inline in the page. The web
#      view reads an outside script off the main thread while the page is parsed and keeps its compiled code; an inline
#      one is parsed on the main thread every start. Both the script and the main style lose their comments and spare
#      whitespace (esbuild, whitespace only: no names renamed, no code rewritten, so error messages keep the real names
#      and a function sent to a worker as text stays whole) ----
import subprocess
def esb(code, loader):
    """esbuild --minify-whitespace over stdin; None when esbuild isn't installed (npm ci not run)"""
    if not os.path.exists(os.path.join(root, 'node_modules', 'esbuild', 'package.json')):
        return None
    js = ("let s='';process.stdin.setEncoding('utf8').on('data',d=>s+=d).on('end',()=>process.stdout.write("
          "require('esbuild').transformSync(s,{loader:process.argv[1],minifyWhitespace:true,charset:'utf8',logLevel:'error'}).code))")
    r = subprocess.run(['node', '-e', js, loader], input=code.encode('utf-8'), capture_output=True, cwd=root)
    if r.returncode:
        sys.exit('esbuild failed:\n' + r.stderr.decode('utf-8', 'replace'))
    return r.stdout.decode('utf-8')
MAIN_JS = '<script>\n(function(){\n"use strict";'
assert app.count(MAIN_JS) == 1, 'main script start not found in src/app.html'
a = app.index(MAIN_JS); z = app.index('</script>', a)
js = app[a + len('<script>'):z]
st = app.index('<style>\n'); se = app.index('</style>', st)
css = app[st + len('<style>'):se]
mjs, mcss = esb(js, 'js'), esb(css, 'css')
if mjs is None or mcss is None:
    if os.environ.get('ANORA_WEB_MIN') == '1':
        sys.exit('ANORA_WEB_MIN=1 but esbuild is missing: run npm ci first')
    print('esbuild not installed (npm ci): app.js and the style are written as they are')
    mjs, mcss = js, css
# ---- English: the same style mirrored left to right (tools/flip_css.js), loaded in place of the main style ----
def flip(c):
    try:
        r = subprocess.run(['node', os.path.join(root, 'tools', 'flip_css.js')], input=c.encode('utf-8'), capture_output=True, cwd=root)
    except FileNotFoundError:
        return None
    if r.returncode:
        if b'Cannot find module' in r.stderr:
            return None
        sys.exit('flip_css.js failed:\n' + r.stderr.decode('utf-8', 'replace'))
    return r.stdout.decode('utf-8')
encss = flip(mcss)
if encss is None:
    if os.environ.get('ANORA_WEB_MIN') == '1':
        sys.exit('ANORA_WEB_MIN=1 but rtlcss is missing: run npm ci first')
    print('rtlcss not installed (npm ci): English uses the style as it is')
    encss = mcss
SCRIPTS['en.css'] = encss
app = app[:st] + '<style id="appCss">' + mcss + app[se:a] + '<script src="app.js"></script>' + app[z + len('</script>'):]
SCRIPTS['app.js'] = mjs
print('app.js', len(mjs.encode('utf-8')), 'from', len(js.encode('utf-8')), '· style', len(mcss.encode('utf-8')), 'from', len(css.encode('utf-8')))
www = os.path.join(root, 'www')
shutil.rmtree(www, ignore_errors=True)
shutil.copytree(os.path.join(root, 'data'), www)
for fn, b in FONTS.items():
    os.makedirs(os.path.join(www, os.path.dirname(fn)), exist_ok=True)
    open(os.path.join(www, fn), 'wb').write(b)
for fn, t in SCRIPTS.items():
    open(os.path.join(www, fn), 'w', encoding='utf-8').write(t)
head = ('<!doctype html><html lang="ar" dir="rtl"><head><meta charset="utf-8">'
        '<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">'
        '<meta name="theme-color" content="#12291f"><title>أنورا</title>'
        '<style>body{margin:0}[hidden]{display:none!important}</style></head><body>')
open(os.path.join(www, 'index.html'), 'w', encoding='utf-8').write(head + app + '</body></html>')
print('www/index.html', os.path.getsize(os.path.join(www, 'index.html')))
