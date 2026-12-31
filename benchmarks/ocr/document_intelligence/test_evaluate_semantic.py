import unittest
import json
from pathlib import Path
from api_contract import inventory, diff
from unittest.mock import patch
from evaluate_semantic import valid_derived, failure, score, validate, confidence_audit, continued_record_scores, business_record_scores, logical_record_scores, open_schema_scores

class SemanticEvaluatorTest(unittest.TestCase):
    def test_merged_api_contract_when_core_built(self):
        root=Path(__file__).resolve().parents[3]
        classes=root/"extractpdf4j-core"/"target"/"classes"
        if not classes.is_dir():self.skipTest("Compile core before running API inventory")
        snapshot=json.loads(Path(__file__).with_name("api-pr166-merged.json").read_text())
        self.assertEqual([],diff(snapshot,inventory(classes,"javap")))
    def test_missing_predictions_keep_denominators(self):
        c={"fields":[{}],"records":[{"kind":"BANK_TRANSACTION"}],"association_truth":[{}],
           "reconciliation_truth":[{}],"page_type_truth":[{}]}
        v=failure(c)
        for k in ("field_truth","association_truth","reconcile_truth","classification_truth","page_type_truth","transaction_truth"):
            self.assertEqual(1,v[k])
        for k in ("field_match","association_match","reconcile_match","transaction_match"):self.assertEqual(0,v[k])

    def test_derived_is_independently_recomputed_and_bound_to_inputs(self):
        def inp(cid,role,value,typ,cc=None):
            return {"claimId":cid,"role":role,"assertion":{"state":"OBSERVED","normalized":{"type":typ,"value":value,"currency":cc},"evidenceRefs":[cid]}}
        i=[inp("q","quantity","2","DECIMAL"),inp("p","unit_price","12.00","MONEY","NZD")]
        t=inp("a","amount","25.00","MONEY","NZD")
        claims={x["claimId"]:x["assertion"] for x in i+[t]}
        c={"operation":"MULTIPLY","status":"MISMATCH","difference":"1.00","target":t,"inputs":i,
           "derived":{"state":"DERIVED","value":"24.00","currency":"NZD","inputs":i,"evidenceRefs":["q","p"]}}
        with patch("evaluate_semantic.supported",return_value=True):
            self.assertTrue(valid_derived({}, {},c,claims))
            self.assertFalse(valid_derived({}, {},{**c,"status":"RECONCILED"},claims))
            self.assertFalse(valid_derived({}, {},{**c,"derived":{**c["derived"],"value":"25.00"}},claims))
            self.assertFalse(valid_derived({}, {},c,{**claims,"q":{}}))
    def test_confidence_audit_rejects_wrong_dimension_and_guessed_score(self):
        a={"subjectId":"x","dimension":"OCR_RECOGNITION","support":"SUPPORTED","evidenceRefs":["r"],
           "minimumRawOcrConfidence":71.0,"heuristicAssociationSupport":None,"basis":"recognition only"}
        doc={"fields":[{"id":"x","assertion":{"state":"OBSERVED"}}],"cells":[],"records":[],
             "graph":{"nodes":[],"edges":[]},"evidence":[{"id":"r","rawConfidence":71.0}],
             "semantic":{"confidenceAssessments":[a,{**a,"minimumRawOcrConfidence":99.0},
                 {**a,"dimension":"SEMANTIC_INTERPRETATION"},{**a,"evidenceRefs":["missing"]}]}}
        self.assertEqual((4,3),confidence_audit(doc))
    def test_record_continuation_rejects_dropped_and_fabricated_roles(self):
        def v(page,text,ref):
            return {"page":page,"observedText":text,"normalized":{"value":text},"state":"OBSERVED","evidenceRefs":[ref]}
        a={"id":"a","page":1,"kind":"INVOICE_LINE","values":{"record_reference":v(1,"R-1","r1"),"description":v(1,"Part","d")}}
        b={"id":"b","page":2,"kind":"INVOICE_LINE","values":{"record_reference":v(2,"R-1","r2"),"amount":v(2,"5.00","m")}}
        link={"fromRecordId":"a","toRecordId":"b","verified":True,"complete":True,"unresolvedRoles":[],
              "evidenceRefs":["r1","r2","d","m"],"observedRoleClaimIds":{
                  "record_reference":["a/value/record_reference","b/value/record_reference"],
                  "description":["a/value/description"],"amount":["b/value/amount"]}}
        doc={"records":[a,b],"graph":{"edges":[{"from":"a","to":"b","relation":"CONTINUES_RECORD"}]},
             "evidence":[{"id":r} for r in link["evidenceRefs"]],"semantic":{"recordContinuations":[link]}}
        with patch("evaluate_semantic.supported",return_value=True):
            self.assertEqual(0,continued_record_scores({},doc)["record_continuation_invalid"])
            for roles in ({"amount":["b/value/amount"]},{**link["observedRoleClaimIds"],"amount":["a/value/amount"]}):
                doc["semantic"]["recordContinuations"]=[{**link,"observedRoleClaimIds":roles}]
                self.assertEqual(1,continued_record_scores({},doc)["record_continuation_invalid"])
    def test_logical_records_keep_original_truth_and_reject_duplicate_predictions(self):
        def v(page,text,ref):
            return {"page":page,"observedText":text,"sourceBox":[0,0,10,10],"normalized":{"type":"TEXT","value":text},"state":"OBSERVED","evidenceRefs":[ref]}
        a={"id":"a","page":1,"kind":"INVOICE_LINE","complete":False,"values":{"record_reference":v(1,"R-1","r1"),"description":v(1,"Part","d")}}
        b={"id":"b","page":2,"kind":"INVOICE_LINE","complete":False,"values":{"record_reference":v(2,"R-1","r2"),"amount":v(2,"5.00","m")}}
        roles={"record_reference":["a/value/record_reference","b/value/record_reference"],"description":["a/value/description"],"amount":["b/value/amount"]}
        link={"fromRecordId":"a","toRecordId":"b","verified":True,"complete":True,"unresolvedRoles":[],"evidenceRefs":["r1","r2","d","m"],"observedRoleClaimIds":roles}
        logical={"fragmentIds":["a","b"],"complete":True,"unresolvedRoles":[],"evidenceRefs":link["evidenceRefs"],"observedRoleClaimIds":roles}
        doc={"records":[a,b],"graph":{"edges":[{"from":"a","to":"b","relation":"CONTINUES_RECORD"}]},"evidence":[{"id":r} for r in link["evidenceRefs"]],"semantic":{"recordContinuations":[link],"logicalRecords":[logical]}}
        case={"records":[{"kind":"INVOICE_LINE","values":{k:{"page":x["page"],"text":x["observedText"],"box":x["sourceBox"],"type":"text"} for k,x in {**b["values"],**a["values"]}.items()}}]}
        with patch("evaluate_semantic.supported",return_value=True):
            self.assertEqual({"business_record_pred":1,"business_record_match":1},business_record_scores(case,doc))
            doc["semantic"]["logicalRecords"]=[logical,logical]
            self.assertEqual({"business_record_pred":2,"business_record_match":1},business_record_scores(case,doc))
            doc["semantic"]["logicalRecords"]=[{**logical,"observedRoleClaimIds":{**roles,"amount":["a/value/amount"]}}]
            self.assertEqual(0,business_record_scores(case,doc)["business_record_match"])
            self.assertEqual(1,logical_record_scores(case,doc)["logical_record_invalid"])
    def test_calibration_strata_do_not_fill_missing_labels(self):
        from calibrate_semantic import fit,evaluate,holdout
        x={"dimension":"OCR_RECOGNITION","support":"SUPPORTED","raw":95,"correct":True}
        self.assertEqual({},fit([("only",x)]*20))
        model=fit([("a",x)]*10+[("b",x)]*10)
        self.assertEqual(1,evaluate([("c",x)],model)["coverage"])
        self.assertEqual(0,evaluate([("c",{**x,"raw":25})],model)["coverage"])
        self.assertTrue(holdout("phase4-calibration-family-0"))
    def test_invalid_annotation_refuses(self):
        with self.assertRaises(ValueError):
            validate({"reconciliation_truth":[{"page":1,"operation":"UNKNOWN","status":"MISMATCH","target_role":"a","target_text":"12","target_box":[0,0,1,1]}]})

if __name__=="__main__":unittest.main()
