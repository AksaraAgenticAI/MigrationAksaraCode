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
  const masks=Object.entries(manifest.inkMasks);
  assert.equal(stored.size,assets.length+masks.length);
  assert.equal(masks.length,44);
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
  for(const [id,a] of masks){
    assert.ok(manifest.assets[id],id);
    assert.equal(a.sourceSha256,manifest.assets[id].sha256,id);
    assert.ok(!resources.has(a.resource),id);resources.add(a.resource);
    const payload=stored.get("drawable-nodpi/"+a.resource+".webp");
    assert.ok(payload,id);
    assert.equal(sha(payload),a.sha256,id);
    assert.ok(!digests.has(a.sha256),id);digests.add(a.sha256);
    assert.ok(registry.includes('"'+id+'" to R.drawable.'+a.resource),id);
  }
});
test("legacy semantic icon identities resolve to separate authored resources",()=>{
  const aliases=registry.slice(registry.indexOf("val iconAssets = mapOf("),registry.indexOf("private val inkMasks"));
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
test("ordinary UI restores local vectors while protected artwork remains bundled",()=>{
  const gradle=read("android-native/app/build.gradle.kts");
  const design=read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt");
  const vector=read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraVectorIcons.kt");
  assert.match(gradle,/from\(zipTree\(humanisticArtworkArchive\)\)/);
  assert.match(gradle,/dependsOn\(bundleHumanisticArtwork\)/);
  assert.doesNotMatch(gradle,/bundleProviderFavicons/);
  assert.match(design,/AksaraVectorIcons\.assetId\(name,directAsset\)/);
  assert.match(design,/PathParser\(\)\.parsePathString/);
  assert.match(design,/Stroke\(1\.5f,cap=StrokeCap\.Round,join=StrokeJoin\.Round\)/);
  assert.match(design,/minOf\(size\.width,size\.height\)\/24f/);
  assert.match(design,/AksaraVectorIcons\.preserveIdentity/);
  assert.match(design,/painterResource\(drawable\)/);
  assert.doesNotMatch(design,/rememberHumanisticDetailMask/);
  const geometry=[...vector.matchAll(/"([^"]+)" to listOf\(([^\n]+)\)/g)];
  const ids=new Set(geometry.map(m=>m[1]));
  assert.equal(ids.size,geometry.length);
  assert.equal(new Set(geometry.map(m=>m[2])).size,geometry.length);
  for(const [,id,body] of geometry) assert.match(body,/"M/i,id);
  for(const m of vector.matchAll(/"([^"]+)" to R\.drawable\.[a-z0-9_]+/g)) ids.add(m[1]);
  const protectedIds=new Set([...registry.slice(registry.indexOf("private val protectedIdentityIds"),registry.indexOf("fun asset(id")).matchAll(/"([^"]+)"/g)].map(m=>m[1]));
  for(const id of Object.keys(manifest.assets)) assert.ok(protectedIds.has(id)||ids.has(id),"missing vector: "+id);
  for(const id of ["chatgpt","github","ubuntu","opencode","hermes-agent","btc","eth","sol","paste","voice-notes","fusion-core"]) assert.ok(ids.has(id),id);
  assert.match(vector,/paths\[id\] \?: paths\.getValue\("help"\)/);
  assert.match(design,/Unregistered vector icon/);
  assert.match(registry,/fun tintedAsset\(id: String\): Int\? = inkMasks\[id\] \?: asset\(id\)/);
  for(const id of ["play","pause","stop","end-call","mute","copy","timer","grid"]){
    assert.ok(manifest.inkMasks[id],id);
    assert.notEqual(manifest.inkMasks[id].sha256,manifest.assets[id].sha256,id);
  }
  assert.notEqual(manifest.inkMasks.play.sha256,manifest.inkMasks.pause.sha256);
  assert.notEqual(manifest.inkMasks.play.sha256,manifest.inkMasks["end-call"].sha256);
});

test("every literal product icon and direct generated drawable resolves across the native source sets",()=>{
  const aliases=registry.slice(registry.indexOf("val iconAssets = mapOf("),registry.indexOf("private val inkMasks"));
  const aliasMap=new Map([...aliases.matchAll(/"([^"]+)" to "([^"]+)"/g)].map(x=>[x[1],x[2]]));
  const vector=read("android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraVectorIcons.kt");
  const vectorIds=new Set([...vector.matchAll(/"([^"]+)" to listOf\(([^\n]+)\)/g)].filter(m=>/"M/i.test(m[2])).map(m=>m[1]));
  for(const m of vector.matchAll(/"([^"]+)" to R\.drawable\.[a-z0-9_]+/g)) vectorIds.add(m[1]);
  const protectedIds=new Set([...registry.slice(registry.indexOf("private val protectedIdentityIds"),registry.indexOf("fun asset(id")).matchAll(/"([^"]+)"/g)].map(m=>m[1]));
  const artworkIds=new Set(Object.keys(manifest.assets));
  const knownIcon=id=>{
    const resolved=aliasMap.get(id)??id;
    return vectorIds.has(resolved)||(protectedIds.has(resolved)&&artworkIds.has(resolved));
  };
  for(const id of ["sara-support-phone","sara-tell-life","sara-tell-goals"]){
    assert.ok(knownIcon(id),id);
    assert.ok(!artworkIds.has(id),"vector-only icon must not require legacy artwork: "+id);
  }
  assert.ok(!knownIcon("unregistered-icon-regression-fixture"));
  const resources=new Set([...Object.values(manifest.assets),...Object.values(manifest.inkMasks)].map(x=>x.resource));
  function walk(dir){
    return fs.readdirSync(dir,{withFileTypes:true}).flatMap(entry=>{
      const p=path.join(dir,entry.name);
      return entry.isDirectory()?walk(p):[p];
    });
  }
  for(const scope of ["main","cortex","noCortex"]){
    const dir=path.join(root,"android-native/app/src",scope);
    for(const file of walk(dir).filter(x=>/\.(kt|java|xml)$/.test(x))){
      const s=fs.readFileSync(file,"utf8");
      for(const m of s.matchAll(/\bAksaraIcon\(\s*"([a-zA-Z0-9_-]+)"/g)) assert.ok(knownIcon(m[1]),file+": "+m[1]);
      for(const m of s.matchAll(/\bHumanisticAsset\(\s*"([a-zA-Z0-9_-]+)"/g)) assert.ok(artworkIds.has(m[1]),file+": "+m[1]);
      for(const m of s.matchAll(/(?:R\.drawable\.|@drawable\/)(humanistic_[a-z0-9_]+)/g)) assert.ok(resources.has(m[1]),file+": "+m[1]);
    }
  }
});
test("remaining embedded tool, template, terminal and notification artwork uses the local pack",()=>{
  const p="android-native/app/src/main/java/my/aksara/nativeapp/";
  const studio=read(p+"feature/studio/StudioTemplateGallery.kt");
  const ids=[...studio.matchAll(/ImageTemplate\("[^"]+","[^"]+","([^"]+)"/g)].map(x=>x[1]);
  assert.equal(ids.length,16);
  assert.equal(new Set(ids).size,16);
  assert.ok(ids.every(id=>manifest.assets[id]));
  assert.match(studio,/HumanisticAsset\(template\.artwork/);
  assert.doesNotMatch(studio,/AksaraText\(template\.symbol/);
  const overlay=read(p+"feature/chat/AksaraOverlay.kt");
  assert.match(overlay,/uiLabel\("Stop","Henti"\)[^\n]*icon="stop"/);
  const legacy=read(p+"core/linux/AksaraLinuxScreen.kt");
  assert.match(legacy,/R\.drawable\.humanistic_linux/);
  assert.match(legacy,/AksaraIcon\("attachment-plus"/);
  assert.doesNotMatch(legacy,/AksaraText\("\+"/);
  const html=read("android-native/app/src/main/assets/aksara-code-engine.html");
  const web=read(p+"feature/tools/CodeEngineWebRuntime.kt");
  for(const token of ["LOGO","BACK","PLAY","STOP"]){
    assert.ok(html.includes("{{AKSARA_ICON_"+token+"}}"));
    assert.ok(web.includes("{{AKSARA_ICON_"+token+"}}"));
  }
  assert.match(web,/openRawResource\(drawable\)/);
  assert.match(web,/data:image\/webp;base64,/);
  assert.match(web,/AksaraVectorIcons\.svgMarkup\("back"/);
  assert.match(web,/AksaraVectorIcons\.svgMarkup\("play"\)/);
  assert.match(web,/AksaraVectorIcons\.svgMarkup\("stop"\)/);
  assert.doesNotMatch(html,/▶ Run Code|■ Henti|← Bilik Antara/);
  assert.match(read(p+"feature/chat/UnifiedNotificationEngine.kt"),/R\.drawable\.sara_notification_status/);
});

// Owner-authorized physical QA regression: white swatch is default; artwork is explicit.
test("ordinary vector icons follow the selected swatch and protected identity marks retain authored color",()=>{
  const p="android-native/app/src/main/java/my/aksara/nativeapp/";
  const design=read(p+"core/design/AksaraDesign.kt");
  const vector=read(p+"core/design/AksaraVectorIcons.kt");
  const renderer=design.slice(design.indexOf("@Composable fun AksaraIcon("),design.indexOf("/** Light/Dark retain"));
  assert.match(design,/\): Boolean = authoredColor/);
  assert.match(renderer,/AksaraVectorIcons\.preserveIdentity\(name,directAsset,navigationInk\)/);
  assert.match(renderer,/customize && \(color==AksaraColors\.foregroundInk \|\| color==AksaraUnifiedGlass\.highlightInk\)->uiIconAccent\(\)/);
  assert.match(renderer,/customize && neutralIcon->uiCustomIcon\(color\)/);
  assert.match(renderer,/drawPath\(it,ink,style=Stroke/);
  assert.match(renderer,/ColorFilter\.tint\(ink\)/);
  assert.match(vector,/HumanisticArtwork\.usesAuthoredColor\(name,directAsset\)/);
  assert.match(vector,/!navigationInk \|\| !hasGlyph/);
  assert.doesNotMatch(renderer,/tintedIcon|tintedAsset|rememberHumanisticDetailMask/);
  const customize=read(p+"feature/chat/AksaraCustomize.kt");
  assert.match(customize,/ColorEditor\(uiLabel\("Icon Color","Warna Ikon"\)/);
  assert.match(customize,/ColorEditor\(uiLabel\("Font Color","Warna Fon"\)/);
  assert.match(customize,/Theme default/);
});

test("physical QA modal and wallpaper list preserve touch and avoid full-size bitmap decoding",()=>{
  const modal=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraGlassModal.kt");
  assert.ok(modal.includes("indication=null,onClick=requestClose"));
  const customize=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraCustomize.kt");
  assert.ok(customize.includes("WallpaperThumbnail(id,controller)"));
  assert.ok(customize.includes("WallpaperThumbnail(\"custom\",controller)"));
  assert.ok(customize.includes("withContext(Dispatchers.IO)"));
  assert.ok(customize.includes("inSampleSize=sample"));
  assert.ok(customize.includes('AksaraSettingsRow("Liquid Glass","layers"'));
  assert.ok(customize.includes('AksaraSettingsRow("Bahasa Melayu","globe"'));
});


test("physical QA routes Cortex paste, monitor, SSH and voice model actions through distinct local artwork",()=>{
  const p="android-native/app/src/main/java/my/aksara/nativeapp/";
  const c="android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/";
  const screen=read(c+"CortexPreviewScreen.kt");
  assert.equal((screen.match(/AksaraIcon\("cortex-paste",Modifier\.size\(21\.dp\)/g)||[]).length,2);
  assert.ok(screen.includes('AksaraIcon("system-monitor",Modifier.fillMaxSize(.46f)'));
  assert.ok(read(c+"CortexSshManager.kt").includes('AksaraSettingsRow("SSH","ssh"'));
  assert.ok(read(c+"CortexProfiles.kt").includes('AksaraSettingsRow("Free Tier","free-fallback"'));
  assert.ok(read(p+"feature/chat/VoiceModelsContent.kt").includes('uiLabel("Download"'));
  assert.ok(read(p+"feature/chat/AksaraScreen.kt").includes('if(message.incomplete)"retry" else "refresh"'));
  assert.ok(read(p+"feature/chat/ReactiveControls.kt").includes('if(enabled)uiIconAccent() else AksaraSemanticColour.disabled'));
  for(const id of ["ssh","system-monitor","free-fallback","model-download","retry","refresh","paste"])assert.ok(manifest.assets[id],id);
});


test("authored resources remain intact and white is the default swatch after migration",()=>{
  const slice=registry.slice(registry.indexOf("private val inkArtworkIds"),registry.indexOf("fun isInkArtwork"));
  const actual=[...slice.matchAll(/"([^"]+)"/g)].map(x=>x[1]).sort();
  const expected=Object.entries(manifest.assets).filter(([,v])=>v.category==="ink").map(([id])=>id).sort();
  assert.deepEqual(actual,expected);
  for(const id of ["back","forward","search","account","paste","plugin"])assert.ok(actual.includes(id),id);
  const p="android-native/app/src/main/java/my/aksara/nativeapp/";
  const appearance=read(p+"core/design/AksaraAppearance.kt");
  const customize=read(p+"feature/chat/AksaraCustomize.kt");
  assert.ok(appearance.includes('putBoolean("custom_icon_ink",value.customIconInk)'));
  assert.ok(appearance.includes("val customIconInk:Boolean=true"));
  assert.ok(appearance.includes('if(!whiteDefaultMigrated && !customInk) "F4F7FB" to true'));
  assert.ok(appearance.includes('putBoolean("icon_default_white_v1",true)'));
  assert.ok(appearance.includes('fun defaultIconArtwork(){apply(state.copy(iconHex="F4F7FB",customIconInk=false))}'));
  assert.ok(customize.includes("customIconInk=true"));
  assert.ok(customize.includes("onDefault=controller::defaultIconArtwork"));
});


test("timeline zoom has distinct local artwork instead of text symbols",()=>{
  const media=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraMediaModules.kt");
  assert.ok(media.includes('icon="zoom-in"'));
  assert.ok(media.includes('icon="zoom-out"'));
  assert.ok(!media.includes('MediaAction("−"'));
  assert.ok(!media.includes('MediaAction("+"'));
  assert.notEqual(manifest.assets["zoom-in"].sha256,manifest.assets["zoom-out"].sha256);
});


test("post-install Cortex profiles and camera actions use existing artwork owners",()=>{
  const p="android-native/app/src/main/java/my/aksara/nativeapp/";
  const c=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexProfiles.kt");
  assert.ok(c.includes("ProviderBrandIcon(profile.provider"));
  assert.ok(c.includes("ProviderBrandIcon(choice"));
  assert.ok(!c.includes('AksaraSettingsRow(choice,"brain"'));
  const camera=read(p+"feature/chat/CameraVisionDialog.kt");
  assert.ok(camera.includes("LocalAksaraColorCustomization provides false"));
  assert.ok(camera.includes('CameraControl("camera-switch"'));
  assert.ok(!camera.includes("Icon(painterResource(icon)"));
  const tutorial=read(p+"feature/today/TutorialIcons.kt");
  assert.ok(tutorial.includes('AksaraIcon(artwork,modifier,color,directAsset=true)'));
  assert.ok(read(p+"feature/chat/AttachmentsPopover.kt").includes('AksaraIcon(artwork,modifier,AksaraUnifiedGlass.primary,directAsset=true,navigationInk=true)'));
  const adaptive=read(p+"feature/chat/AdaptiveMenuContent.kt");
  for(const id of ["chatgpt","on-device-llm","free-fallback","dreaming-memory","cortex"]) assert.ok(adaptive.includes(`AksaraIcon("${id}",Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)`),id);
});


test("physical QA distinct account, import and message inspection actions",()=>{
 const p="android-native/app/src/main/java/my/aksara/nativeapp/";
 const c="android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/";
 assert.ok(read(p+"feature/chat/AksaraLocalAccount.kt").includes('uiLabel("Change Profile Picture","Ubah Gambar Profil"),"person-outline"'));
 assert.ok(read(p+"feature/chat/AksaraCustomize.kt").includes('icon="upload",enabled=!importing'));
 assert.ok(read(p+"feature/chat/AksaraScreen.kt").includes('MessageContextAction("Details","inspector",onDetails)'));
 assert.ok(read(c+"CortexPreviewScreen.kt").includes('MessageContextAction("Details","inspector")'));
 for(const id of ["person-outline","upload","inspector","image","info"])assert.ok(manifest.assets[id],id);
 assert.equal(new Set(["person-outline","upload","inspector","image","info"].map(id=>manifest.assets[id].sha256)).size,5);
});


test("Connector owns separate Skill and MCP catalog routes and Attachment retains distinct connector and search icons",()=>{
 const p="android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/";
 const sheet=read(p+"AttachmentsPopover.kt");
 const connectors=read(p+"AksaraConnectorsDialog.kt");
 const screen=read(p+"AksaraScreen.kt");
 assert.doesNotMatch(sheet,/PluginHub|PluginsPopover|pluginMenuItems/);
 assert.ok(!sheet.includes('AttachmentMenuItem("Record Video"'));
 assert.ok(sheet.includes('AttachmentMenuItem("Web Search","WebSearch","search-module")'));
 assert.ok(sheet.includes('AttachmentMenuItem("Connector","Connectors","attachment-connector")'));
 assert.ok(connectors.includes('icon="skills"'));
 assert.ok(connectors.includes('icon="mcp-plugins"'));
 assert.ok(screen.includes('onSkill={open("plugins")},onMcp={open("mcp-plugins")}'));
 assert.ok(screen.includes('"plugins","mcp-plugins"->"connectors"'));
 assert.ok(read(p+"CameraVisionDialog.kt").includes("CameraUltimateMode.VIDEO"));
 assert.ok(screen.includes('onWebSearch={open("web-search-info")}'));
 assert.ok(sheet.includes('WebSearchInfoDialog'));
 assert.ok(sheet.includes('Always available'));
 assert.doesNotMatch(sheet,/onWebSearchChange|AksaraGlobalSelector/);
 assert.ok(read(p+"ChatWebSearchPreference.kt").includes("fun enabled():Boolean = true"));
});


test("camera control resolves composable accessibility label before non-composable semantics",()=>{
  const camera=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/CameraVisionDialog.kt");
  assert.ok(camera.includes("val localizedLabel = cameraDisplayLabel(label)"));
  assert.ok(camera.includes("semantics{contentDescription=localizedLabel}"));
  assert.ok(!camera.includes("semantics{contentDescription=cameraDisplayLabel(label)}"));
});

// Check the bundled color and transparency payloads, not just renderer source.
test("all 92 default ink artwork files contain the approved non-monochrome color planes",()=>{
  const stored=storedEntries(archive);
  const ink=Object.entries(manifest.assets).filter(([,a])=>a.category==="ink");
  assert.equal(ink.length,92);
  const palettes={"clay":"c473774645ef7bf0f3c6ce7fff9101547326d22c5ae89fc8a682753e35ac6a6c","rose":"dee449e10d719572f8ce81a3122c626d3f0df13ceaaa106ae3f3087074de6f9f","sage":"db726027b8dc565a6982ac6fdef55d15ad616271a7e0c756e1ee7ead8fe4b96a","mauve":"7e5627429c597805fbeceacfd3933ebd322f186cd3929019ae4c830d64024452","brick":"81ee3a6d290c84c18840030b48e8b557d74acccd0fc4dfd25653d65f779425b5","leaf":"a3234f855aac96305f22a9f90f0c2e5e5145e941a5d51b1abeeaaf19f36b1606"};
  for(const [id,a] of ink){
    const data=stored.get("drawable-nodpi/"+a.resource+".webp");
    const chunks=new Map();
    for(let i=12;i+8<=data.length;){
      const name=data.toString("ascii",i,i+4),size=data.readUInt32LE(i+4);
      assert.ok(i+8+size<=data.length,id);
      chunks.set(name,data.subarray(i+8,i+8+size));i+=8+size+(size%2);
    }
    assert.ok(chunks.has("ALPH") && chunks.has("VP8 ") && chunks.has("VP8X"),id);
    assert.equal(chunks.get("VP8X")[4],95,id);assert.equal(chunks.get("VP8X")[7],95,id);
    assert.ok(Object.hasOwn(palettes,a.authoredPalette),id);
    assert.equal(sha(chunks.get("VP8 ")),palettes[a.authoredPalette],id);
    assert.equal(sha(chunks.get("VP8 ")),a.colorPlaneSha256,id);
    assert.equal(sha(chunks.get("ALPH")),a.alphaSha256,id);
  }
});


test("studio template art preserves authored colors and packaged icon pixels are checked on Android",()=>{
  const studio=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/studio/StudioTemplateGallery.kt");
  assert.ok(studio.includes("HumanisticAsset(template.artwork,Modifier.size(48.dp))"));
  assert.doesNotMatch(studio,/HumanisticAsset\(template\.artwork,[^\n]*Color\.White/);
  const android=read("android-native/app/src/androidTest/java/my/aksara/nativeapp/AttributionAndLiteUiTest.kt");
  assert.ok(android.includes("packagedHumanisticInkArtworkDecodesInColorWithTransparentBounds"));
  assert.ok(android.includes("BitmapFactory.decodeResource"));
  assert.ok(android.includes("Color.alpha(it)==0"));
});

test("owner-scoped list icons use distinct tintable vectors without losing connector detail",()=>{
  const p="android-native/app/src/main/java/my/aksara/nativeapp/";
  const vector=read(p+"core/design/AksaraVectorIcons.kt");
  const paths=new Map([...vector.matchAll(/"([^"]+)" to listOf\(([^\n]+)\)/g)].map(m=>[m[1],m[2]]));
  const ids=["claude","deepseek","mistral","qwen","org-nous-research","org-google","org-microsoft","org-hugging-face-org","org-vercel","org-cloudflare","mcp-exa","mcp-context7","mcp-deepwiki","mcp-aws","mcp-microsoft-learn","mcp-openai-docs","mcp-hugging-face","mcp-cloudflare-docs"];
  for(const id of ids) assert.ok(paths.has(id),id);
  assert.equal(new Set(ids.map(id=>paths.get(id))).size,ids.length);
  const brand=read(p+"feature/chat/ProviderBrandIcon.kt");
  assert.match(brand,/artwork != null && navigationInk/);
  assert.match(brand,/directAsset = true, navigationInk = true/);
  assert.match(read(p+"feature/chat/PersonalProviderContent.kt"),/navigationInk=tab=="BYOK"/);
  assert.match(read(p+"feature/chat/OfficialOrganizationMark.kt"),/AksaraIcon\(it,modifier,directAsset=true,navigationInk=true\)/);
  assert.match(read(p+"feature/chat/McpAdaptiveContent.kt"),/AksaraIcon\(artwork, modifier, directAsset = true, navigationInk = true\)/);
  assert.match(read(p+"feature/chat/AdaptiveMenuContent.kt"),/AksaraIcon\("askesis",Modifier\.size\(ProviderListIconSize\),directAsset=true,navigationInk=true\)/);
  for(const id of ["calendar","docs","sheets","slides","chat","tasks","notion"]){
    const xml=read("android-native/app/src/main/res/drawable/connector_"+id+".xml");
    assert.match(xml,/android:viewportWidth="24"/);
    assert.match(xml,/android:fillColor="#00000000"/);
    assert.match(xml,/android:strokeWidth="1.5"/);
    assert.doesNotMatch(xml,/<gradient/);
  }
});

test("Askesis uses the original Qwen VectorDrawable through normal icon ink",()=>{
 const main="android-native/app/src/main/";
 const p=main+"java/my/aksara/nativeapp/";
 const adaptive=read(p+"feature/chat/AdaptiveMenuContent.kt");
 const registry=read(p+"core/design/AksaraVectorIcons.kt");
 const drawable=read(main+"res/drawable/adaptive_qwen.xml");
 assert.ok(adaptive.includes('AksaraIcon("askesis",Modifier.size(ProviderListIconSize),directAsset=true,navigationInk=true)'));
 assert.ok(adaptive.includes('ON_DEVICE_MODEL_NAME="Askesis"'));
 assert.ok(registry.includes('"askesis" to R.drawable.adaptive_qwen'));
 assert.ok(drawable.includes('<vector ')&&drawable.includes('android:viewportWidth="24"')&&drawable.includes('android:pathData='));
 assert.ok(read(p+"core/design/AksaraDesign.kt").includes('colorFilter=ColorFilter.tint(ink)'));
});
