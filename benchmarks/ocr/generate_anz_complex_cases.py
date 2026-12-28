#!/usr/bin/env python3
"""Generate fictional Australian/NZ complex OCR development cases, never real patient data."""
import argparse
import hashlib
import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont, ImageFilter


def generate(output, font_path):
    output.mkdir(parents=True, exist_ok=True)
    regular = ImageFont.truetype(font_path, 28)
    header = ImageFont.truetype(font_path, 39)
    small = ImageFont.truetype(font_path, 21)
    # Monetary/tax values are literal fictional document content, not tax advice.
    specs = [
        ("au-gp-itemised", "medical_receipt", "AU", "AUSTRALIAN GP RECEIPT", [
            ("Patient name", "TEST PATIENT", "patient_name"), ("Provider number", "TEST-015", "provider_number"),
            ("Consultation date", "14/12/2026", "consultation_date"), ("Total amount", "$95.00", "total")],
         [["Item", "Description", "Qty", "Amount"], ["A01", "GP consultation", "1", "$85.00"], ["A02", "Supplies", "1", "$10.00"]], "shadow"),
        ("nz-gp-receipt", "medical_receipt", "NZ", "NEW ZEALAND GP RECEIPT", [
            ("Patient name", "SAMPLE PATIENT", "patient_name"), ("Practitioner", "DR SAMPLE", "provider"),
            ("Consultation date", "15/12/2026", "consultation_date"), ("Subtotal", "$80.00", "subtotal"),
            ("GST", "$12.00", "tax"), ("Total amount", "$92.00", "total")], [], "blur"),
        ("au-claim", "insurance_claim", "AU", "AUSTRALIAN INSURANCE CLAIM", [
            ("Claim number", "TEST-CLAIM-42", "claim_number"), ("Policy number", "TEST-POLICY-19", "policy_number"),
            ("Patient name", "TEST PERSON", "patient_name"), ("Claim amount", "$120.00", "claim_amount")],
         [["Date", "Service", "Claimed", "Paid"], ["12/12/26", "Consultation", "$90.00", "$80.00"], ["13/12/26", "Follow up", "$30.00", "$20.00"]], "faint"),
        ("nz-clinical-lab", "medical_record", "NZ", "NEW ZEALAND LABORATORY REPORT", [
            ("Patient name", "DEMO PATIENT", "patient_name"), ("Medical record number", "TEST-2026", "medical_record_number"),
            ("Specimen", "TEST SAMPLE", "specimen"), ("Notes", "FICTIONAL ONLY", "notes")],
         [["Test", "Result", "Unit", "Reference"], ["TEST A", "7.2", "U", "5.0 - 9.0"], ["TEST B", "2.5", "U", "1.0 - 4.0"]], "shadow"),
        ("au-tax-invoice", "invoice", "AU", "AUSTRALIAN TAX INVOICE", [
            ("Invoice number", "EXAMPLE-123", "invoice_number"), ("Invoice date", "16/12/2026", "invoice_date"),
            ("Subtotal", "$100.00", "subtotal"), ("GST", "$10.00", "tax"), ("Total", "$110.00", "total")],
         [["Item", "Description", "Qty", "Amount"], ["T01", "Test supplies", "2", "$60.00"], ["T02", "Test service", "1", "$40.00"]], "blur"),
        ("nz-financial-statement", "bank_statement", "NZ", "NEW ZEALAND BANK STATEMENT", [
            ("Account number", "TEST-ACCOUNT", "account_number"), ("Opening balance", "$100.00", "opening_balance"),
            ("Closing balance", "$110.00", "closing_balance")],
         [["Date", "Description", "Debit", "Credit"], ["01/12/26", "Test transfer", "$20.00", ""],
          ["02/12/26", "Test deposit", "", "$30.00"]], "faint"),
    ]
    cases = []
    for case_id, domain, country, title, fields, values, degradation in specs:
        image = Image.new("RGB", (1250, 1000), "white")
        draw = ImageDraw.Draw(image)
        text_lines = [title, "SYNTHETIC TEST DOCUMENT"]
        draw.text((65, 32), title, font=header, fill="#202020")
        draw.text((65, 90), text_lines[1], font=small, fill="#555555")
        y = 150
        for label, value, key in fields:
            line = f"{label}: {value}"
            draw.text((65, y), line, font=regular, fill="#333333")
            text_lines.append(line)
            y += 50
        tables = []
        if values:
            # Four columns, explicit blank values, merged full-width footer.
            xs = [65, 275, 740, 940, 1185]
            ys = [y+30, y+98, y+170, y+242, y+315]
            for yy in ys:
                draw.line((xs[0], yy, xs[-1], yy), fill="#454545", width=3)
            for x in xs:
                draw.line((x, ys[0], x, ys[-1] if x in (xs[0], xs[-1]) else ys[-2]), fill="#454545", width=3)
            rows = values + [["END OF ITEMS", "", "", ""]]
            cells = []
            for r, values_row in enumerate(rows):
                text_lines.append(" ".join(values_row))
                for c, val in enumerate(values_row):
                    if r == 3 and c:
                        continue
                    span = 4 if r == 3 else 1
                    draw.text((xs[c]+12, ys[r]+18), val, font=regular, fill="#222222")
                    cells.append({"row": r, "column": c, "rowSpan": 1, "columnSpan": span,
                                  "text": val, "box": [xs[c], ys[r], xs[c+span]-xs[c], ys[r+1]-ys[r]]})
            tables.append({"box": [xs[0], ys[0], xs[-1]-xs[0], ys[-1]-ys[0]],
                           "rows": 4, "columns": 4, "cells": cells})
        if degradation == "shadow":
            # Controlled scan illumination, no change in ground-truth geometry.
            px=image.load()
            for yy in range(image.height):
                for xx in range(image.width):
                    factor=.70+.30*xx/image.width
                    px[xx,yy]=tuple(round(v*factor) for v in px[xx,yy])
        elif degradation == "blur":
            image=image.filter(ImageFilter.GaussianBlur(.9))
        else:
            image=Image.blend(image, Image.new("RGB", image.size, "#dddddd"), .38)
        path = output / (case_id + ".png")
        image.save(path)
        values_expected = {key:value for _,value,key in fields}
        cases.append({"id": case_id, "image": path.name,
                      "sha256": hashlib.sha256(path.read_bytes()).hexdigest(), "dpi": 150,
                      "mode": "full-page", "text": "\n".join(text_lines), "content": "printed",
                      "domain": domain, "source_family": case_id, "country": country, "language": "en",
                      "quality": degradation, "rights_basis": "original synthetic fictional fixture",
                      "verification": {"status": "unreviewed", "reviewer": None},
                      "rows": [values_expected], "field_selectors": {key: {"key": key} for key in values_expected},
                      "layout": {"coordinateSystem": "source-image pixels", "tables": tables}})
    (output/"manifest.json").write_text(json.dumps({"dataset": "synthetic-anz-complex-v1", "cases": cases}, indent=2)+"\n", encoding="utf-8")
    return cases


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--font", default="/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")
    args = parser.parse_args()
    print(f"Generated {len(generate(args.output, args.font))} fictional development cases.")
