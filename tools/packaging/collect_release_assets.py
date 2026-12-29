#!/usr/bin/env python3
"""Collect only audited, smoke-tested native JARs for an existing tagged release."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
from check_artifacts import SUPPORTED, MIN_REDUCTION

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--input", required=True, type=Path)
    p.add_argument("--tag", required=True)
    p.add_argument("--output", required=True, type=Path)
    a = p.parse_args()
    if not a.tag.startswith("v") or not a.tag[1:]:
        p.error("Expected v-prefixed release tag")
    version = a.tag[1:]
    a.output.mkdir(parents=True, exist_ok=False)
    platforms = set()
    checksums = []
    for report_path in sorted(a.input.glob("native-dist-*/packaging-report/compact.json")):
        root = report_path.parent.parent
        report = json.loads(report_path.read_text(encoding="utf-8"))
        platform = report["platform"]
        runtime = json.loads((report_path.parent/"runtime.json").read_text(encoding="utf-8"))
        if report["version"] != version or not SUPPORTED.fullmatch(platform) or platform in platforms:
            raise ValueError("Release version/platform mismatch or duplicate")
        if not all(runtime.get(k) is True for k in ("lattice_golden_csv", "service_health", "same_ocr_text")):
            raise ValueError("Runtime validation missing")
        platforms.add(platform)
        for module in ("cli", "service"):
            record = report["artifacts"][module]
            name = f"extractpdf4j-{module}-{version}-{platform}.jar"
            if record["file"] != name or record["native_platforms"] != [platform] or record["reduction_percent"] < 100*MIN_REDUCTION:
                raise ValueError("Artifact report did not pass native/size gate")
            source = root/f"extractpdf4j-{module}"/"target"/name
            with source.open("rb") as f:
                digest = hashlib.file_digest(f,"sha256").hexdigest()
            if digest != record["sha256"] or source.stat().st_size != record["bytes"]:
                raise ValueError("Artifact integrity mismatch")
            shutil.copyfile(source, a.output/name)
            checksums.append(f"{digest}  {name}")
    if {p.rsplit("-",1)[0] for p in platforms} != {"linux","macosx","windows"}:
        raise ValueError("Missing a verified desktop OS distribution")
    (a.output/"SHA256SUMS-native.txt").write_text("\n".join(sorted(checksums))+"\n", encoding="ascii")
    print("Verified native distributions:", ", ".join(sorted(platforms)))

if __name__ == "__main__":
    main()
