import unittest
import evaluate_trocr_onnx as evaluator


class QuantisationMeasurementTest(unittest.TestCase):
    def test_incomplete_batch_cannot_lower_error_rate(self):
        evaluator.validate_results([{}, {}], ["observed", ""])
        for bad in (["one"], ["one", None], ["one", "two", "extra"]):
            with self.assertRaises(ValueError):
                evaluator.validate_results([{}, {}], bad)

    def test_memory_unit_or_explicit_unavailable(self):
        peak=evaluator.peak_kib()
        if peak is not None:
            self.assertGreater(peak, 0)
