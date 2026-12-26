"use strict";
const {say,follow}=require("./lib/app-language");
// Issues a signed installation token. See lib/aksara-auth.js for the trust model.
const Auth=require("./lib/aksara-auth");
const buckets=new Map();
function limited(ip,now){
 const row=buckets.get(ip);
 if(!row||now-row.at>=3600000){buckets.set(ip,{at:now,n:1});if(buckets.size>2000)buckets.delete(buckets.keys().next().value);return false;}
 row.n++;return row.n>6;
}
async function handler(event,{now=Date.now(),env=process.env}={}){
 const json=(statusCode,body)=>({statusCode,headers:{"Content-Type":"application/json","Cache-Control":"no-store"},body:JSON.stringify(body)});
 if(event.httpMethod!=="POST")return json(405,{error:say("Use POST.","Gunakan POST.")});
 const ip=String(event.headers?.["x-nf-client-connection-ip"]||"unknown").split(",")[0];
 if(limited(ip,now))return json(429,{error:"Too many installation requests.",retryAfterSeconds:3600});
 const issued=Auth.mint(env,now);
 if(!issued)return json(200,{mode:"off"});
 return json(200,{mode:Auth.config(env).mode,token:issued.token,issuedAt:issued.issuedAt});
}
module.exports={handler:follow(handler)};
module.exports.config={path:"/.netlify/functions/aksara-installation",rateLimit:{windowLimit:10,windowSize:3600,aggregateBy:["ip","domain"]}};
