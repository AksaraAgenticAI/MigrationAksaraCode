"use strict";
const {readLimited}=require("./studio-http");
const fail=(message,status=400)=>Object.assign(Error(message),{status});
const MAX=3500000;
function validate(data,env=process.env){
 const provider=data.provider,language=data.language,text=typeof data.text==="string"?data.text.trim():"";
 if(!text||Array.from(text).length>200)throw fail("Teks audio mesti 1–200 aksara.");
 if(env.AKSARA_DISABLE_TOOLS==="true")throw fail("Alat audio dimatikan.",503);
 if(provider==="groq"){
  if(!["en","ar"].includes(language))throw fail("Groq Orpheus hanya bahasa Inggeris atau Arab Saudi.");
  if(env.AKSARA_FREE_FALLBACKS!=="true"||env.GROQ_FREE_CONFIRMED!=="true"||!env.GROQ_API_KEY?.trim())throw fail("Groq belum dikonfigurasi.",503);
  return {provider,language,text,model:language==="en"?"canopylabs/orpheus-v1-english":"canopylabs/orpheus-arabic-saudi",voice:language==="en"?"hannah":"noura"};
 }
 if(provider==="gemini"){
  if(!["ms","en","ar"].includes(language))throw fail("Bahasa tidak disokong.");
  if(!env.GEMINI_API_KEY?.trim())throw fail("Gemini belum dikonfigurasi.",503);
  return {provider,language,text,model:"gemini-3.8-flash-tts",voice:"Aoede"};
 }
 throw fail("Provider audio tidak disokong.");
}
function wav(pcm){
 if(!Buffer.isBuffer(pcm)||pcm.length<2||pcm.length%2||pcm.length>MAX-44)throw fail("PCM audio tidak sah.",502);
 const header=Buffer.alloc(44);
 header.write("RIFF",0);header.writeUInt32LE(pcm.length+36,4);header.write("WAVEfmt ",8);header.writeUInt32LE(16,16);header.writeUInt16LE(1,20);header.writeUInt16LE(1,22);header.writeUInt32LE(24000,24);header.writeUInt32LE(48000,28);header.writeUInt16LE(2,32);header.writeUInt16LE(16,34);header.write("data",36);header.writeUInt32LE(pcm.length,40);
 return Buffer.concat([header,pcm]);
}
async function generate(spec,{env=process.env,fetchImpl=fetch}={}){
 const signal=AbortSignal.timeout(20000);
 let response,bytes;
 if(spec.provider==="groq"){
  response=await fetchImpl("https://api.groq.com/openai/v1/audio/speech",{method:"POST",headers:{Authorization:"Bearer "+env.GROQ_API_KEY.trim(),"Content-Type":"application/json"},body:JSON.stringify({model:spec.model,input:spec.text,voice:spec.voice,response_format:"wav"}),signal,redirect:"error"});
  if(!response.ok)throw fail("Groq audio HTTP "+response.status,response.status);
  bytes=await readLimited(response,MAX);
 }else{
  const lang={ms:"Malay (Malaysia)",en:"English",ar:"Arabic"}[spec.language];
  response=await fetchImpl("https://generativelanguage.googleapis.com/v1beta/models/"+spec.model+":generateContent",{method:"POST",headers:{"x-goog-api-key":env.GEMINI_API_KEY.trim(),"Content-Type":"application/json"},body:JSON.stringify({contents:[{parts:[{text:"Read the following text verbatim in "+lang+":\n"+spec.text}]}],generationConfig:{responseModalities:["AUDIO"],speechConfig:{voiceConfig:{prebuiltVoiceConfig:{voiceName:spec.voice}}}}}),signal,redirect:"error"});
  if(!response.ok)throw fail("Gemini audio HTTP "+response.status,response.status);
  const data=JSON.parse((await readLimited(response,4800000)).toString());
  const candidate=data.candidates?.[0];
  if(candidate?.finishReason!=="STOP")throw fail("Audio tidak lengkap.",502);
  const parts=candidate.content?.parts?.filter(p=>p.inlineData)||[];
  if(parts.length!==1)throw fail("Audio Gemini tidak sah.",502);
  const a=parts[0].inlineData;
  if(!/^audio\/L16(?:;|$)/i.test(a.mimeType||"")||!/rate=24000(?:;|$)/i.test(a.mimeType||"")||typeof a.data!=="string"||a.data.length>4700000||!/^[A-Za-z0-9+/]+={0,2}$/.test(a.data))throw fail("Format audio Gemini tidak sah.",502);
  bytes=wav(Buffer.from(a.data,"base64"));
 }
 if(bytes.length<44||bytes.length>MAX||bytes.toString("ascii",0,4)!=="RIFF"||bytes.toString("ascii",8,12)!=="WAVE"||bytes.readUInt32LE(4)+8>bytes.length)throw fail("WAV tidak sah.",502);
 return {ok:true,audio:bytes.toString("base64"),mime:"audio/wav",modelName:spec.model,provider:spec.provider};
}
module.exports={validate,generate,wav};
