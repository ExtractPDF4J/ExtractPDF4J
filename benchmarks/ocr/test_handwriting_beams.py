import unittest
from unittest.mock import patch
import contextlib
import io
import run_trocr


class DecodeBudgetTest(unittest.TestCase):
    def test_reject_invalid_beam_count_before_model_loading(self):
        for value in ("0", "5", "invalid"):
            with patch("sys.argv", ["run_trocr", "in", "--model-dir", "model", "--output", "out", "--beams", value]):
                with contextlib.redirect_stderr(io.StringIO()) as err, self.assertRaises(SystemExit):
                    run_trocr.main()
                self.assertIn("argument --beams", err.getvalue())
