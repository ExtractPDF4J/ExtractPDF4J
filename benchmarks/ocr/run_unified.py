#!/usr/bin/env python3
"""Run the actual unified OCR CLI over a frozen, local benchmark manifest."""
import argparse
import copy
import json
import os
import platform
import subprocess
import tempfile
import time
from pathlib import Path
from benchmark import load_manifest

def extract_layout(doc, case):
    """Return source-coordinate evidence, never relabel incompatible coordinates."""
    if "layout" not in case:
        return None
    target=case["layout"]["coordinateSystem"]
    pages=doc["evidence"]["pages"]
    requested=case.get("layout_page",1)
    page=next((p for p in pages if p["page"]==requested),None)
    if page is None:return None
    result=copy.deepcopy(page["layout"])
    if target=="source-image pixels":
        scale=page["dpi"]/72
    elif target=="rendered-page points":
        scale=1
    else:raise ValueError("Unsupported ground-truth coordinate system: "+target)
    def scale_item(item):
        if "box" in item:item["box"]=[v*scale for v in item["box"]]
        if "sourcePolygon" in item:item["sourcePolygon"]=[[v*scale for v in pt] for pt in item["sourcePolygon"]]
    for block in result.get("blocks",[]):scale_item(block)
    for table in result.get("tables",[]):
        scale_item(table)
        for cell in table.get("cells",[]):scale_item(cell)
    result["coordinateSystem"]=target
    return result

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("--version",required=True)
    p.add_argument("--output",type=Path,required=True);p.add_argument("--allow-unverified",action="store_true")
    p.add_argument("--engine",default="tesseract",choices=["tesseract","paddleocr"])
    p.add_argument("--content",choices=["manifest","PRINTED","HANDWRITTEN","MIXED"],default="manifest",
                   help="Declare content from manifest or use one explicit mode for every input")
    p.add_argument("--language",default="eng");p.add_argument("--dewarp",action="store_true");p.add_argument("--adaptive",action="store_true")
    p.add_argument("--command",nargs=argparse.REMAINDER,required=True)
    a=p.parse_args();m=load_manifest(a.manifest,a.allow_unverified)
    if not a.command:p.error("Supply the exact Java CLI invocation after --command")
    r={"engine":"extractpdf4j","version":a.version,
       "settings":{"mode":"OCR","provider":a.engine,"language":a.language,"dewarp":a.dewarp,"adaptive":a.adaptive,"per_case_dpi":True,"content":a.content},
       "hardware":{"os":platform.platform(),"machine":platform.machine(),"logical_cpus":os.cpu_count()},
       "documents":{}}
    for case in m["cases"]:
        source=(a.manifest.parent/case["pdf"]) if case.get("input_kind")=="image-pdf" else (a.manifest.parent/case["image"])
        with tempfile.TemporaryDirectory(prefix="epdf-bench-") as tmp:
            dest=Path(tmp)/"out.json";dpi=case.get("dpi",150)
            declared = case.get("content", "printed").upper() if a.content == "manifest" else a.content
            if declared not in ("PRINTED","HANDWRITTEN","MIXED"):
                raise ValueError("Unsupported content declaration for "+case["id"])
            # Tesseract is the deliberately printed-only baseline on handwriting;
            # use --content PRINTED explicitly to request that comparison.
            cmd=[*a.command,str(source),"--mode","OCR","--dpi",str(dpi),"--ocr-engine",a.engine,"--ocr-content",declared,"--ocr-language",a.language,"--out",str(dest)]
            if a.dewarp:cmd.append("--ocr-dewarp")
            if a.adaptive:cmd.append("--ocr-adaptive")
            started=time.monotonic()
            try:
                subprocess.run(cmd,check=True,timeout=240,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
                doc=json.loads(dest.read_text())
            except (subprocess.SubprocessError,OSError,ValueError) as ex:
                # No fictional output and no dropping errors from the denominator.
                print(f"{case['id']}: failed ({type(ex).__name__})",flush=True)
                continue
            fields={}
            for field_id,selector in case.get("field_selectors",{}).items():
                page=next((p for p in doc["pages"] if p["page"]==selector.get("page",1)),None)
                candidates=[] if page is None else [f for f in page["fields"] if f["key"]==selector["key"]]
                occurrence=selector.get("occurrence",1)
                if isinstance(occurrence,int) and 1<=occurrence<=len(candidates):
                    f=candidates[occurrence-1];fields[field_id]={"text":f["value"],"accepted":not f["requiresReview"]}
            result={"input_sha256":case["sha256"],"input_kind":case.get("input_kind","image"),
                    "mode":case.get("mode","full-page"),"declared_content":declared,"text":doc["text"],"fields":fields,
                    "runtime_seconds":round(time.monotonic()-started,6),"document_type":doc["documentType"]}
            if case.get("pdf_sha256"):result["pdf_sha256"]=case["pdf_sha256"]
            layout=extract_layout(doc,case)
            if layout is not None:result["layout"]=layout
            r["documents"][case["id"]]=result
            print(f"{case['id']}: observed",flush=True)
    a.output.write_text(json.dumps(r,ensure_ascii=False,indent=2)+"\n")
if __name__=="__main__": main()
