"""Host contract probe against exact upstream source; no provider or gateway launch."""
import asyncio,contextlib,io,json,os,sys,tempfile
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[3]/'android-native/app/src/cortex/assets/cortex-foundation'))
import aksara_hermes_bridge as bridge
upstream_root=Path(sys.argv[1]).resolve()
sys.path.insert(0,str(upstream_root))
import hermes_cli.gateway_chat_view as upstream
from hermes_cli.stream_json import StreamJsonEmitter
from hermes_cli._launchers import runtime_command
class Client:
    def __init__(self):self.calls=[]
    async def rpc(self,method,**args):self.calls.append((method,args));return {'admission_id':'actual-contract-admission'}
async def check():
    with tempfile.TemporaryDirectory() as root:
        os.environ['HOME']=root;os.environ['HERMES_HOME']=root+'/.hermes'
        actual=upstream.GatewayChatView
        bridge.adapt_view(upstream,'b'*32)
        stream=io.StringIO();client=Client()
        with contextlib.redirect_stdout(stream):
            emitter=StreamJsonEmitter();view=upstream.GatewayChatView(client,{'stored_session_id':'contract-session'},emitter=emitter)
            receipt=await view.submit('HOST CONTRACT FIXTURE ONLY')
        assert isinstance(view,actual) and receipt['admission_id']=='actual-contract-admission'
        assert len(client.calls)==1 and client.calls[0][0]=='prompt.submit'
        events=[json.loads(line) for line in stream.getvalue().splitlines()]
        assert events[1]['session_id']=='contract-session' and events[2]['admission_id']==receipt['admission_id']
        record=bridge.read_job('b'*32);assert record['session_id']=='contract-session' and record['admission_id']==receipt['admission_id']
        assert 'HOST CONTRACT FIXTURE ONLY' not in bridge.job_path('b'*32).read_text()
        command=runtime_command(upstream_root,['selected','run','b'*32,'--help'],code='pass',home=Path(root)/'.hermes')
        assert command[1:3]==['-I','-c'] and 'import hermes_bootstrap' in command[3]
        assert command[4:]==['selected','run','b'*32,'--help']
        upstream.GatewayChatView=actual
        print('PASS: actual pinned GatewayChatView constructor/submit/emitter metadata and runtime_command bootstrap contract; no inference or live gateway')
asyncio.run(check())
