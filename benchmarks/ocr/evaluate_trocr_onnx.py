#!/usr/bin/env python3
"""Paired, frozen line-crop evaluation. No default promotion of quantised models."""
import argparse, hashlib, json, os, sys, time
from pathlib import Path
from benchmark import canonical, distance
sys.path.insert(0,str(Path(__file__).resolve().parents[2]/'tools/ocr_adapters'))
from trocr_tsv import Recognizer

def hash_model(path):
    with path.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('manifest',type=Path);p.add_argument('--model',type=Path,required=True)
    p.add_argument('--encoder',type=Path);p.add_argument('--output',type=Path,required=True)
    p.add_argument('--limit',type=int,default=0);p.add_argument('--threads',type=int,default=2)
    p.add_argument('--batch',type=int,default=2);p.add_argument('--beams',type=int,choices=range(1,5),default=1);a=p.parse_args()
    os.environ.update(HF_HUB_OFFLINE='1',TRANSFORMERS_OFFLINE='1')
    from PIL import Image
    cases=json.loads(a.manifest.read_text())['cases']
    if a.limit:cases=cases[:a.limit]
    if not cases or any(c['mode']!='single-line' for c in cases):p.error('Frozen single-line cases required')
    images=[]
    for c in cases:
        f=a.manifest.parent/c['image']
        if hashlib.sha256(f.read_bytes()).hexdigest()!=c['sha256']:raise ValueError('Image hash mismatch')
        with Image.open(f) as im:images.append(im.convert('RGB'))
    t=time.monotonic();r=Recognizer(a.model,a.threads,a.batch,a.encoder,a.beams);load=time.monotonic()-t
    t=time.monotonic();r.run(images[:1]);warm=time.monotonic()-t
    t=time.monotonic();texts=r.run(images);duration=time.monotonic()-t
    outcomes=[];errors=0;chars=0
    for case,observed in zip(cases,texts):
        ref=canonical(case['text']);obs=canonical(observed);d=distance(ref,obs)
        errors+=d;chars+=len(ref);outcomes.append({'id':case['id'],'input_sha256':case['sha256'],'text':observed,'edits':d,'chars':len(ref)})
    result={'model_sha256':hash_model(a.model/'model.safetensors'),'encoder':str(a.encoder) if a.encoder else 'pytorch',
            'case_count':len(cases),'threads':a.threads,'batch':a.batch,'beams':a.beams,'load_seconds':load,'warmup_seconds':warm,'inference_seconds':duration,'cer':errors/max(1,chars),'documents':outcomes}
    a.output.write_text(json.dumps(result,indent=2)+'\n');print(json.dumps({k:v for k,v in result.items() if k!='documents'}))
if __name__=='__main__':main()
