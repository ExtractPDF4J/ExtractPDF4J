"""Synthetic scorer/interop unit fixtures only, never actual ABBYY outputs."""
import json
from pathlib import Path
import tempfile
import unittest
from phase7_compare import (calculate, check_lock, load_vendor, score_one, sha,
                            delta, summary)

BOX=[10,10,30,15]
TABLE=[0,0,100,100]
def value(text="12.00",box=BOX,page=1):
    return {"text":text,"type":"text","source_text":text,"box":box,"page":page}
def case():
    v=value()
    return {"id":"fictional","sha256":"a"*64,"document_type":"GP_RECEIPT","content":"printed",
            "rotation":0,"fields":[{"key":"total",**v}],"observations":[v],
            "records":[{"kind":"RECEIPT_ITEM","values":{"amount":v}}],
            "tables":[{"page":1,"box":TABLE,"cells":[{"row":0,"column":0,"rowSpan":1,"columnSpan":1,**v}]}]}
def output():
    v={**value(),"state":"OBSERVED"}
    return {"schemaVersion":2,"inputSha256":"a"*64,
            "records":[{"id":"r","kind":"RECEIPT_ITEM","complete":True}],
            "tables":[{"id":"t","page":1,"box":TABLE}],
            "values":[{"surface":"field","role":"total",**v},
                      {"surface":"record:RECEIPT_ITEM","role":"amount","record_id":"r",**v},
                      {"surface":"cell","role":"cell","table_id":"t","row":0,"column":0,"rowSpan":1,"columnSpan":1,**v}]}

class Phase7Tests(unittest.TestCase):
    def test_exact_grouped_record_cell_and_field(self):
        r=score_one(case(),output(),"common")
        self.assertEqual((r["field_tp"],r["record_tp"],r["cell_tp"],r["hallucinated"]),(2,1,1,0))
    def test_bad_geometry_does_not_earn_cell_or_record_match(self):
        d=output()
        d["values"][1]["box"]=[500,500,30,15]
        d["values"][2]["text"]="120.00"
        r=score_one(case(),d,"common")
        self.assertEqual((r["field_tp"],r["record_tp"],r["cell_tp"],r["hallucinated"]),(1,0,0,2))
        self.assertEqual((r["record_pred"],r["cell_pred"]),(1,1))
    def test_duplicate_group_cannot_match_twice(self):
        d=output();d["records"].append({"id":"r2","kind":"RECEIPT_ITEM","complete":True})
        d["values"].append({**d["values"][1],"record_id":"r2"})
        r=score_one(case(),d,"common");self.assertEqual((r["record_tp"],r["record_pred"]),(1,2))
    def test_record_role_group_is_not_inferred_from_truth(self):
        d=output();d["records"][0]["complete"]=False
        r=score_one(case(),d,"common");self.assertEqual(r["record_tp"],0)
    def test_wrong_span_is_not_exact_even_with_correct_text(self):
        d=output();d["values"][-1]["columnSpan"]=2
        self.assertEqual(score_one(case(),d,"common")["cell_tp"],0)
    def test_missing_document_remains_in_denominator(self):
        r=score_one(case(),None,"common")
        self.assertEqual((r["failed"],r["field_fn"],r["record_truth"],r["cell_truth"]),(1,2,1,1))
        report=calculate([case()],[("test","common",{"fictional":(None,1.0)})],"dev")
        self.assertEqual(report["engines"]["test"]["overall"]["records"]["recall"]["estimate"],0)
    def test_undefined_precision_not_a_perfect_score(self):
        r=score_one(case(),None,"common");r["elapsed_seconds"]=1
        self.assertIsNone(summary([r])["records"]["precision"]["estimate"])
    def test_paired_bootstrap_and_empty_denominators(self):
        a=[{"tp":1,"n":1},{"tp":0,"n":1}];b=[{"tp":0,"n":1},{"tp":0,"n":1}]
        result=delta(a,b,"tp","n")
        self.assertEqual(result["estimate"],.5)
        self.assertEqual(result["paired_bootstrap95_document_cluster"],[0,1])
        self.assertIsNone(delta([],[],"tp","n")["estimate"])
    def test_frozen_rejected_before_open(self):
        from evaluate_fields import load_cases
        with self.assertRaises(ValueError):load_cases(Path("/no-access"),"a","frozen")
    def test_actual_native_digest_and_complete_ledger_required(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            mapping=root/"mapping.txt";mapping.write_text("fictional test mapping")
            native=root/"synthetic-not-abbyy.bin";native.write_bytes(b"UNIT TEST ONLY")
            doc=output();doc.update(nativeSha256=sha(native),mappingSha256=sha(mapping))
            mapped=root/"neutral.json";mapped.write_text(json.dumps(doc))
            artifact=root/"core.jar";artifact.write_bytes(b"SYNTHETIC JAR TEST")
            command=["java","-jar",str(artifact)]
            lock={"version":1,"engine":"ABBYY","engine_version":"UNIT TEST ONLY",
                  "manifest_sha256":"b"*64,"core_revision":"c"*40,"split":"dev",
                  "settings":{"language":"eng"},"environment":{"test":True},"timeout_seconds":120,
                  "mapping_sha256":sha(mapping),"core_command":command,
                  "core_artifact_file":artifact.name,"core_artifact_sha256":sha(artifact)}
            lockpath=root/"lock.json";lockpath.write_text(json.dumps(lock))
            locksha=sha(lockpath)
            self.assertEqual(check_lock(lockpath,locksha,"b"*64,"c"*40,"dev","ABBYY",command),lock)
            with self.assertRaisesRegex(ValueError,"command"):
                check_lock(lockpath,locksha,"b"*64,"c"*40,"dev","ABBYY",["other"])
            ledger={"version":1,"lock_sha256":locksha,"engine":"ABBYY","engine_version":"UNIT TEST ONLY",
                    "mapping_file":mapping.name,"cases":{"fictional":{"input_sha256":"a"*64,"status":"ok",
                        "elapsed_seconds":1,"native_file":native.name,"native_sha256":sha(native),
                        "mapped_file":mapped.name,"mapped_sha256":sha(mapped)}}}
            lp=root/"ledger.json";lp.write_text(json.dumps(ledger))
            self.assertEqual(load_vendor(lp,sha(lp),[case()],lock,locksha)["fictional"][0],doc)
            artifact.write_bytes(b"changed")
            with self.assertRaisesRegex(ValueError,"altered"):
                check_lock(lockpath,locksha,"b"*64,"c"*40,"dev","ABBYY",command)
            native.write_bytes(b"changed")
            with self.assertRaisesRegex(ValueError,"altered"):
                load_vendor(lp,sha(lp),[case()],lock,locksha)
            ledger["cases"]={};lp.write_text(json.dumps(ledger))
            with self.assertRaisesRegex(ValueError,"every input"):
                load_vendor(lp,sha(lp),[case()],lock,locksha)
            ledger["cases"]={"fictional":{"input_sha256":"a"*64,"status":"timeout","elapsed_seconds":120}}
            lp.write_text(json.dumps(ledger))
            with self.assertRaisesRegex(ValueError,"No actual"):
                load_vendor(lp,sha(lp),[case()],lock,locksha)

if __name__=="__main__":
    unittest.main()
