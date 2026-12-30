import copy
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from evaluate import (canonical, normalize, score_case, load_manifest, maximum_matching,
                      matches_record, matches_value, evidence_status, metric, match_tables)
from api_contract import diff

BOX=[10,20,100,12]
def truth(text="19.50",kind="decimal",box=BOX):
    return {"text":text,"type":kind,"page":1,"source_text":text,"box":box}
def token(text="19.50",box=BOX):
    return {"rawText":text,"sourceBox":box,"confidence":90}
def value(text="19.50",box=BOX,ids=[0]):
    return {"text":text,"observedText":text,"page":1,"sourceBox":box,"tokenIndices":ids,
            "minimumOcrConfidence":90,"provenance":"table_cell","_page":1}
def fixture():
    desc=[10,40,50,12]
    r={"kind":"RECEIPT_LINE","values":{"description":truth("Service","text",desc),"amount":truth()}}
    obs=[{"text":"19.50","page":1,"box":BOX},{"text":"Service","page":1,"box":desc}]
    cell={"row":0,"column":0,"rowSpan":1,"columnSpan":1,"text":"19.50","box":BOX}
    table={"page":1,"box":BOX,"cells":[cell]}
    case={"records":[r],"fields":[],"tables":[table],"observations":obs}
    doc={"schemaVersion":1,"mode":"OCR","pages":[{"page":1,"fields":[],"records":[
        {"kind":"RECEIPT_LINE","values":{"description":value("Service",desc,[1]),"amount":value()}}]}],
         "evidence":{"pages":[{"page":1,"fields":[token(),token("Service",desc)],
                               "layout":{"tables":[{**copy.deepcopy(table),"kind":"BORDERLESS_TABLE"}]}}]}}
    doc["evidence"]["pages"][0]["layout"]["tables"][0]["cells"][0]["tokens"]=[0]
    return case,doc

class EvaluationTest(unittest.TestCase):
    def test_exact_normalization_preserves_case_digits_punctuation(self):
        self.assertEqual(normalize("A\u0301  12.0\nB"),"Á 12.0 B")
        self.assertNotEqual(normalize("15.50"),normalize("15.5"))
        self.assertNotEqual(normalize("Café"),normalize("CAFE"))
        self.assertEqual(canonical("1,250.00","decimal"),canonical("1250","decimal"))
        self.assertIsNone(canonical("1,25.00","decimal"))
        self.assertIsNone(canonical("NZD 10.00","decimal"))
        self.assertNotEqual(canonical("-10","decimal"),canonical("10","decimal"))

    def test_exact_and_grounded_records(self):
        c,d=fixture();s=score_case(c,d)
        self.assertEqual((s["record_grounded"],s["record_content"],s["cell_exact"],s["unsupported_values"]),(1,1,1,0))
        d["pages"][0]["records"][0]["values"]["amount"]["page"]=2
        s=score_case(c,d)
        self.assertEqual((s["record_grounded"],s["record_content"],s["bad_evidence"]),(0,1,1))

    def test_full_cell_envelope_uses_grounded_token_span_not_cell_area(self):
        c,d=fixture()
        d["pages"][0]["records"][0]["values"]["amount"]["sourceBox"]=[0,0,600,100]
        self.assertEqual(score_case(c,d)["record_grounded"],1)

    def test_extra_record_and_extra_cell_reduce_precision(self):
        c,d=fixture();d["pages"][0]["records"]*=2
        d["evidence"]["pages"][0]["layout"]["tables"][0]["cells"]*=2
        s=score_case(c,d)
        self.assertEqual((s["record_pred"],s["record_grounded"]),(2,1))
        self.assertEqual((s["cell_pred"],s["cell_exact"]),(2,1))

    def test_wrong_span_wrong_page_and_wrong_amount_never_match(self):
        c,d=fixture()
        d["evidence"]["pages"][0]["layout"]["tables"][0]["cells"][0]["rowSpan"]=2
        d["pages"][0]["records"][0]["values"]["amount"]["text"]="19.00"
        s=score_case(c,d);self.assertEqual((s["cell_exact"],s["record_content"],s["source_mismatch"]),(0,0,1))

    def test_correct_content_with_wrong_geometry_is_not_grounded(self):
        c,d=fixture()
        v=d["pages"][0]["records"][0]["values"]["amount"]
        v["sourceBox"]=[500,500,100,12]
        s=score_case(c,d);self.assertEqual((s["record_content"],s["record_grounded"],s["bad_evidence"]),(1,0,1))
        v["sourceBox"]=[BOX[0],BOX[1],1,1]
        self.assertEqual(score_case(c,d)["bad_evidence"],1)

    def test_no_output_is_not_perfect_recall(self):
        c,d=fixture();s=score_case(c,None,True)
        self.assertEqual((s["failed"],s["record_truth"],s["cell_truth"],s["record_grounded"]),(1,1,1,0))
        self.assertIsNone(metric([s],"record_grounded","record_pred")["estimate"])
        self.assertEqual(metric([s],"record_grounded","record_truth")["estimate"],0)

    def test_missing_ground_truth_source_not_supported(self):
        c,d=fixture();c["observations"].pop(0)
        self.assertEqual(score_case(c,d)["source_mismatch"],2)

    def test_valid_derived_and_modified_total(self):
        b=[12,45,100,12];tokens={1:[token(),token("10.50",b)]}
        obs=[{"page":1,"text":"19.50","box":BOX},{"page":1,"text":"10.50","box":b}]
        v={"origin":"DERIVED","provenance":"derived","text":"30.00","page":1,"_page":1,"minimumOcrConfidence":90,
           "derivation":{"operation":"sum","inputs":[value(),value("10.50",b,[1])]}}
        self.assertEqual(evidence_status(v,tokens,obs),"ok")
        v["_evidence"]="ok"
        target={"origin":"DERIVED","page":1,"text":"30.00","type":"decimal","operation":"sum",
                "inputs":[truth(),truth("10.50","decimal",b)]}
        self.assertTrue(matches_value(v,target,True))
        target["inputs"][0]=truth("19.50","decimal",[500,500,100,12])
        self.assertFalse(matches_value(v,target,True))
        v["text"]="31.00";self.assertEqual(evidence_status(v,tokens,obs),"derived_invalid")

    def test_frozen_requires_commitment_and_hash_checks(self):
        with tempfile.TemporaryDirectory() as t:
            p=Path(t);(p/"a.png").write_bytes(b"sample")
            c,d=fixture();c.update(id="a",file="a.png",sha256=hashlib.sha256(b"sample").hexdigest(),
                                   rights="owned synthetic",document_type="RECEIPT",content="printed",rotation=0,family_id="frozen-family")
            manifest=p/"manifest.json";manifest.write_text(json.dumps({"version":1,"split":"frozen","cases":[c]}))
            sha=hashlib.sha256(manifest.read_bytes()).hexdigest()
            with self.assertRaises(ValueError):load_manifest(manifest,"frozen")
            with self.assertRaises(ValueError):load_manifest(manifest,"frozen","0"*64)
            empty={"sha256":[],"families":[]}
            with self.assertRaises(ValueError):load_manifest(manifest,"frozen",sha)
            load_manifest(manifest,"frozen",sha,empty)
            with self.assertRaises(ValueError):load_manifest(manifest,"frozen",sha,{"sha256":[],"families":["frozen-family"]})
            with self.assertRaises(ValueError):load_manifest(manifest,"frozen",sha,{"sha256":[c["sha256"]],"families":[]})
            (p/"a.png").write_bytes(b"changed")
            with self.assertRaises(ValueError):load_manifest(manifest,"frozen",sha,empty)

    def test_cross_assignment_uses_maximum_matching(self):
        self.assertEqual(len(maximum_matching([1,2],[1,2],lambda a,b:a==1 or b==1)),2)

    def test_api_additions_allowed_removal_rejected(self):
        self.assertFalse(diff({"public class X":["public int a();"]},{"public class X":["public int a();","public int b();"]}))
        self.assertTrue(diff({"public class X":["public int a();"]},{"public class X":["public long a();"]}))

if __name__=="__main__":unittest.main()
