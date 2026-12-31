"""Original dev-only open vocabulary and cross-page fixtures. Truth is defined
from drawing instructions before running either candidate. No acceptance data."""
import argparse,hashlib,json
from pathlib import Path
from reportlab.pdfgen import canvas
from generate_semantic_hybrid_dev import Digital,PW,PH

def create(root):
    root.mkdir(parents=True,exist_ok=True);cases=[]
    def save(name,typ,path,pages,**extras):
        cases.append({"id":name,"file":path.name,"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),
            "rights":"Original fictional heterogeneous development PDF, drawing instructions",
            "document_type":typ,"content":"digital","rotation":0,"family_id":"phase4-gap-"+name,
            **{k:[v for p in pages for v in getattr(p,k)] for k in ("fields","records","tables","observations")},
            **extras})
    # Distinct labels, positional layouts and lexical content; no known alias
    # is used to assign semantics. Labels and visible values are literal truth.
    for name,labels,x,y in [
      ("equipment-intake",[("Inspection cadence:","Fortnightly"),("Surface finish:","Satin nickel"),("Handling grade:","Class B"),("Fixture batch:","AX-71")],35,150),
      ("research-log",[("Incubation window:","18 hours"),("Storage regime:","Cool dry"),("Sample lineage:","R8-C"),("Protocol revision:","Series F")],54,120),
      ("dispatch-note",[("Pallet grouping:","West wing"),("Packing sequence:","Three"),("Delivery window:","Morning"),("Seal batch:","KM-14")],20,190),
      ("studio-register",[("Proofing cycle:","Second pass"),("Edition scope:","Small run"),("Binding style:","Spiral"),("Review cadence:","Weekly")],40,105)]:
        path=root/(name+".pdf");c=canvas.Canvas(str(path),pagesize=(PW,PH),invariant=1);p=Digital(c,1)
        p.text("Fictional "+name.replace("-"," ").title(),28,40,18,True);truth=[]
        for i,(label,value) in enumerate(labels):
            l=p.text(label,x,y+i*40);v=p.text(value,295,y+i*40)
            truth.append({"page":1,"label":l,"value":v})
        c.save();save(name,"FORM",path,[p],open_schema_truth=truth,record_continuation_truth=[])
    path=root/"ambiguous-labels.pdf";c=canvas.Canvas(str(path),pagesize=(PW,PH),invariant=1);p=Digital(c,1)
    p.text("Fictional choices",28,40,18,True);p.text("Option shade:",28,150);p.text("Amber",295,150);p.text("Option shade:",28,190);p.text("Blue",295,190)
    p.text("Do not select either option automatically.",28,240);c.save()
    save("ambiguous-labels","FORM",path,[p],open_schema_truth=[],record_continuation_truth=[])
    for name,identity,cue in [("split-no-id","AN-74",True),("split-unique","BQ-63",True),("split-control","DIFFERENT-30",False)]:
        path=root/(name+".pdf");c=canvas.Canvas(str(path),pagesize=(PW,PH),invariant=1)
        h=["Description","Qty","Unit price","Amount"];roles=["description","quantity","unit_price","amount"]
        p=Digital(c,1);p.text("Invoice",28,35,18,True);p.field("invoice_number","Invoice number:","AN-74" if name!="split-unique" else "BQ-63",100)
        p.table(h,roles,[["Bearing","2","10.00","20.00"],["Cable","3","",""]],"INVOICE_LINE")
        c.showPage();q=Digital(c,2);q.text("Invoice",28,35,18,True);q.field("invoice_number","Invoice number:",identity,100)
        if cue:q.text("Line item continued",28,130)
        q.table(h,roles,[["","","8.00","24.00"],["Screw","1","4.00","4.00"]],"INVOICE_LINE");c.save()
        a,b=p.records[1]["values"],q.records[0]["values"]
        if cue:
            truth=[{"from_page":1,"to_page":2,"roles":{r:[v[r] for v in (a,b) if r in v] for r in roles}}]
            p.records[1]={"kind":"INVOICE_LINE","values":{**a,**b}};q.records.pop(0)
        else:
            truth=[];p.records.pop(1);q.records.pop(0)
        save(name,"INVOICE",path,[p,q],record_continuation_truth=truth,open_schema_truth=[],
             association_truth=p.associations+q.associations,page_type_truth=[{"page":1,"type":"INVOICE"},{"page":2,"type":"INVOICE"}])
    # A genuine three-page chain with a single-role middle fragment.
    path=root/"three-page-chain.pdf";c=canvas.Canvas(str(path),pagesize=(PW,PH),invariant=1);pages=[]
    h=["Description","Qty","Unit price","Amount"];roles=["description","quantity","unit_price","amount"]
    for i,rows in enumerate([[["Bearing","2","10.00","20.00"],["Cable","3","",""]],
                            [["","","8.00",""]],
                            [["","","","24.00"],["Screw","1","4.00","4.00"]]]):
        p=Digital(c,i+1);pages.append(p);p.text("Invoice",28,35,18,True);p.field("invoice_number","Invoice number:","CH-572",100)
        if i:p.text("Line item continued",28,130)
        p.table(h,roles,rows,"INVOICE_LINE");c.showPage()
    c.save();a,b,d=pages[0].records[-1]["values"],pages[1].records[0]["values"],pages[2].records[0]["values"]
    def rolemap(*parts):return {r:[v[r] for v in parts if r in v] for r in roles if any(r in v for v in parts)}
    pages[0].records[-1]={"kind":"INVOICE_LINE","values":{**a,**b,**d}};pages[1].records.clear();pages[2].records.pop(0)
    save("three-page-chain","INVOICE",path,pages,
         record_continuation_truth=[{"from_page":1,"to_page":2,"roles":rolemap(a,b)},{"from_page":2,"to_page":3,"roles":rolemap(b,d)}],
         logical_record_truth=[{"from_page":1,"to_page":3,"roles":rolemap(a,b,d)}],open_schema_truth=[],
         association_truth=[a for p in pages for a in p.associations],
         page_type_truth=[{"page":p.number,"type":"INVOICE"} for p in pages])
    (root/"manifest.json").write_text(json.dumps({"version":1,"split":"dev","cases":cases},indent=2)+"\n")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("output",type=Path);create(p.parse_args().output)
