"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const main=path.join(__dirname,"../android-native/app/src/main");
const chat=path.join(main,"java/my/aksara/nativeapp/feature/chat");
const read=(name)=>fs.readFileSync(path.join(chat,name),"utf8");
test("Voice diagnostics separates recognition, installed translation and Sherpa readiness",()=>{
 const source=read("VoiceModelsContent.kt");
 const diag=source.slice(source.indexOf("fun VoiceSpeechDiagnostics"));
 assert.match(diag,/SpeechModelReadiness.query/);
 assert.match(diag,/BundledSpeech.isAvailable/);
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
 assert.match(readAt(voice,"BergamotRuntime.kt"),/loaded\.translate\(text,false\)/);
 const notes=readAt(voice,"VoiceNoteStore.kt");
 assert.doesNotMatch(notes,/list\(\)\.size<100/);
 assert.match(notes,/metadata\.size<=128L\*1024\*1024/);
 const offline=readAt(voice,"BundledSpeech.kt");
 assert.doesNotMatch(offline,/Regex\(/);
 assert.match(offline,/app\.assets\.open\("\$ASSET\/\$name"\)/);
 const history=readAt(studio,"StudioHistoryStore.kt");
 assert.doesNotMatch(history,/Regex\(/);
 assert.match(history,/UUID\.fromString\(id\)\.toString\(\) == id/);
 const workspace=readAt(studio,"StudioWorkspace.kt");
 assert.doesNotMatch(workspace,/if\(it\.length<=1200\)/);
 assert.match(workspace,/StudioInput\(prompt,\{prompt=it\}/);
 assert.match(readAt(studio,"StudioContracts.kt"),/MAX_PROMPT = 1200/);
});

test("ILMU is the default, offline engines stay built-in, and system recovery still requires consent",()=>{
 const input=fs.readFileSync(path.join(main,"java/my/aksara/nativeapp/feature/voice/AksaraSpeechInput.kt"),"utf8");
 const model=fs.readFileSync(path.join(main,"java/my/aksara/nativeapp/feature/voice/BundledSpeech.kt"),"utf8");
 assert.match(model,/SpeechEngineSelection\.fromStored\(context\.getSharedPreferences/);
 assert.match(model,/"sherpa"->SpeechEngine\.SHERPA[\s\S]*"android"->SpeechEngine\.ANDROID[\s\S]*else->SpeechEngine\.ILMU/);
 assert.match(input,/BundledSpeech\.engine\(context\)==SpeechEngine\.ILMU\)\s*return startIlmu/);
 assert.match(input,/!capture\.audioSent&&!stopping/);
 assert.ok(!/whisper/i.test(model));
 assert.ok(input.includes("return startSherpa(purpose,onResult)"));
 assert.ok(input.includes("automatic&&SpeechFallbackConsent.allowed(context)"));
 assert.ok(!input.slice(input.indexOf("private fun startSherpa"),input.indexOf("private fun isWorkspaceSpeech")).includes("offerSystemRecovery"));
});
 test("Voice and Audio shares a compact diagnostics action without auto-starting Malay on tab entry",()=>{
 const voice=read("VoiceModelsContent.kt");
 const settings=read("AksaraSettings.kt");
 const voiceSettings=settings.slice(settings.indexOf('"Voice & Audio" -> {'),settings.indexOf('"Tentang Aksara" -> {',settings.indexOf('"Voice & Audio" -> {')));
 assert.match(voiceSettings,/VoiceModelsContent\(state.busy\)/);
 assert.match(voiceSettings,/AksaraSettingsRow\(uiLabel\("Diagnostics","Diagnostik"\),"diagnostics",\{expanded="Voice Diagnostics"\}\)/);
 const segments=read("AksaraModeSegments.kt");
 const selector=segments.slice(segments.indexOf("internal fun AksaraCompactSelector"),segments.indexOf("internal fun AksaraSettingsSwitch"));
 // Every choice is in sight: a switch for on and off, segments for any other. Nothing opens or grows first.
 assert.match(selector,/AksaraSettingsSwitch\(label,selected==on,/);
 assert.match(selector,/AksaraGlobalSelector\(labels,selected,enabled=enabled,onSelect=onSelect\)/);
 assert.doesNotMatch(selector,/expanded/);
 assert.match(segments.slice(segments.indexOf("internal fun AksaraSettingsSwitch")),/role=Role\.Switch;toggleableState=ToggleableState\(checked\)/);
 assert.doesNotMatch(voice.slice(0,voice.indexOf("AksaraGlobalSelector")),/owner\.start|attemptedDefault/);
 assert.match(voice,/code=="en"\|\|\(code=="ms"&&malayPackaged\)/);
 assert.match(voice,/statusKnown&&!working&&!builtIn/);
 assert.match(voice,/LocalVoiceTranslation\.download\(app,code\)/);
});

test("Bundled Malay translation uses two verified model directions without ML Kit provisioning",()=>{
 const voiceDir=path.join(main,"java/my/aksara/nativeapp/feature/voice");
 const bundle=fs.readFileSync(path.join(voiceDir,"BundledMalayTranslation.kt"),"utf8");
 const translation=fs.readFileSync(path.join(voiceDir,"LocalVoiceTranslation.kt"),"utf8");
 const ui=read("LocalConversationTranslation.kt");
 const runtime=fs.readFileSync(path.join(voiceDir,"BergamotRuntime.kt"),"utf8");
 assert.match(bundle,/BergamotRuntime\.translate\(context, source, target, text/);
 assert.match(runtime,/val spec=ModelSpec\([\s\S]*TranslateKit\.loadModel\(spec\)/);
 assert.match(runtime,/loaded\.translate\(text,false\)/);
 assert.match(runtime,/KeptModels<ModelSpec,TranslationModel>\(2,90_000L,housekeeping\)\{it\.close\(\)\}/);
 assert.match(bundle,/digest\(file\) == entry\.sha/);
 assert.doesNotMatch(bundle,/https?:|RemoteModelManager|downloadModelIfNeeded/);
 assert.match(translation,/setOf\(source,target\)-setOf\("en","ms"\)/);
 assert.match(translation,/if\(source=="ms"\|\|target=="ms"\)return BundledMalayTranslation\.translate\(context,text,source,target\)/);
 assert.match(ui,/if\(required\.isEmpty\(\)\)emptySet\(\) else required-LocalVoiceTranslation\.installed\(context\)/);
 assert.match(ui,/LocalVoiceTranslation\.prepareMalay\(context\)/);
});

test("Speech shows ILMU first with two offline engine choices and no model download action",()=>{
 const ui=read("VoiceModelsContent.kt").split('    }else AksaraSettingsCluster(readable=true){\n        LocalVoiceTranslation.languages.forEach')[0];
 assert.ok(ui.indexOf('SpeechEngineSelector("ILMU AI"') < ui.indexOf('SpeechEngineSelector("Sherpa ONNX Engine"'));
 assert.ok(ui.indexOf('SpeechEngineSelector("Sherpa ONNX Engine"') < ui.indexOf('SpeechEngineSelector("Android Speech Engine"'));
 // Silero detects a voice and writes no words: shown beside the engines, never offered as one.
 // Owner, 2 January: directly below ILMU, by its name alone.
 assert.ok(ui.indexOf('SpeechEngineSelector("ILMU AI"') < ui.indexOf('AksaraSettingsLine("Silero Engine","voice",null)'));
 assert.ok(ui.indexOf('AksaraSettingsLine("Silero Engine","voice",null)') < ui.indexOf('SpeechEngineSelector("Sherpa ONNX Engine"'));
 assert.ok(!ui.includes('SpeechEngineSelector("Silero'));
 assert.ok(ui.includes('BundledSpeech.select(app,SpeechEngine.SHERPA)'));
 assert.ok(ui.includes('BundledSpeech.select(app,SpeechEngine.ANDROID)'));
 assert.ok(read("VoiceModelsContent.kt").includes('selected,available&&editable&&!selected,uiStatusLabel("Unavailable").takeUnless{available},onSelect)'));
 assert.doesNotMatch(ui,/Whisper|uiLabel\("Download"/);
});
