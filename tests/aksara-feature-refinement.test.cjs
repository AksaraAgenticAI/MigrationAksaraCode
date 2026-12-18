"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const main=path.join(__dirname,"../android-native/app/src/main");
const chat=path.join(main,"java/my/aksara/nativeapp/feature/chat");
const read=(name)=>fs.readFileSync(path.join(chat,name),"utf8");
test("Beyond the Code groups the original 30 authored chapters once and does not send messages",()=>{
 const source=read("QuoteFilsafatLibrary.kt");
 const block=source.slice(source.indexOf("internal val beyondTheCodeGroups"),source.indexOf("@Composable internal fun BeyondTheCodeLibrary"));
 const names=[...block.matchAll(/"([^"]+)" to /g)].map(m=>m[1]);
 assert.deepEqual(names,["What is Aksara?","The Developer","The Coder Poet","The Philosophy","The Architecture","The Journey","The Vision"]);
 const indices=[...block.matchAll(/listOf\(([\d,]+)\)|\((\d+)\.\.(\d+)\)\.toList\(\)/g)].flatMap(m=>m[1]?m[1].split(",").map(Number):Array.from({length:Number(m[3])-Number(m[2])+1},(_,i)=>Number(m[2])+i));
 assert.deepEqual(indices.sort((a,b)=>a-b),Array.from({length:30},(_,i)=>i));
 const body=source.slice(source.indexOf("@Composable internal fun BeyondTheCodeLibrary"));
 assert.match(body,/loadIdentityJourneys/);
 assert.match(body,/FluidityMarkdown\(selected.answer/);
 assert.doesNotMatch(body,/AksaraGlobalSearchField|onJourney\(|onSelect\(/);
 const entries=JSON.parse(fs.readFileSync(path.join(main,"assets/journey.json"),"utf8")).slice(0,30);
 assert.equal(entries.length,30);
 assert.ok(entries.every(e=>e.question&&e.answer));
});
test("Music Player has only three workspaces and reserves Island space before its header",()=>{
 const source=read("AksaraMediaModules.kt");
 const music=source.slice(source.indexOf("private fun AksaraMusicPlayer"),source.indexOf("private fun rememberAksaraMediaController"));
 assert.match(music,/listOf\("Now Playing","Discover","Radio"\)/);
 assert.match(music,/AksaraGlobalSearchField\(discoveryQuery/);
 assert.doesNotMatch(music,/Add to queue|Audius|Jamendo|station availability may change/i);
 assert.match(music,/WorkspaceIslandSlot\(false\)[\s\S]*AksaraDialogHeader\("Music Player"/);
 assert.match(music,/radioPlayJob\?\.cancel\(\)/);
 assert.match(music,/localItems=pendingItems/);
});
test("Voice diagnostics separates recognition, installed translation and Whisper readiness",()=>{
 const source=read("VoiceModelsContent.kt");
 const diag=source.slice(source.indexOf("fun VoiceSpeechDiagnostics"));
 assert.match(diag,/SpeechModelReadiness.query/);
 assert.match(diag,/OfflineSpeechModels.rows/);
 assert.match(diag,/LocalVoiceTranslation.installed/);
 assert.match(diag,/System Speech Fallback/);
 assert.doesNotMatch(source,/icon="model-download"/);
});

test("Remove duplicate local admission ceilings without weakening actual transport and file integrity",()=>{
 const voice=path.join(main,"java/my/aksara/nativeapp/feature/voice");
 const studio=path.join(main,"java/my/aksara/nativeapp/feature/studio");
 const readAt=(dir,name)=>fs.readFileSync(path.join(dir,name),"utf8");
 const translation=readAt(voice,"LocalVoiceTranslation.kt");
 assert.doesNotMatch(translation,/text\.length\s*<=\s*20000/);
 assert.match(translation,/client\.translate\(text\)/);
 const notes=readAt(voice,"VoiceNoteStore.kt");
 assert.doesNotMatch(notes,/list\(\)\.size<100/);
 assert.match(notes,/metadata\.size<=128L\*1024\*1024/);
 const offline=readAt(voice,"OfflineSpeechModels.kt");
 assert.doesNotMatch(offline,/Regex\(/);
 assert.match(offline,/PinnedModelStore\.verify\(model,artifact\)/);
 const history=readAt(studio,"StudioHistoryStore.kt");
 assert.doesNotMatch(history,/Regex\(/);
 assert.match(history,/UUID\.fromString\(id\)\.toString\(\) == id/);
 const workspace=readAt(studio,"StudioWorkspace.kt");
 assert.doesNotMatch(workspace,/if\(it\.length<=1200\)/);
 assert.match(workspace,/StudioInput\(prompt,\{prompt=it\}/);
 assert.match(readAt(studio,"StudioContracts.kt"),/MAX_PROMPT = 1200/);
});

test("English display chapter titles preserve original identity entries",()=>{
 const source=read("QuoteFilsafatLibrary.kt");
 const titles=source.slice(source.indexOf("internal val beyondTheCodeChapterTitles"),source.indexOf("@Composable internal fun BeyondTheCodeLibrary"));
 const names=[...titles.matchAll(/"([^"]+)"/g)].map(m=>m[1]);
 assert.equal(names.length,30);
 assert.equal(new Set(names).size,30);
 assert.match(source,/AksaraDialogHeader\(chapterTitle\?:category/);
 assert.match(source,/FluidityMarkdown\(selected.answer/);
});
test("Android speech retains first attempt and local fallback is readiness checked",()=>{
 const voice=path.join(main,"java/my/aksara/nativeapp/feature/voice");
 const s=fs.readFileSync(path.join(voice,"AksaraSpeechInput.kt"),"utf8");
 const m=fs.readFileSync(path.join(voice,"OfflineSpeechModels.kt"),"utf8");
 assert.doesNotMatch(s,/selectionRequested\(app\)\)return startOffline/);
 assert.match(s,/OfflineSpeechModels.fallbackReady\(app\)/);
 assert.match(s,/release\(clearTranscript=!afterDictationEndpoint\)\s+if\(ready&&startOffline/);
 assert.match(s,/fallbackModel=true/);
 assert.match(s,/automatic&&SpeechFallbackConsent.allowed\(context\)/);
 assert.match(m,/it.available&&it.installed/);
 assert.match(s,/localRetry=purpose to language.substringBefore/);
 const ui=read("VoiceModelsContent.kt");
 assert.match(ui,/if\(label!="Not installed"\)AksaraText/);
});
test("Camera controls use stable material and share one upright analysis conversion",()=>{
 const glass=read("CameraLiveGlass.kt"),meter=read("CameraLiveMeter.kt"),depth=read("CameraDenseDepthVideo.kt"),dialog=read("CameraVisionDialog.kt");
 assert.match(glass,/withContext\(Dispatchers.Default\)/);
 assert.doesNotMatch(glass,/lightBand/);
 assert.equal((meter.match(/image\.toBitmap\(\)/g)||[]).length,1);
 assert.match(meter,/converted\?\.recycle\(\); image.close\(\)/);
 assert.match(depth,/allocateDirect\(3\*INPUT\*INPUT\*Float.SIZE_BYTES\)/);
 assert.match(dialog,/listOf\("Effects","Focus","Controls"\)/);
 assert.match(dialog,/CameraVisionSwitch\(checked=/);
});

test("Simple camera output effects retain original resolution with a row-local kernel",()=>{
 const pipeline=read("CameraImagePipeline.kt");
 assert.match(pipeline,/val bitmap = decodeFullResolution\(context, uri\)/);
 assert.match(pipeline,/CameraImageMath.transformRow\(/);
 assert.match(pipeline,/mem.availMem-mem.threshold/);
 assert.match(pipeline,/CameraWorkingSet.requireBytes/);
 assert.doesNotMatch(pipeline,/decode\(context, uri, MAX_EDGE, MAX_PIXELS\)/);
});

test("Camera output paths avoid fixed megapixel and duration quotas without removing safety checks",()=>{
 for(const name of ["CameraNeuralUpscale.kt","CameraEsrgan.kt","CameraAccelerators.kt","CameraPhotoStudio.kt","CameraLiveFilter.kt","CameraSubjectEffects.kt","CameraAdvancedVision.kt","CameraBurstFusion.kt","CameraExposureFusion.kt"]) {
   assert.match(read(name),/CameraImagePipeline\.decodeFullResolution\(/,name);
 }
 const raw=read("CameraRawDeveloper.kt");
 const native=fs.readFileSync(path.join(main,"jni/camera/CameraRawBridge.cpp"),"utf8");
 assert.match(raw,/CameraWorkingSet.available\(context\)/);
 assert.match(native,/params.half_size = 0;/);
 assert.match(native,/rawPixels\*64 \+ reserve > uint64_t\(workingBytes\)/);
 const depth=read("CameraDenseDepthVideo.kt"),video=read("CameraCinematicVideo.kt");
 assert.doesNotMatch(depth,/duration in 1000L\.\.12_000L/);
 assert.doesNotMatch(video,/Presentation\.createForHeight\(720\)|duration in 1_000L\.\.30_000L/);
 assert.match(video,/exported.width==source.width&&exported.height==source.height/);
 assert.match(read("CameraVisionDialog.kt"),/setFileSizeLimit\(recordingBudget\)/);
 assert.match(read("CameraAccelerators.kt"),/result.setPixels\(out,tw\+1,tw,x0,y0,cw,ch\)/);
});

 test("Voice and Audio shares a compact diagnostics action without auto-starting Malay on tab entry",()=>{
 const voice=read("VoiceModelsContent.kt");
 const settings=read("AksaraSettings.kt");
 const voiceSettings=settings.slice(settings.indexOf('"Voice & Audio" -> {'),settings.indexOf('"Tentang Aksara" -> {',settings.indexOf('"Voice & Audio" -> {')));
 assert.match(voiceSettings,/VoiceModelsContent\(state.busy\)/);
 assert.match(voiceSettings,/AksaraCompactAction\(uiLabel\("Diagnostics","Diagnostik"\),uiLabel\("Check","Semak"\)\)\{expanded="Voice Diagnostics"\}/);
 const segments=read("AksaraModeSegments.kt");
 const selector=segments.slice(segments.indexOf("internal fun AksaraCompactSelector"),segments.indexOf("internal fun AksaraCompactControl"));
 const control=segments.slice(segments.indexOf("internal fun AksaraCompactControl"),segments.indexOf("internal fun AksaraCompactAction"));
 const action=segments.slice(segments.indexOf("internal fun AksaraCompactAction"));
 assert.match(selector,/AksaraCompactControl\(selected,enabled\)/);
 assert.match(control,/Modifier\.width\(156\.dp\)\.height\(AksaraGlassTokens\.controlHeight\)/);
 assert.match(control,/aksaraBouncyClick\(enabled=enabled,onClick=onClick\)/);
 assert.match(action,/AksaraText\(label,Modifier\.weight\(1f\)/);
 assert.match(action,/AksaraCompactControl\(action,onClick=onClick\)/);
 assert.doesNotMatch(voice.slice(0,voice.indexOf("AksaraGlobalSelector")),/owner\.start|attemptedDefault/);
 assert.match(voice,/code=="en"\|\|\(code=="ms"&&malayPackaged\)/);
 assert.match(voice,/statusKnown&&!working&&!builtIn/);
 assert.match(voice,/LocalVoiceTranslation\.download\(code\)/);
});

test("Bundled Malay translation uses two verified model directions without ML Kit provisioning",()=>{
 const voiceDir=path.join(main,"java/my/aksara/nativeapp/feature/voice");
 const bundle=fs.readFileSync(path.join(voiceDir,"BundledMalayTranslation.kt"),"utf8");
 const translation=fs.readFileSync(path.join(voiceDir,"LocalVoiceTranslation.kt"),"utf8");
 const ui=read("LocalConversationTranslation.kt");
 assert.match(bundle,/TranslateKit\.loadModel\(ModelSpec/);
 assert.match(bundle,/model\.translate\(text, false\)/);
 assert.match(bundle,/finally \{ model\.close\(\) \}/);
 assert.match(bundle,/digest\(file\) == entry\.sha/);
 assert.doesNotMatch(bundle,/https?:|RemoteModelManager|downloadModelIfNeeded/);
 assert.match(translation,/setOf\(source,target\)-setOf\("en","ms"\)/);
 assert.match(translation,/BundledMalayTranslation\.translate\(context,text,"ms","en"\)/);
 assert.match(translation,/BundledMalayTranslation\.translate\(context,english,"en","ms"\)/);
 assert.match(ui,/if\(required\.isEmpty\(\)\)emptySet\(\) else required-LocalVoiceTranslation\.installed\(\)/);
 assert.match(ui,/LocalVoiceTranslation\.prepareMalay\(context\)/);
});

test("Speech enable/disable retains the installed model and gates real fallback execution",()=>{
 const s=fs.readFileSync(path.join(main,"java/my/aksara/nativeapp/feature/voice/OfflineSpeechModels.kt"),"utf8");
 const ui=read("VoiceModelsContent.kt").split('    }else{\n        LocalVoiceTranslation.languages.forEach')[0];
 assert.ok(s.includes('it.available&&it.installed&&it.selected'));
 assert.ok(s.includes('Fallback engine disabled'));
 assert.ok(ui.includes('Primary Engine')&&ui.includes('Fallback Engine'));
 assert.ok(ui.includes('listOf(enable,disable)'));
 assert.ok(!ui.includes('OfflineSpeechModels.remove('));
});
