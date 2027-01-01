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
        "assertions unresolved transaction_truth transaction_match confidence_assessments confidence_invalid record_continuation_truth record_continuation_pred record_continuation_match record_continuation_invalid open_schema_truth open_schema_pred open_schema_match open_schema_invalid logical_record_truth logical_record_pred logical_record_match logical_record_invalid business_record_truth business_record_pred business_record_match "
        "support_low_pred support_low_match support_mid_pred support_mid_match support_high_pred support_high_match").split()

def validate(case):
    for t in case.get("reconciliation_truth", []):
        if (t["page"] < 1 or t["operation"] not in {"SUM","SUBTRACT","SUBTRACT_MULTIPLE","MULTIPLY","ADD_SUBTRACT","IDENTITY"}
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
    for t in case.get("logical_record_truth",[]):
        if t["from_page"]<1 or t["to_page"]<=t["from_page"] or not isinstance(t["roles"],dict) or not t["roles"]:
            raise ValueError("Invalid logical record truth")
        for role,vs in t["roles"].items():
            if not role or not vs or any(not t["from_page"]<=v["page"]<=t["to_page"] or not box_valid(v["box"]) for v in vs):
                raise ValueError("Invalid logical role evidence")
    for t in case.get("entity_truth",[]):
        if t["page"]<1 or t["kind"] not in {"DATE","CURRENCY_AMOUNT","EMAIL","URL","PHONE","IBAN"} or not box_valid(t["box"]) or not isinstance(t["text"],str):
            raise ValueError("Invalid entity calibration truth")
    for t in case.get("open_schema_truth",[]):
        if t["page"]<1 or any(v["page"]!=t["page"] or not box_valid(v["box"]) or not isinstance(v["text"],str) for v in (t["label"],t["value"])):
            raise ValueError("Invalid open-schema truth")
    for t in case.get("page_type_truth",[]):
        if t["page"]<1 or not isinstance(t["type"],str):raise ValueError("Invalid page type")

def failure(case):
    counts=Counter(dict.fromkeys(KEYS,0))
    counts.update(field_truth=len(case["fields"]),association_truth=len(case.get("association_truth",[])),
                  classification_truth=1,page_type_truth=len(case.get("page_type_truth",[])),
                  reconcile_truth=len(case.get("reconciliation_truth",[])),
                  transaction_truth=sum(r["kind"]=="BANK_TRANSACTION" for r in case["records"]),record_continuation_truth=len(case.get("record_continuation_truth",[])),open_schema_truth=len(case.get("open_schema_truth",[])),logical_record_truth=len(case.get("logical_record_truth",case.get("record_continuation_truth",[]))),business_record_truth=len(case["records"]))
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
        elif op=="SUBTRACT_MULTIPLE" and len(nums)>=3:amount=nums[0]-sum(nums[1:])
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
            if "record_reference" in all_roles:
                if len(reference)!=2 or reference[0]["observedText"]!=reference[1]["observedText"]:
                    raise ValueError("Missing or conflicting record identity")
            else:
                # Explicit record cue + exact observed document identity
                # independently verified; record-reference-free links may
                # not be supported by matching numbers or column widths.
                xrefs=set(x["evidenceRefs"])
                ids={"invoice_number","receipt_number","claim_number","account_number","specimen_identifier","policy_number"}
                af=[f for f in doc["fields"] if f["page"]==a["page"] and f["key"] in ids and supported(case,doc,f["assertion"])]
                bf=[f for f in doc["fields"] if f["page"]==b["page"] and f["key"] in ids and supported(case,doc,f["assertion"])]
                same=any(f["key"]==g["key"] and f["assertion"]["normalized"]==g["assertion"]["normalized"] and
                         set(f["assertion"]["evidenceRefs"]+g["assertion"]["evidenceRefs"])<=xrefs for f in af for g in bf)
                # Cue may comprise several consecutive source words.
                cue_words=[e["rawText"] for e in doc["evidence"] if e["id"] in xrefs and e["page"]==b["page"]]
                cue_text=" ".join(cue_words).lower()
                if not same or not any(c in cue_text for c in ("record continued","line item continued","transaction continued","claim line continued")):
                    raise ValueError("No source-supported document identity and explicit continuation cue")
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

def open_schema_scores(case,doc):
    xs=doc.get("semantic",{}).get("openSchemaAttributes",[]);valid=[];invalid=0
    for x in xs:
        try:
            if x["page"]!=x["label"]["page"] or x["page"]!=x["value"]["page"] or set(x["label"]["evidenceRefs"])&set(x["value"]["evidenceRefs"]) or not all(supported(case,doc,x[k]) for k in ("label","value")):
                raise ValueError("Unsupported open attribute")
            valid.append(x)
        except (KeyError,ValueError,TypeError):invalid+=1
    annotated="open_schema_truth" in case
    def match(x,t):
        return x["page"]==t["page"] and all(matches_value(claim(x[k]),t[k],True) for k in ("label","value"))
    return {"open_schema_pred":len(xs) if annotated else 0,"open_schema_match":len(maximum_matching(valid,case.get("open_schema_truth",[]),match)) if annotated else 0,"open_schema_invalid":invalid}

def logical_record_scores(case,doc,include_valid=False):
    xs=doc.get("semantic",{}).get("logicalRecords",[]);valid=[];invalid=0
    rs={r["id"]:r for r in doc["records"]};edges={(e["from"],e["to"],e["relation"]) for e in doc["graph"]["edges"]}
    for x in xs:
        try:
            fragments=[rs[i] for i in x["fragmentIds"]]
            if len(fragments)<2 or len({r["kind"] for r in fragments})!=1 or any((a["id"],b["id"],"CONTINUES_RECORD") not in edges for a,b in zip(fragments,fragments[1:])):raise ValueError("Missing linked fragment")
            vals={};expected={};all_roles=set();refs=set(x["evidenceRefs"])
            for r in fragments:
                for role,v in r["values"].items():
                    all_roles.add(role)
                    if v["state"]=="OBSERVED":
                        if not supported(case,doc,v) or not set(v["evidenceRefs"])<=refs:raise ValueError("Unsupported logical role")
                        vals.setdefault(role,[]).append(v)
                        expected.setdefault(role,[]).append(r["id"]+"/value/"+role)
            if x["observedRoleClaimIds"]!=expected or set(x["unresolvedRoles"])!=all_roles-set(vals) or x["complete"]!= (not x["unresolvedRoles"]):raise ValueError("Logical record coverage")
            if any(any(v["normalized"]!=vs[0]["normalized"] for v in vs) for vs in vals.values()):raise ValueError("Conflicting role")
            if x["complete"]:valid.append((fragments[0]["page"],fragments[-1]["page"],vals,fragments[0]["kind"]))
        except (KeyError,ValueError,IndexError,TypeError):invalid+=1
    def match(p,t):
        return p[:2]==(t["from_page"],t["to_page"]) and p[2].keys()==t["roles"].keys() and all(
          len(vs)==len(t["roles"][role]) and len(maximum_matching(vs,t["roles"][role],lambda a,b:matches_value(claim(a),b,True)))==len(vs) for role,vs in p[2].items())
    annotated="logical_record_truth" in case or "record_continuation_truth" in case
    if include_valid:return valid,invalid
    return {"logical_record_pred":sum(x["complete"] for x in xs) if annotated else 0,"logical_record_match":len(maximum_matching(valid,case.get("logical_record_truth",case.get("record_continuation_truth",[])),match)) if annotated else 0,"logical_record_invalid":invalid}

def business_record_scores(case,doc):
    """Supplementary logical-record metric using the *same* business truth and
    source matching criteria. Page-local strict scorer remains unchanged.
    One-to-one matching prevents double counts; only independently audited
    original role claims can satisfy truth on their respective pages."""
    from evaluate import ALIAS,matches_record
    local=[r for r in doc["records"] if r["complete"]]
    logical=doc.get("semantic",{}).get("logicalRecords",[])
    valid,bad=logical_record_scores(case,doc,True)
    links=continued_record_scores(case,doc)
    pred=[]
    for r in local:
        if all(supported(case,doc,v) for v in r["values"].values()):
            pred.append(("local",{"kind":r["kind"],"values":{k:claim(v) for k,v in r["values"].items()}}))
    if not links["record_continuation_invalid"]:
        pred.extend(("logical",(kind,vals)) for _,_,vals,kind in valid)
    def match(p,t):
        if p[0]=="local":return matches_record(p[1],t,True)
        kind,vals=p[1];target={ALIAS.get(k,k):v for k,v in t["values"].items()}
        return kind==t["kind"] and vals.keys()==target.keys() and all(
            any(matches_value(claim(v),q,True) for v in vals[k]) for k,q in target.items())
    return {"business_record_pred":len(local)+sum(x["complete"] for x in logical),
            "business_record_match":len(maximum_matching(pred,case["records"],match))}

def calibration_samples(case,doc):
    """Outcome labels only from independent annotations and source audit.
    No label for unannotated entity classes, inferred roles or uncertainty."""
    from evaluate import matches_record,same_region,cell_key,iou
    fields={f["id"]:f for f in doc["fields"]};cells={c["id"]:c for c in doc["cells"]};records={r["id"]:r for r in doc["records"]}
    rolevals={r["id"]+"/value/"+k:(r,k,v) for r in doc["records"] for k,v in r["values"].items()}
    claims={**{k:f["assertion"] for k,f in fields.items()},**{k:c["assertion"] for k,c in cells.items()},**{k:v[2] for k,v in rolevals.items()}}
    nodes={n["id"]:n for n in doc["graph"]["nodes"]}
    evidence={e["id"]:e for e in doc["evidence"]};associations={a["claimId"]:a for a in doc.get("semantic",{}).get("associations",[])}
    def field_correct(f):
        v=f["assertion"];return supported(case,doc,v) and any(f["key"]==t["key"] and matches_value(claim(v),t,True) for t in case["fields"])
    def assoc_correct(f):
        a=associations.get(f["id"])
        if not a or not a["verified"] or "association_truth" not in case:return None
        v=f["assertion"];return supported(case,doc,v) and any(f["key"]==t["key"] and v["page"]==t["page"] and same_region(v["sourceBox"],t["value_box"]) and bool(a["labelEvidence"]) and all(
            r in evidence and evidence[r]["page"]==t["page"] and same_region(evidence[r]["sourceBox"],t["label_box"]) for r in a["labelEvidence"]) for t in case["association_truth"])
    def cell_correct(c):
        v=c["assertion"]
        return supported(case,doc,v) and any(t["page"]==v["page"] and iou(nodes[c["id"].rsplit("/cell/",1)[0]]["sourceBox"],t["box"])>=.5 and any(
            (c["row"],c["column"],c["rowSpan"],c["columnSpan"],normalize(v["observedText"]))==cell_key(q) and same_region(nodes[c["id"]]["sourceBox"],q["box"]) for q in t["cells"]) for t in case["tables"])
    def record_correct(r):
        vals=r["values"]
        return all(supported(case,doc,v) for v in vals.values()) and any(matches_record({"kind":r["kind"],"values":{k:claim(v) for k,v in vals.items()}},t,True) for t in case["records"])
    out=[]
    for x in doc.get("semantic",{}).get("confidenceAssessments",[]):
        subject=x["subjectId"];d=x["dimension"];v=claims.get(subject);correct=None
        # Calibration predicts correctness of actual assertions, not whether
        # an abstention is good. No uncertain candidate is promoted.
        if d=="OCR_RECOGNITION" and v and v["state"]=="OBSERVED":correct=supported(case,doc,v)
        elif d=="SPATIAL_RECONSTRUCTION":
            if subject in fields:correct=assoc_correct(fields[subject])
            elif subject in cells and v["state"]=="OBSERVED":correct=cell_correct(cells[subject])
        elif d=="ENTITY_CLASSIFICATION" and "entity_truth" in case and subject in nodes:
            n=nodes[subject];a=n["attributes"]
            correct=any(n["page"]==t["page"] and a.get("candidateKind")==t["kind"] and normalize(a.get("sourceTextNotAsserted",""))==normalize(t["text"]) and same_region(n["sourceBox"],t["box"]) for t in case["entity_truth"])
        elif d=="LABEL_VALUE_ASSOCIATION" and subject in fields:correct=assoc_correct(fields[subject])
        elif d=="RECORD_COMPLETENESS" and subject in records and records[subject]["complete"]:correct=record_correct(records[subject])
        elif d=="SEMANTIC_INTERPRETATION":
            if subject in fields and v["state"]=="OBSERVED":correct=field_correct(fields[subject])
            elif subject in rolevals and v["state"]=="OBSERVED":
                r,k,_=rolevals[subject];correct=supported(case,doc,v) and any(t["kind"]==r["kind"] and k in t["values"] and matches_value(claim(v),t["values"][k],True) for t in case["records"])
        elif d=="CROSS_PAGE_RELATIONSHIP" and "record_continuation_truth" in case:
            ls=[l for l in doc.get("semantic",{}).get("recordContinuations",[]) if l["verified"] and l["fromRecordId"]+"->"+l["toRecordId"]==subject]
            if len(ls)==1:
                result=continued_record_scores(case,{**doc,"semantic":{**doc["semantic"],"recordContinuations":ls}})
                correct=result["record_continuation_match"]==1 and result["record_continuation_invalid"]==0
        if correct is None:continue
        raw=x["minimumRawOcrConfidence"];raw=raw if raw is not None and raw>=0 else x["heuristicAssociationSupport"]
        out.append({"dimension":d,"support":x["support"],"raw":raw,"correct":bool(correct)})
    return out

def score(case,doc):
    from evaluate import same_region
    ct=Counter(failure(case))
    ct["confidence_assessments"],ct["confidence_invalid"]=confidence_audit(doc)
    ct.update(continued_record_scores(case,doc));ct.update(open_schema_scores(case,doc));ct.update(logical_record_scores(case,doc));ct.update(business_record_scores(case,doc))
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
    return {**dict(ct),"calibration_samples":calibration_samples(case,doc)}

def summary(cases):
    rows=[c["semantic"] for c in cases];total={k:sum(r[k] for r in rows) for k in KEYS}
    out={"counts":total}
    for name,k,p,t in (("fields","field_match","field_pred","field_truth"),("associations","association_match","association_pred","association_truth"),("reconciliation","reconcile_match","reconcile_pred","reconcile_truth"),("record_continuation","record_continuation_match","record_continuation_pred","record_continuation_truth"),("open_schema","open_schema_match","open_schema_pred","open_schema_truth"),("logical_records","logical_record_match","logical_record_pred","logical_record_truth"),("business_records","business_record_match","business_record_pred","business_record_truth")):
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
