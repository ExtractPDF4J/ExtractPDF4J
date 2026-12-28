import unittest
from prepare_omnidocbench import TableHTML,convert,select
class OmniTest(unittest.TestCase):
    def test_spans(self):
        h=TableHTML();h.feed("<table><tr><td rowspan='2'>A</td><td>B</td></tr><tr><td>C</td></tr></table>")
        rows,cols,cells=h.result();self.assertEqual((rows,cols),(2,2));self.assertEqual((cells[0]['rowSpan'],cells[2]['column']),(2,1))
    def test_reject_gap(self):
        h=TableHTML();h.feed("<table><tr><td colspan='2'>A</td></tr><tr><td>B</td></tr></table>")
        with self.assertRaises(ValueError):h.result()
    def test_preserve_publisher_order(self):
        def block(order,text):
            return {'category_type':'text_block','order':order,'poly':[0,0,10,0,10,10,0,10],'text':text}
        page={'page_info':{'image_path':'a.png','page_attribute':{'language':'english','data_source':'report'}},'layout_dets':[block(2,'second'),block(1,'first')]}
        self.assertEqual(convert(page)['text'],'first\nsecond')
        self.assertEqual(len(select([page],1)),1)
        page['layout_dets'].append({'category_type':'equation_isolated'})
        self.assertIsNone(convert(page))
if __name__=='__main__':unittest.main()
