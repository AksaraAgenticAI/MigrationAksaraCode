const test=require("node:test"),assert=require("node:assert/strict");
const {createRuntime}=require("../netlify/functions/aksara-native-runtime-v5");
test("task and effort ranking use measured model evidence without excluding other providers",()=>{
 const r=createRuntime(),ids=["route-a","route-b"],now=1000;
 for(let i=0;i<3;i++){
  r.observe("route-a",true,200,200,now+i,0,{effort:"low",task:"general",model:"a"});
  r.observe("route-b",true,800,200,now+i,0,{effort:"medium",task:"technical",model:"b",reasoningTokens:80,reasoningControlAccepted:true});
 }
 assert.deepEqual(r.order(ids,"low",1010,"","general"),ids);
 assert.deepEqual(r.order(ids,"medium",1010,"","technical"),ids); // reasoning activity cannot outweigh measured latency
 assert.deepEqual(r.order(ids,"high",1010,"","unseen"),ids);
});
test("task evidence is not a cooldown override or a permanent model preference",()=>{
 const r=createRuntime(),ids=["route-a","route-b"];
 r.observe("route-a",true,200,200,1000,0,{effort:"high",task:"technical",model:"a",reasoningTokens:100});
 r.observe("route-b",true,250,200,1001,0,{effort:"high",task:"technical",model:"b"});
 r.observe("route-a",false,0,429,1002,60,{effort:"high",task:"technical"});
 assert.deepEqual(r.order(ids,"high",1003,"","technical"),["route-b"]);
 r.observe("route-a",true,200,200,70000,0,{effort:"high",task:"technical",model:"replacement"});
 assert.equal(r.order(ids,"high",70001,"","technical").length,2);
 assert.equal(r.order(ids,"high",2000000,"","technical").length,2);
});
test("unreported reasoning is not invented and ordinary health ranking still works",()=>{
 const r=createRuntime();r.observe("route-a",true,200,200,1000);r.observe("route-b",true,800,200,1001);
 assert.deepEqual(r.order(["route-b","route-a"],"high",1002,"","technical"),["route-a","route-b"]);
});
