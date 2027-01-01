import json
import unittest
from load_profile import correct_fields,workload
from probe import loopback

class LoadProfileTest(unittest.TestCase):
    def test_extended_cases_have_distinct_page_truth(self):
        cases=workload(extended=True)
        self.assertEqual(10,len(cases));self.assertEqual(8,len(workload()))
        self.assertEqual([3,2],[len(c[3]) for c in cases[-2:]])
        self.assertEqual(3,len({p['invoice_number'] for p in cases[-2][3]}))
    def test_page_order_missing_and_duplicate_values_fail(self):
        truth=[{"total":"$10.50"},{"total":"$23.75"}]
        pages=[{"fields":[{"key":"total","value":v["total"]}]} for v in truth]
        score=lambda p:correct_fields(json.dumps({"pages":p}).encode(),truth)
        self.assertTrue(score(pages));self.assertFalse(score(list(reversed(pages))));self.assertFalse(score(pages[:1]))
        pages[0]['fields'].append({"key":"total","value":"$10.50"});self.assertFalse(score(pages))
    def test_only_loopback_allowed(self):
        self.assertEqual('http://127.0.0.1:8080',loopback('http://127.0.0.1:8080/'))
        for url in ['https://127.0.0.1:8080','http://example.com','http://127.0.0.1@example.com','http://user@localhost']:
            with self.assertRaises(ValueError):loopback(url)
if __name__=='__main__':unittest.main()
