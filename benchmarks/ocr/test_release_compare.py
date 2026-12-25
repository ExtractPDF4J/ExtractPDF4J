import unittest
from release_compare import corpus_gaps,paired_delta,compare
from import_abbyy_verified import import_results
from tempfile import TemporaryDirectory
from pathlib import Path
from benchmark import sha256

class ReleaseComparisonTest(unittest.TestCase):
    def test_missing_competitor_never_ready(self):
        case={"id":"f1","image":"f.png","sha256":"a","text":"observed", "verification":{}}
        report=compare({"cases":[case]}, {"extractpdf4j":None,"abbyy":None})
        self.assertEqual("blocked",report["release_acceptance"]["status"])
        self.assertEqual("not-run",report["engines"]["abbyy"]["status"])
        self.assertTrue(corpus_gaps({"cases":[case]}))
    def test_paired_document_delta(self):
        cases=[{"id":"a","text":"ABCD"},{"id":"b","text":"EFGH"}]
        left={"a":{"text":"ABCD"},"b":{"text":"EFGH"}}
        right={"a":{"text":"ABXD"},"b":{"text":"EFXH"}}
        self.assertEqual(-.25,paired_delta(cases,left,right,samples=100)["cer_delta_extractpdf4j_minus_abbyy"])
    def test_verified_import_refuses_mismatch(self):
        with TemporaryDirectory() as tmp:
            folder=Path(tmp);f=folder/"a.txt";f.write_text("ABCD")
            manifest={"cases":[{"id":"a","sha256":"sourcehash","text":"ABCD"}]}
            run={"product":"ABBYY","version":"fixture-only","operator":"test","settings":{"mode":"whole page"},"hardware":{"test":True},"license_basis":"unit fixture","exports":[{"id":"a","actual_input_sha256":"wrong","text_file":"a.txt","export_sha256":sha256(f)}]}
            with self.assertRaisesRegex(ValueError,"Actual input hash"):
                import_results(manifest,run,folder)
            run["exports"][0]["actual_input_sha256"]="sourcehash"
            result=import_results(manifest,run,folder)
            self.assertEqual("ABCD",result["documents"]["a"]["text"])
            self.assertTrue(result["provenance"]["input_hash_attested"])
            f.write_text("changed")
            with self.assertRaisesRegex(ValueError,"Export hash differs"):import_results(manifest,run,folder)
if __name__=="__main__":unittest.main()
