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


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest", type=Path)
    p.add_argument("--output", type=Path, required=True)
    p.add_argument("--allow-unverified", action="store_true")
    p.add_argument("--python", default=sys.executable)
    p.add_argument("--adapter", type=Path, default=Path(__file__).resolve().parents[2] / "tools/ocr_adapters/paddleocr_tsv.py")
    p.add_argument("--language", default="en")
    p.add_argument("--id", default="paddleocr", help="Unique engine arm name for paired comparisons")
    p.add_argument("--det-limit", type=int, default=960)
    p.add_argument("--det-model-dir", type=Path)
    p.add_argument("--rec-model-dir", type=Path)
    p.add_argument("--timeout", type=int, default=120)
    a = p.parse_args()
    if bool(a.det_model_dir) != bool(a.rec_model_dir):
        p.error("Provide both local model directories")
    if not 960 <= a.det_limit <= 1920 or not 1 <= a.timeout <= 600:
        p.error("Invalid bounded detection resolution or timeout")
    manifest = load_manifest(a.manifest, a.allow_unverified)
    version = subprocess.check_output([a.python, "-c", "import importlib.metadata as m; print(' / '.join(f'{p} {m.version(p)}' for p in ('paddleocr','paddlepaddle','paddlex')))"], text=True).strip()
    options = []
    model_hashes = {}
    if a.det_model_dir:
        for kind, directory in (("det", a.det_model_dir), ("rec", a.rec_model_dir)):
            options.extend([f"--{kind}-model-dir", str(directory.resolve())])
            model_hashes[kind] = {n: sha256(directory / n) for n in ("inference.json", "inference.pdiparams", "inference.yml")}
    if a.det_limit != 960:
        options.extend(["--det-limit", str(a.det_limit)])
    result = {"engine": a.id, "version": version,
              "settings": {"language": a.language, "device": "cpu", "cpu_threads": 1, "enable_mkldnn": False,
                           "text_det_limit_side_len": a.det_limit, "text_det_limit_type": "max", "adapter_sha256": sha256(a.adapter),
                           "preprocessing": "none", "model_weight_hashes": model_hashes or "not verified",
                           "model_selection": "provisioned inference.yml" if a.det_model_dir else "PP-OCRv5 language routing"},
              "hardware": {"platform": platform.platform(), "machine": platform.machine(), "logical_cpus": os.cpu_count(), "omp_thread_limit": os.environ.get("OMP_THREAD_LIMIT")},
              "documents": {}, "failures": {}}
    for case in manifest["cases"]:
        if case.get("input_kind", "image") != "image":
            raise ValueError("This runner accepts frozen image inputs only; use a matching PDF-capable runner for image-pdf cases")
        start = time.monotonic()
        try:
            process = subprocess.run([a.python, str(a.adapter), "--image", str(a.manifest.parent / case["image"]),
                                      "--language", a.language, *options], capture_output=True, text=True, timeout=a.timeout, check=True)
            reader = csv.DictReader(io.StringIO(process.stdout), delimiter="\t")
            if not reader.fieldnames or "text" not in reader.fieldnames:
                raise ValueError("Adapter did not produce valid TSV")
            rows = list(reader)
            result["documents"][case["id"]] = {"input_sha256": case["sha256"], "text": "\n".join(r["text"] for r in rows),
                "mode": case.get("mode", "full-page"), "runtime_seconds": time.monotonic() - start}
            print(f"{case['id']}: observed", flush=True)
        except (subprocess.SubprocessError, OSError, ValueError, TypeError) as ex:
            # Failed recognition remains missing and counts as deletions/zero coverage.
            # Do not echo sensitive text or adapter stderr.
            result["failures"][case["id"]] = type(ex).__name__
            print(f"{case['id']}: failed ({type(ex).__name__})", flush=True)
        a.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
