"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
test("persistent island has a monotonic event and route-independent host",()=>{
 const s=read("feature/chat/AksaraScreen.kt"), a=read("feature/chat/AmbientIntelligence.kt");
 assert.match(a,/now\+AmbientReadingDuration\.millis\(text\)/);
 assert.match(s,/LaunchedEffect\(ambientPresentation\)/);
 assert.match(s,/LaunchedEffect\(ambientEpoch,state.loaded,ambientLifecycle\)/);
 assert.match(s,/LocalWorkspaceInlineActivity provides false/);
 assert.match(s,/val workspaceChatState=if\(attachmentError==null\)state else remember\(state,attachmentError\)\{state.copy\(error=attachmentError\)\}/);
 assert.match(s,/WorkspaceLiveActivity\(page==linuxPage,workspaceChatState,vm::stop,forceVisible=true,allowInteraction=!modalActive,showSaraAnchor=true/);
 assert.match(s,/onActivity=\{islandOpen=true\}/);
 assert.match(s,/onTalk=\{openSaraChatLaunch\(NativeLaunch\(target="chat",focusComposer=true\)\)\}/);
 assert.match(s,/onTasks=\{openSaraChatLaunch\(my\.aksara\.nativeapp\.feature\.chat\.saraTasksLaunch\(\)\)\}/);
 assert.match(s,/onTaskStatus=\{vm\.showTaskQueueStatus\(saraTaskStatusLabel\)\}/);
 assert.match(s,/val intent=my\.aksara\.nativeapp\.feature\.chat\.saraScheduleIntent\(\)/);
 assert.match(s,/if\(intent\.resolveActivity\(context\.packageManager\)!=null\)context\.startActivity\(intent\)/);
 assert.match(s,/else NativeRuntimeBus\.publishNotice\(WorkspaceNoticeKind\.CALENDAR_UNAVAILABLE\)/);
 assert.match(read("feature/chat/HumanExperiencePolicy.kt"),/CALENDAR_UNAVAILABLE->uiLabel\("No calendar app is available\.","Tiada aplikasi kalendar tersedia\."\)/);
 assert.match(s,/pendingMcp!=null\|\|pendingRemoteSelection\.isNotEmpty\(\)/);
 assert.match(s,/WorkspaceIslandSlot\(false,state,onStop\)/);
 assert.doesNotMatch(s,/ambientIsland=null/);
});
test("Undo joins its exact owning request before canonical encrypted removal",()=>{
 const vm=read("feature/chat/ChatViewModel.kt"), m=read("feature/chat/ChatSessionMutationCoordinator.kt"), s=read("feature/chat/AksaraScreen.kt");
 assert.match(vm,/activeRequestId!=offer.requestId/);
 assert.match(vm,/job.cancelAndJoin\(\)[\s\S]*sessionMutations.removeSentTurn\(offer.userId,offer.assistantId\)/);
 assert.match(m,/planSentTurnRemoval\(merged,current.sessionStarts,ids\[0\],ids\[1\]\)/);
 assert.match(m,/store.save\(plan.archive,plan.starts\)[\s\S]*messages=value.messages.filterNot/);
 assert.match(s,/LocalWorkspaceUndoAction provides/);
 const island=read("feature/chat/AksaraWorkspaceNavigation.kt");
 assert.match(island,/WorkspaceHeaderIcon\("trash",uiLabel\("Undo sent message"/);
 assert.doesNotMatch(s,/val availableUndo=sentUndo/);
});
test("speech restarts are bounded, never silently opt into system recognition and never reopen the microphone",()=>{
 const v=read("feature/voice/AksaraSpeechInput.kt");
 assert.match(v,/SpeechRestartPolicy\.delay\(kind,failures\)[\s\S]*if\(delay==null\)\{completeAndroid\(failureMessage\(code\)\)/);
 assert.match(v,/allowSystemRecognition=true,finishOnUtterance=finishOnUtterance,onResult=request.callback/);
 assert.match(v,/automatic&&SpeechFallbackConsent.allowed\(context\)/);
 const restart=v.slice(v.indexOf("private fun scheduleRestart"),v.indexOf("private fun completeAndroid"));
 assert.doesNotMatch(restart,/offerSystemRecovery|startSherpa|PcmCapture\(\)|lease/);
});

test("voice and session overlays retain actual parent; routine notices reuse island",()=>{
 const s=read("feature/chat/AksaraScreen.kt");
 assert.match(s,/if\(value in voiceRoutes&&overlay !in voiceRoutes\)voiceParent=overlay/);
 assert.match(s,/->voiceParent\.also\{voiceParent=null\}/);
 assert.match(s,/->sessionsParent\.also\{sessionsParent=null\}/);
 assert.doesNotMatch(s,/android\.widget\.Toast\.makeText/);
});

test("one app-owned capture feeds the Android recogniser; endpoints restart recognition, not the microphone",()=>{
 const v=read("feature/voice/AksaraSpeechInput.kt");
 const pcm=read("feature/voice/ContinuousPcm.kt");
 assert.match(v,/EXTRA_AUDIO_SOURCE,source/);
 assert.match(v,/EXTRA_SEGMENTED_SESSION,RecognizerIntent.EXTRA_AUDIO_SOURCE/);
 assert.doesNotMatch(v,/EXTRA_SEGMENTED_SESSION,RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE/);
 assert.equal((v.match(/PcmCapture\(\)/g)||[]).length,1);
 assert.match(v,/lastSpeechEnd/);
 assert.match(v,/SpeechReplay\.resumeCursor/);
 // Ending a recognition session never releases the microphone lease.
 const ended=v.slice(v.indexOf("private fun onSessionEnded"),v.indexOf("private fun failureMessage"));
 assert.doesNotMatch(ended,/pcm\?\.stop|VoiceCaptureOwner/);
 assert.match(ended,/if\(stopping\)\{completeAndroid\(\);return\}/);
 assert.doesNotMatch(v,/armTimeout|65_000|MANUAL_PAUSE/);
 assert.match(pcm,/AudioRecord\(audioSource,SpeechReplay.SAMPLE_RATE/);
 assert.match(pcm,/VOICE_RECOGNITION to "voice_recognition",MediaRecorder.AudioSource.MIC to "mic"/);
 assert.equal((pcm.match(/rec\.startRecording\(\)/g)||[]).length,1);
 const s=read("feature/chat/AksaraScreen.kt");
 assert.match(s,/speech.owner!=null&&!speech.preparingDictation\)"running"/);
 const ui=read("feature/chat/VoiceUiFoundation.kt");
 assert.match(v,/startingDictation:Boolean get\(\)=owner=="dictation"&&preparingDictation/);
 assert.match(ui,/speech.startingDictation\)AksaraText\(uiLabel\("Starting microphone…"/);
 assert.match(ui,/speech.error\?\.takeUnless\{errorOnly\}/);
});

test("Askesis download percentage is not rendered a second time in the model sheet",()=>{
 const menu=read("feature/chat/AdaptiveMenuContent.kt");
 const sheet=menu.slice(menu.indexOf("fun LocalModelCatalogContent"),menu.indexOf("fun AdaptiveQualifier"));
 assert.match(sheet,/LocalChatRuntime\.download\(app,id,owner::report\)/);
 assert.match(sheet,/owner\.error/);
 assert.doesNotMatch(sheet,/owner\.progress|progress\.first/);
 const island=read("feature/chat/AksaraWorkspaceNavigation.kt");
 assert.ok(island.includes('Askesis · $percent%'));
 assert.match(island,/cancellations\.stop\(display\.label\)/);
});


test("workspace dictation captures through pauses; automatic translation releases the mic before TTS",()=>{
 const v=read("feature/voice/AksaraSpeechInput.kt");
 const notes=read("feature/chat/VoiceNotesContent.kt");
 const translation=read("feature/chat/LocalConversationTranslation.kt");
 assert.match(notes,/if\(mode=="record"\)\{[^}]*recorder.start\(\)\}\s+else speech.start\("notes"\)/);
 assert.match(v,/private fun autoTurn\(\)=isWorkspaceSpeech\(owner\)&&finishOnUtterance/);
 assert.match(v,/private fun segmented\(\)=Build.VERSION.SDK_INT>=33&&!autoTurn\(\)&&owner!="hold"/);
 // Manual sessions deliver once, on Stop; only dictation streams cumulative text.
 assert.match(v,/if\(owner=="dictation"&&!stopping\)result\?\.invoke\(sessionSegments.text\(\)\)/);
 assert.match(v,/private fun completeAndroid[\s\S]*release\(\)[\s\S]*callback\?\.invoke\(text\)/);
 assert.match(v,/finishOnUtterance[\s\S]*2_500L/);
 assert.match(translation,/finishOnUtterance=automatic/);
 assert.match(translation,/if\(speech.error!=null\)\{automatic=false;nextDirection=null\}/);
 assert.match(translation,/awaitingPlayback&&listen.activeId==null[\s\S]*delay\(450L\);if\(automatic&&epoch==generation\)start\(direction\)/);
 assert.doesNotMatch(translation,/silentRetries|start\(capturingFromRight\)/);
});


test("Connectors shows GitHub and Netlify before Sentry and Notion, then Skill and MCP",()=>{
 const catalog=read("core/mcp/McpConnectorCatalog.kt");
 assert.match(catalog,/Entry\("connector-github"[^\n]*\n\s*Entry\("connector-netlify"[^\n]*\n\s*Entry\("connector-sentry"[^\n]*\n\s*Entry\("connector-notion"/);
 const dialog=read("feature/chat/AksaraConnectorsDialog.kt");
 assert.match(dialog,/standaloneEntries.chunked\(2\)[\s\S]*AksaraButton\(uiLabel\("Skill","Kemahiran"\),onSkill[\s\S]*AksaraButton\("MCP",onMcp[\s\S]*AksaraButton\("Google Workspace"/);
});

test("Discover starts directly with its shared search and retains local music",()=>{
 const ui=read("feature/chat/AksaraMediaModules.kt");
 const discover=ui.slice(ui.indexOf('"Discover" -> {'),ui.indexOf('"Radio" -> {'));
 assert.match(discover,/^"Discover" -> \{\s*AksaraGlobalSearchField\(/);
 assert.match(discover,/Featured Playlists[\s\S]*Import Local Audio/);
 assert.doesNotMatch(ui,/openYouTubeMusic|music\.youtube\.com|youtube-music/i);
 assert.doesNotMatch(read("core/design/AksaraVectorIcons.kt"),/"youtube-music"/);
});

test("Dreaming queues successful assistant IDs locally after archive save and keeps owner facts separate",()=>{
 const vm=read("feature/chat/ChatViewModel.kt");
 const maintenance=read("feature/chat/ChatContextMaintenance.kt");
 const policy=read("feature/chat/ContextPolicy.kt");
 const extraction=read("feature/chat/DreamingKnowledge.kt");
 const finalizer=vm.slice(vm.indexOf("private suspend fun finalizeChatRequest"),vm.indexOf("private fun scheduleDeferredMemory"));
 assert.match(finalizer,/persistArchive\(\)[\s\S]*DreamingKnowledge\.eligible\(it\)[\s\S]*pendingDreamingAnswers=[\s\S]*ledger\.pendingDreamingAnswers\+assistant.id/);
 assert.doesNotMatch(finalizer,/extractDreamingKnowledge|\.memoryProposal\(/);
 assert.match(vm,/deferredMemoryJob\?\.cancel\(\)[\s\S]*deferredMemoryJob=null/);
 assert.match(vm,/prepareSemanticDreaming[\s\S]*prepareDeferredMemory[\s\S]*prepareDreamingKnowledge\(archive/);
 assert.match(vm,/pendingMemorySources=emptyList\(\),pendingDreamingAnswers=emptyList\(\)[\s\S]*DreamingKnowledge\.deletedKeys/);
 assert.match(maintenance,/if\(!isCurrent\(\)\|\|savedContext!=before\)return null[\s\S]*DreamingKnowledge\.merge/);
 assert.match(extraction,/row\.failureClass==null[\s\S]*!row.provider.isNullOrBlank\(\)/);
 assert.doesNotMatch(extraction,/Regex\(|NativeRequestPolicy\.memoryProposalProviders/);
 assert.match(policy,/AksaraMemoryProfile\.isProviderEvidence\(it\)/);
});

test("Cortex preview and stable use the same Android speech implementation and variant",()=>{
 const gradle=fs.readFileSync(path.join(__dirname,"../android-native/app/build.gradle.kts"),"utf8");
 const workflow=fs.readFileSync(path.join(__dirname,"../.github/workflows/aksara-cortex-preview.yml"),"utf8");
 assert.match(workflow,/tasks=\(assembleDebug\)/);
 assert.match(workflow,/-PaksaraPreviewSuffix=[\s\S]*-PaksaraStableCortex=true[\s\S]*-PenableCortexPreview=true/);
 assert.match(gradle,/getByName\("debug"\)[\s\S]*applicationIdSuffix = "\.cortex"[\s\S]*applicationIdSuffix = aksaraPreviewSuffix/);
 const input=read("feature/voice/AksaraSpeechInput.kt");
 assert.doesNotMatch(input,/BuildConfig\.|\.packageName|\.applicationId/);
 assert.match(input,/VoiceCaptureOwner.lease.release\(this\)/);
 assert.match(input,/object SpeechRestartPolicy/);
});

test("combined QA selects the shared Android input without Cortex-specific source overrides",()=>{
 const qa=fs.readFileSync(path.join(__dirname,"../.github/workflows/android-source-check.yml"),"utf8");
 assert.match(qa,/qa\/native-askesis-dreaming/);
 assert.match(qa,/"-PaksaraPreviewSuffix=\$suffix" :app:assembleDebug/);
 const src=path.join(__dirname,"../android-native/app/src");
 for(const variant of ["cortex","noCortex","debug","release"]){
   assert.ok(!fs.existsSync(path.join(src,variant,"java/my/aksara/nativeapp/feature/voice/AksaraSpeechInput.kt")));
 }
});

test("Sherpa resets utterances without a second Android recognizer session",()=>{
 const speech=read("feature/voice/AksaraSpeechInput.kt");
 const bundled=read("feature/voice/BundledSpeech.kt");
 assert.ok(speech.includes("BundledSpeech.engine(context)==SpeechEngine.SHERPA"));
 assert.ok(!/whisper/i.test(speech));
 assert.ok(speech.includes("sherpaCapture?.let{stopping=true;level=0f;it.finish();return}"));
 assert.ok(speech.includes("VoiceCaptureOwner.lease.acquire(capture)"));
 assert.ok(speech.includes("job.invokeOnCompletion"));
 assert.doesNotMatch(bundled,/AudioRecord\(/);
 assert.ok(bundled.includes("PcmCapture()"));
 assert.ok(bundled.includes("appendSpeech(text, completed)"));
 assert.ok(bundled.includes("decoder.resetUtterance()"));
});
