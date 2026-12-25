#!/usr/bin/env python3
"""Generate a synthetic 150-DPI GP receipt, invoke a built CLI and assert fields.
Example: python smoke_unified_document.py -- java -jar path/to/cli.jar
Requires Pillow, DejaVuSans and local Tesseract English data. No personal data.
"""
import argparse
import json
from pathlib import Path
import subprocess
import tempfile
from PIL import Image, ImageDraw, ImageFont

EXPECTED = {
    "patient_name": "SAMPLE PERSON",
    "provider": "DR SAMPLE",
    "consultation_date": "25/12/2026",
    "subtotal": "$50.00",
    "tax": "$7.50",
    "total": "$57.50",
    "amount_paid": "$57.50",
    "custom_visit_reference": "TEST-001",
}
LINES = [
    "EXAMPLE GP RECEIPT", "Patient Name: SAMPLE PERSON", "Practitioner: DR SAMPLE",
    "Consultation Date: 25/12/2026", "Subtotal: $50.00", "GST: $7.50",
    "Total amount: $57.50", "Amount received: $57.50", "Custom visit reference: TEST-001",
]

def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--font", default="/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")
    ap.add_argument("command", nargs=argparse.REMAINDER)
    args = ap.parse_args()
    command = args.command[1:] if args.command[:1] == ["--"] else args.command
    if not command:
        ap.error("Supply the built CLI command after --")
    with tempfile.TemporaryDirectory(prefix="extractpdf4j-synthetic-") as tmp:
        image = Image.new("RGB", (1050, 750), "white")
        draw = ImageDraw.Draw(image)
        font = ImageFont.truetype(args.font, 30)
        for i, line in enumerate(LINES):
            draw.text((55, 45+i*67), line, font=font, fill="black")
        pdf = Path(tmp) / "receipt.pdf"
        out = Path(tmp) / "document.json"
        image.save(pdf, resolution=150)
        subprocess.run([*command, str(pdf), "--mode", "OCR", "--ocr", "cli", "--dpi", "150",
                        "--out", str(out)], check=True, timeout=120)
        doc = json.loads(out.read_text())
        actual = {f["key"]: f["value"] for f in doc["pages"][0]["fields"]}
        assert actual == EXPECTED, (actual, EXPECTED)
        assert doc["documentType"] == "MEDICAL_RECEIPT"
        assert not doc["evidence"]["pages"][0]["layout"]["tables"]
        assert any(v["code"] == "SUBTOTAL_PLUS_TAX" and v["status"] == "PASSED"
                   for v in doc["pages"][0]["validations"])
        print("Synthetic GP receipt: 8/8 exact fields; 0 false tables; reconciliation passed.")

if __name__ == "__main__":
    main()
