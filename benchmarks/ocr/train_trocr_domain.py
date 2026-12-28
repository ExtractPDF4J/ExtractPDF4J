#!/usr/bin/env python3
"""Offline, source-disjoint, local TrOCR domain adaptation (last decoder layer).
Use only licensed OCR crops and human/publisher labels. This is development
training, not clinical validation. Output a candidate, never auto-deploy it.
"""
import argparse,hashlib,json,os,random,time
from pathlib import Path
from benchmark import canonical,distance

def sha(path):
    with path.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('manifest',type=Path);p.add_argument('--model',required=True,type=Path);p.add_argument('--output',required=True,type=Path)
    p.add_argument('--train-count',type=int,default=40);p.add_argument('--test-count',type=int,default=16)
    p.add_argument('--epochs',type=int,default=1);p.add_argument('--batch',type=int,default=2);p.add_argument('--threads',type=int,default=2)
    p.add_argument('--save-candidate',action='store_true');a=p.parse_args()
    if not 8<=a.train_count<=1000 or not 8<=a.test_count<=500 or not 1<=a.epochs<=10 or not 1<=a.batch<=4 or not 1<=a.threads<=4:p.error('Bounded training settings required')
    if not (a.model/'model.safetensors').is_file():p.error('Trusted local safetensors required')
    os.environ.update(HF_HUB_OFFLINE='1',TRANSFORMERS_OFFLINE='1',TOKENIZERS_PARALLELISM='false')
    import torch
    from PIL import Image
    from transformers import TrOCRProcessor,VisionEncoderDecoderModel
    torch.manual_seed(29);torch.set_num_threads(a.threads)
    manifest=json.loads(a.manifest.read_text());cases=manifest['cases']
    fit=[c for c in cases if c['split']=='train'];hold=[c for c in cases if c['split']=='test']
    if set(c['source_family'] for c in fit)&set(c['source_family'] for c in hold) or set(c['sha256'] for c in fit)&set(c['sha256'] for c in hold):raise ValueError('Source leakage')
    if set(c.get('source_sha256') for c in fit)&set(c.get('source_sha256') for c in hold):raise ValueError('Source image leakage')
    # Fix sample before viewing outcomes; prefer distinct source pages first.
    def pick(cases,count):
        rng=random.Random(29);cases=list(cases);rng.shuffle(cases);seen=set();first=[];rest=[]
        for c in cases:
            (rest if c['source_family'] in seen else first).append(c);seen.add(c['source_family'])
        return (first+rest)[:count]
    fit=pick(fit,a.train_count);hold=pick(hold,a.test_count)
    if len(fit)!=a.train_count or len(hold)!=a.test_count:raise ValueError('Not enough disjoint cases')
    def load(c):
        f=Path(c['image'])
        if sha(f)!=c['sha256']:raise ValueError('Crop hash mismatch')
        with Image.open(f) as im:return im.convert('RGB')
    processor=TrOCRProcessor.from_pretrained(a.model,local_files_only=True,trust_remote_code=False,use_fast=False)
    model=VisionEncoderDecoderModel.from_pretrained(a.model,local_files_only=True,use_safetensors=True,trust_remote_code=False).eval()
    train_images=[load(c) for c in fit];hold_images=[load(c) for c in hold]
    def evaluate(name):
        t=time.monotonic();model.eval();errors=chars=0;results=[]
        for i in range(0,len(hold),a.batch):
            batch=hold_images[i:i+a.batch];pixels=processor(images=batch,return_tensors='pt').pixel_values
            with torch.inference_mode():out=model.generate(pixel_values=pixels,max_new_tokens=64,num_beams=1,do_sample=False,use_cache=True)
            for c,pred in zip(hold[i:i+a.batch],processor.batch_decode(out,skip_special_tokens=True)):
                ref=canonical(c['text']);obs=canonical(pred);ed=distance(ref,obs);errors+=ed;chars+=len(ref)
                results.append({'id':c['id'],'source_family':c['source_family'],'input_sha256':c['sha256'],'edits':ed,'reference_characters':len(ref),'exact':obs==ref})
        result={'arm':name,'case_count':len(hold),'cer':errors/max(1,chars),'edit_count':errors,'reference_characters':chars,'runtime_seconds':time.monotonic()-t,'documents':results}
        print({k:v for k,v in result.items() if k!='documents'},flush=True);return result
    baseline=evaluate('baseline')
    a.output.mkdir(parents=True,exist_ok=True)
    (a.output/'baseline.json').write_text(json.dumps(baseline,indent=2)+'\n')
    # Freeze the encoder and all but the final decoder transformer layer.
    model.config.decoder_start_token_id=model.generation_config.decoder_start_token_id
    model.config.pad_token_id=processor.tokenizer.pad_token_id
    if model.config.decoder_start_token_id is None:raise ValueError("Provision a model with explicit decoder start token")
    model.requires_grad_(False);last=model.decoder.model.decoder.layers[-1];last.requires_grad_(True)
    optimizer=torch.optim.AdamW(last.parameters(),lr=3e-5,weight_decay=.01)
    model.eval();last.train();started=time.monotonic();losses=[]
    for epoch in range(a.epochs):
        order=list(range(len(fit)));random.Random(29+epoch).shuffle(order)
        for i in range(0,len(order),a.batch):
            ids=order[i:i+a.batch];pixels=processor(images=[train_images[j] for j in ids],return_tensors='pt').pixel_values
            labels=processor.tokenizer([fit[j]['text'] for j in ids],padding=True,truncation=True,max_length=64,return_tensors='pt').input_ids
            labels[labels==processor.tokenizer.pad_token_id]=-100
            with torch.no_grad():encoded=model.encoder(pixel_values=pixels,return_dict=True)
            out=model(encoder_outputs=encoded,labels=labels,use_cache=False)
            if not torch.isfinite(out.loss):raise ValueError('Nonfinite loss')
            optimizer.zero_grad(set_to_none=True);out.loss.backward();torch.nn.utils.clip_grad_norm_(last.parameters(),1.0);optimizer.step()
            losses.append(float(out.loss.detach()))
            print('epoch',epoch,'step',len(losses),'loss',round(losses[-1],5),flush=True)
    training_seconds=time.monotonic()-started
    del optimizer
    candidate=evaluate('last_decoder_layer_candidate')
    report={'model_sha256':sha(a.model/'model.safetensors'),'dataset_revision':manifest.get('revision'),'train_count':len(fit),'test_count':len(hold),
            'train_ids':[{'id':c['id'],'sha256':c['sha256'],'source_family':c['source_family']} for c in fit],
            'candidate_promoted':False,'training_seconds':training_seconds,'training_losses':losses,'baseline':baseline,'candidate':candidate}
    (a.output/'report.json').write_text(json.dumps(report,indent=2)+'\n')
    if a.save_candidate:
        model.save_pretrained(a.output/'candidate',safe_serialization=True,max_shard_size='5GB');processor.save_pretrained(a.output/'candidate')
    print('Candidate not automatically promoted; paired holdout results are diagnostic only.',flush=True)
if __name__=='__main__':main()
