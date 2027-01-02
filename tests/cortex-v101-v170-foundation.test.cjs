const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const root='android-native/app/src/cortex/';
const kotlin=root+'java/my/aksara/nativeapp/core/linux/';
const read=name=>fs.readFileSync(name,'utf8');
const screen=require("./lib/ui-source.cjs").cortexWorkspace();
const probe=read(kotlin+'CortexPanelProbe.kt');
const controller=read(kotlin+'CortexNativeAgentController.kt');
const engine=require('./lib/cortex-engine-source.cjs').engineSource();
const panel=read(kotlin+'CortexNativeAgentPanel.kt');
const doctor=read(root+'assets/cortex-foundation/aksara-doctor');
function section(s,a,b){const i=s.indexOf(a),j=s.indexOf(b,i);assert.ok(i>=0&&j>i);return s.slice(i,j);}
test('dialog open auto loads; manual refresh and full inventory UI removed',()=>{
  const packages=section(screen,'internal fun CortexPackagesPanel','internal fun CortexGitHubPanel');
  const github=section(screen,'internal fun CortexGitHubPanel','internal fun CortexDoctorPanel');
  const doc=require("./lib/ui-source.cjs").cortexPart('CortexDoctorPanel');
  assert.match(packages,/LaunchedEffect\(runtime,resume\)/);
  assert.match(github,/LaunchedEffect\(runtime,resume\)/);
  assert.doesNotMatch(packages,/Full Inventory|Text\("Refresh"/);
  assert.doesNotMatch(github,/Refresh Status/);
  // Post-build #754: Doctor runs only when asked (one run covers compilers, packages and the network).
  assert.match(doc,/var request by remember \{ mutableIntStateOf\(0\) \}/);
  assert.match(doc,/CortexPanelProbe\.health\(context\)/);
  for(const label of ['Run Diagnostics','Dependency Inventory','Runtime Event Journal','Repair APT','Repair Workstation'])assert.ok(doc.includes(label),label);
  // One Run control; the Quick/Full mode and the separate full, network and functional buttons are retired.
  for(const retired of ['Diagnostic Mode','Quick','Full','Recover Agent Readiness','Run Full Diagnostics','Network Diagnostics','Functional Check','Self-Diagnostic','Clean Installer Cache','Uninstall Ubuntu'])assert.ok(!doc.includes(retired),retired);
  assert.ok(github.includes('Connect GitHub')&&github.includes('Trust Current Repository'));
});
test('health runs four categories of real checks, each bounded on its own; presence is never a pass',()=>{
  const health=section(doctor,'  --health)','    exit "$failed"\n    ;;');
  assert.deepEqual([...health.matchAll(/^    section '?([^'\n]+?)'?$/gm)].map(m=>m[1]),['Runtime','Development','Package Management','Network']);
  assert.deepEqual([...health.matchAll(/^    (?:else )?check '?([^'\s]+(?: [^'\s]+)*?)'? \d+ /gm)].map(m=>m[1]),['Native ELF Loader','PTY','Shell','GCC','Python','Node.js','dpkg','npm']);
  assert.match(health,/timeout --kill-after=5s "\$limit" bash \/usr\/local\/bin\/aksara-doctor-functional full "\$@"/);
  assert.match(health,/apt-get -o Debug::NoLocking=true -qq check/);
  // The database audit is its own line and never decides whether the functional package test runs.
  assert.match(health,/cortex_package_database \|\| failed=1\n\s+check dpkg 240 pkg/);
  assert.match(doctor,/cortex_package_database\(\)[\s\S]*?dpkg --audit/);
  assert.match(health,/cortex_network_probe \|\| failed=1/);
  assert.doesNotMatch(health,/cortex_agent_state|cortex_dependency_report|Agent Dependencies|mode=/);
  assert.doesNotMatch(probe,/QUICK_LOCAL|present \(not execution tested\)|\[FOUND\]/);
  assert.match(doctor,/\[MISSING\].*failed=1/);
});
test('Cortex header is clean: no selector, no resource indicators, no tabs',()=>{
  assert.doesNotMatch(screen,/CortexTriNode\(slot,health/);
  assert.doesNotMatch(screen,/CortexEngineSelector|CortexCompactMetrics/);
  assert.match(screen,/fun submitTask\(prompt:String,directory:String=""\):Boolean\{/);
  assert.match(screen,/val target=automaticRoute\(prompt\)\?:return false\n\s+if\(!requestNative\(target,"run",prompt\)\)return false/);
  assert.doesNotMatch(screen,/Text\("\$\{vm.activeCount\}\/3 Active"/);
  assert.doesNotMatch(screen,/SessionChip|selectableGroup\(\)/);
  assert.match(screen,/DashboardModule\("cortex-github","GitHub"/);
  assert.doesNotMatch(screen,/private fun CortexRepoBranch/);
});
test('elapsed duration comes from monotonic task clock; cards use observed artifacts',()=>{
  assert.match(controller,/val started=android.os.SystemClock.elapsedRealtime\(\)/);
  assert.match(controller,/durationMs=\(android.os.SystemClock.elapsedRealtime\(\)-started\)/);
  assert.match(panel,/s.artifacts.take\(3\)/);
  assert.match(panel,/previewArtifact=entry.relative/);
});

test('OpenCode credentials stay independent',()=>{
 const catalog=read(kotlin+'CortexAgentCredential.kt');
 assert.match(catalog,/fun ids\(slot:CortexSlot\):List<String> = if\(slot==CortexSlot.OPENCODE\)all.map\{it.id\} else emptyList\(\)/);
 // A key the app can hand to OpenCode is a key the project runner must keep out of its output.
 const redacted=read(root+'assets/cortex-foundation/aksara-workspace').match(/os\.environ\[name\] for name in \(([^)]*)\)/)[1];
 const variables=[...catalog.matchAll(/CortexKeyProvider\("[a-z]+","[^"]+","([A-Z_]+)"/g)].map(m=>m[1]);
 assert.equal(variables.length,5);
 for(const name of variables)assert.ok(redacted.includes('"'+name+'"'),name);
 assert.match(panel,/if\(providerSetup\)/);
 assert.match(panel,/AksaraGlassModal\(onClose=\{providerMenu=false\}/);
 assert.match(panel,/CortexAgentProviders.defaultModel\(slot,id\)/);
});
test('PNPM bundled tarball is checked and offline repair is tested',()=>{
 const build=read('android-native/scripts/build-cortex-workstation.sh');
 const runtime=read(kotlin+'CortexPreviewRuntime.kt');
 const smoke=read(root+'assets/cortex-foundation/aksara-workstation');
 const workflow=read('.github/workflows/aksara-cortex-preview.yml');
 assert.match(build,/pnpm_version=10\.34\.7/);
 assert.match(build,/test "\$actual" = "\$pnpm_integrity"/);
 assert.match(build,/PNPM repair: attempting bundled package/);
 assert.match(runtime,/stagePnpmRepair/);
 assert.match(runtime,/pnpmSha256/);
 assert.match(smoke,/npm --cache "\$cache" --offline install/);
 assert.match(workflow,/assets\/pnpm-10\.34\.7\.tgz/);
});
test('engineering tabs reuse one placement and System Monitor stays in Settings',()=>{
 assert.match(controller,/place\(state\(it\),null\)==place\(old,req\)/);
 assert.match(controller,/fun place\(s:CortexNativeState,r:CortexNativeRequest\?\)/);
 assert.doesNotMatch(screen,/CortexCompactMetrics/);
 const settings=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraSettings.kt");
 assert.match(settings,/AksaraSettingsRow\("System Monitor","system-monitor",\{expanded="System Monitor"\}/);
 assert.match(settings,/CortexMonitorSettings\(CortexSessionOwner\.peek\(\)\)/);
 assert.match(screen,/CortexMonitor\(vm\?\.activeCount \?: 0,MAX_CORTEX_SESSIONS/);
});

test('simple settings and storage icon keep advanced functionality opt-in',()=>{
 const c=read(kotlin+'CortexAgentCredential.kt');
 assert.match(c,/openrouter\/openrouter\/free/);
 assert.match(panel,/Change Model \(Optional\)/);
 assert.match(panel,/Advanced Settings/);
 assert.match(screen,/DashboardModule\("cortex-storage","Storage"/);
 assert.doesNotMatch(screen,/private fun CortexFolderIcon/);
});
test('native queue persists before admission and never replays an interrupted task',()=>{
 const queue=read(kotlin+'CortexNativeQueue.kt');
 const history=read(kotlin+'CortexAgentHistory.kt');
 assert.match(queue,/if\(it.state=="Running"\)it.copy\(state="Interrupted"\)/);
 assert.match(queue,/indexOfFirst\{it.state=="Queued"\}/);
 assert.match(controller,/q=q.mark\(current,"Running"\)\s+persistQueue\(slot,q\)/);
 assert.match(controller,/receipt.await\(\)/);
 assert.match(controller,/if\(!success\)break/);
 assert.match(history,/cipher.updateAAD\(\("queue:"\+slot.name\)/);
 assert.match(history,/put\("durationMs",row.durationMs\)/);
 assert.match(panel,/Continue Remaining/);
});
test('the offline audit is scoped and a repair excludes a running agent',()=>{
  assert.match(doctor,/--skill-audit/);
 assert.match(doctor,/Shell heredoc/);
 assert.match(doctor,/--repair-workstation/);
 assert.match(doctor,/session-opencode.lock.*aksara-workstation --runtime/);
});

test('locked signature terminal is installed and parsed as Bash',()=>{
 const runtime=read(kotlin+'CortexPreviewRuntime.kt');
 const script=root+'assets/cortex-foundation/aksara-signature-terminal';
 const rc=read(script);
 assert.match(runtime,/"aksara-signature-terminal"/);
 assert.match(screen,/"--rcfile", "\/usr\/local\/bin\/aksara-signature-terminal", "-i"/);
 for(const label of ['Aksara Linux • Cortex Engine Terminal','Native ELF Loader','Android Sandbox','uname -r','uname -m','git symbolic-ref','CORTEX_PROMPT_EXIT'])assert.ok(rc.includes(label));
 assert.doesNotMatch(rc,/Developer Workstation Environment|PTY Ready|Rootless|PRoot-free/);
 // Bash paints a paste in inverse video unless told not to, and the terminal then fills the wrapped rows with it.
 assert.match(rc,/^bind 'set enable-active-region off'/m);
 const result=require('node:child_process').spawnSync('bash',['-n',script],{encoding:'utf8'});
 assert.equal(result.status,0,result.stderr);
 // Run the prompt hook itself: the report has to name the shell's own PATH for the composer.
 const fs=require('node:fs'),path=require('node:path'),dir=fs.mkdtempSync(path.join(require('node:os').tmpdir(),'cortex-shell-'));
 try{
  fs.mkdirSync(path.join(dir,'tmp'));
  const run=require('node:child_process').spawnSync('bash',['--noprofile','--norc','-c','. "$1" >/dev/null 2>&1; PATH=/home/x/.local/bin:$PATH; alias zz=ls; _cortex_prompt','aksara',path.resolve(script)],
   {encoding:'utf8',cwd:dir,env:{PATH:process.env.PATH,HOME:dir,CORTEX_ROOT:dir}});
  const report=fs.readFileSync(path.join(dir,'tmp/aksara-shell-state'),'utf8').split('\n');
  assert.equal(report[0],'idle',run.stderr);
  assert.match(report.slice(1,6).join('\n'),/^pid:\d+\nexit:\d+\njobs:\d+\ncwd:.*\npath:\/home\/x\/\.local\/bin:/);
  assert.ok(report.includes('zz'));
 }finally{fs.rmSync(dir,{recursive:true,force:true})}
});
test('provider online requires successful inference; storage order and CPU are live',()=>{
 assert.match(controller,/inferenceOnline\[slot\]=result\.exit==0/);
 assert.match(screen,/nativeAgents.isOnline\(slot\) -> "Online"/);
 assert.match(screen,/"cortex-github"[\s\S]*"cortex-doctor"[\s\S]*"cortex-packages"[\s\S]*"cortex-storage"/);
 const storage=section(screen,'internal fun CortexStorageBrowser','internal data class CortexStorageSnapshot');
 assert.doesNotMatch(storage,/Text\("Refresh"/);
 assert.match(storage,/LaunchedEffect\(folder,resume,vm\.storageRevision\)/);
 const labels=['Import','Export','Download'].map(label=>storage.search(new RegExp('Text\\((?:uiLabel\\()?"'+label+'"')));
 assert.ok(labels.every(i=>i>=0)&&labels[0]<labels[1]&&labels[1]<labels[2]);
 assert.match(screen,/Process.getElapsedCpuTime\(\)/);
 assert.doesNotMatch(screen,/Text\("CPU aplikasi Aksara sahaja/);
});

test('Cortex Agent Chat uses aligned bubbles for current and saved turns',()=>{
 const bubble=section(panel,'internal fun CortexAgentBubble','internal fun AgentButton');
 assert.match(bubble,/if\(fromUser\)\(LocalAksaraAccount\.current\?\.name\?:"Developer"\) else cortexEngineName\(slot\)/);
 // Replies are labelled with the engine that produced them; the model's own self-description is not rewritten.
 assert.match(panel,/internal fun cortexEngineName\(slot:CortexSlot\)=when\(slot\)\{CortexSlot\.MAIN->"SSH Terminal";CortexSlot\.OPENCODE->"opencode"\}/);
 assert.doesNotMatch(panel,/Big Pickle|big-pickle"\s*->|replace\([^)]*Big Pickle/i);
 assert.match(bubble,/LocalAccountAvatar\(Modifier.size\(13.dp\)\)/);
 assert.match(bubble,/horizontalAlignment=Alignment.Start/);
 assert.match(bubble,/if\(fromUser\)Alignment.CenterEnd else Alignment.CenterStart/);
 assert.match(bubble,/bubbleTint=AksaraUnifiedGlass\.chatBubble/);
 assert.match(panel,/agentEdge get\(\)=AksaraUnifiedGlass\.edge/);
 assert.match(bubble,/radius=22\.dp/);
 assert.doesNotMatch(bubble,/\.border\([^\n]*bubbleShape/);
 assert.match(bubble,/else AgentMarkdown\(value.take\(100000\)\)/);
 assert.match(panel,/CortexAgentBubble\(slot,turn.prompt,fromUser=true,onMenu=\{menu\(/);
 assert.match(panel,/CortexAgentBubble\(slot,turn.answer,fromUser=false,status=turn.status,onMenu=\{menu\(/);
 assert.match(panel,/CortexAgentBubble\(slot,s.prompt,fromUser=true,onMenu=\{menu\(/);
 assert.match(panel,/CortexAgentBubble\(slot,s.answer,fromUser=false/);
 assert.doesNotMatch(panel,/Text\("❯ User"/);
 const header=section(panel,'AksaraText(cortexEngineName(slot)','if(busy&&s.operation!="install"){');
 assert.match(panel,/AgentLine\(uiLabel\("Engine","Engine"\),cortexEngineName\(slot\)\)/);
 assert.match(header,/IconButton\(onClick=/);
 assert.ok(header.indexOf('Text(cortexEngineName(slot)')<header.indexOf('IconButton(onClick='));
 assert.doesNotMatch(header,/Agentic Coding Agent|Autonomous Intelligence Agent|CortexAgentOrbit/);
 assert.doesNotMatch(panel,/AgentLine\("(Last Operation|Duration|Exit Code)"/);
 assert.match(panel,/s\.exit\?\.let\{uiLabel\("engine exit \$it"/);
 assert.match(panel,/scroll.scrollTo\(next\)/);
});

test('Cortex persists recovery metadata before dispatch and treats post-dispatch failures as uncertain',()=>{
  const launch=section(controller,'var executionDispatched=false','val result=CortexNativeAgentEngine.execute');
  const receipt=launch.indexOf('CortexSessionCheckpoint.encode(state(slot),true)');
  const persisted=launch.indexOf('checkpoints.edit().putString(slot.name,dispatchCheckpoint).commit()');
  const dispatched=launch.indexOf('executionDispatched=true');
  assert.ok(receipt>=0&&persisted>receipt&&dispatched>persisted);
  assert.match(launch,/check\(withContext\(Dispatchers.IO\)/);
  assert.match(launch,/ensureActive\(\)\s*executionDispatched=true/);
  assert.match(controller,/val failureStatus=if\(executionDispatched\)"Outcome Unknown" else "Failed"/);
  assert.match(controller,/CortexNativeTurn\(old.workspace,req.prompt,s.answer,failureStatus,/);
  const checkpoint=read(kotlin+'CortexSessionCheckpoint.kt');
  assert.match(checkpoint,/fun needsRecovery\(status:String\).*"Outcome Unknown"/);
  assert.doesNotMatch(checkpoint,/put\("(prompt|answer|logs|credential|pending)"/);
});

test('Engineering inspector checks bounded LSP and GDB MI evidence and preserves other capability boundaries',()=>{
  const inspection=section(engine,'"engineering","workspace-diagnostics","workspace-symbols"->','"skill-audit"->');
  for(const token of ['"python3","-I","-c"','TemporaryDirectory','--enable-config=false','request("initialize"','select.select','262144','"capabilities"','proc.kill()','Other LSP servers: presence only; debugger attach not verified.'])assert.ok(inspection.includes(token),token);
  assert.match(inspection,/deadline = time\.monotonic\(\) \+ 4/);
  assert.match(inspection,/Initialize response verified/);
  for(const token of ['textDocument/didOpen','textDocument/publishDiagnostics','missing_aksara_symbol','synthetic diagnostics verified'])assert.ok(inspection.includes(token),token);
  assert.match(engine,/val supervised=if\(kind=="engineering"\)listOf\("python3","\/usr\/local\/bin\/aksara-supervisor\.py"\)\+command/);
  for(const token of ['"gopls", ["serve"]','"rust-analyzer", []','"typescript-language-server", ["--stdio"]','"pyright-langserver", ["--stdio"]','"--interpreter=mi2"','1-gdb-version','1^done','MI version response verified'])assert.ok(inspection.includes(token),token);
  assert.match(engine,/kind in setOf\("engineering",[^)]*\)\)45000L/);
  assert.match(panel,/AksaraSemanticColour\.status\(s\.status\)/);
});

test('Automatic Code composer and dispatch use identical route eligibility',()=>{
  const route=section(screen,'private fun automaticRoute','internal fun sshReady');
  assert.match(route,/nativeAgents\.queueRunning\(slot\)\|\|nativeAgents\.state\(slot\)\.pending!=null\)return null/);
  assert.match(route,/return slot\.takeIf\(::readyForNativeRun\)/);
  assert.match(route,/if\(automaticEngineering\)return automaticRoute\(prompt\)!=null/);
  assert.match(route,/val target=automaticRoute\(prompt\)\?:return false/);
  assert.match(screen,/if\(nativeSelected\) vm\.canRequestEngineering\(input\)/);
});

test('Workspace diagnostics are bounded and debugger processes use the workspace supervisor',()=>{
 assert.match(engine,/os\.fwalk\("\.", follow_symlinks=False\)/);
 assert.match(engine,/os\.O_NOFOLLOW\|os\.O_NONBLOCK/);
 assert.match(engine,/scanned>512/);
 assert.match(engine,/count>=4/);
 assert.match(engine,/--compile-commands-dir=/);
 assert.match(engine,/Debugger target: Breakpoint and expression verified; step and normal exit verified/);
 assert.ok(engine.includes('"-ex","next","-ex","print value","-ex","continue"'));
 assert.ok(engine.includes("exited normally"));
 assert.ok(!engine.includes('"print 6*7"'));
 assert.match(engine,/Owned synthetic executable only; no attach/);
 assert.match(panel,/controller\.inspect\(slot,"workspace-diagnostics"\)/);
 assert.match(panel,/controller\.inspect\(slot,"debugger-target"\)/);
 assert.match(engine,/setOf\("workspace-diagnostics","workspace-symbols","debugger-target","debugger-source"\)\)listOf\("python3","\/usr\/local\/bin\/aksara-supervisor\.py","--workspace",folder\.absolutePath,"--"\)/);
});


test('Embedded workspace diagnostics execute against real clangd when available',t=>{
  const {spawnSync}=require('node:child_process');
  const os=require('node:os'),path=require('node:path');
  if(spawnSync('clangd',['--version'],{encoding:'utf8',timeout:5000}).status!==0){t.skip('clangd unavailable on host');return;}
  const start=engine.indexOf('            "engineering","workspace-diagnostics","workspace-symbols"->listOf("python3","-I","-c","""');
  assert.ok(start>=0);
  const bodyStart=engine.indexOf('"""',start)+3,bodyEnd=engine.indexOf('""".trimIndent(),kind,',bodyStart);
  assert.ok(bodyEnd>bodyStart);
  const script=engine.slice(bodyStart,bodyEnd).split('\n').map(l=>l.replace(/^ {16}/,'')).join('\n').trim();
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-lsp-fixture-'));
  try{
    fs.writeFileSync(path.join(tmp,'broken.cpp'),'int main(){return missing_aksara_symbol;}\n');
    fs.writeFileSync(path.join(tmp,'valid.cpp'),'int main(){return 0;}\n');
    fs.symlinkSync(path.join(tmp,'broken.cpp'),path.join(tmp,'ignore.cpp'));
    const result=spawnSync('python3',['-I','-c',script,'workspace-diagnostics'],{cwd:tmp,encoding:'utf8',timeout:40000,maxBuffer:128*1024});
    assert.equal(result.status,0,result.stderr);
    assert.match(result.stdout,/broken\.cpp: 1 errors, 0 warnings/);
    assert.match(result.stdout,/valid\.cpp: 0 errors, 0 warnings/);
    assert.doesNotMatch(result.stdout,/ignore\.cpp:/);
    const symbols=spawnSync("python3",["-I","-c",script,"workspace-symbols"],{cwd:tmp,encoding:"utf8",timeout:40000,maxBuffer:128*1024});
    assert.equal(symbols.status,0,symbols.stderr);
    assert.match(symbols.stdout,/valid\.cpp: Symbols:.*main @ 1/);
    assert.doesNotMatch(symbols.stdout,/ignore\.cpp:/);
  }finally{fs.rmSync(tmp,{recursive:true,force:true});}
});

test('Workspace LSP routes Python through the existing bounded document protocol',t=>{
  const {spawnSync}=require('node:child_process');
  const os=require('node:os'),path=require('node:path');
  if(process.platform==='win32'||spawnSync('python3',['--version']).status!==0){t.skip('POSIX Python host required');return;}
  const start=engine.indexOf('            "engineering","workspace-diagnostics","workspace-symbols"->listOf("python3","-I","-c","""');
  assert.ok(start>=0);
  const bodyStart=engine.indexOf('"""',start)+3,bodyEnd=engine.indexOf('""".trimIndent(),kind,',bodyStart);
  const script=engine.slice(bodyStart,bodyEnd).split('\n').map(l=>l.replace(/^ {16}/,'')).join('\n').trim();
  const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-lsp-python-'));
  try{
    const bin=path.join(tmp,'bin'),work=path.join(tmp,'workspace');fs.mkdirSync(bin);fs.mkdirSync(work);
    const fake=path.join(bin,'pyright-langserver');
    fs.writeFileSync(fake,`#!/usr/bin/env python3
import json,sys
def receive():
    h=sys.stdin.buffer.readline()
    if not h: raise EOFError()
    n=int(h.split(b":",1)[1])
    assert sys.stdin.buffer.readline()==b"\\r\\n"
    return json.loads(sys.stdin.buffer.read(n))
def send(row):
    data=json.dumps(row).encode()
    sys.stdout.buffer.write(("Content-Length: %d\\r\\n\\r\\n"%len(data)).encode()+data)
    sys.stdout.buffer.flush()
init=receive()
assert init["method"]=="initialize"
send({"jsonrpc":"2.0","id":1,"result":{"capabilities":{"documentSymbolProvider":True,"hoverProvider":True,"completionProvider":{},"definitionProvider":True}}})
assert receive()["method"]=="initialized"
doc=receive()["params"]["textDocument"]
assert doc["languageId"]=="python" and doc["text"]=="def hello(): pass\\n"
send({"jsonrpc":"2.0","id":99,"method":"workspace/applyEdit","params":{}})
msg=receive()
if msg.get("method") in ("textDocument/hover","textDocument/completion","textDocument/definition"):
    assert receive()["error"]["code"]==-32601
    assert msg["params"]["position"]=={"line":0,"character":4}
    method=msg["method"]
    value={"contents":"hello info"} if method.endswith("hover") else {"items":[{"label":"hello"}]} if method.endswith("completion") else {"uri":doc["uri"],"range":{"start":{"line":0,"character":4}}}
    send({"jsonrpc":"2.0","id":2,"result":value})
elif msg.get("method")=="textDocument/documentSymbol":
    assert receive()["error"]["code"]==-32601
    send({"jsonrpc":"2.0","id":2,"result":[{"name":"hello","range":{"start":{"line":0}}}]})
else:
    assert msg["error"]["code"]==-32601
    send({"jsonrpc":"2.0","method":"textDocument/publishDiagnostics","params":{"uri":doc["uri"],"diagnostics":[]}})
`,{mode:0o755});
    fs.writeFileSync(path.join(work,'example.py'),'def hello(): pass\n');
    const env={...process.env,PATH:bin+path.delimiter+process.env.PATH};
    for(const [kind,pattern] of [['workspace-diagnostics',/example\.py: 0 errors, 0 warnings/],['workspace-symbols',/example\.py: Symbols:.*hello @ 1/]]){
      const result=spawnSync('python3',['-I','-c',script,kind],{cwd:work,env,encoding:'utf8',timeout:15000});
      assert.equal(result.status,0,result.stderr);assert.match(result.stdout,pattern);
      const buffer=spawnSync('python3',['-I','-c',script,kind,'buffer'],{cwd:work,env,encoding:'utf8',timeout:15000,input:JSON.stringify({suffix:'.py',text:'def hello(): pass\n'})});
      assert.equal(buffer.status,0,buffer.stderr);assert.match(buffer.stdout,kind==='workspace-symbols'?/Editor buffer: Symbols:.*hello @ 1/:/Editor buffer: 0 errors, 0 warnings/);
    }
    for(const [query,pattern] of [["hover",/Hover: hello info/],["completion",/Completion: hello/],["definition",/Definition: line 1, column 5/]]){
      const buffer=spawnSync('python3',['-I','-c',script,'workspace-symbols','buffer'],{cwd:work,env,encoding:'utf8',timeout:15000,input:JSON.stringify({suffix:'.py',text:'def hello(): pass\n',query,position:{line:0,character:4}})});
      assert.equal(buffer.status,0,buffer.stderr);assert.match(buffer.stdout,pattern);
    }
  }finally{fs.rmSync(tmp,{recursive:true,force:true});}
});

test('Source editor checks unsaved buffers through the existing inspector',()=>{
 const artifact=read(kotlin+'CortexArtifacts.kt');
 assert.ok(artifact.includes('vm.nativeAgents.inspect(slot,kind,ext to snapshot)'));
 assert.ok(artifact.includes('inspectedDraft!=draft'));
 assert.ok(artifact.includes('CortexArtifacts.sourceOffset(draft,line,column)'));
 assert.ok(artifact.includes('TextRange(offset)'));
 assert.ok(!artifact.includes('0xFFDFC18B'));
 assert.ok(!artifact.includes('AksaraUnifiedGlass.accent'));
 assert.ok(!artifact.includes('AksaraUnifiedGlass.highlightInk'));
 assert.ok(artifact.includes('Save Copy creates a separate revision. Save Original requires confirmation and unchanged source.'));
 assert.ok(artifact.includes('check(LinuxPublishOnce.publish(temp,target))'));
 assert.ok(engine.includes('sys.stdin.buffer.read(400001)'));
 assert.ok(engine.includes('sourceSnapshot.second.toByteArray(Charsets.UTF_8).size<=65536'));
 assert.ok(controller.includes('CortexNativeAgentEngine.inspect(app,id(slot),folder,kind,sourceSnapshot,cursorQuery,interaction,writeTarget)'));
});

test('User-selected C or C++ debugger uses owned snapshot and explicit approval',()=>{
 const artifact=read(kotlin+'CortexArtifacts.kt');
 assert.ok(artifact.includes('Confirm Debug'));
 assert.ok(artifact.includes('Triple(if(attachMode)"attach" else "breakpoint",line,0)'));
 assert.ok(engine.includes('"debugger-source"->listOf'));
 assert.ok(engine.includes('-stack-list-variables --simple-values'));
 assert.ok(engine.includes('-exec-next'));
 assert.ok(engine.includes('breakpoint-hit'));
 assert.ok(engine.includes('target will be terminated, not continued'));
});

test('Debugger source MI requires matching breakpoint, locals and source step',t=>{
 const {spawnSync}=require('node:child_process'),os=require('node:os'),path=require('node:path');
 if(process.platform==='win32'||spawnSync('python3',['--version']).status!==0){t.skip('POSIX host required');return;}
 const start=engine.indexOf('            "debugger-source"->listOf("python3","-I","-c","""');
 const bodyStart=engine.indexOf('"""',start)+3,bodyEnd=engine.indexOf('""".trimIndent())',bodyStart);
 assert.ok(start>=0&&bodyEnd>bodyStart);
 const script=engine.slice(bodyStart,bodyEnd).split('\n').map(line=>line.replace(/^ {16}/,'')).join('\n').trim();
 const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-debug-mi-'));
 try{
   fs.writeFileSync(path.join(tmp,'cc'),'#!/bin/sh\nexit 0\n',{mode:0o755});
   fs.writeFileSync(path.join(tmp,'gdb'),[
    '#!/usr/bin/env python3',
    'import os,re,sys',
    'for raw in sys.stdin:',
    '    token,cmd=re.match(r"(\\d+)(.*)",raw.strip()).groups()',
    '    if cmd.startswith("-break-insert"):',
    '        line="3" if os.environ.get("RELOCATE")=="1" else "2"',
    '        print(token+\'^done,bkpt={number="1",line="\'+line+\'"}\',flush=True)',
    '    elif cmd=="-exec-run":',
    '        print(token+"^running",flush=True)',
    '        print(\'*stopped,reason="breakpoint-hit",bkptno="1",frame={line="2"}\',flush=True)',
    '    elif cmd in ("-exec-next","-exec-step","-exec-finish"):',
    '        print(token+"^running",flush=True)',
    '        print(\'*stopped,reason="end-stepping-range",frame={line="3"}\',flush=True)',
    '    elif cmd=="-exec-continue":',
    '        print(token+"^running",flush=True)',
    '        print(\'*stopped,reason="exited-normally"\',flush=True)',
    '    elif cmd.startswith("-stack-list-frames"):',
    '        print(token+\'^done,stack=[frame={level="0"}]\',flush=True)',
    '    elif cmd.startswith("-stack-list-variables"):',
    '        print(token+\'^done,variables=[{name="value",value="42"}]\',flush=True)',
    '    elif cmd=="-gdb-exit":',
    '        break',
    '    else: print(token+"^done",flush=True)',
   ].join('\n')+'\n',{mode:0o755});
   const env={...process.env,PATH:tmp+path.delimiter+process.env.PATH};
   const input=JSON.stringify({suffix:'.c',text:'int main(){\nint value=42;\nreturn value;\n}',query:'breakpoint',position:{line:1,character:0}});
   const run=extra=>spawnSync('python3',['-I','-c',script],{cwd:tmp,env:{...env,...extra},input,encoding:'utf8',timeout:10000});
   const good=run({});assert.equal(good.status,0,good.stderr);assert.match(good.stdout,/Breakpoint, locals and step verified/);
   const moved=run({RELOCATE:'1'});assert.equal(moved.status,0,moved.stderr);assert.match(moved.stdout,/Breakpoint relocated/);assert.doesNotMatch(moved.stdout,/locals and step verified/);
   const actions=['next','step','finish','locals','backtrace','continue'];
   const requests=[JSON.parse(input),...actions.map((action,i)=>({seq:i+1,action}))].map(x=>JSON.stringify(x)).join('\n')+'\n';
   const interactive=spawnSync('python3',['-I','-c',script,'session'],{cwd:tmp,env,input:requests,encoding:'utf8',timeout:15000});
   assert.equal(interactive.status,0,interactive.stderr);
   const events=interactive.stdout.split('\n').filter(x=>x.startsWith('@AKSARA_INSPECT:')).map(x=>JSON.parse(x.slice('@AKSARA_INSPECT:'.length)));
   assert.deepEqual(events.map(x=>x.seq),[0,1,2,3,4,5,6]);
   assert.ok(events.slice(0,-1).every(x=>x.state==='ready'));
   assert.match(events[5].rows[0],/Stack:/);assert.match(events[6].rows[0],/Target exit:/);assert.equal(events[6].state,'closed');
   const bad=spawnSync('python3',['-I','-c',script,'session'],{cwd:tmp,env,input:input+'\n'+JSON.stringify({seq:2,action:'next'})+'\n',encoding:'utf8',timeout:15000});
   assert.equal(bad.status,0,bad.stderr);assert.match(bad.stdout,/Debugger request sequence/);

 }finally{fs.rmSync(tmp,{recursive:true,force:true});}
});

test('Paid cloud media records uncertainty before its sole POST and does not replay',()=>{
 const root='android-native/app/src/main/java/my/aksara/nativeapp/';
 const wire=read(root+'core/network/PersonalMediaWire.kt');
 const session=read(root+'core/network/PersonalInferenceSession.kt');
 const api=read(root+'core/network/ChatApi.kt');
 const artifact=read(root+'feature/chat/PersonalMediaArtifact.kt');
 const core=read(root+'feature/chat/AutonomousCore.kt');
 assert.ok(wire.indexOf('beforePost()')<wire.indexOf('var data=send(initial)'));
 assert.ok(wire.includes('val initial=request(task,key,image,audioInput)'));
 const generate=wire.slice(wire.indexOf('suspend fun generate('),wire.indexOf('suspend fun recover('));
 assert.ok(generate.indexOf('beforePost()')>=0);
 assert.ok(generate.indexOf('beforePost()')<generate.indexOf('sendRouterMusic(initial)'));
 assert.ok(generate.indexOf('beforePost()')<generate.indexOf('sendBinary(initial)'));
 assert.ok(generate.indexOf('beforePost()')<generate.indexOf('var data=send(initial)'));
 assert.equal(generate.split('beforePost()').length-1,1);
 assert.ok(session.includes('PersonalMediaWire.generate(task,key,beforePost,onReceipt,image,audioInput,videoTarget)'));
 assert.ok(api.includes('personal.generateMedia(task,beforePost,onReceipt,image,audioInput,videoTarget)'));
 assert.ok(artifact.includes('api.generatePersonalMedia(task,beforePost,onReceipt,image,audioInput,target)'));
 assert.ok(artifact.includes('val result=if(recovery!=null)api.recoverPersonalMedia(task,recovery,target,onReceipt)'));
 const paid=core.slice(core.indexOf('planned.personalMedia?.let'),core.indexOf('val resumeId=planned.objective'));
 assert.ok(paid.includes('AutonomousJournal.write(context,id,"unknown",null)'));
 assert.ok(paid.indexOf('AutonomousJournal.write(context,id,"unknown",null)')<paid.indexOf('dispatched.set(true)'));
 assert.ok(paid.includes('throw AgentOutcomeUnverified("Paid media outcome unknown.'));
});

test('Persistent engineering sessions retain the existing controller and workspace supervisor',()=>{
 const artifact=read(kotlin+'CortexArtifacts.kt');
 assert.ok(engine.includes('internal class CortexInspectorSession'));
 assert.ok(engine.includes('textDocument/didChange'));
 assert.ok(engine.includes('params.get("version")==version'));
 assert.ok(engine.includes('workspaceFolders'));
 assert.ok(engine.includes('session_input()'));
 assert.ok(engine.includes('for expected in range(1,33)'));
 assert.ok(engine.includes('-exec-finish'));
 assert.ok(engine.includes('-stack-list-frames 0 15'));
 assert.ok(artifact.includes('Project LSP'));
 assert.ok(artifact.includes('DisposableEffect(liveSession)'));
 assert.ok(artifact.includes('interaction=owned'));
 assert.ok(artifact.includes('owned.send(action,draft,line,column)'));
});

test('Persistent real clangd uses project root, document versions and cross-file definition',t=>{
 const {spawnSync}=require('node:child_process'),os=require('node:os'),path=require('node:path');
 if(spawnSync('clangd',['--version'],{encoding:'utf8',timeout:5000}).status!==0){t.skip('clangd unavailable');return;}
 const start=engine.indexOf('            "engineering","workspace-diagnostics","workspace-symbols"->listOf("python3","-I","-c","""');
 const bodyStart=engine.indexOf('"""',start)+3,bodyEnd=engine.indexOf('""".trimIndent(),kind,',bodyStart);
 const script=engine.slice(bodyStart,bodyEnd).split('\n').map(line=>line.replace(/^ {16}/,'')).join('\n').trim();
 const root=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-project-lsp-'));
 try{
   const source='#include "value.h"\nint main(){return value();}\n';
   fs.writeFileSync(path.join(root,'value.h'),'inline int value(){return 42;}\n');
   fs.writeFileSync(path.join(root,'main.cpp'),source);
   fs.symlinkSync(path.join(root,'main.cpp'),path.join(root,'ignored.cpp'));
   const initial={suffix:'.cpp',text:source,projectFile:'main.cpp'};
   const requests=[['diagnostics',source,0,0],['definition',source,1,19],['symbols',source,0,0],['diagnostics',source.replace('return value()','return missing_aksara_symbol'),0,0],['hover',source,1,19],['close',source,0,0]];
   function run(rows){
     const input=rows.map(x=>JSON.stringify(x)).join('\n')+'\n';
     const result=spawnSync('python3',['-I','-c',script,'workspace-symbols','buffer','session'],{cwd:root,input,encoding:'utf8',timeout:55000});
     assert.equal(result.status,0,result.stderr);
     return result.stdout.split('\n').filter(line=>line.startsWith('@AKSARA_INSPECT:')).map(line=>JSON.parse(line.slice("@AKSARA_INSPECT:".length)));
   }
   const events=run([initial,...requests.map(([action,text,line,character],i)=>({seq:i+1,action,text,line,character}))]);
   assert.deepEqual(events.map(x=>x.seq),[0,1,2,3,4,5,6]);
   assert.match(events[1].rows[0],/0 errors, 0 warnings/);
   assert.match(events[2].rows[0],/value\.h:1:/);
   assert.match(events[3].rows[0],/main @ 2/);
   assert.match(events[4].rows[0],/1 errors, 0 warnings/);
   assert.match(events[5].rows[0],/Hover:/);
   assert.equal(events[6].state,'closed');
   assert.equal(fs.readFileSync(path.join(root,'main.cpp'),'utf8'),source);
   const symlink=run([{...initial,projectFile:'ignored.cpp'}]);
   assert.equal(symlink[0].state,'closed');assert.match(symlink[0].rows[0],/not a regular workspace member/);
 }finally{fs.rmSync(root,{recursive:true,force:true});}
});

test('Paid video recovery is bound to a private receipt and read-only GET',()=>{
 const root='android-native/app/src/main/java/my/aksara/nativeapp/';
 const wire=read(root+'core/network/PersonalMediaWire.kt');
 const core=read(root+'feature/chat/AutonomousCore.kt');
 const artifact=read(root+'feature/chat/PersonalMediaArtifact.kt');
 const recover=wire.slice(wire.indexOf('suspend fun recover('),wire.indexOf('internal fun decode('));
 assert.match(recover,/MessageDigest\.isEqual/);
 assert.match(recover,/send\(poll\(receipt\.operation,key\)\)/);
 assert.match(recover,/data\.optString\("id"\)==receipt\.operation/);
 assert.doesNotMatch(recover,/send\(request|\.post\(/);
 assert.ok(wire.includes('require(task.recoveryId==null)'));
 assert.ok(core.includes('AutonomousJournal.recordVideoReceipt(context,id,receipt)'));
 assert.ok(core.includes('AutonomousJournal.videoReceipt(context,original)'));
 assert.ok(core.includes('markVideoRecovered(context,original,id)'));
 assert.ok(artifact.includes('api.recoverPersonalMedia(task,recovery,target,onReceipt)'));
});
test('Both engineering routes expose scoped workspace skills without claiming execution',()=>{
 assert.ok(panel.includes('controller.inspect(slot,"workspace-skills")'));
 assert.ok(panel.includes('controller.inspect(slot,"project-skills",project=request)'));
 const skills=section(engine,'"workspace-skills","project-skills"->','"project-files","project-read"->');
 assert.ok(skills.includes('directory.resolve() == directory'));
 assert.ok(skills.includes('Discovery does not establish loading or execution'));
 assert.ok(skills.includes('remaining = 5000'));
 assert.ok(skills.includes('child.is_dir(follow_symlinks=False)'));
});

test('Attach is limited to a verified owned executable and never a user supplied PID',()=>{
 const artifact=read(kotlin+'CortexArtifacts.kt');
 const dbg=section(engine,'"debugger-source"->','"debugger-target"->');
 assert.ok(artifact.includes('Attach to Owned Run'));
 assert.ok(dbg.includes('attached=subprocess.Popen([str(target)]'));
 assert.ok(dbg.includes('child.poll() is not None'));
 assert.ok(dbg.includes('int(fields[1])!=os.getpid()'));
 assert.ok(dbg.includes('exe!=target.resolve(strict=True)'));
 assert.ok(dbg.includes('reported_pid!=attached.pid or identity(attached)!=attached_identity'));
 assert.ok(dbg.includes('command("-target-attach "+str(attached.pid)'));
 assert.ok(dbg.includes('attached.terminate()'));
 assert.doesNotMatch(dbg,/row\.get\("pid"\)|PR_SET_PTRACER|ptrace_scope/);
});

test('Owned attach rejects foreign MI identity and cleans up a live owned process',t=>{
 const {spawnSync}=require('node:child_process'),os=require('node:os'),path=require('node:path');
 if(process.platform!=='linux'||spawnSync('cc',['--version']).status!==0||spawnSync('python3',['--version']).status!==0){t.skip('Linux, cc and Python required');return;}
 const start=engine.indexOf('            "debugger-source"->listOf("python3","-I","-c","""');
 const bodyStart=engine.indexOf('"""',start)+3,bodyEnd=engine.indexOf('""".trimIndent())',bodyStart);
 const script=engine.slice(bodyStart,bodyEnd).split('\n').map(line=>line.replace(/^ {16}/,'')).join('\n').trim();
 const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-debug-attach-'));
 try{
   fs.writeFileSync(path.join(tmp,'gdb'),[
    '#!/usr/bin/env python3','import os,re,sys',
    'for raw in sys.stdin:',
    '    token,cmd=re.match(r"(\\d+)(.*)",raw.strip()).groups()',
    '    if cmd.startswith("-target-attach "):',
    '        pid=int(cmd.split()[1])',
    '        with open(os.environ["PID_LOG"],"w") as out: out.write(str(pid))',
    '        print(\'=thread-group-started,id="i1",pid="\'+str(pid+(1 if os.environ.get("FOREIGN")=="1" else 0))+\'"\',flush=True)',
    '        print(token+"^done",flush=True)',
    '        print(\'*stopped,reason="signal-received",thread-id="1"\',flush=True)',
    '    elif cmd.startswith("-stack-list-variables"): print(token+\'^done,variables=[]\',flush=True)',
    '    elif cmd=="-gdb-exit": break',
    '    else: print(token+"^done",flush=True)',
   ].join('\n')+'\n',{mode:0o755});
   const initial={suffix:'.c',text:'#include <unistd.h>\nint main(void){sleep(30);return 0;}\n',query:'attach',position:{line:1,character:0}};
   const pidLog=path.join(tmp,'pid');
   function run(foreign){
     const result=spawnSync('python3',['-I','-c',script,'session'],{cwd:tmp,env:{...process.env,PATH:tmp+path.delimiter+process.env.PATH,PID_LOG:pidLog,FOREIGN:foreign?'1':'0'},input:JSON.stringify(initial)+'\n'+JSON.stringify({seq:1,action:'close'})+'\n',encoding:'utf8',timeout:20000});
     assert.equal(result.status,0,result.stderr);
     const rows=result.stdout.split('\n').filter(x=>x.startsWith('@AKSARA_INSPECT:')).map(x=>JSON.parse(x.slice('@AKSARA_INSPECT:'.length)));
     const pid=Number(fs.readFileSync(pidLog,'utf8'));
     assert.ok(pid>1);
     assert.equal(fs.existsSync('/proc/'+pid),false,'owned child must be reaped');
     return rows;
   }
   const good=run(false);assert.equal(good[0].state,'ready');assert.match(good[0].rows[0],/Owned process attached:/);assert.equal(good[1].state,'closed');
   const bad=run(true);assert.equal(bad[0].state,'closed');assert.match(bad[0].rows[0],/Attach process identity not verified/);
 }finally{fs.rmSync(tmp,{recursive:true,force:true});}
});

test('Workspace save requires original content, rejects symlinks and publishes a verified revision',t=>{
 const {spawnSync}=require('node:child_process'),os=require('node:os'),path=require('node:path'),crypto=require('node:crypto');
 if(process.platform!=='linux'||spawnSync('python3',['--version']).status!==0){t.skip('Linux Python required');return;}
 const start=engine.indexOf('            "workspace-save"->listOf("python3","-I","-c","""');
 const a=engine.indexOf('"""',start)+3,b=engine.indexOf('""".trimIndent())',a);
 assert.ok(start>=0&&b>a);
 const script=engine.slice(a,b).split('\n').map(x=>x.replace(/^ {16}/,'')).join('\n').trim();
 const root=fs.mkdtempSync(path.join(os.tmpdir(),'aksara-source-write-'));
 try{
   const source=path.join(root,'main.py'),before='print(1)\n',after='print(2)\n';
   const hash=text=>crypto.createHash('sha256').update(text).digest('hex');
   fs.writeFileSync(source,before,{mode:0o640});
   fs.chmodSync(source,0o640); // Establish the fixture even under a restrictive umask.
   const run=(writePath,expectedSha256,text)=>spawnSync('python3',['-I','-c',script],{cwd:root,input:JSON.stringify({writePath,expectedSha256,text}),encoding:'utf8',timeout:5000});
   assert.match(run('main.py',hash('stale'),after).stdout,/Original changed/);
   assert.equal(fs.readFileSync(source,'utf8'),before);
   fs.symlinkSync(source,path.join(root,'link.py'));
   assert.match(run('link.py',hash(before),after).stdout,/Save unverified/);
   assert.match(run('../main.py',hash(before),after).stdout,/Invalid workspace path/);
   fs.linkSync(source,path.join(root,'hard.py'));
   assert.match(run('main.py',hash(before),after).stdout,/not a bounded regular file/);
   fs.unlinkSync(path.join(root,'hard.py'));
   assert.match(run('main.py',hash(before),after).stdout,new RegExp('Saved source: '+hash(after)));
   assert.equal(fs.readFileSync(source,'utf8'),after);
   assert.equal(fs.statSync(source).mode&0o777,0o640);
   assert.ok(!fs.readdirSync(root).some(x=>x.startsWith('.aksara-save-')));
 }finally{fs.rmSync(root,{recursive:true,force:true});}
});

test('Explicit personal image edit uses one validated local attachment and the existing paid dispatch',()=>{
 const root='android-native/app/src/main/java/my/aksara/nativeapp/';
 const wire=read(root+'core/network/PersonalMediaWire.kt');
 const runner=read(root+'feature/chat/ChatAutonomousTurnRunner.kt');
 const artifact=read(root+'feature/chat/PersonalMediaArtifact.kt');
 const input=read(root+'feature/chat/AutonomousInlineInput.kt');
 assert.ok(wire.includes('https://api.openai.com/v1/images/edits'));
 assert.ok(wire.includes('task.requiresImage==(image!=null)'));
 assert.ok(wire.includes('.addFormDataPart("image","input."+extension'));
 assert.ok(wire.includes('image.bytes.toRequestBody'));
 assert.ok(runner.includes('val paidEdit=requested.personalMedia?.requiresImage==true'));
 assert.ok(input.includes('require(rows.length()==1)'));
 assert.ok(artifact.includes('personalEditImage()'));
 assert.ok(artifact.includes('finally{buffered?.fill(0);image?.bytes?.fill(0);audioInput?.bytes?.fill(0);staging?.delete()}'));
 assert.ok(wire.indexOf('beforePost()')<wire.indexOf('var data=send(initial)'));
});

test('Both engineering backends can resume only a locally recorded workspace session without dispatch',()=>{
 assert.ok(controller.includes('fun workspaceSessions(slot:CortexSlot)'));
 assert.ok(controller.includes('it.workspace==current.workspace'));
 assert.ok(controller.includes('workspaceSessions(slot).none{it.session==session}'));
 assert.ok(controller.includes('settings(slot,current.workspace,current.mode,current.model,current.provider,session)'));
 assert.ok(panel.includes('controller.resumeWorkspaceSession(slot,turn.session)'));
 assert.ok(panel.includes('controller.inspect(slot,"tools")'));
});
test('Gemini reference image generation shares paid single-post and image input contracts',()=>{
 const root='android-native/app/src/main/java/my/aksara/nativeapp/';
 const wire=read(root+'core/network/PersonalMediaWire.kt');
 assert.ok(wire.includes('if(editing!=proposal.referenceImage||editing&&!profile.mediaReference)return null'));
 assert.ok(wire.includes('if(referenceRequested!=proposal.referenceImage)return null'));
 assert.ok(wire.includes('Base64.getEncoder().encodeToString(image.bytes)'));
 assert.ok(wire.includes('val requiresImage get()=edit||referenceVideo'));
 assert.ok(wire.includes('task.requiresImage==(image!=null)'));
 assert.ok(wire.indexOf('beforePost()')<wire.indexOf('var data=send(initial)'));
});

test('Explicit Chat approval reuses the Code inbox, is bound to an active turn and remembers only what was offered',()=>{
 const main='android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/';
 const core=read(main+'AutonomousCore.kt'),inbox=read(main+'EngineeringApprovalInbox.kt'),screen=read(main+'AksaraScreen.kt'),progress=read(main+'AutonomousOpenCodeProgress.kt');
 assert.ok(core.includes('task.agent in setOf(Agent.AUTO,Agent.PROJECT_AGENT,Agent.MEDIA_AGENT)'));
 assert.ok(core.includes('while(caller.isActive&&!decision.isCompleted)'));
 assert.ok(core.includes('else pb.environment()["AKSARA_NATIVE_FINITE"]="1"'));
 assert.ok(core.includes('EngineeringApprovalInbox.publish(context,approval,decision.wire)'));
 assert.ok(core.includes('always=approval.alwaysAllowed'));
 assert.ok(read(main+'ChatMcpApprovalCoordinator.kt').includes('if(choice==ApprovalChoice.ALWAYS&&!asked.always)return false'));
 for(const card of [screen,panel]){
  const at=['"Always Allow"','"Allow Once"','"Deny"'].map(x=>card.indexOf('uiLabel('+x));
  assert.ok(at[0]>0&&at[0]<at[1],'order of the answers '+at);
 }
 assert.ok(inbox.includes('record.optString("session_id")==approval.session'));
 // Android refuses hard links to apps, so the first decision is protected by one lock and an exclusive rename.
 assert.ok(inbox.includes('LinuxPublishOnce.publish(temp,target)'));
 assert.ok(!inbox.includes('createLink')&&!read(kotlin+'CortexArtifacts.kt').includes('createLink'));
 const once=read('android-native/app/src/main/java/my/aksara/nativeapp/core/linux/LinuxFilePolicy.kt');
 assert.match(once,/@Synchronized fun publish[\s\S]*NOFOLLOW_LINKS\)\) return false[\s\S]*ATOMIC_MOVE/);
 assert.ok(engine.includes('EngineeringApprovalInbox.publish(context,'));
 assert.ok(progress.includes('identity?.accepts(session)!=true'));
 assert.ok(screen.includes('Allow Once'));
 assert.ok(screen.includes('proposal.engineering'));
});

test('Chat and Code validate approval fields through the same parser',()=>{
 const root='android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/';
 const inbox=read(root+'EngineeringApprovalInbox.kt'),progress=read(root+'AutonomousOpenCodeProgress.kt');
 assert.ok(engine.includes('EngineeringApproval.parse(j,id,sid)'));
 assert.ok(progress.includes('EngineeringApproval.parse(j,"opencode",session)'));
 assert.ok(inbox.includes('event.opt("sessionID")!=session'));
 assert.ok(inbox.includes('Character.FORMAT.toInt()'));
 assert.ok(inbox.includes('event.opt("always_allowed")==true'));
});
test('Locked provider-language surfaces use paired locale labels for sensitive controls',()=>{
 const root='android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/';
 const personal=read(root+'PersonalProviderContent.kt'),health=read(root+'ProviderHealthContent.kt');
 assert.ok(personal.includes('uiLabel("Public Research: ","Kajian Awam: ")'));
 assert.ok(personal.includes('uiLabel("Fallback: ","Laluan sandaran: ")'));
 assert.ok(personal.includes('uiLabel("Automatic Adaptive use: ","Penggunaan Adaptive automatik: ")'));
 assert.ok(personal.includes('uiLabel("Configuration not saved","Konfigurasi tidak disimpan")'));
 assert.ok(health.includes('uiLabel("CAPABILITY","KEUPAYAAN")'));
 assert.ok(health.includes('uiLabel("Gateway validation","Pengesahan Gateway")'));
});

test('Aksara header and prompt use their own two colours, so command output keeps the standard ones',()=>{
 const fs=require('node:fs'),path=require('node:path'),root=path.join(__dirname,'../android-native/app/src/cortex');
 const script=fs.readFileSync(path.join(root,'assets/cortex-foundation/aksara-signature-terminal'),'utf8');
 const style=fs.readFileSync(path.join(root,'java/my/aksara/nativeapp/core/linux/CortexTerminalPalette.kt'),'utf8');
 assert.doesNotMatch(script,/\[3[0-7]m/);
 const used=new Set([...script.matchAll(/38;5;(\d+)m/g)].map(m=>m[1]));
 assert.deepEqual([...used].sort(),[style.match(/STATUS_INDEX = (\d+)/)[1],style.match(/SIGNATURE_INDEX = (\d+)/)[1]].sort());
});
