import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from check_artifacts import PORTABLE_REQUIRED

SCRIPT = Path(__file__).with_name("collect_release_assets.py")

class ReleaseCollectorTest(unittest.TestCase):
    def fixture(self, root, platform):
        target = root / ("native-dist-" + platform)
        reports = target / "packaging-report"
        reports.mkdir(parents=True)
        artifacts = {}
        for module in ("cli", "service"):
            name = f"extractpdf4j-{module}-2.4.0-{platform}.jar"
            jar = target / f"extractpdf4j-{module}" / "target" / name
            jar.parent.mkdir(parents=True)
            jar.write_bytes((module+platform).encode())
            artifacts[module] = {"file":name,"native_platforms":[platform],"reduction_percent":82.0,
                                 "bytes":jar.stat().st_size,"sha256":hashlib.sha256(jar.read_bytes()).hexdigest()}
        (reports/"compact.json").write_text(json.dumps({"platform":platform,"version":"2.4.0","artifacts":artifacts}))
        (reports/"runtime.json").write_text(json.dumps({"lattice_golden_csv":True,"service_health":True,"same_ocr_text":True}))
        return target

    def portable_fixture(self, root):
        target = root / "portable-dist"
        target.mkdir(parents=True)
        artifacts = {}
        for module in ("cli", "service"):
            name = f"extractpdf4j-{module}-2.4.0.jar"
            jar = target / name
            jar.write_bytes(module.encode())
            artifacts[module] = {"file": name, "native_platforms": sorted(PORTABLE_REQUIRED),
                                 "bytes": jar.stat().st_size, "sha256": hashlib.sha256(jar.read_bytes()).hexdigest()}
        (target / "portable.json").write_text(json.dumps({"platform": "portable", "version": "2.4.0", "artifacts": artifacts}))
        (target / "portable-runtime.json").write_text(json.dumps({"lattice_golden_csv": True, "service_health": True, "same_ocr_text": True}))
        return target

    def run_collector(self, root, output):
        return subprocess.run([sys.executable,str(SCRIPT),"--input",str(root),"--output",str(output),"--tag","v2.4.0"],
                              capture_output=True, text=True)

    def test_complete_matrix_and_tampered_file(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d)/"in"
            for platform in ("linux-x86_64","macosx-arm64","windows-x86_64"):
                self.fixture(root,platform)
            portable = self.portable_fixture(root)
            out=Path(d)/"verified"
            result=self.run_collector(root,out)
            self.assertEqual(result.returncode,0,result.stderr)
            self.assertEqual(len(list(out.glob("*.jar"))),8)
            self.assertEqual(len((out/"SHA256SUMS-portable.txt").read_text().splitlines()),2)
            self.assertEqual(len((out/"SHA256SUMS-native.txt").read_text().splitlines()),6)
            (portable / "extractpdf4j-cli-2.4.0.jar").write_bytes(b"tampered")
            self.assertNotEqual(self.run_collector(root,Path(d)/"rejected-portable").returncode,0)
            (portable / "extractpdf4j-cli-2.4.0.jar").write_bytes(b"cli")
            next(root.glob("native-dist-*/**/*.jar")).write_bytes(b"tampered")
            self.assertNotEqual(self.run_collector(root,Path(d)/"rejected").returncode,0)

    def test_missing_portable(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)/"in"
            for platform in ("linux-x86_64", "macosx-arm64", "windows-x86_64"):
                self.fixture(root, platform)
            self.assertNotEqual(self.run_collector(root, Path(d)/"incomplete").returncode, 0)

    def test_missing_os(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d)/"in";self.fixture(root,"linux-x86_64")
            self.assertNotEqual(self.run_collector(root,Path(d)/"incomplete").returncode,0)

if __name__ == "__main__":
    unittest.main()
