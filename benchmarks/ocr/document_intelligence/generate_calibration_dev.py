"""Calibration-only synthetic digital PDF families, pre-labelled from
drawing instructions. Fit and assessment family split uses fixed SHA256
in calibrate_semantic.py. Never part of frozen acceptance."""
import argparse,hashlib,json
from pathlib import Path
from reportlab.pdfgen import canvas
from generate_semantic_hybrid_dev import Digital,PW,PH

def create(root):
    root.mkdir(parents=True,exist_ok=True);cases=[]
    # 15 distinct fictional families, six pages each. Every transition
    # has unique, complementary boundary fragments, explicit identity
    # and an observed continuation cue. No parser result defines truth.
    headings=[["Description","Qty","Unit price","Amount"],
              ["Item description","Qty","Price per unit","Line amount"],
              ["Service description","Quantity","Unit price","Extended amount"]]
    roles=["description","quantity","unit_price","amount"]
    for fam in range(15):
        family="phase4-calibration-family-"+str(fam)
        path=root/(family+".pdf");c=canvas.Canvas(str(path),pagesize=(PW,PH),invariant=1)
        pages=[];entities=[];combined=[];partial=None;continuations=[]
        for i in range(6):
            p=Digital(c,i+1);pages.append(p)
            p.text("Invoice",28,30,17,True);p.text("Fictional calibration family "+str(fam+1),28,55)
            p.field("invoice_number","Invoice number:",f"CAL-{fam+200}",85)
            # different lexical values and dates per family and page
            date=f"2026-{1+fam%12:02d}-{i+11:02d}"
            p.field("invoice_date","Invoice date:",date,110)
            entities.append({"kind":"DATE",**p.fields[-1]})
            if i:p.text("Line item continued",28,135)
            p.field("payment_currency","Currency:",["GBP","CAD","AUD","USD","NZD"][fam%5],160)
            rows=[];left=None;right=None
            if i:rows.append(["","",f"{5+fam+i}.00",f"{(5+fam+i)*2}.00"]);left=0
            rows.append([["Bearing","Lens mount","Clamp","Seal pack","Screen panel"][fam%5],str(1+i%3),"7.00",f"{7*(1+i%3)}.00"])
            if i<5:right=len(rows);rows.append([f"Assembly {i+1}","2","",""])
            p.table(headings[fam%3],roles,rows,"INVOICE_LINE",start=190+fam%3*8)
            mid=p.records[0 if left is None else 1];combined.append(mid)
            if left is not None:
                a,b=partial,p.records[left]["values"]
                combined.append({"kind":"INVOICE_LINE","values":{**a,**b}})
                continuations.append({"from_page":i,"to_page":i+1,"roles":{k:[v[k] for v in (a,b) if k in v] for k in roles}})
            if right is not None:partial=p.records[right]["values"]
            # Format entities at independently annotated positions.
            v=p.text(f"USD {25+fam+i}.50",28,410);entities.append({"kind":"CURRENCY_AMOUNT",**v})
            v=p.text(f"2027-{1+fam%12:02d}-{i+15:02d}",245,410);entities.append({"kind":"DATE",**v})
            c.showPage()
        c.save()
        cases.append({"id":family,"family_id":family,"file":path.name,"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),
                      "rights":"Original fictional calibration-only development PDF","document_type":"INVOICE","content":"digital","rotation":0,
                      "records":combined,"fields":[f for p in pages for f in p.fields],"tables":[t for p in pages for t in p.tables],
                      "observations":[o for p in pages for o in p.observations],"association_truth":[a for p in pages for a in p.associations],
                      "page_type_truth":[{"page":p.number,"type":"INVOICE"} for p in pages],
                      "record_continuation_truth":continuations,"entity_truth":entities,"open_schema_truth":[]})
    (root/"manifest.json").write_text(json.dumps({"version":1,"split":"dev","cases":cases},indent=2)+"\n")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("output",type=Path);create(p.parse_args().output)
