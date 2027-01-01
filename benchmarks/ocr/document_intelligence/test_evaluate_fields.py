import unittest
from evaluate_fields import score, report, tags, visible

BOX=[10,20,40,10]
def value(text,role="amount",page=1,box=BOX):
    return {"state":"OBSERVED","surface":"field","role":role,"text":text,"page":page,"box":box}
CASE={"sha256":"x","document_type":"GP_RECEIPT","content":"handwritten","rotation":90,
      "fields":[{"key":"amount","text":"150.00","page":1,"box":BOX}],"records":[],
      "observations":[{"text":"150.00","page":1,"box":BOX}]}
def result(*values):return {"schemaVersion":1,"inputSha256":"x","values":list(values)}
class FieldEvaluationTest(unittest.TestCase):
    def test_grounded_match_and_exact_sign(self):
        self.assertEqual(1,score(CASE,result(value("150.00")),"common")["field_tp"])
        for bad in ("50.00","-150.00","+150.00","150"):
            r=score(CASE,result(value(bad)),"common")
            self.assertEqual((0,1,1,1),(r["field_tp"],r["field_fp"],r["field_fn"],r["hallucinated"]))
    def test_wrong_role_source_present_is_fp_not_hallucination(self):
        r=score(CASE,result(value("150.00","tax")),"common")
        self.assertEqual((1,1,0),(r["field_fp"],r["field_fn"],r["hallucinated"]))
    def test_duplicate_does_not_match_twice(self):
        r=score(CASE,result(value("150.00"),value("150.00")),"common")
        self.assertEqual((1,1,0),(r["field_tp"],r["field_fp"],r["hallucinated"]))
    def test_missing_or_wrong_location_unsupported(self):
        for x in (value("150.00",page=2),value("150.00",box=None),value("150.00",box=[0,0,1000,1000])):
            self.assertEqual(1,score(CASE,result(x),"common")["hallucinated"])
    def test_failure_and_abstention(self):
        r=score(CASE)
        self.assertEqual((1,1,0),(r["failed"],r["field_fn"],r["field_pred"]))
        r=score(CASE,result({"state":"UNRESOLVED","surface":"field","role":"amount"}),"common")
        self.assertEqual((1,1,0),(r["abstentions"],r["field_fn"],r["hallucinated"]))
        self.assertIsNone(report([])["recall"]["estimate"])
    def test_strata_overlap(self):
        self.assertEqual({"gp_receipts","handwriting","distorted_scans"},tags(CASE))
    def test_digest_and_unresolved_value_rejected(self):
        with self.assertRaises(ValueError):score(CASE,{"schemaVersion":1,"inputSha256":"wrong","values":[]},"common")
        with self.assertRaises(ValueError):score(CASE,result({**value("150.00"),"state":"UNRESOLVED"}),"common")
if __name__=="__main__":unittest.main()
