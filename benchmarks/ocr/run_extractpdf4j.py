#!/usr/bin/env python3
"""Run the local Java CLI on frozen image-only PDFs and retain layout in source-image pixels."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile
import time
from benchmark import load_manifest

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('manifest',type=Path);p.add_argument('--jar',type=Path,required=True)
p.add_argument('--java',default='java');p.add_argument('--python',required=True)
p.add_argument('--adapter',type=Path,default=Path(__file__).resolve().parents[2]/'tools/ocr_adapters/paddleocr_tsv.py')
p.add_argument('--version',required=True,help='Actual build/commit identifier');p.add_argument('--output',type=Path,required=True)
p.add_argument('--allow-unverified',action='store_true');a=p.parse_args()
m=load_manifest(a.manifest,a.allow_unverified)
r={'engine':'extractpdf4j','version':a.version,'settings':{'mode':'OCRSTREAM','quality':True,'java_heap':'192m'},'documents':{}}
for case in m['cases']:
    dpi=case.get('dpi',150)
    with tempfile.TemporaryDirectory() as directory:
        out=Path(directory);evidence=out/'evidence.json'
        pdf=a.manifest.parent/case['pdf']
        command=[a.java,'-Xmx192m','-Dextractpdf4j.paddle.adapter='+str(a.adapter.resolve()),
                 '-Dextractpdf4j.paddle.python='+a.python,'-jar',str(a.jar.resolve()),str(pdf),
                 '--mode','OCRSTREAM','--ocr-engine','paddleocr','--ocr-quality','--dpi',str(dpi),
                 '--ocr-evidence',str(evidence),'--out',str(out/'tables.csv')]
        if case.get('document_corners'):
            command += ['--document-corners',','.join(str(v) for point in case['document_corners'] for v in point),'--normalize-illumination']
        start=time.monotonic();subprocess.run(command,check=True,capture_output=True,text=True,timeout=240)
        doc=json.loads(evidence.read_text())['pages'][0];layout=doc['layout'];scale=dpi/72
        for block in layout.get('blocks',[]):block['box']=[v*scale for v in block['box']]
        for table in layout.get('tables',[]):
            table['box']=[v*scale for v in table['box']]
            for cell in table['cells']:cell['box']=[v*scale for v in cell['box']]
        layout['coordinateSystem']='source-image pixels'
        r['documents'][case['id']]={'input_sha256':case['sha256'],'input_kind':case.get('input_kind','image-pdf'),'pdf_sha256':case['pdf_sha256'],'mode':case.get('mode','full-page'),
            'text':'\n'.join(b['text'] for b in sorted(layout.get('blocks',[]),key=lambda b:b['order'])),
            'runtime_seconds':time.monotonic()-start,'layout':layout,
            'review_required':doc['requiresReview'],'confidence_scopes':sorted({f['confidenceScope'] for f in doc['fields']})}
a.output.write_text(json.dumps(r,indent=2)+'\n')
