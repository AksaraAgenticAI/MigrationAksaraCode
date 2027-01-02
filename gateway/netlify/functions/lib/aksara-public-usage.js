"use strict";
/*
 * How much Aksara is used by everybody together, and nothing about anybody.
 *
 * During a week (Monday to Sunday, Malaysia time) there is one record: three counts and a bitmap that estimates how many different
 * phones were counted. A phone sets one of 4096 bits, chosen by a random salt of that week, so bits are shared and weeks cannot be
 * compared. When the week is over the salt and the bitmap are deleted and only the counts and the estimate remain.
 * Publish current and previous calendar weeks and cumulative counts. Small cohorts can reveal activity.
 * No content, model, provider, cost, place, address or identifier is part of it.
 * AKSARA_PUBLIC_USAGE=off stops counting and publishing.
 */
const {createHmac,randomBytes}=require("node:crypto");

const STORE="aksara-public-usage-v1",SUMMARY="summary",BITS=4096,KINDS=Object.freeze(["answers","speech","pictures"]);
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
  if(!row)continue;
  await change(blobs,SUMMARY,known=>{
   if(known&&known.last>=start)return null;
   const total=known?.total||empty(),week={start,phones:phones(row.seen)};
   for(const kind of KINDS){week[kind]=row[kind];total[kind]+=row[kind];}
   return {since:known?.since||start,last:start,week,total};
  });
  // A concurrent writer or exhausted CAS retries must never cost us an uncommitted week.
  const saved=(await blobs.getWithMetadata(SUMMARY,{type:"json",consistency:"strong"}))?.data;
  if(!saved||saved.last<start)throw Error("Usage rollover pending");
  await blobs.delete(key);
 }
}
async function summary({now=Date.now(),env=process.env}={}){
 if(!active(env))return null;
 const blobs=store();await close(blobs,now);
 const read=async key=>(await blobs.getWithMetadata(key,{type:"json",consistency:"strong"}))?.data;
 const start=weekOf(now),prior=weekOf(now-7*86400000);
 const [saved,current]=await Promise.all([read(SUMMARY),read("week/"+start)]);
 if(!saved&&!current)return null;
 const week={start,phones:current?phones(current.seen):0},total=empty();
 const previous={start:prior,phones:saved?.last===prior?saved.week.phones:0};
 for(const kind of KINDS){
  week[kind]=current?.[kind]??0;
  previous[kind]=saved?.last===prior?saved.week[kind]:0;
  total[kind]=(saved?.total[kind]??0)+week[kind];
 }
 return {since:saved?.since||start,week,previous,total};
}
module.exports={STORE,record,summary,weekOf,phones,openStore:()=>require("./aksara-ilmu").ledger.open(STORE)};
