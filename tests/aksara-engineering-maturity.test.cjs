const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const root = path.resolve(__dirname, "..");
const read = p => fs.readFileSync(path.join(root,p),"utf8");
const main = "android-native/app/src/main/java/my/aksara/nativeapp/";
const cortex = "android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt";
test("Deep Ocean uses valid Android resource name and exact uploaded bytes", () => {
  const asset = "android-native/app/src/main/res/drawable-nodpi/";
  assert.equal(fs.existsSync(path.join(root,asset,"105111.jpg")),false);
  const crypto = require("node:crypto");
  const bytes = fs.readFileSync(path.join(root,asset,"aksara_ocean.jpg"));
  const blob = crypto.createHash("sha1").update("blob "+bytes.length+"\0").update(bytes).digest("hex");
  assert.equal(blob,"92fc9a40e81fca1180e3ef1b9a74b6f3221a3438");
  assert.deepEqual(bytes,fs.readFileSync(path.join(root,"android-native/aksara_ocean.jpg")));
  assert.match(read(main+"feature/chat/ChatWallpaper.kt"),/R\.drawable\.aksara_ocean/);
});
test("Cortex removes only onboarding heading, retains consent and content; quick labels use white Inter", () => {
  const s = read(cortex);
  assert.doesNotMatch(s,/Text\("Cortex Initialization"/);
  for (const text of ["Tanpa PRoot","Tanpa Root Access","Persistent Storage","Taip setuju untuk mula.","Awaiting Consent"]) assert.ok(s.includes(text));
  assert.match(s,/label in setOf\("GitHub","Packages","Doctor","Storage"\)\) pale/);
  assert.match(s,/fontFamily=FluidityTypography.body,fontWeight=FontWeight.Medium/);
});
test("Motion timing retains shared tokens and protected literary scope", () => {
  const s = read(main+"core/design/AksaraMotion.kt");
  for(const text of ["pressMs=90","entranceMs=220","exitMs=180","LocalAksaraMotionLocked","aksaraAnimationsEnabled()"]) assert.ok(s.includes(text));
});

test("Typography uses bundled Manrope for dialog headings and JetBrains Mono for agent output",()=>{
  const font=fs.readFileSync(path.join(root,"android-native/app/src/main/res/font/manrope_variable.ttf"));
  assert.ok(font.length>100000);
  assert.match(read(main+"core/design/AksaraFluidity.kt"),/R\.font\.manrope_variable/);
  assert.match(read(main+"feature/chat/OfficialPluginsDialog.kt"),/weight=600,family=FluidityTypography.dialog/);
  assert.match(read(main+"core/design/FluidityMarkdown.kt"),/if\(terminalOutput\)my\.aksara\.nativeapp\.R\.font\.jetbrains_mono_regular/);
});
test("Nous mark uses original upstream artwork",()=>{
  const b=fs.readFileSync(path.join(root,"android-native/app/src/main/res/drawable-nodpi/nous_research_mark.png"));
  assert.equal(require("node:crypto").createHash("sha1").update("blob "+b.length+"\0").update(b).digest("hex"),"f915fdcfd2a290f7096871643f3638dbd8a8912c");
  assert.match(read(main+"feature/chat/OfficialOrganizationMark.kt"),/R\.drawable\.nous_research_mark/);
});
test("Resource-aware inference admission and release preserve cancellation",()=>{
  const s=read(main+"core/network/NativeInferenceScheduler.kt");
  assert.match(s,/coerceIn\(1,2\)/);
  assert.match(s,/finally/);
  assert.match(s,/ensureActive\(\)/);
  assert.match(read(main+"feature/chat/ChatViewModel.kt"),/NativeInferenceScheduler.configure \{ NativeResourceGovernor.parallelism\(app\) \}/);
});
