/* ANORA site: the day in the first screen, notes tied to their screens by a thread, and the small tools of each chapter */
{
const $=(q,e=document)=>e.querySelector(q),$$=(q,e=document)=>[...e.querySelectorAll(q)],root=document.documentElement,ar=root.lang=="ar",L=ar?0:1,M=!matchMedia("(prefers-reduced-motion:reduce)").matches,calm=!M;
const slim=matchMedia("(max-width:860px),(max-aspect-ratio:11/10)"),num=n=>ar?String(n).replace(/\d/g,d=>"٠١٢٣٤٥٦٧٨٩"[d]):String(n),cl=(v,a=0,b=1)=>Math.min(b,Math.max(a,v)),smooth=M?"smooth":"auto";
const play=(v,on)=>{if(v)on&&M?v.play().catch(()=>{}):v.pause()};if(calm)$$("video").forEach(v=>v.controls=true);

/* the day: move the sun, and the sky, the device and its screen follow */
const day=$("#day"),sun=$("#sun"),mb=$$("#marks button"),base=$("#arc .base"),run=$("#arc .run"),now=$(".now"),sky=$$(".sky i"),dvs=$$("#stage .dv"),TT=[.07,.235,.41,.59,.765,.93];
let cur=0,pos=TT[0],W=0,Hh=0,cx,cy,rx,ry,raf=0,auto=M;
const pt=t=>{const a=Math.PI*(L?1-t:t);return [cx+rx*Math.cos(a),cy-ry*Math.sin(a)]};
const place=t=>{pos=t;const [x,y]=pt(t);sun.style.transform=`translate(${x}px,${y}px)`;run.style.strokeDashoffset=1-t};
function lay(){W=day.clientWidth;Hh=day.clientHeight;const n=slim.matches;cx=W/2;rx=n?W*.42:W*.47;
 if(n){const h=$("h1").getBoundingClientRect().bottom-day.getBoundingClientRect().top;ry=Math.min(Hh*.2,W*.36);cy=h+58+ry}else{ry=Hh*.62;cy=Hh*.76}
 let d="";for(let i=0;i<=80;i++){const [x,y]=pt(i/80);d+=(i?"L":"M")+x.toFixed(1)+" "+y.toFixed(1)}
 for(const p of [base,run]){p.setAttribute("d",d);p.setAttribute("pathLength",1)}run.style.strokeDasharray=1;
 mb.forEach((b,i)=>{const [x,y]=pt(TT[i]),dx=(x-cx)/rx,dy=(y-cy)/ry,q=n?26:34,e=i==0||i==5;b.style.left=x+"px";b.style.top=y+"px";b.style.setProperty("--lx",n?dx*(e?-12:32):dx*(q+(e?12:30))*(e?-1.25:1));b.style.setProperty("--ly",n&&e?28:dy*q-4)});place(pos)}
function ease(to){cancelAnimationFrame(raf);const a=pos,s=performance.now(),D=calm?1:1100,f=n=>{const k=Math.min(1,(n-s)/D),e=k<.5?4*k*k*k:1-Math.pow(-2*k+2,3)/2;place(a+(to-a)*e);if(k<1)raf=requestAnimationFrame(f)};raf=requestAnimationFrame(f)}
function hour(i){cur=i;day.dataset.h=i;sky.forEach((e,j)=>e.style.opacity=j==i?1:0);dvs.forEach((e,j)=>{e.classList.toggle("on",j==i);play($("video",e),j==i&&vis)});mb.forEach((b,j)=>{b.classList.toggle("on",j==i);b.setAttribute("aria-pressed",j==i)});
 const m=mb[i],nm=m.textContent;sun.setAttribute("aria-valuenow",i+1);sun.setAttribute("aria-valuetext",nm);now.classList.add("off");setTimeout(()=>{const m=mb[cur];$("b",now).textContent=m.textContent;$("p",now).textContent=m.dataset.p;const a=$("a",now);a.textContent=m.dataset.n;a.hash=m.dataset.to;now.classList.remove("off")},M?300:0);bar()}
const go=i=>{hour(i);ease(TT[i])},stop=()=>auto=false,near=t=>TT.reduce((b,x,i)=>Math.abs(x-t)<Math.abs(TT[b]-t)?i:b,0);
mb.forEach((b,i)=>b.onclick=()=>{stop();go(i)});
sun.onpointerdown=e=>{stop();cancelAnimationFrame(raf);sun.setPointerCapture(e.pointerId);const r=day.getBoundingClientRect();
 sun.onpointermove=e=>{let a=Math.atan2((cy-(e.clientY-r.top))/ry,(e.clientX-r.left-cx)/rx)/Math.PI;if(a<-.5)a=1;const t=cl(L?1-a:a,TT[0],TT[5]);place(t);const n=near(t);if(n!=cur)hour(n)};
 sun.onpointerup=sun.onpointercancel=()=>{sun.onpointermove=null;ease(TT[cur])}};
const step=e=>{const f=ar?"ArrowLeft":"ArrowRight",b=ar?"ArrowRight":"ArrowLeft",d=e.key==f||e.key=="ArrowUp"?1:e.key==b||e.key=="ArrowDown"?-1:0;if(d)e.preventDefault();return d};
sun.onkeydown=e=>{const d=step(e);if(d){stop();go(cl(cur+d,0,5))}};
// the town on the horizon, drawn once
const dome=(x,y,w)=>`M${x-w/2} ${y}v${-w*.22}q${-w*.06} ${-w*.42} ${w*.5} ${-w*.78}q${w*.56} ${w*.36} ${w*.5} ${w*.78}v${w*.22}z`,
 tower=(x,y,w,h)=>`M${x-w/2} ${y}V${y-h}h${-w*.3}v${-w*.35}h${w*.3}v${-w*1.5}q0 ${-w*.5} ${w/2} ${-w*1.1}q${w/2} ${w*.6} ${w/2} ${w*1.1}v${w*1.5}h${w*.3}v${w*.35}h${-w*.3}V${y}z`,
 box=(x,y,w,h)=>`M${x} ${y}v${-h}h${w}v${h}z`;
function palm(x,y,h){let d=`M${x-3} ${y}q3 ${-h*.5} 1 ${-h}h4q2 ${h*.5} 3 ${h}z`;for(const a of [-160,-135,-105,-75,-45,-20]){const r=a*Math.PI/180,l=h*.42,ex=x+Math.cos(r)*l,ey=y-h+Math.sin(r)*l*.55+l*.42;d+=`M${x} ${y-h}Q${x+Math.cos(r)*l*.6} ${y-h+Math.sin(r)*l*.95} ${ex} ${ey}Q${x+Math.cos(r)*l*.5} ${y-h+Math.sin(r)*l*.6} ${x} ${y-h+5}z`}return d}
function town(el,seed,near){let s=seed;const R=()=>(s=(s*16807)%2147483647)/2147483647,VW=1600,VH=320;let d="",w="";const g=VH;
 for(let x=-20;x<VW;){const bw=46+R()*76,bh=(near?20:34)+R()*(near?42:58);d+=box(x,g+4,bw,bh);if(R()>.72)d+=dome(x+bw/2,g+4-bh,bw*.62);
  const n=Math.floor(R()*4);for(let k=0;k<n;k++){const wx=x+10+R()*(bw-24),wy=g-bh+14+R()*(bh-26);w+=`<path class="w" style="--d:${(R()*1.2).toFixed(2)}s" d="M${wx} ${wy+11}v-7q0-4 3.5-5q3.5 1 3.5 5v7z"/>`}x+=bw+(R()>.7?26:0)}
 for(const [x,h] of near?[[150,150],[1385,170]]:[[395,190],[560,190],[1130,170],[1290,150]])d+=tower(x,g,near?15:13,h);
 if(!near){d+=dome(478,g-34,132)+box(412,g+4,132,44)+dome(1210,g-30,92)+box(1160,g+4,100,40)}
 for(const [x,h] of near?[[60,110],[262,92],[300,122],[1240,98],[1500,120],[1545,90]]:[[760,80],[800,96],[980,76]])d+=palm(x,g,h);
 el.setAttribute("viewBox",`0 0 ${VW} ${VH}`);el.innerHTML=`<path fill="currentColor" d="${d}"/>${w}`}
$$(".town").forEach(e=>{e.setAttribute("preserveAspectRatio","xMidYMax slice");town(e,+e.dataset.seed,!e.classList.contains("far"))});
function stars(){const c=$("#stars"),r=Math.min(2,devicePixelRatio),x=c.getContext("2d");c.width=W*r;c.height=Hh*r;x.scale(r,r);let s=9;const R=()=>(s=(s*16807)%2147483647)/2147483647;for(let i=0;i<W*Hh/3600;i++){const y=R()*Hh*.72;x.fillStyle=`rgba(255,${238-R()*40|0},${200+R()*50|0},${(.25+R()*.7)*(1-y/Hh)})`;x.beginPath();x.arc(R()*W,y,.5+R()*R()*1.7,0,7);x.fill()}}
let vis=true;new IntersectionObserver(e=>{const v=e[0].isIntersecting;if(v!=vis){vis=v;play($("video",dvs[cur]),v)}},{threshold:.4}).observe(day);
let laps=6;const tick=setInterval(()=>{if(!auto||!laps)return clearInterval(tick);if(vis&&!document.hidden){laps--;go((cur+1)%6)}},4400); /* once round, then it rests */

/* header: colour of the chapter under it, and the hour of the chapter on its small arc */
const top_=$("#top"),secs=$$("main>section"),chT={prayer:0,widgets:0,mushaf:1,devices:1,listen:2,hifz:3,recite:4,words:5,looks:5};let bk;
function bar(){const s=menu.classList.contains("on")?menu:secs.find(s=>s.getBoundingClientRect().bottom>63)||secs.at(-1),h=s==day?cur:s==menu?null:chT[s.id]??5,low=s==day&&scrollY>8,k=s.id+h+low;if(k==bk)return;bk=k;const c=getComputedStyle(s);
 top_.classList.toggle("on",low||s!=day&&s!=menu);top_.style.setProperty("--hb",c.getPropertyValue(low?"--near":"--bg"));top_.style.setProperty("--hc",low?"#fff6e6":s==day?["#fff6e6","#143a3a","#0f3a35","#3b2a10","#fff1de","#fbf1da"][cur]:s==menu?"#fbf1da":c.getPropertyValue("--ink"));
 if(h!=null){const a=Math.PI*(L?1-TT[h]:TT[h]);$("#mb circle").style.transform=`translate(${38+34*Math.cos(a)}px,${27-23*Math.sin(a)}px)`}}
const menu=$("#menu"),mbt=$("#mb"),ml=$("span",mbt);
const setMenu=o=>{menu.classList.toggle("on",o);menu.inert=!o;$("#main").inert=o;mbt.setAttribute("aria-expanded",o);ml.textContent=o?ml.dataset.c:ml.dataset.o;root.style.overflow=o?"hidden":"";bar()};
mbt.onclick=()=>setMenu(!menu.classList.contains("on"));menu.onclick=e=>{if(e.target.closest("a"))setMenu(false)};addEventListener("keydown",e=>{if(e.key=="Escape"&&menu.classList.contains("on")){setMenu(false);mbt.focus()}});

/* notes: the chosen one shows its screen, and a gold thread runs to the spot it speaks of */
const fol=$$(".folio").map(el=>({el,leaf:$(".leaf",el),li:$$("li",el),dv:$$(".leaf .dv",el),svg:$(".th",el),i:0,auto:M,on:false}));
function thread(F,anim){const li=F.li[F.i],d=F.dv[F.i],S=slim.matches,host=S?F.leaf:F.el;if(F.svg.parentNode!=host)host.append(F.svg);const b=host.getBoundingClientRect(),w=d.offsetWidth,h=d.offsetHeight,B=F.leaf.getBoundingClientRect(),mt=S?-8:0;if(!w)return;
 const sl=B.left+(B.width-w)/2-b.left,st=B.top+(F.leaf.clientHeight-h)/2+mt-b.top,ex=sl+w*li.dataset.x/100,ey=st+h*li.dataset.y/100,r=S?8:9;let p;
 if(S){const y=b.height-6,x=cl(ex+(ar?26:-26),20,b.width-20),px=getComputedStyle(li).paddingLeft,q=li.getBoundingClientRect(),tx=(ar?q.right-22:q.left+22)-b.left;p=`M${ex} ${ey+r}V${y-34}Q${ex} ${y-16} ${ex+Math.sign(tx-ex)*18} ${y-16}H${tx-Math.sign(tx-ex)*18}Q${tx} ${y-16} ${tx} ${y}`;if(Math.abs(tx-ex)<40)p=`M${ex} ${ey+r}V${y}`}
 else{const g=document.createRange();g.selectNodeContents($("button",li));const t=g.getBoundingClientRect(),tx=t.left-b.left,ty=t.top-b.top;
  if(F.el.classList.contains("row")){const x=tx+t.width/2,y=ty-14,m=st+h+(d.classList.contains("la")?34:22);p=`M${x} ${y}V${m+12}Q${x} ${m} ${x+Math.sign(ex-x)*12} ${m}H${ex-Math.sign(ex-x)*12}Q${ex} ${m} ${ex} ${m-12}V${ey+r}`;if(Math.abs(ex-x)<26)p=`M${x} ${y}C${x} ${m} ${ex} ${m} ${ex} ${ey+r}`}
  else{const left=tx<sl,sx=left?tx+t.width+14:tx-14,sy=ty+t.height/2,k=left?1:-1,ed=left?Math.max(sx+20,sl-14):Math.min(sx-20,sl+w+14);p=`M${sx} ${sy}H${(sx+ed)/2}C${ed} ${sy} ${ed-k*10} ${ey} ${ex-k*r} ${ey}`}}
 F.svg.innerHTML=`<path pathLength="1" d="${p}"/><circle cx="${ex}" cy="${ey}" r="${r}"/>`;
 if(anim&&M){const [a,c]=F.svg.children,E="cubic-bezier(.5,0,.2,1)";if(S)c.animate([{opacity:0,transform:"scale(.7)"},{opacity:1,transform:"none"}],{duration:300,easing:E});else c.animate([{opacity:0,transform:"scale(.7)"},{opacity:0,transform:"scale(.7)",offset:.7},{opacity:1,transform:"none"}],{duration:1000,easing:"ease-out"});a.animate([{strokeDasharray:"1 1",strokeDashoffset:1},{strokeDasharray:"1 1",strokeDashoffset:0}],{duration:S?550:760,easing:E})}}
function note(F,i,anim=true){F.i=i;F.li.forEach((e,j)=>{e.classList.toggle("on",j==i);$("button",e).setAttribute("aria-pressed",j==i)});F.dv.forEach((e,j)=>{e.classList.toggle("on",j==i);play($("video",e),j==i&&F.on);const m=$("img",e);if(m&&Math.abs(j-i)<3)m.loading="eager"});F.svg.innerHTML="";clearTimeout(F.t);F.t=setTimeout(()=>thread(F,anim),anim&&M?slim.matches?180:380:0)}
fol.forEach(F=>{F.li.forEach((l,i)=>l.addEventListener("click",()=>{F.auto=false;if(slim.matches){const y=l.getBoundingClientRect().top-F.leaf.getBoundingClientRect().bottom;scrollBy({top:y-4,behavior:smooth})}else note(F,i)}));
 new IntersectionObserver(e=>{const v=e[0].isIntersecting;if(v==F.on)return;F.on=v;v?note(F,F.i):play($("video",F.dv[F.i]),false)},{threshold:.3}).observe(F.leaf);
 F.leaf.addEventListener("pointerenter",()=>F.hold=1);F.el.addEventListener("pointerleave",()=>F.hold=0);F.el.addEventListener("focusin",()=>F.auto=false)});
setInterval(()=>{if(slim.matches||document.hidden||!M)return;for(const F of fol)if(F.on&&F.auto&&!F.hold){const i=(F.i+1)%F.li.length;if(!i)F.auto=false;note(F,i)}},4600);
function follow(){if(!slim.matches)return;for(const F of fol){const b=F.leaf.getBoundingClientRect();if(b.top>innerHeight||b.bottom<0)continue;const y=b.bottom+Math.min(110,innerHeight*.12);let i=0;F.li.forEach((l,j)=>{if(l.getBoundingClientRect().top<=y)i=j});if(i!=F.i)note(F,i)}}

/* review days, each hop longer than the last */
{const svg=$(".hops svg"),li=$$(".hops li"),D=[0,1,3,7,14,30,60,120],X=D.map(d=>Math.pow(d/120,.44));
 window.__hops=anim=>{const w=svg.clientWidth,h=svg.clientHeight,x=k=>{const v=10+X[k]*(w-30);return ar?w-v:v};let p=`<line x1="0" x2="${w}" y1="${h-2}" y2="${h-2}"/>`;for(let k=0;k<7;k++){const a=x(k),b=x(k+1),r=Math.abs(b-a)/2;p+=`<path pathLength="1" style="--k:${k}" d="M${a} ${h-2}A${r} ${Math.min(r*1.25,h-6)} 0 0 ${ar?0:1} ${b} ${h-2}"/>`}for(let k=0;k<8;k++)p+=`<circle ${k?"":'class="s"'} cx="${x(k)}" cy="${h-2}" r="${k?4:7}"/>`;svg.innerHTML=p;li.forEach((l,k)=>{l.style.left=x(k+1)+"px"});
  if(anim&&M)$$("path",svg).forEach((e,k)=>e.animate([{strokeDasharray:"1 1",strokeDashoffset:1},{strokeDasharray:"1 1",strokeDashoffset:0}],{duration:260+k*70,delay:k*230,fill:"backwards",easing:"cubic-bezier(.4,0,.3,1)"}))};
 new IntersectionObserver((e,o)=>{if(e[0].isIntersecting){o.disconnect();__hops(true)}},{threshold:.6}).observe(svg)}

/* the paper widens with the handle */
{const bench=$(".bench"),fr=$(".fr"),inn=$(".in"),ps=$$(".in>div"),hd=$(".hd"),bt=$$(".db button"),dd=$(".dd"),R=ps.map(p=>+p.dataset.r),CAP=[1,.62,.9,1,1];let v=0,at=0,Z=[],r=0;
 const fit=()=>{const w=bench.clientWidth-(innerWidth<600?64:96),h=bench.clientHeight-20;Z=R.map((a,i)=>{const H=Math.min(h*CAP[i],w/a);return [H*a,H]});set(v)};
 const set=x=>{v=cl(x,0,4);const i=Math.min(3,Math.floor(v)),t=v-i,[a,b]=[Z[i],Z[i+1]];fr.style.width=a[0]+(b[0]-a[0])*t+"px";fr.style.height=a[1]+(b[1]-a[1])*t+"px";fr.style.aspectRatio="auto";ps.forEach((p,k)=>p.style.opacity=k==i?1:k==i+1?cl((t-.3)/.4):0);ps.forEach((p,k)=>p.style.zIndex=k);
  const n=Math.round(v);if(n!=at){at=n;bt.forEach((b,k)=>b.setAttribute("aria-pressed",k==n));dd.textContent=bt[n].dataset.d;hd.setAttribute("aria-valuenow",n+1)}hd.setAttribute("aria-valuetext",bt[at].textContent)};
 const to=(n,D=750)=>{cancelAnimationFrame(r);const a=v,s=performance.now(),f=q=>{const k=Math.min(1,(q-s)/(M?D:1)),e=1-Math.pow(1-k,3);set(a+(n-a)*e);if(k<1)r=requestAnimationFrame(f)};r=requestAnimationFrame(f)};
 bt.forEach((b,i)=>b.onclick=()=>{mine=1;to(i,500+Math.abs(i-v)*350)});let mine=0;
 hd.onpointerdown=e=>{mine=1;cancelAnimationFrame(r);hd.setPointerCapture(e.pointerId);const x0=e.clientX,v0=v,u=Math.max(70,(bench.clientWidth-Z[0][0])/2/4*(innerWidth<600?.9:.8));hd.onpointermove=e=>set(v0+(e.clientX-x0)*(ar?-1:1)/u);hd.onpointerup=hd.onpointercancel=()=>{hd.onpointermove=null;to(Math.round(v),350)}};
 hd.onkeydown=e=>{const d=step(e);if(d){mine=1;to(cl(Math.round(v)+d,0,4),400)}};
 new ResizeObserver(fit).observe(bench);new IntersectionObserver((e,o)=>{if(e[0].isIntersecting){o.disconnect();$$("img",inn).forEach(m=>m.loading="eager");if(M){[1,2].forEach(k=>setTimeout(()=>mine||to(k,1100),k*1500-600))}}},{threshold:.6}).observe(bench);window.__dev=to}

/* paper colours */
$$(".strips button").forEach((b,i,a)=>b.onclick=()=>a.forEach(x=>x.setAttribute("aria-pressed",x==b)));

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

let sk=0;const onS=()=>{sk=0;bar();follow()};addEventListener("scroll",()=>{if(!sk)sk=requestAnimationFrame(onS)},{passive:true});
lay();stars();hour(0);fol.forEach(F=>note(F,0,false));__hops(false);
let ow=0;new ResizeObserver(()=>{lay();if(innerWidth!=ow){ow=innerWidth;stars();__hops(false)}fol.forEach(F=>thread(F,false))}).observe(day);document.fonts.ready.then(()=>{lay();fol.forEach(F=>thread(F,false))});
window.__go=i=>{stop();go(i)};window.__note=(id,i)=>{const F=fol.find(f=>f.el.closest("section").id==id);F.auto=false;note(F,i)};
}
