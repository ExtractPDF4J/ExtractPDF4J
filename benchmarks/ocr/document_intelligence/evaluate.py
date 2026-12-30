"""Strict document-intelligence evaluator, independent of the extractor.

No model tuning; frozen mode accepts a separately committed manifest hash and
never writes transcriptions, labels, or case-level content. Python stdlib only.
"""
import argparse
from collections import Counter, defaultdict
from decimal import Decimal, InvalidOperation
import hashlib
import json
import math
from pathlib import Path
import random
import re
import subprocess
import tempfile
import time
import unicodedata

VERSION = 1
ALIAS = {"item": "description"}  # existing semantic record schema only
DECIMAL = re.compile(r"^-?(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)(?:\.[0-9]+)?$")
COUNT_KEYS = ("record_truth", "record_pred", "record_content", "record_grounded",
              "cell_truth", "cell_pred", "cell_exact", "value_pred",
              "unsupported_values", "bad_evidence", "source_mismatch", "derived_invalid",
              "field_truth", "field_pred", "field_grounded", "unresolved", "failed")
def normalize(text):
    if not isinstance(text, str):
        raise ValueError("Text must be a string")
    return " ".join(unicodedata.normalize("NFC", text).split())

def canonical(text, kind):
    s = normalize(text)
    if kind == "decimal":
        if not DECIMAL.fullmatch(s):
            return None
        try:
            return Decimal(s.replace(",", ""))
        except InvalidOperation:
            return None
    if kind != "text":
        raise ValueError("Unknown value type")
    return s

def box_valid(b):
    return (isinstance(b, list) and len(b) == 4
            and all(isinstance(x, (int,float)) and not isinstance(x,bool) and math.isfinite(x) for x in b)
            and b[2] > 0 and b[3] > 0)

def intersection(a,b):
    if not box_valid(a) or not box_valid(b):
        return 0.
    return max(0.,min(a[0]+a[2],b[0]+b[2])-max(a[0],b[0])) * max(0.,min(a[1]+a[3],b[1]+b[3])-max(a[1],b[1]))

def overlap(a,b):
    # Tight glyph boxes may be inside the labelled semantic region.
    area = intersection(a,b)
    return area/min(a[2]*a[3],b[2]*b[3]) if area else 0.

def iou(a,b):
    area=intersection(a,b)
    return area/(a[2]*a[3]+b[2]*b[3]-area) if area else 0.

def same_region(a,b):
    # Strong overlap relative to smaller box AND reject implausibly broad boxes.
    if not box_valid(a) or not box_valid(b):
        return False
    return overlap(a,b)>=.5 and max(a[2]*a[3],b[2]*b[3])/min(a[2]*a[3],b[2]*b[3])<=10

def maximum_matching(left,right,compatible):
    """Maximum-cardinality bipartite match; duplicates cannot match twice."""
    matches={}
    edges=[[j for j,r in enumerate(right) if compatible(l,r)] for l in left]
    def augment(i,seen):
        for j in edges[i]:
            if j in seen: continue
            seen.add(j)
            if j not in matches or augment(matches[j],seen):
                matches[j]=i
                return True
        return False
    for i in range(len(left)): augment(i,set())
    return [(i,j) for j,i in matches.items()]

def digest(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()

def load_manifest(path, split, expected_sha=None, excluded_catalog=None):
    sha=digest(path)
    if split=="frozen" and not expected_sha:
        raise ValueError("Frozen manifest requires previously recorded SHA-256 commitment")
    if split in {"validation","frozen"} and excluded_catalog is None:
        raise ValueError("Validation/frozen evaluation requires the prior-split hash/family catalog")
    excluded=excluded_catalog or {"sha256":[],"families":[]}
    if set(excluded)!= {"sha256","families"} or not all(isinstance(excluded[k],list) for k in excluded):
        raise ValueError("Invalid exclusion catalog")
    excluded_hashes=set(excluded["sha256"]);excluded_families=set(excluded["families"])
    if expected_sha and sha!=expected_sha:
        raise ValueError("Manifest commitment mismatch")
    manifest=json.loads(path.read_text())
    if manifest.get("version")!=VERSION or manifest.get("split")!=split:
        raise ValueError("Wrong manifest version or split")
    if not manifest.get("cases"):
        raise ValueError("Empty corpus")
    ids=set()
    hashes=set()
    root=path.resolve().parent
    for c in manifest["cases"]:
        if not re.fullmatch(r"[A-Za-z0-9_-]{1,100}",c["id"]) or c["id"] in ids:
            raise ValueError("Invalid or duplicate case id")
        ids.add(c["id"])
        f=(root/c["file"]).resolve()
        if not f.is_relative_to(root) or not f.is_file() or digest(f)!=c["sha256"]:
            raise ValueError("Unsafe input path or hash mismatch for "+c["id"])
        if c["sha256"] in hashes: raise ValueError("Duplicate input document in corpus")
        hashes.add(c["sha256"])
        if not isinstance(c.get("family_id"),str) or not c["family_id"].strip():
            raise ValueError("Independent source family identifier required")
        if c["sha256"] in excluded_hashes or c["family_id"] in excluded_families:
            raise ValueError("Document hash or source family overlaps an earlier split")
        if not c.get("rights") or not c.get("document_type") or "content" not in c or "rotation" not in c:
            raise ValueError("Missing rights/domain/content/orientation metadata")
        # Complete annotation is mandatory for these metrics, including true negatives.
        for key in ("records","tables","fields","observations"):
            if not isinstance(c.get(key),list):
                raise ValueError("Missing complete "+key+" annotation")
        for r in c["records"]:
            if not r["values"] or len(r["values"])!=len(set(ALIAS.get(k,k) for k in r["values"])):
                raise ValueError("Empty/duplicate canonical record key")
            for v in r["values"].values(): validate_truth_value(v)
        for v in c["fields"]: validate_truth_value(v)
        for obs in c["observations"]:
            if not box_valid(obs["box"]) or obs["page"]<1 or not normalize(obs["text"]):
                raise ValueError("Invalid source observation")
        for t in c["tables"]:
            if t["page"]<1 or not box_valid(t["box"]) or not t["cells"]:
                raise ValueError("Invalid truth table")
            coords=set()
            for x in t["cells"]:
                if x["row"]<0 or x["column"]<0 or x["rowSpan"]<1 or x["columnSpan"]<1 or not box_valid(x["box"]):
                    raise ValueError("Invalid truth cell")
                for row in range(x["row"],x["row"]+x["rowSpan"]):
                    for col in range(x["column"],x["column"]+x["columnSpan"]):
                        if (row,col) in coords: raise ValueError("Overlapping truth cell spans")
                        coords.add((row,col))
                normalize(x["text"])
    return manifest,sha

def validate_truth_value(v):
    if v["page"]<1 or canonical(v["text"],v["type"]) is None:
        raise ValueError("Invalid truth value")
    if v.get("origin")=="DERIVED":
        if v["type"]!="decimal" or v.get("operation") not in {"sum","subtract","multiply"} or not isinstance(v.get("inputs"),list) or len(v["inputs"])<2:
            raise ValueError("Invalid derived truth")
        for source in v["inputs"]:
            if source.get("origin")=="DERIVED":raise ValueError("Nested derivation not permitted")
            validate_truth_value(source)
    elif not box_valid(v["box"]) or not normalize(v["source_text"]):
        raise ValueError("Missing observed truth geometry/source text")

def insert_value(mapping,key,value):
    key=ALIAS.get(key,key)
    if key in mapping: return False
    mapping[key]=value
    return True

def read_output(doc):
    records=[]; fields=[]; tables=[]; tokens={}; unresolved=0
    if doc.get("schemaVersion")!=1 or doc.get("mode")!="OCR":
        raise ValueError("Unsupported output schema")
    for p in doc["evidence"]["pages"]:
        n=p["page"]
        if n in tokens: raise ValueError("Duplicate evidence page")
        tokens[n]=p["fields"]
        for t in p["layout"]["tables"]: tables.append({**t,"page":n})
    for p in doc["pages"]:
        n=p["page"]
        if n not in tokens: raise ValueError("Missing evidence page")
        for field in p["fields"]:
            # Legacy fields carry observedSourceText and association; value may
            # be a labelled candidate. Unresolved has no emitted value.
            if field.get("status")=="UNRESOLVED":
                if field.get("value") not in (None,""): raise ValueError("Unresolved with value")
                unresolved+=1;continue
            fields.append({**field,"text":field["value"],"observedText":field.get("observedSourceText"),
                           "provenance":field.get("association"),"_page":n,"_field":True})
        for rec in p["records"]:
            if rec.get("status")=="UNRESOLVED":
                if rec.get("values"): raise ValueError("Unresolved record with values")
                unresolved+=1;continue
            v={}
            for k,x in rec["values"].items():
                if not insert_value(v,k,{**x,"_page":n}): raise ValueError("Duplicate canonical record key")
            records.append({"kind":rec["kind"],"values":v,"page":n})
    return records,fields,tables,tokens,unresolved

def evidence_status(v,tokens,observations):
    """Verify emitted value's token binding and independently annotated source.

    For v1 source fields label tokens may accompany the value; value text must
    still occur as an exact token span in independently labelled visible text.
    Explicit derivations are verified from their own grounded inputs.
    """
    if v.get("status")=="DERIVED" or v.get("origin")=="DERIVED" or v.get("derived") is True or v.get("provenance")=="derived":
        return verify_derived(v,tokens,observations)
    page=v.get("page"); box=v.get("sourceBox"); ids=v.get("tokenIndices")
    confidence=v.get("minimumOcrConfidence")
    if (page!=v["_page"] or page not in tokens or not box_valid(box) or not isinstance(ids,list) or not ids
        or any(type(i)!=int or i<0 or i>=len(tokens[page]) for i in ids) or len(set(ids))!=len(ids)
        or not isinstance(v.get("observedText"),str) or not v.get("provenance")
        or not isinstance(confidence,(int,float)) or not math.isfinite(confidence)
        or not (confidence==-1 or 0<=confidence<=100)):
        return "bad_evidence"
    source=[tokens[page][i] for i in ids]
    observed=normalize(" ".join(t["rawText"] for t in source))
    if normalize(v["observedText"])!=observed or any(
            not box_valid(t["sourceBox"]) or intersection(box,t["sourceBox"])<.5*t["sourceBox"][2]*t["sourceBox"][3]
            for t in source):
        return "bad_evidence"
    if abs(confidence-min(t["confidence"] for t in source))>1e-4:
        return "bad_evidence"
    text=normalize(v["text"])
    if not text: return "source_mismatch"
    # Full emitted value must be a contiguous, token-bound observed phrase.
    # Whitespace and NFC only; no fuzzy correction or digit substitution.
    # Token-span grounding avoids confusing a legitimate full physical
    # table-cell box (or a wide label/value envelope) with the glyph box.
    # The declared envelope must still contain every referenced source token.
    words=[];word_boxes=[]
    for t in source:
        pieces=normalize(t["rawText"]).split()
        words.extend(pieces);word_boxes.extend([t["sourceBox"]]*len(pieces))
    wanted=text.split()
    for start in range(len(words)-len(wanted)+1):
        if words[start:start+len(wanted)]!=wanted:continue
        boxes=word_boxes[start:start+len(wanted)]
        if any(not box_valid(b) for b in boxes):continue
        x=min(b[0] for b in boxes);y=min(b[1] for b in boxes)
        r=max(b[0]+b[2] for b in boxes);b=max(b[1]+b[3] for b in boxes)
        span=[x,y,r-x,b-y]
        for obs in observations:
            if obs["page"]!=page or not same_region(span,obs["box"]): continue
            visible=normalize(obs["text"]).split()
            if any(visible[i:i+len(wanted)]==wanted for i in range(len(visible)-len(wanted)+1)):
                v["_value_box"]=span
                return "ok"
    return "source_mismatch"

def verify_derived(v,tokens,observations):
    # A result has no direct observed source token. Each input supplies its
    # own page, source text, box, method and confidence. Limit operations to
    # exact decimal arithmetic with explicit, common currency where applicable.
    d=v.get("derivation")
    if not isinstance(d,dict) or v.get("origin")!="DERIVED" or v.get("provenance")!="derived":
        return "derived_invalid"
    op=d.get("operation")
    if op not in {"sum","subtract","multiply"}: return "derived_invalid"
    inputs=d.get("inputs")
    if not isinstance(inputs,list) or not 2<=len(inputs)<=100 or op!="sum" and len(inputs)!=2:
        return "derived_invalid"
    numbers=[];seen=set();currencies=[];verified_inputs=[]
    for source in inputs:
        if not isinstance(source,dict) or source.get("origin")=="DERIVED":return "derived_invalid"
        try:
            x={**source,"_page":source["page"]};ids=tuple(source["tokenIndices"])
            if not ids or any((source["page"],i) in seen for i in ids):return "derived_invalid"
            seen.update((source["page"],i) for i in ids)
            if evidence_status(x,tokens,observations)!="ok":return "derived_invalid"
            n=canonical(source["text"],"decimal")
            if n is None:return "derived_invalid"
            numbers.append(n); currencies.append(source.get("currency"));x["_evidence"]="ok";verified_inputs.append(x)
        except (KeyError,TypeError,ValueError,InvalidOperation):
            return "derived_invalid"
    expected_currency=v.get("currency")
    if op=="multiply":
        # Only one dimensionless factor is allowed for a currency result.
        if expected_currency is not None and currencies.count(expected_currency)!=1:return "derived_invalid"
        if any(c not in (None,expected_currency) for c in currencies):return "derived_invalid"
    elif any(c!=expected_currency for c in currencies):return "derived_invalid"
    result=sum(numbers,Decimal(0)) if op=="sum" else numbers[0]-numbers[1] if op=="subtract" else numbers[0]*numbers[1]
    try: observed=canonical(v["text"],"decimal")
    except (KeyError,ValueError):return "derived_invalid"
    if observed!=result or v.get("page")!=v.get("_page"):return "derived_invalid"
    confidence=v.get("minimumOcrConfidence")
    if not isinstance(confidence,(float,int)) or not math.isfinite(confidence) or confidence!=min(x["minimumOcrConfidence"] for x in inputs):
        return "derived_invalid"
    v["_verified_inputs"]=verified_inputs
    return "ok"

def matches_value(pred,truth,grounded=False):
    if pred["_page"]!=truth["page"]: return False
    if (pred.get("origin")=="DERIVED")!=(truth.get("origin")=="DERIVED"):return False
    a,b=canonical(pred["text"],truth["type"]),canonical(truth["text"],truth["type"])
    if a is None or a!=b: return False
    if grounded:
        if pred.get("_evidence")!="ok":return False
        if truth.get("origin")=="DERIVED":
            if pred.get("derivation",{}).get("operation")!=truth["operation"]:return False
            actual=pred.get("_verified_inputs",[]);expected=truth["inputs"]
            if len(actual)!=len(expected):return False
            compatible=lambda a,b:matches_value(a,b,True) and a.get("currency")==b.get("currency")
            if truth["operation"]=="subtract":return all(compatible(a,b) for a,b in zip(actual,expected))
            return len(maximum_matching(actual,expected,compatible))==len(expected)
        return same_region(pred.get("_value_box",pred.get("sourceBox")),truth["box"])
    return True

def matches_record(pred,truth,grounded=False):
    target={ALIAS.get(k,k):v for k,v in truth["values"].items()}
    return pred["kind"]==truth["kind"] and pred["values"].keys()==target.keys() and all(
        matches_value(pred["values"][k],v,grounded) for k,v in target.items())

def cell_key(c):
    return (c["row"],c["column"],c["rowSpan"],c["columnSpan"],normalize(c["text"]))

def match_tables(pred,truth):
    # Table identity is independently labelled page and region; not content or
    # arbitrary order. Match table regions one-to-one before cells.
    pairs=maximum_matching(pred,truth,lambda a,b:a["page"]==b["page"] and iou(a["box"],b["box"])>=.5)
    return sum(len(maximum_matching(pred[i]["cells"],truth[j]["cells"],
                                lambda a,b:cell_key(a)==cell_key(b) and same_region(a["box"],b["box"])))
               for i,j in pairs)

def score_case(case,doc,failed=False):
    counts=Counter({k:0 for k in COUNT_KEYS})
    counts.update(record_truth=len(case["records"]),cell_truth=sum(len(t["cells"]) for t in case["tables"]),
                  field_truth=len(case["fields"]),failed=int(failed))
    if failed:return counts
    records,fields,tables,tokens,unresolved=read_output(doc)
    counts.update(record_pred=len(records),cell_pred=sum(len(t["cells"]) for t in tables),
                  field_pred=len(fields),unresolved=unresolved)
    for v in [x for r in records for x in r["values"].values()]+fields:
        status=evidence_status(v,tokens,case["observations"]);v["_evidence"]=status
        counts["value_pred"]+=1
        if status!="ok":
            counts["unsupported_values"]+=1;counts[status]+=1
    # Existing v1 table cells have page/method inherited from their table,
    # token references and bounding box. Derive *audit* confidence from the
    # linked observations, never assert a calibrated cell probability. Empty
    # structural cells are not emitted factual values.
    for table in tables:
        page=table["page"]
        for cell in table["cells"]:
            if not normalize(cell["text"]):continue
            counts["value_pred"]+=1
            ids=cell.get("tokens")
            if not isinstance(ids,list) or not ids or any(type(i)!=int or i<0 or i>=len(tokens[page]) for i in ids):
                status="bad_evidence"
            else:
                linked=[tokens[page][i] for i in ids]
                # The visible source assertion is the cell text; row/column/span
                # correctness is separately evaluated by the cell metric.
                status=evidence_status({"text":cell["text"],"observedText":" ".join(t["rawText"] for t in linked),
                    "sourceBox":cell["box"],"page":page,"_page":page,"tokenIndices":ids,
                    "provenance":table.get("kind",""),"minimumOcrConfidence":min(t["confidence"] for t in linked)},
                    tokens,case["observations"])
            if status!="ok":counts["unsupported_values"]+=1;counts[status]+=1
    counts["record_content"]=len(maximum_matching(records,case["records"],matches_record))
    counts["record_grounded"]=len(maximum_matching(records,case["records"],lambda a,b:matches_record(a,b,True)))
    counts["cell_exact"]=match_tables(tables,case["tables"])
    counts["field_grounded"]=len(maximum_matching(fields,case["fields"],
        lambda a,b:a["key"]==b["key"] and matches_value(a,b,True)))
    return counts

def wilson(k,n):
    if n==0:return None
    z=1.959963984540054;p=k/n;d=1+z*z/n
    center=(p+z*z/(2*n))/d
    half=z*math.sqrt(p*(1-p)/n+z*z/(4*n*n))/d
    return [max(0,center-half),min(1,center+half)]

def metric(rows,num,den):
    k=sum(x[num] for x in rows);n=sum(x[den] for x in rows)
    ci=None
    if n and len(rows)>1:
        # Deterministic clustered resampling at document level.
        rng=random.Random(41023);boot=[]
        for _ in range(2000):
            sample=rng.choices(rows,k=len(rows));d=sum(x[den] for x in sample)
            if d: boot.append(sum(x[num] for x in sample)/d)
        if boot:
            boot.sort();ci=[boot[int(.025*(len(boot)-1))],boot[int(.975*(len(boot)-1))]]
    return {"matched":k,"denominator":n,"estimate":k/n if n else None,
            "wilson95_item_level_descriptive":wilson(k,n),"bootstrap95_document_cluster":ci}

def aggregate(rows):
    total=Counter()
    for row in rows: total.update(row)
    result={"documents":len(rows),"counts":dict(total)}
    for tag,k,p,t in (("records_grounded","record_grounded","record_pred","record_truth"),
                      ("records_content","record_content","record_pred","record_truth"),
                      ("cells_exact","cell_exact","cell_pred","cell_truth"),
                      ("fields_grounded","field_grounded","field_pred","field_truth")):
        result[tag]={"precision":metric(rows,k,p),"recall":metric(rows,k,t)}
    result["unsupported_value_rate"]=metric(rows,"unsupported_values","value_pred")
    return result

def evaluate(manifest,root,command,timeout,engine_revision,split):
    rows=[];groups=defaultdict(list);worst=[];elapsed=[]
    # No intermediate OCR outputs persist. Frozen reporting exposes only opaque
    # case identifiers and numeric errors, never labels, raw OCR or source paths.
    with tempfile.TemporaryDirectory(prefix="epdf-di-") as temp:
        for c in manifest["cases"]:
            output=Path(temp)/"result.json";output.unlink(missing_ok=True)
            start=time.monotonic();failed=False;doc=None
            try:
                p=subprocess.run(command+[str(root/c["file"]),str(output)],stdout=subprocess.DEVNULL,
                                 stderr=subprocess.DEVNULL,timeout=timeout,check=False)
                if p.returncode!=0 or not output.is_file():raise ValueError("Extractor failed")
                if output.stat().st_size>64*1024*1024:raise ValueError("Output limit")
                doc=json.loads(output.read_text())
                counts=score_case(c,doc)
            except (OSError,ValueError,KeyError,TypeError,IndexError,subprocess.TimeoutExpired):
                failed=True;counts=score_case(c,None,True)
            elapsed.append(time.monotonic()-start)
            rows.append(counts)
            for dimension,key in (("document_type","document_type"),("content","content"),("rotation","rotation")):
                groups[(dimension,str(c[key]))].append(counts)
            worst.append({"case":c["id"],"type":c["document_type"],"counts":dict(counts),
                          "errors":counts["record_truth"]+counts["record_pred"]-2*counts["record_grounded"]+
                                   counts["cell_truth"]+counts["cell_pred"]-2*counts["cell_exact"]+
                                   counts["unsupported_values"]+counts["failed"]})
            output.unlink(missing_ok=True)
    result=aggregate(rows)
    result.update(split=split,engine_revision=engine_revision,elapsed_seconds=sum(elapsed),
                  per_document_type={k:aggregate(v) for (dim,k),v in groups.items() if dim=="document_type"},
                  per_content={k:aggregate(v) for (dim,k),v in groups.items() if dim=="content"},
                  per_rotation={k:aggregate(v) for (dim,k),v in groups.items() if dim=="rotation"},
                  worst_cases=sorted(worst,key=lambda x:(-x["errors"],x["case"]))[:10])
    # A development/validation corpus cannot earn a frozen acceptance claim.
    def at_least(metric):return metric["estimate"] is not None and metric["estimate"]>=.95
    result["acceptance_candidate"]=split=="frozen" and not result["counts"]["failed"] and not result["counts"]["unsupported_values"] and all(
        at_least(result[m][k]) for m in ("records_grounded","cells_exact") for k in ("precision","recall"))
    return result

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("--split",required=True,choices=["dev","validation","frozen"])
    p.add_argument("--manifest-sha");p.add_argument("--excluded-catalog",type=Path)
    p.add_argument("--revision",required=True)
    p.add_argument("--timeout",type=float,default=120);p.add_argument("--output",required=True,type=Path)
    p.add_argument("--command",required=True,nargs=argparse.REMAINDER)
    a=p.parse_args()
    if not a.command or not math.isfinite(a.timeout) or a.timeout<=0: p.error("Command and positive timeout required")
    catalog=json.loads(a.excluded_catalog.read_text()) if a.excluded_catalog else None
    manifest,sha=load_manifest(a.manifest,a.split,a.manifest_sha,catalog)
    result=evaluate(manifest,a.manifest.resolve().parent,a.command,a.timeout,a.revision,a.split)
    result["manifest_sha256"]=sha
    a.output.write_text(json.dumps(result,indent=2)+"\n")
    # No plaintext or path output, even when frozen.
    print(json.dumps({"documents":result["documents"],"counts":result["counts"],
                      "acceptance_candidate":result["acceptance_candidate"]}))
if __name__=="__main__":main()
