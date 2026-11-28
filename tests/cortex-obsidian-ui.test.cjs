const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const s=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt','utf8');
const n=fs.readFileSync('android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraRuntimeService.kt','utf8');
test('Cortex uses bounded real terminal sessions and notification count',()=>{
 assert.match(s,/MAX_CORTEX_SESSIONS = 4/);
 assert.match(s,/val next = TerminalSession\(/);
 assert.match(s,/sessionTabs\.add\(tab\)/);
 assert.match(s,/closing\.terminal\.finishIfRunning\(\)/);
 assert.match(s,/updateTerminalCount\(activeCount\)/);
 assert.match(n,/\$terminalCount sesi aktif/);
});
test('Cortex retains native terminal and glass modal, samples real metrics',()=>{
 assert.match(s,/TerminalView\(ctx,null\)/);
 assert.match(s,/COMPLEX_UNIT_SP, 10f/);
 assert.match(s,/private fun CortexModal\(/);
 assert.doesNotMatch(s,/AlertDialog\(/);
 assert.match(s,/getElapsedCpuTime\(\)/);
 assert.match(s,/getMemoryInfo\(it\)/);
 assert.match(s,/android\.os\.StatFs/);
 assert.match(s,/vm\.exportDocument\(exportPath,it\)/);
});

test('Cortex dialogs have one dismiss affordance and session close remains explicit',()=>{
 assert.doesNotMatch(s,/CortexModalAction\("Close","close",onClose\)/);
 assert.match(s,/CortexModalAction\("Tamatkan sesi","close"\)/);
 assert.match(s,/private fun CortexSessionChip\(/);
 assert.match(s,/selectable\(selected=selected,role=Role.Tab/);
 assert.match(s,/key\(tab.id\)/);
});
test('Runtime strip reflects state and stops animation outside resumed UI',()=>{
 assert.match(s,/CortexRuntimeStrip\(status=vm.status,activeCount=vm.activeCount/);
 assert.match(s,/val live=activeCount>0 && status=="Ready"/);
 assert.match(s,/repeatOnLifecycle\(Lifecycle.State.RESUMED\)/);
 assert.match(s,/animate=dialog.isEmpty\(\) && browserRequest==null/);
 assert.doesNotMatch(s,/Text\(vm.detail,color=muted,fontSize=10.sp/);
});
