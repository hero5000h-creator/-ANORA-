/* The app's style for English (left to right): tools/build.py pipes the main style in and writes what comes out to
   www/en.css, which the English mode loads in place of the main style. Every rule is mirrored with rtlcss (right and
   left swapped in positions, margins, paddings, borders, corners, alignment, transforms and gradients), so the whole
   interface reads from the left as Arabic reads from the right. Never mirrored: the mushaf and every Quran or Arabic
   text box (they stay right to left in English too) and the rules written for English already. */
const postcss = require("postcss"), rtlcss = require("rtlcss");
const KEEP = /#book\b|#bookwrap|\.pg\b|\.leaf|#flip|#curl|\.curl|#turn|\.turn|\.fltx|\.fb\b|\.trAr|#shText|\.qtx|#rcTx|\.az-txt|html\.en|\.trEn|\.trN|\.trF|\.az-en|\.shTr|\.trSrc|lang="en"|lang="ar"|#range\b|\.edge\b|#stage\b|\.gut\b|\.ln\b|\.lb\b|\.rub\b|\.sh\b|\.sh-n|\.box\b|\.shd\b|#backwrap|#rehal|#measure|\.hlb\b|\.wbw\b|\.wb-m b|\.wb-r b|\.wb-s q|#rcBig|#rcLens|\.tjv|\.cay\b|\.scrub\b|\.trk\b|#trk|#bubble|\.v-i[a-z]|(^|[\s>+~])q([.:\[\s>]|$)/;
/* animations of Arabic letters (the tajweed pictures, the ink that reveals an ayah), of the mushaf's page, and the
   English reading view's way in (its side comes from the script, already for the reading direction) */
const KEEPK = /^(tjM1|tjM2|tjL1|tjL2|inkIn|pageFlap|trInA|trInB)$/;
let css = "";
process.stdin.setEncoding("utf8");
process.stdin.on("data", d => css += d);
process.stdin.on("end", () => {
  const root = postcss.parse(css);
  root.walkRules(r => {
    if (r.parent && r.parent.type === "atrule" && /keyframes/.test(r.parent.name)) return;
    const sel = r.selectors, k = sel.filter(s => KEEP.test(s));
    if (!k.length) return;
    if (k.length === sel.length) { r.before(postcss.comment({ text: "rtl:ignore" })); return }
    /* a rule for both kinds: its kept selectors become a rule of their own, written as it is */
    const c = r.clone({ selectors: k });
    r.selectors = sel.filter(s => !KEEP.test(s)); r.after(c); // the walk reaches the copy next and keeps it
  });
  /* a value the app measures on the screen (a camera cutout, a pointer, a bar's tail) is a real left or right: kept */
  root.walkRules(r => { if (r.nodes.some(d => d.type === "decl" && /var\(--(cut|cam|tx|ox)/.test(d.value)) && !(r.prev() && r.prev().type === "comment")) r.before(postcss.comment({ text: "rtl:ignore" })) });
  /* a layer the script places with screen coordinates (left:0;top:0 then a translate, or a corner origin) follows those
     coordinates, not the reading direction: the mode-opening sheet, the reading pills, the sky's words. Kept */
  root.walkRules(r => {
    if (r.parent && r.parent.type === "atrule" && /keyframes/.test(r.parent.name)) return;
    const d = {}; r.each(n => { if (n.type === "decl") d[n.prop] = n.value.trim() });
    const placed = (d.left === "0" && d.top === "0" && !("right" in d) && !("bottom" in d)) || d["transform-origin"] === "0 0";
    if (placed && !(r.prev() && r.prev().type === "comment")) r.before(postcss.comment({ text: "rtl:ignore" }));
  });
  root.walkAtRules(/keyframes/, a => { if (KEEPK.test(a.params)) { a.before(postcss.comment({ text: "rtl:begin:ignore" })); a.after(postcss.comment({ text: "rtl:end:ignore" })) } });
  const out = postcss.parse(rtlcss.process(root.toString(), { autoRename: false }));
  out.walkComments(c => c.remove());
  process.stdout.write(out.toString());
});
