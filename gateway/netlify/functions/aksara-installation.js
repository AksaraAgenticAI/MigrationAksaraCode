"use strict";
const {say,follow}=require("./lib/app-language");
// Registers a phone, renews and ends its access, and still issues the older signed token. See lib/aksara-auth.js and lib/aksara-device.js.
const Auth=require("./lib/aksara-auth");
const Device=require("./lib/aksara-device");
const {network}=require("./lib/aksara-network");
const HOUR_MS=3600000,MAX_BODY=48000;
// Per network and hour, in this instance. Tokens of the older kind, phones whose hardware vouches for nothing, every other step, and the operator's route.
const LIMITS=Object.freeze({legacy:6,unproven:30,steps:600,operator:20});
const buckets=new Map();
function limited(ip,now,kind="legacy"){
 const id=kind+":"+ip,row=buckets.get(id);
 if(!row||now-row.at>=HOUR_MS){buckets.set(id,{at:now,n:1});if(buckets.size>8000)buckets.delete(buckets.keys().next().value);return false;}
 row.n++;return row.n>LIMITS[kind];
}
const ACTIONS=Object.freeze({enroll:Device.enroll,renew:Device.renew,rotate:Device.rotate,revoke:Device.revoke});
async function handler(event,{now=Date.now(),env=process.env}={}){
 const json=(statusCode,body)=>({statusCode,headers:{"Content-Type":"application/json","Cache-Control":"no-store","X-Content-Type-Options":"nosniff"},body:JSON.stringify(body)});
 if(event.httpMethod!=="POST")return json(405,{error:say("Use POST.","Gunakan POST.")});
 const ip=network(event.headers?.["x-nf-client-connection-ip"]),cfg=Auth.config(env,now),serverTime=Math.floor(now/1000);
 let body={};
 if(typeof event.body==="string"&&event.body.trim()){
  if(event.body.length>MAX_BODY)return json(413,{error:say("The request is too large.","Permintaan terlalu besar.")});
  try{body=JSON.parse(event.body);}catch(_){return json(400,{error:say("The JSON is not valid.","JSON tidak sah.")});}
  if(!body||typeof body!=="object"||Array.isArray(body))return json(400,{error:say("The JSON is not valid.","JSON tidak sah.")});
 }
 const {action}=body;
 // A caller of a later version is told what this gateway cannot do. Without an action it is an installation from before registration.
 if(action===undefined&&limited(ip,now))return json(429,{error:"Too many installation requests.",retryAfterSeconds:3600});
 if(!cfg.secret||cfg.mode==="off")return cfg.broken?json(503,{mode:cfg.mode,error:"Installation authentication is not set up correctly on the gateway."}):json(200,{mode:"off"});
 if(action===undefined){
  const issued=Auth.mint(env,now);
  return issued?json(200,{mode:cfg.mode,token:issued.token,issuedAt:issued.issuedAt}):json(403,{mode:cfg.mode,code:"DEVICE_REGISTRATION_REQUIRED",error:say("Update Aksara to use this service.","Kemas kini Aksara untuk guna perkhidmatan ini.")});
 }
 if(limited(ip,now,action==="operator"?"operator":"steps"))return json(429,{serverTime,code:"DEVICE_RATE_LIMIT",error:"Too many installation requests.",retryAfterSeconds:3600});
 if(action==="challenge")return json(200,{mode:cfg.mode,serverTime,challenge:Device.challenge(cfg.secrets,now)});
 const given=event.headers?.["x-aksara-operator"]||event.headers?.["X-Aksara-Operator"];
 const run=action==="operator"?Device.operator:typeof action==="string"&&Object.hasOwn(ACTIONS,action)?ACTIONS[action]:null;
 if(!run)return json(400,{serverTime,code:"DEVICE_ACTION_UNKNOWN",error:"Unknown installation action."});
 try{
  const done=await run(body,{secrets:cfg.secrets,now,env,given,admit:()=>!limited(ip,now,"unproven"),
   get blobs(){return Device.openStore(event);}});
  return json(200,{mode:cfg.mode,serverTime,...done});
 }catch(error){
  const known=Number.isInteger(error?.status)&&/^(?:DEVICE|OPERATOR)_[A-Z_]{3,40}$/.test(error.code||"");
  if(!known)console.warn("[aksara-auth] storage",String(error?.name||"Error").slice(0,40));
  return json(known?error.status:503,{serverTime,code:known?error.code:"DEVICE_STATE_UNAVAILABLE",error:"Installation request refused.",...(error?.status===429?{retryAfterSeconds:3600}:{})});
 }
}
module.exports={handler:follow(handler)};
