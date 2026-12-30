"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.join(__dirname,"../android-native");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
const app="app/src/main/java/my/aksara/nativeapp/feature/";
const engine="engine/voice/src/main/java/my/aksara/engine/voice/";
const svc=read(app+"voice/DiveVoiceService.kt"),live=read(engine+"LiveVoiceClient.kt"),controls=read(app+"dive/DiveTaskControls.kt");

test("hands-free device mode is explicit, mutually exclusive with PTT, and never starts ordinary voice in agent mode",()=>{
  const start=svc.slice(svc.indexOf("override fun onStartCommand"),svc.indexOf("private fun notification"));
  assert.doesNotMatch(start,/enableHandsFreeAgentInput\(/);
  assert.match(controls,/Hands-free Agent treats speech heard while enabled as device tasks/);
  assert.match(controls,/DiveVoiceService.enableHandsFreeAgentMode\(context\)/);
  assert.match(controls,/DiveVoiceService.disableHandsFreeAgentMode\(context\)/);
  assert.match(live,/oneShot!=null\|\|handsFreeAgent!=null/);
  assert.match(live,/if\(isolated==null&&agent==null\)/);
  assert.match(svc,/if \(\(taskTag != tag && agentTag != tag\) \|\| !turnAllowed\(request\)\)/);
  assert.match(svc,/if \(agentTag == tag && !DiveRuntime.armVoiceTask\(request.generation\)\)/);
  assert.match(svc,/withContext\(Dispatchers.Main.immediate\)/);
});

test("fresh VAD speech and terminal receipt gate one agent turn; ASR is parked throughout action and spoken result",()=>{
  assert.match(live,/handsFreeAgent\?\.speechStarted\(event.itemId\)==false/);
  assert.match(live,/agent\?\.allowsFinal\(event.itemId\)==true/);
  const accept=live.slice(live.indexOf("private fun submitHandsFreeDeviceTurn"),live.indexOf("private fun submitTurn(id"));
  assert.match(accept,/if\(!input.claim\(\)\)return/);
  assert.ok(accept.indexOf("closeAsr()") < accept.indexOf("submitTurn(id,question,input.tag)"));
  const drain=live.slice(live.indexOf("private fun finishPlaybackIfReady"),live.indexOf("private fun prepareAudio"));
  assert.match(drain,/head>=writtenFrames.get\(\)/);
  assert.match(drain,/handsFreeAgent\?\.claimed==true/);
  assert.match(drain,/handsFreeAgent\?\.nextUtterance\(\)[\s\S]*reconfigure\("Listening for the next device task/);
  assert.match(live,/sourceGeneration!=asrGeneration.get\(\)/);
  assert.match(svc,/retainInConversation = false/);
});

test("mode is visible in native bus and both Island hosts; Stop and mode-off cancel owned work",()=>{
  assert.match(svc,/private const val AGENT_BUS = "dive.voice.mode"/);
  assert.match(svc,/NativeRuntimeBus.publish\(AGENT_BUS, if \(active\) "active" else "idle"\)/);
  assert.match(read(app+"dive/DiveOverlay.kt"),/DiveIslandPresentation.AGENT_MODE_MODULE/);
  assert.match(read(app+"chat/AksaraWorkspaceNavigation.kt"),/presentation.AGENT_MODE_MODULE/);
  assert.match(svc,/private fun disableAgentMode\(\)[\s\S]*agentTag = null[\s\S]*disableHandsFreeAgentInput\(tag\)[\s\S]*cancelVoiceTask/);
  assert.match(live,/interruptDeviceInput\(reconnect=false,cancelAnswer=true\)/);
  assert.match(live,/handsFreeAgentEnabled=false,handsFreeAgentProcessing=false/);
});

test("deliberate interruption revokes current agent work and prepares a fresh manual correction",()=>{
  assert.match(controls,/DiveVoiceService.interruptAgentWithVoice\(context\)/);
  const interrupt=svc.slice(svc.indexOf("private fun interruptAgentForCorrection"),svc.indexOf("private fun prepareDeviceInput"));
  assert.ok(interrupt.indexOf("agentTag = null") < interrupt.indexOf("DiveRuntime.cancelVoiceTask"));
  assert.match(interrupt,/live.interruptHandsFreeAgentForOneShot\(previous, next\)/);
  assert.ok(interrupt.indexOf("live.interruptHandsFreeAgentForOneShot") < interrupt.indexOf("DiveRuntime.cancelVoiceTask"));
  assert.match(interrupt,/taskFollowUp = true/);
  const engineInterrupt=live.slice(live.indexOf("fun interruptHandsFreeAgentForOneShot"),live.indexOf("fun prepareOneShotInput"));
  assert.match(engineInterrupt,/handsFreeAgent=null\s*interruptTurn\(\)/);
  assert.match(engineInterrupt,/VoiceOneShotInput\(manualTag,previous.previousPushToTalk\)/);
  assert.match(engineInterrupt,/pushToTalk=true/);
  assert.doesNotMatch(engineInterrupt,/restoreVoiceInput\(/);
  assert.match(engineInterrupt,/reconfigure\("Preparing voice correction/);
});
