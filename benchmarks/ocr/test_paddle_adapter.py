"""Test actual adapter geometry/recognition contract without downloading models."""
import importlib.util
from pathlib import Path
import unittest
path = Path(__file__).resolve().parents[2] / "tools/ocr_adapters/paddleocr_tsv.py"
spec = importlib.util.spec_from_file_location("paddle_adapter", path)
adapter = importlib.util.module_from_spec(spec)
spec.loader.exec_module(adapter)


class PaddleAlignmentTest(unittest.TestCase):
    def result(self, words):
        return {"rec_texts": ["Dose: 5 mg"], "rec_scores": [.9],
                "rec_polys": [[[5, 10], [100, 10], [100, 34], [5, 34]]],
                "text_word": [words],
                "text_word_boxes": [[[5+i*25, 10, 24+i*25, 34] for i in range(len(words))]]}

    def test_complete_aligned_words_retained(self):
        rows = list(adapter.regions(self.result(["Dose:", "5", "mg"])))
        self.assertEqual([r[2] for r in rows], ["Dose:", "5", "mg"])
        self.assertEqual([r[-1] for r in rows], ["WORD"]*3)
        self.assertTrue(all(r[3] == 90 for r in rows))

    def test_lost_punctuation_or_digits_keep_observed_line(self):
        for words in (["Dose", "5", "mg"], ["Dose:", "mg"]):
            rows = list(adapter.regions(self.result(words)))
            self.assertEqual(len(rows), 1)
            self.assertEqual(rows[0][2], "Dose: 5 mg")
            self.assertEqual(rows[0][-1], "LINE")
            self.assertEqual(rows[0][-2], [5, 10, 100, 34])

    def test_alignment_mismatch_fails_closed(self):
        data = self.result(["Dose:", "5", "mg"])
        data["text_word_boxes"][0].pop()
        with self.assertRaises(ValueError):
            list(adapter.regions(data))
