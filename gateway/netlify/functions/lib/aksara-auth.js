"use strict";
/*
 * Installation identity for operator-funded gateway resources.
 *
 * A signed, stateless installation token lets the gateway rate-limit and budget per
 * installation instead of per IP (carrier-grade NAT shares one IP between many users).
 * It is NOT device attestation: anyone can mint a token, so minting is rate-limited per IP
 * and the token only narrows abuse from "per IP" to "per installation". Hardware-backed
 * attestation (Play Integrity) needs a Google Cloud project and is not configured here.
 *
 * Modes (AKSARA_AUTH_MODE):
 *   off      no secret configured, or explicitly disabled (legacy behaviour)
 *   observe  default once AKSARA_AUTH_SECRET is set: tokens are verified and used for
 *            rate-limit identity, but requests without one are still served
 *   enforce  requests without a valid token are rejected with 401; without a usable secret, or with a
 *            mode this file does not know, nothing can be proved and requests are refused
 */
const crypto=require("node:crypto");
const HEADER="x-aksara-installation";
const MAX_AGE_MS=180*24*60*60*1000;

function config(env=process.env){
 const secret=String(env.AKSARA_AUTH_SECRET||"");
 const requested=String(env.AKSARA_AUTH_MODE||"").trim().toLowerCase()||"observe";
 const mode=["off","observe","enforce"].includes(requested)?requested:"enforce";
 if(secret.length>=32)return {mode,secret};
 // An operator who asked for enforcement must never silently get none.
 return mode==="enforce"?{mode,broken:true}:{mode:"off"};
}
function sign(secret,id,issued){return crypto.createHmac("sha256",secret).update("v1."+id+"."+issued).digest("base64url");}
function mint(env=process.env,now=Date.now()){
 const cfg=config(env);
 if(!cfg.secret||cfg.mode==="off")return null;
 const id=crypto.randomBytes(16).toString("hex"),issued=String(Math.floor(now/1000));
 return {token:["v1",id,issued,sign(cfg.secret,id,issued)].join("."),installation:id,issuedAt:Number(issued)*1000};
}
function verify(token,env=process.env,now=Date.now()){
 const cfg=config(env);
 if(!cfg.secret||cfg.mode==="off"||typeof token!=="string"||token.length>200)return null;
 const parts=token.split(".");
 if(parts.length!==4||parts[0]!=="v1"||!/^[a-f0-9]{32}$/.test(parts[1])||!/^\d{9,11}$/.test(parts[2]))return null;
 const expected=Buffer.from(sign(cfg.secret,parts[1],parts[2])),given=Buffer.from(parts[3]);
 if(expected.length!==given.length||!crypto.timingSafeEqual(expected,given))return null;
 const issued=Number(parts[2])*1000;
 if(issued>now+60000||now-issued>MAX_AGE_MS)return null;
 return {installation:parts[1],issuedAt:issued};
}
function header(event){
 const h=event?.headers||{};
 return h[HEADER]||h["X-Aksara-Installation"]||"";
}
/** Resolve who is calling. `key` is what rate limits and budgets are keyed by. */
function identify(event,env=process.env,now=Date.now()){
 const cfg=config(env);
 const ip=String(event?.headers?.["x-nf-client-connection-ip"]||"unknown").split(",")[0];
 const verified=verify(header(event),env,now);
 return {mode:cfg.mode,broken:cfg.broken===true,ip,installation:verified?.installation||null,key:verified?"inst:"+verified.installation:ip};
}
/** Returns an HTTP-style rejection only in enforce mode; observe mode never blocks. */
function gate(identity){
 if(identity.broken)return {status:503,code:"INSTALLATION_AUTH_MISCONFIGURED",error:"Installation authentication is not set up correctly on the gateway.",retryAfterSeconds:0};
 if(identity.mode==="enforce"&&!identity.installation)
  return {status:401,code:"INSTALLATION_TOKEN_REQUIRED",error:"Installation token required.",retryAfterSeconds:0};
 return null;
}
module.exports={HEADER,config,mint,verify,identify,gate};
