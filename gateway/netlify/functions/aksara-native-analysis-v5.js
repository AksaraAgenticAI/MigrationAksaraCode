"use strict";
/* Native analysis: deterministic, bounded request-local computations. No inference or storage. */
const STOP=new Set("yang dan atau untuk dalam dengan pada dari kepada ini itu ialah adalah tidak boleh aku kau kerana sebagai juga akan suatu telah lebih mereka the and for with from that this are was were".split(" "));
function terms(text){return new Set((String(text||"").toLowerCase().match(/[\p{L}\p{N}]{3,}/gu)||[]).filter(x=>!STOP.has(x)).slice(0,1600));}
function document(question,text){
 const s=String(text||"").slice(0,40000);
 if(!s.trim())return {characters:0,sections:0,selected:[],scope:"supplied_text_only"};
 const q=terms(question);
 const chunks=[];
 for(let start=0;start<s.length;start+=1000){
  const value=s.slice(start,start+1200);
  const hits=[...terms(value)].filter(x=>q.has(x)).length;
  chunks.push({start,end:start+value.length,hits});
 }
 const selected=chunks.filter(x=>x.hits>0).sort((a,b)=>b.hits-a.hits||a.start-b.start).slice(0,4);
 return {characters:s.length,sections:chunks.length,selected,scope:"character_offsets_not_page_numbers"};
}
function decisionLedger(history){
 const categories={memory:/\b(memori|memory|privasi)\b/i,routing:/\b(gemini|groq|openrouter|routing|fallback|provider)\b/i,ui:/\b(ui|ikon|header|butang|settings|latar)\b/i,voice:/\b(voice|suara|aoede|mikrofon)\b/i,build:/\b(build|apk|merge|deploy|branch|alpine)\b/i,writing:/\b(puisi|sastera|diksi|rangkap|gaya)\b/i};
 const out=new Map();
 for(const row of (Array.isArray(history)?history:[]).slice(-24)){
  if(row?.role!=="user"||typeof row.content!=="string"||!/\b(jangan|jgn|kekalkan|ubah|tukar|pilih|revert|batalkan|default|maksud aku)\b/i.test(row.content))continue;
  for(const [id,re] of Object.entries(categories))if(re.test(row.content))out.set(id,{topic:id,excerpt:row.content.trim().slice(0,220)});
 }
 return [...out.values()].slice(0,6);
}
function graph(reply,refs){
 const sources=(Array.isArray(refs)?refs:[]).slice(0,6).map((x,i)=>({id:"s"+(i+1),url:x.url,title:x.title,extract:String(x.extract||"").slice(0,1200),words:terms(x.extract)}));
 const text=String(reply||"").slice(0,14000).replace(/\x60{3}[\s\S]*?\x60{3}/g,"");
 const claims=text.split(/(?<=[.!?])\s+|\n+/).map(x=>x.trim()).filter(x=>terms(x).size>=5).slice(0,12);
 const nodes=claims.map((claim,i)=>{
  const tokens=terms(claim);
  const matches=sources.map(s=>{
   const matchedTerms=[...tokens].filter(t=>s.words.has(t));
   const overlap=matchedTerms.length,linked=claim.includes(s.url);
   const lexical=overlap>=3&&overlap/tokens.size>=0.45;
   let evidenceExcerpt="";
   // The excerpt is emitted only for non-cited lexical matches. Tokenize each candidate sentence
   // once per source, and keep the first maximum (the old stable sort's tie-breaking).
   if(!linked&&lexical){
    const candidates=s.sentences??=s.extract.split(/(?<=[.!?])\s+|\n+/).filter(x=>x.trim().length>=20)
     .map(value=>({value,words:terms(value)}));
    let best=-1;
    for(const candidate of candidates){
     let shared=0;for(const token of tokens)if(candidate.words.has(token))shared++;
     if(shared>best){best=shared;evidenceExcerpt=candidate.value.trim().slice(0,360);}
    }
   }
   return {source:s.id,relation:linked?"cited":"lexical_overlap",overlap,linked,lexical,
    matchedTerms:lexical?matchedTerms.slice(0,12):[],evidenceExcerpt};
  }).filter(x=>x.linked||x.lexical);
  return {id:"c"+(i+1),text:claim.slice(0,240),edges:matches.map(({source,relation,overlap,matchedTerms,evidenceExcerpt})=>({source,relation,sharedTerms:overlap,matchedTerms,evidenceExcerpt}))};
 });
 const normalized=s=>String(s||"").toLowerCase().replace(/\s+/g," ").trim();
 const quoteChecks=[];
 for(const m of text.matchAll(/["“]([^"”\n]{24,250})["”]/g)){
  const phrase=normalized(m[1]),matches=sources.filter(s=>normalized(s.extract).includes(phrase)).map(s=>s.id);
  quoteChecks.push({matched:matches.length>0,sources:matches});
  if(quoteChecks.length>=12)break;
 }
 const conflictCandidates=[];
 const numbers=s=>new Set((String(s).match(/\b\d+(?:[.,]\d+)?\s*(?:%|ms\b|kg\b|gb\b|mb\b|km\b|tahun\b|seconds?\b|saat\b)/gi)||[]).map(x=>x.toLowerCase().replace(/\s+/g,"")));
 const excerpts=sources.flatMap(s=>s.extract.split(/(?<=[.!?])\s+|\n+/).filter(x=>x.length>=25).slice(0,5).map(text=>({source:s.id,text,tokens:terms(text),numbers:numbers(text)})));
 for(let i=0;i<excerpts.length&&conflictCandidates.length<8;i++)for(let j=i+1;j<excerpts.length&&conflictCandidates.length<8;j++){
  const a=excerpts[i],b=excerpts[j];
  if(a.source===b.source||a.numbers.size!==1||b.numbers.size!==1)continue;
  const av=[...a.numbers][0],bv=[...b.numbers][0];
  if(av===bv||av.replace(/^[\d.,]+/,"")!==bv.replace(/^[\d.,]+/,""))continue;
  const common=[...a.tokens].filter(t=>b.tokens.has(t)).length;
  if(common>=5&&common/Math.max(a.tokens.size,b.tokens.size)>=0.7)conflictCandidates.push({a:a.source,b:b.source,scope:"similar_text_different_quantity_review_required"});
 }
 const numericClaimChecks=nodes.map(node=>{
  const values=[...numbers(node.text)];
  if(!values.length)return null;
  const relevant=node.edges.filter(edge=>edge.relation==="lexical_overlap");
  const sourceNumbers=new Set(sources.filter(s=>relevant.some(edge=>edge.source===s.id)).flatMap(s=>[...numbers(s.extract)]));
  const found=values.filter(value=>sourceNumbers.has(value));
  return {claimId:node.id,values,matchedValues:found,status:found.length===values.length?"source_number_found":"no_matching_source_number",scope:"surface_number_match_not_fact_verification"};
 }).filter(Boolean);
 return {sources:sources.map(({id,url,title})=>({id,url,title})),claims:nodes,linkedClaims:nodes.filter(c=>c.edges.length).length,unlinkedClaims:nodes.filter(c=>!c.edges.length).length,quotesMatched:quoteChecks.filter(q=>q.matched).length,quotesUnmatched:quoteChecks.filter(q=>!q.matched).length,quoteChecks,numericClaimChecks,conflictCandidates:conflictCandidates.length,scope:"citation_and_text_alignment_not_entailment"};
}
function prompt(parts){
 const raw=parts.filter(x=>typeof x==="string"&&x.trim()),seen=new Set(),unique=[];
 for(const value of raw){const key=value.trim().replace(/\s+/g," ");if(!seen.has(key)){seen.add(key);unique.push(value.trim());}}
 const text=unique.join("\n");
 return {text,stats:{inputSections:raw.length,outputSections:unique.length,duplicates:raw.length-unique.length,characters:text.length}};
}
module.exports={document,decisionLedger,graph,prompt};

/** Exact decimals: a binary double turns 0.1 + 0.2 and whole numbers above 2^53 into something else. */
const DECIMAL=/^[+-]?(?:\d{1,40}(?:\.\d{1,40})?|\.\d{1,40})$/,MEAN_PLACES=12;
function units(cell,scale){
 const [whole,part=""]=cell.replace(/^[+-]/,"").split("."),n=BigInt(whole+part.padEnd(scale,"0"));
 return cell[0]==="-"?-n:n;
}
/** A JSON number where that is exactly the figure, otherwise its digits as text. */
function written(n,scale){
 const digits=(n<0n?-n:n).toString().padStart(scale+1,"0"),cut=digits.length-scale;
 const part=digits.slice(cut).replace(/0+$/,""),text=(n<0n?"-":"")+digits.slice(0,cut)+(part?"."+part:"");
 return String(Number(text))===text?Number(text):text;
}
function figures(cells){
 const scale=Math.max(...cells.map(x=>(x.split(".")[1]||"").length)),all=cells.map(x=>units(x,scale));
 let sum=0n,min=all[0],max=all[0];
 for(const n of all){sum+=n;if(n<min)min=n;if(n>max)max=n;}
 // Half to even, as the app rounds it.
 const count=BigInt(all.length),places=Math.max(scale,MEAN_PLACES),share=sum*10n**BigInt(places-scale),size=share<0n?-share:share;
 let mean=size/count;const twice=size%count*2n;
 if(twice>count||twice===count&&mean%2n===1n)mean++;
 return {count:all.length,min:written(min,scale),max:written(max,scale),sum:written(sum,scale),mean:written(share<0n?-mean:mean,places),...(twice?{meanRounded:true}:{})};
}
/** Bounded CSV/TSV analysis: no formulas or execution; quoted fields/newlines supported. */
const TABLE_CHARS=40000;
function table(input){
 // The app has calculated the whole file; a second profile of the rows that were sent would contradict it.
 if(String(input||"").includes("[Table calculated on the phone from the whole file"))return null;
 // The app marks where each attached document begins and ends. Several documents are not one table.
 const supplied=String(input||""),body=supplied.replace(/^\[DOKUMEN: [^\n]*\]\n/,""),marked=body!==supplied;
 const ended=body.endsWith("\n[TAMAT DOKUMEN]"),full=ended?body.slice(0,body.lastIndexOf("\n[TAMAT DOKUMEN]")):body;
 if(marked&&full.includes("[TAMAT DOKUMEN]"))return null;
 const s=full.slice(0,TABLE_CHARS);
 // An app that cuts between rows stops short of the limit by less than one row.
 const longestRow=s.split("\n").reduce((n,row)=>Math.max(n,row.length+1),0);
 const truncated=marked&&!ended||supplied.length+longestRow>=TABLE_CHARS;
 const first=s.split(/\r?\n/,1)[0]||"";
 const delimiter=first.includes("\t")?"\t":first.includes(",")?",":null;
 if(!delimiter)return null;
 const data=[];let row=[],field="",quoted=false;
 function endField(){row.push(field);field="";}
 // A blank line is no record; one with separators is, except as spacing before the column names.
 function endRow(){endField();if(row.some(x=>x.trim())||data.length&&row.length>1)data.push(row);row=[];}
 for(let i=0;i<s.length;i++){
  const c=s[i];
  if(c==='"'){if(quoted&&s[i+1]==='"'){field+='"';i++;}else if(quoted||field==="")quoted=!quoted;else field+=c;}
  else if(!quoted&&c===delimiter)endField();
  else if(!quoted&&(c==="\n"||c==="\r")){if(c==="\r"&&s[i+1]==="\n")i++;endRow();}
  else field+=c;
  if(row.length>30||field.length>8000)return null;
 }
 if(quoted)return null;
 if(field.length||row.length)endRow();
 const header=data.shift();
 if(!header||header.length<2||data.length<1||header.length>30||data.some(r=>r.length!==header.length))return null;
 const stats=header.map((name,i)=>{
  const cells=data.map(r=>r[i].trim()),present=cells.filter(Boolean);
  const numeric=present.length>0&&present.every(x=>DECIMAL.test(x));
  return {name:name.slice(0,100),missing:cells.length-present.length,numeric,
    ...(numeric?figures(present):{})};
 });
 return {rows:data.length,columns:header.length,stats,scope:"bounded_supplied_text_first_row_header",possiblyTruncated:truncated};
}
module.exports.table=table;
