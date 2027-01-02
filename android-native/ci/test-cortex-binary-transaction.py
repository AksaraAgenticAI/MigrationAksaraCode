"""Real host file/exec transactions using fixture executables; not ARM64 acceptance."""
import fcntl
import json
import hashlib
import subprocess
import tarfile
import os
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

ASSETS=Path(__file__).resolve().parents[1]/'app/src/cortex/assets/cortex-foundation'
sys.path.insert(0,str(ASSETS))
from aksara_binary_transaction import OpenCodeTransaction, Failure, sha


class BinaryTransactionTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory(prefix='cortex-publication-')
        self.home=Path(self.temp.name)
        self.environment=patch.dict(os.environ,HOME=str(self.home));self.environment.start()
        self.transaction=OpenCodeTransaction()
        self.transaction.bin.mkdir(parents=True)
        self.old=self.transaction.target
        self.old.write_text('#!/bin/sh\necho old-version\n');self.old.chmod(0o755)
        self.old_hash=sha(self.old)
        self.candidate=self.home/'candidate'
        self.candidate.write_text('#!/bin/sh\necho new-version\n');self.candidate.chmod(0o755)
        self.new_hash=sha(self.candidate)

    def tearDown(self):
        self.environment.stop();self.temp.cleanup()

    def test_publish_and_explicit_rollback_verify_real_execution(self):
        with self.transaction.lock():
            self.transaction.publish(self.candidate)
            self.assertEqual(self.new_hash,sha(self.old))
            self.assertEqual('published',self.transaction.read()['phase'])
            self.assertTrue((self.transaction.store/(self.old_hash+'.bin')).is_file())
            version=self.transaction.restore(self.transaction.read(),'rolled-back')
            self.assertEqual('old-version',version)
            self.assertEqual(self.old_hash,sha(self.old))
            self.assertEqual('rolled-back',self.transaction.read()['phase'])

    def test_failed_candidate_leaves_existing_command_untouched(self):
        self.candidate.write_text('#!/bin/sh\necho failed-version\nexit 23\n')
        with self.transaction.lock(),self.assertRaises(Failure) as failure:
            self.transaction.publish(self.candidate)
        self.assertEqual(23,failure.exception.code)
        self.assertEqual(self.old_hash,sha(self.old))

    def test_failed_post_publication_probe_restores_previous_binary(self):
        self.candidate.write_text('#!/bin/sh\ncase "$0" in */bin/opencode) exit 17;; esac\necho candidate-version\n')
        with self.transaction.lock(),self.assertRaises(Failure) as failure:
            self.transaction.publish(self.candidate)
        self.assertEqual(17,failure.exception.code)
        self.assertEqual(self.old_hash,sha(self.old))
        self.assertEqual('restored-after-failure',self.transaction.read()['phase'])

    def test_independent_command_change_is_not_overwritten_by_rollback(self):
        with self.transaction.lock():
            self.transaction.publish(self.candidate)
            self.old.write_text('#!/bin/sh\necho independently-updated\n')
            changed=sha(self.old)
            with self.assertRaises(Failure) as failure:self.transaction.restore(self.transaction.read(),'rolled-back')
            self.assertEqual(75,failure.exception.code)
            self.assertEqual(changed,sha(self.old))

    def test_damaged_backup_cannot_replace_current_binary(self):
        with self.transaction.lock():
            self.transaction.publish(self.candidate)
            (self.transaction.store/(self.old_hash+'.bin')).write_text('corrupt')
            with self.assertRaises(Failure):self.transaction.restore(self.transaction.read(),'rolled-back')
            self.assertEqual(self.new_hash,sha(self.old))

    def test_retry_after_interrupted_publication_keeps_the_original_backup(self):
        with self.transaction.lock():
            self.transaction.publish(self.candidate)
            record=self.transaction.read();self.transaction.write({**record,'phase':'prepared'})
            self.transaction.publish(self.candidate)
            self.assertEqual(self.old_hash,self.transaction.read()['old_sha'])
            self.assertEqual('published',self.transaction.read()['phase'])
            self.assertEqual(self.old_hash,sha(self.transaction.store/(self.old_hash+'.bin')))

    def test_only_the_copy_that_can_be_restored_is_kept(self):
        mine=self.transaction.store/'notes.bin'
        with self.transaction.lock():
            mine.write_text('not a managed copy')
            for version in ('two','three','four'):
                self.candidate.write_text('#!/bin/sh\necho '+version+'\n')
                previous=sha(self.old);self.transaction.publish(self.candidate)
                self.assertEqual({previous+'.bin','notes.bin'},{p.name for p in self.transaction.store.glob('*.bin')})
            # A failed candidate removes nothing.
            self.candidate.write_text('#!/bin/sh\nexit 9\n')
            with self.assertRaises(Failure):self.transaction.publish(self.candidate)
            self.assertEqual('three',self.transaction.restore(self.transaction.read(),'rolled-back'))

    def test_missing_previous_copy_is_explicit_not_fake_rollback(self):
        self.old.unlink()
        with self.transaction.lock():
            self.transaction.publish(self.candidate)
            self.assertIsNone(self.transaction.read()['old_sha'])
            with self.assertRaises(Failure) as failure:self.transaction.restore(self.transaction.read(),'rolled-back')
            self.assertEqual(69,failure.exception.code)
            self.assertEqual(self.new_hash,sha(self.old))

    def test_symbolic_link_target_is_retained(self):
        self.old.unlink();keep=self.home/'user-command';keep.write_text('preserve')
        self.old.symlink_to(keep)
        with self.transaction.lock(),self.assertRaises(Failure):self.transaction.publish(self.candidate)
        self.assertTrue(self.old.is_symlink());self.assertEqual('preserve',keep.read_text())

    def test_cli_update_and_rollback_are_consented_locked_and_preserve_user_files(self):
        state=self.home/'.local/state/aksara-agents';cache=state/'cache';cache.mkdir(parents=True)
        archive=cache/'opencode-v2.4.0-arm64.tar.gz'
        with tarfile.open(archive,'w:gz') as out:out.add(self.candidate,arcname='opencode')
        digest=hashlib.sha256(archive.read_bytes()).hexdigest()
        script=self.home/'aksara-agents'
        source=(ASSETS/'aksara-agents').read_text()
        source=source.replace('/usr/local/bin/aksara-agents',str(script))
        source=source.replace('/usr/local/bin/aksara-resilience',str(ASSETS/'aksara-resilience'))
        source=source.replace('/usr/local/bin/aksara_binary_transaction.py',str(ASSETS/'aksara_binary_transaction.py'))
        source=source.replace('fed468566215fd38b26abab99018240c0d30772d3f45aee25621664ceff7e360',digest)
        script.write_text(source)
        project=self.home/'project.txt';project.write_text('preserve project')
        config=self.home/'.config/opencode/opencode.json';config.parent.mkdir(parents=True);config.write_text('preserve configuration')
        tools=self.home/'fixture-tools';tools.mkdir()
        curl=tools/'curl';curl.write_text('#!/bin/sh\nexit 99\n');curl.chmod(0o755)
        environment={**os.environ,'PATH':str(tools)+':'+os.environ['PATH']}
        def call(operation,reply):
            return subprocess.run(['bash',str(script),operation,'opencode'],input=reply,text=True,capture_output=True,timeout=15,env=environment)
        declined=call('update','BATAL\n')
        self.assertEqual(0,declined.returncode);self.assertEqual(self.old_hash,sha(self.old))
        updated=call('update','SETUJU\n')
        self.assertEqual(0,updated.returncode,updated.stdout+updated.stderr)
        self.assertEqual(self.new_hash,sha(self.old));self.assertEqual('verified',(state/'installed-opencode').read_text().strip())
        declined=call('rollback','BATAL\n')
        self.assertEqual(0,declined.returncode);self.assertEqual(self.new_hash,sha(self.old))
        self.old.write_text('#!/bin/sh\necho user-change\n')
        changed=sha(self.old)
        refused=call('rollback','SETUJU\n')
        self.assertEqual(75,refused.returncode,refused.stdout+refused.stderr);self.assertEqual(changed,sha(self.old))
        self.old.write_bytes(self.candidate.read_bytes())
        restored=call('rollback','SETUJU\n')
        self.assertEqual(0,restored.returncode,restored.stdout+restored.stderr);self.assertEqual(self.old_hash,sha(self.old))
        self.assertEqual('preserve project',project.read_text());self.assertEqual('preserve configuration',config.read_text())

    def test_publication_lock_excludes_second_writer(self):
        with self.transaction.lock():
            other=OpenCodeTransaction()
            with self.assertRaises(Failure) as failure:
                with other.lock():pass
            self.assertEqual(75,failure.exception.code)


if __name__=='__main__':unittest.main()
