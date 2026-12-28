import unittest
from prepare_gnhk_test import transcription

class GnhkImportTest(unittest.TestCase):
    def word(self, text, x, line=1, kind="H"):
        return {"text": text, "line_idx": line, "type": kind,
                "polygon": {"x0": x, "x1": x+4, "x2": x+4, "x3": x}}

    def test_preserves_case_digits_punctuation_and_order(self):
        self.assertEqual(transcription([self.word("5.00", 60), self.word("Fee:", 10),
                                       self.word("NZD", 15, 2)]), "Fee: 5.00\nNZD")

    def test_unreadable_or_printed_is_not_scored_as_handwriting(self):
        for words in ([], [self.word("%NA%", 1)], [self.word("text", 1, kind="P")]):
            self.assertIsNone(transcription(words))
