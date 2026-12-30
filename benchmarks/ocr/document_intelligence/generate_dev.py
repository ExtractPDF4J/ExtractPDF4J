"""Generate original, visibly labelled DEV fixtures only. Never use for release acceptance."""
import argparse
import hashlib
import json
import time
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

DPI=150
SCALE=72/DPI
FONT=ImageFont.truetype("DejaVuSans.ttf",25)
BOLD=ImageFont.truetype("DejaVuSans-Bold.ttf",28)
W,H=1050,1320
def bbox(x1,y1,x2,y2):return [x1*SCALE,y1*SCALE,(x2-x1)*SCALE,(y2-y1)*SCALE]
class Page:
    def __init__(self,number=1):
        self.number=number;self.image=Image.new("RGB",(W,H),"white");self.draw=ImageDraw.Draw(self.image)
        self.observations=[];self.tables=[];self.fields=[];self.records=[]
    def text(self,s,x,y,right=False,bold=False):
        f=BOLD if bold else FONT
        if right:x-=self.draw.textlength(s,font=f)
        self.draw.text((x,y),s,font=f,fill="black")
        b=bbox(*self.draw.textbbox((x,y),s,font=f))
        self.observations.append({"page":self.number,"text":s,"box":b})
        return {"page":self.number,"text":s,"source_text":s,"box":b,"type":"text"}
    def field(self,key,label,value,y,typ="text",distant=False):
        self.text(label,60,y)
        v=self.text(value,980 if distant else 420,y,right=distant)
        v["key"]=key;v["type"]=typ;self.fields.append(v)
    def table(self,rows,cols,keys,kind,y=300,ruled=True):
        cellw=(W-120)/len(cols);height=70
        left=60;right=W-60;cells=[]
        allrows=[cols]+rows
        if ruled:
            for i in range(len(cols)+1):
                x=round(left+i*cellw);self.draw.line((x,y,x,y+len(allrows)*height),fill="black",width=2)
            for i in range(len(allrows)+1):self.draw.line((left,y+i*height,right,y+i*height),fill="black",width=2)
        for row,values in enumerate(allrows):
            record={}
            for col,s in enumerate(values):
                x=left+col*cellw
                t=None
                if s:t=self.text(s,x+12,y+row*height+20,bold=row==0)
                # ruled tables: true physical cells. Borderless: exact visible
                # region for non-empty cells, full slot for intentionally blank.
                box=bbox(x,y+row*height,x+cellw,y+(row+1)*height) if ruled or t is None else t["box"]
                cells.append({"row":row,"column":col,"rowSpan":1,"columnSpan":1,"text":s,"box":box})
                if row>0 and keys[col] and t:
                    t["type"]="decimal" if keys[col] in {"amount","quantity","unit_price","debit","credit","balance","claimed_amount","benefit","paid"} else "text"
                    record[keys[col]]=t
            if row>0 and kind:self.records.append({"kind":kind,"values":record})
        if ruled:box=bbox(left,y,right,y+len(allrows)*height)
        else:
            boxes=[c["box"] for c in cells]
            x=min(b[0] for b in boxes);z=max(b[0]+b[2] for b in boxes)
            yy=min(b[1] for b in boxes);zz=max(b[1]+b[3] for b in boxes);box=[x,yy,z-x,zz-yy]
        self.tables.append({"page":self.number,"box":box,"cells":cells})
    def turn(self,angle):
        # Pillow counterclockwise rotation, transform every truth box into
        # original source raster coordinates; semantic row/column unchanged.
        if not angle:return
        def transform(b):
            x,y,w,h=b;ww,hh=W*SCALE,H*SCALE
            if angle==90:return [y,ww-x-w,h,w]
            if angle==180:return [ww-x-w,hh-y-h,w,h]
            return [hh-y-h,x,h,w]
        for obs in self.observations:obs["box"]=transform(obs["box"])
        for f in self.fields:f["box"]=transform(f["box"])
        for r in self.records:
            for v in r["values"].values():v["box"]=transform(v["box"])
        for t in self.tables:
            t["box"]=transform(t["box"])
            for c in t["cells"]:c["box"]=transform(c["box"])
        self.image=self.image.rotate(angle,expand=True,fillcolor="white")

def create(output):
    output.mkdir(parents=True,exist_ok=True);cases=[]
    def save(name,typ,pages,angle=0):
        for p in pages:p.turn(angle)
        path=output/(name+(".pdf" if len(pages)>1 else ".png"))
        if len(pages)>1:
            fixed=time.gmtime(0)
            pages[0].image.save(path,"PDF",resolution=DPI,save_all=True,append_images=[p.image for p in pages[1:]],
                                title=name,creationDate=fixed,modDate=fixed)
        else:pages[0].image.save(path)
        cases.append({"id":name,"file":path.name,"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),
                      "rights":"Original fictional synthetic evaluation material generated in this repository",
                      "document_type":typ,"content":"printed","rotation":angle,
                      "family_id":"dev-"+name.split("-")[0],
                      **{key:[x for p in pages for x in getattr(p,key)] for key in ("fields","records","tables","observations")}})
    # Development corpus: multiple source families; deliberately no claim of
    # independent hold-out performance. All values are fictional.
    for i,angle in enumerate([0,90,180,270]):
        p=Page();p.text("Elm & Ridge Workshop",60,35,bold=True);p.text("Receipt",60,90,bold=True)
        p.field("receipt_number","Receipt number:",f"DEV-R{i+1}5",145)
        p.field("payment_currency","Currency:","EUR",190,distant=True)
        p.table([["Seal replacement","42.60"],["Pressure check","15.40"]],["Description","Amount"],
                ["description","amount"],"RECEIPT_LINE",ruled=i%2==0)
        p.field("amount_paid","Total paid:","EUR 58.00",590,distant=True)
        p.text("Retain this original fictional receipt for your records.",60,700)
        save(f"repair-{i}","RECEIPT",[p],angle)
    for i,ruled in enumerate([True,False]):
        p=Page();p.text("Fictional Oak Engineering",60,35,bold=True);p.text("Invoice",60,90,bold=True)
        p.field("invoice_number","Invoice number:",f"DEV-I{i+8}",145)
        p.field("payment_currency","Currency:","AUD",190)
        p.table([["Calibration","2","50.00","100.00"],["Inspection","1","25.00","25.00"]],
                ["Description","Qty","Unit price","Amount"],["description","quantity","unit_price","amount"],
                "INVOICE_LINE",ruled=ruled)
        p.field("subtotal","Subtotal:","AUD 125.00",620,distant=True)
        p.field("tax","Tax:","AUD 12.50",670,distant=True);p.field("total","Total:","AUD 137.50",720,distant=True)
        save(f"invoice-{i}","INVOICE",[p])
    p=Page();p.text("Maple Sample Clinic",60,35,bold=True);p.text("Medical receipt",60,90,bold=True)
    p.field("patient_name","Patient:","Example Patient",150)
    p.field("payment_currency","Currency:","NZD",195)
    p.table([["Assessment","49.00"],["Follow-up","16.50"]],["Service","Amount"],["description","amount"],
            "RECEIPT_LINE",ruled=True)
    p.field("amount_paid","Amount paid:","NZD 65.50",595)
    save("medical","MEDICAL_RECEIPT",[p])
    p=Page();p.text("Fictional River Bank",60,35,bold=True);p.text("Account statement",60,90,bold=True)
    p.field("opening_balance","Opening balance:","100.00",170,"decimal")
    p.table([["01/06/2026","Transfer","","20.00","120.00"],["02/06/2026","Groceries","12.50","","107.50"]],
            ["Date","Description","Debit","Credit","Balance"],["date","description","debit","credit","balance"],
            "BANK_TRANSACTION",ruled=True)
    p.field("closing_balance","Closing balance:","107.50",620,"decimal")
    save("bank","BANK_STATEMENT",[p])
    p=Page();p.text("Fictional Laboratory",60,35,bold=True);p.text("Laboratory report",60,90,bold=True)
    p.field("patient_name","Patient:","Sample Person",160)
    p.table([["Haemoglobin","136","g/L","120 - 160"],["Platelets","245","10^9/L","150 - 400"]],
            ["Test","Result","Unit","Reference range"],["test","result","unit","reference_range"],
            "LAB_RESULT",ruled=True)
    save("lab","LAB_REPORT",[p])
    p=Page();p.text("Fictional Cover Administration",60,35,bold=True);p.text("Insurance claim",60,90,bold=True)
    p.field("claim_number","Claim number:","DEV-C19",155)
    p.table([["Consultation","80.00","55.00"],["Report","30.00","15.00"]],
            ["Description","Claimed amount","Benefit"],["description","claimed_amount","benefit"],
            "CLAIM_LINE",ruled=True)
    save("claim","INSURANCE_CLAIM",[p])
    p=Page();p.text("Fictional Clinic Notes",60,35,bold=True);p.text("Clinical notes",60,90,bold=True)
    p.field("patient_name","Patient:","Sample Person",160)
    p.text("Temperature",60,320);p.text("36.80",380,320);p.text("Pulse",60,385);p.text("78.00",380,385)
    save("negative","MEDICAL_RECORD",[p])
    p,q=Page(),Page(2)
    for a,title in [(p,"Invoice"),(q,"Invoice continuation")]:
        a.text("Fictional Glass and Joinery",60,35,bold=True);a.text(title,60,90,bold=True)
        a.field("invoice_number","Invoice number:","DEV-M29",145)
        a.field("payment_currency","Currency:","CAD",190)
    for a,rows in [(p,[["Glass fitting","2","45.00","90.00"],["Door service","1","18.00","18.00"]]),
                   (q,[["Hinge repair","1","24.00","24.00"],["Parts","2","8.00","16.00"]])]:
        a.table(rows,["Description","Qty","Unit price","Amount"],["description","quantity","unit_price","amount"],"INVOICE_LINE",ruled=True)
    q.field("subtotal","Subtotal:","CAD 148.00",620)
    save("multipage","INVOICE",[p,q])
    (output/"manifest.json").write_text(json.dumps({"version":1,"split":"dev","cases":cases},indent=2)+"\n")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--output",type=Path,required=True)
    create(p.parse_args().output)
