#!/usr/bin/env python3
"""Linux host probe. Run python3 benchmarks/ocr/oracle_probe.py --jar PATH.
Requires JDK 17+, the shaded CLI jar, Tesseract with eng, Pillow and DejaVu Sans.
Only bundled or generated synthetic documents are read. No uploads or model downloads.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import shutil
import statistics
import subprocess
import tempfile
import time

from adaptive_sweep import prepare
from benchmark import canonical, distance
from generate_anz_complex_cases import generate

HERE = Path(__file__).resolve().parent


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def tree_kib(root, proc=Path("/proc")):
    """Sum resident pages of live descendants. Shared pages can be counted twice."""
    pending, seen, total = [root], set(), 0
    while pending:
        pid = pending.pop()
        if pid in seen:
            continue
        seen.add(pid)
        folder = proc / str(pid)
        try:
            total += int((folder / "statm").read_text().split()[1])
            for task in (folder / "task").iterdir():
                try:
                    pending.extend(map(int, (task / "children").read_text().split()))
                except FileNotFoundError:
                    pass
        except (FileNotFoundError, ProcessLookupError):
            continue
    return total * os.sysconf("SC_PAGE_SIZE") // 1024


def measure(command, cases, dest, timeout):
    started = time.monotonic()
    peak = 0
    with subprocess.Popen(command, stdout=subprocess.DEVNULL, start_new_session=True,
                          env=dict(os.environ, OMP_THREAD_LIMIT="1")) as child:
        try:
            while True:
                peak = max(peak, tree_kib(child.pid))
                pid, status, usage = os.wait4(child.pid, os.WNOHANG)
                if pid:
                    child.returncode = os.waitstatus_to_exitcode(status)
                    if child.returncode:
                        raise subprocess.CalledProcessError(child.returncode, command)
                    break
                if time.monotonic() - started > timeout:
                    raise subprocess.TimeoutExpired(command, timeout)
                time.sleep(.05)
        finally:
            if child.returncode is None:
                try:
                    os.killpg(child.pid, 9)
                except ProcessLookupError:
                    pass
                child.wait()
    wall = time.monotonic() - started
    errors = chars = exact = 0
    for case in cases:
        expected = canonical(case["text"])
        actual = canonical((dest / (case["id"] + ".txt")).read_text(encoding="utf-8"))
        errors += distance(expected, actual)
        chars += len(expected)
        exact += expected == actual
    return dict(seconds=wall, cpu_seconds=usage.ru_utime + usage.ru_stime,
                peak_process_kib=usage.ru_maxrss, sampled_tree_peak_kib=peak,
                errors=errors, characters=chars, exact_pages=exact, cer_percent=100 * errors / chars)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", type=Path, required=True)
    parser.add_argument("--runs", type=int, default=5)
    parser.add_argument("--timeout", type=int, default=600)
    parser.add_argument("--font", type=Path)
    args = parser.parse_args()
    if platform.system() != "Linux" or not Path("/proc/self/statm").exists():
        parser.error("Linux with procfs is required")
    if args.runs < 5 or args.timeout < 1 or not args.jar.is_file():
        parser.error("Supply a shaded CLI jar, at least five runs and a positive timeout")
    for binary in ("java", "javac", "tesseract"):
        if not shutil.which(binary):
            parser.error("Missing " + binary)
    font = args.font or next(Path("/usr/share/fonts").rglob("DejaVuSans.ttf"), None)
    if not font or not font.is_file():
        parser.error("Install DejaVu Sans or supply --font")
    def version(binary):
        return subprocess.check_output([binary, "-version" if binary == "java" else "--version"],
                                       text=True, stderr=subprocess.STDOUT).splitlines()[0]
    report = dict(architecture=platform.machine(), cpus=os.cpu_count(), kernel=platform.release(),
                  java=version("java"), tesseract=version("tesseract"), jar_sha256=sha256(args.jar),
                  heap_mib=384, sample_ms=50, runs=[])
    with tempfile.TemporaryDirectory(prefix="ocr-probe-") as tmp:
        root = Path(tmp)
        generate(root / "anz", str(font))
        manifests = [root / "anz/manifest.json", HERE / "manifest.json", HERE / "layout-manifest.json"]
        cases = prepare(manifests, False)["cases"]
        groups = {Path(c["image"]).parent: i for i,c in enumerate(cases)}
        cases.sort(key=lambda c: (groups[Path(c["image"]).parent], c["id"]))
        report["inputs"] = {c["id"]: c["sha256"] for c in cases}
        subprocess.run(["javac", "-proc:none", "-d", tmp, "-cp", str(args.jar),
                        str(HERE / "DevelopmentSweep.java")], check=True, timeout=args.timeout)
        for i in range(args.runs):
            dest = root / str(i)
            command = ["java", "-Xmx384m", "-cp", tmp + os.pathsep + str(args.jar),
                       "DevelopmentSweep", str(dest), *(c["image"] for c in cases)]
            report["runs"].append(measure(command, cases, dest, args.timeout))
    report["median_seconds"] = statistics.median(r["seconds"] for r in report["runs"])
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
