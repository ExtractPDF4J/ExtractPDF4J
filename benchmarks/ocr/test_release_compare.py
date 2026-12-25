import unittest
from release_compare import corpus_gaps,paired_delta,compare,distinguish_measured_structures
from import_abbyy_verified import import_results
from tempfile import TemporaryDirectory
from pathlib import Path
from benchmark import sha256

from run_unified import extract_layout

class LayoutProjectionTest(unittest.TestCase):
    def test_project_layout_into_image_pixels_without_mutating_evidence(self):
        doc={"evidence":{"pages":[{"page":1,"dpi":144,"layout":{"blocks":[{"box":[1,2,3,4]}],
                "tables":[{"box":[2,3,4,5],"cells":[{"box":[2,3,4,5]}]}]}}]}}
        result=extract_layout(doc,{"layout":{"coordinateSystem":"source-image pixels"}})
        self.assertEqual([2,4,6,8],result["blocks"][0]["box"])
        self.assertEqual([4,6,8,10],result["tables"][0]["cells"][0]["box"])
        self.assertEqual([1,2,3,4],doc["evidence"]["pages"][0]["layout"]["blocks"][0]["box"])
        with self.assertRaises(ValueError):
            extract_layout(doc,{"layout":{"coordinateSystem":"unknown"}})

class ReleaseComparisonTest(unittest.TestCase):
    def test_missing_competitor_never_ready(self):
        case={"id":"f1","image":"f.png","sha256":"a","text":"observed", "verification":{}}
        report=compare({"cases":[case]}, {"extractpdf4j":None,"abbyy":None})
        self.assertEqual("blocked",report["release_acceptance"]["status"])
        self.assertEqual("not-run",report["engines"]["abbyy"]["status"])
        self.assertTrue(corpus_gaps({"cases":[case]}))
    def test_missing_structured_output_is_not_a_failed_ocr_detection(self):
        cases=[{"id":"a","layout":{},"rows":[{"total":"1"}]}]
        engines={"abbyy":{"documents":{"a":{"text":"1"}}}}
        metrics={"abbyy":{"status":"measured","layout":{"table_recall":0},"field_exact_accuracy":0}}
        distinguish_measured_structures(cases,engines,metrics)
        self.assertIsNone(metrics["abbyy"]["layout"])
        self.assertIsNone(metrics["abbyy"]["field_exact_accuracy"])
        self.assertIn("not-measured",metrics["abbyy"]["layout_status"])
        engines["abbyy"]["documents"]["a"].update({"layout":{},"fields":{}})
        metrics={"abbyy":{"status":"measured","layout":{"table_recall":0},"field_exact_accuracy":0}}
        distinguish_measured_structures(cases,engines,metrics)
        self.assertEqual(0,metrics["abbyy"]["layout"]["table_recall"])
        self.assertEqual(0,metrics["abbyy"]["field_exact_accuracy"])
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
