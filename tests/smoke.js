/* Smoke test run on every push before the APK is built. It catches the kind of mistake that reached a
   test build once: recitation that stops right after it starts. Run: node tests/smoke.js (after npm run build) */
const {chromium}=require("playwright");const fs=require("fs"),path=require("path"),http=require("http");
const WWW=path.join(__dirname,"..","www"),TONE=fs.readFileSync(path.join(__dirname,"tone.mp3"));
const SMOKE=require("./hook")(WWW,"smoke","window.__smk={rmMaddKind:t=>rmMaddKind(t),shareOpen:(a,b)=>shareOpen(a,b),rangeQ:(a,b,c)=>rangeQ(a,b,c),hphGet:()=>hphGet(),wordSound:e=>wordSound(e),audData,playFrom,P:()=>player,aud:()=>aud,AU,setPlaying,stop:()=>stopPlay(),SST,openAyah,nativeAudio:!(AU instanceof HTMLMediaElement),qY,AW,NA,setRate,rcss:rasterCSS,ltf:id=>ltfShow(id),turn:{pick:turnPick,rasterPage,setupFlip,render,finish,cur:()=>cur,mode:()=>mode,W:()=>W},LS:()=>LS,mk:w=>mk(w),qx:w=>qLex().has(w),spot:()=>SPOT,spotStart:()=>spotStart(),goTo:p=>goTo(p),pStrMap:()=>pStrMap(),today:()=>today(),khToday:k=>khToday(k),QTR,pOf,pStart:p=>pStart(p),setFollow:o=>setFollow(o),khRemGet:()=>khRemGet(),echo:()=>ECHO,find:()=>FIND,openIndex:()=>openIndex(),findWhere:W=>findWhere(W),echoStart:id=>echoStart(id),followTile:()=>followTile(),rm:()=>RM,rmStart:k=>rmStart(k),rc:()=>RC,bkLocal:k=>BK_LOCAL(k),ptDefM:(g,n)=>ptDefM(g,n),natExactOff:(a,b,c)=>natExactOff(a,b,c),azDay:()=>azDay(),az:{open:()=>azOpenUI(),start:k=>azStart(k),close:()=>azClose(),L:()=>azList,I:()=>azI,go:t=>azGo(t,0)},statsGet:()=>stats.get(),notesSet:(i,t)=>notes.set(i,t),mutTwin:(id,w)=>{const m=MUT&&mutWords(id);return !!(m&&(w==null||m.get(w)))},recAlign:H=>recAlign(H),recParts:(H,A)=>recParts(H,A),hpToday:p=>hpToday(p),hpSeq:p=>hpSeq(p),errMode:()=>errMode(),SSTx:SST,wkAll:()=>wkAll()};");
const types={".html":"text/html",".js":"text/javascript",".json":"application/json",".woff2":"font/woff2",".ttf":"font/ttf",".css":"text/css"};
const srv=http.createServer((q,r)=>{const f=path.join(WWW,decodeURIComponent(q.url.split("?")[0]));
  fs.readFile(f,(e,b)=>{if(e){r.writeHead(404);r.end();return}r.writeHead(200,{"content-type":types[path.extname(f)]||"application/octet-stream"});r.end(b)})}).listen(0);
const fails=[];const ok=(c,m)=>{console.log((c?"ok   ":"FAIL ")+m);if(!c)fails.push(m)};
/* general layout check: every open panel or toast is on screen, actually on top (not hidden behind the page),
   and a toast never sits on the Quran text */
const LAYOUT=(want)=>{const out=[],vw=innerWidth,vh=innerHeight,vis=e=>e&&!e.hidden&&getComputedStyle(e).display!=="none"&&e.getBoundingClientRect().width>0;
  for(const id of ["prefs","repBox","srcBox","sheet"]){const e=document.getElementById(id);if(!vis(e))continue;const r=e.getBoundingClientRect();
    if(r.left<-1||r.top<-1||r.right>vw+1||r.bottom>vh+1)out.push(id+" off screen");
    const x=Math.min(vw-2,Math.max(1,r.left+r.width/2)),y=Math.min(vh-2,Math.max(1,r.top+Math.min(40,r.height/2)));const h=document.elementFromPoint(x,y);
    if(!h||!e.contains(h))out.push(id+" covered by "+(h?(h.id||h.className||h.tagName):"nothing"))}
  const t=document.getElementById("toast");if(t&&t.classList.contains("on")){const r=t.getBoundingClientRect();
    const fl=document.getElementById("flow"),flOn=vis(fl);/* the book lies hidden under the flow text while it is open */
    if([...document.querySelectorAll(flOn?"#flow [data-a]":"#book .pg [data-a]")].some(w=>{const q=w.getBoundingClientRect();return q.width&&q.right>r.left&&q.left<r.right&&q.bottom>r.top+2&&q.top<r.bottom-2}))out.push("toast over Quran text")}
  for(const id of want||[]){const e=document.getElementById(id);if(!vis(e)&&!(id==="toast"&&e&&e.classList.contains("on")))out.push(id+" expected but not showing")}
  return out};
const lay=async(p,m,want)=>{const o=await p.evaluate(LAYOUT,want||[]);ok(!o.length,`${m}: layout clean ${o.join(", ")}`)};
(async()=>{const port=srv.address().port;
  const b=await chromium.launch({executablePath:process.env.CHROMIUM_PATH||undefined,args:["--autoplay-policy=no-user-gesture-required"]});
  for(const [name,vp] of [["phone",{width:412,height:891}],["fold",{width:1000,height:760}]]){
    const ctx=await b.newContext({viewport:vp,hasTouch:true,isMobile:true});const p=await ctx.newPage();const errs=[];
    p.on("pageerror",e=>errs.push(e.message));
    await p.addInitScript(()=>{localStorage.setItem("mushaf.last","50");localStorage.setItem("mushaf.hintN","9");localStorage.setItem("mushaf.easyQ","1");window.__L={};
      /* the native player (AudioPlugin.kt) stood in for by an <audio> that speaks the plugin's events */
      const MA=new Audio(),em=(e,d)=>{const f=window.__L["Audio"+e];f&&f(d||{})},tm=()=>em("time",{ms:MA.currentTime*1000,playing:!MA.paused&&!MA.ended});
      setInterval(()=>{if(!MA.paused)tm()},200);MA.addEventListener("playing",tm);MA.addEventListener("pause",tm);MA.addEventListener("seeked",tm);
      MA.addEventListener("ended",()=>em("ended"));MA.addEventListener("loadedmetadata",()=>em("loaded",{dur:MA.duration*1000}));MA.addEventListener("error",()=>em("error",{msg:"x"}));window.__MA=MA;
      const AP={load:o=>{MA.src=o.url},play:()=>MA.play(),pause:()=>MA.pause(),seek:o=>{MA.currentTime=o.ms/1000},rate:o=>{MA.playbackRate=o.rate},stop:()=>{MA.pause();MA.removeAttribute("src")}};
      window.Capacitor={isNativePlatform:()=>true,getPlatform:()=>"android",convertFileSrc:u=>u,isPluginAvailable:n=>n==="Audio",addListener:(pl,ev,fn)=>{window.__L[pl+ev]=fn},
        nativePromise:(pl,m,o)=>pl==="Widget"?Promise.resolve(m==="update"?(window.__wg=o,{}):m==="take"?(()=>{const g=window.__wgGo||null;window.__wgGo=null;return {go:g}})():{ok:false}):pl==="Audio"?Promise.resolve().then(()=>AP[m](o||{})).then(()=>({})):pl==="Playback"&&m==="ack"?(window.__ack=o.n,Promise.resolve({})):m==="getUri"?Promise.resolve({uri:"file:///d/"+o.path}):Promise.resolve({})}});
    await p.route(/\.mp3(\?|$)/,r=>{const h=r.request().headers().range,B=TONE;if(h){const m=/bytes=(\d+)-(\d*)/.exec(h),a=+m[1],e=m[2]?+m[2]:B.length-1;
      return r.fulfill({status:206,headers:{"content-type":"audio/mpeg","accept-ranges":"bytes","content-range":`bytes ${a}-${e}/${B.length}`},body:B.subarray(a,e+1)})}
      r.fulfill({status:200,headers:{"content-type":"audio/mpeg","accept-ranges":"bytes"},body:B})});
    /* leaving the app: the page is hidden and gets no screen frames (requestAnimationFrame waits for the return) */
    await p.addInitScript(()=>{window.__H=false;const rq=window.requestAnimationFrame.bind(window),Q=[];
      Object.defineProperty(document,"hidden",{get:()=>window.__H});Object.defineProperty(document,"visibilityState",{get:()=>window.__H?"hidden":"visible"});
      window.requestAnimationFrame=f=>{if(window.__H){Q.push(f);return -Q.length}return rq(f)};
      window.__vis=on=>{window.__H=!on;document.dispatchEvent(new Event("visibilitychange"));if(on)Q.splice(0).forEach(f=>rq(f))}});
    await p.goto(`http://localhost:${port}/smoke.html`);await p.waitForTimeout(4000);
    /* the tafsir shown while listening is the ayah's own: a surah's first ayah does not open on the surah introduction */
    {const t=await p.evaluate(async()=>{__smk.ltf(8);await new Promise(r=>setTimeout(r,1500));const B=document.getElementById("ltfB").textContent;document.getElementById("ltf").hidden=true;return B});
      ok(t.includes("إعجاز القرآن")&&!t.includes("تسمية السورة"),`${name}: tafsir while listening on al-Baqarah 1 is the ayah's tafsir, not the surah introduction`)}
    /* round 54 logic: phone-only keys stay out of a backup, a city's own prayer method, the adhkar day turns at 3 a.m.,
       a khatma past its end keeps the daily share, damaged stats are dropped, an unchanged note keeps its date */
    {const r=await p.evaluate(()=>{const o={};o.bk=[__smk.bkLocal("mushaf.dl.husary"),__smk.bkLocal("mushaf.dlb.husary"),__smk.bkLocal("mushaf.liteAuto"),__smk.bkLocal("mushaf.notes"),__smk.bkLocal("mushaf.khatma")].join();
       o.m=[__smk.ptDefM("إيران وتركيا","إسطنبول"),__smk.ptDefM("الخليج","الدوحة"),__smk.ptDefM("السعودية","جدة"),__smk.ptDefM("العراق","بغداد")].join();
       const tz=new Date().getTimezoneOffset()*6e4,real=Date.now;Date.now=()=>Date.UTC(2026,0,10,0,30)+tz;const a=__smk.azDay(),td=__smk.today();Date.now=real;o.az=td-a;
       const t=__smk.today();o.kh=__smk.khToday({start:t-40,days:30,prog:100,from:0,mark:{d:t,at:100}}).quota;
       const sv=localStorage.getItem("mushaf.stats");localStorage.setItem("mushaf.stats",JSON.stringify({1:{s:3,p:"x"},2:null,3:{s:5,p:[1]}}));o.st=Object.keys(__smk.statsGet()).join();localStorage.setItem("mushaf.stats",sv||"{}");
       const nv=localStorage.getItem("mushaf.notes");localStorage.setItem("mushaf.notes",JSON.stringify({10:{t:"abc",at:5}}));__smk.notesSet(10,"abc");o.nt=JSON.parse(localStorage.getItem("mushaf.notes"))[10].at;localStorage.setItem("mushaf.notes",nv||"{}");return o});
      ok(r.bk==="true,true,true,false,false",`${name}: backup leaves out phone-only keys (downloads, motion) and keeps the rest ${r.bk}`);
      ok(r.m==="turkey,qatar,umm,",`${name}: prayer method by city (Istanbul Turkey, Doha Qatar, Jeddah Umm al-Qura, Baghdad left to the user) ${r.m}`);
      ok(r.az===1,`${name}: at 00:30 the adhkar day is still the day before (turns at 3 a.m.)`);
      ok(r.kh===21,`${name}: a khatma past its end date keeps the daily share (21 pages), not all that is left ${r.kh}`);
      ok(r.st==="3",`${name}: damaged reading stats are dropped ${r.st}`);
      ok(r.nt===5,`${name}: a note closed unchanged keeps its date`)}
    /* Mn 2026-12-27, ideas from Ilmify: «تسجيلاتي» finds al-Fatiha and the surah after it in a prayer heard with slips and
       takbir between, and counts the rak'ahs; the hifz plan starts at an-Nas and moves on only when its portion is done;
       the mistake setting has three ways, and the separated madd can be two counts (qasr) */
    {const r=await p.evaluate(()=>{const S=__smk.SSTx,H=[];let t=0;const add=w=>{H.push({w,ms:t});t+=600},ay=(s,a)=>S[s-1]+a-1;
       ["الله","اكبر"].forEach(add);for(let a=1;a<=7;a++)__smk.AW[ay(1,a)].forEach((w,i)=>{if(!(a===3&&i===1))add(__smk.mk(w))});add("امين");
       for(let a=1;a<=4;a++)__smk.AW[ay(112,a)].forEach(w=>add(__smk.mk(w)));["الله","اكبر","سمع","الله","لمن","حمده"].forEach(add);
       for(let a=1;a<=7;a++)__smk.AW[ay(1,a)].forEach(w=>add(__smk.mk(w)));for(let a=1;a<=5;a++)__smk.AW[ay(113,a)].forEach(w=>add(__smk.mk(w)));
       const A=__smk.recAlign(H),P=__smk.recParts(H,A),o={};o.p=P.map(x=>x.k+(x.k==="q"?x.a+"-"+x.b+"r"+x.r:"")).join(" ");
       const plan={v:1,dir:"r",start:1,sab:2,days:[1,2,3,4,5,6,7],man:5,pre:[],pos:0,mc:0,hist:{}},d=__smk.hpToday(plan);o.hp=d.sab?d.sab.a+"-"+d.sab.b:"none";o.hq=__smk.hpSeq(plan).length;
       const sv=localStorage.getItem("mushaf.errStop");o.em=["0","1","2",null].map(v=>{v==null?localStorage.removeItem("mushaf.errStop"):localStorage.setItem("mushaf.errStop",v);return __smk.errMode()}).join();if(sv!=null)localStorage.setItem("mushaf.errStop",sv);
       localStorage.setItem("mushaf.mStyle","q");o.q=__smk.rmMaddKind("قَالُوٓا۟").c;localStorage.removeItem("mushaf.mStyle");o.t=__smk.rmMaddKind("قَالُوٓا۟").c;return o});
      ok(r.p==="t q1-7r1 n q6222-6225r1 t s q1-7r2 q6226-6230r2",`${name}: «تسجيلاتي» finds two rak'ahs (al-Fatiha, al-Ikhlas, al-Falaq) and the takbir, amin and tasmi' between ${r.p}`);
      ok(r.hp==="6226-6236"&&r.hq>60,`${name}: hifz plan from Juz 'Amma starts with an-Nas and al-Falaq ${r.hp} (${r.hq} quarter pages)`);
      ok(r.em==="0,1,2,1",`${name}: what a mistake does: go on, wait (default), stop listening ${r.em}`);
      ok(r.q===2&&r.t===4,`${name}: separated madd is two counts in qasr, four in tawassut ${r.q}/${r.t}`)}
    /* Mn 2026-12-25: Android's «Alarms & reminders» page opened at every launch. Each scheduled notification asks for an inexact alarm,
       so the notifications plugin never sends the user to that page (the app holds no exact-alarm permission) */
    {const r=await p.evaluate(()=>{const o=__smk.natExactOff("LocalNotifications","schedule",{notifications:[{id:1},{id:2,isExactNotification:true}]});
       const c={notifications:[{id:3}]};return {s:o.notifications.map(n=>n.isExactNotification).join(),c:__smk.natExactOff("LocalNotifications","cancel",c)===c}});
      ok(r.s==="false,false"&&r.c,`${name}: scheduled notifications never ask for exact alarms (no «Alarms & reminders» page at launch) ${r.s}`)}
    /* adhkar (a user's feedback 2026-12-23): in the middle of the 100-times tasbih one can go to another dhikr and come back,
       by the arrows or a sideways swipe on a touch screen, and the count waits there */
    {const st=()=>p.evaluate(()=>({i:__smk.az.I(),n:document.getElementById("azN").textContent}));
      await p.evaluate(()=>{__smk.az.open();__smk.az.start("sab")});await p.waitForTimeout(900);
      const i100=await p.evaluate(()=>{const L=__smk.az.L(),i=L.findIndex(x=>x.n===100);__smk.az.go(i);return i});await p.waitForTimeout(300);
      const vw=p.viewportSize().width,y=Math.round(p.viewportSize().height*.3);for(let k=0;k<3;k++){await p.touchscreen.tap(vw/2,y);await p.waitForTimeout(60)}
      const cdp=await ctx.newCDPSession(p),swipe=async(x0,x1)=>{await cdp.send("Input.dispatchTouchEvent",{type:"touchStart",touchPoints:[{x:x0,y}]});
        for(let k=1;k<=8;k++){await cdp.send("Input.dispatchTouchEvent",{type:"touchMove",touchPoints:[{x:x0+(x1-x0)*k/8,y}]});await p.waitForTimeout(16)}
        await cdp.send("Input.dispatchTouchEvent",{type:"touchEnd",touchPoints:[]});await p.waitForTimeout(400)};
      await swipe(vw*.25,vw*.8);const a=await st();await swipe(vw*.8,vw*.25);const b2=await st();
      await p.click("#azNextB");await p.waitForTimeout(300);const c=await st();await p.click("#azPrev");await p.waitForTimeout(300);const d=await st();
      ok(a.i===i100+1&&b2.i===i100&&b2.n==="٣",`${name}: adhkar swipe sideways moves to the next dhikr and back, the count of 3 kept ${a.i},${b2.i},${b2.n}`);
      ok(c.i===i100+1&&d.i===i100&&d.n==="٣",`${name}: adhkar arrows move to the next and previous dhikr, the count kept ${c.i},${d.i},${d.n}`);
      await p.evaluate(()=>{localStorage.removeItem("mushaf.az");__smk.az.close()});await p.waitForTimeout(500)}
    /* several ayat shared at once (Mn 2026-12-12): from / to inside the surah, one quote, text without marks on request;
       copied marks are the usual tanween and sukun, not the mushaf-font ones (Mn 2026-12-26) */
    {const r=await p.evaluate(async()=>{__smk.shareOpen(4025,4028);await new Promise(z=>setTimeout(z,1500));const $=i=>document.getElementById(i);
       const o={t:$("sbTitle").textContent,tf:$("sbTf").hidden,to:$("sbTo").value,nTo:$("sbTo").options.length,img:!!$("sbImg").src&&!$("sbNote").hidden===false,
         q:__smk.rangeQ(4025,4028,false),b:__smk.rangeQ(4025,4028,true)};
       $("sbFrom").value="4030";$("sbFrom").dispatchEvent(new Event("change"));o.up=$("sbTo").value;document.getElementById("sbClose").click();await new Promise(z=>setTimeout(z,400));return o});
     ok(r.t.includes("٤")&&r.tf&&r.to==="4028"&&r.nTo===34&&r.img&&/^﴿.*\(٥٥\).*\(٥٨\)﴾ \[ص: ٥٥–٥٨\]$/.test(r.q)&&/ابٍ \(٥٥\)/.test(r.q)&&!/[\u0656\u0657\u065E\u06E1]/.test(r.q)&&r.b.startsWith("﴿هذا وإن للطاغين لشر مآب (٥٥)")&&r.b.includes("أزواج (٥٨)")&&r.up==="4030",`${name}: share several ayat: range, one quote, plain text (${JSON.stringify(r)})`)}
    /* page turn: the page images for the curl must render (an invalid SVG once made every turn a flat fold),
       the rolled leaf must be the one used (one page and two), and every turn style must move exactly one page (spread: two) */
    {const dflt=await p.evaluate(()=>__smk.turn.pick()+(document.querySelector("#book canvas")?" canvas":""));
      ok(dflt==="slide",`${name}: pages glide by default (${dflt})`);
      {const L=await p.evaluate(()=>({warm:getComputedStyle(document.getElementById("warm")).display,dim:getComputedStyle(document.getElementById("dimV")).display,drawer:getComputedStyle(document.getElementById("drawer")).visibility}));
        ok(L.warm==="none"&&L.dim==="none"&&L.drawer==="hidden",`${name}: hidden full-screen layers are not drawn (${JSON.stringify(L)})`)}
      const r=await p.evaluate(async()=>{localStorage.setItem("mushaf.turn","curl");const T=__smk.turn,c0=T.cur();const img=await T.rasterPage(c0);await T.rasterPage(c0+(T.mode()==="spread"?2:1));
        const fontsIn=!/url\(["']?fonts\//.test(__smk.rcss());const step=T.mode()==="spread"?2:1;const f=T.setupFlip("fwd",c0+step);if(f.wait&&f.ready)await f.ready;const kind=f.b3?"3d":f.curl?"curl":"flat";T.finish(f,false);return {img:!!img,kind,c0,step,fontsIn}});
      ok(r.img,`${name}: page image for the curl renders`);ok(r.fontsIn,`${name}: the turning page image carries the mushaf fonts (no font file left to load)`);ok(r.kind==="curl",`${name}: turn uses the rolled leaf, two pages as one (${r.kind})`);
      const bb=await p.locator("#book").boundingBox(),y=bb.y+bb.height*.6;
      /* (Mn 2026-12-31) the paper turn only on a folding phone or the Windows app: elsewhere a stored "curl" slides and the choice is not shown */
      {const o=await p.evaluate(()=>{localStorage.setItem("mushaf.turn","curl");localStorage.removeItem("mushaf.foldDev");const a=__smk.turn.pick();
        localStorage.setItem("mushaf.foldDev","1");const b=__smk.turn.pick();return {a,b}});ok(o.a==="slide"&&o.b==="curl",`${name}: paper turn only on a Fold (${JSON.stringify(o)})`)}
      for(const st of ["curl","slide"]){await p.evaluate(s=>{localStorage.setItem("mushaf.turn",s);localStorage.setItem("mushaf.foldDev","1")},st);
        const c0=await p.evaluate(()=>__smk.turn.cur());
        await p.mouse.move(bb.x+bb.width*.2,y);await p.mouse.down();for(let k=1;k<=10;k++){await p.mouse.move(bb.x+bb.width*(.2+k*.06),y);await p.waitForTimeout(16)}await p.mouse.up();await p.waitForTimeout(1100);
        const c1=await p.evaluate(()=>__smk.turn.cur());ok(c1===c0+r.step,`${name}: swipe turns one ${r.step>1?"spread":"page"} with "${st}" (${c0}→${c1})`);
        await p.evaluate(()=>{document.dispatchEvent(new KeyboardEvent("keydown",{key:"ArrowRight"}))});await p.waitForTimeout(1100)}
      /* a short drag held still before lifting is not a flick: the page settles back */
      {const c0=await p.evaluate(()=>__smk.turn.cur());await p.mouse.move(bb.x+bb.width*.3,y);await p.mouse.down();for(let k=1;k<=4;k++){await p.mouse.move(bb.x+bb.width*(.3+k*.03),y);await p.waitForTimeout(30)}
        await p.waitForTimeout(300);await p.mouse.up();await p.waitForTimeout(900);const c1=await p.evaluate(()=>__smk.turn.cur());ok(c1===c0,`${name}: a short drag held still settles back (${c0}→${c1})`)}
      /* a thumb resting on the screen while the other hand turns the page: the leaf follows the first finger, turns when it
         lifts, and the next turn works (a second finger once took the turn over and left the leaf stuck half turned) */
      {await p.evaluate(()=>localStorage.setItem("mushaf.turn","curl"));const c0=await p.evaluate(()=>__smk.turn.cur()),cdp=await ctx.newCDPSession(p),T=(type,pts)=>cdp.send("Input.dispatchTouchEvent",{type,touchPoints:pts});
        const x0=bb.x+bb.width*.06,dx=bb.width*.07,t2={x:bb.x+bb.width-10,y:bb.y+bb.height-10,id:2};
        await T("touchStart",[{x:x0,y,id:1}]);for(let k=1;k<=5;k++){await T("touchMove",[{x:x0+k*dx,y,id:1}]);await p.waitForTimeout(30)}
        await T("touchStart",[{x:x0+5*dx,y,id:1},t2]);for(let k=6;k<=10;k++){await T("touchMove",[{x:x0+k*dx,y,id:1},t2]);await p.waitForTimeout(30)}
        await T("touchEnd",[t2]);await p.waitForTimeout(80);await T("touchEnd",[]);await p.waitForTimeout(1300);
        const c1=await p.evaluate(()=>__smk.turn.cur()),left=await p.evaluate(()=>document.querySelectorAll("#book canvas").length);
        await T("touchStart",[{x:x0,y,id:3}]);for(let k=1;k<=10;k++){await T("touchMove",[{x:x0+k*dx,y,id:3}]);await p.waitForTimeout(30)}await T("touchEnd",[]);await p.waitForTimeout(1300);
        const c2=await p.evaluate(()=>__smk.turn.cur());await p.evaluate(()=>localStorage.setItem("mushaf.turn","slide"));
        ok(c1===c0+r.step&&!left&&c2===c1+r.step,`${name}: a second finger on the screen does not take the turn over or leave the leaf stuck (${c0}→${c1}→${c2}, canvas ${left})`)}
      /* fast presses are not lost: the one that comes while the page moves turns it right after */
      {const c0=await p.evaluate(()=>__smk.turn.cur());for(let k=0;k<2;k++){await p.evaluate(()=>document.dispatchEvent(new KeyboardEvent("keydown",{key:"ArrowLeft"})));await p.waitForTimeout(120)}
        await p.waitForTimeout(1500);const c1=await p.evaluate(()=>__smk.turn.cur());ok(c1===c0+2*r.step,`${name}: two quick presses turn two ${r.step>1?"spreads":"pages"} (${c0}→${c1})`)}
      await p.evaluate(()=>localStorage.removeItem("mushaf.turn"))}
    ok(!errs.length,`${name}: no script errors on load ${errs.join(" | ")}`);
    /* offline from the first start: no font or style comes from the internet, and the Quran text font of the
       index, sheet and search is the app's own file */
    {const r=await p.evaluate(async()=>{await document.fonts.load('20px "Scheherazade New"',"بِسۡمِ");return {ext:[...document.querySelectorAll('link[rel=stylesheet],link[rel=preconnect]')].map(l=>l.href).filter(h=>/^https?:/.test(h)&&!h.includes(location.host)),sch:document.fonts.check('20px "Scheherazade New"',"بِسۡمِ")&&[...document.fonts].some(f=>f.family.replace(/"/g,"")==="Scheherazade New"&&f.status==="loaded")}});
      ok(!r.ext.length&&r.sch,`${name}: fonts are bundled, nothing loaded from the internet ${JSON.stringify(r)}`)}
    /* any device: letters drawn 15% bigger after the page measured them (a phone's font size setting) never run past the frame */
    {const over=()=>p.evaluate(()=>{let n=0;document.querySelectorAll("#book>.pg:not(.pk):not(.blank)").forEach(pg=>{const bx=pg.querySelector(".box"),br=bx.getBoundingClientRect(),bl=parseFloat(getComputedStyle(bx).borderLeftWidth)||0;
       pg.querySelectorAll(".lb").forEach(l=>{const r=l.getBoundingClientRect();if(r.left<br.left+bl*.5-1||r.right>br.right-bl*.5+1)n++})});return n});
     const a=await over();await p.evaluate(()=>{const st=document.createElement("style");st.id="smkZ";st.textContent="#book .lines{zoom:1.15}";document.head.appendChild(st)});
     const b=await over();await p.evaluate(()=>window.__fitGuard());await p.waitForTimeout(1500);const c=await over();
     await p.evaluate(()=>{document.getElementById("smkZ").remove();window.__fitGuard()});await p.waitForTimeout(800);
     ok(a===0&&b>0&&c===0,`${name}: lines stay inside the frame when the device scales text (${a} → ${b} → ${c})`)}
    /* speed: no :has() selector on the page (one on #app re-styled every word of every kept page after each turn);
       the plain classes standing in for it follow the settings menu opening and closing */
    {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z));let has=0;for(const ss of document.styleSheets){try{for(const x of ss.cssRules)if(x.cssText.includes(":has("))has++}catch(e){}}
        const A=document.getElementById("app");A.classList.remove("calm");document.getElementById("bPrefs").click();await W(400);const on=A.classList.contains("hPrefs");
        window.anoraBack();await W(500);const off=!A.classList.contains("hPrefs")&&document.getElementById("prefs").hidden;return {has,on,off}});
      ok(!r.has&&r.on&&r.off,`${name}: no :has() rules; settings-open state kept as a class (${JSON.stringify(r)})`)}
    /* Android back: closes the open layer first (index, then settings), and only says "nothing open" when nothing is */
    {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z));document.getElementById("bIndex").click();await W(500);
        const a=window.anoraBack(),closed=!document.getElementById("drawer").classList.contains("on");await W(500);
        document.getElementById("bPrefs").click();await W(300);const b=window.anoraBack(),pc=document.getElementById("prefs").hidden;await W(500);
        const c=window.anoraBack(),warn=document.getElementById("toast").textContent;const d=window.anoraBack();await W(2200);const e=window.anoraBack();
        document.getElementById("app").classList.remove("calm");document.getElementById("bPrefs").click();await W(400);document.getElementById("bSrc").click();await W(600);
        const f=window.anoraBack();await W(700);const src=!document.getElementById("srcBox").hidden,pr=!document.getElementById("prefs").hidden;window.anoraBack();await W(500);
        return {a,closed,b,pc,c,warn,d,e,f,src,pr}});
      ok(r.a&&r.closed&&r.b&&r.pc&&r.c===true&&/مرة أخرى/.test(r.warn)&&r.d===false&&r.e===true,`${name}: back closes the index, then settings; on the page it warns once and a second press leaves (${JSON.stringify(r)})`);
      ok(r.f&&!r.src&&r.pr,`${name}: back from the sources returns to settings (${JSON.stringify(r)})`)}
    /* the search button drops a search panel (not the index); a word finds its ayat, and back closes it */
    {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z));document.getElementById("app").classList.remove("calm");const b=document.getElementById("bSrch");(b.offsetParent?b:document.getElementById("fSrch")).click();await W(400);
        const d=document.getElementById("sDrop"),open=!d.hidden,idx=document.getElementById("drawer").classList.contains("on"),q=document.getElementById("sq"),focus=document.activeElement===q;
        q.value="الصبر";q.dispatchEvent(new Event("input"));await W(700);const n=document.querySelectorAll("#sres [data-a]").length;
        q.value="الكتاب";q.dispatchEvent(new Event("input"));await W(700);const nAll=document.querySelectorAll("#sres [data-a]").length;
        document.getElementById("sdSur").click();await W(500);const only=[...document.querySelectorAll("#sres [data-a]")].map(e=>+e.dataset.a);
        const S=__smk.SST,su=id=>S.filter(x=>x<=id).length,inSur=only.length>0&&only.every(id=>su(id)===su(only[0]));
        document.querySelector('[data-scope="all"]').click();await W(300);const back=window.anoraBack();await W(400);return {open,idx,focus,n,back,closed:d.hidden,nAll,only:only.length,inSur}});
      ok(r.open&&!r.idx&&r.focus&&r.n>=3&&r.only<r.nAll&&r.inSur&&r.back&&r.closed,`${name}: search drops its own panel with results, back closes it (${JSON.stringify(r)})`)}
    /* back closes the quiz instead of sending the app away */
    {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z));document.getElementById("bIndex").click();await W(500);document.getElementById("t-r").click();await W(300);
        document.getElementById("qzOpen").click();await W(700);const open=document.getElementById("quiz").classList.contains("on");const back=window.anoraBack();await W(600);
        const idx=document.getElementById("drawer").classList.contains("on");window.anoraBack();await W(500);return {open,back,closed:document.getElementById("quiz").hidden,idx,idxClosed:!document.getElementById("drawer").classList.contains("on")}});
      ok(r.open&&r.back&&r.closed&&r.idx&&r.idxClosed,`${name}: back closes the quiz and returns to the index it came from (${JSON.stringify(r)})`)}
    /* the reciter picker lists every reciter and its search box narrows the list (hamza and spacing don't matter) */
    {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z));document.getElementById("recSel").click();await W(400);
        const vis=()=>[...document.querySelectorAll("#rpL .rp-o")].filter(o=>!o.hidden).length,all=vis(),q=document.getElementById("rpQ");
        q.value="السديس";q.dispatchEvent(new Event("input"));const one=vis();q.value="مجود";q.dispatchEvent(new Event("input"));const muj=vis();
        q.value="اسماعيل";q.dispatchEvent(new Event("input"));const hz=vis();q.value="زززز";q.dispatchEvent(new Event("input"));const none=vis(),msg=!document.getElementById("rpN").hidden;
        const back=window.anoraBack();await W(400);return {all,one,muj,hz,none,msg,back,closed:document.getElementById("recPick").hidden}});
      ok(r.all>=30&&r.one===1&&r.muj>=4&&r.hz===1&&r.none===0&&r.msg&&r.back&&r.closed,`${name}: reciter picker search narrows the list (${JSON.stringify(r)})`)}
    /* timing sets with missing ayat (al-Hudhaifi lacks most last ayat, al-Qasim three in a row) are filled, in order */
    {const r=await p.evaluate(async()=>{const out={};for(const k of ["hudhaifi","qasim","husary"]){const d=await __smk.audData(k);let miss=0,ord=0;
        for(let s=1;s<=114;s++){const rows=d.surahs[s].filter(x=>x[0]>0);const n=__smk.SST[s]!==undefined?__smk.SST[s]-__smk.SST[s-1]:6236-__smk.SST[s-1]+1;
          if(rows.length!==n)miss++;for(let i=1;i<rows.length;i++)if(rows[i][1]<rows[i-1][1]||rows[i][0]!==rows[i-1][0]+1)ord++}out[k]={miss,ord}}return out});
      ok(Object.values(r).every(v=>!v.miss&&!v.ord),`${name}: ayah timings with gaps are filled in order (${JSON.stringify(r)})`)}
    /* home-screen widgets: the page sends what they show, and a tap on one opens the screen it names */
    {const w=await p.evaluate(()=>window.__wg||null);
      ok(w&&w.page>=1&&w.sur&&w.cats&&w.cats.sab&&w.cats.sab.of>0&&w.cats.sab.f0&&w.cats.sab.f0.t&&Array.isArray(w.pt)&&typeof w.ptc==="string"&&w.free.length,`${name}: widget data sent (page ${w&&w.page}, ${w&&w.sur}, ${w&&w.cats&&w.cats.sab&&w.cats.sab.of} morning adhkar)`);
      const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z));window.__wgGo="az:mas";window.__L.Widgetopen({});await W(900);
        const az=!document.getElementById("az").hidden,tt=document.getElementById("azTitle").textContent;window.__wgGo="page:77";window.__L.Widgetopen({});await W(1600);
        return {az,tt,closed:document.getElementById("az").hidden,cur:__smk.turn.cur()}});
      ok(r.az&&r.tt==="أذكار المساء"&&r.closed&&(r.cur===77||r.cur===76),`${name}: widget taps open the evening adhkar, then page 77 (${JSON.stringify(r)})`)}
    ok(await p.evaluate(()=>__smk.nativeAudio),`${name}: Android uses the native player`);
    const lock=await p.evaluate(()=>document.getElementById("qLockMsg").textContent);ok(/مطابق/.test(lock),`${name}: Quran text lock matches`);
    {const r=await p.evaluate(()=>{const S=__smk;let bad=[];for(let id=1;id<=S.NA&&bad.length<3;id++)for(const w of S.AW[id]){const q=S.qY(w);if(/ي[\u064B-\u065F\u0670\u06D6-\u06ED]*$/.test(q))bad.push(q)}
      return {bad,a:S.qY("ٱلَّذِيٓ"),b:S.qY("فِيٓ"),c:S.qY("فِيهِ")}});
      ok(!r.bad.length&&r.a==="ٱلَّذِىٓ"&&r.b==="فِىٓ"&&r.c==="فِيهِ",`${name}: final yā' is dotless everywhere, also before maddah (${r.bad.join(" ")||"ok"})`)}
    await p.evaluate(()=>__smk.playFrom(__smk.SST[2]+3));await p.waitForTimeout(3000);
    let s=await p.evaluate(()=>({on:__smk.P().on,paused:__smk.AU.paused,t:__smk.AU.currentTime}));
    ok(s.on&&!s.paused,`${name}: recitation keeps playing 3s after start (on=${s.on} paused=${s.paused})`);
    /* following the recitation must not work every screen frame (it once did, for as long as it played, and the
       phone warmed up and slowed down over a long listen), and the faded swipe hint must leave the screen */
    {const r=await p.evaluate(async()=>{let n=0;const R=window.requestAnimationFrame;window.requestAnimationFrame=f=>{n++;return R(f)};
       await new Promise(z=>setTimeout(z,1000));window.requestAnimationFrame=R;
       return {n,bar:document.getElementById("pBar").style.transform,anims:document.getAnimations().filter(a=>a.playState==="running"&&a.effect.getTiming().iterations===Infinity).length}});
     ok(r.n<15&&/scaleX/.test(r.bar),`${name}: reciting asks for few frames (${r.n} in 1s) and moves the bar by transform`);
     ok(!r.anims,`${name}: nothing animates forever while reading (${r.anims})`)}
    const t1=s.t;await p.waitForTimeout(1200);s=await p.evaluate(()=>({t:__smk.AU.currentTime}));ok(s.t>t1+.5,`${name}: audio time moves (${t1.toFixed(1)} → ${s.t.toFixed(1)})`);
    await p.evaluate(()=>window.__L.Playbackaction&&window.__L.Playbackaction({a:"pause"}));await p.waitForTimeout(300);
    ok(await p.evaluate(()=>__smk.AU.paused&&!__smk.P().on),`${name}: notification pause pauses`);
    await p.evaluate(()=>window.__L.Playbackaction&&window.__L.Playbackaction({a:"play"}));await p.waitForTimeout(800);
    ok(await p.evaluate(()=>!__smk.AU.paused&&__smk.P().on),`${name}: notification play resumes`);
    /* the next ayah follows on its own: jump near the end of this ayah and wait */
    {const r=await p.evaluate(async()=>{const id=__smk.P().id,g=__smk.P().seg;__smk.AU.currentTime=(g.end-600)/1000;await new Promise(z=>setTimeout(z,1800));return [id,__smk.P().id,__smk.P().on]});
      ok(r[1]===r[0]+1&&r[2],`${name}: recitation moves on to the next ayah (${r[0]} → ${r[1]})`)}
    /* the page fell behind the player (asleep in the background): it catches up to the ayah being heard, no jump back */
    {const r=await p.evaluate(async()=>{const P=__smk.P(),s=__smk.SST[2],rows=__smk.aud().surahs[3],row=rows.find(x=>x[0]===P.id-s+2);if(!row)return ["no row"];window.__id0=P.id;
        P.sk=0;const W=z=>new Promise(r=>setTimeout(r,z));__smk.AU.currentTime=(row[1]+400)/1000;P.sk=0;await W(1500);return [P.id-s+1,row[0],P.on]});
      ok(r[0]===r[1]&&r[2],`${name}: page catches up with the player after sleeping (${r})`)}
    /* a late notification "next" (the service already did it) is not done twice; a fresh one is confirmed */
    {const r=await p.evaluate(async()=>{const P=__smk.P(),id=P.id,W=z=>new Promise(r=>setTimeout(r,z));window.__ack=0;
        window.__L.Playbackaction({a:"next",n:5,t:Date.now()-5000});await W(300);const late=P.id;
        window.__L.Playbackaction({a:"next",n:6,t:Date.now()});await W(300);const out=[id,late,P.id,window.__ack];__smk.playFrom(window.__id0);await W(1200);return out});
      ok(r[1]===r[0]&&r[2]===r[0]+1&&r[3]===6,`${name}: late notification "next" ignored, fresh one done and confirmed (${r})`)}
    /* the reciter goes on to the next page while the app is in the background: back in the app, the page shows the
       ayah being heard, not the place it was left at, and keeps following (Mn 2026-12-27) */
    {const r=await p.evaluate(async()=>{const S=__smk.SST[1],P=__smk.P,W=z=>new Promise(r=>setTimeout(r,z)),on=id=>{const q=__smk.pOf(id),c=__smk.turn.cur();return q===c||(__smk.turn.mode()==="spread"&&q===c+1)};
        __smk.playFrom(S+3);await W(1500);__vis(false);await W(200);
        for(let k=0;k<4;k++){const g=P().seg;__smk.AU.currentTime=(g.end-400)/1000;await W(700)}
        const a=P().id-S+1;__vis(true);await W(2200);const seen=on(P().id);
        const g=P().seg;__smk.AU.currentTime=(g.end-400)/1000;await W(1200);const out=[a,seen,P().id-S+1,on(P().id)];__smk.stop();await W(500);
        /* the start of the Quran was shown: the hizb note of the pages below is seen once more now, not in a later check */
        __smk.goTo(51);await W(2500);document.getElementById("toast").classList.remove("on");__smk.playFrom(window.__id0);await W(2000);return out});
      ok(r[0]>=7&&r[1]&&r[3],`${name}: back from the background, the page shows the ayah being recited and follows (${r})`)}
    /* the system pausing the player (headphones unplugged, a call) pauses the app too */
    {const r=await p.evaluate(async()=>{window.__L.Audiohalt&&window.__L.Audiohalt({reason:3});await new Promise(z=>setTimeout(z,300));const off=!__smk.P().on;__smk.setPlaying(true);await new Promise(z=>setTimeout(z,800));return [off,__smk.P().on&&!__smk.AU.paused]});
      ok(r[0]&&r[1],`${name}: a system pause pauses the app, and play resumes (${r})`)}
    await p.evaluate(()=>document.getElementById("pRep").click());await p.waitForTimeout(700);await lay(p,`${name}: repeat panel`,["repBox"]);
    /* tapping an ayah sets the range end; tapping before "from" keeps the range within 300 */
    {const r=await p.evaluate(async()=>{const S=__smk.SST[2];const tap=async id=>{const w=[...document.querySelectorAll('#book .pg [data-a="'+id+'"]')].map(e=>e.getBoundingClientRect()).find(q=>{if(!(q.width&&q.top>0&&q.bottom<innerHeight))return false;const h=document.elementFromPoint(q.left+q.width/2,q.top+q.height/2);return h&&h.closest("#book")});
        if(!w)return false;const o={bubbles:true,clientX:w.left+w.width/2,clientY:w.top+w.height/2,pointerId:9,isPrimary:true};document.elementFromPoint(o.clientX,o.clientY).dispatchEvent(new PointerEvent("pointerdown",o));await new Promise(z=>setTimeout(z,150));return true};
      const t=await tap(S+6),to=document.getElementById("rbToN").value,open=!document.getElementById("repBox").hidden;return {t,to,open}});
      ok(r.t&&r.open&&/٧/.test(r.to),`${name}: tapping an ayah sets the repeat end (${r.to})`)}
    /* the ayah numbers can be typed (number keyboard): Arabic-Indic or Latin digits, checked against the surah's ayah count */
    {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z)),f=document.getElementById("rbFromN"),t=document.getElementById("rbToN");
        const set=async(el,v)=>{el.focus();el.value=v;el.dispatchEvent(new Event("input",{bubbles:true}));el.dispatchEvent(new Event("change",{bubbles:true}));el.blur();await W(150)};
        await set(f,"٣");await set(t,"12");const a=[f.value,t.value];await set(t,"999");const b=t.value;await set(f,"20");const c=[f.value,t.value];await set(f,"3");await set(t,"7");
        return {a,b,c,im:f.inputMode+t.inputMode}});
      ok(r.im==="numericnumeric"&&r.a.join()==="٣,١٢"&&r.b==="١٢"&&r.c.join()==="٢٠,٢٠",`${name}: repeat range numbers can be typed and are checked (${JSON.stringify(r)})`)}
    await p.evaluate(()=>document.getElementById("rbX").click());await p.waitForTimeout(400);
    await p.evaluate(()=>document.getElementById("pStop").click());await p.waitForTimeout(300);
    await p.evaluate(()=>__smk.openAyah(__smk.SST[2]+3));await p.waitForTimeout(1500);await lay(p,`${name}: ayah sheet`,["sheet"]);
    ok(await p.evaluate(()=>!document.getElementById("sheet").hidden&&/الآية[ \u00a0]٤/.test(document.getElementById("shMeta").textContent)),`${name}: ayah sheet opens on the right ayah`);
    ok(await p.evaluate(()=>/الآيتين ٣–٤/.test((document.querySelector(".tfg")||{}).textContent||"")),`${name}: grouped tafsir is labelled`);
    await p.keyboard.press("Escape");await p.waitForTimeout(600);
    /* long-press on an ayah: the options bar floats on screen beside it; المزيد opens the full sheet */
    {const pt=await p.evaluate(()=>{const id=__smk.SST[2]+3;for(const e of document.querySelectorAll(`#book .pg:not(.pk) [data-a="${id}"]`)){const f=e.getBoundingClientRect(),x=f.left+f.width/2,y=f.top+f.height/2,h=document.elementFromPoint(x,y);if(f.width&&h&&h.closest&&h.closest("[data-a]")===e)return [x,y]}return null});
      ok(!!pt,`${name}: found the ayah to long-press`);
      if(pt){await p.mouse.move(pt[0],pt[1]);await p.mouse.down();await p.waitForTimeout(650);await p.mouse.up();await p.waitForTimeout(500);
        const r=await p.evaluate(()=>{const b=document.getElementById("lpBar"),q=b.getBoundingClientRect();return {open:!b.hidden&&b.classList.contains("on"),sheet:!document.getElementById("sheet").hidden,in:q.left>=0&&q.top>=0&&q.right<=innerWidth&&q.bottom<=innerHeight,ref:document.getElementById("lpRef").textContent}});
        ok(r.open&&!r.sheet&&r.in&&/٤/.test(r.ref),`${name}: long-press shows the options bar on screen (${r.ref})`);
        await p.evaluate(()=>document.querySelector('#lpBar [data-k="more"]').click());await p.waitForTimeout(800);
        ok(await p.evaluate(()=>document.getElementById("lpBar").hidden&&!document.getElementById("sheet").hidden),`${name}: المزيد opens the ayah sheet`);
        await p.keyboard.press("Escape");await p.waitForTimeout(600)}}
    /* opening an ayah that is not on screen turns to its page */
    {const r=await p.evaluate(async()=>{__smk.openAyah(__smk.SST[2]+40);await new Promise(z=>setTimeout(z,1200));return document.getElementById("wMeta").textContent+" "+document.getElementById("pnum").textContent});
      ok(/٥٥/.test(r),`${name}: ayah off screen turns to its page (${r})`);await p.keyboard.press("Escape");await p.waitForTimeout(500);
      await p.evaluate(()=>__smk.openAyah(__smk.SST[2]+3));await p.waitForTimeout(900);await p.keyboard.press("Escape");await p.waitForTimeout(600)}
    const pgT=()=>document.getElementById("wMeta").textContent+" "+document.getElementById("pnum").textContent;const pg0=await p.evaluate(pgT);await p.keyboard.press("ArrowLeft");await p.waitForTimeout(1400);
    ok(await p.evaluate(pgT)!==pg0,`${name}: page turns`);
    /* the surah name in the top bar is never cut, whatever the screen and the row of buttons */
    {const t=await p.evaluate(()=>{const b=document.getElementById("wSurah").parentNode;return {n:document.getElementById("wSurah").textContent,sw:b.scrollWidth,cw:b.clientWidth,vis:!!b.offsetParent}});
      ok(!t.vis||t.sw<=t.cw+1,`${name}: the surah name in the bar fits (${JSON.stringify(t)})`)}
    
    await p.evaluate(()=>{document.getElementById("app").classList.remove("calm");document.getElementById("fPrefs").click()});await p.waitForTimeout(500);
    for(const z of ["1","1.3"]){await p.evaluate(z=>document.querySelector(`[data-uz="${z}"]`).click(),z);await p.waitForTimeout(400);
      const r=await p.evaluate(()=>{const r=document.getElementById("prefs").getBoundingClientRect();return [r.top,r.bottom]});
      ok(r[0]>=-1&&r[1]<=vp.height+1,`${name}: settings panel on screen at text size ${z} (${r.map(Math.round)})`);await lay(p,`${name}: settings at text size ${z}`,["prefs"])}
    await p.keyboard.press("Escape");await p.evaluate(()=>{document.getElementById("easyBox").hidden=false;document.getElementById("easyY").click()});await p.waitForTimeout(700);await lay(p,`${name}: toast after "yes"`);await p.waitForTimeout(800);
    await p.evaluate(()=>{document.getElementById("app").classList.remove("calm");document.getElementById("fPrefs").click()});await p.waitForTimeout(600);await lay(p,`${name}: settings over large print`,["prefs"]);
    await p.evaluate(()=>document.getElementById("prefsX")&&document.getElementById("fPrefs").click());await p.keyboard.press("Escape");await p.waitForTimeout(400);
    /* every tab strip shows which tab is chosen: the colour editor's tabs once had no pill, so the chosen word was white on white */
    {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z));document.getElementById("app").classList.remove("calm");document.getElementById("fPrefs").click();await W(400);
        document.querySelector('.ptabs [data-pg="read"]').click();await W(200);document.getElementById("bColEd").click();await W(600);
        const t=document.getElementById("ceTabs"),pl=t.querySelector(".tpill"),sel=t.querySelector('[aria-selected="true"]');
        const ok=!!pl&&!!sel&&Math.abs(pl.getBoundingClientRect().left-sel.getBoundingClientRect().left)<3&&pl.getBoundingClientRect().width>20;
        document.dispatchEvent(new KeyboardEvent("keydown",{key:"Escape",bubbles:true}));await W(400);document.dispatchEvent(new KeyboardEvent("keydown",{key:"Escape",bubbles:true}));await W(400);return ok});
      ok(r,`${name}: the colour editor's chosen tab sits on its pill`)}
    if(name==="phone"){
      const r=await p.evaluate(()=>{const b=document.querySelector("#app>.bar").getBoundingClientRect(),f=document.querySelector(".flbar");return f&&!document.getElementById("flow").hidden?[b.bottom,f.getBoundingClientRect().top]:[1,-1]});
      ok(r[1]>=r[0]-1,`${name}: large-print toolbar starts below the top bar after "yes" (${r.map(Math.round)})`)}
    /* the visible listen button starts the recitation on this page; a removed mark can be put back */
    {await p.keyboard.press("Escape");await p.waitForTimeout(300);
      const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z));document.getElementById("fListen").click();await W(1500);const on=__smk.P().on;
        document.getElementById("pStop").click();await W(300);__smk.openAyah(__smk.SST[2]+3);await W(700);const m=document.getElementById("aMark");
        m.click();await W(100);m.click();await W(100);const removed=m.getAttribute("aria-pressed")==="false";const u=document.querySelector("#toast .tundo");u&&u.click();await W(200);
        return {on,removed,undo:!!u,back:m.getAttribute("aria-pressed")==="true"}});
      ok(r.on,`${name}: "استمع" starts the recitation`);ok(r.removed&&r.undo&&r.back,`${name}: undo puts a removed mark back ${JSON.stringify(r)}`);
      await p.evaluate(()=>{document.getElementById("aMark").click()});await p.keyboard.press("Escape");await p.waitForTimeout(500)}
    /* reciting from memory: the Android plugin's words reveal the hidden words in order */
    {await p.keyboard.press("Escape");await p.evaluate(()=>{document.getElementById("app").classList.remove("calm");document.getElementById("fPrefs").click()});await p.waitForTimeout(400);
      await p.evaluate(()=>{const b=document.getElementById("bFlow");if(b.getAttribute("aria-pressed")==="true")b.click()});await p.waitForTimeout(300);
      await p.evaluate(()=>document.getElementById("bMemo").click());await p.waitForTimeout(900);
      const r=await p.evaluate(async()=>{const nx=()=>document.querySelector("#book .pg .nx");const a=nx();if(!a)return {err:"no cursor"};
        document.getElementById("mMic").click();await new Promise(z=>setTimeout(z,200));
        const t=a.textContent+" "+(a.nextElementSibling&&a.nextElementSibling.nextElementSibling?a.nextElementSibling.nextElementSibling.textContent:"");
        window.__L.Speechheard&&window.__L.Speechheard({text:t,final:true});await new Promise(z=>setTimeout(z,300));
        return {on:document.getElementById("mMic").classList.contains("on"),moved:nx()!==a,shown:!a.classList.contains("hid")}});
      ok(r.on&&r.moved&&r.shown,`${name}: reciting by voice reveals the words heard ${JSON.stringify(r)}`)}
    /* the recogniser's plain spelling, a lost first word and the ayah-end marker in between still carry the
       cursor through two whole ayat, without marking anything wrong */
    {const r=await p.evaluate(async()=>{const nx=()=>document.querySelector("#book .pg .nx");const a0=nx();if(!a0)return {err:"no cursor"};
        const id=+a0.dataset.a,pg=a0.closest(".pg");const plain=t=>t.replace(/[\u064B-\u065F\u06D6-\u06ED\u08F0-\u08F2\u0640]/g,"").replace(/\u0670/g,"ا").replace(/ٱ/g,"ا");
        const ws=[...pg.querySelectorAll(".lb [data-a][data-w]")].filter(w=>+w.dataset.a===id||+w.dataset.a===id+1).map(w=>plain(w.textContent));
        window.__L.Speechheard({text:ws.slice(1).join(" "),final:true,alts:["كلام لا علاقة له",ws.slice(1).join(" ")]});await new Promise(z=>setTimeout(z,300));
        const n=nx();return {from:id,to:n?+n.dataset.a:0,red:document.querySelectorAll("#book .pg .err").length}});
      ok(r.to>r.from+1&&!r.red,`${name}: voice follows plain spelling past a lost word and an ayah end ${JSON.stringify(r)}`)}
    /* follow-along recitation: the text stays on the page, recited words take the colour, the word due sits in the
       pill, and reciting the whole page turns to the next one */
    {await p.keyboard.press("Escape");await p.waitForTimeout(400);
      await p.evaluate(()=>{document.getElementById("app").classList.remove("calm");document.getElementById("fPrefs").click()});await p.waitForTimeout(400);
      await p.evaluate(()=>__smk.followTile());await p.waitForTimeout(900);
      const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z)),app=document.getElementById("app"),c0=+localStorage.getItem("mushaf.last");
        const nx=()=>document.querySelector("#book .pg .nx");const a=nx();if(!a)return {err:"no cursor"};
        const faint=getComputedStyle(a.nextElementSibling.nextElementSibling).color,pg=a.closest(".pg");
        const plain=t=>t.replace(/[\u064B-\u065F\u06D6-\u06ED\u08F0-\u08F2\u0640]/g,"").replace(/\u0670/g,"ا").replace(/ٱ/g,"ا");
        const all=[...pg.querySelectorAll(".lb [data-a][data-w]")].map(w=>plain(w.textContent));
        window.__L.Speechheard({text:all.slice(0,6).join(" "),final:true});await W(300);
        const moved=nx()!==a,col=getComputedStyle(a).color;
        /* the word being said lights up from the partial text, before the phrase ends; the pill glides to it */
        const b0=nx();window.__L.Speechheard({text:plain(b0.textContent),final:false});await W(150);
        const instant=nx()!==b0&&!b0.classList.contains("hid"),pill=document.getElementById("flPill"),pillOn=!!pill&&!pill.hidden&&pill.parentNode===nx().closest(".pg");
        window.__L.Speechheard({text:plain(b0.textContent),final:true});await W(100);
        for(let i=6;i<all.length;i+=8){window.__L.Speechheard({text:all.slice(i,i+8).join(" "),final:true});await W(60)}
        /* a spread: the second page follows the first */
        await W(200);{const n2=nx(),p2=n2&&n2.closest(".pg");if(p2&&p2!==pg&&+localStorage.getItem("mushaf.last")===c0){const ws=[...p2.querySelectorAll(".lb [data-a][data-w]")].map(w=>plain(w.textContent));
          for(let i=0;i<ws.length;i+=8){window.__L.Speechheard({text:ws.slice(i,i+8).join(" "),final:true});await W(60)}}}
        await W(2600);
        return {on:app.classList.contains("follow")&&document.getElementById("mMic").classList.contains("on"),faint,col,moved,instant,pillOn,from:c0,to:+localStorage.getItem("mushaf.last"),still:app.classList.contains("follow")}});
      ok(r.instant&&r.pillOn,`${name}: follow-along lights the word as it is said and the pill moves to the next ${JSON.stringify(r)}`);
      ok(r.on&&r.moved&&r.faint!=="rgba(0, 0, 0, 0)"&&r.col!==r.faint,`${name}: follow-along shows the text and colours the words recited ${JSON.stringify(r)}`);
      ok(r.to>r.from&&r.still,`${name}: reciting the whole page turns to the next and keeps following ${JSON.stringify(r)}`);
      await p.keyboard.press("Escape");await p.waitForTimeout(400);
      ok(await p.evaluate(()=>!document.getElementById("app").classList.contains("follow")&&!document.querySelector("#book .hid")),`${name}: leaving follow-along clears the page`)}
    /* follow-along in large text: the words flow large, copy the page's state as they are recited, the lens sits on the
       word due; back returns to the page still following, and the page is not drawn underneath meanwhile */
    {await p.evaluate(()=>{document.getElementById("app").classList.remove("calm");document.getElementById("fPrefs").click()});await p.waitForTimeout(400);
      await p.evaluate(()=>__smk.followTile());await p.waitForTimeout(900);
      await p.evaluate(()=>document.getElementById("mBig").click());await p.waitForTimeout(900);
      const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z)),plain=t=>t.replace(/[ً-ٟۖ-ࣰۭ-ࣲـ]/g,"").replace(/ٰ/g,"ا").replace(/ٱ/g,"ا");
        const big=document.getElementById("rcBig"),on=!big.hidden&&big.getBoundingClientRect().height>0,under=getComputedStyle(document.getElementById("bookwrap")).visibility;
        const ws=[...document.querySelectorAll("#rcTx .w.hid")].map(x=>plain(x.textContent));
        window.__L.Speechheard({text:ws.slice(0,5).join(" "),final:true});await W(500);
        const lit=document.querySelectorAll("#rcTx .w:not(.hid)").length,nx=document.querySelector("#rcTx .w.nx"),L=document.getElementById("rcLens");
        const lr=L.getBoundingClientRect(),nr=nx&&nx.getBoundingClientRect(),lensOn=!!nr&&!L.classList.contains("off")&&Math.abs((lr.left+lr.width/2)-(nr.left+nr.width/2))<nr.width;
        const big1=nx?parseFloat(getComputedStyle(nx).fontSize):0,pg1=parseFloat(getComputedStyle(document.querySelector("#book .pg .lb [data-w]")).fontSize),same=!!nx&&[...document.querySelectorAll("#book .pg .nx")].some(w=>w.textContent===nx.textContent);
        document.dispatchEvent(new KeyboardEvent("keydown",{key:"Escape",bubbles:true}));await W(800);
        /* pages laid out while the page is scaled up (the zoom into the large text, a pinch) */
        {const bw=document.getElementById("bookwrap");bw.style.transform="scale(3.8)";dispatchEvent(new Event("resize"));await W(1500);bw.style.transform=""}
        return {on,under,lit,same,lensOn,bigger:big1>pg1*1.3,back:big.hidden&&document.getElementById("app").classList.contains("follow"),seen:getComputedStyle(document.getElementById("bookwrap")).visibility,
          narrow:[...document.querySelectorAll("#book .pg .lb")].filter(l=>parseFloat(l.style.getPropertyValue("--fx")||"1")<.9).length}});
      ok(r.on&&r.under==="hidden"&&r.lit>=4&&r.same&&r.lensOn&&r.bigger,`${name}: follow-along in large text copies the recited words and the lens sits on the word due ${JSON.stringify(r)}`);
      ok(r.back&&r.seen==="visible",`${name}: back from the large text returns to the page, still following ${JSON.stringify(r)}`);
      ok(r.narrow===0,`${name}: pages laid out while the page grew into the large text keep full-width lines (a page fitted while scaled up once came back a quarter wide) ${JSON.stringify(r)}`);
      await p.evaluate(()=>localStorage.setItem("mushaf.rcBig","0"));await p.keyboard.press("Escape");await p.waitForTimeout(400)}
    /* «وضع التلاوة»: a screen of its own. The tile opens its home (nothing of the mushaf shows), a surah begins the
       recitation there, follow fills the large words with the voice, a word said as another brings the mistake card, ×
       leads back to the home, and × there gives the mushaf back on the page it was left on */
    {const last0=await p.evaluate(()=>localStorage.getItem("mushaf.last"));
      await p.evaluate(()=>{document.getElementById("app").classList.remove("calm");document.getElementById("fPrefs").click()});await p.waitForTimeout(400);
      await p.evaluate(()=>document.getElementById("bFollow").click());await p.waitForTimeout(900);
      const vis=id=>{const e=document.getElementById(id);if(!e||e.hidden)return false;const r=e.getBoundingClientRect();return r.width>0&&r.top>=-1&&r.bottom<=innerHeight+1&&getComputedStyle(e).visibility!=="hidden"};
      const r0=await p.evaluate(v=>{const vis=eval(v);return {home:vis("rmHm"),dock:vis("rmDock"),surahs:document.querySelectorAll("#rmSl button").length,page:getComputedStyle(document.getElementById("bookwrap")).visibility,bar:getComputedStyle(document.querySelector("#app>.bar")).visibility}},vis.toString());
      ok(r0.home&&!r0.dock&&r0.surahs===114&&r0.page==="hidden"&&r0.bar==="hidden",`${name}: «وضع التلاوة» opens a home of its own, without the mushaf ${JSON.stringify(r0)}`);
      await lay(p,`${name}: recitation home`);
      const f=await p.evaluate(()=>{const q=document.getElementById("rmQ"),n=v=>{q.value=v;q.dispatchEvent(new Event("input"));return [...document.querySelectorAll("#rmSl b")].map(b=>b.textContent)};const r={name:n("الكهف"),num:n("٣٦")};r.ta=n("سورة البقره");r.no=n("ققق").length===0&&!!document.getElementById("rmNo").textContent;n("");return r});
      ok(f.name.length===1&&f.num.length===1&&f.num[0].includes("يس")&&f.ta.length===1&&f.no,`${name}: the recitation home finds a surah by name and by number ${JSON.stringify(f)}`);
      await p.evaluate(()=>document.querySelector('#rmSl [data-s="54"]').click());await p.waitForTimeout(1600);
      const md=await p.evaluate(()=>["يَٰٓأَيُّهَا","أُو۟لَٰٓئِكَ","قَالُوٓا۟","يسٓ","الٓمٓ","ٱلضَّآلِّينَ","جَآءَ"/* the mushaf never uses the composed U+0622 */].map(w=>(__smk.rmMaddKind(w.replace(/\u0622/g,"\u0627\u0653"))||{}).t).join());
      ok(md==="مدّ منفصل,مدّ متّصل,مدّ منفصل,مدّ لازم,مدّ لازم,مدّ لازم,مدّ متّصل",`${name}: each madd is called by its right name ${md}`);
      const g=await p.evaluate(()=>({on:document.getElementById("app").classList.contains("follow"),big:!document.getElementById("rcBig").hidden,sub:document.getElementById("rmSub").textContent,last:localStorage.getItem("mushaf.last")}));
      ok(g.on&&g.big&&g.sub.includes("الرحمن")&&g.last===last0,`${name}: a surah chosen there begins at its first ayah and leaves the mushaf's own place alone ${JSON.stringify(g)}`);
      /* Mn 2026-12-28: the recitation shows the whole page, between the header and the dock, and the header's button grows it into the large text */
      {const v=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z)),T=document.getElementById("rmTop").getBoundingClientRect(),D=document.getElementById("rmDock").getBoundingClientRect(),
          ps=[...document.querySelectorAll("#book .pg")].filter(e=>e.getClientRects().length&&e.getBoundingClientRect().width>0),cs=id=>getComputedStyle(document.getElementById(id)).visibility,
          o={page:cs("bookwrap"),big:cs("rcBig"),fit:ps.length>0&&ps.every(e=>{const r=e.getBoundingClientRect();return r.top>=T.bottom-1&&r.bottom<=D.top+1})};
        document.getElementById("rmPgB").click();await W(900);o.page2=cs("bookwrap");o.big2=cs("rcBig");document.getElementById("rmPgB").click();await W(1000);o.page3=cs("bookwrap");o.big3=cs("rcBig");o.pairs=__smk.rc().pairs.length;return o});
        ok(v.page==="visible"&&v.big==="hidden"&&v.fit&&v.page2==="hidden"&&v.big2==="visible"&&v.page3==="visible"&&v.big3==="hidden"&&v.pairs>0,`${name}: the recitation shows the whole page between its header and dock, and its button switches to the large text and back ${JSON.stringify(v)}`)}
      const r=await p.evaluate(async v=>{const vis=eval(v),W=z=>new Promise(r=>setTimeout(r,z));__smk.rmStart("follow");await W(300);
        const F={"أ":"ا","إ":"ا","آ":"ا","ٱ":"ا","ى":"ي","ئ":"ي","ؤ":"و","ة":"ه"},L="ءابتثجحخدذرزسشصضطظعغفقكلمنهوي",bare=t=>[...t].map(c=>F[c]||c).filter(c=>L.includes(c)).join("");
        const RC=__smk.rc(),src=()=>{const c=RC.pairs.find(x=>x[1]===RC.cur);return c&&c[0]};const a=src();if(!a)return {err:"no cursor"};
        const ws=[...a.closest(".pg").querySelectorAll(".lb [data-a][data-w]")],i0=ws.indexOf(a);
        window.__L.Speechheard({text:ws.slice(i0,i0+4).map(w=>bare(w.textContent)).join(" "),final:true,engine:"q"});await W(300);
        const moved=ws.indexOf(src())-i0,inked=RC.pairs.filter(x=>x[0]===ws[i0])[0][1].className.indexOf("hid")<0;
        const i1=ws.indexOf(src()),swap=bare(ws[i1].textContent)==="السماء"?"الارض":"السماء";
        window.__L.Speechheard({text:[swap,...ws.slice(i1+1,i1+4).map(w=>bare(w.textContent))].join(" "),final:true,engine:"q"});await W(400);
        const card=vis("rmCard")&&!!document.querySelector("#rmCard [data-do]"),dock=vis("rmDock"),home0=vis("rmHm");
        document.getElementById("rmX").click();await W(900);const home=vis("rmHm");
        {const q=document.getElementById("quiz");if(!q.hidden){const d=document.getElementById("ssDone");if(d)d.click();await W(500)}}
        document.dispatchEvent(new KeyboardEvent("keydown",{key:"Escape",bubbles:true,cancelable:true}));await W(500);
        return {moved,inked,card,dock,home0,home,last:localStorage.getItem("mushaf.last"),page:getComputedStyle(document.getElementById("bookwrap")).visibility,gone:document.getElementById("rm").hidden&&!document.getElementById("app").classList.contains("rm")}},vis.toString());
      ok(r.moved>=3&&r.inked&&r.dock&&!r.home0&&r.card&&r.home&&r.gone&&r.page==="visible"&&r.last===last0,`${name}: on the recitation screen the large words fill with the voice, a slip brings its card, × leads to its home and back gives the mushaf its page ${JSON.stringify(r)}`);
      await p.evaluate(()=>{const q=document.getElementById("quiz");if(q&&!q.hidden)document.getElementById("ssDone")&&document.getElementById("ssDone").click()});await p.waitForTimeout(400)}
    /* the app's own Quran recogniser: bare Uthmani letters, a lit word from the partial, whole words in each final */
    {await p.evaluate(()=>{document.getElementById("app").classList.remove("calm");document.getElementById("fPrefs").click()});await p.waitForTimeout(400);
      await p.evaluate(()=>__smk.followTile());await p.waitForTimeout(900);
      const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z)),nx=()=>{const l=+localStorage.getItem("mushaf.last");return document.querySelector(`#book .pg[data-p="${l}"] .nx,#book .pg[data-p="${l+1}"] .nx`)};
        const F={"أ":"ا","إ":"ا","آ":"ا","ٱ":"ا","ى":"ي","ئ":"ي","ؤ":"و","ة":"ه"},L="ءابتثجحخدذرزسشصضطظعغفقكلمنهوي";
        const bare=t=>[...t].map(c=>F[c]||c).filter(c=>L.includes(c)).join("");
        const a=nx();if(!a)return {err:"no cursor"};const pg=a.closest(".pg"),ws=[...pg.querySelectorAll(".lb [data-a][data-w]")];const i0=ws.indexOf(a);
        window.__L.Speechheard({text:bare(ws[i0].textContent),final:false,engine:"q"});await W(150);const lit=!ws[i0].classList.contains("hid");
        window.__L.Speechheard({text:ws.slice(i0,i0+5).map(w=>bare(w.textContent)).join(" "),final:true,engine:"q"});await W(200);
        const moved=ws.indexOf(nx())-i0;
        /* the reader goes back over the words just read: nothing moves */
        window.__L.Speechheard({text:ws.slice(i0+1,i0+4).map(w=>bare(w.textContent)).join(" "),final:true,engine:"q"});await W(150);const back=ws.indexOf(nx())-i0;
        /* the recogniser lost ten words: the next ones heard are found further on and followed from there */
        window.__L.Speechheard({text:ws.slice(i0+15,i0+18).map(w=>bare(w.textContent)).join(" "),final:true,engine:"q"});await W(150);const gap=ws.indexOf(nx())-i0;
        /* a slip: another word of the Quran said in the place of the one due, then the reading goes on: that word turns
           red and the follow-along stops, two words back; words read past it move nothing; read again from there, right, it goes on */
        const i1=ws.indexOf(nx()),swap=bare(ws[i1].textContent)==="السماء"?"الارض":"السماء";const red0=document.querySelectorAll("#book .pg .err").length;
        window.__L.Speechheard({text:[swap,...ws.slice(i1+1,i1+4).map(w=>bare(w.textContent))].join(" "),final:true,engine:"q"});await W(150);
        const slipRed=ws[i1].classList.contains("err")&&document.querySelectorAll("#book .pg .err").length===red0+1,after=ws.indexOf(nx())-i1;
        window.__L.Speechheard({text:ws.slice(i1+4,i1+6).map(w=>bare(w.textContent)).join(" "),final:true,engine:"q"});await W(150);const still=ws.indexOf(nx())-i1;
        const msg=document.getElementById("mSub").textContent;
        window.__L.Speechheard({text:ws.slice(i1-2,i1+2).map(w=>bare(w.textContent)).join(" "),final:true,engine:"q"});await W(150);
        const again=ws.indexOf(nx())-i1,fixed=!ws[i1].classList.contains("err")&&ws[i1].classList.contains("fx");
        /* vowels: after a phrase the vowel model's script is lined up with how the lit words must sound; an exact
           reading turns nothing red, a kasra heard in the place of a fatha turns its word red */
        await window.__smk.hphGet();const vw=async(seq,swap)=>{const i2=ws.indexOf(nx()),four=ws.slice(i2,i2+4);
          window.__L.Speechheard({text:four.map(w=>bare(w.textContent)).join(" "),final:true,engine:"q"});await W(100);window.__L.Speechphrase({seq});
          const parts=four.map(el=>window.__smk.wordSound(el)||[]);let done=false;
          if(swap)parts[1]=parts[1].map(c=>!done&&"\u064E\u064F\u0650".includes(c)?(done=true,c==="\u0650"?"\u064E":"\u0650"):c);
          const sym=parts.flat();window.__L.Speechvowels({seq,sym,prob:sym.map(()=>1)});await W(200);
          return {sounds:parts.map(p=>p.length).join(","),red:four.map(el=>el.classList.contains("vw")?1:0).join(""),err:four.map(el=>el.classList.contains("err")?1:0).join("")}};
        const vOk=await vw(1,false),vBad=await vw(2,true);
        /* the same four words read again with every vowel right: the red goes (a thin line stays) */
        const vFix=await(async()=>{const i2=ws.indexOf(nx()),four=ws.slice(i2-4,i2);
          window.__L.Speechheard({text:four.map(w=>bare(w.textContent)).join(" "),final:true,engine:"q"});await W(100);window.__L.Speechphrase({seq:3});
          const sym=four.map(el=>window.__smk.wordSound(el)||[]).flat();window.__L.Speechvowels({seq:3,sym,prob:sym.map(()=>1)});await W(200);
          return {moved:ws.indexOf(nx())-i2,red:four.map(el=>el.classList.contains("err")?1:0).join(""),vw:four.map(el=>el.classList.contains("vw")?1:0).join("")}})();
        /* a wrong word alone: the word due turns red at once and the follow-along waits on it; said right, it goes on */
        const hold=await(async()=>{const i3=ws.indexOf(nx()),swap=bare(ws[i3].textContent)==="السماء"?"الارض":"السماء";
          window.__L.Speechheard({text:swap,final:true,engine:"q"});await W(150);const red=ws[i3].classList.contains("err"),wait=ws.indexOf(nx())-i3;
          /* read on past it, without going back, for three words: the follow-along goes on from there, the word stays red */
          window.__L.Speechheard({text:ws.slice(i3+1,i3+3).map(w=>bare(w.textContent)).join(" "),final:true,engine:"q"});await W(100);const held=ws.indexOf(nx())-i3;
          window.__L.Speechheard({text:ws.slice(i3+3,i3+5).map(w=>bare(w.textContent)).join(" "),final:true,engine:"q"});await W(150);const past=ws.indexOf(nx())-i3,kept=ws[i3].classList.contains("err");
          return {red,wait,held,past,kept}})();
        const hold2=await(async()=>{const i3=ws.indexOf(nx()),swap=bare(ws[i3].textContent)==="السماء"?"الارض":"السماء";
          window.__L.Speechheard({text:swap,final:true,engine:"q"});await W(150);const red=ws[i3].classList.contains("err"),wait=ws.indexOf(nx())-i3;
          window.__L.Speechheard({text:ws.slice(i3-2,i3).map(w=>bare(w.textContent)).join(" "),final:true,engine:"q"});await W(150);
          window.__L.Speechheard({text:bare(ws[i3].textContent),final:false,engine:"q"});await W(150);
          return {red,wait,on:ws.indexOf(nx())-i3,cleared:!ws[i3].classList.contains("err"),fx:ws[i3].classList.contains("fx")}})();
        return {lit,moved,back,gap,slipRed,after,still,msg,again,fixed,red0,vOk,vBad,vFix,hold,hold2,red:document.querySelectorAll("#book .pg .err").length,sample:bare(ws[i0+1].textContent)}});
      ok(r.lit&&r.moved===5&&!r.red0,`${name}: the Quran recogniser's letters follow the page word by word ${JSON.stringify(r)}`);
      ok(r.slipRed&&r.after===-2&&r.still===-2&&/الحمراء/.test(r.msg),`${name}: following along, a word said wrong turns red and the follow-along stops two words back ${JSON.stringify(r)}`);
      ok(r.again===2&&r.fixed,`${name}: following along, read again from there with the word right, the follow-along goes on ${JSON.stringify(r)}`);
      ok(r.vOk&&r.vOk.red==="0000"&&r.vBad&&r.vBad.red==="0100"&&r.vBad.err==="0000"&&!/(^|,)0(,|$)/.test(r.vOk.sounds),`${name}: following along, a vowel heard otherwise gets a soft line (never red) and an exact reading nothing ${JSON.stringify({vOk:r.vOk,vBad:r.vBad})}`);
      ok(r.vFix&&r.vFix.moved===0&&r.vFix.red==="0000"&&r.vFix.vw==="0000",`${name}: following along, a vowel heard otherwise and then read again right loses its line ${JSON.stringify(r.vFix)}`);
      ok(r.hold&&r.hold.red&&r.hold.wait===-2&&r.hold.held===-2&&r.hold.past===5&&r.hold.kept,`${name}: following along, reading on three words past a red word goes on from there, the word stays red ${JSON.stringify(r.hold)}`);
      ok(r.hold2&&r.hold2.red&&r.hold2.wait===-2&&r.hold2.on===1&&r.hold2.cleared&&r.hold2.fx,`${name}: following along, a word said wrong waits in red until it is said right ${JSON.stringify(r.hold2)}`);
      ok(r.back===5&&r.gap===18,`${name}: following along, a repeated stretch moves nothing and a lost stretch is caught up ${JSON.stringify(r)}`);
      /* the recogniser lines the page's words up itself ("=" finals): the page's words as they are move the follow-along;
         "?word" shows it with no mark (not heard clearly, no mistake); "!heard", a word of the Quran unlike the one due, turns
         it red two words back, and read again right it goes on; a scrap in its place is no slip; the whole phrase at a
         pause ("#") catches a slip that lined up letter by letter (المفسدين for المفسدون) */
      {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z)),nx=()=>{const l=+localStorage.getItem("mushaf.last");return document.querySelector(`#book .pg[data-p="${l}"] .nx,#book .pg[data-p="${l+1}"] .nx`)};
        const H=(t,f=true)=>window.__L.Speechheard({text:t,final:f,engine:"q"}),M=el=>__smk.mk(el.textContent);
        const a=nx();if(!a)return {err:"no cursor"};const ws=[...a.closest(".pg").querySelectorAll(".lb [data-a][data-w]")],i0=ws.indexOf(a),at=()=>ws.indexOf(nx())-i0;
        H("="+ws.slice(i0,i0+3).map(M).join(" "));await W(150);const m3=at();
        const long=M(ws[i0+3]).length>3;H("=?"+M(ws[i0+3])+" "+M(ws[i0+4]));await W(150);const m5=at(),uns=ws[i0+3].classList.contains("uns")===long&&getComputedStyle(ws[i0+3]).backgroundImage==="none"&&getComputedStyle(ws[i0+3]).backgroundColor.replace(/\s/g,"").match(/rgba\(\d+,\d+,\d+,0\)|transparent/)!=null;
        H("=!زززز");await W(150);const scrap=at(),scrapRed=ws[i0+5].classList.contains("err");
        const i1=ws.indexOf(nx()),swap=M(ws[i1])==="السماء"?"الارض":"السماء";H("=!"+swap);await W(150);
        const red=ws[i1].classList.contains("err"),back=ws.indexOf(nx())-i1;
        H("="+ws.slice(i1-2,i1+1).map(M).join(" "));await W(150);const on=ws.indexOf(nx())-i1,fixed=!ws[i1].classList.contains("err")&&ws[i1].classList.contains("fx");
        /* a word lined up and taken as said right; the phrase heard as a whole says a word of the Quran close to it */
        let ph=null;{const j=ws.indexOf(nx()),sw=t=>/ون$/.test(t)?t.slice(0,-2)+"ين":/ين$/.test(t)?t.slice(0,-2)+"ون":"",c=ws.slice(j,j+60).findIndex(el=>{const t=M(el);return t.length>=5&&__smk.qx(sw(t))});
          if(c>=0){const k=j+c;H("="+ws.slice(j,k+1).map(M).join(" "));await W(150);const t=M(ws[k]);H("#"+[...ws.slice(Math.max(j,k-2),k).map(M),sw(t)].join(" "));await W(150);
            ph={red:ws[k].classList.contains("err"),back:ws.indexOf(nx())-k}}}
        /* "not a mistake" on the chip: the red goes, the page goes on from the word, and the word is remembered */
        const longDue=async()=>{for(let g=0;g<6&&M(nx()).length<3;g++){H("="+M(nx()));await W(120)}};
        let no=null;{const L0=__smk.LS();L0.hold=null;await longDue();const i2=ws.indexOf(nx()),sw2=M(ws[i2])==="الجبال"?"النهار":"الجبال";H("=!"+sw2);await W(150);const red2=ws[i2].classList.contains("err"),b=document.querySelector("#flHear .fh-no");
          const shown=!!b&&!b.hidden;b&&b.click();await W(150);no={red2,shown,gone:!ws[i2].classList.contains("err"),on:ws.indexOf(nx())-i2,kept:(localStorage.getItem("mushaf.notErr")||"").includes(ws[i2].dataset.a+":")}}
        /* "don't go on until it is fixed" off: the word turns red and the follow-along goes on past it */
        let go=null;{localStorage.setItem("mushaf.errStop","0");await longDue();const i2=ws.indexOf(nx()),sw2=M(ws[i2])==="الشمس"?"القمر":"الشمس";H("=!"+sw2);await W(150);
          go={red:ws[i2].classList.contains("err"),on:ws.indexOf(nx())-i2,hold:!!__smk.LS().hold};localStorage.removeItem("mushaf.errStop")}
        const log=Object.keys(JSON.parse(localStorage.getItem("mushaf.errLog")||"{}")).length;
        __smk.LS().al=false;
        return {m3,m5,uns,scrap,scrapRed,red,back,on,fixed,ph,no,go,log}});
      ok(r.m3===3&&r.m5===5&&r.uns,`${name}: following along, the words the recogniser lined up move the follow-along, one not heard clearly carries no mark (no orange line: it is not a mistake) ${JSON.stringify(r)}`);
      ok(r.scrap===6&&!r.scrapRed&&r.red&&r.back===-2&&r.on===1&&r.fixed,`${name}: following along, a word of the Quran heard in the place of the one due turns it red two words back, a scrap does not ${JSON.stringify(r)}`);
      ok(r.no&&r.no.red2&&r.no.shown&&r.no.gone&&r.no.on===1&&r.no.kept,`${name}: following along, «ليس خطأً» takes the red away and goes on from the word ${JSON.stringify(r.no)}`);
      ok(r.go&&r.go.red&&r.go.on===1&&!r.go.hold,`${name}: following along, with stopping on mistakes off a wrong word turns red and the follow-along goes on ${JSON.stringify(r.go)}`);
      ok(r.log>=2,`${name}: following along, the words that turned red are kept in the mistake history ${JSON.stringify({log:r.log})}`);
      ok(!r.ph||(r.ph.red&&r.ph.back===-2),`${name}: following along, the whole phrase heard at a pause catches a slip that lined up ${JSON.stringify(r.ph)}`);}
      /* the recogniser weighs the whole phrase at the reader's pause: "+n:word" takes the orange line off a word that fits
         after all, "^n:word:heard" turns the word n words back red (a word of the Quran heard in its place) and goes back
         two words before it; a scrap heard there turns nothing red */
      {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z)),nx=()=>{const l=+localStorage.getItem("mushaf.last");return document.querySelector(`#book .pg[data-p="${l}"] .nx,#book .pg[data-p="${l+1}"] .nx`)};
        const H=(t,f=true)=>window.__L.Speechheard({text:t,final:f,engine:"q"}),M=el=>__smk.mk(el.textContent);__smk.LS().hold=null;
        const a=nx();if(!a)return {err:"no cursor"};const ws=[...a.closest(".pg").querySelectorAll(".lb [data-a][data-w]")],i0=ws.indexOf(a);
        let j=i0;while(j<ws.length-3&&!(M(ws[j]).length>3&&M(ws[j+1]).length>=3))j++;if(j>=ws.length-3)return {err:"no long words"};
        if(j>i0){H("="+ws.slice(i0,j).map(M).join(" "));await W(150)}
        H("=?"+M(ws[j])+" "+M(ws[j+1])+" "+M(ws[j+2]));await W(150);const unsBefore=ws[j].classList.contains("uns");
        H("=+2:"+M(ws[j]));await W(150);const unsAfter=ws[j].classList.contains("uns");
        H("=^1:"+M(ws[j+1])+":زززز");await W(150);const scrapRed=ws[j+1].classList.contains("err");
        const alt=M(ws[j+1])==="الجبال"?"النهار":"الجبال";H("=^1:"+M(ws[j+1])+":"+alt);await W(150);
        const red=ws[j+1].classList.contains("err"),back=ws.indexOf(nx())-(j+1);
        __smk.LS().hold=null;__smk.LS().al=false;return {unsBefore,unsAfter,scrapRed,red,back}});
      ok(r.unsBefore&&!r.unsAfter&&!r.scrapRed&&r.red&&r.back===-2,`${name}: following along, the phrase weighed at the pause clears an orange line and turns a word said wrong red, two words back ${JSON.stringify(r)}`);}
      /* a word said wrong offers the reader's recitation of that ayah: it plays, the ayah's words stand out, and the chip goes */
      {const h=await p.evaluate(async()=>{const W=t=>new Promise(r=>setTimeout(r,t)),c=document.getElementById("flHear");if(!c||c.hidden)return {shown:false};
          const txt=c.textContent;c.querySelector(".fh-go").click();let lit=0,stop="";for(let i=0;i<30&&!lit;i++){await W(100);lit=document.querySelectorAll("#book .hear").length}
          stop=c.textContent;c.querySelector(".fh-go").click();await W(100);const off=!document.querySelector("#book .hear");c.querySelector(".fh-x").click();
          return {shown:true,txt,lit,stop,off,gone:c.hidden}});
        ok(h.shown&&/اسمع الآية/.test(h.txt)&&h.lit>0&&/إيقاف/.test(h.stop)&&h.off&&h.gone,`${name}: following along, a word said wrong offers to hear that ayah from the reciter ${JSON.stringify(h)}`)}
      /* «اختبرني بصوتي»: a random memorised spot opens in follow-along at its ayah; recited right, a grade sheet and a kept result */
      {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z)),H=t=>window.__L.Speechheard({text:t,final:true,engine:"q"}),M=el=>__smk.mk(el.textContent);
        const m0=localStorage.getItem("mushaf.memo"),pg0=+localStorage.getItem("mushaf.last")||1;localStorage.setItem("mushaf.memo",JSON.stringify({"5":{due:0,lv:1,n:1}}));localStorage.removeItem("mushaf.spot");
        __smk.spotStart();for(let g=0;g<40&&!__smk.spot().on;g++)await W(100);const S=__smk.spot();
        const nx=document.querySelector(`#book .pg[data-p="5"] .nx`),at=nx&&+nx.dataset.a===S.a,flw=document.getElementById("app").classList.contains("follow");
        const ws=[...document.querySelectorAll(`#book .pg[data-p="5"] .lb [data-a][data-w]`)].filter(w=>+w.dataset.a>=S.a&&+w.dataset.a<=S.b);
        for(let i=0;i<ws.length;i+=3){H("="+ws.slice(i,i+3).map(M).join(" "));await W(140)}
        for(let g=0;g<30&&document.getElementById("quiz").hidden;g++)await W(100);await W(300);
        const q=document.getElementById("quiz"),txt=document.getElementById("qzBody").textContent,log=JSON.parse(localStorage.getItem("mushaf.spot")||"[]");
        const left=!document.getElementById("app").classList.contains("follow");const sheet=!q.hidden&&q.classList.contains("on");document.getElementById("qzClose").click();
        if(m0==null)localStorage.removeItem("mushaf.memo");else localStorage.setItem("mushaf.memo",m0);
        await W(400);__smk.goTo(pg0);await W(900);return {p:S.p,a:S.a,b:S.b,at,flw,n:ws.length,sheet,top:/ممتاز/.test(txt),log:log.length,r:log[0]&&log[0].r,left}});
      ok(r.p===5&&r.at&&r.flw&&r.n>0,`${name}: «اختبرني بصوتي» opens a memorised page in follow-along at a random ayah ${JSON.stringify(r)}`);
      ok(r.sheet&&r.top&&r.log===1&&r.r===0&&r.left,`${name}: «اختبرني بصوتي» recited right gives «ممتاز» and keeps the result ${JSON.stringify(r)}`);}
      /* «استمع ثم ردّد»: the reciter reads one ayah, then follow-along on that ayah alone; said right, a result of
         100٪ with «الآية التالية», which starts the next ayah the same way */
      {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z)),H=t=>window.__L.Speechheard({text:t,final:true,engine:"q"}),M=el=>__smk.mk(el.textContent);
        const pg0=+localStorage.getItem("mushaf.last")||1,id=__smk.pStart(5)+1;localStorage.removeItem("mushaf.echo");
        __smk.echoStart(id);const lis=__smk.echo().ph==="listen"&&!document.getElementById("player").hidden;
        for(let g=0;g<200&&__smk.echo().ph!=="say";g++)await W(100);
        for(let g=0;g<40&&!document.querySelector(`#book .pg[data-p="5"] .nx`);g++)await W(100);await W(300);
        const nx=document.querySelector(`#book .pg[data-p="5"] .nx`),at=!!nx&&+nx.dataset.a===id,flw=document.getElementById("app").classList.contains("follow");
        const ws=[...document.querySelectorAll(`#book .pg[data-p="5"] .lb [data-a="${id}"][data-w]`)];
        const others=[...document.querySelectorAll(`#book .pg[data-p="5"] .lb [data-a].hid`)].filter(w=>+w.dataset.a!==id).length;
        for(let i=0;i<ws.length;i+=3){H("="+ws.slice(i,i+3).map(M).join(" "));await W(140)}
        for(let g=0;g<30&&document.getElementById("quiz").hidden;g++)await W(100);await W(300);
        const q=document.getElementById("quiz"),txt=document.getElementById("qzBody").textContent,log=JSON.parse(localStorage.getItem("mushaf.echo")||"[]");
        const sheet=!q.hidden&&q.classList.contains("on"),left=!document.getElementById("app").classList.contains("follow"),page=__smk.turn.cur();
        /* «الآية التالية» starts the next ayah after a 300 ms pause; a slow CI runner can take longer, so wait for it
           (up to 4 s) before stopping, or the late start plays on into the next check */
        const nb=document.getElementById("ecNext");nb&&nb.click();let E=__smk.echo();for(let g=0;g<40&&!(E.on&&E.a===id+1);g++){await W(100);E=__smk.echo()}
        const next=E.on&&E.a===id+1&&(E.ph==="listen"||E.ph==="say");
        document.getElementById("pStop")?document.getElementById("pStop").click():null;await W(200);
        __smk.goTo(pg0);await W(900);return {lis,at,flw,n:ws.length,others,sheet,full:/١٠٠٪/.test(txt),log:log.length,r:log[0]&&log[0].r,left,page,next}});
      ok(r.lis&&r.at&&r.flw&&r.n>0&&r.others===0,`${name}: «استمع ثم ردّد» plays the ayah, then follows that ayah alone ${JSON.stringify(r)}`);
      ok(r.sheet&&r.full&&r.log===1&&r.r===0&&r.left&&r.page===5&&r.next,`${name}: «استمع ثم ردّد» said right gives 100٪, keeps the result, stays on the page, and «الآية التالية» goes on ${JSON.stringify(r)}`);}
      /* the ayah found by voice: follow-along started from the menu, words of another surah said first open the mushaf
         there and the follow-along goes on from the next word; words of the open page stop the looking */
      {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z)),H=t=>window.__L.Speechheard({text:t,final:true,engine:"q"});
        const pg0=__smk.turn.cur(),id=__smk.SST[66]+1,ws=__smk.AW[id].map(w=>__smk.mk(w));
        __smk.followTile();await W(700);const armed=__smk.find().on;
        H(ws.slice(0,3).join(" "));await W(150);H(ws.slice(3,6).join(" "));
        for(let g=0;g<40&&__smk.turn.cur()===pg0;g++)await W(100);await W(1200);
        const want=__smk.pOf(id),nx=document.querySelector(`#book .pg[data-p="${want}"] .nx`),at=nx?[+nx.dataset.a,+nx.dataset.w]:null,page=__smk.turn.cur();
        __smk.followTile();await W(400);
        __smk.goTo(pg0);await W(900);
        /* reading the open page: no jump, and the looking stops */
        __smk.followTile();await W(700);const pw=[...document.querySelectorAll(`#book .pg[data-p="${pg0}"] .lb [data-a][data-w]`)].slice(0,4).map(e=>__smk.mk(e.textContent));
        H(pw.join(" "));await W(500);const stay=__smk.turn.cur()===pg0,off=!__smk.find().on;
        __smk.followTile();await W(400);
        return {armed,page,want,at,id,stay,off}});
      ok(r.armed&&(r.page===r.want||r.page+1===r.want)&&r.at&&r.at[0]===r.id&&r.at[1]===6,`${name}: follow-along finds the ayah from the voice and goes on from the next word ${JSON.stringify(r)}`);
      ok(r.stay&&r.off,`${name}: reading the open page stays there and stops looking elsewhere ${JSON.stringify(r)}`);}
      /* «دقّة تلاوتي»: words recited while following are counted per surah and day, and the memorise tab draws them;
         «كلمة اليوم» on the today card opens the word with its meaning and «عرفتها» keeps it; a madd held short
         (the recogniser's word durations) gets an orange line, never a red word */
      {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z)),H=(t,f=true)=>window.__L.Speechheard({text:t,final:f,engine:"q"}),M=el=>__smk.mk(el.textContent);
        const pg0=__smk.turn.cur();localStorage.removeItem("mushaf.acc");localStorage.removeItem("mushaf.wkn");
        __smk.goTo(3);await W(900);__smk.setFollow(true);await W(500);
        const ws=[...document.querySelectorAll('#book .pg[data-p="3"] .lb [data-a][data-w]')].slice(0,9);
        H("="+ws.slice(0,3).map(M).join(" "));await W(200);H("="+ws.slice(3,9).map(M).join(" "));await W(400);
        const A=JSON.parse(localStorage.getItem("mushaf.acc")||"{}"),acc=A[2]?Object.values(A[2])[0]:null;
        /* durations: a madd word (with ٓ) said as fast as the others */
        const md=[...document.querySelectorAll('#book .pg[data-p="3"] .lb [data-a][data-w]')].slice(0,40).filter(w=>!w.classList.contains("hid"));
        const sh=[...document.querySelectorAll('#book .pg[data-p="3"] .lb [data-a][data-w]')];const mi=sh.findIndex(w=>/\u0653/.test(w.textContent));
        let madd=null;const shown=sh.filter(w=>!w.classList.contains("hid")).length;if(mi>=3&&mi+1<shown){const take=sh.slice(mi-3,mi+2);
          const D=take.slice(0,-1).map((w,i)=>`%${shown-1-(mi-3+i)}:${M(w)}:${M(w).length*90}`);H("="+D.join(" "));await W(300);
          madd={cls:sh[mi].classList.contains("msh"),red:document.querySelectorAll("#book .err").length,others:take.filter((w,i)=>i!==3&&w.classList.contains("msh")).length}}
        __smk.setFollow(false);await W(300);
        /* the memorise tab shows the surah's line */
        localStorage.setItem("mushaf.memo",JSON.stringify({"5":{due:0,lv:1,n:1}}));
        const tab=await (async()=>{__smk.openIndex();await W(600);document.getElementById("t-r").click();await W(500);
          const g=[...document.querySelectorAll(".grp")].some(x=>/دقّة تلاوتي/.test(x.textContent)),sp=!!document.querySelector(".acc-sp");return {g,sp}})();
        localStorage.removeItem("mushaf.memo");document.dispatchEvent(new KeyboardEvent("keydown",{key:"Escape"}));await W(400);
        /* word of the day */
        document.getElementById("bToday").click();await W(1500);const cw=document.getElementById("cWd"),card=!cw.hidden&&/كلمة اليوم/.test(cw.textContent);
        cw.click();await W(900);const q=document.getElementById("quiz"),sheet=!q.hidden&&!!document.getElementById("wdKn");
        document.getElementById("wdKn")&&document.getElementById("wdKn").click();await W(500);const kn=JSON.parse(localStorage.getItem("mushaf.wkn")||"[]").length;
        __smk.goTo(pg0);await W(900);
        return {acc,madd,tab,card,sheet,kn}});
      ok(r.acc&&r.acc[0]>=8&&r.acc[1]===0&&r.tab.g&&r.tab.sp,`${name}: «دقّة تلاوتي» counts the words recited per surah and shows the surah's line ${JSON.stringify(r)}`);
      ok(r.madd&&r.madd.cls&&r.madd.red===0&&r.madd.others===0,`${name}: a madd held as short as the other words gets the orange line, and nothing turns red ${JSON.stringify(r)}`);
      ok(r.card&&r.sheet&&r.kn===1,`${name}: «كلمة اليوم» shows on the today card, opens with its meaning, and «عرفتها» keeps it ${JSON.stringify(r)}`);}
      /* page strength, a peek that counts as a mistake, the wird that ends on a quarter of a hizb */
      {const r=await p.evaluate(async()=>{const W=z=>new Promise(r=>setTimeout(r,z)),t=__smk.today(),m0=localStorage.getItem("mushaf.memo");
        localStorage.setItem("mushaf.memo",JSON.stringify({"10":{n:5,lv:5,due:t+10},"11":{n:1,lv:0,due:t-3},"12":{n:0,lv:-1,due:t}}));const SM=__smk.pStrMap();
        if(m0==null)localStorage.removeItem("mushaf.memo");else localStorage.setItem("mushaf.memo",m0);
        const k=__smk.khToday({start:t,days:30,prog:0,mark:{d:t,at:0},mean:true}),k0=__smk.khToday({start:t,days:30,prog:0,mark:{d:t,at:0}});
        /* the wird ends on a whole page: the quarter it stops before opens that next page, so nothing is left unread */
        const meanOk=__smk.QTR.includes(k.stop)&&k.to===__smk.pOf(k.stop)-1&&__smk.pStart(__smk.pOf(k.stop))===k.stop&&Math.abs(k.to-k0.to)<=8&&!k0.stop;
        const L0=Object.keys(JSON.parse(localStorage.getItem("mushaf.errLog")||"{}")).length;
        __smk.setFollow(true);await W(400);localStorage.setItem("mushaf.flHide","0");document.getElementById("mHide").click();await W(100);
        const hideBtn=getComputedStyle(document.getElementById("mHide")).display!=="none",peekBtn=getComputedStyle(document.getElementById("mPeek")).display!=="none",cls=document.getElementById("app").classList.contains("flhide");
        const nx=document.querySelector("#book .lb [data-a].hid.nx"),col=nx?getComputedStyle(nx).color:"";
        document.getElementById("mPeek").click();await W(100);const pk=!!document.querySelector("#book .pk"),L1=Object.keys(JSON.parse(localStorage.getItem("mushaf.errLog")||"{}")).length;
        document.getElementById("mHide").click();__smk.setFollow(false);await W(200);const peekGone=getComputedStyle(document.getElementById("mPeek")).display==="none";
        return {sm:[SM[10],SM[11],SM[12]].join(""),meanOk,k:[k0.to,k.to,k.stop],hideBtn,peekBtn,cls,col,pk,log:L1-L0,peekGone,rem:__smk.khRemGet().d.length}});
      ok(r.sm==="310",`${name}: memorised pages coloured by strength (strong, weak, not reviewed) ${JSON.stringify(r)}`);
      ok(r.meanOk,`${name}: a khatma «على المعنى» ends the wird on the page before a quarter of a hizb that opens a page ${JSON.stringify(r.k)}`);
      ok(r.hideBtn&&r.peekBtn&&r.cls&&/rgba\(.*, 0\)|transparent/.test(r.col)&&r.pk&&r.log===1,`${name}: following along with the words hidden, «لمحة» shows the word and counts it as a mistake ${JSON.stringify(r)}`);
      ok(r.rem===7,`${name}: the wird reminder starts on every day of the week ${JSON.stringify(r)}`);}
      await p.keyboard.press("Escape");await p.waitForTimeout(400)}
    if(name==="phone"){/* prayer times are computed on the device: Baghdad, Ja'fari, a fixed day, in Baghdad time */
      const r=await p.evaluate(()=>{const c=new adhan.Coordinates(33.3152,44.3661),d=new Date(Date.UTC(2026,10,4,9));
        const f=t=>["fajr","sunrise","dhuhr","asr","maghrib","isha"].map(k=>t[k].toLocaleTimeString("en-GB",{timeZone:"Asia/Baghdad",hour:"2-digit",minute:"2-digit"}));
        return {m:f(new adhan.PrayerTimes(c,d,adhan.CalculationMethod.MuslimWorldLeague()))}});
      const inOrder=a=>a.every((x,i)=>!i||x>a[i-1]);
      ok(inOrder(r.m)&&r.m[0]>="04:45"&&r.m[0]<="05:15"&&r.m[4]>="16:55"&&r.m[4]<="17:20",`${name}: prayer times for Baghdad look right ${JSON.stringify(r)}`)}
    {/* المتشابهات: the switch colours the twin phrases on the open page (page 51, built next to the open page 50, holds 3:10 and 3:11 from the huffaz' list) and takes them off again */
      /* the tests before may leave the reader on another page (the recitation tests turn pages as they go): back to page 50 first */
      await p.evaluate(()=>__smk.goTo(50));await p.waitForTimeout(1200);
      await p.evaluate(()=>document.getElementById("bMut").click());await p.waitForTimeout(1800);
      const on=await p.evaluate(()=>[...new Set([...document.querySelectorAll('.pg[data-p="51"] .ms')].map(w=>+w.dataset.a))]);
      await p.evaluate(()=>document.getElementById("bMut").click());await p.waitForTimeout(800);
      const off=await p.evaluate(()=>document.querySelectorAll(".pg .ms,.pg .md,#flBody .ms,#flBody .md").length);
      ok(on.length>=2&&!off,`${name}: similar phrases coloured on the page and cleared when switched off (ayat ${on.join(",")}; ${off} left)`)}
    {/* كلمة بكلمة: from the ayah sheet, the intro, every word with its meaning card and picture, the summary with the
        whole ayah's meaning, and closing it leaves nothing drawing */
      for(let i=0;i<3;i++){await p.keyboard.press("Escape");await p.waitForTimeout(350)}
      await p.evaluate(()=>{if(document.getElementById("app").classList.contains("memo"))document.getElementById("bMemo").click()});await p.waitForTimeout(500);
      const e0=errs.length;await p.evaluate(()=>{__smk.openAyah(2)});await p.waitForTimeout(600);await p.evaluate(()=>document.getElementById("aWbw").click());await p.waitForTimeout(700);
      await p.evaluate(()=>document.getElementById("wbVis").click());
      await p.waitForFunction(()=>document.querySelector("#wbAy .wbw.on"),null,{timeout:20000}).catch(()=>{});await p.waitForTimeout(1200);
      const w=await p.evaluate(()=>({on:document.querySelector("#wbAy .wbw.on q")?.textContent||"",card:document.getElementById("wbCard").textContent,
        cv:(()=>{const c=document.getElementById("wbCv"),X=c.getContext("2d"),d=X.getImageData(0,0,c.width,c.height).data;let n=0;for(let i=3;i<d.length;i+=16)if(d[i])n++;return n})()}));
      ok(w.on.includes("حَم")&&w.card.includes("على الله")&&w.card.includes("ح م د")&&w.cv>50,`${name}: word by word shows the first word with its meaning, root and picture (${w.on}; ${w.cv} lit)`);
      for(let i=0;i<4;i++){await p.evaluate(()=>document.getElementById("wbNext").click());await p.waitForTimeout(250)}
      await p.waitForFunction(()=>(document.getElementById("wbFull")?.textContent||"").length>40,null,{timeout:15000}).catch(()=>{});
      const s=await p.evaluate(()=>({tiles:document.querySelectorAll("#wbSum .wbt").length,full:document.getElementById("wbFull")?.textContent||""}));
      ok(s.tiles===4&&s.full.length>40,`${name}: word by word ends on the summary (${s.tiles} words, ayah meaning ${s.full.length} letters)`);
      /* «اختبرني بالمعاني»: questions on the ayah's words, three choices each, a score at the end */
      await p.evaluate(()=>document.getElementById("wbQuiz").click());await p.waitForTimeout(500);
      const qz=await p.evaluate(async()=>{let n=0;for(let k=0;k<12;k++){const o=document.querySelectorAll(".wbq-o");if(!o.length)break;if(o.length!==3)return {bad:o.length};o[0].click();n++;await new Promise(r=>setTimeout(r,1500))}return {n,score:document.querySelector(".wbq-s")?.textContent||""}});
      ok(qz.n>=2&&/من/.test(qz.score),`${name}: word by word quiz asks the ayah's words and gives a score (${JSON.stringify(qz)})`);
      await p.evaluate(()=>document.getElementById("wbQzBack").click());await p.waitForTimeout(300);
      /* listening: the reciter reads, the words move with him, and he reads on into the next ayah (the screen follows) */
      await p.evaluate(()=>document.getElementById("wbAgain").click());await p.waitForTimeout(400);await p.evaluate(()=>document.getElementById("wbPlay").click());
      const seen=new Set();let nx="";for(let k=0;k<70;k++){const r=await p.evaluate(()=>[document.getElementById("wbRef").textContent,(document.querySelector("#wbAy .wbw.on")||{dataset:{}}).dataset.j]);seen.add(r[1]);if(/٣$/.test(r[0])){nx=r[0];break}await p.waitForTimeout(200)}
      ok(seen.has("3")&&seen.size>=4&&!!nx,`${name}: word by word listening moves the words with the recitation and reads on to the next ayah (${[...seen].join(",")} → ${nx})`);
      /* while the reciter reads only the word is followed: no meaning card, no picture, nothing drawn; paused, the meaning comes back */
      const lq=await p.evaluate(async()=>{const W=t=>new Promise(r=>setTimeout(r,t)),z=document.getElementById("wb"),m=document.querySelector(".wb-mid");const a={lst:z.classList.contains("lst"),mid:getComputedStyle(m).display,small:(document.querySelector("#wbAy .wbw.on small")||{}).textContent||""};
        document.getElementById("wbPlay").click();await W(1300);a.back=!z.classList.contains("lst")&&getComputedStyle(m).display!=="none"&&!!document.querySelector("#wbCard .wb-m b");
        /* paused, a tapped word only shows its meaning; the sound waits for «استماع» */
        const ws=document.querySelectorAll("#wbAy .wbw"),tj=ws.length>1?1:0;ws[tj].click();await W(900);a.tap=(document.querySelector("#wbAy .wbw.on")||{dataset:{}}).dataset.j===String(tj)&&!window.__smk.P().on&&!z.classList.contains("lst")&&!!document.querySelector("#wbCard .wb-m b");document.getElementById("wbPlay").click();await W(900);a.again=z.classList.contains("lst");return a});
      ok(lq.lst&&lq.mid==="none"&&/^[٠-٩]+$/.test(lq.small)&&lq.back&&lq.tap&&lq.again,`${name}: listening shows only the words being read, pausing brings the meaning back, a tapped word stays quiet (${JSON.stringify(lq)})`);
      await p.keyboard.press("Escape");await p.waitForTimeout(500);
      const c=await p.evaluate(()=>({hid:document.getElementById("wb").hidden,app:document.getElementById("app").hasAttribute("aria-hidden")}));
      const pl=await p.evaluate(()=>document.getElementById("player").hidden);
      ok(c.hid&&!c.app&&pl&&errs.length===e0,`${name}: word by word closes cleanly and stops its recitation ${errs.slice(e0).join(" | ")}`);
      /* its own button on the bar, like the adhkar one; a word change fades (the card goes out, then the meaning comes in word by word) */
      const bt=await p.evaluate(()=>{const az=[document.getElementById("bAz"),document.getElementById("fAz")].find(e=>e.offsetParent),b=[document.getElementById("fWbH")].find(e=>e.offsetParent);/* the Fold's thumb bar has its own button; elsewhere the top bar has none (it opens from its menu tile) */
        if(!b){if(document.getElementById("bWbH"))return "";document.getElementById("bWbw").click();return "tile "+document.documentElement.className.match(/uzL|phoneM/g)}b.click();return b.id});
      await p.waitForFunction(()=>document.querySelector("#wbAy .wbw.on"),null,{timeout:20000}).catch(()=>{});await p.waitForTimeout(900);
      const fd=await p.evaluate(async()=>{const W=t=>new Promise(r=>setTimeout(r,t)),c=document.getElementById("wbCard");document.getElementById("wbNext").click();await W(60);const out=c.classList.contains("wbout");
        await W(400);return {open:!document.getElementById("wb").hidden,out,words:c.querySelectorAll(".wb-m b span.wbf").length,moved:[...c.querySelectorAll(".wbf")].some(e=>getComputedStyle(e).transform!=="none")}});
      ok(!!bt&&fd.open&&fd.out&&fd.words>0&&!fd.moved,`${name}: the menu tile (or the Fold thumb bar) opens word by word, and a word change fades without moving (${bt} ${JSON.stringify(fd)})`);
      /* heat: a word left open stops drawing its picture after a few seconds (the canvas stays the same) */
      if(bt){await p.waitForTimeout(9800);const st=await p.evaluate(async()=>{const cv=document.getElementById("wbCv"),h=()=>{const d=cv.getContext("2d").getImageData(0,0,cv.width,cv.height).data;let x=0;for(let k=0;k<d.length;k+=97)x=(x*31+d[k])|0;return x};const a=h();await new Promise(r=>setTimeout(r,700));return {w:cv.width,same:a===h()}});
        ok(st.w>1&&st.same,`${name}: word by word picture rests after a few seconds, nothing keeps drawing (${JSON.stringify(st)})`)}
      await p.keyboard.press("Escape");await p.waitForTimeout(500)}
    await ctx.close()}
  /* saved data from an old version or an edited backup file (wrong shapes, a name with markup in it) must not
     break the page or run as code */
  {const ctx=await b.newContext({viewport:{width:412,height:891},hasTouch:true,isMobile:true});const p=await ctx.newPage();const errs=[];p.on("pageerror",e=>errs.push(e.message));
    await p.addInitScript(()=>{const X='"><img src=x onerror="window.__x=1">';const S=(k,v)=>localStorage.setItem(k,v);
      S("mushaf.last","2");S("mushaf.hintN","9");S("mushaf.easyQ","1");S("mushaf.marks",'[1,"x",null,{}]');S("mushaf.notes",'{"1":"x","2":{"t":5},"3":null}');S("mushaf.memo",'{"1":null,"2":5}');S("mushaf.recent","{}");S("mushaf.khatma","true");S("mushaf.az","null");
      S("mushaf.hl",JSON.stringify({"10":{k:"y"},"11":null,"12":5}));S("mushaf.hlNames",JSON.stringify({y:X}));S("mushaf.mgSet",JSON.stringify([{k:"a",c:"#e2b93b",n:"عام"},{k:"b",c:"#5fae7d",n:X}]))});
    await p.goto(`http://localhost:${port}/index.html`);await p.waitForTimeout(3000);
    const w=await p.$('#book .pg [data-a="10"]');const bb=w&&await w.boundingBox();
    if(bb){await p.mouse.move(bb.x+bb.width/2,bb.y+bb.height/2);await p.mouse.down();await p.waitForTimeout(700);await p.mouse.up();await p.waitForTimeout(800);
      await p.evaluate(()=>{const h=document.getElementById("aHl");h&&h.click()});await p.waitForTimeout(600)}
    await p.evaluate(()=>{document.getElementById("bIndex").click()});await p.waitForTimeout(400);for(const t of ["r","c","m"]){await p.evaluate(t=>document.getElementById("t-"+t).click(),t);await p.waitForTimeout(400)}
    const r=await p.evaluate(()=>({lines:document.querySelectorAll("#book .pg .lb").length,x:window.__x||0}));
    ok(r.lines>0&&!errs.length,`bad saved data: the page still opens (${r.lines} lines) ${errs.join(" | ")}`);ok(!r.x,"bad saved data: a colour name with markup stays text");
    await ctx.close()}
  /* tajweed: each coloured letter names its rule, and touching the word shows the rule in one line */
  {const ctx=await b.newContext({viewport:{width:412,height:891},hasTouch:true,isMobile:true});const p=await ctx.newPage();const errs=[];p.on("pageerror",e=>errs.push(e.message));
    await p.addInitScript(()=>{const S=(k,v)=>localStorage.setItem(k,v);S("mushaf.last","2");S("mushaf.hintN","9");S("mushaf.easyQ","1");S("mushaf.tajweed","1")});
    await p.goto(`http://localhost:${port}/index.html`);await p.waitForTimeout(2500);
    const r=await p.evaluate(()=>{const c={};document.querySelectorAll("#book i.tj").forEach(i=>{const k=i.dataset.r||"none";c[k]=(c[k]||0)+1});
      const i=[...document.querySelectorAll('#book .pg:not(.pk) i.tj[data-r="ml"]')].find(x=>{const q=x.getBoundingClientRect();return q.width&&q.left>0&&q.right<innerWidth});const q=i&&i.getBoundingClientRect();return {c,pt:q?[q.left+q.width/2,q.top+q.height/2]:null}});
    let tip=null;if(r.pt){await p.touchscreen.tap(r.pt[0],r.pt[1]);await p.waitForTimeout(500);tip=await p.evaluate(()=>{const t=document.getElementById("tjTip");return t&&!t.hidden?t.textContent:null})}
    ok(!r.c.none&&r.c.mw>0&&r.c.mj>0&&r.c.ik>0&&tip&&/مدّ لازم/.test(tip)&&!errs.length,`tajweed: every colour names its rule and a touch explains it (${JSON.stringify({c:r.c,tip,errs})})`);
    await ctx.close()}
  /* the word being recited: the bubble sits on a word of the ayah playing, and moves on to later words */
  {const ctx=await b.newContext({viewport:{width:412,height:891},hasTouch:true,isMobile:true});const p=await ctx.newPage();const errs=[];p.on("pageerror",e=>errs.push(e.message));
    await p.route(/\.mp3(\?|$)/,r=>r.fulfill({status:200,headers:{"content-type":"audio/mpeg"},body:fs.readFileSync(path.join(__dirname,"tone.mp3"))}));
    await p.route(/audio\/husary\.json/,r=>r.fulfill({contentType:"application/json",body:JSON.stringify({reader:"t",folder:"https://cdn.test/",surahs:{"1":[[1,0,1600],[2,1600,3600],[3,3600,5000],[4,5000,6400],[5,6400,8400],[6,8400,9800],[7,9800,13000]]}})}));
    await p.addInitScript(()=>{const S=(k,v)=>localStorage.setItem(k,v);S("mushaf.last","1");S("mushaf.hintN","9");S("mushaf.easyQ","1");S("mushaf.reciter","husary");S("mushaf.playLast","1")});
    await p.goto(`http://localhost:${port}/index.html`);await p.waitForTimeout(2500);
    await p.evaluate(()=>document.getElementById("fListen").click());
    const at=()=>p.evaluate(()=>{const el=document.getElementById("wlB");if(!el||el.classList.contains("off"))return null;const r=el.getBoundingClientRect();
      const w=[...document.querySelectorAll("#book .pg:not(.pk) [data-a][data-w]")].find(x=>{const q=x.getBoundingClientRect();return q.width&&Math.abs((q.left+q.right)/2-(r.left+r.right)/2)<q.width/2+3&&Math.abs((q.top+q.bottom)/2-(r.top+r.bottom)/2)<q.height});
      return w?{a:+w.dataset.a,w:+w.dataset.w}:{a:0,w:-1}});
    await p.waitForTimeout(700);const one=await at();await p.waitForTimeout(1500);const two=await at();
    ok(one&&two&&one.a>=1&&two.a>=1&&(two.a>one.a||two.w>one.w)&&!errs.length,`listening: the word bubble sits on the word recited and moves on (${JSON.stringify({one,two,errs})})`);
    await ctx.close()}
  /* pen writing: each of the four pens leaves ink that shows on the page's paper (the arch's paper once hid every
     stroke) and lies over the faint words; the highlighter has its own layer and does not count as writing a word */
  {const ctx=await b.newContext({viewport:{width:884,height:1104},hasTouch:true});const p=await ctx.newPage();const errs=[];p.on("pageerror",e=>errs.push(e.message));
    await p.addInitScript(()=>{const S=(k,v)=>localStorage.setItem(k,v);S("mushaf.last","1");S("mushaf.hintN","9");S("mushaf.easyQ","1");S("mushaf.inkTip","1");S("mushaf.pen","1")});
    await p.goto(`http://localhost:${port}/index.html`);await p.waitForTimeout(3000);
    await p.evaluate(()=>document.getElementById("bInk").click());await p.waitForTimeout(600);
    const cdp=await ctx.newCDPSession(p),pen=(type,x,y)=>cdp.send("Input.dispatchMouseEvent",{type,x,y,button:"left",buttons:type==="mouseReleased"?0:1,clickCount:1,pointerType:"pen",force:.6});
    const box=await p.evaluate(()=>{const el=[...document.querySelectorAll("#book>.pg:not(.pk):not(.blank)")].find(e=>{const r=e.getBoundingClientRect();return r.width>50&&r.left>=-1&&r.right<=innerWidth+1&&e.querySelector(".lb [data-w]")}),r=el.getBoundingClientRect();return {x:r.left,y:r.top,w:r.width,h:r.height,p:+el.dataset.p}});
    const out={};
    for(const [i,br] of ["pen","fp","cal","hl"].entries()){
      await p.evaluate(br=>document.querySelector(`#inkBr [data-ibr="${br}"]`).click(),br);
      const y=box.y+box.h*(.3+i*.12),x0=box.x+box.w*.85;await pen("mousePressed",x0,y);for(let k=1;k<=30;k++)await pen("mouseMoved",x0-box.w*.7*k/30,y+Math.sin(k/4)*12);await pen("mouseReleased",x0-box.w*.7,y);await p.waitForTimeout(150);
      out[br]=await p.evaluate(([pg,br])=>{const el=document.querySelector(`#book>.pg[data-p="${pg}"]`),c=el.querySelector(br==="hl"?".inkh":".inkc");if(!c)return "none";
        const d=c.getContext("2d").getImageData(0,0,c.width,c.height).data;let n=0;for(let k=3;k<d.length;k+=4)if(d[k])n++;
        const inBox=!!c.closest(".box"),r=c.getBoundingClientRect(),q=el.getBoundingClientRect();return {n,inBox,fits:Math.abs(r.left-q.left)<2&&Math.abs(r.width-q.width)<2&&Math.abs(r.top-q.top)<2}},[box.p,br]);
      if(br!=="hl")await p.evaluate(()=>document.getElementById("inkUndo").click())}
    /* the hand's ink lies over the words, and a written word keeps its faint shadow (it is not recoloured) */
    const words=await p.evaluate(()=>{const d=document.querySelector("#book .inkd")||document.querySelector("#book .inkw"),c=document.querySelector("#book .inkc");return {n:document.querySelectorAll("#book .inkd").length,op:d?+getComputedStyle(d).opacity:null,z:c?getComputedStyle(c).zIndex:null}});
    const ok1=["pen","fp","cal","hl"].every(k=>out[k]&&out[k].n>200&&out[k].inBox&&out[k].fits)&&words.op<.5&&words.z==="3";
    ok(ok1&&!errs.length,`pen writing: four pens draw visible ink on the page, the hand's ink over the faint words, written words keep their shadow (${JSON.stringify({out,words,errs})})`);
    await ctx.close()}
  /* page look on launch: gold ayah numbers must not stop a big-text reader getting the medium stroke */
  {const ctx=await b.newContext({viewport:{width:412,height:891},hasTouch:true,isMobile:true});const p=await ctx.newPage();
    await p.addInitScript(()=>{const S=(k,v)=>localStorage.setItem(k,v);S("mushaf.last","2");S("mushaf.hintN","9");S("mushaf.easyQ","1");S("mushaf.uz","1.3");S("mushaf.an","1")});
    await p.goto(`http://localhost:${port}/index.html`);await p.waitForTimeout(2500);
    const r=await p.evaluate(()=>({wt:document.documentElement.dataset.wt||"",an:document.documentElement.dataset.an||""}));
    ok(r.wt==="1"&&r.an==="1",`page look: big text keeps the medium stroke with gold ayah numbers on (${JSON.stringify(r)})`);
    await ctx.close()}
  /* the half-open (tabletop) view on a phone: nothing wider than the screen (a grid column once grew to the bar's
     own width, so the page, tafsir and buttons ran off both sides) */
  {const ctx=await b.newContext({viewport:{width:412,height:891},hasTouch:true,isMobile:true});const p=await ctx.newPage();
    await p.addInitScript(()=>{localStorage.setItem("mushaf.last","439");localStorage.setItem("mushaf.hintN","9");localStorage.setItem("mushaf.easyQ","1");localStorage.setItem("mushaf.table","1")});
    await p.goto(`http://localhost:${port}/index.html`);await p.waitForTimeout(3000);
    const r=await p.evaluate(()=>({sw:document.documentElement.scrollWidth,w:innerWidth,table:document.getElementById("app").classList.contains("table"),deck:document.querySelectorAll("#deckList .dk").length}));
    ok(r.table&&r.deck>0&&r.sw<=412&&r.w===412,`phone half open: page and tafsir fit the screen (${JSON.stringify(r)})`);
    /* the page takes the full width there, and a finger drawn up shows its lower half; a swipe turns and starts at the top */
    {const pr=()=>p.evaluate(()=>{const q=document.getElementById("book").getBoundingClientRect();return {w:Math.round(q.width),top:Math.round(q.top),meta:document.getElementById("wMeta").textContent+" "+document.getElementById("pnum").textContent}});
      const st=await p.locator("#stage").boundingBox(),drag=async(x0,y0,x1,y1)=>{await p.mouse.move(x0,y0);await p.mouse.down();for(let k=1;k<=10;k++){await p.mouse.move(x0+(x1-x0)*k/10,y0+(y1-y0)*k/10);await p.waitForTimeout(16)}await p.mouse.up();await p.waitForTimeout(800)};
      const a=await pr();await drag(200,st.y+st.height*.8,204,st.y+st.height*.1);const b2=await pr();await drag(80,st.y+st.height*.5,330,st.y+st.height*.52);await p.waitForTimeout(600);const c=await pr();
      ok(a.w>=380&&b2.top<a.top-100&&c.top===a.top&&c.meta!==a.meta,`phone half open: full-width page slides up to show the rest, a swipe turns to the next page's top (${JSON.stringify([a,b2,c])})`)}
    /* the settings menu drops from the bar half way down and must end on screen (it ran past the bottom) */
    /* on a real Android phone the status bar pushes the whole app down (it did on Mn's phone, cutting off إغلاق) */
    {await p.evaluate(()=>{const r=document.documentElement;r.classList.add("android");r.style.setProperty("--cutT","42px");r.style.setProperty("--cutB","24px");dispatchEvent(new Event("resize"))});await p.waitForTimeout(700);
      await p.click("#bPrefs");await p.waitForTimeout(600);const r=await p.evaluate(()=>{const q=document.getElementById("prefs").getBoundingClientRect(),x=document.getElementById("prefsX").getBoundingClientRect();return {top:Math.round(q.top),bottom:Math.round(Math.max(q.bottom,x.bottom)),h:innerHeight-24}});
      ok(r.top>300&&r.bottom<=r.h,`phone half open: settings menu ends on screen (${JSON.stringify(r)})`)}
    await ctx.close()}
  /* Android: at a surah's end the native player goes straight on to the next surah's file, queued in advance
     (it used to stop there with the screen off, and the app slept). A fake native player stands in for ExoPlayer. */
  {const ctx=await b.newContext({viewport:{width:412,height:891},hasTouch:true,isMobile:true});const p=await ctx.newPage();
    await p.addInitScript(()=>{localStorage.setItem("mushaf.hintN","9");localStorage.setItem("mushaf.easyQ","1");localStorage.setItem("mushaf.last","604");localStorage.setItem("mushaf.playLast","6225");localStorage.setItem("mushaf.reciter","husary");
  const L={},log=window.__log=[];const emit=(ev,d)=>(L["Audio:"+ev]||[]).forEach(f=>f(d||{}));
  /* fake ExoPlayer: surah durations from the timing file end + 400 ms */
  const X={list:[],i:0,pos:0,playing:false,t:0,dur:u=>{const s=+String(u).match(/(\d{3})\.mp3/)[1];const rows=window.__aud&&window.__aud.surahs[s];return rows?rows[rows.length-1][2]+400:60000}};
  setInterval(()=>{if(!X.playing||!X.list.length)return;X.pos+=200;if(X.pos>=X.dur(X.list[X.i])){if(X.i+1<X.list.length){X.i++;X.pos=0;log.push("AUTO->"+X.list[X.i].slice(-7));emit("advanced");}else{X.playing=false;log.push("ENDED");emit("time",{ms:X.pos,playing:false});emit("ended");return}}emit("time",{ms:X.pos,playing:X.playing})},200);
  window.Capacitor={isNativePlatform:()=>true,getPlatform:()=>"android",isPluginAvailable:()=>true,convertFileSrc:u=>u,
    addListener:(pl,ev,fn)=>{(L[pl+":"+ev]=L[pl+":"+ev]||[]).push(fn);return {remove(){}}},
    nativePromise:(pl,m,o)=>{if(pl==="Audio"){log.push(m+(o&&o.url!=null?" "+String(o.url).slice(-7):"")+(o&&o.ms!=null?" @"+o.ms:""));
        if(m==="load"){X.list=[o.url];X.i=0;X.pos=o.ms||0;setTimeout(()=>emit("loaded",{dur:1}),50)}
        if(m==="queue"){X.list=X.list.slice(0,X.i+1);if(o.url)X.list.push(o.url)}
        if(m==="play")X.playing=true;if(m==="pause")X.playing=false;if(m==="seek")X.pos=o.ms}
      return Promise.resolve(pl==="Playback"&&m==="insets"?null:{})}};
  fetch("audio/husary.json").then(r=>r.json()).then(d=>window.__aud=d)});
await p.goto(`http://localhost:${port}/index.html`);await p.waitForTimeout(3000);
    await p.evaluate(()=>document.getElementById("fListen").click());await p.waitForTimeout(10500);
    const r=await p.evaluate(()=>({t:document.getElementById("pTitle").textContent,log:window.__log.join(" | ")}));
    ok(/الفلق/.test(r.t)&&/queue 113\.mp3/.test(r.log)&&/AUTO->113/.test(r.log)&&!/load 113/.test(r.log),`android: the next surah follows the last ayah with no stop (${JSON.stringify(r)})`);
    await ctx.close()}
  /* al-Fatiha and the start of al-Baqarah: every word and the surah band stay inside the arched panel's walls and
     below / above its caps, on a short phone, a tall phone, an open Fold and a landscape screen, plain and framed */
  for(const [w,h] of [[320,568],[412,915],[884,1104],[915,412],[832,750],[960,690]])for(const fr of ["0","1"]){
    const ctx=await b.newContext({viewport:{width:w,height:h},hasTouch:true,isMobile:w<700});const p=await ctx.newPage();
    await p.addInitScript(fr=>{localStorage.setItem("mushaf.last","1");localStorage.setItem("mushaf.hintN","9");localStorage.setItem("mushaf.easyQ","1");localStorage.setItem("mushaf.frame",fr)},fr);
    await p.goto(`http://localhost:${port}/index.html`);await p.waitForTimeout(2200);
    const r=await p.evaluate(()=>{const P=new Path2D("M21 110V99Q38 30 150 15Q262 30 279 99V110Z"),c=document.createElement("canvas").getContext("2d");let n=0;const bad=[];
      document.querySelectorAll("#book .pg.opening").forEach(pg=>{const box=pg.querySelector(".box"),cs=getComputedStyle(box),B=box.getBoundingClientRect();
        const L=B.left+(parseFloat(cs.borderLeftWidth)||0),T=B.top+(parseFloat(cs.borderTopWidth)||0),bw=box.clientWidth,bh=box.clientHeight,cap=parseFloat(cs.getPropertyValue("--capH"));
        const inside=(x,y)=>{const X=(x-L)/bw*300,yy=y-T;if(X<22||X>278)return false;if(yy<cap)return c.isPointInPath(P,X,yy/cap*110);if(yy>bh-cap)return c.isPointInPath(P,X,(bh-yy)/cap*110);return true};
        pg.querySelectorAll(".lines [data-a],.lines .sh").forEach(e=>{const q=e.getBoundingClientRect();if(!q.width)return;n++;
          if(![[q.left,q.top+q.height*.2],[q.right,q.top+q.height*.2],[q.left,q.bottom-q.height*.15],[q.right,q.bottom-q.height*.15]].every(([x,y])=>inside(x,y)))bad.push(pg.dataset.p+":"+(e.textContent||"").slice(0,10))})});
      return {n,bad}});
    ok(r.n>100&&!r.bad.length,`opening pages ${w}x${h}${fr==="1"?" framed":""}: ${r.n} words inside the arch ${r.bad.join(", ")}`);
    /* the caps span the whole panel, so the arch meets its walls: on a short wide page (an open Fold, landscape) a cap
       drawn at its own proportions shrank to the middle and left the walls standing apart */
    if(w===960&&fr==="0")ok(await p.evaluate(()=>/preserveAspectRatio(=|%3D)("|'|%22|%27)none/.test(getComputedStyle(document.documentElement).getPropertyValue("--o-openT"))),"opening pages: the arched caps stretch to the panel's full width");
    await ctx.close()}
  /* start screen: a reader from before it opens on the mushaf and sees the three choices once; trying a section never
     changes where the app opens unless the switch was touched; "ask" brings the choices back on the bare page */
  {const ctx=await b.newContext({viewport:{width:412,height:891},hasTouch:true,isMobile:true});const p=await ctx.newPage();const errs=[];p.on("pageerror",e=>errs.push(e.message));
    await p.addInitScript(()=>{localStorage.setItem("mushaf.last","23");localStorage.setItem("mushaf.intro","1");localStorage.setItem("mushaf.hintN","9")});
    const shown=()=>p.evaluate(()=>!document.getElementById("sx").hidden);
    /* how much of the mushaf shows through the start screen and a section while one gives way to the other (Mn's recording,
       2026-12-23: the page showed for a moment in both directions): the worst frame over the next 700 ms */
    const seeStart=sec=>p.evaluate(sec=>{const op=e=>!e||e.hidden||getComputedStyle(e).display==="none"?0:+getComputedStyle(e).opacity;window.__see=0;const t0=performance.now();
      const f=()=>{const sx=document.getElementById("sx"),z=document.getElementById(sec);const v=(1-op(sx))*(1-op(z));if(v>window.__see)window.__see=v;if(performance.now()-t0<700)requestAnimationFrame(f)};requestAnimationFrame(f)},sec);
    const seeMax=async()=>{await p.waitForTimeout(750);return p.evaluate(()=>window.__see)};
    await p.goto(`http://localhost:${port}/smoke.html?start`);await p.waitForTimeout(3500);
    ok(await shown(),"start screen: shown once to a reader from before it");
    await seeStart("az");await p.click("#sxAz");{const v=await seeMax();ok(v<.05,`start screen → adhkar: the mushaf never shows between them (worst ${v.toFixed(2)})`)}
    ok(await p.evaluate(()=>!document.getElementById("az").hidden&&localStorage.getItem("mushaf.start")===null),"start screen: «الأذكار» opens the adhkar and keeps the mushaf as the start");
    await p.keyboard.press("Escape");await p.waitForTimeout(400);
    await p.goto(`http://localhost:${port}/smoke.html?start`);await p.waitForTimeout(3500);ok(!(await shown()),"start screen: not shown again once seen (start stays on the mushaf)");
    await p.click("#bPrefs");await p.waitForTimeout(500);await p.click("#bHome");await p.waitForTimeout(500);await p.click("#sxSw");await p.click("#sxWb");await p.waitForTimeout(800);
    ok(await p.evaluate(()=>!document.getElementById("wb").hidden&&localStorage.getItem("mushaf.start")==="ask"),"start screen: switch off + «كلمة بكلمة» opens it and asks at every launch");
    await seeStart("wb");await p.keyboard.press("Escape");{const v=await seeMax();ok(v<.05,`word by word → back to the start screen: the mushaf never shows between them (worst ${v.toFixed(2)})`)}
    ok(await p.evaluate(()=>document.getElementById("wb").hidden&&!document.getElementById("sx").hidden),"start screen: back from a section opened there returns to the start screen, not the mushaf");
    /* «دليل الاستخدام» on the start screen: the guide opens over it, back closes only the guide, «جرّبها» on the adhkar opens them
       as their card would (back returns to the start screen), and «ابدأ القراءة» goes to the mushaf */
    {await p.click("#sxMan");await p.waitForTimeout(600);
      const g=await p.evaluate(()=>{const x=document.getElementById("manBox"),r=document.querySelector("#mn-start").getBoundingClientRect();return {open:!x.hidden,top:x.contains(document.elementFromPoint(r.left+r.width/2,r.top+40)),n:x.querySelectorAll(".mn").length,chips:x.querySelectorAll("#manChips button").length}});
      ok(g.open&&g.top&&g.n===11&&g.chips===11,"start screen: «دليل الاستخدام» opens the guide on top, eleven sections with a chip each "+JSON.stringify(g));
      const bk=await p.evaluate(()=>window.anoraBack());await p.waitForTimeout(400);
      ok(bk&&await p.evaluate(()=>document.getElementById("manBox").hidden&&!document.getElementById("sx").hidden),"start screen: back closes the guide and stays on the start screen");
      await p.click("#sxMan");await p.waitForTimeout(600);await p.evaluate(()=>document.querySelector('#mn-adhkar .mtry').click());await p.waitForTimeout(900);
      ok(await p.evaluate(()=>!document.getElementById("az").hidden&&document.getElementById("sx").hidden&&document.getElementById("manBox").hidden),"start screen guide: «جرّبها» on the adhkar opens the adhkar");
      /* the adhkar may open on the dhikr due now: back closes that first */
      for(let i=0;i<3&&await p.evaluate(()=>!document.getElementById("az").hidden);i++){await p.keyboard.press("Escape");await p.waitForTimeout(700)}
      ok(await p.evaluate(()=>document.getElementById("az").hidden&&!document.getElementById("sx").hidden),"start screen guide: back from the adhkar it opened returns to the start screen");
      await p.click("#sxMan");await p.waitForTimeout(600);await p.click("#manDone");await p.waitForTimeout(900);
      ok(await p.evaluate(()=>document.getElementById("sx").hidden&&document.getElementById("manBox").hidden),"start screen guide: «ابدأ القراءة» opens the mushaf");
      await p.evaluate(()=>window.anoraBack());await p.waitForTimeout(700)}
    await p.click('#sx [data-sx="q"]');await p.waitForTimeout(1300);
    ok(await p.evaluate(()=>window.anoraBack()===true&&!document.getElementById("sx").hidden&&window.anoraBack()===false),"start screen: back on the bare page returns to it, and back there leaves");
    await p.waitForTimeout(400);await seeStart("sky");await p.click("#sxSky");{const v=await seeMax();ok(v<.05,`start screen → sky: the mushaf never shows between them (worst ${v.toFixed(2)})`)}await p.waitForTimeout(200);
    ok(await p.evaluate(()=>!document.getElementById("sky").hidden),"start screen: «سماء القرآن» card opens the sky");
    ok(!errs.length,`start screen: no page errors ${errs.join(" | ")}`);await ctx.close()}
  /* Air view (Mn 2026-12-18): with the tajweed and twin colours off, a hovering pen over a madd shows its rule, over a word an ayah
     shares with its twin shows the twin, over an ayah's end mark shows where it stands; a finger tap still shows none of them */
  {const ctx=await b.newContext({viewport:{width:412,height:891},hasTouch:true,isMobile:true});const p=await ctx.newPage();const errs=[];p.on("pageerror",e=>errs.push(e.message));
    await p.addInitScript(()=>{for(const [k,v] of Object.entries({"mushaf.setup":"1","mushaf.intro":"1","mushaf.hintN":"9","mushaf.start":"q","mushaf.last":"50"}))localStorage.setItem(k,v)});
    await p.goto(`http://localhost:${port}/smoke.html`);await p.waitForTimeout(3000);
    const tip=id=>p.evaluate(id=>{const e=document.getElementById(id);return e&&!e.hidden&&e.classList.contains("on")?e.textContent:""},id);
    const ctr=sel=>p.evaluate(sel=>{const e=typeof sel==="string"?document.querySelector(sel):null;const r=e.getBoundingClientRect();return [r.left+r.width/2,r.top+r.height/2]},sel);
    const hov=async sel=>{const [x,y]=await ctr(sel);await p.evaluate(([x,y])=>window.__penHover(x,y),[x,y]);await p.waitForTimeout(700)};
    const leave=async()=>{await p.evaluate(()=>window.__penHover(-1,-1));await p.waitForTimeout(500)};
    await p.evaluate(()=>window.__penHover(5,5));await p.waitForTimeout(1500);
    /* «رَبَّنَآ» of 3:9: a madd in a word no twin shares (3:2's «لَآ» is shared with 2:255 since the twins from the mushaf text) */
    await hov('#book .pg [data-a="302"][data-w="0"]');ok((await tip("tjTip")).includes("مدّ جائز منفصل"),"Air view: pen over «رَبَّنَآ» (colours off) shows the madd rule");await leave();
    await hov('#book .pg [data-a="294"]:not([data-w]):not(.sp)');ok((await tip("hvTip")).includes("الآية ١"),"Air view: pen over an ayah's end mark shows the ayah, juz and page");await leave();
    /* a page with a twin: the first twin word in view */
    await p.evaluate(()=>{const b=document.getElementById("book");for(let id=301;id<400;id++)if(window.__smk.mutTwin(id)){window.__smk.goTo(window.__smk.pOf(id));return}});await p.waitForTimeout(1500);
    const tw=await p.evaluate(()=>{const w=[...document.querySelectorAll("#book .pg .lb>span[data-a][data-w]")].find(w=>{const r=w.getBoundingClientRect();
      return document.elementFromPoint(r.left+r.width/2,r.top+r.height/2)===w&&window.__smk.mutTwin(+w.dataset.a,+w.dataset.w)});if(w)w.id="smkTw";return !!w});
    if(tw){await hov("#smkTw");ok((await tip("msTip")).includes("تتشابه"),"Air view: pen over a word the ayah shares with its twin shows the twin");await leave();
      const [x,y]=await ctr("#smkTw");await p.touchscreen.tap(x,y);await p.waitForTimeout(700);ok(!(await tip("msTip")),"Air view: a finger tap with the colours off shows no twin")}
    else ok(false,"Air view: a twin word in view to test");
    ok(!errs.length,`Air view: no page errors ${errs.join(" | ")}`);await ctx.close()}
  /* first-run setup: the city and calculation lists open in the app's own dark sheet (search, groups), not the phone's system list */
  {const ctx=await b.newContext({viewport:{width:412,height:891},hasTouch:true,isMobile:true});const p=await ctx.newPage();const errs=[];p.on("pageerror",e=>errs.push(e.message));
    await p.goto(`http://localhost:${port}/smoke.html?setup`);await p.waitForTimeout(3000);
    for(let i=0;i<4;i++){await p.click("#suGo");await p.waitForTimeout(350)}
    ok(await p.evaluate(()=>{const s=document.querySelector("#suBd select");return !!s&&getComputedStyle(s).display==="none"&&!!document.querySelector("#suBd .su-sel")}),"setup: the city list is the app's own button, the system list stays hidden");
    await p.click("#suBd .su-sel");await p.waitForTimeout(400);await p.fill(".su-pk input","بغد");await p.waitForTimeout(200);
    const n=await p.evaluate(()=>document.querySelectorAll(".su-pk .su-pko").length);await p.click(".su-pk .su-pko");await p.waitForTimeout(600);
    const c=await p.evaluate(()=>({city:JSON.parse(localStorage.getItem("mushaf.pt")||"{}").city,pk:!!document.querySelector(".su-pk"),m:document.querySelectorAll("#suBd .su-sel").length}));
    ok(n===1&&c.city==="بغداد"&&!c.pk&&c.m===2,`setup: searching «بغد» and picking it sets the city and shows the method list ${JSON.stringify({n,...c})}`);
    await p.click("#suBd .su-sel >> nth=1");await p.waitForTimeout(300);
    ok(await p.evaluate(()=>window.anoraBack()===true&&!document.querySelector(".su-pk")&&!document.getElementById("su").hidden),"setup: back closes the list first and stays in the setup");
    ok(!errs.length,`setup: no page errors ${errs.join(" | ")}`);await ctx.close()}
  /* the Fold's wide cover screen (446x704, camera hole in the middle, 37 px band): the phone page fills the width and
     goes up under the camera band with its header beside the camera; a camera in a corner keeps the page below the band */
  {const ctx=await b.newContext({viewport:{width:446,height:704},hasTouch:true,isMobile:true});const p=await ctx.newPage();const errs=[];p.on("pageerror",e=>errs.push(e.message));
    await p.addInitScript(()=>{for(const [k,v] of Object.entries({"mushaf.setup":"1","mushaf.intro":"1","mushaf.hintN":"9","mushaf.start":"q","mushaf.last":"255"}))localStorage.setItem(k,v)});
    await p.goto(`http://localhost:${port}/smoke.html`);await p.waitForTimeout(3000);
    const at=(l,r)=>p.evaluate(([l,r])=>{const s=document.documentElement.style;document.documentElement.classList.add("android");s.setProperty("--cutT","37px");s.setProperty("--camL",l+"px");s.setProperty("--camR",r+"px");dispatchEvent(new Event("resize"));
      return new Promise(res=>setTimeout(()=>{const pg=[...document.querySelectorAll("#book .pg")].find(e=>e.getBoundingClientRect().width>0),q=pg.getBoundingClientRect(),ln=pg.querySelector(".lines").getBoundingClientRect(),ph=pg.querySelector(".ph").getBoundingClientRect();
        res({cam:document.documentElement.classList.contains("camM"),phone:document.documentElement.classList.contains("phoneM"),top:Math.round(q.top),side:Math.round(ln.left),phB:Math.round(ph.bottom)})},1200))},[l,r]);
    const m=await at(214,232),c=await at(8,26);
    ok(m.cam&&m.phone&&m.top===0&&m.side<=20&&m.phB<70,`cover screen: the page fills the width and reaches under a middle camera ${JSON.stringify(m)}`);
    ok(!c.cam&&c.phone&&c.top>=37,`cover screen: a corner camera keeps the page below the band ${JSON.stringify(c)}`);
    ok(!errs.length,`cover screen: no page errors ${errs.join(" | ")}`);await ctx.close()}
  /* سماء القرآن: the menu tile opens the sky, «نجمتك التالية» comes close to the most frequent root not yet learned,
     «تعلّمتها» lights it and the meter counts it, Android back goes back to the sky and then closes it */
  {const ctx=await b.newContext({viewport:{width:412,height:891},hasTouch:true,isMobile:true});const p=await ctx.newPage();const errs=[];p.on("pageerror",e=>errs.push(e.message));
    await p.addInitScript(()=>{for(const [k,v] of Object.entries({"mushaf.setup":"1","mushaf.intro":"1","mushaf.hintN":"9","mushaf.start":"q"}))localStorage.setItem(k,v)});
    await p.goto(`http://localhost:${port}/smoke.html`);await p.waitForTimeout(3000);
    await p.click("#bPrefs");await p.waitForTimeout(500);await p.click("#bSky");await p.waitForTimeout(2500);
    ok(await p.evaluate(()=>!document.getElementById("sky").hidden&&/١٦٥١/.test(document.getElementById("skySub").textContent)),"sky: the menu tile opens the sky of 1651 roots");
    await p.click("#skyNext");await p.waitForTimeout(2200);
    const f=await p.evaluate(()=>({foc:document.getElementById("sky").classList.contains("foc"),root:document.querySelector("#skyRoot small").textContent,fam:document.querySelectorAll(".sky-lm").length,ex:!!document.getElementById("skyEx").dataset.a}));
    ok(f.foc&&f.root==="أ ل ه"&&f.fam>=3&&f.ex,`sky: «نجمتك التالية» comes close to the most frequent root with its family and a place it occurs ${JSON.stringify(f)}`);
    const hit=await p.evaluate(()=>[...document.querySelectorAll(".sky-lm")].map(e=>{const r=e.getBoundingClientRect(),h=document.elementFromPoint(r.left+r.width/2,r.top+r.height/2);return h&&e.contains(h)&&r.height>=44?1:0}).join(""));
    ok(!hit.includes("0"),`sky: every word round the star can be tapped (none under the panel or another word, 44 px or more) ${hit}`);
    await p.click("#skyLearn");await p.waitForTimeout(1800);
    const l=await p.evaluate(()=>({st:JSON.parse(localStorage.getItem("mushaf.sky")||"[]"),n:document.getElementById("skyN").textContent,foc:document.getElementById("sky").classList.contains("foc")}));
    ok(l.st.length===1&&l.st[0]==="أله"&&/٣٫٧/.test(l.n)&&!l.foc,`sky: «تعلّمتها» lights the star, keeps it and the meter counts its words ${JSON.stringify(l)}`);
    await p.click("#skyNext");await p.waitForTimeout(2000);
    const r2=await p.evaluate(()=>document.querySelector("#skyRoot small").textContent);
    ok(r2==="ق و ل",`sky: the next star is the next most frequent root not learned (${r2})`);
    const wq=await p.evaluate(()=>({w:document.querySelector("#skyRoot b").textContent,q:document.querySelector("#skyEx q").textContent,mk:!!document.querySelector("#skyEx q mark")}));
    ok(/[\u0621-\u064A]{2,}/.test(wq.w)&&wq.w.replace(/[\u064B-\u0670\u06D6-\u06ED]/g,"")!=="قول"&&wq.q.split(" ").length>3&&wq.mk,`sky: the star shows a whole word of the root and the full ayah with the word marked ${JSON.stringify(wq)}`);
    await p.click("#skyPl");await p.waitForTimeout(300);const pl1=await p.evaluate(()=>document.querySelector("#skyPl span").textContent);
    await p.click("#skyPl");await p.waitForTimeout(300);const pl2=await p.evaluate(()=>document.querySelector("#skyPl span").textContent);
    ok(pl1==="إيقاف"&&pl2==="استمع",`sky: «استمع» plays the ayah inside the sky and stops it (${pl1}/${pl2})`);
    await p.click("#skyAllB");await p.waitForTimeout(700);
    const al=await p.evaluate(()=>{const u=document.getElementById("skyAyL");return {open:!document.getElementById("skyAy").hidden,n:u.children.length,mk:!!u.querySelector("li mark"),w:document.getElementById("skyAyW").textContent}});
    await p.click("#skyAyAll");await p.waitForTimeout(300);const al2=await p.evaluate(()=>({b:document.querySelector("#skyAyAll span").textContent,on:document.querySelectorAll(".sky-ay.on").length}));
    await p.keyboard.press("Escape");await p.waitForTimeout(500);const al3=await p.evaluate(()=>({hid:document.getElementById("skyAy").hidden,foc:document.getElementById("sky").classList.contains("foc"),b:document.querySelector("#skyPl span").textContent}));
    ok(al.open&&al.n===40&&al.mk&&al.w&&al2.b==="إيقاف"&&al2.on===1&&al3.hid&&al3.foc&&al3.b==="استمع",`sky: «كل المواضع» lists the word's ayat, «استمع للكل» plays them, back closes the list and stops ${JSON.stringify({al,al2,al3})}`);
    const bk=await p.evaluate(()=>{const a=window.anoraBack(),f=document.getElementById("sky").classList.contains("foc");return {a,f}});await p.waitForTimeout(1400);
    const bk2=await p.evaluate(()=>window.anoraBack());await p.waitForTimeout(500);
    ok(bk.a&&!bk.f&&bk2&&await p.evaluate(()=>document.getElementById("sky").hidden),"sky: back goes from a star to the sky, then closes it");
    await p.evaluate(()=>document.getElementById("bSky").click());await p.waitForTimeout(2500);await p.click("#skyNext");await p.waitForTimeout(2200);await p.click("#skyAllB");await p.waitForTimeout(600);
    await p.click("#skyAyL li:nth-child(2) .sky-ayg");await p.waitForTimeout(1500);
    const fl=await p.evaluate(()=>({n:document.querySelectorAll(".wfl").length,sky:document.getElementById("sky").hidden}));
    ok(fl.n>=1&&fl.sky,`sky: «في المصحف» from the list opens the page with the word glowing on it ${JSON.stringify(fl)}`);
    ok(!errs.length,`sky: no page errors ${errs.join(" | ")}`);await ctx.close()}
  /* the sky's search: a word, a root's letters or a word as written in the Quran finds its star and picks the word;
     on a small phone and a landscape phone the ayah's buttons and the two big buttons are whole and on top (council r49) */
  for(const [vw,vh] of [[360,740],[915,412]]){const ctx=await b.newContext({viewport:{width:vw,height:vh},hasTouch:true,isMobile:true});const p=await ctx.newPage();const errs=[];p.on("pageerror",e=>errs.push(e.message));
    await p.addInitScript(()=>{for(const [k,v] of Object.entries({"mushaf.setup":"1","mushaf.intro":"1","mushaf.hintN":"9","mushaf.start":"q"}))localStorage.setItem(k,v)});
    await p.goto(`http://localhost:${port}/smoke.html`);await p.waitForTimeout(3000);
    await p.evaluate(()=>document.getElementById("bSky").click());await p.waitForTimeout(2500);
    await p.click("#skySrB");await p.waitForTimeout(300);await p.keyboard.type("رحمة");await p.waitForTimeout(500);
    const s1=await p.evaluate(()=>[...document.querySelectorAll("#skySrL q")].map(q=>q.textContent));
    await p.click("#skySrL button");await p.waitForTimeout(2600);
    const s2=await p.evaluate(()=>({hid:document.getElementById("skySr").hidden,foc:document.getElementById("sky").classList.contains("foc"),root:document.querySelector("#skyRoot small").textContent,mk:(document.querySelector("#skyEx mark")||{}).textContent||""}));
    ok(s1[0]==="رَحْمَة"&&s2.hid&&s2.foc&&s2.root==="ر ح م"&&/رَحْمَ/.test(s2.mk),`sky search ${vw}: «رحمة» finds its star and marks the word in its ayah ${JSON.stringify({s1,s2})}`);
    const cov=await p.evaluate(()=>["skyPl","skyGo","skyAllB","skyLearn","skyOn"].filter(id=>{const e=document.getElementById(id),r=e.getBoundingClientRect(),h=document.elementFromPoint(r.left+r.width/2,r.top+r.height/2);return !(h&&e.contains(h)&&r.height>=44&&r.bottom<=innerHeight)}));
    ok(!cov.length,`sky ${vw}x${vh}: the ayah's buttons and the big buttons are whole, on top and 44 px tall ${cov.join(",")}`);
    await p.click("#skySrB");await p.fill("#skySrI","ع ل م");await p.waitForTimeout(400);
    const s3=await p.evaluate(()=>document.querySelector("#skySrL li i")?.textContent);
    await p.fill("#skySrI","يعلمون");await p.waitForTimeout(400);const s4=await p.evaluate(()=>[...document.querySelectorAll("#skySrL q")].slice(0,3).map(q=>q.textContent));
    await p.fill("#skySrI","إن");await p.waitForTimeout(400);const s5=await p.evaluate(()=>document.getElementById("skySrN").textContent);
    await p.evaluate(()=>window.anoraBack());await p.waitForTimeout(400);const s6=await p.evaluate(()=>({sr:document.getElementById("skySr").hidden,sky:document.getElementById("sky").hidden}));
    ok(s3==="النجمة"&&s4.includes("عَلِمَ")&&/ليس لها جذر/.test(s5)&&s6.sr&&!s6.sky,`sky search ${vw}: root letters find the star, a Quran spelling finds its word, a particle has none, back closes the search only ${JSON.stringify({s3,s4,s5,s6})}`);
    ok(!errs.length,`sky search ${vw}: no page errors ${errs.join(" | ")}`);await ctx.close()}
  await b.close();srv.close();SMOKE.forEach(f=>fs.unlinkSync(f));
  if(fails.length){console.log(`\n${fails.length} check(s) failed`);process.exit(1)}console.log("\nall checks passed")})().catch(e=>{console.error(e);srv.close();process.exit(1)});
