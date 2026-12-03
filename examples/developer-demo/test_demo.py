"""End-to-end checks against the real Java CLI; install engine before running."""
import csv,io,json,pathlib,sys,threading,unittest,urllib.error,urllib.request
ROOT=pathlib.Path(__file__).resolve().parent
sys.path.insert(0,str(ROOT/'app'))
import server
class DemoTests(unittest.TestCase):
 @classmethod
 def setUpClass(cls):
  cls.http=server.ThreadingHTTPServer(('127.0.0.1',0),server.Handler)
  cls.url='http://127.0.0.1:'+str(cls.http.server_port)
  threading.Thread(target=cls.http.serve_forever,daemon=True).start()
 @classmethod
 def tearDownClass(cls):cls.http.shutdown();cls.http.server_close()
 def post(self,body,kind='application/json',suffix='',origin=None):
  headers={'Content-Type':kind}
  if origin:headers['Origin']=origin
  return urllib.request.urlopen(urllib.request.Request(self.url+'/api/extract'+suffix,data=body,headers=headers))
 def test_real_extraction_matches_expected_csv(self):
  for key in ['statement','invoice','scanned']:
   with self.subTest(sample=key):
    r=json.load(self.post(json.dumps({'sample':key}).encode()))
    info=json.loads((ROOT/'expected'/f'{key}.json').read_text())
    self.assertEqual(len(r['tables']),len(info['tables']))
    for i,t in enumerate(r['tables']):
     actual=list(csv.reader(io.StringIO(t['csv'])))
     expected=list(csv.reader(io.StringIO((ROOT/'expected'/f'{key}-{i+1}.csv').read_text())))
     self.assertEqual(actual,expected)
 def test_ocr_cells_match_generation_source(self):
  r=json.load(self.post(b'{"sample":"scanned"}'))
  gt=json.loads((ROOT/'app/samples/ground-truth.json').read_text())
  self.assertEqual(r['tables'][0]['rows'],gt['scanned'])
 def test_uploaded_file_preserves_first_row(self):
  r=json.load(self.post((ROOT/'app/samples/invoice.pdf').read_bytes(),'application/pdf','?mode=LATTICE'))
  self.assertEqual(r['tables'][0]['rows'][0],['Line','Description','Qty','Unit price','Total'])
 def test_invalid_pdf_is_rejected(self):
  with self.assertRaises(urllib.error.HTTPError) as e:self.post(b'not a pdf','application/pdf','?mode=STREAM')
  self.assertEqual(e.exception.code,400)
 def test_cross_origin_upload_is_rejected(self):
  with self.assertRaises(urllib.error.HTTPError) as e:self.post(b'{"sample":"invoice"}',origin='https://example.com')
  self.assertEqual(e.exception.code,403)
 def test_private_server_source_is_not_served(self):
  with self.assertRaises(urllib.error.HTTPError) as e:urllib.request.urlopen(self.url+'/server.py')
  self.assertEqual(e.exception.code,404)
if __name__=='__main__':unittest.main()
