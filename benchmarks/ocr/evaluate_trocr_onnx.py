#!/usr/bin/env python3
"""Paired, frozen line-crop evaluation. No default promotion of quantised models."""
import tempfile
import argparse, hashlib, json, os, sys, time
from pathlib import Path
from benchmark import canonical, distance
sys.path.insert(0,str(Path(__file__).resolve().parents[2]/'tools/ocr_adapters'))
from trocr_tsv import Recognizer

class OfflineEncoder(Recognizer):
    """External encoder evaluation is confined to the benchmark process."""
    def __init__(self, directory, threads, batch, encoder, beams):
        import onnxruntime as ort
        super().__init__(directory, threads, batch, beams=beams)
        config=ort.SessionOptions()
        config.intra_op_num_threads=threads
        config.inter_op_num_threads=1
        self.session=ort.InferenceSession(str(encoder), sess_options=config,
                                          providers=['CPUExecutionProvider'])

    def _inputs(self, pixels):
        from transformers.modeling_outputs import BaseModelOutput
        hidden=self.session.run(['last_hidden_state'],{'pixel_values':pixels.cpu().numpy()})[0]
        return {'encoder_outputs': BaseModelOutput(last_hidden_state=self.torch.from_numpy(hidden))}


def hash_model(path):
    with path.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()

def peak_kib():
    if sys.platform not in ("linux", "darwin"):
        return None
    import resource
    peak=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
    return peak//1024 if sys.platform=="darwin" else peak


def validate_results(cases,texts):
    if len(cases)!=len(texts) or not all(isinstance(t,str) for t in texts):
        raise ValueError("A reading or explicit abstention is required per crop")


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('manifest',type=Path);p.add_argument('--model',type=Path,required=True)
    backend=p.add_mutually_exclusive_group()
    backend.add_argument('--encoder',type=Path)
    backend.add_argument('--dynamic-int8',action='store_true',help='Benchmark CPU dynamic encoder quantisation only')
    p.add_argument('--output',type=Path,required=True)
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
    t=time.monotonic()
    r=(OfflineEncoder(a.model,a.threads,a.batch,a.encoder,a.beams) if a.encoder
       else Recognizer(a.model,a.threads,a.batch,beams=a.beams))
    if a.dynamic_int8:
        import torch
        torch.ao.quantization.quantize_dynamic(r.model.encoder,{torch.nn.Linear},dtype=torch.qint8,inplace=True)
    load=time.monotonic()-t
    t=time.monotonic();r.run(images[:1]);warm=time.monotonic()-t
    t=time.monotonic();texts=r.run(images);duration=time.monotonic()-t
    validate_results(cases,texts)
    peak=peak_kib()
    # Measure both arms with identical serialization. Never load a pickle or publish weights.
    import torch
    with tempfile.TemporaryFile() as f:
        torch.save(r.model.state_dict(),f)
        state_bytes=f.tell()
    outcomes=[];errors=0;chars=0
    for case,observed in zip(cases,texts):
        ref=canonical(case['text']);obs=canonical(observed);d=distance(ref,obs)
        errors+=d;chars+=len(ref);outcomes.append({'id':case['id'],'input_sha256':case['sha256'],'text':observed,'edits':d,'chars':len(ref)})
    result={'state_dict_bytes':state_bytes,'peak_rss_kib':peak,'dynamic_int8':a.dynamic_int8,
            'reference_characters':chars,'edits':errors,'model_sha256':hash_model(a.model/'model.safetensors'),'encoder':str(a.encoder) if a.encoder else 'pytorch',
            'case_count':len(cases),'threads':a.threads,'batch':a.batch,'beams':a.beams,'load_seconds':load,'warmup_seconds':warm,'inference_seconds':duration,'cer':errors/max(1,chars),'documents':outcomes}
    a.output.write_text(json.dumps(result,indent=2)+'\n');print(json.dumps({k:v for k,v in result.items() if k!='documents'}))
if __name__=='__main__':main()
