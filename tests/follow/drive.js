/* Follow-along replay: the real page (www/) and the app's own recogniser (QuranTrack via Bridge.java) in lockstep.
   The recording is fed 100 ms at a time, as the phone's microphone loop does; each event the recogniser gives out
   goes to the page as the Speech plugin's "heard", and each list of words due the page sends back ("bias") goes to
   the recogniser before the next 100 ms. Nothing waits on the wall clock, so a run is the same on any machine.
   node tests/follow/drive.js <case.json> <out.json>
   case: {audio: raw s16 16 kHz file, page, from (word index on the page to start at, optional), model, cp} */
const {chromium}=require("playwright");const fs=require("fs"),path=require("path"),http=require("http"),{spawn}=require("child_process");
const C=JSON.parse(fs.readFileSync(process.argv[2],"utf8")),OUT=process.argv[3];
const ROOT=path.join(__dirname,"..",".."),WWW=path.join(ROOT,"www");
require("../hook")(WWW,"follow","window.__fh={goTo:p=>goTo(p),setFollow:o=>setFollow(o),followFromW:w=>followFromW(w),pageWords:p=>pageWords(p),deck:()=>deckPages(),memo:()=>memo,LS:()=>LS,isMk:w=>isMk(w),mk:w=>mk(w),pOf:a=>pOf(a)};");
const types={".html":"text/html",".js":"text/javascript",".json":"application/json",".woff2":"font/woff2",".ttf":"font/ttf",".css":"text/css"};
const srv=http.createServer((q,r)=>{const f=path.join(WWW,decodeURIComponent(q.url.split("?")[0]));
  fs.readFile(f,(e,b)=>{if(e){r.writeHead(404);r.end();return}r.writeHead(200,{"content-type":types[path.extname(f)]||"application/octet-stream"});r.end(b)})}).listen(0);

/* the recogniser, one command at a time */
const br=spawn("java",["-cp",C.cp,"Bridge",C.model,C.audio,String(C.threads||2)],{stdio:["pipe","pipe","inherit"],env:{...process.env,LC_ALL:"C.UTF-8"}});
br.on("exit",c=>{if(waiters.length){console.error("recogniser ended ("+c+")");process.exit(1)}});let buf="",waiters=[];br.stdout.setEncoding("utf8");
br.stdout.on("data",d=>{buf+=d;let i;while((i=buf.search(/^(\.|EOF)$/m))>=0){const nl=buf.indexOf("\n",i);if(nl<0)break;const body=buf.slice(0,i),end=buf.slice(i,nl);buf=buf.slice(nl+1);const w=waiters.shift();w&&w({body,eof:end==="EOF"})}});
const cmd=s=>new Promise(r=>{waiters.push(r);br.stdin.write(s+"\n")});

(async()=>{const port=srv.address().port;
  const b=await chromium.launch({args:["--autoplay-policy=no-user-gesture-required"]});
  const ctx=await b.newContext({viewport:C.viewport||{width:412,height:891},hasTouch:true,isMobile:true});const p=await ctx.newPage();
  const errs=[];p.on("pageerror",e=>errs.push(e.message));if(process.env.FH_CONSOLE)p.on("console",m=>console.error("PAGE",m.text()));
  await p.addInitScript(o=>{localStorage.setItem("mushaf.last",String(o.page));localStorage.setItem("mushaf.hintN","9");localStorage.setItem("mushaf.easyQ","1");
    localStorage.setItem("mushaf.vowels",o.vowels?"1":"0");localStorage.setItem("mushaf.madd","0");if(o.judge)localStorage.setItem("mushaf.judge","1");for(const [k,v] of Object.entries(o.store||{}))localStorage.setItem(k,v);
    window.__L={};window.__bias=[];
    window.Capacitor={isNativePlatform:()=>true,getPlatform:()=>"android",convertFileSrc:u=>u,isPluginAvailable:()=>false,addListener:(pl,ev,fn)=>{window.__L[pl+ev]=fn},
      nativePromise:(pl,m,a)=>{if(pl==="Speech"&&(m==="bias"||m==="start")&&a&&a.next)window.__bias.push({next:a.next,sounds:a.sounds,back:!!a.back,at:a.at});
        if(pl==="Speech"&&m==="start")window.__tl=!!a.tilawa;if(pl==="Speech"&&m==="tilawa")return Promise.resolve({here:!!o.tilawa});
        if(pl==="Speech"&&m==="reset")window.__bias.push({reset:true});
        if(pl==="Speech"&&m==="start")return Promise.resolve({device:true,quran:true});if(pl==="Speech"&&m==="judge")return Promise.resolve({here:!!o.judge,works:true});return Promise.resolve({})}}},{page:C.page,store:C.store,vowels:!!process.env.FH_VOWELS,judge:!!process.env.MU_NET,tilawa:!!process.env.FH_TILAWA});
  await p.goto(`http://localhost:${port}/follow.html`);await p.waitForTimeout(2500);
  if(C.firstKey){const [a,w]=C.firstKey.split(":").map(Number);C.page=await p.evaluate(([a,w])=>{const F=window.__fh;let q=F.pOf(a);
      for(let k=0;k<3;k++,q++){if(F.pageWords(q).some(e=>+e.dataset.a===a&&+e.dataset.w===w))return q}return F.pOf(a)},[a,w]);C.fromKey=C.firstKey;
    await p.evaluate(n=>localStorage.setItem("mushaf.last",String(n)),C.page);await p.addInitScript(n=>localStorage.setItem("mushaf.last",String(n)),C.page);await p.reload();await p.waitForTimeout(2500)}
  /* the words of this page and the next few, in reading order (ayah-end markers left out) */
  const words=await p.evaluate(n=>{const F=window.__fh,o=[];for(let q=n;q<n+4;q++){try{F.pageWords(q).forEach((w,i)=>{if(!F.isMk(w))o.push({k:w.dataset.a+":"+w.dataset.w,p:q,i,a:+w.dataset.a,t:w.textContent,m:F.mk(w.textContent)})})}catch(e){}}return o},C.page);
  await p.evaluate(o=>{const F=window.__fh;if(F.deck()[0]!==o.page)throw new Error('page not open: '+F.deck());F.setFollow(true);let at=o.from;if(o.fromKey){const [a,w]=o.fromKey.split(":");at=F.pageWords(o.page).findIndex(e=>e.dataset.a===a&&e.dataset.w===w)}
    if(o.start){const ws=F.pageWords(o.page),S=o.start.split(" "),ix=[];ws.forEach((w,i)=>{if(!F.isMk(w))ix.push(i)});
      for(let j=0;j+S.length<=ix.length;j++)if(S.every((s,k)=>F.mk(ws[ix[j+k]].textContent)===s)){at=ix[j];break}if(at==null)throw new Error("start not found: "+o.start)}
    if(at!=null){const w=F.pageWords(o.page)[at];if(w)F.followFromW(w)}},{page:C.page,from:C.from,start:C.start,fromKey:C.fromKey});
  await p.waitForTimeout(500);
  /* FH_TILAWA=<@tilawa/core>/dist/node.js: Tilawa's harakat judge beside the recogniser, as TilawaService does it */
  const TJ=process.env.FH_TILAWA&&await p.evaluate(()=>window.__tl)?await require("./tilawa_judge.js")(process.env.FH_TILAWA):null;
  const sendBias=async()=>{const B=await p.evaluate(()=>window.__bias.splice(0));for(const x of B){if(TJ){if(x.reset)TJ.reset();else if(x.at)TJ.place(x.at)}if(x.reset){await cmd("R");continue}await cmd("E "+(x.back?1:0)+" "+x.next.join("\t")+(x.sounds?"\u0003"+x.sounds.join("\t"):""))}};
  await sendBias();
  const lit={},red={},uns={},vw={},chk={},pv={},pos=[],ev=[],holds=[];let t=0,last=-1;const STEP=1600;
  const snap=()=>p.evaluate(()=>{const F=window.__fh,M=F.memo(),L=F.LS(),o={lit:[],red:[],uns:[],vw:[],chk:[],pv:[],pos:null,hold:null,turn:false};
    for(const q of F.deck()){const ws=F.pageWords(q),n=M.rev.get(q)||0;ws.forEach((w,i)=>{if(F.isMk(w))return;const k=w.dataset.a+":"+w.dataset.w;if(i<n)o.lit.push(k);else if(o.pos===null)o.pos=k;if(w.classList.contains("err"))o.red.push(k);if(w.classList.contains("uns"))o.uns.push(k);if(w.classList.contains("vw"))o.vw.push(k);if(w.classList.contains("chk"))o.chk.push(k);if(w.classList.contains("pv"))o.pv.push(k);if(w===L.hold)o.hold=k})}
    return o});
  const AUD=TJ&&fs.readFileSync(C.audio);let aAt=0;
  for(;;){const r=await cmd("F "+STEP);t+=STEP/16000;
    if(TJ){const n=Math.min(STEP,(AUD.length>>1)-aAt);if(n>0){const v=new Float32Array(n);for(let i=0;i<n;i++)v[i]=AUD.readInt16LE((aAt+i)*2)/32768;aAt+=n;
      for(const x of await TJ.push(v)){ev.push([+t.toFixed(2),0,x]);await p.evaluate(x=>{const h=window.__L.Speechheard;h&&h({text:"="+x,final:false,engine:"q"})},x)}}}
    for(const line of r.body.split("\n")){
      const pm=/^P (\d+)$/.exec(line);if(pm){await p.evaluate(q=>{const h=window.__L.Speechphrase;h&&h({seq:q})},+pm[1]);continue}
      const vm=/^([VU]) (\d+) ?(.*)$/.exec(line);if(vm){const it=vm[3]?vm[3].split("\t").map(x=>x.split("\u0001")):[];ev.push([+t.toFixed(2),2,vm[1]+" "+it.map(x=>x[0]).join("")]);
        await p.evaluate(([q,a,u])=>{const h=window.__L.Speechvowels;h&&h({seq:q,sym:a.map(x=>x[0]),prob:a.map(x=>+x[1]),u})},[+vm[2],it,vm[1]==="U"]);continue}
      const m=/^H ([01]) (.*)$/.exec(line);if(!m)continue;ev.push([+t.toFixed(2),+m[1],m[2]]);
      await p.evaluate(([f,x])=>{const h=window.__L.Speechheard;h&&h({text:x,final:f==="1",engine:"q"})},[m[1],m[2]])}
    await p.waitForTimeout(5);await sendBias();
    const s=await snap();for(const k of s.lit)if(!(k in lit))lit[k]=+t.toFixed(2);for(const k of s.red)if(!(k in red))red[k]=+t.toFixed(2);for(const k of s.uns)if(!(k in uns))uns[k]=+t.toFixed(2);for(const k of s.vw)if(!(k in vw))vw[k]=+t.toFixed(2);for(const k of s.chk)if(!(k in chk))chk[k]=+t.toFixed(2);for(const k of s.pv)if(!(k in pv))pv[k]=+t.toFixed(2);if(!pos.length||pos[pos.length-1][1]!==s.pos)pos.push([+t.toFixed(2),s.pos]);
    if(process.env.FH_DEBUG)console.error(t.toFixed(1),JSON.stringify(await p.evaluate(()=>window.__fh.deck())),s.lit.length,s.red);if(s.hold!==last){holds.push([+t.toFixed(2),s.hold]);last=s.hold}
    if(r.eof)break}
  /* a page turned at the very end lands after its pause */
  await p.waitForTimeout(1500);await sendBias();
  const st=await cmd("S");br.stdin.end();if(TJ)await TJ.close();
  /* FH_SHOT=file.png: end the follow-along as the reader does (the exit button) and photograph the summary */
  if(process.env.FH_SHOT){if(process.env.FH_NIGHT)await p.evaluate(()=>document.querySelector('[data-paper="night"]').click());
    await p.evaluate(()=>document.getElementById("mExit").click());await p.waitForTimeout(1500);await p.screenshot({path:process.env.FH_SHOT});
    /* «راجع الأخطاء»: follows again from the first mistake's ayah */
    if(process.env.FH_REV){await p.evaluate(()=>document.getElementById("ssRev").click());await p.waitForTimeout(2500);
      console.error("REV",JSON.stringify(await p.evaluate(()=>{const F=window.__fh,M=F.memo(),q=F.deck()[0],ws=F.pageWords(q),n=M.rev.get(q)||0,w=ws[n];return{follow:!!(M.on&&M.follow),deck:F.deck(),next:w&&w.dataset.a+":"+w.dataset.w}})))}}
  fs.writeFileSync(OUT,JSON.stringify({case:C,dur:+t.toFixed(2),words,lit,red,uns,vw,chk,pv,pos,holds,ev,stats:st.body.trim(),errs},null,0));
  await b.close();srv.close();process.exit(0)})().catch(e=>{console.error(e);process.exit(1)});
