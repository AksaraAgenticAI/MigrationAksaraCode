import * as blobs from "@netlify/blobs";
import Ilmu from "./lib/aksara-ilmu.js";
import Usage from "./lib/aksara-public-usage.js";
Ilmu.ledger.library=()=>blobs;
/** Open to everybody on purpose: lib/aksara-public-usage.js holds what may be in it. A copy near the reader answers for an hour. */
export default async function usage(request){
 const reply=(status,data,seconds=0)=>Response.json(data,{status,headers:{"X-Content-Type-Options":"nosniff",
  "Cache-Control":seconds?"public, max-age="+seconds:"no-store",...(seconds?{"Netlify-CDN-Cache-Control":"public, durable, max-age="+seconds}:{})}});
 if(request.method!=="GET")return reply(405,{error:"Use GET."});
 try{return reply(200,{version:1,summary:await Usage.summary()},3600);}catch(_){return reply(503,{error:"Unavailable."});}
}
