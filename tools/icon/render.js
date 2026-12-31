// usage: node tools/icon/render.js <bg: green|navy> <repo root>
// Renders every app icon from iconLampBold() in icons.js: Android adaptive + legacy + splash,
// iOS, desktop (png, ico source), Microsoft Store tiles, website icons and the Play 512 icon.
const {chromium}=require('playwright');const fs=require('fs');const path=require('path');
const BG=process.argv[2]||'green', OUT=process.argv[3]||'.';
const SPLASH='#12291f';            // splash screen colour (same as before)
(async()=>{const b=await chromium.launch();const p=await b.newPage();
await p.setContent('<html><body style="margin:0;background:transparent"></body></html>');
await p.addScriptTag({path:path.join(__dirname,'icons.js')});
// mode: full | fg | bg | mono ; shape: none | sq (22% corners) | round
async function shot(mode,px,shape,file,{w=px,h=px,fill=null,tile=px,small=false}={}){
  await p.setViewportSize({width:w,height:h});
  await p.evaluate(({mode,tile,shape,BG,w,h,fill,small})=>{
    const svg=iconLampBold('x',BG,mode==='mono',small);
    document.body.innerHTML=`<div style="width:${w}px;height:${h}px;display:flex;align-items:center;justify-content:center;background:${fill||'transparent'}"><div id="t" style="width:${tile}px;height:${tile}px;overflow:hidden;border-radius:${shape==='round'?'50%':shape==='sq'?'22%':'0'}">${svg}</div></div>`;
    const s=document.querySelector('svg');s.setAttribute('width',tile);s.setAttribute('height',tile);s.style.display='block';
    // non-adaptive icons show the same 72 dp middle that Android launchers show
    if(mode==='full'||mode==='art')s.setAttribute('viewBox','18 18 72 72');
    const rect=s.querySelector(':scope > rect');
    if(mode==='fg'||mode==='mono'||mode==='art')rect.remove();
    if(mode==='bg'){[...s.children].forEach(c=>{if(c.tagName!=='defs'&&c!==rect)c.remove()})}
  },{mode,tile,shape,BG,w,h,fill,small});
  fs.mkdirSync(path.dirname(file),{recursive:true});
  await p.screenshot({path:file,omitBackground:!fill,clip:{x:0,y:0,width:w,height:h}});
}
const R=OUT+'/android/app/src/main/res/';
const dens={mdpi:1,hdpi:1.5,xhdpi:2,xxhdpi:3,xxxhdpi:4};
for(const [d,k] of Object.entries(dens)){
  await shot('full',48*k,'sq',R+`mipmap-${d}/ic_launcher.png`);
  await shot('full',48*k,'round',R+`mipmap-${d}/ic_launcher_round.png`);
  await shot('fg',108*k,'none',R+`mipmap-${d}/ic_launcher_foreground.png`);
  await shot('bg',108*k,'none',R+`mipmap-${d}/ic_launcher_background.png`);
  await shot('mono',108*k,'none',R+`mipmap-${d}/ic_launcher_monochrome.png`);
}
// launch splash: the icon tile, 31% of the short side, centred on the splash colour
const splash={mdpi:[320,480],hdpi:[480,800],xhdpi:[720,1280],xxhdpi:[960,1600],xxxhdpi:[1280,1920]};
for(const [d,[sw,sh]] of Object.entries(splash)){
  const t=Math.round(Math.min(sw,sh)*0.3125);
  await shot('full',0,'sq',R+`drawable-port-${d}/splash.png`,{w:sw,h:sh,fill:SPLASH,tile:t});
  await shot('full',0,'sq',R+`drawable-land-${d}/splash.png`,{w:sh,h:sw,fill:SPLASH,tile:t});
}
await shot('full',0,'sq',R+'drawable/splash.png',{w:480,h:320,fill:SPLASH,tile:100});
await shot('full',1024,'none',OUT+'/ios/App/App/Assets.xcassets/AppIcon.appiconset/AppIcon-512@2x.png');
await shot('full',512,'sq',OUT+'/desktop/build/icon.png');
await shot('full',256,'sq',OUT+'/_ico256.png');
for(const n of [16,24,32])await shot('full',n,'sq',OUT+`/_ico${n}.png`,{small:true});
// Microsoft Store tiles (rounded tile on transparent, inset as before)
const A=OUT+'/desktop/build/appx/';
await shot('full',44,'sq',A+'Square44x44Logo.png');
await shot('full',50,'sq',A+'StoreLogo.png');
await shot('full',0,'sq',A+'SmallTile.png',{w:71,h:71,tile:56});
await shot('full',0,'sq',A+'Square150x150Logo.png',{w:150,h:150,tile:114});
await shot('full',0,'sq',A+'LargeTile.png',{w:310,h:310,tile:217});
await shot('art',0,'none',A+'Wide310x150Logo.png',{w:310,h:150,fill:'#0b2f24',tile:120});
// website and Google Play
await shot('full',192,'none',OUT+'/docs/img/icon.png');
await shot('full',64,'none',OUT+'/docs/img/favicon.png');
await shot('full',512,'none',OUT+'/store/play/icon-512.png');
await b.close()})();
