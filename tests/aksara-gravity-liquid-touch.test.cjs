const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
// Historical filename retained for the CI test inventory. These are removal guards.
const main='android-native/app/src/main/java/my/aksara/nativeapp/';
const read=file=>fs.readFileSync(main+file,'utf8');

test('retired effects are absent, including their GPU shaders and physics models',()=>{
 for(const file of ['ChatGravity','GravityWorld','GravityShake','LiquidTouch','LiquidModel','LiquidShaders','LiquidRenderer'])assert.equal(fs.existsSync(main+'feature/chat/'+file+'.kt'),false);
 assert.equal(fs.existsSync(main+'core/design/AksaraTilt.kt'),false);
 const screen=read('feature/chat/AksaraScreen.kt');
 assert.doesNotMatch(screen,/rememberChatGravity|LiquidTouchLayer|gravitySurface|gravityBubble|LocalChatExposed|LocalLiquidTouch/);
 assert.match(screen,/ChatWallpaper\(Modifier.fillMaxSize\(\).hazeSource\(workspaceBackdrop\)\)/);
});
test('removed settings cannot be enabled by saved preferences or backup restore',()=>{
 for(const file of ['core/design/AksaraAppearance.kt','feature/chat/AksaraCustomize.kt','feature/backup/BackupContent.kt'])
  assert.doesNotMatch(read(file),/liquid_touch|gravity_chat|liquidTouch|gravityChat|Liquid Touch|Gravity Chat/);
});
test('Fluidity pointer origin and Sara gaze remain, without decorative sensor or wallpaper observers',()=>{
 const origin=read('feature/chat/WorkspacePointerOrigin.kt');
 assert.match(origin,/PointerEventPass.Initial/);assert.doesNotMatch(origin,/consume\(/);
 assert.match(read('feature/chat/AksaraScreen.kt'),/workspacePointerOrigin\(\)/);
 assert.match(read('feature/sara/SaraFigure.kt'),/WorkspacePointerOrigin.at/);
 assert.match(read('feature/crypto/CryptoExperience.kt'),/WorkspacePointerOrigin.recent/);
});
test('Voice Personality selector removed without removing real voice, thinking mode or language controls',()=>{
 const voice=read('feature/voice/VoiceScreen.kt')+read('feature/voice/VoiceContent.kt');
 assert.doesNotMatch(voice,/restoreVoicePersonality|stylePicker|onStyle|voiceDialog=="style"|putString\("personality"/);
 for(const control of ['onVoice','onSpokenLanguage','onMode','onTalkHeld'])assert.ok(voice.includes(control));
});

test('phone QA rejects both retired Chat effects',()=>{
 const qa=fs.readFileSync('docs/PHYSICAL-QA.md','utf8');
 for(const [id,regression] of [[21,/riak air/i],[22,/bubble jatuh/i]]){
  const row=qa.split('\n').find(line=>line.startsWith('| '+id+' |'));
  assert.ok(row,'Missing physical check '+id);
  const [, , ,expected,failure]=row.split('|');
  assert.doesNotMatch(expected,regression);
  assert.match(failure,regression);
 }
});
