"use strict";
const test=require("node:test"),assert=require("node:assert/strict");
const Ilmu=require("../netlify/functions/lib/aksara-ilmu");

// Reference calculation from the previous gateway. No provider requests are made.
const size=value=>Buffer.byteLength(typeof value==="string"?value:JSON.stringify(value??""),"utf8");
function reference(body){
 let bytes=size(body),files=0;
 for(const message of body.messages){
  if(Array.isArray(message.content))for(const part of message.content)if(part.type!=="text"){bytes-=size(part);files++;}
 }
 const price=Ilmu.MODELS[body.model];
 return {amount:Math.ceil((bytes+files*20000)*price.input+body.max_tokens*price.output+(price.searches?40000:0)),sent:files?0:size(body)};
}
const image={type:"image_url",image_url:{url:"data:image/png;base64,"+"A".repeat(1024*1024)}};
const pdf={type:"file",file:{file_data:"data:application/pdf;base64,"+"B".repeat(1024*1024)}};
const text={type:"text",text:'Bahasa Melayu: café, 中文, 🌷, "petikan"\n'};
const cases=[
 [{role:"system",content:"Arahan"},{role:"user",content:text.text}],
 [{role:"user",content:[text]}],
 [{role:"user",content:[image,text,pdf]},{role:"assistant",content:"Baik"},{role:"user",content:[image]}],
 [{role:"user",content:[{type:"image_url",image_url:{url:"data:quoted,\\\"é"}}]}],
 [{role:"user",content:[]}],
 [{role:"user",content:[text,'legacy "part"']}]
];
test("cost reservation and sent-byte accounting match the previous calculation for all ILMU models",async t=>{
 t.mock.method(Ilmu.ledger,"store",()=>({async getWithMetadata(){return null;},async setJSON(){return {modified:true};}}));
 const limits=["ILMU_MONTHLY_LIMIT_MYR","ILMU_WEEKLY_LIMIT_MYR","ILMU_DAILY_LIMIT_MYR","ILMU_DAILY_LIMIT_PER_IP_MYR"];
 const old=limits.map(key=>process.env[key]);
 for(const key of limits)process.env[key]="10";
 t.after(()=>limits.forEach((key,i)=>old[i]===undefined?delete process.env[key]:process.env[key]=old[i]));
 for(const model of Object.keys(Ilmu.MODELS))for(const messages of cases){
  const body={model,messages,max_tokens:8192,stream:true},before=structuredClone(body),expected=reference(body);
  assert.equal(Ilmu.reservation(body),expected.amount);
  const hold=await Ilmu.reserve(body,Date.UTC(2026,11,28));
  assert.equal(hold.amount,expected.amount);assert.equal(hold.sent,expected.sent);
  assert.deepEqual(body,before,"the provider receives its original content");
 }
});

test("reservation measurement serializes text-only bodies once and never serializes the encoded media",async t=>{
 t.mock.method(Ilmu.ledger,"store",()=>({async getWithMetadata(){return null;},async setJSON(){return {modified:true};}}));
 const original=JSON.stringify,marker="A".repeat(128);
 let serialized=0,bodyCalls=0;
 const textBody={model:Ilmu.PLAN,max_tokens:8192,messages:cases[0]};
 const mediaBody={model:Ilmu.PLAN,max_tokens:8192,messages:cases[2]};
 t.mock.method(JSON,"stringify",function(value,...args){
  const result=original.call(JSON,value,...args);
  if(value===textBody)bodyCalls++;
  if(typeof result==="string"&&result.includes(marker))serialized++;
  return result;
 });
 await Ilmu.reserve(textBody,Date.UTC(2026,11,28));
 await Ilmu.reserve(mediaBody,Date.UTC(2026,11,28));
 assert.deepEqual({bodyCalls,serialized},{bodyCalls:1,serialized:0});
});
