import importlib.util
from pathlib import Path
import sys
import tempfile
import unittest
import json
ASSETS=Path(__file__).resolve().parents[1]/"app/src/cortex/assets/cortex-foundation"
sys.path.insert(0,str(ASSETS))
spec=importlib.util.spec_from_file_location("acceptance",ASSETS/"aksara-hermes-acceptance.py")
acceptance=importlib.util.module_from_spec(spec)
spec.loader.exec_module(acceptance)

class SemanticRegression(unittest.TestCase):
    def test_prime_semantics_not_modulo(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/"primes.json"
            p.write_text(json.dumps([n%10 for n in range(1,1001)]))
            with self.assertRaises(ValueError):acceptance.check_primes(p)
            p.write_text(json.dumps(acceptance.expected_primes()))
            self.assertEqual(acceptance.check_primes(p),{"count":168,"first":2,"last":997})
    def test_missing_video_is_not_success(self):
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaises(ValueError):acceptance.check_video(Path(d)/"neural.mp4")
if __name__=="__main__":unittest.main()
