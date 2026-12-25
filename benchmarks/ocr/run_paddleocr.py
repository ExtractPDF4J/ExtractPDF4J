#!/usr/bin/env python3
"""Run the optional local PaddleOCR adapter on frozen scans; never pass labels to OCR."""
import argparse
import csv
import io
import json
import platform
import os
from pathlib import Path
import subprocess
import sys
import time
from benchmark import load_manifest, sha256

p = argparse.ArgumentParser(description=__doc__)
p.add_argument("manifest", type=Path)
p.add_argument("--output", type=Path, required=True)
p.add_argument("--allow-unverified", action="store_true")
p.add_argument("--python", default=sys.executable)
p.add_argument("--adapter", type=Path, default=Path(__file__).resolve().parents[2] / "tools/ocr_adapters/paddleocr_tsv.py")
p.add_argument("--language", default="en")
a = p.parse_args()
manifest = load_manifest(a.manifest, a.allow_unverified)
version = subprocess.check_output([a.python, "-c", "import importlib.metadata; print(importlib.metadata.version('paddleocr'))"], text=True).strip()
result = {"engine": "paddleocr", "version": version + " / PP-OCRv5",
          "settings": {"language": a.language, "device": "cpu", "cpu_threads": 1, "enable_mkldnn": False,
                       "text_det_limit_side_len": 960, "text_det_limit_type": "max", "adapter_sha256": sha256(a.adapter),
                       "preprocessing": "none", "model_weight_hashes": "record separately"},
          "hardware": {"platform": platform.platform(), "machine": platform.machine(), "logical_cpus": os.cpu_count(), "omp_thread_limit": os.environ.get("OMP_THREAD_LIMIT")},
          "documents": {}}
for case in manifest["cases"]:
    if case.get("input_kind", "image") != "image":
        raise ValueError("This runner accepts frozen image inputs only; use a matching PDF-capable runner for image-pdf cases")
    start = time.monotonic()
    process = subprocess.run([a.python, str(a.adapter), "--image", str(a.manifest.parent / case["image"]),
                              "--language", a.language], capture_output=True, text=True, timeout=120, check=True)
    rows = list(csv.DictReader(io.StringIO(process.stdout), delimiter="\t"))
    if rows and "text" not in rows[0]:
        raise ValueError("Adapter did not produce valid TSV")
    result["documents"][case["id"]] = {"input_sha256": case["sha256"], "text": "\n".join(r["text"] for r in rows),
        "mode": case.get("mode", "full-page"), "runtime_seconds": time.monotonic() - start}
a.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
