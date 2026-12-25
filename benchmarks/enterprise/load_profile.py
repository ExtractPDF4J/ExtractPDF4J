#!/usr/bin/env python3
"""Bounded, loopback-only sustained OCR test; profiles aggregate service/child RSS and CPU."""
import argparse
import concurrent.futures as futures
import json
import os
import statistics
import threading
import time
from collections import Counter
from pathlib import Path
import psutil
from probe import fixture,loopback,multipart,valid_invoice

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("base_url");p.add_argument("--seconds",type=int,default=120)
    p.add_argument("--clients",type=int,default=3);p.add_argument("--pid",type=int)
    p.add_argument("--output",type=Path,required=True);p.add_argument("--min-success",type=int,default=10)
    a=p.parse_args()
    if not 10<=a.seconds<=3600 or not 1<=a.clients<=8: p.error("Bound seconds to 10–3600 and clients to 1–8")
    endpoint=loopback(a.base_url)+"/api/extract/document";key=os.environ.get("EXTRACTPDF4J_TEST_API_KEY","")
    png,pdf=fixture();samples=[];counts=Counter();times=[];lock=threading.Lock()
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
                source,filename=(png,"load.png") if n%2==0 else (pdf,"load.pdf")
                status,headers,body=multipart(endpoint,source,filename,key=key)
                if status==200:
                    kind="200-correct" if valid_invoice(body) and headers.get("cache-control")=="no-store" else "200-invalid"
                elif status==429:
                    kind="429-admitted-backpressure" if headers.get("retry-after") and headers.get("cache-control")=="no-store" else "429-invalid"
                else:kind=str(status)
            except Exception as exc:kind="transport-error:"+type(exc).__name__
            elapsed=time.monotonic()-sent
            with lock:
                counts[kind]+=1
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
            "passed":len(times)>=a.min_success and set(counts)<= {"200-correct","429-admitted-backpressure"}}
    a.output.write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps({k:v for k,v in report.items() if k!="resource_samples"},indent=2))
    if not report["passed"]:raise SystemExit(1)
if __name__=="__main__":main()
