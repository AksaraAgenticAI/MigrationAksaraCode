"use strict";
/*
 * Installation identity for operator-funded gateway resources.
 *
 * A signed, stateless installation token lets the gateway rate-limit and budget per
 * installation instead of per IP (carrier-grade NAT shares one IP between many users).
 * Two kinds of token arrive in the same header:
 *   v2  a registered phone: one hour, bound to a key the phone proves with every request, renewed and revoked. lib/aksara-device.js
 *   v1  installations from before that: anyone can mint one, it is valid for 180 days and cannot be ended, so it only narrows
 *       abuse from "per IP" to "per installation". AKSARA_AUTH_LEGACY=deny ends this kind once those releases are gone.
 *
 * Modes (AKSARA_AUTH_MODE):
 *   off      no secret configured, or explicitly disabled (legacy behaviour)
 *   observe  default once AKSARA_AUTH_SECRET is set: tokens are verified and used for
 *            rate-limit identity, but requests without one are still served
 *   enforce  requests without a valid token are rejected with 401; without a usable secret, or with a
 *            mode this file does not know, nothing can be proved and requests are refused
 */
const crypto=require("node:crypto");
const Device=require("./aksara-device"),{network}=require("./aksara-network");
const HEADER="x-aksara-installation";
const MAX_AGE_MS=180*24*60*60*1000;

function config(env=process.env){
 const secret=String(env.AKSARA_AUTH_SECRET||"");
 const requested=String(env.AKSARA_AUTH_MODE||"").trim().toLowerCase()||"observe";
 const mode=["off","observe","enforce"].includes(requested)?requested:"enforce";
 // Like an unknown mode, an unknown word closes.
 const legacy=["","allow"].includes(String(env.AKSARA_AUTH_LEGACY||"").trim().toLowerCase());
 // The former secret stays valid beside the new one while the operator replaces it; nothing new is signed with it.
 const previous=String(env.AKSARA_AUTH_SECRET_PREVIOUS||"");
 if(secret.length>=32)return {mode,secret,secrets:[secret,...(previous.length>=32?[previous]:[])],legacy};
 // An operator who asked for enforcement must never silently get none.
 return mode==="enforce"?{mode,broken:true}:{mode:"off"};
}
function sign(secret,id,issued){return crypto.createHmac("sha256",secret).update("v1."+id+"."+issued).digest("base64url");}
function mint(env=process.env,now=Date.now()){
 const cfg=config(env);
 if(!cfg.secret||cfg.mode==="off"||!cfg.legacy)return null;
 const id=crypto.randomBytes(16).toString("hex"),issued=String(Math.floor(now/1000));
 return {token:["v1",id,issued,sign(cfg.secret,id,issued)].join("."),installation:id,issuedAt:Number(issued)*1000};
}
function verify(token,env=process.env,now=Date.now()){
 const cfg=config(env);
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
 const cfg=config(env);
 const ip=network(event?.headers?.["x-nf-client-connection-ip"]);
 const verified=verify(header(event),env,now);
 return {mode:cfg.mode,broken:cfg.broken===true,ip,installation:verified?.installation||null,key:verified?"inst:"+verified.installation:ip};
}
/** The same for a request of any phone. A registered phone counts only with a valid proof; without one the caller is anonymous. */
async function resolve(event,env=process.env,now=Date.now()){
 const who=identify(event,env,now),given=header(event),cfg=config(env);
 if(!cfg.secret||cfg.mode==="off"||!given.startsWith("v2."))return who;
 const device=await Device.authenticate(event,given,cfg.secrets,env,now);
 return device.installation?{...who,installation:device.installation,trust:device.trust,key:"inst:"+device.installation}:{...who,refusal:device.refusal};
}
/** What lets the operator find the registered phone that keeps running into a limit: the start of its identifier, which revokes it. */
function note(who,limit){if(who.trust)console.warn("[aksara-auth]",{event:"limited",limit,device:who.installation.slice(0,16)});return true;}
/** Returns an HTTP-style rejection only in enforce mode; observe mode never blocks. */
function gate(identity){
 if(identity.broken)return {status:503,code:"INSTALLATION_AUTH_MISCONFIGURED",error:"Installation authentication is not set up correctly on the gateway.",retryAfterSeconds:0};
 if(identity.mode==="enforce"&&!identity.installation)
  return {status:401,code:identity.refusal||"INSTALLATION_TOKEN_REQUIRED",error:"Installation token required.",retryAfterSeconds:0};
 return null;
}
module.exports={HEADER,config,mint,verify,identify,resolve,note,gate};
