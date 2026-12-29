#!/usr/bin/env python3
"""Run packaged CLI native extraction and OCR service against fictional local fixtures."""
import argparse
import csv
import json
import os
from pathlib import Path
import socket
import subprocess
import tempfile
import time
from urllib.request import Request, urlopen
from urllib.error import URLError
import uuid

def rows(path):
    with path.open(encoding="utf-8-sig", newline="") as f:
        return list(csv.reader(f))

def ocr_text(data):
    text = data.get("text", "")
    if not isinstance(text, str) or not text.strip() or not data.get("pages"):
        raise ValueError("Packaged OCR returned no page text")
    normalized = " ".join(text.split()).casefold()
    if not all(value in normalized for value in ("salary", "groceries", "350.00")):
        raise ValueError("Packaged OCR did not recover expected synthetic statement anchors")
    return text

def fetch(url, timeout=60):
    with urlopen(url, timeout=timeout) as resp:
        return json.load(resp)

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--cli", type=Path)
    p.add_argument("--service", type=Path)
    p.add_argument("--classpath-file", type=Path, help="External Maven consumer runtime classpath")
    p.add_argument("--output", required=True, type=Path)
    a = p.parse_args()
    fixture = Path("examples/parsing-modes").resolve()
    if a.classpath_file:
        if a.cli or a.service:
            p.error("Use either --classpath-file or both executable JAR arguments")
        classpath = a.classpath_file.read_text(encoding="utf-8").strip()
        if not classpath:
            p.error("Empty Maven consumer classpath")
        cli = ["java", "-cp", classpath, "com.extractpdf4j.cli.Main"]
        service = ["java", "-cp", classpath, "com.microservice.extractpdf4j.Main"]
    else:
        if not a.cli or not a.service:
            p.error("Supply --cli and --service, or --classpath-file")
        cli = ["java", "-jar", str(a.cli.resolve())]
        service = ["java", "-jar", str(a.service.resolve())]
    with tempfile.TemporaryDirectory(prefix="extractpdf4j-package-smoke-") as tmp:
        work = Path(tmp)
        lattice = work / "lattice.csv"
        subprocess.run([*cli, str(fixture/"ruled-invoice.pdf"),
                        "--mode", "LATTICE", "--pages", "1", "--out", str(lattice)],
                       check=True, timeout=90)
        outputs = sorted(work.glob("lattice*.csv"))
        if len(outputs) != 1 or rows(outputs[0]) != rows(fixture/"ruled-invoice.csv"):
            raise ValueError("Packaged LATTICE output did not match the golden CSV")
        scan = fixture/"scanned-statement.pdf"
        cli_json = work/"ocr.json"
        subprocess.run([*cli, str(scan), "--mode", "OCR",
                        "--dpi", "150", "--ocr-engine", "tesseract", "--out", str(cli_json)],
                       check=True, timeout=120)
        cli_text = ocr_text(json.loads(cli_json.read_text(encoding="utf-8")))
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        base = f"http://127.0.0.1:{port}"
        key = "fictional-packaging-test-key"
        env = dict(os.environ, EXTRACTPDF4J_SERVICE_API_KEY=key, OMP_THREAD_LIMIT="1")
        logpath=work/"boot.log"
        with logpath.open("wb") as log:
            proc = subprocess.Popen([*service,"--server.address=127.0.0.1",f"--server.port={port}"],
                                     stdout=log,stderr=subprocess.STDOUT,env=env)
            try:
                deadline=time.monotonic()+60
                while time.monotonic()<deadline:
                    if proc.poll() is not None:
                        raise RuntimeError("Packaged service exited during start")
                    try:
                        if fetch(base+"/healthz",timeout=2).get("status")=="ok":
                            break
                    except (URLError, TimeoutError, ValueError):
                        pass
                    time.sleep(.5)
                else:
                    raise RuntimeError("Packaged service health timeout")
                boundary="extractpdf4j-"+uuid.uuid4().hex
                content=(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="fixture.pdf"\r\n'
                         f'Content-Type: application/pdf\r\n\r\n').encode()+scan.read_bytes()+f'\r\n--{boundary}--\r\n'.encode()
                request=Request(base+"/api/extract/document?dpi=150",data=content,method="POST",headers={
                    "Content-Type":f"multipart/form-data; boundary={boundary}", "X-API-Key":key})
                service_text=ocr_text(fetch(request,timeout=120))
            except Exception:
                print(logpath.read_text(errors="replace")[-10000:])
                raise
            finally:
                proc.terminate()
                try:
                    proc.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait()
        if " ".join(cli_text.split()) != " ".join(service_text.split()):
            raise ValueError("Packaged CLI and service returned different OCR text for the same fixture")
        summary={"lattice_golden_csv":True,"cli_ocr_character_count":len(cli_text),
                 "service_health":True,"service_ocr_character_count":len(service_text),
                 "same_ocr_text":" ".join(cli_text.split())==" ".join(service_text.split()),
                 "byte_exact_text":cli_text==service_text}
        a.output.parent.mkdir(parents=True,exist_ok=True)
        a.output.write_text(json.dumps(summary,indent=2)+"\n",encoding="utf-8")
        print(json.dumps(summary,indent=2))

if __name__ == "__main__":
    main()
