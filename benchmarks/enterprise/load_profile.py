#!/usr/bin/env python3
"""Bounded, loopback-only sustained OCR test; profiles aggregate service/child RSS and CPU."""
import argparse
import concurrent.futures as futures
import json
import io
import os
import statistics
import threading
import time
from collections import Counter
from pathlib import Path
import psutil
from probe import fixture,loopback,multipart
from PIL import Image, ImageDraw, ImageFont

def workload(extended=False):
    """Synthetic documents with exact field checks; no user documents or public load."""
    png,pdf=fixture()
    cases=[("invoice-png",png,"load.png",{"invoice_number":"LOAD-7319","total":"$57.50"}),
           ("invoice-pdf",pdf,"load.pdf",{"invoice_number":"LOAD-7319","total":"$57.50"})]
    font=ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",30)
    for name,lines,expected in [
        ("gp",["EXAMPLE GP RECEIPT","Patient Name: SAMPLE PERSON","Practitioner: DR SAMPLE",
                "Consultation Date: 25/12/2026","Subtotal: $50.00","GST: $7.50","Total amount: $57.50"],
         {"patient_name":"SAMPLE PERSON","provider":"DR SAMPLE","total":"$57.50"}),
        ("claim",["FICTIONAL INSURANCE CLAIM","Claim number: TEST-100","Policy number: SAMPLE-200",
                  "Patient name: SAMPLE PERSON","Provider number: TEST-01","Claim amount: $125.00"],
         {"claim_number":"TEST-100","policy_number":"SAMPLE-200","claim_amount":"$125.00"}),
        ("form",["FICTIONAL EQUIPMENT CHECK","Custom batch reference: Z-010","Equipment colour: BLUE",
                 "Inspection zone: A-12","Inspector alias: SAMPLE"],
         {"custom_batch_reference":"Z-010","equipment_colour":"BLUE","inspection_zone":"A-12"})
    ]:
        image=Image.new("RGB",(1100,800),"white")
        draw=ImageDraw.Draw(image)
        for i,line in enumerate(lines):draw.text((45,40+i*70),line,font=font,fill="black")
        buf=io.BytesIO();image.save(buf,format="PDF",resolution=150)
        cases.append((name+"-pdf",buf.getvalue(),name+".pdf",expected))
        buf=io.BytesIO();image.save(buf,format="PNG")
        cases.append((name+"-png",buf.getvalue(),name+".png",expected))
    if extended:
        # Each page has a distinct ID and total: validate page association, not just a flattened map.
        sheets=[]; page_truth=[]
        for n,amount in [(1,"$10.50"),(2,"$23.75"),(3,"$90.00")]:
            page=Image.new("RGB",(1100,800),"white");draw=ImageDraw.Draw(page)
            for i,line in enumerate(["FICTIONAL INVOICE",f"Invoice Number: MULTI-{n}01","Invoice Date: 2026-12-20",f"Total: {amount}"]):
                draw.text((45,40+i*95),line,font=font,fill="black")
            sheets.append(page);page_truth.append({"invoice_number":f"MULTI-{n}01","total":amount})
        buf=io.BytesIO();sheets[0].save(buf,format="PDF",resolution=150,save_all=True,append_images=sheets[1:])
        cases.append(("three-page-pdf",buf.getvalue(),"three.pdf",page_truth))
        buf=io.BytesIO();sheets[0].save(buf,format="PDF",resolution=150,save_all=True,append_images=sheets[1:2])
        cases.append(("two-page-pdf",buf.getvalue(),"two.pdf",page_truth[:2]))
    return cases

def correct_fields(body,expected):
    try:
        doc=json.loads(body)
        if isinstance(expected,list):
            pages=doc["pages"]
            if len(pages)!=len(expected):return False
            for page,truth in zip(pages,expected):
                values={}
                for f in page["fields"]:values.setdefault(f["key"],[]).append(f["value"])
                if any(values.get(k)!=[v] for k,v in truth.items()):return False
            return True
        values={f["key"]:f["value"] for p in doc["pages"] for f in p["fields"]}
        return all(values.get(k)==v for k,v in expected.items())
    except (ValueError, KeyError, TypeError):
        return False

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("base_url");p.add_argument("--seconds",type=int,default=120)
    p.add_argument("--clients",type=int,default=3);p.add_argument("--pid",type=int)
    p.add_argument("--output",type=Path,required=True);p.add_argument("--min-success",type=int,default=10)
    p.add_argument("--extended",action="store_true",help="Add synthetic two/three-page PDFs with page-specific exact field checks")
    p.add_argument("--min-per-case",type=int,default=1)
    p.add_argument("--p95-limit",type=float,help="Optional preregistered successful request p95 ceiling in seconds")
    a=p.parse_args()
    if not 10<=a.seconds<=3600 or not 1<=a.clients<=8 or not 1<=a.min_per_case<=100 or a.min_success<1 or (a.p95_limit is not None and not 0<a.p95_limit<=150): p.error("Invalid duration, clients or acceptance ceilings")
    endpoint=loopback(a.base_url)+"/api/extract/document";key=os.environ.get("EXTRACTPDF4J_TEST_API_KEY","")
    cases=workload(a.extended);samples=[];counts=Counter();per_case={case[0]:Counter() for case in cases};times=[];lock=threading.Lock()
    stop=threading.Event();start=time.monotonic();deadline=start+a.seconds
    def monitor():
        if not a.pid:return
        try:root=psutil.Process(a.pid)
        except psutil.NoSuchProcess:return
        while not stop.is_set():
            try:procs=[root]+root.children(recursive=True)
            except psutil.NoSuchProcess:break
            rss=0;cpu=0
            for proc in procs:
                try:
                    rss+=proc.memory_info().rss; t=proc.cpu_times();cpu+=t.user+t.system
                except (psutil.NoSuchProcess,psutil.AccessDenied):pass
            samples.append({"elapsed":round(time.monotonic()-start,2),"rss_mib":round(rss/1048576,2),"cpu_seconds_live_processes":round(cpu,2),"processes":len(procs)})
            stop.wait(.5)
    def client(client_id):
        n=client_id
        while time.monotonic()<deadline:
            sent=time.monotonic()
            try:
                name,source,filename,expected=cases[n%len(cases)]
                status,headers,body=multipart(endpoint,source,filename,key=key)
                if status==200:
                    kind="200-correct" if correct_fields(body,expected) and headers.get("cache-control")=="no-store" else "200-invalid"
                elif status==429:
                    kind="429-admitted-backpressure" if headers.get("retry-after") and headers.get("cache-control")=="no-store" else "429-invalid"
                else:kind=str(status)
            except Exception as exc:kind="transport-error:"+type(exc).__name__
            elapsed=time.monotonic()-sent
            with lock:
                counts[kind]+=1;per_case[name][kind]+=1
                if kind=="200-correct":times.append(elapsed)
            n+=1
            time.sleep(.15 if kind.startswith("429") else .02)
    m=threading.Thread(target=monitor,daemon=True);m.start()
    try:
        with futures.ThreadPoolExecutor(max_workers=a.clients) as pool:
            list(pool.map(client,range(a.clients)))
    finally:stop.set();m.join()
    duration=time.monotonic()-start
    ordered=sorted(times)
    quantile=lambda q:round(ordered[min(len(ordered)-1,int((len(ordered)-1)*q))],3) if ordered else None
    report={"duration_seconds":round(duration,2),"target_seconds":a.seconds,"clients":a.clients,"requests":dict(counts),
            "accepted_per_second":round(len(times)/duration,3),"p50_sec":quantile(.5),"p95_sec":quantile(.95),"max_sec":round(max(times),3) if times else None,
            "rss_mib_peak":max((s["rss_mib"] for s in samples),default=None),"rss_mib_first":samples[0]["rss_mib"] if samples else None,
            "rss_mib_last":samples[-1]["rss_mib"] if samples else None,"resource_samples":samples,
            "case_counts":{name:dict(count) for name,count in per_case.items()},
            "synthetic_suite":"extended-multipage" if a.extended else "original-eight", "minimum_successes_per_case":a.min_per_case,"p95_limit":a.p95_limit,
            "passed":len(times)>=a.min_success and set(counts)<= {"200-correct","429-admitted-backpressure"}
                and all(count["200-correct"]>=a.min_per_case for count in per_case.values())
                and (a.p95_limit is None or (quantile(.95) is not None and quantile(.95)<=a.p95_limit))}
    a.output.write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps({k:v for k,v in report.items() if k!="resource_samples"},indent=2))
    if not report["passed"]:raise SystemExit(1)
if __name__=="__main__":main()
