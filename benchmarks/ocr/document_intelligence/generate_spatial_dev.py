"""Independent original synthetic Phase 3 DEV families; never acceptance data."""
import argparse
import hashlib
import json
from pathlib import Path
from generate_dev import Page

def create(root):
    root.mkdir(parents=True,exist_ok=True);cases=[]
    def save(name,family,kind,page,angle=0):
        page.turn(angle);file=root/(name+".png");page.image.save(file)
        cases.append({"id":name,"file":file.name,"sha256":hashlib.sha256(file.read_bytes()).hexdigest(),
            "rights":"Original fictional synthetic development-only fixture generated in repository",
            "document_type":kind,"content":"printed","rotation":angle,"family_id":family,
            **{k:getattr(page,k) for k in ("fields","records","tables","observations")}})
    # Real sparse cells (no OCR text to recover) and independent layouts.
    p=Page();p.text("Fictional Coastline Tool Cooperative",60,35,bold=True);p.text("Receipt",60,90,bold=True)
    p.field("receipt_number","Receipt number:","SP-001",150)
    p.text("Sample stock collection record",60,220)
    p.table([["Copper sleeve","2","16.00"],["Seal pack","","9.00"],["Coupling","4","24.00"]],
            ["Description","Qty","Amount"],["description","quantity","amount"],"RECEIPT_LINE",y=340,ruled=False)
    p.text("Thank you for your order.",60,820)
    save("stock-sparse","dev-spatial-stock","RECEIPT",p)
    p=Page();p.text("Fictional Northstar Design Studio",60,35,bold=True);p.text("Invoice",60,92,bold=True)
    p.field("invoice_number","Invoice number:","SP-002",150)
    p.table([["Briefing","1","35.00","35.00"],["Review","2","","40.00"],["Artwork","2","12.00","24.00"]],
        ["Description","Qty","Unit price","Amount"],["description","quantity","unit_price","amount"],"INVOICE_LINE",y=320,ruled=False)
    p.text("Prepared for the fictional sample customer.",60,820)
    save("design-sparse","dev-spatial-design","INVOICE",p)
    # Different source family than the old repair receipts. Same template
    # variations grouped by family, never represented as independent domains.
    for angle in (0,90,180,270):
        p=Page();p.text("Fictional Alpine Workshop Supply",60,35,bold=True);p.text("Invoice for workshop materials",60,93,bold=True)
        p.field("invoice_number","Invoice number:",f"SP-R{angle}",150)
        p.field("payment_currency","Currency:","NZD",200,distant=True)
        p.table([["Steel brackets","3","12.00","36.00"],["Fastener kit","2","9.50","19.00"]],
            ["Description","Qty","Unit price","Amount"],["description","quantity","unit_price","amount"],"INVOICE_LINE",y=335,ruled=True)
        p.field("total","Total:","NZD 55.00",635,distant=True)
        p.text("Retain this original sample document for your own records.",60,820)
        save(f"supply-{angle}","dev-spatial-supply","INVOICE",p,angle)
    # Controls with no business records and no truth table. Avoid using their
    # text as engine-specific negatives: generic structural evidence only.
    p=Page();p.text("Fictional Community Programme",60,35,bold=True);p.text("Contact and visit information",60,100)
    for y,label,value in [(230,"Contact:","Alex Sample"),(310,"Location:","North Hall"),(390,"Request:","Information"),(470,"Reference:","A12")]:
        p.text(label,60,y);p.text(value,500,y)
    p.text("This is a text form, not a tabular invoice.",60,670)
    save("contact-form","dev-spatial-contact","FORM",p)
    p=Page();p.text("Fictional Garden Journal",60,35,bold=True);p.text("Notes from the winter workshop",60,100)
    for y,left,right in [(230,"Choose an open aspect","Allow space for roots"),(280,"Keep the soil moist","Watch for new leaves"),(330,"Use a clean container","Record changes weekly"),(380,"Discuss the observations","Review every change")]:
        p.text(left,60,y);p.text(right,570,y)
    p.text("End of fictional article.",60,630)
    save("garden-columns","dev-spatial-article","UNKNOWN",p)
    (root/"manifest.json").write_text(json.dumps({"version":1,"split":"dev","cases":cases},indent=2)+"\n")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--output",type=Path,required=True)
    create(p.parse_args().output)
