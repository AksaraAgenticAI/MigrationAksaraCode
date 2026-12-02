"""Workload evidence/guard fixtures, with real host unittest execution.

Fixture agent records are not provider inference or Android acceptance evidence.
The public acceptance CLI separately rejects this host as a device.
"""
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import unittest

ASSETS=Path(__file__).resolve().parents[1]/'app/src/cortex/assets/cortex-foundation'
sys.path.insert(0,str(ASSETS))
from aksara_agent_workloads import run


class WorkloadEvidenceTest(unittest.TestCase):
    def exercise(self,mode='healthy'):
        with tempfile.TemporaryDirectory(prefix='cortex-workload-fixture-') as directory:
            work=Path(directory)
            keys=['O04','O09','O08','I03','I04','H07','H10','H09','I05','I02']
            rows={key:{'status':'NOT TESTED'} for key in keys}
            report={'workloads':{}}
            markers={}
            def execute(argv,cwd,input=None,timeout=30):
                if argv[0]!='bash':
                    result=subprocess.run(argv,cwd=cwd,input=input,text=True,capture_output=True,timeout=timeout)
                    result.stdout+=result.stderr
                    return result,{'argv':argv,'exit':result.returncode,'output':result.stdout}
                agent=argv[3]
                session='ses_fixture' if agent=='opencode' else 'hermes_fixture'
                resumed='--session' in argv or '--resume' in argv
                prompt=input if agent=='hermes' else argv[-1]
                project=work/'agent-project'
                if resumed:
                    answer=markers[agent]
                    if mode=='wrong-session':session='different_fixture_session'
                    events=[]
                else:
                    markers[agent]=re.search(r'([a-f0-9]{32})$',prompt).group(1)
                    if agent=='opencode':
                        if mode!='claims-only':
                            (project/'calculator.py').write_text('def add(a,b): return a+b\n' if mode!='broken-source' else 'def add(a,b): return a-b\n')
                            (project/'test_calculator.py').write_text('import unittest\nfrom calculator import add\nclass Tests(unittest.TestCase):\n def test_positive(self):self.assertEqual(add(2,3),5)\n def test_negative(self):self.assertEqual(add(-2,3),1)\n def test_zero(self):self.assertEqual(add(0,0),0)\n')
                            (project/'README.md').write_text('python3 -m unittest -v\n')
                        events=[] if mode=='missing-exit' else [
                            {'type':'tool_use','part':{'tool':'shell','id':'first','state':{'status':'completed','input':{'command':'python3 -m unittest'},'metadata':{'exit':1}}}},
                            {'type':'tool_use','part':{'tool':'shell','id':'second','state':{'status':'completed','input':{'command':'python3 -m unittest'},'metadata':{'exit':0}}}}]
                        answer='Fixture project task complete'
                    else:
                        review={'token':(project/'.cortex-review-token.txt').read_text().strip(),'answer_2_3':5,
                                'files':['calculator.py','test_calculator.py'],'summary':'Fixture review'}
                        (project/'hermes-review.json').write_text(json.dumps(review))
                        if mode=='modified-review-source':(project/'calculator.py').write_text('def add(a,b): return 0\n')
                        events=[] if mode=='missing-exit' else [
                            {'type':'tool_use','name':'terminal','input':{'command':'python3 -m unittest'}},
                            {'type':'tool_result','name':'terminal','output':json.dumps({'exit_code':0,'output':'OK'})}]
                        answer='Fixture review complete'
                if agent=='opencode':
                    events+=[{'type':'text','sessionID':session,'part':{'text':answer}},
                             {'type':'step_finish','sessionID':session,'part':{'reason':'stop'}}]
                else:events+=[{'type':'result','session_id':session,'exit_code':0,'text':answer}]
                text='\n'.join(json.dumps(event) for event in events)
                return subprocess.CompletedProcess(argv,0,text),{'argv':argv,'exit':0,'output':'explicit protocol fixture'}
            run(work,execute,rows,report,lambda:None,lambda value:value)
            return rows,report['workloads']['coordinated_project']

    def test_project_artifacts_and_independent_tests_are_required(self):
        rows,workflow=self.exercise('claims-only')
        self.assertEqual('FAIL',rows['O08']['status']);self.assertEqual('FAIL',workflow['status'])
        self.assertNotEqual('PASS',rows['I04']['status'])

    def test_fabricated_success_message_cannot_hide_broken_code(self):
        rows,workflow=self.exercise('broken-source')
        self.assertEqual('FAIL',rows['I04']['status']);self.assertEqual('FAIL',workflow['status'])

    def test_missing_command_exit_evidence_stays_blocked(self):
        rows,workflow=self.exercise('missing-exit')
        self.assertEqual('BLOCKED',rows['O09']['status'])
        self.assertEqual('BLOCKED',workflow['stages']['hermes_review_and_tests']['status'])
        self.assertEqual('BLOCKED',workflow['status'])

    def test_review_cannot_silently_modify_the_protected_source(self):
        rows,workflow=self.exercise('modified-review-source')
        self.assertEqual('FAIL',rows['I05']['status']);self.assertEqual('FAIL',workflow['status'])

    def test_continuation_requires_the_same_real_session_id(self):
        rows,workflow=self.exercise('wrong-session')
        self.assertEqual('FAIL',workflow['stages']['opencode_continuation']['status'])
        self.assertEqual('FAIL',workflow['stages']['hermes_continuation']['status'])

    def test_complete_evidence_fixture_runs_real_host_unittests(self):
        rows,workflow=self.exercise()
        self.assertEqual('PASS',workflow['status']);self.assertEqual('PASS',rows['I04']['status'])
        self.assertEqual('PASS',rows['I02']['status'])
        self.assertIn('Ran 3 tests',rows['I04']['evidence'][0]['output'])


if __name__=='__main__':unittest.main()
