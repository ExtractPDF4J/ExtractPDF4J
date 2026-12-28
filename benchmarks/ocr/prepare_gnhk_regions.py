#!/usr/bin/env python3
"""Local GNHK train/test region diagnostics. CC BY 4.0; no images/text are redistributed.

Uses publisher H/P labels and annotated word/line boxes; not page detection.
Training uses the publisher train split exclusively, testing the test split.
Source filenames, revision, crop hash and source hash are frozen.
"""
import argparse,concurrent.futures,hashlib,io,json,math
from pathlib import Path
from urllib.parse import urlparse
from urllib.request import urlopen
from collections import defaultdict
from prepare_gnhk_test import SOURCE,REVISION

def get(url,limit=30_000_000):
    with urlopen(url,timeout=90) as response:
        data=response.read(limit+1)
    if len(data)>limit:raise ValueError('Byte limit')
    return data
def bounds(words):
    pts=[(w['polygon'][f'x{k}'],w['polygon'][f'y{k}']) for w in words for k in range(4)]
    x,y=min(p[0] for p in pts),min(p[1] for p in pts)
    r,b=max(p[0] for p in pts),max(p[1] for p in pts)
    return (x,y,r,b)
def crops(annotations,size):
    w,h=size;groups=defaultdict(list)
    for a in annotations:
        if a.get('type') in ('H','P') and a.get('text','').strip() and not a['text'].startswith('%'):
            groups[a['line_idx']].append(a)
    candidates=[]
    for line,words in sorted(groups.items()):
        ordered=sorted(words,key=lambda a:bounds([a])[0])
        for label in ('H','P'):
            same=[a for a in ordered if a['type']==label]
            # Avoid combining interrupted labels. Use full line only when homogeneous.
            if len(same)==len(ordered) and len(same)>=2:candidates.append((label,line,'line',same))
            candidates.extend((label,line,f'word-{i}',[a]) for i,a in enumerate(same[:2]))
    out=[]
    for label,line,kind,words in candidates:
        x,y,r,b=bounds(words)
        if x<0 or y<0 or r>w or b>h or b-y<10 or r-x<10 or (r-x)/(b-y)<.65 or (r-x)/(b-y)>25:continue
        # Reject highly skewed/lateral annotations instead of guessing orientation.
        if any(abs(a['polygon']['y1']-a['polygon']['y0'])>max(5,(b-y)*.55) for a in words):continue
        pad=max(2,round((b-y)*.06))
        out.append((label,line,kind,(max(0,math.floor(x-pad)),max(0,math.floor(y-pad)),min(w,math.ceil(r+pad)),min(h,math.ceil(b+pad)))))
    return out
def fetch_group(split,offset,count,out):
    from PIL import Image,ImageStat
    url=f'https://datasets-server.huggingface.co/rows?dataset=radhakrishnadeshpande%2Fgnhk-pagelevel&config=default&split={split}&offset={offset}&length={count}'
    cases=[]
    for item in json.loads(get(url))['rows']:
        row=item['row'];idx=item['row_idx'];src=row['image']['src'];p=urlparse(src)
        if p.scheme!='https' or p.hostname!='datasets-server.huggingface.co' or REVISION not in p.path:raise ValueError('Revision mismatch')
        annotations=json.loads(row['annotations'])
        data=get(src);source_sha=hashlib.sha256(data).hexdigest()
        with Image.open(io.BytesIO(data)) as im:
            if im.width*im.height>40_000_000:continue
            # Only annotations compatible with the stored raster. Rotated cases
            # are excluded, not silently corrected with expected text.
            all_box=bounds(annotations)
            if all_box[2]>im.width or all_box[3]>im.height:continue
            used=defaultdict(int)
            for label,line,kind,box in crops(annotations,im.size):
                if used[label]>=8:continue
                crop=im.crop(box).convert('RGB')
                # Blank crops are not eligible photographic text regions.
                if ImageStat.Stat(crop.convert('L')).stddev[0]<9:continue
                name=f'{split}-{idx}-{label}-{used[label]}.png';crop.save(out/name)
                cases.append({'split':split,'id':name,'image':name,'sha256':hashlib.sha256((out/name).read_bytes()).hexdigest(),
                    'source_family':row['filename'],'source_sha256':source_sha,'source_revision':REVISION,'source_row':idx,'source_line':line,'crop_kind':kind,
                    'label':'HANDWRITING' if label=='H' else 'PRINTED'})
                used[label]+=1
    return cases
def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--output',type=Path,required=True)
    p.add_argument('--train-pages',type=int,default=40);p.add_argument('--test-pages',type=int,default=24)
    a=p.parse_args()
    if not 5<=a.train_pages<=515 or not 5<=a.test_pages<=172:p.error('Invalid page range')
    a.output.mkdir(parents=True,exist_ok=True)
    groups=[(s,offset,min(4,n-offset),a.output) for s,n in [('train',a.train_pages),('test',a.test_pages)] for offset in range(0,n,4)]
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
        cases=[c for batch in pool.map(lambda args:fetch_group(*args),groups) for c in batch]
    seen={}
    for c in cases:
        if c['source_family'] in seen and seen[c['source_family']]!=c['split']:raise ValueError('Source family leakage')
        seen[c['source_family']]=c['split']
    manifest={'dataset':SOURCE,'revision':REVISION,'license':'CC BY 4.0 GoodNotes GNHK, Lee, Chung & Lee, ICDAR 2021','cases':cases}
    (a.output/'manifest.json').write_text(json.dumps(manifest,indent=2)+'\n')
    # Deliberately minimal metadata for the native Java training harness.
    (a.output/'regions.tsv').write_text(''.join(f"{c['split']}\t{c['source_family']}\t{c['label']}\t{c['image']}\t{c['sha256']}\n" for c in cases))
    print('Prepared',len(cases),'source-disjoint annotated crops from',len(seen),'pages')
if __name__=='__main__':main()
