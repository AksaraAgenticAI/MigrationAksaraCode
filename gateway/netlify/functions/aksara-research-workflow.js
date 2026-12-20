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
async function research(question,intent,{enabled=true,attachment=false,account=false,privateContext=false,signal}={}){
 if(!enabled)return {sources:[],status:"disabled"};
 if(intent?.sensitive||attachment||account||privateContext)return {sources:[],status:"not-eligible"};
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
module.exports={curate,research,guidance};
