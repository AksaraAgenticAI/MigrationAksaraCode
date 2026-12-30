"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const root=path.join(__dirname,"../android-native");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
const app="app/src/main/java/my/aksara/nativeapp/feature/voice/";
const engine="engine/voice/src/main/java/my/aksara/engine/voice/";
const svc=read(app+"DiveVoiceService.kt"), live=read(engine+"LiveVoiceClient.kt");

test("Dive Voice starts only in owner-visible Activity and binds admission and notification Stop to the same session",()=>{
  assert.match(svc,/host\.lifecycle\.currentState\.isAtLeast\(Lifecycle.State.RESUMED\)/);
  assert.match(svc,/admission\.reserve\(DiveRuntime.state.value.session/);
  assert.match(svc,/admission\.consume\(request, DiveRuntime.state.value.session/);
  assert.match(svc,/owner == request && admission.current\(\) == request/);
  assert.match(svc,/setData\(Uri.parse\("aksara-dive-stop:" \+ request.id\)\)/);
  assert.match(svc,/admission.revoke\(request\)/);
  assert.match(svc,/START_NOT_STICKY/);
  assert.ok(svc.indexOf("startForeground(NOTIFICATION") < svc.indexOf("live.start()"));
  assert.match(svc,/VoiceCaptureOwner.lease.acquire\(live\)/);
  assert.match(svc,/finally \{ VoiceCaptureOwner.lease.release\(live\) \}/);
  assert.doesNotMatch(svc,/publish\("voice.live"/);
});

test("only a fresh explicitly committed isolated speech turn enters the device workflow",()=>{
  assert.match(live,/sourceGeneration!=asrGeneration.get\(\)/);
  assert.match(live,/isolated.allowsFinal\(event.itemId\)/);
  assert.match(live,/if\(!input.claim\(\)\)return/);
  assert.match(live,/closeAsr\(\)\s*submitTurn\(id,question,input.tag\)/);
  assert.match(svc,/setOneShotTurnHandler/);
  assert.match(svc,/DiveRuntime.armVoiceTask\(current.generation\)/);
  assert.match(svc,/DiveRuntime.runArmedVoiceTask\(question, planner, request.generation,\s*followUp = agentTag == tag \|\| taskFollowUp\)/);
  assert.match(svc,/DiveRuntime.cancelVoiceTask\(request.generation\)/);
  assert.match(svc,/NativeCognitivePlan.savedMode\(applicationContext\)/);
  assert.match(svc,/retainInConversation = false/);
  assert.match(live,/!answer.partial&&answer.retainInConversation/);
});

test("interrupted manual input parks microphone until explicit resume; ordinary voice adapter unchanged",()=>{
  assert.match(live,/val park=interrupted&&running.get\(\)/);
  assert.match(live,/mic=!park,oneShotPaused=park/);
  assert.match(live,/if\(reconnect&&!park&&running.get\(\)\)reconfigure/);
  assert.match(live,/fun resumeAfterOneShotInput\(\):Boolean/);
  assert.match(svc,/resumeVoiceConversation/);
  assert.match(live,/if\(transcript.isNotBlank\(\)\)submitTurn\(id,transcript\)/);
  assert.match(read(app+"VoiceContent.kt"),/live.setTurnHandler\{/);
  assert.match(live,/previousMode\?\.let \{ oldMode ->\s*runCatching \{ manager.clearCommunicationDevice\(\) \}/);
});
