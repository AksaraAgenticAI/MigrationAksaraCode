"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs"),path=require("node:path");
const assets=path.join(__dirname,"../android-native/app/src/main/assets/bisik");
const frames={Idle:384,Ambient:64,Greeting:64,Thinking:64,Waiting:96,Reading:64,Writing:64,Searching:64,Listening:64,Speaking:64,Translating:64,Dreaming:96,Sleeping:96,Remembering:64,Completed:64,Error:64,Cancelled:64,Open:36,Typing:64,Close:28};
test("all Bisik Anima clips retain state routing, canvas and wall-clock duration at 32 fps",()=>{
 const routes=JSON.parse(fs.readFileSync(path.join(assets,"states.json"),"utf8"));
 assert.equal(Object.keys(routes).length,31);
 for(const name of Object.values(routes)) assert.ok(name==="Working"||name in frames,name);
 for(const [name,count] of Object.entries(frames)){
  const b=fs.readFileSync(path.join(assets,name+".webp"));
  assert.equal(b.toString("ascii",0,4),"RIFF",name);
  assert.equal(b.toString("ascii",8,12),"WEBP",name);
  let duration=0,actual=0,canvas=false;
  for(let offset=12;offset+8<=b.length;){
   const tag=b.toString("ascii",offset,offset+4),size=b.readUInt32LE(offset+4),p=offset+8;
   assert.ok(p+size<=b.length,name);
   if(tag==="VP8X"){
    assert.equal(b.readUIntLE(p+4,3)+1,192,name);
    assert.equal(b.readUIntLE(p+7,3)+1,192,name);
    canvas=true;
   }
   if(tag==="ANMF"){
    const ms=b.readUIntLE(p+12,3);
    duration+=ms; actual++;
   }
   offset=p+size+(size&1);
  }
  assert.ok(canvas,name);
  // WebP may coalesce identical neighbouring frames, but not shorten the clip.
  assert.ok(actual>=count*.9,name+" animation sample count "+actual);
  assert.equal(duration,count*31.25,name);
 }
});
