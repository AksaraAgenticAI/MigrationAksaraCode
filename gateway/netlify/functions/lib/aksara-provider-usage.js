"use strict";
// Expose only observed numeric usage for the current answer; never account balance or raw headers.
function normalize(provider,row){
 if(!row||typeof row!=="object")return null;
 const count=k=>Number.isSafeInteger(row[k])&&row[k]>=0&&row[k]<=1e9?row[k]:undefined;
 const input=count(provider==="gemini"?"promptTokenCount":"prompt_tokens");
 const output=count(provider==="gemini"?"candidatesTokenCount":"completion_tokens");
 const total=count(provider==="gemini"?"totalTokenCount":"total_tokens")??(input!==undefined&&output!==undefined?input+output:undefined);
 const costUsd=provider==="openrouter"&&typeof row.cost==="number"&&Number.isFinite(row.cost)&&row.cost>=0&&row.cost<=1e6?row.cost:undefined;
 return input===undefined&&output===undefined&&total===undefined&&costUsd===undefined?null:{input,output,total,costUsd};
}
module.exports={normalize};
