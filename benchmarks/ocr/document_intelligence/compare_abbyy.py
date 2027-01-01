"""Compare two engines with the same private manifest, truth and field scorer."""
import argparse
import json
import re
import shlex
from pathlib import Path
from abbyy_export import digest
from evaluate_fields import load_cases, run_cases

def verify_exports(cases,folder,version,mapping_sha):
    seen=0
    for case in cases:
        p=folder/(case["id"]+".json")
        if not p.is_file():continue  # Missing document is a failure, not excluded.
        data=json.loads(p.read_text());prov=data.get("provenance",{})
        if (data.get("inputSha256")!=case["sha256"] or prov.get("engine")!="ABBYY"
            or prov.get("version")!=version or prov.get("mappingSha256")!=mapping_sha
            or not re.fullmatch("[0-9a-f]{64}",prov.get("exportSha256",""))):
            raise ValueError("ABBYY provenance mismatch; do not report comparison")
        seen+=1
    if seen==0:raise ValueError("No actual ABBYY exports supplied")

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest",type=Path);p.add_argument("--manifest-sha",required=True)
    p.add_argument("--split",choices=["dev","validation"],required=True)
    p.add_argument("--exclusions",type=Path);p.add_argument("--core-revision",required=True)
    core=p.add_mutually_exclusive_group(required=True)
    core.add_argument("--core-dir",type=Path);core.add_argument("--core-command")
    p.add_argument("--abbyy-dir",type=Path,required=True);p.add_argument("--abbyy-version",required=True)
    p.add_argument("--mapping",type=Path,required=True);p.add_argument("--mapping-sha",required=True)
    p.add_argument("--output",type=Path,required=True);p.add_argument("--timeout",type=int,default=120)
    a=p.parse_args()
    if not re.fullmatch("[0-9a-f]{40}",a.core_revision) or a.timeout<=0 or digest(a.mapping)!=a.mapping_sha:
        p.error("Full core SHA, precommitted mapping and positive timeout required")
    cases=load_cases(a.manifest,a.manifest_sha,a.split,a.exclusions)
    verify_exports(cases,a.abbyy_dir,a.abbyy_version,a.mapping_sha)
    result=run_cases(a.manifest,a.manifest_sha,a.split,[
        ("ExtractPDF4J","core",a.core_dir,shlex.split(a.core_command) if a.core_command else None,a.timeout),
        ("ABBYY","common",a.abbyy_dir,None,a.timeout)],cases)
    result.update(core_revision=a.core_revision,abbyy_version=a.abbyy_version,mapping_sha256=a.mapping_sha,
                  independence="Not certified by runner; reviewer must audit original native exports and mappings")
    a.output.write_text(json.dumps(result,indent=2)+"\n")
if __name__=="__main__":main()
