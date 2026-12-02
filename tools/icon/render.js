// usage: node render.js <bg: green|navy> <outdir>
const {chromium}=require('playwright');const fs=require('fs');const path=require('path');
const BG=process.argv[2]||'green', OUT=process.argv[3];
(async()=>{const b=await chromium.launch();const p=await b.newPage();
await p.setContent('<html><body style="margin:0;background:transparent"></body></html>');
await p.addScriptTag({path:path.join(__dirname,'icons.js')});
async function shot(mode,px,shape,file){
  await p.setViewportSize({width:px,height:px});
  await p.evaluate(({mode,px,shape,BG})=>{
    document.body.innerHTML=`<div id="w" style="width:${px}px;height:${px}px;overflow:hidden;border-radius:${shape==='round'?'50%':shape==='sq'?'22%':'0'}">${iconLamp('x',BG)}</div>`;
    const s=document.querySelector('svg');s.setAttribute('width',px);s.setAttribute('height',px);
    const rect=s.querySelector(':scope > rect');
    if(mode==='fg'||mode==='mono')rect.remove();
    if(mode==='bg'){[...s.children].forEach(c=>{if(c.tagName!=='defs'&&c!==rect)c.remove()})}
    if(mode==='mono'){s.querySelectorAll('[fill^="url(#glow"]').forEach(e=>e.remove());
      s.querySelectorAll('*').forEach(e=>{const f=e.getAttribute('fill');if(f&&f!=='none')e.setAttribute('fill','#fff');const st=e.getAttribute('stroke');if(st&&st!=='none')e.setAttribute('stroke','#fff')});}
  },{mode,px,shape,BG});
  fs.mkdirSync(path.dirname(file),{recursive:true});
  await p.screenshot({path:file,omitBackground:true,clip:{x:0,y:0,width:px,height:px}});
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
await shot('full',1024,'none',OUT+'/ios/App/App/Assets.xcassets/AppIcon.appiconset/AppIcon-512@2x.png');
await shot('full',512,'sq',OUT+'/desktop/build/icon.png');
await shot('full',256,'sq',OUT+'/_ico256.png');
await shot('full',512,'none',OUT+'/_play512.png');
await b.close()})();
