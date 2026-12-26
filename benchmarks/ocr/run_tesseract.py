#!/usr/bin/env python3
"""Run Tesseract against the exact hashed benchmark scans; no gold text is passed to OCR."""
import argparse
import json
import platform
import os
from pathlib import Path
import subprocess
import time
from benchmark import load_manifest

p = argparse.ArgumentParser(description=__doc__)
p.add_argument("manifest", type=Path)
p.add_argument("--output", type=Path, required=True)
p.add_argument("--allow-unverified", action="store_true")
p.add_argument("--language", default="eng")
p.add_argument("--psm",type=int,choices=range(14),default=6)
p.add_argument("--timeout",type=int,default=60)
a = p.parse_args()
if not 1<=a.timeout<=300:p.error("Timeout must be 1..300 seconds")
manifest = load_manifest(a.manifest, a.allow_unverified)
version = subprocess.check_output(["tesseract", "--version"], text=True).splitlines()[0]
result = {"engine": "tesseract", "version": version,
          "settings": {"language": a.language, "psm": a.psm, "oem": 1, "preprocessing": "none"},
          "hardware": {"platform": platform.platform(), "machine": platform.machine(), "logical_cpus": os.cpu_count(), "omp_thread_limit": os.environ.get("OMP_THREAD_LIMIT")},
          "documents": {}, "failures": {}}
for case in manifest["cases"]:
    if case.get("input_kind", "image") != "image":
        raise ValueError("This runner accepts frozen image inputs only; use a matching PDF-capable runner for image-pdf cases")
    start = time.monotonic()
    try:
        process = subprocess.run(["tesseract", str(a.manifest.parent / case["image"]), "stdout", "-l", a.language,
                                  "--psm", str(a.psm), "--oem", "1"], capture_output=True, text=True, timeout=a.timeout, check=True)
        if not process.stdout.strip():raise ValueError("No recognized text")
        result["documents"][case["id"]] = {"input_sha256": case["sha256"], "text": process.stdout,
                                            "mode": case.get("mode", "full-page"), "runtime_seconds": time.monotonic() - start}
    except (subprocess.SubprocessError,OSError,ValueError) as ex:
        result["failures"][case["id"]]=type(ex).__name__
    a.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
