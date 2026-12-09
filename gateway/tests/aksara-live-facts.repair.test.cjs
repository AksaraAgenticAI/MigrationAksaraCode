const test=require("node:test");
const assert=require("node:assert/strict");
const Facts=require("../netlify/functions/aksara-live-facts.js");
test("named city is parsed before current-time suffix and overrides device location",async()=>{
 const calls=[];
 const now=new Date("2026-12-09T04:00:00Z");
 const result=await Facts.answer("Bagaimana keadaan cuaca di Shah Alam sekarang?",{now,coarseLocation:{latitude:3.1,longitude:101.6},fetchImpl:async url=>{
 calls.push(url);
 return {ok:true,json:async()=>calls.length===1?{results:[{country_code:"MY",latitude:3.07,longitude:101.51,name:"Shah Alam"}]}:{current:{temperature_2m:29,precipitation:0,time:"2026-12-09T12:00"}}};
 }});
 assert.match(calls[0],/name=Shah%20Alam&/);
 assert.match(calls[1],/latitude=3.07&longitude=101.51/);
 assert.equal(result.status,"verified");
 assert.match(result.reply,/Shah Alam.*29°C/);
});
test("multi-line and denied queries are not classified as standalone facts",()=>{
 assert.equal(Facts.classify("Cuaca sekarang\nTulis kod"),null);
 assert.equal(Facts.classify("Jangan cari cuaca sekarang"),null);
});
test("prayer source date must match",async()=>{
 const result=await Facts.answer("Waktu solat di Kajang hari ini",{now:new Date("2026-12-09T04:00:00Z"),fetchImpl:async url=>({ok:true,json:async()=>url.includes("geocoding")?{results:[{country_code:"MY",latitude:2.99,longitude:101.79,name:"Kajang"}]}:url.includes("detect")?{zone:"SGR01"}:{prayerTime:[{date:"2026-12-08",fajr:"06:00",dhuhr:"13:00",asr:"16:30",maghrib:"19:00",isha:"20:00"}]}})});
 assert.equal(result.status,"source_unavailable");
});

test("standalone live facts never consume mixed or multiple requests",()=>{
 for(const q of ["Cuaca sekarang dan cari berita terkini","Cuaca sekarang; status GitHub","Cuaca sekarang dan waktu solat hari ini","Waktu Maghrib dan Isyak hari ini","Cuaca sekarang? Apa model kau?","Cuaca hari ini dan terangkan AI"])assert.equal(Facts.classify(q),null,q);
 assert.deepEqual(Facts.classify("Cuaca di Kajang sekarang?"),{kind:"weather",when:"current"});
 assert.equal(Facts.classify("Waktu solat Maghrib hari ini").prayer,"maghrib");
});
