"""Reproducible developer-only fit/evaluation using exact annotated outcomes.
Family split is fixed by SHA256, never selected by score. Independent validation
must use a separately labelled calibration corpus and a disjoint assessment set.
No threshold changes, unlabelled axes remain explicitly unavailable."""
import argparse,collections,hashlib,json,math
from pathlib import Path
DIMENSIONS=("OCR_RECOGNITION","SPATIAL_RECONSTRUCTION","ENTITY_CLASSIFICATION","LABEL_VALUE_ASSOCIATION",
            "RECORD_COMPLETENESS","CROSS_PAGE_RELATIONSHIP","SEMANTIC_INTERPRETATION")
def stratum(x):return x["dimension"],x["support"],-1 if x["raw"] is None else min(4,int(x["raw"]/20))
def holdout(family):return hashlib.sha256(family.encode()).digest()[0]%3==0
def fit(rows):
    groups=collections.defaultdict(list)
    for family,x in rows:groups[stratum(x)].append((family,x["correct"]))
    return {k:{"n":len(v),"correct":sum(x for _,x in v),"probability":(sum(x for _,x in v)+1)/(len(v)+2),
               "families":len({f for f,_ in v})}
            for k,v in groups.items() if len(v)>=10 and len({f for f,_ in v})>=2}
def evaluate(rows,model):
    matched=[(x,model[stratum(x)]["probability"]) for _,x in rows if stratum(x) in model]
    n=len(matched);bins=collections.defaultdict(list)
    for x,p in matched:bins[min(9,int(p*10))].append((int(x["correct"]),p))
    raw=[(x,float(x["raw"])/100) for x,_ in matched if x["raw"] is not None]
    b=lambda v:sum((p-int(x["correct"]))**2 for x,p in v)/len(v) if v else None
    return {"labelled":len(rows),"covered":n,"families":len({f for f,_ in rows}),"coverage":n/len(rows) if rows else None,
            "brier":b(matched),"raw_brier_same_score_available":[b(raw),len(raw)],
            "ece":sum(abs(sum(y-p for y,p in vs)) for vs in bins.values())/n if n else None,
            "calibrated_brier_score_available":b([(x,p) for x,p in matched if x["raw"] is not None])}
def run(pairs):
    rows=[]
    for manifest,report in pairs:
        m=json.loads(Path(manifest).read_text());r=json.loads(Path(report).read_text())
        if m["split"]!="dev" or r["split"]!="dev" or hashlib.sha256(Path(manifest).read_bytes()).hexdigest()!=r["manifest_sha256"]:raise ValueError("Only hash-matched dev reports")
        families={c["id"]:c["family_id"] for c in m["cases"]}
        for c in r["modes"]["candidate"]["cases"]:
            rows.extend((families[c["case"]],x) for x in c["semantic"].get("calibration_samples",[]))
    train=[(f,x) for f,x in rows if not holdout(f)];test=[(f,x) for f,x in rows if holdout(f)]
    if set(f for f,_ in train)&set(f for f,_ in test):raise ValueError("Family leakage")
    model=fit(train);result={"split":"dev","acceptance_candidate":False,"fit_families":len({f for f,_ in train}),"assessment_families":len({f for f,_ in test}),
        "model":[{"dimension":k[0],"support":k[1],"score_band":k[2],**v} for k,v in sorted(model.items())],"dimensions":{}}
    for d in DIMENSIONS:
        v=evaluate([(f,x) for f,x in test if x["dimension"]==d],model)
        # A calibration claim requires representative labelled coverage, not
        # success on an empty or tiny bin. Never hide a failed dimension.
        v["gate_passed"]=v["labelled"]>=20 and v["families"]>=2 and (v["coverage"] or 0)>=.95 and v["ece"] is not None and v["ece"]<=.05 and (
            v["raw_brier_same_score_available"][0] is None or v["calibrated_brier_score_available"]<=v["raw_brier_same_score_available"][0]+1e-12)
        result["dimensions"][d]=v
    return result
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--pair",nargs=2,action="append",required=True);p.add_argument("--output",type=Path,required=True)
    a=p.parse_args();r=run(a.pair);a.output.write_text(json.dumps(r,indent=2)+"\n");print(json.dumps(r["dimensions"],indent=2))
