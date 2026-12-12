"""Real host process/pipe/deadline tests, not Android runtime acceptance."""
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import time
import unittest

ASSETS=Path(__file__).resolve().parents[1]/'app/src/cortex/assets/cortex-foundation'
sys.path.insert(0,str(ASSETS))
from aksara_process_capture import capture


def alive(pid):
    try:
        value=Path('/proc',str(pid),'stat').read_text()
        return value[value.rfind(')')+2:value.rfind(')')+3]!='Z'
    except FileNotFoundError:return False


class ProcessCaptureTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory(prefix='cortex-capture-');self.root=Path(self.temp.name)
    def tearDown(self):self.temp.cleanup()
    def run_command(self,args,timeout=5):
        return capture(args,timeout=timeout,log_directory=self.root)

    def test_exit_code_stdout_stderr_and_private_log_are_real(self):
        result=self.run_command([sys.executable,'-u','-c','import sys;print("first");print("second",file=sys.stderr);sys.exit(23)'])
        self.assertEqual(23,result.returncode);self.assertEqual(23,result.process_exit)
        self.assertFalse(result.timed_out);self.assertEqual(['first\n','second\n'],list(result.iter_lines()))
        self.assertEqual(0o600,Path(result.log_path).stat().st_mode&0o777)

    def test_deadline_terminates_child_and_grandchild_before_returning(self):
        marker=self.root/'pids'
        code='import os,sys,subprocess,time\nchild=subprocess.Popen([sys.executable,"-c","import time;time.sleep(30)"])\nopen(sys.argv[1],"w").write(str(os.getpid())+" "+str(child.pid))\ntime.sleep(30)'
        result=self.run_command([sys.executable,'-c',code,str(marker)],timeout=.5)
        self.assertEqual(124,result.returncode);self.assertTrue(result.timed_out)
        self.assertEqual(143,result.process_exit)
        for pid in map(int,marker.read_text().split()):self.assertFalse(alive(pid),'supervised descendant survived timeout')

    def test_nested_supervisor_and_detached_term_ignoring_descendant_are_reaped(self):
        marker=self.root/'nested-pid'
        code='import os,sys,signal,time;signal.signal(signal.SIGTERM,signal.SIG_IGN);open(sys.argv[1],"w").write(str(os.getpid()));time.sleep(30)'
        # The clock alone cannot establish that the third interpreter has
        # installed SIG_IGN. Exercise that specific state before cancelling.
        runner=[sys.executable,str(ASSETS/'aksara-supervisor.py')]
        nested=runner+[sys.executable,'-c',code,str(marker)]
        with subprocess.Popen(runner+nested,start_new_session=True) as outer:
            try:
                until=time.monotonic()+10
                while not (marker.exists() and marker.read_text().isdigit()):
                    self.assertIsNone(outer.poll())
                    self.assertLess(time.monotonic(),until,'nested child did not become ready')
                    time.sleep(.01)
                pid=int(marker.read_text())
                self.assertTrue(alive(pid))
                outer.terminate()
                self.assertEqual(143,outer.wait(timeout=5))
                self.assertFalse(alive(pid),'nested detached process survived cancellation')
            finally:
                if outer.poll() is None:outer.terminate()
        # Keep the original short capture deadline independently of readiness.
        marker.unlink()
        result=self.run_command(nested,timeout=.5)
        self.assertEqual(124,result.returncode);self.assertTrue(result.timed_out)
        if marker.exists():self.assertFalse(alive(int(marker.read_text())))

    def test_stalled_stdin_cannot_bypass_deadline(self):
        started=time.monotonic()
        result=capture([sys.executable,'-c','import time;time.sleep(12)'],
                       input='x'*2097152,timeout=.5,log_directory=self.root)
        self.assertTrue(result.timed_out)
        self.assertEqual(124,result.returncode)
        self.assertLess(time.monotonic()-started,7)

    def test_normal_exit_also_cleans_detached_children(self):
        marker=self.root/'detached-pid'
        code='import subprocess,sys,time;child=subprocess.Popen([sys.executable,"-c","import time;time.sleep(30)"],start_new_session=True);open(sys.argv[1],"w").write(str(child.pid))'
        result=self.run_command([sys.executable,'-c',code,str(marker)])
        self.assertEqual(0,result.returncode);self.assertFalse(alive(int(marker.read_text())))

    def test_live_recorded_shared_hermes_authority_outlives_its_client(self):
        import json
        package=self.root/'hermes_cli';package.mkdir();(package/'__init__.py').touch()
        profile=self.root/'profile';profile.mkdir()
        (package/'main.py').write_text('import os,json,time\nfrom pathlib import Path\ntext=Path("/proc/self/stat").read_text();fields=text[text.rfind(")")+2:].split()\nPath(os.environ["HERMES_HOME"],"gateway.lock").write_text(json.dumps({"kind":"hermes-gateway","pid":os.getpid(),"start_time":int(fields[19])}))\ntime.sleep(30)\n')
        marker=self.root/'gateway-pid'
        code='import os,sys,subprocess,time\nfrom pathlib import Path\nenv={**os.environ,"HERMES_HOME":sys.argv[1],"HERMES_GATEWAY_DETACHED":"1"}\nchild=subprocess.Popen([sys.executable,"-m","hermes_cli.main","gateway","run","--quiet"],cwd=sys.argv[2],env=env,start_new_session=True)\nPath(sys.argv[3]).write_text(str(child.pid))\nwhile not Path(sys.argv[1],"gateway.lock").exists():time.sleep(.01)'
        pid=None
        try:
            result=self.run_command([sys.executable,'-c',code,str(profile),str(self.root),str(marker)])
            self.assertEqual(0,result.returncode)
            pid=int(marker.read_text());self.assertTrue(alive(pid),'shared authority was killed with its completed client')
        finally:
            if pid is not None:
                try:os.kill(pid,signal.SIGTERM)
                except ProcessLookupError:pass

    def test_full_stream_remains_available_after_bounded_summary_tail(self):
        result=self.run_command([sys.executable,'-c','print("FIRST");print("x"*1000);print("y\\n"*40000);print("LAST")'])
        self.assertEqual(0,result.returncode);self.assertLessEqual(len(result.stdout.encode()),65536)
        lines=list(result.iter_lines());self.assertEqual('FIRST\n',lines[0]);self.assertEqual('LAST\n',lines[-1])

    def test_literal_stdin_and_missing_executable_status(self):
        text='literal $(not-a-shell) and Unicode: λ'
        result=capture([sys.executable,'-c','import sys;print(sys.stdin.read(),end="")'],input=text,timeout=5,log_directory=self.root)
        self.assertEqual(text,result.stdout);self.assertEqual(0,result.returncode)
        self.assertEqual(127,self.run_command(['/not-a-real-cortex-command']).returncode)


if __name__=='__main__':unittest.main()
