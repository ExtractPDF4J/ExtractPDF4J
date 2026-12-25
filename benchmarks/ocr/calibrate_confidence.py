#!/usr/bin/env python3
"""Fit empirical score buckets from independently reviewed, deidentified field observations.

Input CSV columns: document_id,split,score,correct,verification.
split is 'fit' or 'holdout', correct is 0/1, verification is 'human-verified'.
Use observations from a single engine/version/document domain and WORD-scored
semantic fields only. Missing fields must be measured separately for recall.
No raw document text, patient identifiers or observed values are needed.
"""
import argparse
import csv
import json
from collections import defaultdict
from pathlib import Path

def fit(rows,minimum=30):
    groups=defaultdict(list)
    holdout=[]
    splits={}
    for row in rows:
        document,split=row["document_id"],row["split"]
        if not document or split not in {"fit","holdout"} or row["verification"]!="human-verified":
            raise ValueError("Every observation needs a reviewed, disjoint document and split")
        if document in splits and splits[document]!=split:
            raise ValueError("Document leaks between fitting and holdout sets")
        splits[document]=split
        score=float(row["score"])
        correct=int(row["correct"])
        if not 0<=score<=100 or correct not in {0,1}:
            raise ValueError("Invalid score or correctness label")
        bucket=min(9,int(score//10))
        if split=="fit":groups[bucket].append(correct)
        else:holdout.append((bucket,correct))
    if not groups or not holdout:raise ValueError("Fitting and independent holdout observations required")
    usable={b:(len(v),sum(v)) for b,v in groups.items() if len(v)>=minimum}
    if not usable:raise ValueError("No fitting bucket meets minimum support")
    errors=[(usable[b][1]/usable[b][0]-truth)**2 for b,truth in holdout if b in usable]
    return usable,{"holdout_observations":len(holdout),"holdout_estimates":len(errors),
                   "holdout_brier":sum(errors)/len(errors) if errors else None,
                   "fitting_documents":sum(s=="fit" for s in splits.values()),
                   "holdout_documents":sum(s=="holdout" for s in splits.values())}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("input");p.add_argument("--output",required=True)
    p.add_argument("--profile-id",required=True);p.add_argument("--engine",required=True)
    p.add_argument("--engine-version",required=True);p.add_argument("--domain",required=True)
    a=p.parse_args()
    meta=[a.profile_id,a.engine,a.engine_version,a.domain]
    if any(not v.strip() or "," in v or "\n" in v or len(v)>100 for v in meta):p.error("Invalid profile metadata")
    if Path(a.input).resolve()==Path(a.output).resolve():p.error("Output cannot overwrite input")
    with open(a.input,newline="",encoding="utf-8") as source:
        bins,metrics=fit(csv.DictReader(source))
    # Do not create a fitted artifact if no independent observations could be assessed.
    if not metrics["holdout_estimates"]:p.error("No holdout score falls into a supported fitted bin")
    with open(a.output,"x",encoding="utf-8",newline="") as dest:
        dest.write("profile,"+",".join(meta)+"\nlower,upper,samples,correct\n")
        for b,(n,k) in sorted(bins.items()):dest.write(f"{10*b},{101 if b==9 else 10*(b+1)},{n},{k}\n")
    print(json.dumps(metrics))
if __name__=="__main__":main()
