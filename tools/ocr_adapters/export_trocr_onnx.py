#!/usr/bin/env python3
"""Export a trusted local TrOCR visual encoder and optionally evaluate INT8 weights.
Decoder remains the original cached PyTorch decoder. No downloads or pickle weights.
"""
import argparse
import os
from pathlib import Path
import time
import json
import hashlib

def digest(p):
    with p.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--model-dir',type=Path,required=True);p.add_argument('--output',type=Path,required=True)
    p.add_argument('--threads',type=int,default=2);p.add_argument('--quantize',action='store_true')
    a=p.parse_args()
    if not 1<=a.threads<=4 or not (a.model_dir/'model.safetensors').is_file():p.error('Local safetensors and threads 1..4 required')
    os.environ.update(HF_HUB_OFFLINE='1',TRANSFORMERS_OFFLINE='1',OMP_NUM_THREADS=str(a.threads))
    import torch
    import numpy as np
    import onnxruntime as ort
    from transformers import VisionEncoderDecoderModel
    torch.set_num_threads(a.threads)
    model=VisionEncoderDecoderModel.from_pretrained(str(a.model_dir),local_files_only=True,use_safetensors=True,trust_remote_code=False).eval()
    class Encoder(torch.nn.Module):
        def __init__(self,m):super().__init__();self.encoder=m.encoder
        def forward(self,pixel_values):return self.encoder(pixel_values=pixel_values,return_dict=False)[0]
    enc=Encoder(model).eval()
    size=model.config.encoder.image_size
    size=(size,size) if isinstance(size,int) else tuple(size)
    dummy=torch.rand(1,3,*size,generator=torch.Generator().manual_seed(42))
    a.output.mkdir(parents=True,exist_ok=True)
    fp=a.output/'encoder.onnx';quant=a.output/'encoder.int8.onnx'
    with torch.inference_mode():
        ref=enc(dummy).numpy()
        torch.onnx.export(enc,(dummy,),str(fp),input_names=['pixel_values'],output_names=['last_hidden_state'],opset_version=17,
            dynamic_axes={'pixel_values':{0:'batch'},'last_hidden_state':{0:'batch'}},dynamo=False)
    if a.quantize:
        from onnxruntime.quantization import quantize_dynamic,QuantType
        quantize_dynamic(str(fp),str(quant),weight_type=QuantType.QInt8,op_types_to_quantize=['MatMul'],use_external_data_format=True)
    result={'model_sha256':digest(a.model_dir/'model.safetensors'),'note':'Random input encoder numerical/speed smoke only; OCR text accuracy requires paired labelled inference','versions':{'torch':torch.__version__,'onnxruntime':ort.__version__},'threads':a.threads,'arms':{}}
    config=ort.SessionOptions();config.intra_op_num_threads=a.threads;config.inter_op_num_threads=1
    for path in [fp]+([quant] if a.quantize else []):
        session=ort.InferenceSession(str(path),sess_options=config,providers=['CPUExecutionProvider'])
        t=time.monotonic();out=session.run(['last_hidden_state'],{'pixel_values':dummy.numpy()})[0];elapsed=time.monotonic()-t
        # Validate batch support as well as scalar output.
        batch=session.run(['last_hidden_state'],{'pixel_values':torch.cat([dummy,dummy],dim=0).numpy()})[0]
        if out.shape!=ref.shape or batch.shape[0]!=2 or not np.isfinite(out).all():raise ValueError('Invalid exported encoder shape or values')
        result['arms'][path.name]={'seconds':elapsed,'mean_abs_error':float(np.abs(out-ref).mean()),'max_abs_error':float(np.abs(out-ref).max()),
            'cosine':float(np.vdot(out,ref)/(np.linalg.norm(out)*np.linalg.norm(ref))),'sha256':digest(path),'batch2_shape':list(batch.shape)}
    (a.output/'encoder-smoke.json').write_text(json.dumps(result,indent=2)+'\n')
    print(json.dumps(result))
if __name__=='__main__':main()
