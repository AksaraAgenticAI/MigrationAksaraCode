import {isIP} from "node:net";
import {netlifyServerPreviewStream} from "../functions/aksara-native-stream.mjs";

// A separate transport entry point, not another provider or orchestration
// engine. The production Function route is untouched. Site-wide Blobs and
// the existing installation token/ILMU quota gates remain authoritative.
const PATH="/api/aksara-native-stream-preview";
export const config={path:"/api/aksara-native-stream-preview",size:"small",region:"cmh",scale:{min:0,max:1}};
export default async function preview(request,context){
 const deny=()=>Response.json({error:"Gateway preview access denied."},{status:403,headers:{"Cache-Control":"no-store"}});
 const seen=typeof context?.ip==="string"?context.ip.trim().toLowerCase():"";
 // The platform's own deploy and client identity are mandatory. A changing
 // mobile IP is not an access control setting. Existing installation
 // admission and quota remain mandatory in the shared gateway.
 if(new URL(request.url).pathname!==PATH||context?.deploy?.context!=="deploy-preview"||
    context.deploy.published!==false||context.deploy.branch!=="fix/netlify-streaming-recovery"||
    !isIP(seen))return deny();
 return netlifyServerPreviewStream(request,context);
}
