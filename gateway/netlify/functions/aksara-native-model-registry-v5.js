"use strict";
// Separate runtime-only registry. No Web quality scores or shared intelligence state.
const R=require("./aksara-native-runtime-v5").sharedRuntime;
const CAPS=Object.freeze({groq:{reasoning:"high",text:true,vision:true},openrouter:{reasoning:"variable",text:true,vision:true},workers_ai:{reasoning:"high",text:true,vision:false},sealion:{reasoning:"high",text:true,vision:false},crowllm:{reasoning:"variable",text:true,vision:false},apisfreellm:{reasoning:"variable",text:true,vision:false},kilo:{reasoning:"variable",text:true,vision:false},ovhcloud:{reasoning:"variable",text:true,vision:false},pollinations:{reasoning:"none",text:true,vision:false},grexlabs:{reasoning:"variable",text:true,vision:false},llmfaucet:{reasoning:"variable",text:true,vision:false}});
function observe(id,{ok,latencyMs,status=0,retryAfterSeconds=0}={}){if(Object.hasOwn(CAPS,id)&&typeof ok==="boolean")R.observe(id,ok,latencyMs,status,Date.now(),retryAfterSeconds);}
function select(providers,{thinking="low",images=false,task="general",prefer=""}={}){
 const list=providers.filter(p=>Object.hasOwn(CAPS,p.id)&&(!images||CAPS[p.id].vision));
 const order=R.order(list.map(p=>p.id),thinking,Date.now(),prefer,task);
 return order.map(id=>list.find(p=>p.id===id));
}
module.exports={CAPS,observe,select,diagnostics:()=>R.diagnostics()};
