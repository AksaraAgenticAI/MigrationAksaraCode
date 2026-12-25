"use strict";
const {say}=require("./app-language");
// Queue-only adapter. Never submit session history, never wait inside chat streaming.
// Studio integration must explicitly opt in and enforce its own request quota.
const BASE="https://aihorde.net/api/v2";
const configured=(env=process.env)=>Boolean(env.AIHORDE_API_KEY);
function headers(env){if(!configured(env))throw Object.assign(Error("AI Horde not configured"),{status:503});return {apikey:env.AIHORDE_API_KEY,"Client-Agent":"AksaraAI:1.0:Native","Content-Type":"application/json"};}
async function request(path,{env=process.env,fetchFn=fetch,signal,method="GET",body}={}){
 const res=await fetchFn(BASE+path,{method,headers:headers(env),signal,...(body?{body:JSON.stringify(body)}:{})});
 if(!res.ok)throw Object.assign(Error("AI Horde HTTP "+res.status),{status:res.status});
 return res.json();
}
async function probe(options={}){
 const start=Date.now();
 try{await request("/find_user",options);return {id:"ai_horde",status:"ready",reason:"key_verified",http:200,latencyMs:Date.now()-start,checkedAt:Date.now()};}
 catch(e){return {id:"ai_horde",status:e.status?"offline":"ready",reason:e.status?"metadata_rejected":"metadata_inconclusive",...(e.status?{http:e.status}:{}),latencyMs:Date.now()-start,checkedAt:Date.now()};}
}
function idPath(id){if(!/^[a-f0-9-]{36}$/i.test(String(id)))throw Error("Invalid job id");return encodeURIComponent(id);}
function editPayload(edit){
 if(!edit)return {};
 if(!["img2img","inpainting"].includes(edit.mode))throw Object.assign(Error(say("The Horde edit mode is not valid.","Mod edit Horde tidak sah.")),{status:400});
 const valid=value=>{
  if(typeof value!=="string"||value.length>600000||!/^[A-Za-z0-9+/]+={0,2}$/.test(value))throw Object.assign(Error(say("The source image is not valid.","Imej sumber tidak sah.")),{status:400});
  const bytes=Buffer.from(value,"base64");
  const info=require("./studio-http").imageInfo(bytes);
  if(info.mime!=="image/webp"||info.width!==512||info.height!==512)throw Object.assign(Error(say("The image and mask must be WebP at 512×512.","Imej dan mask mesti WebP 512×512.")),{status:400});
  return value;
 };
 const source_image=valid(edit.image);
 if(edit.mode==="img2img"&&edit.mask!==undefined)throw Object.assign(Error(say("A mask is only for inpainting.","Mask hanya untuk inpainting.")),{status:400});
 return {source_image,source_processing:edit.mode,...(edit.mode==="inpainting"?{source_mask:valid(edit.mask)}:{})};
}
async function submitImage(prompt,options={}){
 if(typeof prompt!=="string"||!prompt.trim()||prompt.length>2000)throw Error("Invalid prompt");
 const data=await request("/generate/async",{...options,method:"POST",body:{prompt,params:{n:1,width:512,height:512,steps:20,...(options.edit?{denoising_strength:0.65}:{})},...editPayload(options.edit),nsfw:false,censor_nsfw:true,shared:false,r2:false}});
 idPath(data.id);return {id:data.id};
}
const check=(id,options)=>request("/generate/check/"+idPath(id),options);
const status=(id,options)=>request("/generate/status/"+idPath(id),options);
const cancel=(id,options)=>request("/generate/status/"+idPath(id),{...options,method:"DELETE"});
// Signed short-lived job receipt, no provider secret or arbitrary URL on the client.
const {createHmac,timingSafeEqual}=require("node:crypto");
function issue(id,env=process.env,now=Date.now()){
 idPath(id);const payload=id+"."+String(now+600000);
 return payload+"."+createHmac("sha256",env.AIHORDE_API_KEY).update(payload).digest("hex");
}
function verify(ticket,env=process.env,now=Date.now()){
 if(!configured(env)||typeof ticket!=="string"||ticket.length>160)throw Object.assign(Error("Invalid Horde receipt"),{status:400});
 const [id,expiry,signature,...rest]=ticket.split(".");
 if(rest.length||!/^\d{13}$/.test(expiry||"")||!/^([a-f0-9]{64})$/.test(signature||"")||Number(expiry)<now)throw Object.assign(Error("Expired or invalid Horde receipt"),{status:400});
 const expected=createHmac("sha256",env.AIHORDE_API_KEY).update(id+"."+expiry).digest("hex");
 if(!timingSafeEqual(Buffer.from(signature),Buffer.from(expected)))throw Object.assign(Error("Invalid Horde receipt"),{status:403});
 idPath(id);return id;
}
module.exports={editPayload,configured,probe,submitImage,check,status,cancel,issue,verify};
