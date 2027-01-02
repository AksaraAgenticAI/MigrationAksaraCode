"""Host fixtures for the pinned OpenCode API adapter. No provider calls."""
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import threading
import unittest
from types import SimpleNamespace
from unittest.mock import patch

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'app/src/cortex/assets/cortex-foundation'))
import aksara_opencode_bridge as bridge
import aksara_approval_decision as publisher

class Process:
    def __init__(self):self.stdin=io.BytesIO()
    def poll(self):return None
    def wait(self,timeout=None):return 0

class API:
    def __init__(self,save=None,auth=401):
        self.sid='ses_test';self.req=dict(sessionID=self.sid,id='per_test',action='shell',
            resources=['python3 -c "print(42)"'],save=['python3 -c *'] if save is None else save)
        self.rules=[dict(action='*',resource='*',effect='allow'),dict(action='read',resource='*.env',effect='ask')];self.after_rules=bridge.ASKED;self.absent=0
        self.calls=[];self.events=None;self.auth=auth;self.pending=False;self.after=[];self.before=[];self.project='0a1b'
    def stream(self,events):
        self.events=events;events.put({'type':'server.connected','data':{}})
        threading.Event().wait(5) # The connection stays open while the task runs.
    def event(self,kind,**data):self.events.put({'type':kind,'data':dict(sessionID=self.sid,**data)})
    def call(self,method,path,body=None,authenticated=True):
        self.calls.append((method,path,body,authenticated))
        if not authenticated:return self.auth
        base='/api/session/'+self.sid
        if path=='/api/info':return {'version':'2.4.0'}
        if path.startswith('/api/agent?'):
            self.absent-=1
            return {'data':[] if self.absent>1 else [{'id':'plan','permissions':[]},{'id':'build','permissions':self.rules+([] if self.absent>=0 else self.after_rules)}]}
        if path==base:return {} if method=='PATCH' else {'data':{'id':self.sid,'projectID':self.project}}
        if path=='/api/session/active':return {'data':{}}
        if path=='/api/session':return {'data':{'id':self.sid,'location':{'directory':os.path.realpath(os.getcwd())}}}
        if path==base+'/inbox':return {'data':[]}
        if path==base+'/permission':return {'data':[self.req] if self.pending else []}
        if path==base+'/permission/per_test':
            if not self.pending:raise bridge.Gone('OpenCode API HTTP 404')
            return {'data':self.req}
        if path==base+'/prompt':
            self.pending=True
            self.event('session.inbox.delivered',inboxID=body['id'])
            for kind,data in self.before:self.event(kind,**data)
            self.events.put({'type':'permission.asked','data':self.req})
            return {'data':{}}
        if path==base+'/permission/per_test/reply':
            self.pending=False
            for kind,data in self.after:self.event(kind,**data)
            if not self.after:
                self.event('session.text.ended',text='42')
                self.event('session.execution.succeeded')
            return {}
        if path.startswith(base+'/interrupt'):return {'interrupted':True}
        raise AssertionError((method,path))

class Test(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.env=patch.dict(os.environ,HOME=self.tmp.name,AKSARA_NATIVE_JOB_ID='a'*32)
        self.env.start()
    def tearDown(self):self.env.stop();self.tmp.cleanup()
    def scenario(self,api,choice,wait=0):
        events=[]
        def emit(kind,**data):
            events.append((kind,data))
            if data.get('subtype')=='cortex_approval':
                nonce=data['nonce'];job=data['job_id']
                path=bridge.path_for(job,nonce);temp=path.with_suffix('.temp')
                def decide():
                    temp.write_text(json.dumps(dict(job=job,nonce=nonce,choice=choice)));temp.replace(path)
                if choice is None:pass
                elif wait:threading.Timer(wait,decide).start()
                else:decide()
        args=SimpleNamespace(agent='build',model='openrouter/openrouter/free',session='',prompt='test')
        with patch.object(bridge.subprocess,'Popen',return_value=Process()),patch.object(bridge,'get_ready',return_value='http://127.0.0.1:1234'),patch.object(bridge,'API',return_value=api),patch.object(bridge,'emit',side_effect=emit):
            rc=bridge.run(args)
        return rc,events
    def permissions(self,api):
        paths=[c[1] for c in api.calls]
        self.assertLess(paths.index('/api/session/ses_test',paths.index('/api/session')+1),paths.index('/api/session/ses_test/prompt'))
        return next(c[2]['permissions'] for c in api.calls if c[0]=='PATCH')
    def test_the_session_asks_first_and_keeps_what_the_person_set(self):
        asks=[dict(action=a,resource=r,effect='ask') for a,r in (('shell','*'),('external_directory','*'),('edit','.git/*'),('edit','*/.git/*'))]
        self.assertIn(dict(action='read',resource='*/.env',effect='ask'),bridge.SENSITIVE)
        asks+=bridge.SENSITIVE+[dict(action='read',resource='*.env',effect='ask')]
        api=API();api.absent=4
        self.assertEqual(self.scenario(api,'once')[0],0)
        self.assertEqual(self.permissions(api),asks)
        own=[dict(action='shell',resource='make*',effect='allow'),dict(action='edit',resource='*',effect='deny'),dict(action='*',resource='x',effect='deny')]
        # Settings arrive after the built-in agents; an agent's own rules come last
        api=API();api.absent=2;api.rules=api.rules+own[:1];api.after_rules=bridge.ASKED+own[1:]
        self.scenario(api,'once')
        self.assertEqual(self.permissions(api),asks+own)
    def test_a_project_gives_its_words_to_the_engine_and_not_its_settings(self):
        project=Path(self.tmp.name,'work','repo');inner=project/'app'
        for folder in (inner,project/'.git',project/'.agents/skills',inner/'.opencode/plugins',inner/'.opencode/skill',project.parent/'.claude/skills'):folder.mkdir(parents=True)
        (project/'AGENTS.md').write_text('a');(project/'CLAUDE.md').write_text('c');(inner/'CLAUDE.md').write_text('c')
        (project.parent/'AGENTS.md').write_text('not of this project');(inner/'opencode.json').write_text('{}')
        with patch.dict(os.environ,OPENCODE_CONFIG_PROJECT_DISABLE='0',OPENCODE_SERVER_PASSWORD='x'):env=bridge.engine_environment(str(inner),'p')
        self.assertEqual((env['OPENCODE_DISABLE_PROJECT_CONFIG'],env['OPENCODE_PASSWORD']),('1','p'))
        self.assertFalse({'OPENCODE_CONFIG_PROJECT_DISABLE','OPENCODE_SERVER_PASSWORD'}&set(env))
        self.assertEqual(json.loads(env['OPENCODE_CONFIG_CONTENT']),{'permissions':bridge.ASKED,'instructions':[str(inner/'CLAUDE.md'),str(project/'AGENTS.md')],
            'skills':[str(inner/'.opencode/skill'),str(project/'.agents/skills')]})
    def test_only_complete_local_inspections_skip_the_card(self):
        for command,card in [('ls',False),('pwd',False),('ls && make',True),('ls ../',True),('git push',True),('npm test',True)]:
            api=API();api.req.update(resources=[command],source=dict(type='tool',id='c1',messageID='m'))
            api.before=[('session.tool.input.started',dict(id='c1',name='shell')),('session.tool.called',dict(id='c1',input={'command':command}))]
            rc,events=self.scenario(api,'once')
            self.assertEqual(rc,0)
            self.assertEqual(any(e.get('subtype')=='cortex_approval' for _,e in events),card,command)
    def test_git_helpers_and_different_directories_require_review(self):
        git=Path(self.tmp.name,'.git');run=lambda *words:subprocess.run(['git','-C',self.tmp.name,*words],check=True,capture_output=True)
        run('init')
        req=dict(action='shell',resources=['git diff'])
        inspect=lambda **kw:bridge.routine_inspection(req,dict(command='git diff',**kw),self.tmp.name)
        (git/'config').write_text('[core]\n filemode = true')
        self.assertTrue(inspect())
        self.assertFalse(inspect(workdir='..'))
        self.assertFalse(inspect(commandSuffix='other'))
        hook=git/'hooks/post-index-change';hook.parent.mkdir(exist_ok=True);hook.write_text('#!/bin/sh\n')
        self.assertFalse(inspect(),'refreshing the index runs this hook')
        hook.unlink();self.assertTrue(inspect())
        run('update-index','--add','--cacheinfo','160000,'+'1'*40+',inner')
        self.assertFalse(inspect(),'a repository inside has settings of its own')
        run('update-index','--force-remove','inner');self.assertTrue(inspect())
        (git/'config').write_text('[diff]\n external = helper')
        self.assertFalse(inspect())
    def test_the_card_shows_the_whole_command_and_the_file_behind_a_folder(self):
        for action,given,resources,expected in (
                ('shell',{'command':'make && ./run > log | cat'},['make','./run > log','cat'],'shell:\nmake && ./run > log | cat'),
                ('external_directory',{'path':'../near/note.txt'},['/near/*'],'external_directory:\n/near/*\n\n../near/note.txt'),
                ('shell',None,['make','cat'],'shell:\nmake\ncat')):
            api=API();api.req.update(action=action,resources=resources,source=dict(type='tool',id='c1',messageID='m'))
            if given:api.before=[('session.tool.called',dict(id='c1',input=given)),('session.tool.called',dict(id='c2',input={'command':'another'}))]
            rc,events=self.scenario(api,'once')
            self.assertEqual(rc,0)
            self.assertEqual([e['command'] for _,e in events if e.get('subtype')=='cortex_approval'],[expected])
    def test_exact_session_and_saved_pattern_reply(self):
        for choice,decision in [('always','always'),('once','once'),('deny','reject')]:
            api=API()
            rc,events=self.scenario(api,choice)
            self.assertEqual(rc,0)
            replies=[c for c in api.calls if c[1].endswith('/reply')]
            self.assertEqual(replies,[('POST','/api/session/ses_test/permission/per_test/reply',{'decision':decision},True)])
            shown=next(e for _,e in events if e.get('subtype')=='cortex_approval')
            self.assertIn('python3 -c *',shown['description'])
            self.assertTrue(shown['always_allowed'])
            self.assertTrue(any(e.get('subtype')=='cortex_approval_closed' for _,e in events))
            admitted=[e for _,e in events if e.get('subtype')=='cortex_opencode_admission']
            terminal=[e for _,e in events if e.get('subtype')=='cortex_opencode_terminal']
            self.assertEqual(len(admitted),1)
            self.assertEqual(len(terminal),1)
            self.assertEqual(admitted[0]['job_id'],'a'*32)
            for key in ('job_id','sessionID','admission_id'):
                self.assertEqual(admitted[0][key],terminal[0][key])
    def test_a_person_may_take_longer_than_the_poll_to_decide(self):
        api=API()
        rc,events=self.scenario(api,'once',wait=1.4)
        self.assertEqual(rc,0)
        self.assertEqual(sum(e.get('subtype')=='cortex_approval' for _,e in events),1)
    def test_one_tool_call_keeps_its_name_input_output_and_exit(self):
        api=API()
        api.after=[('session.tool.input.started',dict(id='c1',name='shell')),
            ('session.tool.called',dict(id='c1',input={'command':'make','description':'d'})),
            ('session.tool.input.started',dict(id='c2',name='write')),
            ('session.tool.called',dict(id='c2',input={'filePath':'a.txt','content':'x'*400000})),
            ('session.tool.success',dict(id='c1',content=[{'type':'text','text':'a'*5000+'END'}],metadata={'exit':2,'truncated':False,'status':'x'})),
            ('session.tool.failed',dict(id='c2',error={'type':'t','message':'disk full'})),
            ('session.text.ended',dict(text='one')),('session.text.ended',dict(text='two')),
            ('session.execution.succeeded',{})]
        rc,events=self.scenario(api,'once')
        self.assertEqual(rc,0)
        tools=[e['part'] for k,e in events if k=='tool_use']
        self.assertEqual([(t['callID'],t['tool'],t['state']['status']) for t in tools],
            [('c1','shell','running'),('c1','shell','running'),('c2','write','running'),('c2','write','running'),('c1','shell','completed'),('c2','write','error')])
        self.assertEqual(tools[4]['state']['input'],{'command':'make'})
        self.assertEqual(tools[4]['state']['metadata'],{'exit':2,'truncated':False})
        self.assertTrue(tools[4]['state']['output'].endswith('END'))
        self.assertIn('disk full',tools[5]['state']['output'])
        self.assertLess(max(len(json.dumps(t)) for t in tools),4000)
        self.assertEqual(''.join(e['part']['text'] for k,e in events if k=='text'),'one\n\ntwo')
    def test_finished_tool_work_needs_no_closing_sentence_but_silence_is_no_outcome(self):
        done=[('session.tool.called',dict(id='c1',name='write',input={})),('session.tool.success',dict(id='c1')),('session.execution.succeeded',{})]
        for after,expected in ((done,0),(done[-1:],70)):
            api=API();api.after=after
            self.assertEqual(self.scenario(api,'once')[0],expected)
    def test_a_missed_poll_does_not_end_the_task_and_a_dead_api_does(self):
        class Slow(API):
            def __init__(self,failures):super().__init__();self.failures=failures
            def call(self,method,path,body=None,authenticated=True):
                if path.endswith('/permission') and self.pending and self.failures:
                    self.failures-=1;raise TimeoutError('timed out')
                return super().call(method,path,body,authenticated)
        self.assertEqual(self.scenario(Slow(2),'once',wait=2.5)[0],0)
        with self.assertRaises(TimeoutError):self.scenario(Slow(99),None)
    def test_a_provider_failure_is_settled_with_its_kind_and_no_message(self):
        api=API()
        problem=dict(type='provider.auth',status=401,message='Invalid key sk-secret',response='sk-secret')
        api.after=[('session.step.failed',dict(error=problem)),('session.execution.failed',dict(error=problem))]
        rc,events=self.scenario(api,'once')
        self.assertEqual(rc,1)
        self.assertEqual([e['error'] for k,e in events if k=='error'],[{'type':'provider.auth','status':401}])
        self.assertNotIn('sk-secret',json.dumps(events))
    def test_a_request_that_cannot_be_shown_is_refused_and_the_task_goes_on(self):
        api=API();api.req=dict(api.req,resources=['echo \u202e hidden'])
        rc,events=self.scenario(api,'always')
        self.assertEqual(rc,0)
        self.assertEqual([c[2]['decision'] for c in api.calls if c[1].endswith('/reply')],['reject'])
        self.assertFalse(any(e.get('subtype')=='cortex_approval' for _,e in events))
    def test_an_approval_nobody_can_answer_any_more_ends_the_task(self):
        with patch.object(bridge,'client_gone',return_value=True):
            with self.assertRaisesRegex(bridge.BridgeError,'Client disconnected'):self.scenario(API(),None)
    def test_finite_main_chat_never_approves_tools(self):
        api=API()
        with patch.dict(os.environ,AKSARA_NATIVE_FINITE='1'):
            with self.assertRaisesRegex(bridge.BridgeError,'requires interactive Code'):
                self.scenario(api,'always')
        self.assertFalse(any(c[1].endswith('/reply') for c in api.calls))
        self.assertTrue(any('/interrupt?resume=false' in c[1] for c in api.calls))
    def test_always_not_offered_cannot_be_sent(self):
        api=API(save=[])
        with self.assertRaises(ValueError):self.scenario(api,'always')
        self.assertFalse(any(c[1].endswith('/reply') for c in api.calls))
    def test_always_is_offered_only_for_a_scope_that_can_be_kept(self):
        for project,save,offered in [('0a1b',['make *'],True),('global',['make *'],False),(None,['make *'],False),('0a1b',['*'],False),('0a1b',['make *','*'],False)]:
            api=API(save=save);api.project=project
            rc,events=self.scenario(api,'once')
            shown=next(e for _,e in events if e.get('subtype')=='cortex_approval')
            self.assertEqual((rc,shown['always_allowed']),(0,offered),(project,save))
            self.assertEqual('One-time' in shown['description'],not offered)
            if not offered:
                api=API(save=save);api.project=project
                with self.assertRaises(ValueError):self.scenario(api,'always')
    def test_saved_answers_are_listed_with_their_folder_and_taken_back(self):
        rows=[dict(id='psv_1',projectID='p',action='shell',resource='make *'),dict(id='psv_2',projectID='q',action='shell',resource='ls *')]
        class Saved:
            def call(self,method,path,body=None,authenticated=True):
                if not authenticated:return 401
                if method=='DELETE':rows[:]=[r for r in rows if path!='/api/permission/saved/'+r['id']];return {}
                if path=='/api/project':return [dict(id='p',canonical='/work/app'),dict(id='q',worktree='/work/b')]
                # The real engine answers for one project, and for its own folder when none is named.
                return {'data':[r for r in rows if path=='/api/permission/saved?projectID='+r['projectID']]}
        def listed(*forget):
            events=[]
            with patch.object(bridge.subprocess,'Popen',return_value=Process()),patch.object(bridge,'get_ready',return_value='http://127.0.0.1:1'),patch.object(bridge,'API',return_value=Saved()),patch.object(bridge,'emit',side_effect=lambda kind,**data:events.append((kind,data))):
                self.assertEqual(bridge.saved_answers(*forget),0)
            self.assertEqual(events.pop()[0],'saved_end')
            return [(e['id'],e['folder']) for _,e in events]
        self.assertEqual(listed(),[('psv_1','/work/app'),('psv_2','/work/b')])
        self.assertEqual(listed('psv_1'),[('psv_2','/work/b')])
        with self.assertRaises(ValueError):listed('../x')
    def test_no_auth_no_prompt(self):
        api=API(auth=200)
        with self.assertRaises(RuntimeError):self.scenario(api,'always')
        self.assertFalse(any(c[1].endswith('/prompt') for c in api.calls))
    def test_non_loopback_and_truncated_permission_rejected(self):
        with self.assertRaises(ValueError):bridge.API('http://example.com:1234','x')
        with self.assertRaises(ValueError):bridge.approval_fields(dict(API().req,resources=['x'*8001]))
        with self.assertRaises(ValueError):bridge.approval_fields(dict(API().req,id='../other'))
    def test_length_is_counted_as_android_counts_it(self):
        fields=lambda n,save=0:bridge.approval_fields(dict(API().req,action='bash',resources=['\U0001f600'*n],save=['\U0001f600'*save] if save else []))
        # 'bash:' and a line break are six characters; an emoji is two UTF-16 units. Android shows at most 8000.
        self.assertEqual(len(fields(3997)[-2].encode('utf-16-le'))//2,8000)
        with self.assertRaises(ValueError):fields(3998)
        with self.assertRaises(ValueError):fields(4500)
        head=len('Saved permission patterns:\n')
        fields(1,(2000-head)//2)
        with self.assertRaises(ValueError):fields(1,(2000-head)//2+1)
    def test_half_a_character_is_refused_instead_of_breaking_the_output(self):
        with self.assertRaises(ValueError):bridge.approval_fields(dict(API().req,resources=['echo \ud800']))
    def test_a_decision_stays_taken_until_the_task_ends(self):
        def publish(job,nonce,choice):
            row=dict(agent='opencode',job=job,nonce=nonce,session='ses_test',choice=choice)
            with patch.object(sys,'stdin',SimpleNamespace(buffer=io.BytesIO(json.dumps(row).encode()))):
                try:return publisher.main()
                except OSError:return 65 # As its command line reports it.
        job='a'*32;late=[]
        original=bridge.read_decision
        def read(j,n):
            choice=original(j,n)
            if choice is not None:late.append(publish(j,n,'deny'))
            return choice
        with patch.object(bridge,'read_decision',side_effect=read):rc,events=self.scenario(API(),'once')
        self.assertEqual(rc,0)
        self.assertEqual(late,[65])
        nonce=next(e['nonce'] for _,e in events if e.get('subtype')=='cortex_approval')
        self.assertEqual(publish(job,nonce,'deny'),65)
        self.assertEqual(list(bridge.path_for(job).parent.iterdir()),[])

if __name__=='__main__':unittest.main()
