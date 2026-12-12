"use strict";
// Expose only observed numeric usage for the current answer; never account balance or raw headers.
function normalize(provider,row){
 if(!row||typeof row!=="object")return null;
 const count=k=>Number.isSafeInteger(row[k])&&row[k]>=0&&row[k]<=1e9?row[k]:undefined;
 const input=count(provider==="gemini"?"promptTokenCount":"prompt_tokens");
 const output=count(provider==="gemini"?"candidatesTokenCount":"completion_tokens");
 // Do not estimate a provider's total: reasoning/cache semantics may differ.
 const total=count(provider==="gemini"?"totalTokenCount":"total_tokens");
 const costUsd=provider==="openrouter"&&typeof row.cost==="number"&&Number.isFinite(row.cost)&&row.cost>=0&&row.cost<=1e6?row.cost:undefined;
 const detail=(obj,key)=>Number.isSafeInteger(obj?.[key])&&obj[key]>=0&&obj[key]<=1e9?obj[key]:undefined;
 const reasoning=provider==="gemini"?count("thoughtsTokenCount"):detail(row.completion_tokens_details,"reasoning_tokens");
 const cachedInput=provider==="gemini"?count("cachedContentTokenCount"):detail(row.prompt_tokens_details,"cached_tokens");
 return input===undefined&&output===undefined&&total===undefined&&costUsd===undefined&&reasoning===undefined&&cachedInput===undefined?null:{input,output,total,costUsd,...(reasoning!==undefined?{reasoning}:{}),...(cachedInput!==undefined?{cachedInput}:{})};
}
function quota(headers){
 const count=k=>{const s=headers?.get?.(k);return typeof s==="string"&&/^\d{1,12}$/.test(s)?Number(s):undefined;};
 const remaining=count("x-ratelimit-remaining-tokens"),limit=count("x-ratelimit-limit-tokens");
 const raw=headers?.get?.("x-ratelimit-reset-tokens");
 const reset=typeof raw==="string"&&/^[0-9a-zA-Z. :+-]{1,40}$/.test(raw)?raw:undefined;
 return remaining===undefined&&limit===undefined&&reset===undefined?null:{remaining,limit,reset};
}
// Sum only fields reported for every successful call. Missing usage is not zero.
// Count the admitted function round trip, not intent, retries or failed calls.
function combine(provider,rows){
 const reports=rows.map(row=>normalize(provider,row));
 const out={calls:rows.length,reportedCalls:reports.filter(Boolean).length};
 for(const key of ["input","output","total","costUsd","reasoning","cachedInput"]){
  if(reports.length&&reports.every(row=>typeof row?.[key]==="number")){
   const sum=reports.reduce((n,row)=>n+row[key],0);
   if(Number.isFinite(sum)&&sum>=0&&sum<=(key==="costUsd"?1e6:1e9))out[key]=sum;
  }
 }
 return out;
}
module.exports={normalize,quota,combine};
