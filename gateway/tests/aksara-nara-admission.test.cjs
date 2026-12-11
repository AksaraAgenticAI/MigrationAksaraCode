"use strict";
const test=require("node:test"),assert=require("node:assert/strict");
const M=require("../netlify/functions/aksara-adaptive-mesh");
const R=require("../netlify/functions/aksara-native-model-registry-v5");
const Router=require("../netlify/functions/aksara-native-provider-router");
test("NaraRouter fixed free catalogue and capability selection",()=>{
 assert.deepEqual(M.NARA_MODELS,["mistral-medium-free","glm-5.3-flash-free","muse-ember-1.1-free","subq-savant-1.4"]);
 assert.ok(!M.CHAT_PROVIDERS.includes("kilo"));assert.ok(!M.CHAT_PROVIDERS.includes("ai_horde"));
 assert.equal(R.selectNaraModel("high"),"glm-5.3-flash-free");
 assert.equal(R.selectNaraModel("low",false,true),"mistral-medium-free");
 assert.equal(R.selectNaraModel("low",false,false,true),"glm-5.3-flash-free");
});
test("NaraRouter follows the shared fallback policy and requires only its server key",()=>{
 const keys=["AKSARA_FREE_FALLBACKS","NARA_API_KEY"],old=keys.map(k=>process.env[k]);
 try{process.env.AKSARA_FREE_FALLBACKS="true";delete process.env.NARA_API_KEY;
 assert.ok(!Router.configured().some(p=>p.id==="nararouter"));process.env.NARA_API_KEY="fixture";
 const p=Router.configured().find(p=>p.id==="nararouter");assert.equal(p.url,"https://router.bynara.id/v1/chat/completions");assert.equal(p.key,"NARA_API_KEY");assert.equal(p.allow,null);
 const Potential=require("../netlify/functions/aksara-native-provider-potential");
 assert.equal(Potential.imageProvider("nararouter",{}),false);
 assert.equal(Potential.imageProvider("nararouter",{AKSARA_FREE_FALLBACKS:"true",NARA_API_KEY:"fixture"}),true);
 process.env.AKSARA_FREE_FALLBACKS="false";assert.ok(!Router.configured().some(p=>p.id==="nararouter"));
 }finally{keys.forEach((k,i)=>{if(old[i]===undefined)delete process.env[k];else process.env[k]=old[i];});}
});
