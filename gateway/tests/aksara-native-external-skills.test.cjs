const test=require("node:test"),assert=require("node:assert/strict"),core=require("../netlify/functions/aksara-native-skills-v9");
test("Native gateway accepts only fixed external playbook IDs and keeps the chat cap",()=>{assert.equal(core.rows.length,100);assert.equal(core.external.length,50);assert.equal(core.external.filter(r=>r.id.startsWith("nv")).length,40);assert.equal(core.external.filter(r=>r.id.startsWith("hm")).length,10);assert.equal(new Set([...core.rows,...core.external].map(r=>r.id)).size,150);for(const r of core.external){assert.deepEqual(core.select([r.id],"chat"),[r.id]);assert.ok(r.guide.length>0);}assert.deepEqual(core.select(["nv001","hm001","evil"],"reflection"),[]);assert.equal(core.select(core.external.map(r=>r.id),"chat").length,4);});

test("manual guidance eligibility precedes the cap",()=>{
 assert.deepEqual(core.select(["s021","s024","s030","s025","s001","s073","s071"],"chat",{manualGuidance:true,document:true,media:true}),["s001","s073","s071"]);
 assert.deepEqual(core.select(["s073","s071","s001"],"chat",{manualGuidance:true}),["s001"]);
});
test("Android and gateway agree on all 150 immutable playbooks",()=>{
 const fs=require("node:fs"),path=require("node:path");
 const root=path.resolve(__dirname,"../../android-native/app/src/main/java/my/aksara/nativeapp/core/network");
 const source=["NativeSkillRegistryV9.kt","NativeExternalSkills.kt"].map(n=>fs.readFileSync(path.join(root,n),"utf8")).join("\n");
 const rows=[...source.matchAll(/Skill\("([^"]+)","([^"]+)","([^"]+)",listOf\((.*?)\),"([^"]*)"\)/g)]
  .map(m=>({id:m[1],domain:m[2],title:m[3],aliases:JSON.parse("["+m[4]+"]"),guide:m[5]}));
 const gateway=[...core.rows,...core.external];
 assert.equal(rows.length,150);
 assert.equal(new Set(rows.map(r=>r.id)).size,150);
 assert.deepEqual(rows.map(r=>r.id),gateway.map(r=>r.id));
 for(const row of rows){
  const peer=gateway.find(r=>r.id===row.id);
  for(const key of ["domain","title","guide"])assert.equal(row[key],peer[key],row.id+" "+key);
  if(peer.aliases)assert.deepEqual(row.aliases,peer.aliases,row.id+" aliases");
 }
});
