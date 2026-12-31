"""Phase 4 paired dev/independent validation diagnostics. No frozen access.
The Phase 1–3 metrics and matching rules remain unmodified. Supplementary
metrics distinguish source-supported fields, verified associations and
independently annotated reconciliation outcomes from mere OCR confidence."""
import argparse
from collections import Counter
from decimal import Decimal, InvalidOperation
import json
import math
from pathlib import Path
import sys
from audit_evidence import audit
from evaluate import maximum_matching, matches_value, metric, normalize, box_valid
from evaluate_completion import run

KEYS = ("field_truth field_pred field_match association_truth association_pred association_match "
        "classification_truth classification_match page_type_truth page_type_match "
        "reconcile_truth reconcile_pred reconcile_match derived_checked derived_invalid "
        "assertions unresolved transaction_truth transaction_match confidence_assessments confidence_invalid record_continuation_truth record_continuation_pred record_continuation_match record_continuation_invalid "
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
    for t in case.get("record_continuation_truth",[]):
        if t["from_page"]<1 or t["to_page"]!=t["from_page"]+1 or not isinstance(t["roles"],dict) or not t["roles"]:
            raise ValueError("Invalid record continuation truth")
        for role,vs in t["roles"].items():
            if not role or not vs or any(v["page"] not in {t["from_page"],t["to_page"]} or not box_valid(v["box"]) for v in vs):
                raise ValueError("Invalid continued role evidence")
    for t in case.get("page_type_truth",[]):
        if t["page"]<1 or not isinstance(t["type"],str):raise ValueError("Invalid page type")

def failure(case):
    counts=Counter(dict.fromkeys(KEYS,0))
    counts.update(field_truth=len(case["fields"]),association_truth=len(case.get("association_truth",[])),
                  classification_truth=1,page_type_truth=len(case.get("page_type_truth",[])),
                  reconcile_truth=len(case.get("reconciliation_truth",[])),
                  transaction_truth=sum(r["kind"]=="BANK_TRANSACTION" for r in case["records"]),record_continuation_truth=len(case.get("record_continuation_truth",[])))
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

DIMENSIONS={"OCR_RECOGNITION","SPATIAL_RECONSTRUCTION","ENTITY_CLASSIFICATION","LABEL_VALUE_ASSOCIATION",
            "RECORD_COMPLETENESS","CROSS_PAGE_RELATIONSHIP","SEMANTIC_INTERPRETATION"}
def confidence_audit(doc):
    assessments=doc.get("semantic",{}).get("confidenceAssessments",[])
    evidence={e["id"]:e for e in doc["evidence"]}
    claims={f["id"]:f["assertion"] for f in doc["fields"]+doc["cells"]}
    for r in doc["records"]:claims.update({r["id"]+"/value/"+k:v for k,v in r["values"].items()})
    subjects=set(claims)|{n["id"] for n in doc["graph"]["nodes"]}
    subjects|={e["from"]+"->"+e["to"] for e in doc["graph"]["edges"] if e["relation"] in {"CONTINUES_TABLE","POSSIBLE_CONTINUATION","CONTINUES_RECORD","POSSIBLE_RECORD_CONTINUATION"}}
    bad=0
    for x in assessments:
        try:
            d=x["dimension"];raw=x["minimumRawOcrConfidence"];rank=x["heuristicAssociationSupport"];refs=x["evidenceRefs"]
            valid=(x["subjectId"] in subjects and d in DIMENSIONS and x["support"] in {"SUPPORTED","CANDIDATE","UNRESOLVED","NOT_APPLICABLE"}
                   and isinstance(x["basis"],str) and bool(x["basis"]) and len(refs)==len(set(refs)) and all(r in evidence for r in refs))
            if raw is not None:valid=valid and d=="OCR_RECOGNITION" and bool(refs) and not isinstance(raw,bool) and math.isclose(raw,min(evidence[r]["rawConfidence"] for r in refs),abs_tol=1e-8)
            if rank is not None:valid=valid and d=="LABEL_VALUE_ASSOCIATION" and type(rank)==int and 0<=rank<=100
            if d=="OCR_RECOGNITION" and x["support"]=="SUPPORTED":valid=valid and x["subjectId"] in claims and claims[x["subjectId"]]["state"]=="OBSERVED"
            if not valid:bad+=1
        except (KeyError,ValueError,TypeError):bad+=1
    return len(assessments),bad

def continued_record_scores(case,doc):
    records={r["id"]:r for r in doc["records"]}
    refs={e["id"] for e in doc["evidence"]}
    edges={(e["from"],e["to"],e["relation"]) for e in doc["graph"]["edges"]}
    verified=[x for x in doc.get("semantic",{}).get("recordContinuations",[]) if x["verified"]]
    valid=[];bad=0
    for x in verified:
        try:
            a,b=records[x["fromRecordId"]],records[x["toRecordId"]]
            values={}
            if not (a["page"]+1==b["page"] and a["kind"]==b["kind"] and (a["id"],b["id"],"CONTINUES_RECORD") in edges):raise ValueError("Invalid record continuation evidence")
            if not (x["evidenceRefs"] and set(x["evidenceRefs"])<=refs):raise ValueError("Invalid record continuation evidence")
            for role,ids in x["observedRoleClaimIds"].items():
                v=[]
                for cid in ids:
                    matches=[r["values"][role] for r in (a,b) if cid==r["id"]+"/value/"+role and role in r["values"]]
                    if not (len(matches)==1 and supported(case,doc,matches[0]) and set(matches[0]["evidenceRefs"])<=set(x["evidenceRefs"])):raise ValueError("Invalid record continuation evidence")
                    v.append(matches[0])
                if not (v and len(ids)==len(set(ids))):raise ValueError("Invalid record continuation evidence")
                values[role]=v
            all_roles=set(a["values"])|set(b["values"])
            missing=set(x["unresolvedRoles"])
            if set(values)&missing or set(values)|missing!=all_roles or len(missing)!=len(x["unresolvedRoles"]):
                raise ValueError("Invalid record continuation role coverage")
            expected={role:[r["id"]+"/value/"+role for r in (a,b)
                            if r["values"].get(role,{}).get("state")=="OBSERVED"] for role in all_roles}
            expected={role:ids for role,ids in expected.items() if ids}
            if x["observedRoleClaimIds"]!=expected:
                raise ValueError("Dropped or invented observed role claims")
            reference=values.get("record_reference",[])
            if len(reference)!=2 or reference[0]["observedText"]!=reference[1]["observedText"]:
                raise ValueError("Missing or conflicting record identity")
            if any(len(vs)==2 and vs[0]["normalized"]!=vs[1]["normalized"] for vs in values.values()):
                raise ValueError("Conflicting observed role claims")
            if not all(any(role!="record_reference" and len(vs)==1 and vs[0]["page"]==r["page"]
                           for role,vs in values.items()) for r in (a,b)):
                raise ValueError("Fragments are not complementary")
            if not (x["complete"]==(not x["unresolvedRoles"])):raise ValueError("Invalid record continuation evidence")
            valid.append((a["page"],b["page"],values))
        except (KeyError,IndexError,ValueError,TypeError,AssertionError):bad+=1
    def match(p,t):
        if p[:2]!=(t["from_page"],t["to_page"]) or p[2].keys()!=t["roles"].keys():return False
        return all(len(vs)==len(t["roles"][role]) and len(maximum_matching(vs,t["roles"][role],
                   lambda a,b:matches_value(claim(a),b,True)))==len(vs) for role,vs in p[2].items())
    annotated="record_continuation_truth" in case
    return {"record_continuation_pred":len(verified) if annotated else 0,
            "record_continuation_match":len(maximum_matching(valid,case.get("record_continuation_truth",[]),match)) if annotated else 0,
            "record_continuation_invalid":bad}

def score(case,doc):
    from evaluate import same_region
    ct=Counter(failure(case))
    ct["confidence_assessments"],ct["confidence_invalid"]=confidence_audit(doc)
    ct.update(continued_record_scores(case,doc))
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
    for name,k,p,t in (("fields","field_match","field_pred","field_truth"),("associations","association_match","association_pred","association_truth"),("reconciliation","reconcile_match","reconcile_pred","reconcile_truth"),("record_continuation","record_continuation_match","record_continuation_pred","record_continuation_truth")):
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
    p.add_argument("--baseline-semantic",action="store_true",help="Compare a previous Phase 4 revision; default Phase 3 probe is unchanged")
    a=p.parse_args()
    if not 1<=a.timeout<=600:p.error("Timeout must be within 1–600 seconds")
    if a.split=="validation" and not a.exclusion_catalog:p.error("Validation requires exclusion catalog")
    if a.baseline_cp==a.candidate_cp or a.baseline_revision==a.candidate_revision:p.error("Distinct revisions required")
    cmds={k:[a.java,"-Xmx1024m","-cp",getattr(a,k+"_cp"),probe] for k,probe in
          (("baseline","DocumentIntelligenceSemanticProbe" if a.baseline_semantic else "DocumentIntelligenceSpatialProbe"),("candidate","DocumentIntelligenceSemanticProbe"))}
    r=run(a.manifest,a.manifest_sha,a.split,json.loads(a.exclusion_catalog.read_text()) if a.exclusion_catalog else None,
          cmds,{k:getattr(a,k+"_revision") for k in cmds},a.timeout,sys.modules[__name__])
    a.output.write_text(json.dumps(r,indent=2)+"\n")
    print(json.dumps({k:{"strict":v["strict"]["counts"],"structural":v["structural"]["counts"],"semantic":v["semantic"]["counts"]} for k,v in r["modes"].items()}))
