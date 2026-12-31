"""Original fictional development-only cases; never held-out or acceptance.
Truth is authored from the drawing instructions, not extracted output."""
import argparse, hashlib, json, time
from pathlib import Path
from generate_dev import Page, DPI

def create(root):
    root.mkdir(parents=True,exist_ok=True);cases=[]
    def field(p,key,label,value,x,y,below=False):
        l=p.text(label,x,y);v=p.text(value,x if below else x+340,y+55 if below else y)
        v["key"]=key;p.fields.append(v)
        return {"page":p.number,"key":key,"label_box":l["box"],"value_box":v["box"]}
    def check(v,role,op,status,derived=None,currency=None):
        a={"page":v["page"],"target_role":role,"target_text":v["text"],"target_box":v["box"],"operation":op,"status":status}
        if derived is not None:a.update(derived=derived,currency=currency)
        return a
    def save(name,typ,pages,associations=None,checks=None):
        path=root/(name+(".pdf" if len(pages)>1 else ".png"))
        if len(pages)>1:
            fixed=time.gmtime(0);pages[0].image.save(path,"PDF",resolution=DPI,save_all=True,append_images=[p.image for p in pages[1:]],title=name,creationDate=fixed,modDate=fixed)
        else:pages[0].image.save(path)
        c={"id":name,"file":path.name,"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),
           "rights":"Original fictional synthetic material","document_type":typ,"content":"printed","rotation":0,"family_id":"phase4-"+name,
           **{k:[x for p in pages for x in getattr(p,k)] for k in ("records","fields","tables","observations")}}
        if associations is not None:c["association_truth"]=associations
        if checks is not None:c["reconciliation_truth"]=checks
        cases.append(c)
    for mismatch in (False,True):
        p=Page();p.text("Fictional Quartz Repair Collective",60,35,bold=True);p.text("Invoice",60,90,bold=True)
        a=[field(p,"invoice_number","Invoice number:","QR-104" if not mismatch else "QR-105",60,145),
           field(p,"payment_currency","Currency:","NZD",60,200)]
        amount="44.00" if not mismatch else "45.00"
        p.table([["Cable fitting","2","22.00",amount],["Motor inspection","1","36.00","36.00"]],
                ["Description","Qty","Unit price","Amount"],["description","quantity","unit_price","amount"],"INVOICE_LINE",y=320)
        subtotal="80.00" if not mismatch else "81.00"
        a.append(field(p,"subtotal","Subtotal:",subtotal,60,610))
        a.append(field(p,"tax","Tax:","12.00",60,670));a.append(field(p,"total","Total:","92.00",60,730))
        checks=[check(p.records[0]["values"]["amount"],"amount","MULTIPLY","MISMATCH" if mismatch else "RECONCILED","44.00","NZD"),
                check(p.records[1]["values"]["amount"],"amount","MULTIPLY","RECONCILED","36.00","NZD"),
                check(p.fields[2],"subtotal","SUM","RECONCILED",subtotal,"NZD"),
                check(p.fields[4],"total","ADD_SUBTRACT","MISMATCH" if mismatch else "RECONCILED","93.00" if mismatch else "92.00","NZD")]
        save("quartz-mismatch" if mismatch else "quartz-balanced","INVOICE",[p],a,checks)
    p=Page();p.text("Receipt",60,50,bold=True);p.text("Fictional Harbour Workshop",60,105)
    a=[field(p,"receipt_number","Receipt number:","HW-512",65,170,True),
       field(p,"payment_currency","Currency:","AUD",570,170,True)]
    p.table([["Safety check","25.00"],["Filter service","15.00"]],["Description","Amount"],["description","amount"],"RECEIPT_LINE",y=340,ruled=False)
    a.append(field(p,"amount_paid","Total paid:","AUD 40.00",60,640))
    save("harbour-vertical-labels","RECEIPT",[p],a)
    p=Page();p.text("Fictional Control Form",60,45,bold=True);p.text("Amount",60,150);p.text("20.00",60,225);p.text("30.00",60,300)
    p.text("Candidate options only. No amount has been selected.",60,390)
    save("control-ambiguous","FORM",[p],[],[])
    (root/"manifest.json").write_text(json.dumps({"version":1,"split":"dev","cases":cases},indent=2)+"\n")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("output",type=Path);create(p.parse_args().output)
