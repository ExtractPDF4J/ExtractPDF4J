"""Paired dev-only spatial benchmark using the unchanged acceptance scorer
and strict assertion audit. Fresh Java process per case/mode, alternate
mode order between cases. Unix child CPU/max RSS diagnostic, not a load test.
"""
import argparse
from collections import Counter, defaultdict
import json
import math
import os
import signal
from pathlib import Path
import resource
import subprocess
import sys
import tempfile
import time

from evaluate import load_manifest, score_case, aggregate, wilson
from audit_evidence import audit

def child(argv):
    start=time.monotonic()
    result=subprocess.run(argv,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,check=False)
    usage=resource.getrusage(resource.RUSAGE_CHILDREN)
    # Linux reports KiB; macOS reports bytes.
    rss_kib=usage.ru_maxrss/1024 if sys.platform=="darwin" else usage.ru_maxrss
    print(json.dumps({"return_code":result.returncode,"seconds":time.monotonic()-start,
                      "cpu_seconds":usage.ru_utime+usage.ru_stime,"child_peak_rss_kib":rss_kib}))
    return result.returncode

def metric(k,n):
    return {"matched":k,"denominator":n,"estimate":k/n if n else None,
            "wilson95_item_level_descriptive":wilson(k,n)}

def summarize(rows):
    total=Counter()
    for r in rows: total.update(r["strict"])
    n=total["observed_values"];bad=total["unsupported_values"]
    times=sorted(r["resource"]["seconds"] for r in rows)
    qs=lambda q:times[max(0,math.ceil(len(times)*q)-1)] if times else None
    return {"documents":len(rows),"legacy":aggregate([r["legacy"] for r in rows]),
            "strict":{"counts":dict(total),"source_support":metric(n-bad,n),
                      "record_grounded_precision":metric(total["grounded_complete_records"],total["complete_records"]),
                      "record_grounded_recall":metric(total["grounded_complete_records"],total["record_truth"])},
            "resource":{"total_seconds":sum(times),"p50_seconds":qs(.5),"p95_seconds":qs(.95),"max_seconds":max(times,default=None),
                        "total_cpu_seconds":sum(r["resource"]["cpu_seconds"] for r in rows),
                        "max_child_peak_rss_kib":max((r["resource"]["child_peak_rss_kib"] for r in rows),default=None)}}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("--manifest-sha",required=True)
    p.add_argument("--output",type=Path,required=True);p.add_argument("--timeout",type=float,default=120)
    p.add_argument("--command",required=True,nargs=argparse.REMAINDER,help="Java command and classpath, without main class")
    a=p.parse_args();manifest,sha=load_manifest(a.manifest,"dev",a.manifest_sha);root=a.manifest.resolve().parent
    classes={"baseline":"DocumentIntelligenceAuditProbe","advanced":"DocumentIntelligenceSpatialProbe"}
    rows={k:[] for k in classes}
    with tempfile.TemporaryDirectory(prefix="epdf-spatial-dev-") as tmp:
        for i,case in enumerate(manifest["cases"]):
            for mode in (list(classes) if i%2==0 else list(reversed(classes))):
                old,new=Path(tmp)/"legacy.json",Path(tmp)/"strict.json"
                old.unlink(missing_ok=True);new.unlink(missing_ok=True)
                command=a.command+[classes[mode],str(root/case["file"]),str(old),str(new)]
                with subprocess.Popen([sys.executable,__file__,"--child",*command],stdout=subprocess.PIPE,
                                      stderr=subprocess.PIPE,text=True,start_new_session=True) as process:
                    try:
                        out,err=process.communicate(timeout=a.timeout)
                    except subprocess.TimeoutExpired:
                        os.killpg(process.pid,signal.SIGKILL);process.communicate()
                        raise RuntimeError(f"Timed out: {case['id']} {mode}")
                    if process.returncode:raise RuntimeError(f"Extractor failed: {case['id']} {mode}")
                stats=json.loads(out)
                if old.stat().st_size>64*1024*1024 or new.stat().st_size>64*1024*1024:
                    raise ValueError("Output exceeds supported benchmark size")
                legacy=json.loads(old.read_text());strict=json.loads(new.read_text())
                result={"case":case["id"],"document_type":case["document_type"],"rotation":case["rotation"],"resource":stats,
                        "legacy":dict(score_case(case,legacy)),"strict":dict(audit(case,strict))}
                rows[mode].append(result)
    result={"split":"dev","manifest_sha256":sha,"acceptance_candidate":False,"documents":len(manifest["cases"]),"modes":{}}
    for mode,cases in rows.items():
        rotation=defaultdict(list);doc_type=defaultdict(list)
        for c in cases:rotation[str(c["rotation"])].append(c);doc_type[c["document_type"]].append(c)
        result["modes"][mode]={**summarize(cases),"by_rotation":{k:summarize(v) for k,v in rotation.items()},
            "by_document_type":{k:summarize(v) for k,v in doc_type.items()},"cases":cases}
    a.output.write_text(json.dumps(result,indent=2)+"\n")
    print(json.dumps({mode:{"legacy":data["legacy"]["counts"],"strict":data["strict"]["counts"],"resource":data["resource"]} for mode,data in result["modes"].items()}))

if __name__=="__main__":
    if len(sys.argv)>1 and sys.argv[1]=="--child":sys.exit(child(sys.argv[2:]))
    main()
