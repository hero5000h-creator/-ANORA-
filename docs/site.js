/* ANORA site: one scroll reader moves every scene; nothing runs while the page is still */
(() => {
const $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];
const root = document.documentElement, M = root.classList.contains('m'), ar = root.lang === 'ar';
const num = n => ar ? String(n).replace(/\d/g, d => '٠١٢٣٤٥٦٧٨٩'[d]) : String(n);
const cl = (v, a = 0, b = 1) => Math.min(b, Math.max(a, v)), ease = t => 1 - (1 - t) ** 3;
const top = $('#top'), darks = $$('.dark'), hero = $('.hero'), say = $('.say'), words = $$('.say span'), dev = $('.devices'), wg = $('.wgrid');
const hs = hero.firstElementChild, ss = say.firstElementChild;
const pins = $$('.pin').map(el => ({ el, n: +el.dataset.n, li: $$('li', el), ph: $$('.phs .ph', el), ds: $$('.dash i', el), at: -1 }));
pins.forEach(P => P.k = P.ph.map(p => /\b(fo|ta|la)\b/.exec(p.className)?.[1]));

const pinGo = (P, x) => {
  const at = cl(Math.floor(x + .5), 0, P.n - 1);
  P.ph.forEach((p, i) => {
    const e = i ? ease(cl((x - i + .85) / .7)) : 1, c = i < P.n - 1 ? ease(cl((x - i - .15) / .7)) : 0, d = cl(x - i - 1);
    p.classList.toggle('on', e > 0 && d < 1);
    p.style.transform = `translate3d(0,${(1 - e) * 125 - c * 3.5 - d * 2}%,0) scale(${1 - c * .07 - d * .05})`;
    p.style.setProperty('--o', c * .45);
    /* a device of another shape would show round the next one: it fades away under it */
    p.style.opacity = P.k[i] !== P.k[i + 1] ? 1 - cl(c * 1.6 - .5) : 1;
  });
  if (at !== P.at) {
    P.at = at; P.li.forEach((l, i) => { l.classList.toggle('on', i === at); l.classList.toggle('was', i < at) }); P.ds.forEach((d, i) => d.classList.toggle('on', i === at));
    P.ph.forEach((p, i) => { const v = p.firstElementChild; if (v.tagName === 'VIDEO') i === at && P.near ? v.play().catch(() => {}) : v.pause() });
  }
};

/* one frame turns into every device: phone, phone on its side, foldable, tablet, laptop */
const dl = $$('li', dev), db = $$('.db button', dev), mw = $('.mw', dev), mf = $('.mf', dev), DN = dl.length, mi = $$('.mi img', dev); let Z = [], dAt = -1, inn, ho, cr, ba;
if (M) { mf.innerHTML = '<div class="in"></div><i class="ho"></i><i class="ba"></i>'; [inn, ho, ba] = mf.children; mi.forEach(i => { i.loading = 'eager'; inn.append(i) }); cr = inn.appendChild(document.createElement('i')); cr.className = 'cr' }
const sizes = () => { if (!M) return; const W = innerWidth - 40, h = mw.clientHeight - 44, box = (a, w, m = 1e4) => { const x = Math.min(w, W, Math.min(h, m) * a); return [x, x / a] };
  /* width, height, bezel, corner */
  const p = box(412 / 892, W, 680), l = box(892 / 412, 800), f = box(884 / 1104, 660), t = box(1.6, 940), c = box(1.6, Math.min(W * .9, 1000)); Z = [[...p, p[1] * .0125, p[1] * .068], [...l, l[0] * .0125, l[0] * .068], [...f, 9, 26], [...t, 11, 26], [...c, 9, 16]]; dAt = -1 };
const mix = (a, b, t) => a + (b - a) * t;
const morph = x => {
  const i = Math.min(DN - 2, Math.floor(x)), q = cl((x - i - .3) / .5), t = q * q * (3 - 2 * q), A = Z[i], B = i ? Z[i + 1] : [Z[1][1], Z[1][0], Z[1][2], Z[1][3]];
  const [w, h, z, c] = A.map((v, k) => mix(v, B[k], t)), iw = w - 2 * z, ih = h - 2 * z;
  mf.style.cssText = `width:${w}px;height:${h}px;border-radius:${c}px;transform:rotate(${i ? 0 : -90 * t}deg)`; inn.style.cssText = `inset:${z}px;border-radius:${Math.max(6, c - z)}px`;
  mi.forEach((m, k) => { const on = k === i ? 1 : k === i + 1 ? cl((t - .35) / .3) : 0, r = !i && k === 1; m.style.cssText = `opacity:${on};width:${r ? ih : iw}px;height:${r ? iw : ih}px;transform:translate(-50%,-50%) rotate(${r ? 90 : 0}deg)`; });
  ho.style.opacity = i ? i === 1 ? cl(1 - t * 3) : 0 : 1; ho.style.cssText += i === 1 ? ';top:calc(50% - 5px);left:14px' : ''; if (i === 0) ho.style.cssText = 'opacity:1';
  cr.style.opacity = i === 1 ? t : i === 2 ? 1 - t : 0; ba.style.opacity = i === 3 ? cl(t * 3 - 2) : 0;
  const at = cl(Math.round(x), 0, DN - 1); if (at !== dAt) { dAt = at; dl.forEach((l, k) => { l.classList.toggle('on', k === at); l.classList.toggle('was', k < at) }); db.forEach((b, k) => b.setAttribute('aria-pressed', k === at)) }
};
db.forEach((b, i) => b.addEventListener('click', () => scrollTo({ top: dev.getBoundingClientRect().top + scrollY + (dev.offsetHeight - H) * i / (DN - 1), behavior: 'smooth' })));
let H = innerHeight, tick = 0;
const prog = r => cl(-r.top / Math.max(1, r.height - H));
const frame = () => {
  tick = 0;
  top.classList.toggle('dk', !menu.classList.contains('on') && darks.some(d => { const r = d.getBoundingClientRect(); return r.top <= 34 && r.bottom > 34 && r.width > innerWidth * .97 }));
  if (!M) return;
  let r = hero.getBoundingClientRect(); if (r.bottom > 0) { const p = prog(r); hs.style.setProperty('--p', p.toFixed(4)); hero.classList.toggle('gone', p > .26) }
  r = say.getBoundingClientRect(); if (r.top < H && r.bottom > 0) { ss.style.setProperty('--g1', ease(cl(1 - r.top / H)).toFixed(4)); const k = cl((prog(r) - .08) / .7) * words.length; words.forEach((w, i) => w.classList.toggle('on', i < k)) }
  for (const P of pins) { r = P.el.getBoundingClientRect(); const near = r.top < H && r.bottom > 0; if (near !== P.near) { P.near = near; P.at = -1 } if (near) pinGo(P, prog(r) * (P.n - .5) - .25 * 0) }
  r = dev.getBoundingClientRect(); if (r.top < H && r.bottom > 0) morph(prog(r) * (DN - 1));
  r = wg.getBoundingClientRect(); if (r.top < H * 1.4 && r.bottom > 0) wg.style.setProperty('--k', ease(cl((H * 1.08 - r.top) / (H * .8))).toFixed(4));
};
const ask = () => { if (!tick) tick = requestAnimationFrame(frame) };
const fit = () => { H = innerHeight; sizes(); ask() };
addEventListener('scroll', ask, { passive: true }); addEventListener('resize', fit);

/* a feature's name goes to its place in the scroll */
pins.forEach(P => P.li.forEach((l, i) => $('button', l).addEventListener('click', () => { if (!M) return; const t = P.el.getBoundingClientRect().top + scrollY; scrollTo({ top: t + (P.el.offsetHeight - H) * cl(i / (P.n - .5) + .002), behavior: 'smooth' }) })));

/* menu */
const menu = $('#menu'), mb = $('#mb');
const setMenu = o => { menu.classList.toggle('on', o); menu.inert = !o; mb.setAttribute('aria-expanded', o); mb.setAttribute('aria-label', o ? mb.dataset.c : mb.dataset.o); root.style.overflow = o ? 'hidden' : ''; $('#main').inert = o; ask() };
mb.addEventListener('click', () => setMenu(!menu.classList.contains('on')));
menu.addEventListener('click', e => { if (e.target.closest('a')) setMenu(false) });
addEventListener('keydown', e => { if (e.key === 'Escape' && menu.classList.contains('on')) { setMenu(false); mb.focus() } });

if (M) { const io = new IntersectionObserver(es => es.forEach(e => { if (e.isIntersecting) { e.target.classList.add('in'); io.unobserve(e.target) } }), { rootMargin: '0px 0px -8% 0px' }); $$('.rise').forEach(e => io.observe(e)) }
else $$('video').forEach(v => v.controls = true);

/* paper colours */
const looks = $('.looks'), sw = $$('.sw button'), names = $$('.nm b'), li = $$('.li .ph');
const pick = i => { sw.forEach((b, k) => { b.setAttribute('aria-checked', k === i); b.tabIndex = k === i ? 0 : -1 }); names.forEach((b, k) => b.classList.toggle('on', k === i)); li.forEach((b, k) => b.classList.toggle('on', k === i)); looks.style.setProperty('--bg', sw[i].dataset.bg) };
sw.forEach((b, i) => { b.addEventListener('click', () => pick(i)); b.addEventListener('keydown', e => { const d = { ArrowLeft: ar ? 1 : -1, ArrowRight: ar ? -1 : 1, ArrowDown: 1, ArrowUp: -1 }[e.key]; if (d) { e.preventDefault(); const k = (i + d + sw.length) % sw.length; pick(k); sw[k].focus() } }) }); pick(0);

/* tasbih widget */
{ let n = 12; const b = $('#wT'), c = $('.p', b), t = $('b', b); b.addEventListener('click', () => { n = n % 33 + 1; t.textContent = num(n); c.setAttribute('stroke-dasharray', n + ' 33') }) }

/* copy the account number */
{ const b = $('#cp'), s = $('span', b), was = s.textContent; let t; b.addEventListener('click', async () => { const a = $('#acc'); try { await navigator.clipboard.writeText(a.textContent); s.textContent = b.dataset.ok; clearTimeout(t); t = setTimeout(() => s.textContent = was, 2200) } catch { getSelection().selectAllChildren(a) } }) }

/* the sky: one star for each root of the Quran, laid out as in the app */
{ const cv = $('#skyC'), c = cv.getContext('2d'), P = $('#rootP'), B = $('b', P), S = $('span', P);
let L, R = 1, w = 0, h = 0, dpr = 1, cx, cy, sc, rot = 0, seen = false, raf = 0, foc = 0, last = 0, user = 0, auto = 0, born = 0;
const times = n => ar ? (n === 1 ? 'مرة واحدة' : n === 2 ? 'مرتين' : num(n) + (n % 100 > 2 && n % 100 < 11 ? ' مرات' : ' مرة')) : n === 1 ? 'once' : n === 2 ? 'twice' : n.toLocaleString('en') + ' times';
const build = a => { let sd = 7; const rnd = () => (sd = sd * 16807 % 2147483647) / 2147483647, MX = Math.log(a[0][2] + 1);
  L = a.map(([t, r, n], i) => { const q = i * 2.39996 + (rnd() - .5) * .9, d = 4.2 * Math.sqrt(i + 3) * (.82 + rnd() * .36) + rnd() * 6; return { t, r, n, x: Math.cos(q) * d, y: Math.sin(q) * d * .92, z: .55 + 2.6 * Math.log(n + 1) / MX, p: rnd() * 6.28 } });
  R = Math.max(...L.map(s => Math.hypot(s.x, s.y))) };
const wide = () => w >= 900 && innerWidth / innerHeight > 1.1;
const size = () => { dpr = Math.min(2, devicePixelRatio || 1); w = cv.clientWidth; h = cv.clientHeight; cv.width = w * dpr; cv.height = h * dpr; cx = wide() ? (ar ? w * .3 : w * .7) : w / 2; cy = wide() ? h / 2 : h * .6; sc = (wide() ? Math.min(w * .28, h * .46) : Math.min(w * .54, h * .3)) / R; kick() };
const at = s => { const a = Math.cos(rot), b = Math.sin(rot); return [cx + (s.x * a - s.y * b) * sc, cy + (s.x * b + s.y * a) * sc] };
const show = i => { foc = i; const s = L[i]; B.textContent = s.t; S.textContent = cv.dataset.root.replace('{r}', s.r).replace('{n}', times(s.n)) };
const draw = t => { c.setTransform(dpr, 0, 0, dpr, 0, 0); c.clearRect(0, 0, w, h);
  const o = M ? Math.min(1, (t - born) / 1800) : 1, m = wide() ? 1.1 : .85; c.fillStyle = '#e4f1ea';
  for (let i = 0; i < L.length; i++) { const s = L[i], k = cl(o * 2.2 - i / L.length * 1.2); if (!k) continue; const [x, y] = at(s); c.globalAlpha = k * (.55 + .4 * Math.sin(t / 900 + s.p)); c.beginPath(); c.arc(x, y, s.z * m * k, 0, 7); c.fill() }
  c.globalAlpha = 1; const s = L[foc], [x, y] = at(s); c.fillStyle = '#ecc979'; c.beginPath(); c.arc(x, y, s.z * m + 1.5, 0, 7); c.fill(); c.strokeStyle = 'rgba(236,201,121,.8)'; c.lineWidth = 1.2; c.beginPath(); c.arc(x, y, 16 + (M ? Math.sin(t / 500) * 2 : 0), 0, 7); c.stroke() };
const run = t => { raf = 0; if (!L || !seen) return; if (!born) born = t; if (M) { rot -= Math.min(50, t - last) * .000018; if (t - user > 6000 && t - auto > 3200) { auto = t; show((foc + 1) % 24) } } last = t; draw(t); if (M) raf = requestAnimationFrame(run) };
const kick = () => { if (L && seen && !raf) raf = requestAnimationFrame(run) };
const near = e => { if (!L) return; const b = cv.getBoundingClientRect(), X = e.clientX - b.left, Y = e.clientY - b.top; let j = -1, m = e.pointerType === 'mouse' ? 26 : 44; m *= m; L.forEach((s, i) => { const [x, y] = at(s), d = ((x - X) ** 2 + (y - Y) ** 2) / (.6 + s.z * .4); if (d < m) { m = d; j = i } }); if (j >= 0) { user = performance.now(); if (j !== foc) { show(j); kick() } } };
cv.addEventListener('pointermove', e => { if (e.pointerType === 'mouse') near(e) }); cv.addEventListener('click', near);
new ResizeObserver(size).observe(cv); new IntersectionObserver(es => { seen = es[0].isIntersecting; kick() }).observe(cv);
new IntersectionObserver((es, o) => { if (es[0].isIntersecting) { o.disconnect(); fetch(cv.dataset.src).then(r => r.json()).then(a => { build(a); show(0); size() }).catch(() => {}) } }, { rootMargin: '900px' }).observe(cv) }
fit();
})();
