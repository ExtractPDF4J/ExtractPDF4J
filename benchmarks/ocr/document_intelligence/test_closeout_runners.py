import json
from pathlib import Path
import tempfile
import unittest
from abbyy_export import convert, digest
from compare_abbyy import verify_exports
from evaluate_fields import load_cases, report
from locked_field_acceptance import gate

class RunnerContractTest(unittest.TestCase):
    def test_missing_vendor_output_is_not_a_comparison(self):
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaisesRegex(ValueError,"No actual ABBYY"):
                verify_exports([{"id":"example","sha256":"x"}],Path(d),"test","x")
    def test_lossless_adapter_and_provenance(self):
        # Synthetic INTERCHANGE fixture only; not an ABBYY extraction or metric.
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);source=root/"document";source.write_bytes(b"fixture")
            mapping=root/"mapping";mapping.write_text("identity")
            raw=root/"raw.csv"
            raw.write_text("surface,role,state,text,page,x,y,width,height\nfield,total,OBSERVED,-15.00,2,100,200,40,20\ncell,cell,OBSERVED,20,,,,,\n")
            data=convert(source,raw,"TEST FIXTURE — not ABBYY",mapping,"pixels",144)
            self.assertEqual(data["values"][0]["box"],[50,100,20,10])
            self.assertEqual(data["values"][0]["text"],"-15.00")
            self.assertIsNone(data["values"][1]["box"])
            self.assertEqual(data["provenance"]["exportSha256"],digest(raw))
            (root/"synthetic.json").write_text(json.dumps(data))
            case={"id":"synthetic","sha256":digest(source)}
            verify_exports([case],root,"TEST FIXTURE — not ABBYY",digest(mapping))
            with self.assertRaises(ValueError):verify_exports([case],root,"wrong",digest(mapping))
    def test_frozen_document_never_opened_by_dev_runner(self):
        with self.assertRaisesRegex(ValueError,"independent"):
            load_cases(Path("/does-not-exist"),"x","frozen")
    def test_acceptance_gate_rejects_no_data_failures_and_any_unsupported(self):
        row={"field_tp":95,"field_pred":100,"field_truth":100,"field_fp":5,"field_fn":5,
             "value_pred":100,"hallucinated":0,"abstentions":0,"failed":0,"invalid_derivations":0,"derived_checked":0}
        good=report([row])
        r={"overall":good,"strata":dict.fromkeys(("insurance_claims","gp_receipts","distorted_scans","handwriting"),good)}
        self.assertTrue(gate(r))
        for change in ({"failed":1},{"hallucinated":1},{"field_tp":94}):
            r["strata"]["handwriting"]=report([{**row,**change}]);self.assertFalse(gate(r))
        r["strata"]["handwriting"]=report([]);self.assertFalse(gate(r))
if __name__=="__main__":unittest.main()
