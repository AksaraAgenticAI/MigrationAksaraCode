const test=require("node:test");
const assert=require("node:assert/strict");
const Facts=require("../netlify/functions/aksara-live-facts.js");
const Intent=require("../netlify/functions/aksara-native-intent.js");
const json=(name)=>({results:[{country_code:"MY",latitude:name==="Kajang"?2.99:3.07,longitude:name==="Kajang"?101.79:101.51,name}]});
test("a named place from the structured request overrides device location",async()=>{
 const calls=[];
 const now=new Date("2026-12-09T04:00:00Z");
 const result=await Facts.answer({kind:"weather",when:"current",place:"Shah Alam"},{now,coarseLocation:{latitude:3.1,longitude:101.6},fetchImpl:async url=>{
 calls.push(url);
 return {ok:true,json:async()=>calls.length===1?json("Shah Alam"):{current:{temperature_2m:29,precipitation:0,time:"2026-12-09T12:00"}}};
 }});
 assert.match(calls[0],/name=Shah%20Alam&/);
 assert.match(calls[1],/latitude=3.07&longitude=101.51/);
 assert.equal(result.status,"verified");
 assert.match(result.reply,/Shah Alam.*29°C/);
});
test("a request without a place never guesses a location",async()=>{
 const result=await Facts.answer({kind:"weather",when:"today",place:""},{fetchImpl:async()=>{throw new Error("no network without a place");}});
 assert.equal(result.status,"location_required");
});
test("invalid structured requests are rejected before any network call",async()=>{
 const never=async()=>{throw new Error("network");};
 for(const intent of [null,{kind:"stock",when:"today"},{kind:"weather",when:"yesterday"},{kind:"prayer",when:"current"},{kind:"prayer",when:"today",prayer:"duha"}])
  assert.equal(await Facts.answer(intent,{fetchImpl:never}),null);
});
test("prayer source date must match",async()=>{
 const result=await Facts.answer({kind:"prayer",when:"today",place:"Kajang"},{now:new Date("2026-12-09T04:00:00Z"),fetchImpl:async url=>({ok:true,json:async()=>url.includes("geocoding")?json("Kajang"):url.includes("detect")?{zone:"SGR01"}:{prayerTime:[{date:"2026-12-10",fajr:"05:50:00",dhuhr:"13:10:00",asr:"16:20:00",maghrib:"19:15:00",isha:"20:30:00"}]}})});
 assert.equal(result.status,"source_unavailable");
});
test("the provider proposes live facts as a validated structured action",()=>{
 assert.deepEqual(Intent.parse(JSON.stringify({action:"live.prayer",prompt:"Kajang",when:"tomorrow",prayer:"maghrib"}),"waktu maghrib esok"),{action:"live.prayer",prompt:"Kajang",when:"tomorrow",prayer:"maghrib"});
 assert.deepEqual(Intent.parse(JSON.stringify({action:"live.weather",prompt:"",when:"current"}),"cuaca"),{action:"live.weather",prompt:"",when:"current"});
 for(const bad of [{action:"live.prayer",prompt:"Kajang",when:"current"},{action:"live.weather",prompt:"Kajang",when:"today",prayer:"isyak"},{action:"live.weather",prompt:"x",when:"soon"},{action:"live.weather",prompt:"https://x.example/",when:"today"},{action:"web.search",prompt:"x",when:"today"}])
  assert.equal(Intent.parse(JSON.stringify(bad),"cuaca"),null,JSON.stringify(bad));
});
