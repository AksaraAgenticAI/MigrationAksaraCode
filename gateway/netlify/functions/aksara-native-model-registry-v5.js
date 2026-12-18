"use strict";
// Separate runtime-only registry. No Web quality scores or shared intelligence state.
const R=require("./aksara-native-runtime-v5").sharedRuntime;
const CAPS=Object.freeze({groq:{reasoning:"high",text:true,vision:true},openrouter:{reasoning:"variable",text:true,vision:true},workers_ai:{reasoning:"high",text:true,vision:false},sealion:{reasoning:"high",text:true,vision:false},crowllm:{reasoning:"variable",text:true,vision:false},apisfreellm:{reasoning:"variable",text:true,vision:false},nararouter:{reasoning:"variable",text:true,vision:true}});
function observe(id,{ok,latencyMs,status=0,retryAfterSeconds=0}={}){if(Object.hasOwn(CAPS,id)&&typeof ok==="boolean")R.observe(id,ok,latencyMs,status,Date.now(),retryAfterSeconds);}
function select(providers,{thinking="low",images=false,task="general",prefer=""}={}){
 const list=providers.filter(p=>Object.hasOwn(CAPS,p.id)&&(!images||CAPS[p.id].vision));
 const order=R.order(list.map(p=>p.id),thinking,Date.now(),prefer,task);
 return order.map(id=>list.find(p=>p.id===id));
}
// A pinned model is validated directly, never re-selected mid-tool exchange.
function naraEligible(model,tool=false,vision=false,now=Date.now()){
 const allowed=require("./aksara-adaptive-mesh").NARA_MODELS;
 if(!allowed.includes(model)||R.get("nararouter:"+model,now).until>now)return false;
 const feature=vision?"multimodal":tool?"functionCalling":null;
 return !feature||model===(vision?allowed[1]:allowed[0])||
  require("./aksara-native-provider-potential").evidence("nararouter",feature,true,now,model).verified;
}
function selectNaraModel(level,stream=false,tool=false,vision=false,now=Date.now()){
 const allowed=require("./aksara-adaptive-mesh").NARA_MODELS;
 const feature=vision?"multimodal":tool?"functionCalling":null;
 const observed=feature?allowed.filter(model=>require("./aksara-native-provider-potential").evidence("nararouter",feature,true,now,model).verified):[];
 // Keep the configured exploration route; only exact, fresh evidence can add another model.
 const preferred=feature?[...new Set([...observed,vision?allowed[1]:allowed[0]])]:allowed;
 const ids=preferred.filter(model=>naraEligible(model,tool,vision,now)).map(model=>"nararouter:"+model);
 const ordered=R.order(ids,level,now,"","general",{modelSelection:true});
 const verified=ordered.find(id=>observed.includes(id.slice("nararouter:".length)));
 return (verified||ordered[0])?.slice("nararouter:".length)||null;
}
function orderNaraModels(level,now=Date.now()){
 const ids=require("./aksara-adaptive-mesh").NARA_MODELS.filter(model=>naraEligible(model,false,false,now)).map(model=>"nararouter:"+model);
 return R.order(ids,level,now,"","general",{modelSelection:true}).map(id=>id.slice("nararouter:".length));
}
function cooldownUntil(id,now=Date.now()){return R.get(id,now).until||0;}
function observeNaraModel(model,ok,ms,status,retryAfterSeconds){
 if(require("./aksara-adaptive-mesh").NARA_MODELS.includes(model))R.observe("nararouter:"+model,ok,ms,status,Date.now(),retryAfterSeconds);
}
module.exports={CAPS,observe,select,naraEligible,selectNaraModel,orderNaraModels,cooldownUntil,observeNaraModel,diagnostics:()=>R.diagnostics()};
