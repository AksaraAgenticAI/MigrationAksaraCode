"use strict";
/* Evidence relevance ranks excerpts, never source truth or claim verification. */
const Evidence=require("./aksara-evidence-audit");
const Security=require("./aksara-security-shield");
const words=s=>new Set(String(s||"").toLowerCase().match(/[\p{L}\p{N}]{3,}/gu)||[]);
function rank(question,sources){
 const q=words(question),seen=new Set();
 return (Array.isArray(sources)?sources:[]).slice(0,24).map(s=>{
  const url=Evidence.safeUrl(s?.url),title=Security.allowed(s?.title,140),extract=Security.allowed(s?.extract,s?.kind==="native-page"?3600:1200);
  if(!url||!title||seen.has(url))return null;seen.add(url);
  const overlap=[...words(title+" "+extract)].filter(x=>q.has(x)).length;
  return {...s,url,title,extract,relevance:overlap,host:new URL(url).hostname.toLowerCase().replace(/^www\./,"")};
 }).filter(Boolean).sort((a,b)=>{
  const ar=Number.isFinite(a.rerankScore),br=Number.isFinite(b.rerankScore);
  // One total ordering even with incomplete provider scores. Unscored sources
  // retain lexical relevance order instead of comparing incompatible metrics.
  return Number(br)-Number(ar)||(ar&&br?b.rerankScore-a.rerankScore:0)||
    b.relevance-a.relevance||a.url.localeCompare(b.url);
 }).slice(0,6);
}
function coverage(reply,refs){
 const available=new Set(refs.map(s=>s.url));
 const cited=[...new Set(String(reply||"").match(/https:\/\/[^\s<>\])]+/g)||[])].map(x=>x.replace(/[.,;]+$/,""));
 return {knownCitations:cited.filter(x=>available.has(x)).length,unmatchedCitations:cited.filter(x=>!available.has(x)).length,sourceHosts:new Set(refs.map(s=>s.host)).size,excerptSources:refs.filter(s=>s.extract).length,scope:"citation_alignment_not_truth_verification"};
}
module.exports={rank,coverage};
