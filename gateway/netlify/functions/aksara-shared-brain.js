"use strict";
// Single canonical Aksara identity and product knowledge.
// Source of truth: contracts/aksara-brain.json (generated copy below; see
// scripts/sync-aksara-brain.cjs). Always-on text is the compact CORE and
// PERSONA; CORE includes a compact map of the whole product, so no selection can
// make one module look like all of Aksara. Detailed knowledge is retrieved per
// request: Android selects section ids (local E5 fused with this same lexical
// ranking); this module ranks only when the client supplies no usable selection.
// AksaraBrain.kt mirrors rank() and shares its fixture. Nothing here gates a capability.
const brain=require("./lib/aksara-brain.generated.json");
const REVISION=brain.revision;
const PRODUCT_IDENTITY=brain.productIdentity;
const SECTIONS=Object.freeze(brain.knowledge.map(s=>Object.freeze({id:s.id,domain:s.domain,title:s.title,gist:s.gist,text:s.text})));
const BY_ID=new Map(SECTIONS.map(s=>[s.id,s]));
const CORE=brain.core.map(s=>s.text).join("\n");
const PERSONA=brain.persona.join("\n");
const MARKER="AKSARA SHARED BRAIN V"+REVISION;
const MAX_SELECTED=6,KNOWLEDGE_BUDGET=6000;
const OVERVIEW="overview",TOLD=0.05;

// Unknown ids are ignored, not rejected: a newer client must not break an older gateway.
// A selection made only of ids this revision does not know is no selection at all.
function validIds(value){
 if(!Array.isArray(value))return undefined;
 const known=[...new Set(value.filter(id=>typeof id==="string"&&BY_ID.has(id)))].slice(0,MAX_SELECTED);
 return known.length||!value.length?known:undefined;
}

const stem=word=>word.replace(/(?:nya|kan|lah|kah)$/,"").replace(/s$/,"");
// Compared after stemming, so the list is stemmed as well: "jelaskan" arrives here as "jela".
const STOP=new Set(("yang dan atau dengan untuk dalam pada dari ini itu ada adalah apa siapa mana bila macam bagaimana kenapa boleh tidak tak saya aku kau kita kami anda "+
 "hari berapa fungsi guna kena kalau dah lagi sini situ sekarang daripada oleh jadi punya use using get sampai hingga tolong cuba sila pasal tentang jelaskan terangkan sebenarnya nak kat dia tu "+
 "the and for with that this what who how why can are was were you your about from into have has not there does did tell give please explain when which any some").split(" ").map(stem));
function tokens(text){
 return String(text||"").toLowerCase().normalize("NFKD").replace(/[\u0300-\u036f]/g,"").split(/[^a-z0-9]+/)
  .map(stem).filter(t=>t.length>=3&&!STOP.has(t));
}
// Words that a section writes as a name: Bergamot, FFmpeg, host-key, SHA-256. Such a word is about the product also when
// the title and description leave it out, unlike an ordinary word that a section happens to use once.
function names(text){
 const out=new Set();
 for(const m of text.matchAll(/[A-Za-z0-9][A-Za-z0-9-]*/g)){
  const word=m[0],before=text.slice(0,m.index).trimEnd(),opens=!before||/[.!?:;"]$/.test(before);
  if(/\d|.[A-Z]|[A-Za-z]-[A-Za-z]/.test(word)||/^[A-Z]/.test(word)&&!opens)for(const t of tokens(word))out.add(t);
 }
 return out;
}
// The overview names every feature, so it is found by its title and description alone: a question about one feature
// belongs to that feature's own section.
const docs=SECTIONS.map((s,i)=>{
 const index=new Set(tokens(s.title+" "+s.gist));
 const list=tokens([s.title,s.title,s.gist,s.gist,s.text].join(" ")),tf=new Map();
 for(const t of list)if(i||index.has(t))tf.set(t,(tf.get(t)||0)+1);
 return {tf,index,names:names(s.text),length:list.length};
});
const average=docs.reduce((n,d)=>n+d.length,0)/docs.length;
const df=new Map();
for(const d of docs)for(const t of d.tf.keys())df.set(t,(df.get(t)||0)+1);
const idf=t=>Math.log(1+(docs.length-(df.get(t)||0)+0.5)/((df.get(t)||0)+0.5));
// "Explain Aksara" names the product and nothing in it. Every section mentions Aksara, so ranking would pick whichever
// repeats the name most; the answer is the overview.
const WHOLE=new Set("aksara app application aplikasi fungsi feature ciri terang explain describe introduce cerita kenal semua all ringka penuh lengkap".split(" "));
function wholeProduct(terms){return terms.includes("aksara")&&terms.every(t=>WHOLE.has(t));}
// Ranked retrieval fallback. A section is returned only with real lexical evidence:
// at least two distinct query terms or one term that is rare in the corpus, of which one names the section's own
// subject; or a rare name from its text; or a short question whose every content word is in its title and description.
function rank(query,{limit=4,min=3.2}={}){
 const terms=[...new Set(tokens(query))];
 if(!terms.length)return [];
 if(wholeProduct(terms))return [SECTIONS[0].id];
 const scored=[];
 docs.forEach((d,i)=>{
  let score=0,hits=0,rare=false,named=false,described=0;const parts=new Map();
  for(const t of terms){
   const f=d.tf.get(t);if(!f)continue;
   hits++;if(d.index.has(t))described++;if((df.get(t)||0)<=2)rare=true;
   if(d.names.has(t)&&(df.get(t)||0)<=3)named=true;
   const part=idf(t)*(f*2.2)/(f+1.2*(0.25+0.75*d.length/average));
   parts.set(t,part);score+=part;
  }
  if(score>=min&&(described?hits>=2||rare:named)||described===terms.length)scored.push({i,parts});
 });
 return broaden(cover(scored).map(i=>SECTIONS[i].id),limit);
}
// One question can ask about several features. A term that a chosen section is about counts for less when the
// next one is chosen, so each named subject gets its own section instead of several sections about the first.
function cover(scored){
 const left=[...scored],told=new Set(),out=[];
 while(left.length){
  let best=0,top=-1;
  left.forEach((row,n)=>{let score=0;for(const [t,part] of row.parts)score+=told.has(t)?part*TOLD:part;if(score>top){top=score;best=n;}});
  const [row]=left.splice(best,1);
  for(const t of row.parts.keys())if(docs[row.i].index.has(t))told.add(t);
  out.push(row.i);
 }
 return out;
}
// A question whose best match is the product overview is about the whole app: after
// the overview, take at most one section per domain instead of several from one module.
function broaden(ids,limit){
 const max=Math.min(limit,MAX_SELECTED);
 if(BY_ID.get(ids[0])?.domain!==OVERVIEW)return ids.slice(0,max);
 const seen=new Set(),out=[];
 for(const id of ids){
  const domain=BY_ID.get(id).domain;
  if(domain!==OVERVIEW&&seen.has(domain))continue;
  seen.add(domain);out.push(id);
  if(out.length===max)break;
 }
 return out;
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
// Product knowledge for a native request, apart from CORE so that the fixed text of a prompt can stay in front of it.
// Selection precedence: ids supplied by Android (semantic), otherwise lexical rank over the question and last user turn.
function knowledgeFor(r){
 let ids=Array.isArray(r?.knowledgeIds)?r.knowledgeIds:null;
 if(!ids&&r?.purpose==="chat"){
  const lastUser=[...(r.history||[])].reverse().find(m=>m.role==="user")?.content||"";
  const question=String(r.q||"");
  ids=wholeProduct(tokens(question))?rank(question):rank(question+" "+String(lastUser).slice(0,400));
 }
 return knowledgeText(ids);
}
// Callers that compose their own system prompt receive the compact core only.
function attach(system){return String(system||"").includes(MARKER)?String(system):CORE+"\n\n"+String(system||"");}
module.exports={REVISION,PRODUCT_IDENTITY,CORE,PERSONA,SECTIONS,MARKER,validIds,rank,knowledgeText,knowledgeFor,attach};
