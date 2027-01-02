"""Real host process/pipe/deadline tests, not Android runtime acceptance."""
import os
import signal
from pathlib import Path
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

    def test_a_supervised_program_starts_without_the_signals_android_blocks(self):
        # As the application starts it: a loop that prints into a closed pipe ends only when SIGPIPE reaches it.
        hidden={signal.SIGPIPE,signal.SIGQUIT,signal.SIGUSR1}
        before=signal.pthread_sigmask(signal.SIG_BLOCK,hidden)
        try:
            result=subprocess.run([sys.executable,str(ASSETS/'aksara-supervisor.py'),'bash','-c',
                'grep -E "Sig(Blk|Ign)" /proc/self/status; while :; do echo line; done | head -1; echo "${PIPESTATUS[0]}"'],
                capture_output=True,text=True,timeout=20)
        finally:signal.pthread_sigmask(signal.SIG_SETMASK,before)
        self.assertEqual(['SigBlk:\t'+'0'*16,'SigIgn:\t'+'0'*16,'line','141'],result.stdout.splitlines())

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
