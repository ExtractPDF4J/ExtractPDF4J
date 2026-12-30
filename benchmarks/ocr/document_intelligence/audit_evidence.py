"""Development-only audit of the opt-in evidence projection.
Uses the unchanged v1 independent source verifier and grounded record scorer.
This measures source support, abstentions and complete candidate records;
it does NOT replace the frozen acceptance evaluation or measure semantic
correctness merely by verifying source text.
"""
import argparse
from collections import Counter, defaultdict
from decimal import Decimal, InvalidOperation
from datetime import date
import re
import json
from pathlib import Path
import subprocess
import tempfile
import time
from evaluate import (load_manifest, score_case, aggregate, evidence_status,
                      maximum_matching, matches_record, insert_value, normalize, wilson, DECIMAL)

def utf16_slice(text,start,end):
    raw=text.encode("utf-16-le")
    if type(start)!=int or type(end)!=int or not 0<=start<end<=len(raw)//2:
        raise ValueError("Invalid UTF-16 evidence span")
    return raw[2*start:2*end].decode("utf-16-le")

def normalized_supported(raw,normalized):
    """Independent check that normalization cannot manufacture a new value."""
    text=normalize(raw);kind=normalized["type"];value=normalized["value"];currency=normalized["currency"]
    if not isinstance(value,str):return False
    if kind=="TEXT":return value==text and currency is None
    if kind=="CURRENCY_CODE":return re.fullmatch(r"[A-Z]{3}",text) is not None and value==text and currency is None
    if kind=="ISO_DATE":
        try:return date.fromisoformat(text).isoformat()==text==value and currency is None
        except ValueError:return False
    if kind not in ("MONEY","DECIMAL"):return False
    if kind=="MONEY":
        match=re.fullmatch(r"([A-Z]{3}) (.+)",text)
        if match:code,text=match.groups()
        else:code=None
        if code!=currency:return False
    elif currency is not None:return False
    if not DECIMAL.fullmatch(text) or not re.fullmatch(r"-?[0-9]+(?:\.[0-9]+)?",value):return False
    try:return Decimal(text.replace(",",""))==Decimal(value)
    except InvalidOperation:return False

def audit(case,doc):
    if doc.get("schema")!="extractpdf4j.document-intelligence" or doc.get("schemaVersion")!=1:
        raise ValueError("Unsupported strict schema")
    counts=Counter(documents=1)
    refs={};tokens=defaultdict(list)
    for entry in doc["evidence"]:
        ref=entry["id"];page=entry["page"];i=entry["tokenIndex"]
        if ref!=f'{doc["observationSetId"]}:{page}:{i}' or ref in refs:
            raise ValueError("Invalid or duplicated observation reference")
        refs[ref]=entry
        # Sparse token indices are not silently shifted.
        while len(tokens[page])<=i: tokens[page].append(None)
        tokens[page][i]={**entry,"confidence":entry["rawConfidence"]}
    def assertion(v,page,scope):
        if v["state"]=="UNRESOLVED":
            if v["normalized"] is not None:raise ValueError("Unresolved value asserted")
            counts[f"{scope}_unresolved"]+=1
            counts["absence" if v["reason"]=="ABSENT_VALUE" else "abstention"]+=1
            counts["reason_"+v["reason"]]+=1
            return None
        if v["state"]!="OBSERVED":
            raise ValueError("Unexpected derived value in projection")
        counts[f"{scope}_observed"]+=1
        ids=v["evidenceRefs"];pieces=v["sourcePieces"]
        try:
            if not ids or len(ids)!=len(set(ids)) or [p["ref"] for p in pieces]!=ids or v["page"]!=page:
                raise ValueError("Inconsistent references")
            linked=[refs[x] for x in ids]
            if any(x["page"]!=page for x in linked):raise ValueError("Foreign page")
            text=" ".join(utf16_slice(x["rawText"],p["startInclusive"],p["endExclusive"]) for x,p in zip(linked,pieces))
            if text!=v["observedText"] or not v["normalized"] or not normalized_supported(text,v["normalized"]):
                raise ValueError("Bad source span or unsupported normalization")
            claim={"page":page,"_page":page,"text":text,"observedText":" ".join(x["rawText"] for x in linked),
                   "sourceBox":v["sourceBox"],"tokenIndices":[x["tokenIndex"] for x in linked],
                   "minimumOcrConfidence":v["minimumRawConfidence"],"provenance":v["method"]}
            status=evidence_status(claim,tokens,case["observations"])
        except (KeyError,IndexError,TypeError,ValueError,UnicodeError):
            status="bad_evidence";claim={"page":page,"_page":page,"text":v.get("observedText",""),"sourceBox":v.get("sourceBox")}
        counts["observed_values"]+=1
        if status!="ok":
            counts["unsupported_values"]+=1;counts[f"{scope}_unsupported"]+=1;counts[status]+=1
        if claim is not None:claim["_evidence"]=status
        return claim
    for field in doc["fields"]: assertion(field["assertion"],field["page"],"field")
    for cell in doc["cells"]: assertion(cell["assertion"],cell["page"],"cell")
    records=[]
    for record in doc["records"]:
        counts["candidate_records"]+=1
        complete=bool(record["values"]);values={}
        for key,v in record["values"].items():
            a=assertion(v,record["page"],"record_value")
            if a is None:complete=False
            elif not insert_value(values,key,a):raise ValueError("Duplicate canonical role")
        # The exported complete flag describes candidate roles only, not
        # ground-truth completeness. Invalid evidence cannot earn a match.
        if complete!=record["complete"]:raise ValueError("Inconsistent record completion state")
        if complete:
            counts["complete_records"]+=1
            records.append({"kind":record["kind"],"page":record["page"],"values":values})
        else:counts["incomplete_records"]+=1
    counts["record_truth"]=len(case["records"])
    counts["grounded_complete_records"]=len(maximum_matching(records,case["records"],lambda a,b:matches_record(a,b,True)))
    return counts

def run(manifest_path,expected_sha,command,timeout):
    manifest,sha=load_manifest(manifest_path,"dev",expected_sha)
    root=manifest_path.resolve().parent
    all_counts=Counter();groups=defaultdict(Counter);legacy=[];legacy_groups=defaultdict(list);worst=[]
    start=time.monotonic()
    with tempfile.TemporaryDirectory(prefix="phase2-audit-") as tmp:
        for case in manifest["cases"]:
            a,b=Path(tmp)/"legacy.json",Path(tmp)/"strict.json"
            a.unlink(missing_ok=True);b.unlink(missing_ok=True)
            result=subprocess.run(command+[str(root/case["file"]),str(a),str(b)],stdout=subprocess.DEVNULL,
                                  stderr=subprocess.DEVNULL,timeout=timeout,check=True)
            if a.stat().st_size>64*1024*1024 or b.stat().st_size>64*1024*1024:raise ValueError("Output size limit")
            legacy.append(score_case(case,json.loads(a.read_text())))
            legacy_groups[case["document_type"]].append(legacy[-1])
            counts=audit(case,json.loads(b.read_text()))
            all_counts.update(counts);groups[case["document_type"]].update(counts)
            worst.append({"case":case["id"],"type":case["document_type"],"counts":dict(counts)})
    def metric(k,n):
        return {"matched":k,"denominator":n,"estimate":k/n if n else None,"wilson95_item_level_descriptive":wilson(k,n)}
    def report(counts):
        n=counts["observed_values"];bad=counts["unsupported_values"]
        return {"counts":dict(counts),"source_support":metric(n-bad,n),"record_grounded_precision":metric(counts["grounded_complete_records"],counts["complete_records"]),
                "record_grounded_recall":metric(counts["grounded_complete_records"],counts["record_truth"])}
    return {"split":"dev","manifest_sha256":sha,"documents":len(manifest["cases"]),
            "acceptance_candidate":False,"elapsed_seconds":time.monotonic()-start,
            "legacy":aggregate(legacy),"legacy_per_document_type":{k:aggregate(v) for k,v in legacy_groups.items()},
            "strict":report(all_counts),"per_document_type":{k:report(v) for k,v in groups.items()},
            "cases":sorted(worst,key=lambda c:(-c["counts"].get("unsupported_values",0),-(c["counts"]["record_truth"]-c["counts"]["grounded_complete_records"]),c["case"]))}

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("--manifest-sha",required=True)
    p.add_argument("--output",type=Path,required=True);p.add_argument("--timeout",type=float,default=120)
    p.add_argument("--command",nargs=argparse.REMAINDER,required=True)
    a=p.parse_args();r=run(a.manifest,a.manifest_sha,a.command,a.timeout)
    a.output.write_text(json.dumps(r,indent=2)+"\n")
    print(json.dumps({"documents":r["documents"],"legacy":r["legacy"]["counts"],"strict":r["strict"]["counts"]}))
