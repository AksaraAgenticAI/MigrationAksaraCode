import {isIP} from "node:net";
import {netlifyServerStream} from "../functions/aksara-native-stream.mjs";

// Both entry paths share the existing installation admission and site-wide
// Blobs quota ledger. Only the published main deploy serves production traffic.
const PRODUCTION_PATH="/api/aksara-native-stream";
const PREVIEW_PATH="/api/aksara-native-stream-preview";
export const config={path:["/api/aksara-native-stream","/api/aksara-native-stream-preview"],size:"small",region:"cmh",scale:{min:0,max:1}};
export default async function server(request,context){
 const deny=()=>Response.json({error:"Gateway access denied."},{status:403,headers:{"Cache-Control":"no-store"}});
 const seen=typeof context?.ip==="string"?context.ip.trim().toLowerCase():"";
 const path=new URL(request.url).pathname,deploy=context?.deploy;
 const production=path===PRODUCTION_PATH&&deploy?.context==="production"&&deploy.published===true&&deploy.branch==="main";
 const preview=path===PREVIEW_PATH&&deploy?.context==="deploy-preview"&&deploy.published===false&&deploy.branch==="fix/netlify-streaming-recovery";
 if((!production&&!preview)||!isIP(seen))return deny();
 return netlifyServerStream(request,context,preview);
}
