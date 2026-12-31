"""Candidate-only calibration collection on synthetic dev corpus.
Family shards run exactly the existing strict and semantic evaluators,
then reassemble reports without dropping cases or changing denominators."""
import argparse,json,hashlib,tempfile
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
from evaluate import load_manifest
from evaluate_completion import run,full_summary
import evaluate_semantic

def collect(manifest,sha,cmd,revision,workers):
    m,committed=load_manifest(manifest,"dev",sha)
    def worker(cases):
        with tempfile.NamedTemporaryFile(dir=manifest.resolve().parent,suffix=".json",delete=False) as f:
            shard=Path(f.name);data=json.dumps({**m,"cases":cases}).encode();f.write(data)
        try:
            r=run(shard,hashlib.sha256(data).hexdigest(),"dev",None,{"candidate":cmd},{"candidate":revision},300,evaluate_semantic)
            return r["modes"]["candidate"]["cases"]
        finally:shard.unlink(missing_ok=True)
    shards=[m["cases"][i::workers] for i in range(workers) if m["cases"][i::workers]]
    with ThreadPoolExecutor(max_workers=workers) as pool:rows=[c for batch in pool.map(worker,shards) for c in batch]
    if len(rows)!=len(m["cases"]) or {c["case"] for c in rows}!={c["id"] for c in m["cases"]}:raise ValueError("Lost calibration cases")
    return {"split":"dev","manifest_sha256":committed,"acceptance_candidate":False,"documents":len(rows),
            "revisions":{"candidate":revision},"modes":{"candidate":{**full_summary(rows),"semantic":evaluate_semantic.summary(rows),"cases":rows}}}
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("manifest",type=Path);p.add_argument("--manifest-sha",required=True)
    p.add_argument("--java",default="java");p.add_argument("--cp",required=True);p.add_argument("--revision",required=True);p.add_argument("--output",type=Path,required=True);p.add_argument("--workers",type=int,default=3)
    a=p.parse_args();r=collect(a.manifest,a.manifest_sha,[a.java,"-Xmx1024m","-cp",a.cp,"DocumentIntelligenceSemanticProbe"],a.revision,max(1,min(a.workers,6)))
    a.output.write_text(json.dumps(r,indent=2)+"\n")
