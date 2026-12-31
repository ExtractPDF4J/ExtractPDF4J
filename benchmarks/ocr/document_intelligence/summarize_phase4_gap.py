"""Combine paired developer reports without replacing original metrics.
Persist exact per-case counts and full per-type, rotation and combined
summaries. Raw calibration outcomes remain in original generated reports."""
import argparse,json
from collections import defaultdict
from pathlib import Path
from evaluate_completion import full_summary
from evaluate_semantic import summary

def combine(paths):
    reports=[json.loads(p.read_text()) for p in paths]
    if any(r["split"]!="dev" or r["acceptance_candidate"] or set(r["modes"])!={"baseline","candidate"} for r in reports):
        raise ValueError("Expected paired dev reports only")
    if len({tuple(sorted(r["revisions"].items())) for r in reports})!=1:raise ValueError("Different revisions")
    output={"split":"dev","acceptance_candidate":False,"revisions":reports[0]["revisions"],
            "documents":sum(r["documents"] for r in reports),"manifests":[{"report":p.name,"sha256":r["manifest_sha256"],"documents":r["documents"]} for p,r in zip(paths,reports)],"modes":{}}
    def summarize(rows):return {**full_summary(rows),"semantic":summary(rows)}
    for mode in ("baseline","candidate"):
        rows=[];types=defaultdict(list);rotations=defaultdict(list)
        for path,r in zip(paths,reports):
            for item in r["modes"][mode]["cases"]:
                row={**item,"corpus":path.stem,"semantic":{k:v for k,v in item["semantic"].items() if k!="calibration_samples"}}
                rows.append(row);types[row["document_type"]].append(row);rotations[str(row["rotation"])].append(row)
        if len(rows)!=output["documents"] or len({(r["corpus"],r["case"]) for r in rows})!=len(rows):raise ValueError("Lost or duplicate cases")
        worst=sorted(rows,key=lambda r:(-r["strict"].get("unsupported_values",0),-(r["strict"]["record_truth"]-r["strict"]["grounded_complete_records"]),-(r["extra"]["strict_cell_truth"]-r["extra"]["strict_cell_exact"])))
        output["modes"][mode]={**summarize(rows),"by_document_type":{k:summarize(v) for k,v in types.items()},
                               "by_rotation":{k:summarize(v) for k,v in rotations.items()},"cases":worst}
    return output

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("reports",type=Path,nargs="+");p.add_argument("--output",type=Path,required=True)
    a=p.parse_args();r=combine(a.reports)
    for mode,values in r["modes"].items():
        for group in ("by_document_type","by_rotation"):
            p=a.output.with_name(a.output.stem+"-"+mode+"-"+group+".json")
            p.write_text(json.dumps(values.pop(group),separators=(",",":"))+"\n")
        values["worst_cases"]=[{"corpus":c["corpus"],"case":c["case"],"strict":c["strict"],"extra":c["extra"],"semantic":c["semantic"]} for c in values.pop("cases")[:10]]
    a.output.write_text(json.dumps(r,separators=(",",":"))+"\n")
