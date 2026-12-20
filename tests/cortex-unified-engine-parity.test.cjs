const test=require("node:test");
const assert=require("node:assert/strict");
const fs=require("fs");
const path=require("path");

const root=path.resolve(__dirname,"..");
const doc=fs.readFileSync(path.join(root,"docs/CORTEX_UNIFIED_ENGINE.md"),"utf8");
const foundation="android-native/app/src/cortex/assets/cortex-foundation/";
const kotlin="android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/";

test("every capability cited as existing is still implemented by a file in the tree",()=>{
  const cited=[...doc.matchAll(/`([^`]+)`/g)].map(m=>m[1]).filter(n=>/^(aksara[-_]|guest\/)/.test(n)||/\.kt$/.test(n));
  assert.ok(cited.length>=15);
  for(const name of new Set(cited)){
    const candidates=[foundation+name,kotlin+name];
    assert.ok(candidates.some(p=>fs.existsSync(path.join(root,p))),`missing evidence file ${name}`);
  }
});

test("the primary Cortex selector exposes Tasks and Terminal, not engine brands",()=>{
  const screen=fs.readFileSync(path.join(root,kotlin+"CortexPreviewScreen.kt"),"utf8");
  const selector=screen.slice(screen.indexOf("private fun CortexEngineSelector("),screen.indexOf("private fun CortexAgentSlotPreview("));
  assert.match(selector,/ViewRow\(uiLabel\("Tasks","Tugasan"\)/);
  assert.match(selector,/ViewRow\("Terminal"/);
  assert.doesNotMatch(selector,/OpenCode|Hermes|CortexSlot\.entries/);
});

test("engineering routing is structural: no regex or keyword gate",()=>{
  const policy=fs.readFileSync(path.join(root,"android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/EngineeringRoutePolicy.kt"),"utf8");
  const preferred=policy.slice(policy.indexOf("fun preferred("),policy.indexOf("fun preferred(")+240);
  assert.match(preferred,/generalPurposeTask/);
  assert.doesNotMatch(preferred,/Regex|toRegex|Pattern\.compile|contains\(/);
});
