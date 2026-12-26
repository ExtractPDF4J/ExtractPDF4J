#!/usr/bin/env python3
"""Prepare a disjoint publisher-annotated GNHK single-line diagnostic subset.

This is an oracle-crop experiment to isolate recognizer quality from page detection.
It must never be compared directly to whole-page OCR. No scans/labels are committed.
Source: A. W. C. Lee, J. Chung, M. Lee, GNHK (ICDAR 2021), CC BY 4.0.
"""
import argparse
import concurrent.futures
import hashlib
import io
import json
from pathlib import Path
from urllib.parse import urlparse
from urllib.request import urlopen
from prepare_gnhk_test import SOURCE, REVISION, IDS

OFFSETS=(8,36,64,92,120,148)
# Source JPEGs lack EXIF orientation. Publisher annotation coordinates for
# these three rows refer to the visually upright page, not stored raster.
# Checked against source thumbnails before evaluating corrected crops.
SOURCE_CCW_TURNS={8:3,9:1,37:1}


def select_line(annotations):
    groups={}
    for a in annotations:
        groups.setdefault(a['line_idx'],[]).append(a)
    for line,words in sorted(groups.items()):
        if not 3<=len(words)<=12 or any(w['type']!='H' or w['text'].startswith('%') or not w['text'].strip() for w in words):
            continue
        # Only approximately horizontal source lines. Geometry is used solely
        # to define the oracle crop; no line text is passed to recognition.
        boxes=[(min(w['polygon'][f'x{k}'] for k in range(4)),min(w['polygon'][f'y{k}'] for k in range(4)),
                max(w['polygon'][f'x{k}'] for k in range(4)),max(w['polygon'][f'y{k}'] for k in range(4))) for w in words]
        x0=min(b[0] for b in boxes);y0=min(b[1] for b in boxes)
        x1=max(b[2] for b in boxes);y1=max(b[3] for b in boxes)
        if y1<=y0 or x1-x0<(y1-y0)*3:
            continue
        if any(b[3]-b[1]>2*(b[2]-b[0]) for b in boxes):
            continue
        import statistics
        h=statistics.median(b[3]-b[1] for b in boxes)
        if h<=0 or y1-y0>h*2:
            continue
        text=' '.join(w['text'] for _,w in sorted(zip(boxes,words),key=lambda pair:pair[0][0]))
        pad=max(2,round(h*.08))
        return line,text,(x0-pad,y0-pad,x1+pad,y1+pad)
    return None


def prepare(offset,output):
    from PIL import Image
    url=(f'https://datasets-server.huggingface.co/rows?dataset=radhakrishnadeshpande%2Fgnhk-pagelevel'
         f'&config=default&split=test&offset={offset}&length=8')
    with urlopen(url,timeout=90) as response:
        rows=json.load(response)['rows']
    cases=[]
    for item in rows:
        idx=item['row_idx']
        if idx in IDS:
            continue
        row=item['row'];selected=select_line(json.loads(row['annotations']))
        if selected is None:
            continue
        line,text,bounds=selected
        src=row['image']['src'];parsed=urlparse(src)
        if parsed.scheme!='https' or parsed.hostname!='datasets-server.huggingface.co' or REVISION not in parsed.path:
            raise ValueError('Unexpected source revision')
        with urlopen(src,timeout=90) as response:
            data=response.read(30_000_001)
        if len(data)>30_000_000:
            raise ValueError('Source image byte budget exceeded')
        source_sha=hashlib.sha256(data).hexdigest()
        with Image.open(io.BytesIO(data)) as im:
            if im.width*im.height>40_000_000:
                raise ValueError('Source pixel budget exceeded')
            turns=SOURCE_CCW_TURNS.get(idx,0)
            if turns:
                im=im.rotate(90*turns,expand=True)
            x0,y0,x1,y1=bounds
            crop=im.convert('RGB').crop((max(0,x0),max(0,y0),min(im.width,x1),min(im.height,y1)))
            path=output/f'gnhk-line-{idx:03}.png'
            crop.save(path,compress_level=6)
        cases.append(dict(id=path.stem,image=path.name,sha256=hashlib.sha256(path.read_bytes()).hexdigest(),
            source_sha256=source_sha,source_row=idx,source_line=line,source_ccw_turns=SOURCE_CCW_TURNS.get(idx,0),source_revision=REVISION,source_family=row['filename'],
            text=text,content='handwritten',mode='single-line',domain='handwriting',language='en',dpi=150,
            rights_basis='GNHK CC BY 4.0',verification={'status':'publisher-annotated','reviewer':None}))
        if len(cases)==2:
            return cases
    raise ValueError(f'Fewer than two eligible disjoint lines at offset {offset}')


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--output',type=Path,required=True)
    a=p.parse_args();a.output.mkdir(parents=True,exist_ok=True)
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
        cases=[c for group in pool.map(lambda offset:prepare(offset,a.output),OFFSETS) for c in group]
    frozen_path=Path(__file__).with_name('gnhk_line_hashes.json')
    actual={c['id']:{'source_sha256':c['source_sha256'],'sha256':c['sha256'],'source_line':c['source_line'],'source_ccw_turns':c['source_ccw_turns']} for c in cases}
    if frozen_path.exists() and json.loads(frozen_path.read_text())['images']!=actual:
        raise ValueError('Frozen line crop/source bytes changed; do not reuse previous results')
    (a.output/'manifest.json').write_text(json.dumps({'dataset':'GNHK disjoint single-line diagnostic subset',
        'source':SOURCE,'source_revision':REVISION,'cases':cases},indent=2)+'\n',encoding='utf-8')
    (a.output/'hashes.json').write_text(json.dumps({'source_revision':REVISION,'images':actual},indent=2)+'\n',encoding='utf-8')
    print(f'Prepared {len(cases)} disjoint oracle line crops; no independent accuracy claim.')


if __name__=='__main__':
    main()
