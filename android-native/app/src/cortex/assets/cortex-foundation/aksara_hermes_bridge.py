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


def adapt_view(module,job):
    original=module.GatewayChatView
    class CortexView(original):
        def __init__(self,*args,**kwargs):
            super().__init__(*args,**kwargs)
            self._cortex_admission=None
            self._cortex_admitted=asyncio.Event()
            write_job(job,state='bound',session_id=self.session_id,client_pid=os.getpid())
            if self.emitter is not None:
                self.emitter._emit({'type':'system','subtype':'cortex_session','job_id':job,'session_id':self.session_id})

        async def submit(self,text):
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
    code='import runpy;runpy.run_path('+repr(script)+',run_name="__main__")'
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
            if mode=='configure':
                # Explicit owner action; accept the secret over stdin, never argv or logs.
                stage='payload'
                def config_failure(code):
                    print('CORTEX_CONFIG_STAGE='+stage,file=sys.stderr,flush=True)
                    return code
                try:
                    raw=sys.stdin.read(8193)
                    if len(raw)>8192:return config_failure(2)
                    payload=json.loads(raw)
                    variable=payload.get("variable","")
                    key=payload.get("key","")
                    provider=payload.get("provider","")
                    model=payload.get("model","")
                    # Exact upstream registry identity, not arbitrary URLs or environment names.
                    stage='provider_registry'
                    from hermes_cli.auth import PROVIDER_REGISTRY
                    if not isinstance(provider,str) or not re.fullmatch(r"[a-z0-9][a-z0-9-]{0,59}",provider):
                        return config_failure(2)
                    config=PROVIDER_REGISTRY.get(provider)
                    if (config is None or config.auth_type!='api_key'
                            or not isinstance(variable,str) or variable not in config.api_key_env_vars
                            or not (variable.endswith('_API_KEY') or variable=='HF_TOKEN')):
                        return config_failure(2)
                    stage='payload'
                    if not isinstance(model,str) or not re.fullmatch(r"[A-Za-z0-9._:/@+-]{1,160}",model):return config_failure(2)
                    if not isinstance(key,str) or not re.fullmatch(r"[A-Za-z0-9._~+/=:-]{8,2048}",key):return config_failure(2)
                    # Official profile writers handle stale route fields and credential mirrors.
                    stage='official_writer'
                    from hermes_cli.credential_lifecycle import save_provider_env_credential
                    from hermes_cli.config import (set_config_value, unset_config_value, load_config,
                        get_config_path, require_readable_config_before_write)
                    # Explicit built-in selection means the official endpoint, not an old custom URL.
                    stage='read_profile'
                    raw_config=require_readable_config_before_write(get_config_path())
                    # A configured custom endpoint with the same slug is not the official preset.
                    stage='custom_route_conflict'
                    custom=raw_config.get("providers",{})
                    override=custom.get(provider,{}) if isinstance(custom,dict) else {}
                    if isinstance(override,dict) and any(override.get(k) for k in ("api","url","base_url","api_key","key_cmd","key_env")):
                        return config_failure(2)
                    previous=raw_config.get("model",{})
                    stage='clear_stale_route'
                    if isinstance(previous,dict):
                        for field in ("base_url","api_mode","api_key","key_env","api_key_env"):
                            if field in previous:
                                unset_config_value("model."+field)
                    stage='save_credential'
                    save_provider_env_credential(variable,key)
                    stage='save_route'
                    set_config_value("model.provider",provider)
                    set_config_value("model.default",model)
                    stage='verify_route'
                    from hermes_cli.config import get_env_value_prefer_dotenv
                    if get_env_value_prefer_dotenv(variable)!=key:
                        return config_failure(70)
                    current=load_config().get("model",{})
                    if not isinstance(current,dict) or current.get("provider")!=provider or current.get("default")!=model:
                        return config_failure(70)
                    return 0
                except Exception:
                    return config_failure(70)
            if mode!='run':return 2
            import hermes_cli.gateway_chat_view as view
            adapt_view(view,job)
            from hermes_cli.main import main as hermes_main
            sys.argv=['hermes',*rest]
            result=hermes_main()
            return result if type(result) is int else 0
        if arguments[:1]==['interrupt'] and len(arguments)==2:
            return bootstrap('interrupt',arguments[1],[])
        if arguments==['configure']:
            return bootstrap('configure',secrets.token_hex(16),[])
        if arguments[:1]==['run']:
            job=os.environ.pop('AKSARA_NATIVE_JOB_ID',None) or secrets.token_hex(16)
            return bootstrap('run',job,arguments[1:])
        return 2
    except (OSError,ValueError,RuntimeError,ImportError,AttributeError) as exc:
        print('Hermes bridge unavailable: '+type(exc).__name__+'; inspect the pinned runtime and private logs.',file=sys.stderr)
        return 70


if __name__=='__main__':raise SystemExit(main())
