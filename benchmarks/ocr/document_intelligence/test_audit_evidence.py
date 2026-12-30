import unittest
from audit_evidence import audit, utf16_slice, normalized_supported

class EvidenceAuditTest(unittest.TestCase):
    def setUp(self):
        self.id="a"*64
        self.ref=self.id+":1:0"
        self.box=[20,20,50,10]
        self.case={"observations":[{"page":1,"text":"Total 19.50","box":self.box}],"records":[]}
        self.v={"state":"OBSERVED","page":1,"method":"test","evidenceRefs":[self.ref],"sourcePieces":[
            {"ref":self.ref,"startInclusive":6,"endExclusive":11}
        ],"observedText":"19.50","sourceBox":self.box,"minimumRawConfidence":90,
        "normalized":{"type":"MONEY","value":"19.50","currency":None}}
        self.doc={"schema":"extractpdf4j.document-intelligence","schemaVersion":1,
                  "observationSetId":self.id,"evidence":[{"id":self.ref,"page":1,"tokenIndex":0,
                    "rawText":"Total 19.50","rawConfidence":90,"sourceBox":self.box}],
                  "fields":[{"page":1,"assertion":self.v}],"cells":[],"records":[]}
    def test_exact_source_and_wrong_source(self):
        self.assertEqual(0,audit(self.case,self.doc)["unsupported_values"])
        self.case["observations"][0]["text"]="Total 19.51"
        self.assertEqual(1,audit(self.case,self.doc)["source_mismatch"])
    def test_bad_span_and_unresolved_assertion(self):
        self.v["sourcePieces"][0]["startInclusive"]=5
        self.assertEqual(1,audit(self.case,self.doc)["bad_evidence"])
        self.v.update(state="UNRESOLVED",reason="AMBIGUOUS_ASSOCIATION",normalized=None)
        self.assertEqual(1,audit(self.case,self.doc)["abstention"])
        self.v["normalized"]={"value":"19.50"}
        with self.assertRaises(ValueError):audit(self.case,self.doc)
    def test_normalization_cannot_manufacture_values(self):
        self.assertTrue(normalized_supported("CAD 1,250.00",{"type":"MONEY","value":"1250.00","currency":"CAD"}))
        self.assertFalse(normalized_supported("CAD 1,250.00",{"type":"MONEY","value":"1250.01","currency":"CAD"}))
        self.assertFalse(normalized_supported("1250.00",{"type":"MONEY","value":"1250.00","currency":"CAD"}))
        self.v["normalized"]["value"]="19.51"
        self.assertEqual(1,audit(self.case,self.doc)["bad_evidence"])
    def test_utf16_offsets(self):
        self.assertEqual("😀",utf16_slice("A😀B",1,3))
        with self.assertRaises(UnicodeError):utf16_slice("A😀B",1,2)

if __name__=="__main__":unittest.main()
