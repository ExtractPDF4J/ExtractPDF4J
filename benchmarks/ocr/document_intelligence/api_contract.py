"""Additive JVM API contract check against the checked-in reviewed baseline."""
import argparse
import json
from pathlib import Path
import subprocess

def inventory(classes,javap):
    # All public classes/interfaces in the Java core namespace, including
    # exported nested classes. Exclude private/package-private implementation.
    names=[str(p.relative_to(classes)).removesuffix(".class").replace("/",".")
           for p in sorted((classes/"com"/"extractpdf4j").rglob("*.class"))
           if not p.name.endswith("package-info.class") and not p.name.endswith("module-info.class")]
    result={}
    if not names:raise ValueError("No compiled core classes")
    raw=subprocess.run([javap,"-classpath",str(classes),"-public",*names],check=True,
                       stdout=subprocess.PIPE,text=True).stdout
    current=None
    for line in raw.splitlines():
        if line.startswith("Compiled from "):current=None
        if line.startswith("public ") and line.endswith(" {"):
            # Preserve generic class declarations and public superclass/interface
            # contracts. New classes/methods are always allowed.
            current=line.removesuffix(" {");result[current]=[]
        elif line.startswith("  public ") and current is not None:
            result[current].append(line.strip())
    return {k:sorted(v) for k,v in sorted(result.items())}

def diff(before,after):
    missing=[]
    for type_name,signatures in before.items():
        if type_name not in after: missing.append("Removed/changed declaration: "+type_name);continue
        missing.extend("Removed/changed signature: "+s for s in sorted(set(signatures)-set(after[type_name])))
    return missing

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--classes",type=Path,required=True);p.add_argument("--javap",default="javap")
    p.add_argument("--snapshot",type=Path,required=True);p.add_argument("--capture",action="store_true")
    a=p.parse_args();now=inventory(a.classes,a.javap)
    if a.capture:
        if a.snapshot.exists():p.error("Refuse to overwrite reviewed API snapshot")
        a.snapshot.write_text(json.dumps(now,indent=2)+"\n")
        print("Captured",len(now),"public declarations,",sum(map(len,now.values())),"signatures")
    else:
        previous=json.loads(a.snapshot.read_text());missing=diff(previous,now)
        if missing:
            print("\n".join(missing));raise SystemExit(1)
        print("Preserved",len(previous),"public declarations,",sum(map(len,previous.values())),"signatures")
if __name__=="__main__":main()
