#!/usr/bin/env python3
"""Trusted local trained layout, table structure and multimodal token models.
Only actual observed geometry and token labels are returned. No generative values.
"""
import argparse,base64,contextlib,json,math,os,sys
from pathlib import Path

def geometry(label,score,rect,width,height):
    values=[float(x) for x in rect]
    score=float(score)
    if len(values)!=4 or not all(math.isfinite(v) for v in values) or not math.isfinite(score) or not 0<=score<=1:
        raise ValueError('Invalid model output')
    x,y,r,b=values;x=max(0,min(width,x));y=max(0,min(height,y));r=max(0,min(width,r));b=max(0,min(height,b))
    if r<=x or b<=y:return None
    label=str(label).strip().lower().replace(' ','_').replace('-','_')
    if not label or len(label)>80 or not all(c.isalnum() or c=='_' for c in label):raise ValueError('Invalid model label')
    return label,score,x,y,r-x,b-y

def layout(image,model,threshold):
    import numpy as np
    from paddleocr import LayoutDetection
    from paddleocr_tsv import provisioned_model_name
    detector=LayoutDetection(model_name=provisioned_model_name(model),model_dir=str(model),device='cpu',cpu_threads=1,enable_mkldnn=False)
    result=list(detector.predict(np.ascontiguousarray(np.asarray(image)[:,:,::-1])))
    if len(result)!=1:raise ValueError('Expected one layout page')
    data=result[0].json
    if isinstance(data,str):data=json.loads(data)
    data=data.get('res',data)
    return [geometry(b['label'],b['score'],b['coordinate'],image.width,image.height) for b in data['boxes'] if float(b['score'])>=threshold]

def table(image,model,threshold):
    import torch
    from transformers import AutoImageProcessor,AutoModelForObjectDetection
    torch.set_num_threads(2)
    processor=AutoImageProcessor.from_pretrained(str(model),local_files_only=True,trust_remote_code=False)
    detector=AutoModelForObjectDetection.from_pretrained(str(model),local_files_only=True,use_safetensors=True,trust_remote_code=False).eval()
    # TATR v1.1 ships a longest_edge-only config; the generic DETR
    # preprocessor requires two edges. Apply the published aspect-preserving
    # maximum-size resize explicitly, then retain its normalization/padding.
    if set(processor.size)=={'longest_edge'}:
        from PIL import Image
        scale=processor.size['longest_edge']/max(image.size)
        resized=image.resize(tuple(max(1,round(v*scale)) for v in image.size),Image.Resampling.BILINEAR)
        inputs=processor(images=resized,do_resize=False,return_tensors='pt')
    else:
        inputs=processor(images=image,return_tensors='pt')
    with torch.inference_mode():out=detector(**inputs)
    results=processor.post_process_object_detection(out,threshold=threshold,target_sizes=[(image.height,image.width)])[0]
    return [geometry(detector.config.id2label[int(label)],score,box,image.width,image.height) for score,label,box in zip(results['scores'],results['labels'],results['boxes'])]

def semantic(image,model,tokens,threshold):
    import torch
    from transformers import AutoProcessor,AutoModelForTokenClassification
    torch.set_num_threads(2)
    processor=AutoProcessor.from_pretrained(str(model),apply_ocr=False,local_files_only=True,trust_remote_code=False)
    predictor=AutoModelForTokenClassification.from_pretrained(str(model),local_files_only=True,use_safetensors=True,trust_remote_code=False).eval()
    observed=[]
    with tokens.open(encoding='utf-8') as f:
        for line in f:
            idx,x,y,r,b,text=line.rstrip('\n').split('\t')
            box=[int(x),int(y),int(r),int(b)]
            if not all(0<=v<=1000 for v in box) or box[2]<box[0] or box[3]<box[1]:raise ValueError('Invalid source token box')
            text=base64.b64decode(text,validate=True).decode('utf-8')
            if not text.strip():continue
            if len(text)>256:raise ValueError('Token input budget exceeded')
            observed.append((int(idx),box,text))
    if len(observed)>2000:raise ValueError('Token model input budget exceeded')
    # Small observed-token windows, split before positional limit. Word IDs
    # map back to source indices; no text decoder or OCR engine is invoked.
    result=[]
    def infer(chunk):
        if not chunk:return
        batch=processor(image,[v[2] for v in chunk],boxes=[v[1] for v in chunk],return_tensors='pt',truncation=False)
        if batch['input_ids'].shape[-1]>512:
            if len(chunk)==1:raise ValueError('Token exceeds model position budget')
            n=len(chunk)//2;infer(chunk[:n]);infer(chunk[n:]);return
        words=batch.word_ids(0)
        with torch.inference_mode():scores=predictor(**batch).logits.softmax(-1)[0]
        seen=set()
        for pos,word in enumerate(words):
            if word is None or word in seen:continue
            seen.add(word);value,idx=scores[pos].max(-1)
            label=str(predictor.config.id2label[int(idx)])
            if label=='O' or label.startswith('LABEL_') or float(value)<threshold:continue
            if len(label)>80 or not all(c.isalnum() or c in '_-' for c in label):raise ValueError('Invalid semantic label')
            result.append((chunk[word][0],label,float(value)))
    for i in range(0,len(observed),96):infer(observed[i:i+96])
    return result

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--kind',choices=['layout','table','semantic'],required=True)
    p.add_argument('--image',type=Path,required=True);p.add_argument('--model',type=Path,required=True)
    p.add_argument('--tokens',type=Path);p.add_argument('--threshold',type=float,default=.5)
    a=p.parse_args()
    if not .1<=a.threshold<=.99:p.error('Bounded score threshold required')
    if a.kind=='layout':
        if not all((a.model/n).is_file() for n in ('inference.yml','inference.json','inference.pdiparams')):p.error('Provision all local detector files')
    elif not (a.model/'model.safetensors').is_file():p.error('Local safetensors required; no pickle downloads')
    if a.kind=='semantic' and a.tokens is None:p.error('Observed token input required')
    os.environ.update(HF_HUB_OFFLINE='1',TRANSFORMERS_OFFLINE='1',PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK='True',OMP_NUM_THREADS='1',TOKENIZERS_PARALLELISM='false')
    from PIL import Image
    with Image.open(a.image) as img:
        if img.width*img.height>40_000_000:raise ValueError('Image pixel budget exceeded')
        image=img.convert('RGB')
    with contextlib.redirect_stdout(sys.stderr):
        if a.kind=='layout':outputs=layout(image,a.model,a.threshold)
        elif a.kind=='table':outputs=table(image,a.model,a.threshold)
        else:outputs=semantic(image,a.model,a.tokens,a.threshold)
    if len(outputs)>2000:raise ValueError('Model output budget exceeded')
    print('MODEL_TSV_V1')
    for item in outputs:
        if item is not None:print('\t'.join(str(x) for x in item))
if __name__=='__main__':main()
