"""Opt-in real shared-project workloads. Never substitutes fixtures for provider execution."""
import json
import hashlib
from pathlib import Path
import re
import secrets
import sys

from aksara_agent_protocol import VerificationStream


def run(work,execute,rows,report,publish,redact):
    work=Path(work)
    project=work/'agent-project';project.mkdir()
    calculator=project/'calculator.py'
    calculator.write_text('def add(left, right):\n    return left - right\n')
    original=calculator.read_bytes()
    nonce=secrets.token_hex(16)
    (project/'.cortex-review-token.txt').write_text(nonce+'\n')
    marker=secrets.token_hex(16)
    workflow={'workspace':str(work),'project':str(project),'status':'NOT TESTED','stages':{}}
    report['workloads']['coordinated_project']=workflow

    def mark(key,status,reason,evidence):
        rows[key].update(status=status,reason=reason,evidence=evidence)
        publish()

    def artifact(name):
        path=project/name
        if project.is_symlink() or project.resolve().parent!=work.resolve() or path.is_symlink() or not path.is_file() or path.resolve().parent!=project.resolve() or path.stat().st_size>2*1024*1024:
            raise RuntimeError('Invalid or missing workload artifact: '+name)
        return path.read_text()

    def task(agent,prompt,session=''):
        argv=['bash','/usr/local/bin/aksara-agents','headless',agent]
        if agent=='opencode':
            argv+=['run','--format','json','--agent','build']
            if session:argv+=['--session',session]
            argv+=['--',prompt]
        else:
            argv+=['--in',str(work),'chat','--oneshot','--format','stream-json','--query-file','-']
            if session:argv+=['--resume',session]
        result,evidence=execute(argv,cwd=work,input=prompt if agent=='hermes' else None,timeout=1800)
        stream=VerificationStream(agent)
        for line in result.iter_lines() if hasattr(result,"iter_lines") else result.stdout.splitlines():stream.accept(line)
        evidence['structured']={'session':stream.session,'events':stream.events,
            'tools':[{**t,'command':redact(t['command']) if isinstance(t.get('command'),str) else None} for t in stream.tools],
            'assistant_reply':redact(stream.answer)[:2000]}
        if not stream.completed(result.returncode):raise RuntimeError(json.dumps(evidence))
        return stream,evidence

    def test_commands(stream):
        return [t for t in stream.tools if isinstance(t.get('command'),str) and 'unittest' in t['command'] and type(t.get('exit_code')) is int]

    prompt=(
        'Work only in the agent-project subdirectory of the current workspace. Do not change provider configuration, '
        'other projects, or the hidden .cortex-review-token.txt file. Do not launch or delegate to other agents. '
        'The calculator.py add function contains an intentional defect. First create test_calculator.py with at least '
        'three meaningful unittest test methods (positive numbers, negative numbers, and zero). Run python3 -m unittest -v '
        'and observe the failure BEFORE changing calculator.py. Then fix add, rerun the tests, and create README.md '
        'with the run command. Use the normal authorized tools; do not bypass approval policy. Finish with a concise '
        'description and actual test result. Remember this task marker for our next turn: '+marker)
    try:
        opencode,evidence=task('opencode',prompt)
        mark('O04','PASS','Actual assistant response completed during project workload',[evidence])
        commands=test_commands(opencode)
        if any(t['exit_code']==0 for t in commands):mark('O09','PASS','Observed authorized test command with reported exit 0',[evidence])
        else:mark('O09','BLOCKED','No structured successful command exit was available; no success inferred',[evidence])
        if artifact('calculator.py').encode()==original:raise RuntimeError('OpenCode did not repair the seeded source defect')
        if not artifact('test_calculator.py').strip() or not artifact('README.md').strip():raise RuntimeError('Required project artifacts are empty')
        artifact('calculator.py')
        mark('O08','PASS','OpenCode created tests/documentation and changed the seeded project source',[evidence])
        mark('I03','PASS','Actual OpenCode-created sample project exists in the shared workspace',[evidence])
        saw_failure=any(t['exit_code']!=0 for t in commands)
        saw_success=any(t['exit_code']==0 for t in commands)
        workflow['stages']['opencode_debug']={'status':'PASS' if saw_failure and saw_success else 'BLOCKED',
            'reason':'Observed failing tests before repair and succeeding tests afterward' if saw_failure and saw_success else 'Required failing-then-successful command evidence was not reported',
            'evidence':[evidence]}
    except Exception as exc:
        reason=redact(str(exc))
        mark('O08','FAIL',reason,[]);mark('I03','FAIL',reason,[])
        workflow.update(status='FAIL',reason=reason);publish();return

    try:
        result,evidence=execute([sys.executable,'-I','-c',
            'import unittest,sys;sys.path.insert(0,sys.argv[1]);suite=unittest.defaultTestLoader.discover(sys.argv[1]);assert suite.countTestCases()>=3;result=unittest.TextTestRunner(verbosity=2).run(suite);sys.exit(0 if result.wasSuccessful() else 1)',str(project)],cwd=project,timeout=180)
        count=re.search(r'Ran (\d+) tests?',result.stdout)
        if result.returncode!=0 or count is None or int(count.group(1))<3:raise RuntimeError(json.dumps(evidence))
        result,independent=execute([sys.executable,'-c',
            'from calculator import add;assert add(2,3)==5;assert add(-2,3)==1;assert add(0,0)==0;print("CORTEX_PROJECT_OK")'],cwd=project,timeout=30)
        if result.returncode!=0 or result.stdout.strip()!='CORTEX_PROJECT_OK':raise RuntimeError(json.dumps(independent))
        mark('I04','PASS','Ubuntu independently executed at least three tests and checked the repaired function',[evidence,independent])
        workflow['stages']['ubuntu_tests']={'status':'PASS','evidence':[evidence,independent]}
    except Exception as exc:
        reason=redact(str(exc));mark('I04','FAIL',reason,[]);workflow.update(status='FAIL',reason=reason);publish();return

    protected={name:hashlib.sha256(artifact(name).encode()).hexdigest() for name in ['calculator.py','test_calculator.py','README.md']}
    prompt=(
        'Review only the existing agent-project subdirectory of the current shared workspace. Do not change its source/tests '
        'or any provider configuration. Do not launch other agents. Inspect calculator.py and test_calculator.py, read '
        'the token from agent-project/.cortex-review-token.txt, and run python3 -m unittest -v in agent-project. '
        'Write agent-project/hermes-review.json with token (the actual token read), answer_2_3 (the evaluated add(2,3) result), '
        'files (the reviewed filenames), and summary (your concrete review). Report actual test outcomes, not guessed success. '
        'Use normal authorized tools and preserve upstream approvals. Finish with a concise actual result. '
        'Remember this separate task marker for our next turn: '+marker)
    try:
        hermes,evidence=task('hermes',prompt)
        mark('H07','PASS','Actual Hermes assistant response completed during project review',[evidence])
        review=json.loads(artifact('hermes-review.json'))
        if any(hashlib.sha256(artifact(name).encode()).hexdigest()!=digest for name,digest in protected.items()):raise RuntimeError('Hermes changed protected project source/tests during the review task')
        if not isinstance(review,dict) or review.get('token')!=nonce or review.get('answer_2_3')!=5 or not isinstance(review.get('summary'),str) or not review['summary'].strip():
            raise RuntimeError('Hermes review did not contain the actual file token and correct project result')
        if not isinstance(review.get('files'),list) or not {'calculator.py','test_calculator.py'}<=set(review['files']):
            raise RuntimeError('Hermes review did not identify the actual project files')
        mark('H10','PASS','Actual review artifact contains the independently checked workspace token/result',[evidence])
        mark('H09','PASS','Hermes read the private workload token and wrote the independently checked review artifact',[evidence])
        mark('I05','PASS','Hermes reviewed the project created by OpenCode and executed by Ubuntu',[evidence])
        mark('I02','PASS','The same actual project files were accessed by OpenCode, Ubuntu and Hermes',[{'workspace':str(work),'artifacts':['agent-project/calculator.py','agent-project/test_calculator.py','agent-project/hermes-review.json']}])
        commands=test_commands(hermes)
        workflow['stages']['hermes_review_and_tests']={'status':'PASS' if any(t['exit_code']==0 for t in commands) else 'BLOCKED',
            'reason':'Explicit successful test-command exit observed' if any(t['exit_code']==0 for t in commands) else 'Review artifact verified; no successful test-command exit was reported',
            'evidence':[evidence]}
    except Exception as exc:
        reason=redact(str(exc));mark('H10','FAIL',reason,[]);mark('I05','FAIL',reason,[])
        workflow.update(status='FAIL',reason=reason);publish();return

    # Continuation is recorded separately: this does not claim Android cancellation was tested.
    for agent,stream in [('opencode',opencode),('hermes',hermes)]:
        key=agent+'_continuation'
        if not stream.session:
            workflow['stages'][key]={'status':'BLOCKED','reason':'Engine did not publish a safe session identifier'};continue
        try:
            continued,evidence=task(agent,'Without using tools or editing files, reply only with the task marker I gave you in our preceding turn.',stream.session)
            if continued.session!=stream.session or continued.answer.strip()!=marker or continued.tools:
                raise RuntimeError('Continuation did not preserve the actual session/context marker without tools')
            workflow['stages'][key]={'status':'PASS','evidence':[evidence]}
        except Exception as exc:workflow['stages'][key]={'status':'FAIL','reason':redact(str(exc))}
    states=[s['status'] for s in workflow['stages'].values()]
    workflow['status']='FAIL' if 'FAIL' in states else 'BLOCKED' if 'BLOCKED' in states else 'PASS'
    publish()
