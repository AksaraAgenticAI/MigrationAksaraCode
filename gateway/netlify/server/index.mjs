import {isIP} from "node:net";
import {getWebSockets,onShutdown} from "@netlify/server";
import {ASR_PATH,TTS_PATH,handleAsr,handleTts} from "./voice.mjs";
import {netlifyServerStream} from "../functions/aksara-native-stream.mjs";

// Both entry paths share the existing installation admission and site-wide
// Blobs quota ledger. Only the published main deploy serves production traffic.
const PRODUCTION_PATH="/api/aksara-native-stream";
const PREVIEW_PATH="/api/aksara-native-stream-preview";
export const config={path:["/api/aksara-native-stream","/api/aksara-native-stream-preview","/api/aksara-voice-asr","/api/aksara-voice-tts"],size:"small",region:"cmh",scale:{min:0,max:1}};
// Explicitly close active audio sessions on a replacement deployment; the
// Android client can reconnect and retains its own completed turn history.
onShutdown(()=>{for(const socket of getWebSockets())try{socket.close(1012,"Server restarting");}catch(_){}});
export const createServerHandler=(voiceDeps={})=>async function server(request,context){
 const deny=()=>Response.json({error:"Gateway access denied."},{status:403,headers:{"Cache-Control":"no-store"}});
 const seen=typeof context?.ip==="string"?context.ip.trim().toLowerCase():"";
 const path=new URL(request.url).pathname,deploy=context?.deploy;
 const production=[PRODUCTION_PATH,ASR_PATH,TTS_PATH].includes(path)&&deploy?.context==="production"&&deploy.published===true&&deploy.branch==="main";
 const preview=path===PREVIEW_PATH&&deploy?.context==="deploy-preview"&&deploy.published===false&&deploy.branch==="fix/netlify-streaming-recovery";
 if((!production&&!preview)||!isIP(seen))return deny();
 if(path===ASR_PATH)return handleAsr(request,context,voiceDeps);
 if(path===TTS_PATH)return handleTts(request,context,voiceDeps);
 return netlifyServerStream(request,context,preview);
};
export default createServerHandler();
