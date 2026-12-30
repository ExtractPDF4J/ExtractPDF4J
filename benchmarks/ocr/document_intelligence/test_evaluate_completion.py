import unittest
from pathlib import Path
import tempfile
import json
from evaluate_completion import strict_cells,topology,failure,validate_extras,run

BOX=[0,0,100,30]
CID="obs/page/1/table/0/cell/0/0"
TID="obs/page/1/table/0"
def cell(text):
    return {"row":0,"column":0,"rowSpan":1,"columnSpan":1,"box":BOX,"text":text}
def document(assertion,text="value",evidence=None):
    c={"id":CID,"page":1,"tableIndex":0,**{k:v for k,v in cell(text).items() if k not in ("box","text")},"assertion":assertion}
    graph={"nodes":[{"id":TID,"kind":"TABLE","page":1,"sourceBox":BOX,"evidenceRefs":[],"attributes":{}},
            {"id":CID,"kind":"CELL","page":1,"sourceBox":BOX,"evidenceRefs":evidence or [],
             "attributes":{"row":"0","column":"0","rowSpan":"1","columnSpan":"1"}}],"edges":[]}
    return {"cells":[c],"graph":graph}
def case(text="value"):
    return {"tables":[{"page":1,"box":BOX,"cells":[cell(text)]}],"records":[],"fields":[],"observations":[]}

class CompletionEvaluationTest(unittest.TestCase):
    def test_unresolved_content_never_matches_empty_cell(self):
        v={"state":"UNRESOLVED","reason":"AMBIGUOUS_ASSOCIATION","candidateNotAsserted":"value","evidenceRefs":["ref"]}
        result=strict_cells(case(""),document(v,evidence=["ref"]))
        self.assertEqual(result,{"strict_cell_pred":0,"strict_cell_truth":1,"strict_cell_exact":0})
    def test_explicit_structural_blank_matches_blank_only(self):
        v={"state":"UNRESOLVED","reason":"ABSENT_VALUE","candidateNotAsserted":None,"evidenceRefs":[]}
        self.assertEqual(strict_cells(case(""),document(v))["strict_cell_exact"],1)
        self.assertEqual(strict_cells(case("value"),document(v))["strict_cell_exact"],0)
        self.assertEqual(strict_cells(case(""),document(v,evidence=["x"]))["strict_cell_pred"],0)
    def test_wrong_span_or_duplicate_rejected(self):
        d=document({"state":"OBSERVED","observedText":"value"})
        d["cells"][0]["columnSpan"]=2
        with self.assertRaises(ValueError):strict_cells(case(),d)
        d=document({"state":"OBSERVED","observedText":"value"})
        d["cells"].append(d["cells"][0])
        with self.assertRaises(ValueError):strict_cells(case(),d)
    def test_unverified_continuation_not_counted_as_verified(self):
        a={"id":"a","page":1,"sourceBox":BOX,"kind":"TABLE"}
        b={"id":"b","page":2,"sourceBox":BOX,"kind":"TABLE"}
        strict={"graph":{"nodes":[a,b],"edges":[{"from":"a","to":"b","relation":"POSSIBLE_CONTINUATION"}]}}
        c={"continuations":[{"from_page":1,"to_page":2,"from_box":BOX,"to_box":BOX}]}
        s=topology(c,{},strict)
        self.assertEqual(s["continuation_possible"],1);self.assertEqual(s["continuation_matched"],0);self.assertEqual(s["continuation_truth"],1)
        strict["graph"]["edges"][0]["relation"]="CONTINUES_TABLE"
        self.assertEqual(topology(c,{},strict)["continuation_matched"],1)
    def test_nested_parent_match_required(self):
        t={"page":1,"box":BOX,"parentTable":[0,0,200,100],"parentCell":[0,0,120,50],"cells":[cell("value")]}
        legacy={"evidence":{"pages":[{"page":1,"layout":{"nestedTables":[{**t,"parentCell":[300,300,120,50]}]}}]}}
        self.assertEqual(topology({"nested_tables":[t]},legacy,{"graph":{"nodes":[],"edges":[]}})["nested_matched"],0)
    def test_failure_counts_missing_and_frozen_rejected(self):
        c=case();c.update(regions=[{"page":1,"role":"SPATIAL_COLUMN","box":BOX}])
        a,b,extra=failure(c);self.assertEqual(a["failed"],1);self.assertEqual(b["failed"],1);self.assertEqual(extra["strict_cell_truth"],1)
        self.assertEqual(extra["strict_cell_exact"],0);self.assertEqual(extra["region_truth"],1)
        # Rejected before even touching the supplied path.
        with self.assertRaises(ValueError):run(Path("nonexistent-frozen"),"0"*64,"frozen",None,{}, {},1)
    def test_invalid_nested_truth_rejected(self):
        t={"page":1,"box":BOX,"parentTable":BOX,"parentCell":BOX,"cells":[cell("a"),cell("b")]}
        with self.assertRaises(ValueError):validate_extras({"nested_tables":[t]})
