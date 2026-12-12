"""Host protocol/receipt/process fixtures; no provider calls or Android success claims."""
import importlib.util
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import time
import unittest
import types
from unittest.mock import patch

ASSETS=Path(__file__).resolve().parents[1]/'app/src/cortex/assets/cortex-foundation'
sys.path.insert(0,str(ASSETS))
from aksara_agent_protocol import VerificationStream
spec=importlib.util.spec_from_file_location('verify_agent',ASSETS/'aksara-agent-verify.py')
verify_agent=importlib.util.module_from_spec(spec);spec.loader.exec_module(verify_agent)


class VerificationTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory(prefix='cortex-verification-')
        self.root=Path(self.temp.name)
        self.previous=Path.cwd();os.chdir(self.root)
        self.bin=self.root/'bin';self.bin.mkdir()
        self.env=patch.dict(os.environ,HOME=str(self.root),HERMES_HOME=str(self.root/'.hermes'),
                            PATH=str(self.bin)+':'+os.environ['PATH'],XDG_CONFIG_HOME=str(self.root/'.config'),
                            XDG_DATA_HOME=str(self.root/'.local/share'),OPENAI_API_KEY='fixture-private-key')
        self.env.start()
        for name in ['opencode','hermes']:
            p=self.bin/name;p.write_text('#!/bin/sh\nexit 0\n');p.chmod(0o755)

    def tearDown(self):
        self.env.stop();os.chdir(self.previous);self.temp.cleanup()

    def stream(self,agent,events):
        stream=VerificationStream(agent)
        for event in events:stream.accept(json.dumps(event) if not isinstance(event,str) else event)
        return stream

    def test_forwarded_decision_reuses_inbox_and_refuses_duplicate_or_wrong_session(self):
        root=self.root/'.local/state/aksara-agents/jobs'
        root.mkdir(parents=True)
        job='a'*32
        nonce='b'*32
        for agent in ('hermes','opencode'):
            stem=agent+'-'+job
            record=root/(stem+'.json')
            record.write_text(json.dumps(dict(job_id=job,state='admitted',session_id='session-a')))
            decision=dict(agent=agent,job=job,nonce=nonce,session='session-a',choice='deny')
            def send(**changes):
                return subprocess.run([sys.executable,'-I',str(ASSETS/'aksara_approval_decision.py')],
                                      input=json.dumps(decision|changes),text=True,timeout=5).returncode
            target=root/(stem+'-decision-'+nonce+'.json')
            self.assertEqual(send(session='session-b'),65)
            self.assertFalse(target.exists())
            self.assertEqual(send(),0)
            self.assertEqual(send(choice='once'),65)
            self.assertEqual(json.loads(target.read_text()),dict(job=job,nonce=nonce,choice='deny'))
            record.unlink()
            self.assertEqual(send(nonce='c'*32),65)

    def test_bound_project_turn_protocol_and_recovery(self):
        # Feed vendor-shaped event fixtures through the real launcher, transport
        # and parser. This is not evidence of provider inference.
        entry=ASSETS/'aksara-workspace'
        def invoke(*args,stdin=''):
            return subprocess.run([sys.executable,'-I',str(entry),*args],input=stdin,
                                  text=True,capture_output=True,timeout=12)
        self.assertEqual(invoke('local','sample',str(self.root)).returncode,0)
        profile=json.loads(invoke('profiles').stdout)
        revision=profile['revision']
        import runpy
        module=runpy.run_path(str(entry))
        program=module['turn']
        from types import SimpleNamespace
        import contextlib,io
        for backend in ('opencode','hermes'):
            args=SimpleNamespace(name='sample',revision=revision,backend=backend,approval_job=None,session=None,mode='build')
            if backend=='opencode':
                rows=[{'type':'text','sessionID':'ses_test','part':{'text':'answer'}},
                      {'type':'step_finish','part':{'reason':'stop'}}]
            else:
                rows=[{'type':'system','session_id':'ses_test'},
                      {'type':'result','text':'answer','exit_code':0}]
            from unittest.mock import MagicMock
            def fixture(events):
                proc=MagicMock()
                proc.stdout=io.BytesIO(b''.join(json.dumps(row).encode()+b'\n' for row in events))
                proc.wait.return_value=0
                proc.poll.return_value=0
                proc.__enter__.return_value=proc
                return proc
            for kind in ('local','ssh'):
                output=io.StringIO()
                with patch.object(subprocess,'Popen',return_value=fixture(rows)) as launch,contextlib.redirect_stdout(output):
                    program(args,dict(kind=kind,path=str(self.root)))
                argv=launch.call_args.args[0]
                if kind=='local':
                    self.assertEqual(argv[:3],['/usr/local/bin/aksara-agents','headless',backend])
                    self.assertEqual(launch.call_args.kwargs['cwd'],str(self.root))
                else:
                    self.assertIn('dispatch',argv)
                    self.assertIn(revision,argv)
                self.assertEqual(json.loads(output.getvalue().splitlines()[-1])['answer'],'answer')
                self.assertEqual(invoke('last','sample',revision,backend).stdout.strip(),'ses_test')
            with patch.object(subprocess,'Popen',return_value=fixture(rows[:1])):
                with self.assertRaises(SystemExit) as error:program(args,dict(kind='ssh'))
                self.assertEqual(error.exception.code,70)
            args.session='ses_other'
            with patch.object(subprocess,'Popen',return_value=fixture(rows)):
                with self.assertRaises(ValueError):program(args,dict(kind='ssh'))
        self.assertEqual(invoke('remove','sample').returncode,0)
        self.assertFalse(list((self.root/'.local/state/aksara-workspaces').glob('session-*')))

    def test_banner_or_intermediate_step_cannot_pass(self):
        self.assertFalse(self.stream('opencode',['Install complete!','AKSARA_OK']).verified(0))
        text={'type':'text','part':{'text':'AKSARA_OK'}}
        for reason in ['tool-calls','length','error','unknown','']:
            self.assertFalse(self.stream('opencode',[text,{'type':'step_finish','part':{'reason':reason}}]).verified(0))
        complete=self.stream('opencode',[text,{'type':'step_finish','part':{'reason':'stop'}}])
        self.assertTrue(complete.verified(0));self.assertFalse(complete.verified(1))

    def test_hermes_requires_integer_zero_terminal_result(self):
        self.assertFalse(self.stream('hermes',[{'type':'text','text':'AKSARA_OK'}]).verified(0))
        for code in [None,False,'0',1]:
            self.assertFalse(self.stream('hermes',[{'type':'result','exit_code':code,'text':'AKSARA_OK'}]).verified(0))
        self.assertTrue(self.stream('hermes',[{'type':'result','exit_code':0,'text':'AKSARA_OK\n'}]).verified(0))

    def test_errors_cannot_be_overwritten_by_later_success(self):
        for agent in ['opencode','hermes']:
            success=[{'type':'text','part':{'text':'AKSARA_OK'}},{'type':'step_finish','part':{'reason':'stop'}}] if agent=='opencode' else [{'type':'result','exit_code':0,'text':'AKSARA_OK'}]
            self.assertFalse(self.stream(agent,[{'type':'error'}]+success).verified(0))
        self.assertFalse(self.stream('hermes',[{'type':'result','exit_code':1,'text':'partial'},
                                               {'type':'result','exit_code':0,'text':'AKSARA_OK'}]).verified(0))

    def test_empty_or_wrong_answer_never_verifies(self):
        for answer in ['', ' ', 'not AKSARA_OK', 'AKSARA_OK followed by text']:
            self.assertFalse(self.stream('hermes',[{'type':'result','exit_code':0,'text':answer}]).verified(0))
        self.assertFalse(self.stream('hermes',['[]','null','{bad json}']).verified(0))

    def test_workload_completion_session_and_tool_exits_are_actual_protocol_fields(self):
        stream=self.stream('opencode',[{'type':'tool_use','sessionID':'ses_fixture','part':{'tool':'shell','id':'call1',
            'state':{'status':'completed','input':{'command':'python3 -m unittest'},'metadata':{'exit':0}}}},
            {'type':'text','part':{'text':'Project repaired'}},{'type':'step_finish','part':{'reason':'stop'}}])
        self.assertTrue(stream.completed(0));self.assertFalse(stream.verified(0))
        self.assertEqual('ses_fixture',stream.session);self.assertEqual(0,stream.tools[0]['exit_code'])
        hermes=self.stream('hermes',[{'type':'tool_use','name':'terminal','input':{'command':'python3 -m unittest'}},
            {'type':'tool_result','name':'terminal','output':json.dumps({'exit_code':0,'output':'OK'})},
            {'type':'result','session_id':'session_fixture','exit_code':0,'text':'Review complete'}])
        self.assertTrue(hermes.completed(0));self.assertEqual(0,hermes.tools[0]['exit_code'])
        self.assertEqual('session_fixture',hermes.session)

    def test_overlapping_anonymous_tool_results_do_not_invent_command_exit_links(self):
        stream=self.stream('hermes',[{'type':'tool_use','name':'terminal','input':{'command':'first'}},
            {'type':'tool_use','name':'terminal','input':{'command':'second'}},
            {'type':'tool_result','name':'terminal','output':json.dumps({'exit_code':0})},
            {'type':'tool_result','name':'terminal','output':json.dumps({'exit_code':1})},
            {'type':'tool_use','name':'terminal','input':{'command':'third'}},
            {'type':'tool_result','name':'terminal','output':json.dumps({'exit_code':23})}])
        self.assertIsNone(stream.tools[0]['exit_code']);self.assertIsNone(stream.tools[1]['exit_code'])
        self.assertEqual(23,stream.tools[2]['exit_code'])

    def test_receipt_binds_binary_config_environment_and_workspace(self):
        marker=self.root/'ready'
        marker.touch();self.assertFalse(verify_agent.current('opencode',marker))
        verify_agent.publish('opencode',marker)
        self.assertTrue(verify_agent.current('opencode',marker))
        self.assertNotIn('fixture-private-key',marker.read_text())
        os.environ['OPENAI_API_KEY']='changed-fixture-key'
        self.assertFalse(verify_agent.current('opencode',marker))
        os.environ['OPENAI_API_KEY']='fixture-private-key'
        config=self.root/'.config/opencode/opencode.json';config.parent.mkdir(parents=True)
        config.write_text('{"model":"new/model"}')
        self.assertFalse(verify_agent.current('opencode',marker))
        verify_agent.publish('opencode',marker)
        self.assertTrue(verify_agent.current('opencode',marker))
        (self.bin/'opencode').write_text('#!/bin/sh\nexit 1\n')
        self.assertFalse(verify_agent.current('opencode',marker))
        verify_agent.publish('opencode',marker)
        folder=self.root/'other-project';folder.mkdir();os.chdir(folder)
        self.assertFalse(verify_agent.current('opencode',marker))

    def test_pm_dependency_selection_and_sqlite_credential_changes_invalidate(self):
        marker=self.root/'ready'
        verify_agent.publish('hermes',marker);self.assertTrue(verify_agent.current('hermes',marker))
        source=self.root/'.hermes/hermes-agent'
        key=__import__('hashlib').sha256(str(source.resolve()).encode()).hexdigest()[:16]
        facts=self.root/'.hermes/installs'/key/'facts.json';facts.parent.mkdir(parents=True)
        facts.write_text('{"packages":{"venv":{"environment":"new"}}}')
        self.assertFalse(verify_agent.current('hermes',marker))
        verify_agent.publish('opencode',marker)
        database=self.root/'.local/share/opencode/opencode-v2.db';database.parent.mkdir(parents=True)
        database.write_bytes(b'fixture database metadata')
        self.assertFalse(verify_agent.current('opencode',marker))

    def test_actual_child_exit_status_and_json_are_required(self):
        fixture=self.root/'fixture.py'
        fixture.write_text('import json\nprint(json.dumps({"type":"result","exit_code":0,"text":"AKSARA_OK"}))\n')
        log=self.root/'diagnostic.log'
        self.assertEqual(0,verify_agent.verify('hermes',[sys.executable,str(fixture)],log))
        self.assertIn('exit=0',log.read_text())
        fixture.write_text('print("AKSARA_OK")\n')
        self.assertEqual(70,verify_agent.verify('hermes',[sys.executable,str(fixture)]))
        fixture.write_text('import sys\nprint("Install complete!")\nsys.exit(23)\n')
        self.assertEqual(23,verify_agent.verify('hermes',[sys.executable,str(fixture)]))

    def test_diagnostic_publication_does_not_follow_symlink(self):
        keep=self.root/'keep';keep.write_text('preserve user data')
        log=self.root/'diagnostic.log';log.symlink_to(keep)
        self.assertEqual(70,verify_agent.verify('opencode',[sys.executable,'-c','print("AKSARA_OK")'],log))
        self.assertEqual('preserve user data',keep.read_text());self.assertFalse(log.is_symlink())

    def test_actual_cli_locking_standalone_and_health_contract(self):
        script=self.root/'aksara-agents'
        resilience=self.root/'aksara-resilience'
        verifier_path=self.root/'aksara-agent-verify.py'
        verifier_source=(ASSETS/'aksara-agent-verify.py').read_text().replace('/usr/local/bin/aksara-agents',str(script))
        verifier_source=verifier_source.replace('from aksara_agent_protocol import', 'sys.path.insert(0,'+repr(str(ASSETS))+')\nfrom aksara_agent_protocol import')
        verifier_path.write_text(verifier_source)
        verifier=str(verifier_path)
        resilience.write_text((ASSETS/'aksara-resilience').read_text().replace('/usr/local/bin/aksara-agent-verify.py',verifier))
        source=(ASSETS/'aksara-agents').read_text()
        source=source.replace('/usr/local/bin/aksara-resilience',str(resilience)).replace('/usr/local/bin/aksara-agents',str(script))
        source=source.replace('/usr/local/bin/aksara-agent-verify.py',verifier).replace('/usr/local/bin/aksara-supervisor.py',str(ASSETS/'aksara-supervisor.py'))
        script.write_text(source)
        executable=self.bin/'opencode'
        executable.write_text('''#!/usr/bin/env python3
import json,sys,os,time
from pathlib import Path
if '--version' in sys.argv: print('fixture');raise SystemExit(0)
if '--help' in sys.argv: print('--standalone');raise SystemExit(0)
Path('actual-argv.json').write_text(json.dumps(sys.argv[1:]))
if Path('wait-for-stop').exists():
 Path('child-pid').write_text(str(os.getpid()));time.sleep(30)
if not Path('allow-json').exists(): print('AKSARA_OK');raise SystemExit(0)
print(json.dumps({'type':'text','part':{'text':'AKSARA_OK'}}))
print(json.dumps({'type':'step_finish','part':{'reason':'stop'}}))
''')
        executable.chmod(0o755)
        def call(*args):
            return subprocess.run(['bash',str(script),*args],text=True,capture_output=True,timeout=12)
        marker=self.root/'.local/state/aksara-agents/ready-opencode'
        failed=call('test','opencode')
        self.assertEqual(70,failed.returncode,failed.stdout+failed.stderr);self.assertFalse(marker.exists())
        (self.root/'allow-json').touch()
        good=call('test','opencode')
        self.assertEqual(0,good.returncode,good.stdout+good.stderr);self.assertTrue(marker.is_file())
        argv=json.loads((self.root/'actual-argv.json').read_text())
        self.assertIn('--standalone',argv);self.assertIn('--format',argv);self.assertIn('json',argv)
        self.assertEqual(['--',__import__('aksara_agent_protocol').CHALLENGE],argv[-2:])
        self.assertIn('last inference passed',call('health','opencode').stdout)
        (self.root/'opencode.json').write_text('{"model":"changed"}')
        self.assertEqual('Installed',call('health','opencode').stdout.strip())
        (self.root/'wait-for-stop').touch()
        process=subprocess.Popen(['bash',str(script),'headless','opencode','run','--format','json','--','fixture'],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        try:
            until=time.monotonic()+5
            while not (self.root/'child-pid').exists() and time.monotonic()<until:time.sleep(.05)
            self.assertTrue((self.root/'child-pid').exists())
            child_pid=int((self.root/'child-pid').read_text())
            process.send_signal(signal.SIGINT)
            self.assertEqual(process.wait(timeout=7),130)
            with self.assertRaises(ProcessLookupError):os.kill(child_pid,0)
        finally:
            if process.poll() is None:process.kill();process.wait()
        (self.root/'wait-for-stop').unlink()
        self.assertEqual(call('headless','opencode','run','--','fixture').returncode,0)


    def test_temporary_storage_failure_does_not_leave_changed_signal_handlers(self):
        before=signal.getsignal(signal.SIGTERM)
        with patch.object(verify_agent.tempfile,'TemporaryFile',side_effect=OSError('fixture no storage')):
            self.assertEqual(1,verify_agent.verify('opencode',[sys.executable,'-c','print(42)']))
        self.assertIs(before,signal.getsignal(signal.SIGTERM))

    def test_native_hermes_completion_obeys_pinned_success_contract_and_lock(self):
        diagnose_spec=importlib.util.spec_from_file_location('hermes_diagnose',ASSETS/'aksara-hermes-diagnose.py')
        diagnose=importlib.util.module_from_spec(diagnose_spec);diagnose_spec.loader.exec_module(diagnose)
        modules={name:types.ModuleType(name) for name in (
            'pm','pm.environments','hermes_cli','hermes_cli.source_build','hermes_cli.source_completion',
            'hermes_cli.update_lock','hermes_cli.venv_sync')}
        modules['pm.environments'].activate_dependencies=lambda root:None
        build=modules['hermes_cli.source_build']
        modules['hermes_cli'].source_build=build
        completion=modules['hermes_cli.source_completion']
        pending=self.root/'pending'
        def run(healthy=True,busy=False,current=True,owed=False):
            calls=[]
            pending.write_text('pending')
            build.source_frontends=lambda root:('tui','web')
            class Lock:
                def __init__(self,install_root): self.holder='fixture owner';self.held=False
                def release(self):
                    self.held=False;calls.append('release')
            lock=Lock(self.root)
            modules['hermes_cli.update_lock'].UpdateLock=lambda **kw:lock
            modules['hermes_cli.update_lock'].describe_holder=str
            def acquire(obj,wait):
                self.assertIs(obj,lock);self.assertEqual(180,wait)
                obj.held=not busy
                return obj.held
            completion._acquire_waiting=acquire
            modules['pm'].venv_is_current=lambda **kw:current
            modules['hermes_cli.venv_sync'].completion_pending_path=lambda root:pending
            def clear(root):
                self.assertTrue(lock.held);calls.append('clear');pending.unlink()
            modules['hermes_cli.venv_sync'].clear_completion=clear
            def complete(root, **kwargs):
                self.assertTrue(lock.held)
                self.assertEqual((),build.source_frontends(root))
                self.assertEqual(('tui','web'),build.source_frontends(root/'other'))
                self.assertEqual('1',os.environ.get('HERMES_DISABLE_LAZY_INSTALLS'))
                self.assertEqual(0,kwargs['lock_wait'])
                calls.append('complete')
                if owed:kwargs['followups'].append(('fixture','failed'))
                return kwargs['completion_message'].startswith('✓') and healthy
            completion.complete_source_checkout=complete
            with patch.dict(sys.modules,modules), patch.object(sys,'argv',['fixture',str(self.root)]):
                previous_path=sys.path[:]
                try:
                    with self.assertRaises(SystemExit) as result:
                        exec(compile(diagnose.COMPLETE_NATIVE,'native-completion','exec'),{})
                finally:sys.path[:]=previous_path
            return result.exception.code,calls,pending.exists()
        self.assertEqual((0,['complete','clear','release'],False),run())
        self.assertEqual((1,['complete','release'],True),run(healthy=False))
        self.assertEqual((1,['complete','release'],True),run(current=False))
        self.assertEqual((1,['complete','release'],True),run(owed=True))
        self.assertEqual((75,[],True),run(busy=True))

    def test_prompt_transport_is_literal_stdin(self):
        fixture=self.root/'fixture.py'
        fixture.write_text('import json,sys\nfrom pathlib import Path\nPath(sys.argv[1]).write_text(sys.stdin.read())\nprint(json.dumps({"type":"result","exit_code":0,"text":"AKSARA_OK"}))\n')
        prompt=self.root/'prompt'
        self.assertEqual(0,verify_agent.verify('hermes',[sys.executable,str(fixture),str(prompt)]))
        from aksara_agent_protocol import CHALLENGE
        self.assertEqual(CHALLENGE,prompt.read_text())


if __name__=='__main__':unittest.main()
