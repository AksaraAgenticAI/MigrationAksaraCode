"use strict";
const {say,follow}=require("./lib/app-language");
/*
 * Bilik Antara Live Voice token broker.
 * Real GEMINI_API_KEY never leaves Netlify; browsers only receive one-use
 * ephemeral tokens with a short TTL. No audio or transcript passes this handler.
 */
const DEFAULT_ORIGIN="https://aksara-native-gateway.netlify.app";
// The model every Voice Chat has really used: the extended-thinking one was asked for first, but only through a
// token field Google does not know, so each session fell back to this one.
const DEFAULT_MODEL="gemini-3.8-live";
const SETUP_FIELD=/bidiGenerateContentSetup|bidi_generate_content_setup|fieldMask|field_mask/i;
const RATE_WINDOW_MS=10*60*1000;
const recent=new Map();
const headers=()=>({
  "Content-Type":"application/json; charset=utf-8",
  "Cache-Control":"no-store, max-age=0",
  "Pragma":"no-cache",
  "Access-Control-Allow-Origin":process.env.ALLOWED_ORIGIN||DEFAULT_ORIGIN,
  "Access-Control-Allow-Methods":"POST, OPTIONS",
  "Access-Control-Allow-Headers":"Content-Type",
  "Vary":"Origin"
});
function reply(code,payload){return {statusCode:code,headers:headers(),body:JSON.stringify(payload)};}
function rate(ip,success=false){
  const now=Date.now();
  if(recent.size>1000)for(const [k,state] of recent)if(now-state.last>RATE_WINDOW_MS)recent.delete(k);
  const state=recent.get(ip)||{attempts:[],sessions:[],last:now};
  state.attempts=state.attempts.filter(t=>now-t<RATE_WINDOW_MS);
  state.sessions=state.sessions.filter(t=>now-t<RATE_WINDOW_MS);
  state.last=now;
  if(success){state.sessions.push(now);recent.set(ip,state);return false;}
  if(state.attempts.length>=12||state.sessions.length>=5){recent.set(ip,state);return true;}
  state.attempts.push(now);recent.set(ip,state);return false;
}
function allowedOrigin(event){
  const h=event.headers||{};
  const expected=process.env.ALLOWED_ORIGIN||DEFAULT_ORIGIN;
  return (h.origin||h.Origin)===expected;
}
exports.handler=async(event)=>{
  if(event.httpMethod==="OPTIONS"){
    return allowedOrigin(event)?{statusCode:204,headers:headers(),body:""}:reply(403,{error:say("This origin is not allowed.","Origin tidak dibenarkan.")});
  }
  if(event.httpMethod!=="POST")return reply(405,{error:say("Use POST.","Gunakan POST.")});
  if(!allowedOrigin(event))return reply(403,{error:say("This origin is not allowed.","Origin tidak dibenarkan.")});
  if(event.body && event.body.length>100)return reply(413,{error:say("The request is too large.","Permintaan terlalu besar.")});
  const key=process.env.GEMINI_API_KEY;
  if(!key)return reply(503,{error:say("Voice is not available yet. Its API key is not set on the gateway.","Voice belum boleh digunakan. Kunci API belum diset di Netlify.")});
  const ip=String((event.headers||{})["x-nf-client-connection-ip"]||"unknown").slice(0,100);
  if(rate(ip))return reply(429,{error:say("The Voice Live limit is reached for now. Try again later.","Had cubaan atau sesi Voice Live dicapai buat sementara. Cuba kemudian."),reason:"LOCAL_RATE_LIMIT"});
  // A previously opened Extended Thinking session may be rejected at the
  // WebSocket setup stage. The browser can explicitly request the proven
  // standard model. This does not bypass authorization, quotas or safeguards.
  let requestMode="auto";
  try{
    const body=event.body?JSON.parse(event.body):{};
    if(!body||typeof body!=="object"||Array.isArray(body)||
       Object.keys(body).some(k=>k!=="mode")||
       (body.mode!==undefined&&body.mode!=="standard"))
      return reply(400,{error:say("The Voice mode is not valid.","Mod Voice tidak sah.")});
    requestMode=body.mode==="standard"?"standard":"auto";
  }catch(_){return reply(400,{error:say("The Voice request is not valid.","Permintaan Voice tidak sah.")});}
  const configured=process.env.GEMINI_LIVE_MODEL||DEFAULT_MODEL;
  const preferred=/^gemini-(?:3\.8-live(?:-extended-thinking)?|3\.1-flash-live-preview)$/.test(configured)?configured:DEFAULT_MODEL;
  const model=requestMode==="standard"?"gemini-3.8-live":preferred;
  const now=Date.now();
  const controller=new AbortController();
  const timeout=setTimeout(()=>controller.abort(),22000);
  const base={
    uses:1,
    expireTime:new Date(now+10*60*1000).toISOString(),
    newSessionExpireTime:new Date(now+60*1000).toISOString()
  };
  try{
    // Try model-bound, one-use Live tokens first; if Google explicitly
    // rejects that optional field, use a shorter one-use Live-only token.
    const candidates=model==="gemini-3.8-live-extended-thinking"?
      [model,"gemini-3.8-live","gemini-3.1-flash-live-preview"]:
      [model,...(model==="gemini-3.8-live"?["gemini-3.1-flash-live-preview"]:["gemini-3.8-live"])];
    let lastStatus=502,lastReason="UPSTREAM",lastMessage="",tried=[];
    outer: for(const candidate of [...new Set(candidates)]){
      // The token fixes the model and nothing else: with a field mask Google takes only the named fields from the
      // token and everything else, the voice included, from the app's own setup message.
      const response=await fetch("https://generativelanguage.googleapis.com/v1beta/auth_tokens",{
        method:"POST",
        headers:{"Content-Type":"application/json","x-goog-api-key":key},
        body:JSON.stringify({...base,bidiGenerateContentSetup:{model:"models/"+candidate},fieldMask:"model"}),
        signal:controller.signal
      });
      const json=await response.json().catch(()=>({}));
      tried.push(candidate+" · model sahaja");
      if(response.ok){
        if(!json||typeof json.name!=="string"||!json.name.startsWith("auth_tokens/"))
          return reply(502,{error:say("Google's temporary token is not valid.","Token sementara Google tidak sah."),reason:"TOKEN_FORMAT"});
        rate(ip,true);
        return reply(200,{
          token:json.name,model:candidate,durationSeconds:600,
          notice:"Setiap sambungan Google sekitar 10 minit. Bilik Antara boleh cuba memperbaharui sambungan sehingga 24 jam jika tab kekal aktif, tertakluk pada kuota dan sokongan Google."
        });
      }
      lastStatus=response.status;
      lastReason=String(json?.error?.status||"UPSTREAM").slice(0,40);
      lastMessage=String(json?.error?.message||"").slice(0,400);
      console.warn("[bilik-antara-voice] token refused",{
        httpStatus:lastStatus,reason:lastReason,model:candidate
      });
      // Google's REST docs explicitly support a one-use ephemeral token without
      // the optional setup fields, should it reject those. This is a fallback ONLY for that specific
      // 400, never an attempt to bypass denied access, quotas or billing.
      if(lastStatus===400&&SETUP_FIELD.test(lastMessage)){
        const shortToken={
          uses:1,expireTime:new Date(now+5*60*1000).toISOString(),
          newSessionExpireTime:new Date(now+90*1000).toISOString()
        };
        const fallback=await fetch("https://generativelanguage.googleapis.com/v1beta/auth_tokens",{
          method:"POST",
          headers:{"Content-Type":"application/json","x-goog-api-key":key},
          body:JSON.stringify(shortToken),signal:controller.signal
        });
        const bare=await fallback.json().catch(()=>({}));
        tried.push("short-lived-token · Live API only");
        if(fallback.ok){
          if(typeof bare.name!=="string"||!bare.name.startsWith("auth_tokens/"))
            return reply(502,{error:say("Google's temporary token is not valid.","Token sementara Google tidak sah."),reason:"TOKEN_FORMAT"});
          rate(ip,true);
          return reply(200,{
            token:bare.name,
            // If the project rejects model-bound credentials, preserve the
            // previously verified standard Live path instead of guessing
            // whether an unconstrained credential permits extended thinking.
            model:candidate==="gemini-3.8-live-extended-thinking"?"gemini-3.8-live":candidate,
            durationSeconds:300,
            tokenMode:"temporary-live-only",
            notice:"Token Live sementara sah lima minit untuk membuka sambungan. Ini bukan tempoh keseluruhan penggunaan harian; penyambungan semula memerlukan token baharu."
          });
        }
        lastStatus=fallback.status;
        lastReason=String(bare?.error?.status||"UPSTREAM").slice(0,40);
        lastMessage=String(bare?.error?.message||"").slice(0,400);
        console.warn("[bilik-antara-voice] short-lived fallback refused",{
          httpStatus:lastStatus,reason:lastReason
        });
        break outer;
      }
      // Never keep retrying on bad credentials, quota or paid-plan errors.
      if(lastStatus!==400&&lastStatus!==404)break outer;
    }
    const lower=lastMessage.toLowerCase();
    const error=/billing|payment|restricted.*tier/.test(lower)?say("Google says the project needs suitable access or billing. Aksara changed no charge or plan.","Google menyatakan projek memerlukan akses/bil yang sesuai. Tiada caj atau pelan ditukar oleh Bilik Antara."):
      /leaked|blocked.*key/.test(lower)?"Kunci API projek disekat oleh Google. Semak kunci di AI Studio.":
      lastStatus===429?say("The free Gemini Live quota is full for now (429).","Kuota Gemini Live percuma penuh buat sementara (429)."):
      [401,403].includes(lastStatus)?say("The API key or project may not use Gemini Live (","Kunci atau projek API tidak dibenarkan menggunakan Gemini Live (")+lastStatus+").":
      [400,404].includes(lastStatus)?say("Google refused the Voice token settings for the models tried. Check Live API access and the setup (HTTP ","Google menolak tetapan token Voice untuk model yang dicuba. Semak akses Live API dan konfigurasi (HTTP ")+lastStatus+").":
      say("Google did not issue a Voice token (HTTP ","Google tidak mengeluarkan token Voice (HTTP ")+lastStatus+").";
    const diagnostic=["INVALID_ARGUMENT","PERMISSION_DENIED","RESOURCE_EXHAUSTED","NOT_FOUND"].includes(lastReason)?lastReason:"UPSTREAM";
    const fieldIssue=SETUP_FIELD.test(lastMessage)?"TOKEN_CONSTRAINTS":
      /newSessionExpireTime|new_session_expire_time/i.test(lastMessage)?"TOKEN_SESSION_EXPIRY":
      /expireTime|expire_time/i.test(lastMessage)?"TOKEN_EXPIRY":
      /model/i.test(lastMessage)?"MODEL_ACCESS":
      /API key|api_key/i.test(lastMessage)?"API_KEY":
      /audio|modality|config/i.test(lastMessage)?"LIVE_CONFIG":"UNKNOWN";
    return reply(lastStatus===429?429:502,{
      error,reason:"TOKEN_HTTP_"+lastStatus,diagnostic,fieldIssue,
      triedModels:tried,
      hint:"Jika masalah berulang, semak akses Gemini Live dan model tersedia dalam Google AI Studio."
    });
  }catch(e){
    return reply(502,{error:say("The Voice token connection failed. Try again.","Sambungan token Voice gagal. Cuba semula."),reason:"TOKEN_NETWORK"});
  }finally{clearTimeout(timeout);}
};

// Cross-instance front-door limit complements in-memory voice session caps.
exports.config={path:"/.netlify/functions/bilik-antara-live-token",rateLimit:{windowLimit:30,windowSize:60,aggregateBy:["ip","domain"]}};
exports.handler=follow(exports.handler);
