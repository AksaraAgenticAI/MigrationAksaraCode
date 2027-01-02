'use strict';
const {say}=require('./app-language');
// Strongly consistent compare-and-swap ledger across Netlify instances.
// Stores only daily counters, salted IP hashes and short leases; never prompts/images.
const {createHash,randomUUID}=require('node:crypto');
const Auth=require('./aksara-auth');
const failure=(message,status=503,retryAfter=60)=>Object.assign(new Error(message),{status,retryAfter});
async function reserve(event,cost,kind='image',deps={}){
 const store=deps.store;
 if(!store)throw failure(say('Studio\'s budget control is not connected.','Kawalan bajet Studio belum disambungkan.'));
 const now=deps.now||Date.now(),day=new Date(now).toISOString().slice(0,10),key='day/'+day;
 // A verified installation token keys the quota per installation; shared carrier IPs no longer share one allowance.
 const who=await Auth.resolve(event,deps.env||process.env,now),denied=Auth.gate(who);
 if(denied)throw failure(denied.error,denied.status,0);
 const ip=who.key.slice(0,80);
 // The per-installation hash is salted with a dedicated secret; no provider credential is reused.
 const salt=String((deps.env||process.env).STUDIO_HASH_SALT||'');
 if(salt.length<16)throw failure(say('Studio\'s budget control is not set up (STUDIO_HASH_SALT).','Kawalan bajet Studio belum dikonfigurasi (STUDIO_HASH_SALT).'));
 const maxLeases=Math.min(16,Math.max(1,Math.floor(Number((deps.env||process.env).STUDIO_MAX_LEASES)||2)));
 const hash=createHash('sha256').update(day+'|'+ip+'|'+salt).digest('hex').slice(0,24);
 const configured=process.env.STUDIO_DAILY_NEURONS;
 const id=randomUUID(),budget=configured===undefined?6000:Math.min(8000,Math.max(0,Number(configured)||0));
 async function update(action){
  for(let attempt=0;attempt<8;attempt++){
   const entry=await store.getWithMetadata(key,{type:'json',consistency:'strong'});
   const state=entry?.data||{units:0,users:{},leases:{},enhancements:0};
   const result=action(state);
   const out=await store.setJSON(key,state,entry?{onlyIfMatch:entry.etag}:{onlyIfNew:true});
   if(out.modified)return result;
  }
  throw failure(say('Many people are using Studio. Try again shortly.','Ramai tengah guna Studio. Cuba lagi sebentar.'),429,10);
 }
 try{
  await update(state=>{
   for(const [lease,expires] of Object.entries(state.leases))if(expires<=now)delete state.leases[lease];
   if(Object.keys(state.leases).length>=maxLeases)throw failure(say('Studio is full. Try again in a minute.','Studio tengah penuh. Cuba lagi dalam seminit.'),429,60);
   if(kind==='enhance'&&(state.enhancements||0)>=50)throw failure(say('Today\'s AI enhance quota is used up. The light mode still works.','Kuota perkemas AI hari ini dah habis. Mod ringan masih boleh digunakan.'),429,3600);
   if(kind==='image'&&state.units+cost>budget)throw failure(say('Studio\'s budget for today is used up. Try after 8 a.m. Malaysia time.','Bajet Studio untuk hari ini dah habis. Cuba selepas 8 pagi waktu Malaysia.'),429,Math.ceil((Date.parse(day+'T00:00:00Z')+86400000-now)/1000));
   const user=state.users[hash]||{at:now,count:0,enhanceAt:0};
   if(now-user.at>=600000){user.at=now;user.count=0;}
   if(kind==='image'&&user.count>=8)throw failure(say('That is 8 tries in 10 minutes. Take a short break.','Had 8 percubaan dalam 10 minit dah dicapai. Rehat jap ya.'),429,Math.max(1,Math.ceil((user.at+600000-now)/1000)));
   if(kind==='enhance'&&now-user.enhanceAt<60000)throw failure(say('Wait a minute before enhancing with AI again.','Tunggu seminit sebelum perkemas dengan AI lagi.'),429,60);
   if(kind==='image'){user.count++;state.units+=cost;}else{user.enhanceAt=now;state.enhancements=(state.enhancements||0)+1;}
   state.users[hash]=user;state.leases[id]=now+70000;
  });
 }catch(error){if(error.status)throw error;throw failure(say('Studio\'s budget control is unavailable. Generation is on hold to protect your quota.','Kawalan bajet Studio belum tersedia. Penjanaan ditangguh supaya kuota kau selamat.'));}
 return async()=>{try{await update(state=>{delete state.leases[id];});}catch(_){};};
}
module.exports={reserve};
