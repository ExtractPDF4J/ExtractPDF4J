"""Phase 4 paired dev/independent validation diagnostics. No frozen access.
The Phase 1–3 metrics and matching rules remain unmodified. Supplementary
metrics distinguish source-supported fields, verified associations and
independently annotated reconciliation outcomes from mere OCR confidence."""
import argparse
from collections import Counter
from decimal import Decimal, InvalidOperation
import json
from pathlib import Path
import sys
from audit_evidence import audit
from evaluate import maximum_matching, matches_value, metric, normalize, box_valid
from evaluate_completion import run

KEYS = ("field_truth field_pred field_match association_truth association_pred association_match "
        "classification_truth classification_match page_type_truth page_type_match "
        "reconcile_truth reconcile_pred reconcile_match derived_checked derived_invalid "
        "assertions unresolved transaction_truth transaction_match "
        "support_low_pred support_low_match support_mid_pred support_mid_match support_high_pred support_high_match").split()

def validate(case):
    for t in case.get("reconciliation_truth", []):
        if (t["page"] < 1 or t["operation"] not in {"SUM","SUBTRACT","MULTIPLY","ADD_SUBTRACT","IDENTITY"}
                or t["status"] not in {"RECONCILED","MISMATCH","INSUFFICIENT_EVIDENCE","NOT_APPLICABLE"}
                or not isinstance(t["target_role"],str) or not isinstance(t["target_text"],str)
                or not box_valid(t["target_box"])):
            raise ValueError("Invalid reconciliation truth")
        if t["status"] in {"RECONCILED","MISMATCH"}:
            if not Decimal(t["derived"]).is_finite() or not isinstance(t["currency"],str):
                raise ValueError("Invalid derived truth")
    for t in case.get("association_truth",[]):
        if t["page"]<1 or not box_valid(t["label_box"]) or not box_valid(t["value_box"]):
            raise ValueError("Invalid association truth")
    for t in case.get("page_type_truth",[]):
        if t["page"]<1 or not isinstance(t["type"],str):raise ValueError("Invalid page type")

def failure(case):
    counts=Counter(dict.fromkeys(KEYS,0))
    counts.update(field_truth=len(case["fields"]),association_truth=len(case.get("association_truth",[])),
                  classification_truth=1,page_type_truth=len(case.get("page_type_truth",[])),
                  reconcile_truth=len(case.get("reconciliation_truth",[])),
                  transaction_truth=sum(r["kind"]=="BANK_TRANSACTION" for r in case["records"]))
    return dict(counts)

def claim(v):
    return {"page":v["page"],"_page":v["page"],"text":v["observedText"],"sourceBox":v["sourceBox"],"_evidence":"ok"}

def supported(case,doc,v):
    if v["state"]!="OBSERVED":return False
    # Same independent audit used by Phase 2, with only this assertion present.
    t={**doc,"fields":[{"page":v["page"],"assertion":v}],"cells":[],"records":[]}
    return audit(case,t)["unsupported_values"]==0

def valid_derived(case,doc,c,claims):
    try:
        d=c["derived"]
        if d is None:return c["status"] in {"INSUFFICIENT_EVIDENCE","NOT_APPLICABLE"} and c["difference"] is None
        if d["state"]!="DERIVED" or c["target"] is None:return False
        operands=d["inputs"];target=c["target"]
        vals=[];codes=set();refs=[]
        if operands!=c["inputs"] or not operands:return False
        for i in operands+[target]:
            v=i["assertion"];n=v["normalized"]
            if claims.get(i["claimId"])!=v or not supported(case,doc,v):return False
            refs.extend(v["evidenceRefs"])
            if n["type"]=="CURRENCY_CODE":
                codes.add(n["value"]);continue
            if n["type"] not in {"DECIMAL","MONEY"}:return False
            if n["currency"]:codes.add(n["currency"])
            if i is not target:vals.append((i["role"],Decimal(n["value"])))
        if len(refs)!=len(set(refs)) or len(codes)!=1 or d["currency"] not in codes:return False
        if set(d["evidenceRefs"])!={r for i in operands for r in i["assertion"]["evidenceRefs"]}:return False
        nums=[n for _,n in vals]
        op=c["operation"]
        if op=="SUM":amount=sum(nums)
        elif op=="SUBTRACT" and len(nums)==2:amount=nums[0]-nums[1]
        elif op=="MULTIPLY" and len(nums)==2:amount=nums[0]*nums[1]
        elif op=="IDENTITY" and len(nums)==1:amount=nums[0]
        elif op=="ADD_SUBTRACT":amount=sum(-n if r=="discount" else n for r,n in vals)
        else:return False
        delta=Decimal(target["assertion"]["normalized"]["value"])-amount
        return amount==Decimal(d["value"]) and delta==Decimal(c["difference"]) and c["status"]==("RECONCILED" if delta==0 else "MISMATCH")
    except (KeyError,ValueError,TypeError,InvalidOperation,IndexError):return False

def score(case,doc):
    from evaluate import same_region
    ct=Counter(failure(case))
    sem=doc.get("semantic",{})
    fields=[f for f in doc["fields"] if f["assertion"]["state"]=="OBSERVED"]
    grounded=[supported(case,doc,f["assertion"]) for f in fields]
    ids={f["id"]:i for i,f in enumerate(fields)}
    matches=maximum_matching(list(enumerate(fields)),case["fields"],lambda a,b:
        grounded[a[0]] and a[1]["key"]==b["key"] and matches_value(claim(a[1]["assertion"]),b,True))
    ct.update(field_pred=len(fields),field_match=len(matches),classification_match=int(doc["documentType"]==case["document_type"]))
    all_values=[f["assertion"] for f in doc["fields"]+doc["cells"]]+[v for r in doc["records"] for v in r["values"].values()]
    ct.update(assertions=len(all_values),unresolved=sum(v["state"]=="UNRESOLVED" for v in all_values))
    associations=[a for a in sem.get("associations",[]) if a["verified"] and a["claimId"] in ids]
    # Association truth is exhaustively annotated on opted-in cases only.
    if "association_truth" in case:
        evidence={e["id"]:e for e in doc["evidence"]}
        def assoc(a,t):
            f=fields[ids[a["claimId"]]];v=f["assertion"]
            return grounded[ids[a["claimId"]]] and f["key"]==t["key"] and v["page"]==t["page"] and same_region(v["sourceBox"],t["value_box"]) and bool(a["labelEvidence"]) and all(
                r in evidence and evidence[r]["page"]==t["page"] and same_region(evidence[r]["sourceBox"],t["label_box"]) for r in a["labelEvidence"])
        ct.update(association_pred=len(associations),association_match=len(maximum_matching(associations,case["association_truth"],assoc)))
    matched_indexes={i for i,j in matches}
    for a in associations:
        s=a["heuristicSupport"];bucket="low" if s<60 else "mid" if s<80 else "high"
        ct["support_"+bucket+"_pred"]+=1
        ct["support_"+bucket+"_match"]+=ids[a["claimId"]] in matched_indexes
    ct["page_type_match"]=len(maximum_matching(sem.get("contexts",[]),case.get("page_type_truth",[]),
        lambda a,b:a["page"]==b["page"] and a["semanticType"]==b["type"]))
    claims={f["id"]:f["assertion"] for f in doc["fields"]}
    for r in doc["records"]:
        for role,v in r["values"].items():claims[r["id"]+"/value/"+role]=v
    checks=sem.get("reconciliations",[])
    valid=[valid_derived(case,doc,c,claims) for c in checks]
    ct["derived_checked"]=sum(c["derived"] is not None for c in checks)
    ct["derived_invalid"]=sum(not ok for ok in valid)
    if "reconciliation_truth" in case:
        def check(a,b):
            i,c=a;t=c["target"];d=c["derived"]
            if not valid[i] or not t or c["page"]!=b["page"] or c["operation"]!=b["operation"] or t["role"]!=b["target_role"] or c["status"]!=b["status"]:return False
            v=t["assertion"]
            if v["state"]!="OBSERVED" or normalize(v["observedText"])!=normalize(b["target_text"]) or not same_region(v["sourceBox"],b["target_box"]):return False
            return d is None if "derived" not in b else d is not None and Decimal(d["value"])==Decimal(b["derived"]) and d["currency"]==b["currency"]
        ct.update(reconcile_pred=len(checks),reconcile_match=len(maximum_matching(list(enumerate(checks)),case["reconciliation_truth"],check)))
    # Existing unchanged strict record metric, restricted only for this additional domain diagnostic.
    tx={**case,"records":[r for r in case["records"] if r["kind"]=="BANK_TRANSACTION"]}
    td={**doc,"records":[r for r in doc["records"] if r["kind"]=="BANK_TRANSACTION"],"fields":[],"cells":[]}
    ct["transaction_match"]=audit(tx,td)["grounded_complete_records"]
    return dict(ct)

def summary(cases):
    rows=[c["semantic"] for c in cases];total={k:sum(r[k] for r in rows) for k in KEYS}
    out={"counts":total}
    for name,k,p,t in (("fields","field_match","field_pred","field_truth"),("associations","association_match","association_pred","association_truth"),("reconciliation","reconcile_match","reconcile_pred","reconcile_truth")):
        out[name]={"precision":metric(rows,k,p),"recall":metric(rows,k,t)}
    for name,k,n in (("classification_accuracy","classification_match","classification_truth"),("page_type_accuracy","page_type_match","page_type_truth"),("transaction_completeness","transaction_match","transaction_truth"),("unresolved_rate","unresolved","assertions")):
        out[name]=metric(rows,k,n)
    out["heuristic_support_reliability"]={b:metric(rows,"support_"+b+"_match","support_"+b+"_pred") for b in ("low","mid","high")}
    return out

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("--manifest-sha",required=True)
    p.add_argument("--split",choices=["dev","validation"],default="dev")
    p.add_argument("--exclusion-catalog",type=Path);p.add_argument("--output",type=Path,required=True)
    p.add_argument("--timeout",type=float,default=120);p.add_argument("--java",default="java")
    for mode in ("baseline","candidate"):
        p.add_argument("--"+mode+"-cp",required=True);p.add_argument("--"+mode+"-revision",required=True)
    a=p.parse_args()
    if not 1<=a.timeout<=600:p.error("Timeout must be within 1–600 seconds")
    if a.split=="validation" and not a.exclusion_catalog:p.error("Validation requires exclusion catalog")
    if a.baseline_cp==a.candidate_cp or a.baseline_revision==a.candidate_revision:p.error("Distinct revisions required")
    cmds={k:[a.java,"-Xmx1024m","-cp",getattr(a,k+"_cp"),probe] for k,probe in
          (("baseline","DocumentIntelligenceSpatialProbe"),("candidate","DocumentIntelligenceSemanticProbe"))}
    r=run(a.manifest,a.manifest_sha,a.split,json.loads(a.exclusion_catalog.read_text()) if a.exclusion_catalog else None,
          cmds,{k:getattr(a,k+"_revision") for k in cmds},a.timeout,sys.modules[__name__])
    a.output.write_text(json.dumps(r,indent=2)+"\n")
    print(json.dumps({k:{"strict":v["strict"]["counts"],"structural":v["structural"]["counts"],"semantic":v["semantic"]["counts"]} for k,v in r["modes"].items()}))
