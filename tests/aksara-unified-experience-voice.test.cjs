"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
test("recording completion uses local or explicit per-file transcription; send preserves audio",()=>{
 const notes=read("feature/chat/VoiceNotesContent.kt"),file=read("feature/voice/VoiceFileTranscription.kt");
 assert.match(notes,/autoTranscribedPath!=file.absolutePath/);
 assert.match(notes,/pendingAudio=file/);
 assert.match(notes,/VoiceFileTranscription.transcribe\(file,consented=true\)/);
 assert.match(file,/require\(consented&&eligible\(file\)\)/);
 const use=notes.slice(notes.indexOf("fun useTranscript"),notes.indexOf("RegisterWorkspaceCancellation"));
 assert.ok(use.indexOf("store.save(capturedTranscript,audio)")<use.lastIndexOf("onUseTranscript(text)"));
});
test("translation checks client readiness and retains original for retry",()=>{
 const translation=read("feature/voice/LocalVoiceTranslation.kt"),ui=read("feature/chat/LocalConversationTranslation.kt");
 assert.ok(translation.indexOf("client.downloadModelIfNeeded")<translation.indexOf("client.translate(text)"));
 assert.match(ui,/translate\(original,capturingFromRight\)/);
 assert.match(ui,/nextDirection=!fromRight/);
 assert.match(ui,/speech.declineSystemRecognition|SpeechRecoveryControl/);
});
test("speech fallback remains explicit and revocable",()=>{
 const s=read("feature/voice/AksaraSpeechInput.kt"),v=read("feature/chat/VoiceUiFoundation.kt");
 assert.match(s,/getBoolean\(KEY,false\)/);
 assert.match(s,/automatic&&SpeechFallbackConsent.allowed\(context\)/);
 assert.match(v,/speech.declineSystemRecognition\(purpose\)/);
 assert.match(v,/speech.retryWithSystemRecognition\(purpose\)/);
});
