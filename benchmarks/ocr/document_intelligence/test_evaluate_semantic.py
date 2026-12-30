import unittest
import json
from pathlib import Path
from api_contract import inventory, diff
from unittest.mock import patch
from evaluate_semantic import valid_derived, failure, score, validate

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
    def test_invalid_annotation_refuses(self):
        with self.assertRaises(ValueError):
            validate({"reconciliation_truth":[{"page":1,"operation":"UNKNOWN","status":"MISMATCH","target_role":"a","target_text":"12","target_box":[0,0,1,1]}]})

if __name__=="__main__":unittest.main()
