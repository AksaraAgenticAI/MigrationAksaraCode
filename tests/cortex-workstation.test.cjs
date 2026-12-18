const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const os=require('node:os');
const path=require('node:path');
const net=require('node:net');
const {execFile,spawn,spawnSync}=require('node:child_process');
const {promisify}=require('node:util');
const execFileAsync=promisify(execFile);
const supervisor=path.resolve('android-native/app/src/cortex/assets/cortex-foundation/aksara-supervisor.py');
async function until(predicate) {
 for(let i=0;i<100;i++){if(predicate())return;await new Promise(r=>setTimeout(r,30));}
 assert.ok(predicate(),'process did not reach checkpoint');
}
test('shared workspace excludes concurrent agents; independent projects and cancellation remain independent',async t=>{
 const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-workspace-'));
 t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
 const first=path.join(tmp,'project-a'), second=path.join(tmp,'project-b');
 fs.mkdirSync(first);fs.mkdirSync(second);
 const alias=path.join(tmp,'alias');fs.symlinkSync(first,alias);
 const env={...process.env,HOME:tmp};
 const workers=[];
 t.after(()=>workers.forEach(w=>{if(w.exitCode===null)w.kill('SIGTERM')}));
 function start(dir,name){
  const marker=path.join(tmp,name);
  const proc=spawn('python3',[supervisor,'--workspace',dir,'--','bash','-c','echo ready > "$1"; sleep 30','fixture',marker],{env,stdio:'ignore'});
  workers.push(proc);
  const done=new Promise(resolve=>proc.once('exit',code=>resolve(code)));
  return {proc,marker,done};
 }
 const a=start(first,'a');await until(()=>fs.existsSync(a.marker));
 const busy=spawnSync('python3',[supervisor,'--workspace',alias,'--','bash','-c','exit 0'],{env,encoding:'utf8',timeout:5000});
 assert.equal(busy.status,75,busy.stderr);assert.match(busy.stderr,/Workspace busy/);
 const b=start(second,'b');await until(()=>fs.existsSync(b.marker));
 a.proc.kill('SIGTERM');assert.equal(await a.done,143);
 assert.equal(b.proc.exitCode,null,'stopping one project stopped the other');
 const retry=spawnSync('python3',[supervisor,'--workspace',first,'--','bash','-c','exit 23'],{env,timeout:5000});
 assert.equal(retry.status,23,'lock was not released or exit code changed');
 b.proc.kill('SIGTERM');assert.equal(await b.done,143);
});
test('Hermes products failure and retry preserve actual exit status, earlier stages and user memory',()=>{
 const r=spawnSync('python3',['android-native/ci/test-cortex-bootstrap.py'],{encoding:'utf8',timeout:60000});
 assert.equal(r.status,0,r.stdout+'\n'+r.stderr);
});
test('host cannot generate passing Android acceptance evidence',t=>{
 const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-acceptance-'));
 t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
 const output=path.join(tmp,'evidence.json');
 const r=spawnSync('python3',['android-native/app/src/cortex/assets/cortex-foundation/aksara-acceptance.py','--output',output],{encoding:'utf8',env:{...process.env,CORTEX_ROOT:''},timeout:5000});
 assert.equal(r.status,2,r.stderr);
 const evidence=JSON.parse(fs.readFileSync(output));
 assert.equal(Object.keys(evidence.tests).length,46);
 assert.deepEqual([...new Set(Object.values(evidence.tests).map(x=>x.status))],['BLOCKED']);
 assert.deepEqual(evidence.workloads,{});
});
test('supervisor preserves executable failures and forwards the requested interrupt',async t=>{
 const missing=spawnSync('python3',[supervisor,'/does-not-exist/cortex-fixture'],{timeout:5000});
 assert.equal(missing.status,127);
 const tmp=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-signal-'));
 t.after(()=>fs.rmSync(tmp,{recursive:true,force:true}));
 const marker=path.join(tmp,'ready'), received=path.join(tmp,'received');
 const code='import signal,sys,time,pathlib\ndef caught(sig,frame):\n pathlib.Path(sys.argv[2]).write_text(str(sig));sys.exit(0)\nsignal.signal(signal.SIGINT,caught)\npathlib.Path(sys.argv[1]).write_text("ready")\ntime.sleep(30)';
 const child=spawn('python3',[supervisor,'python3','-c',code,marker,received],{stdio:'ignore'});
 t.after(()=>{if(child.exitCode===null)child.kill('SIGTERM')});
 const done=new Promise(resolve=>child.once('exit',resolve));
 await until(()=>fs.existsSync(marker));child.kill('SIGINT');
 assert.equal(await done,130);assert.equal(fs.readFileSync(received,'utf8'),'2');
});
test('CLI inference verification rejects banners and stale context receipts',()=>{
 const r=spawnSync('python3',['android-native/ci/test-cortex-agent-verification.py'],{encoding:'utf8',timeout:30000});
 assert.equal(r.status,0,r.stdout+'\n'+r.stderr);
});
test('managed binary update retains a verified rollback path without replacing independent changes',()=>{
 const r=spawnSync('python3',['android-native/ci/test-cortex-binary-transaction.py'],{encoding:'utf8',timeout:30000});
 assert.equal(r.status,0,r.stdout+'\n'+r.stderr);
});
test('coordinated workload evidence guards reject simulated success claims (fixtures)',()=>{
 const r=spawnSync('python3',['android-native/ci/test-cortex-agent-workloads.py'],{encoding:'utf8',timeout:30000});
 assert.equal(r.status,0,r.stdout+'\n'+r.stderr);
});
test('acceptance deadlines terminate supervised process trees and retain complete output',()=>{
 const r=spawnSync('python3',['android-native/ci/test-cortex-process-capture.py'],{encoding:'utf8',timeout:30000});
 assert.equal(r.status,0,r.stdout+'\n'+r.stderr);
});
test('Hermes bridge cancels only its admitted task and preserves truthful unknown outcomes (fixtures)',()=>{
 const r=spawnSync('python3',['android-native/ci/test-cortex-hermes-bridge.py'],{encoding:'utf8',timeout:30000});
 assert.equal(r.status,0,r.stdout+'\n'+r.stderr);
});

test('Cortex workspace binds commands to immutable named targets and reports real exits', t => {
  const home = fs.mkdtempSync(path.join(os.tmpdir(), 'cortex-project-'));
  t.after(() => fs.rmSync(home, {recursive:true, force:true}));
  const entry = path.resolve('android-native/app/src/cortex/assets/cortex-foundation/aksara-workspace');
  const invoke = (...args) => spawnSync('python3', ['-I', entry, ...args], {
    env:{...process.env, HOME:home}, encoding:'utf8', timeout:15000
  });
  const project = path.join(home, "owner's project");
  fs.mkdirSync(project);
  assert.equal(invoke('local','one',project).status, 0);
  assert.equal(invoke('local','one',home).status, 1);
  assert.equal(invoke('local','../escape',home).status, 1);
  assert.equal(invoke('run','one','pwd').stdout.trim(), fs.realpathSync(project));
  assert.equal(invoke('run','one','sh','-c','exit 19').status, 19);
  assert.equal(invoke('run','one','echo','$(touch unexpected)').stdout.trim(), '$(touch unexpected)');
  assert.equal(invoke('forward','one','8000','80').status, 1);
  assert.equal(invoke('verify','one','network').stdout.trim(), 'VERIFIED-network');
  assert.equal(invoke('verify','one','git').stdout.trim(), 'VERIFIED-git');
  fs.rmdirSync(project);
  assert.equal(invoke('run','one','true').status, 1);
  assert.equal(invoke('remove','one').status, 0);
  assert.equal(invoke('show','one').status, 1);
});

test('SSH registration validates host and public pin without contacting the destination', t => {
  const home = fs.mkdtempSync(path.join(os.tmpdir(), 'cortex-host-'));
  t.after(() => fs.rmSync(home, {recursive:true, force:true}));
  const key = path.join(home, 'key');
  assert.equal(spawnSync('ssh-keygen', ['-q','-t','ed25519','-N','','-f',key]).status, 0);
  const entry = 'android-native/app/src/cortex/assets/cortex-foundation/aksara-workspace';
  const register = (host, file, port='22') => spawnSync('python3',
    ['-I',entry,'ssh','remote','/project','developer',host,file,'--port',port],
    {env:{...process.env, HOME:home},encoding:'utf8'});
  assert.equal(register('host;false',key+'.pub').status, 1);
  assert.equal(register('host',key).status, 1);
  assert.equal(register('host',key+'.pub','65536').status, 1);
  assert.match(register('::1',key+'.pub').stdout, /^SHA256:/);
  const profile = path.join(home,'.local/state/aksara-workspaces/remote.json');
  assert.equal(fs.statSync(profile).mode & 0o777, 0o600);
  assert.deepEqual(Object.keys(JSON.parse(fs.readFileSync(profile))).sort(),
    ['host','identity','key','kind','path','port','registration','user']);
});

test('SSH registration accepts bounded stdin and concurrent writers preserve one profile', async t => {
  const home=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-registration-'));
  t.after(()=>fs.rmSync(home,{recursive:true,force:true}));
  const key=path.join(home,'key');
  assert.equal(spawnSync('ssh-keygen',['-q','-t','ed25519','-N','','-f',key]).status,0);
  const env={...process.env,HOME:home};
  const entry='android-native/app/src/cortex/assets/cortex-foundation/aksara-workspace';
  const publicKey=fs.readFileSync(key+'.pub','utf8');
  function register(project,input){
    return new Promise(resolve=>{
      const child=spawn('python3',['-I',entry,'ssh','remote',project,'developer','127.0.0.1','-'],{env});
      let output='';
      child.stdout.on('data',data=>output+=data);
      child.stderr.on('data',data=>output+=data);
      child.stdin.on('error',error=>{if(error.code!=='EPIPE')throw error});
      child.on('close',code=>resolve({code,output}));
      child.stdin.end(input);
    });
  }
  const attempts=await Promise.all(['/first','/second'].map(project=>register(project,publicKey)));
  assert.deepEqual(attempts.map(result=>result.code).sort(),[0,1]);
  assert.match(attempts.find(result=>result.code===1).output,/Project name already exists/);
  const profile=path.join(home,'.local/state/aksara-workspaces/remote.json');
  const saved=fs.readFileSync(profile,'utf8');
  assert.equal(JSON.parse(saved).path,attempts[0].code===0?'/first':'/second');
  const invalid=await register('/replacement','ssh-ed25519 '+ 'A'.repeat(16384));
  assert.equal(invalid.code,1);
  assert.match(invalid.output,/Invalid public host key/);
  assert.equal(fs.readFileSync(profile,'utf8'),saved);
});

test('SSH transport reports banner success, timeout and refusal without authenticating', async t => {
  const home=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-transport-'));
  t.after(()=>fs.rmSync(home,{recursive:true,force:true}));
  const key=path.join(home,'key');
  assert.equal(spawnSync('ssh-keygen',['-q','-t','ed25519','-N','','-f',key]).status,0);
  const options={env:{...process.env,HOME:home},timeout:12000};
  const entry='android-native/app/src/cortex/assets/cortex-foundation/aksara-workspace';
  const invoke=(...args)=>execFileAsync('python3',['-I',entry,...args],options);
  const open=async onConnection=>{
    const sockets=new Set();
    const server=net.createServer(socket=>{
      sockets.add(socket);
      socket.on('close',()=>sockets.delete(socket));
      socket.on('error',()=>{});
      onConnection(socket);
    });
    await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
    async function close(){
      for(const socket of sockets)socket.destroy();
      await new Promise(resolve=>server.close(resolve));
    }
    t.after(close);
    return {port:server.address().port,close};
  };
  const ready=await open(socket=>socket.once('data',identification=>{
    assert.match(identification.toString(),/^SSH-2.0-CortexTransportProbe\r\n$/);
    socket.write('fixture notice\r\nSSH-2.');
    socket.end('0-Fixture\r\n');
  }));
  const silent=await open(socket=>socket.resume());
  for(const [name,port] of [['ready',ready.port],['silent',silent.port]]){
    await invoke('ssh',name,'/project','developer','127.0.0.1',key+'.pub','--port',String(port));
  }
  const profiles=(await invoke('profiles')).stdout.trim().split('\n').map(JSON.parse);
  const run=name=>invoke('transport',name,profiles.find(profile=>profile.name===name).revision);
  const stalled=assert.rejects(run('silent'),error=>error.code===1&&error.stdout==='tcp-connected\nbanner-timeout\n');
  assert.equal((await run('ready')).stdout,'tcp-connected\nbanner-received\n');
  await ready.close();
  await assert.rejects(run('ready'),error=>error.code===1&&error.stdout==='tcp-failed\n');
  await stalled;
});

test('named dispatch preserves literal stdin, locks the selected project and rejects replaced registrations', async t => {
  const home = fs.mkdtempSync(path.join(os.tmpdir(), 'cortex-dispatch-'));
  t.after(() => fs.rmSync(home, {recursive:true, force:true}));
  const entry = path.resolve('android-native/app/src/cortex/assets/cortex-foundation/aksara-workspace');
  const env = {...process.env, HOME:home};
  const argv = args => ['-I',entry,...args];
  const invoke = (args,input='') => spawnSync('python3',argv(args),{env,input,encoding:'utf8',timeout:12000});
  const dir=path.join(home,"folder with ' quotes");
  fs.mkdirSync(dir);
  assert.equal(invoke(['local','project',dir]).status,0);
  const profile=()=>JSON.parse(invoke(['profiles']).stdout);
  const {revision}=profile();
  const route=['dispatch','project',revision];
  assert.equal(invoke([...route,'cat'],'$(false) / λ').stdout,'$(false) / λ');
  assert.equal(invoke([...route,'sh','-c','exit 37']).status,37);
 assert.equal(invoke(['verify','project','network','--revision',revision]).stdout.trim(),'VERIFIED-network');
 assert.equal(invoke(['verify','project','runtime','--revision',revision]).stdout.trim(),'VERIFIED-runtime');
 assert.equal(invoke(['verify','project','network','--revision','0'.repeat(64)]).status,1);
  const owner=spawn('python3',argv([...route,'python3','-c',
    'from pathlib import Path; import time; Path("ready").touch(); time.sleep(15)']),{env});
  t.after(()=>owner.kill());
  const exit=new Promise(resolve=>owner.once('exit',resolve));
  await until(()=>fs.existsSync(path.join(dir,'ready')));
  assert.equal(invoke([...route,'true']).status,75);
  owner.kill('SIGTERM');
  assert.equal(await exit,143);
  assert.equal(invoke([...route,'true']).status,0);
  assert.equal(invoke(['remove','project']).status,0);
  assert.equal(invoke(['local','project',dir]).status,0);
  assert.notEqual(profile().revision,revision);
  assert.equal(invoke([...route,'touch','unexpected']).status,1);
  assert.equal(fs.existsSync(path.join(dir,'unexpected')),false);
});

test('a registered local directory cannot be redirected through a replacement symlink',t=>{
 const home=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-local-identity-'));
 t.after(()=>fs.rmSync(home,{recursive:true,force:true}));
 const entry=path.resolve('android-native/app/src/cortex/assets/cortex-foundation/aksara-workspace');
 const invoke=(...args)=>spawnSync('python3',['-I',entry,...args],{env:{...process.env,HOME:home},encoding:'utf8'});
 const registered=path.join(home,'registered'), replacement=path.join(home,'replacement');
 fs.mkdirSync(registered);fs.mkdirSync(replacement);
 assert.equal(invoke('local','project',registered).status,0);
 const {revision}=JSON.parse(invoke('profiles').stdout);
 fs.rmdirSync(registered);fs.symlinkSync(replacement,registered);
 const rejected=invoke('dispatch','project',revision,'touch','unexpected');
 assert.equal(rejected.status,1);
 assert.match(rejected.stderr,/Local project directory changed/);
 assert.equal(fs.existsSync(path.join(replacement,'unexpected')),false);
});

test('shared workspace skill discovery returns only scoped, regular files',t=>{
 const project=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-skills-'));
 t.after(()=>fs.rmSync(project,{recursive:true,force:true}));
 const engine=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentEngine.kt','utf8');
 const raw=engine.split('"workspace-skills","project-skills"->listOf("python3","-I","-c","""')[1].split('""".trimIndent()')[0];
 const script=raw.trimEnd().split('\n').slice(1).map(line=>line.slice(16)).join('\n');
 const skill=path.join(project,'.agents','skills','fixture');
 fs.mkdirSync(skill,{recursive:true});
 fs.writeFileSync(path.join(skill,'SKILL.md'),'Fixture');
 fs.symlinkSync(skill,path.join(project,'skills'));
 fs.symlinkSync(path.join(skill,'SKILL.md'),path.join(skill,'second.md'));
 const result=spawnSync('python3',['-I','-c',script],{cwd:project,encoding:'utf8',timeout:5000});
 assert.equal(result.status,0,result.stderr);
 assert.equal(result.stdout.trim().split('\n').slice(1).join('\n'),'.agents/skills/fixture/SKILL.md');
});

test('named local turns bind approvals, Vault routes, tool receipts and recovery to the project',async t=>{
 const home=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-local-agent-'));
 t.after(()=>fs.rmSync(home,{recursive:true,force:true}));
 const foundation=path.resolve('android-native/app/src/cortex/assets/cortex-foundation');
 const entry=path.join(home,'aksara-workspace');
 const fake=path.join(home,'agent-fixture');
 const env={...process.env,HOME:home};
 const invoke=(args,input='')=>spawnSync('python3',['-I',entry,...args],{env,input,encoding:'utf8',timeout:10000});
 fs.writeFileSync(entry,fs.readFileSync(path.join(foundation,'aksara-workspace'),'utf8').replaceAll('/usr/local/bin/aksara-agents',fake));
 for(const name of ['aksara_agent_protocol.py','aksara_approval_decision.py'])fs.copyFileSync(path.join(foundation,name),path.join(home,name));
 fs.writeFileSync(fake,`#!/usr/bin/python3
import json, os, pathlib, sys, time
agent=sys.argv[2]
assert sys.argv[1]=="headless" and os.environ["AKSARA_NATIVE_APPROVAL"]=="1"
assert pathlib.Path.cwd().name=="project" and sys.stdin.read()=="a literal objective"
job=os.environ["AKSARA_NATIVE_JOB_ID"]
nonce="c"*32
session="fixture-"+agent
secret=os.environ.get("OPENROUTER_API_KEY") if agent=="opencode" else os.environ.get("AKSARA_BYOK_KEY")
if secret:
    assert secret=="cortex-fixture-vault-key"
    assert (agent=="opencode" and sys.argv[sys.argv.index("--model")+1]=="openrouter/fixture"
            or agent=="hermes" and os.environ.get("AKSARA_BYOK_MODEL")=="fixture")
    session="vault-"+session
if os.environ.get("CORTEX_FIXTURE_INTERRUPTED")=="1":
    print(json.dumps(dict(session_id=session,type="started")),flush=True)
    sys.exit(71)
store=pathlib.Path.home()/".local/state/aksara-agents/jobs"
store.mkdir(parents=True, exist_ok=True)
stem=agent+"-"+job
register=store/(stem+".json")
register.write_text(json.dumps(dict(job_id=job,session_id=session,state="admitted")))
def emit(**event): print(json.dumps(dict(session_id=session,**event)),flush=True)
emit(type="started")
emit(type="control",subtype="cortex_approval",job_id=job)
decision=store/(stem+"-decision-"+nonce+".json")
for i in range(250):
    if decision.is_file(): break
    time.sleep(.02)
assert json.loads(decision.read_text())["choice"]=="once"
if agent=="opencode":
    emit(type="tool_use",part=dict(tool="mcp_fixture",id="call",state=dict(status="completed",input=dict(command="sensitive fixture argument"),metadata=dict(exitCode=0))))
    emit(type="text",part=dict(text="fixture response"+(" "+secret if secret else "")))
    emit(type="step_finish",part=dict(reason="stop"))
else:
    emit(type="tool_use",name="mcp_fixture",tool_call_id="call",input=dict(command="sensitive fixture argument"))
    emit(type="tool_result",tool_call_id="call",output='{"exit_code":0}')
    emit(type="result",exit_code=0,text="fixture response"+(" "+secret if secret else ""))
`,{mode:0o700});
 const project=path.join(home,'project');
 fs.mkdirSync(project);
 assert.equal(invoke(['local','named',project]).status,0);
 const {revision}=JSON.parse(invoke(['profiles']).stdout);
 const profile="11111111-2222-3333-4444-555555555555";
 const secret="cortex-fixture-vault-key";
 const routeArgs=['--vault-profile',profile];
 const cases=[
  {backend:'opencode',vault:false,args:[],extra:{}},
  {backend:'hermes',vault:false,args:[],extra:{}},
  {backend:'opencode',vault:true,args:[...routeArgs,'--vault-model','openrouter/fixture','--mode','plan'],extra:{OPENROUTER_API_KEY:secret,AKSARA_NATIVE_PROVIDER_ENV:'1'}},
  {backend:'hermes',vault:true,args:routeArgs,extra:{AKSARA_BYOK_KEY:secret,AKSARA_BYOK_MODEL:'fixture'}},
 ];
 for(const [i,{backend,vault,args,extra}] of cases.entries()){
  const job=String(i+1).repeat(32);
  const worker=spawn('python3',['-I',entry,'turn','named',revision,backend,'--approval-job',job,...args],{env:{...env,...extra}});
  t.after(()=>worker.kill());
  let output='',errors='';
  worker.stdout.on('data',chunk=>output+=chunk);
  worker.stderr.on('data',chunk=>errors+=chunk);
  const done=new Promise(resolve=>worker.on('close',resolve));
  worker.stdin.end('a literal objective');
  await until(()=>output.includes('cortex_approval'));
  const decision={agent:backend,job,nonce:'c'.repeat(32),session:(vault?'vault-':'')+'fixture-'+backend,choice:'once'};
  const command=['decision','named',revision];
  assert.notEqual(invoke(command,JSON.stringify({...decision,session:'wrong'})).status,0);
  assert.equal(invoke(command,JSON.stringify(decision)).status,0);
  assert.equal(await done,0,errors);
  const receipt=JSON.parse(output.trim().split('\n').at(-1));
  assert.equal(receipt.session,decision.session);
  assert.equal(receipt.answer,'fixture response'+(vault?' <redacted>':''));
  assert.deepEqual(receipt.tool_receipts,[{tool:'mcp_fixture',status:backend==='opencode'?'completed':'returned',exit_code:0}]);
  assert.doesNotMatch(output,/sensitive fixture argument/);
  assert.ok(!output.includes(secret));
  assert.deepEqual(JSON.parse(invoke(['recover','named',revision,backend,...(vault?routeArgs:[])]).stdout),
    {session:decision.session,outcome:'complete',mode:vault&&backend==='opencode'?'plan':'build'});
 }
 assert.equal(invoke(['last','named',revision,'opencode']).stdout.trim(),'fixture-opencode');
 assert.equal(invoke(['last','named',revision,'opencode',...routeArgs]).stdout.trim(),'vault-fixture-opencode');
 const interrupted=spawnSync('python3',['-I',entry,'turn','named',revision,'opencode','--approval-job','5'.repeat(32)],{
  env:{...env,CORTEX_FIXTURE_INTERRUPTED:'1'},input:'a literal objective',encoding:'utf8',timeout:10000,
 });
 assert.equal(interrupted.status,71,interrupted.stderr);
 assert.deepEqual(JSON.parse(invoke(['recover','named',revision,'opencode']).stdout),
  {session:'fixture-opencode',outcome:'unknown',mode:'build'});
 const hostKey=path.join(home,'unused-host-key');
 assert.equal(spawnSync('ssh-keygen',['-q','-t','ed25519','-N','','-f',hostKey]).status,0);
 assert.equal(invoke(['ssh','remote','/project','developer','127.0.0.1',hostKey+'.pub','--port','1']).status,0);
 const remote=invoke(['profiles']).stdout.trim().split('\n').map(line=>JSON.parse(line)).find(item=>item.name==='remote');
 const forbidden=invoke(['turn','remote',remote.revision,'opencode','--approval-job','6'.repeat(32),
  ...routeArgs,'--vault-model','openrouter/fixture'],'a literal objective');
 assert.equal(forbidden.status,1);
 assert.match(forbidden.stderr,/Android Vault is available only in local projects/);
 const saved=path.join(home,'.local/state/aksara-workspaces','session-'+revision+'-opencode');
 fs.unlinkSync(saved);
 fs.symlinkSync(hostKey,saved);
 const rejected=invoke(['recover','named',revision,'opencode']);
 assert.equal(rejected.status,1);
 assert.equal(rejected.stdout,'');
});

test('project reader used by Android preserves UTF-8 and refuses escapes, links and oversized buffers',t=>{
  const root=fs.mkdtempSync(path.join(os.tmpdir(),'cortex-project-read-'));
  t.after(()=>fs.rmSync(root,{recursive:true,force:true}));
  const engine=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentEngine.kt','utf8');
  const script=engine.split('"project-files","project-read"->listOf("python3","-I","-c","""')[1]
    .split('""".trimIndent()')[0].replace(/^ {16}/gm,'');
  const read=name=>spawnSync('python3',['-I','-c',script,'project-read',name],{cwd:root,encoding:'utf8',timeout:4000});
  const source='print("λ")\n'.repeat(4000);
  fs.writeFileSync(path.join(root,'file.py'),source);
  const result=read('file.py');
  assert.equal(result.status,0,result.stderr);
  assert.equal(Buffer.from(result.stdout.slice(7),'base64').toString(),source);
  fs.symlinkSync(root,path.join(root,'alias'));
  fs.symlinkSync('file.py',path.join(root,'link.py'));
  fs.writeFileSync(path.join(root,'huge.py'),'a'.repeat(65537));
  fs.writeFileSync(path.join(root,'.secret.py'),'private');
  for(const name of ['../file.py','.secret.py','huge.py','alias/file.py','link.py']){
    const bad=read(name);
    assert.notEqual(bad.status,0,name);
    assert.equal(bad.stdout,'');
  }
});

test('Python DAP refuses foreign attachment and verifies an owned breakpoint, locals and step when available',t=>{
  const adapter='android-native/app/src/cortex/assets/cortex-foundation/aksara_python_debug.py';
  const python=process.env.CORTEX_TEST_PYTHON||'python3';
  const run=rows=>{
    const r=spawnSync(python,['-I',adapter,'session'],{
      input:rows.map(x=>JSON.stringify(x)+'\n').join(''), encoding:'utf8',timeout:45000
    });
    assert.equal(r.status,0,r.stderr);
    return r.stdout.trim().split('\n').map(line=>JSON.parse(line.slice('@AKSARA_INSPECT:'.length)));
  };
  const initial={suffix:'.py',query:'breakpoint',text:'x=1\nx+=41\nprint(x)\n',position:{line:1}};
  const rejected=run([{...initial,query:'attach',pid:process.pid}]);
  assert.equal(rejected[0].state,'closed');
  assert.match(rejected[0].rows[0],/Invalid Python buffer/);
  const events=run([initial,{seq:1,action:'next'},{seq:2,action:'backtrace'},{seq:3,action:'close'}]);
  if(spawnSync(python,['-I','-c','import debugpy']).status!==0){
    assert.equal(events[0].state,'closed');
    assert.match(events[0].rows[0],/Install debugpy/);
    t.diagnostic('Missing-adapter path verified. Live stepping requires debugpy.');
    return;
  }
  assert.deepEqual(events.map(e=>e.state),['ready','ready','ready','closed']);
  assert.match(events[0].rows.join(' '),/x=1/);
  assert.match(events[1].rows.join(' '),/x=42/);
  assert.match(events[2].rows.join(' '),/Stack: .*:3/);
});
