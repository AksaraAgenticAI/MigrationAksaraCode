"use strict";
const test=require("node:test"),assert=require("node:assert/strict");
const Usage=require("../netlify/functions/lib/aksara-public-usage");
const MONDAY=Date.parse("2027-01-03T17:00:00Z"),WEEK=7*86400000; // Monday 01:00 in Malaysia
function setup(t){
 const rows=new Map();let version=0;
 const blobs={getWithMetadata:async key=>{await null;const row=rows.get(key);return row?{data:JSON.parse(row.value),etag:row.etag}:null;},
  setJSON:async(key,value,{onlyIfMatch,onlyIfNew}={})=>{await null;const row=rows.get(key);if(onlyIfNew&&row||onlyIfMatch&&row?.etag!==onlyIfMatch)return {modified:false};rows.set(key,{value:JSON.stringify(value),etag:"e"+ ++version});return {modified:true};},
  delete:async key=>{rows.delete(key);},list:async({prefix})=>({blobs:[...rows.keys()].filter(key=>key.startsWith(prefix)).map(key=>({key}))})};
 const open=Usage.openStore;Usage.openStore=()=>blobs;t.after(()=>{Usage.openStore=open;});return rows;
}
const env={};
test("a finished week is published with exact counts, and what it was counted with is gone",async t=>{
 const rows=setup(t);
 for(let phone=0;phone<47;phone++)for(let i=0;i<3;i++)await Usage.record("answers","inst:"+phone,{now:MONDAY,env});
 await Usage.record("pictures","inst:1",{now:MONDAY,env});
 const open=JSON.stringify([...rows.values()]);
 assert.ok(!/inst:/.test(open),"no identifier is stored");
 const live=await Usage.summary({now:MONDAY+1000,env});
 assert.equal(live.week.answers,141);assert.equal(live.week.pictures,1);
 assert.ok(Math.abs(live.week.phones-47)<6);
 const shown=await Usage.summary({now:MONDAY+WEEK,env});
 assert.deepEqual(shown.previous,live.week);
 assert.deepEqual(shown.week,{start:"2027-01-11",answers:0,phones:0,speech:0,pictures:0});
 assert.deepEqual(shown.total,{answers:141,pictures:1,speech:0});
 assert.deepEqual([...rows.keys()],["summary"]);assert.ok(!/salt|seen/.test(rows.get("summary").value));
 // Asked again, and by several instances at once, a week counts once.
 await Promise.all([1,2,3].map(()=>Usage.summary({now:MONDAY+WEEK,env})));
 assert.equal((await Usage.summary({now:MONDAY+WEEK,env})).total.answers,141);
});
test("one phone, empty categories and skipped weeks remain accounted for",async t=>{
 const rows=setup(t);
 assert.equal(await Usage.summary({now:MONDAY,env}),null);
 await Usage.record("answers","inst:one",{now:MONDAY,env});
 const live=await Usage.summary({now:MONDAY,env});
 assert.deepEqual(live.week,{start:"2027-01-04",phones:1,answers:1,speech:0,pictures:0});
 await Usage.record("speech","inst:one",{now:MONDAY+2*WEEK,env});
 const later=await Usage.summary({now:MONDAY+2*WEEK,env});
 assert.equal(later.previous.answers,0);
 assert.deepEqual(later.total,{answers:1,speech:1,pictures:0});
 assert.ok(!JSON.stringify(later).match(/salt|seen|inst:one/));
});
test("one phone counts once and the owner can switch counting off",async t=>{
 const rows=setup(t);
 for(let i=0;i<200;i++)await Usage.record("answers","inst:one",{now:MONDAY,env});
 const shown=await Usage.summary({now:MONDAY,env});
 assert.equal(shown.week.phones,1);assert.equal(shown.week.answers,200);
 const before=JSON.stringify([...rows]);
 await Usage.record("answers","inst:one",{now:MONDAY,env:{AKSARA_PUBLIC_USAGE:"off"}});
 assert.equal(JSON.stringify([...rows]),before);assert.equal(await Usage.summary({env:{AKSARA_PUBLIC_USAGE:"off"}}),null);
});
test("simultaneous answers are all counted, and a broken storage disturbs nobody",async t=>{
 const rows=setup(t);
 await Promise.all([0,1,2,3].map(i=>Usage.record("answers","inst:"+i,{now:MONDAY,env})));
 assert.equal(JSON.parse(rows.get("week/2027-01-04").value).answers,4);
 Usage.openStore=()=>{throw Error("down");};
 await Usage.record("answers","inst:1",{now:MONDAY,env});
});
test("the salt of a week is its own: the same phone sets another bit",async t=>{
 const rows=setup(t),bits=[];
 for(let i=0;i<6;i++){await Usage.record("answers","inst:same",{now:MONDAY+i*WEEK,env});bits.push(JSON.parse([...rows.values()].at(-1).value).seen);}
 assert.ok(new Set(bits).size>1);
});
test("small and large counts stay exact across a Malaysia Monday boundary",async t=>{
 setup(t);
 const boundary=Date.parse("2027-01-03T16:00:00Z");
 await Usage.record("answers","inst:one",{now:boundary-1,amount:19,env});
 for(const amount of [1000,999])await Usage.record("answers","inst:one",{now:boundary,amount,env});
 const shown=await Usage.summary({now:boundary,env});
 assert.equal(shown.since,"2026-12-28");
 assert.equal(shown.previous.answers,19);
 assert.equal(shown.week.answers,1999);
 assert.equal(shown.total.answers,2018);
 assert.deepEqual(Object.keys(shown.week).sort(),["answers","phones","pictures","speech","start"]);
});
test("the stream counts a question's answer once and nothing else, and the public route needs no token",async t=>{
 setup(t);const counted=[],record=Usage.record;Usage.record=async(...args)=>{counted.push(args[0]);};t.after(()=>{Usage.record=record;});
 const chat=require("../netlify/functions/aksara-native-chat"),handler=chat.handler;t.after(()=>{chat.handler=handler;});
 const {default:stream}=await import("../entrypoints/aksara-native-stream.mjs");
 const ask=async(answer,body)=>{chat.handler=async()=>({statusCode:200,body:JSON.stringify(answer)});const pending=[];
  await (await stream(new Request("https://gateway.test/x",{method:"POST",body:JSON.stringify(body)}),{ip:"192.0.2.1",waitUntil:work=>pending.push(work)})).text();await Promise.all(pending);};
 const question={nativePlan:{purpose:"chat"}};
 await ask({reply:"hai",provider:"ilmu"},question);assert.deepEqual(counted,["answers"]);
 await ask({reply:"hai",provider:"ilmu",nativeAction:{action:"web.search"}},question);
 await ask({reply:"hai",provider:"ilmu"},{...question,nativeSynthesis:true});await ask({reply:"hai",provider:"ilmu"},{nativePlan:{purpose:"summary"}});
 await ask({reply:"4",provider:"aksara_local"},question);assert.equal(counted.length,1);
 const {default:entry}=await import("../entrypoints/aksara-public-usage.mjs");

 const reply=await entry(new Request("https://gateway.test/.netlify/functions/aksara-public-usage"));
 assert.deepEqual(await reply.json(),{version:1,summary:null});assert.match(reply.headers.get("cache-control"),/max-age=3600/);
 assert.equal((await entry(new Request("https://gateway.test/",{method:"POST"}))).status,405);
});
