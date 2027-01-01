"""Original development-only PDFs, including synthetic pen-stroke simulation.
All source values/boxes come from the drawing instructions, not OCR outputs.
Never use these known families for validation or frozen acceptance.
"""
import argparse
import hashlib
import json
from pathlib import Path
from reportlab.pdfgen import canvas
from reportlab.lib.utils import ImageReader
from generate_semantic_hybrid_dev import Digital, PW, PH
from generate_dev import Page, W, H, SCALE, bbox

def grid(p,headers,roles,rows,kind,widths,markers):
    left=28;top=220;rh=36;cells=[];xs=[left]
    for w in widths:xs.append(xs[-1]+w)
    for x in xs:p.c.line(x,PH-top,x,PH-top-rh*(len(rows)+1))
    for j in range(len(rows)+2):p.c.line(left,PH-top-j*rh,xs[-1],PH-top-j*rh)
    for ri,row in enumerate([headers]+rows):
        values={}
        for ci,text in enumerate(row):
            box=[xs[ci],top+ri*rh,widths[ci],rh]
            value=p.text(text,box[0]+4,box[1]+22,10,ri==0) if text else None
            cells.append(dict(row=ri,column=ci,rowSpan=1,columnSpan=1,text=text,box=box))
            if ri and value:values[roles[ci]]=value
        if ri in markers:
            for role,value in values.items():
                if role in {"balance","claimed_amount","eligible_amount","benefit_amount"}:
                    p.fields.append({**value,"key":markers[ri]+"_"+role})
        elif ri:p.records.append({"kind":kind,"values":values})
    p.tables.append({"page":p.number,"box":[left,top,sum(widths),rh*(len(rows)+1)],"cells":cells})

def create(root):
    root.mkdir(parents=True,exist_ok=True);cases=[]
    def finish(name,kind,path,pages,content="digital",rotation=0,strata=()):
        cases.append({"id":name,"file":path.name,"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),
            "rights":"Original fictional synthetic development-only material","family_id":"phase5-closeout-"+name,
            "document_type":kind,"content":content,"rotation":rotation,"strata":list(strata),
            **{k:[v for p in pages for v in getattr(p,k)] for k in ("fields","records","tables","observations")}})
    # Two-page signed statement with explicit balance carry and reversal.
    path=root/"signed-continuation.pdf";c=canvas.Canvas(str(path),pagesize=(PW,PH),invariant=1);pages=[]
    for page,rows,markers in [(1,[["2026-11-01","Deposit","+50.00","50.00"],["2026-11-02","Debit","-20.00","30.00"],["","Carried forward","","30.00"]],{3:"carried_forward"}),
                             (2,[["","Brought forward","","30.00"],["2026-11-03","Reversal","-40.00","-10.00"],["2026-11-04","Deposit","+15.00","5.00"]],{1:"brought_forward"})]:
        p=Digital(c,page);pages.append(p)
        p.text("Account statement",28,35,18,True)
        p.field("account_number","Account number:","D-701",95);p.field("payment_currency","Currency:","NZD",120)
        if page==2:p.text("Statement continued",28,160)
        grid(p,["Date","Description","Signed amount","Balance"],["date","description","signed_amount","balance"],rows,"BANK_TRANSACTION",[112]*4,markers)
        c.showPage()
    c.save();finish("signed-continuation","BANK_STATEMENT",path,pages)
    # Multiple benefit concepts, two payer amounts and separate cumulative categories.
    path=root/"insurance-continuation.pdf";c=canvas.Canvas(str(path),pagesize=(PW,PH),invariant=1);pages=[]
    for page,rows,markers in [(1,[["Consultation","100.00","80.00","60.00","20.00","20.00"],["Carried forward","100.00","80.00","60.00","",""]],{2:"carried_forward"}),
                             (2,[["Brought forward","100.00","80.00","60.00","",""],["Treatment","50.00","40.00","30.00","10.00","10.00"],["Carried forward","150.00","120.00","90.00","",""]],{1:"brought_forward",3:"carried_forward"})]:
        p=Digital(c,page);pages.append(p);p.text("Insurance claim",28,35,18,True)
        p.field("claim_number","Claim number:","D-824",95);p.field("payment_currency","Currency:","AUD",120)
        if page==2:p.text("Claim continued",28,160)
        grid(p,["Service","Claimed","Eligible","Benefit paid","Other payer","Patient share"],["description","claimed_amount","eligible_amount","benefit_amount","other_payer_amount","patient_contribution"],rows,"CLAIM_EXPENSE",[110,60,60,68,68,82],markers)
        c.showPage()
    c.save();finish("insurance-continuation","INSURANCE_CLAIM",path,pages,strata=("insurance_claims",))
    for angle in (0,90):
        p=Page();p.text("Fictional Koru General Practice",60,40,bold=True);p.text("GP receipt",60,96,bold=True)
        p.field("receipt_number","Receipt number:","GP-D52" if not angle else "GP-D53",155)
        p.field("patient_name","Patient:","Example Person",200)
        p.field("payment_currency","Currency:","NZD",245)
        p.table([["Consultation","57.50"],["Dressing","12.50"]],["Description","Amount"],["description","amount"],"RECEIPT_ITEM",y=330)
        p.field("amount_paid","Amount paid:","NZD 70.00",610)
        p.turn(angle);name="gp-receipt" if not angle else "gp-rotated"
        path=root/(name+".pdf");w,h=p.image.size;c=canvas.Canvas(str(path),pagesize=(w*SCALE,h*SCALE),invariant=1)
        c.drawImage(ImageReader(p.image),0,0,w*SCALE,h*SCALE);c.save()
        finish(name,"GP_RECEIPT",path,[p],"printed",angle,("gp_receipts",))
    # Pen-stroke digits rendered by code: a synthetic stress test, NOT natural handwriting.
    p=Page();p.text("Fictional clinic",60,45,bold=True);p.text("GP receipt",60,100,bold=True)
    p.field("receipt_number","Receipt number:","GP-D54",180);p.field("payment_currency","Currency:","NZD",235)
    p.text("Amount paid:",60,340)
    strokes=[[(22,0),(3,2),(1,17),(18,16),(24,25),(20,36),(3,39)],
             [(2,2),(25,0),(11,41)],[(2,37),(3,38)],[(21,1),(4,1),(2,17),(20,16),(24,28),(18,38),(3,39)],
             [(12,1),(2,10),(1,30),(10,40),(22,32),(24,10),(12,1)]]
    xpos=420;pts=[]
    for i,stroke in enumerate(strokes):
        s=[(x+xpos,y+335+i%2*2) for x,y in stroke];p.draw.line(s,fill="black",width=3,joint="curve");pts.extend(s);xpos+=11 if i==2 else 29
    b=bbox(min(x for x,y in pts)-2,min(y for x,y in pts)-2,max(x for x,y in pts)+2,max(y for x,y in pts)+2)
    p.observations.append({"page":1,"text":"57.50","box":b})
    p.fields.append({"key":"amount_paid","page":1,"text":"57.50","source_text":"57.50","type":"text","box":b})
    path=root/"gp-pen-simulation.pdf";c=canvas.Canvas(str(path),pagesize=(PW,PH),invariant=1)
    c.drawImage(ImageReader(p.image),0,0,PW,PH);c.save()
    finish("gp-pen-simulation","GP_RECEIPT",path,[p],"synthetic_pen_strokes",0,("gp_receipts","handwriting"))
    (root/"manifest.json").write_text(json.dumps({"version":1,"split":"dev","cases":cases},indent=2)+"\n")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("output",type=Path);create(p.parse_args().output)
