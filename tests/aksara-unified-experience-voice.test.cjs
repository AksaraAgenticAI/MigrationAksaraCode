"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
test("recording completion uses selected ILMU or local engine; send preserves audio",()=>{
 const notes=read("feature/chat/VoiceNotesContent.kt"),local=read("feature/voice/BundledSpeech.kt");
 assert.match(notes,/autoTranscribedPath!=file.absolutePath/);
 assert.match(notes,/transcript\.isBlank\(\)&&transcriptionJob==null\)transcribeFile\(file,cloud=IlmuVoiceConsent\.selected\(context\)\)/);
 assert.match(notes,/if\(e\.audioSent\)throw e/);
 assert.match(notes,/BundledSpeech\.transcribe\(app,file,/);
 assert.doesNotMatch(notes,/VoiceFileTranscription/);
 assert.match(local,/SherpaOnnxNative\.open\(/);
 const use=notes.slice(notes.indexOf("fun useTranscript"),notes.indexOf("RegisterWorkspaceCancellation"));
 const save=use.indexOf("store.save(capturedTranscript,audio)"),send=use.lastIndexOf("onUseTranscript(text)");
 assert.ok(save>=0&&send>save,"recorded audio must be saved before its transcript is handed off");
 assert.match(use,/if\(audio==null\)\{onUseTranscript\(text\);return\}/);
 assert.match(use,/Could not save note; audio retained/);
});
test("translation checks client readiness and retains original for retry",()=>{
 const translation=read("feature/voice/LocalVoiceTranslation.kt"),ui=read("feature/chat/LocalConversationTranslation.kt");
 const ready=translation.indexOf("all{ready(context,it)}"),translate=translation.indexOf("else hop(context,text,source,");
 assert.ok(ready>=0&&translate>ready,"model readiness must precede actual translation");
 assert.match(ui,/translate\(original,capturingFromRight\)/);
 assert.match(ui,/nextDirection=!fromRight/);
 assert.match(ui,/speech.declineSystemRecognition|SpeechRecoveryControl/);
});
test("system speech fallback is on by default, disclosed, revocable and permission-aware",()=>{
 const s=read("feature/voice/AksaraSpeechInput.kt"),v=read("feature/chat/VoiceUiFoundation.kt"),p=read("feature/chat/AksaraPrivacyDataControl.kt");
 assert.match(s,/getBoolean\(KEY,true\)/);
 assert.match(p,/on by default and the service may send audio online/);
 assert.match(s,/putBoolean\(KEY,value\)/);
 assert.match(p,/SpeechFallbackConsent\.set\(context,choice==on\)/);
 assert.match(s,/automatic&&SpeechFallbackConsent.allowed\(context\)/);
 assert.match(v,/speech.declineSystemRecognition\(purpose\)/);
 assert.match(v,/speech.retryWithSystemRecognition\(purpose\)/);
});
test("Aksara uses ILMU Voice and the shared native conversation policy",()=>{
 const voice=read("feature/voice/VoiceContent.kt"),session=read("feature/voice/VoiceConversation.kt"),adapter=read("feature/voice/VoiceChatTurnAdapter.kt");
 const prompt=read("core/network/NativePromptAssembler.kt");
 assert.match(session,/LiveVoiceClient\(app,BuildConfig.API_ORIGIN/);
 assert.match(session,/setTurnHandler/);
 assert.match(session,/InstallationToken::current/);
 assert.match(adapter,/OneQuestion.api\(context\)/);
 assert.match(adapter,/AdaptiveContextSharing.allowed\(context\)/);
 assert.match(adapter,/put\("voiceTurn",true\)/);
 assert.match(adapter,/put\("voiceLanguage"/);
 assert.match(prompt,/append\(brain.voicePolicy\)/);
 assert.match(prompt,/natural Malay–English code-switching/);
 assert.match(voice,/context\.checkSelfPermission\(Manifest\.permission\.RECORD_AUDIO\)/);
});

test("native Aksara replaces the renderer without removing the voice owner",()=>{
 const voice=read("feature/voice/VoiceScreen.kt"),screen=read("feature/chat/AksaraScreen.kt"),island=read("feature/chat/AksaraWorkspaceNavigation.kt");
 assert.match(voice,/R\.drawable\.bisik_brand/);
 assert.match(voice,/state\.capturingAudio/);
 assert.match(voice,/state\.playbackWriting/);
 assert.match(voice,/state\.volume/);
 assert.doesNotMatch(voice,/VoiceAvatarView|engine\.avatar|AndroidView\(/);
 assert.match(screen,/sharedOverlay=workspaceChatOverlay/);
 const android=path.join(root,"../../../../../../");
 for(const p of ["settings.gradle.kts","app/build.gradle.kts"]){
   assert.doesNotMatch(fs.readFileSync(path.join(__dirname,"../android-native",p),"utf8"),/engine:avatar|filament|gltfio/);
 }
 assert.equal(fs.existsSync(path.join(__dirname,"../android-native/engine/avatar")),false);
 const live=fs.readFileSync(path.join(__dirname,"../android-native/engine/voice/src/main/java/my/aksara/engine/voice/LiveVoiceClient.kt"),"utf8");
 assert.match(live,/playback\.write\(bytes, offset, bytes\.size - offset, AudioTrack\.WRITE_BLOCKING\)/);
 assert.match(live,/VoiceAudioPolicy\.rms\(bytes,count\)/);
 assert.match(live,/val capturing=sent && VoiceAudioPolicy\.captureAllowed/);
});
