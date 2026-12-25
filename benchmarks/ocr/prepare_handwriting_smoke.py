#!/usr/bin/env python3
"""Prepare a tiny, unreviewed handwriting smoke set from a specific public vendor example."""
import argparse
import hashlib
import json
from pathlib import Path
from PIL import Image, ImageFilter

SOURCE_SHA256 = "a00a5fe0302f72d1f6de2a13b64a6aaaab5f35de2cdda2581d49a6d578053118"
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("image", type=Path)
p.add_argument("--output", type=Path, required=True)
a = p.parse_args()
if hashlib.sha256(a.image.read_bytes()).hexdigest() != SOURCE_SHA256:
    raise ValueError("Unexpected source photo; these reference labels apply only to the documented vendor sample")
a.output.mkdir(parents=True, exist_ok=True)
with Image.open(a.image) as photo:
    source = photo.convert("RGB")
# Short reference excerpts; no source image or full document is redistributed.
references = [("line-one", (55, 134, 455, 191), "Hold fast to dreams"),
              ("line-two", (60, 189, 410, 246), "For if dreams die")]
cases = []
for name, box, text in references:
    crop = source.crop(box)
    variants = [("original", crop), ("blur", crop.filter(ImageFilter.GaussianBlur(0.7))),
                ("skew", crop.rotate(2, resample=Image.Resampling.BICUBIC, expand=True, fillcolor="white"))]
    for condition, image in variants:
        path = a.output / (name + "-" + condition + ".png")
        image.save(path)
        cases.append({"id": name + "-" + condition, "image": path.name,
            "sha256": hashlib.sha256(path.read_bytes()).hexdigest(), "text": text, "content": "handwritten",
            "verification": {"status": "unreviewed", "reviewer": None},
            "note": "Assistant visually checked this short excerpt; independent human verification is still required."})
(a.output / "manifest.json").write_text(json.dumps({"dataset": "public-calligraphy-smoke-only-v1", "cases": cases}, indent=2) + "\n", encoding="utf-8")
print("Prepared six related crops, not a representative accuracy benchmark.")
