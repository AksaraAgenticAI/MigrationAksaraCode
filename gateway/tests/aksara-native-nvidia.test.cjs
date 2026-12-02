"use strict";
const test=require("node:test"),assert=require("node:assert/strict");
const R=require("../netlify/functions/aksara-native-provider-router"),G=require("../netlify/functions/aksara-native-chat");
const Mesh=require("../netlify/functions/aksara-adaptive-mesh");
test("retired direct NVIDIA, Z.AI and Typhoon providers cannot enter native chat routing",()=>{
 for(const id of ["nvidia","zai","typhoon"]){
  assert.ok(!Mesh.CHAT_PROVIDERS.includes(id),id+" remains in chat provider registry");
  assert.ok(!R.configured().some(p=>p.id===id),id+" remains directly configured");
 }
 const request=G.validate({nativeProtocol:1,nativePlan:{purpose:"chat",task:"general",effort:"low",providers:["gemini","nvidia","zai","typhoon"],search:false},question:"hello",history:[],memoryNotes:""});
 assert.deepEqual(request.providers,["gemini"]);
});
