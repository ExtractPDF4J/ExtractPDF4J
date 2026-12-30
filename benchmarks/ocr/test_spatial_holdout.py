import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from score_spatial_holdout import score

class SpatialHoldoutMetricsTest(unittest.TestCase):
    def test_missing_outputs_and_extra_rows_remain_in_denominator(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            source=root/"receipt.png"
            source.write_bytes(b"synthetic")
            manifest=root/"holdout.json"
            manifest.write_text(json.dumps([dict(id="one",file=source.name,
                 sha256=hashlib.sha256(source.read_bytes()).hexdigest(),
                 expected_records=[dict(description="A",amount="1.20"),dict(description="B",amount="3.00")])]))
            self.assertEqual(score(manifest,root)["recall"],0)
            def record(desc,amount):
                return dict(kind="RECEIPT_LINE",values=dict(description=dict(text=desc),amount=dict(text=amount)))
            (root/"receipt.png.json").write_text(json.dumps(dict(documentType="RECEIPT",pages=[
                dict(records=[record("A","1.20"),record("X","9.00")])])))
            actual=score(manifest,root)
            self.assertEqual(actual["precision"],.5)
            self.assertEqual(actual["recall"],.5)
            self.assertEqual(actual["f1"],.5)
            source.write_bytes(b"changed")
            with self.assertRaises(ValueError):score(manifest,root)
