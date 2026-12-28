#!/usr/bin/env python3
"""Run paired actual Java parser arms using a locally compiled IntelligentModelBenchmark."""
import argparse,json,subprocess,time
from pathlib import Path
from benchmark import load_manifest
from run_unified import extract_layout

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('manifest',type=Path);p.add_argument('--arm',choices=['geometric','neural'],required=True)
    p.add_argument('--output',type=Path,required=True);p.add_argument('--command',nargs=argparse.REMAINDER,required=True)
    a=p.parse_args();m=load_manifest(a.manifest,True);documents={}
    import tempfile
    for c in m['cases']:
        with tempfile.TemporaryDirectory() as tmp:
            out=Path(tmp)/'document.json';started=time.monotonic()
            try:
                subprocess.run([*a.command,str(a.manifest.parent/c['image']),str(c['dpi']),a.arm,str(out)],timeout=240,check=True)
                doc=json.loads(out.read_text())
                result={'input_sha256':c['sha256'],'mode':'full-page','text':doc['text'],'runtime_seconds':time.monotonic()-started,'document_type':doc['documentType']}
                result['layout']=extract_layout(doc,c)
                fields={}
                for key,selector in c.get('field_selectors',{}).items():
                    cand=[f for page in doc['pages'] for f in page['fields'] if f['key']==selector['key']]
                    if cand:fields[key]={'text':cand[0]['value'],'accepted':not cand[0]['requiresReview']}
                result['fields']=fields;documents[c['id']]=result
                print(c['id'],'observed',flush=True)
            except (OSError,ValueError,subprocess.SubprocessError) as ex:
                print(c['id'],'failed',type(ex).__name__,flush=True)
    a.output.write_text(json.dumps({'engine':'extractpdf4j-'+a.arm,'version':'development','settings':{'psm':3,'input':'original image','arm':a.arm},'documents':documents},indent=2)+'\n')
if __name__=='__main__':main()
