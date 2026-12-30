"""Paired fresh-JVM development sweep with process-tree peak RSS.

Compile DevelopmentSweep.java against the core classpath first; include its
classes and the corresponding core runtime dependencies in both arguments.
Requires psutil for local benchmark process-tree sampling, not for OCR.
"""
import argparse
import json
import os
from pathlib import Path
import statistics
import subprocess
import time
import psutil
from adaptive_sweep import score
from benchmark import load_manifest, sha256

def profile(cases, command, folder, timeout=300):
    folder.mkdir(parents=True,exist_ok=True)
    start=time.monotonic()
    peak=0
    with (folder/"stdout.log").open("w") as out:
        p=subprocess.Popen([*command,str(folder),*(c["image"] for c in cases)],
                           env=dict(os.environ,OMP_THREAD_LIMIT="1"),stdout=out,stderr=subprocess.STDOUT)
        root=psutil.Process(p.pid)
        while p.poll() is None:
            if time.monotonic()-start>timeout:
                try:
                    for child in root.children(recursive=True):
                        try:child.kill()
                        except psutil.Error:pass
                    root.kill()
                except psutil.Error:pass
                p.wait()
                raise TimeoutError(f"Recognition timed out; see {folder/'stdout.log'}")
            try:
                mem=0
                for proc in [root,*root.children(recursive=True)]:
                    try:mem+=proc.memory_info().rss
                    except psutil.Error:pass
                peak=max(peak,mem)
            except psutil.Error:pass
            time.sleep(.05)
    if p.returncode:raise RuntimeError(f"Recognition failed; see {folder/'stdout.log'}")
    elapsed=time.monotonic()-start
    for c in cases:
        if sha256(Path(c["image"]))!=c["sha256"]:
            raise ValueError("Input changed: "+c["id"])
    actual={"documents":{c["id"]:dict(text=(folder/(c["id"]+".txt")).read_text(),
              input_sha256=c["sha256"],mode=c["mode"]) for c in cases}}
    return dict(seconds=round(elapsed,3),peak_tree_rss_kib=peak//1024,**score(cases,actual))

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path)
    p.add_argument("--baseline-classpath",required=True)
    p.add_argument("--feature-classpath",required=True)
    p.add_argument("--java",default="java")
    p.add_argument("--runs",type=int,default=5)
    p.add_argument("--heap",default="384m")
    p.add_argument("--timeout-seconds",type=int,default=300)
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    if not 1<=a.runs<=20:p.error("runs must be between 1 and 20")
    if not 1<=a.timeout_seconds<=3600:p.error("timeout must be between 1 and 3600 seconds")
    cases=load_manifest(a.manifest,True)["cases"]
    a.output.mkdir(parents=True,exist_ok=True)
    arms={"baseline":a.baseline_classpath,"feature":a.feature_classpath}
    results=[]
    for run in range(a.runs):
        for arm in list(arms) if run%2==0 else reversed(arms):
            command=[a.java,"-Xmx"+a.heap,"-cp",arms[arm],"DevelopmentSweep"]
            row=dict(arm=arm,run=run+1,**profile(cases,command,a.output/f"{arm}-{run+1}",a.timeout_seconds))
            results.append(row)
            (a.output/"results.json").write_text(json.dumps(results,indent=2)+"\n")
            print(row,flush=True)
    summary={arm:dict(median_seconds=statistics.median(r["seconds"] for r in results if r["arm"]==arm),
                      max_sampled_tree_rss_kib=max(r["peak_tree_rss_kib"] for r in results if r["arm"]==arm))
             for arm in arms}
    print(json.dumps(summary,indent=2))

if __name__=="__main__":
    main()
