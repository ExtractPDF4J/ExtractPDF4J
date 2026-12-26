import unittest
from prepare_gnhk_lines import select_line,OFFSETS,SOURCE_CCW_TURNS
from prepare_gnhk_test import IDS

def word(text,x,y,kind='H',line=1):
    return {'text':text,'type':kind,'line_idx':line,'polygon':{'x0':x,'y0':y,'x1':x+20,'y1':y,'x2':x+20,'y2':y+10,'x3':x,'y3':y+10}}

class TestLineSubset(unittest.TestCase):
    def test_selection_uses_geometry_order_not_annotation_list_order(self):
        out=select_line([word('three',65,10),word('one',5,10),word('two',35,10)])
        self.assertEqual('one two three',out[1])

    def test_rejects_printed_mixed_and_illegible_lines(self):
        self.assertIsNone(select_line([word('one',5,10),word('two',35,10,'P'),word('three',65,10)]))
        self.assertIsNone(select_line([word('one',5,10),word('%illegible',35,10),word('three',65,10)]))

    def test_windows_disjoint_from_prior_full_page_ids(self):
        self.assertFalse(set(IDS).intersection(i for offset in OFFSETS for i in range(offset,offset+8)))
        self.assertEqual({8:3,9:1,37:1},SOURCE_CCW_TURNS)
