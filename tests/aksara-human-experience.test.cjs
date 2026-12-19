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
test("speech disconnect recovery is bounded and never silently opts into system recognition",()=>{
 const v=read("feature/voice/AksaraSpeechInput.kt");
 const retries=v.slice(v.indexOf("private fun resumeWorkspaceSpeech"),v.indexOf("fun declineSystemRecognition"));
 assert.match(retries,/SpeechReconnectPolicy\.dictationDelay\(reconnects\)[\s\S]*if\(delay==null\)[\s\S]*finishWorkspaceSpeech/);
 assert.match(retries,/generation==released&&owner==purpose[\s\S]*startAttempt\(purpose,language,system,nextFailures/);
 assert.match(v,/timeout\?\.let\(handler::removeCallbacks\)/);
 assert.match(v,/allowSystemRecognition=true,finishOnUtterance=finishOnUtterance,onResult=request.callback/);
 assert.doesNotMatch(retries,/offerAdaptiveRecovery|offerSystemRecovery|startOffline/);
});

test("voice and session overlays retain actual parent; routine notices reuse island",()=>{
 const s=read("feature/chat/AksaraScreen.kt");
 assert.match(s,/if\(value in voiceRoutes&&overlay !in voiceRoutes\)voiceParent=overlay/);
 assert.match(s,/->voiceParent\.also\{voiceParent=null\}/);
 assert.match(s,/->sessionsParent\.also\{sessionsParent=null\}/);
 assert.doesNotMatch(s,/android\.widget\.Toast\.makeText/);
});

test("dictation reconnects through the same Android mode and does not require Whisper",()=>{
 const v=read("feature/voice/AksaraSpeechInput.kt");
 const error=v.slice(v.indexOf("override fun onError(code:Int)"),v.indexOf("val safeToFallback"));
 assert.match(error,/SpeechReconnectPolicy\.dictationRecoverable\(code\)[\s\S]*resumeNativeDictation\(language,allowSystemRecognition,pendingDictationSegment,reconnects,onResult,\s*reusable=engine.takeIf\{reusableSilence\},terminalFailure=failure\)[\s\S]*return/);
 const retry=v.slice(v.indexOf("private fun resumeNativeDictation"),v.indexOf("fun declineSystemRecognition"));
 assert.match(retry,/sessionSegments\.add\(segment\)[\s\S]*onResult\(saved\)/);
 assert.match(retry,/generation==released&&owner=="dictation"[\s\S]*startAttempt\("dictation",language,system,nextFailures/);
 assert.match(retry,/nativeContinuation=true,reusable=reusable/);
 assert.match(retry,/cleanCompletion&&reusable!=null/);
 assert.match(retry,/recognizer=reusable[\s\S]*handler.postDelayed\(retry,delay\)/);
 assert.doesNotMatch(retry,/offerAdaptiveRecovery|offerSystemRecovery|startOffline/);
 assert.match(v,/ERROR_SERVER_DISCONNECTED,SpeechRecognizer.ERROR_RECOGNIZER_BUSY/);
 assert.match(v,/0->200L\s+1->750L\s+else->null/);
});

test("dictation only commits an attempt tail and doesn't claim readiness before Android",()=>{
 const v=read("feature/voice/AksaraSpeechInput.kt");
 const s=read("feature/chat/AksaraScreen.kt");
 assert.match(v,/pendingDictationSegment=transcript.preview\(raw\)\s+partial=sessionSegments.preview\(pendingDictationSegment\)/);
 assert.match(v,/"dictation"->finalText.ifBlank\{pendingDictationSegment\}/);
 assert.match(v,/if\(stopping\)finishDictation\(text\) else renew\(text\)/);
 assert.doesNotMatch(v,/listOf\(all,text\)/);
 assert.match(v,/onReadyForSpeech[\s\S]*if\(!current\(\)\)return[\s\S]*recognitionReady=true/);
 assert.match(s,/speech.owner!=null&&!speech.preparingDictation\)"running"/);
 const ui=read("feature/chat/VoiceUiFoundation.kt");
 assert.match(v,/startingDictation:Boolean get\(\)=owner=="dictation"&&preparingDictation&&!continuingDictation/);
 assert.match(ui,/speech.startingDictation\)AksaraText\(uiLabel\("Starting microphone…"/);
 assert.match(ui,/speech.error\?\.takeUnless\{errorOnly\}/);
 assert.match(v,/val longManualPause=purpose=="dictation"\|\|\(workspaceSpeech&&!autoTurn\)/);
 assert.match(v,/EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,if\(longManualPause\)SpeechReconnectPolicy\.MANUAL_PAUSE else 2_500L/);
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
 assert.match(v,/val autoTurn=workspaceSpeech&&finishOnUtterance/);
 assert.match(v,/val segmented=Build.VERSION.SDK_INT>=33&&longManualPause/);
 assert.match(v,/pendingWorkspaceSegment=transcript.preview\(raw\)\s+partial=sessionSegments.preview\(pendingWorkspaceSegment\)/);
 assert.match(v,/private fun finishWorkspaceSpeech[\s\S]*val text=sessionSegments.preview\(segment\)\s+release\(\)[\s\S]*if\(text.isNotBlank\(\)\)onResult\(text\)/);
 assert.match(v,/if\(autoTurn&&clean.isNotBlank\(\)\)[\s\S]*finishWorkspaceSpeech\(clean,onResult\)[\s\S]*else\{\s*resumeWorkspaceSpeech\(purpose,language,allowSystemRecognition,clean,retries,onResult,/);
 assert.match(v,/if\(probing\|\|preparingDictation\)\{[\s\S]*finishWorkspaceSpeech\(pendingWorkspaceSegment,callback\)/);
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
 assert.match(input,/release\(clearTranscript=false,retainLease=true\)/);
 assert.match(input,/if\(!retainLease\)VoiceCaptureOwner.lease.release\(this\)/);
 assert.match(input,/!awaitingFinal&&\(purpose=="dictation"\|\|\(workspaceSpeech&&!autoTurn\)\)\s*&&\s*endpoint\.heartbeat/);
 assert.match(input,/MANUAL_PAUSE=30_000L/);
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

test("manual Android Speech owns a segmented PCM endpoint without changing Auto Conversation",()=>{
 const speech=read("feature/voice/AksaraSpeechInput.kt");
 const pcm=read("feature/voice/AndroidSpeechPcmInput.kt");
 assert.match(speech,/val longManualPause=purpose=="dictation"\|\|\(workspaceSpeech&&!autoTurn\)/);
 assert.match(speech,/shouldUseDescriptor\(segmented\)\)AndroidSpeechPcmInput\.open/);
 assert.match(pcm,/EXTRA_SEGMENTED_SESSION, RecognizerIntent\.EXTRA_AUDIO_SOURCE/);
 assert.match(pcm,/intent\.removeExtra\(RecognizerIntent\.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS\)/);
 assert.match(speech,/if\(capture!=null\)capture\.finish\(\) else recognizer\?\.stopListening\(\)/);
 assert.match(speech,/generation\+\+;probing=false[\s\S]*pcmInput\?\.close\(\);pcmInput=null/);
 assert.match(speech,/generation==token&&pcmInput===capture&&!stopping/);
 assert.match(speech,/if\(!stopping&&pcmInput!=null\)\{\s*timeout\?\.let\(handler::removeCallbacks\);timeout=null/);
 assert.doesNotMatch(pcm,/FileOutputStream|createTempFile|Whisper/);
});
