// Original icon artwork for ANORA icon options. viewBox 0 0 108 108 (Android adaptive icon dp).
// Safe zone: circle r=33 at 54,54. All key artwork stays inside r≈31.
const BG = {
  green: ['#145442', '#0b2e24', '#071f18'],
  navy: ['#1c2f5c', '#111e3d', '#0a1228'],
  teal: ['#16705f', '#0d4a3e', '#08332b'],
};
function defs(id, bg) {
  const [a, b, c] = BG[bg];
  return `<defs>
  <radialGradient id="bg${id}" cx="50%" cy="38%" r="75%">
    <stop offset="0" stop-color="${a}"/><stop offset=".6" stop-color="${b}"/><stop offset="1" stop-color="${c}"/>
  </radialGradient>
  <linearGradient id="gd${id}" gradientUnits="userSpaceOnUse" x1="0" y1="18" x2="0" y2="84">
    <stop offset="0" stop-color="#fbe7a6"/><stop offset=".45" stop-color="#e0b552"/><stop offset="1" stop-color="#b07f24"/>
  </linearGradient>
  <linearGradient id="gh${id}" x1="0" y1="0" x2="1" y2="1">
    <stop offset="0" stop-color="#fff3c9"/><stop offset=".5" stop-color="#e6bd5c"/><stop offset="1" stop-color="#a87520"/>
  </linearGradient>
  <radialGradient id="glow${id}" cx="50%" cy="50%" r="50%">
    <stop offset="0" stop-color="#ffe9a8" stop-opacity=".95"/>
    <stop offset=".35" stop-color="#f5c968" stop-opacity=".45"/>
    <stop offset="1" stop-color="#f5c968" stop-opacity="0"/>
  </radialGradient>
</defs>
<rect width="108" height="108" fill="url(#bg${id})"/>`;
}
function star8(cx, cy, r, inner) {
  // eight-point star from two squares (khatam)
  const pts = [];
  for (let i = 0; i < 16; i++) {
    const ang = (Math.PI / 8) * i - Math.PI / 2;
    const rr = i % 2 === 0 ? r : r * inner;
    pts.push((cx + rr * Math.cos(ang)).toFixed(2) + ',' + (cy + rr * Math.sin(ang)).toFixed(2));
  }
  return pts.join(' ');
}

// 1. Open mushaf, simple gold line
function iconBook(id, bg) {
  const g = `url(#gd${id})`;
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108">${defs(id, bg)}<g transform="translate(54 54) scale(1.1) translate(-54 -56)">
  <circle cx="54" cy="40" r="20" fill="url(#glow${id})" opacity=".55"/>
  <polygon points="${star8(54, 33, 5.2, 0.62)}" fill="${g}"/>
  <g fill="none" stroke="${g}" stroke-width="2.3" stroke-linejoin="round" stroke-linecap="round">
    <path d="M54 47 C47 42.5 38 41.5 27 43.5 V71 C38 69 47 70 54 75"/>
    <path d="M54 47 C61 42.5 70 41.5 81 43.5 V71 C70 69 61 70 54 75"/>
    <path d="M54 47 V75"/>
    <path d="M27 71 V74.5 C38 72.5 47 73.5 54 78.5 C61 73.5 70 72.5 81 74.5 V71" stroke-width="1.6"/>
  </g>
  <g stroke="${g}" stroke-width="1.3" stroke-linecap="round" opacity=".75">
    <path d="M32 51.5 C38 50.5 44 51 49.5 53"/><path d="M32 57 C38 56 44 56.5 49.5 58.5"/><path d="M32 62.5 C38 61.5 44 62 49.5 64"/>
    <path d="M76 51.5 C70 50.5 64 51 58.5 53"/><path d="M76 57 C70 56 64 56.5 58.5 58.5"/><path d="M76 62.5 C70 61.5 64 62 58.5 64"/>
  </g></g></svg>`;
}

// 2. Mishkat: hanging mosque lamp with light (original drawing)
function iconLamp(id, bg) {
  const g = `url(#gd${id})`;
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108">${defs(id, bg)}<g transform="translate(54 55) scale(.98) translate(-54 -53)">
  <circle cx="54" cy="58" r="30" fill="url(#glow${id})" opacity=".75"/>
  <g stroke="${g}" stroke-width="1.1" fill="none" opacity=".9">
    <path d="M54 22 L41.5 33"/><path d="M54 22 L66.5 33"/><path d="M54 22 V33"/>
  </g>
  <circle cx="54" cy="21" r="2" fill="none" stroke="${g}" stroke-width="1.4"/>
  <path d="M39 33 H69 C66.5 36 62 38.5 60.5 43 C70 46.5 72.5 59 65 66.5 C62.5 69 59 70.5 54 70.5 C49 70.5 45.5 69 43 66.5 C35.5 59 38 46.5 47.5 43 C46 38.5 41.5 36 39 33 Z"
        fill="url(#gh${id})" fill-opacity=".15" stroke="${g}" stroke-width="2.2" stroke-linejoin="round"/>
  <path d="M44.5 49 H63.5" stroke="${g}" stroke-width="1.2" opacity=".8"/>
  <path d="M49 70 H59 L60.5 75.5 H47.5 Z" fill="${g}"/>
  <path d="M54 75.5 V80" stroke="${g}" stroke-width="1.4" stroke-linecap="round"/>
  <circle cx="54" cy="58" r="9" fill="url(#glow${id})"/>
  <polygon points="${star8(54, 58, 6.2, 0.6)}" fill="#fff3c9"/>
  </g></svg>`;
}

// 4. «مشكاة النور» (chosen 2026-12-31): a mishkat is a niche in a wall. Niche > glass > shining star (Verse of Light).
// Drawn in tools/icon/ with logo-design-skill: built in a 256 box, scaled by .28 into the 66 dp safe circle.
function nicheArt(id, mono) {
  const k = 0.28, oy = -0.6, X = (v) => +(54 + (v - 128) * k).toFixed(3), Y = (v) => +(54 + (v - 128) * k + oy).toFixed(3);
  const R = +(98.1 * k).toFixed(3), gx = X(128), gy = Y(150), gr = +(42 * k).toFixed(3);
  const niche = `M${X(64)} ${Y(226)} V${Y(122)} A${R} ${R} 0 0 1 ${X(128)} ${Y(30)} A${R} ${R} 0 0 1 ${X(192)} ${Y(122)} V${Y(226)} Z`
    + ` M${gx - gr} ${gy} A${gr} ${gr} 0 1 0 ${gx + gr} ${gy} A${gr} ${gr} 0 1 0 ${gx - gr} ${gy} Z`;
  const star = star8(gx, gy, +(26 * k).toFixed(3), 0.541196);
  if (mono) return `<path d="${niche}" fill="#fff"/><polygon points="${star}" fill="#fff"/>`;
  return `<ellipse cx="54" cy="${gy - 4}" rx="31" ry="34" fill="url(#glow${id})" opacity=".42"/>
  <path d="${niche}" fill="url(#gd${id})"/>
  <circle cx="${gx}" cy="${gy}" r="${gr + 0.2}" fill="url(#gl${id})"/>
  <polygon points="${star}" fill="#a8741f"/>`;
}
function iconNiche(id, bg, mono) {
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108">${defs(id, bg)}<defs>
  <radialGradient id="gl${id}" cx="50%" cy="45%" r="55%"><stop offset="0" stop-color="#fffbe9"/><stop offset=".7" stop-color="#fff0c2"/><stop offset="1" stop-color="#f3d58a"/></radialGradient></defs>
  ${nicheArt(id, mono)}</svg>`;
}

// 5. «المشكاة الحالية مُحسّنة» (chosen 2026-12-31, replaces «مشكاة النور»): the hanging lamp of 2a redrawn
// with logo-design-skill: one hanger instead of three thin chains, glass outline 3.5 instead of 2.2,
// larger true khatam star (inner .5412). small=true drops the hanger and enlarges the star for 16-32 px.
function lampArt(id, mono, small) {
  const g = mono ? '#fff' : `url(#gd${id})`;
  const body = 'M39 33 H69 C66.5 36 62 38.5 60.5 43 C70 46.5 72.5 59 65 66.5 C62.5 69 59 70.5 54 70.5 C49 70.5 45.5 69 43 66.5 C35.5 59 38 46.5 47.5 43 C46 38.5 41.5 36 39 33 Z';
  const sy = 57.5, sr = small ? 9.2 : 7.3;
  const t = small ? 'translate(54 54) scale(1.08) translate(-54 -54.5)' : 'translate(54 54) scale(.98) translate(-54 -50.5)';
  return `<g transform="${t}">
  ${mono ? '' : `<circle cx="54" cy="${sy}" r="30" fill="url(#glow${id})" opacity=".55"/>`}
  ${small ? '' : `<path d="M54 25 V33" stroke="${g}" stroke-width="2.2"/><circle cx="54" cy="22.6" r="2.1" fill="none" stroke="${g}" stroke-width="1.7"/>`}
  <path d="${body}" fill="${mono ? 'none' : `url(#gh${id})`}" fill-opacity=".15" stroke="${g}" stroke-width="${small ? 4.2 : 3.5}" stroke-linejoin="round"/>
  <path d="M49 70 H59 L60.554 75.8 H47.446 Z" fill="${g}"/>
  ${mono ? '' : `<circle cx="54" cy="${sy}" r="${sr + 3}" fill="url(#glow${id})"/>`}
  <polygon points="${star8(54, sy, sr, 0.541196)}" fill="${mono ? '#fff' : '#fff3c9'}"/>
  </g>`;
}
function iconLampBold(id, bg, mono, small) {
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108">${defs(id, bg)}${lampArt(id, mono, small)}</svg>`;
}

// 3. Letter in round ornament
function iconLetter(id, bg, letter, dy = 0, size = 34) {
  const g = `url(#gd${id})`;
  const beads = [];
  for (let i = 0; i < 16; i++) {
    const a = (Math.PI / 8) * i + Math.PI / 16;
    beads.push(`<circle cx="${(54 + 28.6 * Math.cos(a)).toFixed(2)}" cy="${(54 + 28.6 * Math.sin(a)).toFixed(2)}" r=".9"/>`);
  }
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108">${defs(id, bg)}
  <circle cx="54" cy="54" r="24" fill="url(#glow${id})" opacity=".35"/>
  <polygon points="${star8(54, 54, 31.5, 0.83)}" fill="none" stroke="${g}" stroke-width="1.6" stroke-linejoin="round"/>
  <circle cx="54" cy="54" r="24.5" fill="none" stroke="${g}" stroke-width="1.8"/>
  <circle cx="54" cy="54" r="21.8" fill="none" stroke="${g}" stroke-width=".7" opacity=".7"/>
  <g fill="${g}">${beads.join('')}</g>
  <text x="54" y="${62 + dy}" text-anchor="middle" font-family="Amiri" font-weight="700" font-size="${size}" fill="${g}" direction="rtl">${letter}</text>
  </svg>`;
}

const ICONS = [
  { key: 'current', title: 'الحالية', sub: 'النجمة الحالية', img: 'current.png' },
  { key: 'book-green', title: '١أ مصحف مفتوح', sub: 'أخضر غامق', svg: (i) => iconBook(i, 'green') },
  { key: 'book-navy', title: '١ب مصحف مفتوح', sub: 'كحلي', svg: (i) => iconBook(i, 'navy') },
  { key: 'lamp-bold', title: 'المشكاة مُحسّنة', sub: 'أخضر غامق', svg: (i) => iconLampBold(i, 'green') },
  { key: 'niche-green', title: 'مشكاة النور', sub: 'أخضر غامق', svg: (i) => iconNiche(i, 'green') },
  { key: 'lamp-green', title: '٢أ مشكاة', sub: 'أخضر غامق', svg: (i) => iconLamp(i, 'green') },
  { key: 'lamp-navy', title: '٢ب مشكاة', sub: 'كحلي', svg: (i) => iconLamp(i, 'navy') },
  { key: 'letter-anora', title: '٣أ حرف «أ»', sub: 'لاسم أنورا', svg: (i) => iconLetter(i, 'teal', 'أ', 4, 34) },
  { key: 'letter-rattil', title: '٣ب حرف «ر»', sub: 'لاسم رتّل', svg: (i) => iconLetter(i, 'green', 'ر', -6, 48) },
  { key: 'letter-mishkat', title: '٣ج حرف «م»', sub: 'لاسم مشكاة', svg: (i) => iconLetter(i, 'navy', 'م', -6, 40) },
];
