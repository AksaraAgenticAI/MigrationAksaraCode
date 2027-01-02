"use strict";
/*
 * Installation identity for operator-funded gateway resources.
 *
 * A signed, stateless installation token lets the gateway rate-limit and budget per
 * installation instead of per IP (carrier-grade NAT shares one IP between many users).
 * Two kinds of token arrive in the same header:
 *   v2  a registered phone: one hour, bound to a key the phone proves with every request, renewed and revoked. lib/aksara-device.js
 *   v1  installations from before that: anyone can mint one, it is valid for 180 days and cannot be ended, so it only narrows
 *       abuse from "per IP" to "per installation".
 *
 * Modes (AKSARA_AUTH_MODE):
 *   off      tokens are ignored and everybody is served
 *   observe  default once AKSARA_AUTH_SECRET is set: tokens are verified and used for
 *            rate-limit identity, but requests without one are still served
 *   enforce  requests without a valid token are rejected with 401
 *
 * In production none of this is a way around authentication. Without a usable secret, or with a mode this file does not know,
 * protected routes refuse. And everything that serves phones from before registration ends by itself at LEGACY_END: from then on
 * the mode is enforce and v1 is worth nothing, whatever the variables say. AKSARA_AUTH_LEGACY=deny ends v1 sooner; only a change of
 * this file can end it later. Previews and local runs may go without a secret (lib/aksara-deploy-context.js).
 */
const crypto=require("node:crypto");
const Device=require("./aksara-device"),{network}=require("./aksara-network"),Deploy=require("./aksara-deploy-context"),{say}=require("./app-language");
const HEADER="x-aksara-installation";
const MAX_AGE_MS=180*24*60*60*1000;
/** 1 May 2027, midnight in Malaysia. */
const LEGACY_END=Date.parse("2027-05-01T00:00:00+08:00");

let warned=0;
function config(env=process.env,now=Date.now()){
 const secret=String(env.AKSARA_AUTH_SECRET||""),production=Deploy.production();
 const over=production&&now>=LEGACY_END;
 const requested=String(env.AKSARA_AUTH_MODE||"").trim().toLowerCase()||"observe";
 const mode=!over&&["off","observe"].includes(requested)?requested:"enforce";
 if(production?Deploy.problem(secret):secret.length<32){
  // Somebody who wants enforcement must never silently get none, and production always wants authentication.
  if(!production&&mode!=="enforce")return {mode:"off"};
  if(Date.now()-warned>60000){warned=Date.now();console.error("[aksara-auth] AKSARA_AUTH_SECRET is missing or unusable; protected routes refuse every request");}
  return {mode:"enforce",broken:true};
 }
 // Like an unknown mode, an unknown word closes.
 const legacy=!over&&["","allow"].includes(String(env.AKSARA_AUTH_LEGACY||"").trim().toLowerCase());
 // The former secret stays valid beside the new one while the operator replaces it; nothing new is signed with it.
 const previous=String(env.AKSARA_AUTH_SECRET_PREVIOUS||"");
 return {mode,secret,secrets:[secret,...(previous.length>=32?[previous]:[])],legacy};
}
function sign(secret,id,issued){return crypto.createHmac("sha256",secret).update("v1."+id+"."+issued).digest("base64url");}
function mint(env=process.env,now=Date.now()){
 const cfg=config(env,now);
 if(!cfg.secret||cfg.mode==="off"||!cfg.legacy)return null;
 const id=crypto.randomBytes(16).toString("hex"),issued=String(Math.floor(now/1000));
 return {token:["v1",id,issued,sign(cfg.secret,id,issued)].join("."),installation:id,issuedAt:Number(issued)*1000};
}
function verify(token,env=process.env,now=Date.now()){
 const cfg=config(env,now);
 if(!cfg.secret||cfg.mode==="off"||!cfg.legacy||typeof token!=="string"||token.length>200)return null;
 const parts=token.split(".");
 if(parts.length!==4||parts[0]!=="v1"||!/^[a-f0-9]{32}$/.test(parts[1])||!/^\d{9,11}$/.test(parts[2]))return null;
 const given=Buffer.from(parts[3]),matches=secret=>{const expected=Buffer.from(sign(secret,parts[1],parts[2]));return expected.length===given.length&&crypto.timingSafeEqual(expected,given);};
 if(!cfg.secrets.some(matches))return null;
 const issued=Number(parts[2])*1000;
 if(issued>now+60000||now-issued>MAX_AGE_MS)return null;
 return {installation:parts[1],issuedAt:issued};
}
function header(event){
 const h=event?.headers||{};
 return String(h[HEADER]||h["X-Aksara-Installation"]||"");
}
/** Who is calling by a v1 token or by network alone. `key` is what rate limits and budgets are keyed by. Requests go through [resolve]. */
function identify(event,env=process.env,now=Date.now()){
 const cfg=config(env,now);
 const ip=network(event?.headers?.["x-nf-client-connection-ip"]);
 const verified=verify(header(event),env,now);
 return {mode:cfg.mode,broken:cfg.broken===true,ip,installation:verified?.installation||null,key:verified?"inst:"+verified.installation:ip};
}
/** Phones whose hardware vouches for nothing are cheap to invent, so those of one network share a few allowances instead of bringing
 * one each. They are served like any other. */
const shared=(ip,id)=>"unproven:"+ip+":"+Buffer.from(id,"base64url")[0]%8;
/** The same for a request of any phone. A registered phone counts only with a valid proof; without one the caller is anonymous. */
async function resolve(event,env=process.env,now=Date.now()){
 const who=identify(event,env,now),given=header(event),cfg=config(env,now);
 if(!cfg.secret||cfg.mode==="off"||!given.startsWith("v2."))return who;
 const device=await Device.authenticate(event,given,cfg.secrets,env,now);
 return device.installation?{...who,installation:device.installation,trust:device.trust,key:device.trust==="none"?shared(who.ip,device.installation):"inst:"+device.installation}:{...who,refusal:device.refusal};
}
/** What lets the operator find the registered phone that keeps running into a limit: the start of its identifier, which revokes it. */
function note(who,limit){if(who.trust)console.warn("[aksara-auth]",{event:"limited",limit,device:who.installation.slice(0,16)});return true;}
/** Returns an HTTP-style rejection only in enforce mode; observe mode never blocks. */
function gate(identity){
 if(identity.broken)return {status:503,code:"INSTALLATION_AUTH_MISCONFIGURED",error:say("Aksara's own service is not available right now.","Perkhidmatan Aksara sendiri tidak tersedia sekarang."),retryAfterSeconds:0};
 if(identity.mode==="enforce"&&!identity.installation)
  return {status:401,code:identity.refusal||"INSTALLATION_TOKEN_REQUIRED",error:say("This phone could not be confirmed. Update Aksara to the newest version, then try again.","Telefon ini tidak dapat disahkan. Kemas kini Aksara kepada versi terbaharu, kemudian cuba lagi."),retryAfterSeconds:0};
 return null;
}
/** All that everybody may know: whether phones can prove themselves here. */
const configured=(env=process.env)=>Boolean(config(env).secret);
module.exports={HEADER,LEGACY_END,configured,config,mint,verify,identify,resolve,note,gate};
