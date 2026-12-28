import hashlib,json,tempfile,unittest
from pathlib import Path
from prepare_review_training import prepare
class ReviewTrainingTest(unittest.TestCase):
    def fixture(self,p,split,name,corrected=False):
        field={'key':'total','value':'$34','tokenIndices':[0],'minimumOcrConfidence':88}
        doc={'mode':'OCR','pages':[{'page':1,'fields':[field]}],'evidence':{'pages':[{'page':1,'engine':'tesseract','fields':[{'rawText':'$34','confidenceScope':'WORD'}]}]}}
        # distinct evidence hashes (document provenance)
        doc['fixture']=name
        f=p/(name+'.json');f.write_text(json.dumps(doc))
        rv={'reviewSchemaVersion':2,'sourceMode':'OCR','sourceSha256':hashlib.sha256(f.read_bytes()).hexdigest(),'decisions':[{'page':1,'fieldIndex':0,'key':'total','observedValue':'$34','tokenIndices':[0],'status':'corrected' if corrected else 'accepted',**({'correctedValue':'$84'} if corrected else {})}]}
        r=p/(name+'-review.json');r.write_text(json.dumps(rv))
        return {'document_id':name,'source_family':name,'split':split,'reviewer':'test','rights_basis':'fictional','review_verified':True,'engine':'tesseract','engine_version':'5','domain':'test','ocr':f.name,'review':r.name}
    def test_corrected_text_never_becomes_observed_semantic_label(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d);a=self.fixture(p,'fit','a');b=self.fixture(p,'holdout','b',True)
            cal,tags,corr,_=prepare({'documents':[a,b]},p)
            self.assertEqual([r['correct'] for r in cal],[1,0]);self.assertEqual(len(tags),1);self.assertEqual(corr[0]['correctedValue'],'$84')
    def test_hash_mismatch_and_leakage_rejected(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d);a=self.fixture(p,'fit','a');b=self.fixture(p,'holdout','b')
            b['source_family']=a['source_family']
            with self.assertRaises(ValueError):prepare({'documents':[a,b]},p)
            b['source_family']='b';(p/b['ocr']).write_text('{}')
            with self.assertRaises(ValueError):prepare({'documents':[a,b]},p)
    def test_aligned_training_export_requires_matching_raster_hash(self):
        from PIL import Image
        from prepare_review_training import emit_training_inputs
        with tempfile.TemporaryDirectory() as d:
            p=Path(d);a=self.fixture(p,'fit','a');b=self.fixture(p,'holdout','b');m={'documents':[a,b]}
            for entry in (a,b):
                src=p/entry['ocr'];doc=json.loads(src.read_text());ev=doc['evidence']['pages'][0]
                ev.update({'dpi':72,'layout':{'blocks':[{'order':0,'tokens':[0]}]}})
                ev['fields'][0]['sourceBox']=[1,1,10,10];src.write_text(json.dumps(doc))
                review=p/entry['review'];rv=json.loads(review.read_text());rv['sourceSha256']=hashlib.sha256(src.read_bytes()).hexdigest();review.write_text(json.dumps(rv))
                img=p/(entry['document_id']+'.png');Image.new('RGB',(100,100), 'white' if entry is a else 'gray').save(img)
                entry['rasters']={'1':{'image':img.name,'aligned':True,'sha256':hashlib.sha256(img.read_bytes()).hexdigest()}}
            _,tags,_,_=prepare(m,p);out=p/'out';out.mkdir()
            emit_training_inputs(m,p,out,tags)
            rows=(out/'semantic-training.tsv').read_text().splitlines();self.assertEqual(len(rows),2)
            self.assertEqual(len(rows[0].split('\t')),10);self.assertIn('0\t10\t10\t110\t110\t',(out/'tokens-0.tsv').read_text())
            b['rasters']['1']['sha256']='0'*64
            with self.assertRaises(ValueError):emit_training_inputs(m,p,out,tags)
