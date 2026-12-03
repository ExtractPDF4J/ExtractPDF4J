#!/usr/bin/env python3
"""Local-only ExtractPDF4J demo. Python standard library + Java CLI."""
import csv, io, json, os, pathlib, subprocess, tempfile, time, threading, urllib.parse
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
ROOT = pathlib.Path(__file__).resolve().parent
SAMPLES = {
 'scanned': {'name':'Scanned statement','file':'scanned.pdf','mode':'OCRSTREAM','description':'An image-only table. Read eighteen transactions with OCR.','columns':['Date','Description','Debit','Credit','Balance'],'headers':False},
 'invoice': {'name':'Ruled invoice','file':'invoice.pdf','mode':'LATTICE','description':'A visible grid separates the invoice cells.','headers':True},
 'statement': {'name':'Two-page statement','file':'statement.pdf','mode':'STREAM','description':'Selectable text, seven columns and two pages.','headers':True},
}
LOCK=threading.BoundedSemaphore(1)
MODES={'STREAM','LATTICE','OCRSTREAM','HYBRID'}
def extract(data,mode,sample=None):
 if mode not in MODES: raise ValueError('Unknown extraction mode.')
 if not data.startswith(b'%PDF-'): raise ValueError('Choose a PDF file.')
 jar=pathlib.Path(os.environ.get('EXTRACTPDF4J_JAR',str(ROOT/'engine'/'extractpdf4j-cli.jar')))
 if not jar.is_file(): raise ValueError('Engine is not installed. Run python setup_engine.py first (see README).')
 if not LOCK.acquire(blocking=False): raise ValueError('Another extraction is running. Please wait.')
 try:
  with tempfile.TemporaryDirectory(prefix='extractpdf4j-') as tmp:
   p=pathlib.Path(tmp); (p/'input.pdf').write_bytes(data)
   cmd=['java','-Xmx768m','-jar',str(jar.resolve()),str(p/'input.pdf'),'--mode',mode,'--pages','all','--out',str(p/'result.csv')]
   if mode in {'OCRSTREAM','HYBRID'}: cmd += ['--ocr','cli']
   start=time.monotonic()
   try: result=subprocess.run(cmd,capture_output=True,text=True,timeout=180,cwd=tmp)
   except subprocess.TimeoutExpired: raise ValueError('Extraction exceeded the 180 second limit. Try a smaller PDF.')
   except FileNotFoundError: raise ValueError('Java is missing. Install Java 17 or newer.')
   elapsed=round(time.monotonic()-start,2)
   files=sorted(p.glob('result*.csv'))
   if result.returncode or not files: raise ValueError('No tables were exported. Try another mode. Engine details: '+(result.stderr or result.stdout)[-1800:])
   tables=[]
   for f in files:
    content=f.read_text(encoding='utf-8-sig'); rows=list(csv.reader(io.StringIO(content)))
    if not rows: continue
    header=bool(sample and SAMPLES[sample].get('headers'))
    cols=rows[0] if header else (SAMPLES[sample]['columns'] if sample and 'columns' in SAMPLES[sample] else ['Column '+str(i+1) for i in range(max(map(len,rows)))])
    tables.append({'filename':f.name,'csv':content,'columns':cols,'rows':rows[1:] if header else rows,'headerSource':'CSV first row' if header else 'Display labels; original CSV is unchanged'})
   if not tables: raise ValueError('The engine exported empty tables.')
   return {'tables':tables,'seconds':elapsed,'mode':mode,'source':'Fresh ExtractPDF4J execution','log':(result.stdout+'\n'+result.stderr)[-6000:]}
 finally: LOCK.release()
class Handler(BaseHTTPRequestHandler):
 def send(self,status,body,kind='application/json'):
  if isinstance(body,(dict,list)): body=json.dumps(body).encode()
  elif isinstance(body,str): body=body.encode()
  self.send_response(status); self.send_header('Content-Type',kind); self.send_header('Content-Length',str(len(body))); self.send_header('X-Content-Type-Options','nosniff'); self.end_headers(); self.wfile.write(body)
 def do_GET(self):
  path=urllib.parse.urlparse(self.path).path
  if path=='/api/samples': return self.send(200,SAMPLES)
  if path=='/api/health': return self.send(200,{'status':'ok','engine':pathlib.Path(os.environ.get('EXTRACTPDF4J_JAR',str(ROOT/'engine'/'extractpdf4j-cli.jar'))).is_file()})
  allowed={'/':'web/index.html','/app.js':'web/app.js','/style.css':'web/style.css','/recorder.js':'web/recorder.js'}
  allowed.update({'/samples/'+s['file']:'samples/'+s['file'] for s in SAMPLES.values()})
  if path not in allowed: return self.send(404,{'error':'Not found'})
  f=ROOT/allowed[path]; types={'.html':'text/html; charset=utf-8','.js':'application/javascript','.css':'text/css','.pdf':'application/pdf'}
  self.send(200,f.read_bytes(),types[f.suffix])
 def do_POST(self):
  if urllib.parse.urlparse(self.path).path!='/api/extract': return self.send(404,{'error':'Not found'})
  # A local app: reject cross-origin browser requests and cap incoming files.
  origin=self.headers.get('Origin')
  if origin and origin!='http://'+self.headers.get('Host',''): return self.send(403,{'error':'Cross-origin requests are disabled.'})
  try:
   size=int(self.headers.get('Content-Length','0'))
   if not 0<size<=20*1024*1024: raise ValueError('PDF/request must be between 1 byte and 20 MB.')
   raw=self.rfile.read(size); sample=None
   if self.headers.get('Content-Type','').startswith('application/json'):
    req=json.loads(raw); sample=req.get('sample')
    if sample not in SAMPLES: raise ValueError('Unknown sample.')
    data=(ROOT/'samples'/SAMPLES[sample]['file']).read_bytes(); mode=req.get('mode',SAMPLES[sample]['mode'])
   else: data=raw; mode=urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query).get('mode',['STREAM'])[0]
   self.send(200,extract(data,mode,sample))
  except (ValueError,TypeError) as e: self.send(400,{'error':str(e)})
  except Exception as e: self.send(500,{'error':'Extraction failed: '+str(e)})
if __name__=='__main__':
 import argparse
 parser=argparse.ArgumentParser();parser.add_argument('--host',default=os.environ.get('BIND_HOST','127.0.0.1'));parser.add_argument('--port',type=int,default=int(os.environ.get('PORT','8765')));parser.add_argument('--strictPort',action='store_true');args=parser.parse_args()
 port=args.port
 print(f'ExtractPDF4J demo: http://127.0.0.1:{port}',flush=True)
 ThreadingHTTPServer((args.host,port),Handler).serve_forever()
