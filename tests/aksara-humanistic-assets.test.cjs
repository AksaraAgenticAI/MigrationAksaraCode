"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const crypto=require("node:crypto");
const root=path.join(__dirname,"..");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
const sha=b=>crypto.createHash("sha256").update(b).digest("hex");
const manifest=JSON.parse(read("android-native/artwork/humanistic-resource-manifest.json"));
const archive=fs.readFileSync(path.join(root,"android-native/artwork/humanistic-android-resources.zip"));
const registry=read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/HumanisticArtwork.kt");

function storedEntries(zip){
  const out=new Map();
  let p=0;
  while(p+30<=zip.length && zip.readUInt32LE(p)===0x04034b50){
    assert.equal(zip.readUInt16LE(p+6)&8,0,"unexpected data descriptor");
    assert.equal(zip.readUInt16LE(p+8),0,"resource archive must contain stored WebP entries");
    const size=zip.readUInt32LE(p+18), nameLen=zip.readUInt16LE(p+26), extraLen=zip.readUInt16LE(p+28);
    const name=zip.toString("utf8",p+30,p+30+nameLen);
    const start=p+30+nameLen+extraLen;
    assert.ok(start+size<=zip.length);
    assert.match(name,/^drawable-nodpi\/humanistic_[a-z0-9_]+\.webp$/);
    assert.ok(!out.has(name));
    const payload=zip.subarray(start,start+size);
    assert.equal(payload.toString("ascii",0,4),"RIFF");
    assert.equal(payload.toString("ascii",8,12),"WEBP");
    out.set(name,payload);
    p=start+size;
  }
  assert.equal(zip.readUInt32LE(p),0x02014b50);
  return out;
}
test("owner-approved Humanistic resource archive is local, complete and byte-unique",()=>{
  assert.equal(sha(archive),manifest.archiveSha256);
  const stored=storedEntries(archive);
  const assets=Object.entries(manifest.assets);
  assert.equal(stored.size,assets.length);
  assert.ok(assets.length>=251);
  const resources=new Set(), digests=new Set();
  for(const [id,a] of assets){
    assert.ok(!resources.has(a.resource),id);
    resources.add(a.resource);
    const payload=stored.get("drawable-nodpi/"+a.resource+".webp");
    assert.ok(payload,id);
    assert.equal(sha(payload),a.sha256,id);
    assert.ok(!digests.has(a.sha256),id);
    digests.add(a.sha256);
    assert.ok(registry.includes('"'+id+'" to R.drawable.'+a.resource),id);
  }
});
test("legacy semantic icon identities resolve to separate authored resources",()=>{
  const aliases=registry.slice(registry.indexOf("val iconAssets = mapOf("),registry.indexOf("fun asset("));
  const rows=[...aliases.matchAll(/"([^"]+)" to "([^"]+)"/g)];
  assert.ok(rows.length>=117);
  const ids=new Set(), artwork=new Set();
  for(const [,id,asset] of rows){
    assert.ok(!ids.has(id),id);ids.add(id);
    assert.ok(!artwork.has(asset),asset);artwork.add(asset);
    assert.ok(manifest.assets[asset],asset);
  }
  for(const [a,b] of [["repo-branch","git-branch"],["edit","pencil"]]){
    const left=rows.find(row=>row[1]===a)?.[2],right=rows.find(row=>row[1]===b)?.[2];
    assert.ok(left&&right);
    assert.notEqual(manifest.assets[left].sha256,manifest.assets[right].sha256);
  }
});
test("asset rendering uses local painters without old registry vectors or build-time favicons",()=>{
  const gradle=read("android-native/app/build.gradle.kts");
  const design=read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt");
  assert.match(gradle,/from\(zipTree\(humanisticArtworkArchive\)\)/);
  assert.match(gradle,/dependsOn\(bundleHumanisticArtwork\)/);
  assert.doesNotMatch(gradle,/bundleProviderFavicons/);
  assert.match(design,/HumanisticArtwork\.icon\(name\)/);
  assert.match(design,/painterResource\(drawable\)/);
  assert.doesNotMatch(design,/private val iconPaths|PathParser\(\)/);
});
