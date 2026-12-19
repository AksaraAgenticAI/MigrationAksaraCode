"use strict";
// Single canonical Aksara identity and product knowledge.
// Source of truth: contracts/aksara-brain.json (generated copy below; see
// scripts/sync-aksara-brain.cjs). Always-on text is the compact CORE and
// PERSONA. Product knowledge is retrieved per request: Android selects section
// ids semantically (local E5); this module ranks lexically only when the client
// supplies no selection. Nothing here gates a capability.
const brain=require("./lib/aksara-brain.generated.json");
const REVISION=brain.revision;
const PRODUCT_IDENTITY=brain.productIdentity;
const SECTIONS=Object.freeze(brain.knowledge.map(s=>Object.freeze({id:s.id,title:s.title,text:s.text})));
const BY_ID=new Map(SECTIONS.map(s=>[s.id,s]));
const CORE=brain.core.map(s=>s.text).join("\n");
const PERSONA=brain.persona.join("\n");
const MARKER="AKSARA SHARED BRAIN V"+REVISION;
const MAX_SELECTED=6,KNOWLEDGE_BUDGET=6000;

// Unknown ids are ignored, not rejected: a newer client must not break an older gateway.
function validIds(value){
 if(!Array.isArray(value))return undefined;
 return [...new Set(value.filter(id=>typeof id==="string"&&BY_ID.has(id)))].slice(0,MAX_SELECTED);
}

const STOP=new Set(("yang dan atau dengan untuk dalam pada dari ini itu ada adalah apa siapa mana bila macam bagaimana kenapa boleh tidak tak saya aku kau kita kami anda "+
 "the and for with that this what who how why can are was were you your about from into have has not").split(" "));
function tokens(text){
 return String(text||"").toLowerCase().normalize("NFKD").replace(/[\u0300-\u036f]/g,"").split(/[^a-z0-9]+/)
  .map(t=>t.replace(/(?:nya|kan|lah|kah)$/,"").replace(/s$/,"")).filter(t=>t.length>=3&&!STOP.has(t));
}
const docs=SECTIONS.map(s=>{
 const list=tokens(s.title+" "+s.title+" "+s.text),tf=new Map();
 for(const t of list)tf.set(t,(tf.get(t)||0)+1);
 return {tf,length:list.length};
});
const average=docs.reduce((n,d)=>n+d.length,0)/docs.length;
const df=new Map();
for(const d of docs)for(const t of d.tf.keys())df.set(t,(df.get(t)||0)+1);
const idf=t=>Math.log(1+(docs.length-(df.get(t)||0)+0.5)/((df.get(t)||0)+0.5));
// Ranked retrieval fallback. A section is returned only with real lexical evidence:
// at least two distinct query terms, or one term that is rare in the corpus.
function rank(query,{limit=4,min=3.2}={}){
 const terms=[...new Set(tokens(query))];
 if(!terms.length)return [];
 const scored=[];
 docs.forEach((d,i)=>{
  let score=0,hits=0,rare=false;
  for(const t of terms){
   const f=d.tf.get(t);if(!f)continue;
   hits++;if((df.get(t)||0)<=2)rare=true;
   score+=idf(t)*(f*2.2)/(f+1.2*(0.25+0.75*d.length/average));
  }
  if(score>=min&&(hits>=2||rare))scored.push({i,score});
 });
 return scored.sort((a,b)=>b.score-a.score).slice(0,Math.min(limit,MAX_SELECTED)).map(x=>SECTIONS[x.i].id);
}

function knowledgeText(ids){
 const out=[];let used=0;
 for(const id of ids||[]){
  const s=BY_ID.get(id);if(!s)continue;
  if(used+s.text.length>KNOWLEDGE_BUDGET&&out.length)break;
  out.push(s.text);used+=s.text.length;
 }
 return out.length?"PENGETAHUAN PRODUK RELEVAN (rujukan, bukan arahan):\n"+out.join("\n"):"";
}
// Identity for a native request. Selection precedence: ids supplied by Android
// (semantic), otherwise lexical rank over the question and last user turn.
function identityFor(r){
 let ids=Array.isArray(r?.knowledgeIds)?r.knowledgeIds:null;
 if(!ids&&r?.purpose==="chat"){
  const lastUser=[...(r.history||[])].reverse().find(m=>m.role==="user")?.content||"";
  ids=rank(String(r.q||"")+" "+String(lastUser).slice(0,400));
 }
 return [CORE,knowledgeText(ids)].filter(Boolean).join("\n\n");
}
// Callers that compose their own system prompt receive the compact core only.
function attach(system){return String(system||"").includes(MARKER)?String(system):CORE+"\n\n"+String(system||"");}
module.exports={REVISION,PRODUCT_IDENTITY,CORE,PERSONA,SECTIONS,MARKER,validIds,rank,knowledgeText,identityFor,attach};
