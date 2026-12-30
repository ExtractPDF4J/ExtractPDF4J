"""Score observed descriptions and amounts without silently omitting failed inputs."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path

def normal(value):
    return " ".join(value.casefold().split())

def score(manifest, results):
    cases=json.loads(manifest.read_text())
    total=Counter()
    details=[]
    for c in cases:
        source=manifest.parent/c["file"]
        if hashlib.sha256(source.read_bytes()).hexdigest()!=c["sha256"]:
            raise ValueError("Input changed: "+c["id"])
        gold=[(normal(x["description"]),normal(x["amount"])) for x in c["expected_records"]]
        path=results/(c["file"]+".json")
        doc=json.loads(path.read_text()) if path.exists() else {"pages":[],"documentType":"NO_OUTPUT"}
        observed=[]
        for page in doc["pages"]:
            for record in page.get("records",[]):
                if record["kind"] not in {"RECEIPT_LINE","INVOICE_LINE"}:
                    continue
                values=record["values"]
                observed.append((normal(values.get("description",values.get("item",{})).get("text","")),
                                 normal(values.get("amount",{}).get("text",""))))
        correct=sum((Counter(gold)&Counter(observed)).values())
        total.update(expected=len(gold),predicted=len(observed),correct=correct)
        details.append(dict(case=c["id"],document_type=doc["documentType"],expected=gold,
                            observed=observed,matched=correct,exact=Counter(gold)==Counter(observed)))
    precision=total["correct"]/total["predicted"] if total["predicted"] else 0
    recall=total["correct"]/total["expected"] if total["expected"] else 0
    return dict(counts=dict(total),precision=precision,recall=recall,
                f1=2*precision*recall/(precision+recall) if precision+recall else 0,
                cases=details)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path)
    p.add_argument("results",type=Path)
    p.add_argument("--output",type=Path)
    a=p.parse_args()
    payload=json.dumps(score(a.manifest,a.results),indent=2)+"\n"
    if a.output:a.output.write_text(payload)
    print(payload,end="")
