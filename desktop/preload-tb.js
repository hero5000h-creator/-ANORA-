/* The title bar page (titlebar.html) gets only what it shows and the two commands it sends. */
"use strict";
const {contextBridge,ipcRenderer}=require("electron");
contextBridge.exposeInMainWorld("tbar",{
  on:(ch,fn)=>{if(["tb-title","tb-look","tb-active"].includes(ch)&&typeof fn==="function")ipcRenderer.on(ch,(e,d)=>fn(d))},
  cmd:c=>ipcRenderer.send("tb-cmd",String(c))});
