/* Test pages: the app's code lives in www/app.js (tools/build.py). A test copies it with its own object of inner
   functions added right after a fixed line of the app, and a copy of index.html that loads that copy:
   www/<name>.html + www/<name>-app.js. hook(WWW,name,code) returns the two paths; remove them when done. */
const fs=require("fs"),path=require("path");
const POINT='recUI();audData(reciter).then(d=>{if(!aud)aud=d});';
module.exports=function hook(WWW,name,code){
  const js=fs.readFileSync(path.join(WWW,"app.js"),"utf8"),html=fs.readFileSync(path.join(WWW,"index.html"),"utf8");
  if(!js.includes(POINT))throw new Error("test hook point not found in www/app.js");
  if(!html.includes('<script src="app.js"></script>'))throw new Error("www/index.html does not load app.js");
  const J=path.join(WWW,name+"-app.js"),H=path.join(WWW,name+".html");
  fs.writeFileSync(J,js.replace(POINT,POINT+code));
  fs.writeFileSync(H,html.replace('<script src="app.js"></script>',`<script src="${name}-app.js"></script>`));
  return [H,J]};
