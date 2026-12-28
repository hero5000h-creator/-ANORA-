#!/usr/bin/env python3
"""Writes the site: docs/index.html (Arabic) and docs/en/index.html (English) from content.py.
Style and motion are shared: docs/site.css and docs/site.js. Run: python3 tools/site/build.py"""
import hashlib, html, json, pathlib, re, sys
sys.dont_write_bytecode = True
HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import content as C
DOCS = HERE.parent.parent / "docs"
IC = json.loads((HERE / "icons.json").read_text())
SITE = "https://anora-quran.pages.dev/"
KIND = {"fold-": ("fo", 884, 1104), "tab-": ("ta", 1280, 800), "desk-": ("la", 1440, 900)}
ver = lambda f: hashlib.sha1((DOCS / f).read_bytes()).hexdigest()[:8]
AR = str.maketrans("0123456789", "٠١٢٣٤٥٦٧٨٩")

def IMG(root, L, s, alt):
    W, H = next((KIND[k][1:] for k in KIND if s.startswith(k)), (1342, 620) if s.startswith("land-") else (620, 1342))
    return f'<img src="{root}s/{("ar","en")[L]}/{s}.webp" alt="{html.escape(alt)}" width="{W}" height="{H}" loading="lazy" decoding="async">'

def page(L):
    t = lambda p: html.escape(p[L] if L == 0 else p[L].replace("'", "’"), quote=False)
    u = lambda k: t(C.UI[k]); at = lambda k: html.escape(C.UI[k][L])
    root = "" if L == 0 else "../"
    n = lambda x: str(x).translate(AR) if L == 0 else str(x)
    ic = lambda k, c="": f'<svg class="ic {c}" viewBox="0 0 24 24" aria-hidden="true">{IC[k]}</svg>'
    src = lambda p: f'{root}s/{("ar","en")[L]}/{p}.webp'
    pick = lambda p: p[L] if isinstance(p, tuple) else p
    def phone(p, alt="", cls="", lazy=True):
        p = pick(p); a = html.escape(alt)
        if p.startswith("video:"):
            v = p[6:]
            m = f'<video muted loop playsinline preload="none" poster="{src("r-similar")}" aria-label="{a}" data-play><source src="{root}s/{("ar","en")[L]}/{v}.mp4" type="video/mp4"><source src="{root}s/{("ar","en")[L]}/{v}.webm" type="video/webm"></video>'
        else:
            for k in KIND:
                if p.startswith(k): cls += " " + KIND[k][0]; W, H = KIND[k][1:]; break
            else: W, H = 620, 1342
            m = f'<img src="{src(p)}" alt="{a}" width="{W}" height="{H}"{" loading=lazy decoding=async" if lazy else " fetchpriority=high"}>'
            if p.startswith("tab-"): m = f'<picture><source media="(max-width:899px),(max-aspect-ratio:11/10)" srcset="{src(p + "-p")}" width="800" height="1200">{m}</picture>'
        return f'<div class="ph {cls}">{m}</div>'
    WIDE = lambda p, c: f'<div class="ph ta {c}"><img src="{src(p)}" alt="" width="1280" height="800" loading="lazy" decoding="async"></div>'
    stores = f'''<div class="stores"><a class="st" href="{C.PLAY}" aria-label="{at("play")}"><svg viewBox="0 0 24 24" aria-hidden="true"><path fill="#4db6ff" d="M4 2.6v18.8L13.6 12z"/><path fill="#5fd38a" d="M4 2.6 13.6 12l3-3z"/><path fill="#ff6b62" d="M4 21.4 13.6 12l3 3z"/><path fill="#ffcf4a" d="m16.6 9 3.9 2.2a.9.9 0 0 1 0 1.6L16.6 15l-3-3z"/></svg><span><small>{u("on")}</small>Google Play</span></a><a class="st" href="{C.MS}" aria-label="{at("ms")}"><svg viewBox="0 0 24 24" aria-hidden="true"><path fill="#f25022" d="M3 3h8.4v8.4H3z"/><path fill="#7fba00" d="M12.6 3H21v8.4h-8.4z"/><path fill="#00a4ef" d="M3 12.6h8.4V21H3z"/><path fill="#ffb900" d="M12.6 12.6H21V21h-8.4z"/></svg><span><small>{u("on")}</small>Microsoft Store</span></a></div>'''

    def pin(p):
        pid, dark, head, items = p
        lis = "".join(f'<li{" class=on" if i == 0 else ""}><h3><button type="button" data-go="{i}">{t(a)}</button></h3><div class="d"><p>{t(b)}</p></div></li>' for i, (_, a, b) in enumerate(items))
        phs = "".join(phone(s, a[L], "" if i else "on") for i, (s, a, _) in enumerate(items))
        dash = "".join(f'<i{" class=on" if i == 0 else ""}></i>' for i in range(len(items)))
        return f'''<section class="pin{" dark" if dark else ""}" id="{pid}" data-n="{len(items)}" style="--n:{len(items)}"><div class="stage"><div class="tx"><h2>{t(head)}</h2><ol>{lis}</ol><div class="dash" aria-hidden="true">{dash}</div></div><div class="phs">{phs}</div></div></section>'''
    pins = {p[0]: pin(p) for p in C.PINS}

    H = C.HIFZ; steps = [1, 3, 7, 14, 30, 60, 120]
    line = "".join(f'<li style="--i:{i}"><b>{n(d)}</b></li>' for i, d in enumerate(steps))
    cards = "".join(f'<article class="card rise{" dn" if s in ("plan", "weak", "mutall", "quiz") else ""}"><div class="ct">{ic(i)}<h3>{t(a)}</h3><p>{t(b)}</p></div>{phone(s, a[L])}</article>' for s, i, a, b in H["cards"])
    hifz = f'''<section class="hifz" id="hifz"><header class="sh rise"><h2>{t(H["h"])}</h2><p>{t(H["p"])}</p></header>
<div class="space dark rise"><p>{t(H["days"])}</p><ol>{line}</ol></div><div class="cards">{cards}</div></section>'''

    W = C.WIDGETS; w = lambda a, e: (a, e)[L]
    times = [("الفجر", "Fajr", "5:37"), ("الظهر", "Dhuhr", "12:05"), ("العصر", "Asr", "2:46"), ("المغرب", "Maghrib", "5:04"), ("العشاء", "Isha", "6:27")]
    cells = "".join(f'<span{" class=on" if i == 2 else ""}><small>{w(a, e)}</small>{n(x)}</span>' for i, (a, e, x) in enumerate(times))
    star = '<svg class="ws" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 1l2.6 4.7L19.8 4.2l-1.5 5.2L23 12l-4.7 2.6 1.5 5.2-5.2-1.5L12 23l-2.6-4.7-5.2 1.5 1.5-5.2L1 12l4.7-2.6L4.2 4.2l5.2 1.5z"/></svg>'
    wd = f'''<div class="wg w2" style="--x:-46%;--y:62%;--r:-9deg"><div class="wh">{ic("bell")}<div><b>{w("صلاة العصر", "Asr prayer")}</b><small>{w("بغداد", "Baghdad")}</small></div>{star}</div><div class="wt"><strong>{n("2:46")}</strong><span><small>{w("باقي", "Left")}</small>{n("1:12")}</span></div><div class="wc">{cells}</div></div>
<div class="wg" style="--x:70%;--y:-30%;--r:11deg"><p class="dk" lang="ar" dir="rtl">سُبْحَانَ اللَّهِ</p><button type="button" class="ring" id="wT" data-of="{w("من ٣٣", "of 33")}" aria-label="{w("سبّح", "Count")}"><svg viewBox="0 0 100 100" aria-hidden="true"><circle cx="50" cy="50" r="44"/><circle class="p" cx="50" cy="50" r="44" pathLength="33" stroke-dasharray="12 33"/></svg><b>{n(12)}</b><small>{w("من ٣٣", "of 33")}</small></button></div>
<div class="wg" style="--x:52%;--y:-40%;--r:-13deg"><div class="wh">{ic("bell")}<div><b>{w("العصر", "Asr")}</b><small>{w("بعد ساعة و١٢ دقيقة", "in 1 h 12 min")}</small></div></div><strong class="big">{n("2:46")}</strong></div>
<div class="wg w2" style="--x:-38%;--y:-70%;--r:8deg"><div class="wh">{ic("book-open")}<div><b>{w("آية اليوم", "Ayah of the day")}</b><small>{w("سورة الرعد، الآية ٢٨", "Surah Ar-Ra'd, ayah 28")}</small></div>{star}</div><img class="ay" src="{root}s/ayah.webp" alt="{w("ألا بذكر الله تطمئن القلوب", "Unquestionably, by the remembrance of Allah hearts are assured")}" width="456" height="80" loading="lazy" decoding="async"></div>
<div class="wg w2" style="--x:34%;--y:-120%;--r:-6deg"><div class="wh">{ic("book-heart")}<div><b>{w("أذكار الصباح", "Morning adhkar")}</b><small>{w("٥ من ١٦، بعد الفجر حتى الضحى", "5 of 16, after fajr until mid-morning")}</small></div>{star}</div><i class="wb"></i><p class="dk" lang="ar" dir="rtl">بِسْمِ اللَّهِ الَّذِي لَا يَضُرُّ مَعَ اسْمِهِ شَيْءٌ فِي الْأَرْضِ وَلَا فِي السَّمَاءِ وَهُوَ السَّمِيعُ الْعَلِيمُ</p><small class="wf">{w("٣ مرات، رواه أبو داود والترمذي", "3 times, narrated by Abu Dawud and At-Tirmidhi")}</small></div>
<div class="wg" style="--x:-60%;--y:-110%;--r:14deg"><div class="wh">{ic("flag")}<div><b>{w("ورد اليوم", "Today's wird")}</b><small>{w("على الخطة", "On plan")}</small></div></div><strong class="big">{n(193)}<i>{n(212)}</i></strong></div>'''
    # the wird card is part of the app's today card, not a widget: keep the widgets to the four the app has
    wd = wd[:wd.rindex('\n<div class="wg"')]
    widgets = f'''<section class="widgets" id="widgets"><header class="sh"><h2>{t(W["h"])}</h2><p>{t(W["p"])}</p></header><div class="wgrid">{wd}</div></section>'''

    P = C.PRAYER
    rows = "".join(f'<li>{phone(s, a[L])}<h3>{t(a)}</h3><p>{t(b)}</p></li>' for s, a, b in P["items"])
    prayer = f'''<section class="prayer" id="prayer"><header class="sh rise"><h2>{t(P["h"])}</h2><p>{t(P["p"])}</p></header><ul class="snap" tabindex="0" aria-label="{html.escape(P["h"][L])}">{rows}</ul></section>'''

    O = C.WORDS
    rt = html.escape(O["root"][L])
    words = f'''<section class="words" id="words"><header class="sh rise"><h2>{t(O["h"])}</h2></header><div class="wbw rise"><div><h3>{t(O["wh"])}</h3><p>{t(O["wp"])}</p></div>{phone("desk-wbw", O["wh"][L])}</div>
<div class="sky dark"><canvas id="skyC" data-src="{root}sky.json" data-root="{rt}" aria-hidden="true"></canvas><div class="st2"><h3>{t(O["sh"])}</h3><p>{t(O["sp"])}</p></div><p class="rp" id="rootP"><b lang="ar" dir="rtl"></b><span>{t(O["try"])}</span></p></div></section>'''

    K = C.LOOKS
    sw = "".join(f'<button type="button" role="radio" aria-checked="{"true" if i == 0 else "false"}" data-i="{i}" data-bg="{bg}" style="--c:{c}" aria-label="{html.escape(a[L])}"></button>' for i, (_, c, bg, a) in enumerate(K["items"]))
    im = "".join(phone(s, a[L], "" if i else "on") for i, (s, _, _, a) in enumerate(K["items"]))
    nm = "".join(f'<b{" class=on" if i == 0 else ""} aria-hidden="true">{t(x[3])}</b>' for i, x in enumerate(K["items"]))
    looks = f'''<section class="looks" id="looks"><div class="lt"><h2>{t(K["h"])}</h2><div class="nm">{nm}</div><div class="sw" role="radiogroup" aria-label="{html.escape(K["h"][L])}">{sw}</div><p>{t(K["p"])}</p></div><div class="li">{im}</div></section>'''

    D = C.DEVICES
    li = "".join(f'<li{" class=on" if i == 0 else ""}><h3>{t(a)}</h3><p>{t(b)}</p><div class="mi">{IMG(root, L, s, a[L])}</div></li>' for i, (s, _, _, a, b) in enumerate(D["items"]))
    bt = "".join(f'<button type="button" aria-pressed="{"true" if i == 0 else "false"}">{ic(k)}<span>{t(x)}</span></button>' for i, (_, k, x, _, _) in enumerate(D["items"]))
    devices = f'<section class="devices" id="devices" style="--n:{len(D["items"])}"><div class="stage"><h2>{t(D["h"])}</h2><ol>{li}</ol><div class="db">{bt}</div><div class="mw"><div class="mf"></div></div></div></section>'

    M = C.MORE
    mo = "".join(f'<li class="rise">{ic(i)}<div><h3>{t(a)}</h3><p>{t(b)}</p></div></li>' for i, a, b in M["items"])
    more = f'<section class="more" id="more"><header class="sh rise"><h2>{t(M["h"])}</h2></header><ul>{mo}</ul></section>'

    R = C.TRUST
    trust = f'<section class="trust dark" id="trust"><div>{ic("lock")}<h2>{t(R["h"])}</h2><p>{t(R["p"])}</p><p class="nt">{t(R["note"])}</p><a href="{C.PRIV}">{t(R["link"])}</a></div></section>'
    G = C.DONATE
    don = f'<section class="donate" id="donate"><div class="rise"><div><h2>{t(G["h"])}</h2><p>{t(G["p"])}</p><p class="dua">{t(G["dua"])}</p></div><div class="acc"><small>{t(G["l"])}</small><bdi dir="ltr" id="acc">{C.ACCOUNT}</bdi><button type="button" id="cp" data-ok="{html.escape(G["ok"][L])}">{ic("copy")}<span aria-live="polite">{t(G["copy"])}</span></button></div></div></section>'
    Q = C.FAQ
    fq = "".join(f'<details><summary>{t(q)}{ic("chevron-down")}</summary><div><p>{t(a)}</p></div></details>' for q, a in Q["items"])
    faq = f'<section class="faq" id="faq"><h2>{t(Q["h"])}</h2><div>{fq}</div></section>'
    E = C.END
    end = f'<section class="end dark" id="get"><img src="{root}img/icon.png" alt="" width="88" height="88" loading="lazy"><h2>{t(E["h"])}</h2><p>{t(E["p"])}</p>{stores}</section>'

    words_say = " ".join(f"<span>{html.escape(x)}</span>" for x in C.UI["say"][L].split())
    mn = "".join(f'<a href="#{k}" style="--i:{i}">{t(a)}</a>' for i, (k, a) in enumerate(C.MENU))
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
<meta name="theme-color" content="#ffffff">
<link rel="canonical" href="{url}">
<link rel="alternate" hreflang="ar" href="{SITE}"><link rel="alternate" hreflang="en" href="{SITE}en/"><link rel="alternate" hreflang="x-default" href="{SITE}">
<meta property="og:type" content="website"><meta property="og:title" content="{at("title")}"><meta property="og:description" content="{at("desc")}"><meta property="og:url" content="{url}"><meta property="og:image" content="{SITE}img/og{"" if L == 0 else "-en"}.jpg"><meta property="og:locale" content="{("ar_AR", "en_GB")[L]}">
<link rel="icon" type="image/png" href="{root}img/favicon.png"><link rel="apple-touch-icon" href="{root}img/icon.png">
<link rel="preload" as="font" type="font/woff2" crossorigin href="{root}fonts/alexandria-{L}.woff2">
<link rel="stylesheet" href="{root}site.css?v={ver("site.css")}">
<script>matchMedia("(prefers-reduced-motion: reduce)").matches||document.documentElement.classList.add("m")</script>
</head>
<body>
<a class="skip" href="#main">{u("skip")}</a>
<header class="top" id="top"><a class="logo" href="#main"><img src="{root}img/icon.png" alt="" width="34" height="34"><b>{u("name")}</b></a><div>{lang}<button type="button" class="mb" id="mb" aria-expanded="false" aria-controls="menu" aria-label="{at("menu")}" data-c="{at("close")}" data-o="{at("menu")}"><i></i><i></i></button></div></header>
<nav class="menu" id="menu" aria-label="{at("menu")}" inert><div>{mn}</div><a class="gt" href="#get">{u("get")}</a></nav>
<main id="main">
<section class="hero"><div class="stage"><div class="ht"><h1><span>{u("h1a")}</span> <span class="b">{u("h1b")}</span></h1>{stores}<p>{u("free")}</p></div><h2 class="fan">{u("fan")}</h2><div class="hp">{phone("desk-page-night", "", "f3")}{WIDE("tab-page", "f2")}{phone("fold-sheet", "", "f1")}{phone("home", C.UI["title"][L], "f0", False)}</div></div></section>
<section class="say"><div class="stage dark"><p>{words_say}</p></div></section>
{pins["mushaf"]}
{pins["recite"]}
{hifz}
{pins["listen"]}
{devices}
{widgets}
{prayer}
{words}
{looks}
{more}
{trust}
{don}
{faq}
{end}
</main>
<footer><p>{t(E["foot"])}</p><nav><a href="{C.PRIV}">{t(R["link"])}</a><a href="{C.BUGS[:-7]}">{t(E["src"])}</a>{lang}</nav><small>{t(E["by"])}</small></footer>
<script src="{root}site.js?v={ver("site.js")}" defer></script>
</body>
</html>
'''

if __name__ == "__main__":
    for L, f in enumerate(("index.html", "en/index.html")):
        (DOCS / f).write_text(page(L), encoding="utf8"); print(f, (DOCS / f).stat().st_size)
