"use strict";
// Public HTTPS target validation independent of retired adapters.
function safeUrl(value){
 if(typeof value!=="string"||value.length>1800)return null;
 let u;try{u=new URL(value);}catch(_){return null;}
 if(u.protocol!=="https:"||u.username||u.password||u.port&&u.port!=="443")return null;
 const host=u.hostname.toLowerCase().replace(/\.$/,"");
 if(host.length>253||!host.includes(".")||host==="localhost"||/\.(?:localhost|local|internal|test|invalid|example|onion)$/i.test(host)||
    /^(?:\d+\.){3}\d+$/.test(host)||host.includes(":")||!/^([a-z0-9-]+\.)+[a-z]{2,}$/i.test(host))return null;
 if(/(?:^|[?&#])(?:api_?key|token|access_token|auth|secret|password|key)=/i.test(u.search+"#"+u.hash))return null;
 u.hash="";
 return u.href;
}
function extractUrl(question){
 const match=String(question||"").match(/https:\/\/[^\s<>"'\)\]]+/i);
 return match?safeUrl(match[0].replace(/[.,;!?]+$/,"")):null;
}
module.exports={safeUrl,extractUrl};
