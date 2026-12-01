"use strict";
// Separate runtime-only registry. No Web quality scores or shared intelligence state.
const R=require("./aksara-native-runtime-v5").createRuntime();
const CAPS=Object.freeze({nvidia:{reasoning:"high",text:true,vision:false},groq:{reasoning:"high",text:true,vision:true},openrouter:{reasoning:"variable",text:true,vision:true},workers_ai:{reasoning:"high",text:true,vision:false},zai:{reasoning:"high",text:true,vision:true},typhoon:{reasoning:"variable",text:true,vision:false},sealion:{reasoning:"high",text:true,vision:false},crowllm:{reasoning:"variable",text:true,vision:false}});
function observe(id,{ok,latencyMs}={}){if(Object.hasOwn(CAPS,id)&&typeof ok==="boolean")R.observe(id,ok,latencyMs);}
function select(providers,{thinking="low",images=false}={}){
 const list=providers.filter(p=>Object.hasOwn(CAPS,p.id)&&(!images||CAPS[p.id].vision));
 const order=R.order(list.map(p=>p.id),thinking);
 return order.map(id=>list.find(p=>p.id===id));
}
module.exports={CAPS,observe,select,diagnostics:()=>R.diagnostics()};
