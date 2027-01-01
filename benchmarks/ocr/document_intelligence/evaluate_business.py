"""Phase 5 domain evaluation; never replaces the existing acceptance metrics.
Compare original Phase 4 and opt-in Phase 5 JSON on the same DEV documents.
All roles must match exactly, with independent page/geometry and source audit.
"""
import argparse, hashlib, json, re
from collections import Counter, defaultdict
from pathlib import Path
from decimal import Decimal, InvalidOperation
from evaluate import normalize, maximum_matching, same_region, evidence_status, metric, load_manifest
from audit_evidence import utf16_slice, normalized_supported
from evaluate_completion import strict_cells

KIND={"CLAIM_LINE":"CLAIM_EXPENSE","INVOICE_LINE":"INVOICE_ITEM","RECEIPT_LINE":"RECEIPT_ITEM","BANK_TRANSACTION":"BANK_TRANSACTION"}
ROLE={"item":"description","benefit":"benefit_amount"}
def check_normalization(raw,n):
    # Explicit positive sign is supported only when observed in the literal.
    # The earlier acceptance normalization/scorer remains unchanged.
    if n["type"] in ("MONEY","DECIMAL"):
        raw=re.sub(r"^([A-Z]{3} )?\+(?=\d)",lambda m:m.group(1) or "",raw)
    return normalized_supported(raw,n)
def scorer(case,doc,business):
    base=doc["source"] if business else doc
    refs={e["id"]:e for e in base["evidence"]};tokens=defaultdict(list)
    if len(refs)!=len(base["evidence"]):raise ValueError("Duplicate evidence ID")
    for e in refs.values():
        if e["id"]!=f'{base["observationSetId"]}:{e["page"]}:{e["tokenIndex"]}':raise ValueError("Bad evidence ID")
        a=tokens[e["page"]]
        while len(a)<=e["tokenIndex"]:a.append(None)
        a[e["tokenIndex"]]={**e,"confidence":e["rawConfidence"]}
    counts=Counter()
    def observed(v,label=None):
        if v["state"]!="OBSERVED":
            if v["state"]!="UNRESOLVED" or v["normalized"] is not None:raise ValueError("Invalid value state")
            return None
        counts["observed"]+=1
        try:
            source=[refs[i] for i in v["evidenceRefs"]];page=v["page"]
            if not source or [p["ref"] for p in v["sourcePieces"]]!=v["evidenceRefs"] or any(e["page"]!=page for e in source):raise ValueError("source refs")
            raw=" ".join(utf16_slice(e["rawText"],p["startInclusive"],p["endExclusive"]) for e,p in zip(source,v["sourcePieces"]))
            if raw!=v["observedText"] or not check_normalization(raw,v["normalized"]):raise ValueError("normalization")
            if label is not None:
                if not label or set(label)&set(v["evidenceRefs"]) or any(refs[l]["page"]!=page for l in label):raise ValueError("label refs")
            status=evidence_status({"page":page,"_page":page,"text":raw,"observedText":" ".join(e["rawText"] for e in source),
                "sourceBox":v["sourceBox"],"tokenIndices":[e["tokenIndex"] for e in source],"minimumOcrConfidence":v["minimumRawConfidence"],
                "provenance":v["method"]},tokens,case["observations"])
        except (KeyError,TypeError,ValueError,IndexError,UnicodeError):
            status="bad_evidence"
        if status!="ok":counts["unsupported"]+=1
        return {"page":v["page"],"text":v["observedText"],"box":v["sourceBox"],"supported":status=="ok"}
    def value_match(a,b):
        return a["supported"] and a["page"]==b["page"] and normalize(a["text"])==normalize(b["text"]) and same_region(a["box"],b["box"])
    predictions=[];fields=[];claims={};grounded=set()
    if business:
        for s in doc["scopes"]:
            for f in s["fields"]:
                v=observed(f["assertion"],f["labelEvidence"])
                claims[f["id"]]=f["assertion"]
                if v:
                    fields.append({**v,"key":f["role"]})
                    if v["supported"]:grounded.add(f["id"])
        for r in doc["records"]:
            roles={}
            for k,cs in r["roles"].items():
                vals=[observed(c["assertion"],c["labelEvidence"]) for c in cs]
                roles[k]=[v for v in vals if v]
                for c,v in zip(cs,vals):
                    claims[c["id"]]=c["assertion"]
                    if v and v["supported"]:grounded.add(c["id"])
            # All candidate records count; unresolved roles cannot earn a match.
            predictions.append({"kind":r["kind"],"roles":roles,"complete":r["complete"]})
    else:
        for f in base["fields"]:
            v=observed(f["assertion"])
            if v:fields.append({**v,"key":"claim_amount" if f["key"]=="claimed_amount" else f["key"]})
        for r in base["records"]:
            roles={}
            for k,a in r["values"].items():
                v=observed(a)
                if ROLE.get(k,k) in roles:raise ValueError("Duplicate mapped role")
                roles[ROLE.get(k,k)]=[v] if v else []
            predictions.append({"kind":KIND.get(r["kind"],r["kind"]),"roles":roles,"complete":r["complete"]})
    def record_match(a,b):
        return a["complete"] and a["kind"]==b["kind"] and set(a["roles"])==set(b["values"]) and all(
            len(a["roles"][k])==1 and value_match(a["roles"][k][0],v) for k,v in b["values"].items())
    counts.update(record_pred=len(predictions),record_truth=len(case["records"]),record_exact=len(maximum_matching(predictions,case["records"],record_match)),
        field_pred=len(fields),field_truth=len(case["fields"]),field_exact=len(maximum_matching(fields,case["fields"],lambda a,b:a["key"]==b["key"] and value_match(a,b))))
    counts.update(strict_cells(case,base))
    if business:
        for link in doc["links"]:
            counts["links_checked"]+=1
            if not link["claimIds"] or not set(link["claimIds"])<=grounded or not set(link["evidenceRefs"])<=set(refs) or not {link["fromPage"],link["toPage"]}<= {refs[x]["page"] for x in link["evidenceRefs"] if x in refs}:
                counts["links_invalid"]+=1
        for c in doc["checks"]:
            if c["derived"] is not None:counts["derived_checked"]+=1
            if not valid_computation(c,claims,grounded):counts["derived_invalid"]+=1
        counts.setdefault("links_invalid",0);counts.setdefault("derived_invalid",0)
        counts.update(scope_pred=len(doc["scopes"]),scope_truth=len(case["scopes"]),scope_exact=len(maximum_matching(doc["scopes"],case["scopes"],lambda a,b:a["page"]==b["page"] and a["kind"]==b["kind"])))
    for k in ("observed","unsupported","record_exact","field_exact"):counts.setdefault(k,0)
    return dict(counts)

def valid_computation(c,claims,grounded):
    try:
        d=c["derived"]
        if d is None:return c["status"] in ("INSUFFICIENT_EVIDENCE","NOT_APPLICABLE") and c["difference"] is None
        if d["state"]!="DERIVED" or d["inputs"]!=c["inputs"] or not c["inputs"]:return False
        operands=[];codes=set();refs=[]
        for i in c["inputs"]+[c["target"]]:
            a=i["assertion"];n=a["normalized"]
            if i["claimId"] not in grounded or claims[i["claimId"]]!=a:return False
            refs.extend(a["evidenceRefs"])
            if n["type"]=="CURRENCY_CODE":codes.add(n["value"]);continue
            if n["type"] not in ("MONEY","DECIMAL"):return False
            if n["currency"]:codes.add(n["currency"])
            if i is not c["target"]:operands.append((i["role"],Decimal(n["value"])))
        if len(refs)!=len(set(refs)) or codes!={d["currency"]}:return False
        if set(d["evidenceRefs"])!={r for i in c["inputs"] for r in i["assertion"]["evidenceRefs"]}:return False
        nums=[n for _,n in operands];op=c["operation"]
        if op=="SUM":calc=sum(nums)
        elif op=="SUBTRACT" and len(nums)==2:calc=nums[0]-nums[1]
        elif op=="SUBTRACT_MULTIPLE" and len(nums)>=3:calc=nums[0]-sum(nums[1:])
        elif op=="MULTIPLY" and len(nums)==2:calc=nums[0]*nums[1]
        elif op=="IDENTITY" and len(nums)==1:calc=nums[0]
        elif op=="ADD_SUBTRACT":calc=sum(-n if r=="discount" else n for r,n in operands)
        else:return False
        delta=Decimal(c["target"]["assertion"]["normalized"]["value"])-calc
        return calc==Decimal(d["value"]) and delta==Decimal(c["difference"]) and c["status"]==("RECONCILED" if delta==0 else "MISMATCH")
    except (KeyError,TypeError,ValueError,InvalidOperation,IndexError):return False

def report(rows):
    counts=Counter()
    for r in rows:counts.update(r)
    out={"documents":len(rows),"counts":dict(counts)}
    for tag,k,p,t in (("business_records","record_exact","record_pred","record_truth"),("domain_fields","field_exact","field_pred","field_truth"),("strict_cells","strict_cell_exact","strict_cell_pred","strict_cell_truth")):
        out[tag]={"precision":metric(rows,k,p),"recall":metric(rows,k,t)}
    return out
def run(manifest,sha,before,after,split="dev",exclusions=None):
    raw=manifest.read_bytes()
    if hashlib.sha256(raw).hexdigest()!=sha:raise ValueError("Manifest digest mismatch")
    data=json.loads(raw)
    if split not in ("dev","validation") or data["split"]!=split:raise ValueError("Developer or independent validation diagnostics only; never frozen corpus")
    if split=="validation":
        if exclusions is None:raise ValueError("Independent validation requires cumulative hash and family exclusions")
        prior=json.loads(exclusions.read_text())
        mandatory=json.loads(Path(__file__).with_name("phase5-validation-exclusions.json").read_text())
        if any(not set(mandatory[k])<=set(prior[k]) for k in ("sha256","families")):raise ValueError("Exclusion catalog must include all known dev families")
        data,_=load_manifest(manifest,split,sha,prior)
    rows=[]
    for ordinal,case in enumerate(data["cases"],1):
        path=manifest.parent/case["file"]
        if hashlib.sha256(path.read_bytes()).hexdigest()!=case["sha256"]:raise ValueError("PDF digest mismatch")
        results={name:scorer(case,json.loads((folder/(case["id"]+".json")).read_text()),name=="phase5") for name,folder in (("phase4",before),("phase5",after))}
        rows.append({"id":case["id"] if split=="dev" else str(ordinal),"type":case["document_type"],**results})
    return {"split":split,"acceptance_candidate":False,"manifest_sha256":sha,"cases":rows,
            **{name:{"overall":report([r[name] for r in rows]),"per_document_type":{k:report([r[name] for r in rows if r["type"]==k]) for k in sorted({r["type"] for r in rows})}} for name in ("phase4","phase5")}}
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("manifest",type=Path);p.add_argument("--manifest-sha",required=True)
    p.add_argument("--baseline",type=Path,required=True);p.add_argument("--candidate",type=Path,required=True);p.add_argument("--output",type=Path,required=True)
    p.add_argument("--split",choices=("dev","validation"),default="dev");p.add_argument("--exclusion-catalog",type=Path)
    a=p.parse_args();r=run(a.manifest,a.manifest_sha,a.baseline,a.candidate,a.split,a.exclusion_catalog);a.output.write_text(json.dumps(r,indent=2)+"\n")
    for name in ("phase4","phase5"):print(name,r[name]["overall"]["counts"])
