import unittest
from layout_metrics import evaluate_layout

class LayoutMetricsTest(unittest.TestCase):
    def setUp(self):
        self.cell={'row':0,'column':0,'rowSpan':1,'columnSpan':2,'text':'Value','box':[0,0,100,20]}
        self.layout={'coordinateSystem':'pixels','tables':[{'box':[0,0,100,20],'rows':1,'columns':2,'cells':[self.cell]}]}
        self.cases=[{'id':'one','layout':self.layout}]
    def test_missing_tables_are_not_removed_from_denominators(self):
        r=evaluate_layout(self.cases,{})
        self.assertEqual(r['table_recall'],0);self.assertEqual(r['cell_text_recall'],0)
    def test_merged_span_errors_fail_structure_even_if_text_matches(self):
        altered={**self.cell,'columnSpan':1}
        pred={**self.layout,'tables':[{**self.layout['tables'][0],'cells':[altered]}]}
        r=evaluate_layout(self.cases,{'one':{'layout':pred}})
        self.assertEqual(r['cell_span_recall'],0);self.assertEqual(r['table_exact_accuracy'],0)
    def test_extra_cells_reduce_precision(self):
        extra={**self.cell,'column':1,'text':'guessed'}
        pred={**self.layout,'tables':[{**self.layout['tables'][0],'cells':[self.cell,extra]}]}
        self.assertEqual(evaluate_layout(self.cases,{'one':{'layout':pred}})['cell_text_precision'],.5)
    def test_coordinate_mismatch_is_rejected(self):
        with self.assertRaises(ValueError):evaluate_layout(self.cases,{'one':{'layout':{**self.layout,'coordinateSystem':'points'}}})
