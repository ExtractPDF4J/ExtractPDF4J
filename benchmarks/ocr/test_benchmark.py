import unittest
from benchmark import evaluate, distance

class BenchmarkTest(unittest.TestCase):
    def setUp(self):
        self.manifest = {"cases": [{"id": "one", "sha256": "abc", "text": "Balance 10.00",
            "verification": {"status": "human-verified", "reviewer": "test-fixture"},
            "rows": [{"amount": "10.00"}]}]}
        self.result = {"engine": "test", "version": "fixture-only", "documents": {
            "one": {"input_sha256": "abc", "text": "Balance 10.00", "fields": {"amount": {"text": "10.00", "accepted": True}}}}}
    def test_missing_abbyy_is_not_a_comparison(self):
        report = evaluate(self.manifest, {"test": self.result, "abbyy": None})
        self.assertEqual(report["engines"]["abbyy"]["status"], "not-run")
        self.assertFalse(report["paired_comparison_complete"])
    def test_amount_errors_are_not_normalized_away(self):
        self.result["documents"]["one"]["fields"]["amount"]["text"] = "1000"
        report = evaluate(self.manifest, {"test": self.result})["engines"]["test"]
        self.assertEqual(report["field_exact_accuracy"], 0)
        self.assertEqual(report["accepted_field_accuracy"], 0)
    def test_missing_documents_count_against_coverage(self):
        self.result["documents"] = {}
        result = evaluate(self.manifest, {"test": self.result})["engines"]["test"]
        self.assertEqual(result["coverage"], 0)
        self.assertEqual(result["field_exact_accuracy"], 0)
        self.assertEqual(result["document_exact_accuracy"], 0)
    def test_different_scan_is_rejected(self):
        self.result["documents"]["one"]["input_sha256"] = "changed"
        with self.assertRaises(ValueError): evaluate(self.manifest, {"test": self.result})
    def test_unverified_truth_cannot_support_claims(self):
        self.manifest["cases"][0]["verification"] = {"status": "unreviewed"}
        self.assertFalse(evaluate(self.manifest, {"test": self.result})["eligible_for_accuracy_claims"])
    def test_absent_timing_is_unknown_not_zero(self):
        result = evaluate(self.manifest, {"test": self.result})["engines"]["test"]
        self.assertIsNone(result["runtime_seconds"])
        self.assertEqual(result["timing_coverage"], 0)
    def test_printed_and_handwritten_are_reported_separately(self):
        self.manifest["cases"][0]["content"] = "printed"
        self.manifest["cases"].append({"id": "hand", "sha256": "def", "text": "writing", "content": "handwritten"})
        report = evaluate(self.manifest, {"test": self.result})
        self.assertEqual(report["by_content"]["printed"]["test"]["coverage"], 1)
        self.assertEqual(report["by_content"]["handwritten"]["test"]["coverage"], 0)
    def test_edit_distance(self):
        self.assertEqual(distance("abc", "axc"), 1)
        self.assertEqual(distance(["one", "two"], ["one"]), 1)

if __name__ == "__main__": unittest.main()
