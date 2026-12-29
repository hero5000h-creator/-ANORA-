#!/usr/bin/env python3
"""Writes the site: docs/index.html (Arabic) and docs/en/index.html (English) from content.py.
Style and motion are shared: docs/site.css and docs/site.js. The privacy pages (privacy.html in each language) are PRIVACY.md word for word, so run this again after editing it.
Run: python3 tools/site/build.py"""
import hashlib, html, json, pathlib, re, sys
sys.dont_write_bytecode = True
HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import content as C
DOCS = HERE.parent.parent / "docs"
IC = json.loads((HERE / "icons.json").read_text())
SITE = "https://anora-quran.pages.dev/"
SIZE = {"video:": (600, 1298), "land-": (1342, 620), "fold-": (900, 1124), "tab-": (1300, 812), "desk-": (1500, 938)}
ver = lambda f: hashlib.sha1((DOCS / f).read_bytes()).hexdigest()[:8]
AR = str.maketrans("0123456789", "٠١٢٣٤٥٦٧٨٩")

def size(p):
    return (800, 1200) if p.endswith("-p") else next((v for k, v in SIZE.items() if p.startswith(k)), (620, 1342))

def page(L):
    t = lambda p: html.escape(p[L] if L == 0 else p[L].replace("'", "’"), quote=False)
    u = lambda k: t(C.UI[k]); at = lambda k: html.escape(C.UI[k][L])
    root = "" if L == 0 else "../"
    n = lambda x: str(x).translate(AR) if L == 0 else str(x)
    ic = lambda k, c="": f'<svg class="ic {c}" viewBox="0 0 24 24" aria-hidden="true">{IC[k]}</svg>'
    src = lambda p: f'{root}s/{("ar","en")[L]}/{p}.webp'
    pick = lambda p: p[L] if isinstance(p, tuple) else p
    lng = ("ar", "en")[L]
    def media(p, alt, eager=False):
        a = html.escape(alt); W, H = size(p)
        if p.startswith("video:"):
            f = f"{root}s/{lng}/{p[6:]}"
            return f'<video muted loop playsinline preload="{"metadata" if eager else "none"}" poster="{src("r-similar")}" width="{W}" height="{H}" aria-label="{a}"><source src="{f}.webm" type="video/webm"><source src="{f}.mp4" type="video/mp4"></video>'
        return f'<img src="{src(p)}" alt="{a}" width="{W}" height="{H}" decoding="async"{"" if eager else " loading=lazy"}>'
    def dev(p, alt, cls="", eager=False):
        """a device: its picture in a thin gold and ink frame, the right shape for the screen it shows"""
        W, H = size(p); k = "la" if p.startswith("desk-") else "fo" if p.startswith("fold-") else "tb" if p.startswith("tab-") else "ph"
        return f'<div class="dv {k} {cls}" style="--r:{W / H:.4f}"><div class="sc">{media(p, alt, eager)}</div></div>'
    def folio(items, k="", split=None):
        """a page with notes in its margins; a gold thread ties the chosen note to its place on the screen"""
        its = [(pick(s), a, b_) for s, a, b_ in items]; m = split or (len(its) + 1) // 2; out = []
        for i, (s, a, b_) in enumerate(its):
            sp = C.SPOT[s]; x = sp[0] if L == 0 or len(sp) > 2 else 100 - sp[0]
            out.append(f'<li{" class=on" if i == 0 else ""} data-x="{x}" data-y="{sp[1]}"><h3><button type="button">{t(a)}</button></h3><p>{t(b_)}</p></li>')
        lf = "".join(dev(s, a[L], "" if i else "on") for i, (s, a, _) in enumerate(its))
        return f'<div class="folio {k}"><div class="leaf">{lf}</div><ol class="na">{"".join(out[:m])}</ol><ol class="nb">{"".join(out[m:])}</ol><svg class="th" aria-hidden="true"></svg></div>'
    hour = {h[1]: h[0] for h in C.HOURS}
    def head(cid, h, p=None):
        return f'<header class="sh"><b class="hr">{t(hour[cid])}</b><h2>{t(h)}</h2>{f"<p>{t(p)}</p>" if p else ""}</header>'
    stores = f'''<div class="stores"><a class="st" href="{C.PLAY}" aria-label="{at("play")}"><svg viewBox="0 0 24 24" aria-hidden="true"><path fill="#4db6ff" d="M4 2.6v18.8L13.6 12z"/><path fill="#5fd38a" d="M4 2.6 13.6 12l3-3z"/><path fill="#ff6b62" d="M4 21.4 13.6 12l3 3z"/><path fill="#ffcf4a" d="m16.6 9 3.9 2.2a.9.9 0 0 1 0 1.6L16.6 15l-3-3z"/></svg><span><small>{u("on")}</small>Google Play</span></a><a class="st" href="{C.MS}" aria-label="{at("ms")}"><svg viewBox="0 0 24 24" aria-hidden="true"><path fill="#f25022" d="M3 3h8.4v8.4H3z"/><path fill="#7fba00" d="M12.6 3H21v8.4h-8.4z"/><path fill="#00a4ef" d="M3 12.6h8.4V21H3z"/><path fill="#ffb900" d="M12.6 12.6H21V21h-8.4z"/></svg><span><small>{u("on")}</small>Microsoft Store</span></a></div>'''

    P = {p[0]: p for p in C.PINS}
    chap = lambda c, k="": f'<section class="ch {c}" id="{c}">{head(c, P[c][2])}{folio(P[c][3], k)}</section>'
    H = C.HIFZ; steps = [1, 3, 7, 14, 30, 60, 120]
    line = "".join(f'<li><b>{n(d)}</b></li>' for d in steps)
    hifz = f'''<section class="ch hifz" id="hifz">{head("hifz", H["h"], H["p"])}<figure class="hops"><figcaption>{t(H["days"])}</figcaption><svg aria-hidden="true"></svg><ol>{line}</ol></figure>{folio([(s, a, b_) for s, _, a, b_ in H["cards"]])}</section>'''

    W = C.WIDGETS; w = lambda a, e: (a, e)[L]
    times = [("الفجر", "Fajr", "5:37"), ("الظهر", "Dhuhr", "12:05"), ("العصر", "Asr", "2:46"), ("المغرب", "Maghrib", "5:04"), ("العشاء", "Isha", "6:27")]
    cells = "".join(f'<span{" class=on" if i == 2 else ""}><small>{w(a, e)}</small>{n(x)}</span>' for i, (a, e, x) in enumerate(times))
    star = '<svg class="ws" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 1l2.6 4.7L19.8 4.2l-1.5 5.2L23 12l-4.7 2.6 1.5 5.2-5.2-1.5L12 23l-2.6-4.7-5.2 1.5 1.5-5.2L1 12l4.7-2.6L4.2 4.2l5.2 1.5z"/></svg>'
    wd = f'''<div class="wg w2"><div class="wh">{ic("bell")}<div><b>{w("صلاة العصر", "Asr prayer")}</b><small>{w("بغداد", "Baghdad")}</small></div>{star}</div><div class="wt"><strong>{n("2:46")}</strong><span><small>{w("باقي", "Left")}</small>{n("1:12")}</span></div><div class="wc">{cells}</div></div>
<div class="wg"><p class="dk" lang="ar" dir="rtl">سُبْحَانَ اللَّهِ</p><button type="button" class="ring" id="wT" data-of="{w("من ٣٣", "of 33")}" aria-label="{w("سبّح", "Count")}"><svg viewBox="0 0 100 100" aria-hidden="true"><circle cx="50" cy="50" r="44"/><circle class="p" cx="50" cy="50" r="44" pathLength="33" stroke-dasharray="12 33"/></svg><b>{n(12)}</b><small>{w("من ٣٣", "of 33")}</small></button></div>
<div class="wg"><div class="wh">{ic("bell")}<div><b>{w("العصر", "Asr")}</b><small>{w("بعد ساعة و١٢ دقيقة", "in 1 h 12 min")}</small></div></div><strong class="big">{n("2:46")}</strong></div>
<div class="wg w2"><div class="wh">{ic("book-open")}<div><b>{w("آية اليوم", "Ayah of the day")}</b><small>{w("سورة الرعد، الآية ٢٨", "Surah Ar-Ra'd, ayah 28")}</small></div>{star}</div><img class="ay" src="{root}s/ayah.webp" alt="{w("ألا بذكر الله تطمئن القلوب", "Unquestionably, by the remembrance of Allah hearts are assured")}" width="456" height="80" loading="lazy" decoding="async"></div>
<div class="wg w2"><div class="wh">{ic("book-heart")}<div><b>{w("أذكار الصباح", "Morning adhkar")}</b><small>{w("٥ من ١٦، بعد الفجر حتى الضحى", "5 of 16, after fajr until mid-morning")}</small></div>{star}</div><i class="wb"></i><p class="dk" lang="ar" dir="rtl">بِسْمِ اللَّهِ الَّذِي لَا يَضُرُّ مَعَ اسْمِهِ شَيْءٌ فِي الْأَرْضِ وَلَا فِي السَّمَاءِ وَهُوَ السَّمِيعُ الْعَلِيمُ</p><small class="wf">{w("٣ مرات، رواه أبو داود والترمذي", "3 times, narrated by Abu Dawud and At-Tirmidhi")}</small></div>
<div class="wg"><div class="wh">{ic("flag")}<div><b>{w("ورد اليوم", "Today's wird")}</b><small>{w("على الخطة", "On plan")}</small></div></div><strong class="big">{n(193)}<i>{n(212)}</i></strong></div>'''
    wd = wd[:wd.rindex('\n<div class="wg"')]   # the wird card belongs to the app's today card, it is not a widget
    widgets = f'<section class="widgets" id="widgets"><header class="sh"><h2>{t(W["h"])}</h2><p>{t(W["p"])}</p></header><div class="home"><div class="wgrid">{wd}</div><svg class="town" data-seed="4021" aria-hidden="true"></svg></div></section>'
    Y = C.PRAYER
    prayer = f'<section class="ch prayer" id="prayer">{head("prayer", Y["h"], Y["p"])}{folio(Y["items"])}</section>'

    O = C.WORDS
    rt = html.escape(O["root"][L])
    words = f'''<section class="ch words" id="words">{head("words", O["h"])}<div class="wbw"><div><h3>{t(O["wh"])}</h3><p>{t(O["wp"])}</p></div>{dev("desk-wbw", O["wh"][L], "on")}</div>
<div class="qs"><canvas id="skyC" data-src="{root}sky.json" data-root="{rt}" aria-hidden="true"></canvas><div class="st2"><h3>{t(O["sh"])}</h3><p>{t(O["sp"])}</p></div><p class="rp" id="rootP"><b lang="ar" dir="rtl"></b><span>{t(O["try"])}</span></p></div></section>'''

    K = C.LOOKS
    st = "".join(f'<button type="button" aria-pressed="{"true" if i == 0 else "false"}" style="--c:{c}"><img src="{src(s)}" alt="" width="620" height="1342" loading="lazy" decoding="async"><span>{t(a)}</span></button>' for i, (s, c, _, a) in enumerate(K["items"]))
    looks = f'<section class="looks" id="looks"><header class="sh"><h2>{t(K["h"])}</h2><p>{t(K["p"])}</p></header><div class="strips">{st}</div></section>'

    D = C.DEVICES
    dm = "".join(f'<div data-r="{size(s)[0] / size(s)[1]:.4f}">{media(s, b_[L])}</div>' for s, _, b_ in D["items"])
    db = "".join(f'<button type="button" aria-pressed="{"true" if i == 0 else "false"}" data-d="{html.escape(b_[L])}">{t(a)}</button>' for i, (_, a, b_) in enumerate(D["items"]))
    devices = f'''<section class="devices" id="devices"><header class="sh"><h2>{t(D["h"])}</h2><p>{t(D["p"])}</p></header><div class="bench"><div class="fr"><div class="in">{dm}</div><button type="button" class="hd" role="slider" aria-label="{html.escape(D["aria"][L])}" aria-valuemin="1" aria-valuemax="{len(D["items"])}" aria-valuenow="1"><i></i></button></div></div><div class="db">{db}</div><p class="dd" aria-live="polite">{t(D["items"][0][2])}</p></section>'''

    M = C.MORE
    mo = "".join(f'<li>{ic(i)}<div><h3>{t(a)}</h3><p>{t(b)}</p></div></li>' for i, a, b in M["items"])
    more = f'<section class="more" id="more"><header class="sh"><h2>{t(M["h"])}</h2></header><ul>{mo}</ul></section>'

    R = C.TRUST
    trust = f'<section class="trust" id="trust"><div>{ic("lock")}<h2>{t(R["h"])}</h2><p>{t(R["p"])}</p><p class="nt">{t(R["note"])}</p><a href="privacy.html">{t(R["link"])}</a></div></section>'
    G = C.DONATE
    don = f'<section class="donate" id="donate"><div><div><h2>{t(G["h"])}</h2><p>{t(G["p"])}</p><p class="dua">{t(G["dua"])}</p></div><div class="acc"><small>{t(G["l"])}</small><bdi dir="ltr" id="acc">{C.ACCOUNT}</bdi><button type="button" id="cp" data-ok="{html.escape(G["ok"][L])}">{ic("copy")}<span aria-live="polite">{t(G["copy"])}</span></button></div></div></section>'
    Q = C.FAQ
    fq = "".join(f'<details><summary>{t(q)}{ic("chevron-down")}</summary><div><p>{t(a)}</p></div></details>' for q, a in Q["items"])
    faq = f'<section class="faq" id="faq"><h2>{t(Q["h"])}</h2><div>{fq}</div></section>'
    E = C.END
    end = f'<section class="end" id="get"><img src="{root}img/icon.png" alt="" width="88" height="88" loading="lazy"><h2>{t(E["h"])}</h2><p>{t(E["p"])}</p>{stores}<svg class="town" data-seed="77" aria-hidden="true"></svg></section>'

    mn = "".join(f'<a href="#{c}"><small>{t(h)}</small>{t(a)}</a>' for h, c, a, _, _ in C.HOURS) + "".join(f'<a href="#{k}">{t(a)}</a>' for k, a in C.MENU)
    hv = "".join(dev(s, l[L], "on" if i == 0 else "", True) for i, (_, _, _, s, l) in enumerate(C.HOURS))
    mk = "".join(f'<button type="button" aria-pressed="{"true" if i == 0 else "false"}" data-p="{html.escape(l[L])}" data-to="{c}" data-n="{html.escape(a[L])}"><span>{t(h)}</span></button>' for i, (h, c, a, _, l) in enumerate(C.HOURS))
    h0 = C.HOURS[0]
    lang = f'<a class="lg" href="{C.UI["otherhref"][L]}" lang="{C.UI["otherlang"][L]}" hreflang="{C.UI["otherlang"][L]}">{u("other")}</a>'
    url = SITE + ("" if L == 0 else "en/")
    return f'''<!DOCTYPE html>
<!-- written by tools/site/build.py from tools/site/content.py: edit those, not this file -->
<html lang="{u("lang")}" dir="{u("dir")}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<title>{u("title")}</title>
<meta name="description" content="{at("desc")}">
<meta name="theme-color" content="#141f45">
<link rel="canonical" href="{url}">
<link rel="alternate" hreflang="ar" href="{SITE}"><link rel="alternate" hreflang="en" href="{SITE}en/"><link rel="alternate" hreflang="x-default" href="{SITE}">
<meta property="og:type" content="website"><meta property="og:title" content="{at("title")}"><meta property="og:description" content="{at("desc")}"><meta property="og:url" content="{url}"><meta property="og:image" content="{SITE}img/og{"" if L == 0 else "-en"}.jpg"><meta property="og:locale" content="{("ar_AR", "en_GB")[L]}">
<link rel="icon" type="image/png" href="{root}img/favicon.png"><link rel="apple-touch-icon" href="{root}img/icon.png">
<link rel="preload" as="font" type="font/woff2" crossorigin href="{root}fonts/{("kufi-ar", "kufi-en")[L]}.woff2">
<link rel="stylesheet" href="{root}site.css?v={ver("site.css")}">
<script>document.documentElement.classList.add("js")</script>
</head>
<body>
<a class="skip" href="#main">{u("skip")}</a>
<header class="top" id="top"><a class="logo" href="#main"><img src="{root}img/icon.png" alt="" width="34" height="34"><b>{u("name")}</b></a><div>{lang}<button type="button" class="mb" id="mb" aria-expanded="false" aria-controls="menu"><svg viewBox="0 0 76 30" aria-hidden="true"><path d="M4 27a34 23 0 0 1 68 0"/><circle r="5"/></svg><span data-c="{at("close")}" data-o="{at("menu")}">{u("menu")}</span></button></div></header>
<nav class="menu" id="menu" aria-label="{at("menu")}" inert><div>{mn}</div><a class="gt" href="#get">{u("get")}</a></nav>
<main id="main">
<section id="day" data-h="0" aria-labelledby="t">
<div class="sky" aria-hidden="true"><i></i><i></i><i></i><i></i><i></i><i></i></div><canvas id="stars" aria-hidden="true"></canvas>
<svg id="arc" aria-hidden="true"><path class="base"/><path class="run"/></svg>
<svg class="town far" data-seed="77" aria-hidden="true"></svg><svg class="town near" data-seed="4021" aria-hidden="true"></svg>
<div id="stage">{hv}</div><div id="ground" aria-hidden="true"></div>
<div id="marks" role="group" aria-label="{at("sun")}">{mk}</div>
<button id="sun" type="button" role="slider" aria-label="{at("sun")}" aria-valuemin="1" aria-valuemax="{len(C.HOURS)}" aria-valuenow="1" aria-valuetext="{html.escape(h0[0][L])}"><i></i></button>
<div class="say"><h1 id="t">{u("h1")}</h1><div class="now"><b>{t(h0[0])}</b><p>{t(h0[4])}</p><a href="#{h0[1]}">{t(h0[2])}</a></div>{stores}</div>
</section>
{prayer}
{widgets}
{chap("mushaf")}
{devices}
{chap("listen", "row")}
{hifz}
{chap("recite")}
{words}
{looks}
{more}
{trust}
{faq}
{don}
{end}
</main>
<footer><p>{t(E["foot"])}</p><nav><a href="privacy.html">{t(R["link"])}</a>{lang}</nav><small>{t(E["by"])}</small></footer>
<script src="{root}site.js?v={ver("site.js")}" defer></script>
</body>
</html>
'''

def md(text):
    """the little Markdown that PRIVACY.md uses"""
    out, ul = [], False
    def inl(x):
        x = html.escape(x, quote=False)
        x = re.sub(r"\*\*(.+?)\*\*", r"<strong>\1</strong>", x)
        x = re.sub(r"[\w.]+@[\w.]+\w", lambda m: f'<a href="mailto:{m[0]}" dir="ltr">{m[0]}</a>', x)
        return re.sub(r"https://[^\s<]+", lambda m: f'<a href="{m[0]}" dir="ltr">{m[0]}</a>', x)
    for l in text.strip().splitlines():
        li = l.startswith("- ")
        if ul and not li: out.append("</ul>")
        if li and not ul: out.append("<ul>")
        ul = li
        if li: out.append(f"<li>{inl(l[2:])}</li>")
        elif l.startswith("## "): out.append(f"<h2>{inl(l[3:])}</h2>")
        elif l.startswith("# "): out.append(f"<h1>{inl(l[2:])}</h1>")
        elif l.strip(): out.append(f"<p>{inl(l)}</p>")
    return "\n".join(out + (["</ul>"] if ul else []))

def privacy(L):
    a, e = (DOCS.parent / "PRIVACY.md").read_text(encoding="utf8").split("\n---\n")
    root = "" if L == 0 else "../"; g = lambda p: html.escape(p[L]); u = lambda k: g(C.UI[k]); V = C.PRIVACY
    return f'''<!DOCTYPE html>
<!-- written by tools/site/build.py from PRIVACY.md: edit that, not this file -->
<html lang="{u("lang")}" dir="{u("dir")}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>{g(V["title"])}</title>
<meta name="description" content="{g(V["desc"])}">
<meta name="theme-color" content="#fbf5e8">
<link rel="canonical" href="{SITE}{("", "en/")[L]}privacy.html">
<link rel="alternate" hreflang="ar" href="{SITE}privacy.html"><link rel="alternate" hreflang="en" href="{SITE}en/privacy.html">
<link rel="icon" type="image/png" href="{root}img/favicon.png"><link rel="apple-touch-icon" href="{root}img/icon.png">
<link rel="stylesheet" href="{root}site.css?v={ver("site.css")}">
</head>
<body class="doc">
<header class="top on"><a class="logo" href="./"><img src="{root}img/icon.png" alt="" width="34" height="34"><b>{u("name")}</b></a><div><a class="lg" href="{("en/", "../")[L]}privacy.html" lang="{C.UI["otherlang"][L]}" hreflang="{C.UI["otherlang"][L]}">{u("other")}</a></div></header>
<main>
{md((a, e)[L])}
<a class="back" href="./">{g(V["back"])}</a>
</main>
</body>
</html>
'''

def iso(h):
    """Latin words inside Arabic sentences go in <bdi>, so they do not drag the punctuation around them"""
    top, body = h.split("<body", 1); out, off = [], 0
    for x in re.split(r"(<[^>]+>)", body):
        if x.startswith("<"):
            if re.match(r"<(script|bdi|a [^>]*dir=\"ltr\")", x): off = 1
            elif re.match(r"</(script|bdi|a)>", x): off = 0
        elif not off and re.search("[\u0600-\u06ff]", x):
            x = re.sub(r"(?<![&A-Za-z0-9])[A-Za-z][A-Za-z0-9.+-]*(?: [A-Za-z0-9]+)*(?<!\.)", lambda m: f"<bdi>{m[0]}</bdi>", x)
        out.append(x)
    return top + "<body" + "".join(out)

if __name__ == "__main__":
    for L, f in enumerate(("index.html", "en/index.html")):
        (DOCS / f).write_text((page(L) if L else iso(page(L))), encoding="utf8"); print(f, (DOCS / f).stat().st_size)
        q = DOCS / f.replace("index", "privacy"); q.write_text((privacy(L) if L else iso(privacy(L))), encoding="utf8"); print(q.relative_to(DOCS), q.stat().st_size)
