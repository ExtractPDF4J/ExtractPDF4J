"""Create hash-checked development sets and score OCR outputs, counting missing text as deletions."""
import argparse
import json
import subprocess
import tempfile
from pathlib import Path

from benchmark import canonical, distance, load_manifest, sha256


def prepare(manifests, handwriting):
    rows = []
    for path in manifests:
        for case in json.loads(path.read_text(encoding="utf-8"))["cases"]:
            if handwriting and (case.get("split"), case.get("crop_kind"), case.get("label")) != (
                    "test", "line", "HANDWRITING"):
                continue
            image = (path.parent / case["image"]).resolve()
            if sha256(image) != case["sha256"]:
                raise ValueError("Image mismatch for " + case["id"])
            rows.append(dict(id=case["id"], image=str(image), sha256=case["sha256"],
                             text=case["text"], mode="single-line" if handwriting else "full-page",
                             content="handwritten" if handwriting else "printed"))
    if not rows or len({r["id"] for r in rows}) != len(rows):
        raise ValueError("Expected distinct cases")
    return {"dataset": "development-only", "cases": rows}


def score(cases, engine):
    docs = engine["documents"]
    if set(docs) - {case["id"] for case in cases}:
        raise ValueError("Unexpected document")
    edits = chars = returned = exact = 0
    for case in cases:
        item = docs.get(case["id"])
        if item is not None and (item["input_sha256"] != case["sha256"] or
                                 item["mode"] != case["mode"] or item.get("input_kind","image") != "image"):
            raise ValueError("Input mismatch for " + case["id"])
        expected = canonical(case["text"])
        actual = canonical(item["text"]) if item else ""
        edits += distance(expected, actual)
        chars += len(expected)
        returned += bool(actual)
        exact += expected == actual
    return dict(cases=len(cases), returned=returned, exact=exact, errors=edits,
                characters=chars, cer_percent=round(100 * edits / chars, 2))


def run_java(cases, classpath, version):
    if any(c["mode"] != "full-page" or Path(c["image"]).stem != c["id"]
           or Path(c["image"]).suffix != ".png" for c in cases):
        raise ValueError("Java sweep requires full-page PNG inputs named by case ID")
    docs = {}
    with tempfile.TemporaryDirectory() as out:
        subprocess.run(["java", "-Xmx384m", "-cp", classpath, "DevelopmentSweep", out,
                        *(c["image"] for c in cases)], check=True)
        for case in cases:
            if sha256(case["image"]) != case["sha256"]:
                raise ValueError("Input changed during recognition")
            text = (Path(out) / (case["id"] + ".txt")).read_text(encoding="utf-8")
            docs[case["id"]] = dict(text=text, input_sha256=case["sha256"], mode="full-page")
    return dict(engine="extractpdf4j", version=version, documents=docs)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--prepare", nargs="+", type=Path)
    parser.add_argument("--handwriting", action="store_true")
    parser.add_argument("--results", nargs="+", type=Path)
    parser.add_argument("--java-classpath")
    parser.add_argument("--version")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    if args.prepare:
        args.manifest.write_text(json.dumps(prepare(args.prepare, args.handwriting)), encoding="utf-8")
    cases = load_manifest(args.manifest, True)["cases"]
    if args.java_classpath:
        if not args.version or not args.output:
            parser.error("Java sweep requires --version and --output")
        payload = run_java(cases, args.java_classpath, args.version)
        args.output.write_text(json.dumps(payload), encoding="utf-8")
        print(args.output.name, score(cases, payload))
    for path in args.results or []:
        print(path.name, score(cases, json.loads(path.read_text(encoding="utf-8"))))
