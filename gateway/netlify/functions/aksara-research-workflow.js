"use strict";
const {publicReferences}=require("./antara-free-research");
const Security=require("./aksara-security-shield");
const PublicUrl=require("./aksara-public-url");
function curate(sources){
 const urls=new Set(),safe=[];
 for(const s of Array.isArray(sources)?sources:[]){
  if(typeof s?.url!=="string"||!/^https:\/\/(?:ms|en)\.wikipedia\.org\/wiki\//i.test(s.url)||urls.has(s.url))continue;
  const snippet=Security.allowed(s.extract,950);
  if(!snippet||!s.title)continue;
  urls.add(s.url);
  safe.push({id:"WIKI-"+(safe.length+1),title:Security.allowed(s.title,140),url:s.url,extract:snippet,kind:"encyclopedia",verifiedLive:false});
  if(safe.length===4)break;
 }
 return safe;
}
// Only carry a public URL from recent user messages when the user asks to visit it.
function isWikipediaRequest(question){return /\b(?:wikipedia|ensiklopedia)\b/i.test(String(question||""));}
function followUpUrl(question,history){
 const q=String(question||"").trim();
 if(q.length<3||q.length>180||PublicUrl.extractUrl(q)||
   /\b(?:jangan|tak\s+(?:nak|perlu)|tidak\s+(?:mahu|perlu)|don't|never)\b/i.test(q))return null;
 const wantsWeb=/(?:\b(?:buka|baca|lawat|layari|melayari|masuk|tengok|lihat|review|semak|audit|periksa|analisis|check)\b.{0,55}\b(?:web|website|laman|link|pautan|url)\b|\b(?:web|website|laman|link|pautan|url)\b.{0,35}\b(?:tadi|itu|tu|tersebut)\b|^(?:review|audit|buka|baca|masuk|semak|tengok|lihat)\s+(?:yang\s+)?(?:tadi|tu|itu)\b)/i.test(q);
 if(!wantsWeb||!Array.isArray(history))return null;
 for(const turn of history.slice(-18).reverse()){
  if(turn?.role!=="user"||typeof turn.content!=="string")continue;
  const url=PublicUrl.extractUrl(turn.content);
  if(url)return url;
 }
 return null;
}
async function research(question,intent,{enabled=true,attachment=false,account=false,privateContext=false,signal}={}){
 if(!enabled)return {sources:[],status:"disabled"};
 if(intent?.sensitive||attachment||account||privateContext)return {sources:[],status:"not-eligible"};
 // Explicit encyclopedia requests must not be diverted to generic snippet search.
 if(!intent?.hasLink&&isWikipediaRequest(question)){
  const refs=await publicReferences(question,intent,attachment,account);
  const sources=curate(refs);
  return {sources,status:sources.length?"encyclopedia":"unverified"};
 }
 if(intent?.hasLink||intent?.search)return {sources:[],status:"provider_research_required"};
 const refs=await publicReferences(question,intent,attachment,account);
 const sources=curate(refs);
 return {sources,status:sources.length?"encyclopedia":"unverified"};
}
function guidance(out){
 if(out?.status==="page-read")return "Gunakan teks halaman sebenar yang diberikan. Jangan dakwa menguji rupa visual, JavaScript atau prestasi laman.";
 if(out?.status==="grounded-search"||out?.status==="provider-search")return "Gunakan hasil carian provider dan sumber yang benar-benar dipulangkan. Bezakan sintesis carian daripada pembacaan halaman penuh.";
 if(out?.status==="encyclopedia")return "Rujukan ensiklopedia bukan laporan berita langsung. Petik URL hanya jika sumber menyokong dakwaan.";
 return "Tiada sumber luaran yang disahkan. Jangan mereka URL atau fakta semasa; nyatakan batas semakan live.";
}
module.exports={curate,followUpUrl,isWikipediaRequest,research,guidance};
