// CI (r8-check): checks the rolled page turn inside the real Android web view. It turns the roll on, checks that a page
// picture drawn from a data: SVG keeps the canvas clean and that WebGL accepts it, drags a page with real touch events,
// and reports whether the leaf on screen was the GPU roll, the canvas roll or the glide. Frames are printed as base64
// JPEG between markers so they can be read from the job log. Usage: node turn-probe.mjs <devtools port>
import { execFileSync } from 'node:child_process';
const port = process.argv[2] || '9222';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const conn = async () => {
  const targets = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
  const page = targets.find(t => t.type === 'page' && t.webSocketDebuggerUrl);
  if (!page) throw new Error('no web view page');
  const ws = new WebSocket(page.webSocketDebuggerUrl);
  await new Promise((ok, bad) => { ws.onopen = ok; ws.onerror = bad; });
  let seq = 0; const waiting = new Map();
  ws.onmessage = e => { const m = JSON.parse(e.data); if (waiting.has(m.id)) { waiting.get(m.id)(m); waiting.delete(m.id); } };
  const send = (method, params = {}) => new Promise(ok => { const id = ++seq; waiting.set(id, ok); ws.send(JSON.stringify({ id, method, params })); });
  const ev = async (expression, awaitPromise = false) => { const r = await send('Runtime.evaluate', { expression, awaitPromise, returnByValue: true }); return r.result && r.result.result && r.result.result.value; };
  return { ws, send, ev };
};
let c = await conn();
/* the emulator runs with system animations off, which the web view reports as reduced motion: the app then turns pages without moving them */
const noReduce = () => c.send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'no-preference' }] });
await c.ev(`localStorage.setItem('mushaf.turn','curl');['turn2','turn3','turn4','turn5'].forEach(k=>localStorage.setItem('mushaf.'+k,'1'));localStorage.setItem('mushaf.last','50');['setup','intro'].forEach(k=>localStorage.setItem('mushaf.'+k,'1'));localStorage.setItem('mushaf.hintN','9');localStorage.setItem('mushaf.start','q');localStorage.setItem('mushaf.sxSeen','1');location.reload();1`);
c.ws.close(); await sleep(12000); c = await conn();
/* kept on this same connection through a reload: closing it would drop the override before the page reads it */
await noReduce(); await c.send('Page.reload', {}); await sleep(12000);
console.log('turn-probe reduced motion:', await c.ev(`matchMedia('(prefers-reduced-motion: reduce)').matches`));
/* the first-run setup and the continue card would cover the page */
await c.ev(`(document.querySelector('#cont:not([hidden]) #cGo')||{click(){}}).click();1`); await sleep(1200);
const prim = await c.ev(`(async()=>{const o={};const svg='<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40"><foreignObject width="40" height="40"><div xmlns="http://www.w3.org/1999/xhtml" style="color:red">x</div></foreignObject></svg>';
  const img=new Image();img.src='data:image/svg+xml;charset=utf-8,'+encodeURIComponent(svg);await img.decode();const cv=document.createElement('canvas');cv.width=cv.height=40;cv.getContext('2d').drawImage(img,0,0);
  try{cv.getContext('2d').getImageData(0,0,1,1);o.clean=true}catch(e){o.clean=false}
  const g=document.createElement('canvas').getContext('webgl');o.webgl=!!g;if(g){try{const t=g.createTexture();g.bindTexture(g.TEXTURE_2D,t);g.texImage2D(g.TEXTURE_2D,0,g.RGBA,g.RGBA,g.UNSIGNED_BYTE,cv);o.tex=g.getError()===0}catch(e){o.tex='throws: '+e.message}}
  /* a page picture carries the app's style and fonts, about 1.3 MB: does a data: URL that large still draw here? */
  {const pad='/*'+'x'.repeat(1400000)+'*/';const big='<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40"><foreignObject width="40" height="40"><div xmlns="http://www.w3.org/1999/xhtml"><style>'+pad+'</style><b style="display:block;width:40px;height:40px;background:red"></b></div></foreignObject></svg>';
   const t0=performance.now();const im=new Image();im.src='data:image/svg+xml;charset=utf-8,'+encodeURIComponent(big);
   try{await im.decode();const k=document.createElement('canvas');k.width=k.height=40;const x=k.getContext('2d');x.drawImage(im,0,0);o.big=Array.from(x.getImageData(20,20,1,1).data).join(',');}catch(e){o.big='fails: '+e}
   o.bigMs=Math.round(performance.now()-t0)}
  o.fontsOk=await fetch('fonts/mushaf0.woff2').then(r=>r.ok+' '+r.status).catch(e=>'fails: '+e);
  o.vw=innerWidth;o.vh=innerHeight;o.dpr=devicePixelRatio;o.ua=navigator.userAgent.match(/Chrome\\/[\\d.]+/)?.[0];return o})()`, true);
console.log('turn-probe primitives:', JSON.stringify(prim));
const vw = prim.vw, vh = prim.vh, y = Math.round(vh * .55);
const kind = `(()=>{const cv=document.querySelector('#book canvas');if(cv){let gl=null;try{gl=cv.getContext('webgl')}catch(e){}return gl?'gpu-roll':'canvas-roll'}return document.querySelector('#book .sld')?'GLIDE':'none'})()`;
const touch = (type, x) => c.send('Input.dispatchTouchEvent', { type, touchPoints: type === 'touchEnd' ? [] : [{ x, y }] });
const frames = [];
let fails = 0;
for (const run of [1, 2, 3]) {
  if (run === 3) await sleep(12000); /* a rested reader: the page pictures have had time to be drawn */
  const before = await c.ev(`localStorage.getItem('mushaf.last')`);
  const x0 = 24, x1 = vw - 30, n = 30, kinds = [], dts = [];
  await c.ev(`window.__pf=[];(function f(t){(window.__pl&&window.__pf.push(t-window.__pl));window.__pl=t;window.__pr=requestAnimationFrame(f)})(performance.now());1`);
  await touch('touchStart', x0);
  for (let i = 1; i <= n; i++) {
    await touch('touchMove', x0 + (x1 - x0) * i / n); await sleep(16);
    if (i === 5 || i === 10 || i === 20 || i === 29) {
      kinds.push(await c.ev(kind));
      if (i === 10 || i === 20) { const s = await c.send('Page.captureScreenshot', { format: 'jpeg', quality: 35 }); if (s.result) frames.push(`run${run}-step${i}`, s.result.data); }
      /* the devtools screenshot may leave out a GPU canvas: the phone's own screen capture shows what the reader sees */
      if (run === 3 && (i === 12 || i === 20)) { try { frames.push(`run3-screen${i}`, execFileSync('adb', ['exec-out', 'screencap', '-p'], { maxBuffer: 64 << 20 }).toString('base64')); } catch (e) { console.log('turn-probe screencap failed', String(e).slice(0, 120)); } }
    }
  }
  await touch('touchEnd'); await sleep(1500);
  const fr = await c.ev(`cancelAnimationFrame(window.__pr);(()=>{const f=window.__pf.slice(2).sort((a,b)=>b-a);return {n:f.length,worst:Math.round(f[0]||0),p90:Math.round(f[Math.floor(f.length*.1)]||0)}})()`);
  const after = await c.ev(`localStorage.getItem('mushaf.last')`);
  console.log(`turn-probe drag ${run}: page ${before} -> ${after}; on screen mid-drag: ${kinds.join(', ')}; frames ${JSON.stringify(fr)}`);
  if (kinds.some(k => k !== 'gpu-roll')) fails++;
  await sleep(2500);
}
for (let i = 0; i < frames.length; i += 2) { console.log(`::group::frame ${frames[i]}`); console.log(`TURNFRAME ${frames[i]} ${frames[i + 1]}`); console.log('::endgroup::'); }
c.ws.close();
console.log(fails ? `::warning::the page turn was not the GPU roll in ${fails} drag(s)` : 'turn-probe: every drag rolled on the GPU');
