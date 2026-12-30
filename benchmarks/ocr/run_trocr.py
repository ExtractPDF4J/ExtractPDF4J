#!/usr/bin/env python3
"""Measure the provisioned TrOCR handwriting provider on frozen image inputs.

Default: isolated adapter-process per page with a bounded timeout. Warm mode
loads the exact same local models once for development throughput experiments;
it does not measure the end-to-end JVM provider or enforce per-page timeouts.
"""
import argparse
import contextlib
import csv
import importlib.metadata as metadata
import io
import json
import os
from pathlib import Path
import platform
import subprocess
import sys
import time

from benchmark import load_manifest, sha256

ROOT=Path(__file__).resolve().parents[2]
ADAPTER=ROOT/'tools/ocr_adapters/trocr_tsv.py'


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('manifest',type=Path)
    p.add_argument('--output',type=Path,required=True)
    p.add_argument('--model-dir',type=Path,required=True)
    p.add_argument('--det-model-dir',type=Path)
    p.add_argument('--id',default='trocr')
    p.add_argument('--single-line',action='store_true',help='Only for separately labelled single-line crop manifests')
    p.add_argument('--allow-unverified',action='store_true')
    p.add_argument('--det-limit',type=int,default=1536)
    p.add_argument('--threads',type=int,default=2)
    p.add_argument('--batch-size',type=int,default=2)
    p.add_argument('--beams',type=int,choices=range(1,5),default=1)
    p.add_argument('--timeout',type=int,default=120)
    p.add_argument('--warm',action='store_true',help='Development session; no per-page timeout, report warm timings separately')
    a=p.parse_args()
    if not 960<=a.det_limit<=1920 or not 1<=a.threads<=4 or not 1<=a.batch_size<=4 or not 1<=a.timeout<=300:
        p.error('Invalid bounded inference parameters')
    if not a.single_line and a.det_model_dir is None:
        p.error('Full-page recognition requires a local detector')
    if not (a.model_dir/'model.safetensors').is_file():
        p.error('Local safetensors model required')
    manifest=load_manifest(a.manifest,a.allow_unverified)
    if any(c.get('input_kind','image')!='image' or c.get('content')!='handwritten' or
           c.get('mode','full-page')!=('single-line' if a.single_line else 'full-page') for c in manifest['cases']):
        p.error('Use only handwritten image labels and explicitly matching full-page or single-line mode')
    settings={'language':'eng','cpu_threads':a.threads,'batch_size':a.batch_size,'beams':a.beams,'det_limit':a.det_limit,'max_new_tokens':128,'use_cache':True,
              'execution':'warm-model-development' if a.warm else 'isolated-process','timeout':None if a.warm else a.timeout,
              'input_mode':'single-line' if a.single_line else 'full-page','adapter_sha256':sha256(ADAPTER),
              'model_hashes':{f.name:sha256(f) for f in sorted(a.model_dir.iterdir()) if f.is_file()},
              'detector_hashes':{n:sha256(a.det_model_dir/n) for n in ('inference.json','inference.pdiparams','inference.yml')} if a.det_model_dir else {}}
    result={'engine':a.id,'version':' / '.join(f'{pkg} {metadata.version(pkg)}' for pkg in
                  (['torch','transformers','paddlepaddle','paddleocr','paddlex'] if not a.single_line else ['torch','transformers'])),
            'settings':settings,'hardware':{'platform':platform.platform(),'machine':platform.machine(),'logical_cpus':os.cpu_count()},
            'documents':{},'failures':{}}
    env=dict(os.environ,HF_HUB_OFFLINE='1',TRANSFORMERS_OFFLINE='1',PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK='True',
             OMP_NUM_THREADS=str(a.threads),MKL_NUM_THREADS=str(a.threads),TOKENIZERS_PARALLELISM='false')
    if a.warm:
        os.environ.update(env)
        sys.path.insert(0,str(ADAPTER.parent))
        from trocr_tsv import Detector,Recognizer,rows,MAX_PIXELS
        from PIL import Image
        begin=time.monotonic()
        with contextlib.redirect_stdout(sys.stderr):
            detector=None if a.single_line else Detector(a.det_model_dir,a.det_limit,a.threads)
            recognizer=Recognizer(a.model_dir,a.threads,a.batch_size,beams=a.beams)
        result['model_initialization_seconds']=time.monotonic()-begin
    for c in manifest['cases']:
        start=time.monotonic()
        try:
            path=a.manifest.parent/c['image']
            if a.warm:
                with Image.open(path) as image,contextlib.redirect_stdout(sys.stderr):
                    if image.width*image.height>MAX_PIXELS:
                        raise ValueError('Input pixel budget exceeded')
                    observed=rows(image,recognizer,detector)
                lines=[text.strip() for text,_ in observed if text.strip()]
            else:
                args=[sys.executable,str(ADAPTER),'--image',str(path),'--model-dir',str(a.model_dir),'--det-limit',str(a.det_limit),
                      '--threads',str(a.threads),'--batch-size',str(a.batch_size),'--beams',str(a.beams)]
                args+=['--single-line'] if a.single_line else ['--det-model-dir',str(a.det_model_dir)]
                run=subprocess.run(args,capture_output=True,text=True,check=True,timeout=a.timeout,env=env)
                reader=csv.DictReader(io.StringIO(run.stdout),delimiter='\t')
                if not reader.fieldnames or 'text' not in reader.fieldnames:
                    raise ValueError('Invalid adapter output')
                rows_out=list(reader)
                if any(r['granularity']!='LINE' or r['confidence_scope']!='UNKNOWN' or float(r['conf'])!=-1 for r in rows_out):
                    raise ValueError('Handwriting provider incorrectly reported confidence/geometry')
                lines=[r['text'] for r in rows_out]
            if not lines:
                raise ValueError('No recognized lines')
            result['documents'][c['id']]={'input_sha256':c['sha256'],'mode':c.get('mode','full-page'),
                  'text':'\n'.join(lines),'runtime_seconds':time.monotonic()-start}
            print(c['id']+': observed',flush=True)
        except (ValueError,RuntimeError,subprocess.SubprocessError,OSError) as ex:
            result['failures'][c['id']]=type(ex).__name__
            print(c['id']+': failed ('+type(ex).__name__+')',flush=True)
        a.output.write_text(json.dumps(result,indent=2)+'\n',encoding='utf-8')


if __name__=='__main__':
    main()
