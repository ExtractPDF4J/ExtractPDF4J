#!/usr/bin/env python3
"""Paired synthetic degraded-scan test (no recovery vs adaptive page recovery).

python benchmarks/ocr/smoke_recovery.py -- java -jar path/to/cli.jar
This deliberately reports all cases, including misses, and is not a population benchmark.
"""
import argparse
import json
import random
import subprocess
import tempfile
import time
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont, ImageFilter

LINES = ["SYNTHETIC INVOICE", "Invoice number: TEST-707", "Customer name: EXAMPLE PERSON",
         "Subtotal: $42.00", "Tax: $4.20", "Total: $46.20"]
EXPECTED = {"invoice_number":"TEST-707", "customer_name":"EXAMPLE PERSON",
            "subtotal":"$42.00", "tax":"$4.20", "total":"$46.20"}

def render(font_path, case):
    size, fg, bg = {"clean": (28, 20, 250), "faint": (26, 180, 208),
                   "tiny": (10, 45, 244), "patterned": (23, 65, 215),
                   "blurred": (23, 40, 230)}[case]
    width, height = (460, 230) if case == "tiny" else (850, 460)
    im = Image.new("L", (width,height), bg)
    d = ImageDraw.Draw(im)
    font = ImageFont.truetype(font_path, size)
    for i,line in enumerate(LINES):
        d.text((20,15+i*(size+12)),line,font=font,fill=fg)
    if case == "patterned":
        rng=random.Random(78)
        pixels=im.load()
        for y in range(height):
            for x in range(width):
                v=pixels[x,y]+int(24*(x/width)-15*(y/height))+(12 if (x+y)%13==0 else 0)+rng.randrange(-6,7)
                pixels[x,y]=max(0,min(255,v))
    elif case == "blurred":
        im=im.filter(ImageFilter.GaussianBlur(1.5)).rotate(2,fillcolor=bg)
    elif case == "faint":
        im=im.filter(ImageFilter.GaussianBlur(.4))
    return im.convert("RGB")

def exact(fields):
    values={f["key"]:f["value"] for f in fields}
    return {k for k,v in EXPECTED.items() if values.get(k)==v}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--font",default="/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")
    p.add_argument("command",nargs=argparse.REMAINDER)
    a=p.parse_args()
    command=a.command[1:] if a.command[:1]==["--"] else a.command
    if not command:p.error("Supply CLI command after --")
    totals={"baseline_exact":0,"recovery_exact":0,"candidate_coverage":0,"expected":0}
    with tempfile.TemporaryDirectory(prefix="epdf-recovery-") as directory:
        for case in ["clean","faint","tiny","patterned","blurred"]:
            source=Path(directory)/f"{case}.png"
            render(a.font,case).save(source)
            results=[]
            for name,flags in [("baseline",["--ocr-no-recovery"]),("recovery",[])]:
                target=Path(directory)/f"{case}-{name}.json"
                started=time.monotonic()
                subprocess.run([*command,str(source),"--mode","OCR","--dpi","150","--ocr-no-artifacts",
                                "--out",str(target),*flags],check=True,timeout=120,stdout=subprocess.DEVNULL)
                page=json.loads(target.read_text())["pages"][0]
                primary=exact(page["fields"])
                candidates=set(primary)
                for attempt in page.get("recoveryAttempts",[]):candidates.update(exact(attempt["fields"]))
                results.append((len(primary),len(candidates),len(page.get("recoveryAttempts",[])),round(time.monotonic()-started,2)))
            base,recovered=results
            totals["baseline_exact"]+=base[0];totals["recovery_exact"]+=recovered[0]
            totals["candidate_coverage"]+=recovered[1];totals["expected"]+=len(EXPECTED)
            print(json.dumps({"case":case,"expected":len(EXPECTED),"baseline_exact":base[0],
                              "recovery_exact":recovered[0],"candidate_coverage":recovered[1],"attempts":recovered[2],
                              "baseline_seconds":base[3],"recovery_seconds":recovered[3]}),flush=True)
    print(json.dumps({**totals,"eligible_for_accuracy_claims":False}),flush=True)
if __name__=="__main__":main()
