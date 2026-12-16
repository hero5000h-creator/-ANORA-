/* أنورا · ANORA for Windows and Linux (Fedora rpm, AppImage).
   The same web app as the Android build (../src/app.html, built into www/ by tools/build.py) runs in an Electron
   window. The few phone-only native pieces it calls through Capacitor have a desktop stand-in here:
     - Filesystem + FileTransfer: surah downloads for listening offline, kept in the user's AppData folder;
     - LocalNotifications: prayer and adhkar reminders as Windows notifications (while the app is open or minimised).
   Everything else (media notification, widgets, the memorisation mic, volume keys) is Android-only and the app
   hides or explains it on Windows. */
"use strict";
const {app,BrowserWindow,WebContentsView,Menu,nativeImage,protocol,ipcMain,shell,screen,nativeTheme,Notification,session,net}=require("electron");
const path=require("path"),fs=require("fs"),fsp=require("fs/promises"),os=require("os"),{Readable}=require("stream");

const APP_ID="app.anora.quran";
const WWW=path.join(__dirname,"www");
/* Windows takes the .ico; Linux (Fedora, AppImage) takes a 512 px png */
const ICON=path.join(__dirname,"build",process.platform==="win32"?"icon.ico":"icon.png");
/* the Microsoft Store package (.appx) has its own app id from its identity; setting ours would break its notifications */
if(!process.windowsStore)app.setAppUserModelId(APP_ID);
/* Windows 11 look: the app draws its own title bar (titlebar.html) over Mica, with the real Windows caption buttons
   (minimise, maximise with Snap layouts, close) kept by titleBarOverlay. Windows 10 gets the same bar on a solid colour.
   Linux keeps its own system frame. ANORA_WINFRAME=1 shows the Windows bar on Linux too, for screenshots. */
const WINFRAME=process.platform==="win32"||process.env.ANORA_WINFRAME==="1";
const MICA=process.platform==="win32"&&+String(os.release()).split(".")[2]>=22000;
const TB=40;
/* one window only: a second launch brings the first one forward */
if(!app.requestSingleInstanceLock()){app.quit();return}

/* the page is served from app://anora/ (a fixed origin, so its saved settings and bookmarks stay put);
   downloaded files are under app://anora/_files/<dir>/... */
protocol.registerSchemesAsPrivileged([{scheme:"app",privileges:{standard:true,secure:true,supportFetchAPI:true,stream:true,corsEnabled:true}}]);
const FILES=()=>path.join(app.getPath("userData"),"files");
const DIRS={DATA:"data",CACHE:"cache",DOCUMENTS:"data",LIBRARY:"data"};
const fileOf=(directory,p)=>{const base=path.join(FILES(),DIRS[directory]||"data"),f=path.resolve(base,String(p||"").replace(/^\/+/,""));
  if(f!==base&&!f.startsWith(base+path.sep))throw new Error("bad path");return f};
const uriOf=(directory,p)=>`app://anora/_files/${DIRS[directory]||"data"}/${String(p||"").replace(/^\/+/,"").split(/[\\/]/).map(encodeURIComponent).join("/")}`;
/* app://anora/_files/data/audio/x.mp3 -> the file on disk (also accepts a bare relative path) */
function uriToFile(u){const m=/^app:\/\/anora\/_files\/([a-z]+)\/(.*)$/.exec(String(u||""));if(!m)throw new Error("bad uri");
  const dir=Object.keys(DIRS).find(k=>DIRS[k]===m[1])||"DATA";return fileOf(dir,decodeURIComponent(m[2]))}

const TYPES={".html":"text/html; charset=utf-8",".js":"text/javascript; charset=utf-8",".json":"application/json; charset=utf-8",".css":"text/css; charset=utf-8",
  ".woff2":"font/woff2",".woff":"font/woff",".ttf":"font/ttf",".otf":"font/otf",".png":"image/png",".jpg":"image/jpeg",".svg":"image/svg+xml",".mp3":"audio/mpeg",".webp":"image/webp"};
/* serves a file with Range support: the recitation seeks inside surah files, which needs 206 replies */
async function serve(file,req){
  let st;try{st=await fsp.stat(file);if(!st.isFile())throw 0}catch(e){return new Response("not found",{status:404})}
  const type=TYPES[path.extname(file).toLowerCase()]||"application/octet-stream",size=st.size;
  const h={"content-type":type,"accept-ranges":"bytes","cache-control":"no-cache"};
  const r=/bytes=(\d*)-(\d*)/.exec(req.headers.get("range")||"");
  if(r&&size){let a=r[1]===""?Math.max(0,size-(+r[2]||0)):+r[1],b=r[1]===""||r[2]===""?size-1:Math.min(size-1,+r[2]);
    if(a>b||a>=size)return new Response(null,{status:416,headers:{...h,"content-range":`bytes */${size}`}});
    return new Response(Readable.toWeb(fs.createReadStream(file,{start:a,end:b})),{status:206,headers:{...h,"content-length":String(b-a+1),"content-range":`bytes ${a}-${b}/${size}`}})}
  return new Response(Readable.toWeb(fs.createReadStream(file)),{status:200,headers:{...h,"content-length":String(size)}})}
function onApp(req){
  const u=new URL(req.url);let p=decodeURIComponent(u.pathname).replace(/^\/+/,"");
  if(u.host!=="anora")return new Response("not found",{status:404});
  if(p.startsWith("_files/")){try{return serve(uriToFile(`app://anora/${u.pathname.replace(/^\/+/,"")}`),req)}catch(e){return new Response("bad path",{status:400})}}
  if(!p)p="index.html";
  const f=path.resolve(WWW,p);if(!f.startsWith(WWW+path.sep))return new Response("bad path",{status:400});
  return serve(f,req)}

/* ---------- window size and place are kept between runs ---------- */
const STATE=()=>path.join(app.getPath("userData"),"window.json");
function loadState(){try{return JSON.parse(fs.readFileSync(STATE(),"utf8"))}catch(e){return {}}}
function saveState(w){try{if(w.isDestroyed())return;const s={...loadState(),maximized:w.isMaximized(),zoom:appWC().getZoomLevel()};
  if(!w.isMaximized()&&!w.isMinimized()&&!w.isFullScreen())s.bounds=w.getBounds();fs.writeFileSync(STATE(),JSON.stringify(s))}catch(e){}}
/* a saved place that is no longer on any screen (a monitor was unplugged) is ignored */
function onScreen(b){return b&&screen.getAllDisplays().some(d=>{const a=d.workArea;return b.x<a.x+a.width-80&&b.x+b.width>a.x+80&&b.y>=a.y-8&&b.y<a.y+a.height-60})}

let win=null,view=null;
/* the web contents that runs the app: the window itself on Linux, a view under the title bar on Windows */
const appWC=()=>view?view.webContents:win&&win.webContents;
const isFull=()=>!!(win&&(win.isFullScreen()||win.isSimpleFullScreen&&win.isSimpleFullScreen()));
function layout(){if(!win||!view)return;const [w,h]=win.getContentSize(),t=isFull()?0:TB;
  view.setBounds({x:0,y:t,width:w,height:Math.max(0,h-t)})}
/* on Windows the window's own page is the title bar (it gets the caption-button area as env(titlebar-area-*)) */
const tb=(ch,data)=>{try{if(view&&win&&!win.webContents.isDestroyed())win.webContents.send(ch,data)}catch(e){}};
/* the caption buttons follow the app: clear over Mica, or the app's bar colour on Windows 10 */
let look={dark:true,bar:"#12291f"};
function overlay(){if(!win||!WINFRAME)return;const sym=look.dark?"#ffffff":"#1b1b1b";
  try{win.setTitleBarOverlay({color:MICA?"#00000000":look.bar,symbolColor:sym,height:TB})}catch(e){}
  tb("tb-look",{...look,mica:MICA})}
function createWindow(){
  const st=loadState(),wa=screen.getPrimaryDisplay().workAreaSize;
  /* first run: a comfortable two-page size, centred */
  const def={width:Math.min(1400,Math.round(wa.width*.86)),height:Math.min(940,Math.round(wa.height*.9))};
  const b=onScreen(st.bounds)?st.bounds:def;
  const webPreferences={preload:path.join(__dirname,"preload.js"),contextIsolation:true,sandbox:true,nodeIntegration:false,spellcheck:false,
    /* the recitation keeps its ayah steps going while the window is minimised */
    backgroundThrottling:false};
  const frame=WINFRAME?{titleBarStyle:"hidden",titleBarOverlay:{color:MICA?"#00000000":look.bar,symbolColor:"#ffffff",height:TB},
    backgroundColor:MICA?"#00000000":look.bar,...(MICA?{backgroundMaterial:"mica"}:{}),
    webPreferences:{preload:path.join(__dirname,"preload-tb.js"),contextIsolation:true,sandbox:true,nodeIntegration:false,spellcheck:false}}
    :{backgroundColor:"#12291f",webPreferences};
  win=new BrowserWindow({...b,minWidth:480,minHeight:560,show:false,title:"أنورا",icon:ICON,autoHideMenuBar:true,...frame});
  win.setMenu(null);
  if(WINFRAME){
    /* the title bar: its own small page, so the app below it stays exactly the phone app */
    view=new WebContentsView({webPreferences});
    view.setBackgroundColor("#12291f");
    win.contentView.addChildView(view);
    win.webContents.loadFile(path.join(__dirname,"titlebar.html"));
    win.webContents.once("did-finish-load",()=>{overlay();tb("tb-title",{text:win.getTitle()});tb("tb-active",{on:win.isFocused()})});
    ["resize","maximize","unmaximize","enter-full-screen","leave-full-screen","restore"].forEach(e=>win.on(e,layout));layout();
    win.on("focus",()=>{tb("tb-active",{on:true});try{view.webContents.focus()}catch(e){}});
    win.on("blur",()=>tb("tb-active",{on:false}));
    /* the Windows right-click menu for text: in the search box, notes and anything selected */
    view.webContents.on("context-menu",(e,p)=>{const T=[];
      if(p.isEditable){const f=p.editFlags;T.push({label:"تراجع",role:"undo",enabled:f.canUndo},{type:"separator"},{label:"قص",role:"cut",enabled:f.canCut},
        {label:"نسخ",role:"copy",enabled:f.canCopy},{label:"لصق",role:"paste",enabled:f.canPaste},{type:"separator"},{label:"تحديد الكل",role:"selectAll"})}
      else if(p.selectionText&&p.selectionText.trim())T.push({label:"نسخ",role:"copy"});
      if(T.length)Menu.buildFromTemplate(T).popup({window:win})});
  }
  const wc=appWC();
  if(st.maximized)win.maximize();
  wc.once("did-finish-load",()=>{if(st.zoom)wc.setZoomLevel(st.zoom)});
  /* shown once the app has painted (on Windows the window itself loads nothing, so its view decides) */
  if(view)wc.once("did-finish-load",()=>{win.show();wc.focus()});else win.once("ready-to-show",()=>win.show());
  let t=null;const later=()=>{clearTimeout(t);t=setTimeout(()=>saveState(win),400)};
  ["resize","move","maximize","unmaximize"].forEach(e=>win.on(e,later));
  win.on("close",()=>saveState(win));
  win.on("enter-full-screen",()=>send("Window","full",{on:true}));
  win.on("leave-full-screen",()=>send("Window","full",{on:false}));
  /* Windows keys that a browser would handle: F11 full screen, Ctrl + / - / 0 zoom the whole window */
  wc.on("before-input-event",(e,i)=>{if(i.type!=="keyDown")return;const c=i.control||i.meta;
    if(i.key==="F11"){e.preventDefault();win.setFullScreen(!win.isFullScreen());return}
    if(c&&(i.key==="="||i.key==="+"||i.code==="NumpadAdd")){e.preventDefault();zoomBy(.5)}
    else if(c&&(i.key==="-"||i.code==="NumpadSubtract")){e.preventDefault();zoomBy(-.5)}
    else if(c&&(i.key==="0"||i.code==="Numpad0")){e.preventDefault();wc.setZoomLevel(0);saveState(win)}
    else if(c&&i.shift&&i.key.toLowerCase()==="i"&&!app.isPackaged)wc.toggleDevTools()});
  /* links (report a mistake, sources, licences) open in the default browser, never inside the app */
  wc.setWindowOpenHandler(({url})=>{if(/^https?:|^mailto:/.test(url))shell.openExternal(url);return {action:"deny"}});
  wc.on("will-navigate",(e,url)=>{if(!url.startsWith("app://anora/")){e.preventDefault();if(/^https?:|^mailto:/.test(url))shell.openExternal(url)}});
  wc.loadURL("app://anora/index.html");
}
function zoomBy(d){const wc=appWC(),z=Math.max(-3,Math.min(4,wc.getZoomLevel()+d));wc.setZoomLevel(z);saveState(win)}
const send=(pl,ev,data)=>{try{if(win&&!win.isDestroyed())appWC().send("cap-ev",pl,ev,data)}catch(e){}};
/* a command for the app (title bar search, taskbar buttons, jump list): the page runs it like its own button */
function cmd(c){if(!win)return;if(win.isMinimized())win.restore();win.show();win.focus();try{appWC().focus()}catch(e){}send("Window","cmd",{c})}
let pendingCmd=null;

/* ---------- the Capacitor stand-ins ---------- */
const H={};
/* surah downloads show on the taskbar button as a green progress bar */
const DL=new Map();
function dlBar(){if(!win||win.isDestroyed())return;let a=0,b=0;for(const v of DL.values()){a+=v.got;b+=v.len}
  try{win.setProgressBar(DL.size?(b?Math.min(1,a/b):2):-1)}catch(e){}}
H.Filesystem={
  async getUri({path:p,directory}){return {uri:uriOf(directory,p)}},
  async mkdir({path:p,directory}){await fsp.mkdir(fileOf(directory,p),{recursive:true});return {}},
  async rmdir({path:p,directory}){await fsp.rm(fileOf(directory,p),{recursive:true,force:true});return {}},
  async deleteFile({path:p,directory}){await fsp.rm(fileOf(directory,p),{force:true});return {}},
  async writeFile({path:p,directory,data,encoding}){const f=fileOf(directory,p);await fsp.mkdir(path.dirname(f),{recursive:true});
    await fsp.writeFile(f,encoding?String(data):Buffer.from(String(data),"base64"));return {uri:uriOf(directory,p)}},
  async stat({path:p,directory}){const s=await fsp.stat(fileOf(directory,p));return {type:s.isDirectory()?"directory":"file",size:s.size,mtime:s.mtimeMs,uri:uriOf(directory,p)}}};
H.FileTransfer={
  /* downloads to a .part file first, so a cut connection never leaves half a surah that looks complete */
  async downloadFile({url,path:to,progress}){
    if(!/^https:\/\//.test(String(url)))throw new Error("only https downloads");
    const f=uriToFile(to),part=f+".part";await fsp.mkdir(path.dirname(f),{recursive:true});
    const r=await net.fetch(url);if(!r.ok||!r.body)throw new Error("HTTP "+r.status);
    const len=+r.headers.get("content-length")||0,out=fs.createWriteStream(part);let got=0,last=0;const k=Symbol();DL.set(k,{got:0,len});
    try{for await(const chunk of Readable.fromWeb(r.body)){got+=chunk.length;if(!out.write(chunk))await new Promise(ok=>out.once("drain",ok));
        const n=Date.now();if(n-last>200){last=n;DL.get(k).got=got;dlBar();if(progress)send("FileTransfer","progress",{url,bytes:got,contentLength:len,lengthComputable:len>0})}}
      await new Promise((ok,no)=>out.end(e=>e?no(e):ok()))}
    catch(e){out.destroy();await fsp.rm(part,{force:true});throw e}
    finally{DL.delete(k);dlBar()}
    if(len&&got<len){await fsp.rm(part,{force:true});throw new Error("incomplete")}
    if(progress)send("FileTransfer","progress",{url,bytes:got,contentLength:len||got,lengthComputable:true});
    await fsp.rename(part,f);return {path:to}}};
/* reminders: timers in this process, shown as Windows notifications. They fire while the app runs (minimised is
   fine); the page schedules them again every time it opens. */
const timers=new Map();
const MAXT=2147483647;
function fireAt(id,when,fn){clearTimeout(timers.get(id));const d=when-Date.now();if(d<-60000)return;
  timers.set(id,setTimeout(()=>{if(when-Date.now()>1000)fireAt(id,when,fn);else fn()},Math.max(0,Math.min(MAXT,d))))}
function nextDaily(h,m){const t=new Date();t.setHours(h,m,0,0);if(t.getTime()<=Date.now()+1000)t.setDate(t.getDate()+1);return t.getTime()}
/* a weekly one: Capacitor's weekday is 1 for Sunday to 7 for Saturday */
function nextOn(on){if(!on.weekday)return nextDaily(on.hour,on.minute||0);const t=new Date();t.setHours(on.hour,on.minute||0,0,0);
  while((t.getDay()+1)!==on.weekday||t.getTime()<=Date.now()+1000)t.setDate(t.getDate()+1);return t.getTime()}
function show(n){
  if(!Notification.isSupported())return;
  const x=new Notification({title:String(n.title||"أنورا"),body:String(n.body||""),icon:ICON,silent:false});
  x.on("click",()=>{if(win){if(win.isMinimized())win.restore();win.show();win.focus()}
    send("LocalNotifications","localNotificationActionPerformed",{actionId:"tap",notification:{id:n.id,title:n.title,body:n.body,extra:n.extra||null}})});
  x.show()}
H.LocalNotifications={
  async checkPermissions(){return {display:Notification.isSupported()?"granted":"denied"}},
  async requestPermissions(){return {display:Notification.isSupported()?"granted":"denied"}},
  async createChannel(){return {}},
  async schedule({notifications}){for(const n of notifications||[]){const s=n.schedule||{};
      if(s.on&&s.on.hour!=null){const run=()=>{show(n);fireAt(n.id,nextOn(s.on),run)};fireAt(n.id,nextOn(s.on),run)}
      else if(s.at){fireAt(n.id,new Date(s.at).getTime(),()=>{timers.delete(n.id);show(n)})}
      else show(n)}
    return {notifications:(notifications||[]).map(n=>({id:n.id}))}},
  async cancel({notifications}){for(const n of notifications||[]){clearTimeout(timers.get(n.id));timers.delete(n.id)}return {}},
  async getPending(){return {notifications:[...timers.keys()].map(id=>({id}))}}};
/* the frame's light/dark follows the paper colour chosen in the app */
H.Window={
  async theme({dark,bar}){nativeTheme.themeSource=dark?"dark":"light";look={dark:!!dark,bar:/^#[0-9a-f]{6}$/i.test(bar||"")?bar:look.bar};overlay();thumbs();return {}},
  async title({text}){if(win&&text){win.setTitle(String(text).slice(0,200));tb("tb-title",{text:win.getTitle()})}return {}},
  /* the recitation on the taskbar: previous, play or pause, next under the window's thumbnail */
  /* a jump-list command this run was started with: the page asks once it has opened */
  async pending(){const c=pendingCmd;pendingCmd=null;return {c}},
  async player({show,on}){player={show:!!show,on:!!on};thumbs();return {}},
  async full({on}){if(win)win.setFullScreen(on==null?!win.isFullScreen():!!on);return {on:win?win.isFullScreen():false}},
  async zoom({d}){if(win){if(d===0)appWC().setZoomLevel(0);else zoomBy(d>0?.5:-.5)}return {}}};
let player={show:false,on:false};
const glyph=(n)=>{const dark=process.platform==="win32"?nativeTheme.shouldUseDarkColorsForSystemIntegratedUI:true;
  return nativeImage.createFromPath(path.join(__dirname,"build","thumb",`${n}-${dark?"w":"k"}.png`))};
function thumbs(){if(!win||process.platform!=="win32")return;
  try{win.setThumbarButtons(player.show?[
    {tooltip:"الآية السابقة",icon:glyph("prev"),click:()=>cmd("prev")},
    {tooltip:player.on?"إيقاف مؤقت":"استمع",icon:glyph(player.on?"pause":"play"),click:()=>cmd("play")},
    {tooltip:"الآية التالية",icon:glyph("next"),click:()=>cmd("next")}]:[])}catch(e){}}
/* the title bar's own requests: only from its page, only these commands */
ipcMain.on("tb-cmd",(e,c)=>{if(view&&e.sender===win.webContents&&["search","index"].includes(c))cmd(c)});
ipcMain.handle("cap",async(e,pl,m,json)=>{
  if(!win||e.sender!==appWC())throw new Error("not allowed");
  const fn=H[pl]&&H[pl][m];if(!fn)throw new Error(`${pl}.${m} is not available on Windows`);
  return fn(json?JSON.parse(json):{})});

/* the jump list (right-click on the taskbar button): open straight at search, the index or the adhkar */
const CMDS=["search","index","adhkar"];
const argCmd=argv=>{const a=(argv||[]).find(x=>/^--cmd=/.test(x));const c=a&&a.slice(6);return CMDS.includes(c)?c:null};
pendingCmd=argCmd(process.argv);
app.on("second-instance",(e,argv)=>{const c=argCmd(argv);if(c)cmd(c);else if(win){if(win.isMinimized())win.restore();win.show();win.focus()}});
function jumpList(){if(process.platform!=="win32"||process.windowsStore)return; /* a Store app's exe can't be started directly */
  const exe=process.env.PORTABLE_EXECUTABLE_FILE||process.execPath;
  try{app.setUserTasks([["search","البحث في القرآن","ابحث عن كلمة أو آية"],["index","فهرس السور","اذهب إلى سورة أو جزء"],["adhkar","الأذكار","أذكار الصباح والمساء وغيرها"]]
    .map(([c,title,description])=>({program:exe,arguments:"--cmd="+c,title,description,iconPath:exe,iconIndex:0})))}catch(e){}}
app.whenReady().then(()=>{
  protocol.handle("app",onApp);
  /* notifications and location (prayer times) are asked by the app itself; nothing else is granted */
  session.defaultSession.setPermissionRequestHandler((wc,perm,cb)=>cb(["notifications","geolocation","fullscreen","clipboard-sanitized-write","media"].includes(perm)));
  createWindow();jumpList();
  if(process.platform==="win32")nativeTheme.on("updated",thumbs)});
app.on("window-all-closed",()=>app.quit());
