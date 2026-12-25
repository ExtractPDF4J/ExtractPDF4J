#!/usr/bin/env python3
"""Import genuine, local ABBYY text exports with operator-recorded per-input hashes.

This cannot prove which source was opened by a person; it preserves verifiable
file hashes and the operator's attribution rather than fabricating a run.
"""
import argparse
import json
from pathlib import Path
from benchmark import load_manifest,sha256

def import_results(manifest,run,folder):
    required=("product","version","operator","settings","hardware","license_basis")
    if any(not run.get(k) for k in required):raise ValueError("Missing real run provenance")
    cases={c["id"]:c for c in manifest["cases"]};docs={}
    for record in run.get("exports",[]):
        case_id=record["id"]
        if case_id not in cases or case_id in docs:raise ValueError("Unexpected or repeated case")
        case=cases[case_id];kind=case.get("input_kind","image")
        source_hash=case.get("pdf_sha256") if kind=="image-pdf" else case["sha256"]
        if record["actual_input_sha256"]!=source_hash:raise ValueError("Actual input hash differs: "+case_id)
        path=(folder/record["text_file"]).resolve()
        if not path.is_relative_to(folder.resolve()) or not path.is_file():raise ValueError("Export outside supplied folder")
        if sha256(path)!=record["export_sha256"]:raise ValueError("Export hash differs: "+case_id)
        d={"input_sha256":case["sha256"],"input_kind":kind,"mode":case.get("mode","full-page"),"text":path.read_text(encoding="utf-8-sig"),
           "export_sha256":record["export_sha256"],"actual_input_sha256":record["actual_input_sha256"]}
        if case.get("pdf_sha256"):d["pdf_sha256"]=case["pdf_sha256"]
        if "runtime_seconds" in record:d["runtime_seconds"]=record["runtime_seconds"]
        # Optional structured data must be mapped only from actual operator-exported
        # output, with its own integrity hash and coordinate-system declaration.
        if record.get("structured_file"):
            structured_path=(folder/record["structured_file"]).resolve()
            if not structured_path.is_relative_to(folder.resolve()) or not structured_path.is_file():
                raise ValueError("Structured export outside supplied folder")
            if sha256(structured_path)!=record.get("structured_sha256"):
                raise ValueError("Structured export hash differs: "+case_id)
            structured=json.loads(structured_path.read_text(encoding="utf-8-sig"))
            if set(structured)-{"fields","layout"}:raise ValueError("Unexpected structured export keys")
            d.update(structured)
            d["structured_sha256"]=record["structured_sha256"]
        docs[case_id]=d
    if not docs:raise ValueError("No independent ABBYY exports supplied")
    return {"engine":"abbyy","version":run["product"]+" "+run["version"],"settings":run["settings"],"hardware":run["hardware"],
            "provenance":{"operator":run["operator"],"license_basis":run["license_basis"],"input_hash_attested":True},
            "documents":docs}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("run_metadata",type=Path);p.add_argument("exports",type=Path)
    p.add_argument("--output",type=Path,required=True);p.add_argument("--allow-unverified",action="store_true")
    a=p.parse_args();m=load_manifest(a.manifest,a.allow_unverified)
    r=import_results(m,json.loads(a.run_metadata.read_text()),a.exports)
    a.output.write_text(json.dumps(r,ensure_ascii=False,indent=2)+"\n")
if __name__=="__main__":main()
