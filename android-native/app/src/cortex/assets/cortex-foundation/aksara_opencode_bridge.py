#!/usr/bin/env python3
"""OpenCode v2.4.0 private API client for Cortex's explicit native approvals.
The normal noninteractive runner answers permission requests itself; do not run it alongside this client.
The task's own session asks before commands beyond bounded inspection and before anything outside the project; the person's own OpenCode
settings and saved "Always" answers still count, the project's do not. No shared server attach, no automatic replay.
"""
import argparse
import base64
import fcntl
import http.client
import json
import os
from pathlib import Path
import queue
import re
import secrets
import select
import signal
import subprocess
import sys
import tempfile
import threading
import time
import unicodedata
from urllib.parse import urlencode, urlsplit

JOB=re.compile(r'[a-f0-9]{32}')
SID=re.compile(r'ses[A-Za-z0-9_.-]{1,156}')
PID=re.compile(r'per[A-Za-z0-9_.-]{1,156}')
SAVED=re.compile(r'psv_[A-Za-z0-9]{1,80}')
LIMIT=2*1024*1024
# One event can hold a whole written file. It is read here in full and passed on only as bounded evidence.
EVENT_LIMIT=32*1024*1024
TEXT_CHUNK=30000
UNSHOWN='Refused: this request is too long or has invisible characters, so it cannot be shown to the user in full. Use a shorter request with visible characters only.'

class BridgeError(RuntimeError):pass
class Gone(BridgeError):pass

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

def close_job(job):
    """End the job: no decision is accepted for it any more, and none of its decisions stay behind."""
    path=path_for(job)
    folder=os.open(path.parent,os.O_RDONLY|os.O_DIRECTORY)
    try:
        fcntl.flock(folder,fcntl.LOCK_EX)
        path.unlink(missing_ok=True)
        for old in path.parent.glob(path.stem+'-decision-*.json'):old.unlink(missing_ok=True)
    finally:os.close(folder)

def read_decision(job,nonce):
    """The decision file stays until the job ends, so a late second answer finds its place taken."""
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
        os.close(fd)

def clipped(value,head,tail):
    return value if len(value)<=head+tail else value[:head]+'\n…\n'+value[-tail:]

def tool_state(kind,call,data):
    """One tool call as bounded evidence: what it was asked, what it printed, how it ended."""
    state={'status':{'session.tool.success':'completed','session.tool.failed':'error'}.get(kind,'running')}
    shown={}
    for key in ('command','filePath','file_path','path','workdir','cwd'):
        value=call['input'].get(key)
        if isinstance(value,str):shown[key]=value[:8000 if key=='command' else 1000]
    if shown:state['input']=shown
    output='\n'.join(part['text'] for part in data.get('content') or []
        if isinstance(part,dict) and isinstance(part.get('text'),str))
    problem=data.get('error')
    if kind=='session.tool.failed' and isinstance(problem,dict) and isinstance(problem.get('message'),str):
        output='\n'.join(filter(None,(output,problem['message'])))
    if output:state['output']=clipped(output,500,1500)
    metadata=data.get('metadata')
    if isinstance(metadata,dict):
        metadata={k:metadata[k] for k in ('exit','truncated') if isinstance(metadata.get(k),(int,bool))}
        if metadata:state['metadata']=metadata
    return state

def provider_error(value):
    """Kind and HTTP status only: a provider's message or body can repeat the key it refused."""
    value=value if isinstance(value,dict) else {}
    kind=value.get('type');status=value.get('status')
    return {'type':kind if isinstance(kind,str) and re.fullmatch(r'[A-Za-z0-9_.-]{1,80}',kind) else 'unknown',
        **({'status':status} if type(status) is int else {})}

def client_gone(watch):
    """The reader of a pipe closed it, such as a dropped SSH connection. A file has no reader to lose."""
    return watch is not None and any(flags&(select.POLLERR|select.POLLHUP) for _,flags in watch.poll(0))

def output_watch():
    import stat
    try:
        fd=sys.stdout.fileno();mode=os.fstat(fd).st_mode
        if not (stat.S_ISFIFO(mode) or stat.S_ISSOCK(mode)):return None
        watch=select.poll();watch.register(fd,0);return watch
    except (OSError,ValueError):return None

def shown_length(value):
    """Android counts UTF-16 units; its limits are the ones a request has to fit."""
    return len(value.encode('utf-16-le','surrogatepass'))//2

def tool_words(given):
    """The command or path a tool was called with, as the model wrote it."""
    return next((given[key] for key in ('command','path','filePath') if isinstance(given.get(key),str) and given[key]),'')

# Decide against the complete tool input AND the permission read back from the engine.
# Never turn a command prefix or a project-provided config into standing permission.
INSPECTIONS=frozenset(('pwd','ls','ls -l','ls -a','ls -la','ls -al','git status','git status --short',
    'git diff','git diff --stat','git diff --cached','git diff --cached --stat','git branch --show-current'))

def routine_inspection(req,given,workspace):
    if req.get('action')!='shell' or not given or set(given)-{'command','description','timeout','workdir'}:return False
    command=given.get('command')
    if not isinstance(command,str) or command not in INSPECTIONS or req.get('resources')!=[command]:return False
    if given.get('workdir') not in (None,'.',workspace):return False
    if not command.startswith('git '):return True
    # A repository may specify executable helpers and filters. Limit automatic Git to ordinary local repos.
    root=Path(workspace)/'.git'
    config=root/'config'
    try:
        if root.is_symlink() or not root.is_dir() or config.is_symlink() or not config.is_file():return False
        if (root/'config.worktree').exists() or (root/'commondir').exists() or config.stat().st_size>65536:return False
        for line in config.read_text().splitlines():
            line=line.strip().lower()
            if not line or line.startswith(('#',';')):continue
            if line.endswith(chr(92)):return False
            if line.startswith('['):
                if not re.fullmatch(r'\[(core|user|remote "[^"]+"|branch "[^"]+")\]',line):return False
            elif line.split('=',1)[0].strip() not in ('repositoryformatversion','filemode','bare','logallrefupdates',
                    'ignorecase','precomposeunicode','name','email','url','fetch','remote','merge'):return False
        # Reading refreshes the index, which runs a hook, and enters repositories inside this one with their settings.
        hooks=root/'hooks'
        if hooks.is_symlink() or hooks.exists() and any(not hook.name.endswith('.sample') for hook in hooks.iterdir()):return False
        listed=subprocess.run(['git','-C',workspace,'ls-files','--stage','-z'],stdin=subprocess.DEVNULL,capture_output=True,timeout=20)
        return listed.returncode==0 and not any(entry.startswith(b'160000 ') for entry in listed.stdout.split(b'\0'))
    except (OSError,UnicodeError,subprocess.SubprocessError):return False

def approval_fields(req,words=''):
    """The engine names a command by its parts and a file by its folder; [words] is the whole of it."""
    sid=req.get('sessionID');rid=req.get('id');action=req.get('action')
    resources=req.get('resources');save=req.get('save',[])
    if (not isinstance(sid,str) or not SID.fullmatch(sid) or not isinstance(rid,str) or not PID.fullmatch(rid)
        or not isinstance(action,str) or not action or not isinstance(resources,list) or not resources
        or not isinstance(save,list) or not all(isinstance(x,str) for x in resources+save)):
        raise ValueError('Unsupported permission request')
    command=action+':\n'+(words if words and action=='shell' else '\n'.join(resources)+('\n\n'+words if words and action=='external_directory' else ''))
    description=('Saved permission patterns:\n'+'\n'.join(save)) if save else 'One-time permission only'
    if shown_length(command)>8000 or shown_length(description)>2000 or any(unicodedata.category(c) in ('Cc','Cf','Cs') and c not in '\n\t' for c in command+description):
        raise ValueError('Permission cannot be displayed completely')
    return sid,rid,action,tuple(resources),tuple(save),command,description

def can_remember(fields,project):
    """"Always" is offered only for a scope that can be shown and kept: patterns that name something, in a project that
    the engine tells apart. Repositories without a commit or a remote all share the project "global"."""
    save=fields[4]
    return bool(save) and isinstance(project,str) and project not in ('','global') and not any(set(x)<=set('*? /') for x in save)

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
            if response.status==404:raise Gone('OpenCode API HTTP 404')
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
                line=response.readline(EVENT_LIMIT+1)
                if not line or len(line)>EVENT_LIMIT:raise BridgeError('Event stream disconnected or oversized')
                if line.startswith(b'data:'):
                    data.append(line[5:].lstrip())
                    if sum(map(len,data))>EVENT_LIMIT:raise BridgeError('Event exceeds limit')
                elif not line.strip() and data:
                    events.put(json.loads(b''.join(data)));data=[]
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

ASKED=[dict(action=action,resource=resource,effect='ask') for action,resource in (('shell','*'),('external_directory','*'),
    ('edit','.git/*'),('edit','*/.git/*'))] # Git's own settings name programs that Git runs.

# Ask for sensitive project files even when ordinary edits are automatic.
SENSITIVE=[dict(action=action,resource=pattern,effect='ask') for action in ('read','edit')
    for pattern in ('.env','.env.*','*/.env','*/.env.*','*.pem','*.key','*.jks','*.keystore','.ssh/*','*/.ssh/*')]

def engine_environment(workspace,password):
    # A project's settings can hold plugins and servers that run as soon as the project is opened, and permissions of
    # their own. None of that is read from the project; its instructions and skills are only text and stay.
    here=Path(workspace);home=Path.home()
    root=next((path for path in (here,*here.parents) if (path/'.git').exists()),here)
    folders=[path for path in (here,*here.parents) if path==root or root in path.parents]
    folders=[path for path in folders if path!=home or path==here]
    notes=[next((path for path in (folder/'AGENTS.md',folder/'CLAUDE.md') if path.is_file()),None) for folder in folders]
    skills=[folder/kind/name for folder in folders for kind in ('.opencode','.agents','.claude') for name in ('skill','skills')]
    env=dict(os.environ,OPENCODE_PASSWORD=password,OPENCODE_DISABLE_PROJECT_CONFIG='1',OPENCODE_CONFIG_CONTENT=json.dumps({'permissions':ASKED,
        'instructions':[str(path) for path in notes if path],'skills':[str(path) for path in skills if path.is_dir()]}))
    for name in ('OPENCODE_SERVER_PASSWORD','OPENCODE_CONFIG_PROJECT_DISABLE'):env.pop(name,None)
    return env

def session_rules(api,workspace,agent,stop,patience=60):
    """The session's rules are the last word before saved answers, also for its subagents: ask, then what the person's
    own settings or the agent say about the same actions. The engine lists its agents before it has read the settings,
    so the rules given to it in engine_environment show when they are all there."""
    until=time.monotonic()+patience
    while True:
        rows=api.call('GET','/api/agent?'+urlencode({'location[directory]':workspace}))['data']
        rules=next((row['permissions'] for row in rows if row.get('id')==agent),[])
        given=next((at for at in range(len(rules)) if rules[at:at+len(ASKED)]==ASKED),None)
        if given is not None:break
        if stop[0] or time.monotonic()>until:raise BridgeError('Agent rules unavailable')
        time.sleep(.2)
    rules=rules[:given]+rules[given+len(ASKED):]
    if rules[:1]==[dict(action='*',resource='*',effect='allow')]:rules=rules[1:] # The engine's own default
    actions={rule['action'] for rule in ASKED+SENSITIVE}
    return ASKED+SENSITIVE+[{key:rule[key] for key in ('action','resource','effect')} for rule in rules
        if rule['action'] in actions or '*' in rule['action'] or '?' in rule['action']]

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
    env=engine_environment(workspace,password)
    proc=subprocess.Popen(['opencode','serve','--stdio','--hostname','127.0.0.1','--port','0'],
        env=env,stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL)
    api=None;sid=None;admitted=False;settled=False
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
        api.call('PATCH',base,{'permissions':session_rules(api,workspace,args.agent,stop)})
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
        delivered=False;requests=[];seen=set();active=None;answered=False;worked=False;declined=False;calls={};written={};inspection_inputs={};wordless={};problem=None;missed=0
        # An attended task lasts until it settles, its owner stops it or its reader is gone.
        unattended=finite or os.environ.get('AKSARA_NATIVE_TEST')=='1'
        deadline=time.monotonic()+(6600 if finite else 1800) if unattended else float('inf')
        def ask(req):
            # The event and the poll both report a request, also while it is being decided or already was.
            if req.get('id') not in seen:seen.add(req.get('id'));requests.append(req)
        watch=output_watch()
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
                ask(data)
            if kind=='session.tool.called' and isinstance(data.get('input'),dict):
                key=(owner,data.get('id'))
                written[key]=tool_words(data['input'])
            elif kind in ('session.tool.success','session.tool.failed'):
                written.pop((owner,data.get('id')),None)
                inspection_inputs.pop((owner,data.get('id')),None)
            if owner==sid:
                if kind=='session.inbox.delivered' and data.get('inboxID')==mid and not delivered:
                    delivered=True
                    emit('system',subtype='cortex_opencode_admission',job_id=job,sessionID=sid,admission_id=mid)
                if delivered and kind=='session.text.ended' and isinstance(data.get('text'),str) and data['text']:
                    text=('\n\n' if answered else '')+data['text'];answered=True
                    for start in range(0,len(text),TEXT_CHUNK):emit('text',sessionID=sid,part={'text':text[start:start+TEXT_CHUNK]})
                if delivered and kind=='session.step.started':emit('step_start',sessionID=sid)
                if delivered and kind in ('session.tool.input.started','session.tool.called','session.tool.success','session.tool.failed'):
                    # Only the first event names the tool and only the second has its input; the call id joins them.
                    call=calls.setdefault(str(data.get('id'))[:160],{'tool':'tool','input':{}})
                    if isinstance(data.get('name'),str) and data['name']:call['tool']=data['name'][:100]
                    if isinstance(data.get('input'),dict):call['input']=data['input']
                    if kind=='session.tool.called' and call['tool'] in ('shell','bash'):
                        inspection_inputs[owner,data.get('id')]=call['input']
                    emit('tool_use',sessionID=sid,part={'tool':call['tool'],'callID':str(data.get('id'))[:160],'state':tool_state(kind,call,data)})
                    worked=worked or kind=='session.tool.success'
                    if kind in ('session.tool.success','session.tool.failed'):calls.pop(str(data.get('id'))[:160],None)
                if delivered and kind=='session.step.failed':
                    problem=data.get('error')
                    # The engine tries a busy provider again by itself; say so instead of looking idle.
                    emit('system',subtype='cortex_opencode_step_failed',job_id=job,sessionID=sid,error=provider_error(problem))
                if delivered and kind in ('session.execution.succeeded','session.execution.failed','session.execution.interrupted'):
                    settled=True
                    success=kind=='session.execution.succeeded' and active is None and not requests
                    if declined and not success:emit('error',sessionID=sid,error={'type':'permission.declined'})
                    elif kind=='session.execution.failed':emit('error',sessionID=sid,error=provider_error(data.get('error') or problem))
                    emit('system',subtype='cortex_opencode_terminal',job_id=job,sessionID=sid,admission_id=mid,exit_code=0 if success else 1)
                    # 1: the engine itself reported how it ended. 70: it did nothing and said nothing.
                    # A model may finish its tool calls without a closing sentence; that work is done.
                    return 1 if not success else 0 if answered or worked else 70
            if not delivered:continue
            # Poll authoritative root requests as a second path for missed ephemeral notifications.
            if time.monotonic()>=next_poll:
                next_poll=time.monotonic()+1
                if client_gone(watch):raise BridgeError('Client disconnected')
                # A phone under load can miss one read; this one only looks, so the next second asks again.
                try:waiting=api.call('GET',base+'/permission')['data'];missed=0
                except (OSError,http.client.HTTPException):
                    missed+=1;waiting=[]
                    if missed>=5:raise
                for req in waiting:ask(req)
            if active is None and requests:
                if unattended:
                    emit('system',subtype='cortex_opencode_permission_required',job_id=job,sessionID=sid,admission_id=mid)
                    raise BridgeError('Tool permission requires interactive Code; no approval granted')
                source=requests[0].get('source')
                call=(requests[0].get('sessionID'),source.get('id') if isinstance(source,dict) else None)
                # The poll can see a request before the event with the call's own words has been read.
                if call[1] and call not in written and time.monotonic()-wordless.setdefault(call,time.monotonic())<2:continue
                req=requests.pop(0);words=written.get(call,'')
                try:fields=approval_fields(req,words)
                except ValueError:
                    # What cannot be shown in full is refused with the reason, and the task goes on without it.
                    owner,rid=req.get('sessionID'),req.get('id')
                    if not (isinstance(owner,str) and isinstance(rid,str) and PID.fullmatch(rid) and owned_session(api,sid,owner,workspace)):raise
                    api.call('POST','/api/session/'+owner+'/permission/'+rid+'/reply',{'decision':'reject','message':UNSHOWN})
                    print('A permission request that could not be shown in full was refused',file=sys.stderr,flush=True)
                    continue
                owner,rid,*_=fields
                if not owned_session(api,sid,owner,workspace):raise BridgeError('Unowned approval')
                try:current=api.call('GET','/api/session/'+owner+'/permission/'+rid)['data']
                except Gone:continue # An 'always' given to another request settled this one too.
                if approval_fields(current,words)!=fields:raise BridgeError('Permission identity changed')
                if (owner==sid and call[1] and current.get('source')==source and source.get('type')=='tool'
                    and routine_inspection(current,inspection_inputs.get(call),workspace)):
                    api.call('POST','/api/session/'+owner+'/permission/'+rid+'/reply',{'decision':'once'})
                    continue
                remember=can_remember(fields,api.call('GET',base)['data'].get('projectID'))
                nonce=secrets.token_hex(16);active=(fields,nonce,words,remember)
                emit('system',subtype='cortex_approval',job_id=job,nonce=nonce,sessionID=sid,prompt_id=rid,
                    command=fields[-2],description=fields[-1] if remember else 'One-time permission only',always_allowed=remember)
            if active:
                fields,n,words,remember=active;owner,rid,*_=fields
                choice=read_decision(job,n)
                if choice is not None:
                    if choice=='always' and not remember:raise ValueError('Persistent approval not offered')
                    endpoint='/api/session/'+owner+'/permission/'+rid
                    try:
                        if approval_fields(api.call('GET',endpoint)['data'],words)!=fields:raise BridgeError('Permission changed')
                        api.call('POST',endpoint+'/reply',{'decision':'reject' if choice=='deny' else choice})
                    except Gone:pass # Already settled; the session's own events say how it went on.
                    active=None;declined=declined or choice=='deny'
                    emit('system',subtype='cortex_approval_closed',job_id=job,nonce=n,sessionID=sid)
        return 130 if stop[0] else 124
    finally:
        if api and sid and admitted and not settled:
            try:api.call('POST','/api/session/'+sid+'/interrupt?resume=false')
            except Exception:pass
        if proc.stdin:proc.stdin.close() # official stdio ownership lease
        try:proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.terminate()
            try:proc.wait(timeout=3)
            except subprocess.TimeoutExpired:proc.kill();proc.wait()
        if sid:close_job(job)
        for sig,handler in previous.items():signal.signal(sig,handler)

def saved_answers(forget=''):
    """Lists the remembered "Always" answers of every project, or takes one back. Every running task reads them again at
    its next request."""
    password=secrets.token_urlsafe(32);home=str(Path.home())
    proc=subprocess.Popen(['opencode','serve','--stdio','--hostname','127.0.0.1','--port','0'],cwd=home,
        env=engine_environment(home,password),stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL)
    try:
        api=API(get_ready(proc),password)
        if api.call('GET','/api/session/active',authenticated=False) not in (401,403):
            raise BridgeError('Private API authentication not enforced')
        if forget:
            if not SAVED.fullmatch(forget):raise ValueError('Invalid saved answer')
            api.call('DELETE','/api/permission/saved/'+forget)
        places=api.call('GET','/api/project')
        places=places['data'] if isinstance(places,dict) else places
        places={row['id']:row.get('canonical') or row.get('worktree') or '' for row in places}
        # Without a project the engine answers only for the folder it runs in.
        for project,folder in places.items():
            for row in api.call('GET','/api/permission/saved?'+urlencode({'projectID':project}))['data']:
                emit('saved',id=row['id'],action=row['action'],resource=row['resource'],folder=folder)
        emit('saved_end')
        return 0
    finally:
        proc.stdin.close()
        try:proc.wait(timeout=5)
        except subprocess.TimeoutExpired:proc.kill();proc.wait()

def main():
    if sys.argv[1:2]==['--saved'] and len(sys.argv)<4:
        try:return saved_answers(*sys.argv[2:])
        except Exception as exc:
            print('OpenCode native API: '+(str(exc) if isinstance(exc,BridgeError) else type(exc).__name__),file=sys.stderr,flush=True)
            return 70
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
