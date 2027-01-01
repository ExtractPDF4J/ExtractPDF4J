import unittest
from evaluate_business import check_normalization, scorer

class BusinessEvidenceTest(unittest.TestCase):
    def test_explicit_plus_preserved_and_not_invented(self):
        self.assertTrue(check_normalization("NZD +25.00",{"type":"MONEY","currency":"NZD","value":"25.00"}))
        self.assertFalse(check_normalization("NZD +25.00",{"type":"MONEY","currency":"NZD","value":"-25.00"}))
        self.assertFalse(check_normalization("NZD +25.00",{"type":"MONEY","currency":"AUD","value":"25.00"}))
        self.assertFalse(check_normalization("NZD +25.00",{"type":"MONEY","currency":"NZD","value":"250.00"}))
    def test_unresolved_cannot_contain_normalized_value(self):
        source={"observationSetId":"abc","evidence":[],"graph":{"nodes":[]},"cells":[]}
        case={"observations":[],"records":[],"fields":[],"tables":[],"scopes":[{"page":1,"kind":"CLAIM"}]}
        document={"source":source,"scopes":[{"page":1,"kind":"CLAIM","fields":[{"role":"claim_amount","labelEvidence":[],
                    "assertion":{"state":"UNRESOLVED","normalized":{"value":"100"}}}]}],"records":[],"links":[],"checks":[]}
        with self.assertRaises(ValueError):scorer(case,document,True)
if __name__=="__main__":unittest.main()
