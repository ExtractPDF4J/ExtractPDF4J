import sys
import tempfile
import unittest
import subprocess
from pathlib import Path
import oracle_probe as probe


@unittest.skipUnless(sys.platform == "linux", "Linux process accounting")
class ProbeTest(unittest.TestCase):
    def test_success_and_error_count(self):
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp)
            (dest / "a.txt").write_text("10.5O", encoding="utf-8")
            job = [sys.executable, "-c", "import time;time.sleep(.15)"]
            row = probe.measure(job, [{"id": "a", "text": "10.50"}], dest, 10)
            self.assertEqual(row["errors"], 1)
            self.assertEqual(row["characters"], 5)
            self.assertEqual(row["cer_percent"], 20)
            self.assertGreater(row["peak_process_kib"], 0)
            self.assertGreater(row["sampled_tree_peak_kib"], 0)

    def test_failure_timeout_and_missing_outputs_never_count_as_success(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(subprocess.TimeoutExpired):
                probe.measure([sys.executable, "-c", "import time;time.sleep(5)"], [], Path(tmp), .1)
            with self.assertRaises(subprocess.CalledProcessError):
                probe.measure([sys.executable, "-c", "raise SystemExit(2)"], [], Path(tmp), 10)
            with self.assertRaises(FileNotFoundError):
                probe.measure([sys.executable, "-c", "pass"], [{"id":"x","text":"abc"}], Path(tmp), 10)
