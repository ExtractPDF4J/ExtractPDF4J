#!/usr/bin/env python3
"""Local integration checks against a running service using fictional documents.

Requires Pillow, openpyxl, curl and pdftotext.
Start the service locally, then run:
    python benchmarks/ocr/smoke_service_exports.py http://127.0.0.1:8080
"""
import argparse
import io
import json
import subprocess
import tempfile
from pathlib import Path

import openpyxl
from PIL import Image, ImageDraw, ImageFont

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base_url", help="Running local service base URL")
    parser.add_argument("--font", default="/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")
    args = parser.parse_args()
    endpoint = args.base_url.rstrip("/") + "/api/extract/document"
    with tempfile.TemporaryDirectory(prefix="epdf-service-smoke-") as folder:
        path = Path(folder)
        image = Image.new("RGB", (1050, 750), "white")
        draw = ImageDraw.Draw(image)
        font = ImageFont.truetype(args.font, 32)
        for i, line in enumerate(["INVOICE", "Invoice Number: SYN-000138",
                                  "Invoice Date: 2026-12-20", "Subtotal: $50.00",
                                  "GST: $7.50", "Total: $57.50"]):
            draw.text((45, 40+i*75), line, fill="black", font=font)
        png = path / "test.png"
        image.save(png)
        pdf = path / "test.pdf"
        image.save(pdf, resolution=150)

        def request(source, fmt, extra=()):
            output = path / "response"
            headers = path / "headers"
            command = ["curl", "--noproxy", "*", "-sS", "-D", str(headers), "-o", str(output),
                       "-w", "%{http_code}", "-F", "file=@" + str(source), "-F", "dpi=150",
                       "-F", "format=" + fmt]
            for item in extra:
                command.extend(["-F", item])
            code = subprocess.check_output(command + [endpoint], text=True, timeout=150)
            header_text = headers.read_text().lower()
            assert "cache-control: no-store" in header_text, header_text
            return code, output.read_bytes(), header_text

        code, body, _ = request(png, "json")
        assert code == "200", (code, body[:300])
        document = json.loads(body)
        assert any(f["key"] == "invoice_number" and f["value"] == "SYN-000138"
                   for f in document["pages"][0]["fields"])
        print("PNG → JSON 200, exact invoice number, no-store")
        code, body, headers = request(png, "xlsx")
        assert code == "200" and "spreadsheetml.sheet" in headers, (code, body[:300])
        workbook = openpyxl.load_workbook(io.BytesIO(body))
        assert any("SYN-000138" in row for row in workbook.active.values)
        assert all(c.data_type != "f" for row in workbook.active for c in row)
        print("PNG → XLSX 200, opened with openpyxl, expected field, no formulas, no-store")
        for source in [png, pdf]:
            code, body, headers = request(source, "pdf")
            assert code == "200" and "application/pdf" in headers, (code, body[:300])
            out = path / "searchable.pdf"
            out.write_bytes(body)
            result = subprocess.check_output(["pdftotext", str(out), "-"], text=True, timeout=30)
            assert "SYN-000138" in result, result
            print(f"{source.suffix} → searchable PDF 200, pdftotext exact invoice number, no-store")
        code, _, _ = request(png, "json", ("content=HANDWRITTEN",))
        assert code == "400", "Run this smoke test with neural OCR disabled (the default)"
        print("Disabled neural OCR rejected with 400, no-store")

if __name__ == "__main__":
    main()
