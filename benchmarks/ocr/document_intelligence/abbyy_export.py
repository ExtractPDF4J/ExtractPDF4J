"""Offline lossless adapter for a licensed evaluator's structured ABBYY export.

This CSV interchange is OUR contract, not a claim about ABBYY's native format.
The evaluator must export every asserted value, including cells and unmatched
roles, from the native product using a preregistered mapping (no ground truth).
"""
import argparse
import csv
import hashlib
import json
from pathlib import Path
from evaluate import box_valid

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def convert(source, export, engine_version, mapping, unit="points", dpi=None):
    if not engine_version.strip():raise ValueError("Exact engine/version required")
    if unit not in {"points","pixels"} or (unit=="pixels" and (not dpi or dpi<=0)):
        raise ValueError("Original-page geometry and explicit DPI required")
    scale=72/dpi if unit=="pixels" else 1
    values=[]
    with export.open(newline="",encoding="utf-8-sig") as f:
        r=csv.DictReader(f)
        if not {"surface","role","state","text","page","x","y","width","height"}<=set(r.fieldnames or []):
            raise ValueError("Missing required export columns")
        for row in r:
            state=row["state"]
            if not row["surface"] or not row["role"]:raise ValueError("Missing source role")
            # Missing/invalid geometry is deliberately preserved as unsupported.
            try:
                page=int(row["page"]);box=[float(row[k])*scale for k in ("x","y","width","height")]
                if not box_valid(box):box=None
            except (ValueError,TypeError):page=None;box=None
            if state=="UNRESOLVED" and row["text"]:raise ValueError("Unresolved output must not assert text")
            values.append({"surface":row["surface"],"role":row["role"],"state":state,
                          "text":row["text"] or None,"page":page,"box":box})
    return {"schemaVersion":1,"inputSha256":digest(source),"values":values,
            "provenance":{"engine":"ABBYY","version":engine_version,"exportSha256":digest(export),
                          "mappingSha256":digest(mapping),"coordinateUnit":unit,"dpi":dpi}}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--source",type=Path,required=True);p.add_argument("--export",type=Path,required=True)
    p.add_argument("--mapping",type=Path,required=True);p.add_argument("--engine-version",required=True)
    p.add_argument("--unit",choices=["points","pixels"],default="points");p.add_argument("--dpi",type=float)
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args();a.output.write_text(json.dumps(convert(a.source,a.export,a.engine_version,a.mapping,a.unit,a.dpi),indent=2,allow_nan=False)+"\n")
if __name__=="__main__":main()
