#!/usr/bin/env python3
"""Import actual local ABBYY text exports. Does not run or impersonate ABBYY."""
import argparse
import json
from pathlib import Path
from benchmark import load_manifest

p = argparse.ArgumentParser(description=__doc__)
p.add_argument("manifest", type=Path)
p.add_argument("exports", type=Path, help="UTF-8 CASE_ID.txt files exported by ABBYY from these exact scans")
p.add_argument("--product-version", required=True)
p.add_argument("--output", type=Path, required=True)
p.add_argument("--allow-unverified", action="store_true")
a = p.parse_args()
manifest = load_manifest(a.manifest, a.allow_unverified)
result = {"engine": "abbyy", "version": a.product_version, "documents": {}}
for case in manifest["cases"]:
    path = a.exports / (case["id"] + ".txt")
    if path.exists():
        result["documents"][case["id"]] = {"input_sha256": case["sha256"], "input_kind": case.get("input_kind","image"), "pdf_sha256":case.get("pdf_sha256"), "mode": case.get("mode", "full-page"),
                                           "text": path.read_text(encoding="utf-8-sig")}
if not result["documents"]:
    raise SystemExit("No ABBYY exports found; no comparison result generated")
a.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
