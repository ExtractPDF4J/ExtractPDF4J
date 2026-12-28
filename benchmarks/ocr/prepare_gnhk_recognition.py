#!/usr/bin/env python3
"""Join private GNHK crop manifest to publisher text for disjoint HTR train/holdout.
No recognition labels or images are committed. Uses only frozen crop hashes.
"""
import argparse,concurrent.futures,hashlib,json
from pathlib import Path
from prepare_gnhk_regions import get,bounds
def group(split,offset,n):
    url=f'https://datasets-server.huggingface.co/rows?dataset=radhakrishnadeshpande%2Fgnhk-pagelevel&config=default&split={split}&offset={offset}&length={n}'
    return [(split,r['row_idx'],r['row']) for r in json.loads(get(url))['rows']]
def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('manifest',type=Path);p.add_argument('--output',type=Path,required=True);a=p.parse_args()
    source=json.loads(a.manifest.read_text());cases=[c for c in source['cases'] if c['label']=='HANDWRITING']
    groups=[]
    for split in ('train','test'):
        maximum=max(c['source_row'] for c in cases if c['split']==split)+1
        groups.extend((split,i,min(4,maximum-i)) for i in range(0,maximum,4))
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
        rows={(s,i):r for part in pool.map(lambda args:group(*args),groups) for s,i,r in part}
    result=[]
    for c in cases:
        row=rows[c['split'],c['source_row']]
        if row['filename']!=c['source_family']:raise ValueError('Publisher source mismatch')
        words=sorted([w for w in json.loads(row['annotations']) if w['type']=='H' and w['line_idx']==c['source_line'] and w.get('text','').strip() and not w['text'].startswith('%')],key=lambda w:bounds([w])[0])
        if c['crop_kind']!='line':words=[words[int(c['crop_kind'].split('-')[-1])]]
        text=' '.join(w['text'] for w in words)
        path=a.manifest.parent/c['image']
        if hashlib.sha256(path.read_bytes()).hexdigest()!=c['sha256']:raise ValueError('Crop hash mismatch')
        result.append({**c,'text':text,'image':str(path.resolve())})
    a.output.write_text(json.dumps({'dataset':source['dataset'],'revision':source['revision'],'license':source['license'],'cases':result},indent=2)+'\n')
    print('Prepared',len(result),'handwritten word/line labels')
if __name__=='__main__':main()
