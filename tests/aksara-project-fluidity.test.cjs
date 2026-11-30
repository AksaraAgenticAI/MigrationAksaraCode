"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"..");
const main="android-native/app/src/main/java/my/aksara/nativeapp/";
const cortex="android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/";
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
test("Ocean is the original packaged image",()=>{
  const a=fs.readFileSync(path.join(root,"android-native/aksara_ocean.jpg"));
  const b=fs.readFileSync(path.join(root,"android-native/app/src/main/res/drawable-nodpi/aksara_ocean.jpg"));
  assert.deepEqual(a,b);
  assert.match(read(main+"feature/chat/ChatWallpaper.kt"),/if\(ocean\)/);
});
test("optical shader scoped with IME performance fallback",()=>{
  const d=read(main+"core/design/AksaraDesign.kt"),f=read(main+"core/design/AksaraFluidity.kt");
  assert.match(f,/createRuntimeShaderEffect/);
  assert.match(f,/backdrop.eval\(samplePoint\)/);
  assert.match(d,/if\(fluidity && !ime && compact\)/);
  assert.match(d,/minOf\(blur,5.dp\)/);
  assert.match(read(main+"feature/chat/AksaraScreen.kt"),/overlay !in setOf\("library","novel","literary-notice"\)/);
});
test("shared Markdown and code controls remain selectable",()=>{
  const m=read(main+"core/design/FluidityMarkdown.kt");
  for(const token of ["Dispatchers.Default","conflate()","setParsedMarkdown","horizontalScroll","clipboard.setText","SelectionContainer","FluidityTypography.mono"])assert.ok(m.includes(token));
  assert.match(read(cortex+"CortexNativeAgentPanel.kt"),/FluidityMarkdown\(value,size=13f/);
});
test("agent header minimal and logs in settings, evidence remains independent",()=>{
  const a=read(cortex+"CortexNativeAgentPanel.kt");
  assert.match(a,/Text\(providerLabel/);assert.match(a,/Adaptive Router/);
  assert.doesNotMatch(a,/Agentic Coding Agent|Autonomous Intelligence Agent/);
  assert.ok(a.indexOf("if(!showSettings)return@content")<a.indexOf('"Hide Logs"'));
  assert.ok(a.indexOf("s.toolEvidence.forEach")<a.indexOf("if(!showSettings)return@content"));
  assert.match(a,/Jump to latest/);
});
test("terminal coalesces redraw only, retains session checks",()=>{
  const t=read(cortex+"CortexPreviewScreen.kt");
  assert.match(t,/view.postOnAnimation/);
  assert.match(t,/terminal === view && view.currentSession === session/);
  assert.match(t,/imePadding\(\)/);
  assert.doesNotMatch(t,/CortexTriNode\(slot,health/);
});
