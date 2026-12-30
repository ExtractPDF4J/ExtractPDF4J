import unittest
from evaluate import COUNT_KEYS
from evaluate_spatial import summarize

class SpatialBenchmarkTest(unittest.TestCase):
    def row(self,seconds,grounded,truth,pred,observed,unsupported):
        legacy=dict.fromkeys(COUNT_KEYS,0)
        legacy.update(record_grounded=grounded,record_content=grounded,record_truth=truth,record_pred=pred)
        return {"legacy":legacy,"strict":{"observed_values":observed,"unsupported_values":unsupported,
            "complete_records":pred,"grounded_complete_records":grounded,"record_truth":truth},
            "resource":{"seconds":seconds,"cpu_seconds":seconds*2,"child_peak_rss_kib":1024}}
    def test_missed_records_remain_recall_denominator_and_resource_nearest_rank(self):
        result=summarize([self.row(1.0,1,2,1,3,0),self.row(3.0,0,2,0,0,0)])
        self.assertEqual(1,result["strict"]["record_grounded_precision"]["estimate"])
        self.assertEqual(.25,result["strict"]["record_grounded_recall"]["estimate"])
        self.assertEqual(.25,result["legacy"]["records_grounded"]["recall"]["estimate"])
        self.assertEqual(3.0,result["resource"]["p95_seconds"])
    def test_empty_assertions_have_no_precision_or_source_support_claim(self):
        result=summarize([self.row(1.0,0,2,0,0,0)])
        self.assertIsNone(result["strict"]["source_support"]["estimate"])
        self.assertIsNone(result["strict"]["record_grounded_precision"]["estimate"])
        self.assertEqual(0,result["strict"]["record_grounded_recall"]["estimate"])
    def test_unsupported_assertions_are_counted(self):
        result=summarize([self.row(1.0,1,2,1,3,1)])
        self.assertAlmostEqual(2/3,result["strict"]["source_support"]["estimate"])

if __name__=="__main__":unittest.main()
