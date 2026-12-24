/* Tilawa v6 as the harakat judge, as the phone's TilawaService runs it (src/tilawa/.../TilawaService.kt): a
   memorization session over the passage the reader is in, vowel classes only, and "$ayah:word:~heard" for each
   confirmed vowel mistake. For the follow-along replay (drive.js, FH_TILAWA). Keep the two the same. */
module.exports=async node=>{
  const {createTilawa}=await import(node);
  const T=await createTilawa({tier:"lite",telemetry:false,threads:1});
  const N=SURAH_AYAT,first=[0];for(const n of N)first.push(first[first.length-1]+n);
  const where=g=>{let s=1;while(first[s]<g)s++;return [s,g-first[s-1]]};
  let S=null,pass=null,out=[];
  const start=(g)=>{const [s,a]=where(g);S&&S.dispose();pass={s,from:a,to:Math.min(a+AHEAD,N[s-1])};
    S=T.startMemorization({surah:s,fromAyah:pass.from,toAyah:pass.to},{confirm:{after:"next-word"},pronunciation:{classes:CLASSES}});
    /* only a vowel said as another (the same number of sounds): a vowel heard missing or extra is mostly a stop on the
       word or the model's own slip (on the 96 splices every catch was a swap; dropping the rest took Mn's alerts 16 to 10) */
    S.subscribe(e=>{if(e.type!=="checker"||e.state!=="confirmed"||!CLASSES.includes(e.errorClass)||!e.observed||!e.expected||e.observed.length!==e.expected.length)return;
      const g=first[e.location.surah-1]+e.location.ayah;out.push("$"+g+":"+(e.location.word-1)+":~"+arabic(e.observed||""))})};
  return {
    place(key){const g=+key.split(":")[0],[s,a]=where(g);if(!S||s!==pass.s||a<pass.from||a>pass.to)start(g)},
    reset(){S&&S.dispose();S=null;pass=null},
    async push(v){if(!S)return [];await S.pushAudio(v,16000);const o=out;out=[];return o},
    async close(){S&&S.dispose();await T.dispose()}}};
const CLASSES=["short_vowel","long_vowel","vowel_length"],AHEAD=30;
/* how a word sounds in Tilawa's 45 symbols, back in Arabic letters with harakat (for «قُرئت: ...») */
const FOLD={"ɫ":"ل","ʀ":"ر","ŋ":"ن","ɱ":"م","Q":"ق","T":"ط","B":"ب","J":"ج","D":"د"},V={a:"\u064E",i:"\u0650",u:"\u064F"},L={"ā":"\u064Eا","ī":"\u0650ي","ū":"\u064Fو"};
function arabic(p){let o="",prev="";for(const c0 of p){const c=FOLD[c0]||c0;if(c==="§")continue;if(V[c]){o+=V[c];prev="";continue}if(L[c]){o+=L[c];prev="";continue}
  if(c===prev){o+="\u0651";prev="";continue}o+=c;prev=c}return o}
module.exports.arabic=arabic;
const SURAH_AYAT=[7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,3,6,3,5,4,5,6];
