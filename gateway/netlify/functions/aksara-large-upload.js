"use strict";
const {say,follow}=require("./lib/app-language");
const {spec,sign,verify,validatedFile,FILE_NAME} = require("./lib/aksara-large-upload");
const Auth=require("./lib/aksara-auth");
const HEADER=()=>({"Content-Type":"application/json; charset=utf-8","Cache-Control":"no-store",
  "Access-Control-Allow-Origin":process.env.ALLOWED_ORIGIN||"https://aksara-native-gateway.netlify.app",
  "Vary":"Origin",
  "Access-Control-Allow-Headers":"Content-Type, Origin",
  "Access-Control-Allow-Methods":"POST, OPTIONS"});
const buckets=new Map();
const result=(statusCode,data)=>({statusCode,headers:HEADER(),body:JSON.stringify(data)});
function rateLimit(ip,size=0){
  const now=Date.now(),key=String(ip||"unknown").slice(0,100);
  let value=buckets.get(key);
  if(!value||now-value.start>900000)value={start:now,count:0,bytes:0};
  if(value.count>=8||value.bytes+size>500_000_000)return true;
  value.count++;value.bytes+=size;buckets.set(key,value);
  if(buckets.size>2000)for(const [k,v] of buckets)if(now-v.start>900000)buckets.delete(k);
  return false;
}
function apiError(response,defaultText){
  return result(response.status===429?429:502,{error:response.status===429?
    say("The Gemini upload quota is full. Try again later.","Kuota upload Gemini sedang penuh. Cuba lagi kemudian."):defaultText,code:"GEMINI_FILE_ERROR"});
}
exports.handler=async event=>{
  const origin=event.headers?.origin||event.headers?.Origin;
  if(origin&&origin!==(process.env.ALLOWED_ORIGIN||"https://aksara-native-gateway.netlify.app"))
    return result(403,{error:say("This origin is not allowed.","Origin tidak dibenarkan.")});
  if(event.httpMethod==="OPTIONS")return {statusCode:204,headers:HEADER(),body:""};
  if(event.httpMethod!=="POST")return result(405,{error:say("Use POST.","POST sahaja.")});
  const who=await Auth.resolve(event),denied=Auth.gate(who);
  if(denied)return result(denied.status,{code:denied.code,error:denied.error});
  if(Buffer.byteLength(event.body||"","utf8")>5000)return result(413,{error:say("The upload request is not valid.","Permintaan upload tidak sah.")});
  let req;
  try{req=JSON.parse(event.body||"{}")}catch{return result(400,{error:say("The JSON is not valid.","JSON tidak sah.")})}
  const key=process.env.GEMINI_API_KEY;
  if(!key)return result(503,{error:say("The Gemini Files API is not set up on the gateway.","Gemini Files API belum dikonfigurasi pada backend.")});
  try{
    if(req.action==="start"){
      const file=spec(req);
      if(rateLimit(who.key,file.sizeBytes)&&Auth.note(who,"upload"))return result(429,{error:say("The upload limit is reached for now. Try again later.","Had sesi upload sementara dicapai. Cuba lagi kemudian.")});
      const res=await fetch("https://generativelanguage.googleapis.com/upload/v1beta/files",{
        method:"POST",headers:{"x-goog-api-key":key,"X-Goog-Upload-Protocol":"resumable",
          "X-Goog-Upload-Command":"start",
          "X-Goog-Upload-Header-Content-Length":String(file.sizeBytes),
          "X-Goog-Upload-Header-Content-Type":file.mimeType,"Content-Type":"application/json"},
        body:JSON.stringify({file:{display_name:file.displayName}}),
        signal:AbortSignal.timeout(15000)
      });
      if(!res.ok)return apiError(res,say("Gemini refused the upload.","Gemini tidak membenarkan sesi upload."));
      const uploadUrl=res.headers.get("x-goog-upload-url");
      let u;
      try{u=new URL(uploadUrl)}catch{return result(502,{error:say("Gemini did not return a valid upload address.","Gemini tidak memulangkan URL upload yang sah.")})}
      if(u.protocol!=="https:"||u.hostname!=="generativelanguage.googleapis.com"||u.username||u.password)
        return result(502,{error:say("The Gemini upload address is not allowed.","URL upload Gemini tidak dibenarkan.")});
      const ticket=sign("session",{mimeType:file.mimeType,sizeBytes:file.sizeBytes,exp:Date.now()+60*60*1000,
        nonce:require("node:crypto").randomUUID()});
      return result(200,{uploadUrl:u.toString(),ticket,maxBytes:file.sizeBytes});
    }
    if(req.action==="verify"){
      const ticket=verify(req.ticket,"session");
      if(!FILE_NAME.test(req.name||""))return result(400,{error:say("The Gemini file name is not valid.","Nama fail Gemini tidak sah.")});
      const res=await fetch("https://generativelanguage.googleapis.com/v1beta/"+req.name,{
        headers:{"x-goog-api-key":key},signal:AbortSignal.timeout(15000)
      });
      if(!res.ok)return apiError(res,say("The file could not be confirmed with Gemini.","Fail belum dapat disahkan dengan Gemini."));
      const data=await res.json();
      const info=validatedFile(data);
      if(info.sizeBytes!==ticket.sizeBytes||info.mimeType!==ticket.mimeType)
        return result(400,{error:say("The upload does not match the one that was started.","Metadata upload tidak sepadan dengan sesi asal.")});
      if(data.state==="FAILED")return result(422,{error:say("Gemini could not process the file.","Pemprosesan fail Gemini gagal.")});
      if(data.state!=="ACTIVE")return result(200,{status:"processing"});
      return result(200,{status:"ready",receipt:sign("file",{...info,exp:Date.now()+3*60*60*1000}),
        fileName:info.name,mimeType:info.mimeType,sizeBytes:info.sizeBytes});
    }
    if(req.action==="delete"){
      let file;
      if(req.receipt!==undefined)file=validatedFile(verify(req.receipt,"file"));
      else{
        // An upload given up before its receipt: the ticket of the session proves whose it is, by its exact size and type.
        const ticket=verify(req.ticket,"session");
        if(!FILE_NAME.test(req.name||""))return result(400,{error:say("The Gemini file name is not valid.","Nama fail Gemini tidak sah.")});
        const found=await fetch("https://generativelanguage.googleapis.com/v1beta/"+req.name,{
          headers:{"x-goog-api-key":key},signal:AbortSignal.timeout(15000)
        });
        if(!found.ok)return apiError(found,say("The temporary file could not be deleted.","Gagal memadam fail sementara."));
        file=validatedFile(await found.json());
        if(file.sizeBytes!==ticket.sizeBytes||file.mimeType!==ticket.mimeType)
          return result(400,{error:say("The upload does not match the one that was started.","Metadata upload tidak sepadan dengan sesi asal.")});
      }
      const res=await fetch("https://generativelanguage.googleapis.com/v1beta/"+file.name,{
        method:"DELETE",headers:{"x-goog-api-key":key},signal:AbortSignal.timeout(15000)
      });
      return res.ok?result(200,{deleted:true}):apiError(res,say("The temporary file could not be deleted.","Gagal memadam fail sementara."));
    }
    return result(400,{error:say("Unknown upload action.","Tindakan upload tidak dikenal.")});
  }catch(error){
    const message=/credential|proof|expired|metadata|mime|file name|URI|size|Jenis|saiz|Maximum|Invalid|Upload/.test(error.message||"")?
      error.message:say("The upload is unavailable. Try again.","Sesi upload tidak tersedia. Cuba semula.");
    return result(/timeout/i.test(error.name||"")?504:400,{error:message});
  }
};
exports.handler=follow(exports.handler);
