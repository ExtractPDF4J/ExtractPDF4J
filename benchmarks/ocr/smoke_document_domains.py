#!/usr/bin/env python3
"""Privacy-safe end-to-end OCR smoke; fictional data and synthetic raster scans only.
Run: python benchmarks/ocr/smoke_document_domains.py -- java -jar path/to/cli.jar
This is deliberately NOT a representative document benchmark or ABBYY comparison.
"""
import argparse
import json
from pathlib import Path
import subprocess
import tempfile
from PIL import Image, ImageDraw, ImageFont, ImageFilter

CASES = [
    ("medical-receipt", "MEDICAL_RECEIPT",
     ["EXAMPLE GP RECEIPT", "Patient Name: SAMPLE PERSON", "Practitioner: DR SAMPLE",
      "Consultation Date: 25/12/2026", "Subtotal: $50.00", "GST: $7.50", "Total amount: $57.50", "Amount received: $57.50"],
     {"patient_name":"SAMPLE PERSON","provider":"DR SAMPLE","consultation_date":"25/12/2026","subtotal":"$50.00","tax":"$7.50","total":"$57.50","amount_paid":"$57.50"}),
    ("insurance", "INSURANCE_CLAIM",
     ["FICTIONAL INSURANCE CLAIM", "Claim number: TEST-100", "Policy number: SAMPLE-200", "Patient name: SAMPLE PERSON",
      "Provider number: TEST-01", "Claim amount: $125.00", "Consultation date: 25/12/2026"],
     {"claim_number":"TEST-100","policy_number":"SAMPLE-200","patient_name":"SAMPLE PERSON","provider_number":"TEST-01","claim_amount":"$125.00","consultation_date":"25/12/2026"}),
    ("clinical", "MEDICAL_RECORD",
     ["FICTIONAL CLINICAL NOTES", "Patient name: SAMPLE PERSON", "Medical record number: TEST-123",
      "Diagnosis: TEST PLACEHOLDER", "Consultation date: 25/12/2026", "Specimen: SAMPLE",
      "Notes: THIS IS NOT A REAL MEDICAL RECORD"],
     {"patient_name":"SAMPLE PERSON","medical_record_number":"TEST-123","diagnosis":"TEST PLACEHOLDER","consultation_date":"25/12/2026","specimen":"SAMPLE","notes":"THIS IS NOT A REAL MEDICAL RECORD"}),
    ("invoice", "INVOICE",
     ["SYNTHETIC TAX INVOICE", "Invoice number: TEST-303", "Invoice date: 25/12/2026", "Customer name: SAMPLE PERSON",
      "Subtotal: $50.00", "GST: $5.00", "Discount: $3.00", "Shipping: $2.00", "Total: $54.00"],
     {"invoice_number":"TEST-303","invoice_date":"25/12/2026","customer_name":"SAMPLE PERSON","subtotal":"$50.00","tax":"$5.00","discount":"$3.00","shipping":"$2.00","total":"$54.00"}),
    ("unknown", "FORM",
     ["FICTIONAL EQUIPMENT CHECK", "Custom batch reference: Z-010", "Equipment colour: BLUE", "Inspection zone: A-12",
      "Inspector alias: SAMPLE", "Notes: SYNTHETIC TEST ONLY"],
     {"custom_batch_reference":"Z-010","equipment_colour":"BLUE","inspection_zone":"A-12","inspector_alias":"SAMPLE","notes":"SYNTHETIC TEST ONLY"}),
    ("medical-receipt-blur", "MEDICAL_RECEIPT",
     ["EXAMPLE GP RECEIPT", "Patient Name: SAMPLE PERSON", "Practitioner: DR SAMPLE",
      "Consultation Date: 25/12/2026", "Subtotal: $50.00", "GST: $7.50", "Total amount: $57.50", "Amount received: $57.50"],
     {"patient_name":"SAMPLE PERSON","provider":"DR SAMPLE","consultation_date":"25/12/2026","subtotal":"$50.00","tax":"$7.50","total":"$57.50","amount_paid":"$57.50"}),
]

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--font", default="/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")
    parser.add_argument("command",nargs=argparse.REMAINDER)
    args=parser.parse_args()
    command=args.command[1:] if args.command[:1]==["--"] else args.command
    if not command: parser.error("Supply built CLI command after --")
    total=correct=wrong_type=false_tables=0
    with tempfile.TemporaryDirectory(prefix="epdf-synthetic-domain-") as tmp:
        for name,kind,lines,expected in CASES:
            image=Image.new("RGB",(1100,800),"white")
            draw=ImageDraw.Draw(image)
            font=ImageFont.truetype(args.font,30)
            for i,line in enumerate(lines):draw.text((45,40+i*70),line,font=font,fill="black")
            if name.endswith("-blur"):
                image=image.filter(ImageFilter.GaussianBlur(0.75)).rotate(2,fillcolor="white")
            pdf=Path(tmp)/(name+".pdf");out=Path(tmp)/(name+".json")
            image.save(pdf,resolution=150)
            subprocess.run([*command,str(pdf),"--mode","OCR","--ocr","cli","--dpi","150","--ocr-no-artifacts","--out",str(out)],check=True,timeout=120)
            data=json.loads(out.read_text())
            actual={f["key"]:f["value"] for f in data["pages"][0]["fields"]}
            misses=[k for k,v in expected.items() if actual.get(k)!=v]
            count=len(expected)-len(misses);total+=len(expected);correct+=count
            extra=sorted(set(actual)-set(expected))
            if data["documentType"]!=kind:wrong_type+=1
            tables=len(data["evidence"]["pages"][0]["layout"]["tables"]);false_tables+=tables
            print(json.dumps({"case":name,"exact_fields":count,"expected_fields":len(expected),"missing_or_wrong":misses,"extra_keys":extra,
                              "expected_type":kind,"actual_type":data["documentType"],"false_tables":tables},ensure_ascii=False),flush=True)
    print(json.dumps({"exact_fields":correct,"expected_fields":total,"classification_correct":len(CASES)-wrong_type,
                      "cases":len(CASES),"false_tables":false_tables,"eligible_for_accuracy_claims":False}),flush=True)
if __name__=="__main__":main()
