'use strict';
// Optional fallback adapters, no paid API, no identity rotation, no arbitrary URL.
const {createHmac,timingSafeEqual}=require('node:crypto');
const {readLimited,imageInfo}=require('./studio-http');
const KAVEL='https://www.kavel.ai/api/ai/';
const uuid=/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i;
const fail=(message,status=502,retryAfter)=>Object.assign(Error(message),{status,retryAfter});
const enabled=(env,key)=>env[key]==='true';
const secret=env=>String(env.AKSARA_STUDIO_QUEUE_SECRET||'');
const mac=(env,value)=>createHmac('sha256',secret(env)).update(value).digest('hex');
// One stable server wallet. Do not rotate it when free credits are exhausted.
const kavelEnabled=env=>enabled(env,'AKSARA_KAVEL_EXPERIMENT_VERIFIED')&&secret(env).length>=32;
const wallet=env=>'aksara-'+mac(env,'kavel-wallet-v1').slice(0,32);
function eligible(data,s){
 return data.anonymousFallback===true&&!data.hordeEdit&&(data.seed===null||data.seed===undefined)&&s.model!=='horde'&&
 !/\b(?:password|kata laluan|api key|secret|token|alamat rumah|home address|nombor telefon|phone number|passport|nric|kad pengenalan|diagnosis|medical|kesihatan|bank)\b|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\d{6,}/i.test(s.prompt);
}
function choose(data,s,env){
 if(!eligible(data,s))return null;
 if(s.width*s.height<=768*768&&enabled(env,'AKSARA_POLLINATIONS_IMAGE_VERIFIED'))return 'pollinations';
 if(s.width===1024&&s.height===1024&&s.ratio==='1:1'&&kavelEnabled(env))return 'kavel';
 return null;
}
function validateImage(bytes,width,height){
 const info=imageInfo(bytes);
 if(info.width!==width||info.height!==height)throw fail('Saiz imej fallback tidak sepadan dengan tetapan.');
 return {image:bytes.toString('base64'),...info};
}
function receipt(id,env,now=Date.now()){
 if(!kavelEnabled(env)||!uuid.test(id))throw fail('Tiket Kavel tidak sah.',400);
 const payload='kavel.'+id+'.'+String(now+360000);
 return payload+'.'+mac(env,'receipt:'+payload);
}
function verify(ticket,env,now=Date.now()){
 if(!kavelEnabled(env)||typeof ticket!=='string'||ticket.length>160)throw fail('Tiket Kavel tidak sah.',400);
 const [provider,id,expiry,signature,...rest]=ticket.split('.');
 if(rest.length||provider!=='kavel'||!uuid.test(id||'')||!/^\d{13}$/.test(expiry||'')||Number(expiry)<now||!/^[0-9a-f]{64}$/.test(signature||''))throw fail('Tiket Kavel tamat atau tidak sah.',400);
 const expected=mac(env,'receipt:'+provider+'.'+id+'.'+expiry);
 if(!timingSafeEqual(Buffer.from(signature),Buffer.from(expected)))throw fail('Tiket Kavel tidak sah.',403);
 return id;
}
function kavelData(json){
 const data=json?.data;
 if(data?.wall===true)throw fail('Kuota percuma Kavel habis.',429,3600);
 if(json?.code!==0||!data||typeof data!=='object')throw fail('Kavel tidak menerima permintaan.');
 return data;
}
async function jsonRequest(url,{fetchImpl,env,signal,body}){
 const res=await fetchImpl(url,{method:body?'POST':'GET',headers:{'x-anon-id':wallet(env),...(body?{'content-type':'application/json'}:{})},signal,redirect:'error',...(body?{body:JSON.stringify(body)}:{})});
 if(!res.ok)throw fail('Kavel tidak tersedia (HTTP '+res.status+').',res.status===429?429:502,res.status===429?60:undefined);
 return kavelData(JSON.parse((await readLimited(res,64000)).toString('utf8')));
}
async function start(route,s,prompt,{fetchImpl=fetch,env=process.env,signal=AbortSignal.timeout(15000)}={}){
 if(route==='pollinations'){
  if(!enabled(env,'AKSARA_POLLINATIONS_IMAGE_VERIFIED'))throw fail('Pollinations belum diluluskan.',503);
  const url=new URL('https://image.pollinations.ai/prompt/'+encodeURIComponent(prompt));
  url.search=new URLSearchParams({width:String(s.width),height:String(s.height),safe:'true',seed:'42'}).toString();
  const res=await fetchImpl(url.href,{method:'GET',headers:{Accept:'image/jpeg'},signal,redirect:'error'});
  if([402,429].includes(res.status))throw fail('Kuota percuma Pollinations terhad.',429,Math.max(45,Math.min(86400,Number(res.headers.get('retry-after'))||45)));
  if(!res.ok||!/^image\/jpeg/i.test(res.headers.get('content-type')||''))throw fail('Pollinations tidak memulangkan imej JPEG.');
  const out=validateImage(await readLimited(res,3500000),s.width,s.height);
  if(out.mime!=='image/jpeg')throw fail('Format imej Pollinations tidak sah.');
  return {ok:true,...out,modelName:'Pollinations Classic · Fallback',watermarked:true};
 }
 if(route!=='kavel'||!kavelEnabled(env))throw fail('Kavel belum diluluskan.',503);
 const job=await jsonRequest(KAVEL+'generate',{fetchImpl,env,signal,body:{provider:'kie',mediaType:'image',model:'kavel-image-v1',scene:'text-to-image',prompt,options:{aspect_ratio:'1:1'}}});
 return {ok:true,pending:true,queueProvider:'kavel',ticket:receipt(job.id,env),modelName:'Kavel · Experimental Fallback'};
}
async function poll(ticket,{fetchImpl=fetch,env=process.env,signal=AbortSignal.timeout(15000)}={}){
 const id=verify(ticket,env);
 const data=await jsonRequest(KAVEL+'anon-query?'+new URLSearchParams({taskId:id,provider:'kie',mediaType:'image'}),{fetchImpl,env,signal});
 if(data.status==='failed')throw fail('Penjanaan Kavel gagal.');
 if(data.status!=='success')return {ok:true,pending:true,queueProvider:'kavel',ticket,modelName:'Kavel · Experimental Fallback'};
 if(data.watermarked?.[0]!==true||typeof data.images?.[0]!=='string')throw fail('Hasil anonim Kavel belum disahkan.');
 const url=new URL(data.images[0]);
 if(url.origin!=='https://cdn.kavel.ai'||url.username||url.password||!/^\/uploads\/kie\/image\/[a-zA-Z0-9._-]+$/.test(url.pathname))throw fail('URL hasil Kavel tidak dibenarkan.');
 const res=await fetchImpl(url.href,{method:'GET',signal,redirect:'error'});
 if(!res.ok)throw fail('Imej Kavel tidak tersedia.');
 return {ok:true,...validateImage(await readLimited(res,3500000),1024,1024),modelName:'Kavel · Experimental Fallback',watermarked:true};
}
module.exports={choose,start,poll,receipt,verify,kavelEnabled};
