"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path"),crypto=require("node:crypto");
const root=path.resolve(__dirname,".."), read=p=>fs.readFileSync(path.join(root,p),"utf8");
const licenseDir="android-native/app/src/main/assets/licenses";
const manifest=[
  ["OpenRing-MIT.txt","b61094ab9e427d14913e61cea194fe9f4cee43cb","288af9bcb6d86f4f096e908dbde323fcf069e2d8"],
  ["Freedive-MIT.txt","231a5fb9155ac2b49ae3afd0502310d77be811e8","c58e13974647bd9168e973b3f3050fc77a469e1c"],
  ["Dynamic-Island-Android-MIT.txt","f9173d680cf9fda1f604b81a3f12d72ff9cf0075","8eb0a9ce0d4e43a761fb65e8c070c8d971cac1b7"],
  ["AndroidWorld-LICENSE.txt","55ddaf5edc6f6c25673aed343907d5b9dca66f84","654aa773711a7915627d351266ff5ad3f2a9bb04"],
  ["DroidRun-MIT.txt","098842a8b31afbfaab0cde586ae617670f777101","8e52a0a6627293856cbac465e78ae25cb649ad82"],
  ["Skydive-iOS-Apache-2.0.txt","10456012c84261a648005dc594c07bde4c5a5370","d645695673349e3947e8e5ae42332d0ac3164cd7"],
];
const ledger=read("docs/android-rebuild/DIVE_UPSTREAM_PROVENANCE.md");
const notices=read("THIRD_PARTY_NOTICES.md"), apkNotices=read("android-native/app/src/main/assets/THIRD_PARTY_NOTICES.md");
const licencePage=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/OpenSourceNotices.kt");
test("Dive upstream licenses are byte-identical to the pinned Git objects",()=>{
  for(const [file,commit,blob] of manifest) {
    const bytes=fs.readFileSync(path.join(root,licenseDir,file));
    assert.equal(crypto.createHash("sha1").update(Buffer.from(`blob ${bytes.length}\0`)).update(bytes).digest("hex"),blob,file);
    for(const body of [ledger,notices,apkNotices]) {
      assert.ok(body.includes(file),file);
      assert.ok(body.includes(commit),commit);
    }
    assert.ok(ledger.includes(blob),blob);
    assert.ok(licencePage.includes(`to "${file}"`),file);
  }
  const noticeFile="Skydive-iOS-NOTICE.txt";
  const skydiveNotice=fs.readFileSync(path.join(root,licenseDir,noticeFile));
  assert.equal(crypto.createHash("sha1").update(Buffer.from(`blob ${skydiveNotice.length}\0`))
    .update(skydiveNotice).digest("hex"),"24a505231de62e7bb44a3036682746de5eae80e9");
  for(const body of [ledger,notices,apkNotices]) assert.ok(body.includes(noticeFile),noticeFile);

});
test("the Dive license ledger separates upstream imports from references and preserves distribution terms",()=>{
  assert.match(ledger,/DroidRun host\/controller code is not imported/);
  assert.match(ledger,/098842a8b31afbfaab0cde586ae617670f777101/);
  assert.match(ledger,/MiniWoB HTML/);
  assert.match(ledger,/combined APK\s+remains AGPL-3\.0/);
  assert.match(apkNotices,/No MiniWoB HTML or AndroidWorld benchmark\s+runtime is included/);
});

test("each recorded source adaptation is tied to the production Kotlin source",()=>{
  const base="android-native/app/src/main/java/my/aksara/nativeapp/feature/dive/";
  const privacy=read(base+"DiveObservationPolicy.kt");
  assert.match(privacy,/b61094ab9e427d14913e61cea194fe9f4cee43cb/);
  const workflow=read(base+"DiveWorkflow.kt");
  assert.match(workflow,/231a5fb9155ac2b49ae3afd0502310d77be811e8/);
  assert.match(workflow,/getOrNull\(index\)\?\.takeIf\s*\{\s*it\.index\s*==\s*index\s*\}/);
  const accessibility=read(base+"DiveAccessibilityService.kt");
  assert.match(accessibility,/55ddaf5edc6f6c25673aed343907d5b9dca66f84/);
  assert.match(accessibility,/seenNodes\.add\(it\)/);
  const island=read(base+"DiveIslandGeometry.kt");
  assert.match(island,/f9173d680cf9fda1f604b81a3f12d72ff9cf0075/);
  assert.match(island,/selectPunchHole/);
  assert.match(island,/minByOrNull\s*\{\s*abs\(/);
  const parser=read(base+"DivePlanJson.kt");
  assert.match(parser,/098842a8b31afbfaab0cde586ae617670f777101/);
  assert.match(parser,/argumentModels\s*=\s*mapOf/);
  assert.match(parser,/row\.keys\s*==\s*argumentModels\[kind\]/);
  assert.match(parser,/!row\.containsKey\(name\)/);
  const gate=read(base+"DiveVisualCommandGate.kt");
  assert.match(gate,/10456012c84261a648005dc594c07bde4c5a5370/);
  assert.match(gate,/id\s*!=\s*commandId/);
  assert.match(gate,/frameAt\s*<=\s*lastFrameAt/);
  assert.match(gate,/frameAt\s*<\s*acknowledgedAt/);
});
