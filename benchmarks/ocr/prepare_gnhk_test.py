#!/usr/bin/env python3
"""Download a fixed development subset of public GNHK test pages to a local directory.

Source: A. W. C. Lee, J. Chung, M. Lee, GNHK (ICDAR 2021), CC BY 4.0.
https://github.com/GoodNotes/GNHK-dataset
Mirror: https://huggingface.co/datasets/radhakrishnadeshpande/gnhk-pagelevel
No photographs or transcriptions are checked into this repository. The original
publisher's annotations are retained; independent review and model-training
contamination checks are still required for accuracy claims.
"""
import argparse
import concurrent.futures
import hashlib
import io
import json
from pathlib import Path
from urllib.parse import urlparse
from urllib.request import urlopen

SOURCE = "radhakrishnadeshpande/gnhk-pagelevel"
REVISION = "0189a76ad06a7df77f21b1fb6fb1fd12414b00f3"
OFFSETS = (0, 28, 56, 84, 112, 140)
IDS = (2, 3, 29, 30, 57, 62, 85, 89, 112, 115, 141, 142)


def transcription(annotations):
    """Only fully handwritten pages without illegible/math/crossed-out labels."""
    if not annotations or any(a["type"] != "H" or a["text"].startswith("%")
                              or not a["text"].strip() for a in annotations):
        return None
    lines = {}
    for word in annotations:
        lines.setdefault(word["line_idx"], []).append(word)
    return "\n".join(" ".join(x["text"] for x in sorted(words, key=lambda x:
                                     min(x["polygon"][k] for k in ("x0", "x1", "x2", "x3"))))
                     for _, words in sorted(lines.items()))


def get_cases(offset, output):
    from PIL import Image
    url = ("https://datasets-server.huggingface.co/rows?dataset=radhakrishnadeshpande%2Fgnhk-pagelevel"
           f"&config=default&split=test&offset={offset}&length=8")
    with urlopen(url, timeout=90) as response:
        rows = json.load(response)["rows"]
    cases = []
    for entry in rows:
        if entry["row_idx"] not in IDS:
            continue
        row = entry["row"]
        label = transcription(json.loads(row["annotations"]))
        if label is None:
            raise ValueError("Frozen source annotation is no longer eligible")
        image_url = row["image"]["src"]
        parsed = urlparse(image_url)
        if parsed.scheme != "https" or parsed.hostname != "datasets-server.huggingface.co" or REVISION not in parsed.path:
            raise ValueError("Unexpected mirror revision or image source; do not silently replace inputs")
        with urlopen(image_url, timeout=90) as response:
            data = response.read(30_000_001)
        if len(data) > 30_000_000:
            raise ValueError("Image download exceeds bounded size")
        with Image.open(io.BytesIO(data)) as im:
            im.verify()
        idx = entry["row_idx"]
        path = output / f"gnhk-{idx:03}.jpg"
        path.write_bytes(data)
        cases.append(dict(id=path.stem, image=path.name, sha256=hashlib.sha256(data).hexdigest(),
                          text=label, content="handwritten", mode="full-page", dpi=150,
                          source_family=row["filename"], source_row=idx, source_revision=REVISION,
                          domain="handwriting", language="en", rights_basis="GNHK CC BY 4.0",
                          verification={"status": "publisher-annotated", "reviewer": None}))
    return cases


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--output", type=Path, required=True, help="Private local working directory, outside Git")
    a = p.parse_args()
    a.output.mkdir(parents=True, exist_ok=True)
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
        cases = [c for part in pool.map(lambda o: get_cases(o, a.output), OFFSETS) for c in part]
    if tuple(c["source_row"] for c in cases) != IDS:
        raise ValueError("Frozen selection incomplete")
    frozen=json.loads(Path(__file__).with_name("gnhk_test_hashes.json").read_text(encoding="utf-8"))["sha256"]
    if {c["id"]:c["sha256"] for c in cases} != frozen:
        raise ValueError("Source image bytes differ from the frozen experiment; do not reuse its scores")
    (a.output / "manifest.json").write_text(json.dumps({"dataset": "GNHK public test-split development subset",
        "source": SOURCE, "source_revision": REVISION, "cases": cases}, indent=2) + "\n", encoding="utf-8")
    print(f"Prepared {len(cases)} publisher-annotated pages; no independent accuracy claim.")


if __name__ == "__main__":
    main()
