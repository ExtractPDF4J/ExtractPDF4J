"""Build an exclusion catalog from all known development manifests.
No frozen or private validation content is read. Add independently known
earlier dev families before validation, even if not represented in this repo."""
import argparse
import json
from pathlib import Path
from evaluate import load_manifest

def build(manifests):
    hashes=set();families=set()
    for path in manifests:
        manifest,_=load_manifest(path,"dev")
        hashes.update(c["sha256"] for c in manifest["cases"])
        families.update(c["family_id"] for c in manifest["cases"])
    return {"sha256":sorted(hashes),"families":sorted(families)}

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifests",type=Path,nargs="+");p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    if a.output.exists():p.error("Refuse to overwrite an existing catalog")
    a.output.write_text(json.dumps(build(a.manifests),indent=2)+"\n")
