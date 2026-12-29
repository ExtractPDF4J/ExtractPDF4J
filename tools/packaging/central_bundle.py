#!/usr/bin/env python3
"""Audit the exact Central Publisher Portal ZIP and optionally publish it.

The default is strictly offline. Only --publish allows networking, and the
upload uses the exact in-memory bytes whose full contents passed the audit.
"""
import argparse
import base64
import hashlib
from io import BytesIO
import json
import os
from pathlib import Path
import re
import sys
import time
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import HTTPRedirectHandler, Request, build_opener
import uuid
import xml.etree.ElementTree as ET
from zipfile import BadZipFile, ZipFile
from check_artifacts import CENTRAL_BUDGET, CENTRAL_CLASS_PREFIX, inspect_central_jar

GROUP = "io.github.extractpdf4j"
MODULES = ("parser", "bom", *CENTRAL_CLASS_PREFIX)
HASHES = ("md5", "sha1", "sha256", "sha512")
API = "https://central.sonatype.com/api/v1/publisher"
CENTRAL_REPOSITORY = "https://repo.maven.apache.org/maven2"


def expected_files(version):
    expected = {}
    for module in MODULES:
        artifact = f"extractpdf4j-{module}"
        stem = f"{GROUP.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}"
        expected[f"{stem}.pom"] = (module, "pom")
        if module in CENTRAL_CLASS_PREFIX:
            for suffix, kind in (("", "main"), ("-sources", "sources"), ("-javadoc", "javadoc")):
                expected[f"{stem}{suffix}.jar"] = (module, kind)
    return expected


def check_pom(data, module, version):
    root = ET.fromstring(data)
    parent = root.find("{*}parent")
    actual_group = root.findtext("{*}groupId") or (parent.findtext("{*}groupId") if parent is not None else None)
    actual_version = root.findtext("{*}version") or (parent.findtext("{*}version") if parent is not None else None)
    packaging = root.findtext("{*}packaging") or "jar"
    if (actual_group, root.findtext("{*}artifactId"), actual_version, packaging) != (
        GROUP, f"extractpdf4j-{module}", version, "jar" if module in CENTRAL_CLASS_PREFIX else "pom"
    ):
        raise ValueError(f"Unexpected POM coordinate or packaging: {module}")
    if module != "parser" and (
        parent is None or parent.findtext("{*}groupId") != GROUP
        or parent.findtext("{*}artifactId") != "extractpdf4j-parser"
        or parent.findtext("{*}version") != version
    ):
        raise ValueError(f"Incorrect parent coordinate: {module}")


def audit_bundle(data, version, require_signatures=True):
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z.-]+)?", version) or version.endswith("-SNAPSHOT"):
        raise ValueError("Expected a non-SNAPSHOT release version")
    if len(data) > CENTRAL_BUDGET:
        raise ValueError("Compressed Central bundle exceeds 5 MB budget")
    expected = expected_files(version)
    primary = set(expected)
    permitted_bases = primary | {f"{name}.asc" for name in primary}
    allowed = permitted_bases | {f"{name}.{algorithm}" for name in permitted_bases for algorithm in HASHES}
    required = primary | {f"{name}.{algorithm}" for name in primary for algorithm in ("md5", "sha1")}
    if require_signatures:
        required |= {f"{name}.asc" for name in primary}
    with ZipFile(BytesIO(data)) as bundle:
        entries = [entry for entry in bundle.infolist() if not entry.is_dir()]
        names = {entry.filename for entry in entries}
        if len(names) != len(entries) or not required <= names or not names <= allowed:
            raise ValueError(f"Unexpected, duplicate or missing Central bundle files: missing={sorted(required-names)}, extra={sorted(names-allowed)}")
        total = sum(entry.file_size for entry in entries)
        if total > CENTRAL_BUDGET:
            raise ValueError("Uncompressed Central bundle exceeds 5 MB budget")
        for name, (module, kind) in expected.items():
            content = bundle.read(name)
            if kind == "pom":
                check_pom(content, module, version)
            else:
                inspect_central_jar(BytesIO(content), module, kind, name)
        for name in names:
            if name.endswith(".asc"):
                signature = bundle.read(name)
                if not signature.startswith(b"-----BEGIN PGP SIGNATURE-----") or b"-----END PGP SIGNATURE-----" not in signature:
                    raise ValueError(f"Invalid signature envelope: {name}")
            elif name.rsplit(".", 1)[-1] in HASHES:
                base, algorithm = name.rsplit(".", 1)
                if base not in names or hashlib.new(algorithm, bundle.read(base)).hexdigest() != bundle.read(name).decode("ascii").strip().lower():
                    raise ValueError(f"Checksum mismatch: {name}")
        return {"version": version, "coordinates": [f"{GROUP}:extractpdf4j-{m}:{version}" for m in MODULES],
                "sha256": hashlib.sha256(data).hexdigest(), "bundle_bytes": len(data),
                "uncompressed_bytes": total, "files": len(entries), "budget_bytes": CENTRAL_BUDGET,
                "signatures_present": all(f"{name}.asc" in names for name in primary)}


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise HTTPError(req.full_url, code, "Unexpected redirect", headers, fp)


def publish_bundle(data, version):
    # Independently re-audit immediately before network access; no bypass.
    audit_bundle(data, version)
    username = os.environ.get("CENTRAL_USERNAME")
    password = os.environ.get("CENTRAL_PASSWORD")
    if not username or not password:
        raise ValueError("Missing Maven Central publishing credentials")
    opener = build_opener(NoRedirect())
    # Stop on existing or partially published coordinates. Never overwrite.
    for name, (_, kind) in expected_files(version).items():
        if kind != "pom":
            continue
        try:
            with opener.open(Request(f"{CENTRAL_REPOSITORY}/{name}", method="HEAD"), timeout=45):
                raise ValueError(f"Maven Central already contains {name}; investigate before retrying")
        except HTTPError as exc:
            if exc.code != 404:
                raise
    bearer = base64.b64encode(f"{username}:{password}".encode()).decode()
    headers = {"Authorization": "Bearer " + bearer}
    boundary = uuid.uuid4().hex
    body = (f'--{boundary}\r\nContent-Disposition: form-data; name="bundle"; filename="central-bundle.zip"\r\n'
            'Content-Type: application/octet-stream\r\n\r\n').encode() + data + f"\r\n--{boundary}--\r\n".encode()
    url = API + "/upload?" + urlencode({"name": f"ExtractPDF4J {version}", "publishingType": "AUTOMATIC"})
    request = Request(url, data=body, headers={**headers, "Content-Type": f"multipart/form-data; boundary={boundary}"}, method="POST")
    # No upload retry: if the response is lost, check the Portal first.
    with opener.open(request, timeout=120) as response:
        deployment = str(uuid.UUID(response.read().decode().strip()))
    print(f"Central deployment ID: {deployment}", flush=True)
    deadline = time.monotonic() + 1800
    while time.monotonic() < deadline:
        request = Request(API + "/status?" + urlencode({"id": deployment}), headers=headers, method="POST")
        try:
            with opener.open(request, timeout=45) as response:
                status = json.load(response)
        except (URLError, TimeoutError) as exc:
            if isinstance(exc, HTTPError) and exc.code < 500 and exc.code != 429:
                raise
            print("Transient status lookup failure; checking again (not re-uploading).", flush=True)
            time.sleep(10)
            continue
        state = status.get("deploymentState")
        print(f"Central deployment state: {state}", flush=True)
        if state == "PUBLISHED":
            return
        if state == "FAILED":
            raise ValueError(f"Central rejected deployment {deployment}; inspect the Portal deployment errors")
        if state not in ("PENDING", "VALIDATING", "VALIDATED", "PUBLISHING"):
            raise ValueError(f"Unexpected deployment state {state!r}; inspect {deployment} in the Portal")
        time.sleep(10)
    raise TimeoutError(f"Timed out waiting for {deployment}; check the Portal before retrying")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bundle", type=Path, required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--unsigned", action="store_true", help="Offline development audit only")
    parser.add_argument("--publish", action="store_true", help="Upload a signed audited bundle to Central")
    args = parser.parse_args()
    if args.unsigned and args.publish:
        parser.error("Unsigned development bundles cannot be published")
    try:
        if args.bundle.stat().st_size > CENTRAL_BUDGET:
            raise ValueError("Compressed Central bundle exceeds 5 MB budget")
        data = args.bundle.read_bytes()
        report = audit_bundle(data, args.version, not args.unsigned)
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, indent=2) + "\n")
        print(json.dumps(report, indent=2), flush=True)
        if args.publish:
            publish_bundle(data, args.version)
    except (OSError, URLError, ValueError, BadZipFile, ET.ParseError) as exc:
        print(f"Central bundle check/publish failed: {exc}. If an upload may have occurred, inspect the Portal before retrying.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
