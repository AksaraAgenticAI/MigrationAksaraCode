"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
test("Resumed Main Chat remains one indexed session",()=>{
 const vm=read("feature/chat/ChatViewModel.kt"), merge=read("feature/chat/SessionMerge.kt");
 assert.ok(vm.includes("mergeActiveSessionArchive(snapshot.archive"));
 assert.ok(!vm.includes("|| it.resumedFromHistory"));
 assert.ok(merge.includes("return updated.take(insertAt)+additions+updated.drop(insertAt)"));
});
test("Context compaction retains capacity for recent turns",()=>{
 const c=read("feature/chat/ContextPolicy.kt");
 assert.ok(c.includes("val available=minOf(remaining,cap)"));
 assert.ok(c.includes("budget/2"));
});
test("Provider status normalizes contradictory evidence",()=>{
 const p=read("feature/chat/ProviderConnectionStatus.kt"),h=read("feature/chat/ProviderHealthSnapshot.kt");
 assert.ok(p.indexOf("http == 429")<p.indexOf('if (value == "online"'));
 assert.ok(h.includes("ProviderConnectionStatus.state(entry.string"));
});
test("Stale foreground stop does not terminate current chat",()=>{
 const s=read("feature/chat/ChatForegroundService.kt");
 assert.ok(s.includes("else if(active==null)stopSelf(startId)"));
 assert.ok(s.includes("if(id==null||id!=active){if(active==null)"));
});
test("Complete response is bounded explicitly and evidence deduplicated",()=>{
 const a=read("core/network/ChatApi.kt");
 assert.ok(a.includes("if (reply.length > 40_000)"));
 assert.ok(a.includes("toolNames,uniqueUrls.size"));
});
test("Explicit attachment filename retains the active attachment",()=>{
 assert.ok(read("feature/chat/AttachmentContinuity.kt").includes("text.contains(name, ignoreCase = true)"));
});

test("Research budgets and evidence handoff remain bounded",()=>{
 const b=read("feature/chat/AksaraNativeSystemBridge.kt"),d=read("feature/chat/AksaraDeepResearch.kt");
 assert.ok(b.includes("NativeToolRouter.Tool.RESEARCH->240_000L"));
 assert.ok(b.includes("withTimeoutOrNull(60_000L){DeepResearchEngine.query"));
 assert.ok(b.includes("withTimeoutOrNull(45_000L){DeepResearchEngine.query"));
 assert.ok(d.includes("check(result.nativeAction==null)"));
});
test("Capability registry covers all known provider IDs",()=>{
 const p=read("feature/chat/P3Intelligence.kt");
 assert.ok(p.includes("if(provider !in ProviderConnectionStatus.expected)continue"));
 assert.ok(p.includes("count<24&&rows.size<240"));
});


test("Agent input and previews use bounded isolated paths and actual engine records",()=>{
 const a=read("feature/chat/AutonomousInlineInput.kt"), p=read("core/storage/ArtifactPreviewWidgets.kt"), c=read("feature/chat/AutonomousCore.kt"), e=read("feature/chat/AutonomousOpenCodeProgress.kt"), i=read("feature/chat/AutonomousArtifactIndex.kt");
 assert.match(a,/InlineInput\(redacted\)/);assert.match(a,/total<=14_400_000/);assert.match(a,/NOFOLLOW_LINKS/);
 assert.match(c,/task.inlineInput.stage\(folder\)/);assert.match(c,/AutonomousInlineInput.clean\(folder\)/);
 assert.match(p,/javaScriptEnabled=false/);assert.match(p,/blockNetworkLoads=true/);assert.match(p,/allowFileAccess=false/);
 assert.match(i,/require\(safeMember\(name\)\)/);assert.match(i,/member.size in 1\.\.limit/);
 assert.match(e,/if\(!ended\)/);assert.match(e,/"tool_use"/);assert.match(e,/"partial"/);
});


test("provider benchmark uses normalized deduplicated evidence and avoids known cooldowns",()=>{
 const c=read("feature/chat/AutonomousRuntimeCatalog.kt");assert.match(c,/ProviderHealthParser.parse\(health\)/);assert.match(c,/snapshot.providers.associateBy/);assert.match(c,/retryAfterSeconds/);assert.match(c,/gateway reports verified/);assert.match(c,/optInt\("passed",-1\) in 0\.\./);
});
