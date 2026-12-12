#!/usr/bin/env python3
"""OpenCode v2.4.0 private API client for Cortex's explicit native approvals.
The normal noninteractive runner answers permission requests itself; do not run it alongside this client.
No global permission overrides, no shared server attach, no automatic replay.
"""
import argparse
import base64
import http.client
import json
import os
from pathlib import Path
import queue
import re
import secrets
import signal
import subprocess
import sys
import tempfile
import threading
import time
from urllib.parse import urlsplit

JOB=re.compile(r'[a-f0-9]{32}')
SID=re.compile(r'ses[A-Za-z0-9_.-]{1,156}')
PID=re.compile(r'per[A-Za-z0-9_.-]{1,156}')
LIMIT=2*1024*1024

class BridgeError(RuntimeError):pass

def emit(kind,**data):
    print(json.dumps({'type':kind,**data},ensure_ascii=False),flush=True)

def path_for(job,nonce=None):
    if not JOB.fullmatch(job) or nonce is not None and not JOB.fullmatch(nonce):
        raise ValueError('Invalid job identity')
    directory=Path.home()/'.local/state/aksara-agents/jobs'
    directory.mkdir(parents=True,exist_ok=True,mode=0o700)
    if directory.is_symlink():raise ValueError('Unsafe job directory')
    return directory/('opencode-'+job+('-decision-'+nonce if nonce else '')+'.json')

def write_job(job,sid):
    path=path_for(job)
    with tempfile.NamedTemporaryFile('w',dir=path.parent,prefix='.opencode-job-',delete=False) as out:
        tmp=Path(out.name)
        json.dump(dict(schema=1,job_id=job,state='admitted',session_id=sid),out)
    try:os.replace(tmp,path)
    finally:tmp.unlink(missing_ok=True)

def read_decision(job,nonce):
    import stat
    path=path_for(job,nonce)
    try:fd=os.open(path,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    except FileNotFoundError:return None
    try:
        info=os.fstat(fd)
        if not stat.S_ISREG(info.st_mode) or info.st_size>512:raise ValueError('Invalid decision file')
        with os.fdopen(fd,'rb',closefd=False) as f:row=json.loads(f.read(513))
        if row.get('job')!=job or row.get('nonce')!=nonce or row.get('choice') not in ('once','always','deny'):
            raise ValueError('Invalid decision')
        return row['choice']
    finally:
        os.close(fd);path.unlink(missing_ok=True)

def approval_fields(req):
    sid=req.get('sessionID');rid=req.get('id');action=req.get('action')
    resources=req.get('resources');save=req.get('save',[])
    if (not isinstance(sid,str) or not SID.fullmatch(sid) or not isinstance(rid,str) or not PID.fullmatch(rid)
        or not isinstance(action,str) or not action or not isinstance(resources,list) or not resources
        or not isinstance(save,list) or not all(isinstance(x,str) for x in resources+save)):
        raise ValueError('Unsupported permission request')
    command=action+':\n'+'\n'.join(resources)
    description=('Saved permission patterns:\n'+'\n'.join(save)) if save else 'One-time permission only'
    if len(command)>8000 or len(description)>2000 or any(ord(c)<32 and c not in '\n\t' for c in command+description):
        raise ValueError('Permission cannot be displayed completely')
    return sid,rid,action,tuple(resources),tuple(save),command,description

class API:
    def __init__(self,url,password):
        u=urlsplit(url)
        if u.scheme!='http' or u.hostname!='127.0.0.1' or not u.port or u.username or u.password or u.path not in ('','/') or u.query or u.fragment:
            raise ValueError('Unexpected private server address')
        self.port=u.port
        self.auth='Basic '+base64.b64encode(('opencode:'+password).encode()).decode()
    def connection(self,timeout=15):return http.client.HTTPConnection('127.0.0.1',self.port,timeout=timeout)
    def call(self,method,path,body=None,authenticated=True):
        conn=self.connection()
        try:
            headers={'Accept':'application/json'}
            if authenticated:headers['Authorization']=self.auth
            if body is not None:headers['Content-Type']='application/json'
            conn.request(method,path,None if body is None else json.dumps(body),headers)
            response=conn.getresponse()
            raw=response.read(LIMIT+1)
            if len(raw)>LIMIT:raise BridgeError('API response exceeds limit')
            if not authenticated:return response.status
            if response.status not in (200,201,202,204):raise BridgeError('OpenCode API HTTP '+str(response.status))
            return json.loads(raw) if raw else {}
        finally:conn.close()
    def stream(self,events):
        conn=self.connection(timeout=120)
        try:
            conn.request('GET','/api/event',headers={'Authorization':self.auth,'Accept':'text/event-stream'})
            response=conn.getresponse()
            if response.status!=200:raise BridgeError('Event subscription refused')
            data=[]
            while True:
                line=response.readline(262145)
                if not line or len(line)>262144:raise BridgeError('Event stream disconnected or oversized')
                if line.startswith(b'data:'):
                    data.append(line[5:].lstrip())
                    if sum(map(len,data))>262144:raise BridgeError('Event exceeds limit')
                elif not line.strip() and data:
                    events.put(json.loads(b''.join(data)),timeout=5);data=[]
        except Exception:
            try:events.put(None,timeout=1)
            except queue.Full:pass
        finally:conn.close()

def get_ready(proc):
    ready=queue.Queue(1)
    def drain():
        first=proc.stdout.readline(4097)
        try:ready.put(json.loads(first) if 0<len(first)<=4096 else None)
        except Exception:ready.put(None)
        while proc.stdout.read(8192):pass
    threading.Thread(target=drain,daemon=True).start()
    result=ready.get(timeout=45)
    if not isinstance(result,dict):raise BridgeError('Private server handshake failed')
    return result['url']

def owned_session(api,root,sid,workspace):
    seen=set()
    while sid not in seen and len(seen)<16:
        if not SID.fullmatch(sid):return False
        if sid==root:return True
        seen.add(sid)
        row=api.call('GET','/api/session/'+sid)['data']
        if os.path.realpath(row['location']['directory'])!=workspace:return False
        sid=row.get('parentID') or ''
    return False

def run(args):
    job=os.environ.get('AKSARA_NATIVE_JOB_ID','')
    if not JOB.fullmatch(job):raise ValueError('Missing native job ID')
    finite=os.environ.get('AKSARA_NATIVE_FINITE')=='1'
    workspace=os.path.realpath(os.getcwd())
    password=secrets.token_urlsafe(32)
    env=dict(os.environ,OPENCODE_PASSWORD=password)
    env.pop('OPENCODE_SERVER_PASSWORD',None)
    proc=subprocess.Popen(['opencode','serve','--stdio','--hostname','127.0.0.1','--port','0'],
        env=env,stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL)
    api=None;sid=None;admitted=False;settled=False;nonce=None
    stop=[False]
    def cancel(sig,frame):stop[0]=True
    previous={s:signal.signal(s,cancel) for s in (signal.SIGINT,signal.SIGTERM)}
    try:
        api=API(get_ready(proc),password)
        if api.call('GET','/api/session/active',authenticated=False) not in (401,403):
            raise BridgeError('Private API authentication not enforced')
        api.call('GET','/api/info')
        payload={'location':{'directory':workspace},'agent':args.agent}
        if args.model:
            provider,model=args.model.split('/',1)
            payload['model']={'providerID':provider,'id':model}
        if args.session:
            if not SID.fullmatch(args.session):raise ValueError('Invalid session ID')
            row=api.call('GET','/api/session/'+args.session)['data']
        else:row=api.call('POST','/api/session',payload)['data']
        sid=row['id']
        if not SID.fullmatch(sid) or os.path.realpath(row['location']['directory'])!=workspace:
            raise BridgeError('Session workspace mismatch')
        base='/api/session/'+sid
        if sid in api.call('GET','/api/session/active')['data'] or api.call('GET',base+'/inbox')['data'] or api.call('GET',base+'/permission')['data']:
            raise BridgeError('Existing session is not idle; inspect it before resuming')
        if args.session:
            api.call('POST',base+'/agent',{'agent':args.agent})
            if args.model:api.call('POST',base+'/model',{'model':payload['model']})
        write_job(job,sid)
        emit('system',subtype='cortex_opencode_session',job_id=job,sessionID=sid)
        events=queue.Queue(256)
        stream_thread=threading.Thread(target=api.stream,args=(events,),daemon=True)
        stream_thread.start()
        ready=events.get(timeout=30)
        if not ready or ready.get('type')!='server.connected':raise BridgeError('Event handshake failed')
        mid='msg_'+secrets.token_hex(16)
        # Subscribe first; a turn is attributable only after its exact inbox delivery event.
        admitted=True
        api.call('POST',base+'/prompt',{'id':mid,'text':args.prompt,'delivery':'steer'})
        delivered=False;requests=[];handled=set();active=None;answer=[]
        deadline=time.monotonic()+1800
        next_poll=0
        while time.monotonic()<deadline and not stop[0]:
            if proc.poll() is not None:raise BridgeError('Private server exited')
            try:event=events.get(timeout=.15)
            except queue.Empty:
                if not stream_thread.is_alive():raise BridgeError('Event stream ended without settlement')
                event={}
            if event is None:raise BridgeError('Event stream lost; no automatic replay')
            kind=event.get('type');data=event.get('data') or {};owner=data.get('sessionID')
            if kind=='permission.asked' and delivered and isinstance(owner,str) and owned_session(api,sid,owner,workspace):
                if data.get('id') not in handled and not any(x.get('id')==data.get('id') for x in requests):
                    requests.append(data)
            if owner==sid:
                if kind=='session.inbox.delivered' and data.get('inboxID')==mid and not delivered:
                    delivered=True
                    emit('system',subtype='cortex_opencode_admission',job_id=job,sessionID=sid,admission_id=mid)
                if delivered and kind=='session.text.ended' and isinstance(data.get('text'),str):
                    answer.append(data['text']);emit('text',sessionID=sid,part={'text':data['text']})
                if delivered and kind=='session.step.started':emit('step_start',sessionID=sid)
                if delivered and kind in ('session.tool.input.started','session.tool.called','session.tool.success','session.tool.failed'):
                    state={'status':{'session.tool.success':'completed','session.tool.failed':'error'}.get(kind,'running')}
                    if isinstance(data.get('input'),dict):state['input']=data['input']
                    if isinstance(data.get('metadata'),dict):state['metadata']=data['metadata']
                    emit('tool_use',sessionID=sid,part={'tool':data.get('name','tool'),'state':state})
                if delivered and kind in ('session.execution.succeeded','session.execution.failed','session.execution.interrupted'):
                    settled=True
                    success=kind=='session.execution.succeeded' and active is None and not requests
                    emit('system',subtype='cortex_opencode_terminal',job_id=job,sessionID=sid,admission_id=mid,exit_code=0 if success else 1)
                    return 0 if success and answer else 70
            if not delivered:continue
            # Poll authoritative root requests as a second path for missed ephemeral notifications.
            if time.monotonic()>=next_poll:
                next_poll=time.monotonic()+1
                for req in api.call('GET',base+'/permission')['data']:
                    if req.get('id') not in handled and not any(x.get('id')==req.get('id') for x in requests):
                        requests.append(req)
            if active is None and requests:
                if finite or os.environ.get('AKSARA_NATIVE_TEST')=='1':
                    emit('system',subtype='cortex_opencode_permission_required',job_id=job,sessionID=sid,admission_id=mid)
                    raise BridgeError('Tool permission requires interactive Code; no approval granted')
                req=requests.pop(0);fields=approval_fields(req);owner,rid,*_=fields
                if not owned_session(api,sid,owner,workspace):raise BridgeError('Unowned approval')
                current=api.call('GET','/api/session/'+owner+'/permission/'+rid)['data']
                if approval_fields(current)!=fields:raise BridgeError('Permission identity changed')
                nonce=secrets.token_hex(16);active=(fields,nonce,time.monotonic()+90)
                emit('system',subtype='cortex_approval',job_id=job,nonce=nonce,sessionID=sid,prompt_id=rid,
                    command=fields[-2],description=fields[-1],always_allowed=bool(fields[4]))
            if active:
                fields,n,expires=active;owner,rid,*_=fields
                if time.monotonic()>=expires:raise TimeoutError('Approval expired')
                choice=read_decision(job,n)
                if choice is not None:
                    if choice=='always' and not fields[4]:raise ValueError('Persistent approval not offered')
                    endpoint='/api/session/'+owner+'/permission/'+rid
                    if approval_fields(api.call('GET',endpoint)['data'])!=fields:raise BridgeError('Permission changed')
                    api.call('POST',endpoint+'/reply',{'decision':'reject' if choice=='deny' else choice})
                    handled.add(rid);active=None
                    emit('system',subtype='cortex_approval_closed',job_id=job,nonce=n,sessionID=sid);nonce=None
        return 130 if stop[0] else 124
    finally:
        if nonce:path_for(job,nonce).unlink(missing_ok=True)
        if api and sid and admitted and not settled:
            try:api.call('POST','/api/session/'+sid+'/interrupt?resume=false')
            except Exception:pass
        if proc.stdin:proc.stdin.close() # official stdio ownership lease
        try:proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.terminate()
            try:proc.wait(timeout=3)
            except subprocess.TimeoutExpired:proc.kill();proc.wait()
        if sid:path_for(job).unlink(missing_ok=True)
        for sig,handler in previous.items():signal.signal(sig,handler)

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--format',choices=['json'],required=True)
    parser.add_argument('--agent',choices=['plan','build'],required=True)
    parser.add_argument('--model',default='')
    parser.add_argument('--session',default='')
    parser.add_argument('--prompt-stdin',action='store_true')
    parser.add_argument('prompt',nargs='?')
    try:
        args=parser.parse_args()
        if args.prompt_stdin:
            if args.prompt is not None:raise ValueError("Duplicate prompt")
            args.prompt=sys.stdin.read(16001)
        if args.prompt is None or (args.prompt_stdin and not 0<len(args.prompt)<=16000):raise ValueError("Invalid prompt")
        return run(args)
    except Exception as exc:
        # No raw request bodies, provider credentials, or HTTP auth data in logs.
        print('OpenCode native API: '+(str(exc) if isinstance(exc,BridgeError) else type(exc).__name__),file=sys.stderr,flush=True)
        return 70

if __name__=='__main__':sys.exit(main())
