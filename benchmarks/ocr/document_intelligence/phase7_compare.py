"""Phase 7 paired diagnostics for DEV/validation only; frozen acceptance is separate.

Grounded fields use the unchanged field scorer. Whole records require one-to-one
matching of all grouped roles. Exact cells additionally require table region,
row, column, spans, literal text and grounded evidence. No missing-value guesses.
The vendor JSON is a neutral interchange, NOT an ABBYY native file format.
"""
import argparse
from collections import defaultdict
import hashlib
import json
import math
import os
from pathlib import Path
import random
import re
import shlex
import subprocess
import tempfile
import time

from evaluate import (box_valid, cell_key, iou, maximum_matching, metric,
                      normalize, same_region)
from evaluate_fields import (COLUMNS, STRATA, KINDS, common_predictions, core_predictions,
                             load_cases, role, score, tags, truth_fields, visible)

HEX = re.compile(r"[0-9a-f]{64}")
REV = re.compile(r"[0-9a-f]{40}")
SIZE_LIMIT = 64 * 1024 * 1024
EXTRA = ("record_tp", "record_pred", "record_truth", "cell_tp", "cell_pred", "cell_truth")
METRICS = {"fields": "field", "records": "record", "cells": "cell"}


def sha(path):
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def read_json(path):
    if not path.is_file() or path.stat().st_size > SIZE_LIMIT:
        raise ValueError("Missing or oversized JSON")
    def unique(pairs):
        result = {}
        for k, v in pairs:
            if k in result:
                raise ValueError("Duplicate JSON key")
            result[k] = v
        return result
    return json.loads(path.read_text(), object_pairs_hook=unique,
                      parse_constant=lambda _: (_ for _ in ()).throw(ValueError("Nonfinite JSON")))


def bind_file(root, relative, expected):
    if not isinstance(relative, str) or not HEX.fullmatch(expected):
        raise ValueError("Missing committed file digest")
    path = (root / relative).resolve()
    if not path.is_relative_to(root.resolve()) or not path.is_file() or sha(path) != expected:
        raise ValueError("Missing, unsafe or altered input/export")
    return path


def check_lock(path, expected, manifest_sha, revision, split, engine, command=None, exclusions=None):
    if not HEX.fullmatch(expected) or sha(path) != expected:
        raise ValueError("Benchmark lock digest mismatch")
    lock = read_json(path)
    if (lock.get("version") != 1 or lock.get("manifest_sha256") != manifest_sha
            or lock.get("core_revision") != revision or lock.get("split") != split
            or lock.get("engine") != engine
            or not isinstance(lock.get("settings"), dict) or not lock["settings"]
            or not isinstance(lock.get("environment"), dict) or not lock["environment"]
            or type(lock.get("timeout_seconds")) != int or lock["timeout_seconds"] <= 0):
        raise ValueError("Benchmark lock does not bind settings, environment and exact inputs")
    if split == "validation" and (exclusions is None or lock.get("exclusions_sha256") != sha(exclusions)):
        raise ValueError("Validation exclusion catalogue must be locked")
    if command is not None and lock.get("core_command") != command:
        raise ValueError("Core command differs from locked command")
    if not isinstance(lock.get("engine_version"),str) or not lock["engine_version"].strip():
        raise ValueError("Exact vendor build required")
    artifact = bind_file(path.resolve().parent, lock["core_artifact_file"], lock["core_artifact_sha256"])
    # Bind the verified CLI artifact to the actually invoked command/classpath.
    if command is not None and not any(Path(piece).resolve() == artifact for arg in command
                                     for piece in arg.split(os.pathsep) if piece):
        raise ValueError("Locked core artifact missing from command")
    return lock


def load_vendor(ledger_path, ledger_sha, cases, lock, lock_sha):
    """Require original exports and neutral mapped outputs, with explicit failures.

    Digest verification proves binding/integrity, not product authenticity or
    mapping correctness; those require independent review of native outputs.
    """
    if not HEX.fullmatch(ledger_sha) or sha(ledger_path) != ledger_sha:
        raise ValueError("Export ledger digest mismatch")
    ledger = read_json(ledger_path)
    if (ledger.get("version") != 1 or ledger.get("lock_sha256") != lock_sha
            or ledger.get("engine") != lock["engine"]
            or ledger.get("engine_version") != lock.get("engine_version")
            or not isinstance(ledger.get("engine_version"), str)
            or not ledger["engine_version"].strip()):
        raise ValueError("Export ledger provenance mismatch")
    root = ledger_path.resolve().parent
    bind_file(root, ledger["mapping_file"], lock["mapping_sha256"])
    runs = ledger["cases"]
    if not isinstance(runs, dict) or set(runs) != {c["id"] for c in cases}:
        raise ValueError("Ledger must include every input exactly once, including failures")
    results = {}
    raw_paths = set()
    raw_successes = 0
    for case in cases:
        r = runs[case["id"]]
        if r["input_sha256"] != case["sha256"] or r["status"] not in {"ok", "failed", "timeout"}:
            raise ValueError("Vendor run not bound to the exact input")
        elapsed = r["elapsed_seconds"]
        if type(elapsed) not in (int, float) or not math.isfinite(elapsed) or elapsed < 0:
            raise ValueError("Missing nonnegative wall-clock duration")
        if r["status"] == "ok":
            raw = bind_file(root, r["native_file"], r["native_sha256"])
            converted = bind_file(root, r["mapped_file"], r["mapped_sha256"])
            if raw == converted or raw in raw_paths:
                raise ValueError("Native export must be a distinct original file per input")
            raw_paths.add(raw)
            doc = read_json(converted)
            if (doc.get("schemaVersion") != 2 or doc.get("inputSha256") != case["sha256"]
                    or doc.get("nativeSha256") != r["native_sha256"]
                    or doc.get("mappingSha256") != lock["mapping_sha256"]):
                raise ValueError("Mapped output not bound to native export, mapping and input")
            raw_successes += 1
        else:
            if any(k in r for k in ("native_file", "mapped_file", "native_sha256", "mapped_sha256")):
                raise ValueError("Failed extraction cannot silently contribute output")
            doc = None
        results[case["id"]] = (doc, elapsed)
    if not raw_successes:
        raise ValueError("No actual successful native exports; comparative evidence unavailable")
    return results


def supported_match(a, b):
    return (a.get("evidence_ok") is True and a.get("page") == b["page"]
            and isinstance(a.get("text"), str) and normalize(a["text"]) == normalize(b["text"])
            and same_region(a.get("box"), b["box"]))


def score_structures(case, doc, fmt, primary, audit):
    target_records = [{**r, "kind": KINDS.get(r["kind"], r["kind"]), "values": {role(k, "record"): v for k, v in r["values"].items()}}
                      for r in case["records"]]
    if fmt == "core":
        base = doc["source"] if "source" in doc else doc
        records = doc["records"] if "source" in doc else base["records"]
        groups = {}
        for r in records:
            if r["id"] in groups:
                raise ValueError("Duplicate record ID")
            groups[r["id"]] = {"kind": KINDS.get(r["kind"], r["kind"]), "complete": r["complete"], "roles": defaultdict(list)}
        for v in primary:
            if v["surface"].startswith("record:"):
                groups[v["record_id"]]["roles"][v["role"]].append(v)
        nodes = {n["id"]: n for n in base["graph"]["nodes"]}
        if len(nodes) != len(base["graph"]["nodes"]):
            raise ValueError("Duplicate graph ID")
        tables = {n["id"]: {"page": n["page"], "box": n["sourceBox"], "cells": []}
                  for n in nodes.values() if n["kind"] == "TABLE"}
        audits = {v["assertion_id"]: v for v in audit if v["surface"] == "cell"}
        seen = set()
        for c in base["cells"]:
            cid = c["id"]
            parent = cid.rsplit("/cell/", 1)[0]
            if cid in seen or cid not in nodes or parent not in tables:
                raise ValueError("Invalid cell topology")
            seen.add(cid)
            n = nodes[cid]
            if n["kind"] != "CELL" or n["page"] != c["page"] or tables[parent]["page"] != c["page"]:
                raise ValueError("Invalid cell page")
            if any(int(n["attributes"][k]) != c[k] for k in ("row","column","rowSpan","columnSpan")):
                raise ValueError("Conflicting cell span")
            v = c["assertion"]
            if v["state"] == "OBSERVED":
                value, grounded = v["observedText"], audits.get(cid, {}).get("evidence_ok", False)
            elif (v["state"] == "UNRESOLVED" and v["reason"] == "ABSENT_VALUE"
                  and not v["evidenceRefs"] and not n["evidenceRefs"]
                  and v.get("candidateNotAsserted") is None):
                value, grounded = "", True
            else:
                continue
            tables[parent]["cells"].append({**c, "text": value, "box": n["sourceBox"], "evidence_ok": grounded})
    else:
        groups = {}
        for r in doc["records"]:
            if not isinstance(r["id"], str) or not r["id"] or r["id"] in groups or type(r["complete"]) is not bool:
                raise ValueError("Malformed/duplicate vendor record group")
            groups[r["id"]] = {"kind": r["kind"], "complete": r["complete"], "roles": defaultdict(list)}
        for v in primary:
            if v["surface"].startswith("record:"):
                g = groups[v["record_id"]]
                if v["surface"] != "record:" + g["kind"]:
                    raise ValueError("Record kind/group conflict")
                g["roles"][v["role"]].append(v)
        tables = {}
        for t in doc["tables"]:
            if not isinstance(t["id"], str) or not t["id"] or t["id"] in tables or not box_valid(t["box"]) or type(t["page"]) is not int or t["page"] < 1:
                raise ValueError("Malformed/duplicate vendor table")
            tables[t["id"]] = {**t, "cells": []}
        used = set()
        for v in doc["values"]:
            if v["surface"] != "cell":
                continue
            t = tables[v["table_id"]]
            if v["page"] != t["page"]:
                raise ValueError("Foreign cell page")
            coords = tuple(v[k] for k in ("row","column","rowSpan","columnSpan"))
            if any(type(x) is not int for x in coords) or min(coords[:2]) < 0 or min(coords[2:]) < 1:
                raise ValueError("Invalid cell span")
            key = (v["table_id"], *coords)
            if key in used:
                raise ValueError("Duplicate cell slot")
            used.add(key)
            if v["state"] == "OBSERVED":
                value, grounded = v["text"], visible(v, case["observations"])
            elif v["state"] == "UNRESOLVED" and v.get("empty") is True and not v.get("text"):
                value, grounded = "", True
            else:
                continue
            t["cells"].append({**v, "text": value, "evidence_ok": grounded})
    def record_match(a, b):
        return (a["complete"] and a["kind"] == b["kind"] and set(a["roles"]) == set(b["values"])
                and all(len(a["roles"][k]) == 1 and supported_match(a["roles"][k][0], v)
                        for k, v in b["values"].items()))
    predicted = list(groups.values())
    table_preds = list(tables.values())
    pairs = maximum_matching(table_preds, case["tables"],
                             lambda a,b: a["page"] == b["page"] and iou(a["box"], b["box"]) >= .5)
    cell_tp = sum(len(maximum_matching(table_preds[i]["cells"], case["tables"][j]["cells"],
                  lambda a,b: a["evidence_ok"] and cell_key(a) == cell_key(b) and same_region(a["box"], b["box"])))
                  for i,j in pairs)
    return dict(record_pred=len(predicted), record_truth=len(target_records),
                record_tp=len(maximum_matching(predicted, target_records, record_match)),
                cell_pred=sum(len(t["cells"]) for t in table_preds), cell_truth=sum(len(t["cells"]) for t in case["tables"]),
                cell_tp=cell_tp)


def score_one(case, doc, fmt):
    if doc is None:
        return {**score(case), "record_tp": 0, "record_pred": 0, "record_truth": len(case["records"]),
                "cell_tp": 0, "cell_pred": 0, "cell_truth": sum(len(t["cells"]) for t in case["tables"])}
    if fmt == "common":
        if doc["schemaVersion"] != 2:
            raise ValueError("Version 2 grouping required")
        doc = {**doc, "schemaVersion": 1}
    primary,audit,_,_ = (core_predictions if fmt == "core" else common_predictions)(doc,case)
    # The unchanged original scorer remains the source of field and hallucination counts.
    return {**score(case, doc, fmt), **score_structures(case, doc, fmt, primary, audit)}


def summary(rows):
    counts = {k: sum(r[k] for r in rows) for k in (*COLUMNS, *EXTRA)}
    result = {"documents":len(rows), "counts":counts,
              "hallucination_rate":metric(rows,"hallucinated","value_pred")}
    for name,key in METRICS.items():
        result[name] = {"precision":metric(rows,key+"_tp",key+"_pred"),
                        "recall":metric(rows,key+"_tp",key+"_truth")}
    times = sorted(r["elapsed_seconds"] for r in rows)
    if times:
        def percentile(items,p):
            return sorted(items)[math.ceil(p*len(items))-1]
        rng=random.Random(41025)
        samples=[rng.choices(times,k=len(times)) for _ in range(2000)] if len(times)>1 else []
        def latency(p):
            boot=sorted(percentile(sample,p) for sample in samples)
            return {"estimate":percentile(times,p),
                    "bootstrap95_document_cluster":[boot[int(.025*(len(boot)-1))],boot[int(.975*(len(boot)-1))]] if boot else None}
        result["latency_seconds"]={"n":len(times),"p50":latency(.5),"p95":latency(.95)}
    return result


def delta(left,right,num,den):
    def difference(indices):
        a,b=[sum(rows[i][den] for i in indices) for rows in (left,right)]
        if not a or not b:
            return None
        return sum(left[i][num] for i in indices)/a - sum(right[i][num] for i in indices)/b
    n=len(left)
    estimate=difference(range(n))
    rng=random.Random(41024)
    vals=sorted(v for _ in range(2000) if n>1 and
                (v:=difference(rng.choices(range(n),k=n))) is not None)
    ci=[vals[int(.025*(len(vals)-1))],vals[int(.975*(len(vals)-1))]] if vals else None
    return {"documents":n,"estimate":estimate,"paired_bootstrap95_document_cluster":ci}


def report(rows):
    return {"overall":summary(rows),
            "per_type":{k:summary([r for r in rows if r["type"]==k]) for k in sorted({r["type"] for r in rows})},
            "strata":{k:summary([r for r in rows if k in r["strata"]]) for k in STRATA},
            "worst_cases": sorted(rows,key=lambda x:(-x["failed"],-x["hallucinated"],-x["field_fn"],
                                                     -(x["record_truth"]-x["record_tp"]),-(x["cell_truth"]-x["cell_tp"])))}


def run_core(manifest,cases,cmd,timeout):
    results={}
    with tempfile.TemporaryDirectory(prefix="phase7-dev-") as tmp:
        for c in cases:
            p=Path(tmp)/"output.json"
            p.unlink(missing_ok=True)
            start=time.monotonic()
            try:
                subprocess.run(cmd+[str((manifest.parent/c["file"]).resolve()),str(p)],check=True,timeout=timeout,
                               stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
            except (OSError, subprocess.SubprocessError):
                doc=None
            else:
                doc=read_json(p) if p.is_file() else None
            results[c["id"]]=(doc,time.monotonic()-start)
    return results


def calculate(cases, runs, split):
    results={}
    for name,fmt,outputs in runs:
        rows=[]
        for idx,c in enumerate(cases,1):
            doc,elapsed=outputs[c["id"]]
            # Malformed *successful* output must block the report rather than
            # discarding possible unsupported assertions as a harmless failure.
            counts=score_one(c,doc,fmt)
            rows.append({"case":c["id"] if split=="dev" else idx,"type":c["document_type"],
                         "strata":sorted(tags(c)),"elapsed_seconds":elapsed,**counts})
        results[name]=(rows,report(rows))
    out={"split":split,"acceptance_candidate":False,"independence":"Not certified; independent audit required",
         "engines":{name:r for name,(_,r) in results.items()}}
    if len(results)==2:
        a,b=[v[0] for v in results.values()]
        out["paired_core_minus_vendor"]={f"{name}_{quality}":delta(a,b,key+"_tp",key+suffix)
                               for name,key in METRICS.items() for quality,suffix in (("precision","_pred"),("recall","_truth"))}
    return out


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("--manifest-sha",required=True)
    p.add_argument("--split",choices=("dev","validation"),required=True);p.add_argument("--exclusions",type=Path)
    p.add_argument("--core-revision",required=True);p.add_argument("--core-command",required=True)
    p.add_argument("--lock",type=Path);p.add_argument("--lock-sha")
    p.add_argument("--vendor-ledger",type=Path);p.add_argument("--vendor-ledger-sha")
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    if not HEX.fullmatch(a.manifest_sha) or not REV.fullmatch(a.core_revision):
        p.error("Exact manifest and engine revision required")
    if a.split=="validation" and not a.vendor_ledger:
        p.error("Validation comparison requires the independently prepared vendor ledger and lock")
    cmd=shlex.split(a.core_command)
    if not cmd:
        p.error("Core command required")
    if bool(a.vendor_ledger)!=bool(a.vendor_ledger_sha) or bool(a.lock)!=bool(a.lock_sha) or bool(a.lock)!=bool(a.vendor_ledger):
        p.error("Vendor comparison needs both committed lock and committed full export ledger")
    cases=load_cases(a.manifest,a.manifest_sha,a.split,a.exclusions)
    for c in cases: truth_fields(c)
    runs=[]
    if a.vendor_ledger:
        lock=check_lock(a.lock,a.lock_sha,a.manifest_sha,a.core_revision,a.split,"ABBYY",cmd,a.exclusions)
        vendor=load_vendor(a.vendor_ledger,a.vendor_ledger_sha,cases,lock,a.lock_sha)
        timeout=lock["timeout_seconds"]
    else:
        timeout=120
    runs.append(("ExtractPDF4J","core",run_core(a.manifest,cases,cmd,timeout)))
    if a.vendor_ledger:
        runs.append(("ABBYY","common",vendor))
    result=calculate(cases,runs,a.split)
    result.update(manifest_sha256=a.manifest_sha,core_revision=a.core_revision,
                  comparison_status="paired_exports_pending_independent_audit" if a.vendor_ledger else "blocked_no_licensed_exports",
                  lock_sha256=a.lock_sha,vendor_ledger_sha256=a.vendor_ledger_sha,
                  synthetic_development=(a.split=="dev"))
    a.output.write_text(json.dumps(result,indent=2,allow_nan=False)+"\n")


if __name__=="__main__":
    main()
