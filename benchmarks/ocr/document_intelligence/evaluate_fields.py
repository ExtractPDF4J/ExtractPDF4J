"""Shared evidence-first field scorer and offline paired evaluation runner.

No recognition or label/value heuristics here. All document truth is supplied
independently, in original page-point coordinates. No network access.
"""
import argparse
from collections import Counter, defaultdict
from decimal import Decimal, InvalidOperation
import hashlib
import json
from pathlib import Path
import subprocess
import shlex
import tempfile

from evaluate import (normalize, box_valid, same_region, maximum_matching,
                      metric, load_manifest, evidence_status, validate_truth_value)
from audit_evidence import utf16_slice
from evaluate_business import check_normalization, valid_computation

KINDS={"CLAIM_LINE":"CLAIM_EXPENSE","INVOICE_LINE":"INVOICE_ITEM","RECEIPT_LINE":"RECEIPT_ITEM"}
ROLES={"item":"description","benefit":"benefit_amount"}
STRATA=("insurance_claims","gp_receipts","distorted_scans","handwriting")
COLUMNS=("field_tp","field_fp","field_fn","field_pred","field_truth","value_pred",
         "hallucinated","abstentions","failed","invalid_derivations","derived_checked")
# Explicit fixed aliases only; no fuzzy/semantic match from the evaluation data.
def role(key, surface):
    if surface=="field" and key=="claimed_amount":return "claim_amount"
    return ROLES.get(key,key)

def tags(case):
    result=set(case.get("strata",[]))
    typ=case["document_type"].upper()
    if typ in {"CLAIM","INSURANCE_CLAIM","BENEFIT_STATEMENT"}:result.add("insurance_claims")
    if typ=="GP_RECEIPT":result.add("gp_receipts")
    if case.get("content") in {"handwritten","handwriting","mixed_handwriting"}:result.add("handwriting")
    if case.get("distorted") is True or case.get("rotation",0) not in (0,None):result.add("distorted_scans")
    return result

def truth_fields(case):
    out=[{"surface":"field","role":role(f["key"],"field"),**f} for f in case["fields"]
         if f.get("origin")!="DERIVED"]
    for rec in case["records"]:
        kind=KINDS.get(rec["kind"],rec["kind"])
        for k,v in rec["values"].items():
            if v.get("origin")!="DERIVED":
                out.append({"surface":"record:"+kind,"role":role(k,"record"),**v})
    # A logical record may contain a repeated printed role on another page.
    # Supplement occurrence truth without changing original whole-record truth
    # or silently collapsing equal values at different source locations.
    for extra in case.get("repeated_record_fields",[]):
        validate_truth_value(extra)
        if extra.get("origin")=="DERIVED" or not extra.get("record_kind") or not extra.get("role"):
            raise ValueError("Repeated record field requires observed role and geometry")
        kind=KINDS.get(extra["record_kind"],extra["record_kind"])
        item={**extra,"surface":"record:"+kind,"role":role(extra["role"],"record")}
        if any(x["surface"]==item["surface"] and x["role"]==item["role"] and x["page"]==item["page"] and
               normalize(x["text"])==normalize(item["text"]) and same_region(x["box"],item["box"]) for x in out):
            raise ValueError("Duplicate source occurrence in repeated record-field truth")
        out.append(item)
    return out

def visible(v, observations):
    """Source grounding is exact visible text at the claimed source location.
    Substrings inside a word cannot establish a value (e.g. 50 in 150).
    Ground truth must annotate complete visible value spans, not only targets.
    """
    try:
        if not box_valid(v["box"]) or type(v["page"])!=int or v["page"]<1:return False
        expected=normalize(v["text"]).split()
        if not expected:return False
        for obs in observations:
            if obs["page"]!=v["page"] or not same_region(v["box"],obs["box"]):continue
            words=normalize(obs["text"]).split()
            if any(words[i:i+len(expected)]==expected for i in range(len(words)-len(expected)+1)):
                return True
        return False
    except (KeyError,TypeError,ValueError):return False

def core_predictions(doc, case):
    """Convert Phase 5 JSON (or previous strict projection). Audit catalogue
    binding separately; retain every output occurrence, including unmatched
    and unresolved entries. Nested source fields/cells/records are included
    in the hallucination audit, not counted again as domain predictions."""
    domain="source" in doc
    base=doc["source"] if domain else doc
    refs={e["id"]:e for e in base["evidence"]};tokens=defaultdict(list)
    if len(refs)!=len(base["evidence"]):raise ValueError("Duplicate source ID")
    for e in refs.values():
        n=e["tokenIndex"]
        if type(n)!=int or not 0<=n<=200000 or e["id"]!=f'{base["observationSetId"]}:{e["page"]}:{n}':
            raise ValueError("Invalid source reference")
        while len(tokens[e["page"]])<=n:tokens[e["page"]].append(None)
        tokens[e["page"]][n]={**e,"confidence":e["rawConfidence"]}
    output=[];audit=[];claims={};grounded=set();derived=[]
    def add(surface,key,v,identifier=None,primary=True,record_id=None):
        p={"surface":surface,"role":role(key,surface),"state":v.get("state"),
           "page":v.get("page"),"box":v.get("sourceBox"),"text":v.get("observedText"),
           "evidence_ok":False,"assertion_id":identifier,"record_id":record_id}
        if identifier is not None:
            if identifier in claims:raise ValueError("Duplicate claim ID")
            claims[identifier]=v
        if p["state"]=="UNRESOLVED" and v.get("normalized") is None:
            if primary:output.append(p)
            return
        if p["state"]=="UNRESOLVED":p["asserted_unresolved"]=True
        if p["state"]=="DERIVED":
            # Not scored as an observed field. An arbitrary embedded DERIVED
            # value is an unsupported output unless separately verified.
            derived.append(v);return
        try:
            src=[refs[i] for i in v["evidenceRefs"]]
            pieces=v["sourcePieces"]
            raw=" ".join(utf16_slice(e["rawText"],piece["startInclusive"],piece["endExclusive"]) for e,piece in zip(src,pieces))
            if (p["state"]!="OBSERVED" or not src or len(src)!=len(pieces) or
                    [x["ref"] for x in pieces]!=v["evidenceRefs"] or raw!=p["text"] or
                    not check_normalization(raw,v["normalized"])):raise ValueError("Unsupported assertion")
            p["evidence_ok"]=evidence_status({"page":p["page"],"_page":p["page"],"text":raw,
                "observedText":" ".join(e["rawText"] for e in src),"sourceBox":p["box"],
                "tokenIndices":[e["tokenIndex"] for e in src],"minimumOcrConfidence":v["minimumRawConfidence"],
                "provenance":v["method"]},tokens,case["observations"])=="ok"
        except (KeyError,ValueError,TypeError,IndexError,AttributeError,UnicodeError):pass
        if p["evidence_ok"] and identifier is not None:grounded.add(identifier)
        if primary:output.append(p)
        audit.append(p)
    if domain:
        for s in doc["scopes"]:
            for f in s["fields"]:add("field",f["role"],f["assertion"],f["id"])
        for r in doc["records"]:
            for k,cs in r["roles"].items():
                for c in cs:add("record:"+r["kind"],k,c["assertion"],c["id"],record_id=r["id"])
    for f in base["fields"]:add("field",f["key"],f["assertion"],f["id"],primary=not domain)
    for r in base["records"]:
        for k,v in r["values"].items():add("record:"+KINDS.get(r["kind"],r["kind"]),k,v,r["id"]+"/value/"+k,primary=not domain,record_id=r["id"])
    for c in base["cells"]:add("cell","cell",c["assertion"],c["id"],primary=False)
    for a in base.get("semantic",{}).get("openSchemaAttributes",[]):
        add("open_schema","label",a["label"],primary=False)
        add("open_schema","value",a["value"],primary=False)
    checks=(doc.get("checks",[]) if domain else [])+base.get("semantic",{}).get("reconciliations",[])
    invalid=sum(not valid_computation(c,claims,grounded) for c in checks)
    # Invalid status/difference without a declared derivation is an unsupported
    # calculated assertion as well. Do not let absence of the derived object hide it.
    checked=sum(c.get("derived") is not None or c.get("status") in ("RECONCILED","MISMATCH")
                or c.get("difference") is not None for c in checks)
    checked=max(checked,invalid)
    # Strict projection may contain an explicit IntelligenceValue.Derived,
    # independently verified by exact observed input values and operation.
    def derived_ok(v):
        try:
            inputs=v["inputs"];n=v["normalized"];nums=[];codes=set();used=set()
            if not inputs:return False
            for inp in inputs:
                before=len(audit);add("derivation_input","input",inp,primary=False)
                if len(audit)!=before+1 or not audit[-1]["evidence_ok"]:return False
                rs=set(inp["evidenceRefs"])
                if rs&used:return False
                used.update(rs);nv=inp["normalized"]
                if nv.get("currency"):codes.add(nv["currency"])
                nums.append(Decimal(nv["value"]))
            if set(v["evidenceRefs"])!=used or len(codes)>1 or n.get("currency")!=(next(iter(codes)) if codes else None):return False
            op=v["operation"]
            calc=sum(nums) if op=="SUM" else nums[0]-nums[1] if op=="SUBTRACT" and len(nums)==2 else nums[0]*nums[1] if op=="MULTIPLY" and len(nums)==2 else None
            return calc is not None and calc==Decimal(n["value"])
        except (KeyError,ValueError,TypeError,InvalidOperation,IndexError):return False
    # Snapshot: an invalid nested derived input must not extend iteration.
    embedded=list(derived)
    invalid+=sum(not derived_ok(v) for v in embedded)
    return output,audit,invalid,len(embedded)+checked

def common_predictions(doc,case):
    """Vendor-neutral observed export: no generated values, evidence is a
    page rectangle plus literal text. Missing geometry remains unsupported.
    The input document digest must bind the export to this exact document."""
    if doc.get("schemaVersion")!=1 or doc.get("inputSha256")!=case["sha256"]:
        raise ValueError("Unbound vendor export")
    if not isinstance(doc.get("values"),list):raise ValueError("Missing values")
    output=[];audit=[];invalid=0
    for v in doc["values"]:
        if not isinstance(v.get("role"),str) or not v["role"] or not isinstance(v.get("surface"),str):
            raise ValueError("Malformed vendor role")
        p={**v,"role":role(v["role"],v["surface"]),"evidence_ok":visible(v,case["observations"])}
        if p.get("state")=="UNRESOLVED":
            if p.get("text") not in (None,""):raise ValueError("Unresolved value asserted")
        elif p.get("state")!="OBSERVED":
            invalid+=1;continue
        else:audit.append(p)
        if p["surface"]!="cell":output.append(p)
    return output,audit,invalid,invalid

def score(case, doc=None, fmt="core"):
    # A failed job never disappears from denominators. No output = no values.
    truth=truth_fields(case)
    counts=Counter({k:0 for k in COLUMNS});counts["field_truth"]=len(truth)
    if doc is None:
        counts.update(failed=1,field_fn=len(truth));return dict(counts)
    preds,audit,invalid,derived=(core_predictions if fmt=="core" else common_predictions)(doc,case)
    observed=[p for p in preds if p["state"]!="UNRESOLVED" or p.get("asserted_unresolved")]
    def match(a,b):
        return a["evidence_ok"] and a["surface"]==b["surface"] and a["role"]==b["role"] and a["page"]==b["page"] and normalize(a["text"])==normalize(b["text"]) and same_region(a["box"],b["box"])
    tp=len(maximum_matching(observed,truth,match))
    unsupported=sum(not p["evidence_ok"] for p in audit)
    counts.update(field_tp=tp,field_pred=len(observed),field_fp=len(observed)-tp,field_fn=len(truth)-tp,
                  value_pred=len(audit)+derived, hallucinated=unsupported+invalid,abstentions=len(preds)-len(observed),
                  invalid_derivations=invalid,derived_checked=derived)
    return dict(counts)

def report(rows):
    totals={k:sum(r[k] for r in rows) for k in COLUMNS}
    return {"documents":len(rows),"counts":totals,"precision":metric(rows,"field_tp","field_pred"),
            "recall":metric(rows,"field_tp","field_truth"),"hallucination_rate":metric(rows,"hallucinated","value_pred")}

def exclusion_data(exclusions):
    if exclusions is None:raise ValueError("Exclusion catalog required")
    prior=json.loads(exclusions.read_text())
    mandatory=json.loads(Path(__file__).with_name("phase5-validation-exclusions.json").read_text())
    if any(not set(mandatory[k])<=set(prior[k]) for k in mandatory):raise ValueError("Incomplete exclusions")
    return prior

def load_cases(path,sha,split,exclusions=None):
    if split not in ("dev","validation"):raise ValueError("Frozen corpus is only for the independent locked acceptance protocol")
    data,_=load_manifest(path,split,sha,None if split=="dev" else exclusion_data(exclusions))
    return data["cases"]

def paired(manifest,sha,split,engines,exclusions=None):
    cases=load_cases(manifest,sha,split,exclusions)
    return run_cases(manifest,sha,split,engines,cases)

def run_cases(manifest,sha,split,engines,cases):
    for case in cases: truth_fields(case)  # validate supplementary occurrence truth before extraction
    results={}
    for name,fmt,folder,command,timeout in engines:
        rows=[]
        with tempfile.TemporaryDirectory(prefix="field-eval-") as temp:
            for i,c in enumerate(cases,1):
                try:
                    if folder:
                        p=folder/(c["id"]+".json")
                    else:
                        p=Path(temp)/"result.json";p.unlink(missing_ok=True)
                        subprocess.run(command+[str((manifest.parent/c["file"]).resolve()),str(p)],
                                       check=True,timeout=timeout,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
                    if not p.is_file() or p.stat().st_size>64*1024*1024:raise ValueError("Missing or oversized output")
                    counts=score(c,json.loads(p.read_text()),fmt)
                except (OSError,ValueError,KeyError,TypeError,AttributeError,IndexError,subprocess.SubprocessError,OverflowError):
                    counts=score(c)
                rows.append({"case":c["id"] if split=="dev" else i,"type":c["document_type"],"strata":sorted(tags(c)),**counts})
        def group(key):
            return report([r for r in rows if key in r["strata"]])
        results[name]={"overall":report(rows),"per_type":{k:report([r for r in rows if r["type"]==k]) for k in sorted({r["type"] for r in rows})},
                       "strata":{k:group(k) for k in STRATA},
                       "worst_cases":sorted(rows,key=lambda x:(-x["hallucinated"],-x["field_fn"],-x["field_fp"]))}
    return {"split":split,"acceptance_candidate":False,"manifest_sha256":sha,"engines":results}

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("--manifest-sha",required=True)
    p.add_argument("--split",choices=("dev","validation"),default="dev")
    p.add_argument("--exclusions",type=Path)
    source=p.add_mutually_exclusive_group(required=True)
    source.add_argument("--core-dir",type=Path);source.add_argument("--core-command")
    p.add_argument("--timeout",type=int,default=120)
    p.add_argument("--abbyy-dir",type=Path);p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    if a.timeout<=0:p.error("Positive timeout required")
    engines=[("ExtractPDF4J","core",a.core_dir,shlex.split(a.core_command) if a.core_command else None,a.timeout)]
    if a.abbyy_dir: p.error("Use compare_abbyy.py for a provenance-bound ABBYY comparison")
    result=paired(a.manifest,a.manifest_sha,a.split,engines,a.exclusions)
    a.output.write_text(json.dumps(result,indent=2)+"\n")
