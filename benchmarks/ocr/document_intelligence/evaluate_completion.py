"""Compare two already-built revisions in opt-in advanced mode.
DEV or independently curated VALIDATION only; never frozen acceptance.
Unmodified Phase 1 record/cell scorer and Phase 2 strict assertion audit.
Strict exact cells and new topology diagnostics are reported separately.
"""
import argparse
from collections import Counter, defaultdict
import json
import os
from pathlib import Path
import re
import signal
import subprocess
import tempfile
import sys

from evaluate import (load_manifest, score_case, aggregate, match_tables, cell_key,
                      maximum_matching, same_region, iou, metric, box_valid)
from audit_evidence import audit
from evaluate_spatial import summarize

def strict_cells(case, strict):
    """Count only observed cells or explicit empty structural slots. Unknown
    content is a missing prediction, never an empty-string exact match."""
    nodes={n["id"]:n for n in strict["graph"]["nodes"]}
    tables={n["id"]:{"page":n["page"],"box":n["sourceBox"],"cells":[]}
            for n in nodes.values() if n["kind"]=="TABLE"}
    seen=set()
    for c in strict["cells"]:
        cid=c["id"];parent=cid.rsplit("/cell/",1)[0]
        if cid in seen or cid not in nodes or parent not in tables or nodes[cid]["kind"]!="CELL":
            raise ValueError("Missing or duplicate strict cell topology")
        seen.add(cid);n=nodes[cid];v=c["assertion"]
        if n["page"]!=c["page"] or tables[parent]["page"]!=c["page"]:
            raise ValueError("Foreign cell page")
        for prop in ("row","column","rowSpan","columnSpan"):
            if int(n["attributes"][prop])!=c[prop]:raise ValueError("Conflicting strict cell span")
        if v["state"]=="OBSERVED":
            value=v["observedText"]
        elif (v["state"]=="UNRESOLVED" and v["reason"]=="ABSENT_VALUE" and
              not v["evidenceRefs"] and not n["evidenceRefs"] and v.get("candidateNotAsserted") is None):
            value=""
        else:continue
        tables[parent]["cells"].append({**c,"text":value,"box":n["sourceBox"]})
    predictions=list(tables.values())
    return {"strict_cell_pred":sum(len(t["cells"]) for t in predictions),
            "strict_cell_truth":sum(len(t["cells"]) for t in case["tables"]),
            "strict_cell_exact":match_tables(predictions,case["tables"])}

def topology(case, legacy, strict):
    """Optional independently annotated structural targets, kept apart
    from the frozen record/primary-table metric definitions."""
    out=Counter();nodes={n["id"]:n for n in strict["graph"]["nodes"]}
    if "nested_tables" in case:
        truth=case["nested_tables"]
        pred=[{**t,"page":p["page"]} for p in legacy["evidence"]["pages"] for t in p["layout"].get("nestedTables",[])]
        pairs=maximum_matching(pred,truth,lambda a,b:a["page"]==b["page"] and iou(a["box"],b["box"])>=.5
                              and iou(a["parentTable"],b["parentTable"])>=.5 and iou(a["parentCell"],b["parentCell"])>=.5)
        out.update(nested_pred=len(pred),nested_truth=len(truth),nested_matched=len(pairs),
                   nested_cell_pred=sum(len(t["cells"]) for t in pred),nested_cell_truth=sum(len(t["cells"]) for t in truth),
                   nested_cell_exact=sum(len(maximum_matching(pred[i]["cells"],truth[j]["cells"],
                       lambda a,b:cell_key(a)==cell_key(b) and same_region(a["box"],b["box"]))) for i,j in pairs))
    if "continuations" in case:
        truth=case["continuations"];pred=[];possible=0
        for e in strict["graph"]["edges"]:
            if e["relation"]=="POSSIBLE_CONTINUATION":possible+=1
            if e["relation"]=="CONTINUES_TABLE":
                a,b=nodes[e["from"]],nodes[e["to"]]
                pred.append((a,b))
        pairs=maximum_matching(pred,truth,lambda a,b:a[0]["page"]==b["from_page"] and a[1]["page"]==b["to_page"]
                               and iou(a[0]["sourceBox"],b["from_box"])>=.5 and iou(a[1]["sourceBox"],b["to_box"])>=.5)
        out.update(continuation_pred=len(pred),continuation_truth=len(truth),continuation_matched=len(pairs),
                   continuation_possible=possible)
    if "regions" in case:
        truth=case["regions"]
        pred=[n for n in nodes.values() if n["kind"]=="BLOCK" and
              (n["attributes"].get("role")=="SPATIAL_COLUMN" or n["attributes"].get("role","").startswith("LOCAL_ORIENTATION_CW_"))]
        pairs=maximum_matching(pred,truth,lambda a,b:a["page"]==b["page"] and a["attributes"].get("role")==b["role"] and
                              iou(a["sourceBox"],b["box"])>=.5)
        out.update(region_pred=len(pred),region_truth=len(truth),region_matched=len(pairs))
        # Order metric: annotated consecutive column links, not arbitrary
        # order between an upright document and a rotated sidebar.
        mappings={j:pred[i]["id"] for i,j in pairs}
        edges={(e["from"],e["to"]) for e in strict["graph"]["edges"] if e["relation"]=="READING_ORDER"}
        order=[(i,i+1) for i in range(len(truth)-1) if truth[i]["role"]==truth[i+1]["role"]=="SPATIAL_COLUMN" and truth[i]["page"]==truth[i+1]["page"]]
        out.update(order_truth=len(order),order_matched=sum(mappings.get(i)!=None and (mappings[i],mappings.get(j)) in edges for i,j in order))
    return dict(out)

def validate_extras(case):
    for n in case.get("nested_tables",[]):
        if n["page"]<1 or not all(box_valid(n[k]) for k in ("box","parentTable","parentCell")) or not n["cells"]:
            raise ValueError("Invalid nested annotation")
        coords=set()
        for c in n["cells"]:
            if not box_valid(c["box"]) or c["row"]<0 or c["column"]<0 or c["rowSpan"]<1 or c["columnSpan"]<1:
                raise ValueError("Invalid nested cell")
            cell_key(c)
            for r in range(c["row"],c["row"]+c["rowSpan"]):
                for col in range(c["column"],c["column"]+c["columnSpan"]):
                    if (r,col) in coords:raise ValueError("Overlapping nested spans")
                    coords.add((r,col))
    for c in case.get("continuations",[]):
        if c["from_page"]<1 or c["to_page"]!=c["from_page"]+1 or not box_valid(c["from_box"]) or not box_valid(c["to_box"]):
            raise ValueError("Invalid continuation truth")
    for r in case.get("regions",[]):
        if r["page"]<1 or not box_valid(r["box"]) or r["role"] not in {"SPATIAL_COLUMN","LOCAL_ORIENTATION_CW_90","LOCAL_ORIENTATION_CW_180","LOCAL_ORIENTATION_CW_270"}:
            raise ValueError("Invalid region truth")

def failure(case):
    strict={"documents":1,"record_truth":len(case["records"]),"grounded_complete_records":0,"observed_values":0,
            "unsupported_values":0,"complete_records":0,"failed":1}
    extra={"strict_cell_pred":0,"strict_cell_exact":0,"strict_cell_truth":sum(len(t["cells"]) for t in case["tables"])}
    if "nested_tables" in case:extra.update(nested_truth=len(case["nested_tables"]),nested_cell_truth=sum(len(t["cells"]) for t in case["nested_tables"]))
    if "continuations" in case:extra["continuation_truth"]=len(case["continuations"])
    if "regions" in case:
        regions=case["regions"];extra["region_truth"]=len(regions)
        extra["order_truth"]=sum(a["page"]==b["page"] and a["role"]==b["role"]=="SPATIAL_COLUMN" for a,b in zip(regions,regions[1:]))
    return dict(score_case(case,None,True)),strict,extra

def full_summary(rows):
    s=summarize(rows);ex=[Counter(r["extra"]) for r in rows];total=sum(ex,Counter())
    s["structural"]={"counts":dict(total)}
    for name,key,p,t in (("strict_cells_exact","strict_cell_exact","strict_cell_pred","strict_cell_truth"),
                          ("nested_tables","nested_matched","nested_pred","nested_truth"),
                          ("nested_cells_exact","nested_cell_exact","nested_cell_pred","nested_cell_truth"),
                          ("continuations","continuation_matched","continuation_pred","continuation_truth"),
                          ("regions","region_matched","region_pred","region_truth")):
        if any(t in r for r in ex):s["structural"][name]={"precision":metric(ex,key,p),"recall":metric(ex,key,t)}
    if any("order_truth" in r for r in ex):s["structural"]["column_order_recall"]=metric(ex,"order_matched","order_truth")
    return s

def run(manifest_path,sha,split,exclusions,commands,revisions,timeout,supplement=None):
    if split not in {"dev","validation"}:raise ValueError("Frozen corpus is not supported by this diagnostic runner")
    if not isinstance(sha,str) or not re.fullmatch(r"[0-9a-f]{64}",sha):raise ValueError("Previously committed manifest SHA-256 required")
    manifest,committed=load_manifest(manifest_path,split,sha,exclusions)
    for case in manifest["cases"]:
        validate_extras(case)
        if supplement:supplement.validate(case)
    root=manifest_path.resolve().parent;rows={key:[] for key in commands}
    with tempfile.TemporaryDirectory(prefix="epdf-advanced-validation-") as tmp:
        for index,case in enumerate(manifest["cases"]):
            for mode in (list(commands) if index%2==0 else list(reversed(commands))):
                old,new=Path(tmp)/"legacy.json",Path(tmp)/"strict.json"
                old.unlink(missing_ok=True);new.unlink(missing_ok=True)
                stats={"return_code":-1,"seconds":timeout,"cpu_seconds":0,"child_peak_rss_kib":0}
                try:
                    args=commands[mode]+[str(root/case["file"]),str(old),str(new)]
                    with subprocess.Popen([sys.executable,str(Path(__file__).with_name("evaluate_spatial.py")),"--child",*args],
                                          stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,text=True,start_new_session=True) as process:
                        try:out,_=process.communicate(timeout=timeout)
                        except subprocess.TimeoutExpired:
                            os.killpg(process.pid,signal.SIGKILL);process.communicate();raise
                        stats=json.loads(out)
                        if process.returncode:raise ValueError("Extractor failed")
                    if old.stat().st_size>64*1024*1024 or new.stat().st_size>64*1024*1024:raise ValueError("Output limit")
                    legacy=json.loads(old.read_text());strict=json.loads(new.read_text())
                    a=dict(score_case(case,legacy));b=dict(audit(case,strict));c={**strict_cells(case,strict),**topology(case,legacy,strict)}
                    semantic=supplement.score(case,strict) if supplement else None
                except (OSError,ValueError,KeyError,IndexError,TypeError,subprocess.TimeoutExpired):
                    a,b,c=failure(case)
                    semantic=supplement.failure(case) if supplement else None
                # In validation, only opaque ordinals and numeric error counts
                # are returned, never private paths, labels, or source text.
                rows[mode].append({"case":case["id"] if split=="dev" else str(index+1),"document_type":case["document_type"],
                                   "rotation":case["rotation"],"resource":stats,"legacy":a,"strict":b,"extra":c})
                if supplement:rows[mode][-1]["semantic"]=semantic
    result={"split":split,"manifest_sha256":committed,"acceptance_candidate":False,"documents":len(manifest["cases"]),
            "revisions":revisions,"modes":{}}
    for mode,cases in rows.items():
        domain=defaultdict(list);rotation=defaultdict(list)
        for c in cases:domain[c["document_type"]].append(c);rotation[str(c["rotation"])].append(c)
        worst=sorted(cases,key=lambda c:(-c["strict"].get("unsupported_values",0),-(c["strict"]["record_truth"]-c["strict"]["grounded_complete_records"]),-(c["extra"]["strict_cell_truth"]-c["extra"]["strict_cell_exact"])))
        result["modes"][mode]={**full_summary(cases),"by_document_type":{k:full_summary(v) for k,v in domain.items()},
                               "by_rotation":{k:full_summary(v) for k,v in rotation.items()},"cases":worst}
        if supplement:
            result["modes"][mode]["semantic"]=supplement.summary(cases)
            for k,v in domain.items():result["modes"][mode]["by_document_type"][k]["semantic"]=supplement.summary(v)
            for k,v in rotation.items():result["modes"][mode]["by_rotation"][k]["semantic"]=supplement.summary(v)
    return result

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("--manifest-sha",required=True)
    p.add_argument("--split",choices=["dev","validation"],default="dev")
    p.add_argument("--exclusion-catalog",type=Path)
    p.add_argument("--output",type=Path,required=True);p.add_argument("--timeout",type=float,default=120)
    p.add_argument("--java",default="java")
    for mode in ("baseline","candidate"):
        p.add_argument("--"+mode+"-cp",required=True);p.add_argument("--"+mode+"-revision",required=True)
    a=p.parse_args()
    if not 1<=a.timeout<=600:p.error("Timeout must be within 1–600 seconds")
    if a.split=="validation" and not a.exclusion_catalog:p.error("Validation requires an exclusion catalog")
    if a.baseline_cp==a.candidate_cp or a.baseline_revision==a.candidate_revision:p.error("Distinct revisions required")
    cmds={k:[a.java,"-Xmx1024m","-cp",getattr(a,k+"_cp"),"DocumentIntelligenceSpatialProbe"] for k in ("baseline","candidate")}
    revisions={k:getattr(a,k+"_revision") for k in cmds}
    r=run(a.manifest,a.manifest_sha,a.split,json.loads(a.exclusion_catalog.read_text()) if a.exclusion_catalog else None,cmds,revisions,a.timeout)
    a.output.write_text(json.dumps(r,indent=2)+"\n")
    print(json.dumps({k:{"legacy":v["legacy"]["counts"],"strict":v["strict"]["counts"],"structural":v["structural"]["counts"],"resource":v["resource"]} for k,v in r["modes"].items()}))
