#!/usr/bin/env python3
"""Build private, hash-bound calibration/training records from human-reviewed OCR.
Never changes source OCR, never trains on unreviewed labels, never uploads.
The operator supplies rights, reviewer and source-family split metadata. A
reviewer assertion is not independent certification.
"""
import argparse,base64,csv,hashlib,json,re
from pathlib import Path

def sha_file(path):
    with path.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def read(path):
    if path.stat().st_size>30_000_000:raise ValueError('Review data limit')
    return json.loads(path.read_text(encoding='utf-8'))
def canonical(s):return ' '.join(s.split())
def prepare(manifest,root):
    calibration=[];tagged=[];corrections=[];families={};hashes={};ids=set();meta=None
    for d in manifest['documents']:
        for k in ('document_id','source_family','reviewer','rights_basis','engine','engine_version','domain'):
            if not isinstance(d.get(k),str) or not d[k].strip():raise ValueError('Explicit operator metadata required: '+k)
        docid=d['document_id'];family=d['source_family'];split=d.get('split')
        if docid in ids or split not in ('fit','holdout') or d.get('review_verified') is not True:raise ValueError('Unique reviewed document and fit/holdout required')
        ids.add(docid)
        if family in families and families[family]!=split:raise ValueError('Source family leakage')
        families[family]=split
        source=(root/d['ocr']).resolve();review=(root/d['review']).resolve();h=sha_file(source)
        if h in hashes and hashes[h]!=split:raise ValueError('Identical OCR evidence leaks across splits')
        hashes[h]=split
        base=read(source);rv=read(review)
        if rv.get('reviewSchemaVersion')!=2 or rv.get('sourceSha256')!=h or rv.get('sourceMode')!='OCR' or base.get('mode')!='OCR':
            raise ValueError('Review is not bound to these exact OCR bytes')
        current=(d['engine'],d['engine_version'],d['domain'])
        if meta is None:meta=current
        if current!=meta:raise ValueError('Calibrate one engine/version/domain at a time')
        pages={p['page']:p for p in base['pages']};evidence={p['page']:p for p in base['evidence']['pages']}
        seen=set();labels={}
        for decision in rv['decisions']:
            page=decision['page'];index=decision['fieldIndex'];key=(page,index)
            if key in seen or type(index)!=int or index<0 or page not in pages or index>=len(pages[page]['fields']):raise ValueError('Duplicate or invalid field decision')
            seen.add(key);field=pages[page]['fields'][index];ev=evidence[page]
            if ev['engine']!=d['engine']:raise ValueError('Review engine mismatch')
            tokens=field['tokenIndices']
            if decision['key']!=field['key'] or decision['observedValue']!=field['value'] or decision['tokenIndices']!=tokens:
                raise ValueError('Decision conflicts with original evidence')
            if any(type(i)!=int or i<0 or i>=len(ev['fields']) for i in tokens) or len(set(tokens))!=len(tokens):raise ValueError('Invalid source token reference')
            status=decision['status']
            if status not in ('accepted','rejected','corrected'):raise ValueError('Invalid review status')
            if status=='corrected' and not (isinstance(decision.get('correctedValue'),str) and decision['correctedValue'].strip()):raise ValueError('Correction requires reviewed value')
            score=field['minimumOcrConfidence']
            if tokens and 0<=score<=100 and all(ev['fields'][i]['confidenceScope']=='WORD' for i in tokens):
                calibration.append({'document_id':docid,'split':split,'score':score,'correct':int(status=='accepted' or status=='corrected' and canonical(decision['correctedValue'])==canonical(field['value'])),'verification':'human-verified'})
            if status=='corrected':
                # Corrections are separate targets, NEVER substituted into
                # observed OCR inputs or automatically added to semantic tags.
                corrections.append({'document_id':docid,'source_family':family,'split':split,'source_sha256':h,'page':page,'fieldIndex':index,'key':field['key'],'tokenIndices':tokens,'correctedValue':decision['correctedValue']})
            if status=='accepted' and tokens and re.fullmatch('[a-z][a-z0-9_]{0,60}',field['key']):
                # Only the exact observed source span can be an accepted BIO target.
                if canonical(' '.join(ev['fields'][i]['rawText'] for i in tokens))==canonical(field['value']):
                    for j,i in enumerate(tokens):
                        l=('B-' if j==0 else 'I-')+field['key'];old=labels.setdefault((page,i),l)
                        if old!=l:raise ValueError('Conflicting reviewed token labels')
        # Explicit negative token labels can be supplied from a separate human
        # annotation step. Absence of review/rejected field is NOT a negative.
        for n in d.get('outside_tokens',[]):
            page,i=n['page'],n['index']
            if n.get('human_verified') is not True or page not in evidence or type(i)!=int or not 0<=i<len(evidence[page]['fields']):raise ValueError('Invalid negative annotation')
            if labels.setdefault((page,i),'O')!='O':raise ValueError('Conflicting negative annotation')
        for (page,i),label in sorted(labels.items()):
            tagged.append({'document_id':docid,'source_family':family,'split':split,'source_sha256':h,'page':page,'token':i,'label':label})
    if set(families.values())!={'fit','holdout'}:raise ValueError('Disjoint fitting and holdout required')
    return calibration,tagged,corrections,meta
def emit_training_inputs(manifest,root,output,tags):
    """Require operator-verified pixel-aligned source rasters; never infer alignment."""
    from PIL import Image
    grouped={}
    for t in tags:grouped.setdefault((t['document_id'],t['page']),[]).append(t)
    rows=[]
    for d in manifest['documents']:
        source=(root/d['ocr']).resolve()
        for ev in read(source)['evidence']['pages']:
            annotations=grouped.get((d['document_id'],ev['page']))
            if not annotations:continue
            raster=d.get('rasters',{}).get(str(ev['page']))
            if not raster or raster.get('aligned') is not True:raise ValueError('Verified pixel-aligned raster must be supplied')
            img=(root/raster['image']).resolve()
            if sha_file(img)!=raster.get('sha256'):raise ValueError('Raster hash mismatch')
            with Image.open(img) as im:w,h=im.size
            if w*h>40_000_000 or w<=0 or h<=0 or not 0<ev['dpi']<=1200:raise ValueError('Raster geometry budget')
            norm=lambda v,dim: max(0,min(1000,int(v*ev['dpi']/72/dim*1000+.5)))
            order=list(dict.fromkeys(i for b in sorted(ev['layout']['blocks'],key=lambda b:b['order']) for i in b['tokens']))
            order=list(dict.fromkeys(order+list(range(len(ev['fields'])))))
            if len(order)>2000:raise ValueError('Token budget')
            lines=[]
            for i in order:
                f=ev['fields'][i];t=f['rawText']
                if not t.strip():continue
                if len(t)>256:raise ValueError('Token text budget')
                x,y,bw,bh=f['sourceBox']
                lines.append(f"{i}\t{norm(x,w)}\t{norm(y,h)}\t{norm(x+bw,w)}\t{norm(y+bh,h)}\t"+base64.b64encode(t.encode()).decode())
            idx=len(rows);tokens=(output/f'tokens-{idx}.tsv').resolve();labels=(output/f'labels-{idx}.tsv').resolve()
            tokens.write_text('\n'.join(lines)+'\n',encoding='utf-8');labels.write_text(''.join(f"{t['token']}\t{t['label']}\n" for t in annotations),encoding='utf-8')
            row=[d['split'],d['source_family'],sha_file(source),str(ev['page']),str(img),sha_file(img),str(tokens),sha_file(tokens),str(labels),sha_file(labels)]
            if any(any(c in v for c in '\r\n\t') for v in row):raise ValueError('Unsafe manifest field')
            rows.append('\t'.join(row))
    if not rows:raise ValueError('No reviewed training examples')
    (output/'semantic-training.tsv').write_text('\n'.join(rows)+'\n',encoding='utf-8')
def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('manifest',type=Path);p.add_argument('--output',type=Path,required=True)
    p.add_argument('--emit-semantic-inputs',action='store_true');a=p.parse_args()
    if a.output.exists():p.error('New private output directory required; never overwrite evidence')
    cal,tags,corr,meta=prepare(read(a.manifest),a.manifest.parent)
    a.output.mkdir(parents=True,mode=0o700)
    with (a.output/'calibration.csv').open('x',encoding='utf-8',newline='') as f:
        w=csv.DictWriter(f,fieldnames=['document_id','split','score','correct','verification']);w.writeheader();w.writerows(cal)
    for name,data in [('semantic-labels.json',tags),('recognition-corrections.json',corr)]:
        (a.output/name).write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    (a.output/'metadata.json').write_text(json.dumps({'engine':meta[0],'engine_version':meta[1],'domain':meta[2],'calibration_rows':len(cal),'semantic_tokens':len(tags),'separate_corrections':len(corr)},indent=2)+'\n')
    if a.emit_semantic_inputs:emit_training_inputs(read(a.manifest),a.manifest.parent,a.output,tags)
    print('Prepared private reviewed records; no automatic retraining or model promotion.')
if __name__=='__main__':main()
