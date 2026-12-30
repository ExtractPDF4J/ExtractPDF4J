"""Original fictional dev documents for Phase 3 completion.
Never include these source families in independent validation or acceptance."""
import argparse
import hashlib
import json
import time
from pathlib import Path
from PIL import Image, ImageDraw
from generate_dev import Page, bbox, DPI, W, H, SCALE, FONT

def union(boxes):
    a=min(b[0] for b in boxes);z=min(b[1] for b in boxes)
    return [a,z,max(b[0]+b[2] for b in boxes)-a,max(b[1]+b[3] for b in boxes)-z]

def invoice(page,identity,rows,header="hierarchical",continued=False):
    page.text("Fictional Cedar Stationery Services",60,45,bold=True)
    page.text("Invoice",60,105,bold=True)
    page.field("invoice_number","Invoice number:",identity,165)
    if continued: page.text("Continued",60,225,bold=True)
    left,right,top=60,990,330;cw=(right-left)/4;rh=70
    group=header=="hierarchical";has_header=header!="none"
    n=len(rows)+int(has_header)+int(group)
    for y in range(n+1):page.draw.line((left,top+y*rh,right,top+y*rh),fill="black",width=2)
    for col in range(5):
        x=round(left+col*cw);page.draw.line((x,top+(rh if group and 0<col<4 else 0),x,top+n*rh),fill="black",width=2)
    cells=[];r=0
    if group:
        name="Product and service charges"
        page.text(name,left+15,top+20,bold=True)
        cells.append({"row":r,"column":0,"rowSpan":1,"columnSpan":4,"text":name,"box":bbox(left,top,right,top+rh)})
        r+=1
    if has_header:
        for c,t in enumerate(("Description","Qty","Unit price","Amount")):
            page.text(t,left+c*cw+10,top+r*rh+20,bold=True)
            cells.append({"row":r,"column":c,"rowSpan":1,"columnSpan":1,"text":t,"box":bbox(left+c*cw,top+r*rh,left+(c+1)*cw,top+(r+1)*rh)})
        r+=1
    for row in rows:
        values={}
        for c,(role,s) in enumerate(zip(("description","quantity","unit_price","amount"),row)):
            t=page.text(s,left+c*cw+10,top+r*rh+20)
            if role!="description":t["type"]="decimal"
            values[role]=t
            cells.append({"row":r,"column":c,"rowSpan":1,"columnSpan":1,"text":s,"box":bbox(left+c*cw,top+r*rh,left+(c+1)*cw,top+(r+1)*rh)})
        page.records.append({"kind":"INVOICE_LINE","values":values});r+=1
    box=bbox(left,top,right,top+n*rh)
    page.tables.append({"page":page.number,"box":box,"cells":cells});return box

def nested(page):
    page.text("Fictional Workshop Inspection Form",60,40,bold=True)
    page.text("Inspection layout with embedded inventory",60,110)
    left,mid,right=60,390,990;top,header,split,bottom=300,380,680,960
    for y in (top,header,bottom):page.draw.line((left,y,right,y),fill="black",width=3)
    page.draw.line((mid,split,right,split),fill="black",width=3)
    for x in (left,right):page.draw.line((x,top,x,bottom),fill="black",width=3)
    page.draw.line((mid,header,mid,bottom),fill="black",width=3)
    page.text("Inspection overview",left+15,top+20,bold=True)
    page.text("Inventory details",left+15,header+35)
    page.text("Pending inspection",mid+15,split+35)
    x0,x1,x2=480,690,900;y0,y1,y2=440,510,580;inner=[]
    for x in (x0,x1,x2):page.draw.line((x,y0,x,y2),fill="black",width=3)
    for y in (y0,y1,y2):page.draw.line((x0,y,x2,y),fill="black",width=3)
    regions=[]
    for row,values in enumerate((("Component","Count"),("Bracket","4"))):
        for col,t in enumerate(values):
            v=page.text(t,x0+col*(x1-x0)+12,y0+row*(y1-y0)+20);regions.append(v["box"])
            inner.append({"row":row,"column":col,"rowSpan":1,"columnSpan":1,"text":t,
                "box":bbox(x0+col*(x1-x0),y0+row*(y1-y0),x0+(col+1)*(x1-x0),y0+(row+1)*(y1-y0))})
    # This is the literal parent cell's row-major visible content, also
    # individually annotated above as child source observations.
    compound="Component Count Bracket 4"
    page.observations.append({"page":page.number,"text":compound,"box":union(regions)})
    outer=bbox(left,top,right,bottom);parent=bbox(mid,header,right,split)
    cells=[{"row":0,"column":0,"rowSpan":1,"columnSpan":2,"text":"Inspection overview","box":bbox(left,top,right,header)},
           {"row":1,"column":0,"rowSpan":2,"columnSpan":1,"text":"Inventory details","box":bbox(left,header,mid,bottom)},
           {"row":1,"column":1,"rowSpan":1,"columnSpan":1,"text":compound,"box":parent},
           {"row":2,"column":1,"rowSpan":1,"columnSpan":1,"text":"Pending inspection","box":bbox(mid,split,right,bottom)}]
    page.tables.append({"page":page.number,"box":outer,"cells":cells})
    return {"page":page.number,"box":bbox(x0,y0,x2,y2),"parentTable":outer,"parentCell":parent,"cells":inner}

def prose(page):
    page.text("Three independent columns in a fictional training newsletter",45,70,bold=True)
    lines=(("Review the plan","Gather the tools","Discuss the draft","Record the notes"),
           ("Observe the light","Check the leaves","Protect the roots","Water the soil"),
           ("Select the topic","Draft the text","Polish the words","Share the result"))
    targets=[]
    for i,column in enumerate(lines):
        boxes=[page.text(text,45+i*320,270+r*62)["box"] for r,text in enumerate(column)]
        targets.append({"page":page.number,"box":union(boxes),"role":"SPATIAL_COLUMN"})
    page.text("Complete the fictional activity before the next training session",45,700,bold=True)
    return targets

def mixed(page):
    page.text("Fictional Orientation Control Sheet",45,50,bold=True)
    page.text("Read the main section independently.",45,130)
    for r,t in enumerate(("Display the notes beside the example","Inspect the original source carefully","Review any uncertain result separately","Keep the document unchanged")):
        page.text(t,45,240+r*78)
    raw=Image.new("RGB",(500,180),"white");draw=ImageDraw.Draw(raw)
    observations=[]
    for i,t in enumerate(("Side reference instructions","Review original source","Keep this margin separate")):
        draw.text((15,12+i*50),t,font=FONT,fill="black")
        x0,y0,x1,y1=draw.textbbox((15,12+i*50),t,font=FONT)
        # Rotate CCW 90 within the isolated pasted region.
        a,b,c,d=y0,500-x1,y1,500-x0
        observations.append({"page":page.number,"text":t,"box":bbox(790+a,250+b,790+c,250+d)})
    page.image.paste(raw.rotate(90,expand=True), (790,250))
    page.observations.extend(observations)
    return [{"page":page.number,"box":union([x["box"] for x in observations]),"role":"LOCAL_ORIENTATION_CW_90"}]

def create(root):
    root.mkdir(parents=True,exist_ok=True);cases=[]
    def save(name,typ,pages,**extras):
        path=root/(name+(".pdf" if len(pages)>1 else ".png"))
        if len(pages)>1:
            fixed=time.gmtime(0);pages[0].image.save(path,"PDF",resolution=DPI,save_all=True,append_images=[p.image for p in pages[1:]],title=name,creationDate=fixed,modDate=fixed)
        else:pages[0].image.save(path)
        cases.append({"id":name,"file":path.name,"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),
            "rights":"Original fictional development-only material generated in the repository","document_type":typ,"content":"printed","rotation":0,
            "family_id":"dev-completion-"+name,**{k:[x for p in pages for x in getattr(p,k)] for k in ("fields","records","tables","observations")},
            "nested_tables":[],"continuations":[],"regions":[],**extras})
    p=Page();invoice(p,"HC-301",[["Paper","2","8.00","16.00"],["Folders","3","4.00","12.00"]]);save("hierarchical-invoice","INVOICE",[p])
    a=Page(1);b=Page(2);ab=invoice(a,"CT-401",[["Pens","2","3.50","7.00"],["Stands","3","6.00","18.00"]])
    bb=invoice(b,"CT-401",[["Tape","4","2.00","8.00"],["Notebooks","2","6.00","12.00"]],header="none",continued=True)
    save("continued-invoice","INVOICE",[a,b],continuations=[{"from_page":1,"to_page":2,"from_box":ab,"to_box":bb}])
    a=Page(1);b=Page(2);invoice(a,"PK-501",[["Clips","2","1.00","2.00"],["Labels","3","2.00","6.00"]],header="flat")
    invoice(b,"PK-502",[["File","1","4.00","4.00"],["Tray","2","3.00","6.00"]],header="flat")
    save("separate-invoice-packet","INVOICE",[a,b])
    p=Page();child=nested(p);save("nested-inspection","FORM",[p],nested_tables=[child])
    p=Page();regions=prose(p);save("three-column-prose","UNKNOWN",[p],regions=regions)
    p=Page();regions=mixed(p);save("mixed-orientation","UNKNOWN",[p],regions=regions)
    (root/"manifest.json").write_text(json.dumps({"version":1,"split":"dev","cases":cases},indent=2)+"\n")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--output",type=Path,required=True)
    create(p.parse_args().output)
