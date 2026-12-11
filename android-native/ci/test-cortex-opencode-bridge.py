"""Host fixtures for the pinned OpenCode API adapter. No provider calls."""
import io
import json
import os
from pathlib import Path
import sys
import tempfile
import unittest
from types import SimpleNamespace
from unittest.mock import patch

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'app/src/cortex/assets/cortex-foundation'))
import aksara_opencode_bridge as bridge

class Process:
    def __init__(self):self.stdin=io.BytesIO()
    def poll(self):return None
    def wait(self,timeout=None):return 0

class API:
    def __init__(self,save=None,auth=401):
        self.sid='ses_test';self.req=dict(sessionID=self.sid,id='per_test',action='shell',
            resources=['python3 -c "print(42)"'],save=['python3 -c *'] if save is None else save)
        self.calls=[];self.events=None;self.auth=auth;self.pending=False
    def stream(self,events):
        self.events=events;events.put({'type':'server.connected','data':{}})
    def event(self,kind,**data):self.events.put({'type':kind,'data':dict(sessionID=self.sid,**data)})
    def call(self,method,path,body=None,authenticated=True):
        self.calls.append((method,path,body,authenticated))
        if not authenticated:return self.auth
        base='/api/session/'+self.sid
        if path=='/api/info':return {'version':'2.4.0'}
        if path=='/api/session/active':return {'data':{}}
        if path=='/api/session':return {'data':{'id':self.sid,'location':{'directory':os.path.realpath(os.getcwd())}}}
        if path==base+'/inbox':return {'data':[]}
        if path==base+'/permission':return {'data':[self.req] if self.pending else []}
        if path==base+'/permission/per_test':return {'data':self.req}
        if path==base+'/prompt':
            self.pending=True
            self.event('session.inbox.delivered',inboxID=body['id'])
            self.events.put({'type':'permission.asked','data':self.req})
            return {'data':{}}
        if path==base+'/permission/per_test/reply':
            self.pending=False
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
    def scenario(self,api,choice):
        events=[]
        def emit(kind,**data):
            events.append((kind,data))
            if data.get('subtype')=='cortex_approval':
                nonce=data['nonce'];job=data['job_id']
                bridge.path_for(job,nonce).write_text(json.dumps(dict(job=job,nonce=nonce,choice=choice)))
        args=SimpleNamespace(agent='build',model='openrouter/openrouter/free',session='',prompt='test')
        with patch.object(bridge.subprocess,'Popen',return_value=Process()),patch.object(bridge,'get_ready',return_value='http://127.0.0.1:1234'),patch.object(bridge,'API',return_value=api),patch.object(bridge,'emit',side_effect=emit):
            rc=bridge.run(args)
        return rc,events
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
    def test_no_auth_no_prompt(self):
        api=API(auth=200)
        with self.assertRaises(RuntimeError):self.scenario(api,'always')
        self.assertFalse(any(c[1].endswith('/prompt') for c in api.calls))
    def test_non_loopback_and_truncated_permission_rejected(self):
        with self.assertRaises(ValueError):bridge.API('http://example.com:1234','x')
        with self.assertRaises(ValueError):bridge.approval_fields(dict(API().req,resources=['x'*8001]))
        with self.assertRaises(ValueError):bridge.approval_fields(dict(API().req,id='../other'))
    def test_one_use_receipt(self):
        job='a'*32;nonce='b'*32
        path=bridge.path_for(job,nonce);path.write_text(json.dumps(dict(job=job,nonce=nonce,choice='always')))
        self.assertEqual(bridge.read_decision(job,nonce),'always')
        self.assertIsNone(bridge.read_decision(job,nonce))

if __name__=='__main__':unittest.main()
