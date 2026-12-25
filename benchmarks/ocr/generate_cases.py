#!/usr/bin/env python3
"""Rebuild explicitly UNREVIEWED synthetic scans. Never generates fake handwriting or ABBYY results."""
import hashlib
import json
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont, ImageFilter

root = Path(__file__).parent
lines = ["DEMO STATEMENT - FICTIONAL DATA", "Date Details Debit Credit Balance",
         "01 Jan Opening balance - - 1000.00", "02 Jan Example shop 12.50 - 987.50",
         "03 Jan Demo credit - 100.00 1087.50", "04 Jan Test fee 2.00 - 1085.50"]
font = ImageFont.load_default(size=25)
base = Image.new("RGB", (1100, 500), "white")
draw = ImageDraw.Draw(base)
for i, text in enumerate(lines): draw.text((40, 35 + i * 65), text, fill="black", font=font)
variants = {"printed-clean": base,
            "printed-blur": base.filter(ImageFilter.GaussianBlur(1.0)),
            "printed-skew-low-contrast": base.convert("L").point(lambda x: int(150 + x * 0.4))
                .convert("RGB").rotate(2, expand=True, fillcolor="white")}
cases = []
for name, image in variants.items():
    png = root / "cases" / (name + ".png")
    image.save(png)
    image.save(png.with_suffix(".pdf"), "PDF", resolution=150)
    cases.append({"id": name, "image": "cases/" + png.name,
                  "sha256": hashlib.sha256(png.read_bytes()).hexdigest(), "mode": "full-page",
                  "content": "printed", "text": "\n".join(lines),
                  "verification": {"status": "unreviewed", "reviewer": None},
                  "note": "Generated reference text must be independently reviewed against the rendered scan."})
(root / "manifest.json").write_text(json.dumps({"dataset": "synthetic-smoke-only-v1", "cases": cases}, indent=2) + "\n")
