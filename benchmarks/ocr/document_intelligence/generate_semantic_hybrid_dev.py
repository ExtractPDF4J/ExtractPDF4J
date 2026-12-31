"""Original synthetic DEV digital/mixed PDFs, independently annotated from
drawing instructions. Requires Pillow and ReportLab, never a frozen corpus.
"""
import argparse, hashlib, json
from pathlib import Path
from reportlab.pdfgen import canvas
from reportlab.pdfbase.pdfmetrics import stringWidth
from reportlab.lib.utils import ImageReader
from generate_dev import Page, W, H, SCALE
PW,PH=W*SCALE,H*SCALE
class Digital:
    def __init__(self,c,number):
        self.c=c;self.number=number;self.fields=[];self.records=[];self.tables=[];self.observations=[];self.associations=[]
    def text(self,text,x,y,size=13,bold=False):
        font="Helvetica-Bold" if bold else "Helvetica"
        self.c.setFont(font,size);self.c.drawString(x,PH-y,text)
        b=[x,y-.85*size,stringWidth(text,font,size),size*1.07]
        self.observations.append({"page":self.number,"text":text,"box":b})
        return {"page":self.number,"text":text,"source_text":text,"box":b,"type":"text"}
    def field(self,key,label,value,y):
        l=self.text(label,28,y);v=self.text(value,240,y);v["key"]=key;self.fields.append(v)
        self.associations.append({"page":self.number,"key":key,"label_box":l["box"],"value_box":v["box"]})
    def table(self,headers,roles,rows,kind,start=160):
        x=28;w=PW-56;cw=w/len(headers);rh=36;cells=[];allrows=[headers]+rows
        for i in range(len(headers)+1):self.c.line(x+i*cw,PH-start,x+i*cw,PH-start-rh*len(allrows))
        for j in range(len(allrows)+1):self.c.line(x,PH-start-j*rh,x+w,PH-start-j*rh)
        for row,values in enumerate(allrows):
            record={}
            for col,s in enumerate(values):
                b=[x+col*cw,start+row*rh,cw,rh]
                v=self.text(s,b[0]+5,b[1]+22,12,bold=row==0) if s else None
                cells.append({"row":row,"column":col,"rowSpan":1,"columnSpan":1,"text":s,"box":b})
                if row and v:
                    k=roles[col];v["type"]="decimal" if k in {"quantity","unit_price","amount","balance","debit","credit"} else "text"
                    record[k]=v
            if row:self.records.append({"kind":kind,"values":record})
        self.tables.append({"page":self.number,"box":[x,start,w,rh*len(allrows)],"cells":cells})
def create(root):
    root.mkdir(parents=True,exist_ok=True);cases=[]
    def save(name,typ,path,pages,types,content,continued=None):
        d={"id":name,"file":path.name,"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),
           "rights":"Original fictional synthetic development PDF generated from drawing instructions",
           "document_type":typ,"content":content,"rotation":0,"family_id":"phase4-hybrid-"+name,
           **{k:[x for p in pages for x in getattr(p,k)] for k in ("records","fields","tables","observations")},
           "page_type_truth":[{"page":i+1,"type":v} for i,v in enumerate(types)]}
        if continued is not None:d["record_continuation_truth"]=continued
        if all(hasattr(p,"associations") for p in pages):d["association_truth"]=[a for p in pages for a in p.associations]
        cases.append(d)
    path=root/"digital-invoice.pdf";c=canvas.Canvas(str(path),pagesize=(PW,PH),invariant=1)
    p=Digital(c,1);p.text("Invoice",28,35,18,True);p.text("Fictional Alder Equipment",28,65)
    p.field("invoice_number","Invoice number:","AL-842",100);p.field("payment_currency","Currency:","CAD",130)
    p.table(["Description","Qty","Unit price","Amount"],["description","quantity","unit_price","amount"],
            [["Lens mount","3","12.00","36.00"],["Cable clip","2","5.00","10.00"]],"INVOICE_LINE")
    p.field("subtotal","Subtotal:","46.00",320);p.field("tax","Tax:","5.00",355);p.field("total","Total:","51.00",390)
    c.save();save("digital-invoice","INVOICE",path,[p],["INVOICE"],"digital",[])
    path=root/"digital-scan-packet.pdf";c=canvas.Canvas(str(path),pagesize=(PW,PH),invariant=1)
    p=Digital(c,1);p.text("Receipt",28,35,18,True);p.text("Fictional Lake Servicing",28,65)
    p.field("receipt_number","Receipt number:","LK-421",100);p.field("payment_currency","Currency:","GBP",130)
    p.table(["Description","Amount"],["description","amount"],[["Inspection","18.00"],["Tuning","12.00"]],"RECEIPT_LINE")
    p.field("amount_paid","Total paid:","GBP 30.00",320);c.showPage()
    s=Page(2);s.text("Bank statement",60,45,bold=True);s.text("Fictional River Finance",60,105)
    s.field("account_number","Account number:","RV-753",155);s.field("payment_currency","Currency:","GBP",210)
    s.table([["2026-08-17","Deposit","","100.00","100.00"],["2026-08-18","Transfer","25.00","","75.00"]],
            ["Date","Description","Debit","Credit","Balance"],["date","description","debit","credit","balance"],"BANK_TRANSACTION",y=320,ruled=True)
    c.drawImage(ImageReader(s.image),0,0,PW,PH);c.save()
    save("digital-scan-packet","MIXED",path,[p,s],["RECEIPT","BANK_STATEMENT"],"mixed",[])
    # An identified record deliberately split between two distinct pages.
    path=root/"record-fragments.pdf";c=canvas.Canvas(str(path),pagesize=(PW,PH),invariant=1)
    headers=["Line id","Description","Qty","Unit price","Amount"]
    roles=["record_reference","description","quantity","unit_price","amount"]
    p=Digital(c,1);p.text("Invoice",28,35,18,True);p.field("invoice_number","Invoice number:","FL-654",100)
    p.table(headers,roles,[["FL-111","Bearing","2","10.00","20.00"],["FL-222","Cable","3","",""]],"INVOICE_LINE")
    c.showPage();q=Digital(c,2);q.text("Invoice",28,35,18,True);q.field("invoice_number","Invoice number:","FL-654",100)
    q.text("Line item continued",28,130)
    q.table(headers,roles,[["FL-222","","","8.00","24.00"],["FL-333","Screw","1","4.00","4.00"]],"INVOICE_LINE")
    c.save()
    a,b=p.records[1]["values"],q.records[0]["values"]
    truth={role:[v[role] for v in (a,b) if role in v] for role in roles}
    # Keep the complete cross-page business record in the original record
    # denominator too; do not discard it to improve single-page recall.
    p.records[1]={"kind":"INVOICE_LINE","values":{**b,**a}};q.records.pop(0)
    save("record-fragments","INVOICE",path,[p,q],["INVOICE","INVOICE"],"digital",
         [{"from_page":1,"to_page":2,"roles":truth}])
    (root/"manifest.json").write_text(json.dumps({"version":1,"split":"dev","cases":cases},indent=2)+"\n")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("output",type=Path);create(p.parse_args().output)
