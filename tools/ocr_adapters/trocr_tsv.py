#!/usr/bin/env python3
"""Offline, line-level handwriting OCR: local Paddle detection + local TrOCR recognition.

The recognizer deliberately sees only rectified line crops, never benchmark labels.
Model generation scores choose page orientation only; no calibrated word scores or
invented word boxes are emitted. All output is LINE/UNKNOWN and requires review.
"""
import argparse
import contextlib
import math
import os
from pathlib import Path
import sys

MAX_PIXELS = 40_000_000
MAX_LINES = 256
HEADER = ("level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight"
          "\tconf\ttext\tconfidence_scope\tgranularity")


def box(poly):
    return (float(min(p[0] for p in poly)), float(min(p[1] for p in poly)),
            float(max(p[0] for p in poly)), float(max(p[1] for p in poly)))


def reading_order(boxes):
    """Column-first only with sustained vertical overlap; otherwise top-to-bottom.

    Split only at genuine empty gutters. Spanning headers/footers naturally create
    horizontal bands. Never sort globally by x (which misorders ordinary lines).
    """
    if not boxes:
        return []
    import statistics
    height = max(1, statistics.median(max(1, b[3]-b[1]) for b in boxes))

    def gap(ids, axis, minimum, columns=False):
        intervals = sorted((boxes[i][axis], boxes[i][axis+2], i) for i in ids)
        end = intervals[0][1]
        best = None
        for start, right, _ in intervals[1:]:
            if start-end >= minimum:
                pos = (end+start)/2
                left = [i for i in ids if boxes[i][axis+2] <= pos]
                other = [i for i in ids if boxes[i][axis] >= pos]
                if len(left)+len(other) == len(ids) and left and other:
                    ok = True
                    if columns:
                        y0 = max(min(boxes[i][1] for i in group) for group in (left, other))
                        y1 = min(max(boxes[i][3] for i in group) for group in (left, other))
                        ok = (len(left) >= 2 and len(other) >= 2 and y1-y0 >= height*.6
                              and all(max(boxes[i][3] for i in g)-min(boxes[i][1] for i in g) >= height*1.5
                                      for g in (left, other)))
                    if ok and (best is None or start-end > best[0]):
                        best = (start-end, left, other)
            end = max(end, right)
        return best

    def order(ids, depth):
        if len(ids) <= 1:
            return ids
        if depth < 20:
            split = gap(ids, 0, height*1.6, True) or gap(ids, 1, height*.65)
            if split:
                return order(split[1], depth+1)+order(split[2], depth+1)
        # Stable rows anchored to the first centre, not a chain of overlaps.
        pending = sorted(ids, key=lambda i: ((boxes[i][1]+boxes[i][3])/2, boxes[i][0], i))
        out = []
        while pending:
            first = pending[0]
            center = (boxes[first][1]+boxes[first][3])/2
            row = [i for i in pending if abs((boxes[i][1]+boxes[i][3])/2-center) <= height*.48]
            members = set(row)
            out.extend(sorted(row, key=lambda i: (boxes[i][0], boxes[i][1], i)))
            pending = [i for i in pending if i not in members]
        return out
    return order(list(range(len(boxes))), 0)


def map_box(rect, turns, width, height):
    """Inverse quarter-turn for half-open source coordinates; clamp to source."""
    x0, y0, x1, y1 = rect
    points = []
    for x, y in ((x0,y0),(x0,y1),(x1,y0),(x1,y1)):
        if turns == 1:
            x, y = width-y, x
        elif turns == 2:
            x, y = width-x, height-y
        elif turns == 3:
            x, y = y, height-x
        points.append((x, y))
    a,b,c,d = box(points)
    return (max(0, min(width, math.floor(a))), max(0, min(height, math.floor(b))),
            max(0, min(width, math.ceil(c))), max(0, min(height, math.ceil(d))))


def validate_polygon(raw, width, height):
    import numpy as np
    polygon = np.asarray(raw, dtype=np.float32)
    if polygon.shape != (4,2) or not np.isfinite(polygon).all():
        raise ValueError("Detector must return finite four-point polygons")
    # A tiny edge overshoot is possible with model rectification. Do not accept
    # arbitrary invalid coordinates or generate geometry from decoded strings.
    if (polygon[:,0] < -2).any() or (polygon[:,1] < -2).any() or (polygon[:,0] > width+2).any() or (polygon[:,1] > height+2).any():
        raise ValueError("Detector returned out-of-page coordinates")
    polygon[:,0]=np.clip(polygon[:,0],0,width)
    polygon[:,1]=np.clip(polygon[:,1],0,height)
    if box(polygon)[2]-box(polygon)[0]<2 or box(polygon)[3]-box(polygon)[1]<2:
        return None
    return polygon


def axis_turn(polygons):
    """Estimate horizontal vs vertical from long detected lines, not image aspect."""
    horizontal = vertical = 0.
    for p in polygons:
        x0,y0,x1,y1 = box(p)
        w,h=x1-x0,y1-y0
        if w >= h*2:
            horizontal += w
        elif h >= w*2:
            vertical += h
    return 1 if vertical > horizontal*1.2 else 0


def group_fragments(rectangles):
    """Join nearby same-baseline detector fragments, but preserve wide gutters.

    A recognizer trained on complete lines performs poorly on arbitrarily split
    word crops. Anchor rows against their median centre to prevent chained rows.
    """
    if not rectangles:
        return []
    import statistics
    heights=[max(1,b[3]-b[1]) for b in rectangles]
    typical=max(1,statistics.median(heights))
    rows=[]
    for i in sorted(range(len(rectangles)),key=lambda i:((rectangles[i][1]+rectangles[i][3])/2,rectangles[i][0])):
        b=rectangles[i]
        center=(b[1]+b[3])/2
        candidates=[]
        for row in rows[-5:]:
            rowcenter=statistics.median((rectangles[j][1]+rectangles[j][3])/2 for j in row)
            # Keep distinct neighbouring baselines separate.
            if abs(center-rowcenter)<=typical*.65:
                candidates.append((abs(center-rowcenter),row))
        if candidates:
            min(candidates,key=lambda v:v[0])[1].append(i)
        else:
            rows.append([i])
    groups=[]
    for row in rows:
        ordered=sorted(row,key=lambda i:rectangles[i][0])
        run=[];end=-math.inf
        for i in ordered:
            x0,_,x1,_=rectangles[i]
            # A sustained clear gutter between columns remains separate.
            if run and x0-end>typical*1.8:
                groups.append(run);run=[]
            run.append(i);end=max(end,x1)
        if run:
            groups.append(run)
    return groups


def merge_fragments(polygons):
    import cv2
    import numpy as np
    groups=group_fragments([box(p) for p in polygons])
    out=[]
    for ids in groups:
        if len(ids)==1:
            out.append(polygons[ids[0]])
        else:
            # An enclosing rotated quadrilateral follows the observed baseline.
            # It is based on detector polygons, not recognized text or labels.
            points=np.concatenate([polygons[i] for i in ids]).astype(np.float32)
            out.append(cv2.boxPoints(cv2.minAreaRect(points)))
    return out


def line_crop(image, polygon):
    """Perspective crop real detector geometry; pad slightly, never synthesize boxes."""
    import cv2
    import numpy as np
    from PIL import Image
    # The detector returns a quadrilateral. For a reasonably horizontal line the
    # left/right vertices are stable even under moderate perspective and skew.
    points = sorted(np.asarray(polygon, dtype=np.float32), key=lambda p: p[0])
    tl,bl = sorted(points[:2],key=lambda p:p[1])
    tr,br = sorted(points[2:],key=lambda p:p[1])
    quad=np.array([tl,tr,br,bl],dtype=np.float32)
    center=quad.mean(axis=0)
    quad=center+(quad-center)*1.10
    w=max(2,round(max(np.linalg.norm(tr-tl),np.linalg.norm(br-bl))*1.10))
    h=max(2,round(max(np.linalg.norm(bl-tl),np.linalg.norm(br-tr))*1.10))
    if w*h > MAX_PIXELS:
        raise ValueError("Line crop pixel budget exceeded")
    matrix=cv2.getPerspectiveTransform(quad,np.array([[0,0],[w-1,0],[w-1,h-1],[0,h-1]],dtype=np.float32))
    crop=cv2.warpPerspective(image,matrix,(w,h),borderMode=cv2.BORDER_CONSTANT,borderValue=(255,255,255))
    return Image.fromarray(crop)


def enhance_line(image):
    """Bounded, non-generative upsampling for short line crops. Geometry stays with the caller."""
    if image.height >= 48 or image.height < 6 or image.width < image.height:
        return image
    factor = 3 if image.height < 24 else 2
    if image.width * image.height * factor * factor > 1_000_000:
        return image
    from PIL import Image, ImageFilter
    gray = image.convert("L")
    low, high = gray.getextrema()
    if high - low < 16:
        return image
    resized = image.resize((image.width * factor, image.height * factor), Image.Resampling.LANCZOS)
    return resized.filter(ImageFilter.UnsharpMask(radius=1.0, percent=55, threshold=6))


class Recognizer:
    def __init__(self, directory, threads, batch, encoder_onnx=None, beams=1, enhance=False):
        import torch
        from transformers import TrOCRProcessor, VisionEncoderDecoderModel
        torch.set_num_threads(threads)
        self.torch=torch
        self.processor=TrOCRProcessor.from_pretrained(str(directory),local_files_only=True,trust_remote_code=False,use_fast=False)
        self.model=VisionEncoderDecoderModel.from_pretrained(str(directory),local_files_only=True,
                    use_safetensors=True,trust_remote_code=False).eval().to('cpu')
        self.enhance = enhance
        self.batch=batch
        if not 1<=beams<=4:raise ValueError("Beam size must be 1..4")
        self.beams=beams
        self.encoder_session=None
        if encoder_onnx is not None:
            import onnxruntime as ort
            config=ort.SessionOptions();config.intra_op_num_threads=threads;config.inter_op_num_threads=1
            self.encoder_session=ort.InferenceSession(str(encoder_onnx),sess_options=config,providers=['CPUExecutionProvider'])

    def run(self, crops, scores=False):
        out=[]
        for start in range(0,len(crops),self.batch):
            images=crops[start:start+self.batch]
            pixels=self.processor(images=images,return_tensors='pt').pixel_values
            with self.torch.inference_mode():
                args={}
                if self.encoder_session is not None:
                    from transformers.modeling_outputs import BaseModelOutput
                    hidden=self.encoder_session.run(['last_hidden_state'],{'pixel_values':pixels.cpu().numpy()})[0]
                    args['encoder_outputs']=BaseModelOutput(last_hidden_state=self.torch.from_numpy(hidden))
                else:
                    args['pixel_values']=pixels
                generation=self.model.generate(**args,max_new_tokens=128,num_beams=self.beams,do_sample=False,use_cache=True,
                                                return_dict_in_generate=scores,output_scores=scores)
            seq=generation.sequences if scores else generation
            text=self.processor.batch_decode(seq,skip_special_tokens=True)
            if not scores:
                if self.enhance:
                    # Only retry abstentions. Do not choose between competing
                    # nonblank readings using uncalibrated sequence scores.
                    for index, reading in enumerate(text):
                        if reading.strip():
                            continue
                        alternate = enhance_line(images[index])
                        if alternate is images[index]:
                            continue
                        try:
                            retry_pixels = self.processor(images=[alternate], return_tensors='pt').pixel_values
                            with self.torch.inference_mode():
                                retry = self.model.generate(pixel_values=retry_pixels, max_new_tokens=128,
                                                            num_beams=self.beams, do_sample=False, use_cache=True)
                            text[index] = self.processor.batch_decode(retry, skip_special_tokens=True)[0]
                        finally:
                            alternate.close()
                out.extend(text)
                continue
            transitions=self.model.compute_transition_scores(seq,generation.scores,beam_indices=getattr(generation,"beam_indices",None),normalize_logits=True)
            for i,t in enumerate(text):
                observed=transitions[i]
                # Padded/finished positions carry zero transition scores. Use
                # generation likelihood solely as an orientation heuristic.
                nonzero=observed[observed<0]
                value=float(nonzero.mean()) if len(nonzero) else -20.
                min_chars=max(2,min(20,images[i].width/max(1,images[i].height)*.7))
                if len(t.strip())<min_chars:
                    value-=2*(1-len(t.strip())/min_chars)
                out.append((t,value))
        return out


class Detector:
    def __init__(self, directory, limit, threads):
        from paddleocr import TextDetection
        from paddleocr_tsv import provisioned_model_name
        self.model=TextDetection(model_name=provisioned_model_name(directory),model_dir=str(directory),
            device='cpu',cpu_threads=threads,enable_mkldnn=False,limit_side_len=limit,limit_type='max')

    def run(self, image):
        import numpy as np
        h,w=image.shape[:2]
        result=list(self.model.predict(np.ascontiguousarray(image[:,:,::-1])))
        if len(result)!=1:
            raise ValueError("Expected one detector page")
        data=result[0].json
        if isinstance(data,str):
            import json
            data=json.loads(data)
        data=data.get('res',data)
        raw=data['dt_polys']
        if len(raw)>MAX_LINES:
            raise ValueError("Detected line budget exceeded; do not truncate page")
        polygons=[]
        for p in raw:
            valid=validate_polygon(p,w,h)
            if valid is not None:
                polygons.append(valid)
        return polygons


def recognize_page(image, detector, recognizer):
    import numpy as np
    h,w=image.shape[:2]
    polygons=detector.run(image)
    if not polygons:
        return []
    turns=axis_turn(polygons)
    if turns:
        image=np.ascontiguousarray(np.rot90(image,turns))
        polygons=detector.run(image)
        if not polygons:
            return []
    polygons=merge_fragments(polygons)
    # Use up to three longer detected lines to choose between the two opposite
    # orientations. No annotation, dictionary or expected content is consulted.
    crops=[line_crop(image,p) for p in polygons]
    sample=sorted(range(len(crops)),key=lambda i:crops[i].width/max(1,crops[i].height),reverse=True)[:2]
    from PIL import Image
    upright=recognizer.run([crops[i] for i in sample],scores=True)
    opposite=recognizer.run([crops[i].transpose(Image.Transpose.ROTATE_180) for i in sample],scores=True)
    # Conservative bias towards the current orientation, but allow an upside-down
    # page when the recognizer supplies substantially better evidence.
    flip=sum(x[1] for x in opposite)>sum(x[1] for x in upright)+(.10 if turns else .55)*len(sample)
    if flip:
        nh,nw=image.shape[:2]
        polygons=[np.array([[nw-x,nh-y] for x,y in p],dtype=np.float32) for p in polygons]
        crops=[c.transpose(Image.Transpose.ROTATE_180) for c in crops]
        turns=(turns+2)%4
    rectangles=[box(p) for p in polygons]
    order=reading_order(rectangles)
    # Reuse the chosen orientation samples instead of recognizing them twice.
    observed={i:t[0] for i,t in zip(sample,opposite if flip else upright)}
    pending=[i for i in order if i not in observed]
    observed.update(zip(pending,recognizer.run([crops[i] for i in pending])))
    return [(observed[i],map_box(rectangles[i],turns,w,h)) for i in order]


def rows(image, model, detector=None):
    from PIL import Image
    import numpy as np
    rgb=np.asarray(image.convert('RGB'))
    if detector is None:  # explicitly supplied line crop (e.g. PSM 7)
        return [(model.run([Image.fromarray(rgb)])[0],(0,0,image.width,image.height))]
    return recognize_page(rgb,detector,model)


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--image',type=Path)
    p.add_argument('--enhance-lines',action='store_true')
    p.add_argument('--worker',action='store_true')
    p.add_argument('--worker-root',type=Path)
    p.add_argument('--encoder-onnx',type=Path)
    p.add_argument('--beams',type=int,choices=range(1,5),default=1)
    p.add_argument('--model-dir',type=Path,required=True)
    p.add_argument('--det-model-dir',type=Path)
    p.add_argument('--single-line',action='store_true')
    p.add_argument('--language',default='eng',choices=('en','eng'))
    p.add_argument('--det-limit',type=int,default=1536)
    p.add_argument('--threads',type=int,default=2)
    p.add_argument('--batch-size',type=int,default=2)
    a=p.parse_args()
    if not 960<=a.det_limit<=1920 or not 1<=a.threads<=4 or not 1<=a.batch_size<=4:
        p.error('Bounded detector size 960..1920, threads and batch 1..4 required')
    if not (a.model_dir/'model.safetensors').is_file():
        p.error('Provide locally provisioned TrOCR safetensors (no remote downloads or pickle weights)')
    if not a.worker and a.image is None:p.error('Image is required for isolated inference')
    if a.worker and (a.worker_root is None or a.image is not None or a.single_line):p.error('Worker requires private root and per-request mode')
    if not a.worker and not a.single_line and (a.det_model_dir is None or not (a.det_model_dir/'inference.yml').is_file()):
        p.error('Provide local detector model directory for full-page recognition')
    os.environ.update(HF_HUB_OFFLINE='1',TRANSFORMERS_OFFLINE='1',PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK='True',
                      OMP_NUM_THREADS=str(a.threads),MKL_NUM_THREADS=str(a.threads),TOKENIZERS_PARALLELISM='false')
    from PIL import Image
    def encode(observed):
        lines=[HEADER]
        for line,(text,(x0,y0,x1,y1)) in enumerate(observed,1):
            text=str(text).replace('\t',' ').replace('\r',' ').replace('\n',' ').strip()
            if text and x1>x0 and y1>y0:
                lines.append(f"5\t1\t1\t1\t{line}\t1\t{x0}\t{y0}\t{x1-x0}\t{y1-y0}\t-1\t{text}\tUNKNOWN\tLINE")
        return ('\n'.join(lines)+'\n').encode('utf-8')
    detector=None
    recognizer=None
    def process(path,mode):
        nonlocal detector,recognizer
        with Image.open(path) as image:
            if image.width*image.height>MAX_PIXELS:raise ValueError('Input pixel budget exceeded')
            with contextlib.redirect_stdout(sys.stderr):
                if mode=='PAGE' and detector is None:
                    if a.det_model_dir is None:raise ValueError('Missing provisioned detector')
                    detector=Detector(a.det_model_dir,a.det_limit,a.threads)
                if recognizer is None:
                    recognizer=Recognizer(a.model_dir,a.threads,a.batch_size,a.encoder_onnx,a.beams,
                                          a.enhance_lines)
                return encode(rows(image,recognizer,detector if mode=='PAGE' else None))
    if a.worker:
        import base64
        root=a.worker_root.resolve()
        # Binary byte-count framing; one request in flight, one loaded model.
        while True:
            request=sys.stdin.buffer.readline(4097)
            if not request:break
            try:
                if len(request)>4096 or not request.endswith(b'\n'):raise ValueError('Invalid request frame')
                verb,encoded,mode=request.decode('ascii').strip().split('\t')
                path=Path(base64.b64decode(encoded,validate=True).decode('utf-8')).resolve()
                if verb!='OCR' or mode not in ('PAGE','LINE') or path.parent!=root or not path.is_file():raise ValueError('Invalid request')
                response=process(path,mode)
                if len(response)>16_000_000:raise ValueError('Output budget')
                sys.stdout.buffer.write(f'OK\t{len(response)}\n'.encode('ascii')+response);sys.stdout.buffer.flush()
            except (ValueError,RuntimeError,OSError):
                sys.stdout.buffer.write(b'ERR\n');sys.stdout.buffer.flush()
                break
    else:
        sys.stdout.buffer.write(process(a.image,'LINE' if a.single_line else 'PAGE'))


if __name__=='__main__':
    main()
