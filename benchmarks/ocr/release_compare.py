#!/usr/bin/env python3
"""Strict paired, stratified release comparison. No competitor result is invented."""
import argparse
import json
import random
from collections import Counter
from pathlib import Path
from benchmark import canonical,distance,evaluate,load_manifest

DOMAINS=("identity","medical_receipt","medical_record","insurance","financial","legal_tax_utility","other_form")
def corpus_gaps(manifest):
    cases=manifest["cases"];gaps=[]
    domain_counts=Counter(c.get("domain") for c in cases)
    if len(cases)<70:gaps.append("At least 70 held-out pages are required")
    for domain in DOMAINS:
        if domain_counts[domain]<10:gaps.append("Fewer than 10 pages: "+domain)
    families=Counter(c.get("source_family") for c in cases)
    if len(families)-int(None in families)<15 or max(families.values(),default=0)>max(10,len(cases)*.15):
        gaps.append("Insufficient independent source/template diversity")
    if sum(c.get("content")=="handwritten" for c in cases)<10:gaps.append("Fewer than 10 handwritten pages")
    if sum(c.get("content")=="mixed" for c in cases)<10:gaps.append("Fewer than 10 mixed pages")
    if sum(c.get("quality") in ("degraded","photo") for c in cases)<15:gaps.append("Fewer than 15 degraded/photo pages")
    if len({c.get("language") for c in cases if c.get("language")})<3:gaps.append("Fewer than 3 languages")
    if any(c.get("split")!="holdout" or not c.get("source_family") or not c.get("rights_basis") or not c.get("language") or c.get("domain") not in DOMAINS for c in cases):
        gaps.append("Missing held-out domain/family/language/rights metadata")
    if any(c.get("verification",{}).get("status")!="human-verified" or not c.get("verification",{}).get("reviewer") or not c.get("verification",{}).get("independent_of_engine_outputs") for c in cases):
        gaps.append("Independent ground-truth review not attested")
    if len({c["sha256"] for c in cases})!=len(cases):gaps.append("Duplicate page hashes")
    return gaps

def paired_delta(cases,left,right,samples=2000):
    # Bootstrap entire documents, not correlated character/word observations.
    rows=[]
    for c in cases:
        gold=canonical(c["text"])
        a=canonical(left[c["id"]]["text"]);b=canonical(right[c["id"]]["text"])
        rows.append((distance(gold,a)-distance(gold,b),max(1,len(gold))))
    delta=sum(x for x,_ in rows)/sum(n for _,n in rows)
    rng=random.Random(7319);draws=[]
    for _ in range(samples):
        sampled=rng.choices(rows,k=len(rows))
        draws.append(sum(x for x,_ in sampled)/sum(n for _,n in sampled))
    draws.sort()
    return {"cer_delta_extractpdf4j_minus_abbyy":delta,"bootstrap_document_ci95":[draws[int(samples*.025)],draws[min(samples-1,int(samples*.975))]]}

def distinguish_measured_structures(cases, engines, metrics):
    """Absent competitor export is not an OCR failure. Explicit empty observations are."""
    layout_cases=[c for c in cases if "layout" in c]
    field_cases=[c for c in cases if c.get("rows")]
    for engine, payload in engines.items():
        report=metrics[engine]
        if not payload or report.get("status")!="measured":continue
        docs=payload.get("documents",{})
        layout_exports=sum("layout" in docs.get(c["id"],{}) for c in layout_cases)
        field_exports=sum("fields" in docs.get(c["id"],{}) for c in field_cases)
        report["structured_coverage"]={
            "layout_cases":len(layout_cases),"actual_layout_exports":layout_exports,
            "field_cases":len(field_cases),"actual_field_exports":field_exports}
        if layout_cases and layout_exports!=len(layout_cases):
            report["layout"]=None
            report["layout_status"]="not-measured: structured exports incomplete"
        elif layout_cases:report["layout_status"]="measured"
        if field_cases and field_exports!=len(field_cases):
            for key in ("field_exact_accuracy","row_exact_accuracy","accepted_field_accuracy","accepted_field_coverage"):
                report[key]=None
            report["field_status"]="not-measured: structured exports incomplete"
        elif field_cases:report["field_status"]="measured"

def compare(manifest,engines):
    report=evaluate(manifest,engines,include_content=True)
    gaps=corpus_gaps(manifest);cases=manifest["cases"]
    distinguish_measured_structures(cases,engines,report["engines"])
    for content, metrics in report["by_content"].items():
        distinguish_measured_structures([c for c in cases if c.get("content","unspecified")==content],engines,metrics)
    for name in ("extractpdf4j","abbyy"):
        e=engines.get(name)
        if not e or set(e.get("documents",{}))!={c["id"] for c in cases}:
            gaps.append(name+": actual paired output incomplete")
        elif not e.get("settings") or not e.get("hardware"):gaps.append(name+": run provenance incomplete")
    abbyy=engines.get("abbyy")
    if abbyy and not abbyy.get("provenance",{}).get("input_hash_attested"):
        gaps.append("ABBYY operator-recorded input/export hashes not supplied")
    report["release_acceptance"]={"status":"blocked" if gaps else "paired-text-evaluation-ready","gaps":gaps,
                                  "note":"Text readiness is not financial/clinical safety, semantic/table parity or a superiority claim"}
    report["per_domain"]={}
    if all(engines.get(n) and set(engines[n]["documents"])=={c["id"] for c in cases} for n in ("extractpdf4j","abbyy")):
        for domain in DOMAINS:
            subset=[c for c in cases if c.get("domain")==domain]
            if subset:
                report["per_domain"][domain]=paired_delta(subset,engines["extractpdf4j"]["documents"],engines["abbyy"]["documents"])
    return report

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("--extractpdf4j",type=Path)
    p.add_argument("--abbyy",type=Path);p.add_argument("--output",type=Path,required=True)
    p.add_argument("--allow-unverified",action="store_true")
    a=p.parse_args();m=load_manifest(a.manifest,a.allow_unverified)
    engines={n:json.loads(path.read_text()) if path else None for n,path in [("extractpdf4j",a.extractpdf4j),("abbyy",a.abbyy)]}
    r=compare(m,engines);a.output.write_text(json.dumps(r,indent=2)+"\n")
    print(json.dumps(r["release_acceptance"],indent=2))
    if r["release_acceptance"]["status"]=="blocked":raise SystemExit(2)
if __name__=="__main__":main()
