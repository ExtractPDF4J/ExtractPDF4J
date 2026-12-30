"""Export only hashes and source families from non-frozen manifests."""
import argparse
import json
from pathlib import Path
from evaluate import load_manifest

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--dev",type=Path,required=True);p.add_argument("--validation",type=Path)
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    dev,_=load_manifest(a.dev,"dev")
    result={"sha256":sorted(c["sha256"] for c in dev["cases"]),"families":sorted({c["family_id"] for c in dev["cases"]})}
    if a.validation:
        val,_=load_manifest(a.validation,"validation",excluded_catalog=result)
        result={"sha256":sorted(set(result["sha256"])|{c["sha256"] for c in val["cases"]}),
                "families":sorted(set(result["families"])|{c["family_id"] for c in val["cases"]})}
    a.output.write_text(json.dumps(result,indent=2)+"\n")
if __name__=="__main__":main()
