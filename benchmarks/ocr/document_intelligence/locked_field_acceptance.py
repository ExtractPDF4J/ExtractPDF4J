"""Independent evaluator only. One attempt, committed inputs, no source output."""
import argparse
import json
import re
import shlex
import subprocess
from pathlib import Path
from abbyy_export import digest
from evaluate import load_manifest
from evaluate_fields import exclusion_data, run_cases, STRATA

def gate(result):
    groups=[result["overall"],*[result["strata"][s] for s in STRATA]]
    return all(g["documents"]>0 and g["counts"]["failed"]==0 and g["counts"]["hallucinated"]==0
               and g["precision"]["estimate"] is not None and g["precision"]["estimate"]>=.95
               and g["recall"]["estimate"] is not None and g["recall"]["estimate"]>=.95 for g in groups)

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("--lock",type=Path,required=True)
    p.add_argument("--lock-sha",required=True);p.add_argument("--exclusions",type=Path,required=True)
    p.add_argument("--receipt",type=Path,required=True);p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    if digest(a.lock)!=a.lock_sha:raise ValueError("Lock commitment mismatch")
    lock=json.loads(a.lock.read_text())
    if (lock.get("protocol")!="field-acceptance-v1" or lock.get("independent_evaluator_attestation") is not True
        or lock.get("precision")!=.95 or lock.get("recall")!=.95 or lock.get("hallucinations")!=0
        or not lock.get("reviewer") or not re.fullmatch("[0-9a-f]{40}",lock.get("revision",""))
        or not isinstance(lock.get("timeout"),int) or lock["timeout"]<=0):
        raise ValueError("Invalid registration")
    head=subprocess.check_output(["git","rev-parse","HEAD"],text=True).strip()
    if head!=lock["revision"] or subprocess.check_output(["git","status","--porcelain","--untracked-files=no"],text=True).strip():
        raise ValueError("Engine/scorer checkout must be locked and clean")
    if digest(a.exclusions)!=lock["exclusions_sha256"]:raise ValueError("Wrong exclusion commitment")
    prior=exclusion_data(a.exclusions)
    if a.output.exists() or a.receipt.exists():raise ValueError("Attempt already exists; do not rerun frozen")
    # Independent custody must enforce one receipt per registered lock.
    # Create receipt before even opening the corpus. A crash is an incomplete attempt.
    with a.receipt.open("x") as f:json.dump({"lock_sha":a.lock_sha,"state":"attempted"},f)
    manifest,sha=load_manifest(a.manifest,"frozen",lock["manifest_sha256"],prior)
    cases=manifest["cases"]
    if any(c.get("synthetic") is True or "synthetic" in str(c["rights"]).lower() for c in cases):
        raise ValueError("Real unseen acceptance cannot include synthetic cases")
    r=run_cases(a.manifest,sha,"frozen",[("ExtractPDF4J","core",None,shlex.split(lock["command"]),lock["timeout"])],cases)
    outcome=gate(r["engines"]["ExtractPDF4J"])
    r.update(lock_sha256=a.lock_sha,revision=head,field_gate_passed=outcome,
             independence="Reviewer attested; external audit required",
             acceptance_candidate=False,original_record_and_cell_gates="Require separately registered original evaluator results")
    with a.output.open("x") as f:json.dump(r,f,indent=2)
    raise SystemExit(0 if outcome else 1)
if __name__=="__main__":main()
