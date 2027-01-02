'use strict';
const {say,follow}=require('./app-language');
const Config=require('../../../studio-antara-config');
const Quota=require('./studio-quota');
const Horde=require('./aksara-horde-queue');
const {response,input,readLimited,imageInfo}=require('./studio-http');
const {randomInt}=require('node:crypto');
function createHandler({fetchImpl=fetch,reserve=Quota.reserve,env=process.env,timeout=45000,count=async()=>{}}={}){
 return async event=>{
  let release,timer;
  try{
   const data=input(event,1250000);
   if(!data.hordeEdit&&Buffer.byteLength(event.body)>7000)return response(413,{error:say('The request is too large.','Permintaan terlalu besar.')});
   if(data.hordeAction!==undefined){
    if(env.STUDIO_DISABLED==='true')return response(503,{error:say('Studio is paused for now.','Studio direhatkan sementara.')});
    if(Object.keys(data).some(k=>!['hordeAction','ticket'].includes(k))||!['status','cancel'].includes(data.hordeAction))return response(400,{error:say('The Horde request is not valid.','Arahan Horde tidak sah.')});
    if(!Horde.configured(env))return response(503,{error:say('AI Horde is not set up.','AI Horde belum dikonfigurasi.')});
    const id=Horde.verify(data.ticket,env),signal=AbortSignal.timeout(10000),options={env,fetchFn:fetchImpl,signal};
    if(data.hordeAction==='cancel'){await Horde.cancel(id,options);return response(200,{ok:true,cancelled:true});}
    // A busy or silent queue says nothing about the job, which keeps its place there.
    const job=await Horde.check(id,options).catch(e=>{if(e.status&&e.status!==429&&e.status<500)throw e;return {done:false};});
    if(job.faulted||job.is_possible===false)return response(502,{error:say('AI Horde could not finish the job.','AI Horde tidak dapat menyiapkan tugasan.')});
    if(!job.done)return response(202,{ok:true,pending:true,queuePosition:Number(job.queue_position)||0,waitSeconds:Number(job.wait_time)||0});
    const final=await Horde.status(id,options);
    const result=final.generations?.find(x=>!x.censored&&typeof x.img==='string');
    const encoded=result?.img||'';if(encoded.length>4700000||! /^[A-Za-z0-9+/]+={0,2}$/.test(encoded))return response(502,{error:say('AI Horde did not return a valid image.','AI Horde tidak memulangkan imej sah.')});
    const bytes=Buffer.from(encoded,'base64'),info=imageInfo(bytes);if(info.width!==512||info.height!==512)return response(502,{error:say('The Horde image has the wrong size.','Saiz imej Horde tidak sepadan.')});
    await count(event);return response(200,{ok:true,image:bytes.toString('base64'),...info,modelName:'AI Horde · '+String(result.model||'Queue').slice(0,80)});
   }
   if(Object.keys(data).some(k=>!['prompt','style','model','ratio','quality','seed','hordeEdit'].includes(k)))return response(400,{error:say('A setting is not supported.','Ada tetapan yang tak disokong.')});
   let s;try{s=Config.settings(data);}catch(e){return response(400,{error:e.message});}
   if(data.hordeEdit!==undefined){if(s.model!=='horde'||!data.hordeEdit||Object.keys(data.hordeEdit).some(k=>!['mode','image','mask'].includes(k)))return response(400,{error:say('Editing is only for AI Horde.','Edit hanya untuk AI Horde.')});Horde.editPayload(data.hordeEdit);}
   if(env.STUDIO_DISABLED==='true')return response(503,{error:say('Studio is paused for now. Try again later.','Studio direhatkan sementara. Cuba lagi nanti.')});
   if(s.model!=='ovh'&&s.model!=='horde'&&(!/^[a-f0-9]{32}$/i.test(env.CLOUDFLARE_ACCOUNT_ID||'')||!env.CLOUDFLARE_API_TOKEN))return response(503,{error:say('The Cloudflare connection is not available yet.','Sambungan Cloudflare belum tersedia.')});
   if(s.model==='klein'&&s.seed===null)s.seed=randomInt(2147483648);
   const promptUsed=Config.compose(s),estimatedNeurons=Config.estimate(s);
   release=await reserve(event,estimatedNeurons);
   if(s.model==='horde'){
    if(!Horde.configured(env))return response(503,{error:say('AI Horde is not set up.','AI Horde belum dikonfigurasi.')});
    const job=await Horde.submitImage(promptUsed,{env,fetchFn:fetchImpl,signal:AbortSignal.timeout(10000),edit:data.hordeEdit});
    return response(202,{ok:true,pending:true,ticket:Horde.issue(job.id,env),modelName:'AI Horde · Queue Beta'},4);
   }
   const ctrl=new AbortController();timer=setTimeout(()=>ctrl.abort(),timeout);
   const ovh=s.model==='ovh';
   let body,headers=ovh?{'Content-Type':'application/json'}:{Authorization:'Bearer '+env.CLOUDFLARE_API_TOKEN};
   if(ovh){
    // Public anonymous endpoint: no billing token or Cloudflare quota is used.
    body=JSON.stringify({model:Config.models.ovh.id,prompt:promptUsed,size:'1024x1024'});
   }else if(s.model==='klein'){
    body=new FormData();for(const [key,value] of Object.entries({prompt:promptUsed,width:s.width,height:s.height,seed:s.seed}))body.set(key,String(value));
   }else{headers['Content-Type']='application/json';body=JSON.stringify({prompt:promptUsed,steps:s.steps});}
   const url=ovh?'https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/images/generations':'https://api.cloudflare.com/client/v4/accounts/'+env.CLOUDFLARE_ACCOUNT_ID+'/ai/run/'+Config.models[s.model].id;
   const started=Date.now();let upstream;
   try{upstream=await fetchImpl(url,{method:'POST',headers,body,signal:ctrl.signal});}catch(error){if(error.name==='AbortError')throw error;throw Error(ovh?say('OVHcloud Beta cannot be reached. Try Klein or Schnell.','OVHcloud Beta tak dapat dihubungi. Cuba Klein atau Schnell.'):say('The connection to Cloudflare was lost. Try again shortly.','Sambungan ke Cloudflare terputus. Cuba lagi sebentar.'));}
   if(!upstream.ok){
    if(upstream.status===429){
     const retry=upstream.headers.get('retry-after');
     let seconds=/^\d+$/.test(retry||'')?Number(retry):NaN;
     if(!Number.isFinite(seconds)&&retry){const date=Date.parse(retry);if(Number.isFinite(date))seconds=Math.ceil((date-Date.now())/1000);}
     seconds=Number.isFinite(seconds)&&seconds>0?Math.min(86400,Math.ceil(seconds)):60;
     return response(429,{error:ovh?say('OVHcloud Beta is limited right now (429). Try later, or choose Klein or Schnell.','OVHcloud Beta sedang terhad (429). Cuba semula kemudian atau pilih Klein/Schnell.'):say('The Cloudflare limit or quota is reached. Try later.','Had atau kuota Cloudflare dah dicapai. Cuba kemudian.'),scope:ovh?'ovh':'cloudflare'},seconds);
    }
    if([401,403].includes(upstream.status))return response(502,{error:ovh?say('OVHcloud Beta refused access without a token. This model is not stable yet; choose Klein or Schnell.','OVHcloud Beta menolak akses tanpa token. Model ini belum stabil; pilih Klein/Schnell.'):say('Cloudflare refused permission to generate. The owner needs to check the token.','Cloudflare menolak kebenaran penjanaan. Pemilik perlu semak token.')});
    return response(502,{error:ovh?say('OVHcloud Beta could not make the image (HTTP ','OVHcloud Beta belum berjaya menjana imej (HTTP ')+upstream.status+say('). Try Klein or Schnell.','). Cuba Klein atau Schnell.'):say('Cloudflare could not make the image (HTTP ','Cloudflare tak berjaya menjana imej (HTTP ')+upstream.status+say('). Try another model or setting.','). Cuba model atau tetapan lain.')});
   }
   const raw=await readLimited(upstream,4800000);let bytes;
   if(/^image\/(jpeg|png)/i.test(upstream.headers.get('content-type')||''))bytes=raw;
   else{
    let json;try{json=JSON.parse(raw.toString());}catch(_){throw Error(ovh?say('OVHcloud Beta\'s response is not valid.','Respons OVHcloud Beta tak sah.'):say('Cloudflare returned a response that is not valid.','Cloudflare memulangkan respons yang tak sah.'));}
    let image=ovh?json?.data?.[0]?.b64_json:(json?.result?.image||json?.image);
    if(typeof image!=='string'||image.length>4700000)throw Error(ovh?say('OVHcloud Beta returned no image.','OVHcloud Beta tak memulangkan imej.'):say('Cloudflare returned no image.','Cloudflare tak memulangkan imej.'));
    image=image.replace(/^data:image\/(?:jpeg|png);base64,/i,'');
    if(!/^[A-Za-z0-9+/]+={0,2}$/.test(image))throw Error(say('The image data is not valid.','Data imej tak sah.'));bytes=Buffer.from(image,'base64');
   }
   const info=imageInfo(bytes);if(info.width>1920||info.height>1920||info.width<256||info.height<256)throw Error(say('The size of the result is not supported.','Dimensi hasil tak disokong.'));
   if(s.model==='klein'&&(info.width!==s.width||info.height!==s.height))throw Error(say('Cloudflare returned a different size from the one you set.','Cloudflare memulangkan saiz berbeza daripada tetapan. Hasil tak dianggap nisbah natif yang diminta.'));
   if(ovh&&(info.width!==1024||info.height!==1024))throw Error('OVHcloud Beta memulangkan saiz di luar spesifikasi 1024 × 1024.');
   await count(event);return response(200,{ok:true,image:bytes.toString('base64'),...info,settings:s,promptUsed,modelName:Config.models[s.model].name,durationMs:Date.now()-started,estimatedNeurons});
  }catch(error){return response(error.status|| (error.name==='AbortError'?504:502),{error:error.name==='AbortError'?say('This took too long. You can try again.','Penjanaan terlalu lama. Kau boleh cuba lagi.'):error.message?.slice(0,240)||say('The connection failed.','Sambungan gagal.'),...(error.status===429?{scope:'studio'}:{})},error.retryAfter);}
  finally{clearTimeout(timer);if(release)await release();}
 };
}
exports.handler=follow(createHandler());exports.createHandler=createHandler;
