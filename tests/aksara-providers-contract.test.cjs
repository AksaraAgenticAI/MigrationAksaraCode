"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const {spawnSync}=require("node:child_process");
const root=path.resolve(__dirname,"..");
const read=file=>fs.readFileSync(path.join(root,file),"utf8");
const {providers}=JSON.parse(read("contracts/aksara-providers.json"));
const main="android-native/app/src/main/java/my/aksara/nativeapp/";

test("the owner's thirteen providers keep their names, order and access",()=>{
 assert.deepEqual(providers.map(p=>p.name+" · "+p.access),["Nara Router · API Key","Open Router · API Key","Groq · API Key","Gemini · API Key",
  "SEA Lion · API Key","Cloud Flare · API Key","Crow LLM · API Key","ApisFree LLM · IP Based","Faucet LLM · IP Based","Kilo · IP Based",
  "Horde · Anonymous","OVH Cloud · IP Based","Block Run · IP Based"]);
 const r=spawnSync(process.execPath,[path.join(root,"scripts/sync-aksara-providers.cjs"),"--check"],{encoding:"utf8"});
 assert.equal(r.status,0,r.stderr);
});
test("every provider has an implementation, artwork and attribution, and nothing implements an unknown one",()=>{
 const Mesh=require("../gateway/netlify/functions/aksara-adaptive-mesh");
 const gateway=providers.filter(p=>p.gatewayOrder).sort((a,b)=>a.gatewayOrder-b.gatewayOrder).map(p=>p.id);
 assert.deepEqual([...Mesh.CHAT_PROVIDERS],gateway);
 const router=read("gateway/netlify/functions/aksara-native-provider-router.js").match(/const PROVIDERS=\[([\s\S]*?)\n\];/)[1];
 const served=[...router.matchAll(/\{id:"(\w+)"/g)].map(m=>m[1]).concat(Mesh.NEW_PROVIDERS.map(p=>p.id),"gemini"); // Gemini has its own wire.
 assert.deepEqual([...new Set(served)].sort(),[...gateway].sort());
 const device=[...read(main+"core/network/PublicProviderCatalog.kt").matchAll(/^ {8}Provider\("(\w+)"/gm)].map(m=>m[1]);
 assert.deepEqual(device,providers.filter(p=>p.access!=="API Key").map(p=>p.id));
 const icons=read(main+"core/design/AksaraVectorIcons.kt"),notices=read("THIRD_PARTY_NOTICES.md");
 for(const {id} of providers){
  const mark="ic_provider_"+id;
  assert.ok(icons.includes(`"${id.replace(/_/g,"-")}" to R.drawable.${mark}`),id+" artwork");
  assert.ok(notices.includes(mark),id+" attribution");
 }
});
test("the feature guide names the same providers in the same groups",()=>{
 const list=names=>names.slice(0,-1).join(", ")+" and "+names.at(-1);
 const [keyed,open]=[providers.filter(p=>p.credential),providers.filter(p=>!p.credential)].map(rows=>list(rows.map(p=>p.name)));
 const guide=read("docs/FEATURES.md");assert.ok(guide.includes(keyed+" are served"));assert.ok(guide.includes(open+" are contacted"));
});
test("names of server settings never reach the Android copy",()=>{
 const kotlin=read(main+"core/network/AdaptiveProviders.kt");
 for(const {credential} of providers)if(credential)assert.ok(!kotlin.includes(credential));
});
