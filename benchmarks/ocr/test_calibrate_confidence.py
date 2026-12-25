import unittest
from calibrate_confidence import fit

class CalibrationTest(unittest.TestCase):
    def test_fit_is_disjoint_and_reports_holdout(self):
        rows=[dict(document_id=f"fit-{i}",split="fit",score="85",correct=str(i%2),verification="human-verified") for i in range(40)]
        rows += [dict(document_id="hold",split="holdout",score="85",correct="1",verification="human-verified")]
        bins,metrics=fit(rows)
        self.assertEqual(bins,{8:(40,20)})
        self.assertEqual(metrics["holdout_brier"],.25)
        self.assertEqual(metrics["holdout_estimates"],1)
    def test_reject_leakage_and_unverified(self):
        a=dict(document_id="same",split="fit",score="90",correct="1",verification="human-verified")
        with self.assertRaises(ValueError):fit([a,{**a,"split":"holdout"}])
        with self.assertRaises(ValueError):fit([{**a,"verification":"synthetic"}])
if __name__=="__main__":unittest.main()
