#!/usr/bin/env python3
"""Offline, paired OCR evaluation. Never manufactures results for an absent engine."""
import argparse
import hashlib
import json
import math
from pathlib import Path
import re


def canonical(text):
    # Whitespace only: never change digits, case, signs, currency or punctuation.
    return re.sub(r"\s+", " ", text).strip()


def distance(a, b):
    previous = list(range(len(b) + 1))
    for i, left in enumerate(a, 1):
        current = [i]
        for j, right in enumerate(b, 1):
            current.append(min(current[-1] + 1, previous[j] + 1,
                               previous[j - 1] + (left != right)))
        previous = current
    return previous[-1]


def sha256(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def load_manifest(path, allow_unverified=False):
    path = Path(path)
    data = json.loads(path.read_text(encoding="utf-8"))
    cases = data["cases"]
    if not cases or len({case["id"] for case in cases}) != len(cases):
        raise ValueError("Cases must be nonempty and have unique IDs")
    for case in cases:
        source = (path.parent / case["image"]).resolve()
        if sha256(source) != case["sha256"]:
            raise ValueError("Input hash mismatch: " + case["id"])
        if case.get("input_kind", "image") == "image-pdf":
            if not case.get("pdf_sha256") or sha256(path.parent / case["pdf"]) != case["pdf_sha256"]:
                raise ValueError("PDF input hash mismatch: " + case["id"])
        verification = case.get("verification", {})
        if verification.get("status") != "human-verified" or not verification.get("reviewer"):
            if not allow_unverified:
                raise ValueError("Ground truth requires human verification: " + case["id"])
    return data


def evaluate(manifest, engines, include_content=True):
    cases = manifest["cases"]
    report = {"normalization": "whitespace only; exact case, signs and punctuation",
              "eligible_for_accuracy_claims": all(c.get("verification", {}).get("status") == "human-verified"
                                                  and c.get("verification", {}).get("reviewer") for c in cases),
              "case_count": len(cases), "engines": {}}
    for name, payload in engines.items():
        if not payload:
            report["engines"][name] = {"status": "not-run", "reason": "No authorized engine output supplied"}
            continue
        if payload.get("engine") != name or not payload.get("version"):
            raise ValueError("Every engine needs its real engine ID and version")
        documents = payload.get("documents", {})
        unknown = set(documents) - {c["id"] for c in cases}
        if unknown:
            raise ValueError("Unknown document IDs in " + name)
        chars = errors = words = word_errors = exact = processed = 0
        fields = field_exact = rows = row_exact = accepted = accepted_correct = 0
        total_seconds = 0.0
        timed = 0
        for case in cases:
            expected = canonical(case["text"])
            doc = documents.get(case["id"])
            actual = ""
            if doc is not None:
                if doc.get("input_sha256") != case["sha256"]:
                    raise ValueError("Engine output is for a different scan: " + case["id"])
                if doc.get("mode", "full-page") != case.get("mode", "full-page"):
                    raise ValueError("Cannot compare region-guided and full-page recognition")
                if doc.get("input_kind", "image") != case.get("input_kind", "image"):
                    raise ValueError("Different input kind: " + case["id"])
                if case.get("pdf_sha256") and doc.get("pdf_sha256") != case["pdf_sha256"]:
                    raise ValueError("Different source PDF: " + case["id"])
                actual = canonical(doc.get("text", ""))
                runtime = doc.get("runtime_seconds")
                if runtime is not None:
                    if isinstance(runtime, bool) or not isinstance(runtime, (int, float)) or not math.isfinite(runtime) or runtime < 0:
                        raise ValueError("Invalid runtime")
                    total_seconds += runtime
                    timed += 1
                processed += 1
            chars += len(expected); errors += distance(expected, actual)
            expected_words, actual_words = expected.split(), actual.split()
            words += len(expected_words); word_errors += distance(expected_words, actual_words)
            exact += expected == actual
            predictions = {} if doc is None else doc.get("fields", {})
            for row in case.get("rows", []):
                rows += 1
                correct_row = True
                for field_id, value in row.items():
                    fields += 1
                    predicted = predictions.get(field_id, {})
                    correct = predicted.get("text") == value
                    field_exact += correct; correct_row &= correct
                    if predicted.get("accepted") is True:
                        accepted += 1; accepted_correct += correct
                row_exact += correct_row
        from layout_metrics import evaluate_layout
        report["engines"][name] = {
            "status": "measured", "version": payload["version"], "settings": payload.get("settings"),
            "hardware": payload.get("hardware"), "processed": processed,
            "coverage": processed / len(cases), "character_error_rate": errors / max(1, chars),
            "word_error_rate": word_errors / max(1, words), "document_exact_accuracy": exact / len(cases),
            "field_count": fields, "field_exact_accuracy": field_exact / fields if fields else None,
            "row_exact_accuracy": row_exact / rows if rows else None,
            "accepted_field_accuracy": accepted_correct / accepted if accepted else None,
            "accepted_field_coverage": accepted / fields if fields else None,
            "runtime_seconds": total_seconds if timed == len(cases) else None,
            "timing_coverage": timed / len(cases),
            "layout": evaluate_layout(cases,documents),
        }
    measured = [r for r in report["engines"].values() if r["status"] == "measured"]
    report["paired_comparison_complete"] = len(measured) >= 2 and all(r["coverage"] == 1 for r in measured)
    if include_content:
        report["by_content"] = {}
        for content in sorted({c.get("content", "unspecified") for c in cases}):
            selected = [c for c in cases if c.get("content", "unspecified") == content]
            ids = {c["id"] for c in selected}
            subset = {name: None if not payload else {**payload, "documents": {
                key: doc for key, doc in payload.get("documents", {}).items() if key in ids}}
                for name, payload in engines.items()}
            report["by_content"][content] = evaluate({"cases": selected}, subset, False)["engines"]
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--engine", action="append", default=[], metavar="ID=RESULT.json")
    parser.add_argument("--expect-engine", action="append", default=["abbyy"])
    parser.add_argument("--allow-unverified", action="store_true", help="Development only; report remains ineligible for accuracy claims")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    manifest = load_manifest(args.manifest, args.allow_unverified)
    engines = {name: None for name in args.expect_engine}
    for spec in args.engine:
        name, path = spec.split("=", 1)
        if engines.get(name) is not None:
            raise ValueError("Duplicate engine output: " + name)
        engines[name] = json.loads(Path(path).read_text(encoding="utf-8"))
    report = evaluate(manifest, engines)
    args.output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print("Report written; ABBYY is not measured unless actual authorized output was supplied.")


if __name__ == "__main__":
    main()
