"use strict";
/*
 * How much Aksara is used by everybody together, and nothing about anybody.
 *
 * During a week (Monday to Sunday, Malaysia time) there is one record: three counts and a bitmap that estimates how many different
 * phones were counted. A phone sets one of 4096 bits, chosen by a random salt of that week, so bits are shared and weeks cannot be
 * compared. When the week is over the salt and the bitmap are deleted and only the counts and the estimate remain.
 * A week with fewer than MINIMUM phones is deleted uncounted. What is published is a finished week and the sum of finished weeks,
 * rounded down to tens or two digits. No content, model, provider, cost, place, address or identifier is part of it.
 * AKSARA_PUBLIC_USAGE=off stops counting and publishing.
 */
const {createHmac,randomBytes}=require("node:crypto");
const Ilmu=require("./aksara-ilmu");
const STORE="aksara-public-usage-v1",SUMMARY="summary",BITS=4096,MINIMUM=20,KINDS=Object.freeze(["answers","speech","pictures"]);
const active=(env=process.env)=>String(env.AKSARA_PUBLIC_USAGE||"").trim().toLowerCase()!=="off";
const local=now=>new Date(now+8*3600000),day=now=>local(now).toISOString().slice(0,10);
const weekOf=now=>day(now-((local(now).getUTCDay()+6)%7)*86400000);
const store=()=>module.exports.openStore();
async function change(blobs,key,action){
 for(let attempt=0;attempt<6;attempt++){
  const entry=await blobs.getWithMetadata(key,{type:"json",consistency:"strong"}),next=action(entry?.data||null);
  if(!next||(await blobs.setJSON(key,next,entry?{onlyIfMatch:entry.etag}:{onlyIfNew:true})).modified)return !entry&&!!next;
 }
 return false;
}
const empty=()=>({answers:0,speech:0,pictures:0});
/** Counts [amount] of [kind] for the caller [key], which is used for one bit and not kept. Never fails and is never waited for by an answer. */
async function record(kind,key,{amount=1,now=Date.now(),env=process.env}={}){
 if(!active(env)||!KINDS.includes(kind)||!key||!(amount>0))return;
 try{
  const blobs=store(),week=weekOf(now);
  const first=await change(blobs,"week/"+week,known=>{
   const row=known||{...empty(),salt:randomBytes(16).toString("base64url"),seen:Buffer.alloc(BITS/8).toString("base64")};
   const seen=Buffer.from(row.seen,"base64"),bit=createHmac("sha256",row.salt).update(String(key)).digest().readUInt32BE(0)%BITS;
   seen[bit>>3]|=1<<(bit&7);
   return {...row,[kind]:row[kind]+Math.min(1000,Math.floor(amount)),seen:seen.toString("base64")};
  });
  if(first)await close(blobs,now);
 }catch(error){console.warn("[aksara-usage] not counted",String(error?.name||"Error").slice(0,40));}
}
/** Linear counting: a few phones on the same bit are allowed for. */
function phones(seen){
 let free=0;for(const byte of Buffer.from(seen,"base64"))for(let i=0;i<8;i++)if(!(byte>>i&1))free++;
 return Math.round(-BITS*Math.log(Math.max(1,free)/BITS));
}
/** Adds every finished week to the summary once, and deletes what it was counted with. */
async function close(blobs,now){
 const current="week/"+weekOf(now),{blobs:rows}=await blobs.list({prefix:"week/"});
 for(const {key} of rows.filter(row=>row.key<current).sort((a,b)=>a.key<b.key?-1:1)){
  const row=(await blobs.getWithMetadata(key,{type:"json",consistency:"strong"}))?.data,start=key.slice(5);
  if(row&&phones(row.seen)>=MINIMUM)await change(blobs,SUMMARY,known=>{
   if(known&&known.last>=start)return null;
   const total=known?.total||empty(),week={start,phones:phones(row.seen)};
   for(const kind of KINDS){week[kind]=row[kind];total[kind]+=row[kind];}
   return {since:known?.since||start,last:start,week,total};
  });
  await blobs.delete(key);
 }
}
/** Two digits at most and never finer than ten, rounded down; what is smaller than the group says nothing. */
function coarse(value){
 if(!(value>=MINIMUM))return undefined;
 const unit=Math.max(10,10**(Math.floor(Math.log10(value))-1));return Math.floor(value/unit)*unit;
}
const shown=row=>Object.fromEntries(Object.entries(row).map(([name,value])=>[name,coarse(value)]).filter(([,value])=>value!==undefined));
/** What everybody may see, or null while there is nothing to show. */
async function summary({now=Date.now(),env=process.env}={}){
 if(!active(env))return null;
 const blobs=store();await close(blobs,now);
 const row=(await blobs.getWithMetadata(SUMMARY,{type:"json",consistency:"strong"}))?.data;
 if(!row)return null;
 const {start,...counts}=row.week;
 return {since:row.since,week:{start,...shown(counts)},total:shown(row.total)};
}
module.exports={STORE,MINIMUM,record,summary,weekOf,coarse,phones,openStore:()=>Ilmu.ledger.open(STORE)};
