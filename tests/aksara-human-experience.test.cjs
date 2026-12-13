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
 assert.match(s,/onResearch=\{openSaraChatLaunch\(my\.aksara\.nativeapp\.feature\.chat\.saraResearchLaunch\(\)\)\}/);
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
 assert.match(v,/SpeechReconnectPolicy.allowed\(code,reconnects,purpose,stopping,speechStarted,partial.isNotBlank\(\)\)/);
 assert.match(v,/generation==retryGeneration&&owner==purpose/);
 assert.match(v,/startAttempt\(purpose,language,allowSystemRecognition,reconnects\+1,onResult\)/);
 assert.match(v,/timeout\?\.let\(handler::removeCallbacks\)/);
 assert.match(v,/allowSystemRecognition=true,onResult=request.callback/);
});

test("voice and session overlays retain actual parent; routine notices reuse island",()=>{
 const s=read("feature/chat/AksaraScreen.kt");
 assert.match(s,/if\(value in voiceRoutes&&overlay !in voiceRoutes\)voiceParent=overlay/);
 assert.match(s,/->voiceParent\.also\{voiceParent=null\}/);
 assert.match(s,/->sessionsParent\.also\{sessionsParent=null\}/);
 assert.doesNotMatch(s,/android\.widget\.Toast\.makeText/);
});
