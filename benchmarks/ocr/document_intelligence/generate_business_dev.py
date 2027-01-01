"""Fictional digital development PDFs, annotated by the drawing instructions.
Never use these families as independent validation or frozen acceptance."""
import argparse, hashlib, json
from pathlib import Path
from reportlab.pdfgen import canvas
from generate_semantic_hybrid_dev import Digital, PW, PH

def create(root, field_metadata=False):
    root.mkdir(parents=True, exist_ok=True)
    cases=[]
    def doc(name, pages):
        path=root/(name+".pdf")
        c=canvas.Canvas(str(path),pagesize=(PW,PH),invariant=1)
        truth=[]; records=[]; fields=[]; tables=[]; observations=[]
        for i,spec in enumerate(pages,1):
            p=Digital(c,i)
            kind,title,metadata,table,footer=spec
            p.text(title,28,35,18,True)
            p.text("Fictional Northpoint",28,65)
            for j,(key,label,value) in enumerate(metadata):
                p.field(key,label+":",value,90+j*22)
            if table:
                headers,roles,rows,record_kind=table
                p.table(headers,roles,rows,record_kind,start=220)
            for j,(key,label,value) in enumerate(footer):
                p.field(key,label+":",value,390+j*24)
            truth.append({"page":i,"kind":kind})
            records.extend(p.records);fields.extend(p.fields);tables.extend(p.tables);observations.extend(p.observations)
            c.showPage()
        c.save()
        cases.append({"id":name,"file":path.name,"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),
                      "rights":"Original fictional synthetic development PDF","family_id":"phase5-business-"+name,
                      "document_type":pages[0][0],"scopes":truth,"records":records,"fields":fields,"tables":tables,"observations":observations})
    benefit=(["Service","Claimed","Eligible","Benefit paid","Patient share"],
             ["description","claimed_amount","eligible_amount","benefit_amount","patient_contribution"],
             [["Consultation","100.00","80.00","60.00","40.00"],["Treatment","200.00","150.00","120.00","80.00"]],"CLAIM_EXPENSE")
    doc("benefit-breakdown",[("BENEFIT_STATEMENT","Explanation of benefits",[("claim_number","Claim number","CL-955"),("payment_currency","Currency","NZD")],benefit,
          [("claim_amount","Total claimed","300.00"),("eligible_amount","Total eligible","230.00"),("benefit_amount","Total benefit","180.00"),("patient_contribution","Patient share","120.00")])])
    doc("claim-mismatch",[("CLAIM","Insurance claim",[("claim_number","Claim number","CL-241"),("payment_currency","Currency","CAD")],benefit,
          [("claim_amount","Total claimed","300.00"),("benefit_amount","Total benefit","180.00"),("patient_contribution","Patient share","121.00")])])
    signed=(["Date","Description","Signed amount","Balance"],["date","description","signed_amount","balance"],
            [["2026-12-01","Transfer","-10.00","90.00"],["2026-12-02","Deposit","+25.00","115.00"]],"BANK_TRANSACTION")
    doc("signed-bank",[("BANK_STATEMENT","Account statement",[("account_number","Account number","AC-351"),("payment_currency","Currency","GBP"),("opening_balance","Opening balance","100.00")],
                      signed,[("closing_balance","Closing balance","115.00")])])
    invoice=(["Description","Qty","Unit price","Amount"],["description","quantity","unit_price","amount"],
             [["Lens","3","12.00","36.00"],["Clip","2","5.00","10.00"]],"INVOICE_ITEM")
    doc("invoice",[("INVOICE","Tax invoice",[("invoice_number","Invoice number","IX-508"),("payment_currency","Currency","AUD")],invoice,
                   [("subtotal","Subtotal","46.00"),("tax","Tax","5.00"),("total","Total","51.00")])])
    receipt=(["Description","Amount"],["description","amount"],[["Consultation","80.00"],["Dressing","20.00"]],"RECEIPT_ITEM")
    doc("medical-packet",[("CLAIM","Insurance claim",[("claim_number","Claim number","CL-444"),("receipt_number","Receipt reference","RC-817"),("payment_currency","Currency","NZD")],None,[("claim_amount","Total claimed","100.00")]),
      ("RECEIPT","Receipt",[("receipt_number","Receipt number","RC-817"),("claim_number","Claim number","CL-444"),("provider_number","Provider number","PR-765"),("payment_currency","Currency","NZD")],receipt,[("total","Total","100.00")])])
    doc("duplicate-review",[("RECEIPT","Receipt",[("receipt_number","Receipt number","RC-808"),("provider_number","Provider number","PR-321"),("payment_currency","Currency","NZD")],receipt,[("total","Total","100.00")]),
                           ("RECEIPT","Receipt",[("receipt_number","Receipt number","RC-808"),("provider_number","Provider number","PR-321"),("payment_currency","Currency","NZD")],receipt,[("total","Total","100.00")])])
    if field_metadata:
        for case in cases:case.update(content="digital",rotation=0)
    (root/"manifest.json").write_text(json.dumps({"version":1,"split":"dev","cases":cases},indent=2)+"\n")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("output",type=Path);p.add_argument("--field-metadata",action="store_true");a=p.parse_args();create(a.output,a.field_metadata)
