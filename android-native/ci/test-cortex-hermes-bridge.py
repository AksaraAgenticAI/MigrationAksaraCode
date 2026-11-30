"""Host-only Hermes control fixtures. No Android runtime or provider inference."""
import asyncio
import importlib.util
import json
import os
from pathlib import Path
import signal
import sys
import tempfile
import types
import unittest
from unittest.mock import patch

ASSETS=Path(__file__).resolve().parents[1]/'app/src/cortex/assets/cortex-foundation'
sys.path.insert(0,str(ASSETS))
import aksara_hermes_bridge as bridge

class Client:
    def __init__(self,*receipts):self.receipts=list(receipts);self.calls=[]
    async def rpc(self,method,**kwargs):
        self.calls.append((method,kwargs));return self.receipts.pop(0)

class BridgeTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.root=Path(self.temp.name)
        self.env=patch.dict(os.environ,HOME=str(self.root),HERMES_HOME=str(self.root/'.hermes'))
        self.env.start();self.job='a'*32
    def tearDown(self):self.env.stop();self.temp.cleanup()

    def test_bootstrap_reexec_can_import_sibling_from_isolated_interpreter(self):
        import shutil
        import subprocess
        private = self.root / 'bin'
        private.mkdir()
        script = private / 'aksara_hermes_bridge.py'
        shutil.copyfile(bridge.__file__, script)
        (private / 'aksara_hermes_auto_free.py').write_text(
            "BASE='local'\\nMODEL='fixture'\\ndef prepare(profile): print('BRIDGE_IMPORT_OK')\\ndef serve(*args): pass\\n".replace('\\n','\n'))
        source = self.root / 'source'
        (source / 'hermes_cli').mkdir(parents=True)
        launchers = types.ModuleType('hermes_cli._launchers')
        launchers.runtime_command = lambda root, args, code, home: [sys.executable, '-I', '-c', code, *args]
        with patch.object(bridge,'source_root',return_value=source), patch.object(bridge,'__file__',str(script)), patch.dict(sys.modules,{'hermes_cli._launchers':launchers}), patch.object(bridge.os,'execvpe') as execute:
            bridge.bootstrap('prepare',self.job,[])
        executable, command, env = execute.call_args.args
        result = subprocess.run(command,env=env,cwd=self.root,text=True,capture_output=True,timeout=10)
        self.assertEqual(result.returncode,0,result.stderr)
        self.assertIn('BRIDGE_IMPORT_OK',result.stdout)

    async def test_cancel_only_exact_admission_then_wait_for_settlement(self):
        client=Client({'status':'started'},{'status':'terminal','outcome':'cancelled'})
        result=await bridge.cancel_admission(client,'session-a','admission-b')
        self.assertTrue(result['confirmed'])
        self.assertEqual([c[0] for c in client.calls],['prompt.cancel','prompt.receipt'])
        for _,args in client.calls:
            self.assertEqual(args['session_id'],'session-a');self.assertEqual(args['admission_id'],'admission-b')
            self.assertNotIn('execution_generation',args)

    async def test_completed_or_failed_is_never_cancelled(self):
        for outcome in ['completed','failed','unknown',None]:
            result=await bridge.cancel_admission(Client({'status':'terminal','outcome':outcome}),'s','a')
            self.assertFalse(result['confirmed']);self.assertTrue(result['terminal'])

    async def test_ack_without_settlement_is_unknown(self):
        result=await bridge.cancel_admission(Client({'status':'started'}),'s','a',timeout=0)
        self.assertFalse(result['confirmed']);self.assertFalse(result['terminal'])
        with self.assertRaises(ValueError):await bridge.cancel_admission(Client(),'../bad','a')

    async def test_no_admission_never_connects_or_starts_gateway(self):
        # Expire the wait immediately; missing metadata cannot become a broad session interrupt.
        with patch.object(bridge.asyncio,'sleep',side_effect=TimeoutError):
            with self.assertRaises(TimeoutError):await bridge.interrupt(self.job)
        bridge.write_job(self.job,state='bound',session_id='s')
        record=bridge.read_job(self.job)
        self.assertNotIn('admission_id',record)

    async def test_profile_and_job_identity_are_checked(self):
        bridge.write_job(self.job,state='admitted',session_id='s',admission_id='a')
        bridge.write_job(self.job,cancellation={'confirmed':False})
        self.assertEqual(bridge.read_job(self.job)['admission_id'],'a')
        with patch.dict(os.environ,HERMES_HOME=str(self.root/'another')):
            with self.assertRaises(ValueError):bridge.read_job(self.job)
        with self.assertRaises(ValueError):bridge.job_path('../bad')
        self.assertEqual(bridge.job_path(self.job).stat().st_mode&0o777,0o600)

    def approval(self):
        return dict(kind='approval',prompt_id='p1',execution_generation=7,command="python3 -c 'print(42)'",description='Interpreter',choices=['once','deny','always'])

    async def test_native_approval_requires_exact_admission_and_supported_choices(self):
        prompt=self.approval()
        self.assertEqual(bridge.native_approval(prompt,'a','a')[:2],('p1',7))
        self.assertIsNone(bridge.native_approval(prompt,'other','a'))
        self.assertTrue(bridge.native_approval(prompt,'a','a')[-1])
        self.assertFalse(bridge.native_approval({**prompt,'choices':['once','deny']},'a','a')[-1])
        self.assertIsNone(bridge.native_approval({**prompt,'choices':['always','deny']},'a','a'))
        self.assertIsNone(bridge.native_approval({**prompt,'command':'x'*8001},'a','a'))

    async def test_decision_is_one_use_and_rejects_unknown_choices(self):
        nonce='b'*32
        path=bridge.decision_path(self.job,nonce)
        self.assertIsNone(bridge.read_decision(self.job,nonce))
        path.write_text(json.dumps(dict(job=self.job,nonce=nonce,choice='once')))
        self.assertEqual(bridge.read_decision(self.job,nonce),'once')
        self.assertFalse(path.exists())
        path.write_text(json.dumps(dict(job=self.job,nonce=nonce,choice='unknown')))
        with self.assertRaises(ValueError):bridge.read_decision(self.job,nonce)
        self.assertFalse(path.exists())

    async def test_native_approval_roundtrip_calls_official_rpc(self):
        prompt=self.approval();events=[]
        class Original:
            def __init__(self,client):
                self.client=client;self.session_id='s';self.prompts={'p1':prompt};self.changed=asyncio.Event()
                self.emitter=types.SimpleNamespace(_emit=events.append)
        module=types.SimpleNamespace(GatewayChatView=Original)
        with patch.dict(os.environ,AKSARA_NATIVE_APPROVAL='1'):
            bridge.adapt_view(module,self.job)
            instance=module.GatewayChatView(None)
        instance._cortex_admission='a'
        instance._cortex_requests['p1']=('a',dict(prompt))
        class Approver:
            async def rpc(self,method,**kw):
                self.call=(method,kw);instance.prompts.clear()
                return {}
        client=Approver();instance.client=client
        task=asyncio.create_task(instance._native_decision('a',bridge.native_approval(prompt,'a','a')))
        await asyncio.sleep(.02)
        request=next(e for e in events if e.get('subtype')=='cortex_approval')
        nonce=request['nonce']
        bridge.decision_path(self.job,nonce).write_text(json.dumps(dict(job=self.job,nonce=nonce,choice='always')))
        await asyncio.wait_for(task,2)
        self.assertEqual(client.call,('approval.respond',dict(session_id='s',execution_generation=7,prompt_id='p1',choice='always')))
        self.assertTrue(any(e.get('subtype')=='cortex_approval_closed' for e in events))
        self.assertFalse(instance._cortex_control_failed)

    def fixture_view(self,signal_stop=False):
        events=[]
        class Emitter:
            def _emit(self,obj):events.append(obj)
            def emit_result(self,obj,**kwargs):events.append({'type':'result',**kwargs});return kwargs['exit_code']
        class Original:
            def __init__(self,client):self.client=client;self.session_id='s';self.emitter=Emitter();self.submits=0
            async def submit(self,text):self.submits+=1;return {'admission_id':'a'}
            async def run(self):
                await self.submit('fixture-private-prompt')
                if signal_stop:
                    asyncio.get_running_loop().call_soon(os.kill,os.getpid(),signal.SIGTERM)
                    await asyncio.Event().wait()
                return 0
        module=types.SimpleNamespace(GatewayChatView=Original)
        bridge.adapt_view(module,self.job)
        return module.GatewayChatView,events

    async def test_original_submit_once_and_early_real_session_without_prompt_in_metadata(self):
        view,events=self.fixture_view();instance=view(Client())
        self.assertEqual(events[0]['session_id'],'s')
        self.assertEqual(await instance.run(),0);self.assertEqual(instance.submits,1)
        self.assertEqual(events[1]['admission_id'],'a')
        self.assertNotIn('fixture-private-prompt',bridge.job_path(self.job).read_text())

    async def test_signal_cancels_own_admission_and_preserves_handlers(self):
        previous=signal.getsignal(signal.SIGTERM)
        view,events=self.fixture_view(signal_stop=True)
        instance=view(Client({'status':'terminal','outcome':'cancelled'}))
        self.assertEqual(await instance.run(),130)
        self.assertEqual(signal.getsignal(signal.SIGTERM),previous)
        control=[x for x in events if x.get('subtype')=='cortex_cancel']
        self.assertEqual(len(control),1);self.assertTrue(control[0]['confirmed'])
        self.assertEqual(bridge.read_job(self.job)['client_exit'],130)

    async def test_unconfirmed_signal_has_non_success_exit(self):
        view,events=self.fixture_view(signal_stop=True)
        instance=view(Client(None))
        self.assertEqual(await instance.run(),75)
        self.assertFalse([x for x in events if x.get('subtype')=='cortex_cancel'][0]['confirmed'])

if __name__=='__main__':unittest.main()
