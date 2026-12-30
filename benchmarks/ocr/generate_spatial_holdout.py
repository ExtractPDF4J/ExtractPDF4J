"""Fresh, original synthetic OCR evaluation pages, not tuning fixtures.

Render independently specified records and save SHA-256-linked ground truth.
Uses no customer information, external documents or OCR output.
"""
import argparse
import hashlib
import json
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

def generate(output, suite="diagnostic"):
    output.mkdir(parents=True, exist_ok=True)
    regular = ImageFont.truetype("DejaVuSans.ttf", 24)
    bold = ImageFont.truetype("DejaVuSans-Bold.ttf", 29)
    small = ImageFont.truetype("DejaVuSans.ttf", 19)
    # Explicitly specified fixtures; do not adapt these after running OCR.
    specs = [
        ("plain-cad", "Receipt", "CAD", [("Water filter","24.80"),("Installation","13.20")], "38.00", "PNG", None, False),
        ("shadow-eur", "Receipt", "EUR", [("Lock replacement","45.00"),("Key cutting","8.75")], "53.75", "JPEG", 5, False),
        ("medical-gbp", "Medical receipt", "GBP", [("Health screening","76.00"),("Report preparation","12.40")], "88.40", "PDF", -6, True),
        ("headerless-invoice", "Invoice", "AUD", [("Network assessment","315.00"),("Travel expenses","25.50")], "340.50", "PNG", None, False),
        ("rotated-usd", "Receipt", "USD", [("Printer service","81.00"),("Cable supply","5.25")], "86.25", "JPEG", 90, False),
        ("nonfinancial", "Clinical notes", "", [], "", "PNG", None, False),
    ]
    if suite=="fresh":
        # Frozen only after the distant-value change; never feed these results
        # back into that change. They use different source families and values.
        specs=[
            ("clean-chf","Receipt","CHF",[("Window latch","18.00"),("Fitting labour","22.50")],"40.50","PNG",None,False),
            ("wide-sgd","Invoice","SGD",[("Equipment review","63.20"),("Site travel","19.80")],"83.00","JPEG",None,False),
            ("medical-nzd","Medical receipt","NZD",[("Vision screening","32.50"),("Letter preparation","11.00")],"43.50","PDF",-4,True),
            ("turned-cad","Receipt","CAD",[("Wheel service","28.00"),("Safety check","10.00")],"38.00","JPEG",90,False),
            ("negative-control","Clinical notes","",[],"","PNG",None,False),
        ]
    results=[]
    for name,title,currency,items,total,fmt,angle,medical in specs:
        im=Image.new("RGB",(920,700),"#ffffff")
        draw=ImageDraw.Draw(im)
        draw.text((55,45),"NORTHBRIDGE FAMILY PRACTICE" if medical else "MAPLE RIDGE SERVICES",font=bold,fill="black")
        draw.text((55,94),title,font=bold,fill="black")
        if not items:
            draw.text((55,180),"Patient: EXAMPLE PERSON",font=regular,fill="black")
            draw.text((55,240),"Temperature",font=regular,fill="black")
            draw.text((730,240),"36.80",font=regular,fill="black")
            draw.text((55,290),"Pulse",font=regular,fill="black")
            draw.text((730,290),"82.00",font=regular,fill="black")
        else:
            y=156
            for label,value in [("Invoice number:" if title=="Invoice" else "Receipt number:",name.upper()),
                                ("Currency:",currency),("Patient:" if medical else "Customer name:","EXAMPLE PERSON")]:
                draw.text((55,y),label,font=regular,fill="black")
                draw.text((835,y),value,font=regular,fill="black",anchor="ra")
                y+=46
            if name in {"plain-cad","medical-gbp","rotated-usd","clean-chf","medical-nzd","turned-cad"}:
                draw.text((55,y+22),"Description",font=bold,fill="black")
                draw.text((835,y+22),"Amount",font=bold,fill="black",anchor="ra")
                y+=50
            else:y+=20
            for description,amount in items:
                draw.text((55,y),description,font=regular,fill="black")
                draw.text((835,y),amount,font=regular,fill="black",anchor="ra")
                y+=46
            draw.text((55,y+25),"Subtotal:" if title=="Invoice" else "Total paid:",font=bold,fill="black")
            draw.text((835,y+25),currency+" "+total,font=bold,fill="black",anchor="ra")
        draw.text((55,650),"ORIGINAL FICTIONAL EVALUATION DATA",font=small,fill="black")
        if angle and abs(angle)<90:
            im=im.rotate(angle,expand=True,fillcolor=(106,106,106),resample=Image.Resampling.BICUBIC)
        elif angle:
            im=im.rotate(angle,expand=True,resample=Image.Resampling.BICUBIC)
        path=output/(name+{"PNG":".png","JPEG":".jpg","PDF":".pdf"}[fmt])
        if fmt=="PDF":im.save(path,fmt,resolution=150.0)
        elif fmt=="JPEG":im.save(path,fmt,quality=80)
        else:im.save(path,fmt)
        results.append({"id":name,"file":path.name,"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),
                        "expected_records":[{"description":d,"amount":a} for d,a in items],
                        "expected_document_type":"MEDICAL_RECEIPT" if medical else
                            "INVOICE" if title=="Invoice" else "RECEIPT" if items else "UNKNOWN_OR_OTHER",
                        "currency":currency,"expected_total":total,"format":fmt,
                        "rotation_degrees":angle or 0})
    (output/"holdout.json").write_text(json.dumps(results,indent=2)+"\n")

if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output",type=Path,required=True)
    parser.add_argument("--suite",choices=("diagnostic","fresh"),default="diagnostic")
    args=parser.parse_args()
    generate(args.output,args.suite)
