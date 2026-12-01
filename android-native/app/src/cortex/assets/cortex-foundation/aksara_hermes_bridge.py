#!/usr/bin/env python3
"""Pinned Hermes CLI adapter: real session/admission metadata and scoped cancellation.

Launches through upstream runtime_command/hermes_bootstrap, retains the official CLI,
permissions and event emitter, and cancels only the recorded admission via prompt.cancel.
No prompt replay, global gateway stop or synthetic response. Explicit provider configuration uses the official profile writer.
"""
import asyncio
import contextlib
import fcntl
import json
import os
from pathlib import Path
import re
import secrets
import signal
import sys
import tempfile
import time
import uuid

IDENTIFIER=re.compile(r'[A-Za-z0-9_.:-]{1,160}')
JOB=re.compile(r'[a-f0-9]{32}')


def profile_home():return Path(os.environ.get('HERMES_HOME') or Path.home()/'.hermes').resolve()


def source_root():
    profile=profile_home();owner=profile.parent.parent if profile.parent.name=='profiles' else profile
    bundled=Path(os.environ.get('CORTEX_ROOT') or '/')/'opt/aksara/hermes/hermes-agent'
    for root in [profile/'hermes-agent',owner/'hermes-agent',bundled]:
        if (root/'hermes_cli/_launchers.py').is_file():return root
    raise RuntimeError('Managed Hermes source is unavailable; repair the actual installation')


def job_path(job):
    if not JOB.fullmatch(job):raise ValueError('Invalid Cortex job identity')
    directory=Path.home()/'.local/state/aksara-agents/jobs'
    if directory.is_symlink():raise ValueError('Unsafe job directory')
    directory.mkdir(parents=True,exist_ok=True,mode=0o700)
    return directory/('hermes-'+job+'.json')


def read_job(job):
    path=job_path(job)
    if not path.exists():return None
    if path.is_symlink() or not path.is_file() or path.stat().st_size>16384:raise ValueError('Invalid job metadata')
    record=json.loads(path.read_text())
    if not isinstance(record,dict) or record.get('schema')!=1 or record.get('job_id')!=job or record.get('profile')!=str(profile_home()):
        raise ValueError('Job/profile identity mismatch')
    return record


def write_job(job,**fields):
    path=job_path(job)
    fd=os.open(path.with_suffix('.lock'),os.O_CREAT|os.O_RDWR|os.O_NOFOLLOW,0o600)
    temporary=None
    try:
        fcntl.flock(fd,fcntl.LOCK_EX)
        record=read_job(job) or {'schema':1,'job_id':job,'profile':str(profile_home())}
        record.update(fields)
        with tempfile.NamedTemporaryFile(mode='w',dir=path.parent,prefix='.hermes-job-',delete=False) as out:
            temporary=Path(out.name);json.dump(record,out);out.write('\n');out.flush();os.fsync(out.fileno())
        os.replace(temporary,path)
    finally:
        if temporary is not None:temporary.unlink(missing_ok=True)
        os.close(fd)


async def cancel_admission(client,session,admission,timeout=6):
    if not isinstance(session,str) or not IDENTIFIER.fullmatch(session) or not isinstance(admission,str) or not IDENTIFIER.fullmatch(admission):
        raise ValueError('No valid admitted task identity')
    deadline=asyncio.get_running_loop().time()+timeout
    receipt=await client.rpc('prompt.cancel',session_id=session,admission_id=admission,_timeout=timeout)
    while isinstance(receipt,dict) and receipt.get('status')!='terminal' and asyncio.get_running_loop().time()<deadline:
        await asyncio.sleep(.1)
        receipt=await client.rpc('prompt.receipt',session_id=session,admission_id=admission,
                                 _timeout=max(.1,deadline-asyncio.get_running_loop().time()))
    terminal=isinstance(receipt,dict) and receipt.get('status')=='terminal'
    outcome=receipt.get('outcome') if isinstance(receipt,dict) else None
    return {'confirmed':terminal and outcome=='cancelled','terminal':terminal,
            'outcome':outcome if isinstance(outcome,str) else 'unknown',
            'session_id':session,'admission_id':admission}


def emit_control(emitter,job,result):
    if emitter is not None:
        emitter._emit({'type':'system','subtype':'cortex_cancel','job_id':job,**result})


def decision_path(job,nonce):
    if not JOB.fullmatch(nonce):raise ValueError('Invalid approval nonce')
    return job_path(job).with_name('hermes-'+job+'-decision-'+nonce+'.json')


def read_decision(job,nonce):
    path=decision_path(job,nonce)
    try:fd=os.open(path,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    except FileNotFoundError:return None
    try:
        import stat
        info=os.fstat(fd)
        if not stat.S_ISREG(info.st_mode) or info.st_size>512:raise ValueError('Invalid approval receipt')
        with os.fdopen(fd,'rb',closefd=False) as inp:row=json.loads(inp.read(513))
        if row.get('job')!=job or row.get('nonce')!=nonce or row.get('choice') not in ('once','deny','always'):
            raise ValueError('Invalid approval decision')
        return row['choice']
    finally:
        os.close(fd);path.unlink(missing_ok=True)


def native_approval(prompt,admission,own):
    if not own or admission!=own or prompt.get('kind')!='approval':return None
    pid=prompt.get('prompt_id');generation=prompt.get('execution_generation')
    command=prompt.get('command');description=prompt.get('description') or ''
    choices=prompt.get('choices')
    if (not isinstance(pid,str) or not IDENTIFIER.fullmatch(pid) or type(generation) is not int
        or generation<0 or not isinstance(command,str) or not command.strip() or len(command)>8000
        or not isinstance(description,str) or len(description)>2000 or not isinstance(choices,list)
        or not {'once','deny'}.issubset(choices)):return None
    return pid,generation,command,description,('always' in choices)


def adapt_view(module,job):
    original=module.GatewayChatView
    class CortexView(original):
        def __init__(self,*args,**kwargs):
            super().__init__(*args,**kwargs)
            self._cortex_admission=None
            self._cortex_admitted=asyncio.Event()
            self._cortex_native=os.environ.get('AKSARA_NATIVE_APPROVAL')=='1'
            self._cortex_requests={}
            self._cortex_control=None
            self._cortex_control_failed=False
            write_job(job,state='bound',session_id=self.session_id,client_pid=os.getpid())
            if self.emitter is not None:
                self.emitter._emit({'type':'system','subtype':'cortex_session','job_id':job,'session_id':self.session_id})

        async def submit(self,text):
            if self._cortex_native:
                # Official interactive admission, with an attached human decision UI.
                # Keep the finite viewer's output/receipt handling; do not set unattended.
                self.mutations.retire(self.session_id)
                sid,gaps=self.session_id,self.gaps
                if self.prompts or self.pending:
                    raise RuntimeError('Existing session has pending work; review it interactively first')
                receipt=await self.client.rpc('prompt.submit',session_id=sid,input_id=uuid.uuid4().hex,text=text,finite=False)
                admitted=(receipt or {}).get('admission_id')
                if admitted and admitted not in self.completions and self.session_id==sid:
                    self.mine[admitted]=None
                    if self.gaps!=gaps:
                        async with self._attaching:
                            if admitted not in self.cut and not self.failure:await self._recover(admitted,sid)
            else:
                receipt=await super().submit(text)
            admission=(receipt or {}).get('admission_id')
            if isinstance(admission,str) and IDENTIFIER.fullmatch(admission):
                self._cortex_admission=admission
                if self.emitter is not None:
                    self.emitter._emit({'type':'system','subtype':'cortex_admission','job_id':job,
                        'session_id':self.session_id,'admission_id':admission})
                write_job(job,state='admitted',session_id=self.session_id,admission_id=admission)
                self._cortex_admitted.set()
            return receipt

        def _request(self,admission,payload):
            super()._request(admission,payload)
            if self._cortex_native:self._cortex_requests[payload['prompt_id']]=(admission,dict(payload))

        def _settled(self,admission,payload):
            super()._settled(admission,payload)
            self._cortex_requests.pop(payload['prompt_id'],None)

        def _finite_block(self,admission):
            reason=super()._finite_block(admission)
            if not self._cortex_native or not self.prompts or self._cortex_control_failed:return reason
            if len(self.prompts)!=1:return reason
            pid,prompt=next(iter(self.prompts.items()))
            source=self._cortex_requests.get(pid)
            if not source or source[1]!=prompt:return reason
            fields=native_approval(prompt,source[0],self._cortex_admission)
            if fields is None or admission!=self._cortex_admission:return reason
            if self._cortex_control is None:
                self._cortex_control=asyncio.create_task(self._native_decision(admission,fields))
            return None

        async def _native_decision(self,admission,fields):
            pid,generation,command,description,always_allowed=fields
            nonce=secrets.token_hex(16)
            session=self.session_id
            path=decision_path(job,nonce)
            try:
                if self.emitter is None:raise RuntimeError('Native approval viewer unavailable')
                self.emitter._emit({'type':'system','subtype':'cortex_approval','job_id':job,'nonce':nonce,
                    'session_id':self.session_id,'prompt_id':pid,'command':command,'description':description,'always_allowed':always_allowed})
                deadline=asyncio.get_running_loop().time()+90
                while asyncio.get_running_loop().time()<deadline:
                    if pid not in self.prompts:return
                    if self.session_id!=session or self._cortex_admission!=admission:raise RuntimeError('Approval session changed')
                    source=self._cortex_requests.get(pid)
                    if not source or native_approval(self.prompts[pid],source[0],self._cortex_admission)!=fields:
                        raise RuntimeError('Approval identity changed')
                    choice=read_decision(job,nonce)
                    if choice is not None:
                        if choice=='always' and not always_allowed:raise ValueError('Permanent approval not offered by Hermes')
                        await self.client.rpc('approval.respond',session_id=session,
                            execution_generation=generation,prompt_id=pid,choice=choice)
                        # Await the owner's settled event; a response write alone is not success.
                        while pid in self.prompts and asyncio.get_running_loop().time()<deadline:
                            await asyncio.sleep(.1)
                        if pid in self.prompts:raise TimeoutError('Approval settlement unconfirmed')
                        return
                    await asyncio.sleep(.15)
                raise TimeoutError('Native approval expired')
            except asyncio.CancelledError:raise
            except Exception:self._cortex_control_failed=True
            finally:
                path.unlink(missing_ok=True)
                if self.emitter is not None:self.emitter._emit({'type':'system','subtype':'cortex_approval_closed','job_id':job,'nonce':nonce,'session_id':self.session_id})
                self._cortex_control=None
                self.changed.set()

        async def run(self,*args,**kwargs):
            loop=asyncio.get_running_loop();stop=asyncio.Event();previous={}
            for sig in (signal.SIGINT,signal.SIGTERM,signal.SIGHUP):
                previous[sig]=signal.getsignal(sig);loop.add_signal_handler(sig,stop.set)
            runner=asyncio.create_task(super().run(*args,**kwargs))
            stopped=asyncio.create_task(stop.wait())
            try:
                done,_=await asyncio.wait([runner,stopped],return_when=asyncio.FIRST_COMPLETED)
                if runner in done:
                    code=await runner;write_job(job,state='client_finished',client_exit=code);return code
                result={'confirmed':False,'terminal':False,'outcome':'unknown','session_id':self.session_id}
                try:
                    if self._cortex_admission is None:await asyncio.wait_for(self._cortex_admitted.wait(),timeout=2)
                    result=await cancel_admission(self.client,self.session_id,self._cortex_admission)
                except Exception:
                    pass  # A failed control request is unknown, never reported as cancelled.
                write_job(job,cancellation=result)
                emit_control(self.emitter,job,result)
                if runner.done():return await runner
                runner.cancel()
                with contextlib.suppress(asyncio.CancelledError):await runner
                code=130 if result['confirmed'] else 75
                if self.emitter is not None:self.emitter.emit_result({'interrupted':True},session_id=self.session_id,exit_code=code)
                write_job(job,state='client_finished',client_exit=code)
                return code
            finally:
                for task in (runner,stopped):
                    if not task.done():task.cancel()
                    with contextlib.suppress(asyncio.CancelledError):await task
                control=self._cortex_control
                if control is not None:
                    control.cancel()
                    with contextlib.suppress(asyncio.CancelledError):await control
                for sig,handler in previous.items():loop.remove_signal_handler(sig);signal.signal(sig,handler)
    module.GatewayChatView=CortexView
    return original


async def interrupt(job):
    deadline=asyncio.get_running_loop().time()+2
    record=read_job(job)
    while (record is None or not record.get('admission_id')) and asyncio.get_running_loop().time()<deadline:
        await asyncio.sleep(.1);record=read_job(job)
    if record is None or not record.get('admission_id'):
        return {'confirmed':False,'terminal':False,'outcome':'unknown','reason':'No accepted admission was recorded'}
    # Attach to the live authority; cancellation must not start a new gateway.
    from hermes_cli.gateway_runtime import discover_gateway_endpoint,attachable
    from hermes_cli.gateway_client import connect_gateway
    found=await asyncio.to_thread(discover_gateway_endpoint,profile_home(),timeout=2)
    if not attachable(found) or found.endpoint is None:
        return {'confirmed':False,'terminal':False,'outcome':'unknown','reason':'Existing gateway is not reachable'}
    async with connect_gateway(endpoint=found.endpoint) as client:
        result=await cancel_admission(client,record['session_id'],record['admission_id'])
    write_job(job,cancellation=result)
    return result


def bootstrap(mode,job,arguments):
    root=source_root();sys.path.insert(0,str(root))
    from hermes_cli._launchers import runtime_command
    script=str(Path(__file__).resolve())
    code='import sys,runpy;sys.path[:0]='+repr([str(Path(script).parent),str(root.resolve())])+';runpy.run_path('+repr(script)+',run_name="__main__")'
    command=runtime_command(root,['selected',mode,job,*arguments],code=code,home=profile_home())
    os.execvpe(command[0],command,dict(os.environ))


def main():
    os.umask(0o077)
    arguments=sys.argv[1:]
    try:
        if arguments[:1]==['selected']:
            _,mode,job,*rest=arguments
            if not JOB.fullmatch(job):return 2
            if mode=='interrupt':
                try:result=asyncio.run(asyncio.wait_for(interrupt(job),timeout=9))
                except Exception:result={'confirmed':False,'terminal':False,'outcome':'unknown','reason':'Cancellation could not be confirmed'}
                print(json.dumps({'type':'cortex_cancel','job_id':job,**result}),flush=True)
                return 0 if result['confirmed'] else 3 if result.get('terminal') else 75
            from aksara_hermes_auto_free import BASE, MODEL, prepare, serve
            if mode == 'prepare':
                prepare(profile_home())
                return 0
            if mode not in ('run', 'interactive'): return 2
            personal_key = os.environ.pop('AKSARA_BYOK_KEY', '')
            personal_provider = os.environ.pop('AKSARA_BYOK_PROVIDER', '')
            personal_model = os.environ.pop('AKSARA_BYOK_MODEL', '')
            personal = None
            if any((personal_key, personal_provider, personal_model)):
                from aksara_hermes_auto_free import PersonalRoute
                personal = PersonalRoute(personal_provider, personal_model, personal_key)
            del personal_key
            token = prepare(profile_home())
            # Reject old overrides even for restored Android checkpoints.
            cleaned = []
            skip = False
            for arg in rest:
                if skip:
                    skip = False
                    continue
                if arg in ('--model', '-m', '--provider', '--base-url', '--api-key'):
                    skip = True
                    continue
                if arg.startswith(('--model=', '--provider=', '--base-url=', '--api-key=')):
                    continue
                cleaned.append(arg)
            if mode == 'run':
                import hermes_cli.gateway_chat_view as view
                adapt_view(view, job)
            else:
                cleaned.insert(0, 'chat')
            # Local-only token is passed in the in-process argparse vector, never the OS argv.
            cleaned += ['--model', MODEL, '--provider', 'custom', '--base-url', BASE, '--api-key', token]
            from hermes_cli.main import main as hermes_main
            sys.argv = ['hermes', *cleaned]
            with serve(token, profile_home(), **({"personal": personal} if personal is not None else {})) as router:
                try:
                    result = hermes_main()
                except SystemExit as exc:
                    result = exc.code if type(exc.code) is int else 1 if exc.code else 0
                if mode == 'run' and (type(result) is not int or result == 0) and (router.last is None or router.incomplete):
                    print('Hermes: no verified complete upstream inference', file=sys.stderr, flush=True)
                    return 70
            return result if type(result) is int else 0
        if arguments[:1]==['interrupt'] and len(arguments)==2:
            return bootstrap('interrupt',arguments[1],[])
        if arguments==['prepare']:
            return bootstrap('prepare',secrets.token_hex(16),[])
        if arguments[:1]==['interactive']:
            return bootstrap('interactive',secrets.token_hex(16),arguments[1:])
        if arguments[:1]==['run']:
            job=os.environ.pop('AKSARA_NATIVE_JOB_ID',None) or secrets.token_hex(16)
            return bootstrap('run',job,arguments[1:])
        return 2
    except (OSError,ValueError,RuntimeError,ImportError,AttributeError) as exc:
        missing=getattr(exc,'name',None) if isinstance(exc,ImportError) else None
        module=(' (module: '+missing+')') if isinstance(missing,str) and re.fullmatch(r'[A-Za-z_][A-Za-z0-9_.]{0,159}',missing) else ''
        print('Hermes bridge unavailable: '+type(exc).__name__+module+'; inspect the pinned runtime and private logs.',file=sys.stderr)
        return 70


if __name__=='__main__':raise SystemExit(main())
