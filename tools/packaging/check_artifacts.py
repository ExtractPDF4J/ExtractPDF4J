#!/usr/bin/env python3
"""Audit Maven runtime JARs without loading native code or contacting the network."""
import argparse
import hashlib
import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZipFile
from io import BytesIO

MIB = 1024 * 1024
BUDGET = {"core": 2 * MIB, "portable": 600 * MIB, "compact": 180 * MIB}
MIN_REDUCTION = 0.50
PLATFORM = r"(?:android|ios|linux|macosx|windows)-[a-z0-9_]+"
NATIVE_RESOURCE = re.compile(r"^org/bytedeco/[^/]+/(" + PLATFORM + r")/")
NATIVE_METADATA = re.compile(r"^META-INF/native-image/(" + PLATFORM + r")/")
NATIVE_JAR = re.compile(r"^BOOT-INF/lib/(?:opencv|openblas|leptonica|tesseract|javacpp)-.+-(" + PLATFORM + r")\.jar$")
DEMO = re.compile(r"^(?:extractpdf4j-banner-.*\.(?:gif|mp4)|(?:statement-to-csv|hybrid-parsing|ocrstream-parsing|lattice-parsing)-demo\.gif)$")
SUPPORTED = re.compile(r"(?:linux|macosx|windows)-(?:x86_64|arm64)$")
PORTABLE_REQUIRED = {"linux-x86_64", "linux-arm64", "macosx-x86_64", "macosx-arm64", "windows-x86_64"}

def reject_media(names):
    for name in names:
        if DEMO.fullmatch(name.rsplit("/", 1)[-1]) or name.startswith(("docs/images/", "public/media/")):
            raise ValueError(f"Marketing media found in runtime JAR: {name}")

def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()

def inspect(path, module, platform=None):
    if not path.is_file():
        raise ValueError(f"Missing JAR: {path}")
    kind = "core" if module == "core" else "compact" if platform else "portable"
    size = path.stat().st_size
    if size > BUDGET[kind]:
        raise ValueError(f"{module} {kind} size {size/MIB:.2f} MiB exceeds {BUDGET[kind]/MIB:.0f} MiB budget")
    with ZipFile(path) as jar:
        names = jar.namelist()
        reject_media(names)
        platforms = {m.group(1) for name in names for rex in (NATIVE_RESOURCE, NATIVE_METADATA, NATIVE_JAR) if (m := rex.match(name))}
        if module == "core":
            if platforms or not any(x.startswith("com/extractpdf4j/") and x.endswith(".class") for x in names):
                raise ValueError("Core must be a thin Java library with its own classes and no native payload")
        elif module == "cli":
            manifest = jar.read("META-INF/MANIFEST.MF").decode()
            if "Main-Class: com.extractpdf4j.cli.Main" not in manifest:
                raise ValueError("CLI is not the executable shaded JAR")
        elif module == "service":
            if not any(x.startswith("BOOT-INF/classes/") and x.endswith(".class") for x in names):
                raise ValueError("Service is not the Spring Boot executable JAR")
            for name in names:
                if name.startswith("BOOT-INF/lib/extractpdf4j-") and name.endswith(".jar"):
                    with ZipFile(BytesIO(jar.read(name))) as nested:
                        reject_media(nested.namelist())
        if module != "core":
            if platform and platforms != {platform}:
                raise ValueError(f"{module} contains platforms {sorted(platforms)} instead of only {platform}")
            if not platform and not PORTABLE_REQUIRED.issubset(platforms):
                raise ValueError(f"{module} portable JAR lost supported native platforms {sorted(PORTABLE_REQUIRED-platforms)}")
    return {"file": path.name, "bytes": size, "mib": round(size / MIB, 3),
            "sha256": sha256(path), "native_platforms": sorted(platforms)}

def compare(results, baseline):
    for module in ("cli", "service"):
        before = baseline["artifacts"][module]["bytes"]
        after = results[module]["bytes"]
        if before <= 0:
            raise ValueError("Invalid portable baseline")
        reduction = 1 - after / before
        if reduction < MIN_REDUCTION:
            raise ValueError(f"{module} only {reduction:.1%} smaller; expected at least {MIN_REDUCTION:.0%}")
        results[module]["reduction_percent"] = round(reduction * 100, 2)

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--root", type=Path, default=Path("."))
    p.add_argument("--platform", help="Exact JavaCPP classifier; omitted audits portable distribution")
    p.add_argument("--baseline", type=Path, help="Previously audited portable JSON for comparison")
    p.add_argument("--output", type=Path, required=True)
    a = p.parse_args()
    if a.platform and not SUPPORTED.fullmatch(a.platform):
        p.error("Unsupported platform")
    if a.baseline and not a.platform:
        p.error("--baseline requires --platform")
    try:
        version = ET.parse(a.root / "pom.xml").getroot().findtext("{*}version")
        if not version:
            raise ValueError("Missing Maven version")
        results = {}
        for module in ("core", "cli", "service"):
            suffix = f"-{a.platform}" if a.platform and module != "core" else ""
            name = f"extractpdf4j-{module}"
            jar = a.root / name / "target" / f"{name}-{version}{suffix}.jar"
            results[module] = inspect(jar, module, a.platform)
        if a.baseline:
            baseline = json.loads(a.baseline.read_text(encoding="utf-8"))
            if baseline["version"] != version or baseline["platform"] != "portable":
                raise ValueError("Baseline must be portable and the same version")
            compare(results, baseline)
        report = {"version": version, "platform": a.platform or "portable", "artifacts": results}
        a.output.parent.mkdir(parents=True, exist_ok=True)
        a.output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
        print(json.dumps(report, indent=2))
    except (OSError, ValueError, KeyError) as e:
        print(f"Packaging gate failed: {e}", file=sys.stderr)
        return 1
    return 0

if __name__ == "__main__":
    sys.exit(main())
